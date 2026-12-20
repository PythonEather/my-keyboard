package com.expressive.keyboard

import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * 12.2.0 beta 36, PocketLight Model editor: a mesh as numbers and as a picture, for the MCP tools mesh_read and mesh_render.
 *
 * An AI without eyes cannot judge a picture, but it can read numbers: where every part sits, which parts float in the air, which are
 * buried in each other, whether the model is the same on the left and the right, and how much of each flat view every part covers.
 * [report] writes those as text (the part letters are the ones of the "parts" text picture of mesh_view, so the two fit together).
 * An AI with eyes also gets the lit picture itself as a PNG ([sheet], [png]), drawn by the engine through [MeshLit].
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object MeshRead {
    const val MIN_SIDE = 64
    const val MAX_SIDE = 512
    const val DEFAULT_SIDE = 256

    /** The same number as MeshLit uses for the half height of the field of view. */
    private const val TAN_HALF = 0.4663f
    internal const val BACKGROUND = 0xFF2B2F36.toInt()

    private fun f(v: Float): String = String.format(Locale.US, "%.2f", v)

    /** The box round the points of one part. */
    class Box(val part: Int, val name: String, val faces: Int, val min: FloatArray, val max: FloatArray) {
        fun size(a: Int): Float = max[a] - min[a]
        fun volume(): Float = size(0) * size(1) * size(2)
    }

    /** One box for each part that has faces, in the order of the parts. */
    fun boxes(mesh: EditMesh): List<Box> {
        val n = mesh.parts.size
        val mn = Array(n) { floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE) }
        val mx = Array(n) { floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE) }
        val cnt = IntArray(n)
        for (face in mesh.faces) {
            val p = face.part.coerceIn(0, n - 1)
            cnt[p]++
            for (v in face.ids) for (a in 0 until 3) {
                val x = mesh.pos[v * 3 + a]
                if (x < mn[p][a]) mn[p][a] = x
                if (x > mx[p][a]) mx[p][a] = x
            }
        }
        return (0 until n).filter { cnt[it] > 0 }.map { Box(it, mesh.parts[it].name, cnt[it], mn[it], mx[it]) }
    }

    private fun letter(part: Int): Char = MeshViews.LETTERS[part.coerceIn(0, MeshViews.LETTERS.length - 1)]

    /** The distance between two boxes (0 when they touch or overlap). */
    private fun gap(a: Box, b: Box): Float {
        var s = 0f
        for (k in 0 until 3) {
            val g = max(0f, max(a.min[k] - b.max[k], b.min[k] - a.max[k]))
            s += g * g
        }
        return sqrt(s)
    }

    private fun overlapVolume(a: Box, b: Box): Float {
        var v = 1f
        for (k in 0 until 3) v *= max(0f, min(a.max[k], b.max[k]) - max(a.min[k], b.min[k]))
        return v
    }

    /** Share of the faces of a closed-looking part whose normal points to the middle of the part (0 for a part with fewer than 6 faces). */
    private fun insideOut(mesh: EditMesh, part: Int): Float {
        val list = mesh.facesOf(part)
        if (list.size < 6) return 0f
        var cx = 0f; var cy = 0f; var cz = 0f
        var n = 0
        for (i in list) for (v in mesh.faces[i].ids) { cx += mesh.pos[v * 3]; cy += mesh.pos[v * 3 + 1]; cz += mesh.pos[v * 3 + 2]; n++ }
        if (n == 0) return 0f
        cx /= n; cy /= n; cz /= n
        var inward = 0
        var counted = 0
        for (i in list) {
            if (mesh.area(i) < 1e-8f) continue
            val nm = mesh.normal(i)
            var fx = 0f; var fy = 0f; var fz = 0f
            val ids = mesh.faces[i].ids
            for (v in ids) { fx += mesh.pos[v * 3]; fy += mesh.pos[v * 3 + 1]; fz += mesh.pos[v * 3 + 2] }
            fx /= ids.size; fy /= ids.size; fz /= ids.size
            counted++
            if (nm[0] * (cx - fx) + nm[1] * (cy - fy) + nm[2] * (cz - fz) > 0f) inward++
        }
        return if (counted == 0) 0f else inward.toFloat() / counted
    }

    /** Share of the points off the middle plane (x = [cx]) that have a partner on the other side, within [q]; null when there is none off the plane. */
    private fun symmetry(mesh: EditMesh, cx: Float, q: Float): Float? {
        val used = BooleanArray(mesh.vertexCount)
        for (face in mesh.faces) for (v in face.ids) used[v] = true
        fun key(x: Float, y: Float, z: Float): Long {
            val a = Math.round(x / q).toLong() and 0x1FFFFF
            val b = Math.round(y / q).toLong() and 0x1FFFFF
            val c = Math.round(z / q).toLong() and 0x1FFFFF
            return a or (b shl 21) or (c shl 42)
        }
        val keys = HashSet<Long>()
        for (v in used.indices) if (used[v]) keys.add(key(mesh.pos[v * 3], mesh.pos[v * 3 + 1], mesh.pos[v * 3 + 2]))
        var off = 0
        var matched = 0
        for (v in used.indices) {
            if (!used[v]) continue
            val x = mesh.pos[v * 3]
            if (abs(x - cx) <= q) continue
            off++
            if (keys.contains(key(2f * cx - x, mesh.pos[v * 3 + 1], mesh.pos[v * 3 + 2]))) matched++
        }
        return if (off == 0) null else matched.toFloat() / off
    }

    /** The screen axes of a view: right (rx, rz) and up (ux, uy, uz), as the camera of MeshViews has them. */
    private fun axes(p: MeshViews.Preset): FloatArray {
        val cp = cos(p.pitch); val sp = sin(p.pitch); val sy = sin(p.yaw); val cy = cos(p.yaw)
        val fx = -cp * sy; val fy = -sp; val fz = -cp * cy
        val rx = cy; val rz = -sy
        return floatArrayOf(rx, rz, -rz * fy, rz * fx - rx * fz, rx * fy)
    }

    /** What every part covers of one flat view, as percent of the width and height of the whole model in that view (y counted from the top). */
    private fun viewLines(mesh: EditMesh, boxes: List<Box>, p: MeshViews.Preset): List<String> {
        val ax = axes(p)
        val n = mesh.vertexCount
        val pu = FloatArray(n); val pv = FloatArray(n)
        val used = BooleanArray(n)
        for (face in mesh.faces) for (v in face.ids) used[v] = true
        var uMin = Float.MAX_VALUE; var uMax = -Float.MAX_VALUE; var vMin = Float.MAX_VALUE; var vMax = -Float.MAX_VALUE
        for (i in 0 until n) {
            if (!used[i]) continue
            val x = mesh.pos[i * 3]; val y = mesh.pos[i * 3 + 1]; val z = mesh.pos[i * 3 + 2]
            pu[i] = x * ax[0] + z * ax[1]
            pv[i] = x * ax[2] + y * ax[3] + z * ax[4]
            uMin = min(uMin, pu[i]); uMax = max(uMax, pu[i]); vMin = min(vMin, pv[i]); vMax = max(vMax, pv[i])
        }
        val w = max(uMax - uMin, 1e-4f)
        val h = max(vMax - vMin, 1e-4f)
        val out = ArrayList<String>()
        for (b in boxes) {
            var a0 = Float.MAX_VALUE; var a1 = -Float.MAX_VALUE; var b0 = Float.MAX_VALUE; var b1 = -Float.MAX_VALUE
            for (i in mesh.facesOf(b.part)) for (v in mesh.faces[i].ids) {
                a0 = min(a0, pu[v]); a1 = max(a1, pu[v]); b0 = min(b0, pv[v]); b1 = max(b1, pv[v])
            }
            val x0 = ((a0 - uMin) / w * 100f).toInt().coerceIn(0, 100)
            val x1 = Math.round((a1 - uMin) / w * 100f).coerceIn(0, 100)
            val y0 = ((vMax - b1) / h * 100f).toInt().coerceIn(0, 100)
            val y1 = Math.round((vMax - b0) / h * 100f).coerceIn(0, 100)
            out += "  ${letter(b.part)} ${b.name}: x $x0-$x1%, y $y0-$y1%"
        }
        return out
    }

    /**
     * The mesh as text: size, every part with its box, the checks (floating parts, parts buried in another, inside-out parts, left and
     * right), what each part covers in the flat [views], and with [grid] the picture of each view as letters (the "parts" picture of mesh_view).
     */
    fun report(mesh: EditMesh, label: String, views: List<MeshViews.Preset>, cols: Int, grid: Boolean): String {
        if (mesh.faces.isEmpty()) return "$label has no faces, so there is nothing to read."
        val b = mesh.bounds()
        val boxes = boxes(mesh)
        val diag = sqrt((b[3] - b[0]) * (b[3] - b[0]) + (b[4] - b[1]) * (b[4] - b[1]) + (b[5] - b[2]) * (b[5] - b[2]))
        val sb = StringBuilder()
        sb.append("$label: ${mesh.faces.size} faces, ${mesh.vertexCount} points, ${boxes.size} parts.\n")
        sb.append("Size ${f(b[3] - b[0])} x ${f(b[4] - b[1])} x ${f(b[5] - b[2])} units (x y z). x from ${f(b[0])} to ${f(b[3])}, y from ${f(b[1])} to ${f(b[4])}, z from ${f(b[2])} to ${f(b[5])}. ")
        sb.append("Axes: x is right, y is up, z runs from the back (-z) to the front (+z); the front view looks along -z.\n")

        val warnings = ArrayList<String>()
        val tol = max(0.02f, diag * 0.01f)
        // parts that touch nothing
        if (boxes.size > 1) for (a in boxes) {
            var best = Float.MAX_VALUE
            var nearest = ""
            for (o in boxes) if (o !== a) { val g = gap(a, o); if (g < best) { best = g; nearest = o.name } }
            if (best > tol) warnings += "WARNING: part ${a.name} floats: the nearest part (${nearest}) is ${f(best)} units away."
        }
        // parts buried in another
        for (i in boxes.indices) for (j in i + 1 until boxes.size) {
            val a = boxes[i]; val c = boxes[j]
            val related = mesh.parts[a.part].parent == c.part || mesh.parts[c.part].parent == a.part
            if (related) continue
            val small = if (a.volume() <= c.volume()) a else c
            if (small.volume() < 1e-6f) continue
            val share = overlapVolume(a, c) / small.volume()
            if (share > 0.5f) warnings += "WARNING: part ${small.name} sits ${(share * 100f).toInt()}% inside the box of ${(if (small === a) c else a).name} (the boxes overlap; the parts themselves may only be close)."
        }
        for (a in boxes) {
            val io = insideOut(mesh, a.part)
            if (io > 0.6f) warnings += "WARNING: part ${a.name} looks inside out: ${(io * 100f).toInt()}% of its faces point to its own middle (a negative size or a bad mirror does this)."
        }
        var degenerate = 0
        for (i in mesh.faces.indices) if (mesh.area(i) < 1e-8f) degenerate++
        if (degenerate > 0) warnings += "WARNING: $degenerate faces have no area."
        val midX = (b[0] + b[3]) / 2f
        val sym = symmetry(mesh, midX, max(diag * 0.004f, 0.005f))
        if (sym != null) {
            sb.append("Left and right (mirror at x = ${f(midX)}): ${(sym * 100f).toInt()}% of the points have a partner on the other side")
            sb.append(if (sym >= 0.9f) ", so the model is the same on both sides.\n" else ", so the two sides differ.\n")
        }
        if (abs(midX) > max(0.05f, 0.05f * (b[3] - b[0]))) warnings += "NOTE: the middle of the model is at x = ${f(midX)}, not at 0."
        sb.append("Lowest point y = ${f(b[1])}.\n")
        sb.append(if (warnings.isEmpty()) "Checks: nothing found.\n" else "Checks: ${warnings.size} found.\n")
        for (w in warnings) sb.append(w).append('\n')

        sb.append("Parts (letter name: faces, x, y, z range, size, pivot, parent):\n")
        for (a in boxes) {
            val pt = mesh.parts[a.part]
            sb.append("  ${letter(a.part)} ${a.name}: ${a.faces} faces, x ${f(a.min[0])}..${f(a.max[0])}, y ${f(a.min[1])}..${f(a.max[1])}, z ${f(a.min[2])}..${f(a.max[2])}, size ${f(a.size(0))} x ${f(a.size(1))} x ${f(a.size(2))}, pivot (${f(pt.px)}, ${f(pt.py)}, ${f(pt.pz)})")
            sb.append(if (pt.parent in mesh.parts.indices) ", parent ${mesh.parts[pt.parent].name}\n" else "\n")
        }
        for (p in views) {
            sb.append("View ${p.name}, what each part covers (percent of the width and height of the model in this view, y from the top):\n")
            for (l in viewLines(mesh, boxes, p)) sb.append(l).append('\n')
        }
        if (grid) for (p in views) sb.append('\n').append(MeshViews.render(mesh, p, cols, true, label)).append('\n')
        return sb.toString().trimEnd()
    }

    // ------------------------------------------------------------------------------------------------ the picture

    /** A flat camera that frames the whole mesh in a [w] x [h] picture seen in the view [p] (the same framing as the lit text picture). */
    internal fun camFor(mesh: EditMesh, p: MeshViews.Preset, w: Int, h: Int): MeshCam {
        val b = mesh.bounds()
        val cx = (b[0] + b[3]) / 2f; val cy = (b[1] + b[4]) / 2f; val cz = (b[2] + b[5]) / 2f
        val ax = axes(p)
        val rx = ax[0]; val rz = ax[1]; val ux = ax[2]; val uy = ax[3]; val uz = ax[4]
        var uMin = Float.MAX_VALUE; var uMax = -Float.MAX_VALUE; var vMin = Float.MAX_VALUE; var vMax = -Float.MAX_VALUE
        for (i in 0 until 8) {
            val x = if (i and 1 == 0) b[0] else b[3]
            val y = if (i and 2 == 0) b[1] else b[4]
            val z = if (i and 4 == 0) b[2] else b[5]
            val u = x * rx + z * rz
            val v = x * ux + y * uy + z * uz
            uMin = min(uMin, u); uMax = max(uMax, u); vMin = min(vMin, v); vMax = max(vMax, v)
        }
        val width = max(uMax - uMin, 1e-4f)
        val height = max(vMax - vMin, 1e-4f)
        val ppu = min((w - 4f) / width, (h - 4f) / height)
        val du = (uMin + uMax) / 2f - (cx * rx + cz * rz)
        val dv = (vMin + vMax) / 2f - (cx * ux + cy * uy + cz * uz)
        val tanV = TAN_HALF * h.toFloat() / min(w, h)
        val dist = (h / ppu) / (2f * tanV)
        return MeshCam(yaw = p.yaw, pitch = p.pitch, dist = max(dist, 0.01f), tx = cx + du * rx + dv * ux, ty = cy + dv * uy, tz = cz + du * rz + dv * uz, ortho = true)
    }

    /** One lit picture of [mesh] in the view [p], [side] pixels square, on a dark grey background; null when the engine could not draw it. */
    fun picture(cache: MeshLit.Cache, mesh: EditMesh, p: MeshViews.Preset, side: Int, light: String): IntArray? {
        val pic = MeshLit.render(cache, mesh, camFor(mesh, p, side, side), side, side, light) ?: return null
        val px = pic.pixels.copyOf()
        for (i in px.indices) if (px[i] ushr 24 == 0) px[i] = BACKGROUND
        return px
    }

    /** Four pictures in one: front (top left), right (top right), top (bottom left) and iso (bottom right), each [cell] pixels square. */
    fun sheet(cache: MeshLit.Cache, mesh: EditMesh, cell: Int, light: String): IntArray? {
        val order = listOf("front", "right", "top", "iso").map { MeshViews.find(it)!! }
        val out = IntArray(cell * cell * 4) { BACKGROUND }
        for ((k, p) in order.withIndex()) {
            val px = picture(cache, mesh, p, cell, light) ?: return null
            val ox = (k % 2) * cell
            val oy = (k / 2) * cell
            for (y in 0 until cell) System.arraycopy(px, y * cell, out, (oy + y) * cell * 2 + ox, cell)
        }
        return out
    }

    /** PNG bytes of ARGB pixels, written with java.util.zip only (no Android bitmap), so it also runs in the unit tests. */
    fun png(px: IntArray, w: Int, h: Int): ByteArray {
        val raw = ByteArrayOutputStream(h * (w * 4 + 1))
        for (y in 0 until h) {
            raw.write(0)
            for (x in 0 until w) {
                val p = px[y * w + x]
                raw.write(p shr 16 and 255); raw.write(p shr 8 and 255); raw.write(p and 255); raw.write(p ushr 24)
            }
        }
        val def = Deflater(6)
        def.setInput(raw.toByteArray())
        def.finish()
        val z = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!def.finished()) { val n = def.deflate(buf); z.write(buf, 0, n) }
        def.end()
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        fun int(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
        fun chunk(type: String, data: ByteArray) {
            out.write(int(data.size))
            val body = type.toByteArray(Charsets.US_ASCII) + data
            out.write(body)
            val crc = CRC32(); crc.update(body)
            out.write(int(crc.value.toInt()))
        }
        chunk("IHDR", int(w) + int(h) + byteArrayOf(8, 6, 0, 0, 0))
        chunk("IDAT", z.toByteArray())
        chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }
}
