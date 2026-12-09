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

/** Plugin Studio's move handles (StudioGizmo) and the import of animation files (AnimRetarget, `anims` of a model). */
class StudioGizmoTest {
    private fun near(expected: Float, actual: Float, eps: Float = 1e-2f) = assertEquals(expected, actual, eps)

    private fun nearV(expected: FloatArray, actual: FloatArray?, eps: Float = 1e-2f) {
        assertNotNull(actual)
        for (i in expected.indices) assertEquals("index $i", expected[i], actual!![i], eps)
    }

    private val W = 360
    private val H = 270

    private fun frame(yaw: Float = 30f, pitch: Float = 25f, distance: Float = 8f): SceneFrame =
        SceneFrame.of(ScenePreview.OrbitCamera(floatArrayOf(0f, 0f, 0f), distance, yaw, pitch).toCamera(), W.toFloat() / H)

    private fun px(f: SceneFrame, x: Float, y: Float, z: Float): FloatArray = StudioGizmo.project(f, W, H, floatArrayOf(x, y, z))!!

    // ------------------------------------------------------------------ the handles

    @Test
    fun aPixelAndItsRayMeet() {
        val f = frame()
        val p = floatArrayOf(1f, 1f, -0.5f)
        val s = px(f, p[0], p[1], p[2])
        val r = StudioGizmo.ray(f, W, H, s[0], s[1])
        // distance of the point from the ray
        val v = floatArrayOf(p[0] - r[0][0], p[1] - r[0][1], p[2] - r[0][2])
        val t = Mat4.dot(v, r[1])
        val d = floatArrayOf(v[0] - r[1][0] * t, v[1] - r[1][1] * t, v[2] - r[1][2] * t)
        near(0f, sqrt(Mat4.dot(d, d)), 1e-3f)
    }

    @Test
    fun theTargetOfTheCameraIsInTheMiddleOfThePicture() {
        val s = px(frame(), 0f, 0f, 0f)
        near(W / 2f, s[0], 0.5f)
        near(H / 2f, s[1], 0.5f)
    }

    @Test
    fun aPointBehindTheCameraHasNoPixel() {
        assertNull(StudioGizmo.project(frame(distance = 8f), W, H, floatArrayOf(0f, 0f, 40f)))
    }

    @Test
    fun theArrowsAreAboutAsLongOnScreenAtAnyDistance() {
        for (d in floatArrayOf(2f, 8f, 200f)) {
            val f = frame(yaw = 0f, pitch = 0f, distance = d)
            val l = StudioGizmo.layout(f, W, H, floatArrayOf(0f, 0f, 0f), 50f)
            val c = l.centre!!
            val tip = l.tips[StudioGizmo.AXIS_Y]!!
            near(50f, sqrt((tip[0] - c[0]) * (tip[0] - c[0]) + (tip[1] - c[1]) * (tip[1] - c[1])), 0.6f)
        }
    }

    @Test
    fun aTouchPicksTheHandleUnderIt() {
        val f = frame()
        val l = StudioGizmo.layout(f, W, H, floatArrayOf(0f, 0f, 0f))
        val c = l.centre!!
        assertEquals(StudioGizmo.FLOOR, StudioGizmo.hit(l, c[0] + 2f, c[1] - 2f))
        for (a in 0 until 3) {
            val t = l.tips[a]!!
            assertEquals(a, StudioGizmo.hit(l, t[0], t[1]))
            // a little away from the tip still counts
            assertEquals(a, StudioGizmo.hit(l, t[0] + 6f, t[1] + 6f))
        }
        assertEquals(StudioGizmo.NONE, StudioGizmo.hit(l, 4f, 4f))
    }

    @Test
    fun draggingAnArrowMovesTheObjectAlongItsAxis() {
        val f = frame()
        val start = floatArrayOf(0f, 0f, 0f)
        for (axis in 0 until 3) {
            val to = FloatArray(3).also { it[axis] = 2f }
            val a = px(f, 0f, 0f, 0f)
            val b = px(f, to[0], to[1], to[2])
            val r = StudioGizmo.moved(f, W, H, start, axis, a[0], a[1], b[0], b[1])
            nearV(to, r, 0.02f)
        }
    }

    @Test
    fun draggingStartsFromWhereTheObjectIs() {
        val f = frame()
        val start = floatArrayOf(1f, 2f, 3f)
        val a = px(f, 1f, 2f, 3f)
        val b = px(f, 1f, 2f + 1.5f, 3f)
        nearV(floatArrayOf(1f, 3.5f, 3f), StudioGizmo.moved(f, W, H, start, StudioGizmo.AXIS_Y, a[0], a[1], b[0], b[1]), 0.02f)
    }

    @Test
    fun draggingTheSquareMovesTheObjectOverTheFloor() {
        val f = frame()
        val start = floatArrayOf(0f, 0.5f, 0f)
        val a = px(f, 0f, 0.5f, 0f)
        val b = px(f, 1f, 0.5f, 3f)
        nearV(floatArrayOf(1f, 0.5f, 3f), StudioGizmo.moved(f, W, H, start, StudioGizmo.FLOOR, a[0], a[1], b[0], b[1]), 0.02f)
    }

    @Test
    fun anArrowThatPointsAtTheCameraSaysNothing() {
        val f = frame(yaw = 0f, pitch = 0f)
        assertNull(StudioGizmo.moved(f, W, H, floatArrayOf(0f, 0f, 0f), StudioGizmo.AXIS_Z, 180f, 135f, 200f, 150f))
    }

    @Test
    fun theFloorSeenEdgeOnSaysNothing() {
        val f = frame(yaw = 0f, pitch = 0f)
        assertNull(StudioGizmo.moved(f, W, H, floatArrayOf(0f, 0f, 0f), StudioGizmo.FLOOR, 180f, 135f, 200f, 150f))
    }

    @Test
    fun snappingRoundsToTheStep() {
        near(1.25f, StudioGizmo.snap(1.3f, 0.25f), 1e-5f)
        near(-0.5f, StudioGizmo.snap(-0.4f, 0.5f), 1e-5f)
        near(1.234f, StudioGizmo.snap(1.234f, 0f), 1e-5f)
        val f = frame()
        val a = px(f, 0f, 0f, 0f)
        val b = px(f, 1.37f, 0f, 0f)
        nearV(floatArrayOf(1.5f, 0f, 0f), StudioGizmo.moved(f, W, H, floatArrayOf(0f, 0f, 0f), StudioGizmo.AXIS_X, a[0], a[1], b[0], b[1], 0.5f), 1e-4f)
    }

    @Test
    fun theSnapStepFollowsTheSizeOfTheScene() {
        near(0.1f, StudioGizmo.niceStep(5f), 1e-6f)
        near(0.25f, StudioGizmo.niceStep(12.5f), 1e-6f)
        near(0.5f, StudioGizmo.niceStep(25f), 1e-6f)
        near(1f, StudioGizmo.niceStep(50f), 1e-6f)
        near(0.01f, StudioGizmo.niceStep(0.5f), 1e-6f)
        assertTrue(StudioGizmo.niceStep(0f) > 0f)
    }

    // ------------------------------------------------------------------ animation files

    private class Bin {
        val bb: ByteBuffer = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
        fun at(): Int = bb.position()
        fun f(vararg v: Float): Int { val o = at(); for (x in v) bb.putFloat(x); return o }
        fun bytes(): ByteArray = bb.array().copyOf(at())
    }

    /**
     * An animation-only .gltf, as Mixamo's "without skin" makes it: nodes Armature (scaled 0.01) > Hips (y = 100) > Spine (y = 10) >
     * Neck (y = 10), no mesh and no skin. [prefix] is the namespace of the bone names. One clip [clipName]: Hips move from y = 100 to
     * 120, Spine and Neck turn 90 degrees about Z.
     */
    private fun animFile(prefix: String = "mixamorig:", clipName: String = "mixamo.com", extraClip: Boolean = false): ByteArray {
        val bin = Bin()
        val times = bin.f(0f, 1f)
        val tr = bin.f(0f, 100f, 0f, 0f, 120f, 0f)
        val h = sqrt(0.5f)
        val rot = bin.f(0f, 0f, 0f, 1f, 0f, 0f, h, h)
        val b64 = java.util.Base64.getEncoder().encodeToString(bin.bytes())
        fun clip(name: String) = """{"name":"$name","samplers":[{"input":0,"output":1},{"input":0,"output":2}],"channels":[
            {"sampler":0,"target":{"node":1,"path":"translation"}},
            {"sampler":1,"target":{"node":2,"path":"rotation"}},
            {"sampler":1,"target":{"node":3,"path":"rotation"}}]}"""
        val clips = clip(clipName) + (if (extraClip) "," + clip("second") else "")
        val json = """
        {"asset":{"version":"2.0"},
         "scene":0,"scenes":[{"nodes":[0]}],
         "nodes":[{"name":"Armature","children":[1],"scale":[0.01,0.01,0.01]},
                  {"name":"${prefix}Hips","children":[2],"translation":[0,100,0]},
                  {"name":"${prefix}Spine","children":[3],"translation":[0,10,0]},
                  {"name":"${prefix}Neck","translation":[0,10,0]}],
         "buffers":[{"byteLength":${bin.at()},"uri":"data:application/octet-stream;base64,$b64"}],
         "bufferViews":[{"buffer":0,"byteOffset":$times,"byteLength":8},{"buffer":0,"byteOffset":$tr,"byteLength":24},{"buffer":0,"byteOffset":$rot,"byteLength":32}],
         "accessors":[{"bufferView":0,"componentType":5126,"count":2,"type":"SCALAR"},{"bufferView":1,"componentType":5126,"count":2,"type":"VEC3"},{"bufferView":2,"componentType":5126,"count":2,"type":"VEC4"}],
         "animations":[$clips]}
        """
        return json.toByteArray(Charsets.UTF_8)
    }

    /** The bones of a model in the same rig at 1/100 the size: Hips at y = 1, Spine and Neck 0.1 up. */
    private fun target(prefix: String = "mixamorig:", withNeck: Boolean = true): Skeleton {
        val names = if (withNeck) arrayOf("Armature", "${prefix}Hips", "${prefix}Spine", "${prefix}Neck") else arrayOf("Armature", "${prefix}Hips", "${prefix}Spine")
        val n = names.size
        val parent = IntArray(n) { it - 1 }
        val restT = FloatArray(n * 3)
        restT[4] = 1f; restT[7] = 0.1f
        if (n > 3) restT[10] = 0.1f
        val restR = FloatArray(n * 4) { if (it % 4 == 3) 1f else 0f }
        val restS = FloatArray(n * 3) { 1f }
        return Skeleton(names, parent, restT, restR, restS, IntArray(0), FloatArray(0))
    }

    private fun model(sk: Skeleton? = target()) = ModelData(emptyList(), sk)

    @Test
    fun anAnimationFileLoadsWithoutAMeshOrSkin() {
        val d = GltfParser.parseAnimations(animFile()) { null }
        assertTrue(d.parts.isEmpty())
        assertEquals(listOf("mixamo.com"), d.clips.keys.toList())
        val sk = d.skeleton!!
        assertEquals(4, sk.size)
        assertEquals(1, sk.indexOf("mixamorig:Hips"))
        assertEquals(3, d.clips["mixamo.com"]!!.channels.size)
        near(1f, d.clips["mixamo.com"]!!.duration)
    }

    @Test
    fun aModelFileStillNeedsAMesh() {
        val e = runCatching { GltfParser.parse(animFile()) { null } }.exceptionOrNull()
        assertNotNull(e)
    }

    @Test
    fun boneNamesMeetWithoutPrefixCaseOrPunctuation() {
        assertEquals(AnimRetarget.key("mixamorig:Hips"), AnimRetarget.key("Hips"))
        assertEquals(AnimRetarget.key("mixamorig9:LeftArm"), AnimRetarget.key("mixamorig_LeftArm"))
        assertEquals("leftarm", AnimRetarget.key("Left_Arm"))
        assertEquals("hips", AnimRetarget.key("Armature|Hips"))
    }

    @Test
    fun clipsAreMovedOntoTheBonesOfTheModelByName() {
        val src = GltfParser.parseAnimations(animFile()) { null }
        val r = AnimRetarget.retarget(target(), src.skeleton!!, src.clips.values)
        assertEquals(3, r.matchedChannels)
        assertEquals(3, r.totalChannels)
        val c = r.clips.single()
        // the hips' translation is scaled by the model's rest offset / the file's: 1 / 100
        val hips = c.channels.first { it.path == AnimChannel.T }
        assertEquals(1, hips.joint)
        nearV(floatArrayOf(0f, 1f, 0f), hips.values.copyOfRange(0, 3), 1e-4f)
        nearV(floatArrayOf(0f, 1.2f, 0f), hips.values.copyOfRange(3, 6), 1e-4f)
        // rotations are kept
        val spine = c.channels.first { it.joint == 2 }
        nearV(floatArrayOf(0f, 0f, sqrt(0.5f), sqrt(0.5f)), spine.values.copyOfRange(4, 8), 1e-4f)
    }

    @Test
    fun differentNamespacesStillMatch() {
        val src = GltfParser.parseAnimations(animFile(prefix = "mixamorig9:")) { null }
        val r = AnimRetarget.retarget(target(prefix = "mixamorig:"), src.skeleton!!, src.clips.values)
        assertEquals(3, r.matchedChannels)
        val plain = GltfParser.parseAnimations(animFile(prefix = "")) { null }
        assertEquals(3, AnimRetarget.retarget(target(), plain.skeleton!!, plain.clips.values).matchedChannels)
    }

    @Test
    fun bonesTheModelDoesNotHaveAreDroppedAndNamed() {
        val src = GltfParser.parseAnimations(animFile()) { null }
        val r = AnimRetarget.retarget(target(withNeck = false), src.skeleton!!, src.clips.values)
        assertEquals(2, r.matchedChannels)
        assertEquals(3, r.totalChannels)
        assertEquals(listOf("mixamorig:Neck"), r.missingBones)
        assertEquals(2, r.clips.single().channels.size)
    }

    @Test
    fun anAnimationFileAddsItsClipUnderTheFileName() {
        val files = mapOf("anim/walk.gltf" to animFile(), "anim/two.gltf" to animFile(extraClip = true))
        val read = { p: String -> files[p] }
        val one = AnimRetarget.attach(model(), listOf("anim/walk.gltf"), read)
        assertEquals(listOf("walk"), one.clips.keys.toList())
        assertEquals("walk", one.clips["walk"]!!.name)
        // a file with two clips keeps their names; "mixamo.com" and "second" are new here
        val two = AnimRetarget.attach(model(), listOf("anim/two.gltf"), read)
        assertEquals(setOf("mixamo.com", "second"), two.clips.keys)
        // the same names again get the file's name in front, and the model's own clips stay
        val both = AnimRetarget.attach(two, listOf("anim/two.gltf"), read)
        assertEquals(setOf("mixamo.com", "second", "two:mixamo.com", "two:second"), both.clips.keys)
        assertTrue(both.skeleton === two.skeleton)
    }

    @Test
    fun noAnimationFilesChangeNothing() {
        val m = model()
        assertTrue(AnimRetarget.attach(m, emptyList()) { null } === m)
    }

    @Test
    fun animationsNeedBonesToLandOn() {
        val e = runCatching { AnimRetarget.attach(model(null), listOf("walk.gltf")) { animFile() } }.exceptionOrNull()
        assertNotNull(e)
        assertTrue(e!!.message!!.contains("no bones"))
    }

    @Test
    fun aMissingOrForeignAnimationFileIsReported() {
        val missing = runCatching { AnimRetarget.attach(model(), listOf("nope.glb")) { null } }.exceptionOrNull()
        assertTrue(missing!!.message!!.contains("nope.glb"))
        val other = runCatching { AnimRetarget.attach(model(), listOf("walk.fbx")) { ByteArray(4) } }.exceptionOrNull()
        assertTrue(other!!.message!!.contains("walk.fbx"))
    }

    @Test
    fun animationsForOtherBonesAreRefused() {
        val e = runCatching { AnimRetarget.attach(model(), listOf("walk.gltf")) { animFile(prefix = "Robot_") } }.exceptionOrNull()
        assertNotNull(e)
        assertTrue(e!!.message!!.contains("none of the bones"))
    }

    // ------------------------------------------------------------------ the `anims` option of a model

    @Test
    fun theAnimsOptionIsReadAndTheFilesAreListed() {
        val scene = mapOf(
            "models" to mapOf(
                "hero" to mapOf("src" to "m/hero.glb", "anims" to listOf("a/walk.glb", "a/walk.glb", "a/run.glb", 5)),
                "solo" to mapOf("src" to "m/solo.glb", "anims" to "a/idle.glb"),
                "plain" to "m/plain.glb"
            ),
            "objects" to emptyList<Any>()
        )
        val spec = SceneParser.parse(scene)!!
        assertEquals(listOf("a/walk.glb", "a/run.glb"), spec.models["hero"]!!.anims)
        assertEquals(listOf("a/idle.glb"), spec.models["solo"]!!.anims)
        assertTrue(spec.models["plain"]!!.anims.isEmpty())
        assertEquals(setOf("m/hero.glb", "a/walk.glb", "a/run.glb", "m/solo.glb", "a/idle.glb", "m/plain.glb"), spec.modelFiles().toSet())
    }

    @Test
    fun otherAnimationFilesMakeAnotherModel() {
        val a = SceneModelSpec("m/hero.glb", null, "none", 0f, 1f)
        val b = SceneModelSpec("m/hero.glb", null, "none", 0f, 1f, listOf("walk.glb"))
        assertFalse(a.key == b.key)
        assertEquals(b.key, SceneModelSpec("m/hero.glb", null, "none", 0f, 1f, listOf("walk.glb")).key)
    }
    // ------------------------------------------------------------------ writing `anims` into the code

    @Test
    fun aPlainModelEntryBecomesAnObjectWithAnims() {
        val js = "const s = { models: { hero: \"m/hero.glb\", rock: \"rock.obj\" }, objects: [] };"
        val e = SceneSource.addAnim(js, "hero", "a/walk.glb", false)!!
        assertEquals("const s = { models: { hero: { src: \"m/hero.glb\", anims: [\"a/walk.glb\"] }, rock: \"rock.obj\" }, objects: [] };", e.source)
        assertEquals(1, e.line)
        val lua = "local s = { models = { hero = \"m/hero.glb\" } }"
        assertEquals("local s = { models = { hero = { src = \"m/hero.glb\", anims = { \"a/walk.glb\" } } } }", SceneSource.addAnim(lua, "hero", "a/walk.glb", true)!!.source)
    }

    @Test
    fun anObjectEntryGetsAnimsOrOneMoreFile() {
        val a = "models: { hero: { src: \"hero.glb\", fit: 2 } }"
        val b = SceneSource.addAnim(a, "hero", "walk.glb", false)!!.source
        assertEquals("models: { hero: { src: \"hero.glb\", fit: 2, anims: [\"walk.glb\"] } }", b)
        val c = SceneSource.addAnim(b, "hero", "run.glb", false)!!.source
        assertEquals("models: { hero: { src: \"hero.glb\", fit: 2, anims: [\"walk.glb\", \"run.glb\"] } }", c)
        assertNull(SceneSource.addAnim(c, "hero", "run.glb", false))
        val empty = "models: { hero: { src: \"hero.glb\", anims: [] } }"
        assertEquals("models: { hero: { src: \"hero.glb\", anims: [\"x.glb\"] } }", SceneSource.addAnim(empty, "hero", "x.glb", false)!!.source)
        val single = "models: { hero: { src: \"hero.glb\", anims: \"a.glb\" } }"
        assertEquals("models: { hero: { src: \"hero.glb\", anims: [\"a.glb\", \"b.glb\"] } }", SceneSource.addAnim(single, "hero", "b.glb", false)!!.source)
        val multi = "models: {\n  hero: {\n    src: \"hero.glb\",\n    fit: 2,\n  },\n}"
        assertTrue(SceneSource.addAnim(multi, "hero", "w.glb", false)!!.source.contains("fit: 2, anims: [\"w.glb\"] }"))
    }

    @Test
    fun animsAreOnlyWrittenWhereTheCodeIsPlain() {
        assertNull(SceneSource.addAnim("models: { hero: \"hero.glb\" }", "zed", "w.glb", false))
        assertNull(SceneSource.addAnim("models: { hero: pick(\"hero.glb\") }", "hero", "w.glb", false))
        assertNull(SceneSource.addAnim("const x = 1;", "hero", "w.glb", false))
        // a comment at the end of the entry would swallow the insertion
        assertNull(SceneSource.addAnim("models: { hero: { src: \"hero.glb\" // main\n } }", "hero", "w.glb", false))
        // a models-like word in a string or a comment is not the declaration
        assertNull(SceneSource.addAnim("// models: { hero: \"a.glb\" }\nconst y = 2;", "hero", "w.glb", false))
    }

    // ------------------------------------------------------------------ rotate and scale handles (beta 61)

    private fun axisRotation(n: FloatArray, deg: Float): FloatArray {
        val t = Math.toRadians(deg.toDouble())
        val c = Math.cos(t).toFloat()
        val s = Math.sin(t).toFloat()
        val x = n[0]; val y = n[1]; val z = n[2]; val k = 1 - c
        return floatArrayOf(
            c + x * x * k, y * x * k + z * s, z * x * k - y * s, 0f,
            x * y * k - z * s, c + y * y * k, z * y * k + x * s, 0f,
            x * z * k + y * s, y * z * k - x * s, c + z * z * k, 0f,
            0f, 0f, 0f, 1f
        )
    }

    @Test
    fun eachRotationRingTurnsExactlyOneEulerAngle() {
        val rot = floatArrayOf(30f, 50f, -20f)
        for (a in 0 until 3) {
            val want = Mat4.multiply(axisRotation(StudioGizmo.ringAxes(rot)[a], 25f), Mat4.rotation(rot[0], rot[1], rot[2]))
            val turned = rot.copyOf().also { it[a] += 25f }
            val got = Mat4.rotation(turned[0], turned[1], turned[2])
            for (i in 0 until 16) near(want[i], got[i], 1e-4f)
        }
    }

    @Test
    fun aFingerGoingRoundARingTurnsThatAngle() {
        val f = frame(yaw = 35f, pitch = 30f)
        val origin = floatArrayOf(0.5f, 0f, -1f)
        val rot = floatArrayOf(30f, 50f, -20f)
        val ring = StudioGizmo.ringLayout(f, W, H, origin, rot)
        val p0 = ring.rings[1][5]!!
        val p1 = ring.rings[1][11]!!
        assertEquals(1, StudioGizmo.hitRing(ring, p0[0], p0[1]))
        val r = StudioGizmo.rotated(f, W, H, origin, rot, 1, p0[0], p0[1], p1[0], p1[1])
        assertNotNull(r)
        near(45f, Math.abs(r!![1] - rot[1]), 1.5f)
        near(rot[0], r[0], 1e-4f)
        near(rot[2], r[2], 1e-4f)
        val snapped = StudioGizmo.rotated(f, W, H, origin, rot, 1, p0[0], p0[1], p1[0], p1[1], 15f)!!
        near(0f, (snapped[1] / 15f) - Math.round(snapped[1] / 15f), 1e-3f)
    }

    @Test
    fun aRingSeenEdgeOnTurnsNothing() {
        // looking along the floor, the Y ring is a line: a finger on it says nothing about the angle
        val f = frame(yaw = 0f, pitch = 0f)
        assertNull(StudioGizmo.rotated(f, W, H, floatArrayOf(0f, 0f, 0f), floatArrayOf(0f, 0f, 0f), 1, 100f, 135f, 140f, 135f))
    }

    @Test
    fun anArrowDraggedByItsOwnLengthDoublesThatScale() {
        val f = frame(yaw = 35f, pitch = 30f)
        val origin = floatArrayOf(0.5f, 0f, -1f)
        val rot = floatArrayOf(30f, 50f, -20f)
        val axes = StudioGizmo.localAxes(rot)
        val lay = StudioGizmo.layout(f, W, H, origin, 52f, axes)
        val tip = lay.tips[0]!!
        assertEquals(0, StudioGizmo.hit(lay, tip[0], tip[1]))
        val far = px(f, origin[0] + axes[0][0] * lay.worldLength * 2, origin[1] + axes[0][1] * lay.worldLength * 2, origin[2] + axes[0][2] * lay.worldLength * 2)
        val s = StudioGizmo.scaled(f, W, H, origin, rot, floatArrayOf(1f, 2f, 1f), 0, lay.worldLength, tip[0], tip[1], far[0], far[1])
        assertNotNull(s)
        near(2f, s!![0], 0.1f)
        near(2f, s[1], 1e-4f)
        near(1f, s[2], 1e-4f)
    }

    @Test
    fun theMiddleSquareScalesAllThreeAndNeverToZero() {
        val f = frame()
        val origin = floatArrayOf(0f, 0f, 0f)
        val lay = StudioGizmo.layout(f, W, H, origin)
        val c = lay.centre!!
        val up = StudioGizmo.scaled(f, W, H, origin, floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 2f, 1f), StudioGizmo.FLOOR, lay.worldLength, c[0], c[1], c[0], c[1] - 100f)!!
        near(2f, up[0], 1e-3f)
        near(4f, up[1], 1e-3f)
        val down = StudioGizmo.scaled(f, W, H, origin, floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f), StudioGizmo.FLOOR, lay.worldLength, c[0], c[1], c[0], c[1] + 500f)!!
        assertTrue(down.all { it >= 0.01f })
    }
}
