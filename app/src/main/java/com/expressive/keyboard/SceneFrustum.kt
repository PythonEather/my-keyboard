package com.expressive.keyboard

import kotlin.math.max
import kotlin.math.sqrt

/**
 * The visibility test of the 3D scene, made cheap (12.1.0). The six planes of the view are taken from the view-projection
 * matrix once per frame ([set]). [visible] then answers for one object without building anything: first a bounding sphere
 * against the planes, and only if the sphere is not clearly outside, the same box test as [SceneEffects.visible] (done without
 * allocating). A sphere that is wholly outside one plane has its whole box outside it too, so the answer is always the same as
 * [SceneEffects.visible]: this only reaches it sooner. Pure Kotlin: FrustumTest runs on the computer.
 */
internal class Frustum {
    /** Six planes a*x + b*y + c*z + d >= 0 inside, normalised so that the left side is a distance. */
    private val planes = FloatArray(24)
    private val m = FloatArray(16)

    fun set(vp: FloatArray) {
        // Gribb-Hartmann: rows of the column-major matrix added to and taken from the fourth row
        for (i in 0 until 3) for (sign in 0 until 2) {
            val s = if (sign == 0) 1f else -1f
            val o = (i * 2 + sign) * 4
            planes[o] = vp[3] + s * vp[i]
            planes[o + 1] = vp[7] + s * vp[4 + i]
            planes[o + 2] = vp[11] + s * vp[8 + i]
            planes[o + 3] = vp[15] + s * vp[12 + i]
            val len = sqrt(planes[o] * planes[o] + planes[o + 1] * planes[o + 1] + planes[o + 2] * planes[o + 2])
            if (len > 1e-12f) for (k in 0 until 4) planes[o + k] /= len
        }
    }

    /** True when the sphere is wholly outside one plane of the view. A small margin keeps the answer on the safe side. */
    fun sphereOutside(x: Float, y: Float, z: Float, r: Float): Boolean {
        val rr = r * 1.002f + 1e-4f
        for (p in 0 until 6) {
            val o = p * 4
            if (planes[o] * x + planes[o + 1] * y + planes[o + 2] * z + planes[o + 3] < -rr) return true
        }
        return false
    }

    /**
     * 12.1.0 beta 16: true when the sphere lies wholly inside all six planes, by the same margin [sphereOutside] uses on the other side.
     * Every point of the sphere then passes every plane, so every corner of the box inside it does too.
     */
    fun sphereInside(x: Float, y: Float, z: Float, r: Float): Boolean {
        val rr = r * 1.002f + 1e-4f
        for (p in 0 until 6) {
            val o = p * 4
            if (planes[o] * x + planes[o + 1] * y + planes[o + 2] * z + planes[o + 3] < rr) return false
        }
        return true
    }

    /**
     * False when the box [b] (min xyz, max xyz) of a model lies wholly outside one side of the view; the same answer as
     * SceneEffects.visible(viewProj, model, b, grow). [vp] is the matrix [set] was given.
     */
    fun visible(vp: FloatArray, model: FloatArray, b: FloatArray, grow: Float): Boolean {
        val ext = max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2]))
        val pad = grow * ext
        // bounding sphere: the centre of the box in world space, the half diagonal of the padded box, times the largest stretch of the model
        val lx = (b[0] + b[3]) * 0.5f
        val ly = (b[1] + b[4]) * 0.5f
        val lz = (b[2] + b[5]) * 0.5f
        val hx = (b[3] - b[0]) * 0.5f + pad
        val hy = (b[4] - b[1]) * 0.5f + pad
        val hz = (b[5] - b[2]) * 0.5f + pad
        val half = sqrt(hx * hx + hy * hy + hz * hz)
        val s0 = model[0] * model[0] + model[1] * model[1] + model[2] * model[2]
        val s1 = model[4] * model[4] + model[5] * model[5] + model[6] * model[6]
        val s2 = model[8] * model[8] + model[9] * model[9] + model[10] * model[10]
        val stretch = sqrt(max(s0, max(s1, s2)))
        val wx = model[0] * lx + model[4] * ly + model[8] * lz + model[12]
        val wy = model[1] * lx + model[5] * ly + model[9] * lz + model[13]
        val wz = model[2] * lx + model[6] * ly + model[10] * lz + model[14]
        if (sphereOutside(wx, wy, wz, half * stretch)) return false
        // 12.1.0 beta 16: an object well inside the view (most of them) needs no box test: no corner can be outside any side
        if (sphereInside(wx, wy, wz, half * stretch)) return true
        return boxVisible(vp, model, b, pad)
    }

    /** The same answer as [visible], with the sphere already worked out (see [ObjMemo]). */
    fun visibleAt(vp: FloatArray, model: FloatArray, b: FloatArray, grow: Float, x: Float, y: Float, z: Float, r: Float): Boolean {
        if (sphereOutside(x, y, z, r)) return false
        if (sphereInside(x, y, z, r)) return true
        return boxVisible(vp, model, b, grow * max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2])))
    }

    private fun boxVisible(vp: FloatArray, model: FloatArray, b: FloatArray, pad: Float): Boolean {
        // the box test of SceneEffects.visible, with the product kept in a reused array
        for (c in 0 until 4) for (r in 0 until 4) {
            var s = 0f
            for (k in 0 until 4) s += vp[k * 4 + r] * model[c * 4 + k]
            m[c * 4 + r] = s
        }
        var outside = 63
        for (i in 0 until 8) {
            val px = if (i and 1 == 0) b[0] - pad else b[3] + pad
            val py = if (i and 2 == 0) b[1] - pad else b[4] + pad
            val pz = if (i and 4 == 0) b[2] - pad else b[5] + pad
            val cx = m[0] * px + m[4] * py + m[8] * pz + m[12]
            val cy = m[1] * px + m[5] * py + m[9] * pz + m[13]
            val cz = m[2] * px + m[6] * py + m[10] * pz + m[14]
            val w = m[3] * px + m[7] * py + m[11] * pz + m[15]
            var o = 0
            if (cx < -w) o = o or 1
            if (cx > w) o = o or 2
            if (cy < -w) o = o or 4
            if (cy > w) o = o or 8
            if (cz < -w) o = o or 16
            if (cz > w) o = o or 32
            outside = outside and o
        }
        return outside == 0
    }
}
