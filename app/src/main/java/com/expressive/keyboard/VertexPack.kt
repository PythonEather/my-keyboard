package com.expressive.keyboard

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 12.2.0 beta 98: the smaller form of a model's vertices on the GPU. The position stays three floats, the normal becomes four signed
 * bytes, and the picture coordinates become two 16 bit numbers when every one of them is inside 0..1 (a tiled part keeps its floats).
 * The joints and weights of a skinned part are copied as they are. So 32 bytes become 20 or 24, and 64 become 52 or 56.
 */
internal object VertexPack {
    const val UV_OFFSET = 16
    private const val EDGE = 0.00001f

    fun stride(shortUv: Boolean, skinned: Boolean): Int = UV_OFFSET + (if (shortUv) 4 else 8) + (if (skinned) 32 else 0)

    /** True when every picture coordinate of [v] ([floats] per vertex, the coordinates at 6 and 7) is inside 0..1. */
    fun fitsShortUv(v: FloatArray, floats: Int): Boolean {
        var o = 6
        while (o + 1 < v.size) {
            // written this way round so that a value that is not a number says no
            if (!(v[o] >= -EDGE && v[o] <= 1f + EDGE && v[o + 1] >= -EDGE && v[o + 1] <= 1f + EDGE)) return false
            o += floats
        }
        return true
    }

    /** [v] in the packed form, ready for glBufferData (position 0, limit = its size in bytes). */
    fun pack(v: FloatArray, skinned: Boolean, shortUv: Boolean, scratch: Boolean = false): ByteBuffer {
        val floats = if (skinned) 16 else 8
        val count = v.size / floats
        val size = count * stride(shortUv, skinned)
        // 12.3.0 beta 65: a buffer that is uploaded and dropped at once can be the thread's spare one
        val out = if (scratch) ScratchPool.direct(size) else ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        var o = 0
        repeat(count) {
            out.putFloat(v[o]).putFloat(v[o + 1]).putFloat(v[o + 2])
            val x = v[o + 3]
            val y = v[o + 4]
            val z = v[o + 5]
            // the shaders normalize, so only the direction matters; a longer normal must not be cut off axis by axis
            val len = sqrt(x * x + y * y + z * z)
            val s = if (len > 0.000001f) 127f / len else 0f
            out.put((x * s).roundToInt().toByte()).put((y * s).roundToInt().toByte()).put((z * s).roundToInt().toByte()).put(0.toByte())
            if (shortUv) {
                out.putShort(unit16(v[o + 6])).putShort(unit16(v[o + 7]))
            } else {
                out.putFloat(v[o + 6]).putFloat(v[o + 7])
            }
            for (k in 8 until floats) out.putFloat(v[o + k])
            o += floats
        }
        out.flip()
        return out
    }

    private fun unit16(f: Float): Short = (f.coerceIn(0f, 1f) * 65535f).roundToInt().toShort()
}
