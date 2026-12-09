package com.expressive.keyboard

import java.util.Locale

/*
 * Plugin Studio: finds a scene object (the one with `id: "tower"`) in a plugin's source and changes its numbers there, so that
 * moving an object in the viewport updates the code. It only edits plain literals (pos: [0, 1, 0]); values made by a formula or a
 * loop are left alone and reported as such. No Android classes here, so it is unit-tested on a plain JVM.
 */
object SceneSource {
    class Edit(val source: String, val line: Int)
    private class Field(val keyStart: Int, val valueStart: Int, val valueEnd: Int)
    private class Found(val idStart: Int, val idEnd: Int, val quotedKey: Boolean, val blockStart: Int, val blockEnd: Int)

    /** The 1-based line of the object with this id, or null if the source does not declare it as a literal. */
    fun lineOf(src: String, id: String, lua: Boolean): Int? = find(src, id, lua)?.let { line(src, it.idStart) }

    fun line(src: String, offset: Int): Int {
        var n = 1
        for (i in 0 until offset.coerceAtMost(src.length)) if (src[i] == '\n') n++
        return n
    }

    fun setVec3(src: String, id: String, field: String, v: FloatArray, lua: Boolean): Edit? {
        val f = find(src, id, lua) ?: return null
        val fld = fieldIn(src, f.blockStart, f.blockEnd, field, lua)
        if (fld != null) {
            val old = src.substring(fld.valueStart, fld.valueEnd)
            val text: String = when {
                old.startsWith("[") || old.startsWith("{") -> {
                    val parts = old.substring(1, old.length - 1).split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    if (parts.size != 3 || parts.any { it.toFloatOrNull() == null }) return null
                    old.first() + v.joinToString(", ") { fmt(it) } + old.last()
                }
                old.toFloatOrNull() != null -> {
                    if (v[0] == v[1] && v[1] == v[2]) fmt(v[0]) else list(v, lua)
                }
                else -> return null
            }
            val out = src.substring(0, fld.valueStart) + text + src.substring(fld.valueEnd)
            return Edit(out, line(src, fld.keyStart))
        }
        val key = key(field, f.quotedKey, lua)
        val ins = ", $key" + assign(f.quotedKey, lua) + list(v, lua)
        return Edit(src.substring(0, f.idEnd) + ins + src.substring(f.idEnd), line(src, f.idStart))
    }

    fun setBool(src: String, id: String, field: String, value: Boolean, lua: Boolean): Edit? {
        val f = find(src, id, lua) ?: return null
        val fld = fieldIn(src, f.blockStart, f.blockEnd, field, lua)
        val text = if (value) "true" else "false"
        if (fld != null) {
            val old = src.substring(fld.valueStart, fld.valueEnd)
            if (old != "true" && old != "false") return null
            return Edit(src.substring(0, fld.valueStart) + text + src.substring(fld.valueEnd), line(src, fld.keyStart))
        }
        val ins = ", " + key(field, f.quotedKey, lua) + assign(f.quotedKey, lua) + text
        return Edit(src.substring(0, f.idEnd) + ins + src.substring(f.idEnd), line(src, f.idStart))
    }

    /** [hex] like "#c0392b". Changes `material: { color: "…" }`, adding the material or the colour when they are missing. */
    fun setColor(src: String, id: String, hex: String, lua: Boolean): Edit? {
        val f = find(src, id, lua) ?: return null
        val mat = fieldIn(src, f.blockStart, f.blockEnd, "material", lua)
        if (mat != null) {
            if (src[mat.valueStart] != '{') return null
            // the material's own block: find its closing brace again through the pairs
            val matEnd = mat.valueEnd - 1
            val col = fieldIn(src, mat.valueStart, matEnd, "color", lua)
            if (col != null) {
                val old = src.substring(col.valueStart, col.valueEnd)
                if (old.length < 2 || (old[0] != '"' && old[0] != '\'')) return null
                val q = old[0]
                return Edit(src.substring(0, col.valueStart) + q + hex + q + src.substring(col.valueEnd), line(src, col.keyStart))
            }
            val inner = src.substring(mat.valueStart + 1, matEnd).isBlank()
            val ins = " " + key("color", f.quotedKey, lua) + assign(f.quotedKey, lua) + "\"" + hex + "\"" + (if (inner) " " else ",")
            return Edit(src.substring(0, mat.valueStart + 1) + ins + src.substring(mat.valueStart + 1), line(src, mat.keyStart))
        }
        val ins = ", " + key("material", f.quotedKey, lua) + assign(f.quotedKey, lua) + "{ " + key("color", f.quotedKey, lua) + assign(f.quotedKey, lua) + "\"" + hex + "\" }"
        return Edit(src.substring(0, f.idEnd) + ins + src.substring(f.idEnd), line(src, f.idStart))
    }

    /**
     * Adds an animation file to a model of `models: { … }`: `hero: "hero.glb"` becomes `hero: { src: "hero.glb", anims: ["walk.glb"] }`,
     * an object gets an `anims` list, a list gets one more entry. Null when the model is not written as a plain entry (made by a
     * formula or a loop), already lists the file, or the entry ends in a comment that an insertion would swallow.
     */
    fun addAnim(src: String, model: String, file: String, lua: Boolean): Edit? {
        val lit = "\"" + file.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        val pairs = bracePairs(src, lua)
        for (m in Regex("\\bmodels\\s*[:=]\\s*\\{").findAll(src)) {
            val pair = pairs.firstOrNull { it[0] == m.range.last } ?: continue
            val fld = fieldIn(src, pair[0], pair[1], model, lua) ?: continue
            val old = src.substring(fld.valueStart, fld.valueEnd)
            val at = line(src, fld.keyStart)
            when {
                old.startsWith("\"") || old.startsWith("'") -> {
                    val text = "{ src" + assign(false, lua) + old + ", anims" + assign(false, lua) + textList(lit, lua) + " }"
                    return Edit(src.substring(0, fld.valueStart) + text + src.substring(fld.valueEnd), at)
                }
                old.startsWith("{") -> {
                    val close = fld.valueEnd - 1
                    val an = fieldIn(src, fld.valueStart, close, "anims", lua)
                    if (an != null) {
                        val v = src.substring(an.valueStart, an.valueEnd)
                        val text: String = when {
                            v.length >= 2 && (v[0] == '[' || (lua && v[0] == '{')) -> {
                                if (v.contains(lit)) return null
                                val body = v.substring(1, v.length - 1).trim().trimEnd(',').trim()
                                v[0] + (if (body.isEmpty()) lit else "$body, $lit") + v[v.length - 1]
                            }
                            v.startsWith("\"") || v.startsWith("'") -> { if (v == lit) return null; textList("$v, $lit", lua) }
                            else -> return null
                        }
                        return Edit(src.substring(0, an.valueStart) + text + src.substring(an.valueEnd), line(src, an.keyStart))
                    }
                    val before = src.substring(0, close).trimEnd()
                    val last = before.substringAfterLast('\n')
                    if (last.contains("//") || last.contains("--") || last.contains("/*") || last.contains("*/")) return null
                    val sep = if (before.endsWith("{") || before.endsWith(",")) " " else ", "
                    return Edit(before + sep + "anims" + assign(false, lua) + textList(lit, lua) + " " + src.substring(close), at)
                }
                else -> return null
            }
        }
        return null
    }

    /**
     * 12.1.0 beta 62: adds `key: "file"` to the `models: { … }` of the source (Lua: `key = "file"`). Null when there is no plain
     * `models` block or the key is already in it.
     */
    fun addModel(src: String, key: String, file: String, lua: Boolean): Edit? {
        val lit = "\"" + file.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        val pairs = bracePairs(src, lua)
        for (m in Regex("\\bmodels\\s*[:=]\\s*\\{").findAll(src)) {
            val pair = pairs.firstOrNull { it[0] == m.range.last } ?: continue
            if (fieldIn(src, pair[0], pair[1], key, lua) != null) return null
            return insertEntry(src, pair[1], key + assign(false, lua) + lit, lua)
        }
        return null
    }

    /**
     * 12.1.0 beta 62: adds `{ id: "x", model: "m", pos: [..] }` to the `objects: [ … ]` of the source (Lua: `objects = { … }`). Null when
     * there is no plain list of objects (a patch map such as `objects: { a: { pos: … } }` is not one) or the id is already declared.
     */
    fun addObject(src: String, id: String, model: String, pos: FloatArray, lua: Boolean): Edit? {
        if (find(src, id, lua) != null) return null
        val a = assign(false, lua)
        val entry = "{ id" + a + "\"" + id + "\", model" + a + "\"" + model + "\", pos" + a + list(pos, lua) + " }"
        for (m in Regex("\\bobjects\\s*[:=]\\s*[\\[{]").findAll(src)) {
            val open = m.range.last
            val close = matching(src, open, lua) ?: continue
            val body = src.substring(open + 1, close)
            if (body.isNotBlank() && !Regex("\\bid[\"']?\\s*[:=]").containsMatchIn(body)) continue
            return insertEntry(src, close, entry, lua)
        }
        return null
    }

    /** The offset of the bracket that closes the one at [open], outside strings and comments. */
    private fun matching(src: String, open: Int, lua: Boolean): Int? {
        var depth = 0
        var i = open
        while (i < src.length) {
            val s = skipNonCode(src, i, lua)
            if (s != i) { i = s; continue }
            when (src[i]) {
                '[', '{', '(' -> depth++
                ']', '}', ')' -> { depth--; if (depth == 0) return i }
            }
            i++
        }
        return null
    }

    /** True when the text before [end] finishes in a `//` (Lua: `--`) comment, so that something written after it would be swallowed. */
    private fun endsInLineComment(src: String, end: Int, lua: Boolean): Boolean {
        var i = src.lastIndexOf('\n', end - 1) + 1
        while (i < end) {
            val s = skipNonCode(src, i, lua)
            if (s != i) {
                val line = if (lua) src.startsWith("--", i) && !Regex("^--\\[=*\\[").containsMatchIn(src.substring(i, minOf(src.length, i + 40))) else src.startsWith("//", i)
                if (line) return true
                i = s
                continue
            }
            i++
        }
        return false
    }

    /** Puts [entry] at the end of the list that closes at [close]: after a comma when it has entries, on its own line after a comment. */
    private fun insertEntry(src: String, close: Int, entry: String, lua: Boolean): Edit {
        val before = src.substring(0, close).trimEnd()
        if (endsInLineComment(src, before.length, lua)) {
            return Edit(before + "\n  , " + entry + "\n" + src.substring(close), line(src, before.length) + 1)
        }
        val sep = if (before.endsWith("{") || before.endsWith("[") || before.endsWith(",")) " " else ", "
        return Edit(before + sep + entry + " " + src.substring(close), line(src, before.length))
    }

    private fun textList(body: String, lua: Boolean) = if (lua) "{ $body }" else "[$body]"

    // ------------------------------------------------------------------ finding things

    private fun find(src: String, id: String, lua: Boolean): Found? {
        val rx = Regex("([\"']?)\\bid\\1\\s*[:=]\\s*([\"'])" + Regex.escape(id) + "\\2")
        val pairs = bracePairs(src, lua)
        for (m in rx.findAll(src)) {
            val at = m.range.first
            // innermost { } that contains this id
            var best: IntArray? = null
            for (p in pairs) if (p[0] < at && p[1] > at && (best == null || p[1] - p[0] < best[1] - best[0])) best = p
            if (best != null) return Found(at, m.range.last + 1, m.groupValues[1].isNotEmpty(), best[0], best[1])
        }
        return null
    }

    /** Every { … } pair outside strings and comments, as (open, close) offsets. */
    private fun bracePairs(src: String, lua: Boolean): List<IntArray> {
        val out = ArrayList<IntArray>()
        val stack = ArrayList<Int>()
        var i = 0
        while (i < src.length) {
            i = skipNonCode(src, i, lua)
            if (i >= src.length) break
            when (src[i]) {
                '{' -> stack += i
                '}' -> if (stack.isNotEmpty()) out += intArrayOf(stack.removeAt(stack.size - 1), i)
            }
            i++
        }
        return out
    }

    /** If a string or a comment starts at [i], the offset after it; otherwise [i]. */
    private fun skipNonCode(src: String, i: Int, lua: Boolean): Int {
        if (i >= src.length) return i
        val c = src[i]
        if (c == '"' || c == '\'' || (!lua && c == '`')) {
            var j = i + 1
            while (j < src.length) {
                if (src[j] == '\\') { j += 2; continue }
                if (src[j] == c) return j + 1
                if (src[j] == '\n' && c != '`') return j   // an unclosed string ends at the line end
                j++
            }
            return src.length
        }
        if (!lua && c == '/' && i + 1 < src.length) {
            if (src[i + 1] == '/') { val e = src.indexOf('\n', i); return if (e < 0) src.length else e }
            if (src[i + 1] == '*') { val e = src.indexOf("*/", i + 2); return if (e < 0) src.length else e + 2 }
        }
        if (lua && c == '-' && i + 1 < src.length && src[i + 1] == '-') {
            val m = Regex("^--\\[(=*)\\[").find(src.substring(i, minOf(src.length, i + 40)))
            if (m != null) {
                val close = "]" + m.groupValues[1] + "]"
                val e = src.indexOf(close, i + m.value.length)
                return if (e < 0) src.length else e + close.length
            }
            val e = src.indexOf('\n', i)
            return if (e < 0) src.length else e
        }
        if (lua && c == '[') {
            val m = Regex("^\\[(=*)\\[").find(src.substring(i, minOf(src.length, i + 40)))
            if (m != null) {
                val close = "]" + m.groupValues[1] + "]"
                val e = src.indexOf(close, i + m.value.length)
                return if (e < 0) src.length else e + close.length
            }
        }
        return i
    }

    /** The direct field [name] of the block that starts at [open] (a `{`) and ends at [close] (its `}`). */
    private fun fieldIn(src: String, open: Int, close: Int, name: String, lua: Boolean): Field? {
        var depth = 0
        var i = open
        while (i < close) {
            val skipped = skipNonCode(src, i, lua)
            if (skipped != i) { i = skipped; continue }
            val c = src[i]
            when (c) {
                '{', '[', '(' -> depth++
                '}', ']', ')' -> depth--
            }
            if (depth == 1 && i > open && (c.isLetter() || c == '_' || c == '"' || c == '\'' || c == '$')) {
                val prev = src[i - 1]
                if (prev == '{' || prev == ',' || prev == ';' || prev.isWhitespace()) {
                    val m = Regex("^([\"']?)" + Regex.escape(name) + "\\1\\s*[:=]\\s*").find(src.substring(i, minOf(close, i + name.length + 24)))
                    if (m != null && !(src.getOrNull(i + m.value.length - 1) == '=' && src.getOrNull(i + m.value.length) == '=')) {
                        val vs = i + m.value.length
                        val ve = valueEnd(src, vs, close, lua)
                        if (ve > vs) return Field(i, vs, ve)
                    }
                    // skip the rest of this key so that "xpos" is not read as "pos"
                    while (i < close && (src[i].isLetterOrDigit() || src[i] == '_' || src[i] == '$')) i++
                    continue
                }
            }
            i++
        }
        return null
    }

    private fun valueEnd(src: String, start: Int, limit: Int, lua: Boolean): Int {
        val c = src[start]
        if (c == '[' || c == '{' || c == '(') {
            var depth = 0
            var i = start
            while (i < limit) {
                val s = skipNonCode(src, i, lua)
                if (s != i) { i = s; continue }
                when (src[i]) {
                    '[', '{', '(' -> depth++
                    ']', '}', ')' -> { depth--; if (depth == 0) return i + 1 }
                }
                i++
            }
            return -1
        }
        if (c == '"' || c == '\'' || c == '`') return skipNonCode(src, start, lua)
        var i = start
        while (i < limit && src[i] != ',' && src[i] != '}' && src[i] != ';' && src[i] != '\n') i++
        while (i > start && src[i - 1].isWhitespace()) i--
        return i
    }

    // ------------------------------------------------------------------ writing things

    private fun key(name: String, quoted: Boolean, lua: Boolean) = if (quoted && !lua) "\"$name\"" else name
    private fun assign(quoted: Boolean, lua: Boolean) = if (lua) " = " else ": "
    private fun list(v: FloatArray, lua: Boolean): String {
        val body = v.joinToString(", ") { fmt(it) }
        return if (lua) "{$body}" else "[$body]"
    }

    fun fmt(f: Float): String {
        val s = String.format(Locale.US, "%.3f", f.toDouble()).trimEnd('0').trimEnd('.')
        return if (s == "-0" || s.isEmpty()) "0" else s
    }
}
