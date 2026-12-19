package com.expressive.keyboard

import android.content.Context
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 12.2.0 beta 76: JNI side of kb_pt.cpp, a tiny path tracer that exists only as a benchmark. The library is loaded the first time the
 * test starts. Keep this object and its method names in proguard-rules.pro.
 */
internal object PtNative {
    val available: Boolean = try {
        System.loadLibrary("materialboard_pt")
        true
    } catch (e: Throwable) {
        Log.w("PtBench", "path tracing library could not be loaded: $e")
        false
    }

    /** Blocks for `seconds`. Fills [out] (see kb_pt.h). 0 = finished, 1 = cancelled, below 0 = refused. */
    @JvmStatic external fun run(seconds: Int, threads: Int, out: DoubleArray): Int
    @JvmStatic external fun cancel()
    @JvmStatic external fun elapsedMs(): Long
}

/**
 * The "Path tracing test" of Diagnostics: 5 seconds on one thread, then 30 seconds on every core, of a 160 x 90 path tracer with
 * 1 sample a pixel over about 3,700 triangles and a BVH. It makes no picture. It saves one line with the rays per second, the
 * frame time, a second-by-second series (to see the phone heat up and slow down) and the battery and heat at both ends; the line comes
 * back in "Share report" with the other benchmark lines. The numbers are about the CPU, as a lightmap baker would use it.
 */
internal object PtBench {
    private const val ONE_SECONDS = 5
    private const val ALL_SECONDS = 30
    private const val HEAD = 10   // kb_pt.h: kOutHead

    @Volatile private var thread: Thread? = null
    @Volatile private var phase: String = ""
    @Volatile private var phaseSeconds: Int = 0

    fun running(): Boolean = thread != null

    /** "all 8 cores, 12 s of 30" for the screen while the test runs. */
    fun status(): String = if (thread == null) "" else phase + ", " + (PtNative.elapsedMs() / 1000) + " s of " + phaseSeconds

    fun cancel() { if (thread != null) PtNative.cancel() }

    /** Starts the test on a thread of its own. Returns an empty string when it started, otherwise the reason it did not. */
    fun start(context: Context): String {
        if (!PtNative.available) return "The path tracing library could not be loaded on this phone"
        val app = context.applicationContext
        synchronized(this) {
            if (thread != null) return "The path tracing test is already running"
            val t = Thread({
                try { runAll(app) } catch (e: Throwable) { Log.w("PtBench", "test failed: $e") }
                finally { phase = ""; thread = null }
            }, "kb-pt-bench")
            thread = t
            phase = "starting"
            phaseSeconds = ONE_SECONDS
            t.start()
        }
        return ""
    }

    /** The newest saved line of this test, or null. */
    fun lastSaved(context: Context): String? = Bench.saved(context).lastOrNull { it.contains("path tracing test") }

    private fun runAll(context: Context) {
        val cores = Runtime.getRuntime().availableProcessors().coerceIn(1, 16)
        val start = Bench.reading(context)
        val one = DoubleArray(PT_OUT)
        phase = "1 thread"; phaseSeconds = ONE_SECONDS
        val r1 = PtNative.run(ONE_SECONDS, 1, one)
        if (r1 < 0) return
        var all: DoubleArray? = null
        var r2 = 0
        if (r1 == 0) {
            val a = DoubleArray(PT_OUT)
            phase = "all $cores cores"; phaseSeconds = ALL_SECONDS
            r2 = PtNative.run(ALL_SECONDS, cores, a)
            if (r2 >= 0) all = a
        }
        val end = Bench.reading(context)
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
        val line = format(
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()), version, one, r1 == 1, all, r2 == 1, start, end
        )
        Bench.save(context, line)
    }

    private const val PT_OUT = HEAD + 2 * 120

    private fun fmt(v: Double, digits: Int = 2) = String.format(Locale.US, "%." + digits + "f", v)
    private fun deg(t: Int) = if (t < 0) "?" else String.format(Locale.US, "%.1f", t / 10.0)

    /** Average of the Mrays/s samples from..until (indices of whole seconds). */
    private fun avgRate(a: DoubleArray, from: Int, until: Int): Double {
        var s = 0.0
        var c = 0
        for (i in from until until) { s += a[HEAD + 2 * i]; c++ }
        return if (c > 0) s / c else 0.0
    }

    private fun describe(a: DoubleArray, cancelled: Boolean): String {
        val secs = a[1]
        val mrays = if (secs > 0) a[0] / 1e6 / secs else 0.0
        val frameMs = if (a[2] > 0) secs * 1000.0 / a[2] else 0.0
        return fmt(secs, 1) + " s, " + (a[6].toInt()) + (if (a[6].toInt() == 1) " thread" else " threads") + ": " +
            fmt(mrays) + " Mrays/s, " + fmt(frameMs, 1) + " ms a frame (" + fmt(a[2], 0) + " frames)" + (if (cancelled) " (stopped early)" else "")
    }

    /** One line for the report. Kept apart from everything that reads the phone, so it can be tested on a computer. */
    internal fun format(
        stamp: String, version: String, one: DoubleArray, oneCancelled: Boolean, all: DoubleArray?, allCancelled: Boolean,
        start: Bench.Reading, end: Bench.Reading,
    ): String = buildString {
        append(stamp).append("  ").append(version).append("  path tracing test: 160x90, 1 sample a pixel, up to 4 bounces with a shadow ray each, ")
            .append(one[4].toInt()).append(" triangles, BVH ").append(one[5].toInt()).append(" nodes (built in ").append(fmt(one[7], 1)).append(" ms)")
        append("  |  ").append(describe(one, oneCancelled))
        if (all != null) {
            append("  |  ").append(describe(all, allCancelled))
            val n = all[8].toInt()
            if (n >= 10) {
                val first = avgRate(all, 0, 5)
                val last = avgRate(all, n - 5, n)
                append(", first 5 s ").append(fmt(first)).append(", last 5 s ").append(fmt(last))
                if (first > 0) append(" (").append(fmt((last / first - 1.0) * 100.0, 0)).append("%)")
            }
            if (n > 0) {
                append("  |  Mrays/s each second:")
                for (i in 0 until n) append(' ').append(fmt(all[HEAD + 2 * i], 1))
            }
        }
        val bad = one[9].toLong() + (all?.get(9)?.toLong() ?: 0L)
        append("  |  mean brightness ").append(fmt(one[3])).append(if (bad > 0) ", $bad bad pixels" else "")
        append("  |  battery ").append(if (start.percent >= 0) start.percent.toString() else "?").append("% to ").append(if (end.percent >= 0) end.percent.toString() else "?").append('%')
        if (start.charging || end.charging) append(" (charging, so the drop means little)")
        append(", ").append(deg(start.tempTenthsC)).append(" to ").append(deg(end.tempTenthsC)).append(" °C")
        append(", heat level ").append(if (start.thermal >= 0) start.thermal.toString() else "?").append(" to ").append(if (end.thermal >= 0) end.thermal.toString() else "?")
    }
}
