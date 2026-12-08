package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Maps and entities as separate files: parsing, entity lookup, what the script gets and what the Studio draws. */
class WorldFilesTest {
    private val entityText = """{ "format": "kb-entity", "name": "villager", "model": "models/villager.glb", "scale": 2, "hp": 30 }"""
    private val mapText = """
        {
          "format": "kb-map", "name": "Valley", "size": [100, 80],
          "objects": [
            { "id": "v1", "entity": "villager", "pos": [1, 0, 2], "scale": 1.5, "hp": 99 },
            { "id": "rock", "model": "sphere", "pos": [5, 0.5, 5] }
          ]
        }
    """.trimIndent()

    private fun read(path: String): String? = if (path == "entities/villager.json") entityText else null

    @Test fun pathsAreClean() {
        assertEquals("maps/a.json", WorldFiles.cleanPath("maps/a.json"))
        assertNull(WorldFiles.cleanPath("../secret.json"))
        // a leading slash is dropped: the name still points inside the plugin, never at the phone's files
        assertEquals("etc/passwd", WorldFiles.cleanPath("/etc/passwd"))
        assertNull(WorldFiles.cleanPath(""))
        assertEquals("entities/villager.json", WorldFiles.entityPath("villager"))
        assertEquals("entities/villager.json", WorldFiles.entityPath("entities/villager.json"))
        assertTrue(WorldFiles.isMapPath("maps/valley.json"))
        assertFalse(WorldFiles.isMapPath("entities/valley.json"))
    }

    @Test fun mapObjectsGetTheirEntity() {
        val map = WorldFiles.parseMap("maps/valley.json", mapText)
        assertEquals("Valley", map.name)
        assertEquals(2, map.objects.size)
        val r = WorldFiles.resolve(map, ::read)
        assertTrue(r.problems.toString(), r.problems.isEmpty())
        val v = r.objects.first { it.id == "v1" }
        assertEquals("models/villager.glb", v.model)
        // the entity scale (2) and the object scale (1.5) multiply
        assertEquals(3f, v.scale[0], 0.0001f)
        // the object's own value wins over the entity's
        assertEquals(99.0, (v.data["hp"] as Number).toDouble(), 0.0)
        assertEquals(1f, v.pos[0], 0.0001f)
        assertEquals("sphere", r.objects.first { it.id == "rock" }.model)
    }

    @Test fun missingEntityIsReportedAndLeftOut() {
        val map = WorldFiles.parseMap("maps/valley.json", mapText)
        val r = WorldFiles.resolve(map) { null }
        assertEquals(1, r.objects.size)
        assertTrue(r.problems.any { it.contains("entities/villager.json") && it.contains("missing") })
    }

    @Test fun badFilesGiveProblemsNotCrashes() {
        assertTrue(WorldFiles.check("maps/x.json", "{ not json").isNotEmpty())
        assertTrue(WorldFiles.check("maps/x.json", "[1, 2]").isNotEmpty())
        assertTrue(WorldFiles.check("maps/x.json", """{ "objects": [ { "pos": [0,0,0] } ] }""").isNotEmpty())
        assertTrue(WorldFiles.check("maps/x.json", """{ "objects": [ { "id": "a", "model": "cube" }, { "id": "a", "model": "cube" } ] }""").isNotEmpty())
        assertTrue(WorldFiles.check("lib/util.lua", "anything").isEmpty())
    }

    @Test fun newFilesAreValid() {
        assertTrue(WorldFiles.check("maps/start.json", WorldFiles.newMapText("start")).isEmpty())
        assertTrue(WorldFiles.check("entities/marker.json", WorldFiles.newEntityText("marker")).isEmpty())
        assertNull(WorldFiles.safeName("bad name!"))
        assertEquals("village_2", WorldFiles.safeName(" village_2 "))
    }

    @Test fun scriptTableHasPlainValues() {
        val r = WorldFiles.resolve(WorldFiles.parseMap("maps/valley.json", mapText), ::read)
        val t = WorldFiles.toScript(r)
        assertEquals("Valley", t["name"])
        val objects = t["objects"] as List<*>
        assertEquals(2, objects.size)
        val first = objects[0] as Map<*, *>
        assertEquals("v1", first["id"])
        assertTrue(first["pos"] is List<*>)
        assertNotNull(WorldFiles.entityToScript(WorldFiles.parseEntity("entities/villager.json", entityText)!!)["model"])
    }

    @Test fun previewHasGroundAndObjects() {
        val r = WorldFiles.resolve(WorldFiles.parseMap("maps/valley.json", mapText), ::read)
        val p = WorldFiles.preview(r)
        val objects = p.scene["objects"] as List<*>
        assertEquals("ground", (objects[0] as Map<*, *>)["id"])
        assertEquals(3, objects.size)
        val models = p.scene["models"] as Map<*, *>
        assertEquals("models/villager.glb", models.values.single())
    }

    @Test fun previewDrawsOnlyWhatTheSceneCanHold() {
        // the limit is SceneParser.limit() (it was 256, and is 2048 since instancing), so the file gets more objects than that
        val total = SceneParser.limit() + 300
        val sb = StringBuilder("""{ "objects": [""")
        for (i in 1..total) { if (i > 1) sb.append(','); sb.append("""{ "id": "o$i", "model": "cube", "pos": [$i, 0, 0] }""") }
        sb.append("]}")
        val r = WorldFiles.resolve(WorldFiles.parseMap("maps/big.json", sb.toString())) { null }
        assertEquals(total, r.objects.size)            // the file itself has no such limit
        val p = WorldFiles.preview(r)
        assertEquals(SceneParser.limit(), (p.scene["objects"] as List<*>).size)
        assertTrue(p.notes.any { it.contains("the file has $total") })
    }
}
