package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 16, PocketLight Model editor: shapes, the face tools, undo, the mesh file and the .glb. Started by hand from the Actions tab (Test mesh editor). */
class MeshEditTest {
    private val green = 0x5E8C45

    private fun shape(kind: String) = MeshOps.add(MeshState.EMPTY, MeshPrims.build(kind, green))

    private fun box() = shape("box")

    private fun msgOf(block: () -> Unit): String? = try { block(); null } catch (e: IllegalArgumentException) { e.message }

    /** The average of the points: inside a closed convex shape. */
    private fun middle(m: EditMesh): FloatArray {
        val c = FloatArray(3)
        for (v in 0 until m.vertexCount) for (a in 0 until 3) c[a] += m.pos[v * 3 + a]
        for (a in 0 until 3) c[a] /= m.vertexCount
        return c
    }

    private fun faceMiddle(m: EditMesh, i: Int): FloatArray {
        val c = FloatArray(3)
        val ids = m.faces[i].ids
        for (v in ids) for (a in 0 until 3) c[a] += m.pos[v * 3 + a]
        for (a in 0 until 3) c[a] /= ids.size
        return c
    }

    /** Every face of a closed shape looks away from the inside. */
    private fun assertOutward(m: EditMesh) {
        val mid = middle(m)
        for (i in m.faces.indices) {
            val n = m.normal(i)
            val c = faceMiddle(m, i)
            val dot = n[0] * (c[0] - mid[0]) + n[1] * (c[1] - mid[1]) + n[2] * (c[2] - mid[2])
            assertTrue("face $i looks inwards (dot $dot)", dot > 1e-4f)
        }
    }

    @Test fun theShapesHaveTheRightCountsAndLookOutwards() {
        val expect = mapOf("box" to listOf(6, 8, 12), "cylinder" to listOf(10, 16, 28), "wedge" to listOf(5, 6, 8), "plane" to listOf(1, 4, 2))
        for ((kind, e) in expect) {
            val m = MeshPrims.build(kind, green)
            assertEquals(kind, e, listOf(m.faces.size, m.vertexCount, m.triangleCount))
            if (kind != "plane") assertOutward(m)
        }
        assertEquals(1f, MeshPrims.build("box", green).bounds().let { it[3] - it[0] }, 1e-5f)
        assertNotNull(msgOf { MeshPrims.build("torus", green) })
    }

    @Test fun addingAShapePicksItAndKeepsTheOldOnesApart() {
        val one = box()
        assertEquals((0 until 6).toSet(), one.sel)
        val two = MeshOps.add(one, MeshPrims.build("cylinder", green))
        assertEquals(16, two.mesh.faces.size)
        assertEquals((6 until 16).toSet(), two.sel)
        assertEquals(24, two.mesh.vertexCount)
        assertTrue(two.mesh.faces.all { f -> f.ids.all { it in 0 until 24 } })
    }

    @Test fun moveShiftsThePointsOfThePickedFacesOnly() {
        val top = MeshState(box().mesh, setOf(4))
        val moved = MeshOps.move(top, 0f, 1f, 0f)
        val b = moved.mesh.bounds()
        assertEquals(-0.5f, b[1], 1e-5f)
        assertEquals(1.5f, b[4], 1e-5f)
        // a point of the bottom did not move
        assertEquals(-0.5f, moved.mesh.pos[0 * 3 + 1], 1e-5f)
        assertEquals(top.sel, moved.sel)
        // nothing picked: nothing changes
        assertTrue(MeshOps.move(MeshState(box().mesh, emptySet()), 1f, 0f, 0f).mesh.pos.contentEquals(box().mesh.pos))
    }

    @Test fun scaleGrowsAroundTheMiddleOfThePickedFaces() {
        val top = MeshState(box().mesh, setOf(4))
        val big = MeshOps.scale(top, 2f, 1f, 2f).mesh
        // the top face (points 7, 6, 2, 3) is now 2 wide and 2 deep, at the same height
        for (v in intArrayOf(7, 6, 2, 3)) {
            assertEquals(1f, kotlin.math.abs(big.pos[v * 3]), 1e-5f)
            assertEquals(0.5f, big.pos[v * 3 + 1], 1e-5f)
            assertEquals(1f, kotlin.math.abs(big.pos[v * 3 + 2]), 1e-5f)
        }
        assertEquals(0.5f, kotlin.math.abs(big.pos[0]), 1e-5f) // a point of the bottom stays
    }

    @Test fun extrudingTheTopOfABoxMakesASideWallAndANewTop() {
        val r = MeshOps.extrude(MeshState(box().mesh, setOf(4)), 0.5f)
        assertEquals(10, r.mesh.faces.size) // 5 old faces, 4 walls, 1 new top; the old top was inside
        assertEquals(12, r.mesh.vertexCount)
        assertEquals(20, r.mesh.triangleCount)
        assertEquals(setOf(9), r.sel)
        val n = r.mesh.normal(9)
        assertEquals(1f, n[1], 1e-5f)
        assertEquals(1f, r.mesh.bounds()[4], 1e-5f)
        assertOutward(r.mesh)
    }

    @Test fun extrudingInwardsMakesADentWhoseWallsLookIntoTheHole() {
        val r = MeshOps.extrude(MeshState(box().mesh, setOf(4)), -0.25f)
        assertEquals(10, r.mesh.faces.size)
        assertEquals(0.5f, r.mesh.bounds()[4], 1e-5f)
        val cap = r.sel.single()
        assertEquals(0.25f, faceMiddle(r.mesh, cap)[1], 1e-5f)
        assertEquals(1f, r.mesh.normal(cap)[1], 1e-5f)
        // the wall of the dent on the front (z = +0.5 side) looks to the back, into the hole
        val wall = r.mesh.faces.indices.first { i -> i != cap && faceMiddle(r.mesh, i)[1] > 0.3f && faceMiddle(r.mesh, i)[1] < 0.45f && faceMiddle(r.mesh, i)[2] > 0.4f }
        assertTrue(r.mesh.normal(wall)[2] < -0.9f)
    }

    @Test fun extrudingAFreePlaneMakesAClosedBox() {
        val r = MeshOps.extrude(MeshState(MeshPrims.build("plane", green), setOf(0)), 0.5f)
        assertEquals(6, r.mesh.faces.size) // the plane turns over and becomes the bottom
        assertEquals(8, r.mesh.vertexCount)
        assertOutward(r.mesh)
    }

    @Test fun deleteDropsFacesAndRenumbersThePoints() {
        val two = MeshOps.add(box(), MeshPrims.build("box", green)) // the new box is picked
        val gone = MeshOps.delete(two)
        assertEquals(6, gone.mesh.faces.size)
        assertEquals(8, gone.mesh.vertexCount)
        assertTrue(gone.sel.isEmpty())
        assertTrue(gone.mesh.faces.all { f -> f.ids.all { it in 0 until 8 } })
        // one face of a box goes: its points stay, the other faces use them
        val hole = MeshOps.delete(MeshState(box().mesh, setOf(4)))
        assertEquals(5, hole.mesh.faces.size)
        assertEquals(8, hole.mesh.vertexCount)
        // everything goes
        val none = MeshOps.delete(MeshOps.selectAll(box()))
        assertTrue(none.mesh.isEmpty())
        assertEquals(0, none.mesh.vertexCount)
    }

    @Test fun pieceTakesTheWholeShapeTheFaceBelongsTo() {
        val two = MeshOps.add(box(), MeshPrims.build("box", green))
        val one = MeshState(two.mesh, setOf(7))
        assertEquals((6 until 12).toSet(), MeshOps.piece(one).sel)
        assertEquals(setOf(0, 1, 2, 3, 4, 5), MeshOps.piece(MeshState(two.mesh, setOf(0))).sel)
        assertEquals(emptySet<Int>(), MeshOps.piece(MeshState(two.mesh, emptySet())).sel)
    }

    @Test fun paintChangesOnlyThePickedFaces() {
        val p = MeshOps.paint(MeshState(box().mesh, setOf(2)), 0xFF0000)
        assertEquals(0xFF0000, p.mesh.faces[2].color)
        assertEquals(green, p.mesh.faces[0].color)
        assertEquals(green, p.mesh.faces[3].color)
    }

    @Test fun historyGoesBackAndForthAndANewChangeEndsTheRedoLine() {
        val h = MeshHistory()
        val a = box()
        val b = MeshOps.move(a, 1f, 0f, 0f)
        assertFalse(h.canUndo)
        h.push(a)
        assertTrue(h.canUndo)
        assertFalse(h.canRedo)
        val back = h.undo(b)
        assertTrue(back === a)
        assertTrue(h.canRedo)
        assertTrue(h.redo(a) === b)
        assertTrue(h.undo(b) === a)
        h.push(a) // a new change
        assertFalse(h.canRedo)
        assertNull(MeshHistory().undo(a))
        assertNull(MeshHistory().redo(a))
    }

    @Test fun theLimitOfTheHistoryDropsTheOldest() {
        val h = MeshHistory(limit = 3)
        val states = (0 until 5).map { MeshOps.move(box(), it.toFloat(), 0f, 0f) }
        for (s in states) h.push(s)
        var steps = 0
        var now = box()
        while (true) { now = h.undo(now) ?: break; steps++ }
        assertEquals(3, steps)
    }

    @Test fun theMeshFileKeepsEverythingAndRefusesBadFiles() {
        var st = MeshOps.move(box(), 0.123456f, 0f, 0f)
        st = MeshOps.paint(MeshState(st.mesh, setOf(0)), 0xB83A3A)
        val text = MeshJson.write(st.mesh, "tank")
        assertTrue(text, text.contains("\"format\": \"kb-mesh\""))
        val back = MeshJson.read(text)
        assertEquals(st.mesh.vertexCount, back.vertexCount)
        for (i in st.mesh.pos.indices) assertEquals(st.mesh.pos[i], back.pos[i], 1e-4f)
        assertEquals(st.mesh.faces.size, back.faces.size)
        for (i in st.mesh.faces.indices) {
            assertTrue(st.mesh.faces[i].ids.contentEquals(back.faces[i].ids))
            assertEquals(st.mesh.faces[i].color, back.faces[i].color)
        }
        assertTrue(msgOf { MeshJson.read("{}") }!!.contains("not a mesh file"))
        assertTrue(msgOf { MeshJson.read("nonsense") }!!.contains("JSON"))
        val bad = """{"format":"kb-mesh","version":1,"vertices":[[0,0,0],[1,0,0],[0,1,0]],"faces":[{"v":[0,1,9],"c":"#ffffff"}]}"""
        assertTrue(msgOf { MeshJson.read(bad) }!!.contains("does not exist"))
        val shortFace = """{"format":"kb-mesh","version":1,"vertices":[[0,0,0],[1,0,0]],"faces":[{"v":[0,1],"c":"#ffffff"}]}"""
        assertTrue(msgOf { MeshJson.read(shortFace) }!!.contains("3 to 64"))
    }

    @Test fun fileNamesAreMadeSafe() {
        assertEquals("my_tank", MeshJson.safeStem(" my tank "))
        assertEquals("mesh", MeshJson.safeStem("///"))
        assertEquals("models/tank.glb", MeshJson.glbPath("models/tank.mesh.json"))
        assertTrue(MeshJson.isMeshPath("models/tank.mesh.json"))
        assertFalse(MeshJson.isMeshPath("models/tank.glb"))
        assertFalse(MeshJson.isMeshPath("other/tank.mesh.json"))
        assertEquals("#5e8c45", MeshJson.colorText(green))
        assertEquals(green, MeshJson.parseColor("#5E8C45"))
        assertNull(MeshJson.parseColor("green"))
    }

    @Test fun theGlbLoadsWithTheEnginesOwnLoaderOneMaterialPerColour() {
        val painted = MeshOps.paint(MeshState(box().mesh, setOf(4)), 0xFF0000).mesh
        val bytes = MeshGlb.write(painted, "tank")
        val model = GltfParser.parse(bytes) { null }
        assertEquals(2, model.parts.size)
        assertEquals(12, model.triangleCount)
        assertEquals(36, model.vertexCount) // every triangle has its own points, for flat shading
        val b = model.bounds()
        assertEquals(-0.5f, b[0], 1e-4f)
        assertEquals(0.5f, b[4], 1e-4f)
        val red = model.parts.first { it.material!!.color[0] > 0.9f && it.material!!.color[1] < 0.1f }
        assertEquals(2, red.indices.size / 3) // the top is one quad: two triangles
        assertEquals(1f, red.normals[1], 1e-4f)
        for (p in model.parts) for (i in 0 until p.vertexCount) {
            val x = p.normals[i * 3]; val y = p.normals[i * 3 + 1]; val z = p.normals[i * 3 + 2]
            assertEquals(1f, kotlin.math.sqrt(x * x + y * y + z * z), 1e-3f)
        }
        // the file is a real GLB: magic, version 2, the length it says
        assertEquals('g'.code.toByte(), bytes[0])
        assertEquals(2, bytes[4].toInt())
        assertEquals(bytes.size, (bytes[8].toInt() and 255) or ((bytes[9].toInt() and 255) shl 8) or ((bytes[10].toInt() and 255) shl 16) or ((bytes[11].toInt() and 255) shl 24))
    }

    @Test fun anEmptyMeshOrOneWithoutAreaIsNotSaved() {
        assertNotNull(msgOf { MeshGlb.write(EditMesh.EMPTY, "x") })
        val flat = EditMesh(floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 2f, 0f, 0f), listOf(MeshFace(intArrayOf(0, 1, 2), green)))
        assertNotNull(msgOf { MeshGlb.write(flat, "x") })
        assertEquals(listOf(0), MeshInfo.flatFaces(flat))
    }

    @Test fun theViewPutsTheTargetInTheMiddleAndPicksTheFaceUnderAFinger() {
        val view = MeshView(MeshCam(), 800f, 400f)
        val out = FloatArray(3)
        assertTrue(view.project(0f, 0f, 0f, out))
        assertEquals(400f, out[0], 1e-2f)
        assertEquals(200f, out[1], 1e-2f)
        assertEquals(3.5f, out[2], 1e-3f)
        val m = box().mesh
        // seen from the side and above, a box shows three faces
        assertEquals(3, MeshScene.visible(m, view).size)
        assertTrue(MeshScene.pick(m, view, 400f, 200f) >= 0)
        assertEquals(-1, MeshScene.pick(m, view, 5f, 5f))
        // a point behind the eye is not drawn
        assertFalse(MeshView(MeshCam(dist = 1f), 800f, 400f).project(0f, 0f, 20f, out))
    }

    @Test fun frameFindsTheMiddleAndTheSize() {
        val f = MeshScene.frame(box().mesh, emptySet())
        assertEquals(0f, f[0], 1e-5f)
        assertEquals(1f, f[3], 1e-5f)
        val top = MeshScene.frame(box().mesh, setOf(4))
        assertEquals(0.5f, top[1], 1e-5f)
        assertEquals(1f, MeshScene.frame(EditMesh.EMPTY, emptySet())[3], 1e-5f)
    }

    @Test fun theReportSaysWhatIsInTheMesh() {
        val text = MeshInfo.lines("models/tank.mesh.json", box().mesh, null).joinToString("\n")
        assertTrue(text, text.contains("6 faces, 12 triangles, 8 points, 1 colour (#5e8c45)"))
        assertTrue(text, text.contains("1.00 wide (x), 1.00 high (y), 1.00 deep (z)"))
        assertTrue(text, text.contains("is not in the project yet"))
        val saved = MeshInfo.lines("models/tank.mesh.json", box().mesh, 2048).joinToString("\n")
        assertTrue(saved, saved.contains("models/tank.glb is in the project"))
        assertTrue(MeshInfo.lines("models/e.mesh.json", EditMesh.EMPTY, null).joinToString("\n").contains("no faces yet"))
    }
}
