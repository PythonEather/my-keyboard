package com.expressive.keyboard

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 12.1.0 beta 52: an ETC1 picture with all its smaller copies, as the pack stores it (ModelPack.TYPE_TEXTURE). No Android classes. */
internal object TexturePack {
    class Image(val width: Int, val height: Int, val levels: List<ByteArray>)

    fun side(full: Int, level: Int): Int = maxOf(1, full shr level)
    fun levelCount(w: Int, h: Int): Int = 32 - Integer.numberOfLeadingZeros(maxOf(w, h))
    /** 8 bytes for each block of 4 x 4 pixels. */
    fun levelBytes(w: Int, h: Int): Int = ((w + 3) / 4) * ((h + 3) / 4) * 8

    fun write(img: Image): ByteArray {
        val out = ByteBuffer.allocate(8 + img.levels.sumOf { it.size }).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(img.width).putInt(img.height)
        for (l in img.levels) out.put(l)
        return out.array()
    }

    /** null when the data is not a whole picture. */
    fun read(data: ByteArray): Image? {
        if (data.size < 8) return null
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val w = b.getInt()
        val h = b.getInt()
        if (w !in 1..GlTextures.MAX_SIDE || h !in 1..GlTextures.MAX_SIDE) return null
        val levels = ArrayList<ByteArray>()
        for (i in 0 until levelCount(w, h)) {
            val n = levelBytes(side(w, i), side(h, i))
            if (b.remaining() < n) return null
            levels.add(ByteArray(n).also { b.get(it) })
        }
        return if (b.hasRemaining()) null else Image(w, h, levels)
    }
}
