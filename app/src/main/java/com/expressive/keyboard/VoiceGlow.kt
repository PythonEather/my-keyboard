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

/* 12.2.1 beta 26: the light inside the listening bar. One quad, one pass, no FBO. If GL fails once, the old canvas waves come back.
 * beta 36: soft lights and a glowing rim, drawn only while listening or rewriting; then they fade and the glass stays clean. */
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
uniform float uTime, uLevel, uMode, uFade;
uniform mediump vec3 uAccent;
void main() {
    vec2 p = vec2(gl_FragCoord.x, uSize.y - gl_FragCoord.y);
    float r = uSize.y * 0.5;
    vec2 q = abs(p - uSize * 0.5) - (uSize * 0.5 - r);
    float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    float aspect = uSize.x / uSize.y;
    vec2 s = vec2(p.x / uSize.y, p.y / uSize.y);
    vec3 soft = mix(uAccent, vec3(1.0), 0.5);
    float swell = uMode < 1.5 ? uLevel : 0.25;
    vec3 col = vec3(0.0);
    float a = 0.0;
    // three soft lights; whole turns per 60 s, so the clock can wrap without a jump
    for (int i = 0; i < 3; i++) {
        float k = float(i);
        float t = uTime * 0.10472 * (9.0 + 4.0 * k);
        vec2 c = vec2((0.25 + 0.25 * k + 0.14 * sin(t + k * 2.1)) * aspect, 0.8 + 0.2 * cos(2.0 * t + k) - 0.35 * swell);
        vec2 v = s - c;
        v.x *= 0.45;
        float rad = 0.45 + 0.55 * swell;
        float g = exp(-dot(v, v) / (rad * rad) * 1.6) * (0.28 + 0.42 * swell);
        col = mix(uAccent, soft, k * 0.5) * g + col * (1.0 - g);
        a = g + a * (1.0 - g);
    }
    // the rim: steady and voice-driven while listening, a comet going round while rewriting
    float w = uSize.y * 0.03;
    float line = 1.0 - smoothstep(0.0, w * 1.5, abs(d + w));
    float halo = exp(-abs(d) / (uSize.y * 0.12));
    float rim;
    if (uMode < 1.5) {
        rim = line * (0.55 + 0.45 * uLevel) + halo * 0.25 * uLevel;
    } else {
        float turn = atan(p.y - r, (p.x - uSize.x * 0.5) / aspect) / 6.2832;
        float head = fract(turn - uTime * 0.83333);
        float comet = head * head * head * head;
        rim = (line + halo * 0.35) * comet;
    }
    rim = clamp(rim, 0.0, 0.9);
    col = soft * rim + col * (1.0 - rim);
    a = rim + a * (1.0 - rim);
    float f = uFade * (1.0 - smoothstep(-1.0, 0.5, d));
    gl_FragColor = vec4(col * f, a * f);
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
            val uFade = GLES20.glGetUniformLocation(program, "uFade")
            val start = System.nanoTime()
            var smooth = 0f
            var fade = 0f
            var active = 1f
            var drawn = 0L // the size of the last clear frame, 0 = one is still owed
            while (thread === me) {
                if (shown) {
                    val now = mode
                    val busy = now > 0.5f && now < 2.5f
                    if (busy) active = now
                    fade += ((if (busy) 1f else 0f) - fade) * 0.12f
                    if (!busy && fade < 0.01f) fade = 0f
                    val size = w.toLong() * 100_000L + h
                    if (fade > 0f || drawn != size) {
                        smooth += (level - smooth) * 0.3f
                        val c = accent
                        GLES20.glViewport(0, 0, w, h)
                        GLES20.glUniform2f(uSize, w.toFloat(), h.toFloat())
                        GLES20.glUniform1f(uTime, ((System.nanoTime() - start) / 1_000_000L % 60_000L) / 1000f)
                        GLES20.glUniform1f(uLevel, smooth)
                        GLES20.glUniform1f(uMode, active)
                        GLES20.glUniform1f(uFade, fade)
                        GLES20.glUniform3f(uAccent, c.red, c.green, c.blue)
                        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                        EGL14.eglSwapBuffers(display, surface)
                        drawn = if (fade == 0f) size else 0L
                    }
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
