package com.expressive.keyboard

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/*
 * The part of the built-in 3D engine that sits between a mod and the GL thread: the live state of every scene (what
 * kb.scene(id, patch) changes), which files of the plugin a scene may read, and the background used when a scene layer
 * has no shader of its own. No Android classes here, so it is unit-tested on a plain JVM.
 */

object SceneHost {
    /** A scene layer without a `frag` gets this. The renderer recognises it and draws no background at all (the layer's `clear` colour shows). */
    const val BACKGROUND_MARK = "// scene: no background shader"
    const val BACKGROUND_FRAG = BACKGROUND_MARK + "\nprecision mediump float;\nvoid main() { discard; }\n"

    fun isDefaultBackground(frag: String): Boolean = frag.startsWith(BACKGROUND_MARK)
}

/** 12.3.0 beta 51: world settings a creator set in the Studio, by plugin id. They win over what the game's code says. */
internal object SceneWorld {
    /** The creator's choices (studio/world.json). */
    private val kept = ConcurrentHashMap<String, Map<String, Any?>>()
    private val safe = ConcurrentHashMap<String, Boolean>()
    /** What is laid over the scenes: [kept], with [SafeGraphics.OFF] on top for a plugin in safe graphics. */
    private val map = ConcurrentHashMap<String, Map<String, Any?>>()

    fun of(pluginId: String): Map<String, Any?>? = map[pluginId]

    /** True when something changed (the scenes then have to be drawn again). */
    @Synchronized fun set(pluginId: String, world: Map<String, Any?>?): Boolean {
        if (world.isNullOrEmpty()) kept.remove(pluginId) else kept[pluginId] = world
        return lay(pluginId)
    }

    @Synchronized fun setSafe(pluginId: String, on: Boolean): Boolean {
        if (on) safe[pluginId] = true else safe.remove(pluginId)
        return lay(pluginId)
    }

    private fun lay(pluginId: String): Boolean {
        val own = kept[pluginId]
        val over = if (safe.containsKey(pluginId)) own.orEmpty() + SafeGraphics.OFF else own
        if (over == null) return map.remove(pluginId) != null
        // the same instance stays while nothing changes: the GL thread compares it
        if (map[pluginId] == over) return false
        map[pluginId] = over
        return true
    }
}

/** What the GL thread drew its last frame from: the same snapshot is reused until a patch arrives. */
internal class SceneSnapshot(val owner: Any?, val version: Int, val state: SceneState)

/**
 * 12.1.0 beta 15: where the time of a kb.scene call goes, counted only while timings are on (the same switch as the rest of the host
 * call numbers). Per call: waiting for the lock the GL thread also takes, applying the patch, working out the list of pictures, and
 * (added by the host) making those pictures known. The main thread writes, the report is read from another thread.
 */
internal object SceneCallStats {
    @Volatile @JvmField var on = false
    private val lock = Any()
    private var calls = 0L
    private var directCalls = 0L
    private var waitNs = 0L
    private var applyNs = 0L
    private var texNs = 0L
    private var regNs = 0L
    private var maxWaitNs = 0L

    fun add(waitNs: Long, applyNs: Long, texNs: Long, direct: Boolean) {
        synchronized(lock) {
            calls++
            if (direct) directCalls++
            this.waitNs += waitNs; this.applyNs += applyNs; this.texNs += texNs
            if (waitNs > maxWaitNs) maxWaitNs = waitNs
        }
    }

    fun addRegister(ns: Long) {
        synchronized(lock) { regNs += ns }
    }

    fun reset() {
        synchronized(lock) { calls = 0; directCalls = 0; waitNs = 0; applyNs = 0; texNs = 0; regNs = 0; maxWaitNs = 0 }
    }

    private fun us(ns: Long, n: Long) = String.format(java.util.Locale.US, "%.1f", ns / 1000.0 / n)

    /** One text for the report and the saved benchmark lines (averages per call, in microseconds), or an empty text when no kb.scene call was counted. */
    fun line(): String = synchronized(lock) {
        if (calls == 0L) return ""
        "kb.scene calls $calls (${directCalls} read straight): per call lock wait ${us(waitNs, calls)} us (longest ${String.format(java.util.Locale.US, "%.1f", maxWaitNs / 1e6)} ms), apply ${us(applyNs, calls)} us, pictures ${us(texNs, calls)} us, registering ${us(regNs, calls)} us"
    }
}

/** The live scenes, by `<plugin id>/<layer id>`. A new kb.overlay starts every scene again from its description. */
internal object SceneStore {
    private class Live(val state: SceneState, val stamp: Int = 0) {
        var version = 0
        /** 12.3.0 beta 55: a lock that can be tried, see [read]. */
        val lock = ReentrantLock()
    }

    private const val MAX = 64
    private val map = ConcurrentHashMap<String, Live>()
    /** 12.3.0 beta 51: goes up when a scene is made anew. */
    @Volatile var generation = 0
        private set

    /** A copy of every live scene of the plugin, by layer id. */
    fun states(pluginId: String): Map<String, SceneState> {
        val out = LinkedHashMap<String, SceneState>()
        for (key in map.keys) if (key.startsWith("$pluginId/")) peek(key)?.let { out[key.substringAfter('/')] = it }
        return out
    }

    fun reset(key: String, spec: SceneSpec, stamp: Int = 0) {
        generation++
        SceneTerrain.models(key, spec)
        if (map.size >= MAX && !map.containsKey(key)) map.clear()
        map[key] = Live(spec.initial.copy().also { SceneEdits.lay(key, it) }, stamp)
    }

    /**
     * 12.2.0 beta 66: what a game left in this scene (a copy), or null when nothing changed in it since it began or when the project has
     * been changed since ([stamp] is the project's content). The Studio opening the game's screen starts from this, so what you played shows.
     */
    fun playedState(key: String, stamp: Int): SceneState? {
        val live = map[key] ?: return null
        live.lock.withLock {
            if (live.stamp != stamp || live.version == 0) return null
            return live.state.copy()
        }
    }

    /** The scene as the game has it now, or null. */
    fun peek(key: String): SceneState? {
        val live = map[key] ?: return null
        live.lock.withLock { return live.state.copy() }
    }

    /** 12.3.0 beta 51: one object as the scene has it now, or null. */
    fun objectNow(key: String, id: String): SceneObject? {
        val live = map[key] ?: return null
        live.lock.withLock { return live.state.objects[id]?.copy() }
    }

    fun runOf(key: String, id: String): SceneEdits.Run? = map[key]?.state?.kept?.getOrPut(id) { SceneEdits.Run() }

    fun gameValue(key: String, id: String, name: String): Any? = map[key]?.state?.kept?.get(id)?.game?.get(name)

    fun forgetRuns(key: String) { map[key]?.state?.kept?.clear() }

    /** Like [reset], but starts from [keep] (a played state) when there is one. */
    fun resetKeeping(key: String, spec: SceneSpec, stamp: Int, keep: SceneState?) {
        if (map.size >= MAX && !map.containsKey(key)) map.clear()
        generation++
        SceneTerrain.models(key, spec)
        val live = Live((keep ?: spec.initial).copy(), stamp)
        if (keep != null) live.version = 1
        SceneEdits.lay(key, live.state)
        map[key] = live
    }

    /**
     * Applies a mod's patch. Returns the pictures the objects name afterwards (so the host can make their files known to the
     * GL thread), or null when no scene has this key.
     */
    fun patch(key: String, patch: Map<*, *>): List<String>? {
        val live = map[key] ?: return null
        val timed = SceneCallStats.on
        val t0 = if (timed) System.nanoTime() else 0L
        live.lock.withLock {
            val t1 = if (timed) System.nanoTime() else 0L
            live.state.apply(patch)
            SceneEdits.lay(key, live.state)
            live.version++
            val t2 = if (timed) System.nanoTime() else 0L
            val tex = live.state.textureSources()
            if (timed) SceneCallStats.add(t1 - t0, t2 - t1, System.nanoTime() - t2, direct = false)
            return tex
        }
    }

    /** 12.1.0 beta 15: like [patch], but the patch is read straight from the flat arguments of a Lua call (see SceneFlatPatch). The reader stands at the patch map. */
    internal fun patchFlat(key: String, r: FlatReader): List<String>? {
        val live = map[key] ?: return null
        val timed = SceneCallStats.on
        val t0 = if (timed) System.nanoTime() else 0L
        live.lock.withLock {
            val t1 = if (timed) System.nanoTime() else 0L
            SceneFlatPatch.apply(r, live.state)
            SceneEdits.lay(key, live.state)
            live.version++
            val t2 = if (timed) System.nanoTime() else 0L
            val tex = live.state.textureSources()
            if (timed) SceneCallStats.add(t1 - t0, t2 - t1, System.nanoTime() - t2, direct = true)
            return tex
        }
    }

    /** 12.3.0 beta 63: the bulk move of [SceneState.move] on the live scene. -1 when no scene has this key. */
    internal fun move(key: String, ids: Array<String>, pos: List<*>?, rot: List<*>?): Int {
        val live = map[key] ?: return -1
        live.lock.withLock {
            val moved = live.state.move(ids, pos, rot)
            if (moved > 0) {
                SceneEdits.lay(key, live.state)
                live.version++
            }
            return moved
        }
    }

    /** 12.3.0 beta 65: -1 when there is no such scene or root object. */
    internal fun rig(key: String, root: String?, ids: Array<String>): Int {
        val live = map[key] ?: return -1
        live.lock.withLock {
            val objects = live.state.objects
            if (root != null && root !in objects) return -1
            var changed = 0
            for (id in ids) {
                val o = objects[id] ?: continue
                if (id == root || o.parent == root) continue
                // a root that hangs under this part would make a loop
                if (root != null && SceneParents.isUnder(objects, root, id)) continue
                live.state.applyObjectEntry(id, SceneParents.reparent(objects, o, root))
                changed++
            }
            if (changed > 0) {
                SceneEdits.lay(key, live.state)
                live.version++
                EngineCounters.rigged.addAndGet(changed.toLong())
            }
            return changed
        }
    }

    fun touch(prefix: String) {
        for ((key, live) in map) if (key.startsWith(prefix)) live.lock.withLock { live.version++ }
    }

    fun drop(key: String) {
        map.remove(key)
    }

    fun has(key: String): Boolean = map.containsKey(key)

    /** True when a move to this place would change nothing: the object is there already, or there is no such object to move. */
    fun holds(key: String, id: String, x: Float, y: Float, z: Float, rot: FloatArray?): Boolean {
        val live = map[key] ?: return true
        live.lock.withLock {
            val o = live.state.objects[id] ?: return true
            fun near(a: Float, b: Float) = kotlin.math.abs(a - b) <= 0.00001f
            return near(o.pos[0], x) && near(o.pos[1], y) && near(o.pos[2], z) &&
                (rot == null || (near(o.rot[0], rot[0]) && near(o.rot[1], rot[1]) && near(o.rot[2], rot[2])))
        }
    }

    /** The state to draw now. [prev] is returned unchanged when nothing happened since it was taken. */
    fun read(key: String?, spec: SceneSpec, prev: SceneSnapshot?, resolve: Boolean = true, moveInPlace: Boolean = false): SceneSnapshot {
        val live = if (key == null) null else map[key]
        val over = key?.let { SceneWorld.of(it.substringBefore('/')) }
        if (live == null) {
            val first = if (resolve) spec.drawnInitial else spec.initial
            if (over != null) {
                val which = System.identityHashCode(spec)
                if (prev != null && prev.owner === over && prev.version == which) return prev
                return SceneSnapshot(over, which, first.copy().also { it.apply(over) })
            }
            if (prev != null && prev.owner == null && prev.state === first) return prev
            return SceneSnapshot(null, 0, first)
        }
        // 12.3.0 beta 55: while the script is applying a patch, the last picture is drawn again instead of waiting for it
        // (the patch ends by asking for another frame)
        if (!live.lock.tryLock()) {
            if (prev != null && prev.owner === live) return prev
            live.lock.lock()
        }
        try {
            if (prev != null && prev.owner === live && prev.version == live.version) return prev
            val state = if (prev != null && prev.owner === live && BetaPrefs.sceneReuseOn) {
                // 12.1.0 beta 16: prev is dropped by the caller as soon as it has this one, so its map may be updated in place
                if (BetaPrefs.sceneInPlace) live.state.copyReusingInPlace(prev.state, moveInPlace) else live.state.copyReusing(prev.state)
            } else live.state.copy()
            if (resolve && live.state.parented) SceneParents.resolve(live.state, state, moveInPlace)
            // laid over the copy only: the live scene keeps what the game wrote, so taking a setting back brings that back
            if (over != null) state.apply(over)
            return SceneSnapshot(live, live.version, state)
        } finally {
            live.lock.unlock()
        }
    }
}

object SceneFiles {
    private val EXT = setOf("png", "jpg", "jpeg", "webp", "mtl", "bin", "obj", "gltf", "glb", "frag", "glsl")

    /**
     * The plugin files a scene might read: models, their .mtl and .bin files and their pictures. A model names its pictures
     * relative to itself, so every such file of the plugin is made known, wherever it lies. Making a file known copies nothing.
     */
    fun readable(allFiles: Collection<String>): List<String> =
        allFiles.filter { it.substringAfterLast('.', "").lowercase() in EXT || Terrain.isTerrainPath(it) }.sorted()

    /** Model files the scene lists that the plugin does not have. */
    fun missingModels(spec: SceneSpec, allFiles: Collection<String>): List<String> {
        val have = allFiles.toHashSet()
        return spec.modelFiles().filter { it !in have }
    }

    /** Pictures named by objects that are files of the plugin or `user:` pictures (a `data:` URI needs no registering). */
    fun named(sources: Collection<String>): List<String> = sources.filter { !it.startsWith("data:") }
}
