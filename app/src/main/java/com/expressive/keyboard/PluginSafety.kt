package com.expressive.keyboard

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

/** What one enabled plugin may do with sensitive permissions, and which of them it is using right now. */
internal data class SensitiveUse(val id: String, val name: String, val perms: Set<String>, val live: Set<String>)

internal object PluginSafety {
    /** Permissions that give a plugin access to what the user types, hears, does or plays. */
    val SENSITIVE = setOf("read_text", "clipboard", "microphone", "sensors", "media", "notifications", "app_info")

    fun label(perm: String): String = when (perm) {
        "read_text" -> tr("typed text")
        "clipboard" -> tr("clipboard")
        "microphone" -> tr("microphone level")
        "sensors" -> tr("motion sensors")
        "media" -> tr("now playing")
        "notifications" -> tr("notification apps")
        "app_info" -> tr("current app")
        else -> perm
    }

    /** The cases that turn the shield red and show the red chip. See [SecurityLogic.dangerous]. */
    fun dangerous(u: SensitiveUse): Boolean = SecurityLogic.dangerous(u.perms, u.live)

    /** Marks a plugin trusted or not. Plugins cannot do this: the key is not one a plugin may change. */
    fun setTrusted(context: Context, current: Set<String>, id: String, on: Boolean) {
        val next = if (on) current + id else current - id
        KeyboardPrefs.edit(context) { putString("security_trusted", next.joinToString(",")) }
    }
}

/** Bright red of the danger chip and shield: it never follows the theme colour, so it cannot blend in. */
internal val DangerRed = Color(0xFFFF1E1E)

private const val SHAKE_MS = 2000L

/** Two seconds of side-to-side shaking, once. Used by the danger chip and the shield. */
private suspend fun Animatable<Float, AnimationVector1D>.shakeTwoSeconds(amplitudePx: Float) {
    val end = SystemClock.elapsedRealtime() + SHAKE_MS
    while (SystemClock.elapsedRealtime() < end) {
        animateTo(amplitudePx, tween(55))
        animateTo(-amplitudePx, tween(55))
    }
    animateTo(0f, tween(70))
}

/**
 * 12.1.0 beta 6. Drawn by the keyboard itself, above everything a plugin can draw, so a plugin cannot cover it.
 * - the chip: slides in for about two seconds when something is new (first use of a permission, an update, a new permission, a new
 *   internet address), then fades. Danger (microphone, or text/clipboard/media together with internet) is a bright red chip that shakes
 *   for two seconds and has "Mute 1h". A trusted plugin never shows the chip.
 * - the details list: opened by tapping the chip or the toolbar shield; plugins, what they can reach, and counts of what they did.
 * Only reminders: nothing here blocks or switches anything off, and nothing runs while the keyboard is not on screen.
 */
@Composable
internal fun BoxScope.SecurityIndicatorLayer(settings: KeyboardSettings, palette: KeyPalette) {
    val context = LocalContext.current
    val chipOn = settings.securityReminder
    val shieldOn = settings.securityShield
    val trusted = remember(settings.securityTrusted) { settings.securityTrustedSet }
    val trustedNow by rememberUpdatedState(trusted)
    val chipOnNow by rememberUpdatedState(chipOn)
    var uses by remember { mutableStateOf(emptyList<SensitiveUse>()) }
    var chip by remember { mutableStateOf<PluginWatch.Chip?>(null) }
    var visible by remember { mutableStateOf(false) }

    // look at the plugins every two seconds, as the old reminder did; with the chip and the shield both off nothing runs
    LaunchedEffect(chipOn || shieldOn) {
        if (!chipOn && !shieldOn) {
            PluginWatch.shield.intValue = 0
            return@LaunchedEffect
        }
        while (true) {
            val cur = ScriptHost.sensitiveUse()
            if (cur != uses) uses = cur
            PluginWatch.poll(context, cur, trustedNow, chipOnNow)
            delay(2000)
        }
    }
    // show the queued chips one at a time
    LaunchedEffect(chipOn) {
        if (!chipOn) {
            visible = false
            return@LaunchedEffect
        }
        while (true) {
            val next = PluginWatch.nextChip()
            if (next == null) {
                delay(300)
                continue
            }
            if (next.pluginId in trustedNow) continue
            chip = next
            visible = true
            delay(if (next.danger) 4200L else 2400L)
            visible = false
            delay(300)
        }
    }

    val fade by animateFloatAsState(if (visible) 1f else 0f, tween(if (visible) 180 else 260), label = "securityChip")
    val shown = chip
    if (shown != null && fade > 0.01f) {
        val shake = remember { Animatable(0f) }
        val amp = with(LocalDensity.current) { 7.dp.toPx() }
        LaunchedEffect(shown) {
            if (shown.danger) shake.shakeTwoSeconds(amp) else shake.snapTo(0f)
        }
        val bg = if (shown.danger) DangerRed else palette.accentSoft
        val fg = if (shown.danger) Color.White else palette.onAccentSoft
        Row(
            Modifier.align(Alignment.TopEnd)
                .padding(top = 8.dp, start = 10.dp, end = if (shieldOn) 52.dp else 10.dp)
                .graphicsLayer {
                    this.alpha = fade
                    translationX = shake.value
                    translationY = (1f - fade) * -10f
                }
                .clip(RoundedCornerShape(50)).glassFill(bg, RoundedCornerShape(50))
                .clickable {
                    PluginWatch.detailsOpen.value = true
                    visible = false
                }
                .padding(start = 10.dp, end = if (shown.danger) 4.dp else 12.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                if (shown.perm == "microphone") Icons.Rounded.Mic else if (shown.danger) Icons.Rounded.Warning else Icons.Rounded.Visibility,
                null, tint = fg, modifier = Modifier.size(15.dp)
            )
            Text(
                // the label is shown in full: it takes all the room the chip has (up to two lines), and only then is it cut
                shown.text, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
            )
            if (shown.danger) {
                Box(
                    Modifier.clip(RoundedCornerShape(50)).border(1.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(50))
                        .clickable {
                            PluginWatch.mute(shown.pluginId)
                            visible = false
                        }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(tr("Mute 1h"), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
    if (PluginWatch.detailsOpen.value) SecurityDetails(uses, trusted, palette, settings.frostPluginPanel)
}

/** The toolbar shield: quiet, lit in the theme colour while a plugin uses something, bright red (and a two second shake) in danger. */
@Composable
internal fun SecurityShield(palette: KeyPalette, quiet: Color) {
    val state = PluginWatch.shield.intValue
    val epoch = PluginWatch.dangerEpoch.intValue
    val shake = remember { Animatable(0f) }
    val amp = with(LocalDensity.current) { 4.dp.toPx() }
    val lastEpoch = remember { intArrayOf(epoch) }
    LaunchedEffect(epoch) {
        // a shake only for a reminder that starts while the toolbar is showing, not each time the toolbar is drawn again
        if (epoch == lastEpoch[0]) return@LaunchedEffect
        lastEpoch[0] = epoch
        shake.shakeTwoSeconds(amp)
    }
    val tint by animateColorAsState(
        when (state) { 2 -> DangerRed; 1 -> palette.accent; else -> quiet.copy(alpha = 0.55f) }, tween(200), label = "shieldTint"
    )
    val bg by animateColorAsState(
        when (state) { 2 -> DangerRed.copy(alpha = 0.2f); 1 -> palette.accent.copy(alpha = 0.16f); else -> Color.Transparent }, tween(200), label = "shieldBg"
    )
    Box(
        Modifier.size(width = 40.dp, height = 36.dp)
            .graphicsLayer { translationX = shake.value }
            .clip(CircleShape).glassFill(bg, CircleShape)
            .clickable { PluginWatch.detailsOpen.value = !PluginWatch.detailsOpen.value },
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.Security, tr("Plugin access"), tint = tint, modifier = Modifier.size(20.dp))
    }
}

/** A plain list: each plugin, what it can reach in simple words, and counts of what it did. Never the content. */
@Composable
private fun BoxScope.SecurityDetails(uses: List<SensitiveUse>, trusted: Set<String>, palette: KeyPalette, frost: Boolean) {
    val context = LocalContext.current
    DisposableEffect(Unit) { onDispose { PluginWatch.detailsOpen.value = false } }
    var counts by remember { mutableStateOf(ScriptHost.accessCounts()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            counts = ScriptHost.accessCounts()
        }
    }
    val fg = contentColorFor(palette.panel)
    val muted = fg.copy(alpha = 0.65f)
    val shape = RoundedCornerShape(20.dp)
    // beta 44: "Frost the plugin panel": the frozen blur of the keyboard picture under the panel; without that picture the panel stays as it was
    val frostPanel = (frost || LocalBackdrop.current?.glassAll == true) && LocalBackdrop.current?.bitmap != null
    val videoPanel = LocalFrostKeys.current
    Column(
        Modifier.align(Alignment.TopCenter).padding(top = 6.dp, start = 8.dp, end = 8.dp).fillMaxWidth()
            .then(
                if (videoPanel) Modifier.videoFrost(20.dp, palette.panel)
                else if (frostPanel) Modifier.frostSurface(shape, palette.panel.copy(alpha = 0.55f), palette.panel)
                else Modifier.clip(shape).background(palette.panel)
            )
            .border(1.dp, palette.outline, shape).padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Security, null, tint = palette.accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(tr("What plugins can reach"), color = fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Box(
                Modifier.clip(CircleShape).clickable { PluginWatch.detailsOpen.value = false }.padding(6.dp)
            ) { Icon(Icons.Rounded.Close, tr("Close"), tint = muted, modifier = Modifier.size(18.dp)) }
        }
        Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
            if (uses.isEmpty()) {
                Text(tr("No enabled plugin has sensitive access."), color = muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
            }
            for (u in uses) {
                val isTrusted = u.id in trusted
                val mine = counts[u.id].orEmpty()
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            u.name + if (isTrusted) " · " + tr("trusted") else "", color = if (PluginSafety.dangerous(u) && !isTrusted) DangerRed else fg,
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            tr("Can reach") + ": " + u.perms.filter { it in PluginSafety.SENSITIVE }.joinToString(", ") { PluginSafety.label(it) } +
                                if ("network" in u.perms) " · " + tr("internet") else "",
                            color = muted, fontSize = 12.sp
                        )
                        for (perm in listOf("microphone", "read_text", "clipboard", "media", "notifications", "sensors", "app_info")) {
                            val n = mine[perm] ?: 0
                            if (n > 0) Text(tr(SecurityLogic.countVerb(perm)) + " " + n + " " + tr(if (n == 1) "time" else "times"), color = muted, fontSize = 12.sp)
                        }
                    }
                    TextButton(onClick = { PluginSafety.setTrusted(context, trusted, u.id, !isTrusted) }) {
                        Text(if (isTrusted) tr("Untrust") else tr("Trust"))
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Counts only. What a plugin read is never shown or saved."), color = muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                PluginWatch.detailsOpen.value = false
                runCatching { context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text(tr("Settings")) }
        }
    }
}

/** Settings → Plugins: the chip and shield switches, the trusted plugins, and the media access help. */
@Composable
internal fun PluginSecuritySection(settings: KeyboardSettings) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val plugins = PluginRepository.plugins
    val off = PluginRepository.disabled
    val trusted = remember(settings.securityTrusted) { settings.securityTrustedSet }
    val withAccess = plugins.filter { it.id !in off && it.permissions.any { p -> p in PluginSafety.SENSITIVE } }
    SettingsSection(tr("Plugin security")) {
        ToggleItem(
            Icons.Rounded.Visibility, tr("Activity chip"),
            tr("A small chip shows for a moment the first time a plugin uses something sensitive, and again when something changes: an update, a new permission or a new internet address. Dangerous use (the microphone, or text, clipboard or now playing together with internet) shows a bright red chip that shakes for two seconds and can be muted for an hour. Nothing is ever blocked"),
            settings.securityReminder
        ) { v -> KeyboardPrefs.edit(context) { putBoolean("security_reminder", v) } }
        ToggleItem(
            Icons.Rounded.Security, tr("Shield in the toolbar"),
            tr("A shield that stays quiet until a plugin uses something sensitive, then lights in the theme colour. Tap it to see what each plugin can reach and how often it did. Danger turns it bright red"),
            settings.securityShield
        ) { v -> KeyboardPrefs.edit(context) { putBoolean("security_shield", v) } }
        if (plugins.any { it.settingsLayout != null }) {
            ToggleItem(
                Icons.Rounded.Extension, tr("Plugins may arrange Settings"),
                tr("Plugins with the settings_layout permission can reorder, pin or hide pages on the Settings home screen. Plugins, Backup and About always stay visible"),
                settings.pluginSettingsLayout
            ) { v -> KeyboardPrefs.edit(context) { putBoolean("plugin_settings_layout", v) } }
        }
        if (plugins.any { it.toolbarLayout != null }) {
            ToggleItem(
                Icons.Rounded.Extension, tr("Plugins may arrange the toolbar"),
                tr("Plugins with the toolbar_layout permission can reorder and hide buttons on the keyboard toolbar. Plugins and Settings always stay visible"),
                settings.pluginToolbarLayout
            ) { v -> KeyboardPrefs.edit(context) { putBoolean("plugin_toolbar_layout", v) } }
        }
        withAccess.forEach { p ->
            val isTrusted = p.id in trusted
            GroupItem {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(tr(p.name) + if (isTrusted) " · " + tr("trusted") else "", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                        Text(
                            p.permissions.filter { it in PluginSafety.SENSITIVE }.joinToString(" · ") { PluginSafety.label(it) } +
                                if ("network" in p.permissions) " · " + tr("internet") else "",
                            style = MaterialTheme.typography.bodySmall, color = if (isTrusted) cs.onSurfaceVariant else cs.error
                        )
                    }
                    TextButton(onClick = { PluginSafety.setTrusted(context, trusted, p.id, !isTrusted) }) {
                        Text(if (isTrusted) tr("Untrust") else tr("Trust"))
                    }
                    if (!p.builtIn) TextButton(onClick = { PluginRepository.setEnabled(context, p.id, false) }) { Text(tr("Выключить")) }
                }
            }
        }
    }
    if (plugins.any { "media" in it.permissions && it.id !in off }) MediaAccessSection()
}

@Composable
private fun MediaAccessSection() {
    val context = LocalContext.current
    var access by remember { mutableStateOf(MediaBridge.hasAccess(context)) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) access = MediaBridge.hasAccess(context) }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    SettingsSection(tr("Media access")) {
        ActionItem(
            Icons.Rounded.MusicNote,
            if (access) tr("Now-playing info: allowed") else tr("Allow now-playing info"),
            tr("Title, artist, cover and position need \"Notification access\" for this app. The keyboard only reads media sessions, never notification text. Without it plugins only see whether music plays"),
            onClick = { openSystem(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        )
        ActionItem(
            Icons.Rounded.Info, tr("Restricted settings (Android 13+)"),
            tr("If the Notification access switch is greyed out: open App info, tap the three dots and choose \"Allow restricted settings\""),
            onClick = {
                openSystem(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
            }
        )
    }
}

private fun openSystem(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
