package com.expressive.keyboard

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * 12.1.0 beta 77, PocketLight animation blending and state machines. A model with a skin plays clips (see Scene3dSkin.kt); this adds
 * a small state machine on top of them: states that play one clip or blend several by a number (walk to run by speed), transitions
 * that fade from one state to the next when a rule holds, and layers that play on some bones only (an upper body over a walk).
 *
 * Everything here is plain Kotlin (no Android), so it runs in the unit tests. The game does not call this every frame: it sends
 * parameters (`anim = { params = { speed = 2.4 } }`, `anim = { trigger = "jump" }`) and the renderer asks for the pose when it draws.
 *
 * Limits (so a bad definition cannot be slow): 4 layers, 16 states and 64 transitions per layer, 8 clips in a blend state,
 * 16 parameters, 4 states at the same time in a layer (while fades overlap).
 */
internal class AnimBlendEntry(val threshold: Float, val clip: String, val speed: Float)

internal class AnimStateDef(
    val name: String,
    /** The one clip of a plain state; null for a blend state (or a state with no clip, which plays nothing). */
    val clip: String?,
    val loop: Boolean,
    val speed: Float,
    /** The parameter a blend state reads (index in [AnimMachineDef.params]) or -1. */
    val blendParam: Int,
    /** The clips of a blend state, by growing threshold. */
    val blend: List<AnimBlendEntry>
)

internal class AnimCond(val param: Int, val op: Int, val value: Float) {
    companion object {
        const val GT = 0
        const val LT = 1
        const val GE = 2
        const val LE = 3
        const val EQ = 4
        const val NE = 5
        const val IS_TRUE = 6
        const val IS_FALSE = 7
        const val TRIGGER = 8
    }
}

internal class AnimTransitionDef(
    /** Index of the state it leaves, or -1 for "from any state". */
    val from: Int,
    val to: Int,
    val conds: List<AnimCond>,
    /** Seconds the change takes. */
    val fade: Float,
    /** Needs the state to have played this far (0..1 of its length) first, or -1 for no such rule. */
    val exit: Float,
    /** True: may start while an earlier change is still fading. */
    val interrupt: Boolean,
    val label: String
)

internal class AnimLayerDef(
    val name: String,
    val states: List<AnimStateDef>,
    val transitions: List<AnimTransitionDef>,
    val start: Int,
    /** Bone names this layer moves (and every bone below them), or null for all bones. */
    val mask: List<String>?,
    val weight: Float
)

internal class AnimMachineDef(
    val params: List<String>,
    val defaults: FloatArray,
    val isTrigger: BooleanArray,
    val layers: List<AnimLayerDef>,
    val problems: List<String>
) {
    val transitionCount: Int get() = layers.sumOf { it.transitions.size }
    val stateCount: Int get() = layers.sumOf { it.states.size }
}

internal object AnimMachineParser {
    const val MAX_LAYERS = 4
    const val MAX_STATES = 16
    const val MAX_TRANSITIONS = 64
    const val MAX_BLEND = 8
    const val MAX_PARAMS = 16
    private val NAME = Regex("[A-Za-z0-9_. \\-]{1,40}")
    private val COND = Regex("^\\s*(!?)\\s*([A-Za-z0-9_.\\-]{1,40})\\s*(?:(>=|<=|==|!=|>|<)\\s*(-?[0-9]*\\.?[0-9]+(?:[eE][-+]?[0-9]+)?))?\\s*$")

    private fun num(v: Any?, d: Float): Float {
        val x = (v as? Number)?.toFloat() ?: return d
        return if (x.isFinite()) x else d
    }

    /** Always returns a definition; when nothing usable was given it has no layers and says why in [AnimMachineDef.problems]. */
    fun parse(raw: Map<*, *>?): AnimMachineDef {
        val problems = ArrayList<String>()
        fun problem(s: String) { if (problems.size < 12) problems.add("anim: $s") }
        if (raw == null) {
            problem("machine must be a table with params, states and transitions")
            return AnimMachineDef(emptyList(), FloatArray(0), BooleanArray(0), emptyList(), problems)
        }
        // parameters: a number or a boolean sets the start value, the text "trigger" makes a trigger
        val names = ArrayList<String>()
        val defaults = ArrayList<Float>()
        val triggers = ArrayList<Boolean>()
        (raw["params"] as? Map<*, *>)?.entries?.map { it.key.toString() to it.value }?.sortedBy { it.first }?.forEach { (k, v) ->
            if (!NAME.matches(k) || names.size >= MAX_PARAMS) { problem("parameter \"$k\" skipped (a name is 1 to 40 letters, digits, space, . _ - and at most $MAX_PARAMS parameters)"); return@forEach }
            names.add(k)
            when (v) {
                is Boolean -> { defaults.add(if (v) 1f else 0f); triggers.add(false) }
                is Number -> { defaults.add(num(v, 0f)); triggers.add(false) }
                is String -> { defaults.add(0f); triggers.add(v == "trigger") }
                else -> { defaults.add(0f); triggers.add(false) }
            }
        }
        val layers = ArrayList<AnimLayerDef>()
        parseLayer("base", raw, names, triggers, null, 1f, ::problem)?.let { layers.add(it) }
        (raw["layers"] as? Map<*, *>)?.entries?.map { it.key.toString() to it.value }?.sortedBy { it.first }?.forEach { (k, v) ->
            if (layers.size >= MAX_LAYERS) { problem("layer \"$k\" skipped (at most $MAX_LAYERS layers)"); return@forEach }
            val m = v as? Map<*, *> ?: return@forEach
            val mask = (m["mask"] as? List<*>)?.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } }?.take(32)
            parseLayer(k, m, names, triggers, mask, num(m["weight"], 1f).coerceIn(0f, 1f), ::problem)?.let { layers.add(it) }
        }
        if (layers.isEmpty()) problem("the machine has no usable state")
        return AnimMachineDef(names, defaults.toFloatArray(), triggers.toBooleanArray(), layers, problems)
    }

    private fun parseLayer(
        name: String, m: Map<*, *>, params: List<String>, triggers: List<Boolean>, mask: List<String>?, weight: Float, problem: (String) -> Unit
    ): AnimLayerDef? {
        val raw = m["states"] as? Map<*, *> ?: return null
        val stateNames = raw.keys.map { it.toString() }.sorted()
        val states = ArrayList<AnimStateDef>()
        for (k in stateNames) {
            if (states.size >= MAX_STATES) { problem("state \"$k\" skipped (at most $MAX_STATES states in a layer)"); continue }
            if (!NAME.matches(k)) { problem("state \"$k\" skipped (bad name)"); continue }
            val s = raw[k] as? Map<*, *> ?: continue
            val loop = s["loop"] != false
            val speed = num(s["speed"], 1f).coerceIn(-10f, 10f)
            val blendName = s["blend"]?.toString()
            if (blendName != null) {
                val p = params.indexOf(blendName)
                if (p < 0) { problem("state \"$k\" blends by \"$blendName\", which is not in params"); continue }
                val entries = ArrayList<AnimBlendEntry>()
                for (e in (s["clips"] as? List<*>).orEmpty()) {
                    if (entries.size >= MAX_BLEND) break
                    when (e) {
                        is List<*> -> if (e.size >= 2 && e[1] is String) entries.add(AnimBlendEntry(num(e[0], 0f), e[1] as String, num(e.getOrNull(2), 1f).coerceIn(0.05f, 10f)))
                        is Map<*, *> -> (e["clip"] as? String)?.let { entries.add(AnimBlendEntry(num(e["at"], 0f), it, num(e["speed"], 1f).coerceIn(0.05f, 10f))) }
                    }
                }
                if (entries.isEmpty()) { problem("state \"$k\" has no clips to blend (clips = { { 0, \"Walk\" }, { 3, \"Run\" } })"); continue }
                states.add(AnimStateDef(k, null, loop, speed, p, entries.sortedBy { it.threshold }))
            } else {
                states.add(AnimStateDef(k, (s["clip"] as? String)?.takeIf { it.isNotBlank() }, loop, speed, -1, emptyList()))
            }
        }
        if (states.isEmpty()) return null
        val startName = m["start"]?.toString()
        var start = states.indexOfFirst { it.name == startName }
        if (start < 0) {
            if (startName != null) problem("start \"$startName\" is not a state of layer $name, \"${states[0].name}\" is used")
            start = 0
        }
        val transitions = ArrayList<AnimTransitionDef>()
        for ((i, t) in (m["transitions"] as? List<*>).orEmpty().withIndex()) {
            if (transitions.size >= MAX_TRANSITIONS) { problem("more than $MAX_TRANSITIONS transitions, the rest are skipped"); break }
            val tm = t as? Map<*, *> ?: continue
            val fromName = tm["from"]?.toString() ?: "any"
            val toName = tm["to"]?.toString()
            val from = if (fromName == "any" || fromName == "*") -1 else states.indexOfFirst { it.name == fromName }
            val to = states.indexOfFirst { it.name == toName }
            if (from == -1 && fromName != "any" && fromName != "*") { problem("transition ${i + 1}: no state \"$fromName\""); continue }
            if (to < 0) { problem("transition ${i + 1}: no state \"$toName\""); continue }
            val condsRaw = tm["when"]
            val condList: List<*> = when (condsRaw) { null -> emptyList<Any?>(); is List<*> -> condsRaw; else -> listOf(condsRaw) }
            val conds = ArrayList<AnimCond>()
            var ok = true
            for (c in condList) {
                val text = c?.toString() ?: continue
                val mt = COND.matchEntire(text)
                if (mt == null) { problem("transition ${i + 1}: cannot read the rule \"$text\" (use \"speed > 0.1\", \"grounded\", \"!grounded\" or a trigger name)"); ok = false; break }
                val not = mt.groupValues[1] == "!"
                val pn = mt.groupValues[2]
                val op = mt.groupValues[3]
                val p = params.indexOf(pn)
                if (p < 0) { problem("transition ${i + 1}: \"$pn\" is not in params"); ok = false; break }
                if (op.isEmpty()) {
                    if (triggers[p]) {
                        if (not) { problem("transition ${i + 1}: a trigger cannot be negated (\"$text\")"); ok = false; break }
                        conds.add(AnimCond(p, AnimCond.TRIGGER, 0f))
                    } else conds.add(AnimCond(p, if (not) AnimCond.IS_FALSE else AnimCond.IS_TRUE, 0f))
                } else {
                    if (not || triggers[p]) { problem("transition ${i + 1}: bad rule \"$text\""); ok = false; break }
                    val v = mt.groupValues[4].toFloatOrNull() ?: 0f
                    val code = when (op) { ">" -> AnimCond.GT; "<" -> AnimCond.LT; ">=" -> AnimCond.GE; "<=" -> AnimCond.LE; "==" -> AnimCond.EQ; else -> AnimCond.NE }
                    conds.add(AnimCond(p, code, v))
                }
            }
            if (!ok) continue
            val exit = if (tm.containsKey("exit")) num(tm["exit"], 1f).coerceIn(0f, 1f) else -1f
            if (conds.isEmpty() && exit < 0f) { problem("transition ${i + 1} (${fromName} to $toName) has no rule: add when = { ... } or exit = 0.9"); continue }
            val label = (if (fromName == "any" || fromName == "*") "any" else fromName) + " -> " + toName
            transitions.add(AnimTransitionDef(from, to, conds, num(tm["fade"], 0.2f).coerceIn(0f, 10f), exit, tm["interrupt"] == true, label))
        }
        return AnimLayerDef(name, states, transitions, start, mask, weight)
    }
}

/**
 * One running machine. It is shared by the copies of an object's animation state on purpose (it is one thing that lives on): the
 * game thread changes parameters, the drawing thread asks for the pose, and every method locks. Time moves only forwards: a call
 * with an earlier time than the last one changes nothing, so the Studio preview and the real renderer can both ask.
 */
internal class AnimMachine(val def: AnimMachineDef) {
    private class Entry(var state: Int, var phase: Float, var weight: Float) {
        var prev = phase
        var w0 = weight
    }

    private inner class Run(val d: AnimLayerDef) {
        val active = ArrayList<Entry>(4)
        var fadeT = 0f
        var fadeDur = 0f
        var started = false
        var changes = 0
        var maskFor: Skeleton? = null
        var maskBits: BooleanArray? = null
    }

    private val values = def.defaults.copyOf()
    private val trig = BooleanArray(def.params.size)
    private val trigAge = FloatArray(def.params.size)
    private val runs = Array(def.layers.size) { Run(def.layers[it]) }
    private val weights = FloatArray(def.layers.size) { def.layers[it].weight }
    private var lastNs = 0L
    private val log = ArrayList<String>()
    private val missing = HashSet<String>()
    private var unknownLogged = 0

    @Volatile var hasLog = false
        private set
    @Volatile var stepped = 0L
        private set

    init {
        for (p in def.problems) say(p)
        if (def.layers.isNotEmpty()) say("anim: machine with ${def.layers.size} layer${if (def.layers.size == 1) "" else "s"}, ${def.stateCount} states, ${def.transitionCount} transitions, ${def.params.size} parameters")
    }

    private fun say(s: String) {
        if (log.size < 24) { log.add(s); hasLog = true }
    }

    /** The lines for the Script log, once. */
    @Synchronized fun drainLog(sink: (String) -> Unit) {
        for (l in log) sink(l)
        log.clear()
        hasLog = false
    }

    // ---- what the game says

    /** `anim = { params = { speed = 2.4, grounded = true }, trigger = "jump" or { "jump", "hit" }, weights = { upper = 0.5 } }` */
    @Synchronized fun applyPatch(m: Map<*, *>) {
        (m["params"] as? Map<*, *>)?.forEach { (k, v) -> setValue(k.toString(), v) }
        when (val t = m["trigger"]) {
            is String -> fire(t)
            is List<*> -> t.forEach { it?.toString()?.let { n -> fire(n) } }
        }
        (m["weights"] as? Map<*, *>)?.forEach { (k, v) ->
            val i = def.layers.indexOfFirst { it.name == k.toString() }
            if (i >= 0) weights[i] = num(v, weights[i]).coerceIn(0f, 1f) else sayUnknown("layer \"$k\"")
        }
    }

    private fun num(v: Any?, d: Float): Float = (v as? Number)?.toFloat()?.takeIf { it.isFinite() } ?: d

    private fun sayUnknown(what: String) {
        if (unknownLogged++ < 6) say("anim: no $what in this machine (check the name)")
    }

    private fun setValue(name: String, v: Any?) {
        val i = def.params.indexOf(name)
        if (i < 0) { sayUnknown("parameter \"$name\""); return }
        if (def.isTrigger[i]) { if (v == true || (v is Number && v.toFloat() != 0f)) fire(name); return }
        values[i] = when (v) { is Boolean -> if (v) 1f else 0f; is Number -> num(v, values[i]); else -> values[i] }
    }

    private fun fire(name: String) {
        val i = def.params.indexOf(name)
        if (i < 0 || !def.isTrigger[i]) { sayUnknown("trigger \"$name\""); return }
        trig[i] = true
        trigAge[i] = 0f
    }

    @Synchronized fun value(name: String): Float? = def.params.indexOf(name).takeIf { it >= 0 }?.let { values[it] }

    /** The name of the state a layer is heading for (the newest one), or null. */
    @Synchronized fun currentState(layer: Int = 0): String? {
        val r = runs.getOrNull(layer) ?: return null
        return r.active.lastOrNull()?.let { r.d.states[it.state].name }
    }

    /** The states of a layer that play now with their weights (they add up to 1), newest last. */
    @Synchronized fun activeStates(layer: Int = 0): List<Pair<String, Float>> {
        val r = runs.getOrNull(layer) ?: return emptyList()
        val sum = r.active.sumOf { it.weight.toDouble() }.toFloat().takeIf { it > 1e-6f } ?: 1f
        return r.active.map { r.d.states[it.state].name to it.weight / sum }
    }

    // ---- time

    private fun durationOf(clips: Map<String, AnimClip>, name: String?): Float = name?.let { clips[it]?.duration } ?: 0f

    /** How many weights a blend state gives its clips: at most two neighbours are non-zero. Written to [out] (one per entry). */
    private fun blendWeights(s: AnimStateDef, out: FloatArray) {
        val n = s.blend.size
        for (i in 0 until n) out[i] = 0f
        val p = values[s.blendParam]
        if (n == 1 || p <= s.blend[0].threshold) { out[0] = 1f; return }
        if (p >= s.blend[n - 1].threshold) { out[n - 1] = 1f; return }
        var i = 0
        while (i < n - 2 && p >= s.blend[i + 1].threshold) i++
        val a = s.blend[i].threshold
        val b = s.blend[i + 1].threshold
        val k = if (b - a < 1e-6f) 1f else ((p - a) / (b - a)).coerceIn(0f, 1f)
        out[i] = 1f - k
        out[i + 1] = k
    }

    private val tmpW = FloatArray(AnimMachineParser.MAX_BLEND)

    /** How long one pass of a state takes in seconds, at speed 1 (for a blend state: the weighted length of its clips). */
    private fun lengthOf(s: AnimStateDef, clips: Map<String, AnimClip>): Float {
        if (s.blendParam < 0) return durationOf(clips, s.clip)
        blendWeights(s, tmpW)
        var d = 0f
        for (i in s.blend.indices) d += tmpW[i] * durationOf(clips, s.blend[i].clip) / s.blend[i].speed
        return d
    }

    private fun advance(nowNs: Long, clips: Map<String, AnimClip>) {
        val dt = if (lastNs == 0L) 0f else if (nowNs > lastNs) ((nowNs - lastNs) / 1_000_000_000f).coerceAtMost(0.25f) else return
        if (nowNs > lastNs) lastNs = nowNs
        stepped++
        for (i in trigAge.indices) if (trig[i]) { trigAge[i] += dt; if (trigAge[i] > 1f) trig[i] = false }
        for (r in runs) stepRun(r, dt, clips)
    }

    private fun stepRun(r: Run, dt: Float, clips: Map<String, AnimClip>) {
        if (!r.started) {
            r.started = true
            r.active.add(Entry(r.d.start, 0f, 1f))
        }
        for (e in r.active) {
            val s = r.d.states[e.state]
            val len = lengthOf(s, clips)
            e.prev = e.phase
            if (len > 1e-5f && s.speed != 0f) {
                e.phase += dt * s.speed / len
                if (!s.loop) e.phase = e.phase.coerceIn(0f, 1f)
            }
        }
        // the fade between the states that play now: the newest one grows, the others shrink together
        if (r.active.size > 1) {
            if (r.fadeDur <= 0f) r.fadeT = 1f else r.fadeT += dt
            val k = if (r.fadeDur <= 0f) 1f else (r.fadeT / r.fadeDur).coerceIn(0f, 1f)
            val newest = r.active[r.active.size - 1]
            newest.weight = k
            for (i in 0 until r.active.size - 1) r.active[i].weight = r.active[i].w0 * (1f - k)
            if (k >= 1f) {
                val keep = r.active[r.active.size - 1]
                r.active.clear()
                r.active.add(keep)
                keep.weight = 1f
            }
        }
        val cur = r.active[r.active.size - 1]
        val fading = r.active.size > 1
        for (t in r.d.transitions) {
            if (t.from != -1 && t.from != cur.state) continue
            if (t.to == cur.state) continue
            if (fading && !t.interrupt) continue
            if (!holds(t, cur, r.d)) continue
            fireTransition(r, t)
            break
        }
    }

    private fun holds(t: AnimTransitionDef, cur: Entry, d: AnimLayerDef): Boolean {
        if (t.exit >= 0f) {
            val s = d.states[cur.state]
            val reached = if (s.loop) {
                val a = cur.phase - floor(cur.phase)
                a >= t.exit || floor(cur.phase - t.exit) > floor(cur.prev - t.exit)
            } else cur.phase >= t.exit - 1e-6f
            if (!reached) return false
        }
        for (c in t.conds) {
            val v = values[c.param]
            val ok = when (c.op) {
                AnimCond.GT -> v > c.value
                AnimCond.LT -> v < c.value
                AnimCond.GE -> v >= c.value
                AnimCond.LE -> v <= c.value
                AnimCond.EQ -> v == c.value
                AnimCond.NE -> v != c.value
                AnimCond.IS_TRUE -> v > 0.5f
                AnimCond.IS_FALSE -> v <= 0.5f
                else -> trig[c.param]
            }
            if (!ok) return false
        }
        return true
    }

    private fun fireTransition(r: Run, t: AnimTransitionDef) {
        for (c in t.conds) if (c.op == AnimCond.TRIGGER) trig[c.param] = false
        for (e in r.active) e.w0 = e.weight
        val target = Entry(t.to, 0f, if (t.fade <= 0f) 1f else 0f)
        target.w0 = 0f
        r.active.add(target)
        while (r.active.size > 4) r.active.removeAt(0)
        r.fadeT = 0f
        r.fadeDur = t.fade
        if (t.fade <= 0f) {
            r.active.clear()
            r.active.add(target)
            target.weight = 1f
        }
        r.changes++
        if (r.changes <= 12) say("anim: ${if (runs.size > 1) r.d.name + ": " else ""}${t.label} (fade ${String.format(java.util.Locale.US, "%.2f", t.fade)} s)")
    }

    // ---- the pose

    private var accT = FloatArray(0)
    private var accR = FloatArray(0)
    private var accS = FloatArray(0)
    private var tmpT = FloatArray(0)
    private var tmpR = FloatArray(0)
    private var tmpS = FloatArray(0)
    private var layT = FloatArray(0)
    private var layR = FloatArray(0)
    private var layS = FloatArray(0)

    private fun size(sk: Skeleton) {
        if (accT.size == sk.restT.size) return
        accT = FloatArray(sk.restT.size); accR = FloatArray(sk.restR.size); accS = FloatArray(sk.restS.size)
        tmpT = FloatArray(sk.restT.size); tmpR = FloatArray(sk.restR.size); tmpS = FloatArray(sk.restS.size)
        layT = FloatArray(sk.restT.size); layR = FloatArray(sk.restR.size); layS = FloatArray(sk.restS.size)
    }

    /** The joints a layer moves: its mask bones and everything below them. */
    private fun maskOf(r: Run, sk: Skeleton): BooleanArray? {
        val names = r.d.mask ?: return null
        if (r.maskFor === sk) return r.maskBits
        val bits = BooleanArray(sk.size)
        for (n in names) { val j = sk.indexOf(n); if (j >= 0) bits[j] = true else say("anim: layer ${r.d.name}: no bone \"$n\" in this model") }
        // parents come before their children, so one pass marks every descendant
        for (j in 0 until sk.size) { val p = sk.parent[j]; if (p >= 0 && bits[p]) bits[j] = true }
        r.maskFor = sk
        r.maskBits = bits
        return bits
    }

    /**
     * Moves the machine to [nowNs] and writes the pose into [t], [r] and [s] (they hold the rest pose when this is called).
     * A layer after the first one is mixed over the result on its mask bones, by its weight.
     */
    @Synchronized fun evaluate(sk: Skeleton, clips: Map<String, AnimClip>, nowNs: Long, t: FloatArray, r: FloatArray, s: FloatArray) {
        advance(nowNs, clips)
        size(sk)
        for (li in runs.indices) {
            val run = runs[li]
            val w = weights[li]
            if (w <= 0f || run.active.isEmpty()) continue
            if (li == 0) {
                layerPose(run, sk, clips, t, r, s)
            } else {
                System.arraycopy(sk.restT, 0, layT, 0, layT.size)
                System.arraycopy(sk.restR, 0, layR, 0, layR.size)
                System.arraycopy(sk.restS, 0, layS, 0, layS.size)
                if (!layerPose(run, sk, clips, layT, layR, layS)) continue
                val bits = maskOf(run, sk)
                for (j in 0 until sk.size) {
                    if (bits != null && !bits[j]) continue
                    for (c in 0 until 3) {
                        t[j * 3 + c] += (layT[j * 3 + c] - t[j * 3 + c]) * w
                        s[j * 3 + c] += (layS[j * 3 + c] - s[j * 3 + c]) * w
                    }
                    Quat.slerp(r, j * 4, layR, j * 4, w, r, j * 4)
                }
            }
        }
    }

    /** One layer's pose from the clips of the states that play, mixed by weight. False when no clip played. */
    private fun layerPose(run: Run, sk: Skeleton, clips: Map<String, AnimClip>, outT: FloatArray, outR: FloatArray, outS: FloatArray): Boolean {
        var total = 0f
        for (e in run.active) total += e.weight
        if (total <= 1e-6f) return false
        var first = true
        // the first clip is written straight into the out arrays when it is the only one; otherwise the sum is built in acc*
        var played = 0
        for (e in run.active) {
            val st = run.d.states[e.state]
            val sw = e.weight / total
            if (sw <= 1e-4f) continue
            val frac = if (st.loop) e.phase - floor(e.phase) else e.phase.coerceIn(0f, 1f)
            if (st.blendParam < 0) {
                val name = st.clip ?: continue
                val clip = clips[name]
                if (clip == null) { if (missing.add(name)) say("anim: clip \"$name\" is not in this model"); continue }
                played++
                accumulate(sk, clip, frac * clip.duration, st.loop, sw, first, played)
                first = false
            } else {
                blendWeights(st, tmpW)
                for (i in st.blend.indices) {
                    val bw = tmpW[i] * sw
                    if (bw <= 1e-4f) continue
                    val name = st.blend[i].clip
                    val clip = clips[name]
                    if (clip == null) { if (missing.add(name)) say("anim: clip \"$name\" is not in this model"); continue }
                    played++
                    accumulate(sk, clip, frac * clip.duration, true, bw, first, played)
                    first = false
                }
            }
        }
        if (played == 0) return false
        // the weights of the clips that played add up to a little less than 1 when a clip was missing: scale the sum back
        finish(sk, outT, outR, outS)
        return true
    }

    private var sumW = 0f

    /** Adds [clip] at [time] with weight [w] to the running sum in acc*. [n] is the number of clips added so far (1 = this is the first). */
    private fun accumulate(sk: Skeleton, clip: AnimClip, time: Float, loop: Boolean, w: Float, first: Boolean, n: Int) {
        System.arraycopy(sk.restT, 0, tmpT, 0, tmpT.size)
        System.arraycopy(sk.restR, 0, tmpR, 0, tmpR.size)
        System.arraycopy(sk.restS, 0, tmpS, 0, tmpS.size)
        Skinning.sample(clip, time, loop, tmpT, tmpR, tmpS)
        if (first) {
            java.util.Arrays.fill(accT, 0f); java.util.Arrays.fill(accR, 0f); java.util.Arrays.fill(accS, 0f)
            sumW = 0f
            System.arraycopy(tmpR, 0, firstR(sk), 0, tmpR.size)
        }
        val ref = refR
        for (i in accT.indices) accT[i] += tmpT[i] * w
        for (i in accS.indices) accS[i] += tmpS[i] * w
        for (j in 0 until sk.size) {
            val o = j * 4
            val dot = tmpR[o] * ref[o] + tmpR[o + 1] * ref[o + 1] + tmpR[o + 2] * ref[o + 2] + tmpR[o + 3] * ref[o + 3]
            val sg = if (dot < 0f) -w else w
            accR[o] += tmpR[o] * sg; accR[o + 1] += tmpR[o + 1] * sg; accR[o + 2] += tmpR[o + 2] * sg; accR[o + 3] += tmpR[o + 3] * sg
        }
        sumW += w
    }

    private var refR = FloatArray(0)
    private fun firstR(sk: Skeleton): FloatArray {
        if (refR.size != sk.restR.size) refR = FloatArray(sk.restR.size)
        return refR
    }

    private fun finish(sk: Skeleton, outT: FloatArray, outR: FloatArray, outS: FloatArray) {
        val inv = if (sumW > 1e-6f) 1f / sumW else 1f
        for (i in accT.indices) outT[i] = accT[i] * inv
        for (i in accS.indices) outS[i] = accS[i] * inv
        for (j in 0 until sk.size) {
            val o = j * 4
            var x = accR[o]; var y = accR[o + 1]; var z = accR[o + 2]; var q = accR[o + 3]
            val len = kotlin.math.sqrt(x * x + y * y + z * z + q * q)
            if (len < 1e-8f) { outR[o] = 0f; outR[o + 1] = 0f; outR[o + 2] = 0f; outR[o + 3] = 1f } else {
                val k = 1f / len
                outR[o] = x * k; outR[o + 1] = y * k; outR[o + 2] = z * k; outR[o + 3] = q * k
            }
        }
    }

    /** True while the pose still changes by itself, so the layer must keep drawing frames. */
    @Synchronized fun isMoving(clips: Map<String, AnimClip>): Boolean {
        for (r in runs) {
            if (!r.started) return true
            if (r.active.size > 1) return true
            val e = r.active.lastOrNull() ?: continue
            val s = r.d.states[e.state]
            if (s.speed == 0f) continue
            if (s.loop && lengthOf(s, clips) > 1e-5f) return true
            if (!s.loop && e.phase < 1f && lengthOf(s, clips) > 1e-5f) return true
            // a finished state may still wait for an exit rule or a parameter: a parameter arrives as a patch, which wakes the layer
        }
        return trig.any { it }
    }
}
