package io.github.oluengo.wavestr

import android.app.Application
import android.content.Context
import io.github.oluengo.wavestr.data.LibraryRepository
import io.github.oluengo.wavestr.data.SettingsRepository
import io.github.oluengo.wavestr.radio.RadioBrowserClient
import io.github.oluengo.wavestr.nostr.NostrRepository
import io.github.oluengo.wavestr.nostr.RelayPool
import io.github.oluengo.wavestr.player.HlsInspector
import io.github.oluengo.wavestr.player.PlayerConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class WavestrApp : Application(), coil.ImageLoaderFactory {
    /** Coil con soporte SVG (muchas webs de radio solo tienen el logo en SVG). */
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .components { add(coil.decode.SvgDecoder.Factory()) }
        .crossfade(true)
        .build()

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Aplicar el tema guardado antes de crear la primera Activity (evita un parpadeo).
        val s = runBlocking { container.settings.current() }
        SettingsRepository.applyNightMode(s.theme)
        RelayPool.DEFAULT = s.appRelays ?: RelayPool.BUILTIN
        io.github.oluengo.wavestr.player.BufferPolicy.mode = s.bufferMode
        container.watchRelays()
        container.widgets.start()
    }
}

/** Dependencias de la app, sin framework de inyección (ver docs/decisions/0002). */
class AppContainer(app: Application) {
    /** Contexto de la aplicación (textos fuera de Compose, Android Auto). */
    val appContext: Context = app
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
    val settings = SettingsRepository(app)
    val relays = RelayPool(http)
    // Los recibos de zap solo cuentan si los firma el servidor Lightning de quien cobra (WAV-008).
    val nostr = NostrRepository(relays, io.github.oluengo.wavestr.nostr.ZapClient(http)::payInfoOrNull)
    val radio = RadioBrowserClient(http, appScope, "Wavestr/${BuildConfig.VERSION_NAME} (github.com/oluengo/wavestr)")
    val library = LibraryRepository(java.io.File(app.filesDir, "library.json"), appScope)
    /** Firma con Amber o con un firmante remoto (NIP-46). */
    val signer = io.github.oluengo.wavestr.nostr.Signer(app, settings, relays)
    val favSync = io.github.oluengo.wavestr.data.FavoritesSync(app, settings, library, nostr, relays, signer, appScope).also { it.start() }
    val artwork = io.github.oluengo.wavestr.radio.ArtworkResolver(io.github.oluengo.wavestr.data.PrefsStore(app, "artwork"), http)
    val wallet = io.github.oluengo.wavestr.data.WalletRepository(app, relays)
    val zaps = io.github.oluengo.wavestr.nostr.ZapClient(http)
    val surprise = io.github.oluengo.wavestr.ui.common.SurprisePicker(this)
    /** Aviso de versiones nuevas (de serie, desactivado). */
    val updates by lazy { io.github.oluengo.wavestr.update.AppUpdates(app, http, appScope) }

    /** Aplica al momento los relays que cambie el usuario en Ajustes. */
    fun watchRelays() {
        appScope.launch {
            settings.flow.map { it.appRelays }.distinctUntilChanged().collect { list ->
                val next = list ?: RelayPool.BUILTIN
                if (next != RelayPool.DEFAULT) { RelayPool.DEFAULT = next; nostr.clearRelayCaches() }
            }
        }
        appScope.launch { settings.flow.collect { io.github.oluengo.wavestr.player.BufferPolicy.mode = it.bufferMode } }
        // Al cerrar sesión (o entrar de otra forma) se olvida la conexión con el firmante remoto.
        appScope.launch {
            settings.flow.map { it.loginMethod }.distinctUntilChanged().collect { if (it != io.github.oluengo.wavestr.data.LoginMethod.BUNKER) signer.forgetBunker() }
        }
    }

    val player = PlayerConnection(app, settings, HlsInspector(http), appScope, onStationPlay = radio::countClick, favorites = { library.library.value.favorites })
    val liveStatus = io.github.oluengo.wavestr.nostr.LiveStatus(nostr)
    val widgets = io.github.oluengo.wavestr.widget.WidgetSync(app, this)
    val reminders = io.github.oluengo.wavestr.reminder.Reminders(app)
    /** Directo a abrir al tocar un recordatorio: (dirección, anfitrión). */
    val openStream = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, String>?>(null)
    /** Enlace compartido recibido y pendiente de revisar (se muestra la vista previa para importarlo). */
    val incomingShare = kotlinx.coroutines.flow.MutableStateFlow<io.github.oluengo.wavestr.data.Shared?>(null)
}

val Context.container: AppContainer get() = (applicationContext as WavestrApp).container
