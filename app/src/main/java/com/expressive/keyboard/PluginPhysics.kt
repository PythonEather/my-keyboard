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
    @JvmStatic external fun replaceBoxes(h: Long, id: Int, data: FloatArray, count: Int): Boolean
    @JvmStatic external fun replaceMesh(h: Long, id: Int, verts: FloatArray, nVerts: Int, idx: IntArray, nTris: Int): Boolean
    /** Moves, turns and resizes a static body from its first shape: [data] is position, size factors, turn. */
    @JvmStatic external fun poseStatic(h: Long, id: Int, data: FloatArray): Boolean
    /** [out]: centre and half sizes of the space a static body fills. */
    @JvmStatic external fun staticBounds(h: Long, id: Int, out: FloatArray): Boolean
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
    // 12.2.0 beta 86: the rest of Jolt (see kb_physics.h for the layout of every array)
    @JvmStatic external fun bodyInfo(h: Long, id: Int, out: FloatArray): Boolean
    @JvmStatic external fun snapshot(h: Long, ids: IntArray, out: FloatArray, max: Int): Int
    @JvmStatic external fun setProp(h: Long, id: Int, prop: Int, x: Float, y: Float, z: Float): Boolean
    @JvmStatic external fun forceAt(h: Long, id: Int, fx: Float, fy: Float, fz: Float, px: Float, py: Float, pz: Float, impulse: Boolean): Boolean
    @JvmStatic external fun drainContactsEx(h: Long, ids: IntArray, vals: FloatArray, max: Int): Int
    @JvmStatic external fun recentContacts(h: Long, ids: IntArray, vals: FloatArray, max: Int): Int
    @JvmStatic external fun raycastAll(h: Long, ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float, maxDist: Float, ids: IntArray, out: FloatArray, max: Int): Int
    @JvmStatic external fun overlapSphere(h: Long, x: Float, y: Float, z: Float, r: Float, ids: IntArray, max: Int): Int
    @JvmStatic external fun addHull(h: Long, pts: FloatArray, n: Int, motion: Int, pos: FloatArray, rot: FloatArray, params: FloatArray): Int
    @JvmStatic external fun addCompound(h: Long, boxes: FloatArray, count: Int, motion: Int, pos: FloatArray, rot: FloatArray, params: FloatArray): Int
    @JvmStatic external fun addConstraint(h: Long, type: Int, a: Int, b: Int, p: FloatArray): Int
    @JvmStatic external fun removeConstraint(h: Long, id: Int): Boolean
    @JvmStatic external fun constraintCmd(h: Long, id: Int, cmd: Int, x: Float): Boolean
    @JvmStatic external fun constraintInfo(h: Long, id: Int, meta: IntArray, v: FloatArray): Boolean
    @JvmStatic external fun listConstraints(h: Long, ids: IntArray, meta: IntArray, vals: FloatArray, max: Int): Int
    @JvmStatic external fun addVehicle(h: Long, body: Int, kind: Int, wheels: FloatArray, n: Int, params: FloatArray): Int
    @JvmStatic external fun vehicleDrive(h: Long, id: Int, forward: Float, steer: Float, left: Float, right: Float, brake: Float, hand: Float): Boolean
    @JvmStatic external fun vehicleState(h: Long, id: Int, out: FloatArray, maxWheels: Int): Int
    @JvmStatic external fun removeVehicle(h: Long, id: Int): Boolean
    @JvmStatic external fun listVehicles(h: Long, ids: IntArray, meta: IntArray, max: Int): Int
}

/** A body (or character) shown by an object of a 3D scene: after every step the keyboard moves the object itself, with no script round trip. */
private class SceneBinding(val id: Int, val layer: String, val obj: String, val offset: FloatArray, val rotate: Boolean)

private class PhysWorld(val owner: String, val handle: Long) {
    var alive = true
    val bindings = ArrayList<SceneBinding>()
    var maxBindings = 512
    val follow = ColliderFollow()
    val terrains = ArrayList<TerrainBody>()
    // 12.3.0 beta 65: digs wait here until the chunks are rebuilt: x, y, z, radius of what has to wake
    val wakes = ArrayList<FloatArray>()
    var terrainBuiltAt = 0L
    /** The body of the objects added in the Studio, -1 when there is none. */
    var addedBody = -1
    // 12.3.0 beta 55: kept from call to call, so a step or a ray leaves nothing behind
    var stampEdits = -1
    var stampLayout = -1
    var stampScenes = -1
    var stampBounds = -1
    var send: ColliderFollow.Send? = null
    val layerKeys = HashMap<String, String>()
}

/** 12.3.0 beta 42: one terrain in a world: a static mesh body for each chunk. */
private class TerrainBody(val live: DugTerrain.Live, val pos: FloatArray, val scale: FloatArray, val friction: Float, val restitution: Float) {
    val ids = IntArray(live.chunkVersion.size) { -1 }
    val seen = IntArray(live.chunkVersion.size) { -1 }
    var path = ""
    var move: SceneTerrain.Move? = null
    var moveStamp = ""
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

    // 12.3.0 beta 2: output buffers reused from call to call, so a call made every frame leaves no new arrays behind.
    // Only used under this object's lock, and every result is copied out of them before the call returns.
    private val contactIds = IntArray(512)
    private val contactPoints = FloatArray(768)
    private val contactValues = FloatArray(2048)
    private val oneId = IntArray(1)
    private val small = FloatArray(7)
    private val bodyRow = FloatArray(28)
    private val snapshotIds by lazy { IntArray(1500) }
    private val snapshotValues by lazy { FloatArray(1500 * 28) }
    private val vehicleValues by lazy { FloatArray(4 + 12 * 16) }
    private var syncIds = IntArray(0)
    private var syncPoses = FloatArray(0)
    private val rayFrom = FloatArray(3)
    private val rayDir = FloatArray(3)
    private val syncTurn = FloatArray(3)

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

    private fun buildTerrain(w: PhysWorld, t: TerrainBody) {
        val version = t.live.version
        for (c in t.ids.indices) {
            if (t.seen[c] >= t.live.chunkVersion[c]) continue
            if (t.ids[c] >= 0) PhysicsNative.remove(w.handle, t.ids[c])
            val (v, i) = Terrain.chunkCollision(t.live.data, c, t.pos, t.scale)
            t.move?.all(v)
            t.ids[c] = PhysicsNative.addMesh(w.handle, v, v.size / 3, i, i.size / 3, t.friction, t.restitution)
            t.seen[c] = version
            EngineCounters.chunkBuilds.incrementAndGet()
        }
    }

    /**
     * 12.3.0 beta 42: rebuilds the chunk bodies of a terrain that changed, and wakes the bodies within [radius] of (x, y, z),
     * so a sleeping tank drops into a new hole.
     */
    fun terrainChanged(pluginId: String, live: DugTerrain.Live, x: Float, y: Float, z: Float, radius: Float) {
        if (!PhysicsNative.available) return
        synchronized(this) {
            EngineCounters.digs.incrementAndGet()
            for (w in worlds.values) {
                if (w.owner != pluginId || !w.alive || w.terrains.none { it.live === live }) continue
                addWake(w.wakes, x, y, z, radius)
                // the first dig after a quiet moment is built at once, the ones that follow closely are merged
                if (System.nanoTime() - w.terrainBuiltAt >= TERRAIN_GAP_NS) flushTerrain(w) else EngineCounters.digsHeld.incrementAndGet()
            }
        }
    }

    private const val TERRAIN_GAP_NS = 60_000_000L
    private const val MAX_WAKES = 16

    private fun addWake(list: ArrayList<FloatArray>, x: Float, y: Float, z: Float, r: Float) {
        fun covers(a: FloatArray, b: FloatArray): Boolean {
            val dx = a[0] - b[0]; val dy = a[1] - b[1]; val dz = a[2] - b[2]
            return Math.sqrt((dx * dx + dy * dy + dz * dz).toDouble()) + b[3] <= a[3]
        }
        val next = floatArrayOf(x, y, z, r)
        if (list.any { covers(it, next) }) return
        list.removeAll { covers(next, it) }
        list.add(next)
        if (list.size <= MAX_WAKES) return
        // too many places: one sphere around all of them
        val cx = list.sumOf { it[0].toDouble() }.toFloat() / list.size
        val cy = list.sumOf { it[1].toDouble() }.toFloat() / list.size
        val cz = list.sumOf { it[2].toDouble() }.toFloat() / list.size
        val all = list.maxOf {
            val dx = it[0] - cx; val dy = it[1] - cy; val dz = it[2] - cz
            Math.sqrt((dx * dx + dy * dy + dz * dz).toDouble()).toFloat() + it[3]
        }
        list.clear()
        list.add(floatArrayOf(cx, cy, cz, all))
    }

    /** Rebuilds the chunk bodies that digs changed and wakes what rests near them. Only under this object's lock. */
    private fun flushTerrain(w: PhysWorld) {
        if (w.wakes.isEmpty() || !w.alive) return
        val near = IntArray(256)
        for (s in w.wakes) {
            val n = PhysicsNative.overlapSphere(w.handle, s[0], s[1], s[2], s[3], near, near.size)
            for (k in 0 until Math.min(n, near.size)) PhysicsNative.setProp(w.handle, near[k], 9, 1f, 0f, 0f)
        }
        w.wakes.clear()
        for (t in w.terrains) {
            t.move = SceneTerrain.move(w.owner, SceneTerrain.Ref(t.path, t.pos, t.scale))
            buildTerrain(w, t)
        }
        w.terrainBuiltAt = System.nanoTime()
    }

    /** The `kb.physics` table of one mod. */
    fun api(
        pluginId: String,
        terrainOf: ((String) -> DugTerrain.Live)? = null,
        placeOf: ((Any?) -> Pair<FloatArray, FloatArray>)? = null
    ): LinkedHashMap<String, Any?> {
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
            if (id >= 0) w.follow.add(ColliderFollow.Rec(id, boxes = data).also { rec ->
                val all = ColliderFollow.link(o)
                rec.links = Array(list.size) { ColliderFollow.link(list[it] as? Map<*, *>) ?: all }
            })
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
                if (id >= 0) w.follow.add(ColliderFollow.Rec(id, verts = packedV.copyOf(), indices = packedI.copyOf()).also { meshLinks(it, m, o) })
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
            if (id >= 0) w.follow.add(ColliderFollow.Rec(id, verts = v.copyOf(), indices = idx.copyOf()).also { meshLinks(it, m, o) })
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
            if (motion == 0) followBody(w, id, pos, rot, ColliderFollow.link(o))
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
        // 12.3.0 beta 42: addTerrain(world, path, { pos, scale }, { friction, restitution }): collision that follows digging
        def("addTerrain") { a ->
            val w = world(pluginId, a) ?: return@def false
            val path = a.getOrNull(1) as? String ?: throw IllegalArgumentException("addTerrain(world, path, { pos, scale }): path is a terrain file")
            val live = terrainOf?.invoke(path) ?: return@def false
            val (pos, scale) = placeOf?.invoke(a.getOrNull(2)) ?: return@def false
            val o = opts(a, 3)
            w.terrains.removeAll { t ->
                val same = t.live === live && t.pos.contentEquals(pos)
                if (same) for (id in t.ids) if (id >= 0) PhysicsNative.remove(w.handle, id)
                same
            }
            val t = TerrainBody(live, pos, scale, f(o["friction"], 0.6f), f(o["restitution"], 0f))
            t.path = WorldFiles.cleanPath(path) ?: path
            t.move = SceneTerrain.move(pluginId, SceneTerrain.Ref(t.path, pos, scale))
            w.terrains.add(t)
            buildTerrain(w, t)
            t.ids.all { it >= 0 }
        }
        def("remove") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            w.bindings.removeAll { it.id == id }
            w.follow.recs.remove(id)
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
            val out = small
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
            val out = small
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
            // a step may wait a moment for more digs; every other call rebuilds first
            val w = world(pluginId, a, mayWait = true) ?: return@def 0
            follow(pluginId, w)
            val n = PhysicsNative.step(w.handle, f(a.getOrNull(1), 1f / 60f))
            if (n > 0) syncScene(w)
            n
        }
        def("pose") { a ->
            val w = world(pluginId, a) ?: return@def null
            val id = int(a.getOrNull(1)) ?: return@def null
            val out = small
            oneId[0] = id
            if (PhysicsNative.poses(w.handle, oneId, 1, out) != 1) return@def null
            val e = euler(out[3], out[4], out[5], out[6])
            mapOf("pos" to listOf(out[0], out[1], out[2]), "rot" to listOf(e[0], e[1], e[2]))
        }
        // 12.3.0 beta 2: many poses in one call, as one flat list: x, y, z, rx, ry, rz, found (1 or 0) for every id, in the order asked
        def("poses") { a ->
            val w = world(pluginId, a) ?: return@def DoubleArray(0)
            val ids = ints(a.getOrNull(1)) ?: return@def DoubleArray(0)
            val n = ids.size
            if (n > MAX_BODIES) throw IllegalArgumentException("poses(world, ids): at most $MAX_BODIES ids")
            if (n == 0) return@def DoubleArray(0)
            val raw = FloatArray(n * 7)
            PhysicsNative.poses(w.handle, ids, n, raw)
            val out = DoubleArray(n * 7)
            for (i in 0 until n) {
                val o = i * 7
                // the native side leaves all zeros for an id with no body; a real body's quaternion is never all zeros
                if (raw[o + 3] == 0f && raw[o + 4] == 0f && raw[o + 5] == 0f && raw[o + 6] == 0f) continue
                val e = euler(raw[o + 3], raw[o + 4], raw[o + 5], raw[o + 6])
                for (k in 0..2) { out[o + k] = raw[o + k].toDouble(); out[o + 3 + k] = e[k].toDouble() }
                out[o + 6] = 1.0
            }
            out
        }
        def("raycast") { a ->
            val w = world(pluginId, a) ?: return@def null
            follow(pluginId, w)
            val o = rayFrom
            val d = rayDir
            if (!vecInto(a.getOrNull(1), o) || !vecInto(a.getOrNull(2), d)) return@def null
            val out = small
            val id = PhysicsNative.raycast(w.handle, o[0], o[1], o[2], d[0], d[1], d[2], f(a.getOrNull(3), 100f), out)
            if (id < 0) null else mapOf(
                "id" to id, "distance" to out[0],
                "normal" to listOf(out[1], out[2], out[3]), "point" to listOf(out[4], out[5], out[6]),
            )
        }
        // contacts that began since the last call: [{ a, b, point }]
        def("contacts") { a ->
            val w = world(pluginId, a) ?: return@def emptyList<Any?>()
            val ids = contactIds
            val pts = contactPoints
            val n = PhysicsNative.drainContacts(w.handle, ids, pts, 256)
            if (n <= 0) emptyList<Any?>() else List(n) { i -> mapOf("a" to ids[i * 2], "b" to ids[i * 2 + 1], "point" to listOf(pts[i * 3], pts[i * 3 + 1], pts[i * 3 + 2])) }
        }
        def("stats") { a ->
            val w = world(pluginId, a) ?: return@def null
            val out = IntArray(3)
            PhysicsNative.stats(w.handle, out)
            mapOf("bodies" to out[0], "characters" to out[1], "active" to out[2])
        }

        // ======== 12.2.0 beta 86: the rest of Jolt ========
        // what a body is right now: { id, kind, motion, shape, mass, pos, rot, velocity, angularVelocity, active, sensor, friction, restitution, halfExtents, linearDamping, angularDamping, gravityFactor }
        def("body") { a ->
            val w = world(pluginId, a) ?: return@def null
            val id = int(a.getOrNull(1)) ?: return@def null
            val o = bodyRow
            if (!PhysicsNative.bodyInfo(w.handle, id, o)) null else bodyMap(id, o)
        }
        // every body and character of the world (static scenery included unless { moving = true })
        def("snapshot") { a ->
            val w = world(pluginId, a) ?: return@def emptyList<Any?>()
            val movingOnly = opts(a, 1)["moving"] == true
            val ids = snapshotIds
            val out = snapshotValues
            val n = PhysicsNative.snapshot(w.handle, ids, out, 1500)
            val list = ArrayList<Any?>()
            for (i in 0 until n) {
                val o = bodyRow
                out.copyInto(o, 0, i * 28, i * 28 + 28)
                if (movingOnly && o[1] == 0f) continue
                list.add(bodyMap(ids[i], o))
            }
            list
        }
        fun prop(name: String, code: Int, vector: Boolean) {
            def(name) { a ->
                val w = world(pluginId, a) ?: return@def false
                val id = int(a.getOrNull(1)) ?: return@def false
                if (vector) {
                    val v = vec(a.getOrNull(2)) ?: return@def false
                    PhysicsNative.setProp(w.handle, id, code, v[0], v[1], v[2])
                } else {
                    val raw = ScriptHost.fromJs(a.getOrNull(2))
                    val x = if (raw is Boolean) (if (raw) 1f else 0f) else f(raw, 0f)
                    PhysicsNative.setProp(w.handle, id, code, x, 0f, 0f)
                }
            }
        }
        prop("setFriction", 0, false)
        prop("setRestitution", 1, false)
        prop("setLinearDamping", 2, false)
        prop("setAngularDamping", 3, false)
        prop("setGravityFactor", 4, false)
        prop("setAngularVelocity", 5, true)
        prop("addForce", 6, true)          // lasts for the next step only: call it every frame
        prop("addTorque", 7, true)
        prop("angularImpulse", 8, true)
        prop("setRotation", 10, true)      // euler degrees
        prop("allowSleeping", 11, false)
        prop("setMaxSpeed", 12, false)
        prop("setMaxSpin", 13, false)
        prop("setSensor", 14, false)
        def("wake") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            PhysicsNative.setProp(w.handle, id, 9, 1f, 0f, 0f)
        }
        def("sleep") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            PhysicsNative.setProp(w.handle, id, 9, 0f, 0f, 0f)
        }
        // changes a body to "static", "dynamic" or "kinematic"
        def("setMotion") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            val m = when (ScriptHost.fromJs(a.getOrNull(2)) as? String) { "static" -> 0f; "dynamic" -> 1f; "kinematic" -> 2f; else -> throw IllegalArgumentException("setMotion(world, id, \"static\" | \"dynamic\" | \"kinematic\")") }
            PhysicsNative.setProp(w.handle, id, 15, m, 0f, 0f)
        }
        // a force or an impulse at a point of the world (so it also turns the body)
        def("forceAt") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            val fo = vec(a.getOrNull(2)) ?: return@def false
            val p = vec(a.getOrNull(3)) ?: return@def false
            PhysicsNative.forceAt(w.handle, id, fo[0], fo[1], fo[2], p[0], p[1], p[2], false)
        }
        def("impulseAt") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            val fo = vec(a.getOrNull(2)) ?: return@def false
            val p = vec(a.getOrNull(3)) ?: return@def false
            PhysicsNative.forceAt(w.handle, id, fo[0], fo[1], fo[2], p[0], p[1], p[2], true)
        }
        // contacts that began since the last call (the same queue as contacts), with { a, b, point, normal, depth, speed }
        def("contactsDetailed") { a ->
            val w = world(pluginId, a) ?: return@def emptyList<Any?>()
            val ids = contactIds
            val v = contactValues
            val n = PhysicsNative.drainContactsEx(w.handle, ids, v, 256)
            if (n <= 0) emptyList<Any?>() else List(n) { i -> contactMap(ids[i * 2], ids[i * 2 + 1], v, i * 8) }
        }
        // every body on a ray, nearest first: raycastAll(world, origin, direction, maxDistance, maxHits)
        def("raycastAll") { a ->
            val w = world(pluginId, a) ?: return@def emptyList<Any?>()
            follow(pluginId, w)
            val o = vec(a.getOrNull(1)) ?: return@def emptyList<Any?>()
            val d = vec(a.getOrNull(2)) ?: return@def emptyList<Any?>()
            val max = (int(a.getOrNull(4)) ?: 32).coerceIn(1, 256)
            val ids = IntArray(max)
            val out = FloatArray(max * 7)
            val n = PhysicsNative.raycastAll(w.handle, o[0], o[1], o[2], d[0], d[1], d[2], f(a.getOrNull(3), 100f), ids, out, max)
            List(n) { i ->
                mapOf("id" to ids[i], "distance" to out[i * 7],
                    "normal" to listOf(out[i * 7 + 1], out[i * 7 + 2], out[i * 7 + 3]), "point" to listOf(out[i * 7 + 4], out[i * 7 + 5], out[i * 7 + 6]))
            }
        }
        // the ids of the bodies that touch a sphere: overlapSphere(world, center, radius, maxBodies)
        def("overlapSphere") { a ->
            val w = world(pluginId, a) ?: return@def emptyList<Any?>()
            follow(pluginId, w)
            val c = vec(a.getOrNull(1)) ?: return@def emptyList<Any?>()
            val max = (int(a.getOrNull(3)) ?: 64).coerceIn(1, 1024)
            val ids = IntArray(max)
            val n = PhysicsNative.overlapSphere(w.handle, c[0], c[1], c[2], f(a.getOrNull(2), 1f), ids, max)
            List(n) { ids[it] }
        }
        // a convex body from points: { points = [x, y, z, ...], motion, pos, rot, friction, mass, ... }
        def("addHull") { a ->
            val w = world(pluginId, a) ?: return@def null
            val o = opts(a, 1)
            val pts = numbers(o["points"]) ?: throw IllegalArgumentException("addHull(world, { points = [x, y, z, ...] }): points is a flat list of numbers")
            if (pts.size < 12 || pts.size % 3 != 0 || pts.size > 12288) throw IllegalArgumentException("addHull: 4 to 4096 points, three numbers each")
            val motion = motionOf(o, "addHull")
            val pos = vec(o["pos"]) ?: floatArrayOf(0f, 0f, 0f)
            val rot = vec(o["rot"]) ?: floatArrayOf(0f, 0f, 0f)
            val id = PhysicsNative.addHull(w.handle, pts, pts.size / 3, motion, pos, rot, bodyParams(o))
            if (id < 0) return@def null
            bind(w, id, o["bind"], rotate = true)
            if (motion == 0) followBody(w, id, pos, rot, ColliderFollow.link(o))
            id
        }
        // one body made of boxes: { boxes = [{ pos, size, rot }, ...], motion, pos, rot, friction, mass, ... }
        def("addCompound") { a ->
            val w = world(pluginId, a) ?: return@def null
            val o = opts(a, 1)
            val list = ScriptHost.fromJs(o["boxes"]) as? List<*> ?: throw IllegalArgumentException("addCompound(world, { boxes = [{ pos, size, rot }, ...] })")
            if (list.isEmpty() || list.size > 2048) throw IllegalArgumentException("addCompound: 1 to 2048 boxes")
            val data = FloatArray(list.size * 9)
            for ((i, item) in list.withIndex()) {
                val m = item as? Map<*, *> ?: throw IllegalArgumentException("addCompound: box $i is not a table")
                val pos = vec(m["pos"]) ?: throw IllegalArgumentException("addCompound: box $i has no pos [x, y, z]")
                val size = vec(m["size"]) ?: throw IllegalArgumentException("addCompound: box $i has no size [hx, hy, hz]")
                val rot = vec(m["rot"]) ?: floatArrayOf(0f, 0f, 0f)
                for (k in 0..2) { data[i * 9 + k] = pos[k]; data[i * 9 + 3 + k] = size[k]; data[i * 9 + 6 + k] = rot[k] }
            }
            val motion = motionOf(o, "addCompound")
            val pos = vec(o["pos"]) ?: floatArrayOf(0f, 0f, 0f)
            val rot = vec(o["rot"]) ?: floatArrayOf(0f, 0f, 0f)
            val id = PhysicsNative.addCompound(w.handle, data, list.size, motion, pos, rot, bodyParams(o))
            if (id < 0) return@def null
            bind(w, id, o["bind"], rotate = true)
            if (motion == 0) followBody(w, id, pos, rot, ColliderFollow.link(o))
            id
        }
        // joins two bodies: { type = "fixed" | "point" | "hinge" | "slider" | "distance" | "cone" | "swingtwist", a, b (nothing = the world), point, axis, limits = [min, max],
        // point2, friction, angle (cone), swing = [normal, plane], twist = [min, max] }. Angles in degrees, the anchor and the axis in world space as the bodies stand now
        def("addConstraint") { a ->
            val w = world(pluginId, a) ?: return@def null
            val o = opts(a, 1)
            val type = when (o["type"] as? String) {
                "fixed" -> 0; "point" -> 1; "hinge" -> 2; "slider" -> 3; "distance" -> 4; "cone" -> 5; "swingtwist" -> 6
                else -> throw IllegalArgumentException("addConstraint: type is fixed, point, hinge, slider, distance, cone or swingtwist")
            }
            val ia = int(o["a"]) ?: throw IllegalArgumentException("addConstraint: a is the id of a body")
            val ib = int(o["b"]) ?: -1
            val p = FloatArray(16)
            val pt = vec(o["point"]) ?: floatArrayOf(0f, 0f, 0f)
            val ax = vec(o["axis"]) ?: floatArrayOf(0f, 1f, 0f)
            for (k in 0..2) { p[k] = pt[k]; p[3 + k] = ax[k] }
            var flags = 0
            val lim = numbers(o["limits"])
            if (lim != null && lim.size >= 2) { p[9] = lim[0]; p[10] = lim[1]; flags = flags or 1 }
            val p2 = vec(o["point2"])
            if (p2 != null) { for (k in 0..2) p[12 + k] = p2[k]; flags = flags or 2 }
            p[11] = f(o["friction"], 0f)
            if (type == 5) p[9] = f(o["angle"], 30f)
            if (type == 6) {
                val sw = numbers(o["swing"]); val tw = numbers(o["twist"])
                p[9] = sw?.getOrNull(0) ?: 45f; p[10] = sw?.getOrNull(1) ?: 45f
                p[11] = tw?.getOrNull(0) ?: -45f; p[12] = tw?.getOrNull(1) ?: 45f
            }
            p[15] = flags.toFloat()
            val id = PhysicsNative.addConstraint(w.handle, type, ia, ib, p)
            if (id < 0) null else id
        }
        def("removeConstraint") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            PhysicsNative.removeConstraint(w.handle, id)
        }
        def("constraintEnable") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            PhysicsNative.constraintCmd(w.handle, id, 0, if (ScriptHost.fromJs(a.getOrNull(2)) == false) 0f else 1f)
        }
        // a motor of a hinge (radians per second) or a slider (metres per second); no speed (nil) switches it off
        def("motor") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            val raw = ScriptHost.fromJs(a.getOrNull(2))
            if (raw == null) PhysicsNative.constraintCmd(w.handle, id, 1, 0f) else PhysicsNative.constraintCmd(w.handle, id, 2, f(raw, 0f))
        }
        def("constraint") { a ->
            val w = world(pluginId, a) ?: return@def null
            val id = int(a.getOrNull(1)) ?: return@def null
            val meta = IntArray(4)
            val v = FloatArray(1)
            if (!PhysicsNative.constraintInfo(w.handle, id, meta, v)) null else constraintMap(id, meta, 0, v[0])
        }
        // a car or a tank on a dynamic body: { body, kind = "wheeled" | "tracked", wheels = [{ pos, radius, width, suspension = [min, max], spring = [hz, damping],
        // steer (degrees), brake, handbrake, driven, side = "left" | "right" }], engine = { torque, maxRPM, ratio } }. The body is made with addBody (mass matters)
        def("addVehicle") { a ->
            val w = world(pluginId, a) ?: return@def null
            val o = opts(a, 1)
            val body = int(o["body"]) ?: throw IllegalArgumentException("addVehicle: body is the id of a dynamic body made with addBody")
            val kind = when ((o["kind"] as? String) ?: "wheeled") { "wheeled" -> 0; "tracked" -> 1; else -> throw IllegalArgumentException("addVehicle: kind is wheeled or tracked") }
            val list = ScriptHost.fromJs(o["wheels"]) as? List<*> ?: throw IllegalArgumentException("addVehicle: wheels is a list of { pos, radius, ... } (2 to 16 wheels)")
            if (list.size < 2 || list.size > 16) throw IllegalArgumentException("addVehicle: 2 to 16 wheels")
            val data = FloatArray(list.size * 16)
            for ((i, item) in list.withIndex()) {
                val m = ScriptHost.fromJs(item) as? Map<*, *> ?: throw IllegalArgumentException("addVehicle: wheel $i is not a table")
                val pos = vec(m["pos"]) ?: throw IllegalArgumentException("addVehicle: wheel $i has no pos [x, y, z] (in the body's own space)")
                val sus = numbers(m["suspension"])
                val spr = numbers(m["spring"])
                val b = i * 16
                data[b] = pos[0]; data[b + 1] = pos[1]; data[b + 2] = pos[2]
                data[b + 3] = f(m["radius"], 0.4f); data[b + 4] = f(m["width"], 0.3f)
                data[b + 5] = sus?.getOrNull(0) ?: 0.3f; data[b + 6] = sus?.getOrNull(1) ?: 0.5f
                data[b + 7] = spr?.getOrNull(0) ?: 1.5f; data[b + 8] = spr?.getOrNull(1) ?: 0.5f
                data[b + 9] = f(m["steer"], 0f); data[b + 10] = f(m["brake"], 1500f); data[b + 11] = f(m["handbrake"], 4000f)
                data[b + 12] = if (m["driven"] == true) 1f else 0f
                data[b + 13] = if ((m["side"] as? String) == "right") 1f else 0f
            }
            val eng = ScriptHost.fromJs(o["engine"]) as? Map<*, *>
            val params = floatArrayOf(f(eng?.get("torque"), 0f), f(eng?.get("maxRPM"), 0f), f(eng?.get("ratio"), 0f), 0f, 0f, 0f, 0f, 0f)
            val id = PhysicsNative.addVehicle(w.handle, body, kind, data, list.size, params)
            if (id < 0) null else id
        }
        // wheeled: { forward = -1..1, steer = -1..1, brake = 0..1, handbrake = 0..1 }. tracked: { forward = -1..1, left = -1..1, right = -1..1, brake = 0..1 }
        // (a track ratio of 1 follows the throttle, -1 runs the other way; 0 counts as 1)
        def("driveVehicle") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            val o = opts(a, 2)
            PhysicsNative.vehicleDrive(w.handle, id, f(o["forward"], 0f), f(o["steer"], 0f), f(o["left"], 1f), f(o["right"], 1f), f(o["brake"], 0f), f(o["handbrake"], 0f))
        }
        // { rpm, gear, speed, wheels = [{ pos, rot, spin, steer, suspension, contact }] }
        def("vehicleState") { a ->
            val w = world(pluginId, a) ?: return@def null
            val id = int(a.getOrNull(1)) ?: return@def null
            val out = vehicleValues
            val n = PhysicsNative.vehicleState(w.handle, id, out, 16)
            if (n < 0) null else vehicleMap(out, n)
        }
        def("removeVehicle") { a ->
            val w = world(pluginId, a) ?: return@def false
            val id = int(a.getOrNull(1)) ?: return@def false
            PhysicsNative.removeVehicle(w.handle, id)
        }
        return p
    }

    // ------------------------------------------------------------------------------------------------

    // ------------------------------------------------------------------------------------------------
    // 12.2.0 beta 86

    private val motionNames = arrayOf("static", "dynamic", "kinematic")
    private val shapeNames = arrayOf("box", "sphere", "capsule", "cylinder", "hull", "compound", "mesh", "other", "wrapped")

    private fun bodyMap(id: Int, o: FloatArray): Map<String, Any?> {
        val e = euler(o[7], o[8], o[9], o[10])
        return mapOf(
            "id" to id,
            "kind" to (if (o[0] == 2f) "character" else "body"),
            "motion" to motionNames.getOrElse(o[1].toInt()) { "static" },
            "shape" to shapeNames.getOrElse(o[2].toInt()) { "other" },
            "mass" to o[3],
            "pos" to listOf(o[4], o[5], o[6]),
            "rot" to listOf(e[0], e[1], e[2]),
            "velocity" to listOf(o[11], o[12], o[13]),
            "angularVelocity" to listOf(o[14], o[15], o[16]),
            "active" to (o[17] > 0.5f),
            "sensor" to (o[18] > 0.5f),
            "friction" to o[19],
            "restitution" to o[20],
            "halfExtents" to listOf(o[21], o[22], o[23]),
            "linearDamping" to o[24],
            "angularDamping" to o[25],
            "gravityFactor" to o[26],
        )
    }

    private fun contactMap(a: Int, b: Int, v: FloatArray, at: Int): Map<String, Any?> = mapOf(
        "a" to a, "b" to b,
        "point" to listOf(v[at], v[at + 1], v[at + 2]),
        "normal" to listOf(v[at + 3], v[at + 4], v[at + 5]),
        "depth" to v[at + 6], "speed" to v[at + 7],
    )

    private val constraintNames = arrayOf("fixed", "point", "hinge", "slider", "distance", "cone", "swingtwist")

    private fun constraintMap(id: Int, meta: IntArray, at: Int, value: Float): Map<String, Any?> = mapOf(
        "id" to id, "type" to constraintNames.getOrElse(meta[at]) { "other" }, "a" to meta[at + 1], "b" to meta[at + 2],
        "enabled" to (meta[at + 3] == 1), "value" to value,
    )

    private fun vehicleMap(out: FloatArray, n: Int): Map<String, Any?> {
        val wheels = List(n) { i ->
            val b = 4 + i * 12
            val e = euler(out[b + 3], out[b + 4], out[b + 5], out[b + 6])
            mapOf("pos" to listOf(out[b], out[b + 1], out[b + 2]), "rot" to listOf(e[0], e[1], e[2]),
                "spin" to out[b + 7], "steer" to out[b + 8], "suspension" to out[b + 9], "contact" to (out[b + 10] > 0.5f))
        }
        return mapOf("rpm" to out[0], "gear" to out[1].toInt(), "speed" to out[2], "wheels" to wheels)
    }

    private fun motionOf(o: Map<String, Any?>, fn: String): Int = when ((o["motion"] as? String) ?: "dynamic") {
        "static" -> 0; "dynamic" -> 1; "kinematic" -> 2
        else -> throw IllegalArgumentException("$fn: unknown motion \"${o["motion"]}\"")
    }

    private fun bodyParams(o: Map<String, Any?>): FloatArray = floatArrayOf(
        f(o["friction"], 0.5f), f(o["restitution"], 0f), f(o["mass"], 0f),
        f(o["linearDamping"], 0.05f), f(o["angularDamping"], 0.05f),
        if (o["sensor"] == true) 1f else 0f, f(o["gravityFactor"], 1f),
    )

    // ---- for MCP (read only): what the running games' physics worlds hold. [project] is a part of the plugin id that owns the world
    private fun pick(project: String, worldId: Int): List<Map.Entry<Int, PhysWorld>> =
        worlds.entries.filter { it.value.alive && (worldId <= 0 || it.key == worldId) && (project.isEmpty() || it.value.owner.contains(project, ignoreCase = true)) }.sortedBy { it.key }

    private fun mcpNone(project: String, worldId: Int): String? {
        if (!PhysicsNative.available) return "Physics is not available on this build."
        if (pick(project, worldId).isEmpty()) {
            val all = worlds.entries.filter { it.value.alive }
            return if (all.isEmpty()) "No physics world is running now. A world exists while a game that uses kb.physics runs (play_project, or the user playing in the Studio)."
            else "No physics world matches. Running now: " + all.sortedBy { it.key }.joinToString("; ") { "world ${it.key} of \"${it.value.owner}\"" } + "."
        }
        return null
    }

    private fun fx(v: Float): String = String.format(java.util.Locale.US, "%.2f", v)
    private fun fx3(a: Float, b: Float, c: Float): String = "(${fx(a)}, ${fx(b)}, ${fx(c)})"

    private fun bodyLine(id: Int, o: FloatArray): String {
        val what = if (o[0] == 2f) "character" else motionNames.getOrElse(o[1].toInt()) { "?" } + " " + shapeNames.getOrElse(o[2].toInt()) { "other" }
        val e = euler(o[7], o[8], o[9], o[10])
        return "id $id $what, mass ${fx(o[3])}, pos ${fx3(o[4], o[5], o[6])}, rot ${fx3(e[0], e[1], e[2])}, velocity ${fx3(o[11], o[12], o[13])}, " +
            "spin ${fx3(o[14], o[15], o[16])}, ${if (o[17] > 0.5f) "active" else "asleep"}${if (o[18] > 0.5f) ", sensor" else ""}, friction ${fx(o[19])}, " +
            "restitution ${fx(o[20])}, damping ${fx(o[24])}/${fx(o[25])}, gravity x${fx(o[26])}, half size ${fx3(o[21], o[22], o[23])}"
    }

    fun mcpSnapshot(project: String, worldId: Int, limit: Int, includeStatic: Boolean): String = synchronized(this) {
        mcpNone(project, worldId)?.let { return@synchronized it }
        val sb = StringBuilder()
        for (e in pick(project, worldId)) {
            val st = IntArray(3)
            PhysicsNative.stats(e.value.handle, st)
            sb.append("World ${e.key} of \"${e.value.owner}\": ${st[0]} bodies, ${st[1]} characters, ${st[2]} active.\n")
            val ids = IntArray(1500)
            val out = FloatArray(1500 * 28)
            val n = PhysicsNative.snapshot(e.value.handle, ids, out, 1500)
            var shown = 0
            var hidden = 0
            for (i in 0 until n) {
                val o = FloatArray(28) { out[i * 28 + it] }
                if ((!includeStatic && o[1] == 0f) || shown >= limit) { hidden++; continue }
                shown++
                sb.append(bodyLine(ids[i], o)).append('\n')
            }
            if (hidden > 0) sb.append("($hidden more not shown: static bodies are skipped unless include_static is true, and at most $limit lines are listed.)\n")
        }
        sb.toString()
    }

    fun mcpContacts(project: String, worldId: Int, limit: Int): String = synchronized(this) {
        mcpNone(project, worldId)?.let { return@synchronized it }
        val sb = StringBuilder()
        for (e in pick(project, worldId)) {
            val ids = IntArray(limit * 2)
            val v = FloatArray(limit * 8)
            val n = PhysicsNative.recentContacts(e.value.handle, ids, v, limit)
            sb.append("World ${e.key} of \"${e.value.owner}\": ${if (n == 0) "no contact has begun yet" else "the last $n contacts that began, oldest first"}.\n")
            for (i in 0 until n) {
                val o = i * 8
                sb.append("bodies ${ids[i * 2]} and ${ids[i * 2 + 1]} at ${fx3(v[o], v[o + 1], v[o + 2])}, normal ${fx3(v[o + 3], v[o + 4], v[o + 5])}, depth ${fx(v[o + 6])}, approach speed ${fx(v[o + 7])} m/s\n")
            }
        }
        sb.toString()
    }

    fun mcpRaycast(project: String, worldId: Int, origin: FloatArray, dir: FloatArray, maxDist: Float, all: Boolean): String = synchronized(this) {
        mcpNone(project, worldId)?.let { return@synchronized it }
        val sb = StringBuilder()
        for (e in pick(project, worldId)) {
            val ids = IntArray(32)
            val out = FloatArray(32 * 7)
            val n = PhysicsNative.raycastAll(e.value.handle, origin[0], origin[1], origin[2], dir[0], dir[1], dir[2], maxDist, ids, out, if (all) 32 else 1)
            sb.append("World ${e.key}: ${if (n == 0) "the ray hits nothing" else "$n hit(s), nearest first"}.\n")
            for (i in 0 until n) {
                val o = i * 7
                sb.append("body ${ids[i]} at distance ${fx(out[o])}, point ${fx3(out[o + 4], out[o + 5], out[o + 6])}, normal ${fx3(out[o + 1], out[o + 2], out[o + 3])}\n")
            }
        }
        sb.toString()
    }

    fun mcpOverlap(project: String, worldId: Int, center: FloatArray, radius: Float): String = synchronized(this) {
        mcpNone(project, worldId)?.let { return@synchronized it }
        val sb = StringBuilder()
        for (e in pick(project, worldId)) {
            val ids = IntArray(64)
            val n = PhysicsNative.overlapSphere(e.value.handle, center[0], center[1], center[2], radius, ids, 64)
            sb.append("World ${e.key}: ${if (n == 0) "no body touches the sphere" else "$n body(ies) touch the sphere"}.\n")
            for (i in 0 until n) {
                val o = FloatArray(28)
                if (PhysicsNative.bodyInfo(e.value.handle, ids[i], o)) sb.append(bodyLine(ids[i], o)).append('\n') else sb.append("body ${ids[i]}\n")
            }
        }
        sb.toString()
    }

    fun mcpVehicles(project: String, worldId: Int): String = synchronized(this) {
        mcpNone(project, worldId)?.let { return@synchronized it }
        val sb = StringBuilder()
        for (e in pick(project, worldId)) {
            val h = e.value.handle
            val vids = IntArray(32)
            val vmeta = IntArray(64)
            val nv = PhysicsNative.listVehicles(h, vids, vmeta, 32)
            val cids = IntArray(64)
            val cmeta = IntArray(256)
            val cvals = FloatArray(64)
            val nc = PhysicsNative.listConstraints(h, cids, cmeta, cvals, 64)
            sb.append("World ${e.key} of \"${e.value.owner}\": $nv vehicle(s), $nc constraint(s).\n")
            for (i in 0 until nv) {
                val out = FloatArray(4 + 12 * 16)
                val n = PhysicsNative.vehicleState(h, vids[i], out, 16)
                sb.append("vehicle ${vids[i]} (${if (vmeta[i * 2] == 0) "wheeled" else "tracked"}) on body ${vmeta[i * 2 + 1]}: rpm ${fx(out[0])}, gear ${out[1].toInt()}, speed ${fx(out[2])} m/s, $n wheels\n")
                for (k in 0 until maxOf(n, 0)) {
                    val b = 4 + k * 12
                    sb.append("  wheel $k pos ${fx3(out[b], out[b + 1], out[b + 2])}, spin ${fx(out[b + 7])} rad, steer ${fx(out[b + 8])} rad, suspension ${fx(out[b + 9])} m, ${if (out[b + 10] > 0.5f) "on the ground" else "in the air"}\n")
                }
            }
            for (i in 0 until nc) {
                val m = constraintMap(cids[i], cmeta, i * 4, cvals[i])
                sb.append("constraint ${m["id"]} ${m["type"]} between ${m["a"]} and ${if ((m["b"] as Int) < 0) "the world" else m["b"].toString()}, ${if (m["enabled"] == true) "on" else "off"}")
                if (m["type"] == "hinge") sb.append(", angle ${fx(cvals[i])} rad") else if (m["type"] == "slider") sb.append(", position ${fx(cvals[i])} m")
                sb.append('\n')
            }
        }
        sb.toString()
    }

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

    private fun world(pluginId: String, a: Array<Any?>, mayWait: Boolean = false): PhysWorld? {
        val id = int(a.getOrNull(0)) ?: return null
        val w = worlds[id] ?: return null
        if (w.owner != pluginId || !w.alive) return null
        if (w.wakes.isNotEmpty() && (!mayWait || System.nanoTime() - w.terrainBuiltAt >= TERRAIN_GAP_NS)) flushTerrain(w)
        return w
    }

    private fun bind(w: PhysWorld, id: Int, spec: Any?, rotate: Boolean) {
        val m = ScriptHost.fromJs(spec) as? Map<*, *> ?: return
        val layer = m["layer"] as? String ?: return
        val obj = m["object"] as? String ?: return
        if (w.bindings.size >= w.maxBindings) return
        w.bindings += SceneBinding(id, layer, obj, vec(m["offset"]) ?: floatArrayOf(0f, 0f, 0f), rotate && m["rotate"] != false)
    }

    /** A single static body is followed by the space it really fills, whatever its shape. */
    private fun followBody(w: PhysWorld, id: Int, pos: FloatArray, rot: FloatArray, link: String?) {
        val b = FloatArray(6)
        if (!PhysicsNative.staticBounds(w.handle, id, b)) return
        w.follow.add(ColliderFollow.Rec(
            id, boxes = floatArrayOf(b[0], b[1], b[2], b[3], b[4], b[5], 0f, 0f, 0f),
            origin = floatArrayOf(pos[0], pos[1], pos[2], rot[0], rot[1], rot[2])
        ).also { it.links = arrayOf(link) })
    }

    private fun meshLinks(rec: ColliderFollow.Rec, mesh: Map<String, Any?>, opts: Map<String, Any?>) {
        val link = ColliderFollow.link(mesh) ?: ColliderFollow.link(opts)
        if (link != null) rec.links = arrayOf(link) else rec.terrain = SceneTerrain.refOf(mesh)
    }

    /** Terrain bodies and the objects added in the Studio. */
    private fun followScene(pluginId: String, w: PhysWorld) {
        val edits = SceneEdits.version
        val layout = SceneEdits.layout
        val scenes = SceneStore.generation
        val bounds = SceneBounds.version
        if (edits == w.stampEdits && layout == w.stampLayout && scenes == w.stampScenes && bounds == w.stampBounds) return
        if (SceneEdits.has(pluginId) && SceneStore.states(pluginId).isEmpty()) return   // asked again
        w.stampEdits = edits
        w.stampLayout = layout
        w.stampScenes = scenes
        w.stampBounds = bounds
        for (t in w.terrains) {
            val move = SceneTerrain.move(pluginId, SceneTerrain.Ref(t.path, t.pos, t.scale))
            val now = move?.let { "${it.to.pos.contentToString()}${it.to.rot.contentToString()}${it.to.scale.contentToString()}${it.gone}" }.orEmpty()
            if (now == t.moveStamp) continue
            t.moveStamp = now
            t.move = move
            t.seen.fill(-1)
            buildTerrain(w, t)
        }
        val boxes = ColliderFollow.addedBoxes(pluginId)
        if (boxes == null) {
            if (w.addedBody >= 0) { PhysicsNative.remove(w.handle, w.addedBody); w.addedBody = -1 }
        } else if (w.addedBody < 0) {
            w.addedBody = PhysicsNative.addBoxes(w.handle, boxes, boxes.size / 9, 0.6f, 0f)
        } else PhysicsNative.replaceBoxes(w.handle, w.addedBody, boxes, boxes.size / 9)
    }

    /** 12.3.0 beta 51: moves the scenery with the objects the creator edited. */
    private fun follow(pluginId: String, w: PhysWorld) {
        followScene(pluginId, w)
        val send = w.send ?: object : ColliderFollow.Send {
            override fun boxes(rec: ColliderFollow.Rec, data: FloatArray) {
                PhysicsNative.replaceBoxes(w.handle, rec.id, data, data.size / 9)
            }
            override fun pose(rec: ColliderFollow.Rec, data: FloatArray) {
                PhysicsNative.poseStatic(w.handle, rec.id, data)
            }
            override fun mesh(rec: ColliderFollow.Rec, verts: FloatArray, idx: IntArray) {
                PhysicsNative.replaceMesh(w.handle, rec.id, verts, verts.size / 3, idx, idx.size / 3)
            }
        }.also { w.send = it }
        w.follow.sync(pluginId, send)
    }

    /** One scene patch per layer with every bound object's new pose: `kb.scene` is not called once per object. */
    private fun syncScene(w: PhysWorld) {
        if (w.bindings.isEmpty()) return
        val n = w.bindings.size
        if (syncIds.size < n) { syncIds = IntArray(n); syncPoses = FloatArray(n * 7) }
        val ids = syncIds
        for (i in 0 until n) ids[i] = w.bindings[i].id
        val out = syncPoses
        PhysicsNative.poses(w.handle, ids, n, out)
        var perLayer: LinkedHashMap<String, LinkedHashMap<String, Any?>>? = null
        for (i in 0 until n) {
            val b = w.bindings[i]
            val o = i * 7
            if (out[o + 6] == 0f && out[o] == 0f && out[o + 1] == 0f && out[o + 2] == 0f) continue  // the body is gone
            val x = out[o] + b.offset[0]
            val y = out[o + 1] + b.offset[1]
            val z = out[o + 2] + b.offset[2]
            val e = if (b.rotate) syncTurn.also { eulerInto(out[o + 3], out[o + 4], out[o + 5], out[o + 6], it) } else null
            // 12.3.0 beta 54: a resting body's object is already in place, so it is not marked as changed
            if (SceneStore.holds(w.layerKeys.getOrPut(b.layer) { GlSupport.liveKey(w.owner, b.layer) }, b.obj, x, y, z, e)) continue
            val item = LinkedHashMap<String, Any?>()
            item["pos"] = listOf(x, y, z)
            if (e != null) item["rot"] = listOf(e[0], e[1], e[2])
            val layers = perLayer ?: LinkedHashMap<String, LinkedHashMap<String, Any?>>().also { perLayer = it }
            layers.getOrPut(b.layer) { LinkedHashMap() }[b.obj] = item
        }
        perLayer?.let { layers ->
            for ((layer, objects) in layers) GlSupport.patchScene(GlSupport.liveKey(w.owner, layer), mapOf("objects" to objects))
        }
    }

    /** Quaternion -> degrees [x, y, z] in the order of the 3D scene (R = Ry * Rx * Rz, see Mat4.rotation). */
    fun euler(qx: Float, qy: Float, qz: Float, qw: Float): FloatArray = FloatArray(3).also { eulerInto(qx, qy, qz, qw, it) }

    private fun eulerInto(qx: Float, qy: Float, qz: Float, qw: Float, out: FloatArray) {
        val n = kotlin.math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw)
        if (n < 1e-8f) { out[0] = 0f; out[1] = 0f; out[2] = 0f; return }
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
        out[0] = ex * k
        if (abs(sx) > 0.999999f) {
            // looking straight up or down: the turn around Y and Z cannot be told apart, all of it goes to Y
            out[1] = atan2(-r20, 1f - 2f * (y * y + z * z)) * k
            out[2] = 0f
        } else {
            out[1] = atan2(r02, r22) * k
            out[2] = atan2(r10, r11) * k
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

    /** Like [vec], but into [out] and with no array made. False when [v] is not at least three finite numbers. */
    private fun vecInto(v: Any?, out: FloatArray): Boolean {
        val list = ScriptHost.fromJs(v) as? List<*> ?: return false
        if (list.size < 3) return false
        val packed = (list as? PackedNumbers)?.data
        for (i in 0 until list.size) {
            val x = if (packed != null) packed[i].toFloat() else (ScriptHost.fromJs(list[i]) as? Number)?.toFloat() ?: return false
            if (!x.isFinite()) return false
            if (i < 3) out[i] = x
        }
        return true
    }
}
