package com.expressive.keyboard

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** 12.3.0 beta 51: the local bounds of every model the renderer has loaded, by `<plugin id>/<model name>`. */
internal object SceneBounds {
    private val map = ConcurrentHashMap<String, FloatArray>()
    private val unit = floatArrayOf(-0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f)
    @Volatile var version = 0
        private set

    fun put(plugin: String, model: String, b: FloatArray) {
        if (b.size < 6) return
        val old = map.put("$plugin/$model", b.copyOf())
        if (old == null || !old.contentEquals(b)) version++
    }

    fun of(plugin: String, model: String): FloatArray? =
        map["$plugin/$model"] ?: when (model) {
            "cube", "sphere", "cylinder" -> unit
            "plane" -> floatArrayOf(-0.5f, 0f, -0.5f, 0.5f, 0f, 0.5f)
            "quad" -> floatArrayOf(-0.5f, -0.5f, 0f, 0.5f, 0.5f, 0f)
            else -> null
        }
}

/**
 * 12.3.0 beta 51: keeps the collision a game made with its objects. Each box or mesh triangle gets an owner: the scene object whose real
 * size holds it and fits it best. When the creator moves, turns, resizes or deletes that object, its collision follows. Owners are found
 * from where the game has the objects, once per scene, and again when a model finishes loading.
 */
internal class ColliderFollow {
    /**
     * [boxes]: nine numbers each (centre, half sizes, turn). A mesh keeps its lists as the script gave them (float or double).
     * A single static body (ball, capsule, hull, compound, box) has [origin] (its own position and turn, six numbers), and [boxes] is
     * then only the space it fills, used to find its owner.
     */
    class Rec(val id: Int, val boxes: FloatArray? = null, val verts: Any? = null, val indices: Any? = null, val origin: FloatArray? = null) {
        var owners: Array<String?>? = null
        var changed = false
        var sent = 0
        /** Per box (one entry for a mesh or single body): null = match by position, "" = never moves, else "layer\u0000id". */
        var links: Array<String?>? = null
        /** A mesh made from `kb.terrainMesh`: it moves with exactly that terrain object. */
        var terrain: SceneTerrain.Ref? = null
    }

    interface Send {
        fun boxes(rec: Rec, data: FloatArray)
        fun mesh(rec: Rec, verts: FloatArray, idx: IntArray)
        /** [data]: position, size factors, turn of a body with an [Rec.origin]. */
        fun pose(rec: Rec, data: FloatArray) {}
    }

    val recs = LinkedHashMap<Int, Rec>()
    // 12.3.0 beta 55: numbers, not a text made on every physics step and ray
    private var stampEdits = -1
    private var stampLayout = -1
    private var stampScenes = -1
    private var stampBounds = -1
    private var ownerStamp = ""

    fun add(rec: Rec) {
        recs[rec.id] = rec
        stampEdits = -1   // looked at again on the next sync
    }

    private class Thing(
        val key: String, val lo: FloatArray, val hi: FloatArray, val from: SceneParents.Xf, val to: SceneParents.Xf,
        val gone: Boolean, val moved: Boolean, val solid: Boolean
    )

    private var lastReport = ""
    private var missing = 0

    private fun resolve(link: String?, world: World, guess: () -> String?): String? = when {
        link == null -> guess()
        link.isEmpty() -> null
        else -> (if (link.startsWith("\u0000")) world.all.keys.firstOrNull { it.endsWith(link) } else link.takeIf { it in world.all })
            .also { if (it == null) missing++ }
    }

    private fun report(pluginId: String) {
        var linked = 0; var fixed = 0; var guessed = 0
        for (r in recs.values) {
            if (r.terrain != null) { linked++; continue }
            val owners = r.owners ?: continue
            for (i in owners.indices) {
                val l = r.links?.getOrNull(i)
                if (l == null) { if (owners[i] != null) guessed++ } else if (l.isEmpty()) fixed++ else if (owners[i] != null) linked++
            }
        }
        val text = "collision: $linked parts linked to objects, $fixed fixed, $guessed matched by position" +
            (if (missing > 0) ", $missing name an object that does not exist" else "")
        if (text != lastReport && linked + fixed + guessed + missing > 0) { lastReport = text; ScriptHost.log(pluginId, text) }
    }

    private class World(val all: Map<String, Thing>, val grid: Map<Long, List<Thing>>, val big: List<Thing>) {
        fun near(x: Float, z: Float): List<Thing> = (grid[cell(cellOf(x), cellOf(z))] ?: emptyList()) + big
    }

    /** The last data of a box record: the changed one while it is changed, else the script's own. */
    private val last = HashMap<Rec, FloatArray>()
    private val lastMesh = HashMap<Rec, Pair<FloatArray, IntArray>>()

    fun current(r: Rec): FloatArray = last[r] ?: r.boxes!!
    fun currentMesh(r: Rec): Pair<FloatArray, IntArray>? = lastMesh[r]

    /** True when something was sent to [send]. Cheap when nothing changed. */
    fun sync(pluginId: String, send: Send): Boolean {
        if (recs.isEmpty()) { last.clear(); lastMesh.clear(); return false }
        val edits = SceneEdits.version
        val layout = SceneEdits.layout
        val scenes = SceneStore.generation
        val bounds = SceneBounds.version
        if (edits == stampEdits && layout == stampLayout && scenes == stampScenes && bounds == stampBounds) return false
        fun seen() { stampEdits = edits; stampLayout = layout; stampScenes = scenes; stampBounds = bounds }
        if (!SceneEdits.has(pluginId) && recs.values.none { it.changed }) { seen(); return false }
        val states = SceneStore.states(pluginId)
        if (states.isEmpty()) return false   // the scene is not made yet: asked again
        seen()
        val kept = recs.values.toSet()
        last.keys.retainAll(kept)
        lastMesh.keys.retainAll(kept)
        val owners = "${SceneEdits.layout}/${SceneStore.generation}/${SceneBounds.version}"
        if (owners != ownerStamp) { ownerStamp = owners; for (r in recs.values) r.owners = null }
        val world = build(pluginId, states)
        var any = false
        missing = 0
        for (r in recs.values) {
            val boxes = r.boxes
            val origin = r.origin
            if (origin != null && boxes != null) {
                val data = poseFor(r, boxes, origin, world)
                if (data != null) {
                    val h = data.contentHashCode()
                    if (!r.changed || h != r.sent) { send.pose(r, data); r.changed = true; r.sent = h; any = true }
                } else if (r.changed) {
                    send.pose(r, floatArrayOf(origin[0], origin[1], origin[2], 1f, 1f, 1f, origin[3], origin[4], origin[5]))
                    r.changed = false; any = true
                }
            } else if (boxes != null) {
                val data = boxesFor(r, boxes, world)
                if (data != null) {
                    val h = data.contentHashCode()
                    if (!r.changed || h != r.sent) { send.boxes(r, data); last[r] = data; r.changed = true; r.sent = h; any = true }
                } else if (r.changed) { send.boxes(r, boxes); last.remove(r); r.changed = false; any = true }
            } else {
                val mesh = meshFor(pluginId, r, world)
                if (mesh != null) {
                    val h = mesh.first.contentHashCode() * 31 + mesh.second.contentHashCode()
                    if (!r.changed || h != r.sent) { send.mesh(r, mesh.first, mesh.second); lastMesh[r] = mesh; r.changed = true; r.sent = h; any = true }
                } else if (r.changed) {
                    val v = floats(r.verts); val i = ints(r.indices)
                    if (v != null && i != null) { send.mesh(r, v, i); lastMesh.remove(r); r.changed = false; any = true }
                }
            }
        }
        report(pluginId)
        return any
    }

    private fun build(pluginId: String, states: Map<String, SceneState>): World {
        val all = LinkedHashMap<String, Thing>()
        for ((layer, state) in states) {
            val (game, mine) = views(pluginId, layer, state)
            val edits = SceneEdits.of("$pluginId/$layer")
            for ((id, o) in game) {
                val from = SceneParents.worldOf(game, o) ?: continue
                val bounds = SceneBounds.of(pluginId, o.model)
                // an object without a model (a group) can still own colliders that name it
                val local = bounds ?: floatArrayOf(-0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f)
                val to = mine[id]?.let { SceneParents.worldOf(mine, it) } ?: from
                val m = Mat4.rotation(from.rot[0], from.rot[1], from.rot[2])
                val lo = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
                val hi = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
                val p = FloatArray(3)
                for (c in 0 until 8) {
                    Mat4.transformPoint(
                        m, local[if (c and 1 == 0) 0 else 3] * from.scale[0], local[if (c and 2 == 0) 1 else 4] * from.scale[1],
                        local[if (c and 4 == 0) 2 else 5] * from.scale[2], p, 0
                    )
                    for (k in 0..2) { lo[k] = min(lo[k], p[k] + from.pos[k]); hi[k] = max(hi[k], p[k] + from.pos[k]) }
                }
                val gone = from.visible && !to.visible
                val moved = !gone && (differs(from.pos, to.pos) || differs(from.rot, to.rot) || differs(from.scale, to.scale))
                val key = "$layer\u0000$id"
                all[key] = Thing(key, lo, hi, from, to, gone, moved, bounds != null && edits?.get(id)?.add == null)
            }
        }
        val grid = HashMap<Long, MutableList<Thing>>()
        val big = ArrayList<Thing>()
        for (t in all.values) {
            if (!t.solid) continue
            val x0 = cellOf(t.lo[0] - 0.4f); val x1 = cellOf(t.hi[0] + 0.4f)
            val z0 = cellOf(t.lo[2] - 0.4f); val z1 = cellOf(t.hi[2] + 0.4f)
            if ((x1 - x0 + 1).toLong() * (z1 - z0 + 1) > 64) big.add(t)
            else for (x in x0..x1) for (z in z0..z1) grid.getOrPut(cell(x, z)) { ArrayList() }.add(t)
        }
        return World(all, grid, big)
    }

    private fun differs(a: FloatArray, b: FloatArray) = (0..2).any { abs(a[it] - b[it]) > 0.001f }

    private fun boxOwner(d: FloatArray, o: Int, world: World): String? {
        val m = Mat4.rotation(d[o + 6], d[o + 7], d[o + 8])
        val half = FloatArray(3) { abs(m[it]) * d[o + 3] + abs(m[4 + it]) * d[o + 4] + abs(m[8 + it]) * d[o + 5] }
        var best: String? = null
        var bestScore = Float.MAX_VALUE
        for (t in world.near(d[o], d[o + 2])) {
            var score = 0f
            var ok = true
            for (k in 0..2) {
                val c = d[o + k]
                val th = (t.hi[k] - t.lo[k]) / 2f
                if (c < t.lo[k] - 0.25f || c > t.hi[k] + 0.25f || half[k] > th * 1.5f + 0.35f) { ok = false; break }
                score += abs(c - (t.lo[k] + t.hi[k]) / 2f) + abs(half[k] - th)
            }
            if (ok && score < bestScore) { bestScore = score; best = t.key }
        }
        return best
    }

    /** [p] (three numbers at [i]) as the object carries it from where the game has it to where the creator put it. */
    private fun carry(t: Thing, p: FloatArray, i: Int) {
        val a = Mat4.rotation(t.from.rot[0], t.from.rot[1], t.from.rot[2])
        val dx = p[i] - t.from.pos[0]; val dy = p[i + 1] - t.from.pos[1]; val dz = p[i + 2] - t.from.pos[2]
        val lx = a[0] * dx + a[1] * dy + a[2] * dz
        val ly = a[4] * dx + a[5] * dy + a[6] * dz
        val lz = a[8] * dx + a[9] * dy + a[10] * dz
        val out = FloatArray(3)
        Mat4.transformPoint(
            Mat4.rotation(t.to.rot[0], t.to.rot[1], t.to.rot[2]),
            lx * grow(t, 0), ly * grow(t, 1), lz * grow(t, 2), out, 0
        )
        for (k in 0..2) p[i + k] = out[k] + t.to.pos[k]
    }

    private fun grow(t: Thing, k: Int) = if (abs(t.from.scale[k]) < 0.0001f) 1f else t.to.scale[k] / t.from.scale[k]

    private fun transposed(m: FloatArray) = FloatArray(16) { m[(it % 4) * 4 + it / 4] }

    /** The turn [deg] as seen from the object before it was edited. Column-major, like [Mat4]. */
    private fun relative(t: Thing, deg: FloatArray, at: Int): FloatArray = Mat4.multiply(
        transposed(Mat4.rotation(t.from.rot[0], t.from.rot[1], t.from.rot[2])), Mat4.rotation(deg[at], deg[at + 1], deg[at + 2])
    )

    /** How much the local axis [j] of a shape turned by [rel] grows when the object is resized along its own axes. */
    private fun stretch(t: Thing, rel: FloatArray, j: Int): Float {
        var sum = 0f
        for (i in 0..2) { val v = grow(t, i) * rel[j * 4 + i]; sum += v * v }
        return sqrt(sum)
    }

    /** Writes the turn of a shape after the object's turn into [out] at [at], as the engine's angles (R = Ry * Rx * Rz). */
    private fun turn(t: Thing, rel: FloatArray, out: FloatArray, at: Int) {
        if (!differs(t.from.rot, t.to.rot)) return
        val m = Mat4.multiply(Mat4.rotation(t.to.rot[0], t.to.rot[1], t.to.rot[2]), rel)
        val s = (-m[9]).coerceIn(-1f, 1f)
        val flat = abs(s) < 0.9999f
        out[at] = Math.toDegrees(asin(s).toDouble()).toFloat()
        out[at + 1] = Math.toDegrees((if (flat) atan2(m[8], m[10]) else atan2(-m[2], m[0])).toDouble()).toFloat()
        out[at + 2] = if (flat) Math.toDegrees(atan2(m[1], m[5]).toDouble()).toFloat() else 0f
    }

    /** The boxes with the creator's changes, or null when none of them changes. */
    private fun boxesFor(r: Rec, src: FloatArray, world: World): FloatArray? {
        val n = src.size / 9
        val owners = r.owners ?: Array(n) { i -> resolve(r.links?.getOrNull(i), world) { boxOwner(src, i * 9, world) } }.also { r.owners = it }
        var out: FloatArray? = null
        for (i in 0 until n) {
            val t = owners[i]?.let { world.all[it] } ?: continue
            if (!t.gone && !t.moved) continue
            val d = out ?: src.copyOf().also { out = it }
            val o = i * 9
            if (t.gone) { d[o + 1] = GONE_Y; continue }   // kept in the list, so the body id stays
            val rel = relative(t, src, o + 6)
            carry(t, d, o)
            for (k in 0..2) d[o + 3 + k] = (d[o + 3 + k] * stretch(t, rel, k)).coerceIn(MIN_HALF, MAX_HALF)
            turn(t, rel, d, o + 6)
        }
        return out
    }

    /** Position, size factors and turn of a single body after the creator's changes, or null when it does not change. */
    private fun poseFor(r: Rec, space: FloatArray, origin: FloatArray, world: World): FloatArray? {
        val owners = r.owners ?: arrayOf(resolve(r.links?.getOrNull(0), world) { boxOwner(space, 0, world) }).also { r.owners = it }
        val t = owners[0]?.let { world.all[it] } ?: return null
        if (!t.gone && !t.moved) return null
        val d = floatArrayOf(origin[0], origin[1], origin[2], 1f, 1f, 1f, origin[3], origin[4], origin[5])
        if (t.gone) { d[1] = GONE_Y; return d }
        val rel = relative(t, origin, 3)
        carry(t, d, 0)
        for (k in 0..2) d[3 + k] = stretch(t, rel, k).coerceIn(0.01f, 100f)
        turn(t, rel, d, 6)
        return d
    }

    private fun floats(v: Any?): FloatArray? = when (v) {
        is FloatArray -> v
        is DoubleArray -> FloatArray(v.size) { v[it].toFloat() }
        else -> null
    }

    private fun ints(v: Any?): IntArray? = when (v) {
        is IntArray -> v
        is DoubleArray -> IntArray(v.size) { v[it].toInt() }
        else -> null
    }

    private fun triangleOwner(v: FloatArray, a: Int, b: Int, c: Int, world: World): String? {
        var best: String? = null
        var bestSize = Float.MAX_VALUE
        for (t in world.near(v[a], v[a + 2])) {
            var inside = true
            for (p in intArrayOf(a, b, c)) for (k in 0..2) if (v[p + k] < t.lo[k] - 0.1f || v[p + k] > t.hi[k] + 0.1f) inside = false
            if (!inside) continue
            // triangles flat on the bottom of an object are the ground it stands on
            val y = t.lo[1]
            if (t.hi[1] - y > 0.1f && abs(v[a + 1] - y) < 0.05f && abs(v[b + 1] - y) < 0.05f && abs(v[c + 1] - y) < 0.05f) continue
            val size = (t.hi[0] - t.lo[0] + 0.1f) * (t.hi[1] - t.lo[1] + 0.1f) * (t.hi[2] - t.lo[2] + 0.1f)
            if (size < bestSize) { bestSize = size; best = t.key }
        }
        return best
    }

    /** The mesh with the creator's changes (shared corners are split from the neighbour's), or null when nothing changes. */
    private fun meshFor(pluginId: String, r: Rec, world: World): Pair<FloatArray, IntArray>? {
        val v = floats(r.verts) ?: return null
        val idx = ints(r.indices) ?: return null
        r.terrain?.let { ref ->
            val move = SceneTerrain.move(pluginId, ref) ?: return null
            return v.copyOf().also { move.all(it) } to idx
        }
        val n = idx.size / 3
        val count = v.size / 3
        val link = r.links?.getOrNull(0)
        val owners = r.owners ?: (if (link != null) {
            val key = resolve(link, world) { null }
            Array<String?>(n) { key }
        } else Array(n) { i ->
            val a = idx[i * 3]; val b = idx[i * 3 + 1]; val c = idx[i * 3 + 2]
            if (a in 0 until count && b in 0 until count && c in 0 until count) triangleOwner(v, a * 3, b * 3, c * 3, world) else null
        }).also { r.owners = it }
        if (owners.none { key -> key != null && world.all[key]?.let { it.gone || it.moved } == true }) return null
        // only the corners in use are kept, so a big mesh does not grow past the limit of the physics
        var verts = FloatArray(v.size + 3 * 1024)
        var used = 0
        val out = IntArray(idx.size)
        var m = 0
        val copies = HashMap<String, HashMap<Int, Int>>()
        for (i in 0 until n) {
            val key = owners[i]
            val t = key?.let { world.all[it] }
            if (t != null && t.gone) continue
            val a = idx[i * 3]; val b = idx[i * 3 + 1]; val c = idx[i * 3 + 2]
            if (a !in 0 until count || b !in 0 until count || c !in 0 until count) continue
            val moved = t != null && t.moved
            // corners that stay are shared under the empty key, moved ones under their object
            val map = copies.getOrPut(if (moved) key!! else "") { HashMap() }
            for (j in 0..2) {
                val at = idx[i * 3 + j]
                out[m++] = map.getOrPut(at) {
                    if (used + 3 > verts.size) verts = verts.copyOf(verts.size * 2)
                    System.arraycopy(v, at * 3, verts, used, 3)
                    if (moved) carry(t!!, verts, used)
                    used += 3
                    used / 3 - 1
                }
            }
        }
        if (m == 0) {   // everything was deleted: one small triangle far below keeps the body and its id
            return floatArrayOf(0f, GONE_Y, 0f, 1f, GONE_Y, 0f, 0f, GONE_Y, 1f) to intArrayOf(0, 1, 2)
        }
        return verts.copyOf(used) to out.copyOf(m)
    }

    companion object {
        /** Where the collision of a deleted object is parked in the physics. The navmesh leaves such shapes out. */
        const val GONE_Y = -10000f
        private const val MIN_HALF = 0.006f
        private const val MAX_HALF = 9999f

        private fun set(o: SceneObject, name: String, v: Any?) {
            when (name) {
                "pos" -> o.pos = SceneValues.vec3(v, o.pos)
                "rot" -> o.rot = SceneValues.vec3(v, o.rot)
                "scale" -> o.scale = SceneValues.vec3(v, o.scale, spread = true)
                "visible" -> o.visible = v != false
                "parent" -> o.parent = (v as? String)?.takeIf { it.isNotEmpty() }
            }
        }

        /** `object = "id"` (with `layer` when needed) links collision to an object, `object = false` keeps it where it is. */
        fun link(m: Map<*, *>?): String? {
            val o = m?.get("object") ?: return null
            if (o == false) return ""
            val id = o as? String ?: return null
            return ((m["layer"] as? String) ?: "") + "\u0000" + id
        }

        /** A scene's objects where the game has them and where the creator put them. */
        fun views(pluginId: String, layer: String, state: SceneState): Pair<Map<String, SceneObject>, Map<String, SceneObject>> {
            val game = LinkedHashMap<String, SceneObject>(state.objects)
            val mine = LinkedHashMap<String, SceneObject>(state.objects)
            for ((id, e) in SceneEdits.of("$pluginId/$layer").orEmpty()) {
                val o = state.objects[id] ?: continue
                val a = o.copy()
                val b = o.copy()
                val run = state.kept[id]
                for ((name, v) in e.to) {
                    val was = if (run != null && run.game.containsKey(name)) run.game[name] else e.from[name]
                    set(a, name, was)
                    set(b, name, SceneEdits.placed(e, run, name, v))
                }
                if (e.gone) { a.visible = true; b.visible = false }
                game[id] = a
                mine[id] = b
            }
            return game to mine
        }

        /**
         * Objects added in the Studio are solid: nine numbers each (centre, half sizes, turn), as [boxes of addBoxes].
         * `"collider": false` on the added object leaves it walk-through. Null when there are none.
         */
        fun addedBoxes(pluginId: String): FloatArray? {
            if (!SceneEdits.has(pluginId)) return null
            val out = ArrayList<Float>()
            for ((layer, state) in SceneStore.states(pluginId)) {
                for ((id, e) in SceneEdits.of("$pluginId/$layer").orEmpty()) {
                    val add = e.add ?: continue
                    if (add["collider"] == false) continue
                    val o = state.objects[id] ?: continue
                    if (!o.visible) continue
                    val b = SceneBounds.of(pluginId, o.model) ?: continue
                    val w = SceneParents.worldOf(state.objects, o) ?: continue
                    val c = FloatArray(3)
                    Mat4.transformPoint(
                        Mat4.rotation(w.rot[0], w.rot[1], w.rot[2]),
                        (b[0] + b[3]) / 2f * w.scale[0], (b[1] + b[4]) / 2f * w.scale[1], (b[2] + b[5]) / 2f * w.scale[2], c, 0
                    )
                    for (k in 0..2) out.add(c[k] + w.pos[k])
                    for (k in 0..2) out.add((abs((b[k + 3] - b[k]) / 2f * w.scale[k])).coerceIn(MIN_HALF, MAX_HALF))
                    for (k in 0..2) out.add(w.rot[k])
                }
            }
            return if (out.isEmpty()) null else out.toFloatArray()
        }

        private fun cellOf(v: Float) = floor(v / 8f).toInt()
        private fun cell(x: Int, z: Int) = (x.toLong() shl 32) or (z.toLong() and 0xffffffffL)
    }
}
