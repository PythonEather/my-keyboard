package com.expressive.keyboard

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import androidx.compose.runtime.mutableIntStateOf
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
 * and GlassShader, written in GLSL ES 2.0. The backdrop is a still picture, so each key is shaded once and kept; after that drawing
 * a key only copies its picture, pressed or not.
 *
 * 12.2.1 beta 16: all shading runs on its own thread with its own EGL context, and every key asked for in one frame is drawn into
 * one atlas and read back with a single glReadPixels. The main thread never waits: it draws the plain glass until the picture is
 * ready, then [observe] makes the keys draw again. If anything fails once, it stays off and the plain glass stays.
 */
internal object GlGlass {
    @Volatile private var failed = false
    private var failure = ""

    // main thread only
    private var baked = 0
    private var batches = 0
    private var bakeNanos = 0L
    private var longestNanos = 0L
    private val cache = PictureLru<ImageBitmap>(384)
    private val pending = HashSet<Job>()
    private val queue = ArrayList<Job>()
    private var flushPosted = false
    private val generation = mutableIntStateOf(0)
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val worker by lazy { Handler(HandlerThread("gl-glass").apply { start() }.looper) }

    // GL thread only
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var backdropTex = 0
    private var targetTex = 0
    private var frameBuffer = 0
    private var targetW = 0
    private var targetH = 0
    private var maxSide = 2048
    private var uploaded: ImageBitmap? = null
    private val uniforms = HashMap<String, Int>()
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    private data class Job(val bmp: ImageBitmap, val s: Float, val key: GlassBakeKey)
    private class Slot(val job: Job, val x: Int, val y: Int, val w: Int, val h: Int)

    /** One line for the Diagnostics report. */
    fun report(): String = when {
        failed -> "GPU glass: failed, the plain glass is drawn ($failure)"
        baked == 0 -> "GPU glass: not used in this run"
        else -> "GPU glass: used, $baked key pictures in $batches batches, ${bakeNanos / 1_000_000} ms off the main thread, longest batch ${longestNanos / 1_000_000} ms"
    }

    /** True while pictures are still being shaded. */
    val busy: Boolean get() = pending.isNotEmpty()

    /** Call while drawing: the draw runs again when new pictures arrive. */
    fun observe() { generation.intValue }

    /** The finished picture of one key, or null when it is not ready yet (it is then queued) or the GPU path cannot be used. */
    fun picture(bmp: ImageBitmap, s: Float, k: GlassBakeKey): ImageBitmap? {
        if (failed) return null
        val job = Job(bmp, s, k)
        cache[job]?.let { return it }
        if (pending.add(job)) {
            queue.add(job)
            if (!flushPosted) {
                flushPosted = true
                // runs after the current frame is drawn, so every key of this frame goes into one batch
                main.post(::flush)
            }
        }
        return null
    }

    private fun flush() {
        flushPosted = false
        if (queue.isEmpty()) return
        val jobs = ArrayList(queue)
        queue.clear()
        worker.post { shade(jobs) }
    }

    /** GL thread. */
    private fun shade(jobs: List<Job>) {
        if (failed) return
        try {
            val start = System.nanoTime()
            if (context == EGL14.EGL_NO_CONTEXT) createContext()
            if (program == 0) createProgram()
            val done = ArrayList<Pair<Job, ImageBitmap>>(jobs.size)
            for ((bmp, group) in jobs.groupBy { it.bmp }) {
                if (uploaded !== bmp) upload(bmp)
                for (atlas in pack(group)) render(bmp, atlas, done)
            }
            val took = System.nanoTime() - start
            main.post {
                for ((job, picture) in done) cache[job] = picture
                pending.removeAll(jobs.toSet())
                baked += done.size
                batches++
                bakeNanos += took
                if (took > longestNanos) longestNanos = took
                generation.intValue++
            }
        } catch (error: Throwable) {
            failed = true
            android.util.Log.w("GlGlass", "GPU glass is off: $error")
            main.post {
                failure = error.toString().take(200)
                cache.clear()
                pending.clear()
                queue.clear()
                generation.intValue++
            }
        }
    }

    /** Shelf packing: keys go left to right, then on a new row. More than one atlas only when one would be too tall. */
    private fun pack(jobs: List<Job>): List<List<Slot>> {
        val atlases = ArrayList<List<Slot>>()
        var slots = ArrayList<Slot>()
        var x = 0
        var y = 0
        var row = 0
        for (job in jobs) {
            val w = ceil(job.key.rect.width).toInt().coerceIn(1, maxSide)
            val h = ceil(job.key.rect.height).toInt().coerceIn(1, maxSide)
            if (x + w > maxSide) { x = 0; y += row; row = 0 }
            if (y + h > maxSide) {
                atlases.add(slots)
                slots = ArrayList()
                x = 0
                y = 0
                row = 0
            }
            slots.add(Slot(job, x, y, w, h))
            x += w
            if (h > row) row = h
        }
        if (slots.isNotEmpty()) atlases.add(slots)
        return atlases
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
        // this thread has nothing else to draw, so the context stays current
        check(EGL14.eglMakeCurrent(display, surface, surface, context))
        val limit = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, limit, 0)
        maxSide = limit[0].coerceIn(64, 2048)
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
        var source = bmp.asAndroidBitmap()
        if (source.config != Bitmap.Config.ARGB_8888) source = source.copy(Bitmap.Config.ARGB_8888, false) ?: error("no memory for the backdrop copy")
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, backdropTex)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, source, 0)
        check(GLES20.glGetError() == GLES20.GL_NO_ERROR)
        uploaded = bmp
    }

    private fun uniform(name: String): Int = uniforms.getOrPut(name) { GLES20.glGetUniformLocation(program, name) }

    private fun render(bmp: ImageBitmap, slots: List<Slot>, out: MutableList<Pair<Job, ImageBitmap>>) {
        val atlasW = slots.maxOf { it.x + it.w }
        val atlasH = slots.maxOf { it.y + it.h }
        if (atlasW > targetW || atlasH > targetH) {
            targetW = maxOf(targetW, atlasW)
            targetH = maxOf(targetH, atlasH)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, targetTex)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, targetW, targetH, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, frameBuffer)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, targetTex, 0)
        check(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, backdropTex)
        GLES20.glUniform1i(uniform("img"), 0)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quad)
        for (slot in slots) draw(bmp, slot)
        // one read for the whole batch: this is the only place the CPU waits for the GPU
        val pixels = ByteBuffer.allocateDirect(atlasW * atlasH * 4).order(ByteOrder.nativeOrder())
        GLES20.glReadPixels(0, 0, atlasW, atlasH, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        check(GLES20.glGetError() == GLES20.GL_NO_ERROR)
        pixels.position(0)
        val atlas = Bitmap.createBitmap(atlasW, atlasH, Bitmap.Config.ARGB_8888)
        atlas.copyPixelsFromBuffer(pixels)
        // row 0 of the framebuffer is row 0 of the bitmap: the shader takes gl_FragCoord.y as "down", so nothing is flipped
        for (slot in slots) out.add(slot.job to Bitmap.createBitmap(atlas, slot.x, slot.y, slot.w, slot.h).asImageBitmap())
        atlas.recycle()
    }

    private fun draw(bmp: ImageBitmap, slot: Slot) {
        val k = slot.job.key
        val s = slot.job.s
        val g = k.spec
        val liquid = g.liquid > 0.01f
        val m = min(k.rect.width, k.rect.height)
        GLES20.glViewport(slot.x, slot.y, slot.w, slot.h)
        GLES20.glUniform2f(uniform("slot"), slot.x.toFloat(), slot.y.toFloat())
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
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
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
uniform vec2 slot;

float sdf(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

vec4 tap(vec2 p) {
    vec2 k = center + (p - center) / zoom;
    return texture2D(img, (k + keyPos) * toUv);
}

void main() {
    vec2 local = gl_FragCoord.xy - slot;
    vec2 fc = local + origin;
    vec2 b = size * 0.5;
    vec2 p = local - b;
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
