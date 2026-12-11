package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** 12.1.0 beta 76: text for the MCP tool read_saves, built from the raw JSON the host keeps (see kb.saves). Plain Kotlin, tested on the JVM. */

private fun whenText(at: Double): String = if (at > 0 && at.isFinite()) runCatching { Instant.ofEpochMilli(at.toLong()).toString() }.getOrDefault("unknown time") else "unknown time"

internal fun savesText(raw: Map<String, String>): String {
    val slots = ArrayList<Triple<String, Double, String>>()
    val boards = ArrayList<String>()
    for ((key, text) in raw.toSortedMap()) {
        if (key.startsWith("slot.")) {
            val name = key.removePrefix("slot.")
            val o = runCatching { JSONObject(text) }.getOrNull()
            if (o == null || o.optInt("v") != 1) slots.add(Triple(name, -1.0, "- $name: unreadable (${text.length} bytes)"))
            else slots.add(Triple(name, o.optDouble("at", 0.0), "- $name: \"${o.optString("title", name)}\", saved ${whenText(o.optDouble("at", 0.0))}, ${text.length} bytes"))
        } else if (key.startsWith("hs.")) {
            val name = key.removePrefix("hs.")
            val a = runCatching { JSONArray(text) }.getOrNull()
            if (a == null) boards.add("- $name: unreadable (${text.length} bytes)")
            else {
                val top = a.optJSONObject(0)
                val best = if (top != null) ", best ${numberText(top.optDouble("score"))}" + top.optString("name").let { if (it.isNotEmpty()) " ($it)" else "" } else ""
                boards.add("- $name: ${a.length()} score${if (a.length() == 1) "" else "s"}$best")
            }
        }
    }
    if (slots.isEmpty() && boards.isEmpty()) return "No saved data."
    val sb = StringBuilder()
    sb.append("Slots (${slots.size}), newest first:\n")
    slots.sortedByDescending { it.second }.forEach { sb.append(it.third).append('\n') }
    sb.append("Boards (${boards.size}):\n")
    boards.forEach { sb.append(it).append('\n') }
    return sb.toString().trimEnd()
}

/** The data of one slot as JSON text, cut at 4000 characters. */
internal fun savedDataText(rawSlot: String): String {
    val o = runCatching { JSONObject(rawSlot) }.getOrNull() ?: return "(unreadable, ${rawSlot.length} bytes)"
    val data = o.opt("data")
    val body = when (data) {
        is JSONObject -> data.toString(2)
        is JSONArray -> data.toString(2)
        else -> data.toString()
    }
    val head = "title \"${o.optString("title")}\", saved ${whenText(o.optDouble("at", 0.0))}, ${rawSlot.length} bytes\n"
    return head + if (body.length > 4000) body.take(4000) + "\n... (${body.length - 4000} more characters)" else body
}

/** One board as lines: place, score, name, time. */
internal fun scoresText(rawBoard: String): String {
    val a = runCatching { JSONArray(rawBoard) }.getOrNull() ?: return "(unreadable, ${rawBoard.length} bytes)"
    if (a.length() == 0) return "(empty)"
    val sb = StringBuilder()
    for (i in 0 until a.length()) {
        val e = a.optJSONObject(i) ?: continue
        sb.append("${i + 1}. ${numberText(e.optDouble("score"))}").append(e.optString("name").let { if (it.isNotEmpty()) " $it" else "" })
            .append(", ").append(whenText(e.optDouble("at", 0.0))).append('\n')
    }
    return sb.toString().trimEnd()
}

private fun numberText(v: Double): String = if (v.isFinite() && v == Math.rint(v) && Math.abs(v) < 1e15) v.toLong().toString() else v.toString()
