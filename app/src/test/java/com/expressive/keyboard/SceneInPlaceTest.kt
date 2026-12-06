package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * 12.1.0 beta 16: the copy of the scene for drawing is made cheaper in two ways, and neither may change what is drawn.
 * 1. A copy shares the material, animation state and pose of its object (a patch puts new ones in before it changes anything).
 * 2. When a patch only changes objects, the map of the last copy is updated in place (copyReusingInPlace).
 * Also the visibility test answers "inside" early (sphereInside): it must say what the box test says.
 */
class SceneInPlaceTest {
    private fun f(a: FloatArray?) = a?.joinToString(",") ?: "-"

    /** Everything the renderer can see of a state, as text (objects in order). */
    private fun sig(s: SceneState): String {
        val sb = StringBuilder()
        sb.append("cam ").append(f(s.camera.pos)).append(' ').append(s.camera.yaw).append(" amb ").append(f(s.ambient)).append('\n')
        for ((k, o) in s.objects) {
            sb.append(k).append(' ').append(o.id).append(' ').append(o.model).append(" p").append(f(o.pos)).append(" r").append(f(o.rot))
                .append(" s").append(f(o.scale)).append(" v").append(o.visible)
            val m = o.material
            sb.append(" m[").append(f(m.color)).append('|').append(f(m.emissive)).append('|').append(m.specular).append('|').append(m.shininess)
                .append('|').append(m.texture).append('|').append(m.unlit).append('|').append(m.doubleSided).append('|').append(m.alphaCut)
                .append('|').append(m.reflect).append('|').append(m.mirror).append(']')
            val a = o.anim
            sb.append(" a[").append(a.cur?.let { "${it.clip}/${it.speed}/${it.loop}" }).append('|').append(a.prev?.clip).append('|').append(a.fade).append(']')
            sb.append(" pose[")
            for ((jn, jp) in o.pose) sb.append(jn).append('=').append(f(jp.rot)).append('/').append(f(jp.pos)).append('/').append(f(jp.scale)).append('/').append(jp.absolute).append(';')
            sb.append("]\n")
        }
        return sb.toString()
    }

    private fun live(n: Int): SceneState {
        val s = SceneState()
        for (i in 0 until n) s.objects["o$i"] = SceneObject("o$i", if (i % 3 == 0) "cube" else "tree")
        return s
    }

    private fun vec(r: Random, lo: Float = -50f, hi: Float = 50f) = listOf(lo + r.nextFloat() * (hi - lo), lo + r.nextFloat() * (hi - lo), lo + r.nextFloat() * (hi - lo))

    private fun fields(r: Random): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        if (r.nextInt(3) > 0) m["pos"] = vec(r)
        if (r.nextInt(4) == 0) m["rot"] = vec(r, 0f, 360f)
        if (r.nextInt(6) == 0) m["scale"] = vec(r, 0.1f, 3f)
        if (r.nextInt(8) == 0) m["visible"] = r.nextBoolean()
        if (r.nextInt(7) == 0) {
            val mat = LinkedHashMap<String, Any?>()
            if (r.nextBoolean()) mat["color"] = listOf(r.nextFloat(), r.nextFloat(), r.nextFloat(), 1f)
            if (r.nextInt(3) == 0) mat["unlit"] = r.nextBoolean()
            if (r.nextInt(5) == 0) mat["texture"] = if (r.nextBoolean()) "" else "pic${r.nextInt(3)}.png"
            if (r.nextInt(5) == 0) mat["specular"] = r.nextFloat() * 2f
            m["material"] = mat
        }
        if (r.nextInt(9) == 0) {
            m["anim"] = when (r.nextInt(4)) {
                0 -> null
                1 -> "walk${r.nextInt(2)}"
                2 -> mapOf("clip" to "walk0", "speed" to r.nextFloat() * 3f)
                else -> mapOf("fade" to r.nextFloat())
            }
        }
        if (r.nextInt(9) == 0) {
            m["pose"] = when (r.nextInt(5)) {
                0 -> null
                1 -> mapOf("head" to null)
                else -> {
                    val p = LinkedHashMap<String, Any?>()
                    repeat(1 + r.nextInt(3)) { p["j${r.nextInt(5)}"] = if (r.nextInt(6) == 0) null else mapOf("rot" to vec(r, 0f, 90f), "mode" to if (r.nextBoolean()) "set" else "add") }
                    p
                }
            }
        }
        return m
    }

    private fun randomPatch(r: Random, s: SceneState, next: IntArray): Map<String, Any?> {
        val ids = s.objects.keys.toList()
        val patch = LinkedHashMap<String, Any?>()
        when (r.nextInt(12)) {
            in 0..5 -> {
                val objs = LinkedHashMap<String, Any?>()
                repeat(1 + r.nextInt(maxOf(1, ids.size / 3))) { if (ids.isNotEmpty()) objs[ids[r.nextInt(ids.size)]] = fields(r) }
                patch["objects"] = objs
            }
            6 -> patch["camera"] = mapOf("pos" to vec(r), "yaw" to r.nextFloat() * 6f)
            7 -> patch["ambient"] = listOf(r.nextFloat(), r.nextFloat(), r.nextFloat())
            8 -> patch["objects"] = mapOf("n${next[0]++}" to mapOf("model" to "cube", "pos" to vec(r)))
            9 -> if (ids.isNotEmpty()) patch["objects"] = mapOf(ids[r.nextInt(ids.size)] to null)
            10 -> {
                // one object taken away and one made in the same patch: the same number of objects, other ids
                if (ids.isNotEmpty()) patch["objects"] = linkedMapOf(ids[0] to fields(r), ids[ids.size - 1] to null, "n${next[0]++}" to mapOf("model" to "tree"))
            }
            else -> if (r.nextInt(6) == 0) patch["objects"] = (0 until 3 + r.nextInt(20)).map { mapOf("id" to "l${next[0]++}", "model" to "cube", "pos" to vec(r)) }
        }
        return patch
    }

    /** Thousands of random patches: the copy updated in place must be the scene a full copy gives, every time. */
    @Test
    fun inPlaceCopyIsTheSameSceneAsAFullCopy() {
        for (seed in 1..40) {
            val r = Random(seed.toLong())
            val s = live(5 + r.nextInt(60))
            val next = intArrayOf(0)
            var snap = s.copy()
            repeat(150) { step ->
                s.apply(randomPatch(r, s, next))
                val now = s.copyReusingInPlace(snap)
                assertEquals("seed $seed step $step", sig(s.copy()), sig(now))
                snap = now
            }
        }
    }

    /** A copy taken earlier is not changed by later patches to the live scene, although it shares material, animation and pose. */
    @Test
    fun aCopyStaysTheSameWhenTheLiveObjectsArePatchedLater() {
        for (seed in 1..40) {
            val r = Random(100L + seed)
            val s = live(30)
            val next = intArrayOf(0)
            repeat(10) { s.apply(randomPatch(r, s, next)) }
            val a = s.copy()
            val before = sig(a)
            repeat(300) { s.apply(randomPatch(r, s, next)) }
            assertEquals("seed $seed", before, sig(a))
        }
    }

    @Test
    fun aPatchThatOnlyChangesObjectsKeepsTheMapAndTheOtherObjects() {
        val s = live(4)
        val s1 = s.copy()
        val b1 = s1.objects["o1"]!!
        val a1 = s1.objects["o0"]!!
        s.apply(mapOf("objects" to mapOf("o0" to mapOf("pos" to listOf(5f, 0f, 0f)))))
        val s2 = s.copyReusingInPlace(s1)
        assertSame(s1.objects, s2.objects)
        assertSame(b1, s2.objects["o1"])
        assertNotSame(a1, s2.objects["o0"])
        assertEquals(5f, s2.objects["o0"]!!.pos[0], 0f)
        // a camera-only patch reuses the map, as before
        s.apply(mapOf("camera" to mapOf("pos" to listOf(1f, 2f, 3f))))
        val s3 = s.copyReusingInPlace(s2)
        assertSame(s2.objects, s3.objects)
        assertEquals(3f, s3.camera.pos[2], 0f)
        // an object taken away: another map, and the order and the rest are right
        s.apply(mapOf("objects" to mapOf("o1" to null)))
        val s4 = s.copyReusingInPlace(s3)
        assertEquals(listOf("o0", "o2", "o3"), s4.objects.keys.toList())
    }

    @Test
    fun aSharedMaterialIsNotChangedThroughTheLiveObject() {
        val s = live(1)
        s.apply(mapOf("objects" to mapOf("o0" to mapOf("material" to mapOf("color" to listOf(1f, 0f, 0f, 1f))))))
        val snap = s.copy()
        assertSame(s.objects["o0"]!!.material, snap.objects["o0"]!!.material)
        s.apply(mapOf("objects" to mapOf("o0" to mapOf("material" to mapOf("color" to listOf(0f, 1f, 0f, 1f), "unlit" to true)))))
        assertNotSame(s.objects["o0"]!!.material, snap.objects["o0"]!!.material)
        assertEquals(1f, snap.objects["o0"]!!.material.color!![0], 0f)
        assertEquals(null, snap.objects["o0"]!!.material.unlit)
        assertEquals(0f, s.objects["o0"]!!.material.color!![0], 0f)
    }

    /** Clusters of objects well inside the view take the early answer: it must still be the answer of the box test. */
    @Test
    fun theEarlyInsideAnswerIsTheBoxAnswer() {
        val r = Random(5)
        val fr = Frustum()
        var seen = 0
        var total = 0
        repeat(300) {
            val eye = floatArrayOf(r.nextFloat() * 4f - 2f, 1f + r.nextFloat() * 3f, 8f + r.nextFloat() * 6f)
            val fwd = Mat4.normalize(floatArrayOf(-eye[0], -eye[1], -eye[2]))
            val right = Mat4.normalize(Mat4.cross(fwd, floatArrayOf(0f, 1f, 0f)))
            val up = Mat4.cross(right, fwd)
            val vp = Mat4.multiply(Mat4.perspective(50f + r.nextFloat() * 40f, 0.5f + r.nextFloat() * 1.5f, 0.1f, 100f), Mat4.view(eye, right, up, fwd))
            fr.set(vp)
            repeat(60) {
                val pos = floatArrayOf(r.nextFloat() * 14f - 7f, r.nextFloat() * 8f - 2f, r.nextFloat() * 14f - 7f)
                val model = Mat4.trs(pos, floatArrayOf(r.nextFloat() * 360f, r.nextFloat() * 360f, r.nextFloat() * 360f), floatArrayOf(0.1f + r.nextFloat() * 1.5f, 0.1f + r.nextFloat() * 1.5f, 0.1f + r.nextFloat() * 1.5f))
                val b = floatArrayOf(-r.nextFloat(), -r.nextFloat(), -r.nextFloat(), r.nextFloat(), r.nextFloat(), r.nextFloat())
                val grow = if (r.nextBoolean()) 0.02f else 0.6f
                val want = SceneEffects.visible(vp, model, b, grow)
                assertEquals(want, fr.visible(vp, model, b, grow))
                total++
                if (want) seen++
            }
        }
        assertTrue(seen > total / 2)
    }
}
