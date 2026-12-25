package io.github.oluengo.wavestr.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.oluengo.wavestr.desktop.AppInfo
import io.github.oluengo.wavestr.desktop.DesktopContainer
import io.github.oluengo.wavestr.desktop.t
import io.github.oluengo.wavestr.update.CheckResult
import kotlinx.coroutines.launch

private const val RELEASES = "https://github.com/oluengo/wavestr/releases"

/** Ajustes › Actualizaciones (PC): selector, «Buscar ahora» y dónde se publican las versiones. */
@Composable
fun UpdatesSection(c: DesktopContainer) {
    val m = c.updates
    val enabled by m.enabled.collectAsState()
    val result by m.result.collectAsState()
    val checking by m.checking.collectAsState()
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    Group {
        Text(t("upd_toggle"), fontWeight = FontWeight.SemiBold)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            SegmentedButton(!enabled, { m.setEnabled(false) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(t("upd_no")) }
            SegmentedButton(enabled, { m.setEnabled(true) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(t("upd_yes")) }
        }
        Text(t("upd_privacy_note"), color = Rs.colors.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        HorizontalDivider(color = Rs.colors.line, modifier = Modifier.padding(vertical = 12.dp))
        Text(t("upd_installed", m.currentVersion, t(if (AppInfo.beta) "upd_channel_beta" else "upd_channel_stable")))
        OutlinedButton(onClick = { scope.launch { m.checkNow() } }, enabled = !checking, modifier = Modifier.padding(top = 8.dp)) {
            Text(t(if (checking) "upd_checking" else "upd_check_now"))
        }
        when (val r = result) {
            is CheckResult.NewVersion -> Column(Modifier.padding(top = 8.dp)) {
                Text(t("upd_result_new", r.release.version), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                TextButton(onClick = { runCatching { uri.openUri(r.release.url) } }) { Text(t("upd_view_download") + " ↗") }
            }
            is CheckResult.UpToDate -> Text(t("upd_result_ok", m.currentVersion), modifier = Modifier.padding(top = 8.dp))
            CheckResult.Offline -> Text(t("upd_result_offline"), color = Rs.colors.muted, modifier = Modifier.padding(top = 8.dp))
            null -> {}
        }
    }
    SectionLabel(t("upd_where"))
    Group {
        Text(t("upd_body"), color = Rs.colors.muted, style = MaterialTheme.typography.bodySmall)
        Row(
            Modifier.fillMaxWidth().clickable { runCatching { uri.openUri(if (AppInfo.beta) "$RELEASES/tag/wavestr-beta" else "$RELEASES/latest") } }.padding(vertical = 8.dp),
        ) {
            Text(t("upd_releases"), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("↗", color = Rs.colors.muted)
        }
    }
}

/** Ajustes › Privacidad (PC): a qué se conecta Wavestr. */
@Composable
fun PrivacySection(c: DesktopContainer) {
    val updatesOn by c.updates.enabled.collectAsState()
    Group {
        Text(t("priv_title"), fontWeight = FontWeight.SemiBold)
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("priv_relays", "priv_radiobrowser", "priv_stations", "priv_wallet").forEach { Text("• " + t(it)) }
            Text("• " + t("priv_github") + " " + t(if (updatesOn) "priv_github_on" else "priv_github_off"))
        }
        Text(t("priv_none"), color = Rs.colors.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
    }
}

/** La pregunta de la primera vez (una sola vez, tras instalar o actualizar). */
@Composable
fun UpdatesAskDialog(c: DesktopContainer) {
    val show by c.updates.askPending.collectAsState()
    if (!show) return
    AlertDialog(
        onDismissRequest = {},
        title = { Text(t("upd_ask_title")) },
        text = { Text(t("upd_ask_body")) },
        dismissButton = { TextButton(onClick = { c.updates.answerFirstRun(false) }) { Text(t("upd_no")) } },
        confirmButton = { Button(onClick = { c.updates.answerFirstRun(true) }) { Text(t("upd_ask_yes")) } },
    )
}

/** Franja con el aviso de versión nueva (en PC no hay notificación: sale dentro de la app). */
@Composable
fun UpdateStrip(c: DesktopContainer) {
    val release = c.updates.banner.collectAsState().value ?: return
    val uri = LocalUriHandler.current
    Row(
        Modifier.fillMaxWidth().background(Rs.colors.accentSoft).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(t("upd_notify_title", release.version), fontWeight = FontWeight.SemiBold)
            Text(t("upd_notify_body", c.updates.currentVersion), style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = { runCatching { uri.openUri(release.url) }; c.updates.dismissBanner() }) { Text(t("upd_view_download")) }
        IconButton(onClick = { c.updates.dismissBanner() }) { Icon(Icons.Outlined.Close, t("close")) }
    }
}
