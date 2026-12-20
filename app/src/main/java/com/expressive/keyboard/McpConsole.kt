package com.expressive.keyboard

import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/*
 * 12.1.0 beta 70, PocketLight MCP: the error console.
 *
 * Every request the MCP server answers, and everything odd around it (a wrong token, a bad request, the server starting and stopping), is one
 * line here: time, what it was, how long it took, and for a failure an error code and a short hint. The newest [MAX] lines are kept in memory
 * (nothing is written to disk). The token is never written: callers pass only what they want shown, and [clip] cuts every field.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
class McpLine(
    val at: Long,
    /** "call" (tools/call), "rpc" (any other JSON-RPC method), "auth" (a wrong token), "http" (a bad request), "server" (start, stop, new token). */
    val kind: String,
    /** The tool name or the JSON-RPC method, or a short word for the other kinds. */
    val what: String,
    val ok: Boolean,
    val ms: Long = 0,
    /** What was asked, cut short. */
    val input: String = "",
    /** What came back (or the error message), cut short. */
    val output: String = "",
    /** Set on a failure: one of [McpError] codes. */
    val code: String? = null,
    /** Set on a failure: what to try next. */
    val hint: String? = null,
    /** 12.2.0 beta 84: true when the tool changes a project (it is not read-only), for the live view on the MCP page. */
    val change: Boolean = false
)

class McpConsole(private val max: Int = MAX) {
    private val lines = ArrayDeque<McpLine>()
    private val lock = Any()

    /** Bumped on every change, so a screen can tell that it must redraw. */
    @Volatile var revision: Int = 0
        private set

    fun add(line: McpLine) {
        synchronized(lock) {
            while (lines.size >= max) lines.removeFirst()
            lines.addLast(line)
            revision++
        }
    }

    fun info(kind: String, what: String, output: String = "") =
        add(McpLine(System.currentTimeMillis(), kind, what, true, output = clip(output)))

    fun problem(kind: String, what: String, code: String, message: String, hint: String) =
        add(McpLine(System.currentTimeMillis(), kind, what, false, output = clip(message), code = code, hint = clip(hint)))

    /** Newest last. */
    fun snapshot(): List<McpLine> = synchronized(lock) { lines.toList() }

    fun errors(): List<McpLine> = snapshot().filter { !it.ok }

    fun clear() = synchronized(lock) { lines.clear(); revision++ }

    /** The whole console as plain text for "Copy console", newest last. */
    fun text(): String = snapshot().joinToString("\n") { format(it) }

    companion object {
        const val MAX = 300
        const val FIELD = 240

        fun clip(s: String, n: Int = FIELD): String {
            val one = s.replace(Regex("\\s+"), " ").trim()
            return if (one.length <= n) one else one.take(n - 1) + "…"
        }

        private fun time(at: Long): String = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(at))

        fun format(l: McpLine): String {
            val sb = StringBuilder()
            sb.append(time(l.at)).append(if (l.ok) "  ok  " else "  ERR ").append(l.kind).append(' ').append(l.what)
            if (l.ms > 0 || l.kind == "call") sb.append("  ").append(l.ms).append(" ms")
            if (l.input.isNotEmpty()) sb.append("\n    in:  ").append(l.input)
            if (l.output.isNotEmpty()) sb.append("\n    ").append(if (l.ok) "out: " else "msg: ").append(l.output)
            if (l.code != null) sb.append("\n    code: ").append(l.code)
            if (l.hint != null) sb.append("\n    hint: ").append(l.hint)
            return sb.toString()
        }
    }
}
