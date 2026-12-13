package com.expressive.keyboard

import org.json.JSONObject

/*
 * 12.2.0 beta 16, PocketLight Model editor: the MCP tool for the meshes the editor makes.
 *
 *  - mesh_info reads the editable meshes of a project (models/<name>.mesh.json, written by the Mesh button of the Studio) and says what is
 *    in them (MeshInfo). It changes nothing. There is no tool that edits a mesh yet: that waits until the file format has proved itself.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object McpMeshes {
    /** Meshes shown by one mesh_info call without a path. */
    const val MAX_SHOWN = 8

    fun meshInfo(w: StudioWriter, a: JSONObject): String {
        val id = a.optString("project")
        if (id.isBlank()) throw McpError("E_ARGS", "Missing argument \"project\".", "Add \"project\" (a string). Call list_projects for the ids.")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids. Built-in plugins cannot be read this way.")
        val entries = PluginPackage.list(stored)
        val meshes = entries.filter { MeshJson.isMeshPath(it.path) }
        val wanted = a.optString("path")
        val targets = if (wanted.isNotBlank()) {
            meshes.filter { it.path == wanted }.ifEmpty { throw McpError("E_NOT_FOUND", "No mesh file \"$wanted\" in this project.", "Use list_files. A mesh file is models/<name>.mesh.json, made by the Mesh button of the Studio.") }
        } else {
            meshes
        }
        if (targets.isEmpty()) return "This project has no editable meshes (models/<name>.mesh.json). Make one with the Mesh button of the Studio toolbar, then call mesh_info again."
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

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "mesh_info", "Look at the editable meshes of a project",
            "Reads the editable meshes of a project (models/<name>.mesh.json, made by the Mesh button of the Studio) and reports faces, triangles, points, colours, the size in units, whether the .glb beside it is saved, and warnings. Without path it reports up to $MAX_SHOWN meshes.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"One mesh file, for example models/tank.mesh.json."}},"required":["project"]}""",
            "Call it to see what a model made in the mesh editor holds before you put it in a scene. The .glb that a game loads is made from the mesh file when the user saves in the editor; call model_info on that .glb for the engine's own report (parts, materials, size). " +
                "A mesh file that cannot be read is listed with the reason. It changes nothing and needs no Write switch. This version only reads: no tool edits a mesh yet.",
            readOnly = true
        ) { a -> meshInfo(w, a) }
    )
}
