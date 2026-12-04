"""Serve the private PWA on loopback only; no provider proxies or credential handling."""
from functools import partial
from http.server import ThreadingHTTPServer, SimpleHTTPRequestHandler
from pathlib import Path
if __name__ == '__main__':
    root = Path(__file__).resolve().parent
    app = root / ('dist' if (root / 'dist' / 'index.html').exists() else 'app')
    server = ThreadingHTTPServer(('127.0.0.1', 8765), partial(SimpleHTTPRequestHandler, directory=str(app)))
    print('Infinite Prompts: http://127.0.0.1:8765/', flush=True)
    server.serve_forever()
