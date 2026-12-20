package com.expressive.keyboard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 33 (first made in beta 16), PocketLight Model editor: the MCP tools mesh_info, mesh_edit and mesh_view, with a fake writer. Started by hand from the Actions tab (Test mesh editor). */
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

    private fun edit(w: FakeWriter, args: String): String = McpMeshes.tools(w).first { it.name == "mesh_edit" }.run(JSONObject(args))

    private fun view(w: FakeWriter, args: String): String = McpMeshes.tools(w).first { it.name == "mesh_view" }.run(JSONObject(args))

    private fun codeOf(block: () -> Unit): String? = try { block(); null } catch (e: McpError) { e.code }

    private fun withMesh(w: FakeWriter, path: String = "models/tank.mesh.json") {
        val box = MeshOps.add(MeshState.EMPTY, MeshPrims.build("box", 0x5E8C45)).mesh
        w.text = PluginPackage.putBytes(w.text!!, path, MeshJson.write(box, "tank").toByteArray(Charsets.UTF_8), replace = true)
    }

    @Test fun theToolIsReadOnlyAndDocumented() {
        val tools = McpMeshes.tools(writer())
        assertEquals(listOf("mesh_info", "mesh_edit", "mesh_view", "mesh_read", "mesh_render"), tools.map { it.name })
        assertTrue(tools[0].readOnly)
        assertTrue(!tools[1].readOnly)
        assertTrue(tools[2].readOnly)
        for (t in tools) {
            assertTrue(t.description.isNotBlank() && t.doc.isNotBlank())
            JSONObject(t.schema)
        }
    }

    @Test fun meshViewDrawsAPictureAndChecksItsArguments() {
        val w = writer()
        withMesh(w)
        val text = view(w, """{"project":"my.t","path":"models/tank.mesh.json","view":"top","width":40}""")
        assertTrue(text, text.contains("top view"))
        assertTrue(text, text.contains("Shading from dark to bright"))
        val parts = view(w, """{"project":"my.t","path":"models/tank.mesh.json","mode":"parts"}""")
        assertTrue(parts, parts.contains("A = body"))
        assertEquals("E_ARGS", codeOf { view(w, """{"project":"my.t","path":"models/tank.mesh.json","view":"sideways"}""") })
        assertEquals("E_ARGS", codeOf { view(w, """{"project":"my.t","path":"models/tank.mesh.json","width":5}""") })
        assertEquals("E_ARGS", codeOf { view(w, """{"project":"my.t","path":"models/tank.mesh.json","mode":"x"}""") })
        assertEquals("E_ARGS", codeOf { view(w, """{"project":"my.t"}""") })
        assertEquals("E_NOT_FOUND", codeOf { view(w, """{"project":"my.t","path":"models/none.mesh.json"}""") })
        assertEquals("E_NOT_FOUND", codeOf { view(w, """{"project":"nope","path":"models/tank.mesh.json"}""") })
        assertEquals(0, w.saves)
    }

    @Test fun meshViewCanDrawTheModelLitByTheEngine() {
        val w = writer()
        withMesh(w)
        val sun = view(w, """{"project":"my.t","path":"models/tank.mesh.json","view":"iso","width":50,"mode":"lit"}""")
        assertTrue(sun, sun.contains("lit by the engine (sun light)"))
        assertTrue(sun, sun.contains("Brightness from dark to bright"))
        val cam = view(w, """{"project":"my.t","path":"models/tank.mesh.json","view":"iso","width":50,"mode":"lit","light":"camera"}""")
        assertTrue(cam, cam.contains("(camera light)"))
        assertEquals("E_ARGS", codeOf { view(w, """{"project":"my.t","path":"models/tank.mesh.json","mode":"lit","light":"moon"}""") })
        assertEquals(0, w.saves)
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

    // ------------------------------------------------------------------------------------------------ beta 32: mesh_edit

    private val tankOps = """[
        {"op":"add","shape":"box","size":[2,0.5,3.4],"at":[0,0.6,0],"color":"#5E8C45"},
        {"op":"add","shape":"box","size":[1.2,0.4,1.4],"at":[0,1.05,0]},
        {"op":"part","name":"turret","pivot":"bottom","parent":"body"}
    ]"""

    @Test fun meshEditMakesAMeshWithPartsAndItsGlb() {
        val w = writer()
        val text = edit(w, """{"project":"my.t","path":"models/tank.mesh.json","ops":$tankOps}""")
        assertTrue(text, text.contains("Made models/tank.mesh.json after 3 steps"))
        assertTrue(text, text.contains("2 parts (body, turret)"))
        assertEquals(1, w.saves)
        val paths = PluginPackage.list(w.text!!).map { it.path }
        assertTrue(paths.toString(), "models/tank.mesh.json" in paths && "models/tank.glb" in paths)
        val info = call(w, """{"project":"my.t"}""")
        assertTrue(info, info.contains("Parts: body ("))
        assertTrue(info, info.contains("turret ("))
    }

    @Test fun meshEditChangesAMeshThatIsThere() {
        val w = writer()
        edit(w, """{"project":"my.t","path":"models/tank.mesh.json","ops":$tankOps}""")
        val text = edit(w, """{"project":"my.t","path":"models/tank.mesh.json","ops":[{"op":"select","part":"turret"},{"op":"mirror","axis":"x","at":2}]}""")
        assertTrue(text, text.contains("Changed models/tank.mesh.json after 2 steps"))
        assertTrue(text, text.contains("2 parts (body, turret)"))
        assertEquals(2, w.saves)
    }

    @Test fun anInsetMakesAPanelOnAPickedFace() {
        val w = writer()
        val text = edit(w, """{"project":"my.t","path":"models/plate.mesh.json","ops":[{"op":"add","shape":"box"},{"op":"select","faces":[4]},{"op":"inset","width":0.1,"depth":0.05}]}""")
        assertTrue(text, text.contains("10 faces"))
        assertEquals("E_ARGS", codeOf { edit(w, """{"project":"my.t","path":"models/plate.mesh.json","ops":[{"op":"inset","width":0}]}""") })
        assertEquals("E_ARGS", codeOf { edit(w, """{"project":"my.t","path":"models/plate.mesh.json","ops":[{"op":"inset"}]}""") })
        assertEquals(1, w.saves)
    }

    @Test fun anArrayMakesCopiesOfThePickedFaces() {
        val w = writer()
        val text = edit(w, """{"project":"my.t","path":"models/wheels.mesh.json","ops":[{"op":"add","shape":"box","size":0.5},{"op":"array","count":3,"offset":[1,0,0]}]}""")
        assertTrue(text, text.contains("18 faces"))
    }

    @Test fun aFailingStepSavesNothingAndNamesTheStep() {
        val w = writer()
        val e = try {
            edit(w, """{"project":"my.t","path":"models/t.mesh.json","ops":[{"op":"add","shape":"box"},{"op":"move"}]}""")
            null
        } catch (x: McpError) { x }
        assertEquals("E_ARGS", e?.code)
        assertTrue(e?.message.orEmpty(), e?.message.orEmpty().contains("Step 2"))
        assertEquals(0, w.saves)
    }

    @Test fun meshEditNeedsTheWriteSwitchAndGoodArguments() {
        val w = writer()
        w.on = false
        assertEquals("E_WRITE_OFF", codeOf { edit(w, """{"project":"my.t","path":"models/t.mesh.json","ops":[{"op":"add","shape":"box"}]}""") })
        w.on = true
        assertEquals("E_NOT_FOUND", codeOf { edit(w, """{"project":"nope","path":"models/t.mesh.json","ops":[{"op":"add","shape":"box"}]}""") })
        assertEquals("E_ARGS", codeOf { edit(w, """{"project":"my.t","path":"tank.json","ops":[{"op":"add","shape":"box"}]}""") })
        assertEquals("E_ARGS", codeOf { edit(w, """{"project":"my.t","path":"models/t.mesh.json","ops":[]}""") })
        assertEquals("E_ARGS", codeOf { edit(w, """{"project":"my.t","path":"models/t.mesh.json","ops":[{"op":"select","all":true}]}""") })
        assertEquals(0, w.saves)
    }

    @Test fun aGlbThatTheEditorDidNotMakeIsNeverReplaced() {
        val w = writer()
        w.text = PluginPackage.putBytes(w.text!!, "models/x.glb", MeshGlb.write(MeshPrims.build("box", 0x5E8C45), "x"), replace = true)
        assertEquals("E_ARGS", codeOf { edit(w, """{"project":"my.t","path":"models/x.mesh.json","ops":[{"op":"add","shape":"box"}]}""") })
        assertEquals(0, w.saves)
    }

    // ------------------------------------------------------------------------------------------------ beta 84: filmstrip and motion numbers

    private fun render(w: FakeWriter, args: String): String = McpMeshes.tools(w).first { it.name == "mesh_render" }.run(JSONObject(args))

    private fun read(w: FakeWriter, args: String): String = McpMeshes.tools(w).first { it.name == "mesh_read" }.run(JSONObject(args))

    private val turnOps = """[
        {"op":"add","shape":"box","size":[2,0.5,3.4],"at":[0,0.6,0],"color":"#5E8C45"},
        {"op":"add","shape":"box","size":[1.2,0.4,1.4],"at":[0,1.05,0]},
        {"op":"part","name":"turret","pivot":"bottom","parent":"body"},
        {"op":"clip","name":"turn","duration":2,"loop":true},
        {"op":"key","clip":"turn","part":"turret","t":0,"pos":[0,0,0]},
        {"op":"key","clip":"turn","part":"turret","t":1,"pos":[1,0,0]},
        {"op":"key","clip":"turn","part":"turret","t":2,"pos":[0,0,0]}
    ]"""

    @Test fun aFilmstripIsOnePictureOfManyFramesOfAClip() {
        val w = writer()
        edit(w, """{"project":"my.t","path":"models/tank.mesh.json","ops":$turnOps}""")
        val text = render(w, """{"project":"my.t","path":"models/tank.mesh.json","clip":"turn","frames":6}""")
        assertTrue(text, text.contains("6 frames"))
        assertTrue(text, text.contains("[[image:image/png;base64,"))
        // a looping clip leaves out its end: 6 frames over 2 s are 0, 0.33, ... 1.67
        assertTrue(text, text.contains("0.00, 0.33, 0.67, 1.00, 1.33, 1.67"))
    }

    @Test fun framesNeedAClipAndAGoodNumberAndOneView() {
        val w = writer()
        edit(w, """{"project":"my.t","path":"models/tank.mesh.json","ops":$turnOps}""")
        assertEquals("E_ARGS", codeOf { render(w, """{"project":"my.t","path":"models/tank.mesh.json","frames":4}""") })
        assertEquals("E_ARGS", codeOf { render(w, """{"project":"my.t","path":"models/tank.mesh.json","clip":"turn","frames":1}""") })
        assertEquals("E_ARGS", codeOf { render(w, """{"project":"my.t","path":"models/tank.mesh.json","clip":"turn","frames":17}""") })
        assertEquals("E_ARGS", codeOf { render(w, """{"project":"my.t","path":"models/tank.mesh.json","clip":"turn","frames":4,"view":"sheet"}""") })
        assertEquals("E_NOT_FOUND", codeOf { render(w, """{"project":"my.t","path":"models/tank.mesh.json","clip":"nope","frames":4}""") })
    }

    @Test fun timesAnswerWithWhereEveryPartIsAtEachTime() {
        val w = writer()
        edit(w, """{"project":"my.t","path":"models/tank.mesh.json","ops":$turnOps}""")
        val text = read(w, """{"project":"my.t","path":"models/tank.mesh.json","clip":"turn","times":[0,1]}""")
        assertTrue(text, text.contains("clip \"turn\" (2.00 s, loops)"))
        assertTrue(text, text.contains("turret:"))
        assertTrue(text, text.contains("t=0.00") && text.contains("t=1.00"))
        assertEquals("E_ARGS", codeOf { read(w, """{"project":"my.t","path":"models/tank.mesh.json","times":[0,1]}""") })
        assertEquals("E_ARGS", codeOf { read(w, """{"project":"my.t","path":"models/tank.mesh.json","clip":"turn","times":[]}""") })
    }
}
