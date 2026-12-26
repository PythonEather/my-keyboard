package com.expressive.keyboard

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.view.TextureView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import java.nio.ByteBuffer
import java.nio.ByteOrder

/* 12.2.1 beta 26: the light inside the listening bar. One quad, one pass, no FBO. If GL fails once, the old canvas waves come back. */
internal object VoiceGlow {
    var failed by mutableStateOf(false)
}

private const val GLOW_VS = "attribute vec2 p; void main() { gl_Position = vec4(p, 0.0, 1.0); }"

private const val GLOW_FS = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform vec2 uSize;
uniform float uTime, uLevel, uMode;
uniform mediump vec3 uAccent;
void main() {
    vec2 p = vec2(gl_FragCoord.x, uSize.y - gl_FragCoord.y);
    float r = uSize.y * 0.5;
    vec2 q = abs(p - uSize * 0.5) - (uSize * 0.5 - r);
    float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    vec2 uv = p / uSize;
    float mic = length((p - vec2(uSize.x - r, r)) / vec2(uSize.x * 0.7, uSize.y * 1.2));
    float breathe = 0.5 + 0.5 * sin(uTime * 2.0944);
    float a = exp(-mic * mic * 3.0) * (uMode < 0.5 ? 0.24 + 0.11 * breathe : 0.3);
    if (uMode > 0.5 && uMode < 1.5) {
        float tall = (0.05 + 0.24 * uLevel) * smoothstep(0.0, 0.5, uv.x);
        float w1 = uv.y - 0.6 - tall * sin(uv.x * 13.0 + uTime * 4.7124);
        float w2 = uv.y - 0.68 - tall * 0.7 * sin(uv.x * 19.0 + uTime * 6.2832);
        a += (exp(-w1 * w1 * 160.0) + 0.6 * exp(-w2 * w2 * 260.0)) * (0.22 + 0.5 * uLevel) * smoothstep(0.0, 0.3, uv.x);
    } else if (uMode > 1.5 && uMode < 2.5) {
        float x = uv.x - (1.2 - 1.4 * fract(uTime / 1.2));
        a += exp(-x * x * 40.0) * 0.65;
    } else if (uMode > 2.5) {
        a *= 0.5;
    }
    a += (1.0 - smoothstep(0.0, 2.5, abs(d + 1.5))) * (1.0 - uv.y) * 0.35;
    a = clamp(a, 0.0, 0.85) * (1.0 - smoothstep(-1.0, 0.5, d));
    gl_FragColor = vec4(uAccent * a, a);
}
"""

internal class VoiceGlowView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    @Volatile var mode = 0f
    @Volatile var level = 0f
    @Volatile var accent = Color.White
    @Volatile private var w = 1
    @Volatile private var h = 1
    @Volatile private var shown = true
    @Volatile private var thread: Thread? = null

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        w = width
        h = height
        thread = Thread({
            runCatching { render(st) }.onFailure { post { VoiceGlow.failed = true } }
        }, "voice-glow").apply { start() }
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
        w = width
        h = height
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        val t = thread
        thread = null
        runCatching { t?.join(300) }
        return t?.isAlive != true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        shown = visibility == VISIBLE
    }

    private fun render(st: SurfaceTexture) {
        val me = Thread.currentThread()
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1))
        val configs = arrayOfNulls<EGLConfig>(1)
        val wanted = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE
        )
        val n = IntArray(1)
        check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, n, 0) && n[0] > 0)
        val context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        val surface = EGL14.eglCreateWindowSurface(display, configs[0], st, intArrayOf(EGL14.EGL_NONE), 0)
        try {
            check(EGL14.eglMakeCurrent(display, surface, surface, context))
            val program = GLES20.glCreateProgram()
            for ((type, src) in listOf(GLES20.GL_VERTEX_SHADER to GLOW_VS, GLES20.GL_FRAGMENT_SHADER to GLOW_FS)) {
                val s = GLES20.glCreateShader(type)
                GLES20.glShaderSource(s, src)
                GLES20.glCompileShader(s)
                GLES20.glAttachShader(program, s)
            }
            GLES20.glLinkProgram(program)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0)
            check(ok[0] == GLES20.GL_TRUE)
            GLES20.glUseProgram(program)
            val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
            quad.put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0)
            val pos = GLES20.glGetAttribLocation(program, "p")
            GLES20.glEnableVertexAttribArray(pos)
            GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, quad)
            val (uSize, uTime, uLevel, uMode, uAccent) = listOf("uSize", "uTime", "uLevel", "uMode", "uAccent").map { GLES20.glGetUniformLocation(program, it) }
            val start = System.nanoTime()
            var smooth = 0f
            while (thread === me) {
                if (shown) {
                    smooth += (level - smooth) * 0.3f
                    val c = accent
                    GLES20.glViewport(0, 0, w, h)
                    GLES20.glUniform2f(uSize, w.toFloat(), h.toFloat())
                    GLES20.glUniform1f(uTime, ((System.nanoTime() - start) / 1_000_000L % 60_000L) / 1000f)
                    GLES20.glUniform1f(uLevel, smooth)
                    GLES20.glUniform1f(uMode, mode)
                    GLES20.glUniform3f(uAccent, c.red, c.green, c.blue)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                    EGL14.eglSwapBuffers(display, surface)
                }
                Thread.sleep(33)
            }
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
        }
    }
}
