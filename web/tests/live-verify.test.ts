// WAV-011: la página /live/ comprueba id y firma de cada evento (site/live/verify.js, sin dependencias).
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { finalizeEvent, generateSecretKey } from 'nostr-tools/pure'

(globalThis as any).window = globalThis
new Function(readFileSync(new URL('../../site/live/verify.js', import.meta.url), 'utf8'))()
const verify = (globalThis as any).verifyEvent as (e: unknown) => Promise<boolean>

test('acepta eventos buenos y descarta los falsificados', async () => {
  for (let i = 0; i < 10; i++) {
    const e = finalizeEvent({ kind: 30311, created_at: 1_700_000_000 + i, tags: [['d', 'x' + i], ['title', 'T "' + i + '"\n']], content: 'hola ñ ' + i }, generateSecretKey())
    assert.equal(await verify(e), true)
    assert.equal(await verify({ ...e, content: e.content + '!' }), false)
    assert.equal(await verify({ ...e, tags: [['d', 'otro']] }), false)
    const other = finalizeEvent({ kind: 1, created_at: 1, tags: [], content: 'x' }, generateSecretKey())
    assert.equal(await verify({ ...e, sig: other.sig }), false)
    assert.equal(await verify({ ...e, pubkey: other.pubkey }), false)
  }
})
