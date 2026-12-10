package com.expressive.keyboard

import org.junit.Assert.*
import org.junit.Test

class TerrainCollisionTest {
    private val d = Terrain.create("t", 40f, 17, 6f, 0.5f, 7, Terrain.SHAPE_HILLS)
    private val zero = floatArrayOf(0f, 0f, 0f)
    private val one = floatArrayOf(1f, 1f, 1f)

    @Suppress("UNCHECKED_CAST")
    private fun mesh(pos: FloatArray, scale: FloatArray): Pair<List<Double>, List<Int>> {
        val m = Terrain.collisionMesh(d, pos, scale)
        return (m["vertices"] as List<Double>) to (m["indices"] as List<Int>)
    }

    /** Every triangle faces up, and the height asked for at its middle is on it. */
    private fun check(pos: FloatArray, scale: FloatArray) {
        val (v, i) = mesh(pos, scale)
        assertEquals(17 * 17 * 3, v.size)
        assertEquals(16 * 16 * 6, i.size)
        for (t in i.indices step 3) {
            val p = List(3) { k -> DoubleArray(3) { v[i[t + k] * 3 + it] } }
            val ux = p[1][0] - p[0][0]; val uz = p[1][2] - p[0][2]
            val wx = p[2][0] - p[0][0]; val wz = p[2][2] - p[0][2]
            assertTrue("faces up", uz * wx - ux * wz > 0)
            val c = DoubleArray(3) { (p[0][it] + p[1][it] + p[2][it]) / 3.0 }
            val h = Terrain.worldHeight(d, c[0].toFloat(), c[2].toFloat(), pos, scale)!!
            assertEquals(c[1], h.toDouble(), 0.001)
        }
    }

    @Test fun matchesTheMesh() = check(zero, one)
    @Test fun movedAndScaled() = check(floatArrayOf(5f, 2f, -3f), floatArrayOf(2f, 0.5f, 3f))
    @Test fun mirroredStillFacesUp() = check(zero, floatArrayOf(-1f, 1f, 1f))
    @Test fun outsideIsNull() {
        assertNull(Terrain.worldHeight(d, 20.5f, 0f, zero, one))
        assertNotNull(Terrain.worldHeight(d, 20f, 20f, zero, one))
        assertNull(Terrain.worldHeight(d, 0f, 0f, zero, zero))
    }
}

class MapMoveTest {
    private val entity = "{ \"model\": \"cube\", \"scale\": 2 }"
    private val map = """{ "format": "kb-map", "name": "V", "spawn": [1, 2, 3],
        "objects": [ { "id": "a", "model": "cube", "pos": [0, 0, 0], "hp": 5 },
                     { "entity": "tree", "pos": [4, 0, 0] },
                     { "id": "a", "model": "sphere" } ] }"""
    private val read = { p: String -> if (p == "entities/tree.json") entity else null }

    private fun resolved(t: String) = WorldFiles.resolve(WorldFiles.parseMap("maps/v.json", t), read)

    @Test fun nothingMovedGivesNothing() {
        val r = resolved(map)
        val m = WorldFiles.moves(r, r.objects.map { it.id }.toSet()) { id -> r.objects.first { it.id == id }.let { Triple(it.pos, it.rot, it.scale) } }
        assertTrue(m.isEmpty())
    }

    @Test fun movesAreWrittenAndTheRestIsKept() {
        val moves = mapOf(
            "a" to WorldFiles.Move(pos = floatArrayOf(1f, 2f, 3f)),
            "o2" to WorldFiles.Move(rot = floatArrayOf(0f, 90f, 0f), scale = floatArrayOf(4f, 4f, 4f)),
            "o3" to WorldFiles.Move(pos = floatArrayOf(9f, 0f, 0f))
        )
        val out = WorldFiles.applyMoves("maps/v.json", map, moves, read)!!
        val r = resolved(out)
        assertArrayEquals(floatArrayOf(1f, 2f, 3f), r.objects[0].pos, 0.001f)
        assertEquals(5.0, (r.objects[0].data["hp"] as Number).toDouble(), 0.0)
        assertArrayEquals(floatArrayOf(4f, 4f, 4f), r.objects[1].scale, 0.001f)
        assertEquals("tree", r.objects[1].entity)
        assertArrayEquals(floatArrayOf(9f, 0f, 0f), r.objects[2].pos, 0.001f)
        assertTrue(out.contains("\"spawn\""))
        assertEquals("o2", r.objects[1].id)
    }

    @Test fun unsavedMovesSitOnTopOfAHandEdit() {
        StudioMapEdits.clear("p")
        StudioMapEdits.add("p", "maps/v.json", mapOf("a" to WorldFiles.Move(pos = floatArrayOf(7f, 0f, 0f))))
        StudioMapEdits.add("p", "maps/v.json", mapOf("a" to WorldFiles.Move(rot = floatArrayOf(0f, 45f, 0f))))
        val edited = map.replace("\"hp\": 5", "\"hp\": 99")
        val r = resolved(StudioMapEdits.apply("p", "maps/v.json", edited, read))
        assertEquals(7f, r.objects[0].pos[0], 0.001f)
        assertEquals(45f, r.objects[0].rot[1], 0.001f)
        assertEquals(99.0, (r.objects[0].data["hp"] as Number).toDouble(), 0.0)
        StudioMapEdits.saved("p", "maps/v.json")
        assertTrue(StudioMapEdits.paths("p").isEmpty())
    }
}
