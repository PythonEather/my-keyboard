package com.expressive.keyboard

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * 12.2.0 beta 36, PocketLight Model editor: the .glb of a mesh that has animation clips, so a game can play them.
 *
 * The engine plays the clips of a .glb only for a skinned model. A mesh made of parts is therefore written as a rigid skin: every part is a
 * joint (a node, as in MeshGlb), every point of the part belongs to the joint of its part with the weight 1, and the pivot-relative points
 * and an identity bind pose give back the model exactly as it was built. The clips of the editor become glTF animations (translation,
 * rotation and scale of the part nodes), and a scene plays one like any other model clip (anim = { clip = "walk" }). Easing and turns over
 * 100 degrees are written as extra samples, so the game shows what the timeline of the editor shows.
 *
 * A mesh with no clip is written by MeshGlb as before. No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object MeshGlbAnim {
    /** Samples of one track at most. */
    private const val MAX_SAMPLES = 512

    private class Group(val color: Int) {
        val pos = FloatList()
        val nrm = FloatList()
        val idx = IntList()
        val count: Int get() = pos.size / 3
    }

    private class Track(val node: Int, val times: FloatArray, val trans: FloatArray, val rot: FloatArray, val scale: FloatArray)

    private class ClipData(val name: String, val tracks: List<Track>)

    /** The quaternion (x, y, z, w) of a turn of [rx], then [ry], then [rz] degrees: the order MeshMath.rotate and the editor use. */
    fun quat(rx: Float, ry: Float, rz: Float): FloatArray {
        fun one(axis: Int, deg: Float): FloatArray {
            val h = Math.toRadians(deg.toDouble()) / 2.0
            val s = sin(h).toFloat()
            val c = cos(h).toFloat()
            return when (axis) { 0 -> floatArrayOf(s, 0f, 0f, c); 1 -> floatArrayOf(0f, s, 0f, c); else -> floatArrayOf(0f, 0f, s, c) }
        }
        fun mul(a: FloatArray, b: FloatArray): FloatArray = floatArrayOf(
            a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
            a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
            a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
            a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]
        )
        val q = mul(one(2, rz), mul(one(1, ry), one(0, rx)))
        val len = sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3])
        return if (len < 1e-9f) floatArrayOf(0f, 0f, 0f, 1f) else floatArrayOf(q[0] / len, q[1] / len, q[2] / len, q[3] / len)
    }

    /** The times one track is written at: its keys, the start and the end of the clip, and extra samples inside eased or wide turning segments. */
    internal fun timesOf(clip: MeshClip, track: MeshTrack): FloatArray {
        val set = java.util.TreeSet<Float>()
        set.add(0f)
        set.add(clip.duration)
        val keys = track.keys
        for (k in keys) set.add(k.t.coerceIn(0f, clip.duration))
        for (i in 0 until keys.size - 1) {
            val a = keys[i]
            val b = keys[i + 1]
            var turn = 0f
            for (c in 0 until 3) turn = max(turn, abs(b.rot[c] - a.rot[c]))
            val steps = when {
                a.ease != MeshAnim.EASE_LINEAR -> max(4, ceil(turn / 30f).toInt())
                turn > 100f -> ceil(turn / 45f).toInt()
                else -> 1
            }.coerceIn(1, 12)
            for (s in 1 until steps) set.add(a.t + (b.t - a.t) * s / steps)
        }
        val out = ArrayList<Float>()
        for (t in set) if (out.isEmpty() || t - out[out.size - 1] > 0.0005f) out.add(t)
        return out.take(MAX_SAMPLES).toFloatArray()
    }

    fun write(mesh: EditMesh, name: String, clips: List<MeshClip>): ByteArray {
        val parts = mesh.parts
        val groups = Array(parts.size) { LinkedHashMap<Int, Group>() }
        for (f in mesh.faces) {
            val ids = f.ids
            if (ids.size < 3) continue
            val pi = if (f.part in parts.indices) f.part else 0
            val pv = parts[pi]
            val g = groups[pi].getOrPut(f.color) { Group(f.color) }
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
                if (len < 1e-12f) continue
                nx /= len; ny /= len; nz /= len
                val first = g.count
                for (p in intArrayOf(a, b, c)) { g.pos.add3(mesh.pos[p] - pv.px, mesh.pos[p + 1] - pv.py, mesh.pos[p + 2] - pv.pz); g.nrm.add3(nx, ny, nz) }
                g.idx.add(first); g.idx.add(first + 1); g.idx.add(first + 2)
            }
        }
        val used = Array(parts.size) { i -> groups[i].values.filter { it.idx.size > 0 } }
        require(used.any { it.isNotEmpty() }) { "the mesh has no face with an area, so there is nothing to save" }

        val needed = BooleanArray(parts.size)
        for (i in parts.indices) if (used[i].isNotEmpty()) {
            var up = i
            var steps = 0
            while (up != -1 && !needed[up] && steps <= parts.size) { needed[up] = true; up = parts[up].parent; steps++ }
        }
        val nodeOf = IntArray(parts.size) { -1 }
        var nodeCount = 0
        for (i in parts.indices) if (needed[i]) nodeOf[i] = nodeCount++

        // the clips: for every track of a part that is a node, the times and the translation, rotation and scale at each of them
        val clipData = ArrayList<ClipData>()
        for (clip in clips) {
            val tracks = ArrayList<Track>()
            for (tr in clip.tracks) {
                val pi = parts.indexOfFirst { it.name.equals(tr.part, ignoreCase = true) }
                if (pi < 0 || !needed[pi] || tr.keys.isEmpty()) continue
                val p = parts[pi]
                val par = if (p.parent == -1) null else parts[p.parent]
                val rx = p.px - (par?.px ?: 0f)
                val ry = p.py - (par?.py ?: 0f)
                val rz = p.pz - (par?.pz ?: 0f)
                val times = timesOf(clip, tr)
                val trans = FloatArray(times.size * 3)
                val rot = FloatArray(times.size * 4)
                val scale = FloatArray(times.size * 3)
                var prev: FloatArray? = null
                for ((i, t) in times.withIndex()) {
                    val v = MeshAnim.sample(tr, t)
                    trans[i * 3] = rx + v[0]; trans[i * 3 + 1] = ry + v[1]; trans[i * 3 + 2] = rz + v[2]
                    var q = quat(v[3], v[4], v[5])
                    // keep to one side of the sphere, so a turn is played the short way between two samples
                    val pq = prev
                    if (pq != null && pq[0] * q[0] + pq[1] * q[1] + pq[2] * q[2] + pq[3] * q[3] < 0f) q = floatArrayOf(-q[0], -q[1], -q[2], -q[3])
                    prev = q
                    for (c in 0 until 4) rot[i * 4 + c] = q[c]
                    scale[i * 3] = v[6]; scale[i * 3 + 1] = v[7]; scale[i * 3 + 2] = v[8]
                }
                tracks += Track(nodeOf[pi], times, trans, rot, scale)
            }
            if (tracks.isNotEmpty()) clipData += ClipData(clip.name, tracks)
        }

        var binSize = 0
        for (list in used) for (g in list) binSize += g.count * (12 + 12 + 8 + 16) + g.idx.size * 4
        for (c in clipData) for (t in c.tracks) binSize += t.times.size * (4 + 12 + 16 + 12)
        val bin = ByteBuffer.allocate(binSize).order(ByteOrder.LITTLE_ENDIAN)

        val views = ArrayList<Any?>()
        val accessors = ArrayList<Any?>()
        val materials = ArrayList<Any?>()
        val materialOf = HashMap<Int, Int>()
        val prims = ArrayList<Any?>()
        for (pi in parts.indices) {
            for (g in used[pi]) {
                val posOffset = bin.position()
                val posArr = g.pos.toArray()
                for (x in posArr) bin.putFloat(x)
                val nrmOffset = bin.position()
                for (x in g.nrm.toArray()) bin.putFloat(x)
                val idxOffset = bin.position()
                val idxArr = g.idx.toArray()
                for (i in idxArr) bin.putInt(i)
                val jointOffset = bin.position()
                val joint = nodeOf[pi]
                for (i in 0 until g.count) { bin.putShort(joint.toShort()); bin.putShort(0); bin.putShort(0); bin.putShort(0) }
                val weightOffset = bin.position()
                for (i in 0 until g.count) { bin.putFloat(1f); bin.putFloat(0f); bin.putFloat(0f); bin.putFloat(0f) }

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
                views += linkedMapOf<String, Any?>("buffer" to 0, "byteOffset" to jointOffset, "byteLength" to g.count * 8, "target" to 34962)
                views += linkedMapOf<String, Any?>("buffer" to 0, "byteOffset" to weightOffset, "byteLength" to g.count * 16, "target" to 34962)
                val a0 = accessors.size
                accessors += linkedMapOf<String, Any?>("bufferView" to v0, "componentType" to 5126, "count" to g.count, "type" to "VEC3", "min" to mn.toList(), "max" to mx.toList())
                accessors += linkedMapOf<String, Any?>("bufferView" to v0 + 1, "componentType" to 5126, "count" to g.count, "type" to "VEC3")
                accessors += linkedMapOf<String, Any?>("bufferView" to v0 + 2, "componentType" to 5125, "count" to idxArr.size, "type" to "SCALAR")
                accessors += linkedMapOf<String, Any?>("bufferView" to v0 + 3, "componentType" to 5123, "count" to g.count, "type" to "VEC4")
                accessors += linkedMapOf<String, Any?>("bufferView" to v0 + 4, "componentType" to 5126, "count" to g.count, "type" to "VEC4")
                val mat = materialOf.getOrPut(g.color) {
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
                    materials.size - 1
                }
                prims += linkedMapOf<String, Any?>(
                    "attributes" to linkedMapOf<String, Any?>("POSITION" to a0, "NORMAL" to a0 + 1, "JOINTS_0" to a0 + 3, "WEIGHTS_0" to a0 + 4),
                    "indices" to a0 + 2, "material" to mat, "mode" to 4
                )
            }
        }
        val meshes = listOf(linkedMapOf<String, Any?>("name" to name, "primitives" to prims))

        // the part nodes (the joints), then one node that holds the mesh and the skin
        val nodes = ArrayList<Any?>()
        val roots = ArrayList<Int>()
        val joints = ArrayList<Int>()
        for (i in parts.indices) {
            if (!needed[i]) continue
            val p = parts[i]
            val node = linkedMapOf<String, Any?>("name" to p.name)
            val par = if (p.parent == -1) null else parts[p.parent]
            val tx = p.px - (par?.px ?: 0f)
            val ty = p.py - (par?.py ?: 0f)
            val tz = p.pz - (par?.pz ?: 0f)
            if (tx != 0f || ty != 0f || tz != 0f) node["translation"] = listOf(tx.toDouble(), ty.toDouble(), tz.toDouble())
            val kids = parts.indices.filter { needed[it] && parts[it].parent == i }.map { nodeOf[it] }
            if (kids.isNotEmpty()) node["children"] = kids
            nodes += node
            joints += nodeOf[i]
            if (p.parent == -1) roots += nodeOf[i]
        }
        roots += nodes.size
        nodes += linkedMapOf<String, Any?>("name" to name + "_mesh", "mesh" to 0, "skin" to 0)

        // the animations
        val animations = ArrayList<Any?>()
        for (c in clipData) {
            val samplers = ArrayList<Any?>()
            val channels = ArrayList<Any?>()
            for (t in c.tracks) {
                val n = t.times.size
                val inOffset = bin.position()
                for (x in t.times) bin.putFloat(x)
                val trOffset = bin.position()
                for (x in t.trans) bin.putFloat(x)
                val rotOffset = bin.position()
                for (x in t.rot) bin.putFloat(x)
                val scOffset = bin.position()
                for (x in t.scale) bin.putFloat(x)
                val v0 = views.size
                views += linkedMapOf<String, Any?>("buffer" to 0, "byteOffset" to inOffset, "byteLength" to n * 4)
                views += linkedMapOf<String, Any?>("buffer" to 0, "byteOffset" to trOffset, "byteLength" to n * 12)
                views += linkedMapOf<String, Any?>("buffer" to 0, "byteOffset" to rotOffset, "byteLength" to n * 16)
                views += linkedMapOf<String, Any?>("buffer" to 0, "byteOffset" to scOffset, "byteLength" to n * 12)
                val a0 = accessors.size
                accessors += linkedMapOf<String, Any?>("bufferView" to v0, "componentType" to 5126, "count" to n, "type" to "SCALAR", "min" to listOf(t.times[0]), "max" to listOf(t.times[n - 1]))
                accessors += linkedMapOf<String, Any?>("bufferView" to v0 + 1, "componentType" to 5126, "count" to n, "type" to "VEC3")
                accessors += linkedMapOf<String, Any?>("bufferView" to v0 + 2, "componentType" to 5126, "count" to n, "type" to "VEC4")
                accessors += linkedMapOf<String, Any?>("bufferView" to v0 + 3, "componentType" to 5126, "count" to n, "type" to "VEC3")
                for ((k, path) in listOf("translation", "rotation", "scale").withIndex()) {
                    val s = samplers.size
                    samplers += linkedMapOf<String, Any?>("input" to a0, "output" to a0 + 1 + k, "interpolation" to "LINEAR")
                    channels += linkedMapOf<String, Any?>("sampler" to s, "target" to linkedMapOf<String, Any?>("node" to t.node, "path" to path))
                }
            }
            animations += linkedMapOf<String, Any?>("name" to c.name, "samplers" to samplers, "channels" to channels)
        }

        val root = linkedMapOf<String, Any?>(
            "asset" to linkedMapOf<String, Any?>("version" to "2.0", "generator" to "PocketLight mesh editor"),
            "scene" to 0,
            "scenes" to listOf(linkedMapOf<String, Any?>("nodes" to roots)),
            "nodes" to nodes,
            "skins" to listOf(linkedMapOf<String, Any?>("joints" to joints)),
            "meshes" to meshes,
            "materials" to materials,
            "accessors" to accessors,
            "bufferViews" to views,
            "buffers" to listOf(linkedMapOf<String, Any?>("byteLength" to binSize))
        )
        if (animations.isNotEmpty()) root["animations"] = animations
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
