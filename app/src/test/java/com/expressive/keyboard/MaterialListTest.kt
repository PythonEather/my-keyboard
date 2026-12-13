package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 15, PocketLight Shaders: the model of the material list (MaterialList.kt). */
class MaterialListTest {
    private val path = "scenes/t.json"

    private val scene = """
{
  "format": "kb-scene", "version": 1, "name": "T",
  "models": { "box": "cube" },
  "materials": { "brick": { "color": [1, 0, 0] }, "glow": { "shader": "shaders/pulse.frag" } },
  "objects": [
    { "id": "w1", "model": "box", "pos": [0, 0, 0], "material": "glow" },
    { "id": "w2", "model": "box", "pos": [2, 0, 0], "material": { "shader": "shaders/own.frag" } },
    { "id": "w3", "model": "box", "pos": [4, 0, 0] },
    { "id": "w4", "model": "box", "pos": [6, 0, 0], "material": "brick" }
  ]
}
"""

    private fun failed(block: () -> Unit): Boolean = try { block(); false } catch (e: IllegalArgumentException) { true }

    private fun obj(l: MaterialList.Listing, id: String) = l.objects.first { it.id == id }
    private fun slot(l: MaterialList.Listing, name: String) = l.slots.first { it.name == name }

    @Test fun readListsTheSlotsAndTheObjects() {
        val l = MaterialList.read(path, scene)
        assertEquals(listOf("brick", "glow"), l.slots.map { it.name })
        assertNull(slot(l, "brick").shader)
        assertEquals(1, slot(l, "brick").users)
        assertEquals("shaders/pulse.frag", slot(l, "glow").shader)
        assertEquals(1, slot(l, "glow").users)
        assertEquals(4, l.objectCount)
        assertEquals("glow", obj(l, "w1").slot)
        assertEquals("shaders/pulse.frag", obj(l, "w1").shader)
        assertNull(obj(l, "w2").slot)
        assertEquals("shaders/own.frag", obj(l, "w2").shader)
        assertTrue(obj(l, "w2").ownMaterial)
        assertNull(obj(l, "w3").slot)
        assertNull(obj(l, "w3").shader)
        assertFalse(obj(l, "w3").ownMaterial)
        assertEquals("brick", obj(l, "w4").slot)
        assertNull(obj(l, "w4").shader)
    }

    @Test fun readRefusesWhatIsNotASceneFile() {
        assertTrue(failed { MaterialList.read(path, "not json at all") })
        assertTrue(failed { MaterialList.read(path, "[1, 2]") })
    }

    @Test fun readCountsObjectsPastTheLimit() {
        val sb = StringBuilder("{ \"format\": \"kb-scene\", \"version\": 1, \"objects\": [")
        for (i in 0 until MaterialList.MAX_OBJECTS + 5) { if (i > 0) sb.append(','); sb.append("{ \"id\": \"o$i\", \"model\": \"box\" }") }
        sb.append("] }")
        val l = MaterialList.read(path, sb.toString())
        assertEquals(MaterialList.MAX_OBJECTS, l.objects.size)
        assertEquals(MaterialList.MAX_OBJECTS + 5, l.objectCount)
    }

    @Test fun aShaderIsPutOnAnObjectAndTakenOff() {
        val on = MaterialList.useOnObject(path, scene, "w3", "shaders/a.frag")
        assertEquals("shaders/a.frag", obj(MaterialList.read(path, on.text), "w3").shader)
        val off = MaterialList.useOnObject(path, on.text, "w3", null)
        assertNull(obj(MaterialList.read(path, off.text), "w3").shader)
    }

    @Test fun anObjectThatNamedASlotLetsGoOfItWhenItTakesAShader() {
        val e = MaterialList.useOnObject(path, scene, "w1", "shaders/a.frag")
        val l = MaterialList.read(path, e.text)
        assertNull(obj(l, "w1").slot)
        assertEquals("shaders/a.frag", obj(l, "w1").shader)
        assertEquals(0, slot(l, "glow").users)
        assertEquals("shaders/pulse.frag", slot(l, "glow").shader)
    }

    @Test fun aShaderOnASlotReachesEveryObjectThatNamesIt() {
        val on = MaterialList.useOnSlot(path, scene, "brick", "shaders/a.frag")
        val l = MaterialList.read(path, on.text)
        assertEquals("shaders/a.frag", slot(l, "brick").shader)
        assertEquals("shaders/a.frag", obj(l, "w4").shader)
        val off = MaterialList.useOnSlot(path, on.text, "brick", null)
        val l2 = MaterialList.read(path, off.text)
        assertNull(slot(l2, "brick").shader)
        assertNull(obj(l2, "w4").shader)
    }

    @Test fun aSlotThatIsNotInTheFileIsRefused() {
        assertTrue(failed { MaterialList.useOnSlot(path, scene, "nope", "shaders/a.frag") })
        assertTrue(failed { MaterialList.giveToSlot(path, scene, "w3", "nope") })
    }

    @Test fun aBadShaderNameIsRefused() {
        assertTrue(failed { MaterialList.useOnObject(path, scene, "w3", "main.lua") })
        assertTrue(failed { MaterialList.useOnSlot(path, scene, "brick", "main.lua") })
        assertTrue(failed { MaterialList.newSlot(path, scene, "main.lua") })
    }

    @Test fun anObjectThatIsNotInTheFileIsRefused() {
        assertTrue(failed { MaterialList.useOnObject(path, scene, "nobody", "shaders/a.frag") })
        assertTrue(failed { MaterialList.giveToSlot(path, scene, "nobody", "brick") })
    }

    @Test fun aNewSlotTakesTheFirstFreeName() {
        assertEquals("material2", MaterialList.freshSlotName(listOf("material1", "material3")))
        assertEquals("material1", MaterialList.freshSlotName(emptyList()))
        val r = MaterialList.newSlot(path, scene, "shaders/a.frag")
        assertEquals("material1", r.first)
        val l = MaterialList.read(path, r.second.text)
        assertEquals(3, l.slots.size)
        assertEquals("shaders/a.frag", slot(l, "material1").shader)
        assertEquals(0, slot(l, "material1").users)
    }

    @Test fun anObjectIsGivenToASlot() {
        val e = MaterialList.giveToSlot(path, scene, "w3", "brick")
        val l = MaterialList.read(path, e.text)
        assertEquals("brick", obj(l, "w3").slot)
        assertEquals(2, slot(l, "brick").users)
    }
}
