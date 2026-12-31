package com.expressive.keyboard

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * 12.2.0 beta 39, PocketLight Model editor: UV unwrap and texture painting.
 *
 * [MeshTex] is a UV layout (for every corner of every face a place in a square picture) and the picture itself (ARGB, [size] by [size]).
 * Unwrap ([MeshTex.unwrap]) cuts the faces into islands of faces that look about the same way (a box gives six, a cylinder a few strips and two
 * caps), flattens each island, packs all of them into the picture with the same scale and paints the colours the faces have now into the
 * picture, so the model looks as before and can be painted over.
 *
 * The layout belongs to the faces as they are when it is made: [signature] is made from the number of faces, the number of corners of each and
 * their parts. A change that moves points (move, turn, scale, the handles) keeps the layout and the picture stretches with the faces. A change
 * that cuts or adds faces makes the signature differ: [fits] is false, the .glb is written without the picture and the editor says that the
 * model has to be unwrapped again. The layout is made for the faces that the .glb has, that is the faces after the modifiers ([MeshMods.bake]).
 * A part with a camo modifier keeps its camo picture and is not painted.
 *
 * The picture is saved beside the mesh as models/<name>.paint.png, the layout in the mesh file ("uv"). No Android classes here, so it can run on
 * a plain JVM.
 */
internal class MeshTex(val sig: Int, val uv: List<FloatArray>, val size: Int, val pixels: IntArray, val rev: Int = 0) {
    /** The same layout with other pixels (the array is used as it is, not copied). */
    fun withPixels(p: IntArray): MeshTex = MeshTex(sig, uv, size, p, rev + 1)

    /** True when the layout was made for faces like these. */
    fun fits(mesh: EditMesh): Boolean = uv.size == mesh.faces.size && sig == signature(mesh)

    /** The picture as a PNG. */
    fun png(): ByteArray = encodePng(size, size, pixels)

    /** The "uv" object of the mesh file: the layout without the picture. */
    fun toJson(): Map<String, Any?> = linkedMapOf(
        "size" to size,
        "sig" to sig,
        "faces" to uv.map { f -> f.map { Math.round(it * 10000.0) / 10000.0 } }
    )

    /** A short line for mesh_info and the editor. */
    fun line(): String = "texture: ${size} x $size picture, ${uv.size} faces unwrapped"

    class Hit(val face: Int, val u: Float, val v: Float)

    class Decoded(val w: Int, val h: Int, val pixels: IntArray)

    companion object {
        val SIZES = listOf(128, 256, 512)
        const val DEFAULT_SIZE = 256
        private const val PAD = 2
        private val GREY: Int = 0xFF808080.toInt()

        fun pngPath(meshPath: String): String = meshPath.removeSuffix(MeshJson.SUFFIX) + ".paint.png"

        /** Made from the number of faces, the corners of each face and its part, not from the points: moving points keeps it. */
        fun signature(mesh: EditMesh): Int {
            var h = 17
            h = h * 31 + mesh.faces.size
            for (f in mesh.faces) {
                h = h * 31 + f.ids.size
                h = h * 31 + f.part
            }
            return h
        }

        /** A picture of one grey for a layout that has no picture file. */
        fun blank(sig: Int, uv: List<FloatArray>, size: Int): MeshTex = MeshTex(sig, uv, size, IntArray(size * size) { GREY })

        /** Reads the "uv" object of a mesh file. [pixels] is the decoded picture (the size must be the same) or null for a grey one. */
        fun fromJson(raw: Any?, pixels: Decoded?): MeshTex? {
            if (raw == null) return null
            val o = raw as? Map<*, *> ?: throw IllegalArgumentException("\"uv\" must be an object")
            val size = (o["size"] as? Number)?.toInt() ?: throw IllegalArgumentException("\"uv\" has no \"size\"")
            require(size in 16..2048) { "\"uv\" size must be from 16 to 2048" }
            val sig = (o["sig"] as? Number)?.toInt() ?: throw IllegalArgumentException("\"uv\" has no \"sig\"")
            val faces = o["faces"] as? List<*> ?: throw IllegalArgumentException("\"uv\" has no \"faces\" list")
            val uv = ArrayList<FloatArray>(faces.size)
            for ((i, f) in faces.withIndex()) {
                val l = f as? List<*> ?: throw IllegalArgumentException("uv of face $i is not a list")
                require(l.size >= 6 && l.size % 2 == 0 && l.all { it is Number }) { "uv of face $i needs pairs of numbers" }
                uv += FloatArray(l.size) { (l[it] as Number).toFloat() }
            }
            val pic = pixels
            return if (pic != null && pic.w == pic.h && pic.w in 16..2048) MeshTex(sig, uv, pic.w, pic.pixels) else blank(sig, uv, size)
        }

        // ------------------------------------------------------------------------------------------------ unwrap

        private class Island(val faces: IntArray, val coords: Array<FloatArray>, val minU: Float, val maxV: Float, val w: Float, val h: Float)

        private fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

        private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

        private fun unit(a: FloatArray): FloatArray {
            val l = sqrt(dot(a, a))
            return if (l < 1e-9f) floatArrayOf(1f, 0f, 0f) else floatArrayOf(a[0] / l, a[1] / l, a[2] / l)
        }

        /**
         * Unwraps [mesh] (the faces the .glb has) into a [size] by [size] picture and paints the face colours into it. Throws
         * [IllegalArgumentException] with the reason when the faces do not fit.
         */
        fun unwrap(mesh: EditMesh, size: Int = DEFAULT_SIZE): MeshTex {
            require(size in SIZES) { "the picture size must be ${SIZES.joinToString(", ")}" }
            val nf = mesh.faces.size
            require(nf > 0) { "the mesh has no faces" }
            val nrm = Array(nf) { mesh.normal(it) }

            // which faces touch along an edge
            val edgeFaces = HashMap<Long, ArrayList<Int>>()
            for (f in 0 until nf) {
                val ids = mesh.faces[f].ids
                for (k in ids.indices) {
                    val a = ids[k]
                    val b = ids[(k + 1) % ids.size]
                    val key = (min(a, b).toLong() shl 32) or max(a, b).toLong()
                    edgeFaces.getOrPut(key) { ArrayList(2) }.add(f)
                }
            }
            val adj = Array(nf) { ArrayList<Int>(4) }
            for (list in edgeFaces.values) if (list.size in 2..4) for (x in list) for (y in list) if (x != y) adj[x].add(y)

            // islands: grow from a face over neighbours that look about the same way
            val islandOf = IntArray(nf) { -1 }
            val islandFaces = ArrayList<IntArray>()
            for (seed in 0 until nf) {
                if (islandOf[seed] >= 0) continue
                val id = islandFaces.size
                val list = ArrayList<Int>()
                val stack = ArrayList<Int>()
                islandOf[seed] = id
                stack.add(seed)
                while (stack.isNotEmpty()) {
                    val f = stack.removeAt(stack.size - 1)
                    list.add(f)
                    for (g in adj[f]) {
                        if (islandOf[g] >= 0 || mesh.faces[g].part != mesh.faces[seed].part) continue
                        if (dot(nrm[f], nrm[g]) < 0.9f || dot(nrm[seed], nrm[g]) < 0.8f) continue
                        islandOf[g] = id
                        stack.add(g)
                    }
                }
                islandFaces.add(list.toIntArray())
            }

            // flatten each island along the normal of its first face
            val islands = ArrayList<Island>(islandFaces.size)
            for (fl in islandFaces) {
                val n = nrm[fl[0]]
                val ax = if (abs(n[1]) < 0.9f) floatArrayOf(0f, 1f, 0f) else floatArrayOf(1f, 0f, 0f)
                val t = unit(cross(ax, n))
                val b = cross(n, t)
                var minU = Float.MAX_VALUE
                var maxU = -Float.MAX_VALUE
                var minV = Float.MAX_VALUE
                var maxV = -Float.MAX_VALUE
                val coords = Array(fl.size) { i ->
                    val ids = mesh.faces[fl[i]].ids
                    val c = FloatArray(ids.size * 2)
                    for (k in ids.indices) {
                        val p = floatArrayOf(mesh.pos[ids[k] * 3], mesh.pos[ids[k] * 3 + 1], mesh.pos[ids[k] * 3 + 2])
                        val u = dot(p, t)
                        val v = dot(p, b)
                        c[k * 2] = u
                        c[k * 2 + 1] = v
                        if (u < minU) minU = u
                        if (u > maxU) maxU = u
                        if (v < minV) minV = v
                        if (v > maxV) maxV = v
                    }
                    c
                }
                islands.add(Island(fl, coords, minU, maxV, max(maxU - minU, 1e-4f), max(maxV - minV, 1e-4f)))
            }

            // 12.2.0 beta 41: xatlas packs the islands. Where it cannot (a plain JVM, too many islands), the rows below do it as before.
            val moves = MeshAtlas.pack(islands.map { isl ->
                val points = ArrayList<Float>()
                for (c in isl.coords) for (k in 0 until c.size / 2) { points.add(c[k * 2] - isl.minU); points.add(isl.maxV - c[k * 2 + 1]) }
                points.toFloatArray()
            }, size, PAD)
            if (moves != null) {
                val uv = ArrayList<FloatArray>(nf)
                for (f in 0 until nf) uv.add(FloatArray(mesh.faces[f].ids.size * 2))
                for ((i, isl) in islands.withIndex()) {
                    val m = moves[i]
                    for ((j, f) in isl.faces.withIndex()) {
                        val c = isl.coords[j]
                        for (k in 0 until c.size / 2) {
                            val x = c[k * 2] - isl.minU
                            val y = isl.maxV - c[k * 2 + 1]
                            uv[f][k * 2] = ((m[0] * x + m[1] * y + m[2]) / size).coerceIn(0f, 1f)
                            uv[f][k * 2 + 1] = ((m[3] * x + m[4] * y + m[5]) / size).coerceIn(0f, 1f)
                        }
                    }
                }
                return painted(mesh, uv, size)
            }

            // pack: rows of islands, the tallest first; the scale goes down until everything fits
            val order = islands.indices.sortedByDescending { islands[it].h }
            var totalArea = 0f
            for (isl in islands) totalArea += isl.w * isl.h
            val place = Array(islands.size) { IntArray(2) }
            fun tryPack(s: Float): Boolean {
                var x = 0
                var y = 0
                var rowH = 0
                for (i in order) {
                    val wpx = ceil(islands[i].w * s).toInt() + 2 * PAD
                    val hpx = ceil(islands[i].h * s).toInt() + 2 * PAD
                    if (wpx > size || hpx > size) return false
                    if (x + wpx > size) { x = 0; y += rowH; rowH = 0 }
                    if (y + hpx > size) return false
                    place[i][0] = x
                    place[i][1] = y
                    x += wpx
                    if (hpx > rowH) rowH = hpx
                }
                return true
            }
            var scale = size / sqrt(max(totalArea, 1e-6f))
            var packed = false
            for (attempt in 0 until 120) {
                if (tryPack(scale)) { packed = true; break }
                scale *= 0.93f
            }
            require(packed) { "the faces do not fit a $size by $size picture: use a bigger picture, or fewer faces" }

            val uv = ArrayList<FloatArray>(nf)
            for (f in 0 until nf) uv.add(FloatArray(mesh.faces[f].ids.size * 2))
            for ((i, isl) in islands.withIndex()) {
                for ((j, f) in isl.faces.withIndex()) {
                    val c = isl.coords[j]
                    val out = uv[f]
                    for (k in 0 until c.size / 2) {
                        val px = place[i][0] + PAD + (c[k * 2] - isl.minU) * scale
                        val py = place[i][1] + PAD + (isl.maxV - c[k * 2 + 1]) * scale
                        out[k * 2] = px / size
                        out[k * 2 + 1] = py / size
                    }
                }
            }
            return painted(mesh, uv, size)
        }

        /** The layout with the colours the faces have now. */
        private fun painted(mesh: EditMesh, uv: List<FloatArray>, size: Int): MeshTex {
            val pixels = IntArray(size * size)
            for (f in mesh.faces.indices) fillFace(pixels, size, uv[f], (0xFF shl 24) or (mesh.faces[f].color and 0xFFFFFF))
            for (i in pixels.indices) if (pixels[i] == 0) pixels[i] = GREY
            return MeshTex(signature(mesh), uv, size, pixels)
        }

        // ------------------------------------------------------------------------------------------------ painting

        private fun edge(ax: Float, ay: Float, bx: Float, by: Float, px: Float, py: Float): Float = (bx - ax) * (py - ay) - (by - ay) * (px - ax)

        private fun inTri(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, px: Float, py: Float): Boolean {
            val e0 = edge(x0, y0, x1, y1, px, py)
            val e1 = edge(x1, y1, x2, y2, px, py)
            val e2 = edge(x2, y2, x0, y0, px, py)
            return (e0 >= -1e-4f && e1 >= -1e-4f && e2 >= -1e-4f) || (e0 <= 1e-4f && e1 <= 1e-4f && e2 <= 1e-4f)
        }

        /** Fills the polygon with the corners [uvf] (u, v pairs, 0 to 1) with [color]; a pixel counts when its middle or one of its corners is inside. */
        fun fillFace(pixels: IntArray, size: Int, uvf: FloatArray, color: Int) {
            val n = uvf.size / 2
            if (n < 3) return
            for (k in 1 until n - 1) {
                val x0 = uvf[0] * size
                val y0 = uvf[1] * size
                val x1 = uvf[k * 2] * size
                val y1 = uvf[k * 2 + 1] * size
                val x2 = uvf[(k + 1) * 2] * size
                val y2 = uvf[(k + 1) * 2 + 1] * size
                val ix0 = max(0, floor(min(x0, min(x1, x2))).toInt())
                val ix1 = min(size - 1, ceil(max(x0, max(x1, x2))).toInt())
                val iy0 = max(0, floor(min(y0, min(y1, y2))).toInt())
                val iy1 = min(size - 1, ceil(max(y0, max(y1, y2))).toInt())
                for (iy in iy0..iy1) for (ix in ix0..ix1) {
                    val cx = ix + 0.5f
                    val cy = iy + 0.5f
                    if (inTri(x0, y0, x1, y1, x2, y2, cx, cy) ||
                        inTri(x0, y0, x1, y1, x2, y2, ix.toFloat(), iy.toFloat()) || inTri(x0, y0, x1, y1, x2, y2, ix + 1f, iy.toFloat()) ||
                        inTri(x0, y0, x1, y1, x2, y2, ix.toFloat(), iy + 1f) || inTri(x0, y0, x1, y1, x2, y2, ix + 1f, iy + 1f)
                    ) pixels[iy * size + ix] = color
                }
            }
        }

        /** A round dab of [color] with the radius [r] pixels at the pixel place (cx, cy). */
        fun dab(pixels: IntArray, size: Int, cx: Float, cy: Float, r: Float, color: Int) {
            val rr = max(r, 0.5f)
            val x0 = max(0, floor(cx - rr).toInt())
            val x1 = min(size - 1, ceil(cx + rr).toInt())
            val y0 = max(0, floor(cy - rr).toInt())
            val y1 = min(size - 1, ceil(cy + rr).toInt())
            val c = (0xFF shl 24) or (color and 0xFFFFFF)
            for (y in y0..y1) for (x in x0..x1) {
                val dx = x + 0.5f - cx
                val dy = y + 0.5f - cy
                if (dx * dx + dy * dy <= rr * rr) pixels[y * size + x] = c
            }
        }

        /** A line of dabs from (u1, v1) to (u2, v2) (0 to 1 of the picture). */
        fun stroke(pixels: IntArray, size: Int, u1: Float, v1: Float, u2: Float, v2: Float, r: Float, color: Int) {
            val x1 = u1 * size
            val y1 = v1 * size
            val x2 = u2 * size
            val y2 = v2 * size
            val dist = sqrt((x2 - x1) * (x2 - x1) + (y2 - y1) * (y2 - y1))
            val steps = max(1, ceil(dist / max(0.5f, r / 2f)).toInt())
            for (i in 0..steps) {
                val k = i.toFloat() / steps
                dab(pixels, size, x1 + (x2 - x1) * k, y1 + (y2 - y1) * k, r, color)
            }
        }

        /** [tex] with the faces [faces] filled with [color]. */
        fun fill(tex: MeshTex, faces: Collection<Int>, color: Int): MeshTex {
            val p = tex.pixels.copyOf()
            val c = (0xFF shl 24) or (color and 0xFFFFFF)
            for (f in faces) if (f in tex.uv.indices) fillFace(p, tex.size, tex.uv[f], c)
            return tex.withPixels(p)
        }

        /** The face under the screen point and the place in the picture that it shows there, or null. [ortho] is the camera's flag. */
        fun hit(mesh: EditMesh, tex: MeshTex, view: MeshView, ortho: Boolean, px: Float, py: Float, faces: List<ProjFace> = MeshScene.visible(mesh, view)): Hit? {
            val tmp = FloatArray(3)
            for (k in faces.indices.reversed()) {
                val pf = faces[k]
                val ids = mesh.faces[pf.index].ids
                val uvf = tex.uv.getOrNull(pf.index) ?: continue
                if (uvf.size != ids.size * 2) continue
                for (j in 1 until ids.size - 1) {
                    val x0 = pf.xs[0]; val y0 = pf.ys[0]
                    val x1 = pf.xs[j]; val y1 = pf.ys[j]
                    val x2 = pf.xs[j + 1]; val y2 = pf.ys[j + 1]
                    val den = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2)
                    if (abs(den) < 1e-6f) continue
                    var l0 = ((y1 - y2) * (px - x2) + (x2 - x1) * (py - y2)) / den
                    var l1 = ((y2 - y0) * (px - x2) + (x0 - x2) * (py - y2)) / den
                    var l2 = 1f - l0 - l1
                    if (l0 < -1e-4f || l1 < -1e-4f || l2 < -1e-4f) continue
                    if (!ortho) {
                        // seen in perspective the screen weights are not the weights on the face: divide by the depth of each corner
                        val z = FloatArray(3)
                        val corner = intArrayOf(0, j, j + 1)
                        var ok = true
                        for (c in 0 until 3) {
                            val v = ids[corner[c]] * 3
                            if (!view.project(mesh.pos[v], mesh.pos[v + 1], mesh.pos[v + 2], tmp)) { ok = false; break }
                            z[c] = max(tmp[2], 0.01f)
                        }
                        if (ok) {
                            val a = l0 / z[0]
                            val b = l1 / z[1]
                            val c = l2 / z[2]
                            val sum = a + b + c
                            if (sum > 1e-12f) { l0 = a / sum; l1 = b / sum; l2 = c / sum }
                        }
                    }
                    val u = uvf[0] * l0 + uvf[j * 2] * l1 + uvf[(j + 1) * 2] * l2
                    val v = uvf[1] * l0 + uvf[j * 2 + 1] * l1 + uvf[(j + 1) * 2 + 1] * l2
                    return Hit(pf.index, u, v)
                }
            }
            return null
        }

        // ------------------------------------------------------------------------------------------------ PNG

        private fun intBytes(v: Int): ByteArray = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

        private fun i32(b: ByteArray, at: Int): Int =
            ((b[at].toInt() and 255) shl 24) or ((b[at + 1].toInt() and 255) shl 16) or ((b[at + 2].toInt() and 255) shl 8) or (b[at + 3].toInt() and 255)

        /** A PNG with colour and alpha, 8 bits each, from ARGB pixels. */
        fun encodePng(w: Int, h: Int, argb: IntArray): ByteArray {
            val raw = ByteArray(h * (w * 4 + 1))
            var at = 0
            for (y in 0 until h) {
                raw[at++] = 0
                for (x in 0 until w) {
                    val c = argb[y * w + x]
                    raw[at++] = (c shr 16).toByte()
                    raw[at++] = (c shr 8).toByte()
                    raw[at++] = c.toByte()
                    raw[at++] = (c ushr 24).toByte()
                }
            }
            val zipped = ByteArrayOutputStream()
            val d = Deflater(Deflater.BEST_SPEED)
            d.setInput(raw)
            d.finish()
            val buf = ByteArray(8192)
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
            chunk("IHDR", intBytes(w) + intBytes(h) + byteArrayOf(8, 6, 0, 0, 0))
            chunk("IDAT", zipped.toByteArray())
            chunk("IEND", ByteArray(0))
            return out.toByteArray()
        }

        private fun paeth(a: Int, b: Int, c: Int): Int {
            val p = a + b - c
            val pa = abs(p - a)
            val pb = abs(p - b)
            val pc = abs(p - c)
            return if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
        }

        /** Reads a PNG of 8 bits, with or without alpha, not interlaced; null for anything else. */
        fun decodePng(b: ByteArray): Decoded? {
            try {
                if (b.size < 40 || b[1].toInt() != 0x50 || b[2].toInt() != 0x4E || b[3].toInt() != 0x47) return null
                var pos = 8
                var w = 0
                var h = 0
                var depth = 0
                var ctype = -1
                var interlace = 0
                val idat = ByteArrayOutputStream()
                loop@ while (pos + 8 <= b.size) {
                    val len = i32(b, pos)
                    val type = String(b, pos + 4, 4, Charsets.US_ASCII)
                    val data = pos + 8
                    if (len < 0 || data + len > b.size) return null
                    when (type) {
                        "IHDR" -> {
                            w = i32(b, data); h = i32(b, data + 4)
                            depth = b[data + 8].toInt() and 255; ctype = b[data + 9].toInt() and 255; interlace = b[data + 12].toInt() and 255
                        }
                        "IDAT" -> idat.write(b, data, len)
                        "IEND" -> break@loop
                    }
                    pos = data + len + 4
                }
                if (w !in 1..2048 || h !in 1..2048 || depth != 8 || interlace != 0 || (ctype != 2 && ctype != 6)) return null
                val bpp = if (ctype == 6) 4 else 3
                val stride = w * bpp
                val expected = h * (stride + 1)
                val raw = ByteArray(expected)
                val inf = Inflater()
                inf.setInput(idat.toByteArray())
                var n = 0
                while (n < expected && !inf.finished()) {
                    val k = inf.inflate(raw, n, expected - n)
                    if (k == 0 && (inf.needsInput() || inf.needsDictionary())) break
                    n += k
                }
                inf.end()
                if (n < expected) return null
                val out = ByteArray(h * stride)
                var rp = 0
                for (y in 0 until h) {
                    val ft = raw[rp++].toInt() and 255
                    val row = y * stride
                    val prev = row - stride
                    for (i in 0 until stride) {
                        val x = raw[rp++].toInt() and 255
                        val a = if (i >= bpp) out[row + i - bpp].toInt() and 255 else 0
                        val up = if (y > 0) out[prev + i].toInt() and 255 else 0
                        val c = if (y > 0 && i >= bpp) out[prev + i - bpp].toInt() and 255 else 0
                        val v = when (ft) {
                            0 -> x
                            1 -> x + a
                            2 -> x + up
                            3 -> x + ((a + up) shr 1)
                            4 -> x + paeth(a, up, c)
                            else -> return null
                        }
                        out[row + i] = v.toByte()
                    }
                }
                val px = IntArray(w * h)
                for (i in px.indices) {
                    val o = i * bpp
                    val r = out[o].toInt() and 255
                    val g = out[o + 1].toInt() and 255
                    val bl = out[o + 2].toInt() and 255
                    val al = if (bpp == 4) out[o + 3].toInt() and 255 else 255
                    px[i] = (al shl 24) or (r shl 16) or (g shl 8) or bl
                }
                return Decoded(w, h, px)
            } catch (e: Exception) {
                return null
            }
        }
    }
}
