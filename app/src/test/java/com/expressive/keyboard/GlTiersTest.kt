package com.expressive.keyboard

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class GlTiersTest {
    @Test fun classifyByMemory() {
        assertEquals(QualityTier.LOW, QualityTier.classify(1800, false))
        assertEquals(QualityTier.LOW, QualityTier.classify(6000, true))
        assertEquals(QualityTier.MEDIUM, QualityTier.classify(3000, false))
        assertEquals(QualityTier.HIGH, QualityTier.classify(5800, false))
        assertEquals(QualityTier.HIGH, QualityTier.classify(0, false)) // unknown memory: do not cut quality
    }

    @Test fun tiersAreOrderedAndLimited() {
        assertTrue(QualityTier.LOW.lights < QualityTier.MEDIUM.lights && QualityTier.MEDIUM.lights < QualityTier.HIGH.lights)
        assertEquals(8, QualityTier.HIGH.lights)
        assertNull(QualityTier.LOW.lower())
        assertNull(QualityTier.HIGH.higher())
        assertEquals(QualityTier.MEDIUM, QualityTier.HIGH.lower())
        assertEquals(QualityTier.MEDIUM, QualityTier.byId("medium"))
        assertNull(QualityTier.byId("auto"))
    }

    private fun run(g: TierGovernor, frames: Int, ms: Double, budget: Double, min: Boolean, full: Boolean): List<Int> {
        val out = ArrayList<Int>()
        repeat(frames) { val r = g.frame(ms, budget, min, full); if (r != 0) out += r }
        return out
    }

    @Test fun goesDownOnlyWhenResolutionCannotHelp() {
        val g = TierGovernor()
        assertTrue("resolution can still drop: tier stays", run(g, 2000, 40.0, 33.3, false, false).isEmpty())
        val d = run(g, 400, 40.0, 33.3, true, false)
        assertEquals(listOf(-1), d)
    }

    @Test fun staysWhenFramesAreFine() {
        val g = TierGovernor()
        assertTrue(run(g, 1000, 25.0, 33.3, true, false).isEmpty())
    }

    @Test fun goesUpAfterALongCalmRun() {
        val g = TierGovernor()
        assertTrue(run(g, 1700, 10.0, 33.3, false, true).isEmpty())
        assertEquals(listOf(1), run(g, 200, 10.0, 33.3, false, true))
    }

    @Test fun flipDoublesTheWaitForTheNextStepUp() {
        val g = TierGovernor()
        assertEquals(listOf(1), run(g, 1900, 10.0, 33.3, false, true))
        assertEquals(listOf(-1), run(g, 400, 40.0, 33.3, true, false))   // down soon after the up
        // the wait is now 3600 calm frames: 1900 are not enough
        assertTrue(run(g, 1900, 10.0, 33.3, false, true).isEmpty())
        assertEquals(listOf(1), run(g, 2000, 10.0, 33.3, false, true))
    }

    @Test fun anAutoTierMovesAndAFixedTierDoesNot() {
        GlTier.configure("auto", QualityTier.HIGH)
        assertEquals(QualityTier.MEDIUM, GlTier.move(-1, "test"))
        assertEquals(QualityTier.LOW, GlTier.move(-1, "test"))
        assertNull(GlTier.move(-1, "test"))
        assertEquals(QualityTier.MEDIUM, GlTier.move(1, "test"))
        GlTier.configure("low", QualityTier.HIGH)
        assertEquals(QualityTier.LOW, GlTier.current)
        assertFalse(GlTier.auto)
        assertNull(GlTier.move(1, "test"))
        GlTier.configure("auto", QualityTier.HIGH)
        assertTrue(GlTier.auto)
        assertEquals(QualityTier.HIGH, GlTier.current)
    }

    @Test fun distanceIsCutToTheTier() {
        GlTier.configure("high", QualityTier.HIGH)
        assertEquals(0f, GlTier.distanceFor(0f), 0f)
        assertEquals(500f, GlTier.distanceFor(500f), 0f)
        GlTier.configure("low", QualityTier.HIGH)
        assertEquals(100f, GlTier.distanceFor(0f), 0f)
        assertEquals(100f, GlTier.distanceFor(500f), 0f)
        assertEquals(40f, GlTier.distanceFor(40f), 0f)
        assertTrue(GlTier.line().contains("Low"))
    }
}
