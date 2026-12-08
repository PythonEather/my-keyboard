package com.expressive.keyboard

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 54: map and entity files written before the `version` number existed still load, with no problems. */
class WorldCompatTest {
    private val dir = File("src/test/resources/compat/world")

    private fun read(path: String): String? = File(dir, path).takeIf { it.isFile }?.readText()

    @Test fun theOldFixturesAreThere() {
        assertTrue(File(dir, "maps/valley.json").isFile)
        assertTrue(File(dir, "entities/villager.json").isFile)
    }

    @Test fun anOldMapAndEntityStillLoadWithoutProblems() {
        val map = WorldFiles.parseMap("maps/valley.json", read("maps/valley.json")!!)
        assertEquals("Valley", map.name)
        assertEquals(listOf("elder", "rock1"), map.objects.map { it.id })
        assertTrue(map.problems.toString(), map.problems.isEmpty())

        val resolved = WorldFiles.resolve(map) { p -> read(p) }
        assertTrue(resolved.problems.toString(), resolved.problems.isEmpty())
        assertEquals(listOf("elder", "rock1"), resolved.objects.map { it.id })
        val elder = resolved.objects.first { it.id == "elder" }
        assertEquals("models/villager.glb", elder.model)
        assertEquals("Welcome", elder.data["dialog"])
        assertEquals(30.0, (elder.data["hp"] as Number).toDouble(), 0.0)
        assertEquals(1.2f, elder.scale[0], 0.0001f)
        assertEquals("models/rock.glb", resolved.objects.first { it.id == "rock1" }.model)
    }

    @Test fun theOldEntityHandsItsOwnNumbersToTheScript() {
        val e = WorldFiles.parseEntity("entities/villager.json", read("entities/villager.json")!!)
        assertNotNull(e)
        assertEquals("villager", e!!.name)
        assertEquals(setOf("hp"), e.data.keys)
    }

    @Test fun theStudioCheckFindsNothingWrong() {
        assertTrue(WorldFiles.check("maps/valley.json", read("maps/valley.json")!!).isEmpty())
        assertTrue(WorldFiles.check("entities/villager.json", read("entities/villager.json")!!).isEmpty())
    }
}
