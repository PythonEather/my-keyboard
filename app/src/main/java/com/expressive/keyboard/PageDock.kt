package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// ============================================================================
// 12.0.0 beta 3: the dock. A page that changes how the keyboard looks keeps a picture of the keyboard pinned under its
// header, outside the scrolling part, so every slider, colour and switch can be judged without scrolling back up.
// The Animations page has its own dock with a playing keyboard (AnimLivePreview).
// ============================================================================

/** The pages that dock the keyboard preview (new look only). */
internal val DOCK_PAGES = setOf(SettingsPage.COLORS, SettingsPage.THEMES, SettingsPage.SIZE, SettingsPage.KEYS, SettingsPage.EXTRAS)

/** 12.1.0 beta 81: the dock shows the real keys (you can type on them) or the drawn picture. Kept while the app is open. */
internal object PreviewMode {
    var live by mutableStateOf(true)
}

/** The keyboard as it looks now: your theme's real keys with a plugin theme, otherwise the standard picture. Tap the title to fold it. */
@Composable
internal fun PreviewDock(settings: KeyboardSettings, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    var folded by rememberSaveable { mutableStateOf(false) }
    val dark = keyboardIsDark(settings)
    val plugin = PluginRepository.skinPlugin(settings)
    val base = plugin?.skin
    // the picture is the heaviest part of these pages: it is built two frames after the page, so opening the page does not wait for it
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        withFrameNanos { }
        ready = true
    }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(12.dp)).clickable { folded = !folded }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(tr("Предпросмотр"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = cs.primary)
            Icon(if (folded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp, null, tint = cs.primary)
            // a plugin theme keeps its own preview, so the switch is only for the standard keys
            if (plugin == null && !folded) {
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.clip(CircleShape)
                        .background(if (PreviewMode.live) cs.primaryContainer else cs.surfaceContainerHighest)
                        .clickable { PreviewMode.live = !PreviewMode.live }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        uiL("Try typing", "Печатать"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                        color = if (PreviewMode.live) cs.onPrimaryContainer else cs.onSurfaceVariant, maxLines = 1
                    )
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(visible = !folded) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(glassSurface(cs.surfaceBright))) {
                if (!ready) Box(Modifier.fillMaxWidth().height(170.dp))
                else if (plugin != null && base != null) {
                    val skin = remember(plugin, settings.skinOptions, settings.userAccent, settings.colorAccentText, settings.keyOpacity, dark) {
                        runCatching { ThemeOptions.build(plugin, base, ThemeOptions.values(settings, plugin.id), settings, dark) }.getOrNull()
                    }
                    SkinMiniPreview(skin, settings, Modifier.fillMaxWidth().height(170.dp).padding(12.dp), interactive = true)
                } else if (PreviewMode.live) LiveKeyboardPreview(settings, Modifier.padding(12.dp))
                else StylePreview(settings, rememberSpec(settings))
            }
        }
    }
}
