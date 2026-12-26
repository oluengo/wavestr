// WAV-008: solo cuentan los recibos de zap firmados por el servidor Lightning de quien cobra.
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { onlyGenuine } from '../src/lib/zapcheck.ts'

test('recibos falsos o sin servidor conocido no suman', async () => {
  const S = 'a'.repeat(64), F = 'f'.repeat(64)
  const zaps = [
    { id: 'ok', amountSats: 1000, recipient: 'host', signer: S },
    { id: 'falso', amountSats: 21_000_000, recipient: 'host', signer: F },
    { id: 'sin-lnurl', amountSats: 50, recipient: 'otro', signer: S },
    { id: 'sin-p', amountSats: 7, signer: S },
  ]
  assert.equal(zaps.reduce((n, z) => n + z.amountSats, 0), 21_001_057) // antes: se sumaba todo
  const ok = await onlyGenuine(zaps, async r => (r === 'host' ? S.toUpperCase() : null))
  assert.deepEqual(ok.map(z => z.id), ['ok'])
})
