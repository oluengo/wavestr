"""WAV-007: con Usus y Tansu ya abiertas en el mismo dominio, abrir Wavestr, cortar la red y comprobar que abren las tres.

Uso: python3 web/tests/sw_offline.py web/dist
Monta un «oluengo.github.io» de mentira en localhost con /usus/, /tansu/ (service workers sencillos con su
propia caché, como los de esas apps) y /wavestr/app/ (la compilación de la web).
"""
import http.server, shutil, socketserver, sys, tempfile, threading, pathlib
from playwright.sync_api import sync_playwright

dist = pathlib.Path(sys.argv[1]).resolve()
root = pathlib.Path(tempfile.mkdtemp())
for app in ('usus', 'tansu'):
    d = root / app
    d.mkdir()
    (d / 'index.html').write_text(f"""<!doctype html><title>{app}</title><h1 id=ok>{app} ok</h1>
<script>navigator.serviceWorker.register('./sw.js')</script>""")
    (d / 'sw.js').write_text(f"""const C = '{app}-v3'
self.addEventListener('install', e => {{ self.skipWaiting(); e.waitUntil(caches.open(C).then(c => c.addAll(['./', './index.html']))) }})
self.addEventListener('activate', e => e.waitUntil(self.clients.claim()))
self.addEventListener('fetch', e => e.respondWith(fetch(e.request).catch(() => caches.open(C).then(c => c.match(e.request, {{ ignoreSearch: true }})))))""")
shutil.copytree(dist, root / 'wavestr' / 'app')

class Quiet(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *a, **k): super().__init__(*a, directory=str(root), **k)
    def log_message(self, *a): pass
srv = socketserver.ThreadingTCPServer(('127.0.0.1', 0), Quiet)
threading.Thread(target=srv.serve_forever, daemon=True).start()
base = f'http://localhost:{srv.server_address[1]}'

def ready(page):
    page.wait_for_function("navigator.serviceWorker.controller !== null || navigator.serviceWorker.ready.then(() => true)", timeout=15000)
    page.evaluate("navigator.serviceWorker.ready")
    page.wait_for_timeout(500)

fails = []
with sync_playwright() as p:
    b = p.chromium.launch(channel='chrome') if shutil.which('google-chrome') else p.chromium.launch()
    ctx = b.new_context()
    page = ctx.new_page()
    for app in ('usus', 'tansu'):
        page.goto(f'{base}/{app}/'); ready(page)
    page.goto(f'{base}/wavestr/app/'); ready(page)
    page.wait_for_selector('nav, main, .tabs, button', timeout=15000)
    caches = page.evaluate("caches.keys()")
    print('cachés:', caches)
    ctx.set_offline(True)
    for app in ('usus', 'tansu'):
        try:
            page.goto(f'{base}/{app}/', timeout=8000)
            if page.locator('#ok').count() == 0: fails.append(f'{app}: no abre sin conexión')
        except Exception as e:
            fails.append(f'{app}: no abre sin conexión ({type(e).__name__})')
    try:
        page.goto(f'{base}/wavestr/app/', timeout=8000)
        page.wait_for_selector('nav, main, .tabs, button', timeout=8000)
    except Exception as e:
        fails.append(f'wavestr: no abre sin conexión ({type(e).__name__})')
    b.close()
srv.shutdown()
if fails:
    print('FALLA:', '; '.join(fails)); sys.exit(1)
print('OK: Usus, Tansu y Wavestr abren sin conexión; cachés:', ', '.join(caches))
