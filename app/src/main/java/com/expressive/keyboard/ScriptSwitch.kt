package com.expressive.keyboard

/**
 * Auto layout switch (12.0.0 beta): finds the writing system of the text before the cursor, so the keyboard can open in the
 * layout that matches it (a Russian chat → the Russian layout). Pure logic, see ScriptSwitchTest.
 */
internal object ScriptSwitch {
    enum class Script { LATIN, CYRILLIC, GREEK, ARABIC, HEBREW, DEVANAGARI, THAI, HAN, KANA, HANGUL, OTHER }

    fun scriptOf(cp: Int): Script? {
        if (!Character.isLetter(cp)) return null
        return when (Character.UnicodeScript.of(cp)) {
            Character.UnicodeScript.LATIN -> Script.LATIN
            Character.UnicodeScript.CYRILLIC -> Script.CYRILLIC
            Character.UnicodeScript.GREEK -> Script.GREEK
            Character.UnicodeScript.ARABIC -> Script.ARABIC
            Character.UnicodeScript.HEBREW -> Script.HEBREW
            Character.UnicodeScript.DEVANAGARI -> Script.DEVANAGARI
            Character.UnicodeScript.THAI -> Script.THAI
            Character.UnicodeScript.HAN -> Script.HAN
            Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> Script.KANA
            Character.UnicodeScript.HANGUL -> Script.HANGUL
            else -> Script.OTHER
        }
    }

    /**
     * The script of the last [window] letters before the cursor, if they all agree; null for no letters or a mix (then nothing
     * is switched). Digits, spaces and punctuation are skipped.
     */
    fun dominant(before: CharSequence, window: Int = 6): Script? {
        var seen = 0
        var found: Script? = null
        var i = before.length
        while (i > 0 && seen < window) {
            val cp = Character.codePointBefore(before, i)
            i -= Character.charCount(cp)
            val s = scriptOf(cp) ?: continue
            if (found == null) found = s else if (found != s) return null
            seen++
        }
        return found
    }

    /** The script of a language, from the letters of its layout (the first letter found). */
    fun ofLetters(letters: Iterable<String>): Script? {
        for (l in letters) {
            var i = 0
            while (i < l.length) {
                val cp = l.codePointAt(i)
                scriptOf(cp)?.let { return it }
                i += Character.charCount(cp)
            }
        }
        return null
    }
}
