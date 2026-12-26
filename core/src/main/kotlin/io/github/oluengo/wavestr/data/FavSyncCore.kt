package io.github.oluengo.wavestr.data

import io.github.oluengo.wavestr.nostr.NostrJson
import io.github.oluengo.wavestr.radio.Station
import kotlinx.serialization.json.JsonObject

/**
 * Combinación a tres bandas de bibliotecas: [base] es la última versión sincronizada (la que tenían
 * los dos lados), [local] la de este dispositivo y [remote] la de Nostr.
 * - Lo que solo cambió un lado, gana ese lado (también los borrados: lo borrado aquí no vuelve).
 * - Si los dos cambiaron lo mismo, gana lo local.
 * - Sin [base] (primera vez, o cambio de cuenta): se suma todo y no se borra nada.
 */
object LibraryMerge {
    fun merge3(base: Library?, local: Library, remote: Library): Library {
        if (base == null) return remote.merge(local)
        val folders = pick(base.folders, local.folders, remote.folders) { it.id }
        val ids = folders.map { it.id }.toSet()
        return Library(
            folders = folders.map { if (it.parentId != null && it.parentId !in ids) it.copy(parentId = null) else it },
            favorites = pick(base.favorites, local.favorites, remote.favorites) { it.key }
                .map { if (it.folderId != null && it.folderId !in ids) it.copy(folderId = null) else it },
            imported = pick<Station>(base.imported, local.imported, remote.imported) { it.id },
        )
    }

    private fun <T> pick(base: List<T>, local: List<T>, remote: List<T>, key: (T) -> String): List<T> {
        val b = base.associateBy(key)
        val l = local.associateBy(key)
        val r = remote.associateBy(key)
        // Orden: el local, y después lo nuevo de Nostr.
        val keys = LinkedHashSet<String>().apply { addAll(l.keys); addAll(r.keys) }
        return keys.mapNotNull { k ->
            val bv = b[k]; val lv = l[k]; val rv = r[k]
            when {
                lv != null && rv != null -> if (lv == bv) rv else lv
                lv != null -> if (bv != null && lv == bv) null else lv // borrado en Nostr (y aquí sin cambios)
                rv != null -> if (bv != null && rv == bv) null else rv // borrado aquí (y en Nostr sin cambios)
                else -> null
            }
        }
    }
}

/** Lo que hace cada plataforma: traer el último evento, descifrar y publicar (cifrar, firmar y enviar). */
interface FavSyncIO {
    /** Último evento «wavestr/favorites» propio y con firma válida, o null si no hay. */
    suspend fun fetchLatest(): io.github.oluengo.wavestr.nostr.Event?
    /** null si el firmante no responde. */
    suspend fun decrypt(cipher: String): String?
    suspend fun publish(json: String): Published

    sealed interface Published {
        data class Ok(val createdAt: Long) : Published
        data object NoSigner : Published
        data object Offline : Published
    }
}

/**
 * Favoritos en Nostr, común a Android, PC (y la web lo hace igual en TypeScript):
 * siempre se baja la versión de Nostr antes de subir; si es más nueva que la última conocida, se combina
 * a tres bandas con la última versión sincronizada (guardada entera, no solo su hash) y se sube el resultado.
 */
class FavSyncCore(
    private val store: KeyValueStore,
    private val io: FavSyncIO,
    private val current: () -> Library,
    /** Aplica el resultado; recibe la biblioteca de ese momento (por si cambió mientras se sincronizaba). */
    private val commit: suspend ((Library) -> Library) -> Unit,
) {
    enum class Outcome { DONE, NO_SIGNER, OFFLINE, TOO_BIG, UNREADABLE }

    /** Para cambiar de cuenta: lo guardado es de una cuenta. */
    fun forget() = listOf(K_HASH, K_REMOTE_AT, K_BASE).forEach { store.put(it, null) }

    suspend fun sync(): Outcome {
        val local0 = current()
        val base = base(local0)
        var result = local0
        val remote = io.fetchLatest()
        if (remote != null && remote.createdAt > (store.get(K_REMOTE_AT)?.toLongOrNull() ?: 0)) {
            val plain = io.decrypt(remote.content) ?: return Outcome.NO_SIGNER
            val obj = runCatching { NostrJson.parseToJsonElement(plain) as? JsonObject }.getOrNull() ?: return Outcome.UNREADABLE
            val remoteLib = Library.fromJson(obj)
            // Todo pasa por JSON para comparar igual lo guardado y lo que hay en memoria.
            val merged = LibraryMerge.merge3(base, norm(local0), remoteLib)
            var applied = merged
            commit { now -> (if (now == local0) merged else LibraryMerge.merge3(norm(local0), norm(now), merged)).also { applied = it } }
            result = applied
            store.put(K_REMOTE_AT, remote.createdAt.toString())
            if (json(result) == json(remoteLib)) { saveBase(result); return Outcome.DONE }
        } else if (base != null && json(base) == json(norm(local0))) {
            return Outcome.DONE // nada nuevo en ningún lado
        }
        val text = json(result)
        if (text.toByteArray().size > MAX_BYTES) return Outcome.TOO_BIG
        return when (val p = io.publish(text)) {
            is FavSyncIO.Published.Ok -> { store.put(K_REMOTE_AT, p.createdAt.toString()); saveBase(result); Outcome.DONE }
            FavSyncIO.Published.NoSigner -> Outcome.NO_SIGNER
            FavSyncIO.Published.Offline -> Outcome.OFFLINE
        }
    }

    /** La última versión sincronizada. Antes solo se guardaba su hash: si lo local no ha cambiado, es lo local. */
    private fun base(local: Library): Library? {
        store.get(K_BASE)?.let { b -> runCatching { Library.fromJson(NostrJson.parseToJsonElement(b) as? JsonObject) }.getOrNull()?.let { return it } }
        val h = store.get(K_HASH) ?: return null
        return if (hash(local) == h) local else null
    }

    private fun saveBase(l: Library) { store.put(K_BASE, json(l)); store.put(K_HASH, hash(l)) }

    companion object {
        /** NIP-44 admite hasta 65 535 bytes de texto. */
        const val MAX_BYTES = 64_000
        const val K_HASH = "hash"
        const val K_REMOTE_AT = "remote_at"
        const val K_BASE = "base"
        fun json(l: Library) = l.toJson().toString()
        fun norm(l: Library) = Library.fromJson(l.toJson())
        fun hash(l: Library) = io.github.oluengo.wavestr.crypto.Secp256k1.sha256(json(l).toByteArray()).let { b -> b.joinToString("") { "%02x".format(it) } }
    }
}
