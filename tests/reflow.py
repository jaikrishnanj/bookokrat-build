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
