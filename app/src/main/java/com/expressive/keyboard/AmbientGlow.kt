package com.expressive.keyboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * 12.2.0 beta 20: ambient glow, a soft light at the top of the keyboard, drawn under the keys. It is for Dark and AMOLED looks only, in the
 * accent colour or a colour the user picks, and it turns itself off when a photo or a video wallpaper is set. It does not animate.
 */
internal object AmbientGlow {
    /** Dark means the Dark or AMOLED theme, or System while the phone is dark, and a keyboard background that really is dark. */
    fun isDark(themeMode: String, systemDark: Boolean, backgroundLuminance: Float): Boolean {
        val modeDark = when (themeMode) {
            "DARK", "AMOLED" -> true
            "LIGHT" -> false
            else -> systemDark
        }
        return modeDark && backgroundLuminance < 0.5f
    }

    /** True when the glow is shown: the switch is on, the look is dark, and no photo or video wallpaper is set. */
    fun shown(on: Boolean, dark: Boolean, hasPhoto: Boolean, hasVideo: Boolean): Boolean = on && dark && !hasPhoto && !hasVideo

    /** The colour of the light: the user's pick, or the accent colour when none is picked (0). */
    fun colorOf(picked: Int, accent: Color): Color = if (picked == 0) accent else Color(picked or -0x1000000)

    /** The opacity of the strongest part of the light, from the strength slider. */
    fun topAlpha(strength: Float): Float = (strength.coerceIn(0f, 1f) * 0.5f).coerceIn(0f, 0.5f)
}

@Composable
internal fun BoxScope.AmbientGlowLayer(settings: KeyboardSettings, palette: KeyPalette) {
    if (!settings.ambientGlow) return
    val dark = AmbientGlow.isDark(settings.themeMode, isSystemInDarkTheme(), palette.background.luminance())
    if (!AmbientGlow.shown(true, dark, settings.hasBackgroundImage, settings.liveBgVersion != 0L)) return
    val color = AmbientGlow.colorOf(settings.ambientGlowColor, palette.accent)
    val top = AmbientGlow.topAlpha(settings.ambientGlowStrength)
    val reach = settings.ambientGlowReach
    Canvas(Modifier.matchParentSize()) {
        val h = size.height * reach
        if (h <= 0f) return@Canvas
        drawRect(
            Brush.verticalGradient(
                0f to color.copy(alpha = top),
                0.45f to color.copy(alpha = top * 0.35f),
                1f to Color.Transparent,
                startY = 0f, endY = h
            ),
            size = androidx.compose.ui.geometry.Size(size.width, h)
        )
    }
}
