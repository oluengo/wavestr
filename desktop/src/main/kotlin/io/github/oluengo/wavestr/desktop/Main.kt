package io.github.oluengo.wavestr.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.oluengo.wavestr.data.LibraryRepository
import io.github.oluengo.wavestr.desktop.ui.WavestrDesktop
import io.github.oluengo.wavestr.nostr.NostrRepository
import io.github.oluengo.wavestr.nostr.RelayPool
import io.github.oluengo.wavestr.radio.ArtworkResolver
import io.github.oluengo.wavestr.radio.RadioBrowserClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.awt.Dimension
import java.io.File
import java.util.concurrent.TimeUnit

/** Dependencias de la app de escritorio (igual que AppContainer en Android). */
class DesktopContainer {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
    val settings = SettingsRepository(FileStore(File(AppInfo.dataDir, "settings.properties")))
    val relays = RelayPool(http)
    // Los recibos de zap solo cuentan si los firma el servidor Lightning de quien cobra (WAV-008).
    val nostr = NostrRepository(relays, io.github.oluengo.wavestr.nostr.ZapClient(http)::payInfoOrNull)
    val liveStatus = io.github.oluengo.wavestr.nostr.LiveStatus(nostr)
    val radio = RadioBrowserClient(http, scope, "${AppInfo.name.replace(' ', '-')}/${AppInfo.version} (github.com/oluengo/wavestr)")
    val library = LibraryRepository(File(AppInfo.dataDir, "library.json"), scope)
    val artwork = ArtworkResolver(FileStore(File(AppInfo.dataDir, "artwork.properties")), http)
    val player = VlcPlayer(scope, http, onStationPlay = radio::countClick, favorites = { library.library.value.favorites })
    val secrets = Secrets(AppInfo.dataDir)
    init { player.boostStore = FileStore(File(AppInfo.dataDir, "volume_boost.properties")) }
    val signer = DesktopSigner(settings, relays, secrets)
    val wallet = DesktopWallet(FileStore(File(AppInfo.dataDir, "wallet.properties")), secrets, relays)
    val zaps = io.github.oluengo.wavestr.nostr.ZapClient(http)
    val favSync = DesktopFavSync(settings, library, nostr, relays, signer, FileStore(File(AppInfo.dataDir, "favsync.properties")), scope)
    val reminders = DesktopReminders(AppInfo.dataDir, scope)
    /** Aviso de versiones nuevas (de serie, desactivado): como mucho una vez al día, al abrir. */
    val updates = io.github.oluengo.wavestr.update.UpdateManager(
        FileStore(File(AppInfo.dataDir, "updates.properties")),
        io.github.oluengo.wavestr.update.UpdateChecker(io.github.oluengo.wavestr.update.UpdateChecker.okHttp(http, "${AppInfo.name.replace(' ', '-')}/${AppInfo.version} (github.com/oluengo/wavestr)")),
        AppInfo.version, AppInfo.beta,
    )
    /** Enlace compartido pendiente de revisar (vista previa para importarlo). */
    val incomingShare = kotlinx.coroutines.flow.MutableStateFlow<io.github.oluengo.wavestr.data.Shared?>(null)
    /** Directo a abrir al pulsar un recordatorio: (dirección, anfitrión). */
    val openStream = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, String>?>(null)

    init {
        favSync.start()
        if (System.getProperty("wavestr.smoke") == null && updates.isDue()) scope.launch {
            updates.autoCheck()?.let(updates::showBanner)
        }
        reminders.onFire = { r ->
            val text = if (r.leadMin == 0) t("reminder_now", r.hostName) else t("reminder_soon", r.leadMin, r.hostName)
            SystemNotify.show(r.title, text)
            openStream.value = r.address to r.host
        }
        reminders.start()
        // Al cerrar sesión (o entrar con npub) se olvida la conexión con el bunker.
        scope.launch { settings.flow.map { it.bunker }.distinctUntilChanged().collect { if (!it) signer.forget() } }
        RelayPool.DEFAULT = settings.current.appRelays ?: RelayPool.BUILTIN
        io.github.oluengo.wavestr.player.BufferPolicy.mode = settings.current.bufferMode
        scope.launch {
            settings.flow.map { it.appRelays }.distinctUntilChanged().collect { list ->
                val next = list ?: RelayPool.BUILTIN
                if (next != RelayPool.DEFAULT) { RelayPool.DEFAULT = next; nostr.clearRelayCaches() }
            }
        }
    }
}

fun main() {
    // Linux: el WM_CLASS de la ventana tiene que coincidir con el .desktop instalado para que el panel
    // (GNOME, KDE…) muestre el icono de Wavestr y no el genérico de Java.
    System.getProperty("wavestr.wmclass")?.let { wm ->
        runCatching {
            val tk = java.awt.Toolkit.getDefaultToolkit()
            tk.javaClass.getDeclaredField("awtAppClassName").apply { isAccessible = true }.set(tk, wm)
        }
    }
    // Si algo revienta, queda escrito en la carpeta de datos (crash.log) para poder verlo.
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { t, e ->
        runCatching { File(AppInfo.dataDir, "crash.log").appendText("${java.time.Instant.now()} [${t.name}] ${e.stackTraceToString()}\n") }
        if (System.getProperty("wavestr.smoke") != null) println("\n::error::Escritorio: excepción en ${t.name}%0A" + e.stackTraceToString().lines().take(18).joinToString("%0A"))
        previous?.uncaughtException(t, e)
    }
    val c = DesktopContainer()
    I18n.load(c.settings.current.language)
    application { WavestrApplication(c) }
}

@OptIn(FlowPreview::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun ApplicationScope.WavestrApplication(c: DesktopContainer) {
    val saved = remember { c.settings.current.window }
    // Primera vez: formato móvil. Después, como se dejó.
    val state = rememberWindowState(
        size = DpSize((saved?.w ?: 420).dp, (saved?.h ?: 820).dp),
        position = saved?.let { WindowPosition(it.x.dp, it.y.dp) } ?: WindowPosition.PlatformDefault,
    )
    var visible by remember { mutableStateOf(true) }
    val icon = painterResource("icon.png")
    val ps by c.player.state.collectAsState()

    fun quit() {
        c.player.release()
        exitApplication()
    }

    // Bandeja del sistema solo si el escritorio la tiene (GNOME, por ejemplo, no sin extensión).
    val trayOk = remember { runCatching { java.awt.SystemTray.isSupported() }.getOrDefault(false) }
    val trayState = androidx.compose.ui.window.rememberTrayState()
    if (trayOk) LaunchedEffect(Unit) {
        // Recordatorios: si no hay notify-send (Windows), el aviso sale por la bandeja.
        SystemNotify.tray = { title, text -> trayState.sendNotification(androidx.compose.ui.window.Notification(title, text)) }
    }
    if (trayOk) Tray(
        state = trayState,
        icon = icon,
        tooltip = AppInfo.name,
        onAction = { visible = true },
        menu = {
            Item(t("desk_tray_show"), onClick = { visible = true })
            if (ps.nowPlaying != null) {
                Item(if (ps.isPlaying) t("pause") else t("play"), onClick = { c.player.togglePlay() })
                if (c.player.canSkip()) {
                    Item(t("skip_previous"), onClick = { c.player.skip(-1) })
                    Item(t("skip_next"), onClick = { c.player.skip(+1) })
                }
                Item(t("stop"), onClick = { c.player.stop() })
            }
            Separator()
            Item(t("desk_tray_quit"), onClick = ::quit)
        },
    )

    Window(
        onCloseRequest = {
            val playing = c.player.state.value.nowPlaying != null
            if (trayOk && c.settings.current.keepInTray && playing) visible = false else quit()
        },
        visible = visible,
        state = state,
        title = AppInfo.name,
        icon = icon,
    ) {
        LaunchedEffect(Unit) { window.minimumSize = Dimension(360, 600) }
        LaunchedEffect(state) {
            snapshotFlow { state.size to state.position }
                .debounce(800)
                .collect { (size, pos) ->
                    val x = if (pos.isSpecified) pos.x.value.toInt() else 100
                    val y = if (pos.isSpecified) pos.y.value.toInt() else 100
                    c.settings.setWindow(WindowBox(x, y, size.width.value.toInt(), size.height.value.toInt()))
                }
        }
        if (System.getProperty("wavestr.smoke") != null) {
            // Prueba: cualquier error al pintar queda en el informe con su traza.
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.window.LocalWindowExceptionHandlerFactory provides androidx.compose.ui.window.WindowExceptionHandlerFactory {
                    androidx.compose.ui.window.WindowExceptionHandler { e ->
                        println("\n::error::Escritorio: excepción al pintar%0A" + e.stackTraceToString().lines().take(18).joinToString("%0A"))
                        quit()
                    }
                },
            ) { WavestrDesktop(c) }
            LaunchedEffect(Unit) { smokeTest(c, window); quit() }
        } else WavestrDesktop(c)
    }
}

/**
 * Prueba de arranque para CI (-Dwavestr.smoke=1, con xvfb): abre la ventana, reproduce una radio y un vídeo
 * HLS unos segundos y deja el resultado como anotaciones de GitHub Actions.
 */
private suspend fun smokeTest(c: DesktopContainer, window: java.awt.Window) {
    fun report(level: String, msg: String) { System.out.flush(); System.err.flush(); println("\n::$level::$msg") }
    kotlinx.coroutines.delay(4_000)
    report("notice", "Escritorio: ventana ${window.width}x${window.height} · VLC=${c.player.state.value.available} · idioma=${I18n.locale} · «${t("tab_live")}» / «${t("tab_radio")}»")
    if (!c.player.state.value.available) { report("error", "Escritorio: no se encuentra VLC"); return }
    // Vídeo por pasos (de lo más simple a HLS) para ver qué parte falla si algo revienta.
    suspend fun video(name: String, url: String) {
        report("notice", "Escritorio paso: $name")
        val before = c.player.video.frame.longValue
        c.player.play(NowPlaying("smoke-$name", url, name, "", null, null, isLive = true))
        kotlinx.coroutines.delay(10_000)
        val frames = c.player.video.frame.longValue - before
        c.player.state.value.let { report(if (frames > 10) "notice" else "error", "Escritorio $name: sonando=${it.isPlaying} fotogramas=$frames tamaño=${c.player.video.width}x${c.player.video.height}") }
        c.player.stop()
        kotlinx.coroutines.delay(1_500)
    }
    video("mp4", "https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/360/Big_Buck_Bunny_360_10s_1MB.mp4")
    video("hls", "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8")
    report("notice", "Escritorio paso: parar")
    c.player.stop()
    kotlinx.coroutines.delay(2_000)
    smokeUpdates(::report)
    report("notice", "Escritorio paso: radio")
    c.player.play(NowPlaying("smoke-radio", "https://ice2.somafm.com/groovesalad-128-mp3", "SomaFM", "", null, null, isLive = false))
    kotlinx.coroutines.delay(24_000)
    c.player.state.value.let { report(if (it.isPlaying) "notice" else "error", "Escritorio radio: sonando=${it.isPlaying} error=${it.error} canción=${it.icyTitle}") }
    report("notice", "Escritorio paso: cambiar de emisora sin parar (http)")
    c.player.play(NowPlaying("smoke-radio2", "http://ice1.somafm.com/dronezone-128-mp3", "SomaFM 2", "", null, null, isLive = false))
    kotlinx.coroutines.delay(8_000)
    c.player.state.value.let { report(if (it.isPlaying) "notice" else "error", "Escritorio cambio: sonando=${it.isPlaying} canción=${it.icyTitle}") }
    // Radios con la ventana ancha: muchas carátulas a la vez (directorio, webs, SVG, ICO…).
    c.player.stop()
    window.setSize(1280, 900)
    io.github.oluengo.wavestr.desktop.ui.SmokeHooks.tab.value = io.github.oluengo.wavestr.desktop.ui.Tab.RADIO
    report("notice", "Escritorio paso: Radios")
    kotlinx.coroutines.delay(25_000)
    report("notice", "Escritorio Radios: sin errores tras 25 s · carátulas buscadas en la web: ${c.artwork.searches}")
    runCatching {
        val r = window.bounds
        val img = java.awt.Robot().createScreenCapture(r)
        // Comprobación burda de que se ha pintado algo: número de colores distintos en la captura.
        val colors = HashSet<Int>()
        for (y in 0 until img.height step 7) for (x in 0 until img.width step 7) colors += img.getRGB(x, y)
        report("notice", "Escritorio captura: ${img.width}x${img.height}, ${colors.size} colores distintos")
    }.onFailure { report("warning", "Escritorio captura: ${it.message}") }
}

/** Prueba del aviso de actualización con respuestas de GitHub simuladas (sin red ni datos reales). */
private suspend fun smokeUpdates(report: (String, String) -> Unit) {
    report("notice", "Escritorio paso: aviso de actualización")
    val mem = io.github.oluengo.wavestr.data.MemoryStore()
    var reply = io.github.oluengo.wavestr.update.HttpReply(200, """{"tag_name":"v99.0.0","html_url":"https://github.com/oluengo/wavestr/releases/tag/v99.0.0"}""")
    val u = io.github.oluengo.wavestr.update.UpdateManager(mem, io.github.oluengo.wavestr.update.UpdateChecker({ reply }), "0.16.0", false)
    val problems = mutableListOf<String>()
    if (u.enabled.value) problems += "selector no empieza en No"
    if (!u.askPending.value) problems += "no hace la pregunta de la primera vez"
    u.answerFirstRun(false)
    if (u.askPending.value || u.enabled.value) problems += "la respuesta «No» no se guarda"
    val new = u.checkNow()
    if (new !is io.github.oluengo.wavestr.update.CheckResult.NewVersion) problems += "«Buscar ahora» (nueva): $new"
    reply = io.github.oluengo.wavestr.update.HttpReply(200, """{"tag_name":"v0.16.0","html_url":"x"}""")
    val ok = u.checkNow()
    if (ok !is io.github.oluengo.wavestr.update.CheckResult.UpToDate) problems += "«Buscar ahora» (al día): $ok"
    reply = io.github.oluengo.wavestr.update.HttpReply(503, "")
    val off = u.checkNow()
    if (off != io.github.oluengo.wavestr.update.CheckResult.Offline) problems += "«Buscar ahora» (sin conexión): $off"
    report(if (problems.isEmpty()) "notice" else "error",
        "Escritorio aviso de actualización: " + if (problems.isEmpty()) "selector No por defecto, pregunta inicial, nueva/al día/sin conexión OK · «${t("upd_result_new", "99.0.0")}» · «${t("upd_result_ok", "0.16.0")}» · «${t("upd_result_offline")}»" else problems.joinToString("; "))
}
