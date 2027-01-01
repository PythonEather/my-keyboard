package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 66: the object library. */
class ObjectLibraryTest {
    @Test
    fun everyItemIsMadeOfBasicShapesAndSitsOnTheGround() {
        assertTrue(ObjectLibrary.items.size >= 12)
        for (it in ObjectLibrary.items) {
            assertTrue(it.key, it.parts.isNotEmpty())
            assertTrue(it.key, it.parts.size <= 12)
            for (p in it.parts) {
                assertTrue(it.key + " " + p.model, p.model in Primitives.NAMES)
                assertTrue(it.key, p.scale.all { s -> s > 0f })
            }
            // the lowest upright part is at the ground (slanted parts, a ramp or a roof, and wheels turned on their side are left out)
            val upright = it.parts.filter { p -> p.rot[0] == 0f && p.rot[2] == 0f }
            if (upright.isNotEmpty()) {
                val low = upright.minOf { p -> if (p.model == SceneSprites.MODEL) p.pos[1] else p.pos[1] - p.scale[1] / 2f }
                assertTrue(it.key + " " + low, low > -0.06f && low < 0.3f)
            }
            assertTrue(it.key, it.height >= 0.29f)
        }
        assertEquals(ObjectLibrary.items.size, ObjectLibrary.items.map { it.key }.toSet().size)
    }

    @Test
    fun placedPartsAreReadableByTheSceneParser() {
        val item = ObjectLibrary.byKey("house")!!
        val placed = ObjectLibrary.place(item, "house1", floatArrayOf(10f, 0f, -4f))
        assertEquals(item.parts.size, placed.size)
        val raw = mapOf("objects" to placed.map { (id, f) -> LinkedHashMap(f).also { m -> m["id"] = id } })
        val spec = SceneParser.parse(raw)!!
        assertEquals(item.parts.size, spec.initial.objects.size)
        val wall = spec.initial.objects["house1_1"]!!
        assertEquals(10f, wall.pos[0], 0.0001f)
        assertEquals(1.3f, wall.pos[1], 0.0001f)
        assertEquals(-4f, wall.pos[2], 0.0001f)
        assertNotNull(wall.material.color)
    }

    @Test
    fun aTurnMovesThePartsRoundTheCentre() {
        val item = ObjectLibrary.byKey("fence")!!
        val a = ObjectLibrary.place(item, "f", floatArrayOf(0f, 0f, 0f), 0f)
        val b = ObjectLibrary.place(item, "f", floatArrayOf(0f, 0f, 0f), 90f)
        // the first post is at x = -2: a quarter turn puts it on the z axis
        val pa = a["f_1"]!!["pos"] as List<*>
        val pb = b["f_1"]!!["pos"] as List<*>
        assertEquals(-2f, (pa[0] as Number).toFloat(), 0.0001f)
        assertEquals(0f, (pb[0] as Number).toFloat(), 0.0001f)
        assertEquals(2f, Math.abs((pb[2] as Number).toFloat()), 0.0001f)
        assertEquals(90f, ((b["f_1"]!!["rot"]) as List<*>)[1].let { (it as Number).toFloat() }, 0.0001f)
        assertNull(a["f_1"]!!["rot"])
    }

    @Test
    fun theBaseNameSkipsWhatIsTaken() {
        val tree = ObjectLibrary.byKey("tree")!!
        assertEquals("tree1", ObjectLibrary.freeBase(tree) { false })
        assertEquals("tree3", ObjectLibrary.freeBase(tree) { it == "tree1_1" || it == "tree2_2" })
    }
}
