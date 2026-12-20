package com.expressive.keyboard

import java.util.Locale

/** 12.2.0 beta 81: one row of the Lua profiler with the functions that called it. */
internal class LuaProfRow(
    val plugin: String, val ns: Long, val pctOfTotal: Double, val name: String, val where: String,
    /** The callers that spent the most of this function's time: a label ("name file:line") and the share of the function's own time in percent. */
    val callers: List<Pair<String, Double>>
)

/** Reads the callers field of a profiler row. Pure text work, tested on a plain JVM. */
internal object LuaProfRows {
    /** Parses "name@src:line=ns;name@src:line=ns" (the fifth field of a profiler row) into labels with their share of [selfNs], biggest first. */
    fun parseCallers(raw: String, selfNs: Long): List<Pair<String, Double>> {
        if (raw.isBlank() || selfNs <= 0L) return emptyList()
        val out = ArrayList<Pair<String, Double>>()
        for (part in raw.split(';')) {
            val eq = part.lastIndexOf('=')
            if (eq <= 0) continue
            val ns = part.substring(eq + 1).toLongOrNull() ?: continue
            val head = part.substring(0, eq)
            val at = head.indexOf('@')
            val name = if (at > 0) head.substring(0, at) else ""
            val where = if (at >= 0) head.substring(at + 1) else head
            val label = (if (name.isEmpty()) "(no name)" else name) + " " + where
            out.add(Pair(label, minOf(100.0, 100.0 * ns / selfNs)))
        }
        out.sortByDescending { it.second }
        return out
    }

    /** "blocked file.lua:877 (62%), separated file.lua:2701 (20%)" */
    fun callersText(callers: List<Pair<String, Double>>): String =
        callers.joinToString(", ") { it.first + " (" + String.format(Locale.US, "%.0f", it.second) + "%)" }
}
