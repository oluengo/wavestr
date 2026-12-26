"""WAV-011: la página /live/ descarta eventos falsificados o que no son los pedidos.

Uso: python3 web/tests/live_page.py site
Sirve site/ en localhost y sustituye los relays por uno de mentira que manda: el directo bueno, uno más nuevo
con la firma rota, otro de otro autor y otro con otra «d». Debe salir el título del bueno.
"""
import http.server, json, shutil, socketserver, subprocess, sys, threading, pathlib

site = pathlib.Path(sys.argv[1]).resolve()
web = pathlib.Path(__file__).resolve().parents[1]
# Eventos firmados con nostr-tools (node).
gen = subprocess.run(['node', '--input-type=module', '-e', """
import { finalizeEvent, generateSecretKey, getPublicKey } from 'nostr-tools/pure'
import * as nip19 from 'nostr-tools/nip19'
const sk = generateSecretKey(), pk = getPublicKey(sk), other = generateSecretKey()
const good = finalizeEvent({ kind: 30311, created_at: 1000, tags: [['d', 'show'], ['title', 'Directo bueno'], ['status', 'live']], content: '' }, sk)
const fake = { ...finalizeEvent({ kind: 30311, created_at: 2000, tags: [['d', 'show'], ['title', 'FALSO firma'], ['status', 'live']], content: '' }, sk) }
fake.tags = [['d', 'show'], ['title', 'FALSO firma cambiada'], ['status', 'live']]
const stranger = finalizeEvent({ kind: 30311, created_at: 3000, tags: [['d', 'show'], ['title', 'FALSO otro autor']], content: '' }, other)
const otherD = finalizeEvent({ kind: 30311, created_at: 4000, tags: [['d', 'otra'], ['title', 'FALSO otra d']], content: '' }, sk)
const naddr = nip19.naddrEncode({ kind: 30311, pubkey: pk, identifier: 'show', relays: [] })
console.log(JSON.stringify({ naddr, events: [good, fake, stranger, otherD] }))
"""], cwd=web, capture_output=True, text=True, check=True)
data = json.loads(gen.stdout)

class Quiet(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *a, **k): super().__init__(*a, directory=str(site), **k)
    def log_message(self, *a): pass
srv = socketserver.ThreadingTCPServer(('127.0.0.1', 0), Quiet)
threading.Thread(target=srv.serve_forever, daemon=True).start()

from playwright.sync_api import sync_playwright
with sync_playwright() as p:
    b = p.chromium.launch(channel='chrome') if shutil.which('google-chrome') else p.chromium.launch()
    page = b.new_page()
    def relay(ws):
        def on_msg(m):
            msg = json.loads(m)
            if msg[0] != 'REQ': return
            sub, f = msg[1], msg[2]
            for e in data['events']:
                if e['kind'] in f.get('kinds', [e['kind']]): ws.send(json.dumps(['EVENT', sub, e]))
            ws.send(json.dumps(['EOSE', sub]))
        ws.on_message(on_msg)
    page.route_web_socket('**', relay)
    page.goto(f"http://localhost:{srv.server_address[1]}/live/#{data['naddr']}")
    page.wait_for_selector('h1', timeout=15000)
    title = page.inner_text('h1')
    b.close()
srv.shutdown()
print('título:', title)
if 'Directo bueno' not in title:
    print('FALLA: la página enseña un evento falsificado'); sys.exit(1)
print('OK: descarta firma rota, otro autor y otra «d»')
