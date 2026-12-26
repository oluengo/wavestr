// WAV-006: favoritos en Nostr entre dispositivos y cuentas (mismas pruebas que FavSyncTest.kt).
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { merge3, syncFavorites, forgetFavSync, FAV_KEYS, type FavStore } from '../src/lib/favsync.ts'
import { lib, emptyLibrary, libraryToJson, libraryFromJson, type Library, type FavItem } from '../src/lib/library.ts'

const st = (id: string) => ({ id, name: 'Radio ' + id, variants: [{ url: 'https://x/' + id, codec: 'AAC', bitrate: 128, hls: false }], tags: [], votes: 0, ok: true, imported: false }) as any
const fav = (id: string): FavItem => ({ key: id, kind: 'STATION', title: 'Radio ' + id, station: st(id), added: 1 })

class Nostr { latest = new Map<string, { created_at: number; content: string }>(); clock = 1000; online = true }
class Device {
  library: Library = emptyLibrary()
  data = new Map<string, string>()
  store: FavStore = { get: k => this.data.get(k) ?? null, set: (k, v) => { v == null ? this.data.delete(k) : this.data.set(k, v) } }
  nostr: Nostr; account: string
  constructor(nostr: Nostr, account: string) { this.nostr = nostr; this.account = account }
  sync() {
    return syncFavorites(this.store, {
      fetchLatest: async () => (this.nostr.online ? this.nostr.latest.get(this.account) ?? null : null),
      decrypt: async c => c,
      publish: async json => { if (!this.nostr.online) return 'failed'; const at = ++this.nostr.clock; this.nostr.latest.set(this.account, { created_at: at, content: json }); return at },
    }, () => this.library, f => { this.library = f(this.library) }, libraryToJson, libraryFromJson)
  }
  keys() { return new Set(this.library.favorites.map(f => f.key)) }
}
const add = (l: Library, ...ids: string[]) => ids.reduce((x, id) => ({ ...x, favorites: [...x.favorites, fav(id)] }), l)
const del = (l: Library, id: string) => ({ ...l, favorites: l.favorites.filter(f => f.key !== id) })

test('dos dispositivos añaden cosas distintas', async () => {
  const n = new Nostr(); const a = new Device(n, 'A'); const b = new Device(n, 'A')
  a.library = add(a.library, '1'); await a.sync(); await b.sync()
  a.library = add(a.library, '2'); await a.sync()
  b.library = add(b.library, '3'); await b.sync()
  assert.deepEqual(b.keys(), new Set(['1', '2', '3']))
  await a.sync(); assert.deepEqual(a.keys(), new Set(['1', '2', '3']))
})

test('uno borra y otro añade: lo borrado no vuelve', async () => {
  const n = new Nostr(); const a = new Device(n, 'A'); const b = new Device(n, 'A')
  a.library = add(emptyLibrary(), '1', '2'); await a.sync(); await b.sync()
  a.library = del(a.library, '1'); await a.sync()
  b.library = add(b.library, '3'); await b.sync()
  assert.deepEqual(b.keys(), new Set(['2', '3']))
  await a.sync(); assert.deepEqual(a.keys(), new Set(['2', '3']))
})

test('cambio de la cuenta A a la B con favoritos en las dos', async () => {
  const n = new Nostr()
  const other = new Device(n, 'B'); other.library = add(emptyLibrary(), 'b1'); await other.sync()
  const d = new Device(n, 'A'); forgetFavSync(d.store, 'A'); d.library = add(emptyLibrary(), 'a1'); await d.sync()
  d.account = 'B'; forgetFavSync(d.store, 'B')
  await d.sync()
  assert.ok(d.keys().has('b1') && d.keys().has('a1'))
  assert.equal(d.store.get(FAV_KEYS.account), 'B')
  assert.deepEqual(libraryFromJson(JSON.parse(n.latest.get('A')!.content)).favorites.map(f => f.key), ['a1'])
  d.library = del(d.library, 'b1'); await d.sync(); await other.sync()
  assert.ok(!other.keys().has('b1'))
})

test('sin olvidar la cuenta (fallo anterior): lo de B no llega', async () => {
  const n = new Nostr()
  const other = new Device(n, 'B'); other.library = add(emptyLibrary(), 'b1'); await other.sync()
  const d = new Device(n, 'A'); d.library = add(emptyLibrary(), 'a1'); await d.sync()
  d.account = 'B'; await d.sync()
  assert.ok(!d.keys().has('b1'))
})

test('merge3: reglas', () => {
  const base = add(emptyLibrary(), '1', '2')
  const r = merge3(libraryFromJson(libraryToJson(base)), libraryFromJson(libraryToJson(add(del(base, '1'), '3'))), libraryFromJson(libraryToJson(add(del(base, '2'), '4'))))
  assert.deepEqual(new Set(r.favorites.map(f => f.key)), new Set(['3', '4']))
  const u = merge3(null, add(emptyLibrary(), '1'), add(emptyLibrary(), '2'))
  assert.deepEqual(new Set(u.favorites.map(f => f.key)), new Set(['1', '2']))
  assert.ok(lib.isFavorite(u, '1'))
})
