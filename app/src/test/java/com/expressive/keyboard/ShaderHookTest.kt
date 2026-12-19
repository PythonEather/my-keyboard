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

    // 12.2.0 beta 75: shadeLight and shadeFinish
    private val lightOnly = "vec3 shadeLight(vec3 base, vec3 normal, vec3 view, vec3 light, vec3 lightColor, float atten) { return base * lightColor * atten; }"
    private val finishOnly = "vec3 shadeFinish(vec3 base, vec3 lit, vec3 normal, vec3 view, float time) { return lit + base * time; }"

    @Test fun aFileWithOnlyShadeLightOrShadeFinishPassesTheCheck() {
        assertTrue(ShaderHook.check(lightOnly).ok)
        assertTrue(ShaderHook.check(finishOnly).ok)
        assertFalse(ShaderHook.check("vec3 shadeLight(vec3 a) { return a; }").ok)
    }

    @Test fun shadeLightReplacesTheBuiltInLightSumAndNoShadeCallIsMade() {
        val t = ShaderHook.build(lightOnly, false).text
        assertTrue(t.contains("spec += shadeLight(base.rgb, N, V, L, uLightCol[i].rgb, att);"))
        assertFalse(t.contains("lit += uLightCol[i].rgb * (nl * att);"))
        assertFalse(t.contains("base = shade(base"))
        assertFalse(t.contains("shadeFinish("))
    }

    @Test fun shadeFinishIsCalledBeforeTheReflectionAndTheOldShadeStillWorks() {
        val t = ShaderHook.build(finishOnly + "\n" + good, false).text
        val finishAt = t.indexOf("col = shadeFinish(base.rgb, col, N, V, uTime);")
        val reflectAt = t.indexOf("if (uReflect > 0.0 && uUnlit < 0.5) {")
        assertTrue(finishAt in 1 until reflectAt)
        assertTrue(t.contains("base = shade(base, vWorld, vNormal, vUv, uTime);"))
        assertTrue(t.contains("lit += uLightCol[i].rgb * (nl * att);"))
    }

    @Test fun theTimeArgumentOfShadeFinishKeepsTheSceneDrawing() {
        assertTrue(ShaderHook.usesTime(finishOnly))
        assertFalse(ShaderHook.usesTime(finishOnly.replace(" + base * time", "")))
    }

    // 12.2.0 beta 75: normal map and environment picture
    private val normalFile = "// kb: normalmap\n" + lightOnly

    @Test fun theNormalMapLineMakesTheEngineDeclareAndApplyTheMap() {
        val t = ShaderHook.build(normalFile, false).text
        assertTrue(t.startsWith("#extension GL_OES_standard_derivatives : enable"))
        assertEquals(1, Regex("uniform sampler2D uNormalMap;").findAll(t).count())
        assertEquals(1, Regex("uniform float uHasNormalMap;").findAll(t).count())
        val helperAt = t.indexOf("vec3 kbNormalMap(")
        val fileAt = t.indexOf("// ---- shader file ----")
        val bendAt = t.indexOf("if (uHasNormalMap > 0.5) N = kbNormalMap(N, vWorld, vUv);")
        val lightAt = t.indexOf("spec += shadeLight(")
        assertTrue(helperAt in 1 until fileAt)
        assertTrue(bendAt > fileAt && bendAt < lightAt)
        assertTrue(t.indexOf("if (!gl_FrontFacing) N = -N;") < bendAt)
    }

    @Test fun aFileWithoutTheLineHasNoNormalMapAndNoExtension() {
        val t = ShaderHook.build(lightOnly, false).text
        assertFalse(t.contains("#extension"))
        assertFalse(t.contains("uNormalMap"))
        assertFalse(t.contains("uEnvMap"))
    }

    @Test fun theEnvironmentPictureIsDeclaredWhenTheFileUsesIt() {
        val code = "vec3 shadeFinish(vec3 base, vec3 lit, vec3 normal, vec3 view, float time) { return lit + kbEnv(reflect(-view, normal), 0.5); }"
        val t = ShaderHook.build(code, false).text
        assertEquals(1, Regex("uniform sampler2D uEnvMap;").findAll(t).count())
        assertTrue(t.indexOf("vec3 kbEnv(") in 1 until t.indexOf("// ---- shader file ----"))
        assertFalse(t.contains("#extension"))
    }

    @Test fun theLinesOfTheFileStayRightWithTheHelpers() {
        val b = ShaderHook.build(normalFile, false)
        val lines = b.text.lines()
        val shaderLine = lines.indexOfFirst { it.startsWith("vec3 shadeLight(") } + 1
        assertEquals(2, shaderLine - b.offset)   // the file's first line is the comment, the function is its line 2
    }

    @Test fun ownDeclarationsOfTheEngineNamesAreErrors() {
        assertTrue(ShaderHook.check("uniform sampler2D uNormalMap;\n$lightOnly").errors.any { it.contains("uNormalMap") })
        assertTrue(ShaderHook.check("uniform float uHasEnvMap;\n$lightOnly").errors.any { it.contains("uEnvMap") })
        assertTrue(ShaderHook.check(normalFile).ok)
    }

    @Test fun theCubeMapIsDeclaredWithTheEnvironmentPicture() {
        val code = "vec3 shadeFinish(vec3 base, vec3 lit, vec3 normal, vec3 view, float time) { return lit + kbEnv(reflect(-view, normal), 0.5); }"
        val t = ShaderHook.build(code, false).text
        assertEquals(1, Regex("uniform samplerCube uEnvCube;").findAll(t).count())
        assertEquals(1, Regex("uniform float uHasEnvCube;").findAll(t).count())
        assertTrue(t.contains("textureCube(uEnvCube,"))
        assertTrue(t.indexOf("uniform samplerCube uEnvCube;") < t.indexOf("vec3 kbEnv("))
    }

    @Test fun aFileWithoutKbEnvHasNoCubeSampler() {
        assertFalse(ShaderHook.build(lightOnly, false).text.contains("uEnvCube"))
    }

    @Test fun ownCubeDeclarationsAreErrors() {
        assertTrue(ShaderHook.check("uniform samplerCube uEnvCube;\n$lightOnly").errors.any { it.contains("uEnvCube") })
        assertTrue(ShaderHook.check("uniform float uHasEnvCube;\n$lightOnly").errors.any { it.contains("uEnvCube") })
    }

    @Test fun theInstancedTextIsThePlainTextInEs300Words() {
        val code = normalFile + "\nvec3 shadeFinish(vec3 base, vec3 lit, vec3 normal, vec3 view, float time) { return lit + kbEnv(reflect(-view, normal), 0.5); }"
        val plain = ShaderHook.build(code, false).text
        assertTrue(plain.contains("#extension GL_OES_standard_derivatives : enable"))
        val inst = Scene3dShaders.instFromPlain(plain, false)
        assertTrue(inst.startsWith("#version 300 es\n"))
        assertFalse(inst.contains("#extension"))
        assertFalse(inst.contains("#ifdef GL_OES_standard_derivatives"))
        assertTrue(inst.contains("#if 1"))
        assertFalse(inst.contains("texture2D("))
        assertFalse(inst.contains("textureCube("))
        assertTrue(inst.contains("texture(uEnvCube,"))
        assertFalse(inst.contains("gl_FragColor"))
        assertEquals(1, Regex("out vec4 fragColor;").findAll(inst).count())
        assertFalse(inst.contains("layout(std140)"))
    }

    @Test fun theInstancedTextCanReadTheGroupSettingsFromTheBlock() {
        val inst = Scene3dShaders.instFromPlain(ShaderHook.build(lightOnly, false).text, true)
        assertEquals(1, Regex("layout\\(std140\\) uniform KbMaterial").findAll(inst).count())
        assertFalse(inst.contains("uniform float uHasTex;"))
    }

    @Test fun theBuiltInInstancedTextIsStillTheSame() {
        // instFrag was split into instFromPlain; it must still give the plain text in ES 3.00 words
        assertEquals(Scene3dShaders.instFrag(false, false, false), Scene3dShaders.instFromPlain(Scene3dShaders.frag(false, false), false))
    }
}
