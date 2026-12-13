package com.expressive.keyboard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 4, PocketLight Phase 6.1: the MCP tools model_info and import_model, with a fake writer. Started by hand from the Actions tab (Test model import). */
class McpModelToolsTest {
    private class FakeWriter(var text: String?, var on: Boolean = true) : StudioWriter {
        var saves = 0
        override fun allowed() = on
        override fun stored(project: String): String? = if (project == "my.t") text else null
        override fun save(project: String, old: String, new: String) { saves++; text = new }
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }

    private val quad = "v 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nf 1 2 3\nf 1 3 4\n"

    private fun writer() = FakeWriter(PluginPackage.newPlugin("my.t", "T", true))

    private fun call(w: FakeWriter, name: String, args: String): String = McpModels.tools(w).first { it.name == name }.run(JSONObject(args))

    private fun codeOf(block: () -> Unit): String? = try { block(); null } catch (e: McpError) { e.code }

    private fun importQuad(w: FakeWriter, extra: String = "") =
        call(w, "import_model", """{"project":"my.t","files":[{"name":"quad.obj","text":${JSONObject.quote(quad)}}]$extra}""")

    @Test fun theToolsAreNamedAndOnlyImportChangesAProject() {
        val tools = McpModels.tools(writer())
        assertEquals(listOf("model_info", "import_model"), tools.map { it.name })
        assertTrue(tools[0].readOnly)
        assertTrue(!tools[1].readOnly)
        for (t in tools) assertTrue(t.doc.isNotBlank() && t.description.isNotBlank())
    }

    @Test fun importWritesTheModelAndItsCreditFileAndSavesOnce() {
        val w = writer()
        val answer = importQuad(w, ",\"license\":\"CC0\",\"author\":\"Me\"")
        assertEquals(1, w.saves)
        assertNotNull(PluginPackage.bytes(w.text!!, "models/quad.obj"))
        assertNotNull(PluginPackage.bytes(w.text!!, "models/quad.license.json"))
        assertTrue(answer.startsWith("Imported 1 file "))
    }

    @Test fun aDryRunShowsTheReportAndSavesNothing() {
        val w = writer()
        val answer = importQuad(w, ""","dry_run":true""")
        assertEquals(0, w.saves)
        assertNull(PluginPackage.bytes(w.text!!, "models/quad.obj"))
        assertTrue(answer.startsWith("Dry run"))
        assertTrue(answer.contains("models/quad.obj"))
    }

    @Test fun importNeedsTheWriteSwitch() {
        val w = writer().also { it.on = false }
        assertEquals("E_WRITE_OFF", codeOf { importQuad(w) })
        assertEquals(0, w.saves)
    }

    @Test fun aModelTheEngineCannotReadIsRefusedAndNothingIsSaved() {
        val w = writer()
        val code = codeOf { call(w, "import_model", """{"project":"my.t","files":[{"name":"bad.glb","base64":"AQIDBA=="}]}""") }
        assertEquals("E_ARGS", code)
        assertEquals(0, w.saves)
    }

    @Test fun badArgumentsAndUnknownProjectsGiveCodes() {
        val w = writer()
        assertEquals("E_ARGS", codeOf { call(w, "import_model", """{"project":"my.t","files":[]}""") })
        assertEquals("E_ARGS", codeOf { call(w, "import_model", """{"project":"my.t","files":[{"name":"a.obj"}]}""") })
        assertEquals("E_ARGS", codeOf { call(w, "import_model", """{"project":"my.t","files":[{"name":"a.obj","base64":"!!!"}]}""") })
        assertEquals("E_NOT_FOUND", codeOf { call(w, "model_info", """{"project":"nope"}""") })
    }

    @Test fun modelInfoReportsTheImportedModelAndAnEmptyProject() {
        val w = writer()
        assertTrue(call(w, "model_info", """{"project":"my.t"}""").startsWith("This project has no model files"))
        importQuad(w)
        val info = call(w, "model_info", """{"project":"my.t"}""")
        assertTrue(info.contains("models/quad.obj"))
        assertTrue(info.contains("Triangles 2"))
        assertEquals("E_NOT_FOUND", codeOf { call(w, "model_info", """{"project":"my.t","path":"models/none.glb"}""") })
    }
}
