"""Exercise pinning a previously unmatched mark, recompiling and log navigation."""
import sys, tempfile, subprocess, shutil
from pathlib import Path
sys.path.insert(0,str(Path.cwd()))
from leaf import Project, Review, sync
import leafanchor
with tempfile.TemporaryDirectory() as folder:
    root=Path(folder)
    for f in Path('demo').glob('*.tex'):shutil.copy(f,root)
    p=Project(root,root/'main.pdf')
    def build():
        subprocess.run(['pdflatex','-halt-on-error','-synctex=1','main.tex'],cwd=root,check=True,stdout=subprocess.DEVNULL)
        p.update(True)
    build()
    events=[]
    r=Review(p,root/'main.tex',sync,lambda **e:events.append(e),experimental=True)
    d=r.book()
    item=dict(kind='Pen',page=1,pts=[5,4,1,10,4,1],digest=d['digest'],orphan=True)
    r.book(dict(rev=p.rev,key=r.key,changes={'pen':item}))
    request=dict(cmd='attach',id='pen',rev=p.rev)
    try:r.action(request)
    except ValueError:pass
    else:raise AssertionError('missing pin')
    src=root/'chapter.tex'
    n,line=next((i,l) for i,l in enumerate(r.lines(src)) if 'sentence to jump' in l)
    x=line.index('sentence')
    r.pin=leafanchor.describe(r,(src,n,x,x+8))
    assert r.action(request)['page']==2
    assert r.book()['anchors']['pen']=='sentence'
    src.write_text(src.read_text().replace('Double-tap',r'\newpage Double-tap'))
    build()
    mark=r.book()['items']['pen']
    assert mark['page']==3 and not mark['orphan'] and mark['pts'][3]-mark['pts'][0]==5,mark
    p.pdf.with_suffix('.log').write_text('(./chapter.tex\n! Missing $ inserted.\nl.5 abc\nLaTeX Warning: Label on input line 3.\n)\n../escape.tex:8: test')
    entries=r.action(dict(cmd='diagnostics'))['entries']
    assert [e['line'] for e in entries]==[5,3,0],entries
    r.action(dict(cmd='diagnostic',index=0,entry=entries[0]))
    assert events[-1]==dict(event='edit',path=str(src),line=5)
    print('PASS manual pin, reflow, diagnostics and project boundary')
