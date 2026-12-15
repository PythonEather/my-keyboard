package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 12.2.0 beta 34, PocketLight Model editor: Inset (a panel on each picked face) and the edge lines of MeshLook. Started by hand from the Actions tab (Test mesh editor). */
class MeshInsetTest {
    private val grey = 0x808080

    private fun box(): EditMesh = MeshPrims.build("box", grey)

    private fun along(m: EditMesh, face: Int, n: FloatArray): Float {
        val p = m.faces[face].ids[0] * 3
        return m.pos[p] * n[0] + m.pos[p + 1] * n[1] + m.pos[p + 2] * n[2]
    }

    @Test fun anInsetMakesARingAndAnInnerFace() {
        val m = box()
        val r = MeshOps.inset(MeshState(m, setOf(4)), 0.1f, 0f)
        assertEquals(m.faces.size + 4, r.mesh.faces.size)
        assertEquals(m.vertexCount + 4, r.mesh.vertexCount)
        assertEquals(1, r.sel.size)
        assertTrue(MeshInfo.flatFaces(r.mesh).isEmpty())
    }

    @Test fun theInnerFaceLooksTheSameWayAndIsSmaller() {
        val m = box()
        val n = m.normal(4)
        val r = MeshOps.inset(MeshState(m, setOf(4)), 0.1f, 0f)
        val f = r.sel.single()
        val nn = r.mesh.normal(f)
        assertEquals(1f, n[0] * nn[0] + n[1] * nn[1] + n[2] * nn[2], 1e-4f)
        assertEquals(m.area(4) * 0.64f, r.mesh.area(f), 1e-3f)
    }

    @Test fun theDepthMovesTheInnerFaceAlongTheNormal() {
        val m = box()
        val n = m.normal(4)
        val flat = MeshOps.inset(MeshState(m, setOf(4)), 0.1f, 0f)
        val raised = MeshOps.inset(MeshState(m, setOf(4)), 0.1f, 0.2f)
        val sunk = MeshOps.inset(MeshState(m, setOf(4)), 0.1f, -0.2f)
        val base = along(flat.mesh, flat.sel.single(), n)
        assertEquals(base + 0.2f, along(raised.mesh, raised.sel.single(), n), 1e-4f)
        assertEquals(base - 0.2f, along(sunk.mesh, sunk.sel.single(), n), 1e-4f)
    }

    @Test fun aWidthThatIsTooBigIsCutDown() {
        val m = box()
        val r = MeshOps.inset(MeshState(m, setOf(4)), 5f, 0f)
        val f = r.sel.single()
        assertTrue(r.mesh.area(f) > 0f)
        assertTrue(r.mesh.area(f) < m.area(4))
        val n = m.normal(4)
        val nn = r.mesh.normal(f)
        assertTrue(n[0] * nn[0] + n[1] * nn[1] + n[2] * nn[2] > 0.99f)
    }

    @Test fun everyFaceOfABoxCanBeInsetAtOnce() {
        val m = box()
        val r = MeshOps.inset(MeshState(m, m.faces.indices.toSet()), 0.1f, 0.05f)
        assertEquals(30, r.mesh.faces.size)
        assertEquals(6, r.sel.size)
        assertTrue(MeshInfo.flatFaces(r.mesh).isEmpty())
    }

    @Test fun nothingPickedChangesNothingAndABadWidthIsRefused() {
        val st = MeshState(box(), emptySet())
        assertSame(st, MeshOps.inset(st, 0.1f, 0f))
        for (bad in listOf(0f, -1f, Float.NaN)) {
            try { MeshOps.inset(MeshState(box(), setOf(0)), bad, 0f); fail("width $bad was accepted") } catch (e: IllegalArgumentException) { assertNotNull(e.message) }
        }
    }

    @Test fun theColourAndPartOfTheFaceStay() {
        val m = EditMesh(box().pos, box().faces.mapIndexed { i, f -> if (i == 4) MeshFace(f.ids, 0x123456, 0) else f })
        val r = MeshOps.inset(MeshState(m, setOf(4)), 0.1f, 0f)
        assertEquals(0x123456, r.mesh.faces[r.sel.single()].color)
        assertEquals(5, r.mesh.faces.count { it.color == 0x123456 })
    }

    @Test fun edgeLinesAreFoundOnTheEdgesOfABox() {
        val m = box()
        val c = MeshLook.creases(m)
        assertEquals(m.faces.size, c.size)
        // every face of a box has 4 sharp edges, each is a pair of point numbers
        for (i in m.faces.indices) assertEquals(8, c[i]?.size)
    }

    @Test fun aFlatSheetHasNoEdgeLinesAndASlopedOneHasThem() {
        val plane = MeshPrims.build("plane", grey)
        assertTrue(MeshLook.creases(plane).all { it == null })
        val r = MeshOps.inset(MeshState(box(), setOf(4)), 0.1f, 0.3f)
        val c = MeshLook.creases(r.mesh)
        assertNotNull(c[r.sel.single()])
    }
}
