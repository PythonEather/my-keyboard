package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject

/*
 * 12.2.0 beta 32, PocketLight Model editor: the MCP tools for the meshes the editor makes.
 *
 *  - mesh_info reads the editable meshes of a project (models/<name>.mesh.json, written by the Mesh button of the Studio) and says what is
 *    in them (MeshInfo), parts included. It changes nothing.
 *  - mesh_view (beta 33) draws a text picture of a mesh seen from the front, back, left, right, top or at an angle (MeshViews.render), so an
 *    AI that cannot see the screen can check the shape. It changes nothing.
 *  - mesh_edit (beta 32) builds and changes a mesh with a list of steps: add a shape of a size at a place, pick faces, move, scale, rotate,
 *    mirror, array, extrude, paint, delete, and make parts with pivots. It writes models/<name>.mesh.json and the .glb beside it, like Save
 *    in the editor, needs the Write switch and keeps the old project for undo. An AI can build a whole model from a list of boxes.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object McpMeshes {
    /** Meshes shown by one mesh_info call without a path. */
    const val MAX_SHOWN = 8

    /** Steps one mesh_edit call may carry. */
    const val MAX_OPS = 200

    private fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    fun meshInfo(w: StudioWriter, a: JSONObject): String {
        val id = a.optString("project")
        if (id.isBlank()) throw McpError("E_ARGS", "Missing argument \"project\".", "Add \"project\" (a string). Call list_projects for the ids.")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids. Built-in plugins cannot be read this way.")
        val entries = PluginPackage.list(stored)
        val meshes = entries.filter { MeshJson.isMeshPath(it.path) }
        val wanted = a.optString("path")
        val targets = if (wanted.isNotBlank()) {
            meshes.filter { it.path == wanted }.ifEmpty { throw McpError("E_NOT_FOUND", "No mesh file \"$wanted\" in this project.", "Use list_files. A mesh file is models/<name>.mesh.json, made by the Mesh button of the Studio or by mesh_edit.") }
        } else {
            meshes
        }
        if (targets.isEmpty()) return "This project has no editable meshes (models/<name>.mesh.json). Make one with the Mesh button of the Studio toolbar or with mesh_edit, then call mesh_info again."
        val out = ArrayList<String>()
        for (e in targets.take(MAX_SHOWN)) {
            val text = if (e.big) null else PluginPackage.read(stored, e.path)
            if (text == null) {
                out += "${e.path}: kept on disk as a big file, so it cannot be read here."
                continue
            }
            val mesh = try {
                MeshJson.read(text)
            } catch (ex: IllegalArgumentException) {
                out += "${e.path}: could not be read (${ex.message})"
                continue
            }
            val glb = entries.firstOrNull { it.path == MeshJson.glbPath(e.path) }?.bytes
            out += MeshInfo.lines(e.path, mesh, glb).joinToString("\n")
        }
        if (targets.size > MAX_SHOWN) out += "${targets.size - MAX_SHOWN} more meshes are not shown. Send path to look at one."
        return out.joinToString("\n\n")
    }

    // ------------------------------------------------------------------------------------------------ mesh_edit

    private fun finite(v: Any?): Double? = (v as? Number)?.toDouble()?.takeIf { it.isFinite() }

    /** [key] of [o] as three numbers (or one number used three times when [single]); [def] when it is not there. */
    private fun vec(o: JSONObject, key: String, label: String, def: FloatArray?, single: Boolean = false): FloatArray {
        if (!o.has(key) || o.isNull(key)) return def ?: bad("$label needs \"$key\".", "Send \"$key\" as [x, y, z].")
        val v = o.opt(key)
        if (single) finite(v)?.let { return floatArrayOf(it.toFloat(), it.toFloat(), it.toFloat()) }
        val l = v as? JSONArray
        if (l == null || l.length() != 3) bad("$label: \"$key\" must be [x, y, z]${if (single) " or one number" else ""}.", "For example \"$key\": [0, 1, 0].")
        return FloatArray(3) { finite(l.opt(it))?.toFloat() ?: bad("$label: \"$key\" must hold numbers.", "For example \"$key\": [0, 1, 0].") }
    }

    private fun num(o: JSONObject, key: String, label: String, def: Float?): Float {
        if (!o.has(key) || o.isNull(key)) return def ?: bad("$label needs \"$key\".", "Send \"$key\" as a number.")
        return finite(o.opt(key))?.toFloat() ?: bad("$label: \"$key\" must be a number.", "For example \"$key\": 0.5.")
    }

    private fun colorOf(o: JSONObject, label: String, def: Int?): Int {
        if (!o.has("color") || o.isNull("color")) return def ?: bad("$label needs \"color\".", "Send \"color\" like \"#5E8C45\".")
        return MeshJson.parseColor(o.opt("color")?.toString().orEmpty()) ?: bad("$label: \"color\" must look like #RRGGBB.", "For example \"#5E8C45\".")
    }

    private fun partOf(m: EditMesh, name: String, label: String): Int =
        m.partNumber(name).also { if (it < 0) bad("$label: there is no part called \"$name\".", "The parts are: ${m.parts.joinToString(", ") { p -> p.name }}. Make one with the part step.") }

    /** What [applyOps] gives back: the new state and the colour the last add used. */
    class Result(val state: MeshState, val steps: Int)

    /** Runs the steps in [ops] on [start], in order. An error names the step (1 is the first). Nothing is changed in place. */
    fun applyOps(start: MeshState, ops: JSONArray): Result {
        var st = start
        var lastColor = 0xCCCCCC
        for (i in 0 until ops.length()) {
            val o = ops.optJSONObject(i) ?: bad("Step ${i + 1} is not an object.", "Send { \"op\": \"add\", \"shape\": \"box\" }.")
            val kind = o.optString("op")
            val label = "Step ${i + 1} ($kind)"
            try {
                st = when (kind) {
                    "add" -> {
                        val shape = o.optString("shape")
                        if (shape !in MeshPrims.KINDS) bad("$label: \"shape\" must be box, cylinder, wedge or plane (got \"$shape\").", "A box is 1 unit big; send size to make it bigger or flatter.")
                        val color = colorOf(o, label, lastColor)
                        lastColor = color
                        val size = vec(o, "size", label, floatArrayOf(1f, 1f, 1f), single = true)
                        val part = if (o.has("part") && !o.isNull("part")) partOf(st.mesh, o.optString("part"), label) else 0
                        MeshOps.add(st, MeshPrims.place(shape, color, size, vec(o, "rotate", label, floatArrayOf(0f, 0f, 0f)), vec(o, "at", label, floatArrayOf(0f, 0f, 0f)), part), part)
                    }
                    "select" -> when {
                        o.optBoolean("all", false) -> MeshOps.selectAll(st)
                        o.optBoolean("none", false) -> MeshOps.selectNone(st)
                        o.optBoolean("piece", false) -> MeshOps.piece(st)
                        o.has("part") -> MeshOps.selectPart(st, partOf(st.mesh, o.optString("part"), label))
                        o.has("faces") -> {
                            val l = o.optJSONArray("faces") ?: bad("$label: \"faces\" must be a list of face numbers.", "For example \"faces\": [0, 1, 4].")
                            val set = HashSet<Int>()
                            for (k in 0 until l.length()) {
                                val n = finite(l.opt(k))
                                if (n == null || n != Math.floor(n) || n < 0 || n >= st.mesh.faces.size) bad("$label: face ${l.opt(k)} does not exist (the mesh has ${st.mesh.faces.size} faces, numbered from 0).", "Call mesh_info to see the size of the mesh.")
                                set.add(n.toInt())
                            }
                            MeshState(st.mesh, set)
                        }
                        else -> bad("$label needs one of: all, none, piece, part or faces.", "For example { \"op\": \"select\", \"part\": \"turret\" }.")
                    }
                    "move" -> vec(o, "by", label, null).let { MeshOps.move(st, it[0], it[1], it[2]) }
                    "scale" -> vec(o, "by", label, null, single = true).let { f ->
                        if (f.any { it <= 0f }) bad("$label: every number in \"by\" must be more than 0.", "A negative scale would turn the faces inside out; use the mirror step for a mirror image.")
                        MeshOps.scale(st, f[0], f[1], f[2])
                    }
                    "rotate" -> {
                        val d = vec(o, "degrees", label, null)
                        val about = if (o.has("about") && !o.isNull("about")) vec(o, "about", label, null) else null
                        MeshOps.rotate(st, d[0], d[1], d[2], about)
                    }
                    "extrude" -> MeshOps.extrude(st, num(o, "dist", label, null))
                    "inset" -> {
                        val wd = num(o, "width", label, null)
                        if (wd <= 0f) bad("$label: \"width\" must be more than 0.", "For example \"width\": 0.05.")
                        MeshOps.inset(st, wd, num(o, "depth", label, 0f))
                    }
                    "paint" -> MeshOps.paint(st, colorOf(o, label, null))
                    "delete" -> MeshOps.delete(st)
                    "mirror" -> {
                        val axis = when (o.optString("axis").lowercase()) { "x" -> 0; "y" -> 1; "z" -> 2; else -> bad("$label: \"axis\" must be x, y or z.", "The picked faces are copied through the plane where that axis is \"at\" (default 0).") }
                        MeshOps.mirror(st, axis, num(o, "at", label, 0f))
                    }
                    "array" -> {
                        val count = num(o, "count", label, null)
                        if (count != Math.floor(count.toDouble()).toFloat() || count < 2 || count > MeshOps.MAX_ARRAY) bad("$label: \"count\" must be a whole number from 2 to ${MeshOps.MAX_ARRAY}.", "count 8 gives the picked faces and 7 copies.")
                        val off = vec(o, "offset", label, null)
                        MeshOps.array(st, count.toInt(), off[0], off[1], off[2])
                    }
                    "part" -> {
                        val name = o.optString("name")
                        if (name.isBlank()) bad("$label needs \"name\".", "For example { \"op\": \"part\", \"name\": \"turret\", \"pivot\": \"bottom\", \"parent\": \"body\" }.")
                        val clean = MeshOps.cleanPartName(name)
                        val existing = st.mesh.partNumber(clean)
                        var next = if (existing < 0) MeshOps.addPart(st, clean) else MeshOps.moveToPart(st, existing)
                        val idx = next.mesh.partNumber(clean)
                        if (o.has("pivot") && !o.isNull("pivot")) {
                            val pv = o.opt("pivot")
                            val xyz = if (pv is String) MeshOps.pivotSpot(next.mesh, idx, pv) else vec(o, "pivot", label, null)
                            next = MeshOps.setPivot(next, idx, xyz[0], xyz[1], xyz[2])
                        }
                        if (o.has("parent")) {
                            val par = if (o.isNull("parent")) "" else o.optString("parent")
                            next = MeshOps.setParent(next, idx, if (par.isBlank()) -1 else partOf(next.mesh, par, label))
                        }
                        next
                    }
                    else -> bad("Step ${i + 1}: \"op\" must be add, select, move, scale, rotate, extrude, inset, paint, delete, mirror, array or part (got \"$kind\").", "Send { \"op\": \"add\", \"shape\": \"box\" }.")
                }
            } catch (e: IllegalArgumentException) {
                bad("$label: ${e.message}", "Nothing was saved. Fix the step and send the list again.")
            }
        }
        return Result(st, ops.length())
    }

    private fun meshEdit(w: StudioWriter, a: JSONObject): String {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
        return synchronized(w) {
            val id = a.optString("project")
            if (id.isBlank()) bad("Missing argument \"project\".", "Add \"project\" (a string). Call list_projects for the ids.")
            val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids. Built-in plugins cannot be read this way.")
            val rawPath = a.optString("path")
            if (rawPath.isBlank()) bad("Missing argument \"path\".", "Send the mesh file, for example models/tank.mesh.json. It is made when it is not there yet.")
            val path = PluginPackage.cleanPath(rawPath) ?: bad("\"$rawPath\" is not a valid file name.", "Use letters, digits, _ . - and / only, for example models/tank.mesh.json.")
            if (!MeshJson.isMeshPath(path) || path.removePrefix("models/").removeSuffix(MeshJson.SUFFIX).contains('/')) bad("\"path\" must look like models/<name>.mesh.json (got \"$path\").", "For example models/tank.mesh.json.")
            val ops = a.optJSONArray("ops") ?: bad("Missing argument \"ops\".", "Send a list, for example [{\"op\":\"add\",\"shape\":\"box\",\"size\":[2,0.5,3],\"color\":\"#5E8C45\"}].")
            if (ops.length() < 1 || ops.length() > MAX_OPS) bad("Send 1 to $MAX_OPS steps (got ${ops.length()}).", "Split the work over several calls; the mesh in the file is the start of the next call.")

            val entries = PluginPackage.list(stored).map { it.path }.toSet()
            val glbPath = MeshJson.glbPath(path)
            if (glbPath in entries && path !in entries) bad("$glbPath is already in the project and was not made by the mesh editor.", "Pick another name, for example models/${MeshJson.safeStem(path.removePrefix("models/").removeSuffix(MeshJson.SUFFIX))}2.mesh.json.")
            val fresh = a.optBoolean("fresh", false)
            val existed = path in entries && !fresh
            val start = if (existed) {
                val text = PluginPackage.read(stored, path) ?: throw McpError("E_FAILED", "$path could not be read.", "It may be a big file kept on disk. Send fresh: true to start a new mesh in its place.")
                val mesh = try { MeshJson.read(text) } catch (e: IllegalArgumentException) { bad("$path cannot be used: ${e.message}", "Fix the file or send fresh: true to start a new mesh in its place.") }
                MeshState(mesh, emptySet())
            } else {
                MeshState.EMPTY
            }
            val result = applyOps(start, ops)
            val mesh = result.state.mesh
            if (mesh.isEmpty()) bad("The mesh has no faces after these steps, so there is nothing to save.", "Start with an add step.")
            val stem = path.removePrefix("models/").removeSuffix(MeshJson.SUFFIX)
            val glb = try { MeshGlb.write(mesh, stem) } catch (e: IllegalArgumentException) { bad("Not saved: ${e.message}", "Nothing was changed.") }
            val saved = try {
                val s1 = PluginPackage.putBytes(stored, path, MeshJson.write(mesh, stem).toByteArray(Charsets.UTF_8), replace = true)
                PluginPackage.putBytes(s1, glbPath, glb, replace = true)
            } catch (e: IllegalArgumentException) {
                bad("Not saved: ${e.message}", "Nothing was changed.")
            }
            w.save(id, stored, saved)
            val b = mesh.bounds()
            "${if (existed) "Changed" else "Made"} $path after ${result.steps} step${if (result.steps == 1) "" else "s"}: ${mesh.faces.size} faces, ${mesh.triangleCount} triangles, ${mesh.vertexCount} points" +
                (if (mesh.hasDefaultParts()) "" else ", ${mesh.parts.size} parts (${mesh.parts.joinToString(", ") { it.name }})") +
                String.format(java.util.Locale.US, ". Size %.2f x %.2f x %.2f units.", b[3] - b[0], b[4] - b[1], b[5] - b[2]) +
                " Saved $glbPath (${ModelReport.sizeText(glb.size)}). Put it in a scene with add_object, or look at it with mesh_info and model_info. Undo brings the old project back." +
                (if (result.state.sel.isEmpty()) "" else " ${result.state.sel.size} faces were picked at the end.") +
                (if (mesh.triangleCount > ModelInspector.TRIANGLES_BIG) " Warning: ${mesh.triangleCount} triangles is a lot for a Redmi 9C (rule of thumb, not a measurement)." else "")
        }
    }

    // ------------------------------------------------------------------------------------------------ mesh_view

    private fun meshView(w: StudioWriter, a: JSONObject): String {
        val id = a.optString("project")
        if (id.isBlank()) bad("Missing argument \"project\".", "Add \"project\" (a string). Call list_projects for the ids.")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids. Built-in plugins cannot be read this way.")
        val path = a.optString("path")
        if (path.isBlank()) bad("Missing argument \"path\".", "Send the mesh file, for example models/tank.mesh.json. Call mesh_info to list the meshes.")
        val entry = PluginPackage.list(stored).firstOrNull { it.path == path && MeshJson.isMeshPath(it.path) }
            ?: throw McpError("E_NOT_FOUND", "No mesh file \"$path\" in this project.", "Call mesh_info to list the meshes (models/<name>.mesh.json), or make one with mesh_edit.")
        val viewName = a.optString("view").ifBlank { "front" }
        val preset = MeshViews.find(viewName) ?: bad("\"view\" must be one of ${MeshViews.NAMES.joinToString(", ")} (got \"$viewName\").", "For example \"view\": \"front\".")
        val cols = if (a.has("width") && !a.isNull("width")) {
            val n = finite(a.opt("width"))
            if (n == null || n != Math.floor(n) || n < MeshViews.MIN_COLS || n > MeshViews.MAX_COLS) bad("\"width\" must be a whole number from ${MeshViews.MIN_COLS} to ${MeshViews.MAX_COLS}.", "For example \"width\": 72.")
            n.toInt()
        } else {
            MeshViews.DEFAULT_COLS
        }
        val mode = a.optString("mode").ifBlank { "shade" }.lowercase()
        if (mode != "shade" && mode != "parts" && mode != "lit") bad("\"mode\" must be shade, parts or lit (got \"$mode\").", "shade shows light and dark, parts shows the letter of each part, lit draws it with the engine's own lights.")
        val light = a.optString("light").ifBlank { MeshLit.SUN }.lowercase()
        if (light != MeshLit.SUN && light != MeshLit.CAMERA) bad("\"light\" must be sun or camera (got \"$light\").", "light only matters with mode lit: sun is a fixed sun in the world, camera lights from the side of the eye.")
        val text = if (entry.big) null else PluginPackage.read(stored, entry.path)
        if (text == null) throw McpError("E_FAILED", "$path is kept on disk as a big file, so it cannot be read here.", "Make the mesh again with mesh_edit (fresh: true).")
        val mesh = try { MeshJson.read(text) } catch (e: IllegalArgumentException) { throw McpError("E_FAILED", "$path could not be read (${e.message}).", "Fix the file or make it again with mesh_edit (fresh: true).") }
        if (mode == "lit") return MeshLit.text(MeshLit.Cache(), mesh, preset, cols, light, path)
        return MeshViews.render(mesh, preset, cols, mode == "parts", path)
    }

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "mesh_info", "Look at the editable meshes of a project",
            "Reads the editable meshes of a project (models/<name>.mesh.json, made by the Mesh button of the Studio or by mesh_edit) and reports faces, triangles, points, colours, parts, the size in units, whether the .glb beside it is saved, and warnings. Without path it reports up to $MAX_SHOWN meshes.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"One mesh file, for example models/tank.mesh.json."}},"required":["project"]}""",
            "Call it to see what a model made in the mesh editor holds before you put it in a scene. The .glb that a game loads is made from the mesh file when the user saves in the editor or when mesh_edit runs; call model_info on that .glb for the engine's own report (parts, materials, size). " +
                "A mesh file that cannot be read is listed with the reason. It changes nothing and needs no Write switch. To change a mesh, call mesh_edit.",
            readOnly = true
        ) { a -> meshInfo(w, a) },
        McpTool(
            "mesh_edit", "Build or change a mesh with a list of steps",
            "Builds or changes an editable mesh (models/<name>.mesh.json) with a list of steps and saves it with the .glb beside it, like Save in the mesh editor: add a shape of a size at a place, pick faces, move, scale, rotate, mirror, array, extrude, inset, paint, delete, and make parts with pivots. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"The mesh file, for example models/tank.mesh.json. It is made when it is not there yet."},"ops":{"type":"array","maxItems":$MAX_OPS,"items":{"type":"object","properties":{"op":{"type":"string","enum":["add","select","move","scale","rotate","extrude","inset","paint","delete","mirror","array","part"]}},"required":["op"]}},"fresh":{"type":"boolean","description":"Start a new mesh even when the file exists (undo brings the old one back)."}},"required":["project","path","ops"]}""",
            "path is models/<name>.mesh.json. If it exists the steps change it; if not, a new mesh starts empty. fresh: true starts a new mesh in place of an existing one. ops is a list of up to $MAX_OPS steps, run in order; if one fails nothing is saved and the error names the step (1 is the first). " +
                "Every step has op and works on the picked faces; a new shape is picked at once. Units are the model's own units (the editor's grid is 1 unit). " +
                "Steps: add { shape: box|cylinder|wedge|plane, size: [x, y, z] or one number (default 1; a box is 1 unit big), at: [x, y, z], rotate: [x, y, z] degrees, color: \"#RRGGBB\" (default: the colour of the last add, else grey), part: name of an existing part }; " +
                "select { all: true } or { none: true } or { piece: true } (the whole shape that holds the picked faces) or { part: name } or { faces: [numbers] }; " +
                "move { by: [x, y, z] }; scale { by: [x, y, z] or one number }, round the middle of the picked faces; rotate { degrees: [x, y, z], about: [x, y, z] (optional, default the middle of the picked faces) }, turning round x first, then y, then z; " +
                "extrude { dist } along the face, negative goes in; " +
                "inset { width, depth } makes a smaller copy of each picked face inside it, width units from the edges, joined to the old edges by slanted faces, then moves the copy depth along the face (more than 0 is a raised panel, less than 0 a sunk one, default 0) and picks the copies; " +
                "paint { color }; delete; " +
                "mirror { axis: x|y|z, at: number (default 0) } copies the picked faces to the other side of that plane, as a mirror image that is picked afterwards; " +
                "array { count: 2 to ${MeshOps.MAX_ARRAY}, offset: [x, y, z] } makes count - 1 more copies of the picked faces, each one offset further, and picks all of them; " +
                "part { name, pivot: \"middle\" | \"bottom\" | \"origin\" | [x, y, z], parent: part name or \"\" for none } puts the picked faces into the part (made when it is new; the pivot of a new part is the middle of its faces unless you send one). " +
                "A model always has the part body. The .glb has one node for each part: a part turns round its pivot and its parent part carries it, so a turret on a hull is { op: \"part\", name: \"turret\", pivot: \"bottom\", parent: \"body\" }. " +
                "Example, a tank: [{\"op\":\"add\",\"shape\":\"box\",\"size\":[2,0.5,3.4],\"at\":[0,0.6,0],\"color\":\"#5E8C45\"},{\"op\":\"add\",\"shape\":\"box\",\"size\":[1.2,0.4,1.4],\"at\":[0,1.05,0]},{\"op\":\"part\",\"name\":\"turret\",\"pivot\":\"bottom\",\"parent\":\"body\"},{\"op\":\"add\",\"shape\":\"cylinder\",\"size\":[0.12,1.6,0.12],\"at\":[0,1.1,1.4],\"rotate\":[90,0,0],\"color\":\"#3F5F2F\"},{\"op\":\"part\",\"name\":\"gun\",\"pivot\":[0,1.1,0.6],\"parent\":\"turret\"}]. " +
                "The answer says how many faces and parts the mesh has. Look at it with mesh_info and model_info, and put it in a scene with add_object. The file mesh_edit writes can be opened in the mesh editor on the phone. A .glb that the mesh editor did not make is never replaced.",
            readOnly = false
        ) { a -> meshEdit(w, a) },
        McpTool(
            "mesh_view", "Draw a text picture of a mesh",
            "Draws a text picture of an editable mesh (models/<name>.mesh.json) seen from the front, back, left, right, top or at an angle, so you can check the shape of what you built without seeing the screen. Each character is one small patch of the model: its brightness shows how the face is lit, or with mode parts it is the letter of the part, or with mode lit the brightness the engine's own renderer gives it under a sun. It changes nothing.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"The mesh file, for example models/tank.mesh.json."},"view":{"type":"string","enum":["front","back","left","right","top","iso"],"description":"Where the camera is. Default front."},"width":{"type":"integer","minimum":20,"maximum":120,"description":"How many characters wide the picture is. Default 72."},"mode":{"type":"string","enum":["shade","parts","lit"],"description":"shade (default) shows light and dark; parts shows the letter of each part; lit draws the model with the engine's own loader, lights and renderer, as the lit view of the editor does."},"light":{"type":"string","enum":["sun","camera"],"description":"Only with mode lit. sun (default) is a fixed sun in the world; camera lights from the side of the eye."}},"required":["project","path"]}""",
            "Call it after mesh_edit to look at the result. The views are flat, without perspective: front looks along -z with x to the right and y up; back looks along +z; right is seen from +x (z runs to the left); left is seen from -x (z runs to the right); top is seen from above (x to the right, and the front of the model, +z, at the bottom); iso is seen from the front, the right side and above. A character is twice as tall as it is wide, so the picture keeps its proportions; the first line gives the size of the model in units and how much one character covers. Faces that look away from the camera are not drawn (as in the editor), so a face turned inside out shows as a hole. The picture is at most 60 rows tall and 120 characters wide. With mode parts each character is the letter of its part, and the last line says which letter is which part, which is the way to check where a turret or a wheel is. With mode lit the picture is drawn with the engine's own model loader, lights and renderer, the same ones as the Lit button of the editor, but with every colour white, so a character shows only the light. It is the CPU renderer of the Studio's quick preview, not the GL one of the keyboard, so it has no shadows, pictures or shaders. Light sun (default) is a fixed sun in the world, so a face has the same shade from every view; light camera lights from the side of the eye, so the faces that look at you are bright. A mesh that has no faces, or that the engine cannot read back, gets one line that says so. It changes nothing and needs no Write switch. Example: {\"project\":\"my.tank\",\"path\":\"models/tank.mesh.json\",\"view\":\"top\",\"mode\":\"parts\"}.",
            readOnly = true
        ) { a -> meshView(w, a) }
    )
}
