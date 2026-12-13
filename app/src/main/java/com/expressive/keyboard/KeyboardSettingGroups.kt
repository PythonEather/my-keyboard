package com.expressive.keyboard

/*
 * Settings that belong to one feature, kept together in one small object.
 *
 * Why: KeyboardSettings is one data class with a constructor argument for every setting. In the compiled app a constructor call
 * can pass 255 words at most (a Long takes two), and the default-argument constructor of KeyboardSettings was already at 253 in
 * 11.2.45. 11.2.46 added nine more, the call no longer fitted, and the app crashed as soon as it started. A feature that has
 * many settings goes here instead: it costs KeyboardSettings one argument, and KeyboardSettings still reads them under the old
 * names (settings.keyGlowColor and so on), so nothing that reads a setting has to change.
 * KeyboardSettingsLimitTest fails the build long before the limit is reached again.
 */

/** Neighbour push: keys around a pressed key slide away and bounce back (visual only). [mode] is AWAY, TOWARD or SWIRL. */
data class KeyPushSettings(
    val on: Boolean = false,
    val strength: Float = 4f,
    val rings: Float = 1.5f,
    val bounce: Float = 0.35f,
    val speed: Float = 1f,
    val mode: String = "AWAY",
    /** How much the pushed keys get squeezed (0 = not at all). */
    val squash: Float = 0f
)

/** Typing glow: a neon strip along the keyboard that gets brighter and faster the quicker you type. */
data class TypingGlowSettings(
    val on: Boolean = false,
    val edge: String = "TOP",
    val color: String = "ACCENT",
    val max: Float = 0.8f,
    val fullCps: Float = 7f,
    val calm: Float = 2f,
    val thickness: Float = 4f
)

/** Ambient glow (12.2.0 beta 20): a soft light at the top of the keyboard, only in Dark and AMOLED looks and never over a wallpaper. */
data class AmbientGlowSettings(
    val on: Boolean = false,
    /** 0 = the accent colour; otherwise the colour the user picked (opaque ARGB). */
    val color: Int = 0,
    val strength: Float = 0.5f,
    /** How far down the light reaches, as a part of the keyboard height. */
    val reach: Float = 0.4f
)

/** Key glow: coloured special keys (or an edge ring, or a glow from the bottom) in a colour the user picks, and their light on the keys around. */
data class KeyGlowSettings(
    val on: Boolean = false,
    val keys: String = "ACTION",
    val color: Int = KeyGlow.DEFAULT_COLOR,
    val strength: Float = 0.7f,
    val style: String = "PHOTO",
    val sync: Boolean = true,
    val size: Float = 0f,
    val x: Float = 0f,
    val y: Float = 0f,
    val round: Float = 0.5f,
    val width: Float = 10f,
    val spill: Float = 0.6f,
    val spread: Float = 2.2f
)

/** Edge swipe: swipe in from the screen edge to shrink the keyboard to that side (one-hand mode). */
data class EdgeSwipeSettings(
    val on: Boolean = false,
    val zoneDp: Float = 18f,
    val distanceDp: Float = 64f,
    val opposite: String = "EXIT",
    val haptic: Boolean = true
)

/** Space bar: cursor and line speed, ticks, swipe and long-press actions, and the keys beside it. */
data class SpaceBarSettings(
    val cursorSpeed: Float = 1f,  // скорость курсора при свайпе по пробелу влево-вправо (1 = как раньше)
    val lineSpeed: Float = 1f,  // то же при свайпе вверх-вниз
    val ticks: Boolean = true,
    val tickStrength: String = "NORMAL",
    val tickLines: Boolean = true,
    val swipe: String = "CURSOR",  // CURSOR | LANGUAGE | OFF
    val swipeVertical: String = "OFF",  // свайп по пробелу вверх-вниз: OFF | CURSOR | LANGUAGE
    val longPress: Boolean = true,  // удержание пробела включено
    val longAction: String = "PICKER",
    val leftKey: String = "",  // своя клавиша слева от пробела на буквах: "" — нет
    val rightKey: String = ""  // …и справа
)

/** Energy saving: when it works ([mode]: SYSTEM with the system saver, ALWAYS, NEVER) and what it turns off. */
data class EcoSettings(
    val mode: String = "SYSTEM",
    val press: Boolean = true,
    val panels: Boolean = true,
    val blur: Boolean = true,
    val trail: Boolean = true,
    val preview: Boolean = false,
    val haptics: Boolean = false,
    val sound: Boolean = false,
    val suggestions: Boolean = false
)

/** Press shockwave: a soft ring spreads from the pressed key and nudges the keys it passes. */
data class ShockwaveSettings(
    val on: Boolean = false,
    val speed: Float = 1f,
    val strength: Float = 0.5f,
    val reach: Float = 3.5f,
    val ripple: Float = 3f,
    val ring: Boolean = true
)

/**
 * 12.1.0 alpha 12: how the top bar (TopBar.kt) is fitted. One class so KeyboardSettings pays one argument for all of it.
 * [picY] and [picX] move the picture inside the bar (-1 = to the top / left edge, 0 = centre, 1 = to the bottom / right edge);
 * [picZoom] enlarges it (1 = as the fit mode draws it).
 */
data class TopBarLook(
    val picX: Float = 0f,
    val picY: Float = 0f,
    val picZoom: Float = 1f
)

/**
 * Plugin security (12.1.0 beta 6): the small chip, the toolbar shield and the plugins the user trusts. Only reminders, nothing is blocked.
 * [trusted] holds plugin ids separated by commas; a trusted plugin never shows the chip (the shield still lights).
 */
data class SecuritySettings(
    val chip: Boolean = true,
    val shield: Boolean = true,
    val trusted: String = ""
) {
    val trustedSet: Set<String> get() = trusted.split(',').filter { it.isNotBlank() }.toSet()
}
