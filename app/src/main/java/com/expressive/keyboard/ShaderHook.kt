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
 * 12.2.0 beta 75: solid objects that share a model, a picture and a shader file are drawn together in instanced groups (the file is also built in OpenGL ES 3.00 words, see
 * Scene3dShaders.instFromPlain); a see-through object, or one whose file has no instanced version on the phone, is drawn on its own. Either way it casts a shadow like any other object.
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
    /** 12.3.0 beta 51: the name of the engine's own reflection-picture shader. [cleanPath] refuses it, so no project file can have it. */
    const val ENV_BUILTIN = "kb:env-reflect"
    /** The line `// kb: ownreflect`: the file does the reflection itself, so the built-in sky and ground reflection is not added on top. */
    private val OWN_REFLECT = Regex("""(?m)^\s*//\s*kb:\s*ownreflect\b""")
    const val SIGNATURE = "vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time)"

    /**
     * The lines of the built-in fragment shader the call is put in front of: the colour is known there and the alpha test follows.
     * 12.2.0 beta 94: the alpha test is inside `#ifdef KB_CUTOUT` (only the cutout variant has it), so the hook is the WHOLE block. In front of the
     * `if` alone the call would sit inside the #ifdef and shade() would only run on cutouts.
     */
    private const val HOOK_LINE = "#ifdef KB_CUTOUT\n  if (base.a < uAlphaCut) discard;\n#endif"
    private const val HOOK_CALL = "  base = shade(base, vWorld, vNormal, vUv, uTime);\n"

    // 12.2.0 beta 75: two more optional functions, so a shader file can change how a light is added up (Toon bands, PBR-lite) and how the lit colour is finished
    const val SIGNATURE_LIGHT = "vec3 shadeLight(vec3 base, vec3 normal, vec3 view, vec3 light, vec3 lightColor, float atten)"
    const val SIGNATURE_FINISH = "vec3 shadeFinish(vec3 base, vec3 lit, vec3 normal, vec3 view, float time)"
    /** The line of the built-in fragment shader the shadeFinish call is put in front of: the lit colour is known there, the reflection and fog follow. */
    private const val FINISH_LINE = "  if (uReflect > 0.0 && uUnlit < 0.5) {"
    private const val FINISH_CALL = "  if (uUnlit < 0.5) col = shadeFinish(base.rgb, col, N, V, uTime);\n"
    /** The built-in sum of one light (diffuse, then a Blinn-Phong highlight). With shadeLight the shader file gives the light's whole colour instead. */
    private val LIGHT_BLOCK = Regex(
        """float nl = max\(dot\(N, L\), 0\.0\);\s*lit \+= uLightCol\[i\]\.rgb \* \(nl \* att\);\s*if \(nl > 0\.0\) \{\s*vec3 H = normalize\(L \+ V\);\s*spec \+= [^\n]*\n\s*\}"""
    )
    /** 12.2.0 beta 75: the line `// kb: normalmap` in a shader file asks the engine to bend the normal with the material's `normalMap` picture before any light is added. */
    private val NORMAL_DIRECTIVE = Regex("""(?m)^\s*//\s*kb:\s*normalmap\b""")
    /** 12.2.0 beta 87: the line `// kb: orm` asks for the packed picture (red ambient occlusion, green roughness, blue metallic); the words below do the same. */
    private val ORM_DIRECTIVE = Regex("""(?m)^\s*//\s*kb:\s*orm\b""")
    private val ORM_WORDS = Regex("""\b(?:kbRough|kbMetal|kbAo|uOrmMap|uHasOrmMap)\b""")
    /** 12.2.0 beta 87: the line `// kb: emissive` asks for the glow picture (kbEmissive()). */
    private val EMISSIVE_DIRECTIVE = Regex("""(?m)^\s*//\s*kb:\s*emissive\b""")
    private val EMISSIVE_WORDS = Regex("""\b(?:kbEmissive|uEmissiveMap|uHasEmissiveMap)\b""")
    /** The environment picture is declared by the engine when the file uses one of these words. */
    private val ENV_WORDS = Regex("""\b(?:uEnvMap|uHasEnvMap|uEnvCube|uHasEnvCube|kbEnv)\b""")
    private val OWN_PICTURES = Regex("""\buniform\s+(?:(?:lowp|mediump|highp)\s+)?(?:sampler2D|samplerCube|float)\s+(?:uNormalMap|uHasNormalMap|uEnvMap|uHasEnvMap|uEnvCube|uHasEnvCube|uOrmMap|uHasOrmMap|uEmissiveMap|uHasEmissiveMap)\b""")
    private const val NORMAL_LINE = "  if (!gl_FrontFacing) N = -N;\n"
    /** 12.2.0 beta 94: in the 16 bit text ([Scene3dShaders.FRAG_MP]) the normal is made in `Nh` and `N` is declared on the next line, so the picture reads go after that line. */
    private const val NORMAL_LINE_MP = "  mediump vec3 N = Nh;\n"
    private const val NORMAL_CALL = "  if (uHasNormalMap > 0.5) N = kbNormalMap(N, vWorld, vUv);\n"
    /** 12.2.0 beta 87: the packed picture is read once per pixel, before any light; without one every number stays as the file wrote it (all three read 1). */
    private const val ORM_CALL = "  if (uHasOrmMap > 0.5) kbOrmV = texture2D(uOrmMap, vUv).rgb;\n"
    private const val EMISSIVE_CALL = "  if (uHasEmissiveMap > 0.5) kbEmissiveV = texture2D(uEmissiveMap, vUv).rgb;\n"
    /**
     * kbAo(): the red of the packed picture (1 without one). kbRough(x) and kbMetal(x): x times the green and the blue of it, so the number a file
     * wrote stays the base and the picture scales it, as glTF does. kbEmissive(): the colour of the glow picture (black without one).
     */
    private const val ORM_HELPER = """vec3 kbOrmV = vec3(1.0);
float kbAo() { return kbOrmV.x; }
float kbRough(float f) { return clamp(f * kbOrmV.y, 0.0, 1.0); }
float kbMetal(float f) { return clamp(f * kbOrmV.z, 0.0, 1.0); }
"""
    private const val EMISSIVE_HELPER = """vec3 kbEmissiveV = vec3(0.0);
vec3 kbEmissive() { return kbEmissiveV; }
"""
    /** The cotangent frame from screen derivatives (no tangents in the models), after Christian Schüler's "Followup: Normal Mapping Without Precomputed Tangents". */
    private const val NORMAL_HELPER = """#ifdef GL_OES_standard_derivatives
vec3 kbNormalMap(vec3 N, vec3 world, vec2 uv) {
  vec3 t = texture2D(uNormalMap, uv).xyz * 2.0 - 1.0;
  vec3 dp1 = dFdx(world);
  vec3 dp2 = dFdy(world);
  vec2 du1 = dFdx(uv);
  vec2 du2 = dFdy(uv);
  vec3 dp2perp = cross(dp2, N);
  vec3 dp1perp = cross(N, dp1);
  vec3 T = dp2perp * du1.x + dp1perp * du2.x;
  vec3 B = dp2perp * du1.y + dp1perp * du2.y;
  float invmax = inversesqrt(max(max(dot(T, T), dot(B, B)), 0.00000001));
  return normalize(mat3(T * invmax, B * invmax, N) * t);
}
#else
vec3 kbNormalMap(vec3 N, vec3 world, vec2 uv) { return N; }
#endif
"""
    /**
     * kbEnv(direction, roughness): the environment picture blurred by roughness through its mip levels. A 6 : 1 or 4 : 3 picture is read as a cube map
     * (uEnvCube, texture unit 4; see GlCubeMap.kt), a 2 : 1 picture as the sky in one picture (uEnvMap, unit 3), and a material with no picture gets the scene's sky and ground gradient.
     */
    private const val ENV_HELPER = """vec3 kbEnv(vec3 dir, float rough) {
  if (uHasEnvCube > 0.5) return textureCube(uEnvCube, normalize(dir), rough * 6.0).rgb;
  if (uHasEnvMap < 0.5) return mix(uGround, uSky, smoothstep(-0.2, 0.4, dir.y));
  vec3 d = normalize(dir);
  // short forms of atan and asin (off by less than 0.002 radians)
  float ax = abs(d.x);
  float az = abs(d.z);
  float q = min(ax, az) / max(max(ax, az), 0.0001);
  float q2 = q * q;
  float lon = ((-0.0464965 * q2 + 0.1593142) * q2 - 0.3276228) * q2 * q + q;
  if (az > ax) lon = 1.5707963 - lon;
  if (d.x < 0.0) lon = 3.1415927 - lon;
  if (d.z < 0.0) lon = -lon;
  float ay = min(abs(d.y), 1.0);
  float lat = 1.5707963 - sqrt(1.0 - ay) * (1.5707288 + ay * (-0.2121144 + ay * (0.074261 - ay * 0.0187293)));
  if (d.y < 0.0) lat = -lat;
  vec2 e = vec2(lon * 0.15915494 + 0.5, 0.5 - lat * 0.31830989);
  return texture2D(uEnvMap, e, rough * 6.0).rgb;
}
"""
    /** 12.2.0 beta 94: the built-in sum of one light in the 16 bit text (the names are the ones [Scene3dShaders.FRAG_MP] uses). */
    private val LIGHT_BLOCK_MP = Regex(
        """mediump float nl = max\(dot\(N, Lm\), 0\.0\);\s*lit \+= lc \* \(nl \* am\);\s*if \(nl > 0\.0 && sp\.x > 0\.0\) \{\s*mediump vec3 H = normalize\(Lm \+ V\);\s*spec \+= [^\n]*\n\s*\}"""
    )
    private const val LIGHT_CALL = "spec += shadeLight(base.rgb, N, V, L, uLightCol[i].rgb, att);"
    private val SHADE_LIGHT = Regex(
        """\b${P}vec3\s+shadeLight\s*\(\s*(?:in\s+)?${P}vec3\s+\w+\s*,\s*(?:in\s+)?${P}vec3\s+\w+\s*,\s*(?:in\s+)?${P}vec3\s+\w+\s*,\s*(?:in\s+)?${P}vec3\s+\w+\s*,\s*(?:in\s+)?${P}vec3\s+\w+\s*,\s*(?:in\s+)?${P}float\s+\w+\s*\)"""
    )
    private val SHADE_FINISH = Regex(
        """\b${P}vec3\s+shadeFinish\s*\(\s*(?:in\s+)?${P}vec3\s+\w+\s*,\s*(?:in\s+)?${P}vec3\s+\w+\s*,\s*(?:in\s+)?${P}vec3\s+\w+\s*,\s*(?:in\s+)?${P}vec3\s+\w+\s*,\s*(?:in\s+)?${P}float\s+(\w+)\s*\)"""
    )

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
        if (!SHADE.containsMatchIn(plain) && !SHADE_LIGHT.containsMatchIn(plain) && !SHADE_FINISH.containsMatchIn(plain))
            errors += "The file must define: $SIGNATURE (and/or $SIGNATURE_LIGHT, and/or $SIGNATURE_FINISH)"
        if (OWN_PICTURES.containsMatchIn(plain)) errors += "Remove your own uNormalMap, uHasNormalMap, uEnvMap, uHasEnvMap, uEnvCube, uHasEnvCube, uOrmMap, uHasOrmMap, uEmissiveMap or uHasEmissiveMap: the engine declares them when the file asks for them (the line // kb: normalmap, // kb: orm or // kb: emissive, or the word kbEnv, kbRough, kbMetal, kbAo or kbEmissive)."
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
        for (rx in listOf(SHADE_TIME, SHADE_FINISH)) {
            val name = rx.find(plain)?.groupValues?.get(1) ?: continue
            if (Regex("""\b$name\b""").findAll(plain).count() > 1) return true
        }
        return false
    }

    class Built(val text: String, /** Subtract this from a line number of the driver's error text to get the line of the shader file. */ val offset: Int)

    /**
     * The fragment shader of the object: the built-in one with the shader file put before `main` and one call to it after the colour is made.
     * 12.2.0 beta 94: [mediump] builds it on the 16 bit text, like the built-in program (the file's own functions keep the precision they declare);
     * [cutout] is the variant that has the alpha test, for a surface with an alpha cut.
     */
    fun build(code: String, fastShadow: Boolean, mediump: Boolean = false, cutout: Boolean = false): Built {
        val src = Scene3dShaders.frag(fastShadow, mediump, cutout)
        val normalLine = if (mediump) NORMAL_LINE_MP else NORMAL_LINE
        val lightBlock = if (mediump) LIGHT_BLOCK_MP else LIGHT_BLOCK
        val at = src.indexOf("void main() {")
        if (at < 0) throw IllegalStateException("the built-in fragment shader has no main")
        val plainCode = COMMENTS.replace(code, " ")
        val wantsNormal = NORMAL_DIRECTIVE.containsMatchIn(code)
        val wantsEnv = ENV_WORDS.containsMatchIn(plainCode)
        val wantsOrm = ORM_DIRECTIVE.containsMatchIn(code) || ORM_WORDS.containsMatchIn(plainCode)
        val wantsEmissive = EMISSIVE_DIRECTIVE.containsMatchIn(code) || EMISSIVE_WORDS.containsMatchIn(plainCode)
        var uniforms = "\nuniform float uTime;"
        if (wantsNormal) uniforms += "\nuniform sampler2D uNormalMap;\nuniform float uHasNormalMap;"
        if (wantsOrm) uniforms += "\nuniform sampler2D uOrmMap;\nuniform float uHasOrmMap;"
        if (wantsEmissive) uniforms += "\nuniform sampler2D uEmissiveMap;\nuniform float uHasEmissiveMap;"
        if (wantsEnv) uniforms += "\nuniform sampler2D uEnvMap;\nuniform float uHasEnvMap;\nuniform samplerCube uEnvCube;\nuniform float uHasEnvCube;"
        val head = src.substring(0, at).replace("#define MAXL 8", "#define MAXL 8" + uniforms)
        val body = src.substring(at)
        if (!body.contains(HOOK_LINE)) throw IllegalStateException("the built-in fragment shader has no place for the shade call")
        val plain = plainCode
        var hooked = body
        val picks = (if (wantsNormal) NORMAL_CALL else "") + (if (wantsOrm) ORM_CALL else "") + (if (wantsEmissive) EMISSIVE_CALL else "")
        if (picks.isNotEmpty()) {
            if (!hooked.contains(normalLine)) throw IllegalStateException("the built-in fragment shader has no place for the picture reads")
            hooked = hooked.replace(normalLine, normalLine + picks)
        }
        // 12.2.0 beta 75: each function is called only when the file defines it, so a file with only shadeLight or shadeFinish compiles
        if (SHADE_LIGHT.containsMatchIn(plain)) {
            if (!lightBlock.containsMatchIn(hooked)) throw IllegalStateException("the built-in fragment shader has no place for the shadeLight call")
            hooked = lightBlock.replace(hooked) { LIGHT_CALL }
            // 12.3.0 beta 49: the file adds up its lights itself, so the World panel's lighting style does not touch them
            hooked = hooked.lines().filterNot { it.endsWith("// kb-style") }.joinToString("\n")
        }
        if (SHADE_FINISH.containsMatchIn(plain)) {
            if (!hooked.contains(FINISH_LINE)) throw IllegalStateException("the built-in fragment shader has no place for the shadeFinish call")
            hooked = hooked.replace(FINISH_LINE, FINISH_CALL + FINISH_LINE)
        }
        if (SHADE.containsMatchIn(plain)) hooked = hooked.replace(HOOK_LINE, HOOK_CALL + HOOK_LINE)
        // uReflect is never above 1, so this switches the built-in reflection off
        if (OWN_REFLECT.containsMatchIn(code)) hooked = hooked.replace(FINISH_LINE, "  if (uReflect > 2.0) {")
        // 12.2.0 beta 75: the derivatives extension has to come before any code; the helpers come after the engine's uniforms and before the file
        val pre = (if (wantsNormal) "#extension GL_OES_standard_derivatives : enable\n" else "") + head +
            (if (wantsNormal) NORMAL_HELPER else "") + (if (wantsEnv) ENV_HELPER else "") +
            (if (wantsOrm) ORM_HELPER else "") + (if (wantsEmissive) EMISSIVE_HELPER else "")
        val text = pre + "// ---- shader file ----\n" + code.trimEnd() + "\n// ---- end of shader file ----\n" + hooked
        return Built(text, pre.count { it == '\n' } + 1)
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
