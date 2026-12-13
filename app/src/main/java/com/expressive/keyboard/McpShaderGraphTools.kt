package com.expressive.keyboard

import org.json.JSONObject

/*
 * 12.2.0 beta 13, PocketLight Shaders: MCP tools for the node graph (see ShaderGraph.kt).
 *
 *  - shader_graph reads the graph of a shader file: its nodes and wires, the graph file, and the shader text the graph makes. It can also
 *    take a graph you send and show what it would make, without saving anything.
 *  - write_shader_graph saves a graph and the shader it makes (two files, one undo step). It needs the Write switch, has a dry run, and
 *    never replaces a shader file that no graph made.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object McpShaderGraphs {
    private fun shaderPath(a: JSONObject): String {
        val path = a.optString("path")
        if (path.isBlank()) McpMaterials.bad("Missing argument \"path\" (the shader file the graph makes).", "For example {\"project\":\"my.t\",\"path\":\"shaders/graph1.frag\"}.")
        return ShaderHook.cleanPath(path) ?: McpMaterials.bad("\"$path\" is not a shader file name (a .frag or .glsl file of the project).", "For example shaders/graph1.frag.")
    }

    private fun parseGraph(text: String): ShaderGraph.Graph =
        try { ShaderGraph.parse(text) } catch (e: IllegalArgumentException) { McpMaterials.bad("The graph cannot be used: ${e.message}", "Nothing was saved. Call shader_graph on a shader that has a graph to see the format.") }

    private fun made(g: ShaderGraph.Graph, graphPath: String): String =
        try { ShaderGraph.generate(g, graphPath) } catch (e: IllegalArgumentException) { McpMaterials.bad("The graph cannot be turned into a shader: ${e.message}", "Nothing was saved.") }

    private fun report(g: ShaderGraph.Graph, graphPath: String, code: String): String {
        val sb = StringBuilder()
        sb.append(ShaderGraph.describe(g)).append("\n\n")
        sb.append("Shader text the graph makes:\n").append(code).append('\n')
        val check = ShaderHook.check(code)
        sb.append(if (check.ok) "The text check passes." else "The text check finds: " + check.errors.joinToString(" "))
        for (w in check.warnings) sb.append("\nWarning: ").append(w)
        if (ShaderHook.usesTime(code)) sb.append("\nThe shader reads the time, so a scene that draws it is drawn every frame.")
        return sb.toString()
    }

    fun shaderGraph(w: StudioWriter, a: JSONObject): String {
        val (_, stored) = McpMaterials.project(w, a)
        if (a.has("graph")) {
            val g = parseGraph(a.optString("graph"))
            return "The graph you sent (nothing was saved):\n" + report(g, "the graph you sent", made(g, "the graph you sent"))
        }
        val path = shaderPath(a)
        val graphPath = ShaderGraph.graphPathOf(path) ?: McpMaterials.bad("\"$path\" is not a shader file name.", "For example shaders/graph1.frag.")
        val text = PluginPackage.read(stored, graphPath)
            ?: throw McpError("E_NOT_FOUND", "No graph file \"$graphPath\" in this project, so \"$path\" was not made by a graph.", "write_shader_graph makes a shader and its graph. list_files shows the files of the project.")
        val g = parseGraph(text)
        return "Graph file $graphPath:\n" + text.trimEnd() + "\n\n" + report(g, graphPath, made(g, graphPath))
    }

    fun writeShaderGraph(w: StudioWriter, a: JSONObject): String {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
        return synchronized(w) {
            val (id, stored) = McpMaterials.project(w, a)
            val path = shaderPath(a)
            val graphPath = ShaderGraph.graphPathOf(path) ?: McpMaterials.bad("\"$path\" is not a shader file name.", "For example shaders/graph1.frag.")
            if (!a.has("graph")) McpMaterials.bad("Missing argument \"graph\" (the graph file text, JSON).", "Call shader_graph on a shader that has a graph to see the format. Nothing was saved.")
            val g = parseGraph(a.optString("graph"))
            val code = made(g, graphPath)
            val check = ShaderHook.check(code)
            if (!check.ok) McpMaterials.bad("The shader the graph makes has a problem: " + check.errors.joinToString(" "), "Nothing was saved.")
            val files = PluginPackage.list(stored).map { it.path }
            if (path in files && graphPath !in files) {
                McpMaterials.bad("\"$path\" exists and no graph made it. A graph would replace its code.", "Choose a new path (for example ${ShaderGraph.freshName(files)}) or keep editing the code with write_file. Nothing was saved.")
            }
            val summary = "Graph of ${g.nodes.size} nodes and ${g.wires.size} wires for $path (graph file $graphPath)."
            if (a.optBoolean("dry_run", false)) return@synchronized "Dry run: $summary Nothing was saved.\n" + report(g, graphPath, code)
            val saved = try {
                var p = ShaderGraph.putText(stored, path, code)
                p = ShaderGraph.putText(p, graphPath, ShaderGraph.toJson(g))
                p
            } catch (e: IllegalArgumentException) {
                McpMaterials.bad("Not saved: ${e.message}", "Nothing was changed.")
            }
            w.save(id, stored, saved)
            "Saved. $summary The undo tool brings the previous version back. Put it on an object with set_object_shader, and use shader_status to see if the phone compiled it."
        }
    }

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "shader_graph", "Read the node graph of a shader",
            "Reads the node graph that makes a shader file: its nodes and wires, the graph file, and the shader text the graph makes. With graph it takes a graph you send and shows what it would make, without saving.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"The shader file a graph made, for example shaders/graph1.frag."},"graph":{"type":"string","description":"Graph file text (JSON) to look at instead of a file."}},"required":["project"]}""",
            "A shader graph is a file `shaders/<name>.graph.json` that makes `shaders/<name>.frag`. The file is JSON: `{\"format\":\"kb-shader-graph\",\"version\":1,\"nodes\":[{\"id\":1,\"kind\":\"picture\",\"x\":10,\"y\":10}, …],\"wires\":[{\"from\":1,\"to\":3,\"input\":\"a\"}, …]}`. The node kinds are `picture` (the object's own colour and picture before lighting), `colour` (numbers `r`, `g`, `b`), `time` (seconds), `multiply` and `add` (inputs `a`, `b`), `mix` (inputs `a`, `b`, `t`), `noise` (input `scale`; a soft random pattern of the picture coordinate times `scale`, 0 to 1), `gradient` (0 to 1 along the v direction of the picture, `uv.y`; no inputs), `water` (inputs `scale`, `speed`; a moving wave pattern of the picture coordinate and the time, 0 to 1), `dissolve` (inputs `value`, `amount`; 1 where `value` is at least `amount`, otherwise 0) and `output` (inputs `colour` and `alpha`; exactly one in a graph). `noise`, `gradient`, `water` and `dissolve` each give out one number. An input with no wire uses the number of the same name in its node; an output with no wire shows the object's own colour, and an `alpha` with no wire keeps the object's own alpha. The `alpha` of the output only cuts pixels when the object's material has `alphaCut` above 0 (the engine drops a pixel whose alpha is below `alphaCut`): wire a `dissolve` into it, with a `noise` into the `value` of the dissolve. A graph that reaches a `water` node reads the time. A number and a colour can be mixed in one node: the number is used for each of r, g and b. A wire goes from the output of a node (`from`) into one input (`input`) of another (`to`); an input takes one wire and wires cannot make a loop. At most 40 nodes. `x` and `y` only place the node in the editor. The tool answers with the nodes and wires in words, the file text and the shader text the graph makes, and the result of the text check. It changes nothing and needs no Write switch. Errors: `E_NOT_FOUND`, `E_ARGS`.",
            readOnly = true
        ) { a -> shaderGraph(w, a) },
        McpTool(
            "write_shader_graph", "Save a node graph and the shader it makes",
            "Saves a node graph and the shader text it makes as two files of a project, in one step. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"The shader file the graph makes, for example shaders/graph1.frag. The graph file is the same name with .graph.json."},"graph":{"type":"string","description":"The graph file text (JSON). See shader_graph for the format."},"dry_run":{"type":"boolean"}},"required":["project","path","graph"]}""",
            "Writes `path` (the shader text the graph makes) and the graph file beside it, and keeps one undo step for both. The graph must pass the same checks as the editor: known kinds, one output node, wires into inputs that exist, no loop, and the shader text it makes must pass `check_shader`. A shader file that exists and was not made by a graph is never replaced: send a new path, or use `write_file` for code. A graph that was made before is replaced as a whole. The shader editor of the Studio, if it is open on this project, does not reload the files by itself: close it and open it again. This tool does not put the shader on an object: use `set_object_shader`, then `shader_status` to see if the phone compiled it. With dry_run: true nothing is saved and the answer shows what would be written. Undo brings the old project back. Errors: `E_WRITE_OFF`, `E_ARGS`.",
            readOnly = false
        ) { a -> writeShaderGraph(w, a) }
    )
}
