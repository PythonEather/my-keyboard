package com.expressive.keyboard

import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt

/*
 * 12.2.0 beta 33, PocketLight Model editor: the touch gizmo.
 *
 * With faces picked, three handles sit on the middle of the picked faces, one for each axis (red x, green y, blue z):
 *  - Move: an arrow for each axis. Dragging its tip moves the picked faces along that axis.
 *  - Turn: a ring for each axis with a dot on it. Dragging the dot round the ring turns the picked faces round that axis.
 *  - Scale: a square at the end of each arm (that axis only) and one in the middle (all three together).
 *
 * 12.2.0 beta 38: the same handles work on picked points (Pick: Points). [centerOfPoints] is where they sit and [applyPoints] moves, turns or
 * scales the picked points only (a face that uses them stretches), so a single corner can be dragged along an axis.
 *
 * This file is the maths and nothing else: where the handles are on the screen ([layout]), which one a finger touched ([hit]) and what the
 * mesh looks like after a drag ([apply]). The screen code (PluginStudioMesh.kt) draws the handles and feeds it the finger. The drag always
 * starts from the state before it (so the faces do not drift) and the editor puts one step on the undo list when the finger lifts.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object MeshGizmo {
    const val OFF = 0
    const val MOVE = 1
    const val TURN = 2
    const val SCALE = 3

    /** The handle number of the middle square of Scale. */
    const val CENTER = 3

    /** How long an arm (or the radius of a ring) is on the screen, in pixels. */
    const val ARM = 96f

    /** How much of a radian the world step is when the direction of a ring is measured on the screen. */
    private const val RING_STEP = 0.05f

    private val AXIS = arrayOf(floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, 0f, 1f))

    /** The point of a ring where its dot sits, for each axis: y for x, z for y, x for z. */
    private val RING_U = arrayOf(floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f))

    /** The direction the dot moves when the turn grows (axis x [RING_U]): z for x, x for y, y for z. */
    private val RING_T = arrayOf(floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f))

    /** The middle of the points of the picked faces (the point Scale works round), or null when nothing is picked. */
    fun center(mesh: EditMesh, sel: Set<Int>): FloatArray? {
        val used = LinkedHashSet<Int>()
        for (f in sel) if (f in mesh.faces.indices) for (v in mesh.faces[f].ids) used += v
        if (used.isEmpty()) return null
        var cx = 0f
        var cy = 0f
        var cz = 0f
        for (v in used) { cx += mesh.pos[v * 3]; cy += mesh.pos[v * 3 + 1]; cz += mesh.pos[v * 3 + 2] }
        return floatArrayOf(cx / used.size, cy / used.size, cz / used.size)
    }

    /** The middle of the points [pts] (the point Scale and Turn work round), or null when none of them exists. */
    fun centerOfPoints(mesh: EditMesh, pts: Collection<Int>): FloatArray? {
        val list = pts.filter { it in 0 until mesh.vertexCount }.distinct()
        if (list.isEmpty()) return null
        var cx = 0f
        var cy = 0f
        var cz = 0f
        for (v in list) { cx += mesh.pos[v * 3]; cy += mesh.pos[v * 3 + 1]; cz += mesh.pos[v * 3 + 2] }
        return floatArrayOf(cx / list.size, cy / list.size, cz / list.size)
    }

    /**
     * Where the gizmo is on the screen. [hx], [hy] are the three handles; [dx], [dy] the unit direction on the screen along which dragging a
     * handle counts (zero when the handle is edge-on and cannot be dragged); [perUnit] how many pixels of that drag make one unit of the
     * change: one world unit for Move, one radian for Turn, a factor of 1 for Scale. [len] is the arm in world units.
     */
    class Layout(
        val mode: Int,
        val cx: Float,
        val cy: Float,
        val len: Float,
        val hx: FloatArray,
        val hy: FloatArray,
        val dx: FloatArray,
        val dy: FloatArray,
        val perUnit: FloatArray
    )

    /** Where the point [axis] of a ring of radius [len] round [c] is, [theta] radians from the dot. Used to draw the rings. */
    fun ringPoint(c: FloatArray, len: Float, axis: Int, theta: Float, out: FloatArray) {
        val co = kotlin.math.cos(theta)
        val si = kotlin.math.sin(theta)
        for (i in 0 until 3) out[i] = c[i] + len * (RING_U[axis][i] * co + RING_T[axis][i] * si)
    }

    /** The gizmo for [mode] on the point [c] as [view] sees it; null when [c] is behind the eye. */
    fun layout(mode: Int, c: FloatArray, view: MeshView): Layout? {
        val o = FloatArray(3)
        if (!view.project(c[0], c[1], c[2], o)) return null
        val cx = o[0]
        val cy = o[1]
        val len = view.unitsPerPixel(o[2]) * ARM
        val hx = FloatArray(3)
        val hy = FloatArray(3)
        val dx = FloatArray(3)
        val dy = FloatArray(3)
        val per = FloatArray(3)
        val p = FloatArray(3)
        val q = FloatArray(3)
        for (a in 0 until 3) {
            if (mode == TURN) {
                val w = FloatArray(3) { c[it] + RING_U[a][it] * len }
                if (!view.project(w[0], w[1], w[2], p)) { hx[a] = cx; hy[a] = cy; continue }
                hx[a] = p[0]; hy[a] = p[1]
                val w2 = FloatArray(3) { w[it] + RING_T[a][it] * len * RING_STEP }
                if (!view.project(w2[0], w2[1], w2[2], q)) continue
                val ddx = q[0] - p[0]
                val ddy = q[1] - p[1]
                val l = sqrt(ddx * ddx + ddy * ddy)
                if (l < 0.2f) continue
                dx[a] = ddx / l; dy[a] = ddy / l
                per[a] = l / RING_STEP
            } else {
                val w = FloatArray(3) { c[it] + AXIS[a][it] * len }
                if (!view.project(w[0], w[1], w[2], p)) { hx[a] = cx; hy[a] = cy; continue }
                hx[a] = p[0]; hy[a] = p[1]
                val ddx = p[0] - cx
                val ddy = p[1] - cy
                val l = sqrt(ddx * ddx + ddy * ddy)
                if (l < 6f) continue // the axis points at the eye: nothing to drag along
                dx[a] = ddx / l; dy[a] = ddy / l
                per[a] = if (mode == MOVE) l / len else l
            }
        }
        return Layout(mode, cx, cy, len, hx, hy, dx, dy, per)
    }

    /** What [apply] does, for the picked points [pts] of [before]: the mesh after the drag. The faces keep their points, so nothing is renumbered. */
    fun applyPoints(before: EditMesh, pts: Collection<Int>, l: Layout, h: Int, ddx: Float, ddy: Float, snap: Boolean, step: Float, angleStep: Float, c: FloatArray): EditMesh {
        val list = pts.filter { it in 0 until before.vertexCount }.distinct()
        if (list.isEmpty()) return before
        val pos = before.pos.copyOf()
        fun scaleAll(sx: Float, sy: Float, sz: Float) {
            for (v in list) {
                pos[v * 3] = c[0] + (before.pos[v * 3] - c[0]) * sx
                pos[v * 3 + 1] = c[1] + (before.pos[v * 3 + 1] - c[1]) * sy
                pos[v * 3 + 2] = c[2] + (before.pos[v * 3 + 2] - c[2]) * sz
            }
        }
        if (h == CENTER) {
            var f = 2.0.pow(((ddx - ddy) / ARM).toDouble()).toFloat()
            if (snap) f = round(f * 10f) / 10f
            f = f.coerceIn(0.1f, 20f)
            scaleAll(f, f, f)
            return EditMesh(pos, before.faces, before.parts)
        }
        if (h !in 0..2 || l.perUnit[h] <= 0f) return before
        val amount = (ddx * l.dx[h] + ddy * l.dy[h]) / l.perUnit[h]
        when (l.mode) {
            MOVE -> {
                var d = amount
                if (snap && step > 0f) d = round(d / step) * step
                for (v in list) pos[v * 3 + h] += d
            }
            SCALE -> {
                var f = 1f + amount
                if (snap) f = round(f * 10f) / 10f
                f = f.coerceIn(0.1f, 20f)
                val s = floatArrayOf(1f, 1f, 1f)
                s[h] = f
                scaleAll(s[0], s[1], s[2])
            }
            TURN -> {
                var deg = Math.toDegrees(amount.toDouble()).toFloat()
                if (snap && angleStep > 0f) deg = round(deg / angleStep) * angleStep
                val t = FloatArray(3)
                t[h] = deg
                for (v in list) {
                    val r = MeshMath.rotate(before.pos[v * 3] - c[0], before.pos[v * 3 + 1] - c[1], before.pos[v * 3 + 2] - c[2], t[0], t[1], t[2])
                    pos[v * 3] = c[0] + r[0]; pos[v * 3 + 1] = c[1] + r[1]; pos[v * 3 + 2] = c[2] + r[2]
                }
            }
            else -> return before
        }
        return EditMesh(pos, before.faces, before.parts)
    }

    /** The handle under (px, py) within [radius] pixels: 0 to 2 an axis, [CENTER] the middle square of Scale, -1 nothing. The nearest wins. */
    fun hit(l: Layout, px: Float, py: Float, radius: Float): Int {
        var best = -1
        var bd = radius * radius
        for (a in 0 until 3) {
            if (l.perUnit[a] <= 0f) continue
            val d = (l.hx[a] - px) * (l.hx[a] - px) + (l.hy[a] - py) * (l.hy[a] - py)
            if (d <= bd) { best = a; bd = d }
        }
        if (l.mode == SCALE) {
            val d = (l.cx - px) * (l.cx - px) + (l.cy - py) * (l.cy - py)
            if (d <= bd) best = CENTER
        }
        return best
    }

    /**
     * The state after the finger has moved ([ddx], [ddy]) pixels from where it touched handle [h]. [before] is the state when the finger came
     * down and [c] the middle from [center]. With [snap] a move goes in steps of [step] units, a turn in steps of [angleStep] degrees and a
     * scale in steps of 10 %.
     */
    fun apply(before: MeshState, l: Layout, h: Int, ddx: Float, ddy: Float, snap: Boolean, step: Float, angleStep: Float, c: FloatArray): MeshState {
        if (h == CENTER) {
            var f = 2.0.pow(((ddx - ddy) / ARM).toDouble()).toFloat()
            if (snap) f = round(f * 10f) / 10f
            f = f.coerceIn(0.1f, 20f)
            return MeshOps.scale(before, f, f, f)
        }
        if (h !in 0..2 || l.perUnit[h] <= 0f) return before
        val amount = (ddx * l.dx[h] + ddy * l.dy[h]) / l.perUnit[h]
        val v = FloatArray(3)
        return when (l.mode) {
            MOVE -> {
                var d = amount
                if (snap && step > 0f) d = round(d / step) * step
                v[h] = d
                MeshOps.move(before, v[0], v[1], v[2])
            }
            SCALE -> {
                var f = 1f + amount
                if (snap) f = round(f * 10f) / 10f
                f = f.coerceIn(0.1f, 20f)
                val s = floatArrayOf(1f, 1f, 1f)
                s[h] = f
                MeshOps.scale(before, s[0], s[1], s[2])
            }
            TURN -> {
                var deg = Math.toDegrees(amount.toDouble()).toFloat()
                if (snap && angleStep > 0f) deg = round(deg / angleStep) * angleStep
                v[h] = deg
                MeshOps.rotate(before, v[0], v[1], v[2], c)
            }
            else -> before
        }
    }
}
