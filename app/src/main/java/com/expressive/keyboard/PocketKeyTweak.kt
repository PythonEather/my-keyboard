package com.expressive.keyboard

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

// ============================================================================
// 12.2.0 beta 17: the plain logic behind two PocketKey features, kept free of Android and Compose so it can be tested on its own.
//   Tweak      finds the numbers and colours written in a mod's code, and changes one of them by a step or to a new colour
//   Preview    a text field with a real cursor, a selection and composing text, so the preview answers kb.textAfter(),
//              kb.selected(), kb.cursor() and the rest like the real keyboard does
// ============================================================================

/** A number (`24`, `-0.5`) or a colour (`"#FF8800"`) written in a mod's code. [start] and [end] are offsets in the source, [line] counts from 1. */
internal data class PkLiteral(val start: Int, val end: Int, val text: String, val line: Int, val isColor: Boolean) {
    /** Digits after the decimal point as written (0 for a whole number). */
    val decimals: Int get() = if (isColor) 0 else text.substringAfter('.', "").takeWhile { it.isDigit() }.length
}

internal object PkLiterals {
    /** Bigger scripts are not scanned: the Tweak tab is for small mods. */
    const val MAX_SOURCE = 200_000

    private fun isHex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
    private fun isIdent(c: Char) = c.isLetterOrDigit() || c == '_' || c == '$'

    /**
     * Every number and every `#RRGGBB` / `#AARRGGBB` colour string in [src], in order. Numbers inside comments and strings are left out,
     * and so are hex numbers (`0xFF`), exponents (`1e3`), big ints (`10n`) and numbers that belong to a name (`a2`, `x.5`).
     * A minus sign is part of the number when it is a sign and not a subtraction (`f(-3)` yes, `a - 3` no).
     */
    fun scan(src: String): List<PkLiteral> {
        if (src.length > MAX_SOURCE) return emptyList()
        val out = ArrayList<PkLiteral>()
        val n = src.length
        var i = 0
        var line = 1
        while (i < n) {
            val c = src[i]
            if (c == '\n') { line++; i++; continue }
            if (c == '/' && i + 1 < n && src[i + 1] == '/') {
                while (i < n && src[i] != '\n') i++
                continue
            }
            if (c == '/' && i + 1 < n && src[i + 1] == '*') {
                i += 2
                while (i < n && !(src[i] == '*' && i + 1 < n && src[i + 1] == '/')) {
                    if (src[i] == '\n') line++
                    i++
                }
                i = min(n, i + 2)
                continue
            }
            if (c == '"' || c == '\'' || c == '`') {
                i++
                while (i < n && src[i] != c) {
                    val d = src[i]
                    if (d == '\\') { i += 2; continue }
                    if (d == '\n') {
                        if (c != '`') break
                        line++
                    }
                    if (d == '#') {
                        var j = i + 1
                        while (j < n && j - i <= 9 && isHex(src[j])) j++
                        val len = j - i - 1
                        if ((len == 6 || len == 8) && (j >= n || !isIdent(src[j]))) {
                            out.add(PkLiteral(i, j, src.substring(i, j), line, true))
                            i = j
                            continue
                        }
                    }
                    i++
                }
                if (i < n && src[i] == c) i++
                continue
            }
            if (c.isDigit() || (c == '.' && i + 1 < n && src[i + 1].isDigit())) {
                val prev = if (i > 0) src[i - 1] else ' '
                var j = i
                if (isIdent(prev) || prev == '.') {
                    // the tail of a name or of "a.5": not a number of its own
                    while (j < n && (isIdent(src[j]) || src[j] == '.')) j++
                    i = max(j, i + 1)
                    continue
                }
                if (c == '0' && j + 1 < n && src[j + 1] in "xXbBoO") {
                    j += 2
                    while (j < n && isIdent(src[j])) j++
                    i = j
                    continue
                }
                while (j < n && src[j].isDigit()) j++
                if (j < n && src[j] == '.' && j + 1 < n && src[j + 1].isDigit()) {
                    j++
                    while (j < n && src[j].isDigit()) j++
                }
                if (j < n && isIdent(src[j])) {
                    // 1e3, 10n, 5px: not something to scrub
                    while (j < n && isIdent(src[j])) j++
                    if ((src[j - 1] == 'e' || src[j - 1] == 'E') && j < n && (src[j] == '+' || src[j] == '-')) {
                        j++
                        while (j < n && src[j].isDigit()) j++
                    }
                    i = j
                    continue
                }
                var s = i
                if (i > 0 && src[i - 1] == '-') {
                    var k = i - 2
                    while (k >= 0 && (src[k] == ' ' || src[k] == '\t')) k--
                    val bc = if (k >= 0) src[k] else '\n'
                    val unary = bc in "(,=:[{?;+-*/%<>!&|^~\n" || (k >= 5 && src.substring(k - 5, k + 1) == "return")
                    if (unary) s = i - 1
                }
                out.add(PkLiteral(s, j, src.substring(s, j), line, false))
                i = j
                continue
            }
            i++
        }
        return out
    }

    /** The literal the caret is on or touches, if any. */
    fun atCaret(literals: List<PkLiteral>, caret: Int): PkLiteral? = literals.firstOrNull { caret >= it.start && caret <= it.end }

    /** How much one step changes [v] written with [decimals] decimals: one digit below the leading one, never finer than the way it is written. */
    fun stepOf(v: Double, decimals: Int): Double {
        val unit = 10.0.pow(-decimals)
        if (v == 0.0) return unit
        val mag = floor(log10(abs(v))).toInt()
        return 10.0.pow(max(mag - 1, -decimals))
    }

    /** [v] with exactly [decimals] decimals, and never "-0". */
    fun format(v: Double, decimals: Int): String {
        val s = String.format(Locale.US, "%.${decimals}f", v)
        val digits = s.trimStart('-')
        return if (digits.all { it == '0' || it == '.' }) digits else s
    }

    /**
     * The text of [lit] after [steps] steps of size `stepOf(...) * mult`, or null for a colour or something that is not a number.
     * A multiplier under 1 adds decimals when it needs them. A value directly after a minus or plus sign never goes below 0
     * (that would write `--1`).
     */
    fun bump(src: String, lit: PkLiteral, steps: Int, mult: Double = 1.0): String? {
        if (lit.isColor) return null
        val v = lit.text.toDoubleOrNull() ?: return null
        val d = lit.decimals
        val step = stepOf(v, d) * mult
        if (step <= 0.0) return null
        var nv = v + steps * step
        val need = if (step >= 1.0) 0 else ceil(-log10(step) - 1e-9).toInt()
        val outD = min(6, max(d, need))
        val glued = lit.start > 0 && (src[lit.start - 1] == '-' || src[lit.start - 1] == '+')
        if (glued && nv < 0.0) nv = 0.0
        return format(nv, outD)
    }

    /** [src] with [lit] replaced by [newText]. */
    fun replace(src: String, lit: PkLiteral, newText: String): String = src.replaceRange(lit.start, lit.end, newText)

    /** The line of [lit] cut to about [width] characters around it, with the literal's place in that text: (text, from, to). */
    fun snippet(src: String, lit: PkLiteral, width: Int = 44): Triple<String, Int, Int> {
        val ls = src.lastIndexOf('\n', lit.start - 1) + 1
        val le = src.indexOf('\n', lit.end).let { if (it < 0) src.length else it }
        var a = ls
        while (a < lit.start && (src[a] == ' ' || src[a] == '\t')) a++
        var b = le
        var pre = ""
        var post = ""
        if (b - a > width) {
            val from = max(a, min(lit.start - width / 3, b - width))
            val to = min(b, from + width)
            if (from > a) pre = "…"
            if (to < b) post = "…"
            a = from
            b = to
        }
        val text = pre + src.substring(a, b) + post
        return Triple(text, pre.length + lit.start - a, pre.length + lit.end - a)
    }
}

/** A colour from the code: alpha, red, green, blue as 0..255, and how it was written. */
internal data class PkColor(val a: Int, val r: Int, val g: Int, val b: Int, val hasAlpha: Boolean, val upper: Boolean)

internal object PkColors {
    /** `#RRGGBB` or `#AARRGGBB` (what Android's colour parser takes). */
    fun parse(text: String): PkColor? {
        val t = text.removePrefix("#")
        if (t.length != 6 && t.length != 8) return null
        val n = t.toLongOrNull(16) ?: return null
        val hasAlpha = t.length == 8
        return PkColor(
            a = if (hasAlpha) ((n shr 24) and 0xFF).toInt() else 255,
            r = ((n shr 16) and 0xFF).toInt(), g = ((n shr 8) and 0xFF).toInt(), b = (n and 0xFF).toInt(),
            hasAlpha = hasAlpha, upper = t.none { it in 'a'..'f' }
        )
    }

    fun format(c: PkColor): String {
        val f = if (c.upper) "%02X" else "%02x"
        val rgb = String.format(Locale.US, f + f + f, c.r, c.g, c.b)
        return "#" + (if (c.hasAlpha) String.format(Locale.US, f, c.a) else "") + rgb
    }

    /** Hue 0..360, saturation 0..1, value 0..1. */
    fun toHsv(c: PkColor): FloatArray {
        val r = c.r / 255f
        val g = c.g / 255f
        val b = c.b / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val d = mx - mn
        val h = when {
            d == 0f -> 0f
            mx == r -> 60f * (((g - b) / d) % 6f)
            mx == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return floatArrayOf(if (h < 0f) h + 360f else h, if (mx == 0f) 0f else d / mx, mx)
    }

    /** The colour for the given hue, saturation and value, keeping the alpha and the writing style of [base]. */
    fun fromHsv(h: Float, s: Float, v: Float, base: PkColor): PkColor {
        val hh = (((h % 360f) + 360f) % 360f) / 60f
        val c = v * s
        val x = c * (1f - abs(hh % 2f - 1f))
        val m = v - c
        val rgb = when (hh.toInt()) {
            0 -> floatArrayOf(c, x, 0f)
            1 -> floatArrayOf(x, c, 0f)
            2 -> floatArrayOf(0f, c, x)
            3 -> floatArrayOf(0f, x, c)
            4 -> floatArrayOf(x, 0f, c)
            else -> floatArrayOf(c, 0f, x)
        }
        return base.copy(
            r = ((rgb[0] + m) * 255f).roundToInt().coerceIn(0, 255),
            g = ((rgb[1] + m) * 255f).roundToInt().coerceIn(0, 255),
            b = ((rgb[2] + m) * 255f).roundToInt().coerceIn(0, 255)
        )
    }
}

/** Words around the cursor, for the preview's `word` event and for picking a suggestion. */
internal object PkWords {
    fun trailing(s: String): String = s.takeLastWhile { it.isLetterOrDigit() || it == '\'' }
}

/**
 * The text of the preview: what is before the cursor, what is selected, what is after. [composingLen] is how many characters at the end
 * of [before] are composing text (what `kb.setComposing()` wrote). Every change returns a new value.
 */
internal data class PkText(
    val before: String = "",
    val selected: String = "",
    val after: String = "",
    val composingLen: Int = 0
) {
    val all: String get() = before + selected + after
    val start: Int get() = before.length
    val end: Int get() = before.length + selected.length
    val isEmpty: Boolean get() = before.isEmpty() && selected.isEmpty() && after.isEmpty()

    private fun base(): String = before.dropLast(composingLen.coerceIn(0, before.length))

    /** Types [text] over the composing text or the selection. */
    fun commit(text: String): PkText = PkText(base() + text, "", after, 0)

    /**
     * Applies what the keyboard's actions do to the text before the cursor (`it + "a"`, `it.dropLast(1)`). A change that makes it
     * shorter while something is selected or composing removes only that.
     */
    fun edit(change: (String) -> String): PkText {
        val b = base()
        val out = change(b)
        return if ((selected.isNotEmpty() || composingLen > 0) && out.length < b.length) PkText(b, "", after, 0) else PkText(out, "", after, 0)
    }

    fun backspace(): PkText {
        if (selected.isNotEmpty()) return PkText(before, "", after, 0)
        if (before.isEmpty()) return this
        val n = if (before.length >= 2 && Character.isLowSurrogate(before.last())) 2 else 1
        return PkText(before.dropLast(n), "", after, (composingLen - n).coerceAtLeast(0))
    }

    fun deleteForward(): PkText {
        if (selected.isNotEmpty()) return PkText(before, "", after, 0)
        if (after.isEmpty()) return this
        val n = if (after.length >= 2 && Character.isHighSurrogate(after.first())) 2 else 1
        return copy(after = after.drop(n))
    }

    fun deleteWord(): PkText {
        if (selected.isNotEmpty()) return backspace()
        val trimmed = before.trimEnd()
        val cut = trimmed.lastIndexOf(' ')
        return PkText(if (cut < 0) "" else trimmed.substring(0, cut + 1), "", after, 0)
    }

    /** Like `deleteSurroundingText`: characters around the selection go, the selection stays. */
    fun deleteSurrounding(b: Int, a: Int): PkText {
        val nb = b.coerceAtLeast(0)
        return PkText(before.dropLast(nb), selected, after.drop(a.coerceAtLeast(0)), (composingLen - nb).coerceAtLeast(0))
    }

    /** Selects from [s] to [e] (either order); the same number twice puts the cursor there. Offsets are cut to the text. */
    fun select(s: Int, e: Int): PkText {
        val t = all
        val a = s.coerceIn(0, t.length)
        val b = e.coerceIn(0, t.length)
        val lo = min(a, b)
        val hi = max(a, b)
        return PkText(t.substring(0, lo), t.substring(lo, hi), t.substring(hi), 0)
    }

    /** Writes [text] as composing text at the cursor, replacing the earlier composing text or the selection. */
    fun compose(text: String): PkText = PkText(base() + text, "", after, text.length)

    fun finishComposing(): PkText = if (composingLen == 0) this else copy(composingLen = 0)

    fun replaceAll(text: String): PkText = PkText(text, "", "", 0)

    /** The text before the cursor is cut to its last [maxChars] characters. */
    fun limit(maxChars: Int): PkText = if (before.length > maxChars) copy(before = before.takeLast(maxChars)) else this

    /** One character left or right; a selection collapses to its edge. */
    fun moveBy(delta: Int): PkText {
        if (selected.isNotEmpty()) return if (delta < 0) select(start, start) else select(end, end)
        return select(start + delta, start + delta)
    }

    private fun lineStart(t: String, offset: Int): Int = t.lastIndexOf('\n', offset - 1) + 1

    private fun lineEnd(t: String, offset: Int): Int = t.indexOf('\n', offset).let { if (it < 0) t.length else it }

    fun home(): PkText = lineStart(all, start).let { select(it, it) }

    fun end(): PkText = lineEnd(all, end).let { select(it, it) }

    /** One line up ([dir] below 0) or down, keeping the column where the line is long enough. */
    fun moveLine(dir: Int): PkText {
        val t = all
        val pos = start
        val ls = lineStart(t, pos)
        val col = pos - ls
        if (dir < 0) {
            if (ls == 0) return select(0, 0)
            val prevEnd = ls - 1
            val prevStart = lineStart(t, prevEnd)
            val at = prevStart + min(col, prevEnd - prevStart)
            return select(at, at)
        }
        val le = lineEnd(t, pos)
        if (le >= t.length) return select(t.length, t.length)
        val nextStart = le + 1
        val nextEnd = lineEnd(t, nextStart)
        val at = nextStart + min(col, nextEnd - nextStart)
        return select(at, at)
    }

    /** The word under [offset] as a range of offsets (end exclusive), or null. */
    fun wordRange(offset: Int): Pair<Int, Int>? {
        val t = all
        if (t.isEmpty()) return null
        var a = offset.coerceIn(0, t.length)
        var b = a
        fun w(c: Char) = c.isLetterOrDigit() || c == '_' || c == '\''
        while (a > 0 && w(t[a - 1])) a--
        while (b < t.length && w(t[b])) b++
        return if (b > a) Pair(a, b) else null
    }

    companion object {
        /** Something to try cursor and selection calls on, with the cursor after "The quick ". */
        const val SAMPLE = "The quick brown fox jumps over the lazy dog.\nSecond line: edit me."
        fun sample(): PkText = PkText().replaceAll(SAMPLE).select(10, 10)
    }
}
