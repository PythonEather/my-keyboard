package com.expressive.keyboard

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 12.1.0 alpha 19: the Kotlin end of the packed lists of the QuickJS bridge (assets/quickjs/plugin-bridge.js, packList).
 * The script sends the bytes of a list of numbers as a string whose characters are all below 256; this turns it back.
 * Kinds: "d" a plain list of numbers (a List<Double>, as a list sent as text always was: a PackedNumbers, so that nothing is boxed until an item is read, alpha 21), "D" a Float64Array (DoubleArray),
 * "F" a Float32Array (FloatArray), "I" an Int32Array (IntArray). Bytes are little-endian, as on every Android phone.
 */
internal object PackedLists {
    /**
     * The lists of one call: after the JSON text, from [from] (a U+0001), each as U+0001, a kind letter, the number of characters,
     * ":" and the characters. They are in the order of the markers ["p", n] of the JSON text.
     */
    fun parseAll(text: String, from: Int): List<Any> {
        val out = ArrayList<Any>(2)
        var i = from
        while (i < text.length) {
            require(text[i] == '\u0001' && i + 2 < text.length) { "Packed list: bad header" }
            val colon = text.indexOf(':', i + 2)
            require(colon > 0) { "Packed list: no length" }
            val length = text.substring(i + 2, colon).toIntOrNull() ?: throw IllegalArgumentException("Packed list: bad length")
            val start = colon + 1
            require(length >= 0 && length <= text.length - start) { "Packed list: cut off" }
            out += unpack(text[i + 1].toString(), text, start, start + length)
            i = start + length
        }
        return out
    }

    fun unpack(kind: String, text: String, start: Int = 0, end: Int = text.length): Any {
        val bytes = ByteArray(end - start)
        for (i in bytes.indices) {
            val c = text[start + i].code
            require(c < 256) { "Packed list: not bytes" }
            bytes[i] = c.toByte()
        }
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return when (kind) {
            "d" -> PackedNumbers(doubles(b, bytes.size))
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
