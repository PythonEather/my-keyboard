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
    val kinds = listOf("button", "pedal", "stick", "slider", "gauge")
    val reference = "kb.ui kinds: ${kinds.joinToString()}. Fields: kind, id, x, y (negative = from the right or bottom), r (button, stick, gauge), w, h (pedal, slider), max (gauge), label. " +
        "In main.lua: local ui = require(\"controls\"); kb.overlay({ glLayer, ui:layer() }); ui:start(). Read: ui:value(id), ui:down(id), ui:set(id, v), ui:stop(). Lua only. The log shows \"ui: N controls\"."
    val uiHelp = McpTool(
        "ui_kit", "In-game UI kit reference", "Explains kb.ui (in-game controls) and shows a project's controls.lua.",
        """{"type":"object","properties":{"project":{"type":"string"}}}""", "Call it before set_controls.", readOnly = true
    ) { a -> reference + (w.stored(a.optString("project"))?.let { PluginPackage.read(it, "controls.lua") }?.let { "\n\ncontrols.lua:\n$it" } ?: "") }
    val audioReference = "Positional audio (Lua and JS, beta 75). Each frame, with the camera: kb.audioListener({ x, y, z, yaw }) (yaw in degrees, 0 faces -Z, a positive yaw turns left). " +
        "Play: kb.playAudio(file, { pos = { x = 0, y = 0, z = -5 }, loop = true, doppler = 1, refDistance = 1, rolloff = 1, maxDistance = 60 }) returns an id. " +
        "Move the source: kb.setAudio(id, { pos = { x = ..., y = ..., z = ... } }). pos = false takes the sound out of the world again. " +
        "The engine sets pan, volume and pitch from the distance and direction. doppler 0 is off, 1 is real physics, up to 4. A positional sound is silent beyond maxDistance (default 20), so raise it on a big map. " +
        "At most 8 sounds at once. Check kb.supports(\"positionalAudio\"). The log shows \"audio: listener at ...\" once and \"audio: sound N at ...\" for the first three positional sounds."
    val audioKit = McpTool(
        "audio_kit", "Positional audio reference", "Explains kb.audioListener and the pos, doppler, refDistance and rolloff options of kb.playAudio and kb.setAudio, and shows the audio lines of a project's main.lua.",
        """{"type":"object","properties":{"project":{"type":"string"}}}""", "Call it before you add sound to a 3D project.", readOnly = true
    ) { a ->
        val lines = w.stored(a.optString("project"))?.let { PluginPackage.read(it, "main.lua") }
            ?.lines()?.withIndex()?.filter { (_, l) -> "audioListener" in l || "playAudio" in l || "setAudio" in l }?.take(30)
            ?.joinToString("\n") { (i, l) -> "${i + 1}: ${l.trim().take(160)}" }.orEmpty()
        audioReference + if (lines.isNotEmpty()) "\n\nAudio lines in main.lua:\n$lines" else ""
    }
    val setControls = tool("set_controls", "Writes controls.lua, the in-game controls of a Lua project.", """"controls":{"type":"array","items":{"type":"object"}}""") { a, p, s ->
        if (PluginPackage.list(s).none { it.path == "main.lua" }) fail("The UI kit is for Lua projects.", "Pick a project with main.lua.")
        val list = a.optJSONArray("controls")?.takeIf { it.length() in 1..24 } ?: fail("Send 1 to 24 controls.", "See ui_kit.")
        val seen = HashSet<String>()
        val lines = (0 until list.length()).map { i ->
            val c = list.optJSONObject(i) ?: fail("Each control is an object.", "See ui_kit.")
            val kind = c.optString("kind"); val id = c.optString("id")
            if (kind !in kinds || !id.matches(Regex("[A-Za-z0-9_]{1,32}")) || !seen.add(id)) fail("Bad kind or id in control ${i + 1}.", "Kinds: ${kinds.joinToString()}. Ids are unique letters, digits or _.")
            val fields = listOf("x", "y", "r", "w", "h", "max").filter { c.has(it) }.map { k ->
                val n = c.optDouble(k)
                if (n.isNaN() || n.isInfinite()) fail("\"$k\" must be a number.", "See ui_kit.")
                "$k = $n"
            } + listOfNotNull(c.optString("label").filter { it.isLetterOrDigit() || it in " /%+-.<>" }.take(16).takeIf { it.isNotEmpty() }?.let { "label = \"$it\"" })
            "ui:$kind(\"$id\", { ${fields.joinToString()} })"
        }
        put(p, s, "controls.lua", "-- written by the MCP tool set_controls\nlocal ui = kb.ui.new(\"hud\")\n${lines.joinToString("\n")}\nreturn ui\n") + " " + reference
    }
    return listOf(
        uiHelp, setControls, audioKit,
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
