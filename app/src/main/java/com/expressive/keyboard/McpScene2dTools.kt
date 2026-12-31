package com.expressive.keyboard

import org.json.JSONObject

/* 12.3.0 beta 16, PocketLight MCP: the 2D and 2.5D scene tools. No Android classes here. */
internal object McpScene2d {
    private fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    private fun project(w: StudioWriter, a: JSONObject): Pair<String, String> {
        val id = a.optString("project")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id '$id'.", "Call list_projects for the ids.")
        if (!Scene2d.isProject(stored)) bad("This is not a 2D or 2.5D project.", "For a 3D scene use scene_objects and edit_object.")
        return id to stored
    }

    fun info(w: StudioWriter, a: JSONObject): String {
        val (_, stored) = project(w, a)
        val m = Scene2d.load(stored) ?: return "No readable ${Scene2d.PATH} yet. scene2d_edit makes it."
        val paints = m.tiles.values.groupingBy { it }.eachCount().entries.joinToString { "${it.key} x${it.value}" }
        val head = "${Scene2d.PATH}: ${if (m.iso) "iso (2.5D)" else "top (2D)"}, ${m.width}x${m.height} tiles of ${m.tile}, ground ${m.ground}" +
            (if (m.ambient.isEmpty()) "" else ", night ${m.ambient}") + ". Painted tiles: ${paints.ifEmpty { "none" }}. Objects: ${m.objects.size}. Raised tiles: ${m.levels.size}."
        val rows = m.objects.take(200).joinToString("\n") { o ->
            val extra = when (o.type) {
                "building" -> "w ${o.w} h ${o.h} tall ${o.tall} color ${o.color}"
                "light" -> "radius ${o.radius} strength ${o.strength} color ${o.color}"
                else -> "size ${o.size} angle ${o.angle}" + (if (o.sprite.isEmpty()) " color ${o.color}" else "")
            }
            "${o.id} ${o.type} (${o.x}, ${o.y}) $extra" + (if (o.sprite.isEmpty()) "" else " sprite ${o.sprite}") + (if (o.visible) "" else " hidden")
        }
        return head + "\n" + rows
    }

    fun edit(w: StudioWriter, a: JSONObject): String {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
        return synchronized(w) {
            val (id, stored) = project(w, a)
            if (PluginPackage.list(stored).any { it.path == Scene2d.PATH } && Scene2d.load(stored) == null) {
                bad("${Scene2d.PATH} cannot be read.", "Nothing was changed. Fix or delete the file first.")
            }
            var m = Scene2d.load(stored) ?: Map2d()
            if (a.has("mode")) m = m.copy(iso = a.optString("mode") == "iso")
            if (a.has("width") || a.has("height")) m = m.resized(a.optInt("width", m.width), a.optInt("height", m.height))
            if (a.has("ground")) m = m.copy(ground = a.optString("ground"))
            if (a.has("ambient")) m = m.copy(ambient = a.optString("ambient"))
            val paint = a.optJSONArray("paint")
            if (paint != null) {
                if (paint.length() > 200) bad("At most 200 paint rectangles in one call.", "Split the work.")
                for (i in 0 until paint.length()) {
                    val p = paint.optJSONObject(i) ?: bad("paint[$i] is not an object.", "For example { x: 0, y: 12, x2: 31, value: 'road' }.")
                    val x = p.optInt("x").coerceIn(0, 127)
                    val y = p.optInt("y").coerceIn(0, 127)
                    val x2 = p.optInt("x2", x).coerceIn(0, 127)
                    val y2 = p.optInt("y2", y).coerceIn(0, 127)
                    val value = p.optString("value").take(40)
                    val hasValue = p.has("value")
                    if (!hasValue && !p.has("level")) bad("paint[$i] needs value or level.", "Nothing was changed.")
                    if (value in Scene2d.TERRAIN) bad("paint[$i]: set heights with level.", "For example { x: 2, y: 2, x2: 8, y2: 6, level: 2 }.")
                    val cells = m.box(x, y, x2, y2)
                    if (hasValue) m = m.apply(cells, value, 0)
                    if (p.has("level")) m = m.apply(cells, Scene2d.LEVEL, p.optInt("level").coerceIn(0, Scene2d.MAX_LEVEL))
                }
            }
            val remove = a.optJSONArray("delete")
            if (remove != null) for (i in 0 until remove.length()) m = m.remove(remove.optString(i))
            val objects = a.optJSONArray("objects")
            if (objects != null) for (i in 0 until objects.length()) {
                val o = objects.optJSONObject(i) ?: bad("objects[$i] is not an object.", "For example { type: 'unit', x: 5.5, y: 5.5, sprite: 'tank_hull' }.")
                val old = m.objects.firstOrNull { it.id == o.optString("id") }
                val type = o.optString("type", old?.type ?: "")
                if (type !in Scene2d.TYPES) bad("objects[$i] needs type ${Scene2d.TYPES}.", "Nothing was changed.")
                val name = old?.id ?: o.optString("id").take(32).ifBlank { m.freeId(type) }
                m = m.put(Scene2d.read(o, (old ?: Obj2d(name, type, m.width / 2f, m.height / 2f)).copy(type = type)))
                if (m.objects.size > Scene2d.MAX_OBJECTS) bad("A scene holds ${Scene2d.MAX_OBJECTS} objects.", "Nothing was changed.")
            }
            w.save(id, stored, Scene2d.save(stored, m))
            "Saved ${Scene2d.PATH}: ${m.objects.size} objects, ${m.tiles.size} painted tiles. The game reads it with kb.world2d.load."
        }
    }

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "scene2d_info", "Read a 2D or 2.5D scene",
            "Lists the map settings, painted tiles and objects of scenes2d/main.json.",
            """{"type":"object","properties":{"project":{"type":"string"}},"required":["project"]}""",
            "Call it before editing, so you use the ids that are there.",
            readOnly = true
        ) { a -> info(w, a) },
        McpTool(
            "scene2d_edit", "Edit a 2D or 2.5D scene",
            "Adds, changes and deletes units, sprites, buildings and lights, paints tiles, raises ground and sets the map. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"mode":{"type":"string","enum":["top","iso"]},"width":{"type":"integer"},"height":{"type":"integer"},"ground":{"type":"string"},"ambient":{"type":"string"},"paint":{"type":"array","items":{"type":"object","properties":{"x":{"type":"integer"},"y":{"type":"integer"},"x2":{"type":"integer"},"y2":{"type":"integer"},"value":{"type":"string"},"level":{"type":"integer"}},"required":["x","y"]}},"objects":{"type":"array","items":{"type":"object","properties":{"id":{"type":"string"},"type":{"type":"string","enum":["unit","sprite","building","light"]},"x":{"type":"number"},"y":{"type":"number"},"sprite":{"type":"string"},"color":{"type":"string"},"size":{"type":"number"},"angle":{"type":"number"},"w":{"type":"integer"},"h":{"type":"integer"},"tall":{"type":"number"},"speed":{"type":"number"},"radius":{"type":"number"},"strength":{"type":"number"},"visible":{"type":"boolean"}}}},"delete":{"type":"array","items":{"type":"string"}}},"required":["project"]}""",
            "Positions are tiles. An object with an id that exists is changed, only in the fields you send. A tile value is a colour like #RRGGBB, road, water or an atlas sprite name; an empty value removes the paint. sprite is the name of an Atlas sprite and shows after atlas_pack. ambient is a colour that darkens the map for night. level (0 to 6) sets the ground height of a paint rectangle; 2 or more above a neighbour is a cliff units cannot climb.",
            readOnly = false
        ) { a -> edit(w, a) }
    )
}
