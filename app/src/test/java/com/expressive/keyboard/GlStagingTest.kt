package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlStagingTest {
    @Test
    fun floatsComeBackAsTheyWentIn() {
        val s = GlStaging()
        val b = s.floats(floatArrayOf(1f, -2.5f, 3f))
        assertEquals(3, b.remaining())
        assertEquals(0, b.position())
        assertEquals(-2.5f, b.get(1), 0f)
    }

    @Test
    fun theSameMemoryIsUsedAgainForSmallUploads() {
        val s = GlStaging()
        val before = s.retainedBytes
        repeat(50) { s.floats(FloatArray(1000) { it.toFloat() }) }
        assertEquals(before, s.retainedBytes)
        s.floats(FloatArray(20_000))
        assertTrue(s.retainedBytes >= 80_000)
        val grown = s.retainedBytes
        s.floats(FloatArray(10))
        assertEquals(grown, s.retainedBytes)
    }

    @Test
    fun aHugeUploadIsNotKept() {
        val s = GlStaging(keepBytes = 1000)
        val before = s.retainedBytes
        val b = s.floats(FloatArray(5000) { it.toFloat() })
        assertEquals(5000, b.remaining())
        assertEquals(4999f, b.get(4999), 0f)
        assertEquals(before, s.retainedBytes)
    }

    @Test
    fun indicesAreCutLikeToShort() {
        val s = GlStaging()
        val b = s.shorts(intArrayOf(0, 1, 65535, 65536, 70000))
        assertEquals(5, b.remaining())
        assertEquals(0, b.get(0).toInt())
        assertEquals(65535.toShort(), b.get(2))
        assertEquals(65536.toShort(), b.get(3))
        assertEquals(70000.toShort(), b.get(4))
        val w = s.ints(intArrayOf(7, 70000))
        assertEquals(70000, w.get(1))
    }

    @Test
    fun anEmptyArrayGivesAnEmptyBuffer() {
        val s = GlStaging()
        assertEquals(0, s.floats(FloatArray(0)).remaining())
        assertEquals(0, s.shorts(IntArray(0)).remaining())
    }
}
