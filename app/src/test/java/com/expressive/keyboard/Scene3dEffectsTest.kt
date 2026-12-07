package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Scene3dEffectsTest {
    @Test
    fun effectsAreOffUntilAskedForAndAPatchKeepsTheRest() {
        assertFalse(SceneRender().shadows || SceneRender().gi || SceneRender().culling)
        val a = SceneRender().apply(mapOf("shadows" to mapOf("area" to 50, "size" to 9000), "culling" to true))
        assertTrue(a.shadows && a.culling)
        assertEquals(2048, a.shadowSize)
        val b = a.apply(mapOf("gi" to true))
        assertTrue(b.shadows && b.gi)
        assertFalse(b.apply(mapOf("shadows" to false)).shadows)
    }

    @Test
    fun theSunSeesTheFocusInTheMiddleAndNearerThingsInFront() {
        val m = SceneEffects.sunMatrix(floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, 0f, 0f), 10f, 1024)
        fun at(x: Float, y: Float, k: Int) = m[k] * x + m[4 + k] * y + m[12 + k]
        assertEquals(0f, at(0f, 0f, 0), 0.01f)
        assertEquals(0f, at(0f, 0f, 1), 0.01f)
        assertTrue(at(0f, 5f, 2) < at(0f, 0f, 2))
    }

    @Test
    fun onlyBoxesOutsideTheViewAreCulled() {
        val one = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        assertTrue(SceneEffects.visible(one, one, floatArrayOf(-0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f), 0f))
        assertFalse(SceneEffects.visible(one, one, floatArrayOf(3f, 0f, 0f, 4f, 1f, 0.5f), 0f))
        assertTrue(SceneEffects.visible(one, one, floatArrayOf(-9f, -9f, -9f, 9f, 9f, 9f), 0f))
    }

    @Test
    fun theLeftOverEffectsParseAndAreOffByDefault() {
        assertFalse(SceneRender().ao || SceneRender().autoQuality || SceneRender().shadowBaked)
        val r = SceneRender().apply(mapOf("ao" to true, "autoQuality" to true, "shadows" to mapOf("baked" to true)))
        assertTrue(r.ao && r.autoQuality && r.shadowBaked)
    }

    @Test
    fun cullingSaidEitherWayIsRememberedAndDrawDistanceIsClamped() {
        assertFalse(SceneRender().cullingSet)
        assertEquals(0f, SceneRender().drawDistance, 0f)
        val off = SceneRender().apply(mapOf("culling" to false))
        assertTrue(off.cullingSet && !off.culling)
        val on = SceneRender().apply(mapOf("culling" to true))
        assertTrue(on.cullingSet && on.culling)
        assertEquals(120f, SceneRender().apply(mapOf("drawDistance" to 120)).drawDistance, 0f)
        assertEquals(0f, SceneRender().apply(mapOf("drawDistance" to -5)).drawDistance, 0f)
        assertEquals(100000f, SceneRender().apply(mapOf("drawDistance" to 1e9)).drawDistance, 0f)
        // a patch that does not name the key keeps what was set
        val kept = SceneRender().apply(mapOf("drawDistance" to 80, "culling" to false)).apply(mapOf("shadows" to true))
        assertTrue(kept.drawDistance == 80f && kept.cullingSet)
    }

    @Test
    fun slowFramesLowerTheQualityAndPausesDoNot() {
        val q = AutoQuality()
        repeat(100) { q.frame(1000f, 33f) }
        assertEquals(0, q.level)
        repeat(100) { q.frame(60f, 33f) }
        assertEquals(2, q.level)
        repeat(600) { q.frame(33f, 33f) }
        assertEquals(1, q.level)
    }

    @Test
    fun aMirroredPointIsAsFarBelowThePlane() {
        val one = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 5f, 0f, 1f)
        assertEquals(-3f, SceneEffects.mirrored(one, 1f)[13], 0.001f)
    }
}
