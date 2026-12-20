package com.expressive.keyboard

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 12.2.0 beta 31: the tick recorder (how often the script ticks, what a tick costs, the ticker's step). Plain JVM, no Android classes. */
class PerfTicksTest {
    private var now = 1_000_000L

    @Before
    fun setUp() {
        PerfTicks.on = true
        PerfTicks.alloc = null
        PerfTicks.clock = { now }
        PerfTicks.reset()
    }

    @After
    fun tearDown() {
        PerfTicks.reset()
        PerfTicks.alloc = null
        PerfTicks.clock = { System.currentTimeMillis() }
    }

    private fun ns(ms: Double): Long = (ms * 1_000_000.0).toLong()

    /**
     * Records [n] ticks: [dtMs] since the tick before, the ticker on [stepMs], each tick taking [costMs] of which [pushMs] was one kb.scene call
     * (0: none) carrying [objects] objects, [created] of them new. [heldEvery] > 0 makes every that-many-th tick follow a rest of 20 ms.
     */
    private fun ticks(
        n: Int, dtMs: Long, stepMs: Long, costMs: Double, smoothedMs: Double, pushMs: Double = 0.0, objects: Int = 0, created: Int = 0, heldEvery: Int = 0
    ) {
        for (i in 0 until n) {
            now += dtMs
            PerfTicks.begin()
            if (pushMs > 0.0) PerfTicks.push(ns(pushMs), objects, created)
            val held = if (heldEvery > 0 && i % heldEvery == 0) 20L else 0L
            PerfTicks.tick(dtMs, stepMs, ns(costMs), smoothedMs, held)
        }
    }

    @Test
    fun nothingRecordedSaysSo() {
        assertNull(PerfTicks.facts())
        assertEquals(0L, PerfTicks.tickCount())
        assertEquals("", PerfTicks.verdictText())
        assertTrue(PerfTicks.ticksText().contains("No script ticks recorded yet"))
        assertNull(PerfTicks.reportBlock())
    }

    @Test
    fun tooFewTicksAreNotJudged() {
        ticks(10, 17L, 15L, 3.0, 3.0)
        assertTrue(PerfTicks.verdictText().contains("too few to judge"))
    }

    @Test
    fun theTickIsSplitIntoTheSceneCallAndTheRestOfTheScript() {
        ticks(100, 67L, 66L, 15.0, 15.0, pushMs = 2.0, objects = 500, created = 3)
        val f = PerfTicks.facts()!!
        assertEquals(100L, f.ticks)
        assertEquals(15.0, f.costAvg, 0.05)
        assertEquals(2.0, f.pushInTickAvg, 0.05)
        assertEquals(13.0, f.scriptAvg, 0.1)
        assertEquals(100L, f.pushes)
        assertEquals(1.0, f.pushesPerTick, 0.001)
        assertEquals(500.0, f.objectsPerPush, 0.001)
        assertEquals(3.0, f.createdPerPush, 0.001)
    }

    @Test
    fun aTickerStuckOnTheSlowStepIsNamedAsTheBottleneck() {
        ticks(120, 67L, 66L, 15.0, 15.1, pushMs = 2.0, objects = 500, created = 3)
        val f = PerfTicks.facts()!!
        assertEquals(14.9, f.perSecond, 0.2)
        assertEquals(1.0, f.slowShare, 0.001)
        val v = PerfTicks.verdictText()
        assertTrue(v, v.contains("Bottleneck: the ticker's own throttle"))
        assertTrue(v, v.contains("66 ms"))
        assertTrue(v, v.contains("100% on 66 ms"))
        assertTrue(v, v.contains("kb.scene call 2.0 ms + the rest of the script 13.0 ms"))
    }

    @Test
    fun aFastTickerIsNotBlamed() {
        ticks(120, 16L, 15L, 4.0, 4.0, pushMs = 1.0, objects = 100)
        val v = PerfTicks.verdictText()
        assertTrue(v, v.contains("not what holds the scene back"))
        assertFalse(v, v.contains("Bottleneck"))
    }

    @Test
    fun aMidStepIsReportedWithoutCallingItTheSlowestStep() {
        ticks(120, 40L, 32L, 9.0, 9.0)
        val v = PerfTicks.verdictText()
        assertTrue(v, v.contains("slow step"))
        assertFalse(v, v.contains("slowest step"))
    }

    @Test
    fun fastStepButFewTicksPointsAtTheMainThread() {
        ticks(120, 80L, 15L, 3.0, 3.0)
        val v = PerfTicks.verdictText()
        assertTrue(v, v.contains("main thread busy"))
    }

    @Test
    fun aSceneCallOutsideATickIsNotPartOfTheTick() {
        PerfTicks.push(ns(3.0), 10, 0)
        ticks(40, 17L, 15L, 4.0, 4.0)
        val f = PerfTicks.facts()!!
        assertEquals(0.0, f.pushInTickAvg, 0.0001)
        assertEquals(1L, f.pushes)
        assertEquals(4.0, f.costAvg, 0.05)
    }

    @Test
    fun restsAfterSlowTicksAreCounted() {
        ticks(100, 50L, 32L, 10.0, 10.0, heldEvery = 2)
        val f = PerfTicks.facts()!!
        assertEquals(0.5, f.heldShare, 0.001)
        assertEquals(20.0, f.heldAvg, 0.001)
        assertTrue(PerfTicks.verdictText().contains("held back"))
    }

    @Test
    fun allocationPerSecondAndPerTickComeFromTheCounter() {
        var bytes = 0L
        PerfTicks.alloc = { bytes }
        for (i in 0 until 100) {
            now += 100L
            bytes += 5L * 1048576L
            PerfTicks.begin()
            PerfTicks.tick(100L, 66L, ns(10.0), 10.0, 0L)
        }
        val f = PerfTicks.facts()!!
        // the counter read when the first second began (5 MB) and when the last began (500 MB), 10 seconds apart
        assertEquals(49.5, f.allocMbPerSec, 0.01)
        assertEquals(4.95, f.allocMbPerTick, 0.01)
        assertTrue(PerfTicks.verdictText().contains("Allocation: 49.5 MB per second"))
    }

    @Test
    fun withoutACounterAllocationIsSaidToBeUnmeasured() {
        ticks(60, 17L, 15L, 4.0, 4.0)
        val f = PerfTicks.facts()!!
        assertTrue(f.allocMbPerSec < 0.0)
        assertTrue(PerfTicks.verdictText().contains("no allocation counter"))
    }

    @Test
    fun theTimelineHasARowPerSecondAndTheReportBlockHoldsTheVerdict() {
        ticks(200, 50L, 32L, 8.0, 8.0, pushMs = 1.0, objects = 50)
        val t = PerfTicks.timelineText(10)
        assertTrue(t, t.contains("ticks  cost avg"))
        assertTrue(t.lines().size >= 4)
        val block = PerfTicks.reportBlock()
        assertNotNull(block)
        assertTrue(block!!.startsWith("Script ticks (every call of the frame event"))
    }

    @Test
    fun resetEmptiesTheTicksAndSoDoesTheFlightRecorderReset() {
        ticks(50, 17L, 15L, 4.0, 4.0)
        PerfTicks.reset()
        assertEquals(0L, PerfTicks.tickCount())
        ticks(50, 17L, 15L, 4.0, 4.0)
        PerfRecorder.reset()
        assertEquals(0L, PerfTicks.tickCount())
        assertNull(PerfTicks.facts())
    }

    @Test
    fun nothingIsRecordedWhileItIsOff() {
        PerfTicks.on = false
        ticks(50, 17L, 15L, 4.0, 4.0, pushMs = 1.0)
        PerfTicks.on = true
        assertEquals(0L, PerfTicks.tickCount())
    }

    // ---- 12.2.0 beta 81: the ticker's step has a margin going back up, and a higher line on the game screen

    @Test
    fun stepGoesDownOnTheOldLinesInTheKeyboard() {
        assertEquals(15L, PerfTicks.nextStep(15L, 5.0f, false))
        assertEquals(32L, PerfTicks.nextStep(15L, 7.0f, false))
        assertEquals(66L, PerfTicks.nextStep(15L, 15.0f, false))
    }

    @Test
    fun aCostOnTheLineNoLongerFlipsTheStep() {
        // on the slow step a cost of 12 ms (under the 14 ms line, over the 11 ms exit line) stays slow
        assertEquals(66L, PerfTicks.nextStep(66L, 12.0f, false))
        // under the exit line it goes back to 32 ms
        assertEquals(32L, PerfTicks.nextStep(66L, 10.0f, false))
        // a middle step stays while the cost is over 4.5 ms
        assertEquals(32L, PerfTicks.nextStep(32L, 5.0f, false))
        assertEquals(15L, PerfTicks.nextStep(32L, 4.0f, false))
    }

    @Test
    fun theGameScreenKeepsThirtyTicksForACostOfFourteenToTwentyMs() {
        assertEquals(32L, PerfTicks.nextStep(32L, 17.0f, true))
        assertEquals(66L, PerfTicks.nextStep(32L, 26.0f, true))
        assertEquals(66L, PerfTicks.nextStep(66L, 22.0f, true))
        assertEquals(32L, PerfTicks.nextStep(66L, 15.0f, true))
    }

    @Test
    fun costByStepIsRecorded() {
        ticks(40, 17L, 66L, 12.0, 12.0)
        val c = PerfTicks.stepCosts()
        assertTrue(c[0] > 0.0)
        assertEquals(-1.0, c[1], 0.0001)
    }
}
