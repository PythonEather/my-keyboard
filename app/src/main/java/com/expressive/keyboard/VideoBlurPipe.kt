package com.expressive.keyboard

import android.graphics.Bitmap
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
import androidx.compose.ui.graphics.asImageBitmap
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
    /** With [frost]: blur of the whole video behind the keys and panels, 0 = sharp. */
    @Volatile var back = 0f
    /** Sharp video, blurred only behind the keys in [FrostKeys]. */
    @Volatile var frost = false
    /** Main thread: called when the first frame with (or without) frosted keys is on screen. */
    var onFrost: ((Boolean) -> Unit)? = null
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
    private var outW = 0
    private var outH = 0
    private var shownFrost = false
    private var snapTex = 0
    private var snapBuffer = 0
    private var snapW = 0
    private var snapH = 0
    private var sharpProgram = 0
    private var keyProgram = 0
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
            outW = 0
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
        sharpProgram = link(SHARP_VERTEX, "#extension GL_OES_EGL_image_external : require\n" + SHARP_FRAGMENT)
        keyProgram = link(KEY_VERTEX, KEY_FRAGMENT)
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

    private fun program(header: String, sampler: String) =
        Program(link(VERTEX, header + FRAGMENT.replace("SAMPLER", sampler)))

    private fun link(vertex: String, fragment: String): Int {
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, compile(GLES20.GL_VERTEX_SHADER, vertex))
        GLES20.glAttachShader(p, compile(GLES20.GL_FRAGMENT_SHADER, fragment))
        GLES20.glBindAttribLocation(p, 0, "pos")
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { GLES20.glGetProgramInfoLog(p) }
        return p
    }

    private fun resizeBuffers(w: Int, h: Int) {
        workW = w
        workH = h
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
            val frosted = frost
            val b = if (frosted) back else 0f
            // a light background blur needs the bigger buffer, or it looks as strong as the keys
            val down = if (b >= 1f) { if (b <= 8f) 4 else 8 } else if (s <= 8f) 4 else 8
            val w = max(16, viewW / down)
            val h = max(16, viewH / down)
            if (w != workW || h != workH) resizeBuffers(w, h)
            // frosted keys need the video at full size; plain blur stays in the small buffer
            val wantW = if (frosted) viewW else w
            val wantH = if (frosted) viewH else h
            if (wantW != outW || wantH != outH) {
                output.setDefaultBufferSize(wantW, wantH)
                outW = wantW
                outH = wantH
            }
            if (frosted != shownFrost) { frames = 0; nanos = 0L }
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
            val backPasses = if (b >= 1f) (1 + (b / 8f).toInt()).coerceIn(1, 3) else 0
            val backRadius = (b * density / down / 6f).coerceIn(0.35f, 1.5f)
            // the keys go on from the background blur, so they are always blurred more than it
            val passes = if (backPasses > 0) (1 + (s / 8f).toInt()).coerceIn(backPasses + 2, 5) else (1 + (s / 8f).toInt()).coerceIn(1, 4)
            var src = 0
            var background = 0
            for (i in 0 until passes) {
                val last = i == passes - 1
                val o = (i + 0.5f) * if (i < backPasses) backRadius else radius
                pass(blurProgram!!, if (last && !frosted) 0 else buffers[1 - src], textures[src], GLES20.GL_TEXTURE_2D, identity, 1f, 1f, o / w, o / h)
                src = 1 - src
                if (i == backPasses - 1) {
                    background = textures[src]
                    // drawn now, the next passes write over this texture
                    copy(0, viewW, viewH, background, 1f)
                }
            }
            val keys = if (frosted) drawFrost(textures[src], sx, sy, background == 0) else 0
            EGL14.eglSwapBuffers(display, window)
            if (frosted && frames % 6 == 0) snapshot(textures[src])
            if (frosted != shownFrost) {
                shownFrost = frosted
                main.post { onFrost?.invoke(frosted) }
            }
            frames++
            nanos += System.nanoTime() - start
            if (frames % 30 == 0 || frames == 1) {
                line = "Video blur: ${w}x$h, $passes passes, $frames frames, ${String.format(java.util.Locale.US, "%.1f", nanos / 1e6 / frames)} ms GL thread time a frame" + if (frosted) ", frosted keys $keys at ${viewW}x$viewH" else ""
            }
        } catch (error: Throwable) {
            giveUp(error)
        }
    }

    /** Draws a whole blurred picture into [target], upside down when [sy] is -1. */
    private fun copy(target: Int, w: Int, h: Int, tex: Int, sy: Float) {
        val p = blurProgram!!
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glUseProgram(p.id)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glUniform1i(p.img, 0)
        GLES20.glUniformMatrix4fv(p.m, 1, false, identity, 0)
        GLES20.glUniform2f(p.scale, 1f, sy)
        GLES20.glUniform2f(p.off, 0f, 0f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    /** A very small copy of the blurred video, a few times a second, for the popup of a held key. */
    private fun snapshot(tex: Int) {
        val w = 96
        val h = (w * viewH / viewW).coerceIn(16, 192)
        if (snapTex == 0) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            snapTex = ids[0]
            clamp(GLES20.GL_TEXTURE_2D, snapTex)
            GLES20.glGenFramebuffers(1, ids, 0)
            snapBuffer = ids[0]
        }
        if (w != snapW || h != snapH) {
            snapW = w
            snapH = h
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, snapTex)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, snapBuffer)
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, snapTex, 0)
        }
        copy(snapBuffer, w, h, tex, -1f)
        val pixels = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(pixels)
        FrostKeys.snap = FrostKeys.Snap(bitmap.asImageBitmap(), viewW, viewH)
    }

    /** The sharp video on the whole view, then the blurred picture inside a rounded box for every key. Returns the key count. */
    private fun drawFrost(blurred: Int, sx: Float, sy: Float, sharp: Boolean): Int {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, viewW, viewH)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUseProgram(sharpProgram)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(sharpProgram, "img"), 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(sharpProgram, "m"), 1, false, matrix, 0)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(sharpProgram, "scale"), sx, sy)
        if (sharp) GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        val rects = FrostKeys.rects
        GLES20.glUseProgram(keyProgram)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurred)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(keyProgram, "img"), 0)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(keyProgram, "view"), viewW.toFloat(), viewH.toFloat())
        GLES20.glUniform1f(GLES20.glGetUniformLocation(keyProgram, "rim"), 1.5f * density)
        val box = GLES20.glGetUniformLocation(keyProgram, "box")
        val size = GLES20.glGetUniformLocation(keyProgram, "size")
        val radius = GLES20.glGetUniformLocation(keyProgram, "radius")
        GLES20.glEnable(GLES20.GL_BLEND)
        // the edge is blended into the video, the view's own alpha stays solid
        GLES20.glBlendFuncSeparate(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ZERO, GLES20.GL_ONE)
        var i = 0
        while (i + 4 < rects.size) {
            val hw = (rects[i + 2] - rects[i]) / 2f
            val hh = (rects[i + 3] - rects[i + 1]) / 2f
            // GL counts from the bottom
            GLES20.glUniform4f(box, rects[i] + hw, viewH - (rects[i + 1] + hh), hw, hh)
            GLES20.glUniform2f(size, hw, hh)
            GLES20.glUniform1f(radius, rects[i + 4].coerceIn(0f, minOf(hw, hh)))
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            i += 5
        }
        GLES20.glDisable(GLES20.GL_BLEND)
        return rects.size / 5
    }

    private fun teardown() {
        if (dead) return
        dead = true
        if (frost) FrostKeys.snap = null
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

        private const val SHARP_VERTEX = """
attribute vec2 pos;
uniform mat4 m;
uniform vec2 scale;
varying vec2 a;
void main() {
    a = (m * vec4(pos * 0.5 * scale + 0.5, 0.0, 1.0)).xy;
    gl_Position = vec4(pos, 0.0, 1.0);
}
"""

        private const val SHARP_FRAGMENT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform samplerExternalOES img;
varying vec2 a;
void main() {
    gl_FragColor = vec4(texture2D(img, a).rgb, 1.0);
}
"""

        private const val KEY_VERTEX = """
attribute vec2 pos;
uniform vec4 box;
uniform vec2 view;
varying vec2 p;
varying vec2 uv;
void main() {
    p = pos * box.zw;
    uv = (box.xy + p) / view;
    gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
}
"""

        private const val KEY_FRAGMENT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D img;
uniform vec2 size;
uniform float radius;
uniform float rim;
varying vec2 p;
varying vec2 uv;
void main() {
    vec2 q = abs(p) - size + radius;
    float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
    float edge = clamp(1.0 + d / rim, 0.0, 1.0);
    vec3 c = mix(texture2D(img, uv).rgb, vec3(1.0), 0.06 + 0.16 * edge);
    gl_FragColor = vec4(c, clamp(0.5 - d, 0.0, 1.0));
}
"""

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
