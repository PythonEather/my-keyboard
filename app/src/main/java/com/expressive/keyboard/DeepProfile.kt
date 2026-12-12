package com.expressive.keyboard

import android.content.Context
import android.os.Debug
import android.os.Looper
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 12.1.0 beta 82: the deep profile. A run of about 30 seconds that says what the main thread was busy with, so a slow keyboard has a
 * named cause and not only a number. It adds to the report:
 *  - a look at the main thread's stack every 10 ms, sorted into kinds of work (idle, measure and layout, drawing, composition, text,
 *    waiting, system calls, plugin scripts) and into the functions of ours that were running, own time and including what they call;
 *  - the UI thread's frame phases summed over the slow frames (waiting to start, measure, draw, ...);
 *  - how often the key views and the key grid ran their code (recompositions), and the time spent building key shape paths;
 *  - the processor time of every thread (the JIT, the render thread, the profiler itself) and the garbage collector's time;
 *  - a short verdict that names the biggest cause the numbers show.
 * Nothing in it is text: only names of functions and numbers. While a run is on, the looks cost a few percent of the processor and the
 * report says how much; with no run, every hook below is one read of a flag.
 */
internal object DeepProfile {
    /** True while a run is on. The frame hooks, the key views and the shape builder read it. */
    @Volatile @JvmField var on = false

    const val KEY_VIEW = 0
    const val KEY_GRID = 1

    private const val INTERVAL_MS = 10L
    private const val FILE = "deep_profile.txt"

    // kinds of work, first match wins (see classify)
    private const val IDLE = 0
    private const val WAIT = 1
    private const val BINDER = 2
    private const val PLUGIN = 3
    private const val MCP = 4
    private const val TEXT = 5
    private const val COMPOSE = 6
    private const val LAYOUT = 7
    private const val DRAW = 8
    private const val GAME = 9
    private const val OTHER = 10
    private const val RENDER = 11
    private val KIND = arrayOf(
        "idle (nothing to do)", "blocked (lock, wait or sleep)", "system calls (Binder)", "plugin script on the main thread",
        "MCP relay", "text (labels, fonts, locale)", "Compose runtime (composing, state reads, layout and draw callbacks)", "measure and layout", "drawing and shapes",
        "game screen host", "other work", "waiting for the render thread (HardwareRenderer)"
    )
    private val PHASE = arrayOf(
        "UI thread busy before the frame started", "input", "animation", "measure and layout", "draw (recording)", "sync",
        "command issue (hand-over to the GPU)", "swap buffers"
    )

    private val lock = Any()
    @Volatile private var stopFlag = false
    @Volatile private var startedAt = 0L
    @Volatile private var runMs = 0L
    @Volatile private var lastText: String? = null
    @Volatile private var conditions = ""
    private var appContext: Context? = null

    // counted by hooks while a run is on
    private val composeCounts = IntArray(2)
    private var pathCalls = 0
    private var pathNs = 0L
    private var frames = 0
    private var frameSumMs = 0L
    private var frameMaxMs = 0L
    private var slow32 = 0
    private var slow50 = 0
    private var slow100 = 0
    private var metricFrames = 0
    private var slowMetricFrames = 0
    private val slowPhaseNs = LongArray(8)
    private var shows = 0
    private var afterShow = 0
    private var firstFramesN = 0
    private var firstFramesNs = 0L
    private var firstFramesMaxNs = 0L

    fun running(): Boolean = on

    fun secondsLeft(): Int {
        if (!on) return 0
        return ((runMs - (SystemClock.elapsedRealtime() - startedAt)) / 1000L).toInt().coerceAtLeast(0)
    }

    /** Starts a run. Returns "" or the reason it did not start. */
    fun start(context: Context, seconds: Int, conditionsText: String = ""): String {
        BetaPrefs.init(context)
        if (!Diag.timing) return "Turn on \"Collect timings\" in Diagnostics first"
        if (!BetaPrefs.slowFrameLog) return "Turn on \"Keep a local log of slow frames\" in Diagnostics first (the deep profile needs it for the frame phases)"
        synchronized(lock) {
            if (on) return "A deep profile is already running"
            appContext = context.applicationContext
            conditions = conditionsText
            composeCounts.fill(0)
            pathCalls = 0; pathNs = 0L
            frames = 0; frameSumMs = 0L; frameMaxMs = 0L; slow32 = 0; slow50 = 0; slow100 = 0
            metricFrames = 0; slowMetricFrames = 0; slowPhaseNs.fill(0L)
            shows = 0; afterShow = 0; firstFramesN = 0; firstFramesNs = 0L; firstFramesMaxNs = 0L
            stopFlag = false
            runMs = seconds.coerceIn(5, 120) * 1000L
            startedAt = SystemClock.elapsedRealtime()
            on = true
        }
        val t = Thread({ runCatching { loop(runMs) }; on = false }, "diag-profile")
        t.isDaemon = true
        t.start()
        return ""
    }

    /** Ends the run early; the result is built from what was seen so far. */
    fun stop() { stopFlag = true }

    /** The text of the last run (this process, or the file of an earlier one), or null. */
    fun report(context: Context): String? {
        lastText?.let { return it }
        return runCatching {
            val f = File(context.filesDir, FILE)
            if (f.exists()) "(from an earlier run)\n" + f.readText().trimEnd() else null
        }.getOrNull()
    }

    fun clear(context: Context) {
        lastText = null
        runCatching { File(context.filesDir, FILE).delete() }
    }

    // ---- hooks

    /** One more time a key view or the key grid ran its body. */
    fun composed(id: Int) {
        if (on) composeCounts[id]++
    }

    /** One key shape path was built, in nanoseconds. */
    fun path(ns: Long) {
        if (!on) return
        pathCalls++
        pathNs += ns
    }

    /** The gap to the previous frame in milliseconds, for every frame of 1 to 999 ms. */
    fun frame(ms: Long) {
        if (!on) return
        synchronized(lock) {
            frames++
            frameSumMs += ms
            if (ms > frameMaxMs) frameMaxMs = ms
            if (ms > 32) slow32++
            if (ms > 50) slow50++
            if (ms > 100) slow100++
        }
    }

    /** The keyboard window appeared: its next frames are counted as "first frames". */
    fun shown() {
        if (!on) return
        synchronized(lock) { shows++; afterShow = 3 }
    }

    /** The system's phases of one frame, in nanoseconds. */
    fun metrics(total: Long, input: Long, anim: Long, measure: Long, draw: Long, sync: Long, issue: Long, swap: Long, delay: Long) {
        if (!on) return
        synchronized(lock) {
            metricFrames++
            if (afterShow > 0) {
                afterShow--
                firstFramesN++
                firstFramesNs += total
                if (total > firstFramesMaxNs) firstFramesMaxNs = total
            }
            if (total > 32_000_000L) {
                slowMetricFrames++
                slowPhaseNs[0] += delay; slowPhaseNs[1] += input; slowPhaseNs[2] += anim; slowPhaseNs[3] += measure
                slowPhaseNs[4] += draw; slowPhaseNs[5] += sync; slowPhaseNs[6] += issue; slowPhaseNs[7] += swap
            }
        }
    }

    // ---- the run

    private class Tally {
        val m = HashMap<String, IntArray>()
        fun add(k: String) { m.getOrPut(k) { IntArray(1) }[0]++ }
        fun top(n: Int): List<Pair<String, Int>> = m.entries.sortedByDescending { it.value[0] }.take(n).map { it.key to it.value[0] }
    }

    /** The top five calls of a stack as one text, class and method only: the same path in every look counts as one. */
    private fun pathKey(st: Array<StackTraceElement>): String {
        val b = StringBuilder()
        for (i in 0 until minOf(5, st.size)) {
            if (i > 0) b.append(" < ")
            b.append(shortName(st[i], false))
        }
        return b.toString()
    }

    private fun isApp(e: StackTraceElement) = e.className.startsWith("com.expressive.keyboard")

    private fun shortName(e: StackTraceElement, withLine: Boolean): String {
        val n = e.className.substringAfterLast('.') + "." + e.methodName
        return if (withLine && e.lineNumber > 0) n + ":" + e.lineNumber else n
    }

    /** The kind of work a stack shows. The first rule that matches wins, so work inside work is named by the inner kind. */
    private fun classify(st: Array<StackTraceElement>): Int {
        if (st.isEmpty()) return OTHER
        val top = st[0]
        val tm = top.methodName
        if (tm == "nativePollOnce") return IDLE
        if (tm == "wait" || tm == "park" || tm == "parkNanos" || tm == "sleep" || tm == "join" || tm == "nativeWait") return WAIT
        if (tm == "transactNative" || top.className == "android.os.BinderProxy") return BINDER
        if (top.className == "android.graphics.HardwareRenderer" && (tm == "nSyncAndDrawFrame" || tm == "nSetStopped" || tm == "nStop")) return RENDER
        var plugin = false; var mcp = false; var text = false; var comp = false; var layout = false; var draw = false; var game = false
        for (e in st) {
            val c = e.className
            if (c.startsWith("com.expressive.keyboard")) {
                if (c.contains("LuaPluginRuntime") || c.contains("QuickJs") || c.contains("ScriptHost")) plugin = true
                if (c.contains("McpRelay")) mcp = true
                if (c.contains("GameHost")) game = true
            } else if (c.startsWith("android.text.") || c.startsWith("androidx.compose.ui.text.") || c == "android.os.LocaleList" ||
                c.startsWith("android.icu.") || c.startsWith("java.text.")) text = true
            else if (c.startsWith("androidx.compose.runtime.")) comp = true
            else if (c.contains("MeasureAndLayoutDelegate") || c.contains("LayoutNodeLayoutDelegate")) layout = true
            else if (c.startsWith("android.graphics.") || c.contains("DrawScope") || c.contains("RecordingCanvas")) draw = true
        }
        return when {
            plugin -> PLUGIN
            mcp -> MCP
            text -> TEXT
            comp -> COMPOSE
            layout -> LAYOUT
            draw -> DRAW
            game -> GAME
            else -> OTHER
        }
    }

    private fun loop(durationMs: Long) {
        val main = Looper.getMainLooper().thread
        val wall0 = SystemClock.elapsedRealtime()
        val threads0 = readThreads()
        val cpu0 = processCpuMs()
        val gc0 = gcStats()
        val kinds = IntArray(KIND.size)
        val self = Tally()
        val incl = Tally()
        val leaf = Tally()
        val paths = Tally()
        var samples = 0
        var lookNs = 0L
        var streak = 0
        var streakTally = Tally()
        var longest = 0
        var longestWhat = ""
        val seen = HashSet<String>()

        while (!stopFlag) {
            if (SystemClock.elapsedRealtime() - wall0 >= durationMs) break
            val a = System.nanoTime()
            val st = main.stackTrace
            lookNs += System.nanoTime() - a
            samples++
            val k = classify(st)
            kinds[k]++
            if (k == IDLE) {
                if (streak > longest) { longest = streak; longestWhat = streakTally.top(1).firstOrNull()?.first ?: "?" }
                if (streak > 0) { streak = 0; streakTally = Tally() }
            } else {
                val own = st.firstOrNull { isApp(it) }
                val key = if (own != null) shortName(own, true) else "(system code only)"
                self.add(key)
                if (st.isNotEmpty()) leaf.add(shortName(st[0], false))
                paths.add(pathKey(st))
                seen.clear()
                for (e in st) if (isApp(e)) seen.add(shortName(e, false))
                for (s in seen) incl.add(s)
                streak++
                streakTally.add(key)
            }
            try { Thread.sleep(INTERVAL_MS) } catch (_: InterruptedException) { break }
        }
        if (streak > longest) { longest = streak; longestWhat = streakTally.top(1).firstOrNull()?.first ?: "?" }
        on = false

        val wallMs = (SystemClock.elapsedRealtime() - wall0).coerceAtLeast(1L)
        val threads1 = readThreads()
        val cpu1 = processCpuMs()
        val gc1 = gcStats()
        val tickMs = runCatching { 1000L / Os.sysconf(OsConstants._SC_CLK_TCK).coerceAtLeast(1L) }.getOrDefault(10L)
        val cpuByThread = threadCpu(threads0, threads1, tickMs)

        val text = runCatching {
            build(
                samples, wallMs, kinds, self, incl, leaf, paths, longest, longestWhat, lookNs / 1_000_000L,
                cpuByThread, if (cpu0 >= 0 && cpu1 >= 0) cpu1 - cpu0 else -1L, gc0, gc1
            )
        }.getOrElse { "Deep profile: could not build the result (${it.javaClass.simpleName})" }
        lastText = text
        runCatching {
            val ctx = appContext
            if (ctx != null) File(ctx.filesDir, FILE).writeText(text)
        }
    }

    private fun pct(n: Long, d: Long): Int = if (d <= 0L) 0 else ((n * 100.0) / d + 0.5).toInt()

    private fun build(
        samples: Int, wallMs: Long, kinds: IntArray, self: Tally, incl: Tally, leaf: Tally, paths: Tally, longest: Int, longestWhat: String,
        lookMs: Long, cpuByThread: List<Pair<String, Long>>, procCpuMs: Long, gc0: LongArray, gc1: LongArray
    ): String {
        val ctx = appContext
        val version = runCatching { ctx?.packageManager?.getPackageInfo(ctx.packageName, 0)?.versionName }.getOrNull() ?: "?"
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val msPer = wallMs.toDouble() / samples.coerceAtLeast(1)
        val idle = kinds[IDLE]
        val busy = samples - idle
        val b = StringBuilder()
        b.append("Deep profile ").append(stamp).append(", ").append(version).append(": ").append(String.format(Locale.US, "%.1f", wallMs / 1000.0))
            .append(" s, ").append(samples).append(" looks at the main thread (one every ").append(String.format(Locale.US, "%.0f", msPer))
            .append(" ms; the looks themselves took ").append(lookMs).append(" ms, ").append(pct(lookMs, wallMs)).append("% of the run, and slow the keyboard a little)\n")

        if (conditions.isNotEmpty()) b.append("  Conditions: ").append(conditions).append('\n')
        b.append("  Note: names of lambdas look like Foo\$\$ExternalSyntheticLambda12 and the line numbers are not the lines of the source files, because the release build is optimized. Send the report with the version name so the mapping file of that release can be used to read them.\n")

        // what the numbers say, strongest first
        val hints = ArrayList<String>()
        if (samples < 50) hints.add("Too few looks to say anything: run it for 30 seconds and use the keyboard the whole time.")
        else {
            var top = -1
            for (i in kinds.indices) if (i != IDLE && (top < 0 || kinds[i] > kinds[top])) top = i
            if (busy > 0 && top >= 0 && pct(kinds[top].toLong(), busy.toLong()) >= 25) {
                hints.add("Most main-thread time (${pct(kinds[top].toLong(), busy.toLong())}% of its busy time) is: ${KIND[top]}.")
            }
            if (kinds[WAIT] * 100L >= samples * 5L) hints.add("The main thread was blocked waiting for ${pct(kinds[WAIT].toLong(), samples.toLong())}% of the run. See \"Busiest functions\" for who waited.")
            if (kinds[PLUGIN] * 100L >= busy * 10L && busy > 0) hints.add("A plugin script ran on the main thread for about ${(kinds[PLUGIN] * msPer).toInt()} ms.")
            if (kinds[BINDER] * 100L >= samples * 5L) hints.add("Calls to Android system services held the main thread for about ${(kinds[BINDER] * msPer).toInt()} ms.")
        }
        synchronized(lock) {
            var phaseSum = 0L
            for (v in slowPhaseNs) phaseSum += v
            if (slowMetricFrames >= 3 && phaseSum > 0L) {
                var pi = 0
                for (i in slowPhaseNs.indices) if (slowPhaseNs[i] > slowPhaseNs[pi]) pi = i
                val share = pct(slowPhaseNs[pi], phaseSum)
                if (share >= 35) {
                    hints.add("In the $slowMetricFrames slow frames, $share% of the time is: ${PHASE[pi]}." +
                        if (pi == 0) " The UI thread was busy with other work when the frame was due: the functions below say what." else "")
                }
            }
            val kvPerFrame = if (frames > 0) composeCounts[KEY_VIEW].toDouble() / frames else 0.0
            if (frames >= 30 && kvPerFrame >= 15.0) {
                hints.add("The key views ran their code ${composeCounts[KEY_VIEW]} times in $frames frames (${String.format(Locale.US, "%.0f", kvPerFrame)} per frame): many keys redo their work each frame.")
            }
            if (pathNs / 1_000_000L * 100L >= wallMs * 15L / 10L && pathCalls > 0) {
                hints.add("Key shapes were rebuilt $pathCalls times and took ${pathNs / 1_000_000L} ms.")
            }
        }
        val jitMs = cpuByThread.filter { it.first.startsWith("Jit thread") }.sumOf { it.second }
        if (procCpuMs > 0 && jitMs * 100L >= procCpuMs * 15L && jitMs >= 300L) {
            hints.add("The JIT compiler used $jitMs ms of processor (${pct(jitMs, procCpuMs)}% of the app's): the app's code is still being compiled. This is normal in the first minutes after an install or update. If it stays high on later runs, the baseline profile did not apply.")
        }
        val gcBlockMs = if (gc0[3] >= 0 && gc1[3] >= 0) gc1[3] - gc0[3] else -1L
        if (gcBlockMs >= 0 && gcBlockMs * 100L >= wallMs * 2L) hints.add("Garbage collection stopped the app for $gcBlockMs ms (${pct(gcBlockMs, wallMs)}% of the run).")
        if (hints.isEmpty()) hints.add("No single cause stands out. The main thread was busy ${pct(busy.toLong(), samples.toLong())}% of the run.")
        b.append("  What the numbers say:\n")
        for (h in hints.take(6)) b.append("   - ").append(h).append('\n')

        b.append("  Main thread: busy ").append(pct(busy.toLong(), samples.toLong())).append("%, idle ").append(pct(idle.toLong(), samples.toLong())).append('%')
        if (longest > 0) b.append(". Longest busy stretch about ").append((longest * msPer).toInt()).append(" ms, mostly in ").append(longestWhat)
        b.append('\n')
        b.append("  Busy time by kind of work:")
        val order = kinds.indices.filter { it != IDLE && kinds[it] > 0 }.sortedByDescending { kinds[it] }
        if (order.isEmpty()) b.append(" none seen")
        for (i in order) b.append("\n    ").append(pct(kinds[i].toLong(), busy.toLong())).append("%  ").append(KIND[i]).append(" (").append((kinds[i] * msPer).toInt()).append(" ms)")
        b.append('\n')
        fun table(title: String, t: Tally, n: Int) {
            val rows = t.top(n)
            if (rows.isEmpty()) return
            b.append("  ").append(title).append(":\n")
            for ((name, c) in rows) b.append("    ").append(pct(c.toLong(), busy.toLong())).append("%  ").append(name).append(" (").append((c * msPer).toInt()).append(" ms)\n")
        }
        table("Busiest functions of ours, own time (where the main thread was, by the first of our functions on its stack)", self, 10)
        table("Busiest functions of ours, with everything they call", incl, 10)
        table("What was on top of the stack (system code is named here)", leaf, 8)
        table("Hottest paths, the top 5 calls of the stack, top call first (system code is named here)", paths, 12)

        synchronized(lock) {
            if (frames > 0) {
                b.append("  Frames in the run: ").append(frames).append(", avg ").append(String.format(Locale.US, "%.1f", frameSumMs.toDouble() / frames))
                    .append(" ms, over 32 ms ").append(slow32).append(" (").append(pct(slow32.toLong(), frames.toLong())).append("%), over 50 ms ").append(slow50)
                    .append(", over 100 ms ").append(slow100).append(", worst ").append(frameMaxMs).append(" ms\n")
            } else b.append("  Frames in the run: none (the keyboard was not on screen)\n")
            var phaseSum = 0L
            for (v in slowPhaseNs) phaseSum += v
            if (slowMetricFrames > 0 && phaseSum > 0L) {
                b.append("  Slow frames (").append(slowMetricFrames).append(" of ").append(metricFrames).append(", over 32 ms) by phase:")
                for (i in slowPhaseNs.indices.sortedByDescending { slowPhaseNs[it] }) {
                    if (slowPhaseNs[i] <= 0L) continue
                    b.append("\n    ").append(pct(slowPhaseNs[i], phaseSum)).append("%  ").append(PHASE[i]).append(" (").append(slowPhaseNs[i] / 1_000_000L).append(" ms)")
                }
                b.append('\n')
            }
            if (shows > 0) {
                b.append("  The keyboard appeared ").append(shows).append(" time(s). Its first ").append(firstFramesN).append(" frames took avg ")
                    .append(if (firstFramesN > 0) firstFramesNs / firstFramesN / 1_000_000L else 0L).append(" ms, worst ").append(firstFramesMaxNs / 1_000_000L).append(" ms\n")
            }
            if (composeCounts[KEY_VIEW] > 0 || composeCounts[KEY_GRID] > 0) {
                b.append("  Code runs: key view ").append(composeCounts[KEY_VIEW]).append(" times, key grid ").append(composeCounts[KEY_GRID]).append(" times")
                if (frames > 0) b.append(" (").append(String.format(Locale.US, "%.1f", composeCounts[KEY_VIEW].toDouble() / frames)).append(" key views per frame)")
                b.append('\n')
            }
            if (pathCalls > 0) {
                b.append("  Key shape paths built: ").append(pathCalls).append(", ").append(pathNs / 1_000_000L).append(" ms in total, avg ")
                    .append(String.format(Locale.US, "%.2f", pathNs / 1.0e6 / pathCalls)).append(" ms\n")
            }
        }
        if (cpuByThread.isNotEmpty()) {
            b.append("  Processor time by thread:")
            for ((name, ms) in cpuByThread) b.append("\n    ").append(name).append(": ").append(ms).append(" ms (").append(pct(ms, wallMs)).append("% of one core)")
            b.append('\n')
        }
        if (procCpuMs >= 0) b.append("  Whole app: ").append(procCpuMs).append(" ms of processor, ").append(pct(procCpuMs, wallMs)).append("% of one core\n")
        if (gc0[0] >= 0 && gc1[0] >= 0) {
            b.append("  Garbage collection: ").append(gc1[0] - gc0[0]).append(" runs, ").append(if (gc1[1] >= 0 && gc0[1] >= 0) gc1[1] - gc0[1] else -1L)
                .append(" ms in total, ").append(gc1[2] - gc0[2]).append(" that stopped the app for ").append(if (gcBlockMs >= 0) gcBlockMs else -1L)
                .append(" ms (the profiler's own small allocations are in this)\n")
        }
        return b.toString().trimEnd()
    }

    // ---- processor time and collector numbers

    private fun processCpuMs(): Long = runCatching { android.os.Process.getElapsedCpuTime() }.getOrDefault(-1L)

    /** runs, total ms, blocking runs, blocking ms; -1 where the phone does not say. */
    private fun gcStats(): LongArray {
        fun v(k: String): Long = runCatching { Debug.getRuntimeStat(k).toLong() }.getOrDefault(-1L)
        return longArrayOf(v("art.gc.gc-count"), v("art.gc.gc-time"), v("art.gc.blocking-gc-count"), v("art.gc.blocking-gc-time"))
    }

    private fun readThreads(): Map<Int, Pair<String, Long>> = runCatching {
        val out = HashMap<Int, Pair<String, Long>>()
        File("/proc/self/task").listFiles()?.forEach { dir ->
            val tid = dir.name.toIntOrNull() ?: return@forEach
            val stat = runCatching { File(dir, "stat").readText() }.getOrNull() ?: return@forEach
            val open = stat.indexOf('(')
            val close = stat.lastIndexOf(')')
            if (open < 0 || close < open) return@forEach
            val rest = stat.substring(close + 1).trim().split(' ')
            if (rest.size < 13) return@forEach
            val ticks = (rest[11].toLongOrNull() ?: 0L) + (rest[12].toLongOrNull() ?: 0L)
            out[tid] = stat.substring(open + 1, close) to ticks
        }
        out
    }.getOrDefault(emptyMap())

    private fun threadCpu(a: Map<Int, Pair<String, Long>>, b: Map<Int, Pair<String, Long>>, tickMs: Long): List<Pair<String, Long>> {
        val sums = HashMap<String, Long>()
        for ((tid, now) in b) {
            val before = a[tid]?.second ?: 0L
            val d = (now.second - before) * tickMs
            if (d <= 0L) continue
            val name = now.first.replace(Regex("[-_ ]?\\d+$"), "-*")
            sums[name] = (sums[name] ?: 0L) + d
        }
        return sums.entries.sortedByDescending { it.value }.take(7).filter { it.value >= 20L }.map { it.key to it.value }
    }
}
