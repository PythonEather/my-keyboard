package com.expressive.keyboard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 76: the MCP tools read_saves and path_kit. */
class McpSavesTest {
    private val raw = mapOf(
        "slot.run1" to """{"v":1,"at":1765000000000,"title":"Level 3","data":{"level":3,"items":["a","b"]}}""",
        "slot.run2" to """{"v":1,"at":1765000100000,"title":"Level 9","data":{"level":9}}""",
        "slot.broken" to "not json",
        "hs.maze" to """[{"score":300,"name":"Bob","at":1765000000000},{"score":200,"name":"","at":1765000000001}]""",
        "hs.lap" to """[{"score":28.5,"name":"Ann","at":1765000000000}]"""
    )

    private val lua = listOf(
        "local grid = kb.path.grid({ width = 32, height = 32 })",
        "local x = 1",
        "local p = grid:find(1, 1, 9, 9)"
    ).joinToString("\n")
    private val stored = JSONObject().put("id", "my.game").put("scriptEngine", "lua").put("script", lua).toString()

    private fun tools() = McpToolbox(object : StudioCommands by FakeCommands() {
        override fun saves(project: String): Map<String, String>? = if (project == "my.game") raw else null
    }, McpConsole(), object : StudioWriter {
        override fun allowed() = false
        override fun stored(project: String): String? = if (project == "my.game") stored else null
        override fun save(project: String, old: String, new: String) {}
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }).tools

    private fun call(name: String, args: JSONObject) = tools().first { it.name == name }.run(args)

    @Test fun listsSlotsNewestFirstAndBoardsWithTheBestScore() {
        val text = call("read_saves", JSONObject().put("project", "my.game"))
        assertTrue(text.startsWith("Slots (3), newest first:"))
        assertTrue(text.indexOf("- run2:") < text.indexOf("- run1:"))
        assertTrue("\"Level 3\"" in text)
        assertTrue("- broken: unreadable (8 bytes)" in text)
        assertTrue("- maze: 2 scores, best 300 (Bob)" in text)
        assertTrue("- lap: 1 score, best 28.5 (Ann)" in text)
        assertTrue("2025-12-" in text)
    }

    @Test fun showsOneSlotsData() {
        val text = call("read_saves", JSONObject().put("project", "my.game").put("slot", "run1"))
        assertTrue(text.startsWith("Slot run1:"))
        assertTrue("\"level\": 3" in text)
        assertTrue("title \"Level 3\"" in text)
        assertEquals("No slot \"zzz\".", call("read_saves", JSONObject().put("project", "my.game").put("slot", "zzz")))
    }

    @Test fun showsOneBoard() {
        val text = call("read_saves", JSONObject().put("project", "my.game").put("board", "maze"))
        assertTrue("1. 300 Bob" in text)
        assertTrue("2. 200," in text)
        assertEquals("No board \"nope\".", call("read_saves", JSONObject().put("project", "my.game").put("board", "nope")))
    }

    @Test fun noDataAndUnknownProject() {
        assertEquals("No saved data.", savesText(emptyMap()))
        try {
            call("read_saves", JSONObject().put("project", "zzz"))
            throw AssertionError("expected an error")
        } catch (e: McpError) {
            assertEquals("E_NOT_FOUND", e.code)
        }
    }

    @Test fun aBigSlotIsCut() {
        val big = JSONObject().put("v", 1).put("at", 1L).put("title", "t").put("data", JSONObject().put("blob", "x".repeat(9000))).toString()
        val text = savedDataText(big)
        assertTrue("more characters" in text)
        assertTrue(text.length < 4300)
    }

    @Test fun readSavesIsReadOnly() {
        assertTrue(tools().first { it.name == "read_saves" }.readOnly)
        assertTrue(tools().first { it.name == "path_kit" }.readOnly)
    }

    @Test fun pathKitExplainsAndShowsProjectLines() {
        val plain = call("path_kit", JSONObject())
        for (word in listOf("kb.path.grid", "grid:find", "graph:find", "maxNodes", "no path", "pathfinding")) assertTrue("missing $word", word in plain)
        assertTrue("Path lines" !in plain)
        val withLines = call("path_kit", JSONObject().put("project", "my.game"))
        assertTrue("1: local grid = kb.path.grid" in withLines)
        assertTrue("3: local p = grid:find(1, 1, 9, 9)" in withLines)
        assertTrue("2: local x = 1" !in withLines)
    }
}
