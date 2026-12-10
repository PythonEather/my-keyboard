package com.expressive.keyboard

/*
 * 12.1.0 beta 66: the per-object cost of a 3D scene ("this object costs 0.4 ms"), for the Plugin Studio.
 *
 * What is measured: the time the renderer spends on the draw calls of each object (its uniforms, buffers and the draw), summed over
 * its parts, as a running average over the last frames. A phone's GPU works after the calls are sent, so this is the cost of
 * *sending* the object, unless [sync] is on: then the renderer waits for the GPU after every object (glFinish) and the time also holds
 * the GPU's work for it. That is exact but slow (the scene runs much slower while it is on), and on a tile-based GPU every wait has
 * a fixed cost of its own, so compare objects with each other and do not add them up to the frame time.
 *
 * Objects drawn together as instances of one call share that call's time in equal parts. Nothing here runs while [on] is false (the
 * renderer checks one flag). Written on the GL thread, read on the screen thread: every access takes the lock.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
object ObjectProfile {
    @Volatile @JvmField var on = false
    @Volatile @JvmField var sync = false

    /** One object's cost: [ms] per frame, its share of all measured objects, its triangles and draw calls per frame. */
    class Row(val id: String, val ms: Float, val share: Float, val triangles: Int, val draws: Int, val instanced: Boolean)

    private class Acc { var ns = 0L; var tris = 0; var draws = 0; var inst = false }
    private class Avg { var ms = 0f; var tris = 0; var draws = 0; var inst = false; var lastSeen = 0L }

    private const val ALPHA = 0.15f
    /** An object not drawn for this many frames drops out of the list. */
    private const val STALE_FRAMES = 90L

    private val lock = Any()
    private val frame = HashMap<String, Acc>()
    private val avg = HashMap<String, Avg>()
    private var frames = 0L
    private var totalAvg = 0f

    /** Adds one draw of [id]: [ns] nanoseconds, [tris] triangles and [draws] draw calls (0 when the call was shared and counted already). */
    fun add(id: String, ns: Long, tris: Int, draws: Int, instanced: Boolean = false) {
        synchronized(lock) {
            val a = frame.getOrPut(id) { Acc() }
            a.ns += ns; a.tris += tris; a.draws += draws
            if (instanced) a.inst = true
        }
    }

    /** Closes the frame: what was added since the last call becomes one sample of each object's average. */
    fun endFrame() {
        synchronized(lock) {
            frames++
            var sum = 0f
            for ((id, a) in frame) {
                val x = a.ns / 1_000_000f
                sum += x
                val v = avg.getOrPut(id) { Avg().also { it.ms = x } }
                v.ms += (x - v.ms) * ALPHA
                v.tris = a.tris; v.draws = a.draws; v.inst = a.inst; v.lastSeen = frames
            }
            frame.clear()
            if (avg.isNotEmpty()) {
                val it = avg.entries.iterator()
                while (it.hasNext()) if (frames - it.next().value.lastSeen > STALE_FRAMES) it.remove()
            }
            totalAvg = if (totalAvg == 0f) sum else totalAvg + (sum - totalAvg) * ALPHA
        }
    }

    /** The most expensive objects first (at most [limit]). */
    fun rows(limit: Int = 12): List<Row> = synchronized(lock) {
        val total = avg.values.sumOf { it.ms.toDouble() }.toFloat().takeIf { it > 0f } ?: 1f
        avg.entries.map { (id, v) -> Row(id, v.ms, v.ms / total, v.tris, v.draws, v.inst) }.sortedByDescending { it.ms }.take(limit)
    }

    /** One object's row, or null when it was not drawn lately (hidden, outside the view, or not measured yet). */
    fun costOf(id: String): Row? = synchronized(lock) {
        val v = avg[id] ?: return null
        val total = avg.values.sumOf { it.ms.toDouble() }.toFloat().takeIf { it > 0f } ?: 1f
        Row(id, v.ms, v.ms / total, v.tris, v.draws, v.inst)
    }

    /** The sum of every measured object per frame, as a running average. */
    fun totalMs(): Float = synchronized(lock) { totalAvg }

    fun count(): Int = synchronized(lock) { avg.size }

    fun reset() {
        synchronized(lock) { frame.clear(); avg.clear(); frames = 0L; totalAvg = 0f }
    }

    /** A short line for a row: `0.42 ms · 12% · 480 triangles · 1 draw`. */
    fun line(r: Row): String {
        val ms = if (r.ms < 0.01f) "<0.01" else String.format(java.util.Locale.US, "%.2f", r.ms)
        val pct = Math.round(r.share * 100f)
        return "$ms ms · $pct% · ${r.triangles} triangles · ${r.draws} ${if (r.draws == 1) "draw" else "draws"}" + if (r.instanced) " (shared call)" else ""
    }
}
