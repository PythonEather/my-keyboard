package com.expressive.keyboard

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * 12.1.0 beta 64: the built-in map templates after Baseplate, Flat terrain, Room and Empty map (those four stay in PocketLightTemplates).
 *
 * Every map is made of the four basic shapes (cube, plane, sphere, cylinder), no models and no pictures, so a map costs nothing to carry
 * and stays light on a cheap phone. Each one holds well under 240 objects (a phone without OpenGL ES 3.0 allows 256). Positions are metres,
 * one unit is about the height of a door knob to a floor: a person is about 1.8 high.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal class MapBuilder {
    val objects = ArrayList<Map<String, Any?>>()
    private val counts = HashMap<String, Int>()

    private fun r(v: Number): Float = (v.toFloat() * 100f).roundToInt() / 100f

    private fun col(rgb: Int): List<Float> = listOf(
        r(((rgb shr 16) and 255) / 255f), r(((rgb shr 8) and 255) / 255f), r((rgb and 255) / 255f)
    )

    fun put(
        name: String, model: String, x: Number, y: Number, z: Number, sx: Number, sy: Number, sz: Number, color: Int,
        rx: Number = 0, ry: Number = 0, rz: Number = 0, glow: Int? = null
    ) {
        val n = (counts[name] ?: 0) + 1
        counts[name] = n
        val m = LinkedHashMap<String, Any?>()
        m["id"] = name + "_" + n
        m["model"] = model
        m["pos"] = listOf(r(x), r(y), r(z))
        if (r(sx) != 1f || r(sy) != 1f || r(sz) != 1f) m["scale"] = listOf(r(sx), r(sy), r(sz))
        if (r(rx) != 0f || r(ry) != 0f || r(rz) != 0f) m["rot"] = listOf(r(rx), r(ry), r(rz))
        val mat = LinkedHashMap<String, Any?>()
        mat["color"] = col(color)
        if (glow != null) mat["emissive"] = col(glow)
        m["material"] = mat
        objects += m
    }

    /** A flat sheet on the ground (or at height [y]). */
    fun flat(name: String, x: Number, y: Number, z: Number, w: Number, d: Number, color: Int) = put(name, "plane", x, y, z, w, 1, d, color)

    /** A box standing on [y0]: [w] wide (x), [h] high, [d] deep (z). */
    fun box(name: String, x: Number, y0: Number, z: Number, w: Number, h: Number, d: Number, color: Int, ry: Number = 0, glow: Int? = null) =
        put(name, "cube", x, y0.toFloat() + h.toFloat() / 2f, z, w, h, d, color, 0, ry, 0, glow)

    /** An upright cylinder standing on [y0]. */
    fun cyl(name: String, x: Number, y0: Number, z: Number, dia: Number, h: Number, color: Int, glow: Int? = null) =
        put(name, "cylinder", x, y0.toFloat() + h.toFloat() / 2f, z, dia, h, dia, color, 0, 0, 0, glow)

    /** A ball (or a squashed ball when [sy] is under 1) resting on [y0]. */
    fun ball(name: String, x: Number, y0: Number, z: Number, dia: Number, color: Int, sy: Number = 1, glow: Int? = null) =
        put(name, "sphere", x, y0.toFloat() + dia.toFloat() * sy.toFloat() / 2f, z, dia, dia.toFloat() * sy.toFloat(), dia, color, 0, 0, 0, glow)

    /** A house: walls, a gable roof, a door and a window. [face]: 0 door on +z, 1 on -z, 2 on +x, 3 on -x. */
    fun house(x: Number, z: Number, w: Number, d: Number, h: Number, wall: Int, roof: Int, face: Int = 0, alongX: Boolean = false) {
        val xf = x.toFloat(); val zf = z.toFloat(); val wf = w.toFloat(); val df = d.toFloat(); val hf = h.toFloat()
        box("wall", xf, 0, zf, wf, hf, df, wall)
        if (!alongX) {
            val s = (wf + 0.6f) * 0.7071f
            put("roof", "cube", xf, hf, zf, s, s, df + 0.7f, roof, 0, 0, 45)
        } else {
            val s = (df + 0.6f) * 0.7071f
            put("roof", "cube", xf, hf, zf, wf + 0.7f, s, s, roof, 45, 0, 0)
        }
        val door = 0x5A3A24
        val glass = 0xFFE9B0
        when (face) {
            0 -> { box("door", xf - wf * 0.18f, 0, zf + df / 2f, 1.1, 2.0, 0.14, door); box("window", xf + wf * 0.25f, 1.0, zf + df / 2f, 1.0, 0.9, 0.12, glass, glow = 0x6A5530) }
            1 -> { box("door", xf + wf * 0.18f, 0, zf - df / 2f, 1.1, 2.0, 0.14, door); box("window", xf - wf * 0.25f, 1.0, zf - df / 2f, 1.0, 0.9, 0.12, glass, glow = 0x6A5530) }
            2 -> { box("door", xf + wf / 2f, 0, zf + df * 0.18f, 0.14, 2.0, 1.1, door); box("window", xf + wf / 2f, 1.0, zf - df * 0.25f, 0.12, 0.9, 1.0, glass, glow = 0x6A5530) }
            else -> { box("door", xf - wf / 2f, 0, zf - df * 0.18f, 0.14, 2.0, 1.1, door); box("window", xf - wf / 2f, 1.0, zf + df * 0.25f, 0.12, 0.9, 1.0, glass, glow = 0x6A5530) }
        }
    }

    /** A round tree: trunk and two leaf balls. */
    fun tree(x: Number, z: Number, h: Number, leaf: Int = 0x3F7F34) {
        val hf = h.toFloat()
        cyl("trunk", x, 0, z, hf * 0.12f, hf * 0.45f, 0x6B4A2B)
        ball("leaves", x, hf * 0.3f, z, hf * 0.72f, leaf)
        ball("leaves", x, hf * 0.62f, z, hf * 0.46f, leaf)
    }

    /** A box turned to run from ([x1], [z1]) to ([x2], [z2]): a wall piece, a road piece, a track piece. */
    fun segment(name: String, x1: Number, z1: Number, x2: Number, z2: Number, width: Number, y0: Number, h: Number, color: Int) {
        val dx = x2.toFloat() - x1.toFloat()
        val dz = z2.toFloat() - z1.toFloat()
        val len = sqrt(dx * dx + dz * dz)
        val deg = (atan2(dx, dz) * 180.0 / PI).toFloat()
        put(name, "cube", (x1.toFloat() + x2.toFloat()) / 2f, y0.toFloat() + h.toFloat() / 2f, (z1.toFloat() + z2.toFloat()) / 2f, width, h, len + 0.05f, color, 0, deg, 0)
    }
}

object PocketLightMaps {
    private fun f(vararg v: Number): List<Float> = v.map { it.toFloat() }

    private fun rgb(c: Int): List<Float> = f(((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f)

    private fun sun(dir: List<Float> = f(-0.4, -1, -0.3), color: Int = 0xFFF7E6): Map<String, Any?> =
        linkedMapOf("type" to "directional", "dir" to dir, "color" to rgb(color))

    private fun cam(pos: List<Float>, target: List<Float>): Map<String, Any?> =
        linkedMapOf("pos" to pos, "target" to target, "fov" to 60f, "near" to 0.1f, "far" to 400f)

    private fun fog(color: Int, density: Double): Map<String, Any?> = linkedMapOf("color" to rgb(color), "density" to density.toFloat())

    private fun scene(
        name: String, camera: Map<String, Any?>, ambient: Int, lights: List<Map<String, Any?>>, fog: Map<String, Any?>?, b: MapBuilder
    ): String {
        val m = LinkedHashMap<String, Any?>()
        m["format"] = SceneFile.FORMAT
        m["version"] = SceneFile.VERSION
        m["name"] = name
        m["camera"] = camera
        m["ambient"] = rgb(ambient)
        if (lights.isNotEmpty()) m["lights"] = lights
        if (fog != null) m["fog"] = fog
        m["objects"] = b.objects
        return SceneFile.toText(m)
    }

    /** The ids of the maps in this file, in the order of the start screen. */
    val IDS = listOf(
        "starting_place", "village", "castle", "suburban", "racing", "pirate_island", "western", "city", "obby", "capture_the_flag", "arena", "combat"
    )

    fun sceneText(id: String): String? = when (id) {
        "starting_place" -> startingPlace()
        "village" -> village()
        "castle" -> castle()
        "suburban" -> suburban()
        "racing" -> racing()
        "pirate_island" -> pirateIsland()
        "western" -> western()
        "city" -> city()
        "obby" -> obby()
        "capture_the_flag" -> captureTheFlag()
        "arena" -> arena()
        "combat" -> combat()
        else -> null
    }

    // ------------------------------------------------------------------------------------------------ Starting place

    private fun startingPlace(): String {
        val b = MapBuilder()
        b.flat("ground", 0, 0, 0, 160, 160, 0x5C9A3E)
        // a low hill in the back, built from squashed balls
        b.ball("hill", -26, -1.5, -34, 44, 0x6BA648, 0.32)
        b.ball("hill", 30, -1.5, -40, 56, 0x63A043, 0.28)
        // the spawn pad
        b.box("spawn", 0, 0, 0, 4, 0.15, 4, 0xEBEDF1)
        b.box("spawn_mark", 0, 0.15, 0, 1.4, 0.05, 1.4, 0x181B2B)
        // a cabin, a pond and a path
        b.house(12, -9, 7, 6, 3.2, 0xB88C5A, 0x7A3E2A, face = 3, alongX = false)
        b.flat("path", 5, 0.03, -5, 1.6, 12, 0xC9B27C)
        b.cyl("pond", -12, 0, -4, 9, 0.08, 0x3E86C9, glow = 0x0B2438)
        b.cyl("pond_rim", -12, 0, -4, 10, 0.05, 0x8A8F96)
        val trees = listOf(-18 to 8, -8 to 14, 6 to 14, 16 to 8, 22 to -2, -22 to -10, -4 to -16, 8 to -20, 20 to -18, -16 to -22, -26 to 0, 26 to 10)
        for ((i, t) in trees.withIndex()) b.tree(t.first, t.second, 4.5 + (i % 3) * 0.9)
        val rocks = listOf(-6 to 6, 9 to 5, -10 to -12, 14 to -14)
        for (r in rocks) b.ball("rock", r.first, -0.2, r.second, 1.6, 0x8A8F96, 0.7)
        return scene("Starting place", cam(f(0, 6, 15), f(0, 1.5, 0)), 0x707A78, listOf(sun()), fog(0xBFDDF5, 0.008), b)
    }

    // ------------------------------------------------------------------------------------------------ Village

    private fun village(): String {
        val b = MapBuilder()
        b.flat("ground", 0, 0, 0, 200, 200, 0x66A046)
        b.flat("street", 0, 0.03, 0, 4.2, 70, 0xC8B07A)
        b.flat("square", 0, 0.04, -4, 14, 14, 0xB9A06C)
        // a well in the square
        b.cyl("well", 0, 0, -4, 3, 1.1, 0x8C9096)
        b.cyl("well_water", 0, 1.05, -4, 2.4, 0.05, 0x3E86C9)
        b.box("well_post", -1.2, 1.1, -4, 0.2, 2.2, 0.2, 0x6B4A2B)
        b.box("well_post", 1.2, 1.1, -4, 0.2, 2.2, 0.2, 0x6B4A2B)
        b.box("well_roof", 0, 3.3, -4, 3.2, 0.2, 1.6, 0x7A3E2A)
        val wall = intArrayOf(0xD9C7A3, 0xC9B089, 0xE0D3B6, 0xBFA57A)
        val roof = intArrayOf(0xA24B32, 0x7A3E2A, 0x8E5A3A, 0x9B4A3A)
        // houses face the street
        val left = listOf(-14.0 to 12.0, -15.0 to 0.0, -14.0 to -14.0, -16.0 to -26.0, -14.0 to 24.0)
        val right = listOf(14.0 to 14.0, 15.0 to 2.0, 14.0 to -12.0, 16.0 to -24.0, 14.0 to 26.0)
        for ((i, p) in left.withIndex()) b.house(p.first, p.second, 7 + (i % 2), 6, 3.2 + (i % 3) * 0.3, wall[i % 4], roof[i % 4], face = 2)
        for ((i, p) in right.withIndex()) b.house(p.first, p.second, 7 + (i % 2), 6, 3.2 + (i % 3) * 0.3, wall[(i + 1) % 4], roof[(i + 2) % 4], face = 3)
        // a big barn at the end of the street
        b.box("barn", 0, 0, -34, 12, 5, 9, 0xA24B32)
        b.put("barn_roof", "cube", 0, 5, -34, 9, 9, 9.8, 0x6B3A2A, 0, 0, 45)
        b.box("barn_door", 0, 0, -29.4, 4, 3.6, 0.15, 0xE8DFC8)
        // fences, hay bales and trees
        for (i in 0 until 6) {
            b.box("fence", -22, 0, -20 + i * 8.0, 0.2, 1.1, 6.5, 0x8E6B45)
            b.box("fence", 22, 0, -20 + i * 8.0, 0.2, 1.1, 6.5, 0x8E6B45)
        }
        for (i in 0 until 4) b.cyl("hay", -7 + i * 4.5, 0, -42, 1.8, 1.4, 0xD8B65A)
        val trees = listOf(-26 to 14, -27 to -6, -25 to -20, 27 to 18, 26 to 0, 25 to -18, -8 to 34, 9 to 34, -30 to 30, 30 to 32, -12 to -44, 14 to -46)
        for ((i, t) in trees.withIndex()) b.tree(t.first, t.second, 4.5 + (i % 3) * 0.8)
        return scene("Village", cam(f(0, 9, 36), f(0, 1.5, 0)), 0x6D7468, listOf(sun()), fog(0xCFE3F2, 0.009), b)
    }

    // ------------------------------------------------------------------------------------------------ Castle

    private fun castle(): String {
        val b = MapBuilder()
        val stone = 0xA7A9AE
        val dark = 0x8A8D93
        b.flat("ground", 0, 0, 0, 220, 220, 0x5E983F)
        b.flat("courtyard", 0, 0.03, 0, 34, 34, 0xB9B4A8)
        b.flat("road", 0, 0.04, 40, 5, 44, 0xC3AD7C)
        // outer walls with a gate gap in the front (z = +18)
        b.box("wall", 0, 0, -18, 38, 6, 2, stone)
        b.box("wall", -18, 0, 0, 2, 6, 34, stone)
        b.box("wall", 18, 0, 0, 2, 6, 34, stone)
        b.box("wall", -11.5, 0, 18, 13, 6, 2, stone)
        b.box("wall", 11.5, 0, 18, 13, 6, 2, stone)
        b.box("gate_top", 0, 4.2, 18, 10, 1.8, 2, dark)
        b.box("gate_door", 0, 0, 18.1, 4.4, 4.2, 0.4, 0x5A3A24)
        // merlons on the top of the walls
        for (i in 0 until 8) {
            val x = -16.0 + i * 4.57
            b.box("merlon", x, 6, -18, 1.6, 1.1, 2, stone)
        }
        for (i in 0 until 6) {
            val z = -13.0 + i * 5.2
            b.box("merlon", -18, 6, z, 2, 1.1, 1.6, stone)
            b.box("merlon", 18, 6, z, 2, 1.1, 1.6, stone)
        }
        for (i in 0 until 3) {
            b.box("merlon", -16.0 + i * 4.5, 6, 18, 1.6, 1.1, 2, stone)
            b.box("merlon", 6.5 + i * 4.5, 6, 18, 1.6, 1.1, 2, stone)
        }
        // four round corner towers with a lighter cap
        for ((sx, sz) in listOf(-18 to -18, 18 to -18, -18 to 18, 18 to 18)) {
            b.cyl("tower", sx, 0, sz, 6, 10, stone)
            b.cyl("tower_top", sx, 10, sz, 7, 1, dark)
            b.cyl("tower_cap", sx, 11, sz, 4.6, 2.4, 0x7A3E2A)
            b.cyl("tower_tip", sx, 13.4, sz, 1.6, 1.6, 0xB4472E)
        }
        // the keep
        b.box("keep", 0, 0, -6, 12, 12, 12, 0xB5B2AA)
        b.box("keep_top", 0, 12, -6, 13, 1, 13, dark)
        for (i in 0 until 5) {
            b.box("keep_merlon", -5.5 + i * 2.75, 13, -12.2, 1.4, 1.2, 1, dark)
            b.box("keep_merlon", -5.5 + i * 2.75, 13, 0.2, 1.4, 1.2, 1, dark)
        }
        b.box("keep_door", 0, 0, 0.05, 3, 4, 0.2, 0x5A3A24)
        b.cyl("flagpole", 0, 13, -6, 0.2, 5, 0x6B4A2B)
        b.box("flag", 1, 16.6, -6, 2, 1.2, 0.1, 0xC0392B)
        // a few trees outside
        for ((i, t) in listOf(-32 to 20, 32 to 22, -34 to -10, 34 to -12, -30 to 40, 30 to 42).withIndex()) b.tree(t.first, t.second, 5 + (i % 2))
        return scene("Castle", cam(f(0, 16, 52), f(0, 4, 0)), 0x70767D, listOf(sun()), fog(0xC9DCEE, 0.007), b)
    }

    // ------------------------------------------------------------------------------------------------ Suburban

    private fun suburban(): String {
        val b = MapBuilder()
        b.flat("ground", 0, 0, 0, 220, 220, 0x6BA648)
        b.flat("road", 0, 0.03, 0, 8, 150, 0x3C3F46)
        b.flat("sidewalk", -5.2, 0.04, 0, 2, 150, 0xC9C9C9)
        b.flat("sidewalk", 5.2, 0.04, 0, 2, 150, 0xC9C9C9)
        for (i in 0 until 14) b.box("dash", 0, 0.04, -60 + i * 9.0, 0.3, 0.02, 4, 0xF2D64B)
        val wall = intArrayOf(0xE9DCC0, 0xC8D6E4, 0xE4C7C0, 0xD3E0C4, 0xF0E6D2, 0xC7C2D6)
        val roof = intArrayOf(0x6E4B3A, 0x4B5563, 0x8A3F34, 0x5A4A42, 0x374151, 0x7A3E2A)
        for (i in 0 until 5) {
            val z = -40.0 + i * 20
            // west side: front door on +x; east side: front door on -x
            b.flat("lawn", -17, 0.02, z, 22, 16, 0x7CB958)
            b.house(-20, z, 8, 9, 3.4, wall[i % 6], roof[i % 6], face = 2)
            b.flat("drive", -10, 0.05, z + 5, 5, 3, 0x9A9CA2)
            b.flat("lawn", 17, 0.02, z, 22, 16, 0x7CB958)
            b.house(20, z, 8, 9, 3.4, wall[(i + 3) % 6], roof[(i + 2) % 6], face = 3)
            b.flat("drive", 10, 0.05, z - 5, 5, 3, 0x9A9CA2)
            // mailboxes and a small fence
            b.box("mailbox", -6.4, 0, z + 2, 0.3, 1.1, 0.4, 0x2B6CB0)
            b.box("mailbox", 6.4, 0, z - 2, 0.3, 1.1, 0.4, 0xC0392B)
            b.box("fence", -27.5, 0, z, 0.15, 1, 14, 0xF1F1F1)
            b.box("fence", 27.5, 0, z, 0.15, 1, 14, 0xF1F1F1)
            b.tree(-13, z - 4, 4.2 + (i % 2) * 0.8)
            b.tree(13, z + 4, 4.2 + ((i + 1) % 2) * 0.8)
        }
        // two parked cars
        for ((x, z, c) in listOf(Triple(-3.0, -22.0, 0xC0392B), Triple(3.0, 18.0, 0x2B6CB0))) {
            b.box("car", x, 0.3, z, 1.8, 0.8, 4, c)
            b.box("car_cabin", x, 1.1, z, 1.6, 0.7, 2, 0xCFE3F2)
        }
        return scene("Suburban", cam(f(0, 9, 44), f(0, 1.5, 0)), 0x707A78, listOf(sun()), fog(0xCFE3F2, 0.008), b)
    }

    // ------------------------------------------------------------------------------------------------ Racing

    private fun racing(): String {
        val b = MapBuilder()
        b.flat("ground", 0, 0, 0, 240, 200, 0x5E983F)
        val n = 28
        val a = 44.0
        val c = 24.0
        fun px(i: Int) = a * cos(2.0 * PI * i / n)
        fun pz(i: Int) = c * sin(2.0 * PI * i / n)
        // the kerbs run 5.6 inside the middle of the track
        fun kx(i: Int) = (a - 5.6) * cos(2.0 * PI * i / n)
        fun kz(i: Int) = (c - 5.6) * sin(2.0 * PI * i / n)
        for (i in 0 until n) {
            val j = (i + 1) % n
            b.segment("track", px(i), pz(i), px(j), pz(j), 10, 0.02, 0.1, 0x3E4048)
            // kerbs on the inside, red and white
            b.segment("kerb", kx(i), kz(i), kx(j), kz(j), 1.2, 0.04, 0.1, if (i % 2 == 0) 0xC0392B else 0xF2F2F2)
        }
        // start line at the right end of the oval
        b.box("start_a", a, 0.1, 0, 10, 0.05, 1, 0xF2F2F2)
        b.box("start_b", a - 2.5, 0.12, 0.5, 5, 0.05, 1, 0x181B2B)
        // an arch over the start line
        b.box("arch_post", a - 6.5, 0, 0, 1, 7, 1, 0x4B5563)
        b.box("arch_post", a + 6.5, 0, 0, 1, 7, 1, 0x4B5563)
        b.box("arch_beam", a, 7, 0, 14, 1.6, 1.4, 0xC0392B)
        // grandstand on the outside of the straight at the bottom
        for (i in 0 until 4) b.box("stand", -6, 0, 38 + i * 2.2, 40, 1.2 + i * 1.2, 2.2, if (i % 2 == 0) 0x8A8D93 else 0xA7A9AE)
        for (i in 0 until 10) b.box("seat", -22 + i * 4.2, 4.8, 44.6, 1.6, 0.9, 1, if (i % 2 == 0) 0x2B6CB0 else 0xC0392B)
        // tyre stacks at the corners
        for ((i, p) in listOf(-30 to 21, 30 to 21, -30 to -21, 30 to -21).withIndex()) {
            b.cyl("tyre", p.first, 0, p.second, 1.6, 0.6, 0x1F2128)
            b.cyl("tyre", p.first, 0.6, p.second, 1.6, 0.6, if (i % 2 == 0) 0xF2F2F2 else 0xC0392B)
        }
        for (t in listOf(-60 to 20, -62 to -12, 60 to 38, 64 to -30, -20 to 62, 18 to -52)) b.tree(t.first, t.second, 6)
        return scene("Racing", cam(f(0, 34, 78), f(0, 0, 0)), 0x707A78, listOf(sun()), fog(0xCFE3F2, 0.004), b)
    }

    // ------------------------------------------------------------------------------------------------ Pirate island

    private fun pirateIsland(): String {
        val b = MapBuilder()
        b.flat("sea", 0, 0, 0, 400, 400, 0x2E7FC1)
        b.flat("sea_light", 0, 0.02, 0, 240, 240, 0x3A92D6)
        // the island: a sand disc and a grass cap
        b.cyl("sand", -8, -1.2, -6, 34, 1.6, 0xE3D08F)
        b.ball("grass", -8, 0.1, -6, 24, 0x5FA244, 0.05)
        b.ball("hill", -10, 0.2, -10, 11, 0x6BAF4E, 0.4)
        for ((i, p) in listOf(-18 to 4, -2 to 6, -14 to -14, 2 to -12, -20 to -4).withIndex()) {
            // a palm: a leaning trunk and a crown of squashed leaves
            b.put("palm_trunk", "cylinder", p.first, 2.2, p.second, 0.5, 4.4, 0.5, 0x8A6A3F, 0, 0, 8 + i * 2)
            b.ball("palm_leaves", p.first + 0.7, 4.3, p.second, 3.6, 0x3F8F3A, 0.22)
            b.ball("palm_leaves", p.first + 0.7, 4.7, p.second, 2.2, 0x4FA04A, 0.25)
        }
        for ((x, z) in listOf(6 to -2, 8 to 2, -26 to -8, -24 to 6)) b.ball("rock", x, -0.3, z, 2.2, 0x7A7F87, 0.7)
        // a treasure chest and a gold pile
        b.box("chest", -6, 0.4, 8, 2, 1.1, 1.3, 0x7A4A24)
        b.box("chest_lid", -6, 1.5, 8, 2.1, 0.3, 1.4, 0x5A3A24)
        b.ball("gold", -3.6, 0.4, 8.4, 1.2, 0xF2C230, 0.6, glow = 0x5A4310)
        // the ship, moored to the east
        b.box("hull", 24, 0, 4, 6, 2.4, 18, 0x6B4A2B)
        b.put("bow", "cube", 24, 1.2, 14, 4.2, 2.4, 4.2, 0x6B4A2B, 0, 45, 0)
        b.box("deck", 24, 2.4, 4, 5.2, 0.25, 17, 0x9A7447)
        b.box("cabin", 24, 2.6, -1.5, 5, 2.4, 4, 0x7A4A24)
        b.cyl("mast", 24, 2.6, 7.5, 0.4, 11, 0x4A3220)
        b.cyl("mast", 24, 2.6, 2.5, 0.4, 9, 0x4A3220)
        b.box("sail", 24, 5.5, 7.8, 4.6, 5, 0.12, 0xF1EBDD)
        b.box("sail", 24, 5, 2.8, 4, 4, 0.12, 0xF1EBDD)
        b.box("flag", 24.8, 12.4, 7.5, 1.6, 0.9, 0.08, 0x181B2B)
        for (i in 0 until 4) b.cyl("barrel", 22.2 + (i % 2) * 3.6, 2.65, 10.2 + (i / 2) * 1.4, 0.9, 1.1, 0x8A5A2B)
        // a small boat on the beach
        b.box("boat", 4, 0, 10, 2, 0.7, 4.4, 0x8A6A3F)
        return scene("Pirate island", cam(f(8, 12, 36), f(4, 1, 0)), 0x707F90, listOf(sun(f(-0.5, -1, -0.2), 0xFFF3D6)), fog(0xBFE0F5, 0.007), b)
    }

    // ------------------------------------------------------------------------------------------------ Western

    private fun western(): String {
        val b = MapBuilder()
        b.flat("ground", 0, 0, 0, 260, 260, 0xD9B36F)
        b.flat("street", 0, 0.03, 0, 9, 90, 0xC49A57)
        val wood = intArrayOf(0x9A6A3E, 0xB07A48, 0x8A5A32, 0xA87848)
        for (i in 0 until 5) {
            val z = -30.0 + i * 14
            val h = 4.2 + (i % 2) * 1.2
            // west side faces +x, east side faces -x; a taller false front and a porch roof on posts
            b.box("shop", -13, 0, z, 9, h, 10, wood[i % 4])
            b.box("front", -8.6, 0, z, 0.4, h + 1.6, 10, wood[(i + 1) % 4])
            b.box("porch_roof", -7, 3.4, z, 3.2, 0.25, 10, 0x6B4A2B)
            b.cyl("post", -5.6, 0, z - 4.5, 0.3, 3.4, 0x6B4A2B)
            b.cyl("post", -5.6, 0, z + 4.5, 0.3, 3.4, 0x6B4A2B)
            b.box("sign", -8.3, h + 0.2, z, 0.2, 1, 5, 0xE8DFC8)
            b.box("shop", 13, 0, z + 5, 9, h, 10, wood[(i + 2) % 4])
            b.box("front", 8.6, 0, z + 5, 0.4, h + 1.6, 10, wood[(i + 3) % 4])
            b.box("porch_roof", 7, 3.4, z + 5, 3.2, 0.25, 10, 0x6B4A2B)
            b.cyl("post", 5.6, 0, z + 0.5, 0.3, 3.4, 0x6B4A2B)
            b.cyl("post", 5.6, 0, z + 9.5, 0.3, 3.4, 0x6B4A2B)
            b.box("sign", 8.3, h + 0.2, z + 5, 0.2, 1, 5, 0xE8DFC8)
        }
        // a water tower at the end of the street
        for ((x, z) in listOf(-2 to -48, 2 to -48, -2 to -44, 2 to -44)) b.cyl("tower_leg", x, 0, z, 0.35, 9, 0x6B4A2B)
        b.cyl("tank", 0, 9, -46, 5.4, 4, 0x8A5A32)
        b.cyl("tank_cap", 0, 13, -46, 5.8, 0.4, 0x4A3220)
        // cacti, barrels, mesas
        for ((i, p) in listOf(-26 to 10, 24 to -10, -30 to -26, 30 to 22, 18 to 40, -20 to 36).withIndex()) {
            b.cyl("cactus", p.first, 0, p.second, 0.9, 3.2 + (i % 2), 0x4F8A3F)
            b.put("cactus_arm", "cylinder", p.first + 0.9, 2.0, p.second, 0.5, 1.4, 0.5, 0x4F8A3F, 0, 0, 90)
            b.cyl("cactus_arm_up", p.first + 1.4, 1.5, p.second, 0.5, 1.2, 0x4F8A3F)
        }
        for (i in 0 until 4) b.cyl("barrel", -5 + i * 1.3, 0, -20, 0.9, 1.1, 0x8A5A2B)
        b.box("mesa", -60, 0, -70, 30, 14, 20, 0xB5683F)
        b.box("mesa", 50, 0, -80, 24, 10, 18, 0xC07A4A)
        b.box("mesa_top", -60, 14, -70, 24, 3, 16, 0xA85A36)
        return scene("Western", cam(f(0, 8, 46), f(0, 2, 0)), 0x7D7360, listOf(sun(f(-0.5, -0.9, -0.2), 0xFFE9C2)), fog(0xEBD9B2, 0.007), b)
    }

    // ------------------------------------------------------------------------------------------------ City

    private fun city(): String {
        val b = MapBuilder()
        b.flat("ground", 0, 0, 0, 300, 300, 0x4A4D55)
        val step = 24.0
        // roads: five streets each way, with a dash in the middle
        for (i in -2..2) {
            b.flat("road_x", 0, 0.03, i * step + 12, 120, 8, 0x30333A)
            b.flat("road_z", i * step + 12, 0.03, 0, 8, 120, 0x30333A)
        }
        val colours = intArrayOf(0x8D99AE, 0xA7B1C2, 0x6C7A92, 0xB8B2A7, 0x7F8FA6, 0x9AA5B1)
        var k = 0
        for (gx in -2..1) for (gz in -2..1) {
            // four buildings in a 4x4 block pattern: the middle ones are taller
            val cx = gx * step + 24
            val cz = gz * step + 24
            val h = 10.0 + ((gx * 7 + gz * 13 + 40) % 9) * 4.5
            b.box("tower", cx - 4, 0, cz - 4, 7, h, 7, colours[k % 6]); k++
            b.box("tower", cx + 4, 0, cz + 4, 7, h * 0.6 + 4, 7, colours[k % 6]); k++
            b.box("roof_box", cx - 4, h, cz - 4, 3, 1.4, 3, 0x4B5563)
            // a lit window strip on the front of the taller tower
            b.box("lights", cx - 4, h * 0.5, cz - 0.45, 5.4, 1.2, 0.1, 0xFFE9B0, glow = 0x806A30)
        }
        // street lamps along the kerb of one street
        for (i in 0 until 9) {
            val lx = -42.0 + i * 12
            b.cyl("lamp", lx, 0, 8.3, 0.2, 5, 0x3A3D45)
            b.ball("lamp_light", lx, 5, 8.3, 0.7, 0xFFE9B0, glow = 0xFFD98A)
        }
        // cars
        for ((i, p) in listOf(-30 to 12, 8 to 12, 40 to 12, 12 to -10, 12 to 30, 36 to 36).withIndex()) {
            val alongX = i < 3
            b.box("car", p.first, 0.3, p.second, if (alongX) 4.0 else 1.9, 0.8, if (alongX) 1.9 else 4.0, intArrayOf(0xC0392B, 0x2B6CB0, 0xF2D64B)[i % 3])
            b.box("car_cabin", p.first, 1.1, p.second, if (alongX) 2.0 else 1.6, 0.7, if (alongX) 1.6 else 2.0, 0xCFE3F2)
        }
        return scene(
            "City", cam(f(12, 70, 110), f(12, 4, 8)), 0x5F6B80,
            listOf(sun(f(-0.5, -0.8, -0.4), 0xFFD9B0)), fog(0xD7C8B8, 0.004), b
        )
    }

    // ------------------------------------------------------------------------------------------------ Obby

    private fun obby(): String {
        val b = MapBuilder()
        // the floor is lava: stepping off the platforms is the point of the game
        b.flat("lava", 0, -12, -40, 200, 200, 0xC0392B)
        b.flat("lava_glow", 0, -11.95, -40, 120, 120, 0xE8662B)
        val colours = intArrayOf(0xE74C3C, 0xF39C12, 0xF1C40F, 0x2ECC71, 0x3498DB, 0x9B59B6)
        b.box("start", 0, 0, 0, 8, 1, 8, 0xEBEDF1)
        b.box("start_mark", 0, 1, 0, 2.4, 0.05, 2.4, 0x181B2B)
        // a winding path of platforms, each a little higher
        var x = 0.0
        var y = 0.0
        var z = -9.0
        for (i in 0 until 26) {
            z -= 6.5
            x = 7.0 * sin(i * 0.8)
            if (i % 3 == 2) y += 0.5
            val size = if (i % 5 == 4) 2.8 else 5.0
            b.box("step", x, y, z, size, 0.8, size, colours[i % 6])
        }
        // the finish
        b.box("finish", x, y, z - 8, 8, 1, 8, 0xF2C230, glow = 0x5A4310)
        b.cyl("finish_pillar", x - 3, y + 1, z - 8, 0.6, 5, 0xF2F2F2)
        b.cyl("finish_pillar", x + 3, y + 1, z - 8, 0.6, 5, 0xF2F2F2)
        b.box("finish_beam", x, y + 6, z - 8, 7, 0.8, 0.8, 0xF2C230, glow = 0x5A4310)
        return scene("Obby", cam(f(0, 10, 16), f(0, 1, -16)), 0x7A7F90, listOf(sun()), null, b)
    }

    // ------------------------------------------------------------------------------------------------ Capture the flag

    private fun captureTheFlag(): String {
        val b = MapBuilder()
        b.flat("ground", 0, 0, 0, 180, 120, 0x5E983F)
        b.flat("field", 0, 0.02, 0, 100, 56, 0x6BA648)
        b.box("midline", 0, 0.03, 0, 0.6, 0.03, 56, 0xF2F2F2)
        b.cyl("centre_ring", 0, 0, 0, 12, 0.04, 0xF2F2F2)
        b.cyl("centre_ring_in", 0, 0.04, 0, 11, 0.04, 0x6BA648)
        for ((side, colour, name) in listOf(Triple(-1, 0xC0392B, "red"), Triple(1, 0x2B6CB0, "blue"))) {
            val bx = side * 40.0
            b.flat("base_$name", bx, 0.05, 0, 14, 22, colour)
            // three walls: the open side faces the middle
            b.box("base_wall", bx + side * 7.5, 0, 0, 1.2, 3.5, 24, 0xD8D8DC)
            b.box("base_wall", bx, 0, -12, 15, 3.5, 1.2, 0xD8D8DC)
            b.box("base_wall", bx, 0, 12, 15, 3.5, 1.2, 0xD8D8DC)
            // the flag
            b.cyl("pole_$name", bx, 0, 0, 0.3, 7, 0xBFC3C9)
            b.box("flag_$name", bx - side * 1.3, 5.2, 0, 2.2, 1.4, 0.1, colour)
            b.cyl("spawn_$name", bx - side * 3, 0.05, 6, 3, 0.1, 0xEBEDF1)
            b.cyl("spawn_$name", bx - side * 3, 0.05, -6, 3, 0.1, 0xEBEDF1)
        }
        // cover in the middle: crates and low walls, the same on both halves
        for ((x, z) in listOf(-10 to 8, -10 to -8, -18 to 0, -24 to 14, -24 to -14)) {
            b.box("crate", x, 0, z, 2.4, 2.4, 2.4, 0x9A6A3E)
            b.box("crate", -x, 0, -z, 2.4, 2.4, 2.4, 0x9A6A3E)
        }
        for ((x, z) in listOf(-16 to 8, -16 to -8)) {
            b.box("wall", x, 0, z, 1, 2.2, 7, 0xB5B2AA)
            b.box("wall", -x, 0, -z, 1, 2.2, 7, 0xB5B2AA)
        }
        for (i in 0 until 8) {
            b.tree(-50 + i * 14, 34, 6)
            b.tree(-50 + i * 14, -34, 6)
        }
        return scene("Capture the flag", cam(f(0, 36, 52), f(0, 0, 0)), 0x707A78, listOf(sun()), fog(0xCFE3F2, 0.004), b)
    }

    // ------------------------------------------------------------------------------------------------ Arena

    private fun arena(): String {
        val b = MapBuilder()
        b.flat("ground", 0, 0, 0, 260, 260, 0x3A3D45)
        b.cyl("floor", 0, 0, 0, 64, 0.6, 0x8A8D93)
        b.cyl("floor_ring", 0, 0.6, 0, 54, 0.04, 0xA7A9AE)
        b.cyl("centre", 0, 0.6, 0, 14, 1.6, 0xB5B2AA)
        b.cyl("centre_top", 0, 2.2, 0, 12, 0.2, 0xE0B040, glow = 0x4A3A10)
        // the ring wall: pieces on a circle
        val n = 28
        val rad = 31.0
        for (i in 0 until n) {
            val j = (i + 1) % n
            val a1 = 2.0 * PI * i / n
            val a2 = 2.0 * PI * j / n
            b.segment("wall", rad * cos(a1), rad * sin(a1), rad * cos(a2), rad * sin(a2), 1.6, 0.6, 5, if (i % 2 == 0) 0xB5B2AA else 0xA7A9AE)
        }
        // coloured spawn pads on a smaller circle
        val pads = intArrayOf(0xC0392B, 0x2B6CB0, 0x2ECC71, 0xF1C40F)
        for (i in 0 until 8) {
            val a = 2.0 * PI * i / 8
            b.cyl("spawn", 22 * cos(a), 0.6, 22 * sin(a), 3.2, 0.1, pads[i % 4])
        }
        // pillars for cover
        for (i in 0 until 4) {
            val a = PI / 4 + i * PI / 2
            b.cyl("pillar", 12 * cos(a), 0.6, 12 * sin(a), 2.2, 5, 0xD8D8DC)
            b.cyl("pillar_top", 12 * cos(a), 5.6, 12 * sin(a), 2.8, 0.5, 0xA7A9AE)
        }
        // four lamps on the wall
        for (i in 0 until 4) {
            val a = i * PI / 2
            b.cyl("lamp", 31 * cos(a), 5.6, 31 * sin(a), 0.5, 1.2, 0x3A3D45)
            b.ball("lamp_light", 31 * cos(a), 6.8, 31 * sin(a), 1.2, 0xFFE9B0, glow = 0xFFD98A)
        }
        return scene("Arena", cam(f(0, 34, 46), f(0, 0, 0)), 0x5F6270, listOf(sun(f(-0.3, -1, -0.4), 0xFFEFD8)), fog(0x2E3340, 0.006), b)
    }

    // ------------------------------------------------------------------------------------------------ Combat

    private fun combat(): String {
        val b = MapBuilder()
        b.flat("ground", 0, 0, 0, 200, 200, 0x7A8450)
        b.flat("field", 0, 0.02, 0, 60, 60, 0x8A9460)
        // sandbag walls forming a loose ring
        for (i in 0 until 12) {
            val a = 2.0 * PI * i / 12
            if (i % 3 == 0) continue
            b.put("sandbag", "cube", 18 * cos(a), 0.6, 18 * sin(a), 5.2, 1.2, 1.4, 0xC7B07A, 0, (-a * 180.0 / PI + 90.0), 0)
        }
        // a watchtower in the middle
        for ((x, z) in listOf(-2 to -2, 2 to -2, -2 to 2, 2 to 2)) b.cyl("tower_leg", x, 0, z, 0.5, 7, 0x6B4A2B)
        b.box("tower_floor", 0, 7, 0, 6, 0.4, 6, 0x8E6B45)
        b.box("tower_rail", 0, 7.4, 2.8, 6, 1, 0.2, 0x6B4A2B)
        b.box("tower_rail", 0, 7.4, -2.8, 6, 1, 0.2, 0x6B4A2B)
        b.box("tower_rail", 2.8, 7.4, 0, 0.2, 1, 6, 0x6B4A2B)
        b.box("tower_rail", -2.8, 7.4, 0, 0.2, 1, 6, 0x6B4A2B)
        b.box("tower_roof", 0, 10, 0, 7, 0.3, 7, 0x4A3A2A)
        for ((x, z) in listOf(-3 to -3, 3 to -3, -3 to 3, 3 to 3)) b.cyl("roof_post", x, 7.4, z, 0.25, 2.6, 0x6B4A2B)
        // a ramp up to the tower
        b.put("ramp", "cube", 0, 3.5, 6.2, 3, 0.4, 9.4, 0x8E6B45, 48, 0, 0)
        // crates and barrels
        for ((i, p) in listOf(-12 to 6, 12 to -6, -8 to -14, 10 to 14, -22 to -2, 22 to 4).withIndex()) {
            b.box("crate", p.first, 0, p.second, 2, 2, 2, 0x9A6A3E)
            if (i % 2 == 0) b.box("crate", p.first + 0.3, 2, p.second, 1.4, 1.4, 1.4, 0xB07A48)
        }
        for (i in 0 until 6) b.cyl("barrel", -26 + (i % 3) * 1.2, 0, 16 + (i / 3) * 1.2, 1, 1.2, if (i % 2 == 0) 0x2B6CB0 else 0xC0392B)
        // health stations: a white box with a red cross
        for ((x, z) in listOf(-26 to -10, 26 to 10, 0 to -24, 0 to 26)) {
            b.box("health", x, 0, z, 1.6, 1.2, 1.6, 0xF2F2F2)
            b.box("cross", x, 1.2, z, 1.0, 0.05, 0.3, 0xC0392B)
            b.box("cross", x, 1.2, z, 0.3, 0.05, 1.0, 0xC0392B)
        }
        for ((i, t) in listOf(-36 to 24, 36 to -24, -34 to -30, 34 to 30).withIndex()) b.tree(t.first, t.second, 5 + i % 2)
        return scene("Combat", cam(f(0, 24, 40), f(0, 2, 0)), 0x6A7058, listOf(sun()), fog(0xCFE3F2, 0.006), b)
    }
}
