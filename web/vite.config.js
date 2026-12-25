import { defineConfig } from 'vite'
import { svelte } from '@sveltejs/vite-plugin-svelte'
import { readFileSync } from 'node:fs'

// Versión de Wavestr (la misma que el APK y el PC): sale de app/build.gradle.kts.
const version = readFileSync(new URL('../app/build.gradle.kts', import.meta.url), 'utf8').match(/wavestrVersion\s*=\s*"([^"]+)"/)?.[1] ?? 'dev'

// Se publica en https://oluengo.github.io/wavestr/app/ (GitHub Pages del repo).
export default defineConfig({
  base: './',
  plugins: [svelte()],
  define: { __WAVESTR_VERSION__: JSON.stringify(version) },
  build: { outDir: 'dist', assetsDir: 'assets', sourcemap: false, target: 'es2022' },
})
