package com.expressive.keyboard

import org.json.JSONObject

/*
 * 12.2.0 beta 6, PocketLight Textures: MCP tools for putting a picture on an object and for material slots.
 *
 *  - scene_materials reads a scene file: its material slots, and the objects that have a picture or a slot. It changes nothing.
 *  - set_object_texture puts a picture on one object of a scene file (or takes it off, or goes back to the model's own picture).
 *  - set_material_slot makes or changes a named material of a scene file (`materials`) and can hand it to objects.
 *
 * Both write tools need the Write switch, keep the old project for undo, and have a dry run. The editing itself is in SceneMaterials.kt.
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object McpMaterials {
    internal fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    internal fun project(w: StudioWriter, a: JSONObject): Pair<String, String> {
        val id = a.optString("project")
        if (id.isBlank()) bad("Missing argument \"project\".", "Add \"project\" (a string). Call list_projects for the ids.")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids. Built-in plugins cannot be read this way.")
        return id to stored
    }

    internal fun scenePath(stored: String, a: JSONObject): String {
        val wanted = a.optString("path")
        val files = PluginPackage.list(stored)
        val path = if (wanted.isNotBlank()) wanted else files.firstOrNull { SceneFile.isScenePath(it.path) }?.path
            ?: throw McpError("E_NOT_FOUND", "This project has no scene file.", "Open a scene in the Studio and press Save scene, or send path.")
        if (!SceneFile.isScenePath(path)) bad("\"$path\" is not a scene file path (scene files are scenes/<name>.json).", "Call list_files with prefix \"scenes/\".")
        if (files.none { it.path == path }) throw McpError("E_NOT_FOUND", "This project has no file \"$path\".", "Call list_files with prefix \"scenes/\" for the scene files.")
        return path
    }

    internal fun sceneText(stored: String, path: String): String =
        PluginPackage.read(stored, path) ?: throw McpError("E_FAILED", "\"$path\" could not be read as text.", "Read it with read_file to see what is in it.")

    /** A picture of the project by path ("" is allowed and means no picture). */
    private fun picture(stored: String, raw: String): String {
        if (raw.isEmpty()) return ""
        val clean = PluginPackage.cleanPath(raw) ?: bad("\"$raw\" is not a valid file name.", "Use a path of the project such as textures/brick.png.")
        val entry = PluginPackage.list(stored).firstOrNull { it.path == clean }
            ?: throw McpError("E_NOT_FOUND", "No picture \"$clean\" in this project.", "Call texture_info for the pictures, or make one with make_texture.")
        if (!TextureInspector.isPicture(entry.path)) bad("\"$clean\" is not a picture (.png, .jpg, .jpeg, .webp).", "Call texture_info for the pictures of the project.")
        return clean
    }

    /** 12.2.0 beta 15: a shader file of the project by path ("" is allowed and means no shader). It must be in the project and pass ShaderHook.check, as for set_object_shader. */
    private fun shaderFile(stored: String, raw: String): String? {
        if (raw.isEmpty()) return null
        val clean = ShaderHook.cleanPath(raw) ?: bad("\"$raw\" is not a shader file name (a .frag or .glsl file of the project).", "For example shaders/pulse.frag.")
        if (PluginPackage.list(stored).none { it.path == clean }) throw McpError("E_NOT_FOUND", "No shader file \"$clean\" in this project.", "Write it with write_file first, then check it with check_shader.")
        val text = PluginPackage.read(stored, clean) ?: throw McpError("E_FAILED", "\"$clean\" could not be read as text.", "Read it with read_file to see what is in it.")
        val report = ShaderHook.check(text)
        if (!report.ok) bad("The shader file has a problem: " + report.errors.joinToString(" "), "Fix it with write_file and run check_shader. Nothing was saved.")
        return clean
    }

    private fun colour(a: JSONObject, key: String): List<Float>? {
        if (!a.has(key)) return null
        val c = TextureMaker.parseColor(a.optString(key)) ?: bad("\"$key\" must look like #RRGGBB.", "For example \"#8B4A2B\".")
        fun f(shift: Int): Float = Math.round(((c shr shift) and 255) / 255f * 10000f) / 10000f
        return listOf(f(16), f(8), f(0))
    }

    internal fun write(w: StudioWriter, id: String, stored: String, path: String, edit: SceneMaterials.Edit, dry: Boolean): String {
        if (dry) return "Dry run: " + edit.summary + " Nothing was saved."
        val saved = try { PluginPackage.write(stored, path, edit.text) } catch (e: IllegalArgumentException) { bad("Not saved: ${e.message}", "Nothing was changed.") }
        w.save(id, stored, saved)
        return edit.summary + " Saved in $path of $id. The undo tool brings the previous version back."
    }

    fun sceneMaterials(w: StudioWriter, a: JSONObject): String {
        val (_, stored) = project(w, a)
        val path = scenePath(stored, a)
        val max = a.optInt("max_objects", 60).coerceIn(1, 500)
        val have = PluginPackage.list(stored).map { it.path }.toSet()
        return try {
            SceneMaterials.describe(path, sceneText(stored, path), { p -> PluginPackage.read(stored, p) }, { p -> p in have }, max)
        } catch (e: IllegalArgumentException) {
            throw McpError("E_FAILED", e.message ?: "\"$path\" could not be read as a scene file.", "Read it with read_file to see what is in it.")
        }
    }

    fun setObjectTexture(w: StudioWriter, a: JSONObject): String {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
        return synchronized(w) {
            val (id, stored) = project(w, a)
            val path = scenePath(stored, a)
            val obj = a.optString("object")
            if (obj.isBlank()) bad("Missing argument \"object\".", "Send the id of an object of the scene file; scene_materials lists them.")
            val reset = a.optBoolean("reset", false)
            val texture: String? = when {
                reset -> null
                a.has("texture") -> picture(stored, a.optString("texture"))
                else -> bad("Send \"texture\" (a picture of the project, or \"\" for no picture) or \"reset\": true.", "For example {\"object\":\"wall1\",\"texture\":\"textures/brick.png\"}.")
            }
            val edit = try { SceneMaterials.setObjectTexture(path, sceneText(stored, path), obj, texture) } catch (e: IllegalArgumentException) {
                bad("Not changed: ${e.message}", "Nothing was saved. Call scene_materials to see the file.")
            }
            write(w, id, stored, path, edit, a.optBoolean("dry_run", false))
        }
    }

    fun setMaterialSlot(w: StudioWriter, a: JSONObject): String {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
        return synchronized(w) {
            val (id, stored) = project(w, a)
            val path = scenePath(stored, a)
            val name = a.optString("name")
            if (name.isBlank()) bad("Missing argument \"name\".", "A slot name uses letters, digits, _ and - only, for example \"brick\".")
            val fields = LinkedHashMap<String, Any?>()
            if (a.has("texture")) fields["texture"] = picture(stored, a.optString("texture"))
            colour(a, "color")?.let { fields["color"] = it }
            colour(a, "emissive")?.let { fields["emissive"] = it }
            if (a.has("shininess")) {
                val v = a.optDouble("shininess", Double.NaN)
                if (v.isNaN() || v < 1.0 || v > 512.0) bad("\"shininess\" must be a number from 1 to 512.", "For example 32.")
                fields["shininess"] = v.toFloat()
            }
            if (a.has("specular")) {
                val v = a.optDouble("specular", Double.NaN)
                if (v.isNaN() || v < 0.0 || v > 4.0) bad("\"specular\" must be a number from 0 to 4.", "For example 0.2.")
                fields["specular"] = v.toFloat()
            }
            if (a.has("shader")) fields["shader"] = shaderFile(stored, a.optString("shader"))
            if (a.has("normalMap")) fields["normalMap"] = picture(stored, a.optString("normalMap"))
            if (a.has("envMap")) fields["envMap"] = picture(stored, a.optString("envMap"))
            val assign = ArrayList<String>()
            a.optJSONArray("objects")?.let { arr -> for (i in 0 until arr.length()) assign += arr.optString(i) }
            if (assign.any { it.isBlank() }) bad("\"objects\" must be a list of object ids.", "For example [\"wall1\", \"wall2\"].")
            if (fields.isEmpty() && assign.isEmpty()) bad("Nothing to set.", "Send texture, color, emissive, shininess, specular or shader for the slot, and/or objects to hand it to.")
            val edit = try { SceneMaterials.setSlot(path, sceneText(stored, path), name, fields, assign) } catch (e: IllegalArgumentException) {
                bad("Not changed: ${e.message}", "Nothing was saved. Call scene_materials to see the file.")
            }
            write(w, id, stored, path, edit, a.optBoolean("dry_run", false))
        }
    }

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "scene_materials", "Look at the material slots and pictures of a scene file",
            "Reads a scene file (scenes/<name>.json) and lists its material slots (name, picture, colour, how many objects use each) and the objects that have a picture or a slot. Without path it reads the first scene file.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"The scene file, for example scenes/house.json."},"max_objects":{"type":"integer","description":"How many objects to list, 1 to 500. Default 60."}},"required":["project"]}""",
            "Call it before set_object_texture or set_material_slot to see the object ids and the slot names. An object that names a slot shows `slot <name>` and the picture the slot gives it. A picture that is not a file of the project is marked. " +
                "The objects of a linked map are listed too, but only objects the scene file itself lists can be changed. It changes nothing and needs no Write switch. Errors: `E_NOT_FOUND`, `E_ARGS`, `E_FAILED` (the file is not a scene file).",
            readOnly = true
        ) { a -> sceneMaterials(w, a) },
        McpTool(
            "set_object_texture", "Put a picture on an object of a scene file",
            "Sets the picture (texture) of one object of a scene file: a picture of the project, \"\" for no picture, or reset to go back to the model's own picture. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"The scene file. Default: the first scene file."},"object":{"type":"string","description":"The id of an object the scene file lists."},"texture":{"type":"string","description":"A picture of the project, for example textures/brick.png. An empty string means no picture."},"reset":{"type":"boolean","description":"true: remove the override, so the object shows the model's own picture again."},"dry_run":{"type":"boolean"}},"required":["project","object"]}""",
            "The picture must be a file of the project (a .png, .jpg, .jpeg or .webp; make_texture makes one). The scene file is written again in the Studio's layout with every other field as it was. If the object used a material slot, it takes the slot's values as its own first and lets go of the slot; the slot is not changed (use set_material_slot for that). " +
                "Only objects the scene file itself lists can be changed, not the objects of a linked map. With dry_run: true nothing is saved. Undo brings the old project back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.",
            readOnly = false
        ) { a -> setObjectTexture(w, a) },
        McpTool(
            "set_material_slot", "Make or change a named material of a scene file",
            "Makes the material slot `name` in a scene file (the `materials` field), or changes it, and can hand it to objects. A slot holds a picture and/or colour, emission, shininess, specular and a shader file. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"The scene file. Default: the first scene file."},"name":{"type":"string","description":"Letters, digits, _ and - only, up to 40, for example brick."},"texture":{"type":"string","description":"A picture of the project. An empty string means no picture."},"color":{"type":"string","description":"#RRGGBB. It multiplies the picture."},"emissive":{"type":"string","description":"#RRGGBB. The light the surface gives."},"shininess":{"type":"number","description":"1 to 512."},"specular":{"type":"number","description":"0 to 4."},"shader":{"type":"string","description":"A shader file of the project, for example shaders/pulse.frag. An empty string takes the shader off the slot."},"normalMap":{"type":"string","description":"A normal map picture of the project (OpenGL style, green up). An empty string takes it off. Read only by a shader file that has the line // kb: normalmap."},"envMap":{"type":"string","description":"An environment picture of the project: a 2:1 picture (the sky in one picture), or a cube map in one picture (a 6:1 strip or a 4:3 cross). An empty string takes it off. Read only by a shader file that uses kbEnv or uEnvMap."},"objects":{"type":"array","items":{"type":"string"},"description":"Ids of objects of the scene file that use the slot from now on."},"dry_run":{"type":"boolean"}},"required":["project","name"]}""",
            "A slot is a named material: every object that names it shows its picture and values, and a change to the slot changes them all. Fields you send replace the same fields of the slot; fields you leave out stay as they were (a new slot starts empty). " +
                "`objects` hands the slot to those objects and replaces the material values they had of their own. The picture must be a file of the project. A scene file holds up to ${SceneMaterials.MAX_SLOTS} slots. `shader` puts a shader file of the project on the slot, so every object that names the slot gets it; an empty string takes it off. The file must be in the project and must pass check_shader. " +
                "In a scene file an object names a slot like this: `\"material\": \"brick\"`; a game that loads the scene with kb.loadScene gets the slot's values on the object. With dry_run: true nothing is saved. Undo brings the old project back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`, `E_FAILED`. `normalMap` and `envMap` are pictures for a shader file such as the pbr_lite starter (write_starter_shader); a material without such a shader ignores them.",
            readOnly = false
        ) { a -> setMaterialSlot(w, a) }
    )
}
