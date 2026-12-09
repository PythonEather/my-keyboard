package com.expressive.keyboard

/*
 * 12.1.0 beta 63, PocketLight Phase 4: the scene file (docs/POCKETLIGHT.md section 5a).
 *
 *   scenes/<name>.json     { "format": "kb-scene", "version": 1, "name": "House", "models": { … }, "camera": { … }, "ambient": [ … ],
 *                            "lights": [ … ], "fog": { … }, "objects": [ … ] }
 *
 * The fields are exactly the fields of `scene: { … }` in kb.overlay, so one description works in code and in a file. The Plugin Studio
 * saves the scene it shows into such a file and opens one without running the plugin. A plugin reads one with `kb.loadScene(path)` and
 * hands the result to kb.overlay as `scene`.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
object SceneFile {
    const val FORMAT = "kb-scene"
    const val VERSION = PocketLightContract.FILE_VERSION
    private const val MAX_PROBLEMS = 8

    fun isScenePath(p: String) = p.startsWith("scenes/") && p.endsWith(".json")

    fun nameOf(path: String): String = path.substringAfterLast('/').removeSuffix(".json")

    /** `scenes/<name>.json` for a wanted name, with characters a file name may not have turned into `_`, and a number added until the path is free. */
    fun freePath(wanted: String, taken: Collection<String>): String {
        val base = wanted.replace(Regex("[^A-Za-z0-9_-]"), "_").take(34).ifEmpty { "scene" }
        var path = "scenes/$base.json"
        var n = 2
        while (path in taken && n < 1000) { path = "scenes/$base$n.json"; n++ }
        return path
    }

    // ------------------------------------------------------------------------------------------------ writing

    /** The scene file as a map: [models] and what [state] holds now (camera, lights, fog, effects and every object). */
    fun toMap(name: String, models: Map<String, SceneModelSpec>, state: SceneState): LinkedHashMap<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        m["format"] = FORMAT
        m["version"] = VERSION
        m["name"] = name
        if (models.isNotEmpty()) {
            val o = LinkedHashMap<String, Any?>()
            for ((k, v) in models) o[k] = model(v)
            m["models"] = o
        }
        m["camera"] = camera(state.camera)
        m["ambient"] = state.ambient.take(3)
        val fog = state.fog
        if (fog != null) m["fog"] = linkedMapOf<String, Any?>("color" to fog.color.take(3), "density" to fog.density)
        if (state.lights.isNotEmpty()) m["lights"] = state.lights.map { light(it) }
        render(state.render, m)
        m["objects"] = state.objects.values.map { obj(it) }
        return m
    }

    private fun model(s: SceneModelSpec): Any {
        if (s.rotate == null && s.center == "none" && s.fit == 0f && s.scale == 1f && s.anims.isEmpty()) return s.src
        val o = LinkedHashMap<String, Any?>()
        o["src"] = s.src
        s.rotate?.let { o["rotate"] = it.take(3) }
        if (s.center != "none") o["center"] = s.center
        if (s.fit != 0f) o["fit"] = s.fit
        if (s.scale != 1f) o["scale"] = s.scale
        if (s.anims.isNotEmpty()) o["anims"] = s.anims
        return o
    }

    private fun camera(c: SceneCamera): Map<String, Any?> {
        val o = LinkedHashMap<String, Any?>()
        o["pos"] = c.pos.take(3)
        val t = c.target
        if (t != null) o["target"] = t.take(3) else { o["yaw"] = c.yaw; o["pitch"] = c.pitch }
        if (c.roll != 0f) o["roll"] = c.roll
        o["fov"] = c.fov
        o["near"] = c.near
        o["far"] = c.far
        return o
    }

    private fun light(l: SceneLight): Map<String, Any?> {
        val o = LinkedHashMap<String, Any?>()
        if (l.directional) {
            // stored as the direction toward the light; the file says the direction the light travels
            o["type"] = "directional"
            o["dir"] = listOf(0f - l.vector[0], 0f - l.vector[1], 0f - l.vector[2])
        } else {
            o["type"] = "point"
            o["pos"] = l.vector.take(3)
            if (l.range > 0f) o["range"] = l.range
        }
        // the colour already holds the intensity, so a colour above 1 is kept as it is
        o["color"] = l.color.take(3)
        return o
    }

    private fun render(r: SceneRender, m: MutableMap<String, Any?>) {
        if (r.shadows) {
            val s = linkedMapOf<String, Any?>("strength" to r.shadowStrength, "size" to r.shadowSize, "area" to r.shadowArea)
            if (r.shadowBaked) { s["baked"] = true; s["center"] = r.shadowCenter }
            m["shadows"] = s
        }
        if (r.gi) m["gi"] = linkedMapOf<String, Any?>("sky" to r.sky, "ground" to r.ground)
        if (r.ao) m["ao"] = linkedMapOf<String, Any?>("strength" to r.aoStrength, "ground" to r.aoGround, "height" to r.aoHeight)
        if (r.autoQuality) m["autoQuality"] = true
        if (r.cullingSet) m["culling"] = r.culling
        if (r.drawDistance > 0f) m["drawDistance"] = r.drawDistance
    }

    private fun obj(o: SceneObject): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        m["id"] = o.id
        m["model"] = o.model
        m["pos"] = o.pos.take(3)
        if (o.rot.any { it != 0f }) m["rot"] = o.rot.take(3)
        if (o.scale.any { it != 1f }) m["scale"] = o.scale.take(3)
        if (!o.visible) m["visible"] = false
        material(o.material)?.let { m["material"] = it }
        val clip = o.anim.cur
        if (clip != null) m["anim"] = linkedMapOf<String, Any?>("clip" to clip.clip, "speed" to clip.speed, "loop" to clip.loop)
        return m
    }

    private fun material(x: SceneMaterial): Map<String, Any?>? {
        val m = LinkedHashMap<String, Any?>()
        x.color?.let { m["color"] = rgba(it) }
        x.emissive?.let { m["emissive"] = rgba(it) }
        x.specular?.let { m["specular"] = it }
        x.shininess?.let { m["shininess"] = it }
        x.texture?.let { m["texture"] = it }
        x.unlit?.let { m["unlit"] = it }
        x.doubleSided?.let { m["doubleSided"] = it }
        x.alphaCut?.let { m["alphaCut"] = it }
        x.reflect?.let { m["reflect"] = it }
        x.mirror?.let { m["mirror"] = it }
        return if (m.isEmpty()) null else m
    }

    private fun rgba(c: FloatArray): List<Float> = if (c.size > 3 && c[3] != 1f) c.take(4) else c.take(3)

    /** The text of a file: one line for each top-level field, and one line for each object. */
    fun toText(m: Map<String, Any?>): String {
        val sb = StringBuilder("{\n")
        var first = true
        for ((k, v) in m) {
            if (!first) sb.append(",\n")
            first = false
            sb.append("  ").append(quote(k)).append(": ")
            if (v is List<*> && v.isNotEmpty() && v.all { it is Map<*, *> }) {
                sb.append("[\n")
                v.forEachIndexed { i, o ->
                    sb.append("    ")
                    inline(sb, o)
                    if (i < v.size - 1) sb.append(',')
                    sb.append('\n')
                }
                sb.append("  ]")
            } else inline(sb, v)
        }
        sb.append("\n}\n")
        return sb.toString()
    }

    private fun inline(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (v) "true" else "false")
            is String -> sb.append(quote(v))
            is Float -> sb.append(floatText(v))
            is Double -> sb.append(doubleText(v))
            is Number -> sb.append(v.toString())
            is Map<*, *> -> {
                sb.append("{ ")
                var first = true
                for ((k, x) in v) {
                    if (!first) sb.append(", ")
                    first = false
                    sb.append(quote(k.toString())).append(": ")
                    inline(sb, x)
                }
                sb.append(" }")
            }
            is List<*> -> {
                sb.append('[')
                v.forEachIndexed { i, x -> if (i > 0) sb.append(", "); inline(sb, x) }
                sb.append(']')
            }
            else -> sb.append(quote(v.toString()))
        }
    }

    private fun floatText(f: Float): String {
        if (!f.isFinite() || f == 0f) return "0"
        val s = f.toString()
        return if (s.endsWith(".0")) s.dropLast(2) else s
    }

    private fun doubleText(d: Double): String {
        if (!d.isFinite() || d == 0.0) return "0"
        val s = d.toString()
        return if (s.endsWith(".0")) s.dropLast(2) else s
    }

    private fun quote(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) {
            when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                c < ' ' -> sb.append("\\u%04x".format(c.code))
                else -> sb.append(c)
            }
        }
        return sb.append('"').toString()
    }

    // ------------------------------------------------------------------------------------------------ reading

    /**
     * The scene fields of a file (what `scene:` of kb.overlay takes), or null when the file cannot be used: it is too long, is not JSON,
     * is another format, or has a newer version than this app reads. [problems] gets what is wrong, also for a file that is still read.
     * `format`, `version`, `name` and `map` are not scene fields and are left out.
     */
    fun parse(path: String, text: String, problems: MutableList<String> = ArrayList()): LinkedHashMap<String, Any?>? {
        if (text.length > WorldFiles.MAX_FILE_CHARS) { problems += "$path: larger than ${WorldFiles.MAX_FILE_CHARS} characters"; return null }
        val v = try { MiniJson.parse(text.removePrefix("\uFEFF")) } catch (e: Exception) { problems += "$path: ${e.message}"; return null }
        if (v !is Map<*, *>) { problems += "$path: the file must be a JSON object { … }"; return null }
        val format = v["format"]
        if (format != null && format != FORMAT) { problems += "$path: \"format\" is \"$format\", a scene file says \"$FORMAT\""; return null }
        if (!PocketLightContract.checkFileVersion(path, v["version"], problems)) return null
        check(path, v, problems)
        val out = LinkedHashMap<String, Any?>()
        for ((k, x) in v) {
            val key = k as? String ?: continue
            if (key == "format" || key == "version" || key == "name" || key == "map") continue
            out[key] = x
        }
        return out
    }

    /** What is wrong with a file, for the Studio file list. */
    fun check(path: String, text: String): List<String> = ArrayList<String>().also { parse(path, text, it) }

    private fun check(path: String, v: Map<*, *>, problems: MutableList<String>) {
        val models = (v["models"] as? Map<*, *>)?.keys?.mapNotNull { it?.toString() }?.toSet() ?: emptySet()
        val objects = v["objects"]
        if (objects != null && objects !is List<*>) { problems += "$path: \"objects\" must be a list"; return }
        (objects as? List<*>)?.forEachIndexed { i, o ->
            if (problems.size >= MAX_PROBLEMS) return@forEachIndexed
            val m = o as? Map<*, *>
            if (m == null) { problems += "$path: object ${i + 1} is not an object"; return@forEachIndexed }
            val model = m["model"] as? String
            if (model == null) problems += "$path: object ${i + 1} needs a \"model\""
            else if (model !in models && model !in Primitives.NAMES) problems += "$path: object \"${m["id"] ?: (i + 1)}\" uses the model \"$model\", which \"models\" does not list"
        }
    }
}
