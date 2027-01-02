package com.expressive.keyboard

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/*
 * A plugin as it is stored (the installed JSON: the manifest, `script` for the main file and `files` for everything else, each
 * file as base64 or a "@media:" mark for a big file kept on disk) seen as a folder of files, the way a .zip has them.
 * Plugin Studio uses it to list, read, change, add and remove the files of a zip plugin (Lua or JavaScript), and to build the
 * .zip again. Every function returns a new JSON text: the installed plugin only changes when the caller installs it.
 *
 * No Android classes here (java.util.Base64, not android.util), so it is unit-tested on a plain JVM.
 */
object PluginPackage {
    const val MANIFEST = "plugin.json"
    const val MEDIA_MARK = "@media:"
    private const val SKIP = "script"

    enum class Kind { MANIFEST, MAIN, TEXT, BINARY }

    class Entry(val path: String, val kind: Kind, val bytes: Int, val big: Boolean = false)

    private val TEXT_EXT = setOf(
        "lua", "js", "json", "txt", "md", "glsl", "frag", "vert", "csv", "mtl", "obj", "gltf", "xml", "yaml", "yml", "ini", "cfg", "py", "sh", "html", "css", "toml"
    )

    fun isTextPath(path: String): Boolean = path.substringAfterLast('.', "").lowercase() in TEXT_EXT

    /** A file name inside the package: the same rule as for maps and entities. */
    fun cleanPath(raw: String): String? = WorldFiles.cleanPath(raw)

    // 12.3.0 beta 52: the last projects read are kept parsed. The Studio reads the same text many times after every edit, and parsing a
    // project with models in it takes seconds on a small phone. Nothing changes a kept map: callers get a copy and copy "files" too.
    private class Parsed(val text: String, val map: Map<String, Any?>)
    private val recent = ArrayList<java.lang.ref.SoftReference<Parsed>>()
    private const val KEPT_CHARS = 8_000_000L

    private fun recall(stored: String): Map<String, Any?>? = synchronized(recent) {
        recent.firstNotNullOfOrNull { r -> r.get()?.takeIf { it.text == stored }?.map }
    }

    private fun keep(stored: String, map: Map<String, Any?>) {
        synchronized(recent) {
            recent.removeAll { val p = it.get(); p == null || p.text == stored }
            recent.add(0, java.lang.ref.SoftReference(Parsed(stored, map)))
            // 12.3.0beta58: three copies of a big project filled the heap; big ones are kept one at a time
            while (recent.size > 3 || (recent.size > 1 && recent.sumOf { (it.get()?.text?.length ?: 0).toLong() } > KEPT_CHARS)) recent.removeAt(recent.lastIndex)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun parse(stored: String): LinkedHashMap<String, Any?> {
        recall(stored)?.let { return LinkedHashMap(it) }
        val v = try { MiniJson.parse(stored.removePrefix("\uFEFF")) } catch (e: Exception) { throw IllegalArgumentException("The plugin is not valid JSON: ${e.message}") }
        require(v is Map<*, *>) { "The plugin must be a JSON object" }
        val map = v as Map<String, Any?>
        keep(stored, map)
        return LinkedHashMap(map)
    }

    /** Writes [o] and keeps it as the parsed form of the new text, so the next read does not parse it. [o] must not change after this. */
    private fun written(o: Map<String, Any?>): String = JsonOut.write(o, 0).also { keep(it, o) }

    @Suppress("UNCHECKED_CAST")
    private fun filesOf(o: Map<String, Any?>): LinkedHashMap<String, Any?> =
        (o["files"] as? Map<String, Any?>)?.let { LinkedHashMap(it) } ?: LinkedHashMap()

    /** The name of the main script: `main` of the manifest, else main.lua or main.js by the engine. */
    fun mainPath(stored: String): String = mainPath(parse(stored))

    private fun mainPath(o: Map<String, Any?>): String {
        (o["main"] as? String)?.let { m -> cleanPath(m)?.let { return it } }
        return if ((o["scriptEngine"] as? String)?.lowercase() == "lua") "main.lua" else "main.js"
    }

    fun list(stored: String): List<Entry> {
        val o = parse(stored)
        val out = ArrayList<Entry>()
        out += Entry(MANIFEST, Kind.MANIFEST, manifestText(o).length)
        val main = mainPath(o)
        (o["script"] as? String)?.let { out += Entry(main, Kind.MAIN, it.length) }
        val files = filesOf(o)
        for (name in files.keys.sorted()) {
            if (name == MANIFEST || name == main) continue
            val raw = files[name] as? String ?: continue
            val big = raw.startsWith(MEDIA_MARK)
            val kind = if (isTextPath(name) && !big) Kind.TEXT else Kind.BINARY
            out += Entry(name, kind, if (big) 0 else decodedSize(raw), big)
        }
        return out
    }

    private fun decodedSize(raw: String): Int {
        val b64 = raw.substringAfter("base64,", raw)
        val pad = if (b64.endsWith("==")) 2 else if (b64.endsWith("=")) 1 else 0
        return (b64.length * 3 / 4 - pad).coerceAtLeast(0)
    }

    private fun manifestText(o: Map<String, Any?>): String {
        val m = LinkedHashMap(o)
        m.remove(SKIP); m.remove("files")
        return JsonOut.write(m, 2) + "\n"
    }

    /** The text of a file, or null if there is no such file or it is a picture, a sound or a model. */
    fun read(stored: String, path: String): String? {
        val o = parse(stored)
        if (path == MANIFEST) return manifestText(o)
        if (path == mainPath(o)) return o["script"] as? String
        val raw = filesOf(o)[path] as? String ?: return null
        if (raw.startsWith(MEDIA_MARK) || !isTextPath(path)) return null
        return decode(raw)?.toString(Charsets.UTF_8)
    }

    private fun decode(raw: String): ByteArray? = try { Base64.getMimeDecoder().decode(raw.substringAfter("base64,", raw)) } catch (e: IllegalArgumentException) { null }

    private fun encode(text: String): String = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))

    /** Replaces the text of an existing file (or the main script, or the manifest). Returns the new stored JSON. */
    fun write(stored: String, path: String, text: String): String {
        val o = parse(stored)
        if (path == MANIFEST) {
            val v = try { MiniJson.parse(text.removePrefix("\uFEFF")) } catch (e: Exception) { throw IllegalArgumentException("plugin.json: ${e.message}") }
            require(v is Map<*, *>) { "plugin.json must be a JSON object { … }" }
            @Suppress("UNCHECKED_CAST")
            val m = LinkedHashMap(v as Map<String, Any?>)
            require((m["id"] as? String)?.isNotBlank() == true) { "plugin.json needs an \"id\"" }
            m.remove(SKIP); m.remove("files")
            o["script"]?.let { m[SKIP] = it }
            if (o["files"] != null) m["files"] = o["files"]
            return JsonOut.write(m, 0)
        }
        if (path == mainPath(o)) {
            o[SKIP] = text
            return written(o)
        }
        val files = filesOf(o)
        require(files.containsKey(path)) { "There is no file \"$path\"" }
        require(isTextPath(path)) { "\"$path\" is not a text file" }
        require((files[path] as? String)?.startsWith(MEDIA_MARK) != true) { "\"$path\" is too big to edit here" }
        files[path] = encode(text)
        o["files"] = files
        return written(o)
    }

    /** A new text file. */
    fun add(stored: String, path: String, text: String): String {
        val clean = cleanPath(path) ?: throw IllegalArgumentException("\"$path\" is not a valid file name (letters, digits, _ . - and / only)")
        require(clean != MANIFEST) { "plugin.json is already there" }
        require(isTextPath(clean)) { "A new file must be a text file: .json, .lua, .js, .txt, .md, .py, .sh, .html, .css, .toml, .csv …" }
        val o = parse(stored)
        require(clean != mainPath(o)) { "\"$clean\" is the main script" }
        val files = filesOf(o)
        require(!files.containsKey(clean)) { "\"$clean\" already exists" }
        files[clean] = encode(text)
        o["files"] = files
        return written(o)
    }

    /** The longest file Import model takes (12.2.0 beta 4). The project keeps it as base64 text inside its JSON, so a bigger one goes in a .zip instead. */
    const val IMPORT_LIMIT = 4 * 1024 * 1024

    /**
     * 12.2.0 beta 4: a file of any kind (a model, a picture, a .bin). With [replace] false a file that is already there is an error;
     * with true it is replaced. The manifest and the main script cannot be put this way.
     */
    fun putBytes(stored: String, path: String, data: ByteArray, replace: Boolean = false): String {
        val clean = cleanPath(path) ?: throw IllegalArgumentException("\"$path\" is not a valid file name (letters, digits, _ . - and / only)")
        require(clean != MANIFEST) { "plugin.json cannot be replaced this way" }
        require(data.size <= IMPORT_LIMIT) { "\"$clean\" is ${data.size / 1024} KB, more than the ${IMPORT_LIMIT / 1024} KB limit" }
        val o = parse(stored)
        require(clean != mainPath(o)) { "\"$clean\" is the main script" }
        val files = filesOf(o)
        require(replace || !files.containsKey(clean)) { "\"$clean\" already exists" }
        files[clean] = Base64.getEncoder().encodeToString(data)
        o["files"] = files
        return written(o)
    }

    /**
     * Several files put in (replaced when there) and taken out with one read and one write of the project.
     * A path in [remove] that is not there is ignored.
     */
    fun putAll(stored: String, put: List<Pair<String, ByteArray>>, remove: List<String> = emptyList()): String {
        val o = parse(stored)
        val main = mainPath(o)
        val files = filesOf(o)
        for (path in remove) if (path != MANIFEST && path != main) files.remove(path)
        var added = 0
        for ((path, data) in put) {
            val clean = cleanPath(path) ?: throw IllegalArgumentException("\"$path\" is not a valid file name (letters, digits, _ . - and / only)")
            require(clean != MANIFEST) { "plugin.json cannot be replaced this way" }
            require(clean != main) { "\"$clean\" is the main script" }
            require(data.size <= IMPORT_LIMIT) { "\"$clean\" is ${data.size / 1024} KB, more than the ${IMPORT_LIMIT / 1024} KB limit" }
            val b64 = Base64.getEncoder().encodeToString(data)
            added += b64.length + clean.length + 8
            files[clean] = b64
        }
        if (files.isEmpty()) o.remove("files") else o["files"] = files
        return JsonOut.write(o, 0, stored.length + stored.length / 16 + added + 1024)
    }

    /** Removes a file (not the manifest and not the main script). */
    fun remove(stored: String, path: String): String {
        val o = parse(stored)
        require(path != MANIFEST && path != mainPath(o)) { "The manifest and the main script cannot be removed" }
        val files = filesOf(o)
        require(files.remove(path) != null) { "There is no file \"$path\"" }
        if (files.isEmpty()) o.remove("files") else o["files"] = files
        return written(o)
    }

    /**
     * 12.2.0 beta 27: renames a file or moves it to another folder, keeping what is in it (a big file kept on disk too).
     * With [replace] false a file that is already at [to] is an error. The manifest and the main script cannot be moved or replaced.
     */
    fun move(stored: String, from: String, to: String, replace: Boolean = false): String {
        val clean = cleanPath(to) ?: throw IllegalArgumentException("\"$to\" is not a valid file name (letters, digits, _ . - and / only)")
        val o = parse(stored)
        val main = mainPath(o)
        require(from != MANIFEST && from != main) { "The manifest and the main script cannot be moved" }
        require(clean != MANIFEST && clean != main) { "\"$clean\" is a name the project keeps for itself" }
        require(clean != from) { "The new name is the same as the old one" }
        val files = filesOf(o)
        require(files.containsKey(from)) { "There is no file \"$from\"" }
        require(replace || !files.containsKey(clean)) { "\"$clean\" already exists" }
        val raw = files.remove(from)
        files[clean] = raw
        o["files"] = files
        return written(o)
    }

    /** The bytes of a stored file (a model, a picture, a text), for the Studio preview; null if it is missing or a big file kept on disk. */
    fun bytes(stored: String, path: String): ByteArray? {
        val o = parse(stored)
        if (path == mainPath(o)) return (o["script"] as? String)?.toByteArray(Charsets.UTF_8)
        val raw = filesOf(o)[path] as? String ?: return null
        if (raw.startsWith(MEDIA_MARK)) return null
        return decode(raw)
    }

    /** A plugin id for a name typed by the user: "my." and the name in lower case, made unique against the ids [taken]. */
    fun idFromName(name: String, taken: Set<String>): String {
        val slug = name.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(40).ifEmpty { "plugin" }
        val base = "my.$slug"
        if (base !in taken) return base
        var n = 2
        while ("$base$n" in taken) n++
        return "$base$n"
    }

    /** A new plugin made in Studio: the manifest, a main script and a starter map and entity. Returns the stored JSON. */
    fun newPlugin(id: String, name: String, lua: Boolean): String {
        val o = LinkedHashMap<String, Any?>()
        o["id"] = id
        o["name"] = name
        o["version"] = "0.1.0"
        o["description"] = "Made in Plugin Studio"
        o["scriptEngine"] = if (lua) "lua" else "quickjs"
        o["permissions"] = emptyList<String>()
        o["script"] = if (lua) LUA_STARTER else JS_STARTER
        val files = LinkedHashMap<String, Any?>()
        files["maps/start.json"] = encode(WorldFiles.newMapText("start"))
        files["entities/marker.json"] = encode(WorldFiles.newEntityText("marker"))
        o["files"] = files
        return written(o)
    }

    private const val LUA_STARTER = "-- main script. The map is a separate file: maps/start.json (open it in the Files tab).\n" +
        "local world = kb.loadMap(\"maps/start.json\")\n" +
        "kb.log(\"map \" .. tostring(world.name) .. \" has \" .. #world.objects .. \" objects\")\n"

    private const val JS_STARTER = "// main script. The map is a separate file: maps/start.json (open it in the Files tab).\n" +
        "const world = kb.loadMap(\"maps/start.json\");\n" +
        "kb.log(\"map \" + world.name + \" has \" + world.objects.length + \" objects\");\n"

    /** The names of the big files kept on disk (their value in `files` starts with "@media:"), with that value. */
    fun mediaMarks(stored: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((k, v) in filesOf(parse(stored))) if (v is String && v.startsWith(MEDIA_MARK)) out[k] = v
        return out
    }

    class Zipped(val bytes: ByteArray, val missing: List<String>)

    /**
     * The plugin as a .zip: plugin.json, the main script and every file, under their own names. [media] gives the bytes of a
     * big file by its "@media:" value; a file it cannot give is left out and reported in [Zipped.missing].
     * Installing the .zip gives the same plugin back.
     */
    fun toZip(stored: String, media: (String) -> ByteArray?): Zipped {
        val o = parse(stored)
        val main = mainPath(o)
        val manifest = LinkedHashMap(o)
        manifest.remove(SKIP); manifest.remove("files")
        if (o[SKIP] != null) manifest["main"] = main
        val out = ByteArrayOutputStream()
        val missing = ArrayList<String>()
        ZipOutputStream(out).use { z ->
            fun put(name: String, data: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry() }
            put(MANIFEST, (JsonOut.write(manifest, 2) + "\n").toByteArray(Charsets.UTF_8))
            (o[SKIP] as? String)?.let { put(main, it.toByteArray(Charsets.UTF_8)) }
            val files = filesOf(o)
            for (name in files.keys.sorted()) {
                if (name == MANIFEST || name == main) continue
                val raw = files[name] as? String ?: continue
                val data = if (raw.startsWith(MEDIA_MARK)) media(raw) else decode(raw)
                if (data == null) missing += name else put(name, data)
            }
        }
        return Zipped(out.toByteArray(), missing)
    }
}

/** A small JSON writer for the plugin's own values (maps, lists, strings, numbers, booleans, null). */
internal object JsonOut {
    /** [expect] is the likely length, so a big text is not copied again and again while it grows. */
    fun write(v: Any?, indent: Int, expect: Int = 16): String = StringBuilder(expect).also { put(it, v, indent, 0) }.toString()

    private fun put(sb: StringBuilder, v: Any?, indent: Int, level: Int) {
        when (v) {
            null -> sb.append("null")
            is Boolean -> sb.append(v)
            is Number -> sb.append(number(v))
            is String -> str(sb, v)
            is Map<*, *> -> {
                if (v.isEmpty()) { sb.append("{}"); return }
                sb.append('{')
                var first = true
                for ((k, value) in v) {
                    if (!first) sb.append(',')
                    first = false
                    nl(sb, indent, level + 1)
                    str(sb, k.toString())
                    sb.append(if (indent > 0) ": " else ":")
                    put(sb, value, indent, level + 1)
                }
                nl(sb, indent, level)
                sb.append('}')
            }
            is List<*> -> {
                if (v.isEmpty()) { sb.append("[]"); return }
                // short lists of numbers stay on one line, like [0, 1, 0]
                val flat = indent > 0 && v.size <= 6 && v.all { it is Number || it is String || it is Boolean || it == null }
                sb.append('[')
                var first = true
                for (value in v) {
                    if (!first) sb.append(if (flat) ", " else ",")
                    first = false
                    if (!flat) nl(sb, indent, level + 1)
                    put(sb, value, indent, level + 1)
                }
                if (!flat) nl(sb, indent, level)
                sb.append(']')
            }
            else -> str(sb, v.toString())
        }
    }

    private fun nl(sb: StringBuilder, indent: Int, level: Int) {
        if (indent <= 0) return
        sb.append('\n')
        repeat(indent * level) { sb.append(' ') }
    }

    private fun number(n: Number): String {
        val d = n.toDouble()
        if (d.isNaN() || d.isInfinite()) return "0"
        return if (d == Math.floor(d) && Math.abs(d) < 1e15) d.toLong().toString() else n.toString()
    }

    private fun str(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                c < ' ' -> sb.append("\\u").append(String.format("%04x", c.code))
                else -> sb.append(c)
            }
        }
        sb.append('"')
    }
}
