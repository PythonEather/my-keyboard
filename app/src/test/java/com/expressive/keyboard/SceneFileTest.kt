package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 63, PocketLight Phase 4: the scene file (SceneFile): a scene written to text and read back is the same scene. */
class SceneFileTest {
    private val raw: Map<String, Any?> = mapOf(
        "models" to mapOf(
            "wall" to "models/wall.glb",
            "hero" to mapOf("src" to "models/hero.glb", "rotate" to listOf(0, 90, 0), "center" to "base", "fit" to 2, "scale" to 1.5, "anims" to listOf("walk.glb")),
            "box" to "cube"
        ),
        "camera" to mapOf("pos" to listOf(1.5, 2, -3), "yaw" to 30, "pitch" to -10, "fov" to 70),
        "ambient" to listOf(0.2, 0.2, 0.3),
        "fog" to mapOf("color" to listOf(0.1, 0.1, 0.2), "density" to 0.04),
        "lights" to listOf(
            mapOf("type" to "directional", "dir" to listOf(0, -1, 0.5), "color" to listOf(1, 0.9, 0.8), "intensity" to 2),
            mapOf("type" to "point", "pos" to listOf(0, 3, 0), "color" to listOf(1, 0.5, 0), "range" to 12)
        ),
        "shadows" to mapOf("strength" to 0.5, "size" to 512, "area" to 30),
        "gi" to true,
        "culling" to false,
        "drawDistance" to 80,
        "objects" to listOf(
            mapOf("id" to "w1", "model" to "wall", "pos" to listOf(0, 0, 0)),
            mapOf("id" to "w2", "model" to "wall", "pos" to listOf(2.5, 0, 0.3), "rot" to listOf(0, 45, 0), "scale" to listOf(1, 2, 1)),
            mapOf("id" to "hero1", "model" to "hero", "pos" to listOf(1, 0, 1), "anim" to mapOf("clip" to "idle", "speed" to 1.5, "loop" to true)),
            mapOf(
                "id" to "b1", "model" to "box", "pos" to listOf(0, 1, 0), "visible" to false,
                "material" to mapOf("color" to listOf(1, 0, 0, 0.5), "emissive" to listOf(0.1, 0.1, 0.1), "texture" to "tex/wood.png", "unlit" to true, "specular" to 0.5)
            )
        )
    )

    private fun saved(): Pair<SceneSpec, String> {
        val spec = SceneParser.parse(raw)!!
        val text = SceneFile.toText(SceneFile.toMap("House", spec.models, spec.initial))
        return spec to text
    }

    @Test
    fun aSavedSceneReadsBackAsTheSameScene() {
        val (spec, text) = saved()
        val back = SceneParser.parse(SceneFile.parse("scenes/house.json", text))!!
        assertEquals(spec.models.keys, back.models.keys)
        for ((k, a) in spec.models) {
            val b = back.models[k]!!
            assertEquals(a.key, b.key)
        }
        val a = spec.initial
        val b = back.initial
        assertEquals(a.objects.keys.toList(), b.objects.keys.toList())
        for ((id, o) in a.objects) {
            val p = b.objects[id]!!
            assertEquals(id, o.model, p.model)
            assertEquals(id, o.pos.toList(), p.pos.toList())
            assertEquals(id, o.rot.toList(), p.rot.toList())
            assertEquals(id, o.scale.toList(), p.scale.toList())
            assertEquals(id, o.visible, p.visible)
            assertEquals(id, o.material.color?.toList(), p.material.color?.toList())
            assertEquals(id, o.material.emissive?.toList(), p.material.emissive?.toList())
            assertEquals(id, o.material.texture, p.material.texture)
            assertEquals(id, o.material.unlit, p.material.unlit)
            assertEquals(id, o.material.specular, p.material.specular)
            assertEquals(id, o.anim.cur?.clip, p.anim.cur?.clip)
            assertEquals(id, o.anim.cur?.speed, p.anim.cur?.speed)
        }
        assertEquals(a.camera.pos.toList(), b.camera.pos.toList())
        assertEquals(a.camera.yaw, b.camera.yaw, 0.0001f)
        assertEquals(a.camera.pitch, b.camera.pitch, 0.0001f)
        assertEquals(a.camera.fov, b.camera.fov, 0.0001f)
        assertEquals(a.ambient.toList(), b.ambient.toList())
        assertEquals(a.fog!!.density, b.fog!!.density, 0.0001f)
        assertEquals(a.fog!!.color.toList(), b.fog!!.color.toList())
        assertEquals(a.render, b.render)
    }

    @Test
    fun lightsKeepTheirDirectionColourAndRange() {
        val (spec, text) = saved()
        val back = SceneParser.parse(SceneFile.parse("scenes/house.json", text))!!.initial.lights
        val was = spec.initial.lights
        assertEquals(2, back.size)
        assertTrue(back[0].directional)
        assertFalse(back[1].directional)
        for (i in 0..1) {
            for (j in 0..2) {
                assertEquals(was[i].vector[j], back[i].vector[j], 0.00001f)
                assertEquals(was[i].color[j], back[i].color[j], 0.00001f)
            }
            assertEquals(was[i].range, back[i].range, 0.0001f)
        }
    }

    @Test
    fun theFileSaysItsFormatAndVersion() {
        val (_, text) = saved()
        assertTrue(text.contains("\"format\": \"kb-scene\""))
        assertTrue(text.contains("\"version\": 1"))
        assertTrue(text.contains("\"name\": \"House\""))
    }

    @Test
    fun everyObjectIsOneLineAndNumbersAreShort() {
        val (_, text) = saved()
        val lines = text.lines().filter { it.contains("\"id\":") }
        assertEquals(4, lines.size)
        assertTrue(lines.all { it.trim().startsWith("{") })
        assertTrue(text.contains("\"pos\": [2.5, 0, 0.3]"))
        assertFalse(text.contains("0.30000001"))
        assertFalse(text.contains("-0,"))
        assertFalse(text.contains(".0,") || text.contains(".0]"))
    }

    @Test
    fun theFieldsThatAreNotSceneFieldsAreLeftOut() {
        val text = "{ \"format\": \"kb-scene\", \"version\": 1, \"name\": \"x\", \"map\": \"maps/a.json\", \"ambient\": [1, 1, 1], \"objects\": [] }"
        val m = SceneFile.parse("scenes/x.json", text)!!
        assertEquals(setOf("ambient", "objects"), m.keys)
    }

    @Test
    fun aFileWithoutFormatOrVersionIsStillRead() {
        val m = SceneFile.parse("scenes/x.json", "{ \"objects\": [ { \"id\": \"a\", \"model\": \"cube\" } ] }")
        assertNotNull(m)
        assertEquals(1, SceneParser.parse(m)!!.initial.objects.size)
    }

    @Test
    fun aNewerVersionIsRefusedWithAMessageToUpdate() {
        val problems = ArrayList<String>()
        assertNull(SceneFile.parse("scenes/x.json", "{ \"format\": \"kb-scene\", \"version\": 2 }", problems))
        assertEquals(1, problems.size)
        assertTrue(problems[0].contains("Update the app"))
    }

    @Test
    fun anotherFormatTextThatIsNotJsonAndAListAreRefused() {
        assertNull(SceneFile.parse("scenes/x.json", "{ \"format\": \"kb-map\" }"))
        assertNull(SceneFile.parse("scenes/x.json", "not json"))
        assertNull(SceneFile.parse("scenes/x.json", "[1, 2]"))
    }

    @Test
    fun problemsNameAnUnknownModelAndAMissingOne() {
        val text = "{ \"models\": { \"wall\": \"wall.glb\" }, \"objects\": [ { \"id\": \"a\", \"model\": \"wall\" }, { \"id\": \"b\", \"model\": \"chair\" }, { \"id\": \"c\" }, { \"id\": \"d\", \"model\": \"cube\" } ] }"
        val p = SceneFile.check("scenes/x.json", text)
        assertEquals(2, p.size)
        assertTrue(p[0].contains("\"chair\""))
        assertTrue(p[1].contains("needs a \"model\""))
        assertTrue(SceneFile.check("scenes/x.json", saved().second).isEmpty())
    }

    @Test
    fun aNewSceneFileGetsAFreeName() {
        assertEquals("scenes/house.json", SceneFile.freePath("house", emptyList()))
        assertEquals("scenes/house2.json", SceneFile.freePath("house", listOf("scenes/house.json")))
        assertEquals("scenes/house3.json", SceneFile.freePath("house", listOf("scenes/house.json", "scenes/house2.json")))
        assertEquals("scenes/my_scene_.json", SceneFile.freePath("my scene!", emptyList()))
        assertEquals("scenes/scene.json", SceneFile.freePath("", emptyList()))
    }

    @Test
    fun scenePathsAreTold() {
        assertTrue(SceneFile.isScenePath("scenes/house.json"))
        assertFalse(SceneFile.isScenePath("maps/house.json"))
        assertFalse(SceneFile.isScenePath("scenes/house.txt"))
        assertEquals("house", SceneFile.nameOf("scenes/house.json"))
    }

    @Test
    fun anObjectAddedToTheStateIsInTheFile() {
        val spec = SceneParser.parse(raw)!!
        val state = spec.initial.copy()
        state.objects["new1"] = SceneObject("new1", "wall").also { it.pos = floatArrayOf(4f, 0f, 4f) }
        val back = SceneParser.parse(SceneFile.parse("scenes/x.json", SceneFile.toText(SceneFile.toMap("x", spec.models, state))))!!
        assertEquals(5, back.initial.objects.size)
        assertEquals(listOf(4f, 0f, 4f), back.initial.objects["new1"]!!.pos.toList())
    }
}
