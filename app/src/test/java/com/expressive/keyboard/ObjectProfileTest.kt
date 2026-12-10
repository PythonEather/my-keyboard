package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 66: the per-object cost counters of the Studio. */
class ObjectProfileTest {
    private fun frame(vararg e: Triple<String, Long, Int>) {
        for ((id, ns, tris) in e) ObjectProfile.add(id, ns, tris, 1)
        ObjectProfile.endFrame()
    }

    @Test
    fun theHeaviestObjectComesFirstWithItsShare() {
        ObjectProfile.reset()
        frame(Triple("a", 1_000_000L, 100), Triple("b", 3_000_000L, 900))
        val rows = ObjectProfile.rows()
        assertEquals(listOf("b", "a"), rows.map { it.id })
        assertEquals(3f, rows[0].ms, 0.001f)
        assertEquals(0.75f, rows[0].share, 0.001f)
        assertEquals(900, rows[0].triangles)
        assertEquals(1, rows[0].draws)
    }

    @Test
    fun theTimeOfAnObjectsPartsAddsUpInOneFrame() {
        ObjectProfile.reset()
        ObjectProfile.add("tree", 1_000_000L, 50, 1)
        ObjectProfile.add("tree", 2_000_000L, 70, 1)
        ObjectProfile.endFrame()
        val r = ObjectProfile.costOf("tree")!!
        assertEquals(3f, r.ms, 0.001f)
        assertEquals(120, r.triangles)
        assertEquals(2, r.draws)
    }

    @Test
    fun theValueIsARunningAverage() {
        ObjectProfile.reset()
        frame(Triple("a", 1_000_000L, 1))
        frame(Triple("a", 3_000_000L, 1))
        val ms = ObjectProfile.costOf("a")!!.ms
        assertTrue(ms > 1f && ms < 3f)
    }

    @Test
    fun anObjectNotDrawnForAWhileDropsOut() {
        ObjectProfile.reset()
        frame(Triple("gone", 1_000_000L, 1), Triple("here", 1_000_000L, 1))
        for (i in 0 until 100) frame(Triple("here", 1_000_000L, 1))
        assertNull(ObjectProfile.costOf("gone"))
        assertNotNull(ObjectProfile.costOf("here"))
        assertEquals(1, ObjectProfile.count())
    }

    @Test
    fun sharedCallsAreMarkedAndTheLineSaysSo() {
        ObjectProfile.reset()
        ObjectProfile.add("rock1", 400_000L, 200, 0, true)
        ObjectProfile.add("rock2", 400_000L, 200, 0, true)
        ObjectProfile.endFrame()
        val r = ObjectProfile.costOf("rock1")!!
        assertTrue(r.instanced)
        assertEquals(0.5f, r.share, 0.001f)
        assertTrue(ObjectProfile.line(r).contains("shared call"))
        assertTrue(ObjectProfile.line(r).startsWith("0.40 ms · 50%"))
    }

    @Test
    fun tinyCostsAndOneDrawReadWell() {
        ObjectProfile.reset()
        frame(Triple("dot", 1_000L, 12))
        val line = ObjectProfile.line(ObjectProfile.costOf("dot")!!)
        assertTrue(line, line.startsWith("<0.01 ms"))
        assertTrue(line, line.endsWith("12 triangles · 1 draw"))
    }

    @Test
    fun resetEmptiesEverything() {
        ObjectProfile.reset()
        frame(Triple("a", 1_000_000L, 1))
        ObjectProfile.reset()
        assertEquals(0, ObjectProfile.count())
        assertTrue(ObjectProfile.rows().isEmpty())
        assertEquals(0f, ObjectProfile.totalMs(), 0f)
        assertFalse(ObjectProfile.on)
    }
}
