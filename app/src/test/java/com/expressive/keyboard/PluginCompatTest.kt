package com.expressive.keyboard

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 12.1.0 beta 54, PocketLight Phase 3: tests that fail when an update breaks an old plugin.
 * Every plugin of the frozen set (src/test/resources/compat, copied at beta 53) and every plugin the app ships now goes through the
 * app's own manifest parser. None of them says `engine`, so each must load as engine 1.
 */
class PluginCompatTest {
    private val frozen = File("src/test/resources/compat")
    private val assets = File("src/main/assets")

    private fun files(dir: File): List<File> =
        (dir.listFiles() ?: emptyArray()).filter { it.isFile && (it.name.endsWith(".json") || it.name.endsWith(".js") || it.name.endsWith(".lua")) }.sortedBy { it.name }

    /** Parses every file and returns the ones that do not load, with the message the user would see. */
    private fun failures(dir: File, builtIn: Boolean): List<String> = files(dir).mapNotNull { f ->
        val raw = f.readText()
        try {
            PluginParser.parse(if (f.name.endsWith(".json")) raw else PluginParser.jsToJson(raw), builtIn)
            null
        } catch (e: Exception) {
            "${f.name}: ${e.message}"
        }
    }

    @Test fun theFrozenSetIsThere() {
        assertTrue("compat/plugins", files(File(frozen, "plugins")).size >= 15)
        assertTrue("compat/examples", files(File(frozen, "examples")).size >= 10)
    }

    @Test fun frozenPluginsStillLoad() {
        assertEquals(emptyList<String>(), failures(File(frozen, "plugins"), true))
    }

    @Test fun frozenExamplesStillLoad() {
        assertEquals(emptyList<String>(), failures(File(frozen, "examples"), false))
    }

    @Test fun shippedPluginsStillLoad() {
        assertTrue(files(File(assets, "plugins")).isNotEmpty())
        assertEquals(emptyList<String>(), failures(File(assets, "plugins"), true))
        assertEquals(emptyList<String>(), failures(File(assets, "examples"), false))
    }

    @Test fun aHeaderWithoutEngineLoadsAndANewerEngineIsRefused() {
        val base = """{ "id": "compat.test", "name": "Compat", "script": "kb.on('word', function(e){})" """
        PluginParser.parse("$base }", false)
        PluginParser.parse("$base, \"engine\": 1 }", false)
        val e = runCatching { PluginParser.parse("$base, \"engine\": 2 }", false) }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException)
        assertTrue(e?.message, e?.message?.contains("needs a newer Expressive Keyboard Pro") == true)
    }
}
