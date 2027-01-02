package com.expressive.keyboard

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2

/**
 * 12.3.0 beta 39: parent and child objects. An object with a `parent` keeps pos, rot and scale relative to that object.
 * Stored values are never changed: only the copies made for drawing (and the Studio's view) hold world values.
 * A child of a parent that does not exist is not drawn. A loop of parents counts as no parent.
 * Position is exact. A parent with unequal scale and a turned child would need a slant, which pos, rot and scale cannot hold.
 */
internal object SceneParents {
    private const val MAX_DEPTH = 32

    class Xf(val pos: FloatArray, val rot: FloatArray, val scale: FloatArray, val visible: Boolean)

    private fun own(o: SceneObject) = Xf(o.pos, o.rot, o.scale, o.visible)

    /** The world place of [o], or null when a parent in its chain does not exist. */
    fun worldOf(map: Map<String, SceneObject>, o: SceneObject): Xf? {
        if (o.parent == null) return own(o)
        val chain = ArrayList<SceneObject>(4)
        chain.add(o)
        var at = o
        while (true) {
            val p = at.parent ?: break
            val next = map[p] ?: return null
            if (chain.size >= MAX_DEPTH || chain.any { it === next }) return own(o)
            chain.add(next)
            at = next
        }
        var x = own(chain[chain.size - 1])
        for (i in chain.size - 2 downTo 0) x = combine(x, chain[i])
        return x
    }

    private fun zero(r: FloatArray) = r[0] == 0f && r[1] == 0f && r[2] == 0f
    private fun safe(v: Float) = if (abs(v) < 0.000001f) 1f else v
    private fun matrix(r: FloatArray) = Mat4.rotation(r[0], r[1], r[2])

    /** A parent's world place with its turn as a matrix, worked out once for all its children. */
    private class Node(val x: Xf, val m: FloatArray)

    private fun one(s: FloatArray) = s[0] == 1f && s[1] == 1f && s[2] == 1f

    private fun node(map: Map<String, SceneObject>, o: SceneObject, cache: HashMap<String, Node>): Node = cache[o.id] ?: run {
        val p = o.parent
        val x = if (p == null) own(o) else node(map, map.getValue(p), cache).let { combine(it.x, it.m, o) }
        EngineCounters.parentsSolved.incrementAndGet()
        Node(x, matrix(x.rot)).also { cache[o.id] = it }
    }

    /** 12.3.0 beta 65: [worldOf] for many children of the same parents. [o] has a parent. */
    private fun cachedWorld(map: Map<String, SceneObject>, o: SceneObject, cache: HashMap<String, Node>): Xf? {
        // a missing parent or a loop, found the same way as in worldOf
        var at = o
        var n = 0
        while (true) {
            val p = at.parent ?: break
            at = map[p] ?: return null
            if (++n >= MAX_DEPTH) return own(o)
        }
        val up = node(map, map.getValue(o.parent!!), cache)
        return combine(up.x, up.m, o)
    }

    private fun combine(p: Xf, c: SceneObject): Xf = combine(p, matrix(p.rot), c)

    private fun combine(p: Xf, m: FloatArray, c: SceneObject): Xf {
        val x = c.pos[0] * p.scale[0]
        val y = c.pos[1] * p.scale[1]
        val z = c.pos[2] * p.scale[2]
        val pos = floatArrayOf(
            p.pos[0] + m[0] * x + m[4] * y + m[8] * z,
            p.pos[1] + m[1] * x + m[5] * y + m[9] * z,
            p.pos[2] + m[2] * x + m[6] * y + m[10] * z
        )
        val rot = when {
            zero(p.rot) -> c.rot
            zero(c.rot) -> p.rot
            else -> euler(Mat4.multiply(m, matrix(c.rot)))
        }
        // nothing writes into these arrays, so one that does not change is shared
        val scale = when {
            one(c.scale) -> p.scale
            one(p.scale) -> c.scale
            else -> floatArrayOf(p.scale[0] * c.scale[0], p.scale[1] * c.scale[1], p.scale[2] * c.scale[2])
        }
        return Xf(pos, rot, scale, p.visible && c.visible)
    }

    /** Degrees of a rotation matrix made by [Mat4.rotation] (Y * X * Z). */
    private fun euler(m: FloatArray): FloatArray {
        val s = (-m[9]).coerceIn(-1f, 1f)
        val x = asin(s)
        val y: Float
        val z: Float
        if (abs(s) < 0.999999f) {
            y = atan2(m[8], m[10])
            z = atan2(m[1], m[5])
        } else {
            y = atan2(-m[2], m[0])
            z = 0f
        }
        val d = (180.0 / Math.PI).toFloat()
        return floatArrayOf(x * d, y * d, z * d)
    }

    /** A world value of [field] (`pos`, `rot` or `scale`) as the value a child of [parent] stores. */
    fun toLocal(map: Map<String, SceneObject>, parent: String?, field: String, v: FloatArray): FloatArray {
        val po = parent?.let { map[it] } ?: return v
        val p = worldOf(map, po) ?: return v
        return when (field) {
            "pos" -> {
                val m = matrix(p.rot)
                val x = v[0] - p.pos[0]
                val y = v[1] - p.pos[1]
                val z = v[2] - p.pos[2]
                floatArrayOf(
                    (m[0] * x + m[1] * y + m[2] * z) / safe(p.scale[0]),
                    (m[4] * x + m[5] * y + m[6] * z) / safe(p.scale[1]),
                    (m[8] * x + m[9] * y + m[10] * z) / safe(p.scale[2])
                )
            }
            "rot" -> if (zero(p.rot)) v else {
                val m = matrix(p.rot)
                val t = Mat4.identity()
                for (r in 0 until 3) for (c in 0 until 3) t[c * 4 + r] = m[r * 4 + c]
                euler(Mat4.multiply(t, matrix(v)))
            }
            else -> floatArrayOf(v[0] / safe(p.scale[0]), v[1] / safe(p.scale[1]), v[2] / safe(p.scale[2]))
        }
    }

    /** The patch fields that give [o] the parent [parent] (null: none) and keep it where it stands. */
    fun reparent(map: Map<String, SceneObject>, o: SceneObject, parent: String?): Map<String, Any?> {
        val w = worldOf(map, o) ?: own(o)
        return linkedMapOf<String, Any?>(
            "parent" to (parent ?: false),
            "pos" to toLocal(map, parent, "pos", w.pos).toList(),
            "rot" to toLocal(map, parent, "rot", w.rot).toList(),
            "scale" to toLocal(map, parent, "scale", w.scale).toList()
        )
    }

    /** True when [id] is [ancestor] or sits somewhere under it. */
    fun isUnder(map: Map<String, SceneObject>, id: String, ancestor: String): Boolean {
        var at: String? = id
        var n = 0
        while (at != null && n++ <= MAX_DEPTH) {
            if (at == ancestor) return true
            at = map[at]?.parent
        }
        return false
    }

    /** [state] with every child in its world place, for looking at only. The same state comes back when nothing has a parent. */
    fun view(state: SceneState): SceneState {
        if (!state.parented) return state
        val out = LinkedHashMap<String, SceneObject>(state.objects.size * 2)
        for ((k, o) in state.objects) out[k] = if (o.parent == null) o else placed(o, worldOf(state.objects, o))
        return SceneState(state.camera, state.ambient, state.fog, state.lights, out).also {
            it.render = state.render
            it.particles = state.particles
            it.parented = true
        }
    }

    private fun placed(o: SceneObject, w: Xf?): SceneObject = o.copy().also { c ->
        if (w == null) c.visible = false
        else {
            c.pos = w.pos
            c.rot = w.rot
            c.scale = w.scale
            c.visible = w.visible
        }
    }

    /**
     * Puts the children of [drawn], a copy for drawing of [live], into their world places. A child that is already right is left
     * alone, so a scene that stands still makes no new objects.
     */
    fun resolve(live: SceneState, drawn: SceneState, moveInPlace: Boolean = false) {
        val out = drawn.objects
        var cache: HashMap<String, Node>? = null
        for (v in live.children()) {
            if (v.parent == null) continue
            val d = out[v.id] ?: continue
            // 12.3.0 beta 55: nothing in the chain changed since this drawn object was placed
            val key = chainKey(live.objects, v)
            if (d.placedKey == key) continue
            val w = cachedWorld(live.objects, v, cache ?: HashMap<String, Node>().also { cache = it })
            EngineCounters.childrenPlaced.incrementAndGet()
            val pos = w?.pos ?: v.pos
            val rot = w?.rot ?: v.rot
            val scale = w?.scale ?: v.scale
            val visible = w?.visible ?: false
            if (d.visible == visible && d.pos.contentEquals(pos) && d.rot.contentEquals(rot) && d.scale.contentEquals(scale)) {
                d.placedKey = key
                continue
            }
            // 12.3.0 beta 62, fast lane: only the world place changed, so the drawn copy stays
            if (moveInPlace && d.model == v.model && d.visible == visible && d.material === v.material && d.anim === v.anim && d.pose === v.pose && d.parent == v.parent) {
                d.pos = pos
                d.rot = rot
                d.scale = scale
                d.srcRev = v.rev
                d.placedKey = key
                d.rev = SceneObject.nextRev()
                SceneObject.reusedCopies++
                continue
            }
            val c = v.copy()
            c.srcRev = v.rev
            c.memo = d.memo
            c.pos = pos
            c.rot = rot
            c.scale = scale
            c.visible = visible
            c.placedKey = key
            out[v.id] = c
            if (drawn.shown?.replace(d, c) == false) drawn.shown = null
        }
    }

    /** The newest rev of [o] and its parents, or -1 when a parent is missing. Allocates nothing. */
    private fun chainKey(map: Map<String, SceneObject>, o: SceneObject): Int {
        var key = o.rev
        var at = o
        var n = 0
        while (n++ < MAX_DEPTH) {
            val p = at.parent ?: return key
            at = map[p] ?: return -1
            if (at.rev > key) key = at.rev
        }
        return key
    }

    class Row(val o: SceneObject, val depth: Int, val hasChildren: Boolean)

    /** [objects] as a tree in list order, without the rows under a folded object. */
    fun tree(objects: Collection<SceneObject>, folded: Set<String>): List<Row> {
        val ids = objects.mapTo(HashSet()) { it.id }
        val kids = LinkedHashMap<String, ArrayList<SceneObject>>()
        val roots = ArrayList<SceneObject>()
        for (o in objects) {
            val p = o.parent
            if (p != null && p != o.id && p in ids) kids.getOrPut(p) { ArrayList() }.add(o) else roots.add(o)
        }
        val out = ArrayList<Row>()
        val seen = HashSet<String>()
        fun hide(o: SceneObject) {
            if (seen.add(o.id)) kids[o.id]?.forEach { hide(it) }
        }
        fun add(o: SceneObject, depth: Int) {
            if (!seen.add(o.id)) return
            val c = kids[o.id]
            out.add(Row(o, depth, c != null))
            if (o.id in folded) c?.forEach { hide(it) }
            else if (depth < MAX_DEPTH) c?.forEach { add(it, depth + 1) }
        }
        roots.forEach { add(it, 0) }
        // objects in a loop of parents have no root: list them at the top level so they can be fixed
        for (o in objects) if (o.id !in seen) add(o, 0)
        return out
    }
}
