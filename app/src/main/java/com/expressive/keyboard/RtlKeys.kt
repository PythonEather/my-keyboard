package com.expressive.keyboard

/**
 * 12.2.0 beta: native digits, Arabic punctuation and a ZWNJ key for Arabic, Persian and Sorani Kurdish.
 * The Latin digit or mark stays on long-press. Number and phone fields use their own pad and are not changed.
 */
internal object RtlKeys {
    private const val ZWNJ = "\u200C"

    private fun zeroFor(langId: String): Char? = when (langId) {
        "fa" -> '\u06F0'
        "ar", "ar-eg", "ckb" -> '\u0660'
        else -> null
    }

    fun apply(langId: String, rows: List<KeyRow>, letters: Boolean): List<KeyRow> {
        val zero = zeroFor(langId) ?: return rows

        fun native(s: String): String = when {
            s.length == 1 && s[0] in '0'..'9' -> (zero + (s[0] - '0')).toString()
            s == "?" -> "\u061F"
            s == "," -> "\u060C"
            s == ";" -> "\u061B"
            else -> s
        }

        fun key(k: KeyModel): KeyModel {
            val custom = k.customVariants?.map { native(it) }
            if (k.type != KeyType.CHARACTER || k.output != null || k.action != null) return k.copy(customVariants = custom)
            val label = native(k.label)
            return when {
                label != k.label -> k.copy(label = label, customVariants = listOf(k.label))
                k.label == "." -> k.copy(customVariants = listOf("\u061F", "!", "\u2026", ".", "\u060C", ":"))
                else -> k.copy(customVariants = custom, langVariants = k.langVariants?.map { native(it) })
            }
        }

        return rows.map { row ->
            val keys = row.keys.map { key(it) }.toMutableList()
            val space = keys.indexOfFirst { it.type == KeyType.SPACE }
            if (letters && space >= 0) {
                // the width comes from the space bar, so the letters keep their size
                keys[space] = keys[space].copy(weight = maxOf(3f, keys[space].weight - 1f))
                keys.add(space, KeyModel("\u00A6", output = ZWNJ, customVariants = emptyList()))
            }
            KeyRow(keys, row.heightWeight)
        }
    }
}
