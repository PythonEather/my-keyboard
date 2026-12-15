package com.expressive.keyboard

/*
 * 12.2.0 beta 34, PocketLight Model editor: the look of a model in the editor.
 *
 * [creases] finds the edges where two faces meet at a sharp angle. The editor draws a light line along them (the Edge lines button), which
 * is what a bevel or a sloped plate looks like when it catches the light, and it makes the shape of a low poly model easy to read.
 * It is only drawn in the editor: it is not part of the mesh file or the .glb.
 */
internal object MeshLook {
    /** The faces count as a crease when their normals are further apart than this many degrees. */
    const val CREASE_DEGREES = 35f

    private fun key(a: Int, b: Int): Long = if (a < b) a.toLong() * 4_000_000L + b.toLong() else b.toLong() * 4_000_000L + a.toLong()

    /**
     * For every face, the sharp edges that it has, as point number pairs (a0, b0, a1, b1, ...), or null for a face with none.
     * An edge that only one face uses is not a crease. When more than two faces share an edge, each later face is compared with the first.
     */
    fun creases(mesh: EditMesh, degrees: Float = CREASE_DEGREES): Array<IntArray?> {
        val cosLimit = Math.cos(Math.toRadians(degrees.toDouble())).toFloat()
        val normals = Array(mesh.faces.size) { mesh.normal(it) }
        val first = HashMap<Long, Int>()
        val found = Array(mesh.faces.size) { ArrayList<Int>() }
        for (f in mesh.faces.indices) {
            val ids = mesh.faces[f].ids
            if (ids.size < 3) continue
            for (k in ids.indices) {
                val a = ids[k]
                val b = ids[(k + 1) % ids.size]
                val other = first.putIfAbsent(key(a, b), f) ?: continue
                val p = normals[other]
                val q = normals[f]
                if (p[0] * q[0] + p[1] * q[1] + p[2] * q[2] < cosLimit) {
                    found[other].add(a); found[other].add(b)
                    found[f].add(a); found[f].add(b)
                }
            }
        }
        return Array(mesh.faces.size) { i -> if (found[i].isEmpty()) null else found[i].toIntArray() }
    }
}
