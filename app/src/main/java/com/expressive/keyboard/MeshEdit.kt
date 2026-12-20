package com.expressive.keyboard

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * 12.2.0 beta 32 (first made in beta 16), PocketLight Model editor: the mesh the editor works on, what it can do to the faces you picked, how it is saved.
 *
 *  - [EditMesh]: points, faces and parts. A face is a list of point numbers, counter-clockwise seen from outside, one colour and the number of
 *    the part it belongs to. Points are shared between faces, so moving a face stretches the faces that touch it (a box gets taller when you
 *    pull its top). A [MeshPart] is a named group of faces with a pivot (the point it turns around later) and an optional parent part, so a
 *    turret can sit on a hull. Every mesh has at least one part, "body".
 *  - [MeshPrims]: box, cylinder, wedge and plane, each 1 unit big and centred on the origin.
 *  - [MeshOps]: add a shape, move, scale, rotate, mirror, array (copies in a row), extrude, delete, colour, "piece" (all faces joined to the picked ones)
 *    and the part tools (make a part, move faces into a part, pivot, parent). Every operation takes a
 *    [MeshState] (mesh and the picked faces) and gives a new one; nothing is changed in place, so [MeshHistory] can keep the old ones for undo.
 *  - [MeshJson]: the editable copy of a mesh, `models/<name>.mesh.json`.
 *  - [MeshGlb]: the .glb the game loads, `models/<name>.glb`: one mesh with one primitive and one material for each colour. A mesh with more
 *    than one part becomes one node for each part (the node moves to the part's pivot, the parent part is the parent node).
 *  - [MeshInfo]: the plain English report that the editor and the MCP tool mesh_info show.
 *
 * No Android classes here, so it can run on a plain JVM.
 */

/** One face: the point numbers (counter-clockwise seen from outside) and the colour as 0xRRGGBB. */
internal class MeshFace(val ids: IntArray, val color: Int, val part: Int = 0)

/** A named group of faces. The pivot is in model coordinates; [parent] is the number of another part, or -1 for none. */
internal class MeshPart(val name: String, val px: Float, val py: Float, val pz: Float, val parent: Int = -1, val mods: List<MeshMod> = emptyList())

internal class EditMesh(
    /** x, y, z of every point */
    val pos: FloatArray,
    val faces: List<MeshFace>,
    /** At least one part. Part 0 is where new shapes go unless another part is asked for. */
    val parts: List<MeshPart> = DEFAULT_PARTS
) {
    val vertexCount: Int get() = pos.size / 3

    /** The same parts and new points and faces. */
    fun with(pos: FloatArray, faces: List<MeshFace>): EditMesh = EditMesh(pos, faces, parts)

    /** The numbers of the faces that belong to [part]. */
    fun facesOf(part: Int): List<Int> = faces.indices.filter { faces[it].part == part }

    /** The part with this name (ignoring case), or -1. */
    fun partNumber(name: String): Int = parts.indexOfFirst { it.name.equals(name, ignoreCase = true) }

    /** True while the parts are what a new mesh has: one part called body, with its pivot on the origin. */
    fun hasDefaultParts(): Boolean = parts.size == 1 && parts[0].name == "body" && parts[0].px == 0f && parts[0].py == 0f && parts[0].pz == 0f && parts[0].parent == -1 && parts[0].mods.isEmpty()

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
        val DEFAULT_PARTS = listOf(MeshPart("body", 0f, 0f, 0f))
        val EMPTY = EditMesh(FloatArray(0), emptyList())
        const val MAX_VERTICES = 40_000
        const val MAX_FACES = 20_000
        const val MAX_PARTS = 64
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

    /** Sides of a cylinder unless more are asked for: few, because this is for low poly models. A cylinder of n sides is 4n - 4 triangles. */
    const val CYLINDER_SIDES = 8

    /** 12.2.0 beta 40: the most sides a cylinder can have. */
    const val MAX_SIDES = 64

    fun build(kind: String, color: Int, sides: Int = CYLINDER_SIDES): EditMesh {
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
                require(sides in 3..MAX_SIDES) { "a cylinder has 3 to $MAX_SIDES sides" }
                val n = sides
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

    /**
     * A shape of a given [size] (x, y, z), turned by [rotate] degrees (x, then y, then z) round its middle and put at [at]. The numbers of a
     * shape from [build] are for a shape 1 unit big, so a size of (2, 0.5, 1) gives a plank. [part] is the part its faces belong to.
     */
    fun place(kind: String, color: Int, size: FloatArray, rotate: FloatArray, at: FloatArray, part: Int = 0, sides: Int = CYLINDER_SIDES): EditMesh {
        require(size.size == 3 && size.all { it > 0f && it.isFinite() }) { "every size must be more than 0 (a negative size would turn the faces inside out; use mirror for a mirror image)" }
        val s = build(kind, color, sides)
        val pos = s.pos.copyOf()
        for (v in 0 until s.vertexCount) {
            val r = MeshMath.rotate(pos[v * 3] * size[0], pos[v * 3 + 1] * size[1], pos[v * 3 + 2] * size[2], rotate[0], rotate[1], rotate[2])
            pos[v * 3] = r[0] + at[0]; pos[v * 3 + 1] = r[1] + at[1]; pos[v * 3 + 2] = r[2] + at[2]
        }
        return EditMesh(pos, s.faces.map { MeshFace(it.ids, it.color, part) })
    }
}

internal object MeshMath {
    /** The point (x, y, z) turned round the x axis, then the y axis, then the z axis; angles in degrees. */
    fun rotate(x: Float, y: Float, z: Float, rxDeg: Float, ryDeg: Float, rzDeg: Float): FloatArray {
        var px = x.toDouble()
        var py = y.toDouble()
        var pz = z.toDouble()
        if (rxDeg != 0f) {
            val a = Math.toRadians(rxDeg.toDouble()); val c = Math.cos(a); val sn = Math.sin(a)
            val ny = py * c - pz * sn; val nz = py * sn + pz * c
            py = ny; pz = nz
        }
        if (ryDeg != 0f) {
            val a = Math.toRadians(ryDeg.toDouble()); val c = Math.cos(a); val sn = Math.sin(a)
            val nx = px * c + pz * sn; val nz = -px * sn + pz * c
            px = nx; pz = nz
        }
        if (rzDeg != 0f) {
            val a = Math.toRadians(rzDeg.toDouble()); val c = Math.cos(a); val sn = Math.sin(a)
            val nx = px * c - py * sn; val ny = px * sn + py * c
            px = nx; py = ny
        }
        return floatArrayOf(px.toFloat(), py.toFloat(), pz.toFloat())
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

    /** minX, minY, minZ, maxX, maxY, maxZ of the points in [used]. */
    private fun boxOf(m: EditMesh, used: Collection<Int>): FloatArray {
        val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (v in used) for (a in 0 until 3) {
            val x = m.pos[v * 3 + a]
            if (x < b[a]) b[a] = x
            if (x > b[3 + a]) b[3 + a] = x
        }
        return b
    }

    /** The box of the picked faces (minX, minY, minZ, maxX, maxY, maxZ), or null when none is picked. */
    fun selectionBox(st: MeshState): FloatArray? {
        val sel = validSel(st)
        return if (sel.isEmpty()) null else boxOf(st.mesh, usedBy(st.mesh, sel))
    }

    /**
     * The parts whose faces are all picked turn their pivot with the faces, so a part that is moved, scaled or turned as a whole keeps its
     * pivot in the same place on it. [f] says where a point goes.
     */
    private fun partsAfter(m: EditMesh, sel: Collection<Int>, f: (FloatArray) -> FloatArray): List<MeshPart> {
        val picked = sel.toHashSet()
        return m.parts.mapIndexed { i, p ->
            val own = m.facesOf(i)
            if (own.isEmpty() || !own.all { it in picked }) p else {
                val n = f(floatArrayOf(p.px, p.py, p.pz))
                MeshPart(p.name, n[0], n[1], n[2], p.parent, p.mods)
            }
        }
    }

    /** A new shape joins the mesh and is picked, so it can be moved at once. It sits on the origin. It belongs to [part]. */
    fun add(st: MeshState, shape: EditMesh, part: Int = 0): MeshState {
        val m = st.mesh
        require(part in m.parts.indices) { "there is no part number $part" }
        require(m.vertexCount + shape.vertexCount <= EditMesh.MAX_VERTICES && m.faces.size + shape.faces.size <= EditMesh.MAX_FACES) { "the mesh would be too big" }
        val base = m.vertexCount
        val pos = m.pos + shape.pos
        val faces = m.faces + shape.faces.map { f -> MeshFace(IntArray(f.ids.size) { f.ids[it] + base }, f.color, part) }
        return MeshState(m.with(pos, faces), (m.faces.size until faces.size).toSet())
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
        val parts = partsAfter(m, sel) { floatArrayOf(it[0] + dx, it[1] + dy, it[2] + dz) }
        return MeshState(EditMesh(pos, m.faces, parts), st.sel)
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
        val parts = partsAfter(m, sel) { floatArrayOf(cx + (it[0] - cx) * sx, cy + (it[1] - cy) * sy, cz + (it[2] - cz) * sz) }
        return MeshState(EditMesh(pos, m.faces, parts), st.sel)
    }

    /**
     * The picked faces turn by (rxDeg, ryDeg, rzDeg) degrees: round the x axis first, then y, then z, all through [about] (the middle of the box of
     * the picked faces when it is null). A box tilted 30 degrees round x becomes a sloped plate.
     */
    fun rotate(st: MeshState, rxDeg: Float, ryDeg: Float, rzDeg: Float, about: FloatArray? = null): MeshState {
        val sel = validSel(st)
        if (sel.isEmpty() || (rxDeg == 0f && ryDeg == 0f && rzDeg == 0f)) return st
        val m = st.mesh
        val used = usedBy(m, sel)
        val c = about ?: boxOf(m, used).let { floatArrayOf((it[0] + it[3]) / 2f, (it[1] + it[4]) / 2f, (it[2] + it[5]) / 2f) }
        fun turn(x: Float, y: Float, z: Float): FloatArray {
            val r = MeshMath.rotate(x - c[0], y - c[1], z - c[2], rxDeg, ryDeg, rzDeg)
            return floatArrayOf(c[0] + r[0], c[1] + r[1], c[2] + r[2])
        }
        val pos = m.pos.copyOf()
        for (v in used) {
            val n = turn(m.pos[v * 3], m.pos[v * 3 + 1], m.pos[v * 3 + 2])
            pos[v * 3] = n[0]; pos[v * 3 + 1] = n[1]; pos[v * 3 + 2] = n[2]
        }
        val parts = partsAfter(m, sel) { turn(it[0], it[1], it[2]) }
        return MeshState(EditMesh(pos, m.faces, parts), st.sel)
    }

    /**
     * The picked faces are copied to the other side of the plane where the [axis] (0 x, 1 y, 2 z) is [at]. The copy is a mirror image: its
     * faces are turned round so they still look outwards. Points on the plane are shared with the original, so the two halves join without
     * a seam. The copy is picked afterwards and belongs to the same parts as the original. Faces that lie in the plane are left out.
     */
    fun mirror(st: MeshState, axis: Int, at: Float = 0f): MeshState {
        require(axis in 0..2) { "the axis must be x, y or z" }
        val sel = validSel(st)
        if (sel.isEmpty()) return st
        val m = st.mesh
        val onPlane = HashSet<Int>()
        for (v in usedBy(m, sel)) if (Math.abs(m.pos[v * 3 + axis] - at) < 1e-4f) onPlane.add(v)
        val copyFaces = sel.filter { f -> m.faces[f].ids.any { it !in onPlane } }
        if (copyFaces.isEmpty()) return st
        val toCopy = usedBy(m, copyFaces).filter { it !in onPlane }
        require(m.vertexCount + toCopy.size <= EditMesh.MAX_VERTICES && m.faces.size + copyFaces.size <= EditMesh.MAX_FACES) { "the mesh would be too big" }
        val pos = m.pos.copyOf(m.pos.size + toCopy.size * 3)
        val copy = HashMap<Int, Int>()
        var at2 = m.vertexCount
        for (v in toCopy) {
            copy[v] = at2
            pos[at2 * 3] = m.pos[v * 3]; pos[at2 * 3 + 1] = m.pos[v * 3 + 1]; pos[at2 * 3 + 2] = m.pos[v * 3 + 2]
            pos[at2 * 3 + axis] = 2f * at - m.pos[v * 3 + axis]
            at2++
        }
        val faces = ArrayList<MeshFace>(m.faces)
        for (f in copyFaces) {
            val face = m.faces[f]
            val n = face.ids.size
            faces += MeshFace(IntArray(n) { k -> val v = face.ids[n - 1 - k]; if (v in onPlane) v else copy.getValue(v) }, face.color, face.part)
        }
        return MeshState(m.with(pos, faces), (m.faces.size until faces.size).toSet())
    }

    /** The most copies [array] makes in one go. */
    const val MAX_ARRAY = 64

    /**
     * Makes [count] - 1 more copies of the picked faces, each one (dx, dy, dz) further than the one before. Sixteen road wheels are one wheel
     * and an array of 8 on each side. The original and all the copies are picked afterwards.
     */
    fun array(st: MeshState, count: Int, dx: Float, dy: Float, dz: Float): MeshState {
        require(count in 2..MAX_ARRAY) { "the count must be from 2 to $MAX_ARRAY" }
        val sel = validSel(st)
        if (sel.isEmpty()) return st
        val m = st.mesh
        val used = usedBy(m, sel).toList()
        val copies = count - 1
        require(m.vertexCount + used.size * copies <= EditMesh.MAX_VERTICES && m.faces.size + sel.size * copies <= EditMesh.MAX_FACES) { "the mesh would be too big" }
        val pos = m.pos.copyOf(m.pos.size + used.size * copies * 3)
        val faces = ArrayList<MeshFace>(m.faces)
        for (c in 1..copies) {
            val base = m.vertexCount + (c - 1) * used.size
            val map = HashMap<Int, Int>()
            for ((k, v) in used.withIndex()) {
                map[v] = base + k
                pos[(base + k) * 3] = m.pos[v * 3] + dx * c
                pos[(base + k) * 3 + 1] = m.pos[v * 3 + 1] + dy * c
                pos[(base + k) * 3 + 2] = m.pos[v * 3 + 2] + dz * c
            }
            for (f in sel) { val face = m.faces[f]; faces += MeshFace(IntArray(face.ids.size) { map.getValue(face.ids[it]) }, face.color, face.part) }
        }
        return MeshState(m.with(pos, faces), sel.toSet() + (m.faces.size until faces.size))
    }

    /** The colour of the picked faces. */
    fun paint(st: MeshState, color: Int): MeshState {
        val sel = validSel(st)
        if (sel.isEmpty()) return st
        val m = st.mesh
        val picked = sel.toHashSet()
        return MeshState(m.with(m.pos, m.faces.mapIndexed { i, f -> if (i in picked) MeshFace(f.ids, color, f.part) else f }), st.sel)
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
        val faces = kept.map { f -> MeshFace(IntArray(f.ids.size) { renumber.getValue(f.ids[it]) }, f.color, f.part) }
        return MeshState(m.with(pos, faces), emptySet())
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
                sides += MeshFace(intArrayOf(a, b, copy.getValue(b), copy.getValue(a)), face.color, face.part)
            }
        }

        val faces = ArrayList<MeshFace>()
        for (i in m.faces.indices) if (i !in picked) faces += m.faces[i]
        if (!attached) for (f in sel) faces += MeshFace(m.faces[f].ids.reversedArray(), m.faces[f].color, m.faces[f].part)
        faces += sides
        val firstCap = faces.size
        for (f in sel) { val face = m.faces[f]; faces += MeshFace(IntArray(face.ids.size) { copy.getValue(face.ids[it]) }, face.color, face.part) }
        return MeshState(m.with(pos, faces), (firstCap until faces.size).toSet())
    }

    /**
     * Inset (12.2.0 beta 34): every picked face gets a smaller copy of itself inside, [width] units from its edges, joined to the old edges by
     * a ring of slanted faces. The copy then moves [depth] along the face's normal: more than 0 is a raised panel with sloped sides (a bevel),
     * less than 0 a sunk one, 0 a flat border. Each picked face is done on its own and the points on its old edges stay shared, so the faces
     * round it still join. The width is cut down when the face is too narrow (never more than 0.8 of the way to its middle). A face with no
     * area, or one whose middle is outside it, is left as it is. The new inner faces are picked afterwards.
     */
    fun inset(st: MeshState, width: Float, depth: Float): MeshState {
        require(width.isFinite() && depth.isFinite()) { "width and depth must be numbers" }
        require(width > 0f) { "width must be more than 0" }
        val m = st.mesh
        val sel = validSel(st).filter { m.faces[it].ids.size >= 3 && m.area(it) > 1e-8f }
        if (sel.isEmpty()) return st
        val corners = sel.sumOf { m.faces[it].ids.size }
        require(m.vertexCount + corners <= EditMesh.MAX_VERTICES && m.faces.size + corners <= EditMesh.MAX_FACES) { "the mesh would be too big" }

        val pos = m.pos.copyOf(m.pos.size + corners * 3)
        val picked = sel.toHashSet()
        val faces = ArrayList<MeshFace>()
        for (i in m.faces.indices) if (i !in picked) faces += m.faces[i]
        val newSel = HashSet<Int>()
        var at = m.vertexCount
        for (f in sel) {
            val face = m.faces[f]
            val ids = face.ids
            val n = ids.size
            val nv = m.normal(f)
            var cx = 0f
            var cy = 0f
            var cz = 0f
            for (id in ids) { cx += m.pos[id * 3]; cy += m.pos[id * 3 + 1]; cz += m.pos[id * 3 + 2] }
            cx /= n; cy /= n; cz /= n
            // the way in along each edge: the normal times the edge's direction, so it lies in the face and points to its inside
            val ix = FloatArray(n)
            val iy = FloatArray(n)
            val iz = FloatArray(n)
            var limit = Float.MAX_VALUE
            for (k in 0 until n) {
                val a = ids[k] * 3
                val b = ids[(k + 1) % n] * 3
                var ex = m.pos[b] - m.pos[a]
                var ey = m.pos[b + 1] - m.pos[a + 1]
                var ez = m.pos[b + 2] - m.pos[a + 2]
                val len = sqrt(ex * ex + ey * ey + ez * ez)
                if (len > 1e-9f) { ex /= len; ey /= len; ez /= len } else { ex = 0f; ey = 0f; ez = 0f }
                ix[k] = nv[1] * ez - nv[2] * ey
                iy[k] = nv[2] * ex - nv[0] * ez
                iz[k] = nv[0] * ey - nv[1] * ex
                val dist = (cx - m.pos[a]) * ix[k] + (cy - m.pos[a + 1]) * iy[k] + (cz - m.pos[a + 2]) * iz[k]
                if (dist < limit) limit = dist
            }
            if (limit <= 1e-6f) { newSel.add(faces.size); faces += face; continue }
            val w = min(width, limit * 0.8f)
            val first = at
            for (k in 0 until n) {
                val p = (k + n - 1) % n // the edge that ends at this corner
                val dot = ix[p] * ix[k] + iy[p] * iy[k] + iz[p] * iz[k]
                val s = w / max(1f + dot, 0.2f)
                val c = ids[k] * 3
                pos[at * 3] = m.pos[c] + (ix[p] + ix[k]) * s + nv[0] * depth
                pos[at * 3 + 1] = m.pos[c + 1] + (iy[p] + iy[k]) * s + nv[1] * depth
                pos[at * 3 + 2] = m.pos[c + 2] + (iz[p] + iz[k]) * s + nv[2] * depth
                at++
            }
            for (k in 0 until n) {
                val j = (k + 1) % n
                faces += MeshFace(intArrayOf(ids[k], ids[j], first + j, first + k), face.color, face.part)
            }
            newSel.add(faces.size)
            faces += MeshFace(IntArray(n) { first + it }, face.color, face.part)
        }
        return MeshState(m.with(pos.copyOf(at * 3), faces), newSel)
    }

    // ------------------------------------------------------------------------------------------------ parts

    /** A part name made of letters, digits, `_` and `-` (other characters become `_`), 1 to 40 long. Throws when nothing is left. */
    fun cleanPartName(raw: String): String {
        val t = raw.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').take(40)
        require(t.isNotEmpty()) { "a part needs a name (letters, digits, _ and -)" }
        return t
    }

    /** A free part name that starts like [wanted] (wanted, wanted2, wanted3 ...). */
    fun freePartName(m: EditMesh, wanted: String): String {
        val base = try { cleanPartName(wanted) } catch (e: IllegalArgumentException) { "part" }
        if (m.partNumber(base) < 0) return base
        var n = 2
        while (m.partNumber(base + n) >= 0) n++
        return base + n
    }

    /** Where a pivot goes, from the box of the part's own faces: "middle", "bottom" (middle of the lowest side) or "origin". */
    fun pivotSpot(m: EditMesh, part: Int, spot: String): FloatArray {
        val faces = m.facesOf(part)
        if (spot == "origin" || faces.isEmpty()) return floatArrayOf(0f, 0f, 0f)
        val b = boxOf(m, usedBy(m, faces))
        val cx = (b[0] + b[3]) / 2f
        val cz = (b[2] + b[5]) / 2f
        return when (spot) {
            "middle" -> floatArrayOf(cx, (b[1] + b[4]) / 2f, cz)
            "bottom" -> floatArrayOf(cx, b[1], cz)
            else -> throw IllegalArgumentException("the pivot place must be middle, bottom or origin (got \"$spot\")")
        }
    }

    private fun withParts(st: MeshState, parts: List<MeshPart>, faces: List<MeshFace> = st.mesh.faces, sel: Set<Int> = st.sel): MeshState =
        MeshState(EditMesh(st.mesh.pos, faces, parts), sel)

    /**
     * Makes a new part from the picked faces. [pivot] is where the part turns (x, y, z); null puts it in the middle of the picked faces.
     * [parent] is the number of the parent part or -1. The part names must differ (letters do not count as different by case).
     */
    fun addPart(st: MeshState, rawName: String, pivot: FloatArray? = null, parent: Int = -1): MeshState {
        val sel = validSel(st)
        require(sel.isNotEmpty()) { "pick the faces of the new part first" }
        val m = st.mesh
        val name = cleanPartName(rawName)
        require(m.partNumber(name) < 0) { "there is already a part called \"$name\"" }
        require(m.parts.size < EditMesh.MAX_PARTS) { "a model can have ${EditMesh.MAX_PARTS} parts at most" }
        require(parent == -1 || parent in m.parts.indices) { "there is no part number $parent" }
        val b = boxOf(m, usedBy(m, sel))
        val p = pivot ?: floatArrayOf((b[0] + b[3]) / 2f, (b[1] + b[4]) / 2f, (b[2] + b[5]) / 2f)
        val parts = m.parts + MeshPart(name, p[0], p[1], p[2], parent)
        val number = parts.size - 1
        val picked = sel.toHashSet()
        val faces = m.faces.mapIndexed { i, f -> if (i in picked) MeshFace(f.ids, f.color, number) else f }
        return withParts(st, parts, faces)
    }

    /** The picked faces go into an existing part. */
    fun moveToPart(st: MeshState, part: Int): MeshState {
        val sel = validSel(st)
        if (sel.isEmpty()) return st
        val m = st.mesh
        require(part in m.parts.indices) { "there is no part number $part" }
        val picked = sel.toHashSet()
        if (sel.all { m.faces[it].part == part }) return st
        return withParts(st, m.parts, m.faces.mapIndexed { i, f -> if (i in picked) MeshFace(f.ids, f.color, part) else f })
    }

    /** The faces of a part are picked. */
    fun selectPart(st: MeshState, part: Int): MeshState {
        require(part in st.mesh.parts.indices) { "there is no part number $part" }
        return MeshState(st.mesh, st.mesh.facesOf(part).toSet())
    }

    /** A part's pivot goes to (x, y, z). */
    fun setPivot(st: MeshState, part: Int, x: Float, y: Float, z: Float): MeshState {
        val m = st.mesh
        require(part in m.parts.indices) { "there is no part number $part" }
        val p = m.parts[part]
        if (p.px == x && p.py == y && p.pz == z) return st
        return withParts(st, m.parts.mapIndexed { i, q -> if (i == part) MeshPart(q.name, x, y, z, q.parent, q.mods) else q })
    }

    /** A part's parent (-1 for none). A part cannot be its own parent or the parent of its own parent. */
    fun setParent(st: MeshState, part: Int, parent: Int): MeshState {
        val m = st.mesh
        require(part in m.parts.indices) { "there is no part number $part" }
        require(parent == -1 || parent in m.parts.indices) { "there is no part number $parent" }
        if (m.parts[part].parent == parent) return st
        var up = parent
        var steps = 0
        while (up != -1 && steps <= m.parts.size) {
            require(up != part) { "\"${m.parts[part].name}\" cannot sit on \"${m.parts[parent].name}\" because that part already sits on it" }
            up = m.parts[up].parent
            steps++
        }
        return withParts(st, m.parts.mapIndexed { i, q -> if (i == part) MeshPart(q.name, q.px, q.py, q.pz, parent, q.mods) else q })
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
        // 12.2.0 beta 40: a big mesh keeps fewer steps, so undo does not fill the memory of a small phone
        val keep = if (before.mesh.faces.size > 5_000) minOf(limit, 15) else limit
        while (undoList.size > keep) undoList.removeAt(0)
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

    fun write(mesh: EditMesh, name: String, clips: List<MeshClip> = emptyList(), extras: MeshExtras = MeshExtras.NONE): String {
        val m = LinkedHashMap<String, Any?>()
        val plain = mesh.hasDefaultParts()
        m["format"] = FORMAT
        // version 2 files have a "parts" list and a "p" (part number) on the faces that are not in part 0; a mesh with one plain part stays version 1
        m["version"] = if (!extras.none) 3 else if (plain) 1 else 2
        m["name"] = name
        if (!plain) m["parts"] = mesh.parts.map { p ->
            val o = linkedMapOf<String, Any?>("name" to p.name, "pivot" to listOf(round4(p.px), round4(p.py), round4(p.pz)), "parent" to p.parent)
            // 12.2.0 beta 38: the modifiers of the part (MeshMods), only when it has some
            if (p.mods.isNotEmpty()) o["mods"] = MeshMods.toJson(p.mods)
            o
        }
        m["vertices"] = List(mesh.vertexCount) { listOf(round4(mesh.pos[it * 3]), round4(mesh.pos[it * 3 + 1]), round4(mesh.pos[it * 3 + 2])) }
        m["faces"] = mesh.faces.map { f ->
            val o = linkedMapOf<String, Any?>("v" to f.ids.toList(), "c" to colorText(f.color))
            if (f.part != 0) o["p"] = f.part
            o
        }
        // 12.2.0 beta 35: the animation clips of the mesh (MeshAnim), only when there are some
        if (clips.isNotEmpty()) m["clips"] = MeshAnim.toJson(clips)
        // 12.2.0 beta 39: the bones ("rig") and the layout of the painted picture ("uv"), only when there are some
        extras.activeRig?.let { m["rig"] = it.toJson() }
        extras.tex?.let { m["uv"] = it.toJson() }
        return JsonOut.write(m, 1) + "\n"
    }

    /** Reads the text of a `.mesh.json` file. A message in the exception says what is wrong. */
    fun read(text: String): EditMesh {
        val root = try { MiniJson.parse(text.removePrefix("\uFEFF")) } catch (e: Exception) { throw IllegalArgumentException("not valid JSON: ${e.message}") }
        require(root is Map<*, *>) { "a mesh file is a JSON object" }
        require(root["format"] == FORMAT) { "the file is not a mesh file (format must be \"$FORMAT\")" }
        val verts = root["vertices"] as? List<*> ?: throw IllegalArgumentException("the file has no \"vertices\" list")
        val faces = root["faces"] as? List<*> ?: throw IllegalArgumentException("the file has no \"faces\" list")
        val parts = readParts(root["parts"])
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
            val p = o["p"]
            val part = when (p) {
                null -> 0
                is Number -> p.toInt()
                else -> throw IllegalArgumentException("face $i has a part number that is not a number")
            }
            require(part in parts.indices) { "face $i is in part $part, which does not exist" }
            out += MeshFace(arr, color, part)
        }
        return EditMesh(pos, out, parts)
    }

    /** The "parts" list of a version 2 file (a plain body part when there is none). A message in the exception says what is wrong. */
    private fun readParts(raw: Any?): List<MeshPart> {
        if (raw == null) return EditMesh.DEFAULT_PARTS
        val list = raw as? List<*> ?: throw IllegalArgumentException("\"parts\" must be a list")
        require(list.size in 1..EditMesh.MAX_PARTS) { "a mesh has 1 to ${EditMesh.MAX_PARTS} parts" }
        val out = ArrayList<MeshPart>()
        for ((i, item) in list.withIndex()) {
            val o = item as? Map<*, *> ?: throw IllegalArgumentException("part $i is not an object")
            val name = (o["name"] as? String)?.trim().orEmpty()
            require(name.isNotEmpty()) { "part $i has no name" }
            val pv = o["pivot"]
            val xyz = FloatArray(3)
            if (pv != null) {
                val l = pv as? List<*>
                require(l != null && l.size == 3 && l.all { it is Number }) { "part \"$name\" has a pivot that is not [x, y, z]" }
                for (a in 0 until 3) {
                    xyz[a] = (l[a] as Number).toFloat()
                    require(!xyz[a].isNaN() && !xyz[a].isInfinite()) { "part \"$name\" has a bad pivot number" }
                }
            }
            val parent = when (val pr = o["parent"]) {
                null -> -1
                is Number -> pr.toInt()
                else -> throw IllegalArgumentException("part \"$name\" has a parent that is not a number")
            }
            require(parent == -1 || (parent in 0 until list.size && parent != i)) { "part \"$name\" has a parent (number $parent) that does not exist" }
            require(out.none { it.name.equals(name, ignoreCase = true) }) { "two parts are called \"$name\"" }
            out += MeshPart(name, xyz[0], xyz[1], xyz[2], parent, MeshMods.fromJson(o["mods"], name))
        }
        for ((i, part) in out.withIndex()) {
            var up = part.parent
            var steps = 0
            while (up != -1) {
                require(up != i && steps <= out.size) { "part \"${part.name}\" sits on itself through its parents" }
                up = out[up].parent
                steps++
            }
        }
        return out
    }

    fun isMeshPath(path: String): Boolean = path.startsWith("models/") && path.endsWith(SUFFIX)

    /** `models/tank.mesh.json` makes `models/tank.glb`. */
    fun glbPath(meshPath: String): String = meshPath.removeSuffix(SUFFIX) + ".glb"

    /** A name for a file made of letters, digits, `_` and `-`; "mesh" when nothing is left. */
    fun safeStem(raw: String): String = raw.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').take(40).ifEmpty { "mesh" }
}

/**
 * The .glb a game loads. For every part, one mesh, and for every colour in the part one primitive; a colour has one material, shared by the
 * parts. A mesh with one part is one node. A mesh with more parts is a tree of nodes, one for each part: the points of a part are written
 * relative to its pivot, and the node moves to the pivot (relative to the parent part's pivot), so the model looks the same but a part can
 * turn round its pivot. Parts with no faces (and no part with faces below them) are left out.
 */
internal object MeshGlb {
    /** [key] is a colour (0xRRGGBB), or [MeshCamo.KEY] plus the number of a camo picture; a camo group also has UV coordinates. */
    private class Group(val key: Int, val camoSize: Float = 0f) {
        val pos = FloatList()
        val nrm = FloatList()
        val uv = FloatList()
        val idx = IntList()
        val isPaint: Boolean get() = key >= MeshCamo.PAINT_KEY
        val isCamo: Boolean get() = key >= MeshCamo.KEY && key < MeshCamo.PAINT_KEY
        val hasUv: Boolean get() = key >= MeshCamo.KEY
        val texId: Int get() = if (isPaint) key - MeshCamo.PAINT_KEY else key - MeshCamo.KEY
        val count: Int get() = pos.size / 3
    }

    /** 12.2.0 beta 36: the same file with the clips as glTF animations, so a game can play them. With no clips it is exactly the file of the two-argument [write]. */
    fun write(mesh: EditMesh, name: String, clips: List<MeshClip>): ByteArray =
        if (clips.isEmpty()) write(mesh, name) else MeshGlbAnim.write(mesh, name, clips)

    /** 12.2.0 beta 39: with the painted picture and the bones. Bones make the skinned file of [MeshGlbAnim] even when there are no clips. */
    fun write(mesh: EditMesh, name: String, clips: List<MeshClip>, extras: MeshExtras): ByteArray =
        if (clips.isEmpty() && extras.activeRig == null) write(mesh, name, extras) else MeshGlbAnim.write(mesh, name, clips, extras)

    fun write(plain: EditMesh, name: String): ByteArray = write(plain, name, MeshExtras.NONE)

    fun write(plain: EditMesh, name: String, extras: MeshExtras): ByteArray {
        // 12.2.0 beta 38: the modifiers of the parts are applied first; a part with a camo modifier gets UV coordinates and a camouflage picture
        val mesh = MeshMods.bake(plain)
        val parts = mesh.parts
        val groups = Array(parts.size) { LinkedHashMap<Int, Group>() }
        val pack = MeshCamo.Pack()
        val camo = IntArray(parts.size) { -1 }
        val camoSize = FloatArray(parts.size)
        for (i in parts.indices) parts[i].mods.firstOrNull { it.type == "camo" }?.let { camo[i] = pack.idOf(it); camoSize[i] = it.size }
        // 12.2.0 beta 39: the painted picture, when its layout is for these faces
        val tex = extras.tex?.takeIf { it.fits(mesh) }
        val paintId = if (tex != null) pack.addPng(tex.png()) else -1
        for ((fi, f) in mesh.faces.withIndex()) {
            val ids = f.ids
            if (ids.size < 3) continue
            val pi = if (f.part in parts.indices) f.part else 0
            val pv = parts[pi]
            val paintUv = if (tex != null && camo[pi] < 0) tex.uv[fi] else null
            val gkey = if (camo[pi] >= 0) MeshCamo.KEY + camo[pi] else if (paintUv != null) MeshCamo.PAINT_KEY + paintId else f.color
            val g = groups[pi].getOrPut(gkey) { Group(gkey, camoSize[pi]) }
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
                val corner = intArrayOf(0, k, k + 1)
                for ((ci, p) in intArrayOf(a, b, c).withIndex()) {
                    g.pos.add3(mesh.pos[p] - pv.px, mesh.pos[p + 1] - pv.py, mesh.pos[p + 2] - pv.pz)
                    g.nrm.add3(nx, ny, nz)
                    if (paintUv != null && g.isPaint) { g.uv.add(paintUv[corner[ci] * 2]); g.uv.add(paintUv[corner[ci] * 2 + 1]) }
                    else if (g.isCamo) MeshCamo.addUv(g.uv, mesh.pos[p], mesh.pos[p + 1], mesh.pos[p + 2], nx, ny, nz, g.camoSize)
                }
                g.idx.add(first); g.idx.add(first + 1); g.idx.add(first + 2)
            }
        }
        val used = Array(parts.size) { i -> groups[i].values.filter { it.idx.size > 0 } }
        require(used.any { it.isNotEmpty() }) { "the mesh has no face with an area, so there is nothing to save" }

        // a part is a node when it has triangles or something below it does
        val needed = BooleanArray(parts.size)
        for (i in parts.indices) if (used[i].isNotEmpty()) {
            var up = i
            var steps = 0
            while (up != -1 && !needed[up] && steps <= parts.size) { needed[up] = true; up = parts[up].parent; steps++ }
        }

        var binSize = 0
        for (list in used) for (g in list) binSize += g.count * 12 * 2 + g.idx.size * 4 + (if (g.hasUv) g.count * 8 else 0)
        binSize += pack.bytes()
        val bin = ByteBuffer.allocate(binSize).order(ByteOrder.LITTLE_ENDIAN)

        val views = ArrayList<Any?>()
        val accessors = ArrayList<Any?>()
        val materials = ArrayList<Any?>()
        val materialOf = HashMap<Int, Int>()
        val meshes = ArrayList<Any?>()
        val meshOf = IntArray(parts.size) { -1 }
        for (pi in parts.indices) {
            if (used[pi].isEmpty()) continue
            val prims = ArrayList<Any?>()
            for (g in used[pi]) {
                val posOffset = bin.position()
                val posArr = g.pos.toArray()
                for (x in posArr) bin.putFloat(x)
                val nrmOffset = bin.position()
                for (x in g.nrm.toArray()) bin.putFloat(x)
                val idxOffset = bin.position()
                val idxArr = g.idx.toArray()
                for (i in idxArr) bin.putInt(i)
                val uvOffset = bin.position()
                if (g.hasUv) for (x in g.uv.toArray()) bin.putFloat(x)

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
                var uvAccessor = -1
                if (g.hasUv) {
                    views += linkedMapOf<String, Any?>("buffer" to 0, "byteOffset" to uvOffset, "byteLength" to g.count * 8, "target" to 34962)
                    uvAccessor = accessors.size
                    accessors += linkedMapOf<String, Any?>("bufferView" to views.size - 1, "componentType" to 5126, "count" to g.count, "type" to "VEC2")
                }
                val mat = materialOf.getOrPut(g.key) {
                    if (g.hasUv) {
                        materials += MeshCamo.material(g.texId, if (g.isPaint) "paint" else "camo")
                    } else {
                        // the colour is written as it is typed in the editor, not turned into a linear colour: the engine reads baseColorFactor as it stands
                        val r = (g.key shr 16 and 0xFF) / 255.0
                        val gr = (g.key shr 8 and 0xFF) / 255.0
                        val b = (g.key and 0xFF) / 255.0
                        materials += linkedMapOf<String, Any?>(
                            "name" to "c" + MeshJson.colorText(g.key).removePrefix("#"),
                            "pbrMetallicRoughness" to linkedMapOf<String, Any?>(
                                "baseColorFactor" to listOf(Math.round(r * 10000) / 10000.0, Math.round(gr * 10000) / 10000.0, Math.round(b * 10000) / 10000.0, 1),
                                "metallicFactor" to 0, "roughnessFactor" to 1
                            )
                        )
                    }
                    materials.size - 1
                }
                val attrs = linkedMapOf<String, Any?>("POSITION" to a0, "NORMAL" to a0 + 1)
                if (uvAccessor >= 0) attrs["TEXCOORD_0"] = uvAccessor
                prims += linkedMapOf<String, Any?>("attributes" to attrs, "indices" to a0 + 2, "material" to mat, "mode" to 4)
            }
            meshOf[pi] = meshes.size
            meshes += linkedMapOf<String, Any?>("name" to (if (parts.size == 1) name else parts[pi].name), "primitives" to prims)
        }

        val nodeOf = IntArray(parts.size) { -1 }
        var count = 0
        for (i in parts.indices) if (needed[i]) nodeOf[i] = count++
        val nodes = ArrayList<Any?>()
        val roots = ArrayList<Int>()
        for (i in parts.indices) {
            if (!needed[i]) continue
            val p = parts[i]
            val node = linkedMapOf<String, Any?>("name" to (if (parts.size == 1) name else p.name))
            val par = if (p.parent == -1) null else parts[p.parent]
            val tx = p.px - (par?.px ?: 0f)
            val ty = p.py - (par?.py ?: 0f)
            val tz = p.pz - (par?.pz ?: 0f)
            if (tx != 0f || ty != 0f || tz != 0f) node["translation"] = listOf(tx.toDouble(), ty.toDouble(), tz.toDouble())
            if (meshOf[i] >= 0) node["mesh"] = meshOf[i]
            val kids = parts.indices.filter { needed[it] && parts[it].parent == i }.map { nodeOf[it] }
            if (kids.isNotEmpty()) node["children"] = kids
            nodes += node
            if (p.parent == -1) roots += nodeOf[i]
        }

        val root = linkedMapOf<String, Any?>(
            "asset" to linkedMapOf<String, Any?>("version" to "2.0", "generator" to "PocketLight mesh editor"),
            "scene" to 0,
            "scenes" to listOf(linkedMapOf<String, Any?>("nodes" to roots)),
            "nodes" to nodes,
            "meshes" to meshes,
            "materials" to materials,
            "accessors" to accessors,
            "bufferViews" to views,
            "buffers" to listOf(linkedMapOf<String, Any?>("byteLength" to binSize))
        )
        root.putAll(MeshCamo.writeImages(pack, bin, views))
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
    private fun num(x: Float): String = String.format(Locale.US, "%.2f", x).trimEnd('0').trimEnd('.').let { if (it == "-0" || it.isEmpty()) "0" else it }

    /** Faces with no area, which the .glb leaves out. */
    fun flatFaces(mesh: EditMesh): List<Int> = mesh.faces.indices.filter { mesh.area(it) < 1e-8f }

    fun lines(path: String, mesh: EditMesh, glbBytes: Int?, clips: List<MeshClip> = emptyList(), extras: MeshExtras = MeshExtras.NONE): List<String> {
        val out = ArrayList<String>()
        out += "$path (editable mesh)"
        if (mesh.isEmpty()) { out += "It has no faces yet."; return out }
        val b = mesh.bounds()
        val colors = mesh.faces.map { it.color }.distinct()
        out += "${mesh.faces.size} faces, ${mesh.triangleCount} triangles, ${mesh.vertexCount} points, ${colors.size} colour${if (colors.size == 1) "" else "s"} (" + colors.take(8).joinToString(" ") { MeshJson.colorText(it) } + (if (colors.size > 8) " ..." else "") + ")"
        out += String.format(Locale.US, "Size: %.2f wide (x), %.2f high (y), %.2f deep (z) units", b[3] - b[0], b[4] - b[1], b[5] - b[2])
        out += if (glbBytes == null) "The .glb ${MeshJson.glbPath(path)} is not in the project yet: save the mesh in the editor." else "The .glb ${MeshJson.glbPath(path)} is in the project (${ModelReport.sizeText(glbBytes)})."
        if (!mesh.hasDefaultParts()) {
            out += "Parts: " + mesh.parts.indices.joinToString("; ") { i ->
                val p = mesh.parts[i]
                p.name + " (" + mesh.facesOf(i).size + " faces, pivot " + MeshInfo.num(p.px) + " " + MeshInfo.num(p.py) + " " + MeshInfo.num(p.pz) +
                    (if (p.parent >= 0) ", sits on " + mesh.parts[p.parent].name else "") + ")"
            }
        }
        MeshMods.describe(mesh)?.let { out += "Modifiers (the .glb and the Lit view show their result, the faces stay as you made them): $it" }
        out += MeshAnim.lines(clips)
        // 12.2.0 beta 39: the painted picture and the bones
        extras.tex?.let { t ->
            val baked = try { MeshMods.bake(mesh) } catch (e: IllegalArgumentException) { mesh }
            out += t.line() + (if (t.fits(baked)) "; the .glb shows it" else "; WARNING the faces changed since the unwrap, so the .glb leaves the picture out: unwrap again")
        }
        extras.activeRig?.let { r -> out += r.lines() }
        val flat = flatFaces(mesh)
        if (flat.isNotEmpty()) out += "Warning: ${flat.size} face${if (flat.size == 1) " has" else "s have"} no area (numbers ${flat.take(8).joinToString(", ")}${if (flat.size > 8) ", ..." else ""}); the .glb leaves ${if (flat.size == 1) "it" else "them"} out."
        if (mesh.triangleCount > ModelInspector.TRIANGLES_BIG) out += "Warning: ${mesh.triangleCount} triangles is a lot for a Redmi 9C (rule of thumb, not a measurement). The Cost panel of the Scene tab shows the real cost."
        return out
    }
}

/**
 * Where the eye of the editor is: it looks at (tx, ty, tz) from [dist] away. [yaw] turns it round the target, [pitch] lifts it (up to
 * straight above, 1.5707). With [ortho] there is no perspective: things far away are as big as near ones, which is what the Front, Side
 * and Top views need to trace a picture. Then [dist] only sets the zoom.
 */
internal data class MeshCam(
    val yaw: Float = 0.6f,
    val pitch: Float = 0.45f,
    val dist: Float = 3.5f,
    val tx: Float = 0f,
    val ty: Float = 0f,
    val tz: Float = 0f,
    val ortho: Boolean = false
)

/** One look at the mesh through a [MeshCam], on a screen [w] by [h] pixels. */
internal class MeshView(cam: MeshCam, val w: Float, val h: Float) {
    private val ortho = cam.ortho
    private val dist = cam.dist
    private val cp = kotlin.math.cos(cam.pitch)
    private val sp = kotlin.math.sin(cam.pitch)
    private val sy = kotlin.math.sin(cam.yaw)
    private val cy = kotlin.math.cos(cam.yaw)
    private val ex = cam.tx + cam.dist * cp * sy
    private val ey = cam.ty + cam.dist * sp
    private val ez = cam.tz + cam.dist * cp * cy

    // forward looks at the target; right is forward x up(0, 1, 0), made 1 long (written out as (cos yaw, 0, -sin yaw), so it also
    // works when the eye is straight above); up is right x forward
    private val fx = -cp * sy
    private val fy = -sp
    private val fz = -cp * cy
    private val rx = cy
    private val rz = -sy
    private val ux = -rz * fy
    private val uy = rz * fx - rx * fz
    private val uz = rx * fy
    private val scale = 0.5f * kotlin.math.min(w, h) / 0.4663f // a field of view of 50 degrees

    /** Which way is right on the screen, as a point of the world (x, y, z). */
    val right: FloatArray = floatArrayOf(rx, 0f, rz)

    /** Which way is up on the screen. */
    val up: FloatArray = floatArrayOf(ux, uy, uz)

    /** How many units of the world one pixel covers at the distance [depth] from the eye (the same everywhere when there is no perspective). */
    fun unitsPerPixel(depth: Float): Float = (if (ortho) dist else depth) / scale

    /** Writes the screen x, the screen y and the depth into [out]; false when the point is behind the eye. */
    fun project(x: Float, y: Float, z: Float, out: FloatArray): Boolean {
        val dx = x - ex
        val dy = y - ey
        val dz = z - ez
        val depth = dx * fx + dy * fy + dz * fz
        if (!ortho && depth < 0.05f) return false
        val xc = dx * rx + dz * rz
        val yc = dx * ux + dy * uy + dz * uz
        val k = if (ortho) scale / dist else scale / depth
        out[0] = w / 2f + xc * k
        out[1] = h / 2f - yc * k
        out[2] = depth
        return true
    }
}

/** A face as it is drawn: its corners on the screen, how far it is, and how much light it gets (0 to 1). */
internal class ProjFace(val index: Int, val xs: FloatArray, val ys: FloatArray, val depth: Float, val light: Float)

internal object MeshScene {
    private val LIGHT = floatArrayOf(0.36f, 0.78f, 0.51f)

    /** The faces that look at the eye, far ones first, so drawing them in this order puts the near ones on top. */
    fun visible(mesh: EditMesh, view: MeshView, only: Collection<Int>? = null): List<ProjFace> {
        val out = ArrayList<ProjFace>()
        val tmp = FloatArray(3)
        for (i in only ?: mesh.faces.indices) {
            if (i !in mesh.faces.indices) continue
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
