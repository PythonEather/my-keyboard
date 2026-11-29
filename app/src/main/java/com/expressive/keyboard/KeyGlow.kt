package com.expressive.keyboard

/*
 * Key glow: a soft coloured glow along the edge of the special keys (Backspace, Enter, ?123), in a colour the user picks.
 * This file has the rules (which keys, how bright each ring is); KeyGlowDraw.kt draws it. No Android classes here, so it is
 * unit-tested on a plain JVM.
 */
object KeyGlow {
    /** Red, the colour of the glow when the user has not picked one. */
    const val DEFAULT_COLOR: Int = 0xFFFF2D4A.toInt()

    const val RINGS = 7

    /** "ACTION" (Backspace, Enter, ?123), "ENTER" (Enter only) or "ALL" (every key). Anything else means "ACTION". */
    fun mode(raw: String?): String = when (raw) { "ENTER", "ALL" -> raw; else -> "ACTION" }

    fun applies(mode: String, type: KeyType): Boolean = when (mode) {
        "ALL" -> type != KeyType.SPACER
        "ENTER" -> type == KeyType.ENTER
        else -> type == KeyType.ENTER || type == KeyType.BACKSPACE || type == KeyType.MODE_SYMBOLS
    }

    /** The opacity of ring [i] (0 = on the edge of the key): brightest on the edge, fading inward. */
    fun ringAlpha(i: Int, strength: Float): Float {
        if (i < 0 || i >= RINGS) return 0f
        val t = 1f - i.toFloat() / RINGS
        return (strength.coerceIn(0f, 1f) * t * t).coerceIn(0f, 1f)
    }
}
