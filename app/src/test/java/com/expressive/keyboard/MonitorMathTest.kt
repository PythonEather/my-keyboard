package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    // ---- 12.2.0 beta 79: RAM details, clusters, idle-counter load, verdict

    @Test fun memArrayReadsTheLines() {
        val text = "MemTotal:        2839524 kB\nMemFree:          100000 kB\nMemAvailable:    1200000 kB\nBuffers:           20000 kB\n" +
            "Cached:           500000 kB\nSwapTotal:       1048572 kB\nSwapFree:         900000 kB\n"
        val m = MonitorMath.memArray(text)
        assertNotNull(m)
        assertEquals(2839524L, m!![MonitorMath.MEM_TOTAL])
        assertEquals(1200000L, m[MonitorMath.MEM_AVAIL])
        assertEquals(1048572L, m[MonitorMath.MEM_SWAP_TOTAL])
        assertEquals(-1L, m[MonitorMath.MEM_DIRTY])
    }

    @Test fun memArrayOldKernelWithoutAvailable() {
        val m = MonitorMath.memArray("MemTotal: 1000 kB\nMemFree: 100 kB\nBuffers: 10 kB\nCached: 40 kB\n")
        assertEquals(150L, m!![MonitorMath.MEM_AVAIL])
    }

    @Test fun memArrayNotMeminfo() {
        assertNull(MonitorMath.memArray("hello\nworld\n"))
        assertNull(MonitorMath.memArray("MemTotal: 0 kB\n"))
    }

    @Test fun memFromTotals() {
        val m = MonitorMath.memFromTotals(2772, 1000)
        assertEquals(2772L * 1024L, m[MonitorMath.MEM_TOTAL])
        assertEquals(1000L * 1024L, m[MonitorMath.MEM_AVAIL])
        assertEquals(-1L, m[MonitorMath.MEM_FREE])
    }

    @Test fun sumKbWithUnknowns() {
        assertEquals(-1L, MonitorMath.sumKb(-1L, -1L))
        assertEquals(5L, MonitorMath.sumKb(5L, -1L))
        assertEquals(12L, MonitorMath.sumKb(5L, 7L))
    }

    @Test fun decimalUnitsLikeDevCheck() {
        assertEquals("2.91", MonitorMath.gbText(2772L * 1024L))
        assertEquals("1049", MonitorMath.mbText(1024000L))
        assertEquals("-", MonitorMath.gbText(-1L))
        assertEquals("-", MonitorMath.mbText(-1L))
    }

    @Test fun clustersByTopClock() {
        val c = MonitorMath.clusters(intArrayOf(2300, 2300, 1800, 1800))
        assertEquals(2, c.size)
        assertEquals(listOf(0, 1), c[0].toList())
        assertEquals(listOf(2, 3), c[1].toList())
        assertEquals(0, MonitorMath.clusters(IntArray(0)).size)
    }

    @Test fun coreLabels() {
        assertEquals("cpu0-3", MonitorMath.coreLabel(intArrayOf(0, 1, 2, 3)))
        assertEquals("cpu5", MonitorMath.coreLabel(intArrayOf(5)))
        assertEquals("cpu0,1,4", MonitorMath.coreLabel(intArrayOf(0, 1, 4)))
        assertEquals("cpu", MonitorMath.coreLabel(IntArray(0)))
    }

    @Test fun idleLoad() {
        assertEquals(25, MonitorMath.idleLoad(750L, 1000L))
        assertEquals(0, MonitorMath.idleLoad(2000L, 1000L))
        assertNull(MonitorMath.idleLoad(-1L, 1000L))
        assertNull(MonitorMath.idleLoad(5L, 0L))
    }

    @Test fun averageLoadSkipsUnknownCores() {
        assertEquals(15, MonitorMath.averageLoad(intArrayOf(10, 20, -1, 50), intArrayOf(0, 1, 2)))
        assertEquals(-1, MonitorMath.averageLoad(intArrayOf(-1, -1), intArrayOf(0, 1)))
    }

    @Test fun verdictSaysOnlyWhatTheNumbersAllow() {
        assertTrue(MonitorMath.verdict(-1, 50, 50, false).contains("no verdict"))
        assertTrue(MonitorMath.verdict(10, 10, 50, false).contains("mostly idle"))
        assertTrue(MonitorMath.verdict(60, 70, 50, false).contains("large part"))
        assertTrue(MonitorMath.verdict(5, 80, 50, false).contains("outside this app"))
        assertTrue(MonitorMath.verdict(10, -1, 80, false).contains("suggests"))
        assertTrue(MonitorMath.verdict(10, -1, 80, false).contains("cannot be confirmed"))
    }

    // ---- 12.2.0 beta 80

    @Test fun batteryCurrentUnits() {
        assertEquals(-450, MonitorMath.currentMa(-450000))
        assertEquals(620, MonitorMath.currentMa(620))
        assertEquals(Int.MIN_VALUE, MonitorMath.currentMa(0))
        assertEquals(Int.MIN_VALUE, MonitorMath.currentMa(Int.MIN_VALUE))
    }
}
