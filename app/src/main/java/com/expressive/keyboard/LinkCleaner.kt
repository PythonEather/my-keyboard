package com.expressive.keyboard

/**
 * Link cleaner (12.0.0 beta): removes tracking parameters from the links in a text that is pasted from the keyboard's clipboard.
 * Pure logic, no Android: the rules are covered by LinkCleanerTest.
 *
 * Only parameters that exist to follow a person around are removed (utm_*, fbclid, gclid and so on). Parameters that choose
 * what a page shows (a video id, a search query, a page number) are never touched.
 */
internal object LinkCleaner {
    data class Result(val text: String, val removed: Int)

    private val URL = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** Characters that end a sentence or close a bracket and are not part of the link. */
    private const val TAIL = ".,;:!?)]}»”’"

    private val GLOBAL = setOf(
        "fbclid", "gclid", "gbraid", "wbraid", "dclid", "msclkid", "mc_cid", "mc_eid", "igshid", "igsh", "yclid", "twclid", "ttclid",
        "li_fat_id", "_hsenc", "_hsmi", "mkt_tok", "vero_id", "oly_enc_id", "oly_anon_id", "rb_clickid", "ref_src", "ref_url",
        "spm", "trk", "trkinfo", "s_cid", "_ga", "_gl", "yclid", "ysclid", "pk_campaign", "pk_kwd", "pk_source", "pk_medium"
    )

    private val YOUTUBE = setOf("si", "feature", "pp")
    private val SPOTIFY = setOf("si", "nd")
    private val TWITTER = setOf("s", "t")
    private val AMAZON = setOf("tag", "ref", "ref_", "psc", "smid", "linkcode", "linkid", "camp", "creative", "creativeasin", "ascsubtag")

    private fun hostOf(url: String): String {
        val start = url.indexOf("://") + 3
        var end = url.length
        for (c in "/?#") { val i = url.indexOf(c, start); if (i in start until end) end = i }
        return url.substring(start, end).substringAfter('@').substringBefore(':').lowercase()
    }

    private fun hostIs(host: String, vararg names: String) = names.any { host == it || host.endsWith(".$it") }

    private fun isTracking(name: String, host: String): Boolean {
        val n = name.lowercase()
        if (n.startsWith("utm_") || n in GLOBAL) return true
        if (hostIs(host, "youtube.com", "youtu.be", "music.youtube.com") && n in YOUTUBE) return true
        if (hostIs(host, "spotify.com") && n in SPOTIFY) return true
        if (hostIs(host, "twitter.com", "x.com", "mobile.twitter.com") && n in TWITTER) return true
        if (host.contains("amazon.") && (n in AMAZON || n.startsWith("pf_rd_") || n.startsWith("pd_rd_"))) return true
        return false
    }

    /** Cleans one link (no trailing punctuation). */
    fun cleanUrl(url: String): Pair<String, Int> {
        val hashAt = url.indexOf('#')
        val beforeHash = if (hashAt >= 0) url.substring(0, hashAt) else url
        val fragment = if (hashAt >= 0) url.substring(hashAt) else ""
        val q = beforeHash.indexOf('?')
        var base = if (q >= 0) beforeHash.substring(0, q) else beforeHash
        val query = if (q >= 0) beforeHash.substring(q + 1) else ""
        val host = hostOf(url)
        var removed = 0
        // Amazon puts its tracking in the path: /dp/B0123/ref=sr_1_3
        if (host.contains("amazon.")) {
            val m = Regex("""/ref=[^/?#]*""").find(base)
            if (m != null) { base = base.removeRange(m.range); removed++ }
        }
        if (query.isEmpty()) return (base + fragment) to removed
        val kept = ArrayList<String>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val name = part.substringBefore('=')
            if (isTracking(name, host)) removed++ else kept += part
        }
        val out = if (kept.isEmpty()) base else base + "?" + kept.joinToString("&")
        return (out + fragment) to removed
    }

    /** Cleans every link in [text]; the rest of the text is returned as it was. */
    fun clean(text: String): Result {
        if (!text.contains("http", ignoreCase = true)) return Result(text, 0)
        var total = 0
        val out = URL.replace(text) { m ->
            var url = m.value
            var tail = ""
            while (url.isNotEmpty() && url.last() in TAIL) { tail = url.last() + tail; url = url.dropLast(1) }
            val (cleaned, n) = cleanUrl(url)
            total += n
            cleaned + tail
        }
        return Result(out, total)
    }

    /**
     * "Paste as plain text": the invisible characters that sneak in with copied text (zero-width spaces, soft hyphens, byte order
     * marks, directional marks) go away, a no-break space becomes a space, and Windows line ends become plain ones.
     */
    fun plain(text: String): String {
        if (text.isEmpty()) return text
        val sb = StringBuilder(text.length)
        for (c in text) {
            when (c) {
                '\u200B', '\u200C', '\u200D', '\u2060', '\uFEFF', '\u00AD', '\u200E', '\u200F', '\u202A', '\u202B', '\u202C', '\u202D', '\u202E' -> Unit
                '\u00A0', '\u202F', '\u2007' -> sb.append(' ')
                else -> sb.append(c)
            }
        }
        return sb.toString().replace("\r\n", "\n").replace('\r', '\n')
    }
}
