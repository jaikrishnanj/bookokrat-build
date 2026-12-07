"""Project review state. All coordinates are PDF points measured from top left."""
import unicodedata, collections
import hashlib, json, os, re, tempfile, difflib, functools, fcntl
import shutil, subprocess, xml.etree.ElementTree as ET
from pathlib import Path
from contextlib import contextmanager

def digest(data):
    return hashlib.sha256(data).hexdigest()

def norm(s):
    return ' '.join(s.split())

class Review:
    def __init__(self, project, master, sync, emit):
        self.p, self.sync, self.emit = project, sync, emit
        self.master = Path(master).resolve()
        self.path = self.master.with_suffix('.leaf.json')
        self.key = digest(os.fsencode(self.master))
        self.items = {}
        self.current = None
        self.recent=collections.OrderedDict()
        self.revision_index = None
        self.version = 0
        self.hash = ''
        self.last = None
        self.index = []
        self.frames = []
        self.cache = {}
        self.rendered=None

    @contextmanager
    def transaction(self):
        # Serialize editors and reread the latest Git working copy before merging.
        with self.p.lock, self.lock_dir():
            if self.path.is_symlink(): raise ValueError('Unsafe review path')
            old = self.path.read_bytes() if self.path.exists() else b''
            data = json.loads(old) if old else {'format':'Leaf-1','items':{}}
            if data.get('format') != 'Leaf-1' or not isinstance(data.get('items'),dict):
                raise ValueError('Unrecognized sidecar; left untouched')
            self.items = data['items']
            self.previous=data.get('alignment',{})
            self.maps={}
            yield
            if self.items and self.hash and self.p.data:
                data['alignment']=self.snapshot()
            elif not self.items:data.pop('alignment',None)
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
        return self.cache[src]

    def scan(self):
        self.index=[]; self.frames=[]; seen=set()
        def visit(src):
            if src in seen or len(seen)>=200: return
            seen.add(src)
            for n,line in enumerate(self.lines(src),1):
                line=re.split(r'(?<!\\)%',line)[0]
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

    def text_map(self):
        if self.rendered is not None:return self.rendered
        self.rendered={}
        self.words=[]
        self.word_indices={}
        self.pages=collections.defaultdict(list)
        self.tokens=collections.defaultdict(list)
        if not shutil.which('pdftotext'):return self.rendered
        try:
            xml=subprocess.run(['pdftotext','-bbox-layout','-','-'],input=self.p.data,check=True,timeout=12,
                               stdout=subprocess.PIPE,stderr=subprocess.DEVNULL).stdout
            xml=re.sub(rb'[\x00-\x08\x0b\x0c\x0e-\x1f]',b'',xml)
            for page,el in enumerate(ET.fromstring(xml).findall('.//{*}page'),1):
                for line in el.findall('.//{*}line'):
                    for w in line.findall('{*}word'):
                        token=unicodedata.normalize('NFKC',w.text or '').strip('.,;:!?()[]“”‘’"')
                        if not token:continue
                        x,y,u,v=(float(w.get(key)) for key in ('xMin','yMin','xMax','yMax'))
                        i=len(self.words)
                        self.word_indices[(page,(x+u)/2,(y+v)/2)]=i
                        self.pages[page].append(i)
                        self.tokens[token].append(i)
                        self.words.append((token,page,(x+u)/2,(y+v)/2,u-x,v-y))
                    phrase=norm(' '.join(w.text or '' for w in line.findall('{*}word')))
                    if len(phrase)>=12:
                        self.rendered.setdefault(phrase,[]).append((page,float(line.get('xMin')),float(line.get('yMin'))))
        except Exception:self.rendered={}
        return self.rendered

    @staticmethod
    def fingerprint(text):
        return hashlib.blake2b(text.encode(),digest_size=8).hexdigest()

    def snapshot(self):
        # Keep one revision of hashes in the project, never a copy of the manuscript.
        if self.revision_index is None:
            self.text_map()
            layout={}
            for page,ids in self.pages.items():
                if len(ids)<2:continue
                boxes=[(self.words[i][0],*self.words[i][2:]) for i in ids]
                layout[str(page)]=digest(json.dumps(boxes,separators=(',',':')).encode())
            self.revision_index=dict(digest=self.hash,layout=layout,pdf=[self.fingerprint(w[0]) for w in self.words],sources={})
        sources=self.revision_index['sources']
        for src,lines in self.cache.items():
            name=str(src.relative_to(self.p.root))
            if name not in sources:
                sources[name]=[self.fingerprint(norm(line)) for line in lines]
        return self.revision_index

    def alignment(self,name=None):
        if name in self.maps:return self.maps[name]
        def seq(snapshot):
            return snapshot.get('pdf',[]) if name is None else snapshot.get('sources',{}).get(name,[])
        old,new=seq(self.previous),seq(self.snapshot())
        # Trim unchanged ends before diffing; repeated vocabulary in books otherwise
        # makes global alignment expensive. Retain local evidence at edit boundaries.
        a=0;b=0;limit=min(len(old),len(new))
        while a<limit and old[a]==new[a]:a+=1
        while b<limit-a and old[-1-b]==new[-1-b]:b+=1
        ends=len(old)-b,len(new)-b
        ops=[('equal',0,a,0,a)]
        if a<max(ends):
            m=difflib.SequenceMatcher(None,old[a:ends[0]],new[a:ends[1]])
            ops.extend((tag,i+a,j+a,k+a,l+a) for tag,i,j,k,l in m.get_opcodes())
        ops.append(('equal',ends[0],len(old),ends[1],len(new)))
        self.maps[name]=ops
        return ops

    def source_hint(self,item):
        ref=item.get('anchor') or {}
        if not ref or item.get('digest')!=self.previous.get('digest'):return
        name=ref['file'];i=ref['line']-1
        old=self.previous.get('sources',{}).get(name,[])
        if not 0<=i<len(old) or old[i]!=self.fingerprint(ref['text']):return
        try:
            src=self.p.source(name);lines=self.lines(src)
            for tag,a,b,c,d in self.alignment(name):
                if a<=i<b:
                    if tag=='equal':return src,c+i-a+1
                    if tag=='replace' and d-c<=32:
                        ranks=sorted((difflib.SequenceMatcher(None,ref['text'],norm(lines[n])).ratio(),n)
                                     for n in range(c,d))
                        if ranks and ranks[-1][0]>=.58 and (len(ranks)==1 or ranks[-1][0]-ranks[-2][0]>.12):
                            return src,ranks[-1][1]+1
                    return
        except (ValueError,OSError):return

    def aligned_word(self,item,ref):
        self.text_map()
        live=item.get('word') or ref
        idx=live.get('index',-1)
        old=self.previous.get('pdf',[])
        if (item.get('digest')!=self.previous.get('digest') or not 0<=idx<len(old)
                or old[idx]!=self.fingerprint(live['text'])):
            return self.locate_word(ref)
        hint=self.source_hint(item)
        projected=None
        if hint:
            try:projected=self.position(*hint)
            except (KeyError,ValueError,RuntimeError,OSError,subprocess.SubprocessError):pass
        candidates=self.tokens[live['text']]
        # Prefer the source line when two identical passages share the same PDF context.
        if projected and len(candidates)>1:
            pg,_,y=projected
            nearby=[j for j in candidates if self.words[j][1]==pg and abs(self.words[j][3]-y)<10]
            if len(nearby)==1 and len(candidates)>=live['count']:return self.words[nearby[0]]
        for tag,a,b,c,d in self.alignment():
            if not a<=idx<b:continue
            if tag=='equal':
                j=c+idx-a
                if len(candidates)>=live['count'] and (len(candidates)==live['count'] or b-a>=4):
                    if not projected or self.words[j][1]==projected[0]:
                        return self.words[j]
            # A single replacement between intact neighbours on the same
            # edited source line is distinguishable from deleting a repeated word.
            if (tag=='replace' and b-a==d-c==1 and live['count']==1 and not candidates and hint
                    and idx>=2 and b+2<=len(old) and c>=2 and d+2<=len(self.words)):
                new=self.snapshot()['pdf']
                if old[idx-2:idx]==new[c-2:c] and old[b:b+2]==new[d:d+2]:
                    return self.words[c]
            break
        if projected:
            pg,_,y=projected
            nearby=[j for j in candidates if self.words[j][1]==pg and abs(self.words[j][3]-y)<18]
            if len(nearby)==1 and len(candidates)>=live['count']:return self.words[nearby[0]]
        return self.locate_word(live) or self.locate_word(ref)

    def context(self,i):
        return [self.words[j][0] if 0<=j<len(self.words) else ''
                for j in (i-1,i+1,i-2,i+2,i-3,i+3,i-4,i+4)]

    def word_anchor(self,item):
        if item.get('board') or item.get('kind') in ('Board','Bookmark'):return
        pts=item['pts']
        xs,ys=pts[::3],pts[1::3]
        width,height=max(xs)-min(xs),max(ys)-min(ys)
        cx,cy=(max(xs)+min(xs))/2,(max(ys)+min(ys))/2
        self.text_map()
        choices=[]
        for i in self.pages[item['page']]:
            text,page,x,y,w,h=self.words[i]
            if abs(cx-x)>w/2+3 or abs(cy-y)>h/2+5:continue
            if width>w*1.65+12 or height>h*2.5+6:continue
            if width>8 and width<w*.45:continue
            choices.append((((cx-x)/max(4,w))**2+((cy-y)/max(4,h))**2,i))
        if not choices:return
        _,i=min(choices)
        text,page,x,y,_,_=self.words[i]
        item['word']=dict(index=i,text=text,x=x,y=y,context=self.context(i),count=len(self.tokens[text]))

    def locate_word(self,ref):
        self.text_map()
        candidates=self.tokens[ref['text']]
        if not candidates:return
        if len(candidates)==ref['count']==1:return self.words[candidates[0]]
        def score(i):
            return sum(weight for weight,a,b in zip((8,8,4,4,2,2,1,1),ref['context'],self.context(i)) if a and a==b)
        ranks=sorted(((score(i),i) for i in candidates),reverse=True)
        best,i=ranks[0]
        if best>=8 and (len(ranks)==1 or best-ranks[1][0]>=3):return self.words[i]

    def anchor(self,item,choose_word=True,source=True):
        if choose_word:self.word_anchor(item)
        p=item['page'];x,y=item['pts'][:2]
        near=[(abs(y-b),txt,a,b) for txt,loc in self.text_map().items()
              for pg,a,b in loc if pg==p and abs(y-b)<26]
        if near:
            _,txt,u,v=min(near)
            item['rendered']=dict(text=txt,x=u,y=v)

        if not source:return
        try:
            p=item['page'];x,y=item['pts'][:2]
            if item.get('word'):x,y=item['word']['x'],item['word']['y']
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

    def locate(self,a):
        src=self.p.source(a['file'])
        lines=self.lines(src)
        target=a['text']
        exact=[i for i,line in enumerate(lines) if norm(line)==target]
        if len(exact)==1:return src,exact[0]+1
        candidates=[]
        for i in exact or range(len(lines)):
            before=bool(a['before']) and i>0 and norm(lines[i-1])==a['before']
            after=bool(a['after']) and i+1<len(lines) and norm(lines[i+1])==a['after']
            if not (before or after):continue
            if not exact and (len(target)<12 or difflib.SequenceMatcher(None,target,norm(lines[i])).ratio()<.82):continue
            candidates.append((int(before)+int(after),i+1))
        candidates.sort(reverse=True)
        if candidates and (len(candidates)==1 or candidates[0][0]>candidates[1][0]):return src,candidates[0][1]
        raise ValueError('Ambiguous or changed source')

    def relocate(self,item):
        if item.get("digest")==self.hash:
            item.pop("orphan",None)
            if "index" not in (item.get("word") or {}):
                self.word_anchor(item)
                if item.get('word') and not item.get('geometry',{}).get('word'):item.pop('geometry',None)
            return
        if item.get("board"):
            item["digest"]=self.hash;return
        # Identical text AND geometry on the same page require no movement.
        # Re-index the word because earlier pages may have gained tokens.
        pg=str(item['page'])
        if (not item.get('orphan') and item.get('digest')==self.previous.get('digest')
                and self.previous.get('layout',{}).get(pg)
                and self.previous['layout'][pg]==self.snapshot()['layout'].get(pg)):
            item['digest']=self.hash
            if not item.get('anchor') and not item.get('word'):item.pop('geometry',None)
            self.anchor(item)
            return
        # A newly drawn stroke may be uploaded after a rebuild. Identify its
        # target in the original PDF, never using the new build's SyncTeX.
        old=self.recent.get(item.get('digest'))
        if old is not None and not any(item.get(k) for k in ('word','rendered','anchor')):
            from types import SimpleNamespace
            if getattr(self,'prior_digest',None)!=item['digest']:
                self.prior_digest=item['digest']
                self.prior=Review(SimpleNamespace(data=old),self.master,None,None)
            prior=self.prior
            prior.anchor(item,source=False)
            if item.get('word') or item.get('rendered'):item.pop('geometry',None)
        # Keep a fixed reference for each coordinate system. Switching from
        # rendered text to SyncTeX and back must not apply the same move twice.
        pts=item['pts']
        def signature():
            return digest(json.dumps([item['page'],list(map(float,pts))],separators=(',',':')).encode())
        base=item.get('geometry',{})
        if not base or base.get('last')!=signature():
            base=dict(points=pts[:],page=item['page'])
            for name in ('anchor','rendered','word'):
                if item.get(name):base[name]=item[name].copy()
            item['geometry']=base
        def place(page,x,y,ref):
            dx=x-ref['x'];dy=y-ref['y']
            for i in range(0,len(pts),3):
                pts[i]=base['points'][i]+dx
                pts[i+1]=base['points'][i+1]+dy
            item.update(page=page,digest=self.hash,orphan=False)
            base['last']=signature()
        word=base.get('word')
        if word:self.text_map()
        if word and self.words:
            result=self.aligned_word(item,word)
            if not result:
                # A changed tokenisation (e.g. hyphenation) can split a word.
                # Only trust an unchanged rendered line, not a nearby guess.
                line=base.get('rendered') or {}
                same=self.text_map().get(line.get('text'),[])
                if len(same)==1:
                    page,x,y=same[0]
                    place(page,x,y,line)
                    self.anchor(item)
                    return
                item['orphan']=True
                return
            _,page,x,y,_,_=result
            place(page,x,y,word)
            i=self.word_indices[page,x,y]
            token=self.words[i][0]
            item['word']=dict(index=i,text=token,x=x,y=y,context=self.context(i),count=len(self.tokens[token]))
            item.pop('anchor',None)
            item.pop('rendered',None)
            self.anchor(item,False)
            if 'anchor' not in base and item.get('anchor'):
                a=item['anchor']
                base['anchor']=dict(a,x=a['x']-(x-word['x']),y=a['y']-(y-word['y']))
            return
        rendered=base.get('rendered',{})
        matches=self.text_map().get(rendered.get('text'),[]) if rendered else []
        if len(matches)==1:
            page,x,y=matches[0]
            place(page,x,y,rendered)
            item.pop('anchor',None)
            item.pop('rendered',None)
            self.anchor(item)
            if 'anchor' not in base and item.get('anchor'):
                a=item['anchor'].copy()
                a.update(x=a['x']-(x-rendered['x']),y=a['y']-(y-rendered['y']))
                base['anchor']=a
            return
        try:
            if 'anchor' not in base and item.get('anchor'):
                a=item['anchor']
                base['anchor']=dict(a,x=a['x']-(pts[0]-base['points'][0]),y=a['y']-(pts[1]-base['points'][1]))
            ref=base['anchor']
            src,n=self.source_hint(item) or self.locate(ref)
            page,x,y=self.position(src,n,(item['page'],item.get('anchor',ref)['y']))
            place(page,x,y,ref)
            item['anchor']=dict(ref,line=n,x=x,y=y)
            if word:
                item['word']=dict(word,x=word['x']+x-ref['x'],y=word['y']+y-ref['y'],index=-1)
            item.pop('rendered',None)
        except (KeyError,ValueError,RuntimeError,OSError,subprocess.SubprocessError):
            item['orphan']=True

    def refresh(self):
        if self.last==self.p.rev:return
        self.cache.clear(); self.position.cache_clear(); self.rendered=None; self.revision_index=None
        self.hash=digest(self.p.data or b'')
        self.scan()
        if self.p.data:
            with self.transaction():
                for item in self.items.values(): self.relocate(item)
                self.p.check(self.p.rev)
        if self.p.data:
            self.recent[self.hash]=self.p.data
            self.recent.move_to_end(self.hash)
            while len(self.recent)>3:self.recent.popitem(last=False)
        self.last=self.p.rev
        self.version+=1

    def book(self,req=None):
        with self.p.lock:
            self.refresh()
            if req is not None:
                self.p.check(req['rev'])
                if req['key']!=self.key:raise ValueError('Different project')
                with self.transaction():
                    for k,item in req['changes'].items():
                        if not re.fullmatch('[a-zA-Z0-9_-]{1,80}',k):raise ValueError('Invalid ID')
                        if item is None:self.items.pop(k,None);continue
                        pts=item['pts']
                        if len(pts)<3 or len(pts)%3 or any(not isinstance(x,(int,float)) or abs(x)>1e6 for x in pts):raise ValueError('Invalid stroke')
                        if not item.get('anchor') and not item.get('rendered') and not item.get('word') and not item.get('orphan'):
                            item.pop('geometry',None)
                        if item.get('digest')!=self.hash:self.relocate(item)
                        elif not item.get("anchor") and not item.get("word") and not item.get("orphan") and not item.get("board"): self.anchor(item)
                        self.items[k]=item
                    self.p.check(req['rev'])
            return dict(key=self.key,digest=self.hash,items=self.items,index=self.index,frames=self.frames,version=self.version)

    def edit(self,item):
        a=item.get('anchor')
        if not a or item.get('orphan'):raise ValueError('Unmatched note; reattach in Leaf')
        src=self.p.source(a['file'])
        self.emit(event='edit',path=str(src),line=a['line'])
    def action(self,r):
        with self.p.lock:
            self.refresh()
            cmd=r['cmd']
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

