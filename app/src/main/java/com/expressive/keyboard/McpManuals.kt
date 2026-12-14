package com.expressive.keyboard

import java.util.Locale

/*
 * 12.2.0 beta 28, PocketLight MCP: read_docs.
 *
 * An AI that connects to PocketLight knows the tool names, but not how the engine works. The manuals fix that: the plugin API (PLUGINS.md),
 * the rendering wiki (docs/RENDERING.md) and the file formats (docs/POCKETLIGHT.md) are copied into the app's assets (assets/docs/), and the
 * read_docs tool serves them one section at a time, so an AI never has to load 140 KB to find one answer.
 *
 * What this file does: cut a Markdown text into sections by its headings (a heading inside a code fence is not a heading), list the manuals,
 * give the outline of one, give one section (in parts when it is long) and search the lines of the manuals.
 *
 * No Android classes here, so it is unit-tested on a plain JVM. [AndroidDocSource] (McpRuntime.kt) reads the assets.
 */

/** Where the manuals come from. */
interface McpDocSource {
    /** The keys of the manuals that exist, for example "plugins". */
    fun names(): List<String>

    /** The Markdown text of one manual, or null when there is none. */
    fun read(name: String): String?
}

/** Used where there is no app (a toolbox in a test). */
object NoDocSource : McpDocSource {
    override fun names(): List<String> = emptyList()
    override fun read(name: String): String? = null
}

object McpManuals {
    /** The most characters of one answer: about 6000 tokens. A longer section is sent in parts. */
    const val CHUNK = 24_000

    /** The most hits one search shows. */
    const val MAX_HITS = 25

    /** The outline shows the headings down to this level; deeper ones are still reachable by their number. */
    const val OUTLINE_LEVEL = 3

    val KEYS: List<String> = listOf("plugins", "rendering", "pocketlight")

    /** The file of each manual in assets/docs/. */
    val FILES: Map<String, String> = mapOf("plugins" to "PLUGINS.md", "rendering" to "RENDERING.md", "pocketlight" to "POCKETLIGHT.md")

    private val BLURBS: Map<String, String> = mapOf(
        "plugins" to "the plugin API: every kb.* function for Lua and JavaScript, with kb.scene (3D), kb.physics (Jolt Physics), the GL layer, UI, audio and files",
        "rendering" to "the rendering wiki: how PocketLight draws a frame, from a kb.scene call to the pixels, with lighting, shadows, instancing, quality tiers, files and limits. Read it when you are lost",
        "pocketlight" to "the PocketLight contract: plugin header, scene, map, entity, terrain and model files, quality tiers, and what is stable"
    )

    /** One heading and the text under it. [start] and [end] are offsets in the manual's text; [end] is where the next heading of the same or a higher level begins. */
    class Section(val index: Int, val level: Int, val title: String, val start: Int, var end: Int)

    /** Every heading of [text], in order, numbered from 1. */
    fun sections(text: String): List<Section> {
        val out = ArrayList<Section>()
        var fence = false
        var pos = 0
        val n = text.length
        while (pos < n) {
            var eol = text.indexOf('\n', pos)
            if (eol < 0) eol = n
            val line = text.substring(pos, eol).trimEnd('\r')
            if (line.startsWith("```")) {
                fence = !fence
            } else if (!fence && line.startsWith("#")) {
                var level = 0
                while (level < line.length && line[level] == '#') level++
                if (level in 1..6 && line.length > level && line[level] == ' ') {
                    out.add(Section(out.size + 1, level, line.substring(level + 1).trim(), pos, n))
                }
            }
            pos = eol + 1
        }
        for (i in out.indices) {
            val s = out[i]
            for (j in i + 1 until out.size) {
                if (out[j].level <= s.level) {
                    s.end = out[j].start
                    break
                }
            }
        }
        return out
    }

    /** The manuals, one line each. */
    fun listing(source: McpDocSource): String {
        val names = source.names()
        if (names.isEmpty()) return "# manuals: none are built into this app"
        val sb = StringBuilder("# PocketLight manuals\n")
        for (k in names) {
            val text = source.read(k) ?: continue
            val first = sections(text).firstOrNull()?.title ?: k
            sb.append("- ").append(k).append(": ").append(BLURBS[k] ?: first)
                .append(" (").append(text.length / 1000).append(" KB, ").append(sections(text).size).append(" sections)\n")
        }
        sb.append("Next: read_docs with doc for its outline, then doc and topic for one section, or query to search.")
        return sb.toString()
    }

    /** The headings of one manual with their numbers and sizes. */
    fun outline(key: String, text: String): String {
        val all = sections(text)
        val sb = StringBuilder("# $key: ${all.size} sections (headings down to level $OUTLINE_LEVEL; ask for one with topic: its number or a word of its heading)\n")
        for (s in all) {
            if (s.level > OUTLINE_LEVEL) continue
            val line = "${"  ".repeat(s.level - 1)}${s.index}. ${s.title} (${s.end - s.start} chars)\n"
            if (sb.length + line.length > CHUNK) {
                sb.append("... cut: use topic with a word of a heading to go on")
                break
            }
            sb.append(line)
        }
        return sb.toString().trimEnd()
    }

    /** The sections that [topic] names: a number, else the headings that equal it, else the headings that contain it (case does not matter). */
    fun pick(all: List<Section>, topic: String): List<Section> {
        val t = topic.trim()
        val number = t.toIntOrNull()
        if (number != null) return all.filter { it.index == number }
        val lower = t.lowercase(Locale.ROOT)
        val exact = all.filter { it.title.lowercase(Locale.ROOT) == lower }
        if (exact.isNotEmpty()) return exact
        return all.filter { it.title.lowercase(Locale.ROOT).contains(lower) }
    }

    /** One section (with the sections inside it), at most [CHUNK] characters from [offset]. */
    fun section(key: String, text: String, topic: String, offset: Int): String {
        val all = sections(text)
        val hit = pick(all, topic)
        if (hit.isEmpty()) throw McpError(
            "E_NOT_FOUND", "No section of $key matches \"$topic\".",
            "Call read_docs with doc \"$key\" and no topic for the outline, or use query to search."
        )
        val s = hit[0]
        val body = text.substring(s.start, s.end).trimEnd()
        val from = offset.coerceIn(0, body.length)
        val to = minOf(body.length, from + CHUNK)
        val sb = StringBuilder()
        sb.append("# $key section ${s.index}: ${s.title} (characters $from to $to of ${body.length})\n")
        sb.append(body.substring(from, to))
        if (to < body.length) sb.append("\n\n... continues: call read_docs again with the same doc and topic and offset $to")
        if (hit.size > 1 && from == 0) {
            sb.append("\n\nOther sections that match \"$topic\": ")
            sb.append(hit.drop(1).take(8).joinToString("; ") { "${it.index}. ${it.title}" })
        }
        return sb.toString()
    }

    /** The lines that contain [query], with the section of each, in one manual ([only]) or in all of them. */
    fun search(source: McpDocSource, only: String?, query: String): String {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.length < 2) throw McpError("E_ARGS", "Argument \"query\" is too short.", "Send at least two characters.")
        val sb = StringBuilder()
        var hits = 0
        var more = 0
        for (k in source.names()) {
            if (only != null && only != k) continue
            val text = source.read(k) ?: continue
            val all = sections(text)
            var cur = -1
            var pos = 0
            while (pos < text.length) {
                var eol = text.indexOf('\n', pos)
                if (eol < 0) eol = text.length
                while (cur + 1 < all.size && all[cur + 1].start <= pos) cur++
                val line = text.substring(pos, eol)
                if (line.lowercase(Locale.ROOT).contains(q)) {
                    if (hits < MAX_HITS) {
                        val where = if (cur >= 0) "section ${all[cur].index}. ${all[cur].title}" else "top"
                        sb.append("- ").append(k).append(" ").append(where).append(": ").append(line.trim().take(160)).append('\n')
                        hits++
                    } else {
                        more++
                    }
                }
                pos = eol + 1
            }
        }
        if (hits == 0) return "# search: no line of the manuals contains \"$query\""
        val head = "# search: $hits hits" + (if (more > 0) " shown, $more more not shown (use a longer query)" else "") + " for \"$query\"; read one with doc and topic (the number)\n"
        return head + sb.toString().trimEnd()
    }
}
