package io.github.oluengo.wavestr.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import io.github.oluengo.wavestr.BuildConfig
import io.github.oluengo.wavestr.MainActivity
import io.github.oluengo.wavestr.R
import io.github.oluengo.wavestr.WavestrApp
import io.github.oluengo.wavestr.data.PrefsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Aviso y actualización dentro de la app, como en Mimamori. La lógica (cuándo mirar, canal, una vez por versión,
 * firma) está en `:core` ([UpdateManager], [SelfUpdater]); aquí, la notificación y Android (descarga, firma,
 * PackageInstaller). Solo se mira al abrir la app: nunca en segundo plano ni en Android Auto. Nunca se instala sola.
 */
class AppUpdates(private val app: Context, private val http: OkHttpClient, private val scope: CoroutineScope) {
    val manager = UpdateManager(
        PrefsStore(app, "updates"),
        UpdateChecker(UpdateChecker.okHttp(http, USER_AGENT)),
        BuildConfig.VERSION_NAME.substringBefore("-debug"),
        BuildConfig.BETA,
    )
    private val platform = AndroidInstall(app, http)
    val installer = SelfUpdater(platform)

    /** La confirmación de Android, cuando la pide (la abre WavestrRoot). */
    private val _confirm = MutableStateFlow<Intent?>(null)
    val confirm = _confirm.asStateFlow()
    fun confirmShown() { _confirm.value = null }

    init {
        // Lo que quedara de una actualización anterior (al instalarse, la app se reinicia sin borrarlo).
        platform.cleanup()
        current = this
    }

    /** ¿Puede salir una notificación? (Android 13+: hace falta el permiso.) */
    fun canNotify(): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(app).areNotificationsEnabled()

    /** Al abrir la app: si toca, mira (sin bloquear nada) y avisa. */
    fun onAppOpen() {
        if (!manager.isDue()) return
        scope.launch {
            val r = manager.autoCheck() ?: return@launch
            if (!notify(r)) manager.showBanner(r)
        }
    }

    /** Desde la notificación: «Actualizar a X» (si hace falta, vuelve a mirar). */
    fun openOffer() {
        manager.lastFound?.let { manager.showOffer(it); return }
        scope.launch { (manager.checkNow() as? CheckResult.NewVersion)?.let { manager.showOffer(it.release) } }
    }

    fun update(release: ReleaseInfo) { scope.launch { installer.start(release) } }

    /** Al volver a la app (p. ej. de «Instalar apps desconocidas»). */
    fun onResumed() { scope.launch { installer.resumed() } }

    internal fun androidAsks(intent: Intent) { _confirm.value = intent }

    /** Notificación «Wavestr X disponible»; al tocarla, «Actualizar a X» dentro de la app. */
    fun notify(r: ReleaseInfo): Boolean {
        if (!canNotify()) return false
        val nm = app.getSystemService(NotificationManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.upd_channel), NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            app, 7001,
            Intent(app, MainActivity::class.java).setAction(ACTION_UPDATE).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val body = app.getString(R.string.upd_notify_body, manager.currentVersion)
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(app.getString(R.string.upd_notify_title, r.version))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        return runCatching { NotificationManagerCompat.from(app).notify(NOTIFICATION_ID, n) }.isSuccess
    }

    companion object {
        const val ACTION_UPDATE = "io.github.oluengo.wavestr.UPDATE"
        private const val CHANNEL = "updates"
        private const val NOTIFICATION_ID = 7001
        private val USER_AGENT = "Wavestr/${BuildConfig.VERSION_NAME} (github.com/oluengo/wavestr)"
        @Volatile internal var current: AppUpdates? = null
    }
}

/** Android: descarga a la caché, lee la firma del APK y se lo pasa a PackageInstaller (siempre con confirmación). */
private class AndroidInstall(private val app: Context, http: OkHttpClient) : InstallPlatform {
    // Sin el límite corto de la comprobación: el APK pesa unos MB.
    private val client = http.newBuilder().retryOnConnectionFailure(false).build()
    private val folder get() = File(app.cacheDir, "updates")

    fun cleanup() { runCatching { folder.deleteRecursively() } }

    override fun canInstall() = app.packageManager.canRequestPackageInstalls()

    override fun openInstallPermission() {
        val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", app.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { app.startActivity(i) }
    }

    override suspend fun download(url: String, progress: (Int?) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = folder.apply { deleteRecursively(); mkdirs() }
        val file = File(dir, "wavestr.apk")
        try {
            client.newCall(Request.Builder().url(url).header("User-Agent", "Wavestr/${BuildConfig.VERSION_NAME}").build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("GitHub ${r.code}")
                val body = r.body ?: throw IOException("vacío")
                val size = body.contentLength()
                file.outputStream().use { out ->
                    val input = body.byteStream()
                    val buf = ByteArray(64 * 1024)
                    var got = 0L
                    var last = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        got += n
                        val p = if (size > 0) (got * 100 / size).toInt() else null
                        if (p != last) { last = p ?: -1; withContext(Dispatchers.Main) { progress(p) } }
                    }
                    if (size > 0 && got != size) throw IOException("descarga a medias")
                }
            }
            file
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw if (e is IOException) e else IOException(e)
        }
    }

    // Como en Tansu: se piden las dos; en algunos Android, getPackageArchiveInfo deja vacío signingInfo y sí da signatures.
    @Suppress("DEPRECATION")
    private val flags get() = PackageManager.GET_SIGNATURES or (if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0)

    private fun info(p: PackageInfo): ApkInfo {
        val modern: List<android.content.pm.Signature> = if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners?.toList().orEmpty() else emptyList()
        @Suppress("DEPRECATION")
        val sigs = modern.ifEmpty { p.signatures?.toList().orEmpty() }
        return ApkInfo(p.packageName, PackageInfoCompat.getLongVersionCode(p), sigs.map { hex(sha(it.toByteArray())) }.toSet())
    }

    override fun inspect(apk: File): ApkInfo? = app.packageManager.getPackageArchiveInfo(apk.path, flags)?.let(::info)
    override fun self(): ApkInfo = info(app.packageManager.getPackageInfo(app.packageName, flags))
    override fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val b = ByteArray(64 * 1024); while (true) { val n = input.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return hex(md.digest())
    }

    override fun install(apk: File) {
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(app.packageName)
        // Nunca sola: Android siempre pide confirmación.
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            s.openWrite("wavestr", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            val answer = Intent(app, UpdateReceiver::class.java)
            val f = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            s.commit(PendingIntent.getBroadcast(app, id, answer, f).intentSender)
        }
    }

    override fun delete(file: File) { file.delete(); folder.deleteRecursively() }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}

/** Las respuestas de Android mientras instala. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val u = AppUpdates.current ?: (context.applicationContext as? WavestrApp)?.container?.updates ?: return
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.let(u::androidAsks) ?: u.installer.androidAnswered(false)
            PackageInstaller.STATUS_SUCCESS -> u.installer.androidAnswered(true)
            else -> {
                Log.w("Wavestr", "Actualización rechazada: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                u.installer.androidAnswered(false)
            }
        }
    }
}
