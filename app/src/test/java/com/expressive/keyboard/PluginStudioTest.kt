package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/** Plugin Studio: patches, saved versions, the basic shell, the scene viewport and the code editing of scene objects. */
class PluginStudioTest {
    private fun fails(f: () -> Unit): String = try { f(); fail("expected an error"); "" } catch (e: IllegalArgumentException) { e.message ?: "" }

    // ------------------------------------------------------------------ patches

    private val src = "var a = 1;\nvar b = 2;   \nfunction f() {\n  return a;\n}\n"

    @Test fun patchReplacesOneLine() {
        val r = PluginPatch.apply(src, "@@ find\nvar a = 1;\n@@ replace\nvar a = 10;\n@@ end\n")
        assertTrue(r.text.startsWith("var a = 10;\nvar b"))
        assertEquals(1, r.blocks)
    }

    @Test fun patchIgnoresSpacesAtTheEndOfLines() {
        val r = PluginPatch.apply("a  \nb  \nc\n", "@@ find\na\nb\n@@ replace\nX\n@@ end")
        assertEquals("X\nc\n", r.text)
    }

    @Test fun patchIgnoresFencesAroundIt() {
        val r = PluginPatch.apply(src, "```\n@@ find\n  return a;\n@@ replace\n  return a + 1;\n@@ end\n```")
        assertTrue(r.text.contains("  return a + 1;"))
    }

    @Test fun patchDeletesWholeLines() {
        assertTrue(PluginPatch.apply(src, "@@ find\nvar a = 1;\n@@ replace\n@@ end").text.startsWith("var b = 2;"))
    }

    @Test fun patchAppends() {
        assertTrue(PluginPatch.apply(src, "@@ append\nkb.log('hi');\n@@ end").text.endsWith("}\nkb.log('hi');\n"))
    }

    @Test fun patchAppliesSeveralBlocksTogetherOrNone() {
        val ok = PluginPatch.apply(src, "@@ find\nvar a = 1;\n@@ replace\nvar a = 5;\n@@ end\n@@ find\nreturn a;\n@@ replace\nreturn a * 2;\n@@ end")
        assertEquals(2, ok.blocks)
        assertTrue(fails { PluginPatch.apply(src, "@@ find\nvar a = 1;\n@@ replace\nZ\n@@ end\n@@ find\nmissing\n@@ replace\nQ\n@@ end") }.contains("block 2"))
    }

    @Test fun patchReportsMistakes() {
        assertTrue(fails { PluginPatch.apply(src, "@@ find\nnope\n@@ replace\nx\n@@ end") }.contains("not found"))
        assertTrue(fails { PluginPatch.apply("x\nx\n", "@@ find\nx\n@@ replace\ny\n@@ end") }.contains("2 times"))
        assertTrue(fails { PluginPatch.parse("@@ find\na\n@@ replace\nb\n") }.contains("not closed"))
        assertTrue(fails { PluginPatch.parse("hello") }.contains("nothing to apply"))
    }

    // ------------------------------------------------------------------ saved versions and the shell

    private fun tempDir(): File = File.createTempFile("studio", "").apply { delete(); mkdirs() }

    @Test fun snapshotsAreDeduplicatedAndPruned() {
        val s = PluginSnapshots(tempDir(), keep = 3)
        assertTrue(s.save("a/b", "one"))
        assertFalse(s.save("a/b", "one"))
        for (i in 2..6) s.save("a/b", "v$i")
        assertEquals(3, s.list("a/b").size)
        assertEquals("v6", s.read(s.list("a/b")[0]))
    }

    @Test fun shellRunsCommandsKeepsTheDirectoryAndStopsSlowOnes() {
        val dir = tempDir()
        val sh = PluginShell(dir)
        val o = sh.run("echo hi; echo err 1>&2")
        assertEquals("hi\nerr", o.text)
        assertEquals(0, o.exitCode)
        assertNotNull(sh.cd("nope"))
        File(dir, "sub").mkdirs()
        assertNull(sh.cd("sub"))
        assertEquals("~/sub $", sh.prompt())
        assertTrue(sh.run("pwd").text.endsWith("/sub"))
        val t = sh.run("sleep 5", timeoutMs = 600)
        assertTrue(t.timedOut)
        assertNull(t.exitCode)
        val big = sh.run("yes aaaaaaaaaa | head -c 100000", maxChars = 1000)
        assertTrue(big.text.length < 1100 && big.text.contains("cut"))
    }

    // ------------------------------------------------------------------ scene viewport

    private fun sceneSpec(): SceneSpec = SceneParser.parse(
        mapOf(
            "camera" to mapOf("pos" to listOf(0, 3, 8)),
            "lights" to listOf(mapOf("type" to "sun", "dir" to listOf(-0.4, -1, -0.5))),
            "objects" to listOf(
                mapOf("id" to "ground", "model" to "plane", "scale" to listOf(10, 1, 10)),
                mapOf("id" to "tower", "model" to "cube", "pos" to listOf(-2, 1, 0), "scale" to listOf(1, 2, 1)),
                mapOf("id" to "ball", "model" to "sphere", "pos" to listOf(0.5, 0.8, 1), "scale" to 1.6),
                mapOf("id" to "pipe", "model" to "cylinder", "pos" to listOf(2.5, 1, -1), "scale" to listOf(0.8, 2, 0.8))
            )
        )
    )!!

    @Test fun viewportDrawsEveryObjectAndPicksTheOneUnderAPixel() {
        val spec = sceneSpec()
        val cache = ScenePreview.ModelCache(spec) { null }
        val orbit = ScenePreview.frameAll(spec.initial, cache, ScenePreview.OrbitCamera(yaw = 25f, pitch = 28f))
        val f = ScenePreview.render(spec.initial, cache, orbit.toCamera(), 240, 180, selectedId = "ball")
        val seen = HashSet<String>()
        for (y in 0 until f.h step 3) for (x in 0 until f.w step 3) f.pick(x, y)?.let { seen += it }
        assertTrue(seen.toString(), seen.containsAll(listOf("ground", "tower", "ball", "pipe")))
        assertTrue(f.pixels.any { it == 0xFFFFA726.toInt() })   // the selection outline
    }

    @Test fun viewportSurvivesACameraInsideAnObjectAndAMissingModel() {
        val big = SceneParser.parse(mapOf("objects" to listOf(mapOf("id" to "c", "model" to "cube", "scale" to 40))))!!
        val f = ScenePreview.render(big.initial, ScenePreview.ModelCache(big) { null }, SceneCamera(pos = floatArrayOf(0f, 0f, 3f)), 120, 90)
        assertTrue(f.drawn > 0)
        val miss = SceneParser.parse(mapOf("objects" to listOf(mapOf("id" to "m", "model" to "robot"))))!!
        val mc = ScenePreview.ModelCache(miss) { null }
        val g = ScenePreview.render(miss.initial, mc, ScenePreview.frameAll(miss.initial, mc).toCamera(), 120, 90)
        assertTrue(g.drawn > 0)
        assertTrue(mc.problemList().any { it.contains("robot") })
    }

    @Test fun viewportThinsOutHugeScenes() {
        val many = SceneParser.parse(mapOf("objects" to (0 until 200).map { mapOf("id" to "s$it", "model" to "sphere", "pos" to listOf(it % 20, it / 20, 0)) }))!!
        val mc = ScenePreview.ModelCache(many) { null }
        val f = ScenePreview.render(many.initial, mc, ScenePreview.frameAll(many.initial, mc).toCamera(), 180, 135, maxTriangles = 20_000)
        assertTrue(f.triangles > 20_000)
        assertTrue(f.drawn > 0)
    }

    // ------------------------------------------------------------------ writing numbers back into the code

    private val js = """
var scene = {
  objects: [
    { id: "ground", model: "plane", scale: [10, 1, 10], material: { color: "#3d5a40" } },
    { id: "tower", model: "cube", pos: [-2, 1, 0],   // the red one
      scale: [1, 2, 1], material: { color: '#c0392b', specular: 0.5 } },
    { id: "ball", model: "sphere" },
    { id: "calc", model: "cube", pos: [x * 2, 1, 0] },
    { "id": "json", "model": "cube", "pos": [1, 2, 3] },
    { id: "k", model: "cube", material: {} },
    { id: "s1", model: "cube", scale: 2 }
  ]
};
"""

    @Test fun sceneSourceFindsAnObjectAndItsLine() {
        assertEquals(5, SceneSource.lineOf(js, "tower", false))
        assertNull(SceneSource.lineOf(js, "nope", false))
    }

    @Test fun sceneSourceRewritesPlainNumbersOnly() {
        val e1 = SceneSource.setVec3(js, "tower", "pos", floatArrayOf(-2.5f, 1f, 0.125f), false)!!
        assertTrue(e1.source.contains("pos: [-2.5, 1, 0.125],   // the red one"))
        assertTrue(SceneSource.setVec3(js, "ball", "pos", floatArrayOf(1f, 2f, 3f), false)!!.source.contains("""{ id: "ball", pos: [1, 2, 3], model: "sphere" }"""))
        assertNull(SceneSource.setVec3(js, "calc", "pos", floatArrayOf(1f, 1f, 1f), false))
        assertTrue(SceneSource.setVec3(js, "json", "pos", floatArrayOf(9f, 9f, 9f), false)!!.source.contains("\"pos\": [9, 9, 9]"))
        assertTrue(SceneSource.setVec3(js, "json", "rot", floatArrayOf(0f, 90f, 0f), false)!!.source.contains("\"id\": \"json\", \"rot\": [0, 90, 0]"))
        assertTrue(SceneSource.setVec3(js, "s1", "scale", floatArrayOf(3f, 3f, 3f), false)!!.source.contains("scale: 3 }"))
        assertTrue(SceneSource.setVec3(js, "s1", "scale", floatArrayOf(3f, 1f, 3f), false)!!.source.contains("scale: [3, 1, 3] }"))
    }

    @Test fun sceneSourceChangesColoursAndFlags() {
        assertTrue(SceneSource.setColor(js, "tower", "#00ff00", false)!!.source.contains("color: '#00ff00', specular: 0.5"))
        assertTrue(SceneSource.setColor(js, "ball", "#123456", false)!!.source.contains("""{ id: "ball", material: { color: "#123456" }, model: "sphere" }"""))
        assertTrue(SceneSource.setColor(js, "k", "#abcdef", false)!!.source.contains("""material: { color: "#abcdef" } }"""))
        assertTrue(SceneSource.setBool(js, "ball", "visible", false, false)!!.source.contains("""id: "ball", visible: false, model"""))
    }

    @Test fun sceneSourceIgnoresNestedBlocksLookalikeKeysStringsAndComments() {
        val nested = """x = { id: "a", model: "cube", extra: { pos: [5, 5, 5] } }"""
        val n = SceneSource.setVec3(nested, "a", "pos", floatArrayOf(1f, 1f, 1f), false)!!
        assertTrue(n.source.contains("extra: { pos: [5, 5, 5] }") && n.source.contains("""id: "a", pos: [1, 1, 1]"""))
        val tricky = """{ id: "t", xpos: [7, 7, 7], model: "cube" }"""
        val t = SceneSource.setVec3(tricky, "t", "pos", floatArrayOf(1f, 2f, 3f), false)!!
        assertTrue(t.source.contains("xpos: [7, 7, 7]") && t.source.contains("""id: "t", pos: [1, 2, 3]"""))
        val noisy = "// { id: \"fake\" }\nvar s = \"}{ id: 'fake2' }\";\nvar o = { id: \"real\", pos: [0, 0, 0], note: \"}\" };"
        assertEquals(3, SceneSource.lineOf(noisy, "real", false))
    }

    @Test fun sceneSourceWorksInLua() {
        val lua = "\nlocal objects = {\n  { id = \"ground\", model = \"plane\", scale = {10, 1, 10} },\n  { id = \"tower\", model = \"cube\", pos = {-2, 1, 0}, material = { color = \"#c0392b\" } }, -- red\n  { id = \"ball\", model = \"sphere\" },\n}\n"
        assertTrue(SceneSource.setVec3(lua, "tower", "pos", floatArrayOf(4f, 5f, 6f), true)!!.source.contains("pos = {4, 5, 6}, material"))
        assertTrue(SceneSource.setVec3(lua, "ball", "rot", floatArrayOf(0f, 45f, 0f), true)!!.source.contains("""{ id = "ball", rot = {0, 45, 0}, model = "sphere" }"""))
        assertTrue(SceneSource.setColor(lua, "tower", "#ffffff", true)!!.source.contains("""color = "#ffffff" } }"""))
        assertTrue(SceneSource.setColor(lua, "ball", "#101010", true)!!.source.contains("""id = "ball", material = { color = "#101010" }, model"""))
        assertEquals(5, SceneSource.lineOf(lua, "ball", true))
    }
}
