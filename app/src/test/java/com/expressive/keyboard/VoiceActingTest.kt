package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** 12.2.0 beta 65, PocketLight Voice Acting: the shared state, the measuring of a take and the four MCP tools. */
class VoiceActingTest {
    private class Writer(var text: String) : StudioWriter {
        override fun allowed() = false
        override fun stored(project: String): String? = if (project == "my.t") text else null
        override fun save(project: String, old: String, new: String) { text = new }
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }

    private fun writer(): Writer = Writer(PluginPackage.newPlugin("my.t", "T", true))

    private fun tone(amplitude: Float, seconds: Float = 0.5f): Sound =
        Sound(FloatArray((44100 * seconds).toInt()) { (amplitude * sin(2.0 * PI * 440.0 * it / 44100.0)).toFloat() }, 44100)

    private fun call(w: StudioWriter, tool: String, vararg args: Pair<String, Any>): String {
        val o = JSONObject()
        for ((k, v) in args) o.put(k, v)
        return McpVoice.tools(w).first { it.name == tool }.run(o)
    }

    private fun code(block: () -> Unit): String? = try { block(); null } catch (e: McpError) { e.code }

    @Before fun fresh() { VoiceDirector.reset() }

    @After fun clean() { VoiceDirector.reset() }

    @Test fun aTakeIsNamedSilentClippingQuietOrGoodFromItsPeak() {
        assertEquals("Silent", VoiceStats.of(Sound(FloatArray(1000), 44100)).level)
        assertEquals("Clipping", VoiceStats.of(Sound(FloatArray(1000) { 1f }, 44100)).level)
        assertEquals("Very quiet", VoiceStats.of(Sound(FloatArray(1000) { 0.01f }, 44100)).level)
        assertEquals("Quiet", VoiceStats.of(Sound(FloatArray(1000) { 0.1f }, 44100)).level)
        assertEquals("Good", VoiceStats.of(Sound(FloatArray(1000) { 0.5f }, 44100)).level)
    }

    @Test fun theLoudnessPictureHasThirtyTwoCharacters() {
        assertEquals(32, VoiceStats.of(tone(0.5f)).shape.length)
    }

    @Test fun aLineWithoutANameGetsOneFromItsText() {
        val w = writer()
        val out = call(w, "voice_line", "project" to "my.t", "text" to "Help", "note" to "Panicked and hopeless.")
        assertTrue(out, out.contains("sounds/voice/help.wav"))
        val l = VoiceDirector.lines("my.t").single()
        assertEquals("help", l.name)
        assertEquals("Panicked and hopeless.", l.note)
        assertEquals(VoiceDirector.Status.WAITING, l.status)
        assertEquals(1, VoiceDirector.open("my.t"))
    }

    @Test fun severalLinesKeepTheirOrderAndShareNoName() {
        val w = writer()
        val lines = JSONArray()
            .put(JSONObject().put("text", "Help"))
            .put(JSONObject().put("text", "Help").put("note", "again"))
            .put(JSONObject().put("text", "Run").put("name", "run_now"))
        call(w, "voice_line", "project" to "my.t", "lines" to lines)
        val names = VoiceDirector.lines("my.t").map { it.name }
        assertEquals(listOf("help", "help_2", "run_now"), names)
        assertEquals("help", VoiceDirector.current("my.t")?.name)
    }

    @Test fun aNameAlreadyInTheProjectIsRefusedUnlessReplaceIsTrue() {
        val w = writer()
        w.text = PluginPackage.putBytes(w.text, "sounds/voice/help.wav", SoundLab.wav(tone(0.5f)))
        assertEquals("E_ARGS", code { call(w, "voice_line", "project" to "my.t", "text" to "Help", "name" to "help") })
        assertTrue(VoiceDirector.lines("my.t").isEmpty())
        call(w, "voice_line", "project" to "my.t", "text" to "Help", "name" to "help", "replace" to true)
        assertEquals(1, VoiceDirector.lines("my.t").size)
    }

    @Test fun badArgumentsAreRefusedAndNothingIsAdded() {
        val w = writer()
        assertEquals("E_NOT_FOUND", code { call(w, "voice_line", "project" to "nope", "text" to "Help") })
        assertEquals("E_ARGS", code { call(w, "voice_line", "project" to "my.t", "text" to "   ") })
        assertEquals("E_ARGS", code { call(w, "voice_line", "project" to "my.t", "text" to "x".repeat(VoiceDirector.MAX_TEXT + 1)) })
        assertEquals("E_ARGS", code { call(w, "voice_line", "project" to "my.t", "text" to "Help", "lines" to JSONArray().put(JSONObject().put("text", "A"))) })
        assertEquals("E_ARGS", code { call(w, "voice_status", "project" to "my.t", "wait_seconds" to 99) })
        assertTrue(VoiceDirector.lines("my.t").isEmpty())
    }

    @Test fun aTakeGoesWaitingThenRecordedThenKept() {
        val w = writer()
        call(w, "voice_line", "project" to "my.t", "text" to "Help", "note" to "Whisper")
        val id = VoiceDirector.current("my.t")!!.id
        val waiting = call(w, "voice_status", "project" to "my.t")
        assertTrue(waiting, waiting.contains("waiting for the user to record it"))

        val drafted = VoiceDirector.drafted(id, tone(0.5f))
        assertNotNull(drafted)
        assertEquals(1, drafted!!.takes)
        val recorded = call(w, "voice_status", "project" to "my.t")
        assertTrue(recorded, recorded.contains("take 1 recorded"))
        assertTrue(recorded, recorded.contains("level Good"))
        assertTrue(recorded, recorded.contains("recorded not kept 1"))

        assertNotNull(VoiceDirector.kept(id))
        val kept = call(w, "voice_status", "project" to "my.t")
        assertTrue(kept, kept.contains("kept as sounds/voice/help.wav"))
        assertNull(VoiceDirector.current("my.t"))
        assertEquals(0, VoiceDirector.open("my.t"))
    }

    @Test fun retakeSendsTheLineBackToWaitingAndCountsTakes() {
        val w = writer()
        call(w, "voice_line", "project" to "my.t", "text" to "Help")
        val id = VoiceDirector.current("my.t")!!.id
        VoiceDirector.drafted(id, tone(0.01f))
        assertEquals("Very quiet", VoiceDirector.line(id)!!.stats!!.level)
        assertNotNull(VoiceDirector.retake(id))
        assertEquals(VoiceDirector.Status.WAITING, VoiceDirector.line(id)!!.status)
        assertNull(VoiceDirector.draft(id))
        VoiceDirector.drafted(id, tone(0.5f))
        assertEquals(2, VoiceDirector.line(id)!!.takes)
    }

    @Test fun feedbackNeedsATakeThatWaitsForReviewAndGoesWhenTheNextTakeIsRecorded() {
        val w = writer()
        call(w, "voice_line", "project" to "my.t", "text" to "Help")
        val id = VoiceDirector.current("my.t")!!.id
        assertEquals("E_NOT_FOUND", code { call(w, "voice_feedback", "project" to "my.t", "text" to "Too quiet") })
        VoiceDirector.drafted(id, tone(0.01f))
        assertEquals("E_ARGS", code { call(w, "voice_feedback", "project" to "my.t", "text" to " ") })
        val out = call(w, "voice_feedback", "project" to "my.t", "text" to "Too quiet, closer to the mic.", "retake" to true)
        assertTrue(out, out.contains("Retake suggested"))
        val l = VoiceDirector.line(id)!!
        assertEquals("Too quiet, closer to the mic.", l.feedback)
        assertTrue(l.retake)
        VoiceDirector.retake(id)
        VoiceDirector.drafted(id, tone(0.5f))
        assertEquals("", VoiceDirector.line(id)!!.feedback)
        assertFalse(VoiceDirector.line(id)!!.retake)
    }

    @Test fun skippedLinesAreFinishedAndFreeTheirName() {
        val w = writer()
        call(w, "voice_line", "project" to "my.t", "text" to "Help")
        val id = VoiceDirector.current("my.t")!!.id
        assertNotNull(VoiceDirector.skip(id))
        assertNull(VoiceDirector.skip(id))
        assertNull(VoiceDirector.current("my.t"))
        call(w, "voice_line", "project" to "my.t", "text" to "Help")
        assertEquals("help", VoiceDirector.current("my.t")!!.name)
    }

    @Test fun clearTakesEveryLineOffButOnlyOfThatProject() {
        val w = writer()
        call(w, "voice_line", "project" to "my.t", "text" to "Help")
        VoiceDirector.add("other", listOf(VoiceDirector.NewLine("Run", "", "run")))
        val out = call(w, "voice_clear", "project" to "my.t")
        assertTrue(out, out.contains("Cleared 1 voice line"))
        assertTrue(VoiceDirector.lines("my.t").isEmpty())
        assertEquals(1, VoiceDirector.lines("other").size)
        assertTrue(call(w, "voice_clear", "project" to "my.t").startsWith("No voice lines"))
    }

    @Test fun statusReturnsAtOnceWhenTheStateCodeIsOld() {
        val w = writer()
        call(w, "voice_line", "project" to "my.t", "text" to "Help")
        val t0 = System.nanoTime()
        val out = call(w, "voice_status", "project" to "my.t", "wait_seconds" to 5, "since" to "not-the-code")
        assertTrue("waited for no reason", (System.nanoTime() - t0) < 2_000_000_000L)
        assertTrue(out, out.contains("state: "))
    }

    @Test fun theStateCodeChangesWhenSomethingHappens() {
        val w = writer()
        call(w, "voice_line", "project" to "my.t", "text" to "Help")
        val before = VoiceDirector.signature("my.t")
        VoiceDirector.drafted(VoiceDirector.current("my.t")!!.id, tone(0.5f))
        assertNotEquals(before, VoiceDirector.signature("my.t"))
    }

    @Test fun theListenersHearEveryChange() {
        var heard = 0
        val l: () -> Unit = { heard++ }
        VoiceDirector.listen(l)
        VoiceDirector.add("my.t", listOf(VoiceDirector.NewLine("Help", "", "help")))
        VoiceDirector.unlisten(l)
        VoiceDirector.clear("my.t")
        assertEquals(1, heard)
    }

    @Test fun noVoiceToolNeedsTheWriteSwitchAndSlotsGetTheRightPermission() {
        val w = writer()
        for (t in McpVoice.tools(w)) {
            if (t.readOnly) assertEquals(t.name, McpTeam.OPEN, McpTeam.kind(t))
            else assertEquals(t.name, McpTeam.ASSETS, McpTeam.kind(t))
        }
        // the writer says Write is off, and the voice tools still work
        call(w, "voice_line", "project" to "my.t", "text" to "Help")
        assertEquals(1, VoiceDirector.lines("my.t").size)
    }

    @Test fun everyVoiceToolHasDocText() {
        for (t in McpVoice.tools(writer())) {
            assertTrue(t.name, t.doc.isNotBlank())
            assertTrue(t.name, JSONObject(t.schema).getJSONObject("properties").has("project"))
        }
    }
}
