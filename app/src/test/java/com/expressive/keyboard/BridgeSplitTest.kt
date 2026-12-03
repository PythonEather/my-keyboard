package com.expressive.keyboard

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 12.1.0 alpha 25: the split of a QuickJS plugin call into script time and bridge time adds up, and the lines read well. */
class BridgeSplitTest {
    private val ms = 1_000_000L

    @Before
    fun clean() = BridgeSplit.reset()

    @After
    fun done() {
        BridgeSplit.reset()
        BridgeSplit.counting = false
    }

    private fun oneCall(total: Long, native: Long, read: Long, work: Long, reply: Long, name: String = "gl.setData") {
        BridgeSplit.native(native * ms)
        BridgeSplit.host(read * ms, work * ms, reply * ms, 2048, name)
        BridgeSplit.call(total * ms)
    }

    @Test
    fun nothingMeasuredGivesNoLine() {
        assertNull(BridgeSplit.line())
        assertEquals("", BridgeSplit.takeFrame())
    }

    @Test
    fun scriptIsNativeMinusHostAndOutsideIsTheRest() {
        // 10 ms call: 8 ms in the native call, of which 6 ms was the keyboard answering (1 read, 4 work, 1 reply)
        oneCall(total = 10, native = 8, read = 1, work = 4, reply = 1)
        val line = BridgeSplit.line()
        assertNotNull(line)
        line!!
        assertTrue(line, line.contains("1 calls, avg 10.00 ms"))
        assertTrue(line, line.contains("script 2.00 ms"))
        assertTrue(line, line.contains("host 6.00 ms"))
        assertTrue(line, line.contains("read 1.00, work 4.00, reply 1.00"))
        assertTrue(line, line.contains("outside the native call 2.00 ms"))
        assertTrue(line, line.contains("gl.setData 4.0 ms in 1 calls"))
    }

    @Test
    fun averagesOverCalls() {
        oneCall(total = 10, native = 8, read = 1, work = 4, reply = 1)
        oneCall(total = 30, native = 28, read = 3, work = 12, reply = 3)
        val line = BridgeSplit.line()!!
        assertTrue(line, line.contains("2 calls, avg 20.00 ms"))
        assertTrue(line, line.contains("script 6.00 ms"))
        assertTrue(line, line.contains("work 8.00"))
        assertTrue(line, line.contains("2 host calls, 4 KB of text"))
    }

    @Test
    fun frameWindowClearsButRunWindowStays() {
        oneCall(total = 10, native = 8, read = 1, work = 4, reply = 1)
        val first = BridgeSplit.takeFrame()
        assertTrue(first, first.contains("script 2.0 ms"))
        assertTrue(first, first.contains("host 6.0 ms"))
        assertEquals("", BridgeSplit.takeFrame())
        assertNotNull(BridgeSplit.line())
    }

    @Test
    fun hostLongerThanNativeNeverGivesNegativeScript() {
        // a host function that called back into the script is counted in both; the script share is held at zero
        oneCall(total = 10, native = 5, read = 1, work = 6, reply = 1)
        val line = BridgeSplit.line()!!
        assertTrue(line, line.contains("script 0.00 ms"))
    }

    @Test
    fun busiestHostFunctionsComeFirst() {
        oneCall(total = 10, native = 8, read = 0, work = 1, reply = 0, name = "kb.log")
        oneCall(total = 10, native = 8, read = 0, work = 5, reply = 0, name = "gl.setData")
        val line = BridgeSplit.line()!!
        assertTrue(line, line.indexOf("gl.setData") < line.indexOf("kb.log"))
    }

    @Test
    fun resetClearsEverything() {
        oneCall(total = 10, native = 8, read = 1, work = 4, reply = 1)
        BridgeSplit.reset()
        assertNull(BridgeSplit.line())
        assertEquals("", BridgeSplit.takeFrame())
    }

    @Test
    fun measuringIsOffUnlessTimingsAreOnAndACallIsRunning() {
        FrameCost.on = false
        BridgeSplit.counting = true
        assertEquals(false, BridgeSplit.on)
        FrameCost.on = true
        assertEquals(true, BridgeSplit.on)
        BridgeSplit.counting = false
        assertEquals(false, BridgeSplit.on)
        FrameCost.on = false
    }
}
