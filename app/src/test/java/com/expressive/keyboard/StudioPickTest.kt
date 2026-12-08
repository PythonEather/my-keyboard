package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 56, PocketLight Phase 4: picking an object on the real picture by a ray against the boxes of the objects. */
class StudioPickTest {
    private val box = floatArrayOf(-1f, -1f, -1f, 1f, 1f, 1f)

    @Test fun aRayAtTheBoxEntersWhereItsFaceIs() {
        val t = StudioGizmo.rayBox(floatArrayOf(0f, 0f, 5f), floatArrayOf(0f, 0f, -1f), box)
        assertNotNull(t)
        assertEquals(4f, t!!, 1e-4f)
    }

    @Test fun aRayBesideOrAwayFromTheBoxMisses() {
        assertNull(StudioGizmo.rayBox(floatArrayOf(3f, 0f, 5f), floatArrayOf(0f, 0f, -1f), box))
        assertNull(StudioGizmo.rayBox(floatArrayOf(0f, 0f, -5f), floatArrayOf(0f, 0f, -1f), box))
    }

    @Test fun theNearestBoxWins() {
        val near = floatArrayOf(-1f, -1f, 2f, 1f, 1f, 3f)
        val ray = arrayOf(floatArrayOf(0f, 0f, 10f), floatArrayOf(0f, 0f, -1f))
        assertEquals("near", StudioGizmo.pickBoxes(ray, listOf("far" to box, "near" to near)))
        assertNull(StudioGizmo.pickBoxes(arrayOf(floatArrayOf(9f, 9f, 10f), floatArrayOf(0f, 0f, -1f)), listOf("far" to box, "near" to near)))
    }

    @Test fun aBoxHasEightCornersAndTwelveEdges() {
        val c = StudioGizmo.boxCorners(box)
        assertEquals(8, c.size)
        assertEquals(listOf(-1f, -1f, -1f), c[0].toList())
        assertEquals(listOf(1f, 1f, 1f), c[7].toList())
        assertEquals(12, StudioGizmo.BOX_EDGES.size)
        assertEquals(12, StudioGizmo.BOX_EDGES.map { setOf(it[0], it[1]) }.toSet().size)
        assertTrue(StudioGizmo.BOX_EDGES.all { Integer.bitCount(it[0] xor it[1]) == 1 })
    }
}
