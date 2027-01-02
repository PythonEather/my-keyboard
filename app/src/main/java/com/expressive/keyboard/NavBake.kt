package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/*
 * 12.3.0 beta 43: navmeshes baked in the Studio and saved with the project, as nav/<scene>.json. The file holds the drawings (zones,
 * links, path points) apart from the bakes, so baking again keeps them. A game reads it with kb.nav.load and does not bake at start.
 * The Studio page, the MCP tools and the game all use this file. No Compose and no Android classes here.
 */
internal object NavBake {
    val UNITS = listOf("soldier", "tank")
    val ROLES = listOf("auto", "ground", "block", "ignore")
    val ZONES = listOf("block", "mud", "water", "road")
    val LINKS = listOf("jump", "ladder", "door")
    const val MAX_ZONE_CORNERS = 16
    const val MAX_ITEMS = 256

    fun zoneArea(kind: String): Int = when (kind) { "mud" -> 2; "water" -> 3; "road" -> 4; else -> 0 }
    fun linkArea(kind: String): Int = when (kind) { "ladder" -> 6; "door" -> 7; else -> 5 }
    fun linkName(area: Int): String = when (area) { 6 -> "ladder"; 7 -> "door"; else -> "jump" }

    data class Agent(
        val radius: Float, val height: Float, val climb: Float, val slope: Float, val cell: Float,
        val data: String = "", val polygons: Int = 0, val ms: Int = 0, val kb: Int = 0, val stale: Boolean = false
    ) {
        val baked: Boolean get() = data.isNotEmpty()
        fun config(): FloatArray = floatArrayOf(cell, minOf(0.25f, cell), radius, height, climb, slope, 64f, 4096f, 8f, 20f, 12f, 1.3f, 1f)
    }

    fun defaults(name: String): Agent =
        if (name == "tank") Agent(1.8f, 2.5f, 0.6f, 30f, 0.5f) else Agent(0.4f, 1.8f, 0.5f, 45f, 0.3f)

    /** [points] is x z of each corner, in order. */
    class Zone(val kind: String, val points: FloatArray)
    class Link(val kind: String, val from: FloatArray, val to: FloatArray, val twoWay: Boolean)

    class NavFile {
        var scene = ""
        val units = LinkedHashMap<String, Agent>()
        val roles = LinkedHashMap<String, String>()
        val zones = ArrayList<Zone>()
        val links = ArrayList<Link>()
        /** Path tool: waypoints (x y z) and the pairs of them that are joined. */
        val points = ArrayList<FloatArray>()
        val joins = ArrayList<IntArray>()
        var mud = 3f
        var water = 5f
        var road = 0.5f

        fun unit(name: String): Agent = units[name] ?: defaults(name)
        fun role(id: String): String = roles[id] ?: "auto"

        /** The drawings or settings changed: saved bakes still load, but they show the old map. */
        fun markStale() { for (k in units.keys.toList()) units[k] = unit(k).let { if (it.baked) it.copy(stale = true) else it } }

        fun setRole(id: String, role: String) {
            if (role == "auto") roles.remove(id) else roles[id] = role
            markStale()
        }

        /** Costs by area id, for NavNative.setCosts. */
        fun costs(): FloatArray = floatArrayOf(1f, 1f, mud, water, road, 1f, 1f, 1f)

        fun removePoint(i: Int) {
            if (i !in points.indices) return
            points.removeAt(i)
            joins.removeAll { it[0] == i || it[1] == i }
            for (j in joins) { if (j[0] > i) j[0]--; if (j[1] > i) j[1]-- }
        }

        fun join(a: Int, b: Int) {
            if (a == b || a !in points.indices || b !in points.indices) return
            if (joins.none { (it[0] == a && it[1] == b) || (it[0] == b && it[1] == a) }) joins.add(intArrayOf(a, b))
        }

        fun text(): String {
            fun arr(f: FloatArray) = JSONArray().also { a -> for (v in f) a.put(v.toDouble()) }
            val r = JSONObject()
            for ((k, v) in roles) r.put(k, v)
            val u = JSONObject()
            for ((k, v) in units) {
                u.put(k, JSONObject()
                    .put("radius", v.radius.toDouble()).put("height", v.height.toDouble()).put("climb", v.climb.toDouble())
                    .put("slope", v.slope.toDouble()).put("cell", v.cell.toDouble())
                    .put("data", v.data).put("polygons", v.polygons).put("ms", v.ms).put("kb", v.kb).put("stale", v.stale))
            }
            val z = JSONArray()
            for (x in zones) z.put(JSONObject().put("kind", x.kind).put("points", arr(x.points)))
            val l = JSONArray()
            for (x in links) l.put(JSONObject().put("kind", x.kind).put("from", arr(x.from)).put("to", arr(x.to)).put("twoWay", x.twoWay))
            val p = JSONArray()
            for (x in points) p.put(arr(x))
            val j = JSONArray()
            for (x in joins) j.put(JSONArray().put(x[0]).put(x[1]))
            return JSONObject().put("format", "kb-nav").put("version", 1).put("scene", scene).put("roles", r).put("units", u)
                .put("zones", z).put("links", l).put("points", p).put("joins", j)
                .put("costs", JSONObject().put("mud", mud.toDouble()).put("water", water.toDouble()).put("road", road.toDouble()))
                .toString()
        }
    }

    fun pathFor(scenePath: String): String =
        "nav/" + scenePath.substringAfterLast('/').removeSuffix(".json").replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json"

    private fun floats(a: JSONArray?): FloatArray? {
        if (a == null) return null
        val out = FloatArray(a.length())
        for (i in out.indices) {
            val v = a.optDouble(i, Double.NaN).toFloat()
            if (!v.isFinite()) return null
            out[i] = v
        }
        return out
    }

    /** The file's content; null when [text] is not a navigation file. */
    fun parse(text: String?): NavFile? {
        if (text == null) return null
        return try {
            val root = JSONObject(text)
            if (root.optString("format") != "kb-nav") return null
            val f = NavFile()
            f.scene = root.optString("scene")
            root.optJSONObject("roles")?.let { r -> for (k in r.keys()) r.optString(k).let { if (it in ROLES && it != "auto") f.roles[k] = it } }
            root.optJSONObject("units")?.let { u ->
                for (k in u.keys()) {
                    val j = u.optJSONObject(k) ?: continue
                    val d = defaults(k)
                    fun n(key: String, def: Float) = j.optDouble(key, def.toDouble()).toFloat().takeIf { it.isFinite() } ?: def
                    f.units[k] = Agent(
                        n("radius", d.radius), n("height", d.height), n("climb", d.climb), n("slope", d.slope), n("cell", d.cell),
                        j.optString("data"), j.optInt("polygons"), j.optInt("ms"), j.optInt("kb"), j.optBoolean("stale")
                    )
                }
            }
            val z = root.optJSONArray("zones")
            for (i in 0 until minOf(z?.length() ?: 0, MAX_ITEMS)) {
                val o = z!!.optJSONObject(i) ?: continue
                val p = floats(o.optJSONArray("points")) ?: continue
                if (o.optString("kind") in ZONES && p.size % 2 == 0 && p.size in 6..(MAX_ZONE_CORNERS * 2)) f.zones.add(Zone(o.optString("kind"), p))
            }
            val l = root.optJSONArray("links")
            for (i in 0 until minOf(l?.length() ?: 0, MAX_ITEMS)) {
                val o = l!!.optJSONObject(i) ?: continue
                val a = floats(o.optJSONArray("from")) ?: continue
                val b = floats(o.optJSONArray("to")) ?: continue
                if (o.optString("kind") in LINKS && a.size == 3 && b.size == 3) f.links.add(Link(o.optString("kind"), a, b, o.optBoolean("twoWay", true)))
            }
            val p = root.optJSONArray("points")
            for (i in 0 until minOf(p?.length() ?: 0, MAX_ITEMS)) {
                val v = floats(p!!.optJSONArray(i))
                f.points.add(if (v != null && v.size == 3) v else floatArrayOf(0f, 0f, 0f))
            }
            val j = root.optJSONArray("joins")
            for (i in 0 until minOf(j?.length() ?: 0, MAX_ITEMS * 4)) {
                val v = j!!.optJSONArray(i) ?: continue
                f.join(v.optInt(0, -1), v.optInt(1, -1))
            }
            root.optJSONObject("costs")?.let { c ->
                fun n(k: String, d: Float) = (c.optDouble(k, d.toDouble()).toFloat().takeIf { it.isFinite() } ?: d).coerceIn(0.1f, 100f)
                f.mud = n("mud", f.mud); f.water = n("water", f.water); f.road = n("road", f.road)
            }
            f
        } catch (e: Exception) {
            null
        }
    }

    class Geometry(val vertices: DoubleArray, val indices: DoubleArray, val blockers: FloatArray) {
        /** min x, min z, max x, max z of everything; a 10 m square when there is nothing. */
        fun bounds(): FloatArray {
            val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            fun add(x: Float, z: Float) { b[0] = minOf(b[0], x); b[1] = minOf(b[1], z); b[2] = maxOf(b[2], x); b[3] = maxOf(b[3], z) }
            var i = 0
            while (i + 2 < vertices.size) { add(vertices[i].toFloat(), vertices[i + 2].toFloat()); i += 3 }
            i = 0
            while (i + 9 < blockers.size) { for (k in 0 until 4) add(blockers[i + k * 2], blockers[i + k * 2 + 1]); i += 10 }
            return if (b[0] > b[2]) floatArrayOf(-5f, -5f, 5f, 5f) else b
        }

        /** The highest ground at (x, z), or null. Used to put a tapped link end or waypoint on the ground. */
        fun heightAt(x: Float, z: Float): Float? {
            var best: Double? = null
            var t = 0
            while (t + 2 < indices.size) {
                val a = indices[t].toInt() * 3; val b = indices[t + 1].toInt() * 3; val c = indices[t + 2].toInt() * 3
                t += 3
                val ax = vertices[a]; val az = vertices[a + 2]
                val bx = vertices[b]; val bz = vertices[b + 2]
                val cx = vertices[c]; val cz = vertices[c + 2]
                val d = (bz - cz) * (ax - cx) + (cx - bx) * (az - cz)
                if (kotlin.math.abs(d) < 1e-9) continue
                val u = ((bz - cz) * (x - cx) + (cx - bx) * (z - cz)) / d
                val v = ((cz - az) * (x - cx) + (ax - cx) * (z - cz)) / d
                if (u < -1e-4 || v < -1e-4 || u + v > 1.0001) continue
                val y = u * vertices[a + 1] + v * vertices[b + 1] + (1 - u - v) * vertices[c + 1]
                if (best == null || y > best) best = y
            }
            return best?.toFloat()
        }
    }

    /**
     * What the bake reads from a scene. [state] has the parents already applied (SceneParents.view). Terrain and the objects marked
     * "ground" give their triangles; "block" objects are solid boxes. "auto": terrain, planes and things low enough to step over are
     * ground, everything else blocks. Hidden and "ignore" objects are left out.
     */
    fun geometry(
        state: SceneState, roles: Map<String, String>, climb: Float,
        terrainPath: (SceneObject) -> String?, terrain: (String) -> Terrain.Data?, model: (String) -> ModelData?
    ): Geometry {
        val verts = ArrayList<Double>()
        val idx = ArrayList<Double>()
        val blockers = ArrayList<Float>()
        val p = FloatArray(3)
        for (o in state.objects.values) {
            val role = roles[o.id] ?: "auto"
            if (!o.visible || role == "ignore") continue
            val tp = terrainPath(o)
            if (tp != null) {
                val d = terrain(tp) ?: continue
                val mesh = Terrain.collisionMesh(d, o.pos, o.scale)
                val base = verts.size / 3
                (mesh["vertices"] as List<*>).forEach { verts.add((it as Number).toDouble()) }
                (mesh["indices"] as List<*>).forEach { idx.add((base + (it as Number).toInt()).toDouble()) }
                continue
            }
            val data = model(o.model) ?: continue
            val b = data.bounds()
            val m = Mat4.trs(o.pos, o.rot, o.scale)
            val box = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            for (i in 0 until 8) {
                Mat4.transformPoint(m, if (i and 1 == 0) b[0] else b[3], if (i and 2 == 0) b[1] else b[4], if (i and 4 == 0) b[2] else b[5], p, 0)
                for (a in 0 until 3) { box[a] = minOf(box[a], p[a]); box[3 + a] = maxOf(box[3 + a], p[a]) }
            }
            val ground = role == "ground" || (role == "auto" && (o.model == "plane" || box[4] - box[1] <= climb))
            if (ground) {
                val flip = o.scale[0] * o.scale[1] * o.scale[2] < 0f
                for (part in data.parts) {
                    val base = verts.size / 3
                    var i = 0
                    while (i + 2 < part.positions.size) {
                        Mat4.transformPoint(m, part.positions[i], part.positions[i + 1], part.positions[i + 2], p, 0)
                        verts.add(p[0].toDouble()); verts.add(p[1].toDouble()); verts.add(p[2].toDouble())
                        i += 3
                    }
                    var t = 0
                    while (t + 2 < part.indices.size) {
                        idx.add((base + part.indices[t]).toDouble())
                        idx.add((base + part.indices[if (flip) t + 2 else t + 1]).toDouble())
                        idx.add((base + part.indices[if (flip) t + 1 else t + 2]).toDouble())
                        t += 3
                    }
                }
            } else {
                val level = kotlin.math.abs(o.rot[0]) < 0.01f && kotlin.math.abs(o.rot[2]) < 0.01f
                if (level) {
                    // the turned footprint of the model's box
                    for (c in arrayOf(b[0] to b[2], b[3] to b[2], b[3] to b[5], b[0] to b[5])) {
                        Mat4.transformPoint(m, c.first, b[1], c.second, p, 0)
                        blockers.add(p[0]); blockers.add(p[2])
                    }
                } else {
                    for (c in arrayOf(box[0] to box[2], box[3] to box[2], box[3] to box[5], box[0] to box[5])) {
                        blockers.add(c.first); blockers.add(c.second)
                    }
                }
                blockers.add(box[1]); blockers.add(box[4])
            }
        }
        return Geometry(verts.toDoubleArray(), idx.toDoubleArray(), blockers.toFloatArray())
    }

    /** [geometry] read from the scene file of a project. Throws with a plain reason. */
    fun sceneGeometry(
        scenePath: String, roles: Map<String, String>, climb: Float,
        readText: (String) -> String?, readBytes: (String) -> ByteArray?, terrain: (String) -> Terrain.Data?,
        edit: (SceneState) -> Unit = {}
    ): Geometry {
        val text = readText(scenePath) ?: throw IllegalStateException("there is no scene file \"$scenePath\"")
        val problems = ArrayList<String>()
        val loaded = SceneFile.load(scenePath, text, readText, problems)
            ?: throw IllegalStateException(problems.firstOrNull() ?: "\"$scenePath\" is not a scene file")
        val spec = SceneParser.parse(loaded.scene) ?: throw IllegalStateException("\"$scenePath\" cannot be read")
        val cache = ScenePreview.ModelCache(spec, readBytes)
        return geometry(
            SceneParents.view(spec.initial.copy().also(edit)), roles, climb,
            { o -> spec.models[o.model]?.src?.takeIf { Terrain.isTerrainPath(it) } }, terrain, { cache.get(it) }
        )
    }

    /** Puts the geometry, zones and links into the native navmesh [h]. */
    fun fill(h: Long, geo: Geometry, file: NavFile, unit: Agent) {
        check(geo.indices.isNotEmpty()) { "no ground: add a terrain or a plane, or mark an object as Ground" }
        check(NavNative.addMeshD(h, geo.vertices, geo.indices) == 0) { "the scene has too much ground or bad numbers" }
        if (geo.blockers.isNotEmpty()) check(NavNative.addBlockers(h, geo.blockers, geo.blockers.size / 10) == 0) { "too many solid objects or bad numbers" }
        if (file.zones.isNotEmpty()) {
            val z = ArrayList<Float>()
            for (x in file.zones) { z.add(zoneArea(x.kind).toFloat()); z.add((x.points.size / 2).toFloat()); for (v in x.points) z.add(v) }
            check(NavNative.addAreas(h, z.toFloatArray()) == 0) { "a zone has bad numbers" }
        }
        if (file.links.isNotEmpty()) {
            val l = FloatArray(file.links.size * 9)
            for ((i, x) in file.links.withIndex()) {
                for (k in 0..2) { l[i * 9 + k] = x.from[k]; l[i * 9 + 3 + k] = x.to[k] }
                l[i * 9 + 6] = maxOf(0.6f, unit.radius)
                l[i * 9 + 7] = linkArea(x.kind).toFloat()
                l[i * 9 + 8] = if (x.twoWay) 1f else 0f
            }
            check(NavNative.addLinks(h, l, file.links.size) == 0) { "a link has bad numbers" }
        }
        NavNative.setCosts(h, file.costs())
    }

    /** Bakes [geo] for [unit] and returns the unit with its data. Blocks the calling thread; throws with a plain reason. */
    fun bake(geo: Geometry, file: NavFile, unit: Agent): Agent {
        check(NavNative.available) { "navigation is not available on this build" }
        val h = NavNative.create(unit.config())
        check(h != 0L) { "could not start the navmesh" }
        try {
            fill(h, geo, file, unit)
            check(NavNative.bake(h, true) == 0) { "the bake did not start" }
            val s = IntArray(4)
            NavNative.status(h, s)
            check(s[0] != 3) { NavNative.errorText(h) ?: "the bake failed" }
            val st = IntArray(5)
            NavNative.stats(h, st)
            val bytes = NavNative.save(h)
            check(bytes != null && st[1] > 0) { "nothing is walkable with these settings" }
            val data = Base64.getEncoder().encodeToString(bytes)
            check(data.length < 1_500_000) { "the navmesh is too big to save: use a bigger cell" }
            return unit.copy(data = data, polygons = st[1], ms = maxOf(0, s[3]), kb = st[4], stale = false)
        } finally {
            NavNative.destroy(h)
        }
    }

    /** A navmesh handle made from the saved data of [unit], or 0. The caller destroys it. */
    fun open(unit: Agent): Long {
        if (!unit.baked || !NavNative.available) return 0L
        val bytes = try { Base64.getDecoder().decode(unit.data) } catch (e: IllegalArgumentException) { return 0L }
        val h = NavNative.create(unit.config())
        if (h != 0L && NavNative.load(h, bytes) != 0) { NavNative.destroy(h); return 0L }
        return h
    }

    /** The polygons of a saved bake (corner count, area, then x y z per corner), for the Studio's overlay. */
    fun polygons(unit: Agent): FloatArray {
        val h = open(unit)
        if (h == 0L) return FloatArray(0)
        return try { NavNative.polygons(h) ?: FloatArray(0) } finally { NavNative.destroy(h) }
    }
}
