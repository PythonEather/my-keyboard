package com.expressive.keyboard

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/*
 * 12.2.0 beta 41, PocketLight Model editor: xatlas packs the UV islands of MeshTex.unwrap.
 *
 * MeshTex still cuts the faces into islands, so a face is never split between two places in the picture. Each island goes to xatlas as its
 * outline (the convex hull), xatlas turns and places the outlines, and the same move is then applied to every corner of the island.
 * [pack] gives null when the native library is missing (a plain JVM) or cannot pack: MeshTex then packs in rows as before.
 */
internal object MeshAtlas {
    /** True when the last unwrap was packed by xatlas. */
    @Volatile var used = false
        private set

    private val ready: Boolean by lazy {
        try { System.loadLibrary("materialboard_mesh"); true } catch (e: UnsatisfiedLinkError) { false }
    }

    private external fun nativePack(points: FloatArray, counts: IntArray, size: Int, padding: Int): FloatArray?

    /**
     * [islands] holds the corners of each island as x, y pairs (from 0 upwards, model units). The result holds for each island the six
     * numbers a b c d e f that put a corner on its pixel: X = a*x + b*y + c, Y = d*x + e*y + f.
     */
    fun pack(islands: List<FloatArray>, size: Int, padding: Int): List<FloatArray>? {
        used = false
        if (islands.isEmpty() || !ready) return null
        val width = FloatArray(islands.size)
        val height = FloatArray(islands.size)
        var area = 0f
        for ((i, p) in islands.withIndex()) {
            for (k in 0 until p.size / 2) {
                width[i] = max(width[i], p[k * 2])
                height[i] = max(height[i], p[k * 2 + 1])
            }
            area += width[i] * height[i]
        }
        // about one unit per pixel, so the outlines are never too small for xatlas
        val scale = size / sqrt(max(area, 1e-6f))
        var offset = 0f
        val offsets = FloatArray(islands.size)
        val shapes = islands.mapIndexed { i, p ->
            val shape = outline(p, scale, width[i] * scale, height[i] * scale)
            offsets[i] = offset
            for (k in 0 until shape.size / 2) shape[k * 2] += offset
            offset += max(width[i] * scale, 1f) + 1f
            shape
        }
        val points = FloatArray(shapes.sumOf { it.size })
        var at = 0
        for (s in shapes) { s.copyInto(points, at); at += s.size }
        val out = nativePack(points, IntArray(shapes.size) { shapes[it].size / 2 }, size, padding) ?: return null
        if (out.size != points.size) return null

        at = 0
        val moves = ArrayList<FloatArray>(shapes.size)
        for ((i, s) in shapes.withIndex()) {
            val m = fit(s, out, at) ?: return null
            at += s.size
            moves.add(
                floatArrayOf(
                    (m[0] * scale).toFloat(), (m[1] * scale).toFloat(), (m[0] * offsets[i] + m[2]).toFloat(),
                    (m[3] * scale).toFloat(), (m[4] * scale).toFloat(), (m[3] * offsets[i] + m[5]).toFloat()
                )
            )
        }
        used = true
        return moves
    }

    /** The convex hull of the scaled points, without points on a straight side; a box for a hull with almost no area. */
    private fun outline(p: FloatArray, scale: Float, w: Float, h: Float): FloatArray {
        val pts = (0 until p.size / 2).map { floatArrayOf(p[it * 2] * scale, p[it * 2 + 1] * scale) }
            .sortedWith(compareBy<FloatArray> { it[0] }.thenBy { it[1] })
        fun half(list: List<FloatArray>): List<FloatArray> {
            val hull = ArrayList<FloatArray>()
            for (q in list) {
                while (hull.size >= 2 && cross(hull[hull.size - 2], hull[hull.size - 1], q) <= 0.001f) hull.removeAt(hull.size - 1)
                hull.add(q)
            }
            hull.removeAt(hull.size - 1)
            return hull
        }
        val hull = half(pts) + half(pts.asReversed())
        var twice = 0f
        for (k in 1 until hull.size - 1) twice += cross(hull[0], hull[k], hull[k + 1])
        if (hull.size < 3 || twice < 2f) {
            val bw = max(w, 1f)
            val bh = max(h, 1f)
            return floatArrayOf(0f, 0f, bw, 0f, bw, bh, 0f, bh)
        }
        return FloatArray(hull.size * 2) { hull[it / 2][it % 2] }
    }

    private fun cross(o: FloatArray, a: FloatArray, b: FloatArray) = (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])

    /** The affine move from the points [from] to their places in [to] (starting at [at]), from three points far apart. */
    private fun fit(from: FloatArray, to: FloatArray, at: Int): DoubleArray? {
        val n = from.size / 2
        val x0 = from[0].toDouble()
        val y0 = from[1].toDouble()
        val i1 = (1 until n).maxByOrNull { (from[it * 2] - x0) * (from[it * 2] - x0) + (from[it * 2 + 1] - y0) * (from[it * 2 + 1] - y0) } ?: return null
        val ax = from[i1 * 2] - x0
        val ay = from[i1 * 2 + 1] - y0
        val i2 = (1 until n).maxByOrNull { abs(ax * (from[it * 2 + 1] - y0) - ay * (from[it * 2] - x0)) } ?: return null
        val bx = from[i2 * 2] - x0
        val by = from[i2 * 2 + 1] - y0
        val det = ax * by - bx * ay
        if (abs(det) < 1e-9) return null
        val m = DoubleArray(6)
        for (c in 0..1) {
            val q0 = to[at + c].toDouble()
            val d1 = to[at + i1 * 2 + c] - q0
            val d2 = to[at + i2 * 2 + c] - q0
            val a = (d1 * by - d2 * ay) / det
            val b = (ax * d2 - bx * d1) / det
            m[c * 3] = a
            m[c * 3 + 1] = b
            m[c * 3 + 2] = q0 - a * x0 - b * y0
        }
        return m
    }
}
