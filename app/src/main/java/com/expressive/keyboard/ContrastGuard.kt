package com.expressive.keyboard

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Theme contrast guard: WCAG contrast of letters on keys, and a readable label colour for any background. Pure logic, see ContrastGuardTest. */
internal object ContrastGuard {
    /** WCAG 2.x relative luminance of an ARGB colour (alpha ignored). */
    fun luminance(argb: Int): Double {
        fun lin(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        val r = lin((argb shr 16) and 0xFF)
        val g = lin((argb shr 8) and 0xFF)
        val b = lin(argb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun ratio(fg: Int, bg: Int): Double {
        val a = luminance(fg)
        val b = luminance(bg)
        return (max(a, b) + 0.05) / (min(a, b) + 0.05)
    }

    /** [top] drawn over [bottom] with its own alpha (0..1 overrides the colour's alpha); the result is opaque. */
    fun over(top: Int, alpha: Float, bottom: Int): Int {
        val a = alpha.coerceIn(0f, 1f)
        fun mix(s: Int, d: Int) = (s * a + d * (1 - a)).toInt().coerceIn(0, 255)
        val r = mix((top shr 16) and 0xFF, (bottom shr 16) and 0xFF)
        val g = mix((top shr 8) and 0xFF, (bottom shr 8) and 0xFF)
        val b = mix(top and 0xFF, bottom and 0xFF)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    const val DARK_LABEL = 0xFF1B1B1F.toInt()
    const val LIGHT_LABEL = 0xFFF5F5F7.toInt()

    /** The label colour (near black or near white) with the better contrast on [bg]. */
    fun bestLabel(bg: Int): Int = if (ratio(DARK_LABEL, bg) >= ratio(LIGHT_LABEL, bg)) DARK_LABEL else LIGHT_LABEL

    enum class Grade { GOOD, OK, LOW }

    /** 4.5 and more is comfortable for small text, 3 to 4.5 is readable for big text only, below that letters get lost. */
    fun grade(ratio: Double): Grade = when {
        ratio >= 4.5 -> Grade.GOOD
        ratio >= 3.0 -> Grade.OK
        else -> Grade.LOW
    }

    /** Average colour of ARGB pixels sampled from a picture (alpha ignored); 0xFF808080 for no pixels. */
    fun average(pixels: IntArray): Int {
        if (pixels.isEmpty()) return 0xFF808080.toInt()
        var r = 0L; var g = 0L; var b = 0L
        for (p in pixels) { r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF }
        val n = pixels.size
        return (0xFF shl 24) or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
    }
}
