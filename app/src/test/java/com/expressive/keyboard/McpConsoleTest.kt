package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 70, PocketLight MCP: the console keeps the newest lines and cuts long fields. */
class McpConsoleTest {
    @Test fun itKeepsOnlyTheNewestLines() {
        val c = McpConsole(max = 3)
        for (i in 1..5) c.info("rpc", "m$i")
        assertEquals(listOf("m3", "m4", "m5"), c.snapshot().map { it.what })
    }

    @Test fun clipCutsLongTextAndFlattensWhitespace() {
        assertEquals("a b c", McpConsole.clip("a\n  b\tc"))
        val long = McpConsole.clip("x".repeat(1000))
        assertEquals(McpConsole.FIELD, long.length)
        assertTrue(long.endsWith("…"))
    }

    @Test fun aProblemLineShowsCodeAndHint() {
        val c = McpConsole()
        c.problem("auth", "token", "E_ARGS", "wrong token", "copy the link again")
        val t = c.text()
        assertTrue(t, t.contains("ERR auth token"))
        assertTrue(t, t.contains("code: E_ARGS"))
        assertTrue(t, t.contains("hint: copy the link again"))
        assertEquals(1, c.errors().size)
    }

    @Test fun clearEmptiesItAndChangesTheRevision() {
        val c = McpConsole()
        c.info("server", "started")
        val r = c.revision
        c.clear()
        assertTrue(c.snapshot().isEmpty())
        assertFalse(r == c.revision)
    }
}
