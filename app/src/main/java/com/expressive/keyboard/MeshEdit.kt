package com.expressive.keyboard

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.max
import kotlin.math.sqrt

/*
 * 12.2.0 beta 16, PocketLight Model editor: the mesh the editor works on, what it can do to the faces you picked, how it is saved.
 *
 *  - [EditMesh]: points and faces. A face is a list of point numbers, counter-clockwise seen from outside, and one colour. Points are shared
 *    between faces, so moving a face stretches the faces that touch it (a box gets taller when you pull its top).
 *  - [MeshPrims]: box, cylinder, wedge and plane, each 1 unit big and centred on the origin.
 *  - [MeshOps]: add a shape, move, scale, extrude, delete, colour, and "piece" (all faces joined to the picked ones). Every operation takes a
 *    [MeshState] (mesh and the picked faces) and gives a new one; nothing is changed in place, so [MeshHistory] can keep the old ones for undo.
 *  - [MeshJson]: the editable copy of a mesh, `models/<name>.mesh.json`.
 *  - [MeshGlb]: the .glb the game loads, `models/<name>.glb`: one mesh with one primitive and one material for each colour.
 *  - [MeshInfo]: the plain English report that the editor and the MCP tool mesh_info show.
 *
 * No Android classes here, so it can run on a plain JVM.
 */

/** One face: the point numbers (counter-clockwise seen from outside) and the colour as 0xRRGGBB. */
internal class MeshFace(val ids: IntArray, val color: Int)

internal class EditMesh(
    /** x, y, z of every point */
    val pos: FloatArray,
    val faces: List<MeshFace>
) {
    val vertexCount: Int get() = pos.size / 3

    /** Triangles that the face list makes when every face is cut into a fan. */
    val triangleCount: Int get() = faces.sumOf { max(0, it.ids.size - 2) }

    fun isEmpty(): Boolean = faces.isEmpty()

    /** minX, minY, minZ, maxX, maxY, maxZ of the points the faces use (all zero for an empty mesh). */
    fun bounds(): FloatArray {
        val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (f in faces) for (v in f.ids) for (a in 0 until 3) {
            val x = pos[v * 3 + a]
            if (x < b[a]) b[a] = x
            if (x > b[3 + a]) b[3 + a] = x
        }
        return if (b[0] > b[3]) FloatArray(6) else b
    }

    /**
     * The normal of face [i] times twice its area (Newell's rule, which also works for a face that is not quite flat).
     * Its length is 0 for a face with no area.
     */
    fun normalVector(i: Int): FloatArray {
        val ids = faces[i].ids
        var nx = 0f
        var ny = 0f
        var nz = 0f
        for (k in ids.indices) {
            val a = ids[k] * 3
            val b = ids[(k + 1) % ids.size] * 3
            nx += (pos[a + 1] - pos[b + 1]) * (pos[a + 2] + pos[b + 2])
            ny += (pos[a + 2] - pos[b + 2]) * (pos[a] + pos[b])
            nz += (pos[a] - pos[b]) * (pos[a + 1] + pos[b + 1])
        }
        return floatArrayOf(nx, ny, nz)
    }

    /** The unit normal of face [i]; straight up for a face with no area. */
    fun normal(i: Int): FloatArray {
        val n = normalVector(i)
        val len = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
        return if (len < 1e-9f) floatArrayOf(0f, 1f, 0f) else floatArrayOf(n[0] / len, n[1] / len, n[2] / len)
    }

    /** The area of face [i]. */
    fun area(i: Int): Float {
        val n = normalVector(i)
        return sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]) / 2f
    }

    companion object {
        val EMPTY = EditMesh(FloatArray(0), emptyList())
        const val MAX_VERTICES = 20_000
        const val MAX_FACES = 10_000
    }
}

/** The mesh and the faces that are picked (their numbers in [EditMesh.faces]). */
internal class MeshState(val mesh: EditMesh, val sel: Set<Int>) {
    companion object {
        val EMPTY = MeshState(EditMesh.EMPTY, emptySet())
    }
}

/** The shapes that can be added. */
internal object MeshPrims {
    val KINDS = listOf("box", "cylinder", "wedge", "plane")

    /** Sides of the cylinder: few, because this is for low poly models. */
    const val CYLINDER_SIDES = 8

    fun build(kind: String, color: Int): EditMesh {
        val h = 0.5f
        val pos: FloatArray
        val ids: List<IntArray>
        when (kind) {
            "box" -> {
                pos = floatArrayOf(
                    -h, -h, -h, h, -h, -h, h, h, -h, -h, h, -h,
                    -h, -h, h, h, -h, h, h, h, h, -h, h, h
                )
                ids = listOf(
                    intArrayOf(4, 5, 6, 7), intArrayOf(1, 0, 3, 2), intArrayOf(5, 1, 2, 6),
                    intArrayOf(0, 4, 7, 3), intArrayOf(7, 6, 2, 3), intArrayOf(0, 1, 5, 4)
                )
            }
            "cylinder" -> {
                val n = CYLINDER_SIDES
                val p = FloatArray(n * 2 * 3)
                for (i in 0 until n) {
                    val a = (2.0 * Math.PI * i / n)
                    val x = (Math.cos(a) * h).toFloat()
                    val z = (Math.sin(a) * h).toFloat()
                    // ring i of the bottom is point i, ring i of the top is point n + i
                    p[i * 3] = x; p[i * 3 + 1] = -h; p[i * 3 + 2] = z
                    p[(n + i) * 3] = x; p[(n + i) * 3 + 1] = h; p[(n + i) * 3 + 2] = z
                }
                pos = p
                val f = ArrayList<IntArray>()
                for (i in 0 until n) {
                    val j = (i + 1) % n
                    f += intArrayOf(j, i, n + i, n + j)
                }
                f += IntArray(n) { n + (n - 1 - it) }
                f += IntArray(n) { it }
                ids = f
            }
            "wedge" -> {
                // the tall edge is at the back (z = -0.5); the slope falls to nothing at the front
                pos = floatArrayOf(
                    -h, -h, h, h, -h, h, h, -h, -h, -h, -h, -h,
                    h, h, -h, -h, h, -h
                )
                ids = listOf(
                    intArrayOf(0, 3, 2, 1), intArrayOf(2, 3, 5, 4), intArrayOf(0, 1, 4, 5),
                    intArrayOf(1, 2, 4), intArrayOf(0, 5, 3)
                )
            }
            "plane" -> {
                pos = floatArrayOf(-h, 0f, h, h, 0f, h, h, 0f, -h, -h, 0f, -h)
                ids = listOf(intArrayOf(0, 1, 2, 3))
            }
            else -> throw IllegalArgumentException("no shape \"$kind\" (box, cylinder, wedge or plane)")
        }
        return EditMesh(pos, ids.map { MeshFace(it, color) })
    }
}

internal object MeshOps {
    private fun key(a: Int, b: Int): Long = a.toLong() * 4_000_000L + b.toLong()

    private fun undirected(a: Int, b: Int): Long = if (a < b) key(a, b) else key(b, a)

    private fun validSel(st: MeshState): List<Int> = st.sel.filter { it in st.mesh.faces.indices }.sorted()

    /** The point numbers that the faces in [faces] use. */
    private fun usedBy(m: EditMesh, faces: Collection<Int>): LinkedHashSet<Int> {
        val used = LinkedHashSet<Int>()
        for (f in faces) for (v in m.faces[f].ids) used.add(v)
        return used
    }

    /** A new shape joins the mesh and is picked, so it can be moved at once. It sits on the origin. */
    fun add(st: MeshState, shape: EditMesh): MeshState {
        val m = st.mesh
        require(m.vertexCount + shape.vertexCount <= EditMesh.MAX_VERTICES && m.faces.size + shape.faces.size <= EditMesh.MAX_FACES) { "the mesh would be too big" }
        val base = m.vertexCount
        val pos = m.pos + shape.pos
        val faces = m.faces + shape.faces.map { f -> MeshFace(IntArray(f.ids.size) { f.ids[it] + base }, f.color) }
        return MeshState(EditMesh(pos, faces), (m.faces.size until faces.size).toSet())
    }

    fun selectAll(st: MeshState): MeshState = MeshState(st.mesh, st.mesh.faces.indices.toSet())

    fun selectNone(st: MeshState): MeshState = MeshState(st.mesh, emptySet())

    /** Every face that is joined to a picked face through a shared point, again and again (a whole shape). */
    fun piece(st: MeshState): MeshState {
        val m = st.mesh
        val start = validSel(st)
        if (start.isEmpty()) return st
        val facesOf = HashMap<Int, MutableList<Int>>()
        for (i in m.faces.indices) for (v in m.faces[i].ids) facesOf.getOrPut(v) { ArrayList() }.add(i)
        val seen = HashSet<Int>(start)
        val todo = ArrayDeque<Int>(start)
        while (todo.isNotEmpty()) {
            val f = todo.removeFirst()
            for (v in m.faces[f].ids) for (g in facesOf[v].orEmpty()) if (seen.add(g)) todo.addLast(g)
        }
        return MeshState(m, seen)
    }

    /** The picked faces move by (dx, dy, dz). Their points move, so the faces that share them stretch. */
    fun move(st: MeshState, dx: Float, dy: Float, dz: Float): MeshState {
        val sel = validSel(st)
        if (sel.isEmpty()) return st
        val m = st.mesh
        val pos = m.pos.copyOf()
        for (v in usedBy(m, sel)) { pos[v * 3] += dx; pos[v * 3 + 1] += dy; pos[v * 3 + 2] += dz }
        return MeshState(EditMesh(pos, m.faces), st.sel)
    }

    /** The picked faces grow or shrink around their middle, by a factor for each direction (1 changes nothing). */
    fun scale(st: MeshState, sx: Float, sy: Float, sz: Float): MeshState {
        val sel = validSel(st)
        if (sel.isEmpty()) return st
        val m = st.mesh
        val used = usedBy(m, sel)
        var cx = 0f
        var cy = 0f
        var cz = 0f
        for (v in used) { cx += m.pos[v * 3]; cy += m.pos[v * 3 + 1]; cz += m.pos[v * 3 + 2] }
        cx /= used.size; cy /= used.size; cz /= used.size
        val pos = m.pos.copyOf()
        for (v in used) {
            pos[v * 3] = cx + (m.pos[v * 3] - cx) * sx
            pos[v * 3 + 1] = cy + (m.pos[v * 3 + 1] - cy) * sy
            pos[v * 3 + 2] = cz + (m.pos[v * 3 + 2] - cz) * sz
        }
        return MeshState(EditMesh(pos, m.faces), st.sel)
    }

    /** The colour of the picked faces. */
    fun paint(st: MeshState, color: Int): MeshState {
        val sel = validSel(st)
        if (sel.isEmpty()) return st
        val m = st.mesh
        val picked = sel.toHashSet()
        return MeshState(EditMesh(m.pos, m.faces.mapIndexed { i, f -> if (i in picked) MeshFace(f.ids, color) else f }), st.sel)
    }

    /** The picked faces go away, and so do the points that no face uses any more. */
    fun delete(st: MeshState): MeshState {
        val sel = validSel(st)
        if (sel.isEmpty()) return st
        val m = st.mesh
        val gone = sel.toHashSet()
        val kept = m.faces.filterIndexed { i, _ -> i !in gone }
        val used = java.util.TreeSet<Int>()
        for (f in kept) for (v in f.ids) used.add(v)
        val renumber = HashMap<Int, Int>()
        val pos = FloatArray(used.size * 3)
        var n = 0
        for (v in used) {
            renumber[v] = n
            pos[n * 3] = m.pos[v * 3]; pos[n * 3 + 1] = m.pos[v * 3 + 1]; pos[n * 3 + 2] = m.pos[v * 3 + 2]
            n++
        }
        val faces = kept.map { f -> MeshFace(IntArray(f.ids.size) { renumber.getValue(f.ids[it]) }, f.color) }
        return MeshState(EditMesh(pos, faces), emptySet())
    }

    /**
     * The picked faces are copied and the copy moves [dist] along their normal (the sum of the normals, weighted by area), outwards for a
     * positive [dist] and inwards for a negative one. The edge around the picked faces gets new faces that join the old and the new place, in
     * the colour of the face they belong to. The copy is picked afterwards, so it can be moved, scaled or extruded again.
     *
     * The picked faces themselves stay only when they were a free sheet (none of their edge is shared with a face that is not picked, like a
     * plane): they then turn over and become the bottom, so a plane becomes a closed box. Otherwise they were inside the shape and go away.
     */
    fun extrude(st: MeshState, dist: Float): MeshState {
        val sel = validSel(st)
        if (sel.isEmpty()) return st
        val m = st.mesh
        val used = usedBy(m, sel)
        require(m.vertexCount + used.size <= EditMesh.MAX_VERTICES && m.faces.size + sel.size * 2 + used.size <= EditMesh.MAX_FACES) { "the mesh would be too big" }

        var nx = 0f
        var ny = 0f
        var nz = 0f
        for (f in sel) { val n = m.normalVector(f); nx += n[0]; ny += n[1]; nz += n[2] }
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        if (len < 1e-9f) { nx = 0f; ny = 1f; nz = 0f } else { nx /= len; ny /= len; nz /= len }
        val dx = nx * dist
        val dy = ny * dist
        val dz = nz * dist

        val pos = m.pos.copyOf(m.pos.size + used.size * 3)
        val copy = HashMap<Int, Int>()
        var at = m.vertexCount
        for (v in used) {
            copy[v] = at
            pos[at * 3] = m.pos[v * 3] + dx; pos[at * 3 + 1] = m.pos[v * 3 + 1] + dy; pos[at * 3 + 2] = m.pos[v * 3 + 2] + dz
            at++
        }

        val picked = sel.toHashSet()
        val directed = HashSet<Long>()
        for (f in sel) { val ids = m.faces[f].ids; for (k in ids.indices) directed.add(key(ids[k], ids[(k + 1) % ids.size])) }
        val others = HashSet<Long>()
        for (i in m.faces.indices) if (i !in picked) { val ids = m.faces[i].ids; for (k in ids.indices) others.add(undirected(ids[k], ids[(k + 1) % ids.size])) }

        val sides = ArrayList<MeshFace>()
        var attached = false
        for (f in sel) {
            val face = m.faces[f]
            val ids = face.ids
            for (k in ids.indices) {
                val a = ids[k]
                val b = ids[(k + 1) % ids.size]
                if (key(b, a) in directed) continue // an edge between two picked faces is inside the picked part
                if (undirected(a, b) in others) attached = true
                sides += MeshFace(intArrayOf(a, b, copy.getValue(b), copy.getValue(a)), face.color)
            }
        }

        val faces = ArrayList<MeshFace>()
        for (i in m.faces.indices) if (i !in picked) faces += m.faces[i]
        if (!attached) for (f in sel) faces += MeshFace(m.faces[f].ids.reversedArray(), m.faces[f].color)
        faces += sides
        val firstCap = faces.size
        for (f in sel) { val face = m.faces[f]; faces += MeshFace(IntArray(face.ids.size) { copy.getValue(face.ids[it]) }, face.color) }
        return MeshState(EditMesh(pos, faces), (firstCap until faces.size).toSet())
    }
}

/** The older states of the mesh, for Undo and Redo. */
internal class MeshHistory(private val limit: Int = 60) {
    private val undoList = ArrayList<MeshState>()
    private val redoList = ArrayList<MeshState>()

    val canUndo: Boolean get() = undoList.isNotEmpty()
    val canRedo: Boolean get() = redoList.isNotEmpty()

    /** [before] is the state that is about to change. A new change ends the redo line. */
    fun push(before: MeshState) {
        undoList += before
        if (undoList.size > limit) undoList.removeAt(0)
        redoList.clear()
    }

    /** The state to go back to, or null. [now] goes onto the redo line. */
    fun undo(now: MeshState): MeshState? {
        if (undoList.isEmpty()) return null
        redoList += now
        return undoList.removeAt(undoList.lastIndex)
    }

    fun redo(now: MeshState): MeshState? {
        if (redoList.isEmpty()) return null
        undoList += now
        return redoList.removeAt(redoList.lastIndex)
    }

    fun clear() { undoList.clear(); redoList.clear() }
}

/** `models/<name>.mesh.json`, the copy of a mesh that the editor opens again. */
internal object MeshJson {
    const val FORMAT = "kb-mesh"
    const val SUFFIX = ".mesh.json"

    fun colorText(c: Int): String = String.format(Locale.US, "#%06x", c and 0xFFFFFF)

    fun parseColor(s: String): Int? {
        val t = s.trim().removePrefix("#")
        if (t.length != 6) return null
        return t.toIntOrNull(16)
    }

    private fun round4(v: Float): Double = Math.round(v * 10000.0) / 10000.0

    fun write(mesh: EditMesh, name: String): String {
        val m = LinkedHashMap<String, Any?>()
        m["format"] = FORMAT
        m["version"] = 1
        m["name"] = name
        m["vertices"] = List(mesh.vertexCount) { listOf(round4(mesh.pos[it * 3]), round4(mesh.pos[it * 3 + 1]), round4(mesh.pos[it * 3 + 2])) }
        m["faces"] = mesh.faces.map { f -> linkedMapOf<String, Any?>("v" to f.ids.toList(), "c" to colorText(f.color)) }
        return JsonOut.write(m, 1) + "\n"
    }

    /** Reads the text of a `.mesh.json` file. A message in the exception says what is wrong. */
    fun read(text: String): EditMesh {
        val root = try { MiniJson.parse(text.removePrefix("\uFEFF")) } catch (e: Exception) { throw IllegalArgumentException("not valid JSON: ${e.message}") }
        require(root is Map<*, *>) { "a mesh file is a JSON object" }
        require(root["format"] == FORMAT) { "the file is not a mesh file (format must be \"$FORMAT\")" }
        val verts = root["vertices"] as? List<*> ?: throw IllegalArgumentException("the file has no \"vertices\" list")
        val faces = root["faces"] as? List<*> ?: throw IllegalArgumentException("the file has no \"faces\" list")
        require(verts.size <= EditMesh.MAX_VERTICES) { "more than ${EditMesh.MAX_VERTICES} points" }
        require(faces.size <= EditMesh.MAX_FACES) { "more than ${EditMesh.MAX_FACES} faces" }
        val pos = FloatArray(verts.size * 3)
        for ((i, v) in verts.withIndex()) {
            val l = v as? List<*>
            require(l != null && l.size == 3 && l.all { it is Number }) { "point $i is not [x, y, z]" }
            for (a in 0 until 3) {
                val x = (l[a] as Number).toFloat()
                require(!x.isNaN() && !x.isInfinite()) { "point $i has a bad number" }
                pos[i * 3 + a] = x
            }
        }
        val out = ArrayList<MeshFace>()
        for ((i, f) in faces.withIndex()) {
            val o = f as? Map<*, *> ?: throw IllegalArgumentException("face $i is not an object")
            val ids = o["v"] as? List<*> ?: throw IllegalArgumentException("face $i has no \"v\" list")
            require(ids.size in 3..64) { "face $i needs 3 to 64 points" }
            val arr = IntArray(ids.size)
            for ((k, n) in ids.withIndex()) {
                val num = n as? Number ?: throw IllegalArgumentException("face $i has a point number that is not a number")
                val id = num.toInt()
                require(id in 0 until verts.size) { "face $i uses point $id, which does not exist" }
                arr[k] = id
            }
            val c = o["c"]
            val color = when (c) {
                is String -> parseColor(c) ?: throw IllegalArgumentException("face $i has a colour that is not like #aabbcc")
                is Number -> c.toInt() and 0xFFFFFF
                else -> 0xCCCCCC
            }
            out += MeshFace(arr, color)
        }
        return EditMesh(pos, out)
    }

    fun isMeshPath(path: String): Boolean = path.startsWith("models/") && path.endsWith(SUFFIX)

    /** `models/tank.mesh.json` makes `models/tank.glb`. */
    fun glbPath(meshPath: String): String = meshPath.removeSuffix(SUFFIX) + ".glb"

    /** A name for a file made of letters, digits, `_` and `-`; "mesh" when nothing is left. */
    fun safeStem(raw: String): String = raw.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').take(40).ifEmpty { "mesh" }
}

/** The .glb a game loads. One mesh, and for every colour in the mesh one primitive with its own material. */
internal object MeshGlb {
    private class Group(val color: Int) {
        val pos = FloatList()
        val nrm = FloatList()
        val idx = IntList()
        val count: Int get() = pos.size / 3
    }

    fun write(mesh: EditMesh, name: String): ByteArray {
        val groups = LinkedHashMap<Int, Group>()
        for (f in mesh.faces) {
            val ids = f.ids
            if (ids.size < 3) continue
            val g = groups.getOrPut(f.color) { Group(f.color) }
            for (k in 1 until ids.size - 1) {
                val a = ids[0] * 3
                val b = ids[k] * 3
                val c = ids[k + 1] * 3
                val ux = mesh.pos[b] - mesh.pos[a]; val uy = mesh.pos[b + 1] - mesh.pos[a + 1]; val uz = mesh.pos[b + 2] - mesh.pos[a + 2]
                val vx = mesh.pos[c] - mesh.pos[a]; val vy = mesh.pos[c + 1] - mesh.pos[a + 1]; val vz = mesh.pos[c + 2] - mesh.pos[a + 2]
                var nx = uy * vz - uz * vy
                var ny = uz * vx - ux * vz
                var nz = ux * vy - uy * vx
                val len = sqrt(nx * nx + ny * ny + nz * nz)
                if (len < 1e-12f) continue // a triangle with no area is left out
                nx /= len; ny /= len; nz /= len
                val first = g.count
                for (p in intArrayOf(a, b, c)) { g.pos.add3(mesh.pos[p], mesh.pos[p + 1], mesh.pos[p + 2]); g.nrm.add3(nx, ny, nz) }
                g.idx.add(first); g.idx.add(first + 1); g.idx.add(first + 2)
            }
        }
        val used = groups.values.filter { it.idx.size > 0 }
        require(used.isNotEmpty()) { "the mesh has no face with an area, so there is nothing to save" }

        var binSize = 0
        for (g in used) binSize += g.count * 12 * 2 + g.idx.size * 4
        val bin = ByteBuffer.allocate(binSize).order(ByteOrder.LITTLE_ENDIAN)

        val views = ArrayList<Any?>()
        val accessors = ArrayList<Any?>()
        val materials = ArrayList<Any?>()
        val prims = ArrayList<Any?>()
        for ((n, g) in used.withIndex()) {
            val posOffset = bin.position()
            val posArr = g.pos.toArray()
            for (x in posArr) bin.putFloat(x)
            val nrmOffset = bin.position()
            for (x in g.nrm.toArray()) bin.putFloat(x)
            val idxOffset = bin.position()
            val idxArr = g.idx.toArray()
            for (i in idxArr) bin.putInt(i)

            val mn = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
            val mx = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            for (i in 0 until g.count) for (a in 0 until 3) {
                val x = posArr[i * 3 + a]
                if (x < mn[a]) mn[a] = x
                if (x > mx[a]) mx[a] = x
            }
            val v0 = views.size
            views += linkedMapOf<String, Any?>("buffer" to 0, "byteOffset" to posOffset, "byteLength" to g.count * 12, "target" to 34962)
            views += linkedMapOf<String, Any?>("buffer" to 0, "byteOffset" to nrmOffset, "byteLength" to g.count * 12, "target" to 34962)
            views += linkedMapOf<String, Any?>("buffer" to 0, "byteOffset" to idxOffset, "byteLength" to idxArr.size * 4, "target" to 34963)
            val a0 = accessors.size
            accessors += linkedMapOf<String, Any?>("bufferView" to v0, "componentType" to 5126, "count" to g.count, "type" to "VEC3", "min" to mn.toList(), "max" to mx.toList())
            accessors += linkedMapOf<String, Any?>("bufferView" to v0 + 1, "componentType" to 5126, "count" to g.count, "type" to "VEC3")
            accessors += linkedMapOf<String, Any?>("bufferView" to v0 + 2, "componentType" to 5125, "count" to idxArr.size, "type" to "SCALAR")
            // the colour is written as it is typed in the editor, not turned into a linear colour: the engine reads baseColorFactor as it stands
            val r = (g.color shr 16 and 0xFF) / 255.0
            val gr = (g.color shr 8 and 0xFF) / 255.0
            val b = (g.color and 0xFF) / 255.0
            materials += linkedMapOf<String, Any?>(
                "name" to "c" + MeshJson.colorText(g.color).removePrefix("#"),
                "pbrMetallicRoughness" to linkedMapOf<String, Any?>(
                    "baseColorFactor" to listOf(Math.round(r * 10000) / 10000.0, Math.round(gr * 10000) / 10000.0, Math.round(b * 10000) / 10000.0, 1),
                    "metallicFactor" to 0, "roughnessFactor" to 1
                )
            )
            prims += linkedMapOf<String, Any?>("attributes" to linkedMapOf<String, Any?>("POSITION" to a0, "NORMAL" to a0 + 1), "indices" to a0 + 2, "material" to n, "mode" to 4)
        }

        val root = linkedMapOf<String, Any?>(
            "asset" to linkedMapOf<String, Any?>("version" to "2.0", "generator" to "PocketLight mesh editor"),
            "scene" to 0,
            "scenes" to listOf(linkedMapOf<String, Any?>("nodes" to listOf(0))),
            "nodes" to listOf(linkedMapOf<String, Any?>("name" to name, "mesh" to 0)),
            "meshes" to listOf(linkedMapOf<String, Any?>("name" to name, "primitives" to prims)),
            "materials" to materials,
            "accessors" to accessors,
            "bufferViews" to views,
            "buffers" to listOf(linkedMapOf<String, Any?>("byteLength" to binSize))
        )
        var json = JsonOut.write(root, 0).toByteArray(Charsets.UTF_8)
        val jsonPadded = (json.size + 3) and 3.inv()
        if (jsonPadded != json.size) { val p = json.copyOf(jsonPadded); for (i in json.size until jsonPadded) p[i] = 0x20; json = p }
        val total = 12 + 8 + jsonPadded + 8 + binSize
        val out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(0x46546C67); out.putInt(2); out.putInt(total)
        out.putInt(jsonPadded); out.putInt(0x4E4F534A); out.put(json)
        out.putInt(binSize); out.putInt(0x004E4942); out.put(bin.array(), 0, binSize)
        return out.array()
    }
}

/** What the editor and the MCP tool mesh_info say about a mesh. */
internal object MeshInfo {
    /** Faces with no area, which the .glb leaves out. */
    fun flatFaces(mesh: EditMesh): List<Int> = mesh.faces.indices.filter { mesh.area(it) < 1e-8f }

    fun lines(path: String, mesh: EditMesh, glbBytes: Int?): List<String> {
        val out = ArrayList<String>()
        out += "$path (editable mesh)"
        if (mesh.isEmpty()) { out += "It has no faces yet."; return out }
        val b = mesh.bounds()
        val colors = mesh.faces.map { it.color }.distinct()
        out += "${mesh.faces.size} faces, ${mesh.triangleCount} triangles, ${mesh.vertexCount} points, ${colors.size} colour${if (colors.size == 1) "" else "s"} (" + colors.take(8).joinToString(" ") { MeshJson.colorText(it) } + (if (colors.size > 8) " ..." else "") + ")"
        out += String.format(Locale.US, "Size: %.2f wide (x), %.2f high (y), %.2f deep (z) units", b[3] - b[0], b[4] - b[1], b[5] - b[2])
        out += if (glbBytes == null) "The .glb ${MeshJson.glbPath(path)} is not in the project yet: save the mesh in the editor." else "The .glb ${MeshJson.glbPath(path)} is in the project (${ModelReport.sizeText(glbBytes)})."
        val flat = flatFaces(mesh)
        if (flat.isNotEmpty()) out += "Warning: ${flat.size} face${if (flat.size == 1) " has" else "s have"} no area (numbers ${flat.take(8).joinToString(", ")}${if (flat.size > 8) ", ..." else ""}); the .glb leaves ${if (flat.size == 1) "it" else "them"} out."
        if (mesh.triangleCount > ModelInspector.TRIANGLES_BIG) out += "Warning: ${mesh.triangleCount} triangles is a lot for a Redmi 9C (rule of thumb, not a measurement). The Cost panel of the Scene tab shows the real cost."
        return out
    }
}

/** Where the eye of the editor is: it looks at (tx, ty, tz) from [dist] away. [yaw] turns it round the target, [pitch] lifts it. */
internal data class MeshCam(
    val yaw: Float = 0.6f,
    val pitch: Float = 0.45f,
    val dist: Float = 3.5f,
    val tx: Float = 0f,
    val ty: Float = 0f,
    val tz: Float = 0f
)

/** One look at the mesh through a [MeshCam], on a screen [w] by [h] pixels. */
internal class MeshView(cam: MeshCam, val w: Float, val h: Float) {
    private val cp = kotlin.math.cos(cam.pitch)
    private val sp = kotlin.math.sin(cam.pitch)
    private val sy = kotlin.math.sin(cam.yaw)
    private val cy = kotlin.math.cos(cam.yaw)
    private val ex = cam.tx + cam.dist * cp * sy
    private val ey = cam.ty + cam.dist * sp
    private val ez = cam.tz + cam.dist * cp * cy

    // forward looks at the target; right is forward x up(0, 1, 0), made 1 long; up is right x forward
    private val fx = -cp * sy
    private val fy = -sp
    private val fz = -cp * cy
    private val rx = -fz / cp
    private val rz = fx / cp
    private val ux = -rz * fy
    private val uy = rz * fx - rx * fz
    private val uz = rx * fy
    private val scale = 0.5f * kotlin.math.min(w, h) / 0.4663f // a field of view of 50 degrees

    /** Writes the screen x, the screen y and the depth into [out]; false when the point is behind the eye. */
    fun project(x: Float, y: Float, z: Float, out: FloatArray): Boolean {
        val dx = x - ex
        val dy = y - ey
        val dz = z - ez
        val depth = dx * fx + dy * fy + dz * fz
        if (depth < 0.05f) return false
        val xc = dx * rx + dz * rz
        val yc = dx * ux + dy * uy + dz * uz
        out[0] = w / 2f + xc / depth * scale
        out[1] = h / 2f - yc / depth * scale
        out[2] = depth
        return true
    }
}

/** A face as it is drawn: its corners on the screen, how far it is, and how much light it gets (0 to 1). */
internal class ProjFace(val index: Int, val xs: FloatArray, val ys: FloatArray, val depth: Float, val light: Float)

internal object MeshScene {
    private val LIGHT = floatArrayOf(0.36f, 0.78f, 0.51f)

    /** The faces that look at the eye, far ones first, so drawing them in this order puts the near ones on top. */
    fun visible(mesh: EditMesh, view: MeshView): List<ProjFace> {
        val out = ArrayList<ProjFace>()
        val tmp = FloatArray(3)
        for (i in mesh.faces.indices) {
            val ids = mesh.faces[i].ids
            if (ids.size < 3) continue
            val xs = FloatArray(ids.size)
            val ys = FloatArray(ids.size)
            var depth = 0f
            var seen = true
            for (k in ids.indices) {
                val p = ids[k] * 3
                if (!view.project(mesh.pos[p], mesh.pos[p + 1], mesh.pos[p + 2], tmp)) { seen = false; break }
                xs[k] = tmp[0]; ys[k] = tmp[1]; depth += tmp[2]
            }
            if (!seen) continue
            // the screen's y runs downwards, so a face that is counter-clockwise for the eye has a negative sum here
            var sum = 0f
            for (k in ids.indices) { val n = (k + 1) % ids.size; sum += xs[k] * ys[n] - xs[n] * ys[k] }
            if (sum >= -0.01f) continue
            val n = mesh.normal(i)
            val light = 0.38f + 0.62f * max(0f, n[0] * LIGHT[0] + n[1] * LIGHT[1] + n[2] * LIGHT[2])
            out += ProjFace(i, xs, ys, depth / ids.size, light)
        }
        out.sortByDescending { it.depth }
        return out
    }

    private fun contains(xs: FloatArray, ys: FloatArray, px: Float, py: Float): Boolean {
        var inside = false
        var j = xs.size - 1
        for (i in xs.indices) {
            if ((ys[i] > py) != (ys[j] > py) && px < (xs[j] - xs[i]) * (py - ys[i]) / (ys[j] - ys[i]) + xs[i]) inside = !inside
            j = i
        }
        return inside
    }

    /** The number of the nearest face under the screen point (px, py), or -1. */
    fun pick(mesh: EditMesh, view: MeshView, px: Float, py: Float): Int {
        val faces = visible(mesh, view)
        for (k in faces.indices.reversed()) if (contains(faces[k].xs, faces[k].ys, px, py)) return faces[k].index
        return -1
    }

    /** The middle of the picked faces (or of the whole mesh when none is picked) and the longest side of their box: x, y, z, size. */
    fun frame(mesh: EditMesh, sel: Set<Int>): FloatArray {
        val faces = sel.filter { it in mesh.faces.indices }.ifEmpty { mesh.faces.indices.toList() }
        if (faces.isEmpty()) return floatArrayOf(0f, 0f, 0f, 1f)
        val lo = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
        val hi = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (f in faces) for (v in mesh.faces[f].ids) for (a in 0 until 3) {
            val x = mesh.pos[v * 3 + a]
            if (x < lo[a]) lo[a] = x
            if (x > hi[a]) hi[a] = x
        }
        return floatArrayOf((lo[0] + hi[0]) / 2f, (lo[1] + hi[1]) / 2f, (lo[2] + hi[2]) / 2f, max(hi[0] - lo[0], max(hi[1] - lo[1], hi[2] - lo[2])))
    }
}
