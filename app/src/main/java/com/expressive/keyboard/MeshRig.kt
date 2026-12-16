package com.expressive.keyboard

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * 12.2.0 beta 39, PocketLight Model editor: bones.
 *
 * A bone is a name, a head (where it turns round), a tail (where it points to) and a parent bone. The bones of a mesh are a [MeshRig]. Every
 * point of the mesh follows up to four bones: [MeshRig.weights] gives each point the bones nearest to it (the distance to the line from the
 * head to the tail), the nearest one the most. "smooth" says how far a bone's pull reaches over the next one: 0 is hard (a point follows only
 * its nearest bone), 1 is soft. A part can be bound to a bone ("pins"): every point of the part then follows that bone alone, which suits a
 * blocky model (a turret on a bone, a wheel on a bone).
 *
 * Clips animate bones with tracks whose name is "bone:" plus the bone's name (the same keys as the keys of a part: move, turn round the head,
 * scale). With bones the .glb is written as a skin of the bones (see MeshGlbAnim) and the keys of the parts are not written.
 *
 * [MeshExtras] bundles what a mesh carries besides its faces, parts and clips: the picture ([MeshTex]) and the bones. No Android classes here.
 */
internal class MeshBone(val name: String, val head: FloatArray, val tail: FloatArray, val parent: Int = -1)

internal class MeshRig(val bones: List<MeshBone>, val smooth: Float = 0.3f, val pins: Map<String, String> = emptyMap()) {
    /** Up to four bones for each point: the bone numbers and the weights (they add up to 1), four numbers for each point. */
    class Weights(val joints: IntArray, val w: FloatArray)

    fun find(name: String): Int = bones.indexOfFirst { it.name.equals(name, ignoreCase = true) }

    fun withBones(list: List<MeshBone>): MeshRig = MeshRig(list, smooth, pins)

    fun withSmooth(s: Float): MeshRig = MeshRig(bones, s.coerceIn(0f, 1f), pins)

    /** A new bone on the end of the list (a bone of that name that is there is replaced and keeps its place). */
    fun put(b: MeshBone): MeshRig {
        val at = find(b.name)
        if (at >= 0) return withBones(bones.mapIndexed { i, x -> if (i == at) b else x })
        require(bones.size < MAX_BONES) { "a mesh has at most $MAX_BONES bones" }
        return withBones(bones + b)
    }

    /** The rig without bone [i]; its children move up to its parent, and a part bound to it is let go. */
    fun remove(i: Int): MeshRig {
        if (i !in bones.indices) return this
        val gone = bones[i]
        val out = ArrayList<MeshBone>()
        for ((k, b) in bones.withIndex()) {
            if (k == i) continue
            var par = b.parent
            if (par == i) par = gone.parent
            if (par > i) par -= 1
            out.add(MeshBone(b.name, b.head, b.tail, par))
        }
        return MeshRig(out, smooth, pins.filterValues { !it.equals(gone.name, ignoreCase = true) })
    }

    /** Binds [part] to [bone], or lets it go when [bone] is null. */
    fun pin(part: String, bone: String?): MeshRig {
        val p = LinkedHashMap(pins)
        p.keys.removeAll { it.equals(part, ignoreCase = true) }
        if (bone != null) {
            require(find(bone) >= 0) { "there is no bone \"$bone\"" }
            p[part] = bones[find(bone)].name
        }
        return MeshRig(bones, smooth, p)
    }

    // ------------------------------------------------------------------------------------------------ weights

    private fun segmentDistance(px: Float, py: Float, pz: Float, b: MeshBone): Float {
        val ax = b.head[0]; val ay = b.head[1]; val az = b.head[2]
        val dx = b.tail[0] - ax; val dy = b.tail[1] - ay; val dz = b.tail[2] - az
        val len2 = dx * dx + dy * dy + dz * dz
        var t = if (len2 < 1e-10f) 0f else ((px - ax) * dx + (py - ay) * dy + (pz - az) * dz) / len2
        t = t.coerceIn(0f, 1f)
        val cx = ax + dx * t - px
        val cy = ay + dy * t - py
        val cz = az + dz * t - pz
        return sqrt(cx * cx + cy * cy + cz * cz)
    }

    /** The weights of every point of [mesh] (the mesh as it is at rest, the faces the .glb has). */
    fun weights(mesh: EditMesh): Weights {
        val n = mesh.vertexCount
        val nb = bones.size
        val joints = IntArray(n * 4)
        val w = FloatArray(n * 4)
        if (nb == 0) return Weights(joints, w)
        val b = mesh.bounds()
        val extent = max(max(b[3] - b[0], b[4] - b[1]), max(b[5] - b[2], 0.5f))
        val reach = smooth * 0.15f * extent
        // points of a part that is bound to a bone follow that bone alone
        val pinned = IntArray(n) { -1 }
        for (f in mesh.faces) {
            val pn = mesh.parts.getOrNull(f.part)?.name ?: continue
            val bi = pins.entries.firstOrNull { it.key.equals(pn, ignoreCase = true) }?.let { find(it.value) } ?: -1
            if (bi >= 0) for (v in f.ids) pinned[v] = bi
        }
        val d = FloatArray(nb)
        for (v in 0 until n) {
            if (pinned[v] >= 0) { joints[v * 4] = pinned[v]; w[v * 4] = 1f; continue }
            val x = mesh.pos[v * 3]; val y = mesh.pos[v * 3 + 1]; val z = mesh.pos[v * 3 + 2]
            var dmin = Float.MAX_VALUE
            for (i in 0 until nb) { d[i] = segmentDistance(x, y, z, bones[i]); if (d[i] < dmin) dmin = d[i] }
            // the four nearest bones
            val pick = (0 until nb).sortedBy { d[it] }.take(4)
            var sum = 0f
            val raw = FloatArray(pick.size)
            for ((k, i) in pick.withIndex()) {
                raw[k] = if (reach < 1e-6f) (if (d[i] <= dmin + 1e-6f) 1f else 0f) else exp(-(d[i] - dmin) / reach)
                if (raw[k] < 0.02f) raw[k] = 0f
                sum += raw[k]
            }
            if (sum <= 0f) { raw[0] = 1f; sum = 1f }
            for ((k, i) in pick.withIndex()) { joints[v * 4 + k] = i; w[v * 4 + k] = raw[k] / sum }
        }
        return Weights(joints, w)
    }

    // ------------------------------------------------------------------------------------------------ posing

    private fun ident(): FloatArray = FloatArray(16).also { it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f }

    private fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(16)
        for (i in 0 until 4) for (j in 0 until 4) {
            var s = 0f
            for (k in 0 until 4) s += a[i * 4 + k] * b[k * 4 + j]
            r[i * 4 + j] = s
        }
        return r
    }

    private fun trans(x: Float, y: Float, z: Float): FloatArray = ident().also { it[3] = x; it[7] = y; it[11] = z }

    /** Move by (tx, ty, tz), after turning [rot] degrees (x, then y, then z) and growing by [sc]; as a row-major 4 by 4 matrix. */
    private fun trs(tx: Float, ty: Float, tz: Float, rot: FloatArray, sc: FloatArray): FloatArray {
        val q = MeshGlbAnim.quat(rot[0], rot[1], rot[2])
        val x = q[0]; val y = q[1]; val z = q[2]; val w = q[3]
        val r00 = 1f - 2f * (y * y + z * z); val r01 = 2f * (x * y - z * w); val r02 = 2f * (x * z + y * w)
        val r10 = 2f * (x * y + z * w); val r11 = 1f - 2f * (x * x + z * z); val r12 = 2f * (y * z - x * w)
        val r20 = 2f * (x * z - y * w); val r21 = 2f * (y * z + x * w); val r22 = 1f - 2f * (x * x + y * y)
        val m = ident()
        m[0] = r00 * sc[0]; m[1] = r01 * sc[1]; m[2] = r02 * sc[2]; m[3] = tx
        m[4] = r10 * sc[0]; m[5] = r11 * sc[1]; m[6] = r12 * sc[2]; m[7] = ty
        m[8] = r20 * sc[0]; m[9] = r21 * sc[1]; m[10] = r22 * sc[2]; m[11] = tz
        return m
    }

    /** The matrix of each bone that takes a point of the model at rest to its place in the pose [clip] has at time [t] (rest when null). */
    fun skinMatrices(clip: MeshClip?, t: Float): Array<FloatArray> {
        val nb = bones.size
        val world = arrayOfNulls<FloatArray>(nb)
        fun worldOf(i: Int, depth: Int): FloatArray {
            world[i]?.let { return it }
            val b = bones[i]
            val par = b.parent
            val v = MeshAnim.sample(clip?.trackOf(TRACK + b.name), t)
            val ph = if (par in 0 until nb) bones[par].head else null
            val local = trs(
                b.head[0] - (ph?.get(0) ?: 0f) + v[0], b.head[1] - (ph?.get(1) ?: 0f) + v[1], b.head[2] - (ph?.get(2) ?: 0f) + v[2],
                floatArrayOf(v[3], v[4], v[5]), floatArrayOf(v[6], v[7], v[8])
            )
            val w = if (par in 0 until nb && depth < nb) mul(worldOf(par, depth + 1), local) else local
            world[i] = w
            return w
        }
        return Array(nb) { i -> mul(worldOf(i, 0), trans(-bones[i].head[0], -bones[i].head[1], -bones[i].head[2])) }
    }

    /**
     * [mesh] (at rest) with every point moved by its bones in the pose [clip] has at time [t]. The faces keep their numbers. The same mesh when
     * there is no clip or the clip has no key on a bone.
     */
    fun pose(mesh: EditMesh, clip: MeshClip?, t: Float, wt: Weights): EditMesh {
        if (clip == null || bones.isEmpty() || mesh.isEmpty() || clip.tracks.none { it.part.startsWith(TRACK) }) return mesh
        if (wt.w.size != mesh.vertexCount * 4) return mesh
        val sk = skinMatrices(clip, t)
        val out = FloatArray(mesh.pos.size)
        for (v in 0 until mesh.vertexCount) {
            val x = mesh.pos[v * 3]; val y = mesh.pos[v * 3 + 1]; val z = mesh.pos[v * 3 + 2]
            var ox = 0f; var oy = 0f; var oz = 0f
            for (k in 0 until 4) {
                val wk = wt.w[v * 4 + k]
                if (wk <= 0f) continue
                val m = sk[wt.joints[v * 4 + k]]
                ox += wk * (m[0] * x + m[1] * y + m[2] * z + m[3])
                oy += wk * (m[4] * x + m[5] * y + m[6] * z + m[7])
                oz += wk * (m[8] * x + m[9] * y + m[10] * z + m[11])
            }
            out[v * 3] = ox; out[v * 3 + 1] = oy; out[v * 3 + 2] = oz
        }
        return EditMesh(out, mesh.faces, mesh.parts)
    }

    // ------------------------------------------------------------------------------------------------ the file

    private fun round4(v: Float): Double = Math.round(v * 10000.0) / 10000.0

    private fun list3(a: FloatArray): List<Double> = listOf(round4(a[0]), round4(a[1]), round4(a[2]))

    /** The "rig" object of the mesh file. */
    fun toJson(): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>("smooth" to round4(smooth))
        m["bones"] = bones.map { b -> linkedMapOf<String, Any?>("name" to b.name, "head" to list3(b.head), "tail" to list3(b.tail), "parent" to b.parent) }
        if (pins.isNotEmpty()) m["pins"] = LinkedHashMap(pins)
        return m
    }

    /** One line for each bone, for mesh_info and the editor. */
    fun lines(): List<String> {
        val out = ArrayList<String>()
        out.add(String.format(java.util.Locale.US, "%d bone%s, smooth %.2f", bones.size, if (bones.size == 1) "" else "s", smooth))
        for (b in bones) out.add(String.format(java.util.Locale.US, "bone %s: head [%.2f, %.2f, %.2f], tail [%.2f, %.2f, %.2f]%s", b.name, b.head[0], b.head[1], b.head[2], b.tail[0], b.tail[1], b.tail[2], if (b.parent >= 0 && b.parent < bones.size) ", parent ${bones[b.parent].name}" else ""))
        for ((p, b) in pins) out.add("part $p is bound to bone $b")
        return out
    }

    companion object {
        const val MAX_BONES = 32

        /** The name of the track of a bone in a clip: this and the name of the bone. */
        const val TRACK = "bone:"

        fun cleanName(raw: String): String = raw.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').take(24)

        /** A bone name that is not used yet, from [wanted]. */
        fun freeName(rig: MeshRig?, wanted: String): String {
            val base = cleanName(wanted).ifEmpty { "bone" }
            if (rig == null || rig.find(base) < 0) return base
            var n = 2
            while (rig.find("$base$n") >= 0) n++
            return "$base$n"
        }

        private fun three(raw: Any?, what: String): FloatArray {
            val l = raw as? List<*>
            require(l != null && l.size == 3 && l.all { it is Number }) { "$what must be [x, y, z]" }
            val out = FloatArray(3) { (l[it] as Number).toFloat() }
            require(out.all { !it.isNaN() && !it.isInfinite() }) { "$what has a bad number" }
            return out
        }

        /** Reads the "rig" object of a mesh file ([raw] null when there is none). A message in the exception says what is wrong. */
        fun fromJson(raw: Any?): MeshRig? {
            if (raw == null) return null
            val o = raw as? Map<*, *> ?: throw IllegalArgumentException("\"rig\" must be an object")
            val list = o["bones"] as? List<*> ?: throw IllegalArgumentException("\"rig\" has no \"bones\" list")
            require(list.size <= MAX_BONES) { "a mesh has at most $MAX_BONES bones" }
            val out = ArrayList<MeshBone>()
            for ((i, item) in list.withIndex()) {
                val b = item as? Map<*, *> ?: throw IllegalArgumentException("bone $i is not an object")
                val name = cleanName((b["name"] as? String).orEmpty())
                require(name.isNotEmpty()) { "bone $i has no name" }
                require(out.none { it.name.equals(name, ignoreCase = true) }) { "two bones are called \"$name\"" }
                val head = three(b["head"], "head of bone \"$name\"")
                val tail = if (b["tail"] == null) floatArrayOf(head[0], head[1] + 0.5f, head[2]) else three(b["tail"], "tail of bone \"$name\"")
                val par = (b["parent"] as? Number)?.toInt() ?: -1
                require(par == -1 || (par in 0 until list.size && par != i)) { "bone \"$name\" has a parent (number $par) that does not exist" }
                out.add(MeshBone(name, head, tail, par))
            }
            for ((i, b) in out.withIndex()) {
                var up = b.parent
                var steps = 0
                while (up != -1) {
                    require(up != i && steps <= out.size) { "bone \"${b.name}\" sits on itself through its parents" }
                    up = out[up].parent
                    steps++
                }
            }
            val pins = LinkedHashMap<String, String>()
            (o["pins"] as? Map<*, *>)?.forEach { (k, v) ->
                val part = k as? String
                val bone = v as? String
                if (part != null && bone != null && out.any { it.name.equals(bone, ignoreCase = true) }) pins[part] = out.first { it.name.equals(bone, ignoreCase = true) }.name
            }
            val smooth = ((o["smooth"] as? Number)?.toFloat() ?: 0.3f).coerceIn(0f, 1f)
            return MeshRig(out, smooth, pins)
        }
    }
}

/** What a mesh carries besides its faces, parts and clips: the picture with its layout, and the bones. */
internal class MeshExtras(val tex: MeshTex? = null, val rig: MeshRig? = null) {
    val none: Boolean get() = tex == null && (rig == null || rig.bones.isEmpty())

    fun withTex(t: MeshTex?): MeshExtras = MeshExtras(t, rig)

    fun withRig(r: MeshRig?): MeshExtras = MeshExtras(tex, r)

    /** The bones when there are any, else null. */
    val activeRig: MeshRig? get() = rig?.takeIf { it.bones.isNotEmpty() }

    companion object {
        val NONE = MeshExtras()

        /**
         * [stored] with the picture file of the mesh at [meshPath] put in (when there is a picture) or taken out (when there is none and the
         * file is there). Returns the new stored text.
         */
        fun putPicture(stored: String, meshPath: String, extras: MeshExtras): String {
            val png = MeshTex.pngPath(meshPath)
            val tex = extras.tex
            if (tex != null) return PluginPackage.putBytes(stored, png, tex.png(), replace = true)
            return if (PluginPackage.list(stored).any { it.path == png }) PluginPackage.remove(stored, png) else stored
        }

        /** [text] (a .mesh.json) read together with the picture file beside it in [stored]. */
        fun readFrom(stored: String, meshPath: String, text: String): MeshExtras = read(text, PluginPackage.bytes(stored, MeshTex.pngPath(meshPath)))

        /**
         * The picture layout and the bones of the text of a `.mesh.json` file. [png] is the bytes of the picture file beside it, or null.
         * A message in the exception says what is wrong; a file with neither gives [NONE].
         */
        fun read(text: String, png: ByteArray?): MeshExtras {
            val parsed: Map<*, *>? = try { MiniJson.parse(text.removePrefix("\uFEFF")) as? Map<*, *> } catch (e: Exception) { null }
            val root = parsed ?: return NONE
            val rig = MeshRig.fromJson(root["rig"])
            val tex = MeshTex.fromJson(root["uv"], png?.let { MeshTex.decodePng(it) })
            return if (rig == null && tex == null) NONE else MeshExtras(tex, rig)
        }
    }
}
