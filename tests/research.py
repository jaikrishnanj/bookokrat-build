"""Regression tests for 1.6, run in the repository root."""
import shutil, sys, subprocess, tempfile
from pathlib import Path
sys.path.insert(0,str(Path.cwd()))
from leaf import Project, Review, sync
import leafanchor

with tempfile.TemporaryDirectory() as folder:
    root=Path(folder)
    for src in Path('demo').glob('*.tex'):shutil.copy(src,root)
    master=root/'main.tex'
    src=root/'chapter.tex'
    src.write_text(src.read_text()+r'''
\par An inline formula $a^2+b^2$ here.
\begin{equation}
   E = m c^2
\end{equation}
''')
    p=Project(root,master.with_suffix('.pdf'))
    def build():
        subprocess.run(['pdflatex','-halt-on-error','-synctex=1','main.tex'],cwd=root,check=True,stdout=subprocess.DEVNULL)
        p.update(True)
    build()
    r=Review(p,master,sync,lambda **e:None,experimental=True)
    book=r.book()
    n,row=next((i,line) for i,line in enumerate(r.lines(src)) if 'sentence to jump' in line)
    x=row.index('sentence')
    span=(src,n,x,x+8)
    leafanchor.measure(r,[span])
    pg,l,b,u=r.measured[span]
    out=r.action(dict(cmd='excerpt',page=pg,rev=p.rev,points=[[(l+u)/2,b-3]],text='sentence'))
    assert out['file']=='chapter.tex' and out['choices'][0]=='sentence',out
    print('PASS selected text matched in included source')
    line=next(i+1 for i,t in enumerate(r.lines(src)) if 'E = m' in t)
    page,x0,y0=r.position(src,line)
    out=r.action(dict(cmd='excerpt',page=page,rev=p.rev,points=[[305,y0-3]],text=''))
    assert any('E = m c^2' in value and 'begin{equation}' in value for value in out['choices']),out
    print('PASS display equation recovered via SyncTeX')
    line=next(i for i,t in enumerate(r.lines(src)) if 'inline formula' in t)
    formula='$a^2+b^2$'
    start=r.lines(src)[line].index(formula)
    key=(src,line,start,start+len(formula))
    leafanchor.measure(r,[key])
    pg,l,b,u=r.measured[key]
    highlight=dict(kind='Highlighter',page=pg,pts=[l,b-4,1,u,b-4,1],digest=book['digest'])
    auto=r.book(dict(key=r.key,rev=p.rev,changes={'math':highlight}))
    assert auto['anchors'].get('math')==formula,auto['anchors']
    assert auto['items']['math']['anchor']['line']==line+1
    r.book(dict(key=r.key,rev=p.rev,changes={'math':None}))
    print('PASS automatic inline formula anchoring with a source-aware highlight')
    sections=r.action(dict(cmd='chapters'))['entries']
    assert [e['page'] for e in sections]==[1,2],sections
    print('PASS section page ranges')
    def mark(v):return dict(kind='Pen',page=1,pts=[v,1,.7,v+10,4,.8],digest=book['digest'],orphan=True)
    r.book(dict(key=r.key,rev=p.rev,changes={'a':mark(1),'b':mark(14)}))
    r.pin=leafanchor.describe(r,span)
    try:r.action(dict(cmd='attach',ids=['a','missing'],rev=p.rev))
    except ValueError:pass
    else:raise AssertionError('Missing group member')
    assert r.book()['items']['a']['orphan'] and r.pin
    r.action(dict(cmd='attach',ids=['a','b'],rev=p.rev))
    for page in (2,3):
        if page==3:
            src.write_text(src.read_text().replace('Double-tap',r'\newpage Double-tap'))
            build()
        result=r.book()
        assert result['anchors']=={'a':'sentence','b':'sentence'}
        a,b=[result['items'][k] for k in ('a','b')]
        assert a['page']==b['page']==page and abs(b['pts'][0]-a['pts'][0]-13)<.01
    print('PASS atomic group anchoring with offsets retained across page break')
    src.write_text(r'''\begin{frame}
\note{First {nested}
line}
\end{frame}
\begin{frame}
\note<2>{Second}
\end{frame}''')
    parser=Review(p,master,sync,lambda **e:None)
    parser.scan()
    assert parser.notes=={'1':'First {nested}\nline','2':'Second'},parser.notes
    print('PASS nested and multiline presenter notes in included file')
