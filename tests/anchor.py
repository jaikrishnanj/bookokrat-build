"""Run in repo root: python tests/anchor.py [number of rebuilds]."""
import os,sys,shutil,subprocess,tempfile,math,json
from pathlib import Path
sys.path.insert(0,str(Path.cwd()))
from leaf import Project,Review,sync
import leafanchor as la
with tempfile.TemporaryDirectory() as td:
    root=Path(td)/'paper with spaces';root.mkdir()
    for f in Path('demo').glob('*.tex'):shutil.copy(f,root)
    main=root/'main.tex';chapter=root/'chapter.tex'
    p=Project(root,root/'main.pdf')
    def compile():
        subprocess.run(['pdflatex','-halt-on-error','-synctex=1','main.tex'],cwd=root,check=True,stdout=subprocess.DEVNULL)
        p.update(True)
    def review():return Review(p,main,sync,lambda **k:None,experimental=True)
    compile();r=review();d=r.book()
    def circle(x,y):
        pts=[]
        for i in range(33):
            t=i*math.pi/16;pts.extend([x+24*math.cos(t),y+7*math.sin(t),.7])
        return dict(kind='Pen',page=2,pts=pts,digest=d['digest'])
    mark=circle(233.54,259.5)
    r.book(dict(rev=p.rev,key=r.key,changes={'circle':mark}))
    assert r.tracks['circle']['text']=='sentence',r.tracks
    original=mark['pts'][:]
    source=chapter.read_text()
    print('PASS: a freehand circle selects sentence in an included source',flush=True)
    count=int(sys.argv[1]) if len(sys.argv)>1 else 6
    for i in range(count):
        prefix=('More words here. '*(i%8))+('\\newpage ' if i%3==1 else '')+('\\vspace{'+str(i%19)+'pt} ')
        chapter.write_text(source.replace('Double-tap',prefix+'Double-tap').replace('3cm',str(2+i%4)+'cm'))
        compile();r=review()
        item=r.book()['items']['circle']
        assert not item.get('orphan'),(i,r.measured)
        import xml.etree.ElementTree as ET
        xml=subprocess.check_output(['pdftotext','-bbox',str(p.pdf),'-'])
        targets=[(n,(float(w.get('xMin'))+float(w.get('xMax')))/2,float(w.get('yMax'))) for n,pg in enumerate(ET.fromstring(xml).findall('.//{*}page'),1) for w in pg.findall('.//{*}word') if w.text=='sentence']
        pg,x,y=targets[-1]
        assert pg==item['page'] and abs(item['pts'][0]-24-x)<1 and abs(item['pts'][1]-y)<10,(i,item['pts'][:2],targets)
    print('PASS:',count,'verified rebuilds with independent PDF word coordinates',flush=True)
    chapter.write_text(source.replace('sentence to jump','replacement to jump'))
    compile();assert review().book()['items']['circle']['orphan']
    chapter.write_text(source);compile()
    assert review().book()['items']['circle']['pts']==original
    assert not (root/'main.leaf.json').exists()
    print('PASS: deletion, exact restoration, isolated review')

    r=review();r.book()
    original_pdf=p.pdf.read_bytes()
    header=la.HEADER
    try:
        la.HEADER+=r'\setlength{\textwidth}{100pt}'+'\n'
        la.measure(r,[(chapter,4,16,24)])
        assert r.warned and not r.measured[(chapter,4,16,24)]
        assert p.pdf.read_bytes()==original_pdf and chapter.read_text()==source
    finally:la.HEADER=header
    print('PASS: altered typesetting rejected, original files unchanged')

    # A rejected upload must not leak earlier edits from its batch.
    r=review();b=r.book()
    try:
        r.book(dict(rev=p.rev,key=r.key,changes={'circle':None,'bad id':None}))
        raise AssertionError('invalid ID accepted')
    except ValueError:pass
    assert 'circle' in r.book()['items'] and 'circle' in r.tracks
    # A late stroke cannot safely be shown at its former coordinates.
    late=circle(220,260);late['digest']='previous'
    sheet=dict(late,board='sheet')
    result=r.book(dict(rev=p.rev,key=r.key,changes={'late':late,'scratch':sheet}))
    assert result['items']['late']['orphan']
    assert result['items']['scratch']['digest']==b['digest']
    assert not result['items']['scratch'].get('orphan')
    print('PASS: atomic rejection and late PDF and scratch strokes')
    # Reuse verified positions only on a byte-identical PDF and identical source.
    import unittest.mock as mock
    st=p.pdf.stat()
    os.utime(p.pdf,ns=(st.st_atime_ns,st.st_mtime_ns+10000000))
    p.update(True)
    with mock.patch.object(la,'probe',side_effect=AssertionError('redundant probe')):
        b=r.book()
        assert b['anchors']['circle']=='sentence'
    with mock.patch.object(la,'probe',wraps=la.probe) as probe:
        batch={str(i):dict(circle(233.54,259.5),digest=b['digest']) for i in range(8)}
        out=r.book(dict(rev=p.rev,key=r.key,changes=batch))
        assert probe.call_count==1 and all(out['anchors'][k]=='sentence' for k in batch)
    print('PASS: identical rebuild reused; eight simultaneous marks verified in one probe')
