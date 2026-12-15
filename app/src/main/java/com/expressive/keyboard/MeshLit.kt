package com.expressive.keyboard

import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * 12.2.0 beta 34, PocketLight Model editor: the lit view.
 *
 * The editor's own picture paints every face one flat shade. The lit view shows the model the way the game will draw it: the mesh is written
 * as the same .glb that Save writes ([MeshGlb]), read back by the engine's own model loader ([ModelLoader]), put in a scene as one object
 * and drawn by the engine's scene renderer ([ScenePreview], the one the Studio's scene view uses) with scene lights: a sun, a weak fill light
 * and ambient light, the way a game sets up a scene. So what the lit view shows is what the file contains: part pivots, one material for each
 * colour, the normals of the .glb.
 *
 * It is the engine's CPU renderer, not the GL one that runs on the keyboard: it lights each corner of a triangle (as the preview in the
 * Studio does), and draws no shadows, pictures or shaders. It is small and runs on a thread of its own, so the editor stays smooth.
 *
 * [camera] turns the editor's camera ([MeshCam]) into a scene camera that sees the same thing as [MeshView] does, so the lit picture lies
 * exactly under the editor's lines, handles and the picked faces. [text] draws the same picture as characters for the MCP tool mesh_view.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object MeshLit {
    /** The long side of the lit picture in pixels (the editor stretches it over the view). */
    const val MAX_SIDE = 520

    /** tan of half the field of view of [MeshView]: it is 50 degrees across the shorter side of the screen. */
    private const val TAN_HALF = 0.4663f

    /** A flat view has no perspective: the eye is this many times further away and the field of view this much narrower. */
    private const val FLAT_FAR = 40f

    const val SUN = "sun"
    const val CAMERA = "camera"

    /** The id of the one object, and the name of its model, in the scene the lit view draws. */
    private const val OBJECT = "mesh"
    private const val FILE = "models/lit.glb"

    /** The mesh as the engine read it, kept while the mesh does not change, so turning the view does not load it again. */
    class Cache {
        private var source: EditMesh? = null
        private var cache: ScenePreview.ModelCache? = null
        private var spec: SceneSpec? = null

        /** What went wrong the last time (the mesh could not be written or read back), or null. */
        var problem: String? = null
            private set

        @Synchronized
        internal fun modelOf(mesh: EditMesh): Pair<SceneSpec, ScenePreview.ModelCache>? {
            if (source === mesh && cache != null && spec != null) return spec!! to cache!!
            source = null
            cache = null
            spec = null
            problem = null
            try {
                if (mesh.isEmpty()) return null
                val bytes = MeshGlb.write(mesh, "lit")
                val sp = SceneSpec(mapOf(OBJECT to SceneModelSpec(FILE, null, "none", 0f, 1f)), SceneState())
                val mc = ScenePreview.ModelCache(sp) { path -> if (path == FILE) bytes else null }
                if (mc.get(OBJECT) == null) {
                    problem = mc.problemList().joinToString("; ").ifEmpty { "the .glb could not be read" }
                    return null
                }
                source = mesh; spec = sp; cache = mc
                return sp to mc
            } catch (e: Exception) {
                problem = e.message ?: e.javaClass.simpleName
                return null
            }
        }
    }

    /** The lights of the lit view: a sun and a weak fill light from the other side, or no scene light at all ([CAMERA]: the engine's default). */
    internal fun lights(kind: String): List<SceneLight> =
        if (kind == CAMERA) emptyList() else listOf(
            SceneLight(true, Mat4.normalize(floatArrayOf(0.45f, 0.8f, 0.4f)), floatArrayOf(0.85f, 0.83f, 0.78f), 0f),
            SceneLight(true, Mat4.normalize(floatArrayOf(-0.6f, 0.2f, -0.5f)), floatArrayOf(0.16f, 0.18f, 0.24f), 0f)
        )

    /** The ambient light that goes with [lights]. */
    internal fun ambient(): FloatArray = floatArrayOf(0.34f, 0.35f, 0.38f)

    /** The picture size for a view [w] by [h] pixels: the long side is at most [MAX_SIDE]. */
    fun sizeFor(w: Int, h: Int): IntArray {
        val m = max(w, h).coerceAtLeast(1)
        val k = if (m > MAX_SIDE) MAX_SIDE.toFloat() / m else 1f
        return intArrayOf(max(1, (w * k).roundToInt()), max(1, (h * k).roundToInt()))
    }

    /** The scene camera that sees what [MeshView] sees through [cam] on a screen [w] by [h]. */
    internal fun camera(cam: MeshCam, w: Int, h: Int): SceneCamera {
        val cp = cos(cam.pitch)
        val sp = sin(cam.pitch)
        val sy = sin(cam.yaw)
        val cy = cos(cam.yaw)
        val k = if (cam.ortho) FLAT_FAR else 1f
        val d = cam.dist * k
        val pos = floatArrayOf(cam.tx + d * cp * sy, cam.ty + d * sp, cam.tz + d * cp * cy)
        // 50 degrees across the shorter side: the other side sees more
        val tanV = TAN_HALF * h.toFloat() / min(w, h).coerceAtLeast(1) / k
        val fov = Math.toDegrees(2.0 * atan(tanV.toDouble())).toFloat()
        return SceneCamera(
            pos = pos, fov = fov, near = max(0.01f, d * 0.01f), far = d + 400f,
            target = floatArrayOf(cam.tx, cam.ty, cam.tz)
        )
    }

    /** The lit picture: pixels with the background left empty (alpha 0), so the editor's grid and the reference picture show through. */
    class Picture(val w: Int, val h: Int, val pixels: IntArray, val triangles: Int, val drawn: Int)

    /**
     * Draws [mesh] seen through [cam]. [w] and [h] are the size of the picture (see [sizeFor]); the camera is made for that shape.
     * Null when the mesh is empty or could not be read back (see [Cache.problem]). [light] is [SUN] or [CAMERA].
     * [white] draws every colour as white, so a brightness is only the light (the text picture uses it).
     */
    internal fun render(cache: Cache, mesh: EditMesh, cam: MeshCam, w: Int, h: Int, light: String = SUN, white: Boolean = false): Picture? {
        val got = cache.modelOf(mesh) ?: return null
        val (spec, models) = got
        val state = SceneState(camera(cam, w, h), ambient(), null, lights(light))
        val obj = SceneObject(OBJECT, OBJECT)
        if (white) obj.material = SceneMaterial(color = floatArrayOf(1f, 1f, 1f, 1f))
        state.objects[OBJECT] = obj
        val frame = synchronized(cache) { ScenePreview.render(state, models, state.camera, w, h, null, 120_000) }
        val px = frame.pixels
        for (i in px.indices) if (frame.owner[i] == 0) px[i] = 0
        return Picture(w, h, px, frame.triangles, frame.drawn)
    }

    // ------------------------------------------------------------------------------------------------ the text picture

    /**
     * The lit picture as characters, for the MCP tool mesh_view with mode "lit". The model is framed in the view [preset], drawn white by the
     * engine's lights, and each character takes the brightness of the block of pixels it covers. Lines: a header, the picture, a key.
     */
    internal fun text(cache: Cache, mesh: EditMesh, preset: MeshViews.Preset, cols: Int, light: String, label: String): String {
        require(cols in MeshViews.MIN_COLS..MeshViews.MAX_COLS) { "The width must be from ${MeshViews.MIN_COLS} to ${MeshViews.MAX_COLS} characters." }
        if (mesh.isEmpty()) return "$label has no faces, so there is nothing to draw."
        val b = mesh.bounds()
        val cx = (b[0] + b[3]) / 2f
        val cy = (b[1] + b[4]) / 2f
        val cz = (b[2] + b[5]) / 2f
        // the extent of the model across the view, to frame it
        val cp = cos(preset.pitch)
        val spn = sin(preset.pitch)
        val sy = sin(preset.yaw)
        val cyw = cos(preset.yaw)
        val fx = -cp * sy; val fy = -spn; val fz = -cp * cyw
        val rx = cyw; val rz = -sy
        val ux = -rz * fy; val uy = rz * fx - rx * fz; val uz = rx * fy
        var uMin = Float.MAX_VALUE; var uMax = -Float.MAX_VALUE; var vMin = Float.MAX_VALUE; var vMax = -Float.MAX_VALUE
        for (i in 0 until 8) {
            val x = if (i and 1 == 0) b[0] else b[3]
            val y = if (i and 2 == 0) b[1] else b[4]
            val z = if (i and 4 == 0) b[2] else b[5]
            val u = x * rx + z * rz
            val v = x * ux + y * uy + z * uz
            uMin = min(uMin, u); uMax = max(uMax, u); vMin = min(vMin, v); vMax = max(vMax, v)
        }
        val width = max(uMax - uMin, 1e-4f)
        val height = max(vMax - vMin, 1e-4f)
        val k = min((cols - 2) / width, (MeshViews.MAX_ROWS - 2) * 2f / height)
        val gridC = kotlin.math.ceil(width * k).toInt() + 2
        val gridR = kotlin.math.ceil((height * k + 4f) / 2f).toInt()
        // one character is 1 unit-of-k wide and 2 tall: the pixels are four to a character across and eight down
        val pw = gridC * 4
        val ph = gridR * 8
        // the camera looks at the middle of the projected extent: the model's middle moved along the screen's right and up axes
        val du = (uMin + uMax) / 2f - (cx * rx + cz * rz)
        val dv = (vMin + vMax) / 2f - (cx * ux + cy * uy + cz * uz)
        val unitsDown = gridR * 2f / k
        // a flat camera at distance D sees tanV * D * 2 units down the picture
        val tanV = TAN_HALF * ph.toFloat() / min(pw, ph)
        val dist = unitsDown / (2f * tanV)
        val cam = MeshCam(yaw = preset.yaw, pitch = preset.pitch, dist = max(dist, 0.01f), tx = cx + du * rx + dv * ux, ty = cy + dv * uy, tz = cz + du * rz + dv * uz, ortho = true)
        val pic = render(cache, mesh, cam, pw, ph, light, white = true)
            ?: return "$label could not be drawn lit: ${cache.problem ?: "no picture"}."
        val ramp = MeshViews.RAMP
        val grid = Array(gridR) { CharArray(gridC) { ' ' } }
        for (r in 0 until gridR) for (c in 0 until gridC) {
            var sum = 0f
            var n = 0
            for (yy in 0 until 8) for (xx in 0 until 4) {
                val p = pic.pixels[(r * 8 + yy) * pw + c * 4 + xx]
                if (p ushr 24 == 0) continue
                n++
                sum += ((p shr 16 and 255) + (p shr 8 and 255) + (p and 255)) / (3f * 255f)
            }
            if (n < 6) continue
            val v = (sum / n).coerceIn(0f, 1f)
            grid[r][c] = ramp[(v * (ramp.length - 1)).roundToInt().coerceIn(0, ramp.length - 1)]
        }
        val sb = StringBuilder()
        sb.append(String.format(java.util.Locale.US, "%s, %s view, lit by the engine (%s light), model %.2f x %.2f x %.2f units (x y z), one character is %.3f units wide and %.3f tall.\n",
            label, preset.name, if (light == CAMERA) "camera" else "sun", b[3] - b[0], b[4] - b[1], b[5] - b[2], 1f / k, 2f / k))
        var first = 0
        var last = gridR - 1
        while (first < last && grid[first].all { it == ' ' }) first++
        while (last > first && grid[last].all { it == ' ' }) last--
        for (r in first..last) sb.append(String(grid[r]).trimEnd()).append('\n')
        sb.append("Brightness from dark to bright: $ramp. A blank is empty space.")
        return sb.toString()
    }
}
