package com.expressive.keyboard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 16, PocketLight Model editor: the MCP tool mesh_info, with a fake writer. Started by hand from the Actions tab (Test mesh editor). */
class McpMeshToolsTest {
    private class FakeWriter(var text: String?, var on: Boolean = true) : StudioWriter {
        var saves = 0
        override fun allowed() = on
        override fun stored(project: String): String? = if (project == "my.t") text else null
        override fun save(project: String, old: String, new: String) { saves++; text = new }
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }

    private fun writer() = FakeWriter(PluginPackage.newPlugin("my.t", "T", true))

    private fun call(w: FakeWriter, args: String): String = McpMeshes.tools(w).first { it.name == "mesh_info" }.run(JSONObject(args))

    private fun codeOf(block: () -> Unit): String? = try { block(); null } catch (e: McpError) { e.code }

    private fun withMesh(w: FakeWriter, path: String = "models/tank.mesh.json") {
        val box = MeshOps.add(MeshState.EMPTY, MeshPrims.build("box", 0x5E8C45)).mesh
        w.text = PluginPackage.putBytes(w.text!!, path, MeshJson.write(box, "tank").toByteArray(Charsets.UTF_8), replace = true)
    }

    @Test fun theToolIsReadOnlyAndDocumented() {
        val tools = McpMeshes.tools(writer())
        assertEquals(listOf("mesh_info"), tools.map { it.name })
        assertTrue(tools[0].readOnly)
        assertTrue(tools[0].description.isNotBlank() && tools[0].doc.isNotBlank())
        JSONObject(tools[0].schema)
    }

    @Test fun aProjectWithoutMeshesSaysHowToMakeOne() {
        val text = call(writer(), """{"project":"my.t"}""")
        assertTrue(text, text.contains("no editable meshes"))
        assertTrue(text, text.contains("Mesh button"))
    }

    @Test fun aMeshIsReportedWithItsGlbState() {
        val w = writer()
        withMesh(w)
        val first = call(w, """{"project":"my.t"}""")
        assertTrue(first, first.contains("models/tank.mesh.json (editable mesh)"))
        assertTrue(first, first.contains("6 faces, 12 triangles, 8 points, 1 colour (#5e8c45)"))
        assertTrue(first, first.contains("is not in the project yet"))
        w.text = PluginPackage.putBytes(w.text!!, "models/tank.glb", MeshGlb.write(MeshPrims.build("box", 0x5E8C45), "tank"), replace = true)
        val second = call(w, """{"project":"my.t","path":"models/tank.mesh.json"}""")
        assertTrue(second, second.contains("models/tank.glb is in the project"))
        assertEquals(0, w.saves)
    }

    @Test fun itNeedsNoWriteSwitch() {
        val w = writer()
        withMesh(w)
        w.on = false
        assertTrue(call(w, """{"project":"my.t"}""").contains("6 faces"))
    }

    @Test fun aMeshFileThatCannotBeReadIsListedWithTheReason() {
        val w = writer()
        withMesh(w)
        w.text = PluginPackage.putBytes(w.text!!, "models/broken.mesh.json", """{"format":"other"}""".toByteArray(), replace = true)
        val text = call(w, """{"project":"my.t"}""")
        assertTrue(text, text.contains("models/broken.mesh.json: could not be read"))
        assertTrue(text, text.contains("models/tank.mesh.json (editable mesh)"))
    }

    @Test fun badCallsGetTheRightCodes() {
        val w = writer()
        withMesh(w)
        assertEquals("E_ARGS", codeOf { call(w, "{}") })
        assertEquals("E_NOT_FOUND", codeOf { call(w, """{"project":"nope"}""") })
        assertEquals("E_NOT_FOUND", codeOf { call(w, """{"project":"my.t","path":"models/none.mesh.json"}""") })
    }

    @Test fun manyMeshesAreCutAtTheLimit() {
        val w = writer()
        for (i in 0 until McpMeshes.MAX_SHOWN + 2) withMesh(w, "models/m$i.mesh.json")
        val text = call(w, """{"project":"my.t"}""")
        assertTrue(text, text.contains("2 more meshes are not shown"))
    }
}
