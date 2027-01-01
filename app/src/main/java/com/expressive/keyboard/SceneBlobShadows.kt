package com.expressive.keyboard

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 12.3.0 beta 50: soft round shadows under objects. One small quad each, no shadow picture. GL thread only. */
internal class SceneBlobShadows {
    private var program = 0
    private var failed = false
    private var uViewProj = -1
    private var uBlob = -1
    private var uStrength = -1
    private val quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    /** [blobs] holds x, y, z, radius for each of [count] shadows. The caller has no vertex array bound and resets its draw state after. */
    fun draw(viewProj: FloatArray, blobs: FloatArray, count: Int, strength: Float) {
        if (count <= 0 || failed) return
        if (program == 0 && !build()) return
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(uViewProj, 1, false, viewProj, 0)
        GLES20.glUniform1f(uStrength, strength)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        for (a in 1..4) GLES20.glDisableVertexAttribArray(a)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)
        GLES20.glPolygonOffset(-1f, -2f)
        for (i in 0 until count) {
            GLES20.glUniform4f(uBlob, blobs[i * 4], blobs[i * 4 + 1], blobs[i * 4 + 2], blobs[i * 4 + 3])
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
        GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun build(): Boolean {
        val vs = shader(GLES20.GL_VERTEX_SHADER, VERT)
        val fs = shader(GLES20.GL_FRAGMENT_SHADER, FRAG)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glBindAttribLocation(p, 0, "aCorner")
        GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) { GLES20.glDeleteProgram(p); failed = true; return false }
        program = p
        uViewProj = GLES20.glGetUniformLocation(p, "uViewProj")
        uBlob = GLES20.glGetUniformLocation(p, "uBlob")
        uStrength = GLES20.glGetUniformLocation(p, "uStrength")
        return true
    }

    private fun shader(type: Int, code: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, code)
        GLES20.glCompileShader(s)
        return s
    }

    fun release() {
        if (program != 0) GLES20.glDeleteProgram(program)
        program = 0
        failed = false
    }

    private companion object {
        const val VERT = "attribute vec2 aCorner;\nuniform mat4 uViewProj;\nuniform vec4 uBlob;\nvarying vec2 vC;\n" +
            "void main() {\n  vC = aCorner;\n  gl_Position = uViewProj * vec4(uBlob.x + aCorner.x * uBlob.w, uBlob.y, uBlob.z + aCorner.y * uBlob.w, 1.0);\n}\n"
        const val FRAG = "precision mediump float;\nvarying vec2 vC;\nuniform float uStrength;\n" +
            "void main() {\n  float a = clamp(1.0 - dot(vC, vC), 0.0, 1.0);\n  gl_FragColor = vec4(0.0, 0.0, 0.0, a * a * uStrength);\n}\n"
    }
}
