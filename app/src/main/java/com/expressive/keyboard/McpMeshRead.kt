package com.expressive.keyboard

import org.json.JSONObject

/*
 * 12.2.0 beta 36, PocketLight Model editor: the MCP tools mesh_read and mesh_render.
 *
 *  - mesh_read answers with numbers for an AI that cannot see pictures: the size, every part with its box, the checks (floating parts,
 *    parts buried in each other, inside-out parts, left against right) and what each part covers in the flat views, then the letter
 *    picture of each view. It changes nothing.
 *  - mesh_render draws the model lit by the engine and answers with the picture as a PNG next to the same numbers, so an AI with eyes
 *    sees it and an AI without eyes still reads it. It changes nothing.
 *
 * A tool answers with text; the picture goes in as a line [[image:image/png;base64,...]] that McpDispatcher turns into an MCP image block.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object McpMeshRead {
    private fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    private fun finite(v: Any?): Double? = (v as? Number)?.toDouble()?.takeIf { it.isFinite() }

    /** The mesh of the call (in the pose of a clip when asked) and its path. */
    private fun load(w: StudioWriter, a: JSONObject): Pair<String, EditMesh> {
        val id = a.optString("project")
        if (id.isBlank()) bad("Missing argument \"project\".", "Add \"project\" (a string). Call list_projects for the ids.")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids. Built-in plugins cannot be read this way.")
        val path = a.optString("path")
        if (path.isBlank()) bad("Missing argument \"path\".", "Send the mesh file, for example models/tank.mesh.json. Call mesh_info to list the meshes.")
        val entry = PluginPackage.list(stored).firstOrNull { it.path == path && MeshJson.isMeshPath(it.path) }
            ?: throw McpError("E_NOT_FOUND", "No mesh file \"$path\" in this project.", "Call mesh_info to list the meshes (models/<name>.mesh.json), or make one with mesh_edit.")
        val text = (if (entry.big) null else PluginPackage.read(stored, entry.path))
            ?: throw McpError("E_FAILED", "$path is kept on disk as a big file, so it cannot be read here.", "Make the mesh again with mesh_edit (fresh: true).")
        val plain = try { MeshJson.read(text) } catch (e: IllegalArgumentException) { throw McpError("E_FAILED", "$path could not be read (${e.message}).", "Fix the file or make it again with mesh_edit (fresh: true).") }
        val extras = try { MeshExtras.readFrom(stored, path, text) } catch (e: IllegalArgumentException) { MeshExtras.NONE }
        // 12.2.0 beta 38: the report and the pictures show the part with its modifiers applied
        val mesh = try { MeshMods.bake(plain) } catch (e: IllegalArgumentException) { plain }
        val clipName = a.optString("clip")
        if (clipName.isBlank()) return path to mesh
        val clips = try { MeshAnim.readClips(text) } catch (e: IllegalArgumentException) { throw McpError("E_FAILED", "The clips of $path could not be read (${e.message}).", "Fix the file or make it again with mesh_edit (fresh: true).") }
        val clip = clips.firstOrNull { it.name.equals(clipName, ignoreCase = true) } ?: throw McpError("E_NOT_FOUND", "No clip \"$clipName\" in $path.", "Call mesh_info to list the clips of the mesh.")
        val at = if (a.has("time") && !a.isNull("time")) (finite(a.opt("time"))?.toFloat() ?: bad("\"time\" must be a number of seconds.", "For example \"time\": 0.5.")) else 0f
        val rig = extras.activeRig
        return path to (if (rig != null) rig.pose(mesh, clip, MeshAnim.wrap(clip, at), rig.weights(mesh)) else MeshAnim.pose(mesh, clip, MeshAnim.wrap(clip, at)))
    }

    private fun presets(a: JSONObject, default: List<String>): List<MeshViews.Preset> {
        val arr = a.optJSONArray("views")
        val names = if (arr == null || arr.length() == 0) default else (0 until arr.length()).map { arr.optString(it) }
        return names.distinct().map { MeshViews.find(it) ?: bad("\"views\" holds \"$it\", which is not a view.", "Use ${MeshViews.NAMES.joinToString(", ")}.") }
    }

    private fun meshRead(w: StudioWriter, a: JSONObject): String {
        val (path, mesh) = load(w, a)
        val views = presets(a, listOf("front", "right", "top"))
        val cols = if (a.has("width") && !a.isNull("width")) {
            val n = finite(a.opt("width"))
            if (n == null || n != Math.floor(n) || n < MeshViews.MIN_COLS || n > MeshViews.MAX_COLS) bad("\"width\" must be a whole number from ${MeshViews.MIN_COLS} to ${MeshViews.MAX_COLS}.", "For example \"width\": 48.")
            n.toInt()
        } else {
            48
        }
        val grid = if (a.has("grid") && !a.isNull("grid")) a.optBoolean("grid", true) else true
        return MeshRead.report(mesh, path, views, cols, grid)
    }

    private fun meshRender(w: StudioWriter, a: JSONObject): String {
        val (path, mesh) = load(w, a)
        if (mesh.faces.isEmpty()) return "$path has no faces, so there is nothing to draw."
        val viewName = a.optString("view").ifBlank { "sheet" }.lowercase()
        val single = if (viewName == "sheet") null else (MeshViews.find(viewName) ?: bad("\"view\" must be sheet or one of ${MeshViews.NAMES.joinToString(", ")} (got \"$viewName\").", "sheet draws front, right, top and iso in one picture."))
        val side = if (a.has("size") && !a.isNull("size")) {
            val n = finite(a.opt("size"))
            if (n == null || n != Math.floor(n) || n < MeshRead.MIN_SIDE || n > MeshRead.MAX_SIDE) bad("\"size\" must be a whole number from ${MeshRead.MIN_SIDE} to ${MeshRead.MAX_SIDE}.", "For example \"size\": 256.")
            n.toInt()
        } else {
            MeshRead.DEFAULT_SIDE
        }
        val light = a.optString("light").ifBlank { MeshLit.SUN }.lowercase()
        if (light != MeshLit.SUN && light != MeshLit.CAMERA) bad("\"light\" must be sun or camera (got \"$light\").", "sun is a fixed sun in the world, camera lights from the side of the eye.")
        val numbers = if (a.has("numbers") && !a.isNull("numbers")) a.optBoolean("numbers", true) else true
        val cache = MeshLit.Cache()
        val sb = StringBuilder()
        val px: IntArray?
        val pw: Int
        if (single == null) {
            px = MeshRead.sheet(cache, mesh, side, light)
            pw = side * 2
            sb.append("$path, lit by the engine (${light} light), a sheet of four flat views, ${pw} x ${pw} pixels: front (top left), right (top right), top (bottom left), iso (bottom right).\n")
        } else {
            px = MeshRead.picture(cache, mesh, single, side, light)
            pw = side
            sb.append("$path, ${single.name} view lit by the engine (${light} light), ${pw} x ${pw} pixels.\n")
        }
        if (px == null) sb.append("The picture could not be drawn: ${cache.problem ?: "the engine drew nothing"}.\n")
        if (numbers) {
            val views = if (single == null) listOf("front", "right", "top").map { MeshViews.find(it)!! } else listOf(single)
            sb.append(MeshRead.report(mesh, path, views, 48, false))
        }
        if (px != null) {
            val png = MeshRead.png(px, pw, pw)
            sb.append("\n[[image:image/png;base64,").append(java.util.Base64.getEncoder().encodeToString(png)).append("]]")
        }
        return sb.toString()
    }

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "mesh_read", "Read a mesh as numbers",
            "Reads an editable mesh (models/<name>.mesh.json) as numbers, for an AI that cannot see pictures: the size, every part with the box round it, its pivot and parent, the checks (parts that float, parts buried in another, parts that look inside out, left against right) and what each part covers of the front, right and top views, then the letter picture of each view. Read-only.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"The mesh file, for example models/tank.mesh.json."},"views":{"type":"array","items":{"type":"string","enum":["front","back","left","right","top","iso"]},"description":"Which flat views to describe. Default front, right and top."},"width":{"type":"integer","minimum":20,"maximum":120,"description":"Characters across the letter pictures. Default 48."},"grid":{"type":"boolean","description":"Also draw the letter picture of every view. Default true."},"clip":{"type":"string","description":"Read the pose of this animation clip instead of the rest pose."},"time":{"type":"number","description":"Seconds into the clip. Default 0."}},"required":["project","path"]}""",
            "Call it after mesh_edit to check what you built. Part letters match the parts picture of mesh_view. The checks catch real mistakes (a gun that floats off the turret, wheels buried in the hull, a model that leans to one side or is only half there) but cannot tell if the model is beautiful. A part's box is the box round its points in the model's own units; two boxes can overlap without the parts touching, so treat a buried warning as a reason to look with mesh_view. It changes nothing and needs no Write switch.",
            readOnly = true
        ) { a -> meshRead(w, a) },
        McpTool(
            "mesh_render", "Draw a mesh as a picture and as numbers",
            "Draws an editable mesh (models/<name>.mesh.json) lit by the engine's own lights and answers with the picture (a PNG) and with the same numbers as mesh_read, so an AI with eyes sees the model and an AI without eyes still reads it. view is sheet (front, right, top and iso in one picture) or one flat view. Read-only.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"The mesh file, for example models/tank.mesh.json."},"view":{"type":"string","enum":["sheet","front","back","left","right","top","iso"],"description":"Default sheet."},"size":{"type":"integer","minimum":64,"maximum":512,"description":"Pixels across one picture. Default 256 (a sheet is twice that across)."},"light":{"type":"string","enum":["sun","camera"],"description":"Default sun."},"numbers":{"type":"boolean","description":"Also answer with the numbers of mesh_read (without the letter pictures). Default true."},"clip":{"type":"string","description":"Draw the pose of this animation clip instead of the rest pose."},"time":{"type":"number","description":"Seconds into the clip. Default 0."}},"required":["project","path"]}""",
            "The picture comes as an MCP image block after the text. The views are flat, like mesh_view (no perspective). Colours are the face colours of the mesh. A mesh the engine cannot read back is described in the text and no picture is sent. It changes nothing and needs no Write switch.",
            readOnly = true
        ) { a -> meshRender(w, a) }
    )
}
