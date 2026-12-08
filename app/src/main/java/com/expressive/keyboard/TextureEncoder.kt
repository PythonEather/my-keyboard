package com.expressive.keyboard

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.opengl.ETC1
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 12.1.0 beta 52: makes the ETC1 copy of a picture for the pack. ETC1 has no transparency, so a picture with any is left alone. */
internal object TextureEncoder {
    fun encode(bytes: ByteArray): TexturePack.Image? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val (w, h) = GlTextures.targetSize(bounds.outWidth, bounds.outHeight, GlTextures.MAX_SIDE, false)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= w && bounds.outHeight / (sample * 2) >= h) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        // flipped like GlTexturePool.decode: the first row is the bottom one
        val flip = Matrix().apply { postScale(w.toFloat() / src.width, -h.toFloat() / src.height) }
        var cur = Bitmap.createBitmap(src, 0, 0, src.width, src.height, flip, true)
        if (cur !== src) src.recycle()
        try {
            val levels = ArrayList<ByteArray>()
            for (i in 0 until TexturePack.levelCount(w, h)) {
                val lw = TexturePack.side(w, i)
                val lh = TexturePack.side(h, i)
                if (i > 0) {
                    val next = Bitmap.createScaledBitmap(cur, lw, lh, true)
                    if (next !== cur) { cur.recycle(); cur = next }
                }
                val rgb = ByteBuffer.allocateDirect(lw * lh * 3).order(ByteOrder.nativeOrder())
                val row = IntArray(lw)
                for (y in 0 until lh) {
                    cur.getPixels(row, 0, lw, 0, y, lw, 1)
                    for (c in row) {
                        if (i == 0 && (c ushr 24) != 255) return null
                        rgb.put((c shr 16).toByte()).put((c shr 8).toByte()).put(c.toByte())
                    }
                }
                rgb.position(0)
                val out = ByteBuffer.allocateDirect(ETC1.getEncodedDataSize(lw, lh)).order(ByteOrder.nativeOrder())
                ETC1.encodeImage(rgb, lw, lh, 3, lw * 3, out)
                out.position(0)
                levels.add(ByteArray(out.capacity()).also { out.get(it) })
            }
            return TexturePack.Image(w, h, levels)
        } finally {
            cur.recycle()
        }
    }
}
