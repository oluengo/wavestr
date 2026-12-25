package io.github.oluengo.wavestr.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.oluengo.wavestr.BuildConfig
import io.github.oluengo.wavestr.R
import io.github.oluengo.wavestr.data.PrefsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Aviso de versiones nuevas en Android. La lógica (cuándo mirar, canal, una vez por versión) está en
 * [UpdateManager]; aquí, la notificación. Solo se llama al abrir la app (MainActivity): nunca en
 * segundo plano ni en Android Auto.
 */
class AppUpdates(private val app: Context, http: OkHttpClient) {
    val manager = UpdateManager(
        PrefsStore(app, "updates"),
        UpdateChecker(UpdateChecker.okHttp(http, "Wavestr/${BuildConfig.VERSION_NAME} (github.com/oluengo/wavestr)")),
        BuildConfig.VERSION_NAME.substringBefore("-debug"),
        BuildConfig.BETA,
    )

    /** ¿Puede salir una notificación? (Android 13+: hace falta el permiso.) */
    fun canNotify(): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(app).areNotificationsEnabled()

    /** Al abrir la app: si toca, mira en segundo plano de la corrutina (sin bloquear nada) y avisa. */
    fun onAppOpen(scope: CoroutineScope) {
        if (!manager.isDue()) return
        scope.launch {
            val r = manager.autoCheck() ?: return@launch
            if (!notify(r)) manager.showBanner(r)
        }
    }

    /** Notificación «Wavestr X disponible»; al tocarla, la página de la release en el navegador. */
    fun notify(r: ReleaseInfo): Boolean {
        if (!canNotify()) return false
        val nm = app.getSystemService(NotificationManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.upd_channel), NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            app, 7001,
            Intent(Intent.ACTION_VIEW, Uri.parse(r.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(app.getString(R.string.upd_notify_title, r.version))
            .setContentText(app.getString(R.string.upd_notify_body, manager.currentVersion))
            .setStyle(NotificationCompat.BigTextStyle().bigText(app.getString(R.string.upd_notify_body, manager.currentVersion)))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        return runCatching { NotificationManagerCompat.from(app).notify(NOTIFICATION_ID, n) }.isSuccess
    }

    companion object {
        private const val CHANNEL = "updates"
        private const val NOTIFICATION_ID = 7001
    }
}
