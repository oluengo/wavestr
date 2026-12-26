// Favoritos en Nostr (WAV-006): igual que FavSyncCore en Android y PC.
// Siempre se baja la copia de Nostr antes de subir. Si es más nueva que la última conocida, se combina a tres
// bandas con la última versión sincronizada (guardada entera): lo borrado aquí no vuelve y no se pierde lo de otro sitio.
import type { Library, Folder, FavItem } from './library'
import type { Station } from './radio'

/** Combina por clave: lo que solo cambió un lado gana ese lado (también los borrados); si cambiaron los dos, lo local. */
function pick<T>(base: T[], local: T[], remote: T[], key: (x: T) => string): T[] {
  const same = (a: T | undefined, b: T | undefined) => a !== undefined && b !== undefined && JSON.stringify(a) === JSON.stringify(b)
  const b = new Map(base.map(x => [key(x), x])), l = new Map(local.map(x => [key(x), x])), r = new Map(remote.map(x => [key(x), x]))
  const keys = [...new Set([...l.keys(), ...r.keys()])]
  const out: T[] = []
  for (const k of keys) {
    const bv = b.get(k), lv = l.get(k), rv = r.get(k)
    if (lv !== undefined && rv !== undefined) out.push(same(lv, bv) ? rv : lv)
    else if (lv !== undefined) { if (!same(lv, bv)) out.push(lv) }      // si no, se borró en Nostr
    else if (rv !== undefined) { if (!same(rv, bv)) out.push(rv) }      // si no, se borró aquí
  }
  return out
}

/** Sin base (primera vez o cambio de cuenta): se suma todo; si algo existe en los dos, gana lo local. */
function union(remote: Library, local: Library): Library {
  const by = <T>(a: T[], b: T[], key: (x: T) => string) => [...new Map([...a, ...b].map(x => [key(x), x])).values()]
  return {
    folders: by(remote.folders, local.folders, f => f.id),
    favorites: by(remote.favorites, local.favorites, f => f.key),
    imported: by(remote.imported, local.imported, s => s.id),
  }
}

export function merge3(base: Library | null, local: Library, remote: Library): Library {
  const m = base
    ? {
        folders: pick<Folder>(base.folders, local.folders, remote.folders, f => f.id),
        favorites: pick<FavItem>(base.favorites, local.favorites, remote.favorites, f => f.key),
        imported: pick<Station>(base.imported, local.imported, remote.imported, s => s.id),
      }
    : union(remote, local)
  const ids = new Set(m.folders.map(f => f.id))
  return {
    folders: m.folders.map(f => (f.parent && !ids.has(f.parent) ? { id: f.id, name: f.name } : f)),
    favorites: m.favorites.map(f => (f.folder && !ids.has(f.folder) ? { ...f, folder: undefined } : f)),
    imported: m.imported,
  }
}

export interface FavStore { get(k: string): string | null; set(k: string, v: string | null): void }
export interface FavIO {
  fetchLatest(): Promise<{ created_at: number; content: string } | null>
  decrypt(cipher: string): Promise<string | null>
  /** created_at del evento publicado, 'no_signer' o 'failed'. */
  publish(json: string): Promise<number | 'no_signer' | 'failed'>
}
export type FavOutcome = 'done' | 'no_signer' | 'failed' | 'too_big' | 'unreadable'

export const FAV_KEYS = { remote: 'wavestr.favsync.remote', base: 'wavestr.favsync.base', hash: 'wavestr.favsync.hash', account: 'wavestr.favsync.account' }

export async function syncFavorites(
  store: FavStore, io: FavIO, current: () => Library, commit: (f: (now: Library) => Library) => void,
  toJson: (l: Library) => unknown, fromJson: (o: unknown) => Library,
): Promise<FavOutcome> {
  const norm = (l: Library) => fromJson(JSON.parse(JSON.stringify(toJson(l))))
  const text = (l: Library) => JSON.stringify(toJson(l))
  const local0 = current()
  const baseRaw = store.get(FAV_KEYS.base)
  let base: Library | null = null
  try { base = baseRaw ? fromJson(JSON.parse(baseRaw)) : null } catch { base = null }
  let result = norm(local0)
  const remote = await io.fetchLatest()
  const remoteAt = Number(store.get(FAV_KEYS.remote) ?? 0) || 0
  if (remote && remote.created_at > remoteAt) {
    const plain = await io.decrypt(remote.content)
    if (plain == null) return 'no_signer'
    let remoteLib: Library
    try { remoteLib = fromJson(JSON.parse(plain)) } catch { return 'unreadable' }
    const merged = merge3(base, result, remoteLib)
    let applied = merged
    commit(now => (applied = now === local0 ? merged : merge3(norm(local0), norm(now), merged)))
    result = applied
    store.set(FAV_KEYS.remote, String(remote.created_at))
    if (text(result) === text(remoteLib)) { store.set(FAV_KEYS.base, text(result)); return 'done' }
  } else if (base && text(base) === text(result)) return 'done'
  const json = text(result)
  if (new TextEncoder().encode(json).length > 64_000) return 'too_big'
  const p = await io.publish(json)
  if (p === 'no_signer' || p === 'failed') return p
  store.set(FAV_KEYS.remote, String(p)); store.set(FAV_KEYS.base, json)
  return 'done'
}

/** Cambio de cuenta o salir: lo guardado es de una cuenta. */
export function forgetFavSync(store: FavStore, account: string | null) {
  for (const k of [FAV_KEYS.remote, FAV_KEYS.base, FAV_KEYS.hash]) store.set(k, null)
  store.set(FAV_KEYS.account, account)
}
