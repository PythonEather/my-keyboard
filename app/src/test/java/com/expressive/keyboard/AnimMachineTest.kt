package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 77, PocketLight animation blending and state machines, on a plain JVM. */
class AnimMachineTest {
    // root, spine (child of root), arm (child of spine), leg (child of root)
    private val sk = Skeleton(
        arrayOf("root", "spine", "arm", "leg"), intArrayOf(-1, 0, 1, 0),
        FloatArray(12), floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), FloatArray(12) { 1f },
        intArrayOf(0, 1, 2, 3), FloatArray(64)
    )

    private fun clipT(name: String, dur: Float, vararg tracks: Triple<Int, Int, Float>): AnimClip = AnimClip(name, tracks.map { (joint, axis, v) ->
        val a = FloatArray(3); a[axis] = v
        AnimChannel(joint, AnimChannel.T, floatArrayOf(0f, dur), floatArrayOf(a[0], a[1], a[2], a[0], a[1], a[2]), AnimChannel.LINEAR)
    })

    /** A clip whose joint 0 moves along x from 0 to [to] over [dur]. */
    private fun ramp(name: String, dur: Float, to: Float) = AnimClip(name, listOf(AnimChannel(0, AnimChannel.T, floatArrayOf(0f, dur), floatArrayOf(0f, 0f, 0f, to, 0f, 0f), AnimChannel.LINEAR)))

    private val base = 1_000_000_000L
    private fun at(sec: Float) = base + (sec * 1e9f).toLong()

    private class Pose(val t: FloatArray, val r: FloatArray, val s: FloatArray)

    private fun eval(m: AnimMachine, clips: Map<String, AnimClip>, sec: Float): Pose {
        val t = sk.restT.copyOf(); val r = sk.restR.copyOf(); val s = sk.restS.copyOf()
        m.evaluate(sk, clips, at(sec), t, r, s)
        return Pose(t, r, s)
    }

    private fun machine(def: Map<String, Any?>) = AnimMachine(AnimMachineParser.parse(def))

    private fun set(m: AnimMachine, vararg p: Pair<String, Any?>) = m.applyPatch(mapOf("params" to mapOf(*p)))

    private val walkRun = mapOf<String, Any?>(
        "params" to mapOf("speed" to 0.0, "grounded" to true, "jump" to "trigger"),
        "start" to "idle",
        "states" to mapOf(
            "idle" to mapOf("clip" to "Idle"),
            "move" to mapOf("blend" to "speed", "clips" to listOf(listOf(0.0, "Walk"), listOf(3.0, "Run"))),
            "jump" to mapOf("clip" to "Jump", "loop" to false)
        ),
        "transitions" to listOf(
            mapOf("from" to "idle", "to" to "move", "when" to listOf("speed > 0.1"), "fade" to 0.2),
            mapOf("from" to "move", "to" to "idle", "when" to listOf("speed < 0.1")),
            mapOf("from" to "any", "to" to "jump", "when" to listOf("jump"), "fade" to 0.1),
            mapOf("from" to "jump", "to" to "idle", "exit" to 0.9, "fade" to 0.1)
        )
    )

    @Test fun aGoodDefinitionHasNoProblems() {
        val d = AnimMachineParser.parse(walkRun)
        assertEquals(emptyList<String>(), d.problems)
        assertEquals(1, d.layers.size)
        assertEquals(3, d.stateCount)
        assertEquals(4, d.transitionCount)
        assertEquals(listOf("grounded", "jump", "speed"), d.params)
        assertTrue(d.isTrigger[1])
        assertFalse(d.isTrigger[0])
        assertEquals(1f, d.defaults[0], 0f)
    }

    @Test fun badDefinitionsAreReportedAndSkipped() {
        val d = AnimMachineParser.parse(mapOf(
            "params" to mapOf("speed" to 0.0, "go" to "trigger"),
            "states" to mapOf("a" to mapOf("clip" to "A"), "b" to mapOf("blend" to "nope", "clips" to listOf<Any>()), "c" to mapOf("clip" to "C")),
            "start" to "zzz",
            "transitions" to listOf(
                mapOf("from" to "a", "to" to "ghost", "when" to listOf("speed > 1")),
                mapOf("from" to "a", "to" to "c", "when" to listOf("speed >> 3")),
                mapOf("from" to "a", "to" to "c", "when" to listOf("fast")),
                mapOf("from" to "a", "to" to "c"),
                mapOf("from" to "a", "to" to "c", "when" to listOf("!go")),
                mapOf("from" to "a", "to" to "c", "when" to listOf("go"))
            )
        ))
        val all = d.problems.joinToString("\n")
        assertTrue(all, "\"ghost\"" in all)
        assertTrue(all, ">> 3" in all)
        assertTrue(all, "\"fast\" is not in params" in all)
        assertTrue(all, "has no rule" in all)
        assertTrue(all, "cannot be negated" in all)
        assertTrue(all, "blends by \"nope\"" in all)
        assertTrue(all, "start \"zzz\"" in all)
        assertEquals(2, d.stateCount) // b was dropped
        assertEquals(1, d.transitionCount) // only the last transition is good
    }

    @Test fun nothingUsableGivesAnEmptyMachineThatSaysWhy() {
        val m = machine(mapOf("states" to mapOf<String, Any?>()))
        val lines = ArrayList<String>()
        m.drainLog { lines.add(it) }
        assertTrue(lines.joinToString(), lines.any { "no usable state" in it })
        val p = eval(m, emptyMap(), 0f)
        assertEquals(0f, p.t[0], 0f)
    }

    @Test fun aPlainStatePlaysItsClip() {
        val m = machine(mapOf("states" to mapOf("idle" to mapOf("clip" to "Idle"))))
        val p = eval(m, mapOf("Idle" to clipT("Idle", 1f, Triple(0, 0, 5f))), 0f)
        assertEquals(5f, p.t[0], 1e-5f)
    }

    @Test fun aBlendStateMixesTheTwoNeighbours() {
        val clips = mapOf("Idle" to clipT("Idle", 1f, Triple(0, 0, 0f)), "Walk" to clipT("Walk", 1f, Triple(0, 0, 1f)), "Run" to clipT("Run", 0.5f, Triple(0, 0, 3f)))
        val m = machine(mapOf(
            "params" to mapOf("speed" to 0.0), "start" to "move",
            "states" to mapOf("move" to mapOf("blend" to "speed", "clips" to listOf(listOf(0.0, "Walk"), listOf(2.0, "Run"))))
        ))
        assertEquals(1f, eval(m, clips, 0f).t[0], 1e-4f)
        set(m, "speed" to 1.0)
        assertEquals(2f, eval(m, clips, 0.01f).t[0], 1e-4f)
        set(m, "speed" to 0.5)
        assertEquals(1.5f, eval(m, clips, 0.02f).t[0], 1e-4f)
        set(m, "speed" to 9.0)
        assertEquals(3f, eval(m, clips, 0.03f).t[0], 1e-4f)
        set(m, "speed" to -4.0)
        assertEquals(1f, eval(m, clips, 0.04f).t[0], 1e-4f)
    }

    @Test fun blendedClipsKeepTheirStepsInTime() {
        // Walk takes 1 s and Run 0.5 s: a half and half blend runs one pass in 0.75 s, and both clips are at the same point of their cycle
        val clips = mapOf("Walk" to ramp("Walk", 1f, 10f), "Run" to ramp("Run", 0.5f, 10f))
        val m = machine(mapOf(
            "params" to mapOf("speed" to 1.0), "start" to "move",
            "states" to mapOf("move" to mapOf("blend" to "speed", "clips" to listOf(listOf(0.0, "Walk"), listOf(2.0, "Run"))))
        ))
        eval(m, clips, 0f)
        val p = eval(m, clips, 0.15f)
        // 0.15 s of a 0.75 s pass = 20%: both clips at 20% of their ramps, so x = 2
        assertEquals(2f, p.t[0], 1e-3f)
    }

    @Test fun aRuleStartsAFadeAndTheFadeEnds() {
        val clips = mapOf("Idle" to clipT("Idle", 1f, Triple(0, 0, 10f)), "Walk" to clipT("Walk", 1f, Triple(0, 0, 20f)), "Run" to clipT("Run", 1f, Triple(0, 0, 20f)))
        val m = machine(walkRun)
        assertEquals(10f, eval(m, clips, 0f).t[0], 1e-4f)
        assertEquals("idle", m.currentState())
        set(m, "speed" to 1.0)
        assertEquals(10f, eval(m, clips, 0.1f).t[0], 1e-3f) // the change has just started
        assertEquals("move", m.currentState())
        assertEquals(2, m.activeStates().size)
        val half = eval(m, clips, 0.2f).t[0] // 0.1 s of a 0.2 s fade: half way
        assertEquals(15f, half, 1e-2f)
        assertEquals(20f, eval(m, clips, 0.5f).t[0], 1e-3f)
        assertEquals(1, m.activeStates().size)
        assertEquals("move", m.activeStates()[0].first)
        set(m, "speed" to 0.0)
        eval(m, clips, 0.6f)
        assertEquals("idle", m.currentState())
    }

    @Test fun aTriggerFiresOnceAndTheExitRuleLeavesTheState() {
        val clips = mapOf("Idle" to clipT("Idle", 1f, Triple(0, 0, 1f)), "Jump" to ramp("Jump", 1f, 100f), "Walk" to clipT("Walk", 1f, Triple(0, 0, 1f)), "Run" to clipT("Run", 1f, Triple(0, 0, 1f)))
        val m = machine(walkRun)
        eval(m, clips, 0f)
        m.applyPatch(mapOf("trigger" to "jump"))
        eval(m, clips, 0.1f)
        assertEquals("jump", m.currentState())
        eval(m, clips, 0.3f); eval(m, clips, 0.5f); eval(m, clips, 0.7f)
        assertEquals("jump", m.currentState())
        eval(m, clips, 0.9f)
        assertEquals("jump", m.currentState()) // 0.8 of the clip so far: below the exit rule's 0.9
        eval(m, clips, 1.1f)
        assertEquals("idle", m.currentState())
        for (i in 1..8) eval(m, clips, 1.1f + i * 0.2f)
        assertEquals("idle", m.currentState()) // the trigger was used up
        assertEquals(0f, m.value("jump")!!, 0f)
    }

    @Test fun aChangeInProgressBlocksPlainTransitionsButNotInterruptingOnes() {
        fun build(interrupt: Boolean) = machine(mapOf(
            "params" to mapOf("go" to false, "go2" to false), "start" to "idle",
            "states" to mapOf("idle" to mapOf("clip" to "I"), "a" to mapOf("clip" to "A"), "b" to mapOf("clip" to "B")),
            "transitions" to listOf(
                mapOf("from" to "idle", "to" to "a", "when" to listOf("go"), "fade" to 1.0),
                mapOf("from" to "a", "to" to "b", "when" to listOf("go2"), "fade" to 0.2, "interrupt" to interrupt)
            )
        ))
        val clips = mapOf("I" to clipT("I", 1f, Triple(0, 0, 0f)), "A" to clipT("A", 1f, Triple(0, 0, 10f)), "B" to clipT("B", 1f, Triple(0, 0, 20f)))
        val plain = build(false)
        eval(plain, clips, 0f)
        set(plain, "go" to true)
        eval(plain, clips, 0.1f)
        set(plain, "go2" to true)
        eval(plain, clips, 0.2f)
        assertEquals("a", plain.currentState())
        eval(plain, clips, 0.45f); eval(plain, clips, 0.7f); eval(plain, clips, 0.95f); eval(plain, clips, 1.2f)
        eval(plain, clips, 1.3f)
        assertEquals("b", plain.currentState())

        val hot = build(true)
        eval(hot, clips, 0f)
        set(hot, "go" to true)
        eval(hot, clips, 0.1f)
        set(hot, "go2" to true)
        eval(hot, clips, 0.2f)
        assertEquals("b", hot.currentState())
        val act = hot.activeStates()
        assertEquals(3, act.size) // idle, a and b fade together, no jump in the pose
        assertEquals(1f, act.sumOf { it.second.toDouble() }.toFloat(), 1e-4f)
    }

    @Test fun aLayerMovesOnlyItsMaskAndTheBonesBelow() {
        val clips = mapOf(
            "Walk" to clipT("Walk", 1f, Triple(1, 0, 1f), Triple(3, 0, 1f)),
            "Wave" to clipT("Wave", 1f, Triple(1, 1, 2f), Triple(2, 1, 2f), Triple(3, 1, 2f))
        )
        fun build(w: Double) = machine(mapOf(
            "states" to mapOf("walk" to mapOf("clip" to "Walk")),
            "layers" to mapOf("upper" to mapOf("mask" to listOf("spine"), "weight" to w, "states" to mapOf("wave" to mapOf("clip" to "Wave"))))
        ))
        val full = eval(build(1.0), clips, 0f)
        assertEquals(2f, full.t[1 * 3 + 1], 1e-5f)  // spine y: from the upper layer
        assertEquals(2f, full.t[2 * 3 + 1], 1e-5f)  // arm (below the spine) too
        assertEquals(0f, full.t[3 * 3 + 1], 1e-5f)  // leg: not in the mask
        assertEquals(1f, full.t[3 * 3], 1e-5f)      // leg x: from the base layer
        val half = eval(build(0.5), clips, 0f)
        assertEquals(1f, half.t[1 * 3 + 1], 1e-5f)
        val none = eval(build(0.0), clips, 0f)
        assertEquals(0f, none.t[1 * 3 + 1], 1e-5f)
        val m = build(0.0)
        m.applyPatch(mapOf("weights" to mapOf("upper" to 1.0)))
        assertEquals(2f, eval(m, clips, 0f).t[1 * 3 + 1], 1e-5f)
    }

    @Test fun timeOnlyMovesForward() {
        val clips = mapOf("W" to ramp("W", 1f, 1f))
        val m = machine(mapOf("states" to mapOf("w" to mapOf("clip" to "W"))))
        eval(m, clips, 0f)
        assertEquals(0.25f, eval(m, clips, 0.25f).t[0], 1e-4f)
        assertEquals(0.25f, eval(m, clips, 0.1f).t[0], 1e-4f) // an earlier time changes nothing
        assertEquals(0.5f, eval(m, clips, 0.5f).t[0], 1e-4f)
    }

    @Test fun aMissingClipIsReportedOnce() {
        val m = machine(mapOf("states" to mapOf("a" to mapOf("clip" to "Nope"))))
        eval(m, emptyMap(), 0f); eval(m, emptyMap(), 0.1f); eval(m, emptyMap(), 0.2f)
        val lines = ArrayList<String>()
        m.drainLog { lines.add(it) }
        assertEquals(1, lines.count { "clip \"Nope\" is not in this model" in it })
        assertTrue(lines.any { it.startsWith("anim: machine with 1 layer, 1 states") })
        assertFalse(m.hasLog)
    }

    @Test fun anUnusedTriggerRunsOutAfterASecond() {
        val m = machine(mapOf(
            "params" to mapOf("hit" to "trigger", "ready" to false), "start" to "a",
            "states" to mapOf("a" to mapOf("clip" to "A"), "b" to mapOf("clip" to "B")),
            "transitions" to listOf(mapOf("from" to "a", "to" to "b", "when" to listOf("hit", "ready"), "fade" to 0.0))
        ))
        val clips = mapOf("A" to ramp("A", 1f, 1f), "B" to ramp("B", 1f, 1f))
        eval(m, clips, 0f)
        m.applyPatch(mapOf("trigger" to "hit"))
        var t = 0f
        repeat(8) { t += 0.2f; eval(m, clips, t) }
        set(m, "ready" to true)
        eval(m, clips, t + 0.2f)
        assertEquals("a", m.currentState())
        // fired again with the rule ready: it goes
        m.applyPatch(mapOf("trigger" to "hit"))
        eval(m, clips, t + 0.4f)
        assertEquals("b", m.currentState())
    }

    @Test fun anExitRuleOnALoopingStateFiresWhenTheCycleCrossesIt() {
        val m = machine(mapOf(
            "start" to "a",
            "states" to mapOf("a" to mapOf("clip" to "A"), "b" to mapOf("clip" to "B")),
            "transitions" to listOf(mapOf("from" to "a", "to" to "b", "exit" to 0.5, "fade" to 0.0))
        ))
        val clips = mapOf("A" to ramp("A", 1f, 1f), "B" to ramp("B", 1f, 1f))
        eval(m, clips, 0f)
        eval(m, clips, 0.2f); eval(m, clips, 0.4f)
        assertEquals("a", m.currentState())
        eval(m, clips, 0.6f)
        assertEquals("b", m.currentState())
    }

    @Test fun unknownNamesInAPatchAreLoggedNotThrown() {
        val m = machine(walkRun)
        m.drainLog { }
        m.applyPatch(mapOf("params" to mapOf("sped" to 3.0), "trigger" to "hop", "weights" to mapOf("up" to 1.0)))
        val lines = ArrayList<String>()
        m.drainLog { lines.add(it) }
        assertEquals(3, lines.size)
        assertTrue(lines.joinToString(), lines.all { it.startsWith("anim: no ") })
    }

    @Test fun theMachineKeepsTheLayerAwakeWhileSomethingMoves() {
        val clips = mapOf("A" to ramp("A", 1f, 1f), "B" to ramp("B", 1f, 1f))
        val loop = machine(mapOf("states" to mapOf("a" to mapOf("clip" to "A"))))
        eval(loop, clips, 0f)
        assertTrue(loop.isMoving(clips))
        val once = machine(mapOf("states" to mapOf("a" to mapOf("clip" to "A", "loop" to false))))
        eval(once, clips, 0f)
        assertTrue(once.isMoving(clips))
        eval(once, clips, 0.25f); eval(once, clips, 0.5f); eval(once, clips, 0.75f); eval(once, clips, 1.0f); eval(once, clips, 1.25f)
        assertFalse(once.isMoving(clips))
    }
}
