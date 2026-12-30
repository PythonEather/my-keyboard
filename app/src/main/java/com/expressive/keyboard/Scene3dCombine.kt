package com.expressive.keyboard

import kotlin.math.roundToInt

/*
 * 12.3.0 beta 1: glues the small flat-colour pieces of a model together, so that a model made of dozens of materials costs a few
 * draw calls. Each colour becomes one pixel of a tiny palette picture and the glued part's texture coordinates point at it.
 * No Android classes here.
 */
internal object Scene3dCombine {
    /** Parts below this size have no lower-detail copies, so gluing them loses none. */
    private const val SMALL_TRIANGLES = 200
    private const val MAX_VERTS = 65000
    private const val MAX_COLOURS = 256
    /** A model is left alone unless at least this many draw calls are saved. */
    private const val MIN_SAVED = 3

    private val WHITE = floatArrayOf(1f, 1f, 1f, 1f)
    private val DARK = floatArrayOf(0f, 0f, 0f)

    /** What pieces must share to be glued: everything about the surface except its colour. */
    private data class Key(
        val skinned: Boolean, val er: Int, val eg: Int, val eb: Int,
        val specular: Int, val shininess: Int, val twoSided: Boolean, val cut: Int
    )

    /** [taken]: the indices of the parts of the model that [parts] replace. */
    class Plan(val taken: Set<Int>, val parts: List<ModelPart>)

    private fun fits(p: ModelPart): Boolean {
        if (p.indices.size / 3 >= SMALL_TRIANGLES) return false
        val m = p.material ?: return true
        if (m.textureBytes != null || m.textureFile != null || m.translucent) return false
        return m.color[3] >= 0.999f && m.color[0] <= 1f && m.color[1] <= 1f && m.color[2] <= 1f
    }

    private fun keyOf(p: ModelPart): Key {
        val m = p.material
        val e = m?.emissive ?: DARK
        return Key(
            p.skinned, (e[0] * 1000f).roundToInt(), (e[1] * 1000f).roundToInt(), (e[2] * 1000f).roundToInt(),
            ((m?.specular ?: 0.2f) * 100f).roundToInt(), (m?.shininess ?: 32f).roundToInt(),
            m?.doubleSided ?: false, ((m?.alphaCut ?: 0f) * 100f).roundToInt()
        )
    }

    private fun argb(c: FloatArray): Int {
        fun b(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (0xFF shl 24) or (b(c[0]) shl 16) or (b(c[1]) shl 8) or b(c[2])
    }

    /** null when gluing is not worth it. */
    fun plan(data: ModelData): Plan? {
        val groups = LinkedHashMap<Key, ArrayList<Int>>()
        data.parts.forEachIndexed { i, p -> if (fits(p)) groups.getOrPut(keyOf(p)) { ArrayList<Int>() }.add(i) }
        val glue = groups.values.filter { it.size > 1 }
        if (glue.isEmpty()) return null

        // one palette for the whole model, so all its glued parts share one picture
        val colours = LinkedHashMap<Int, Int>()
        for (g in glue) for (i in g) colours.getOrPut(argb(data.parts[i].material?.color ?: WHITE)) { colours.size }
        if (colours.size > MAX_COLOURS) return null
        var width = 4
        while (width < colours.size) width *= 2
        val pixels = IntArray(width * 4) { -1 }
        for ((c, at) in colours) for (row in 0 until 4) pixels[row * width + at] = c
        val png = MeshTex.encodePng(width, 4, pixels)

        val out = ArrayList<ModelPart>()
        val taken = HashSet<Int>()
        for (g in glue) {
            var from = 0
            while (from < g.size) {
                var to = from
                var verts = 0
                while (to < g.size && (to == from || verts + data.parts[g[to]].vertexCount <= MAX_VERTS)) {
                    verts += data.parts[g[to]].vertexCount
                    to++
                }
                out.add(join(g.subList(from, to).map { data.parts[it] }, colours, width, png))
                from = to
            }
            taken.addAll(g)
        }
        return if (taken.size - out.size >= MIN_SAVED) Plan(taken, out) else null
    }

    private fun join(parts: List<ModelPart>, colours: Map<Int, Int>, width: Int, png: ByteArray): ModelPart {
        var verts = 0
        var count = 0
        for (p in parts) { verts += p.vertexCount; count += p.indices.size }
        val skinned = parts[0].skinned
        val pos = FloatArray(verts * 3)
        val nor = FloatArray(verts * 3)
        val uv = FloatArray(verts * 2)
        val idx = IntArray(count)
        val joints = if (skinned) FloatArray(verts * 4) else null
        val weights = if (skinned) FloatArray(verts * 4) else null
        var v = 0
        var k = 0
        for (p in parts) {
            val n = p.vertexCount
            p.positions.copyInto(pos, v * 3, 0, n * 3)
            p.normals.copyInto(nor, v * 3, 0, n * 3)
            val u = (colours.getValue(argb(p.material?.color ?: WHITE)) + 0.5f) / width
            for (i in 0 until n) { uv[(v + i) * 2] = u; uv[(v + i) * 2 + 1] = 0.5f }
            if (joints != null && weights != null) {
                p.joints?.copyInto(joints, v * 4, 0, n * 4)
                p.weights?.copyInto(weights, v * 4, 0, n * 4)
            }
            for (i in p.indices) idx[k++] = i + v
            v += n
        }
        val first = parts[0].material
        val material = ModelMaterial(
            "combined", floatArrayOf(1f, 1f, 1f, 1f), first?.emissive ?: floatArrayOf(0f, 0f, 0f),
            first?.specular ?: 0.2f, first?.shininess ?: 32f, null, png,
            first?.doubleSided ?: false, first?.alphaCut ?: 0f, false, palette = true
        )
        return ModelPart(pos, nor, uv, idx, material, joints, weights)
    }
}
