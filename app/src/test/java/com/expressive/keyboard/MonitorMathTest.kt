package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MonitorMathTest {
    @Test fun cpuLineBusyAndTotal() {
        val r = MonitorMath.parseCpuLine("cpu  100 0 50 800 50 0 0 0 0 0\ncpu0 1 2 3 4 5\n")
        assertNotNull(r)
        assertEquals(150L, r!![0])
        assertEquals(1000L, r[1])
    }

    @Test fun cpuLineMissing() {
        assertNull(MonitorMath.parseCpuLine("intr 1 2 3\n"))
        assertNull(MonitorMath.parseCpuLine("cpu  1 2\n"))
    }

    @Test fun percentBetweenTwoReads() {
        assertEquals(25, MonitorMath.percent(longArrayOf(100, 1000), longArrayOf(150, 1200)))
        assertNull(MonitorMath.percent(longArrayOf(100, 1000), longArrayOf(100, 1000)))
        assertNull(MonitorMath.percent(null, longArrayOf(1, 2)))
    }

    @Test fun threadStatWithSpacesInName() {
        val t = MonitorMath.parseThreadStat("123 (GLThread 4567) S 1 2 3 4 5 6 7 8 9 10 40 25 0 0 20 0 1")
        assertNotNull(t)
        assertEquals("GLThread 4567", t!!.name)
        assertEquals(65L, t.ticks)
    }

    @Test fun threadStatBroken() {
        assertNull(MonitorMath.parseThreadStat("garbage"))
        assertNull(MonitorMath.parseThreadStat("1 (x) S 1 2"))
    }

    @Test fun threadPercent() {
        assertEquals(50, MonitorMath.threadPercent(50, 1000, 100))
        assertEquals(0, MonitorMath.threadPercent(0, 1000, 100))
        assertEquals(100, MonitorMath.threadPercent(500, 1000, 100))
        assertEquals(500, MonitorMath.busyPercent(500, 1000, 100))
    }

    @Test fun loadFile() {
        assertEquals(42, MonitorMath.parseLoad("42\n"))
        assertEquals(7, MonitorMath.parseLoad("7 7 0"))
        assertNull(MonitorMath.parseLoad("1280000"))
        assertNull(MonitorMath.parseLoad("no digits"))
    }

    @Test fun vulkanVersion() {
        assertEquals("1.1", MonitorMath.vulkanText((1 shl 22) or (1 shl 12)))
    }

    @Test fun tailKeepsNewest() {
        assertEquals(listOf(3f, 4f), MonitorMath.tail(listOf(1f, 2f, 3f, 4f), 2))
        assertEquals(listOf(1f), MonitorMath.tail(listOf(1f), 5))
    }
}
