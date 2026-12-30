package com.expressive.keyboard

/*
 * Streamed meshes ("tiles") of a gl layer. A layer used to have one mesh: a big world had to be built and handed over in one
 * script call (and cut to fit). With tiles a mod hands the world over a piece at a time (kb.glTile), each call small, and
 * removes pieces it no longer needs. The layer draws every tile of its set with its own shader.
 *
 * A tile can name where it is (center, radius); kb.glTileView(set, pos, radius) then hides the tiles that are further away
 * than radius, on the host, so the mod does not have to resend anything while the player walks.
 *
 * No Android classes here (the mesh type is a parameter), so it is unit-tested on a plain JVM.
 */
class TileSets<M>(private val onChange: () -> Unit) {
    /** [last]: see-through, drawn after all other tiles. */
    class Tile<M>(val id: String, val mesh: M, val numbers: Int, val center: FloatArray?, val radius: Float, val last: Boolean = false)

    /** What a renderer reads: [version] moves when anything changed, [visible] is what to draw now, [all] is every tile that still exists. */
    class Snapshot<M>(val version: Int, val visible: List<Tile<M>>, val all: List<Tile<M>>)

    private class SetData<M> {
        val tiles = LinkedHashMap<String, Tile<M>>()
        var numbers = 0L
        var view: FloatArray? = null
        var viewRadius = 0f
        var version = 0
        var cache: Snapshot<M>? = null
    }

    private val sets = HashMap<String, SetData<M>>()

    private fun visibleIds(s: SetData<M>): List<String> = s.tiles.values.filter { shown(s, it) }.map { it.id }

    private fun shown(s: SetData<M>, t: Tile<M>): Boolean {
        val v = s.view
        val c = t.center
        if (v == null || c == null) return true
        val dx = c[0] - v[0]
        val dy = c[1] - v[1]
        val dz = c[2] - v[2]
        val d = Math.sqrt((dx * dx + dy * dy + dz * dz).toDouble()).toFloat()
        return d - t.radius <= s.viewRadius
    }

    private fun changed(s: SetData<M>) {
        s.version++
        s.cache = null
        onChange()
    }

    /** Adds or replaces a tile. Returns null when it is in, or the reason it is not (nothing changes then). */
    @Synchronized
    fun put(setKey: String, id: String, mesh: M, numbers: Int, center: FloatArray?, radius: Float, last: Boolean = false): String? {
        val isNewSet = !sets.containsKey(setKey)
        if (isNewSet && sets.size >= MAX_SETS) return "at most $MAX_SETS tile sets at once: clear one with kb.glTileClear"
        val s = sets.getOrPut(setKey) { SetData() }
        val old = s.tiles[id]
        if (old == null && s.tiles.size >= MAX_TILES) return "a tile set holds at most $MAX_TILES tiles: remove some first"
        val after = s.numbers - (old?.numbers ?: 0) + numbers
        if (after > MAX_NUMBERS) return "a tile set holds at most $MAX_NUMBERS numbers in all (now ${s.numbers}): remove tiles you no longer need"
        s.tiles[id] = Tile(id, mesh, numbers, center, radius.coerceAtLeast(0f), last)
        s.numbers = after
        changed(s)
        return null
    }

    @Synchronized
    fun remove(setKey: String, id: String): Boolean {
        val s = sets[setKey] ?: return false
        val old = s.tiles.remove(id) ?: return false
        s.numbers -= old.numbers
        changed(s)
        return true
    }

    @Synchronized
    fun clear(setKey: String): Boolean {
        val s = sets.remove(setKey) ?: return false
        s.version++
        onChange()
        return true
    }

    /** Drops every set of one plugin (keys are "pluginId/setId"). */
    @Synchronized
    fun clearPlugin(pluginId: String) {
        val prefix = "$pluginId/"
        val keys = sets.keys.filter { it.startsWith(prefix) }
        if (keys.isEmpty()) return
        keys.forEach { sets.remove(it) }
        onChange()
    }

    /** Hides the tiles that are further than [radius] from [pos]; pos = null shows all of them again. Only a real change wakes the renderer. */
    @Synchronized
    fun setView(setKey: String, pos: FloatArray?, radius: Float): Boolean {
        val s = sets[setKey] ?: return false
        val before = visibleIds(s)
        s.view = pos?.copyOf()
        s.viewRadius = radius.coerceAtLeast(0f)
        if (visibleIds(s) != before) changed(s)
        return true
    }

    @Synchronized
    fun read(setKey: String): Snapshot<M>? {
        val s = sets[setKey] ?: return null
        s.cache?.let { return it }
        val all = s.tiles.values.toList()
        val snap = Snapshot(s.version, all.filter { shown(s, it) }.sortedBy { if (!it.last) 0 else if (it.id == "s.soft") 2 else 1 }, all)
        s.cache = snap
        return snap
    }

    /** (tiles, numbers) of a set, or null. */
    @Synchronized
    fun info(setKey: String): Pair<Int, Long>? = sets[setKey]?.let { it.tiles.size to it.numbers }

    companion object {
        const val MAX_TILES = 1024
        const val MAX_NUMBERS = 16_000_000L
        const val MAX_SETS = 8

        private val ID = Regex("[A-Za-z0-9_.:-]{1,64}")
        fun cleanId(raw: String): String? = raw.takeIf { ID.matches(it) }
    }
}
