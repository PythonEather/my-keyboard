package com.expressive.keyboard

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.inputmethodservice.InputMethodService
import android.os.HandlerThread
import android.os.Looper
import android.view.Choreographer
import android.view.FrameMetrics
import android.view.Window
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
    /** 12.1.0 alpha 18: from the moment Android asked for the keyboard view to the first time the keyboard was on screen: the wait the keyboard itself causes. -1 = not measured yet. */
    @Volatile var readyMs = -1L
        private set
    private var serviceCreatedAt = 0L
    private var createDoneAt = 0L
    private var viewAskedAt = 0L
    private var shownAt = 0L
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
        // only the first one: createDone() also keeps the first, and a restarted service gave a negative onCreate time
        if (serviceCreatedAt == 0L) serviceCreatedAt = SystemClock.elapsedRealtime()
    }

    /** 12.1.0 alpha 6: the end of onCreate, and the first time Android asks for the keyboard view: they split the service start into work and waiting. */
    fun createDone() {
        if (createDoneAt == 0L) createDoneAt = SystemClock.elapsedRealtime()
        StartProbe.createDone()
    }
    fun inputViewRequested() {
        if (viewAskedAt == 0L) viewAskedAt = SystemClock.elapsedRealtime()
        StartProbe.end()
    }

    /** Where the service start went: our onCreate, Android waiting before it asked for the view, and building and showing the view. */
    fun startupSplit(): String? {
        if (serviceCreatedAt == 0L || createDoneAt == 0L || viewAskedAt == 0L || shownAt == 0L) return null
        return "  of which onCreate ${createDoneAt - serviceCreatedAt} ms, then ${viewAskedAt - createDoneAt} ms until Android asked for the keyboard view, then ${shownAt - viewAskedAt} ms to show it"
    }

    /** The first time the keyboard window is on screen after the process started. */
    fun firstShown() {
        if (shown) return
        shown = true
        val now = SystemClock.elapsedRealtime()
        shownAt = now
        if (serviceCreatedAt > 0) serviceStartMs = now - serviceCreatedAt
        if (viewAskedAt > 0) readyMs = now - viewAskedAt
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
            beatMs = SystemClock.uptimeMillis()
            if (SystemClock.elapsedRealtime() - pssAtMs > 5000L) refreshMemory()
            val last = lastFrameNanos
            lastFrameNanos = frameTimeNanos
            // 12.1.0 alpha 5: what was counted since the last frame, taken every frame so a slow frame only holds its own work
            FrameCost.on = BetaPrefs.slowFrameLog
            SceneCallStats.on = true   // sampling means "Collect timings" is on and the keyboard is on screen
            val gapMs = if (last != 0L) (frameTimeNanos - last) / 1_000_000L else 0L
            // alpha 7: the Java collection count is read only for a frame that will be logged, not 60 times a second
            val spent = FrameCost.take(gapMs in 1..999 && gapMs >= BetaPrefs.slowFrameMs)
            if (last != 0L) {
                val ms = gapMs
                if (ms > 0) PlayStats.frame(ms)
                // a gap of a second or more is the keyboard sitting idle, not a slow frame
                if (ms in 1..999) {
                    frames.add(ms)
                    DeepProfile.frame(ms)
                    totalFrames++
                    if (ms > 32) slowFrames++
                    if (ms >= BetaPrefs.slowFrameMs) {
                        SlowFrameLog.add(ms, describe?.invoke().orEmpty() + spent.describe())
                        FrameCost.noteSlow(spent, ms)
                    }
                }
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun windowShown(context: Context) {
        BetaPrefs.init(context)
        DeepProfile.shown()
        if (!timing || sampling) return
        sampling = true
        lastFrameNanos = 0L
        beatMs = SystemClock.uptimeMillis()
        Choreographer.getInstance().postFrameCallback(frameCallback)
        if (BetaPrefs.slowFrameLog) startUiTrace((context as? InputMethodService)?.window?.window)
    }

    // ---- 12.1.0 alpha 6: what the UI thread did (only while the slow-frame log is on and the keyboard is on screen)

    private var metricsWindow: Window? = null
    private var metricsThread: HandlerThread? = null
    /** Time of the last frame the main thread started; the stall sampler reads it. 0 = not watching. */
    @Volatile private var beatMs = 0L
    @Volatile private var stallOn = false
    private var stallThread: Thread? = null

    private val metricsListener = Window.OnFrameMetricsAvailableListener { _, fm, _ ->
        val total = fm.getMetric(FrameMetrics.TOTAL_DURATION)
        if (DeepProfile.on) {
            DeepProfile.metrics(
                total, fm.getMetric(FrameMetrics.INPUT_HANDLING_DURATION), fm.getMetric(FrameMetrics.ANIMATION_DURATION),
                fm.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION), fm.getMetric(FrameMetrics.DRAW_DURATION),
                fm.getMetric(FrameMetrics.SYNC_DURATION), fm.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION),
                fm.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION), fm.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION)
            )
        }
        if (FrameCost.on && total >= 8_000_000L) {
            FrameCost.ui(
                total, fm.getMetric(FrameMetrics.INPUT_HANDLING_DURATION), fm.getMetric(FrameMetrics.ANIMATION_DURATION),
                fm.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION), fm.getMetric(FrameMetrics.DRAW_DURATION),
                fm.getMetric(FrameMetrics.SYNC_DURATION), fm.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION),
                fm.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION), fm.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION)
            )
        }
    }

    /**
     * 12.1.0 alpha 7: replaces the message log of alpha 6, which built two strings for every message the main thread ran.
     * This thread sleeps; only when the main thread has not started a frame for 50 ms does it look at the main thread's stack
     * (at most 4 looks per stall) and keep the top lines, so a long frame in the log says which function was running.
     */
    private fun startStallSampler() {
        if (stallThread != null) return
        stallOn = true
        val main = Looper.getMainLooper().thread
        stallThread = Thread({
            var looks = 0
            while (stallOn) {
                try { Thread.sleep(40L) } catch (_: InterruptedException) { break }
                val beat = beatMs
                if (beat == 0L || !FrameCost.on) { looks = 0; continue }
                val stuck = SystemClock.uptimeMillis() - beat
                if (stuck in 50L..3000L) {
                    if (looks < 4) { looks++; FrameCost.stall(stuck, summarize(main.stackTrace)) }
                } else looks = 0
            }
        }, "diag-stall").also { it.isDaemon = true; it.priority = Thread.MIN_PRIORITY; it.start() }
    }

    private fun stopStallSampler() {
        stallOn = false
        stallThread?.interrupt()
        stallThread = null
    }

    /** The top frame and up to three frames of the keyboard's own code, short names with line numbers. */
    private fun summarize(st: Array<StackTraceElement>): String {
        if (st.isEmpty()) return "?"
        fun f(e: StackTraceElement) = e.className.substringAfterLast('.') + "." + e.methodName + (if (e.lineNumber > 0) ":" + e.lineNumber else "")
        val b = StringBuilder(f(st[0]))
        var n = 0
        for (e in st) {
            if (n >= 3) break
            if (e !== st[0] && e.className.startsWith("com.expressive.keyboard")) { b.append(" <- ").append(f(e)); n++ }
        }
        return b.toString()
    }

    private fun startUiTrace(window: Window?) {
        runCatching {
            if (window != null && metricsWindow == null) {
                val thread = metricsThread ?: HandlerThread("diag-metrics").also { it.start(); metricsThread = it }
                window.addOnFrameMetricsAvailableListener(metricsListener, android.os.Handler(thread.looper))
                metricsWindow = window
            }
            startStallSampler()
        }
    }

    private fun stopUiTrace() {
        runCatching {
            metricsWindow?.removeOnFrameMetricsAvailableListener(metricsListener)
            stopStallSampler()
        }
        metricsWindow = null
    }

    fun windowHidden() {
        sampling = false
        SceneCallStats.on = false
        beatMs = 0L
        stopUiTrace()
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        lastFrameNanos = 0L
    }

    /**
     * 12.1.0 beta 24: the game Activity is on screen. The keyboard window is hidden (and was not told to stop the timings), so the slow-frame log
     * and the stall sampler move to the game window. Frame timings go on as they were.
     */
    fun gameWindowShown(context: Context, window: Window) {
        BetaPrefs.init(context)
        if (!timing) return
        stopUiTrace()
        if (!sampling) {
            sampling = true
            lastFrameNanos = 0L
            beatMs = SystemClock.uptimeMillis()
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
        if (BetaPrefs.slowFrameLog) startUiTrace(window)
    }

    fun isRunning(): Boolean = sampling

    fun reset() {
        keyHandler.clear(); keyToFrame.clear(); suggestions.clear(); frames.clear(); slowFrames = 0; totalFrames = 0; PlayStats.reset(); GlPlayStats.reset(); PerfRecorder.reset(); FrameCost.resetSummary(); BridgeSplit.reset(); LuaHostStats.reset(); SceneCallStats.reset(); runCatching { ScriptHost.luaProfileReset() }; runCatching { ScriptHost.luaGcReset() }
    }

    // ---- snapshot

    data class Snapshot(
        val coldStartMs: Long, val serviceStartMs: Long,
        val keyHandlerUs: TimingSummary, val keyToFrameMs: TimingSummary, val frameMs: TimingSummary, val suggestionUs: TimingSummary,
        val slowFramePercent: Double,
        val heapUsedMb: Long, val heapMaxMb: Long, val pssMb: Long, val nativeMb: Long,
        val idleLeaks: Map<String, Int>
    )

    // 12.1.0 alpha 16: the PSS read walks /proc and took 219 ms on the main thread of the Redmi 9C when a benchmark ended. It is read
    // on a helper thread now (every 5 s while timings run, and at the start of a benchmark), and a snapshot uses the last value.
    @Volatile private var pssKb = -1L
    @Volatile private var pssAtMs = 0L
    private val memoryBusy = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun readPss() {
        val mi = Debug.MemoryInfo()
        Debug.getMemoryInfo(mi)
        pssKb = mi.totalPss.toLong()
        pssAtMs = SystemClock.elapsedRealtime()
    }

    fun refreshMemory() {
        if (!memoryBusy.compareAndSet(false, true)) return
        Thread {
            try { readPss() } catch (_: Throwable) {} finally { memoryBusy.set(false) }
        }.also { it.isDaemon = true; it.priority = Thread.MIN_PRIORITY }.start()
    }

    private fun pssMb(): Long {
        // never read yet (the page was opened before any timing ran): read once here, this is a tap and not a benchmark end
        if (pssKb < 0L) readPss()
        else if (SystemClock.elapsedRealtime() - pssAtMs > 5000L) refreshMemory()
        return pssKb / 1024
    }

    fun snapshot(): Snapshot {
        val rt = Runtime.getRuntime()
        return Snapshot(
            coldStartMs, serviceStartMs,
            TimingSummary.of(keyHandler.snapshot()), TimingSummary.of(keyToFrame.snapshot()), TimingSummary.of(frames.snapshot()), TimingSummary.of(suggestions.snapshot()),
            if (totalFrames == 0) 0.0 else slowFrames * 100.0 / totalFrames,
            (rt.totalMemory() - rt.freeMemory()) shr 20, rt.maxMemory() shr 20, pssMb(), Debug.getNativeHeapAllocatedSize() shr 20,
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
            append("Hold Enter (last): ").append(HoldEnterLog.last).append('\n')
            append(GlGlass.report()).append('\n')
            append(VideoBlurPipe.report()).append('\n')
            append(LiveVideoView.report()).append('\n')
            // 12.2.0 beta 81: what is wrong and what to change, read from the recorders below (the details follow it)
            ReportDiagnosis.block(context)?.let { append('\n').append(it).append("\n\n") }
            append("===== STARTUP AND TYPING =====\n")
            append('\n').append("Keyboard ready after Android asked for it: ").append(if (readyMs >= 0) "$readyMs ms" else "not measured yet").append('\n')
            append("Cold start (process to first keyboard): ").append(if (s.coldStartMs >= 0) "${s.coldStartMs} ms" else "not measured yet").append('\n')
            append("Service start to first keyboard: ").append(if (s.serviceStartMs >= 0) "${s.serviceStartMs} ms" else "not measured yet").append('\n')
            append("(The two lines above include the time before Android asked for the keyboard, for example while Settings or another app was in front. Only \"Keyboard ready\" is time the keyboard needs.)\n")
            startupSplit()?.let { append(it).append('\n') }
            append(StartProbe.report(context)).append('\n')
            WindowTrace.report()?.let { append(it).append('\n') }
            if (s.keyHandlerUs.count > 0) append("Key handling (main thread): avg ${f1(s.keyHandlerUs.avg / 1000)} ms, p95 ${f1(s.keyHandlerUs.p95 / 1000.0)} ms, max ${f1(s.keyHandlerUs.max / 1000.0)} ms (${s.keyHandlerUs.count} presses)\n")
            if (s.suggestionUs.count > 0) append("Suggestions (own thread): avg ${f1(s.suggestionUs.avg / 1000)} ms, p95 ${f1(s.suggestionUs.p95 / 1000.0)} ms, max ${f1(s.suggestionUs.max / 1000.0)} ms\n")
            if (s.keyToFrameMs.count > 0) append("Press to next frame: avg ${f1(s.keyToFrameMs.avg)} ms, p95 ${s.keyToFrameMs.p95} ms, max ${s.keyToFrameMs.max} ms\n")
            if (s.frameMs.count > 0) append("Frames: avg ${f1(s.frameMs.avg)} ms, p95 ${s.frameMs.p95} ms, slow (over 32 ms) ${f1(s.slowFramePercent)}%\n")
            append("\n===== GAME SCREEN, PLUGINS AND LUA =====\n")
            PlayStats.line()?.let { append(it).append('\n') }
            FrameCost.summary()?.let { append(it).append('\n') }
            BridgeSplit.line()?.let { append(it).append('\n') }
            LuaHostStats.line()?.let { append(it).append('\n') }
            LuaHostStats.partsLine()?.let { append(it).append('\n') }
            LuaHostStats.slowLine()?.let { append(it).append('\n') }
            runCatching { luaCollectorLines() }.getOrNull()?.let { append(it).append('\n') }
            runCatching { ScriptHost.luaProfileReport() }.getOrNull()?.let { append(it).append('\n') }
            SceneCallStats.line().takeIf { it.isNotEmpty() }?.let { append(it).append('\n') }
            append(TextReads.summary()).append('\n')
            ScriptHost.loadTimesLine()?.let { append(it).append('\n') }
            append("Memory: heap ${s.heapUsedMb}/${s.heapMaxMb} MB, PSS ${s.pssMb} MB, native ${s.nativeMb} MB\n")
            for (x in RunMarker.reportLines(context)) append(x).append('\n')
            GlThreadPriority.line()?.let { append(it).append('\n') }
            SceneShaderApplied.line()?.let { append(it).append('\n') }
            append(GlTier.line()).append('\n')
            if (BetaPrefs.sceneFullRes) append("Full resolution switch is ON: PocketLight scenes are drawn at 100% (layer scale 1, no resolution step down, tier frozen); other 3D layers are unchanged\n")
            GlPlayStats.line()?.let { append(it).append('\n') }
            PerfRecorder.reportBlock()?.let { append("\n===== 3D FRAMES (flight recorder) =====\n").append(it).append("\n\n") }
            LiveMonitor.reportBlock()?.let { append("===== THE PHONE (live monitor) =====\n").append(it).append("\n\n") }
            PerfTicks.reportBlock()?.let { append("===== SCRIPT TICKS =====\n").append(it).append("\n\n") }
            append("===== MEMORY, LOADS AND BACKUP =====\n")
            append(PluginMemory.reportBlock()).append("\n")
            append(pluginFilesHeldLine()).append("\n\n")
            append("3D batching (beta 60, always on since beta 63): sorted by material, material buffer ").append(Scene3dRenderer.materialBuffer).append("\n")
            MeshOptimizeStats.line()?.let { append(it).append('\n') }
            PackStore.line()?.let { append(it).append('\n') }
            Scene3dRenderer.mergeLine?.let { append(it).append('\n') }
            Scene3dRenderer.prepLine?.let { append(it).append('\n') }
            append("3D fast lane for moving objects: ").append(if (BetaPrefs.sceneFastLane) "on" else "off")
                .append(", drawing copies used again: ").append(SceneObject.reusedCopies).append('\n')
            Scene3dRenderer.spriteLine?.let { append(it).append('\n') }
            Scene3dRenderer.stageLine?.let { append(it) }
            PackStore.pictureLine()?.let { append(it).append('\n') }
            ShaderTimes.line()?.let { append(it).append('\n') }
            PluginPhysics.line()?.let { append(it).append('\n') }
            GlViewKind.line()?.let { append(it).append('\n') }
            GlPacing.line()?.let { append(it).append('\n') }
            GlSurfaceProbe.line()?.let { append(it).append('\n') }
            GameHost.line()?.let { append(it).append('\n') }
            DictLoadStats.lines().takeIf { it.isNotEmpty() }?.let { l ->
                append("Word lists (this run):\n")
                for (x in l) append("  ").append(x).append('\n')
            }
            runCatching { AutoBackup.reportLine(context) }.getOrNull()?.let { append(it).append('\n') }
            // 12.3.0 beta 10: the numbers of a game that ran in its own process are kept in a file by that process
            if (!GameProc.isGame) GameSessions.reportText(context)?.let { append(it) }
            append("\n===== EARLIER RUNS AND HISTORY =====\n")
            append(Bench.nowLine(context)).append('\n')
            DeepProfile.report(context)?.let { append('\n').append(it).append('\n') }
            if (s.idleLeaks.isNotEmpty()) append("Idle leaks (still running while hidden): ").append(s.idleLeaks.entries.joinToString { "${it.key} x${it.value}" }).append('\n')
            Bench.reportBlock(context).takeIf { it.isNotEmpty() }?.let { append('\n').append(it).append('\n') }
            UpdateHealth.lastReport(context)?.let { append('\n').append("Update health check:\n").append(it).append('\n') }
            val slow = SlowFrameLog.readReport(context)
            if (slow.isNotBlank()) append('\n').append("Slow frames (10 longest and 10 newest, oldest first):\n").append(slow).append('\n')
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

/**
 * 12.1.0 alpha 12: how long the keyboard's questions to the typing app take on the helper thread (they used to block the main
 * thread). Counted only while "Collect timings" is on; a few numbers, no text.
 */
internal object TextReads {
    private val count = java.util.concurrent.atomic.AtomicInteger()
    private val totalMs = java.util.concurrent.atomic.AtomicLong()
    private val maxMs = java.util.concurrent.atomic.AtomicLong()

    /** Questions that still run on the main thread: per asking function, how many, the sum and the longest. */
    private class Site { var n = 0; var sum = 0L; var max = 0L }
    private val sites = HashMap<String, Site>()

    /** 12.1.0 beta 2: which question was the slowest (a kind or a function name, and the app that was asked), so a 4 s stall can be traced. */
    @Volatile private var maxWho = ""

    fun helper(ms: Long, who: String = "") {
        if (!Diag.timing) return
        count.incrementAndGet()
        totalMs.addAndGet(ms)
        var m = maxMs.get()
        while (ms > m && !maxMs.compareAndSet(m, ms)) m = maxMs.get()
        if (who.isNotEmpty() && ms >= maxMs.get()) maxWho = who
    }

    /** A question asked on the main thread by [site] (a function name) that took [ms]. */
    fun main(site: String, ms: Long) {
        if (!Diag.timing) return
        synchronized(sites) {
            val e = sites.getOrPut(site) { Site() }
            e.n++
            e.sum += ms
            if (ms > e.max) e.max = ms
        }
    }

    fun summary(): String {
        val n = count.get()
        val state = if (BetaPrefs.askOffThread) "helper thread on" else "helper thread OFF (those questions block the main thread)"
        val helperLine = if (n == 0) "Text from the typing app: $state, no helper questions counted"
        else "Text from the typing app: $state, $n helper questions, avg ${totalMs.get() / n} ms, max ${maxMs.get()} ms" +
            (if (maxWho.isNotEmpty()) " (slowest: $maxWho)" else "")
        val top = synchronized(sites) { sites.entries.sortedByDescending { it.value.sum }.take(6).map { "${it.key} x${it.value.n} avg ${it.value.sum / it.value.n} ms max ${it.value.max} ms" } }
        return if (top.isEmpty()) helperLine else helperLine + "\nStill asked on the main thread (by function): " + top.joinToString("; ")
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
    private var uiTotalNs = 0L
    private var uiParts = ""
    private var mainMs = 0L
    private var mainWhat = ""
    private var slowCount = 0
    private var slowPlugin = 0
    private var slowGl = 0
    private var slowUi = 0
    private var slowNone = 0
    @Volatile private var glScalePct = 0

    class Snap(
        val pluginMs: Long, val pluginCalls: Int, val topMs: Long, val topWhat: String,
        val glDraws: Int, val glMaxMs: Long, val sceneMs: Long, val uploadMs: Long, val gcRuns: Long,
        val uiMs: Long = 0L, val uiParts: String = "", val mainMs: Long = 0L, val mainWhat: String = "",
        val bridge: String = "", val glScale: Int = 0,
    ) {
        /** The text added to a slow-frame line: plugins, GL, the Lua heap and Java collections. */
        fun describe(): String {
            if (!on) return ""
            val b = StringBuilder("  |")
            b.append(" plugins ").append(pluginMs).append(" ms in ").append(pluginCalls).append(" calls")
            if (topMs > 0) b.append(" (longest ").append(topMs).append(" ms ").append(topWhat).append(')')
            if (bridge.isNotEmpty()) b.append(" [").append(bridge).append(']')
            b.append(" | gl ").append(glDraws).append(" draws, longest ").append(glMaxMs).append(" ms")
            if (sceneMs > 0 || uploadMs > 0) b.append(" (scene ").append(sceneMs).append(", mesh upload ").append(uploadMs).append(')')
            if (glScale > 0) b.append(" at ").append(glScale).append("% resolution")
            if (uiMs > 0) b.append(" | ui frame ").append(uiMs).append(" ms (").append(uiParts).append(')')
            if (mainMs > 0) b.append(" | main thread stuck ").append(mainMs).append(" ms at: ").append(mainWhat)
            val luaKb = runCatching { ScriptHost.luaMemoryKb() }.getOrDefault(0L)
            if (luaKb > 0) {
                b.append(" | lua ").append(luaKb / 1024).append(" MB")
                val top = runCatching { ScriptHost.luaMemoryTop() }.getOrDefault("")
                if (top.isNotEmpty()) b.append(" (biggest: ").append(top).append(')')
                // 12.1.0 alpha 28: the Lua collector's time since the previous slow-frame line, to tell its pauses from the plugin's own work
                val gc = runCatching { ScriptHost.luaGcSummary() }.getOrDefault("")
                if (gc.isNotEmpty()) b.append(" | lua gc ").append(gc)
            }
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

    /** The longest frame of the keyboard window since the last frame, split into its phases (FrameMetrics, nanoseconds). */
    fun ui(total: Long, input: Long, anim: Long, measure: Long, draw: Long, sync: Long, issue: Long, swap: Long, delay: Long) {
        synchronized(lock) {
            if (total > uiTotalNs) {
                uiTotalNs = total
                uiParts = "input ${input / 1_000_000L}, anim ${anim / 1_000_000L}, measure ${measure / 1_000_000L}, draw ${draw / 1_000_000L}, sync ${sync / 1_000_000L}, issue ${issue / 1_000_000L}, swap ${swap / 1_000_000L}, delay ${delay / 1_000_000L}"
            }
        }
    }

    /** The main thread has not started a frame for ms; what it was running at that moment (a few looks per stall, no repeats). */
    fun stall(ms: Long, where: String) {
        synchronized(lock) {
            if (ms > mainMs) mainMs = ms
            if (mainWhat.length < 600 && !mainWhat.contains(where)) mainWhat = if (mainWhat.isEmpty()) where else "$mainWhat ; $where"
        }
    }

    /** Counts the cause of a slow frame; a frame can have more than one. */
    fun noteSlow(s: Snap, frameMs: Long) {
        if (!on) return
        synchronized(lock) {
            slowCount++
            // beta 91: 12 ms of plugins did not cause a 400 ms frame
            val plugin = s.pluginMs >= 10L && s.pluginMs * 4L >= frameMs
            val gl = s.glMaxMs >= 20L
            val ui = s.uiMs >= 20L || s.mainMs >= 20L
            if (plugin) slowPlugin++
            if (gl) slowGl++
            if (ui) slowUi++
            if (!plugin && !gl && !ui) slowNone++
        }
    }

    fun resetSummary() { synchronized(lock) { slowCount = 0; slowPlugin = 0; slowGl = 0; slowUi = 0; slowNone = 0 } }

    /** One line for the report: what the slow frames of this session had in them. */
    fun summary(): String? = synchronized(lock) {
        if (slowCount == 0) return null
        fun pct(n: Int) = (100 * n + slowCount / 2) / slowCount
        "Slow frames by cause ($slowCount, a frame can have more than one): plugins 10 ms or more and a quarter of the frame ${pct(slowPlugin)}%, GL pass 20 ms or more ${pct(slowGl)}%, UI thread 20 ms or more ${pct(slowUi)}%, none of these ${pct(slowNone)}%"
    }

    /** One pass of the GL thread, in nanoseconds. */
    fun gl(ns: Long) { synchronized(lock) { glDraws++; if (ns > glMaxNs) glMaxNs = ns } }
    fun scene(ns: Long) { synchronized(lock) { sceneNs += ns } }
    /** 12.1.0 beta 22: the resolution the GL layer drew its last frame at, as a share of its full size (the governor and the heat lower it). */
    fun glScale(v: Float) { glScalePct = (v * 100f + 0.5f).toInt() }
    fun upload(ns: Long) { synchronized(lock) { uploadNs += ns } }

    /** readGc: count the Java collections since the last logged frame (a string lookup, so only for a frame that is logged). */
    fun take(readGc: Boolean = false): Snap {
        if (!on) { lastGc = -1L; return EMPTY }
        var runs = 0L
        if (readGc) {
            val gc = runCatching { android.os.Debug.getRuntimeStat("art.gc.gc-count").toLong() }.getOrDefault(-1L)
            if (gc >= 0 && lastGc >= 0) runs = gc - lastGc
            lastGc = gc
        }
        synchronized(lock) {
            val s = Snap(
                pluginMs, pluginCalls, topMs, topWhat, glDraws, glMaxNs / 1_000_000L, sceneNs / 1_000_000L, uploadNs / 1_000_000L, runs,
                uiTotalNs / 1_000_000L, uiParts, mainMs, mainWhat, BridgeSplit.takeFrame(), glScalePct
            )
            pluginMs = 0L; pluginCalls = 0; topMs = 0L; topWhat = ""
            glDraws = 0; glMaxNs = 0L; sceneNs = 0L; uploadNs = 0L
            uiTotalNs = 0L; uiParts = ""; mainMs = 0L; mainWhat = ""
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

    /** The report's list: the 10 longest and the 10 newest of the last 300 lines, in the order they were written. */
    fun readReport(ctx: Context): String = runCatching {
        val lines = file(ctx).takeIf { it.exists() }?.readLines()?.takeLast(300).orEmpty()
        if (lines.size <= 20) return@runCatching lines.joinToString("\n")
        fun msOf(l: String) = Regex("""^\S+ \S+\s+(\d+) ms""").find(l)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val keep = HashSet<Int>()
        lines.indices.sortedByDescending { msOf(lines[it]) }.take(10).forEach { keep += it }
        for (i in lines.size - 10 until lines.size) keep += i
        lines.indices.filter { it in keep }.joinToString("\n") { lines[it] }
    }.getOrDefault("")

    fun read(ctx: Context, last: Int): String = runCatching {
        file(ctx).takeIf { it.exists() }?.readLines()?.takeLast(last)?.joinToString("\n").orEmpty()
    }.getOrDefault("")

    fun clear(ctx: Context) {
        synchronized(pending) { pending.clear() }
        runCatching { file(ctx).delete() }
    }
}

/**
 * 12.1.0 beta 38: the frames of the keyboard's main thread while a game screen is open, the first 30 seconds of each open skipped
 * (the world loads then; Phase 0 of the PocketLight plan judges loading on its own). The "Frames:" line mixes typing, the keyboard's own
 * screens, loading and play, so it cannot say whether play alone is smooth. Every gap between frames counts here, also one of a second
 * or more. The 95th percentile comes from a count per millisecond, so nothing grows however long the game runs.
 */
internal object PlayStats {
    private const val SKIP_MS = 30_000L
    private val lock = Any()
    private val perMs = IntArray(1000)   // frames per gap in ms; a longer gap goes into the last slot
    private var count = 0
    private var sumMs = 0L
    private var maxMs = 0L
    private var slow = 0
    private var over50 = 0
    private var over100 = 0
    private var opens = 0
    private var lastLaunch = 0L
    // 12.1.0 beta 39: the Lua collector's totals at the first counted frame and (read at most once a second) at the latest one, to say what the collector used during play
    private var gcFirst: LongArray? = null
    private var gcLast: LongArray? = null
    private var gcFirstAt = 0L
    private var gcLastAt = 0L

    /** What the Lua collector used between the first and the latest counted play frame, as [nanoseconds, steps, milliseconds of wall time]; null when unknown. */
    fun gcInPlay(): LongArray? = synchronized(lock) {
        val a = gcFirst ?: return null
        val b = gcLast ?: return null
        val ns = b[0] - a[0]
        val steps = b[1] - a[1]
        if (ns < 0L || steps < 0L || gcLastAt <= gcFirstAt) return null
        longArrayOf(ns, steps, gcLastAt - gcFirstAt)
    }

    /** One frame gap in ms, from the main thread's frame callback. */
    fun frame(ms: Long) {
        if (!GameHost.attached) return
        val launch = GameHost.launchAt
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            if (launch != lastLaunch) { lastLaunch = launch; opens++ }
            if (now - launch < SKIP_MS) return
            if (gcFirst == null) {
                gcFirst = runCatching { ScriptHost.luaGcTotals() }.getOrNull()
                gcFirstAt = now
                gcLast = gcFirst
                gcLastAt = now
            } else if (now - gcLastAt >= 1000L) {
                runCatching { ScriptHost.luaGcTotals() }.getOrNull()?.let { gcLast = it; gcLastAt = now }
            }
            count++
            sumMs += ms
            if (ms > maxMs) maxMs = ms
            perMs[if (ms > 999L) 999 else ms.toInt()]++
            if (ms > 32) slow++
            if (ms > 50) over50++
            if (ms > 100) over100++
        }
    }

    fun reset() {
        synchronized(lock) {
            java.util.Arrays.fill(perMs, 0)
            count = 0; sumMs = 0L; maxMs = 0L; slow = 0; over50 = 0; over100 = 0; opens = 0; lastLaunch = 0L
            gcFirst = null; gcLast = null; gcFirstAt = 0L; gcLastAt = 0L
        }
    }

    /** The report line; null until a game screen has been open for more than 30 seconds. */
    fun line(): String? = synchronized(lock) {
        if (count == 0) return null
        var p95 = 0
        var seen = 0
        val want = (count * 95L + 99L) / 100L
        for (i in perMs.indices) {
            seen += perMs[i]
            if (seen >= want) { p95 = i; break }
        }
        fun f1(v: Double) = String.format(java.util.Locale.US, "%.1f", v)
        "Play only (game screen open, first 30 s of each open skipped, $opens open(s)): $count frames in ${f1(sumMs / 1000.0)} s, " +
            "avg ${f1(sumMs.toDouble() / count)} ms, p95 $p95 ms, slow (over 32 ms) ${f1(slow * 100.0 / count)}%, " +
            "over 50 ms $over50, over 100 ms $over100, longest $maxMs ms"
    }
}

/**
 * 12.1.0 beta 39: the "Lua collector" lines of the report: the mode (incremental, or generational with the switch in Performance (beta)),
 * what the collector used in the whole run, and what it used during play (from the first counted play frame to the latest one, read at
 * most once a second). Null without a Lua plugin.
 */
internal fun luaCollectorLines(): String? {
    val mode = ScriptHost.luaGcMode() ?: return null
    val t = ScriptHost.luaGcTotals() ?: return null
    fun ms(ns: Long) = String.format(java.util.Locale.US, "%.0f", ns / 1.0e6)
    val sb = StringBuilder("Lua collector: ").append(mode).append(", whole run ").append(ms(t[0])).append(" ms in ").append(t[1])
        .append(" steps (longest step ").append(String.format(java.util.Locale.US, "%.1f", t[2] / 1.0e6)).append(" ms)")
    PlayStats.gcInPlay()?.let { p ->
        sb.append("\nLua collector in play (first to latest counted play frame, ").append(String.format(java.util.Locale.US, "%.1f", p[2] / 1000.0))
            .append(" s): ").append(ms(p[0])).append(" ms in ").append(p[1]).append(" steps, ")
            .append(String.format(java.util.Locale.US, "%.1f", p[0] / 1.0e6 * 100.0 / p[2])).append("% of the time")
    }
    return sb.toString()
}
