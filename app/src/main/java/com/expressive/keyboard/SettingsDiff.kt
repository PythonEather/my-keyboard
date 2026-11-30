package com.expressive.keyboard

/** "Changed settings" page: which saved settings differ from their defaults. Pure logic, see SettingsDiffTest. */
internal object SettingsDiff {
    data class Changed(val key: String, val label: String, val value: String, val default: String, val secret: Boolean)

    private val SECRET = Regex("api[_-]?key|apikey|token|secret|password|passphrase|(^|_)auth|_keys?$", RegexOption.IGNORE_CASE)

    /** Keys that hold secrets (API keys, tokens, passwords): never shown, never copied into a snapshot. */
    fun isSecret(key: String): Boolean = SECRET.containsMatchIn(key)

    fun humanize(key: String): String {
        val words = key.trim('_').replace(Regex("_+"), " ").trim()
        return if (words.isEmpty()) key else words.replaceFirstChar { it.uppercase() }
    }

    private fun text(v: Any?): String = when (v) {
        null -> "—"
        is Float -> if (v == Math.rint(v.toDouble()).toFloat() && Math.abs(v) < 1e7f) v.toLong().toString() else "%.3f".format(java.util.Locale.US, v).trimEnd('0').trimEnd('.')
        is Double -> text(v.toFloat())
        is Set<*> -> v.joinToString(", ")
        else -> v.toString()
    }

    private fun same(a: Any?, b: Any?): Boolean {
        if (a is Number && b is Number) {
            if (a is Float || a is Double || b is Float || b is Double) return Math.abs(a.toDouble() - b.toDouble()) < 1e-4
            return a.toLong() == b.toLong()
        }
        return a == b
    }

    /** Saved values that differ from the default; keys with no known default are skipped. Sorted by key. */
    fun changed(stored: Map<String, Any?>, defaults: Map<String, Any>, ignore: Set<String> = emptySet()): List<Changed> {
        val out = ArrayList<Changed>()
        for ((k, v) in stored) {
            if (k in ignore) continue
            val d = defaults[k] ?: continue
            if (same(v, d)) continue
            val secret = SECRET.containsMatchIn(k)
            out += Changed(k, humanize(k), if (secret) "set" else text(v), if (secret) "—" else text(d), secret)
        }
        return out.sortedBy { it.key }
    }
}
