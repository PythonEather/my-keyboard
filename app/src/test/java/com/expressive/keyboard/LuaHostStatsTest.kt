package com.expressive.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 18: the list of slow Lua host calls and the parts timed on their own. */
class LuaHostStatsTest {
    @Test
    fun aCallOf50MsOrMoreIsListedByName() {
        LuaHostStats.reset()
        LuaHostStats.add("physics.addMesh", 1_000_000L, 446_000_000L)
        LuaHostStats.add("scene", 0L, 2_000_000L)
        val line = LuaHostStats.slowLine()
        assertNotNull(line)
        assertTrue(line!!.contains("physics.addMesh 447.0 ms"))
        assertFalse(line.contains("scene"))
    }

    @Test
    fun noSlowCallGivesNoLine() {
        LuaHostStats.reset()
        LuaHostStats.add("scene", 0L, 49_000_000L)
        assertNull(LuaHostStats.slowLine())
    }

    @Test
    fun onlyTheLastSixSlowCallsAreKept() {
        LuaHostStats.reset()
        for (i in 1..9) LuaHostStats.add("call$i", 0L, 60_000_000L)
        val line = LuaHostStats.slowLine()!!
        assertTrue(line.contains("last 6"))
        assertFalse(line.contains("call3 "))
        assertTrue(line.contains("call4 "))
        assertTrue(line.contains("call9 "))
    }

    @Test
    fun partsAreCountedOnTheirOwnAndNotInTheTotals() {
        LuaHostStats.reset()
        LuaHostStats.part("overlay parse", 3_000_000L)
        LuaHostStats.part("overlay parse", 5_000_000L)
        val line = LuaHostStats.partsLine()!!
        assertTrue(line.contains("overlay parse 8.0 ms in 2 calls (longest 5.0)"))
        assertNull(LuaHostStats.line())
    }

    @Test
    fun resetClearsEverything() {
        LuaHostStats.add("x", 0L, 90_000_000L)
        LuaHostStats.part("y", 1L)
        LuaHostStats.reset()
        assertNull(LuaHostStats.slowLine())
        assertNull(LuaHostStats.partsLine())
        assertNull(LuaHostStats.line())
    }
}
