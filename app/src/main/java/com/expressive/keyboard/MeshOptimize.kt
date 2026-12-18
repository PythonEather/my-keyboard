package com.expressive.keyboard

/*
 * 12.2.0 beta 61: models that the GPU reads faster, and lower-detail copies of them for far away objects. meshoptimizer (meshoptimizer/, MIT)
 * does the work, in the same native library as the decimate modifier ([MeshReduce]).
 *
 * When a model goes to the GPU ([Scene3dRenderer]) every part of it passes here once:
 *  1. The triangles are put in the order the GPU's vertex cache likes, and the vertices in the order they are first used. The same pictures
 *     are drawn with fewer vertex shader runs and fewer memory reads. Nothing about the picture changes. A see-through part is left as it is,
 *     because the order of its triangles is part of how it looks.
 *  2. Up to [LEVELS] copies of the triangles with fewer of them (about half, then about a fifth), made on the same vertices, so each copy costs
 *     only its own index buffer on the GPU. An object draws the first one when it covers less than [SHOW_BELOW] of the screen height.
 *     A part with fewer than [LOD_MIN_TRIANGLES] triangles, or more than [LOD_MAX_TRIANGLES], gets no copies (a copy saves nothing on a small
 *     part, and a huge part is a map you stand inside).
 *
 * The model the mod made, the .plpack file and the editor are not changed: this is done on the copy that goes to the GPU. A model loaded
 * from an old file, a pack or a plugin gets it the same way. No Android classes here except the native library, so a plain JVM runs it through [engine].
 */
internal object MeshOptimize {
    /** How many lower-detail copies a part can get. */
    const val LEVELS = 2

    /** The share of triangles each level aims for. */
    val KEEP = floatArrayOf(0.5f, 0.2f)

    /** The most each level may change the shape, as a share of the size of the part: 2% and 6%. Seen from where the level starts to show, that is about 0.3% of the screen. */
    val ERROR = floatArrayOf(0.02f, 0.06f)

    /** The share of the screen height an object covers below which level 1 and level 2 are drawn. */
    val SHOW_BELOW = floatArrayOf(0.16f, 0.07f)

    /** A level is left again only when the object covers this much more than the number it came in at, so an object on the border does not flicker. */
    const val HYSTERESIS = 1.25f

    const val LOD_MIN_TRIANGLES = 200
    const val LOD_MAX_TRIANGLES = 60_000

    private val ready: Boolean by lazy {
        try { System.loadLibrary("materialboard_mesh"); true } catch (e: UnsatisfiedLinkError) { false }
    }

    private external fun nativeOptimize(vertices: FloatArray, strideFloats: Int, indices: IntArray, flags: Int, keep: FloatArray, error: FloatArray): IntArray?

    /**
     * Stands in for the native library on a plain JVM (tests). Takes the same arguments as nativeOptimize (and changes [vertices] and [indices]
     * in place the same way) and gives the same packed answer.
     */
    @Volatile var engine: ((FloatArray, Int, IntArray, Int, FloatArray, FloatArray) -> IntArray?)? = null

    /** True when the native library is there (or a test engine is set). */
    fun available(): Boolean = engine != null || ready

    /** What [optimize] made. [lods] has one entry for each level: the indices of that level, or null when the part got no copy for it. */
    class Result(val vertices: FloatArray, val indices: IntArray, val lods: Array<IntArray?>) {
        val hasLods: Boolean get() = lods.any { it != null }
    }

    /**
     * [vertices] holds [strideFloats] floats per vertex (8, or 16 for a skinned part), [indices] the triangles. Neither is changed: the answer holds
     * the new vertex buffer and index buffer, and the copies. [reorder] false leaves the order alone (a see-through part). [lods] false makes no copies.
     * Null when there is nothing to do, or the library is not there, or it could not do it: the caller then uses what it has.
     */
    fun optimize(vertices: FloatArray, strideFloats: Int, indices: IntArray, reorder: Boolean, lods: Boolean): Result? {
        val triangles = indices.size / 3
        val levels = if (lods && triangles >= LOD_MIN_TRIANGLES && triangles <= LOD_MAX_TRIANGLES) LEVELS else 0
        if (!reorder && levels == 0) return null
        if (indices.size < 3 || indices.size % 3 != 0 || strideFloats < 1 || vertices.size % strideFloats != 0) return null
        val vb = vertices.copyOf()
        val ib = indices.copyOf()
        val keep = KEEP.copyOf(levels)
        val error = ERROR.copyOf(levels)
        val flags = if (reorder) 1 else 0
        val hook = engine
        val raw = try {
            when {
                hook != null -> hook(vb, strideFloats, ib, flags, keep, error)
                ready -> nativeOptimize(vb, strideFloats, ib, flags, keep, error)
                else -> null
            }
        } catch (e: RuntimeException) {
            null
        } ?: return null
        return unpack(raw, vb, strideFloats, ib, levels)
    }

    /** The packed answer of the native function: [vertices left, index count of each level, then the indices of each level]. Null when it does not fit. */
    internal fun unpack(raw: IntArray, vb: FloatArray, strideFloats: Int, ib: IntArray, levels: Int): Result? {
        if (raw.size < 1 + levels) return null
        val count = raw[0]
        if (count < 1 || count.toLong() * strideFloats > vb.size) return null
        var at = 1 + levels
        val out = arrayOfNulls<IntArray>(LEVELS)
        for (l in 0 until levels) {
            val n = raw[1 + l]
            if (n < 0 || n % 3 != 0 || at + n > raw.size) return null
            if (n >= 3) {
                val idx = raw.copyOfRange(at, at + n)
                for (i in idx) if (i < 0 || i >= count) return null
                out[l] = idx
            }
            at += n
        }
        for (i in ib) if (i < 0 || i >= count) return null
        return Result(if (count * strideFloats == vb.size) vb else vb.copyOf(count * strideFloats), ib, out)
    }

    /**
     * The level to draw for an object that covers [size] of the screen height, when it drew [current] last frame. Level 0 is the full model.
     * The answer is at most [levels]. Pure arithmetic.
     */
    fun levelFor(size: Float, current: Int, levels: Int): Int {
        val top = minOf(levels, LEVELS)
        var l = current.coerceIn(0, top)
        while (l < top && size < SHOW_BELOW[l]) l++
        while (l > 0 && size > SHOW_BELOW[l - 1] * HYSTERESIS) l--
        return l
    }

    /**
     * How much of the screen height a ball of [radius] at [distance] covers (a little too much, since the distance is taken to its near side), for a camera
     * with the field of view that [focal] came from.
     * Zooming in makes it bigger, so an object seen through a scope keeps its detail. An unknown view (focal 0) or a camera inside the ball gives
     * Float.MAX_VALUE, so the caller draws level 0. [focal] is what [focalOf] gave for that matrix.
     */
    fun screenShare(radius: Float, distance: Float, focal: Float): Float {
        if (focal <= 0f) return Float.MAX_VALUE
        val near = distance - radius
        if (near <= 1e-4f) return Float.MAX_VALUE
        return radius * focal / near
    }

    /** The cotangent of half the field of view that [viewProj] was made with, or 0 for a view that is not a perspective one. */
    fun focalOf(viewProj: FloatArray): Float {
        if (viewProj.size < 16) return 0f
        // the last row of a perspective view-projection holds minus the depth, which has length 1; an orthographic one has 0 there
        val w = Math.sqrt((viewProj[3] * viewProj[3] + viewProj[7] * viewProj[7] + viewProj[11] * viewProj[11]).toDouble()).toFloat()
        if (w < 0.5f) return 0f
        return Math.sqrt((viewProj[1] * viewProj[1] + viewProj[5] * viewProj[5] + viewProj[9] * viewProj[9]).toDouble()).toFloat()
    }

    /**
     * What a model gets in the game, as lines for model_info: the triangles of each lower-detail level, worked out the way the renderer does it
     * (the same native code on the same data). Empty when the library is not there (a plain JVM), so the report does not change there.
     */
    fun preview(model: ModelData): List<String> {
        if (!available()) return emptyList()
        var full = 0
        val level = IntArray(LEVELS)
        var any = false
        for (p in model.parts) {
            val tris = p.indices.size / 3
            full += tris
            val m = p.material
            val seeThrough = m != null && (m.translucent || m.color[3] < 0.999f)
            val r = if (seeThrough || tris < LOD_MIN_TRIANGLES || tris > LOD_MAX_TRIANGLES) null
            else optimize(if (p.skinned) p.interleavedSkinned() else p.interleaved(), if (p.skinned) 16 else 8, p.indices, true, true)
            if (r != null && r.hasLods) any = true
            // a part with no copy for a level is drawn as the level before it, like the renderer does
            var last = tris
            for (l in 0 until LEVELS) {
                val n = r?.lods?.get(l)?.size?.div(3)
                if (n != null) last = n
                level[l] += last
            }
        }
        if (full == 0) return emptyList()
        if (!any) return listOf("In the game (beta 61): no lower-detail copies (parts under $LOD_MIN_TRIANGLES triangles, or a copy would save less than 15%). The triangles and vertices are still put in GPU order.")
        val percent = { n: Int -> (n * 100L / full).toInt() }
        return listOf(
            "In the game (beta 61): drawn with $full triangles; with ${level[0]} (${percent(level[0])}%) when it covers under ${(SHOW_BELOW[0] * 100).toInt()}% of the screen height, " +
                "and ${level[1]} (${percent(level[1])}%) under ${(SHOW_BELOW[1] * 100).toInt()}%. scene option lod: false keeps full detail."
        )
    }
}

/** 12.2.0 beta 61: what the model ordering and the lower-detail copies did, for the diagnostic report. Written on the GL thread, read from others. */
internal object MeshOptimizeStats {
    @Volatile private var parts = 0
    @Volatile private var optimized = 0
    @Volatile private var withLods = 0
    @Volatile private var fullTriangles = 0L
    @Volatile private var level1Triangles = 0L
    @Volatile private var nanos = 0L
    @Volatile private var lod1Objects = 0
    @Volatile private var lod2Objects = 0
    @Volatile private var drewFrames = 0L

    /** One part went through [MeshOptimize.optimize] ([done] false: it came back unchanged). [lods] are the copies it got. */
    fun part(done: Boolean, lods: Array<IntArray?>?, triangles: Int, ns: Long) {
        parts++
        if (done) optimized++
        nanos += ns
        val first = lods?.getOrNull(0)
        if (first != null) {
            withLods++
            fullTriangles += triangles
            level1Triangles += first.size / 3
        }
    }

    /** The last frame drew [l1] objects at level 1 and [l2] at level 2. */
    fun frame(l1: Int, l2: Int) {
        lod1Objects = l1
        lod2Objects = l2
        drewFrames++
    }

    fun line(): String? {
        if (parts == 0 && drewFrames == 0L) return null
        val sb = StringBuilder("Model order and lower detail (beta 61): order ")
        sb.append(if (BetaPrefs.sceneMeshOptimize) "on" else "off").append(", lower detail ").append(if (BetaPrefs.sceneLod) "on" else "off")
        sb.append(", ").append(parts).append(" parts loaded, ").append(optimized).append(" through meshoptimizer in ").append(nanos / 1_000_000L).append(" ms")
        if (withLods > 0) sb.append(", ").append(withLods).append(" with copies (level 1 has ").append(level1Triangles * 100L / maxOf(fullTriangles, 1L)).append("% of the triangles)")
        sb.append("; last frame: ").append(lod1Objects).append(" objects at level 1, ").append(lod2Objects).append(" at level 2")
        if (!MeshOptimize.available()) sb.append(" (the native library is not loaded here)")
        return sb.toString()
    }
}
