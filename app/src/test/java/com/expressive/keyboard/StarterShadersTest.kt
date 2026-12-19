package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 75: the starter shaders pass the text check, build, and are the same text as docs/shaders. */
class StarterShadersTest {
    @Test fun everyStarterPassesTheCheckAndBuilds() {
        for (n in StarterShaders.NAMES) {
            val code = StarterShaders.text(n)
            assertNotNull(n, code)
            val r = ShaderHook.check(code!!)
            assertTrue(n + ": " + r.errors, r.ok)
            val t = ShaderHook.build(code, false).text
            assertTrue(n, t.contains("spec += shadeLight("))
            assertTrue(n, t.contains("col = shadeFinish("))
        }
        assertNull(StarterShaders.text("glass"))
    }

    @Test fun pbrLiteAsksForTheNormalMapAndTheEnvironment() {
        val t = ShaderHook.build(StarterShaders.text("pbr_lite")!!, false).text
        assertTrue(t.contains("uNormalMap"))
        assertTrue(t.contains("vec3 kbEnv("))
    }

    @Test fun theDocsFilesHoldTheSameText() {
        for (n in StarterShaders.NAMES) {
            val f = java.io.File("../docs/shaders/$n.frag")
            if (f.exists()) assertEquals(n, StarterShaders.text(n), f.readText())
        }
    }
}
