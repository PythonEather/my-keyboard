package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject

/*
 * 12.1.0 beta 70, PocketLight MCP: the tools an AI assistant can call, and the one command list they stand on.
 *
 * [StudioCommands] is the list of things the Studio can do that do not depend on a screen: list projects, list and read files, read a log,
 * check a script. The MCP tools are thin wrappers over it: each reads its arguments, calls one command and shapes the answer, and a bad call
 * becomes an [McpError] with a code and a hint, never a crash. [AndroidStudioCommands] (McpRuntime.kt) is the real list; the tests use a fake.
 * Beta 70 has read-only tools only. A tool that changes something (move an object, save a scene, press Play) comes with the Write switch in
 * beta 71 and goes through this same list.
 *
 * Every tool carries its own [McpTool.doc] text, and docs/MCP.md is built from the tool list by [McpDocs], so a tool cannot ship without docs:
 * McpDocsTest fails when a tool has no doc or when the file is out of date.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */

/** A failed tool call: [code] is one of the E_ words of [McpErrors], [hint] says what to try next. */
class McpError(val code: String, message: String, val hint: String) : Exception(message)

object McpErrors {
    /** Code to meaning, in the order the docs list them. */
    val ALL: List<Pair<String, String>> = listOf(
        "E_ARGS" to "An argument is missing, has the wrong type or is out of range.",
        "E_NOT_FOUND" to "The project, file or scene does not exist.",
        "E_BINARY" to "The file is not text (a model, a picture, a sound). Only text files can be read.",
        "E_TOO_BIG" to "The answer would be longer than the limit.",
        "E_UNAVAILABLE" to "The phone cannot do this right now (for example the syntax checker is not available).",
        "E_FAILED" to "The tool failed inside PocketLight. The console has the details.",
        "E_WRITE_OFF" to "The tool changes something and the Write switch on the AI (MCP) page is off.",
        "E_NOT_OPEN" to "The tool needs the Studio open on the project (with its Scene tab on screen) and it is not.",
        "E_BUSY" to "Something is in the way: a play session is running (end it first), or the user has unsaved changes open in the PocketKey editor for that mod.",
        "E_CONFLICT" to "Another AI holds the file (see lock_file), or the file changed since you read it (the if_version you sent is out of date). Nothing was saved.",
        "E_DENIED" to "A team slot is not allowed to do this: it was not accepted yet, it is paused, or it does not hold the permission the tool needs.",
        "E_BLOCKED" to "PocketLight cut this AI connection. The user has to let it back.",
        "E_DEVICE_LIMIT" to "The data is more than this phone can handle. Nothing was saved and the connection is cut.",
        "E_NO_ROOM" to "Not enough free memory for this change, or this call already ran out of memory. The connection stays.",
        "E_OOM" to "The phone ran out of memory during the call. A second time cuts the connection."
    )
}

/** What the Studio can do without a screen. Real implementation: [AndroidStudioCommands]. */
interface StudioCommands {
    class Project(val id: String, val name: String, val version: String, val engine: String, val builtIn: Boolean, val enabled: Boolean, val files: Int)

    /** [kind] is "manifest", "main", "text" or "binary". */
    class FileEntry(val path: String, val kind: String, val bytes: Int)

    fun appVersion(): String
    fun projects(): List<Project>

    /** The files of a project, or null when there is no such project. */
    fun files(project: String): List<FileEntry>?

    /** The text of a text file, or null when it cannot be read. */
    fun readText(project: String, path: String): String?

    /** The log of a project's script as lines, oldest first, or null when there is no such project. */
    fun log(project: String): List<String>?

    /** Whether the project's script is Lua (true), JavaScript (false), or null when there is no such project. */
    fun isLua(project: String): Boolean?

    /** The first syntax mistake of [source] as text ("line 4: ..."), or null when it compiles. Throws [McpError] E_UNAVAILABLE when the phone cannot check. */
    fun syntax(source: String, lua: Boolean): String?

    /**
     * 12.1.0 beta 76: the saved data of a project: keys as the host keeps them (\"slot.run1\" for a save slot, \"hs.maze\" for a high-score board),
     * values as the stored JSON text. null when there is no such project.
     */
    fun saves(project: String): Map<String, String>? = null
}

class McpTool(
    val name: String,
    val title: String,
    val description: String,
    /** The JSON schema of the arguments, as JSON text. */
    val schema: String,
    /** Longer text for docs/MCP.md: when to use it, an example call, what comes back. */
    val doc: String,
    val readOnly: Boolean = true,
    val run: (JSONObject) -> String
)

class McpToolbox(private val host: StudioCommands, private val console: McpConsole, private val writer: StudioWriter? = null, private val play: McpPlay = McpPlay(NoStudioPlayer), private val mods: PocketKeyMods = NoPocketKeyMods, private val docs: McpDocSource = NoDocSource, private val diag: McpDiagSource = NoDiagSource, private val themes: McpThemeStore? = null) {
    val tools: List<McpTool> = listOf(statusTool(), listProjectsTool(), listFilesTool(), readFileTool(), searchFilesTool(), fileOutlineTool(), sceneObjectsTool(), readLogTool(), checkSyntaxTool(), readConsoleTool(), readDocsTool()) +
        mcpPerfTools(diag) +
        mcpFlickerTools() +
        mcpScreenTools() +
        mcpPhysicsTools() +
        (writer?.let { mcpWriteTools(host, it, play, mods) + McpTextureMapTools.tools(it) + McpGuard.tools(it) + McpAtlas.tools(it) + McpScene2d.tools(it) } ?: emptyList()) +
        mcpTeamTools() +
        (themes?.let { mcpThemeTools(it) } ?: emptyList())

    fun find(name: String): McpTool? = tools.firstOrNull { it.name == name }

    fun projectSize(id: String): Long = if (id.isBlank()) 0L else writer?.size(id) ?: 0L

    // ------------------------------------------------------------------------------------------------ argument helpers

    private fun str(a: JSONObject, key: String, required: Boolean = true): String? {
        if (!a.has(key) || a.isNull(key)) {
            if (required) throw McpError("E_ARGS", "Missing argument \"$key\".", "Add \"$key\" (a string) to the arguments.")
            return null
        }
        val v = a.get(key)
        if (v !is String) throw McpError("E_ARGS", "Argument \"$key\" must be a string.", "Send \"$key\" as text, for example \"$key\": \"value\".")
        if (v.isBlank()) {
            if (required) throw McpError("E_ARGS", "Argument \"$key\" is empty.", "Send a value for \"$key\".")
            return null
        }
        return v
    }

    private fun int(a: JSONObject, key: String, def: Int, min: Int, max: Int): Int {
        if (!a.has(key) || a.isNull(key)) return def
        val v = a.get(key)
        val n = when (v) {
            is Int -> v.toLong()
            is Long -> v
            is Double -> if (v == Math.rint(v)) v.toLong() else null
            else -> null
        } ?: throw McpError("E_ARGS", "Argument \"$key\" must be a whole number.", "Send \"$key\" as a number such as $def.")
        if (n < min || n > max) throw McpError("E_ARGS", "Argument \"$key\" must be from $min to $max (got $n).", "Send a number from $min to $max.")
        return n.toInt()
    }

    private fun project(a: JSONObject): String {
        val id = str(a, "project")!!
        if (host.files(id) == null) {
            val known = host.projects().map { it.id }
            val near = known.filter { it.contains(id, ignoreCase = true) || id.contains(it, ignoreCase = true) }.take(5)
            throw McpError(
                "E_NOT_FOUND", "There is no project \"$id\".",
                if (near.isNotEmpty()) "Did you mean: ${near.joinToString(", ")}? Call list_projects for every id." else "Call list_projects for the ids."
            )
        }
        return id
    }

    private fun json(block: JSONObject.() -> Unit): String = JSONObject().apply(block).toString(1)

    private fun floats(v: Any?): JSONArray? {
        val l = v as? List<*> ?: return null
        val out = JSONArray()
        for (x in l) out.put(((x as? Number)?.toDouble() ?: 0.0).let { Math.round(it * 1000.0) / 1000.0 })
        return out
    }

    // ------------------------------------------------------------------------------------------------ the tools

    private fun statusTool() = McpTool(
        "pocketlight_status", "PocketLight status",
        "Shows the app version, the PocketLight engine number, how many projects there are and what this MCP server can do. A good first call. With `project` it also returns that project's progress notes (notes/progress.md.txt) when it has them.",
        """{"type":"object","properties":{"project":{"type":"string","description":"Optional project id. Returns the project's progress notes so you can continue the work of an earlier chat."}},"additionalProperties":false}""",
        "Optional argument `project`. Returns the app version, the engine number (the `engine` of the plugin header contract), the number of projects, the number of tools, and whether write tools are on. With `project` it also returns `progress_notes` (the first 8,000 characters of notes/progress.md.txt, notes/progress.md or notes/progress.txt) and what to do with them.\n\nExample: `{\"name\":\"pocketlight_status\",\"arguments\":{}}`"
    ) { a ->
        json {
            put("app", host.appVersion())
            put("engine", PocketLightContract.ENGINE)
            put("projects", host.projects().size)
            put("tools", tools.size)
            put("writeTools", writer != null)
            put("note", "Changing tools work only while the user has Write switched on.")
            val id = a.optString("project")
            if (id.isNotBlank()) {
                val notes = progressNotes(id)
                if (notes != null) {
                    put("progress_notes_path", notes.first)
                    put("progress_notes", notes.second)
                    put("progress_notes_instruction", PROGRESS_RULE)
                } else {
                    put("progress_notes_instruction", "This project has no progress notes yet. With Write on, call save_progress after your first milestone (goal, done, in progress, next steps, file names, key numbers) so the next chat can continue. $PROGRESS_RULE")
                }
            }
        }
    }

    private fun listProjectsTool() = McpTool(
        "list_projects", "List projects",
        "Lists every plugin and game project on the phone: id, name, version, engine (lua or js), whether it is built in, whether it is switched on, and how many files it has. The id is what the other tools take as `project`.",
        """{"type":"object","properties":{"include_built_in":{"type":"boolean","description":"Also list the plugins that ship with the app. Default false."}},"additionalProperties":false}""",
        "Argument `include_built_in` (boolean, default false): the plugins that ship with the app are many and usually not what you want, so they are left out unless asked for.\n\nExample: `{\"name\":\"list_projects\",\"arguments\":{}}`\n\nEach project has `id`, `name`, `version`, `engine`, `builtIn`, `enabled` and `files`."
    ) { a ->
        val withBuiltIn = a.optBoolean("include_built_in", false)
        val list = host.projects().filter { withBuiltIn || !it.builtIn }
        json {
            put("count", list.size)
            put("projects", JSONArray().also { arr ->
                for (p in list) arr.put(JSONObject().put("id", p.id).put("name", p.name).put("version", p.version).put("engine", p.engine)
                    .put("builtIn", p.builtIn).put("enabled", p.enabled).put("files", p.files))
            })
            if (!withBuiltIn) put("note", "Built-in plugins are left out. Send include_built_in true to list them.")
        }
    }

    private fun listFilesTool() = McpTool(
        "list_files", "List the files of a project",
        "Lists the files inside one project (a plugin zip): path, kind (manifest, main, text or binary) and size in bytes. Scene files are under scenes/, maps under maps/, entities under entities/.",
        """{"type":"object","properties":{"project":{"type":"string","description":"The project id from list_projects."},"prefix":{"type":"string","description":"Only paths that start with this, for example scenes/."}},"required":["project"],"additionalProperties":false}""",
        "Arguments: `project` (required), `prefix` (optional, for example `scenes/`).\n\nExample: `{\"name\":\"list_files\",\"arguments\":{\"project\":\"my.game\",\"prefix\":\"scenes/\"}}`\n\nErrors: `E_NOT_FOUND` when the project id is wrong. When the project has a notes file (notes/progress.md.txt) the answer also holds `progress_notes`: read it first."
    ) { a ->
        val id = project(a)
        val prefix = str(a, "prefix", false).orEmpty()
        val all = host.files(id).orEmpty().filter { it.path.startsWith(prefix) }
        val notes = progressNotes(id)
        json {
            put("project", id)
            put("count", all.size)
            put("files", JSONArray().also { arr -> for (f in all) arr.put(JSONObject().put("path", f.path).put("kind", f.kind).put("bytes", f.bytes)) })
            if (notes != null) {
                put("progress_notes_path", notes.first)
                put("progress_notes", notes.second)
                put("progress_notes_instruction", PROGRESS_RULE)
            } else {
                put("progress_notes_instruction", "This project has no progress notes yet. With Write on, call save_progress after your first milestone so the next chat can continue without being told.")
            }
        }
    }

    /** 12.2.0 beta 84: the notes file a project keeps for the next chat. The first of these that exists is returned with list_files and pocketlight_status, so a new chat sees it without being told. */
    private fun progressNotes(project: String): Pair<String, String>? {
        val have = host.files(project).orEmpty().map { it.path }.toSet()
        val path = PROGRESS_FILES.firstOrNull { it in have } ?: return null
        val text = host.readText(project, path) ?: return null
        return path to (if (text.length > PROGRESS_MAX) text.take(PROGRESS_MAX) + "\n[cut at $PROGRESS_MAX characters: read_file $path for the rest]" else text)
    }

    private fun readFileTool() = McpTool(
        "read_file", "Read a text file",
        "Reads a text file of a project (a script, a scene file, a map, an entity, a manifest). Long files come in pieces: use from_line and max_lines to page. A file with one very long line (a map saved as one line) is read by character instead: send from_char and max_chars. Binary files (models, pictures, sounds) cannot be read.",
        """{"type":"object","properties":{"project":{"type":"string","description":"The project id from list_projects."},"path":{"type":"string","description":"The file path from list_files, for example main.lua or scenes/house.json."},"from_line":{"type":"integer","description":"First line to return, counting from 1. Default 1."},"max_lines":{"type":"integer","description":"How many lines to return, 1 to 1000. Default 300."},"from_char":{"type":"integer","description":"First character to return, counting from 0. Use it for a file with one very long line. Default: read by line."},"max_chars":{"type":"integer","description":"How many characters to return with from_char, 1 to 60000. Default 20000."}},"required":["project","path"],"additionalProperties":false}""",
        "Arguments: `project` and `path` (required), `from_line` (default 1), `max_lines` (default 300, at most 1000). The answer starts with a header line `# <path> lines A-B of N version V` so you know whether there is more. V is the version of the whole file: send it back as `if_version` with write_file so a change made by another AI in the meantime is not wiped. A map or any file with one very long line cannot be paged by line: send `from_char` (counting from 0) and `max_chars` (default 20000, at most 60000) and the header becomes `# <path> chars A-B of N version V`. One answer is at most 60,000 characters.\n\nExample: `{\"name\":\"read_file\",\"arguments\":{\"project\":\"my.game\",\"path\":\"main.lua\",\"from_line\":1,\"max_lines\":200}}`\n\nErrors: `E_NOT_FOUND` (project or file), `E_BINARY`, `E_ARGS`."
    ) { a ->
        val id = project(a)
        val path = str(a, "path")!!
        val entry = host.files(id).orEmpty().firstOrNull { it.path == path }
            ?: throw McpError("E_NOT_FOUND", "The project \"$id\" has no file \"$path\".", "Call list_files with project \"$id\" for the paths.")
        if (entry.kind == "binary") throw McpError("E_BINARY", "\"$path\" is a binary file (${entry.bytes} bytes), not text.", "Only scripts, scenes, maps, entities and other text files can be read.")
        val text = host.readText(id, path) ?: throw McpError("E_FAILED", "\"$path\" could not be read.", "Try again; if it keeps failing, copy the console and report it.")
        if (a.has("from_char") || a.has("max_chars")) {
            val start = int(a, "from_char", 0, 0, Int.MAX_VALUE)
            val size = int(a, "max_chars", 20_000, 1, MAX_TEXT)
            if (start > text.length) throw McpError("E_ARGS", "from_char $start is past the end (the file has ${text.length} characters).", "Send from_char from 0 to ${text.length}.")
            val stop = minOf(text.length, start + size)
            "# $path chars $start-$stop of ${text.length} version ${McpFileLocks.version(text)}\n${text.substring(start, stop)}"
        } else {
            val from = int(a, "from_line", 1, 1, Int.MAX_VALUE)
            val count = int(a, "max_lines", 300, 1, 1000)
            val lines = text.split("\n")
            if (from > lines.size) throw McpError("E_ARGS", "from_line $from is past the end (the file has ${lines.size} lines).", "Send from_line from 1 to ${lines.size}.")
            val to = minOf(lines.size, from + count - 1)
            val body = lines.subList(from - 1, to).joinToString("\n")
            if (body.length > MAX_TEXT) throw McpError("E_TOO_BIG", "Lines $from-$to are ${body.length} characters, more than $MAX_TEXT.", "Ask for fewer lines: send a smaller max_lines. If one line alone is too long, read by character: send from_char and max_chars.")
            "# $path lines $from-$to of ${lines.size} version ${McpFileLocks.version(text)}\n$body"
        }
    }

    private fun searchFilesTool() = McpTool(
        "search_files", "Search the text of a project",
        "Finds text in the files of one project and lists every match with its file, line number and the line. Use it to find where to edit instead of reading a whole file. Binary files are skipped.",
        """{"type":"object","properties":{"project":{"type":"string","description":"The project id from list_projects."},"query":{"type":"string","description":"The text to look for, or a regular expression when regex is true."},"regex":{"type":"boolean","description":"Treat query as a regular expression. Default false."},"ignore_case":{"type":"boolean","description":"Ignore upper and lower case. Default true."},"prefix":{"type":"string","description":"Only paths that start with this, for example maps/."},"context":{"type":"integer","description":"Lines to show before and after each match, 0 to 3. Default 0."},"max_results":{"type":"integer","description":"Most matches to show, 1 to 500. Default 40."},"offset":{"type":"integer","description":"Skip this many matches first, to page through a long list. Default 0."}},"required":["project","query"],"additionalProperties":false}""",
        "Arguments: `project` and `query` (required), `regex` (default false: query is plain text), `ignore_case` (default true), `prefix` (only paths that start with it, for example `maps/`), `context` (lines shown before and after each match, 0 to 3, default 0), `max_results` (1 to 500, default 40), `offset` (skip that many matches, to page: the header says which offset to send next). Editable meshes (`*.mesh.json`, huge files of numbers) are skipped unless `prefix` starts with `models/`, which is what made searches slow. A match is one line `path:line: text`, a context line is `path-line- text`, and a line longer than 200 characters is cut with its length. The first line of the answer says how many matches there are in all, so you know when the list was cut.\n\nExample: `{\"name\":\"search_files\",\"arguments\":{\"project\":\"my.game\",\"query\":\"function restoreMap\"}}`\n\nErrors: `E_NOT_FOUND` (project), `E_ARGS` (a missing query or a bad regular expression)."
    ) { a ->
        val id = project(a)
        val query = str(a, "query")!!
        val ignore = a.optBoolean("ignore_case", true)
        val prefix = str(a, "prefix", false).orEmpty()
        val around = int(a, "context", 0, 0, 3)
        val most = int(a, "max_results", 40, 1, 500)
        val skip = int(a, "offset", 0, 0, Int.MAX_VALUE)
        val rx = if (a.optBoolean("regex", false)) {
            try {
                Regex(query, if (ignore) setOf(RegexOption.IGNORE_CASE) else emptySet())
            } catch (e: Exception) {
                throw McpError("E_ARGS", "query is not a valid regular expression: ${e.message}", "Fix the expression, or send regex false to look for plain text.")
            }
        } else null
        fun hit(line: String) = if (rx != null) rx.containsMatchIn(line) else line.contains(query, ignoreCase = ignore)
        fun clip(line: String) = if (line.length > 200) line.take(200) + "... (${line.length} characters)" else line
        val out = StringBuilder()
        var total = 0
        var shown = 0
        var inFiles = 0
        var skippedMeshes = 0
        val until = System.nanoTime() + 5_000_000_000L
        var tooLarge = 0
        var unsearched = 0
        for (f in host.files(id).orEmpty()) {
            if (f.kind == "binary" || !f.path.startsWith(prefix)) continue
            if (f.path.endsWith(".mesh.json") && !prefix.startsWith("models/")) { skippedMeshes++; continue }
            if (f.bytes > 2_000_000) { tooLarge++; continue }
            if (System.nanoTime() > until) { unsearched++; continue }
            val lines = (host.readText(id, f.path) ?: continue).split("\n")
            var any = false
            for ((i, line) in lines.withIndex()) {
                if (i % 2000 == 1999 && System.nanoTime() > until) { unsearched++; break }
                if (!hit(line)) continue
                any = true
                total++
                if (total <= skip || shown >= most || out.length > MAX_TEXT - 4000) continue
                shown++
                for (j in maxOf(0, i - around)..minOf(lines.size - 1, i + around)) {
                    val sep = if (j == i) ":" else "-"
                    out.append(f.path).append(sep).append(j + 1).append(sep).append(' ').append(clip(lines[j])).append('\n')
                }
                if (around > 0) out.append("--\n")
            }
            if (any) inFiles++
        }
        val more = total - skip - shown
        "# search_files in $id: $total matches in $inFiles files" +
            (if (skip > 0) ", showing $shown from offset $skip" else if (shown < total) ", showing the first $shown" else "") +
            (if (more > 0) " ($more more: send offset ${skip + shown}, a bigger max_results or a prefix)" else "") +
            (if (skippedMeshes > 0) "; skipped $skippedMeshes mesh files (use prefix models/ to search them)" else "") +
            (if (tooLarge > 0) "; skipped $tooLarge files over 2 MB (read them in parts with read_file)" else "") +
            (if (unsearched > 0) "; stopped after 5 seconds, $unsearched files not fully searched (send a prefix)" else "") + "\n" + out
    }

    private val OUTLINE_LINE = Regex(
        """^\s*(?:local\s+)?function\s+[A-Za-z_][\w.:]*|^\s*(?:local\s+)?[A-Za-z_][\w.]*\s*=\s*function\b|^\s*--\s*-{3,}.*|^\s*//\s*-{3,}.*|^[A-Z_][A-Za-z0-9_]*\s*=\s*\{|^\s*(?:async\s+)?function\s*\*?\s*[A-Za-z_$][\w$]*|^\s*(?:const|let|var)\s+[A-Za-z_$][\w$]*\s*=\s*(?:async\s*)?(?:function\b|\([^)]*\)\s*=>)"""
    )

    private fun fileOutlineTool() = McpTool(
        "file_outline", "Outline of a script: functions and sections with line numbers",
        "Lists the functions, the `-- ---------- section ----------` headers and the top-level tables of a Lua or JavaScript file with their line numbers, so you can jump to the right place with read_file (from_line) instead of searching a file of thousands of lines.",
        """{"type":"object","properties":{"project":{"type":"string","description":"The project id from list_projects."},"path":{"type":"string","description":"The script. Default main.lua (or main.js)."},"offset":{"type":"integer","description":"Skip this many entries, to page. Default 0."},"max_entries":{"type":"integer","description":"Most entries to show, 1 to 600. Default 300."},"filter":{"type":"string","description":"Only entries that contain this text (not case sensitive), for example tank."}},"required":["project"],"additionalProperties":false}""",
        "Arguments: `project` (required), `path` (default main.lua, else main.js), `filter` (only entries that contain the text), `offset` and `max_entries` (1 to 600, default 300). Each entry is `line: text`. The header gives the number of lines of the file and the number of entries, so you know whether to page. A section header is a comment such as `-- ---------- tanks ----------`. It changes nothing.\n\nExample: `{\"name\":\"file_outline\",\"arguments\":{\"project\":\"my.game\",\"filter\":\"tank\"}}`\n\nErrors: `E_NOT_FOUND` (project or file), `E_BINARY`."
    ) { a ->
        val id = project(a)
        val files = host.files(id).orEmpty()
        val path = str(a, "path", false) ?: listOf("main.lua", "main.js").firstOrNull { n -> files.any { it.path == n } } ?: "main.lua"
        val entry = files.firstOrNull { it.path == path }
            ?: throw McpError("E_NOT_FOUND", "The project \"$id\" has no file \"$path\".", "Call list_files with project \"$id\" for the paths.")
        if (entry.kind == "binary") throw McpError("E_BINARY", "\"$path\" is a binary file, not a script.", "Send a .lua or .js file.")
        val text = host.readText(id, path) ?: throw McpError("E_FAILED", "\"$path\" could not be read.", "Try again.")
        val lines = text.split("\n")
        val filter = str(a, "filter", false)
        val skip = int(a, "offset", 0, 0, Int.MAX_VALUE)
        val most = int(a, "max_entries", 300, 1, 600)
        val all = ArrayList<Pair<Int, String>>()
        for ((i, line) in lines.withIndex()) {
            if (!OUTLINE_LINE.containsMatchIn(line)) continue
            val t = line.trim().let { if (it.length > 120) it.take(120) + "..." else it }
            if (filter != null && !t.contains(filter, ignoreCase = true)) continue
            all += (i + 1) to t
        }
        val part = all.drop(skip).take(most)
        val sb = StringBuilder("# file_outline $id $path: ${lines.size} lines, ${all.size} entries")
        if (skip > 0 || skip + part.size < all.size) sb.append(", showing ${if (part.isEmpty()) 0 else skip + 1}-${skip + part.size}")
        if (skip + part.size < all.size) sb.append(" (send offset ${skip + part.size} for more)")
        sb.append('\n')
        for ((n, t) in part) sb.append(n).append(": ").append(t).append('\n')
        sb.toString()
    }

    private fun sceneObjectsTool() = McpTool(
        "scene_objects", "List the objects of a scene file",
        "Reads a scene file (scenes/<name>.json) the way the Studio opens it, with the linked map and the entities worked out, and lists its objects: id, model, position, rotation, scale, visible. An object attached to another also has parent, and its position, rotation and scale are relative to it. Also gives the camera, the number of lights and any problems found in the file.",
        """{"type":"object","properties":{"project":{"type":"string","description":"The project id from list_projects."},"path":{"type":"string","description":"The scene file, for example scenes/house.json. Default: the first scene file of the project."},"offset":{"type":"integer","description":"Skip this many objects. Default 0."},"max_objects":{"type":"integer","description":"How many objects to return, 1 to 500. Default 100."}},"required":["project"],"additionalProperties":false}""",
        "Arguments: `project` (required), `path` (optional, default the first scene file), `offset` (default 0), `max_objects` (default 100, at most 500). The answer has `total` so you can page with `offset`. `problems` lists what is wrong in the file (a missing map, a bad entity name); an empty list means the file loaded cleanly.\n\nExample: `{\"name\":\"scene_objects\",\"arguments\":{\"project\":\"my.game\",\"path\":\"scenes/house.json\"}}`\n\nErrors: `E_NOT_FOUND`, `E_ARGS` (the path is not under `scenes/`), `E_FAILED` (the file is not valid scene JSON)."
    ) { a ->
        val id = project(a)
        val files = host.files(id).orEmpty()
        val path = str(a, "path", false)
            ?: files.firstOrNull { SceneFile.isScenePath(it.path) }?.path
            ?: throw McpError("E_NOT_FOUND", "The project \"$id\" has no scene file.", "Call list_files with prefix \"scenes/\"; a project without one has no 3D scene saved yet.")
        if (!SceneFile.isScenePath(path)) throw McpError("E_ARGS", "\"$path\" is not a scene file path (scene files are scenes/<name>.json).", "Call list_files with prefix \"scenes/\" for the scene files, or read other files with read_file.")
        if (files.none { it.path == path }) throw McpError("E_NOT_FOUND", "The project \"$id\" has no file \"$path\".", "Call list_files with prefix \"scenes/\" for the scene files.")
        val text = host.readText(id, path) ?: throw McpError("E_FAILED", "\"$path\" could not be read.", "Try again; if it keeps failing, copy the console and report it.")
        val problems = ArrayList<String>()
        val loaded = try {
            SceneFile.load(path, text, { p -> host.readText(id, p) }, problems)
        } catch (e: Exception) {
            throw McpError("E_FAILED", "\"$path\" could not be read as a scene file: ${e.message}", "Read it with read_file to see what is in it.")
        } ?: throw McpError("E_FAILED", "\"$path\" is not a scene file: ${problems.firstOrNull() ?: "unknown format"}", "A scene file has \"format\": \"kb-scene\". Read it with read_file to see what is in it.")
        val scene = loaded.scene
        val objects = (scene["objects"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        val offset = int(a, "offset", 0, 0, Int.MAX_VALUE)
        val max = int(a, "max_objects", 100, 1, 500)
        val camera = scene["camera"] as? Map<*, *>
        json {
            put("project", id)
            put("scene", path)
            put("total", objects.size)
            put("offset", offset)
            (scene["map"] as? String ?: loaded.keep.mapLink)?.let { put("map", it) }
            put("lights", (scene["lights"] as? List<*>)?.size ?: 0)
            put("fog", scene["fog"] != null)
            if (camera != null) put("camera", JSONObject().also { c ->
                floats(camera["pos"])?.let { c.put("pos", it) }
                floats(camera["target"])?.let { c.put("target", it) }
                (camera["fov"] as? Number)?.let { c.put("fov", it.toDouble()) }
            })
            put("objects", JSONArray().also { arr ->
                for (o in objects.drop(offset).take(max)) {
                    val j = JSONObject()
                    val oid = o["id"] as? String
                    j.put("id", oid ?: "")
                    (o["model"] as? String)?.let { j.put("model", it) }
                    if (oid != null) loaded.keep.entityOf[oid]?.let { j.put("entity", it.name) }
                    (o["parent"] as? String)?.let { j.put("parent", it) }
                    floats(o["pos"])?.let { j.put("pos", it) }
                    floats(o["rot"])?.let { j.put("rot", it) }
                    floats(o["scale"])?.let { j.put("scale", it) }
                    if (o["visible"] == false) j.put("visible", false)
                    if (oid != null && oid in loaded.keep.mapIds) j.put("fromMap", true)
                    arr.put(j)
                }
            })
            put("problems", JSONArray(problems))
        }
    }

    private fun readLogTool() = McpTool(
        "read_log", "Read the script log of a project",
        "Reads the newest lines of a project's script log (what kb.log and the engine wrote while it ran), oldest first. Each line is `HH:mm:ss.SSS [D|I|W|E] text`. Use level E to see only errors.",
        """{"type":"object","properties":{"project":{"type":"string","description":"The project id from list_projects."},"level":{"type":"string","enum":["E","W","I","D"],"description":"Only lines of this level. E is error, W warning, I info, D debug. Default: all."},"max_lines":{"type":"integer","description":"How many of the newest lines, 1 to 500. Default 100."}},"required":["project"],"additionalProperties":false}""",
        "Arguments: `project` (required), `level` (optional, `E`, `W`, `I` or `D`), `max_lines` (default 100, at most 500). The log is kept in memory while the app runs, so an empty log can mean the project has not run since the app started.\n\nExample: `{\"name\":\"read_log\",\"arguments\":{\"project\":\"my.game\",\"level\":\"E\"}}`\n\nErrors: `E_NOT_FOUND`, `E_ARGS`."
    ) { a ->
        val id = project(a)
        val level = str(a, "level", false)
        if (level != null && level !in listOf("E", "W", "I", "D")) throw McpError("E_ARGS", "Argument \"level\" must be E, W, I or D (got \"$level\").", "Send one of E, W, I, D, or leave level out.")
        val max = int(a, "max_lines", 100, 1, 500)
        val all = host.log(id).orEmpty().filter { it.isNotBlank() }
        val shown = all.filter { level == null || it.contains(" [$level] ") }.takeLast(max)
        val body = shown.joinToString("\n")
        if (body.length > MAX_TEXT) throw McpError("E_TOO_BIG", "The log lines are ${body.length} characters, more than $MAX_TEXT.", "Send a smaller max_lines.")
        if (shown.isEmpty()) "# ${id}: no log lines" + (if (level != null) " at level $level" else "") + " (${all.size} lines in the log in all). The project may not have run since the app started."
        else "# $id: ${shown.size} of ${all.size} log lines\n$body"
    }

    private fun checkSyntaxTool() = McpTool(
        "check_syntax", "Check a script for syntax mistakes",
        "Compiles a script file of a project without running it, with the same Lua or QuickJS that runs plugins, and reports the first syntax mistake with its line. Default file: the main script.",
        """{"type":"object","properties":{"project":{"type":"string","description":"The project id from list_projects."},"path":{"type":"string","description":"The script file, for example main.lua. Default: the project's main script."}},"required":["project"],"additionalProperties":false}""",
        "Arguments: `project` (required), `path` (optional, a .lua or .js file; default the main script). Answers `OK` or `line N: message` followed by the text of that line. The compilers stop at the first mistake, so fix it and call again for the next one.\n\nExample: `{\"name\":\"check_syntax\",\"arguments\":{\"project\":\"my.game\"}}`\n\nErrors: `E_NOT_FOUND`, `E_BINARY`, `E_UNAVAILABLE` (this phone cannot run the checker)."
    ) { a ->
        val id = project(a)
        val files = host.files(id).orEmpty()
        val path = str(a, "path", false) ?: files.firstOrNull { it.kind == "main" }?.path
            ?: throw McpError("E_NOT_FOUND", "The project \"$id\" has no main script.", "Call list_files and pass the path of a .lua or .js file.")
        val entry = files.firstOrNull { it.path == path }
            ?: throw McpError("E_NOT_FOUND", "The project \"$id\" has no file \"$path\".", "Call list_files with project \"$id\" for the paths.")
        if (entry.kind == "binary") throw McpError("E_BINARY", "\"$path\" is a binary file, not a script.", "Pass the path of a .lua or .js file.")
        val lua = when {
            path.endsWith(".lua") -> true
            path.endsWith(".js") -> false
            else -> host.isLua(id) ?: true
        }
        val source = host.readText(id, path) ?: throw McpError("E_FAILED", "\"$path\" could not be read.", "Try again; if it keeps failing, copy the console and report it.")
        val problem = host.syntax(source, lua)
        if (problem == null) "OK: $path compiles (${if (lua) "Lua" else "JavaScript"})."
        else {
            val n = Regex("^line (\\d+):").find(problem)?.groupValues?.get(1)?.toIntOrNull()
            val at = if (n != null) source.split("\n").getOrNull(n - 1)?.trim()?.take(160) else null
            "$path: $problem" + (if (at != null) "\n  $n | $at" else "")
        }
    }

    /** 12.2.0 beta 28: the manuals in the app, one section at a time (see McpManuals.kt). */
    private fun readDocsTool() = McpTool(
        "read_docs", "Read the PocketLight manuals",
        "Reads the manuals that come with the app, so you can learn how PocketLight works instead of guessing: the plugin API (`plugins`), how the engine draws a frame (`rendering`) and the project file formats (`pocketlight`). Needs no Write switch.",
        """{"type":"object","properties":{"doc":{"type":"string","description":"Which manual: plugins, rendering or pocketlight. Leave out to list them."},"topic":{"type":"string","description":"One section of the manual: its number from the outline, or a word of its heading, for example Physics."},"query":{"type":"string","description":"Search the lines of the manuals for this text instead (all of them, or only doc)."},"offset":{"type":"integer","description":"Where to continue a long section, from the continues line of the last answer. Default 0."}},"additionalProperties":false}""",
        "PocketLight is a low-poly 3D engine. It uses Jolt Physics (`kb.physics`), +Y is up, the world is right-handed, and scripts are Lua or JavaScript. Read the manual before you guess how something works.\n\nStart with no arguments: the list of manuals. Then `doc` alone gives the outline with section numbers, and `doc` with `topic` gives one section (a number, or a word of its heading). `query` searches every line of the manuals, or only `doc`, and shows the section of each hit. A long section comes in parts of about 24,000 characters, and the answer ends with the `offset` to continue from. Ask for sections, not everything: that keeps the cost low.\n\nIf you are lost, read the `rendering` manual first: it says what the engine does and does not do.\n\nExamples: `{\"name\":\"read_docs\",\"arguments\":{}}`, `{\"name\":\"read_docs\",\"arguments\":{\"doc\":\"plugins\",\"topic\":\"Physics\"}}` and `{\"name\":\"read_docs\",\"arguments\":{\"query\":\"kb.physics\"}}`."
    ) { a ->
        val doc = str(a, "doc", false)?.lowercase()
        val topic = str(a, "topic", false)
        val query = str(a, "query", false)
        val offset = int(a, "offset", 0, 0, 10_000_000)
        val names = docs.names()
        if (names.isEmpty()) throw McpError("E_UNAVAILABLE", "No manuals are built into this app.", "Update the app.")
        if (doc != null && doc !in names) throw McpError("E_NOT_FOUND", "There is no manual \"$doc\".", "The manuals are: ${names.joinToString(", ")}.")
        when {
            query != null -> McpManuals.search(docs, doc, query)
            doc == null -> McpManuals.listing(docs)
            topic == null -> McpManuals.outline(doc, docs.read(doc).orEmpty())
            else -> McpManuals.section(doc, docs.read(doc).orEmpty(), topic, offset)
        }
    }

    private fun readConsoleTool() = McpTool(
        "read_console", "Read the MCP console",
        "Reads the newest lines of this MCP server's own console: every call made to it with its time, tool, input, result, milliseconds and, for a failure, the error code and hint. Use it to see why one of your calls failed.",
        """{"type":"object","properties":{"only_errors":{"type":"boolean","description":"Only failed calls. Default false."},"max_lines":{"type":"integer","description":"How many of the newest entries, 1 to 200. Default 30."}},"additionalProperties":false}""",
        "Arguments: `only_errors` (default false), `max_lines` (default 30, at most 200). The console keeps the newest 300 entries in memory; the token is never in it.\n\nExample: `{\"name\":\"read_console\",\"arguments\":{\"only_errors\":true}}`"
    ) { a ->
        val max = int(a, "max_lines", 30, 1, 200)
        val all = console.snapshot().filter { !a.optBoolean("only_errors", false) || !it.ok }
        val shown = all.takeLast(max)
        if (shown.isEmpty()) "# console: no entries"
        else "# console: ${shown.size} of ${all.size} entries\n" + shown.joinToString("\n") { McpConsole.format(it) }
    }

    companion object {
        const val MAX_TEXT = 60_000

        /** 12.2.0 beta 84: where a project keeps its notes for the next chat, in the order they are looked for. */
        val PROGRESS_FILES = listOf("notes/progress.md.txt", "notes/progress.md", "notes/progress.txt")
        const val PROGRESS_MAX = 8_000
        const val PROGRESS_RULE = "Read these notes first. After every milestone, and before any long task, call save_progress with the goal, what is done, what is in progress, the next steps, file names and key numbers. The user should never have to ask for this."
    }
}
