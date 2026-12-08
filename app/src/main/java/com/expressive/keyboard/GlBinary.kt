package com.expressive.keyboard

import android.opengl.GLES20
import android.opengl.GLES30
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 12.1.0 beta 41: linked programs kept on disk ([GlProgramCache]) and loaded again, for the GL layers and the 3D scene.
 * OpenGL ES 3.0 only, on the GL thread. A cache that fails in any way only means the shaders are compiled as usual.
 */
internal object GlBinary {
    private const val RETRIEVABLE_HINT = 0x8257   // GL_PROGRAM_BINARY_RETRIEVABLE_HINT

    /** Before linking: asks the driver to keep the binary so that it can be saved. */
    fun keep(program: Int) {
        GLES30.glProgramParameteri(program, RETRIEVABLE_HINT, 1)
    }

    /** A linked program from the disk cache, or 0. [what] is the row of the report it counts in. */
    fun load(dir: File, key: String, what: String): Int {
        val hit = GlProgramCache.load(dir, key) ?: return 0
        var p = 0
        try {
            p = GLES20.glCreateProgram()
            val buf = ByteBuffer.allocateDirect(hit.second.size).order(ByteOrder.nativeOrder())
            buf.put(hit.second)
            buf.position(0)
            GLES30.glProgramBinary(p, hit.first, buf, hit.second.size)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
            if (ok[0] != 0) {
                GlProgramCache.hits.incrementAndGet()
                ShaderTimes.from(what, ShaderTimes.CACHE)
                return p
            }
        } catch (t: Throwable) {
            // handled below like a refused file
        }
        if (p != 0) GLES20.glDeleteProgram(p)
        // a refused binary leaves an error flag, which a later check must not take for its own
        var n = 0
        while (n < 8 && GLES20.glGetError() != GLES20.GL_NO_ERROR) n++
        ShaderTimes.from(what, ShaderTimes.REFUSED)
        return 0
    }

    fun save(dir: File, key: String, program: Int) {
        try {
            val len = IntArray(1)
            GLES20.glGetProgramiv(program, GLES30.GL_PROGRAM_BINARY_LENGTH, len, 0)
            if (len[0] <= 0) return
            val buf = ByteBuffer.allocateDirect(len[0]).order(ByteOrder.nativeOrder())
            val n = IntArray(1)
            val fmt = IntArray(1)
            GLES30.glGetProgramBinary(program, len[0], n, 0, fmt, 0, buf)
            if (n[0] <= 0) return
            val arr = ByteArray(n[0])
            buf.position(0)
            buf.get(arr)
            GlProgramCache.store(dir, key, fmt[0], arr)
        } catch (t: Throwable) {
            // the cache is only an optimisation
        }
    }
}
