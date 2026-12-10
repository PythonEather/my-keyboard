package com.expressive.keyboard

/*
 * Maps, entities and models as separate files of a plugin, instead of one script that builds the whole world.
 *
 *   maps/<name>.json      a map: where things stand (`objects`), plus an optional camera, lights, fog and ground
 *   entities/<name>.json  a thing that can be placed many times: its model, size, clip and any numbers the game wants
 *   models/<name>.glb     the model files themselves (.glb, .gltf, .obj)
 *
 * A map names entities (or models directly) and says where they stand. The plugin reads a map with `kb.loadMap(path)`,
 * and Plugin Studio draws the same file in its Scene tab, so a map can be checked without writing any code.
 * Nothing here is merged into one file: each map, entity and model is its own file, so one of them can be changed,
 * replaced or loaded alone.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
object WorldFiles {
    const val MAP_FORMAT = "kb-map"
    const val ENTITY_FORMAT = "kb-entity"

    /** A map or entity file is text: at most this many characters. */
    const val MAX_FILE_CHARS = 4_000_000

    /** The most objects one map file may hold. The Studio preview draws the first SceneParser.limit() of them. */
    const val MAX_OBJECTS = 100_000

    private val PATH = Regex("[A-Za-z0-9_./-]{1,120}")
    private val NAME = Regex("[A-Za-z0-9_-]{1,40}")

    fun isMapPath(p: String) = p.startsWith("maps/") && p.endsWith(".json")
    fun isEntityPath(p: String) = p.startsWith("entities/") && p.endsWith(".json")
    fun isWorldPath(p: String) = isMapPath(p) || isEntityPath(p)

    /** A file path inside the plugin: letters, digits, `_ . / -`, no `..`, no leading slash. Null if it is not one. */
    fun cleanPath(raw: String): String? {
        val p = raw.replace('\\', '/').trimStart('/')
        if (!PATH.matches(p) || p.contains("..") || p.contains("//") || p.endsWith("/")) return null
        return p
    }

    /** `"villager"` → `entities/villager.json`; a path that already has a folder or `.json` is kept. */
    fun entityPath(ref: String): String? {
        val r = ref.trim()
        if (r.isEmpty()) return null
        val p = if (r.contains('/') || r.endsWith(".json")) r else "entities/$r.json"
        return cleanPath(if (p.endsWith(".json")) p else "$p.json")
    }

    private fun baseName(path: String) = path.substringAfterLast('/').removeSuffix(".json")

    // ------------------------------------------------------------------------------------------------ parsed files

    /** One thing standing on a map, as the file says it (the entity is not looked up yet). */
    class Obj(
        val id: String,
        val model: String?,
        val entity: String?,
        val pos: FloatArray,
        val rot: FloatArray,
        val scale: FloatArray,
        val anim: Any?,
        /** Every other key of the object, handed to the plugin untouched (health, dialog, loot …). */
        val data: Map<String, Any?>
    )

    class MapFile(
        val path: String,
        val name: String,
        /** Ground size in metres (x, z), if the map has one. */
        val size: FloatArray?,
        /** Ground colour r, g, b, a in 0..1. */
        val ground: FloatArray?,
        val camera: Map<*, *>?,
        val ambient: Any?,
        val fog: Any?,
        val lights: List<Any?>,
        val objects: List<Obj>,
        val problems: List<String>
    )

    class Entity(
        val path: String,
        val name: String,
        val model: String?,
        val scale: FloatArray,
        val anim: Any?,
        val data: Map<String, Any?>
    )

    private val OBJ_KEYS = setOf("id", "model", "entity", "pos", "rot", "scale", "anim")
    private val ENTITY_KEYS = setOf("format", "version", "name", "model", "scale", "anim")

    private fun vec3(v: Any?, fallback: FloatArray, spread: Boolean): FloatArray = SceneValues.vec3(v, fallback, spread)

    fun parseMap(path: String, text: String): MapFile {
        val problems = ArrayList<String>()
        val root = parseObject(path, text, problems)
        if (root == null) return MapFile(path, baseName(path), null, null, null, null, null, emptyList(), emptyList(), problems)
        (root["format"] as? String)?.let { if (it != MAP_FORMAT) problems += "$path: \"format\" is \"$it\", a map says \"$MAP_FORMAT\"" }
        // 12.1.0 beta 53: a map of a newer version is refused (nothing is read from it), the problem says which file
        if (!PocketLightContract.checkFileVersion(path, root["version"], problems)) {
            return MapFile(path, baseName(path), null, null, null, null, null, emptyList(), emptyList(), problems)
        }
        val name = (root["name"] as? String)?.take(60)?.takeIf { it.isNotBlank() } ?: baseName(path)
        val size = (root["size"] as? List<*>)?.takeIf { it.size >= 2 }?.let {
            floatArrayOf(SceneValues.num(it[0], 0f).coerceIn(1f, 100_000f), SceneValues.num(it[1], 0f).coerceIn(1f, 100_000f))
        }
        val ground = if (root.containsKey("ground")) {
            val g = root["ground"]
            SceneValues.color(if (g is Map<*, *>) g["color"] else g, floatArrayOf(0.25f, 0.45f, 0.22f, 1f))
        } else null
        val objs = ArrayList<Obj>()
        val seen = HashSet<String>()
        val list = root["objects"]
        if (list != null && list !is List<*>) problems += "$path: \"objects\" must be a list"
        (list as? List<*>)?.forEachIndexed { i, v ->
            if (objs.size >= MAX_OBJECTS) { if (objs.size == MAX_OBJECTS) problems += "$path: more than $MAX_OBJECTS objects, the rest is ignored"; return@forEachIndexed }
            val m = v as? Map<*, *>
            if (m == null) { problems += "$path: object ${i + 1} is not an object"; return@forEachIndexed }
            val model = (m["model"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            val entity = (m["entity"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            if (model == null && entity == null) { problems += "$path: object ${i + 1} needs a \"model\" or an \"entity\""; return@forEachIndexed }
            var id = (m["id"] as? String)?.take(40)?.takeIf { it.isNotBlank() } ?: "o${i + 1}"
            if (!seen.add(id)) {
                problems += "$path: id \"$id\" is used twice"
                id = "o${i + 1}"
                seen.add(id)
            }
            val data = LinkedHashMap<String, Any?>()
            for ((k, value) in m) if (k is String && k !in OBJ_KEYS) data[k] = value
            objs += Obj(
                id, model, entity,
                vec3(m["pos"], floatArrayOf(0f, 0f, 0f), false),
                vec3(m["rot"], floatArrayOf(0f, 0f, 0f), false),
                vec3(m["scale"], floatArrayOf(1f, 1f, 1f), true),
                m["anim"], data
            )
        }
        return MapFile(
            path, name, size, ground, root["camera"] as? Map<*, *>, root["ambient"], root["fog"],
            (root["lights"] as? List<*>)?.toList() ?: emptyList(), objs, problems
        )
    }

    fun parseEntity(path: String, text: String, problems: MutableList<String> = ArrayList()): Entity? {
        val root = parseObject(path, text, problems) ?: return null
        (root["format"] as? String)?.let { if (it != ENTITY_FORMAT) problems += "$path: \"format\" is \"$it\", an entity says \"$ENTITY_FORMAT\"" }
        if (!PocketLightContract.checkFileVersion(path, root["version"], problems)) return null
        val data = LinkedHashMap<String, Any?>()
        for ((k, v) in root) if (k is String && k !in ENTITY_KEYS) data[k] = v
        return Entity(
            path, (root["name"] as? String)?.take(60)?.takeIf { it.isNotBlank() } ?: baseName(path),
            (root["model"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
            vec3(root["scale"], floatArrayOf(1f, 1f, 1f), true), root["anim"], data
        )
    }

    private fun parseObject(path: String, text: String, problems: MutableList<String>): Map<*, *>? {
        if (text.length > MAX_FILE_CHARS) { problems += "$path: larger than $MAX_FILE_CHARS characters"; return null }
        val v = try { MiniJson.parse(text) } catch (e: Exception) { problems += "$path: ${e.message}"; return null }
        if (v !is Map<*, *>) { problems += "$path: the file must be a JSON object { … }"; return null }
        return v
    }

    /** Problems a file has, for the Studio file list. Empty for a file that is not a map, an entity or a scene file. */
    fun check(path: String, text: String): List<String> = when {
        isMapPath(path) -> parseMap(path, text).problems
        isEntityPath(path) -> ArrayList<String>().also { parseEntity(path, text, it) }
        SceneFile.isScenePath(path) -> SceneFile.check(path, text)
        Terrain.isTerrainPath(path) -> Terrain.check(path, text)
        else -> emptyList()
    }

    // ------------------------------------------------------------------------------------------------ resolved map

    /** An object with its entity looked up: always has a model. */
    class Placed(
        val id: String,
        val model: String,
        val entity: String?,
        val pos: FloatArray,
        val rot: FloatArray,
        val scale: FloatArray,
        val anim: Any?,
        val data: Map<String, Any?>
    )

    class Resolved(val map: MapFile, val objects: List<Placed>, val problems: List<String>)

    /** Looks up every entity a map names (each file is read once). Missing entities are reported and their objects are left out. */
    fun resolve(map: MapFile, readText: (String) -> String?): Resolved {
        val problems = ArrayList(map.problems)
        val cache = HashMap<String, Entity?>()
        val placed = ArrayList<Placed>()
        for (o in map.objects) {
            var model = o.model
            var scale = o.scale
            var anim = o.anim
            var data = o.data
            if (o.entity != null) {
                val path = entityPath(o.entity)
                if (path == null) { problems += "${map.path}: object \"${o.id}\": \"${o.entity}\" is not a valid entity name"; continue }
                val e = cache.getOrPut(path) {
                    val text = readText(path)
                    if (text == null) { problems += "${map.path}: entity file \"$path\" is missing"; null } else parseEntity(path, text, problems)
                } ?: continue
                if (model == null) model = e.model
                scale = floatArrayOf(e.scale[0] * o.scale[0], e.scale[1] * o.scale[1], e.scale[2] * o.scale[2])
                if (anim == null) anim = e.anim
                if (e.data.isNotEmpty()) data = LinkedHashMap(e.data).also { it.putAll(o.data) }
            }
            if (model == null) { problems += "${map.path}: object \"${o.id}\" has no model (the entity \"${o.entity}\" does not name one)"; continue }
            placed += Placed(o.id, model, o.entity, o.pos, o.rot, scale, anim, data)
        }
        return Resolved(map, placed, problems)
    }

    private fun list(v: FloatArray, n: Int = v.size): List<Double> = List(n) { v[it].toDouble() }

    /** What `kb.loadMap(path)` hands to the plugin: plain tables and numbers. */
    fun toScript(r: Resolved): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        m["name"] = r.map.name
        m["path"] = r.map.path
        r.map.size?.let { m["size"] = list(it) }
        r.map.ground?.let { m["ground"] = list(it) }
        r.map.camera?.let { m["camera"] = it }
        r.map.lights.takeIf { it.isNotEmpty() }?.let { m["lights"] = it }
        r.map.ambient?.let { m["ambient"] = it }
        r.map.fog?.let { m["fog"] = it }
        m["objects"] = r.objects.map { o ->
            val t = LinkedHashMap<String, Any?>()
            t["id"] = o.id
            t["model"] = o.model
            o.entity?.let { t["entity"] = it }
            t["pos"] = list(o.pos); t["rot"] = list(o.rot); t["scale"] = list(o.scale)
            o.anim?.let { t["anim"] = it }
            t["data"] = o.data
            t
        }
        m["problems"] = r.problems
        return m
    }

    fun entityToScript(e: Entity): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        m["name"] = e.name
        m["path"] = e.path
        e.model?.let { m["model"] = it }
        m["scale"] = list(e.scale)
        e.anim?.let { m["anim"] = it }
        m["data"] = e.data
        return m
    }

    // ------------------------------------------------------------------------------------------------ moving map objects (beta 68)

    /** What the Studio changed on one object of a map; a null field stays as the file has it. */
    class Move(val pos: FloatArray? = null, val rot: FloatArray? = null, val scale: FloatArray? = null) {
        fun then(n: Move) = Move(n.pos ?: pos, n.rot ?: rot, n.scale ?: scale)
    }

    private fun differs(a: FloatArray, b: FloatArray) = (0 until 3).any { Math.abs(a[it] - b[it]) > 0.0001f }

    /** The objects of [resolved] (only the ids in [ids]) that now stand differently ([now] gives pos, rot, scale), with the changed fields. */
    fun moves(resolved: Resolved, ids: Set<String>, now: (String) -> Triple<FloatArray, FloatArray, FloatArray>?): Map<String, Move> {
        val out = LinkedHashMap<String, Move>()
        for (o in resolved.objects) {
            if (o.id !in ids) continue
            val (p, r, s) = now(o.id) ?: continue
            val m = Move(
                if (differs(p, o.pos)) p.copyOf(3) else null,
                if (differs(r, o.rot)) r.copyOf(3) else null,
                if (differs(s, o.scale)) s.copyOf(3) else null
            )
            if (m.pos != null || m.rot != null || m.scale != null) out[o.id] = m
        }
        return out
    }

    private fun rounded(v: FloatArray): List<Float> = List(3) { Math.round(v[it] * 10000f) / 10000f }

    /**
     * The map file text with [moves] written into its objects; every other field is kept. A size is written relative to the object's
     * entity, as the file means it. Null when the text is not a map that can be read.
     */
    fun applyMoves(path: String, text: String, moves: Map<String, Move>, readText: (String) -> String?): String? {
        val problems = ArrayList<String>()
        val root = parseObject(path, text.removePrefix("\uFEFF"), problems) ?: return null
        if (!PocketLightContract.checkFileVersion(path, root["version"], problems)) return null
        val list = root["objects"] as? List<*> ?: return null
        // the same ids as parseMap gives: "o<N>" for an object without one or with one used before
        val seen = HashSet<String>()
        val out = list.mapIndexed { i, v ->
            val m = v as? Map<*, *> ?: return@mapIndexed v
            val entity = (m["entity"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            if ((m["model"] as? String)?.trim().isNullOrEmpty() && entity == null) return@mapIndexed v
            var id = (m["id"] as? String)?.take(40)?.takeIf { it.isNotBlank() } ?: "o${i + 1}"
            if (!seen.add(id)) { id = "o${i + 1}"; seen.add(id) }
            val move = moves[id] ?: return@mapIndexed v
            val t = LinkedHashMap<Any?, Any?>(m)
            move.pos?.let { t["pos"] = rounded(it) }
            move.rot?.let { t["rot"] = rounded(it) }
            move.scale?.let { s ->
                val base = entity?.let { entityPath(it) }?.let { p -> readText(p)?.let { x -> parseEntity(p, x)?.scale } }
                t["scale"] = rounded(FloatArray(3) { k -> if (base != null && base[k] != 0f) s[k] / base[k] else s[k] })
            }
            t
        }
        val whole = LinkedHashMap<String, Any?>()
        for ((k, v) in root) if (k is String) whole[k] = if (k == "objects") out else v
        return SceneFile.toText(whole)
    }

    // ------------------------------------------------------------------------------------------------ Studio preview

    class Preview(val scene: Map<String, Any?>, val notes: List<String>)

    /**
     * The scene the Studio viewport draws for a map: the same structure a plugin sends in `scene: { … }`.
     * The built-in scene holds at most SceneParser.MAX_OBJECTS objects and MAX_MODELS different models; what does not fit
     * is left out and said in [Preview.notes]. (The map file itself has no such limit.)
     */
    fun preview(r: Resolved): Preview {
        val notes = ArrayList<String>()
        val models = LinkedHashMap<String, Any?>()
        val names = HashMap<String, String>()
        val objects = ArrayList<Any?>()
        val map = r.map
        val maxObjects = SceneParser.limit()
        val half = if (map.size != null) maxOf(map.size[0], map.size[1]) / 2f else 20f
        if (map.size != null || map.ground != null) {
            val s = map.size ?: floatArrayOf(40f, 40f)
            val c = map.ground ?: floatArrayOf(0.25f, 0.45f, 0.22f, 1f)
            objects += mapOf(
                "id" to "ground", "model" to "plane", "pos" to listOf(0.0, 0.0, 0.0),
                "scale" to listOf(s[0].toDouble(), 1.0, s[1].toDouble()),
                "material" to mapOf("color" to listOf(c[0].toDouble(), c[1].toDouble(), c[2].toDouble()))
            )
        }
        var skippedModels = 0
        var skippedObjects = 0
        for (o in r.objects) {
            if (objects.size >= maxObjects) { skippedObjects++; continue }
            val ref: String
            if (o.model in Primitives.NAMES) ref = o.model
            else {
                val clean = cleanPath(o.model)
                if (clean == null) { notes += "model \"${o.model}\" is not a valid path"; continue }
                ref = names[clean] ?: run {
                    if (models.size >= SceneParser.MAX_MODELS) return@run ""
                    val n = "m${models.size}"
                    models[n] = clean
                    names[clean] = n
                    n
                }
                if (ref.isEmpty()) { skippedModels++; continue }
            }
            val t = LinkedHashMap<String, Any?>()
            t["id"] = o.id
            t["model"] = ref
            t["pos"] = list(o.pos); t["rot"] = list(o.rot); t["scale"] = list(o.scale)
            o.anim?.let { t["anim"] = it }
            objects += t
        }
        if (skippedObjects > 0) notes += "the preview draws the first $maxObjects objects; the file has ${r.objects.size}"
        if (skippedModels > 0) notes += "the preview draws at most ${SceneParser.MAX_MODELS} different models; objects with other models are left out"
        val scene = LinkedHashMap<String, Any?>()
        scene["models"] = models
        scene["objects"] = objects
        scene["camera"] = map.camera ?: mapOf(
            "pos" to listOf(0.0, (half * 0.6).toDouble(), (half * 1.1).toDouble()),
            "target" to listOf(0.0, 0.0, 0.0), "far" to (half * 6).toDouble().coerceAtLeast(200.0)
        )
        scene["lights"] = if (map.lights.isNotEmpty()) map.lights else listOf(mapOf("type" to "sun", "dir" to listOf(-0.4, -1.0, -0.3)))
        scene["ambient"] = map.ambient ?: listOf(0.35, 0.35, 0.4)
        map.fog?.let { scene["fog"] = it }
        return Preview(scene, notes + r.problems)
    }

    // ------------------------------------------------------------------------------------------------ new files

    fun safeName(raw: String): String? = raw.trim().takeIf { NAME.matches(it) }

    fun newMapText(name: String): String =
        "{\n  \"format\": \"$MAP_FORMAT\",\n  \"name\": \"$name\",\n  \"size\": [60, 60],\n  \"ground\": { \"color\": [0.25, 0.45, 0.22] },\n" +
            "  \"objects\": [\n    { \"id\": \"marker\", \"model\": \"cube\", \"pos\": [0, 0.5, 0] }\n  ]\n}\n"

    fun newEntityText(name: String): String =
        "{\n  \"format\": \"$ENTITY_FORMAT\",\n  \"name\": \"$name\",\n  \"model\": \"cube\",\n  \"scale\": 1\n}\n"
}
