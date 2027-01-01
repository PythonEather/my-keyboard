package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/*
 * 12.1.0 beta 70, PocketLight MCP: the JSON-RPC side.
 *
 * [handle] takes the raw text of one request (or a batch) and returns the raw text of the reply, or null when there is nothing to send back
 * (a notification). It knows nothing about sockets: the local server (McpServer) hands it the body of a POST, and the relay connection of the
 * next beta hands it the `body` of a relay message, so both ways in behave the same.
 *
 * It speaks the Streamable HTTP flavour of MCP without streaming: every request gets one JSON answer. Methods: initialize, ping, tools/list,
 * tools/call; the notifications are accepted and dropped. Every tools/call and every refused request is one line of the [McpConsole].
 * Nothing here throws: a tool that fails answers `isError: true` with its code and hint, and anything unexpected is caught and reported as
 * E_FAILED.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
/**
 * [slotId] is the team slot (A to D, see McpTeam.kt) this dispatcher answers for, or null for the main link. A slot sees only the tools its
 * permissions allow, a call it may not make answers E_DENIED, and its name goes into "agent" (locks) and "_slot" (the team tools).
 */
class McpDispatcher(private val toolbox: McpToolbox, private val console: McpConsole, private val slotId: String? = null, private val appVersion: () -> String) {
    class Reply(val status: Int, val body: String?)

    fun handle(raw: String): Reply {
        val text = raw.trim()
        if (text.isEmpty()) return Reply(400, error(JSONObject.NULL, -32700, "Parse error: the body is empty."))
        return try {
            if (text.startsWith("[")) batch(JSONArray(text)) else single(JSONObject(text))
        } catch (e: JSONException) {
            console.problem("http", "parse", "E_ARGS", "The body is not valid JSON: ${e.message}", "Send one JSON-RPC object, for example {\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}.")
            Reply(400, error(JSONObject.NULL, -32700, "Parse error: the body is not valid JSON."))
        } catch (e: Throwable) {
            console.problem("rpc", "internal", "E_FAILED", e.toString(), "Copy the console and report it.")
            Reply(500, error(JSONObject.NULL, -32603, "Internal error."))
        }
    }

    private fun batch(arr: JSONArray): Reply {
        if (arr.length() == 0) return Reply(400, error(JSONObject.NULL, -32600, "Invalid request: an empty batch."))
        if (arr.length() > MAX_BATCH) return Reply(400, error(JSONObject.NULL, -32600, "Invalid request: a batch holds at most $MAX_BATCH requests."))
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val one = arr.optJSONObject(i)
            val r = if (one == null) Reply(400, error(JSONObject.NULL, -32600, "Invalid request: batch item $i is not an object.")) else single(one)
            r.body?.let { out.put(JSONObject(it)) }
        }
        return if (out.length() == 0) Reply(202, null) else Reply(200, out.toString())
    }

    private fun single(req: JSONObject): Reply {
        val isNotification = !req.has("id")
        val id: Any = if (req.isNull("id")) JSONObject.NULL else req.get("id")
        val method = req.optString("method", "")
        if (method.isEmpty() || req.optString("jsonrpc") != "2.0") {
            console.problem("rpc", "invalid", "E_ARGS", "The request has no method or no \"jsonrpc\":\"2.0\".", "Send {\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}.")
            return Reply(400, error(id, -32600, "Invalid request: needs \"jsonrpc\":\"2.0\" and a \"method\"."))
        }
        if (isNotification) {
            console.info("rpc", method)
            return Reply(202, null)
        }
        val params = req.optJSONObject("params") ?: JSONObject()
        val started = System.nanoTime()
        return when (method) {
            "initialize" -> {
                val wanted = params.optString("protocolVersion", "")
                val version = if (wanted in SUPPORTED) wanted else SUPPORTED[0]
                console.info("rpc", "initialize", "client ${clientName(params)}, protocol $version")
                slotId?.let { McpTeam.hello(it, clientName(params)) }
                ok(id, JSONObject()
                    .put("protocolVersion", version)
                    .put("capabilities", JSONObject().put("tools", JSONObject().put("listChanged", false)))
                    .put("serverInfo", JSONObject().put("name", "pocketlight").put("title", "PocketLight").put("version", appVersion()))
                    .put("instructions", INSTRUCTIONS))
            }
            "ping" -> { console.info("rpc", "ping"); ok(id, JSONObject()) }
            "tools/list" -> {
                val shown = (if (slotId == null) toolbox.tools else toolbox.tools.filter { McpTeam.listed(slotId, it) }).filter { McpSwitches.on(it.name) }
                console.info("rpc", "tools/list", "${shown.size} tools")
                ok(id, JSONObject().put("tools", JSONArray().also { arr ->
                    for (t in shown) arr.put(
                        JSONObject().put("name", t.name).put("title", t.title).put("description", t.description)
                            .put("inputSchema", JSONObject(t.schema))
                            .put("annotations", JSONObject().put("title", t.title).put("readOnlyHint", t.readOnly))
                    )
                }))
            }
            "tools/call" -> call(id, params, started)
            else -> {
                console.problem("rpc", method, "E_ARGS", "Unknown method \"$method\".", "Use initialize, ping, tools/list or tools/call.")
                Reply(200, error(id, -32601, "Method not found: $method"))
            }
        }
    }

    private fun call(id: Any, params: JSONObject, started: Long): Reply {
        val name = params.optString("name", "")
        val args = params.optJSONObject("arguments") ?: (params.opt("arguments") as? String)?.let { raw -> runCatching { JSONObject(raw) }.getOrNull() } ?: JSONObject()
        val raw = args.toString()
        val shownIn = McpConsole.clip(raw)
        val tool = toolbox.find(name)
        if (tool == null) {
            console.problem("call", name.ifEmpty { "?" }, "E_ARGS", "Unknown tool \"$name\".", "Call tools/list for the tool names.")
            return Reply(200, error(id, -32602, "Unknown tool: $name"))
        }
        val who = slotId ?: "main"
        val key = McpGate.callKey(who, name, raw)
        var job: McpGate.Job? = null
        var worked = false
        return try {
            McpGate.blockedReason(who)?.let { throw McpError("E_BLOCKED", "PocketLight cut this connection: $it", "Wait until the user lets you back. Do not send the same data again.") }
            if (McpGate.crashedBefore(key)) throw McpError("E_NO_ROOM", "This exact call already ran out of memory.", "Do not send it again. Do the job in a smaller way.")
            if (!McpSwitches.on(name)) throw McpError("E_DENIED", "The user switched $name off.", "Ask the user to switch it on in Settings, MCP.")
            if (slotId != null) {
                McpTeam.check(slotId, tool, args)
                args.put("_slot", slotId)
                args.put("agent", McpTeam.agentName(slotId))
            } else {
                args.remove("_slot")
            }
            if (!tool.readOnly && name != "stop_project" && name != "unlock_file") {
                if (McpGate.tooBig(args.toString().length, McpGate.freeMemory())) {
                    throw McpError("E_DEVICE_LIMIT", "This call is too big for the memory of this phone. Nothing was saved.", "Make it smaller. Do not send it again.")
                }
                if (name !in NO_REWRITE) checkRoom(args.optString("project"))
                job = McpGate.begin(name, who) ?: throw McpError("E_BUSY", "Another change is still running.", "Call job_status and wait.")
            }
            val out = tool.run(args)
            worked = true
            val ms = (System.nanoTime() - started) / 1_000_000
            console.add(McpLine(System.currentTimeMillis(), "call", name, true, ms, shownIn, McpConsole.clip(out), change = !tool.readOnly))
            ok(id, result(out, false))
        } catch (e: McpError) {
            if (e.code == "E_DEVICE_LIMIT") McpGate.block(who, e.message ?: "too big")
            val ms = (System.nanoTime() - started) / 1_000_000
            console.add(McpLine(System.currentTimeMillis(), "call", name, false, ms, shownIn, McpConsole.clip(e.message ?: ""), e.code, McpConsole.clip(e.hint), change = !tool.readOnly))
            ok(id, result("${e.code}: ${e.message}\nHint: ${e.hint}", true))
        } catch (e: OutOfMemoryError) {
            val cut = McpGate.crashed(who, key, name)
            runCatching {
                val ms = (System.nanoTime() - started) / 1_000_000
                val note = "out of memory: project ${toolbox.projectSize(args.optString("project")) / 1024} KB, free ${McpGate.freeMemory() / 1_048_576} MB" + if (cut) ", connection cut" else ""
                console.add(McpLine(System.currentTimeMillis(), "call", name, false, ms, shownIn, note, "E_OOM", "Do not send it again.", change = !tool.readOnly))
            }
            ok(id, result(if (cut) "E_DEVICE_LIMIT: this phone ran out of memory twice, so PocketLight cut this connection.\nHint: Wait until the user lets you back."
                else "E_OOM: this phone ran out of memory and the call did not finish.\nHint: Check what is there before you go on. Do not send the same call again.", true))
        } catch (e: Throwable) {
            val ms = (System.nanoTime() - started) / 1_000_000
            val msg = e.toString()
            console.add(McpLine(System.currentTimeMillis(), "call", name, false, ms, shownIn, McpConsole.clip(msg), "E_FAILED", "Copy the console and report it.", change = !tool.readOnly))
            ok(id, result("E_FAILED: the tool failed inside PocketLight ($msg)\nHint: Call read_console for the details.", true))
        } finally {
            job?.let { McpGate.end(it, worked) }
        }
    }

    /** Refuses a change, without cutting the connection, when the project is too big for the memory that is free. */
    private fun checkRoom(project: String) {
        val size = toolbox.projectSize(project)
        if (size <= 0L || McpGate.fits(size, McpGate.freeMemory())) return
        System.gc()
        val free = McpGate.freeMemory()
        if (!McpGate.fits(size, free)) {
            throw McpError("E_NO_ROOM", "Not enough free memory to save this project (project ${size / 1024} KB, free ${free / 1_048_576} MB). Nothing was changed.", "Ask the user to close other apps, or to make the project smaller.")
        }
    }

    private fun clientName(params: JSONObject): String {
        val c = params.optJSONObject("clientInfo") ?: return "unknown"
        return McpConsole.clip(c.optString("name", "unknown") + " " + c.optString("version", ""), 60)
    }

    /**
     * 12.2.0 beta 36: a tool answers with text. A line [[image:image/png;base64,...]] in the text of a successful call becomes an MCP image
     * block after the text (mesh_render uses it), so an AI with eyes gets the picture and one without eyes still has the text.
     */
    private fun result(text: String, isError: Boolean): JSONObject {
        val images = ArrayList<Pair<String, String>>()
        val plain = if (isError) text else IMAGE_TAG.replace(text) { m -> images.add(m.groupValues[1] to m.groupValues[2]); "" }.trim()
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", plain))
        for ((mime, data) in images) content.put(JSONObject().put("type", "image").put("data", data).put("mimeType", mime))
        return JSONObject().put("content", content).put("isError", isError)
    }

    private fun ok(id: Any, result: JSONObject): Reply = Reply(200, JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result).toString())

    private fun error(id: Any, code: Int, message: String): String =
        JSONObject().put("jsonrpc", "2.0").put("id", id).put("error", JSONObject().put("code", code).put("message", message)).toString()

    companion object {
        /** Tools that name a project but do not write it again. */
        private val NO_REWRITE = setOf("lock_file", "play_project", "set_enabled", "request_merge", "request_restore", "workspace_tool_save", "export_apk")

        /** Newest first. The server answers with the client's version when it is in this list, else with the first. */
        val SUPPORTED = listOf("2025-06-18", "2025-03-26", "2024-11-05")
        const val MAX_BATCH = 20
        private val IMAGE_TAG = Regex("""\[\[image:([a-z]+/[a-z0-9.+-]+);base64,([A-Za-z0-9+/=]+)]]""")
        const val INSTRUCTIONS =
            "Your changes go into a workspace copy of the project, not into the installed game: check workspace_status, and when you are done call request_merge. Only the user can merge. " +
            "PocketLight is a low-poly 3D game engine inside the Expressive Keyboard Pro Android app. Projects are plugin zips written in Lua or JavaScript with scene, map and entity files. " +
            "It is read-only unless the user turns Write on: start with pocketlight_status, then list_projects, then list_files, read_file, scene_objects, read_log and check_syntax. " +
            "If a project has notes/progress.md.txt, list_files and pocketlight_status (with project) return it as progress_notes: read it first, and with Write on call save_progress after every milestone (it keeps the old notes in notes/progress_history.md.txt), so the project carries its own memory and the user never has to ask. " +
            "PocketKey mods (the JavaScript mods of the PocketKey editor) have their own tools: list_mods, read_mod and mod_log, then edit_mod, write_mod and run_mod when Write is on. " +
            "Keep scripts small: past about 1500 lines, move one system into its own file and load it with require(\"name\") in Lua or kb.require(\"./name\") in JavaScript. " +
            "For sound effects use make_sfx and edit_sound instead of generating samples in kb code, unless the user asks for that; make_sfx type custom plays a wave you define yourself, and import_sound adds ready-made WAV files that remix_sound can change. " +
            "For voice acting you are the director and the user is the actor: voice_line sends a line with a delivery note, the user records their own voice in the Studio (Voice button), voice_status with wait_seconds tells you when a take is recorded and kept, and sound_info measures it. You cannot hear it, so judge only the numbers. " +
            "When two AIs work on one project, each sends its own \"agent\" name: lock_file holds a file while you write it, and read_file gives a version you send back as if_version with write_file. " +
            "If the user gave you a team slot link, call team_board first: it shows who else works on the project. post_note and read_notes talk to the others, claim_task keeps two AIs off the same job, and a call your slot may not make answers E_DENIED. " +
            "PocketLight uses Jolt Physics (kb.physics) for rigid bodies and characters, +Y is up and the world is right-handed, so do not write your own physics. " +
            "If you are not sure how something works, call read_docs before you guess: it reads the plugin API (plugins), the rendering wiki (rendering) and the file formats (pocketlight) one section at a time, and needs no Write switch. " +
            "play_project can run a project with no Studio open when the user switched on Play in the background on the MCP page. " +
            "You cannot see the screen, so when a game may be slow call read_perf: it names the bottleneck (GPU, scene preparation, draw calls or the script) from what the phone recorded, perf_objects names the objects that cost the most, and mark_perf cuts the recording into runs. " +
            "To see the game call game_screenshot (now true, or play_project with capture); to see an animation call mesh_render with a clip and frames, or mesh_read with times. To find your way in a big script call file_outline, then read_file with from_char, and search_files with offset to page. " +
            "You can also make keyboard themes: theme_docs, then list_themes, read_theme, write_theme, edit_theme and apply_theme (writing needs Write). " +
            "When a call fails the answer has an E_ code and a hint; read_console shows the server's own log."
    }
}
