// WAV-009: país por el idioma del dispositivo con Intl.Locale(...).maximize().region.
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { guessCountry } from '../src/lib/radio.ts'

const old = (lang: string) => { const p = lang.split('-'); return (p[1] || (p[0] === 'ca' ? 'ES' : p[0] === 'en' ? 'GB' : p[0] || 'ES')).toUpperCase() }

test('país por idioma', () => {
  // Antes: «ja» → «JA», «ko» → «KO», «zh» → «ZH» (no son países) y «en» → «GB».
  assert.equal(old('ja'), 'JA'); assert.equal(old('ko'), 'KO')
  const cases: Record<string, string> = { es: 'ES', ca: 'ES', 'es-MX': 'MX', 'pt-BR': 'BR', ja: 'JP', ko: 'KR', zh: 'CN', 'zh-TW': 'TW', en: 'US', 'en-GB': 'GB', '': 'ES' }
  for (const [l, c] of Object.entries(cases)) assert.equal(guessCountry(l), c, l)
})
