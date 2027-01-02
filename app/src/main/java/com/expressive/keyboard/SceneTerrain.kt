package com.expressive.keyboard

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max

/** 12.3.0 beta 51: terrain collision and terrain questions follow the terrain object the creator moved, turned, resized or deleted. */
internal object SceneTerrain {
    /** A terrain as the script names it: the file and the place it passes. */
    class Ref(val path: String, val pos: FloatArray, val scale: FloatArray)

    /** From where the game has an object to where the creator put it. */
    class Move(val from: SceneParents.Xf, val to: SceneParents.Xf, val gone: Boolean) {
        private val a = Mat4.rotation(from.rot[0], from.rot[1], from.rot[2])
        private val b = Mat4.rotation(to.rot[0], to.rot[1], to.rot[2])
        private fun grow(k: Int) = if (abs(from.scale[k]) < 0.0001f || abs(to.scale[k]) < 0.0001f) 1f else to.scale[k] / from.scale[k]
        val growX get() = abs(grow(0))
        val growY get() = abs(grow(1))
        val tilted get() = abs(from.rot[0] - to.rot[0]) > 0.01f || abs(from.rot[2] - to.rot[2]) > 0.01f

        /** Game place to creator's place. */
        fun point(x: Float, y: Float, z: Float): FloatArray {
            val dx = x - from.pos[0]; val dy = y - from.pos[1]; val dz = z - from.pos[2]
            val out = FloatArray(3)
            Mat4.transformPoint(
                b, (a[0] * dx + a[1] * dy + a[2] * dz) * grow(0), (a[4] * dx + a[5] * dy + a[6] * dz) * grow(1),
                (a[8] * dx + a[9] * dy + a[10] * dz) * grow(2), out, 0
            )
            for (k in 0..2) out[k] += to.pos[k]
            return out
        }

        /** Creator's place back to game place. */
        fun back(x: Float, y: Float, z: Float): FloatArray {
            val dx = x - to.pos[0]; val dy = y - to.pos[1]; val dz = z - to.pos[2]
            val out = FloatArray(3)
            Mat4.transformPoint(
                a, (b[0] * dx + b[1] * dy + b[2] * dz) / grow(0), (b[4] * dx + b[5] * dy + b[6] * dz) / grow(1),
                (b[8] * dx + b[9] * dy + b[10] * dz) / grow(2), out, 0
            )
            for (k in 0..2) out[k] += from.pos[k]
            return out
        }

        /** Every vertex of [v]; a deleted object's are parked far below. */
        fun all(v: FloatArray) {
            var i = 0
            while (i + 2 < v.size) {
                if (gone) v[i + 1] += ColliderFollow.GONE_Y else point(v[i], v[i + 1], v[i + 2]).copyInto(v, i)
                i += 3
            }
        }

        /** A direction that stands at right angles to the surface. */
        fun normal(n: FloatArray): FloatArray {
            val out = FloatArray(3)
            Mat4.transformPoint(
                b, (a[0] * n[0] + a[1] * n[1] + a[2] * n[2]) / grow(0), (a[4] * n[0] + a[5] * n[1] + a[6] * n[2]) / grow(1),
                (a[8] * n[0] + a[9] * n[1] + a[10] * n[2]) / grow(2), out, 0
            )
            val len = Math.sqrt((out[0] * out[0] + out[1] * out[1] + out[2] * out[2]).toDouble()).toFloat()
            if (len > 0f) for (k in 0..2) out[k] /= len
            return out
        }
    }

    /** The highest point of the moved terrain straight under or over (x, z). [point] is the same spot in the game's place. */
    class Hit(val y: Float, val point: FloatArray)

    fun hit(move: Move, data: Terrain.Data, ref: Ref, x: Float, z: Float): Hit? {
        fun ground(q: FloatArray) = Terrain.worldHeight(data, q[0], q[2], ref.pos, ref.scale)
        if (!move.tilted) {
            val q = move.back(x, move.to.pos[1], z)
            val h = ground(q) ?: return null
            return Hit(move.point(q[0], h, q[2])[1], floatArrayOf(q[0], h, q[2]))
        }
        // tilted: walk down the vertical line until it passes through the surface, then close in
        val reach = 64f * max(abs(ref.scale[0]), abs(ref.scale[2])) + 256f * abs(ref.scale[1]) + 64f
        val lo = move.to.pos[1] - reach
        val hi = move.to.pos[1] + reach
        fun above(y: Float): Boolean? {
            val q = move.back(x, y, z)
            val h = ground(q) ?: return null
            return q[1] >= h
        }
        val steps = 512
        var last: Boolean? = null
        var lastY = hi
        for (i in 0..steps) {
            val y = hi - (hi - lo) * i / steps
            val now = above(y)
            if (now != null && last != null && now != last) {
                var top = lastY; var bottom = y
                repeat(20) {
                    val mid = (top + bottom) / 2f
                    if (above(mid) == last) top = mid else bottom = mid
                }
                val q = move.back(x, bottom, z)
                return Hit(bottom, q)
            }
            last = now; lastY = y
        }
        return null
    }

    /** What `kb.terrainMesh` added to its table, when the script passes that table on. */
    fun refOf(mesh: Map<String, Any?>): Ref? {
        val path = mesh["terrain"] as? String ?: return null
        val at = (ScriptHost.fromJs(mesh["at"]) as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() } ?: return null
        if (at.size < 6) return null
        return Ref(path, floatArrayOf(at[0], at[1], at[2]), floatArrayOf(at[3], at[4], at[5]))
    }

    /** The way the ground faces at (x, z), on the terrain where the creator has it. */
    fun normalAt(pluginId: String, data: Terrain.Data, ref: Ref, x: Float, z: Float): FloatArray? {
        val move = move(pluginId, ref) ?: return Terrain.worldNormal(data, x, z, ref.pos, ref.scale)
        if (move.gone) return null
        val hit = hit(move, data, ref, x, z) ?: return null
        val n = Terrain.worldNormal(data, hit.point[0], hit.point[2], ref.pos, ref.scale) ?: return null
        return move.normal(n)
    }

    private val models = ConcurrentHashMap<String, Map<String, String>>()
    private val cache = ConcurrentHashMap<String, Pair<String, Move?>>()

    /** The model files of a scene, by `<plugin id>/<layer id>`. */
    fun models(key: String, spec: SceneSpec) { models[key] = spec.models.mapValues { it.value.src } }

    /** The creator's change of the terrain object that shows [ref], or null when it is where the game has it. */
    fun move(pluginId: String, ref: Ref): Move? {
        if (!SceneEdits.has(pluginId)) return null
        val stamp = "${SceneEdits.version}/${SceneEdits.layout}/${SceneStore.generation}"
        val key = "$pluginId|${ref.path}|${ref.pos.contentToString()}|${ref.scale.contentToString()}"
        cache[key]?.let { if (it.first == stamp) return it.second }
        val states = SceneStore.states(pluginId)
        if (states.isEmpty()) return null
        var found: Move? = null
        for ((layer, state) in states) {
            val src = models["$pluginId/$layer"] ?: continue
            val (game, mine) = ColliderFollow.views(pluginId, layer, state)
            for ((id, o) in game) {
                if (src[o.model] != ref.path) continue
                val from = SceneParents.worldOf(game, o) ?: continue
                if ((0..2).any { abs(from.pos[it] - ref.pos[it]) > 0.01f || abs(from.scale[it] - ref.scale[it]) > 0.01f }) continue
                val to = mine[id]?.let { SceneParents.worldOf(mine, it) } ?: from
                val gone = from.visible && !to.visible
                val moved = (0..2).any { abs(from.pos[it] - to.pos[it]) > 0.001f || abs(from.rot[it] - to.rot[it]) > 0.001f || abs(from.scale[it] - to.scale[it]) > 0.001f }
                if (gone || moved) found = Move(from, to, gone)
            }
        }
        cache[key] = stamp to found
        return found
    }
}
