package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 81: the callers field of a Lua profiler row. Plain JVM. */
class LuaProfRowsTest {
    @Test
    fun callersAreSortedAndShownAsAShareOfTheFunctionsTime() {
        val c = LuaProfRows.parseCallers("blocked@main.lua:877=620;separated@main.lua:2701=200;@main.lua:4845=90", 1000L)
        assertEquals(3, c.size)
        assertEquals("blocked main.lua:877", c[0].first)
        assertEquals(62.0, c[0].second, 0.01)
        assertTrue(c[2].first.startsWith("(no name)"))
        assertEquals("blocked main.lua:877 (62%), separated main.lua:2701 (20%), (no name) main.lua:4845 (9%)", LuaProfRows.callersText(c))
    }

    @Test
    fun emptyOrBrokenInputGivesNothing() {
        assertTrue(LuaProfRows.parseCallers("", 1000L).isEmpty())
        assertTrue(LuaProfRows.parseCallers("garbage", 1000L).isEmpty())
        assertTrue(LuaProfRows.parseCallers("a@b:1=5", 0L).isEmpty())
    }
}
