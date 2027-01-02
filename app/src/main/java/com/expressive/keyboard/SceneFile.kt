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
 * 12.1.0 beta 66: a scene file may name a map (`"map": "maps/valley.json"`) and an object may name an entity (`"entity": "villager"`),
 * as docs/POCKETLIGHT.md section 5a says. [load] gives the scene with the map's objects added and the entities looked up; [Keep]
 * remembers which objects came from the map and which from an entity, so Save scene writes the link and the entity names back
 * instead of copying them into the file.
 *
 * 12.2.0 beta 6: a scene file may hold material slots: `"materials": { "brick": { "texture": "textures/brick.png", "color": [1, 1, 1] } }`
 * and an object may name one: `"material": "brick"`. [load] gives each such object the slot's material (plus a `slot` key, so
 * [SceneMaterial.slot] remembers the name) and [Keep] remembers the slots, so Save scene writes the name and the `materials` table back.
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

    /** The entity an object of the scene file names, and that entity's own size (the object's size is written relative to it). */
    class EntityRef(val name: String, val scale: FloatArray)

    /**
     * What [load] remembers of a file, so that writing it again keeps its links: the `map` link, the ids of the objects that came from
     * that map (they stay in the map file), the objects that name an entity, and the model names made up for the map and the entities.
     */
    class Keep(
        val mapLink: String?, val mapIds: Set<String>, val entityOf: Map<String, EntityRef>, val generated: Set<String>,
        /** beta 6: the material slots of the file (`materials`), by name. */
        val slots: Map<String, SceneMaterial> = emptyMap()
    ) {
        /** The same links with [extra] slots added; a slot of the same name is replaced. */
        fun withSlots(extra: Map<String, SceneMaterial>): Keep {
            if (extra.isEmpty()) return this
            val all = LinkedHashMap(slots)
            for ((k, v) in extra) all[k] = v
            return Keep(mapLink, mapIds, entityOf, generated, all)
        }
    }

    /** A loaded scene file: the scene fields (the map's objects added, entities looked up) and what is needed to write it back. */
    class Loaded(val scene: LinkedHashMap<String, Any?>, val keep: Keep)

    /**
     * The scene file as a map: [models] and what [state] holds now (camera, lights, fog, effects and every object).
     * [keep] (from [load]): the objects that came from the linked map are not written (they stay in the map file), an object that came
     * from an entity is written with its `entity` and its size relative to the entity's, and the `map` link is written again.
     */
    fun toMap(name: String, models: Map<String, SceneModelSpec>, state: SceneState, keep: Keep? = null): LinkedHashMap<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        m["format"] = FORMAT
        m["version"] = VERSION
        m["name"] = name
        keep?.mapLink?.let { m["map"] = it }
        val written = ArrayList<Map<String, Any?>>()
        val slots = keep?.slots ?: emptyMap()
        for (o in state.objects.values) {
            if (keep != null && o.id in keep.mapIds) continue
            val e = keep?.entityOf?.get(o.id)
            written += if (e != null) entityObj(o, e, slots) else obj(o, slots)
        }
        // a model name made up for a map or an entity is dropped again when no written object uses it
        val used = HashSet<String>()
        for (w in written) (w["model"] as? String)?.let { used += it }
        val kept = LinkedHashMap<String, SceneModelSpec>()
        for ((k, v) in models) if (keep == null || k !in keep.generated || k in used) kept[k] = v
        if (kept.isNotEmpty()) {
            val o = LinkedHashMap<String, Any?>()
            for ((k, v) in kept) o[k] = model(v)
            m["models"] = o
        }
        if (slots.isNotEmpty()) {
            val t = LinkedHashMap<String, Any?>()
            for ((k, v) in slots) t[k] = material(v) ?: LinkedHashMap<String, Any?>()
            m["materials"] = t
        }
        m["camera"] = camera(state.camera)
        m["ambient"] = state.ambient.take(3)
        val fog = state.fog
        if (fog != null) m["fog"] = fog.toMap()
        if (state.lights.isNotEmpty()) m["lights"] = state.lights.map { light(it) }
        render(state.render, m)
        m["objects"] = written
        return m
    }

    /** An object that names an entity: `entity` instead of `model`, and its size relative to the entity's (so a change of the entity shows). */
    private fun entityObj(o: SceneObject, e: EntityRef, slots: Map<String, SceneMaterial>): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        m["id"] = o.id
        m["entity"] = e.name
        o.parent?.let { m["parent"] = it }
        m["pos"] = o.pos.take(3)
        if (o.rot.any { it != 0f }) m["rot"] = o.rot.take(3)
        val rel = FloatArray(3) { if (e.scale[it] != 0f) o.scale[it] / e.scale[it] else o.scale[it] }
        if (rel.any { Math.abs(it - 1f) > 0.00001f }) m["scale"] = rel.map { Math.round(it * 10000f) / 10000f }
        if (!o.visible) m["visible"] = false
        materialOf(o.material, slots)?.let { m["material"] = it }
        val clip = o.anim.cur
        if (clip != null) m["anim"] = linkedMapOf<String, Any?>("clip" to clip.clip, "speed" to clip.speed, "loop" to clip.loop)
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
        } else if (r.quality.isNotEmpty()) m["shadows"] = false
        if (r.gi) m["gi"] = linkedMapOf<String, Any?>("sky" to r.sky, "ground" to r.ground)
        if (r.ao) m["ao"] = linkedMapOf<String, Any?>("strength" to r.aoStrength, "ground" to r.aoGround, "height" to r.aoHeight)
        if (r.skybox) m["skybox"] = linkedMapOf<String, Any?>("top" to r.skyTop, "horizon" to r.skyHorizon, "bottom" to r.skyBottom, "sun" to r.skySun)
        if (r.autoQuality) m["autoQuality"] = true
        if (r.cullingSet) m["culling"] = r.culling
        if (r.drawDistance > 0f) m["drawDistance"] = r.drawDistance
        if (r.motionBlur > 0f) m["motionBlur"] = r.motionBlur
        if (r.tonemap > 0) m["tonemap"] = r.tonemapName
        if (r.exposure != 1f) m["exposure"] = r.exposure
        if (r.lighting > 0) m["lighting"] = r.lightingName
        if (r.rim > 0f) m["rim"] = r.rim
        if (r.shadowFilter > 0) m["shadowFilter"] = r.shadowFilterName
        if (r.fogSun > 0f) m["fogSun"] = r.fogSun
        if (r.fogSky) m["fogSky"] = true
        if (r.timeOfDay >= 0f) m["timeOfDay"] = r.timeOfDay
        if (r.dropShadow > 0) m["dropShadows"] = r.dropShadowName
        if (r.dropShadowStrength != 0.5f) m["dropShadowStrength"] = r.dropShadowStrength
        if (r.shadowFloor != 0f) m["shadowFloor"] = r.shadowFloor
        if (r.contact > 0f) m["contactShading"] = r.contact
        if (r.edgeShine > 0f) m["edgeShine"] = r.edgeShine
        if (r.quality.isNotEmpty()) m["quality"] = r.quality
        if (r.bloom > 0) m["bloom"] = linkedMapOf<String, Any?>("level" to r.bloom, "strength" to r.bloomStrength, "threshold" to r.bloomThreshold)
        else if (r.quality.isNotEmpty()) m["bloom"] = false
        if (!r.lod) m["lod"] = false
        if (r.look != SceneLook()) m["look"] = r.look.toValue()
    }

    /** 12.3.0 beta 24: the fields of one object, for Copy in the editor. */
    internal fun fieldsOf(o: SceneObject): Map<String, Any?> = obj(o, emptyMap()).filterKeys { it != "id" }

    private fun obj(o: SceneObject, slots: Map<String, SceneMaterial>): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        m["id"] = o.id
        m["model"] = o.model
        o.parent?.let { m["parent"] = it }
        m["pos"] = o.pos.take(3)
        if (o.rot.any { it != 0f }) m["rot"] = o.rot.take(3)
        if (o.scale.any { it != 1f }) m["scale"] = o.scale.take(3)
        if (!o.visible) m["visible"] = false
        materialOf(o.material, slots)?.let { m["material"] = it }
        val clip = o.anim.cur
        if (clip != null) m["anim"] = linkedMapOf<String, Any?>("clip" to clip.clip, "speed" to clip.speed, "loop" to clip.loop)
        return m
    }

    /** What an object writes for its material: the name of its slot when the file has that slot, else its own values (or nothing). */
    private fun materialOf(x: SceneMaterial, slots: Map<String, SceneMaterial>): Any? {
        val name = x.slot
        if (name != null && name in slots) return name
        return material(x)
    }

    internal fun material(x: SceneMaterial): Map<String, Any?>? {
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
        x.scroll?.let { m["scroll"] = listOf(it[0], it[1]) }
        x.matcap?.let { m["matcap"] = it }
        x.dropShadow?.let { m["dropShadow"] = it }
        x.mirror?.let { m["mirror"] = it }
        x.shader?.let { m["shader"] = it }
        x.normalMap?.let { m["normalMap"] = it }
        x.envMap?.let { m["envMap"] = it }
        x.ormMap?.let { m["ormMap"] = it }
        x.emissiveMap?.let { m["emissiveMap"] = it }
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

    /** The JSON object of a scene file after the checks every reader makes (size, JSON, format, version); null when it cannot be used. */
    private fun root(path: String, text: String, problems: MutableList<String>): Map<*, *>? {
        if (text.length > WorldFiles.MAX_FILE_CHARS) { problems += "$path: larger than ${WorldFiles.MAX_FILE_CHARS} characters"; return null }
        val v = try { MiniJson.parse(text.removePrefix("\uFEFF")) } catch (e: Exception) { problems += "$path: ${e.message}"; return null }
        if (v !is Map<*, *>) { problems += "$path: the file must be a JSON object { … }"; return null }
        val format = v["format"]
        if (format != null && format != FORMAT) { problems += "$path: \"format\" is \"$format\", a scene file says \"$FORMAT\""; return null }
        if (!PocketLightContract.checkFileVersion(path, v["version"], problems)) return null
        check(path, v, problems)
        return v
    }

    private fun fields(v: Map<*, *>): LinkedHashMap<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for ((k, x) in v) {
            val key = k as? String ?: continue
            if (key == "format" || key == "version" || key == "name" || key == "map") continue
            out[key] = x
        }
        return out
    }

    /**
     * The scene fields of a file (what `scene:` of kb.overlay takes), or null when the file cannot be used: it is too long, is not JSON,
     * is another format, or has a newer version than this app reads. [problems] gets what is wrong, also for a file that is still read.
     * `format`, `version`, `name` and `map` are not scene fields and are left out. The `map` link and `entity` names are not followed
     * here (see [load]).
     */
    fun parse(path: String, text: String, problems: MutableList<String> = ArrayList()): LinkedHashMap<String, Any?>? =
        root(path, text, problems)?.let { fields(it) }

    /**
     * [parse] with the links followed: the objects of the file's `map` are added (after the file's own; an id the file already has stays
     * the file's), a ground plane is made when the map has a size or a ground colour, and an object with an `entity` and no `model` gets
     * its model, its size (the entity's times its own) and its animation from the entity file. [readText] gives the text of a file of
     * the plugin, or null. A missing map or entity is a problem; the rest of the file still loads.
     */
    fun load(path: String, text: String, readText: (String) -> String?, problems: MutableList<String> = ArrayList()): Loaded? {
        val root = root(path, text, problems) ?: return null
        val scene = fields(root)
        // beta 6: the material slots are read here and leave the scene fields (the engine does not know the `materials` field)
        val slotMaps = LinkedHashMap<String, Map<*, *>>()
        val slots = LinkedHashMap<String, SceneMaterial>()
        (scene["materials"] as? Map<*, *>)?.forEach { (k, v) ->
            if (k is String && v is Map<*, *>) { slotMaps[k] = v; slots[k] = SceneMaterial().also { it.apply(v) } }
        }
        scene.remove("materials")
        val models = LinkedHashMap<String, Any?>()
        (scene["models"] as? Map<*, *>)?.forEach { (k, v) -> if (k is String) models[k] = v }
        val generated = LinkedHashSet<String>()
        val objects = ArrayList<Any?>((scene["objects"] as? List<*>) ?: emptyList<Any?>())
        val entityOf = LinkedHashMap<String, EntityRef>()
        val mapIds = LinkedHashSet<String>()
        val entities = HashMap<String, WorldFiles.Entity?>()

        fun entity(ref: String, where: String): WorldFiles.Entity? {
            val ep = WorldFiles.entityPath(ref)
            if (ep == null) { problems += "$where: \"$ref\" is not a valid entity name"; return null }
            return entities.getOrPut(ep) {
                val t = readText(ep)
                if (t == null) { problems += "$where: entity file \"$ep\" is missing"; null } else WorldFiles.parseEntity(ep, t, problems)
            }
        }

        /** The name this scene knows a model file or built-in shape by: an existing plain entry for it, or a new `m<N>`. */
        fun modelName(src: String): String? {
            if (src in Primitives.NAMES) return src
            for ((k, v) in models) if (v == src) return k
            var n = models.size
            while (models.containsKey("m$n")) n++
            models["m$n"] = src
            generated += "m$n"
            return "m$n"
        }

        // the file's own objects that name an entity
        for (i in objects.indices) {
            val o = objects[i] as? Map<*, *> ?: continue
            val ref = (o["entity"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val id = (o["id"] as? String)?.takeIf { it.isNotBlank() } ?: "e${i + 1}"
            val e = entity(ref, "$path: object \"$id\"")
            if (e == null) { objects[i] = null; continue }
            val own = o["model"] as? String
            val src = own ?: e.model
            if (src == null) { problems += "$path: object \"$id\" has no model (the entity \"$ref\" does not name one)"; objects[i] = null; continue }
            val name = if (own != null) own else modelName(src)
            if (name == null) { problems += "$path: no name could be made for the model of object \"$id\"; it is left out"; objects[i] = null; continue }
            val sc = SceneValues.vec3(o["scale"], floatArrayOf(1f, 1f, 1f), true)
            val t = LinkedHashMap<String, Any?>()
            for ((k, v) in o) if (k is String && k != "entity") t[k] = v
            t["id"] = id
            t["model"] = name
            t["scale"] = listOf(e.scale[0] * sc[0], e.scale[1] * sc[1], e.scale[2] * sc[2])
            if (t["anim"] == null && e.anim != null) t["anim"] = e.anim
            objects[i] = t
            entityOf[id] = EntityRef(ref, e.scale)
        }

        // the objects of the linked map
        val link = (root["map"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        var keptLink: String? = null
        if (link != null) {
            val mp = WorldFiles.cleanPath(link)
            // a link that is not a map path was already reported by the checks of every reader; it is written back as it was
            if (mp != null && WorldFiles.isMapPath(mp)) {
                keptLink = mp
                val mt = readText(mp)
                if (mt == null) problems += "$path: the map file \"$mp\" is missing"
                else {
                    val resolved = WorldFiles.resolve(WorldFiles.parseMap(mp, mt), readText)
                    problems += resolved.problems
                    val taken = HashSet<String>()
                    for (o in objects) ((o as? Map<*, *>)?.get("id") as? String)?.let { taken += it }
                    val map = resolved.map
                    if ((map.size != null || map.ground != null) && "ground" !in taken) {
                        val sz = map.size ?: floatArrayOf(40f, 40f)
                        val c = map.ground ?: floatArrayOf(0.25f, 0.45f, 0.22f, 1f)
                        objects += linkedMapOf<String, Any?>(
                            "id" to "ground", "model" to "plane", "pos" to listOf(0f, 0f, 0f), "scale" to listOf(sz[0], 1f, sz[1]),
                            "material" to linkedMapOf<String, Any?>("color" to listOf(c[0], c[1], c[2]))
                        )
                        mapIds += "ground"; taken += "ground"
                    }
                    var clashes = 0
                    var noRoom = 0
                    for (p in resolved.objects) {
                        if (p.id in taken) { clashes++; continue }
                        val name = modelName(p.model)
                        if (name == null) { noRoom++; continue }
                        val t = LinkedHashMap<String, Any?>()
                        t["id"] = p.id
                        t["model"] = name
                        t["pos"] = p.pos.toList()
                        t["rot"] = p.rot.toList()
                        t["scale"] = p.scale.toList()
                        p.anim?.let { t["anim"] = it }
                        objects += t
                        mapIds += p.id; taken += p.id
                    }
                    if (clashes > 0) problems += "$path: $clashes object(s) of \"$mp\" have an id the scene file already uses and are left out"
                    if (noRoom > 0) problems += "$path: no name could be made for the model of $noRoom object(s) of \"$mp\"; they are left out"
                }
            }
        }
        // beta 6: an object that names a material slot gets that slot's values, and the name in a `slot` key
        val kept = objects.filterNotNull().map { o ->
            val om = o as? Map<*, *> ?: return@map o
            val name = om["material"] as? String ?: return@map o
            val id = (om["id"] as? String) ?: "?"
            val t = LinkedHashMap<String, Any?>()
            for ((k, v) in om) if (k is String && k != "material") t[k] = v
            val slot = slotMaps[name]
            if (slot == null) problems += "$path: object \"$id\" uses the material slot \"$name\", which \"materials\" does not list"
            else {
                val m = LinkedHashMap<String, Any?>()
                for ((k, v) in slot) if (k is String && k != "slot") m[k] = v
                m["slot"] = name
                t["material"] = m
            }
            t
        }
        if (models.isNotEmpty()) scene["models"] = models
        scene["objects"] = kept
        return Loaded(scene, Keep(keptLink ?: link, mapIds, entityOf, generated, slots))
    }

    /** What is wrong with a file, for the Studio file list. */
    fun check(path: String, text: String): List<String> = ArrayList<String>().also { parse(path, text, it) }

    private fun check(path: String, v: Map<*, *>, problems: MutableList<String>) {
        val models = (v["models"] as? Map<*, *>)?.keys?.mapNotNull { it?.toString() }?.toSet() ?: emptySet()
        val link = v["map"]
        if (link != null) {
            val mp = (link as? String)?.let { WorldFiles.cleanPath(it.trim()) }
            if (mp == null || !WorldFiles.isMapPath(mp)) problems += "$path: \"map\" must be a file like maps/valley.json"
        }
        // beta 6: material slots
        val mats = v["materials"]
        if (mats != null && mats !is Map<*, *>) problems += "$path: \"materials\" must be an object like { \"brick\": { \"texture\": \"textures/brick.png\" } }"
        val slotNames = HashSet<String>()
        (mats as? Map<*, *>)?.forEach { (k, x) ->
            if (x is Map<*, *>) slotNames += k.toString() else if (problems.size < MAX_PROBLEMS) problems += "$path: the material slot \"$k\" must be an object"
        }
        val objects = v["objects"]
        if (objects != null && objects !is List<*>) { problems += "$path: \"objects\" must be a list"; return }
        (objects as? List<*>)?.forEachIndexed { i, o ->
            if (problems.size >= MAX_PROBLEMS) return@forEachIndexed
            val m = o as? Map<*, *>
            if (m == null) { problems += "$path: object ${i + 1} is not an object"; return@forEachIndexed }
            val mat = m["material"]
            if (mat is String && mat !in slotNames) problems += "$path: object \"${m["id"] ?: (i + 1)}\" uses the material slot \"$mat\", which \"materials\" does not list"
            else if (mat != null && mat !is String && mat !is Map<*, *>) problems += "$path: the material of object \"${m["id"] ?: (i + 1)}\" must be a slot name or an object"
            val model = m["model"] as? String
            if (model == null) { if (m["entity"] == null) problems += "$path: object ${i + 1} needs a \"model\" or an \"entity\"" }
            else if (model !in models && model !in Primitives.NAMES) problems += "$path: object \"${m["id"] ?: (i + 1)}\" uses the model \"$model\", which \"models\" does not list"
        }
    }
}
