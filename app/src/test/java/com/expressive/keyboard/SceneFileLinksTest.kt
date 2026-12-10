package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 66: a scene file with a `map` link and objects that name an `entity`. */
class SceneFileLinksTest {
    private val files = mapOf(
        "maps/valley.json" to """{ "format": "kb-map", "size": [60, 40], "ground": { "color": [0.2, 0.5, 0.2] },
            "objects": [
              { "id": "t1", "model": "models/tree.glb", "pos": [1, 0, 2] },
              { "id": "t2", "model": "models/tree.glb", "pos": [3, 0, 2], "scale": 2 },
              { "id": "v1", "entity": "villager", "pos": [0, 0, 5] },
              { "id": "same", "model": "cube", "pos": [9, 0, 9] }
            ] }""",
        "entities/villager.json" to """{ "format": "kb-entity", "model": "models/villager.glb", "scale": 2 }"""
    )
    private val read: (String) -> String? = { files[it] }

    private val sceneText = """{ "format": "kb-scene", "version": 1, "name": "Valley", "map": "maps/valley.json",
        "models": { "wall": "models/wall.glb" },
        "camera": { "pos": [0, 5, 10], "yaw": 0, "pitch": -20 },
        "objects": [
          { "id": "w1", "model": "wall", "pos": [0, 0, 0] },
          { "id": "guard", "entity": "villager", "pos": [4, 0, 4], "scale": 1.5 },
          { "id": "same", "model": "cube", "pos": [0, 1, 0] }
        ] }"""

    private fun load(problems: MutableList<String> = ArrayList()) = SceneFile.load("scenes/valley.json", sceneText, read, problems)!!

    @Test
    fun theMapObjectsAreAddedAfterTheFilesOwn() {
        val ids = (load().scene["objects"] as List<*>).map { (it as Map<*, *>)["id"] }
        assertEquals(listOf("w1", "guard", "same", "ground", "t1", "t2", "v1"), ids)
    }

    @Test
    fun anIdTheSceneAlreadyUsesStaysTheScenes() {
        val problems = ArrayList<String>()
        val l = load(problems)
        val same = (l.scene["objects"] as List<*>).map { it as Map<*, *> }.filter { it["id"] == "same" }
        assertEquals(1, same.size)
        assertEquals(listOf(0.0, 1.0, 0.0), (same[0]["pos"] as List<*>).map { (it as Number).toDouble() })
        assertTrue(problems.any { it.contains("have an id the scene file already uses") })
    }

    @Test
    fun entitiesGiveModelAndSize() {
        val objs = (load().scene["objects"] as List<*>).map { it as Map<*, *> }
        val guard = objs.first { it["id"] == "guard" }
        val models = load().scene["models"] as Map<*, *>
        assertEquals("models/villager.glb", models[guard["model"]])
        // the entity is 2 and the object 1.5
        assertEquals(listOf(3f, 3f, 3f), (guard["scale"] as List<*>).map { (it as Number).toFloat() })
        assertFalse(guard.containsKey("entity"))
    }

    @Test
    fun theSameModelFileIsOneModelName() {
        val l = load()
        val objs = (l.scene["objects"] as List<*>).map { it as Map<*, *> }
        assertEquals(objs.first { it["id"] == "t1" }["model"], objs.first { it["id"] == "t2" }["model"])
        assertEquals("models/wall.glb", (l.scene["models"] as Map<*, *>)["wall"])
    }

    @Test
    fun theKeepNamesWhatCameFromTheMapAndTheEntities() {
        val k = load().keep
        assertEquals("maps/valley.json", k.mapLink)
        assertEquals(setOf("ground", "t1", "t2", "v1"), k.mapIds)
        assertEquals(setOf("guard"), k.entityOf.keys)
        assertEquals("villager", k.entityOf["guard"]!!.name)
        assertTrue(k.generated.isNotEmpty())
    }

    @Test
    fun savingWritesTheLinkAndEntityNamesNotTheMapObjects() {
        val l = load()
        val spec = SceneParser.parse(l.scene)!!
        val text = SceneFile.toText(SceneFile.toMap("Valley", spec.models, spec.initial, l.keep))
        assertTrue(text.contains("\"map\": \"maps/valley.json\""))
        assertTrue(text.contains("\"entity\": \"villager\""))
        assertFalse(text.contains("\"t1\""))
        assertFalse(text.contains("\"ground\""))
        assertFalse(text.contains("tree.glb"))
        assertFalse(text.contains("villager.glb"))
        assertTrue(text.contains("models/wall.glb"))
        // the entity object is written with its size relative to the entity's: 3 / 2 = 1.5
        val line = text.lines().first { it.contains("\"guard\"") }
        assertTrue(line, line.contains("\"scale\": [1.5, 1.5, 1.5]"))
    }

    @Test
    fun aSavedFileLoadsAgainAsTheSameScene() {
        val l = load()
        val spec = SceneParser.parse(l.scene)!!
        val text = SceneFile.toText(SceneFile.toMap("Valley", spec.models, spec.initial, l.keep))
        val again = SceneFile.load("scenes/valley.json", text, read)!!
        val a = (l.scene["objects"] as List<*>).map { (it as Map<*, *>)["id"] }
        val b = (again.scene["objects"] as List<*>).map { (it as Map<*, *>)["id"] }
        assertEquals(a.toSet(), b.toSet())
        assertEquals(l.keep.mapIds, again.keep.mapIds)
        assertEquals(l.keep.entityOf.keys, again.keep.entityOf.keys)
    }

    @Test
    fun aMovedEntityObjectKeepsItsPlace() {
        val l = load()
        val spec = SceneParser.parse(l.scene)!!
        spec.initial.objects["guard"]!!.pos = floatArrayOf(7f, 0f, 8f)
        val text = SceneFile.toText(SceneFile.toMap("Valley", spec.models, spec.initial, l.keep))
        val again = SceneFile.load("scenes/valley.json", text, read)!!
        val guard = (again.scene["objects"] as List<*>).map { it as Map<*, *> }.first { it["id"] == "guard" }
        assertEquals(listOf(7.0, 0.0, 8.0), (guard["pos"] as List<*>).map { (it as Number).toDouble() })
    }

    @Test
    fun withoutAKeepNothingChanges() {
        val spec = SceneParser.parse(SceneFile.parse("scenes/valley.json", sceneText.replace("\"map\": \"maps/valley.json\",", "").replace("\"entity\": \"villager\"", "\"model\": \"cube\"")))!!
        val text = SceneFile.toText(SceneFile.toMap("Valley", spec.models, spec.initial))
        assertFalse(text.contains("\"map\""))
        assertTrue(text.contains("\"guard\""))
    }

    @Test
    fun aMissingMapOrEntityIsAProblemAndTheRestLoads() {
        val problems = ArrayList<String>()
        val l = SceneFile.load("scenes/valley.json", sceneText, { null }, problems)!!
        assertTrue(problems.any { it.contains("map file \"maps/valley.json\" is missing") })
        assertTrue(problems.any { it.contains("entity file") })
        val ids = (l.scene["objects"] as List<*>).map { (it as Map<*, *>)["id"] }
        assertEquals(listOf("w1", "same"), ids)
        // the link is kept so that saving does not lose it
        assertEquals("maps/valley.json", l.keep.mapLink)
    }

    @Test
    fun aBadMapLinkIsReportedByTheCheck() {
        val bad = sceneText.replace("maps/valley.json", "valley.txt")
        assertTrue(SceneFile.check("scenes/valley.json", bad).any { it.contains("\"map\" must be a file like maps/valley.json") })
        assertTrue(SceneFile.check("scenes/valley.json", sceneText).isEmpty())
    }

    @Test
    fun anObjectNeedsAModelOrAnEntity() {
        val t = """{ "objects": [ { "id": "a" } ] }"""
        assertTrue(SceneFile.check("scenes/a.json", t).any { it.contains("needs a \"model\" or an \"entity\"") })
        val ok = """{ "objects": [ { "id": "a", "entity": "villager" } ] }"""
        assertTrue(SceneFile.check("scenes/a.json", ok).isEmpty())
    }

    @Test
    fun parseStillLeavesTheLinkOut() {
        val p = SceneFile.parse("scenes/valley.json", sceneText)!!
        assertFalse(p.containsKey("map"))
        assertNotNull(p["objects"])
        assertNull(p["format"])
    }
}
