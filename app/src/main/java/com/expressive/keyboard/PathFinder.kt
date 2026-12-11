package com.expressive.keyboard

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 12.1.0 beta 76, PocketLight pathfinding: A* on a grid and A* on a graph of waypoints. No navmesh, nothing is built from the scene:
 * the game says which cells are blocked and which nodes are linked. Plain Kotlin, no Android, so it runs in the unit tests.
 */
internal class PathResult(
    /** x, z of every point, in world units: your start, the corners, your goal. Empty when [error] is set. */
    val points: FloatArray,
    val length: Float,
    /** How many cells (or nodes) the search took out of its queue. */
    val expanded: Int,
    /** null on success; otherwise "start outside", "start blocked", "goal outside", "goal blocked", "no path" or "limit". */
    val error: String?
)

internal class PathGrid(
    val width: Int,
    val height: Int,
    val cell: Float,
    val originX: Float,
    val originZ: Float,
    val diagonal: Boolean
) {
    private val size = width * height
    private val blocked = BooleanArray(size)
    private val cost = FloatArray(size) { 1f }
    private val g = FloatArray(size)
    private val parent = IntArray(size)
    private val seen = IntArray(size)
    private val closed = IntArray(size)
    private var generation = 0
    private val heap = Heap()

    fun cellX(x: Float): Int = floor((x - originX) / cell).toInt()
    fun cellZ(z: Float): Int = floor((z - originZ) / cell).toInt()
    fun centreX(cx: Int): Float = originX + (cx + 0.5f) * cell
    fun centreZ(cz: Int): Float = originZ + (cz + 0.5f) * cell
    fun inside(cx: Int, cz: Int) = cx in 0 until width && cz in 0 until height

    fun isBlocked(cx: Int, cz: Int): Boolean = !inside(cx, cz) || blocked[cz * width + cx]
    fun costAt(cx: Int, cz: Int): Float = if (inside(cx, cz)) cost[cz * width + cx] else 1f

    fun setBlocked(cx: Int, cz: Int, on: Boolean) {
        if (inside(cx, cz)) blocked[cz * width + cx] = on
    }

    /** The cost of walking onto a cell, 1 (normal) to 100. A blocked cell stays blocked. */
    fun setCost(cx: Int, cz: Int, c: Float) {
        if (inside(cx, cz)) cost[cz * width + cx] = c.coerceIn(1f, 100f)
    }

    /** Blocks or frees every cell the world rectangle touches. Returns how many cells it set. */
    fun setRect(x1: Float, z1: Float, x2: Float, z2: Float, on: Boolean): Int {
        val ax = cellX(min(x1, x2)).coerceAtLeast(0)
        val bx = cellX(max(x1, x2)).coerceAtMost(width - 1)
        val az = cellZ(min(z1, z2)).coerceAtLeast(0)
        val bz = cellZ(max(z1, z2)).coerceAtMost(height - 1)
        var n = 0
        for (cz in az..bz) for (cx in ax..bx) { blocked[cz * width + cx] = on; n++ }
        return n
    }

    fun blockedCount(): Int = blocked.count { it }

    /** The nearest free cell to (cx, cz) within [radius] cells, or -1. A free cell is its own answer. */
    private fun freeNear(cx: Int, cz: Int, radius: Int): Int {
        if (inside(cx, cz) && !blocked[cz * width + cx]) return cz * width + cx
        var best = -1
        var bestD = Int.MAX_VALUE
        for (r in 1..radius) {
            for (dz in -r..r) for (dx in -r..r) {
                if (max(abs(dx), abs(dz)) != r) continue
                val x = cx + dx
                val z = cz + dz
                if (!inside(x, z) || blocked[z * width + x]) continue
                val d = dx * dx + dz * dz
                if (d < bestD) { bestD = d; best = z * width + x }
            }
            if (best >= 0) return best
        }
        return -1
    }

    /**
     * A path from (sx, sz) to (ex, ez) in world units. [smooth] pulls the path tight along straight lines of free, normal-cost cells.
     * [radius]: a start or goal that stands on a blocked cell moves to the nearest free cell within this many cells.
     * [maxNodes] stops the search (error "limit") so one call can never freeze a frame.
     */
    fun find(sx: Float, sz: Float, ex: Float, ez: Float, smooth: Boolean = true, radius: Int = 2, maxNodes: Int = 20_000): PathResult {
        val scx = cellX(sx)
        val scz = cellZ(sz)
        val ecx = cellX(ex)
        val ecz = cellZ(ez)
        if (!inside(scx, scz)) return fail("start outside", 0)
        if (!inside(ecx, ecz)) return fail("goal outside", 0)
        val s = freeNear(scx, scz, radius)
        if (s < 0) return fail("start blocked", 0)
        val e = freeNear(ecx, ecz, radius)
        if (e < 0) return fail("goal blocked", 0)
        val goalMoved = e != ecz * width + ecx
        val goalX = if (goalMoved) centreX(e % width) else ex
        val goalZ = if (goalMoved) centreZ(e / width) else ez
        if (s == e) return done(floatArrayOf(sx, sz, goalX, goalZ), 0)

        generation++
        heap.clear()
        val gx = e % width
        val gz = e / width
        g[s] = 0f
        parent[s] = -1
        seen[s] = generation
        heap.push(s, heuristic(s % width, s / width, gx, gz))
        var expanded = 0
        var found = false
        while (heap.size > 0) {
            val cur = heap.pop()
            if (closed[cur] == generation) continue
            closed[cur] = generation
            if (cur == e) { found = true; break }
            if (++expanded > maxNodes) return fail("limit", expanded)
            val cx = cur % width
            val cz = cur / width
            for (d in 0 until (if (diagonal) 8 else 4)) {
                val nx = cx + DX[d]
                val nz = cz + DZ[d]
                if (!inside(nx, nz)) continue
                val n = nz * width + nx
                if (blocked[n] || closed[n] == generation) continue
                val diag = d >= 4
                // no cutting a corner: a diagonal step needs both of its side cells free
                if (diag && (blocked[cz * width + nx] || blocked[nz * width + cx])) continue
                val step = (if (diag) SQRT2 else 1f) * cost[n]
                val ng = g[cur] + step
                if (seen[n] != generation || ng < g[n]) {
                    seen[n] = generation
                    g[n] = ng
                    parent[n] = cur
                    heap.push(n, ng + heuristic(nx, nz, gx, gz))
                }
            }
        }
        if (!found) return fail("no path", expanded)

        val cells = ArrayList<Int>()
        var c = e
        while (c != -1) { cells.add(c); c = parent[c] }
        cells.reverse()
        val kept = if (smooth && cells.size > 2) pull(cells) else cells
        val out = FloatArray(kept.size * 2)
        out[0] = sx
        out[1] = sz
        for (i in 1 until kept.size - 1) {
            out[i * 2] = centreX(kept[i] % width)
            out[i * 2 + 1] = centreZ(kept[i] / width)
        }
        out[out.size - 2] = goalX
        out[out.size - 1] = goalZ
        return done(out, expanded)
    }

    private fun heuristic(x: Int, z: Int, gx: Int, gz: Int): Float {
        val dx = abs(x - gx)
        val dz = abs(z - gz)
        return if (diagonal) (dx + dz) + (SQRT2 - 2f) * min(dx, dz) else (dx + dz).toFloat()
    }

    /** String pulling: keeps only the cells where the path has to turn. */
    private fun pull(cells: List<Int>): List<Int> {
        val out = ArrayList<Int>()
        out.add(cells[0])
        var a = 0
        var b = 1
        while (b < cells.size - 1) {
            if (lineClear(cells[a], cells[b + 1])) b++
            else { out.add(cells[b]); a = b; b++ }
        }
        out.add(cells[cells.size - 1])
        return out
    }

    /** Whether the straight line between two cell centres crosses only free cells of normal cost (and cuts no corner). */
    private fun lineClear(from: Int, to: Int): Boolean {
        val x1 = to % width
        val z1 = to / width
        var x = from % width
        var z = from / width
        val dx = x1 - x
        val dz = z1 - z
        val sx = if (dx > 0) 1 else -1
        val sz = if (dz > 0) 1 else -1
        val tdx = if (dx != 0) 1f / abs(dx) else Float.POSITIVE_INFINITY
        val tdz = if (dz != 0) 1f / abs(dz) else Float.POSITIVE_INFINITY
        var tx = if (dx != 0) 0.5f / abs(dx) else Float.POSITIVE_INFINITY
        var tz = if (dz != 0) 0.5f / abs(dz) else Float.POSITIVE_INFINITY
        var guard = abs(dx) + abs(dz) + 2
        while (guard-- > 0) {
            val i = z * width + x
            if (blocked[i] || cost[i] > 1f) return false
            if (x == x1 && z == z1) return true
            val eps = 1e-6f
            if (abs(tx - tz) < eps) {
                if (isBlocked(x + sx, z) || isBlocked(x, z + sz)) return false
                tx += tdx; tz += tdz; x += sx; z += sz
            } else if (tx < tz) { tx += tdx; x += sx } else { tz += tdz; z += sz }
        }
        return false
    }

    private fun fail(error: String, expanded: Int) = PathResult(FloatArray(0), 0f, expanded, error)

    private fun done(points: FloatArray, expanded: Int): PathResult {
        var len = 0f
        var i = 2
        while (i < points.size) {
            val dx = points[i] - points[i - 2]
            val dz = points[i + 1] - points[i - 1]
            len += sqrt(dx * dx + dz * dz)
            i += 2
        }
        return PathResult(points, len, expanded, null)
    }

    companion object {
        const val SQRT2 = 1.41421356f
        // the four straight steps first, then the four diagonal ones
        private val DX = intArrayOf(1, -1, 0, 0, 1, 1, -1, -1)
        private val DZ = intArrayOf(0, 0, 1, -1, 1, -1, 1, -1)
    }
}

/** A graph of waypoints: nodes with a place, links that go both ways. */
internal class PathGraph {
    class Edge(val to: Int, val factor: Float)

    private val xs = ArrayList<Float>()
    private val ys = ArrayList<Float>()
    private val zs = ArrayList<Float>()
    private val edges = ArrayList<ArrayList<Edge>>()

    val nodeCount: Int get() = xs.size

    /** Adds a node and returns its number (1, 2, 3 ...). */
    fun addNode(x: Float, y: Float, z: Float): Int {
        xs.add(x); ys.add(y); zs.add(z)
        edges.add(ArrayList())
        return xs.size
    }

    fun has(node: Int) = node in 1..xs.size

    /** Links two nodes both ways. [factor] makes the way longer for the search (1 = its real length, 3 = three times as long). */
    fun link(a: Int, b: Int, factor: Float = 1f) {
        val f = factor.coerceIn(1f, 100f)
        edges[a - 1].removeAll { it.to == b - 1 }
        edges[b - 1].removeAll { it.to == a - 1 }
        edges[a - 1].add(Edge(b - 1, f))
        edges[b - 1].add(Edge(a - 1, f))
    }

    fun unlink(a: Int, b: Int) {
        edges[a - 1].removeAll { it.to == b - 1 }
        edges[b - 1].removeAll { it.to == a - 1 }
    }

    fun linkCount(): Int = edges.sumOf { it.size } / 2

    fun nearest(x: Float, y: Float, z: Float): Int {
        var best = 0
        var bestD = Float.MAX_VALUE
        for (i in xs.indices) {
            val d = dist2(i, x, y, z)
            if (d < bestD) { bestD = d; best = i + 1 }
        }
        return best
    }

    private fun dist2(i: Int, x: Float, y: Float, z: Float): Float {
        val dx = xs[i] - x
        val dy = ys[i] - y
        val dz = zs[i] - z
        return dx * dx + dy * dy + dz * dz
    }

    private fun dist(a: Int, b: Int): Float = sqrt(dist2(a, xs[b], ys[b], zs[b]))

    /** The nodes to walk through from [from] to [to], both included, as node numbers in [GraphPath.nodes]. */
    class GraphPath(val nodes: IntArray, val length: Float, val expanded: Int, val error: String?)

    fun find(from: Int, to: Int, maxNodes: Int = 20_000): GraphPath {
        if (!has(from) || !has(to)) return GraphPath(IntArray(0), 0f, 0, "unknown node")
        if (from == to) return GraphPath(intArrayOf(from), 0f, 0, null)
        val n = xs.size
        val g = FloatArray(n) { Float.MAX_VALUE }
        val parent = IntArray(n) { -1 }
        val closed = BooleanArray(n)
        val heap = Heap()
        val s = from - 1
        val e = to - 1
        g[s] = 0f
        heap.push(s, dist(s, e))
        var expanded = 0
        var found = false
        while (heap.size > 0) {
            val cur = heap.pop()
            if (closed[cur]) continue
            closed[cur] = true
            if (cur == e) { found = true; break }
            if (++expanded > maxNodes) return GraphPath(IntArray(0), 0f, expanded, "limit")
            for (edge in edges[cur]) {
                if (closed[edge.to]) continue
                val ng = g[cur] + dist(cur, edge.to) * edge.factor
                if (ng < g[edge.to]) {
                    g[edge.to] = ng
                    parent[edge.to] = cur
                    heap.push(edge.to, ng + dist(edge.to, e))
                }
            }
        }
        if (!found) return GraphPath(IntArray(0), 0f, expanded, "no path")
        val list = ArrayList<Int>()
        var c = e
        while (c != -1) { list.add(c + 1); c = parent[c] }
        list.reverse()
        var len = 0f
        for (i in 1 until list.size) len += dist(list[i - 1] - 1, list[i] - 1)
        return GraphPath(list.toIntArray(), len, expanded, null)
    }

    fun x(node: Int) = xs[node - 1]
    fun y(node: Int) = ys[node - 1]
    fun z(node: Int) = zs[node - 1]
}

/** A binary min-heap of node numbers by key. The same node may be in it twice: the search skips the stale one. */
internal class Heap {
    private var nodes = IntArray(64)
    private var keys = FloatArray(64)
    var size = 0
        private set

    fun clear() { size = 0 }

    fun push(node: Int, key: Float) {
        if (size == nodes.size) {
            nodes = nodes.copyOf(size * 2)
            keys = keys.copyOf(size * 2)
        }
        var i = size++
        while (i > 0) {
            val p = (i - 1) / 2
            if (keys[p] <= key) break
            nodes[i] = nodes[p]; keys[i] = keys[p]
            i = p
        }
        nodes[i] = node
        keys[i] = key
    }

    fun pop(): Int {
        val top = nodes[0]
        size--
        if (size > 0) {
            val node = nodes[size]
            val key = keys[size]
            var i = 0
            while (true) {
                var c = i * 2 + 1
                if (c >= size) break
                if (c + 1 < size && keys[c + 1] < keys[c]) c++
                if (keys[c] >= key) break
                nodes[i] = nodes[c]; keys[i] = keys[c]
                i = c
            }
            nodes[i] = node
            keys[i] = key
        }
        return top
    }
}
