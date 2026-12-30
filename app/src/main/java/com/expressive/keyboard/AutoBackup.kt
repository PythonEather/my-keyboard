package com.expressive.keyboard

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 12.1.0 beta 5: automatic backups. A full-backup .zip (see FullBackup) is saved by itself into the Download folder, in a folder of
 * the app's own ([FOLDER]), so it survives an uninstall and can be restored from any file picker. The person picks what goes in
 * ([BackupParts]); nothing leaves the phone. A copy is also made on the first start after an update and just before a part of
 * the keyboard is left off by the part guard. The newest [keep] copies stay. No password: the file is yours, as the phone is.
 */
internal object AutoBackup {
    const val FOLDER = "ExpressiveKeyboardPro"
    private const val PREFS = "v12_auto_backup"
    private const val ENABLED = "enabled"
    private const val SCHEDULE = "schedule"
    private const val KEEP = "keep"
    private const val PARTS = "parts"
    private const val LAST_AT = "last_at"
    private const val LAST_VERSION = "last_version"
    private const val LAST_NOTE = "last_note"

    const val DAILY = 0
    const val WEEKLY = 1
    const val UPDATES_ONLY = 2

    private val busy = AtomicBoolean(false)

    // 12.2.0 beta 81: what the last copy of this run cost (for the report), and the pause between files
    @Volatile private var runAtMs = 0L
    @Volatile private var runTookMs = 0L
    @Volatile private var runCpuMs = 0L
    @Volatile private var runPausedMs = 0L
    @Volatile private var runUrgent = false

    /**
     * 12.2.0 beta 81: called between the files of a copy. An automatic copy waits here while the keyboard or a game screen is on, so a copy that
     * started while nothing was open no longer runs on under a game (the report of beta 80 showed this thread using 20% of a core during a game).
     * A copy the person asked for, or one made just before a part is switched off, never waits.
     */
    private fun waitForQuiet() {
        if (runUrgent) return
        var waited = 0L
        while ((GameHost.keyboardWindowShown || ScriptHost.screenInActivity || GameSessions.active) && waited < 20L * 60_000L) {
            Thread.sleep(1_000L)
            waited += 1_000L
        }
        runPausedMs += waited
    }

    /** One report line about the automatic copy: the settings, and what the last copy of this run cost. */
    fun reportLine(context: Context): String {
        val app = context.applicationContext
        val sched = when (schedule(app)) {
            DAILY -> "every day"
            WEEKLY -> "every week"
            else -> "only after updates"
        }
        val head = "Automatic backup: " + (if (enabled(app)) "on, $sched" else "off") + ", newest " + keep(app) + " copies kept in " + whereText()
        if (runAtMs == 0L) return head + "; no copy was made in this run of the app" + (lastNote(app).takeIf { it.isNotEmpty() }?.let { " (last saved: $it)" } ?: "")
        return head + "; last copy of this run: " + lastNote(app) + ", took " + runTookMs / 1000L + " s, its thread used " + runCpuMs / 1000L + " s of CPU, waited " +
            runPausedMs / 1000L + " s for the keyboard or a game screen"
    }

    /** The numbers of the last copy for the diagnosis at the top of the report. */
    internal fun lastRunInfo(context: Context): DxBackup {
        val app = context.applicationContext
        val sched = when (schedule(app)) {
            DAILY -> "every day"
            WEEKLY -> "every week"
            else -> "only after updates"
        }
        return DxBackup(runAtMs > 0L, runTookMs, runCpuMs, runPausedMs, lastNote(app), keep(app), sched, enabled(app))
    }

    private fun sp(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = sp(context).getBoolean(ENABLED, true)
    fun setEnabled(context: Context, on: Boolean) { sp(context).edit().putBoolean(ENABLED, on).apply() }

    fun schedule(context: Context): Int = sp(context).getInt(SCHEDULE, DAILY).coerceIn(DAILY, UPDATES_ONLY)
    fun setSchedule(context: Context, value: Int) { sp(context).edit().putInt(SCHEDULE, value).apply() }

    /** A new install keeps 3 copies. One that already made copies stays at 7 until the person chooses, so nothing is deleted unasked. */
    fun keep(context: Context): Int {
        val p = sp(context)
        if (!p.contains(KEEP)) p.edit().putInt(KEEP, if (p.getLong(LAST_AT, 0L) == 0L) 3 else 7).apply()
        return p.getInt(KEEP, 3).coerceIn(1, 60)
    }
    fun setKeep(context: Context, value: Int) { sp(context).edit().putInt(KEEP, value.coerceIn(1, 60)).apply() }

    fun parts(context: Context): Set<String> {
        val saved = sp(context).getStringSet(PARTS, null)?.toSet() ?: return BackupParts.DEFAULT
        return saved.filter { it in BackupParts.ALL }.toSet()
    }

    fun setPart(context: Context, part: String, on: Boolean) {
        val now = parts(context)
        sp(context).edit().putStringSet(PARTS, if (on) now + part else now - part).apply()
    }

    /** One line about the last backup, for the settings screen. */
    fun lastNote(context: Context): String = sp(context).getString(LAST_NOTE, "").orEmpty()

    /** Where the copies are saved, in words. */
    fun whereText(): String =
        if (Build.VERSION.SDK_INT >= 29) "Download/$FOLDER" else "Download/$FOLDER (or Android/data/<app>/files/Backups on this Android version)"

    /** Called when the keyboard has been on screen for a moment: makes a copy if one is due (a new day, a new week, or a new version of the app). */
    fun runIfDue(context: Context) {
        val app = context.applicationContext
        if (!enabled(app)) return
        val p = sp(app)
        val now = System.currentTimeMillis()
        val last = p.getLong(LAST_AT, 0L)
        val updated = p.getInt(LAST_VERSION, 0) != BuildConfig.VERSION_CODE
        val due = when {
            last == 0L -> true
            updated -> true
            schedule(app) == DAILY -> now - last >= 20L * 60 * 60 * 1000
            schedule(app) == WEEKLY -> now - last >= 6L * 24 * 60 * 60 * 1000
            else -> false
        }
        if (due) runAsync(app, if (updated && last != 0L) "update" else "auto")
    }

    /**
     * Makes a copy on a background thread of low priority, a little later so the keyboard that has just opened is not slowed.
     * [reason]: "auto", "update", "before-off" or "manual". With automatic backups switched off only "manual" writes anything.
     */
    fun runAsync(context: Context, reason: String) {
        val app = context.applicationContext
        if (reason != "manual" && !enabled(app)) return
        if (!busy.compareAndSet(false, true)) return
        val t = Thread({
            try {
                // beta 84: the thread is in the background group (the profile showed 9 s of processor on it while the keyboard was in use)
                runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_LOWEST) }
                if (reason != "manual") Thread.sleep(30_000L)
                // a copy that is not urgent waits until the keyboard and any game screen are off the screen (at most 20 minutes)
                if (reason == "auto" || reason == "update") {
                    var waited = 0L
                    while ((GameHost.keyboardWindowShown || ScriptHost.screenInActivity || GameSessions.active) && waited < 20L * 60_000L) {
                        Thread.sleep(5_000L)
                        waited += 5_000L
                    }
                }
                runUrgent = reason == "manual" || reason == "before-off"
                runPausedMs = 0L
                val startedAt = android.os.SystemClock.elapsedRealtime()
                val cpuStart = android.os.Debug.threadCpuTimeNanos()
                val note = runCatching { create(app, reason) }
                    .fold({ it }, { "failed: " + (it.message ?: it.javaClass.simpleName) })
                runTookMs = android.os.SystemClock.elapsedRealtime() - startedAt
                runCpuMs = (android.os.Debug.threadCpuTimeNanos() - cpuStart) / 1_000_000L
                runAtMs = System.currentTimeMillis()
                sp(app).edit().putLong(LAST_AT, System.currentTimeMillis()).putInt(LAST_VERSION, BuildConfig.VERSION_CODE).putString(LAST_NOTE, note).apply()
            } catch (_: InterruptedException) {
                // the process is going away: nothing to do
            } finally {
                busy.set(false)
            }
        }, "auto-backup")
        t.isDaemon = true
        t.priority = Thread.MIN_PRIORITY
        t.start()
    }

    /** Writes one copy and removes the oldest ones beyond [keep]. Returns a line describing it. */
    /** 12.2.0 beta 108: for the Storage section of the Backup page. */
    fun storedSize(c: Context): Long {
        val app = c.applicationContext
        if (Build.VERSION.SDK_INT < 29) return folder(app).listFiles { f -> f.name.startsWith("backup-") && f.name.endsWith(".zip") }?.sumOf { it.length() } ?: 0L
        var sum = 0L
        app.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns.SIZE),
            MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ? AND " + MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?",
            arrayOf(Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER + "%", "backup-%.zip"), null
        )?.use { q -> while (q.moveToNext()) sum += q.getLong(0) }
        return sum
    }

    /** Keeps only the 3 newest copies from now on and removes the older ones at once. */
    fun keepThree(c: Context) {
        val app = c.applicationContext
        setKeep(app, 3)
        Thread({ prune(app) }, "auto-backup-prune").start()
    }

    fun deleteAll(c: Context) {
        val app = c.applicationContext
        if (Build.VERSION.SDK_INT >= 29) pruneMediaStore(app, 0)
        else folder(app).listFiles { f -> f.name.startsWith("backup-") && f.name.endsWith(".zip") }?.forEach { it.delete() }
    }

    private fun create(app: Context, reason: String): String {
        val parts = parts(app)
        val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
        val suffix = if (reason == "update" || reason == "before-off") "-$reason" else ""
        val name = "backup-$stamp$suffix.zip"
        val personal = BackupParts.TYPED in parts
        val keys = BackupParts.KEYS in parts
        val size = if (Build.VERSION.SDK_INT >= 29) writeMediaStore(app, name, parts, personal, keys) else writeFile(app, name, parts, personal, keys)
        // the older copies go only after the new one is written and is not empty
        if (size > 0L) prune(app)
        return name + " (" + formatSize(size) + ")"
    }

    @RequiresApi(29)
    private fun writeMediaStore(app: Context, name: String, parts: Set<String>, personal: Boolean, keys: Boolean): Long {
        val resolver = app.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER)
            // pending: hidden from other apps until the zip is complete, so a kill in the middle never leaves a broken backup in sight
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Could not create the file in Download")
        try {
            val out = resolver.openOutputStream(uri) ?: error("Could not open the file")
            out.use { FullBackup.export(app, it, personal, keys, parts, between = { waitForQuiet() }) }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            return resolver.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getLong(0) else 0L
            } ?: 0L
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    /** Android 9 and older: a folder in Download if the app may write there, else the app's own folder. Written as .part, then renamed. */
    private fun writeFile(app: Context, name: String, parts: Set<String>, personal: Boolean, keys: Boolean): Long {
        val dir = folder(app)
        val part = File(dir, "$name.part")
        val target = File(dir, name)
        try {
            part.outputStream().use { FullBackup.export(app, it, personal, keys, parts, between = { waitForQuiet() }) }
            check(part.renameTo(target)) { "Could not finish the file" }
            return target.length()
        } catch (t: Throwable) {
            runCatching { part.delete() }
            throw t
        }
    }

    private fun folder(app: Context): File {
        val pub = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER)
        if ((pub.isDirectory || pub.mkdirs()) && pub.canWrite()) return pub
        val own = File(app.getExternalFilesDir(null) ?: app.filesDir, "Backups")
        own.mkdirs()
        return own
    }

    private fun prune(app: Context) {
        val keep = keep(app)
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) pruneMediaStore(app, keep)
            else folder(app).listFiles { f -> f.name.startsWith("backup-") && f.name.endsWith(".zip") }
                ?.sortedByDescending { it.lastModified() }?.drop(keep)?.forEach { it.delete() }
        }
    }

    @RequiresApi(29)
    private fun pruneMediaStore(app: Context, keep: Int) {
        val resolver = app.contentResolver
        val ids = ArrayList<Long>()
        resolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.MediaColumns._ID),
            MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ? AND " + MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?",
            arrayOf(Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER + "%", "backup-%.zip"),
            MediaStore.MediaColumns.DATE_ADDED + " DESC"
        )?.use { c -> while (c.moveToNext()) ids += c.getLong(0) }
        for (id in ids.drop(keep)) runCatching { resolver.delete(ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id), null, null) }
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024L * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024L -> (bytes / 1024).toString() + " KB"
        else -> "$bytes B"
    }
}

private fun ab(en: String, ru: String) = if (I18n.lang == "ru") ru else en

/** Settings → Backup: the automatic backup. */
@Composable
internal fun AutoBackupSection() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    // reading the tick makes the screen read the saved values again after a change
    val reread = tick
    val on = remember(reread) { AutoBackup.enabled(context) }
    val schedule = remember(reread) { AutoBackup.schedule(context) }
    val keep = remember(reread) { AutoBackup.keep(context) }
    val parts = remember(reread) { AutoBackup.parts(context) }
    val note = remember(reread) { AutoBackup.lastNote(context) }

    SettingsSection(ab("Automatic backup", "Автоматическая копия")) {
        InfoCard(
            Icons.Rounded.Info,
            ab(
                "Saves a .zip into ${AutoBackup.whereText()} by itself. No password: the file is as private as your phone. Pick what goes in below.",
                "Сама сохраняет .zip в ${AutoBackup.whereText()}. Без пароля: файл защищён так же, как телефон. Ниже выберите, что сохранять."
            )
        )
        ToggleItem(Icons.Rounded.Upload, ab("Back up automatically", "Копировать автоматически"), ab("Also after an update and before a part of the keyboard is switched off", "Ещё после обновления и перед отключением части клавиатуры"), on) {
            AutoBackup.setEnabled(context, it)
            tick++
        }
        ActionItem(
            Icons.Rounded.History, ab("How often", "Как часто"),
            when (schedule) {
                AutoBackup.DAILY -> ab("Every day (tap to change)", "Каждый день (нажмите, чтобы сменить)")
                AutoBackup.WEEKLY -> ab("Every week (tap to change)", "Каждую неделю (нажмите, чтобы сменить)")
                else -> ab("Only after updates (tap to change)", "Только после обновлений (нажмите, чтобы сменить)")
            },
            onClick = { AutoBackup.setSchedule(context, (schedule + 1) % 3); tick++ }
        )
        ActionItem(
            Icons.Rounded.Restore, ab("Copies kept", "Сколько копий хранить"),
            ab("The newest $keep (tap to change)", "Последние $keep (нажмите, чтобы сменить)"),
            onClick = {
                val options = listOf(3, 7, 14, 30)
                AutoBackup.setKeep(context, options.firstOrNull { it > keep } ?: options.first())
                tick++
            }
        )
        if (keep > 3) {
            ActionItem(
                Icons.Rounded.Delete, ab("Keep only 3", "Оставить только 3"),
                ab("Tap to delete older automatic copies now", "Нажмите, чтобы удалить старые автокопии"),
                onClick = { AutoBackup.keepThree(context); tick++ }
            )
        }
        for (part in BackupParts.ALL) {
            ToggleItem(Icons.Rounded.Check, BackupParts.label(part), null, part in parts) {
                AutoBackup.setPart(context, part, it)
                tick++
            }
        }
        ActionItem(
            Icons.Rounded.Download, ab("Back up now", "Копировать сейчас"),
            if (note.isEmpty()) ab("Nothing saved yet", "Пока ничего не сохранено") else ab("Last: ", "Последняя: ") + note,
            onClick = {
                AutoBackup.runAsync(context, "manual")
                android.widget.Toast.makeText(context, ab("Backing up in the background", "Копия делается в фоне"), android.widget.Toast.LENGTH_SHORT).show()
            }
        )
    }
}
