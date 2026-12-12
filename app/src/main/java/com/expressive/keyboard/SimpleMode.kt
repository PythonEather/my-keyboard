package com.expressive.keyboard

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 12.1.0 beta 87: simple mode for games. While you type in landscape in an app you chose, the keyboard is drawn plain (no theme,
 * wallpaper, blur, glass, animations or key effects) and plugin scripts are stopped. Typing features stay as they are.
 * Nothing is written to your settings: [apply] changes the copy the keyboard reads, so leaving the app or turning the phone
 * brings everything back.
 */
internal object SimpleMode {
    const val ON = "simple_mode"
    /** Package names separated by commas. */
    const val APPS = "simple_mode_apps"
    const val MATERIAL = "simple_mode_material"

    var active by mutableStateOf(false)
        private set
    /** The optional Material You colours, off by default. */
    var material by mutableStateOf(false)
        private set

    fun apps(context: Context): Set<String> =
        (KeyboardPrefs.prefs(context).getString(APPS, "") ?: "").split(',').filter { it.isNotEmpty() }.toSet()

    /** Call when typing starts in [pkg] and when the screen turns. */
    fun update(context: Context, pkg: String, orientation: Int) {
        val p = KeyboardPrefs.prefs(context)
        material = p.getBoolean(MATERIAL, false)
        set(context, p.getBoolean(ON, false) && orientation == Configuration.ORIENTATION_LANDSCAPE && pkg in apps(context))
    }

    /** The app's own screens are never in simple mode. */
    fun off(context: Context) = set(context, false)

    private fun set(context: Context, on: Boolean) {
        if (on == active) return
        active = on
        PluginRepository.syncScripts(context)
    }

    fun apply(s: KeyboardSettings): KeyboardSettings {
        if (!active) return s
        val plain = s.copy(
            skinPlugin = "", bgImageVersion = 0L, liveBgVersion = 0L, bgTransparency = 0f, keyBackground = true, keyOpacity = 1f,
            windowBlur = "OFF", liquidGlass = false, glassMerge = false, dynamicShadow = false, tiltParallax = false,
            pressAnimation = 0f, panelAnimations = false, animOpen = "NONE", animOpenCfg = "", animPanel = "NONE",
            animPanelCfg = "", animPopup = "NONE", pageSwitchAnim = 0f, buttonWash = false, glideTrail = false, topBarMode = "PLAIN",
            keyPushCfg = s.keyPushCfg.copy(on = false), shockwaveCfg = s.shockwaveCfg.copy(on = false),
            typingGlowCfg = s.typingGlowCfg.copy(on = false), keyGlowCfg = s.keyGlowCfg.copy(on = false)
        )
        return if (!material) plain else plain.copy(
            colorSource = "DYNAMIC", colorBackground = 0, colorKey = 0, colorKeyText = 0, colorFunc = 0, colorFuncText = 0,
            colorAccent = 0, colorAccentText = 0
        )
    }
}
