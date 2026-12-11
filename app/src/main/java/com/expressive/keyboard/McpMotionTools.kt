package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/*
 * 12.1.0 beta 77, PocketLight MCP tools for animation state machines and particles.
 *
 *  - anim_kit and particle_kit explain the Lua API and show the matching lines of a project's main.lua (like audio_kit).
 *  - check_anim and check_particles run a definition through the engine's own parser and a short dry run, with no phone and no game
 *    needed: they answer "does the engine understand this, and what would it do". They change nothing, so the Write switch is not needed.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */

internal object McpMotion {
    /** org.json to the plain maps, lists and numbers the scene parsers read. */
    fun plain(v: Any?): Any? = when (v) {
        null, JSONObject.NULL -> null
        is JSONObject -> LinkedHashMap<String, Any?>().also { m -> for (k in v.keys()) m[k] = plain(v.opt(k)) }
        is JSONArray -> ArrayList<Any?>().also { l -> for (i in 0 until v.length()) l.add(plain(v.opt(i))) }
        else -> v
    }

    private fun f2(x: Float) = String.format(Locale.US, "%.2f", x)

    const val ANIM_REFERENCE = "Animation state machines (Lua and JS, beta 77). A model with a skin plays clips; a machine decides which clip plays from a few numbers you send. " +
        "Define it once: kb.scene(layer, { objects = { hero = { anim = { machine = { params = { speed = 0, grounded = true, jump = \"trigger\" }, " +
        "start = \"idle\", states = { idle = { clip = \"Idle\" }, move = { blend = \"speed\", clips = { { 0, \"Walk\" }, { 4, \"Run\" } } }, air = { clip = \"Jump\", loop = false } }, " +
        "transitions = { { from = \"idle\", to = \"move\", when = \"speed > 0.1\", fade = 0.2 }, { from = \"move\", to = \"idle\", when = \"speed <= 0.1\" }, { from = \"any\", to = \"air\", when = \"jump\", fade = 0.1 }, { from = \"air\", to = \"idle\", exit = 0.95 } } } } } } }). " +
        "Then each frame send only numbers: anim = { params = { speed = 2.4, grounded = true } } and anim = { trigger = \"jump\" }. " +
        "A blend state mixes the two clips next to the parameter (walk to run by speed). A rule is \"speed > 0.1\" (also >=, <, <=, ==, !=), \"grounded\", \"!grounded\" or a trigger name; a list of rules must all hold. " +
        "exit = 0.9 waits until the state has played that far (0 to 1). fade is seconds (default 0.2); interrupt = true lets a transition start while another fades. " +
        "Layers play on some bones only: machine.layers = { upper = { mask = { \"Spine\" }, weight = 1, start = \"none\", states = { ... }, transitions = { ... } } } (a mask bone moves with everything below it); change a layer's strength with anim = { weights = { upper = 0.5 } }. " +
        "Limits: 4 layers, 16 states and 64 transitions a layer, 8 clips in a blend, 16 parameters. anim = false or machine = false goes back to plain clips. " +
        "The log shows \"anim: machine with N layers ...\", each change (\"anim: idle -> move (fade 0.20 s)\", the first 12) and every mistake (unknown parameter, missing clip, bad rule). Check kb.supports(\"animMachine\"). Use check_anim to try a definition without the phone."

    const val PARTICLE_REFERENCE = "3D particles (Lua and JS, beta 77). The engine moves the particles from fixed pools, so the script only starts, moves and stops emitters: " +
        "kb.scene(layer, { particles = { smoke = { pos = { 0, 1, 0 }, rate = 12, life = { 0.8, 1.4 }, speed = { 0.5, 1 }, dir = { 0, 1, 0 }, spread = 25, gravity = -0.2, drag = 0.5, size = { 0.2, 0.9 }, " +
        "color = { 0.6, 0.6, 0.6, 0.6 }, colorEnd = { 0.6, 0.6, 0.6, 0 }, spin = { -40, 40 }, shape = \"soft\", max = 48 } } }). " +
        "Ranges are a number or { min, max }. shape is soft (default, a round fade), disc (a hard circle) or square (no picture, the cheapest). A patch changes only the fields it names, so { smoke = { pos = { 1, 1, 0 } } } moves the emitter; " +
        "burst = 20 sends 20 at once (put it in a patch each time); on = false stops sending while old particles finish; smoke = false removes the emitter; particles = false removes all. jitter spreads the start place; seed makes a run repeat. " +
        "Costs and caps (they follow the quality tier, so Auto thins them on a slow phone): up to 16 emitters, 256 particles each and 800 in a scene on High; Medium 128 / 400 and 80% of the rate; Low 64 / 160 and half the rate. " +
        "Asking for more is cut to the cap and the log says so. If the particles cost more than about 2 ms a frame the engine thins the spawn rate by itself (down to 20%). " +
        "Every particle is a camera-facing quad drawn through the instanced path, see-through, without depth writes and without additive blending, so a big particle that fills the screen costs fill rate: keep size small on a cheap phone. Particles do not cast shadows. " +
        "Not drawn when the old drawing path is chosen in Diagnostics -> Tests. Particles belong to the running scene: they are not saved in scene files. The log shows \"particles: emitter smoke ...\", cap and thinning notes. Check kb.supports(\"particles3d\"). Use check_particles to try a definition without the phone."

    private fun linesOf(stored: String?, words: List<String>, limit: Int = 30): String =
        stored?.let { PluginPackage.read(it, "main.lua") }?.lines()?.withIndex()
            ?.filter { (_, l) -> words.any { it in l } }?.take(limit)
            ?.joinToString("\n") { (i, l) -> "${i + 1}: ${l.trim().take(160)}" }.orEmpty()

    // ---- check_anim

    private fun clipNames(def: AnimMachineDef): List<String> {
        val out = LinkedHashSet<String>()
        for (l in def.layers) for (s in l.states) { s.clip?.let { out.add(it) }; for (b in s.blend) out.add(b.clip) }
        return out.toList()
    }

    private fun dummySkeleton() = Skeleton(
        arrayOf("root"), intArrayOf(-1), FloatArray(3), floatArrayOf(0f, 0f, 0f, 1f), floatArrayOf(1f, 1f, 1f),
        intArrayOf(0), floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
    )

    fun checkAnim(a: JSONObject): String {
        val raw = plain(a.opt("machine")) as? Map<*, *> ?: throw McpError("E_ARGS", "Argument \"machine\" must be an object.", "Send the table you give to anim = { machine = ... }, as JSON.")
        val def = AnimMachineParser.parse(raw)
        val sb = StringBuilder()
        val machine = AnimMachine(def)
        machine.drainLog { sb.append(it).append('\n') }
        if (def.layers.isEmpty()) return sb.append("The engine would not play anything: the machine has no usable state.").toString()
        // clip lengths: the ones the caller gives, one second for the rest
        val given = a.optJSONObject("clips")
        val names = clipNames(def)
        val assumed = ArrayList<String>()
        val clips = LinkedHashMap<String, AnimClip>()
        for (n in names) {
            val d = given?.let { if (it.has(n)) it.optDouble(n, 1.0) else null } ?: run { assumed.add(n); 1.0 }
            val dur = d.toFloat().coerceIn(0.05f, 600f)
            clips[n] = AnimClip(n, listOf(AnimChannel(0, AnimChannel.T, floatArrayOf(0f, dur), FloatArray(6), AnimChannel.LINEAR)))
        }
        given?.keys()?.forEach { k -> if (k !in names) sb.append("note: clip \"").append(k).append("\" is not used by any state\n") }
        if (assumed.isNotEmpty()) sb.append("note: no length given for ${assumed.joinToString { "\"$it\"" }}, one second is used (send clips = { Walk = 0.8 })\n")
        // the events: { at, params, trigger, weights } in seconds
        class Ev(val at: Float, val patch: Map<*, *>)
        val events = ArrayList<Ev>()
        val steps = a.optJSONArray("steps")
        if (steps != null) for (i in 0 until minOf(steps.length(), 200)) {
            val o = steps.optJSONObject(i) ?: continue
            events.add(Ev(o.optDouble("at", 0.0).toFloat().coerceIn(0f, 120f), plain(o) as Map<*, *>))
        }
        events.sortBy { it.at }
        val seconds = a.optDouble("seconds", 3.0).toFloat().coerceIn(0.1f, 60f)
        val sk = dummySkeleton()
        val t = FloatArray(3); val r = FloatArray(4); val s = FloatArray(3)
        val base = 1_000_000_000L
        fun now(sec: Float) = base + (sec * 1e9f).toLong()
        sb.append("timeline (seconds: layer states with weights):\n")
        var lastKey = ""
        var next = 0
        var time = 0f
        var lines = 0
        val tick = 1f / 30f
        val total = (seconds / tick).toInt()
        for (k in 0..total) {
            time = k * tick
            while (next < events.size && events[next].at <= time + 1e-4f) {
                machine.applyPatch(events[next].patch)
                if (lines < 80) { sb.append(String.format(Locale.US, "%6.2f  <- %s\n", time, describeEvent(events[next].patch))); lines++ }
                next++
            }
            System.arraycopy(sk.restT, 0, t, 0, 3); System.arraycopy(sk.restR, 0, r, 0, 4); System.arraycopy(sk.restS, 0, s, 0, 3)
            machine.evaluate(sk, clips, now(time), t, r, s)
            val key = def.layers.indices.joinToString(" | ") { li ->
                (if (def.layers.size > 1) def.layers[li].name + ": " else "") + machine.activeStates(li).joinToString(" + ") { "${it.first} ${f2(it.second)}" }
            }
            // print when the set of states changes, and at the start; weights moving inside a fade are not each printed
            val setKey = def.layers.indices.joinToString("|") { li -> machine.activeStates(li).joinToString("+") { it.first } }
            if (setKey != lastKey && lines < 80) { sb.append(String.format(Locale.US, "%6.2f  %s\n", time, key)); lines++ }
            lastKey = setKey
        }
        if (lines >= 80) sb.append("(more lines were left out)\n")
        sb.append("end: ")
        sb.append(def.layers.indices.joinToString(" | ") { li -> (if (def.layers.size > 1) def.layers[li].name + ": " else "") + (machine.currentState(li) ?: "-") })
        // the log lines the game would have written for the changes
        val changes = ArrayList<String>()
        machine.drainLog { changes.add(it) }
        if (changes.isNotEmpty()) sb.append("\nlog:\n").append(changes.joinToString("\n"))
        return sb.toString()
    }

    private fun describeEvent(m: Map<*, *>): String {
        val parts = ArrayList<String>()
        (m["params"] as? Map<*, *>)?.let { p -> parts.add("params " + p.entries.joinToString(", ") { "${it.key}=${it.value}" }) }
        m["trigger"]?.let { parts.add("trigger $it") }
        (m["weights"] as? Map<*, *>)?.let { p -> parts.add("weights " + p.entries.joinToString(", ") { "${it.key}=${it.value}" }) }
        return parts.joinToString("; ").ifEmpty { "(nothing)" }
    }

    // ---- check_particles

    fun checkParticles(a: JSONObject): String {
        val raw = plain(a.opt("particles")) as? Map<*, *> ?: throw McpError("E_ARGS", "Argument \"particles\" must be an object of emitters.", "Send the table you give to particles = ..., as JSON, for example {\"smoke\":{\"rate\":12}}.")
        val seconds = a.optDouble("seconds", 4.0).toFloat().coerceIn(0.5f, 30f)
        val which = a.optString("tier", "all").lowercase()
        val tiers = when (which) {
            "low", "medium", "high" -> listOf(which)
            "all", "" -> listOf("low", "medium", "high")
            else -> throw McpError("E_ARGS", "Argument \"tier\" must be low, medium, high or all.", "Send \"all\" to compare the three.")
        }
        val sb = StringBuilder()
        val first = Particle3dSystem()
        first.applyPatch(raw)
        first.drainLog { sb.append(it).append('\n') }
        if (first.emitterCount == 0) return sb.append("The engine would start no emitter.").toString()
        sb.append("dry run of ${String.format(Locale.US, "%.1f", seconds)} s at 30 steps a second (the draw cost is not measured, only the counts):\n")
        for (id in tiers) {
            val caps = ParticleCaps.forTier(id)
            val ps = Particle3dSystem()
            ps.applyPatch(raw)
            ps.drainLog { }
            val base = 1_000_000_000L
            val tick = 1f / 30f
            var peak = 0
            var sum = 0L
            var k = 0
            val n = (seconds / tick).toInt()
            ps.update(base, caps)
            for (i in 1..n) {
                ps.update(base + (i * tick * 1e9f).toLong(), caps)
                peak = maxOf(peak, ps.alive); sum += ps.alive; k++
            }
            sb.append(String.format(Locale.US, "%-6s caps %d each / %d in all, rate x%.1f: alive at the end %d, peak %d, average %d, refused %d\n", id, caps.perEmitter, caps.total, caps.spawnScale, ps.alive, peak, if (k > 0) (sum / k).toInt() else 0, ps.droppedTotal))
            val seen = ArrayList<String>()
            ps.drainLog { seen.add(it) }
            for (l in seen) if ("tier allows" in l) sb.append("       ").append(l).append('\n')
        }
        val each = first.describe()
        sb.append("emitters:\n")
        // describe() of the fresh system has nothing alive; say what was asked for
        for (l in each) sb.append("  ").append(l.substringBefore(", spawned")).append('\n')
        return sb.toString().trimEnd()
    }

    fun tools(w: StudioWriter): List<McpTool> {
        fun kit(name: String, title: String, description: String, doc: String, reference: String, words: List<String>) = McpTool(
            name, title, description, """{"type":"object","properties":{"project":{"type":"string"}}}""", doc, readOnly = true
        ) { a ->
            val lines = linesOf(w.stored(a.optString("project")), words)
            reference + if (lines.isNotEmpty()) "\n\nMatching lines in main.lua:\n$lines" else ""
        }
        return listOf(
            kit(
                "anim_kit", "Animation state machine reference",
                "Explains animation state machines (anim = { machine = ... }, params, triggers, blend states, layers with bone masks) and shows the machine lines of a project's main.lua.",
                "Call it before you animate a character. Then try your definition with check_anim.", ANIM_REFERENCE, listOf("machine", "trigger", "anim")
            ),
            McpTool(
                "check_anim", "Try an animation state machine",
                "Runs a machine definition through the engine's own parser and plays it for a few seconds against a list of events, without a phone or a game. Tells what is wrong and which states play when.",
                """{"type":"object","properties":{"machine":{"type":"object","description":"The table you give to anim = { machine = ... }."},"clips":{"type":"object","description":"Clip name to length in seconds, for example {\"Walk\":0.8,\"Run\":0.6}. A clip without a length counts one second."},"steps":{"type":"array","description":"Events: { at: seconds, params: {name: value}, trigger: name, weights: {layer: 0..1} }.","items":{"type":"object"}},"seconds":{"type":"number","description":"How long to play, 0.1 to 60, default 3."}},"required":["machine"]}""",
                "Example: machine = {params:{speed:0},start:\"idle\",states:{idle:{clip:\"Idle\"},run:{clip:\"Run\"}},transitions:[{from:\"idle\",to:\"run\",when:\"speed > 0.1\"}]} with steps = [{at:0.5,params:{speed:2}}] shows idle, then a 0.2 s fade to run at 0.5 s. " +
                    "The answer lists the engine's problem lines first (the same ones the game's log would show), then the state changes with their weights, then the end state. It changes nothing and needs no Write switch.",
                readOnly = true
            ) { a -> checkAnim(a) },
            kit(
                "particle_kit", "3D particles reference",
                "Explains 3D particle emitters (particles = { name = { rate, life, speed, size, color, shape, max, ... } }), the caps of each quality tier and what particles cost, and shows the particle lines of a project's main.lua.",
                "Call it before you add smoke, sparks, dust or rain. Then try your emitters with check_particles.", PARTICLE_REFERENCE, listOf("particles", "burst")
            ),
            McpTool(
                "check_particles", "Try 3D particle emitters",
                "Runs emitter definitions through the engine's own parser and simulates them for a few seconds on each quality tier, without a phone or a game. Tells what is wrong and how many particles would be alive.",
                """{"type":"object","properties":{"particles":{"type":"object","description":"The table you give to particles = ..., emitter name to fields."},"seconds":{"type":"number","description":"How long to simulate, 0.5 to 30, default 4."},"tier":{"type":"string","enum":["low","medium","high","all"],"description":"Default all."}},"required":["particles"]}""",
                "Example: particles = {smoke:{rate:40,life:3,max:200}} on all tiers shows High keeping about 120 alive while Low is cut to 64 and says so. The numbers are counts, not a measurement of the draw cost: " +
                    "the cost depends on size and fill, so test the real scene on the phone and read the report. It changes nothing and needs no Write switch.",
                readOnly = true
            ) { a -> checkParticles(a) }
        )
    }
}
