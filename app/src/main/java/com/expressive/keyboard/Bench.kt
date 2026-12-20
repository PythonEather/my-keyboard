package com.expressive.keyboard

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 12.1.0 alpha 15: repeatable benchmark runs, so every later step can be compared with a baseline.
 *
 * A run is "begin", then a stretch of work (the benchmark plugin draws its scene, or you type the test sentence), then "end".
 * It reads the numbers that "Collect timings" already gathers (frames, key handling), and adds the Java collections, memory,
 * the battery level and the heat of the phone at both ends. One line per run is saved in a small file on the phone (the last
 * 40 runs) and comes back in "Share report". A line holds numbers and the name of the run, never anything that was typed.
 *
 * Nothing runs unless a benchmark is started: no timer, no thread, no receiver.
 */
internal object Bench {
    private const val FILE = "bench_results.txt"
    private const val MAX_LINES = 40

    /** The sentence of the typing test: about 100 characters, with a capital letter, spaces and a full stop. */
    const val TYPING_SENTENCE = "The quick brown fox jumps over the lazy dog while seven quiet zebras wait by the river and count the stars."

    private class Mark(
        val name: String,
        val requested: Int,
        val atMs: Long,
        val gcRuns: Long,
        val battery: Reading,
    )

    private val lock = Any()
    private var mark: Mark? = null

    /** Battery and heat at one moment. Unknown values are -1. */
    class Reading(val percent: Int, val tempTenthsC: Int, val thermal: Int, val charging: Boolean)

    /** The name of the run in progress, or null. */
    fun running(): String? = synchronized(lock) { mark?.name }

    /** Battery level, battery temperature (the phone's own sensor, tenths of a degree) and the system's heat level (Android 10 and newer). */
    fun reading(context: Context): Reading {
        var percent = -1
        var temp = -1
        var charging = false
        runCatching {
            val i: Intent? = context.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (i != null) {
                val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level >= 0 && scale > 0) percent = level * 100 / scale
                temp = if (i.hasExtra(BatteryManager.EXTRA_TEMPERATURE)) i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) else -1
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            }
        }
        var thermal = -1
        if (Build.VERSION.SDK_INT >= 29) {
            thermal = runCatching { (context.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus }.getOrDefault(-1)
        }
        return Reading(percent, temp, thermal, charging)
    }

    private fun gcCount(): Long = runCatching { Debug.getRuntimeStat("art.gc.gc-count").toLong() }.getOrDefault(-1L)

    private fun deg(t: Int) = if (t < 0) "?" else String.format(Locale.US, "%.1f", t / 10.0)

    /** One line for the report: battery level, battery temperature and heat level now. */
    fun nowLine(context: Context): String {
        val r = reading(context)
        return "Battery now: " + (if (r.percent >= 0) "${r.percent}%" else "?") + (if (r.charging) " (charging)" else "") +
            ", " + deg(r.tempTenthsC) + " °C, heat level " + (if (r.thermal >= 0) r.thermal.toString() else "not available")
    }

    /**
     * Starts a run. Returns an empty string when it started, otherwise the reason it did not (shown to the person).
     * The timings are cleared, so the run holds only its own frames and key presses.
     */
    fun begin(context: Context, name: String, requested: Int): String {
        BetaPrefs.init(context)
        if (!Diag.timing) return "Turn on \"Collect timings\" in Diagnostics first"
        val clean = name.trim().take(40).ifEmpty { "run" }
        val r = reading(context)
        synchronized(lock) {
            val running = mark
            if (running != null) return "A benchmark is already running (${running.name})"
            Diag.reset()
            Diag.refreshMemory()
            mark = Mark(clean, requested.coerceIn(0, 100_000), SystemClock.elapsedRealtime(), gcCount(), r)
            GlSupport.benchReset()
            GlSupport.benchOn = true
        }
        return ""
    }

    /** Ends the run, saves its line and returns it. Null when no run was in progress. */
    fun end(context: Context, extra: String = ""): String? {
        val m = synchronized(lock) { mark.also { mark = null } } ?: return null
        GlSupport.benchOn = false
        val s = Diag.snapshot()
        val ms = SystemClock.elapsedRealtime() - m.atMs
        val gc = gcCount().let { if (it >= 0 && m.gcRuns >= 0) it - m.gcRuns else -1L }
        val r = reading(context)
        val line = format(
            stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()),
            version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?",
            name = m.name, requested = m.requested, drawn = if (m.name.startsWith("scene")) m.requested else -1,
            instanced = if (m.name.startsWith("scene")) Scene3dRenderer.lastInstanced else -1, instDraws = Scene3dRenderer.lastInstDraws,
            seconds = ms / 1000.0, s = s, gcRuns = gc, start = m.battery, end = r, extra = extra,
            bridge = BridgeSplit.line().orEmpty(), scene = GlSupport.benchLine()
        )
        save(context, line)
        return line
    }

    /** Throws away a run in progress without saving it. */
    fun cancel() { synchronized(lock) { mark = null }; GlSupport.benchOn = false }

    /** The text of one saved line. Kept apart from everything that reads the phone, so it can be tested on a computer. */
    internal fun format(
        stamp: String, version: String, name: String, requested: Int, drawn: Int, seconds: Double,
        s: Diag.Snapshot, gcRuns: Long, start: Reading, end: Reading, extra: String,
        instanced: Int = -1, instDraws: Int = 0, bridge: String = "", scene: String = "",
    ): String = buildString {
        append(stamp).append("  ").append(version).append("  ").append(name)
        if (requested > 0) {
            append(": ").append(requested).append(if (name.startsWith("gl")) " numbers a frame" else " objects")
            if (drawn in 0 until requested) append(" (").append(drawn).append(" drawn, the limit)")
            if (instanced > 0) append(" (").append(instanced).append(" drawn in ").append(instDraws).append(" instanced calls)")
        }
        append("  ").append(String.format(Locale.US, "%.1f", seconds)).append(" s")
        if (extra.isNotEmpty()) append("  ").append(extra)
        append("  |")
        if (s.frameMs.count > 0) {
            append(" frames avg ").append(f1(s.frameMs.avg)).append(" ms, p95 ").append(s.frameMs.p95).append(" ms, max ").append(s.frameMs.max)
                .append(" ms, slow ").append(f1(s.slowFramePercent)).append("% of ").append(s.frameMs.count)
        } else append(" no frames counted (the keyboard was not on screen)")
        if (s.keyHandlerUs.count > 0) {
            append(" | key handling avg ").append(f1(s.keyHandlerUs.avg / 1000.0)).append(" ms, p95 ").append(f1(s.keyHandlerUs.p95 / 1000.0))
                .append(" ms (").append(s.keyHandlerUs.count).append(" presses)")
        }
        if (s.keyToFrameMs.count > 0) append(" | press to frame p95 ").append(s.keyToFrameMs.p95).append(" ms")
        if (s.suggestionUs.count > 0) append(" | suggestions avg ").append(f1(s.suggestionUs.avg / 1000.0)).append(" ms, p95 ").append(f1(s.suggestionUs.p95 / 1000.0)).append(" ms")
        if (bridge.isNotEmpty()) append(" | ").append(bridge)
        if (scene.isNotEmpty()) append(" | ").append(scene)
        if (gcRuns >= 0) append(" | java gc ").append(gcRuns).append(" runs")
        append(" | heap ").append(s.heapUsedMb).append(" MB, PSS ").append(s.pssMb).append(" MB, native ").append(s.nativeMb).append(" MB")
        append(" | battery ").append(if (start.percent >= 0) start.percent.toString() else "?").append("% to ").append(if (end.percent >= 0) end.percent.toString() else "?").append('%')
        if (start.charging || end.charging) append(" (charging, so the drop means little)")
        append(", ").append(deg(start.tempTenthsC)).append(" to ").append(deg(end.tempTenthsC)).append(" °C")
        append(", heat level ").append(if (start.thermal >= 0) start.thermal.toString() else "?").append(" to ").append(if (end.thermal >= 0) end.thermal.toString() else "?")
    }

    private fun file(context: Context) = File(context.filesDir, FILE)

    internal fun save(context: Context, line: String) {
        runCatching {
            val f = file(context)
            val old = if (f.exists()) f.readLines() else emptyList()
            f.writeText((old + line).takeLast(MAX_LINES).joinToString("\n", postfix = "\n"))
        }
    }

    /** The saved lines, oldest first. */
    fun saved(context: Context): List<String> = runCatching {
        file(context).takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() }.orEmpty()
    }.getOrDefault(emptyList())

    fun clear(context: Context) { runCatching { file(context).delete() } }

    /** The part of the report with the saved runs; empty when there are none. */
    fun reportBlock(context: Context): String {
        val lines = saved(context)
        if (lines.isEmpty()) return ""
        // 12.2.0 beta 81: the newest rows only; the older ones stay saved on the phone (they were most of a 50 KB report)
        val shown = lines.takeLast(10)
        val head = if (lines.size > shown.size) "Benchmarks (the newest ${shown.size} of ${lines.size} saved on this phone, oldest first; the older ones stay on the phone):" else "Benchmarks (saved on this phone, oldest first):"
        return head + "\n" + shown.joinToString("\n")
    }
}
