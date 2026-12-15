package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 31: a height map picture becomes a terrain; the slope and normal of the land; the uv switch. */
class TerrainImportTest {
    /** Black at the left edge, white at the right edge. */
    private fun ramp(w: Int, h: Int) = GrayPicture(w, h, FloatArray(w * h) { (it % w) / (w - 1f) })

    /** A plane that rises 0.5 m for every metre in x: 17 points, 16 m, one metre apart. */
    private fun slope(): Terrain.Data = Terrain.Data("s", 16f, 16f, 17, 17, FloatArray(17 * 17) { 0.5f * ((it % 17) - 8) })

    @Test
    fun blackIsLowAndWhiteIsHigh() {
        val d = TerrainImport.fromPicture(ramp(5, 5), "r", 40f, 40f, 9, 0f, 10f, false, 0, false)
        assertEquals(9, d.resX)
        assertEquals(0f, d.at(0, 4), 1e-4f)
        assertEquals(10f, d.at(8, 4), 1e-4f)
        assertEquals(5f, d.at(4, 0), 1e-3f)
    }

    @Test
    fun invertAndTheRangeMoveTheHeights() {
        val inv = TerrainImport.fromPicture(ramp(5, 5), "r", 40f, 40f, 9, 0f, 10f, true, 0, false)
        assertEquals(10f, inv.at(0, 4), 1e-4f)
        assertEquals(0f, inv.at(8, 4), 1e-4f)
        val ranged = TerrainImport.fromPicture(ramp(5, 5), "r", 40f, 40f, 9, -2f, 6f, false, 0, false)
        assertEquals(-2f, ranged.at(0, 0), 1e-4f)
        assertEquals(6f, ranged.at(8, 0), 1e-4f)
    }

    @Test
    fun theTopOfThePictureIsTheFirstRow() {
        val p = GrayPicture(4, 4, FloatArray(16) { if (it < 4) 1f else 0f })
        val d = TerrainImport.fromPicture(p, "t", 30f, 30f, 5, 0f, 8f, false, 0, false)
        assertEquals(8f, d.at(2, 0), 1e-4f)
        assertEquals(0f, d.at(2, 4), 1e-4f)
    }

    @Test
    fun smoothingRoundsAStepAndTheDetailIsKeptInRange() {
        val step = GrayPicture(8, 8, FloatArray(64) { if (it % 8 < 4) 0f else 1f })
        val raw = TerrainImport.fromPicture(step, "s", 32f, 32f, 9, 0f, 10f, false, 0, false)
        val soft = TerrainImport.fromPicture(step, "s", 32f, 32f, 9, 0f, 10f, false, 4, false)
        fun biggestJump(d: Terrain.Data): Float { var m = 0f; for (i in 0 until d.resX - 1) m = Math.max(m, Math.abs(d.at(i + 1, 4) - d.at(i, 4))); return m }
        assertTrue(biggestJump(soft) < biggestJump(raw))
        assertEquals(Terrain.MAX_RES, TerrainImport.fromPicture(step, "s", 32f, 32f, 5000, 0f, 1f, false, 0, false).resX)
    }

    @Test
    fun aStretchedTerrainKeepsItsUvInTheFile() {
        val d = TerrainImport.fromPicture(ramp(4, 4), "s", 20f, 20f, 5, 0f, 3f, false, 0, true)
        assertTrue(d.uvStretch)
        val text = Terrain.toText(d)
        assertTrue(text.contains("\"uv\": \"stretch\""))
        assertTrue(Terrain.parse("terrain/s.json", text)!!.uvStretch)
        assertTrue(!Terrain.parse("terrain/h.json", Terrain.toText(Terrain.create("h", 16f, 9, 3f, 0.5f, 1, Terrain.SHAPE_HILLS)))!!.uvStretch)
        assertTrue(d.copy().uvStretch)
    }

    @Test
    fun theSketchUsesDigitsFromZeroToNine() {
        val d = TerrainImport.fromPicture(ramp(8, 8), "r", 32f, 32f, 17, 0f, 10f, false, 0, false)
        val rows = TerrainImport.sketch(d, 10).lines()
        assertEquals(10, rows.size)
        assertEquals('0', rows[0][0])
        assertEquals('9', rows[0][9])
        assertTrue(TerrainImport.sketch(Terrain.create("f", 16f, 9, 0f, 0.5f, 1, Terrain.SHAPE_FLAT), 4).all { it == '0' || it == '\n' })
    }

    @Test
    fun aSlopeGivesItsGradientNormalAndAngle() {
        val d = slope()
        val g = Terrain.gradientAt(d, 2.3f, -1.1f)!!
        assertEquals(0.5f, g[0], 1e-4f)
        assertEquals(0f, g[1], 1e-4f)
        val one = floatArrayOf(1f, 1f, 1f)
        val zero = floatArrayOf(0f, 0f, 0f)
        assertEquals(26.565f, Terrain.worldSlope(d, 2.3f, -1.1f, zero, one)!!, 0.01f)
        val n = Terrain.worldNormal(d, 2.3f, -1.1f, zero, one)!!
        assertEquals(-0.4472f, n[0], 1e-3f)
        assertEquals(0.8944f, n[1], 1e-3f)
        assertEquals(0f, n[2], 1e-4f)
        assertEquals(1f, n[0] * n[0] + n[1] * n[1] + n[2] * n[2], 1e-4f)
    }

    @Test
    fun flatLandIsFlatAndTheSizeOfTheObjectChangesTheAngle() {
        val flat = Terrain.Data("f", 16f, 16f, 17, 17, FloatArray(17 * 17))
        val one = floatArrayOf(1f, 1f, 1f)
        val zero = floatArrayOf(0f, 0f, 0f)
        assertEquals(0f, Terrain.worldSlope(flat, 1f, 1f, zero, one)!!, 1e-4f)
        assertEquals(1f, Terrain.worldNormal(flat, 1f, 1f, zero, one)!![1], 1e-4f)
        // twice as tall: 1 m of height for every metre across, so 45 degrees
        assertEquals(45f, Terrain.worldSlope(slope(), 0f, 0f, zero, floatArrayOf(1f, 2f, 1f))!!, 0.01f)
        // twice as wide: 0.25 m of height for every metre across
        assertEquals(Math.toDegrees(Math.atan(0.25)).toFloat(), Terrain.worldSlope(slope(), 0f, 0f, zero, floatArrayOf(2f, 1f, 2f))!!, 0.01f)
    }

    @Test
    fun outsideTheTerrainThereIsNoSlopeAndTheSteepestIsFound() {
        val d = slope()
        val one = floatArrayOf(1f, 1f, 1f)
        val zero = floatArrayOf(0f, 0f, 0f)
        assertNull(Terrain.worldSlope(d, 50f, 0f, zero, one))
        assertNull(Terrain.worldNormal(d, 0f, -50f, zero, one))
        assertNull(Terrain.gradientAt(d, 9f, 0f))
        assertNotNull(Terrain.gradientAt(d, 8f, 8f))
        assertEquals(26.565f, Terrain.steepestSlope(d), 0.01f)
    }
}
