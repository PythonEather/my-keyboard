package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 33, PocketLight Model editor: the touch gizmo maths (where the handles are, which one a finger touched, what a drag does). Started by hand from the Actions tab (Test mesh editor). */
class MeshGizmoTest {
    private val green = 0x5E8C45

    private fun boxState(): MeshState = MeshOps.selectAll(MeshOps.add(MeshState.EMPTY, MeshPrims.build("box", green)))

    /** Looking straight at the front, flat, with the origin in the middle of an 800 x 400 screen. */
    private fun front(): MeshView = MeshView(MeshCam(yaw = 0f, pitch = 0f, dist = 4f, ortho = true), 800f, 400f)

    private fun middle(): FloatArray = floatArrayOf(0f, 0f, 0f)

    private fun width(m: EditMesh, axis: Int): Float = m.bounds()[3 + axis] - m.bounds()[axis]

    @Test fun theMiddleIsTheAverageOfThePickedPoints() {
        val st = boxState()
        val c = MeshGizmo.center(st.mesh, st.sel)!!
        for (a in 0 until 3) assertEquals(0f, c[a], 1e-5f)
        assertNull(MeshGizmo.center(st.mesh, emptySet()))
    }

    @Test fun theArmsOfMoveRunRightAndUp() {
        val lay = MeshGizmo.layout(MeshGizmo.MOVE, middle(), front())!!
        assertEquals(400f, lay.cx, 1e-2f)
        assertEquals(200f, lay.cy, 1e-2f)
        assertEquals(400f + MeshGizmo.ARM, lay.hx[0], 0.5f)
        assertEquals(200f, lay.hy[0], 0.5f)
        assertEquals(400f, lay.hx[1], 0.5f)
        assertEquals(200f - MeshGizmo.ARM, lay.hy[1], 0.5f)
        assertTrue("the z arm points at the eye and cannot be dragged", lay.perUnit[2] == 0f)
        assertTrue(lay.perUnit[0] > 0f && lay.perUnit[1] > 0f)
    }

    @Test fun aFingerTouchesTheNearestHandle() {
        val move = MeshGizmo.layout(MeshGizmo.MOVE, middle(), front())!!
        assertEquals(0, MeshGizmo.hit(move, 400f + MeshGizmo.ARM, 205f, 30f))
        assertEquals(1, MeshGizmo.hit(move, 402f, 200f - MeshGizmo.ARM, 30f))
        assertEquals(-1, MeshGizmo.hit(move, 150f, 50f, 30f))
        assertEquals(-1, MeshGizmo.hit(move, 400f, 200f, 30f))
        val scale = MeshGizmo.layout(MeshGizmo.SCALE, middle(), front())!!
        assertEquals(MeshGizmo.CENTER, MeshGizmo.hit(scale, 400f, 200f, 30f))
    }

    @Test fun aHandleBehindTheEyeHasNoGizmo() {
        val persp = MeshView(MeshCam(), 800f, 400f)
        assertNull(MeshGizmo.layout(MeshGizmo.MOVE, floatArrayOf(0f, 0f, 100f), persp))
    }

    @Test fun dragMovesAlongTheAxisAndSnapsToTheStep() {
        val st = boxState()
        val lay = MeshGizmo.layout(MeshGizmo.MOVE, middle(), front())!!
        val free = MeshGizmo.apply(st, lay, 0, MeshGizmo.ARM / 2f, 0f, false, 0.25f, 15f, middle())
        assertEquals(0.5f * lay.len, MeshGizmo.center(free.mesh, free.sel)!![0], 1e-3f)
        assertEquals(0f, MeshGizmo.center(free.mesh, free.sel)!![1], 1e-4f)
        // up on the screen is a smaller y on the screen and a bigger y in the model
        val up = MeshGizmo.apply(st, lay, 1, 0f, -MeshGizmo.ARM / 2f, false, 0.25f, 15f, middle())
        assertEquals(0.5f * lay.len, MeshGizmo.center(up.mesh, up.sel)!![1], 1e-3f)
        val snapped = MeshGizmo.apply(st, lay, 0, MeshGizmo.ARM / 2f, 0f, true, 0.25f, 15f, middle())
        val x = MeshGizmo.center(snapped.mesh, snapped.sel)!![0]
        assertEquals(0f, (x / 0.25f) - Math.round(x / 0.25f), 1e-3f)
        // the start state is not changed (the drag always starts from it)
        assertEquals(0f, MeshGizmo.center(st.mesh, st.sel)!![0], 1e-6f)
    }

    @Test fun anArmThatPointsAtTheEyeDoesNothing() {
        val st = boxState()
        val lay = MeshGizmo.layout(MeshGizmo.MOVE, middle(), front())!!
        assertSame(st, MeshGizmo.apply(st, lay, 2, 50f, 50f, false, 0.25f, 15f, middle()))
    }

    @Test fun scaleGrowsOneAxisOrAllThree() {
        val st = boxState()
        val lay = MeshGizmo.layout(MeshGizmo.SCALE, middle(), front())!!
        val x = MeshGizmo.apply(st, lay, 0, MeshGizmo.ARM, 0f, false, 0.25f, 15f, middle())
        assertEquals(2f, width(x.mesh, 0), 1e-3f)
        assertEquals(1f, width(x.mesh, 1), 1e-3f)
        val all = MeshGizmo.apply(st, lay, MeshGizmo.CENTER, MeshGizmo.ARM / 2f, -MeshGizmo.ARM / 2f, false, 0.25f, 15f, middle())
        for (a in 0 until 3) assertEquals(2f, width(all.mesh, a), 1e-3f)
        val tiny = MeshGizmo.apply(st, lay, 0, -10000f, 0f, false, 0.25f, 15f, middle())
        assertTrue("a scale never goes to zero or below", width(tiny.mesh, 0) > 0.05f)
    }

    @Test fun turnFollowsTheRingAndSnapsToTheDegrees() {
        val st = MeshOps.selectAll(MeshOps.add(MeshState.EMPTY, MeshPrims.place("box", green, floatArrayOf(2f, 1f, 1f), floatArrayOf(0f, 0f, 0f), floatArrayOf(0f, 0f, 0f), 0), 0))
        val lay = MeshGizmo.layout(MeshGizmo.TURN, middle(), front())!!
        assertNotNull(lay)
        assertTrue("the ring of y can be dragged in the front view", lay.perUnit[1] > 0f)
        val quarter = (Math.PI / 2).toFloat() * lay.perUnit[1]
        val turned = MeshGizmo.apply(st, lay, 1, quarter * lay.dx[1], quarter * lay.dy[1], false, 0.25f, 15f, middle())
        val want = MeshOps.rotate(st, 0f, 90f, 0f, middle())
        for (i in want.mesh.pos.indices) assertEquals(want.mesh.pos[i], turned.mesh.pos[i], 1e-2f)
        assertEquals(1f, width(turned.mesh, 0), 1e-2f)
        assertEquals(2f, width(turned.mesh, 2), 1e-2f)
        val snapped = MeshGizmo.apply(st, lay, 1, 0.2f * lay.perUnit[1] * lay.dx[1], 0.2f * lay.perUnit[1] * lay.dy[1], true, 0.25f, 15f, middle())
        val by15 = MeshOps.rotate(st, 0f, 15f, 0f, middle())
        for (i in by15.mesh.pos.indices) assertEquals(by15.mesh.pos[i], snapped.mesh.pos[i], 1e-3f)
    }

    @Test fun theRingPointsStayOnTheirCircle() {
        val c = floatArrayOf(1f, 2f, 3f)
        val out = FloatArray(3)
        for (axis in 0 until 3) for (k in 0 until 12) {
            MeshGizmo.ringPoint(c, 2f, axis, k * 0.5f, out)
            val d = Math.sqrt(((out[0] - c[0]) * (out[0] - c[0]) + (out[1] - c[1]) * (out[1] - c[1]) + (out[2] - c[2]) * (out[2] - c[2])).toDouble())
            assertEquals(2.0, d, 1e-4)
            assertEquals(0f, out[axis] - c[axis], 1e-4f)
        }
    }
}
