package com.expressive.keyboard

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * 12.1.0 alpha 16: emoji picture styles that are downloaded when you pick them. Only Twemoji stays inside the APK (the default
 * look); Noto, Blob and OpenMoji (11 MB together) live in the `emoji-packs` folder of the repository and come down as one
 * folder per style: `index.txt` and the sheets `0.webp` and up, the same files the APK used to carry. A pack is written to a
 * temporary folder first and renamed only when every file has the size the manifest says, so a cut connection leaves nothing
 * half done.
 */
internal object EmojiPacks {
    const val BUNDLED = "twemoji"
    private const val BASE = "https://raw.githubusercontent.com/PythonEather/my-keyboard/main/emoji-packs"
    private const val READY = "ready"

    /** Bumps when a pack is added or removed, so the emoji panel and the style picker draw again. */
    var version by mutableIntStateOf(0)

    /** Style id to percent done, only while it downloads. */
    var progress by mutableStateOf<Map<String, Int>>(emptyMap())

    /** Style id to the reason the last download failed. */
    var errors by mutableStateOf<Map<String, String>>(emptyMap())

    private val running = ConcurrentHashMap.newKeySet<String>()
    private val ready = ConcurrentHashMap<String, Boolean>()
    private val autoTried = ConcurrentHashMap.newKeySet<String>()
    private val scope = CoroutineScope(Dispatchers.IO + BackgroundErrors)

    fun isBundled(style: String) = style == BUNDLED

    /** Styles that need a download before they show pictures. */
    fun isPack(style: String) = !isBundled(style) && EmojiStyles.isImageStyle(style)

    fun dir(context: Context, style: String) = File(File(context.applicationContext.filesDir, "emoji"), style)

    fun installed(context: Context, style: String): Boolean =
        isBundled(style) || ready.getOrPut(style) { File(dir(context, style), READY).exists() }

    /** About how much a pack is to download, for the picker (the real sizes are in manifest.txt). */
    fun sizeLabel(style: String): String = when (style) {
        "noto" -> "3.2 MB"
        "blob" -> "4.3 MB"
        "openmoji" -> "3.6 MB"
        else -> ""
    }

    private fun setProgress(style: String, percent: Int?) {
        progress = if (percent == null) progress - style else progress + (style to percent)
    }

    private fun openUrl(url: String): java.io.InputStream {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
        }
        if (conn.responseCode != 200) {
            conn.disconnect()
            throw IllegalStateException("server answered ${conn.responseCode}")
        }
        return conn.inputStream
    }

    private fun fetchFile(url: String, target: File, size: Long) {
        var last: Throwable? = null
        repeat(2) {
            try {
                openUrl(url).use { input -> target.outputStream().use { out -> input.copyTo(out) } }
                if (target.length() != size) throw IllegalStateException("${target.name} came down with the wrong size")
                return
            } catch (e: Throwable) {
                last = e
                target.delete()
            }
        }
        throw last ?: IllegalStateException("download failed")
    }

    suspend fun download(context: Context, style: String): Result<Unit> = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        if (!isPack(style)) return@withContext Result.failure(IllegalArgumentException("not a downloadable style"))
        if (installed(app, style)) return@withContext Result.success(Unit)
        if (!running.add(style)) return@withContext Result.failure(IllegalStateException("already downloading"))
        errors = errors - style
        setProgress(style, 0)
        val r = runCatching {
            val manifest = openUrl("$BASE/manifest.txt").use { it.bufferedReader().readText() }
            val files = EmojiPackManifest.parse(manifest, style)
            require(files.any { it.first == "index.txt" } && files.size > 1) { "the pack is not on the server" }
            val root = File(app.filesDir, "emoji")
            val tmp = File(root, "$style.tmp")
            tmp.deleteRecursively()
            check(tmp.mkdirs()) { "no room to save the pack" }
            val total = files.sumOf { it.second }
            var done = 0L
            for ((name, size) in files) {
                fetchFile("$BASE/$style/$name", File(tmp, name), size)
                done += size
                setProgress(style, (done * 100 / total).toInt().coerceIn(0, 99))
            }
            File(tmp, READY).writeText("ok")
            val target = dir(app, style)
            target.deleteRecursively()
            check(tmp.renameTo(target)) { "could not save the pack" }
        }
        ready.remove(style)
        EmojiStyles.forget(style)
        running.remove(style)
        setProgress(style, null)
        if (r.isFailure) errors = errors + (style to (r.exceptionOrNull()?.message ?: "failed"))
        withContext(Dispatchers.Main) { version++ }
        r
    }

    /** Downloads a pack and, when it is there, makes it the emoji style (the picker uses this). */
    fun downloadAndSelect(context: Context, style: String) {
        val app = context.applicationContext
        scope.launch {
            if (download(app, style).isSuccess) KeyboardPrefs.edit(app) { putString("emoji_style", style) }
        }
    }

    fun delete(context: Context, style: String) {
        if (!isPack(style)) return
        val app = context.applicationContext
        scope.launch {
            dir(app, style).deleteRecursively()
            ready.remove(style)
            EmojiStyles.forget(style)
            errors = errors - style
            // the style in use is gone, so go back to the system emoji (otherwise the next start would fetch it again)
            if (KeyboardPrefs.current(app).emojiStyle == style) KeyboardPrefs.edit(app) { putString("emoji_style", EmojiStyles.SYSTEM) }
            withContext(Dispatchers.Main) { version++ }
        }
    }

    private fun onWifi(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        cm != null && !cm.isActiveNetworkMetered
    }.getOrDefault(false)

    /**
     * After the update the style you picked may be one of the packs, which is not on the phone yet. Fetch it once per start, and
     * only on a network that is not metered, so a phone on mobile data keeps the system emoji until you tap the style.
     */
    fun ensureSelected(context: Context) {
        val app = context.applicationContext
        val style = KeyboardPrefs.current(app).emojiStyle
        if (!isPack(style) || installed(app, style)) return
        if (!autoTried.add(style) || !onWifi(app)) return
        scope.launch { download(app, style) }
    }
}

/** The list of files of the emoji packs (`emoji-packs/manifest.txt`): one line `style/file bytes` per file. No Android in here, so a computer test runs it. */
internal object EmojiPackManifest {
    /** Lines of other styles, blank lines, broken lines and names that point outside the pack folder are skipped. */
    fun parse(text: String, style: String): List<Pair<String, Long>> {
        val out = ArrayList<Pair<String, Long>>()
        for (line in text.lineSequence()) {
            val parts = line.trim().split(' ')
            if (parts.size != 2) continue
            val path = parts[0]
            if (!path.startsWith("$style/")) continue
            val name = path.substring(style.length + 1)
            if (name.isEmpty() || name.contains('/') || name.contains("..") || name.contains('\\')) continue
            val size = parts[1].toLongOrNull() ?: continue
            if (size <= 0L) continue
            out += name to size
        }
        return out
    }
}
