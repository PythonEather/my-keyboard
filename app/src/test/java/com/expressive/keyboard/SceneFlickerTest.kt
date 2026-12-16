package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 37, the flicker warning: boxes that share a surface. */
class SceneFlickerTest {
    // minX, minY, minZ, maxX, maxY, maxZ
    private val ground = floatArrayOf(0f, -1f, 0f, 10f, 0f, 10f)
    private val road = floatArrayOf(2f, 0f, 2f, 6f, 0f, 6f)
    private val onTop = floatArrayOf(2f, 0f, 2f, 3f, 1f, 3f)

    private fun check(vararg b: FloatArray, looks: List<String>): SceneFlicker.Report {
        val box = FloatArray(b.size * 6)
        for ((k, v) in b.withIndex()) System.arraycopy(v, 0, box, k * 6, 6)
        return SceneFlicker.analyzeBoxes(b.indices.map { "o$it" }, looks, box, b.size, 0)
    }

    @Test fun aPlaneOnTheTopOfTheGroundFlickers() {
        val r = check(ground, road, looks = listOf("g", "r"))
        assertEquals(2, r.objects)
        assertEquals(1, r.pairs)
        assertEquals('y', r.examples[0].axis)
    }

    @Test fun aBoxStandingOnTheGroundDoesNot() {
        val r = check(ground, onTop, looks = listOf("g", "b"))
        assertEquals(0, r.pairs)
        assertTrue(!r.any)
    }

    @Test fun sameLookIsNotFlickerButIdenticalCopiesAreCounted() {
        val r = check(ground, road, ground.copyOf(), looks = listOf("g", "g", "g"))
        assertEquals(0, r.pairs)
        assertEquals(1, r.duplicates)
    }

    @Test fun boxesSideBySideDoNotFlicker() {
        val a = floatArrayOf(0f, 0f, 0f, 1f, 1f, 1f)
        val b = floatArrayOf(1f, 0f, 0f, 2f, 1f, 1f)
        assertEquals(0, check(a, b, looks = listOf("a", "b")).pairs)
    }
}
