package com.expressive.keyboard

/** A tip to split long scripts into modules. It never blocks a save and never moves code. No Android classes. */
object ScriptSize {
    const val SOFT = 1500
    const val STRONG = 5000

    fun lines(text: String): Int = if (text.isEmpty()) 0 else text.count { it == '\n' } + if (text.endsWith("\n")) 0 else 1

    fun loader(lua: Boolean): String = if (lua) "require(\"name\")" else "kb.require(\"./name\")"

    /** The line an AI gets after it writes a long .lua or .js file, or null. */
    fun advice(path: String, text: String): String? {
        val lua = path.endsWith(".lua")
        if (!lua && !path.endsWith(".js")) return null
        val n = lines(text)
        if (n < SOFT) return null
        val head = if (n >= STRONG) "Warning: $path has $n lines. Split it before adding more" else "Tip: $path has $n lines. Think about splitting it"
        return "$head: move one system into its own file and load it with ${loader(lua)}."
    }
}
