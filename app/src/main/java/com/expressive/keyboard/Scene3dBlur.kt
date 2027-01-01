package com.expressive.keyboard

import android.opengl.GLES20
import android.os.SystemClock
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 12.3.0 beta 47: motion blur. Blends the last finished frame over this one, then keeps the result for the next. */
internal class Scene3dBlur {
    private var prog = 0
    private var failed = false
    private var tex = 0
    private var w = 0
    private var h = 0
    private var format = 0
    private var last = 0L
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    private fun get(name: Int): Int { val a = IntArray(4); GLES20.glGetIntegerv(name, a, 0); return a[0] }

    fun draw(amount: Float) {
        if (failed || (prog == 0 && !build())) return
        val view = IntArray(4)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, view, 0)
        if (view[2] < 8 || view[3] < 8) return
        val oldProg = get(GLES20.GL_CURRENT_PROGRAM)
        val oldBuf = get(GLES20.GL_ARRAY_BUFFER_BINDING)
        val oldUnit = get(GLES20.GL_ACTIVE_TEXTURE)
        val caps = intArrayOf(GLES20.GL_BLEND, GLES20.GL_DEPTH_TEST, GLES20.GL_SCISSOR_TEST, GLES20.GL_CULL_FACE)
        val was = BooleanArray(caps.size) { GLES20.glIsEnabled(caps[it]) }
        val funcs = intArrayOf(get(GLES20.GL_BLEND_SRC_RGB), get(GLES20.GL_BLEND_DST_RGB), get(GLES20.GL_BLEND_SRC_ALPHA), get(GLES20.GL_BLEND_DST_ALPHA))
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        val oldTex = get(GLES20.GL_TEXTURE_BINDING_2D)
        for (c in caps) GLES20.glDisable(c)

        // a frame without alpha cannot be copied into an RGBA picture
        val want = if (get(GLES20.GL_ALPHA_BITS) > 0) GLES20.GL_RGBA else GLES20.GL_RGB
        var fresh = false
        if (tex == 0 || view[2] != w || view[3] != h || want != format) {
            if (tex != 0) GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
            val id = IntArray(1)
            GLES20.glGenTextures(1, id, 0)
            tex = id[0]
            w = view[2]; h = view[3]; format = want
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, format, w, h, 0, format, GLES20.GL_UNSIGNED_BYTE, null)
            for (p in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_NEAREST)
            for (p in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_CLAMP_TO_EDGE)
            fresh = true
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)

        // after a pause the kept frame is old: skip it, so no ghost of it shows
        val now = SystemClock.uptimeMillis()
        if (!fresh && now - last < 150L) {
            GLES20.glUseProgram(prog)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uTex"), 0)
            val pos = GLES20.glGetAttribLocation(prog, "aPos")
            val on = IntArray(1)
            GLES20.glGetVertexAttribiv(pos, GLES20.GL_VERTEX_ATTRIB_ARRAY_ENABLED, on, 0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
            GLES20.glEnableVertexAttribArray(pos)
            GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, quad)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendColor(0f, 0f, 0f, amount.coerceIn(0f, 0.8f))
            GLES20.glBlendFunc(GLES20.GL_CONSTANT_ALPHA, GLES20.GL_ONE_MINUS_CONSTANT_ALPHA)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisable(GLES20.GL_BLEND)
            if (on[0] == 0) GLES20.glDisableVertexAttribArray(pos)
        }
        last = now
        GLES20.glCopyTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, view[0], view[1], w, h)

        GLES20.glBlendFuncSeparate(funcs[0], funcs[1], funcs[2], funcs[3])
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, oldTex)
        GLES20.glActiveTexture(oldUnit)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, oldBuf)
        GLES20.glUseProgram(oldProg)
        for (i in caps.indices) if (was[i]) GLES20.glEnable(caps[i])
    }

    private fun build(): Boolean {
        fun shader(type: Int, code: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, code)
            GLES20.glCompileShader(s)
            return s
        }
        val v = shader(GLES20.GL_VERTEX_SHADER, "attribute vec2 aPos; varying vec2 vUv; void main() { vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }")
        val f = shader(GLES20.GL_FRAGMENT_SHADER, "precision mediump float; uniform sampler2D uTex; varying vec2 vUv; void main() { gl_FragColor = texture2D(uTex, vUv); }")
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v)
        GLES20.glAttachShader(p, f)
        GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(v)
        GLES20.glDeleteShader(f)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            Log.w("Scene3dBlur", "motion blur is off: " + GLES20.glGetProgramInfoLog(p))
            GLES20.glDeleteProgram(p)
            failed = true
            return false
        }
        prog = p
        return true
    }

    fun release() {
        if (tex != 0) GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
        if (prog != 0) GLES20.glDeleteProgram(prog)
        tex = 0; prog = 0; w = 0; h = 0; format = 0; last = 0L
        failed = false
    }
}
