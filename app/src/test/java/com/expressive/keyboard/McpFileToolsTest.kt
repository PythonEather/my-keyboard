package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** 12.2.0 beta 27, PocketLight MCP: move_file, delete_file, remix_sound, import_sound, the safer make_sfx and the permission of a file. */
class McpFileToolsTest {
    private class Writer(var text: String, var on: Boolean = true) : StudioWriter {
        override fun allowed() = on
        override fun stored(project: String): String? = if (project == "my.t") text else null
        override fun save(project: String, old: String, new: String) { text = new }
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }

    private fun wavBytes() = SoundLab.wav(SoundLab.render(SoundLab.preset("hit")))

    private fun project(on: Boolean = true): Writer {
        var s = PluginPackage.newPlugin("my.t", "T", true)
        s = PluginPackage.putBytes(s, "sounds/boom.wav", wavBytes())
        s = PluginPackage.add(s, "sounds/boom.sfx.json", "{}")
        s = PluginPackage.putBytes(s, "sounds/zap.wav", wavBytes())
        s = PluginPackage.write(s, "entities/marker.json", "{\"sound\":\"sounds/boom.wav\"}")
        return Writer(s, on)
    }

    private fun call(w: StudioWriter, tool: String, vararg args: Pair<String, Any>): String {
        val o = JSONObject()
        for ((k, v) in args) o.put(k, v)
        return (McpFiles.tools(w) + McpSounds.tools(w)).first { it.name == tool }.run(o)
    }

    private fun code(block: () -> Unit): String? = try { block(); null } catch (e: McpError) { e.code }

    private fun paths(w: Writer) = PluginPackage.list(w.text).map { it.path }

    @Test fun moveRenamesAFileAndItsRecipe() {
        val w = project()
        val answer = call(w, "move_file", "project" to "my.t", "path" to "sounds/boom.wav", "new_path" to "sounds/big/boom_loud.wav")
        assertTrue(answer, answer.startsWith("Moved sounds/boom.wav to sounds/big/boom_loud.wav"))
        val p = paths(w)
        assertTrue(p.toString(), "sounds/big/boom_loud.wav" in p && "sounds/big/boom_loud.sfx.json" in p)
        assertTrue(p.toString(), "sounds/boom.wav" !in p && "sounds/boom.sfx.json" !in p)
        assertTrue(answer, answer.contains("entities/marker.json"))
    }

    @Test fun moveKeepsTheBytes() {
        val w = project()
        val before = PluginPackage.bytes(w.text, "sounds/zap.wav")!!
        call(w, "move_file", "project" to "my.t", "path" to "sounds/zap.wav", "new_path" to "sounds/zip.wav")
        assertTrue(before.contentEquals(PluginPackage.bytes(w.text, "sounds/zip.wav")!!))
    }

    @Test fun moveRefusesAnotherEndingAndAnotherKind() {
        val w = project()
        assertEquals("E_ARGS", code { call(w, "move_file", "project" to "my.t", "path" to "sounds/zap.wav", "new_path" to "sounds/zap.ogg") })
        assertEquals("E_ARGS", code { call(w, "move_file", "project" to "my.t", "path" to "sounds/boom.sfx.json", "new_path" to "sounds/boom.json") })
        assertEquals("E_ARGS", code { call(w, "move_file", "project" to "my.t", "path" to "sounds/zap.wav", "new_path" to "../zap.wav") })
        assertTrue("sounds/zap.wav" in paths(w))
    }

    @Test fun moveRefusesToOverwriteUnlessAskedTo() {
        val w = project()
        assertEquals("E_ARGS", code { call(w, "move_file", "project" to "my.t", "path" to "sounds/zap.wav", "new_path" to "sounds/boom.wav") })
        assertTrue("sounds/zap.wav" in paths(w))
        call(w, "move_file", "project" to "my.t", "path" to "sounds/zap.wav", "new_path" to "sounds/boom.wav", "replace" to true)
        val p = paths(w)
        assertTrue(p.toString(), "sounds/zap.wav" !in p && "sounds/boom.wav" in p)
        assertTrue("the recipe of the sound that was overwritten is gone", "sounds/boom.sfx.json" !in p)
    }

    @Test fun theManifestAndTheMainScriptStay() {
        for (path in listOf("plugin.json", "main.lua")) {
            val w = project()
            assertEquals(path, "E_ARGS", code { call(w, "move_file", "project" to "my.t", "path" to path, "new_path" to "x/$path") })
            assertEquals(path, "E_ARGS", code { call(w, "delete_file", "project" to "my.t", "path" to path) })
            assertTrue(path in paths(w))
        }
    }

    @Test fun deleteRemovesTheFileAndItsRecipe() {
        val w = project()
        val answer = call(w, "delete_file", "project" to "my.t", "path" to "sounds/boom.wav")
        assertTrue(answer, answer.startsWith("Deleted sounds/boom.wav"))
        val p = paths(w)
        assertTrue(p.toString(), "sounds/boom.wav" !in p && "sounds/boom.sfx.json" !in p && "sounds/zap.wav" in p)
        assertTrue(answer, answer.contains("entities/marker.json"))
    }

    @Test fun aMissingFileIsNotFound() {
        val w = project()
        assertEquals("E_NOT_FOUND", code { call(w, "delete_file", "project" to "my.t", "path" to "sounds/nope.wav") })
        assertEquals("E_NOT_FOUND", code { call(w, "move_file", "project" to "my.t", "path" to "sounds/nope.wav", "new_path" to "sounds/a.wav") })
        assertEquals("E_NOT_FOUND", code { call(w, "delete_file", "project" to "other", "path" to "sounds/zap.wav") })
    }

    @Test fun nothingChangesWhileWriteIsOff() {
        val w = project(on = false)
        assertEquals("E_WRITE_OFF", code { call(w, "delete_file", "project" to "my.t", "path" to "sounds/zap.wav") })
        assertEquals("E_WRITE_OFF", code { call(w, "move_file", "project" to "my.t", "path" to "sounds/zap.wav", "new_path" to "sounds/zip.wav") })
        assertEquals("E_WRITE_OFF", code { call(w, "remix_sound", "project" to "my.t", "path" to "sounds/zap.wav") })
        assertTrue("sounds/zap.wav" in paths(w))
    }

    @Test fun aFileHeldByAnotherAiIsRefused() {
        McpFileLocks.clear()
        try {
            val w = project()
            McpFileLocks.lock("my.t", "sounds/zap.wav", "bob", 60)
            assertEquals("E_CONFLICT", code { call(w, "delete_file", "project" to "my.t", "path" to "sounds/zap.wav") })
            assertEquals("E_CONFLICT", code { call(w, "move_file", "project" to "my.t", "path" to "sounds/zap.wav", "new_path" to "sounds/zip.wav", "agent" to "alice") })
            assertEquals("E_CONFLICT", code { call(w, "move_file", "project" to "my.t", "path" to "sounds/boom.wav", "new_path" to "sounds/zap.wav", "replace" to true, "agent" to "alice") })
            assertTrue("sounds/zap.wav" in paths(w))
            call(w, "delete_file", "project" to "my.t", "path" to "sounds/zap.wav", "agent" to "bob")
            assertTrue("sounds/zap.wav" !in paths(w))
        } finally {
            McpFileLocks.clear()
        }
    }

    @Test fun theNewToolsHaveARuleForTeamSlots() {
        val w = project()
        val tools = (McpFiles.tools(w) + McpSounds.tools(w)).associateBy { it.name }
        for (name in listOf("move_file", "delete_file", "remix_sound")) {
            assertTrue(name, McpTeam.kind(tools.getValue(name)) != McpTeam.LOCKED)
            assertTrue(name, !tools.getValue(name).readOnly)
        }
        assertEquals(McpTeam.ASSETS, McpTeam.need(tools.getValue("delete_file"), JSONObject().put("path", "sounds/a.wav")))
        assertEquals(McpTeam.ASSETS, McpTeam.need(tools.getValue("move_file"), JSONObject().put("path", "models/tree.glb")))
        assertEquals(McpTeam.SCRIPTS, McpTeam.need(tools.getValue("delete_file"), JSONObject().put("path", "scripts/ai.lua")))
        assertEquals(McpTeam.SCENES, McpTeam.need(tools.getValue("delete_file"), JSONObject().put("path", "maps/a.json")))
        assertEquals(McpTeam.ASSETS, McpTeam.need(tools.getValue("remix_sound"), JSONObject().put("path", "sounds/a.wav")))
    }

    @Test fun filePermissionFollowsTheKindOfFile() {
        assertEquals(McpTeam.ASSETS, McpTeam.filePermission("sounds/jump.wav"))
        assertEquals(McpTeam.ASSETS, McpTeam.filePermission("textures/Wall.PNG"))
        assertEquals(McpTeam.ASSETS, McpTeam.filePermission("sounds/jump.sfx.json"))
        assertEquals(McpTeam.SCRIPTS, McpTeam.filePermission("main.lua"))
        assertEquals(McpTeam.SCENES, McpTeam.filePermission("maps/a.json"))
    }

    @Test fun remixMakesANewSoundAndLeavesTheSources() {
        val w = project()
        val before = PluginPackage.bytes(w.text, "sounds/zap.wav")!!
        val answer = call(w, "remix_sound", "project" to "my.t", "path" to "sounds/zap.wav", "pitch" to 0.75, "layer" to "sounds/boom.wav", "layer_delay" to 0.05)
        assertTrue(answer, answer.startsWith("Saved sounds/zap_remix1.wav"))
        assertTrue(before.contentEquals(PluginPackage.bytes(w.text, "sounds/zap.wav")!!))
        val s = SoundLab.readWav(PluginPackage.bytes(w.text, "sounds/zap_remix1.wav")!!)!!
        assertTrue(s.data.isNotEmpty())
        assertTrue(s.data.all { Math.abs(it) <= 0.951f })
        call(w, "remix_sound", "project" to "my.t", "path" to "sounds/zap.wav")
        assertTrue(paths(w).toString(), "sounds/zap_remix2.wav" in paths(w))
    }

    @Test fun remixRefusesBadInput() {
        val w = project()
        assertEquals("E_NOT_FOUND", code { call(w, "remix_sound", "project" to "my.t", "path" to "sounds/nope.wav") })
        assertEquals("E_NOT_FOUND", code { call(w, "remix_sound", "project" to "my.t", "path" to "sounds/zap.wav", "layer" to "sounds/nope.wav") })
        assertEquals("E_ARGS", code { call(w, "remix_sound", "project" to "my.t", "path" to "sounds/zap.mp3") })
        assertEquals("E_ARGS", code { call(w, "remix_sound", "project" to "my.t", "path" to "sounds/zap.wav", "out" to "sounds/boom.wav") })
        assertTrue(call(w, "remix_sound", "project" to "my.t", "path" to "sounds/zap.wav", "out" to "sounds/boom.wav", "replace" to true).startsWith("Saved sounds/boom.wav"))
    }

    @Test fun makeSfxHasThePowerupAndTheWhoosh() {
        val w = project()
        assertTrue(call(w, "make_sfx", "project" to "my.t", "type" to "powerup").startsWith("Saved sounds/powerup_1.wav"))
        assertTrue(call(w, "make_sfx", "project" to "my.t", "type" to "whoosh").startsWith("Saved sounds/whoosh_1.wav"))
    }

    @Test fun makeSfxRefusesAWaveThatIsStatic() {
        val w = project()
        val r = Random(5)
        val noise = JSONArray(List(300) { r.nextDouble() * 2 - 1 })
        assertEquals("E_ARGS", code { call(w, "make_sfx", "project" to "my.t", "type" to "custom", "wave" to noise) })
        val smooth = JSONArray(List(64) { Math.sin(2 * Math.PI * it / 64) })
        assertTrue(call(w, "make_sfx", "project" to "my.t", "type" to "custom", "wave" to smooth).startsWith("Saved sounds/custom_1.wav"))
    }

    private fun b64(bytes: ByteArray) = java.util.Base64.getEncoder().encodeToString(bytes)

    private fun files(vararg f: Pair<String, ByteArray>): JSONArray {
        val a = JSONArray()
        for ((n, b) in f) a.put(JSONObject().put("name", n).put("base64", b64(b)))
        return a
    }

    @Test fun importAddsSoundsWithSafeNames() {
        val w = project()
        val answer = call(w, "import_sound", "project" to "my.t", "files" to files("Big Boom!.wav" to wavBytes(), "coin.wav" to wavBytes()))
        assertTrue(answer, answer.startsWith("Imported 2 sounds into my.t"))
        val p = paths(w)
        assertTrue(p.toString(), "sounds/Big_Boom.wav" in p && "sounds/coin.wav" in p)
        assertTrue(answer, answer.contains("sounds/coin.wav: "))
        assertTrue(SoundLab.readWav(PluginPackage.bytes(w.text, "sounds/coin.wav")!!) != null)
    }

    @Test fun importUsesAnotherFolderAndLimitsTheRate() {
        val w = project()
        val high = SoundLab.wav(Sound(FloatArray(48000) { Math.sin(2 * Math.PI * 440 * it / 48000).toFloat() * 0.5f }, 48000))
        call(w, "import_sound", "project" to "my.t", "folder" to "library/kenney", "files" to files("tone.wav" to high))
        val saved = SoundLab.readWav(PluginPackage.bytes(w.text, "library/kenney/tone.wav")!!)!!
        assertEquals(44100, saved.rate)
    }

    @Test fun importRefusesWhatItCannotReadAndSavesNothing() {
        val w = project()
        val before = w.text
        val mp3 = "ID3".toByteArray() + ByteArray(200) { it.toByte() }
        assertEquals("E_ARGS", code { call(w, "import_sound", "project" to "my.t", "files" to files("good.wav" to wavBytes(), "song.mp3" to mp3)) })
        assertEquals(before, w.text)
        assertEquals("E_ARGS", code { call(w, "import_sound", "project" to "my.t", "files" to JSONArray()) })
        assertEquals("E_ARGS", code { call(w, "import_sound", "project" to "my.t", "files" to JSONArray().put(JSONObject().put("name", "x.wav").put("base64", "%%%"))) })
        assertEquals("E_NOT_FOUND", code { call(w, "import_sound", "project" to "nope", "files" to files("a.wav" to wavBytes())) })
    }

    @Test fun importKeepsAFileThatIsThereUnlessAskedAndDropsItsRecipe() {
        val w = project()
        assertEquals("E_ARGS", code { call(w, "import_sound", "project" to "my.t", "files" to files("boom.wav" to wavBytes())) })
        assertTrue("sounds/boom.sfx.json" in paths(w))
        val answer = call(w, "import_sound", "project" to "my.t", "replace" to true, "files" to files("boom.wav" to wavBytes()))
        assertTrue(answer, answer.startsWith("Imported 1 sound into my.t"))
        assertTrue(paths(w).toString(), "sounds/boom.sfx.json" !in paths(w))
    }

    @Test fun importNeedsTheWriteSwitchAndTheAssetsPermission() {
        val off = project(on = false)
        assertEquals("E_WRITE_OFF", code { call(off, "import_sound", "project" to "my.t", "files" to files("a.wav" to wavBytes())) })
        assertEquals(McpTeam.ASSETS, McpTeam.filePermission("sounds/a.wav"))
    }

    @Test fun importCanFadeTheEndsForALoop() {
        val w = project()
        val loud = SoundLab.wav(Sound(FloatArray(22050) { Math.sin(2 * Math.PI * 440 * it / 22050).toFloat() * 0.8f + 0.1f }, 22050))
        val answer = call(w, "import_sound", "project" to "my.t", "loop" to true, "files" to files("engine.wav" to loud))
        assertTrue(answer, answer.contains("Loop length 1.000 s"))
        val s = SoundLab.readWav(PluginPackage.bytes(w.text, "sounds/engine.wav")!!)!!
        assertTrue(s.data[0].toDouble() == 0.0 && Math.abs(s.data[s.data.size - 1]) < 0.01f)
    }

    @Test fun importRefusesTooLongAndKeepsPathsInsideTheProject() {
        val w = project()
        val long = SoundLab.wav(Sound(FloatArray(8000 * 41) { 0.1f }, 8000))
        assertEquals("E_ARGS", code { call(w, "import_sound", "project" to "my.t", "files" to files("long.wav" to long)) })
        assertEquals("E_ARGS", code { call(w, "import_sound", "project" to "my.t", "folder" to "../outside", "files" to files("a.wav" to wavBytes())) })
        call(w, "import_sound", "project" to "my.t", "files" to files("../../a..b.wav" to wavBytes()))
        assertTrue(paths(w).toString(), "sounds/a_b.wav" in paths(w))
    }
}
