package com.expressive.keyboard

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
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

    /** What the handles do: move (arrows), rotate (three rings) or scale (arrows with squares). Like W, E and R in Unity. */
    const val MODE_MOVE = 0
    const val MODE_ROTATE = 1
    const val MODE_SCALE = 2

    /** Where the handles are on the picture. [centre] and the [tips] are pixels; a tip is null when it is behind the camera. */
    class Layout(val centre: FloatArray?, val tips: Array<FloatArray?>, val worldLength: Float, val bases: Array<FloatArray?>)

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
    fun layout(frame: SceneFrame, w: Int, h: Int, origin: FloatArray, armPx: Float = 52f, axes: Array<FloatArray> = AXES, clear: FloatArray? = null): Layout {
        val dx = origin[0] - frame.pos[0]
        val dy = origin[1] - frame.pos[1]
        val dz = origin[2] - frame.pos[2]
        val depth = max(0.001f, dx * frame.forward[0] + dy * frame.forward[1] + dz * frame.forward[2])
        // the height of one pixel at that distance, in world units
        val perPixel = 2f * frame.params[0] * depth / h
        val len = max(1e-4f, armPx * perPixel)
        val centre = project(frame, w, h, origin)
        // 12.3.0 beta 45: an arrow starts where the object ends (at most 110 px out), so it does not cover what it moves
        fun gap(a: Int) = min(clear?.get(a) ?: 0f, 110f * perPixel)
        fun along(a: Int, d: Float) = project(frame, w, h, floatArrayOf(origin[0] + axes[a][0] * d, origin[1] + axes[a][1] * d, origin[2] + axes[a][2] * d))
        val bases = Array(3) { a -> along(a, gap(a)) }
        val tips = Array(3) { a -> along(a, gap(a) + len) }
        return Layout(centre, tips, len, bases)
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
            val d = distToSegment(px, py, layout.bases[a] ?: c, tip)
            if (d <= bestD) { bestD = d; best = a }
        }
        return best
    }

    /**
     * How far along [axis] a finger moved the object, in world units: the axis line of the object is compared with the rays
     * through the pixel where the finger went down and the pixel where it is now. Null when the axis points at the camera.
     */
    fun dragAxis(
        frame: SceneFrame, w: Int, h: Int, origin: FloatArray, axis: Int, fromX: Float, fromY: Float, toX: Float, toY: Float,
        axes: Array<FloatArray> = AXES
    ): Float? {
        val a = axes[axis]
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

    /** 12.1.0 beta 62: where the ray through the pixel meets the floor y = [y] (null looking along it or up): where a dropped model lands. */
    fun floorPoint(frame: SceneFrame, w: Int, h: Int, y: Float, px: Float, py: Float): FloatArray? = onFloor(frame, w, h, y, px, py)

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

    // ------------------------------------------------------------------ scale and rotate (beta 61)

    /** Where the object's own X, Y and Z point in the world: the columns of its rotation. */
    fun localAxes(rotDeg: FloatArray): Array<FloatArray> {
        val m = Mat4.rotation(rotDeg[0], rotDeg[1], rotDeg[2])
        return arrayOf(floatArrayOf(m[0], m[1], m[2]), floatArrayOf(m[4], m[5], m[6]), floatArrayOf(m[8], m[9], m[10]))
    }

    /**
     * The new scale of an object that had [start] when the finger went down on [handle] of its scale handles (arrows along its own
     * axes). Dragging an arrow by its own length doubles that axis; the square in the middle scales all three, up when the finger
     * goes up the screen. [armLen] is the world length of an arrow ([Layout.worldLength]). [step] > 0 rounds the result.
     */
    fun scaled(
        frame: SceneFrame, w: Int, h: Int, origin: FloatArray, rotDeg: FloatArray, start: FloatArray, handle: Int, armLen: Float,
        fromX: Float, fromY: Float, toX: Float, toY: Float, step: Float = 0f
    ): FloatArray? {
        val out = start.copyOf()
        when (handle) {
            AXIS_X, AXIS_Y, AXIS_Z -> {
                val amount = dragAxis(frame, w, h, origin, handle, fromX, fromY, toX, toY, localAxes(rotDeg)) ?: return null
                out[handle] = max(0.01f, snap(start[handle] * (armLen + amount) / armLen, step))
            }
            FLOOR -> {
                val f = max(0.05f, 1f + (fromY - toY) / 100f)
                for (i in 0 until 3) out[i] = max(0.01f, snap(start[i] * f, step))
            }
            else -> return null
        }
        for (i in 0 until 3) if (out[i].isNaN() || out[i].isInfinite()) return null
        return out
    }

    /**
     * The axes the three rotation rings turn about, for the angles x, y, z (degrees). A ring turns exactly one Euler angle, so the
     * rings are the Euler angles' own axes: Y is the world's up; X is the world's X turned by the yaw; Z is the object's front
     * after yaw and pitch. (The engine's rotation is R = Ry · Rx · Rz.)
     */
    fun ringAxes(rotDeg: FloatArray): Array<FloatArray> {
        val ry = Mat4.rotation(0f, rotDeg[1], 0f)
        val ryx = Mat4.rotation(rotDeg[0], rotDeg[1], 0f)
        return arrayOf(floatArrayOf(ry[0], ry[1], ry[2]), floatArrayOf(0f, 1f, 0f), floatArrayOf(ryx[8], ryx[9], ryx[10]))
    }

    private const val RING_POINTS = 48

    /** Two unit vectors u, v that lie in the plane of a ring with normal [n], with u × v = n. */
    private fun planeBasis(n: FloatArray): Array<FloatArray> {
        val helper = if (abs(n[1]) < 0.9f) floatArrayOf(0f, 1f, 0f) else floatArrayOf(1f, 0f, 0f)
        val u = Mat4.normalize(cross(n, helper))
        val v = cross(n, u)
        return arrayOf(u, v)
    }

    private fun cross(a: FloatArray, b: FloatArray) =
        floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

    /** The three rotation rings as pixel polylines (a point is null when it is behind the camera). */
    class RingLayout(val rings: Array<Array<FloatArray?>>, val worldRadius: Float)

    fun ringLayout(frame: SceneFrame, w: Int, h: Int, origin: FloatArray, rotDeg: FloatArray, armPx: Float = 64f, minRadius: Float = 0f): RingLayout {
        val len = layout(frame, w, h, origin, armPx).worldLength
        val radius = max(len, min(minRadius, len * 2.2f))
        val axes = ringAxes(rotDeg)
        val rings = Array(3) { a ->
            val (u, v) = planeBasis(axes[a])
            Array(RING_POINTS + 1) { i ->
                val t = (i % RING_POINTS) * (2.0 * Math.PI / RING_POINTS)
                val c = cos(t).toFloat() * radius
                val s = sin(t).toFloat() * radius
                project(frame, w, h, floatArrayOf(origin[0] + u[0] * c + v[0] * s, origin[1] + u[1] * c + v[1] * s, origin[2] + u[2] * c + v[2] * s))
            }
        }
        return RingLayout(rings, radius)
    }

    /** Which ring (0 = X, 1 = Y, 2 = Z) a touch at pixel (px, py) is on, or [NONE]. */
    fun hitRing(l: RingLayout, px: Float, py: Float, reachPx: Float = 22f): Int {
        var best = NONE
        var bestD = reachPx
        for (a in 0 until 3) {
            val pts = l.rings[a]
            for (i in 0 until pts.size - 1) {
                val p = pts[i] ?: continue
                val q = pts[i + 1] ?: continue
                val d = distToSegment(px, py, p, q)
                if (d <= bestD) { bestD = d; best = a }
            }
        }
        return best
    }

    /** The angle (radians) of the point where the ray through the pixel meets the ring's plane, seen from [origin]. Null when the plane is edge-on. */
    private fun ringAngle(frame: SceneFrame, w: Int, h: Int, origin: FloatArray, n: FloatArray, px: Float, py: Float): Float? {
        val r = ray(frame, w, h, px, py)
        val denom = Mat4.dot(r[1], n)
        if (abs(denom) < 0.12f) return null
        val t = Mat4.dot(floatArrayOf(origin[0] - r[0][0], origin[1] - r[0][1], origin[2] - r[0][2]), n) / denom
        if (t <= 0f) return null
        val p = floatArrayOf(r[0][0] + r[1][0] * t - origin[0], r[0][1] + r[1][1] * t - origin[1], r[0][2] + r[1][2] * t - origin[2])
        val (u, v) = planeBasis(n)
        return atan2(Mat4.dot(p, v), Mat4.dot(p, u))
    }

    /**
     * The new rotation (degrees) of an object that had [start] when the finger went down on ring [handle] at (fromX, fromY) and is
     * now at (toX, toY): the angle the finger went round the ring is added to that one Euler angle. [step] > 0 rounds the angle.
     */
    fun rotated(
        frame: SceneFrame, w: Int, h: Int, origin: FloatArray, start: FloatArray, handle: Int,
        fromX: Float, fromY: Float, toX: Float, toY: Float, step: Float = 0f
    ): FloatArray? {
        if (handle !in 0..2) return null
        val n = ringAxes(start)[handle]
        val a0 = ringAngle(frame, w, h, origin, n, fromX, fromY) ?: return null
        val a1 = ringAngle(frame, w, h, origin, n, toX, toY) ?: return null
        var d = a1 - a0
        while (d > Math.PI) d -= (2 * Math.PI).toFloat()
        while (d < -Math.PI) d += (2 * Math.PI).toFloat()
        val out = start.copyOf()
        out[handle] = snap(start[handle] + Math.toDegrees(d.toDouble()).toFloat(), step)
        if (out[handle].isNaN() || out[handle].isInfinite()) return null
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
