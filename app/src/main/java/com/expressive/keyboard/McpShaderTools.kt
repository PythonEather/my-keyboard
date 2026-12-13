package com.expressive.keyboard

import org.json.JSONObject

/*
 * 12.2.0 beta 11, PocketLight Shaders: MCP tools for the shader of a material.
 *
 *  - check_shader reads the text of a shader file (or code you send) and says what is wrong with it. It does not compile (the phone does that).
 *  - set_object_shader puts a shader file on one object of a scene file, or takes it off.
 *
 * A shader file itself is written and read with write_file and read_file, like any text file of the project. set_object_shader needs the
 * Write switch, keeps the old project for undo and has a dry run. The editing is in SceneMaterials.kt, the shader contract in ShaderHook.kt.
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object McpShaders {
    fun checkShader(w: StudioWriter, a: JSONObject): String {
        val (_, stored) = McpMaterials.project(w, a)
        val path = a.optString("path")
        if (a.has("code")) return ShaderHook.check(a.optString("code")).text("The code you sent")
        if (path.isBlank()) McpMaterials.bad("Send \"path\" (a shader file of the project) or \"code\" (the text to check).", "For example {\"project\":\"my.t\",\"path\":\"shaders/pulse.frag\"}. list_files shows the files of the project.")
        val clean = ShaderHook.cleanPath(path) ?: McpMaterials.bad("\"$path\" is not a shader file name (a .frag or .glsl file of the project).", "For example shaders/pulse.frag.")
        val text = PluginPackage.read(stored, clean) ?: throw McpError("E_NOT_FOUND", "No text file \"$clean\" in this project.", "Call list_files for the files of the project, or write the shader with write_file.")
        return ShaderHook.check(text).text(clean)
    }

    fun setObjectShader(w: StudioWriter, a: JSONObject): String {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
        return synchronized(w) {
            val (id, stored) = McpMaterials.project(w, a)
            val path = McpMaterials.scenePath(stored, a)
            val obj = a.optString("object")
            if (obj.isBlank()) McpMaterials.bad("Missing argument \"object\".", "Send the id of an object of the scene file; scene_materials lists them.")
            if (!a.has("shader")) McpMaterials.bad("Send \"shader\" (a shader file of the project, or an empty string for the built-in shader).", "For example {\"object\":\"wall1\",\"shader\":\"shaders/pulse.frag\"}.")
            val raw = a.optString("shader")
            var shader = ""
            if (raw.isNotEmpty()) {
                val clean = ShaderHook.cleanPath(raw) ?: McpMaterials.bad("\"$raw\" is not a shader file name (a .frag or .glsl file of the project).", "For example shaders/pulse.frag.")
                val entry = PluginPackage.list(stored).firstOrNull { it.path == clean }
                    ?: throw McpError("E_NOT_FOUND", "No shader file \"$clean\" in this project.", "Write it with write_file first, then check it with check_shader.")
                val text = PluginPackage.read(stored, entry.path)
                    ?: throw McpError("E_FAILED", "\"$clean\" could not be read as text.", "Read it with read_file to see what is in it.")
                val report = ShaderHook.check(text)
                if (!report.ok) McpMaterials.bad("The shader file has a problem: " + report.errors.joinToString(" "), "Fix it with write_file and run check_shader. Nothing was saved.")
                shader = clean
            }
            val edit = try { SceneMaterials.setObjectShader(path, McpMaterials.sceneText(stored, path), obj, shader) } catch (e: IllegalArgumentException) {
                McpMaterials.bad("Not changed: ${e.message}", "Nothing was saved. Call scene_materials to see the file.")
            }
            McpMaterials.write(w, id, stored, path, edit, a.optBoolean("dry_run", false))
        }
    }

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "check_shader", "Check the text of a shader file",
            "Checks the text of a shader file of a project (a .frag or .glsl file), or of code you send, without drawing anything. It looks for a missing shade function, a header the engine writes itself, mismatched braces, a very long file and things that cost time on a cheap phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"A shader file of the project, for example shaders/pulse.frag."},"code":{"type":"string","description":"Shader text to check instead of a file."}},"required":["project"]}""",
            "A material shader is one function: `vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time)`. `base` is the colour of the surface before lighting (colour times picture), `world` and `normal` are its position and direction in the world, `uv` is the picture coordinate and `time` is seconds (it starts again every hour). The function returns the colour that is then lit; the engine keeps the lights, the sun shadow, the reflection, the emission and the fog. Do not write `#version`, `main` or your own `uTime`. This tool reads the text only: the phone compiles the shader the first time a scene uses it, and a compile error then shows in the Log tab with the line of the shader file. It changes nothing and needs no Write switch. Send `path` for a file or `code` for text. Errors: `E_NOT_FOUND`, `E_ARGS`.",
            readOnly = true
        ) { a -> checkShader(w, a) },
        McpTool(
            "set_object_shader", "Put a shader on an object of a scene file",
            "Sets the shader of one object of a scene file: a shader file of the project, or an empty string for the built-in shader. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"The scene file. Default: the first scene file."},"object":{"type":"string","description":"The id of an object the scene file lists."},"shader":{"type":"string","description":"A shader file of the project, for example shaders/pulse.frag. An empty string means the built-in shader."},"dry_run":{"type":"boolean"}},"required":["project","object","shader"]}""",
            "The shader file must be a file of the project and must pass check_shader. The scene file is written again in the Studio's layout with every other field as it was. If the object used a material slot, it takes the slot's values as its own first and lets go of the slot; the slot is not changed. Only objects the scene file itself lists can be changed, not the objects of a linked map. An object with a shader is drawn on its own (not in an instanced group), so give a shader to a few objects, not to hundreds. If the shader does not compile on the phone, the object keeps the built-in look and the error shows in the Log tab. With dry_run: true nothing is saved. Undo brings the old project back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`, `E_FAILED`.",
            readOnly = false
        ) { a -> setObjectShader(w, a) }
    )
}
