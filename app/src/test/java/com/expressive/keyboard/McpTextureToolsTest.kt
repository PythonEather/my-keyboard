package com.expressive.keyboard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PocketLight Phase 6.2: the MCP tools texture_info and make_texture, with a fake writer. */
class McpTextureToolsTest {
    private class FakeWriter(var text: String?, var on: Boolean = true) : StudioWriter {
        var saves = 0
        override fun allowed() = on
        override fun stored(project: String): String? = if (project == "my.t") text else null
        override fun save(project: String, old: String, new: String) { saves++; text = new }
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }

    private fun writer() = FakeWriter(PluginPackage.newPlugin("my.t", "T", true))

    private fun call(w: FakeWriter, name: String, args: String): String = McpTextures.tools(w).first { it.name == name }.run(JSONObject(args))

    private fun codeOf(block: () -> Unit): String? = try { block(); null } catch (e: McpError) { e.code }

    @Test fun bothToolsHaveDescriptionAndDoc() {
        val tools = McpTextures.tools(writer())
        assertEquals(listOf("texture_info", "make_texture"), tools.map { it.name })
        for (t in tools) { assertTrue(t.description.isNotBlank()); assertTrue(t.doc.isNotBlank()); JSONObject(t.schema) }
        assertTrue(tools[0].readOnly)
        assertTrue(!tools[1].readOnly)
    }

    @Test fun anEmptyProjectHasNoPictures() {
        assertTrue(call(writer(), "texture_info", """{"project":"my.t"}""").startsWith("This project has no pictures"))
    }

    @Test fun makeAFlatPictureAndLookAtIt() {
        val w = writer()
        val said = call(w, "make_texture", """{"project":"my.t","kind":"flat","color":"#336699","width":64,"height":32,"name":"sea"}""")
        assertTrue(said, said.startsWith("Made textures/sea.png (64 x 32,"))
        assertEquals(1, w.saves)
        val info = call(w, "texture_info", """{"project":"my.t"}""")
        assertTrue(info, info.contains("textures/sea.png: 64 x 32 pixels"))
        val bytes = PluginPackage.bytes(w.text!!, "textures/sea.png")!!
        assertEquals(64, ImageSize.of(bytes)!![0])
    }

    @Test fun aSecondPictureWithTheSameNameGetsANumber() {
        val w = writer()
        call(w, "make_texture", """{"project":"my.t","kind":"flat","color":"#000000","name":"a"}""")
        val said = call(w, "make_texture", """{"project":"my.t","kind":"flat","color":"#000000","name":"a"}""")
        assertTrue(said, said.startsWith("Made textures/a_2.png"))
    }

    @Test fun gradientNeedsASecondColour() {
        val w = writer()
        assertEquals("E_ARGS", codeOf { call(w, "make_texture", """{"project":"my.t","kind":"gradient","color":"#000000"}""") })
        val ok = call(w, "make_texture", """{"project":"my.t","kind":"gradient","color":"#000000","color2":"#FFFFFF","direction":"horizontal","width":16,"height":16,"name":"ramp"}""")
        assertTrue(ok, ok.startsWith("Made textures/ramp.png"))
    }

    @Test fun badArgumentsAreRefusedAndNothingIsSaved() {
        val w = writer()
        assertEquals("E_ARGS", codeOf { call(w, "make_texture", """{"project":"my.t","kind":"noise","color":"#000000"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "make_texture", """{"project":"my.t","kind":"flat","color":"red"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "make_texture", """{"project":"my.t","kind":"flat","color":"#000000","width":2}""") })
        assertEquals("E_ARGS", codeOf { call(w, "make_texture", """{"project":"my.t","kind":"flat","color":"#000000","width":5000}""") })
        assertEquals("E_ARGS", codeOf { call(w, "make_texture", """{"project":"my.t","kind":"flat","color":"#000000","path":"../x.png"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "make_texture", """{"project":"my.t","kind":"flat","color":"#000000","path":"textures/x.jpg"}""") })
        assertEquals(0, w.saves)
    }

    @Test fun aChosenPathIsNotReplacedUnlessAsked() {
        val w = writer()
        call(w, "make_texture", """{"project":"my.t","kind":"flat","color":"#000000","path":"textures/x.png"}""")
        assertEquals("E_ARGS", codeOf { call(w, "make_texture", """{"project":"my.t","kind":"flat","color":"#FFFFFF","path":"textures/x.png"}""") })
        val said = call(w, "make_texture", """{"project":"my.t","kind":"flat","color":"#FFFFFF","path":"textures/x.png","replace":true}""")
        assertTrue(said, said.startsWith("Made textures/x.png"))
    }

    @Test fun theWriteSwitchIsChecked() {
        val w = FakeWriter(PluginPackage.newPlugin("my.t", "T", true), on = false)
        assertEquals("E_WRITE_OFF", codeOf { call(w, "make_texture", """{"project":"my.t","kind":"flat","color":"#000000"}""") })
        assertEquals(0, w.saves)
        // reading needs no Write switch
        assertNotNull(call(w, "texture_info", """{"project":"my.t"}"""))
    }

    @Test fun unknownProjectOrPictureIsNotFound() {
        val w = writer()
        assertEquals("E_NOT_FOUND", codeOf { call(w, "texture_info", """{"project":"my.nope"}""") })
        assertEquals("E_NOT_FOUND", codeOf { call(w, "texture_info", """{"project":"my.t","path":"textures/none.png"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "texture_info", """{}""") })
    }

    @Test fun aPictureThatIsNotReadableIsSaidSo() {
        val w = writer()
        w.text = PluginPackage.putBytes(w.text!!, "textures/odd.webp", byteArrayOf(1, 2, 3, 4))
        val info = call(w, "texture_info", """{"project":"my.t","path":"textures/odd.webp"}""")
        assertTrue(info, info.contains("could not be read from its header"))
        assertNull(null)
    }
}
