package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 12.2.0 beta 18: find and replace of the PocketKey editor, and the moving of highlight colours over an edit. */
class PocketKeyToolsTest {
    @Test fun findNextGoesRoundToTheTop() {
        val src = "alpha beta alpha"
        assertEquals(0, PkFind.next(src, "alpha", 0))
        assertEquals(11, PkFind.next(src, "alpha", 1))
        assertEquals(0, PkFind.next(src, "alpha", 12))
    }

    @Test fun findIgnoresCaseAndHandlesNothing() {
        assertEquals(6, PkFind.next("Hello World", "world", 0))
        assertEquals(-1, PkFind.next("Hello", "zzz", 0))
        assertEquals(-1, PkFind.next("Hello", "", 0))
        assertEquals(-1, PkFind.next("", "a", 0))
    }

    @Test fun countsMatchesThatDoNotOverlap() {
        assertEquals(2, PkFind.count("alpha beta alpha", "alpha"))
        assertEquals(1, PkFind.count("aaa", "aa"))
        assertEquals(0, PkFind.count("abc", ""))
    }

    @Test fun replaceAllAndReplaceAt() {
        assertEquals("x = 5; y = 5", PkFind.replaceAll("x = 3; y = 3", "3", "5"))
        assertEquals("same", PkFind.replaceAll("same", "", "x"))
        assertEquals("a-XX-c", PkFind.replaceAt("a-bb-c", 2, 2, "XX"))
    }

    @Test fun anEditAfterATokenKeepsItAndMovesTheNextOnes() {
        val old = "a = 1; b = 2"
        val new = "a = 12; b = 2"
        val e = PkShift.of(old, new)
        assertEquals(4 to 5, PkShift.map(e, 4, 5))
        // "b" was at 7..8 and moves one place to the right
        assertEquals(8 to 9, PkShift.map(e, 7, 8))
    }

    @Test fun anEditInsideATokenDropsItsColour() {
        val old = "x = \"abc\""
        val new = "x = \"abdc\""
        val e = PkShift.of(old, new)
        assertNull(PkShift.map(e, 4, 9))
    }

    @Test fun deletingMovesTheLaterTokensBack() {
        val old = "aa bb cc"
        val new = "aa cc"
        val e = PkShift.of(old, new)
        assertEquals(3 to 5, PkShift.map(e, 6, 8))
        assertEquals(0 to 2, PkShift.map(e, 0, 2))
    }

    @Test fun sameTextChangesNothing() {
        val e = PkShift.of("abc", "abc")
        assertEquals(0 to 3, PkShift.map(e, 0, 3))
    }
}
