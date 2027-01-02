package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject

/* 12.1.0 beta 73: tools that change a project. All of them need the Write switch; the previous version is kept for undo. */
interface StudioWriter {
    fun allowed(): Boolean
    /** The installed text, also when [stored] answers from a workspace. */
    fun current(project: String): String? = stored(project)
    /** The AI workspaces, or null where there are none. */
    val desk: Workspaces? get() = null
    /** True when there is such a project. Overridden where this can be told without loading it. */
    fun exists(project: String): Boolean = current(project) != null
    /** About how big the stored project is, without loading it. 0 when unknown. */
    fun size(project: String): Long = 0L
    /** Tells the person that an AI waits for an answer. */
    fun notice(project: String, text: String) {}
    /** The stored text of the user's own project, or null (missing or built in). */
    fun stored(project: String): String?
    /** 12.2.0 beta 21: throws when the app would refuse to install this stored plugin (a manifest it cannot read). Changes nothing. */
    fun validate(stored: String) {}
    /** Keeps a copy of the old text, then installs the new one without changing on/off. */
    fun save(project: String, old: String, new: String)
    fun undo(project: String): Boolean
    fun setEnabled(project: String, on: Boolean)
    /** 12.3.0 beta 37: saves the APK export of a project to the phone and says where. */
    fun exportApk(project: String, name: String?, appId: String?, version: String?): String =
        throw UnsupportedOperationException("Export is not available here.")
}

fun mcpWriteTools(host: StudioCommands, w: StudioWriter, play: McpPlay = McpPlay(NoStudioPlayer), mods: PocketKeyMods = NoPocketKeyMods): List<McpTool> {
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
    /** 12.2.0 beta 24: the name an AI gives itself, so locks know who is writing. */
    fun agentOf(a: JSONObject) = a.optString("agent").trim().take(40)
    fun text(stored: String, path: String) = PluginPackage.read(stored, path) ?: fail("No text file \"$path\".", "Use list_files.")
    /** 12.2.0 beta 21: what a plugin.json written over MCP may not do. The id stays, and no permission is added (taking one out is fine). */
    fun guardManifest(project: String, stored: String, new: String) {
        val next = runCatching { JSONObject(new) }.getOrNull() ?: fail("plugin.json must be a JSON object.", "Send { ... } with the id of the project.")
        if (next.optString("id") != project) fail("The id cannot be changed over MCP.", "Keep \"id\": \"$project\".")
        fun perms(o: JSONObject?): Set<String> = o?.optJSONArray("permissions")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet()
        val before = perms(PluginPackage.read(stored, "plugin.json")?.let { runCatching { JSONObject(it) }.getOrNull() })
        val added = perms(next) - before
        if (added.isNotEmpty()) fail("MCP cannot add permissions (${added.sorted().joinToString()}).", "Permissions stay yours: allow them in the Studio. Taking one out is allowed.")
    }
    fun put(project: String, stored: String, path: String, new: String, manifest: Boolean = false, agent: String = "", ifVersion: String = "", check: Boolean = true): String {
        if (path == "plugin.json" && !manifest) fail("plugin.json cannot be changed with this tool.", "Use write_file or replace_in_file for plugin.json.")
        val exists = PluginPackage.list(stored).any { it.path == path }
        val before = if (exists) text(stored, path) else null
        McpFileLocks.guard(project, path, agent, ifVersion, before)
        if (check && (path.endsWith(".lua") || path.endsWith(".js"))) host.syntax(new, path.endsWith(".lua"))?.let { fail("Not saved, syntax error: $it", "Fix it and send again.") }
        if (check && path.endsWith(".json")) runCatching { if (new.trim().startsWith("[")) JSONArray(new) else JSONObject(new) }.onFailure { fail("Not saved, bad JSON: ${it.message}", "Fix it and send again.") }
        val next = if (path == "plugin.json") {
            guardManifest(project, stored, new)
            val n = try { PluginPackage.write(stored, path, new) } catch (e: IllegalArgumentException) { fail("Not saved: ${e.message}", "Fix it and send again.") }
            try { w.validate(n) } catch (e: Exception) { fail("Not saved, the app would refuse this plugin.json: ${e.message}", "Fix it and send again. The installed version did not change.") }
            n
        } else if (exists) PluginPackage.write(stored, path, new) else PluginPackage.add(stored, path, new)
        w.save(project, stored, next)
        val version = McpFileLocks.version(new)
        McpFileLocks.note(project, path, agent, version)
        val tip = ScriptSize.advice(path, new)?.let { "\n$it" } ?: ""
        return "Saved $path in $project. The undo tool brings back the previous version. Version $version.$tip"
    }
    fun scene(a: JSONObject, project: String, stored: String, change: (JSONArray) -> Unit): String {
        val path = arg(a, "path")
        val root = JSONObject(text(stored, path))
        change(root.optJSONArray("objects") ?: JSONArray().also { root.put("objects", it) })
        return put(project, stored, path, root.toString(2), agent = agentOf(a))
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
    val pathReference = "Pathfinding (Lua, beta 76): A* on a grid or on waypoints. For a navmesh use kb.nav (the Studio Nav page or nav_bake, then kb.nav.load). " +
        "Grid: local grid = kb.path.grid({ width = 64, height = 64, cell = 2, x = -64, z = -64 }) (up to 512 x 512 cells, the corner is x, z); grid:block(x, z), grid:blockRect(x1, z1, x2, z2), grid:cost(x, z, 4) (1 to 100), grid:fill(function(cx, cz, x, z) return true end) to block cells by a rule, grid:free(). " +
        "Search: local path, err = grid:find(sx, sz, ex, ez, { smooth = true, radius = 2, maxNodes = 20000 }). path is { {x, z}, ... } with path.length, path.expanded and path.ms; nil and an error (\"start blocked\", \"goal blocked\", \"start outside\", \"goal outside\", \"no path\", \"limit\") otherwise. The path starts at your start and ends at your goal. " +
        "Waypoints: local graph = kb.path.graph(); local a = graph:node(x, y, z); graph:link(a, b, factor); graph:unlink(a, b); graph:nearest(x, y, z); graph:find(a, b) gives { {id, x, y, z}, ... } with .length. Up to 8 grids, 8 graphs, 10000 nodes. " +
        "Check kb.supports(\"pathfinding\"). The log shows \"path: grid N ...\", the first three searches, up to five failures and slow searches (10 ms or more)."
    val pathKit = McpTool(
        "path_kit", "Pathfinding reference", "Explains kb.path (grid A* and waypoint graphs) and shows the kb.path lines of a project's main.lua.",
        """{"type":"object","properties":{"project":{"type":"string"}}}""", "Call it before you add enemies or characters that walk to a place.", readOnly = true
    ) { a ->
        val lines = w.stored(a.optString("project"))?.let { PluginPackage.read(it, "main.lua") }
            ?.lines()?.withIndex()?.filter { (_, l) -> "kb.path" in l || ":find(" in l }?.take(30)
            ?.joinToString("\n") { (i, l) -> "${i + 1}: ${l.trim().take(160)}" }.orEmpty()
        pathReference + if (lines.isNotEmpty()) "\n\nPath lines in main.lua:\n$lines" else ""
    }
    val world2dReference = "2D and 2.5D worlds (Lua, 12.3.0 beta 4): local world = kb.world2d.new({ width = 96, height = 96, tile = 32, mode = \"top\" or \"iso\", atlas, cols, rows }); " +
        "kb.overlay({ world:element() }); kb.captureTouches(true); on touch call world:touch(e); call world:update(dt) from a setTimeout loop (setInterval waits at least 50 ms). Needs OpenGL ES 3. " +
        "Map: world:fill(fn), setTile, block. Units: world:unit({ x, y, speed, color, sprite, idle, walk, team }), anim, order, selectAll, clearSelection. " +
        "City: world:building({ x, y, w, h, tall, color }), canPlace, removeBuilding. In iso, buildings completely behind taller ones are skipped (occlusion, default on); world:stats() = { units, buildings, hidden } (beta 6). Stress test example: world2d_stress.lua. Positions are tiles from 0. Check kb.supports(\"world2d\"). " +
        "Sprites (12.3.0 beta 12): world:sprite({ x, y, sprite, sheet, size, angle, tint, alpha, flip, soft, top, parent }), removeSprite; " +
        "units take angle, tint, alpha, sheet, turn; up to 3 more picture sheets with sheets = { { src, cols, rows } }. Check kb.supports(\"world2dSprites\"). " +
        "Depth (12.3.0 beta 13): new({ relief = true }) for 3D buildings and shadows; lift on units and sprites; unit.bar; sprite shape = rect/circle/glow, life, rise; " +
        "world:line, outline, text, ambient, light, removeLight. Check kb.supports(\"world2dDepth\"). Example: world2d_depth.lua. " +
        "Terrain (12.3.0 beta 14): world:setTile(x, y, \"water\" or \"road\"), removeRoad, road, setLevel, level, hill, plateau, groundAt. " +
        "Check kb.supports(\"world2dTerrain\"). Example: world2d_terrain.lua. " +
        "Physics for side view games (12.3.0 beta 15): world:gravity, body, removeBody, trigger, removeTrigger; body.vx, vy, onGround. " +
        "Check kb.supports(\"world2dPhysics\"). Example: world2d_physics.lua. " +
        "Full reference: read_docs, doc plugins, query world2d."
    val world2dKit = McpTool(
        "world2d_kit", "2D world reference", "Explains kb.world2d: tile maps, units, buildings, top-down and isometric.",
        """{"type":"object","properties":{}}""", "Call it before you make a 2D or 2.5D game.", readOnly = true
    ) { _ -> world2dReference }
    val savesReference = "Save data (Lua and JS, beta 76): kb.saves.save(slot, data, title), kb.saves.load(slot, fallback), has, remove, list(); " +
        "kb.saves.highScore(board, score, { name, max = 10, lower = false }) gives a place 1..max or 0, highScores(board), clearHighScores(board), boards(); " +
        "exportText(), importText(text, { overwrite = \"newer\" }), share(), copy(). A name is 1 to 40 letters, digits, space, . _ -. A value is up to about 256 KB, a plugin has at most 100 slots and boards. " +
        "The data lives in a separate file that Android's backup includes. kb.storage is the simpler key-value store for settings. Check kb.supports(\"saveData\")."
    val readSaves = McpTool(
        "read_saves", "Saved data of a project", "Lists the save slots and high-score boards of a project. With slot it shows the data of one slot, with board the scores of one board.",
        """{"type":"object","properties":{"project":{"type":"string"},"slot":{"type":"string"},"board":{"type":"string"}},"required":["project"]}""",
        "Use it to check what a game really saved. Nothing is changed.", readOnly = true
    ) { a ->
        val project = a.optString("project")
        val raw = host.saves(project) ?: throw McpError("E_NOT_FOUND", "No project \"$project\".", "Call list_projects for the ids.")
        val slot = a.optString("slot")
        val board = a.optString("board")
        when {
            slot.isNotEmpty() -> raw["slot.$slot"]?.let { "Slot $slot:\n" + savedDataText(it) } ?: "No slot \"$slot\"."
            board.isNotEmpty() -> raw["hs.$board"]?.let { "Board $board:\n" + scoresText(it) } ?: "No board \"$board\"."
            else -> savesText(raw)
        }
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
        uiHelp, setControls, audioKit, pathKit, world2dKit, readSaves, *McpMotion.tools(w).toTypedArray(), *McpModels.tools(w).toTypedArray(), *McpMeshes.tools(w).toTypedArray(), *McpTextures.tools(w).toTypedArray(), *McpTextureGen.tools(w).toTypedArray(), *McpTerrains.tools(w).toTypedArray(), *McpMaterials.tools(w).toTypedArray(), *McpShaders.tools(w).toTypedArray(), *McpShaderGraphs.tools(w).toTypedArray(), *McpSounds.tools(w).toTypedArray(), *McpVoice.tools(w).toTypedArray(), *McpFiles.tools(w).toTypedArray(), *McpHybrid.tools(w).toTypedArray(), *McpNav.tools(w).toTypedArray(),
        tool("write_file", "Creates or replaces a whole text file (script, scene, map, entity). A file too big for one call goes in pieces: send the first with append false, then every next piece with append true, and give every piece except the last partial true. A partial piece is saved without the syntax or JSON check, and the last piece checks the whole file. The answer gives the length so far.", """$file,"text":{"type":"string"},"append":{"type":"boolean"},"partial":{"type":"boolean"},"if_version":{"type":"string"},"agent":{"type":"string"}""") { a, p, s ->
            val path = arg(a, "path")
            val partial = a.optBoolean("partial", false)
            if (partial && path == "plugin.json") fail("plugin.json cannot be sent in pieces.", "Send it whole.")
            val append = a.optBoolean("append", false)
            val whole = if (append) (if (PluginPackage.list(s).any { it.path == path }) text(s, path) else "") + arg(a, "text") else arg(a, "text")
            val saved = put(p, s, path, whole, manifest = true, agent = agentOf(a), ifVersion = a.optString("if_version"), check = !partial)
            saved + (if (append || partial) " The file now has ${whole.length} characters." else "") +
                (if (partial) " Not checked yet: send the last piece without partial to check the whole file." else "")
        },
        tool("replace_in_file", "Replaces one exact piece of text that occurs once in a file. Best for editing long scripts. To change several places in one save, send edits (a list of old_str and new_str pairs) instead: they are applied in order, each old_str must occur exactly once in the text as it stands after the earlier ones, and the script is checked once at the end, so changes that only compile together can go together. If one edit fails nothing is saved.", """$file,"old_str":{"type":"string"},"new_str":{"type":"string"},"edits":{"type":"array","items":{"type":"object","properties":{"old_str":{"type":"string"},"new_str":{"type":"string"}},"required":["old_str","new_str"]}},"if_version":{"type":"string"},"agent":{"type":"string"}""") { a, p, s ->
            val path = arg(a, "path")
            var now = text(s, path)
            val listed = a.opt("edits")
            val pairs: List<Pair<String, String>> = if (listed != null) {
                val arr = (listed as? JSONArray) ?: (listed as? String)?.let { runCatching { JSONArray(it) }.getOrNull() }
                    ?: fail("edits must be a list of {old_str, new_str} pairs.", "Send \"edits\":[{\"old_str\":\"...\",\"new_str\":\"...\"}].")
                if (arr.length() == 0 || arr.length() > 100) fail("edits must hold 1 to 100 pairs (got ${arr.length()}).", "Send fewer pairs per call.")
                (0 until arr.length()).map { i ->
                    val o = arr.optJSONObject(i) ?: fail("Edit ${i + 1} is not an object.", "Each edit is {\"old_str\":\"...\",\"new_str\":\"...\"}.")
                    val old = o.opt("old_str") as? String ?: fail("Edit ${i + 1} has no text old_str.", "Each edit needs old_str and new_str as text.")
                    val new = o.opt("new_str") as? String ?: fail("Edit ${i + 1} has no text new_str.", "Each edit needs old_str and new_str as text.")
                    old to new
                }
            } else listOf(arg(a, "old_str") to arg(a, "new_str"))
            for ((i, pair) in pairs.withIndex()) {
                val old = pair.first
                val at = now.indexOf(old)
                if (old.isEmpty() || at < 0 || now.indexOf(old, at + 1) >= 0) {
                    if (pairs.size == 1) fail("old_str must occur exactly once.", "Read the file and send a longer, exact piece.")
                    fail("Edit ${i + 1} of ${pairs.size}: old_str must occur exactly once, in the text as it stands after the earlier edits. Nothing was saved.", "Read the file and send a longer, exact piece.")
                }
                now = now.replaceRange(at, at + old.length, pair.second)
            }
            put(p, s, path, now, manifest = true, agent = agentOf(a), ifVersion = a.optString("if_version"))
        },
        tool("save_progress", "Saves the progress notes of a project (notes/progress.md.txt) so the next chat, or another AI, continues where this one stopped. Send text: the goal, what is done, what is in progress, the next steps, file names and key numbers. By default the text replaces the notes and the old notes are kept in notes/progress_history.md.txt; with mode append a dated entry is added to the end instead. pocketlight_status and list_files hand the notes to the next AI by themselves.", """"text":{"type":"string"},"mode":{"type":"string","enum":["replace","append"]},"agent":{"type":"string"}""") { a, p, s ->
            val notes = (a.opt("text") as? String)?.trim().orEmpty()
            if (notes.isEmpty()) fail("Missing text argument \"text\".", "Send the notes: goal, done, in progress, next steps, file names and key numbers.")
            if (notes.length > 60_000) fail("The notes are ${notes.length} characters; the limit is 60000.", "Keep the notes short: what the next chat needs, not a log.")
            val mode = a.optString("mode").ifBlank { "replace" }.lowercase()
            if (mode != "replace" && mode != "append") fail("mode must be replace or append (got \"$mode\").", "Send replace or append.")
            val agent = agentOf(a)
            val have = PluginPackage.list(s).map { it.path }
            val path = McpToolbox.PROGRESS_FILES.firstOrNull { it in have } ?: McpToolbox.PROGRESS_FILES[0]
            val old = if (path in have) text(s, path) else ""
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date())
            val historyPath = "notes/progress_history.md.txt"
            var fresh = s
            var kept = false
            if (mode == "replace" && old.isNotBlank() && old.trim() != notes) {
                val before = if (historyPath in have) text(s, historyPath) else ""
                var joined = before + (if (before.isEmpty()) "" else "\n\n") + "## Replaced " + stamp + "\n" + old.trim() + "\n"
                if (joined.length > 60_000) joined = joined.takeLast(60_000)
                put(p, s, historyPath, joined, agent = agent)
                fresh = w.stored(p) ?: s
                kept = true
            }
            val body = if (mode == "append") (if (old.isBlank()) "" else old.trimEnd() + "\n\n") + "## " + stamp + "\n" + notes + "\n" else notes + "\n"
            val saved = put(p, fresh, path, body, agent = agent)
            saved + " The notes are ${body.length} characters." + (if (kept) " The old notes are kept in $historyPath." else "")
        },
        tool("lock_file", "Holds a file for one AI so another AI cannot write it. Send your agent name. The hold ends after seconds (default 300, at most 900) or with unlock_file. Everyone can still read the file. It covers write_file, replace_in_file, edit_object, add_object and set_controls.", """$file,"agent":{"type":"string"},"seconds":{"type":"integer"}""") { a, p, _ ->
            val agent = agentOf(a).ifEmpty { fail("Missing \"agent\".", "Send a short name for yourself, for example \"claude\".") }
            val secs = (a.opt("seconds") as? Number)?.toInt() ?: McpFileLocks.DEFAULT_SECONDS
            McpFileLocks.lock(p, arg(a, "path"), agent, secs)
        },
        tool("unlock_file", "Gives a file back after lock_file. Only the AI that holds it can do this. A hold also ends by itself.", """$file,"agent":{"type":"string"}""") { a, p, _ ->
            McpFileLocks.unlock(p, arg(a, "path"), agentOf(a).ifEmpty { fail("Missing \"agent\".", "Send the name you used in lock_file.") })
        },
        tool("file_locks", "Shows which files of a project are held by which AI, and the last files written over MCP with their versions and who wrote them. Send path to look at one file.", """$file""") { a, p, _ ->
            McpFileLocks.summary(p, a.optString("path"))
        },
        tool("edit_object", "Moves, rotates, scales, hides, shows or attaches an object listed in a scene file. parent is the id of another object in the file (an empty text lets go); pos, rot and scale of an attached object are relative to its parent.", """$file,"id":{"type":"string"},"pos":{"type":"array"},"rot":{"type":"array"},"scale":{},"visible":{"type":"boolean"},"parent":{"type":"string"},"agent":{"type":"string"}""") { a, p, s ->
            scene(a, p, s) { list ->
                val o = find(list, arg(a, "id")) ?: fail("That object is not in this scene file.", "It may come from the map or an entity: edit that file with replace_in_file.")
                for (k in listOf("pos", "rot", "scale", "visible")) if (a.has(k)) o.put(k, a.get(k))
                if (a.has("parent")) {
                    val parent = a.optString("parent")
                    if (parent.isEmpty()) o.remove("parent") else {
                        var at: String = parent
                        val seen = hashSetOf(arg(a, "id"))
                        while (at.isNotEmpty()) {
                            if (!seen.add(at)) fail("That parent would make a loop.", "Pick an object that is not under this one.")
                            val next = find(list, at) ?: fail("The parent \"$at\" is not in this scene file.", "Use an id from scene_objects that the file itself lists.")
                            at = next.optString("parent")
                        }
                        o.put("parent", parent)
                    }
                }
            }
        },
        tool("move_objects", "Moves several objects of a scene file by the same offset. An object attached to another listed one moves with it; for an attached object whose parent is not listed the offset is in the parent's space.", """$file,"ids":{"type":"array"},"by":{"type":"array"},"agent":{"type":"string"}""") { a, p, s ->
            scene(a, p, s) { list ->
                val ids = a.optJSONArray("ids")?.let { j -> (0 until j.length()).map { j.optString(it) }.toSet() }.orEmpty()
                val by = a.optJSONArray("by")
                if (ids.isEmpty() || by == null || by.length() != 3) fail("Send \"ids\" and \"by\": [x, y, z].", "Use ids from scene_objects.")
                val all = ids.map { find(list, it) ?: fail("\"$it\" is not in this scene file.", "It may come from the map or an entity: edit that file.") }
                for (o in all) {
                    var up = o.optString("parent")
                    var hops = 0
                    while (up.isNotEmpty() && up !in ids && hops++ < 64) up = find(list, up)?.optString("parent").orEmpty()
                    if (up.isNotEmpty() && up in ids) continue
                    val pos = o.optJSONArray("pos")
                    o.put("pos", org.json.JSONArray(List(3) { (pos?.optDouble(it, 0.0) ?: 0.0) + by.optDouble(it, 0.0) }))
                }
            }
        },
        tool("remove_objects", "Deletes several objects from a scene file at once. Objects attached to them must be in the list too. The undo tool brings them back.", """$file,"ids":{"type":"array"},"agent":{"type":"string"}""") { a, p, s ->
            scene(a, p, s) { list ->
                val ids = a.optJSONArray("ids")?.let { j -> (0 until j.length()).map { j.optString(it) }.toSet() }.orEmpty()
                if (ids.isEmpty()) fail("Missing \"ids\".", "Use ids from scene_objects.")
                for (id in ids) if (find(list, id) == null) fail("\"$id\" is not in this scene file.", "It may come from the map or an entity: edit that file.")
                for (i in 0 until list.length()) {
                    val o = list.optJSONObject(i) ?: continue
                    if (o.optString("parent") in ids && o.optString("id") !in ids) fail("\"${o.optString("id")}\" is attached to an object you are deleting.", "Add it to ids, or detach it with edit_object first.")
                }
                for (i in list.length() - 1 downTo 0) if (list.optJSONObject(i)?.optString("id") in ids) list.remove(i)
            }
        },
        tool("add_object", "Adds an object to a scene file. Copy the fields of an existing object (id, model, pos). model \"sprite\" is a flat picture that faces the camera (material.texture; pos is its feet).", """$file,"object":{"type":"object"},"agent":{"type":"string"}""") { a, p, s ->
            scene(a, p, s) { list ->
                val o = a.optJSONObject("object") ?: fail("Missing \"object\".", "Send an object with an id.")
                val id = o.optString("id")
                if (id.isEmpty() || find(list, id) != null) fail("The object needs a new, unused id.", "Pick another id.")
                list.put(o)
            }
        },
        tool("set_enabled", "Switches a project on (it runs on the keyboard) or off. safe_graphics turns its heavy scene effects off or back on.", """"enabled":{"type":"boolean"},"safe_graphics":{"type":"boolean"}""") { a, p, _ ->
            (a.opt("safe_graphics") as? Boolean)?.let { safe ->
                if (!SafeGraphics.set(p, safe)) fail("Could not save safe graphics.", "Open the Studio once, then try again.")
                GlSupport.touchScenes(p)
                ScriptHost.log(p, "safe graphics " + if (safe) "on" else "off")
                if (!a.has("enabled")) return@tool "Safe graphics for $p is now ${if (safe) "on" else "off"}."
            }
            val on = a.opt("enabled") as? Boolean ?: fail("Missing \"enabled\".", "Send true or false.")
            w.setEnabled(p, on); "$p is now ${if (on) "on" else "off"}."
        },
        tool("undo", "Restores the version from before the last change (also a change saved in the Studio).", file) { _, p, _ ->
            if (w.undo(p)) "Restored the previous version of $p." else "Nothing to undo for $p."
        },
        tool("export_apk", "Saves <project>-apk.zip to the phone's Downloads, the files GitHub needs to build the game as its own app. name, app_id and version are optional and remembered.", """"name":{"type":"string"},"app_id":{"type":"string"},"version":{"type":"string"}""") { a, p, _ ->
            fun opt(k: String) = a.optString(k).trim().takeIf { it.isNotEmpty() }
            val where = runCatching { w.exportApk(p, opt("name"), opt("app_id"), opt("version")) }
                .getOrElse { fail(it.message ?: "Could not export.", "It must be your own full-screen Lua game.") }
            "Saved $where. Unpack it into the game's GitHub repository, push, then run Build game APK."
        }
    ) + mcpPlayTools(w, play) + McpPocketKey.tools(host, w, mods)
}
