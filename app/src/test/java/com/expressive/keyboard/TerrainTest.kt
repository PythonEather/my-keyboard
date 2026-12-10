package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 66: terrain files, brushes, the ray test and the mesh. */
class TerrainTest {
    private fun flat(res: Int = 17, size: Float = 16f) = Terrain.Data("t", size, size, res, res, FloatArray(res * res))

    @Test
    fun aTerrainWrittenAndReadBackIsTheSame() {
        val t = Terrain.create("Hills", 64f, 33, 12f, 0.5f, 7, Terrain.SHAPE_HILLS)
        val back = Terrain.parse("terrain/hills.json", Terrain.toText(t))!!
        assertEquals(33, back.resX)
        assertEquals(64f, back.sizeX, 0f)
        assertEquals("Hills", back.name)
        for (i in t.heights.indices) assertEquals(t.heights[i], back.heights[i], 0.006f)
    }

    @Test
    fun theSameSeedGivesTheSameLandAndAnotherSeedAnotherOne() {
        val a = Terrain.create("a", 50f, 25, 10f, 0.5f, 3, Terrain.SHAPE_HILLS)
        val b = Terrain.create("b", 50f, 25, 10f, 0.5f, 3, Terrain.SHAPE_HILLS)
        val c = Terrain.create("c", 50f, 25, 10f, 0.5f, 4, Terrain.SHAPE_HILLS)
        assertTrue(a.heights.contentEquals(b.heights))
        assertFalse(a.heights.contentEquals(c.heights))
        assertTrue(a.maxH() <= 10f + 0.001f && a.minH() >= 0f)
    }

    @Test
    fun anIslandIsLowAtTheEdgeAndFlatIsFlat() {
        val isl = Terrain.create("i", 100f, 33, 20f, 0.4f, 1, Terrain.SHAPE_ISLAND)
        assertEquals(0f, isl.at(0, 0), 0.001f)
        assertEquals(0f, isl.at(32, 16), 0.001f)
        assertTrue(isl.at(16, 16) > 1f)
        val fl = Terrain.create("f", 100f, 17, 20f, 0.4f, 1, Terrain.SHAPE_FLAT)
        assertTrue(fl.maxH() < 1f)
    }

    @Test
    fun heightAtBlendsBetweenPoints() {
        val t = flat(3, 2f)
        t.heights[1 * 3 + 1] = 4f
        assertEquals(4f, Terrain.heightAt(t, 0f, 0f), 0.0001f)
        assertEquals(2f, Terrain.heightAt(t, 0.5f, 0f), 0.0001f)
        assertEquals(0f, Terrain.heightAt(t, -1f, -1f), 0.0001f)
        assertEquals(0f, Terrain.heightAt(t, 50f, 50f), 0.0001f)
    }

    @Test
    fun raiseLowerSmoothAndFlatten() {
        val t = flat()
        assertTrue(Terrain.brush(t, Terrain.BRUSH_RAISE, 0f, 0f, 3f, 1f, 2f, 0f))
        val top = Terrain.heightAt(t, 0f, 0f)
        assertEquals(2f, top, 0.05f)
        assertEquals(0f, Terrain.heightAt(t, 6f, 6f), 0.0001f)
        Terrain.brush(t, Terrain.BRUSH_LOWER, 0f, 0f, 3f, 1f, 2f, 0f)
        assertEquals(0f, Terrain.heightAt(t, 0f, 0f), 0.05f)
        Terrain.brush(t, Terrain.BRUSH_RAISE, 0f, 0f, 3f, 1f, 4f, 0f)
        val peak = t.maxH()
        Terrain.brush(t, Terrain.BRUSH_SMOOTH, 0f, 0f, 3f, 1f, 1f, 0f)
        assertTrue(t.maxH() < peak)
        Terrain.brush(t, Terrain.BRUSH_FLATTEN, 0f, 0f, 4f, 1f, 1f, 1f)
        assertEquals(1f, t.at(8, 8), 0.01f)
    }

    @Test
    fun aBrushOutsideChangesNothing() {
        val t = flat()
        assertFalse(Terrain.brush(t, Terrain.BRUSH_RAISE, 100f, 100f, 3f, 1f, 2f, 0f))
        assertFalse(Terrain.brush(t, Terrain.BRUSH_RAISE, 0f, 0f, 0f, 1f, 2f, 0f))
        assertTrue(t.heights.all { it == 0f })
    }

    @Test
    fun aRayFromAboveHitsTheGroundWhereItShould() {
        val t = flat()
        t.heights.fill(2f)
        val hit = Terrain.raycast(t, floatArrayOf(1f, 10f, 1f), floatArrayOf(0f, -1f, 0f))!!
        assertEquals(1f, hit[0], 0.001f)
        assertEquals(2f, hit[1], 0.01f)
        assertEquals(1f, hit[2], 0.001f)
        // a slanted ray
        val s = Terrain.raycast(t, floatArrayOf(-4f, 6f, 0f), floatArrayOf(1f, -1f, 0f))!!
        assertEquals(0f, s[0], 0.02f)
        assertEquals(2f, s[1], 0.02f)
    }

    @Test
    fun aRayThatMissesGivesNull() {
        val t = flat()
        assertNull(Terrain.raycast(t, floatArrayOf(50f, 10f, 0f), floatArrayOf(0f, -1f, 0f)))
        assertNull(Terrain.raycast(t, floatArrayOf(0f, 10f, 0f), floatArrayOf(0f, 1f, 0f)))
    }

    @Test
    fun theMeshHasTwoTrianglesPerSquareAndNormalsPointUp() {
        val t = flat(5, 8f)
        val m = Terrain.toModel(t)
        assertEquals(25, m.vertexCount)
        assertEquals(4 * 4 * 2, m.triangleCount)
        val p = m.parts[0]
        for (i in 0 until p.vertexCount) assertEquals(1f, p.normals[i * 3 + 1], 0.0001f)
        // every triangle faces up: its geometric normal has a positive y
        for (k in 0 until p.indices.size step 3) {
            val a = p.indices[k]; val b = p.indices[k + 1]; val c = p.indices[k + 2]
            val ux = p.positions[b * 3] - p.positions[a * 3]; val uz = p.positions[b * 3 + 2] - p.positions[a * 3 + 2]
            val vx = p.positions[c * 3] - p.positions[a * 3]; val vz = p.positions[c * 3 + 2] - p.positions[a * 3 + 2]
            assertTrue(uz * vx - ux * vz > 0f)
        }
    }

    @Test
    fun aSlopeTiltsTheNormals() {
        val t = flat(3, 2f)
        for (iz in 0..2) for (ix in 0..2) t.heights[iz * 3 + ix] = ix.toFloat()
        val n = Terrain.toModel(t).parts[0].normals
        assertTrue(n[0] < 0f)
        assertTrue(n[1] > 0f)
    }

    @Test
    fun badFilesAreReported() {
        val p = ArrayList<String>()
        assertNull(Terrain.parse("terrain/a.json", "{ \"res\": [3, 3], \"heights\": [1, 2] }", p))
        assertTrue(p.joinToString(), p.any { it.contains("must list 9 numbers") })
        assertTrue(Terrain.check("terrain/a.json", "{ \"res\": [1, 3] }").any { it.contains("\"res\"") })
        assertTrue(Terrain.check("terrain/a.json", "{ \"format\": \"kb-map\" }").any { it.contains("kb-terrain") })
        assertTrue(Terrain.check("terrain/a.json", "[1]").any { it.contains("JSON object") })
        assertTrue(Terrain.check("terrain/a.json", Terrain.toText(flat(3, 2f))).isEmpty())
    }

    @Test
    fun loadingAFileMakesTheModelOrSaysWhy() {
        val bytes = Terrain.toText(flat(4, 3f)).toByteArray()
        assertEquals(16, Terrain.load("terrain/a.json", bytes).vertexCount)
        try { Terrain.load("terrain/a.json", "{}".toByteArray()); assertTrue(false) } catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("res")) }
    }

    @Test
    fun pathsAndNames() {
        assertTrue(Terrain.isTerrainPath("terrain/hills.json"))
        assertFalse(Terrain.isTerrainPath("scenes/hills.json"))
        assertFalse(Terrain.isTerrainPath("terrain/hills.obj"))
        assertEquals("terrain/my_hill.json", Terrain.freePath("my hill", emptyList()))
        assertEquals("terrain/hills2.json", Terrain.freePath("hills", listOf("terrain/hills.json")))
        assertEquals("hills", Terrain.nameOf("terrain/hills.json"))
    }
}
