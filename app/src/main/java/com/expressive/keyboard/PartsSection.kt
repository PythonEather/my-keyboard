package com.expressive.keyboard

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

private fun pt(en: String, ru: String) = if (I18n.lang == "ru") ru else en

/**
 * 12.1.0 beta 5, Settings -> Diagnostics -> Smart tools: the parts of the keyboard that fail on their own (3D layers, physics, plugin
 * microphone, word predictor, plugins), how many failures each has lately, and a button to turn a part back on after the part guard
 * switched it off.
 */
@Composable
internal fun PartsSection() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    // the list is read again after a change here and whenever the guard switches a part off
    val off = PartGuard.offParts
    val parts = remember(tick, off) { PartGuard.list(context) }

    SettingsSection(pt("Parts of the keyboard", "Части клавиатуры")) {
        InfoCard(
            Icons.Rounded.Info,
            pt(
                "Each part fails on its own. The first failure reloads it, the second reloads it in a lighter mode, the third switches it off with a message. Failures are forgiven after 24 hours without one. Your settings are never touched.",
                "Каждая часть ломается отдельно. Первый сбой перезагружает её, второй — в облегчённом режиме, третий выключает с сообщением. Сбои прощаются через 24 часа без новых. Настройки не трогаются."
            )
        )
        for (p in parts) {
            val state = when {
                p.off -> pt("Switched off", "Выключено")
                p.strikes > 0 -> pt("Running, ${p.strikes} failure(s) lately", "Работает, сбоев недавно: ${p.strikes}")
                else -> pt("Running", "Работает")
            }
            val why = if (p.reason.isNotBlank() && (p.off || p.strikes > 0)) " · " + p.reason else ""
            if (p.off) {
                ActionItem(Icons.Rounded.Refresh, p.label, state + why + pt(" (tap to turn back on)", " (нажмите, чтобы включить)"), onClick = {
                    turnBackOn(context, p.part)
                    Toast.makeText(context, pt("Turned back on", "Включено снова"), Toast.LENGTH_SHORT).show()
                    tick++
                })
            } else {
                DiagRow(p.label, state + why)
            }
        }
    }
}

private fun turnBackOn(context: android.content.Context, part: String) {
    if (part.startsWith("plugin:")) {
        // setEnabled also clears what the guard remembers about the plugin
        PluginRepository.setEnabled(context, part.removePrefix("plugin:"), true)
        return
    }
    PartGuard.turnBackOn(context, part)
    when (part) {
        PartGuard.GL -> GlSupport.restartTick.intValue++
        PartGuard.AUDIO -> ScriptHost.refreshDevices()
    }
}
