package com.expressive.keyboard

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.view.Choreographer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Diagnostics (12.0.0 beta): numbers for every performance change. Nothing here runs while it is switched off: the cold start is two
 * clock reads, and the frame and key timings are collected only when "Collect timings" is on, and only while the keyboard is on
 * screen. A report holds timings, versions and device names; it never holds anything that was typed.
 */
internal object Diag {
    @Volatile var coldStartMs = -1L
        private set
    @Volatile var serviceStartMs = -1L
        private set
    private var serviceCreatedAt = 0L
    private var shown = false

    private val keyHandler = TimingRing()
    private val keyToFrame = TimingRing()
    private val suggestions = TimingRing()
    private val frames = TimingRing(512)
    @Volatile private var slowFrames = 0
    @Volatile private var totalFrames = 0
    @Volatile private var sampling = false
    private var lastFrameNanos = 0L
    private var describe: (() -> String)? = null

    /** What the slow-frame log writes next to a slow frame (the open panel and the language, never text). */
    fun describeWith(f: () -> String) { describe = f }

    fun serviceCreated() {
        serviceCreatedAt = SystemClock.elapsedRealtime()
    }

    /** The first time the keyboard window is on screen after the process started. */
    fun firstShown() {
        if (shown) return
        shown = true
        val now = SystemClock.elapsedRealtime()
        if (serviceCreatedAt > 0) serviceStartMs = now - serviceCreatedAt
        coldStartMs = if (Build.VERSION.SDK_INT >= 24) now - Process.getStartElapsedRealtime() else serviceStartMs
    }

    // ---- key timings

    val timing: Boolean get() = BetaPrefs.diagSampling

    /** Time spent handling one key press on the main thread, in microseconds. */
    fun keyHandled(nanos: Long) { keyHandler.add(nanos / 1000L) }

    /** How long one round of suggestions took on the suggestion thread, in microseconds (only while timings are on). */
    fun suggestionDone(nanos: Long) { if (sampling) suggestions.add(nanos / 1000L) }

    /** From the touch down of a key to the start of the next frame, in milliseconds. */
    fun keyPressed() {
        if (!sampling) return
        val t0 = SystemClock.uptimeMillis()
        Choreographer.getInstance().postFrameCallback { keyToFrame.add(SystemClock.uptimeMillis() - t0) }
    }

    // ---- frame timings (only while the keyboard is on screen and timings are on)

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!sampling) return
            val last = lastFrameNanos
            lastFrameNanos = frameTimeNanos
            // 12.1.0 alpha 5: what was counted since the last frame, taken every frame so a slow frame only holds its own work
            FrameCost.on = BetaPrefs.slowFrameLog
            val spent = FrameCost.take()
            if (last != 0L) {
                val ms = (frameTimeNanos - last) / 1_000_000L
                // a gap of a second or more is the keyboard sitting idle, not a slow frame
                if (ms in 1..999) {
                    frames.add(ms)
                    totalFrames++
                    if (ms > 32) slowFrames++
                    if (ms >= BetaPrefs.slowFrameMs) SlowFrameLog.add(ms, describe?.invoke().orEmpty() + spent.describe())
                }
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun windowShown(context: Context) {
        BetaPrefs.init(context)
        if (!timing || sampling) return
        sampling = true
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    fun windowHidden() {
        sampling = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        lastFrameNanos = 0L
    }

    fun isRunning(): Boolean = sampling

    fun reset() {
        keyHandler.clear(); keyToFrame.clear(); suggestions.clear(); frames.clear(); slowFrames = 0; totalFrames = 0
    }

    // ---- snapshot

    data class Snapshot(
        val coldStartMs: Long, val serviceStartMs: Long,
        val keyHandlerUs: TimingSummary, val keyToFrameMs: TimingSummary, val frameMs: TimingSummary, val suggestionUs: TimingSummary,
        val slowFramePercent: Double,
        val heapUsedMb: Long, val heapMaxMb: Long, val pssMb: Long, val nativeMb: Long,
        val idleLeaks: Map<String, Int>
    )

    fun snapshot(): Snapshot {
        val rt = Runtime.getRuntime()
        val mi = Debug.MemoryInfo()
        Debug.getMemoryInfo(mi)
        return Snapshot(
            coldStartMs, serviceStartMs,
            TimingSummary.of(keyHandler.snapshot()), TimingSummary.of(keyToFrame.snapshot()), TimingSummary.of(frames.snapshot()), TimingSummary.of(suggestions.snapshot()),
            if (totalFrames == 0) 0.0 else slowFrames * 100.0 / totalFrames,
            (rt.totalMemory() - rt.freeMemory()) shr 20, rt.maxMemory() shr 20, (mi.totalPss / 1024).toLong(), Debug.getNativeHeapAllocatedSize() shr 20,
            IdleAudit.leaks()
        )
    }

    private fun f1(v: Double) = String.format(Locale.US, "%.1f", v)

    /** The text that "Share diagnostic report" sends. */
    fun report(context: Context): String {
        val s = snapshot()
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
        return buildString {
            append("Expressive Keyboard Pro ").append(version).append('\n')
            append("Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append("), ")
                .append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
            append("Safe mode: ").append(SafeMode.describe(context)).append('\n')
            append('\n').append("Cold start (process to first keyboard): ").append(if (s.coldStartMs >= 0) "${s.coldStartMs} ms" else "not measured yet").append('\n')
            append("Service start to first keyboard: ").append(if (s.serviceStartMs >= 0) "${s.serviceStartMs} ms" else "not measured yet").append('\n')
            if (s.keyHandlerUs.count > 0) append("Key handling (main thread): avg ${f1(s.keyHandlerUs.avg / 1000)} ms, p95 ${f1(s.keyHandlerUs.p95 / 1000.0)} ms, max ${f1(s.keyHandlerUs.max / 1000.0)} ms (${s.keyHandlerUs.count} presses)\n")
            if (s.suggestionUs.count > 0) append("Suggestions (own thread): avg ${f1(s.suggestionUs.avg / 1000)} ms, p95 ${f1(s.suggestionUs.p95 / 1000.0)} ms, max ${f1(s.suggestionUs.max / 1000.0)} ms\n")
            if (s.keyToFrameMs.count > 0) append("Press to next frame: avg ${f1(s.keyToFrameMs.avg)} ms, p95 ${s.keyToFrameMs.p95} ms, max ${s.keyToFrameMs.max} ms\n")
            if (s.frameMs.count > 0) append("Frames: avg ${f1(s.frameMs.avg)} ms, p95 ${s.frameMs.p95} ms, slow (over 32 ms) ${f1(s.slowFramePercent)}%\n")
            append("Memory: heap ${s.heapUsedMb}/${s.heapMaxMb} MB, PSS ${s.pssMb} MB, native ${s.nativeMb} MB\n")
            if (s.idleLeaks.isNotEmpty()) append("Idle leaks (still running while hidden): ").append(s.idleLeaks.entries.joinToString { "${it.key} x${it.value}" }).append('\n')
            UpdateHealth.lastReport(context)?.let { append('\n').append("Update health check:\n").append(it).append('\n') }
            val slow = SlowFrameLog.read(context, 20)
            if (slow.isNotBlank()) append('\n').append("Slow frames (newest last):\n").append(slow).append('\n')
            CrashLog.read(context)?.let { append('\n').append("Last crash:\n").append(it.take(4000)).append('\n') }
        }
    }

    fun share(context: Context) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Expressive Keyboard Pro diagnostic report")
            putExtra(Intent.EXTRA_TEXT, report(context))
        }
        val chooser = Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(chooser) }
    }
}

/** A local list of slow frames: time, length, and which panel was open. Never sent anywhere, never holds typed text. Capped at 64 KB. */
/**
 * 12.1.0 alpha 5: what the work between two frames was made of, so a slow frame in the log says more than the open panel.
 * Counting is on only while the slow-frame log is on. The plugin calls run on the keyboard thread, the GL draws on the GL thread,
 * so the numbers are kept under one lock (a few updates a frame, never contended for long).
 */
internal object FrameCost {
    @Volatile @JvmField var on = false
    private val lock = Any()
    private var pluginMs = 0L
    private var pluginCalls = 0
    private var topMs = 0L
    private var topWhat = ""
    private var glDraws = 0
    private var glMaxNs = 0L
    private var sceneNs = 0L
    private var uploadNs = 0L
    private var lastGc = -1L

    class Snap(
        val pluginMs: Long, val pluginCalls: Int, val topMs: Long, val topWhat: String,
        val glDraws: Int, val glMaxMs: Long, val sceneMs: Long, val uploadMs: Long, val gcRuns: Long,
    ) {
        /** The text added to a slow-frame line: plugins, GL, the Lua heap and Java collections. */
        fun describe(): String {
            if (!on) return ""
            val b = StringBuilder("  |")
            b.append(" plugins ").append(pluginMs).append(" ms in ").append(pluginCalls).append(" calls")
            if (topMs > 0) b.append(" (longest ").append(topMs).append(" ms ").append(topWhat).append(')')
            b.append(" | gl ").append(glDraws).append(" draws, longest ").append(glMaxMs).append(" ms")
            if (sceneMs > 0 || uploadMs > 0) b.append(" (scene ").append(sceneMs).append(", mesh upload ").append(uploadMs).append(')')
            val luaKb = runCatching { ScriptHost.luaMemoryKb() }.getOrDefault(0L)
            if (luaKb > 0) b.append(" | lua ").append(luaKb / 1024).append(" MB")
            if (gcRuns > 0) b.append(" | java gc +").append(gcRuns)
            return b.toString()
        }
    }

    fun plugin(id: String, ms: Long, what: String) {
        synchronized(lock) {
            pluginMs += ms
            pluginCalls++
            if (ms > topMs) { topMs = ms; topWhat = if (what.isEmpty()) id else "$id $what" }
        }
    }

    /** One pass of the GL thread, in nanoseconds. */
    fun gl(ns: Long) { synchronized(lock) { glDraws++; if (ns > glMaxNs) glMaxNs = ns } }
    fun scene(ns: Long) { synchronized(lock) { sceneNs += ns } }
    fun upload(ns: Long) { synchronized(lock) { uploadNs += ns } }

    fun take(): Snap {
        if (!on) { lastGc = -1L; return EMPTY }
        val gc = runCatching { android.os.Debug.getRuntimeStat("art.gc.gc-count").toLong() }.getOrDefault(-1L)
        val runs = if (gc >= 0 && lastGc >= 0) gc - lastGc else 0L
        lastGc = gc
        synchronized(lock) {
            val s = Snap(pluginMs, pluginCalls, topMs, topWhat, glDraws, glMaxNs / 1_000_000L, sceneNs / 1_000_000L, uploadNs / 1_000_000L, runs)
            pluginMs = 0L; pluginCalls = 0; topMs = 0L; topWhat = ""
            glDraws = 0; glMaxNs = 0L; sceneNs = 0L; uploadNs = 0L
            return s
        }
    }

    private val EMPTY = Snap(0, 0, 0, "", 0, 0, 0, 0, 0)
}

internal object SlowFrameLog {
    private const val FILE = "slow_frames.log"
    private const val MAX_BYTES = 64 * 1024
    private val pending = ArrayList<String>()
    private var appContext: Context? = null
    private var lastWrite = 0L

    fun attach(context: Context) { appContext = context.applicationContext }

    fun add(ms: Long, what: String) {
        if (!BetaPrefs.slowFrameLog) return
        val line = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()) + "  " + ms + " ms" + (if (what.isNotEmpty()) "  $what" else "")
        synchronized(pending) {
            pending += line
            // one line per 250 ms at most: a stretch of slow frames is one event, not hundreds of lines
            val now = SystemClock.uptimeMillis()
            if (now - lastWrite < 250L && pending.size > 1) { pending.removeAt(pending.size - 1); return }
            lastWrite = now
        }
        val ctx = appContext ?: return
        BackgroundBatch.post("slow-frame-log") { flush(ctx) }
    }

    private fun file(ctx: Context) = File(ctx.filesDir, FILE)

    fun flush(ctx: Context) {
        val lines = synchronized(pending) { pending.toList().also { pending.clear() } }
        if (lines.isEmpty()) return
        runCatching {
            val f = file(ctx)
            f.appendText(lines.joinToString("\n", postfix = "\n"))
            if (f.length() > MAX_BYTES) {
                val keep = f.readLines().takeLast(300)
                f.writeText(keep.joinToString("\n", postfix = "\n"))
            }
        }
    }

    fun read(ctx: Context, last: Int): String = runCatching {
        file(ctx).takeIf { it.exists() }?.readLines()?.takeLast(last)?.joinToString("\n").orEmpty()
    }.getOrDefault("")

    fun clear(ctx: Context) {
        synchronized(pending) { pending.clear() }
        runCatching { file(ctx).delete() }
    }
}
