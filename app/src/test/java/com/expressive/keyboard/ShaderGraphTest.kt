package com.expressive.keyboard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 13, PocketLight Shaders: the node graph (ShaderGraph) and its MCP tools, with a fake writer. */
class ShaderGraphTest {
    private fun failure(block: () -> Unit): String? = try { block(); null } catch (e: IllegalArgumentException) { e.message }

    private val src = "shaders/g.graph.json"

    // ---- 12.2.0 beta 14: noise, gradient, water, dissolve and the alpha socket of the output

    /** The starter graph with the extra nodes added one after the other; their ids are 5, 6, ... */
    private fun with(vararg kinds: String): ShaderGraph.Graph {
        var g = ShaderGraph.starter()
        for (k in kinds) g = ShaderGraph.addNode(g, k, 0f, 0f)
        return g
    }

    @Test fun theNewKindsAreKnownAndGiveOutANumber() {
        for (k in listOf("noise", "gradient", "water", "dissolve")) {
            assertTrue(k, k in ShaderGraph.KINDS)
            val g = with(k)
            assertEquals(k, ShaderGraph.Type.FLOAT, ShaderGraph.typeOf(g, 5))
        }
        assertEquals(listOf("colour", "alpha"), ShaderGraph.inputsOf("output"))
        assertEquals(listOf("scale"), ShaderGraph.inputsOf("noise"))
        assertEquals(listOf("scale", "speed"), ShaderGraph.inputsOf("water"))
        assertEquals(listOf("value", "amount"), ShaderGraph.inputsOf("dissolve"))
        assertTrue(ShaderGraph.inputsOf("gradient").isEmpty())
    }

    @Test fun aNoiseNodeWritesTheHelperOnceAndUsesTheScale() {
        var g = with("noise", "noise")
        g = ShaderGraph.setVal(g, 5, "scale", 8f)
        g = ShaderGraph.connect(g, 5, 3, "t")
        g = ShaderGraph.connect(g, 6, 3, "a")
        val code = ShaderGraph.generate(g, src)
        assertTrue(code, code.contains("float kbNoise(vec2 p) {"))
        assertEquals(code, 1, Regex("float kbNoise\\(").findAll(code).count())
        assertEquals(code, 1, Regex("float kbHash\\(").findAll(code).count())
        assertTrue(code, code.contains("  float n5 = kbNoise(uv * 8.0);\n"))
        assertTrue(code, code.contains("  float n6 = kbNoise(uv * 5.0);\n"))
        // the helpers come before shade
        assertTrue(code, code.indexOf("float kbNoise") < code.indexOf(ShaderHook.SIGNATURE))
        val report = ShaderHook.check(code)
        assertTrue(report.errors.joinToString(), report.ok)
        assertFalse(ShaderHook.usesTime(code))
    }

    @Test fun aNoiseNodeThatLeadsNowhereWritesNoHelper() {
        val code = ShaderGraph.generate(with("noise"), src)
        assertFalse(code, code.contains("kbNoise"))
        assertFalse(code, code.contains("kbHash"))
    }

    @Test fun aGradientIsTheVOfThePicture() {
        var g = with("gradient")
        g = ShaderGraph.connect(g, 5, 3, "t")
        val code = ShaderGraph.generate(g, src)
        assertTrue(code, code.contains("  float n5 = uv.y;\n"))
        assertTrue(code, code.contains("mix(n1, n2, n5)"))
        assertTrue(ShaderHook.check(code).ok)
    }

    @Test fun aWaterNodeReadsTheTime() {
        var g = with("water")
        g = ShaderGraph.setVal(g, 5, "scale", 4f)
        g = ShaderGraph.setVal(g, 5, "speed", 2f)
        g = ShaderGraph.connect(g, 5, 3, "t")
        val code = ShaderGraph.generate(g, src)
        assertTrue(code, code.contains("  float n5 = 0.5 + 0.25 * sin(uv.x * 4.0 + time * 2.0) + 0.25 * sin(uv.y * 4.0 * 1.3 - time * 2.0 * 0.7);\n"))
        assertTrue(ShaderHook.check(code).ok)
        assertTrue(ShaderHook.usesTime(code))
    }

    @Test fun aWaterNodeThatLeadsNowhereDoesNotMakeTheSceneMove() {
        assertFalse(ShaderHook.usesTime(ShaderGraph.generate(with("water"), src)))
    }

    @Test fun aWiredScaleIsUsedInsteadOfItsNumber() {
        var g = with("noise", "time")
        g = ShaderGraph.connect(g, 6, 5, "scale")
        g = ShaderGraph.connect(g, 5, 3, "t")
        val code = ShaderGraph.generate(g, src)
        assertTrue(code, code.contains("  float n5 = kbNoise(uv * n6);\n"))
    }

    @Test fun aColourWiredIntoANumberInputUsesItsFirstChannel() {
        var g = with("noise")
        g = ShaderGraph.connect(g, 2, 5, "scale")
        g = ShaderGraph.connect(g, 5, 3, "t")
        val code = ShaderGraph.generate(g, src)
        assertTrue(code, code.contains("kbNoise(uv * (n2).x)"))
    }

    @Test fun dissolveWiredIntoTheAlphaMakesTheAlphaAStep() {
        var g = with("noise", "dissolve")
        g = ShaderGraph.setVal(g, 6, "amount", 0.3f)
        g = ShaderGraph.connect(g, 5, 6, "value")
        g = ShaderGraph.connect(g, 6, 4, "alpha")
        val code = ShaderGraph.generate(g, src)
        assertTrue(code, code.contains("  float n6 = step(0.3, n5);\n"))
        assertTrue(code, code.contains("  return vec4(n3, n6);\n"))
        assertTrue(code, code.contains("alphaCut"))
        val report = ShaderHook.check(code)
        assertTrue(report.errors.joinToString(), report.ok)
    }

    @Test fun anAlphaThatIsAColourUsesItsFirstChannel() {
        val g = ShaderGraph.connect(ShaderGraph.starter(), 3, 4, "alpha")
        val code = ShaderGraph.generate(g, src)
        assertTrue(code, code.contains("(n3).x);\n"))
    }

    @Test fun withNothingWiredIntoTheAlphaTheObjectsOwnAlphaStaysAndNoNoteIsWritten() {
        val code = ShaderGraph.generate(ShaderGraph.starter(), src)
        assertTrue(code, code.contains(", base.a);\n"))
        assertFalse(code, code.contains("alphaCut"))
    }

    @Test fun theNewNodesAndTheAlphaWireSurviveTheFile() {
        var g = with("noise", "dissolve", "water", "gradient")
        g = ShaderGraph.connect(g, 5, 6, "value")
        g = ShaderGraph.connect(g, 6, 4, "alpha")
        g = ShaderGraph.setVal(g, 7, "speed", 3.5f)
        assertEquals(g, ShaderGraph.parse(ShaderGraph.toJson(g)))
    }

    @Test fun aGraphFileFromBeta13StillOpens() {
        val old = """{"format":"kb-shader-graph","version":1,"nodes":[{"id":1,"kind":"picture","x":0,"y":0},{"id":2,"kind":"output","x":100,"y":0}],"wires":[{"from":1,"to":2,"input":"colour"}]}"""
        val g = ShaderGraph.parse(old)
        assertTrue(ShaderGraph.generate(g, src).contains("  return vec4(n1, base.a);\n"))
    }

    @Test fun aWireIntoTheAlphaOfAnotherNodeIsRefused() {
        val g = with("noise")
        assertNotNull(failure { ShaderGraph.connect(g, 5, 3, "alpha") })
        assertNotNull(failure { ShaderGraph.parse("""{"nodes":[{"id":1,"kind":"gradient"},{"id":2,"kind":"output"}],"wires":[{"from":1,"to":2,"input":"zz"}]}""") })
    }

    @Test fun describeNamesTheNewNodesAndTheirNumbers() {
        val text = ShaderGraph.describe(with("noise", "dissolve"))
        assertTrue(text, text.contains("node 5: noise (scale = 5.0)"))
        assertTrue(text, text.contains("node 6: dissolve (value = 0.5, amount = 0.5)"))
    }

    @Test fun starterMakesTheMixOfPictureAndColour() {
        val code = ShaderGraph.generate(ShaderGraph.starter(), src)
        assertTrue(code, code.startsWith("// Made by the shader graph from $src."))
        assertTrue(code, code.contains("${ShaderHook.SIGNATURE} {\n"))
        assertTrue(code, code.contains("  vec3 n1 = base.rgb;\n"))
        assertTrue(code, code.contains("  vec3 n2 = vec3(0.2, 0.6, 1.0);\n"))
        assertTrue(code, code.contains("  vec3 n3 = mix(n1, n2, 0.5);\n"))
        assertTrue(code, code.contains("  return vec4(n3, base.a);\n"))
    }

    @Test fun theMadeTextPassesTheTextCheckAndDoesNotUseTheTime() {
        val code = ShaderGraph.generate(ShaderGraph.starter(), src)
        val report = ShaderHook.check(code)
        assertTrue(report.errors.joinToString(), report.ok)
        assertTrue(report.warnings.isEmpty())
        assertFalse(ShaderHook.usesTime(code))
    }

    @Test fun anEmptyOutputShowsTheObjectsOwnColour() {
        val g = ShaderGraph.Graph(listOf(ShaderGraph.Node(1, "output", 0f, 0f, emptyMap())), emptyList())
        assertTrue(ShaderGraph.generate(g, src).contains("  return vec4(base.rgb, base.a);\n"))
    }

    @Test fun fileTextReadsBackTheSameGraph() {
        val g = ShaderGraph.starter()
        assertEquals(g, ShaderGraph.parse(ShaderGraph.toJson(g)))
    }

    @Test fun aTimeNodeThatReachesTheOutputMakesTheShaderUseTheTime() {
        var g = ShaderGraph.addNode(ShaderGraph.starter(), "time", 0f, 0f)
        assertEquals(5, g.nodes.last().id)
        // not wired yet: not written into the shader
        assertFalse(ShaderGraph.generate(g, src).contains("n5"))
        g = ShaderGraph.connect(g, 5, 3, "t")
        val code = ShaderGraph.generate(g, src)
        assertTrue(code, code.contains("  float n5 = time;\n"))
        assertTrue(code, code.contains("mix(n1, n2, n5)"))
        assertTrue(ShaderHook.usesTime(code))
    }

    @Test fun aNumberNextToAColourIsUsedForEachChannel() {
        var g = ShaderGraph.addNode(ShaderGraph.starter(), "time", 0f, 0f)
        g = ShaderGraph.addNode(g, "multiply", 0f, 0f)
        g = ShaderGraph.connect(g, 2, 6, "a")
        g = ShaderGraph.connect(g, 5, 6, "b")
        g = ShaderGraph.connect(g, 6, 3, "b")
        assertEquals(ShaderGraph.Type.VEC3, ShaderGraph.typeOf(g, 6))
        val code = ShaderGraph.generate(g, src)
        assertTrue(code, code.contains("  vec3 n6 = n2 * vec3(n5);\n"))
        assertTrue(code, code.contains("mix(n1, n6, 0.5)"))
        assertTrue(ShaderHook.check(code).ok)
    }

    @Test fun twoNumbersStayANumberAndFeedAColourThroughVec3() {
        var g = ShaderGraph.addNode(ShaderGraph.starter(), "add", 0f, 0f)
        g = ShaderGraph.setVal(g, 5, "a", 0.25f)
        g = ShaderGraph.setVal(g, 5, "b", 0.5f)
        g = ShaderGraph.connect(g, 5, 4, "colour")
        assertEquals(ShaderGraph.Type.FLOAT, ShaderGraph.typeOf(g, 5))
        val code = ShaderGraph.generate(g, src)
        assertTrue(code, code.contains("  float n5 = 0.25 + 0.5;\n"))
        assertTrue(code, code.contains("  return vec4(vec3(n5), base.a);\n"))
    }

    @Test fun aSmallNumberIsNeverWrittenWithAnExponent() {
        val g = ShaderGraph.setVal(ShaderGraph.starter(), 2, "r", 0.0001f)
        val code = ShaderGraph.generate(g, src)
        assertTrue(code, code.contains("vec3(0.000100, 0.6, 1.0)"))
        assertFalse(code.contains("E-"))
    }

    @Test fun aWireThatWouldMakeALoopIsRefused() {
        var g = ShaderGraph.addNode(ShaderGraph.starter(), "multiply", 0f, 0f)
        g = ShaderGraph.addNode(g, "add", 0f, 0f)
        g = ShaderGraph.connect(g, 5, 6, "a")
        val why = failure { ShaderGraph.connect(g, 6, 5, "a") }
        assertNotNull(why)
        assertTrue(why!!, why.contains("loop"))
        assertNotNull(failure { ShaderGraph.connect(g, 5, 5, "a") })
    }

    @Test fun theOutputGivesNothingOutAndCannotBeDeletedOrAddedTwice() {
        val g = ShaderGraph.starter()
        assertNotNull(failure { ShaderGraph.connect(g, 4, 3, "a") })
        assertNotNull(failure { ShaderGraph.removeNode(g, 4) })
        assertNotNull(failure { ShaderGraph.addNode(g, "output", 0f, 0f) })
        assertNotNull(failure { ShaderGraph.connect(g, 1, 3, "zz") })
    }

    @Test fun anInputTakesOneWireAndDeletingANodeTakesItsWires() {
        var g = ShaderGraph.addNode(ShaderGraph.starter(), "colour", 0f, 0f)
        g = ShaderGraph.connect(g, 5, 3, "b")
        assertEquals(1, g.wires.count { it.to == 3 && it.input == "b" })
        assertEquals(5, g.wireTo(3, "b")!!.from)
        g = ShaderGraph.removeNode(g, 5)
        assertNull(g.wireTo(3, "b"))
        assertEquals(2, g.wires.size)
        assertNull(ShaderGraph.disconnect(g, 3, "a").wireTo(3, "a"))
    }

    @Test fun aGraphFileThatCannotBeDrawnSaysWhy() {
        assertTrue(failure { ShaderGraph.parse("not json") }!!.contains("JSON"))
        assertTrue(failure { ShaderGraph.parse("""{"nodes":[{"id":1,"kind":"picture"}]}""") }!!.contains("exactly one output"))
        assertTrue(failure { ShaderGraph.parse("""{"nodes":[{"id":1,"kind":"noise"},{"id":2,"kind":"output"}]}""") }!!.contains("noise"))
        assertTrue(failure { ShaderGraph.parse("""{"nodes":[{"id":1,"kind":"output"}],"wires":[{"from":9,"to":1,"input":"colour"}]}""") }!!.contains("does not exist"))
        assertTrue(failure { ShaderGraph.parse("""{"nodes":[{"id":1,"kind":"time"},{"id":2,"kind":"output"}],"wires":[{"from":1,"to":2,"input":"x"}]}""") }!!.contains("no input"))
        val loop = """{"nodes":[{"id":1,"kind":"add"},{"id":2,"kind":"add"},{"id":3,"kind":"output"}],"wires":[{"from":1,"to":2,"input":"a"},{"from":2,"to":1,"input":"a"}]}"""
        assertTrue(failure { ShaderGraph.parse(loop) }!!.contains("loop"))
    }

    @Test fun fileNames() {
        assertEquals("shaders/pulse.graph.json", ShaderGraph.graphPathOf("shaders/pulse.frag"))
        assertEquals("shaders/pulse.graph.json", ShaderGraph.graphPathOf("shaders/pulse.glsl"))
        assertNull(ShaderGraph.graphPathOf("shaders/pulse.txt"))
        assertEquals("shaders/graph1.frag", ShaderGraph.freshName(emptyList()))
        assertEquals("shaders/graph2.frag", ShaderGraph.freshName(listOf("shaders/graph1.frag")))
        assertEquals("shaders/graph3.frag", ShaderGraph.freshName(listOf("shaders/graph1.graph.json", "shaders/graph2.frag")))
    }

    // ---- the MCP tools

    private class FakeWriter(var text: String?, var on: Boolean = true) : StudioWriter {
        var saves = 0
        override fun allowed() = on
        override fun stored(project: String): String? = if (project == "my.t") text else null
        override fun save(project: String, old: String, new: String) { saves++; text = new }
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }

    private fun writer(): FakeWriter {
        var p = PluginPackage.newPlugin("my.t", "T", true)
        p = PluginPackage.add(p, "shaders/pulse.frag", "vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time) { return base; }")
        return FakeWriter(p)
    }

    private fun call(w: FakeWriter, name: String, json: JSONObject): String = McpShaderGraphs.tools(w).first { it.name == name }.run(json)

    private fun codeOf(block: () -> Unit): String? = try { block(); null } catch (e: McpError) { e.code }

    private fun args(path: String, graph: String? = ShaderGraph.toJson(ShaderGraph.starter())): JSONObject =
        JSONObject().put("project", "my.t").put("path", path).also { if (graph != null) it.put("graph", graph) }

    @Test fun twoToolsEachWithDescriptionAndDoc() {
        val tools = McpShaderGraphs.tools(writer())
        assertEquals(listOf("shader_graph", "write_shader_graph"), tools.map { it.name })
        for (t in tools) { assertTrue(t.description.isNotBlank()); assertTrue(t.doc.isNotBlank()); JSONObject(t.schema) }
        assertTrue(tools[0].readOnly)
        assertFalse(tools[1].readOnly)
    }

    @Test fun writeSavesTheShaderAndItsGraphInOneStep() {
        val w = writer()
        val out = call(w, "write_shader_graph", args("shaders/g.frag"))
        assertTrue(out, out.startsWith("Saved."))
        assertEquals(1, w.saves)
        val code = PluginPackage.read(w.text!!, "shaders/g.frag")!!
        assertTrue(code, code.contains("mix(n1, n2, 0.5)"))
        assertEquals(ShaderGraph.starter(), ShaderGraph.parse(PluginPackage.read(w.text!!, "shaders/g.graph.json")!!))
    }

    @Test fun aDryRunSavesNothing() {
        val w = writer()
        val out = call(w, "write_shader_graph", args("shaders/g.frag").put("dry_run", true))
        assertTrue(out, out.startsWith("Dry run:"))
        assertEquals(0, w.saves)
        assertNull(PluginPackage.read(w.text!!, "shaders/g.frag"))
    }

    @Test fun writeNeedsTheSwitchAndNeverReplacesHandWrittenCode() {
        val off = FakeWriter(writer().text, on = false)
        assertEquals("E_WRITE_OFF", codeOf { call(off, "write_shader_graph", args("shaders/g.frag")) })
        val w = writer()
        assertEquals("E_ARGS", codeOf { call(w, "write_shader_graph", args("shaders/pulse.frag")) })
        assertEquals(0, w.saves)
        assertEquals("E_ARGS", codeOf { call(w, "write_shader_graph", args("shaders/g.frag", graph = null)) })
        assertEquals("E_ARGS", codeOf { call(w, "write_shader_graph", args("shaders/g.frag", graph = """{"nodes":[]}""")) })
        assertEquals("E_ARGS", codeOf { call(w, "write_shader_graph", args("scenes/g.json")) })
        assertEquals(0, w.saves)
    }

    @Test fun aGraphMadeBeforeCanBeWrittenAgain() {
        val w = writer()
        call(w, "write_shader_graph", args("shaders/g.frag"))
        val g2 = ShaderGraph.setVal(ShaderGraph.starter(), 3, "t", 0.9f)
        val out = call(w, "write_shader_graph", args("shaders/g.frag", ShaderGraph.toJson(g2)))
        assertTrue(out, out.startsWith("Saved."))
        assertEquals(2, w.saves)
        assertTrue(PluginPackage.read(w.text!!, "shaders/g.frag")!!.contains("mix(n1, n2, 0.9)"))
    }

    @Test fun readShowsTheGraphFileAndTheMadeText() {
        val w = writer()
        call(w, "write_shader_graph", args("shaders/g.frag"))
        val out = call(w, "shader_graph", JSONObject().put("project", "my.t").put("path", "shaders/g.frag"))
        assertTrue(out, out.contains("Graph file shaders/g.graph.json:"))
        assertTrue(out, out.contains("node 3: mix"))
        assertTrue(out, out.contains("wire: node 1 into a of node 3"))
        assertTrue(out, out.contains("Shader text the graph makes:"))
        assertTrue(out, out.contains("The text check passes."))
    }

    @Test fun readOfAShaderNoGraphMadeIsNotFoundAndAnInlineGraphSavesNothing() {
        val w = writer()
        assertEquals("E_NOT_FOUND", codeOf { call(w, "shader_graph", JSONObject().put("project", "my.t").put("path", "shaders/pulse.frag")) })
        val out = call(w, "shader_graph", JSONObject().put("project", "my.t").put("graph", ShaderGraph.toJson(ShaderGraph.starter())))
        assertTrue(out, out.contains("nothing was saved"))
        assertEquals(0, w.saves)
        assertEquals("E_ARGS", codeOf { call(w, "shader_graph", JSONObject().put("project", "my.t").put("graph", "oops")) })
    }
}
