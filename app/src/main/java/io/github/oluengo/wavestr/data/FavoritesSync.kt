package io.github.oluengo.wavestr.data

import io.github.oluengo.wavestr.nostr.canSign

import android.content.Context
import android.content.Intent
import io.github.oluengo.wavestr.crypto.Secp256k1
import io.github.oluengo.wavestr.nostr.Amber
import io.github.oluengo.wavestr.nostr.EventSigning
import io.github.oluengo.wavestr.nostr.Filter
import io.github.oluengo.wavestr.nostr.Kinds
import io.github.oluengo.wavestr.nostr.NostrJson
import io.github.oluengo.wavestr.nostr.NostrRepository
import io.github.oluengo.wavestr.nostr.RelayPool
import io.github.oluengo.wavestr.nostr.toHex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

/**
 * Favoritos en Nostr (ver docs/decisions/0008): toda la biblioteca, cifrada con NIP-44 para uno mismo,
 * en un evento reemplazable kind 30078 (NIP-78). Solo con Amber, que cifra y firma.
 *
 * - Siempre se baja la copia de Nostr antes de subir (al activar, al abrir y a los 4 s de cada cambio). Si
 *   es más nueva que la última conocida, se combina a tres bandas con la última versión sincronizada
 *   ([FavSyncCore], común con el PC): lo borrado aquí no vuelve y no se pierde lo añadido en otro sitio.
 * - En segundo plano solo se usa Amber si dio permiso «siempre»; si no, el estado pasa a
 *   [Status.NeedsAmber] y el usuario sincroniza a mano (se abre Amber).
 */
@OptIn(FlowPreview::class)
class FavoritesSync(
    private val app: Context,
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val nostr: NostrRepository,
    private val pool: RelayPool,
    private val signer: io.github.oluengo.wavestr.nostr.Signer,
    private val scope: CoroutineScope,
) {
    sealed interface Status {
        data object Off : Status
        data object Idle : Status
        data object Working : Status
        data object NeedsAmber : Status
        data object Done : Status
        data class Failed(val reason: Reason) : Status
    }

    enum class Reason { OFFLINE, TOO_BIG, UNREADABLE }

    data class State(val status: Status = Status.Off, val lastSync: Long = 0)

    private val prefs = app.getSharedPreferences("favsync", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(State(lastSync = prefs.getLong(K_LAST, 0)))
    val state: StateFlow<State> = _state.asStateFlow()
    private val mutex = Mutex()

    private data class Account(val pubkey: String, val signer: String?)

    fun start() {
        scope.launch {
            settings.flow
                .map { s -> if (s.favSync == true && s.loginMethod.canSign && s.pubkey != null) Account(s.pubkey, s.signerPackage) else null }
                .distinctUntilChanged()
                .collectLatest { acc ->
                    if (acc == null) { _state.update { it.copy(status = Status.Off) }; return@collectLatest }
                    if (prefs.getString(K_PUBKEY, null) != acc.pubkey) {
                        prefs.edit().clear().putString(K_PUBKEY, acc.pubkey).apply()
                        _state.value = State(Status.Idle, 0)
                    }
                    library.ready()
                    run(acc, interactive = false)
                    library.library.drop(1).debounce(4_000).collect { run(acc, interactive = false) }
                }
        }
    }

    /** «Sincronizar ahora»: puede abrir Amber. */
    fun syncNow() {
        scope.launch {
            val s = settings.current()
            if (!s.loginMethod.canSign || s.pubkey == null) return@launch
            run(Account(s.pubkey, s.signerPackage), interactive = true)
        }
    }

    private suspend fun run(acc: Account, interactive: Boolean) = mutex.withLock {
        _state.update { it.copy(status = Status.Working) }
        val status = try {
            sync(acc, interactive)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Status.Failed(Reason.OFFLINE)
        }
        _state.update { State(status, prefs.getLong(K_LAST, 0)) }
    }

    /** Lo guardado en «favsync» (antes había números guardados como Long: se leen igual). */
    private val store = object : io.github.oluengo.wavestr.data.KeyValueStore {
        override fun get(key: String): String? = prefs.all[key]?.toString()
        override fun put(key: String, value: String?) { prefs.edit().remove(key).apply { if (value != null) putString(key, value) }.apply() }
    }

    private suspend fun sync(acc: Account, interactive: Boolean): Status {
        val me = acc.pubkey
        val relays = nostr.ownRelays(me)
        val core = FavSyncCore(
            store,
            object : FavSyncIO {
                override suspend fun fetchLatest() =
                    pool.query(relays, listOf(Filter(kinds = listOf(Kinds.APP_DATA), authors = listOf(me), tags = mapOf("d" to listOf(D_TAG)), limit = 1)))
                        .filter { it.pubkey == me && it.tag("d") == D_TAG && EventSigning.verify(it) }
                        .maxByOrNull { it.createdAt }
                override suspend fun decrypt(cipher: String) = decrypt(acc, cipher, interactive)
                override suspend fun publish(json: String): FavSyncIO.Published {
                    val enc = encrypt(acc, json, interactive) ?: return FavSyncIO.Published.NoSigner
                    val signed = sign(acc, EventSigning.unsigned(me, Kinds.APP_DATA, listOf(listOf("d", D_TAG)), enc), interactive)
                        ?: return FavSyncIO.Published.NoSigner
                    return if (pool.publish(relays, signed) == 0) FavSyncIO.Published.Offline else FavSyncIO.Published.Ok(signed.createdAt)
                }
            },
            { library.library.value },
            { f -> library.commit(f) },
        )
        return when (core.sync()) {
            FavSyncCore.Outcome.DONE -> { prefs.edit().putLong(K_LAST, now()).apply(); Status.Done }
            FavSyncCore.Outcome.NO_SIGNER -> Status.NeedsAmber
            FavSyncCore.Outcome.OFFLINE -> Status.Failed(Reason.OFFLINE)
            FavSyncCore.Outcome.TOO_BIG -> Status.Failed(Reason.TOO_BIG)
            FavSyncCore.Outcome.UNREADABLE -> Status.Failed(Reason.UNREADABLE)
        }
    }

    // ---------- Firma y cifrado: en silencio; si se pidió a mano, Amber puede abrir su pantalla ----------
    private suspend fun encrypt(acc: Account, plain: String, interactive: Boolean): String? = signer.nip44Encrypt(plain, acc.pubkey, interactive)
    private suspend fun decrypt(acc: Account, cipher: String, interactive: Boolean): String? = signer.nip44Decrypt(cipher, acc.pubkey, interactive)
    private suspend fun sign(acc: Account, unsigned: io.github.oluengo.wavestr.nostr.Event, interactive: Boolean) = signer.sign(unsigned, interactive)

    private fun now() = System.currentTimeMillis()

    companion object {
        /** Identificador del dato en Nostr. Cambiarlo deja huérfanas las copias ya guardadas. */
        const val D_TAG = "wavestr/favorites"
        const val MAX_BYTES = FavSyncCore.MAX_BYTES
        private const val K_LAST = "last"
        private const val K_PUBKEY = "pubkey"
    }
}
