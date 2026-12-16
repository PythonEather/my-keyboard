package com.expressive.keyboard

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 12.2.0 beta 43: what MeshBoolean does around Manifold (the native part is stood in for). */
class MeshBooleanTest {
    private val red = 0xFF0000
    private val blue = 0x0000FF

    @After fun clean() { MeshBoolean.engine = null }

    private fun twoBoxes(): MeshState {
        val body = MeshOps.add(MeshState.EMPTY, MeshPrims.build("box", red))
        val named = MeshOps.addPart(MeshOps.add(body, MeshPrims.build("box", blue)), "cutter")
        return MeshState(named.mesh, emptySet())
    }

    @Test fun theResultTakesItsColoursFromTheSourceFacesAndBelongsToTheFirstPart() {
        MeshBoolean.engine = { a, _, _, _ ->
            val last = a.ids.max() + 1 // the first face of the second shape
            intArrayOf(0, 3, 0.0f.toRawBits(), 0.0f.toRawBits(), 0.0f.toRawBits(), 1.0f.toRawBits(), 0.0f.toRawBits(), 0.0f.toRawBits(),
                0.0f.toRawBits(), 1.0f.toRawBits(), 0.0f.toRawBits(), 0, 1, 2, 0, 0, 2, 1, last)
        }
        val made = MeshBoolean.combine(twoBoxes(), 0, 1, 0)
        assertEquals(listOf(red, blue), made.mesh.faces.map { it.color })
        assertTrue(made.mesh.faces.all { it.part == 0 })
        assertEquals(3, made.mesh.vertexCount)
        assertEquals(2, made.mesh.parts.size)
    }

    @Test fun anOpenShapeIsRefusedWithItsName() {
        MeshBoolean.engine = { _, _, _, _ -> intArrayOf(2) }
        try {
            MeshBoolean.combine(twoBoxes(), 0, 1, 0)
            fail("an open shape should be refused")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("\"cutter\" is not a closed shape"))
        }
    }

    @Test fun onePartTwiceIsRefused() {
        try {
            MeshBoolean.combine(twoBoxes(), 1, 1, 0)
            fail("one part twice should be refused")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("two different parts"))
        }
    }
}
