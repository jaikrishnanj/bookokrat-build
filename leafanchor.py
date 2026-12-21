"""Optional, verified pdfTeX position probes. No writes to the input tree."""
import threading, os, re, subprocess, tempfile, hashlib, shutil, json
from pathlib import Path
from collections import defaultdict

HEADER=r"""\newcount\LeafAnchorPhysical
\AddToHook{shipout/before}{\global\advance\LeafAnchorPhysical by 1}
\def\LeafAnchorProbe#1{\ifvmode\leavevmode\fi\pdfsavepos\write16{LAP:#1:\the\LeafAnchorPhysical:\the\pdflastxpos:\the\pdflastypos:\number\pdfpageheight:}}
"""
def sha(data):return hashlib.sha256(data).hexdigest()
def command(args,wd,env):
    return subprocess.run(args,cwd=wd,env=env,stdin=subprocess.DEVNULL,stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT,timeout=40,check=True).stdout

def verify(pdf,wd,env):
    # Compare the complete raster stream, including page sizes and page count.
    args=['pdftoppm','-r','108','-gray',str(pdf)]
    with subprocess.Popen(args,cwd=wd,env=env,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL) as proc:
        timer=threading.Timer(45,proc.kill)
        timer.start()
        try:
            h=hashlib.sha256()
            size=0
            for chunk in iter(lambda:proc.stdout.read(262144),b''):
                h.update(chunk);size+=len(chunk)
            if proc.wait():raise subprocess.CalledProcessError(proc.returncode,args)
            if not size:raise ValueError('empty raster')
            return h.digest()
        finally:
            timer.cancel()
            if proc.poll() is None:proc.kill()

def probe(review,spans):
    root=review.p.root
    main=review.master.relative_to(root)
    env=os.environ.copy()
    env.update(TEXINPUTS='.'+os.pathsep+str(root)+os.pathsep+env.get('TEXINPUTS','')+os.pathsep,
               openout_any='p',TEXMFOUTPUT='')
    with tempfile.TemporaryDirectory(prefix='leaf-probe-') as temp:
        wd=Path(temp)
        edits=defaultdict(list)
        for i,(src,row,start,end) in enumerate(spans):
            edits[src].extend([(row,start,2*i),(row,end,2*i+1)])
        for src in set(review.cache)|set(edits)|{review.master}:
            dest=wd/src.relative_to(root)
            dest.parent.mkdir(parents=True,exist_ok=True)
            lines=review.lines(src)[:]
            for row,col,code in sorted(edits[src],reverse=True):
                line=lines[row]
                lines[row]=line[:col]+r'\LeafAnchorProbe{'+str(code)+'}'+line[col:]
            body='\n'.join(lines)+'\n'
            if src==review.master:
                at=body.index(r'\begin{document}')
                body=body[:at]+HEADER+body[at:]
            dest.write_text(body)
        for ext in ('.aux','.toc','.out','.bbl','.nav','.snm','.lof','.lot'):
            aux=review.p.pdf.with_suffix(ext)
            if aux.is_file() and not aux.is_symlink():shutil.copyfile(aux,wd/(main.stem+ext))
        log=command(['pdflatex','-no-shell-escape','-interaction=nonstopmode','-halt-on-error',
                     '-synctex=0','./'+str(main)],wd,env)
        built=wd/(main.stem+'.pdf')
        if review.reference is None:
            original=wd/'leaf-reference-copy.pdf'
            original.write_bytes(review.p.data)
            review.reference=verify(original,wd,env)
        if verify(built,wd,env)!=review.reference:raise ValueError('probe changed page rendering')
        coords=defaultdict(list)
        for match in re.finditer(rb'LAP:(\d+):(\d+):(-?\d+):(-?\d+):(\d+):',log):
            code,page,x,y,h=map(int,match.groups())
            coords[code].append((page,x/65781.76,(h-y)/65781.76))
        result={}
        for i,key in enumerate(spans):
            left,right=coords[2*i],coords[2*i+1]
            if len(left)!=1 or len(right)!=1:continue
            (p,x,y),(q,u,v)=left[0],right[0]
            if p==q and abs(y-v)<1 and u>x:result[key]=(p,x,y,u)
        return result

def measure(r,spans):
    keys=list(dict.fromkeys(k for k in spans if k not in r.measured))
    if not keys:return
    try:result=probe(r,keys)
    except (ValueError,IndexError,subprocess.SubprocessError,OSError) as e:
        result={}
        if not r.warned:
            r.emit(event='info',message='Anchor probe unavailable: '+(str(e) if isinstance(e,ValueError) else type(e).__name__))
            r.warned=True
    for key in keys:r.measured[key]=result.get(key)

def describe(r,span):
    src,row,x,u=span
    line=r.lines(src)[row]
    return dict(file=str(src.relative_to(r.p.root)),row=row,start=x,end=u,text=line[x:u],
                prefix=line[max(0,x-48):x],suffix=line[u:u+48],linehash=sha(line.encode()))

def resolve(r,key,a):
    try:src=r.p.source(a['file'])
    except (ValueError,OSError):return
    lines=r.lines(src)
    hint=r.moves.get(key)
    if hint and hint['file']==a['file'] and hint.get('hash')==r.source_hashes[src]:
        if hint.get('lost'):return
        n,x,u=hint['row'],hint['start'],hint['end']
        if 0<=n<len(lines) and lines[n][x:u]==a['text']:return src,n,x,u
    hits=[]
    for n,line in enumerate(lines):
        for m in re.finditer(re.escape(a['text']),line):
            x,u=m.span()
            if a['text'].isalnum() and ((x and line[x-1].isalnum()) or line[u:u+1].isalnum()):continue
            exact=sha(line.encode())==a['linehash'] and x==a['start']
            score=100*exact
            for size in (5,12,24,48):
                for side,b in ((a['prefix'][-size:],line[:x][-size:]),(a['suffix'][:size],line[u:u+size])):
                    if side and side==b:score+=1
            hits.append((score,(src,n,x,u)))
    hits.sort(reverse=True)
    if hits and hits[0][0]>0 and (len(hits)==1 or hits[0][0]>hits[1][0]):return hits[0][1]

def candidates(r,key,item):
    pts=item['pts'];xs,ys=pts[::3],pts[1::3]
    x=(min(xs)+max(xs))/2;y=(min(ys)+max(ys))/2
    page=item['page'];spans=[]
    explicit=r.pin
    if explicit:
        r.pin=None
        span=resolve(r,'',explicit)
        if span:spans=[span]
    else:
        try:
            hit=r.sync(r.p.root,'edit','-o',f'{page}:{x}:{y}:{r.p.pdf}')
            src=r.p.source(hit['Input']);row=int(hit['Line'])-1
            lines=r.lines(src)
            for n in range(max(0,row-1),min(len(lines),row+2)):
                line=lines[n].split('%',1)[0]
                if any(z in line for z in ('\\begin','\\end','\\input','\\include','\\def','\\newcommand')):continue
                # Treat complete inline formulas as units. Never probe inside a command.
                maths=list(re.finditer(r'(?<![\\$])\$(?!\$)[^$\n]{1,180}\$(?!\$)|\\\(.{1,180}?\\\)',line))
                for m in maths:
                    if line[:m.start()].count('{')==line[:m.start()].count('}'):
                        spans.append((src,n,*m.span()))
                for m in re.finditer(r'(?<![\\\w])[^\W_]+(?!\w)',line):
                    if any(eq.start()<=m.start()<eq.end() for eq in maths):continue
                    if line[:m.start()].count('{')!=line[:m.start()].count('}'):continue
                    if line[:m.start()].count('$')%2:continue
                    spans.append((src,n,*m.span()))
        except (OSError,ValueError,KeyError,subprocess.SubprocessError):pass
    return key,item,x,y,explicit,spans

def bind(r,key,item,x,y,explicit,spans):
    page=item['page'];pts=item['pts']
    choices=[]
    xs=pts[::3];ys=pts[1::3];left,right=min(xs),max(xs)
    wide=item.get('kind')=='Highlighter' or (right-left>28 and max(ys)-min(ys)<10)
    for k in spans:
        box=r.measured.get(k)
        if not box:continue
        p,l,b,u=box
        overlaps=wide and l<=right and u>=left and b-12<=y<=b+7
        if explicit or (p==page and ((l-4<=x<=u+4 and b-14<=y<=b+6) or overlaps)):
            choices.append((abs(x-(l+u)/2)+2*abs(y-b+4),k))
    if not choices:
        r.emit(event='info',message='Mark saved without a verified target. Try selecting the source with :LeafPin.')
        return
    span=min(choices)[1]
    p,l,b,u=r.measured[span]
    a=describe(r,span)
    a.update(origin=[(l+u)/2,b],points=pts[:],delta=page-p)
    r.tracks[key]=a
    if item.get('kind')=='Highlighter':item['anchor']=dict(file=a['file'],line=a['row']+1)

def relocate(r):
    spans={key:resolve(r,key,a) for key,a in r.tracks.items() if key in r.items}
    measure(r,[k for k in spans.values() if k])
    for key,item in r.items.items():
        if item.get('kind') in ('Board','Bookmark') or item.get('board'):
            item['digest']=r.hash;continue
        k=spans.get(key);box=r.measured.get(k)
        if not box:
            item.update(orphan=True,digest=r.hash);continue
        a=r.tracks[key];a.update(describe(r,k))
        page,l,b,u=box
        dx=(l+u)/2-a['origin'][0];dy=b-a['origin'][1]
        pts=a['points'][:]
        for j in range(0,len(pts),3):pts[j]+=dx;pts[j+1]+=dy
        item.update(page=page+a['delta'],pts=pts,orphan=False,digest=r.hash)
        if item['kind'] in ('Note','Highlighter'):item['anchor']=dict(file=a['file'],line=a['row']+1)
