// PWA opcional: guarda la app (HTML, JS, CSS, iconos) para abrirla rápido y sin conexión.
// Lo demás (relays, radios, carátulas) va siempre a la red.
// El dominio (oluengo.github.io) es compartido con Usus, Tansu…: este service worker solo toca sus cachés («wavestr-…»).
// La compilación (vite.config.js) rellena la versión, el número de compilación y la lista de JS/CSS con hash.
const VERSION = '__WAVESTR_VERSION__'
const BUILD = '__WAVESTR_BUILD__'
const ASSETS = /*__WAVESTR_ASSETS__*/ []
const PREFIX = 'wavestr-app-'
const CACHE = PREFIX + VERSION + '-' + BUILD
const SHELL = ['./', './index.html', './icon.svg', './icon-192.png', './manifest.webmanifest']

self.addEventListener('install', e => {
  self.skipWaiting()
  e.waitUntil(caches.open(CACHE).then(c => c.addAll([...SHELL, ...ASSETS])))
})

// Borra solo las copias anteriores de Wavestr; nunca las de otras apps del mismo dominio.
self.addEventListener('activate', e => e.waitUntil(
  caches.keys()
    .then(ks => Promise.all(ks.filter(k => k.startsWith('wavestr-') && k !== CACHE).map(k => caches.delete(k))))
    .then(() => self.clients.claim()),
))

self.addEventListener('fetch', e => {
  const u = new URL(e.request.url)
  if (e.request.method !== 'GET' || u.origin !== location.origin) return
  // Red primero (para tener siempre la última versión); si falla, la copia guardada de Wavestr.
  e.respondWith(
    fetch(e.request)
      .then(r => { if (r.ok) { const copy = r.clone(); caches.open(CACHE).then(c => c.put(e.request, copy)) } return r })
      .catch(() => caches.open(CACHE).then(c => c.match(e.request, { ignoreSearch: e.request.mode === 'navigate' })
        .then(r => r || (e.request.mode === 'navigate' ? c.match('./index.html') : undefined))
        .then(r => r || Response.error()))),
  )
})
