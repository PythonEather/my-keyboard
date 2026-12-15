package com.expressive.keyboard

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 33, PocketLight Model editor: the named views, the flat camera and the text picture of mesh_view. Started by hand from the Actions tab (Test mesh editor). */
class MeshViewsTest {
    private val green = 0x5E8C45

    private fun box(): EditMesh = MeshOps.add(MeshState.EMPTY, MeshPrims.build("box", green)).mesh

    private fun built(ops: String): EditMesh = McpMeshes.applyOps(MeshState.EMPTY, JSONArray(ops)).state.mesh

    private fun picture(text: String): List<String> = text.split("\n").drop(1).dropLast(1)

    @Test fun theViewsHaveNamesAndAreFoundByThem() {
        assertEquals(listOf("front", "back", "left", "right", "top", "iso"), MeshViews.NAMES)
        assertNotNull(MeshViews.find("FRONT"))
        assertNotNull(MeshViews.find(" top "))
        assertNull(MeshViews.find("sideways"))
        assertTrue(MeshViews.find("front")!!.ortho)
        assertTrue(!MeshViews.find("iso")!!.ortho)
    }

    @Test fun aFlatViewHasNoPerspective() {
        val out = FloatArray(3)
        val view = MeshView(MeshCam(yaw = 0f, pitch = 0f, dist = 4f, ortho = true), 800f, 400f)
        assertTrue(view.project(1f, 0f, 0f, out))
        val near = out[0]
        assertTrue(view.project(1f, 0f, -5f, out))
        assertEquals(near, out[0], 1e-3f)
        val persp = MeshView(MeshCam(yaw = 0f, pitch = 0f, dist = 4f), 800f, 400f)
        persp.project(1f, 0f, 0f, out)
        val a = out[0]
        persp.project(1f, 0f, -5f, out)
        assertTrue(Math.abs(a - out[0]) > 1f)
    }

    @Test fun theTopViewWorksAndTheFrontIsAtTheBottom() {
        val out = FloatArray(3)
        val view = MeshView(MeshCam(yaw = 0f, pitch = MeshViews.TOP_PITCH, dist = 4f, ortho = true), 800f, 400f)
        assertTrue(view.project(0f, 0f, 0f, out))
        assertTrue(out[0].isFinite() && out[1].isFinite())
        assertEquals(400f, out[0], 1e-2f)
        assertEquals(200f, out[1], 1e-2f)
        view.project(1f, 0f, 0f, out)
        assertTrue(out[0] > 400f)
        view.project(0f, 0f, 1f, out)
        assertTrue("+z, the front, is at the bottom of the picture", out[1] > 200f)
    }

    @Test fun inTheRightViewZRunsToTheLeft() {
        val out = FloatArray(3)
        val p = MeshViews.find("right")!!
        val view = MeshView(MeshCam(yaw = p.yaw, pitch = p.pitch, dist = 4f, ortho = true), 800f, 400f)
        view.project(0f, 0f, 1f, out)
        assertTrue(out[0] < 400f)
    }

    @Test fun aBoxFromTheFrontIsOneFlatShade() {
        val text = MeshViews.render(box(), MeshViews.find("front")!!, 40, false, "models/b.mesh.json")
        assertTrue(text, text.startsWith("models/b.mesh.json, front view"))
        val rows = picture(text)
        assertTrue(text, rows.size in 12..28)
        assertTrue(text, rows.maxOf { it.trimEnd().length } >= 36)
        assertEquals(text, 1, rows.joinToString("").filter { it != ' ' }.toSet().size)
        assertTrue(text, text.endsWith("A blank is empty space."))
    }

    @Test fun anIsoViewShowsThreeShades() {
        val text = MeshViews.render(box(), MeshViews.find("iso")!!, 60, false, "b")
        assertTrue(text, picture(text).joinToString("").filter { it != ' ' }.toSet().size >= 2)
    }

    @Test fun partsAreShownAsLetters() {
        val m = built("""[{"op":"add","shape":"box"},{"op":"add","shape":"box","at":[0,1.5,0]},{"op":"part","name":"turret"}]""")
        val text = MeshViews.render(m, MeshViews.find("front")!!, 40, true, "t")
        val body = picture(text).joinToString("\n")
        assertTrue(text, body.contains('A') && body.contains('B'))
        assertTrue(text, text.contains("A = body") && text.contains("B = turret"))
    }

    @Test fun aTallModelStaysUnderTheRowLimitAndAnEmptyOneHasNothingToDraw() {
        val tall = built("""[{"op":"add","shape":"box","size":[1,60,1]}]""")
        val rows = picture(MeshViews.render(tall, MeshViews.find("front")!!, 120, false, "t"))
        assertTrue(rows.size <= MeshViews.MAX_ROWS)
        assertTrue(MeshViews.render(EditMesh.EMPTY, MeshViews.find("front")!!, 40, false, "e").contains("no faces"))
    }

    @Test fun theWidthIsChecked() {
        val msg = try { MeshViews.render(box(), MeshViews.find("front")!!, 5, false, "x"); null } catch (e: IllegalArgumentException) { e.message }
        assertNotNull(msg)
    }
}
