package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class FrustumTest {
    private fun camera(r: Random): FloatArray {
        val eye = floatArrayOf(r.nextFloat() * 20f - 10f, r.nextFloat() * 10f, r.nextFloat() * 20f - 10f)
        val yaw = Math.toRadians(r.nextDouble() * 360.0)
        val pitch = Math.toRadians(r.nextDouble() * 80.0 - 40.0)
        val fwd = Mat4.normalize(floatArrayOf((Math.cos(pitch) * Math.sin(yaw)).toFloat(), Math.sin(pitch).toFloat(), (-Math.cos(pitch) * Math.cos(yaw)).toFloat()))
        val right = Mat4.normalize(Mat4.cross(fwd, floatArrayOf(0f, 1f, 0f)))
        val up = Mat4.cross(right, fwd)
        val proj = Mat4.perspective(30f + r.nextFloat() * 90f, 0.5f + r.nextFloat() * 2f, 0.05f + r.nextFloat(), 20f + r.nextFloat() * 300f)
        return Mat4.multiply(proj, Mat4.view(eye, right, up, fwd))
    }

    /** A thousand random cameras and objects: the new test must say exactly what SceneEffects.visible says. */
    @Test
    fun sameAnswerAsTheBoxTest() {
        val r = Random(7)
        val f = Frustum()
        var seen = 0
        var hidden = 0
        repeat(2000) {
            val vp = camera(r)
            f.set(vp)
            repeat(25) {
                val pos = floatArrayOf(r.nextFloat() * 120f - 60f, r.nextFloat() * 30f - 5f, r.nextFloat() * 120f - 60f)
                val rot = floatArrayOf(r.nextFloat() * 360f, r.nextFloat() * 360f, r.nextFloat() * 360f)
                val sc = floatArrayOf(0.05f + r.nextFloat() * 6f, 0.05f + r.nextFloat() * 6f, 0.05f + r.nextFloat() * 6f)
                val model = Mat4.trs(pos, rot, sc)
                val b = floatArrayOf(-r.nextFloat() * 2f, -r.nextFloat() * 2f, -r.nextFloat() * 2f, r.nextFloat() * 3f, r.nextFloat() * 3f, r.nextFloat() * 3f)
                val grow = if (r.nextBoolean()) 0.02f else 0.6f
                val want = SceneEffects.visible(vp, model, b, grow)
                assertEquals(want, f.visible(vp, model, b, grow))
                if (want) seen++ else hidden++
            }
        }
        // the test is only worth something when both answers come up often
        assertTrue(seen > 2000)
        assertTrue(hidden > 2000)
    }

    @Test
    fun theSphereNeverHidesWhatTheBoxShows() {
        val r = Random(11)
        val f = Frustum()
        repeat(3000) {
            val vp = camera(r)
            f.set(vp)
            val model = Mat4.trs(
                floatArrayOf(r.nextFloat() * 60f - 30f, r.nextFloat() * 20f, r.nextFloat() * 60f - 30f),
                floatArrayOf(r.nextFloat() * 360f, r.nextFloat() * 360f, 0f), floatArrayOf(1f + r.nextFloat() * 3f, 1f, 1f + r.nextFloat() * 3f)
            )
            val b = floatArrayOf(-1f, -1f, -1f, 1f, 1f, 1f)
            if (SceneEffects.visible(vp, model, b, 0.02f)) assertTrue(f.visible(vp, model, b, 0.02f))
        }
    }
}
