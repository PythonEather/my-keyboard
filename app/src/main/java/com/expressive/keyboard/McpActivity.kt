package com.expressive.keyboard

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * 12.2.0 beta 84, PocketLight MCP: the live view of what an AI does.
 *
 * The console of the MCP page keeps every call with its raw input and output. This turns those lines into one short readable line each
 * (EDIT, READ or FAIL, the tool, the file or id it touched, the project, how long it took), so a person can watch an AI build instead of
 * reading JSON. The MCP page shows the newest calls in its Live card, and the Studio says in a message what the AI just changed in the open
 * project (the Studio already reads the project again by itself, StudioExternal).
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object McpActivity {
    private fun field(input: String, key: String): String? =
        Regex("\"" + key + "\":\"([^\"]*)\"").find(input)?.groupValues?.get(1)?.replace("\\/", "/")?.takeIf { it.isNotBlank() }

    /** The project id a call was for, or null. */
    fun projectOf(l: McpLine): String? = field(l.input, "project")

    /** What the call touched: a path, an id, a clip or the text it searched for. */
    fun targetOf(l: McpLine): String? = field(l.input, "path") ?: field(l.input, "id") ?: field(l.input, "clip") ?: field(l.input, "query")

    /** One short line: EDIT, READ or FAIL, the tool, its target, the project and the time it took. */
    fun describe(l: McpLine): String {
        val kind = if (!l.ok) "FAIL" else if (l.change) "EDIT" else "READ"
        val sb = StringBuilder(kind).append("  ").append(l.what)
        val target = targetOf(l)
        if (target != null) sb.append("  ").append(target.take(60))
        val project = projectOf(l)
        if (project != null) sb.append("  [").append(project).append("]")
        sb.append("  ").append(l.ms).append(" ms")
        if (!l.ok && l.code != null) sb.append("  ").append(l.code)
        return sb.toString()
    }

    /** The calls to show, newest first. [changesOnly] leaves out the reads. */
    fun feed(lines: List<McpLine>, max: Int, changesOnly: Boolean): List<McpLine> =
        lines.asReversed().filter { it.kind == "call" && (!changesOnly || it.change) }.take(max)

    /** The seconds since the last call of an AI, or null when there was none. */
    fun secondsSinceLastCall(lines: List<McpLine>, now: Long): Long? =
        lines.lastOrNull { it.kind == "call" }?.let { (now - it.at) / 1000 }

    /** For the Studio: what the AI changed last in [project], when that was in the last 30 seconds, or null. */
    fun latestChange(lines: List<McpLine>, project: String, now: Long): String? {
        val l = lines.lastOrNull { it.kind == "call" && it.change && it.ok && projectOf(it) == project && now - it.at < 30_000L } ?: return null
        val target = targetOf(l)
        return "AI: " + l.what + (if (target != null) " " + target.take(40) else "")
    }

    fun time(at: Long): String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(at))
}
