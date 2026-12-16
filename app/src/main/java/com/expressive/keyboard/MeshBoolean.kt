package com.expressive.keyboard

/*
 * 12.2.0 beta 43, PocketLight Model editor: cut, join and intersect two parts (Manifold).
 *
 * The geometry modifiers of the two parts are applied first. Both must then be closed shapes. Every triangle goes to Manifold with the number
 * of the face it came from, so each triangle of the result gets that face's colour back. The whole result belongs to the first part (the
 * walls of a new window too); the second part keeps its name and has no faces left. No Android classes here except the native library, so a
 * plain JVM runs it through [engine].
 */
internal object MeshBoolean {
    /** The numbers of the modes, in this order. */
    val MODES = listOf("subtract", "join", "intersect")

    private val ready: Boolean by lazy {
        try { System.loadLibrary("materialboard_mesh"); true } catch (e: UnsatisfiedLinkError) { false }
    }

    private external fun nativeCombine(apos: FloatArray, atris: IntArray, aids: IntArray, bpos: FloatArray, btris: IntArray, bids: IntArray, mode: Int, maxTris: Int): IntArray?

    /** One part as triangles: its own points, three point numbers for each triangle and the face number of each triangle. */
    class Shape(val pos: FloatArray, val tris: IntArray, val ids: IntArray)

    /** Stands in for the native library on a plain JVM (tests). Takes the two shapes, the mode and the most triangles, gives what nativeCombine gives. */
    @Volatile var engine: ((Shape, Shape, Int, Int) -> IntArray?)? = null

    private fun shape(mesh: EditMesh, faces: List<MeshFace>, firstId: Int): Shape {
        val pos = FloatList(256)
        val number = HashMap<Int, Int>()
        val tris = IntList(faces.size * 6 + 16)
        val ids = IntList(faces.size * 2 + 16)
        for ((i, f) in faces.withIndex()) {
            val local = IntArray(f.ids.size) { k ->
                val v = f.ids[k]
                number.getOrPut(v) {
                    pos.add3(mesh.pos[v * 3], mesh.pos[v * 3 + 1], mesh.pos[v * 3 + 2])
                    pos.size / 3 - 1
                }
            }
            for (k in 1 until local.size - 1) {
                tris.add(local[0]); tris.add(local[k]); tris.add(local[k + 1])
                ids.add(firstId + i)
            }
        }
        return Shape(pos.toArray(), tris.a.copyOf(tris.size), ids.a.copyOf(ids.size))
    }

    private fun why(code: Int, a: String, b: String, mode: Int): String = when (code) {
        1, 2 -> "part \"${if (code == 1) a else b}\" is not a closed shape, so it cannot be cut or joined. Every edge needs a face on both sides (Solidify turns a plane into a plate)"
        3 -> "\"$a\" and \"$b\" do not overlap, so there is nothing to ${MODES[mode]}"
        4 -> "nothing would be left"
        5 -> "the result would be too big for the editor"
        6, 7 -> "part \"${if (code == 6) a else b}\" is inside out (its faces point inwards)"
        else -> "the two parts could not be combined"
    }

    /**
     * Part [first] minus, joined with or intersected with part [second] ([mode] is a place in [MODES]). The faces of the result are picked.
     * Throws IllegalArgumentException (a message that says what is wrong) and changes nothing when it cannot be done.
     */
    fun combine(st: MeshState, first: Int, second: Int, mode: Int): MeshState {
        require(mode in MODES.indices) { "the mode must be ${MODES.joinToString(", ")}" }
        require(first in st.mesh.parts.indices && second in st.mesh.parts.indices) { "there is no such part" }
        require(first != second) { "pick two different parts" }

        var work = st
        for (p in intArrayOf(first, second)) if (work.mesh.parts[p].mods.any { it.isGeometry }) work = MeshMods.apply(work, p)
        val m = work.mesh
        fun inPart(f: MeshFace, p: Int): Boolean = if (p == 0) f.part == 0 || f.part !in m.parts.indices else f.part == p

        val a = m.faces.filter { inPart(it, first) }
        val b = m.faces.filter { inPart(it, second) }
        val nameA = m.parts[first].name
        val nameB = m.parts[second].name
        require(a.isNotEmpty()) { "part \"$nameA\" has no faces" }
        require(b.isNotEmpty()) { "part \"$nameB\" has no faces" }
        val rest = m.faces.filter { !inPart(it, first) && !inPart(it, second) }
        val room = EditMesh.MAX_FACES - rest.size
        require(room > 0) { "the result would be too big for the editor" }

        val shapeA = shape(m, a, 0)
        val shapeB = shape(m, b, a.size)
        val hook = engine
        val raw = when {
            hook != null -> hook(shapeA, shapeB, mode, room)
            ready -> nativeCombine(shapeA.pos, shapeA.tris, shapeA.ids, shapeB.pos, shapeB.tris, shapeB.ids, mode, room)
            else -> throw IllegalArgumentException("cut and join need the native library of the app, and it is not loaded here")
        } ?: throw IllegalArgumentException(why(8, nameA, nameB, mode))
        require(raw.isNotEmpty() && raw[0] == 0) { why(raw.firstOrNull() ?: 8, nameA, nameB, mode) }
        val count = raw[1]
        val start = 2 + count * 3
        require(count > 0 && start < raw.size && (raw.size - start) % 4 == 0) { why(8, nameA, nameB, mode) }

        // the points of the other parts first, then the points of the result
        val pos = FloatList(m.pos.size + 64)
        val number = HashMap<Int, Int>()
        val faces = ArrayList<MeshFace>(rest.size + (raw.size - start) / 4)
        for (f in rest) {
            val ids = IntArray(f.ids.size) { k ->
                val v = f.ids[k]
                number.getOrPut(v) {
                    pos.add3(m.pos[v * 3], m.pos[v * 3 + 1], m.pos[v * 3 + 2])
                    pos.size / 3 - 1
                }
            }
            faces += MeshFace(ids, f.color, f.part)
        }
        val base = pos.size / 3
        for (i in 0 until count) pos.add3(Float.fromBits(raw[2 + i * 3]), Float.fromBits(raw[3 + i * 3]), Float.fromBits(raw[4 + i * 3]))
        val sources = a + b
        for (i in start until raw.size step 4) {
            val source = raw[i + 3]
            require(source in sources.indices && raw[i] in 0 until count && raw[i + 1] in 0 until count && raw[i + 2] in 0 until count) { why(8, nameA, nameB, mode) }
            faces += MeshFace(intArrayOf(base + raw[i], base + raw[i + 1], base + raw[i + 2]), sources[source].color, first)
        }
        require(faces.size <= EditMesh.MAX_FACES && pos.size / 3 <= EditMesh.MAX_VERTICES) { why(5, nameA, nameB, mode) }
        return MeshState(EditMesh(pos.toArray(), faces, m.parts), (rest.size until faces.size).toSet())
    }
}
