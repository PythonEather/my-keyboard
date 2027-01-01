package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 31: the MCP tools terrain_info, make_terrain, import_heightmap, edit_terrain and import_texture, with a fake writer. */
class McpTerrainToolsTest {
    private class FakeWriter(var text: String?, var on: Boolean = true) : StudioWriter {
        override fun allowed() = on
        override fun stored(project: String): String? = if (project == "my.t") text else null
        override fun save(project: String, old: String, new: String) { text = new }
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }

    private fun writer() = FakeWriter(PluginPackage.newPlugin("my.t", "T", true))

    private fun call(w: FakeWriter, name: String, args: String): String = McpTerrains.tools(w).first { it.name == name }.run(JSONObject(args))

    private fun codeOf(block: () -> Unit): String? = try { block(); null } catch (e: McpError) { e.code }

    private fun terrainOf(w: FakeWriter, path: String): Terrain.Data = Terrain.parse(path, PluginPackage.read(w.text!!, path)!!)!!

    @After fun putTheRealDecoderBack() { McpTerrains.decoder = { HeightMapDecoder.decode(it) } }

    @Test
    fun theToolsHaveDescriptionDocAndSchema() {
        val tools = McpTerrains.tools(writer())
        assertEquals(listOf("terrain_info", "make_terrain", "import_heightmap", "edit_terrain", "reset_dug_terrain", "import_texture"), tools.map { it.name })
        for (t in tools) { assertTrue(t.description.isNotBlank()); assertTrue(t.doc.isNotBlank()); JSONObject(t.schema) }
        assertTrue(tools[0].readOnly)
        assertTrue(tools.drop(1).none { it.readOnly })
    }

    @Test
    fun makeATerrainAndTheNextOneGetsAnotherName() {
        val w = writer()
        val said = call(w, "make_terrain", """{"project":"my.t","shape":"hills","size":32,"res":17,"height":6,"color":"#336699","uv":"stretch"}""")
        assertTrue(said.startsWith("Made terrain/hills.json"))
        val d = terrainOf(w, "terrain/hills.json")
        assertEquals(17, d.resX)
        assertEquals(32f, d.sizeX, 0f)
        assertTrue(d.uvStretch)
        assertEquals(0x33 / 255f, d.color[0], 1e-4f)
        assertTrue(d.maxH() <= 6.01f)
        call(w, "make_terrain", """{"project":"my.t","size":32,"res":17}""")
        assertNotNull(PluginPackage.read(w.text!!, "terrain/hills2.json"))
        assertTrue(call(w, "terrain_info", """{"project":"my.t"}""").contains("terrain/hills2.json"))
    }

    @Test
    fun badArgumentsAndASwitchedOffWriter() {
        val w = writer()
        assertEquals("E_ARGS", codeOf { call(w, "make_terrain", """{"project":"my.t","shape":"moon"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "make_terrain", """{"project":"my.t","res":1}""") })
        assertEquals("E_ARGS", codeOf { call(w, "make_terrain", """{"project":"my.t","path":"models/a.json"}""") })
        assertEquals("E_NOT_FOUND", codeOf { call(w, "make_terrain", """{"project":"nope"}""") })
        call(w, "make_terrain", """{"project":"my.t","path":"terrain/a.json","res":9}""")
        assertEquals("E_ARGS", codeOf { call(w, "make_terrain", """{"project":"my.t","path":"terrain/a.json","res":9}""") })
        call(w, "make_terrain", """{"project":"my.t","path":"terrain/a.json","res":9,"replace":true}""")
        w.on = false
        assertEquals("E_WRITE_OFF", codeOf { call(w, "make_terrain", """{"project":"my.t"}""") })
        assertEquals("E_WRITE_OFF", codeOf { call(w, "edit_terrain", """{"project":"my.t","path":"terrain/a.json","strokes":[]}""") })
        // reading needs no Write switch
        assertTrue(call(w, "terrain_info", """{"project":"my.t"}""").contains("terrain/a.json"))
    }

    @Test
    fun aHeightMapPictureBecomesALandAndABadOneIsRefused() {
        val w = writer()
        w.text = PluginPackage.putBytes(w.text!!, "textures/h.png", byteArrayOf(1, 2, 3))
        McpTerrains.decoder = { GrayPicture(4, 4, FloatArray(16) { (it % 4) / 3f }) }
        val said = call(w, "import_heightmap", """{"project":"my.t","picture":"textures/h.png","size":40,"res":9,"height":8,"smooth":0}""")
        assertTrue(said.startsWith("Made terrain/h.json"))
        val d = terrainOf(w, "terrain/h.json")
        assertEquals(0f, d.at(0, 3), 1e-4f)
        assertEquals(8f, d.at(8, 3), 1e-4f)
        assertEquals(40f, d.sizeZ, 0f)
        assertEquals("E_NOT_FOUND", codeOf { call(w, "import_heightmap", """{"project":"my.t","picture":"textures/none.png"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "import_heightmap", """{"project":"my.t","picture":"scripts/a.lua"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "import_heightmap", """{"project":"my.t"}""") })
        McpTerrains.decoder = { null }
        assertEquals("E_ARGS", codeOf { call(w, "import_heightmap", """{"project":"my.t","picture":"textures/h.png","name":"again"}""") })
    }

    @Test
    fun strokesShapeTheLand() {
        val w = writer()
        call(w, "make_terrain", """{"project":"my.t","shape":"flat","size":16,"res":17,"path":"terrain/f.json"}""")
        val before = terrainOf(w, "terrain/f.json")
        val said = call(w, "edit_terrain", """{"project":"my.t","path":"terrain/f.json","strokes":[{"kind":"raise","x":0,"z":0,"radius":4,"amount":3},{"kind":"flatten","x":6,"z":6,"radius":3,"level":0}]}""")
        assertTrue(said.startsWith("Edited terrain/f.json: "))
        val d = terrainOf(w, "terrain/f.json")
        assertEquals(before.heights[8 * 17 + 8] + 3f, d.at(8, 8), 0.01f)
        assertEquals(17, d.resX)
        assertEquals(16f, d.sizeX, 0f)
        assertEquals("E_ARGS", codeOf { call(w, "edit_terrain", """{"project":"my.t","path":"terrain/f.json","strokes":[{"kind":"flatten","x":0,"z":0}]}""") })
        assertEquals("E_ARGS", codeOf { call(w, "edit_terrain", """{"project":"my.t","path":"terrain/f.json","strokes":[{"kind":"melt","x":0,"z":0}]}""") })
        assertEquals("E_ARGS", codeOf { call(w, "edit_terrain", """{"project":"my.t","path":"terrain/f.json","strokes":[]}""") })
        assertEquals("E_NOT_FOUND", codeOf { call(w, "edit_terrain", """{"project":"my.t","path":"terrain/none.json","strokes":[{"kind":"raise","x":0,"z":0}]}""") })
    }

    @Test
    fun theInfoToolReadsPointsAndSaysWhenOneIsOutside() {
        val w = writer()
        call(w, "make_terrain", """{"project":"my.t","shape":"hills","size":16,"res":17,"path":"terrain/i.json"}""")
        val said = call(w, "terrain_info", """{"project":"my.t","path":"terrain/i.json","at":[[0,0],[100,0]]}""")
        assertTrue(said.contains("slope"))
        assertTrue(said.contains("(100, 0): outside the terrain"))
        assertEquals("E_ARGS", codeOf { call(w, "terrain_info", """{"project":"my.t","path":"terrain/i.json","at":[[1]]}""") })
        assertTrue(call(writer(), "terrain_info", """{"project":"my.t"}""").startsWith("This project has no terrain files"))
    }

    @Test
    fun picturesComeInAsBase64AndOtherFilesAreRefused() {
        val w = writer()
        val png = PngWriter.encode(2, 2, IntArray(4) { 0xFF336699.toInt() })
        val b64 = java.util.Base64.getEncoder().encodeToString(png)
        fun files(name: String, data: String) = JSONArray().put(JSONObject().put("name", name).put("base64", data))
        val said = JSONObject().put("project", "my.t").put("files", files("Ground Map!.jpg", b64)).let { McpTerrains.tools(w).first { t -> t.name == "import_texture" }.run(it) }
        assertTrue(said.contains("textures/Ground_Map.png"))
        assertTrue(PluginPackage.list(w.text!!).any { it.path == "textures/Ground_Map.png" })
        val again = JSONObject().put("project", "my.t").put("files", files("Ground Map!.png", b64))
        assertEquals("E_ARGS", codeOf { McpTerrains.tools(w).first { t -> t.name == "import_texture" }.run(again) })
        again.put("replace", true)
        McpTerrains.tools(w).first { t -> t.name == "import_texture" }.run(again)
        val notPicture = JSONObject().put("project", "my.t").put("files", files("a.png", java.util.Base64.getEncoder().encodeToString("hello world".toByteArray())))
        assertEquals("E_ARGS", codeOf { McpTerrains.tools(w).first { t -> t.name == "import_texture" }.run(notPicture) })
        val outside = JSONObject().put("project", "my.t").put("folder", "../outside").put("files", files("b.png", b64))
        assertEquals("E_ARGS", codeOf { McpTerrains.tools(w).first { t -> t.name == "import_texture" }.run(outside) })
    }
}
