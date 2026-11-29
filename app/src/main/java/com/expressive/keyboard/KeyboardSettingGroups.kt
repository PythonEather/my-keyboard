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
