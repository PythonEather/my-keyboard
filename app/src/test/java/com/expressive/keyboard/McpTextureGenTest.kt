package com.expressive.keyboard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 85, PocketLight Textures: the MCP tools generate_texture, stamp_texture and view_texture, with a fake writer. */
class McpTextureGenTest {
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

    private fun writer(withScene: Boolean = false): FakeWriter {
        var p = PluginPackage.newPlugin("my.t", "T", true)
        if (withScene) p = PluginPackage.add(p, "scenes/t.json", scene)
        return FakeWriter(p)
    }

    private fun call(w: FakeWriter, name: String, args: String): String = McpTextureGen.tools(w).first { it.name == name }.run(JSONObject(args))

    private fun codeOf(block: () -> Unit): String? = try { block(); null } catch (e: McpError) { e.code }

    private fun pixels(w: FakeWriter, path: String): MeshTex.Decoded {
        val bytes = PluginPackage.bytes(w.text!!, path)
        assertNotNull("$path is not in the project", bytes)
        val dec = MeshTex.decodePng(bytes!!)
        assertNotNull("$path cannot be decoded", dec)
        return dec!!
    }

    @Test fun threeToolsEachWithDescriptionAndDoc() {
        val tools = McpTextureGen.tools(writer())
        assertEquals(listOf("generate_texture", "stamp_texture", "view_texture"), tools.map { it.name })
        for (t in tools) {
            assertTrue(t.description.isNotBlank())
            assertTrue(t.doc.isNotBlank())
            JSONObject(t.schema)
        }
        assertFalse(tools[0].readOnly)
        assertFalse(tools[1].readOnly)
        assertTrue(tools[2].readOnly)
    }

    @Test fun aBrickSetHasColourAndNormalMap() {
        val w = writer()
        val said = call(w, "generate_texture", """{"project":"my.t","preset":"brick","width":64,"height":64}""")
        assertTrue(said, said.startsWith("Made 2 pictures of the brick preset (64 x 64, seed 1)"))
        assertTrue(said, said.contains("textures/brick.png"))
        assertTrue(said, said.contains("textures/brick_n.png"))
        assertTrue(said, said.contains("[[image:image/png;base64,"))
        assertEquals(1, w.saves)
        assertEquals(64, pixels(w, "textures/brick.png").w)
        assertEquals(64, pixels(w, "textures/brick_n.png").h)
    }

    @Test fun theSizeIsRoundedToAPowerOfTwo() {
        val w = writer()
        val said = call(w, "generate_texture", """{"project":"my.t","preset":"concrete","width":100,"height":50}""")
        assertTrue(said, said.contains("(128 x 64,"))
        assertTrue(said, said.contains("rounded to a power of two"))
    }

    @Test fun aSecondCallGetsFreeNames() {
        val w = writer()
        call(w, "generate_texture", """{"project":"my.t","preset":"wood","width":32,"height":32}""")
        val said = call(w, "generate_texture", """{"project":"my.t","preset":"wood","width":32,"height":32}""")
        assertTrue(said, said.contains("textures/wood_2.png"))
        assertTrue(said, said.contains("textures/wood_2_n.png"))
    }

    @Test fun aNamedFileIsReplacedOnlyWhenToldTo() {
        val w = writer()
        val args = """{"project":"my.t","preset":"metal_wear","width":32,"height":32,"path":"textures/plate.png","maps":["albedo"]}"""
        call(w, "generate_texture", args)
        assertEquals("E_ARGS", codeOf { call(w, "generate_texture", args) })
        call(w, "generate_texture", args.replace("}", ""","replace":true}"""))
        assertEquals(2, w.saves)
    }

    @Test fun everyMapHasItsOwnSuffix() {
        val w = writer()
        val said = call(w, "generate_texture", """{"project":"my.t","preset":"panel_seam","width":32,"height":32,"maps":["albedo","normal","roughness","metallic","ao","emissive","orm","rma"],"emissive":"#FFAA00","name":"hull"}""")
        for (s in listOf("hull.png", "hull_n.png", "hull_r.png", "hull_m.png", "hull_ao.png", "hull_e.png", "hull_orm.png", "hull_rma.png")) {
            assertTrue("$s in $said", said.contains("textures/$s"))
        }
        assertTrue(said, said.contains("No material field reads"))
    }

    @Test fun glossReplacesRoughnessFile() {
        val w = writer()
        val said = call(w, "generate_texture", """{"project":"my.t","preset":"concrete","width":32,"height":32,"maps":["roughness"],"gloss":true}""")
        assertTrue(said, said.contains("textures/concrete_g.png"))
    }

    @Test fun badArgumentsAreRefused() {
        val w = writer()
        assertEquals("E_ARGS", codeOf { call(w, "generate_texture", """{"project":"my.t","preset":"marble"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "generate_texture", """{"project":"my.t","preset":"wood","emissive":"#FFAA00"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "generate_texture", """{"project":"my.t","preset":"terrain_mask","maps":["normal"]}""") })
        assertEquals("E_ARGS", codeOf { call(w, "generate_texture", """{"project":"my.t","preset":"brick","palette":["red"]}""") })
        assertEquals("E_ARGS", codeOf { call(w, "generate_texture", """{"project":"my.t","preset":"brick","scale":99}""") })
        assertEquals("E_ARGS", codeOf { call(w, "generate_texture", """{"project":"my.t","preset":"brick","maps":["height"]}""") })
        assertEquals("E_ARGS", codeOf { call(w, "generate_texture", """{"project":"my.t","preset":"brick","objects":["w1"]}""") })
        assertEquals(0, w.saves)
    }

    @Test fun withWriteSwitchOffNothingIsMade() {
        val w = writer()
        w.on = false
        assertEquals("E_WRITE_OFF", codeOf { call(w, "generate_texture", """{"project":"my.t","preset":"brick"}""") })
        assertEquals("E_WRITE_OFF", codeOf { call(w, "stamp_texture", """{"project":"my.t","path":"textures/a.png","stamps":[{"kind":"rect"}]}""") })
        assertEquals(0, w.saves)
    }

    @Test fun aSlotGetsTheColourAndTheNormalMap() {
        val w = writer(withScene = true)
        val said = call(w, "generate_texture", """{"project":"my.t","preset":"brick","width":32,"height":32,"slot":"brick","objects":["w1"]}""")
        assertTrue(said, said.contains("Slot \"brick\" in scenes/t.json"))
        val scene = PluginPackage.read(w.text!!, "scenes/t.json")!!
        assertTrue(scene, scene.contains("textures/brick.png"))
        assertTrue(scene, scene.contains("textures/brick_n.png"))
        assertEquals(1, w.saves)
    }

    @Test fun aSlotWithoutASceneFileChangesNothing() {
        val w = writer()
        assertNotEquals(null, codeOf { call(w, "generate_texture", """{"project":"my.t","preset":"brick","width":32,"height":32,"slot":"brick"}""") })
        assertEquals(0, w.saves)
    }

    @Test fun viewTextureDrawsAPictureAgain() {
        val w = writer()
        call(w, "generate_texture", """{"project":"my.t","preset":"brick","width":64,"height":64}""")
        val said = call(w, "view_texture", """{"project":"my.t","path":"textures/brick.png","tiles":2,"size":128}""")
        assertTrue(said, said.contains("textures/brick.png: 64 x 64 pixels"))
        assertTrue(said, said.contains("2 x 2 times"))
        assertTrue(said, said.contains("[[image:image/png;base64,"))
        assertEquals(1, w.saves)
        assertEquals("E_NOT_FOUND", codeOf { call(w, "view_texture", """{"project":"my.t","path":"textures/none.png"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "view_texture", """{"project":"my.t","path":"textures/brick.png","tiles":9}""") })
    }

    @Test fun viewTextureWorksWithWriteSwitchOff() {
        val w = writer()
        call(w, "generate_texture", """{"project":"my.t","preset":"wood","width":32,"height":32}""")
        w.on = false
        val said = call(w, "view_texture", """{"project":"my.t","path":"textures/wood.png"}""")
        assertTrue(said, said.contains("32 x 32 pixels"))
    }

    @Test fun aStampDrawsOntoACopyAndLeavesTheRestAlone() {
        val w = writer()
        call(w, "generate_texture", """{"project":"my.t","preset":"concrete","width":64,"height":64,"maps":["albedo"]}""")
        val before = pixels(w, "textures/concrete.png")
        val said = call(w, "stamp_texture", """{"project":"my.t","path":"textures/concrete.png","out":"textures/marked.png","stamps":[{"kind":"rect","x":0,"y":0,"w":0.5,"h":0.5,"color":"#FF0000"}]}""")
        assertTrue(said, said.startsWith("Stamped 1 shape onto textures/marked.png (64 x 64,"))
        val after = pixels(w, "textures/marked.png")
        assertEquals(0xFFFF0000.toInt(), after.pixels[0])
        assertEquals(0xFFFF0000.toInt(), after.pixels[31 * 64 + 31])
        assertEquals(before.pixels[63 * 64 + 63], after.pixels[63 * 64 + 63])
        assertEquals(before.pixels[0], pixels(w, "textures/concrete.png").pixels[0])
    }

    @Test fun everyKindOfStampRuns() {
        val w = writer()
        call(w, "generate_texture", """{"project":"my.t","preset":"panel_seam","width":64,"height":64,"maps":["albedo"]}""")
        val stamps = """[
            {"kind":"rect","x":0.1,"y":0.1,"w":0.2,"h":0.05},
            {"kind":"circle","x":0.5,"y":0.5,"r":0.1,"ring":2},
            {"kind":"line","x1":0,"y1":0,"x2":1,"y2":1,"width":3,"opacity":0.5},
            {"kind":"rivets","x":0.1,"y":0.6,"w":0.5,"h":0.3,"cols":4,"rows":2,"r":2},
            {"kind":"panel_lines","x":0,"y":0,"w":1,"h":1,"cols":2,"rows":2},
            {"kind":"mud","x":0,"y":0.5,"w":1,"h":0.5,"amount":0.6,"seed":3},
            {"kind":"text","text":"Unit 7-A","x":0.05,"y":0.05,"size":1}
        ]"""
        val said = call(w, "stamp_texture", """{"project":"my.t","path":"textures/panel_seam.png","stamps":$stamps}""")
        assertTrue(said, said.startsWith("Stamped 7 shapes onto textures/panel_seam.png"))
    }

    @Test fun badStampsAreRefusedAndNothingIsSaved() {
        val w = writer()
        call(w, "generate_texture", """{"project":"my.t","preset":"brick","width":32,"height":32,"maps":["albedo"]}""")
        val saves = w.saves
        assertEquals("E_ARGS", codeOf { call(w, "stamp_texture", """{"project":"my.t","path":"textures/brick.png","stamps":[]}""") })
        assertEquals("E_ARGS", codeOf { call(w, "stamp_texture", """{"project":"my.t","path":"textures/brick.png","stamps":[{"kind":"star"}]}""") })
        assertEquals("E_ARGS", codeOf { call(w, "stamp_texture", """{"project":"my.t","path":"textures/brick.png","stamps":[{"kind":"rect","color":"red"}]}""") })
        assertEquals("E_ARGS", codeOf { call(w, "stamp_texture", """{"project":"my.t","path":"textures/brick.png","stamps":[{"kind":"text","text":"a@b"}]}""") })
        assertEquals("E_NOT_FOUND", codeOf { call(w, "stamp_texture", """{"project":"my.t","path":"textures/none.png","stamps":[{"kind":"rect"}]}""") })
        assertEquals(saves, w.saves)
    }

    @Test fun stampingOverAnExistingOutNeedsReplace() {
        val w = writer()
        call(w, "generate_texture", """{"project":"my.t","preset":"brick","width":32,"height":32,"maps":["albedo"]}""")
        val args = """{"project":"my.t","path":"textures/brick.png","out":"textures/b2.png","stamps":[{"kind":"rect"}]}"""
        call(w, "stamp_texture", args)
        assertEquals("E_ARGS", codeOf { call(w, "stamp_texture", args) })
        call(w, "stamp_texture", args.replace("}]}", """}],"replace":true}"""))
    }

    @Test fun theTeamNeedsScenesToo() {
        val gen = McpTextureGen.tools(writer()).first { it.name == "generate_texture" }
        assertEquals(McpTeam.ASSETS, McpTeam.kind(gen))
        assertEquals(null, McpTeam.extraNeed(gen, JSONObject("""{"preset":"brick"}""")))
        assertEquals(McpTeam.SCENES, McpTeam.extraNeed(gen, JSONObject("""{"preset":"brick","slot":"brick"}""")))
        val view = McpTextureGen.tools(writer()).first { it.name == "view_texture" }
        assertEquals(McpTeam.OPEN, McpTeam.kind(view))
    }
}
