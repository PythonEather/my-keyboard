package com.expressive.keyboard

/**
 * Replacements for the end-anchored regexes that ran on the typing path (word delete, swipe-delete, the previous word for the
 * translator panel). A regex that ends in `$` tries every start position, so on a long text before the cursor it scans the whole
 * text on every call; these scan backwards from the end and stop at the first word boundary. They give exactly the same answers as
 * the regexes they replace (TypingScanTest compares them on thousands of random strings), including the rare last characters that
 * Java's `$` treats as a line end (U+0085, U+2028, U+2029): for those the old regex is used.
 * Plain Kotlin, no Android classes, so it runs in the computer-side unit tests.
 */
internal object TypingScan {
    /** `(\S+\s*|\s+)$`: the last word with the spaces after it, or only the spaces. */
    private val TAIL_TOKEN_RE = Regex("(\\S+\\s*|\\s+)$")

    /** `([\p{L}\p{M}'’-]+)\s+$`: a word followed only by spaces. */
    private val WORD_THEN_SPACES_RE = Regex("([\\p{L}\\p{M}'’-]+)\\s+$")

    /** Java's `\s` without the UNICODE_CHARACTER_CLASS flag: these six characters only. */
    private fun isSpace(c: Char): Boolean =
        c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\u000C' || c == '\r'

    /** The three characters (besides \n and \r) that `$` may match in front of. */
    private fun isOddLineEnd(c: Char): Boolean = c == '\u0085' || c == '\u2028' || c == '\u2029'

    /** `[\p{L}\p{M}'’-]` for one code point. */
    private fun isWordCodePoint(cp: Int): Boolean {
        if (cp == '\''.code || cp == 0x2019 || cp == '-'.code) return true
        return when (Character.getType(cp)) {
            Character.UPPERCASE_LETTER.toInt(), Character.LOWERCASE_LETTER.toInt(), Character.TITLECASE_LETTER.toInt(),
            Character.MODIFIER_LETTER.toInt(), Character.OTHER_LETTER.toInt(),
            Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
            else -> false
        }
    }

    /**
     * Length of what `(\S+\s*|\s+)$` finds in the first [end] characters of [s] (the last word with the spaces after it, or only
     * the spaces); 0 when it finds nothing, which only happens when [end] is 0. Callers that used `?: 1` use `.takeIf { it > 0 } ?: 1`.
     */
    fun tailTokenLength(s: CharSequence, end: Int = s.length): Int {
        if (end <= 0) return 0
        if (isOddLineEnd(s[end - 1])) return TAIL_TOKEN_RE.find(s.subSequence(0, end))?.value?.length ?: 0
        var i = end
        while (i > 0 && isSpace(s[i - 1])) i--
        while (i > 0 && !isSpace(s[i - 1])) i--
        return end - i
    }

    /**
     * The word that stands before the spaces at the end of the first [end] characters of [s], like group 1 of
     * `([\p{L}\p{M}'’-]+)\s+$`; "" when there is none (no spaces at the end, or no word in front of them).
     */
    fun wordBeforeSpaces(s: CharSequence, end: Int = s.length): String {
        if (end <= 0) return ""
        if (isOddLineEnd(s[end - 1])) {
            return WORD_THEN_SPACES_RE.find(s.subSequence(0, end))?.groupValues?.get(1).orEmpty()
        }
        var i = end
        while (i > 0 && isSpace(s[i - 1])) i--
        if (i == end) return ""
        val wordEnd = i
        while (i > 0) {
            val cp = Character.codePointBefore(s, i)
            if (!isWordCodePoint(cp)) break
            i -= Character.charCount(cp)
        }
        return if (i == wordEnd) "" else s.subSequence(i, wordEnd).toString()
    }
}
