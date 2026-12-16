package com.expressive.keyboard

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/*
 * 12.2.0 beta 38, PocketLight Model editor: modifiers and camo.
 *
 * A part holds a list of modifiers ([MeshPart.mods]). The mesh file keeps the plain faces and the list, so a modifier can be taken off again at
 * any time; the .glb (and so the lit view and the game) gets the result: [MeshMods.bake] makes a copy of the mesh with the modifiers applied,
 * and the .glb writers read the camo modifier of a part to give its faces UV coordinates and a camouflage picture.
 *
 *  - mirror { axis, at }: a mirror image of the part on the other side of the plane (the faces turned round, so they still look outwards).
 *  - array { count, offset }: count - 1 more copies of the part, each one offset further.
 *  - solidify { thickness }: a second skin inside the first one, joined by walls at open borders (a plane becomes a plate, a closed shape hollow).
 *  - subdivide { levels, smooth }: every face is cut into four-sided faces. smooth moves the points the way Catmull-Clark does (rounded shapes).
 *  - decimate { ratio }: fewer triangles (12.2.0 beta 42, see MeshReduce). Every face becomes triangles, and about ratio of them stay. The border of each part
 *    and colour does not move, so no gap opens. Points are not moved and none is made.
 *  - camo { colors, size, seed }: a camouflage picture (blobs of the colours) laid over the part. size is how many units one tile of the picture is.
 *
 * The order of the list counts: mirror then array copies the mirrored part too. No Android classes here, so it can run on a plain JVM.
 */
internal class MeshMod(
    val type: String,
    val axis: Int = 0,
    val at: Float = 0f,
    val count: Int = 2,
    val offset: FloatArray = floatArrayOf(1f, 0f, 0f),
    val thickness: Float = 0.05f,
    val levels: Int = 1,
    val smooth: Boolean = false,
    val colors: List<Int> = MeshMods.WOODLAND,
    val size: Float = 1.5f,
    val seed: Int = 1,
    val ratio: Float = 0.5f
) {
    /** True for the modifiers that change the faces; camo only changes how they are painted. */
    val isGeometry: Boolean get() = type != "camo"

    /** A short name for a button or a list: "mirror x", "array x4", "camo 1.5". */
    fun label(): String = when (type) {
        "mirror" -> "mirror " + "xyz"[axis.coerceIn(0, 2)]
        "array" -> "array x$count"
        "solidify" -> "solidify " + MeshMods.num(thickness)
        "subdivide" -> (if (smooth) "smooth subdivide " else "subdivide ") + levels
        "decimate" -> "decimate " + Math.round(ratio * 100f) + "%"
        else -> "camo " + MeshMods.num(size)
    }
}

internal object MeshMods {
    val TYPES = listOf("mirror", "array", "solidify", "subdivide", "decimate", "camo")

    /** The smallest and the biggest share of triangles a decimate can keep. */
    const val MIN_RATIO = 0.05f
    const val MAX_RATIO = 0.95f

    /** Most modifiers one part can hold. */
    const val MAX_PER_PART = 6

    /** The most faces the modifiers of a mesh may make (all parts together); the .glb is made from them. */
    const val MAX_BAKED_FACES = 60_000

    val WOODLAND = listOf(0x5E6B3A, 0x2F3B22, 0x7A5C34, 0x1E1E1A)
    val DESERT = listOf(0xC8B27A, 0x9C7C4A, 0x6E5A3A, 0xE0D3A8)
    val WINTER = listOf(0xE8EEF0, 0xB7C4C9, 0x7E8C93, 0xFFFFFF)

    /** The ready-made camouflage colours: name and colours (the first one is the base). */
    val PRESETS = listOf("woodland" to WOODLAND, "desert" to DESERT, "winter" to WINTER)

    fun num(x: Float): String = String.format(Locale.US, "%.3f", x).trimEnd('0').trimEnd('.').let { if (it.isEmpty() || it == "-0") "0" else it }

    private fun r4(v: Float): Double = Math.round(v * 10000.0) / 10000.0

    /** Throws IllegalArgumentException (a message that says what is wrong) when [m] cannot be used. */
    fun check(m: MeshMod) {
        require(m.type in TYPES) { "a modifier is one of ${TYPES.joinToString(", ")} (got \"${m.type}\")" }
        when (m.type) {
            "mirror" -> {
                require(m.axis in 0..2) { "the axis of a mirror must be x, y or z" }
                require(m.at.isFinite()) { "\"at\" must be a number" }
            }
            "array" -> {
                require(m.count in 2..MeshOps.MAX_ARRAY) { "the count of an array must be from 2 to ${MeshOps.MAX_ARRAY}" }
                require(m.offset.size == 3 && m.offset.all { it.isFinite() }) { "the offset of an array must be [x, y, z]" }
            }
            "solidify" -> require(m.thickness.isFinite() && m.thickness > 0f && m.thickness <= 10f) { "the thickness must be more than 0 and at most 10" }
            "subdivide" -> require(m.levels in 1..2) { "subdivide has 1 or 2 levels" }
            "decimate" -> require(m.ratio.isFinite() && m.ratio >= MIN_RATIO && m.ratio <= MAX_RATIO) { "the ratio of a decimate is the share of triangles to keep, from $MIN_RATIO to $MAX_RATIO" }
            else -> {
                require(m.colors.size in 2..5) { "camo needs 2 to 5 colours" }
                require(m.size.isFinite() && m.size >= 0.05f && m.size <= 100f) { "the size of the camo must be from 0.05 to 100 units" }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ the list on a part

    private fun withMods(st: MeshState, part: Int, mods: List<MeshMod>): MeshState {
        val m = st.mesh
        val parts = m.parts.mapIndexed { i, p -> if (i == part) MeshPart(p.name, p.px, p.py, p.pz, p.parent, mods) else p }
        return MeshState(EditMesh(m.pos, m.faces, parts), st.sel)
    }

    /** Puts [mod] at the end of the modifiers of [part]. A part has one camo only: a new camo takes the place of the old one. */
    fun add(st: MeshState, part: Int, mod: MeshMod): MeshState {
        val m = st.mesh
        require(part in m.parts.indices) { "there is no part number $part" }
        check(mod)
        val old = m.parts[part].mods
        val kept = if (mod.type == "camo") old.filter { it.type != "camo" } else old
        require(kept.size < MAX_PER_PART) { "a part can have $MAX_PER_PART modifiers at most" }
        return withMods(st, part, kept + mod)
    }

    /** Takes modifier number [index] (the last one when null) off [part]. */
    fun remove(st: MeshState, part: Int, index: Int? = null): MeshState {
        val m = st.mesh
        require(part in m.parts.indices) { "there is no part number $part" }
        val old = m.parts[part].mods
        require(old.isNotEmpty()) { "part \"${m.parts[part].name}\" has no modifier" }
        val at = index ?: (old.size - 1)
        require(at in old.indices) { "part \"${m.parts[part].name}\" has ${old.size} modifier${if (old.size == 1) "" else "s"}, numbered from 0 (got $at)" }
        return withMods(st, part, old.filterIndexed { i, _ -> i != at })
    }

    /** Takes every modifier off [part]. */
    fun clear(st: MeshState, part: Int): MeshState {
        require(part in st.mesh.parts.indices) { "there is no part number $part" }
        if (st.mesh.parts[part].mods.isEmpty()) return st
        return withMods(st, part, emptyList())
    }

    /** The camouflage colours of a preset name (woodland, desert or winter), or null. */
    fun presetColors(name: String): List<Int>? = PRESETS.firstOrNull { it.first == name.lowercase() }?.second

    /**
     * Makes the geometry modifiers of [part] (of every part when null) real faces and takes them off the list; a camo modifier stays. The faces
     * are numbered again and none is picked. Throws IllegalArgumentException when the result would be too big for the editor.
     */
    fun apply(st: MeshState, part: Int?): MeshState {
        val m = st.mesh
        if (part != null) require(part in m.parts.indices) { "there is no part number $part" }
        val scope = if (part == null) m else EditMesh(m.pos, m.faces, m.parts.mapIndexed { i, p ->
            if (i == part || p.mods.none { it.isGeometry }) p else MeshPart(p.name, p.px, p.py, p.pz, p.parent, p.mods.filter { !it.isGeometry })
        })
        val baked = bake(scope)
        // the parts that were not asked for keep their modifiers
        val parts = baked.parts.mapIndexed { i, p -> if (part == null || i == part) p else m.parts[i] }
        // points that no face uses any more (smooth subdivision replaces the old points) are thrown away
        val used = java.util.TreeSet<Int>()
        for (f in baked.faces) for (v in f.ids) used.add(v)
        val renumber = HashMap<Int, Int>()
        val pos = FloatArray(used.size * 3)
        var n = 0
        for (v in used) {
            renumber[v] = n
            pos[n * 3] = baked.pos[v * 3]; pos[n * 3 + 1] = baked.pos[v * 3 + 1]; pos[n * 3 + 2] = baked.pos[v * 3 + 2]
            n++
        }
        val faces = baked.faces.map { f -> MeshFace(IntArray(f.ids.size) { renumber.getValue(f.ids[it]) }, f.color, f.part) }
        require(faces.size <= EditMesh.MAX_FACES && used.size <= EditMesh.MAX_VERTICES) { "the result would be too big for the editor (${faces.size} faces)" }
        return MeshState(EditMesh(pos, faces, parts), emptySet())
    }

    // ------------------------------------------------------------------------------------------------ the file

    fun toJson(mods: List<MeshMod>): List<Any?> = mods.map { m ->
        val o = LinkedHashMap<String, Any?>()
        o["type"] = m.type
        when (m.type) {
            "mirror" -> { o["axis"] = "xyz"[m.axis.coerceIn(0, 2)].toString(); o["at"] = r4(m.at) }
            "array" -> { o["count"] = m.count; o["offset"] = m.offset.map { r4(it) } }
            "solidify" -> o["thickness"] = r4(m.thickness)
            "subdivide" -> { o["levels"] = m.levels; o["smooth"] = m.smooth }
            "decimate" -> o["ratio"] = r4(m.ratio)
            else -> { o["colors"] = m.colors.map { MeshJson.colorText(it) }; o["size"] = r4(m.size); o["seed"] = m.seed }
        }
        o
    }

    /** The modifiers of a part from the "mods" list of the mesh file (none when [raw] is null). A message in the exception says what is wrong. */
    fun fromJson(raw: Any?, partName: String): List<MeshMod> {
        if (raw == null) return emptyList()
        val list = raw as? List<*> ?: throw IllegalArgumentException("part \"$partName\": \"mods\" must be a list")
        require(list.size <= MAX_PER_PART) { "part \"$partName\" has more than $MAX_PER_PART modifiers" }
        val out = ArrayList<MeshMod>()
        for ((i, item) in list.withIndex()) {
            val o = item as? Map<*, *> ?: throw IllegalArgumentException("part \"$partName\": modifier $i is not an object")
            val type = o["type"] as? String ?: throw IllegalArgumentException("part \"$partName\": modifier $i has no \"type\"")
            fun f(key: String, def: Float): Float = (o[key] as? Number)?.toFloat() ?: def
            val axis = when ((o["axis"] as? String)?.lowercase()) { "x" -> 0; "y" -> 1; "z" -> 2; null -> 0; else -> throw IllegalArgumentException("part \"$partName\": modifier $i has an axis that is not x, y or z") }
            val offRaw = o["offset"] as? List<*>
            val offset = if (offRaw != null && offRaw.size == 3 && offRaw.all { it is Number }) FloatArray(3) { (offRaw[it] as Number).toFloat() } else floatArrayOf(1f, 0f, 0f)
            val colorsRaw = o["colors"] as? List<*>
            val colors = if (colorsRaw == null) WOODLAND else colorsRaw.map { c ->
                (c as? String)?.let { MeshJson.parseColor(it) } ?: throw IllegalArgumentException("part \"$partName\": modifier $i has a colour that is not like #aabbcc")
            }
            val mod = MeshMod(
                type, axis, f("at", 0f), (o["count"] as? Number)?.toInt() ?: 2, offset, f("thickness", 0.05f),
                (o["levels"] as? Number)?.toInt() ?: 1, o["smooth"] == true, colors, f("size", 1.5f), (o["seed"] as? Number)?.toInt() ?: 1, f("ratio", 0.5f)
            )
            try { check(mod) } catch (e: IllegalArgumentException) { throw IllegalArgumentException("part \"$partName\": modifier $i: ${e.message}") }
            out += mod
        }
        return out
    }

    // ------------------------------------------------------------------------------------------------ baking

    /**
     * A copy of [mesh] with the geometry modifiers of every part applied. Camo is not touched here (the .glb writers read it). When no part has a
     * geometry modifier the same mesh comes back. Throws IllegalArgumentException when the result would pass [MAX_BAKED_FACES].
     */
    fun bake(mesh: EditMesh): EditMesh {
        if (mesh.parts.none { p -> p.mods.any { it.isGeometry } }) return mesh
        val pos = FloatList(mesh.pos.size + 64)
        for (x in mesh.pos) pos.add(x)
        val out = ArrayList<MeshFace>()
        for (pi in mesh.parts.indices) {
            var faces: List<MeshFace> = mesh.faces.filter { if (pi == 0) (it.part == 0 || it.part !in mesh.parts.indices) else it.part == pi }
            for (mod in mesh.parts[pi].mods) {
                if (!mod.isGeometry) continue
                faces = when (mod.type) {
                    "mirror" -> faces + copyFaces(pos, faces, true) { x, y, z ->
                        val p = floatArrayOf(x, y, z)
                        p[mod.axis] = 2f * mod.at - p[mod.axis]
                        p
                    }
                    "array" -> {
                        require(faces.size.toLong() * mod.count + out.size <= MAX_BAKED_FACES) { "the modifiers would make more than $MAX_BAKED_FACES faces" }
                        val all = ArrayList<MeshFace>(faces)
                        for (c in 1 until mod.count) {
                            all += copyFaces(pos, faces, false) { x, y, z -> floatArrayOf(x + mod.offset[0] * c, y + mod.offset[1] * c, z + mod.offset[2] * c) }
                        }
                        all
                    }
                    "solidify" -> solidify(pos, faces, mod.thickness)
                    "decimate" -> MeshReduce.reduce(pos.a, pos.size / 3, faces, mod.ratio)
                    else -> {
                        var made = faces
                        for (level in 0 until mod.levels) {
                            val corners = made.sumOf { it.ids.size.toLong() }
                            require(corners + out.size <= MAX_BAKED_FACES) { "the modifiers would make more than $MAX_BAKED_FACES faces" }
                            made = if (mod.smooth) subdivideSmooth(pos, made) else subdivideFlat(pos, made)
                        }
                        made
                    }
                }
                require(faces.size + out.size <= MAX_BAKED_FACES) { "the modifiers would make more than $MAX_BAKED_FACES faces" }
            }
            out.addAll(faces)
        }
        // the result has no geometry modifier left, so baking it again (the .glb writers bake too) changes nothing; camo stays
        val parts = mesh.parts.map { p -> if (p.mods.any { it.isGeometry }) MeshPart(p.name, p.px, p.py, p.pz, p.parent, p.mods.filter { !it.isGeometry }) else p }
        return EditMesh(pos.toArray(), out, parts)
    }

    /** Copies of [faces] on new points (each old point is copied once). [flip] turns the faces round (for a mirror image). */
    private fun copyFaces(pos: FloatList, faces: List<MeshFace>, flip: Boolean, move: (Float, Float, Float) -> FloatArray): List<MeshFace> {
        val map = HashMap<Int, Int>()
        val out = ArrayList<MeshFace>(faces.size)
        for (f in faces) {
            val n = f.ids.size
            val ids = IntArray(n)
            for (k in 0 until n) {
                val v = f.ids[k]
                val known = map[v]
                if (known != null) {
                    ids[k] = known
                } else {
                    val p = move(pos.a[v * 3], pos.a[v * 3 + 1], pos.a[v * 3 + 2])
                    pos.add3(p[0], p[1], p[2])
                    val id = pos.size / 3 - 1
                    map[v] = id
                    ids[k] = id
                }
            }
            out += MeshFace(if (flip) ids.reversedArray() else ids, f.color, f.part)
        }
        return out
    }

    /** The normal of a face times twice its area (Newell), read from [pos]. */
    private fun normalOf(pos: FloatList, ids: IntArray): FloatArray {
        var nx = 0f
        var ny = 0f
        var nz = 0f
        val a = pos.a
        for (k in ids.indices) {
            val p = ids[k] * 3
            val q = ids[(k + 1) % ids.size] * 3
            nx += (a[p + 1] - a[q + 1]) * (a[p + 2] + a[q + 2])
            ny += (a[p + 2] - a[q + 2]) * (a[p] + a[q])
            nz += (a[p] - a[q]) * (a[p + 1] + a[q + 1])
        }
        return floatArrayOf(nx, ny, nz)
    }

    private fun directed(a: Int, b: Int): Long = a.toLong() * 4_000_000L + b.toLong()

    private fun solidify(pos: FloatList, faces: List<MeshFace>, t: Float): List<MeshFace> {
        // the way out at every point: the normals of its faces added up (a bigger face counts more)
        val sum = HashMap<Int, FloatArray>()
        for (f in faces) {
            val n = normalOf(pos, f.ids)
            for (v in f.ids) {
                val s = sum.getOrPut(v) { FloatArray(3) }
                s[0] += n[0]; s[1] += n[1]; s[2] += n[2]
            }
        }
        // how much the faces lean away from that way: the skin has to go deeper at a corner to be t thick on every face
        val dotSum = HashMap<Int, FloatArray>()
        for (f in faces) {
            val n = normalOf(pos, f.ids)
            val len = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
            if (len < 1e-12f) continue
            for (v in f.ids) {
                val s = sum.getValue(v)
                val sl = sqrt(s[0] * s[0] + s[1] * s[1] + s[2] * s[2])
                if (sl < 1e-12f) continue
                val d = (s[0] * n[0] + s[1] * n[1] + s[2] * n[2]) / (sl * len)
                val acc = dotSum.getOrPut(v) { FloatArray(2) }
                acc[0] += d; acc[1] += 1f
            }
        }
        val inner = HashMap<Int, Int>()
        fun innerOf(v: Int): Int {
            val known = inner[v]
            if (known != null) return known
            val s = sum.getValue(v)
            val sl = sqrt(s[0] * s[0] + s[1] * s[1] + s[2] * s[2])
            val acc = dotSum[v]
            val lean = if (acc == null || acc[1] < 1f) 1f else max(0.3f, acc[0] / acc[1])
            val k = if (sl < 1e-12f) 0f else t / (sl * lean)
            val x = pos.a[v * 3] - s[0] * k
            val y = pos.a[v * 3 + 1] - s[1] * k
            val z = pos.a[v * 3 + 2] - s[2] * k
            pos.add3(x, y, z)
            val id = pos.size / 3 - 1
            inner[v] = id
            return id
        }
        val out = ArrayList<MeshFace>(faces)
        val edges = HashSet<Long>()
        for (f in faces) for (k in f.ids.indices) edges.add(directed(f.ids[k], f.ids[(k + 1) % f.ids.size]))
        for (f in faces) {
            val n = f.ids.size
            out += MeshFace(IntArray(n) { innerOf(f.ids[n - 1 - it]) }, f.color, f.part)
        }
        // a wall along every edge that has no face on the other side
        for (f in faces) {
            val n = f.ids.size
            for (k in 0 until n) {
                val a = f.ids[k]
                val b = f.ids[(k + 1) % n]
                if (directed(b, a) in edges) continue
                out += MeshFace(intArrayOf(a, innerOf(a), innerOf(b), b), f.color, f.part)
            }
        }
        return out
    }

    private fun subdivideFlat(pos: FloatList, faces: List<MeshFace>): List<MeshFace> {
        val mid = HashMap<Long, Int>()
        fun midOf(a: Int, b: Int): Int {
            val key = MeshPoints.edgeKey(a, b)
            val known = mid[key]
            if (known != null) return known
            pos.add3((pos.a[a * 3] + pos.a[b * 3]) / 2f, (pos.a[a * 3 + 1] + pos.a[b * 3 + 1]) / 2f, (pos.a[a * 3 + 2] + pos.a[b * 3 + 2]) / 2f)
            val id = pos.size / 3 - 1
            mid[key] = id
            return id
        }
        val out = ArrayList<MeshFace>()
        for (f in faces) {
            val ids = f.ids
            val n = ids.size
            var cx = 0f
            var cy = 0f
            var cz = 0f
            for (v in ids) { cx += pos.a[v * 3]; cy += pos.a[v * 3 + 1]; cz += pos.a[v * 3 + 2] }
            pos.add3(cx / n, cy / n, cz / n)
            val c = pos.size / 3 - 1
            for (k in 0 until n) {
                val prev = ids[(k + n - 1) % n]
                val cur = ids[k]
                val next = ids[(k + 1) % n]
                out += MeshFace(intArrayOf(cur, midOf(cur, next), c, midOf(prev, cur)), f.color, f.part)
            }
        }
        return out
    }

    /** One level of Catmull-Clark: the points move toward the middle of their faces, so a box becomes a rounded block. */
    private fun subdivideSmooth(pos: FloatList, faces: List<MeshFace>): List<MeshFace> {
        val facePoint = IntArray(faces.size)
        for ((i, f) in faces.withIndex()) {
            var cx = 0f
            var cy = 0f
            var cz = 0f
            for (v in f.ids) { cx += pos.a[v * 3]; cy += pos.a[v * 3 + 1]; cz += pos.a[v * 3 + 2] }
            val n = f.ids.size
            pos.add3(cx / n, cy / n, cz / n)
            facePoint[i] = pos.size / 3 - 1
        }
        val edgeFaces = HashMap<Long, ArrayList<Int>>()
        for ((i, f) in faces.withIndex()) for (k in f.ids.indices) {
            edgeFaces.getOrPut(MeshPoints.edgeKey(f.ids[k], f.ids[(k + 1) % f.ids.size])) { ArrayList(2) }.add(i)
        }
        // the new point on every edge: the middle of the edge and of the two face points next to it (only the middle at an open border)
        val edgePoint = HashMap<Long, Int>()
        for ((key, fl) in edgeFaces) {
            val a = MeshPoints.edgeA(key)
            val b = MeshPoints.edgeB(key)
            var x = pos.a[a * 3] + pos.a[b * 3]
            var y = pos.a[a * 3 + 1] + pos.a[b * 3 + 1]
            var z = pos.a[a * 3 + 2] + pos.a[b * 3 + 2]
            var div = 2f
            if (fl.size == 2) {
                for (fi in fl) { val q = facePoint[fi] * 3; x += pos.a[q]; y += pos.a[q + 1]; z += pos.a[q + 2] }
                div = 4f
            }
            pos.add3(x / div, y / div, z / div)
            edgePoint[key] = pos.size / 3 - 1
        }
        val facesAt = HashMap<Int, ArrayList<Int>>()
        for ((i, f) in faces.withIndex()) for (v in f.ids) facesAt.getOrPut(v) { ArrayList() }.add(i)
        val edgesAt = HashMap<Int, ArrayList<Long>>()
        for (key in edgeFaces.keys) {
            edgesAt.getOrPut(MeshPoints.edgeA(key)) { ArrayList() }.add(key)
            edgesAt.getOrPut(MeshPoints.edgeB(key)) { ArrayList() }.add(key)
        }
        // the old points move too: a new point is made for each, so the old positions stay for the others to read
        val moved = HashMap<Int, Int>()
        fun movedOf(v: Int): Int {
            val known = moved[v]
            if (known != null) return known
            val vx = pos.a[v * 3]
            val vy = pos.a[v * 3 + 1]
            val vz = pos.a[v * 3 + 2]
            val es = edgesAt[v].orEmpty()
            val fs = facesAt[v].orEmpty()
            val border = es.filter { (edgeFaces[it]?.size ?: 0) < 2 }
            var nx = vx
            var ny = vy
            var nz = vz
            if (border.isNotEmpty()) {
                if (border.size == 2) {
                    var sx = 0f
                    var sy = 0f
                    var sz = 0f
                    for (key in border) {
                        val o = if (MeshPoints.edgeA(key) == v) MeshPoints.edgeB(key) else MeshPoints.edgeA(key)
                        sx += pos.a[o * 3]; sy += pos.a[o * 3 + 1]; sz += pos.a[o * 3 + 2]
                    }
                    nx = (6f * vx + sx) / 8f; ny = (6f * vy + sy) / 8f; nz = (6f * vz + sz) / 8f
                }
            } else if (es.size >= 3 && fs.isNotEmpty()) {
                val n = es.size.toFloat()
                var fx = 0f
                var fy = 0f
                var fz = 0f
                for (fi in fs) { val q = facePoint[fi] * 3; fx += pos.a[q]; fy += pos.a[q + 1]; fz += pos.a[q + 2] }
                fx /= fs.size; fy /= fs.size; fz /= fs.size
                var rx = 0f
                var ry = 0f
                var rz = 0f
                for (key in es) {
                    val o = if (MeshPoints.edgeA(key) == v) MeshPoints.edgeB(key) else MeshPoints.edgeA(key)
                    rx += (vx + pos.a[o * 3]) / 2f; ry += (vy + pos.a[o * 3 + 1]) / 2f; rz += (vz + pos.a[o * 3 + 2]) / 2f
                }
                rx /= n; ry /= n; rz /= n
                nx = (fx + 2f * rx + (n - 3f) * vx) / n
                ny = (fy + 2f * ry + (n - 3f) * vy) / n
                nz = (fz + 2f * rz + (n - 3f) * vz) / n
            }
            pos.add3(nx, ny, nz)
            val id = pos.size / 3 - 1
            moved[v] = id
            return id
        }
        val out = ArrayList<MeshFace>()
        for ((i, f) in faces.withIndex()) {
            val ids = f.ids
            val n = ids.size
            for (k in 0 until n) {
                val prev = ids[(k + n - 1) % n]
                val cur = ids[k]
                val next = ids[(k + 1) % n]
                out += MeshFace(
                    intArrayOf(movedOf(cur), edgePoint.getValue(MeshPoints.edgeKey(cur, next)), facePoint[i], edgePoint.getValue(MeshPoints.edgeKey(prev, cur))),
                    f.color, f.part
                )
            }
        }
        return out
    }

    /** What [MeshInfo] says about the modifiers of a mesh: one text for the parts that have some, or null. */
    fun describe(mesh: EditMesh): String? {
        val parts = mesh.parts.filter { it.mods.isNotEmpty() }
        if (parts.isEmpty()) return null
        return parts.joinToString("; ") { p -> p.name + ": " + p.mods.joinToString(", ") { it.label() } }
    }
}

/** The camouflage picture and the UV coordinates that go with it. */
internal object MeshCamo {
    /** The key of a camo group in the colour map of a .glb writer: above every colour (0xRRGGBB). */
    const val KEY = 0x1000000

    /** 12.2.0 beta 39: the key of a group of faces that show the painted picture (MeshTex): this plus the number of the picture. Above every camo key. */
    const val PAINT_KEY = 0x2000000

    /** The picture is this many pixels on a side; it repeats, so its edges join. */
    const val PICTURE = 64

    /** The pictures of one .glb: one for each different set of colours and seed. */
    class Pack {
        val pngs = ArrayList<ByteArray>()
        private val ids = HashMap<String, Int>()

        /** The number of the picture of [m]; it is made the first time. */
        fun idOf(m: MeshMod): Int = ids.getOrPut(m.colors.joinToString(",") + "|" + m.seed) {
            pngs.add(MeshCamo.png(m))
            pngs.size - 1
        }

        /** Adds a finished PNG (the painted picture) and gives its number. */
        fun addPng(bytes: ByteArray): Int {
            pngs.add(bytes)
            return pngs.size - 1
        }

        /** The bytes the pictures take in the buffer of the .glb (each one padded to a multiple of four). */
        fun bytes(): Int = pngs.sumOf { (it.size + 3) and 3.inv() }
    }

    /**
     * Writes the pictures into [bin] (padded to four bytes each) and adds a view for each to [views]. Returns the "images", "textures" and
     * "samplers" entries for the root of the .glb (empty when there is no picture).
     */
    fun writeImages(pack: Pack, bin: ByteBuffer, views: MutableList<Any?>): Map<String, Any?> {
        if (pack.pngs.isEmpty()) return emptyMap()
        val images = ArrayList<Any?>()
        val textures = ArrayList<Any?>()
        for ((i, png) in pack.pngs.withIndex()) {
            val offset = bin.position()
            bin.put(png)
            while (bin.position() % 4 != 0) bin.put(0.toByte())
            val v = views.size
            views += linkedMapOf<String, Any?>("buffer" to 0, "byteOffset" to offset, "byteLength" to png.size)
            images += linkedMapOf<String, Any?>("bufferView" to v, "mimeType" to "image/png")
            textures += linkedMapOf<String, Any?>("sampler" to 0, "source" to i)
        }
        return linkedMapOf<String, Any?>(
            "images" to images,
            "textures" to textures,
            "samplers" to listOf(linkedMapOf<String, Any?>("magFilter" to 9729, "minFilter" to 9987, "wrapS" to 10497, "wrapT" to 10497))
        )
    }

    /** The material of a camo group: the picture, with the colour factor left white. */
    fun material(id: Int, label: String = "camo"): Any = linkedMapOf<String, Any?>(
        "name" to "$label$id",
        "pbrMetallicRoughness" to linkedMapOf<String, Any?>(
            "baseColorTexture" to linkedMapOf<String, Any?>("index" to id),
            "baseColorFactor" to listOf(1, 1, 1, 1),
            "metallicFactor" to 0, "roughnessFactor" to 1
        )
    )

    /**
     * Adds the UV of the point (x, y, z) of a face with the normal (nx, ny, nz) to [list]: the point is projected along the axis the face looks
     * along most (top and bottom use x and z, the sides x or z and y), and one tile of the picture is [size] units. The point is in model
     * coordinates, not relative to the pivot, so the pattern runs on from one part to the next.
     */
    fun addUv(list: FloatList, x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, size: Float) {
        val ax = abs(nx)
        val ay = abs(ny)
        val az = abs(nz)
        val u: Float
        val v: Float
        if (ay >= ax && ay >= az) { u = x; v = z } else if (ax >= az) { u = z; v = y } else { u = x; v = y }
        list.add(u / size)
        list.add(v / size)
    }

    private fun intBytes(v: Int): ByteArray = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

    /** A smooth, repeating noise value from 0 to 1 at (x, y) (each 0 to 1) on a grid of [cells] by [cells] random numbers. */
    private fun noise(g: FloatArray, cells: Int, x: Float, y: Float): Float {
        val fx = x * cells
        val fy = y * cells
        val x0 = floor(fx).toInt()
        val y0 = floor(fy).toInt()
        var tx = fx - x0
        var ty = fy - y0
        tx = tx * tx * (3f - 2f * tx)
        ty = ty * ty * (3f - 2f * ty)
        val xa = Math.floorMod(x0, cells)
        val xb = Math.floorMod(x0 + 1, cells)
        val ya = Math.floorMod(y0, cells)
        val yb = Math.floorMod(y0 + 1, cells)
        val a = g[ya * cells + xa]
        val b = g[ya * cells + xb]
        val c = g[yb * cells + xa]
        val d = g[yb * cells + xb]
        val top = a + (b - a) * tx
        val bottom = c + (d - c) * tx
        return top + (bottom - top) * ty
    }

    /** The camouflage picture of [m] as a PNG: blobs of its colours, the same for the same colours and seed. */
    fun png(m: MeshMod): ByteArray {
        val n = PICTURE
        val rnd = java.util.Random(m.seed.toLong() * 7919L + m.colors.size)
        val coarse = FloatArray(16) { rnd.nextFloat() }
        val fine = FloatArray(64) { rnd.nextFloat() }
        val raw = ByteArray(n * (n * 3 + 1))
        var at = 0
        for (y in 0 until n) {
            raw[at++] = 0
            for (x in 0 until n) {
                val fx = x / n.toFloat()
                val fy = y / n.toFloat()
                val v = (noise(coarse, 4, fx, fy) * 0.65f + noise(fine, 8, fx, fy) * 0.35f).coerceIn(0f, 0.999f)
                val c = m.colors[(v * m.colors.size).toInt().coerceIn(0, m.colors.size - 1)]
                raw[at++] = (c shr 16).toByte()
                raw[at++] = (c shr 8).toByte()
                raw[at++] = c.toByte()
            }
        }
        val zipped = ByteArrayOutputStream()
        val d = Deflater(Deflater.BEST_COMPRESSION)
        d.setInput(raw)
        d.finish()
        val buf = ByteArray(4096)
        while (!d.finished()) {
            val k = d.deflate(buf)
            zipped.write(buf, 0, k)
        }
        d.end()
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        fun chunk(type: String, data: ByteArray) {
            out.write(intBytes(data.size))
            val tb = type.toByteArray(Charsets.US_ASCII)
            out.write(tb)
            out.write(data)
            val crc = CRC32()
            crc.update(tb)
            crc.update(data)
            out.write(intBytes(crc.value.toInt()))
        }
        chunk("IHDR", intBytes(n) + intBytes(n) + byteArrayOf(8, 2, 0, 0, 0))
        chunk("IDAT", zipped.toByteArray())
        chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }
}
