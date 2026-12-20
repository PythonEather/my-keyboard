package com.expressive.keyboard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 84: file_outline and the paging of search_files. */
class McpOutlineTest {
    private val tools = McpToolbox(FakeCommands(), McpConsole()).tools

    private fun call(name: String, args: String): String = tools.first { it.name == name }.run(JSONObject(args))

    @Test fun theOutlineToolIsListedAndReadOnly() {
        val t = tools.first { it.name == "file_outline" }
        assertTrue(t.readOnly)
        assertTrue(t.doc.isNotBlank())
    }

    @Test fun theOutlineHeaderGivesTheLinesAndTheEntries() {
        val text = call("file_outline", """{"project":"my.game"}""")
        assertTrue(text, text.startsWith("# file_outline my.game main.lua: 10 lines, 0 entries"))
    }

    @Test fun searchFilesPagesWithAnOffset() {
        val all = call("search_files", """{"project":"my.game","query":"line","max_results":3}""")
        assertTrue(all, all.contains("10 matches") && all.contains("send offset 3"))
        val next = call("search_files", """{"project":"my.game","query":"line","max_results":3,"offset":3}""")
        assertTrue(next, next.contains("from offset 3"))
        assertTrue(next, next.contains("main.lua:4:") && !next.contains("main.lua:3:"))
    }

    @Test fun anOffsetPastTheEndShowsNothingButStillCounts() {
        val text = call("search_files", """{"project":"my.game","query":"line","offset":50}""")
        assertTrue(text, text.contains("10 matches"))
        assertEquals(1, text.trim().lines().size)
    }
}
