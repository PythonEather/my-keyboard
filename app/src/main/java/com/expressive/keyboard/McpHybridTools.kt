package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

/** The 2.5D camera, the tile map and tap picking for an AI, on a scene file. */
internal object McpHybrid {
    private class Open(val id: String, val stored: String, val path: String, val text: String)

    private fun open(w: StudioWriter, a: JSONObject): Open {
        val id = a.optString("project")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids.")
        val path = a.optString("path")
        val text = (if (SceneFile.isScenePath(path)) PluginPackage.read(stored, path) else null)
            ?: throw McpError("E_NOT_FOUND", "No scene file \"$path\".", "Send a file such as scenes/main.json; list_files shows them.")
        return Open(id, stored, path, text)
    }

    private fun save(w: StudioWriter, o: Open, root: JSONObject) {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
        w.save(o.id, o.stored, PluginPackage.write(o.stored, o.path, root.toString(2)))
    }

    private fun camera(w: StudioWriter, a: JSONObject): String = synchronized(w) {
        val o = open(w, a)
        val root = JSONObject(o.text)
        val x = a.optDouble("x", 0.0); val y = a.optDouble("y", 0.0); val z = a.optDouble("z", 0.0)
        val d = a.optDouble("size", 10.0).coerceIn(1.0, 700.0) * 2.8
        root.put("camera", JSONObject()
            .put("pos", JSONArray().put(x + d * 0.579).put(y + d * 0.574).put(z + d * 0.579))
            .put("target", JSONArray().put(x).put(y).put(z)).put("fov", 25).put("far", d * 3))
        save(w, o, root)
        "2.5D camera set in ${o.path}."
    }

    private fun tileMap(w: StudioWriter, a: JSONObject): String = synchronized(w) {
        val o = open(w, a)
        val rows = a.optJSONArray("rows")
        val letters = "gpwWh"
        val cells = ArrayList<Int>()
        if (rows != null && rows.length() == 8) {
            for (i in 0 until 8) {
                val row = rows.optString(i)
                if (row.length == 8) row.forEach { cells.add(letters.indexOf(it)) }
            }
        }
        if (cells.size != 64 || cells.any { it < 0 }) throw McpError("E_ARGS", "\"rows\" must be 8 texts of 8 letters.", "g grass, p path, w water, W wall, h hill.")
        val root = JSONObject(o.text)
        val objects = root.optJSONArray("objects") ?: JSONArray().also { root.put("objects", it) }
        val used = (0 until objects.length()).mapNotNull { objects.optJSONObject(it)?.optString("id") }.toSet()
        var n = 1
        while (used.any { it.startsWith("tilemap${n}_") }) n++
        val placed = ObjectLibrary.place(ObjectLibrary.Item("tilemap", "Tile map", tileParts(cells)), "tilemap$n", floatArrayOf(0f, 0f, 0f))
        for ((id, fields) in placed) {
            val j = JSONObject().put("id", id)
            for ((k, v) in fields) j.put(k, JSONObject.wrap(v))
            objects.put(j)
        }
        save(w, o, root)
        "Added ${placed.size} blocks (tilemap$n) to ${o.path}."
    }

    private fun pick(w: StudioWriter, a: JSONObject): String {
        val o = open(w, a)
        val state = SceneFile.parse(o.path, o.text)?.let { SceneParser.parse(it) }?.initial
            ?: throw McpError("E_ARGS", "The scene file cannot be read.", "Check it with read_file.")
        val width = max(1, a.optInt("width", 360)); val height = max(1, a.optInt("height", 640))
        val hit = ScenePick.at(state, width, height, a.optDouble("x", width / 2.0).toFloat(), a.optDouble("y", height / 2.0).toFloat())
        return if (hit == null) "Nothing under that point." else "Object under that point: $hit"
    }

    fun tools(w: StudioWriter): List<McpTool> {
        val base = """"project":{"type":"string"},"path":{"type":"string"}"""
        return listOf(
            McpTool("set_camera_25d", "Set a 2.5D camera", "Sets the fixed 2.5D corner view of a scene file. x, y, z is the point looked at and size the width of the level. Needs the Write switch.",
                """{"type":"object","properties":{$base,"x":{"type":"number"},"y":{"type":"number"},"z":{"type":"number"},"size":{"type":"number"}},"required":["project","path"]}""",
                "Call it once after the level is built.", readOnly = false) { a -> camera(w, a) },
            McpTool("place_tile_map", "Place a tile map", "Adds an 8 by 8 tile map of 3D blocks to a scene file. rows is 8 texts of 8 letters: g grass, p path, w water, W wall, h hill. Needs the Write switch.",
                """{"type":"object","properties":{$base,"rows":{"type":"array","items":{"type":"string"}}},"required":["project","path","rows"]}""",
                "Each tile is 2 units wide; the map is centred on the origin.", readOnly = false) { a -> tileMap(w, a) },
            McpTool("scene_pick", "Test tap picking", "Says which object of a scene file is under the point x, y of a view of width by height, seen by the file's camera.",
                """{"type":"object","properties":{$base,"x":{"type":"number"},"y":{"type":"number"},"width":{"type":"integer"},"height":{"type":"integer"}},"required":["project","path"]}""",
                "The same test as kb.scenePick in a game.") { a -> pick(w, a) }
        )
    }
}
