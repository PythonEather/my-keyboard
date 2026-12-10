package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 66: reading the compilers' syntax messages (the native compiling is checked on the phone). */
class SyntaxCheckTest {
    @Test fun luaMessageGivesLineAndOpenedBlock() {
        val p = SyntaxCheck.parseLua("script:6: 'end' expected (to close 'function' at line 1) near <eof>")
        assertEquals(6, p.line)
        assertEquals(1, p.opened)
        assertTrue(p.message.contains("near the end of the file"))
        assertEquals("line 6: " + p.message, p.toString())
    }

    @Test fun luaMessageWithoutOpenedBlock() {
        val p = SyntaxCheck.parseLua("script:1: unexpected symbol near '='")
        assertEquals(1, p.line)
        assertEquals(0, p.opened)
        assertEquals("unexpected symbol near '='", p.message)
    }

    @Test fun luaMessageWithoutLine() {
        val p = SyntaxCheck.parseLua("not enough memory")
        assertEquals(0, p.line)
        assertEquals("not enough memory", p.message)
        assertEquals("not enough memory", p.toString())
    }

    @Test fun jsMessageGivesLineAndColumn() {
        val p = SyntaxCheck.parseJs("SyntaxError: unexpected token in expression: ';'\n    at script:1:9\n")
        assertEquals(1, p.line)
        assertEquals(9, p.column)
        assertEquals("unexpected token in expression: ';'", p.message)
    }

    @Test fun jsMessageWithoutPosition() {
        val p = SyntaxCheck.parseJs("SyntaxError: invalid regular expression")
        assertEquals(0, p.line)
        assertEquals("invalid regular expression", p.message)
    }

    @Test fun longMessagesAreCut() {
        val p = SyntaxCheck.parseLua("script:2: " + "x".repeat(900))
        assertTrue(p.message.length <= 300)
    }

    @Test fun lineTextAndOffset() {
        val src = "a = 1\n  b = 2  \nc = 3"
        assertEquals("a = 1", SyntaxCheck.lineText(src, 1))
        assertEquals("b = 2", SyntaxCheck.lineText(src, 2))
        assertEquals("c = 3", SyntaxCheck.lineText(src, 3))
        assertEquals("", SyntaxCheck.lineText(src, 4))
        assertEquals("", SyntaxCheck.lineText(src, 0))
        assertEquals(0, SyntaxCheck.offsetOfLine(src, 1))
        assertEquals(6, SyntaxCheck.offsetOfLine(src, 2))
        assertEquals(src.length, SyntaxCheck.offsetOfLine(src, 99))
        assertNull(if (SyntaxCheck.lineText(src, 1).isNotEmpty()) null else "empty")
        assertNotNull(SyntaxCheck.parseJs("SyntaxError: x"))
    }
}
