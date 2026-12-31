package com.expressive.keyboard

import android.opengl.GLES20

/* 12.3.0 beta 7: the World2dCore of each kb.world2d layer, and its unit sprites handed to the layer as the tile "s". */
internal object PluginWorld2d {
    private const val MAX_WORLDS = 4
    private val worlds = HashMap<String, World2dCore>()
    private val CORNERS = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
    private val ORDER = intArrayOf(0, 1, 2, 0, 2, 3)

    private fun key(pluginId: String, layer: String): String =
        GlSupport.liveKey(pluginId, TileSets.cleanId(layer) ?: throw IllegalArgumentException("world2d: bad layer name"))

    private fun numbers(v: Any?): DoubleArray {
        if (v is PackedNumbers) return v.data
        val list = v as? List<*> ?: return DoubleArray(0)
        return DoubleArray(list.size) { (list[it] as? Number)?.toDouble() ?: 0.0 }
    }

    private fun world(key: String) = worlds[key] ?: throw IllegalStateException("world2d: this world was destroyed")

    const val MAX_SIDE = 4096

    /** Fails with a message the script log shows, instead of running the whole keyboard out of memory. */
    fun room(bytes: Long, what: String) {
        val rt = Runtime.getRuntime()
        fun free() = rt.maxMemory() - (rt.totalMemory() - rt.freeMemory()) - 32L * 1024 * 1024
        if (bytes > free()) System.gc()
        require(bytes <= free()) { "world2d: not enough memory on this phone for $what (needs about ${bytes shr 20} MB)" }
    }

    @Synchronized
    fun fogAt(pluginId: String, layer: String, x: Int, y: Int): Double = world(key(pluginId, layer)).fogAt(x, y).toDouble()

    @Synchronized
    fun create(pluginId: String, layer: String, width: Int, height: Int) {
        val k = key(pluginId, layer)
        require(k in worlds || worlds.keys.count { it.startsWith("$pluginId/") } < MAX_WORLDS) { "world2d: at most $MAX_WORLDS worlds at once" }
        val w = width.coerceIn(1, MAX_SIDE)
        val h = height.coerceIn(1, MAX_SIDE)
        worlds.remove(k)
        room(w.toLong() * h * 40, "a ${w}x$h map")
        worlds[k] = World2dCore(w, h)
    }

    @Synchronized
    fun sync(pluginId: String, layer: String, records: Any?) = world(key(pluginId, layer)).sync(numbers(records))

    @Synchronized
    fun positions(pluginId: String, layer: String, slot: Int): DoubleArray =
        world(key(pluginId, layer)).let { if (slot < 0) it.positions() else it.position(slot) }

    @Synchronized
    fun order(pluginId: String, layer: String, tx: Double, ty: Double, flowFrom: Int, fieldId: Int, slots: Any?): DoubleArray {
        val n = numbers(slots)
        val core = world(key(pluginId, layer))
        room(core.width.toLong() * core.height * 16, "a path on a ${core.width}x${core.height} map")
        return core.order(tx, ty, flowFrom, fieldId, IntArray(n.size) { n[it].toInt() })
    }

    /** p: dt, redraw, camx, camy, zoom, vw, vh, tile, iso, cols, rows, atlas, the selection box x1, y1, x2, y2, relief, sunx, suny, 1 when there is a box. */
    @Synchronized
    fun step(pluginId: String, layer: String, params: Any?): DoubleArray {
        val k = key(pluginId, layer)
        val p = numbers(params)
        require(p.size >= 12) { "world2d: bad step" }
        val view = World2dCore.View(
            p[2], p[3], p[4], p[5], p[6], p[7], p[8] != 0.0, p[9].toInt().coerceAtLeast(1), p[10].toInt().coerceAtLeast(1), p[11] != 0.0,
            if (p.size >= 20 && p[19] != 0.0) p.copyOfRange(12, 16) else null,
            p.size >= 19 && p[16] != 0.0, if (p.size >= 19) p[17] else 0.6, if (p.size >= 19) p[18] else 0.35,
        )
        val core = world(k)
        val result = core.step(p[0], view, p[1] != 0.0)
        result.sprites?.let { s ->
            put(k, "s", s, false)
            val soft = result.soft
            if (soft == null) GlSupport.tiles.remove(k, "s.soft") else put(k, "s.soft", soft, true)
        }
        // units that need a path: slot, x and y of the cell; then the units that arrived
        val out = DoubleArray(result.needPath.size * 3 + result.arrived.size + 2)
        var i = 0
        out[i++] = result.needPath.size.toDouble()
        for (slot in result.needPath) {
            val spot = core.spot(slot)
            out[i++] = slot.toDouble()
            out[i++] = spot[0]
            out[i++] = spot[1]
        }
        out[i++] = result.arrived.size.toDouble()
        for (slot in result.arrived) out[i++] = slot.toDouble()
        return out
    }

    private fun put(k: String, id: String, s: World2dCore.Sprites, last: Boolean) {
        val mesh = GlMesh(
            GLES20.GL_TRIANGLES, ORDER.size,
            mapOf(
                "aPos" to GlAttrib(2, CORNERS),
                "iRect" to GlAttrib(4, s.rect, 1),
                "iUv" to GlAttrib(4, s.uv, 1),
                "iColor" to GlAttrib(4, s.color, 1),
                "iZ" to GlAttrib(1, s.z, 1),
                "iExtra" to GlAttrib(4, s.extra, 1),
            ),
            ORDER, null, false, s.count,
        )
        GlSupport.tiles.put(k, id, mesh, s.z.size * 17 + 14, null, 0f, last)?.let { throw IllegalStateException("world2d: $it") }
    }

    @Synchronized
    fun free(pluginId: String, layer: String) {
        worlds.remove(key(pluginId, layer))
    }

    @Synchronized
    fun release(pluginId: String) {
        worlds.keys.removeAll { it.startsWith("$pluginId/") }
    }
}
