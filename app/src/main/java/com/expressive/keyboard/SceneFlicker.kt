package com.expressive.keyboard

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * 12.2.0 beta 37, PocketLight: the flicker warning.
 *
 * Two surfaces in the same place (a road laid flat on the ground, a floor tile inside a slab, two walls that overlap and end at the same height)
 * are drawn at the same depth, so the GPU cannot tell which is in front and the picture flickers as the camera moves (z-fighting). Both are drawn
 * for nothing too, which costs time. [analyze] finds these pairs in a scene from the boxes of its objects; the Studio shows the count in a small
 * badge at the top left of the scene, and the MCP tool scene_flicker reads the last result from [SceneFlickerBoard].
 *
 * Only objects that are not turned (or turned by whole quarter turns) are checked, because the box of a turned object is bigger than the object.
 * Two objects that look the same (same model, colour and picture) do not flicker visibly, so they are not counted as flicker; identical copies in
 * the same place are counted separately as duplicates, because they are drawn twice.
 *
 * The check works on boxes only and does not know the shape inside a box, so a pair can be reported when the surfaces do not really meet
 * (for example a round model). Treat it as a warning, not a proof.
 *
 * No Android classes here except what [ScenePreview] needs, so [analyzeBoxes] is unit-tested on a plain JVM.
 */
object SceneFlicker {
    const val EPS = 0.002f
    private const val MIN_OVERLAP = 0.01f
    private const val MAX_PAIR_CHECKS = 4_000_000L
    const val MAX_EXAMPLES = 30

    class Example(val a: String, val b: String, val axis: Char, val at: Float)

    class Report(
        /** Objects that were compared. */
        val checked: Int,
        /** Hidden objects and turned objects that were left out. */
        val skipped: Int,
        /** Objects that share a surface with another object that looks different. */
        val objects: Int,
        /** Pairs of such objects. */
        val pairs: Int,
        /** Pairs of identical objects in the same place (drawn twice, not a flicker). */
        val duplicates: Int,
        /** The pair limit was reached, so the numbers are a lower bound. */
        val cut: Boolean,
        val examples: List<Example>,
        /** The objects in the most pairs, with the number of pairs. */
        val worst: List<Pair<String, Int>>
    ) {
        val any: Boolean get() = objects > 0

        /** The two short lines of the badge. */
        fun badge(): String = "\u26A0 Flicker: " + objects + (if (cut) "+" else "") + " objects\nsurfaces overlap (z-fighting), can add lag \u00B7 tap"

        /** A few pairs for the badge when it is tapped. */
        fun detail(): String {
            if (examples.isEmpty()) return ""
            val sb = StringBuilder()
            for (e in examples.take(3)) sb.append(e.a).append(" + ").append(e.b).append("  ").append(e.axis).append("=").append(SceneFlicker.num(e.at)).append('\n')
            if (pairs > 3) sb.append("+ ").append(pairs - 3).append(" more pairs\n")
            if (duplicates > 0) sb.append(duplicates).append(" identical copies drawn twice\n")
            return sb.toString().trimEnd()
        }

        /** The answer of the MCP tool scene_flicker. */
        fun text(scene: String, ageSeconds: Long): String {
            val sb = StringBuilder()
            sb.append("Flicker check of the Studio scene \"").append(scene).append("\" (").append(ageSeconds).append(" s ago): ")
            sb.append(checked).append(" objects compared")
            if (skipped > 0) sb.append(", ").append(skipped).append(" left out (hidden or turned)")
            sb.append(".\n")
            if (!any && duplicates == 0) {
                sb.append("No two differently looking objects share a surface. No flicker risk found.")
                return sb.toString()
            }
            if (any) {
                sb.append(objects).append(if (cut) "+" else "").append(" objects share a surface with another object that looks different (")
                    .append(pairs).append(if (cut) "+" else "").append(" pairs). The GPU draws both at the same depth, so they flicker as the camera moves, and both are drawn for nothing.\n")
                sb.append("Pairs (axis = the direction the shared surface faces, value = where it is):\n")
                for (e in examples) sb.append("  ").append(e.a).append(" + ").append(e.b).append("  ").append(e.axis).append(" = ").append(SceneFlicker.num(e.at)).append('\n')
                if (pairs > examples.size) sb.append("  ... ").append(pairs - examples.size).append(" more pairs\n")
                if (worst.isNotEmpty()) sb.append("In the most pairs: ").append(worst.joinToString(", ") { it.first + " (" + it.second + ")" }).append('\n')
                sb.append("Fix: move one of the two by 0.01 to 0.05 units, make one slightly bigger or smaller, or delete the one that is hidden.\n")
            }
            if (duplicates > 0) sb.append(duplicates).append(" pairs of identical objects sit in the same place. They do not flicker, but each pair is drawn twice; delete one of each.\n")
            if (cut) sb.append("The scene is big; the check stopped early, so the numbers are a lower bound.\n")
            sb.append("This is a check of boxes only: a round model can be reported when its surface does not really meet the other.")
            return sb.toString().trimEnd()
        }
    }

    internal fun num(v: Float): String = String.format(Locale.US, "%.3f", v).trimEnd('0').trimEnd('.')

    private fun straight(rot: FloatArray): Boolean {
        for (k in 0 until 3) {
            val r = abs(rot[k] % 90f)
            if (r > 0.5f && r < 89.5f) return false
        }
        return true
    }

    /** The scene as it is now. Call it off the main thread for a big scene. */
    fun analyze(state: SceneState, cache: ScenePreview.ModelCache): Report {
        val total = max(1, state.objects.size)
        val ids = ArrayList<String>(total)
        val look = ArrayList<String>(total)
        val box = FloatArray(total * 6)
        var n = 0
        var skipped = 0
        for (o in state.objects.values) {
            if (!o.visible || !straight(o.rot)) { skipped++; continue }
            val b = ScenePreview.objectBox(o, cache)
            if (b[0] > b[3] || b[1] > b[4] || b[2] > b[5]) { skipped++; continue }
            System.arraycopy(b, 0, box, n * 6, 6)
            ids.add(o.id)
            look.add(o.model + "|" + (o.material.color?.joinToString(",") ?: "") + "|" + (o.material.texture ?: ""))
            n++
        }
        return analyzeBoxes(ids, look, box, n, skipped)
    }

    /** [box] holds minX, minY, minZ, maxX, maxY, maxZ of each of the [n] objects; [look] is the same text for objects that look the same. */
    fun analyzeBoxes(ids: List<String>, look: List<String>, box: FloatArray, n: Int, skipped: Int): Report {
        val order = (0 until n).sortedBy { box[it * 6] }
        val per = IntArray(max(1, n))
        val examples = ArrayList<Example>()
        var pairs = 0
        var dup = 0
        var checks = 0L
        var cut = false
        outer@ for (oi in 0 until n) {
            val i = order[oi]
            val reach = box[i * 6 + 3] + EPS
            for (oj in oi + 1 until n) {
                val j = order[oj]
                if (box[j * 6] > reach) break
                checks++
                if (checks > MAX_PAIR_CHECKS) { cut = true; break@outer }
                val a = fightAxis(box, i, j)
                if (a < 0) continue
                if (look[i] == look[j]) {
                    if (identical(box, i, j)) dup++
                    continue
                }
                pairs++
                per[i]++
                per[j]++
                if (examples.size < MAX_EXAMPLES) examples.add(Example(ids[i], ids[j], "xyz"[a], planeAt(box, i, j, a)))
            }
        }
        var objects = 0
        for (k in 0 until n) if (per[k] > 0) objects++
        val worst = (0 until n).filter { per[it] > 0 }.sortedByDescending { per[it] }.take(3).map { ids[it] to per[it] }
        return Report(n, skipped, objects, pairs, dup, cut, examples, worst)
    }

    private fun identical(b: FloatArray, i: Int, j: Int): Boolean {
        for (k in 0 until 6) if (abs(b[i * 6 + k] - b[j * 6 + k]) > EPS) return false
        return true
    }

    /** The axis (0 x, 1 y, 2 z) along which the two boxes have a surface in the same plane facing the same way, with the surfaces overlapping, or -1. */
    private fun fightAxis(b: FloatArray, i: Int, j: Int): Int {
        for (a in 0 until 3) {
            val o1 = (a + 1) % 3
            val o2 = (a + 2) % 3
            val ov1 = min(b[i * 6 + 3 + o1], b[j * 6 + 3 + o1]) - max(b[i * 6 + o1], b[j * 6 + o1])
            if (ov1 < MIN_OVERLAP) continue
            val ov2 = min(b[i * 6 + 3 + o2], b[j * 6 + 3 + o2]) - max(b[i * 6 + o2], b[j * 6 + o2])
            if (ov2 < MIN_OVERLAP) continue
            val imin = b[i * 6 + a]
            val imax = b[i * 6 + 3 + a]
            val jmin = b[j * 6 + a]
            val jmax = b[j * 6 + 3 + a]
            val thinI = imax - imin < EPS
            val thinJ = jmax - jmin < EPS
            val same = abs(imax - jmax) < EPS || abs(imin - jmin) < EPS ||
                (thinI && (abs(imin - jmin) < EPS || abs(imin - jmax) < EPS)) ||
                (thinJ && (abs(jmin - imin) < EPS || abs(jmin - imax) < EPS))
            if (same) return a
        }
        return -1
    }

    private fun planeAt(b: FloatArray, i: Int, j: Int, a: Int): Float {
        val imin = b[i * 6 + a]
        val imax = b[i * 6 + 3 + a]
        val jmin = b[j * 6 + a]
        val jmax = b[j * 6 + 3 + a]
        return when {
            abs(imax - jmax) < EPS -> imax
            abs(imin - jmin) < EPS -> imin
            imax - imin < EPS -> imin
            else -> jmin
        }
    }
}

/** The last flicker check of the scene the Studio shows, for the MCP tool scene_flicker. */
object SceneFlickerBoard {
    @Volatile private var report: SceneFlicker.Report? = null
    @Volatile private var scene: String = ""
    @Volatile private var atMs: Long = 0L

    fun set(sceneName: String, r: SceneFlicker.Report) {
        scene = sceneName
        atMs = System.currentTimeMillis()
        report = r
    }

    fun clear() { report = null }

    /** The answer of scene_flicker. */
    fun text(): String {
        val r = report
            ?: return "No scene has been checked yet. Open the Scene tab of the PocketLight Studio (the check runs while a scene is shown there) and call this again."
        return r.text(scene, max(0L, (System.currentTimeMillis() - atMs) / 1000L))
    }
}
