package com.expressive.keyboard

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLES30
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.LockSupport
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ============================================================================
// GLSL ДЛЯ МОДОВ (OpenGL ES 2.0 / 3.0), работает на Android 8+ (в отличие от AGSL, которому нужен Android 13).
// Элемент kb.overlay / kb.background: { type: "gl", frag, vert?, uniforms?, mesh?, x, y, w, h, scale, fps, depth, clear }.
// Рисует отдельный поток в TextureView: скрипт и интерфейс клавиатуры его не тормозят.
// ============================================================================

object GlSupport {
    /** Сколько GL-слоёв одновременно в одном списке (kb.overlay / kb.background); каждый — свой поток и контекст. */
    const val MAX_LAYERS = 4
    const val MAX_SRC = 64_000
    const val TAG = "ModGl"

    /** kb.glDebug(true): one line per GL layer in the corner of the keyboard (fps, frame time, resolution, heat, last shader error). */
    val perfVisible = mutableStateOf(false)
    val perfTick = mutableIntStateOf(0)
    val perfLines = ConcurrentHashMap<String, String>()

    private val errors = ConcurrentHashMap<Int, String>()

    private const val MAX_MESHES = 32

    /**
     * Общий кэш сеток: "мод/ключ" -> сетка. Раньше сетка жила только в том рендерере, куда её прислали, и { key } без данных
     * молча ничего не рисовал, если элемент попадал в другой рендерер. LRU, чтобы память не росла.
     */
    private val meshes: MutableMap<String, GlMesh> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, GlMesh>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, GlMesh>?): Boolean = size > MAX_MESHES
        }
    )

    fun cacheMesh(owner: String, m: GlMesh) {
        val k = m.key ?: return
        if (m.reuse) return
        meshes[owner + "/" + k] = m
        liveVersion++
    }

    /** Bumped whenever live uniforms or cached meshes change: a renderer with a static shader redraws only when this moves. */
    @Volatile var liveVersion = 0

    /** 12.3.0 beta 57: the frame rate a game asked for with kb.frameRate, by plugin id. */
    val gameFps = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** 12.1.0 beta 9: while a kb.bench run is on, the scene numbers of every frame are added up here and saved in the run's line. */
    @Volatile @JvmField var benchOn = false
    private val benchLock = Any()
    private var benchFrames = 0L
    private var benchNs = 0L
    private var benchMaxNs = 0L
    private var benchDraws = 0L
    private var benchInst = 0L
    private var benchCalls = 0L
    private var benchObjs = 0L
    private var benchCollectNs = 0L
    private var benchGroupNs = 0L
    private var benchSnapNs = 0L

    fun benchReset() {
        synchronized(benchLock) { benchFrames = 0L; benchNs = 0L; benchMaxNs = 0L; benchDraws = 0L; benchInst = 0L; benchCalls = 0L; benchObjs = 0L; benchCollectNs = 0L; benchGroupNs = 0L; benchSnapNs = 0L }
        SceneCallStats.reset()
    }

    fun benchRecord(ns: Long, draws: Int, inst: Int, calls: Int, objs: Int, collectNs: Long, groupNs: Long, snapNs: Long) {
        synchronized(benchLock) {
            benchFrames++
            benchNs += ns
            if (ns > benchMaxNs) benchMaxNs = ns
            benchDraws += draws
            benchInst += inst
            benchCalls += calls
            benchObjs += objs
            benchCollectNs += collectNs
            benchGroupNs += groupNs
            benchSnapNs += snapNs
        }
    }

    /** The scene part of a saved benchmark line, or an empty text when no scene frame was drawn during the run. */
    fun benchLine(): String = synchronized(benchLock) {
        if (benchFrames == 0L) return ""
        val n = benchFrames
        String.format(
            java.util.Locale.US, "scene avg %.1f ms (collect %.1f, sort+groups %.1f, rest %.1f), snapshot %.1f ms, max %.1f ms, draws %d (inst %d), gl calls %d, objs %d per frame (%d scene frames)",
            benchNs / 1e6 / n, benchCollectNs / 1e6 / n, benchGroupNs / 1e6 / n, (benchNs - benchCollectNs - benchGroupNs) / 1e6 / n, benchSnapNs / 1e6 / n,
            benchMaxNs / 1e6, benchDraws / n, benchInst / n, benchCalls / n, benchObjs / n, n
        ) + SceneCallStats.line().let { if (it.isEmpty()) "" else " | $it" }
    }

    /** 12.1.0 beta 8: plugin call time and count since the last kb.glDebug line (counted only while kb.glDebug is on, whole milliseconds per call). */
    val statScriptMs = java.util.concurrent.atomic.AtomicLong()
    val statScriptCalls = java.util.concurrent.atomic.AtomicLong()

    private val statDraws = java.util.concurrent.atomic.AtomicLong()
    private val statSkips = java.util.concurrent.atomic.AtomicLong()
    private val statNanos = java.util.concurrent.atomic.AtomicLong()
    private val statMaxNanos = java.util.concurrent.atomic.AtomicLong()

    fun recordDraw(nanos: Long) {
        statDraws.incrementAndGet()
        statNanos.addAndGet(nanos)
        var m = statMaxNanos.get()
        while (nanos > m && !statMaxNanos.compareAndSet(m, nanos)) m = statMaxNanos.get()
    }

    fun recordSkip() {
        statSkips.incrementAndGet()
    }

    /** One line for the script diagnostics: GL frames drawn and skipped, average and worst CPU time per frame. */
    fun statsLine(): String? {
        val n = statDraws.get()
        if (n == 0L) return null
        val avg = statNanos.get() / 1_000_000.0 / n
        return "gl: frames " + n + "  ·  skipped idle: " + statSkips.get() + "  ·  avg: " +
            String.format(java.util.Locale.US, "%.2f", avg) + " ms  ·  max: " +
            String.format(java.util.Locale.US, "%.2f", statMaxNanos.get() / 1_000_000.0) + " ms" +
            "  ·  shader cache: " + GlProgramCache.hits.get() + " loaded, " + GlProgramCache.stores.get() + " saved" +
            (if (GlThermal.status > 0) "  ·  heat level " + GlThermal.status else "")
    }

    fun cachedMesh(owner: String, key: String): GlMesh? = meshes[owner + "/" + key]

    /** Streamed meshes (kb.glTile): "pluginId/setId" -> tiles. Any change wakes the renderers like a new uniform does. */
    val tiles = TileSets<GlMesh> { liveVersion++ }

    /** Значения uniform, присланные через kb.glUniforms: рендерер читает их каждый кадр, список элементов не пересобирается. */
    private val live = ConcurrentHashMap<String, ConcurrentHashMap<String, FloatArray>>()

    fun liveKey(pluginId: String, id: String): String = pluginId + "/" + id

    fun toFloats(v: Any?): FloatArray? = when (v) {
        is Number -> floatArrayOf(v.toFloat())
        is Boolean -> floatArrayOf(if (v) 1f else 0f)
        is PackedNumbers -> v.toFloatArray()
        is List<*> -> FloatArray(v.size) { j -> (v[j] as? Number)?.toFloat() ?: 0f }
        // packed arrays (a bridge that does not box every number): no per-item conversion
        is FloatArray -> v.copyOf()
        is DoubleArray -> FloatArray(v.size) { j -> v[j].toFloat() }
        is IntArray -> FloatArray(v.size) { j -> v[j].toFloat() }
        is String -> PluginParser.parseColor(v)?.let { c ->
            floatArrayOf(((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f, ((c ushr 24) and 255) / 255f)
        }
        else -> null
    }

    fun putUniforms(key: String, patch: Map<String, Any?>) {
        if (live.size > 64 && !live.containsKey(key)) live.clear()
        val m = live.getOrPut(key) { ConcurrentHashMap() }
        var changed = false
        for ((k, v) in patch) {
            val old = m[k]
            // the same values again (a mod sends its whole set every frame): no new array, and a still shader is not woken up
            if (old != null && sameValue(old, v)) continue
            val f = toFloats(v) ?: continue
            m[k] = f
            changed = true
        }
        if (changed) liveVersion++
    }

    /** Whether [v] would convert to exactly [old], without allocating anything. */
    private fun sameValue(old: FloatArray, v: Any?): Boolean = when (v) {
        is Number -> old.size == 1 && old[0] == v.toFloat()
        is Boolean -> old.size == 1 && old[0] == (if (v) 1f else 0f)
        // 12.1.0 alpha 21: a list that crossed as one double[] (Lua, and QuickJS since alpha 19): no boxed Double per number
        is PackedNumbers -> {
            val d = v.data
            var same = old.size == d.size
            var j = 0
            while (same && j < d.size) {
                if (old[j] != d[j].toFloat()) same = false
                j++
            }
            same
        }
        is List<*> -> {
            var same = old.size == v.size
            var j = 0
            while (same && j < old.size) {
                if (old[j] != ((v[j] as? Number)?.toFloat() ?: 0f)) same = false
                j++
            }
            same
        }
        is FloatArray -> old.contentEquals(v)
        is DoubleArray -> {
            var same = old.size == v.size
            var j = 0
            while (same && j < old.size) {
                if (old[j] != v[j].toFloat()) same = false
                j++
            }
            same
        }
        else -> false
    }

    fun dropLive(key: String) {
        live.remove(key)
        liveVersion++
    }

    fun liveFor(key: String?): Map<String, FloatArray>? = if (key == null) null else live[key]

    /** kb.scene(id, patch): changes the live 3D scene of the gl layer with this key. Returns the pictures the objects now name, or null when there is no such scene. */
    /** 12.3.0 beta 42: something the scenes of a plugin draw has changed outside them (dug terrain). */
    fun touchScenes(pluginId: String) {
        SceneStore.touch("$pluginId/")
        liveVersion++
    }

    fun patchScene(key: String, patch: Map<*, *>): List<String>? {
        val named = SceneStore.patch(key, patch) ?: return null
        liveVersion++
        return named
    }

    /** 12.1.0 beta 15: like [patchScene], with the patch read straight from the flat arguments of a Lua call. */
    internal fun patchSceneFlat(key: String, r: FlatReader): List<String>? {
        val named = SceneStore.patchFlat(key, r) ?: return null
        liveVersion++
        return named
    }

    /** 12.3.0 beta 63: like [patchScene], for the bulk move of `kb.sceneMove`. */
    internal fun moveScene(key: String, ids: Array<String>, pos: List<*>?, rot: List<*>?): Int {
        val moved = SceneStore.move(key, ids, pos, rot)
        if (moved > 0) liveVersion++
        return moved
    }

    internal fun rigScene(key: String, root: String?, ids: Array<String>): Int {
        val changed = SceneStore.rig(key, root, ids)
        if (changed > 0) liveVersion++
        return changed
    }

    /** A new kb.overlay: the scene starts again from its description. */
    fun resetScene(key: String, spec: SceneSpec) {
        SceneStore.reset(key, spec)
        liveVersion++
    }

    /** 12.2.0 beta 66: like [resetScene], but the scene starts from [keep] (what a game played) when it is not null. */
    fun resetSceneKeeping(key: String, spec: SceneSpec, stamp: Int, keep: SceneState?) {
        SceneStore.resetKeeping(key, spec, stamp, keep)
        liveVersion++
    }

    fun dropScene(key: String) {
        SceneStore.drop(key)
    }

    /** 12.1.0 beta 5: raised to start the GL layers again after the drawing thread failed (see [partFailed]). */
    val restartTick = mutableIntStateOf(0)
    /** 12.1.0 beta 5: the GL part has failed twice lately: layers draw at half resolution at most. */
    @Volatile var lite = false

    /**
     * 12.1.0 beta 5: the GL drawing thread died or could not start. The part guard decides: start the layers again (twice, the second
     * time lighter) or leave the GL layers off until the person turns them back on. Nothing else in the keyboard is touched.
     */
    fun partFailed(app: Context, why: String) {
        val action = PartGuard.fail(app, PartGuard.GL, why)
        lite = action == PartGuardLogic.Action.RELOAD_LIGHT
        if (action != PartGuardLogic.Action.SWITCH_OFF) {
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ restartTick.intValue++ }, 400L)
        }
    }

    fun fail(frag: String, message: String) {
        if (errors.size > 32) errors.clear()
        errors[frag.hashCode()] = message
        Log.w(TAG, message)
    }

    fun clear(frag: String) {
        errors.remove(frag.hashCode())
    }

    /** Текст последней ошибки сборки этого фрагментного шейдера или null (kb.glError). */
    fun error(frag: String): String? = errors[frag.hashCode()]
}

/** divisor 1 (OpenGL ES 3.0): the attribute advances once per instance, not once per vertex (see GlMesh.instances). */
class GlAttrib(val size: Int, val data: FloatArray, val divisor: Int = 0)

/**
 * Сетка для вершинного шейдера. attribs: имя атрибута -> размер (1..4) и плоский массив чисел.
 * key без attribs: использовать уже загруженную сетку с этим ключом (не пересылать данные каждый кадр).
 */
class GlMesh(
    val mode: Int,
    val count: Int,
    val attribs: Map<String, GlAttrib>,
    val indices: IntArray?,
    val key: String?,
    val reuse: Boolean,
    /** Copies of the mesh drawn by one call (OpenGL ES 3.0 only); attributes with divisor 1 carry per-copy data, gl_InstanceID counts the copies. */
    val instances: Int = 1
) {
    /** Отпечаток содержимого: одинаковую сетку, присланную заново, рендерер не загружает в видеопамять второй раз. */
    /** Some index is above 65535: the mesh needs 32-bit indices (core in OpenGL ES 3, an extension in ES 2). */
    val wide: Boolean by lazy { indices?.any { it > 65535 } == true }

    val sig: Long by lazy {
        var h = mode * 31L + count + instances * 7919L
        for ((k, a) in attribs) {
            h = h * 1000003L + k.hashCode()
            h = h * 1000003L + a.size
            h = h * 1000003L + a.divisor
            h = h * 1000003L + java.util.Arrays.hashCode(a.data)
        }
        indices?.let { h = h * 1000003L + java.util.Arrays.hashCode(it) }
        h
    }

    companion object {
        // 5,000,000 numbers and 5,000,000 indices per mesh (was 1,000,000 each): about 416,000 vertices at 12 numbers each.
        // Anything over the limit is cut, so these two stay in step with the numbers in PLUGINS.md.
        private const val MAX_FLOATS = 5_000_000
        private const val MAX_INDICES = 5_000_000

        /** Полноэкранный прямоугольник для обычного фрагментного шейдера. */
        val QUAD = GlMesh(
            GLES20.GL_TRIANGLE_STRIP, 4,
            mapOf("aPos" to GlAttrib(2, floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))),
            null, null, false
        )

        fun parse(v: Any?): GlMesh? {
            val o = v as? Map<*, *> ?: return null
            val key = o["key"]?.toString()?.take(64)
            val mode = when (o["mode"]?.toString()) {
                "points" -> GLES20.GL_POINTS
                "lines" -> GLES20.GL_LINES
                "lineStrip" -> GLES20.GL_LINE_STRIP
                "strip" -> GLES20.GL_TRIANGLE_STRIP
                "fan" -> GLES20.GL_TRIANGLE_FAN
                else -> GLES20.GL_TRIANGLES
            }
            val attrs = LinkedHashMap<String, GlAttrib>()
            var total = 0
            (o["attribs"] as? Map<*, *>)?.forEach { (k, a) ->
                val m = a as? Map<*, *> ?: return@forEach
                val size = (m["size"] as? Number)?.toInt()?.coerceIn(1, 4) ?: 3
                val list = m["data"] as? List<*> ?: return@forEach
                if (attrs.size >= 8 || total + list.size > MAX_FLOATS) return@forEach
                val arr = if (list is PackedNumbers) list.toFloatArray() else FloatArray(list.size) { i -> (list[i] as? Number)?.toFloat() ?: 0f }
                total += arr.size
                val div = (m["divisor"] as? Number)?.toInt()?.coerceIn(0, 1) ?: 0
                attrs[k.toString()] = GlAttrib(size, arr, div)
            }
            if (attrs.isEmpty()) {
                return if (key != null) GlMesh(mode, 0, emptyMap(), null, key, true) else null
            }
            val idx = (o["indices"] as? List<*>)?.let { l ->
                if (l is PackedNumbers) IntArray(minOf(l.size, MAX_INDICES)) { i -> l.data[i].toInt().coerceAtLeast(0) }
                else IntArray(minOf(l.size, MAX_INDICES)) { i -> ((l[i] as? Number)?.toInt() ?: 0).coerceAtLeast(0) }
            }
            val first = attrs.values.firstOrNull { it.divisor == 0 } ?: attrs.values.first()
            val count = idx?.size ?: (first.data.size / first.size)
            if (count <= 0) return null
            val inst = (o["instances"] as? Number)?.toInt()?.coerceIn(1, 100_000) ?: 1
            return GlMesh(mode, count, attrs, idx, key, false, inst)
        }
    }
}

/** New tile meshes sent to the GPU per frame: a big set arrives over a few frames instead of in one hitch. */
private const val TILE_UPLOADS_PER_FRAME = 2

/** Built-in uniforms whose value changes without any message from the mod. */
private val DYNAMIC_UNIFORMS = hashSetOf("iTime", "iFrame", "iTouch", "iTilt", "iAudio")

private const val VERT2 = "attribute vec2 aPos;\nvarying vec2 vUv;\nvoid main() { vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }\n"
private const val VERT3 = "#version 300 es\nin vec2 aPos;\nout vec2 vUv;\nvoid main() { vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }\n"

/**
 * 12.1.0 beta 26: the last pass of smooth resolution scaling. uP = (frame width / buffer width, frame height / buffer height, 1 / buffer width, 1 / buffer height).
 * The picture is read at the stretched position (the hardware does the bilinear stretch); with uK above 0 the four neighbours one texel away give an unsharp
 * mask that is held between their smallest and largest value, so edges come back without halos. Reads never leave the frame's corner of the buffer.
 * Beta 32: with uT = 1 or -1 the frame is read turned by 90 degrees (the surface is upright, the frame is landscape), see GlRenderer.turn.
 */
private const val SHARPNESS = 0.6f
private const val UPSCALE3 = "#version 300 es\nprecision highp float;\nin vec2 vUv;\nuniform sampler2D uTex;\nuniform vec4 uP;\nuniform float uK;\nuniform float uT;\nout vec4 o;\n" +
            "void main() {\n  vec2 lo = uP.zw * 0.5;\n  vec2 hi = uP.xy - lo;\n  vec2 q = vUv;\n  if (uT > 0.5) q = vec2(1.0 - vUv.y, vUv.x);\n  else if (uT < -0.5) q = vec2(vUv.y, 1.0 - vUv.x);\n  vec2 uv = clamp(q * uP.xy, lo, hi);\n  vec4 c = texture(uTex, uv);\n" +
            "  if (uK > 0.0) {\n    vec4 n = texture(uTex, clamp(uv + vec2(0.0, uP.w), lo, hi));\n    vec4 s = texture(uTex, clamp(uv - vec2(0.0, uP.w), lo, hi));\n" +
            "    vec4 e = texture(uTex, clamp(uv + vec2(uP.z, 0.0), lo, hi));\n    vec4 f = texture(uTex, clamp(uv - vec2(uP.z, 0.0), lo, hi));\n" +
            "    vec4 mn = min(min(n, s), min(e, f));\n    vec4 mx = max(max(n, s), max(e, f));\n    vec4 sh = c + uK * (c * 4.0 - n - s - e - f) * 0.25;\n" +
            "    c = clamp(sh, min(mn, c), max(mx, c));\n    c.rgb = min(c.rgb, vec3(c.a));\n  }\n  o = c;\n}\n"
private const val UPSCALE2 = "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\nvarying vec2 vUv;\nuniform sampler2D uTex;\nuniform vec4 uP;\nuniform float uK;\nuniform float uT;\n" +
            "void main() {\n  vec2 lo = uP.zw * 0.5;\n  vec2 hi = uP.xy - lo;\n  vec2 q = vUv;\n  if (uT > 0.5) q = vec2(1.0 - vUv.y, vUv.x);\n  else if (uT < -0.5) q = vec2(vUv.y, 1.0 - vUv.x);\n  vec2 uv = clamp(q * uP.xy, lo, hi);\n  vec4 c = texture2D(uTex, uv);\n" +
            "  if (uK > 0.0) {\n    vec4 n = texture2D(uTex, clamp(uv + vec2(0.0, uP.w), lo, hi));\n    vec4 s = texture2D(uTex, clamp(uv - vec2(0.0, uP.w), lo, hi));\n" +
            "    vec4 e = texture2D(uTex, clamp(uv + vec2(uP.z, 0.0), lo, hi));\n    vec4 f = texture2D(uTex, clamp(uv - vec2(uP.z, 0.0), lo, hi));\n" +
            "    vec4 mn = min(min(n, s), min(e, f));\n    vec4 mx = max(max(n, s), max(e, f));\n    vec4 sh = c + uK * (c * 4.0 - n - s - e - f) * 0.25;\n" +
            "    c = clamp(sh, min(mn, c), max(mx, c));\n    c.rgb = min(c.rgb, vec3(c.a));\n  }\n  gl_FragColor = c;\n}\n"

private class GlPrepared(val item: OverlayItem.Gl, val floats: Map<String, FloatArray>)

/** What a uniform is, decided once when the program is linked (before 12.1.0 its name was compared as a string on every frame). */
private const val K_OTHER = 0
private const val K_TIME = 1
private const val K_FRAME = 2
private const val K_RESOLUTION = 3
private const val K_DENSITY = 4
private const val K_TOUCH = 5
private const val K_TILT = 6
private const val K_AUDIO = 7
private const val K_SCENE = 8
private const val K_PREV = 9
private const val K_DATA = 10
private const val K_DATASIZE = 11

private class GlUniform(val name: String, val loc: Int, val type: Int, val size: Int) {
    val kind: Int = when (name) {
        "iTime" -> K_TIME
        "iFrame" -> K_FRAME
        "iResolution" -> K_RESOLUTION
        "iDensity" -> K_DENSITY
        "iTouch" -> K_TOUCH
        "iTilt" -> K_TILT
        "iAudio" -> K_AUDIO
        in SceneFrame.UNIFORMS -> K_SCENE
        "iPrev" -> K_PREV
        GlFeed.DATA_NAME -> K_DATA
        GlFeed.DATA_SIZE_NAME -> K_DATASIZE
        else -> K_OTHER
    }

    /** The values this program already has; a new program has new GlUniform objects, so nothing stale is kept. */
    var sent: FloatArray? = null
}

/**
 * Один GL-контекст и поток отрисовки на один TextureView. Всё GL — только в этом потоке.
 * 12.1.0 beta 23: [drawTarget] is a SurfaceTexture (TextureView) or a Surface (SurfaceView). For a Surface the drawing resolution is set by [resize],
 * which asks the view to fix its buffer size (a SurfaceTexture takes it from setDefaultBufferSize on this thread).
 */
private class GlRenderer(private val drawTarget: Any, private val app: Context, private val resize: ((Int, Int) -> Unit)? = null) : Thread("mod-gl") {
    private var lastResizeAt = 0L
    @Volatile private var alive = true
    @Volatile var paused = false
    @Volatile private var prepared: GlPrepared? = null
    @Volatile private var density = 1f
    @Volatile private var viewW = 0
    @Volatile private var viewH = 0

    /**
     * 12.1.0 beta 32: 90 or -90 when the frame is landscape and the surface is upright: the frame is drawn at its own (landscape) size into the
     * smooth-scaling buffer and the last pass turns it into the surface. [viewW] and [viewH] are then the size of the frame, not of the view.
     * 0 = the frame has the shape of the surface. Set before the first [setSize].
     */
    @Volatile var turn = 0

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var glVersion = 2
    /** 12.2.0 beta 80: the GPU's own timer for the draws of this layer (GpuTimer). */
    private val gpuTimer = GpuTimer()
    private var depthOk = false

    private var program = 0
    private var programKey: String? = null
    private var uniforms: List<GlUniform> = emptyList()

    private var meshIds = IntArray(0)
    /** Buffers of the streamed tiles on the GPU, by tile. At most TILE_UPLOADS_PER_FRAME new ones per frame, so a big set arrives over a few frames instead of in one hitch. */
    private val tileGpu = java.util.IdentityHashMap<TileSets.Tile<GlMesh>, IntArray>()
    private var tilesVersion = -1
    /** 12.3.0 beta 15: buffers of a replaced tile, by tile id, drawn until the new ones are on the GPU. */
    private val tileOld = HashMap<String, Pair<TileSets.Tile<GlMesh>, IntArray>>()
    private var tilesPending = false
    private var meshOwner: GlMesh? = null
    private var meshKey: String? = null
    private var lastBufW = 0
    private var lastBufH = 0
    private var missingWarned = false
    private var depthWarned = false

    /** Uniform values already on the GPU for the current program: unchanged arrays are not uploaded again. */
    /** Attribute locations of the current program by name (looked up once, not on every draw). Cleared when the program changes. */
    private val attribLocs = HashMap<String, Int>()
    private val enabledLocs = ArrayList<Int>()
    private val dividedLocs = ArrayList<Int>()
    /** One reusable buffer for mesh uploads and reusable arrays for the built-in uniforms that change every frame. */
    private val staging = GlStaging()
    private val timeArr = FloatArray(1)
    private val frameArr = FloatArray(1)
    private val touchArr = FloatArray(3)
    private val tiltArr = FloatArray(3)
    private val audioArr = FloatArray(1)

    /** 12.1.0 alpha 18 (OpenGL ES 3.0 only): the built-ins in one uniform block, and the float texture iData. See GlFeed.kt. */
    private var builtins: GlBuiltinsBlock? = null
    private val dataTex = GlDataTexture(staging)
    private var dataUniform: GlUniform? = null
    private var dataSizeUniform: GlUniform? = null
    private var dataUnitSet = false
    private var dataWarned = false
    /** The switch "GL data feed", read when the program is linked. */
    private var feedOn = false

    /** The shader reads time, touch, tilt or audio, so every frame differs. A static shader is redrawn only when something changed. */
    private var animated = true

    /** An object of the 3D scene is playing a skeletal animation: frames must keep coming although the shader itself does not animate. */
    private var sceneMoving = false
    private var uintOk = false
    private var wideWarned = false
    private var instWarned = false
    private var prevWarned = false
    private val samplersWarned = HashSet<String>()

    /** Images of the layer (textures: { iTex0: ... }), see GlTextureStore.kt. */
    private val texturePool = GlTexturePool { glVersion }

    // the built-in 3D engine (scene: { ... } of the layer): drawn after the shader, into the same framebuffer and depth buffer
    private var scene3d: Scene3dRenderer? = null
    private var sceneSnap: SceneSnapshot? = null
    @Volatile private var sceneFrame: SceneFrame? = null
    private val sceneErrors = ArrayList<String>()

    // host quality: resolution governor + heat, and the debug line
    // 12.1.0 beta 26: read when the layer starts
    private val smoothOn = BetaPrefs.also { it.init(app) }.glSmoothScale
    private val sharpOn = BetaPrefs.glSharpen
    private val rememberOn = BetaPrefs.glRememberLevel
    // 12.1.0 beta 79: every 3D layer asks for 60 fps and is drawn at the scale its plugin asked for (the test switches for both are gone)
    // 12.2.0 beta 36: the Diagnostics switch "Full resolution in PocketLight scenes" draws a scene layer (kb.scene) at 100%: its own scale
    // counts as 1 and the resolution governor, the heat and the quality tier cannot step it down. Layers without a scene are not touched.
    private fun forcedFull(item: OverlayItem.Gl): Boolean = item.scene != null && BetaPrefs.sceneFullRes
    private fun scaleOf(item: OverlayItem.Gl): Float = if (forcedFull(item)) 1f else item.scale
    private var lastShownNs = 0L
    // 12.3.0 beta 57: a SurfaceView shows frames without the main thread, so it can take its vsync on a thread of its own
    private val ownClock = drawTarget !is SurfaceTexture && BetaPrefs.glOwnVsync
    /** The loop passed over an idle stretch: the frames it did not draw then are not missed ones. */
    private var idled = false
    // 12.2.0 beta 30: what the flight recorder (PerfRecorder) takes from each frame. Written and read on the GL thread only.
    /** Idle passes the loop made since the last drawn frame (nothing had changed, so it waited for the script). */
    private var skipRun = 0
    private var recSceneNs = 0L
    private var recCollectNs = 0L
    private var recGroupNs = 0L
    private var recSwapNs = 0L
    private var recDraws = 0
    private var recObjs = 0
    private var recCalls = 0
    private val governor = GlGovernor(if (smoothOn) 0.93f else 0.85f)
    /** 12.1.0 beta 69: moves the quality tier when the resolution has nowhere left to go (or room to spare). */
    private val tierGov = TierGovernor()
    private var levelKey: String? = null
    private var levelPlugin: String? = null
    private var levelLayer: String? = null
    private var levelSaved = 0
    init {
        if (PerfRecorder.env == null) PerfRecorder.env = { PerfEnv.read() }
        GlViewKind.scaling = if (smoothOn) "smooth (fixed surface, smaller frame inside it, " + (if (sharpOn) "stretched with sharpening" else "plain stretch") + ")"
        else "surface resized at each step (setFixedSize)"
        GlViewKind.start = if (rememberOn) "start step remembered per layer" else "start at full resolution"
    }
    @Volatile private var quality = 1f
    private val perfKey = "gl@" + System.identityHashCode(this)
    private var perfStart = 0L
    private var perfDraws = 0
    private var perfNanos = 0L
    private var perfSceneNs = 0L
    private var perfSceneFrames = 0
    private var perfSceneDraws = 0L
    private var perfSceneInst = 0L
    private var perfSceneCalls = 0L
    private var perfSceneObjs = 0L
    private var perfSceneCollectNs = 0L
    private var perfSceneGroupNs = 0L
    private var perfSceneSnapNs = 0L
    /** 12.1.0 beta 11: nanoseconds the last SceneStore.read took (only measured while kb.glDebug or a benchmark is on). */
    private var snapNs = 0L

    // render-to-texture (feedback: true): two framebuffers, the shader reads the other one as iPrev
    private var fbo = IntArray(2)
    private var fboTex = IntArray(2)
    private var fboRb = 0
    private var fbW = 0
    private var fbH = 0
    private var fbDepth = false
    private var fbReady = false
    private var fbCur = 0
    private var blitProg = 0
    private var blitTex = -1
    private var quadBuf: java.nio.FloatBuffer? = null

    // smooth resolution scaling (beta 26): a surface-sized buffer, and the program of the last pass
    private var smFbo = 0
    private var smTex = 0
    private var smRb = 0
    private var smW = 0
    private var smH = 0
    private var smDepth = false
    private var smReady = false
    private var smFailed = false
    private var upProg = 0
    private var upTex = -1
    private var upP = -1
    private var upK = -1
    private var upT = -1

    private val driver: String by lazy {
        Build.FINGERPRINT + "|" + GLES20.glGetString(GLES20.GL_VERSION) + "|" + GLES20.glGetString(GLES20.GL_RENDERER)
    }

    init {
        isDaemon = true
        texturePool.extraKeep = { scene3d?.textureSpecs() ?: emptyList() }
        // 12.2.0 beta 60: the pictures this layer holds on the GPU count against its plugin's memory budget
        texturePool.onBytes = { bytes, cause ->
            val pid = pluginOf()
            if (pid.isNotEmpty()) PluginMemory.set(pid, PluginMemory.TEXTURES, prepared?.item?.id ?: "gl", bytes, cause)
        }
        texturePool.packed = { id, path, bytes -> PackStore.picture(app.filesDir, id, path, bytes) }
    }

    fun setSize(w: Int, h: Int) {
        // beta 32: with a turn the view is upright and the frame is landscape
        if (turn != 0) {
            viewW = h
            viewH = w
        } else {
            viewW = w
            viewH = h
        }
    }

    fun setItem(item: OverlayItem.Gl, d: Float) {
        density = d
        if (prepared?.item === item) return
        val fl = HashMap<String, FloatArray>()
        for ((k, v) in item.uniforms) GlSupport.toFloats(v)?.let { fl[k] = it }
        prepared = GlPrepared(item, fl)
        LockSupport.unpark(this)
    }

    // 12.1.0 beta 25: counted down when the EGL surface made from the window's Surface is gone (or the thread has ended)
    private val surfaceGone = java.util.concurrent.CountDownLatch(1)

    /**
     * 12.1.0 beta 25: for a SurfaceView. The Surface must not be used once surfaceDestroyed() returns, but nothing else has to be finished by then:
     * the thread lets go of the window surface first, and deleting textures, meshes and the context goes on in the background. The report of a
     * closed game showed the main thread waiting about 300 ms in join() for exactly that clean-up. If the thread cannot work without the window
     * surface (a driver without surfaceless contexts) it lets go of it at the end, as before.
     */
    fun shutdownSurface() {
        alive = false
        GlSupport.perfLines.remove(perfKey)
        LockSupport.unpark(this)
        try {
            surfaceGone.await(800, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            // the stop goes on anyway
        }
    }

    fun shutdown() {
        alive = false
        GlSupport.perfLines.remove(perfKey)
        LockSupport.unpark(this)
        try {
            join(800)
        } catch (e: InterruptedException) {
            // остановка всё равно идёт
        }
    }

    // 12.1.0 alpha 28: bit 1 = the thread has let go of the EGL surface, bit 2 = the view has given the SurfaceTexture to the thread
    private val stRelease = java.util.concurrent.atomic.AtomicInteger(0)
    private val asked = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * 12.1.0 alpha 28: stops the thread without waiting for it (shutdown() made the main thread wait in join for up to 800 ms; a report
     * showed about 200 ms every time a game or panel closed). The view answers false from onSurfaceTextureDestroyed, which leaves the
     * SurfaceTexture to us, and the thread releases it after it has destroyed the EGL surface made from it.
     */
    fun shutdownAsync() {
        alive = false
        GlSupport.perfLines.remove(perfKey)
        LockSupport.unpark(this)
        if (asked.compareAndSet(false, true)) markRelease(2)
    }

    private fun markRelease(bit: Int) {
        if (stRelease.addAndGet(bit) == 3) {
            try {
                (drawTarget as? SurfaceTexture)?.release()
            } catch (t: Throwable) {
                Log.w(GlSupport.TAG, "surface texture release", t)
            }
        }
    }

    override fun run() {
        GlThreadPriority.apply()
        try {
            GlSupport.lite = PartGuard.isLight(app, PartGuard.GL)
            if (!initEgl()) {
                prepared?.item?.let { GlSupport.fail(it.frag, "GL: could not create an OpenGL ES context") }
                if (alive) GlSupport.partFailed(app, "could not create an OpenGL ES context")
                return
            }
            gpuTimer.init(glVersion)
            loop()
        } catch (t: Throwable) {
            Log.w(GlSupport.TAG, "gl thread failed", t)
            prepared?.item?.let { GlSupport.fail(it.frag, "GL: " + (t.message ?: t.javaClass.simpleName)) }
            if (alive) GlSupport.partFailed(app, "drawing thread failed: " + (t.message ?: t.javaClass.simpleName))
        } finally {
            releaseEgl()
            surfaceGone.countDown()
            markRelease(1)
        }
    }

    private fun chooseConfig(depth: Int, renderable: Int): EGLConfig? {
        val attrs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, renderable,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, depth,
            EGL14.EGL_NONE
        )
        val cfgs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attrs, 0, cfgs, 0, 1, n, 0) || n[0] < 1) return null
        return cfgs[0]
    }

    /** Пробует версию GL (3 или 2) с буфером глубины, потом без него. Нашёл — запоминает контекст и возвращает конфиг. */
    private fun tryContext(version: Int, renderable: Int): EGLConfig? {
        for (d in intArrayOf(16, 0)) {
            val cfg = chooseConfig(d, renderable) ?: continue
            val ctx = EGL14.eglCreateContext(display, cfg, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, version, EGL14.EGL_NONE), 0)
            if (ctx != EGL14.EGL_NO_CONTEXT) {
                context = ctx
                glVersion = version
                depthOk = d > 0
                return cfg
            }
        }
        return null
    }

    private fun initEgl(): Boolean {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return false
        val ver = IntArray(2)
        if (!EGL14.eglInitialize(display, ver, 0, ver, 1)) return false
        // сначала ES 3.0 (конфиг с битом ES3), иначе ES 2.0
        val cfg = tryContext(3, EGLExt.EGL_OPENGL_ES3_BIT_KHR) ?: tryContext(2, EGL14.EGL_OPENGL_ES2_BIT) ?: return false
        surface = EGL14.eglCreateWindowSurface(display, cfg, drawTarget, intArrayOf(EGL14.EGL_NONE), 0)
        if (surface == EGL14.EGL_NO_SURFACE) return false
        if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return false
        uintOk = glVersion >= 3 || (GLES20.glGetString(GLES20.GL_EXTENSIONS) ?: "").contains("GL_OES_element_index_uint")
        // GL_DITHER is on by default; the surface is 8 bits per channel, where it only costs time
        GLES20.glDisable(GLES20.GL_DITHER)
        return true
    }

    private fun dropWindowSurface() {
        if (drawTarget !is android.view.Surface) return
        try {
            if (display != EGL14.EGL_NO_DISPLAY && surface != EGL14.EGL_NO_SURFACE && context != EGL14.EGL_NO_CONTEXT &&
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, context)
            ) {
                EGL14.eglDestroySurface(display, surface)
                surface = EGL14.EGL_NO_SURFACE
                surfaceGone.countDown()
            }
        } catch (t: Throwable) {
            Log.w(GlSupport.TAG, "egl surface release", t)
        }
    }

    private fun releaseEgl() {
        dropWindowSurface()
        gpuTimer.release()
        tileGpu.clear()
        tileOld.clear()
        tilesVersion = -1
        scene3d?.release()
        scene3d = null
        sceneSnap = null
        texturePool.release()
        builtins = null
        dataTex.release()
        try {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
        } catch (t: Throwable) {
            Log.w(GlSupport.TAG, "egl release", t)
        }
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
        surface = EGL14.EGL_NO_SURFACE
    }

    private fun loop() {
        val t0 = SystemClock.elapsedRealtimeNanos()
        var n = 0
        var lastPrepared: GlPrepared? = null
        var lastLive = -1
        var lastW = 0
        var lastH = 0
        var wasPaused = true
        while (alive) {
            val p = prepared
            if (paused || p == null || viewW <= 0 || viewH <= 0) {
                wasPaused = true
                lastShownNs = 0L
                skipRun = 0
                due = 0L
                LockSupport.parkNanos(30_000_000L)
                continue
            }
            if (rememberOn) rememberLevel(p.item)
            val live = GlSupport.liveVersion
            val changed = wasPaused || p !== lastPrepared || live != lastLive || viewW != lastW || viewH != lastH
            if (!changed && !animated && !sceneMoving && !tilesPending && !ScreenGrab.pending()) {
                // nothing moved and the shader does not animate: the last frame stays on the screen
                GlSupport.recordSkip()
                // 12.2.0 beta 30: lastShownNs stays. The old code reset it here, which dropped the frame after every idle pass from the 3D frame
                // stats. The next frame's gap now says how long the scene stood still, and skipRun says how many passes that was.
                skipRun++
                idled = true
                LockSupport.parkNanos(16_000_000L)
                continue
            }
            wasPaused = false
            lastPrepared = p
            lastLive = live
            lastW = viewW
            lastH = viewH
            recSceneNs = 0L; recCollectNs = 0L; recGroupNs = 0L; recSwapNs = 0L; recDraws = 0; recObjs = 0; recCalls = 0
            snapNs = 0L
            val startNs = System.nanoTime()
            val cpuStartNs = android.os.Debug.threadCpuTimeNanos()   // 12.2.0 beta 81: the CPU time this thread itself uses for the frame
            val t = ((SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000_000.0 % 3600.0).toFloat()
            gpuTimer.begin()
            val drawn = draw(p, t, n++)
            gpuTimer.end()   // a draw that left early leaves its query open; end() does nothing when it is already closed
            if (!drawn) break
            val cost = System.nanoTime() - startNs
            val cpuNs = android.os.Debug.threadCpuTimeNanos() - cpuStartNs
            GlSupport.recordDraw(cost)
            val shown = startNs + cost
            val gapNs = if (lastShownNs != 0L) shown - lastShownNs else 0L
            val idlePasses = skipRun
            skipRun = 0
            val layerId = p.item.id ?: "gl"
            if (gapNs > 0L) GlPlayStats.frame(layerId, (quality * 100).roundToInt(), (scaleOf(p.item) * 100).roundToInt(), gapNs, cost, idlePasses)
            if (PerfRecorder.on) {
                PerfRecorder.frame(
                    layerId, gapNs, cost, recSceneNs, recCollectNs, recGroupNs, snapNs, recSwapNs, recDraws, recObjs, recCalls, idlePasses,
                    (scaleOf(p.item) * quality * 100).roundToInt(), GlThermal.status, GlTier.current.id, GameHost.attached, cpuNs
                )
            }
            lastShownNs = shown
            GlPacing.frame(!changed, ownClock, effectiveFps(p.item))
            if (FrameCost.on) FrameCost.gl(cost)
            govern(p.item, cost)
            pace(effectiveFps(p.item))
        }
    }

    /** The vsync time (ns) at which the next frame is due, see pace(). 0: start again from now. */
    private var due = 0L

    /**
     * Waits for the next frame on the display's vsync instead of sleeping, so the TextureView gets each frame in time for the next UI
     * frame. The due time moves by one frame interval per frame: 24 fps on a 60 Hz display alternates 2 and 3 display frames instead of
     * rounding to 20 or 30. A late frame is drawn on the very next vsync, but lost time is not caught up.
     */
    private fun pace(fps: Int) {
        val target = 1_000_000_000L / max(1, fps)
        val now = System.nanoTime()
        val clock = GlVsync.clock(ownClock)
        val steady = due != 0L && !idled
        idled = false
        due = if (due == 0L) now + target else due + target
        if (due < now - target) {
            if (steady) GlPacing.missed((now - due) / clock.periodNs)
            due = now
        }
        val half = clock.periodNs / 2
        while (alive && !paused) {
            val v = clock.await(80L)
            if (v == 0L) {
                // no vsync (clock thread stuck, display off): a plain timed wait, so the layer never stalls
                GlPacing.timeout()
                val left = due - System.nanoTime()
                if (left > 0L) LockSupport.parkNanos(left)
                return
            }
            if (v >= due - half) {
                GlPacing.woke(System.nanoTime() - v)
                if (steady) GlPacing.missed((v - due + half) / clock.periodNs)
                return
            }
        }
    }

    /** The mod's fps, lowered by the heat of the phone (unless the layer set autoQuality: false). */
    private fun effectiveFps(item: OverlayItem.Gl): Int {
        // beta 79: the fps field of a layer does not slow drawing. 12.3.0 beta 57: the Diagnostics setting decides; on "game" a game may ask with kb.frameRate
        val asked = when (BetaPrefs.glFrameRate) {
            "30" -> 30
            "60" -> 60
            else -> GlSupport.gameFps[item.pluginId.orEmpty()] ?: 60
        }
        return if (item.auto) min(min(asked, GlThermal.fpsCap()), GlTier.current.fpsCap) else asked   // beta 69: the tier has a frame-rate ceiling too
    }

    /**
     * 12.2.0 beta 21: the frame rate the two governors (resolution and quality tier) judge the frame cost against. The layer is still drawn
     * at [effectiveFps] (60 unless the heat or the tier asks for less), but a plugin that set a lower fps (30 when it sets none) gets the
     * longer budget of that fps, so a game that runs steadily at 30 to 40 fps is not stepped down for missing 60. A plugin with fps = 60
     * keeps the 16.7 ms budget.
     */
    private fun budgetFps(item: OverlayItem.Gl): Int = min(effectiveFps(item), item.fps.coerceIn(1, 60))

    /** 12.1.0 beta 26: a layer that starts (or a different one) takes the step it last settled on, not full resolution. */
    private fun rememberLevel(item: OverlayItem.Gl) {
        // compared without building a string, because this runs on every pass of the drawing loop
        if (item.pluginId == levelPlugin && item.id == levelLayer) return
        levelPlugin = item.pluginId
        levelLayer = item.id
        val key = item.pluginId + "/" + (item.id ?: "gl")
        levelKey = key
        GlTierStore.ensure(app)   // beta 69: the quality tier is read again whenever a layer starts
        tierGov.reset()
        levelSaved = GlLevelStore.load(app, key)
        governor.restore(levelSaved)
        if (item.auto) {
            val grain = if (smoothOn) 50f else 20f
            quality = ((governor.factor * grain).roundToInt() / grain).coerceIn(0.1f, 1f)
        }
        if (forcedFull(item)) quality = 1f
        GlViewKind.start = "started at step $levelSaved (x" + String.format(java.util.Locale.US, "%.2f", quality) + ")"
    }

    /** After every frame: update the resolution factor from the frame cost and the heat, and refresh the debug line. */
    private fun govern(item: OverlayItem.Gl, costNanos: Long) {
        if (item.auto) {
            GlThermal.poll(app)
            governor.frame(costNanos / 1_000_000.0, 1000.0 / budgetFps(item), item.minScale)
            val grain = if (smoothOn) 50f else 20f
            quality = ((governor.factor * GlThermal.scaleFactor() * grain).roundToInt() / grain).coerceIn(0.1f, 1f)
            // beta 26: a step that has held for four seconds or so is remembered for the next start of this layer
            if (rememberOn && governor.stableFrames >= 240 && governor.currentLevel != levelSaved) {
                levelSaved = governor.currentLevel
                levelKey?.let { GlLevelStore.save(app, it, levelSaved) }
            }
        } else {
            quality = 1f
        }
        if (GlSupport.lite) quality = min(quality, 0.5f)
        // 12.1.0 beta 69: the quality tier. Its resolution ceiling applies to layers that scale themselves; when the resolution is at its lowest
        // step and frames are still too long the tier goes one step down, and after a long calm run at full resolution one step up.
        if (item.auto) {
            quality = min(quality, GlTier.current.maxScale)
            // beta 36: with full resolution forced, stepping the resolution down is not possible, so the tier is left where it is
            if (GlTier.auto && !forcedFull(item)) {
                val moved = tierGov.frame(costNanos / 1_000_000.0, 1000.0 / budgetFps(item), governor.atFloor, governor.atFull)
                if (moved != 0) {
                    val why = if (moved < 0) "the resolution was at its lowest step and frames stayed over budget" else "frames stayed well under budget at full resolution"
                    GlTier.move(moved, why)?.let { GlTierStore.keep(app, it) }
                }
            }
        }
        if (forcedFull(item)) quality = 1f
        if (FrameCost.on) FrameCost.glScale(scaleOf(item) * quality)
        if (!GlSupport.perfVisible.value) return
        perfDraws++
        perfNanos += costNanos
        val now = SystemClock.elapsedRealtime()
        if (perfStart == 0L) perfStart = now
        if (now - perfStart < 500L) return
        val sec = (now - perfStart) / 1000.0
        val err = GlSupport.error(item.frag)?.let { "  ERR " + it.take(80).replace('\n', ' ') } ?: ""
        // 12.1.0 beta 8: scene ms, draw calls (and instanced ones), GL calls of the object paths and objects per frame, plugin call time per second
        val sf = perfSceneFrames
        val sceneText = if (sf > 0) String.format(
            java.util.Locale.US, "  | scene %.1f ms (collect %.1f, groups %.1f)  snapshot %.1f ms  draws %d (inst %d)  gl calls %d  objs %d",
            perfSceneNs / 1e6 / sf, perfSceneCollectNs / 1e6 / sf, perfSceneGroupNs / 1e6 / sf, perfSceneSnapNs / 1e6 / sf, perfSceneDraws / sf, perfSceneInst / sf, perfSceneCalls / sf, perfSceneObjs / sf
        ) else ""
        val sMs = GlSupport.statScriptMs.getAndSet(0L)
        val sCalls = GlSupport.statScriptCalls.getAndSet(0L)
        val scriptText = if (sCalls > 0L) String.format(java.util.Locale.US, "  | script %.0f ms/s in %.0f calls/s", sMs / sec, sCalls / sec) else ""
        GlSupport.perfLines[perfKey] = (item.id ?: "gl") + ": " +
            String.format(java.util.Locale.US, "%.0f fps  %.1f ms  x%.2f  heat %d", perfDraws / sec, perfNanos / 1e6 / perfDraws, scaleOf(item) * quality, GlThermal.status) + sceneText + scriptText + err
        perfSceneNs = 0L
        perfSceneFrames = 0
        perfSceneDraws = 0L
        perfSceneInst = 0L
        perfSceneCalls = 0L
        perfSceneObjs = 0L
        perfSceneCollectNs = 0L
        perfSceneGroupNs = 0L
        perfSceneSnapNs = 0L
        GlSupport.perfTick.intValue++
        perfStart = now
        perfDraws = 0
        perfNanos = 0L
    }

    private fun compile(type: Int, src: String, errKey: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            val kind = if (type == GLES20.GL_VERTEX_SHADER) "vertex" else "fragment"
            GlSupport.fail(errKey, kind + ": " + GLES20.glGetShaderInfoLog(s).trim())
            GLES20.glDeleteShader(s)
            return 0
        }
        return s
    }

    private fun ensureProgram(item: OverlayItem.Gl): Boolean {
        val key = item.frag + "\u0000" + item.vert
        if (key == programKey) return program != 0
        // 12.1.0 beta 31: the time to build (or load from the disk cache) the program goes into the report
        return ShaderTimes.time("GL layer") { buildProgram(item) }
    }

    private fun buildProgram(item: OverlayItem.Gl): Boolean {
        val key = item.frag + "\u0000" + item.vert
        if (key == programKey) return program != 0
        programKey = key
        attribLocs.clear()
        builtins?.release()
        builtins = null
        dataUniform = null
        dataSizeUniform = null
        dataUnitSet = false
        if (program != 0) {
            GLES20.glDeleteProgram(program)
            program = 0
        }
        val es3 = item.frag.trimStart().startsWith("#version 300 es")
        if (es3 && glVersion < 3) {
            GlSupport.fail(item.frag, "GL: this device needs OpenGL ES 3.0 for #version 300 es")
            return false
        }
        // В GLSL ES 1.00 фрагментному шейдеру обязательна точность: добавляем, если мод забыл
        val fragSrc = if (!es3 && !item.frag.contains("precision")) "precision mediump float;\n" + item.frag else item.frag
        val vertSrc = if (item.vert.isNotBlank()) item.vert else if (es3) VERT3 else VERT2
        val cacheKey = GlProgramCache.key(driver, vertSrc, fragSrc)
        var p = if (glVersion >= 3) GlBinary.load(app.cacheDir, cacheKey, "GL layer") else 0
        if (p == 0) {
            val vs = compile(GLES20.GL_VERTEX_SHADER, vertSrc, item.frag)
            if (vs == 0) return false
            val fs = compile(GLES20.GL_FRAGMENT_SHADER, fragSrc, item.frag)
            if (fs == 0) {
                GLES20.glDeleteShader(vs)
                return false
            }
            p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, vs)
            GLES20.glAttachShader(p, fs)
            // PROGRAM_BINARY_RETRIEVABLE_HINT: ask the driver to keep the binary so it can be saved to disk
            if (glVersion >= 3) GlBinary.keep(p)
            GLES20.glLinkProgram(p)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) {
                GlSupport.fail(item.frag, "link: " + GLES20.glGetProgramInfoLog(p).trim())
                GLES20.glDeleteProgram(p)
                return false
            }
            ShaderTimes.from("GL layer", ShaderTimes.COMPILED)
            if (glVersion >= 3) GlBinary.save(app.cacheDir, cacheKey, p)
        }
        program = p
        GlSupport.clear(item.frag)
        val cnt = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_ACTIVE_UNIFORMS, cnt, 0)
        val list = ArrayList<GlUniform>()
        val size = IntArray(1)
        val type = IntArray(1)
        for (i in 0 until cnt[0]) {
            val raw = GLES20.glGetActiveUniform(p, i, size, 0, type, 0)
            val name = raw.removeSuffix("[0]")
            val loc = GLES20.glGetUniformLocation(p, name)
            if (loc >= 0) list.add(GlUniform(name, loc, type[0], size[0]))
        }
        uniforms = list
        feedOn = glVersion >= 3 && BetaPrefs.glDataFeed
        dataUniform = list.firstOrNull { it.kind == K_DATA }
        dataSizeUniform = list.firstOrNull { it.kind == K_DATASIZE }
        if (feedOn) {
            val found = GlBuiltinsBlock.find(p)
            if (found != null) {
                builtins = found
                for (w in found.warnings) GlSupport.fail(item.frag, "GL: $w")
            }
        }
        animated = item.feedback || list.any { it.name in DYNAMIC_UNIFORMS } || (builtins?.block?.hasDynamic() == true)
        return true
    }

    // ------------------------------------------------------------ render-to-texture

    private fun freeFbo() {
        if (fbReady) {
            GLES20.glDeleteFramebuffers(2, fbo, 0)
            GLES20.glDeleteTextures(2, fboTex, 0)
            if (fboRb != 0) GLES20.glDeleteRenderbuffers(1, intArrayOf(fboRb), 0)
        }
        fbReady = false
        fboRb = 0
    }

    /** Two RGBA framebuffers of the current size (and one shared depth buffer). false: this device refused them, the layer draws directly. */
    private fun ensureFbo(w: Int, h: Int, depth: Boolean, item: OverlayItem.Gl): Boolean {
        if (fbReady && w == fbW && h == fbH && depth == fbDepth) return true
        freeFbo()
        val tex = IntArray(2)
        val fb = IntArray(2)
        GLES20.glGenTextures(2, tex, 0)
        GLES20.glGenFramebuffers(2, fb, 0)
        var rb = 0
        if (depth) {
            val r = IntArray(1)
            GLES20.glGenRenderbuffers(1, r, 0)
            rb = r[0]
            GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, rb)
            GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, GLES20.GL_DEPTH_COMPONENT16, w, h)
        }
        var good = true
        for (i in 0..1) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[i])
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb[i])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex[i], 0)
            if (rb != 0) GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT, GLES20.GL_RENDERBUFFER, rb)
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) good = false
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, 0)
        fbo = fb
        fboTex = tex
        fboRb = rb
        fbW = w
        fbH = h
        fbDepth = depth
        fbCur = 0
        fbReady = true
        if (!good) {
            freeFbo()
            GlSupport.fail(item.frag, "GL: this device could not create framebuffers for feedback: true")
            return false
        }
        return true
    }

    private fun ensureBlit(item: OverlayItem.Gl): Boolean {
        if (blitProg != 0) return true
        val es3 = glVersion >= 3
        val vsrc = if (es3) VERT3 else VERT2
        val fsrc = if (es3) {
            "#version 300 es\nprecision mediump float;\nin vec2 vUv;\nuniform sampler2D uTex;\nout vec4 o;\nvoid main() { o = texture(uTex, vUv); }\n"
        } else {
            "precision mediump float;\nvarying vec2 vUv;\nuniform sampler2D uTex;\nvoid main() { gl_FragColor = texture2D(uTex, vUv); }\n"
        }
        val vs = compile(GLES20.GL_VERTEX_SHADER, vsrc, item.frag)
        val fs = if (vs != 0) compile(GLES20.GL_FRAGMENT_SHADER, fsrc, item.frag) else 0
        if (vs == 0 || fs == 0) return false
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            GLES20.glDeleteProgram(p)
            return false
        }
        blitProg = p
        blitTex = GLES20.glGetUniformLocation(p, "uTex")
        return true
    }

    /** Copies the finished frame (a texture) to the screen surface. */
    private fun blit(w: Int, h: Int, tex: Int, item: OverlayItem.Gl) {
        if (!ensureBlit(item)) return
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(blitProg)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glUniform1i(blitTex, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        val q = quadBuf ?: floatBuf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).also { quadBuf = it }
        val loc = GLES20.glGetAttribLocation(blitProg, "aPos")
        if (loc >= 0) {
            GLES20.glEnableVertexAttribArray(loc)
            GLES20.glVertexAttribPointer(loc, 2, GLES20.GL_FLOAT, false, 0, q)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(loc)
        }
    }

    // ------------------------------------------------------------ smooth resolution scaling (beta 26)

    private fun freeSmoothFbo() {
        if (smReady) {
            GLES20.glDeleteFramebuffers(1, intArrayOf(smFbo), 0)
            GLES20.glDeleteTextures(1, intArrayOf(smTex), 0)
            if (smRb != 0) GLES20.glDeleteRenderbuffers(1, intArrayOf(smRb), 0)
        }
        smReady = false
        smRb = 0
    }

    /**
     * 12.1.0 beta 26: the buffer that smooth scaling draws into: the size of the whole surface, one colour texture and a depth buffer. A frame at a
     * lower resolution fills only the corner of it (viewport), so the resolution can change in small steps without resizing the surface.
     * false: this device refused it, the layer then draws as before.
     */
    private fun ensureSmoothFbo(w: Int, h: Int, depth: Boolean, item: OverlayItem.Gl): Boolean {
        if (smFailed) return false
        if (smReady && w == smW && h == smH && depth == smDepth) return true
        freeSmoothFbo()
        val tex = IntArray(1)
        val fb = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        GLES20.glGenFramebuffers(1, fb, 0)
        var rb = 0
        if (depth) {
            val r = IntArray(1)
            GLES20.glGenRenderbuffers(1, r, 0)
            rb = r[0]
            GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, rb)
            GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, if (glVersion >= 3) GLES30.GL_DEPTH_COMPONENT24 else GLES20.GL_DEPTH_COMPONENT16, w, h)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex[0], 0)
        if (rb != 0) GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT, GLES20.GL_RENDERBUFFER, rb)
        val good = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, 0)
        smFbo = fb[0]
        smTex = tex[0]
        smRb = rb
        smW = w
        smH = h
        smDepth = depth
        smReady = true
        if (!good) {
            freeSmoothFbo()
            smFailed = true
            GlSupport.fail(item.frag, "GL: this device could not create the buffer for smooth resolution scaling, the layer scales as before")
            return false
        }
        return true
    }

    private fun ensureUpscale(item: OverlayItem.Gl): Boolean {
        if (upProg != 0) return true
        if (smFailed) return false
        val es3 = glVersion >= 3
        val vsrc = if (es3) VERT3 else VERT2
        val fsrc = if (es3) UPSCALE3 else UPSCALE2
        val vs = compile(GLES20.GL_VERTEX_SHADER, vsrc, item.frag)
        val fs = if (vs != 0) compile(GLES20.GL_FRAGMENT_SHADER, fsrc, item.frag) else 0
        if (vs == 0 || fs == 0) {
            smFailed = true
            return false
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            GLES20.glDeleteProgram(p)
            smFailed = true
            return false
        }
        upProg = p
        upTex = GLES20.glGetUniformLocation(p, "uTex")
        upP = GLES20.glGetUniformLocation(p, "uP")
        upK = GLES20.glGetUniformLocation(p, "uK")
        upT = GLES20.glGetUniformLocation(p, "uT")
        return true
    }

    /** The last pass of smooth scaling: the corner of the buffer that the frame filled (rw x rh of tw x th) is stretched over the whole surface (sw x sh), sharpened when asked. */
    private fun upscale(sw: Int, sh: Int, rw: Int, rh: Int, tw: Int, th: Int, turned: Int = 0) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, sw, sh)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(upProg)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, smTex)
        GLES20.glUniform1i(upTex, 0)
        GLES20.glUniform4f(upP, rw.toFloat() / tw, rh.toFloat() / th, 1f / tw, 1f / th)
        // the unsharp mask only makes sense when the frame is stretched up: at (almost) 1:1 it costs 4 extra reads per pixel for nothing
        val stretch = (if (turned != 0) sh else sw).toFloat() / max(1, rw)
        GLES20.glUniform1f(upK, if (sharpOn) SHARPNESS * ((stretch - 1f) / 0.25f).coerceIn(0f, 1f) else 0f)
        GLES20.glUniform1f(upT, turned.toFloat())
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        val q = quadBuf ?: floatBuf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).also { quadBuf = it }
        val loc = GLES20.glGetAttribLocation(upProg, "aPos")
        if (loc >= 0) {
            GLES20.glEnableVertexAttribArray(loc)
            GLES20.glVertexAttribPointer(loc, 2, GLES20.GL_FLOAT, false, 0, q)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(loc)
        }
    }

    private fun intBuf(a: IntArray) = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer().also {
        it.put(a)
        it.position(0)
    }

    private fun floatBuf(a: FloatArray) = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().also {
        it.put(a)
        it.position(0)
    }

    private fun shortBuf(a: ShortArray) = ByteBuffer.allocateDirect(a.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().also {
        it.put(a)
        it.position(0)
    }

    /** 12.1.0: data goes through one reusable buffer (GlStaging). Switch off (Diagnostics → Performance) = the old per-upload buffers. */
    private fun createBuffers(m: GlMesh): IntArray {
        if (!BetaPrefs.glFeed) return createBuffersLegacy(m)
        val n = m.attribs.size + if (m.indices != null) 1 else 0
        val ids = IntArray(n)
        GLES20.glGenBuffers(n, ids, 0)
        var i = 0
        for (a in m.attribs.values) {
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[i])
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, a.data.size * 4, staging.floats(a.data), GLES20.GL_DYNAMIC_DRAW)
            i++
        }
        val idx = m.indices
        if (idx != null) {
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ids[i])
            if (m.wide) {
                GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, idx.size * 4, staging.ints(idx), GLES20.GL_DYNAMIC_DRAW)
            } else {
                GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, idx.size * 2, staging.shorts(idx), GLES20.GL_DYNAMIC_DRAW)
            }
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        return ids
    }

    /**
     * A mesh that has the same layout as the one on the GPU (same attribute names, order and lengths, same kind of indices) is sent
     * with glBufferSubData, and only the parts whose numbers changed. Returns false when the layout differs: the caller then
     * makes new buffers.
     */
    private fun patchMesh(old: GlMesh, m: GlMesh): Boolean {
        if (old.attribs.size != m.attribs.size || (old.indices == null) != (m.indices == null) || old.wide != m.wide) return false
        val oldIdx = old.indices
        val newIdx = m.indices
        if (oldIdx != null && newIdx != null && oldIdx.size != newIdx.size) return false
        if (meshIds.size != m.attribs.size + (if (newIdx != null) 1 else 0)) return false
        val a = old.attribs.entries.iterator()
        val b = m.attribs.entries.iterator()
        while (a.hasNext() && b.hasNext()) {
            val x = a.next()
            val y = b.next()
            if (x.key != y.key || x.value.data.size != y.value.data.size) return false
        }
        var i = 0
        val a2 = old.attribs.values.iterator()
        val b2 = m.attribs.values.iterator()
        while (a2.hasNext() && b2.hasNext()) {
            val x = a2.next()
            val y = b2.next()
            if (!x.data.contentEquals(y.data)) {
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, meshIds[i])
                GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, 0, y.data.size * 4, staging.floats(y.data))
            }
            i++
        }
        if (oldIdx != null && newIdx != null && !oldIdx.contentEquals(newIdx)) {
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, meshIds[i])
            if (m.wide) GLES20.glBufferSubData(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0, newIdx.size * 4, staging.ints(newIdx))
            else GLES20.glBufferSubData(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0, newIdx.size * 2, staging.shorts(newIdx))
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        return true
    }

    private fun createBuffersLegacy(m: GlMesh): IntArray {
        val n = m.attribs.size + if (m.indices != null) 1 else 0
        val ids = IntArray(n)
        GLES20.glGenBuffers(n, ids, 0)
        var i = 0
        for (a in m.attribs.values) {
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[i])
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, a.data.size * 4, floatBuf(a.data), GLES20.GL_DYNAMIC_DRAW)
            i++
        }
        if (m.indices != null) {
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ids[i])
            if (m.wide) {
                GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, m.indices.size * 4, intBuf(m.indices), GLES20.GL_DYNAMIC_DRAW)
            } else {
                val sh = ShortArray(m.indices.size) { k -> m.indices[k].toShort() }
                GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, sh.size * 2, shortBuf(sh), GLES20.GL_DYNAMIC_DRAW)
            }
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        return ids
    }

    private fun uploadMesh(m: GlMesh) {
        val old = meshOwner
        if (BetaPrefs.glFeed && old != null && meshIds.isNotEmpty() && patchMesh(old, m)) {
            meshOwner = m
            meshKey = m.key
            return
        }
        if (meshIds.isNotEmpty()) GLES20.glDeleteBuffers(meshIds.size, meshIds, 0)
        meshIds = createBuffers(m)
        meshOwner = m
        meshKey = m.key
    }

    private fun setFloats(un: GlUniform, f: FloatArray) {
        val n = un.size
        when (un.type) {
            GLES20.GL_FLOAT -> if (f.isNotEmpty()) GLES20.glUniform1fv(un.loc, minOf(n, f.size), f, 0)
            GLES20.GL_FLOAT_VEC2 -> if (f.size >= 2) GLES20.glUniform2fv(un.loc, minOf(n, f.size / 2), f, 0)
            GLES20.GL_FLOAT_VEC3 -> if (f.size >= 3) GLES20.glUniform3fv(un.loc, minOf(n, f.size / 3), f, 0)
            GLES20.GL_FLOAT_VEC4 -> if (f.size >= 4) GLES20.glUniform4fv(un.loc, minOf(n, f.size / 4), f, 0)
            GLES20.GL_FLOAT_MAT2 -> if (f.size >= 4) GLES20.glUniformMatrix2fv(un.loc, minOf(n, f.size / 4), false, f, 0)
            GLES20.GL_FLOAT_MAT3 -> if (f.size >= 9) GLES20.glUniformMatrix3fv(un.loc, minOf(n, f.size / 9), false, f, 0)
            GLES20.GL_FLOAT_MAT4 -> if (f.size >= 16) GLES20.glUniformMatrix4fv(un.loc, minOf(n, f.size / 16), false, f, 0)
            GLES20.GL_INT, GLES20.GL_BOOL -> if (f.isNotEmpty()) {
                val iv = IntArray(minOf(n, f.size)) { f[it].toInt() }
                GLES20.glUniform1iv(un.loc, iv.size, iv, 0)
            }
        }
    }

    /** Uploads only when the values differ from what this program already has (the arrays are never changed in place). */
    private fun setCached(un: GlUniform, f: FloatArray) {
        val prev = un.sent
        if (prev != null && (prev === f || prev.contentEquals(f))) return
        setFloats(un, f)
        un.sent = f
    }

    private fun setCached1(un: GlUniform, a: Float) {
        val prev = un.sent
        if (prev != null && prev.size == 1 && prev[0] == a) return
        val f = floatArrayOf(a)
        setFloats(un, f)
        un.sent = f
    }

    private fun setCached3(un: GlUniform, a: Float, b: Float, c: Float) {
        val prev = un.sent
        if (prev != null && prev.size == 3 && prev[0] == a && prev[1] == b && prev[2] == c) return
        val f = floatArrayOf(a, b, c)
        setFloats(un, f)
        un.sent = f
    }

    /** The finger in buffer pixels, origin at the layer's top-left corner, and 1 while it is down: into [touchArr]. */
    private fun fillTouch(item: OverlayItem.Gl, dens: Float, ratio: Float) {
        val down = ModFx.pointerCount > 0
        touchArr[0] = (ModFx.lastX * dens - item.x * dens) * ratio
        touchArr[1] = (ModFx.lastY * dens - item.y * dens) * ratio
        touchArr[2] = if (down) 1f else 0f
    }

    /** The built-ins that the shader took into the KbBuiltins block go to the GPU in one call. The ones it declared as plain uniforms are set below, as before. */
    private fun feedBuiltins(item: OverlayItem.Gl, b: GlBuiltinsBlock, w: Int, h: Int, t: Float, frame: Int, dens: Float, ratio: Float) {
        val d = b.block
        d.put(GlFeed.M_TIME, t)
        d.put(GlFeed.M_FRAME, frame.toFloat())
        d.put(GlFeed.M_RESOLUTION, w.toFloat(), h.toFloat(), 1f)
        d.put(GlFeed.M_DENSITY, dens)
        if (d.has(GlFeed.M_TOUCH)) {
            fillTouch(item, dens, ratio)
            d.put(GlFeed.M_TOUCH, touchArr[0], touchArr[1], touchArr[2])
        }
        d.put(GlFeed.M_TILT, ModSensors.tiltX, ModSensors.tiltY, ModSensors.tiltZ)
        d.put(GlFeed.M_AUDIO, ModAudio.level)
        b.upload(staging)
    }

    /** iData: the plugin's list of numbers (kb.glUniforms(id, { iData: [...] })) as a float texture on its own unit; iDataSize says how big it is. */
    private fun feedData(p: GlPrepared, du: GlUniform) {
        val item = p.item
        if (!feedOn) {
            if (!dataWarned) {
                dataWarned = true
                GlSupport.fail(item.frag, "GL: the shader reads iData, which needs OpenGL ES 3.0 and Settings → Diagnostics → Performance → \"GL data feed\" on")
            }
            return
        }
        val src = GlSupport.liveFor(item.liveKey)?.get(GlFeed.DATA_NAME) ?: p.floats[GlFeed.DATA_NAME]
        val unit = 1 + GlTextures.MAX_PER_LAYER
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        dataTex.update(src)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        if (dataTex.failed) {
            if (!dataWarned) {
                dataWarned = true
                GlSupport.fail(item.frag, "GL: this device did not accept a float texture for iData")
            }
            return
        }
        if (!dataUnitSet) {
            GLES20.glUniform1i(du.loc, unit)
            dataUnitSet = true
        }
        dataSizeUniform?.let { setCached(it, dataTex.size) }
    }

    private fun setUniforms(p: GlPrepared, w: Int, h: Int, t: Float, frame: Int) {
        val dens = density
        val item = p.item
        val ratio = if (viewW > 0) w.toFloat() / viewW else 1f
        texturePool.sync(item)
        builtins?.let { feedBuiltins(item, it, w, h, t, frame, dens, ratio) }
        dataUniform?.let { feedData(p, it) }
        for (un in uniforms) {
            when (un.kind) {
                K_TIME -> { timeArr[0] = t; setFloats(un, timeArr) }
                K_FRAME -> { frameArr[0] = frame.toFloat(); setFloats(un, frameArr) }
                K_RESOLUTION -> setCached3(un, w.toFloat(), h.toFloat(), 1f)
                K_DENSITY -> setCached1(un, dens)
                K_TOUCH -> {
                    // пиксели буфера, начало — левый верхний угол слоя; следит за пальцем сама клавиатура, подписка мода на pointer не нужна
                    fillTouch(item, dens, ratio)
                    setFloats(un, touchArr)
                }
                K_TILT -> {
                    tiltArr[0] = ModSensors.tiltX
                    tiltArr[1] = ModSensors.tiltY
                    tiltArr[2] = ModSensors.tiltZ
                    setFloats(un, tiltArr)
                }
                K_AUDIO -> { audioArr[0] = ModAudio.level; setFloats(un, audioArr) }
                K_DATA, K_DATASIZE -> {} // set by feedData above
                // the camera of the 3D scene, so a background shader can draw what the engine's objects must hide behind
                K_SCENE -> sceneFrame?.uniform(un.name)?.let { setCached(un, it) }
                K_PREV -> {
                    if (fbReady) {
                        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTex[1 - fbCur])
                        GLES20.glUniform1i(un.loc, 0)
                    } else if (!prevWarned) {
                        prevWarned = true
                        GlSupport.fail(item.frag, "GL: the shader reads iPrev, add feedback: true to the layer")
                    }
                }
                else -> {
                    val tex = texturePool.entry(un.name)
                    val sizeOf = if (un.name.endsWith("Size")) texturePool.entry(un.name.removeSuffix("Size")) else null
                    if (un.type == GlTextures.SAMPLER_2D) {
                        if (tex != null) texturePool.bind(item, tex, un.loc)
                        else if (samplersWarned.add(un.name)) {
                            GlSupport.fail(item.frag, "GL: the shader reads sampler2D ${un.name}, add textures: { ${un.name}: \"file.png\" } to the layer")
                        }
                    } else if (sizeOf != null && un.type == GLES20.GL_FLOAT_VEC2) {
                        setCached(un, texturePool.size(item, sizeOf))
                    } else {
                        (GlSupport.liveFor(item.liveKey)?.get(un.name) ?: p.floats[un.name])?.let { setCached(un, it) }
                    }
                }
            }
        }
    }

    /** false — поверхность пропала, поток должен остановиться. */
    private fun draw(p: GlPrepared, t: Float, frame: Int): Boolean {
        val item = p.item
        // beta 26: with smooth scaling the surface keeps one size and the frame is drawn smaller inside a buffer of that size
        val sc = scaleOf(item) * (if (smoothOn && !smFailed && !item.feedback) 1f else quality)
        val dw = max(2, (viewW * sc).toInt())
        val dh = max(2, (viewH * sc).toInt())
        // beta 32: with a turn the frame is landscape and the surface is upright, so the surface has the frame's sides swapped
        val turnWanted = turn != 0 && smoothOn && !smFailed && !item.feedback
        val reqW = if (turnWanted) dh else dw
        val reqH = if (turnWanted) dw else dh
        if (reqW != lastBufW || reqH != lastBufH) {
            val tex = drawTarget as? SurfaceTexture
            if (tex != null) {
                tex.setDefaultBufferSize(reqW, reqH)
                lastBufW = reqW
                lastBufH = reqH
            } else if (resize != null) {
                // a SurfaceView: changing its buffer size lays the view out again, so at most once in 1.5 s
                val now = SystemClock.elapsedRealtime()
                if (lastBufW == 0 || now - lastResizeAt >= 1500L) {
                    resize.invoke(reqW, reqH)
                    lastResizeAt = now
                    lastBufW = reqW
                    lastBufH = reqH
                }
            }
        }
        val sw = IntArray(1)
        val sh = IntArray(1)
        EGL14.eglQuerySurface(display, surface, EGL14.EGL_WIDTH, sw, 0)
        EGL14.eglQuerySurface(display, surface, EGL14.EGL_HEIGHT, sh, 0)
        val surfW = max(1, sw[0])
        val surfH = max(1, sh[0])
        val scene = item.scene
        val wantDepth = (item.depth || scene != null) && depthOk
        // beta 32: a turned frame always goes through the smooth buffer (it has the frame's shape, the surface has the swapped one) and the last pass turns it
        val frameW = if (turnWanted) surfH else surfW
        val frameH = if (turnWanted) surfW else surfH
        val smoothTarget = smoothOn && !item.feedback && (turnWanted || quality < 0.995f) && ensureSmoothFbo(frameW, frameH, wantDepth, item) && ensureUpscale(item)
        val turnNow = turnWanted && smoothTarget
        if (turn != 0) GlViewKind.turned = if (turnNow) "frame turned $turn degrees in the last GL pass (surface ${surfW}x$surfH, frame ${frameW}x$frameH)" else "NOT turned: the smooth buffer is not available, the picture is wrong"
        val baseW = if (turnNow) frameW else surfW
        val baseH = if (turnNow) frameH else surfH
        val w = if (smoothTarget) max(2, (baseW * quality).roundToInt()) else surfW
        val h = if (smoothTarget) max(2, (baseH * quality).roundToInt()) else surfH
        val offscreen = item.feedback && ensureFbo(w, h, wantDepth, item)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, if (offscreen) fbo[fbCur] else if (smoothTarget) smFbo else 0)
        GLES20.glViewport(0, 0, w, h)
        val a = item.clear.alpha
        GLES20.glClearColor(item.clear.red * a, item.clear.green * a, item.clear.blue * a, a)
        val useDepth = wantDepth
        if (useDepth) GLES20.glEnable(GLES20.GL_DEPTH_TEST) else GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        if (item.blend) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        } else {
            GLES20.glDisable(GLES20.GL_BLEND)
        }
        if (smoothTarget) {
            // the last frame's picture is not read back before the clear
            GlInvalidate.before(glVersion, useDepth)
            // only the corner that this frame fills is cleared
            GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
            GLES20.glScissor(0, 0, w, h)
        }
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or if (useDepth) GLES20.GL_DEPTH_BUFFER_BIT else 0)
        if (smoothTarget) GLES20.glDisable(GLES20.GL_SCISSOR_TEST)

        // the scene of this frame: the live state (patches of kb.scene) and what the camera sees; the background shader reads the camera too
        var sceneState: SceneState? = null
        var camFrame: SceneFrame? = null
        if (scene != null) {
            val timedSnap = GlSupport.perfVisible.value || GlSupport.benchOn || PerfRecorder.on
            val tSnap = if (timedSnap) System.nanoTime() else 0L
            val snap = SceneStore.read(item.liveKey, scene, sceneSnap, moveInPlace = BetaPrefs.sceneFastLane)
            snapNs = if (timedSnap) System.nanoTime() - tSnap else 0L
            sceneSnap = snap
            sceneState = snap.state
            // 12.1.0 beta 56: the docked Studio draws its scene view with its own orbit camera (StudioView), whatever the plugin sets
            camFrame = SceneFrame.of((if (item.gameCamera) null else StudioView.cameraFor(item.liveKey)) ?: snap.state.camera, w.toFloat() / h)
        }
        sceneFrame = camFrame

        if (scene != null && SceneHost.isDefaultBackground(item.frag)) {
            // no shader of its own: nothing to draw behind the objects, and nothing animates until kb.scene changes something
            animated = false
        } else if (!ensureProgram(item)) animated = false
        else {
            if (item.depth && !depthOk && !depthWarned) {
                depthWarned = true
                GlSupport.fail(item.frag, "GL: this device gave no depth buffer, depth: true is ignored")
            }
            drawMesh(p, w, h, t, frame)
        }
        sceneMoving = if (scene != null && sceneState != null && camFrame != null) drawScene(item, scene, sceneState, camFrame, useDepth) else false
        if (useDepth) GlInvalidate.depth(glVersion)
        if (offscreen) {
            blit(w, h, fboTex[fbCur], item)
            fbCur = 1 - fbCur
        } else if (smoothTarget) {
            upscale(surfW, surfH, w, h, smW, smH, if (turnNow) turn else 0)
        }

        gpuTimer.end()   // the swap is the hand-over to the screen, not drawing, so the GPU timer stops before it
        if (ScreenGrab.wantNow(TestCopy.realOf(pluginOf()))) grabScreen(surfW, surfH)   // 12.2.0 beta 84: a screenshot for an AI (MCP game_screenshot), read before the swap
        val tSwap = System.nanoTime()
        val swapped = EGL14.eglSwapBuffers(display, surface)
        recSwapNs = System.nanoTime() - tSwap   // 12.2.0 beta 30: a swap that waits means the GPU is behind (PerfRecorder)
        if (drawTarget !is SurfaceTexture) GlSurfaceProbe.swap(swapped)
        if (!swapped) {
            val err = EGL14.eglGetError()
            if (err == EGL14.EGL_BAD_SURFACE || err == EGL14.EGL_BAD_NATIVE_WINDOW || err == EGL14.EGL_CONTEXT_LOST) return false
        }
        return true
    }

    private fun pluginOf(): String = prepared?.item?.pluginId.orEmpty()

    private var grabBuf: java.nio.ByteBuffer? = null

    /** 12.2.0 beta 84: reads the finished frame from the screen buffer (the bottom row first) and hands it to [ScreenGrab]. Only this game's own surface is read. */
    private fun grabScreen(w: Int, h: Int) {
        try {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            val size = w * h * 4
            var buf = grabBuf
            if (buf == null || buf.capacity() != size) {
                buf = java.nio.ByteBuffer.allocateDirect(size)
                grabBuf = buf
            }
            buf!!.clear()
            GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 1)
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
            val err = GLES20.glGetError()
            if (err != GLES20.GL_NO_ERROR) {
                ScreenGrab.fail("The phone's GL could not read the screen (GL error $err).")
                return
            }
            val bytes = ByteArray(size)
            buf.rewind()
            buf.get(bytes)
            ScreenGrab.submit(w, h, bytes)
        } catch (e: Throwable) {
            ScreenGrab.fail("The screen could not be read: ${e.message ?: e.javaClass.simpleName}.")
        }
    }

    /** Errors of the 3D engine (a model that did not load, a missing picture) go to the same place as shader errors: kb.glError and the log of the mod. */
    private fun sceneReport(msg: String) {
        val item = prepared?.item ?: return
        if (sceneErrors.size >= 6) sceneErrors.removeAt(0)
        sceneErrors.add(msg)
        GlSupport.fail(item.frag, sceneErrors.joinToString("; "))
    }

    /** Draws the 3D objects; returns true while one of them plays an animation. */
    private fun drawScene(item: OverlayItem.Gl, spec: SceneSpec, state: SceneState, cam: SceneFrame, depth: Boolean): Boolean {
        val r = scene3d ?: Scene3dRenderer(
            readFile = { path -> GlTextureFiles.get(pluginOf(), path)?.let { it.load() } },
            stampOf = { path -> GlTextureFiles.get(pluginOf(), path)?.stamp ?: -1 },
            report = { msg -> sceneReport(msg) },
            shaderResult = { path, stamp, ok, problems -> ShaderStatus.put(pluginOf(), path, ShaderStatus.Result(stamp, ok, problems)) },
            glVersion = { glVersion },
            uintOk = { uintOk },
            cacheDir = app.cacheDir,
            driver = { driver },
            fromPack = { path, bytes -> PackStore.model(app.filesDir, pluginOf(), path, bytes) { GlTextureFiles.get(pluginOf(), it)?.load?.invoke() } },
            texturesWaiting = { texturePool.waiting },
            texturesLoaded = { texturePool.loaded },
            bindTexture = { tex, loc, unit -> prepared?.item?.let { texturePool.bindSpec(it, tex, loc, unit) } },
            memPlugin = { pluginOf() },
            memSource = item.id ?: "scene"
        ).also { scene3d = it }
        texturePool.sync(item)
        val perf = GlSupport.perfVisible.value
        val bench = GlSupport.benchOn
        val timed = FrameCost.on || perf || bench || PerfRecorder.on
        val t0 = if (timed) System.nanoTime() else 0L
        // the sky may wait until after the objects only when the layer drew no background of its own
        val moving = r.draw(spec, state, cam, depth, item.blend, 1000f / effectiveFps(item).coerceAtLeast(1), SceneHost.isDefaultBackground(item.frag))
        if (timed) {
            val dt = System.nanoTime() - t0
            // 12.2.0 beta 30: the numbers of this frame for the flight recorder
            recSceneNs = dt
            recCollectNs = r.frameCollectNs
            recGroupNs = r.frameGroupNs
            recDraws = r.frameDraws
            recObjs = r.frameObjects
            recCalls = r.frameCalls
            if (FrameCost.on) FrameCost.scene(dt)
            if (bench) GlSupport.benchRecord(dt, r.frameDraws, r.frameInstDraws, r.frameCalls, r.frameObjects, r.frameCollectNs, r.frameGroupNs, snapNs)
            if (perf) {
                // 12.1.0 beta 8: the scene part of this frame, for the kb.glDebug line
                perfSceneNs += dt
                perfSceneFrames++
                perfSceneDraws += r.frameDraws
                perfSceneInst += r.frameInstDraws
                perfSceneCalls += r.frameCalls
                perfSceneObjs += r.frameObjects
                perfSceneCollectNs += r.frameCollectNs
                perfSceneGroupNs += r.frameGroupNs
                perfSceneSnapNs += snapNs
            }
        }
        return moving
    }

    private fun drawIndexed(m: GlMesh, type: Int, inst: Int) {
        if (inst > 1) GLES30.glDrawElementsInstanced(m.mode, m.count, type, 0, inst) else GLES20.glDrawElements(m.mode, m.count, type, 0)
    }

    private fun drawMesh(p: GlPrepared, w: Int, h: Int, t: Float, frame: Int) {
        val item = p.item
        if (item.tiles != null) {
            drawTiles(p, w, h, t, frame)
            return
        }
        val given = item.mesh ?: GlMesh.QUAD
        val use: GlMesh
        if (given.reuse) {
            // { key } без данных: берём сетку из общего кэша, а не только из этого рендерера
            val k = given.key
            val cached = if (k != null) GlSupport.cachedMesh(item.pluginId, k) else null
            use = when {
                cached != null -> cached
                meshOwner != null && meshKey == k -> meshOwner!!
                else -> {
                    if (!missingWarned) {
                        missingWarned = true
                        GlSupport.fail(item.frag, "GL: mesh \"$k\" is not loaded, send it once with its attribs before using { key } alone")
                    }
                    return
                }
            }
        } else {
            if (given.key != null) GlSupport.cacheMesh(item.pluginId, given)
            use = given
        }
        if (use !== meshOwner) {
            val cur = meshOwner
            if (cur != null && use.sig == cur.sig && use.key == cur.key && use.count == cur.count) {
                // та же сетка прислана заново (мод шлёт её при каждом обновлении): буферы на месте, загрузку пропускаем
                meshOwner = use
            } else {
                if (FrameCost.on) {
                    val u0 = System.nanoTime()
                    uploadMesh(use)
                    FrameCost.upload(System.nanoTime() - u0)
                } else uploadMesh(use)
            }
        }
        val m = meshOwner ?: return
        GLES20.glUseProgram(program)
        setUniforms(p, w, h, t, frame)
        issueDraw(item, m, meshIds)
    }

    /** Binds the buffers [ids] of mesh [m] to the current program and draws it. The program and its uniforms are already set. */
    private fun issueDraw(item: OverlayItem.Gl, m: GlMesh, ids: IntArray) {
        var i = 0
        val enabled = enabledLocs
        val divided = dividedLocs
        enabled.clear()
        divided.clear()
        for ((name, a) in m.attribs) {
            val loc = attribLocs.getOrPut(name) { GLES20.glGetAttribLocation(program, name) }
            if (loc >= 0) {
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[i])
                GLES20.glEnableVertexAttribArray(loc)
                GLES20.glVertexAttribPointer(loc, a.size, GLES20.GL_FLOAT, false, 0, 0)
                if (a.divisor > 0 && glVersion >= 3) {
                    GLES30.glVertexAttribDivisor(loc, a.divisor)
                    divided.add(loc)
                }
                enabled.add(loc)
            }
            i++
        }
        if (item.cull) {
            GLES20.glEnable(GLES20.GL_CULL_FACE)
            GLES20.glCullFace(GLES20.GL_BACK)
        }
        val inst = if (m.instances > 1 && glVersion >= 3) m.instances else 1
        if (m.instances > 1 && glVersion < 3 && !instWarned) {
            instWarned = true
            GlSupport.fail(item.frag, "GL: instances needs OpenGL ES 3.0 (use #version 300 es), only one copy is drawn")
        }
        if (m.indices != null) {
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ids[i])
            if (m.wide) {
                // 32-bit indices: core in OpenGL ES 3, otherwise the OES_element_index_uint extension
                if (glVersion >= 3 || uintOk) {
                    drawIndexed(m, GLES20.GL_UNSIGNED_INT, inst)
                } else if (!wideWarned) {
                    wideWarned = true
                    GlSupport.fail(item.frag, "GL: this device cannot draw more than 65536 vertices with indices (no OES_element_index_uint)")
                }
            } else {
                drawIndexed(m, GLES20.GL_UNSIGNED_SHORT, inst)
            }
        } else if (inst > 1) {
            GLES30.glDrawArraysInstanced(m.mode, 0, m.count, inst)
        } else {
            GLES20.glDrawArrays(m.mode, 0, m.count)
        }
        // the 3D scene tracks the culling state itself and expects it off
        if (item.cull) GLES20.glDisable(GLES20.GL_CULL_FACE)
        for (loc in divided) GLES30.glVertexAttribDivisor(loc, 0)
        for (loc in enabled) GLES20.glDisableVertexAttribArray(loc)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    /** The streamed tiles of the layer (kb.glTile): every visible tile is drawn with the layer's shader; new ones go to the GPU a few per frame. */
    private fun drawTiles(p: GlPrepared, w: Int, h: Int, t: Float, frame: Int) {
        val item = p.item
        val snap = GlSupport.tiles.read(GlSupport.liveKey(item.pluginId, item.tiles ?: return))
        if (snap == null) {
            freeTiles(emptyList())
            tilesPending = false
            return
        }
        if (snap.version != tilesVersion) {
            freeTiles(snap.all)
            tilesVersion = snap.version
        }
        GLES20.glUseProgram(program)
        setUniforms(p, w, h, t, frame)
        var uploaded = 0
        var pending = false
        for (tile in snap.visible) {
            var mesh = tile.mesh
            var ids = tileGpu[tile]
            if (ids == null) {
                if (uploaded >= TILE_UPLOADS_PER_FRAME && !tile.last) {
                    pending = true
                    // a replaced tile shows its old mesh for now; only a brand new one waits unseen
                    val old = tileOld[tile.id] ?: continue
                    mesh = old.first.mesh
                    ids = old.second
                } else {
                    ids = createBuffers(tile.mesh)
                    tileGpu[tile] = ids
                    uploaded++
                    tileOld.remove(tile.id)?.let { GLES20.glDeleteBuffers(it.second.size, it.second, 0) }
                }
            }
            if (tile.last) {
                // see-through: mixed with what is behind it and not written to the depth buffer
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                GLES20.glDepthMask(false)
            }
            issueDraw(item, mesh, ids)
            if (tile.last) {
                GLES20.glDepthMask(true)
                if (!item.blend) GLES20.glDisable(GLES20.GL_BLEND)
            }
        }
        tilesPending = pending
    }

    /** Deletes the GPU buffers of removed tiles. Those of a replaced tile move to [tileOld]. */
    private fun freeTiles(keep: List<TileSets.Tile<GlMesh>>) {
        if (tileGpu.isEmpty() && tileOld.isEmpty()) return
        val alive = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<TileSets.Tile<GlMesh>, Boolean>())
        alive.addAll(keep)
        val kept = HashSet<String>()
        for (tile in keep) kept.add(tile.id)
        val gone = tileOld.entries.iterator()
        while (gone.hasNext()) {
            val e = gone.next()
            if (e.key !in kept) {
                GLES20.glDeleteBuffers(e.value.second.size, e.value.second, 0)
                gone.remove()
            }
        }
        val it = tileGpu.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            val tile = e.key
            val ids = e.value
            if (tile in alive) continue
            if (tile.id in kept) {
                tileOld.put(tile.id, tile to ids)?.let { old -> GLES20.glDeleteBuffers(old.second.size, old.second, 0) }
            } else GLES20.glDeleteBuffers(ids.size, ids, 0)
            it.remove()
        }
    }
}

/** What both GL views offer to the layer that owns them. */
internal interface GlItemTarget {
    fun setItem(i: OverlayItem.Gl, d: Float)
}

/** 12.1.0 beta 23: which view the GL layer really runs on, for the report. */
internal object GlViewKind {
    @Volatile @JvmField var name: String? = null

    /** 12.1.0 beta 26: how the resolution is handled, and the step the layer started at. */
    @Volatile @JvmField var scaling: String? = null
    @Volatile @JvmField var start: String? = null

    /** 12.1.0 beta 32: what the last pass did with a landscape frame in an upright surface (null = no layer was turned). */
    @Volatile @JvmField var turned: String? = null

    fun line(): String? {
        val n = name ?: return null
        val view = "GL layer view: " + (if (n == "SurfaceView") "SurfaceView (a layer of its own, no TextureView copy)" else n) + (turned?.let { ", $it" } ?: "")
        val s = scaling ?: return view
        return view + "\nGL resolution: " + s + (start?.let { ", $it" } ?: "")
    }
}

/** Прозрачный TextureView с отдельным потоком OpenGL. Касания не перехватывает. */
internal class GlTextureView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener, GlItemTarget {
    private var renderer: GlRenderer? = null
    private var item: OverlayItem.Gl? = null
    private var density = 1f

    init {
        surfaceTextureListener = this
        isOpaque = false
        isClickable = false
        isFocusable = false
    }

    override fun setItem(i: OverlayItem.Gl, d: Float) {
        item = i
        density = d
        renderer?.setItem(i, d)
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        renderer?.shutdown()
        val r = GlRenderer(surface, context.applicationContext)
        r.setSize(width, height)
        item?.let { r.setItem(it, density) }
        r.paused = windowVisibility != View.VISIBLE
        renderer = r
        GlViewKind.name = "TextureView"
        r.start()
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        renderer?.setSize(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        val r = renderer
        renderer = null
        if (r == null) return true
        if (!BetaPrefs.glAsyncClose) {
            r.shutdown()
            return true
        }
        // 12.1.0 alpha 28: no waiting on the main thread. False = the surface texture is not released here: the drawing thread does it
        r.shutdownAsync()
        return false
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        renderer?.paused = visibility != View.VISIBLE
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean = false
}

/**
 * 12.1.0 beta 23: the same GL layer on a SurfaceView. Its picture goes to the screen compositor on its own, so the keyboard window does not copy
 * every frame as a TextureView does. It is drawn behind the keys, and the view punches a hole in the window where it is. The drawing size comes
 * from the layout of the view; the buffer size is fixed by the renderer, so the size of the surface is not the size of the view.
 */
internal class GlSurfaceView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, GlItemTarget {
    private var renderer: GlRenderer? = null
    private var item: OverlayItem.Gl? = null
    private var density = 1f

    /** 12.1.0 beta 32: 90 or -90 = this upright view shows a landscape frame, turned by the last GL pass (see GlRenderer.turn). Set before the surface exists. */
    var turn = 0

    init {
        holder.addCallback(this)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        isClickable = false
        isFocusable = false
    }

    override fun setItem(i: OverlayItem.Gl, d: Float) {
        item = i
        density = d
        renderer?.setItem(i, d)
    }

    override fun surfaceCreated(sh: SurfaceHolder) {}

    /** 12.3.0 beta 57: true when this view was put above the window (the "on top" view setting). */
    var onTop = false

    /** 12.3.0 beta 57: where the view ended up and what stands around it, for the report. */
    private fun probe(): String {
        val wraps = StringBuilder()
        var p: Any? = parent
        while (p is View) {
            val v: View = p
            if (v.alpha < 1f || v.layerType != View.LAYER_TYPE_NONE) {
                wraps.append(' ').append(v.javaClass.simpleName).append("(alpha ").append(v.alpha).append(", layer type ").append(v.layerType).append(')')
            }
            p = v.parent
        }
        val at = IntArray(2)
        getLocationOnScreen(at)
        val format = (rootView.layoutParams as? android.view.WindowManager.LayoutParams)?.format
        return (if (onTop) "on top of the window" else "behind the window") + ", view " + width + "x" + height + " at " + at[0] + "," + at[1] +
            ", shown " + isShown + ", surface valid " + holder.surface.isValid + ", window pixel format " + format +
            ", parents with alpha or a layer:" + (if (wraps.isEmpty()) " none" else wraps.toString())
    }

    override fun surfaceChanged(sh: SurfaceHolder, format: Int, w: Int, h: Int) {
        postDelayed({ if (renderer != null) GlSurfaceProbe.view = probe() }, 600L)
        // the size of the surface follows the buffer size the renderer asked for, so it is not used as the size of the view
        if (renderer != null) return
        val r = GlRenderer(sh.surface, context.applicationContext) { bw, bh -> post { sh.setFixedSize(bw, bh) } }
        r.turn = turn
        r.setSize(this.width, this.height)
        item?.let { r.setItem(it, density) }
        r.paused = windowVisibility != View.VISIBLE
        renderer = r
        GlViewKind.name = "SurfaceView"
        r.start()
    }

    override fun surfaceDestroyed(sh: SurfaceHolder) {
        // the Surface must not be used after this returns, so this one waits until the drawing thread has let go of it (up to 0.8 s);
        // beta 25: not for the whole clean-up of the scene, which goes on in the thread
        val r = renderer
        renderer = null
        // 12.1.0 beta 31: the wait for the drawing thread is timed in the close trace of a game screen
        CloseTrace.timed("GL surface wait") { r?.shutdownSurface() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        renderer?.setSize(w, h)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        renderer?.paused = visibility != View.VISIBLE
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean = false
}

@Composable
internal fun BoxScope.GlItemLayer(item: OverlayItem.Gl) {
    // beta 32: a layer that fills the game screen is drawn by TurnedGlLayers (upright, outside the turned canvas)
    if (GlTurn.hosts(item)) return
    val d = LocalDensity.current.density
    val place = if (item.w > 0f && item.h > 0f) Modifier.offset(item.x.dp, item.y.dp).size(item.w.dp, item.h.dp) else Modifier.matchParentSize()
    // 12.3.0 beta 57: the view setting. "auto" = SurfaceView in the game screen, TextureView in the keyboard window (it did not show there, beta 23)
    val mode = BetaPrefs.glView
    val forced = mode == "surface" || mode == "top"
    // a forced SurfaceView without alpha or rotation gets no graphics layer around it
    val plain = forced && item.alpha >= 0.999f && item.rotation == 0f
    AndroidView<View>(
        // Beta 31: no SurfaceView in a game screen whose picture the app turns itself (a SurfaceView cannot be turned)
        factory = {
            val surface = when (mode) {
                "texture" -> false
                "surface", "top" -> true
                else -> ScriptHost.screenInActivity
            }
            if (surface && GameHost.pictureTurn == 0) {
                GlSurfaceView(it).also { v ->
                    // must be set before the view is attached. Never in the game screen: it would cover the game's controls
                    if (mode == "top" && !ScriptHost.screenInActivity) {
                        v.setZOrderOnTop(true)
                        v.onTop = true
                    }
                }
            } else GlTextureView(it)
        },
        modifier = if (plain) place else place.graphicsLayer {
            alpha = item.alpha
            rotationZ = item.rotation
        },
        update = { (it as GlItemTarget).setItem(item, d) }
    )
}

/**
 * 12.1.0 beta 32: the GL layers of a game screen whose picture the app turns (a landscape game on an upright phone) and whose test switch "turn the
 * picture in the GL pass" is on. A layer that fills the screen is not drawn inside the turned canvas (a SurfaceView cannot be turned); an upright
 * SurfaceView under the canvas shows it, and the last GL pass turns its landscape frame. Pure checks, so they can be tested without a phone.
 */
internal object GlTurn {
    /** What the turned host may draw: a layer without its own place and size, opaque, not turned by the plugin, straight to the surface. */
    fun fits(item: OverlayItem.Gl): Boolean = (item.w <= 0f || item.h <= 0f) && item.alpha >= 0.999f && item.rotation == 0f && !item.feedback

    fun hosts(item: OverlayItem.Gl): Boolean = GameHost.glTurn != 0 && fits(item)
}

/** One upright SurfaceView for a layer that [GlTurn] hosts. It fills the whole window and takes no touches. */
@Composable
private fun BoxScope.TurnedGlView(item: OverlayItem.Gl, turn: Int, d: Float) {
    AndroidView<View>(
        factory = { GlSurfaceView(it).also { v -> v.turn = turn } },
        modifier = Modifier.matchParentSize(),
        update = { (it as GlItemTarget).setItem(item, d) }
    )
}

/** 12.1.0 beta 32: the layers of the game screen that [GlTurn] hosts, under the turned canvas. Background layers first, then overlay layers, at most [GlSupport.MAX_LAYERS] each. */
@Composable
internal fun BoxScope.TurnedGlLayers(turn: Int) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    if (PartGuard.isOff(ctx, PartGuard.GL) || PartGuard.GL in PartGuard.offParts) return
    val d = LocalDensity.current.density
    val restart = GlSupport.restartTick.intValue
    var n = 0
    for (it in ScriptHost.backgroundItems) {
        if (it is OverlayItem.Gl && GlTurn.fits(it) && n < GlSupport.MAX_LAYERS) {
            val item = it
            key("b", n, restart) { TurnedGlView(item, turn, d) }
            n++
        }
    }
    var m = 0
    for (it in ScriptHost.overlayItems) {
        if (it is OverlayItem.Gl && GlTurn.fits(it) && m < GlSupport.MAX_LAYERS) {
            val item = it
            key("o", m, restart) { TurnedGlView(item, turn, d) }
            m++
        }
    }
}

/** kb.glDebug(true): the lines the GL threads write twice a second. Does not take touches. */
@Composable
private fun BoxScope.GlPerfOverlay() {
    val tick = GlSupport.perfTick.intValue
    val text = remember(tick) { GlSupport.perfLines.entries.sortedBy { it.key }.joinToString("\n") { it.value } }
    if (text.isNotEmpty()) {
        Text(
            text,
            color = Color(0xFF7CFF7C),
            fontSize = 9.sp,
            modifier = Modifier.align(Alignment.TopStart).background(Color(0xAA000000)).padding(horizontal = 3.dp, vertical = 1.dp)
        )
    }
}

/** GL-слои из списка элементов: рисуются под обычными фигурами того же слоя. */
@Composable
internal fun BoxScope.GlItems(items: List<OverlayItem>) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // 12.1.0 beta 5: after repeated failures the GL part stays off (the rest of the keyboard and the plugins carry on)
    val offList = PartGuard.offParts
    if (PartGuard.isOff(ctx, PartGuard.GL) || PartGuard.GL in offList) return
    if (GlSupport.perfVisible.value) GlPerfOverlay()
    val restart = GlSupport.restartTick.intValue
    var n = 0
    for (it in items) {
        if (it is OverlayItem.Gl && n < GlSupport.MAX_LAYERS) {
            key(n, restart) { GlItemLayer(it) }
            n++
        }
    }
}
