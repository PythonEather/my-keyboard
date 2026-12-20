package com.expressive.keyboard

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * 12.2.0 beta 33, PocketLight Model editor: the named views and the text picture.
 *
 *  - [MeshViews.ALL] are the six views of the editor's View buttons: front, back, left, right, top (all flat, without perspective, so a
 *    picture can be traced) and iso (with perspective). Each one is a yaw and a pitch of the editor's camera ([MeshCam]).
 *  - [MeshViews.render] draws a mesh as text, seen from one of them. The MCP tool mesh_view returns it, so an AI that cannot see the
 *    screen can still check the shape of what it built.
 *
 * Where the eye is (the world has x to the right, y up and z towards you; the model's front is +z):
 *  front  looks along -z from +z, x runs to the right.
 *  back   looks along +z, x runs to the left.
 *  right  is seen from +x, z runs to the left.
 *  left   is seen from -x, z runs to the right.
 *  top    is seen from above, x runs to the right and +z (the front) is at the bottom of the picture.
 *  iso    is seen from the front, the right side and above.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object MeshViews {
    /** The pitch of the top view: straight down. [MeshView] copes with it (no division by cos pitch any more). */
    const val TOP_PITCH = 1.5707f

    /** The most rows a text picture has. */
    const val MAX_ROWS = 60

    /** The widths a text picture may have, in characters. */
    const val MIN_COLS = 20
    const val MAX_COLS = 120
    const val DEFAULT_COLS = 72

    private const val HALF_PI = 1.5707964f
    private const val PI_F = 3.1415927f

    class Preset(val name: String, val yaw: Float, val pitch: Float, val ortho: Boolean)

    val ALL: List<Preset> = listOf(
        Preset("front", 0f, 0f, true),
        Preset("back", PI_F, 0f, true),
        Preset("left", -HALF_PI, 0f, true),
        Preset("right", HALF_PI, 0f, true),
        Preset("top", 0f, TOP_PITCH, true),
        Preset("iso", 0.6f, 0.45f, false)
    )

    val NAMES: List<String> get() = ALL.map { it.name }

    fun find(name: String): Preset? = ALL.firstOrNull { it.name == name.trim().lowercase() }

    /** The letters of the parts in the "parts" picture (a model has at most 64 parts). */
    const val LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789&?"

    /** From dark to bright. */
    const val RAMP = ".:-=+*#%@"

    // the same light as the editor's own picture (MeshScene.LIGHT), so the text picture shades like the screen does
    private val LIGHT = floatArrayOf(0.36f, 0.78f, 0.51f)

    /** How bright a face with the unit normal [n] is, 0.38 (turned away from the light) to 1. */
    fun light(n: FloatArray): Float = 0.38f + 0.62f * max(0f, n[0] * LIGHT[0] + n[1] * LIGHT[1] + n[2] * LIGHT[2])

    private fun inside(xs: FloatArray, ys: FloatArray, px: Float, py: Float): Boolean {
        var odd = false
        var j = xs.size - 1
        for (i in xs.indices) {
            if ((ys[i] > py) != (ys[j] > py) && px < (xs[j] - xs[i]) * (py - ys[i]) / (ys[j] - ys[i]) + xs[i]) odd = !odd
            j = i
        }
        return odd
    }

    /**
     * The picture as lines of text: a header, the picture, and a line that says what the characters mean. A character is as tall as two are
     * wide, so a square looks square. [parts] puts the letter of the part in each character instead of a shade. The picture is as wide as
     * [cols] characters (or narrower when the model is tall), never more than [MAX_ROWS] rows tall.
     */
    fun render(mesh: EditMesh, preset: Preset, cols: Int, parts: Boolean, label: String): String {
        require(cols in MIN_COLS..MAX_COLS) { "The width must be from $MIN_COLS to $MAX_COLS characters." }
        if (mesh.isEmpty()) return "$label has no faces, so there is nothing to draw."

        val sy = sin(preset.yaw)
        val cy = cos(preset.yaw)
        val sp = sin(preset.pitch)
        val cp = cos(preset.pitch)
        // the same camera as MeshView: forward, right and up
        val fx = -cp * sy
        val fy = -sp
        val fz = -cp * cy
        val rx = cy
        val rz = -sy
        val ux = -rz * fy
        val uy = rz * fx - rx * fz
        val uz = rx * fy

        val n = mesh.vertexCount
        val pu = FloatArray(n)
        val pv = FloatArray(n)
        val pd = FloatArray(n)
        val used = BooleanArray(n)
        for (f in mesh.faces) for (v in f.ids) used[v] = true
        var uMin = Float.MAX_VALUE
        var uMax = -Float.MAX_VALUE
        var vMin = Float.MAX_VALUE
        var vMax = -Float.MAX_VALUE
        for (i in 0 until n) {
            if (!used[i]) continue
            val x = mesh.pos[i * 3]
            val y = mesh.pos[i * 3 + 1]
            val z = mesh.pos[i * 3 + 2]
            pu[i] = x * rx + z * rz
            pv[i] = x * ux + y * uy + z * uz
            pd[i] = x * fx + y * fy + z * fz
            uMin = min(uMin, pu[i]); uMax = max(uMax, pu[i])
            vMin = min(vMin, pv[i]); vMax = max(vMax, pv[i])
        }
        val width = max(uMax - uMin, 1e-4f)
        val height = max(vMax - vMin, 1e-4f)
        // k: characters (wide) per unit; a row is two characters tall
        val k = min((cols - 2) / width, (MAX_ROWS - 2) * 2f / height)
        val gridC = ceil(width * k).toInt() + 2
        val gridR = ceil((height * k + 4f) / 2f).toInt()

        // the faces that look at the eye, far ones first
        class Shown(val index: Int, val xs: FloatArray, val ys: FloatArray, val depth: Float, val light: Float)
        val shown = ArrayList<Shown>()
        for (i in mesh.faces.indices) {
            val ids = mesh.faces[i].ids
            if (ids.size < 3) continue
            val nm = mesh.normal(i)
            if (-(nm[0] * fx + nm[1] * fy + nm[2] * fz) <= 1e-4f) continue
            val xs = FloatArray(ids.size) { (pu[ids[it]] - uMin) * k + 1f }
            val ys = FloatArray(ids.size) { (vMax - pv[ids[it]]) * k + 2f }
            var depth = 0f
            for (v in ids) depth += pd[v]
            shown += Shown(i, xs, ys, depth / ids.size, light(nm))
        }
        shown.sortByDescending { it.depth }

        val grid = Array(gridR) { CharArray(gridC) { ' ' } }
        for (s in shown) {
            val c0 = max(0, floor(s.xs.minOrNull()!! - 0.5f))
            val c1 = min(gridC - 1, floor(s.xs.maxOrNull()!! - 0.5f) + 1)
            val r0 = max(0, floor((s.ys.minOrNull()!! - 1f) / 2f))
            val r1 = min(gridR - 1, floor((s.ys.maxOrNull()!! - 1f) / 2f) + 1)
            val ch = if (parts) {
                LETTERS[mesh.faces[s.index].part.coerceIn(0, LETTERS.length - 1)]
            } else {
                RAMP[(((s.light - 0.38f) / 0.62f) * (RAMP.length - 1)).roundToInt().coerceIn(0, RAMP.length - 1)]
            }
            for (r in r0..r1) for (c in c0..c1) if (inside(s.xs, s.ys, c + 0.5f, 2f * r + 1f)) grid[r][c] = ch
        }

        val b = mesh.bounds()
        val sb = StringBuilder()
        sb.append(String.format(java.util.Locale.US, "%s, %s view, model %.2f x %.2f x %.2f units (x y z), one character is %.3f units wide and %.3f tall.\n",
            label, preset.name, b[3] - b[0], b[4] - b[1], b[5] - b[2], 1f / k, 2f / k))
        var first = 0
        var last = gridR - 1
        while (first < last && grid[first].all { it == ' ' }) first++
        while (last > first && grid[last].all { it == ' ' }) last--
        for (r in first..last) sb.append(String(grid[r]).trimEnd()).append('\n')
        if (parts) {
            sb.append("Letters are parts: ")
            sb.append(mesh.parts.indices.joinToString(", ") { "${LETTERS[it.coerceIn(0, LETTERS.length - 1)]} = ${mesh.parts[it].name}" })
        } else {
            sb.append("Shading from dark to bright: $RAMP. A blank is empty space.")
        }
        return sb.toString()
    }

    private fun floor(v: Float): Int = kotlin.math.floor(v).toInt()
}
