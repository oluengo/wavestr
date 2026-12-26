package io.github.oluengo.wavestr.ui.settings

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.oluengo.wavestr.AppContainer
import io.github.oluengo.wavestr.BuildConfig
import io.github.oluengo.wavestr.R
import io.github.oluengo.wavestr.ui.common.SectionLabel
import io.github.oluengo.wavestr.ui.theme.Rs
import io.github.oluengo.wavestr.update.CheckResult
import io.github.oluengo.wavestr.update.InstallState
import io.github.oluengo.wavestr.update.ReleaseInfo
import kotlinx.coroutines.launch

/** Pide el permiso de notificaciones (Android 13+) solo si hace falta; si se niega, el aviso sale en la app. */
@Composable
private fun rememberNotificationAsk(): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val ctx = LocalContext.current
    return {
        if (Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/** Ajustes › Actualizaciones: selector, «Buscar ahora» y dónde se publican las versiones. */
@Composable
fun UpdatesSection(c: AppContainer) {
    val m = c.updates.manager
    val enabled by m.enabled.collectAsStateWithLifecycle()
    val result by m.result.collectAsStateWithLifecycle()
    val checking by m.checking.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val askNotifications = rememberNotificationAsk()

    Group {
        Text(stringResource(R.string.upd_toggle), fontWeight = FontWeight.SemiBold)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            SegmentedButton(selected = !enabled, onClick = { m.setEnabled(false) }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.upd_no)) }
            SegmentedButton(selected = enabled, onClick = { m.setEnabled(true); askNotifications() }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.upd_yes)) }
        }
        Text(stringResource(R.string.upd_privacy_note), color = Rs.colors.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        HorizontalDivider(color = Rs.colors.line, modifier = Modifier.padding(vertical = 12.dp))
        Text(
            stringResource(R.string.upd_installed, m.currentVersion, stringResource(if (BuildConfig.BETA) R.string.upd_channel_beta else R.string.upd_channel_stable)),
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { scope.launch { m.checkNow() } }, enabled = !checking) {
                Text(stringResource(if (checking) R.string.upd_checking else R.string.upd_check_now))
            }
        }
        when (val r = result) {
            is CheckResult.NewVersion -> Column(Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.upd_result_new, r.release.version), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                // Como en Mimamori: se actualiza dentro de la app (si la release no trae APK, la página).
                TextButton(onClick = { if (r.release.apkUrl != null) m.showOffer(r.release) else openUrl(ctx, r.release.url) }) {
                    Text(stringResource(R.string.upd_update_to, r.release.version))
                }
            }
            is CheckResult.UpToDate -> Text(stringResource(R.string.upd_result_ok, m.currentVersion), modifier = Modifier.padding(top = 8.dp))
            CheckResult.Offline -> Text(stringResource(R.string.upd_result_offline), color = Rs.colors.muted, modifier = Modifier.padding(top = 8.dp))
            null -> {}
        }
    }

    // Dónde se publican (antes en Acerca de): Zapstore, Obtainium, versiones y comprobar el APK.
    val clipboard = LocalClipboardManager.current
    SectionLabel(stringResource(R.string.upd_where))
    Group {
        Text(stringResource(R.string.upd_body), color = Rs.colors.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 4.dp))
        LinkRow(Icons.Outlined.Storefront, "Zapstore", stringResource(R.string.upd_zapstore_sub), "↗") { openUrl(ctx, ZAPSTORE_URL) }
        HorizontalDivider(color = Rs.colors.line)
        val copied = stringResource(R.string.copied)
        LinkRow(Icons.Outlined.Update, "Obtainium", stringResource(R.string.upd_obtainium_sub, "github.com/oluengo/wavestr"), "↗",
            trailing = {
                IconButton(onClick = {
                    clipboard.setText(AnnotatedString(REPO_URL)); Toast.makeText(ctx, copied, Toast.LENGTH_SHORT).show()
                }) { Icon(Icons.Outlined.ContentCopy, stringResource(R.string.upd_copy_link), tint = Rs.colors.muted, modifier = Modifier.size(20.dp)) }
            },
        ) { openUrl(ctx, OBTAINIUM_URL) }
        HorizontalDivider(color = Rs.colors.line)
        LinkRow(Icons.Outlined.NewReleases, stringResource(R.string.upd_releases),
            stringResource(if (BuildConfig.BETA) R.string.upd_releases_beta_sub else R.string.upd_releases_sub), "↗") {
            openUrl(ctx, if (BuildConfig.BETA) "$REPO_URL/releases/tag/wavestr-beta" else "$REPO_URL/releases/latest")
        }
        var fpOpen by remember { mutableStateOf(false) }
        Text(
            (if (fpOpen) "▾ " else "▸ ") + stringResource(R.string.upd_check_apk),
            color = Rs.colors.muted, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 6.dp).clickable { fpOpen = !fpOpen }.padding(vertical = 4.dp),
        )
        if (fpOpen) {
            Text(stringResource(R.string.about_fingerprint), color = Rs.colors.muted, style = MaterialTheme.typography.bodySmall)
            Text(SIGN_FP, fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 13.sp, color = Rs.colors.muted,
                modifier = Modifier.padding(top = 4.dp).clickable { clipboard.setText(AnnotatedString(SIGN_FP)); Toast.makeText(ctx, copied, Toast.LENGTH_SHORT).show() })
        }
    }
}

/** Ajustes › Privacidad: a qué se conecta Wavestr. */
@Composable
fun PrivacySection(c: AppContainer) {
    val updatesOn by c.updates.manager.enabled.collectAsStateWithLifecycle()
    Group {
        Text(stringResource(R.string.priv_title), fontWeight = FontWeight.SemiBold)
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.priv_relays, R.string.priv_radiobrowser, R.string.priv_stations, R.string.priv_wallet).forEach {
                Text("• " + stringResource(it), style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                "• " + stringResource(R.string.priv_github) + " " + stringResource(if (updatesOn) R.string.priv_github_on else R.string.priv_github_off),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(stringResource(R.string.priv_none), color = Rs.colors.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
    }
    SectionLabel(stringResource(R.string.priv_perms))
    Group {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("• " + stringResource(R.string.priv_perm_notify), style = MaterialTheme.typography.bodyMedium)
            Text("• " + stringResource(R.string.priv_perm_install), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** «Actualizar a X»: qué va a pasar, antes de empezar; y la barra de progreso. */
@Composable
fun UpdateOfferDialog(c: AppContainer) {
    val release = c.updates.manager.offer.collectAsStateWithLifecycle().value ?: return
    val state by c.updates.installer.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val close = { c.updates.installer.reset(); c.updates.manager.closeOffer() }
    // Esperando a Android no bloquea: si no responde, se puede cerrar («Ahora no») o repetir («Actualizar»).
    val busy = state is InstallState.Downloading || state == InstallState.Verifying
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text(stringResource(R.string.upd_update_to, release.version)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { openUrl(ctx, release.url) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                        Text(stringResource(R.string.upd_news) + " ↗")
                    }
                    release.apkSize?.let { Text(" · " + stringResource(R.string.upd_size, sizeMb(it)), color = Rs.colors.muted) }
                }
                listOf(R.string.upd_step1, R.string.upd_step2, R.string.upd_step3, R.string.upd_step4).forEachIndexed { i, step ->
                    Text("${i + 1}. " + stringResource(step), style = MaterialTheme.typography.bodyMedium)
                }
                Text(stringResource(R.string.upd_same_apk), color = Rs.colors.muted, style = MaterialTheme.typography.bodySmall)
                when (val st = state) {
                    is InstallState.Downloading -> {
                        val pct = st.percent
                        Text(stringResource(R.string.upd_downloading) + (pct?.let { " $it %" } ?: ""), fontWeight = FontWeight.SemiBold)
                        if (pct != null) LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    InstallState.Verifying -> { Text(stringResource(R.string.upd_verifying), fontWeight = FontWeight.SemiBold); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    InstallState.Confirming -> { Text(stringResource(R.string.upd_confirming), fontWeight = FontWeight.SemiBold); LinearProgressIndicator(progress = { 1f }, modifier = Modifier.fillMaxWidth()) }
                    InstallState.NeedsPermission -> Text(stringResource(R.string.upd_need_permission), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    InstallState.BadSignature -> Text(stringResource(R.string.upd_bad_signature), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    InstallState.Offline -> Text(stringResource(R.string.upd_result_offline), color = MaterialTheme.colorScheme.error)
                    InstallState.Failed -> Text(stringResource(R.string.upd_failed), color = MaterialTheme.colorScheme.error)
                    InstallState.Idle -> {}
                }
            }
        },
        dismissButton = { if (!busy) TextButton(onClick = close) { Text(stringResource(R.string.upd_not_now)) } },
        confirmButton = {
            when (state) {
                InstallState.NeedsPermission -> Button(onClick = { c.updates.update(release) }) { Text(stringResource(R.string.upd_open_settings)) }
                InstallState.BadSignature -> Button(onClick = close) { Text(stringResource(R.string.close)) }
                else -> Button(onClick = { c.updates.update(release) }, enabled = !busy) { Text(stringResource(R.string.upd_update)) }
            }
        },
    )
}

/** La confirmación de Android, cuando la pide (como en Mimamori). */
@Composable
fun UpdateConfirmHost(c: AppContainer) {
    val ctx = LocalContext.current
    val confirm by c.updates.confirm.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(confirm) {
        confirm?.let {
            c.updates.confirmShown()
            runCatching { ctx.startActivity(it) }.onFailure { c.updates.installer.androidAnswered(false) }
        }
    }
}

private fun sizeMb(bytes: Long): String = java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1; minimumFractionDigits = 1 }.format(bytes / 1_000_000.0) + " MB"

/** La pregunta de la primera vez (una sola vez, tras instalar o actualizar). */
@Composable
fun UpdatesAskDialog(c: AppContainer) {
    val m = c.updates.manager
    val show by m.askPending.collectAsStateWithLifecycle()
    val askNotifications = rememberNotificationAsk()
    if (!show) return
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.upd_ask_title)) },
        text = { Text(stringResource(R.string.upd_ask_body)) },
        dismissButton = { TextButton(onClick = { m.answerFirstRun(false) }) { Text(stringResource(R.string.upd_no)) } },
        confirmButton = { Button(onClick = { m.answerFirstRun(true); askNotifications() }) { Text(stringResource(R.string.upd_ask_yes)) } },
    )
}

/** Franja dentro de la app cuando no se puede avisar con una notificación. */
@Composable
fun UpdateBanner(c: AppContainer) {
    val release: ReleaseInfo = c.updates.manager.banner.collectAsStateWithLifecycle().value ?: return
    val ctx = LocalContext.current
    Surface(color = Rs.colors.accentSoft, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.upd_notify_title, release.version), fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.upd_notify_body, c.updates.manager.currentVersion), style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { if (release.apkUrl != null) c.updates.manager.showOffer(release) else { openUrl(ctx, release.url); c.updates.manager.dismissBanner() } }) {
                Text(stringResource(R.string.upd_update))
            }
            IconButton(onClick = { c.updates.manager.dismissBanner() }) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
        }
    }
}
