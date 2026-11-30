package com.expressive.keyboard

/**
 * Locale typography (12.0.0 beta, opt-in): the straight double quote `"` becomes the quotation mark of the keyboard's language
 * (“ ” in English, « » in Russian, „ “ in German) and, in Russian, a hyphen between words becomes a dash. The apostrophe is
 * left alone on purpose: the word lists spell don't and it's with the straight one. Pure logic, see LocaleTypographyTest.
 */
internal object LocaleTypography {
    private val GUILLEMETS = "«" to "»"
    private val LOW_HIGH = "„" to "“"
    private val LOW_RIGHT = "„" to "”"
    private val CURLY = "“" to "”"
    private val SWEDISH = "”" to "”"

    private fun pairFor(lang: String): Pair<String, String>? = when (lang.substringBefore('-').substringBefore('_').lowercase()) {
        "en" -> CURLY
        "ru", "uk", "be", "es", "fr", "it", "pt", "tr", "el", "sr", "ky", "kk", "hy", "ca", "gl" -> GUILLEMETS
        "de", "cs", "sk", "sl", "bg", "is", "et", "lv", "lt", "hr" -> LOW_HIGH
        "pl", "ro", "hu", "nl", "af" -> LOW_RIGHT
        "sv", "fi" -> SWEDISH
        else -> null
    }

    private fun opensAfter(prev: Char?): Boolean = prev == null || prev.isWhitespace() || prev in "([{<—–-/\u00A0«„“‘"

    /** The character to type instead of `"`, or null to type it as it is. [prev] is the character before the cursor. */
    fun quote(lang: String, prev: Char?): String? {
        val pair = pairFor(lang) ?: return null
        return if (opensAfter(prev)) pair.first else pair.second
    }

    private fun usesRussianDash(lang: String) = lang.substringBefore('-').lowercase() in setOf("ru", "uk", "be")

    /**
     * Called when a space is typed. [before] is the text before the cursor (a few characters are enough). Returns how many
     * characters to delete and what to put there, for ` -` between two words → ` —`; null when nothing changes.
     */
    fun dashOnSpace(lang: String, before: CharSequence): Pair<Int, String>? {
        if (!usesRussianDash(lang) || before.length < 3) return null
        val n = before.length
        if (before[n - 1] != '-' || before[n - 2] != ' ') return null
        val word = before[n - 3]
        if (!(word.isLetterOrDigit() || word in ".,!?…»”)")) return null
        return 1 to "—"
    }
}
