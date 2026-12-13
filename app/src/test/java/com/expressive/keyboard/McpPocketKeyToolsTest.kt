package com.expressive.keyboard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 19, PocketKey MCP: the tools that read, write and run PocketKey mods, with a fake phone. */
class McpPocketKeyToolsTest {
    private class FakeMods : PocketKeyMods {
        val scripts = linkedMapOf(
            "rain" to "var n = 1;\nkb.on(\"key\", function (e) { n++; });\nvar color = \"#FF8800\";\n",
            "off.mod" to "// nothing\n"
        )
        val logs = mutableMapOf(
            "rain" to listOf("10:00:00.001 [I] started", "10:00:01.000 [W] slow call", "10:00:02.500 [E] ReferenceError: x is not defined", "10:00:03.000 [I] done"),
            "off.mod" to emptyList<String>()
        )
        val versions = mutableListOf(PocketKeyMods.Version(2000L, 40), PocketKeyMods.Version(1000L, 30))
        val versionTexts = mapOf(2000L to "var two = 2;\n", 1000L to "var one = 1;\n")
        var unsaved = ""
        var needs: List<String> = emptyList()
        val installed = mutableListOf<Pair<String, String>>()
        var restarted = 0

        override fun mods() = listOf(
            PocketKeyMods.Mod("rain", "Rain", true, scripts.getValue("rain").length, listOf("read_text"), versions.size, unsaved.isNotEmpty()),
            PocketKeyMods.Mod("off.mod", "Off mod", false, 11, emptyList(), 0, false)
        )
        override fun source(id: String) = scripts[id]
        override fun editorHasUnsavedChanges(id: String) = id == unsaved
        override fun missingPermissions(id: String, body: String) = needs
        override fun install(id: String, body: String) { installed += id to body; scripts[id] = body }
        override fun restart(id: String) {
            if (id == "off.mod") throw McpError("E_UNAVAILABLE", "The mod \"off.mod\" is switched off.", "Switch it on.")
            restarted++
        }
        override fun log(id: String) = logs[id]
        override fun versions(id: String) = if (id in scripts) versions.toList() else null
        override fun versionText(id: String, time: Long) = if (id in scripts) versionTexts[time] else null
    }

    private class Writer(var on: Boolean = true) : StudioWriter {
        override fun allowed() = on
        override fun stored(project: String): String? = null
        override fun save(project: String, old: String, new: String) {}
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }

    private val host = FakeCommands()
    private val writer = Writer()
    private val mods = FakeMods()
    private val tools = McpPocketKey.tools(host, writer, mods).associateBy { it.name }

    private fun call(name: String, json: String = "{}"): String = tools.getValue(name).run(JSONObject(json))
    private fun code(name: String, json: String = "{}"): String = try { call(name, json); "none" } catch (e: McpError) { e.code }

    @Test fun theToolsAreThereAndOnlyTheWritersChangeSomething() {
        val readers = listOf("list_mods", "read_mod", "mod_log", "mod_versions", "pocketkey_kit")
        val writers = listOf("write_mod", "edit_mod", "restore_mod", "run_mod")
        for (n in readers) assertTrue("$n reads only", tools.getValue(n).readOnly)
        for (n in writers) assertFalse("$n changes something", tools.getValue(n).readOnly)
        assertEquals(readers.size + writers.size, tools.size)
        for (t in tools.values) assertTrue("${t.name} has no doc", t.doc.isNotBlank())
    }

    @Test fun theToolboxCarriesThemWithoutAnotherServer() {
        val box = McpToolbox(host, McpConsole(), writer, McpPlay(NoStudioPlayer), mods)
        for (n in tools.keys) assertTrue("$n is in the toolbox", box.find(n) != null)
        val plain = McpToolbox(host, McpConsole(), writer)
        assertTrue(plain.find("list_mods") != null)
        assertTrue(plain.find("list_mods")!!.run(JSONObject()).contains("no PocketKey mods"))
    }

    @Test fun listShowsEveryModWithItsState() {
        val out = call("list_mods")
        assertTrue(out.startsWith("2 PocketKey mods:"))
        assertTrue(out.contains("rain | Rain | on |"))
        assertTrue(out.contains("permissions: read_text"))
        assertTrue(out.contains("off.mod | Off mod | off |"))
        mods.unsaved = "rain"
        assertTrue(call("list_mods").contains("unsaved draft"))
    }

    @Test fun readGivesTheScriptWithAHeader() {
        val out = call("read_mod", """{"mod":"rain"}""")
        assertTrue(out.startsWith("Mod rain (Rain), on, 3 lines"))
        assertTrue(out.contains("kb.on(\"key\""))
    }

    @Test fun readAPieceWithLineNumbers() {
        mods.scripts["rain"] = "one\ntwo\nthree\nfour\n"
        val out = call("read_mod", """{"mod":"rain","from":2,"to":3,"numbers":true}""")
        assertTrue(out.contains("Lines 2 to 3 follow."))
        assertTrue(out.contains("2: two\n3: three"))
        assertFalse(out.contains("one"))
        assertFalse(out.contains("four"))
        assertEquals("E_ARGS", code("read_mod", """{"mod":"rain","from":3,"to":2}"""))
    }

    @Test fun aScriptThatIsTooBigIsReadInPieces() {
        mods.scripts["rain"] = (1..4000).joinToString("\n") { "var long_variable_name_$it = $it;" }
        assertEquals("E_TOO_BIG", code("read_mod", """{"mod":"rain"}"""))
        assertTrue(call("read_mod", """{"mod":"rain","from":1,"to":20}""").contains("long_variable_name_20"))
    }

    @Test fun anUnknownModGetsAHint() {
        val e = try { call("read_mod", """{"mod":"rai"}"""); null } catch (x: McpError) { x }
        assertEquals("E_NOT_FOUND", e!!.code)
        assertTrue(e.hint.contains("rain"))
        assertEquals("E_ARGS", code("read_mod"))
        assertEquals("E_ARGS", code("read_mod", """{"mod":5}"""))
    }

    @Test fun writeNeedsTheWriteSwitch() {
        writer.on = false
        for (n in listOf("write_mod", "edit_mod", "restore_mod", "run_mod")) assertEquals("$n", "E_WRITE_OFF", code(n, """{"mod":"rain","text":"x","old_str":"a","new_str":"b","version":1000}"""))
        assertTrue(mods.installed.isEmpty())
        assertEquals(0, mods.restarted)
        writer.on = true
    }

    @Test fun writeInstallsTheScript() {
        val out = call("write_mod", """{"mod":"rain","text":"var a = 1;\n"}""")
        assertTrue(out.startsWith("Saved rain (1 lines)"))
        assertEquals(listOf("rain" to "var a = 1;\n"), mods.installed)
        assertFalse(out.contains("Warning"))
    }

    @Test fun aSyntaxErrorIsRefusedAndNothingChanges() {
        host.syntaxProblem = "line 4: unexpected token"
        val e = try { call("write_mod", """{"mod":"rain","text":"var = ;"}"""); null } catch (x: McpError) { x }
        assertEquals("E_ARGS", e!!.code)
        assertTrue(e.message!!.contains("line 4"))
        assertTrue(mods.installed.isEmpty())
        host.syntaxProblem = null
    }

    @Test fun aMissingPermissionIsReportedNotChanged() {
        mods.needs = listOf("clipboard", "read_text")
        val out = call("write_mod", """{"mod":"rain","text":"kb.clipboard();"}""")
        assertTrue(out.contains("Warning"))
        assertTrue(out.contains("clipboard, read_text"))
        assertTrue(out.contains("MCP cannot change permissions"))
    }

    @Test fun aModOpenWithUnsavedChangesIsNeverOverwritten() {
        mods.unsaved = "rain"
        assertEquals("E_BUSY", code("write_mod", """{"mod":"rain","text":"var a = 1;"}"""))
        assertEquals("E_BUSY", code("edit_mod", """{"mod":"rain","old_str":"var n = 1;","new_str":"var n = 2;"}"""))
        assertEquals("E_BUSY", code("restore_mod", """{"mod":"rain","version":1000}"""))
        assertTrue(mods.installed.isEmpty())
        // another mod is not in the way
        assertEquals("none", code("write_mod", """{"mod":"off.mod","text":"var a = 1;"}"""))
    }

    @Test fun anEmptyOrHugeScriptIsRefused() {
        assertEquals("E_ARGS", code("write_mod", """{"mod":"rain","text":"   "}"""))
        assertEquals("E_ARGS", code("write_mod", JSONObject().put("mod", "rain").put("text", "x".repeat(McpPocketKey.MAX_WRITE + 1)).toString()))
        assertTrue(mods.installed.isEmpty())
    }

    @Test fun editChangesOnePieceThatOccursOnce() {
        val out = call("edit_mod", """{"mod":"rain","old_str":"var n = 1;","new_str":"var n = 100;"}""")
        assertTrue(out.startsWith("Edited rain"))
        assertTrue(mods.installed.single().second.startsWith("var n = 100;\nkb.on"))
        assertTrue(mods.installed.single().second.endsWith("var color = \"#FF8800\";\n"))
    }

    @Test fun editNeedsExactlyOneMatch() {
        assertEquals("E_ARGS", code("edit_mod", """{"mod":"rain","old_str":"not in the script","new_str":"x"}"""))
        mods.scripts["rain"] = "a = 1;\na = 1;\n"
        assertEquals("E_ARGS", code("edit_mod", """{"mod":"rain","old_str":"a = 1;","new_str":"a = 2;"}"""))
        assertEquals("E_ARGS", code("edit_mod", """{"mod":"rain","old_str":"","new_str":"a = 2;"}"""))
        assertTrue(mods.installed.isEmpty())
    }

    @Test fun versionsAreListedAndRead() {
        val list = call("mod_versions", """{"mod":"rain"}""")
        assertTrue(list.startsWith("2 versions of rain, newest first"))
        assertTrue(list.contains("2000 | 1970-01-01 00:00:02 UTC | 40 bytes"))
        assertTrue(call("mod_versions", """{"mod":"rain","version":1000}""").contains("var one = 1;"))
        assertEquals("E_NOT_FOUND", code("mod_versions", """{"mod":"rain","version":77}"""))
        assertTrue(call("mod_versions", """{"mod":"off.mod"}""").contains("version"))
    }

    @Test fun restoreInstallsASavedVersion() {
        val out = call("restore_mod", """{"mod":"rain","version":1000}""")
        assertTrue(out.startsWith("Restored version 1000 of rain"))
        assertEquals(listOf("rain" to "var one = 1;\n"), mods.installed)
        assertEquals("E_ARGS", code("restore_mod", """{"mod":"rain"}"""))
        assertEquals("E_NOT_FOUND", code("restore_mod", """{"mod":"rain","version":5}"""))
    }

    @Test fun runRestartsAndAnswersWithTheLog() {
        val out = call("run_mod", """{"mod":"rain","wait_ms":0}""")
        assertEquals(1, mods.restarted)
        assertTrue(out.startsWith("Restarted rain and waited 0 ms."))
        assertTrue(out.contains("4 lines, 1 error, 1 warning"))
        assertTrue(out.contains("ReferenceError"))
        assertEquals("E_UNAVAILABLE", code("run_mod", """{"mod":"off.mod","wait_ms":0}"""))
        assertEquals("E_ARGS", code("run_mod", """{"mod":"rain","wait_ms":99999}"""))
    }

    @Test fun logCanShowOnlyErrorsOrTheNewestLines() {
        assertTrue(call("mod_log", """{"mod":"rain","errors_only":true}""").contains("ReferenceError"))
        assertFalse(call("mod_log", """{"mod":"rain","errors_only":true}""").contains("slow call"))
        val last = call("mod_log", """{"mod":"rain","last":1}""")
        assertTrue(last.contains("Showing the newest 1."))
        assertTrue(last.contains("done"))
        assertFalse(last.contains("started"))
        assertTrue(call("mod_log", """{"mod":"off.mod"}""").startsWith("The log is empty"))
        mods.logs["rain"] = listOf("10:00:00.001 [I] ok")
        assertTrue(call("mod_log", """{"mod":"rain","errors_only":true}""").contains("No errors."))
    }

    @Test fun theKitIsAReferenceAndCanCheckAMod() {
        assertTrue(call("pocketkey_kit").contains("kb.on(event"))
        assertTrue(call("pocketkey_kit").contains("read_text"))
        mods.needs = listOf("clipboard")
        assertTrue(call("pocketkey_kit", """{"mod":"rain"}""").contains("needs the permission clipboard"))
        mods.needs = emptyList()
        assertTrue(call("pocketkey_kit", """{"mod":"rain"}""").contains("does not need a permission"))
        assertEquals("E_NOT_FOUND", code("pocketkey_kit", """{"mod":"nope"}"""))
    }

    @Test fun noModsMeansAFriendlyAnswer() {
        val none = McpPocketKey.tools(host, writer, NoPocketKeyMods).associateBy { it.name }
        assertTrue(none.getValue("list_mods").run(JSONObject()).contains("no PocketKey mods"))
        assertEquals("E_NOT_FOUND", try { none.getValue("read_mod").run(JSONObject("""{"mod":"x"}""")); "none" } catch (e: McpError) { e.code })
    }
}
