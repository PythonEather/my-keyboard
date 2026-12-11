package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/** 12.1.0 beta 76, PocketLight pathfinding: A* on a grid and on waypoints, on a plain JVM. */
class PathFinderTest {
    private fun grid(w: Int = 10, h: Int = 10, cell: Float = 1f, diagonal: Boolean = true) = PathGrid(w, h, cell, 0f, 0f, diagonal)
    private fun PathGrid.at(cx: Int, cz: Int) = floatArrayOf(centreX(cx), centreZ(cz))
    private fun PathGrid.go(a: IntArray, b: IntArray, smooth: Boolean = true, radius: Int = 2, max: Int = 20_000): PathResult =
        find(centreX(a[0]), centreZ(a[1]), centreX(b[0]), centreZ(b[1]), smooth, radius, max)

    @Test fun openGroundIsOneStraightLine() {
        val g = grid()
        val r = g.find(0.5f, 0.5f, 8.5f, 3.5f)
        assertEquals(null, r.error)
        assertEquals(4, r.points.size) // start and goal only
        assertEquals(hypot(8f, 3f), r.length, 1e-3f)
        assertEquals(0.5f, r.points[0], 0f)
        assertEquals(3.5f, r.points[3], 0f)
    }

    @Test fun aWallWithAGapSendsThePathThroughTheGap() {
        val g = grid()
        for (z in 0 until 10) if (z != 7) g.setBlocked(5, z, true)
        val r = g.go(intArrayOf(1, 1), intArrayOf(8, 1))
        assertEquals(null, r.error)
        assertTrue("longer than straight", r.length > 7f + 6f)
        var i = 0
        while (i < r.points.size) {
            assertTrue(!g.isBlocked(g.cellX(r.points[i]), g.cellZ(r.points[i + 1])))
            i += 2
        }
        // it goes through the gap in the wall at z = 7
        assertTrue((0 until r.points.size / 2).any { g.cellX(r.points[it * 2]) in 4..6 && g.cellZ(r.points[it * 2 + 1]) in 6..8 })
    }

    @Test fun aClosedRoomHasNoPath() {
        val g = grid()
        for (i in 3..7) { g.setBlocked(i, 3, true); g.setBlocked(i, 7, true); g.setBlocked(3, i, true); g.setBlocked(7, i, true) }
        val r = g.go(intArrayOf(0, 0), intArrayOf(5, 5))
        assertEquals("no path", r.error)
        assertEquals(0, r.points.size)
        assertTrue(r.expanded > 0)
    }

    @Test fun aDiagonalStepDoesNotCutACorner() {
        val g = grid(2, 2)
        g.setBlocked(1, 0, true)
        g.setBlocked(0, 1, true)
        assertEquals("no path", g.go(intArrayOf(0, 0), intArrayOf(1, 1)).error)
        // with only one of them blocked it is still not allowed to squeeze past
        g.setBlocked(1, 0, false)
        val r = g.go(intArrayOf(0, 0), intArrayOf(1, 1), smooth = false)
        assertEquals(null, r.error)
        assertEquals(6, r.points.size) // goes round: three points
    }

    @Test fun aGoalOnAWallMovesToTheNearestFreeCell() {
        val g = grid()
        g.setBlocked(5, 5, true)
        val r = g.find(0.5f, 0.5f, 5.5f, 5.5f)
        assertEquals(null, r.error)
        val lastX = r.points[r.points.size - 2]
        val lastZ = r.points[r.points.size - 1]
        assertTrue(!g.isBlocked(g.cellX(lastX), g.cellZ(lastZ)))
        assertTrue(hypot(lastX - 5.5f, lastZ - 5.5f) <= 1.5f)
        assertEquals("goal blocked", g.find(0.5f, 0.5f, 5.5f, 5.5f, radius = 0).error)
    }

    @Test fun startAndGoalOutsideTheGridAreErrors() {
        val g = grid()
        assertEquals("start outside", g.find(-3f, 1f, 5f, 5f).error)
        assertEquals("goal outside", g.find(1f, 1f, 50f, 5f).error)
    }

    @Test fun startAndGoalInTheSameCellAreTwoPoints() {
        val r = grid().find(2.2f, 2.2f, 2.8f, 2.6f)
        assertEquals(null, r.error)
        assertEquals(4, r.points.size)
    }

    @Test fun cellSizeAndOriginMapToWorldUnits() {
        val g = PathGrid(10, 10, 2f, -10f, -10f, true)
        assertEquals(0, g.cellX(-10f))
        assertEquals(0, g.cellX(-8.01f))
        assertEquals(1, g.cellX(-8f))
        assertEquals(-9f, g.centreX(0), 1e-5f)
        val r = g.find(-9f, -9f, 7f, 7f)
        assertEquals(null, r.error)
        assertEquals(hypot(16f, 16f), r.length, 1e-3f)
    }

    @Test fun costlyCellsAreAvoidedWhenADetourIsCheaper() {
        val g = grid(7, 3)
        for (x in 2..4) g.setCost(x, 1, 20f)
        val r = g.go(intArrayOf(0, 1), intArrayOf(6, 1))
        assertEquals(null, r.error)
        var i = 2
        while (i < r.points.size - 2) {
            assertTrue("no point on the mud", g.costAt(g.cellX(r.points[i]), g.cellZ(r.points[i + 1])) == 1f)
            i += 2
        }
        // a cheap price is worth paying when the way round is long
        val h = grid(7, 3)
        for (x in 2..4) h.setCost(x, 1, 1.2f)
        val r2 = h.go(intArrayOf(0, 1), intArrayOf(6, 1), smooth = false)
        assertEquals(7, r2.points.size / 2)
    }

    @Test fun fourDirectionGridWalksLikeATaxi() {
        val g = grid(diagonal = false)
        val r = g.go(intArrayOf(0, 0), intArrayOf(4, 3), smooth = false)
        assertEquals(null, r.error)
        assertEquals(7f, r.length, 1e-3f)
    }

    @Test fun smoothingKeepsOnlyTheCorners() {
        val g = grid(20, 20)
        for (x in 0 until 15) g.setBlocked(x, 10, true)
        val raw = g.go(intArrayOf(2, 2), intArrayOf(2, 18), smooth = false)
        val tight = g.go(intArrayOf(2, 2), intArrayOf(2, 18), smooth = true)
        assertEquals(null, tight.error)
        assertTrue(tight.points.size < raw.points.size)
        assertTrue(tight.length <= raw.length + 1e-3f)
        // every straight piece of the tight path crosses free cells only
        var i = 0
        while (i + 3 < tight.points.size) {
            val steps = 50
            for (s in 0..steps) {
                val x = tight.points[i] + (tight.points[i + 2] - tight.points[i]) * s / steps
                val z = tight.points[i + 1] + (tight.points[i + 3] - tight.points[i + 1]) * s / steps
                assertTrue(!g.isBlocked(g.cellX(x), g.cellZ(z)))
            }
            i += 2
        }
    }

    @Test fun theSearchStopsAtTheLimit() {
        val g = grid(200, 200)
        for (z in 0 until 199) g.setBlocked(100, z, true)
        val r = g.go(intArrayOf(0, 0), intArrayOf(199, 0), max = 50)
        assertEquals("limit", r.error)
        assertTrue(r.expanded in 50..52)
    }

    @Test fun rectBlocksTheCellsItTouches() {
        val g = grid()
        assertEquals(9, g.setRect(2.1f, 2.1f, 4.9f, 4.9f, true))
        assertEquals(9, g.blockedCount())
        assertEquals(9, g.setRect(2f, 2f, 4.5f, 4.5f, false))
        assertEquals(0, g.blockedCount())
        assertEquals(100, g.setRect(-50f, -50f, 50f, 50f, true))
    }

    @Test fun theLengthMatchesAnExactSearchOnRandomGrids() {
        val rnd = java.util.Random(76)
        repeat(60) {
            val n = 14
            val g = grid(n, n)
            val blocked = Array(n) { BooleanArray(n) }
            for (z in 0 until n) for (x in 0 until n) if (rnd.nextFloat() < 0.25f) { blocked[z][x] = true; g.setBlocked(x, z, true) }
            val sx = rnd.nextInt(n); val sz = rnd.nextInt(n); val ex = rnd.nextInt(n); val ez = rnd.nextInt(n)
            blocked[sz][sx] = false; blocked[ez][ex] = false
            g.setBlocked(sx, sz, false); g.setBlocked(ex, ez, false)
            val want = dijkstra(blocked, n, sx, sz, ex, ez)
            val r = g.go(intArrayOf(sx, sz), intArrayOf(ex, ez), smooth = false, radius = 0)
            if (want < 0f) assertEquals("no path", r.error)
            else {
                assertEquals(null, r.error)
                assertEquals(want, r.length, 1e-3f)
            }
        }
    }

    /** A slow exact search with the same rules, to check A* against. -1 when there is no way. */
    private fun dijkstra(b: Array<BooleanArray>, n: Int, sx: Int, sz: Int, ex: Int, ez: Int): Float {
        val d = Array(n) { FloatArray(n) { Float.MAX_VALUE } }
        val done = Array(n) { BooleanArray(n) }
        d[sz][sx] = 0f
        while (true) {
            var bx = -1; var bz = -1; var best = Float.MAX_VALUE
            for (z in 0 until n) for (x in 0 until n) if (!done[z][x] && d[z][x] < best) { best = d[z][x]; bx = x; bz = z }
            if (bx < 0) return -1f
            if (bx == ex && bz == ez) return best
            done[bz][bx] = true
            for (dz in -1..1) for (dx in -1..1) {
                if (dx == 0 && dz == 0) continue
                val x = bx + dx; val z = bz + dz
                if (x !in 0 until n || z !in 0 until n || b[z][x]) continue
                if (dx != 0 && dz != 0 && (b[bz][x] || b[z][bx])) continue
                val step = if (dx != 0 && dz != 0) 1.41421356f else 1f
                if (best + step < d[z][x]) d[z][x] = best + step
            }
        }
    }

    @Test fun waypointsFindTheShortestRoute() {
        val g = PathGraph()
        val a = g.addNode(0f, 0f, 0f)
        val b = g.addNode(10f, 0f, 0f)
        val c = g.addNode(10f, 0f, 10f)
        val d = g.addNode(0f, 0f, 10f)
        g.link(a, b); g.link(b, c); g.link(a, d); g.link(d, c)
        val direct = g.find(a, c)
        assertEquals(null, direct.error)
        assertEquals(3, direct.nodes.size)
        assertEquals(20f, direct.length, 1e-3f)
        // a longer factor on one side makes the other side win
        g.link(a, b, 5f)
        val viaD = g.find(a, c)
        assertEquals(listOf(a, d, c), viaD.nodes.toList())
    }

    @Test fun waypointsReportMissingRoutes() {
        val g = PathGraph()
        val a = g.addNode(0f, 0f, 0f)
        val b = g.addNode(5f, 0f, 0f)
        assertEquals("no path", g.find(a, b).error)
        assertEquals("unknown node", g.find(a, 9).error)
        assertEquals(listOf(a), g.find(a, a).nodes.toList())
        g.link(a, b)
        assertEquals(1, g.linkCount())
        g.unlink(a, b)
        assertEquals(0, g.linkCount())
    }

    @Test fun nearestNodeIsFoundInThreeDimensions() {
        val g = PathGraph()
        g.addNode(0f, 0f, 0f)
        val high = g.addNode(0f, 8f, 0f)
        g.addNode(30f, 0f, 0f)
        assertEquals(high, g.nearest(1f, 7f, 0f))
        assertEquals(1, g.nearest(1f, 1f, 0f))
    }

    @Test fun heapOrdersByKeyAndGrows() {
        val h = Heap()
        val keys = (0 until 500).map { (it * 7919) % 500 }
        keys.forEach { h.push(it, it.toFloat()) }
        var last = -1
        while (h.size > 0) { val k = h.pop(); assertTrue(k >= last); last = k }
        assertEquals(499, last)
    }
}
