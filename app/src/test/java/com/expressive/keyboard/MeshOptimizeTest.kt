package com.expressive.keyboard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 61: the rules around meshoptimizer (the choice of a level, the size on the screen, unpacking what the native code gives back). The native library itself is not loaded on a plain JVM. */
class MeshOptimizeTest {
    @Test fun theLevelFollowsTheShareOfTheScreen() {
        assertEquals(0, MeshOptimize.levelFor(0.5f, 0, 2))
        assertEquals(1, MeshOptimize.levelFor(0.10f, 0, 2))
        assertEquals(2, MeshOptimize.levelFor(0.05f, 0, 2))
        assertEquals(0, MeshOptimize.levelFor(0.05f, 0, 0))
        assertEquals(0, MeshOptimize.levelFor(Float.MAX_VALUE, 2, 2))
    }

    @Test fun anObjectOnTheBorderDoesNotFlicker() {
        // it came in at level 1 (under 16%): it goes back to level 0 only above 16% * 1.25 = 20%
        assertEquals(1, MeshOptimize.levelFor(0.17f, 1, 2))
        assertEquals(1, MeshOptimize.levelFor(0.19f, 1, 2))
        assertEquals(0, MeshOptimize.levelFor(0.21f, 1, 2))
    }

    @Test fun theFieldOfViewComesFromTheViewProjection() {
        val perspective = FloatArray(16)
        perspective[5] = 2f
        perspective[11] = -1f
        assertEquals(2f, MeshOptimize.focalOf(perspective), 1e-5f)
        val ortho = FloatArray(16)
        ortho[5] = 2f
        assertEquals(0f, MeshOptimize.focalOf(ortho), 0f)
        assertEquals(0f, MeshOptimize.focalOf(FloatArray(4)), 0f)
    }

    @Test fun theShareOfTheScreenGrowsWithTheZoomAndFallsWithTheDistance() {
        assertEquals(0.2f, MeshOptimize.screenShare(1f, 11f, 2f), 1e-5f)
        assertTrue(MeshOptimize.screenShare(1f, 11f, 4f) > MeshOptimize.screenShare(1f, 11f, 2f))
        assertTrue(MeshOptimize.screenShare(1f, 30f, 2f) < MeshOptimize.screenShare(1f, 11f, 2f))
        // inside the ball, or an unknown view: the full model
        assertEquals(Float.MAX_VALUE, MeshOptimize.screenShare(1f, 0.5f, 2f), 0f)
        assertEquals(Float.MAX_VALUE, MeshOptimize.screenShare(1f, 11f, 0f), 0f)
    }

    @Test fun theAnswerOfTheEngineIsUnpacked() {
        val vb = FloatArray(8 * 3)
        val ib = IntArray(600) { it % 3 }
        MeshOptimize.engine = { _, _, _, _, _, _ -> intArrayOf(3, 3, 0, 0, 1, 2) }
        try {
            val r = MeshOptimize.optimize(vb, 8, ib, true, true)
            assertNotNull(r)
            assertEquals(24, r!!.vertices.size)
            assertEquals(600, r.indices.size)
            assertArrayEquals(intArrayOf(0, 1, 2), r.lods[0])
            assertNull(r.lods[1])
            assertTrue(r.hasLods)
        } finally {
            MeshOptimize.engine = null
        }
    }

    @Test fun anAnswerThatDoesNotFitIsRefused() {
        val vb = FloatArray(8 * 3)
        val ib = IntArray(600) { it % 3 }
        MeshOptimize.engine = { _, _, _, _, _, _ -> intArrayOf(3, 3, 0, 0, 1, 9) }
        try {
            assertNull(MeshOptimize.optimize(vb, 8, ib, true, true))
        } finally {
            MeshOptimize.engine = null
        }
    }

    @Test fun aSmallPartThatKeepsItsOrderIsLeftAlone() {
        MeshOptimize.engine = { _, _, _, _, _, _ -> throw AssertionError("the engine must not be asked") }
        try {
            assertNull(MeshOptimize.optimize(FloatArray(8 * 3), 8, intArrayOf(0, 1, 2), false, true))
        } finally {
            MeshOptimize.engine = null
        }
    }
}
