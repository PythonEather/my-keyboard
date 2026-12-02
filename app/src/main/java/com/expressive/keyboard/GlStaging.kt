package com.expressive.keyboard

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.ShortBuffer

/**
 * One reusable direct buffer for sending mesh data to the GPU (12.1.0). Before, every attribute of every upload got a new
 * ByteBuffer.allocateDirect, which is slow and leaves native memory for the garbage collector to free later. The buffer a call returns
 * is only good until the next call (glBufferData and glBufferSubData copy the data at once, so that is enough). A request above
 * [keepBytes] gets a temporary buffer, so a single huge mesh does not leave megabytes held for as long as the layer lives.
 * Plain java.nio, no Android classes: GlStagingTest runs on the computer.
 */
internal class GlStaging(private val keepBytes: Int = 1 shl 20) {
    private var bytes: ByteBuffer = direct(16 * 1024)
    private var floatView: FloatBuffer = bytes.asFloatBuffer()
    private var intView: IntBuffer = bytes.asIntBuffer()
    private var shortView: ShortBuffer = bytes.asShortBuffer()

    /** Size of the buffer that is kept between calls. */
    val retainedBytes: Int get() = bytes.capacity()

    private fun direct(n: Int): ByteBuffer = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder())

    private fun grow(need: Int) {
        var n = bytes.capacity()
        while (n < need) n *= 2
        bytes = direct(n)
        floatView = bytes.asFloatBuffer()
        intView = bytes.asIntBuffer()
        shortView = bytes.asShortBuffer()
    }

    private fun room(need: Int): ByteBuffer {
        if (need > keepBytes) return direct(need)
        if (need > bytes.capacity()) grow(need)
        return bytes
    }

    fun floats(src: FloatArray): FloatBuffer {
        val b = room(src.size * 4)
        val v = if (b === bytes) floatView else b.asFloatBuffer()
        v.clear()
        v.put(src)
        v.flip()
        return v
    }

    /**
     * [count] numbers of [src] from index [from], then zeros up to [total] numbers: the rows of the data texture to upload, where the last row of the list
     * is only partly filled. [count] is cut to what [src] holds, and to [total].
     */
    fun floatsPadded(src: FloatArray, from: Int, count: Int, total: Int): FloatBuffer {
        val b = room(total * 4)
        val v = if (b === bytes) floatView else b.asFloatBuffer()
        v.clear()
        val start = from.coerceIn(0, src.size)
        val n = count.coerceIn(0, minOf(total, src.size - start))
        v.put(src, start, n)
        var k = n
        while (k < total) {
            v.put(0f)
            k++
        }
        v.flip()
        return v
    }

    fun ints(src: IntArray): IntBuffer {
        val b = room(src.size * 4)
        val v = if (b === bytes) intView else b.asIntBuffer()
        v.clear()
        v.put(src)
        v.flip()
        return v
    }

    /** 16-bit indices from [src]; each number is cut with toShort(), as the old upload did. */
    fun shorts(src: IntArray): ShortBuffer {
        val b = room(src.size * 2)
        val v = if (b === bytes) shortView else b.asShortBuffer()
        v.clear()
        for (x in src) v.put(x.toShort())
        v.flip()
        return v
    }
}
