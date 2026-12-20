package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 32 (first made in beta 16), PocketLight Model editor: shapes, the face tools, parts, undo, the mesh file and the .glb. Started by hand from the Actions tab (Test mesh editor). */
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

    // ------------------------------------------------------------------------------------------------ beta 32: rotate, mirror, array, parts

    /** A hull 3 wide, 1 high and 4 long on the origin, and a turret box on top of it (picked). The turret is part 1, on the body. */
    private fun hullAndTurret(): MeshState {
        val hull = MeshOps.scale(box(), 3f, 1f, 4f)
        val up = MeshOps.move(MeshOps.add(hull, MeshPrims.build("box", green)), 0f, 1f, 0f)
        return MeshOps.addPart(up, "turret", null, 0)
    }

    /** The JSON chunk of a .glb as a map. */
    private fun glbJson(bytes: ByteArray): Map<*, *> {
        val len = (bytes[12].toInt() and 255) or ((bytes[13].toInt() and 255) shl 8) or ((bytes[14].toInt() and 255) shl 16) or ((bytes[15].toInt() and 255) shl 24)
        return MiniJson.parse(String(bytes, 20, len, Charsets.UTF_8)) as Map<*, *>
    }

    @Test fun placeMakesAShapeOfASizeAtAPlace() {
        val b = MeshPrims.place("box", green, floatArrayOf(2f, 0.5f, 3f), floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 2f, 3f)).bounds()
        assertEquals(0f, b[0], 1e-5f)
        assertEquals(2f, b[3], 1e-5f)
        assertEquals(1.75f, b[1], 1e-5f)
        assertEquals(2.25f, b[4], 1e-5f)
        assertEquals(1.5f, b[2], 1e-5f)
        assertEquals(4.5f, b[5], 1e-5f)
        // turned 90 degrees round y, the length and the width swap
        val t = MeshPrims.place("box", green, floatArrayOf(2f, 1f, 4f), floatArrayOf(0f, 90f, 0f), floatArrayOf(0f, 0f, 0f)).bounds()
        assertEquals(4f, t[3] - t[0], 1e-4f)
        assertEquals(2f, t[5] - t[2], 1e-4f)
        assertOutward(MeshPrims.place("cylinder", green, floatArrayOf(1f, 2f, 1f), floatArrayOf(90f, 0f, 0f), floatArrayOf(0f, 0f, 0f)))
        assertNotNull(msgOf { MeshPrims.place("box", green, floatArrayOf(-1f, 1f, 1f), floatArrayOf(0f, 0f, 0f), floatArrayOf(0f, 0f, 0f)) })
        assertNotNull(msgOf { MeshPrims.place("box", green, floatArrayOf(0f, 1f, 1f), floatArrayOf(0f, 0f, 0f), floatArrayOf(0f, 0f, 0f)) })
    }

    @Test fun rotateTurnsThePickedFacesAroundTheirMiddle() {
        // a box turned round y stays the same size and in the same place
        val r = MeshOps.rotate(MeshOps.selectAll(box()), 0f, 90f, 0f)
        val b = r.mesh.bounds()
        for (a in 0 until 3) { assertEquals(-0.5f, b[a], 1e-4f); assertEquals(0.5f, b[3 + a], 1e-4f) }
        assertOutward(r.mesh)
        assertEquals(r.sel, MeshOps.selectAll(box()).sel)
        // a plank 2 long in x, turned 90 degrees round z, is 2 high in y
        val plank = MeshOps.scale(MeshOps.selectAll(box()), 2f, 1f, 1f)
        val up = MeshOps.rotate(plank, 0f, 0f, 90f).mesh.bounds()
        assertEquals(2f, up[4] - up[1], 1e-4f)
        assertEquals(1f, up[3] - up[0], 1e-4f)
        // the order is x, then y, then z: the point (1, 0, 0) turned 90 degrees round z goes to (0, 1, 0)
        val p = MeshMath.rotate(1f, 0f, 0f, 0f, 0f, 90f)
        assertEquals(0f, p[0], 1e-5f)
        assertEquals(1f, p[1], 1e-5f)
        // no angle or nothing picked: the same state comes back
        val one = box()
        assertTrue(MeshOps.rotate(one, 0f, 0f, 0f) === one)
        val none = MeshState(one.mesh, emptySet())
        assertTrue(MeshOps.rotate(none, 10f, 0f, 0f) === none)
    }

    @Test fun aSlopedPlateIsABoxTurnedRoundX() {
        val plate = MeshOps.rotate(MeshOps.scale(box(), 2f, 0.2f, 1f), 30f, 0f, 0f)
        val top = plate.mesh.faces.indices.first { plate.mesh.normal(it)[1] > 0.5f }
        val n = plate.mesh.normal(top)
        assertEquals(Math.cos(Math.toRadians(30.0)).toFloat(), n[1], 1e-4f)
        assertEquals(Math.sin(Math.toRadians(30.0)).toFloat(), n[2], 1e-4f)
    }

    @Test fun rotateCanTurnRoundAGivenPoint() {
        val b = MeshOps.rotate(box(), 0f, 0f, 90f, floatArrayOf(1f, 0f, 0f)).mesh.bounds()
        // the box was on the origin; turned 90 degrees round the point (1, 0, 0) its middle goes to (1, -1, 0)
        assertEquals(1f, (b[0] + b[3]) / 2f, 1e-4f)
        assertEquals(-1f, (b[1] + b[4]) / 2f, 1e-4f)
    }

    @Test fun mirrorCopiesTheFacesThroughAPlaneAndTheyStillLookOutwards() {
        val both = MeshOps.mirror(MeshOps.move(box(), 1.5f, 0f, 0f), 0)
        assertEquals(12, both.mesh.faces.size)
        assertEquals(16, both.mesh.vertexCount)
        assertEquals((6 until 12).toSet(), both.sel)
        val b = both.mesh.bounds()
        assertEquals(-2f, b[0], 1e-5f)
        assertEquals(2f, b[3], 1e-5f)
        // the copy alone is a box from x = -2 to -1 whose faces look outwards
        val left = MeshOps.delete(MeshState(both.mesh, (0 until 6).toSet())).mesh
        assertEquals(-1f, left.bounds()[3], 1e-5f)
        assertOutward(left)
        // a box that touches the plane: the points on the plane are shared and the face on the plane is not copied
        val touching = MeshOps.mirror(MeshOps.move(box(), 0.5f, 0f, 0f), 0)
        assertEquals(12, touching.mesh.vertexCount)
        assertEquals(11, touching.mesh.faces.size)
        assertEquals(-1f, touching.mesh.bounds()[0], 1e-5f)
        // another plane
        assertEquals(2.5f, MeshOps.mirror(box(), 1, 1f).mesh.bounds()[4], 1e-5f)
        assertNotNull(msgOf { MeshOps.mirror(box(), 3) })
        val none = MeshState(box().mesh, emptySet())
        assertTrue(MeshOps.mirror(none, 0) === none)
    }

    @Test fun arrayMakesCopiesInARow() {
        val r = MeshOps.array(box(), 4, 2f, 0f, 0f)
        assertEquals(24, r.mesh.faces.size)
        assertEquals(32, r.mesh.vertexCount)
        assertEquals((0 until 24).toSet(), r.sel)
        val b = r.mesh.bounds()
        assertEquals(-0.5f, b[0], 1e-5f)
        assertEquals(6.5f, b[3], 1e-5f)
        assertTrue(r.mesh.faces.all { f -> f.ids.all { it in 0 until 32 } })
        assertNotNull(msgOf { MeshOps.array(box(), 1, 1f, 0f, 0f) })
        assertNotNull(msgOf { MeshOps.array(box(), MeshOps.MAX_ARRAY + 1, 1f, 0f, 0f) })
        // the limit of the mesh stops a big array
        var big = MeshOps.array(box(), 64, 1f, 0f, 0f)
        val text = msgOf { repeat(40) { big = MeshOps.array(MeshOps.selectAll(big), 64, 0f, 1f, 0f) } }
        assertNotNull(text)
        assertTrue(text, text!!.contains("too big"))
    }

    @Test fun aCylinderCanHaveMoreSides() {
        val c = MeshPrims.build("cylinder", 0, 32)
        assertEquals(64, c.vertexCount)
        assertEquals(34, c.faces.size)
        assertEquals(124, c.faces.sumOf { it.ids.size - 2 })
        assertEquals(10, MeshPrims.build("cylinder", 0).faces.size)
        assertNotNull(msgOf { MeshPrims.build("cylinder", 0, 2) })
        assertNotNull(msgOf { MeshPrims.build("cylinder", 0, MeshPrims.MAX_SIDES + 1) })
    }

    @Test fun aNewMeshHasOnePartCalledBody() {
        val m = box().mesh
        assertEquals(1, m.parts.size)
        assertEquals("body", m.parts[0].name)
        assertTrue(m.hasDefaultParts())
        assertTrue(m.faces.all { it.part == 0 })
        assertEquals(0, m.partNumber("BODY"))
        assertEquals(-1, m.partNumber("turret"))
    }

    @Test fun aPartTakesThePickedFacesAndHasAPivotAndAParent() {
        val st = hullAndTurret()
        assertEquals(2, st.mesh.parts.size)
        assertEquals("turret", st.mesh.parts[1].name)
        assertEquals(0, st.mesh.parts[1].parent)
        assertEquals((6 until 12).toList(), st.mesh.facesOf(1))
        assertEquals(1f, st.mesh.parts[1].py, 1e-5f) // the middle of the turret
        assertFalse(st.mesh.hasDefaultParts())
        assertEquals(0.5f, MeshOps.pivotSpot(st.mesh, 1, "bottom")[1], 1e-5f)
        assertEquals(0f, MeshOps.pivotSpot(st.mesh, 1, "origin")[1], 1e-5f)
        assertNotNull(msgOf { MeshOps.pivotSpot(st.mesh, 1, "top") })
        assertNotNull(msgOf { MeshOps.addPart(st, "Turret") }) // the same name, whatever the case
        assertNotNull(msgOf { MeshOps.addPart(MeshState(st.mesh, emptySet()), "x") })
        assertNotNull(msgOf { MeshOps.addPart(st, "x", null, 7) })
        assertEquals("my_part", MeshOps.cleanPartName(" my part "))
        assertNotNull(msgOf { MeshOps.cleanPartName("///") })
        assertEquals("turret2", MeshOps.freePartName(st.mesh, "turret"))
        assertEquals("gun", MeshOps.freePartName(st.mesh, "gun"))
        val moved = MeshOps.setPivot(st, 1, 0f, 0.5f, 0f)
        assertEquals(0.5f, moved.mesh.parts[1].py, 1e-5f)
        assertTrue(MeshOps.setPivot(moved, 1, 0f, 0.5f, 0f) === moved)
    }

    @Test fun aModelCannotHaveTooManyParts() {
        var st = MeshOps.add(MeshState.EMPTY, MeshPrims.build("box", green))
        for (i in 1 until EditMesh.MAX_PARTS) st = MeshOps.addPart(MeshOps.add(st, MeshPrims.build("box", green)), "p$i")
        assertEquals(EditMesh.MAX_PARTS, st.mesh.parts.size)
        val text = msgOf { MeshOps.addPart(MeshOps.add(st, MeshPrims.build("box", green)), "one_more") }
        assertTrue(text, text!!.contains("64 parts"))
    }

    @Test fun aPartKeepsItsPivotOnItWhenItIsMovedAsAWhole() {
        val st = hullAndTurret() // the turret is picked
        assertEquals(1f, MeshOps.move(st, 0f, 0f, 1f).mesh.parts[1].pz, 1e-5f)
        // only some faces of the part are picked: the pivot stays
        assertEquals(0f, MeshOps.move(MeshState(st.mesh, setOf(6)), 0f, 0f, 1f).mesh.parts[1].pz, 1e-5f)
        // turned round its own middle the pivot stays; turned round another point it goes round that point
        assertEquals(1f, MeshOps.rotate(st, 0f, 90f, 0f).mesh.parts[1].py, 1e-5f)
        val far = MeshOps.rotate(st, 0f, 0f, 90f, floatArrayOf(1f, 1f, 0f)).mesh.parts[1]
        assertEquals(1f, far.px, 1e-4f)
        assertEquals(0f, far.py, 1e-4f)
        // the part keeps its name and parent
        assertEquals("turret", far.name)
        assertEquals(0, far.parent)
        val big = MeshOps.scale(st, 2f, 2f, 2f).mesh.parts[1]
        assertEquals(1f, big.py, 1e-5f)
    }

    @Test fun aPartCannotSitOnItself() {
        val st = hullAndTurret()
        assertNotNull(msgOf { MeshOps.setParent(st, 1, 1) })
        val text = msgOf { MeshOps.setParent(st, 0, 1) } // the turret already sits on the body
        assertTrue(text, text!!.contains("already sits"))
        assertEquals(-1, MeshOps.setParent(st, 1, -1).mesh.parts[1].parent)
        assertTrue(MeshOps.setParent(st, 1, 0) === st)
        assertNotNull(msgOf { MeshOps.setParent(st, 1, 5) })
    }

    @Test fun facesMoveBetweenPartsAndAPartCanBePicked() {
        val st = hullAndTurret()
        assertEquals(12, MeshOps.moveToPart(st, 0).mesh.facesOf(0).size)
        assertEquals((6 until 12).toList(), MeshOps.selectPart(st, 1).sel.sorted())
        assertNotNull(msgOf { MeshOps.moveToPart(st, 5) })
        assertNotNull(msgOf { MeshOps.selectPart(st, 5) })
        assertTrue(MeshOps.moveToPart(st, 1) === st)
        val inTurret = MeshOps.add(st, MeshPrims.build("box", green), 1)
        assertTrue(inTurret.mesh.faces.drop(12).all { it.part == 1 })
        assertNotNull(msgOf { MeshOps.add(st, MeshPrims.build("box", green), 9) })
    }

    @Test fun theToolsKeepTheParts() {
        val st = hullAndTurret()
        val mirrored = MeshOps.mirror(MeshOps.move(st, 1f, 0f, 0f), 0)
        assertEquals(18, mirrored.mesh.faces.size)
        assertTrue(mirrored.mesh.faces.drop(12).all { it.part == 1 })
        assertTrue(MeshOps.array(st, 3, 0f, 0f, 2f).mesh.faces.drop(12).all { it.part == 1 })
        val ext = MeshOps.extrude(MeshState(st.mesh, setOf(10)), 0.2f)
        assertTrue(ext.mesh.faces.drop(11).all { it.part == 1 })
        assertEquals(1, MeshOps.paint(st, 0xFF0000).mesh.faces[7].part)
        val deleted = MeshOps.delete(MeshState(st.mesh, setOf(0)))
        assertEquals(1, deleted.mesh.faces[5].part)
        assertEquals(2, deleted.mesh.parts.size)
    }

    @Test fun thePartsGoIntoTheMeshFileAndComeBack() {
        val st = hullAndTurret()
        val text = MeshJson.write(st.mesh, "tank")
        assertTrue(text, text.contains("\"version\": 2"))
        assertTrue(text, text.contains("\"parts\""))
        val back = MeshJson.read(text)
        assertEquals(2, back.parts.size)
        assertEquals("turret", back.parts[1].name)
        assertEquals(0, back.parts[1].parent)
        assertEquals(1f, back.parts[1].py, 1e-4f)
        assertEquals(st.mesh.faces.map { it.part }, back.faces.map { it.part })
        // a mesh with one plain part is a version 1 file with no parts list, as before beta 32
        val plain = MeshJson.write(box().mesh, "b")
        assertTrue(plain, plain.contains("\"version\": 1"))
        assertFalse(plain, plain.contains("parts"))
        assertFalse(plain, plain.contains("\"p\""))
        assertTrue(MeshJson.read(plain).hasDefaultParts())
        // a renamed body part is not plain any more
        val renamed = EditMesh(box().mesh.pos, box().mesh.faces, listOf(MeshPart("hull", 0f, 0f, 0f)))
        assertTrue(MeshJson.write(renamed, "r").contains("\"hull\""))
    }

    @Test fun badPartsInAMeshFileAreRefusedWithAReason() {
        fun file(parts: String, face: String = """{"v":[0,1,2],"c":"#ffffff"}""") =
            """{"format":"kb-mesh","version":2,"parts":$parts,"vertices":[[0,0,0],[1,0,0],[0,1,0]],"faces":[$face]}"""
        assertTrue(msgOf { MeshJson.read(file("""[{"name":"a","parent":0}]""")) }!!.contains("parent"))
        assertTrue(msgOf { MeshJson.read(file("""[{"name":"a","parent":1},{"name":"b","parent":0}]""")) }!!.contains("itself"))
        assertTrue(msgOf { MeshJson.read(file("""[{"name":"a"},{"name":"A"}]""")) }!!.contains("two parts"))
        assertTrue(msgOf { MeshJson.read(file("""[{"name":"a"}]""", """{"v":[0,1,2],"c":"#ffffff","p":3}""")) }!!.contains("part 3"))
        assertTrue(msgOf { MeshJson.read(file("[]")) }!!.contains("1 to"))
        assertTrue(msgOf { MeshJson.read(file("""[{"name":""}]""")) }!!.contains("no name"))
        assertTrue(msgOf { MeshJson.read(file("""[{"name":"a","pivot":[1,2]}]""")) }!!.contains("pivot"))
        assertNotNull(msgOf { MeshJson.read(file(""""nope"""")) })
        val ok = MeshJson.read(file("""[{"name":"a","pivot":[1,2,3]}]"""))
        assertEquals(3f, ok.parts[0].pz, 1e-5f)
    }

    @Test fun aModelWithOnePartIsOneNodeAsBefore() {
        val json = glbJson(MeshGlb.write(box().mesh, "tank"))
        val nodes = json["nodes"] as List<*>
        assertEquals(1, nodes.size)
        val node = nodes[0] as Map<*, *>
        assertEquals("tank", node["name"])
        assertEquals(0, (node["mesh"] as Number).toInt())
        assertNull(node["translation"])
        assertNull(node["children"])
        assertEquals(1, (json["materials"] as List<*>).size)
    }

    @Test fun aModelWithPartsBecomesATreeOfNodesWithPivotsAndOneSharedMaterial() {
        val json = glbJson(MeshGlb.write(hullAndTurret().mesh, "tank"))
        val nodes = json["nodes"] as List<*>
        assertEquals(2, nodes.size)
        val hull = nodes[0] as Map<*, *>
        val turret = nodes[1] as Map<*, *>
        assertEquals("body", hull["name"])
        assertEquals("turret", turret["name"])
        assertEquals(listOf(1), (hull["children"] as List<*>).map { (it as Number).toInt() })
        assertNull(hull["translation"]) // the pivot of the body is on the origin
        // the turret's pivot is 1 up, and the body's is on the origin
        val t = (turret["translation"] as List<*>).map { (it as Number).toFloat() }
        assertEquals(0f, t[0], 1e-5f)
        assertEquals(1f, t[1], 1e-5f)
        assertEquals(listOf(0), ((json["scenes"] as List<*>)[0] as Map<*, *>)["nodes"].let { l -> (l as List<*>).map { (it as Number).toInt() } })
        assertEquals(2, (json["meshes"] as List<*>).size)
        assertEquals(1, (json["materials"] as List<*>).size)
    }

    @Test fun everyPartIsWhereItWasInTheWorldThroughThreeLevelsOfParents() {
        var st = hullAndTurret()
        st = MeshOps.add(st, MeshPrims.place("cylinder", 0x3F5F2F, floatArrayOf(0.2f, 3f, 0.2f), floatArrayOf(90f, 0f, 0f), floatArrayOf(0f, 1f, 2f)))
        st = MeshOps.setParent(MeshOps.setPivot(MeshOps.addPart(st, "gun"), 2, 0f, 1f, 0.5f), 2, 1)
        val mesh = st.mesh
        val json = glbJson(MeshGlb.write(mesh, "tank"))
        val nodes = json["nodes"] as List<*>
        val meshes = json["meshes"] as List<*>
        val accessors = json["accessors"] as List<*>
        val lo = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
        val hi = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        fun walk(n: Int, ox: Float, oy: Float, oz: Float) {
            val node = nodes[n] as Map<*, *>
            val t = (node["translation"] as? List<*>)?.map { (it as Number).toFloat() } ?: listOf(0f, 0f, 0f)
            val x = ox + t[0]; val y = oy + t[1]; val z = oz + t[2]
            (node["mesh"] as? Number)?.let { mi ->
                for (p in (meshes[mi.toInt()] as Map<*, *>)["primitives"] as List<*>) {
                    val acc = accessors[(((p as Map<*, *>)["attributes"] as Map<*, *>)["POSITION"] as Number).toInt()] as Map<*, *>
                    val mn = (acc["min"] as List<*>).map { (it as Number).toFloat() }
                    val mx = (acc["max"] as List<*>).map { (it as Number).toFloat() }
                    val off = floatArrayOf(x, y, z)
                    for (a in 0 until 3) { lo[a] = minOf(lo[a], mn[a] + off[a]); hi[a] = maxOf(hi[a], mx[a] + off[a]) }
                }
            }
            (node["children"] as? List<*>)?.forEach { walk((it as Number).toInt(), x, y, z) }
        }
        for (r in ((json["scenes"] as List<*>)[0] as Map<*, *>)["nodes"] as List<*>) walk((r as Number).toInt(), 0f, 0f, 0f)
        val b = mesh.bounds()
        for (a in 0 until 3) { assertEquals(b[a], lo[a], 1e-4f); assertEquals(b[3 + a], hi[a], 1e-4f) }
        // three parts, one chain: body, turret on it, gun on that
        assertEquals(3, nodes.size)
    }

    @Test fun aPartWithNoFacesIsAnEmptyNodeOnlyWhenSomethingSitsOnIt() {
        // the body has no faces any more but the turret sits on it: it stays as an empty node; the hull is a root of its own
        val st = hullAndTurret()
        val hull = MeshOps.addPart(MeshOps.selectPart(st, 0), "hull")
        val json = glbJson(MeshGlb.write(hull.mesh, "tank"))
        val nodes = json["nodes"] as List<*>
        assertEquals(3, nodes.size)
        assertNull((nodes[0] as Map<*, *>)["mesh"])
        assertEquals(listOf(0, 2), ((json["scenes"] as List<*>)[0] as Map<*, *>)["nodes"].let { l -> (l as List<*>).map { (it as Number).toInt() } })
        // a part with no faces and nothing on it is left out
        val spare = MeshOps.addPart(st, "spare") // the picked turret faces move to spare; turret is empty
        val json2 = glbJson(MeshGlb.write(spare.mesh, "tank"))
        assertEquals(listOf("body", "spare"), (json2["nodes"] as List<*>).map { (it as Map<*, *>)["name"] })
    }

    @Test fun theReportListsTheParts() {
        val text = MeshInfo.lines("models/tank.mesh.json", hullAndTurret().mesh, null).joinToString("\n")
        assertTrue(text, text.contains("Parts: body (6 faces, pivot 0 0 0); turret (6 faces, pivot 0 1 0, sits on body)"))
        assertFalse(MeshInfo.lines("models/b.mesh.json", box().mesh, null).joinToString("\n").contains("Parts:"))
    }
}
