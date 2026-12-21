package com.expressive.keyboard

import android.opengl.GLES20
import android.opengl.GLES30

/**
 * 12.2.0 beta 93: tells a tile-based GPU which buffers of the bound framebuffer are not needed any more, so it does not have to write them to
 * memory or read them back. OpenGL ES 3.0 only; on 2.0 nothing happens.
 */
internal object GlInvalidate {
    private val bound = IntArray(1)

    private fun toScreen(): Boolean {
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, bound, 0)
        return bound[0] == 0
    }

    /** The depth of this frame is finished with. */
    @Synchronized
    fun depth(glVersion: Int) {
        if (glVersion < 3) return
        val what = if (toScreen()) GLES30.GL_DEPTH else GLES20.GL_DEPTH_ATTACHMENT
        GLES30.glInvalidateFramebuffer(GLES20.GL_FRAMEBUFFER, 1, intArrayOf(what), 0)
    }

    /** The old picture of an offscreen buffer is not needed: call before the first clear of a frame. */
    @Synchronized
    fun before(glVersion: Int, withDepth: Boolean) {
        if (glVersion < 3 || toScreen()) return
        val what = if (withDepth) intArrayOf(GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_DEPTH_ATTACHMENT) else intArrayOf(GLES20.GL_COLOR_ATTACHMENT0)
        GLES30.glInvalidateFramebuffer(GLES20.GL_FRAMEBUFFER, what.size, what, 0)
    }
}
