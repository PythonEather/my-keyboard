package com.expressive.keyboard

/*
 * 12.2.0 beta 11, PocketLight Shaders: a material may name its own shader file (`"material": { "shader": "shaders/pulse.frag" }`).
 *
 * A shader file holds one function, and the engine puts it into its own fragment shader:
 *
 *     vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time)
 *
 * [base] is the colour the surface has before lighting (the object's colour times its picture), [world] and [normal] are the position and
 * the direction of the surface in the world, [uv] is the picture coordinate and [time] is `uTime`, in seconds (it starts again every hour).
 * The function returns the colour that is then lit: the lights, the sun shadow, the reflection, the emission and the fog stay the engine's.
 * An object with a shader is drawn on its own (never in an instanced group), and still casts a shadow like any other object.
 *
 * [build] makes the whole fragment shader text from the built-in one, so the lighting exists once. [check] reads the file text only (the
 * phone's driver is the real compiler). [explain] puts the line numbers of a driver's error text back to the lines of the shader file.
 *
 * 12.2.0 beta 12: [problems] gives the driver's error text as a list of lines for the shader editor, and [usesTime] says whether the shader
 * reads the time (a scene with such a shader is drawn every frame, so it moves).
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object ShaderHook {
    const val MAX_CHARS = 16_000
    const val SIGNATURE = "vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time)"

    /** The line of the built-in fragment shader the call is put in front of: the colour is known there and the alpha test follows. */
    private const val HOOK_LINE = "  if (base.a < uAlphaCut) discard;"
    private const val HOOK_CALL = "  base = shade(base, vWorld, vNormal, vUv, uTime);\n"

    private const val P = """(?:(?:lowp|mediump|highp)\s+)?"""
    private val SHADE = Regex(
        """\b${P}vec4\s+shade\s*\(\s*(?:in\s+)?${P}vec4\s+\w+\s*,\s*(?:in\s+)?${P}vec3\s+\w+\s*,\s*(?:in\s+)?${P}vec3\s+\w+\s*,\s*(?:in\s+)?${P}vec2\s+\w+\s*,\s*(?:in\s+)?${P}float\s+\w+\s*\)"""
    )
    private val COMMENTS = Regex("""/\*[\s\S]*?\*/|//[^\n]*""")
    private val VERSION = Regex("""#\s*version""")
    private val MAIN = Regex("""\bvoid\s+main\s*\(""")
    private val OWN_TIME = Regex("""\buniform\s+(?:(?:lowp|mediump|highp)\s+)?float\s+uTime\b""")
    private val HIGHP = Regex("""\bhighp\b""")
    private val DISCARD = Regex("""\bdiscard\b""")
    // 12.2.0 beta 16: the slow-shader warnings. They count words in the text, so they are rules of thumb and not a measurement.
    private val LOOP = Regex("""\b(?:for|while)\s*\(""")
    private val MATHS = Regex("""\b(?:sin|cos|tan|asin|acos|atan|pow|exp|exp2|log|log2|inversesqrt)\s*\(""")
    private val NOISE = Regex("""\b\w*[Nn]oise\w*\s*\(""")
    private val NOISE_DEFINITION = Regex("""\b(?:float|vec2|vec3|vec4)\s+\w*[Nn]oise\w*\s*\(""")
    private val PICTURE_READ = Regex("""\btexture2D(?:Lod)?\s*\(""")
    private val LOG_LINE = Regex("""(ERROR|WARNING): (\d+):(\d+):""")
    private val PROBLEM_LINE = Regex("""(ERROR|WARNING):\s*(\d+):(\d+):\s*(.*)""")
    private val UTIME = Regex("""\buTime\b""")
    /** Like [SHADE], with the name of the last argument (the time) in group 1. */
    private val SHADE_TIME = Regex(
        """\b${P}vec4\s+shade\s*\(\s*(?:in\s+)?${P}vec4\s+\w+\s*,\s*(?:in\s+)?${P}vec3\s+\w+\s*,\s*(?:in\s+)?${P}vec3\s+\w+\s*,\s*(?:in\s+)?${P}vec2\s+\w+\s*,\s*(?:in\s+)?${P}float\s+(\w+)\s*\)"""
    )

    /** A shader file name a material may use: a project path that ends in .frag or .glsl, with no way out of the project. Null when it is not one. */
    fun cleanPath(raw: String): String? {
        val p = raw.trim()
        if (p.isEmpty() || p.length > 120) return null
        if (p.startsWith("/") || p.contains("..") || p.contains("\\") || p.any { it.code < 32 }) return null
        val ext = p.substringAfterLast('.', "").lowercase()
        return if (ext == "frag" || ext == "glsl") p else null
    }

    class Report(val errors: List<String>, val warnings: List<String>) {
        val ok: Boolean get() = errors.isEmpty()

        /** The report as the MCP tool says it. */
        fun text(path: String): String {
            val sb = StringBuilder()
            if (ok) sb.append(path).append(": the text looks right.") else sb.append(path).append(": ").append(errors.size).append(if (errors.size == 1) " problem." else " problems.")
            for (e in errors) sb.append("\nProblem: ").append(e)
            for (w in warnings) sb.append("\nWarning: ").append(w)
            sb.append("\nThis is a check of the text only. The phone compiles the shader the first time a scene uses it; a compile error then shows in the Log tab with the line of this file.")
            return sb.toString()
        }
    }

    /** Reads the text of a shader file: the things that are certainly wrong are errors, the things that cost time on a cheap phone are warnings. */
    fun check(code: String): Report {
        val errors = ArrayList<String>()
        val warnings = ArrayList<String>()
        if (code.isBlank()) { errors += "The shader file is empty."; return Report(errors, warnings) }
        if (code.length > MAX_CHARS) errors += "The shader is ${code.length} characters long; the limit is $MAX_CHARS."
        val plain = COMMENTS.replace(code, " ")
        if (VERSION.containsMatchIn(plain)) errors += "Remove #version: the engine writes the header of the shader."
        if (MAIN.containsMatchIn(plain)) errors += "Remove main(): the engine has its own main. Write the function shade instead."
        if (!SHADE.containsMatchIn(plain)) errors += "The file must define: $SIGNATURE"
        if (OWN_TIME.containsMatchIn(plain)) errors += "Remove your own uTime: the engine declares it (it is also the last argument of shade)."
        var depth = 0
        for (c in plain) {
            if (c == '{') depth++ else if (c == '}') depth--
            if (depth < 0) break
        }
        if (depth != 0) errors += "The braces { } do not match."
        if (HIGHP.containsMatchIn(plain)) warnings += "highp costs time on the Redmi 9C. Use mediump where the numbers are small."
        if (DISCARD.containsMatchIn(plain)) warnings += "discard costs time on the Redmi 9C, because the phone cannot skip the pixels behind it early. Use alphaCut in the material when you can."
        if (LOOP.containsMatchIn(plain)) warnings += "A loop runs again for every pixel and can be slow on the Redmi 9C. Keep it very short."
        if (NOISE.findAll(plain).count() > NOISE_DEFINITION.findAll(plain).count()) warnings += "Noise is slow for a Redmi 9C when the object fills much of the screen. A noise picture is cheaper."
        if (MATHS.findAll(plain).count() >= 2) warnings += "Several sin, cos, pow or similar calls run for every pixel and can be slow on the Redmi 9C."
        if (PICTURE_READ.findAll(plain).count() >= 2) warnings += "Each texture2D call reads a picture again for every pixel. Use as few as you can on the Redmi 9C."
        return Report(errors, warnings)
    }

    /**
     * 12.2.0 beta 12: one thing the phone or the text check found. [line] is a line of the shader file, or null when the thing has no line
     * (or lies in the engine's own part, which the text then says).
     */
    class Problem(val line: Int?, val text: String, val warning: Boolean = false)

    /** The driver's error text as a list, one entry for each line of it, with its line numbers moved to the lines of the shader file (like [explain]). */
    fun problems(log: String, offset: Int): List<Problem> {
        val out = ArrayList<Problem>()
        for (raw in log.trim().lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val m = PROBLEM_LINE.find(line)
            if (m == null) { out += Problem(null, line); continue }
            val warn = m.groupValues[1] == "WARNING"
            val driverLine = m.groupValues[3].toIntOrNull() ?: 0
            val msg = m.groupValues[4].trim()
            val n = driverLine - offset
            out += if (n >= 1) Problem(n, msg, warn) else Problem(null, "(the engine's own part, line $driverLine) $msg", warn)
        }
        return out
    }

    /** True when the shader reads the time: the last argument of shade is used in the text, or uTime is. A scene with such a shader is drawn every frame. */
    fun usesTime(code: String): Boolean {
        val plain = COMMENTS.replace(code, " ")
        if (UTIME.containsMatchIn(plain)) return true
        val name = SHADE_TIME.find(plain)?.groupValues?.get(1) ?: return false
        return Regex("""\b$name\b""").findAll(plain).count() > 1
    }

    class Built(val text: String, /** Subtract this from a line number of the driver's error text to get the line of the shader file. */ val offset: Int)

    /** The fragment shader of the object: the built-in one with the shader file put before `main` and one call to it after the colour is made. */
    fun build(code: String, fastShadow: Boolean): Built {
        val src = Scene3dShaders.frag(fastShadow, false)
        val at = src.indexOf("void main() {")
        if (at < 0) throw IllegalStateException("the built-in fragment shader has no main")
        val head = src.substring(0, at).replace("#define MAXL 8", "#define MAXL 8\nuniform float uTime;")
        val body = src.substring(at)
        if (!body.contains(HOOK_LINE)) throw IllegalStateException("the built-in fragment shader has no place for the shade call")
        val hooked = body.replace(HOOK_LINE, HOOK_CALL + HOOK_LINE)
        val text = head + "// ---- shader file ----\n" + code.trimEnd() + "\n// ---- end of shader file ----\n" + hooked
        return Built(text, head.count { it == '\n' } + 1)
    }

    /** The driver's error text with its line numbers moved to the lines of the shader file (a line in the engine's own part says so). */
    fun explain(log: String, offset: Int): String {
        val t = log.trim()
        if (t.isEmpty()) return ""
        return t.lines().filter { it.isNotBlank() }.joinToString("; ") { line ->
            LOG_LINE.replace(line) { m ->
                val n = m.groupValues[3].toInt() - offset
                if (n >= 1) m.groupValues[1] + " line " + n + ":" else m.groupValues[1] + " (the engine's own part, line " + m.groupValues[3] + "):"
            }
        }
    }
}
