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
    if shutil.which('pdftotext'):
        import math
        def target(r):
            r.text_map()
            return next(w for i,w in enumerate(r.words) if w[0]=='sentence' and r.words[i+1][0]=='to')
        r=book()
        data=r.book()
        _,page,x,y,w,h=target(r)
        pts=[]
        for k in range(33):
            angle=k*math.pi/16
            pts.extend([x+(w/2+3)*math.cos(angle),y+(h/2+2)*math.sin(angle),.7])
        mark=dict(kind='Pen',page=page,pts=pts[:],digest=data['digest'])
        r.book(dict(key=r.key,rev=p.rev,changes={'circle':mark}))
        assert mark['word']['text']=='sentence' and mark['word']['count']==2
        for change in ['new ', 'some additional words in the middle of the paragraph to force a line break ',r'\newpage ']:
            ch.write_text(saved.replace('Double-tap this',change+'Double-tap this'))
            build()
            r=book()
            moved=r.book()['items']['circle']
            _,pg,u,v,_,_=target(r)
            assert not moved.get('orphan') and moved['page']==pg
            assert abs(moved['pts'][0]-pts[0]-(u-x))<1e-6 and abs(moved['pts'][1]-pts[1]-(v-y))<1e-6
            assert (pg,u,v)!=(page,x,y)
        ch.write_text(saved.replace('this sentence to','this phrase to'))
        build()
        assert book().book()['items']['circle']['orphan']
        ch.write_text(saved)
        build()
        restored=book().book()['items']['circle']
        assert not restored.get('orphan') and restored['pts']==pts
        print('PASS: circled repeated word follows horizontal edits, wrap and page break; deletion and exact recovery')
        # Both occurrences have identical four-word windows. The source line
        # and the surrounding document sequence distinguish the second one.
        passage='Here we consider a function with a simple pole.'
        source='First example.\n'+passage+'\n\\par\\vspace{2cm}\nSecond example.\n'+passage+'\n\\par\nThe selected mapping is holomorphic on the disk.\n'
        ch.write_text(source)
        build()
        r=book();data=r.book();r.text_map()
        def circle(text):
            _,pg,x,y,w,h=r.words[r.tokens[text][-1]]
            return dict(kind='Pen',page=pg,pts=[x-w/2,y-h/2,1,x+w/2,y+h/2,1],digest=data['digest'])
        changes={'repeat':circle('function'),'replace':circle('holomorphic')}
        r.book(dict(key=r.key,rev=p.rev,changes=changes))
        def check_target(key,text):
            r=book();item=r.book()['items'][key];r.text_map()
            _,pg,x,y,_,_=r.words[r.tokens[text][-1]]
            pts=item['pts']
            assert not item.get('orphan') and item['page']==pg and abs((pts[0]+pts[3])/2-x)<.001 and abs((pts[1]+pts[4])/2-y)<.001,item
        ch.write_text(source.replace('Second example.', 'Second example.\\newpage\nAn additional line.\\par').replace('holomorphic','analytic'))
        build()
        check_target('repeat','function')
        check_target('replace','analytic')
        ch.write_text(source)
        build()
        check_target('repeat','function')
        check_target('replace','holomorphic')
        print('PASS: identical word windows, source insertion, one-word replacement and reversal across restarts')
        # Android can still have pending ink when the next PDF is published.
        r=book();data=r.book()
        late=circle('holomorphic')
        ch.write_text(source.replace('The selected',r'\newpage The selected'))
        build()
        r.book()
        r.book(dict(key=r.key,rev=p.rev,changes={'pending':late}))
        check_target('pending','holomorphic')
        assert not late.get('orphan')
        print('PASS: delayed Android ink anchored to the PDF it was drawn on')
        before=r.book()['items']['pending']
        original=before['pts'][:]
        # Re-open the companion so this must use persisted layout information.
        ch.write_text(ch.read_text()+r'\newpage Unrelated material on a later page.')
        build()
        r=book()
        after=r.book()['items']['pending']
        assert after['pts']==original and not after.get('orphan') and after['digest']==r.hash
        print('PASS: unrelated page edit preserves exact ink across a companion restart')
        from unittest.mock import patch
        ch.write_text(ch.read_text()+r'\par Another unrelated sentence.')
        build()
        with patch('review.shutil.which',return_value=None):
            after=book().book()['items']['pending']
            assert not after.get('orphan') and after['pts']==original,after
        print('PASS: missing PDF extraction falls back to SyncTeX')
