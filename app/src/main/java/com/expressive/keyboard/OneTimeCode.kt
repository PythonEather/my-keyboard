package com.expressive.keyboard

/**
 * One-time codes (SMS and e-mail verification codes) are copied for a few seconds and then only sit in the clipboard history.
 * This decides whether a clip looks like one, so the history can drop it after a short time. Pure logic, see OneTimeCodeTest.
 */
internal object OneTimeCode {
    private val BARE = Regex("""^(?:[A-Za-z]{1,3}[- ])?(?:\d{4,8}|\d{3}[- ]\d{3,4})$""")
    private val DIGITS = Regex("""(?<![\d.,-])\d{4,8}(?!\d)(?![.,]\d)""")
    private val WORDS = Regex(
        "code|otp|pin\\b|passcode|verification|verify|one[- ]time|security|2fa|authenticat|login|sign[- ]in|confirm|" +
            "код|пароль|подтвержд|одноразов|верификац|смс|sms",
        RegexOption.IGNORE_CASE
    )

    fun looksLikeCode(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.length > 160 || '\n' in t && t.length > 120) return false
        if (t.length <= 12 && BARE.matches(t)) return true
        if (t.contains("http", ignoreCase = true)) return false
        return DIGITS.containsMatchIn(t) && WORDS.containsMatchIn(t)
    }

    /** true when [entry] (copied at [at]) is a code that has outlived [seconds]. */
    fun expired(entry: String, at: Long, now: Long, seconds: Int): Boolean =
        seconds > 0 && now - at > seconds * 1000L && looksLikeCode(entry)
}
