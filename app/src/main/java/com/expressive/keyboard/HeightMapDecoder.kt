package com.expressive.keyboard

import android.graphics.BitmapFactory

/**
 * 12.2.0 beta 31: reads a .png, .jpg or .webp file as a grey picture for a height map. A picture bigger than [MAX_SIDE] pixels on a side is
 * read at a smaller size (the same way the texture loader does it), so a photo from the camera does not fill the memory. The grey is the
 * brightness of the pixel (0.299 red, 0.587 green, 0.114 blue). Android decodes 8 bits a channel, so a 16-bit height map has 256 levels.
 */
internal object HeightMapDecoder {
    const val MAX_SIDE = 1024

    fun decode(bytes: ByteArray): GrayPicture? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > MAX_SIDE || bounds.outHeight / sample > MAX_SIDE) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        try {
            val w = bmp.width
            val h = bmp.height
            val px = IntArray(w * h)
            bmp.getPixels(px, 0, w, 0, 0, w, h)
            val g = FloatArray(w * h) {
                val c = px[it]
                (0.299f * ((c shr 16) and 255) + 0.587f * ((c shr 8) and 255) + 0.114f * (c and 255)) / 255f
            }
            return GrayPicture(w, h, g)
        } finally {
            bmp.recycle()
        }
    }
}
