package com.expressive.keyboard

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 12.3.0 beta 50: the numbers behind simple shadows and contact shading. Pure Kotlin. */
internal object SceneGrounding {
    /** Ground, floors and very wide things: they take shadows and cast none. */
    fun isFlat(width: Float, height: Float, depth: Float): Boolean {
        val wide = max(width, depth)
        return wide > 20f || height < 0.15f * wide
    }

    /**
     * Where an object stands, from its model's box [b] (min x, y, z, max x, y, z): writes centre x, bottom y, centre z, radius, top y,
     * width, depth into [out]. Only the turn around the up axis is followed.
     */
    fun footprint(b: FloatArray, pos: FloatArray, yawDeg: Float, scale: FloatArray, out: FloatArray) {
        val ox = (b[0] + b[3]) * 0.5f * scale[0]
        val oz = (b[2] + b[5]) * 0.5f * scale[2]
        val a = Math.toRadians(yawDeg.toDouble()).toFloat()
        val c = cos(a)
        val s = sin(a)
        val w = abs((b[3] - b[0]) * scale[0])
        val d = abs((b[5] - b[2]) * scale[2])
        out[0] = pos[0] + c * ox + s * oz
        out[1] = pos[1] + min(b[1] * scale[1], b[4] * scale[1])
        out[2] = pos[2] - s * ox + c * oz
        out[3] = max(w, d) * 0.5f
        out[4] = pos[1] + max(b[1] * scale[1], b[4] * scale[1])
        out[5] = w
        out[6] = d
    }

    /** A column-major matrix that flattens the world onto the floor y = [h], along the direction [toLight] (toward the sun). */
    fun planar(toLight: FloatArray, h: Float, out: FloatArray) {
        val ly = max(toLight[1], 0.2f)
        val kx = toLight[0] / ly
        val kz = toLight[2] / ly
        out.fill(0f)
        out[0] = 1f
        out[4] = -kx; out[6] = -kz
        out[10] = 1f
        out[12] = kx * h; out[13] = h; out[14] = kz * h; out[15] = 1f
    }
}
