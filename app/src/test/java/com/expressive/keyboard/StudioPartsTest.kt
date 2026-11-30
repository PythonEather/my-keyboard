package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class StudioPartsTest {
    @Test
    fun partsBeginAfterLineBreaksAndJoinBack() {
        val s = "a\nb\nc\nd\ne\n"
        assertEquals(listOf(0, 4, 8), SourceParts.starts(s, 2))
        assertEquals("a\nb\nX\ne\n", SourceParts.replace(s, 4, 8, "X"))
        assertEquals("a\nb\nc\nd\nZ", SourceParts.replace(s, 8, 10, "Z"))
        assertEquals(listOf(0), SourceParts.starts("", 2))
    }

    @Test
    fun aModelFileMakesAScene() {
        assertNotNull(singleModelScene("hero.glb"))
    }
}
