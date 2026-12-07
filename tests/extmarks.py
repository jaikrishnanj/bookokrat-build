"""Run from project root; set DEVICE=1 for an attached adb emulator."""
import msgpack, json, os, shutil, subprocess as sp, tempfile, time, urllib.request as http
from pathlib import Path
from urllib.error import HTTPError

base=Path.cwd()
device=os.environ.get('DEVICE')=='1'
def run(*a): return sp.check_output(a,stderr=sp.STDOUT)
def adb(*a): return run('adb',*a)
def wait(fn,timeout=12):
    end=time.monotonic()+timeout
    while time.monotonic()<end:
        result=fn()
        if result: return result
        time.sleep(.12)
    raise RuntimeError("Timeout: "+repr(fn))
def compile_tex():
    run('pdflatex','-interaction=nonstopmode','-halt-on-error','-synctex=1','main.tex')
def expr(s):
    p.stdin.write(msgpack.packb([0,1,'nvim_eval',[s]]))
    p.stdin.flush()
    while True:
        rsp=next(unpacker)
        if rsp[0]==1:
            assert rsp[2] is None,rsp
            return str(rsp[3]).strip()
def command(s): expr('execute('+json.dumps(s)+')')
def request(path,data=None,key=None):
    req=http.Request('http://127.0.0.1:'+port+path,headers={'Authorization':'Bearer '+(key or token)},
                     data=None if data is None else json.dumps(data).encode())
    with http.build_opener(http.ProxyHandler({})).open(req,timeout=5) as f:
        return f.read() if path.startswith('/pdf/') else json.load(f)
def state(): return request('/state')
def screenshot():
    import io
    from PIL import Image
    return Image.open(io.BytesIO(adb('exec-out','screencap','-p'))).convert('RGB')
def highlight():
    im=screenshot()
    im.save(base/'out'/'viewer.png')
    w,h=im.size
    pts=[y for y in range(h//8,h) if (lambda r,g,b:r>235 and 185<g<245 and 110<b<200)(*im.getpixel((w//2,y)))]
    if pts:
        y=pts[len(pts)//2]
        amber=lambda r,g,b:r>235 and 185<g<245 and 110<b<200
        span=max(sum(amber(*im.getpixel((x,row))) for x in range(w)) for row in pts)
        # Text block should fill most of the screen, rather than ~65% on full page.
        if span>0.80*w: return str(w//2),str(y)
def ink_span():
    im=screenshot()
    w,h=im.size
    dark=im.convert('L').point(lambda v:255 if v<105 else 0)
    # Exclude the header, navigation bar and page numbers on isolated rows.
    return max((row.getbbox()[2]-row.getbbox()[0] for y in range(int(.13*h),int(.95*h))
                if (row:=dark.crop((0,y,w,y+1))).getbbox()),default=0)
with tempfile.TemporaryDirectory() as td:
    root=Path(td)/'paper with spaces'
    root.mkdir()
    for f in (base/'demo').glob('*.tex'): shutil.copy(f,root)
    os.chdir(root)
    with open('chapter.tex','a') as f:f.write('\nA formula $x^2+y^2$ goes here.\n')
    compile_tex()
    am=Path(td)/'am'
    am.write_text('#!/bin/sh\nfor last do :; done\necho "$last" > pair\nprintf "%s\\n" "$*" >> launches\nif [ -f device_ready ]; then adb shell am "$@"; fi\n')
    am.chmod(0o700)
    env=dict(os.environ,PATH=td+':'+os.environ['PATH'])
    p=sp.Popen(['nvim','--headless','-u','NONE','-i','NONE','--embed',
        'main.tex','-c','let g:vimtex_view_automatic=1','-c','filetype on','-c','set ft=tex','-c','source '+str(base/'leaf.lua')],env=env,stdin=sp.PIPE,stdout=sp.PIPE,bufsize=0)
    unpacker=msgpack.Unpacker(p.stdout,raw=False,read_size=1)
    expr("1")
    try:
        wait(lambda:Path('pair').exists())
        assert expr("g:vimtex_view_automatic")=="0"
        print('PASS: opening main.tex starts Leaf automatically',flush=True)
        pair=Path('pair').read_text().strip()
        port,token=pair.split('-')
        try: request('/state',key='bad')
        except HTTPError as e: assert e.code==403
        else: raise AssertionError('bad token accepted')
        s=state()
        assert request('/pdf/'+s['rev'])==Path('main.pdf').read_bytes()
        command('edit chapter.tex | set ft=tex | 5')
        def book():return request('/book')
        d=book()
        mark=dict(kind='Pen',page=2,pts=[210,253,1,257,266,1],digest=d['digest'])
        request('/book',dict(rev=s['rev'],key=s['key'],changes={'circle':mark}))
        def ext():
            return expr("luaeval('vim.api.nvim_buf_get_extmarks(0,vim.api.nvim_get_namespaces().LeafAnchor,0,-1,{})')")
        wait(lambda:ext()!='[]')
        print('PASS: Neovim received extmark',ext(),flush=True)
        command("lua vim.api.nvim_buf_set_text(0,4,0,4,0,{'Extra preceding words. '})")
        command('write')
        compile_tex()
        wait(lambda:state()['rev']!=s['rev'])
        item=book()['items']['circle']
        assert book()['anchors']['circle']=='sentence'
        assert not item.get('orphan') and item['pts'][0]>290,item
        print('PASS: live extmark moved the ink after compilation',flush=True)

        command("normal! G0")
        command("call setpos(\"'<\", [0,line('$'),12,0])")
        command("call setpos(\"'>\", [0,line('$'),18,0])")
        command("'<,'>LeafPin")
        wait(lambda:'Pinned for the next stroke' in expr("execute('messages')"))
        d=book()
        request('/book',dict(rev=state()['rev'],key=s['key'],changes={'math':dict(kind='Pen',page=2,pts=[180,395,1,216,403,1],digest=d['digest'])}))
        a=json.loads(Path('main.leafanchor.json').read_text())['tracks']['math']
        assert a['text']=='x^2+y^2',a
        assert book()['anchors']['math']=='x^2+y^2'
        print('PASS: explicit formula anchor using LeafPin',flush=True)
        b=book()
        request('/book',dict(rev=state()['rev'],key=b['key'],changes={'blank':dict(kind='Pen',page=2,pts=[2,2,1,5,4,1],digest=b['digest'])}))
        b=book()
        assert 'blank' in b['items'] and 'blank' not in b['anchors']
        print('PASS: saved mark on blank paper does not report verified',flush=True)
    finally:
        p.terminate()
        p.wait(timeout=5)
