package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 53, PocketLight Phase 3: the `engine` number of a plugin and the `version` of map and entity files. */
class PocketLightContractTest {
    private fun refusal(v: Any?): String? = runCatching { PocketLightContract.checkEngine(v) }.exceptionOrNull()?.message

    // ---------------------------------------------------------------- the header

    @Test fun aMissingEngineMeansOne() {
        assertEquals(1, PocketLightContract.checkEngine(null))
        assertEquals(1, PocketLightContract.ENGINE)
    }

    @Test fun engineOneIsAccepted() {
        assertEquals(1, PocketLightContract.checkEngine(1))
        assertEquals(1, PocketLightContract.checkEngine(1L))
        assertEquals(1, PocketLightContract.checkEngine(1.0))
    }

    @Test fun aHigherEngineIsRefusedWithTheUpdateMessage() {
        for (v in listOf<Any>(2, 3L, 2.0, 99)) {
            val m = refusal(v)
            assertNotNull("engine $v should be refused", m)
            assertTrue(m!!, m.contains("needs a newer Expressive Keyboard Pro"))
            assertTrue(m, m.contains("Update the app"))
            assertTrue(m, m.contains("engine ${v.toString().substringBefore('.')}"))
        }
    }

    @Test fun anythingThatIsNotAWholeNumberIsRefusedClearly() {
        for (v in listOf<Any>(0, -1, 1.5, "1", "two", true, 0.0, Double.NaN)) {
            val m = refusal(v)
            assertEquals("engine $v", "engine: expected a whole number, 1 or more", m)
        }
    }

    // ---------------------------------------------------------------- map and entity files

    private val entityV1 = """{ "format": "kb-entity", "version": 1, "name": "villager", "model": "models/villager.glb", "hp": 30 }"""
    private val entityV2 = """{ "format": "kb-entity", "version": 2, "name": "villager", "model": "models/villager.glb" }"""
    private val mapV1 = """{ "format": "kb-map", "version": 1, "name": "Valley", "objects": [ { "id": "r", "model": "sphere" } ] }"""
    private val mapV2 = """{ "format": "kb-map", "version": 2, "name": "Valley", "objects": [ { "id": "r", "model": "sphere" } ] }"""
    private val mapOld = """{ "format": "kb-map", "name": "Valley", "objects": [ { "id": "r", "model": "sphere" } ] }"""

    @Test fun filesWithoutAVersionStillLoad() {
        val map = WorldFiles.parseMap("maps/valley.json", mapOld)
        assertEquals(1, map.objects.size)
        assertTrue(map.problems.isEmpty())
        val problems = ArrayList<String>()
        val e = WorldFiles.parseEntity("entities/villager.json", entityV1.replace("\"version\": 1, ", ""), problems)
        assertNotNull(e)
        assertTrue(problems.isEmpty())
    }

    @Test fun versionOneLoadsLikeNoVersion() {
        val map = WorldFiles.parseMap("maps/valley.json", mapV1)
        assertEquals(1, map.objects.size)
        assertTrue(map.problems.isEmpty())
        val problems = ArrayList<String>()
        assertNotNull(WorldFiles.parseEntity("entities/villager.json", entityV1, problems))
        assertTrue(problems.isEmpty())
    }

    @Test fun aNewerMapIsRefusedAndNamesTheFile() {
        val map = WorldFiles.parseMap("maps/valley.json", mapV2)
        assertTrue(map.objects.isEmpty())
        assertEquals(1, map.problems.size)
        assertTrue(map.problems[0], map.problems[0].startsWith("maps/valley.json: needs a newer Expressive Keyboard Pro"))
        assertTrue(map.problems[0], map.problems[0].contains("version 2"))
    }

    @Test fun aNewerEntityIsRefusedAndItsObjectIsLeftOut() {
        val problems = ArrayList<String>()
        assertNull(WorldFiles.parseEntity("entities/villager.json", entityV2, problems))
        assertTrue(problems.single().startsWith("entities/villager.json: needs a newer Expressive Keyboard Pro"))

        val map = WorldFiles.parseMap("maps/valley.json", """{ "format": "kb-map", "objects": [ { "id": "v", "entity": "villager" }, { "id": "r", "model": "sphere" } ] }""")
        val resolved = WorldFiles.resolve(map) { p -> if (p == "entities/villager.json") entityV2 else null }
        assertEquals(listOf("r"), resolved.objects.map { it.id })
        assertTrue(resolved.problems.any { it.startsWith("entities/villager.json: needs a newer Expressive Keyboard Pro") })
    }

    @Test fun aVersionThatIsNotANumberIsAProblemButTheFileStillLoads() {
        for (bad in listOf("\"1.0\"", "0", "1.5", "true")) {
            val map = WorldFiles.parseMap("maps/valley.json", """{ "format": "kb-map", "version": $bad, "objects": [ { "id": "r", "model": "sphere" } ] }""")
            assertEquals("version $bad", 1, map.objects.size)
            assertEquals("version $bad", 1, map.problems.size)
            assertTrue(map.problems[0], map.problems[0].contains("must be a whole number"))
        }
    }

    @Test fun theVersionIsNotHandedToTheScriptAsEntityData() {
        val e = WorldFiles.parseEntity("entities/villager.json", entityV1)!!
        assertFalse(e.data.containsKey("version"))
        assertEquals(30.0, (e.data["hp"] as Number).toDouble(), 0.0)
    }

    @Test fun theStudioCheckShowsTheRefusal() {
        assertTrue(WorldFiles.check("maps/valley.json", mapV1).isEmpty())
        assertTrue(WorldFiles.check("maps/valley.json", mapV2).single().contains("needs a newer Expressive Keyboard Pro"))
        assertTrue(WorldFiles.check("entities/villager.json", entityV2).single().contains("needs a newer Expressive Keyboard Pro"))
    }
}
