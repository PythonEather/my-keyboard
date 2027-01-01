package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject

/** 12.3.0 beta 43: the Studio's Nav page for an AI: read, set up, draw and bake the navmesh of a scene file. */
internal object McpNav {
    private class Open(val id: String, val stored: String, val scene: String, val path: String, val file: NavBake.NavFile)

    private fun open(w: StudioWriter, a: JSONObject): Open {
        val id = a.optString("project")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids.")
        val scene = a.optString("path")
        if (!SceneFile.isScenePath(scene) || PluginPackage.read(stored, scene) == null)
            throw McpError("E_NOT_FOUND", "No scene file \"$scene\".", "Send a file such as scenes/main.json; list_files shows them.")
        val path = NavBake.pathFor(scene)
        val text = PluginPackage.read(stored, path)
        val file = if (text == null) NavBake.NavFile() else NavBake.parse(text)
            ?: throw McpError("E_ARGS", "$path is not a navigation file.", "Check it with read_file.")
        file.scene = scene
        return Open(id, stored, scene, path, file)
    }

    private fun save(w: StudioWriter, o: Open) {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
        val exists = PluginPackage.list(o.stored).any { it.path == o.path }
        w.save(o.id, o.stored, if (exists) PluginPackage.write(o.stored, o.path, o.file.text()) else PluginPackage.add(o.stored, o.path, o.file.text()))
    }

    private fun geometry(o: Open, climb: Float): NavBake.Geometry {
        val text = { p: String -> PluginPackage.read(o.stored, p) }
        return NavBake.sceneGeometry(
            o.scene, o.file.roles, climb, text, { p -> PluginPackage.bytes(o.stored, p) },
            { p -> text(p)?.let { Terrain.parse(p, it) } }
        )
    }

    private fun summary(o: Open): String {
        val f = o.file
        val sb = StringBuilder("${o.path} for ${o.scene}\n")
        for (n in NavBake.UNITS) {
            val u = f.unit(n)
            sb.append("$n: radius ${u.radius}, height ${u.height}, climb ${u.climb}, slope ${u.slope}, cell ${u.cell}; ")
            sb.append(if (u.baked) "${u.polygons} polygons, ${u.ms} ms, ${u.kb} KB${if (u.stale) ", OLD: bake again" else ""}\n" else "not baked\n")
        }
        sb.append("costs: ground 1, mud ${f.mud}, water ${f.water}, road ${f.road}\n")
        sb.append("roles: ").append(if (f.roles.isEmpty()) "all auto" else f.roles.entries.joinToString { "${it.key}=${it.value}" }).append('\n')
        f.zones.forEachIndexed { i, z -> sb.append("zone $i ${z.kind}: ${z.points.joinToString()}\n") }
        f.links.forEachIndexed { i, l -> sb.append("link $i ${l.kind}${if (l.twoWay) "" else " one way"}: ${l.from.joinToString()} -> ${l.to.joinToString()}\n") }
        f.points.forEachIndexed { i, p -> sb.append("point $i: ${p.joinToString()}\n") }
        if (f.joins.isNotEmpty()) sb.append("joins: ").append(f.joins.joinToString { "${it[0]}-${it[1]}" })
        return sb.toString().trimEnd()
    }

    private fun numbers(a: JSONArray?, size: Int): FloatArray? {
        if (a == null || a.length() != size) return null
        val out = FloatArray(size)
        for (i in 0 until size) {
            val v = a.optDouble(i, Double.NaN).toFloat()
            if (!v.isFinite()) return null
            out[i] = v
        }
        return out
    }

    private fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    private fun setup(w: StudioWriter, a: JSONObject): String = synchronized(w) {
        val o = open(w, a)
        val f = o.file
        val names = if (a.has("unit")) listOf(a.optString("unit")) else NavBake.UNITS
        if (names.any { it !in NavBake.UNITS }) bad("unit is soldier or tank.", "Leave it out to change both.")
        if (listOf("radius", "height", "climb", "slope", "cell").any { a.has(it) }) for (n in names) {
            val u = f.unit(n)
            fun v(k: String, d: Float, lo: Float, hi: Float) = a.optDouble(k, d.toDouble()).toFloat().let { if (it.isFinite()) it.coerceIn(lo, hi) else d }
            f.units[n] = u.copy(
                radius = v("radius", u.radius, 0.1f, 10f), height = v("height", u.height, 0.3f, 20f), climb = v("climb", u.climb, 0f, 5f),
                slope = v("slope", u.slope, 5f, 85f), cell = v("cell", u.cell, 0.1f, 5f)
            )
        }
        for ((key, set) in listOf<Pair<String, (Float) -> Unit>>("mud" to { v -> f.mud = v }, "water" to { v -> f.water = v }, "road" to { v -> f.road = v })) {
            val v = a.optDouble(key, Double.NaN).toFloat()
            if (v.isFinite()) set(v.coerceIn(0.1f, 100f))
        }
        a.optJSONObject("roles")?.let { r ->
            for (k in r.keys()) {
                val role = r.optString(k)
                if (role !in NavBake.ROLES) bad("A role is auto, ground, block or ignore.", "Send {\"wall\":\"block\"}.")
                f.setRole(k, role)
            }
        }
        f.markStale()
        save(w, o)
        "Saved.\n" + summary(o)
    }

    private fun draw(w: StudioWriter, a: JSONObject): String = synchronized(w) {
        val o = open(w, a)
        val f = o.file
        val kind = a.optString("kind")
        val geo by lazy { geometry(o, f.unit("soldier").climb) }
        // [x, z] is put on the ground; [x, y, z] is used as it is
        fun place(key: String): FloatArray {
            val v = a.optJSONArray(key)
            numbers(v, 3)?.let { return it }
            val two = numbers(v, 2) ?: bad("\"$key\" is [x, z] or [x, y, z].", "Send numbers in metres.")
            return floatArrayOf(two[0], geo.heightAt(two[0], two[1]) ?: 0f, two[1])
        }
        when (a.optString("action")) {
            "add_zone" -> {
                if (kind !in NavBake.ZONES) bad("kind is block, mud, water or road.", "Send kind.")
                val pts = a.optJSONArray("points")
                if (pts == null || pts.length() !in 3..NavBake.MAX_ZONE_CORNERS) bad("points is 3 to 16 corners [x, z].", "Send them in order around the zone.")
                val flat = ArrayList<Float>()
                for (i in 0 until pts.length()) for (v in numbers(pts.optJSONArray(i), 2) ?: bad("A corner is [x, z].", "Send numbers.")) flat.add(v)
                if (f.zones.size >= NavBake.MAX_ITEMS) bad("Too many zones.", "Remove one first.")
                f.zones.add(NavBake.Zone(kind, flat.toFloatArray()))
            }
            "add_link" -> {
                if (kind !in NavBake.LINKS) bad("kind is jump, ladder or door.", "Send kind.")
                if (f.links.size >= NavBake.MAX_ITEMS) bad("Too many links.", "Remove one first.")
                f.links.add(NavBake.Link(kind, place("from"), place("to"), a.optBoolean("two_way", true)))
            }
            "add_point" -> {
                if (f.points.size >= NavBake.MAX_ITEMS) bad("Too many points.", "Remove one first.")
                f.points.add(place("at"))
                if (a.has("join")) f.join(a.optInt("join", -1), f.points.size - 1)
            }
            "join" -> f.join(a.optInt("index", -1), a.optInt("join", -1))
            "remove" -> {
                val i = a.optInt("index", -1)
                when {
                    kind == "zone" && i in f.zones.indices -> f.zones.removeAt(i)
                    kind == "link" && i in f.links.indices -> f.links.removeAt(i)
                    kind == "point" && i in f.points.indices -> f.removePoint(i)
                    else -> bad("Nothing to remove there.", "kind is zone, link or point; index is from nav_info.")
                }
            }
            else -> bad("action is add_zone, add_link, add_point, join or remove.", "Send action.")
        }
        f.markStale()
        save(w, o)
        "Saved. Bake again so the navmesh follows.\n" + summary(o)
    }

    private fun bake(w: StudioWriter, a: JSONObject): String = synchronized(w) {
        val o = open(w, a)
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
        val names = if (a.has("unit")) listOf(a.optString("unit")) else NavBake.UNITS
        if (names.any { it !in NavBake.UNITS }) bad("unit is soldier or tank.", "Leave it out to bake both.")
        for (n in names) {
            val u = o.file.unit(n)
            try {
                o.file.units[n] = NavBake.bake(geometry(o, u.climb), o.file, u)
            } catch (e: IllegalStateException) {
                throw McpError("E_ARGS", "$n: ${e.message}", "Check the ground and the settings with nav_info.")
            }
        }
        save(w, o)
        "Baked.\n" + summary(o)
    }

    fun tools(w: StudioWriter): List<McpTool> {
        val base = """"project":{"type":"string"},"path":{"type":"string"}"""
        return listOf(
            McpTool("nav_info", "Read the navigation setup", "Shows the navmesh settings, bake state, zones, links, waypoints and object roles of a scene file.",
                """{"type":"object","properties":{$base},"required":["project","path"]}""",
                "path is the scene file, such as scenes/main.json. The drawings and bakes are kept in nav/<scene>.json.") { a -> summary(open(w, a)) },
            McpTool("nav_setup", "Set up navigation", "Sets the agent size of soldier or tank bakes, the path costs of mud, water and road, and the role of objects. Needs the Write switch.",
                """{"type":"object","properties":{$base,"unit":{"type":"string"},"radius":{"type":"number"},"height":{"type":"number"},"climb":{"type":"number"},"slope":{"type":"number"},"cell":{"type":"number"},"mud":{"type":"number"},"water":{"type":"number"},"road":{"type":"number"},"roles":{"type":"object"}},"required":["project","path"]}""",
                "roles is {\"object id\": \"auto\" | \"ground\" | \"block\" | \"ignore\"}. Mark moving units ignore, or they block the ground where they stand.", readOnly = false) { a -> setup(w, a) },
            McpTool("nav_draw", "Draw navigation zones, links and paths", "Adds or removes a blocked or costly zone, a jump, ladder or door link, or a waypoint. Needs the Write switch.",
                """{"type":"object","properties":{$base,"action":{"type":"string"},"kind":{"type":"string"},"points":{"type":"array","items":{"type":"array"}},"from":{"type":"array","items":{"type":"number"}},"to":{"type":"array","items":{"type":"number"}},"two_way":{"type":"boolean"},"at":{"type":"array","items":{"type":"number"}},"join":{"type":"integer"},"index":{"type":"integer"}},"required":["project","path","action"]}""",
                "action is add_zone (kind block, mud, water or road; points), add_link (kind jump, ladder or door; from, to), add_point (at, optional join), join (index, join) or remove (kind zone, link or point; index).", readOnly = false) { a -> draw(w, a) },
            McpTool("nav_bake", "Bake the navmesh", "Bakes the soldier and tank navmeshes of a scene file on the phone and saves them with the project. Needs the Write switch.",
                """{"type":"object","properties":{$base,"unit":{"type":"string"}},"required":["project","path"]}""",
                "A game loads a bake with kb.nav.load(\"nav/main.json\", \"soldier\") and does not bake at start. The answer gives polygons, bake time and memory.", readOnly = false) { a -> bake(w, a) }
        )
    }
}
