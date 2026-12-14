package com.expressive.keyboard

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 12.2.0 beta 24, PocketLight MCP: two AIs on one project. File versions (if_version) and locks (lock_file), with a fake writer and a fake clock. */
class McpFileLocksTest {
    private class FakeWriter(var text: String?) : StudioWriter {
        override fun allowed() = true
        override fun stored(project: String): String? = if (project == "my.t") text else null
        override fun save(project: String, old: String, new: String) { text = new }
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }

    private var now = 1_000_000L

    @Before fun setUp() { McpFileLocks.clear(); now = 1_000_000L; McpFileLocks.clock = { now } }
    @After fun tearDown() { McpFileLocks.clear(); McpFileLocks.clock = { System.currentTimeMillis() } }

    private fun writer() = FakeWriter(PluginPackage.newPlugin("my.t", "T", true))
    private fun call(w: FakeWriter, name: String, args: String): String = mcpWriteTools(FakeCommands(), w).first { it.name == name }.run(JSONObject(args))
    private fun codeOf(block: () -> Unit): String? = try { block(); null } catch (e: McpError) { e.code }
    private fun versionOf(answer: String) = Regex("Version ([0-9a-f]{8})\\.").find(answer)!!.groupValues[1]
    private fun write(w: FakeWriter, text: String, extra: String = "") =
        call(w, "write_file", """{"project":"my.t","path":"extra.lua","text":${JSONObject.quote(text)}$extra}""")

    @Test fun theVersionChangesWithTheTextAndHasEightHexDigits() {
        val a = McpFileLocks.version("one")
        assertTrue(a.matches(Regex("[0-9a-f]{8}")))
        assertEquals(a, McpFileLocks.version("one"))
        assertNotEquals(a, McpFileLocks.version("two"))
    }

    @Test fun aWriteGivesTheNewVersionBack() {
        val w = writer()
        val answer = write(w, "x = 1")
        assertEquals(McpFileLocks.version("x = 1"), versionOf(answer))
    }

    @Test fun aWriteWithAnOldVersionIsRefusedAndChangesNothing() {
        val w = writer()
        val v1 = versionOf(write(w, "x = 1", ",\"agent\":\"claude\""))
        write(w, "x = 2", ",\"agent\":\"mistral\",\"if_version\":\"$v1\"")
        // claude still holds v1, but the file is at x = 2 now
        assertEquals("E_CONFLICT", codeOf { write(w, "x = 3", ",\"agent\":\"claude\",\"if_version\":\"$v1\"") })
        assertEquals("x = 2", PluginPackage.read(w.text!!, "extra.lua"))
    }

    @Test fun aWriteWithTheCurrentVersionWorks() {
        val w = writer()
        val v1 = versionOf(write(w, "x = 1"))
        val v2 = versionOf(write(w, "x = 2", ",\"if_version\":\"$v1\""))
        assertEquals(McpFileLocks.version("x = 2"), v2)
        assertEquals("x = 2", PluginPackage.read(w.text!!, "extra.lua"))
    }

    @Test fun aWriteWithoutAVersionStillWorksAsBefore() {
        val w = writer()
        write(w, "x = 1")
        write(w, "x = 2")
        assertEquals("x = 2", PluginPackage.read(w.text!!, "extra.lua"))
    }

    @Test fun theConflictNamesWhoWroteLast() {
        val w = writer()
        val v1 = versionOf(write(w, "x = 1", ",\"agent\":\"claude\""))
        write(w, "x = 2", ",\"agent\":\"mistral\"")
        val e = try { write(w, "x = 3", ",\"if_version\":\"$v1\""); null } catch (e: McpError) { e }
        assertEquals("E_CONFLICT", e!!.code)
        assertTrue(e.message, e.message!!.contains("mistral"))
    }

    @Test fun aLockStopsTheOtherAiButNotTheHolder() {
        val w = writer()
        write(w, "x = 1")
        call(w, "lock_file", """{"project":"my.t","path":"extra.lua","agent":"mistral"}""")
        assertEquals("E_CONFLICT", codeOf { write(w, "x = 2", ",\"agent\":\"claude\"") })
        assertEquals("E_CONFLICT", codeOf { write(w, "x = 2") })
        assertEquals("E_CONFLICT", codeOf { call(w, "replace_in_file", """{"project":"my.t","path":"extra.lua","old_str":"1","new_str":"2","agent":"claude"}""") })
        write(w, "x = 3", ",\"agent\":\"mistral\"")
        assertEquals("x = 3", PluginPackage.read(w.text!!, "extra.lua"))
    }

    @Test fun aLockIsPerFileAndPerProject() {
        val w = writer()
        write(w, "x = 1")
        call(w, "lock_file", """{"project":"my.t","path":"extra.lua","agent":"mistral"}""")
        call(w, "write_file", """{"project":"my.t","path":"other.lua","text":"y = 1","agent":"claude"}""")
        assertEquals("y = 1", PluginPackage.read(w.text!!, "other.lua"))
    }

    @Test fun aLockEndsByItself() {
        val w = writer()
        write(w, "x = 1")
        call(w, "lock_file", """{"project":"my.t","path":"extra.lua","agent":"mistral","seconds":60}""")
        now += 59_000
        assertEquals("E_CONFLICT", codeOf { write(w, "x = 2", ",\"agent\":\"claude\"") })
        now += 2_000
        write(w, "x = 2", ",\"agent\":\"claude\"")
        assertEquals("x = 2", PluginPackage.read(w.text!!, "extra.lua"))
    }

    @Test fun theSecondsAreKeptInRange() {
        val w = writer()
        val answer = call(w, "lock_file", """{"project":"my.t","path":"extra.lua","agent":"mistral","seconds":999999}""")
        assertTrue(answer, answer.contains("${McpFileLocks.MAX_SECONDS} seconds"))
        val short = call(w, "lock_file", """{"project":"my.t","path":"b.lua","agent":"mistral","seconds":1}""")
        assertTrue(short, short.contains("10 seconds"))
    }

    @Test fun onlyTheHolderUnlocks() {
        val w = writer()
        call(w, "lock_file", """{"project":"my.t","path":"extra.lua","agent":"mistral"}""")
        assertEquals("E_CONFLICT", codeOf { call(w, "unlock_file", """{"project":"my.t","path":"extra.lua","agent":"claude"}""") })
        assertEquals("E_CONFLICT", codeOf { call(w, "lock_file", """{"project":"my.t","path":"extra.lua","agent":"claude"}""") })
        call(w, "unlock_file", """{"project":"my.t","path":"extra.lua","agent":"mistral"}""")
        call(w, "lock_file", """{"project":"my.t","path":"extra.lua","agent":"claude"}""")
    }

    @Test fun theHolderCanLockAgainToChangeTheHold() {
        val w = writer()
        call(w, "lock_file", """{"project":"my.t","path":"extra.lua","agent":"mistral","seconds":30}""")
        call(w, "lock_file", """{"project":"my.t","path":"extra.lua","agent":"mistral","seconds":600}""")
        now += 100_000
        assertEquals("E_CONFLICT", codeOf { write(w, "x = 2", ",\"agent\":\"claude\"") })
    }

    @Test fun lockAndUnlockNeedAnAgentName() {
        val w = writer()
        assertEquals("E_ARGS", codeOf { call(w, "lock_file", """{"project":"my.t","path":"extra.lua"}""") })
        assertEquals("E_ARGS", codeOf { call(w, "unlock_file", """{"project":"my.t","path":"extra.lua"}""") })
    }

    @Test fun unlockingAFileWithNoLockIsHarmless() {
        val w = writer()
        val answer = call(w, "unlock_file", """{"project":"my.t","path":"extra.lua","agent":"claude"}""")
        assertTrue(answer, answer.contains("no lock"))
    }

    @Test fun theSceneToolsRespectLocksToo() {
        val w = writer()
        val scene = JSONObject.quote("{\"format\":\"kb-scene\",\"version\":1,\"models\":{\"box\":\"cube\"},\"objects\":[{\"id\":\"a\",\"model\":\"box\"}]}")
        call(w, "write_file", """{"project":"my.t","path":"scenes/s.json","text":$scene}""")
        call(w, "lock_file", """{"project":"my.t","path":"scenes/s.json","agent":"mistral"}""")
        assertEquals("E_CONFLICT", codeOf { call(w, "edit_object", """{"project":"my.t","path":"scenes/s.json","id":"a","pos":[1,2,3],"agent":"claude"}""") })
        call(w, "edit_object", """{"project":"my.t","path":"scenes/s.json","id":"a","pos":[1,2,3],"agent":"mistral"}""")
        call(w, "add_object", """{"project":"my.t","path":"scenes/s.json","object":{"id":"b","model":"box"},"agent":"mistral"}""")
    }

    @Test fun fileLocksListsLocksAndLastChanges() {
        val w = writer()
        write(w, "x = 1", ",\"agent\":\"claude\"")
        call(w, "lock_file", """{"project":"my.t","path":"extra.lua","agent":"mistral"}""")
        val all = call(w, "file_locks", """{"project":"my.t"}""")
        assertTrue(all, all.contains("extra.lua: mistral"))
        assertTrue(all, all.contains("claude"))
        assertTrue(all, all.contains(McpFileLocks.version("x = 1")))
        val none = call(w, "file_locks", """{"project":"my.t","path":"nothing.lua"}""")
        assertTrue(none, none.contains("No file is locked"))
        assertTrue(none, none.contains("No file was written"))
    }

}
