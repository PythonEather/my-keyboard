package com.expressive.keyboard

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min

/** One finished glass key: everything its picture is made of. */
internal data class GlassBakeKey(
    val rect: Rect, val pos: Offset, val r: Float, val zoom: Float, val spec: GlassSpec,
    val dark: Boolean, val overWindowBlur: Boolean, val density: Float
) {
    /** Near enough that the finished picture can stay. */
    fun closeTo(o: GlassBakeKey): Boolean =
        rect == o.rect && abs(r - o.r) < 0.5f && abs(pos.x - o.pos.x) < 1.5f && abs(pos.y - o.pos.y) < 1.5f &&
            spec == o.spec && dark == o.dark && overWindowBlur == o.overWindowBlur && density == o.density
}

/**
 * SDF bevel refraction on the GPU for Android 8 to 12, where AGSL (RuntimeShader) does not exist. The same math as LiquidShader
 * and GlassShader, written in GLSL ES 2.0. The backdrop is a still picture, so each key is shaded once in a private off-screen
 * EGL context, read back and kept; after that drawing a key only copies its picture, pressed or not. Main thread only. If anything fails once, it stays off and the old static glass is drawn.
 */
internal object GlGlass {
    private var failed = false
    private var failure = ""
    private var baked = 0
    private var bakeNanos = 0L
    private var longestNanos = 0L
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var backdropTex = 0
    private var targetTex = 0
    private var frameBuffer = 0
    private var targetW = 0
    private var targetH = 0
    private var uploaded: ImageBitmap? = null
    private val uniforms = HashMap<String, Int>()
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }
    private val cache = PictureLru<ImageBitmap>(192)

    /** One line for the Diagnostics report. */
    fun report(): String = when {
        failed -> "GPU glass: failed, the plain glass is drawn ($failure)"
        baked == 0 -> "GPU glass: not used in this run"
        else -> "GPU glass: used, $baked key pictures shaded in ${bakeNanos / 1_000_000} ms, longest ${longestNanos / 1_000_000} ms"
    }

    /** The picture of one key (its size is the size of rect), or null when the GPU path cannot be used. */
    fun picture(bmp: ImageBitmap, s: Float, k: GlassBakeKey): ImageBitmap? {
        if (failed) return null
        // a new backdrop makes every finished key out of date
        if (uploaded === bmp) cache[k]?.let { return it }
        return try {
            val start = System.nanoTime()
            val oldDisplay = EGL14.eglGetCurrentDisplay()
            val oldContext = EGL14.eglGetCurrentContext()
            val oldDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
            val oldRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
            if (context == EGL14.EGL_NO_CONTEXT) createContext()
            check(EGL14.eglMakeCurrent(display, surface, surface, context))
            try {
                if (program == 0) createProgram()
                if (uploaded !== bmp) upload(bmp)
                render(bmp, s, k).also {
                    cache[k] = it
                    val took = System.nanoTime() - start
                    baked++
                    bakeNanos += took
                    if (took > longestNanos) longestNanos = took
                }
            } finally {
                if (oldContext != EGL14.EGL_NO_CONTEXT) EGL14.eglMakeCurrent(oldDisplay, oldDraw, oldRead, oldContext)
                else EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            }
        } catch (error: Throwable) {
            failed = true
            failure = error.toString().take(200)
            cache.clear()
            android.util.Log.w("GlGlass", "GPU glass is off: $error")
            null
        }
    }

    private fun createContext() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1))
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val wanted = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE
        )
        check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0) && count[0] > 0)
        context = EGL14.eglCreateContext(
            display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
        )
        check(context != EGL14.EGL_NO_CONTEXT)
        surface = EGL14.eglCreatePbufferSurface(
            display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0
        )
        check(surface != EGL14.EGL_NO_SURFACE)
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

    private fun createProgram() {
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, compile(GLES20.GL_VERTEX_SHADER, VERTEX))
        GLES20.glAttachShader(p, compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT))
        GLES20.glBindAttribLocation(p, 0, "pos")
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { GLES20.glGetProgramInfoLog(p) }
        program = p
        val ids = IntArray(2)
        GLES20.glGenTextures(2, ids, 0)
        backdropTex = ids[0]
        targetTex = ids[1]
        for (id in ids) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
        val fb = IntArray(1)
        GLES20.glGenFramebuffers(1, fb, 0)
        frameBuffer = fb[0]
    }

    private fun upload(bmp: ImageBitmap) {
        cache.clear()
        var source = bmp.asAndroidBitmap()
        if (source.config != Bitmap.Config.ARGB_8888) source = source.copy(Bitmap.Config.ARGB_8888, false) ?: error("no memory for the backdrop copy")
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, backdropTex)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, source, 0)
        check(GLES20.glGetError() == GLES20.GL_NO_ERROR)
        uploaded = bmp
    }

    private fun uniform(name: String): Int = uniforms.getOrPut(name) { GLES20.glGetUniformLocation(program, name) }

    private fun render(bmp: ImageBitmap, s: Float, k: GlassBakeKey): ImageBitmap {
        val w = ceil(k.rect.width).toInt().coerceIn(1, 2048)
        val h = ceil(k.rect.height).toInt().coerceIn(1, 2048)
        if (w != targetW || h != targetH) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, targetTex)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            targetW = w
            targetH = h
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, frameBuffer)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, targetTex, 0)
        check(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, backdropTex)
        val g = k.spec
        val liquid = g.liquid > 0.01f
        val m = min(k.rect.width, k.rect.height)
        GLES20.glUniform1i(uniform("img"), 0)
        GLES20.glUniform2f(uniform("origin"), k.rect.left, k.rect.top)
        GLES20.glUniform2f(uniform("size"), k.rect.width, k.rect.height)
        GLES20.glUniform2f(uniform("center"), k.rect.center.x, k.rect.center.y)
        GLES20.glUniform2f(uniform("keyPos"), k.pos.x, k.pos.y)
        GLES20.glUniform2f(uniform("toUv"), s / bmp.width, s / bmp.height)
        GLES20.glUniform1f(uniform("zoom"), k.zoom)
        GLES20.glUniform1f(uniform("radius"), k.r)
        GLES20.glUniform1f(uniform("liquid"), if (liquid) 1f else 0f)
        GLES20.glUniform1f(uniform("refr"), if (liquid) g.refraction * m * 0.45f else g.refraction * m * 0.38f)
        GLES20.glUniform1f(uniform("disp"), g.dispersion * if (liquid) 0.5f else 0.4f)
        GLES20.glUniform1f(uniform("smear"), (1.5f + g.blur * 0.25f) * k.density)
        GLES20.glUniform1f(uniform("alpha"), if (k.overWindowBlur) 0.34f else 0.92f)
        GLES20.glUniform1f(uniform("press"), 0f)
        GLES20.glUniform1f(uniform("amount"), g.liquid)
        GLES20.glUniform1f(uniform("night"), if (k.dark) 1f else 0f)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        // row 0 of the framebuffer is row 0 of the bitmap: the shader takes gl_FragCoord.y as "down", so nothing is flipped
        val pixels = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        check(GLES20.glGetError() == GLES20.GL_NO_ERROR)
        pixels.position(0)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.copyPixelsFromBuffer(pixels)
        return out.asImageBitmap()
    }

    private const val VERTEX = """
attribute vec2 pos;
void main() { gl_Position = vec4(pos, 0.0, 1.0); }
"""

    private const val FRAGMENT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D img;
uniform vec2 origin;
uniform vec2 size;
uniform vec2 center;
uniform vec2 keyPos;
uniform vec2 toUv;
uniform float zoom;
uniform float radius;
uniform float liquid;
uniform float refr;
uniform float disp;
uniform float smear;
uniform float alpha;
uniform float press;
uniform float amount;
uniform float night;

float sdf(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

vec4 tap(vec2 p) {
    vec2 k = center + (p - center) / zoom;
    return texture2D(img, (k + keyPos) * toUv);
}

void main() {
    vec2 fc = gl_FragCoord.xy + origin;
    vec2 b = size * 0.5;
    vec2 p = fc - origin - b;
    float d = sdf(p, b, radius);
    vec2 e = vec2(1.0, 0.0);
    vec2 n = vec2(sdf(p + e.xy, b, radius) - sdf(p - e.xy, b, radius),
                  sdf(p + e.yx, b, radius) - sdf(p - e.yx, b, radius));
    n = n / max(length(n), 0.0001);
    float band = min(b.x, b.y);
    if (liquid < 0.5) {
        float t1 = clamp(1.0 + d / band, 0.0, 1.0);
        vec2 off1 = -n * refr * t1 * t1 * t1;
        vec3 c1 = tap(fc + off1).rgb;
        if (disp > 0.0) {
            c1.r = tap(fc + off1 * (1.0 + disp)).r;
            c1.b = tap(fc + off1 * (1.0 - disp)).b;
        }
        gl_FragColor = vec4(c1, 1.0);
        return;
    }
    float t = clamp(1.0 + d / (band * 0.9), 0.0, 1.0);
    float lens = t * t * (3.0 - 2.0 * t);
    vec2 off = -n * refr * lens;
    float sr = smear * (0.6 + 0.8 * lens);
    vec2 q = fc + off;
    vec4 c = tap(q) * 0.28;
    c += tap(q + vec2(sr, 0.0)) * 0.18;
    c += tap(q - vec2(sr, 0.0)) * 0.18;
    c += tap(q + vec2(0.0, sr)) * 0.18;
    c += tap(q - vec2(0.0, sr)) * 0.18;
    if (disp > 0.0) {
        c.r = (tap(q + off * disp * 2.0).r + c.r) * 0.5;
        c.b = (tap(q - off * disp * 2.0).b + c.b) * 0.5;
    }
    float lum = dot(c.rgb, vec3(0.299, 0.587, 0.114));
    c.rgb = mix(vec3(lum), c.rgb, 1.0 + 0.35 * amount);
    float edge = smoothstep(-band * 0.55, 0.0, d);
    vec2 light = normalize(vec2(-0.55, -0.83));
    float facing = dot(-n, light);
    float spec = pow(clamp(facing, 0.0, 1.0), 2.5) * edge;
    float back = pow(clamp(-facing, 0.0, 1.0), 2.5) * edge;
    float rimLine = smoothstep(-2.2, -0.4, d) * (1.0 - smoothstep(-0.4, 0.8, d));
    vec3 col = c.rgb;
    col += vec3(1.0) * (spec * (0.55 + 0.25 * press) * amount + rimLine * 0.30 * amount);
    col += vec3(1.0) * back * 0.14 * amount;
    col *= 1.0 - 0.10 * edge * (1.0 - spec) * (0.5 + 0.5 * night);
    float a = clamp(alpha + edge * 0.30 + spec * 0.25 + rimLine * 0.25, 0.0, 1.0);
    gl_FragColor = vec4(clamp(col, 0.0, 1.0) * a, a);
}
"""
}
