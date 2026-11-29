package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Streamed tiles of a gl layer: adding, replacing, removing, the numbers cap and hiding far tiles. */
class GlTilesTest {
    private var changes = 0
    private fun sets() = TileSets<String> { changes++ }

    @Test fun addReplaceRemove() {
        val s = sets()
        assertNull(s.put("p/w", "a", "A", 100, null, 0f))
        assertNull(s.put("p/w", "b", "B", 50, null, 0f))
        assertEquals(2 to 150L, s.info("p/w"))
        assertNull(s.put("p/w", "a", "A2", 30, null, 0f))   // replaces: the numbers follow
        assertEquals(2 to 80L, s.info("p/w"))
        assertTrue(s.remove("p/w", "b"))
        assertFalse(s.remove("p/w", "b"))
        assertEquals(1 to 30L, s.info("p/w"))
        assertEquals(listOf("A2"), s.read("p/w")!!.visible.map { it.mesh })
    }

    @Test fun numbersCapIsEnforcedAndNothingChangesOnRefusal() {
        val s = sets()
        assertNull(s.put("p/w", "a", "A", 10_000_000, null, 0f))
        val before = changes
        assertNotNull(s.put("p/w", "b", "B", 7_000_000, null, 0f))
        assertEquals(before, changes)
        assertEquals(1 to 10_000_000L, s.info("p/w"))
        assertNull(s.put("p/w", "a", "A", 16_000_000, null, 0f))   // a replace may use the room it frees
    }

    @Test fun tileAndSetLimits() {
        val s = sets()
        for (i in 0 until TileSets.MAX_TILES) assertNull(s.put("p/w", "t$i", "x", 1, null, 0f))
        assertNotNull(s.put("p/w", "one-more", "x", 1, null, 0f))
        assertNull(s.put("p/w", "t0", "y", 1, null, 0f))   // replacing is not adding
        for (i in 0 until TileSets.MAX_SETS - 1) assertNull(s.put("p/s$i", "a", "x", 1, null, 0f))
        assertNotNull(s.put("p/too-many", "a", "x", 1, null, 0f))
    }

    @Test fun farTilesAreHiddenAndNearOnesBack() {
        val s = sets()
        s.put("p/w", "near", "N", 1, floatArrayOf(0f, 0f, 0f), 10f)
        s.put("p/w", "far", "F", 1, floatArrayOf(500f, 0f, 0f), 10f)
        s.put("p/w", "nowhere", "U", 1, null, 0f)   // no position: always drawn
        assertEquals(3, s.read("p/w")!!.visible.size)
        s.setView("p/w", floatArrayOf(0f, 0f, 0f), 100f)
        assertEquals(listOf("N", "U"), s.read("p/w")!!.visible.map { it.mesh })
        assertEquals(3, s.read("p/w")!!.all.size)
        s.setView("p/w", floatArrayOf(495f, 0f, 0f), 100f)
        assertEquals(listOf("F", "U"), s.read("p/w")!!.visible.map { it.mesh })
        s.setView("p/w", null, 0f)
        assertEquals(3, s.read("p/w")!!.visible.size)
    }

    @Test fun sameViewDoesNotWakeTheRenderer() {
        val s = sets()
        s.put("p/w", "near", "N", 1, floatArrayOf(0f, 0f, 0f), 10f)
        s.put("p/w", "far", "F", 1, floatArrayOf(500f, 0f, 0f), 10f)
        s.setView("p/w", floatArrayOf(0f, 0f, 0f), 100f)
        val v = s.read("p/w")!!.version
        val c = changes
        s.setView("p/w", floatArrayOf(5f, 0f, 0f), 100f)   // walked a little: the same tiles show
        assertEquals(c, changes)
        assertEquals(v, s.read("p/w")!!.version)
    }

    @Test fun clearAndPluginCleanup() {
        val s = sets()
        s.put("a/w", "t", "x", 1, null, 0f)
        s.put("a/v", "t", "x", 1, null, 0f)
        s.put("ab/w", "t", "x", 1, null, 0f)
        assertTrue(s.clear("a/v"))
        assertNull(s.read("a/v"))
        s.clearPlugin("a")
        assertNull(s.read("a/w"))
        assertNotNull(s.read("ab/w"))   // another plugin whose id starts the same way stays
    }

    @Test fun idsAreChecked() {
        assertEquals("tile_1.2:x-y", TileSets.cleanId("tile_1.2:x-y"))
        assertNull(TileSets.cleanId(""))
        assertNull(TileSets.cleanId("a/b"))
        assertNull(TileSets.cleanId("x".repeat(65)))
    }
}
