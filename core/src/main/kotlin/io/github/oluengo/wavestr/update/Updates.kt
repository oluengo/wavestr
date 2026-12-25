package io.github.oluengo.wavestr.update

import io.github.oluengo.wavestr.data.KeyValueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Una versión publicada en GitHub: número y página de la release; y, si la release lleva APK del canal,
 * su dirección, su tamaño y su SHA-256 (GitHub lo publica como `digest` de cada archivo).
 */
data class ReleaseInfo(
    val version: String,
    val url: String,
    val apkUrl: String? = null,
    val apkSize: Long? = null,
    val apkSha256: String? = null,
)

/** Lo que dice «Buscar ahora» (y la comprobación diaria). */
sealed interface CheckResult {
    data class NewVersion(val release: ReleaseInfo) : CheckResult
    data class UpToDate(val version: String) : CheckResult
    data object Offline : CheckResult
}

/** Números de versión: «0.16.0», «v0.16.0», «0.16.0-beta.152». */
object Versions {
    private val re = Regex("""v?(\d+)\.(\d+)\.(\d+)(?:-beta\.(\d+))?""")

    /** [mayor, menor, parche, beta] (sin beta = la más alta, como en semver: 0.16.0 > 0.16.0-beta.9). */
    fun parse(v: String): List<Int>? = re.find(v)?.groupValues?.let { g ->
        listOf(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toIntOrNull() ?: Int.MAX_VALUE)
    }

    /** Primera versión que aparece en un texto (p. ej. «Wavestr Beta 0.16.0-beta.152»). */
    fun find(text: String): String? = re.find(text)?.value?.removePrefix("v")

    fun compare(a: String, b: String): Int {
        val x = parse(a) ?: return 0
        val y = parse(b) ?: return 0
        for (i in x.indices) if (x[i] != y[i]) return x[i].compareTo(y[i])
        return 0
    }
}

/** Respuesta HTTP mínima, para poder simular GitHub en las pruebas. */
data class HttpReply(val code: Int, val body: String)

/** GET a una URL; lanza una excepción si no hay red o se pasa el tiempo de espera. */
typealias HttpGet = suspend (url: String) -> HttpReply

/**
 * Pregunta a GitHub por la última versión del canal: la estable, la última release (`releases/latest`);
 * la beta, la pre-release fija `wavestr-beta`. Una sola petición, sin reintentos; no envía ningún dato
 * del usuario (solo la petición pública de la API).
 */
class UpdateChecker(private val http: HttpGet, private val repo: String = "oluengo/wavestr") {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun check(current: String, beta: Boolean): CheckResult {
        val url = "https://api.github.com/repos/$repo/releases/" + if (beta) "tags/wavestr-beta" else "latest"
        val reply = runCatching { http(url) }.getOrElse { return CheckResult.Offline }
        // La beta puede no existir (se borra y se vuelve a crear en cada compilación): entonces, al día.
        if (beta && reply.code == 404) return CheckResult.UpToDate(current)
        if (reply.code != 200) return CheckResult.Offline
        val o = runCatching { json.parseToJsonElement(reply.body) as JsonObject }.getOrNull() ?: return CheckResult.Offline
        val page = o["html_url"]?.jsonPrimitive?.content ?: "https://github.com/$repo/releases"
        val latest = (if (beta) o["name"]?.jsonPrimitive?.content else o["tag_name"]?.jsonPrimitive?.content)
            ?.let(Versions::find) ?: return CheckResult.Offline
        if (Versions.compare(latest, current) <= 0) return CheckResult.UpToDate(current)
        // El APK del canal: la beta descarga betas («wavestr-beta-….apk»); la estable, estables («wavestr-X.apk»).
        val apk = (o["assets"] as? JsonArray).orEmpty().map { it.jsonObject }.firstOrNull { a ->
            val name = a["name"]?.jsonPrimitive?.content.orEmpty()
            val link = a["browser_download_url"]?.jsonPrimitive?.content.orEmpty()
            name.endsWith(".apk") && (if (beta) name.startsWith("wavestr-beta-") else name.startsWith("wavestr-") && !name.startsWith("wavestr-beta-")) &&
                link.startsWith("https://github.com/$repo/releases/download/")
        }
        return CheckResult.NewVersion(
            ReleaseInfo(
                latest, page,
                apkUrl = apk?.get("browser_download_url")?.jsonPrimitive?.content,
                apkSize = apk?.get("size")?.jsonPrimitive?.longOrNull,
                apkSha256 = apk?.get("digest")?.jsonPrimitive?.content?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase(),
            ),
        )
    }

    companion object {
        /** Cliente para GitHub: espera corta y sin reintentos, para no frenar nada. */
        fun okHttp(base: OkHttpClient, userAgent: String): HttpGet {
            val client = base.newBuilder()
                .connectTimeout(4, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).callTimeout(6, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false).build()
            return { url ->
                withContext(Dispatchers.IO) {
                    val req = Request.Builder().url(url)
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", userAgent)
                        .build()
                    client.newCall(req).execute().use { r -> HttpReply(r.code, r.body?.string().orEmpty()) }
                }
            }
        }
    }
}

/**
 * Aviso de versiones nuevas (Android y PC). Guarda en [store]: si está activado (de serie, no),
 * si ya se preguntó, cuándo se miró por última vez y de qué versión ya se avisó.
 * - Con el aviso activado, mira como mucho una vez al día, solo cuando se llama a [autoCheck]
 *   (al abrir la app; nunca en segundo plano).
 * - «Buscar ahora» ([checkNow]) funciona aunque esté desactivado.
 * - Avisa una sola vez de cada versión.
 */
class UpdateManager(
    private val store: KeyValueStore,
    private val checker: UpdateChecker,
    val currentVersion: String,
    val beta: Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private object K {
        const val enabled = "updates_enabled"
        const val asked = "updates_asked"
        const val last = "updates_last_check"
        const val notified = "updates_notified"
    }

    private val _enabled = MutableStateFlow(store.get(K.enabled) == "1")
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    /** Último resultado de «Buscar ahora» (null mientras no se ha buscado). */
    private val _result = MutableStateFlow<CheckResult?>(null)
    val result: StateFlow<CheckResult?> = _result.asStateFlow()

    /** Versión nueva que hay que avisar dentro de la app (franja); null si no hay o se cerró. */
    private val _banner = MutableStateFlow<ReleaseInfo?>(null)
    val banner: StateFlow<ReleaseInfo?> = _banner.asStateFlow()

    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking.asStateFlow()

    /** ¿Hay que hacer la pregunta de la primera vez («¿Te aviso de versiones nuevas?»)? */
    val shouldAsk: Boolean get() = store.get(K.asked) == null
    private val _askPending = MutableStateFlow(shouldAsk)
    /** Lo mismo, para la interfaz: pasa a false al responder o al cambiar el selector en Ajustes. */
    val askPending: StateFlow<Boolean> = _askPending.asStateFlow()

    fun answerFirstRun(enable: Boolean) {
        store.put(K.asked, "1")
        setEnabled(enable)
    }

    fun setEnabled(on: Boolean) {
        store.put(K.enabled, if (on) "1" else null)
        store.put(K.asked, "1")
        _askPending.value = false
        _enabled.value = on
    }

    suspend fun checkNow(): CheckResult {
        _checking.value = true
        try {
            val r = checker.check(currentVersion, beta)
            _result.value = r
            return r
        } finally { _checking.value = false }
    }

    /** ¿Toca mirar ahora? Activado y más de un día desde la última vez (o el reloj fue hacia atrás). */
    fun isDue(): Boolean {
        if (!_enabled.value) return false
        val last = store.get(K.last)?.toLongOrNull() ?: return true
        val t = now()
        return t - last >= DAY_MS || t < last
    }

    /**
     * Al abrir la app. Devuelve la versión que hay que avisar (una vez por versión) o null.
     * Nunca lanza excepciones ni reintenta: si no hay red, no pasa nada hasta mañana.
     */
    suspend fun autoCheck(): ReleaseInfo? {
        if (!isDue()) return null
        store.put(K.last, now().toString())
        val r = runCatching { checker.check(currentVersion, beta) }.getOrNull() as? CheckResult.NewVersion ?: return null
        found = r.release
        if (store.get(K.notified) == r.release.version) return null
        store.put(K.notified, r.release.version)
        return r.release
    }

    /** «Actualizar a X» (Android): la versión que se ofrece instalar; null si no se enseña. */
    private val _offer = MutableStateFlow<ReleaseInfo?>(null)
    val offer: StateFlow<ReleaseInfo?> = _offer.asStateFlow()
    fun showOffer(release: ReleaseInfo) { _offer.value = release; _banner.value = null }
    fun closeOffer() { _offer.value = null }

    /** Última versión nueva encontrada en esta sesión (para abrir «Actualizar a X» desde la notificación). */
    val lastFound: ReleaseInfo? get() = (_result.value as? CheckResult.NewVersion)?.release ?: found
    private var found: ReleaseInfo? = null

    /** Enseña la franja dentro de la app (PC, o Android sin permiso de notificaciones). */
    fun showBanner(release: ReleaseInfo) { _banner.value = release }
    fun dismissBanner() { _banner.value = null }

    companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
