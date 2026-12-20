package com.expressive.keyboard

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 12.2.0 beta 84: game screenshots (ScreenGrab, game_screenshot), the live view of what an AI does (McpActivity) and save_progress. */
class McpBeta84Test {
    private var now = 0L

    @Before fun setUp() {
        ScreenGrab.reset()
        now = 0L
        ScreenGrab.clock = { now }
        McpFileLocks.clear()
    }

    @After fun tearDown() {
        ScreenGrab.reset()
        ScreenGrab.clock = { System.nanoTime() }
        McpFileLocks.clear()
    }

    // ------------------------------------------------------------------------------------------------ ScreenGrab

    /** 2 x 2 pixels, the bottom row first: red, green; then blue, white. */
    private val twoByTwo = byteArrayOf(-1, 0, 0, -1, 0, -1, 0, -1, 0, 0, -1, -1, -1, -1, -1, -1)

    @Test fun aShotIsDueAtItsSecondAndComesOutRightWayUp() {
        ScreenGrab.arm("p", listOf(1f))
        assertTrue(ScreenGrab.pending())
        assertFalse(ScreenGrab.wantNow("p"))
        now = 1_000_000_000L
        assertTrue(ScreenGrab.wantNow("p"))
        assertFalse(ScreenGrab.wantNow("another.plugin"))
        ScreenGrab.submit(2, 2, twoByTwo)
        val r = ScreenGrab.round()
        assertEquals(1, r.shots.size)
        assertFalse(r.waiting)
        assertFalse(ScreenGrab.pending())
        val s = r.shots[0]
        assertEquals(2, s.w)
        assertEquals(2, s.h)
        assertEquals(0xFF0000FF.toInt(), s.px[0])
        assertEquals(0xFFFFFFFF.toInt(), s.px[1])
        assertEquals(0xFFFF0000.toInt(), s.px[2])
        assertEquals(0xFF00FF00.toInt(), s.px[3])
    }

    @Test fun aBigPictureIsShrunkToTheLongestSide() {
        ScreenGrab.grabNow("")
        ScreenGrab.submit(800, 400, ByteArray(800 * 400 * 4))
        val s = ScreenGrab.round().shots[0]
        assertEquals(400, s.w)
        assertEquals(200, s.h)
    }

    @Test fun grabNowStartsARoundOfItsOwn() {
        ScreenGrab.grabNow("p")
        assertTrue(ScreenGrab.pending())
        assertTrue(ScreenGrab.wantNow("p"))
        assertFalse(ScreenGrab.wantNow("other"))
        ScreenGrab.submit(2, 2, twoByTwo)
        assertEquals(1, ScreenGrab.round().shots.size)
        assertFalse(ScreenGrab.pending())
    }

    @Test fun aRoundThatNeverGetsAFrameEndsWithAProblem() {
        ScreenGrab.arm("p", listOf(1f))
        now = 100_000_000_000L
        assertFalse(ScreenGrab.wantNow("p"))
        val r = ScreenGrab.round()
        assertTrue(r.shots.isEmpty())
        assertNotNull(r.problem)
        assertFalse(r.waiting)
    }

    @Test fun aWrongSizeIsAProblemNotACrash() {
        ScreenGrab.grabNow("p")
        ScreenGrab.submit(4, 4, ByteArray(8))
        val r = ScreenGrab.round()
        assertTrue(r.shots.isEmpty())
        assertNotNull(r.problem)
    }

    @Test fun theSheetPutsTheShotsSideBySide() {
        ScreenGrab.grabNow("p")
        ScreenGrab.submit(2, 2, twoByTwo)
        ScreenGrab.grabNow("p")
        ScreenGrab.submit(2, 2, twoByTwo)
        val shots = ScreenGrab.round().shots
        val sheet = ScreenGrab.sheet(shots)
        assertEquals(4, sheet.second)
        assertEquals(2, sheet.third)
        assertEquals(8, sheet.first.size)
    }

    // ------------------------------------------------------------------------------------------------ game_screenshot

    private val shotTool = mcpScreenTools().first { it.name == "game_screenshot" }

    @Test fun theScreenshotToolIsReadOnlyAndDocumented() {
        assertTrue(shotTool.readOnly)
        assertTrue(shotTool.doc.isNotBlank())
        assertTrue(shotTool.description.isNotBlank())
    }

    @Test fun withNoShotsItSaysHowToTakeOne() {
        val text = shotTool.run(JSONObject("{}"))
        assertTrue(text, text.contains("No screenshot has been taken"))
        assertTrue(text, text.contains("capture"))
    }

    @Test fun withAShotItAnswersWithAPicture() {
        ScreenGrab.grabNow("p")
        ScreenGrab.submit(2, 2, twoByTwo)
        val text = shotTool.run(JSONObject("{}"))
        assertTrue(text, text.startsWith("1 screenshot(s) of the game screen"))
        assertTrue(text, text.contains("[[image:image/png;base64,"))
    }

    @Test fun waitSecondsMustBeInRange() {
        val code = try { shotTool.run(JSONObject("""{"wait_seconds":99}""")); null } catch (e: McpError) { e.code }
        assertEquals("E_ARGS", code)
    }

    // ------------------------------------------------------------------------------------------------ McpActivity

    private fun line(at: Long, what: String, ok: Boolean, input: String, change: Boolean, code: String? = null) =
        McpLine(at, "call", what, ok, 40L, input, "out", code, null, change)

    @Test fun aCallBecomesOneReadableLine() {
        val l = line(1000L, "write_file", true, """{"project":"my.game","path":"main.lua"}""", true)
        assertEquals("EDIT  write_file  main.lua  [my.game]  40 ms", McpActivity.describe(l))
        val r = line(1000L, "read_file", true, """{"project":"my.game","path":"models\/tank.mesh.json"}""", false)
        assertEquals("READ  read_file  models/tank.mesh.json  [my.game]  40 ms", McpActivity.describe(r))
        val f = line(1000L, "write_file", false, """{"project":"my.game","path":"main.lua"}""", true, "E_ARGS")
        assertTrue(McpActivity.describe(f).startsWith("FAIL  write_file"))
        assertTrue(McpActivity.describe(f).endsWith("E_ARGS"))
    }

    @Test fun theFeedIsNewestFirstAndCanLeaveOutTheReads() {
        val lines = listOf(
            line(1000L, "write_file", true, """{"project":"a"}""", true),
            line(2000L, "read_file", true, """{"project":"a"}""", false),
            line(3000L, "mesh_edit", true, """{"project":"a"}""", true)
        )
        assertEquals(listOf("mesh_edit", "read_file", "write_file"), McpActivity.feed(lines, 10, false).map { it.what })
        assertEquals(listOf("mesh_edit", "write_file"), McpActivity.feed(lines, 10, true).map { it.what })
        assertEquals(1, McpActivity.feed(lines, 1, false).size)
    }

    @Test fun theStudioNamesTheLatestChangeOfItsProject() {
        val lines = listOf(
            line(1000L, "write_file", true, """{"project":"my.game","path":"main.lua"}""", true),
            line(2000L, "write_file", true, """{"project":"other","path":"x.lua"}""", true)
        )
        assertEquals("AI: write_file main.lua", McpActivity.latestChange(lines, "my.game", 5000L))
        assertNull(McpActivity.latestChange(lines, "my.game", 100_000L))
        assertNull(McpActivity.latestChange(lines, "nobody", 5000L))
        assertEquals(3L, McpActivity.secondsSinceLastCall(lines, 5000L))
        assertNull(McpActivity.secondsSinceLastCall(emptyList(), 5000L))
    }

    // ------------------------------------------------------------------------------------------------ save_progress

    private class FakeWriter(var text: String?) : StudioWriter {
        override fun allowed() = true
        override fun stored(project: String): String? = if (project == "my.t") text else null
        override fun save(project: String, old: String, new: String) { text = new }
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }

    private fun save(w: FakeWriter, args: String): String = mcpWriteTools(FakeCommands(), w).first { it.name == "save_progress" }.run(JSONObject(args))

    @Test fun saveProgressWritesTheNotesAndKeepsTheOldOnesInTheHistory() {
        val w = FakeWriter(PluginPackage.newPlugin("my.t", "T", true))
        val first = save(w, """{"project":"my.t","text":"goal: a tank"}""")
        assertTrue(first, first.contains("Saved notes/progress.md.txt"))
        assertEquals("goal: a tank\n", PluginPackage.read(w.text!!, "notes/progress.md.txt"))
        val second = save(w, """{"project":"my.t","text":"goal: a tank, tracks done"}""")
        assertTrue(second, second.contains("notes/progress_history.md.txt"))
        assertEquals("goal: a tank, tracks done\n", PluginPackage.read(w.text!!, "notes/progress.md.txt"))
        val history = PluginPackage.read(w.text!!, "notes/progress_history.md.txt")!!
        assertTrue(history, history.contains("## Replaced") && history.contains("goal: a tank"))
    }

    @Test fun saveProgressCanAppendADatedEntry() {
        val w = FakeWriter(PluginPackage.newPlugin("my.t", "T", true))
        save(w, """{"project":"my.t","text":"first"}""")
        save(w, """{"project":"my.t","text":"second","mode":"append"}""")
        val notes = PluginPackage.read(w.text!!, "notes/progress.md.txt")!!
        assertTrue(notes, notes.startsWith("first\n"))
        assertTrue(notes, notes.contains("## ") && notes.trimEnd().endsWith("second"))
    }

    @Test fun saveProgressNeedsTextAndAKnownMode() {
        val w = FakeWriter(PluginPackage.newPlugin("my.t", "T", true))
        val none = try { save(w, """{"project":"my.t"}"""); null } catch (e: McpError) { e.code }
        assertEquals("E_ARGS", none)
        val badMode = try { save(w, """{"project":"my.t","text":"x","mode":"merge"}"""); null } catch (e: McpError) { e.code }
        assertEquals("E_ARGS", badMode)
    }

    @Test fun saveProgressIsOpenToTeamSlotsAndNotReadOnly() {
        val t = mcpWriteTools(FakeCommands(), FakeWriter(null)).first { it.name == "save_progress" }
        assertFalse(t.readOnly)
        assertEquals(McpTeam.OPEN, McpTeam.kind(t))
    }
}
