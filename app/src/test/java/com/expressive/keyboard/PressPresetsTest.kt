package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** beta 67: the built-in press animations. The themes pick the first four and the last one by place, so the order must stay. */
class PressPresetsTest {
    @Test
    fun themesStillFindTheirPresetsByPlace() {
        val ids = Anims.presets.map { it.id }
        assertEquals(listOf("scale", "jelly", "bounce", "sink"), ids.take(4))
        assertEquals("none", ids.last())
    }

    @Test
    fun idsAreUniqueAndTheNewOnesAreThere() {
        val ids = Anims.presets.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.containsAll(listOf("silk", "rubber", "float")))
    }

    @Test
    fun everySpringStaysInsideTheLimitsOfACustomAnimation() {
        for (a in Anims.presets) {
            assertTrue(a.id, a.damping in 0.15f..1f)
            assertTrue(a.id, a.stiffness in 100f..3000f)
        }
    }
}
