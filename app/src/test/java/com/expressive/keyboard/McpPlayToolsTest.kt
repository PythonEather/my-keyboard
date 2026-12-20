package com.expressive.keyboard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 78: play_project and stop_project. A fake Studio and a fake clock stand in for the phone. */
class McpPlayToolsTest {
    private class FakePlayer : StudioPlayer {
        class Timer(val at: Long, val run: () -> Unit) { var cancelled = false }

        var open: String? = "my.game"
        var visible = true
        var session = 0
        var now = 1000L
        var stops = 0
        var plays = 0
        private var next = 1
        val logs = ArrayList<String>()
        val timers = ArrayList<Timer>()
        var lastDelay = -1L

        var background = false
        var headlessPlays = 0

        override fun backgroundOn() = background
        override fun playHeadless(project: String): Int { headlessPlays++; session = next++; return session }
        override fun openProject() = open
        override fun sceneVisible() = visible
        override fun session() = session
        override fun play(): Int { plays++; session = next++; return session }
        override fun stop() { stops++; session = 0 }
        override fun later(ms: Long, r: () -> Unit): () -> Unit {
            lastDelay = ms
            val t = Timer(now + ms, r)
            timers.add(t)
            return { t.cancelled = true }
        }
        override fun log(project: String, text: String) { logs.add("$project: $text") }
        override fun nowMs() = now

        fun advance(ms: Long) {
            now += ms
            for (t in timers.toList()) if (!t.cancelled && t.at <= now) { t.cancelled = true; t.run() }
        }
    }

    private class Writer(var on: Boolean = true) : StudioWriter {
        override fun allowed() = on
        override fun stored(project: String): String? = null
        override fun save(project: String, old: String, new: String) {}
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }

    private val studio = FakePlayer()
    private val writer = Writer()
    private val play = McpPlay(studio)
    private val tools = mcpPlayTools(writer, play)
    private val playTool = tools.first { it.name == "play_project" }
    private val stopTool = tools.first { it.name == "stop_project" }

    private fun args(project: String = "my.game", seconds: Any? = null) =
        JSONObject().put("project", project).also { if (seconds != null) it.put("seconds", seconds) }

    private fun code(block: () -> Unit): String {
        try { block() } catch (e: McpError) { return e.code }
        throw AssertionError("expected an McpError")
    }

    @Test fun withTheBackgroundSwitchOnAProjectPlaysWithNoStudio() {
        studio.open = null
        studio.background = true
        val text = playTool.run(args())
        assertTrue(text, text.contains("in the background"))
        assertEquals(1, studio.headlessPlays)
        assertEquals(0, studio.plays)
        stopTool.run(args())
        assertEquals(1, studio.stops)
    }

    @Test fun withTheBackgroundSwitchOffTheStudioIsStillNeeded() {
        studio.open = null
        assertEquals("E_NOT_OPEN", code { playTool.run(args()) })
        assertEquals(0, studio.headlessPlays)
    }

    @Test fun bothToolsAreListedWithDocsInTheToolbox() {
        val names = McpToolbox(FakeCommands(), McpConsole(), writer, play).tools.map { it.name }
        assertTrue("play_project" in names)
        assertTrue("stop_project" in names)
        for (t in tools) {
            assertFalse("${t.name} changes the run, it is not read-only", t.readOnly)
            assertTrue(t.doc.isNotBlank())
            assertTrue(t.description.isNotBlank())
        }
    }

    @Test fun playNeedsTheWriteSwitchAndDoesNothingWithoutIt() {
        writer.on = false
        assertEquals("E_WRITE_OFF", code { playTool.run(args()) })
        assertEquals(0, studio.plays)
    }

    @Test fun playNeedsTheStudioOpenOnThatProjectAndTheSceneTab() {
        studio.open = null
        assertEquals("E_NOT_OPEN", code { playTool.run(args()) })
        studio.open = "other"
        assertEquals("E_NOT_OPEN", code { playTool.run(args()) })
        studio.open = "my.game"
        studio.visible = false
        assertEquals("E_NOT_OPEN", code { playTool.run(args()) })
        assertEquals(0, studio.plays)
    }

    @Test fun theRunStopsByItselfAtTheLimitAndLogsIt() {
        val text = playTool.run(args(seconds = 20))
        assertTrue("Playing my.game for up to 20 s" in text)
        assertEquals(20_000L, studio.lastDelay)
        assertEquals(1, studio.plays)
        assertEquals("my.game", play.playing())
        studio.advance(19_000)
        assertEquals(0, studio.stops)
        studio.advance(1_500)
        assertEquals(1, studio.stops)
        assertNull(play.playing())
        assertEquals("my.game: mcp: play requested (20 s limit)", studio.logs[0])
        assertTrue(studio.logs[1].startsWith("my.game: mcp: play started"))
        assertTrue(studio.logs[2].startsWith("my.game: mcp: play stopped (the 20 s limit) after 20.5 s"))
    }

    @Test fun secondsDefaultToThirtyAndNeverGoOverThirty() {
        playTool.run(args())
        assertEquals(30_000L, studio.lastDelay)
        studio.advance(31_000)
        for (bad in listOf<Any>(0, 31, 100, -5, 1.5, "ten", true)) assertEquals("E_ARGS for $bad", "E_ARGS", code { playTool.run(args(seconds = bad)) })
        assertEquals("a bad number starts nothing", 1, studio.plays)
        assertEquals("E_ARGS", code { playTool.run(JSONObject()) })
        assertEquals("E_ARGS", code { playTool.run(JSONObject().put("project", "  ")) })
        playTool.run(args(seconds = 1))
        assertEquals(1_000L, studio.lastDelay)
    }

    @Test fun stopProjectEndsTheRunEarlyAndCancelsTheTimer() {
        playTool.run(args())
        studio.advance(4_000)
        val text = stopTool.run(JSONObject())
        assertTrue(text.startsWith("Stopped my.game after 4.0 s"))
        assertEquals(1, studio.stops)
        assertTrue(studio.timers.all { it.cancelled })
        studio.advance(60_000)
        assertEquals("the timer must not press Stop a second time", 1, studio.stops)
        assertTrue(studio.logs.last().contains("mcp: play stopped (stop_project) after 4.0 s"))
    }

    @Test fun stopWithNothingPlayingSaysSo() {
        assertEquals("Nothing is playing.", stopTool.run(JSONObject()))
        assertEquals(0, studio.stops)
    }

    @Test fun stopWorksAfterTheWriteSwitchWasTurnedOff() {
        playTool.run(args())
        writer.on = false
        assertTrue(stopTool.run(JSONObject()).startsWith("Stopped my.game"))
        assertEquals(1, studio.stops)
    }

    @Test fun aSecondPlayWhileOneRunsIsBusy() {
        playTool.run(args(seconds = 10))
        studio.advance(3_000)
        assertEquals("E_BUSY", code { playTool.run(args()) })
        assertEquals(1, studio.plays)
    }

    @Test fun aSessionTheUserStartedIsNeverEnded() {
        studio.session = 7
        assertEquals("E_BUSY", code { playTool.run(args()) })
        assertTrue(stopTool.run(JSONObject()).contains("leaves it alone"))
        assertEquals(7, studio.session)
        assertEquals(0, studio.stops)
        assertEquals(0, studio.plays)
    }

    @Test fun theTimeLimitDoesNotTouchANewSessionTheUserStartedLater() {
        playTool.run(args(seconds = 10))
        studio.advance(2_000)
        // the user presses Stop and then Play again in the Studio
        studio.session = 0
        studio.session = 9
        studio.advance(20_000)
        assertEquals("the user's own session keeps running", 9, studio.session)
        assertEquals(0, studio.stops)
        assertNull(play.playing())
        assertTrue(studio.logs.last().contains("the session had already ended"))
    }

    @Test fun aRunTheUserStoppedInTheStudioIsNotedAndForgotten() {
        playTool.run(args())
        studio.advance(5_000)
        studio.session = 0
        assertNull(play.playing())
        assertTrue(studio.logs.last().contains("mcp: play ended after 5.0 s (stopped in the Studio)"))
        playTool.run(args())
        assertEquals(2, studio.plays)
    }

    @Test fun theLimitEndsAnAlreadyEndedSessionWithoutPressingStop() {
        playTool.run(args(seconds = 5))
        // the Studio closed: its session is gone, but nobody called a tool, so the timer finds the run
        studio.session = 0
        studio.advance(6_000)
        assertEquals(0, studio.stops)
        assertNull(play.playing())
    }

    @Test fun turningMcpOffEndsTheRun() {
        playTool.run(args())
        play.shutdown("MCP was switched off")
        assertEquals(1, studio.stops)
        assertTrue(studio.logs.last().contains("mcp: play stopped (MCP was switched off)"))
        play.shutdown("again")
        assertEquals(1, studio.stops)
    }

    @Test fun withoutAStudioThePlayerSaysNothingCanBePlayed() {
        val none = mcpPlayTools(writer, McpPlay(NoStudioPlayer)).first { it.name == "play_project" }
        assertEquals("E_NOT_OPEN", code { none.run(args()) })
        assertNotNull(McpErrors.ALL.firstOrNull { it.first == "E_NOT_OPEN" })
        assertNotNull(McpErrors.ALL.firstOrNull { it.first == "E_BUSY" })
        assertNotNull(McpErrors.ALL.firstOrNull { it.first == "E_WRITE_OFF" })
    }

    // ---------------------------------------------------------------------------------------------- 12.2.0 beta 84: capture

    @Test fun captureTimesMustFitInsideTheRun() {
        val bad = args(seconds = 10).put("capture", org.json.JSONArray("[11]"))
        assertEquals("E_ARGS", code { playTool.run(bad) })
        assertEquals(0, studio.plays)
    }

    @Test fun captureSetsTheScreenshotsOfTheRun() {
        ScreenGrab.reset()
        val text = playTool.run(args(seconds = 10).put("capture", org.json.JSONArray("[1, 3]")))
        assertTrue(text, text.contains("Screenshots are set for second 1.0, 3.0"))
        assertTrue(ScreenGrab.pending())
        ScreenGrab.reset()
    }
}
