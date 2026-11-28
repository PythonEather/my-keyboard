package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** Skeletal animation of the built-in 3D engine: glTF skins and clips, sampling, blending, joint poses and the matrices a skinned model is moved by. */
class Scene3dSkinTest {
    private fun near(expected: Float, actual: Float, eps: Float = 1e-3f) = assertEquals(expected, actual, eps)

    private fun nearV(expected: FloatArray, actual: FloatArray, eps: Float = 1e-3f) {
        assertEquals("length", expected.size.toLong(), actual.size.toLong())
        for (i in expected.indices) assertEquals("index $i", expected[i], actual[i], eps)
    }

    private val sec = 1_000_000_000L

    // ------------------------------------------------------------------ a small model made in the test
    //
    // Nodes: 0 "body" (the skinned mesh, moved to x = 5, which a skin must ignore), 1 "tip" (child of "root", at y = 1; it has a SMALLER
    // index than its parent on purpose), 2 "root". Skin joints: [root, tip]. Four vertices: (0,0,0) and (1,0,0) follow root, (0,1,0) and
    // (1,1,0) follow tip. Clip "bend": root turns 90 degrees about Z in one second. Clip "slide": tip moves from y = 1 to y = 3.

    private class Bin {
        val bb: ByteBuffer = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
        fun at(): Int = bb.position()
        fun f(vararg v: Float): Int { val o = at(); for (x in v) bb.putFloat(x); return o }
        fun b(vararg v: Int): Int { val o = at(); for (x in v) bb.put(x.toByte()); while (at() % 4 != 0) bb.put(0); return o }
        fun s(vararg v: Int): Int { val o = at(); for (x in v) bb.putShort(x.toShort()); while (at() % 4 != 0) bb.put(0); return o }
        fun bytes(): ByteArray = bb.array().copyOf(at())
    }

    private fun arm(normals: Boolean = true, joints: Boolean = true): ByteArray {
        val bin = Bin()
        val pos = bin.f(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 0f)
        val jnt = bin.b(0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0)
        val wgt = bin.f(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f)
        val idx = bin.s(0, 1, 2, 1, 3, 2)
        val ibm = bin.f(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, -1f, 0f, 1f)
        val ta = bin.f(0f, 1f)
        val h = sqrt(0.5f)
        val rot = bin.f(0f, 0f, 0f, 1f, 0f, 0f, h, h)
        val tb = bin.f(0f, 1f)
        val tr = bin.f(0f, 1f, 0f, 0f, 3f, 0f)
        val nrm = bin.f(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f)
        val len = bin.at()
        val b64 = java.util.Base64.getEncoder().encodeToString(bin.bytes())
        fun view(o: Int, l: Int) = """{"buffer":0,"byteOffset":$o,"byteLength":$l}"""
        fun acc(v: Int, ct: Int, count: Int, type: String) = """{"bufferView":$v,"componentType":$ct,"count":$count,"type":"$type"}"""
        val attrs = StringBuilder("\"POSITION\":0")
        if (normals) attrs.append(",\"NORMAL\":9")
        if (joints) attrs.append(",\"JOINTS_0\":1,\"WEIGHTS_0\":2")
        val json = """
        {"asset":{"version":"2.0"},
         "scene":0,"scenes":[{"nodes":[0,2]}],
         "nodes":[{"name":"body","mesh":0,"skin":0,"translation":[5,0,0]},{"name":"tip","translation":[0,1,0]},{"name":"root","children":[1]}],
         "skins":[{"joints":[2,1],"inverseBindMatrices":4}],
         "meshes":[{"primitives":[{"attributes":{$attrs},"indices":3}]}],
         "animations":[
           {"name":"bend","samplers":[{"input":5,"output":6,"interpolation":"LINEAR"}],"channels":[{"sampler":0,"target":{"node":2,"path":"rotation"}}]},
           {"name":"slide","samplers":[{"input":7,"output":8}],"channels":[{"sampler":0,"target":{"node":1,"path":"translation"}}]}],
         "accessors":[${acc(0, 5126, 4, "VEC3")},${acc(1, 5121, 4, "VEC4")},${acc(2, 5126, 4, "VEC4")},${acc(3, 5123, 6, "SCALAR")},${acc(4, 5126, 2, "MAT4")},
           ${acc(5, 5126, 2, "SCALAR")},${acc(6, 5126, 2, "VEC4")},${acc(7, 5126, 2, "SCALAR")},${acc(8, 5126, 2, "VEC3")},${acc(9, 5126, 4, "VEC3")}],
         "bufferViews":[${view(pos, 48)},${view(jnt, 16)},${view(wgt, 64)},${view(idx, 12)},${view(ibm, 128)},${view(ta, 8)},${view(rot, 32)},${view(tb, 8)},${view(tr, 24)},${view(nrm, 48)}],
         "buffers":[{"byteLength":$len,"uri":"data:application/octet-stream;base64,$b64"}]}
        """.trimIndent()
        return json.toByteArray(Charsets.UTF_8)
    }

    private fun load(normals: Boolean = true, joints: Boolean = true): ModelData = GltfParser.parse(arm(normals, joints)) { null }

    /** The vertices of the model's first part after skinning with the pose at [nowNs]. */
    private fun skinned(data: ModelData, anim: AnimPlayState = AnimPlayState(), pose: Map<String, JointPose> = emptyMap(), nowNs: Long = 0L): FloatArray {
        val part = data.parts[0]
        val pal = Skinning.palette(data.skeleton!!, data.clips, anim, pose, nowNs)
        val p = FloatArray(part.vertexCount * 3)
        val n = FloatArray(part.vertexCount * 3)
        Skinning.skinPart(part, pal, p, n)
        return p
    }

    private fun play(data: ModelData, v: Any?, nowNs: Long = 0L): AnimPlayState = AnimPlayState().also { it.apply(v, nowNs) }

    // ------------------------------------------------------------------ loading

    @Test
    fun skinnedGltfKeepsItsSkeletonAndClips() {
        val data = load()
        val sk = data.skeleton
        assertNotNull(sk)
        sk!!
        assertEquals(3L, sk.size.toLong())
        assertEquals(2L, sk.paletteSize.toLong())
        assertEquals(setOf("bend", "slide"), data.clips.keys)
        near(1f, data.clips["bend"]!!.duration)
        // parents come before their children, although "tip" is listed before "root" in the file
        for (i in 0 until sk.size) assertTrue(sk.parent[i] < i)
        val tip = sk.indexOf("tip")
        val root = sk.indexOf("root")
        assertTrue(tip >= 0 && root >= 0)
        assertEquals(root.toLong(), sk.parent[tip].toLong())
        assertTrue(data.parts[0].skinned)
        assertEquals(4L, data.parts[0].vertexCount.toLong())
        nearV(floatArrayOf(0f, 1f, 0f), floatArrayOf(sk.restT[tip * 3], sk.restT[tip * 3 + 1], sk.restT[tip * 3 + 2]))
    }

    @Test
    fun theNodeOfASkinnedMeshIsIgnored() {
        // "body" sits at x = 5, but a skinned mesh is placed by its joints only
        val b = load().bounds()
        near(0f, b[0])
        near(1f, b[3])
    }

    @Test
    fun withoutNormalsEveryTriangleGetsItsOwnVerticesAndKeepsItsJoints() {
        val data = load(normals = false)
        val part = data.parts[0]
        assertEquals(6L, part.vertexCount.toLong())
        assertTrue(part.skinned)
        // the 3rd vertex of the first triangle is the one at (0,1,0): it follows joint entry 1 (tip)
        near(1f, part.joints!![2 * 4])
        near(1f, part.weights!![2 * 4])
        val p = skinned(data, play(data, mapOf("clip" to "slide", "loop" to false), 0L), nowNs = sec)
        nearV(floatArrayOf(0f, 3f, 0f), p.copyOfRange(6, 9))
    }

    @Test
    fun aSkinWithoutJointsAndWeightsLoadsAsAPlainMesh() {
        val data = load(joints = false)
        assertNull(data.skeleton)
        assertFalse(data.parts[0].skinned)
        // a plain mesh keeps the transform of its node
        near(5f, data.bounds()[0])
    }

    // ------------------------------------------------------------------ the pose of a skeleton

    @Test
    fun theRestPoseLeavesTheVerticesWhereTheyAre() {
        val data = load()
        val rest = skinned(data)
        nearV(data.parts[0].positions, rest)
    }

    @Test
    fun aRotationClipBendsTheArm() {
        val data = load()
        val anim = play(data, mapOf("clip" to "bend", "loop" to false))
        val p = skinned(data, anim, nowNs = sec)
        nearV(floatArrayOf(0f, 0f, 0f, 0f, 1f, 0f, -1f, 0f, 0f, -1f, 1f, 0f), p)
        // half way: 45 degrees
        val q = skinned(data, anim, nowNs = sec / 2)
        val s = sqrt(0.5f)
        nearV(floatArrayOf(s, s, 0f), q.copyOfRange(3, 6))
    }

    @Test
    fun aTranslationClipMovesTheJoint() {
        val data = load()
        val p = skinned(data, play(data, mapOf("clip" to "slide", "loop" to false)), nowNs = sec)
        nearV(floatArrayOf(0f, 3f, 0f, 1f, 3f, 0f), p.copyOfRange(6, 12))
        nearV(floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f), p.copyOfRange(0, 6))
    }

    @Test
    fun aLoopingClipWrapsAround() {
        val data = load()
        val anim = play(data, "bend")
        // 1.25 s into a 1 s loop is 0.25 s: 22.5 degrees
        val p = skinned(data, anim, nowNs = sec + sec / 4)
        val a = Math.toRadians(22.5).toFloat()
        nearV(floatArrayOf(kotlin.math.cos(a), kotlin.math.sin(a), 0f), p.copyOfRange(3, 6))
    }

    @Test
    fun speedAndStartTimeChangeThePose() {
        val data = load()
        val anim = play(data, mapOf("clip" to "bend", "loop" to false, "speed" to 2f, "time" to 0.25f))
        // 0.25 s offset + 0.25 s * 2 = 0.75 s
        val p = skinned(data, anim, nowNs = sec / 4)
        val a = Math.toRadians(67.5).toFloat()
        nearV(floatArrayOf(kotlin.math.cos(a), kotlin.math.sin(a), 0f), p.copyOfRange(3, 6))
    }

    @Test
    fun changingOnlyTheSpeedKeepsThePoseWhereItIs() {
        val anim = AnimPlayState()
        anim.apply(mapOf("clip" to "bend", "loop" to false), 0L)
        val before = anim.cur!!.timeAt(sec / 2)
        anim.apply(mapOf("speed" to 4f), sec / 2)
        near(before, anim.cur!!.timeAt(sec / 2))
        near(before + 0.25f * 4f, anim.cur!!.timeAt(sec / 2 + sec / 4))
    }

    @Test
    fun theSameClipAgainDoesNotRestartIt() {
        val anim = AnimPlayState()
        anim.apply("bend", 0L)
        val first = anim.cur
        anim.apply("bend", sec)
        assertTrue(first === anim.cur)
        assertNull(anim.prev)
    }

    @Test
    fun changingTheClipFadesFromTheOldPose() {
        val data = load()
        val anim = AnimPlayState()
        anim.apply(mapOf("clip" to "slide", "loop" to false), 0L)
        anim.apply(mapOf("clip" to "bend", "loop" to false, "fade" to 1f), 2 * sec)
        // the moment of the change: still the old pose (tip at y = 3)
        nearV(floatArrayOf(0f, 3f, 0f), skinned(data, anim, nowNs = 2 * sec).copyOfRange(6, 9))
        // half way: tip at y = 2 (between 3 and rest 1) and the root turned by 22.5 degrees
        val a = Math.toRadians(22.5).toFloat()
        nearV(floatArrayOf(-2f * kotlin.math.sin(a), 2f * kotlin.math.cos(a), 0f), skinned(data, anim, nowNs = 2 * sec + sec / 2).copyOfRange(6, 9))
        // after the fade: only the new clip (bend at its end), the tip back at rest
        nearV(floatArrayOf(-1f, 0f, 0f), skinned(data, anim, nowNs = 4 * sec).copyOfRange(6, 9))
    }

    @Test
    fun nullOrFalseStopsTheClipWithAFade() {
        val anim = AnimPlayState()
        anim.apply("bend", 0L)
        anim.apply(false, sec)
        assertNull(anim.cur)
        assertNotNull(anim.prev)
        anim.apply(null, sec) // stopping again changes nothing
        assertNull(anim.cur)
    }

    @Test
    fun isMovingTellsWhenFramesMustKeepComing() {
        val data = load()
        val idle = AnimPlayState()
        assertFalse(idle.isMoving(0L, data.clips))
        val loop = play(data, "bend")
        assertTrue(loop.isMoving(100 * sec, data.clips))
        val once = play(data, mapOf("clip" to "bend", "loop" to false))
        assertTrue(once.isMoving(sec / 2, data.clips))
        assertFalse(once.isMoving(2 * sec, data.clips))
        val frozen = play(data, mapOf("clip" to "bend", "speed" to 0f))
        assertFalse(frozen.isMoving(sec, data.clips))
        val unknown = play(data, "no-such-clip")
        assertFalse(unknown.isMoving(sec, data.clips))
    }

    // ------------------------------------------------------------------ joint poses a mod sets

    @Test
    fun aJointRotationIsAddedToTheAnimation() {
        val data = load()
        val pose = mapOf("tip" to JointPose().also { it.apply(mapOf("rot" to listOf(0, 0, 90))) })
        // tip turned 90 degrees about its own origin: (1,1,0) goes to (0,2,0), the joint itself stays
        nearV(floatArrayOf(0f, 1f, 0f, 0f, 2f, 0f), skinned(data, pose = pose).copyOfRange(6, 12))
        // together with the bend clip the two rotations add up (root 90 + tip 90): the tip joint is at (-1,0,0) and (1,1,0) is now 1 beyond it
        val both = skinned(data, play(data, mapOf("clip" to "bend", "loop" to false)), pose, sec)
        nearV(floatArrayOf(-1f, 0f, 0f, -2f, 0f, 0f), both.copyOfRange(6, 12), 1e-3f)
    }

    @Test
    fun modeSetReplacesWhatTheAnimationDoes() {
        val data = load()
        val pose = mapOf("tip" to JointPose().also { it.apply(mapOf("pos" to listOf(0, 2, 0), "mode" to "set")) })
        // the slide clip wants y = 3, the mod sets y = 2
        val p = skinned(data, play(data, mapOf("clip" to "slide", "loop" to false)), pose, sec)
        nearV(floatArrayOf(0f, 2f, 0f, 1f, 2f, 0f), p.copyOfRange(6, 12))
    }

    @Test
    fun aPoseForAJointThatDoesNotExistIsIgnored() {
        val data = load()
        val pose = mapOf("elbow" to JointPose().also { it.apply(mapOf("rot" to listOf(90, 0, 0))) })
        nearV(data.parts[0].positions, skinned(data, pose = pose))
    }

    // ------------------------------------------------------------------ baking and packing

    @Test
    fun bakingAModelWithASkeletonMovesItAfterSkinning() {
        val data = load().baked(null, "base", 2f, 1f)
        assertTrue(data.skeleton!!.hasBake)
        // the vertices are untouched, the palette carries the change: x centred, scaled to 2
        nearV(load().parts[0].positions, data.parts[0].positions)
        val p = skinned(data)
        nearV(floatArrayOf(-1f, 0f, 0f), p.copyOfRange(0, 3))
        nearV(floatArrayOf(1f, 2f, 0f), p.copyOfRange(9, 12))
    }

    @Test
    fun packedRowsAreWhatTheShaderReads() {
        // a matrix that moves by (7, 8, 9): the 4th number of each row is the translation
        val m = Mat4.translation(7f, 8f, 9f)
        val rows = Skinning.packRows(m)
        nearV(floatArrayOf(1f, 0f, 0f, 7f, 0f, 1f, 0f, 8f, 0f, 0f, 1f, 9f), rows)
    }

    // ------------------------------------------------------------------ quaternions

    @Test
    fun eulerQuaternionsTurnLikeMat4Rotation() {
        for (e in listOf(floatArrayOf(10f, 20f, 30f), floatArrayOf(-45f, 90f, 5f), floatArrayOf(0f, 0f, 90f), floatArrayOf(90f, 0f, 0f))) {
            val q = Quat.fromEuler(e[0], e[1], e[2])
            nearV(Mat4.rotation(e[0], e[1], e[2]), Mat4.fromQuaternion(q[0], q[1], q[2], q[3]), 1e-4f)
        }
    }

    @Test
    fun matrixToQuaternionAndBack() {
        for (q in listOf(Quat.fromEuler(10f, 20f, 30f), Quat.fromEuler(170f, 5f, -40f), Quat.fromEuler(0f, 180f, 0f), Quat.fromEuler(0f, 0f, 120f))) {
            val back = Quat.fromMatrix(Mat4.fromQuaternion(q[0], q[1], q[2], q[3]))
            nearV(Mat4.fromQuaternion(q[0], q[1], q[2], q[3]), Mat4.fromQuaternion(back[0], back[1], back[2], back[3]), 1e-4f)
        }
    }

    @Test
    fun slerpTakesTheShortWay() {
        val a = Quat.identity()
        val b = Quat.axisAngle(0f, 0f, 1f, 90f)
        val out = FloatArray(4)
        Quat.slerp(a, 0, b, 0, 0.5f, out, 0)
        nearV(Quat.axisAngle(0f, 0f, 1f, 45f), out, 1e-4f)
        // the same rotation written with the opposite sign must not spin the long way round
        val nb = floatArrayOf(-b[0], -b[1], -b[2], -b[3])
        Quat.slerp(a, 0, nb, 0, 0.5f, out, 0)
        near(Quat.axisAngle(0f, 0f, 1f, 45f)[3], kotlin.math.abs(out[3]), 1e-4f)
    }

    // ------------------------------------------------------------------ what a mod writes

    @Test
    fun animAndPoseOfAnObjectComeFromTheModsPatch() {
        val o = SceneObject("hero", "hero")
        o.apply(mapOf("anim" to mapOf("clip" to "walk", "speed" to 1.5f), "pose" to mapOf("head" to mapOf("rot" to listOf(0, 20, 0)), "arm" to mapOf("rot" to listOf(10, 0, 0)))))
        assertEquals("walk", o.anim.cur!!.clip)
        near(1.5f, o.anim.cur!!.speed)
        assertEquals(setOf("head", "arm"), o.pose.keys)
        // a joint set to null is let go, the others stay
        o.apply(mapOf("pose" to mapOf("arm" to null)))
        assertEquals(setOf("head"), o.pose.keys)
        // a joint whose fields are all null is let go too
        o.apply(mapOf("pose" to mapOf("head" to mapOf("rot" to null))))
        assertTrue(o.pose.isEmpty())
        o.apply(mapOf("pose" to mapOf("head" to mapOf("rot" to listOf(0, 20, 0)))))
        o.apply(mapOf("pose" to null))
        assertTrue(o.pose.isEmpty())
        o.apply(mapOf("anim" to null))
        assertNull(o.anim.cur)
    }

    @Test
    fun aCopyOfAnObjectHasItsOwnAnimationAndPose() {
        val o = SceneObject("hero", "hero")
        o.apply(mapOf("anim" to "walk", "pose" to mapOf("head" to mapOf("rot" to listOf(0, 20, 0)))))
        val c = o.copy()
        c.apply(mapOf("anim" to "run", "pose" to mapOf("head" to mapOf("rot" to listOf(0, 90, 0)))))
        assertEquals("walk", o.anim.cur!!.clip)
        near(20f, o.pose["head"]!!.rot!![1])
        assertEquals("run", c.anim.cur!!.clip)
        near(90f, c.pose["head"]!!.rot!![1])
    }

    @Test
    fun theSceneDescriptionAndPatchesCarryAnim() {
        val spec = SceneParser.parse(mapOf("models" to mapOf("hero" to "hero.glb"), "objects" to listOf(mapOf("id" to "h", "model" to "hero", "anim" to "idle"))))!!
        assertEquals("idle", spec.initial.objects["h"]!!.anim.cur!!.clip)
        val state = spec.initial.copy()
        state.apply(mapOf("objects" to mapOf("h" to mapOf("anim" to mapOf("clip" to "walk", "fade" to 0.5f)))))
        assertEquals("walk", state.objects["h"]!!.anim.cur!!.clip)
        assertEquals("idle", state.objects["h"]!!.anim.prev!!.clip)
        near(0.5f, state.objects["h"]!!.anim.fade)
        // the description the state was copied from is not changed by the patch
        assertEquals("idle", spec.initial.objects["h"]!!.anim.cur!!.clip)
    }

    @Test
    fun theNumberOfPosedJointsIsLimited() {
        val o = SceneObject("hero", "hero")
        val big = LinkedHashMap<String, Any?>()
        for (i in 0 until JointPose.MAX_POSES + 20) big["j$i"] = mapOf("rot" to listOf(1, 0, 0))
        o.apply(mapOf("pose" to big))
        assertEquals(JointPose.MAX_POSES.toLong(), o.pose.size.toLong())
    }

    @Test
    fun theClockCanBeReplacedForTests() {
        val old = SceneClock.nowNs
        try {
            SceneClock.nowNs = { 42L * sec }
            val o = SceneObject("hero", "hero")
            o.apply(mapOf("anim" to "walk"))
            assertEquals(42L * sec, o.anim.cur!!.startNs)
        } finally {
            SceneClock.nowNs = old
        }
    }
}
