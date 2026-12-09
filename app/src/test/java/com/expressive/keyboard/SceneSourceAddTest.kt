package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 62: writing a dropped model and its object into a plugin's code (SceneSource.addModel, addObject), and the floor point of a drop. */
class SceneSourceAddTest {
    private val js = """kb.overlay({ type: "gl", scene: {
  models: { wall: "wall.glb", hero: { src: "hero.glb" } },
  objects: [
    { id: "w1", model: "wall", pos: [0, 0, 0] },
    { id: "w2", model: "wall", pos: [2, 0, 0] }
  ]
} });
"""

    private val lua = """local scene = {
  models = { wall = "wall.glb" },
  objects = {
    { id = "w1", model = "wall", pos = { 0, 0, 0 } },
  },
}
"""

    @Test
    fun aModelIsAddedToTheModelsBlock() {
        val e = SceneSource.addModel(js, "chair", "models/chair.glb", false)
        assertNotNull(e)
        assertTrue(e!!.source.contains("""hero: { src: "hero.glb" }, chair: "models/chair.glb" }"""))
    }

    @Test
    fun aModelKeyThatIsThereIsRefused() {
        assertNull(SceneSource.addModel(js, "hero", "x.glb", false))
    }

    @Test
    fun aModelIsAddedInLua() {
        val e = SceneSource.addModel(lua, "chair", "chair.glb", true)
        assertNotNull(e)
        assertTrue(e!!.source.contains("""models = { wall = "wall.glb", chair = "chair.glb" }"""))
    }

    @Test
    fun noModelsBlockGivesNull() {
        assertNull(SceneSource.addModel("kb.log('hi')", "chair", "chair.glb", false))
    }

    @Test
    fun anObjectIsAddedAfterTheLastOne() {
        val e = SceneSource.addObject(js, "chair1", "wall", floatArrayOf(1f, 0f, 2.5f), false)
        assertNotNull(e)
        assertTrue(e!!.source.contains("""{ id: "w2", model: "wall", pos: [2, 0, 0] }, { id: "chair1", model: "wall", pos: [1, 0, 2.5] } ]"""))
        // and the new object is found again by its id, on the line the edit reports
        assertEquals(e.line, SceneSource.lineOf(e.source, "chair1", false))
    }

    @Test
    fun anObjectIsAddedAfterATrailingComment() {
        val src = js.replace("""pos: [2, 0, 0] }""", """pos: [2, 0, 0] } // second""")
        val e = SceneSource.addObject(src, "c1", "wall", floatArrayOf(0f, 0f, 0f), false)
        assertNotNull(e)
        assertTrue(e!!.source.contains("// second\n  , { id: \"c1\""))
        assertEquals(e.line, SceneSource.lineOf(e.source, "c1", false))
    }

    @Test
    fun anObjectIsAddedInLuaAfterATrailingComma() {
        val e = SceneSource.addObject(lua, "c1", "wall", floatArrayOf(1f, 0f, 2f), true)
        assertNotNull(e)
        assertTrue(e!!.source.contains("""pos = { 0, 0, 0 } }, { id = "c1", model = "wall", pos = {1, 0, 2} } }"""))
    }

    @Test
    fun aTakenIdIsRefused() {
        assertNull(SceneSource.addObject(js, "w1", "wall", floatArrayOf(0f, 0f, 0f), false))
    }

    @Test
    fun aListOfObjectsThatIsEmptyTakesTheFirstOne() {
        val src = "const s = { models: { a: \"a.glb\" }, objects: [] };"
        val e = SceneSource.addObject(src, "a1", "a", floatArrayOf(0f, 0f, 0f), false)
        assertNotNull(e)
        assertTrue(e!!.source.contains("""objects: [ { id: "a1", model: "a", pos: [0, 0, 0] } ]"""))
    }

    @Test
    fun aPatchMapIsNotAListOfObjects() {
        val src = "kb.scene('g', { objects: { w1: { pos: [1, 0, 0] } } });"
        assertNull(SceneSource.addObject(src, "a1", "a", floatArrayOf(0f, 0f, 0f), false))
    }

    @Test
    fun noObjectsListGivesNull() {
        assertNull(SceneSource.addObject("kb.log('hi')", "a1", "a", floatArrayOf(0f, 0f, 0f), false))
    }

    // ------------------------------------------------------------------ where a dropped model lands

    @Test
    fun theFloorPointOfAPixelIsThePointItShows() {
        val w = 360
        val h = 270
        val f = SceneFrame.of(ScenePreview.OrbitCamera(floatArrayOf(0f, 0f, 0f), 8f, 30f, 25f).toCamera(), w.toFloat() / h)
        val s = StudioGizmo.project(f, w, h, floatArrayOf(1f, 0f, -0.5f))!!
        val p = StudioGizmo.floorPoint(f, w, h, 0f, s[0], s[1])
        assertNotNull(p)
        assertEquals(1f, p!![0], 1e-2f)
        assertEquals(0f, p[1], 1e-4f)
        assertEquals(-0.5f, p[2], 1e-2f)
    }
}
