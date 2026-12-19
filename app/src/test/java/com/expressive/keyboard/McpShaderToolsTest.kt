package com.expressive.keyboard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 11, PocketLight Shaders: the MCP tools check_shader and set_object_shader, with a fake writer. */
class McpShaderToolsTest {
    private class FakeWriter(var text: String?, var on: Boolean = true) : StudioWriter {
        var saves = 0
        override fun allowed() = on
        override fun stored(project: String): String? = if (project == "my.t") text else null
        override fun save(project: String, old: String, new: String) { saves++; text = new }
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }

    private val scene = """
{
  "format": "kb-scene", "version": 1, "name": "T",
  "models": { "box": "cube" },
  "objects": [
    { "id": "w1", "model": "box", "pos": [0, 0, 0] },
    { "id": "w2", "model": "box", "pos": [2, 0, 0] }
  ]
}
"""

    private val goodShader = "vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time) { return base; }"

    private fun writer(): FakeWriter {
        var p = PluginPackage.newPlugin("my.t", "T", true)
        p = PluginPackage.add(p, "scenes/t.json", scene)
        p = PluginPackage.add(p, "shaders/pulse.frag", goodShader)
        p = PluginPackage.add(p, "shaders/bad.frag", "float f() { return 1.0; }")
        return FakeWriter(p)
    }

    private fun call(w: FakeWriter, name: String, args: String): String =
        (McpMaterials.tools(w) + McpShaders.tools(w)).first { it.name == name }.run(JSONObject(args))

    private fun codeOf(block: () -> Unit): String? = try { block(); null } catch (e: McpError) { e.code }

    private fun sceneText(w: FakeWriter): String = PluginPackage.read(w.text!!, "scenes/t.json")!!

    @Test fun fourToolsEachWithDescriptionAndDoc() {
        val tools = McpShaders.tools(writer())
        assertEquals(listOf("check_shader", "set_object_shader", "shader_status", "write_starter_shader"), tools.map { it.name })
        for (t in tools) { assertTrue(t.description.isNotBlank()); assertTrue(t.doc.isNotBlank()); JSONObject(t.schema) }
        assertTrue(tools[0].readOnly)
        assertFalse(tools[1].readOnly)
        assertTrue(tools[2].readOnly)
        assertFalse(tools[3].readOnly)
    }

    // 12.2.0 beta 75: write_starter_shader
    @Test fun aStarterShaderIsWrittenAsANewFileAndNeverReplacesOne() {
        val w = writer()
        val said = call(w, "write_starter_shader", """{"project":"my.t","starter":"toon"}""")
        assertTrue(said, said.startsWith("Saved."))
        assertEquals(1, w.saves)
        assertEquals(StarterShaders.text("toon"), PluginPackage.read(w.text!!, "shaders/toon.frag"))
        assertEquals("E_ARGS", codeOf { call(w, "write_starter_shader", """{"project":"my.t","starter":"toon"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "write_starter_shader", """{"project":"my.t","starter":"glass"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "write_starter_shader", """{"project":"my.t","starter":"pbr_lite","path":"scenes/x.json"}""") })
        assertEquals(1, w.saves)
        val dry = call(w, "write_starter_shader", """{"project":"my.t","starter":"pbr_lite","dry_run":true}""")
        assertTrue(dry, dry.startsWith("Dry run:"))
        assertEquals(1, w.saves)
    }

    @Test fun writeSwitchOffRefusesTheStarterShader() {
        val w = writer().also { it.on = false }
        assertEquals("E_WRITE_OFF", codeOf { call(w, "write_starter_shader", """{"project":"my.t","starter":"toon"}""") })
        assertEquals(0, w.saves)
    }

    @Test fun aSlotTakesANormalMapAndAnEnvironmentPicture() {
        var p = writer().text!!
        p = PluginPackage.add(p, "textures/n.png", "x")
        p = PluginPackage.add(p, "textures/e.png", "x")
        val w = FakeWriter(p)
        val said = call(w, "set_material_slot", """{"project":"my.t","name":"metal","shader":"shaders/pulse.frag","normalMap":"textures/n.png","envMap":"textures/e.png","objects":["w1"]}""")
        assertTrue(said, said.contains("metal"))
        val t = sceneText(w)
        assertTrue(t, t.contains("normalMap") && t.contains("textures/n.png") && t.contains("envMap") && t.contains("textures/e.png"))
        val m = SceneMaterial()
        m.apply(mapOf("normalMap" to "textures/n.png", "envMap" to "textures/e.png"))
        assertEquals("textures/n.png", m.normalMap)
        assertEquals("textures/e.png", m.copy().envMap)
    }

    @Test fun checkShaderReadsAFileOrCode() {
        val w = writer()
        val ok = call(w, "check_shader", """{"project":"my.t","path":"shaders/pulse.frag"}""")
        assertTrue(ok, ok.contains("looks right"))
        val bad = call(w, "check_shader", """{"project":"my.t","path":"shaders/bad.frag"}""")
        assertTrue(bad, bad.contains("Problem:"))
        val code = call(w, "check_shader", """{"project":"my.t","code":"void main() {}"}""")
        assertTrue(code, code.contains("Problem:"))
        assertEquals(0, w.saves)
    }

    @Test fun checkShaderRefusesBadCalls() {
        val w = writer()
        assertEquals("E_ARGS", codeOf { call(w, "check_shader", """{"project":"my.t"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "check_shader", """{"project":"my.t","path":"main.lua"}""") })
        assertEquals("E_NOT_FOUND", codeOf { call(w, "check_shader", """{"project":"my.t","path":"shaders/none.frag"}""") })
        assertEquals("E_NOT_FOUND", codeOf { call(w, "check_shader", """{"project":"other","path":"shaders/pulse.frag"}""") })
    }

    @Test fun writeSwitchOffRefusesSetObjectShader() {
        val w = writer().also { it.on = false }
        assertEquals("E_WRITE_OFF", codeOf { call(w, "set_object_shader", """{"project":"my.t","object":"w1","shader":"shaders/pulse.frag"}""") })
        assertEquals(0, w.saves)
    }

    @Test fun aShaderIsPutOnAnObjectAndTakenOff() {
        val w = writer()
        val said = call(w, "set_object_shader", """{"project":"my.t","object":"w1","shader":"shaders/pulse.frag"}""")
        assertTrue(said, said.contains("shaders/pulse.frag"))
        assertEquals(1, w.saves)
        assertTrue(sceneText(w), sceneText(w).contains("shaders/pulse.frag"))
        val listed = call(w, "scene_materials", """{"project":"my.t"}""")
        assertTrue(listed, listed.contains("w1: shader shaders/pulse.frag"))
        call(w, "set_object_shader", """{"project":"my.t","object":"w1","shader":""}""")
        assertEquals(2, w.saves)
        assertFalse(sceneText(w), sceneText(w).contains("shaders/pulse.frag"))
    }

    @Test fun aDryRunSavesNothing() {
        val w = writer()
        val said = call(w, "set_object_shader", """{"project":"my.t","object":"w1","shader":"shaders/pulse.frag","dry_run":true}""")
        assertTrue(said, said.startsWith("Dry run:"))
        assertEquals(0, w.saves)
        assertFalse(sceneText(w).contains("shaders/pulse.frag"))
    }

    @Test fun badCallsAreRefusedAndNothingIsSaved() {
        val w = writer()
        assertEquals("E_ARGS", codeOf { call(w, "set_object_shader", """{"project":"my.t","shader":"shaders/pulse.frag"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "set_object_shader", """{"project":"my.t","object":"w1"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "set_object_shader", """{"project":"my.t","object":"w1","shader":"main.lua"}""") })
        assertEquals("E_NOT_FOUND", codeOf { call(w, "set_object_shader", """{"project":"my.t","object":"w1","shader":"shaders/none.frag"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "set_object_shader", """{"project":"my.t","object":"w1","shader":"shaders/bad.frag"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "set_object_shader", """{"project":"my.t","object":"nobody","shader":"shaders/pulse.frag"}""") })
        assertEquals(0, w.saves)
    }

    // 12.2.0 beta 15: set_material_slot takes a shader
    @Test fun aSlotTakesAShaderAndGivesItBack() {
        val w = writer()
        val said = call(w, "set_material_slot", """{"project":"my.t","name":"glow","shader":"shaders/pulse.frag","objects":["w1"]}""")
        assertTrue(said, said.contains("glow"))
        assertEquals(1, w.saves)
        val listed = call(w, "scene_materials", """{"project":"my.t"}""")
        assertTrue(listed, listed.contains("shader shaders/pulse.frag"))
        call(w, "set_material_slot", """{"project":"my.t","name":"glow","shader":""}""")
        assertEquals(2, w.saves)
        assertFalse(sceneText(w), sceneText(w).contains("shaders/pulse.frag"))
    }

    @Test fun slotShaderBadCallsAreRefusedAndNothingIsSaved() {
        val off = writer().also { it.on = false }
        assertEquals("E_WRITE_OFF", codeOf { call(off, "set_material_slot", """{"project":"my.t","name":"glow","shader":"shaders/pulse.frag"}""") })
        assertEquals(0, off.saves)
        val w = writer()
        assertEquals("E_ARGS", codeOf { call(w, "set_material_slot", """{"project":"my.t","name":"glow","shader":"main.lua"}""") })
        assertEquals("E_NOT_FOUND", codeOf { call(w, "set_material_slot", """{"project":"my.t","name":"glow","shader":"shaders/none.frag"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "set_material_slot", """{"project":"my.t","name":"glow","shader":"shaders/bad.frag"}""") })
        val dry = call(w, "set_material_slot", """{"project":"my.t","name":"glow","shader":"shaders/pulse.frag","dry_run":true}""")
        assertTrue(dry, dry.startsWith("Dry run:"))
        assertEquals(0, w.saves)
    }
}
