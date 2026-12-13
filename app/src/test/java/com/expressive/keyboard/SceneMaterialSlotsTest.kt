package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 6, Textures: material slots in a scene file (SceneFile) and the text edits of SceneMaterials. */
class SceneMaterialSlotsTest {
    private val file = """
{
  "format": "kb-scene", "version": 1, "name": "T",
  "models": { "box": "cube" },
  "materials": { "brick": { "texture": "textures/brick.png", "color": [0.8, 0.4, 0.2] } },
  "objects": [
    { "id": "w1", "model": "box", "pos": [0, 0, 0], "material": "brick" },
    { "id": "w2", "model": "box", "pos": [2, 0, 0], "material": { "color": [1, 0, 0], "texture": "textures/old.png" } },
    { "id": "w3", "model": "box", "pos": [4, 0, 0] }
  ]
}
"""

    private fun load(text: String, problems: MutableList<String> = ArrayList()): SceneFile.Loaded = SceneFile.load("scenes/t.json", text, { null }, problems)!!

    private fun state(l: SceneFile.Loaded): SceneState = SceneParser.parse(l.scene)!!.initial

    private fun fails(block: () -> Unit): Boolean = try { block(); false } catch (e: IllegalArgumentException) { true }

    @Test fun aSlotIsReadAndGivenToTheObjectsThatNameIt() {
        val problems = ArrayList<String>()
        val l = load(file, problems)
        assertTrue(problems.toString(), problems.isEmpty())
        assertEquals(setOf("brick"), l.keep.slots.keys)
        assertFalse(l.scene.containsKey("materials"))
        val s = state(l)
        assertEquals("brick", s.objects["w1"]!!.material.slot)
        assertEquals("textures/brick.png", s.objects["w1"]!!.material.texture)
        assertNull(s.objects["w2"]!!.material.slot)
        assertEquals("textures/old.png", s.objects["w2"]!!.material.texture)
        assertNull(s.objects["w3"]!!.material.slot)
    }

    @Test fun savingWritesTheNameAndTheTableBack() {
        val l = load(file)
        val s = state(l)
        val text = SceneFile.toText(SceneFile.toMap("T", SceneParser.parse(l.scene)!!.models, s, l.keep))
        assertTrue(text, text.contains("\"material\": \"brick\""))
        val back = load(text)
        assertEquals(setOf("brick"), back.keep.slots.keys)
        assertEquals("brick", state(back).objects["w1"]!!.material.slot)
        assertEquals("textures/brick.png", state(back).objects["w1"]!!.material.texture)
        assertEquals("textures/old.png", state(back).objects["w2"]!!.material.texture)
    }

    @Test fun anObjectThatWasChangedByHandLetsGoOfItsSlot() {
        val l = load(file)
        val s = state(l)
        s.objects["w1"]!!.apply(mapOf("material" to mapOf("color" to "#ff0000")))
        assertNull(s.objects["w1"]!!.material.slot)
        val text = SceneFile.toText(SceneFile.toMap("T", SceneParser.parse(l.scene)!!.models, s, l.keep))
        val back = state(load(text))
        assertNull(back.objects["w1"]!!.material.slot)
        // it kept the picture it had from the slot, and has the new colour
        assertEquals("textures/brick.png", back.objects["w1"]!!.material.texture)
        assertEquals(1f, back.objects["w1"]!!.material.color!![0], 0.01f)
        assertEquals(0f, back.objects["w1"]!!.material.color!![1], 0.01f)
    }

    @Test fun withSlotsAddsOrReplacesASlot() {
        val l = load(file)
        val extra = SceneMaterial(texture = "textures/grass.png")
        val keep = l.keep.withSlots(mapOf("grass" to extra))
        assertEquals(setOf("brick", "grass"), keep.slots.keys)
        val s = state(l)
        s.objects["w3"]!!.material = extra.copy().also { it.slot = "grass" }
        val text = SceneFile.toText(SceneFile.toMap("T", SceneParser.parse(l.scene)!!.models, s, keep))
        val back = load(text)
        assertEquals("grass", state(back).objects["w3"]!!.material.slot)
        assertEquals("textures/grass.png", state(back).objects["w3"]!!.material.texture)
    }

    @Test fun aFileWithoutSlotsIsWrittenWithoutAMaterialsField() {
        val plain = """{ "format": "kb-scene", "version": 1, "models": { "box": "cube" }, "objects": [ { "id": "a", "model": "box" } ] }"""
        val l = load(plain)
        val text = SceneFile.toText(SceneFile.toMap("T", SceneParser.parse(l.scene)!!.models, state(l), l.keep))
        assertFalse(text, text.contains("materials"))
    }

    @Test fun anUnknownSlotNameIsAProblemAndTheObjectKeepsNoMaterial() {
        val bad = file.replace("\"material\": \"brick\"", "\"material\": \"stone\"")
        val check = SceneFile.check("scenes/t.json", bad)
        assertTrue(check.toString(), check.any { it.contains("material slot \"stone\"") })
        val problems = ArrayList<String>()
        val l = load(bad, problems)
        assertTrue(problems.toString(), problems.any { it.contains("\"stone\"") })
        assertNull(state(l).objects["w1"]!!.material.slot)
    }

    @Test fun aGoodFileHasNoProblems() {
        assertEquals(emptyList<String>(), SceneFile.check("scenes/t.json", file))
    }

    // ---- SceneMaterials: text edits

    @Test fun aPictureGoesOntoAnObject() {
        val e = SceneMaterials.setObjectTexture("scenes/t.json", file, "w3", "textures/a.png")
        val s = state(load(e.text))
        assertEquals("textures/a.png", s.objects["w3"]!!.material.texture)
        assertEquals("textures/brick.png", s.objects["w1"]!!.material.texture)
        assertEquals("brick", s.objects["w1"]!!.material.slot)
        assertTrue(e.summary, e.summary.startsWith("w3 now has textures/a.png"))
    }

    @Test fun anObjectOfASlotTakesTheSlotsValuesAndLetsGo() {
        val e = SceneMaterials.setObjectTexture("scenes/t.json", file, "w1", "textures/a.png")
        val l = load(e.text)
        val s = state(l)
        assertNull(s.objects["w1"]!!.material.slot)
        assertEquals("textures/a.png", s.objects["w1"]!!.material.texture)
        assertEquals(0.8f, s.objects["w1"]!!.material.color!![0], 0.01f)
        // the slot itself did not change
        assertEquals("textures/brick.png", l.keep.slots["brick"]!!.texture)
        assertTrue(e.summary, e.summary.contains("let go of the material slot \"brick\""))
    }

    @Test fun noPictureAndTheModelsOwnPicture() {
        val none = state(load(SceneMaterials.setObjectTexture("scenes/t.json", file, "w2", "").text))
        assertEquals("", none.objects["w2"]!!.material.texture)
        val own = state(load(SceneMaterials.setObjectTexture("scenes/t.json", file, "w2", null).text))
        assertNull(own.objects["w2"]!!.material.texture)
        assertEquals(1f, own.objects["w2"]!!.material.color!![0], 0.01f)
    }

    @Test fun anObjectTheFileDoesNotListIsRefused() {
        assertTrue(fails { SceneMaterials.setObjectTexture("scenes/t.json", file, "nope", "textures/a.png") })
        assertTrue(fails { SceneMaterials.setObjectTexture("scenes/t.json", "not json", "w1", "textures/a.png") })
    }

    @Test fun aNewSlotIsMadeAndGivenToObjects() {
        val e = SceneMaterials.setSlot("scenes/t.json", file, "grass", mapOf("texture" to "textures/grass.png"), listOf("w3", "w2"))
        val l = load(e.text)
        assertEquals(setOf("brick", "grass"), l.keep.slots.keys)
        val s = state(l)
        assertEquals("grass", s.objects["w3"]!!.material.slot)
        assertEquals("grass", s.objects["w2"]!!.material.slot)
        // what w2 had of its own is replaced by the slot
        assertEquals("textures/grass.png", s.objects["w2"]!!.material.texture)
        assertEquals("brick", s.objects["w1"]!!.material.slot)
        assertTrue(e.summary, e.summary.startsWith("Made the material slot \"grass\""))
    }

    @Test fun aChangedSlotKeepsTheFieldsThatWereNotSent() {
        val e = SceneMaterials.setSlot("scenes/t.json", file, "brick", mapOf("shininess" to 64f), emptyList())
        val l = load(e.text)
        assertEquals("textures/brick.png", l.keep.slots["brick"]!!.texture)
        assertEquals(64f, l.keep.slots["brick"]!!.shininess!!, 0.01f)
        assertEquals(64f, state(l).objects["w1"]!!.material.shininess!!, 0.01f)
        assertTrue(e.summary, e.summary.startsWith("Changed the material slot \"brick\""))
    }

    @Test fun theTableIsPlacedAfterModelsTheFirstTime() {
        val plain = """{ "format": "kb-scene", "version": 1, "models": { "box": "cube" }, "camera": { "pos": [0, 1, 5] }, "objects": [ { "id": "a", "model": "box" } ] }"""
        val text = SceneMaterials.setSlot("scenes/t.json", plain, "red", mapOf("color" to listOf(1f, 0f, 0f)), listOf("a")).text
        assertTrue(text, text.indexOf("\"models\"") < text.indexOf("\"materials\""))
        assertTrue(text, text.indexOf("\"materials\"") < text.indexOf("\"camera\""))
        assertTrue(text, text.contains("\"material\": \"red\""))
    }

    @Test fun badSlotNamesAndMissingObjectsAreRefused() {
        assertTrue(fails { SceneMaterials.setSlot("scenes/t.json", file, "bad name", mapOf("texture" to "x.png"), emptyList()) })
        assertTrue(fails { SceneMaterials.setSlot("scenes/t.json", file, "", emptyMap(), emptyList()) })
        assertTrue(fails { SceneMaterials.setSlot("scenes/t.json", file, "ok", mapOf("texture" to "x.png"), listOf("nope")) })
        assertTrue(SceneMaterials.slotNameOk("brick_2-b"))
    }

    @Test fun describeListsSlotsAndObjects() {
        val said = SceneMaterials.describe("scenes/t.json", file, { null }, { it == "textures/brick.png" }, 50)
        assertTrue(said, said.contains("Material slots (1):"))
        assertTrue(said, said.contains("brick: picture textures/brick.png"))
        assertTrue(said, said.contains("used by 1 object)"))
        assertTrue(said, said.contains("w1: slot brick, picture textures/brick.png"))
        assertTrue(said, said.contains("w2: picture textures/old.png (not in the project)"))
        assertTrue(said, said.contains("Objects: 3; 2 with a picture or a slot, 1 without."))
        assertNotNull(said)
    }
}
