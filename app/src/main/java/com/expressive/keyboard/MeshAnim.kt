package com.expressive.keyboard

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * 12.2.0 beta 35, PocketLight Model editor: clips and keyframes on parts.
 *
 * A clip is a named animation of one mesh: a length in seconds, a loop flag and, for some of the parts, a track of keyframes. A keyframe is a
 * time and a pose of the part: how far it moved from where it stands (pos), how far it turned round its pivot in degrees (rot, x then y then
 * z, the same order as the Turn buttons) and how much it grew (scale). Between two keys every number slides in a straight line; before the
 * first key and after the last the part holds that pose. A part that has no track stays where it is.
 *
 * A part carries the parts that sit on it (their parent), so a turret on a hull follows the hull and also turns by its own keys.
 *
 * The clips are kept in the mesh file (models/<name>.mesh.json, the "clips" list) and are shown by the editor's timeline and by the MCP tools.
 * They are not in the .glb yet: playing a clip in a game needs an engine change (a later beta).
 *
 * No Android classes here, so it is unit-testable on a plain JVM.
 */
/** [ease] is how the part moves from this key to the next one: a number of [MeshAnim.EASES]. */
internal class MeshKey(val t: Float, val pos: FloatArray, val rot: FloatArray, val scale: FloatArray, val ease: Int = 0)

internal class MeshTrack(val part: String, val keys: List<MeshKey>)

internal class MeshClip(val name: String, val duration: Float, val loop: Boolean, val tracks: List<MeshTrack>) {
    fun trackOf(part: String): MeshTrack? = tracks.firstOrNull { it.part.equals(part, ignoreCase = true) }

    val keyCount: Int get() = tracks.sumOf { it.keys.size }

    fun withTracks(t: List<MeshTrack>): MeshClip = MeshClip(name, duration, loop, t)
}

internal object MeshAnim {
    const val MAX_CLIPS = 16
    const val MAX_KEYS = 64
    const val MAX_DURATION = 60f
    const val MIN_DURATION = 0.1f

    /** Two keys closer than this many seconds are the same key. */
    const val SAME = 0.01f

    /** 12.2.0 beta 38: the easing of a segment. step holds the pose until the next key. */
    val EASES = listOf("linear", "smooth", "in", "out", "step")

    fun eased(ease: Int, k: Float): Float = when (ease) {
        1 -> k * k * (3f - 2f * k)
        2 -> k * k
        3 -> k * (2f - k)
        4 -> if (k >= 1f) 1f else 0f
        else -> k
    }

    /** The key of [part] at [t] (within [SAME]), or null. */
    fun keyAt(clip: MeshClip, part: String, t: Float): MeshKey? = clip.trackOf(part)?.keys?.firstOrNull { abs(it.t - t) <= SAME }

    /** The clip with the easing of the key at [t] changed; the same clip when there is no key there. */
    fun setEase(clip: MeshClip, part: String, t: Float, ease: Int): MeshClip {
        val old = clip.trackOf(part) ?: return clip
        val hit = keyAt(clip, part, t) ?: return clip
        val keys = old.keys.map { if (it === hit) MeshKey(it.t, it.pos, it.rot, it.scale, ease.coerceIn(0, EASES.size - 1)) else it }
        return clip.withTracks(clip.tracks.map { if (it === old) MeshTrack(old.part, keys) else it })
    }

    /** A pose seen in a mirror across the plane x = 0: what the part on the other side does. */
    fun mirrorPose(v: FloatArray): FloatArray = floatArrayOf(-v[0], v[1], v[2], v[3], -v[4], -v[5], v[6], v[7], v[8])

    val REST = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 1f, 1f, 1f)

    fun cleanName(raw: String): String = raw.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').take(24)

    fun freeName(clips: List<MeshClip>, wanted: String): String {
        val base = cleanName(wanted).ifEmpty { "clip" }
        if (clips.none { it.name.equals(base, ignoreCase = true) }) return base
        var n = 2
        while (clips.any { it.name.equals("$base$n", ignoreCase = true) }) n++
        return "$base$n"
    }

    fun find(clips: List<MeshClip>, name: String): Int = clips.indexOfFirst { it.name.equals(name, ignoreCase = true) }

    /** The pose of a track at time [t] as 9 numbers: pos x y z, rot x y z, scale x y z. [REST] when the track has no key. */
    fun sample(track: MeshTrack?, t: Float): FloatArray {
        val keys = track?.keys
        if (keys == null || keys.isEmpty()) return REST.copyOf()
        if (t <= keys[0].t) return flat(keys[0])
        val last = keys[keys.size - 1]
        if (t >= last.t) return flat(last)
        var i = 0
        while (i + 1 < keys.size && keys[i + 1].t <= t) i++
        val a = keys[i]
        val b = keys[i + 1]
        val span = b.t - a.t
        val k = if (span < 1e-6f) 0f else eased(a.ease, ((t - a.t) / span).coerceIn(0f, 1f))
        val fa = flat(a)
        val fb = flat(b)
        return FloatArray(9) { fa[it] + (fb[it] - fa[it]) * k }
    }

    private fun flat(k: MeshKey): FloatArray = floatArrayOf(k.pos[0], k.pos[1], k.pos[2], k.rot[0], k.rot[1], k.rot[2], k.scale[0], k.scale[1], k.scale[2])

    private fun key(t: Float, v: FloatArray, ease: Int): MeshKey = MeshKey(t, floatArrayOf(v[0], v[1], v[2]), floatArrayOf(v[3], v[4], v[5]), floatArrayOf(v[6], v[7], v[8]), ease)

    /** The clip with a key for [part] at [t] (a key that is already there, within [SAME], is replaced). [v] is 9 numbers like [sample] gives. */
    fun setKey(clip: MeshClip, part: String, t: Float, v: FloatArray): MeshClip {
        require(v.size == 9 && v.all { !it.isNaN() && !it.isInfinite() }) { "a pose is nine finite numbers" }
        require(v[6] > 0f && v[7] > 0f && v[8] > 0f) { "a scale must be more than 0" }
        val time = t.coerceIn(0f, clip.duration)
        val old = clip.trackOf(part)
        val keys = (old?.keys ?: emptyList()).filter { abs(it.t - time) > SAME }.toMutableList()
        require(keys.size < MAX_KEYS) { "a track holds at most $MAX_KEYS keys" }
        keys += key(time, v, keyAt(clip, part, time)?.ease ?: 0)
        keys.sortBy { it.t }
        val track = MeshTrack(old?.part ?: part, keys)
        val tracks = if (old == null) clip.tracks + track else clip.tracks.map { if (it === old) track else it }
        return clip.withTracks(tracks)
    }

    /** The clip without the key of [part] at [t] (within [SAME]); a track with no keys is dropped. Same clip when there is no such key. */
    fun deleteKey(clip: MeshClip, part: String, t: Float): MeshClip {
        val old = clip.trackOf(part) ?: return clip
        val keys = old.keys.filter { abs(it.t - t) > SAME }
        if (keys.size == old.keys.size) return clip
        return clip.withTracks(if (keys.isEmpty()) clip.tracks.filter { it !== old } else clip.tracks.map { if (it === old) MeshTrack(old.part, keys) else it })
    }

    fun clearTrack(clip: MeshClip, part: String): MeshClip {
        val old = clip.trackOf(part) ?: return clip
        return clip.withTracks(clip.tracks.filter { it !== old })
    }

    /** A new length: keys after it are dropped (a key at the old end moves to the new end). */
    fun withDuration(clip: MeshClip, seconds: Float): MeshClip {
        val d = seconds.coerceIn(MIN_DURATION, MAX_DURATION)
        val tracks = clip.tracks.map { tr ->
            val moved = tr.keys.map { if (it.t > d) MeshKey(d, it.pos, it.rot, it.scale, it.ease) else it }
            // keys that landed on the same time after the cut: the later one wins
            val out = ArrayList<MeshKey>()
            for (k in moved) { if (out.isNotEmpty() && abs(out.last().t - k.t) <= SAME) out[out.size - 1] = k else out += k }
            MeshTrack(tr.part, out)
        }
        return MeshClip(clip.name, d, clip.loop, tracks)
    }

    /** The time inside the clip: a looping clip wraps round, the others stop at the end. */
    fun wrap(clip: MeshClip, t: Float): Float {
        if (clip.duration <= 0f) return 0f
        return if (clip.loop) { val r = t % clip.duration; if (r < 0f) r + clip.duration else r } else t.coerceIn(0f, clip.duration)
    }

    // ------------------------------------------------------------------------------------------------ posing

    /** A 3 by 3 matrix (row by row) and a shift: x becomes m x + s. */
    private class Aff(val m: FloatArray, val s: FloatArray) {
        fun apply(x: Float, y: Float, z: Float, out: FloatArray) {
            out[0] = m[0] * x + m[1] * y + m[2] * z + s[0]
            out[1] = m[3] * x + m[4] * y + m[5] * z + s[1]
            out[2] = m[6] * x + m[7] * y + m[8] * z + s[2]
        }

        /** this after [inner]: x goes through [inner] first. */
        fun after(inner: Aff): Aff {
            val r = FloatArray(9)
            for (i in 0 until 3) for (j in 0 until 3) r[i * 3 + j] = m[i * 3] * inner.m[j] + m[i * 3 + 1] * inner.m[3 + j] + m[i * 3 + 2] * inner.m[6 + j]
            val sx = m[0] * inner.s[0] + m[1] * inner.s[1] + m[2] * inner.s[2] + s[0]
            val sy = m[3] * inner.s[0] + m[4] * inner.s[1] + m[5] * inner.s[2] + s[1]
            val sz = m[6] * inner.s[0] + m[7] * inner.s[1] + m[8] * inner.s[2] + s[2]
            return Aff(r, floatArrayOf(sx, sy, sz))
        }
    }

    /** What a pose does to the points of a part: turn and grow round the pivot, then move. */
    private fun local(p: MeshPart, v: FloatArray): Aff {
        // the columns of the turn are the turned unit vectors, so the order of the turns is the one of MeshMath.rotate
        val cx = MeshMath.rotate(1f, 0f, 0f, v[3], v[4], v[5])
        val cy = MeshMath.rotate(0f, 1f, 0f, v[3], v[4], v[5])
        val cz = MeshMath.rotate(0f, 0f, 1f, v[3], v[4], v[5])
        val m = floatArrayOf(
            cx[0] * v[6], cy[0] * v[7], cz[0] * v[8],
            cx[1] * v[6], cy[1] * v[7], cz[1] * v[8],
            cx[2] * v[6], cy[2] * v[7], cz[2] * v[8]
        )
        val sx = p.px - (m[0] * p.px + m[1] * p.py + m[2] * p.pz) + v[0]
        val sy = p.py - (m[3] * p.px + m[4] * p.py + m[5] * p.pz) + v[1]
        val sz = p.pz - (m[6] * p.px + m[7] * p.py + m[8] * p.pz) + v[2]
        return Aff(m, floatArrayOf(sx, sy, sz))
    }

    /**
     * [mesh] in the pose [clip] has at time [t] (the same mesh when [clip] is null). The faces keep their numbers and order; the points are
     * new (a point used by faces of two parts is copied for each part, so the parts can move apart). The parts, pivots and colours stay.
     */
    fun pose(mesh: EditMesh, clip: MeshClip?, t: Float): EditMesh {
        if (clip == null || clip.tracks.isEmpty() || mesh.isEmpty()) return mesh
        val n = mesh.parts.size
        val world = arrayOfNulls<Aff>(n)
        fun worldOf(i: Int, depth: Int): Aff {
            world[i]?.let { return it }
            val p = mesh.parts[i]
            val own = local(p, sample(clip.trackOf(p.name), t))
            val par = p.parent
            val w = if (par in 0 until n && depth < n) worldOf(par, depth + 1).after(own) else own
            world[i] = w
            return w
        }
        val newPos = ArrayList<Float>(mesh.pos.size + 24)
        val seen = HashMap<Long, Int>()
        val faces = ArrayList<MeshFace>(mesh.faces.size)
        val tmp = FloatArray(3)
        for (f in mesh.faces) {
            val pi = if (f.part in 0 until n) f.part else 0
            val w = worldOf(pi, 0)
            val ids = IntArray(f.ids.size)
            for (k in f.ids.indices) {
                val v = f.ids[k]
                val key = v.toLong() * 64L + pi
                ids[k] = seen.getOrPut(key) {
                    w.apply(mesh.pos[v * 3], mesh.pos[v * 3 + 1], mesh.pos[v * 3 + 2], tmp)
                    newPos.add(tmp[0]); newPos.add(tmp[1]); newPos.add(tmp[2])
                    newPos.size / 3 - 1
                }
            }
            faces += MeshFace(ids, f.color, f.part)
        }
        return EditMesh(newPos.toFloatArray(), faces, mesh.parts)
    }

    /** 12.3.0 beta 18: what [pose] does to each part, as three rows of four numbers, so the GPU can move the points itself. */
    fun partRows(mesh: EditMesh, clip: MeshClip, t: Float): Array<FloatArray> {
        val n = mesh.parts.size
        val world = arrayOfNulls<Aff>(n)
        fun worldOf(i: Int, depth: Int): Aff {
            world[i]?.let { return it }
            val p = mesh.parts[i]
            val own = local(p, sample(clip.trackOf(p.name), t))
            val par = p.parent
            val w = if (par in 0 until n && depth < n) worldOf(par, depth + 1).after(own) else own
            world[i] = w
            return w
        }
        return Array(n) { i ->
            val w = worldOf(i, 0)
            floatArrayOf(w.m[0], w.m[1], w.m[2], w.s[0], w.m[3], w.m[4], w.m[5], w.s[1], w.m[6], w.m[7], w.m[8], w.s[2])
        }
    }

    // ------------------------------------------------------------------------------------------------ the file

    private fun round4(v: Float): Double = Math.round(v * 10000.0) / 10000.0

    private fun list3(a: FloatArray): List<Double> = listOf(round4(a[0]), round4(a[1]), round4(a[2]))

    /** The "clips" list of a mesh file. */
    fun toJson(clips: List<MeshClip>): List<Any?> = clips.map { c ->
        linkedMapOf<String, Any?>(
            "name" to c.name, "duration" to round4(c.duration), "loop" to c.loop,
            "tracks" to c.tracks.map { tr ->
                linkedMapOf<String, Any?>(
                    "part" to tr.part,
                    "keys" to tr.keys.map { k ->
                        val m = linkedMapOf<String, Any?>("t" to round4(k.t), "pos" to list3(k.pos), "rot" to list3(k.rot), "scale" to list3(k.scale))
                        if (k.ease != 0) m["ease"] = EASES[k.ease]
                        m
                    }
                )
            }
        )
    }

    private fun three(raw: Any?, def: Float, what: String): FloatArray {
        if (raw == null) return floatArrayOf(def, def, def)
        val l = raw as? List<*>
        require(l != null && l.size == 3 && l.all { it is Number }) { "$what must be [x, y, z]" }
        val out = FloatArray(3) { (l[it] as Number).toFloat() }
        require(out.all { !it.isNaN() && !it.isInfinite() }) { "$what has a bad number" }
        return out
    }

    /** Reads the "clips" of a parsed mesh file ([raw] is null when it has none). A message in the exception says what is wrong. */
    fun fromJson(raw: Any?): List<MeshClip> {
        if (raw == null) return emptyList()
        val list = raw as? List<*> ?: throw IllegalArgumentException("\"clips\" must be a list")
        require(list.size <= MAX_CLIPS) { "a mesh has at most $MAX_CLIPS clips" }
        val out = ArrayList<MeshClip>()
        for ((i, item) in list.withIndex()) {
            val o = item as? Map<*, *> ?: throw IllegalArgumentException("clip $i is not an object")
            val name = cleanName((o["name"] as? String).orEmpty())
            require(name.isNotEmpty()) { "clip $i has no name" }
            require(out.none { it.name.equals(name, ignoreCase = true) }) { "two clips are called \"$name\"" }
            val dur = ((o["duration"] as? Number)?.toFloat() ?: 1f).coerceIn(MIN_DURATION, MAX_DURATION)
            val loop = o["loop"] != false
            val tracks = ArrayList<MeshTrack>()
            val rawTracks = o["tracks"] as? List<*> ?: emptyList<Any?>()
            for ((j, tr) in rawTracks.withIndex()) {
                val to = tr as? Map<*, *> ?: throw IllegalArgumentException("clip \"$name\" track $j is not an object")
                val part = (to["part"] as? String)?.trim().orEmpty()
                require(part.isNotEmpty()) { "clip \"$name\" track $j has no part" }
                val keys = ArrayList<MeshKey>()
                val rawKeys = to["keys"] as? List<*> ?: emptyList<Any?>()
                require(rawKeys.size <= MAX_KEYS) { "clip \"$name\" track \"$part\" has more than $MAX_KEYS keys" }
                for ((q, k) in rawKeys.withIndex()) {
                    val ko = k as? Map<*, *> ?: throw IllegalArgumentException("clip \"$name\" key $q is not an object")
                    val t = (ko["t"] as? Number)?.toFloat() ?: throw IllegalArgumentException("clip \"$name\" key $q has no time \"t\"")
                    val sc = three(ko["scale"], 1f, "scale of key $q")
                    require(sc.all { it > 0f }) { "clip \"$name\" key $q has a scale that is not more than 0" }
                    keys += MeshKey(min(max(t, 0f), dur), three(ko["pos"], 0f, "pos of key $q"), three(ko["rot"], 0f, "rot of key $q"), sc, max(EASES.indexOf(ko["ease"] as? String), 0))
                }
                keys.sortBy { it.t }
                if (keys.isNotEmpty()) tracks += MeshTrack(part, keys)
            }
            out += MeshClip(name, dur, loop, tracks)
        }
        return out
    }

    /** Reads the clips of the text of a `.mesh.json` file; none when the text has no "clips" or cannot be read. */
    fun readClips(text: String): List<MeshClip> = try {
        val root = MiniJson.parse(text.removePrefix("\uFEFF")) as? Map<*, *>
        fromJson(root?.get("clips"))
    } catch (e: IllegalArgumentException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    /** One line for each clip, for mesh_info and the editor. */
    fun lines(clips: List<MeshClip>): List<String> = clips.map { c ->
        String.format(java.util.Locale.US, "clip %s: %.2f s, %s, %d key%s on %s", c.name, c.duration, if (c.loop) "loops" else "plays once", c.keyCount, if (c.keyCount == 1) "" else "s",
            if (c.tracks.isEmpty()) "no part" else c.tracks.joinToString(", ") { it.part })
    }
}
