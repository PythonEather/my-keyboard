package com.expressive.keyboard

import android.opengl.GLES20
import android.opengl.GLES30
import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 12.2.0 beta 80: what the GPU itself says about the time it spent on this app's own 3D layers.
 *
 * Android gives an app no "GPU load" number for the whole phone (and FrameMetrics.GPU_DURATION starts with Android 12). What an app can ask is the
 * GPU's own clock for the draw calls it sent: GL_EXT_disjoint_timer_query. The calls are the OpenGL ES 3 query functions with the target
 * GL_TIME_ELAPSED_EXT, which a driver that lists the extension accepts. It only times THIS app's layers, never other apps, and it is not a load in percent.
 */
internal object GpuTimes {
    class Entry(val avgMs: Float, val maxMs: Float, val frames: Int, val atMs: Long)
    class Snap(val avgMs: Float, val maxMs: Float, val layers: Int)

    private val entries = ConcurrentHashMap<Int, Entry>()
    private val ids = AtomicInteger(0)

    /** Why there is no number (or "working"). The last layer that said something wins until one layer has worked. */
    @Volatile var status: String = "no 3D layer has drawn yet"
    @Volatile private var worked = false

    fun newId(): Int = ids.incrementAndGet()

    fun put(id: Int, e: Entry) {
        entries[id] = e
        worked = true
        status = "working"
    }

    fun remove(id: Int) { entries.remove(id) }

    fun note(why: String) { if (!worked) status = why }

    /** Sum of the averages of the layers that gave a number in the last 3 seconds (layers draw one after another, so their times add), null when none did. */
    fun snapshot(): Snap? {
        val now = SystemClock.elapsedRealtime()
        var avg = 0f
        var max = 0f
        var n = 0
        for (e in entries.values) {
            if (now - e.atMs > 3000L) continue
            avg += e.avgMs
            if (e.maxMs > max) max = e.maxMs
            n++
        }
        return if (n == 0) null else Snap(avg, max, n)
    }
}

/** One per GL drawing thread (a query belongs to the context of its thread). Every call comes from that thread. */
internal class GpuTimer {
    private val id = GpuTimes.newId()
    private val queries = IntArray(RING)
    private var made = false
    private var enabled = false
    private var active = -1
    private var head = 0
    private var count = 0
    private val tmp = IntArray(1)
    private val window = FloatArray(WINDOW)
    private var wFill = 0
    private var wPos = 0
    private var frames = 0
    private var publishedAt = 0L

    fun init(glVersion: Int) {
        try {
            if (glVersion < 3) { GpuTimes.note("a 3D layer runs on OpenGL ES 2 here, and the timer needs ES 3"); return }
            val ext = GLES20.glGetString(GLES20.GL_EXTENSIONS) ?: ""
            if (!ext.contains("GL_EXT_disjoint_timer_query")) { GpuTimes.note("this phone's driver does not list GL_EXT_disjoint_timer_query"); return }
            GLES20.glGetError()
            GLES30.glGenQueries(RING, queries, 0)
            val err = GLES20.glGetError()
            if (err != 0) { GpuTimes.note("could not make the timer queries (GL error 0x" + Integer.toHexString(err) + ")"); return }
            made = true
            enabled = true
        } catch (t: Throwable) {
            GpuTimes.note("timer start failed: " + t.javaClass.simpleName)
        }
    }

    fun begin() {
        if (!enabled || active >= 0 || count >= RING) return
        try {
            val slot = (head + count) % RING
            GLES20.glGetError()
            GLES30.glBeginQuery(TIME_ELAPSED_EXT, queries[slot])
            val err = GLES20.glGetError()
            if (err != 0) {
                enabled = false
                GpuTimes.note("the driver refused the timer query (GL error 0x" + Integer.toHexString(err) + ")")
                return
            }
            active = slot
        } catch (t: Throwable) {
            enabled = false
            GpuTimes.note("timer failed: " + t.javaClass.simpleName)
        }
    }

    fun end() {
        if (active < 0) return
        try {
            GLES30.glEndQuery(TIME_ELAPSED_EXT)
            active = -1
            count++
            poll()
        } catch (t: Throwable) {
            enabled = false
            active = -1
            GpuTimes.note("timer failed: " + t.javaClass.simpleName)
        }
    }

    /** Takes the answers of the finished queries, oldest first. A result that the GPU marks as disjoint (a clock change, a power event) is thrown away. */
    private fun poll() {
        while (count > 0) {
            val q = queries[head]
            GLES30.glGetQueryObjectuiv(q, GLES30.GL_QUERY_RESULT_AVAILABLE, tmp, 0)
            if (tmp[0] == 0) break
            GLES30.glGetQueryObjectuiv(q, GLES30.GL_QUERY_RESULT, tmp, 0)
            val ns = tmp[0].toLong() and 0xFFFFFFFFL
            val disjoint = IntArray(1)
            GLES20.glGetIntegerv(GPU_DISJOINT_EXT, disjoint, 0)
            head = (head + 1) % RING
            count--
            if (disjoint[0] == 0) add(ns / 1_000_000f)
        }
    }

    private fun add(ms: Float) {
        window[wPos] = ms
        wPos = (wPos + 1) % WINDOW
        if (wFill < WINDOW) wFill++
        frames++
        val now = SystemClock.elapsedRealtime()
        if (now - publishedAt < 500L) return
        publishedAt = now
        var sum = 0f
        var max = 0f
        for (i in 0 until wFill) { sum += window[i]; if (window[i] > max) max = window[i] }
        GpuTimes.put(id, GpuTimes.Entry(sum / wFill, max, frames, now))
    }

    fun release() {
        GpuTimes.remove(id)
        if (!made) return
        try { GLES30.glDeleteQueries(RING, queries, 0) } catch (t: Throwable) { }
        made = false
        enabled = false
    }

    private companion object {
        const val RING = 4
        const val WINDOW = 60
        const val TIME_ELAPSED_EXT = 0x88BF
        const val GPU_DISJOINT_EXT = 0x8FBB
    }
}
