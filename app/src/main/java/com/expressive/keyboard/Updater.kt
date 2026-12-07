package com.expressive.keyboard

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.io.RandomAccessFile
import java.net.URL
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

// ============================================================================
// ОБНОВЛЕНИЯ ПО ВОЗДУХУ (OTA)
// Новая версия — это релиз на GitHub (PythonEather/my-keyboard) с приложенным APK. Его делает workflow «Release APK»
// сам, как только в app/build.gradle.kts поднимается versionName и изменение попадает в main; можно и вручную:
// Releases → Draft a new release → тег v11.2.16 → прикрепить APK → Publish.
// Приложение смотрит последние релизы (черновики пропускает, пре-релизы и «не latest» учитывает), берёт самую новую версию
// с подходящим APK, сравнивает её со своей, скачивает, проверяет, что это тот же пакет и версия новее, и открывает
// системную установку. Обновление встанет поверх, только если APK подписан тем же ключом.
// ============================================================================

data class UpdateInfo(val version: String, val notes: String, val apkUrl: String, val size: Long, val page: String, val beta: Boolean = false, val betaNo: Int = 0)

/** One release of the GitHub API, reduced to what the updater needs (plain data, so the choice below is unit-tested). */
internal data class ReleaseRow(val tag: String, val draft: Boolean, val notes: String, val page: String, val assets: List<AssetRow>)

internal data class AssetRow(val name: String, val url: String, val size: Long)

/** Выбор релиза и сравнение версий: чистая логика без Android и без состояния, поэтому её проверяют обычные тесты. */
internal object UpdateLogic {
    /** «11.1.10» > «11.1.9»: сравниваем числа по порядку. Метка вроде «v11.2.15-beta» читается как 11.2.15. */
    internal fun newer(remote: String, local: String): Boolean {
        fun parts(v: String) = versionOf(v).split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(remote)
        val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private val VERSION = Regex("\\d+(?:\\.\\d+)*")

    private val BETA = Regex("(?i)beta|alpha|(^|[^a-z])rc\\d*($|[^a-z])")

    /** «v12.0.0beta», «11.2.15-beta», «rc1»: a test release. */
    internal fun isBeta(tag: String): Boolean = BETA.containsMatchIn(tag)

    private val TEST_NO = Regex("(?i)(alpha|beta)(\\d*)")

    /** Alpha numbers are kept below zero so that an alpha is always older than any beta with the same version numbers. */
    private const val ALPHA_BASE = 1000

    /**
     * «12.0.0beta» is beta 1, «12.0.0beta2» is beta 2; «12.1.0alpha» is alpha 1 (stored as 1 − 1000), «12.1.0alpha2» is alpha 2;
     * anything that is neither counts as 0. Before 12.1.0 an alpha tag counted as 0, so alpha 1 and alpha 2 looked equal.
     */
    internal fun betaNo(tag: String): Int {
        val m = TEST_NO.find(tag) ?: return 0
        val n = m.groupValues[2].toIntOrNull() ?: 1
        return if (m.groupValues[1].equals("alpha", ignoreCase = true)) n - ALPHA_BASE else n
    }

    /** «alpha2» or «beta5» for a number from [betaNo]; "" for 0. Used in file names. */
    internal fun testLabel(no: Int): String = when {
        no < 0 -> "alpha" + (no + ALPHA_BASE)
        no > 0 -> "beta$no"
        else -> ""
    }

    /** Numbers decide; with the same numbers a final release is newer than its own beta, and beta 2 is newer than beta 1. */
    private fun after(v: String, vBeta: Boolean, vNo: Int, w: String, wBeta: Boolean, wNo: Int): Boolean {
        if (newer(v, w)) return true
        if (newer(w, v)) return false
        if (vBeta && wBeta) return vNo > wNo
        return wBeta && !vBeta
    }

    /** Is the release [remote] (a version without letters) newer than the installed [local] version name? */
    internal fun newerRelease(remote: String, remoteBeta: Boolean, local: String, remoteBetaNo: Int = 0): Boolean =
        after(versionOf(remote), remoteBeta, remoteBetaNo, versionOf(local), isBeta(local), betaNo(local))

    /** Первое число вида 11.2.15 в метке релиза («v11.2.15», «Expressive 11.2.15»); без чисел — «0». */
    internal fun versionOf(tag: String): String = VERSION.find(tag)?.value ?: "0"

    /** APK, который можно поставить: не debug и не unsigned; с понятным именем — в приоритете. */
    internal fun apkOf(assets: List<AssetRow>): AssetRow? {
        var best: AssetRow? = null
        for (a in assets) {
            val n = a.name.lowercase()
            if (!n.endsWith(".apk") || "debug" in n || "unsigned" in n || a.url.isEmpty()) continue
            if (best == null || a.name.startsWith("ExpressiveKeyboard-")) best = a
        }
        return best
    }

    private val FEED_TAG = Regex("<link[^>]*href=\"[^\"]*/releases/tag/([^\"]+)\"")

    /**
     * Releases read from the public Atom feed of the repository (no request limit, unlike the API): the tag and the page; the
     * APK name is the one the release workflow gives it, ExpressiveKeyboard-<versionName>.apk. The size is not known there (0).
     */
    internal fun rowsFromFeed(xml: String, repo: String): List<ReleaseRow> {
        val rows = ArrayList<ReleaseRow>()
        for (entry in xml.split("<entry>").drop(1)) {
            val raw = FEED_TAG.find(entry)?.groupValues?.get(1) ?: continue
            val tag = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            val name = "ExpressiveKeyboard-" + tag.removePrefix("v") + ".apk"
            rows.add(
                ReleaseRow(
                    tag, false, "", "https://github.com/" + repo + "/releases/tag/" + tag,
                    listOf(AssetRow(name, "https://github.com/" + repo + "/releases/download/" + tag + "/" + name, 0L))
                )
            )
        }
        return rows
    }

    /** Самая новая версия среди релизов с подходящим APK (черновики пропускаем); null — такого релиза нет. */
    internal fun pick(releases: List<ReleaseRow>, includeBeta: Boolean = true): UpdateInfo? {
        var best: UpdateInfo? = null
        for (r in releases) {
            if (r.draft || r.tag.isEmpty()) continue
            val beta = isBeta(r.tag)
            if (beta && !includeBeta) continue
            val apk = apkOf(r.assets) ?: continue
            val v = versionOf(r.tag)
            val b = best
            val no = betaNo(r.tag)
            if (b == null || after(v, beta, no, b.version, b.beta, b.betaNo)) {
                best = UpdateInfo(v, r.notes.trim(), apk.url, apk.size, r.page, beta, no)
            }
        }
        return best
    }
}

object Updater {
    private const val REPO = "PythonEather/my-keyboard"
    private const val PREF_AUTO = "auto_update_check"

    /** Найденное обновление (null — его нет или ещё не проверяли). */
    var available by mutableStateOf<UpdateInfo?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    /** Скачано, 0…1; null — не качаем. */
    var progress by mutableStateOf<Float?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** Проверяли и обновлений нет — для кнопки «Проверить обновления». */
    var upToDate by mutableStateOf(false)
        private set
    /** Проверяли, но на GitHub нет ни одного релиза с APK: «последняя версия» тут было бы неправдой. */
    var noRelease by mutableStateOf(false)
        private set
    /** Bytes stored so far, the size of the file (0 = not known yet) and the speed, for the text under the progress ring. */
    var bytesDone by mutableLongStateOf(0L)
        private set
    var bytesTotal by mutableLongStateOf(0L)
        private set
    var speedBps by mutableLongStateOf(0L)
        private set
    /** The person pressed Stop: what was downloaded is kept and the next press continues from there. */
    var stopped by mutableStateOf(false)
        private set
    @Volatile private var stopRequested = false
    private var autoChecked = false

    /** Stop a running download; it can be continued later. */
    fun stop() {
        if (progress != null) stopRequested = true
    }

    /** Several connections for one file (12.0.0). On by default; Settings > About turns it off. */
    fun segmentedEnabled(context: Context): Boolean =
        runCatching { BetaPrefs.prefs(context).getBoolean(BetaPrefs.SEGMENTED_DOWNLOAD, true) }.getOrDefault(true)

    fun setSegmented(context: Context, on: Boolean) = BetaPrefs.setBool(context, BetaPrefs.SEGMENTED_DOWNLOAD, on)

    /** «12.3 MB». */
    fun mb(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / 1048576.0)

    private class StopException : java.io.IOException("stopped")

    fun autoEnabled(context: Context): Boolean = KeyboardPrefs.prefs(context).getBoolean(PREF_AUTO, true)
    fun setAuto(context: Context, on: Boolean) = KeyboardPrefs.edit(context) { putBoolean(PREF_AUTO, on) }

    fun currentVersion(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty().substringBefore('-')

    /** Один раз за запуск, если не выключено в настройках. */
    suspend fun autoCheck(context: Context) {
        if (autoChecked || !autoEnabled(context)) return
        autoChecked = true
        check(context, quiet = true)
    }

    suspend fun check(context: Context, quiet: Boolean = false) {
        if (checking) return
        checking = true
        error = null
        upToDate = false
        noRelease = false
        try {
            val local = currentVersion(context)
            // a test version is offered only to people who joined the beta program (Beta program page); a phone that never
            // chose follows its own build: a test build counts as joined, a final build does not
            val includeBeta = runCatching { BetaPrefs.enrolled(context, UpdateLogic.isBeta(local)) }.getOrDefault(UpdateLogic.isBeta(local))
            val info = withContext(Dispatchers.IO) { fetchLatest(includeBeta) }
            available = info?.takeIf { local.isNotEmpty() && UpdateLogic.newerRelease(it.version, it.beta, local, it.betaNo) }
            noRelease = info == null
            upToDate = info != null && available == null
        } catch (e: Exception) {
            // не вышло — в следующий раз попробуем снова, а не «раз за запуск»
            autoChecked = false
            if (!quiet) error = tr("Не удалось проверить обновления: нет связи с GitHub") + (e.message?.let { " ($it)" } ?: "")
        } finally {
            checking = false
        }
    }

    /**
     * 12.0.0 beta 6: the GitHub API allows only 60 requests an hour per address, and phones on a mobile network share addresses,
     * so it often answers 403 for no visible reason. When it fails, the public release feed (no limit) is read instead.
     */
    private fun fetchLatest(includeBeta: Boolean): UpdateInfo? {
        val viaApi = runCatching { fetchFromApi(includeBeta) }
        if (viaApi.isSuccess) return viaApi.getOrNull()
        return runCatching { fetchFromFeed(includeBeta) }.getOrElse { throw viaApi.exceptionOrNull() ?: it }
    }

    private fun fetchFromFeed(includeBeta: Boolean): UpdateInfo? {
        val conn = (URL("https://github.com/$REPO/releases.atom").openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 10000
            setRequestProperty("User-Agent", "ExpressiveKeyboard")
        }
        val body = try {
            if (conn.responseCode !in 200..299) throw java.io.IOException("HTTP ${conn.responseCode}")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
        return UpdateLogic.pick(UpdateLogic.rowsFromFeed(body, REPO), includeBeta)
    }

    private fun fetchFromApi(includeBeta: Boolean): UpdateInfo? {
        // /releases/latest не показывает пре-релизы, а если «latest» отметили не на новом релизе — отдаёт старый: смотрим список сами
        val conn = (URL("https://api.github.com/repos/$REPO/releases?per_page=20").openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 10000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "ExpressiveKeyboard")
        }
        val body = try {
            if (conn.responseCode == 404) return null
            if (conn.responseCode !in 200..299) throw java.io.IOException("HTTP ${conn.responseCode}")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
        val arr = org.json.JSONArray(body)
        val rows = ArrayList<ReleaseRow>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val assets = ArrayList<AssetRow>()
            val list = o.optJSONArray("assets")
            if (list != null) for (j in 0 until list.length()) {
                val a = list.optJSONObject(j) ?: continue
                assets.add(AssetRow(a.optString("name"), a.optString("browser_download_url"), a.optLong("size")))
            }
            rows.add(ReleaseRow(o.optString("tag_name"), o.optBoolean("draft"), o.optString("body"), o.optString("html_url"), assets))
        }
        return UpdateLogic.pick(rows, includeBeta)
    }

    /** Скачать APK и открыть установку. Без разрешения «Установка неизвестных приложений» — сначала просим его. */
    suspend fun downloadAndInstall(context: Context, info: UpdateInfo) {
        if (progress != null) return
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            error = tr("Разрешите установку обновлений и нажмите ещё раз")
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return
        }
        error = null
        stopped = false
        progress = 0f
        try {
            // файл уже скачан (например, окно установки закрыли касанием снаружи): ставим его, не качая заново
            val kept = withContext(Dispatchers.IO) { downloaded(context, info) }
            val file = kept ?: withContext(Dispatchers.IO) { download(context, info) }
            // не тот пакет, не тот ключ или версия не новее: система только написала бы «приложение не установлено», без причины
            // 12.1.0 beta 34: reading the downloaded file's package info and signatures takes up to 330 ms, so it runs off the main thread
            val bad = withContext(Dispatchers.IO) { checkApk(context, file) }
            if (bad != null) {
                file.delete()
                error = bad
                return
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            context.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: StopException) {
            stopped = true
        } catch (e: Exception) {
            error = tr("Не удалось скачать обновление")
        } finally {
            progress = null
            speedBps = 0L
        }
    }

    /** One file name per release: beta 5 and beta 6 of 12.0.0 must not share the cached file. */
    private fun cacheName(info: UpdateInfo) = "ExpressiveKeyboard-" + info.version + (if (info.beta) "-" + UpdateLogic.testLabel(info.betaNo).ifEmpty { "beta0" } else "") + ".apk"

    /** Уже скачанный и целый APK этой версии из кэша или null. Файл остаётся до следующего обновления. */
    private fun downloaded(context: Context, info: UpdateInfo): File? {
        val f = File(File(context.cacheDir, "updates"), cacheName(info))
        if (!f.isFile || f.length() == 0L) return null
        if (info.size > 0 && f.length() != info.size) return null
        return if (checkApk(context, f) == null) f else null
    }

    /** SHA-256 сертификатов, которыми подписан пакет (пусто, если система их не отдала). */
    private fun signers(pi: android.content.pm.PackageInfo): Set<String> {
        @Suppress("DEPRECATION")
        val sigs: Array<android.content.pm.Signature>? =
            if (Build.VERSION.SDK_INT >= 28) pi.signingInfo?.apkContentsSigners else pi.signatures
        val md = { b: ByteArray -> java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) } }
        return sigs?.map { md(it.toByteArray()) }?.toSet() ?: emptySet()
    }

    /** Текст ошибки, если скачанный файл не подходит для обновления этого приложения, иначе null. */
    private fun checkApk(context: Context, file: File): String? {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val flags = if (Build.VERSION.SDK_INT >= 28) android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES else android.content.pm.PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: return tr("Скачанный файл — не APK или повреждён")
        if (archive.packageName != context.packageName) return tr("Скачанный APK — другое приложение, им это не обновить")
        val installed = runCatching { pm.getPackageInfo(context.packageName, flags) }.getOrNull() ?: return null
        // другой ключ подписи: Android откажет с общим «не удалось установить», пока не удалить старую версию
        val a = signers(archive)
        val b = signers(installed)
        if (a.isNotEmpty() && b.isNotEmpty() && a != b) {
            return tr("Обновление подписано другим ключом, чем установленное приложение. Удалите приложение и поставьте новую версию заново")
        }
        if (androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(archive) <= androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(installed)) {
            return tr("В скачанном APK версия не новее установленной")
        }
        return null
    }

    /**
     * 12.0.0: the file comes over several connections at once (each takes its own part with a Range request) and goes into a
     * .part file, with a .state file that remembers how much of every part is stored. After a Stop, a dropped connection or a
     * closed app the next try continues from there. A server that does not answer Range requests is read over one connection.
     */
    private fun download(context: Context, info: UpdateInfo): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val name = cacheName(info)
        val out = File(dir, name)
        val part = File(dir, "$name.part")
        val state = File(dir, "$name.state")
        dir.listFiles()?.forEach { if (it.name != name && it.name != part.name && it.name != state.name) it.delete() }
        out.delete()
        stopRequested = false
        bytesDone = 0L
        bytesTotal = 0L
        speedBps = 0L
        val target = resolve(URL(info.apkUrl))
        if (segmentedEnabled(context)) {
            val total = probe(target)
            if (total > 0L) {
                downloadSegments(target, total, part, state)
                if (!part.renameTo(out)) {
                    part.copyTo(out, overwrite = true)
                    part.delete()
                }
                state.delete()
                if (info.size > 0 && out.length() != info.size) {
                    out.delete()
                    throw java.io.IOException("incomplete download")
                }
                return out
            }
        }
        part.delete()
        state.delete()
        return downloadSingle(target, out, info)
    }

    /** GitHub sends the file from another address (a signed link): follow the redirects ourselves and return the last address. */
    private fun resolve(start: URL): URL {
        var url = start
        var hops = 0
        while (hops++ < 6) {
            val c = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 20000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "ExpressiveKeyboard")
                setRequestProperty("Range", "bytes=0-0")
            }
            try {
                val code = c.responseCode
                val next = if (code in 300..399) c.getHeaderField("Location") else null
                if (next == null) return url
                url = URL(url, next)
            } finally {
                c.disconnect()
            }
        }
        return url
    }

    /** The size of the file if the server answers Range requests (206 and Content-Range), otherwise -1. */
    private fun probe(url: URL): Long = runCatching {
        val c = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 20000
            setRequestProperty("User-Agent", "ExpressiveKeyboard")
            setRequestProperty("Range", "bytes=0-0")
        }
        try {
            if (c.responseCode != 206) -1L
            else c.getHeaderField("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: -1L
        } finally {
            c.disconnect()
        }
    }.getOrDefault(-1L)

    private fun saveState(f: File, total: Long, parts: Int, done: LongArray) {
        runCatching {
            f.writeText(buildString {
                append(total).append(',').append(parts).append('\n')
                for (d in done) append(d).append('\n')
            })
        }
    }

    private fun downloadSegments(url: URL, total: Long, part: File, stateFile: File) {
        val n = (total / (3L shl 20)).toInt().coerceIn(2, 8)       // at least 3 MB for each connection, 2 to 8 connections
        val starts = LongArray(n) { total * it / n }
        val ends = LongArray(n) { total * (it + 1) / n - 1 }       // the last byte of each part, included
        val done = LongArray(n)
        // continue an earlier try: same file size, same number of parts
        var resumed = false
        if (part.isFile && part.length() == total && stateFile.isFile) {
            val saved = runCatching {
                val lines = stateFile.readLines()
                if (lines.size == n + 1 && lines[0] == "$total,$n") LongArray(n) { lines[it + 1].toLong().coerceIn(0L, ends[it] - starts[it] + 1) } else null
            }.getOrNull()
            if (saved != null) {
                saved.copyInto(done)
                resumed = true
            }
        }
        if (!resumed) RandomAccessFile(part, "rw").use { it.setLength(total) }

        val got = AtomicLong(done.sum())
        val startBytes = got.get()
        val t0 = System.nanoTime()
        bytesTotal = total
        bytesDone = startBytes
        progress = (startBytes.toFloat() / total).coerceIn(0f, 1f)
        val lastUi = AtomicLong(0L)
        val lastSave = AtomicLong(System.nanoTime())
        val abort = AtomicBoolean(false)

        // called by every connection after each block: it refreshes the screen about 8 times a second and the state file every 2 s
        fun report() {
            val now = System.nanoTime()
            val prev = lastUi.get()
            if (now - prev < 120_000_000L || !lastUi.compareAndSet(prev, now)) return
            val b = got.get()
            bytesDone = b
            progress = (b.toFloat() / total).coerceIn(0f, 1f)
            val secs = (now - t0) / 1e9
            if (secs > 0.5) speedBps = ((b - startBytes) / secs).toLong()
            val ls = lastSave.get()
            if (now - ls > 2_000_000_000L && lastSave.compareAndSet(ls, now)) saveState(stateFile, total, n, done)
        }

        val pool = Executors.newFixedThreadPool(n)
        try {
            val jobs = (0 until n).map { i ->
                pool.submit(Callable {
                    try {
                        fetchRange(url, part, starts[i] + done[i], ends[i], done, i, abort) { r ->
                            got.addAndGet(r.toLong())
                            report()
                        }
                    } catch (e: Exception) {
                        abort.set(true)
                        throw e
                    }
                })
            }
            try {
                for (j in jobs) j.get()
            } catch (e: ExecutionException) {
                throw (e.cause as? Exception) ?: e
            }
            for (i in 0 until n) if (done[i] != ends[i] - starts[i] + 1) throw java.io.IOException("part $i is incomplete")
            bytesDone = total
            progress = 1f
        } finally {
            abort.set(true)
            pool.shutdownNow()
            saveState(stateFile, total, n, done)
        }
    }

    /** One part: bytes [from]..[to] into the .part file, with a new connection (up to 4 tries in a row) when one drops. */
    private fun fetchRange(
        url: URL, part: File, from: Long, to: Long, done: LongArray, idx: Int, abort: AtomicBoolean, onBytes: (Int) -> Unit
    ) {
        var pos = from
        var failures = 0
        while (pos <= to) {
            if (stopRequested) throw StopException()
            if (abort.get()) throw java.io.IOException("stopped by another part")
            try {
                val c = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 20000
                    setRequestProperty("User-Agent", "ExpressiveKeyboard")
                    setRequestProperty("Range", "bytes=$pos-$to")
                }
                try {
                    if (c.responseCode != 206) throw java.io.IOException("HTTP ${c.responseCode}")
                    RandomAccessFile(part, "rw").use { raf ->
                        raf.seek(pos)
                        c.inputStream.use { input ->
                            val buf = ByteArray(64 * 1024)
                            while (pos <= to) {
                                if (stopRequested) throw StopException()
                                if (abort.get()) throw java.io.IOException("stopped by another part")
                                val want = minOf(buf.size.toLong(), to - pos + 1).toInt()
                                val r = input.read(buf, 0, want)
                                if (r < 0) throw java.io.IOException("connection closed early")
                                raf.write(buf, 0, r)
                                pos += r
                                done[idx] = done[idx] + r      // after the write: the state file never claims more than is stored
                                failures = 0
                                onBytes(r)
                            }
                        }
                    }
                } finally {
                    c.disconnect()
                }
            } catch (e: StopException) {
                throw e
            } catch (e: java.io.IOException) {
                if (++failures > 4) throw e
                Thread.sleep(500L * failures)
            }
        }
    }

    /** The old way: one connection, no resume. Used when the server does not answer Range requests or fast download is off. */
    private fun downloadSingle(url: URL, out: File, info: UpdateInfo): File {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "ExpressiveKeyboard")
        }
        try {
            if (conn.responseCode !in 200..299) throw java.io.IOException("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.size
            bytesTotal = total
            val t0 = System.nanoTime()
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        if (stopRequested) {
                            out.delete()
                            throw StopException()
                        }
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        bytesDone = done
                        val secs = (System.nanoTime() - t0) / 1e9
                        if (secs > 0.5) speedBps = (done / secs).toLong()
                        if (total > 0) progress = (done.toFloat() / total).coerceIn(0f, 1f)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        if (info.size > 0 && out.length() != info.size) throw java.io.IOException("incomplete download")
        return out
    }
}

/**
 * Иконка приложения, вокруг которой во время загрузки бежит волнистое кольцо прогресса, как в Google Play.
 * Пока загрузки нет, кольцо скрыто, а иконка занимает всё место.
 */
@Composable
internal fun AppIconWithProgress(size: Dp, progress: Float?, content: @Composable () -> Unit) {
    val ring = 14.dp
    val inner by animateDpAsState(
        if (progress != null) size - ring else size,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow), label = "iconShrink"
    )
    Box(Modifier.size(size + 12.dp), contentAlignment = Alignment.Center) {
        if (progress != null) {
            CircularWavyProgressIndicator(progress = { progress }, modifier = Modifier.size(size + 12.dp))
        }
        Box(Modifier.size(inner)) { content() }
    }
}

/** Карточка «Доступна новая версия»: что нового (сворачивается) и состояние загрузки. */
@Composable
internal fun UpdateCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { Updater.autoCheck(context) }
    val info = Updater.available
    val cs = MaterialTheme.colorScheme
    AnimatedVisibility(info != null) {
        val u = info ?: return@AnimatedVisibility
        var expanded by remember(u.version) { mutableStateOf(false) }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(glassSurface(cs.surfaceBright)).padding(20.dp)
                .animateContentSize(spring(dampingRatio = 0.8f, stiffness = 400f)),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.SystemUpdate, null, tint = cs.primary)
                Text(
                    tr("Доступна версия {0}", u.version), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold, color = cs.onSurface
                )
            }
            if (u.notes.isNotEmpty()) {
                Text(
                    tr("Что нового"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = cs.primary
                )
                Text(
                    u.notes, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                    maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis
                )
                TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text(tr(if (expanded) "Свернуть" else "Подробнее"))
                }
            }
            val p = Updater.progress
            if (p != null) {
                // кольцо прогресса бежит вокруг иконки приложения вверху страницы, здесь только проценты
                Text(tr("Скачиваю… {0}%", (p * 100).toInt()), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
                DownloadDetails()
                TextButton(onClick = { Updater.stop() }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(tr("Stop")) }
            } else {
                Button(onClick = { scope.launch { Updater.downloadAndInstall(context, u) } }) {
                    Text(tr(if (Updater.stopped) "Resume" else "Обновить"))
                }
            }
            Updater.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.error) }
        }
    }
}

/** «12.3 / 45.1 MB · 3.2 MB/s»: how much is stored, the size and the speed. Empty until the size is known. */
@Composable
internal fun DownloadDetails() {
    val total = Updater.bytesTotal
    if (total <= 0L) return
    val speed = Updater.speedBps
    Text(
        Updater.mb(Updater.bytesDone) + " / " + Updater.mb(total) + (if (speed > 0L) " · " + Updater.mb(speed) + "/s" else ""),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
