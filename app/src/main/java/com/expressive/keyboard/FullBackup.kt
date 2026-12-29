package com.expressive.keyboard

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.Deflater
import java.util.zip.ZipOutputStream

/**
 * Full backup: every file in the app's files folder and every SharedPreferences, in one .zip.
 * Layout: manifest.json, prefs/<name>.json, files/<path>.
 */
internal object FullBackup {
    private const val FORMAT = 1
    private const val MAX_BYTES = 2L * 1024 * 1024 * 1024
    private const val MAX_ENTRIES = 50_000
    /** Tied to this phone (folder permission), never copied. */
    private val DEVICE_PREFS = setOf("expressive_keyboard_local", "v12_safe_mode", "pocketlight_mcp")
    internal val PERSONAL_PREFS = setOf(WordPredictorEngine.DATA_PREFS, "typing_history")
    internal val PERSONAL_FILES = setOf("clip_history.json", "clips", "clip_categories.json")
    /** Files that are already packed: storing them costs no CPU and loses nothing. */
    private val PACKED = setOf("png", "jpg", "jpeg", "webp", "gif", "ogg", "mp3", "m4a", "aac", "mp4", "webm", "zip", "apk", "rwmod", "gz", "jar")
    private val PREF_NAME = Regex("[A-Za-z0-9._-]+")

    /**
     * [parts] (12.1.0 beta 5, see [BackupParts]): null saves everything the two flags allow, as before; a set saves only those parts and
     * the manifest says which, so a restore knows what the file holds and leaves the rest of the phone alone.
     */
    fun export(context: Context, out: OutputStream, personal: Boolean, keys: Boolean, parts: Set<String>? = null, between: (() -> Unit)? = null) {
        WordPredictorEngine.flush()
        TypingHistory.flush(context)
        Thread.sleep(500)
        ZipOutputStream(out.buffered()).use { zip ->
            // beta 8: fastest level (the default level used 112 s of CPU for one copy); pictures, sounds and archives are already packed, so they are only stored
            zip.setLevel(Deflater.BEST_SPEED)
            fun text(name: String, value: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            text("manifest.json", JSONObject()
                .put("format", FORMAT)
                .put("personal", personal)
                .put("keys", keys)
                .put("filesDir", context.filesDir.absolutePath)
                .apply { if (parts != null) put("parts", JSONArray(parts.toList())) }
                .toString())
            val prefFiles = File(context.applicationInfo.dataDir, "shared_prefs").listFiles().orEmpty()
            for (file in prefFiles) {
                between?.invoke()   // 12.2.0 beta 81: the automatic copy waits here while the keyboard or a game screen is on
                if (file.extension != "xml") continue
                val name = file.nameWithoutExtension
                if (!PREF_NAME.matches(name) || name in DEVICE_PREFS || (!personal && name in PERSONAL_PREFS)) continue
                if (parts != null && BackupParts.ofPref(name) !in parts) continue
                val json = JSONObject()
                for ((key, value) in context.getSharedPreferences(name, Context.MODE_PRIVATE).all) {
                    var v: Any = value ?: continue
                    if (key in SecretBox.SECRET_PREFS) {
                        if (!keys) continue
                        v = SecretBox.decrypt(v.toString())
                    }
                    val pair = when (v) {
                        is Boolean -> JSONArray().put("b").put(v)
                        is Int -> JSONArray().put("i").put(v)
                        is Long -> JSONArray().put("l").put(v)
                        is Float -> if (v.isNaN() || v.isInfinite()) null else JSONArray().put("f").put(v.toDouble())
                        is String -> JSONArray().put("s").put(v)
                        is Set<*> -> JSONArray().put("set").put(JSONArray(v.toList()))
                        else -> null
                    }
                    if (pair != null) json.put(key, pair)
                }
                text("prefs/$name.json", json.toString())
            }
            val root = context.filesDir
            root.walkTopDown().filter { it.isFile && it.extension != "tmp" }.forEach { file ->
                between?.invoke()
                val path = file.relativeTo(root).invariantSeparatorsPath
                val top = path.substringBefore('/')
                if ((personal || top !in PERSONAL_FILES) && (parts == null || BackupParts.ofFile(top) in parts)) {
                    zip.setLevel(if (file.extension.lowercase() in PACKED) Deflater.NO_COMPRESSION else Deflater.BEST_SPEED)
                    zip.putNextEntry(ZipEntry("files/$path"))
                    // beta 8: the pause check runs every 256 KB inside a big file too, not only between files
                    file.inputStream().use { input ->
                        val buf = ByteArray(64 * 1024)
                        var sinceCheck = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            zip.write(buf, 0, n)
                            sinceCheck += n
                            if (sinceCheck >= 256 * 1024) { sinceCheck = 0; between?.invoke() }
                        }
                    }
                    zip.closeEntry()
                }
            }
        }
    }

    /** The parts a backup file holds (its manifest is the first entry, so this reads almost nothing). Empty if it is not a full backup. */
    fun partsIn(input: InputStream): Set<String> = runCatching {
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == "manifest.json") {
                    val info = JSONObject(zip.readBytes().toString(Charsets.UTF_8))
                    if (info.optInt("format") != FORMAT) return@use emptySet<String>()
                    return@use BackupParts.use(info, null)
                }
            }
            emptySet<String>()
        }
    }.getOrDefault(emptySet())

    /** Reads and checks the whole archive first; the app's data is only touched if all of it is good. */
    fun restore(context: Context, input: InputStream, only: Set<String>? = null) {
        val stage = File(context.cacheDir, "full_restore")
        val old = File(context.cacheDir, "full_restore_old")
        stage.deleteRecursively()
        old.deleteRecursively()
        val files = File(stage, "files").apply { mkdirs() }
        try {
            var manifest: JSONObject? = null
            val prefs = LinkedHashMap<String, JSONObject>()
            var total = 0L
            var count = 0
            ZipInputStream(input.buffered()).use { zip ->
                val buffer = ByteArray(64 * 1024)
                fun read(sink: OutputStream) {
                    while (true) {
                        val n = zip.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= MAX_BYTES) { "Backup is too big" }
                        sink.write(buffer, 0, n)
                    }
                }
                fun json(): JSONObject {
                    val bytes = java.io.ByteArrayOutputStream()
                    read(bytes)
                    return JSONObject(bytes.toString("UTF-8"))
                }
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(++count <= MAX_ENTRIES) { "Too many files" }
                    if (entry.isDirectory) continue
                    val name = entry.name
                    when {
                        name == "manifest.json" -> manifest = json()
                        name.startsWith("prefs/") -> {
                            val pref = name.removePrefix("prefs/").removeSuffix(".json")
                            require(PREF_NAME.matches(pref)) { "Bad name: $name" }
                            prefs[pref] = json()
                        }
                        name.startsWith("files/") -> {
                            val target = File(files, name.removePrefix("files/"))
                            require(target.canonicalPath.startsWith(files.canonicalPath + File.separator)) { "Unsafe path: $name" }
                            target.parentFile?.mkdirs()
                            target.outputStream().use { read(it) }
                        }
                    }
                }
            }
            val info = requireNotNull(manifest) { "This is not a full backup" }
            require(info.optInt("format") == FORMAT) { "Unsupported backup version" }
            // what the file holds (12.1.0 beta 5): a partial backup lists its parts, an older full one holds everything its two flags allowed
            val use = BackupParts.use(info, only)
            val keys = BackupParts.KEYS in use
            val oldPath = info.optString("filesDir")
            val newPath = context.filesDir.absolutePath
            fun moved(s: String) = if (oldPath.isEmpty()) s else s.replace(oldPath, newPath)
            // parse every value before changing anything
            val parsed = prefs.filterKeys { it !in DEVICE_PREFS && BackupParts.ofPref(it) in use }.mapValues { (_, json) ->
                json.keys().asSequence().associateWith { key ->
                    val pair = json.getJSONArray(key)
                    val value: Any = when (pair.getString(0)) {
                        "b" -> pair.getBoolean(1)
                        "i" -> pair.getInt(1)
                        "l" -> pair.getLong(1)
                        "f" -> pair.getDouble(1).toFloat()
                        "s" -> moved(pair.getString(1))
                        "set" -> pair.getJSONArray(1).let { a -> (0 until a.length()).map { moved(a.getString(it)) }.toSet() }
                        else -> error("Unknown value type")
                    }
                    value
                }
            }
            swapFiles(context.filesDir, files, old) { name -> BackupParts.ofFile(name) in use }
            for ((name, values) in parsed) {
                val sp = context.getSharedPreferences(name, Context.MODE_PRIVATE)
                // keys that were left out of the backup stay as they are on this phone
                val kept = if (keys) emptyMap<String, String>() else
                    SecretBox.SECRET_PREFS.mapNotNull { k -> (sp.all[k] as? String)?.let { k to it } }.toMap()
                val e = sp.edit().clear()
                kept.forEach { (k, v) -> e.putString(k, v) }
                for ((key, v) in values) {
                    when (v) {
                        is Boolean -> e.putBoolean(key, v)
                        is Int -> e.putInt(key, v)
                        is Long -> e.putLong(key, v)
                        is Float -> e.putFloat(key, v)
                        is String -> e.putString(key, if (key in SecretBox.SECRET_PREFS) SecretBox.encrypt(v) else v)
                        is Set<*> -> e.putStringSet(key, v.map { it.toString() }.toSet())
                    }
                }
                check(e.commit()) { "Could not save settings" }
            }
        } finally {
            stage.deleteRecursively()
        }
        old.deleteRecursively()
    }

    private fun swapFiles(root: File, staged: File, old: File, include: (String) -> Boolean) {
        old.mkdirs()
        val added = mutableListOf<File>()
        try {
            root.listFiles().orEmpty().filter { include(it.name) }.forEach {
                check(it.renameTo(File(old, it.name))) { "Could not move ${it.name}" }
            }
            staged.listFiles().orEmpty().filter { include(it.name) }.forEach {
                val target = File(root, it.name)
                check(it.renameTo(target)) { "Could not restore ${it.name}" }
                added += target
            }
        } catch (e: Exception) {
            added.forEach { it.deleteRecursively() }
            old.listFiles().orEmpty().forEach { it.renameTo(File(root, it.name)) }
            throw e
        }
    }
}

/**
 * 12.1.0 beta 5: the parts a backup can hold, so a person can pick what goes in and, on restore, what comes back.
 * [SETTINGS] every preference except typed data and keys, [PLUGINS] your plugins and their files, [LOOK] everything else in the app's
 * files (themes, pictures, fonts, sounds, emoji), [PLUGIN_MEDIA] and [DICTS] are big and can be fetched again, [TYPED] learned words,
 * clipboard and typing stats, [KEYS] API keys (saved unprotected).
 */
internal object BackupParts {
    const val SETTINGS = "settings"
    const val PLUGINS = "plugins"
    const val LOOK = "look"
    const val PLUGIN_MEDIA = "plugin_media"
    const val DICTS = "dicts"
    const val TYPED = "typed"
    const val KEYS = "keys"

    val ALL = listOf(SETTINGS, PLUGINS, LOOK, PLUGIN_MEDIA, DICTS, TYPED, KEYS)
    /** What a new automatic backup holds until the person changes it: no typed data and no keys. */
    val DEFAULT = setOf(SETTINGS, PLUGINS, LOOK)

    private val PLUGIN_DIRS = setOf("plugins", "plugin_files", "plugin_snapshots", "ai_workspace", "pocket_guard")
    private val MEDIA_DIRS = setOf("plugin_media", "plugin_media_new")

    fun ofFile(top: String): String = when {
        top in FullBackup.PERSONAL_FILES -> TYPED
        top in PLUGIN_DIRS -> PLUGINS
        top in MEDIA_DIRS -> PLUGIN_MEDIA
        top == "dicts" -> DICTS
        else -> LOOK
    }

    fun ofPref(name: String): String = if (name in FullBackup.PERSONAL_PREFS) TYPED else SETTINGS

    /** The parts to use from a backup with this manifest, limited to [only] if given. */
    fun use(info: JSONObject, only: Set<String>?): Set<String> {
        val listed = info.optJSONArray("parts")
        val held: Set<String> = if (listed != null) (0 until listed.length()).map { listed.getString(it) }.toSet()
        else ALL.filter { (it != TYPED || info.optBoolean("personal")) && (it != KEYS || info.optBoolean("keys")) }.toSet()
        return if (only == null) held else held.intersect(only)
    }

    fun label(part: String): String = when (part) {
        SETTINGS -> l("Keyboard settings", "Настройки клавиатуры")
        PLUGINS -> l("Plugins and their files", "Плагины и их файлы")
        LOOK -> l("Themes, pictures, fonts, sounds", "Темы, картинки, шрифты, звуки")
        PLUGIN_MEDIA -> l("Plugin music and media (big)", "Музыка и медиа плагинов (большое)")
        DICTS -> l("Downloaded dictionaries (big)", "Скачанные словари (большое)")
        TYPED -> l("Typed data: learned words, clipboard, stats", "Набранные данные: слова, буфер, статистика")
        KEYS -> l("API keys (saved unprotected)", "Ключи API (хранятся без защиты)")
        else -> part
    }
}

private fun l(en: String, ru: String) = if (I18n.lang == "ru") ru else en

@Composable
internal fun FullBackupSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var personal by remember { mutableStateOf(true) }
    var keys by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Uri?>(null) }
    fun toast(s: String) = Toast.makeText(context, s, Toast.LENGTH_LONG).show()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) scope.launch {
            busy = true
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val out = context.contentResolver.openOutputStream(uri) ?: error("Cannot open file")
                    out.use { FullBackup.export(context, it, personal, keys) }
                }
            }
            busy = false
            toast(r.fold({ l("Full backup saved", "Полная копия сохранена") }, { l("Backup failed: ", "Ошибка копии: ") + it.message }))
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> pending = uri }

    SettingsSection(l("Full backup", "Полная копия")) {
        ToggleItem(
            Icons.Rounded.History, l("Include typed data", "Включить набранные данные"),
            l("Learned words, clipboard, typing stats", "Выученные слова, буфер, статистика"), personal
        ) { personal = it }
        ToggleItem(
            Icons.Rounded.Key, l("Include API keys", "Включить ключи API"),
            l("Saved unprotected: do not share the file", "Хранятся без защиты: не передавайте файл"), keys
        ) { keys = it }
        ActionItem(
            Icons.Rounded.Upload, l("Save everything", "Сохранить всё"),
            if (busy) l("Working, keep this screen open…", "Идёт работа, не закрывайте экран…")
            else l("Settings, mods and their data, themes, pictures, sounds → .zip", "Настройки, моды и их данные, темы, картинки, звуки → .zip"),
            onClick = { if (!busy) save.launch("expressive-keyboard-full-backup.zip") }
        )
        ActionItem(
            Icons.Rounded.Download, l("Restore everything", "Восстановить всё"),
            l("From a full backup .zip", "Из полной копии .zip"),
            onClick = { if (!busy) runCatching { open.launch(arrayOf("*/*")) }.onFailure { toast(l("No file picker", "Нет выбора файлов")) } }
        )
    }

    // 12.1.0 beta 5: the file says which parts it holds; the person picks which of them come back
    var avail by remember { mutableStateOf<List<String>>(emptyList()) }
    var chosen by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(pending) {
        val uri = pending
        if (uri == null) {
            avail = emptyList()
            chosen = emptySet()
        } else {
            val found = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { FullBackup.partsIn(it) } }.getOrNull() ?: emptySet<String>()
            }
            avail = BackupParts.ALL.filter { it in found }
            chosen = avail.toSet()
        }
    }

    pending?.let { uri ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(l("Restore from this backup?", "Восстановить из этой копии?")) },
            text = {
                Column {
                    Text(l(
                        "Only the parts you tick are replaced; the rest of the app stays as it is. Plugins may be switched on with their permissions, so only restore a backup you made yourself. The app will close when done.",
                        "Заменяются только отмеченные части, остальное остаётся как есть. Плагины могут включиться со своими разрешениями, восстанавливайте только свою копию. Потом приложение закроется."
                    ))
                    if (avail.isEmpty()) Text(l("This file is not a full backup.", "Это не полная копия."), modifier = Modifier.padding(top = 8.dp))
                    for (part in avail) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { chosen = if (part in chosen) chosen - part else chosen + part }.padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = part in chosen, onCheckedChange = { chosen = if (it) chosen + part else chosen - part })
                            Text(BackupParts.label(part))
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = chosen.isNotEmpty(), onClick = {
                    val only = chosen
                    pending = null
                    busy = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            runCatching {
                                val input = context.contentResolver.openInputStream(uri) ?: error("Cannot open file")
                                input.use { FullBackup.restore(context, it, only) }
                            }
                        }
                        busy = false
                        if (r.isSuccess) {
                            toast(l("Restored. Open the app again", "Готово. Откройте приложение снова"))
                            delay(700)
                            // a fresh process, so nothing in memory overwrites the restored data
                            android.os.Process.killProcess(android.os.Process.myPid())
                        } else toast(l("Restore failed: ", "Ошибка восстановления: ") + r.exceptionOrNull()?.message)
                    }
                }) { Text(l("Restore", "Восстановить")) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(l("Cancel", "Отмена")) } }
        )
    }
}
