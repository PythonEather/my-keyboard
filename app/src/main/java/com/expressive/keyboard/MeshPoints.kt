package com.expressive.keyboard

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * 12.2.0 beta 35, PocketLight Model editor: points, edges, bevel and a baked shadow.
 *
 *  - Points and edges. The editor can pick single points or single edges (an edge is two points that are next to each other in a face)
 *    instead of faces. [movePoints] moves points, [weld] joins points into one, [deletePoints] removes the faces that use them. The
 *    points are numbered the way [EditMesh.pos] holds them; after a tool that renumbers (weld, delete, bevel) the picked points are let go.
 *  - Bevel. [bevel] cuts the sharp corner of an edge into a slanted strip. The two faces on both sides of the edge shrink by the width,
 *    and a new face joins them. An edge can be bevelled when exactly two faces share it and both of its ends meet exactly three faces (the
 *    edges of a box, a wedge and most hard-surface parts). After one edge the ends of its neighbours meet three faces again, so a row of
 *    edges that touch is bevelled one after the other; an edge that cannot be bevelled is left and counted.
 *  - Baked shadow. [bakeShadow] darkens every face that has other faces close in front of it (a corner, a gap, the underside of a plate).
 *    It sends a few rays out of each face and measures how soon they hit something. The result is a new colour for the face (one colour
 *    a face, as everywhere in the editor), so the shadow stays in the saved model and costs nothing in the game.
 *
 * Nothing is changed in place. No Android classes here, so it is unit-testable on a plain JVM.
 */
internal object MeshPoints {
    private const val BASE = 4_000_000L

    fun edgeKey(a: Int, b: Int): Long = if (a < b) a.toLong() * BASE + b else b.toLong() * BASE + a

    fun edgeA(key: Long): Int = (key / BASE).toInt()

    fun edgeB(key: Long): Int = (key % BASE).toInt()

    /** The mesh with the points that no face uses thrown away and the rest numbered again. [parts] stay. */
    private fun compact(parts: List<MeshPart>, pos: List<Float>, ids: List<IntArray>, color: List<Int>, part: List<Int>): EditMesh {
        val used = java.util.TreeSet<Int>()
        for (f in ids) for (v in f) used.add(v)
        val renumber = HashMap<Int, Int>()
        val out = FloatArray(used.size * 3)
        var n = 0
        for (v in used) {
            renumber[v] = n
            out[n * 3] = pos[v * 3]; out[n * 3 + 1] = pos[v * 3 + 1]; out[n * 3 + 2] = pos[v * 3 + 2]
            n++
        }
        val faces = ids.indices.map { i -> MeshFace(IntArray(ids[i].size) { renumber.getValue(ids[i][it]) }, color[i], part[i]) }
        return EditMesh(out, faces, parts)
    }

    private fun validPoints(m: EditMesh, pts: Collection<Int>): List<Int> = pts.filter { it in 0 until m.vertexCount }.distinct().sorted()

    /** The points move by (dx, dy, dz). The faces that use them stretch. */
    fun movePoints(m: EditMesh, pts: Collection<Int>, dx: Float, dy: Float, dz: Float): EditMesh {
        val list = validPoints(m, pts)
        require(list.isNotEmpty()) { "pick a point first" }
        val pos = m.pos.copyOf()
        for (v in list) { pos[v * 3] += dx; pos[v * 3 + 1] += dy; pos[v * 3 + 2] += dz }
        return EditMesh(pos, m.faces, m.parts)
    }

    /** The points are joined into one point in their middle. A face that is left with fewer than three different points goes away. */
    fun weld(m: EditMesh, pts: Collection<Int>): EditMesh {
        val list = validPoints(m, pts)
        require(list.size >= 2) { "pick two points or more to weld" }
        val keep = list[0]
        var cx = 0f; var cy = 0f; var cz = 0f
        for (v in list) { cx += m.pos[v * 3]; cy += m.pos[v * 3 + 1]; cz += m.pos[v * 3 + 2] }
        val pos = ArrayList<Float>(m.pos.size)
        for (x in m.pos) pos.add(x)
        pos[keep * 3] = cx / list.size; pos[keep * 3 + 1] = cy / list.size; pos[keep * 3 + 2] = cz / list.size
        val joined = list.toHashSet()
        val ids = ArrayList<IntArray>()
        val color = ArrayList<Int>()
        val part = ArrayList<Int>()
        for (f in m.faces) {
            val mapped = ArrayList<Int>(f.ids.size)
            for (v in f.ids) {
                val w = if (v in joined) keep else v
                if (mapped.isEmpty() || mapped.last() != w) mapped.add(w)
            }
            while (mapped.size > 1 && mapped.first() == mapped.last()) mapped.removeAt(mapped.size - 1)
            if (mapped.size < 3 || mapped.toHashSet().size < 3) continue
            ids += mapped.toIntArray(); color += f.color; part += f.part
        }
        require(ids.isNotEmpty()) { "welding these points would leave no face" }
        return compact(m.parts, pos, ids, color, part)
    }

    /** The faces that use any of the points are deleted (the points go with them when nothing else uses them). */
    fun deletePoints(m: EditMesh, pts: Collection<Int>): EditMesh {
        val list = validPoints(m, pts).toHashSet()
        require(list.isNotEmpty()) { "pick a point first" }
        val keepIds = ArrayList<IntArray>()
        val color = ArrayList<Int>()
        val part = ArrayList<Int>()
        for (f in m.faces) {
            if (f.ids.any { it in list }) continue
            keepIds += f.ids; color += f.color; part += f.part
        }
        require(keepIds.size < m.faces.size) { "no face uses those points" }
        val pos = ArrayList<Float>(m.pos.size)
        for (x in m.pos) pos.add(x)
        return compact(m.parts, pos, keepIds, color, part)
    }

    // ------------------------------------------------------------------------------------------------ edges

    private fun edgeFaces(m: EditMesh): HashMap<Long, MutableList<Int>> {
        val map = HashMap<Long, MutableList<Int>>()
        for (fi in m.faces.indices) {
            val ids = m.faces[fi].ids
            for (k in ids.indices) map.getOrPut(edgeKey(ids[k], ids[(k + 1) % ids.size])) { ArrayList(2) }.add(fi)
        }
        return map
    }

    /** The edges between a picked face and a face that is not picked (only edges with two faces): the outline of the picked faces. */
    fun outline(m: EditMesh, faces: Collection<Int>): List<Long> {
        val picked = faces.toHashSet()
        val out = ArrayList<Long>()
        for ((key, list) in edgeFaces(m)) {
            if (list.size != 2) continue
            val n = list.count { it in picked }
            if (n == 1) out += key
        }
        return out.sorted()
    }

    /** Edges with two faces that meet at [minAngleDeg] degrees or more; only edges of the picked faces when some are picked. */
    fun sharp(m: EditMesh, faces: Collection<Int>, minAngleDeg: Float): List<Long> {
        val picked = faces.filter { it in m.faces.indices }.toHashSet()
        val limit = cos(Math.toRadians(minAngleDeg.toDouble())).toFloat()
        val out = ArrayList<Long>()
        for ((key, list) in edgeFaces(m)) {
            if (list.size != 2) continue
            if (picked.isNotEmpty() && list.none { it in picked }) continue
            val a = m.normal(list[0])
            val b = m.normal(list[1])
            if (a[0] * b[0] + a[1] * b[1] + a[2] * b[2] <= limit) out += key
        }
        return out.sorted()
    }

    class BevelResult(val mesh: EditMesh, val done: Int, val skipped: Int, val note: String?)

    /**
     * Bevels [edges] (see [edgeKey]) with a strip [width] units wide (cut down to 45 % of a side that is shorter). The edges are done in
     * order and the ones after are followed through the cuts. [BevelResult.skipped] counts the edges that could not be bevelled and
     * [BevelResult.note] says why for the first of them. The mesh is the same object when nothing was done.
     */
    fun bevel(m: EditMesh, edges: Collection<Long>, width: Float): BevelResult {
        require(width > 0f && !width.isInfinite() && !width.isNaN()) { "the width must be more than 0" }
        val pos = ArrayList<Float>(m.pos.size + 64)
        for (x in m.pos) pos.add(x)
        val ids = ArrayList<IntArray>(m.faces.size + 16)
        val color = ArrayList<Int>(m.faces.size + 16)
        val part = ArrayList<Int>(m.faces.size + 16)
        for (f in m.faces) { ids.add(f.ids.copyOf()); color.add(f.color); part.add(f.part) }
        val todo = ArrayList<IntArray>()
        for (k in edges.distinct()) todo.add(intArrayOf(edgeA(k), edgeB(k)))
        var done = 0
        var skipped = 0
        var note: String? = null
        fun skip(why: String) { skipped++; if (note == null) note = why }

        fun pred(face: Int, v: Int): Int { val a = ids[face]; return a[(a.indexOf(v) + a.size - 1) % a.size] }
        fun succ(face: Int, v: Int): Int { val a = ids[face]; return a[(a.indexOf(v) + 1) % a.size] }
        fun replace(face: Int, v: Int, with: IntArray) {
            val a = ids[face]
            val i = a.indexOf(v)
            val out = IntArray(a.size - 1 + with.size)
            for (k in 0 until i) out[k] = a[k]
            for (k in with.indices) out[i + k] = with[k]
            for (k in i + 1 until a.size) out[k - 1 + with.size] = a[k]
            ids[face] = out
        }
        /** A new point on the line from [from] to [to], [width] away (at most 45 % of the way). -1 when the two are on top of each other. */
        fun slide(from: Int, to: Int): Int {
            val dx = pos[to * 3] - pos[from * 3]
            val dy = pos[to * 3 + 1] - pos[from * 3 + 1]
            val dz = pos[to * 3 + 2] - pos[from * 3 + 2]
            val len = sqrt(dx * dx + dy * dy + dz * dz)
            if (len < 1e-6f) return -1
            val k = min(width, len * 0.45f) / len
            pos.add(pos[from * 3] + dx * k); pos.add(pos[from * 3 + 1] + dy * k); pos.add(pos[from * 3 + 2] + dz * k)
            return pos.size / 3 - 1
        }

        while (todo.isNotEmpty()) {
            val e = todo.removeAt(0)
            val a = e[0]
            val b = e[1]
            val count = pos.size / 3
            if (a < 0 || b < 0 || a >= count || b >= count || a == b) { skip("an edge was cut away by an earlier bevel"); continue }
            if (ids.size + 1 > EditMesh.MAX_FACES || count + 4 > EditMesh.MAX_VERTICES) { skip("the mesh would be too big"); break }
            var f1 = -1
            var f2 = -1
            var shared = 0
            for (fi in ids.indices) {
                val v = ids[fi]
                for (k in v.indices) {
                    val x = v[k]
                    val y = v[(k + 1) % v.size]
                    if (x == a && y == b) { shared++; f1 = fi } else if (x == b && y == a) { shared++; f2 = fi }
                }
            }
            if (shared != 2 || f1 < 0 || f2 < 0 || f1 == f2) { skip("an edge must be shared by exactly two faces that run the same way round"); continue }
            val atA = ArrayList<Int>()
            val atB = ArrayList<Int>()
            for (fi in ids.indices) {
                if (ids[fi].contains(a)) atA.add(fi)
                if (ids[fi].contains(b)) atB.add(fi)
            }
            if (atA.size != 3 || atB.size != 3) { skip("a bevel needs both ends of the edge to meet exactly three faces (an end meets ${if (atA.size != 3) atA.size else atB.size})"); continue }
            val f3a = atA.firstOrNull { it != f1 && it != f2 }
            val f3b = atB.firstOrNull { it != f1 && it != f2 }
            if (f3a == null || f3b == null) { skip("the faces round the edge are not what a bevel expects"); continue }
            if (ids[f1].count { it == a } != 1 || ids[f1].count { it == b } != 1 || ids[f2].count { it == a } != 1 || ids[f2].count { it == b } != 1 ||
                ids[f3a].count { it == a } != 1 || ids[f3b].count { it == b } != 1) { skip("a face uses an end of the edge twice"); continue }
            val c1a = pred(f1, a)
            val c1b = succ(f1, b)
            val c2a = succ(f2, a)
            val c2b = pred(f2, b)
            if (c1a == c2a || c1b == c2b || succ(f3a, a) != c1a || pred(f3a, a) != c2a || pred(f3b, b) != c1b || succ(f3b, b) != c2b) {
                skip("the faces round an end of the edge do not close a corner"); continue
            }
            val a1 = slide(a, c1a)
            val a2 = slide(a, c2a)
            val b1 = slide(b, c1b)
            val b2 = slide(b, c2b)
            if (a1 < 0 || a2 < 0 || b1 < 0 || b2 < 0) { skip("a side of the edge has no length"); continue }
            replace(f1, a, intArrayOf(a1))
            replace(f1, b, intArrayOf(b1))
            replace(f2, a, intArrayOf(a2))
            replace(f2, b, intArrayOf(b2))
            replace(f3a, a, intArrayOf(a2, a1))
            replace(f3b, b, intArrayOf(b1, b2))
            ids.add(intArrayOf(b1, a1, a2, b2)); color.add(color[f1]); part.add(part[f1])
            done++
            // the edges that are still to do follow the points that were split
            for (o in todo) {
                for (end in 0..1) {
                    val u = o[end]
                    val other = o[1 - end]
                    if (u == a) o[end] = if (other == c1a) a1 else if (other == c2a) a2 else -1
                    else if (u == b) o[end] = if (other == c1b) b1 else if (other == c2b) b2 else -1
                }
            }
        }
        if (done == 0) return BevelResult(m, 0, skipped, note)
        return BevelResult(compact(m.parts, pos, ids, color, part), done, skipped, note)
    }

    // ------------------------------------------------------------------------------------------------ baked shadow

    private const val RAYS = 14

    /**
     * Darkens the faces in [faces] (all faces when it is empty) by how much other faces crowd them. [strength] is from 0 (exclusive) to 2:
     * 1 is a clear shadow in a corner, 2 a heavy one. Every face keeps at least 30 % of its colour.
     */
    fun bakeShadow(m: EditMesh, faces: Collection<Int>, strength: Float): EditMesh {
        require(strength > 0f && strength <= 2f) { "the strength must be more than 0 and at most 2" }
        val target = faces.filter { it in m.faces.indices }.ifEmpty { m.faces.indices.toList() }
        if (target.isEmpty()) return m
        // every face as triangles
        val tri = ArrayList<Float>()
        val owner = ArrayList<Int>()
        for (fi in m.faces.indices) {
            val ids = m.faces[fi].ids
            for (k in 1 until ids.size - 1) {
                for (v in intArrayOf(ids[0], ids[k], ids[k + 1])) { tri.add(m.pos[v * 3]); tri.add(m.pos[v * 3 + 1]); tri.add(m.pos[v * 3 + 2]) }
                owner.add(fi)
            }
        }
        val tn = owner.size
        if (tn == 0) return m
        val triArr = tri.toFloatArray()
        val b = m.bounds()
        val diag = sqrt((b[3] - b[0]) * (b[3] - b[0]) + (b[4] - b[1]) * (b[4] - b[1]) + (b[5] - b[2]) * (b[5] - b[2]))
        if (diag < 1e-6f) return m
        val reach = max(diag * 0.18f, 1e-3f)
        val cell = reach / 2f
        fun cellOf(x: Float, lo: Float): Int = Math.floor(((x - lo) / cell).toDouble()).toInt()
        fun cellKey(ix: Int, iy: Int, iz: Int): Long = (ix.toLong() * 8192L + iy) * 8192L + iz
        val grid = HashMap<Long, MutableList<Int>>()
        for (t in 0 until tn) {
            var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var z0 = Float.MAX_VALUE
            var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE; var z1 = -Float.MAX_VALUE
            for (c in 0 until 3) {
                val x = triArr[t * 9 + c * 3]; val y = triArr[t * 9 + c * 3 + 1]; val z = triArr[t * 9 + c * 3 + 2]
                x0 = min(x0, x); y0 = min(y0, y); z0 = min(z0, z); x1 = max(x1, x); y1 = max(y1, y); z1 = max(z1, z)
            }
            for (ix in cellOf(x0, b[0])..cellOf(x1, b[0])) for (iy in cellOf(y0, b[1])..cellOf(y1, b[1])) for (iz in cellOf(z0, b[2])..cellOf(z1, b[2])) {
                grid.getOrPut(cellKey(ix, iy, iz)) { ArrayList(4) }.add(t)
            }
        }
        val rays = if (target.size > 3000) 8 else RAYS
        val mark = IntArray(tn)
        val factor = HashMap<Int, Float>()
        val near = ArrayList<Int>()
        for (fi in target) {
            val ids = m.faces[fi].ids
            if (m.area(fi) < 1e-8f) continue
            var cx = 0f; var cy = 0f; var cz = 0f
            for (v in ids) { cx += m.pos[v * 3]; cy += m.pos[v * 3 + 1]; cz += m.pos[v * 3 + 2] }
            cx /= ids.size; cy /= ids.size; cz /= ids.size
            val n = m.normal(fi)
            val eps = reach * 0.02f
            val ox = cx + n[0] * eps; val oy = cy + n[1] * eps; val oz = cz + n[2] * eps
            // two directions across the face
            val hx = if (abs(n[0]) < 0.9f) 1f else 0f
            val hy = if (abs(n[0]) < 0.9f) 0f else 1f
            var tx = n[1] * 0f - n[2] * hy; var ty = n[2] * hx - n[0] * 0f; var tz = n[0] * hy - n[1] * hx
            val tl = sqrt(tx * tx + ty * ty + tz * tz)
            tx /= tl; ty /= tl; tz /= tl
            val bx = n[1] * tz - n[2] * ty; val by = n[2] * tx - n[0] * tz; val bz = n[0] * ty - n[1] * tx
            // the triangles near the face
            near.clear()
            val stamp = fi + 1
            for (ix in cellOf(ox - reach, b[0])..cellOf(ox + reach, b[0])) for (iy in cellOf(oy - reach, b[1])..cellOf(oy + reach, b[1])) for (iz in cellOf(oz - reach, b[2])..cellOf(oz + reach, b[2])) {
                val list = grid[cellKey(ix, iy, iz)] ?: continue
                for (t in list) if (mark[t] != stamp && owner[t] != fi) { mark[t] = stamp; near.add(t) }
            }
            var occ = 0f
            if (near.isNotEmpty()) for (r in 0 until rays) {
                val u = (r + 0.5f) / rays
                val phi = r * 2.3999632f
                val rad = sqrt(u)
                val s = sqrt(1f - u)
                val dx = tx * rad * cos(phi.toDouble()).toFloat() + bx * rad * Math.sin(phi.toDouble()).toFloat() + n[0] * s
                val dy = ty * rad * cos(phi.toDouble()).toFloat() + by * rad * Math.sin(phi.toDouble()).toFloat() + n[1] * s
                val dz = tz * rad * cos(phi.toDouble()).toFloat() + bz * rad * Math.sin(phi.toDouble()).toFloat() + n[2] * s
                var best = reach
                for (t in near) {
                    val h = hit(ox, oy, oz, dx, dy, dz, triArr, t * 9, best)
                    if (h > 0f && h < best) best = h
                }
                if (best < reach) occ += 1f - best / reach
            }
            occ /= rays
            factor[fi] = (1f - min(1f, strength * occ)).coerceIn(0.3f, 1f)
        }
        var changed = false
        val out = m.faces.mapIndexed { i, f ->
            val k = factor[i]
            if (k == null || k >= 0.999f) f else {
                changed = true
                val r = ((f.color shr 16 and 255) * k).toInt().coerceIn(0, 255)
                val g = ((f.color shr 8 and 255) * k).toInt().coerceIn(0, 255)
                val bl = ((f.color and 255) * k).toInt().coerceIn(0, 255)
                MeshFace(f.ids, (r shl 16) or (g shl 8) or bl, f.part)
            }
        }
        return if (changed) EditMesh(m.pos, out, m.parts) else m
    }

    /** Where a ray from (ox, oy, oz) along (dx, dy, dz) meets the triangle at [at] in [tri] (a distance), or -1; only hits nearer than [max]. */
    private fun hit(ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float, tri: FloatArray, at: Int, max: Float): Float {
        val ax = tri[at]; val ay = tri[at + 1]; val az = tri[at + 2]
        val e1x = tri[at + 3] - ax; val e1y = tri[at + 4] - ay; val e1z = tri[at + 5] - az
        val e2x = tri[at + 6] - ax; val e2y = tri[at + 7] - ay; val e2z = tri[at + 8] - az
        val px = dy * e2z - dz * e2y; val py = dz * e2x - dx * e2z; val pz = dx * e2y - dy * e2x
        val det = e1x * px + e1y * py + e1z * pz
        if (abs(det) < 1e-9f) return -1f
        val inv = 1f / det
        val sx = ox - ax; val sy = oy - ay; val sz = oz - az
        val u = (sx * px + sy * py + sz * pz) * inv
        if (u < 0f || u > 1f) return -1f
        val qx = sy * e1z - sz * e1y; val qy = sz * e1x - sx * e1z; val qz = sx * e1y - sy * e1x
        val v = (dx * qx + dy * qy + dz * qz) * inv
        if (v < 0f || u + v > 1f) return -1f
        val t = (e2x * qx + e2y * qy + e2z * qz) * inv
        return if (t > 1e-5f && t < max) t else -1f
    }

    /** One line for each point of the picked faces ("12: x y z"), at most [limit]; for the MCP tool mesh_points. */
    fun pointLines(m: EditMesh, faces: Collection<Int>, limit: Int): List<String> {
        val src = faces.filter { it in m.faces.indices }.ifEmpty { m.faces.indices.toList() }
        val seen = java.util.TreeSet<Int>()
        for (f in src) for (v in m.faces[f].ids) seen.add(v)
        return seen.take(limit).map { v -> String.format(java.util.Locale.US, "%d: %.3f %.3f %.3f", v, m.pos[v * 3], m.pos[v * 3 + 1], m.pos[v * 3 + 2]) }
    }
}
