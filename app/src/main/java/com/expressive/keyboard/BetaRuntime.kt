package com.expressive.keyboard

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Runtime parts of the 12.0.0 beta that touch Android (the decisions they make are in plain files with unit tests:
 * SafeModeLogic, OneTimeCode, KeyAccuracy, DiagStats). Nothing here holds anything that was typed.
 */

/** A copy of the settings as JSON: for safe mode (before a reset) and for the update health check (before an update). Secrets are never copied. */
internal object SettingsSnapshot {
    fun capture(context: Context): String {
        val o = JSONObject()
        for ((k, v) in KeyboardPrefs.prefs(context).all) {
            if (SettingsDiff.isSecret(k)) continue
            val e = JSONObject()
            when (v) {
                is Boolean -> e.put("t", "b").put("v", v)
                is Int -> e.put("t", "i").put("v", v)
                is Long -> e.put("t", "l").put("v", v)
                is Float -> e.put("t", "f").put("v", v.toDouble())
                is String -> e.put("t", "s").put("v", v)
                is Set<*> -> e.put("t", "ss").put("v", JSONArray(v.map { it.toString() }))
                else -> continue
            }
            o.put(k, e)
        }
        return o.toString()
    }

    /** Puts the values of a copy back; values the copy does not have stay as they are. Returns how many were put back. */
    fun apply(context: Context, json: String): Int {
        val o = JSONObject(json)
        val edit = KeyboardPrefs.prefs(context).edit()
        var n = 0
        for (k in o.keys()) {
            val e = o.optJSONObject(k) ?: continue
            when (e.optString("t")) {
                "b" -> edit.putBoolean(k, e.getBoolean("v"))
                "i" -> edit.putInt(k, e.getInt("v"))
                "l" -> edit.putLong(k, e.getLong("v"))
                "f" -> edit.putFloat(k, e.getDouble("v").toFloat())
                "s" -> edit.putString(k, e.getString("v"))
                "ss" -> {
                    val a = e.getJSONArray("v")
                    val set = HashSet<String>()
                    for (i in 0 until a.length()) set.add(a.getString(i))
                    edit.putStringSet(k, set)
                }
                else -> continue
            }
            n++
        }
        edit.commit()
        return n
    }
}

/**
 * Keyboard safe mode. [begin] runs first thing when the keyboard service starts and sets a flag that [markStable] clears once the
 * keyboard has been on screen for a moment (or was hidden or closed on purpose). A flag that is still set at the next start means
 * the process died in between: two failed starts in a row start without your plugins, four put the settings back to their
 * defaults. The settings are copied first and the copy can be restored from Diagnostics.
 */
internal object SafeMode {
    private const val FILE = "v12_safe_mode"
    private const val IN_FLIGHT = "in_flight"
    private const val FAILURES = "failures"
    private const val COPY_FILE = "safe_mode_settings_copy.json"

    /** Your own plugins are off for this run of the app (the built-in ones stay). */
    @Volatile var pluginsOff = false
        private set
    /** The settings were put back to their defaults at this start. */
    @Volatile var settingsWereReset = false
        private set
    private var began = false

    private fun sp(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun begin(context: Context) {
        if (began) return
        began = true
        runCatching {
            BetaPrefs.init(context)
            val p = sp(context)
            if (!BetaPrefs.safeMode) {
                p.edit().putBoolean(IN_FLIGHT, false).putInt(FAILURES, 0).commit()
                return
            }
            val d = SafeModeLogic.decide(p.getBoolean(IN_FLIGHT, false), p.getInt(FAILURES, 0))
            var failures = d.failures
            pluginsOff = d.pluginsOff
            if (d.resetSettings) {
                runCatching {
                    File(context.applicationContext.filesDir, COPY_FILE).writeText(SettingsSnapshot.capture(context))
                    val prefs = KeyboardPrefs.prefs(context)
                    val edit = prefs.edit()
                    for (k in prefs.all.keys) if (!SettingsDiff.isSecret(k)) edit.remove(k)
                    edit.commit()
                    settingsWereReset = true
                    failures = SafeModeLogic.PLUGINS_OFF_AT
                }
            }
            // commit(), not apply(): the process may die a moment later and the flag has to be on disk
            p.edit().putInt(FAILURES, failures).putBoolean(IN_FLIGHT, true).commit()
        }
    }

    /** The start worked (the keyboard was on screen for a moment) or ended on purpose: forget the failures. */
    fun markStable(context: Context) {
        runCatching { sp(context).edit().putBoolean(IN_FLIGHT, false).putInt(FAILURES, 0).apply() }
        if (pluginsOff || settingsWereReset) {
            // the keyboard works now; the notice stays until the person has seen it in Diagnostics
        }
    }

    /** The start ended on purpose (the window was hidden or the service closed): not a failure, but not yet proof of a good start either. */
    fun endedOnPurpose(context: Context) {
        runCatching { sp(context).edit().putBoolean(IN_FLIGHT, false).apply() }
    }

    fun hasSettingsCopy(context: Context): Boolean = File(context.applicationContext.filesDir, COPY_FILE).exists()

    fun restoreSettingsCopy(context: Context): Boolean = runCatching {
        val f = File(context.applicationContext.filesDir, COPY_FILE)
        SettingsSnapshot.apply(context, f.readText())
        f.delete()
        settingsWereReset = false
        true
    }.getOrDefault(false)

    fun describe(context: Context): String {
        if (!BetaPrefs.safeMode) return "off"
        val failures = runCatching { sp(context).getInt(FAILURES, 0) }.getOrDefault(0)
        return buildString {
            append("on")
            if (failures > 0) append(", $failures failed start(s) in a row")
            if (pluginsOff) append(", your plugins are off this time")
            if (settingsWereReset) append(", settings were put back to defaults (a copy is kept)")
        }
    }
}

/**
 * Update health check: after the app was updated, it checks that the settings read, the plugins load and the dictionaries of
 * your languages are there, and keeps the result for the Diagnostics page. The settings are copied once a day while all is well;
 * if a check fails after an update, the last copy from before the update can be put back from Diagnostics.
 */
internal object UpdateHealth {
    private const val FILE = "v12_update_health"
    private const val K_CODE = "checked_version_code"
    private const val K_REPORT = "report"
    private const val K_PROBLEMS = "problems"
    private const val K_DAY = "snapshot_day"
    private const val ROLLING = "health_rolling.json"
    private const val BEFORE = "health_before_update.json"

    data class Result(val lines: List<String>, val problems: Int)

    private fun sp(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun lastReport(context: Context): String? = runCatching { sp(context).getString(K_REPORT, null) }.getOrNull()?.takeIf { it.isNotBlank() }

    fun problems(context: Context): Int = runCatching { sp(context).getInt(K_PROBLEMS, 0) }.getOrDefault(0)

    fun hasBeforeUpdateCopy(context: Context): Boolean = File(context.applicationContext.filesDir, BEFORE).exists()

    fun restoreBeforeUpdate(context: Context): Boolean = runCatching {
        SettingsSnapshot.apply(context, File(context.applicationContext.filesDir, BEFORE).readText())
        sp(context).edit().putInt(K_PROBLEMS, 0).apply()
        true
    }.getOrDefault(false)

    /** Cheap: two preference reads when nothing changed. Call it from a background thread. */
    fun runIfNeeded(context: Context) {
        val app = context.applicationContext
        BetaPrefs.init(app)
        if (!BetaPrefs.healthCheck) return
        runCatching {
            val p = sp(app)
            val last = p.getInt(K_CODE, 0)
            val now = BuildConfig.VERSION_CODE
            if (last == now) {
                rollingSnapshot(app, p)
                return
            }
            val files = app.filesDir
            val rolling = File(files, ROLLING)
            val before = File(files, BEFORE)
            // the copy made by the previous version becomes "before the update"; with none (first run of this feature) copy what is there now
            runCatching {
                if (rolling.exists()) {
                    before.delete()
                    if (!rolling.renameTo(before)) before.writeText(rolling.readText())
                } else before.writeText(SettingsSnapshot.capture(app))
            }
            val r = check(app)
            p.edit().putInt(K_CODE, now).putString(K_REPORT, r.lines.joinToString("\n")).putInt(K_PROBLEMS, r.problems).apply()
        }
    }

    private fun rollingSnapshot(app: Context, p: android.content.SharedPreferences) {
        val day = (System.currentTimeMillis() / 86_400_000L).toInt()
        if (p.getInt(K_DAY, 0) == day || problems(app) > 0) return
        runCatching {
            File(app.filesDir, ROLLING).writeText(SettingsSnapshot.capture(app))
            p.edit().putInt(K_DAY, day).apply()
        }
    }

    fun check(app: Context): Result {
        val lines = ArrayList<String>()
        var problems = 0
        val settings = runCatching { KeyboardPrefs.current(app) }.getOrNull()
        if (settings == null) {
            problems++
            lines += "Settings: could not be read"
        } else lines += "Settings: ok (${runCatching { KeyboardPrefs.prefs(app).all.size }.getOrDefault(0)} values)"

        runCatching { PluginRepository.ensureLoaded(app) }
        val errors = PluginRepository.errors
        if (errors.isEmpty()) lines += "Plugins: ${PluginRepository.plugins.size} loaded, no errors"
        else {
            problems += errors.size
            lines += "Plugins: ${errors.size} could not be loaded"
            errors.take(5).forEach { lines += "  $it" }
        }

        if (settings != null) {
            val missing = runCatching {
                Languages.enabled(settings).mapNotNull { l -> l.dict?.takeIf { !Dictionaries.isInstalled(app, it) } }.distinct()
            }.getOrDefault(emptyList())
            lines += if (missing.isEmpty()) "Dictionaries: all there" else "Dictionaries: missing for ${missing.joinToString()} (they download when needed)"
        }
        if (SafeMode.pluginsOff) lines += "Safe mode: plugins are off this time"
        if (SafeMode.settingsWereReset) {
            problems++
            lines += "Safe mode: the settings were put back to defaults"
        }
        return Result(lines, problems)
    }
}

/**
 * Idle audit: things that must be quiet while the keyboard is hidden (plugin timers, motion sensors) register a counter here, and
 * the diagnostic report lists any that are still running when the keyboard is not on screen.
 */
internal object IdleAudit {
    private val watchers = LinkedHashMap<String, () -> Int>()
    @Volatile private var visible = false

    fun watch(name: String, count: () -> Int) {
        synchronized(watchers) { watchers[name] = count }
    }

    fun shown(value: Boolean) {
        visible = value
    }

    /** Name to how many are still running; empty while the keyboard is on screen (then everything is allowed to run). */
    fun leaks(): Map<String, Int> {
        if (visible) return emptyMap()
        val list = synchronized(watchers) { watchers.entries.map { it.key to it.value } }
        val out = LinkedHashMap<String, Int>()
        for ((name, f) in list) {
            val n = runCatching { f() }.getOrDefault(0)
            if (n > 0) out[name] = n
        }
        return out
    }
}

/**
 * Background batching: disk writes that nobody is waiting for (learned words, the slow-frame log, the key accuracy table) wait
 * until the keyboard is hidden, or the phone is charging, or 90 seconds have passed. Posting a tag again replaces the earlier work
 * with that tag: the newest state wins, so a stretch of typing is one write.
 */
internal object BackgroundBatch {
    private const val MAX_WAIT_MS = 90_000L
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "kb-batch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }
    private val main = Handler(Looper.getMainLooper())
    private val queue = LinkedHashMap<String, () -> Unit>()
    @Volatile private var shown = false
    private var appContext: Context? = null
    private var chargingAt = 0L
    private var chargingNow = false
    private val forceFlush = Runnable { flush() }

    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    private fun charging(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - chargingAt < 30_000L) return chargingNow
        val c = appContext ?: return false
        chargingAt = now
        chargingNow = runCatching {
            val i = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val s = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            s == BatteryManager.BATTERY_STATUS_CHARGING || s == BatteryManager.BATTERY_STATUS_FULL
        }.getOrDefault(false)
        return chargingNow
    }

    /** Runs [work] on a background thread, now or later (see the class text). */
    fun post(tag: String, work: () -> Unit) {
        if (!BetaPrefs.deferWork || !shown || charging()) {
            io.execute { runCatching(work) }
            return
        }
        synchronized(queue) { queue[tag] = work }
        main.removeCallbacks(forceFlush)
        main.postDelayed(forceFlush, MAX_WAIT_MS)
    }

    fun keyboardShown(value: Boolean) {
        shown = value
        if (!value) flush()
    }

    fun flush() {
        main.removeCallbacks(forceFlush)
        val tasks = synchronized(queue) { queue.values.toList().also { queue.clear() } }
        if (tasks.isEmpty()) return
        io.execute { for (t in tasks) runCatching(t) }
    }

    /** How long the learned-word save waits after a word: 3 s as before when charging or with the feature off, otherwise 20 s. */
    fun learnDelayMs(): Long = if (!BetaPrefs.deferWork || charging()) 3000L else 20_000L

    val pending: Int get() = synchronized(queue) { queue.size }
}

/** The key accuracy table (opt-in): counts and finger offsets per key, never text. Kept in one small file. */
internal object KeyAccuracyStore {
    val data = KeyAccuracy()
    private var loaded = false
    private var dirty = false

    private fun file(context: Context) = File(context.applicationContext.filesDir, "key_accuracy.tsv")

    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        runCatching { file(context).takeIf { it.exists() }?.readText()?.let { data.load(it) } }
    }

    fun press(context: Context, key: String, dx: Float?, dy: Float?) {
        ensureLoaded(context)
        data.press(key, dx, dy, SystemClock.uptimeMillis())
        dirty = true
    }

    fun backspace() {
        data.backspace(SystemClock.uptimeMillis())
        dirty = true
    }

    /** Called when the keyboard is hidden. */
    fun save(context: Context) {
        if (!dirty) return
        dirty = false
        val text = data.serialize()
        val f = file(context)
        BackgroundBatch.post("key-accuracy") { runCatching { f.writeText(text) } }
    }

    fun reset(context: Context) {
        data.clear()
        dirty = false
        runCatching { file(context).delete() }
    }
}

/**
 * Photo budget: the keyboard background picture is decoded once to about the size it is shown at (1.25 times the screen width, at
 * most 2048 px), not to the full size of the file. The number of bytes it holds is shown in Diagnostics.
 */
internal object PhotoBudget {
    @Volatile var lastBytes = 0L
        private set

    fun limitFor(widthPixels: Int): Int = (widthPixels * 1.25f).toInt().coerceIn(960, 2048)

    /** The sample size (a power of two) that keeps the long side at [limit] or above. */
    fun sampleFor(longSide: Int, limit: Int): Int {
        var s = 1
        while (longSide / (s * 2) >= limit) s *= 2
        return s
    }

    fun decode(context: Context, f: File): Bitmap? {
        val limit = limitFor(context.resources.displayMetrics.widthPixels)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val long = maxOf(bounds.outWidth, bounds.outHeight)
        val raw = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sampleFor(long, limit) }) ?: return null
        val rawLong = maxOf(raw.width, raw.height)
        val out = if (rawLong > limit) {
            val k = limit / rawLong.toFloat()
            val scaled = Bitmap.createScaledBitmap(raw, (raw.width * k).toInt().coerceAtLeast(1), (raw.height * k).toInt().coerceAtLeast(1), true)
            if (scaled !== raw) raw.recycle()
            scaled
        } else raw
        lastBytes = out.allocationByteCount.toLong()
        return out
    }
}

/**
 * Suggestion work (12.0.0 beta): one thread that yields to the keyboard. Autocorrect and suggestions already run off the main
 * thread and stop as soon as the next key arrives; on this thread they also never take processor time from the main thread and
 * the render thread while a key is being drawn. One thread is enough: every new key cancels the job before it.
 */
internal object PredictionThread {
    val dispatcher: CoroutineDispatcher by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread({
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT + 4) }
                r.run()
            }, "suggestions").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }
}
