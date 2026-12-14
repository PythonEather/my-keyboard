package com.expressive.keyboard

import org.json.JSONObject

/* 12.2.0 beta 27, PocketLight MCP: move_file (rename or move) and delete_file. Both need the Write switch and keep the old project for undo. No Android classes. */
internal object McpFiles {
    private fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    private fun writable(w: StudioWriter) {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
    }

    private fun project(w: StudioWriter, a: JSONObject): Pair<String, String> {
        val id = a.optString("project")
        if (id.isBlank()) bad("Missing argument \"project\".", "Call list_projects for the ids.")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids.")
        return id to stored
    }

    /** The clean path of a file that is in the project and is not the manifest or the main script. */
    private fun movable(stored: String, raw: String, verb: String): String {
        val path = PluginPackage.cleanPath(raw) ?: bad("\"$raw\" is not a valid file name.", "Call list_files for the paths.")
        val entry = PluginPackage.list(stored).firstOrNull { it.path == path }
            ?: throw McpError("E_NOT_FOUND", "No file \"$path\" in this project.", "Call list_files for the paths.")
        if (entry.kind == PluginPackage.Kind.MANIFEST || entry.kind == PluginPackage.Kind.MAIN) {
            bad("\"$path\" is the manifest or the main script, which cannot be $verb.", "Change those files with write_file or replace_in_file.")
        }
        return path
    }

    /** The files (not pictures or models) that still contain [path] as text, so the AI can fix the references. */
    private fun mentions(stored: String, path: String): String {
        val found = PluginPackage.list(stored)
            .filter { it.kind != PluginPackage.Kind.BINARY && PluginPackage.read(stored, it.path)?.contains(path) == true }
            .map { it.path }
        if (found.isEmpty()) return ""
        val more = if (found.size > 8) " and ${found.size - 8} more" else ""
        return "\nThese files still mention \"$path\": ${found.take(8).joinToString()}$more. Change them with replace_in_file."
    }

    private fun move(w: StudioWriter, a: JSONObject): String {
        writable(w)
        val (id, stored) = project(w, a)
        val from = movable(stored, a.optString("path"), "moved")
        val raw = a.optString("new_path")
        val to = PluginPackage.cleanPath(raw) ?: bad("\"$raw\" is not a valid file name (letters, digits, _ . - and / only).", "For example sounds/boom.wav.")
        val agent = a.optString("agent").trim().take(40)
        val replace = a.optBoolean("replace")
        if (from == to) bad("The new path is the same as the old one.", "Send a different new_path.")
        if (from.substringAfterLast('.', "").lowercase() != to.substringAfterLast('.', "").lowercase()) {
            bad("The ending of the file cannot change (\"$from\" to \"$to\").", "Keep the same ending, for example .wav.")
        }
        if (McpTeam.filePermission(from) != McpTeam.filePermission(to)) {
            bad("\"$to\" is a different kind of file than \"$from\".", "Keep the same kind: a recipe stays .sfx.json, a script stays .lua or .js.")
        }
        McpFileLocks.guard(id, from, agent, "", null)
        McpFileLocks.guard(id, to, agent, "", null)
        fun go(text: String, f: String, t: String): String =
            try { PluginPackage.move(text, f, t, replace) } catch (e: IllegalArgumentException) { bad("Not moved: ${e.message}.", "Nothing was changed. Send replace: true to overwrite a file.") }
        var next = go(stored, from, to)
        var carried = ""
        if (from.endsWith(".wav") && to.endsWith(".wav")) {
            val side = McpSounds.recipePath(from)
            val sideTo = McpSounds.recipePath(to)
            val have = PluginPackage.list(next).map { it.path }.toSet()
            if (side in have) {
                next = go(next, side, sideTo)
                carried = " Its recipe moved too."
            } else if (sideTo in have) {
                next = PluginPackage.remove(next, sideTo)
            }
        }
        w.save(id, stored, next)
        McpFileLocks.note(id, to, agent, "moved")
        return "Moved $from to $to in $id.$carried The undo tool brings back the previous version." + mentions(next, from)
    }

    private fun delete(w: StudioWriter, a: JSONObject): String {
        writable(w)
        val (id, stored) = project(w, a)
        val path = movable(stored, a.optString("path"), "deleted")
        val agent = a.optString("agent").trim().take(40)
        McpFileLocks.guard(id, path, agent, "", null)
        var next = try { PluginPackage.remove(stored, path) } catch (e: IllegalArgumentException) { bad("Not deleted: ${e.message}.", "Nothing was changed.") }
        var carried = ""
        if (path.endsWith(".wav")) {
            val side = McpSounds.recipePath(path)
            if (PluginPackage.list(next).any { it.path == side }) {
                next = PluginPackage.remove(next, side)
                carried = " Its recipe was deleted too."
            }
        }
        w.save(id, stored, next)
        McpFileLocks.note(id, path, agent, "deleted")
        return "Deleted $path from $id.$carried The undo tool brings back the previous version." + mentions(next, path)
    }

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "move_file", "Rename or move a file",
            "Renames a file or moves it to another folder of the project: a script, scene, sound, picture, model or any other file. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string"},"new_path":{"type":"string"},"replace":{"type":"boolean"},"agent":{"type":"string"}},"required":["project","path","new_path"]}""",
            "path is the file now and new_path is where it goes, for example path sounds/boom.wav and new_path sounds/big/boom_loud.wav (a new folder is made by the name). The ending must stay the same, and so must the kind of file: a script stays a script and a sound recipe stays .sfx.json. A file that already exists at new_path is an error unless you send replace: true. The recipe beside a .wav (.sfx.json) moves with it. plugin.json and the main script cannot be moved. Other files that mention the old path are not changed: the answer lists them, and you change them with replace_in_file. A file that another AI holds with lock_file is refused; send your agent name. Undo brings the old project back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`, `E_CONFLICT`.",
            readOnly = false
        ) { a -> move(w, a) },
        McpTool(
            "delete_file", "Delete a file",
            "Deletes one file of the project: a script, scene, sound, picture, model or any other file. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string"},"agent":{"type":"string"}},"required":["project","path"]}""",
            "The recipe beside a .wav (.sfx.json) is deleted with it. plugin.json and the main script cannot be deleted. Other files that mention the path are not changed: the answer lists them. A file that another AI holds with lock_file is refused; send your agent name. Nothing is lost for good: the undo tool brings the old project back, with the file. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`, `E_CONFLICT`.",
            readOnly = false
        ) { a -> delete(w, a) }
    )
}
