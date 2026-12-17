package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 alpha 17: the instanced programs and the layout of an instance. Nothing here needs a phone. */
class Scene3dInstancingTest {
    private val locRe = Regex("layout\\(location = (\\d+)\\) in (\\w+) (\\w+);")

    @Test
    fun instancedFragmentShaderUsesOnlyVersion300Words() {
        val f = Scene3dShaders.instFrag()
        assertTrue(f.startsWith("#version 300 es\n"))
        assertFalse(f.contains("gl_FragColor"))
        assertFalse(f.contains("texture2D"))
        assertFalse(f.contains("varying"))
        assertFalse(f.contains("uniform vec4 uColor"))
        assertFalse(f.contains("uEmissive"))
        assertFalse(f.contains("uSpec"))
        assertTrue(f.contains("flat in vec4 vColor;"))
        assertTrue(f.contains("flat in vec3 vEmissive;"))
        assertTrue(f.contains("flat in vec2 vSpec;"))
        assertTrue(f.contains("out vec4 fragColor;"))
        assertTrue(f.contains("fragColor = vec4("))
    }

    @Test
    fun fastShadowVariantOnlyAddsOneDefine() {
        // beta 22: with the switch off the text is the plain one; with it on, the only difference is the define that picks the one-read branch
        assertEquals(Scene3dShaders.FRAG, Scene3dShaders.frag(false))
        assertFalse(Scene3dShaders.FRAG.contains("#define FAST_SHADOW"))
        val fast = Scene3dShaders.frag(true)
        assertTrue(fast.contains("#define FAST_SHADOW"))
        assertEquals(Scene3dShaders.FRAG, fast.replace("\n#define FAST_SHADOW", ""))
        val inst = Scene3dShaders.instFrag(true)
        assertTrue(inst.startsWith("#version 300 es\n"))
        assertTrue(inst.contains("#define FAST_SHADOW"))
        assertFalse(Scene3dShaders.instFrag().contains("#define FAST_SHADOW"))
    }

    @Test
    fun instancedFragmentShaderKeepsTheLightingOfThePlainOne() {
        // everything but the words above is the same text, so a lighting change made in FRAG reaches both programs
        val plain = Scene3dShaders.FRAG.lines().filter { it.contains("pow(") || it.contains("sunShadow") || it.contains("smoothstep") }
        val inst = Scene3dShaders.instFrag().lines().map { it.replace("vSpec", "uSpec") }
        for (line in plain) assertTrue("missing: $line", inst.contains(line))
    }

    @Test
    fun instancedDepthShaderWritesItsOwnOutput() {
        val f = Scene3dShaders.instDepthFrag()
        assertTrue(f.startsWith("#version 300 es\n"))
        assertFalse(f.contains("gl_FragColor"))
        assertTrue(f.contains("out vec4 fragColor;"))
    }

    @Test
    fun shaderAttributeNumbersAreTheLayoutNumbers() {
        val found = locRe.findAll(Scene3dShaders.instVert()).associate { it.groupValues[3] to it.groupValues[1].toInt() }
        assertEquals(0, found["aPos"])
        assertEquals(1, found["aNormal"])
        assertEquals(2, found["aUv"])
        for (k in 0 until 4) assertEquals(InstanceLayout.LOC_MODEL + k, found["iM$k"])
        for (k in 0 until 3) assertEquals(InstanceLayout.LOC_NORMAL + k, found["iN$k"])
        assertEquals(InstanceLayout.LOC_COLOR, found["iColor"])
        assertEquals(InstanceLayout.LOC_EM_SPEC, found["iEmSpec"])
        assertEquals(InstanceLayout.LOC_SHININESS, found["iShin"])
        // the numbers the renderer binds are exactly the instance attributes of the shader
        assertEquals(InstanceLayout.LOCS.toSet(), found.filterKeys { it.startsWith("i") }.values.toSet())
    }

    @Test
    fun theAttributesCoverAnInstanceExactlyOnce() {
        val used = BooleanArray(InstanceLayout.FLOATS)
        for (k in InstanceLayout.LOCS.indices) {
            for (j in 0 until InstanceLayout.SIZES[k]) {
                val at = InstanceLayout.OFFSETS[k] + j
                assertFalse("float $at used twice", used[at])
                used[at] = true
            }
        }
        assertTrue(used.all { it })
        assertEquals(InstanceLayout.FLOATS * 4, InstanceLayout.BYTES)
        // 16 attribute numbers are the least an OpenGL ES 3.0 phone has
        assertTrue(InstanceLayout.LOCS.max() < 16)
    }

    @Test
    fun anInstanceIsPackedWhereTheAttributesReadIt() {
        val model = FloatArray(16) { 1f + it }
        val normal = FloatArray(9) { 100f + it }
        val dst = FloatArray(InstanceLayout.FLOATS * 3)
        InstanceLayout.write(dst, InstanceLayout.FLOATS, model, normal, floatArrayOf(0.1f, 0.2f, 0.3f, 0.4f), floatArrayOf(0.5f, 0.6f, 0.7f), 0.8f, 32f)
        val b = InstanceLayout.FLOATS
        for (i in 0 until 16) assertEquals(model[i], dst[b + InstanceLayout.OFF_MODEL + i], 0f)
        for (i in 0 until 9) assertEquals(normal[i], dst[b + InstanceLayout.OFF_NORMAL + i], 0f)
        assertEquals(0.1f, dst[b + InstanceLayout.OFF_COLOR], 0f)
        assertEquals(0.4f, dst[b + InstanceLayout.OFF_COLOR + 3], 0f)
        assertEquals(0.5f, dst[b + InstanceLayout.OFF_EM_SPEC], 0f)
        assertEquals(0.7f, dst[b + InstanceLayout.OFF_EM_SPEC + 2], 0f)
        assertEquals(0.8f, dst[b + InstanceLayout.OFF_EM_SPEC + 3], 0f)
        assertEquals(32f, dst[b + InstanceLayout.OFF_SHININESS], 0f)
        // the neighbours are untouched
        assertEquals(0f, dst[b - 1], 0f)
        assertEquals(0f, dst[2 * b], 0f)
    }

    @Test
    fun withoutPreferencesTheSceneKeepsTheOldLimit() {
        // a test has no preferences, so the limit is the old one; the app, with the switch on, gets the raised one
        assertEquals(SceneParser.MAX_OBJECTS, SceneParser.limit())
        assertEquals(256, SceneParser.MAX_OBJECTS)
        assertEquals(4096, SceneParser.MAX_OBJECTS_INSTANCED)
        assertEquals(1024, SceneParser.MAX_MODELS)
    }
}
