package com.expressive.keyboard

import java.util.Locale

/*
 * 12.2.0 beta 13, PocketLight Shaders: the node graph.
 *
 * A graph is nodes and wires. It is kept in a project file next to the shader it makes: `shaders/<name>.graph.json` makes
 * `shaders/<name>.frag`. The shader editor writes the .frag again every time the graph changes, so the engine only ever sees an
 * ordinary shader file (see ShaderHook): a bad graph can never do more than a bad shader can.
 *
 * Nodes (the first set):
 *  - picture   the object's own colour and picture before lighting (`base.rgb`, the same `base` that `shade` gets). It is not a picture
 *              of your own choice: a second picture needs a sampler in the renderer, which is not built.
 *  - colour    a colour you type in (r, g, b).
 *  - time      seconds (`time`), a number. A graph that reaches it keeps the scene drawing every frame.
 *  - multiply, add   a and b. Numbers and colours mix: a number next to a colour is used for each of r, g and b.
 *  - mix       a, b and t: a at t = 0, b at t = 1.
 *  - output    the colour of the surface and (beta 14) its alpha. Every graph has exactly one. Nothing wired into `colour`: the object's own
 *              colour. Nothing wired into `alpha`: the object's own alpha (`base.a`).
 *
 * Nodes added in beta 14 (each gives out one number):
 *  - noise     `scale`. A soft random pattern (value noise) of the picture coordinate `uv * scale`, 0 to 1. Writes a small helper function.
 *  - gradient  `uv.y`, 0 to 1 along the v direction of the picture. It has no inputs.
 *  - water     `scale`, `speed`. A moving wave pattern of `uv` and the time, 0 to 1. A graph that reaches it reads the time.
 *  - dissolve  `value`, `amount`. 1 where `value` is at least `amount`, otherwise 0. Wire a noise into `value` and the output `alpha`: the
 *              engine drops a pixel whose alpha is below the material's `alphaCut`, so it only cuts when `alphaCut` is above 0.
 *
 * An input that has no wire has a number of its own (shown in the node). Only nodes that lead to the output are written into the shader.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object ShaderGraph {
    const val FORMAT = "kb-shader-graph"
    const val MAX_NODES = 40
    const val MAX_CHARS = 20_000

    /** What a node gives out: one number, or a colour (three numbers). */
    enum class Type { FLOAT, VEC3 }

    val KINDS = listOf("picture", "colour", "time", "multiply", "add", "mix", "noise", "gradient", "water", "dissolve", "output")

    fun title(kind: String): String = when (kind) {
        "picture" -> "Picture"
        "colour" -> "Colour"
        "time" -> "Time"
        "multiply" -> "Multiply"
        "add" -> "Add"
        "mix" -> "Mix"
        "noise" -> "Noise"
        "gradient" -> "Gradient"
        "water" -> "Water"
        "dissolve" -> "Dissolve"
        else -> "Output"
    }

    /** The wire inputs of a kind, in the order they show. */
    fun inputsOf(kind: String): List<String> = when (kind) {
        "multiply", "add" -> listOf("a", "b")
        "mix" -> listOf("a", "b", "t")
        "noise" -> listOf("scale")
        "water" -> listOf("scale", "speed")
        "dissolve" -> listOf("value", "amount")
        "output" -> listOf("colour", "alpha")
        else -> emptyList()
    }

    /** The numbers a node holds: the value of each input that has no wire, and the r, g, b of a colour. */
    fun defaultVals(kind: String): Map<String, Float> = when (kind) {
        "colour" -> linkedMapOf("r" to 0.2f, "g" to 0.6f, "b" to 1.0f)
        "multiply" -> linkedMapOf("a" to 1f, "b" to 1f)
        "add" -> linkedMapOf("a" to 0f, "b" to 0f)
        "mix" -> linkedMapOf("a" to 0f, "b" to 1f, "t" to 0.5f)
        "noise" -> linkedMapOf("scale" to 5f)
        "water" -> linkedMapOf("scale" to 6f, "speed" to 1f)
        "dissolve" -> linkedMapOf("value" to 0.5f, "amount" to 0.5f)
        else -> emptyMap()
    }

    fun hasOutput(kind: String): Boolean = kind != "output"

    data class Node(val id: Int, val kind: String, val x: Float, val y: Float, val vals: Map<String, Float>)
    data class Wire(val from: Int, val to: Int, val input: String)
    data class Graph(val nodes: List<Node>, val wires: List<Wire>) {
        fun node(id: Int): Node? = nodes.firstOrNull { it.id == id }
        val output: Node get() = nodes.first { it.kind == "output" }
        fun wireTo(id: Int, input: String): Wire? = wires.firstOrNull { it.to == id && it.input == input }
    }

    /** The graph a new shader starts with: the picture and a colour mixed half and half. It changes the look at once, so the live scene shows something. */
    fun starter(): Graph = Graph(
        nodes = listOf(
            Node(1, "picture", 10f, 10f, emptyMap()),
            Node(2, "colour", 10f, 70f, defaultVals("colour")),
            Node(3, "mix", 190f, 30f, defaultVals("mix")),
            Node(4, "output", 360f, 30f, emptyMap())
        ),
        wires = listOf(Wire(1, 3, "a"), Wire(2, 3, "b"), Wire(3, 4, "colour"))
    )

    // ---- the file names

    /** `shaders/pulse.frag` has its graph in `shaders/pulse.graph.json`. Null when [shaderPath] is not a .frag or .glsl path. */
    fun graphPathOf(shaderPath: String): String? {
        val clean = ShaderHook.cleanPath(shaderPath) ?: return null
        return clean.substringBeforeLast('.') + ".graph.json"
    }

    /** The first free pair `shaders/graphN.frag` and `shaders/graphN.graph.json` among [existing]. */
    fun freshName(existing: Collection<String>): String {
        var n = 1
        while (existing.contains("shaders/graph$n.frag") || existing.contains("shaders/graph$n.graph.json")) n++
        return "shaders/graph$n.frag"
    }

    /** Puts [text] into the file [path] of the project: replaces it when it is there, makes it when it is not. Returns the new stored project. */
    fun putText(stored: String, path: String, text: String): String =
        if (PluginPackage.list(stored).any { it.path == path }) PluginPackage.write(stored, path, text) else PluginPackage.add(stored, path, text)

    // ---- the file

    fun toJson(g: Graph): String {
        val nodes = g.nodes.map { n ->
            val m = LinkedHashMap<String, Any?>()
            m["id"] = n.id
            m["kind"] = n.kind
            m["x"] = Math.round(n.x)
            m["y"] = Math.round(n.y)
            for ((k, v) in defaultVals(n.kind)) m[k] = clean(n.vals[k] ?: v)
            m
        }
        val wires = g.wires.map { w -> linkedMapOf<String, Any?>("from" to w.from, "to" to w.to, "input" to w.input) }
        val root = linkedMapOf<String, Any?>("format" to FORMAT, "version" to 1, "nodes" to nodes, "wires" to wires)
        return JsonOut.write(root, 2) + "\n"
    }

    /** Reads a graph file. Throws IllegalArgumentException with a plain message when the file is not a graph that can be drawn. */
    fun parse(text: String): Graph {
        require(text.length <= MAX_CHARS) { "The graph file is ${text.length} characters long; the limit is $MAX_CHARS." }
        val v = try { MiniJson.parse(text.removePrefix("\uFEFF")) } catch (e: Exception) { throw IllegalArgumentException("The graph is not valid JSON: ${e.message}") }
        require(v is Map<*, *>) { "The graph must be a JSON object { … }." }
        val format = v["format"]
        require(format == null || format == FORMAT) { "\"format\" is \"$format\"; a shader graph says \"$FORMAT\"." }
        val rawNodes = v["nodes"] as? List<*> ?: throw IllegalArgumentException("The graph needs a \"nodes\" list.")
        require(rawNodes.size <= MAX_NODES) { "The graph has ${rawNodes.size} nodes; the limit is $MAX_NODES." }
        val nodes = ArrayList<Node>()
        for ((i, rn) in rawNodes.withIndex()) {
            val o = rn as? Map<*, *> ?: throw IllegalArgumentException("Node ${i + 1} is not an object.")
            val id = (o["id"] as? Number)?.toInt() ?: throw IllegalArgumentException("Node ${i + 1} has no number \"id\".")
            require(id >= 1) { "Node ids start at 1 (node ${i + 1} has $id)." }
            require(nodes.none { it.id == id }) { "Two nodes have the id $id." }
            val kind = o["kind"] as? String ?: throw IllegalArgumentException("Node $id has no \"kind\".")
            require(kind in KINDS) { "Node $id has the kind \"$kind\". The kinds are: ${KINDS.joinToString()}." }
            val vals = LinkedHashMap<String, Float>()
            for ((k, d) in defaultVals(kind)) vals[k] = clean((o[k] as? Number)?.toFloat() ?: d)
            nodes += Node(id, kind, clean((o["x"] as? Number)?.toFloat() ?: 0f), clean((o["y"] as? Number)?.toFloat() ?: 0f), vals)
        }
        require(nodes.count { it.kind == "output" } == 1) { "A graph has exactly one output node (it has ${nodes.count { it.kind == "output" }})." }
        val rawWires = v["wires"] as? List<*> ?: emptyList<Any?>()
        val wires = ArrayList<Wire>()
        for ((i, rw) in rawWires.withIndex()) {
            val o = rw as? Map<*, *> ?: throw IllegalArgumentException("Wire ${i + 1} is not an object.")
            val from = (o["from"] as? Number)?.toInt() ?: throw IllegalArgumentException("Wire ${i + 1} has no number \"from\".")
            val to = (o["to"] as? Number)?.toInt() ?: throw IllegalArgumentException("Wire ${i + 1} has no number \"to\".")
            val input = o["input"] as? String ?: throw IllegalArgumentException("Wire ${i + 1} has no \"input\".")
            val a = nodes.firstOrNull { it.id == from } ?: throw IllegalArgumentException("Wire ${i + 1} starts at node $from, which does not exist.")
            val b = nodes.firstOrNull { it.id == to } ?: throw IllegalArgumentException("Wire ${i + 1} ends at node $to, which does not exist.")
            require(hasOutput(a.kind)) { "Wire ${i + 1} starts at the output node, which gives nothing out." }
            require(input in inputsOf(b.kind)) { "Wire ${i + 1}: the ${b.kind} node has no input \"$input\" (its inputs: ${inputsOf(b.kind).joinToString().ifEmpty { "none" }})." }
            require(wires.none { it.to == to && it.input == input }) { "Two wires go into the input \"$input\" of node $to." }
            wires += Wire(from, to, input)
        }
        val g = Graph(nodes, wires)
        require(!hasCycle(g)) { "The wires make a loop. A wire cannot lead back into the node it comes from." }
        return g
    }

    private fun clean(f: Float): Float = if (f.isNaN() || f.isInfinite()) 0f else f.coerceIn(-1000f, 1000f)

    // ---- editing (each returns a new graph; a change that cannot be made throws IllegalArgumentException)

    fun addNode(g: Graph, kind: String, x: Float, y: Float): Graph {
        require(kind in KINDS && kind != "output") { "A graph has one output node already. The kinds you can add: ${KINDS.filter { it != "output" }.joinToString()}." }
        require(g.nodes.size < MAX_NODES) { "A graph can have $MAX_NODES nodes at most." }
        val id = (g.nodes.maxOfOrNull { it.id } ?: 0) + 1
        return g.copy(nodes = g.nodes + Node(id, kind, x, y, defaultVals(kind)))
    }

    fun removeNode(g: Graph, id: Int): Graph {
        val n = g.node(id) ?: return g
        require(n.kind != "output") { "The output node cannot be deleted." }
        return Graph(g.nodes.filter { it.id != id }, g.wires.filter { it.from != id && it.to != id })
    }

    fun moveNode(g: Graph, id: Int, x: Float, y: Float): Graph =
        g.copy(nodes = g.nodes.map { if (it.id == id) it.copy(x = clean(x), y = clean(y)) else it })

    fun setVal(g: Graph, id: Int, key: String, value: Float): Graph =
        g.copy(nodes = g.nodes.map { n ->
            if (n.id == id && key in defaultVals(n.kind)) n.copy(vals = n.vals + (key to clean(value))) else n
        })

    /** A wire from the node [from] into [input] of the node [to]. An input takes one wire: a new one replaces the old. */
    fun connect(g: Graph, from: Int, to: Int, input: String): Graph {
        val a = g.node(from) ?: throw IllegalArgumentException("There is no node $from.")
        val b = g.node(to) ?: throw IllegalArgumentException("There is no node $to.")
        require(hasOutput(a.kind)) { "The output node gives nothing out." }
        require(input in inputsOf(b.kind)) { "The ${b.kind} node has no input \"$input\"." }
        require(from != to) { "A node cannot be wired into itself." }
        val without = g.copy(wires = g.wires.filter { !(it.to == to && it.input == input) })
        val next = without.copy(wires = without.wires + Wire(from, to, input))
        require(!hasCycle(next)) { "That wire would make a loop." }
        return next
    }

    fun disconnect(g: Graph, to: Int, input: String): Graph = g.copy(wires = g.wires.filter { !(it.to == to && it.input == input) })

    private fun hasCycle(g: Graph): Boolean {
        val state = HashMap<Int, Int>() // 1 = on the way, 2 = done
        fun visit(id: Int): Boolean {
            when (state[id]) { 1 -> return true; 2 -> return false }
            state[id] = 1
            for (w in g.wires) if (w.to == id && visit(w.from)) return true
            state[id] = 2
            return false
        }
        return g.nodes.any { visit(it.id) }
    }

    // ---- the shader text

    /** What a node gives out. */
    fun typeOf(g: Graph, id: Int): Type {
        val n = g.node(id) ?: return Type.FLOAT
        return when (n.kind) {
            "picture", "colour" -> Type.VEC3
            "time", "noise", "gradient", "water", "dissolve" -> Type.FLOAT
            "multiply", "add" -> promote(inType(g, n, "a"), inType(g, n, "b"))
            "mix" -> promote(inType(g, n, "a"), inType(g, n, "b"))
            else -> Type.VEC3
        }
    }

    private fun promote(a: Type, b: Type): Type = if (a == Type.VEC3 || b == Type.VEC3) Type.VEC3 else Type.FLOAT

    /** The type that arrives at an input: the node it is wired to, or a plain number when there is no wire. */
    private fun inType(g: Graph, n: Node, input: String): Type = g.wireTo(n.id, input)?.let { typeOf(g, it.from) } ?: Type.FLOAT

    private fun lit(f: Float): String {
        val v = clean(f)
        val s = v.toString()
        return if (s.contains('E') || s.contains('e')) String.format(Locale.US, "%.6f", v) else s
    }

    private fun coerce(expr: String, from: Type, to: Type): String = when {
        from == to -> expr
        from == Type.FLOAT -> "vec3($expr)"
        else -> "($expr).x"
    }

    /** The helper functions a noise node needs. They come before `shade` in the file (a shader file may hold helpers, see ShaderHook). */
    private const val NOISE_HELPERS = "float kbHash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }\n" +
        "float kbNoise(vec2 p) {\n" +
        "  vec2 i = floor(p);\n" +
        "  vec2 f = fract(p);\n" +
        "  f = f * f * (3.0 - 2.0 * f);\n" +
        "  float a = kbHash(i);\n" +
        "  float b = kbHash(i + vec2(1.0, 0.0));\n" +
        "  float c = kbHash(i + vec2(0.0, 1.0));\n" +
        "  float d = kbHash(i + vec2(1.0, 1.0));\n" +
        "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n" +
        "}\n"

    /** The shader text for a graph, with [source] (the graph file) named in the first line. */
    fun generate(g: Graph, source: String): String {
        require(!hasCycle(g)) { "The wires make a loop." }
        val order = ArrayList<Int>()
        val seen = HashSet<Int>()
        fun visit(id: Int) {
            if (!seen.add(id)) return
            for (w in g.wires) if (w.to == id) visit(w.from)
            order += id
        }
        visit(g.output.id)
        val sb = StringBuilder()
        sb.append("// Made by the shader graph from ").append(source).append(". Change the graph: the next change of the graph writes this file again.\n")
        val alphaWire = g.wireTo(g.output.id, "alpha")
        if (alphaWire != null) sb.append("// The alpha only cuts pixels when the object's material has alphaCut above 0 (the engine drops a pixel whose alpha is below alphaCut).\n")
        if (order.any { g.node(it)?.kind == "noise" }) sb.append(NOISE_HELPERS)
        sb.append(ShaderHook.SIGNATURE).append(" {\n")
        fun arg(n: Node, input: String, want: Type): String {
            val w = g.wireTo(n.id, input)
            return if (w != null) coerce("n${w.from}", typeOf(g, w.from), want)
            else coerce(lit(n.vals[input] ?: defaultVals(n.kind)[input] ?: 0f), Type.FLOAT, want)
        }
        for (id in order) {
            val n = g.node(id) ?: continue
            if (n.kind == "output") continue
            val t = typeOf(g, id)
            val glType = if (t == Type.VEC3) "vec3" else "float"
            val expr = when (n.kind) {
                "picture" -> "base.rgb"
                "colour" -> "vec3(${lit(n.vals["r"] ?: 0f)}, ${lit(n.vals["g"] ?: 0f)}, ${lit(n.vals["b"] ?: 0f)})"
                "time" -> "time"
                "noise" -> "kbNoise(uv * ${arg(n, "scale", Type.FLOAT)})"
                "gradient" -> "uv.y"
                "water" -> {
                    val sc = arg(n, "scale", Type.FLOAT)
                    val sp = arg(n, "speed", Type.FLOAT)
                    "0.5 + 0.25 * sin(uv.x * $sc + time * $sp) + 0.25 * sin(uv.y * $sc * 1.3 - time * $sp * 0.7)"
                }
                "dissolve" -> "step(${arg(n, "amount", Type.FLOAT)}, ${arg(n, "value", Type.FLOAT)})"
                "multiply" -> "${arg(n, "a", t)} * ${arg(n, "b", t)}"
                "add" -> "${arg(n, "a", t)} + ${arg(n, "b", t)}"
                else -> "mix(${arg(n, "a", t)}, ${arg(n, "b", t)}, ${arg(n, "t", Type.FLOAT)})"
            }
            sb.append("  ").append(glType).append(" n").append(id).append(" = ").append(expr).append(";\n")
        }
        val out = g.output
        val w = g.wireTo(out.id, "colour")
        val colour = if (w != null) coerce("n${w.from}", typeOf(g, w.from), Type.VEC3) else "base.rgb"
        val alpha = if (alphaWire != null) coerce("n${alphaWire.from}", typeOf(g, alphaWire.from), Type.FLOAT) else "base.a"
        sb.append("  return vec4(").append(colour).append(", ").append(alpha).append(");\n")
        sb.append("}\n")
        return sb.toString()
    }

    /** A short description of a graph for the MCP tool: its nodes and wires in words. */
    fun describe(g: Graph): String {
        val sb = StringBuilder()
        for (n in g.nodes) {
            sb.append("node ").append(n.id).append(": ").append(n.kind)
            val v = defaultVals(n.kind).keys.filter { n.kind == "colour" || g.wireTo(n.id, it) == null }
            if (v.isNotEmpty()) sb.append(" (").append(v.joinToString(", ") { it + " = " + lit(n.vals[it] ?: 0f) }).append(")")
            sb.append('\n')
        }
        for (w in g.wires) sb.append("wire: node ").append(w.from).append(" into ").append(w.input).append(" of node ").append(w.to).append('\n')
        if (g.wires.isEmpty()) sb.append("no wires\n")
        return sb.toString().trimEnd()
    }
}
