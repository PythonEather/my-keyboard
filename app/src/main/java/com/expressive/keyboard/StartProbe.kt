package com.expressive.keyboard

import android.content.Context
import android.os.Debug
import android.os.Looper
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.util.Printer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 12.1.0 alpha 16: where the long wait before the first keyboard goes. The alpha 15 reports said the keyboard's own onCreate takes
 * about a second, then 2 to 33 seconds pass before Android asks for the keyboard view. This probe runs from the start of onCreate
 * until that request, only when "Collect timings" is on, and answers four questions:
 *  1. Is the main thread busy in that wait, or idle (then Android is the one waiting)? A look at its stack every 50 ms.
 *  2. If it is busy: which message, and which of our functions? The longest messages it ran, and the most common top frames.
 *  3. Is another thread of ours using the processor (a dictionary load, a plugin load)? CPU time per thread, before and after.
 *  4. Did the garbage collector stop the process? Collections and blocking time in the wait.
 * It keeps names of classes and functions and numbers. It never holds anything that was typed. The result is saved in a small
 * file, so a report taken after a later start still shows the last probe.
 */
internal object StartProbe {
    private const val FILE = "start_probe.txt"
    private const val STEP_MS = 50L
    private const val MAX_SAMPLES = 2400
    private const val TOP = 5

    private val lock = Any()
    @Volatile private var running = false
    private var app: Context? = null
    private var thread: Thread? = null

    private var t0 = 0L
    private var tCreateDone = 0L
    private var cpu0 = 0L
    private var cpuCreateDone = 0L
    private var mainTicks0 = 0L
    private var mainTicksCreateDone = 0L
    private var threads0: Map<Int, Pair<String, Long>> = emptyMap()
    private var threadsCreateDone: Map<Int, Pair<String, Long>> = emptyMap()
    private var gc0 = -1L
    private var gcBlock0 = -1L
    private var gcCreateDone = -1L
    private val marks = LinkedHashMap<String, Long>()

    // samples of the main thread: idle count, and busy counts by the function that was running
    private var idle = 0
    private var busy = 0
    private val busyBy = HashMap<String, Int>()
    private var samplesAfterCreate = 0
    private var idleAfterCreate = 0
    private var busyAfterCreate = 0
    private val busyByAfterCreate = HashMap<String, Int>()

    // messages the main thread ran after onCreate: duration and a short name, longest first
    private var msgStart = 0L
    private var msgName = ""
    private val longest = ArrayList<Pair<Long, String>>()

    @Volatile private var last: String? = null

    private val printer = Printer { line ->
        // runs on the main thread, once before and once after each message, only while the probe is on
        if (line.startsWith(">>>>> Dispatching to ")) {
            msgStart = SystemClock.uptimeMillis()
            msgName = line.substring(21).take(120)
        } else if (line.startsWith("<<<<< Finished to ")) {
            val ms = SystemClock.uptimeMillis() - msgStart
            if (tCreateDone != 0L && ms >= 20L) {
                synchronized(lock) {
                    longest += ms to msgName
                    if (longest.size > 24) {
                        longest.sortByDescending { it.first }
                        while (longest.size > TOP) longest.removeAt(longest.size - 1)
                    }
                }
            }
        }
    }

    /** First thing in onCreate. Does nothing unless "Collect timings" was on at the start. */
    fun begin(context: Context) {
        val a = context.applicationContext
        BetaPrefs.init(a)
        if (!BetaPrefs.diagSampling || running) return
        app = a
        synchronized(lock) {
            marks.clear(); busyBy.clear(); busyByAfterCreate.clear(); longest.clear()
            idle = 0; busy = 0; samplesAfterCreate = 0; idleAfterCreate = 0; busyAfterCreate = 0
            tCreateDone = 0L
        }
        t0 = SystemClock.elapsedRealtime()
        cpu0 = android.os.Process.getElapsedCpuTime()
        threads0 = readThreads()
        mainTicks0 = threads0[android.os.Process.myPid()]?.second ?: 0L
        gc0 = gcCount(); gcBlock0 = gcBlockingMs()
        running = true
        runCatching { Looper.getMainLooper().setMessageLogging(printer) }
        val main = Looper.getMainLooper().thread
        thread = Thread({
            var n = 0
            while (running && n < MAX_SAMPLES) {
                try { Thread.sleep(STEP_MS) } catch (_: InterruptedException) { break }
                if (!running) break
                n++
                val st = main.stackTrace
                val isIdle = st.isNotEmpty() && st[0].methodName == "nativePollOnce"
                val key = if (isIdle) "" else topFunction(st)
                synchronized(lock) {
                    val after = tCreateDone != 0L
                    if (isIdle) { idle++; if (after) idleAfterCreate++ }
                    else {
                        busy++
                        busyBy[key] = (busyBy[key] ?: 0) + 1
                        if (after) { busyAfterCreate++; busyByAfterCreate[key] = (busyByAfterCreate[key] ?: 0) + 1 }
                    }
                    if (after) samplesAfterCreate++
                }
            }
            // the cap was reached: stop reading messages too (end() still builds the report when the view is asked for)
            if (running) runCatching { Looper.getMainLooper().setMessageLogging(null) }
        }, "diag-start-probe").also { it.isDaemon = true; it.priority = Thread.MIN_PRIORITY; it.start() }
    }

    /** The end of onCreate: what is counted from here on is the wait. */
    fun createDone() {
        if (!running || tCreateDone != 0L) return
        synchronized(lock) {
            tCreateDone = SystemClock.elapsedRealtime()
            cpuCreateDone = android.os.Process.getElapsedCpuTime()
            threadsCreateDone = readThreads()
            mainTicksCreateDone = threadsCreateDone[android.os.Process.myPid()]?.second ?: 0L
            gcCreateDone = gcCount()
        }
    }

    /** Android called one of the service's functions for the first time: where in the wait it did. */
    fun mark(name: String) {
        if (!running) return
        synchronized(lock) { if (!marks.containsKey(name)) marks[name] = SystemClock.elapsedRealtime() - t0 }
    }

    /** Android asked for the keyboard view: the wait is over. Builds the text and saves it. */
    fun end() {
        if (!running) return
        running = false
        runCatching { Looper.getMainLooper().setMessageLogging(null) }
        thread?.interrupt()
        thread = null
        val now = SystemClock.elapsedRealtime()
        val text = runCatching { build(now) }.getOrElse { "Start wait probe: could not build the text (${it.javaClass.simpleName})" }
        last = text
        val a = app ?: return
        // the file write goes to a helper thread: the view request is on the way
        Thread {
            runCatching {
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
                val version = a.packageManager.getPackageInfo(a.packageName, 0).versionName
                File(a.filesDir, FILE).writeText("$stamp  $version\n$text\n")
            }
        }.also { it.isDaemon = true }.start()
    }

    /** The lines for the report. Empty when no probe has run on this phone yet. */
    fun report(context: Context): String {
        last?.let { return it }
        val saved = runCatching { File(context.applicationContext.filesDir, FILE).takeIf { it.exists() }?.readText() }.getOrNull()
        if (!saved.isNullOrBlank()) {
            val lines = saved.trimEnd().lines()
            return "Start wait probe (from an earlier start, ${lines.first()}):\n" + lines.drop(1).joinToString("\n")
        }
        return "Start wait probe: not run yet (turn on Collect timings, then restart the keyboard)"
    }

    private fun build(now: Long): String {
        val tick = runCatching { 1000L / Os.sysconf(OsConstants._SC_CLK_TCK).coerceAtLeast(1L) }.getOrDefault(10L)
        val threadsEnd = readThreads()
        val mainEnd = threadsEnd[android.os.Process.myPid()]?.second ?: 0L
        return synchronized(lock) {
            val created = if (tCreateDone > 0L) tCreateDone else now
            val createMs = created - t0
            val waitMs = now - created
            val pct = { part: Int, whole: Int -> if (whole == 0) 0 else part * 100 / whole }
            val b = StringBuilder()
            b.append("Start wait probe (alpha 16): onCreate ").append(createMs).append(" ms, then ").append(waitMs)
                .append(" ms until Android asked for the keyboard view\n")
            if (samplesAfterCreate > 0) {
                b.append("  main thread in the wait: idle ").append(pct(idleAfterCreate, samplesAfterCreate)).append("% (").append(idleAfterCreate * STEP_MS)
                    .append(" ms), busy ").append(pct(busyAfterCreate, samplesAfterCreate)).append("% (").append(busyAfterCreate * STEP_MS).append(" ms of ")
                    .append(samplesAfterCreate).append(" looks)")
                if (busyByAfterCreate.isNotEmpty()) {
                    b.append("; running most: ").append(busyByAfterCreate.entries.sortedByDescending { it.value }.take(TOP)
                        .joinToString(", ") { "${it.key} ${it.value * STEP_MS} ms" })
                }
                b.append('\n')
            } else b.append("  main thread in the wait: too short to look at\n")
            val mainCpu = (mainEnd - mainTicksCreateDone) * tick
            val procCpu = android.os.Process.getElapsedCpuTime() - cpuCreateDone
            b.append("  processor time in the wait: main thread ").append(mainCpu).append(" ms, whole process ").append(procCpu).append(" ms")
            val gcNow = gcCount()
            if (gcNow >= 0 && gcCreateDone >= 0) {
                b.append("; Java collections ").append(gcNow - gcCreateDone)
                gcBlockingMs().let { if (it >= 0 && gcBlock0 >= 0) b.append(" (the whole probe blocked ").append(it - gcBlock0).append(" ms)") }
            }
            b.append('\n')
            val createMain = (mainTicksCreateDone - mainTicks0) * tick
            val createProc = cpuCreateDone - cpu0
            if (tCreateDone > 0L) b.append("  onCreate used ").append(createMain).append(" ms of processor on the main thread, ").append(createProc).append(" ms in the process\n")
            val busiest = threadCpu(threadsCreateDone, threadsEnd, tick)
            if (busiest.isNotEmpty()) b.append("  busiest threads in the wait: ").append(busiest.joinToString(", ") { "${it.first} ${it.second} ms" }).append('\n')
            if (longest.isNotEmpty()) {
                b.append("  longest main-thread messages after onCreate: ")
                    .append(longest.sortedByDescending { it.first }.take(TOP).joinToString("; ") { "${it.first} ms ${it.second}" }).append('\n')
            }
            if (marks.isNotEmpty()) b.append("  Android called us at (ms after onCreate started): ").append(marks.entries.joinToString(", ") { "${it.key} ${it.value}" }).append('\n')
            b.toString().trimEnd()
        }
    }

    /** Processor time per thread name between two reads, biggest first. Pool names lose their number so the workers add up. */
    private fun threadCpu(a: Map<Int, Pair<String, Long>>, b: Map<Int, Pair<String, Long>>, tick: Long): List<Pair<String, Long>> {
        val sums = HashMap<String, Long>()
        for ((tid, now) in b) {
            val before = a[tid]?.second ?: 0L
            val d = (now.second - before) * tick
            if (d <= 0L) continue
            val name = now.first.replace(Regex("[-_ ]?\\d+$"), "-*")
            sums[name] = (sums[name] ?: 0L) + d
        }
        return sums.entries.sortedByDescending { it.value }.take(4).filter { it.value >= 20L }.map { it.key to it.value }
    }

    /** thread id to (name, processor ticks), from /proc. Names are the system's thread names; no text of yours is in there. */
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

    /** The first function of ours on the stack (class, function), else the top frame, for a busy look at the main thread. */
    private fun topFunction(st: Array<StackTraceElement>): String {
        if (st.isEmpty()) return "?"
        val own = st.firstOrNull { it.className.startsWith("com.expressive.keyboard") }
        val e = own ?: st[0]
        return e.className.substringAfterLast('.') + "." + e.methodName
    }

    private fun gcCount(): Long = runCatching { Debug.getRuntimeStat("art.gc.gc-count").toLong() }.getOrDefault(-1L)
    private fun gcBlockingMs(): Long = runCatching { Debug.getRuntimeStat("art.gc.blocking-gc-time").toLong() }.getOrDefault(-1L)
}
