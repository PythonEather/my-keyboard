package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 11, PocketLight Shaders: the file name rule, the text check, the built fragment shader and the error line numbers. */
class ShaderHookTest {
    private val good = """
        vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time) {
          float pulse = 0.5 + 0.5 * sin(time * 3.0);
          return vec4(mix(base.rgb, vec3(1.0, 0.3, 0.1), pulse * 0.6), base.a);
        }
    """.trimIndent()

    @Test fun cleanPathAcceptsProjectShaderFilesOnly() {
        assertEquals("shaders/pulse.frag", ShaderHook.cleanPath("shaders/pulse.frag"))
        assertEquals("a.glsl", ShaderHook.cleanPath("  a.glsl "))
        assertEquals("shaders/A.FRAG", ShaderHook.cleanPath("shaders/A.FRAG"))
        assertNull(ShaderHook.cleanPath(""))
        assertNull(ShaderHook.cleanPath("../x.frag"))
        assertNull(ShaderHook.cleanPath("/abs/x.frag"))
        assertNull(ShaderHook.cleanPath("shaders\\x.frag"))
        assertNull(ShaderHook.cleanPath("main.lua"))
        assertNull(ShaderHook.cleanPath("shaders/noext"))
    }

    @Test fun aGoodShaderPassesTheCheck() {
        val r = ShaderHook.check(good)
        assertTrue(r.errors.toString(), r.ok)
        assertTrue(r.warnings.isEmpty())
        assertTrue(r.text("shaders/pulse.frag").contains("looks right"))
    }

    @Test fun theThingsThatAreCertainlyWrongAreErrors() {
        assertFalse(ShaderHook.check("").ok)
        assertFalse(ShaderHook.check("   \n").ok)
        assertTrue(ShaderHook.check("#version 300 es\n$good").errors.any { it.contains("#version") })
        assertTrue(ShaderHook.check("void main() { }\n$good").errors.any { it.contains("main") })
        assertTrue(ShaderHook.check("uniform float uTime;\n$good").errors.any { it.contains("uTime") })
        assertTrue(ShaderHook.check("float f(float x) { return x; }").errors.any { it.contains("shade") })
        assertTrue(ShaderHook.check(good + "\n}").errors.any { it.contains("braces") })
        assertTrue(ShaderHook.check(good + " ".repeat(ShaderHook.MAX_CHARS)).errors.any { it.contains("limit") })
    }

    @Test fun wordsInCommentsDoNotCount() {
        val commented = "// void main() and #version are not used here\n/* uniform float uTime; */\n$good"
        assertTrue(ShaderHook.check(commented).ok)
        // shade only inside a comment is the same as no shade
        assertFalse(ShaderHook.check("// vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time)\nfloat f() { return 1.0; }").ok)
    }

    @Test fun precisionWordsInTheSignatureAreAccepted() {
        val withPrecision = "highp vec4 shade(in mediump vec4 base, vec3 world, lowp vec3 normal, vec2 uv, float time) { return base; }"
        assertTrue(ShaderHook.check(withPrecision).ok)
    }

    @Test fun highpAndDiscardAreWarningsNotErrors() {
        val r = ShaderHook.check("vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time) { highp float x = 1.0; if (x > 2.0) discard; return base; }")
        assertTrue(r.ok)
        assertEquals(2, r.warnings.size)
        assertTrue(r.text("a.frag").contains("Warning:"))
    }

    private fun shade(body: String) = "vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time) { $body return base; }"

    @Test fun slowThingsAreWarnings() {
        fun warns(code: String, word: String) {
            val r = ShaderHook.check(code)
            assertTrue(r.errors.toString(), r.ok)
            assertTrue(r.warnings.toString(), r.warnings.any { it.contains(word) })
        }
        warns(shade("for (int i = 0; i < 4; i++) { base.r += 0.1; }"), "loop")
        warns(shade("base.r = sin(time) + cos(time);"), "sin, cos")
        warns("float kbNoise(vec2 p) { return p.x; }\n" + shade("base.r = kbNoise(uv);"), "Noise")
        warns(shade("base = texture2D(uTex, uv) + texture2D(uTex, uv * 2.0);"), "texture2D")
    }

    @Test fun oneSinAndAnUnusedNoiseHelperAreQuiet() {
        assertTrue(ShaderHook.check(shade("base.r = sin(time);")).warnings.isEmpty())
        assertTrue(ShaderHook.check("float kbNoise(vec2 p) { return p.x; }\n" + shade("")).warnings.isEmpty())
    }

    @Test fun buildPutsTheFileBeforeMainAndTheCallBeforeTheAlphaTest() {
        val b = ShaderHook.build(good, false)
        val t = b.text
        assertEquals(1, Regex("uniform float uTime;").findAll(t).count())
        val fileAt = t.indexOf("vec4 shade(")
        val mainAt = t.indexOf("void main() {")
        val callAt = t.indexOf("base = shade(base, vWorld, vNormal, vUv, uTime);")
        val alphaAt = t.indexOf("if (base.a < uAlphaCut) discard;")
        assertTrue(fileAt in 1 until mainAt)
        assertTrue(callAt > mainAt)
        assertTrue(alphaAt > callAt)
        assertFalse(t.contains("#define FAST_SHADOW"))
    }

    @Test fun buildKeepsTheCheapSunShadowSwitch() {
        assertTrue(ShaderHook.build(good, true).text.contains("#define FAST_SHADOW"))
    }

    @Test fun errorLinesGoBackToTheLinesOfTheShaderFile() {
        val b = ShaderHook.build(good, false)
        val lines = b.text.lines()
        val first = lines.indexOfFirst { it.startsWith("vec4 shade(") }   // 0-based, the driver counts from 1
        assertTrue(first > 0)
        assertEquals("ERROR line 1: boo", ShaderHook.explain("ERROR: 0:${first + 1}: boo", b.offset))
        assertEquals("ERROR line 3: x", ShaderHook.explain("ERROR: 0:${first + 3}: x", b.offset))
        val own = ShaderHook.explain("ERROR: 0:2: y", b.offset)
        assertTrue(own, own.contains("engine's own part"))
        assertEquals("", ShaderHook.explain("  \n", b.offset))
    }

    @Test fun theBuiltShaderHasItsHookLineOnlyOnce() {
        val t = ShaderHook.build(good, false).text
        assertNotNull(t)
        assertEquals(1, Regex("if \\(base\\.a < uAlphaCut\\) discard;").findAll(t).count())
    }
}
