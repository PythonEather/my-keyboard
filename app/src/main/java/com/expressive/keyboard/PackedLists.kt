package com.expressive.keyboard

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 12.1.0 alpha 19: the Kotlin end of the packed lists of the QuickJS bridge (assets/quickjs/plugin-bridge.js, packList).
 * The script sends the bytes of a list of numbers as a string whose characters are all below 256; this turns it back.
 * Kinds: "d" a plain list of numbers (becomes a List<Double>, as a list sent as text always was), "D" a Float64Array (DoubleArray),
 * "F" a Float32Array (FloatArray), "I" an Int32Array (IntArray). Bytes are little-endian, as on every Android phone.
 */
internal object PackedLists {
    fun unpack(kind: String, text: String): Any {
        for (c in text) require(c.code < 256) { "Packed list: not bytes" }
        val bytes = text.toByteArray(Charsets.ISO_8859_1)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return when (kind) {
            "d" -> doubles(b, bytes.size).asList()
            "D" -> doubles(b, bytes.size)
            "F" -> {
                require(bytes.size % 4 == 0) { "Packed list: odd size" }
                FloatArray(bytes.size / 4).also { b.asFloatBuffer().get(it) }
            }
            "I" -> {
                require(bytes.size % 4 == 0) { "Packed list: odd size" }
                IntArray(bytes.size / 4).also { b.asIntBuffer().get(it) }
            }
            else -> throw IllegalArgumentException("Packed list: unknown kind")
        }
    }

    private fun doubles(b: ByteBuffer, size: Int): DoubleArray {
        require(size % 8 == 0) { "Packed list: odd size" }
        return DoubleArray(size / 8).also { b.asDoubleBuffer().get(it) }
    }
}
