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

    /** "PHOTO" (solid keys whose light spills onto the keys around), "RING" (edge) or "BOTTOM". Default "PHOTO". */
    fun style(raw: String?): String = when (raw) { "RING", "BOTTOM" -> raw; else -> "PHOTO" }

    /**
     * Where the glow is drawn, as left, top, right, bottom in px. [body] is the key as the theme draws it. With [sync]
     * the glow is exactly the body; otherwise it is grown by [grow] on every side (negative = smaller) and moved.
     */
    fun box(body: FloatArray, sync: Boolean, grow: Float, dx: Float, dy: Float): FloatArray {
        if (sync) return body.copyOf()
        val cx = (body[0] + body[2]) / 2f
        val cy = (body[1] + body[3]) / 2f
        val hw = ((body[2] - body[0]) / 2f + grow).coerceAtLeast(1f)
        val hh = ((body[3] - body[1]) / 2f + grow).coerceAtLeast(1f)
        return floatArrayOf(cx - hw + dx, cy - hh + dy, cx + hw + dx, cy + hh + dy)
    }

    /** "ACTION" (Backspace, Enter, ?123), "EMOJI" (those and the emoji key), "ENTER" (Enter only) or "ALL" (every key). Anything else means "ACTION". */
    fun mode(raw: String?): String = when (raw) { "ENTER", "ALL", "EMOJI" -> raw; else -> "ACTION" }

    fun applies(mode: String, type: KeyType): Boolean = when (mode) {
        "ALL" -> type != KeyType.SPACER
        "ENTER" -> type == KeyType.ENTER
        "EMOJI" -> type == KeyType.STICKERS || applies("ACTION", type)
        else -> type == KeyType.ENTER || type == KeyType.BACKSPACE || type == KeyType.MODE_SYMBOLS
    }

    /** The opacity of ring [i] (0 = on the edge of the key): brightest on the edge, fading inward. */
    fun ringAlpha(i: Int, strength: Float): Float {
        if (i < 0 || i >= RINGS) return 0f
        val t = 1f - i.toFloat() / RINGS
        return (strength.coerceIn(0f, 1f) * t * t).coerceIn(0f, 1f)
    }
}
