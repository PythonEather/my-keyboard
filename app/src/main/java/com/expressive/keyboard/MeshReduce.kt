package com.expressive.keyboard

/*
 * 12.2.0 beta 42, PocketLight Model editor: fewer triangles. The decimate modifier ([MeshMods]) sends the faces of a part here.
 *
 * Every face is cut into triangles (a fan from its first corner). The triangles go to meshoptimizer in groups, one group for each part and
 * colour, and each group keeps its border where it is, so two colours never pull apart and no gap opens. What comes back are plain triangles
 * on the points the mesh already has (nothing moves, no new point is made), each with the colour and part of its group.
 *
 * The ratio is the share of triangles that stays. A round shape can keep more than that: the reduction stops before it bends a group by more
 * than a tenth of its size. No Android classes here except the native library, so a plain JVM runs it through [engine].
 */
internal object MeshReduce {
    private val ready: Boolean by lazy {
        try { System.loadLibrary("materialboard_mesh"); true } catch (e: UnsatisfiedLinkError) { false }
    }

    private external fun nativeReduce(pos: FloatArray, pointCount: Int, tris: IntArray, groups: IntArray, groupCount: Int, ratio: Float): IntArray?

    /** Stands in for the native library on a plain JVM (tests). Takes the same arguments as nativeReduce and gives a, b, c, group for every triangle left. */
    @Volatile var engine: ((FloatArray, Int, IntArray, IntArray, Int, Float) -> IntArray?)? = null

    /** How many triangles a list of faces makes in the .glb. */
    fun triangles(faces: List<MeshFace>): Int = faces.sumOf { maxOf(it.ids.size - 2, 0) }

    /**
     * [faces] cut into triangles and reduced to about [ratio] of them. [pos] holds x, y, z of the points, [pointCount] says how many are in use.
     * Throws IllegalArgumentException (a message that says what is wrong) when the library is not there or cannot do it.
     */
    fun reduce(pos: FloatArray, pointCount: Int, faces: List<MeshFace>, ratio: Float): List<MeshFace> {
        require(ratio > 0f && ratio < 1f) { "the ratio of triangles to keep must be more than 0 and less than 1" }
        val tris = IntList(faces.size * 3 + 16)
        val groups = IntList(faces.size + 16)
        val groupOf = HashMap<Long, Int>()
        val groupColor = ArrayList<Int>()
        val groupPart = ArrayList<Int>()
        for (f in faces) {
            if (f.ids.size < 3) continue
            val key = (f.part.toLong() shl 32) or (f.color.toLong() and 0xFFFFFFL)
            val g = groupOf.getOrPut(key) { groupColor.add(f.color); groupPart.add(f.part); groupColor.size - 1 }
            for (k in 1 until f.ids.size - 1) {
                tris.add(f.ids[0]); tris.add(f.ids[k]); tris.add(f.ids[k + 1])
                groups.add(g)
            }
        }
        if (groups.size == 0) return faces
        val triArray = tris.a.copyOf(tris.size)
        val groupArray = groups.a.copyOf(groups.size)
        val hook = engine
        val raw = when {
            hook != null -> hook(pos, pointCount, triArray, groupArray, groupColor.size, ratio)
            ready -> nativeReduce(pos, pointCount, triArray, groupArray, groupColor.size, ratio)
            else -> throw IllegalArgumentException("the decimate modifier needs the native library of the app, and it is not loaded here")
        } ?: throw IllegalArgumentException("the triangles could not be reduced (a point number is wrong, or there are no triangles)")
        require(raw.size % 4 == 0 && raw.isNotEmpty()) { "the triangles could not be reduced (the library gave back no triangle)" }
        val out = ArrayList<MeshFace>(raw.size / 4)
        for (i in raw.indices step 4) {
            val g = raw[i + 3]
            require(g in groupColor.indices) { "the triangles could not be reduced (the library gave back a wrong group)" }
            out += MeshFace(intArrayOf(raw[i], raw[i + 1], raw[i + 2]), groupColor[g], groupPart[g])
        }
        return out
    }
}
