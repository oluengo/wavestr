import { defineConfig } from 'vite'
import { svelte } from '@sveltejs/vite-plugin-svelte'
import { readFileSync, writeFileSync, existsSync } from 'node:fs'
import { createHash } from 'node:crypto'

// Versión de Wavestr (la misma que el APK y el PC): sale de app/build.gradle.kts.
const version = readFileSync(new URL('../app/build.gradle.kts', import.meta.url), 'utf8').match(/wavestrVersion\s*=\s*"([^"]+)"/)?.[1] ?? 'dev'

// Service worker: versión, número de compilación y lista de JS/CSS con hash para guardarlos al instalar.
function swManifest() {
  let assets = []
  return {
    name: 'wavestr-sw-manifest',
    apply: 'build',
    generateBundle(_, bundle) {
      assets = Object.keys(bundle).filter(f => /\.(js|css)$/.test(f)).sort().map(f => './' + f)
    },
    closeBundle() {
      const sw = new URL('./dist/sw.js', import.meta.url)
      if (!existsSync(sw)) return
      const build = createHash('sha256').update(assets.join('\n')).digest('hex').slice(0, 10)
      const out = readFileSync(sw, 'utf8')
        .replace('__WAVESTR_VERSION__', version)
        .replace('__WAVESTR_BUILD__', build)
        .replace('/*__WAVESTR_ASSETS__*/ []', JSON.stringify(assets))
      writeFileSync(sw, out)
    },
  }
}

// CSP (WAV-011), como la de Mimamori: solo scripts propios. Se deja pasar lo que la app necesita de fuera:
// radios y directos (https y HLS por blob:), imágenes (logos, carátulas, perfiles), relays (wss:) y LNURL/NWC (https:).
// Solo en la compilación: el servidor de desarrollo de Vite necesita scripts en línea.
export const CSP = [
  "default-src 'self'",
  "script-src 'self'",
  "style-src 'self' 'unsafe-inline'",
  "img-src 'self' https: data: blob:",
  "media-src 'self' https: blob:",
  "connect-src 'self' https: wss:",
  "font-src 'self' data:",
  "worker-src 'self' blob:",
  "manifest-src 'self'",
  "object-src 'none'",
  "base-uri 'none'",
  "form-action 'none'",
].join('; ')
function csp() {
  return {
    name: 'wavestr-csp',
    apply: 'build',
    transformIndexHtml: html => html.replace('<meta charset="utf-8" />', `<meta charset="utf-8" />\n  <meta http-equiv="Content-Security-Policy" content="${CSP}" />`),
  }
}

// Se publica en https://oluengo.github.io/wavestr/app/ (GitHub Pages del repo).
export default defineConfig({
  base: './',
  plugins: [svelte(), swManifest(), csp()],
  define: { __WAVESTR_VERSION__: JSON.stringify(version) },
  build: { outDir: 'dist', assetsDir: 'assets', sourcemap: false, target: 'es2022' },
})
