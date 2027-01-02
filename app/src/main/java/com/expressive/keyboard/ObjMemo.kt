package com.expressive.keyboard

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * What the 3D renderer remembers about one object made for drawing: its matrices and its bounding spheres. They are worked out
 * again only when pos, rot, scale or the model's box change, so an object that stands still costs a few comparisons a frame.
 * Pure Kotlin (no Android).
 */
internal class ObjMemo {
    private val key = FloatArray(9)
    private var box: FloatArray? = null
    val model = FloatArray(16)
    val normal = FloatArray(9)
    /** What the renderer keeps for this object between frames (its surfaces). Only the renderer reads it. */
    var kept: Any? = null
    /** 12.3.0 beta 54: the joint rows of a pose that holds still, and what they were worked out from. */
    var restRows: FloatArray? = null
    var restGpu: Any? = null
    var restCur: Any? = null
    var restPrev: Any? = null
    var restPose: Any? = null
    // 12.3.0 beta 55: the ground footprint for simple shadows, kept while the object stands still
    private var footBox: FloatArray? = null
    private var footPos: FloatArray? = null
    private var footScale: FloatArray? = null
    private var footYaw = 0f
    private var foot: FloatArray? = null

    /** [SceneGrounding.footprint], worked out again only when its inputs change. pos and scale arrays are never written into. */
    fun footprint(b: FloatArray, pos: FloatArray, yaw: Float, scale: FloatArray): FloatArray {
        val known = foot
        if (known != null && footBox === b && footPos === pos && footScale === scale && footYaw == yaw) return known
        val out = known ?: FloatArray(7).also { foot = it }
        SceneGrounding.footprint(b, pos, yaw, scale, out)
        footBox = b
        footPos = pos
        footScale = scale
        footYaw = yaw
        return out
    }

    /** The centre of the model's box in the world. */
    var x = 0f
        private set
    var y = 0f
        private set
    var z = 0f
        private set
    /** The radius the view tests use: the half diagonal of the padded box times the largest stretch of the model. */
    var radius = 0f
        private set
    var maxScale = 0f
        private set
    /** How far the object can reach from its position, for the draw distance. */
    var reach = 0f
        private set

    /** 12.3.0 beta 56: the block of space this object was filed in while out of view; dropped when it changes. */
    var cell: CullCell? = null

    /** True when the remembered matrices and sphere still belong to these values. */
    fun same(pos: FloatArray, rot: FloatArray, scale: FloatArray, b: FloatArray): Boolean {
        val k = key
        return box === b &&
            k[0] == pos[0] && k[1] == pos[1] && k[2] == pos[2] && k[3] == rot[0] && k[4] == rot[1] && k[5] == rot[2] &&
            k[6] == scale[0] && k[7] == scale[1] && k[8] == scale[2]
    }

    /**
     * [b] is the model's box (min xyz, max xyz), [grow] the share of its longest side added around it for the view tests.
     * [quick] (12.3.0 beta 62, fast lane): the same results with less work. A move without a turn or a new size only shifts the
     * matrix and the centre, and the normal matrix comes from the matrix itself instead of being inverted.
     */
    fun update(pos: FloatArray, rot: FloatArray, scale: FloatArray, b: FloatArray, grow: Float, quick: Boolean = false) {
        if (same(pos, rot, scale, b)) return
        val k = key
        cell = null
        if (quick && box === b && k[3] == rot[0] && k[4] == rot[1] && k[5] == rot[2] && k[6] == scale[0] && k[7] == scale[1] && k[8] == scale[2]) {
            k[0] = pos[0]; k[1] = pos[1]; k[2] = pos[2]
            model[12] = pos[0]; model[13] = pos[1]; model[14] = pos[2]
            centre(b)
            return
        }
        box = b
        k[0] = pos[0]; k[1] = pos[1]; k[2] = pos[2]; k[3] = rot[0]; k[4] = rot[1]; k[5] = rot[2]
        k[6] = scale[0]; k[7] = scale[1]; k[8] = scale[2]
        Mat4.trsDirectInto(pos, rot, scale, model)
        val sx = scale[0]
        val sy = scale[1]
        val sz = scale[2]
        val m = model
        if (quick && abs(sx * sy * sz) > 1e-6f) {
            // the matrix is a turn times a size, so its inverse transpose is each column divided by its size squared
            val a = 1f / (sx * sx)
            val c = 1f / (sy * sy)
            val d = 1f / (sz * sz)
            normal[0] = m[0] * a; normal[1] = m[1] * a; normal[2] = m[2] * a
            normal[3] = m[4] * c; normal[4] = m[5] * c; normal[5] = m[6] * c
            normal[6] = m[8] * d; normal[7] = m[9] * d; normal[8] = m[10] * d
        } else {
            Mat4.normalMatrixInto(model, normal)
        }
        centre(b)
        val lx = (b[0] + b[3]) * 0.5f
        val ly = (b[1] + b[4]) * 0.5f
        val lz = (b[2] + b[5]) * 0.5f
        val hx = (b[3] - b[0]) * 0.5f
        val hy = (b[4] - b[1]) * 0.5f
        val hz = (b[5] - b[2]) * 0.5f
        val pad = grow * max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2]))
        val px = hx + pad
        val py = hy + pad
        val pz = hz + pad
        val s0 = m[0] * m[0] + m[1] * m[1] + m[2] * m[2]
        val s1 = m[4] * m[4] + m[5] * m[5] + m[6] * m[6]
        val s2 = m[8] * m[8] + m[9] * m[9] + m[10] * m[10]
        radius = sqrt(px * px + py * py + pz * pz) * sqrt(max(s0, max(s1, s2)))
        maxScale = max(abs(scale[0]), max(abs(scale[1]), abs(scale[2])))
        reach = (sqrt(hx * hx + hy * hy + hz * hz) + sqrt(lx * lx + ly * ly + lz * lz)) * maxScale
    }

    /** The centre of the box [b] through [model]. */
    private fun centre(b: FloatArray) {
        val m = model
        val lx = (b[0] + b[3]) * 0.5f
        val ly = (b[1] + b[4]) * 0.5f
        val lz = (b[2] + b[5]) * 0.5f
        x = m[0] * lx + m[4] * ly + m[8] * lz + m[12]
        y = m[1] * lx + m[5] * ly + m[9] * lz + m[13]
        z = m[2] * lx + m[6] * ly + m[10] * lz + m[14]
    }
}
