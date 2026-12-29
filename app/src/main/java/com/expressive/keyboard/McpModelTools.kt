package com.expressive.keyboard

import org.json.JSONObject

/*
 * 12.2.0 beta 4, PocketLight Phase 6.1: MCP tools for model files.
 *
 *  - model_info reads the models of a project with the engine's own loader (ModelInspector) and says what is in them. It changes nothing.
 *  - import_model adds model files to a project's models/ folder (ModelImport), the same way the Import model button of the Files tab does.
 *    It needs the Write switch, keeps the old project for undo, and can run as a dry run that shows the report and saves nothing.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object McpModels {
    /** Models shown by one model_info call without a path. */
    const val MAX_SHOWN = 8

    /** Files in one import_model call. */
    const val MAX_FILES = 12

    private fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    private fun project(w: StudioWriter, a: JSONObject): Pair<String, String> {
        val id = a.optString("project")
        if (id.isBlank()) bad("Missing argument \"project\".", "Add \"project\" (a string). Call list_projects for the ids.")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids. Built-in plugins cannot be read this way.")
        return id to stored
    }

    fun modelInfo(w: StudioWriter, a: JSONObject): String {
        val (_, stored) = project(w, a)
        val entries = PluginPackage.list(stored)
        val models = entries.filter { ModelInspector.format(it.path) != null }
        val wanted = a.optString("path")
        val targets = if (wanted.isNotBlank()) {
            models.filter { it.path == wanted }.ifEmpty { throw McpError("E_NOT_FOUND", "No model file \"$wanted\" in this project.", "Use list_files. A model is a .glb, .gltf or .obj file.") }
        } else {
            models
        }
        if (targets.isEmpty()) return "This project has no model files (.glb, .gltf or .obj). Add one with import_model or the Import model button of the Files tab."
        val out = ArrayList<String>()
        for (e in targets.take(MAX_SHOWN)) {
            val bytes = if (e.big) null else PluginPackage.bytes(stored, e.path)
            if (bytes == null) {
                out += "${e.path}: kept on disk as a big file, so it cannot be read here."
                continue
            }
            out += ModelInspector.inspect(e.path, bytes) { PluginPackage.bytes(stored, it) }.lines().joinToString("\n")
        }
        if (targets.size > MAX_SHOWN) out += "${targets.size - MAX_SHOWN} more models are not shown. Send path to look at one."
        return out.joinToString("\n\n")
    }

    fun importModel(w: StudioWriter, a: JSONObject): String {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
        val dry = a.optBoolean("dry_run", false)
        return synchronized(w) {
            val (id, stored) = project(w, a)
            val list = a.optJSONArray("files") ?: bad("Missing argument \"files\".", "Send a list of { name, base64 } or { name, text } objects.")
            if (list.length() < 1 || list.length() > MAX_FILES) bad("Send 1 to $MAX_FILES files (got ${list.length()}).", "Split a bigger model over several calls, or use the Import model button of the Files tab.")
            val picked = ArrayList<ModelImport.Picked>()
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: bad("File ${i + 1} is not an object.", "Send { \"name\": \"fox.glb\", \"base64\": \"...\" }.")
                val name = o.optString("name")
                if (name.isBlank()) bad("File ${i + 1} has no name.", "Send \"name\", for example \"fox.glb\".")
                val b64 = o.optString("base64")
                val text = o.optString("text")
                val bytes = when {
                    b64.isNotEmpty() -> try {
                        java.util.Base64.getMimeDecoder().decode(b64.substringAfter("base64,", b64))
                    } catch (e: IllegalArgumentException) {
                        bad("File \"$name\": base64 is not valid.", "Send the bytes as standard base64, or send \"text\" for a .obj, .mtl or .gltf.")
                    }
                    text.isNotEmpty() -> text.toByteArray(Charsets.UTF_8)
                    else -> bad("File \"$name\" has neither \"base64\" nor \"text\".", "Send one of them.")
                }
                picked += ModelImport.Picked(name, bytes)
            }
            val existing = PluginPackage.list(stored).map { it.path }.toSet()
            val plan = ModelImport.plan(picked, existing) { PluginPackage.bytes(stored, it) }
            val report = StringBuilder()
            for (r in plan.refused) report.append("Refused: ").append(r).append('\n')
            for (f in plan.files) report.append(f.path).append(" (").append(ModelReport.sizeText(f.bytes.size)).append(if (f.replaces) ", replaces the file that is there" else "").append(")\n")
            for (r in plan.reports) report.append('\n').append(r.lines().joinToString("\n")).append('\n')
            if (plan.files.isEmpty()) bad("Nothing to import. " + plan.refused.joinToString(" "), "Send a .glb, .gltf, .obj, .mtl, .bin, .png, .jpg or .webp file.")
            if (dry) return@synchronized "Dry run, nothing was saved.\n$report".trimEnd()
            val most = McpGate.triangleLimit()
            plan.reports.firstOrNull { it.triangles > most }?.let {
                throw McpError("E_DEVICE_LIMIT", "Import stopped: " + it.path + " has " + it.triangles + " triangles and this phone takes at most " + most + ". Nothing was saved.", "Make it smaller. Do not send the same file again.")
            }
            val broken = plan.reports.filter { it.error != null }
            if (broken.isNotEmpty()) bad("Not imported: " + broken.joinToString(" ") { "${it.path} could not be read (${it.error})." }, "Fix the model or send dry_run: true to see the report. Nothing was saved.")
            val credit = ModelImport.Credit(a.optString("license"), a.optString("author"), a.optString("source"))
            val saved = try {
                ModelImport.apply(stored, plan, credit)
            } catch (e: IllegalArgumentException) {
                bad("Not imported: ${e.message}", "Nothing was saved.")
            }
            w.save(id, stored, saved)
            "Imported ${plan.files.size} file${if (plan.files.size == 1) "" else "s"} into $id. The undo tool brings back the previous version.\n$report".trimEnd()
        }
    }

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "model_info", "Look at the models of a project",
            "Reads the model files of a project (.glb, .gltf, .obj) with the engine's own loader and reports triangles, vertices, parts, materials, bones, clips, pictures, the size in units and warnings for a cheap phone. Without path it reports up to $MAX_SHOWN models.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"One model file, for example models/fox.glb."}},"required":["project"]}""",
            "Call it after import_model, or before you place a model in a scene, to learn its size and its cost. A model made in centimetres comes out far too big: " +
                "the report says so and names the fix (scale or fit in the models option). A .gltf is checked for its .bin and pictures, and the answer lists what is missing. " +
                "The limits behind the warnings are rules of thumb for a Redmi 9C, not measurements: the Cost panel of the Scene tab shows what a model really costs. It changes nothing and needs no Write switch.",
            readOnly = true
        ) { a -> modelInfo(w, a) },
        McpTool(
            "import_model", "Import a model into a project",
            "Adds model files to the models/ folder of a project: a .glb, or a .gltf with its .bin and pictures, or a .obj with its .mtl and pictures. Reads each model first with the engine's own loader and refuses one it cannot read. Names are made safe and the references inside the files are changed to match. With license, author and source it also writes models/<name>.license.json. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"files":{"type":"array","items":{"type":"object","properties":{"name":{"type":"string"},"base64":{"type":"string"},"text":{"type":"string"}},"required":["name"]}},"license":{"type":"string"},"author":{"type":"string"},"source":{"type":"string"},"dry_run":{"type":"boolean"}},"required":["project","files"]}""",
            "Send each file as base64 (a binary file) or as text (a .obj, .mtl or .gltf). One call carries about 700 KB of files, because the request body is limited to 1 MB and base64 adds a third; " +
                "a bigger model goes in with the Import model button of the Files tab (up to ${PluginPackage.IMPORT_LIMIT / 1048576} MB a file). Send all files of one model in the same call, so the .gltf finds its .bin and pictures. " +
                "Send dry_run: true to get the report without saving anything. A file that is already there is replaced, and undo brings the old project back. " +
                "Ask the user for the licence of a model you did not make: a model without a stated licence should stay out of a project that is shared. Use model_info afterwards to check the size.",
            readOnly = false
        ) { a -> importModel(w, a) }
    )
}
