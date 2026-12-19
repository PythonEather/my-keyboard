package com.expressive.keyboard

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLUtils

/*
 * 12.2.0 beta 75: a real cube map for the `envMap` of a material.
 *
 * One picture holds all six faces, so no new file format is needed. The material's `envMap` picture is read by its shape:
 *  - 2 : 1   the sky as one picture (the plain environment picture, as before)
 *  - 6 : 1   a strip of six squares, left to right: +X, -X, +Y, -Y, +Z, -Z
 *  - 4 : 3   the usual horizontal cross (the layout most cube map tools save):
 *                 .  +Y  .   .
 *                -X  +Z +X  -Z
 *                 .  -Y  .   .
 * A picture of another shape is not a cube map; it is read as the 2 : 1 picture, like before.
 *
 * [CubeLayout] is plain logic (unit-tested). [CubeMaps] decodes and uploads, and needs the GL thread.
 */
internal object CubeLayout {
    enum class Kind { NONE, STRIP, CROSS }

    /** The faces in the order OpenGL numbers them: +X, -X, +Y, -Y, +Z, -Z. */
    const val FACES = 6

    fun kind(w: Int, h: Int): Kind = when {
        w <= 0 || h <= 0 -> Kind.NONE
        w == FACES * h -> Kind.STRIP
        w * 3 == h * 4 -> Kind.CROSS
        else -> Kind.NONE
    }

    /** The side of one square face of a picture that is [w] x [h], or 0 when the picture is not a cube layout. */
    fun faceSize(w: Int, h: Int): Int = when (kind(w, h)) {
        Kind.STRIP -> h
        Kind.CROSS -> w / 4
        Kind.NONE -> 0
    }

    /** The column and row (in squares) of [face] (0 to 5) in a picture of this [kind]. */
    fun cell(kind: Kind, face: Int): Pair<Int, Int> = when (kind) {
        Kind.STRIP -> face to 0
        Kind.CROSS -> when (face) {
            0 -> 2 to 1 // +X
            1 -> 0 to 1 // -X
            2 -> 1 to 0 // +Y
            3 -> 1 to 2 // -Y
            4 -> 1 to 1 // +Z
            else -> 3 to 1 // -Z
        }
        Kind.NONE -> 0 to 0
    }
}

internal object CubeMaps {
    /** The largest side of an uploaded face (six faces at this size and mip levels are about 32 MB at 1024 on the GPU, so it stays small). */
    const val MAX_FACE = 512

    /**
     * Decodes [bytes] and uploads them as a cube texture on the current context. Returns the texture name, or 0 when the picture is not a cube layout
     * (see [CubeLayout]) or cannot be read. Uses texture unit 4 while it works and leaves unit 0 active.
     */
    fun upload(bytes: ByteArray): Int {
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bmp = try { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) } catch (t: Throwable) { null } ?: return 0
        val kind = CubeLayout.kind(bmp.width, bmp.height)
        if (kind == CubeLayout.Kind.NONE) { bmp.recycle(); return 0 }
        val face = CubeLayout.faceSize(bmp.width, bmp.height)
        // OpenGL ES 2 wants power-of-two sizes for mip levels; the faces are scaled to the nearest ones that do not pass MAX_FACE
        val side = GlTextures.targetSize(face, face, MAX_FACE, true).first
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        if (id[0] == 0) { bmp.recycle(); return 0 }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + 4)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_CUBE_MAP, id[0])
        var ok = true
        for (f in 0 until CubeLayout.FACES) {
            val (cx, cy) = CubeLayout.cell(kind, f)
            var piece: Bitmap? = null
            var scaled: Bitmap? = null
            try {
                piece = Bitmap.createBitmap(bmp, cx * face, cy * face, face, face)
                scaled = if (face == side) piece else Bitmap.createScaledBitmap(piece, side, side, true)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_CUBE_MAP_POSITIVE_X + f, 0, scaled, 0)
            } catch (t: Throwable) {
                ok = false
            } finally {
                if (scaled != null && scaled !== piece) scaled.recycle()
                piece?.recycle()
            }
            if (!ok) break
        }
        bmp.recycle()
        if (ok) {
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_CUBE_MAP, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_CUBE_MAP, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_CUBE_MAP, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_CUBE_MAP, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_CUBE_MAP)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_CUBE_MAP, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        if (!ok || GLES20.glGetError() != GLES20.GL_NO_ERROR) {
            GLES20.glDeleteTextures(1, id, 0)
            return 0
        }
        return id[0]
    }

    /** The bytes of a picture source: a `data:...;base64,` URI, or a file of the plugin through [readFile]. */
    fun bytesOf(src: String, readFile: (String) -> ByteArray?): ByteArray? {
        if (src.startsWith("data:")) {
            val comma = src.indexOf(',')
            if (comma < 0 || !src.substring(0, comma).contains(";base64")) return null
            return try { android.util.Base64.decode(src.substring(comma + 1), android.util.Base64.DEFAULT) } catch (t: Throwable) { null }
        }
        return try { readFile(src) } catch (t: Throwable) { null }
    }
}
