"""WAV-009: fallos menores y accesibilidad de la web y la landing.

Uso: python3 web/tests/web_minor.py web/dist site
- Búsqueda: una respuesta vieja que llega tarde no pisa la última.
- Dos pestañas: lo que guarda una (biblioteca) lo ve la otra sin recargar.
- Nombres accesibles: botones ⋮ y volumen; el reproductor pequeño sin botón dentro de botón, con teclado.
- Landing: #relDate no es un enlace vacío si la API falla; la galería se recorre con teclado.
"""
import http.server, io, json, math, shutil, socketserver, struct, sys, threading, pathlib, time, urllib.parse, wave
from playwright.sync_api import sync_playwright

dist, site = pathlib.Path(sys.argv[1]).resolve(), pathlib.Path(sys.argv[2]).resolve()
def serve(d):
    class Q(http.server.SimpleHTTPRequestHandler):
        def __init__(self, *a, **k): super().__init__(*a, directory=str(d), **k)
        def log_message(self, *a): pass
    s = socketserver.ThreadingTCPServer(('127.0.0.1', 0), Q); threading.Thread(target=s.serve_forever, daemon=True).start()
    return s, f'http://localhost:{s.server_address[1]}/'
s1, app_url = serve(dist); s2, site_url = serve(site)

def station(i, name):
    return {'stationuuid': f'u{i}', 'name': name, 'url_resolved': f'https://radio.example/{i}.mp3', 'url': f'https://radio.example/{i}.mp3',
            'codec': 'MP3', 'bitrate': 128, 'hls': 0, 'tags': '', 'countrycode': 'ES', 'country': 'Spain', 'votes': 1, 'lastcheckok': 1, 'favicon': ''}
buf = io.BytesIO()
with wave.open(buf, 'wb') as w:
    w.setnchannels(1); w.setsampwidth(2); w.setframerate(8000)
    w.writeframes(b''.join(struct.pack('<h', int(3000 * math.sin(i / 5))) for i in range(8000 * 20)))
WAV = buf.getvalue()
fails = []
def check(cond, msg):
    print(('OK   ' if cond else 'FALLA ') + msg)
    if not cond: fails.append(msg)

async def search_race():
    from playwright.async_api import async_playwright
    import asyncio
    async with async_playwright() as p:
        b = await (p.chromium.launch(channel='chrome') if shutil.which('google-chrome') else p.chromium.launch())
        ctx = await b.new_context(locale='es-ES')
        async def outside(route):
            u = route.request.url
            if u.startswith(app_url): return await route.continue_()
            name = (urllib.parse.parse_qs(urllib.parse.urlparse(u).query).get('name') or [''])[0]
            if name == 'rock':
                await asyncio.sleep(2.5); return await route.fulfill(json=[station(1, 'VIEJA rock')], headers={'access-control-allow-origin': '*'})
            if name == 'rockabilly': return await route.fulfill(json=[station(2, 'NUEVA rockabilly')], headers={'access-control-allow-origin': '*'})
            return await route.fulfill(json=[], headers={'access-control-allow-origin': '*'})
        await ctx.route('**/*', outside)
        await ctx.route_web_socket('wss://**', lambda ws: None)
        a = await ctx.new_page(); await a.goto(app_url); await a.wait_for_selector('nav button', timeout=15000)
        await a.get_by_role('button', name='Radios').first.click()
        box = a.get_by_placeholder('Busca')
        await box.fill('rock'); await a.wait_for_timeout(700)
        await box.fill('rockabilly'); await a.wait_for_timeout(4500)
        body = await a.inner_text('body')
        await b.close()
        return 'NUEVA rockabilly' in body and 'VIEJA rock' not in body
import asyncio
check(asyncio.run(search_race()), 'búsqueda: la respuesta vieja no pisa la última')

with sync_playwright() as p:
    args = ['--autoplay-policy=no-user-gesture-required']
    b = p.chromium.launch(channel='chrome', args=args) if shutil.which('google-chrome') else p.chromium.launch(args=args)
    ctx = b.new_context(locale='es-ES')
    def outside(route):
        u = route.request.url
        if u.startswith(app_url) or u.startswith(site_url): return route.continue_()
        q = urllib.parse.parse_qs(urllib.parse.urlparse(u).query)
        name = (q.get('name') or [''])[0]
        if name == 'rock':   # la búsqueda vieja: llega tarde
            time.sleep(2.5); return route.fulfill(json=[station(1, 'VIEJA rock')], headers={'access-control-allow-origin': '*'})
        if name == 'rockabilly':
            return route.fulfill(json=[station(2, 'NUEVA rockabilly')] * 1, headers={'access-control-allow-origin': '*'})
        if u.endswith('.mp3'): return route.fulfill(status=200, body=WAV, headers={'content-type': 'audio/wav', 'access-control-allow-origin': '*'})
        if 'api.github.com' in u: return route.fulfill(status=503, body='')
        return route.fulfill(json=[], headers={'access-control-allow-origin': '*'})
    ctx.route('**/*', outside)
    ctx.route_web_socket('wss://**', lambda ws: None)

    a = ctx.new_page(); a.goto(app_url); a.wait_for_selector('nav button', timeout=15000)
    # Dos pestañas
    bpage = ctx.new_page(); bpage.goto(app_url); bpage.wait_for_selector('nav button', timeout=15000)
    bpage.get_by_role('button', name='Favoritos').first.click()
    lib = {'v': 1, 'folders': [{'id': 'f1', 'name': 'Carpeta de la otra pestaña'}], 'favorites': [], 'imported': []}
    a.evaluate("l => localStorage.setItem('wavestr.library', JSON.stringify(l))", lib)
    bpage.wait_for_timeout(800)
    check('Carpeta de la otra pestaña' in bpage.inner_text('body'), 'dos pestañas: la otra ve la biblioteca guardada sin recargar')

    # Nombres accesibles de ⋮
    menus = bpage.locator('button[aria-haspopup="menu"]')
    names = [menus.nth(i).get_attribute('aria-label') or '' for i in range(menus.count())]
    check(len(names) >= 2 and all(n.strip() for n in names), f'botones ⋮ con nombre: {names}')

    # Reproductor pequeño y volumen: suena una emisora (de mentira) y se mira el mini reproductor
    a.set_viewport_size({'width': 390, 'height': 800}); a.reload(); a.wait_for_selector('nav button')
    a.get_by_role('button', name='Radios').first.click()
    box = a.get_by_placeholder('Busca'); box.fill('rockabilly'); box.dispatch_event('input'); a.wait_for_timeout(1500)
    a.get_by_text('NUEVA rockabilly').first.click(); a.wait_for_timeout(800)
    if a.locator('.sheet').count(): a.keyboard.press('Escape')
    close = a.get_by_title('Minimizar')
    if close.count(): close.first.click()
    nested = a.evaluate("document.querySelectorAll('button button, button [role=button]').length")
    check(nested == 0, f'sin botón dentro de botón ({nested})')
    mini = a.locator('.mini')
    if mini.count():
        btn = mini.locator('button[aria-label]').last
        lab = btn.get_attribute('aria-label')
        a.wait_for_timeout(1500); lab = btn.get_attribute('aria-label')
        btn.focus(); a.keyboard.press('Enter'); a.wait_for_timeout(800)
        lab2 = btn.get_attribute('aria-label')
        check(lab != lab2, f'play/pausa del reproductor pequeño con teclado ({lab} → {lab2})')
    else: check(False, 'no aparece el reproductor pequeño')
    a.locator('.mini .open').click(); a.wait_for_timeout(500)
    vol = a.locator('input[type=range]')
    check(vol.count() > 0 and bool(vol.first.get_attribute('aria-label')), 'control de volumen con nombre')

    # Landing
    l = ctx.new_page(); l.goto(site_url); l.wait_for_timeout(1500)
    empty = l.evaluate("[...document.querySelectorAll('a')].filter(a => !a.textContent.trim() && !a.querySelector('img,svg') && !a.getAttribute('aria-label')).map(a => a.id || a.href)")
    check(not empty, f'landing sin enlaces vacíos con la API caída ({empty})')
    g = l.locator('#gallery')
    check(g.get_attribute('tabindex') == '0', 'galería enfocable')
    g.focus(); x0 = g.evaluate('e => e.scrollLeft'); l.keyboard.press('ArrowRight'); l.keyboard.press('ArrowRight'); l.wait_for_timeout(500)
    check(g.evaluate('e => e.scrollLeft') > x0 or g.evaluate('e => e.scrollWidth <= e.clientWidth'), 'galería: las flechas la recorren')
    b.close()
s1.shutdown(); s2.shutdown()
if fails: print('FALLA:', len(fails)); sys.exit(1)
print('OK: WAV-009')
