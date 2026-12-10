package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 67: the sky setting of a scene. */
class SkyboxTest {
    @Test
    fun offByDefaultAndTrueTurnsItOn() {
        assertFalse(SceneRender().skybox)
        val r = SceneRender().apply(mapOf("skybox" to true))
        assertTrue(r.skybox)
        assertEquals(SkyPresets.DAY.top, r.skyTop)
        assertFalse(r.apply(mapOf("skybox" to false)).skybox)
    }

    @Test
    fun aPresetNameAndATableOfColours() {
        val n = SceneRender().apply(mapOf("skybox" to "Sunset"))
        assertTrue(n.skybox)
        assertEquals(SkyPresets.SUNSET.horizon, n.skyHorizon)
        val t = SceneRender().apply(mapOf("skybox" to mapOf("preset" to "night", "top" to "#ff0000", "sun" to false)))
        assertEquals(SkyPresets.NIGHT.horizon, t.skyHorizon)
        assertEquals(1f, t.skyTop[0], 0.001f)
        assertFalse(t.skySun)
        assertFalse(SceneRender().apply(mapOf("skybox" to "nonsense")).skybox)
    }

    @Test
    fun otherKeysLeaveTheSkyAlone() {
        val r = SceneRender().apply(mapOf("skybox" to "night")).apply(mapOf("shadows" to true))
        assertTrue(r.skybox)
        assertEquals(SkyPresets.NIGHT.top, r.skyTop)
    }

    @Test
    fun theSkyIsWrittenToASceneFileAndReadBack() {
        val spec = SceneParser.parse(mapOf("skybox" to "overcast", "objects" to listOf(mapOf("id" to "a", "model" to "cube"))))!!
        assertTrue(spec.initial.render.skybox)
        val text = SceneFile.toText(SceneFile.toMap("S", spec.models, spec.initial))
        assertTrue(text.contains("\"skybox\""))
        val back = SceneParser.parse(SceneFile.parse("scenes/s.json", text)!!)!!
        assertTrue(back.initial.render.skybox)
        assertEquals(SkyPresets.OVERCAST.horizon, back.initial.render.skyHorizon)
        // a scene without a sky writes no key
        val none = SceneParser.parse(mapOf("objects" to listOf(mapOf("id" to "a", "model" to "cube"))))!!
        assertFalse(SceneFile.toText(SceneFile.toMap("S", none.models, none.initial)).contains("skybox"))
    }

    @Test
    fun fogCanBeTurnedOffByAPatch() {
        val spec = SceneParser.parse(mapOf("fog" to mapOf("density" to 0.02), "objects" to listOf(mapOf("id" to "a", "model" to "cube"))))!!
        assertNotNull(spec.initial.fog)
        val st = spec.initial.copy()
        st.applyScene(mapOf("fog" to null))
        assertEquals(null, st.fog)
    }

    @Test
    fun presetsHaveThreeColoursEach() {
        for (p in SkyPresets.all) {
            assertEquals(3, p.top.size); assertEquals(3, p.horizon.size); assertEquals(3, p.bottom.size); assertEquals(3, p.fog.size)
        }
        assertEquals(4, SkyPresets.all.size)
    }
}
