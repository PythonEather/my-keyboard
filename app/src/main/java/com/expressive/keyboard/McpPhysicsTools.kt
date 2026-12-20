package com.expressive.keyboard

import org.json.JSONObject

/*
 * 12.2.0 beta 86, PocketLight MCP: physics_snapshot, physics_contacts, physics_query and physics_vehicles.
 *
 * Until now the physics world of a running game was invisible to an AI: nothing of Jolt reached MCP but one timing line. These four tools read the
 * worlds that are alive while a game runs (play_project, or the user playing in the Studio): every body with its mass, pose, speed and spin, the
 * contacts that began (with normal, depth and approach speed), rays and spheres, and the vehicles and constraints with their wheels and angles.
 * They only read. They change nothing and take no contact from the game's own kb.physics.contacts queue, so they need no Write switch.
 *
 * No Android classes here. The numbers come from PluginPhysics, which answers with a sentence when no world is running.
 * The texts of the tools (and docs/MCP.md, which is built from them) were written together, so edit both or run McpDocs.render again.
 */
fun mcpPhysicsTools(): List<McpTool> {
    fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    fun scopeProject(a: JSONObject): String = (a.opt("project") as? String).orEmpty().trim()
    fun scopeWorld(a: JSONObject): Int {
        if (!a.has("world") || a.isNull("world")) return 0
        val w = a.optInt("world", -1)
        if (w < 1) bad("world must be a whole number from 1.", "Leave it out to read every running world.")
        return w
    }
    fun vec3(a: JSONObject, key: String): FloatArray {
        val arr = a.optJSONArray(key) ?: bad("$key is required: [x, y, z].", "Send three numbers, for example [0, 2, 0].")
        if (arr.length() < 3) bad("$key must have three numbers [x, y, z].", "Send three numbers.")
        val v = FloatArray(3) { arr.optDouble(it, Double.NaN).toFloat() }
        if (v.any { !it.isFinite() }) bad("$key must be three finite numbers.", "Send numbers, not text.")
        return v
    }

    val snapshot = McpTool(
        "physics_snapshot", "Look inside the physics world",
        "Lists the bodies of the running game's physics world: kind, shape, mass, position, rotation, velocity, spin, asleep or active, friction, restitution, damping and size. Needs no Write switch.",
        """{"type":"object","properties":{"project":{"type":"string","description":"Optional. Only the worlds of the plugin whose id contains this text."},"world":{"type":"integer","description":"Optional world number (from the answer of an earlier call)."},"limit":{"type":"integer","description":"At most this many bodies (1 to 400, default 60)."},"include_static":{"type":"boolean","description":"Also list static bodies (scenery). Default false."}}}""",
        "Use it while a game runs (play_project, or the user plays in the Studio) to see what the physics really holds: whether a tank's hull body is where its model is, how heavy it is, whether it fell asleep, how fast it spins. Positions are in metres, rotations in degrees (the order the 3D scene uses), spin in radians per second. Static bodies (the ground, buildings) are one body each and are skipped unless include_static is true.\n\nExample: `{\"name\":\"physics_snapshot\",\"arguments\":{\"limit\":20}}`.",
        readOnly = true
    ) { a ->
        PluginPhysics.mcpSnapshot(scopeProject(a), scopeWorld(a), a.optInt("limit", 60).coerceIn(1, 400), a.optBoolean("include_static", false))
    }

    val contacts = McpTool(
        "physics_contacts", "See what touched what",
        "The last contacts that began in the running game's physics world, with the two body ids, the point, the normal, the penetration depth and how fast the bodies approached each other. Needs no Write switch.",
        """{"type":"object","properties":{"project":{"type":"string","description":"Optional. Only the worlds of the plugin whose id contains this text."},"world":{"type":"integer","description":"Optional world number (from the answer of an earlier call)."},"limit":{"type":"integer","description":"At most this many contacts (1 to 128, default 32). The newest are kept."}}}""",
        "The world keeps the last 128 contacts that began, apart from the queue the game itself reads with kb.physics.contacts, so reading here never steals a contact from the game. A high approach speed with a small depth is a hard hit; a deep depth is a body stuck in another. Contacts that go on from frame to frame are not listed again, only the moment two bodies meet.\n\nExample: `{\"name\":\"physics_contacts\",\"arguments\":{\"limit\":10}}`.",
        readOnly = true
    ) { a ->
        PluginPhysics.mcpContacts(scopeProject(a), scopeWorld(a), a.optInt("limit", 32).coerceIn(1, 128))
    }

    val query = McpTool(
        "physics_query", "Cast a ray or test a sphere",
        "Asks the running game's physics world: which bodies a ray hits (nearest first, with distance, point and normal), or which bodies touch a sphere. Needs no Write switch.",
        """{"type":"object","properties":{"project":{"type":"string","description":"Optional. Only the worlds of the plugin whose id contains this text."},"world":{"type":"integer","description":"Optional world number (from the answer of an earlier call)."},"kind":{"type":"string","enum":["raycast","overlap"],"description":"raycast (default) or overlap."},"origin":{"type":"array","items":{"type":"number"},"description":"raycast: where the ray starts [x, y, z]."},"direction":{"type":"array","items":{"type":"number"},"description":"raycast: where it goes [x, y, z]."},"max_distance":{"type":"number","description":"raycast: how far, in metres (default 100)."},"all":{"type":"boolean","description":"raycast: list every body on the ray, not only the nearest (up to 32)."},"center":{"type":"array","items":{"type":"number"},"description":"overlap: the sphere's centre [x, y, z]."},"radius":{"type":"number","description":"overlap: the sphere's radius in metres."}}}""",
        "raycast: send origin and direction, for example straight down from above a tank to find the ground under it. overlap: send center and radius to list what is inside a blast or a trigger. A body id from the answer can be looked up in physics_snapshot.\n\nExample: `{\"name\":\"physics_query\",\"arguments\":{\"kind\":\"raycast\",\"origin\":[0,10,0],\"direction\":[0,-1,0],\"all\":true}}`.",
        readOnly = true
    ) { a ->
        val kind = (a.opt("kind") as? String)?.trim().orEmpty().ifEmpty { "raycast" }
        when (kind) {
            "raycast" -> {
                val d = vec3(a, "direction")
                if (d[0] == 0f && d[1] == 0f && d[2] == 0f) bad("direction must not be [0, 0, 0].", "Send where the ray goes, for example [0, -1, 0].")
                val max = a.optDouble("max_distance", 100.0).toFloat()
                if (!max.isFinite() || max <= 0f) bad("max_distance must be above 0.", "Send a distance in metres.")
                PluginPhysics.mcpRaycast(scopeProject(a), scopeWorld(a), vec3(a, "origin"), d, max, a.optBoolean("all", false))
            }
            "overlap" -> {
                val r = a.optDouble("radius", Double.NaN).toFloat()
                if (!r.isFinite() || r <= 0f) bad("radius must be above 0.", "Send a radius in metres.")
                PluginPhysics.mcpOverlap(scopeProject(a), scopeWorld(a), vec3(a, "center"), r)
            }
            else -> bad("kind must be raycast or overlap.", "Send kind raycast or overlap.")
        }
    }

    val vehicles = McpTool(
        "physics_vehicles", "See vehicles and joints",
        "Lists the vehicles (cars and tanks made with kb.physics.addVehicle) and the constraints (hinges, sliders, joints) of the running game's physics world, with each wheel's position, spin, steering, suspension length and whether it touches the ground. Needs no Write switch.",
        """{"type":"object","properties":{"project":{"type":"string","description":"Optional. Only the worlds of the plugin whose id contains this text."},"world":{"type":"integer","description":"Optional world number (from the answer of an earlier call)."}}}""",
        "Use it to check a suspension: a wheel that is \"in the air\" while the tank stands on the ground has a suspension that is too short or a wheel that is too high. Engine rpm and gear are listed for each vehicle. Constraints show their type, the two bodies (or the world) and, for a hinge or a slider, the current angle or position.\n\nExample: `{\"name\":\"physics_vehicles\",\"arguments\":{}}`.",
        readOnly = true
    ) { a ->
        PluginPhysics.mcpVehicles(scopeProject(a), scopeWorld(a))
    }

    return listOf(snapshot, contacts, query, vehicles)
}
