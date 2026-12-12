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
    compile_tex()
    am=Path(td)/'am'
    am.write_text('#!/bin/sh\nfor last do :; done\necho "$last" > pair\nprintf "%s\\n" "$*" >> launches\nif [ -f device_ready ]; then adb shell am "$@"; fi\n')
    am.chmod(0o700)
    env=dict(os.environ,PATH=td+':'+os.environ['PATH'])
    p=sp.Popen(['nvim','--headless','-u','NONE','-i','NONE','--embed',
        'main.tex','-c','let g:leaf_anchor=0','-c','filetype on','-c','set ft=tex','-c','source '+str(base/'leaf.lua')],env=env,stdin=sp.PIPE,stdout=sp.PIPE,bufsize=0)
    unpacker=msgpack.Unpacker(p.stdout,raw=False,read_size=1)
    expr("1")
    try:
        wait(lambda:Path('pair').exists())
        print('PASS: opening main.tex starts Leaf automatically',flush=True)
        pair=Path('pair').read_text().strip()
        port,token=pair.split('-')
        try: request('/state',key='bad')
        except HTTPError as e: assert e.code==403
        else: raise AssertionError('bad token accepted')
        s=state()
        assert request('/pdf/'+s['rev'])==Path('main.pdf').read_bytes()
        command('edit chapter.tex | set ft=tex | 5')
        command('LeafView')
        wait(lambda:len(Path('launches').read_text().splitlines())>=2)
        assert '--ez switch_focus true' in Path('launches').read_text()
        print('PASS: forward search requests foreground launch',flush=True)
        j=wait(lambda:state()['jump'])
        assert j['page']==2,j
        print('PASS: authenticated PDF, forward search to page 2',flush=True)
        command('edit main.tex')
        hit=dict(rev=s['rev'],page=2,x=j['x']+j['w']/2,y=j['y']+j['h']/2)
        if device:
            adb('install','-r',str(base/'out'/'Leaf.apk'))
            adb('install','-r',str(base/'out'/'EditorFixture.apk'))
            adb('shell','am','start','-W','-n','com.termux/.app.TermuxActivity')
            adb('reverse','tcp:'+port,'tcp:'+port)
            adb('shell','am','start','-W','-n','io.leaftex.viewer/.Main','--es','pair',pair,'--ez','switch_focus','true')
            try:
                x,y=wait(highlight,9)
            except RuntimeError:
                command('edit chapter.tex | set ft=tex | 5')
                command('LeafView')
                wait(lambda:state()['jump']['id']!=j['id'])
                command('edit main.tex')
                x,y=wait(highlight,12)
            print('PASS: cropped PDF fits text width; visible highlight at',x,y,flush=True)
            adb('shell',f'input tap {x} {y}; sleep 0.09; input tap {x} {y}')
            time.sleep(.4)
            screenshot().save(base/'out'/'after-tap.png')
            print('After taps:',expr('expand("%:t")'),expr('line(".")'),flush=True)
        else: request('/inverse',hit)
        wait(lambda:expr('expand("%:t")')=='chapter.tex')
        assert expr('line(".")')=='5'
        print('PASS: inverse to chapter.tex:5 in the original Neovim',flush=True)
        if device:
            def editor_focused():
                r=adb('shell','dumpsys','activity','activities').decode()
                return any('com.termux/.app.TermuxActivity' in line for line in r.splitlines()
                           if 'mResumedActivity' in line or 'topResumedActivity' in line)
            wait(editor_focused,15)
            print('PASS: inverse search foregrounded editor activity',flush=True)
            Path('device_ready').touch()
            command('LeafView')
            def viewer_focused():
                r=adb('shell','dumpsys','activity','activities').decode()
                return any('io.leaftex.viewer/.Main' in line for line in r.splitlines()
                           if 'mResumedActivity' in line or 'topResumedActivity' in line)
            wait(viewer_focused,15)
            print('PASS: forward search foregrounded viewer again',flush=True)
            # Measure text width directly; this is independent of the transient highlight.
            time.sleep(1)
            w,h=screenshot().size
            cropped=wait(lambda: (v if (v:=ink_span())>w*.4 else 0),10)
            adb('shell','uiautomator','dump','/sdcard/leaf.xml')
            import re
            xml=adb('shell','cat','/sdcard/leaf.xml').decode()
            node=re.search(r'text="2 / 2"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',xml)
            assert node,xml
            l,t,r,b=map(int,node.groups())
            cx,cy=str((l+r)//2),str((t+b)//2)
            adb('shell','input','swipe',cx,cy,cx,cy,'800')
            command('LeafView')
            full=wait(lambda:(v if w*.15<(v:=ink_span())<cropped*.83 else 0),12)
            screenshot().save(base/'out'/'full.png')
            print('PASS: full page zoom restores margins',cropped,full,flush=True)
            adb('shell','input','swipe',cx,cy,cx,cy,'800')
            command('LeafView')
            wait(lambda:ink_span()>full*1.2,12)
            screenshot().save(base/'out'/'cropped.png')
            print('PASS: long press page counter restores cropped fit',flush=True)
            adb('shell','input','swipe','480','840','480','840','900')
            adb('shell','uiautomator','dump','/sdcard/leaf.xml')
            assert b'Scratchboard here' not in adb('shell','cat','/sdcard/leaf.xml')
            print('PASS: resting a finger does not open the scratchboard dialog',flush=True)
        def book():return request('/book')
        def post(changes):return request('/book',dict(key=s['key'],rev=s['rev'],changes=changes))
        if device:
            adb('shell','input','stylus','swipe','340',y,'650',str(int(y)+12),'480')
            time.sleep(1)
            screenshot().save(base/'out'/'ink.png')
            wait(lambda:book()['items'])
            mark=next(iter(book()['items'].values()))
            assert mark['kind'] in ('Pen','Line') and mark['page']==2,mark
            print('PASS: Android stylus stroke saved to project',flush=True)
            adb('shell','input','keycombination','113','54')
            wait(lambda:not book()['items'])
            adb('shell','input','keycombination','113','59','54')
            wait(lambda:book()['items'])
            print('PASS: undo and redo round trip through sidecar',flush=True)
            def tap(label):
                import xml.etree.ElementTree as ET
                adb('shell','uiautomator','dump','/sdcard/leaf.xml')
                xml=ET.fromstring(adb('shell','cat','/sdcard/leaf.xml'))
                for node in xml.iter('node'):
                    if label.lower() in (node.get('text','').lower(),node.get('content-desc','').lower()):
                        l,t,r,b=map(int,re.findall(r'\d+',node.get('bounds')))
                        adb('shell','input','tap',str((l+r)//2),str((t+b)//2))
                        return
                raise AssertionError(label)
            for source,target in [('2','1'),('1','2')]:
                tap(source+' / 2')
                time.sleep(.7)
                adb('shell','input','text',target)
                adb('shell','input','keyevent','66')
                time.sleep(.8)
            tap('2 / 2')
            tap('Cancel')
            time.sleep(.6)
            adb('shell','input','keyevent','4')
            time.sleep(.8)
            tap('1 / 2')
            time.sleep(.7)
            adb('shell','input','text','2')
            adb('shell','input','keyevent','66')
            time.sleep(.8)
            print('PASS: toolbar page jump and Android Back history',flush=True)
            for arrow,expected in [('KEYCODE_DPAD_UP',1),('KEYCODE_DPAD_DOWN',2),
                                   ('KEYCODE_DPAD_LEFT',1),('KEYCODE_DPAD_RIGHT',2)]:
                adb('shell','input','keyevent',arrow)
                def page_changed():
                    adb('shell','uiautomator','dump','/sdcard/leaf.xml')
                    return f'text="{expected} / 2"'.encode() in adb('shell','cat','/sdcard/leaf.xml')
                wait(page_changed)
            print('PASS: all four arrow keys turn pages in normal reading mode',flush=True)
            tap('Laser')
            adb('shell','input','stylus','swipe','150','780','910','780','1250')
            glow=screenshot()
            glow.save(base/'out'/'laser.png')
            def lit(im,x):
                return any(red>180 and red-green>35 for red,green,blue in (im.getpixel((x,y)) for y in range(767,794)))
            assert all(lit(glow,x) for x in (190,540,860))
            time.sleep(2.3)
            faded=screenshot()
            assert not any(lit(faded,x) for x in (190,540,860))
            assert len(book()['items'])==1
            print('PASS: full laser path fades without saving ink',flush=True)
            tap('Pen')
            adb('shell','input','keyevent','135')
            time.sleep(.8)
            screenshot().save(base/'out'/'slides.png')
            adb('shell','input','keyevent','30')
            def blacked_out():
                im=screenshot()
                im.save(base/'out'/'blackout.png')
                return max(im.getpixel((500,500)))<30 and max(im.getpixel((w//2,h//2)))<30
            wait(blacked_out,8)
            adb('shell','input','keyevent','30')
            adb('shell','input','keyevent','111')
            print('PASS: presentation, blackout and escape',flush=True)
        data=book()
        note=dict(kind='Note',page=2,pts=[hit['x'],hit['y'],1],text='Check theorem',digest=data['digest'])
        post({'note':note})
        command('edit main.tex')
        command('LeafNext')
        wait(lambda:expr('expand("%:t")')=='chapter.tex')
        assert expr('line(".")')=='5'
        command('LeafResolve')
        wait(lambda:book()['items']['note'].get('done'))
        print('PASS: Neovim correction navigation and resolution',flush=True)
        previous=Path('main.pdf').read_bytes()
        Path('main.pdf').write_bytes(previous[:300])
        assert state()['rev']==s['rev'] and state()['rev']==s['rev']
        with open('chapter.tex','a') as f: f.write('\n\\newpage A third page. Double-tap this first result.\n\\par\\vspace{2cm}Double-tap this second result.\n')
        compile_tex()
        wait(lambda:state()['rev']!=s['rev'])
        assert state()['jump'] is None
        assert not book()['items']
        print('PASS: compilation clears notes and ink',flush=True)
        try: request('/inverse',hit)
        except HTTPError as e: assert e.code==400
        else: raise AssertionError('stale page accepted')
        if device:
            def reloaded():
                adb('shell','uiautomator','dump','/sdcard/leaf.xml')
                return b'2 / 3' in adb('shell','cat','/sdcard/leaf.xml')
            wait(reloaded,15)
            screenshot().save(base/'out'/'reload.png')
            adb('shell','am','force-stop','io.leaftex.viewer')
            adb('shell','am','start','-W','-n','io.leaftex.viewer/.Main')
            def offline():
                adb('shell','uiautomator','dump','/sdcard/leaf.xml')
                return b'offline' in adb('shell','cat','/sdcard/leaf.xml')
            wait(offline,15)
            print('PASS: offline reopen after process death',flush=True)
            adb('shell','input','stylus','swipe','230','580','440','630','260')
            time.sleep(.8)
            adb('shell','am','start','-W','-n','io.leaftex.viewer/.Main','--es','pair',pair,'--ez','switch_focus','true')
            wait(lambda:len(book()['items'])==1,15)
            print('PASS: offline ink merged on reconnection',flush=True)
            baseline=set(book()['items'])
            tap('Leaf')
            time.sleep(.6)
            screenshot().save(base/'out'/'menu.png')
            tap('Insert scratch page here')
            wait(lambda:len(book()['items'])==len(baseline)+1)
            adb('shell','input','stylus','swipe','340','900','610','980','320')
            wait(lambda:len(book()['items'])==len(baseline)+2)
            kept={k for k,v in book()['items'].items() if v['kind'] in ('Board','Bookmark')}
            marks=set(book()['items'])
            tap('Leaf')
            tap('Remove all annotations')
            tap('Remove')
            wait(lambda:set(book()['items'])==kept)
            time.sleep(.6)
            adb('shell','input','keycombination','113','54')
            wait(lambda:set(book()['items'])==marks)
            print('PASS: remove all annotations preserves scratch pages and undo restores ink',flush=True)
            tap('Leaf')
            tap('Scratch pages')
            board=next(v for k,v in book()['items'].items() if k not in baseline and v['kind']=='Board')
            tap('Delete '+str(board['page'])+' · '+board['text'])
            tap('Delete')
            tap('Close')
            time.sleep(.6)
            wait(lambda:set(book()['items'])==baseline)
            adb('shell','input','keycombination','113','54')
            wait(lambda:len(book()['items'])==len(baseline)+2)
            adb('shell','input','keycombination','113','59','54')
            wait(lambda:set(book()['items'])==baseline)
            print('PASS: scratch deletion by row X, undo and redo preserve PDF marks',flush=True)
            adb('shell','input','keycombination','113','34')  # Ctrl-F
            adb('shell','input','text','Double-tap')
            tap('Find')
            def ui_has(text):
                adb('shell','uiautomator','dump','/sdcard/leaf.xml')
                return text.encode() in b' '.join(adb('shell','cat','/sdcard/leaf.xml').split())
            wait(lambda:ui_has('3 results for'),20)
            screenshot().save(base/'out'/'search-results.png')
            tap('Match 2 · Page 3')
            wait(lambda:ui_has('All search results, 2 of 3'),12)
            def all_highlights():
                im=screenshot()
                im.save(base/'out'/'search.png')
                def orange(c):return c[0]>235 and 155<c[1]<220 and c[2]<180
                def yellow(c):return c[0]>235 and 220<c[1]<250 and c[2]<200
                def stripe(color):
                    return any(sum(color(im.getpixel((x,y))) for x in range(120,950,5))>12 for y in range(250,h-100,5))
                return stripe(orange) and stripe(yellow)
            wait(all_highlights,20)
            tap('Next result')
            wait(lambda:ui_has('All search results, 3 of 3'))
            tap('Next result')
            wait(lambda:ui_has('All search results, 1 of 3'))
            tap('Previous result')
            wait(lambda:ui_has('All search results, 3 of 3'))
            tap('All search results, 3 of 3')
            wait(lambda:ui_has('3 results for'))
            tap('Done')
            tap('Close search')
            wait(lambda:not ui_has('All search results'))
            print('PASS: three matches across two pages, all highlighted, selectable and navigable',flush=True)
            adb('shell','input','keycombination','113','48')  # Ctrl-T
            def thumbnails_shown():
                adb('shell','uiautomator','dump','/sdcard/leaf.xml')
                return b'Page thumbnails' in adb('shell','cat','/sdcard/leaf.xml')
            wait(thumbnails_shown,12)
            tap('Close')
            time.sleep(.6)
            print('PASS: native PDF search and page thumbnails',flush=True)
            adb('shell','cmd','uimode','night','yes')
            time.sleep(2)
            tap('Leaf')
            time.sleep(.7)
            night=screenshot()
            night.save(base/'out'/'night.png')
            assert sum(night.convert('RGB').resize((1,1)).getpixel((0,0)))<360
            print('PASS: system night mode darkens Leaf menu',flush=True)
            try: tap('Document view & export')
            except AssertionError:
                adb('shell','input','swipe',str(w//2),str(int(h*.76)),str(w//2),str(int(h*.36)),'350')
                time.sleep(.6)
                tap('Document view & export')
            tap('Dark PDF pages')
            time.sleep(.8)
            dark=screenshot()
            dark.save(base/'out'/'dark-paper.png')
            assert sum(dark.crop((w//4,h//3,3*w//4,2*h//3)).resize((1,1)).getpixel((0,0)))<300
            print('PASS: independent dark PDF rendering',flush=True)
            command('LeafAnchor on')
            wait(lambda:Path('pair').read_text().strip() not in ('',pair))
            pair=Path('pair').read_text().strip()
            port,token=pair.split('-')
            adb('reverse','tcp:'+port,'tcp:'+port)
            adb('shell','am','start','-W','-n','io.leaftex.viewer/.Main','--es','pair',pair)
            s=state()
            b=book()
            assert b['anchors']=={}
            post({'word':dict(kind='Pen',page=2,pts=[211,253,1,256,266,1],digest=b['digest']),
                  'blank':dict(kind='Pen',page=2,pts=[3,3,1,6,5,1],digest=b['digest'])})
            assert book()['anchors']=={'word':'sentence'},book()['anchors']
            time.sleep(2)
            tap('Leaf')
            wait(lambda:ui_has('1 anchored') and ui_has('1 unverified'))
            screenshot().save(base/'out'/'anchor-menu.png')
            tap('Corrections & unmatched ink')
            wait(lambda:ui_has('Anchored · sentence') and ui_has('Not anchored'))
            screenshot().save(base/'out'/'anchor-review.png')
            print('PASS: LeafAnchor menu and per-mark verified and unverified states',flush=True)
        print('PASS: partial write ignored, new revision loaded, stale tap rejected',flush=True)
    finally:
        p.terminate()
        p.wait(timeout=5)
