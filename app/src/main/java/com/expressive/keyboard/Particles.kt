package com.expressive.keyboard

import java.util.Locale
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 12.1.0 beta 77, PocketLight 3D particles. A scene may hold emitters (`particles = { smoke = { rate = 12, ... } }` in a scene patch).
 * The engine moves the particles itself, from pools that are made once; the script only starts, moves and stops emitters, so there is
 * no script call and no garbage per particle.
 *
 * 12.2.0 beta 117: the renderer ([ParticleRenderer]) draws every particle of the scene as a camera-facing quad in one batch (two draw calls:
 * normal blending, then additive), from one built-in picture atlas ([ParticleAtlas]). An emitter can blend additively (`blend = "add"`,
 * with `glow`), play a picture sheet over the life of a particle (`sheet = "smoke" | "fire" | "blast"`), and bounce on a flat floor
 * (`floor`, `bounce`, `friction`).
 *
 * Plain Kotlin with no Android classes, so it runs in the unit tests.
 *
 * Limits, so one bad scene cannot make a cheap phone crawl (the tier numbers are the caps of [ParticleCaps]):
 *  - 16 emitters, 1024 particles each, 3000 particles in a scene at most, whatever the script asks for
 *  - the Low tier takes 128 per emitter, 400 in all and half the spawn rate; Medium 384, 1200 and 80%
 *  - a governor: when the particles cost more than about 2 ms of processor time a frame, the spawn rate is thinned (down to 20%)
 *    and it comes back slowly when the cost falls
 */
internal class ParticleCaps(val perEmitter: Int, val total: Int, val spawnScale: Float) {
    companion object {
        const val HARD_EMITTERS = 16
        const val HARD_PER_EMITTER = 1024
        const val HARD_TOTAL = 3000
        val LOW = ParticleCaps(128, 400, 0.5f)
        val MEDIUM = ParticleCaps(384, 1200, 0.8f)
        val HIGH = ParticleCaps(HARD_PER_EMITTER, HARD_TOTAL, 1f)

        fun forTier(id: String?): ParticleCaps = when (id) { "low" -> LOW; "medium" -> MEDIUM; else -> HIGH }
    }
}

/** The order of the entries is the number the draw buffer and the picture atlas use: new shapes go at the end. */
internal enum class ParticleShape(val id: String) { SOFT("soft"), DISC("disc"), SQUARE("square"), SPARK("spark") }

/** 12.2.0 beta 117: `alpha` is the normal see-through blend; `add` adds the light to what is behind (fire, sparks, glow; works with bloom). */
internal enum class ParticleBlend(val id: String) { ALPHA("alpha"), ADD("add") }

/** 12.2.0 beta 117: a built-in sheet of 16 pictures (4 x 4) that an emitter plays over the life of a particle. NONE: the particle's [ParticleShape]. */
internal enum class ParticleSheet(val id: String) { NONE("none"), SMOKE("smoke"), FIRE("fire"), BLAST("blast");
    val frames: Int get() = if (this == NONE) 1 else ParticleAtlas.GRID * ParticleAtlas.GRID
}

/** What an emitter is told. Fields change one by one when a patch names them. */
internal class ParticleSpec(val name: String) {
    var pos = floatArrayOf(0f, 0f, 0f)
    var jitter = 0f
    var rate = 0f
    var on = true
    var life0 = 1f
    var life1 = 1f
    var speed0 = 1f
    var speed1 = 1f
    var dir = floatArrayOf(0f, 1f, 0f)
    var spread = 20f
    var gravity = 0f
    var drag = 0f
    var size0 = 0.2f
    var size1 = 0.2f
    var color = floatArrayOf(1f, 1f, 1f, 1f)
    /** null: the same colour, fading out. */
    var colorEnd: FloatArray? = null
    var spin0 = 0f
    var spin1 = 0f
    var shape = ParticleShape.SOFT
    var max = 32
    var seed = 0
    /** 12.2.0 beta 117 */
    var blend = ParticleBlend.ALPHA
    /** How much the colour is multiplied for an additive emitter (1 to 8); above 1 the light can reach the bloom threshold. */
    var glow = 1f
    var sheet = ParticleSheet.NONE
    /** 0: the sheet plays once over the life of the particle; above 0: frames a second, looping. */
    var fps = 0f
    /** The height of a flat floor (world y); NaN: no floor. A particle that falls below it is put back on it. */
    var floor = Float.NaN
    /** 0 to 1: the share of the fall speed that comes back up. 0 and the particle stays on the floor. */
    var bounce = 0.4f
    /** 0 to 1: the share of the sideways speed lost at each touch of the floor. */
    var friction = 0.5f
}

/** What the renderer reads: one entry per live particle. */
internal class ParticleDraw(capacity: Int) {
    var n = 0
    val x = FloatArray(capacity)
    val y = FloatArray(capacity)
    val z = FloatArray(capacity)
    val size = FloatArray(capacity)
    val rot = FloatArray(capacity)
    val color = FloatArray(capacity * 4)
    val shape = IntArray(capacity)
    /** 12.2.0 beta 117: [ParticleBlend] number, [ParticleSheet] number and the picture of the sheet (0 for a particle without a sheet). */
    val blend = IntArray(capacity)
    val sheet = IntArray(capacity)
    val frame = IntArray(capacity)
    val capacity: Int get() = x.size
}

internal class Particle3dSystem {
    private class Pool(val cap: Int) {
        var n = 0
        val x = FloatArray(cap); val y = FloatArray(cap); val z = FloatArray(cap)
        val vx = FloatArray(cap); val vy = FloatArray(cap); val vz = FloatArray(cap)
        val age = FloatArray(cap); val life = FloatArray(cap)
        val s0 = FloatArray(cap); val s1 = FloatArray(cap)
        val rot = FloatArray(cap); val spin = FloatArray(cap)
    }

    private class Emitter(val spec: ParticleSpec) {
        var pool = Pool(0)
        var acc = 0f
        var rng = 1
        var pendingBurst = 0
        var spawned = 0L
        var dropped = 0L
        var capNoted = false
    }

    private val emitters = LinkedHashMap<String, Emitter>()
    private var lastNs = 0L
    private val log = ArrayList<String>()
    private var logged = 0

    @Volatile var hasLog = false
        private set

    /** 0.2 to 1: how much of the spawn rate is kept. The governor lowers it when the particles cost too much processor time. */
    @Volatile var thin = 1f
        private set
    private var emaNs = 0.0

    @Volatile var alive = 0
        private set
    @Volatile var emitterCount = 0
        private set
    @Volatile var droppedTotal = 0L
        private set
    @Volatile var lastCaps: ParticleCaps = ParticleCaps.HIGH
        private set

    private fun say(s: String) {
        if (logged < 40) { logged++; log.add(s); hasLog = true }
    }

    @Synchronized fun drainLog(sink: (String) -> Unit) {
        for (l in log) sink(l)
        log.clear()
        hasLog = false
    }

    // ---- what the game says

    /**
     * The value of `particles` in a scene patch: a map name → fields, where `false` or null removes an emitter. A field a patch
     * does not name keeps its value, so `{ smoke = { pos = {1, 1, 0} } }` only moves the emitter.
     */
    @Synchronized fun applyPatch(v: Any?) {
        val m = v as? Map<*, *> ?: run { say("particles: send a table of emitters, for example particles = { smoke = { rate = 12 } }"); return }
        for ((k, raw) in m) {
            val name = k?.toString() ?: continue
            if (!NAME.matches(name)) { say("particles: \"$name\" is not a good emitter name (1 to 40 letters, digits, . _ -)"); continue }
            if (raw == null || raw == false) {
                if (emitters.remove(name) != null) say("particles: emitter $name removed")
                continue
            }
            val f = raw as? Map<*, *>
            if (f == null) { say("particles: emitter $name must be a table of fields"); continue }
            var e = emitters[name]
            if (e == null) {
                if (emitters.size >= ParticleCaps.HARD_EMITTERS) { say("particles: emitter $name skipped, a scene holds at most ${ParticleCaps.HARD_EMITTERS} emitters"); continue }
                val spec = ParticleSpec(name)
                spec.seed = name.hashCode()
                e = Emitter(spec)
                emitters[name] = e
                e.rng = spec.seed or 1
                readFields(e, f, true)
                say("particles: emitter $name: ${fmt(e.spec.rate)}/s, up to ${e.spec.max}, ${e.spec.shape.id}${if (e.spec.blend == ParticleBlend.ADD) ", additive" else ""}${if (e.spec.sheet != ParticleSheet.NONE) ", sheet ${e.spec.sheet.id}" else ""}")
                ParticleAtlas.warm()
            } else readFields(e, f, false)
        }
        emitterCount = emitters.size
    }

    private fun fmt(x: Float) = String.format(Locale.US, "%.4g", x)

    private fun range(v: Any?, a: Float, b: Float, lo: Float, hi: Float): Pair<Float, Float> {
        val r: Pair<Float, Float> = when (v) {
            is Number -> SceneValues.num(v, a).let { it to it }
            is List<*> -> if (v.size >= 2) SceneValues.num(v[0], a) to SceneValues.num(v[1], b) else a to b
            is Map<*, *> -> SceneValues.num(v["min"], a) to SceneValues.num(v["max"], b)
            else -> a to b
        }
        return r.first.coerceIn(lo, hi) to r.second.coerceIn(lo, hi)
    }

    private fun vec(v: Any?, d: FloatArray): FloatArray {
        if (v is Map<*, *> && v.containsKey("x")) return floatArrayOf(SceneValues.num(v["x"], d[0]), SceneValues.num(v["y"], d[1]), SceneValues.num(v["z"], d[2]))
        return SceneValues.vec3(v, d)
    }

    private fun readFields(e: Emitter, f: Map<*, *>, fresh: Boolean) {
        val s = e.spec
        if (f.containsKey("pos")) s.pos = vec(f["pos"], s.pos)
        if (f.containsKey("jitter")) s.jitter = SceneValues.num(f["jitter"], s.jitter).coerceIn(0f, 50f)
        if (f.containsKey("rate")) s.rate = SceneValues.num(f["rate"], s.rate).coerceIn(0f, 1500f)
        if (f.containsKey("on")) s.on = f["on"] != false
        if (f.containsKey("life")) { val r = range(f["life"], s.life0, s.life1, 0.05f, 20f); s.life0 = min(r.first, r.second); s.life1 = max(r.first, r.second) }
        if (f.containsKey("speed")) { val r = range(f["speed"], s.speed0, s.speed1, 0f, 100f); s.speed0 = min(r.first, r.second); s.speed1 = max(r.first, r.second) }
        if (f.containsKey("dir")) {
            val d = vec(f["dir"], s.dir)
            val len = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2])
            if (len > 1e-5f) s.dir = floatArrayOf(d[0] / len, d[1] / len, d[2] / len) else say("particles: ${s.name}: dir must not be 0, 0, 0")
        }
        if (f.containsKey("spread")) s.spread = SceneValues.num(f["spread"], s.spread).coerceIn(0f, 180f)
        if (f.containsKey("gravity")) s.gravity = SceneValues.num(f["gravity"], s.gravity).coerceIn(-100f, 100f)
        if (f.containsKey("drag")) s.drag = SceneValues.num(f["drag"], s.drag).coerceIn(0f, 20f)
        if (f.containsKey("size")) { val r = range(f["size"], s.size0, s.size1, 0.005f, 30f); s.size0 = r.first; s.size1 = r.second }
        if (f.containsKey("color")) s.color = SceneValues.color(f["color"], s.color).copyOf(4)
        if (f.containsKey("colorEnd")) s.colorEnd = f["colorEnd"]?.takeIf { it != false }?.let { SceneValues.color(it, s.color).copyOf(4) }
        if (f.containsKey("spin")) { val r = range(f["spin"], s.spin0, s.spin1, -2000f, 2000f); s.spin0 = min(r.first, r.second); s.spin1 = max(r.first, r.second) }
        if (f.containsKey("shape")) {
            val want = f["shape"]?.toString()
            val sh = ParticleShape.entries.firstOrNull { it.id == want }
            if (sh != null) s.shape = sh else say("particles: ${s.name}: shape \"$want\" is not soft, disc, spark or square")
        }
        if (f.containsKey("blend")) {
            val want = f["blend"]?.toString()?.lowercase()
            when (want) {
                "add", "additive" -> s.blend = ParticleBlend.ADD
                "alpha", "normal" -> s.blend = ParticleBlend.ALPHA
                else -> say("particles: ${s.name}: blend \"$want\" is not alpha or add")
            }
        }
        if (f.containsKey("glow")) s.glow = SceneValues.num(f["glow"], s.glow).coerceIn(0f, 8f)
        if (f.containsKey("sheet")) {
            val v = f["sheet"]
            if (v == null || v == false) s.sheet = ParticleSheet.NONE else {
                val want = v.toString().lowercase()
                val sh = ParticleSheet.entries.firstOrNull { it.id == want }
                if (sh != null) s.sheet = sh else say("particles: ${s.name}: sheet \"$want\" is not none, smoke, fire or blast")
            }
        }
        if (f.containsKey("fps")) s.fps = SceneValues.num(f["fps"], s.fps).coerceIn(0f, 60f)
        if (f.containsKey("floor")) {
            val v = f["floor"]
            s.floor = if (v == null || v == false) Float.NaN else SceneValues.num(v, 0f).coerceIn(-100000f, 100000f)
        }
        if (f.containsKey("bounce")) s.bounce = SceneValues.num(f["bounce"], s.bounce).coerceIn(0f, 1f)
        if (f.containsKey("friction")) s.friction = SceneValues.num(f["friction"], s.friction).coerceIn(0f, 1f)
        if (f.containsKey("seed")) { s.seed = SceneValues.num(f["seed"], 0f).toInt(); e.rng = s.seed or 1 }
        if (f.containsKey("max")) s.max = SceneValues.num(f["max"], s.max.toFloat()).toInt().coerceIn(1, ParticleCaps.HARD_PER_EMITTER)
        if (f.containsKey("burst")) {
            val n = SceneValues.num(f["burst"], 0f).toInt().coerceIn(0, ParticleCaps.HARD_PER_EMITTER)
            e.pendingBurst = min(ParticleCaps.HARD_PER_EMITTER, e.pendingBurst + n)
        }
        // the pool is made once, at the size the emitter asked for (never bigger than the hard cap); a bigger `max` makes a new pool
        if (e.pool.cap < s.max) {
            val np = Pool(s.max)
            val o = e.pool
            System.arraycopy(o.x, 0, np.x, 0, o.n); System.arraycopy(o.y, 0, np.y, 0, o.n); System.arraycopy(o.z, 0, np.z, 0, o.n)
            System.arraycopy(o.vx, 0, np.vx, 0, o.n); System.arraycopy(o.vy, 0, np.vy, 0, o.n); System.arraycopy(o.vz, 0, np.vz, 0, o.n)
            System.arraycopy(o.age, 0, np.age, 0, o.n); System.arraycopy(o.life, 0, np.life, 0, o.n)
            System.arraycopy(o.s0, 0, np.s0, 0, o.n); System.arraycopy(o.s1, 0, np.s1, 0, o.n)
            System.arraycopy(o.rot, 0, np.rot, 0, o.n); System.arraycopy(o.spin, 0, np.spin, 0, o.n)
            np.n = o.n
            e.pool = np
        }
    }

    // ---- time

    private fun rnd(e: Emitter): Float {
        var x = e.rng
        x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5)
        e.rng = x
        return (x ushr 8) / 16777216f
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun spawn(e: Emitter, effMax: Int) {
        val p = e.pool
        if (p.n >= effMax || p.n >= p.cap) { e.dropped++; return }
        val s = e.spec
        val i = p.n++
        e.spawned++
        // a direction inside the cone around dir: an angle off the axis (sqrt keeps the spread even) and a turn around it
        val d = s.dir
        val up = if (kotlin.math.abs(d[1]) < 0.99f) floatArrayOf(0f, 1f, 0f) else floatArrayOf(1f, 0f, 0f)
        var ax = up[1] * d[2] - up[2] * d[1]; var ay = up[2] * d[0] - up[0] * d[2]; var az = up[0] * d[1] - up[1] * d[0]
        val al = sqrt(ax * ax + ay * ay + az * az).takeIf { it > 1e-6f } ?: 1f
        ax /= al; ay /= al; az /= al
        val bx = d[1] * az - d[2] * ay; val by = d[2] * ax - d[0] * az; val bz = d[0] * ay - d[1] * ax
        val cone = Math.toRadians(s.spread.toDouble()).toFloat()
        val theta = cone * sqrt(rnd(e))
        val phi = (2.0 * PI).toFloat() * rnd(e)
        val st = sin(theta); val ct = cos(theta)
        val dx = d[0] * ct + (ax * cos(phi) + bx * sin(phi)) * st
        val dy = d[1] * ct + (ay * cos(phi) + by * sin(phi)) * st
        val dz = d[2] * ct + (az * cos(phi) + bz * sin(phi)) * st
        val sp = lerp(s.speed0, s.speed1, rnd(e))
        p.vx[i] = dx * sp; p.vy[i] = dy * sp; p.vz[i] = dz * sp
        val j = s.jitter
        p.x[i] = s.pos[0] + if (j > 0f) (rnd(e) * 2f - 1f) * j else 0f
        p.y[i] = s.pos[1] + if (j > 0f) (rnd(e) * 2f - 1f) * j else 0f
        p.z[i] = s.pos[2] + if (j > 0f) (rnd(e) * 2f - 1f) * j else 0f
        p.age[i] = 0f
        p.life[i] = lerp(s.life0, s.life1, rnd(e))
        val k = rnd(e)
        p.s0[i] = s.size0 * (0.85f + 0.3f * k)
        p.s1[i] = s.size1 * (0.85f + 0.3f * k)
        p.rot[i] = rnd(e) * 360f
        p.spin[i] = lerp(s.spin0, s.spin1, rnd(e))
    }

    /**
     * Moves everything to [nowNs] and starts new particles. Returns true while anything is alive or an emitter still sends, so
     * the layer keeps drawing frames. Time only moves forward; a step is at most 0.1 s, so a pause does not make a flood.
     */
    @Synchronized fun update(nowNs: Long, caps: ParticleCaps): Boolean {
        lastCaps = caps
        val dt = if (lastNs == 0L) 0f else if (nowNs > lastNs) ((nowNs - lastNs) / 1_000_000_000f).coerceAtMost(0.1f) else 0f
        if (nowNs > lastNs) lastNs = nowNs
        var total = 0
        for (e in emitters.values) total += e.pool.n
        var any = false
        for (e in emitters.values) {
            val p = e.pool
            val s = e.spec
            val effMax = min(min(s.max, caps.perEmitter), p.cap)
            if (!e.capNoted && s.max > caps.perEmitter) {
                e.capNoted = true
                say("particles: ${s.name} asked for up to ${s.max}, the ${GlTier.current.label} tier allows ${caps.perEmitter} for one emitter and ${caps.total} in the scene")
            }
            if (p.n > effMax) { total -= p.n - effMax; p.n = effMax }
            // move, age, remove
            if (dt > 0f) {
                val dragK = max(0f, 1f - s.drag * dt)
                var i = 0
                while (i < p.n) {
                    p.age[i] += dt
                    if (p.age[i] >= p.life[i]) {
                        val last = --p.n
                        total--
                        if (i != last) {
                            p.x[i] = p.x[last]; p.y[i] = p.y[last]; p.z[i] = p.z[last]
                            p.vx[i] = p.vx[last]; p.vy[i] = p.vy[last]; p.vz[i] = p.vz[last]
                            p.age[i] = p.age[last]; p.life[i] = p.life[last]
                            p.s0[i] = p.s0[last]; p.s1[i] = p.s1[last]
                            p.rot[i] = p.rot[last]; p.spin[i] = p.spin[last]
                        }
                        continue
                    }
                    p.vy[i] += s.gravity * dt
                    p.vx[i] *= dragK; p.vy[i] *= dragK; p.vz[i] *= dragK
                    p.x[i] += p.vx[i] * dt; p.y[i] += p.vy[i] * dt; p.z[i] += p.vz[i] * dt
                    p.rot[i] += p.spin[i] * dt
                    // 12.2.0 beta 117: a flat floor. A particle under it goes back on it; what it had of the fall comes back up times `bounce`
                    // (a small bounce is no bounce at all, so a particle can come to rest) and some sideways speed is lost
                    val fl = s.floor
                    if (!fl.isNaN() && p.y[i] < fl) {
                        p.y[i] = fl
                        if (p.vy[i] < 0f) {
                            val up = -p.vy[i] * s.bounce
                            p.vy[i] = if (up < 0.5f) 0f else up
                        }
                        val keep = 1f - s.friction
                        p.vx[i] *= keep; p.vz[i] *= keep
                    }
                    i++
                }
            }
            // start new ones
            if (e.pendingBurst > 0) {
                val n = (e.pendingBurst * caps.spawnScale).toInt()
                e.pendingBurst = 0
                for (k in 0 until n) { if (total >= caps.total) { e.dropped++; continue }; val before = p.n; spawn(e, effMax); if (p.n > before) total++ }
            }
            if (s.on && s.rate > 0f && dt > 0f) {
                e.acc += s.rate * caps.spawnScale * thin * dt
                while (e.acc >= 1f) {
                    e.acc -= 1f
                    if (total >= caps.total) { e.dropped++; continue }
                    val before = p.n
                    spawn(e, effMax)
                    if (p.n > before) total++
                }
                if (e.acc > 2f) e.acc = 2f
            }
            if (p.n > 0 || (s.on && s.rate > 0f)) any = true
        }
        alive = total
        var dr = 0L
        for (e in emitters.values) dr += e.dropped
        droppedTotal = dr
        return any
    }

    /** The renderer says how long [update] and the drawing set-up took (nanoseconds); the governor thins the spawn rate when it is too much. */
    @Synchronized fun report(ns: Long) {
        emaNs = if (emaNs == 0.0) ns.toDouble() else emaNs * 0.9 + ns * 0.1
        if (emaNs > BUDGET_NS) {
            val t = max(0.2f, thin * 0.95f)
            if (t < thin && thin >= 1f) say("particles: they cost ${String.format(Locale.US, "%.1f", emaNs / 1e6)} ms a frame, the spawn rate is thinned")
            thin = t
        } else if (emaNs < BUDGET_NS * 0.4 && thin < 1f) thin = min(1f, thin * 1.01f + 0.0005f)
    }

    /** Writes the live particles into [out] (up to its capacity), with the colour and size they have now. Returns how many. */
    @Synchronized fun collect(out: ParticleDraw): Int {
        var n = 0
        val cap = out.capacity
        for (e in emitters.values) {
            val p = e.pool
            val s = e.spec
            val c0 = s.color
            val c1 = s.colorEnd
            for (i in 0 until p.n) {
                if (n >= cap) break
                val t = (p.age[i] / p.life[i]).coerceIn(0f, 1f)
                out.x[n] = p.x[i]; out.y[n] = p.y[i]; out.z[n] = p.z[i]
                val add = s.blend == ParticleBlend.ADD
                out.blend[n] = s.blend.ordinal
                out.sheet[n] = s.sheet.ordinal
                val nf = s.sheet.frames
                out.frame[n] = if (nf <= 1) 0 else if (s.fps > 0f) ((p.age[i] * s.fps).toInt() % nf) else (t * nf).toInt().coerceIn(0, nf - 1)
                out.size[n] = lerp(p.s0[i], p.s1[i], t)
                out.rot[n] = p.rot[i]
                val o = n * 4
                if (c1 != null) {
                    out.color[o] = lerp(c0[0], c1[0], t); out.color[o + 1] = lerp(c0[1], c1[1], t)
                    out.color[o + 2] = lerp(c0[2], c1[2], t); out.color[o + 3] = lerp(c0[3], c1[3], t)
                } else {
                    out.color[o] = c0[0]; out.color[o + 1] = c0[1]; out.color[o + 2] = c0[2]
                    out.color[o + 3] = c0[3] * (1f - t)
                }
                // a short fade in, so a particle does not pop into view
                if (t < 0.08f) out.color[o + 3] *= t / 0.08f
                // an additive particle can be brighter than 1: the picture is drawn times this, and bloom picks up what stays bright
                if (add && s.glow != 1f) { out.color[o] *= s.glow; out.color[o + 1] *= s.glow; out.color[o + 2] *= s.glow }
                out.shape[n] = s.shape.ordinal
                n++
            }
        }
        out.n = n
        return n
    }

    /** The emitters and what they hold now, for the MCP tool and the Studio. */
    @Synchronized fun describe(): List<String> = emitters.values.map { e ->
        val s = e.spec
        "${s.name}: ${e.pool.n} alive of ${s.max}, ${fmt(s.rate)}/s${if (s.on) "" else " (off)"}, ${if (s.sheet != ParticleSheet.NONE) "sheet " + s.sheet.id else s.shape.id}, ${s.blend.id}${if (s.floor.isNaN()) "" else ", floor " + fmt(s.floor)}, spawned ${e.spawned}, refused ${e.dropped}"
    }

    @Synchronized fun isEmpty(): Boolean = emitters.isEmpty()

    /** `particles = false` in a patch: every emitter goes. */
    @Synchronized fun clear() {
        if (emitters.isNotEmpty()) say("particles: all ${emitters.size} emitters removed")
        emitters.clear()
        emitterCount = 0
        alive = 0
    }

    companion object {
        private val NAME = Regex("[A-Za-z0-9_.\\-]{1,40}")
        /** The processor time the particles may cost a frame (the update and the set-up of the drawing). */
        const val BUDGET_NS = 2_000_000.0
    }
}

internal object ParticleMath {
    /**
     * The turn (degrees, x then y) that makes a [quad][Scene3dModels] face the direction (dx, dy, dz): the engine turns an object by
     * R = Ry * Rx * Rz, and the quad's front is +Z. A spin of the particle is the z angle of the same object.
     */
    fun facing(dx: Float, dy: Float, dz: Float, out: FloatArray) {
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        if (len < 1e-6f) { out[0] = 0f; out[1] = 0f; return }
        val ny = (dy / len).coerceIn(-1f, 1f)
        out[0] = Math.toDegrees(asin(-ny.toDouble())).toFloat()
        out[1] = Math.toDegrees(atan2((dx / len).toDouble(), (dz / len).toDouble())).toFloat()
    }
}
