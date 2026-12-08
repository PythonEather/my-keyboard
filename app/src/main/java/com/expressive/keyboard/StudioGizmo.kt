package com.expressive.keyboard

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * Plugin Studio: the move handles of the viewport. Three arrows (X red, Y green, Z blue) and a square in the middle sit on the
 * selected object. Dragging an arrow moves the object along that axis, dragging the square moves it over the floor (x and z).
 * The maths works on the same camera the preview draws with (SceneFrame), in the preview's picture pixels, so a finger on the
 * screen maps to a ray into the scene. No Android classes here, so it is unit-tested on a plain JVM.
 */
object StudioGizmo {
    const val NONE = -1
    const val AXIS_X = 0
    const val AXIS_Y = 1
    const val AXIS_Z = 2
    const val FLOOR = 3

    /** Where the handles are on the picture. [centre] and the [tips] are pixels; a tip is null when it is behind the camera. */
    class Layout(val centre: FloatArray?, val tips: Array<FloatArray?>, val worldLength: Float)

    private val AXES = arrayOf(floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, 0f, 1f))

    /** A world point as a pixel (x, y) of a [w] × [h] picture, or null when it is behind the camera. */
    fun project(frame: SceneFrame, w: Int, h: Int, p: FloatArray): FloatArray? {
        val m = frame.viewProj
        val cw = m[3] * p[0] + m[7] * p[1] + m[11] * p[2] + m[15]
        if (cw <= 1e-5f) return null
        val cx = m[0] * p[0] + m[4] * p[1] + m[8] * p[2] + m[12]
        val cy = m[1] * p[0] + m[5] * p[1] + m[9] * p[2] + m[13]
        return floatArrayOf((cx / cw * 0.5f + 0.5f) * w, (0.5f - cy / cw * 0.5f) * h)
    }

    /** The ray from the camera through pixel (px, py): origin and a unit direction. */
    fun ray(frame: SceneFrame, w: Int, h: Int, px: Float, py: Float): Array<FloatArray> {
        val tanHalf = frame.params[0]
        val aspect = frame.params[1]
        val nx = (px / w * 2f - 1f) * tanHalf * aspect
        val ny = (1f - py / h * 2f) * tanHalf
        val d = floatArrayOf(
            frame.forward[0] + frame.right[0] * nx + frame.up[0] * ny,
            frame.forward[1] + frame.right[1] * nx + frame.up[1] * ny,
            frame.forward[2] + frame.right[2] * nx + frame.up[2] * ny
        )
        return arrayOf(frame.pos.copyOf(), Mat4.normalize(d))
    }

    /** The handles of an object at [origin]: arrows about [armPx] pixels long, whatever the distance. */
    fun layout(frame: SceneFrame, w: Int, h: Int, origin: FloatArray, armPx: Float = 52f): Layout {
        val dx = origin[0] - frame.pos[0]
        val dy = origin[1] - frame.pos[1]
        val dz = origin[2] - frame.pos[2]
        val depth = max(0.001f, dx * frame.forward[0] + dy * frame.forward[1] + dz * frame.forward[2])
        // the height of one pixel at that distance, in world units
        val perPixel = 2f * frame.params[0] * depth / h
        val len = max(1e-4f, armPx * perPixel)
        val centre = project(frame, w, h, origin)
        val tips = Array(3) { a ->
            project(frame, w, h, floatArrayOf(origin[0] + AXES[a][0] * len, origin[1] + AXES[a][1] * len, origin[2] + AXES[a][2] * len))
        }
        return Layout(centre, tips, len)
    }

    private fun distToSegment(px: Float, py: Float, a: FloatArray, b: FloatArray): Float {
        val vx = b[0] - a[0]
        val vy = b[1] - a[1]
        val l2 = vx * vx + vy * vy
        val t = if (l2 < 1e-6f) 0f else (((px - a[0]) * vx + (py - a[1]) * vy) / l2).coerceIn(0f, 1f)
        val cx = a[0] + vx * t
        val cy = a[1] + vy * t
        return sqrt((px - cx) * (px - cx) + (py - cy) * (py - cy))
    }

    /** Which handle a touch at pixel (px, py) hits: an axis, [FLOOR] (the middle square) or [NONE]. */
    fun hit(layout: Layout, px: Float, py: Float, reachPx: Float = 24f, centrePx: Float = 16f): Int {
        val c = layout.centre ?: return NONE
        val dc = sqrt((px - c[0]) * (px - c[0]) + (py - c[1]) * (py - c[1]))
        if (dc <= centrePx) return FLOOR
        var best = NONE
        var bestD = reachPx
        for (a in 0 until 3) {
            val tip = layout.tips[a] ?: continue
            val d = distToSegment(px, py, c, tip)
            if (d <= bestD) { bestD = d; best = a }
        }
        return best
    }

    /**
     * How far along [axis] a finger moved the object, in world units: the axis line of the object is compared with the rays
     * through the pixel where the finger went down and the pixel where it is now. Null when the axis points at the camera.
     */
    fun dragAxis(frame: SceneFrame, w: Int, h: Int, origin: FloatArray, axis: Int, fromX: Float, fromY: Float, toX: Float, toY: Float): Float? {
        val a = AXES[axis]
        val t0 = alongAxis(frame, w, h, origin, a, fromX, fromY) ?: return null
        val t1 = alongAxis(frame, w, h, origin, a, toX, toY) ?: return null
        return t1 - t0
    }

    /** The parameter t of the point of the line origin + t·axis that is closest to the ray through the pixel. */
    private fun alongAxis(frame: SceneFrame, w: Int, h: Int, origin: FloatArray, axis: FloatArray, px: Float, py: Float): Float? {
        val r = ray(frame, w, h, px, py)
        val o = r[0]
        val d = r[1]
        val w0x = origin[0] - o[0]
        val w0y = origin[1] - o[1]
        val w0z = origin[2] - o[2]
        val b = Mat4.dot(axis, d)
        val denom = 1f - b * b
        if (denom < 1e-3f) return null
        val dd = Mat4.dot(axis, floatArrayOf(w0x, w0y, w0z))
        val e = Mat4.dot(d, floatArrayOf(w0x, w0y, w0z))
        return (b * e - dd) / denom
    }

    /** The point where the ray through the pixel meets the horizontal plane y = [y], or null (looking along the floor, or up). */
    private fun onFloor(frame: SceneFrame, w: Int, h: Int, y: Float, px: Float, py: Float): FloatArray? {
        val r = ray(frame, w, h, px, py)
        val o = r[0]
        val d = r[1]
        if (abs(d[1]) < 0.05f) return null
        val s = (y - o[1]) / d[1]
        if (s <= 0f) return null
        return floatArrayOf(o[0] + d[0] * s, y, o[2] + d[2] * s)
    }

    /**
     * The new position of an object that was at [start] when the finger went down at (fromX, fromY) and is now at (toX, toY),
     * dragging [handle]. [step] > 0 rounds the moved numbers to a multiple of it. Null when this finger position says nothing
     * (the arrow points at the camera, the floor is edge-on).
     */
    fun moved(
        frame: SceneFrame, w: Int, h: Int, start: FloatArray, handle: Int,
        fromX: Float, fromY: Float, toX: Float, toY: Float, step: Float = 0f
    ): FloatArray? {
        val out = start.copyOf()
        when (handle) {
            AXIS_X, AXIS_Y, AXIS_Z -> {
                val amount = dragAxis(frame, w, h, start, handle, fromX, fromY, toX, toY) ?: return null
                out[handle] = snap(start[handle] + amount, step)
            }
            FLOOR -> {
                val a = onFloor(frame, w, h, start[1], fromX, fromY) ?: return null
                val b = onFloor(frame, w, h, start[1], toX, toY) ?: return null
                out[0] = snap(start[0] + (b[0] - a[0]), step)
                out[2] = snap(start[2] + (b[2] - a[2]), step)
            }
            else -> return null
        }
        for (i in 0 until 3) if (out[i].isNaN() || out[i].isInfinite()) return null
        return out
    }

    fun snap(v: Float, step: Float): Float = if (step > 0f) Math.round(v / step) * step else v

    /** A round step for snapping in a scene of this size (about 1/50 of it): 0.01, 0.05, 0.1, 0.25, 0.5, 1, 5, 10, 50 … */
    fun niceStep(extent: Float): Float {
        val target = max(1e-4f, extent / 50f)
        // the small addition keeps 0.01 (stored as 0.0099999998) from being counted as "a thousandth"
        val base = Math.pow(10.0, floor(Math.log10(target.toDouble()) + 1e-6)).toFloat()
        val r = target / base
        val m = when {
            r >= 5f -> 5f
            r >= 2.5f -> 2.5f
            r >= 1f -> 1f
            else -> 1f
        }
        return min(1e6f, base * m)
    }

    /** The distance along a ray at which it enters the box [b] (minX, minY, minZ, maxX, maxY, maxZ), or null when it misses. */
    fun rayBox(o: FloatArray, d: FloatArray, b: FloatArray): Float? {
        var tMin = 0f
        var tMax = Float.MAX_VALUE
        for (a in 0 until 3) {
            if (abs(d[a]) < 1e-9f) {
                if (o[a] < b[a] || o[a] > b[3 + a]) return null
            } else {
                var t1 = (b[a] - o[a]) / d[a]
                var t2 = (b[3 + a] - o[a]) / d[a]
                if (t1 > t2) { val s = t1; t1 = t2; t2 = s }
                if (t1 > tMin) tMin = t1
                if (t2 < tMax) tMax = t2
                if (tMin > tMax) return null
            }
        }
        return tMin
    }

    /** The id of the nearest box a [ray] (origin and direction) hits, or null. Used by the real renderer, which has no picture to read an id from. */
    fun pickBoxes(ray: Array<FloatArray>, boxes: List<Pair<String, FloatArray>>): String? {
        var best: String? = null
        var bestT = Float.MAX_VALUE
        for ((id, b) in boxes) {
            val t = rayBox(ray[0], ray[1], b) ?: continue
            if (t < bestT) { bestT = t; best = id }
        }
        return best
    }

    /** The 8 corners of a box; bit 0 of the index is x, bit 1 is y, bit 2 is z (0 = the minimum). */
    fun boxCorners(b: FloatArray): Array<FloatArray> = Array(8) { i ->
        floatArrayOf(if (i and 1 == 0) b[0] else b[3], if (i and 2 == 0) b[1] else b[4], if (i and 4 == 0) b[2] else b[5])
    }

    /** The 12 edges of a box as pairs of corner indexes: two corners that differ in one bit. */
    val BOX_EDGES: Array<IntArray> = Array(12) { n ->
        val bit = n / 4
        val k = n % 4
        // the four corners with that bit off, in order
        val low = (0 until 8).filter { it and (1 shl bit) == 0 }[k]
        intArrayOf(low, low or (1 shl bit))
    }
}
