package com.expressive.keyboard

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 12.3.0 beta 42: terrain that is dug and filled while a game runs. The terrain file stays as it is; the changed heights are kept
 * here while the plugin runs and saved beside the app, so holes are still there after a restart. The renderer and kb.physics read the
 * chunk versions and rebuild only the chunks that changed. No Android classes here.
 */
internal object DugTerrain {
    private const val MAGIC = "KBDUG1"
    private const val SAVE_DELAY_MS = 1000L

    class Live(val base: Terrain.Data) {
        val data: Terrain.Data = base.copy()
        /** For each chunk, the [version] of its last change. */
        val chunkVersion = IntArray(Terrain.chunkCount(base))
        @Volatile var version = 0
        @Volatile var dirty = false
        @Volatile var queued = false
    }

    private val map = ConcurrentHashMap<String, Live>()
    private val writer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "kb-terrain-save").apply { isDaemon = true } }

    /** Where the holes are saved; set by the app before the first use. */
    @Volatile var root: File? = null

    private fun key(pluginId: String, path: String) = "$pluginId/$path"
    private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9._-]"), "_")
    private fun dir(pluginId: String): File? = root?.let { File(it, safe(pluginId)) }
    private fun file(pluginId: String, path: String): File? = dir(pluginId)?.let { File(it, safe(path) + "_" + Integer.toHexString(path.hashCode()) + ".kbdug") }

    fun get(pluginId: String, path: String): Live? = if (pluginId.isEmpty()) null else map[key(pluginId, path)]

    fun open(pluginId: String, path: String, base: Terrain.Data): Live = map.getOrPut(key(pluginId, path)) { Live(base.copy()) }

    /**
     * Lowers (amount above 0) or raises the ground around (x, z), in the terrain's own metres. [radius] is in world metres and
     * [amount] in the terrain's own height. False when nothing moved.
     */
    fun edit(pluginId: String, path: String, live: Live, x: Float, z: Float, radius: Float, amount: Float, scaleX: Float, scaleZ: Float): Boolean {
        val r = Terrain.dig(live.data, x, z, radius, amount, scaleX, scaleZ) ?: return false
        mark(live, r[0], r[1], r[2], r[3])
        live.dirty = true
        if (!live.queued) {
            live.queued = true
            writer.schedule(Runnable { live.queued = false; write(pluginId, path, live) }, SAVE_DELAY_MS, TimeUnit.MILLISECONDS)
        }
        return true
    }

    /** Marks the chunks that hold the points ix0..ix1, iz0..iz1 or a neighbour of one (normals read the neighbours). */
    private fun mark(live: Live, ix0: Int, iz0: Int, ix1: Int, iz1: Int) {
        val next = live.version + 1
        val nx = Terrain.chunksX(live.data)
        for (c in live.chunkVersion.indices) {
            val x = (c % nx) * Terrain.CHUNK
            val z = (c / nx) * Terrain.CHUNK
            if (x <= ix1 + 1 && x + Terrain.CHUNK >= ix0 - 1 && z <= iz1 + 1 && z + Terrain.CHUNK >= iz0 - 1) live.chunkVersion[c] = next
        }
        live.version = next
    }

    /** Takes all holes of one terrain away, in memory and on disk. Returns the live terrain when the game holds one. */
    fun wipe(pluginId: String, path: String): Live? {
        val live = get(pluginId, path)
        if (live != null) {
            live.base.heights.copyInto(live.data.heights)
            live.dirty = false
            mark(live, 0, 0, live.data.resX - 1, live.data.resZ - 1)
        }
        val f = file(pluginId, path)
        if (f != null) writer.submit(Runnable { f.delete() }).get()
        return live
    }

    private fun write(pluginId: String, path: String, live: Live) {
        if (!live.dirty) return
        live.dirty = false
        val f = file(pluginId, path) ?: return
        try {
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp")
            DataOutputStream(tmp.outputStream().buffered()).use { out ->
                out.writeUTF(MAGIC)
                out.writeUTF(path)
                out.writeInt(live.data.resX)
                out.writeInt(live.data.resZ)
                out.writeInt(live.base.heights.contentHashCode())
                for (h in live.data.heights) out.writeFloat(h)
            }
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        } catch (e: Exception) {
            live.dirty = true
        }
    }

    /** At the start of a plugin: brings back its saved holes. Holes of a terrain file that has changed since are thrown away. */
    fun load(pluginId: String, readText: (String) -> String?) {
        writer.submit(Runnable {}).get()
        val files = dir(pluginId)?.listFiles { f -> f.name.endsWith(".kbdug") } ?: return
        for (f in files) {
            val ok = runCatching {
                DataInputStream(f.inputStream().buffered()).use { input ->
                    require(input.readUTF() == MAGIC)
                    val path = input.readUTF()
                    val rx = input.readInt()
                    val rz = input.readInt()
                    val hash = input.readInt()
                    val base = Terrain.parse(path, readText(path) ?: return@use false) ?: return@use false
                    if (base.resX != rx || base.resZ != rz || base.heights.contentHashCode() != hash) return@use false
                    val live = Live(base)
                    for (i in live.data.heights.indices) live.data.heights[i] = input.readFloat()
                    mark(live, 0, 0, rx - 1, rz - 1)
                    map[key(pluginId, path)] = live
                    true
                }
            }.getOrDefault(false)
            if (!ok) f.delete()
        }
    }

    /** At the stop of a plugin: writes what is not written yet and lets the terrains go. */
    fun unload(pluginId: String) {
        val prefix = "$pluginId/"
        for ((k, live) in map) if (k.startsWith(prefix) && live.dirty) writer.submit(Runnable { write(pluginId, k.removePrefix(prefix), live) }).get()
        map.keys.removeAll { it.startsWith(prefix) }
    }

    /** The Studio painted this terrain: what the game holds is out of date. */
    fun forget(pluginId: String, path: String) {
        map.remove(key(pluginId, path))?.dirty = false
    }
}
