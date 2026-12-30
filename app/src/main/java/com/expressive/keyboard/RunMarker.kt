package com.expressive.keyboard

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Debug
import android.os.Process
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit

/**
 * 12.1.0 beta 21: did the system end the app while a plugin's screen (a full-screen game, a floating panel) was open?
 *
 * A note is written when a plugin screen opens and wiped when it closes (the button, the keyboard hiding, the service ending, the
 * plugins reloading). A note that is still there at the next start means the process ended with the screen open. While a screen is
 * open a background thread adds a sign of life and the memory use (PSS) once a minute, and every memory warning (onTrimMemory) is
 * noted with the PSS at that moment, so the report can say how long the screen ran, how big the app was, and what Android said last.
 * Nothing here needs more than Android 8: from Android 11 the report also adds Android's own exit reason (ApplicationExitInfo).
 *
 * All disk work is on one background thread; the main thread only sets a flag and queues the job (and waits up to 300 ms once, when
 * the service is destroyed, so that a clean end is never mistaken for a kill). A crash that the app catches itself is noted too,
 * so it is not counted as a kill by the system.
 */
internal object RunMarker {
    private const val FILE = "v12_run_marker"
    private const val K_RUNNING = "running"
    private const val K_PLUGIN = "plugin"
    private const val K_MODE = "mode"
    private const val K_OPENED = "opened_at"
    private const val K_ALIVE = "alive_at"
    private const val K_PSS = "pss_kb"
    private const val K_PEAK = "pss_peak_kb"
    private const val K_TRIM = "trim_level"
    private const val K_TRIM_AT = "trim_at"
    private const val K_TRIM_PSS = "trim_pss_kb"
    private const val K_CRASHED = "crashed"
    private const val K_HISTORY = "history"
    private const val K_TOTAL = "ended_total"
    private const val BEAT_MS = 60_000L
    private const val KEEP = 5

    @Volatile private var live = false
    @Volatile private var opensThisRun = 0
    @Volatile private var closesThisRun = 0
    @Volatile private var trimsThisRun = 0
    @Volatile private var lastTrimLevel = -1
    @Volatile private var lastTrimPssMb = -1L

    /** Only touched on the worker thread. */
    private var beat: ScheduledFuture<*>? = null

    private val worker by lazy {
        Executors.newSingleThreadScheduledExecutor(ThreadFactory { r ->
            Thread(r, "run-marker").also { it.isDaemon = true; it.priority = Thread.MIN_PRIORITY }
        })
    }

    private fun prefs(app: Context): SharedPreferences = app.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun post(block: () -> Unit) {
        runCatching { worker.execute { runCatching { block() } } }
    }

    private fun pssKb(): Long {
        val mi = Debug.MemoryInfo()
        Debug.getMemoryInfo(mi)
        return mi.totalPss.toLong()
    }

    /** A plugin screen opened. */
    fun opened(context: Context, plugin: String, mode: String) {
        // 12.3.0 beta 10: the keyboard process writes this note for a game in its own process
        if (GameProc.isGame) return
        val app = context.applicationContext
        opensThisRun++
        live = true
        val now = System.currentTimeMillis()
        post {
            beat?.cancel(false)
            val pss = pssKb()
            prefs(app).edit()
                .putBoolean(K_RUNNING, true).putBoolean(K_CRASHED, false)
                .putString(K_PLUGIN, plugin).putString(K_MODE, mode)
                .putLong(K_OPENED, now).putLong(K_ALIVE, now)
                .putLong(K_PSS, pss).putLong(K_PEAK, pss)
                .putInt(K_TRIM, -1).putLong(K_TRIM_AT, 0L).putLong(K_TRIM_PSS, 0L)
                .commit()
            beat = worker.scheduleWithFixedDelay({ tick(app) }, BEAT_MS, BEAT_MS, TimeUnit.MILLISECONDS)
        }
    }

    private fun tick(app: Context) {
        if (!live) return
        val pss = pssKb()
        val p = prefs(app)
        val peak = maxOf(p.getLong(K_PEAK, 0L), pss)
        p.edit().putLong(K_ALIVE, System.currentTimeMillis()).putLong(K_PSS, pss).putLong(K_PEAK, peak).commit()
    }

    private fun clear(app: Context) {
        beat?.cancel(false)
        beat = null
        prefs(app).edit().putBoolean(K_RUNNING, false).putBoolean(K_CRASHED, false).commit()
    }

    /** The screen closed on purpose. With [sync] it waits (at most 300 ms) until the note is wiped: use it only when the service is ending. */
    fun closed(context: Context, sync: Boolean = false) {
        if (GameProc.isGame) return
        if (!live) return
        live = false
        closesThisRun++
        val app = context.applicationContext
        if (sync) {
            runCatching { worker.submit(Runnable { runCatching { clear(app) } }).get(300, TimeUnit.MILLISECONDS) }
        } else {
            post { clear(app) }
        }
    }

    /** Memory warning from Android (onTrimMemory): noted only while a plugin screen is open. */
    fun trim(context: Context, level: Int) {
        if (!live) return
        trimsThisRun++
        lastTrimLevel = level
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        post {
            val pss = pssKb()
            lastTrimPssMb = pss / 1024
            prefs(app).edit().putInt(K_TRIM, level).putLong(K_TRIM_AT, now).putLong(K_TRIM_PSS, pss).putLong(K_ALIVE, now).commit()
        }
    }

    /** The app's own crash handler: the process ends because of a crash, not because Android ended it. */
    fun noteCrash(context: Context) {
        if (!live) return
        runCatching { prefs(context).edit().putBoolean(K_CRASHED, true).commit() }
    }

    /** At service start: a note that is still there means the last process ended with a plugin screen open. Files it in the history. */
    fun collectLeftover(context: Context) {
        val app = context.applicationContext
        post {
            val p = prefs(app)
            if (!p.getBoolean(K_RUNNING, false)) return@post
            val line = describeLeftover(app, p)
            val history = (p.getString(K_HISTORY, "") ?: "").split('\n').filter { it.isNotBlank() } + line
            p.edit()
                .putString(K_HISTORY, history.takeLast(KEEP).joinToString("\n"))
                .putInt(K_TOTAL, p.getInt(K_TOTAL, 0) + 1)
                .putBoolean(K_RUNNING, false).putBoolean(K_CRASHED, false)
                .commit()
        }
    }

    private fun describeLeftover(app: Context, p: SharedPreferences): String {
        val opened = p.getLong(K_OPENED, 0L)
        val alive = maxOf(p.getLong(K_ALIVE, opened), opened)
        val trim = p.getInt(K_TRIM, -1)
        return buildString {
            append(stamp(alive)).append("  ").append(p.getString(K_PLUGIN, "?")).append(" (").append(p.getString(K_MODE, "?")).append("): ")
            append("the app process ended with the screen open. It had run at least ").append(span(alive - opened))
            append(" (signs of life come once a minute, so it ended within about a minute after that). ")
            append("PSS at the last check ").append(p.getLong(K_PSS, 0L) / 1024).append(" MB, highest ").append(p.getLong(K_PEAK, 0L) / 1024).append(" MB. ")
            if (trim >= 0) {
                append("Last memory warning: ").append(trimName(trim)).append(", ").append(span(p.getLong(K_TRIM_AT, alive) - opened))
                append(" after the screen opened, PSS ").append(p.getLong(K_TRIM_PSS, 0L) / 1024).append(" MB. ")
            } else {
                append("No memory warning while it was open. ")
            }
            if (p.getBoolean(K_CRASHED, false)) append("A crash was recorded. ")
            else append("No crash was recorded (a kill by Android, a force stop and a power-off look the same here). ")
            exitReason(app, alive)?.let { append(it) }
        }.trim()
    }

    /** Android 11 and newer keep the reason the last process ended; older phones cannot say. */
    private fun exitReason(app: Context, afterMs: Long): String? {
        if (Build.VERSION.SDK_INT < 30) return null
        return runCatching {
            val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val list = am.getHistoricalProcessExitReasons(app.packageName, 0, 3)
            val e = list.firstOrNull { it.timestamp >= afterMs - 5_000L } ?: return null
            val name = when (e.reason) {
                android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory (Android ended the app to free memory)"
                android.app.ApplicationExitInfo.REASON_CRASH -> "crash"
                android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
                android.app.ApplicationExitInfo.REASON_ANR -> "app not responding"
                android.app.ApplicationExitInfo.REASON_SIGNALED -> "killed by a signal"
                android.app.ApplicationExitInfo.REASON_USER_REQUESTED -> "stopped by the user"
                android.app.ApplicationExitInfo.REASON_USER_STOPPED -> "user stopped the app"
                android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "excessive resource use"
                android.app.ApplicationExitInfo.REASON_EXIT_SELF -> "the app exited itself"
                android.app.ApplicationExitInfo.REASON_OTHER -> "other"
                else -> "code ${e.reason}"
            }
            val why = e.description?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
            "Android's exit reason: $name$why."
        }.getOrNull()
    }

    private fun trimName(level: Int): String = when (level) {
        5 -> "running, moderate (5)"
        10 -> "running, low (10)"
        15 -> "running, critical (15)"
        20 -> "interface hidden (20)"
        40 -> "app in the background (40)"
        60 -> "background, moderate (60)"
        80 -> "background, complete (80)"
        else -> "level $level"
    }

    private fun stamp(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))

    private fun span(ms: Long): String {
        val s = (ms / 1000L).coerceAtLeast(0L)
        return if (s < 60L) "$s s" else "${s / 60L} min ${s % 60L} s"
    }

    /** Lines for the Diagnostics report. */
    fun reportLines(context: Context): List<String> {
        val out = ArrayList<String>()
        val openNow = if (live) ", one is open now" else ""
        out += "Plugin screens (this run): opened $opensThisRun, closed on purpose $closesThisRun$openNow"
        if (trimsThisRun > 0) {
            val pss = if (lastTrimPssMb >= 0L) ", PSS $lastTrimPssMb MB then" else ""
            out += "Memory warnings while a plugin screen was open (this run): $trimsThisRun, the last one ${trimName(lastTrimLevel)}$pss"
        }
        val p = runCatching { prefs(context) }.getOrNull()
        val total = p?.getInt(K_TOTAL, 0) ?: 0
        if (total == 0) {
            out += "App process ended with a plugin screen open: none recorded since 12.1.0beta21"
        } else {
            out += "App process ended with a plugin screen open: $total time(s) since 12.1.0beta21, the newest ${KEEP.coerceAtMost(total)} (oldest first):"
            val h = (p?.getString(K_HISTORY, "") ?: "").split('\n').filter { it.isNotBlank() }
            for (x in h) out += "  $x"
        }
        return out
    }
}

/**
 * 12.1.0 beta 21: the drawing thread of GL layers and the 3D scene ("mod-gl") runs at a higher priority than the default, so it is
 * not the one that waits when the processor is busy. The report says what was asked and what the thread reports back, because
 * Android may refuse a raised priority without saying so. Switch: BetaPrefs.glPriority. It is read when the thread starts.
 */
internal object GlThreadPriority {
    /** Process.THREAD_PRIORITY_DISPLAY: the priority Android gives the threads that draw the interface. */
    private const val ASKED = -4

    @Volatile private var text: String? = null

    /** Call it on the thread itself, first thing in its run(). */
    fun apply() {
        val tid = Process.myTid()
        val before = runCatching { Process.getThreadPriority(tid) }.getOrNull()
        if (!BetaPrefs.glPriority) {
            text = "GL drawing thread priority: switch off, the thread is at ${before ?: "?"} (0 is the default)"
            return
        }
        val refused = runCatching { Process.setThreadPriority(ASKED) }.exceptionOrNull()
        val after = runCatching { Process.getThreadPriority(tid) }.getOrNull()
        text = when {
            refused != null -> "GL drawing thread priority: asked for $ASKED, Android refused (${refused.javaClass.simpleName}), the thread is at ${after ?: "?"}"
            after == ASKED -> "GL drawing thread priority: raised from ${before ?: "?"} to $after (asked for $ASKED)"
            else -> "GL drawing thread priority: asked for $ASKED, no error, but the thread reports ${after ?: "?"} (was ${before ?: "?"})"
        }
    }

    fun line(): String? = text
}
