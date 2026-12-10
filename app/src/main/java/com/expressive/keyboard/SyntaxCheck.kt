package com.expressive.keyboard

/*
 * 12.1.0 beta 66: the syntax check of the Plugin Studio. The script is compiled (not run) by the same Lua or QuickJS that runs
 * plugins, in a state of its own, and the first mistake is reported with its line. Reading the compilers' messages is plain Kotlin,
 * so it is unit-tested on a plain JVM; the compiling itself is in syntax_lua.c and syntax_js.c (NativeSyntax).
 *
 * The compilers stop at the first mistake, so one problem is reported at a time.
 */
object SyntaxCheck {
    /**
     * [line] counts from 1 (0 when the compiler gave none), [column] from 1 (0 when none). [opened] is the line of the block that
     * was never closed ("'end' expected (to close 'function' at line 3)"), or 0.
     */
    class Problem(val line: Int, val column: Int, val message: String, val opened: Int = 0) {
        override fun toString(): String = (if (line > 0) "line $line: " else "") + message
    }

    const val CHUNK = "script"

    /** Scripts longer than this are not checked while typing (the Save & Run check still reads them). */
    const val LIVE_LIMIT = 400_000

    /** The first syntax mistake of [source], or null when it compiles (or the check cannot run on this phone). */
    fun check(source: String, lua: Boolean): Problem? {
        val bytes = source.toByteArray(Charsets.UTF_8)
        val raw = (if (lua) NativeSyntax.luaCheck(bytes, CHUNK) else NativeSyntax.jsCheck(bytes, CHUNK)) ?: return null
        return if (lua) parseLua(raw) else parseJs(raw)
    }

    /** `script:12: 'end' expected (to close 'function' at line 3) near <eof>`. */
    fun parseLua(raw: String): Problem {
        val text = raw.trim()
        val m = Regex("^[^:\\n]{1,200}:(\\d{1,7}):\\s*(.*)$", RegexOption.DOT_MATCHES_ALL).find(text)
            ?: return Problem(0, 0, text.lineSequence().firstOrNull().orEmpty().ifBlank { "syntax error" })
        val body = m.groupValues[2].trim()
        val opened = Regex("\\(to close '[^']+' at line (\\d{1,7})\\)").find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return Problem(m.groupValues[1].toIntOrNull() ?: 0, 0, plain(body), opened)
    }

    /** `SyntaxError: unexpected token in expression: ';'\n    at script:1:9`. */
    fun parseJs(raw: String): Problem {
        val text = raw.trim()
        val first = text.lineSequence().firstOrNull().orEmpty().removePrefix("SyntaxError:").trim().ifBlank { "syntax error" }
        val at = Regex("at [^\\s:]{1,200}:(\\d{1,7})(?::(\\d{1,7}))?").find(text)
        val line = at?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val col = at?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
        return Problem(line, col, plain(first))
    }

    /** The compilers' words, a little clearer: `near <eof>` is the end of the file. */
    fun plain(msg: String): String {
        var s = msg.replace("near <eof>", "near the end of the file").replace(Regex("\\s+"), " ").trim()
        if (s.length > 300) s = s.take(297) + "..."
        return s
    }

    /** The text of line [n] (1-based) of [source], trimmed and cut for a popup; empty when there is no such line. */
    fun lineText(source: String, n: Int, max: Int = 120): String {
        if (n < 1) return ""
        var start = 0
        var line = 1
        while (line < n) {
            val i = source.indexOf('\n', start)
            if (i < 0) return ""
            start = i + 1
            line++
        }
        val end = source.indexOf('\n', start).let { if (it < 0) source.length else it }
        return source.substring(start, end).trim().take(max)
    }

    /** The character offset where line [n] (1-based) starts; the end of the text when [n] is past the last line. */
    fun offsetOfLine(source: String, n: Int): Int {
        var start = 0
        var line = 1
        while (line < n) {
            val i = source.indexOf('\n', start)
            if (i < 0) return source.length
            start = i + 1
            line++
        }
        return start
    }
}
