package com.expressive.keyboard

import kotlin.math.floor

/*
 * 12.2.0 beta 38, PocketLight Model editor: knife, bridge and merge by distance.
 *
 *  - [knifePoints] cuts one face in two with a straight line between two of its corners that are not next to each other.
 *  - [knifeEdges] cuts one face in two with a line between the middle of two of its edges. The faces on the other side of those edges get the
 *    new point in their outline, so no gap opens.
 *  - [bridge] joins two faces with the same number of corners by a ring of four-sided faces, and takes the two faces away: two boxes become one
 *    shape with a tube between them, or two holes become a tunnel. The corners are matched the way that makes the shortest walls.
 *  - [mergeNear] joins points that are closer than a distance (points of the picked faces, or every point). Mirror and Array leave doubled
 *    points where two copies touch: this closes them.
 *
 * Nothing is changed in place. The points are numbered again after [mergeNear] and [bridge] (points no face uses are thrown away).
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object MeshCut {
    class Result(val mesh: EditMesh, val picked: Set<Int>, val note: String)

    private fun tooBig(vertices: Int, faces: Int) = vertices > EditMesh.MAX_VERTICES || faces > EditMesh.MAX_FACES

    /** The mesh with [faces] and [pos], the points that no face uses thrown away and the rest numbered again. [picked] is renumbered the same way (faces are not renumbered). */
    private fun rebuild(m: EditMesh, pos: FloatArray, faces: List<MeshFace>): EditMesh {
        val used = java.util.TreeSet<Int>()
        for (f in faces) for (v in f.ids) used.add(v)
        val renumber = HashMap<Int, Int>()
        val out = FloatArray(used.size * 3)
        var n = 0
        for (v in used) {
            renumber[v] = n
            out[n * 3] = pos[v * 3]; out[n * 3 + 1] = pos[v * 3 + 1]; out[n * 3 + 2] = pos[v * 3 + 2]
            n++
        }
        return EditMesh(out, faces.map { f -> MeshFace(IntArray(f.ids.size) { renumber.getValue(f.ids[it]) }, f.color, f.part) }, m.parts)
    }

    /** The two faces that the outline [ids] makes when it is cut from position [i] to position [j] (not next to each other). */
    private fun halves(ids: IntArray, i: Int, j: Int): Pair<IntArray, IntArray> {
        val lo = minOf(i, j)
        val hi = maxOf(i, j)
        val first = IntArray(hi - lo + 1) { ids[lo + it] }
        val rest = ArrayList<Int>()
        for (k in hi until ids.size) rest.add(ids[k])
        for (k in 0..lo) rest.add(ids[k])
        return first to rest.toIntArray()
    }

    private fun apart(n: Int, i: Int, j: Int): Boolean {
        val d = Math.abs(i - j)
        return d != 0 && d != 1 && d != n - 1
    }

    /** Cuts a face along the line between its corners [a] and [b]. The two new faces are picked. */
    fun knifePoints(m: EditMesh, a: Int, b: Int): Result {
        require(a != b) { "pick two different points" }
        require(a in 0 until m.vertexCount && b in 0 until m.vertexCount) { "those points do not exist" }
        var at = -1
        var ia = 0
        var ib = 0
        for ((fi, f) in m.faces.withIndex()) {
            val x = f.ids.indexOf(a)
            val y = f.ids.indexOf(b)
            if (x >= 0 && y >= 0 && apart(f.ids.size, x, y)) { at = fi; ia = x; ib = y; break }
        }
        require(at >= 0) { "no face has both points as corners that are not next to each other (a knife cut goes across a face)" }
        require(!tooBig(m.vertexCount, m.faces.size + 1)) { "the mesh would be too big" }
        val f = m.faces[at]
        val (one, two) = halves(f.ids, ia, ib)
        val faces = ArrayList<MeshFace>(m.faces.size + 1)
        val picked = HashSet<Int>()
        for ((i, g) in m.faces.withIndex()) {
            if (i == at) {
                picked.add(faces.size); faces += MeshFace(one, f.color, f.part)
                picked.add(faces.size); faces += MeshFace(two, f.color, f.part)
            } else {
                faces += g
            }
        }
        return Result(EditMesh(m.pos, faces, m.parts), picked, "face $at cut in two")
    }

    /** Cuts a face along the line between the points at [ratio] (0.01 to 0.99, from the lower to the higher point number) of two of its edges. */
    fun knifeEdges(m: EditMesh, e1: Long, e2: Long, ratio: Float = 0.5f): Result {
        require(e1 != e2) { "pick two different edges" }
        require(ratio > 0.01f && ratio < 0.99f) { "the cut must be between 0.01 and 0.99 of the edge" }
        for (e in longArrayOf(e1, e2)) {
            val p = MeshPoints.edgeA(e)
            val q = MeshPoints.edgeB(e)
            require(p in 0 until m.vertexCount && q in 0 until m.vertexCount && p != q) { "that edge does not exist" }
        }
        fun has(ids: IntArray, e: Long): Boolean {
            for (k in ids.indices) if (MeshPoints.edgeKey(ids[k], ids[(k + 1) % ids.size]) == e) return true
            return false
        }
        val at = m.faces.indices.firstOrNull { has(m.faces[it].ids, e1) && has(m.faces[it].ids, e2) }
            ?: throw IllegalArgumentException("no face has both edges (a knife cut goes across one face)")
        val added = ArrayList<Float>()
        val mid = HashMap<Long, Int>()
        for (e in longArrayOf(e1, e2)) {
            val p = MeshPoints.edgeA(e)
            val q = MeshPoints.edgeB(e)
            for (c in 0 until 3) added.add(m.pos[p * 3 + c] + (m.pos[q * 3 + c] - m.pos[p * 3 + c]) * ratio)
            mid[e] = m.vertexCount + added.size / 3 - 1
        }
        require(!tooBig(m.vertexCount + 2, m.faces.size + 1)) { "the mesh would be too big" }
        val pos = m.pos.copyOf(m.pos.size + added.size)
        for (i in added.indices) pos[m.pos.size + i] = added[i]
        val faces = ArrayList<MeshFace>(m.faces.size + 1)
        val picked = HashSet<Int>()
        for ((fi, f) in m.faces.withIndex()) {
            val out = ArrayList<Int>(f.ids.size + 2)
            for (k in f.ids.indices) {
                out.add(f.ids[k])
                mid[MeshPoints.edgeKey(f.ids[k], f.ids[(k + 1) % f.ids.size])]?.let { out.add(it) }
            }
            val ids = out.toIntArray()
            if (fi == at) {
                val i = ids.indexOf(mid.getValue(e1))
                val j = ids.indexOf(mid.getValue(e2))
                val (one, two) = halves(ids, i, j)
                picked.add(faces.size); faces += MeshFace(one, f.color, f.part)
                picked.add(faces.size); faces += MeshFace(two, f.color, f.part)
            } else {
                faces += if (ids.size == f.ids.size) f else MeshFace(ids, f.color, f.part)
            }
        }
        return Result(EditMesh(pos, faces, m.parts), picked, "face $at cut in two")
    }

    /** Joins faces [fa] and [fb] by a ring of four-sided faces (the colour and part of [fa]) and removes the two faces. The ring is picked. */
    fun bridge(m: EditMesh, fa: Int, fb: Int): Result {
        require(fa != fb) { "pick two different faces" }
        require(fa in m.faces.indices && fb in m.faces.indices) { "those faces do not exist" }
        val a = m.faces[fa].ids
        val b = m.faces[fb].ids
        require(a.size == b.size) { "a bridge needs two faces with the same number of corners (these have ${a.size} and ${b.size})" }
        require(a.none { it in b }) { "the two faces share a point, so there is nothing to bridge" }
        val n = a.size
        require(!tooBig(m.vertexCount, m.faces.size - 2 + n)) { "the mesh would be too big" }
        // the corner i of the first face goes to the corner (s - i) of the second: the faces look at each other, so one runs the other way round
        var best = 0
        var bestCost = Float.MAX_VALUE
        for (s in 0 until n) {
            var cost = 0f
            for (i in 0 until n) {
                val p = a[i] * 3
                val q = b[Math.floorMod(s - i, n)] * 3
                val dx = m.pos[p] - m.pos[q]; val dy = m.pos[p + 1] - m.pos[q + 1]; val dz = m.pos[p + 2] - m.pos[q + 2]
                cost += dx * dx + dy * dy + dz * dz
            }
            if (cost < bestCost) { bestCost = cost; best = s }
        }
        val first = m.faces[fa]
        val faces = ArrayList<MeshFace>(m.faces.size - 2 + n)
        for ((i, f) in m.faces.withIndex()) if (i != fa && i != fb) faces += f
        val picked = HashSet<Int>()
        for (i in 0 until n) {
            val ids = intArrayOf(a[i], a[(i + 1) % n], b[Math.floorMod(best - i - 1, n)], b[Math.floorMod(best - i, n)])
            picked.add(faces.size)
            faces += MeshFace(ids, first.color, first.part)
        }
        return Result(rebuild(m, m.pos, faces), picked, "$n faces join the two faces")
    }

    /**
     * Joins the points of [only] (every point a face uses when null) that are at most [distance] apart: each group becomes one point in its
     * middle. A face with fewer than three different points left goes away. [Result.note] says how many points went.
     */
    fun mergeNear(m: EditMesh, only: Collection<Int>?, distance: Float): Result {
        require(distance.isFinite() && distance > 0f && distance <= 10f) { "the distance must be more than 0 and at most 10" }
        val usedAll = java.util.TreeSet<Int>()
        for (f in m.faces) for (v in f.ids) usedAll.add(v)
        val pts = (only?.filter { it in 0 until m.vertexCount }?.toSortedSet() ?: usedAll).toList()
        require(pts.size >= 2) { "pick two points or more to merge" }
        val parent = HashMap<Int, Int>()
        for (v in pts) parent[v] = v
        fun find(v: Int): Int {
            var r = v
            while (parent.getValue(r) != r) r = parent.getValue(r)
            var c = v
            while (parent.getValue(c) != r) { val next = parent.getValue(c); parent[c] = r; c = next }
            return r
        }
        val cell = distance
        fun key(ix: Int, iy: Int, iz: Int): Long = (ix.toLong() * 8192L + iy) * 8192L + iz
        val grid = HashMap<Long, MutableList<Int>>()
        val limit = distance * distance
        for (v in pts) {
            val ix = floor(m.pos[v * 3] / cell).toInt()
            val iy = floor(m.pos[v * 3 + 1] / cell).toInt()
            val iz = floor(m.pos[v * 3 + 2] / cell).toInt()
            for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) {
                val list = grid[key(ix + dx, iy + dy, iz + dz)] ?: continue
                for (w in list) {
                    val ex = m.pos[v * 3] - m.pos[w * 3]; val ey = m.pos[v * 3 + 1] - m.pos[w * 3 + 1]; val ez = m.pos[v * 3 + 2] - m.pos[w * 3 + 2]
                    if (ex * ex + ey * ey + ez * ez <= limit) {
                        val rv = find(v)
                        val rw = find(w)
                        if (rv != rw) parent[maxOf(rv, rw)] = minOf(rv, rw)
                    }
                }
            }
            grid.getOrPut(key(ix, iy, iz)) { ArrayList() }.add(v)
        }
        val groups = HashMap<Int, MutableList<Int>>()
        for (v in pts) groups.getOrPut(find(v)) { ArrayList() }.add(v)
        var merged = 0
        val pos = m.pos.copyOf()
        val rep = IntArray(m.vertexCount) { it }
        for ((root, list) in groups) {
            if (list.size < 2) continue
            merged += list.size - 1
            var cx = 0f; var cy = 0f; var cz = 0f
            for (v in list) { cx += m.pos[v * 3]; cy += m.pos[v * 3 + 1]; cz += m.pos[v * 3 + 2]; rep[v] = root }
            pos[root * 3] = cx / list.size; pos[root * 3 + 1] = cy / list.size; pos[root * 3 + 2] = cz / list.size
        }
        require(merged > 0) { "no two points are that close" }
        val faces = ArrayList<MeshFace>()
        for (f in m.faces) {
            val mapped = ArrayList<Int>(f.ids.size)
            for (v in f.ids) {
                val w = rep[v]
                if (mapped.isEmpty() || mapped.last() != w) mapped.add(w)
            }
            while (mapped.size > 1 && mapped.first() == mapped.last()) mapped.removeAt(mapped.size - 1)
            if (mapped.size < 3 || mapped.toHashSet().size < 3) continue
            faces += MeshFace(mapped.toIntArray(), f.color, f.part)
        }
        require(faces.isNotEmpty()) { "merging these points would leave no face" }
        return Result(rebuild(m, pos, faces), emptySet(), "$merged point${if (merged == 1) "" else "s"} merged")
    }
}
