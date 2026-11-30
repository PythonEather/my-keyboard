package com.expressive.keyboard

import android.opengl.GLES20

/** The picture the sun sees (depth packed into RGBA, so OpenGL ES 2.0 is enough). Lives on texture unit [UNIT]. */
internal class ShadowTarget {
    private var fbo = 0
    private var tex = 0
    private var depth = 0
    private var size = 0
    private val oldFbo = IntArray(1)
    private val oldView = IntArray(4)
    private val oldClear = FloatArray(4)
    private var oldScissor = false

    /** Starts drawing into the shadow picture; false when the phone refuses it. [end] must follow a true result. */
    fun begin(wanted: Int): Boolean {
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, oldFbo, 0)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, oldView, 0)
        GLES20.glGetFloatv(GLES20.GL_COLOR_CLEAR_VALUE, oldClear, 0)
        oldScissor = GLES20.glIsEnabled(GLES20.GL_SCISSOR_TEST)
        if (size != wanted) create(wanted)
        if (fbo == 0) return false
        // the picture must not be bound for reading while it is drawn into
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + UNIT)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glViewport(0, 0, size, size)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glClearColor(1f, 1f, 1f, 1f)
        GLES20.glDepthMask(true)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        return true
    }

    /** Back to the layer's own framebuffer, with the shadow picture bound for reading. */
    fun end() {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, oldFbo[0])
        GLES20.glViewport(oldView[0], oldView[1], oldView[2], oldView[3])
        GLES20.glClearColor(oldClear[0], oldClear[1], oldClear[2], oldClear[3])
        if (oldScissor) GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
        bind()
    }

    /** Binds the finished picture for reading (a baked shadow is not drawn again). */
    fun bind() {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + UNIT)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    private fun create(n: Int) {
        release()
        size = n
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0); tex = id[0]
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + UNIT)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, n, n, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        for (p in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_NEAREST)
        for (p in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glGenRenderbuffers(1, id, 0); depth = id[0]
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, depth)
        GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, GLES20.GL_DEPTH_COMPONENT16, n, n)
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, 0)
        GLES20.glGenFramebuffers(1, id, 0); fbo = id[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex, 0)
        GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT, GLES20.GL_RENDERBUFFER, depth)
        val ok = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, oldFbo[0])
        if (!ok) { release(); size = n }
    }

    fun release() {
        if (fbo != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        if (tex != 0) GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
        if (depth != 0) GLES20.glDeleteRenderbuffers(1, intArrayOf(depth), 0)
        fbo = 0; tex = 0; depth = 0; size = 0
    }

    companion object { const val UNIT = 7 }
}
