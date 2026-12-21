"""Leaf: one stdio child per Neovim, one loopback viewer per child."""
import json, os, secrets, shutil, subprocess, sys, threading
from pathlib import Path
from review import Review
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

out = threading.Lock()
def emit(**event):
    with out:
        print(json.dumps(event), flush=True)

def sync(root, *args):
    env = {k:v for k,v in os.environ.items() if k not in ('SYNCTEX_EDITOR','SYNCTEX_VIEWER')}
    p = subprocess.run(['synctex', *args], cwd=root, env=env, timeout=5,
                       capture_output=True, text=True, errors='replace')
    fields = {}
    boxes=[]
    for line in p.stdout.partition('SyncTeX result begin')[2].splitlines():
        key, sep, val = line.partition(':')
        if sep:
            fields.setdefault(key, val)
            if key=='Page':boxes.append({})
            if boxes and key in ('Page','h','v','H'):boxes[-1][key]=val
    if not fields:
        raise ValueError("No SyncTeX match. Compile with -synctex=1 and try a line of text.")
    if boxes:fields['_boxes']=boxes
    return fields

class Project:
    def __init__(self, root, pdf):
        self.root = Path(root).resolve()
        self.pdf = Path(pdf).resolve()
        self.lock = threading.RLock()
        self.rev = self.jump = self.stamp = self.pending = None
        self.data = None

    def stamp_now(self):
        info = self.pdf.stat()
        return info.st_ino, info.st_mtime_ns, info.st_size

    def update(self, immediate=False):
        with self.lock:
            try:
                s = self.stamp_now()
                if s == self.stamp:
                    self.pending = None
                    return
                if not immediate and s != self.pending:
                    self.pending = s
                    return
                data = self.pdf.read_bytes()
                if s != self.stamp_now() or not data.startswith(b'%PDF-') or b'%%EOF' not in data[-2048:]:
                    return
                self.stamp, self.data = s, data
                self.rev, self.jump = secrets.token_hex(10), None
            except OSError:
                pass

    def source(self, path):
        src = (self.root / path).resolve()
        if not src.is_relative_to(self.root) or not src.is_file() or src.suffix.lower() not in ('.tex','.ltx','.tikz','.sty','.cls'):
            raise ValueError('Destination is outside the project or not a TeX source.')
        return src

    def check(self, rev):
        if not self.rev or self.rev != rev or self.stamp_now() != self.stamp:
            raise ValueError('PDF changed or missing. Compile, then retry.')

    def forward(self, path, line):
        with self.lock:
            self.update(True)
            self.check(self.rev)
            src = self.source(path)
            f = sync(self.root, 'view','-i',f'{int(line)}:0:{src}','-o',str(self.pdf))
            self.check(self.rev)
            self.jump = dict(id=secrets.token_hex(8), page=int(f['Page']),
                             x=float(f['h']), y=float(f['v'])-float(f['H']),
                             w=float(f['W']), h=float(f['H']))

    def inverse(self, req):
        with self.lock:
            self.check(req['rev'])
            p, x, y = int(req['page']), float(req['x']), float(req['y'])
            if not (1 <= p <= 1000000 and 0 <= x <= 100000 and 0 <= y <= 100000):
                raise ValueError('Invalid position')
            f = sync(self.root,'edit','-o',f'{p}:{x:.4f}:{y:.4f}:{self.pdf}')
            src = self.source(f['Input'])
            self.check(req['rev'])
            line = max(1, int(f['Line']))
            emit(event='edit',path=str(src),line=line)
            return dict(ok=True,message=f'{src.name} : {line}')

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args): pass
    def reply(self, code, obj):
        data = obj if isinstance(obj, bytes) else json.dumps(obj).encode()
        self.send_response(code)
        self.send_header('Content-Type','application/pdf' if isinstance(obj,bytes) else 'application/json')
        self.send_header('Content-Length',str(len(data)))
        self.send_header('Cache-Control','no-store')
        self.end_headers()
        self.wfile.write(data)

    def route(self):
        if not secrets.compare_digest(self.headers.get('Authorization','').encode(), ('Bearer '+token).encode()):
            return self.reply(403,{})
        p = project
        if self.command == 'GET' and self.path == '/state':
            p.update()
            with p.lock:
                obj = dict(name=p.pdf.name, rev=p.rev or '', jump=p.jump,key=review.key,version=review.version)
            return self.reply(200,obj)
        if self.command == 'GET' and self.path.startswith('/pdf/'):
            with p.lock:
                data = p.data if p.rev and self.path == '/pdf/'+p.rev else None
            return self.reply(200,data) if data else self.reply(409,{})
        if self.command=='GET' and self.path=='/book':
            return self.reply(200,review.book())
        if self.command=='POST' and self.path in ('/book','/action'):
            size=int(self.headers.get('Content-Length','0'))
            if not 0<size<=32000000:raise ValueError('Request too large')
            r=json.loads(self.rfile.read(size))
            return self.reply(200,review.book(r) if self.path=='/book' else review.action(r))
        if self.command == 'POST' and self.path == '/inverse':
            size = int(self.headers.get('Content-Length','0'))
            if not 0 < size <= 1024: raise ValueError('Invalid request')
            return self.reply(200,p.inverse(json.loads(self.rfile.read(size))))
        self.reply(404,{})

    def do_GET(self):
        try: self.route()
        except (ConnectionError, TimeoutError): pass
        except Exception as exc: self.reply(400,dict(message=str(exc)))
    do_POST = do_GET
    timeout = 6

if __name__ == '__main__':
    if not shutil.which('synctex'):
        sys.exit('Missing synctex. Install the TeX Live binaries in Termux.')
    project = Project(*sys.argv[1:3])
    project.update(True)
    review=Review(project,sys.argv[3] if len(sys.argv)>3 else project.pdf.with_suffix('.tex'),sync,emit,experimental='--anchor' in sys.argv[4:])
    token = secrets.token_hex(16)
    http = ThreadingHTTPServer(('127.0.0.1',0),Handler)
    threading.Thread(target=http.serve_forever,daemon=True).start()
    emit(event='ready',port=http.server_port,token=token)
    for line in sys.stdin:
        try:
            r = json.loads(line)
            if r['cmd'] == 'view':
                project.forward(r['path'],r['line'])
                emit(event='view')
            elif r['cmd']=='moves' and review.experimental:
                with project.lock:review.moves.update(r['marks'])
            elif r['cmd']=='pin' and review.experimental:
                with project.lock:
                    import leafanchor
                    src=project.source(r['path'])
                    line=src.read_text().splitlines()[r['row']]
                    x=len(line.encode()[:r['start']].decode())
                    u=len(line.encode()[:r['endcol']].decode())
                    if not line[x:u] or review.lines(src)[r['row']]!=line:raise ValueError('Compile the saved selection first')
                    review.pin=leafanchor.describe(review,(src,r['row'],x,u))
                    emit(event='info',message='Pinned for the next stroke or Attach: '+line[x:u])
            elif r['cmd'] == 'stop': break
            else: review.action(r)
        except Exception as e: emit(event='error',message=str(e))
