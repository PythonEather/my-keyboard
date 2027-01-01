package com.expressive.keyboard

import java.util.concurrent.ConcurrentHashMap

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
    }

    private const val MAX = 64
    private val map = ConcurrentHashMap<String, Live>()

    fun reset(key: String, spec: SceneSpec, stamp: Int = 0) {
        if (map.size >= MAX && !map.containsKey(key)) map.clear()
        map[key] = Live(spec.initial.copy(), stamp)
    }

    /**
     * 12.2.0 beta 66: what a game left in this scene (a copy), or null when nothing changed in it since it began or when the project has
     * been changed since ([stamp] is the project's content). The Studio opening the game's screen starts from this, so what you played shows.
     */
    fun playedState(key: String, stamp: Int): SceneState? {
        val live = map[key] ?: return null
        synchronized(live) {
            if (live.stamp != stamp || live.version == 0) return null
            return live.state.copy()
        }
    }

    /** The scene as the game has it now, or null. */
    fun peek(key: String): SceneState? {
        val live = map[key] ?: return null
        synchronized(live) { return live.state.copy() }
    }

    /** Like [reset], but starts from [keep] (a played state) when there is one. */
    fun resetKeeping(key: String, spec: SceneSpec, stamp: Int, keep: SceneState?) {
        if (map.size >= MAX && !map.containsKey(key)) map.clear()
        val live = Live((keep ?: spec.initial).copy(), stamp)
        if (keep != null) live.version = 1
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
        synchronized(live) {
            val t1 = if (timed) System.nanoTime() else 0L
            live.state.apply(patch)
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
        synchronized(live) {
            val t1 = if (timed) System.nanoTime() else 0L
            SceneFlatPatch.apply(r, live.state)
            live.version++
            val t2 = if (timed) System.nanoTime() else 0L
            val tex = live.state.textureSources()
            if (timed) SceneCallStats.add(t1 - t0, t2 - t1, System.nanoTime() - t2, direct = true)
            return tex
        }
    }

    fun touch(prefix: String) {
        for ((key, live) in map) if (key.startsWith(prefix)) synchronized(live) { live.version++ }
    }

    fun drop(key: String) {
        map.remove(key)
    }

    fun has(key: String): Boolean = map.containsKey(key)

    /** The state to draw now. [prev] is returned unchanged when nothing happened since it was taken. */
    fun read(key: String?, spec: SceneSpec, prev: SceneSnapshot?, resolve: Boolean = true): SceneSnapshot {
        val live = if (key == null) null else map[key]
        if (live == null) {
            val first = if (resolve) spec.drawnInitial else spec.initial
            if (prev != null && prev.owner == null && prev.state === first) return prev
            return SceneSnapshot(null, 0, first)
        }
        synchronized(live) {
            if (prev != null && prev.owner === live && prev.version == live.version) return prev
            val state = if (prev != null && prev.owner === live && BetaPrefs.sceneReuseOn) {
                // 12.1.0 beta 16: prev is dropped by the caller as soon as it has this one, so its map may be updated in place
                if (BetaPrefs.sceneInPlace) live.state.copyReusingInPlace(prev.state) else live.state.copyReusing(prev.state)
            } else live.state.copy()
            if (resolve && live.state.parented) SceneParents.resolve(live.state, state)
            return SceneSnapshot(live, live.version, state)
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
