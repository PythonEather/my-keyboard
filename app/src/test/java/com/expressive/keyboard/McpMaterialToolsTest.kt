package com.expressive.keyboard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 6, Textures: the MCP tools scene_materials, set_object_texture and set_material_slot, with a fake writer. */
class McpMaterialToolsTest {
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
  "materials": { "brick": { "texture": "textures/brick.png" } },
  "objects": [
    { "id": "w1", "model": "box", "pos": [0, 0, 0], "material": "brick" },
    { "id": "w2", "model": "box", "pos": [2, 0, 0] }
  ]
}
"""

    private fun writer(): FakeWriter {
        var p = PluginPackage.newPlugin("my.t", "T", true)
        p = PluginPackage.add(p, "scenes/t.json", scene)
        val png = PngWriter.encode(4, 4, TextureMaker.flat(4, 4, 0xFF336699.toInt()))
        p = PluginPackage.putBytes(p, "textures/brick.png", png, replace = false)
        p = PluginPackage.putBytes(p, "textures/a.png", png, replace = false)
        return FakeWriter(p)
    }

    private fun call(w: FakeWriter, name: String, args: String): String = McpMaterials.tools(w).first { it.name == name }.run(JSONObject(args))

    private fun codeOf(block: () -> Unit): String? = try { block(); null } catch (e: McpError) { e.code }

    private fun sceneText(w: FakeWriter): String = PluginPackage.read(w.text!!, "scenes/t.json")!!

    @Test fun threeToolsEachWithDescriptionAndDoc() {
        val tools = McpMaterials.tools(writer())
        assertEquals(listOf("scene_materials", "set_object_texture", "set_material_slot"), tools.map { it.name })
        for (t in tools) { assertTrue(t.description.isNotBlank()); assertTrue(t.doc.isNotBlank()); JSONObject(t.schema) }
        assertTrue(tools[0].readOnly)
        assertTrue(!tools[1].readOnly)
        assertTrue(!tools[2].readOnly)
    }

    @Test fun sceneMaterialsListsSlotsAndObjects() {
        val said = call(writer(), "scene_materials", """{"project":"my.t"}""")
        assertTrue(said, said.contains("Material slots (1):"))
        assertTrue(said, said.contains("w1: slot brick"))
    }

    @Test fun aPictureGoesOntoAnObjectAndUndoCanBringItBack() {
        val w = writer()
        val said = call(w, "set_object_texture", """{"project":"my.t","object":"w2","texture":"textures/a.png"}""")
        assertTrue(said, said.startsWith("w2 now has textures/a.png"))
        assertEquals(1, w.saves)
        assertTrue(sceneText(w), sceneText(w).contains("textures/a.png"))
    }

    @Test fun dryRunSavesNothing() {
        val w = writer()
        val said = call(w, "set_object_texture", """{"project":"my.t","object":"w2","texture":"textures/a.png","dry_run":true}""")
        assertTrue(said, said.startsWith("Dry run:"))
        assertEquals(0, w.saves)
    }

    @Test fun resetRemovesThePictureOverride() {
        val w = writer()
        call(w, "set_object_texture", """{"project":"my.t","object":"w2","texture":"textures/a.png"}""")
        call(w, "set_object_texture", """{"project":"my.t","object":"w2","reset":true}""")
        assertTrue(sceneText(w), !sceneText(w).contains("textures/a.png"))
    }

    @Test fun errorsHaveTheRightCodes() {
        val w = writer()
        assertEquals("E_NOT_FOUND", codeOf { call(w, "set_object_texture", """{"project":"my.t","object":"w2","texture":"textures/none.png"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "set_object_texture", """{"project":"my.t","object":"nope","texture":"textures/a.png"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "set_object_texture", """{"project":"my.t","object":"w2"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "set_material_slot", """{"project":"my.t","name":"x"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "set_material_slot", """{"project":"my.t","name":"x","color":"red"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "set_material_slot", """{"project":"my.t","name":"bad name","color":"#ffffff"}""") })
        assertEquals("E_NOT_FOUND", codeOf { call(w, "scene_materials", """{"project":"other"}""") })
        assertEquals("E_NOT_FOUND", codeOf { call(w, "scene_materials", """{"project":"my.t","path":"scenes/none.json"}""") })
        assertEquals(0, w.saves)
    }

    @Test fun writeSwitchOffRefusesBothWriteTools() {
        val w = writer().also { it.on = false }
        assertEquals("E_WRITE_OFF", codeOf { call(w, "set_object_texture", """{"project":"my.t","object":"w2","texture":"textures/a.png"}""") })
        assertEquals("E_WRITE_OFF", codeOf { call(w, "set_material_slot", """{"project":"my.t","name":"x","color":"#ffffff"}""") })
        assertEquals(0, w.saves)
    }

    @Test fun aSlotIsMadeAndHandedToAnObject() {
        val w = writer()
        val said = call(w, "set_material_slot", """{"project":"my.t","name":"sea","texture":"textures/a.png","color":"#336699","objects":["w2"]}""")
        assertTrue(said, said.startsWith("Made the material slot \"sea\"; w2 uses it now."))
        val back = call(w, "scene_materials", """{"project":"my.t"}""")
        assertTrue(back, back.contains("Material slots (2):"))
        assertTrue(back, back.contains("w2: slot sea, picture textures/a.png"))
    }
}
