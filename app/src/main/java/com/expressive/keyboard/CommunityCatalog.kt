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
 * 12.2.0 beta 88: one thing the Share page found wrong (or worth knowing) before anything is sent.
 * [code] says what it is, [a] and [b] fill in the words of the message, [blocks] true means it must be fixed before the plugin can be sent.
 */
class ShareIssue(val code: String, val a: String = "", val b: String = "", val blocks: Boolean = true)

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

    /** 12.2.0 beta 88: the limits of a submission. The catalog check on GitHub (tools/build_index.py) uses the same numbers. */
    const val MAX_NAME = 40
    const val MAX_AUTHOR = 40
    const val MAX_VERSION = 20
    const val MIN_DESCRIPTION = 20
    const val MAX_DESCRIPTION = 200

    /** The same patterns the catalog check refuses: a key or token inside a plugin is a hard stop. */
    private val SECRET_PATTERNS = listOf(
        Regex("ghp_[A-Za-z0-9]{20,}"), Regex("github_pat_[A-Za-z0-9_]{20,}"), Regex("sk-[A-Za-z0-9]{20,}"),
        Regex("AIza[0-9A-Za-z_-]{30,}"), Regex("AKIA[0-9A-Z]{16}"), Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----"), Regex("xox[baprs]-[A-Za-z0-9-]{10,}")
    )

    /** The same patterns that give a plugin the "network" mark, and the ones that send it to a hand review. */
    private val NETWORK_PATTERNS = listOf(Regex("https?://"), Regex("XMLHttpRequest"), Regex("\\bfetch\\s*\\("), Regex("WebSocket"))
    private val CODE_PATTERNS = listOf(Regex("\\beval\\s*\\("), Regex("new\\s+Function\\s*\\("), Regex("loadstring\\s*\\("), Regex("os\\.execute"), Regex("io\\.popen"))

    /** What people leave in the author field when they never filled it in. */
    private val PLACEHOLDER_AUTHORS = setOf("me", "i", "author", "unknown", "anonymous", "your name", "name", "user", "none", "n/a", "\u044f", "\u0430\u0432\u0442\u043e\u0440")

    /** An author that is a real name or nickname: not blank and not a placeholder like "Me". */
    fun authorIsReal(author: String): Boolean {
        val a = author.trim().lowercase(Locale.US)
        return a.length >= 2 && a !in PLACEHOLDER_AUTHORS
    }

    /**
     * The oldest app version a shared plugin asks for: the first numbers of the version of the app that shares it
     * ("12.2.0beta88" gives "12.2.0"). Betas of that version and its stable release both count as new enough. Null if there is no number.
     */
    fun minAppFor(appVersion: String): String? {
        val m = Regex("^(\\d+)\\.(\\d+)(?:\\.(\\d+))?").find(appVersion.trim()) ?: return null
        val third = m.groupValues[3]
        return m.groupValues[1] + "." + m.groupValues[2] + (if (third.isNotEmpty()) ".$third" else "")
    }

    /** The catalog line a plugin of this name would land on (the folder name is made from the name), or null. */
    fun listedFor(entries: List<CommunityEntry>, name: String): CommunityEntry? {
        val id = slug(name.trim())
        return entries.firstOrNull { it.id == id }
    }

    /** What is wrong with the details of the form. Cheap: the page runs it on every key. [listed] is the catalog line of the same name, if there is one. */
    fun checkForm(name: String, author: String, version: String, category: String?, description: String, listed: CommunityEntry?): List<ShareIssue> {
        val out = ArrayList<ShareIssue>()
        val n = name.trim()
        val v = version.trim()
        val d = description.trim()
        if (n.isEmpty()) {
            out.add(ShareIssue("NAME_EMPTY"))
        } else {
            if (n.length > MAX_NAME) out.add(ShareIssue("NAME_LONG", n.length.toString()))
            // the catalog folder is made from the name: with fewer than two letters or digits from a to z it would be "my-plugin", the same folder for every such plugin
            if (n.lowercase(Locale.US).count { it in 'a'..'z' || it in '0'..'9' } < 2) out.add(ShareIssue("NAME_NO_LETTERS"))
        }
        if (v.isEmpty()) {
            out.add(ShareIssue("VERSION_EMPTY"))
        } else if (v.length > MAX_VERSION) {
            out.add(ShareIssue("VERSION_LONG"))
        } else if (v.none { it.isDigit() }) {
            out.add(ShareIssue("VERSION_NO_NUMBER"))
        }
        if (!authorIsReal(author)) out.add(ShareIssue("AUTHOR_FAKE"))
        else if (author.trim().length > MAX_AUTHOR) out.add(ShareIssue("AUTHOR_LONG"))
        if (d.length < MIN_DESCRIPTION) out.add(ShareIssue("DESC_SHORT", d.length.toString()))
        else if (d.length > MAX_DESCRIPTION) out.add(ShareIssue("DESC_LONG", d.length.toString()))
        if (category == null || category !in CATEGORIES) out.add(ShareIssue("NO_CATEGORY"))
        if (listed != null && n.isNotEmpty() && v.isNotEmpty()) {
            if (PluginLink.isNewer(v, listed.version)) out.add(ShareIssue("LISTED_UPDATE", listed.version, listed.author, blocks = false))
            else out.add(ShareIssue("LISTED_NOT_NEWER", listed.version, listed.author))
        }
        return out
    }

    /**
     * What is wrong with the plugin file as it will be saved ([stored] is its text, null if it could not be read). It reads all of that text,
     * so the page runs it once per file and not on every key. The name and the version inside the file must be the ones that are sent:
     * the catalog check on GitHub refuses a line that describes another file than the one it points to.
     * A .zip is only checked for what it says about itself, its size is known after it is saved.
     */
    fun checkFile(name: String, version: String, stored: String?, zip: Boolean): List<ShareIssue> {
        if (stored == null) return listOf(ShareIssue("UNREADABLE"))
        val out = ArrayList<ShareIssue>()
        if (!zip) {
            val bytes = stored.toByteArray(Charsets.UTF_8).size.toLong()
            if (bytes > MAX_SINGLE_BYTES) out.add(ShareIssue("TOO_BIG", sizeText(bytes)))
        }
        if (SECRET_PATTERNS.any { it.containsMatchIn(stored) }) out.add(ShareIssue("SECRET"))
        val own = runCatching { JSONObject(stored.removePrefix("\uFEFF").trim()) }.getOrNull()
        if (own != null) {
            val fileName = own.optString("name", "").trim()
            val fileVersion = own.optString("version", "").trim()
            if (fileName.isNotEmpty() && fileName.take(MAX_NAME) != name.trim()) out.add(ShareIssue("FILE_NAME_DIFFERS", fileName.take(MAX_NAME), name.trim()))
            if (fileVersion.isNotEmpty() && fileVersion != version.trim()) out.add(ShareIssue("FILE_VERSION_DIFFERS", fileVersion, version.trim()))
        }
        if (NETWORK_PATTERNS.any { it.containsMatchIn(stored) }) out.add(ShareIssue("NETWORK", blocks = false))
        if (CODE_PATTERNS.any { it.containsMatchIn(stored) }) out.add(ShareIssue("CODE", blocks = false))
        return out
    }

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

    /**
     * The meta.json block of a submission, the same fields the catalog's check asks for. Nothing is repaired here: the Share page has already
     * refused a blank version, a missing category or a text that is too long, so what is sent is exactly what the person saw.
     * [minApp] is the oldest app version the plugin asks for (see [minAppFor]).
     */
    fun submissionBody(name: String, author: String, version: String, category: String, description: String, fileName: String, minApp: String? = null): String {
        val meta = JSONObject()
        meta.put("name", name.trim())
        meta.put("author", author.trim())
        meta.put("version", version.trim())
        meta.put("category", category)
        meta.put("description", description.trim())
        meta.put("file", fileName)
        if (!minApp.isNullOrBlank()) meta.put("min_app", minApp.trim().take(40))
        return "Plugin submission\n\n```json\n" + meta.toString(2) + "\n```\n\n" +
            "Attach the plugin file (" + fileName + "): tap the attach button under this box, or drag the file into it. Then press Submit new issue. " +
            "The maintainer reads every plugin before it is listed.\n"
    }

    fun issueUrl(title: String, body: String): String =
        REPO + "/issues/new?title=" + URLEncoder.encode(title, "UTF-8") + "&body=" + URLEncoder.encode(body, "UTF-8")
}
