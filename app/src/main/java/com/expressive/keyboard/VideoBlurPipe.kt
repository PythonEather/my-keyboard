package com.expressive.keyboard

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max

/**
 * 12.2.1 beta 17: real-time blur of the video wallpaper. The video goes into an external OES texture, is drawn into a buffer of
 * 1/4 (strong blur: 1/8) of the view, blurred with 1 to 4 Kawase passes and shown by the same TextureView, which scales it up.
 * Nothing is read back to the CPU. It draws only when the video has a new frame, on its own thread.
 */
internal class VideoBlurPipe(
    private val output: SurfaceTexture,
    width: Int,
    height: Int,
    private val density: Float,
    blurDp: Float,
    private val onReady: (SurfaceTexture) -> Unit,
    private val onFail: () -> Unit
) {
    @Volatile var strength = blurDp
    private var viewW = max(1, width)
    private var viewH = max(1, height)
    private var videoW = 0
    private var videoH = 0

    private val thread = HandlerThread("video-blur").apply { start() }
    private val gl = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())

    // GL thread only
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var window: EGLSurface = EGL14.EGL_NO_SURFACE
    private var input: SurfaceTexture? = null
    private var videoProgram: Program? = null
    private var blurProgram: Program? = null
    private var videoTex = 0
    private val textures = IntArray(2)
    private val buffers = IntArray(2)
    private var workW = 0
    private var workH = 0
    private var frames = 0
    private var nanos = 0L
    private var dead = false
    private val matrix = FloatArray(16)
    private val identity = FloatArray(16).also { android.opengl.Matrix.setIdentityM(it, 0) }
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    private class Program(val id: Int) {
        val m = GLES20.glGetUniformLocation(id, "m")
        val scale = GLES20.glGetUniformLocation(id, "scale")
        val off = GLES20.glGetUniformLocation(id, "off")
        val img = GLES20.glGetUniformLocation(id, "img")
    }

    init {
        gl.post {
            try {
                setup()
                val st = input!!
                main.post { onReady(st) }
            } catch (error: Throwable) {
                giveUp(error)
            }
        }
    }

    fun resize(w: Int, h: Int) {
        gl.post {
            viewW = max(1, w)
            viewH = max(1, h)
            // TextureView has just set the full size on the output, so set the small one again
            workW = 0
        }
    }

    fun video(w: Int, h: Int) {
        gl.post { videoW = w; videoH = h }
    }

    /** After a failure: the thread has nothing left to do, and the output now belongs to the plain player. */
    fun quit() { thread.quitSafely() }

    fun release() {
        gl.post {
            teardown()
            output.release()
            thread.quitSafely()
        }
    }

    private fun giveUp(error: Throwable) {
        failure = error.toString().take(200)
        android.util.Log.w("VideoBlur", "video blur is off: $error")
        teardown()
        // the video then plays straight into the view, without blur
        runCatching { output.setDefaultBufferSize(viewW, viewH) }
        main.post { onFail() }
    }

    private fun setup() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1))
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val wanted = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE
        )
        check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0) && count[0] > 0)
        context = EGL14.eglCreateContext(
            display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
        )
        check(context != EGL14.EGL_NO_CONTEXT)
        output.setDefaultBufferSize(max(16, viewW / 4), max(16, viewH / 4))
        window = EGL14.eglCreateWindowSurface(display, configs[0], output, intArrayOf(EGL14.EGL_NONE), 0)
        check(window != EGL14.EGL_NO_SURFACE)
        check(EGL14.eglMakeCurrent(display, window, window, context))

        videoProgram = program("#extension GL_OES_EGL_image_external : require\n", "samplerExternalOES")
        blurProgram = program("", "sampler2D")
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        videoTex = ids[0]
        clamp(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTex)
        GLES20.glGenTextures(2, textures, 0)
        for (t in textures) clamp(GLES20.GL_TEXTURE_2D, t)
        GLES20.glGenFramebuffers(2, buffers, 0)
        input = SurfaceTexture(videoTex).also { st ->
            st.setOnFrameAvailableListener({ frame() }, gl)
        }
    }

    private fun clamp(target: Int, id: Int) {
        GLES20.glBindTexture(target, id)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { GLES20.glGetShaderInfoLog(shader) }
        return shader
    }

    private fun program(header: String, sampler: String): Program {
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, compile(GLES20.GL_VERTEX_SHADER, VERTEX))
        GLES20.glAttachShader(p, compile(GLES20.GL_FRAGMENT_SHADER, header + FRAGMENT.replace("SAMPLER", sampler)))
        GLES20.glBindAttribLocation(p, 0, "pos")
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { GLES20.glGetProgramInfoLog(p) }
        return Program(p)
    }

    private fun resizeBuffers(w: Int, h: Int) {
        workW = w
        workH = h
        output.setDefaultBufferSize(w, h)
        for (i in 0..1) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[i])
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, buffers[i])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, textures[i], 0)
            check(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE)
        }
    }

    private fun pass(p: Program, target: Int, tex: Int, texKind: Int, m: FloatArray, sx: Float, sy: Float, ox: Float, oy: Float) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target)
        GLES20.glViewport(0, 0, workW, workH)
        GLES20.glUseProgram(p.id)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(texKind, tex)
        GLES20.glUniform1i(p.img, 0)
        GLES20.glUniformMatrix4fv(p.m, 1, false, m, 0)
        GLES20.glUniform2f(p.scale, sx, sy)
        GLES20.glUniform2f(p.off, ox, oy)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun frame() {
        val st = input ?: return
        if (dead) return
        try {
            val start = System.nanoTime()
            st.updateTexImage()
            st.getTransformMatrix(matrix)
            val s = strength
            val down = if (s <= 8f) 4 else 8
            val w = max(16, viewW / down)
            val h = max(16, viewH / down)
            if (w != workW || h != workH) resizeBuffers(w, h)
            // "cover": the video fills the view and is cropped, not stretched
            var sx = 1f
            var sy = 1f
            if (videoW > 0 && videoH > 0) {
                val video = videoW.toFloat() / videoH
                val view = viewW.toFloat() / viewH
                if (video > view) sx = view / video else sy = video / view
            }
            GLES20.glEnableVertexAttribArray(0)
            GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quad)
            pass(videoProgram!!, buffers[0], videoTex, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, matrix, sx, sy, 0.25f / w, 0.25f / h)
            // the offsets are in texels of the small buffer
            val radius = (s * density / down / 6f).coerceIn(0.35f, 1.5f)
            val passes = (1 + (s / 8f).toInt()).coerceIn(1, 4)
            var src = 0
            for (i in 0 until passes) {
                val last = i == passes - 1
                val o = (i + 0.5f) * radius
                pass(blurProgram!!, if (last) 0 else buffers[1 - src], textures[src], GLES20.GL_TEXTURE_2D, identity, 1f, 1f, o / w, o / h)
                src = 1 - src
            }
            EGL14.eglSwapBuffers(display, window)
            frames++
            nanos += System.nanoTime() - start
            if (frames % 30 == 0 || frames == 1) {
                line = "Video blur: ${w}x$h, $passes passes, $frames frames, ${String.format(java.util.Locale.US, "%.1f", nanos / 1e6 / frames)} ms GL thread time a frame"
            }
        } catch (error: Throwable) {
            giveUp(error)
        }
    }

    private fun teardown() {
        if (dead) return
        dead = true
        runCatching { input?.setOnFrameAvailableListener(null); input?.release() }
        input = null
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window)
            // destroying the context also frees its textures, buffers and programs
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        }
        window = EGL14.EGL_NO_SURFACE
        context = EGL14.EGL_NO_CONTEXT
    }

    companion object {
        @Volatile private var line = ""
        @Volatile private var failure = ""

        /** One line for the Diagnostics report. */
        fun report(): String = when {
            failure.isNotEmpty() -> "Video blur: failed, the video plays without blur ($failure)"
            line.isEmpty() -> "Video blur: not used in this run"
            else -> line
        }

        private const val VERTEX = """
attribute vec2 pos;
uniform mat4 m;
uniform vec2 scale;
uniform vec2 off;
varying vec2 a;
varying vec2 b;
varying vec2 c;
varying vec2 d;
void main() {
    vec2 uv = pos * 0.5 * scale + 0.5;
    a = (m * vec4(uv + vec2(-off.x, -off.y), 0.0, 1.0)).xy;
    b = (m * vec4(uv + vec2(off.x, -off.y), 0.0, 1.0)).xy;
    c = (m * vec4(uv + vec2(-off.x, off.y), 0.0, 1.0)).xy;
    d = (m * vec4(uv + vec2(off.x, off.y), 0.0, 1.0)).xy;
    gl_Position = vec4(pos, 0.0, 1.0);
}
"""

        private const val FRAGMENT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform SAMPLER img;
varying vec2 a;
varying vec2 b;
varying vec2 c;
varying vec2 d;
void main() {
    mediump vec3 sum = texture2D(img, a).rgb + texture2D(img, b).rgb + texture2D(img, c).rgb + texture2D(img, d).rgb;
    gl_FragColor = vec4(sum * 0.25, 1.0);
}
"""
    }
}
