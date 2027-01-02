package com.expressive.keyboard

import android.util.Log

/**
 * JNI side of kb_nav_jni.cpp (Recast builds the navmesh, Detour searches it). The library is loaded the first time a mod asks for
 * navigation, so a mod that never does costs nothing. Keep this object and its method names in proguard-rules.pro.
 */
internal object NavNative {
    val available: Boolean = try {
        System.loadLibrary("materialboard_nav")
        true
    } catch (e: Throwable) {
        Log.w("PluginNav", "navigation library could not be loaded: $e")
        false
    }

    @JvmStatic external fun create(cfg: FloatArray): Long
    @JvmStatic external fun destroy(h: Long)
    @JvmStatic external fun addMeshD(h: Long, verts: DoubleArray, idx: DoubleArray): Int
    @JvmStatic external fun addBoxes(h: Long, data: FloatArray, count: Int): Int
    @JvmStatic external fun clear(h: Long): Boolean
    @JvmStatic external fun clearShapes(h: Long): Boolean
    @JvmStatic external fun bake(h: Long, wait: Boolean): Int
    @JvmStatic external fun status(h: Long, out: IntArray)
    @JvmStatic external fun errorText(h: Long): String?
    @JvmStatic external fun find(h: Long, input: FloatArray, maxPts: Int, pts: FloatArray, info: FloatArray): Int
    @JvmStatic external fun nearest(h: Long, input: FloatArray, out: FloatArray): Boolean
    @JvmStatic external fun randomPoint(h: Long, input: FloatArray, out: FloatArray): Boolean
    @JvmStatic external fun walk(h: Long, input: FloatArray, out: FloatArray): Int
    @JvmStatic external fun stats(h: Long, out: IntArray)
    @JvmStatic external fun addBlockers(h: Long, data: FloatArray, count: Int): Int
    @JvmStatic external fun save(h: Long): ByteArray?
    @JvmStatic external fun load(h: Long, data: ByteArray): Int
    @JvmStatic external fun polygons(h: Long): FloatArray?
    @JvmStatic external fun addAreas(h: Long, data: FloatArray): Int
    @JvmStatic external fun addLinks(h: Long, data: FloatArray, count: Int): Int
    @JvmStatic external fun setCosts(h: Long, costs: FloatArray)
    @JvmStatic external fun rebake(h: Long, minx: Float, minz: Float, maxx: Float, maxz: Float): Int
}

internal class NavWorld(val owner: String, val handle: Long) {
    var alive = true
    val follow = ColliderFollow()
    /** The geometry changed while a bake ran: put it in on a later call. */
    var stale = false
    /** true once the end of the last bake (ready or failed) was written to the plugin log */
    var reported = true
    var findLogged = 0
    var findFailLogged = 0
    var findSlowLogged = 0
    /** Set by kb.nav.load: puts the scene as it is now (with dug terrain) back into the navmesh, before a rebake. */
    var refill: (() -> Boolean)? = null
    var editSeen = -1
    var addedHash = 0
}

/**
 * kb.nav: navigation meshes for mods, the same for QuickJS and Lua. A navmesh is a number. A mod adds the walkable geometry
 * (triangle meshes, boxes), starts a bake that runs on a background thread, and asks for paths once the status says it is ready.
 * Every call checks that the navmesh belongs to the mod and that every number is finite before anything reaches the native code.
 * Limits: 4 navmeshes per mod, 3 million vertices and triangles in total, 20000 boxes per call.
 */
internal object PluginNav {
    private const val TAG = "PluginNav"
    private const val MAX_PER_MOD = 4
    private val navs = HashMap<Int, NavWorld>()
    private var nextId = 1

    val available: Boolean get() = NavNative.available

    /** Loads the library on another thread, so the first kb.nav call of a mod does not pay for it. Safe to call many times. */
    fun warmUp() {
        Thread({
            try {
                val ok = NavNative.available
                if (!ok) Log.w(TAG, "navigation library is not available")
            } catch (_: Throwable) {
                // the first kb.nav call then reports it
            }
        }, "nav-warmup").apply { isDaemon = true; start() }
    }

    /** A mod stopped or was removed: its navmeshes go with it (a bake that is running stops at its next tile). */
    @Synchronized
    fun release(pluginId: String) {
        val mine = navs.entries.filter { it.value.owner == pluginId }
        for (e in mine) {
            e.value.alive = false
            if (NavNative.available) runCatching { NavNative.destroy(e.value.handle) }
            navs.remove(e.key)
        }
    }

    private val stateNames = arrayOf("empty", "baking", "ready", "failed")

    private fun findError(code: Int): String = when (code) {
        -1 -> "not ready"
        -2 -> "start off navmesh"
        -3 -> "goal off navmesh"
        -4 -> "no path"
        else -> "bad arguments"
    }

    /** 12.3.0 beta 51: the script's geometry again, with the creator's changes. True when it changed. */
    private fun follow(pluginId: String, w: NavWorld): Boolean {
        var changed = false
        val all = LinkedHashMap<ColliderFollow.Rec, Any>()
        w.follow.sync(pluginId, object : ColliderFollow.Send {
            override fun boxes(rec: ColliderFollow.Rec, data: FloatArray) { all[rec] = data; changed = true }
            override fun mesh(rec: ColliderFollow.Rec, verts: FloatArray, idx: IntArray) { all[rec] = verts to idx; changed = true }
        })
        val added = ColliderFollow.addedBoxes(pluginId)
        val hash = added?.contentHashCode() ?: 0
        // a loaded bake with no script geometry gets added objects through its refill instead
        if (hash != w.addedHash && w.follow.recs.isNotEmpty()) changed = true
        if (!changed && !w.stale) return false
        w.stale = !NavNative.clearShapes(w.handle)   // refused while a bake runs
        if (w.stale) return false
        addScript(w, all)
        w.addedHash = hash
        if (added != null) NavNative.addBoxes(w.handle, added, added.size / 9)
        return true
    }

    private fun addScript(w: NavWorld, all: Map<ColliderFollow.Rec, Any>) {
        for (r in w.follow.recs.values) {
            val now = all[r]
            val boxes = r.boxes
            if (boxes != null) {
                val all9 = (now as? FloatArray) ?: w.follow.current(r)
                // a deleted box must not be in the bake at all: far below the map it would stretch its height range and break it
                val keep = (0 until all9.size / 9).filter { all9[it * 9 + 1] != ColliderFollow.GONE_Y }
                if (keep.isEmpty()) continue
                val d = if (keep.size * 9 == all9.size) all9 else FloatArray(keep.size * 9) { all9[keep[it / 9] * 9 + it % 9] }
                NavNative.addBoxes(w.handle, d, keep.size)
            } else {
                @Suppress("UNCHECKED_CAST")
                val pair = (now as? Pair<FloatArray, IntArray>) ?: w.follow.currentMesh(r)
                if (pair != null && pair.second.size == 3 && pair.first[1] == ColliderFollow.GONE_Y) continue
                val v = pair?.first?.let { f -> DoubleArray(f.size) { f[it].toDouble() } } ?: r.verts as DoubleArray
                val i = pair?.second?.let { n -> DoubleArray(n.size) { n[it].toDouble() } } ?: r.indices as DoubleArray
                NavNative.addMeshD(w.handle, v, i)
            }
        }
    }

    /** The `kb.nav` table of one mod. */
    fun api(
        pluginId: String, readText: (String) -> String? = { null }, readBytes: (String) -> ByteArray? = { null },
        terrain: (String) -> Terrain.Data? = { null }
    ): LinkedHashMap<String, Any?> {
        val p = LinkedHashMap<String, Any?>()
        fun def(name: String, body: (Array<Any?>) -> Any?) {
            p[name] = ScriptBinding(name) { a ->
                if (!NavNative.available) throw IllegalStateException("navigation is not available on this build")
                synchronized(this) { body(a) }
            }
        }
        def("create") { a -> create(pluginId, opts(a, 0)) }
        // a bake made in the Studio: load("nav/level.json", "soldier") gives a navmesh that is ready at once
        def("load") { a ->
            val path = WorldFiles.cleanPath(a.getOrNull(0) as? String ?: "") ?: throw IllegalArgumentException("nav.load(path, unit): path is a nav file such as nav/level.json")
            val name = a.getOrNull(1) as? String ?: "soldier"
            val file = NavBake.parse(readText(path)) ?: throw IllegalArgumentException("nav.load: the mod has no navigation file \"$path\"")
            val unit = file.units[name]?.takeIf { it.baked } ?: throw IllegalStateException("nav.load: \"$path\" has no bake for \"$name\": press Bake in the Studio")
            if (navs.values.count { it.owner == pluginId } >= MAX_PER_MOD) throw IllegalStateException("nav: at most $MAX_PER_MOD navmeshes per mod, free one with kb.nav.destroy")
            val h = NavBake.open(unit)
            if (h == 0L) throw IllegalStateException("nav.load: the saved bake in \"$path\" cannot be read, bake it again")
            val id = nextId++
            val w = NavWorld(pluginId, h)
            NavNative.setCosts(h, file.costs())
            if (file.scene.isNotEmpty()) w.refill = {
                val geo = NavBake.sceneGeometry(file.scene, file.roles, unit.climb, readText, readBytes, terrain) { state ->
                    for (layer in SceneEdits.layers(pluginId)) SceneEdits.lay("$pluginId/$layer", state)
                }
                val done = NavNative.clear(h)
                if (done) {
                    NavBake.fill(h, geo, file, unit)
                    addScript(w, emptyMap())
                }
                done
            }
            w.editSeen = if (SceneEdits.has(pluginId)) -1 else SceneEdits.version
            navs[id] = w
            ScriptHost.log(pluginId, "nav: loaded $path ($name), ${unit.polygons} polygons" + if (unit.stale) " (the bake is older than the drawings: bake again)" else "")
            id
        }
        // after a dig: rebake(nav, x, z, radius) builds again only the tiles that touch the circle; returns how many
        def("rebake") { a ->
            val w = nav(pluginId, a) ?: return@def 0
            val x = f(a.getOrNull(1), Float.NaN); val z = f(a.getOrNull(2), Float.NaN); val r = f(a.getOrNull(3), 1f).coerceIn(0f, 100f)
            if (!x.isFinite() || !z.isFinite()) throw IllegalArgumentException("nav.rebake(nav, x, z, radius): x and z are numbers")
            val t0 = System.nanoTime()
            w.refill?.invoke()
            val n = NavNative.rebake(w.handle, x - r, z - r, x + r, z + r)
            when {
                n == -1 -> throw IllegalStateException("nav.rebake: no navmesh or no geometry yet (load or bake first)")
                n == -2 -> throw IllegalStateException("nav.rebake: a bake is running")
                n == -3 -> throw IllegalStateException("nav.rebake: a tile could not be built")
                n == -4 -> throw IllegalStateException("nav.rebake: the circle is too big, rebake a smaller one")
            }
            ScriptHost.log(pluginId, "nav: rebaked $n tiles in ${(System.nanoTime() - t0) / 1_000_000} ms")
            n
        }
        // the waypoints drawn with the Studio's Path tool: { points = {{x, y, z}, ...}, links = {{a, b}, ...} }, numbers from 1
        def("points") { a ->
            val path = WorldFiles.cleanPath(a.getOrNull(0) as? String ?: "") ?: throw IllegalArgumentException("nav.points(path): path is a nav file such as nav/level.json")
            val file = NavBake.parse(readText(path)) ?: throw IllegalArgumentException("nav.points: the mod has no navigation file \"$path\"")
            val out = LinkedHashMap<String, Any?>()
            out["points"] = file.points.map { listOf(it[0], it[1], it[2]) }
            out["links"] = file.joins.map { listOf(it[0] + 1, it[1] + 1) }
            out
        }
        def("destroy") { a ->
            val w = nav(pluginId, a) ?: return@def false
            w.alive = false
            NavNative.destroy(w.handle)
            navs.values.remove(w)
            true
        }
        // walkable triangles (ground, floors, roofs, ramps): { vertices: [x, y, z, ...], indices: [a, b, c, ...] }, indices count from 0
        def("addMesh") { a ->
            val w = nav(pluginId, a) ?: return@def null
            val m = opts(a, 1)
            val v = doubles(m["vertices"]) ?: throw IllegalArgumentException("addMesh(nav, { vertices, indices }): vertices is a flat list of numbers")
            val idx = doubles(m["indices"]) ?: throw IllegalArgumentException("addMesh(nav, { vertices, indices }): indices is a flat list of numbers")
            if (v.size < 9 || v.size % 3 != 0 || idx.size < 3 || idx.size % 3 != 0) throw IllegalArgumentException("addMesh: vertices and indices come in threes")
            val out = geometryResult("addMesh", NavNative.addMeshD(w.handle, v, idx))
            w.follow.add(ColliderFollow.Rec(w.follow.recs.size, verts = v.copyOf(), indices = idx.copyOf()).also { rec ->
                val link = ColliderFollow.link(m)
                if (link != null) rec.links = arrayOf(link) else rec.terrain = SceneTerrain.refOf(m)
            })
            out
        }
        // solid boxes: [{ pos = [x, y, z], size = [hx, hy, hz] (half sizes), rot = [rx, ry, rz] degrees }, ...] (the same boxes as kb.physics.addBoxes)
        def("addBoxes") { a ->
            val w = nav(pluginId, a) ?: return@def null
            val list = ScriptHost.fromJs(a.getOrNull(1)) as? List<*> ?: throw IllegalArgumentException("addBoxes(nav, [{ pos, size, rot }, ...])")
            if (list.isEmpty() || list.size > 20000) throw IllegalArgumentException("addBoxes: 1 to 20000 boxes")
            val data = FloatArray(list.size * 9)
            for ((i, item) in list.withIndex()) {
                val m = item as? Map<*, *> ?: throw IllegalArgumentException("addBoxes: box $i is not a table")
                val pos = vec(m["pos"]) ?: throw IllegalArgumentException("addBoxes: box $i has no pos [x, y, z]")
                val size = vec(m["size"]) ?: throw IllegalArgumentException("addBoxes: box $i has no size [hx, hy, hz]")
                val rot = vec(m["rot"]) ?: floatArrayOf(0f, 0f, 0f)
                for (k in 0..2) { data[i * 9 + k] = pos[k]; data[i * 9 + 3 + k] = size[k]; data[i * 9 + 6 + k] = rot[k] }
            }
            val out = geometryResult("addBoxes", NavNative.addBoxes(w.handle, data, list.size))
            w.follow.add(ColliderFollow.Rec(w.follow.recs.size, boxes = data).also { rec ->
                rec.links = Array(list.size) { ColliderFollow.link(list[it] as? Map<*, *>) }
            })
            out
        }
        // forgets the geometry that was added (the baked navmesh stays); false while a bake runs
        def("clear") { a ->
            val w = nav(pluginId, a) ?: return@def false
            w.follow.recs.clear()
            NavNative.clear(w.handle)
        }
        // starts the bake on a background thread and returns at once; true when it started, false when one is already running
        def("bake") { a ->
            val w = nav(pluginId, a) ?: return@def false
            follow(pluginId, w)
            val rc = NavNative.bake(w.handle, false)
            if (rc == 0) {
                w.reported = false
                ScriptHost.log(pluginId, "nav: bake started")
                true
            } else if (rc == -2) {
                false
            } else if (rc == -1) {
                throw IllegalStateException("nav: nothing to bake, add geometry with kb.nav.addMesh or kb.nav.addBoxes first")
            } else {
                throw IllegalStateException("nav: could not start the bake thread")
            }
        }
        def("status") { a ->
            val w = nav(pluginId, a) ?: return@def null
            val s = IntArray(4)
            NavNative.status(w.handle, s)
            val st = IntArray(5)
            NavNative.stats(w.handle, st)
            val state = s[0].coerceIn(0, 3)
            val err = NavNative.errorText(w.handle)
            if (!w.reported && (state == 2 || state == 3)) {
                w.reported = true
                if (state == 2) ScriptHost.log(pluginId, "nav: bake done: ${st[0]} tiles, ${st[1]} polygons, ${s[3]} ms, ${st[4]} KB")
                else ScriptHost.log(pluginId, "nav: bake failed: ${err ?: "unknown error"}")
            }
            val out = LinkedHashMap<String, Any?>()
            out["state"] = stateNames[state]
            out["ready"] = st[0] > 0
            out["progress"] = if (s[2] > 0) (s[1].toDouble() / s[2].toDouble()).coerceIn(0.0, 1.0) else 0.0
            out["ms"] = s[3].toDouble()
            out["tiles"] = st[0].toDouble()
            out["polygons"] = st[1].toDouble()
            out["vertices"] = st[2].toDouble()
            out["triangles"] = st[3].toDouble()
            out["memoryKB"] = st[4].toDouble()
            if (err != null) out["error"] = err
            out
        }
        // a path: find(nav, start, goal, { extents = [2, 4, 2], maxPoints = 64 }) gives { points = [[x, y, z], ...], length, reached, ms } or { error }
        def("find") { a ->
            val w = nav(pluginId, a) ?: return@def null
            var rebuild = follow(pluginId, w)
            val refill = w.refill
            if (refill != null && w.editSeen != SceneEdits.version) {
                val seen = SceneEdits.version
                if (refill()) { w.editSeen = seen; rebuild = true }
            }
            if (rebuild) NavNative.bake(w.handle, false)   // the old navmesh serves until the new one is ready
            val s = vec(a.getOrNull(1)) ?: throw IllegalArgumentException("find(nav, start, goal, opts): start is [x, y, z]")
            val g = vec(a.getOrNull(2)) ?: throw IllegalArgumentException("find(nav, start, goal, opts): goal is [x, y, z]")
            val o = opts(a, 3)
            val ext = extents(o["extents"])
            val maxPts = ((o["maxPoints"] as? Number)?.toInt() ?: 64).coerceIn(2, 512)
            val input = floatArrayOf(s[0], s[1], s[2], g[0], g[1], g[2], ext[0], ext[1], ext[2])
            val pts = FloatArray(maxPts * 3)
            val info = FloatArray(2 + maxPts)
            val t0 = System.nanoTime()
            val rc = NavNative.find(w.handle, input, maxPts, pts, info)
            val ms = (System.nanoTime() - t0) / 1_000_000.0
            logFind(pluginId, w, rc, info[0].toInt(), ms)
            if (rc == 0 || rc == 1) {
                val count = info[0].toInt().coerceIn(0, maxPts)
                val list = ArrayList<Any?>(count)
                for (i in 0 until count) list.add(listOf(pts[i * 3], pts[i * 3 + 1], pts[i * 3 + 2]))
                val out = LinkedHashMap<String, Any?>()
                out["points"] = list
                // where the path goes over a drawn link (jump, ladder, door)
                val over = ArrayList<Any?>()
                for (i in 0 until count - 1) {
                    val area = info[2 + i].toInt()
                    if (area >= 5) over.add(mapOf("kind" to NavBake.linkName(area), "from" to list[i], "to" to list[i + 1]))
                }
                out["links"] = over
                out["length"] = info[1].toDouble()
                out["reached"] = rc == 0
                out["ms"] = ms
                out
            } else {
                val out = LinkedHashMap<String, Any?>()
                out["error"] = findError(rc)
                out
            }
        }
        // the point of the navmesh nearest to a position: [x, y, z], or null when nothing is within the extents
        def("nearest") { a ->
            val w = nav(pluginId, a) ?: return@def null
            val pos = vec(a.getOrNull(1)) ?: throw IllegalArgumentException("nearest(nav, [x, y, z], { extents })")
            val ext = extents(opts(a, 2)["extents"])
            val out = FloatArray(3)
            if (NavNative.nearest(w.handle, floatArrayOf(pos[0], pos[1], pos[2], ext[0], ext[1], ext[2]), out)) listOf(out[0], out[1], out[2]) else null
        }
        // a random walkable point: randomPoint(nav) anywhere, randomPoint(nav, [x, y, z], radius) within radius of a position; null when none was found
        def("randomPoint") { a ->
            val w = nav(pluginId, a) ?: return@def null
            val pos = vec(a.getOrNull(1)) ?: floatArrayOf(0f, 0f, 0f)
            val radius = f(a.getOrNull(2), 0f)
            val ext = extents(opts(a, 3)["extents"])
            val out = FloatArray(3)
            val input = floatArrayOf(pos[0], pos[1], pos[2], radius, ext[0], ext[1], ext[2])
            if (NavNative.randomPoint(w.handle, input, out)) listOf(out[0], out[1], out[2]) else null
        }
        // can the agent walk straight from start to goal? { reached = true/false, point = [x, y, z] } (the point where the walk ends) or { error }
        def("walk") { a ->
            val w = nav(pluginId, a) ?: return@def null
            val s = vec(a.getOrNull(1)) ?: throw IllegalArgumentException("walk(nav, start, goal, { extents })")
            val g = vec(a.getOrNull(2)) ?: throw IllegalArgumentException("walk(nav, start, goal, { extents })")
            val ext = extents(opts(a, 3)["extents"])
            val out = FloatArray(4)
            val rc = NavNative.walk(w.handle, floatArrayOf(s[0], s[1], s[2], g[0], g[1], g[2], ext[0], ext[1], ext[2]), out)
            val res = LinkedHashMap<String, Any?>()
            if (rc == 0) {
                res["reached"] = out[0] == 1f
                res["point"] = listOf(out[1], out[2], out[3])
            } else {
                res["error"] = findError(rc)
            }
            res
        }
        return p
    }

    private fun create(pluginId: String, o: Map<String, Any?>): Int? {
        if (navs.values.count { it.owner == pluginId } >= MAX_PER_MOD) {
            throw IllegalStateException("nav: at most $MAX_PER_MOD navmeshes per mod, free one with kb.nav.destroy")
        }
        val cfg = floatArrayOf(
            f(o["cell"], 0.5f), f(o["cellHeight"], 0.25f), f(o["radius"], 0.4f), f(o["height"], 1.8f),
            f(o["climb"], 0.5f), f(o["slope"], 50f), f(o["tile"], 64f), f(o["maxNodes"], 4096f),
            f(o["minRegion"], 8f), f(o["mergeRegion"], 20f), f(o["edgeLength"], 12f), f(o["edgeError"], 1.3f),
            if (o["detail"] == false) 0f else 1f
        )
        val h = NavNative.create(cfg)
        if (h == 0L) return null
        val id = nextId++
        navs[id] = NavWorld(pluginId, h)
        ScriptHost.log(pluginId, "nav: navmesh $id, cell ${cfg[0]}, agent radius ${cfg[2]}, height ${cfg[3]}")
        return id
    }

    private fun nav(pluginId: String, a: Array<Any?>): NavWorld? {
        val id = int(a.getOrNull(0)) ?: return null
        val w = navs[id] ?: return null
        return if (w.owner == pluginId && w.alive) w else null
    }

    /** The result code of addMesh / addBoxes: true when the geometry was added, an error with a reason otherwise. */
    private fun geometryResult(what: String, rc: Int): Boolean {
        if (rc == 0) return true
        when (rc) {
            -2 -> throw IllegalStateException("nav: $what: a bake is running, add geometry after it finished")
            -3 -> throw IllegalStateException("nav: $what: too much geometry (at most 3000000 vertices and 3000000 triangles in one navmesh)")
            else -> throw IllegalArgumentException("nav: $what: bad numbers (not finite, too big, an index out of range, or a box side that is zero)")
        }
    }

    /** Log lines: the first three searches, every failure up to five, and a slow search (10 ms or more) up to three times. */
    private fun logFind(pluginId: String, w: NavWorld, rc: Int, points: Int, ms: Double) {
        val msText = String.format(java.util.Locale.US, "%.1f", ms)
        if (rc != 0 && rc != 1) {
            if (w.findFailLogged < 5) { w.findFailLogged++; ScriptHost.log(pluginId, "nav: find: ${findError(rc)} ($msText ms)") }
        } else if (w.findLogged < 3) {
            w.findLogged++
            ScriptHost.log(pluginId, "nav: find: $points points${if (rc == 1) ", goal not reachable" else ""}, $msText ms")
        } else if (ms >= 10.0 && w.findSlowLogged < 3) {
            w.findSlowLogged++
            ScriptHost.log(pluginId, "nav: find: slow search, $msText ms (fewer searches per second, or a bigger cell)")
        }
    }

    // --- argument helpers: numbers cross the script boundary as Double, lists as List, tables as Map ---

    private fun opts(a: Array<Any?>, i: Int): Map<String, Any?> =
        (ScriptHost.fromJs(a.getOrNull(i)) as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()

    private fun int(v: Any?): Int? = (ScriptHost.fromJs(v) as? Number)?.toDouble()?.takeIf { it.isFinite() && it >= 0 && it <= Int.MAX_VALUE }?.toInt()

    private fun f(v: Any?, def: Float): Float {
        val x = (ScriptHost.fromJs(v) as? Number)?.toFloat() ?: return def
        return if (x.isFinite()) x else def
    }

    /** A flat list of numbers as doubles: a packed list from Lua is used as it is (no copy); null when an item is not a number. */
    private fun doubles(v: Any?): DoubleArray? {
        val list = ScriptHost.fromJs(v) as? List<*> ?: return null
        if (list is PackedNumbers) return list.data
        val out = DoubleArray(list.size)
        for (i in list.indices) out[i] = (list[i] as? Number)?.toDouble() ?: return null
        return out
    }

    private fun floats(v: Any?): FloatArray? {
        val list = ScriptHost.fromJs(v) as? List<*> ?: return null
        val out = FloatArray(list.size)
        if (list is PackedNumbers) {
            val d = list.data
            for (i in d.indices) {
                val x = d[i].toFloat()
                if (!x.isFinite()) return null
                out[i] = x
            }
            return out
        }
        for (i in list.indices) {
            val x = (list[i] as? Number)?.toFloat() ?: return null
            if (!x.isFinite()) return null
            out[i] = x
        }
        return out
    }

    /** A position: [x, y, z] or { x = , y = , z = }. */
    private fun vec(v: Any?): FloatArray? {
        val raw = ScriptHost.fromJs(v)
        if (raw is Map<*, *>) {
            val x = (raw["x"] as? Number)?.toFloat() ?: return null
            val y = (raw["y"] as? Number)?.toFloat() ?: return null
            val z = (raw["z"] as? Number)?.toFloat() ?: return null
            return if (x.isFinite() && y.isFinite() && z.isFinite()) floatArrayOf(x, y, z) else null
        }
        return floats(raw)?.takeIf { it.size >= 3 }?.copyOf(3)
    }

    /** The half size of the box that looks for the navmesh around a point; [2, 4, 2] unless the script gives positive numbers. */
    private fun extents(v: Any?): FloatArray {
        val e = vec(v) ?: return floatArrayOf(2f, 4f, 2f)
        return if (e[0] > 0f && e[1] > 0f && e[2] > 0f) e else floatArrayOf(2f, 4f, 2f)
    }
}
