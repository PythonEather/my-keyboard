package com.expressive.keyboard

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Skeletal animation for the built-in 3D engine (scene3d): a skeleton, animation clips, what an object is playing, joint poses set
 * by a mod, and the joint matrices that move a skinned model. No Android classes in this file, so it is unit-tested on a plain JVM.
 *
 * A model with a skeleton keeps its vertices in the rest (bind) pose. Every frame the engine works out one matrix per joint the
 * vertices use (the "palette"): the joint's world matrix in the current pose times its inverse bind matrix. The GPU then moves
 * each vertex by up to four of those matrices (see Scene3dRenderer). Conventions as everywhere in the engine: right-handed, +Y up,
 * column-major matrices, angles in degrees, quaternions as (x, y, z, w).
 */

/** The clock animations run on. Tests replace it. */
object SceneClock {
    @Volatile
    var nowNs: () -> Long = { System.nanoTime() }
}

/** Quaternion helpers; a quaternion is 4 floats (x, y, z, w) at some offset of an array. */
object Quat {
    fun identity(): FloatArray = floatArrayOf(0f, 0f, 0f, 1f)

    fun normalize(q: FloatArray): FloatArray {
        val n = sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3])
        return if (n < 1e-8f) identity() else floatArrayOf(q[0] / n, q[1] / n, q[2] / n, q[3] / n)
    }

    /** a * b: b is applied first. */
    fun multiply(a: FloatArray, b: FloatArray): FloatArray = floatArrayOf(
        a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
        a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
        a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
        a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]
    )

    fun axisAngle(x: Float, y: Float, z: Float, deg: Float): FloatArray {
        val h = Math.toRadians(deg.toDouble()) / 2.0
        val s = sin(h).toFloat()
        return floatArrayOf(x * s, y * s, z * s, cos(h).toFloat())
    }

    /** The same rotation as Mat4.rotation(x, y, z): yaw · pitch · roll, so the roll is applied first. */
    fun fromEuler(xDeg: Float, yDeg: Float, zDeg: Float): FloatArray {
        val qx = axisAngle(1f, 0f, 0f, xDeg)
        val qy = axisAngle(0f, 1f, 0f, yDeg)
        val qz = axisAngle(0f, 0f, 1f, zDeg)
        return normalize(multiply(qy, multiply(qx, qz)))
    }

    /** Shortest-path spherical interpolation of the quaternions at [a] in [qa] and [b] in [qb], written to [out] at [o]. */
    fun slerp(qa: FloatArray, a: Int, qb: FloatArray, b: Int, t: Float, out: FloatArray, o: Int) {
        var bx = qb[b]; var by = qb[b + 1]; var bz = qb[b + 2]; var bw = qb[b + 3]
        var d = qa[a] * bx + qa[a + 1] * by + qa[a + 2] * bz + qa[a + 3] * bw
        if (d < 0f) { d = -d; bx = -bx; by = -by; bz = -bz; bw = -bw }
        val k0: Float
        val k1: Float
        if (d > 0.9995f) {
            k0 = 1f - t
            k1 = t
        } else {
            val th = acos(d.toDouble().coerceIn(-1.0, 1.0))
            val sn = sin(th)
            k0 = (sin((1.0 - t) * th) / sn).toFloat()
            k1 = (sin(t * th) / sn).toFloat()
        }
        var x = qa[a] * k0 + bx * k1
        var y = qa[a + 1] * k0 + by * k1
        var z = qa[a + 2] * k0 + bz * k1
        var w = qa[a + 3] * k0 + bw * k1
        val n = sqrt(x * x + y * y + z * z + w * w)
        if (n < 1e-8f) { x = 0f; y = 0f; z = 0f; w = 1f } else { x /= n; y /= n; z /= n; w /= n }
        out[o] = x; out[o + 1] = y; out[o + 2] = z; out[o + 3] = w
    }

    /** The rotation part of a column-major matrix with no scale (or with the scale divided out) as a quaternion. */
    fun fromMatrix(m: FloatArray): FloatArray {
        val m00 = m[0]; val m10 = m[1]; val m20 = m[2]
        val m01 = m[4]; val m11 = m[5]; val m21 = m[6]
        val m02 = m[8]; val m12 = m[9]; val m22 = m[10]
        val tr = m00 + m11 + m22
        val q = FloatArray(4)
        if (tr > 0f) {
            val s = 0.5f / sqrt(tr + 1f)
            q[3] = 0.25f / s; q[0] = (m21 - m12) * s; q[1] = (m02 - m20) * s; q[2] = (m10 - m01) * s
        } else if (m00 > m11 && m00 > m22) {
            val s = 2f * sqrt(1f + m00 - m11 - m22)
            q[3] = (m21 - m12) / s; q[0] = 0.25f * s; q[1] = (m01 + m10) / s; q[2] = (m02 + m20) / s
        } else if (m11 > m22) {
            val s = 2f * sqrt(1f + m11 - m00 - m22)
            q[3] = (m02 - m20) / s; q[0] = (m01 + m10) / s; q[1] = 0.25f * s; q[2] = (m12 + m21) / s
        } else {
            val s = 2f * sqrt(1f + m22 - m00 - m11)
            q[3] = (m10 - m01) / s; q[0] = (m02 + m20) / s; q[1] = (m12 + m21) / s; q[2] = 0.25f * s
        }
        return normalize(q)
    }
}

/** One animated property of one joint: its keyframes. */
class AnimChannel(
    /** Index in the skeleton's nodes. */
    val joint: Int,
    /** [T] translation (3 numbers per key), [R] rotation (quaternion, 4), [S] scale (3). */
    val path: Int,
    val times: FloatArray,
    /** STEP and LINEAR: comps per key; CUBIC: 3 × comps per key (in-tangent, value, out-tangent), as in glTF. */
    val values: FloatArray,
    val interp: Int
) {
    companion object {
        const val T = 0
        const val R = 1
        const val S = 2
        const val STEP = 0
        const val LINEAR = 1
        const val CUBIC = 2
    }

    val comps: Int get() = if (path == R) 4 else 3
}

class AnimClip(val name: String, val channels: List<AnimChannel>) {
    /** Seconds: the time of the last keyframe of any channel. */
    val duration: Float = channels.maxOfOrNull { it.times.lastOrNull() ?: 0f } ?: 0f
}

/**
 * The bones of a model: the node tree of the file (parents always come before their children) and the palette, the joints that
 * vertices are attached to. Rotations are quaternions.
 */
class Skeleton(
    val names: Array<String>,
    /** Index of the parent node, -1 for a root. Always smaller than the node's own index. */
    val parent: IntArray,
    val restT: FloatArray,
    val restR: FloatArray,
    val restS: FloatArray,
    /** For each palette entry: the node whose world matrix moves it. */
    val palette: IntArray,
    /** 16 numbers per palette entry. */
    val inverseBind: FloatArray,
    /** Applied after skinning: what `rotate`, `center`, `fit` and `scale` of the model's options did. */
    val bake: FloatArray = Mat4.identity()
) {
    val size: Int get() = names.size
    val paletteSize: Int get() = palette.size

    private val byName: HashMap<String, Int> by lazy {
        val m = HashMap<String, Int>()
        for (i in names.indices) m.putIfAbsent(names[i], i)
        m
    }

    fun indexOf(name: String): Int = byName[name] ?: -1

    fun withBake(m: FloatArray): Skeleton = Skeleton(names, parent, restT, restR, restS, palette, inverseBind, Mat4.multiply(m, bake))

    val hasBake: Boolean
        get() {
            val id = Mat4.identity()
            for (i in 0 until 16) if (abs(bake[i] - id[i]) > 1e-7f) return true
            return false
        }

    companion object {
        /** More palette entries than this and a model is drawn in its rest pose (a phone's vertex shader has to hold them all). */
        const val MAX_PALETTE = 64
        const val MAX_NODES = 2048
    }
}

/** What a mod sets on one joint of an object: added to the animation (the default) or replacing it (`mode: "set"`). */
class JointPose(
    var rot: FloatArray? = null,
    var pos: FloatArray? = null,
    var scale: FloatArray? = null,
    var absolute: Boolean = false
) {
    fun copy() = JointPose(rot?.copyOf(), pos?.copyOf(), scale?.copyOf(), absolute)

    val isEmpty: Boolean get() = rot == null && pos == null && scale == null

    fun apply(m: Map<*, *>) {
        if (m.containsKey("rot")) rot = (m["rot"] as? List<*>)?.let { SceneValues.vec3(it, floatArrayOf(0f, 0f, 0f)) }
        if (m.containsKey("pos")) pos = (m["pos"] as? List<*>)?.let { SceneValues.vec3(it, floatArrayOf(0f, 0f, 0f)) }
        if (m.containsKey("scale")) scale = m["scale"]?.let { SceneValues.vec3(it, floatArrayOf(1f, 1f, 1f), spread = true) }
        if (m.containsKey("mode")) absolute = m["mode"] == "set"
    }

    companion object {
        const val MAX_POSES = 64
    }
}

/** A clip being played: the time at [nowNs] is [offset] + seconds since [startNs] × [speed]. */
class ClipPlay(val clip: String, val speed: Float, val loop: Boolean, val startNs: Long, val offset: Float) {
    fun timeAt(nowNs: Long): Float = offset + (nowNs - startNs) / 1_000_000_000f * speed

    /** 12.3.0 beta 62: the length of the clip, written by the drawing thread once it has looked at it; below 0 while not known. */
    @Volatile var duration = -1f

    /** [timeAt], but a clip that plays once does not run on past its ends, so turning it round starts at once. */
    fun settledTimeAt(nowNs: Long): Float {
        val t = timeAt(nowNs)
        val d = duration
        return if (!loop && d > 0f) t.coerceIn(0f, d) else t
    }
}

/** What an object is playing: the current clip and, while it fades into it, the one before. */
class AnimPlayState {
    var cur: ClipPlay? = null
    var prev: ClipPlay? = null
    var fadeStartNs = 0L

    /** 12.1.0 beta 77: the state machine of this object (`anim = { machine = {...} }`), or null. Shared by copies of this state on purpose. */
    @Volatile internal var machine: AnimMachine? = null

    /** Seconds the last change of clip takes to fade. */
    var fade = 0.2f

    fun copy(): AnimPlayState = AnimPlayState().also {
        it.cur = cur
        it.prev = prev
        it.fadeStartNs = fadeStartNs
        it.fade = fade
        it.machine = machine
    }

    /** 0..1: how far the change from [prev] to [cur] has got. 1 when nothing fades. */
    fun fadeProgress(nowNs: Long): Float {
        if (prev == null) return 1f
        if (fade <= 0f) return 1f
        return ((nowNs - fadeStartNs) / 1_000_000_000f / fade).coerceIn(0f, 1f)
    }

    /**
     * What a mod's `anim` field means: a clip name, `{ clip, speed, loop, time, fade }`, or `null` / `false` to stop.
     * The same clip again does not restart it; changing only speed, loop or time keeps the pose where it is.
     */
    fun apply(v: Any?, nowNs: Long) {
        if (v == null || v == false) {
            machine = null
            stop(nowNs)
            return
        }
        val m: Map<*, *> = when (v) {
            is String -> mapOf("clip" to v)
            is Map<*, *> -> v
            else -> return
        }
        if (m.containsKey("machine")) {
            val def = m["machine"]
            machine = if (def is Map<*, *>) AnimMachine(AnimMachineParser.parse(def)) else null
        }
        val mach = machine
        if (mach != null) {
            if (m.containsKey("params") || m.containsKey("trigger") || m.containsKey("weights")) mach.applyPatch(m)
            // with a machine the clip keys are not used (set `machine = false` to go back to plain clips)
            return
        }
        if (m.containsKey("fade")) fade = SceneValues.num(m["fade"], fade).coerceIn(0f, 10f)
        val c = cur
        val name = (m["clip"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: c?.clip ?: return
        val time = if (m.containsKey("time")) SceneValues.num(m["time"], 0f) else null
        if (c == null || c.clip != name) {
            val speed = if (m.containsKey("speed")) SceneValues.num(m["speed"], 1f).coerceIn(-100f, 100f) else 1f
            val loop = if (m.containsKey("loop")) m["loop"] != false else true
            prev = c
            fadeStartNs = nowNs
            cur = ClipPlay(name, speed, loop, nowNs, time ?: 0f)
        } else {
            val speed = if (m.containsKey("speed")) SceneValues.num(m["speed"], c.speed).coerceIn(-100f, 100f) else c.speed
            val loop = if (m.containsKey("loop")) m["loop"] != false else c.loop
            if (time != null || speed != c.speed || loop != c.loop) cur = ClipPlay(name, speed, loop, nowNs, time ?: c.settledTimeAt(nowNs))
        }
    }

    private fun stop(nowNs: Long) {
        val c = cur ?: return
        prev = c
        cur = null
        fadeStartNs = nowNs
    }

    /** True while the pose still changes by itself, so the layer must keep drawing frames. */
    fun isMoving(nowNs: Long, clips: Map<String, AnimClip>): Boolean {
        machine?.let { return it.isMoving(clips) }
        if (prev != null && fadeProgress(nowNs) < 1f) return true
        val c = cur ?: return false
        if (c.speed == 0f) return false
        val clip = clips[c.clip] ?: return false
        c.duration = clip.duration
        if (clip.duration <= 0f) return false
        if (c.loop) return true
        val t = c.timeAt(nowNs)
        return if (c.speed > 0f) t < clip.duration else t > 0f
    }
}

object Skinning {
    /** The clip's value for every channel at time [t], written over [outT], [outR] and [outS] (the joints it does not animate are left alone). */
    fun sample(clip: AnimClip, t: Float, loop: Boolean, outT: FloatArray, outR: FloatArray, outS: FloatArray) {
        val d = clip.duration
        val time = when {
            d <= 0f -> 0f
            loop -> (t - floor(t / d) * d).let { if (it.isNaN()) 0f else it }
            else -> t.coerceIn(0f, d)
        }
        for (ch in clip.channels) {
            val n = ch.times.size
            if (n == 0) continue
            val comps = ch.comps
            val out = when (ch.path) { AnimChannel.T -> outT; AnimChannel.R -> outR; else -> outS }
            val o = ch.joint * comps
            if (o + comps > out.size) continue
            val per = if (ch.interp == AnimChannel.CUBIC) comps * 3 else comps
            // the key at or before [time]
            var lo = 0
            var hi = n - 1
            while (lo < hi) {
                val mid = (lo + hi + 1) ushr 1
                if (ch.times[mid] <= time) lo = mid else hi = mid - 1
            }
            if (time <= ch.times[0] || n == 1) { read(ch, 0, per, comps, out, o); continue }
            if (lo >= n - 1) { read(ch, n - 1, per, comps, out, o); continue }
            val t0 = ch.times[lo]
            val t1 = ch.times[lo + 1]
            val dt = t1 - t0
            val s = if (dt > 1e-9f) (time - t0) / dt else 0f
            when (ch.interp) {
                AnimChannel.STEP -> read(ch, lo, per, comps, out, o)
                AnimChannel.LINEAR -> {
                    if (ch.path == AnimChannel.R) Quat.slerp(ch.values, lo * per, ch.values, (lo + 1) * per, s, out, o)
                    else for (c in 0 until comps) out[o + c] = ch.values[lo * per + c] + (ch.values[(lo + 1) * per + c] - ch.values[lo * per + c]) * s
                }
                else -> {
                    val s2 = s * s
                    val s3 = s2 * s
                    val h00 = 2f * s3 - 3f * s2 + 1f
                    val h10 = s3 - 2f * s2 + s
                    val h01 = -2f * s3 + 3f * s2
                    val h11 = s3 - s2
                    val v = FloatArray(comps)
                    for (c in 0 until comps) {
                        val p0 = ch.values[lo * per + comps + c]
                        val m0 = ch.values[lo * per + 2 * comps + c] * dt
                        val p1 = ch.values[(lo + 1) * per + comps + c]
                        val m1 = ch.values[(lo + 1) * per + c] * dt
                        v[c] = h00 * p0 + h10 * m0 + h01 * p1 + h11 * m1
                    }
                    if (ch.path == AnimChannel.R) { val q = Quat.normalize(v); for (c in 0 until 4) out[o + c] = q[c] }
                    else for (c in 0 until comps) out[o + c] = v[c]
                }
            }
        }
    }

    /** The value of key [k] (for CUBIC the middle one of its three). */
    private fun read(ch: AnimChannel, k: Int, per: Int, comps: Int, out: FloatArray, o: Int) {
        val base = k * per + (if (ch.interp == AnimChannel.CUBIC) comps else 0)
        for (c in 0 until comps) out[o + c] = ch.values[base + c]
    }

    /** Matrix of a joint's local pose T · R · S written to [out] at [at]. */
    private fun compose(t: FloatArray, r: FloatArray, s: FloatArray, i: Int, out: FloatArray, at: Int) {
        val x = r[i * 4]; val y = r[i * 4 + 1]; val z = r[i * 4 + 2]; val w = r[i * 4 + 3]
        val sx = s[i * 3]; val sy = s[i * 3 + 1]; val sz = s[i * 3 + 2]
        out[at] = (1f - 2f * (y * y + z * z)) * sx
        out[at + 1] = 2f * (x * y + z * w) * sx
        out[at + 2] = 2f * (x * z - y * w) * sx
        out[at + 3] = 0f
        out[at + 4] = 2f * (x * y - z * w) * sy
        out[at + 5] = (1f - 2f * (x * x + z * z)) * sy
        out[at + 6] = 2f * (y * z + x * w) * sy
        out[at + 7] = 0f
        out[at + 8] = 2f * (x * z + y * w) * sz
        out[at + 9] = 2f * (y * z - x * w) * sz
        out[at + 10] = (1f - 2f * (x * x + y * y)) * sz
        out[at + 11] = 0f
        out[at + 12] = t[i * 3]; out[at + 13] = t[i * 3 + 1]; out[at + 14] = t[i * 3 + 2]; out[at + 15] = 1f
    }

    /** a * b with all three matrices inside arrays (at offsets); [out] must not be [a] or [b]. */
    private fun mul(a: FloatArray, ao: Int, b: FloatArray, bo: Int, out: FloatArray, oo: Int) {
        for (c in 0 until 4) for (r in 0 until 4) {
            var s = 0f
            for (k in 0 until 4) s += a[ao + k * 4 + r] * b[bo + c * 4 + k]
            out[oo + c * 4 + r] = s
        }
    }

    /**
     * The local pose of every node (translation, rotation, scale) for the clips an object plays, a fade between two of them,
     * and the joint poses a mod set on top.
     */
    fun localPose(sk: Skeleton, clips: Map<String, AnimClip>, anim: AnimPlayState, pose: Map<String, JointPose>, nowNs: Long): Triple<FloatArray, FloatArray, FloatArray> {
        val t = sk.restT.copyOf()
        val r = sk.restR.copyOf()
        val s = sk.restS.copyOf()
        val cur = anim.cur
        val prev = anim.prev
        val k = anim.fadeProgress(nowNs)
        val fading = prev != null && k < 1f
        fun play(p: ClipPlay?, ot: FloatArray, orr: FloatArray, os: FloatArray) {
            val clip = p?.let { clips[it.clip] } ?: return
            sample(clip, p.timeAt(nowNs), p.loop, ot, orr, os)
        }
        val mach = anim.machine
        if (mach != null) {
            mach.evaluate(sk, clips, nowNs, t, r, s)
        } else if (fading) {
            val at = sk.restT.copyOf(); val ar = sk.restR.copyOf(); val asc = sk.restS.copyOf()
            play(prev, at, ar, asc)
            play(cur, t, r, s)
            // blend from the old pose (a) to the new one (the arrays t, r, s)
            for (i in t.indices) t[i] = at[i] + (t[i] - at[i]) * k
            for (i in s.indices) s[i] = asc[i] + (s[i] - asc[i]) * k
            for (j in 0 until sk.size) Quat.slerp(ar, j * 4, r, j * 4, k, r, j * 4)
        } else {
            play(cur, t, r, s)
        }
        for ((name, jp) in pose) {
            val j = sk.indexOf(name)
            if (j < 0 || jp.isEmpty) continue
            jp.pos?.let { p ->
                if (jp.absolute) { t[j * 3] = p[0]; t[j * 3 + 1] = p[1]; t[j * 3 + 2] = p[2] }
                else { t[j * 3] += p[0]; t[j * 3 + 1] += p[1]; t[j * 3 + 2] += p[2] }
            }
            jp.rot?.let { e ->
                val q = Quat.fromEuler(e[0], e[1], e[2])
                val base = if (jp.absolute) q else Quat.normalize(Quat.multiply(floatArrayOf(r[j * 4], r[j * 4 + 1], r[j * 4 + 2], r[j * 4 + 3]), q))
                for (c in 0 until 4) r[j * 4 + c] = base[c]
            }
            jp.scale?.let { sc ->
                if (jp.absolute) { s[j * 3] = sc[0]; s[j * 3 + 1] = sc[1]; s[j * 3 + 2] = sc[2] }
                else { s[j * 3] *= sc[0]; s[j * 3 + 1] *= sc[1]; s[j * 3 + 2] *= sc[2] }
            }
        }
        return Triple(t, r, s)
    }

    /** The world matrix of every node (16 numbers each) for a local pose. */
    fun worldMatrices(sk: Skeleton, t: FloatArray, r: FloatArray, s: FloatArray): FloatArray {
        val n = sk.size
        val g = FloatArray(16 * n)
        val local = FloatArray(16)
        for (i in 0 until n) {
            val p = sk.parent[i]
            if (p < 0) compose(t, r, s, i, g, i * 16)
            else { compose(t, r, s, i, local, 0); mul(g, p * 16, local, 0, g, i * 16) }
        }
        return g
    }

    /** One matrix (16 numbers) per palette entry: bake · world matrix of the joint · inverse bind matrix. */
    fun palette(sk: Skeleton, clips: Map<String, AnimClip>, anim: AnimPlayState, pose: Map<String, JointPose>, nowNs: Long): FloatArray {
        val (t, r, s) = localPose(sk, clips, anim, pose, nowNs)
        val g = worldMatrices(sk, t, r, s)
        val out = FloatArray(16 * sk.paletteSize)
        val tmp = FloatArray(16)
        for (e in 0 until sk.paletteSize) {
            mul(g, sk.palette[e] * 16, sk.inverseBind, e * 16, tmp, 0)
            mul(sk.bake, 0, tmp, 0, out, e * 16)
        }
        return out
    }

    /** The palette as the rows of 3 x 4 matrices (12 numbers each), the layout the vertex shader reads. */
    fun packRows(palette: FloatArray): FloatArray {
        val n = palette.size / 16
        val o = FloatArray(n * 12)
        for (e in 0 until n) {
            val m = e * 16
            val w = e * 12
            o[w] = palette[m]; o[w + 1] = palette[m + 4]; o[w + 2] = palette[m + 8]; o[w + 3] = palette[m + 12]
            o[w + 4] = palette[m + 1]; o[w + 5] = palette[m + 5]; o[w + 6] = palette[m + 9]; o[w + 7] = palette[m + 13]
            o[w + 8] = palette[m + 2]; o[w + 9] = palette[m + 6]; o[w + 10] = palette[m + 10]; o[w + 11] = palette[m + 14]
        }
        return o
    }

    /** Moves the vertices of a skinned part by [palette] (what the GPU does), for the CPU preview and for the rest-pose fallback. */
    fun skinPart(part: ModelPart, palette: FloatArray, outPos: FloatArray, outNormal: FloatArray) {
        val jt = part.joints
        val wt = part.weights
        val n = part.vertexCount
        if (jt == null || wt == null) {
            System.arraycopy(part.positions, 0, outPos, 0, n * 3)
            System.arraycopy(part.normals, 0, outNormal, 0, n * 3)
            return
        }
        val entries = palette.size / 16
        for (i in 0 until n) {
            val px = part.positions[i * 3]; val py = part.positions[i * 3 + 1]; val pz = part.positions[i * 3 + 2]
            val nx = part.normals[i * 3]; val ny = part.normals[i * 3 + 1]; val nz = part.normals[i * 3 + 2]
            var ox = 0f; var oy = 0f; var oz = 0f
            var mx = 0f; var my = 0f; var mz = 0f
            for (k in 0 until 4) {
                val w = wt[i * 4 + k]
                if (w <= 0f) continue
                val j = jt[i * 4 + k].toInt()
                if (j < 0 || j >= entries) continue
                val m = j * 16
                ox += w * (palette[m] * px + palette[m + 4] * py + palette[m + 8] * pz + palette[m + 12])
                oy += w * (palette[m + 1] * px + palette[m + 5] * py + palette[m + 9] * pz + palette[m + 13])
                oz += w * (palette[m + 2] * px + palette[m + 6] * py + palette[m + 10] * pz + palette[m + 14])
                mx += w * (palette[m] * nx + palette[m + 4] * ny + palette[m + 8] * nz)
                my += w * (palette[m + 1] * nx + palette[m + 5] * ny + palette[m + 9] * nz)
                mz += w * (palette[m + 2] * nx + palette[m + 6] * ny + palette[m + 10] * nz)
            }
            outPos[i * 3] = ox; outPos[i * 3 + 1] = oy; outPos[i * 3 + 2] = oz
            val len = sqrt(mx * mx + my * my + mz * mz)
            if (len > 1e-12f) { mx /= len; my /= len; mz /= len }
            outNormal[i * 3] = mx; outNormal[i * 3 + 1] = my; outNormal[i * 3 + 2] = mz
        }
    }
}
