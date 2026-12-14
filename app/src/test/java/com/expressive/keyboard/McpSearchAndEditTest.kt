package com.expressive.keyboard

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 12.2.0 beta 29, PocketLight MCP: the tools an AI needs to work on big files. search_files finds text without paging a whole script,
 * read_file reads by character (a map saved as one line), write_file takes a big file in pieces, replace_in_file takes several edits in one save.
 */
class McpSearchAndEditTest {
    private class FakeWriter(var text: String?) : StudioWriter {
        override fun allowed() = true
        override fun stored(project: String): String? = if (project == "my.t") text else null
        override fun save(project: String, old: String, new: String) { text = new }
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }

    @Before fun setUp() { McpFileLocks.clear() }
    @After fun tearDown() { McpFileLocks.clear() }

    private val fake = FakeCommands()
    private fun read(name: String, args: String): String = McpToolbox(fake, McpConsole()).find(name)!!.run(JSONObject(args))
    private fun codeOf(block: () -> Unit): String? = try { block(); null } catch (e: McpError) { e.code }
    private fun writer() = FakeWriter(PluginPackage.newPlugin("my.t", "T", true))
    private fun call(w: FakeWriter, name: String, args: String): String = mcpWriteTools(FakeCommands(), w).first { it.name == name }.run(JSONObject(args))
    private fun write(w: FakeWriter, path: String, text: String, extra: String = ""): String =
        call(w, "write_file", """{"project":"my.t","path":"$path","text":${JSONObject.quote(text)}$extra}""")

    // ---------------------------------------------------------------- search_files

    @Test fun searchFindsALineWithItsNumber() {
        val answer = read("search_files", """{"project":"my.game","query":"line 7"}""")
        assertTrue(answer, answer.startsWith("# search_files in my.game: 1 matches in 1 files"))
        assertTrue(answer, answer.contains("main.lua:7: line 7"))
    }

    @Test fun searchIgnoresCaseUnlessToldNotTo() {
        assertTrue(read("search_files", """{"project":"my.game","query":"LINE 7"}""").contains("main.lua:7: line 7"))
        assertTrue(read("search_files", """{"project":"my.game","query":"LINE 7","ignore_case":false}""").startsWith("# search_files in my.game: 0 matches"))
    }

    @Test fun searchSkipsBinaryFilesAndKeepsToThePrefix() {
        val answer = read("search_files", """{"project":"my.game","query":"format","prefix":"scenes/"}""")
        assertTrue(answer, answer.contains("scenes/house.json:1:"))
        assertTrue(answer, !answer.contains("main.lua"))
    }

    @Test fun searchShowsContextLinesAndCutsTheList() {
        val ctx = read("search_files", """{"project":"my.game","query":"line 5","context":1}""")
        assertTrue(ctx, ctx.contains("main.lua-4- line 4") && ctx.contains("main.lua:5: line 5") && ctx.contains("main.lua-6- line 6"))
        val cut = read("search_files", """{"project":"my.game","query":"line","max_results":3}""")
        assertTrue(cut, cut.startsWith("# search_files in my.game: 10 matches in 1 files, showing the first 3"))
        assertEquals(3, cut.lines().count { it.startsWith("main.lua:") })
    }

    @Test fun searchWithARegexAndABadRegex() {
        assertTrue(read("search_files", """{"project":"my.game","query":"line [12]$","regex":true}""").startsWith("# search_files in my.game: 2 matches"))
        assertEquals("E_ARGS", codeOf { read("search_files", """{"project":"my.game","query":"(","regex":true}""") })
    }

    @Test fun searchNeedsAQueryAndARealProject() {
        assertEquals("E_ARGS", codeOf { read("search_files", """{"project":"my.game"}""") })
        assertEquals("E_NOT_FOUND", codeOf { read("search_files", """{"project":"nope","query":"x"}""") })
    }

    // ---------------------------------------------------------------- read_file by character

    @Test fun readByCharacterGivesTheSliceAndTheLength() {
        val answer = read("read_file", """{"project":"my.game","path":"main.lua","from_char":5,"max_chars":4}""")
        val n = fake.mainText.length
        assertTrue(answer, answer.startsWith("# main.lua chars 5-9 of $n version ${McpFileLocks.version(fake.mainText)}\n"))
        assertTrue(answer, answer.endsWith("\n" + fake.mainText.substring(5, 9)))
    }

    @Test fun readByCharacterPastTheEndIsRefusedAndLineModeStillWorks() {
        assertEquals("E_ARGS", codeOf { read("read_file", """{"project":"my.game","path":"main.lua","from_char":99999}""") })
        assertTrue(read("read_file", """{"project":"my.game","path":"main.lua","from_line":2,"max_lines":1}""").contains("lines 2-2 of 10"))
    }

    // ---------------------------------------------------------------- write_file in pieces

    @Test fun aBigJsonFileGoesInThreePiecesAndIsCheckedAtTheEnd() {
        val w = writer()
        assertEquals("E_ARGS", codeOf { write(w, "maps/big.json", "{\"a\":") })
        val first = write(w, "maps/big.json", "{\"a\":", ",\"partial\":true")
        assertTrue(first, first.contains("Not checked yet"))
        write(w, "maps/big.json", "[1,2],\"b\":", ",\"append\":true,\"partial\":true")
        val last = write(w, "maps/big.json", "3}", ",\"append\":true")
        assertTrue(last, last.contains("The file now has 17 characters."))
        assertEquals("{\"a\":[1,2],\"b\":3}", PluginPackage.read(w.text!!, "maps/big.json"))
    }

    @Test fun theLastPieceIsCheckedAndAPartialPluginJsonIsRefused() {
        val w = writer()
        write(w, "maps/bad.json", "{\"a\":", ",\"partial\":true")
        assertEquals("E_ARGS", codeOf { write(w, "maps/bad.json", "oops", ",\"append\":true") })
        assertEquals("{\"a\":", PluginPackage.read(w.text!!, "maps/bad.json"))
        assertEquals("E_ARGS", codeOf { write(w, "plugin.json", "{}", ",\"partial\":true") })
    }

    @Test fun appendCreatesTheFileWhenItIsNotThereYet() {
        val w = writer()
        write(w, "notes/a.txt", "one", ",\"append\":true")
        write(w, "notes/a.txt", " two", ",\"append\":true")
        assertEquals("one two", PluginPackage.read(w.text!!, "notes/a.txt"))
    }

    // ---------------------------------------------------------------- replace_in_file with several edits

    @Test fun severalEditsAreAppliedInOrderInOneSave() {
        val w = writer()
        write(w, "extra.lua", "a = 1\nb = 2\nc = 3")
        val answer = call(w, "replace_in_file", """{"project":"my.t","path":"extra.lua","edits":[{"old_str":"a = 1","new_str":"a = 10"},{"old_str":"a = 10\nb = 2","new_str":"a = 10\nb = 20"}]}""")
        assertTrue(answer, answer.startsWith("Saved extra.lua"))
        assertEquals("a = 10\nb = 20\nc = 3", PluginPackage.read(w.text!!, "extra.lua"))
    }

    @Test fun ifOneEditFailsNothingIsSaved() {
        val w = writer()
        write(w, "extra.lua", "a = 1\nb = 2")
        assertEquals("E_ARGS", codeOf { call(w, "replace_in_file", """{"project":"my.t","path":"extra.lua","edits":[{"old_str":"a = 1","new_str":"a = 9"},{"old_str":"zzz","new_str":"y"}]}""") })
        assertEquals("a = 1\nb = 2", PluginPackage.read(w.text!!, "extra.lua"))
    }

    @Test fun editsAsAJsonStringAreAcceptedAndASingleEditStillWorks() {
        val w = writer()
        write(w, "extra.lua", "a = 1\nb = 2")
        val asText = JSONObject.quote("[{\"old_str\":\"b = 2\",\"new_str\":\"b = 3\"}]")
        call(w, "replace_in_file", """{"project":"my.t","path":"extra.lua","edits":$asText}""")
        assertEquals("a = 1\nb = 3", PluginPackage.read(w.text!!, "extra.lua"))
        call(w, "replace_in_file", """{"project":"my.t","path":"extra.lua","old_str":"a = 1","new_str":"a = 5"}""")
        assertEquals("a = 5\nb = 3", PluginPackage.read(w.text!!, "extra.lua"))
        assertEquals("E_ARGS", codeOf { call(w, "replace_in_file", """{"project":"my.t","path":"extra.lua","edits":[]}""") })
    }
}
