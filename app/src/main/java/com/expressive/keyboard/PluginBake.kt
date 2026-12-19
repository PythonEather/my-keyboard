package com.expressive.keyboard

import android.util.Log

/**
 * JNI side of kb_bake_jni.cpp (the lightmap baker). The library is loaded the first time a mod asks for it, so a mod that never
 * does costs nothing. Keep this object and its method names in proguard-rules.pro.
 */
internal object BakeNative {
    val available: Boolean = try {
        System.loadLibrary("materialboard_bake")
        true
    } catch (e: Throwable) {
        Log.w("PluginBake", "baker library could not be loaded: $e")
        false
    }

    @JvmStatic external fun create(cfg: FloatArray): Long
    @JvmStatic external fun destroy(h: Long)
    @JvmStatic external fun addSurface(h: Long, data: FloatArray, w: Int, ht: Int): Int
    @JvmStatic external fun addBoxes(h: Long, data: FloatArray, count: Int, albedo: FloatArray): Int
    @JvmStatic external fun addMeshD(h: Long, verts: DoubleArray, idx: DoubleArray, albedo: FloatArray): Int
    @JvmStatic external fun addLight(h: Long, type: Int, vec: FloatArray, color: FloatArray, range: Float): Int
    @JvmStatic external fun clear(h: Long): Boolean
    @JvmStatic external fun start(h: Long, wait: Boolean): Int
    @JvmStatic external fun cancel(h: Long)
    @JvmStatic external fun status(h: Long, out: IntArray)
    @JvmStatic external fun errorText(h: Long): String?
    @JvmStatic external fun surfaceSize(h: Long, i: Int, out: IntArray): Boolean
    @JvmStatic external fun copyPixels(h: Long, i: Int, out: ByteArray): Boolean
    @JvmStatic external fun stats(h: Long, out: DoubleArray)
}

/** How a mod's baked pictures are kept: [write] and [read] work on one flat file name in the mod's own files (kb.files). */
internal class BakeIo(val write: (String, ByteArray) -> Unit, val read: (String) -> ByteArray?)

internal class BakeWorld(val owner: String, val handle: Long) {
    var alive = true
    /** true once the end of the last bake (ready, failed or cancelled) was written to the plugin log */
    var reported = true
    /** surface name to its number in the native bake */
    val names = LinkedHashMap<String, Int>()
    /** the finished pictures as PNG files, made on the first ask and dropped when a new bake starts */
    val pngs = HashMap<String, ByteArray>()
}

/**
 * kb.bake: a lightmap baker for mods, the same for QuickJS and Lua. A mod describes flat rectangles that get a picture (surfaces),
 * boxes and meshes that block and bounce light, and lights; run() traces light for every texel on a background thread. The picture
 * of a surface is its colour times the light that reaches it, ready to be drawn `unlit` on a `plane` or `quad` of the 3D scene.
 * Every call checks that the bake belongs to the mod and that every number is finite before anything reaches the native code.
 * Limits: 4 bakes per mod, 32 surfaces, 1,048,576 texels in all, 400,000 triangles, 8 lights, 20000 boxes per call.
 */
internal object PluginBake {
    private const val TAG = "PluginBake"
    private const val MAX_PER_MOD = 4
    private val worlds = HashMap<Int, BakeWorld>()
    private var nextId = 1
    private val nameRule = Regex("^[A-Za-z0-9_-]{1,40}$")
    private val stateNames = arrayOf("empty", "baking", "ready", "failed", "cancelled")

    val available: Boolean get() = BakeNative.available

    /** Loads the library on another thread, so the first kb.bake call of a mod does not pay for it. Safe to call many times. */
    fun warmUp() {
        Thread({
            try {
                if (!BakeNative.available) Log.w(TAG, "baker library is not available")
            } catch (_: Throwable) {
                // the first kb.bake call then reports it
            }
        }, "bake-warmup").apply { isDaemon = true; start() }
    }

    /** A mod stopped or was removed: its bakes go with it (a bake that is running stops at its next tile). */
    @Synchronized
    fun release(pluginId: String) {
        val mine = worlds.entries.filter { it.value.owner == pluginId }
        for (e in mine) {
            e.value.alive = false
            if (BakeNative.available) runCatching { BakeNative.destroy(e.value.handle) }
            worlds.remove(e.key)
        }
    }

    /** The scene path of a baked picture: use it as `material = { texture = path, unlit = true }` on a `plane` or `quad`. */
    fun texturePath(name: String): String = "baked/$name.png"

    private fun fileName(name: String): String = "bake_$name.png"

    /** The `kb.bake` table of one mod. */
    fun api(pluginId: String, io: BakeIo): LinkedHashMap<String, Any?> {
        val p = LinkedHashMap<String, Any?>()
        fun def(name: String, body: (Array<Any?>) -> Any?) {
            p[name] = ScriptBinding(name) { a ->
                if (!BakeNative.available) throw IllegalStateException("bake: the baker is not available on this build")
                synchronized(this) { body(a) }
            }
        }
        def("create") { a -> create(pluginId, opts(a, 0)) }
        def("destroy") { a ->
            val w = world(pluginId, a) ?: return@def false
            w.alive = false
            BakeNative.destroy(w.handle)
            worlds.values.remove(w)
            true
        }
        // a flat rectangle that gets a picture: addSurface(b, "floor", { origin = [x, y, z], u = [x, y, z], v = [x, y, z], albedo = [r, g, b], texel = 0.25 })
        // it covers origin + u s + v t (s and t from 0 to 1) and faces the way u x v points; width and height (texels) override texel
        def("addSurface") { a ->
            val w = world(pluginId, a) ?: return@def null
            val name = ScriptHost.fromJs(a.getOrNull(1)) as? String
            if (name == null || !nameRule.matches(name)) throw IllegalArgumentException("addSurface(bake, name, { origin, u, v }): the name uses Latin letters, digits, - and _ (up to 40 characters)")
            if (w.names.containsKey(name)) throw IllegalArgumentException("addSurface: a surface called \"$name\" is already in this bake")
            val o = opts(a, 2)
            val origin = vec(o["origin"]) ?: throw IllegalArgumentException("addSurface: origin is [x, y, z]")
            val u = vec(o["u"]) ?: throw IllegalArgumentException("addSurface: u is [x, y, z], the edge from the origin to s = 1")
            val v = vec(o["v"]) ?: throw IllegalArgumentException("addSurface: v is [x, y, z], the edge from the origin to t = 1")
            val albedo = color(o["albedo"], floatArrayOf(0.8f, 0.8f, 0.8f), 1f)
            val texel = f(o["texel"], 0.25f).coerceIn(0.001f, 1000f)
            val wTex = sideOf(o["width"], length(u), texel)
            val hTex = sideOf(o["height"], length(v), texel)
            val data = FloatArray(12)
            for (k in 0..2) { data[k] = origin[k]; data[3 + k] = u[k]; data[6 + k] = v[k]; data[9 + k] = albedo[k] }
            val rc = BakeNative.addSurface(w.handle, data, wTex, hTex)
            if (rc < 0) addError("addSurface", rc)
            w.names[name] = rc
            ScriptHost.log(pluginId, "bake: surface \"$name\" ${wTex} x ${hTex} texels")
            true
        }
        // solid boxes that block and bounce light: addBoxes(b, [{ pos = [x, y, z], size = [hx, hy, hz] (half sizes), rot = [rx, ry, rz] degrees }, ...], { albedo = [r, g, b] })
        def("addBoxes") { a ->
            val w = world(pluginId, a) ?: return@def null
            val list = ScriptHost.fromJs(a.getOrNull(1)) as? List<*> ?: throw IllegalArgumentException("addBoxes(bake, [{ pos, size, rot }, ...], { albedo })")
            if (list.isEmpty() || list.size > 20000) throw IllegalArgumentException("addBoxes: 1 to 20000 boxes")
            val data = FloatArray(list.size * 9)
            for ((i, item) in list.withIndex()) {
                val m = item as? Map<*, *> ?: throw IllegalArgumentException("addBoxes: box $i is not a table")
                val pos = vec(m["pos"]) ?: throw IllegalArgumentException("addBoxes: box $i has no pos [x, y, z]")
                val size = vec(m["size"]) ?: throw IllegalArgumentException("addBoxes: box $i has no size [hx, hy, hz]")
                val rot = vec(m["rot"]) ?: floatArrayOf(0f, 0f, 0f)
                for (k in 0..2) { data[i * 9 + k] = pos[k]; data[i * 9 + 3 + k] = size[k]; data[i * 9 + 6 + k] = rot[k] }
            }
            val albedo = color(opts(a, 2)["albedo"], floatArrayOf(0.7f, 0.7f, 0.7f), 1f)
            val rc = BakeNative.addBoxes(w.handle, data, list.size, albedo)
            if (rc < 0) addError("addBoxes", rc)
            true
        }
        // triangles that block and bounce light: addMesh(b, { vertices = [x, y, z, ...], indices = [a, b, c, ...], albedo = [r, g, b] }), indices count from 0
        def("addMesh") { a ->
            val w = world(pluginId, a) ?: return@def null
            val m = opts(a, 1)
            val v = doubles(m["vertices"]) ?: throw IllegalArgumentException("addMesh(bake, { vertices, indices }): vertices is a flat list of numbers")
            val idx = doubles(m["indices"]) ?: throw IllegalArgumentException("addMesh(bake, { vertices, indices }): indices is a flat list of numbers")
            if (v.size < 9 || v.size % 3 != 0 || idx.size < 3 || idx.size % 3 != 0) throw IllegalArgumentException("addMesh: vertices and indices come in threes")
            val rc = BakeNative.addMeshD(w.handle, v, idx, color(m["albedo"], floatArrayOf(0.7f, 0.7f, 0.7f), 1f))
            if (rc < 0) addError("addMesh", rc)
            true
        }
        // a light: addLight(b, { type = "sun", dir = [x, y, z] (the way the light travels), color = [r, g, b], intensity = 1 })
        //          addLight(b, { type = "point", pos = [x, y, z], color = [r, g, b], intensity = 1, range = 12 }) (range 0 = 1 / (1 + d^2), like the 3D scene)
        def("addLight") { a ->
            val w = world(pluginId, a) ?: return@def null
            val o = opts(a, 1)
            val type = (o["type"] as? String)?.lowercase() ?: "point"
            val col = color(o["color"], floatArrayOf(1f, 1f, 1f), 100f)
            val k = f(o["intensity"], 1f).coerceIn(0f, 100f)
            val c = floatArrayOf((col[0] * k).coerceAtMost(100f), (col[1] * k).coerceAtMost(100f), (col[2] * k).coerceAtMost(100f))
            val rc = when (type) {
                "sun", "directional" -> {
                    val d = vec(o["dir"]) ?: throw IllegalArgumentException("addLight: a sun needs dir [x, y, z], the way the light travels")
                    BakeNative.addLight(w.handle, 0, d, c, 0f)
                }
                "point" -> {
                    val pos = vec(o["pos"]) ?: throw IllegalArgumentException("addLight: a point light needs pos [x, y, z]")
                    BakeNative.addLight(w.handle, 1, pos, c, f(o["range"], 0f).coerceAtLeast(0f))
                }
                else -> throw IllegalArgumentException("addLight: type is \"sun\" or \"point\"")
            }
            if (rc < 0) addError("addLight", rc)
            true
        }
        // forgets everything that was added and the pictures; false while a bake runs
        def("clear") { a ->
            val w = world(pluginId, a) ?: return@def false
            val ok = BakeNative.clear(w.handle)
            if (ok) { w.names.clear(); w.pngs.clear() }
            ok
        }
        // starts the bake on a background thread and returns at once; true when it started, false when one is already running
        def("run") { a ->
            val w = world(pluginId, a) ?: return@def false
            val rc = BakeNative.start(w.handle, false)
            if (rc == 0) {
                w.reported = false
                w.pngs.clear()
                ScriptHost.log(pluginId, "bake: started, ${w.names.size} surfaces")
                true
            } else if (rc == -2) {
                false
            } else if (rc == -1) {
                throw IllegalStateException("bake: nothing to bake, add a surface with kb.bake.addSurface first")
            } else {
                throw IllegalStateException("bake: could not start the bake thread")
            }
        }
        // asks a running bake to stop at its next tile
        def("cancel") { a ->
            val w = world(pluginId, a) ?: return@def false
            BakeNative.cancel(w.handle)
            true
        }
        // { state = "empty" | "baking" | "ready" | "failed" | "cancelled", progress 0 to 1, ms, rays, mrays (million rays a second), triangles, threads, surfaces = [names], error }
        def("status") { a ->
            val w = world(pluginId, a) ?: return@def null
            val s = IntArray(4)
            BakeNative.status(w.handle, s)
            val st = DoubleArray(6)
            BakeNative.stats(w.handle, st)
            val state = s[0].coerceIn(0, 4)
            val err = BakeNative.errorText(w.handle)
            if (!w.reported && state >= 2) {
                w.reported = true
                val mr = if (s[3] > 0) st[0] / (s[3] / 1000.0) / 1e6 else 0.0
                when (state) {
                    2 -> ScriptHost.log(pluginId, "bake: done: ${w.names.size} surfaces, ${st[1].toInt()} triangles, ${String.format(java.util.Locale.US, "%.1f", st[0] / 1e6)} million rays in ${s[3]} ms (${String.format(java.util.Locale.US, "%.2f", mr)} million a second), ${st[3].toInt()} threads")
                    3 -> ScriptHost.log(pluginId, "bake: failed: ${err ?: "unknown error"}")
                    else -> ScriptHost.log(pluginId, "bake: cancelled")
                }
            }
            val out = LinkedHashMap<String, Any?>()
            out["state"] = stateNames[state]
            out["ready"] = state == 2
            out["progress"] = if (state == 2) 1.0 else if (s[2] > 0) (s[1].toDouble() / s[2].toDouble()).coerceIn(0.0, 1.0) else 0.0
            out["ms"] = s[3].toDouble()
            out["rays"] = st[0]
            out["mrays"] = if (s[3] > 0) st[0] / (s[3] / 1000.0) / 1e6 else 0.0
            out["triangles"] = st[1]
            out["threads"] = st[3]
            out["surfaces"] = w.names.keys.toList()
            if (err != null) out["error"] = err
            out
        }
        // texture(b, "floor"): puts the finished picture of that surface where the 3D scene finds it and returns its path, or nil when the bake is not ready.
        // Use it as material = { texture = path, unlit = true } on a plane (or a quad) that covers the same rectangle.
        def("texture") { a ->
            val w = world(pluginId, a) ?: return@def null
            val name = ScriptHost.fromJs(a.getOrNull(1)) as? String ?: throw IllegalArgumentException("texture(bake, name)")
            val png = pngOf(w, name) ?: return@def null
            GlTextureFiles.registerBytes(pluginId, texturePath(name), png)
            texturePath(name)
        }
        // save(b, "floor"): keeps the picture in the mod's files as bake_floor.png, so the next start can use load("floor") instead of baking again
        def("save") { a ->
            val w = world(pluginId, a) ?: return@def false
            val name = ScriptHost.fromJs(a.getOrNull(1)) as? String ?: throw IllegalArgumentException("save(bake, name)")
            val png = pngOf(w, name) ?: return@def false
            io.write(fileName(name), png)
            true
        }
        // load("floor"): the picture saved earlier, made known to the 3D scene; returns its path, or nil when there is no saved picture
        def("load") { a ->
            val name = ScriptHost.fromJs(a.getOrNull(0)) as? String ?: throw IllegalArgumentException("load(name)")
            if (!nameRule.matches(name)) throw IllegalArgumentException("load: the name uses Latin letters, digits, - and _ (up to 40 characters)")
            val bytes = io.read(fileName(name)) ?: return@def null
            GlTextureFiles.registerBytes(pluginId, texturePath(name), bytes)
            texturePath(name)
        }
        return p
    }

    private fun create(pluginId: String, o: Map<String, Any?>): Int? {
        if (worlds.values.count { it.owner == pluginId } >= MAX_PER_MOD) {
            throw IllegalStateException("bake: at most $MAX_PER_MOD bakes per mod, free one with kb.bake.destroy")
        }
        val sky = (ScriptHost.fromJs(o["sky"]) as? Map<*, *>)
        val top = color(sky?.get("top"), floatArrayOf(0f, 0f, 0f), 100f)
        val bottom = color(sky?.get("bottom"), floatArrayOf(0f, 0f, 0f), 100f)
        val amb = color(o["ambient"], floatArrayOf(0f, 0f, 0f), 100f)
        val cfg = floatArrayOf(
            f(o["samples"], 64f).coerceIn(1f, 4096f), f(o["bounces"], 2f).coerceIn(0f, 8f),
            f(o["threads"], 0f).coerceIn(0f, 8f), f(o["smooth"], 1f).coerceIn(0f, 4f),
            top[0], top[1], top[2], bottom[0], bottom[1], bottom[2], amb[0], amb[1], amb[2],
            f(o["exposure"], 1f).coerceIn(0f, 16f)
        )
        val h = BakeNative.create(cfg)
        if (h == 0L) return null
        val id = nextId++
        worlds[id] = BakeWorld(pluginId, h)
        ScriptHost.log(pluginId, "bake: bake $id, ${cfg[0].toInt()} samples, ${cfg[1].toInt()} bounces")
        return id
    }

    private fun world(pluginId: String, a: Array<Any?>): BakeWorld? {
        val id = int(a.getOrNull(0)) ?: return null
        val w = worlds[id] ?: return null
        return if (w.owner == pluginId && w.alive) w else null
    }

    /** The PNG of a finished surface (bottom row of the bake first, so it is turned over for the file), or null when the bake is not ready or has no such surface. */
    private fun pngOf(w: BakeWorld, name: String): ByteArray? {
        w.pngs[name]?.let { return it }
        val index = w.names[name] ?: return null
        val size = IntArray(2)
        if (!BakeNative.surfaceSize(w.handle, index, size)) return null
        val width = size[0]
        val height = size[1]
        val rgb = ByteArray(width * height * 3)
        if (!BakeNative.copyPixels(w.handle, index, rgb)) return null
        val argb = IntArray(width * height)
        for (y in 0 until height) {
            val row = height - 1 - y
            for (x in 0 until width) {
                val i = (y * width + x) * 3
                val r = rgb[i].toInt() and 255
                val g = rgb[i + 1].toInt() and 255
                val b = rgb[i + 2].toInt() and 255
                argb[row * width + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        val png = MeshTex.encodePng(width, height, argb)
        w.pngs[name] = png
        return png
    }

    private fun addError(what: String, rc: Int): Nothing {
        when (rc) {
            -2 -> throw IllegalStateException("bake: $what: a bake is running, add things after it finished")
            -3 -> throw IllegalStateException("bake: $what: too much (at most 32 surfaces, 1,048,576 texels in all, 400,000 triangles and 8 lights in one bake)")
            else -> throw IllegalArgumentException("bake: $what: bad numbers (not finite, out of range, a rectangle with no area, a colour outside 0 to 1, or a size outside 1 to 1024)")
        }
    }

    /** Texels along one side: the script's own number, or the length divided by the texel size and rounded up to a power of two (4 to 1024). */
    private fun sideOf(v: Any?, length: Float, texel: Float): Int {
        val given = (ScriptHost.fromJs(v) as? Number)?.toDouble()
        if (given != null && given.isFinite()) return given.toInt().coerceIn(1, 1024)
        val want = Math.ceil((length / texel).toDouble()).toInt().coerceIn(4, 1024)
        var n = 4
        while (n < want) n *= 2
        return n.coerceAtMost(1024)
    }

    private fun length(v: FloatArray): Float = Math.sqrt((v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).toDouble()).toFloat()

    // --- argument helpers: numbers cross the script boundary as Double, lists as List, tables as Map ---

    private fun opts(a: Array<Any?>, i: Int): Map<String, Any?> =
        (ScriptHost.fromJs(a.getOrNull(i)) as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()

    private fun int(v: Any?): Int? = (ScriptHost.fromJs(v) as? Number)?.toDouble()?.takeIf { it.isFinite() && it >= 0 && it <= Int.MAX_VALUE }?.toInt()

    private fun f(v: Any?, def: Float): Float {
        val x = (ScriptHost.fromJs(v) as? Number)?.toFloat() ?: return def
        return if (x.isFinite()) x else def
    }

    /** A colour [r, g, b] with every channel cut to 0 to [max]; [def] when the script gave none. */
    private fun color(v: Any?, def: FloatArray, max: Float): FloatArray {
        val c = vec(v) ?: return def
        return floatArrayOf(c[0].coerceIn(0f, max), c[1].coerceIn(0f, max), c[2].coerceIn(0f, max))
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

    /** A position or direction: [x, y, z] or { x = , y = , z = }. */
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
}
