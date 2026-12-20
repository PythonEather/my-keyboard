package com.expressive.keyboard

import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale

/**
 * 12.2.0 beta 82: one plugin of the community catalog (a line of index.json in the catalog repository).
 * Nothing here comes from the plugin itself: it is what the catalog says, and [sha256] is what the downloaded file must match.
 */
class CommunityEntry(
    val id: String,
    val name: String,
    val author: String,
    val version: String,
    val category: String,
    val description: String,
    /** Path inside the repository, always "plugins/<slug>/<file>". */
    val file: String,
    val size: Long,
    val sha256: String,
    /** The catalog check found a web address or a network call in the plugin. */
    val network: Boolean,
    /** The catalog check found dynamic code (eval and the like); the maintainer looked at it by hand before listing it. */
    val review: Boolean,
    val screenshot: String?,
    val minApp: String?
)

/**
 * The community catalog: a public GitHub repository with one folder per plugin and an index.json that a GitHub Action rebuilds
 * (see the catalog repository, tools/build_index.py). The app only READS the catalog. A plugin gets into it when the maintainer
 * merges a pull request, so nobody can approve their own plugin from inside the app.
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
object CommunityCatalog {
    const val REPO = "https://github.com/PythonEather/PythonEather-community-plugins-"
    const val BASE = "https://raw.githubusercontent.com/PythonEather/PythonEather-community-plugins-/main/"
    const val INDEX_URL = BASE + "index.json"
    const val MAX_INDEX_BYTES = 2L * 1024 * 1024

    /** The biggest plugin file the catalog accepts (the check on GitHub uses the same numbers): one .json, .js or .lua file, or a .zip. */
    const val MAX_SINGLE_BYTES = 2L * 1024 * 1024
    const val MAX_ZIP_BYTES = 20L * 1024 * 1024

    /** A plugin with files (models, textures, scenes) or a Lua script is shared as a .zip, any other plugin stays one .json file. */
    fun sharesAsZip(hasFiles: Boolean, isLua: Boolean): Boolean = hasFiles || isLua

    /** The name of the file a plugin is saved as when it is shared. The same name goes into the submission text. */
    fun shareFileName(id: String, zip: Boolean): String =
        id.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "plugin" } + (if (zip) ".zip" else ".json")

    val CATEGORIES = listOf("weather", "effects", "games", "themes", "tools", "other")

    private val ID = Regex("^[a-z0-9][a-z0-9-]{1,40}$")
    private val SHA = Regex("^[0-9a-f]{64}$")

    /** Reads index.json. A line that is not valid (bad id, a path that leaves plugins/, a missing checksum) is skipped, never trusted. */
    fun parse(json: String): List<CommunityEntry> {
        val root = JSONObject(json)
        require(root.optInt("v", 1) <= 1) { "This catalog needs a newer version of the app" }
        val arr = root.optJSONArray("plugins") ?: return emptyList()
        val out = ArrayList<CommunityEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "")
            val file = o.optString("file", "")
            val sha = o.optString("sha256", "").lowercase(Locale.US)
            val name = o.optString("name", "").trim().take(40)
            if (!ID.matches(id) || name.isBlank() || !SHA.matches(sha)) continue
            if (!file.startsWith("plugins/") || file.contains("..") || file.contains("://") || file.contains('\\') || file.contains('?') || file.contains('#')) continue
            val shot = o.optString("screenshot", "")
            out.add(
                CommunityEntry(
                    id = id,
                    name = name,
                    author = o.optString("author", "").trim().take(40),
                    version = o.optString("version", "").trim().take(20),
                    category = o.optString("category", "other").let { if (it in CATEGORIES) it else "other" },
                    description = o.optString("description", "").trim().take(200),
                    file = file,
                    size = o.optLong("size", 0L).coerceAtLeast(0L),
                    sha256 = sha,
                    network = o.optBoolean("network", false),
                    review = o.optBoolean("review", false),
                    screenshot = if (shot.startsWith("plugins/") && !shot.contains("..")) shot else null,
                    minApp = o.optString("min_app", "").ifBlank { null }
                )
            )
        }
        return out
    }

    private fun encodePath(path: String): String =
        path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    /** The address the plugin file is downloaded from. */
    fun fileUrl(e: CommunityEntry): String = BASE + encodePath(e.file)

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { String.format(Locale.US, "%02x", it) }
    }

    fun sizeText(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    }

    enum class State { GET, UPDATE, INSTALLED }

    /** What the button of a plugin says, from the version that is installed (null: not installed). */
    fun stateOf(e: CommunityEntry, installedVersion: String?): State = when {
        installedVersion == null -> State.GET
        PluginLink.isNewer(e.version, installedVersion) -> State.UPDATE
        else -> State.INSTALLED
    }

    /** The app is too old for this plugin when the catalog line has a min_app that is newer than the app. */
    fun needsNewerApp(e: CommunityEntry, appVersion: String): Boolean =
        e.minApp != null && PluginLink.compare(appVersion, e.minApp) < 0

    fun filter(list: List<CommunityEntry>, category: String?, query: String): List<CommunityEntry> {
        val q = query.trim()
        return list.filter { e ->
            (category == null || e.category == category) &&
                (q.isEmpty() || e.name.contains(q, true) || e.author.contains(q, true) || e.description.contains(q, true))
        }
    }

    /** "Weather, Matrix & Liquid Glass" -> "WM", "Garland" -> "GA". */
    fun initials(name: String): String {
        val words = name.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        return when {
            words.isEmpty() -> "?"
            words.size == 1 -> words[0].take(2)
            else -> "" + words[0][0] + words[1][0]
        }.uppercase(Locale.US)
    }

    /** A folder name for the catalog: lower case letters, digits and dashes, 2 to 41 characters. */
    fun slug(name: String): String {
        val s = name.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).trim('-')
        return if (s.length >= 2) s else "my-plugin"
    }

    /** The meta.json block of a submission, the same fields the catalog's check asks for. */
    fun submissionBody(name: String, author: String, version: String, category: String, description: String, fileName: String): String {
        val meta = JSONObject()
        meta.put("name", name.trim().take(40))
        meta.put("author", author.trim().take(40))
        meta.put("version", version.trim().ifBlank { "1.0" })
        meta.put("category", if (category in CATEGORIES) category else "other")
        meta.put("description", description.trim().take(200))
        meta.put("file", fileName)
        return "Plugin submission\n\n```json\n" + meta.toString(2) + "\n```\n\n" +
            "Drag the plugin file (" + fileName + ") into this box to attach it, then press Submit new issue. " +
            "The maintainer reads every plugin before it is listed.\n"
    }

    fun issueUrl(title: String, body: String): String =
        REPO + "/issues/new?title=" + URLEncoder.encode(title, "UTF-8") + "&body=" + URLEncoder.encode(body, "UTF-8")
}
