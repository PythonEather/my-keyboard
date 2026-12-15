package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 12.2.0 beta 31: a list of `objects` replaces all objects of a scene, but an id the list names again is read into its old object (SceneObject.recycle)
 * and not into a new one. The scene must look exactly as if every object were new. Plain JVM, no Android classes.
 */
class SceneRecycleTest {
    private fun obj(id: String, vararg kv: Pair<String, Any?>): Map<String, Any?> = mapOf<String, Any?>("id" to id, "model" to "cube") + kv

    private fun text(s: SceneState): String = s.objects.values.joinToString("\n") { o ->
        listOf(o.id, o.model, o.pos.joinToString(","), o.rot.joinToString(","), o.scale.joinToString(","), o.visible, o.material.color?.joinToString(",")).joinToString(" ")
    }

    @Test
    fun anIdNamedAgainKeepsItsObjectAndFieldsLeftOutGoBackToTheDefaults() {
        val s = SceneState()
        s.applyObjectsValue(listOf(obj("a", "pos" to listOf(1.0, 2.0, 3.0), "visible" to false, "scale" to listOf(2.0, 2.0, 2.0)), obj("b")))
        val a1 = s.objects["a"]!!
        val rev1 = a1.rev
        s.applyObjectsValue(listOf(obj("a"), obj("c")))
        assertSame(a1, s.objects["a"])
        assertEquals("a cube 0.0,0.0,0.0 0.0,0.0,0.0 1.0,1.0,1.0 true null\nc cube 0.0,0.0,0.0 0.0,0.0,0.0 1.0,1.0,1.0 true null", text(s))
        assertNull(s.objects["b"])
        assertNotNull(s.objects["c"])
        assertNotEquals(rev1, a1.rev)
        assertEquals(1, SceneParser.lastBuilt)
        assertEquals(1, SceneParser.lastRecycled)
    }

    @Test
    fun theSceneLooksLikeOneBuiltFromNothing() {
        val first = listOf(obj("a", "pos" to listOf(5.0, 5.0, 5.0), "material" to mapOf("color" to "#ff0000")), obj("b", "rot" to listOf(0.0, 90.0, 0.0)))
        val second = listOf(obj("b", "pos" to listOf(1.0, 0.0, 0.0)), obj("a", "scale" to 3.0), obj("d", "visible" to false))
        val recycled = SceneState()
        recycled.applyObjectsValue(first)
        recycled.applyObjectsValue(second)
        val fresh = SceneState()
        fresh.applyObjectsValue(second)
        assertEquals(text(fresh), text(recycled))
        assertEquals(fresh.objects.keys.toList(), recycled.objects.keys.toList())
    }

    @Test
    fun theSharedDefaultsStayZeroAndOneWhenAnObjectIsPatchedLater() {
        val s = SceneState()
        s.applyObjectsValue(listOf(obj("a")))
        s.applyObjectsValue(listOf(obj("a")))
        s.applyObjectsValue(mapOf("a" to mapOf("pos" to listOf(9.0, 9.0, 9.0), "scale" to listOf(4.0, 4.0, 4.0))))
        s.applyObjectsValue(listOf(obj("a"), obj("y")))
        for (id in listOf("a", "y")) {
            val o = s.objects[id]!!
            assertEquals("0.0,0.0,0.0", o.pos.joinToString(","))
            assertEquals("1.0,1.0,1.0", o.scale.joinToString(","))
        }
    }

    @Test
    fun aDuplicateIdIsStillRenamedAndAnEmptyListClearsTheScene() {
        val s = SceneState()
        s.applyObjectsValue(listOf(obj("a"), obj("a"), obj("b")))
        assertEquals(listOf("a", "o1", "b"), s.objects.keys.toList())
        s.applyObjectsValue(listOf(obj("a"), obj("a"), obj("b")))
        assertEquals(listOf("a", "o1", "b"), s.objects.keys.toList())
        s.applyObjectsValue(emptyList<Any>())
        assertEquals(0, s.objects.size)
    }
}
