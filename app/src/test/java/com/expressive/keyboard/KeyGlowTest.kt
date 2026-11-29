package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Key glow rules: which keys glow and how bright each ring is. */
class KeyGlowTest {
    @Test fun modeFallsBackToAction() {
        assertEquals("ACTION", KeyGlow.mode(null))
        assertEquals("ACTION", KeyGlow.mode("nonsense"))
        assertEquals("ENTER", KeyGlow.mode("ENTER"))
        assertEquals("ALL", KeyGlow.mode("ALL"))
    }

    @Test fun keysByMode() {
        assertTrue(KeyGlow.applies("ACTION", KeyType.ENTER))
        assertTrue(KeyGlow.applies("ACTION", KeyType.BACKSPACE))
        assertTrue(KeyGlow.applies("ACTION", KeyType.MODE_SYMBOLS))
        assertFalse(KeyGlow.applies("ACTION", KeyType.CHARACTER))
        assertTrue(KeyGlow.applies("ENTER", KeyType.ENTER))
        assertFalse(KeyGlow.applies("ENTER", KeyType.BACKSPACE))
        assertTrue(KeyGlow.applies("ALL", KeyType.CHARACTER))
        assertFalse(KeyGlow.applies("ALL", KeyType.SPACER))
    }

    @Test fun ringsFadeInward() {
        var last = Float.MAX_VALUE
        for (i in 0 until KeyGlow.RINGS) {
            val a = KeyGlow.ringAlpha(i, 1f)
            assertTrue(a in 0f..1f)
            assertTrue(a < last)
            last = a
        }
        assertEquals(0f, KeyGlow.ringAlpha(KeyGlow.RINGS, 1f), 0f)
        assertEquals(0f, KeyGlow.ringAlpha(-1, 1f), 0f)
        assertEquals(0f, KeyGlow.ringAlpha(0, 0f), 0f)
        assertEquals(1f, KeyGlow.ringAlpha(0, 5f), 0f)   // strength is capped
    }
}
