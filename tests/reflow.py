from pathlib import Path
import sys, tempfile, shutil, subprocess,json
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from leaf import Project,sync,Review
with tempfile.TemporaryDirectory() as td:
    root=Path(td)
    for f in Path('demo').glob('*.tex'):shutil.copy(f,root)
    main=root/'main.tex'
    ch=root/'chapter.tex'
    p=Project(root,root/'main.pdf')
    events=[]
    def build():
        subprocess.run(['pdflatex','-halt-on-error','-synctex=1','main.tex'],cwd=root,stdout=subprocess.DEVNULL,check=True)
        p.update(True)
    build()
    def book():return Review(p,main,sync,lambda **v:events.append(v))
    r=book()
    (root/'main.nav').write_text(r'\headcommand {\beamer@framepages {1}{2}}')
    d=r.book()
    assert d['frames']==[[1,2]],d['frames']
    assert any('second page' in e['title'] for e in d['index'])
    print('PASS: Beamer frame grouping and included-file outline')
    p.forward(ch,5)
    x,y=p.jump['x']+100,p.jump['y']+5
    v=dict(kind='Note',text='Check proof',page=2,pts=[x,y,1],digest=d['digest'])
    r.book(dict(key=r.key,rev=p.rev,changes={'a':v}))
    assert v['anchor']['line']==5,v
    def put(changes):
        return r.book(dict(key=r.key,rev=p.rev,changes=changes))
    def mark(kind,**extra):
        return dict(kind=kind,page=2,pts=[x,y,1],digest=d['digest'],**extra)
    put({'pen':mark('Pen'),'highlight':mark('Highlighter'),'scratch':mark('Board'),
         'onboard':mark('Pen',board='scratch'),'bookmark':mark('Bookmark'),
         'lost':mark('Pen',orphan=True),'resolved':mark('Note',done=True)})
    before=book().book()
    assert len(before['items'])==8
    assert before['digest']==d['digest']
    original=p.pdf.read_bytes()
    p.pdf.write_bytes(original)
    import os
    os.utime(p.pdf,ns=(p.stamp[1]+2000000000,)*2)
    p.update(True)
    kept={'scratch','bookmark'}
    assert set(r.book()['items'])==kept
    assert set(put({'late':mark('Pen')})['items'])==kept
    print('PASS: identical rebuild clears all ink, including scratch ink, and rejects old uploads')
    d=r.book()
    put({'new':mark('Pen')})
    assert 'new' in book().book()['items']
    ch.write_text(ch.read_text()+'\nNew text.\n')
    build()
    r=book()
    assert set(r.book()['items'])==kept
    print('PASS: changed build clears annotations even across restart; bookmarks and scratch sheets survive')
