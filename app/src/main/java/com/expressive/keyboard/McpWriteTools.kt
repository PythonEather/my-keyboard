package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject

/* 12.1.0 beta 73: tools that change a project. All of them need the Write switch; the previous version is kept for undo. */
interface StudioWriter {
    fun allowed(): Boolean
    /** The stored text of the user's own project, or null (missing or built in). */
    fun stored(project: String): String?
    /** Keeps a copy of the old text, then installs the new one without changing on/off. */
    fun save(project: String, old: String, new: String)
    fun undo(project: String): Boolean
    fun setEnabled(project: String, on: Boolean)
}

fun mcpWriteTools(host: StudioCommands, w: StudioWriter): List<McpTool> {
    fun fail(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)
    fun arg(a: JSONObject, k: String) = a.opt(k) as? String ?: fail("Missing text argument \"$k\".", "Add \"$k\".")
    fun tool(name: String, about: String, props: String, run: (JSONObject, String, String) -> String) = McpTool(
        name, name.replace('_', ' '), "$about Needs the Write switch on the phone.",
        """{"type":"object","properties":{"project":{"type":"string"},$props},"required":["project"]}""",
        about, readOnly = false
    ) { a ->
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
        val project = arg(a, "project")
        synchronized(w) { run(a, project, w.stored(project) ?: fail("No project of yours with id \"$project\".", "Built-in plugins cannot be changed.")) }
    }
    fun text(stored: String, path: String) = PluginPackage.read(stored, path) ?: fail("No text file \"$path\".", "Use list_files.")
    fun put(project: String, stored: String, path: String, new: String): String {
        if (path == "plugin.json") fail("plugin.json cannot be changed over MCP.", "It holds the permissions; the user edits it in the Studio.")
        val exists = PluginPackage.list(stored).any { it.path == path }
        if (exists) text(stored, path)
        if (path.endsWith(".lua") || path.endsWith(".js")) host.syntax(new, path.endsWith(".lua"))?.let { fail("Not saved, syntax error: $it", "Fix it and send again.") }
        if (path.endsWith(".json")) runCatching { if (new.trim().startsWith("[")) JSONArray(new) else JSONObject(new) }.onFailure { fail("Not saved, bad JSON: ${it.message}", "Fix it and send again.") }
        w.save(project, stored, if (exists) PluginPackage.write(stored, path, new) else PluginPackage.add(stored, path, new))
        return "Saved $path in $project. The undo tool brings back the previous version."
    }
    fun scene(a: JSONObject, project: String, stored: String, change: (JSONArray) -> Unit): String {
        val path = arg(a, "path")
        val root = JSONObject(text(stored, path))
        change(root.optJSONArray("objects") ?: JSONArray().also { root.put("objects", it) })
        return put(project, stored, path, root.toString(2))
    }
    fun find(list: JSONArray, id: String) = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.firstOrNull { it.optString("id") == id }
    val file = """"path":{"type":"string"}"""
    return listOf(
        tool("write_file", "Creates or replaces a whole text file (script, scene, map, entity).", """$file,"text":{"type":"string"}""") { a, p, s ->
            put(p, s, arg(a, "path"), arg(a, "text"))
        },
        tool("replace_in_file", "Replaces one exact piece of text that occurs once in a file. Best for editing long scripts.", """$file,"old_str":{"type":"string"},"new_str":{"type":"string"}""") { a, p, s ->
            val path = arg(a, "path"); val old = arg(a, "old_str"); val now = text(s, path)
            val at = now.indexOf(old)
            if (old.isEmpty() || at < 0 || now.indexOf(old, at + 1) >= 0) fail("old_str must occur exactly once.", "Read the file and send a longer, exact piece.")
            put(p, s, path, now.replaceRange(at, at + old.length, arg(a, "new_str")))
        },
        tool("edit_object", "Moves, rotates, scales, hides or shows an object listed in a scene file.", """$file,"id":{"type":"string"},"pos":{"type":"array"},"rot":{"type":"array"},"scale":{},"visible":{"type":"boolean"}""") { a, p, s ->
            scene(a, p, s) { list ->
                val o = find(list, arg(a, "id")) ?: fail("That object is not in this scene file.", "It may come from the map or an entity: edit that file with replace_in_file.")
                for (k in listOf("pos", "rot", "scale", "visible")) if (a.has(k)) o.put(k, a.get(k))
            }
        },
        tool("add_object", "Adds an object to a scene file. Copy the fields of an existing object (id, model, pos).", """$file,"object":{"type":"object"}""") { a, p, s ->
            scene(a, p, s) { list ->
                val o = a.optJSONObject("object") ?: fail("Missing \"object\".", "Send an object with an id.")
                val id = o.optString("id")
                if (id.isEmpty() || find(list, id) != null) fail("The object needs a new, unused id.", "Pick another id.")
                list.put(o)
            }
        },
        tool("set_enabled", "Switches a project on (it runs on the keyboard) or off.", """"enabled":{"type":"boolean"}""") { a, p, _ ->
            val on = a.opt("enabled") as? Boolean ?: fail("Missing \"enabled\".", "Send true or false.")
            w.setEnabled(p, on); "$p is now ${if (on) "on" else "off"}."
        },
        tool("undo", "Restores the version from before the last change (also a change saved in the Studio).", file) { _, p, _ ->
            if (w.undo(p)) "Restored the previous version of $p." else "Nothing to undo for $p."
        }
    )
}
