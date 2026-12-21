"""Project review state. All coordinates are PDF points measured from top left."""
import leafanchor
import hashlib, json, os, re, tempfile, functools, fcntl
from pathlib import Path
from contextlib import contextmanager

def digest(data):
    return hashlib.sha256(data).hexdigest()

def norm(s):
    return ' '.join(s.split())

class Review:
    def __init__(self, project, master, sync, emit, experimental=False):
        self.p, self.sync, self.emit = project, sync, emit
        self.master = Path(master).resolve()
        self.path = self.master.with_suffix('.leaf.json')
        self.key = digest(os.fsencode(self.master))
        self.experimental=experimental
        self.tracks={};self.moves={};self.pin=None
        self.reference=None;self.measured={};self.warned=False
        if experimental:
            self.path=self.master.with_suffix('.leafanchor.json')
            self.key=digest(os.fsencode(self.master)+b':LeafAnchor')
        self.items = {}
        self.current = None
        self.legacy_hash = None
        self.version = 0
        self.hash = ''
        self.last = None
        self.index = []
        self.frames = [];self.notes={}
        self.cache = {};self.source_hashes={}

    @contextmanager
    def transaction(self):
        # The working dictionaries are replaced on entry, not mutated in place.
        before=self.items,self.tracks,self.pin,self.current
        try:
            with self._transaction():
                yield
        except Exception:
            self.items,self.tracks,self.pin,self.current=before
            raise

    @contextmanager
    def _transaction(self):
        # Serialize editors and reread the latest Git working copy before merging.
        with self.p.lock, self.lock_dir():
            if self.path.is_symlink(): raise ValueError('Unsafe review path')
            old = self.path.read_bytes() if self.path.exists() else b''
            data = json.loads(old) if old else {'format':'Leaf-1','items':{}}
            if data.get('format') != 'Leaf-1' or not isinstance(data.get('items'),dict):
                raise ValueError('Unrecognized sidecar; left untouched')
            self.items = data['items']
            if self.experimental:self.tracks=data.setdefault('tracks',{})
            # The build identity survives editor restarts, but changes even on
            # a byte-identical rebuild. Do not carry ink between builds.
            previous=data.get('build')
            if self.hash and self.p.data:
                if self.experimental:
                    if previous and previous!=self.hash:
                        if data.get('pdf_sha256')==self.legacy_hash and data.get('sources')==self.scanned_hash:
                            for item in self.items.values():item['digest']=self.hash
                        else:leafanchor.relocate(self)
                    data['pdf_sha256']=self.legacy_hash;data['sources']=self.scanned_hash
                elif previous is None:
                    for key,item in list(self.items.items()):
                        if item.get('kind') in ('Board','Bookmark') or item.get('digest')==self.legacy_hash:
                            item['digest']=self.hash
                        else:del self.items[key]
                elif previous!=self.hash:
                    for key,item in list(self.items.items()):
                        if item.get('kind') in ('Board','Bookmark'):
                            item['digest']=self.hash
                        else:del self.items[key]
                    self.current=None
                data['build']=self.hash
                data.pop('alignment',None)
            yield
            raw = (json.dumps(data,ensure_ascii=False,sort_keys=True,indent=1,allow_nan=False)+'\n').encode()
            if raw != old and (self.items or old):
                f = tempfile.NamedTemporaryFile(dir=self.path.parent,delete=False)
                try:
                    with f:
                        f.write(raw); f.flush(); os.fsync(f.fileno())
                    os.replace(f.name,self.path)
                finally:
                    Path(f.name).unlink(missing_ok=True)
                self.version += 1
            if self.experimental:
                marks=[]
                for key,a in self.tracks.items():
                    if key not in self.items or self.items[key].get('orphan'):continue
                    try:path=str(self.p.source(a['file']))
                    except (ValueError,OSError):continue
                    marks.append(dict(id=key,file=a['file'],path=path,row=a['row'],start=a['start'],endcol=a['end'],text=a['text']))
                self.emit(event='anchors',marks=marks)

    @contextmanager
    def lock_dir(self):
        fd=os.open(self.path.parent,os.O_RDONLY)
        try:
            fcntl.flock(fd,fcntl.LOCK_EX)
            yield
        finally: os.close(fd)

    def lines(self,src):
        if src not in self.cache:
            self.cache[src]=src.read_text(errors='replace').splitlines()
            self.source_hashes[src]=digest('\n'.join(self.cache[src]).encode())
        return self.cache[src]

    def scan(self):
        self.index=[]; self.frames=[]; self.notes={}; self.frame_no=0; seen=set()
        def visit(src):
            if src in seen or len(seen)>=200: return
            seen.add(src)
            for n,line in enumerate(self.lines(src),1):
                line=re.split(r'(?<!\\)%',line)[0]
                for event in re.finditer(r'\\begin\s*\{frame\}|\\frame\s*\{|\\note(?:<[^>]+>)?(?:\[[^]]*\])?\s*\{',line):
                    if not event[0].startswith('\\note'):
                        self.frame_no+=1
                        continue
                    rest=line[event.end():]+'\n'+'\n'.join(re.split(r'(?<!\\)%',v)[0] for v in self.lines(src)[n:n+100])
                    depth=1
                    for pos,ch in enumerate(rest):
                        if pos and rest[pos-1]=='\\':continue
                        depth+=(ch=='{')-(ch=='}')
                        if not depth:
                            key=str(max(1,self.frame_no))
                            self.notes[key]=(self.notes.get(key,'')+'\n'+rest[:pos].strip()).strip()[:8000]
                            break
                for m in re.finditer(r'\\(?:input|include)\s*\{([^{}]+)\}',line):
                    name=m[1]
                    try: visit(self.p.source(name if Path(name).suffix else name+'.tex'))
                    except (OSError,ValueError): pass
                for m in re.finditer(r'\\(?:begin\{(theorem|thm|lemma|lem|proposition|prop|definition|defn|corollary|cor|example|proof|frame|remark|equation|align)\*?\}|(chapter|section|subsection|label)\*?)\s*(?:\[([^\]]*)\]|\{([^{}]*)\})?',line,re.I):
                    kind=m[1] or m[2]
                    title=m[3] or m[4] or line[m.end():].strip() or (self.lines(src)[n].strip() if n<len(self.lines(src)) else '')
                    rel=str(src.relative_to(self.p.root))
                    self.index.append(dict(file=rel,line=n,title=kind+' · '+title[:100],kind=kind))
        try: visit(self.p.source(self.master))
        except (ValueError,OSError): pass
        nav=self.p.pdf.with_suffix('.nav')
        if nav.is_file() and not nav.is_symlink():
            self.frames=[[int(a),int(b)] for a,b in re.findall(r'\\beamer@framepages\s*\{(\d+)\}\s*\{(\d+)\}',nav.read_text(errors='replace'))]
        aux=self.p.pdf.with_suffix('.aux')
        if aux.is_file() and not aux.is_symlink():
            labels={a:(b,c) for a,b,c in re.findall(r'\\newlabel\{([^}]+)\}\{\{([^{}]*)\}\{(\d+)\}',aux.read_text(errors='replace'))}
            for e in self.index:
                if e['kind']=='label' and e['title'][8:] in labels:
                    num,page=labels[e['title'][8:]]
                    e['title']+='  ('+num+')';e['printed']=page

    @functools.lru_cache(maxsize=8192)
    def position(self,src,n,preferred=None):
        f=self.sync(self.p.root,'view','-i',f'{n}:0:{src}','-o',str(self.p.pdf))
        if preferred:
            page,y=preferred
            boxes=[(int(b['Page']),float(b['h']),float(b['v'])) for b in f.get('_boxes',[])
                   if b.get('h') and b.get('v') and float(b.get('H') or 0)>0]
            if boxes:return min(boxes,key=lambda b:(abs(b[0]-page),abs(b[2]-y)))
        return int(f['Page']),float(f['h']),float(f['v'])

    def anchor(self,item):
        # Typed corrections can still jump to Neovim within this build.
        try:
            p=item['page'];x,y=item['pts'][:2]
            f=self.sync(self.p.root,'edit','-o',f'{p}:{max(0,x)}:{max(0,y)}:{self.p.pdf}')
            src=self.p.source(f['Input'])
            n=int(f['Line']); lines=self.lines(src)
            if not 1<=n<=len(lines) or not norm(lines[n-1]):return
            page,h,v=self.position(src,n,(p,y))
            if page!=p:return
            item['anchor']=dict(file=str(src.relative_to(self.p.root)),line=n,text=norm(lines[n-1]),
                before=norm(lines[n-2]) if n>1 else '',after=norm(lines[n]) if n<len(lines) else '',
                x=h,y=v)
        except Exception: pass

    def refresh(self):
        if self.last==self.p.rev:return
        self.cache.clear();self.source_hashes.clear();self.position.cache_clear()
        self.reference=None;self.measured={};self.warned=False
        self.legacy_hash=digest(self.p.data or b'')
        self.hash=digest((self.legacy_hash+repr(self.p.stamp)).encode())
        self.scan()
        self.scanned_hash=digest(repr(sorted((str(k),v) for k,v in self.source_hashes.items())).encode())
        if self.p.data:
            with self.transaction():
                self.p.check(self.p.rev)
        self.last=self.p.rev
        self.version+=1

    def book(self,req=None):
        with self.p.lock:
            self.refresh()
            if req is not None:
                self.p.check(req['rev'])
                if req['key']!=self.key:raise ValueError('Different project')
                with self.transaction():
                    pending=[]
                    for k,item in req['changes'].items():
                        if not re.fullmatch('[a-zA-Z0-9_-]{1,80}',k):raise ValueError('Invalid ID')
                        if item is None:self.items.pop(k,None);self.tracks.pop(k,None);continue
                        pts=item['pts']
                        if len(pts)<3 or len(pts)%3 or any(not isinstance(x,(int,float)) or abs(x)>1e6 for x in pts):raise ValueError('Invalid stroke')
                        # A delayed offline upload must not resurrect old ink.
                        if item.get('digest')!=self.hash:
                            if item.get('kind') not in ('Board','Bookmark'):
                                if not self.experimental:continue
                                if not item.get('board'):
                                    # Never overwrite a relocated mark with obsolete coordinates.
                                    if k in self.items:continue
                                    item.update(orphan=True,digest=self.hash)
                                    self.items[k]=item
                                    continue
                            item['digest']=self.hash
                        if item.get("kind") in ("Note","Highlighter") and not item.get("board") and not item.get("anchor"):
                            self.anchor(item)
                        if self.experimental and not item.get('board') and item.get('kind') not in ('Board','Bookmark'):
                            old=self.items.get(k,{})
                            if old.get('pts')!=pts or old.get('page')!=item['page'] or (old.get('orphan') and not item.get('orphan')):
                                self.tracks.pop(k,None)
                                pending.append(leafanchor.candidates(self,k,item))
                        self.items[k]=item
                    if pending:
                        leafanchor.measure(self,[span for args in pending for span in args[-1]])
                        for args in pending:leafanchor.bind(self,*args)
                    self.p.check(req['rev'])
            result=dict(key=self.key,digest=self.hash,items=self.items,index=self.index,frames=self.frames,notes=self.notes,version=self.version)
            if self.experimental:
                result['anchors']={k:a['text'][:48] for k,a in self.tracks.items()
                                   if k in self.items and not self.items[k].get('orphan')}
            return result

    def edit(self,item):
        a=item.get('anchor')
        if not a or item.get('orphan'):raise ValueError('Unmatched note; reattach in Leaf')
        src=self.p.source(a['file'])
        self.emit(event='edit',path=str(src),line=a['line'])
    def diagnostics(self):
        log=self.p.pdf.with_suffix('.log')
        if not log.is_file() or log.is_symlink() or not log.resolve().is_relative_to(self.p.root):
            return []
        with log.open('rb') as f:
            lines=f.read(4*1024*1024).decode('utf8','replace').splitlines()
        stack=[];result=[]
        for i,line in enumerate(lines):
            for token in re.finditer(r'\((?:"([^"]+)"|([^()\s]+))?|\)',line):
                if token[0]==')':
                    if stack:stack.pop()
                else:stack.append(token[1] or token[2] or '')
            source=next((s for s in reversed(stack) if s.endswith(('.tex','.ltx','.tikz'))),str(self.master))
            match=re.match(r'(.+?\.(?:tex|ltx|sty|cls|tikz)):(\d+):\s*(.*)',line)
            if match:source,num,msg=match.groups()
            elif line.startswith('!'):
                msg=line[1:].strip()
                num=next((m[1] for t in lines[i+1:i+16] if (m:=re.match(r'l\.(\d+)',t))),0)
            elif 'Warning:' in line or line.startswith(('Overfull','Underfull')):
                msg=line.strip()
                m=re.search(r'(?:lines?|input line) (\d+)',msg)
                num=m[1] if m else 0
            else:continue
            try:path=str(self.p.source(source).relative_to(self.p.root))
            except (ValueError,OSError):path='';num=0
            result.append(dict(file=path,line=int(num),text=msg[:450]))
            if len(result)>=200:break
        return result

    def attach(self,r):
        if not self.experimental or not self.pin:
            raise ValueError('Select a saved word in Neovim and run :LeafPin first')
        self.p.check(r['rev'])
        keys=list(dict.fromkeys(r.get('ids') or [r.get('id')]))
        with self.transaction():
            marks=[self.items.get(key) for key in keys]
            if any(not j or j.get('board') or j['kind'] in ('Board','Bookmark') for j in marks):
                raise ValueError('Select saved PDF marks')
            if len({j['page'] for j in marks})!=1:raise ValueError('Group marks on one page')
            span=leafanchor.resolve(self,'',self.pin)
            if not span:raise ValueError('Selection changed. Compile and pin again.')
            self.measured.pop(span,None)
            leafanchor.measure(self,[span])
            box=self.measured.get(span)
            if not box:raise ValueError('Cannot verify this selection. Try a single nearby word.')
            page,left,baseline,right=box
            shifts=[]
            for axis,center in enumerate(((left+right)/2,baseline-4)):
                coords=[v for j in marks for v in j['pts'][axis::3]]
                shifts.append(center-(min(coords)+max(coords))/2)
            for key,item in zip(keys,marks):
                pts=item['pts'][:]
                for axis,delta in enumerate(shifts):
                    pts[axis::3]=[v+delta for v in pts[axis::3]]
                item.update(pts=pts,page=page,orphan=False,digest=self.hash,
                            anchor=dict(file=self.pin['file'],line=span[1]+1))
                leafanchor.bind(self,key,item,0,0,True,[span])
            self.p.check(r['rev'])
        for key in keys:self.moves.pop(key,None)
        self.pin=None
        return dict(page=page,y=baseline,text=self.tracks[key]['text'])

    def excerpt(self,r):
        """Offer source candidates for human confirmation, never reconstruct TeX from glyphs."""
        self.p.check(r['rev'])
        page=int(r['page'])
        ends=[]
        for x,y in r['points'][:2]:
            hit=self.sync(self.p.root,'edit','-o',f'{page}:{max(0,float(x))}:{max(0,float(y))}:{self.p.pdf}')
            src=self.p.source(hit['Input'])
            if ends and src!=ends[0][0]:break
            ends.append((src,int(hit['Line'])-1))
        src,n=ends[0];lines=self.lines(src)
        if not 0<=n<len(lines):raise ValueError('No matching source')
        if lines!=src.read_text(errors='replace').splitlines():raise ValueError('Source changed. Compile and try again.')
        lo,hi=sorted((n,ends[-1][1]))
        sample='\n'.join(lines[lo:min(lo+150,hi+1)])
        choices=[]
        plain=r.get('text','').strip()
        if plain and plain in sample:choices.append(plain)
        begin=max(0,lo-80)
        window='\n'.join(lines[begin:hi+81])
        math=r'\\begin\{((?:equation|align|gather|multline|displaymath|eqnarray)\*?)\}.*?\\end\{\1\}|\\\[.*?\\\]|\\\(.*?\\\)|\$\$.*?\$\$|(?<!\\)\$[^$\n]+?(?<!\\)\$'
        for m in re.finditer(math,window,re.S):
            first=begin+window.count('\n',0,m.start())
            last=first+m[0].count('\n')
            if first<=hi and last>=lo:choices.append(m[0])
        choices.append(sample)
        self.p.check(r['rev'])
        return dict(file=str(src.relative_to(self.p.root)),line=n+1,choices=list(dict.fromkeys(choices))[:32])

    def action(self,r):
        with self.p.lock:
            self.refresh()
            cmd=r['cmd']
            if cmd=='excerpt':return self.excerpt(r)
            if cmd=='chapters':
                result=[]
                for e in self.index:
                    if e['kind'] not in ('chapter','section'):continue
                    try:page,_,_=self.position(self.p.source(e['file']),e['line'])
                    except (ValueError,OSError,KeyError):continue
                    result.append(dict(page=page,title=e['title']))
                return dict(entries=result)
            if cmd=='attach':return self.attach(r)
            if cmd=='diagnostics':return dict(entries=self.diagnostics())
            if cmd=='diagnostic':
                entry=self.diagnostics()[int(r['index'])]
                if entry!=r['entry'] or not entry['line']:raise ValueError('Log changed or line unavailable')
                self.emit(event='edit',path=str(self.p.source(entry['file'])),line=entry['line'])
                return dict(ok=True)
            if cmd=='position':
                e=self.index[int(r['index'])]
                page,x,y=self.position(self.p.source(e['file']),e['line'])
                return dict(page=page,x=x,y=y)
            items=sorted(((k,v) for k,v in self.items.items() if v.get('kind')=='Note' and not v.get('done')),key=lambda kv:(kv[1]['page'],kv[1]['pts'][1]))
            if cmd=='list':
                self.emit(event='corrections',items=[dict(id=k,title=('? ' if v.get('orphan') else '')+str(v['page'])+' · '+v['text']) for k,v in items])
            elif cmd in ('next','prev','select'):
                ids=[k for k,v in items if not v.get('orphan') and v.get('anchor')]
                if cmd=='select':key=r['id']
                else:
                    if not ids:raise ValueError('No open matched corrections')
                    step=1 if cmd=='next' else -1
                    key=ids[(ids.index(self.current)+step)%len(ids)] if self.current in ids else ids[0 if step==1 else -1]
                self.edit(self.items[key]);self.current=key
            elif cmd=='resolve':
                with self.transaction():
                    if self.current not in self.items:raise ValueError('Select a correction first')
                    self.items[self.current]['done']=True
                self.emit(event='info',message='Correction resolved')
            return dict(ok=True)

