package com.expressive.keyboard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 77: anim_kit, check_anim, particle_kit and check_particles, on a plain JVM. */
class McpMotionToolsTest {
    private val lua = listOf(
        "local ui = kb.ui.new(\"hud\")",
        "kb.scene(\"world\", { objects = { hero = { anim = { machine = M } } } })",
        "kb.scene(\"world\", { objects = { hero = { anim = { params = { speed = 2 } } } } })",
        "kb.scene(\"world\", { particles = { smoke = { rate = 12 } } })",
        "local y = 1"
    ).joinToString("\n")
    private val stored = JSONObject().put("id", "my.game").put("scriptEngine", "lua").put("script", lua).toString()

    private fun tool(name: String): McpTool = McpToolbox(FakeCommands(), McpConsole(), object : StudioWriter {
        override fun allowed() = false
        override fun stored(project: String): String? = if (project == "my.game") stored else null
        override fun save(project: String, old: String, new: String) {}
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }).tools.first { it.name == name }

    private fun code(block: () -> Unit): String? = try { block(); null } catch (e: McpError) { e.code }

    private val machine = """{"params":{"speed":0},"start":"idle","states":{"idle":{"clip":"Idle"},"run":{"clip":"Run"}},
        "transitions":[{"from":"idle","to":"run","when":"speed > 0.1","fade":0.2}]}"""

    @Test fun fourToolsAreReadOnlyAndDocumented() {
        for (n in listOf("anim_kit", "check_anim", "particle_kit", "check_particles")) {
            val t = tool(n)
            assertTrue("$n is read only", t.readOnly)
            assertTrue("$n has doc text", t.doc.isNotBlank())
        }
    }

    @Test fun animKitExplainsAndShowsTheMachineLines() {
        val plain = tool("anim_kit").run(JSONObject())
        for (w in listOf("machine", "params", "trigger", "layers", "animMachine")) assertTrue("missing $w", w in plain)
        assertTrue("Matching lines" !in plain)
        val withProject = tool("anim_kit").run(JSONObject().put("project", "my.game"))
        assertTrue("Matching lines in main.lua:" in withProject)
        assertTrue("2: kb.scene(\"world\"" in withProject)
        assertTrue("5: local y = 1" !in withProject)
    }

    @Test fun particleKitExplainsCapsAndShowsTheParticleLines() {
        val plain = tool("particle_kit").run(JSONObject())
        for (w in listOf("rate", "life", "burst", "256", "800", "particles3d")) assertTrue("missing $w", w in plain)
        val withProject = tool("particle_kit").run(JSONObject().put("project", "my.game"))
        assertTrue("4: kb.scene(\"world\", { particles" in withProject)
    }

    @Test fun checkAnimShowsTheStatesOverTime() {
        val a = JSONObject()
            .put("machine", JSONObject(machine))
            .put("clips", JSONObject().put("Idle", 1.0).put("Run", 0.6))
            .put("steps", org.json.JSONArray().put(JSONObject().put("at", 0.5).put("params", JSONObject().put("speed", 2))))
            .put("seconds", 2)
        val text = tool("check_anim").run(a)
        assertTrue(text, "idle" in text)
        assertTrue(text, "run" in text)
        assertTrue(text, "end: run" in text)
        assertTrue(text, "params speed=2" in text)
    }

    @Test fun checkAnimTellsWhenTheMachineHasNothingToPlay() {
        val text = tool("check_anim").run(JSONObject().put("machine", JSONObject("""{"states":{}}""")))
        assertTrue(text, "would not play anything" in text)
    }

    @Test fun checkAnimNeedsAnObject() {
        assertEquals("E_ARGS", code { tool("check_anim").run(JSONObject().put("machine", "idle")) })
        assertEquals("E_ARGS", code { tool("check_anim").run(JSONObject()) })
    }

    @Test fun checkParticlesCutsTheLowTierAndSaysSo() {
        val a = JSONObject().put("particles", JSONObject("""{"smoke":{"rate":200,"life":3,"max":5000}}""")).put("seconds", 4)
        val text = tool("check_particles").run(a)
        assertTrue(text, "low" in text && "medium" in text && "high" in text)
        // the cap shows in the numbers: on Low no more than 64 of one emitter can be alive
        val low = text.lines().first { it.startsWith("low") }
        val peak = Regex("peak (\\d+)").find(low)!!.groupValues[1].toInt()
        assertTrue(low, peak <= 64)
        val high = text.lines().first { it.startsWith("high") }
        assertTrue(high, Regex("peak (\\d+)").find(high)!!.groupValues[1].toInt() > peak)
    }

    @Test fun checkParticlesOneTierAndBadArguments() {
        val one = tool("check_particles").run(JSONObject().put("particles", JSONObject("""{"dust":{"rate":10}}""")).put("tier", "low"))
        assertTrue(one, one.lines().any { it.startsWith("low") })
        assertFalse(one, one.lines().any { it.startsWith("high") })
        assertEquals("E_ARGS", code { tool("check_particles").run(JSONObject().put("particles", JSONObject("{}")).put("tier", "ultra")) })
        assertEquals("E_ARGS", code { tool("check_particles").run(JSONObject()) })
    }

    @Test fun checkParticlesWithNoUsableEmitter() {
        val text = tool("check_particles").run(JSONObject().put("particles", JSONObject("""{"bad":5}""")))
        assertTrue(text, "no emitter" in text)
    }
}
