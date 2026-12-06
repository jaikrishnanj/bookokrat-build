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
    if shutil.which('pdftotext'):assert 'Double-tap' in v['rendered']['text'],v
    main.write_text(main.read_text().replace('\\input','Inserted.\\newpage\n\\input'))
    ch.write_text('% extra line\n'+ch.read_text())
    build()
    r=book()
    item=r.book()['items']['a']
    assert item['page']==3 and item['anchor']['line']==6,item
    r.action(dict(cmd='next'));assert events[-1]['line']==6
    ch.write_text(ch.read_text().replace('Double-tap this sentence to jump back to line five.', 'Replacement text.'))
    build()
    assert r.book()['items']['a']['orphan']
    assert json.loads((root/'main.leaf.json').read_text())['items']['a']['text']=='Check proof'
    print('PASS: sidecar survives restart, page 2 → 3, line 5 → 6, rewrite retained as unmatched')
    # Real PDF round trip: rendered anchor -> SyncTeX -> rendered anchor.
    ch.write_text(ch.read_text().replace('Replacement text.', 'Double-tap this sentence to jump back to line five.'))
    build()
    r=book()
    p.forward(ch,6)
    x,y=p.jump['x']+100,p.jump['y']+5
    original=[x,y,.5,x+2.31,y+8.17,.7]
    stroke=dict(kind='Pen',page=3,pts=original[:],digest=r.book()['digest'])
    r.book(dict(key=r.key,rev=p.rev,changes={'pen':stroke}))
    saved=ch.read_text()
    for cycle in range(3):
        ch.write_text(saved.replace('3cm','3.4cm').replace('this sentence to jump','this sentence to hop'))
        build()
        moved=book().book()['items']['pen']
        assert not moved.get('orphan') and moved['pts'][1]>y+10,moved
        ch.write_text(saved)
        build()
        restored=book().book()['items']['pen']
        assert restored['pts']==original,(restored['pts'],original)
    print('PASS: exact ink coordinates after three edit/revert cycles')
