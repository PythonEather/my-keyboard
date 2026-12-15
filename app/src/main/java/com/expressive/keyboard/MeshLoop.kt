package com.expressive.keyboard

/*
 * 12.2.0 beta 38, PocketLight Model editor: loop cut.
 *
 * From one edge the cut walks across the four-sided faces: into a face by one edge, out by the opposite one, both ways, until it meets a
 * face that does not have four sides, an open border, or a face it already cut. Each face on the way is split in two. A face that only
 * touches a cut edge gets the new point in its outline, so no gap opens. No Android classes here.
 */
internal object MeshLoop {
    class Result(val mesh: EditMesh, val cut: Int, val picked: Set<Int>)

    /** Cuts the strip of faces through the edge [a]-[b]; [ratio] is where on the edge, from [a] to [b]. */
    fun cut(m: EditMesh, a: Int, b: Int, ratio: Float = 0.5f): Result {
        require(a != b && a in 0 until m.vertexCount && b in 0 until m.vertexCount) { "that edge does not exist" }
        require(ratio > 0.01f && ratio < 0.99f) { "the cut must be between 0.01 and 0.99 of the edge" }
        val byEdge = HashMap<Long, ArrayList<Int>>()
        for ((f, face) in m.faces.withIndex()) {
            val ids = face.ids
            for (k in ids.indices) byEdge.getOrPut(MeshPoints.edgeKey(ids[k], ids[(k + 1) % ids.size])) { ArrayList() }.add(f)
        }
        val start = byEdge[MeshPoints.edgeKey(a, b)] ?: throw IllegalArgumentException("no face uses that edge")

        val added = ArrayList<Float>()
        val mid = HashMap<Long, Int>()
        fun midOf(p: Int, q: Int) {
            mid.getOrPut(MeshPoints.edgeKey(p, q)) {
                for (c in 0 until 3) added.add(m.pos[p * 3 + c] + (m.pos[q * 3 + c] - m.pos[p * 3 + c]) * ratio)
                m.vertexCount + added.size / 3 - 1
            }
        }
        // face to the corner where the edge it was entered by begins
        val split = HashMap<Int, Int>()
        for (first in start) {
            var f = first
            var s0 = a
            var s1 = b
            while (f !in split) {
                val ids = m.faces[f].ids
                if (ids.size != 4) break
                val k = (0 until 4).firstOrNull { MeshPoints.edgeKey(ids[it], ids[(it + 1) % 4]) == MeshPoints.edgeKey(s0, s1) } ?: break
                val forward = ids[k] == s0
                val n0 = ids[(k + if (forward) 3 else 2) % 4]
                val n1 = ids[(k + if (forward) 2 else 3) % 4]
                split[f] = k
                midOf(s0, s1)
                midOf(n0, n1)
                val next = byEdge[MeshPoints.edgeKey(n0, n1)]?.firstOrNull { it != f } ?: break
                f = next
                s0 = n0
                s1 = n1
            }
        }
        require(split.isNotEmpty()) { "there is no four-sided face on that edge" }
        require(m.vertexCount + added.size / 3 <= EditMesh.MAX_VERTICES && m.faces.size + split.size <= EditMesh.MAX_FACES) { "the mesh would be too big" }

        val pos = m.pos.copyOf(m.pos.size + added.size)
        for (i in added.indices) pos[m.pos.size + i] = added[i]
        val faces = ArrayList<MeshFace>(m.faces.size + split.size)
        val picked = HashSet<Int>()
        for ((f, face) in m.faces.withIndex()) {
            val ids = face.ids
            val k = split[f]
            if (k != null) {
                val v0 = ids[k]
                val v1 = ids[(k + 1) % 4]
                val v2 = ids[(k + 2) % 4]
                val v3 = ids[(k + 3) % 4]
                val m1 = mid.getValue(MeshPoints.edgeKey(v0, v1))
                val m2 = mid.getValue(MeshPoints.edgeKey(v2, v3))
                picked.add(faces.size)
                faces += MeshFace(intArrayOf(v0, m1, m2, v3), face.color, face.part)
                picked.add(faces.size)
                faces += MeshFace(intArrayOf(m1, v1, v2, m2), face.color, face.part)
            } else {
                val out = ArrayList<Int>(ids.size + 2)
                for (i in ids.indices) {
                    out.add(ids[i])
                    mid[MeshPoints.edgeKey(ids[i], ids[(i + 1) % ids.size])]?.let { out.add(it) }
                }
                faces += if (out.size == ids.size) face else MeshFace(out.toIntArray(), face.color, face.part)
            }
        }
        return Result(EditMesh(pos, faces, m.parts), split.size, picked)
    }
}
