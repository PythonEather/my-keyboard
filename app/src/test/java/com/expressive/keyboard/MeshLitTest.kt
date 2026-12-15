package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 34, PocketLight Model editor: the lit view (MeshLit). Started by hand from the Actions tab (Test mesh editor). */
class MeshLitTest {
    private val green = 0x5E8C45

    private fun box(): EditMesh = MeshOps.add(MeshState.EMPTY, MeshPrims.build("box", green)).mesh

    private fun lit(cam: MeshCam, w: Int, h: Int, light: String = MeshLit.SUN, white: Boolean = false, mesh: EditMesh = box()): MeshLit.Picture {
        val p = MeshLit.render(MeshLit.Cache(), mesh, cam, w, h, light, white)
        assertNotNull(p)
        return p!!
    }

    private fun covered(p: MeshLit.Picture): IntArray {
        var x0 = Int.MAX_VALUE; var y0 = Int.MAX_VALUE; var x1 = -1; var y1 = -1
        for (y in 0 until p.h) for (x in 0 until p.w) if (p.pixels[y * p.w + x] ushr 24 != 0) {
            if (x < x0) x0 = x
            if (x > x1) x1 = x
            if (y < y0) y0 = y
            if (y > y1) y1 = y
        }
        return intArrayOf(x0, y0, x1, y1)
    }

    /** The box on the screen as the editor sees it: the smallest rectangle round its eight corners. */
    private fun editorBox(mesh: EditMesh, cam: MeshCam, w: Int, h: Int): FloatArray {
        val b = mesh.bounds()
        val v = MeshView(cam, w.toFloat(), h.toFloat())
        val out = FloatArray(3)
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (i in 0 until 8) {
            val x = if (i and 1 == 0) b[0] else b[3]
            val y = if (i and 2 == 0) b[1] else b[4]
            val z = if (i and 4 == 0) b[2] else b[5]
            assertTrue(v.project(x, y, z, out))
            x0 = minOf(x0, out[0]); x1 = maxOf(x1, out[0]); y0 = minOf(y0, out[1]); y1 = maxOf(y1, out[1])
        }
        return floatArrayOf(x0, y0, x1, y1)
    }

    private fun alpha(p: Int) = p ushr 24
    private fun red(p: Int) = p shr 16 and 255
    private fun green(p: Int) = p shr 8 and 255
    private fun blue(p: Int) = p and 255
    private fun grey(p: Int) = (red(p) + green(p) + blue(p)) / 3

    @Test fun theLitPictureHasTheModelAndAClearBackground() {
        val p = lit(MeshCam(), 240, 160)
        assertEquals(240, p.w)
        assertEquals(160, p.h)
        assertTrue(p.triangles > 0)
        var solid = 0
        for (px in p.pixels) {
            assertTrue("a pixel is either empty or fully drawn", px == 0 || alpha(px) == 255)
            if (px != 0) solid++
        }
        assertTrue("the box covers a good part of the picture ($solid)", solid > 2000)
        assertEquals("the corner is background, so the grid shows through", 0, p.pixels[0])
    }

    @Test fun theLitPictureLiesUnderTheEditorsOwnProjection() {
        val mesh = box()
        val cams = listOf(
            MeshCam(),
            MeshCam(yaw = 2.2f, pitch = 0.2f, dist = 4.5f),
            MeshCam(yaw = 0f, pitch = 0f, dist = 3f, ortho = true),
            MeshCam(yaw = 0f, pitch = 1.5f, dist = 3f, ortho = true),
            MeshCam(yaw = 1.1f, pitch = 0.3f, dist = 3.2f, tx = 0.2f, ty = -0.1f, tz = 0.1f)
        )
        val sizes = listOf(240 to 160, 160 to 240, 200 to 200)
        for (cam in cams) for ((w, h) in sizes) {
            val want = editorBox(mesh, cam, w, h)
            val got = covered(lit(cam, w, h, mesh = mesh))
            val what = "cam $cam on $w x $h: editor ${want.toList()} lit ${got.toList()}"
            assertEquals(what, want[0], got[0].toFloat(), 3f)
            assertEquals(what, want[1], got[1].toFloat(), 3f)
            assertEquals(what, want[2], got[2].toFloat() + 1f, 3f)
            assertEquals(what, want[3], got[3].toFloat() + 1f, 3f)
        }
    }

    @Test fun theColourOfTheFacesComesThrough() {
        val cam = MeshCam()
        val p = lit(cam, 240, 160)
        val b = box().bounds()
        val v = MeshView(cam, 240f, 160f)
        val out = FloatArray(3)
        assertTrue(v.project((b[0] + b[3]) / 2f, b[4], (b[2] + b[5]) / 2f, out))
        val px = p.pixels[out[1].toInt() * p.w + out[0].toInt()]
        assertEquals(255, alpha(px))
        assertTrue("a green box is greener than red (${red(px)}, ${green(px)}, ${blue(px)})", green(px) > red(px) && green(px) > blue(px))
        val white = lit(cam, 240, 160, white = true)
        val wp = white.pixels[out[1].toInt() * white.w + out[0].toInt()]
        assertTrue("white colour shows only the light (${red(wp)}, ${green(wp)}, ${blue(wp)})", Math.abs(red(wp) - blue(wp)) < 40 && grey(wp) > grey(px))
    }

    @Test fun theSunStaysWhereItIsInTheWorld() {
        val b = box().bounds()
        val top = floatArrayOf((b[0] + b[3]) / 2f, b[4], (b[2] + b[5]) / 2f)
        fun topGrey(cam: MeshCam, light: String): Int {
            val p = lit(cam, 240, 160, light, white = true)
            val out = FloatArray(3)
            assertTrue(MeshView(cam, 240f, 160f).project(top[0], top[1], top[2], out))
            return grey(p.pixels[out[1].toInt() * p.w + out[0].toInt()])
        }
        val a = topGrey(MeshCam(yaw = 0.6f, pitch = 0.6f), MeshLit.SUN)
        val c = topGrey(MeshCam(yaw = 2.4f, pitch = 0.6f), MeshLit.SUN)
        // the top face looks the same from any side, as the sun does not move with the eye
        assertEquals("sun: top face seen from two sides ($a, $c)", a.toFloat(), c.toFloat(), 4f)
        assertTrue("the top face is lit, not black ($a)", a > 60)
    }

    @Test fun theThreeVisibleFacesAreNotAllTheSameShade() {
        val cam = MeshCam(yaw = 0.6f, pitch = 0.6f)
        val b = box().bounds()
        val mx = (b[0] + b[3]) / 2f; val my = (b[1] + b[4]) / 2f; val mz = (b[2] + b[5]) / 2f
        val p = lit(cam, 240, 160, white = true)
        val v = MeshView(cam, 240f, 160f)
        val out = FloatArray(3)
        fun at(x: Float, y: Float, z: Float): Int { assertTrue(v.project(x, y, z, out)); return grey(p.pixels[out[1].toInt() * p.w + out[0].toInt()]) }
        val shades = setOf(at(mx, b[4], mz) / 6, at(b[3], my, mz) / 6, at(mx, my, b[5]) / 6)
        assertTrue("top, right and front faces should differ, got $shades", shades.size >= 2)
    }

    @Test fun aLightOfTheCameraIsAnotherPictureThanTheSun() {
        val sun = lit(MeshCam(), 120, 80, MeshLit.SUN, white = true)
        val cam = lit(MeshCam(), 120, 80, MeshLit.CAMERA, white = true)
        assertTrue(MeshLit.lights(MeshLit.CAMERA).isEmpty())
        assertEquals(2, MeshLit.lights(MeshLit.SUN).size)
        assertTrue("the two lights should not give the same picture", !sun.pixels.contentEquals(cam.pixels))
    }

    @Test fun anEmptyMeshGivesNoPictureAndANote() {
        val cache = MeshLit.Cache()
        assertNull(MeshLit.render(cache, MeshState.EMPTY.mesh, MeshCam(), 100, 80))
        val text = MeshLit.text(cache, MeshState.EMPTY.mesh, MeshViews.find("front")!!, 60, MeshLit.SUN, "models/none.mesh.json")
        assertTrue(text, text.contains("no faces"))
    }

    @Test fun theModelIsKeptWhileTheMeshIsTheSame() {
        val cache = MeshLit.Cache()
        val m = box()
        val a = cache.modelOf(m)
        val b = cache.modelOf(m)
        assertNotNull(a)
        assertSame(a!!.second, b!!.second)
        val other = box()
        val c = cache.modelOf(other)
        assertNotNull(c)
        assertNotSame(a.second, c!!.second)
        assertNull(cache.problem)
    }

    @Test fun thePictureSizeKeepsTheShapeAndTheLongSideShort() {
        val s = MeshLit.sizeFor(1040, 520)
        assertEquals(MeshLit.MAX_SIDE, s[0])
        assertEquals(MeshLit.MAX_SIDE / 2, s[1])
        val t = MeshLit.sizeFor(300, 900)
        assertEquals(MeshLit.MAX_SIDE, t[1])
        val small = MeshLit.sizeFor(100, 50)
        assertEquals(100, small[0])
        assertEquals(50, small[1])
        val zero = MeshLit.sizeFor(0, 0)
        assertTrue(zero[0] >= 1 && zero[1] >= 1)
    }

    @Test fun theTextPictureShowsTheModelLit() {
        val text = MeshLit.text(MeshLit.Cache(), box(), MeshViews.find("iso")!!, 60, MeshLit.SUN, "models/box.mesh.json")
        val lines = text.split("\n")
        assertTrue(lines.first(), lines.first().contains("lit by the engine"))
        assertTrue(lines.last(), lines.last().startsWith("Brightness"))
        val rows = lines.drop(1).dropLast(1)
        assertTrue("the picture has rows", rows.size >= 6)
        val chars = rows.joinToString("").filter { it != ' ' }.toSet()
        assertTrue("the picture has more than one brightness: $chars", chars.size >= 2)
        assertTrue("no row is wider than the width asked for", rows.all { it.length <= 60 })
    }

    @Test fun theTextPictureOfAFlatViewKeepsTheShapeOfTheModel() {
        val flat = MeshOps.add(MeshState.EMPTY, MeshPrims.build("box", green)).mesh
        val text = MeshLit.text(MeshLit.Cache(), flat, MeshViews.find("front")!!, 40, MeshLit.SUN, "models/box.mesh.json")
        val rows = text.split("\n").drop(1).dropLast(1)
        val width = rows.maxOf { it.length }
        // a unit box seen flat: a character is twice as tall as wide, so the picture is about as many columns as twice the rows
        assertEquals("columns ${width} rows ${rows.size}", width.toFloat(), rows.size * 2f, 6f)
    }

    @Test fun aWidthOutsideTheLimitsIsRefused() {
        var refused = false
        try {
            MeshLit.text(MeshLit.Cache(), box(), MeshViews.find("front")!!, 5, MeshLit.SUN, "x")
        } catch (e: IllegalArgumentException) {
            refused = true
        }
        assertTrue(refused)
    }
}
