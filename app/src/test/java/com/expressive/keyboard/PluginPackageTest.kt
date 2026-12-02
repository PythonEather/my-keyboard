package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/** A plugin with files seen as a folder: list, edit, add, remove, and the .zip Studio builds. */
class PluginPackageTest {
    private fun fails(f: () -> Unit): String = try { f(); fail("expected an error"); "" } catch (e: IllegalArgumentException) { e.message ?: "" }

    private fun paths(stored: String) = PluginPackage.list(stored).map { it.path }

    @Test fun newPluginHasStarterFiles() {
        val lua = PluginPackage.newPlugin("my.demo", "Demo", true)
        assertEquals(listOf("plugin.json", "main.lua", "entities/marker.json", "maps/start.json"), paths(lua))
        val js = PluginPackage.newPlugin("my.demo", "Demo", false)
        assertTrue(paths(js).contains("main.js"))
        assertTrue(PluginPackage.read(js, "plugin.json")!!.contains("\"quickjs\""))
        assertEquals("main.lua", PluginPackage.mainPath(lua))
        assertTrue(PluginPackage.read(lua, "main.lua")!!.contains("kb.loadMap"))
        assertTrue(WorldFiles.check("maps/start.json", PluginPackage.read(lua, "maps/start.json")!!).isEmpty())
    }

    @Test fun editAddRemove() {
        var s = PluginPackage.newPlugin("my.demo", "Demo", true)
        s = PluginPackage.write(s, "main.lua", "print('hi')")
        assertEquals("print('hi')", PluginPackage.read(s, "main.lua"))
        s = PluginPackage.write(s, "maps/start.json", WorldFiles.newMapText("start").replace("60", "90"))
        assertTrue(PluginPackage.read(s, "maps/start.json")!!.contains("90"))
        s = PluginPackage.add(s, "lib/util.lua", "return {}")
        assertEquals("return {}", PluginPackage.read(s, "lib/util.lua"))
        assertTrue(fails { PluginPackage.add(s, "lib/util.lua", "x") }.contains("already"))
        assertTrue(fails { PluginPackage.add(s, "../up.lua", "x") }.contains("not a valid"))
        assertTrue(fails { PluginPackage.add(s, "pic.png", "x") }.contains("text file"))
        s = PluginPackage.remove(s, "lib/util.lua")
        assertNull(PluginPackage.read(s, "lib/util.lua"))
        assertTrue(fails { PluginPackage.remove(s, "main.lua") }.isNotEmpty())
        assertTrue(fails { PluginPackage.remove(s, "plugin.json") }.isNotEmpty())
        assertTrue(fails { PluginPackage.write(s, "nope.json", "{}") }.contains("no file"))
    }

    @Test fun manifestIsChecked() {
        val s = PluginPackage.newPlugin("my.demo", "Demo", true)
        assertTrue(fails { PluginPackage.write(s, "plugin.json", "{ broken") }.isNotEmpty())
        assertTrue(fails { PluginPackage.write(s, "plugin.json", "{ \"name\": \"x\" }") }.contains("id"))
        val t = PluginPackage.write(s, "plugin.json", "{ \"id\": \"my.demo\", \"name\": \"Renamed\", \"version\": \"0.2.0\", \"scriptEngine\": \"lua\" }")
        assertTrue(PluginPackage.read(t, "plugin.json")!!.contains("Renamed"))
        // the script and the files survive a manifest edit
        assertTrue(PluginPackage.read(t, "main.lua")!!.contains("loadMap"))
        assertNotNull(PluginPackage.read(t, "maps/start.json"))
    }

    @Test fun zipHasEveryFileAndTheMainName() {
        val s = PluginPackage.newPlugin("my.demo", "Demo", true)
        val z = PluginPackage.toZip(s) { null }
        assertTrue(z.missing.isEmpty())
        val names = ArrayList<String>()
        var manifest = ""
        ZipInputStream(ByteArrayInputStream(z.bytes)).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                names += e.name
                if (e.name == "plugin.json") manifest = zin.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertEquals(setOf("plugin.json", "main.lua", "maps/start.json", "entities/marker.json"), names.toSet())
        assertTrue(manifest.contains("\"main\": \"main.lua\""))
        assertFalse(manifest.contains("\"script\""))
        assertFalse(manifest.contains("\"files\""))
    }

    @Test fun bigFilesComeFromDisk() {
        var s = PluginPackage.newPlugin("my.demo", "Demo", true)
        s = s.replace("\"files\":{", "\"files\":{\"music/a.ogg\":\"@media:a.ogg\",")
        assertTrue(PluginPackage.list(s).first { it.path == "music/a.ogg" }.big)
        val z = PluginPackage.toZip(s) { mark -> if (mark == "@media:a.ogg") byteArrayOf(1, 2, 3) else null }
        assertTrue(z.missing.isEmpty())
        val z2 = PluginPackage.toZip(s) { null }
        assertEquals(listOf("music/a.ogg"), z2.missing)
        assertNull(PluginPackage.bytes(s, "music/a.ogg"))
    }

    @Test fun idsAreMadeFromNames() {
        assertEquals("my.sample_plugin", PluginPackage.idFromName("Sample Plugin!", emptySet()))
        assertEquals("my.sample_plugin2", PluginPackage.idFromName("Sample Plugin", setOf("my.sample_plugin")))
        assertEquals("my.sample_plugin3", PluginPackage.idFromName("Sample Plugin", setOf("my.sample_plugin", "my.sample_plugin2")))
        assertEquals("my.plugin", PluginPackage.idFromName("!!!", emptySet()))
    }

    @Test fun bytesOfStoredFiles() {
        val s = PluginPackage.newPlugin("my.demo", "Demo", true)
        assertEquals(WorldFiles.newEntityText("marker"), PluginPackage.bytes(s, "entities/marker.json")!!.toString(Charsets.UTF_8))
        assertNull(PluginPackage.bytes(s, "nothing.bin"))
    }
}
