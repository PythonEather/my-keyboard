package com.expressive.keyboard

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * 12.3.0 beta 51: what a creator changed on single objects of a scene that the game's code makes (studio/objects.json).
 * A field is kept as the value the game had ("from") and the value the creator chose ("to"). The creator's value always wins, also
 * when the game picks a different one on every start. An object the game keeps moving (pos, rot) still moves, shifted by to - from.
 * The game's collision follows an edited object (see [ColliderFollow]).
 */
internal object SceneEdits {
    const val PATH = "studio/objects.json"
    private val FIELDS = listOf("pos", "rot", "scale", "visible", "parent")
    /** This many different values from the game in one run: the game is moving the object, it is not only placing it. */
    private const val MOVING = 3

    /** What one running scene knows about one edited object: the game's latest value, ours, and how often the game changed it. */
    class Run {
        val game: MutableMap<String, Any?> = java.util.Collections.synchronizedMap(HashMap<String, Any?>())
        val applied: MutableMap<String, Any?> = java.util.Collections.synchronizedMap(HashMap<String, Any?>())
        val moves: MutableMap<String, Int> = java.util.Collections.synchronizedMap(HashMap<String, Int>())
        // 12.3.0 beta 55: what was last looked at, so an object and an edit that did not change are not compared again
        @Volatile var seenObject: SceneObject? = null
        @Volatile var seenRev = 0
        @Volatile var seenEdit: Edit? = null
        fun forget(name: String) { game.remove(name); applied.remove(name); moves.remove(name) }
    }

    /** Never changed after it is made: the GL thread and the script read it while the Studio replaces it. */
    class Edit(
        val from: Map<String, Any?> = emptyMap(), val to: Map<String, Any?> = emptyMap(),
        /** All fields of an object the creator added, or null. */
        val add: Map<String, Any?>? = null,
        val gone: Boolean = false,
        /** "stay" or "move" when the creator chose how the object behaves while playing; null: decided by what the game does. */
        val mode: String? = null
    ) {
        val empty: Boolean get() = from.isEmpty() && add == null && !gone
    }

    /** plugin id, then layer id, then object id. */
    private val map = ConcurrentHashMap<String, ConcurrentHashMap<String, ConcurrentHashMap<String, Edit>>>()
    private val lastText = ConcurrentHashMap<String, String>()

    /** Goes up with every change, so that collision is only looked at again then. */
    @Volatile var version = 0
        private set

    /** Goes up when the game places an edited object somewhere new, so that collision looks for owners again. */
    @Volatile var layout = 0
        private set

    fun has(pluginId: String): Boolean = map[pluginId]?.values?.any { it.isNotEmpty() } == true

    fun layers(pluginId: String): List<String> = map[pluginId]?.keys?.toList().orEmpty()

    fun setMode(key: String, id: String, mode: String?) {
        val layer = map[key.substringBefore('/')]?.get(key.substringAfter('/')) ?: return
        val e = layer[id] ?: return
        layer[id] = Edit(e.from, e.to, e.add, e.gone, mode)
        version++
    }

    /** [key] is the live scene's `<plugin id>/<layer id>`. */
    fun of(key: String): Map<String, Edit>? {
        if (map.isEmpty()) return null   // asked after every patch of every game
        return map[key.substringBefore('/')]?.get(key.substringAfter('/'))?.takeIf { it.isNotEmpty() }
    }

    // ---- the file

    /** Takes over the file's text. The text this object wrote last is left alone, so an older file never undoes a newer change. */
    fun load(pluginId: String, text: String?): Boolean {
        val t = text.orEmpty()
        if (lastText[pluginId].orEmpty() == t) return false
        lastText[pluginId] = t
        val layers = ConcurrentHashMap<String, ConcurrentHashMap<String, Edit>>()
        for ((layer, objects) in SceneWorldFile.decode(text).orEmpty()) {
            val out = ConcurrentHashMap<String, Edit>()
            for ((id, v) in (objects as? Map<*, *>).orEmpty()) {
                val m = v as? Map<*, *> ?: continue
                out[id.toString()] = Edit(fields(m["from"]), fields(m["to"]), (m["add"] as? Map<*, *>)?.let { fields(it) }, m["gone"] == true, m["mode"] as? String)
            }
            layers[layer] = out
        }
        if (layers.isEmpty()) map.remove(pluginId) else map[pluginId] = layers
        version++
        return true
    }

    fun encode(pluginId: String): String {
        val all = LinkedHashMap<String, Any?>()
        for ((layer, objects) in map[pluginId].orEmpty()) {
            if (objects.isEmpty()) continue
            all[layer] = objects.entries.sortedBy { it.key }.associate { (id, e) ->
                val m = LinkedHashMap<String, Any?>()
                if (e.from.isNotEmpty()) { m["from"] = e.from; m["to"] = e.to }
                if (e.add != null) m["add"] = e.add
                if (e.gone) m["gone"] = true
                if (e.mode != null) m["mode"] = e.mode
                id to m
            }
        }
        return SceneWorldFile.encode(all).also { lastText[pluginId] = it }
    }

    private fun fields(v: Any?): Map<String, Any?> =
        (v as? Map<*, *>).orEmpty().entries.associate { it.key.toString() to it.value }

    // ---- recording what the creator does

    /** [now] is the object as it is before the change ([value] is its entry in a patch's `objects`: fields, or null to remove it). */
    fun record(key: String, id: String, now: SceneObject?, value: Any?, run: Run? = null) {
        val layer = map.getOrPut(key.substringBefore('/')) { ConcurrentHashMap() }.getOrPut(key.substringAfter('/')) { ConcurrentHashMap() }
        val old = layer[id]
        val e = old ?: Edit()
        val new: Edit = if (value == null) {
            if (e.add != null) Edit() else Edit(e.from, e.to, null, true)
        } else {
            val m = value as? Map<*, *> ?: return
            when {
                e.add != null -> Edit(add = merged(e.add, m))
                now == null && e.gone -> Edit(e.from, e.to)   // a delete taken back
                now == null && m["model"] is String -> Edit(add = fields(m))
                now == null -> return
                else -> changed(e, now, m, run)
            }
        }
        if (new.empty) layer.remove(id)
        else layer[id] = if (new.add == null && e.mode != null) Edit(new.from, new.to, new.add, new.gone, e.mode) else new
        version++
    }

    fun forget(key: String, id: String) {
        map[key.substringBefore('/')]?.get(key.substringAfter('/'))?.remove(id)
        version++
    }

    fun clear(key: String) {
        map[key.substringBefore('/')]?.remove(key.substringAfter('/'))
        version++
    }

    private fun merged(a: Map<String, Any?>, b: Map<*, *>): Map<String, Any?> {
        val out = LinkedHashMap(a)
        for ((k, v) in b) {
            val name = k.toString()
            out[name] = if (name == "material" && v is Map<*, *>) fields(out[name]) + fields(v) else plain(v)
        }
        return out
    }

    private fun changed(e: Edit, now: SceneObject, m: Map<*, *>, run: Run?): Edit {
        val from = LinkedHashMap(e.from)
        val to = LinkedHashMap(e.to)
        val asked = ArrayList<Pair<String, Any?>>()
        for (f in FIELDS) if (m.containsKey(f)) asked += f to m[f]
        (m["material"] as? Map<*, *>)?.forEach { (k, v) -> asked += "material.$k" to v }
        for ((name, v) in asked) {
            val current = valueOf(now, name)
            val next = norm(name, v)
            if (!e.to.containsKey(name)) run?.forget(name)   // a field edited for the first time starts clean
            // "from" stays the game's own value while the creator's value is on the object
            if (run != null && run.game.containsKey(name)) from[name] = run.game[name]
            else if (!from.containsKey(name) || !same(current, norm(name, to[name]))) from[name] = current
            to[name] = next
            if (same(from[name], next)) { from.remove(name); to.remove(name); run?.forget(name) }
        }
        return Edit(from, to, null, false)
    }

    // ---- putting it on a scene

    /** Puts the kept changes on [state]. Called after every patch of the game, so it does nothing fast when there are none. */
    fun lay(key: String, state: SceneState) {
        val edits = of(key) ?: return
        var out: LinkedHashMap<String, Any?>? = null
        for ((id, e) in edits) {
            val o = state.objects[id]
            val change: Map<String, Any?>?
            if (o == null) change = e.add
            else {
                val run = state.kept.getOrPut(id) { Run() }
                if (run.seenObject === o && run.seenRev == o.rev && run.seenEdit === e) continue
                change = if (e.gone) { if (o.visible) mapOf("visible" to false) else null } else held(o, e, run)
                run.seenObject = o
                run.seenEdit = e
                // a change is about to be applied, which gives the object a new rev: it is looked at once more next time
                run.seenRev = if (change == null) o.rev else 0
            }
            if (change != null) (out ?: LinkedHashMap<String, Any?>().also { out = it })[id] = change
        }
        out?.let { state.apply(mapOf("objects" to it)) }
    }

    /** What must change on [o] so that it shows the creator's values. Null when it already does. */
    private fun held(o: SceneObject, e: Edit, run: Run): Map<String, Any?>? {
        var out: LinkedHashMap<String, Any?>? = null
        var material: LinkedHashMap<String, Any?>? = null
        for ((name, raw) in e.to) {
            val mine = norm(name, raw)
            val now = valueOf(o, name)
            // neither our value nor what we put there last: the game wrote it
            if (!same(now, mine) && !(run.applied.containsKey(name) && same(now, run.applied[name]))) {
                if (run.game.containsKey(name) && !same(now, run.game[name])) run.moves[name] = (run.moves[name] ?: 0) + 1
                // only the first few times: an object the game drives every frame must not rebuild collision every frame
                if ((name == "pos" || name == "rot" || name == "scale") && (run.moves[name] ?: 0) < MOVING && !same(now, run.game[name])) layout++
                run.game[name] = now
            }
            val want = placed(e, run, name, mine)
            run.applied[name] = want
            if (same(now, want)) continue
            val m = out ?: LinkedHashMap<String, Any?>().also { out = it }
            if (name.startsWith("material.")) {
                val mm = material ?: LinkedHashMap<String, Any?>().also { material = it; m["material"] = it }
                mm[name.removePrefix("material.")] = want
            } else m[name] = want
        }
        return out
    }

    /** What [name] shows: the creator's value, or for an object that moves in play the game's value shifted by the edit. */
    fun placed(e: Edit, run: Run?, name: String, mine: Any?): Any? {
        if (run == null || (name != "pos" && name != "rot")) return mine
        val moving = e.mode == "move" || (e.mode == null && (run.moves[name] ?: 0) >= MOVING)
        return if (moving) shifted(run.game[name], e.from[name], mine) else mine
    }

    /** game + (to - from), for lists of numbers. */
    private fun shifted(game: Any?, from: Any?, to: Any?): Any? {
        val g = game as? List<*> ?: return to
        val f = from as? List<*> ?: return to
        val t = to as? List<*> ?: return to
        if (g.size != f.size || g.size != t.size) return to
        return g.indices.map { num(g[it]) + num(t[it]) - num(f[it]) }
    }

    private fun num(v: Any?): Float = (v as? Number)?.toFloat() ?: 0f

    /** The patch `objects` that takes the kept changes off a running scene again. A deleted object comes back on the next start. */
    fun undo(key: String, state: SceneState): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for ((id, e) in of(key).orEmpty()) {
            if (state.objects[id] == null) continue
            if (e.add != null) { out[id] = null; continue }
            val m = LinkedHashMap<String, Any?>()
            if (e.gone) m["visible"] = true
            val material = LinkedHashMap<String, Any?>()
            val run = state.kept[id]
            for (name in e.to.keys) {
                val v = if (run != null && run.game.containsKey(name)) run.game[name] else e.from[name]
                if (name.startsWith("material.")) material[name.removePrefix("material.")] = v else m[name] = v
            }
            if (material.isNotEmpty()) m["material"] = material
            if (m.isNotEmpty()) out[id] = m
        }
        return out
    }

    /** `kb.sceneEdits(layer)`: for a game that does its own collision or keeps its own lists of positions. */
    fun report(pluginId: String, layer: String): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for ((id, e) in map[pluginId]?.get(layer).orEmpty()) {
            val m = LinkedHashMap<String, Any?>()
            if (e.add != null) { m.putAll(e.add); m["added"] = true } else {
                m.putAll(e.to)
                if (e.from["pos"] != null) m["was"] = e.from["pos"]
                if (e.gone) m["gone"] = true
            }
            out[id] = m
        }
        return out
    }

    private fun valueOf(o: SceneObject, name: String): Any? = when (name) {
        "pos" -> o.pos.toList()
        "rot" -> o.rot.toList()
        "scale" -> o.scale.toList()
        "visible" -> o.visible
        "parent" -> o.parent.orEmpty()
        else -> norm(name, SceneFile.material(o.material)?.get(name.removePrefix("material.")))
    }

    private fun plain(v: Any?): Any? = if (v is FloatArray) v.toList() else v

    private fun norm(name: String, v: Any?): Any? = when {
        name == "parent" -> (v as? String).orEmpty()
        name == "scale" && v is Number -> listOf(v, v, v)
        v != null && (name == "material.color" || name == "material.emissive") -> SceneValues.color(v, floatArrayOf(0f, 0f, 0f, 1f)).toList()
        else -> plain(v)
    }

    private fun same(a: Any?, b: Any?): Boolean = when {
        a is Number && b is Number -> abs(a.toDouble() - b.toDouble()) < 0.001
        a is List<*> && b is List<*> -> a.size == b.size && a.indices.all { same(a[it], b[it]) }
        else -> a == b
    }
}
