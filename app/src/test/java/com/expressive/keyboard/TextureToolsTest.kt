package com.expressive.keyboard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PocketLight Phase 6.2: the pure part of texture import and create (inspect, PNG writer, makers, resize, paint, sphere preview). */
class TextureToolsTest {
    /** A picture read back from PNG bytes. The Android unit-test classpath has no javax.imageio, so [decode] reads the PNG by hand. */
    private class Decoded(val width: Int, val height: Int, private val argb: IntArray) {
        fun getRGB(x: Int, y: Int): Int = argb[y * width + x]
    }

    /** Reads what [PngWriter] writes: 8 bit RGB (type 2) or RGBA (type 6), filter none, any number of IDAT chunks. */
    private fun decode(png: ByteArray): Decoded {
        fun be32(o: Int) = ((png[o].toInt() and 0xFF) shl 24) or ((png[o + 1].toInt() and 0xFF) shl 16) or
            ((png[o + 2].toInt() and 0xFF) shl 8) or (png[o + 3].toInt() and 0xFF)
        assertEquals(0x89, png[0].toInt() and 0xFF)
        assertEquals("PNG", String(png, 1, 3, Charsets.US_ASCII))
        var w = 0; var h = 0; var colorType = -1
        val idat = java.io.ByteArrayOutputStream()
        var o = 8
        while (o + 8 <= png.size) {
            val len = be32(o)
            val type = String(png, o + 4, 4, Charsets.US_ASCII)
            if (type == "IHDR") { w = be32(o + 8); h = be32(o + 12); assertEquals(8, png[o + 16].toInt()); colorType = png[o + 17].toInt() }
            if (type == "IDAT") idat.write(png, o + 8, len)
            if (type == "IEND") break
            o += 12 + len
        }
        assertTrue("color type $colorType", colorType == 2 || colorType == 6)
        val channels = if (colorType == 6) 4 else 3
        val stride = w * channels + 1
        val raw = ByteArray(stride * h)
        val inf = java.util.zip.Inflater()
        inf.setInput(idat.toByteArray())
        var got = 0
        while (!inf.finished() && got < raw.size) {
            val n = inf.inflate(raw, got, raw.size - got)
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
            got += n
        }
        inf.end()
        assertEquals(raw.size, got)
        val px = IntArray(w * h)
        for (y in 0 until h) {
            assertEquals("filter of row $y", 0, raw[y * stride].toInt())
            for (x in 0 until w) {
                val i = y * stride + 1 + x * channels
                val r = raw[i].toInt() and 0xFF
                val g = raw[i + 1].toInt() and 0xFF
                val b = raw[i + 2].toInt() and 0xFF
                val a = if (channels == 4) raw[i + 3].toInt() and 0xFF else 0xFF
                px[y * w + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Decoded(w, h, px)
    }

    @Test fun pngRoundTripKeepsEveryPixel() {
        val px = IntArray(6 * 4) { (0xFF shl 24) or ((it * 10) shl 16) or ((it * 7) shl 8) or (it * 3) }
        val img = decode(PngWriter.encode(6, 4, px))
        assertEquals(6, img.width); assertEquals(4, img.height)
        for (y in 0 until 4) for (x in 0 until 6) assertEquals(px[y * 6 + x], img.getRGB(x, y))
    }

    @Test fun pngWithATransparentPixelKeepsItsAlpha() {
        val px = IntArray(4) { 0xFF112233.toInt() }
        px[2] = 0x80112233.toInt()
        val bytes = PngWriter.encode(2, 2, px)
        val img = decode(bytes)
        assertEquals(0x80112233.toInt(), img.getRGB(0, 1))
        assertEquals(true, TextureInspector.alphaOf(bytes))
    }

    @Test fun anOpaquePictureIsWrittenWithoutAlpha() {
        val bytes = PngWriter.encode(4, 4, TextureMaker.flat(4, 4, 0xFF336699.toInt()))
        assertEquals(false, TextureInspector.alphaOf(bytes))
        assertArrayEquals(intArrayOf(4, 4), ImageSize.of(bytes))
    }

    @Test fun inspectReadsSizeAndWarns() {
        val big = PngWriter.encode(1030, 8, TextureMaker.flat(1030, 8, 0xFF000000.toInt()))
        val r = TextureInspector.inspect("textures/big.png", big)!!
        assertEquals(1030, r.width); assertEquals(8, r.height)
        assertTrue(r.warnings.any { it.contains("bigger than 1024") })
        assertTrue(r.warnings.any { it.contains("power of two") })
        assertEquals(1030L * 8 * 4, r.rgbaBytes)
        assertTrue(r.lines().first().startsWith("textures/big.png: 1030 x 8 pixels"))
    }

    @Test fun aGoodPictureHasNoWarningsAndShowsEtc1() {
        val r = TextureInspector.inspect("a.png", PngWriter.encode(256, 256, TextureMaker.flat(256, 256, 0xFF808080.toInt())))!!
        assertTrue(r.warnings.isEmpty())
        assertEquals(256L * 256 * 4, r.rgbaBytes)
        assertEquals(64L * 64 * 8, r.etc1Bytes)
        assertTrue(r.lines().any { it.contains("ETC1") })
    }

    @Test fun transparencyIsReportedAndNotPackedAsEtc1() {
        val px = IntArray(16 * 16) { 0x40FFFFFF }
        val r = TextureInspector.inspect("t.png", PngWriter.encode(16, 16, px))!!
        assertEquals(true, r.hasAlpha)
        assertTrue(r.warnings.any { it.contains("transparency") })
        assertFalse(r.lines().any { it.contains("as ETC1") })
    }

    @Test fun aFileThatIsNotAPictureGivesNull() {
        assertNull(TextureInspector.inspect("x.png", byteArrayOf(1, 2, 3)))
        assertTrue(TextureInspector.isPicture("textures/a.PNG"))
        assertFalse(TextureInspector.isPicture("models/a.glb"))
    }

    @Test fun colorsParse() {
        assertEquals(0xFF8B4A2B.toInt(), TextureMaker.parseColor("#8B4A2B"))
        assertEquals(0xFF8B4A2B.toInt(), TextureMaker.parseColor("8b4a2b"))
        assertNull(TextureMaker.parseColor("#12345"))
        assertNull(TextureMaker.parseColor("red"))
        assertEquals("#8B4A2B", TextureMaker.hex(0xFF8B4A2B.toInt()))
    }

    @Test fun gradientRunsFromOneColorToTheOther() {
        val g = TextureMaker.gradient(5, 3, 0xFF000000.toInt(), 0xFFFFFFFF.toInt(), vertical = false)
        assertEquals(0xFF000000.toInt(), g[0]); assertEquals(0xFFFFFFFF.toInt(), g[4])
        assertEquals(g[0], g[10]) // same column, other row: a horizontal gradient does not change down a column
        val v = TextureMaker.gradient(3, 5, 0xFF000000.toInt(), 0xFFFFFFFF.toInt(), vertical = true)
        assertEquals(0xFF000000.toInt(), v[0]); assertEquals(0xFFFFFFFF.toInt(), v[14]); assertEquals(v[0], v[2])
        assertEquals(0xFF808080.toInt(), v[6])
    }

    @Test fun freePathAddsANumberWhenTaken() {
        assertEquals("textures/brick.png", TextureMaker.freePath("brick", emptySet()))
        assertEquals("textures/brick_2.png", TextureMaker.freePath("brick", setOf("textures/brick.png")))
        assertEquals("textures/brick_3.png", TextureMaker.freePath("Brick.PNG", setOf("textures/Brick.png", "textures/Brick_2.png")).replace("Brick", "brick"))
        assertEquals("textures/my_wall.png", TextureMaker.freePath("my wall", emptySet()))
        assertEquals("textures/texture.png", TextureMaker.freePath("", emptySet()))
    }

    @Test fun resizeFitKeepsTheShapeAndNeverGrows() {
        assertArrayEquals(intArrayOf(1024, 512), TextureResize.fit(2048, 1024, 1024))
        assertArrayEquals(intArrayOf(300, 200), TextureResize.fit(300, 200, 1024))
        assertArrayEquals(intArrayOf(1, 1), TextureResize.fit(1, 1, 1024))
    }

    @Test fun resizeAveragesTheSourcePixels() {
        val src = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt())
        val r = TextureResize.resize(src, 2, 2, 1, 1)
        assertEquals(1, r.size)
        val c = r[0] and 0xFF
        assertTrue("average of black and white is grey, got $c", c in 126..129)
        assertEquals(0xFF, r[0] ushr 24)
    }

    @Test fun resizeIgnoresTheColourOfInvisiblePixels() {
        val src = intArrayOf(0xFFFF0000.toInt(), 0x000000FF)
        val r = TextureResize.resize(src, 2, 1, 1, 1)
        assertEquals(0xFF, (r[0] shr 16) and 0xFF)
        assertEquals(0, r[0] and 0xFF)
    }

    @Test fun resizeCanMakeAPictureBigger() {
        val r = TextureResize.resize(intArrayOf(0xFF112233.toInt()), 1, 1, 3, 2)
        assertEquals(6, r.size)
        assertTrue(r.all { it == 0xFF112233.toInt() })
    }

    @Test fun paintDotLineAndBounds() {
        val c = PaintCanvas(8, 8)
        val red = 0xFFFF0000.toInt()
        c.dot(0, 0, 0, red)
        assertEquals(red, c.pixels[0])
        c.dot(-5, -5, 1, red) // outside: no crash, nothing written
        c.line(0, 7, 7, 7, 0, red)
        for (x in 0..7) assertEquals(red, c.pixels[7 * 8 + x])
        c.dot(4, 4, 2, red)
        assertEquals(red, c.pixels[4 * 8 + 4])
        assertEquals(red, c.pixels[4 * 8 + 6])
    }

    @Test fun paintFillStopsAtAWall() {
        val c = PaintCanvas(6, 6)
        val black = 0xFF000000.toInt()
        val blue = 0xFF0000FF.toInt()
        for (y in 0 until 6) c.pixels[y * 6 + 3] = black // a wall down the middle
        c.fill(0, 0, blue)
        assertEquals(blue, c.pixels[0]); assertEquals(blue, c.pixels[5 * 6 + 2])
        assertEquals(0xFFFFFFFF.toInt(), c.pixels[0 * 6 + 5]) // the other side is untouched
        c.fill(0, 0, blue) // the same colour again does nothing and does not loop
    }

    @Test fun tiledRepeatsThePicture() {
        val c = PaintCanvas(2, 2)
        c.pixels[0] = 0xFF123456.toInt()
        val t = c.tiled(2)
        assertEquals(16, t.size)
        assertEquals(c.pixels[0], t[0]); assertEquals(c.pixels[0], t[2]); assertEquals(c.pixels[0], t[2 * 4])
    }

    @Test fun paintCanvasRefusesABadSize() {
        try { PaintCanvas(0, 4); throw AssertionError("should refuse") } catch (e: IllegalArgumentException) { assertNotNull(e.message) }
        try { PaintCanvas(300, 4); throw AssertionError("should refuse") } catch (e: IllegalArgumentException) { assertNotNull(e.message) }
    }

    @Test fun sphereIsRoundAndLit() {
        val s = SpherePreview.render(32, null, 0, 0, 0xFFFFFFFF.toInt(), 0, 0.2f, 32f)
        assertEquals(0, s[0]) // a corner is outside the sphere
        assertEquals(255, s[16 * 32 + 16] ushr 24) // the middle is solid
        // the side facing the light is brighter than the side facing away
        val lit = s[10 * 32 + 10] and 0xFF
        val dark = s[22 * 32 + 22] and 0xFF
        assertTrue("lit $lit should be brighter than dark $dark", lit > dark)
    }

    @Test fun sphereTakesThePictureAndTheColour() {
        val red = intArrayOf(0xFFFF0000.toInt())
        val s = SpherePreview.render(32, red, 1, 1, 0xFFFFFFFF.toInt(), 0, 0f, 32f)
        val mid = s[16 * 32 + 16]
        assertTrue(((mid shr 16) and 0xFF) > 100)
        assertEquals(0, mid and 0xFF)
        val tinted = SpherePreview.render(32, red, 1, 1, 0xFF00FF00.toInt(), 0, 0f, 32f)
        assertEquals(0, (tinted[16 * 32 + 16] shr 16) and 0xFF) // red picture times green colour: nothing is left
    }

    @Test fun sphereEmissionAddsLight() {
        val s = SpherePreview.render(32, null, 0, 0, 0xFF000000.toInt(), 0xFF336699.toInt(), 0f, 32f)
        val mid = s[16 * 32 + 16]
        assertEquals(0x33, (mid shr 16) and 0xFF); assertEquals(0x66, (mid shr 8) and 0xFF); assertEquals(0x99, mid and 0xFF)
    }

    @Test fun smoothnessMapsToShininessBothWays() {
        assertEquals(1f, SpherePreview.shininessOf(0f), 0.001f)
        assertEquals(512f, SpherePreview.shininessOf(1f), 0.001f)
        for (v in listOf(1f, 8f, 32f, 200f, 512f)) assertEquals(v, SpherePreview.shininessOf(SpherePreview.smoothnessOf(v)), 0.01f)
    }
}
