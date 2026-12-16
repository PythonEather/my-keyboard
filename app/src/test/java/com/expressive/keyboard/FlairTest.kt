package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** beta 90: the 30 Flair styles (keyboard opening and panel switching). Pure Kotlin, no Android needed. */
class FlairTest {
    private val old = setOf("SCALE", "SLIDE", "FADE", "IOS", "HYPEROS3", "NONE")

    @Test
    fun thereAreThirtyStyles() = assertEquals(30, Flair.ALL.size)

    @Test
    fun idsAndNamesAreUniqueAndNeverTakeAnOldStyle() {
        assertEquals(30, Flair.ALL.map { it.id }.toSet().size)
        assertEquals(30, Flair.ALL.map { it.name }.toSet().size)
        assertTrue(Flair.IDS.none { it in old })
    }

    @Test
    fun noTwoStylesShareTheSameNumbers() {
        // no reusing: every style has its own start, origin, fade and spring
        assertEquals(30, Flair.ALL.map { it.fingerprint() }.toSet().size)
    }

    @Test
    fun everyStyleComesToRestAtOne() {
        for (s in Flair.ALL) {
            val z = Flair.pose(s, 1f)
            assertEquals(s.id, 1f, z.alpha, 1e-4f)
            assertEquals(s.id, 1f, z.sx, 1e-4f)
            assertEquals(s.id, 1f, z.sy, 1e-4f)
            assertEquals(s.id, 0f, z.tx, 1e-4f)
            assertEquals(s.id, 0f, z.ty, 1e-4f)
            assertEquals(s.id, 0f, z.rx, 1e-4f)
            assertEquals(s.id, 0f, z.ry, 1e-4f)
            assertEquals(s.id, 0f, z.rz, 1e-4f)
        }
    }

    @Test
    fun everyStyleStartsInvisibleAndMovesAway() {
        for (s in Flair.ALL) {
            val z = Flair.pose(s, 0f)
            assertEquals(s.id, 0f, z.alpha, 1e-4f)
            val moved = z.sx != 1f || z.sy != 1f || z.tx != 0f || z.ty != 0f || z.rx != 0f || z.ry != 0f || z.rz != 0f
            assertTrue("${s.id} does not move", moved)
        }
    }

    @Test
    fun sizesNeverReachZeroOrTurnNegative() {
        for (s in Flair.ALL) for (i in 0..12) {
            val z = Flair.pose(s, i / 10f)
            assertTrue(s.id, z.sx > 0f && z.sy > 0f)
            assertTrue(s.id, z.alpha in 0f..1f)
        }
    }

    @Test
    fun aSpringOvershootNeverSwellsAPictureMoreThanFourPercentPastItsSize() {
        // beta 44: Sprout (damping 0.5) reached about 1.14 at the top of its bounce and was cropped by the panel
        for (s in Flair.ALL) for (i in 0..30) {
            val z = Flair.pose(s, 1f + i / 100f)
            assertTrue(s.id, z.sx <= maxOf(Flair.MAX_GROW, 1f + s.dsx) + 1e-4f)
            assertTrue(s.id, z.sy <= maxOf(Flair.MAX_GROW, 1f + s.dsy) + 1e-4f)
        }
    }

    @Test
    fun threeDStylesStayBelowTheEdgeOnView() {
        for (s in Flair.ALL.filter { it.is3d }) {
            assertTrue(s.id, kotlin.math.abs(s.drx) < 90f && kotlin.math.abs(s.dry) < 90f)
        }
    }

    @Test
    fun springsAndFadesAreInRangeOfTheEditor() {
        for (s in Flair.ALL) {
            assertTrue(s.id, s.damping in 0.15f..1f)
            assertTrue(s.id, s.stiffness in 100f..3000f)
            assertTrue(s.id, s.fadeFrom < s.fadeTo && s.fadeTo <= 1f)
            assertTrue(s.id, s.exitMs in 0..1500)
            assertTrue(s.id, s.ox in 0f..1f && s.oy in 0f..1f)
        }
    }

    @Test
    fun presetsAndTheStyleListKnowTheNewStyles() {
        for (s in Flair.ALL) {
            val p = Flair.preset(s.id)
            assertEquals(s.id, p.style)
            assertEquals(s.damping, p.damping, 0f)
            assertTrue(s.id in TransitionAnim.STYLES)
            assertEquals(p.style, TransitionAnim.preset(s.id).style)
            assertEquals(p.style, TransitionAnim.preset(s.id, open = true).style)
        }
        assertTrue(old.all { it in TransitionAnim.STYLES })
        assertFalse(Flair.has("SCALE"))
    }
}
