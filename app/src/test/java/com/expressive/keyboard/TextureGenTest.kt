package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 85, PocketLight Textures: the pure part of the texture generator (noise, presets, normal map, previews). */
class TextureGenTest {
    private fun make(preset: String, seed: Int = 1, side: Int = 32, scale: Int = TextureGen.defaultScale(preset)): TexMaps =
        TextureGen.generate(TexParams(preset, side, side, seed, TextureGen.defaultPalette(preset), scale, 1, 1))

    @Test fun everyPresetGivesTheSamePicturesForTheSameSeed() {
        for (preset in TextureGen.PRESETS) {
            val a = make(preset)
            val b = make(preset)
            assertTrue(preset, a.albedo.contentEquals(b.albedo))
            assertTrue(preset, a.height.contentEquals(b.height))
        }
    }

    @Test fun anotherSeedGivesAnotherCamo() {
        assertTrue(!make("camo", 1).albedo.contentEquals(make("camo", 2).albedo))
    }

    @Test fun everyPresetMakesOpaquePicturesExceptFoliage() {
        for (preset in TextureGen.PRESETS) {
            val m = make(preset)
            val opaque = m.albedo.all { (it ushr 24) == 255 }
            if (preset == "foliage_alpha") assertTrue("foliage has see-through pixels", m.albedo.any { (it ushr 24) == 0 } && m.albedo.any { (it ushr 24) == 255 })
            else assertTrue(preset, opaque)
        }
    }

    @Test fun noiseJoinsAtTheEdges() {
        val a = TexNoise.fbm(0.99999f, 0.3f, 4, 4, 3, 1)
        val b = TexNoise.fbm(0f, 0.3f, 4, 4, 3, 1)
        assertEquals(b, a, 0.01f)
        val c = TexNoise.value(0.4f, 0.99999f, 5, 5, 7)
        val d = TexNoise.value(0.4f, 0f, 5, 5, 7)
        assertEquals(d, c, 0.01f)
    }

    @Test fun powerOfTwoRounding() {
        assertEquals(16, TextureGen.roundPow2(16))
        assertEquals(16, TextureGen.roundPow2(17))
        assertEquals(128, TextureGen.roundPow2(100))
        assertEquals(256, TextureGen.roundPow2(200))
        assertEquals(256, TextureGen.roundPow2(300))
        assertEquals(1024, TextureGen.roundPow2(1024))
        assertEquals(1024, TextureGen.roundPow2(5000))
    }

    @Test fun memoryOfASetCountsMipmaps() {
        assertEquals(349525L, TextureGen.memWithMips(256, 256))
    }

    @Test fun aFlatHeightGivesAFlatNormal() {
        val n = TextureGen.normalMap(FloatArray(64) { 0.5f }, 8, 8, 2f)
        for (c in n) assertEquals(0xFF8080FF.toInt(), c)
    }

    @Test fun aBumpTiltsTheNormalsAroundIt() {
        val h = FloatArray(64) { 0.5f }
        h[4 * 8 + 4] = 1f
        val n = TextureGen.normalMap(h, 8, 8, 2f)
        fun red(x: Int, y: Int) = (n[y * 8 + x] shr 16) and 0xFF
        fun green(x: Int, y: Int) = (n[y * 8 + x] shr 8) and 0xFF
        assertTrue(red(3, 4) < 128)
        assertTrue(red(5, 4) > 128)
        assertTrue(green(4, 3) > 128)
        assertTrue(green(4, 5) < 128)
    }

    @Test fun grayCanBeInvertedIntoGloss() {
        val g = TextureGen.gray(floatArrayOf(0f, 1f), true)
        assertEquals(0xFFFFFFFF.toInt(), g[0])
        assertEquals(0xFF000000.toInt(), g[1])
    }

    @Test fun packPutsTheMapsInRedGreenBlue() {
        val p = TextureGen.pack(floatArrayOf(1f), floatArrayOf(0f), floatArrayOf(1f))
        assertEquals(0xFFFF00FF.toInt(), p[0])
    }

    @Test fun onlyTheGlowingPresetsHaveAGlowMask() {
        for (preset in TextureGen.PRESETS) {
            val glow = make(preset).glow
            assertTrue(preset, glow.all { it in 0f..1f })
            // metal_wear glows only where the rust patches are, and a small picture may have none, so it is not pinned
            if (preset != "metal_wear") assertEquals(preset, preset in TextureGen.GLOW_PRESETS, glow.any { it > 0f })
        }
    }

    @Test fun terrainMaskWeightsAddUpToAboutOne() {
        val m = make("terrain_mask")
        for (c in m.albedo) {
            val sum = ((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF)
            assertTrue("sum $sum", sum in 220..258)
        }
    }

    @Test fun theTiledPreviewRepeatsThePicture() {
        val px = IntArray(64) { 0xFF000000.toInt() or it }
        val out = TextureGen.tiledPreview(px, 8, 8, 2, 16)
        assertEquals(256, out.size)
        assertEquals(px[0], out[0])
        assertEquals(px[0], out[8])
        assertEquals(px[0], out[8 * 16])
        assertEquals(px[1], out[9])
        assertEquals(px[1], out[8 * 16 + 8 + 1])
    }

    @Test fun aSeeThroughPixelIsDrawnOverAChequer() {
        val out = TextureGen.tiledPreview(IntArray(256), 16, 16, 1, 16)
        assertEquals(256, out.size)
        for (c in out) assertEquals(255, c ushr 24)
        // the chequer squares are 8 pixels wide, so the second square is the other grey
        assertNotEquals(out[0], out[8])
    }

    @Test fun aBigPictureIsShrunkForThePreview() {
        val out = TextureGen.tiledPreview(IntArray(32 * 32) { 0xFF336699.toInt() }, 32, 32, 1, 8)
        assertEquals(64, out.size)
        for (c in out) assertEquals(255, c ushr 24)
    }
}
