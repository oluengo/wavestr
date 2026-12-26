"""WAV-011: la CSP de la web deja pasar radio, HLS, directo (relays) y zap, y bloquea scripts ajenos.

Uso: python3 web/tests/csp.py web/dist
Las peticiones de fuera se contestan en local (sin red): radio (audio https), HLS (MediaSource por blob: y worker blob:),
relay (wss:), LNURL del zap (https:) e imágenes (https:).
"""
import http.server, io, json, math, shutil, socketserver, struct, sys, threading, pathlib, wave
from playwright.sync_api import sync_playwright

dist = pathlib.Path(sys.argv[1]).resolve()
class Quiet(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *a, **k): super().__init__(*a, directory=str(dist), **k)
    def log_message(self, *a): pass
srv = socketserver.ThreadingTCPServer(('127.0.0.1', 0), Quiet)
threading.Thread(target=srv.serve_forever, daemon=True).start()
base = f'http://localhost:{srv.server_address[1]}/'

buf = io.BytesIO()
with wave.open(buf, 'wb') as w:
    w.setnchannels(1); w.setsampwidth(2); w.setframerate(8000)
    w.writeframes(b''.join(struct.pack('<h', int(3000 * math.sin(i / 5))) for i in range(8000)))
WAV = buf.getvalue()
PNG = bytes.fromhex('89504e470d0a1a0a0000000d49484452000000010000000108060000001f15c4890000000d49444154789c6360000002000154a24f5d0000000049454e44ae426082')

fails, violations = [], []
with sync_playwright() as p:
    args = ['--autoplay-policy=no-user-gesture-required']
    b = p.chromium.launch(channel='chrome', args=args) if shutil.which('google-chrome') else p.chromium.launch(args=args)
    page = b.new_page()
    def outside(route):
        u = route.request.url
        if u.startswith(base): return route.continue_()
        if u.endswith('.wav'): return route.fulfill(status=200, body=WAV, headers={'content-type': 'audio/wav', 'access-control-allow-origin': '*'})
        if u.endswith('.png'): return route.fulfill(status=200, body=PNG, headers={'content-type': 'image/png'})
        if 'lnurlp' in u: return route.fulfill(status=200, json={'tag': 'payRequest', 'callback': 'https://pay.example/cb', 'allowsNostr': True}, headers={'access-control-allow-origin': '*'})
        return route.fulfill(status=200, json=[], headers={'access-control-allow-origin': '*'})
    page.route('**/*', outside)
    page.route_web_socket('wss://**', lambda ws: ws.on_message(lambda m: ws.send(json.dumps(['EOSE', json.loads(m)[1]]))))
    page.add_init_script("document.addEventListener('securitypolicyviolation', e => (window.__csp = window.__csp || []).push(e.violatedDirective + ' ' + e.blockedURI))")
    page.goto(base)
    page.wait_for_selector('#app *', timeout=15000)
    r = page.evaluate("""async () => {
      const out = {}
      const a = new Audio('https://radio.example/stream.wav'); out.radio = await a.play().then(() => 'ok', e => 'error ' + e.name)
      const ms = new MediaSource(); const v = document.createElement('video'); v.src = URL.createObjectURL(ms)
      out.hls = await new Promise(r => { ms.addEventListener('sourceopen', () => r('ok'), { once: true }); setTimeout(() => r('no sourceopen'), 3000) })
      out.worker = await new Promise(r => { try { const w = new Worker(URL.createObjectURL(new Blob(['postMessage(1)'], { type: 'text/javascript' }))); w.onmessage = () => r('ok'); w.onerror = () => r('error') } catch (e) { r('error ' + e.name) } setTimeout(() => r('timeout'), 3000) })
      out.relay = await new Promise(r => { const ws = new WebSocket('wss://relay.example'); ws.onopen = () => { ws.send(JSON.stringify(['REQ', 's', {}])) }; ws.onmessage = () => { r('ok'); ws.close() }; ws.onerror = () => r('error'); setTimeout(() => r('timeout'), 3000) })
      out.zap = await fetch('https://getalby.com/.well-known/lnurlp/oscar').then(r => r.json()).then(j => j.tag, e => 'error ' + e)
      out.img = await new Promise(r => { const i = new Image(); i.onload = () => r('ok'); i.onerror = () => r('error'); i.src = 'https://img.example/logo.png' })
      out.evalBlocked = (() => { try { eval('1'); return false } catch { return true } })()
      out.foreignScript = await new Promise(r => { const s = document.createElement('script'); s.src = 'https://evil.example/x.js'; s.onload = () => r('loaded'); s.onerror = () => r('blocked'); document.head.appendChild(s) })
      return out
    }""")
    violations = page.evaluate('window.__csp || []')
    b.close()
srv.shutdown()
print('resultado:', r)
for k in ('radio', 'hls', 'worker', 'relay', 'img'):
    if r[k] != 'ok': fails.append(f'{k}: {r[k]}')
if r['zap'] != 'payRequest': fails.append(f"zap: {r['zap']}")
if not r['evalBlocked']: fails.append('eval no bloqueado (¿falta la CSP?)')
if r['foreignScript'] != 'blocked': fails.append('script de fuera no bloqueado')
expected = [v for v in violations if 'evil.example' in v or v.startswith('script-src') and 'eval' in v]
unexpected = [v for v in violations if v not in expected]
if unexpected: fails.append('CSP bloquea: ' + '; '.join(unexpected))
if fails: print('FALLA:', ' · '.join(fails)); sys.exit(1)
print('OK: radio, HLS (blob), relay, zap e imágenes pasan; eval y scripts de fuera, bloqueados')
