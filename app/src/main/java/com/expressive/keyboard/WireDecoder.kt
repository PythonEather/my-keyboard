package com.expressive.keyboard

/**
 * 12.1.0 beta 3: reads the arguments of a call from a QuickJS plugin straight into script values.
 *
 * plugin-bridge.js writes every value as JSON text in a tagged form (["o", [["key", value], ...]], ["a", [...]], ["u"], ["n", "NaN"],
 * ["f", id], ["p", n]). The old reader parsed that text with org.json into a JSONArray of JSONArrays, and only then built the maps and lists
 * the keyboard uses, so every field of every shape was wrapped twice and allocated twice. A group of 230 shapes with 8 fields each made
 * thousands of throwaway objects. This reads the text once, builds the final maps and lists in the same pass, and does no boxing for
 * numbers that are written as plain decimals.
 *
 * Strings of up to 32 characters (keys such as "type", "x", "color" and colours such as "#26435A") are shared through a small table, so a
 * long list of shapes allocates each of them once, and the colour cache of PluginParser finds them already hashed.
 *
 * The result is the same as the org.json path of QuickJsPluginRuntime.decode: numbers are Doubles, objects are LinkedHashMaps in the
 * order they were written, lists are ArrayLists. Text that this reader does not accept makes it throw; the runtime then reads the call
 * the old way, so nothing that worked before stops working.
 *
 * One instance belongs to one runtime and is used by one thread at a time. A call is read completely before its binding runs, so a binding
 * that calls back into the script never meets a half-used reader.
 */
internal class WireDecoder(
    private val callback: (Int) -> Any,
    private val undefined: Any
) {
    private val shared = arrayOfNulls<String>(1024)
    private var s = ""
    private var n = 0
    private var i = 0
    private var lists: List<Any> = emptyList()

    fun decodeArgs(json: String, packed: List<Any>): Array<Any?> {
        s = json
        n = json.length
        i = 0
        lists = packed
        try {
            skip()
            expect('[')
            val out = ArrayList<Any?>(4)
            skip()
            if (s[i] == ']') i++ else {
                while (true) {
                    skip()
                    out.add(value(true))
                    skip()
                    val c = s[i++]
                    if (c == ',') continue
                    if (c == ']') break
                    fail("expected , or ]")
                }
            }
            skip()
            if (i != n) fail("text after the arguments")
            return out.toTypedArray()
        } finally {
            s = ""
            lists = emptyList()
        }
    }

    private fun fail(why: String): Nothing = throw IllegalArgumentException("Wire text: $why at $i")

    private fun skip() {
        while (i < n) {
            val c = s[i]
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') i++ else return
        }
    }

    private fun expect(c: Char) {
        if (s[i] != c) fail("expected $c")
        i++
    }

    private fun value(top: Boolean): Any? {
        return when (s[i]) {
            '[' -> tagged(top)
            '"' -> string()
            'n' -> { literal("null"); null }
            't' -> { literal("true"); true }
            'f' -> { literal("false"); false }
            else -> number()
        }
    }

    private fun literal(word: String) {
        if (!s.startsWith(word, i)) fail("bad word")
        i += word.length
    }

    private fun tagged(top: Boolean): Any? {
        i++ // [
        skip()
        if (s[i] != '"') fail("a tag is a string")
        val tag = string()
        skip()
        val result: Any? = when (tag) {
            "u" -> if (top) undefined else null
            "n" -> { comma(); skip(); string().toDouble() }
            "f" -> { comma(); skip(); callback(number().toInt()) }
            "p" -> { comma(); skip(); lists.getOrNull(number().toInt()) ?: error("Unknown packed list") }
            "a" -> { comma(); skip(); list() }
            "o" -> { comma(); skip(); map() }
            // 12.1.0 beta 4: ["r", json] is a value written with the plain JSON.stringify of the bridge (see shapeList in plugin-bridge.js)
            "r" -> { comma(); skip(); plain(0) }
            else -> error("Unknown QuickJS value")
        }
        skip()
        expect(']')
        return result
    }

    private fun comma() {
        skip()
        expect(',')
    }

    private fun list(): List<Any?> {
        expect('[')
        val out = ArrayList<Any?>()
        skip()
        if (s[i] == ']') { i++; return out }
        while (true) {
            skip()
            out.add(value(false))
            skip()
            val c = s[i++]
            if (c == ',') continue
            if (c == ']') return out
            fail("expected , or ]")
        }
    }

    private fun map(): Map<String, Any?> {
        expect('[')
        val out = LinkedHashMap<String, Any?>()
        skip()
        if (s[i] == ']') { i++; return out }
        while (true) {
            skip()
            expect('[')
            skip()
            if (s[i] != '"') fail("a key is a string")
            val key = string()
            comma()
            skip()
            out[key] = value(false)
            skip()
            expect(']')
            skip()
            val c = s[i++]
            if (c == ',') continue
            if (c == ']') return out
            fail("expected , or ]")
        }
    }

    private fun plain(depth: Int): Any? {
        if (depth > 64) fail("too deep")
        return when (s[i]) {
            '{' -> plainMap(depth)
            '[' -> plainList(depth)
            '"' -> string()
            'n' -> { literal("null"); null }
            't' -> { literal("true"); true }
            'f' -> { literal("false"); false }
            else -> number()
        }
    }

    private fun plainList(depth: Int): List<Any?> {
        i++ // [
        val out = ArrayList<Any?>()
        skip()
        if (s[i] == ']') { i++; return out }
        while (true) {
            skip()
            out.add(plain(depth + 1))
            skip()
            val c = s[i++]
            if (c == ',') continue
            if (c == ']') return out
            fail("expected , or ]")
        }
    }

    private fun plainMap(depth: Int): Map<String, Any?> {
        i++ // {
        val out = LinkedHashMap<String, Any?>()
        skip()
        if (s[i] == '}') { i++; return out }
        while (true) {
            skip()
            if (s[i] != '"') fail("a key is a string")
            val key = string()
            skip()
            expect(':')
            skip()
            out[key] = plain(depth + 1)
            skip()
            val c = s[i++]
            if (c == ',') continue
            if (c == '}') return out
            fail("expected , or }")
        }
    }

    private fun string(): String {
        i++ // the opening quote
        val start = i
        var h = 0
        while (true) {
            val c = s[i]
            if (c == '"') {
                val len = i - start
                i++
                return share(start, len, h)
            }
            if (c == '\\') return escaped(start)
            h = h * 31 + c.code
            i++
        }
    }

    private fun share(start: Int, len: Int, h: Int): String {
        if (len > 32) return s.substring(start, start + len)
        val slot = (h xor (h ushr 11)) and 1023
        val old = shared[slot]
        if (old != null && old.length == len && s.regionMatches(start, old, 0, len)) return old
        val made = s.substring(start, start + len)
        shared[slot] = made
        return made
    }

    private fun escaped(start: Int): String {
        val b = StringBuilder(i - start + 16)
        b.append(s, start, i)
        while (true) {
            val c = s[i++]
            when (c) {
                '"' -> return b.toString()
                '\\' -> {
                    when (val e = s[i++]) {
                        '"' -> b.append('"')
                        '\\' -> b.append('\\')
                        '/' -> b.append('/')
                        'b' -> b.append('\b')
                        'f' -> b.append('\u000C')
                        'n' -> b.append('\n')
                        'r' -> b.append('\r')
                        't' -> b.append('\t')
                        'u' -> {
                            var code = 0
                            for (k in 0 until 4) {
                                val d = Character.digit(s[i++], 16)
                                if (d < 0) fail("bad \\u escape")
                                code = code * 16 + d
                            }
                            b.append(code.toChar())
                        }
                        else -> fail("bad escape \\$e")
                    }
                }
                else -> b.append(c)
            }
        }
    }

    private fun number(): Double {
        val start = i
        var neg = false
        if (s[i] == '-') { neg = true; i++ }
        var mant = 0L
        var digits = 0
        var frac = 0
        var plain = true
        while (i < n) {
            val d = s[i] - '0'
            if (d < 0 || d > 9) break
            mant = mant * 10 + d
            digits++
            i++
        }
        if (i < n && s[i] == '.') {
            i++
            while (i < n) {
                val d = s[i] - '0'
                if (d < 0 || d > 9) break
                mant = mant * 10 + d
                digits++
                frac++
                i++
            }
        }
        if (i < n && (s[i] == 'e' || s[i] == 'E')) {
            plain = false
            i++
            if (i < n && (s[i] == '+' || s[i] == '-')) i++
            while (i < n && s[i] in '0'..'9') i++
        }
        if (digits == 0) fail("bad number")
        // up to 15 digits fit a double exactly, and one division by an exact power of ten is correctly rounded: the same value as toDouble()
        if (plain && digits <= 15) {
            val v = if (frac == 0) mant.toDouble() else mant.toDouble() / POW10[frac]
            return if (neg) -v else v
        }
        return s.substring(start, i).toDouble()
    }

    private companion object {
        val POW10 = doubleArrayOf(1.0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9, 1e10, 1e11, 1e12, 1e13, 1e14, 1e15)
    }
}
