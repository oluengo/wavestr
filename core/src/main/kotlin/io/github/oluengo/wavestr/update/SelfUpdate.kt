package io.github.oluengo.wavestr.update

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException

/** En qué punto va «Actualizar a X» (Android). */
sealed interface InstallState {
    data object Idle : InstallState
    /** Descargando desde GitHub; [percent] null si no se sabe el tamaño. */
    data class Downloading(val percent: Int?) : InstallState
    data object Verifying : InstallState
    /** Esperando a que se confirme en Android. */
    data object Confirming : InstallState
    /** Falta «Instalar apps desconocidas»: se han abierto los ajustes de Android. */
    data object NeedsPermission : InstallState
    data object Offline : InstallState
    /** «La firma no coincide. No se instala.» */
    data object BadSignature : InstallState
    /** Android no lo ha instalado (cancelado o error). */
    data object Failed : InstallState
}

/** Lo que hace el sistema (en Android, PackageManager y PackageInstaller); simulado en las pruebas. */
interface InstallPlatform {
    fun canInstall(): Boolean
    fun openInstallPermission()
    /** Descarga a la caché de la app. Lanza IOException si no hay conexión o queda a medias. */
    suspend fun download(url: String, progress: (Int?) -> Unit): File
    /** Paquete, código de versión y SHA-256 de los certificados del APK; null si no es una app. */
    fun inspect(apk: File): ApkInfo?
    fun self(): ApkInfo
    fun sha256(file: File): String
    /** Pide a Android que lo instale; la respuesta llega a [SelfUpdater.androidAnswered]. Nunca instala sola. */
    fun install(apk: File)
    fun delete(file: File)
}

data class ApkInfo(val packageName: String, val versionCode: Long, val signers: Set<String>)

/** ¿Se puede instalar? Mismo paquete, versión más nueva, mismos certificados y, si la release lo publica, mismo SHA-256. */
object ApkCheck {
    enum class Verdict { OK, BAD_SIGNATURE, NOT_NEWER }

    fun verdict(own: ApkInfo, update: ApkInfo?, expectedSha256: String?, actualSha256: String): Verdict {
        if (update == null || update.packageName != own.packageName) return Verdict.BAD_SIGNATURE
        if (update.signers.isEmpty() || update.signers != own.signers) return Verdict.BAD_SIGNATURE
        if (expectedSha256 != null && !expectedSha256.equals(actualSha256, ignoreCase = true)) return Verdict.BAD_SIGNATURE
        if (update.versionCode <= own.versionCode) return Verdict.NOT_NEWER
        return Verdict.OK
    }
}

/**
 * «Actualizar a X», como en Mimamori: descarga el APK del canal en la caché, comprueba la firma y se lo da a
 * Android para que lo confirme. El archivo se borra al terminar o al fallar. Nunca se instala sola.
 */
class SelfUpdater(private val platform: InstallPlatform) {
    private val _state = MutableStateFlow<InstallState>(InstallState.Idle)
    val state: StateFlow<InstallState> = _state.asStateFlow()
    private var waiting: ReleaseInfo? = null
    private var file: File? = null

    /** Descargando o comprobando. Esperando a Android no cuenta: si Android no responde, se puede cerrar o repetir. */
    val busy: Boolean get() = _state.value is InstallState.Downloading || _state.value == InstallState.Verifying

    /** Al pulsar «Actualizar». */
    suspend fun start(release: ReleaseInfo) {
        if (busy) return
        // Repetir mientras se esperaba a Android: se empieza de cero (el archivo anterior se borra).
        if (_state.value == InstallState.Confirming) finish(InstallState.Idle)
        val url = release.apkUrl ?: run { _state.value = InstallState.Failed; return }
        if (!platform.canInstall()) {
            // Solo la primera vez: Android abre sus ajustes; al volver con el permiso, sigue sola.
            waiting = release
            _state.value = InstallState.NeedsPermission
            platform.openInstallPermission()
            return
        }
        waiting = null
        _state.value = InstallState.Downloading(0)
        val apk = try {
            platform.download(url) { p -> _state.value = InstallState.Downloading(p) }
        } catch (e: IOException) {
            _state.value = InstallState.Offline
            return
        } catch (e: Exception) {
            _state.value = InstallState.Failed
            return
        }
        file = apk
        _state.value = InstallState.Verifying
        val verdict = runCatching {
            ApkCheck.verdict(platform.self(), platform.inspect(apk), release.apkSha256, platform.sha256(apk))
        }.getOrDefault(ApkCheck.Verdict.BAD_SIGNATURE)
        when (verdict) {
            ApkCheck.Verdict.OK -> {
                _state.value = InstallState.Confirming
                runCatching { platform.install(apk) }.onFailure { finish(InstallState.Failed) }
            }
            ApkCheck.Verdict.BAD_SIGNATURE -> finish(InstallState.BadSignature)
            ApkCheck.Verdict.NOT_NEWER -> finish(InstallState.Failed)
        }
    }

    /** Al volver a la app (p. ej. de los ajustes de Android). */
    suspend fun resumed() {
        val r = waiting ?: return
        if (_state.value == InstallState.NeedsPermission && platform.canInstall()) start(r)
    }

    /** Respuesta de Android: instalado (la app se reinicia) o no. */
    fun androidAnswered(success: Boolean) = finish(if (success) InstallState.Idle else InstallState.Failed)

    /** «Ahora no» / cerrar (también si Android no ha respondido). */
    fun reset() {
        if (busy) return
        waiting = null
        finish(InstallState.Idle)
    }

    private fun finish(end: InstallState) {
        file?.let { runCatching { platform.delete(it) } }
        file = null
        _state.value = end
    }
}
