package com.expressive.keyboard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 75: the audio_kit MCP tool explains positional audio and shows the audio lines of a project's main.lua. */
class McpAudioKitTest {
    private val lua = listOf(
        "local car = kb.playAudio(\"engine.ogg\", { loop = true, pos = { x = 0, y = 0, z = 0 }, doppler = 1 })",
        "local x = 1",
        "kb.audioListener({ x = cam.x, y = cam.y, z = cam.z, yaw = cam.yaw })",
        "kb.setAudio(car, { pos = { x = px, y = 0, z = pz } })"
    ).joinToString("\n")
    private val stored = JSONObject().put("id", "my.game").put("scriptEngine", "lua").put("script", lua).toString()

    private fun tool(storedProject: String?): McpTool = McpToolbox(FakeCommands(), McpConsole(), object : StudioWriter {
        override fun allowed() = false
        override fun stored(project: String): String? = if (project == "my.game") storedProject else null
        override fun save(project: String, old: String, new: String) {}
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }).tools.first { it.name == "audio_kit" }

    @Test fun isReadOnlyAndDocumented() {
        val t = tool(stored)
        assertTrue(t.readOnly)
        assertTrue(t.doc.isNotBlank())
    }

    @Test fun explainsTheCallsWithoutAProject() {
        val text = tool(stored).run(JSONObject())
        for (word in listOf("kb.audioListener", "pos", "doppler", "refDistance", "rolloff", "maxDistance", "positionalAudio")) assertTrue("missing $word", word in text)
        assertTrue("no project, no main.lua lines", "Audio lines in main.lua" !in text)
    }

    @Test fun showsTheAudioLinesOfTheProject() {
        val text = tool(stored).run(JSONObject().put("project", "my.game"))
        assertTrue("Audio lines in main.lua:" in text)
        assertTrue("1: local car = kb.playAudio" in text)
        assertTrue("3: kb.audioListener(" in text)
        assertTrue("4: kb.setAudio(car" in text)
        assertTrue("2: local x = 1" !in text)
    }

    @Test fun anUnknownProjectStillGetsTheReference() {
        val text = tool(stored).run(JSONObject().put("project", "nope"))
        assertEquals(tool(stored).run(JSONObject()), text)
    }
}
