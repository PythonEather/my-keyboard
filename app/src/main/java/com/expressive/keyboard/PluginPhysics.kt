package com.expressive.keyboard

import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2

/**
 * JNI side of kb_physics_jni.cpp (Jolt Physics). The library is loaded the first time a mod asks for physics,
 * so a mod that never does costs nothing. Keep this object and its method names in proguard-rules.pro.
 */
internal object PhysicsNative {
    val available: Boolean = try {
        System.loadLibrary("materialboard_jolt")
        true
    } catch (e: Throwable) {
        Log.w("PluginPhysics", "physics library could not be loaded: $e")
        false
    }

    @JvmStatic external fun create(maxBodies: Int, gx: Float, gy: Float, gz: Float): Long
    @JvmStatic external fun destroy(h: Long)
    @JvmStatic external fun setBackground(h: Long, on: Boolean)
    @JvmStatic external fun setSkipWait(h: Long, on: Boolean)
    @JvmStatic external fun setGravity(h: Long, x: Float, y: Float, z: Float)
    @JvmStatic external fun addBoxes(h: Long, data: FloatArray, count: Int, friction: Float, restitution: Float): Int
    @JvmStatic external fun addMesh(h: Long, verts: FloatArray, nVerts: Int, idx: IntArray, nTris: Int, friction: Float, restitution: Float): Int
    @JvmStatic external fun addMeshD(h: Long, verts: DoubleArray, idx: DoubleArray, friction: Float, restitution: Float): Int
    @JvmStatic external fun addBody(h: Long, shape: Int, a: Float, b: Float, c: Float, motion: Int, pos: FloatArray, rot: FloatArray, params: FloatArray): Int
    @JvmStatic external fun addCharacter(h: Long, radius: Float, height: Float, pos: FloatArray, slopeDeg: Float, stepHeight: Float): Int
    @JvmStatic external fun remove(h: Long, id: Int): Boolean
    @JvmStatic external fun characterMove(h: Long, id: Int, vx: Float, vz: Float, jump: Float): Boolean
    @JvmStatic external fun characterState(h: Long, id: Int, out: FloatArray): Boolean
    @JvmStatic external fun teleport(h: Long, id: Int, x: Float, y: Float, z: Float): Boolean
    @JvmStatic external fun setVelocity(h: Long, id: Int, x: Float, y: Float, z: Float): Boolean
    @JvmStatic external fun getVelocity(h: Long, id: Int, out: FloatArray): Boolean
    @JvmStatic external fun impulse(h: Long, id: Int, x: Float, y: Float, z: Float): Boolean
    @JvmStatic external fun moveKinematic(h: Long, id: Int, pos: FloatArray, rot: FloatArray, dt: Float): Boolean
    @JvmStatic external fun step(h: Long, dt: Float): Int
    @JvmStatic external fun poses(h: Long, ids: IntArray, n: Int, out: FloatArray): Int
    @JvmStatic external fun raycast(h: Long, ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float, maxDist: Float, out: FloatArray): Int
    @JvmStatic external fun drainContacts(h: Long, ids: IntArray, pts: FloatArray, max: Int): Int
    @JvmStatic external fun stats(h: Long, out: IntArray)
}

/** A body (or character) shown by an object of a 3D scene: after every step the keyboard moves the object itself, with no script round trip. */
private class SceneBinding(val id: Int, val layer: String, val obj: String, val offset: FloatArray, val rotate: Boolean)

private class PhysWorld(val owner: String, val handle: Long) {
    var alive = true
    val bindings = ArrayList<SceneBinding>()
    var maxBindings = 512
}

/**
 * kb.physics: the physics API of mods, the same for QuickJS and Lua. A world is a number; every call checks that the world
 * belongs to the mod and that every number is finite before anything reaches the native code. Limits: 4 worlds per mod,
 * 4096 bodies per world, scenery as one body (kb.physics.addBoxes) or a mesh.
 */
internal object PluginPhysics {
    private const val TAG = "PluginPhysics"
    private const val MAX_WORLDS_PER_MOD = 4
    private const val MAX_BODIES = 4096
    private val worlds = HashMap<Int, PhysWorld>()
    private var nextWorld = 1

    /**
     * 12.1.0 beta 19: loads the physics library (Jolt) on another thread. The library is loaded the first time a mod uses physics, and on the
     * Redmi 9C that took 217 ms on the main thread, in the middle of a game's world load (PhysicsNative.<clinit> in the slow-frame log).
     * Called when a script that mentions kb.physics starts, so the library is in long before the first call. Safe to call many times.
     */
    fun warmUp() {
        if (warming) return
        warming = true
        Thread({
            try {
                val t0 = SystemClock.elapsedRealtime()
                val ok = PhysicsNative.available
                libMs = SystemClock.elapsedRealtime() - t0
                // 12.1.0 beta 31: one world is made ahead here too (Jolt's one-time set-up and the world's own memory), so the game's own
                // kb.physics.create() takes it instead of spending 299 ms on the script thread (beta 30 report)
                if (ok && BetaPrefs.physicsSpareWorld && spare.get() == 0L && !PartGuard.isOffNow(PartGuard.PHYSICS)) {
                    val t1 = SystemClock.elapsedRealtime()
                    val h = PhysicsNative.create(SPARE_BODIES, 0f, -9.81f, 0f)
                    spareMs = SystemClock.elapsedRealtime() - t1
                    if (h != 0L && !spare.compareAndSet(0L, h)) PhysicsNative.destroy(h)
                }
            } catch (_: Throwable) {
                // the game's own create() then does the work, as before
            } finally {
                warming = false
            }
        }, "physics-warmup").apply { isDaemon = true; start() }
    }

    @Volatile private var warming = false

    /** 12.1.0 beta 31: a world made ahead on the warm-up thread (handle, 0 = none) with the default body limit; create() takes it when the mod asks for that limit. */
    private const val SPARE_BODIES = 2048
    private val spare = AtomicLong(0L)
    @Volatile private var libMs = -1L
    @Volatile private var spareMs = -1L
    @Volatile private var spareTaken = 0
    @Volatile private var createCalls = 0
    @Volatile private var createTotalMs = 0L
    @Volatile private var createMaxMs = 0L

    // 12.1.0 beta 35: where the time of kb.physics.addMesh goes (the beta 34 report: 270 ms and 132 ms in one call). "Reading" is turning the
    // script's lists into arrays, "native" is the call into Jolt, "lock" is the wait for another physics call that holds the lock.
    @Volatile private var meshCalls = 0
    @Volatile private var meshReadNs = 0L
    @Volatile private var meshReadMaxNs = 0L
    @Volatile private var meshNativeNs = 0L
    @Volatile private var meshNativeMaxNs = 0L
    @Volatile private var meshLast = ""
    @Volatile private var meshSlowest = ""
    @Volatile private var lockWaitNs = 0L
    @Volatile private var lockWaitMaxNs = 0L

    private fun noteMesh(readNs: Long, nativeNs: Long, verts: Int, tris: Int, detail: String) {
        meshCalls++
        meshReadNs += readNs
        if (readNs > meshReadMaxNs) {
            meshReadMaxNs = readNs
            meshSlowest = "$verts vertices, $tris triangles; $detail"
        }
        meshNativeNs += nativeNs
        if (nativeNs > meshNativeMaxNs) meshNativeMaxNs = nativeNs
        meshLast = "$verts vertices, $tris triangles"
    }

    /** Milliseconds with one decimal, from nanoseconds. */
    private fun tenths(ns: Long): String = ((ns / 100_000) / 10.0).toString()

    /** One of ART's runtime counters (Android 6+), 0 when the phone does not give it. */
    private fun gcStat(name: String): Long =
        try { android.os.Debug.getRuntimeStat(name)?.toLongOrNull() ?: 0L } catch (_: Throwable) { 0L }

    private fun noteLockWait(ns: Long) {
        lockWaitNs += ns
        if (ns > lockWaitMaxNs) lockWaitMaxNs = ns
    }

    private fun dropSpare() {
        val h = spare.getAndSet(0L)
        if (h != 0L && PhysicsNative.available) runCatching { PhysicsNative.destroy(h) }
    }

    /** The report line: what the warm-up thread did, and what the mods' create() calls cost on the script thread. Null until physics was asked for. */
    fun line(): String? {
        if (libMs < 0 && createCalls == 0) return null
        val mesh = if (meshCalls == 0) "" else
            "; addMesh: $meshCalls calls (last $meshLast), reading the lists " + (meshReadNs / 1_000_000) + " ms in total (longest " + (meshReadMaxNs / 1_000_000) +
            " ms), native call " + (meshNativeNs / 1_000_000) + " ms in total (longest " + (meshNativeMaxNs / 1_000_000) + " ms)" +
            (if (meshSlowest.isEmpty()) "" else "; slowest addMesh read: $meshSlowest")
        val lock = "; waiting for the physics lock " + (lockWaitNs / 1_000_000) + " ms in total (longest " + (lockWaitMaxNs / 1_000_000) + " ms)"
        return "Physics: library load " + (if (libMs >= 0) "$libMs ms" else "not measured") + " and a world made ahead " +
            (if (spareMs >= 0) "$spareMs ms" else "not made") + " on the warm-up thread, " + createCalls + " world(s) created by mods, " +
            "taking " + createTotalMs + " ms on the script thread (longest " + createMaxMs + " ms), " + spareTaken + " from the world made ahead" + mesh + lock
    }

    val available: Boolean get() = PhysicsNative.available

    /** 12.1.0 beta 5: the physics part failed. Every world is let go (their memory comes back); the guard decides if physics may run again. */
    private fun physicsFailed(t: Throwable) {
        Log.w(TAG, "physics engine failed", t)
        PartGuard.failNow(PartGuard.PHYSICS, t.javaClass.simpleName + ": " + (t.message ?: ""))
        releaseAll()
    }

    @Synchronized
    fun releaseAll() {
        for (e in worlds.entries.toList()) {
            e.value.alive = false
            if (PhysicsNative.available) runCatching { PhysicsNative.destroy(e.value.handle) }
        }
        worlds.clear()
        dropSpare()
    }

    /** A mod stopped or was removed: its worlds go with it. */
    @Synchronized
    fun release(pluginId: String) {
        val mine = worlds.entries.filter { it.value.owner == pluginId }
        for (e in mine) {
            e.value.alive = false
            if (PhysicsNative.available) PhysicsNative.destroy(e.value.handle)
            worlds.remove(e.key)
        }
        // nobody has a world any more: the one made ahead is let go too (the next game start makes another)
        if (worlds.isEmpty()) dropSpare()
    }

    /** The `kb.physics` table of one mod. */
    fun api(pluginId: String): LinkedHashMap<String, Any?> {
        val p = LinkedHashMap<String, Any?>()
        fun def(name: String, body: (Array<Any?>) -> Any?) {
            p[name] = ScriptBinding(name) { a ->
                if (!PhysicsNative.available) throw IllegalStateException("physics is not available on this build")
                if (PartGuard.isOffNow(PartGuard.PHYSICS)) throw IllegalStateException("physics is switched off after repeated failures (Diagnostics, Parts)")
                val lockAsked = System.nanoTime()
                try {
                    synchronized(this) { noteLockWait(System.nanoTime() - lockAsked); body(a) }
                } catch (e: Exception) {
                    // a mistake in the plugin's own call (a bad argument) is the plugin's business, not a failure of the physics part
                    throw e
                } catch (t: Throwable) {
                    // an error of the engine itself (out of memory, a broken native library): the part guard takes over
                    physicsFailed(t)
                    throw IllegalStateException("physics failed: " + (t.message ?: t.javaClass.simpleName))
                }
            }
        }
        def("create") { a -> create(pluginId, opts(a, 0)) }
        def("destroy") { a ->
            val w = world(pluginId, a) ?: return@def false
            PhysicsNative.destroy(w.handle); w.alive = false
            worlds.values.remove(w)
            true
        }
        def("gravity") { a ->
            val w = world(pluginId, a) ?: return@def false
            val g = vec(a.getOrNull(1)) ?: return@def false
            PhysicsNative.setGravity(w.handle, g[0], g[1], g[2]); true
        }
        // scenery: [{ pos, size (half sizes), rot }, ...] becomes ONE static body
        def("addBoxes") { a ->
            val w = world(pluginId, a) ?: return@def null
            val list = a.getOrNull(1).let { ScriptHost.fromJs(it) } as? List<*> ?: throw IllegalArgumentException("addBoxes(world, [{ pos, size, rot }, ...], { friction, restitution })")
            if (list.isEmpty() || list.size > 2048) throw IllegalArgumentException("addBoxes: 1 to 2048 boxes")
            val data = FloatArray(list.size * 9)
            for ((i, item) in list.withIndex()) {
                val m = item as? Map<*, *> ?: throw IllegalArgumentException("addBoxes: box $i is not a table")
                val pos = vec(m["pos"]) ?: throw IllegalArgumentException("addBoxes: box $i has no pos [x, y, z]")
                val size = vec(m["size"]) ?: throw IllegalArgumentException("addBoxes: box $i has no size [hx, hy, hz]")
                val rot = vec(m["rot"]) ?: floatArrayOf(0f, 0f, 0f)
                for (k in 0..2) { data[i * 9 + k] = pos[k]; data[i * 9 + 3 + k] = size[k]; data[i * 9 + 6 + k] = rot[k] }
            }
            val o = opts(a, 2)
            val id = PhysicsNative.addBoxes(w.handle, data, list.size, f(o["friction"], 0.6f), f(o["restitution"], 0f))
            if (id < 0) null else id
        }
        // a static triangle mesh (terrain, buildings): { vertices: [x, y, z, ...], indices: [a, b, c, ...] }
        def("addMesh") { a ->
            val w = world(pluginId, a) ?: return@def null
            val meshT0 = System.nanoTime()
            val cpu0 = android.os.Debug.threadCpuTimeNanos()
            val gcN0 = gcStat("art.gc.blocking-gc-count")
            val gcMs0 = gcStat("art.gc.blocking-gc-time")
            val m = opts(a, 1)
            // 12.1.0 beta 37: when both lists come packed from Lua (always, for a flat list of numbers), the native code converts and checks them
            val packedV = packedData(m["vertices"])
            val packedI = packedData(m["indices"])
            if (packedV != null && packedI != null) {
                if (packedV.size < 9 || packedV.size % 3 != 0 || packedI.size < 3 || packedI.size % 3 != 0) throw IllegalArgumentException("addMesh: vertices and indices come in threes")
                val o = opts(a, 2)
                val t1 = System.nanoTime()
                val id = PhysicsNative.addMeshD(w.handle, packedV, packedI, f(o["friction"], 0.6f), f(o["restitution"], 0f))
                if (id == -2) throw IllegalArgumentException("addMesh(world, { vertices, indices }): vertices and indices are flat lists of finite numbers")
                noteMesh(t1 - meshT0, System.nanoTime() - t1, packedV.size / 3, packedI.size / 3,
                    "converted in native code (${packedV.size} vertex numbers, ${packedI.size} indices; the native call includes the conversion)")
                return@def if (id < 0) null else id
            }
            val optsT = System.nanoTime()
            val v = numbers(m["vertices"]) ?: throw IllegalArgumentException("addMesh(world, { vertices, indices }): vertices is a flat list of numbers")
            val vertT = System.nanoTime()
            val idx = if (BetaPrefs.physicsFastConvert) {
                ints(m["indices"]) ?: throw IllegalArgumentException("addMesh(world, { vertices, indices }): indices is a flat list of numbers")
            } else {
                val ix = numbers(m["indices"]) ?: throw IllegalArgumentException("addMesh(world, { vertices, indices }): indices is a flat list of numbers")
                IntArray(ix.size) { ix[it].toInt() }
            }
            if (v.size < 9 || v.size % 3 != 0 || idx.size < 3 || idx.size % 3 != 0) throw IllegalArgumentException("addMesh: vertices and indices come in threes")
            val o = opts(a, 2)
            val meshT1 = System.nanoTime()
            val cpuNs = android.os.Debug.threadCpuTimeNanos() - cpu0
            val detail = "indices ${idx.size}; reading took options ${tenths(optsT - meshT0)} ms, vertices ${tenths(vertT - optsT)} ms, " +
                "indices ${tenths(meshT1 - vertT)} ms; this thread used ${tenths(cpuNs)} ms of processor in ${tenths(meshT1 - meshT0)} ms; " +
                "blocking GCs in the process meanwhile ${gcStat("art.gc.blocking-gc-count") - gcN0} (${gcStat("art.gc.blocking-gc-time") - gcMs0} ms)"
            val id = PhysicsNative.addMesh(w.handle, v, v.size / 3, idx, idx.size / 3, f(o["friction"], 0.6f), f(o["restitution"], 0f))
            noteMesh(meshT1 - meshT0, System.nanoTime() - meshT1, v.size / 3, idx.size / 3, detail)
            if (id < 0) null else id
        }
        def("addBody") { a ->
            val w = world(pluginId, a) ?: return@def null
            val o = opts(a, 1)
            val size = numbers(o["size"]) ?: throw IllegalArgumentException("addBody: size is required (box [hx, hy, hz], sphere [r], capsule [halfHeight, r], cylinder [halfHeight, r])")
            val shapeName = (o["shape"] as? String) ?: "box"
            val shape = when (shapeName) { "box" -> 0; "sphere" -> 1; "capsule" -> 2; "cylinder" -> 3; else -> throw IllegalArgumentException("addBody: unknown shape \"$shapeName\"") }
            val need = when (shape) { 0 -> 3; 1 -> 1; else -> 2 }
            if (size.size < need) throw IllegalArgumentException("addBody: $shapeName needs $need numbers in size")
            val motionName = (o["motion"] as? String) ?: "dynamic"
            val motion = when (motionName) { "static" -> 0; "dynamic" -> 1; "kinematic" -> 2; else -> throw IllegalArgumentException("addBody: unknown motion \"$motionName\"") }
            val pos = vec(o["pos"]) ?: floatArrayOf(0f, 0f, 0f)
            val rot = vec(o["rot"]) ?: floatArrayOf(0f, 0f, 0f)
            val params = floatArrayOf(
                f(o["friction"], 0.5f), f(o["restitution"], 0f), f(o["mass"], 0f),
                f(o["linearDamping"], 0.05f), f(o["angularDamping"], 0.05f),
                if (o["sensor"] == true) 1f else 0f, f(o["gravityFactor"], 1f),
            )
            val id = PhysicsNative.addBody(w.handle, shape, size[0], size.getOrElse(1) { 0f }, size.getOrElse(2) { 0f }, motion, pos, rot, params)
            if (id < 0) return@def null
            bind(w, id, o["bind"], rotate = true)
            id
        }
        // a character that walks on the scenery (slopes, stairs, moving ground); its position is its feet
        def("addCharacter") { a ->
            val w = world(pluginId, a) ?: return@def null
            val o = opts(a, 1)
            val pos = vec(o["pos"]) ?: floatArrayOf(0f, 0f, 0f)
            val id = PhysicsNative.addCharacter(w.handle, f(o["radius"], 0.3f), f(o["height"], 1.8f), pos, f(o["maxSlope"], 50f), f(o["stepHeight"], 0.4f))
            if (id < 0) return@def null
            bind(w, id, o["bind"], rotate = false)
            id
        }
        def("remove") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            w.bindings.removeAll { it.id == id }
            PhysicsNative.remove(w.handle, id)
        }
        // character: wanted horizontal velocity (m/s) and a jump speed (m/s up, 0 = no jump); gravity and ground contact are handled inside
        def("move") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            PhysicsNative.characterMove(w.handle, id, f(a.getOrNull(2), 0f), f(a.getOrNull(3), 0f), f(a.getOrNull(4), 0f))
        }
        def("state") { a ->
            val w = world(pluginId, a) ?: return@def null
            val id = int(a.getOrNull(1)) ?: return@def null
            val out = FloatArray(7)
            if (!PhysicsNative.characterState(w.handle, id, out)) return@def null
            mapOf(
                "pos" to listOf(out[0], out[1], out[2]),
                "velocity" to listOf(out[3], out[4], out[5]),
                "onGround" to (out[6] == 1f),
                "tooSteep" to (out[6] == 2f),
            )
        }
        def("teleport") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            val p = vec(a.getOrNull(2)) ?: return@def false
            PhysicsNative.teleport(w.handle, id, p[0], p[1], p[2])
        }
        def("setVelocity") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            val v = vec(a.getOrNull(2)) ?: return@def false
            PhysicsNative.setVelocity(w.handle, id, v[0], v[1], v[2])
        }
        def("velocity") { a ->
            val w = world(pluginId, a) ?: return@def null
            val id = int(a.getOrNull(1)) ?: return@def null
            val out = FloatArray(3)
            if (PhysicsNative.getVelocity(w.handle, id, out)) listOf(out[0], out[1], out[2]) else null
        }
        def("impulse") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            val v = vec(a.getOrNull(2)) ?: return@def false
            PhysicsNative.impulse(w.handle, id, v[0], v[1], v[2])
        }
        // a kinematic body (door, platform, lift) is moved to a pose over dt seconds, and pushes what it meets
        def("kinematic") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            val pos = vec(a.getOrNull(2)) ?: return@def false
            val rot = vec(a.getOrNull(3)) ?: floatArrayOf(0f, 0f, 0f)
            PhysicsNative.moveKinematic(w.handle, id, pos, rot, f(a.getOrNull(4), 1f / 60f))
        }
        // advances the world by dt seconds (fixed 1/60 s steps inside, at most 5 per call) and moves the bound scene objects
        def("step") { a ->
            val w = world(pluginId, a) ?: return@def 0
            val n = PhysicsNative.step(w.handle, f(a.getOrNull(1), 1f / 60f))
            if (n > 0) syncScene(w)
            n
        }
        def("pose") { a ->
            val w = world(pluginId, a) ?: return@def null
            val id = int(a.getOrNull(1)) ?: return@def null
            val out = FloatArray(7)
            if (PhysicsNative.poses(w.handle, intArrayOf(id), 1, out) != 1) return@def null
            val e = euler(out[3], out[4], out[5], out[6])
            mapOf("pos" to listOf(out[0], out[1], out[2]), "rot" to listOf(e[0], e[1], e[2]))
        }
        def("raycast") { a ->
            val w = world(pluginId, a) ?: return@def null
            val o = vec(a.getOrNull(1)) ?: return@def null
            val d = vec(a.getOrNull(2)) ?: return@def null
            val out = FloatArray(7)
            val id = PhysicsNative.raycast(w.handle, o[0], o[1], o[2], d[0], d[1], d[2], f(a.getOrNull(3), 100f), out)
            if (id < 0) null else mapOf(
                "id" to id, "distance" to out[0],
                "normal" to listOf(out[1], out[2], out[3]), "point" to listOf(out[4], out[5], out[6]),
            )
        }
        // contacts that began since the last call: [{ a, b, point }]
        def("contacts") { a ->
            val w = world(pluginId, a) ?: return@def emptyList<Any?>()
            val ids = IntArray(512)
            val pts = FloatArray(768)
            val n = PhysicsNative.drainContacts(w.handle, ids, pts, 256)
            List(n) { i -> mapOf("a" to ids[i * 2], "b" to ids[i * 2 + 1], "point" to listOf(pts[i * 3], pts[i * 3 + 1], pts[i * 3 + 2])) }
        }
        def("stats") { a ->
            val w = world(pluginId, a) ?: return@def null
            val out = IntArray(3)
            PhysicsNative.stats(w.handle, out)
            mapOf("bodies" to out[0], "characters" to out[1], "active" to out[2])
        }
        return p
    }

    // ------------------------------------------------------------------------------------------------

    private fun create(pluginId: String, o: Map<String, Any?>): Int? {
        if (worlds.values.count { it.owner == pluginId } >= MAX_WORLDS_PER_MOD) throw IllegalStateException("physics: at most $MAX_WORLDS_PER_MOD worlds per mod")
        val g = vec(o["gravity"]) ?: floatArrayOf(0f, -9.81f, 0f)
        val max = (o["maxBodies"] as? Number)?.toInt()?.coerceIn(16, MAX_BODIES) ?: 2048
        val t0 = SystemClock.elapsedRealtime()
        var h = if (max == SPARE_BODIES) spare.getAndSet(0L) else 0L
        val fromSpare = h != 0L
        if (fromSpare) PhysicsNative.setGravity(h, g[0], g[1], g[2])
        else h = PhysicsNative.create(max, g[0], g[1], g[2])
        val took = SystemClock.elapsedRealtime() - t0
        createCalls++
        createTotalMs += took
        if (took > createMaxMs) createMaxMs = took
        if (fromSpare) spareTaken++
        if (h == 0L) return null
        PhysicsNative.setBackground(h, BetaPrefs.physicsBgMesh)
        PhysicsNative.setSkipWait(h, BetaPrefs.physicsBgMesh && BetaPrefs.physicsStepNoWait)
        val id = nextWorld++
        worlds[id] = PhysWorld(pluginId, h)
        return id
    }

    private fun world(pluginId: String, a: Array<Any?>): PhysWorld? {
        val id = int(a.getOrNull(0)) ?: return null
        val w = worlds[id] ?: return null
        return if (w.owner == pluginId && w.alive) w else null
    }

    private fun bind(w: PhysWorld, id: Int, spec: Any?, rotate: Boolean) {
        val m = ScriptHost.fromJs(spec) as? Map<*, *> ?: return
        val layer = m["layer"] as? String ?: return
        val obj = m["object"] as? String ?: return
        if (w.bindings.size >= w.maxBindings) return
        w.bindings += SceneBinding(id, layer, obj, vec(m["offset"]) ?: floatArrayOf(0f, 0f, 0f), rotate && m["rotate"] != false)
    }

    /** One scene patch per layer with every bound object's new pose: `kb.scene` is not called once per object. */
    private fun syncScene(w: PhysWorld) {
        if (w.bindings.isEmpty()) return
        val n = w.bindings.size
        val ids = IntArray(n) { w.bindings[it].id }
        val out = FloatArray(n * 7)
        PhysicsNative.poses(w.handle, ids, n, out)
        val perLayer = LinkedHashMap<String, LinkedHashMap<String, Any?>>()
        for ((i, b) in w.bindings.withIndex()) {
            val o = i * 7
            if (out[o + 6] == 0f && out[o] == 0f && out[o + 1] == 0f && out[o + 2] == 0f) continue  // the body is gone
            val item = LinkedHashMap<String, Any?>()
            item["pos"] = listOf(out[o] + b.offset[0], out[o + 1] + b.offset[1], out[o + 2] + b.offset[2])
            if (b.rotate) {
                val e = euler(out[o + 3], out[o + 4], out[o + 5], out[o + 6])
                item["rot"] = listOf(e[0], e[1], e[2])
            }
            perLayer.getOrPut(b.layer) { LinkedHashMap() }[b.obj] = item
        }
        for ((layer, objects) in perLayer) {
            GlSupport.patchScene(GlSupport.liveKey(w.owner, layer), mapOf("objects" to objects))
        }
    }

    /** Quaternion -> degrees [x, y, z] in the order of the 3D scene (R = Ry * Rx * Rz, see Mat4.rotation). */
    fun euler(qx: Float, qy: Float, qz: Float, qw: Float): FloatArray {
        val n = kotlin.math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw)
        if (n < 1e-8f) return floatArrayOf(0f, 0f, 0f)
        val x = qx / n; val y = qy / n; val z = qz / n; val w = qw / n
        val r02 = 2f * (x * z + y * w)
        val r10 = 2f * (x * y + z * w)
        val r11 = 1f - 2f * (x * x + z * z)
        val r12 = 2f * (y * z - x * w)
        val r20 = 2f * (x * z - y * w)
        val r22 = 1f - 2f * (x * x + y * y)
        val k = (180.0 / PI).toFloat()
        val sx = (-r12).coerceIn(-1f, 1f)
        val ex = asin(sx)
        return if (abs(sx) > 0.999999f) {
            // looking straight up or down: the turn around Y and Z cannot be told apart, all of it goes to Y
            floatArrayOf(ex * k, atan2(-r20, 1f - 2f * (y * y + z * z)) * k, 0f)
        } else {
            floatArrayOf(ex * k, atan2(r02, r22) * k, atan2(r10, r11) * k)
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

    /** 12.1.0 beta 37: the numbers of a packed list as they are (no copy), null when the value is not a packed list of numbers. */
    private fun packedData(v: Any?): DoubleArray? = (ScriptHost.fromJs(v) as? PackedNumbers)?.data

    private fun numbers(v: Any?): FloatArray? {
        val list = ScriptHost.fromJs(v) as? List<*> ?: return null
        if (list is PackedNumbers && BetaPrefs.physicsFastConvert) {
            // 12.1.0 alpha 33: one pass (convert and test), not a copy and then a second loop
            val d = list.data
            val out = FloatArray(d.size)
            for (i in d.indices) {
                val x = d[i].toFloat()
                if (!x.isFinite()) return null
                out[i] = x
            }
            return out
        }
        if (list is PackedNumbers) {
            val packed = list.toFloatArray()
            for (x in packed) if (!x.isFinite()) return null
            return packed
        }
        val out = FloatArray(list.size)
        for (i in list.indices) {
            val x = (list[i] as? Number)?.toFloat() ?: return null
            if (!x.isFinite()) return null
            out[i] = x
        }
        return out
    }

    /** 12.1.0 alpha 33: a flat list of whole numbers (mesh indices) as an int array in one pass, null when an item is not a finite number. */
    private fun ints(v: Any?): IntArray? {
        val list = ScriptHost.fromJs(v) as? List<*> ?: return null
        if (list is PackedNumbers) {
            val d = list.data
            val out = IntArray(d.size)
            for (i in d.indices) {
                val x = d[i]
                if (!x.isFinite()) return null
                out[i] = x.toInt()
            }
            return out
        }
        val out = IntArray(list.size)
        for (i in list.indices) {
            val x = (list[i] as? Number)?.toDouble() ?: return null
            if (!x.isFinite()) return null
            out[i] = x.toInt()
        }
        return out
    }

    private fun vec(v: Any?): FloatArray? = numbers(v)?.takeIf { it.size >= 3 }?.copyOf(3)
}
