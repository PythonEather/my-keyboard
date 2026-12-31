package com.expressive.keyboard

import kotlin.math.max
import kotlin.math.sqrt

/*
 * 12.3.0 beta 19: Atlas editor extras. Frames, team colour, night glow, light points and the building maker.
 * Frames are ordinary sprites name_00, name_01, ... so kb.world2d plays them with world:anim and nothing in the engine changes.
 * No Android classes here: the Studio dialog and the MCP tools share it.
 */
internal object AtlasExtras {
    private val FRAME = Regex("^(.+)_(\\d{2})$")

    fun base(name: String): String = FRAME.matchEntire(name)?.groupValues?.get(1) ?: name
    private fun suffix(name: String): String = name.substring(base(name).length)

    /** Every frame of the set [name] belongs to, in order; just [name] when it is not a frame. */
    fun frames(name: String, all: List<String>): List<String> {
        val b = FRAME.matchEntire(name)?.groupValues?.get(1) ?: return listOf(name)
        return all.filter { FRAME.matchEntire(it)?.groupValues?.get(1) == b }.sorted().ifEmpty { listOf(name) }
    }

    private fun load(stored: String, name: String): AtlasSprite = requireNotNull(Atlas.load(stored, name)) { "Sprite $name cannot be read" }

    private fun write(stored: String, name: String, sprite: AtlasSprite): String =
        PluginPackage.putBytes(stored, Atlas.path(name), Atlas.encode(sprite).toByteArray(Charsets.UTF_8), replace = true)

    /** A copy of [name] as the next frame. A single sprite "walk" becomes walk_00 first and keeps its cell. */
    fun addFrame(stored: String, name: String): Pair<String, String> {
        require(Atlas.names(stored).size < Atlas.MAX_SPRITES) { "A project holds ${Atlas.MAX_SPRITES} sprites" }
        var project = stored
        var current = name
        if (!FRAME.matches(current)) {
            require(current.length <= 29) { "Shorten the name to 29 letters first" }
            val first = current + "_00"
            require(first !in Atlas.names(project)) { "$first already exists" }
            project = Atlas.rename(project, current, first)
            current = first
        }
        val number = frames(current, Atlas.names(project)).last().takeLast(2).toInt() + 1
        require(number <= 99) { "A set holds 100 frames" }
        val next = base(current) + "_" + number.toString().padStart(2, '0')
        return write(project, next, load(project, current)) to next
    }

    /** name -> the cell numbers of its frames, for packed sets of two or more. */
    fun animations(order: List<String>): Map<String, List<Int>> =
        order.withIndex().filter { FRAME.matches(it.value) }
            .groupBy { base(it.value) }
            .filterValues { it.size > 1 }
            .mapValues { (_, list) -> list.sortedBy { it.value }.map { it.index + 1 } }

    fun animationText(order: List<String>): String =
        animations(order).entries.joinToString("\n") { (name, cells) -> "world:anim(\"$name\", { frames = { ${cells.joinToString()} }, fps = 8 })" }

    private fun copyName(name: String, tag: String): String = base(name).take(32 - tag.length - suffix(name).length) + tag + suffix(name)

    private fun copies(stored: String, name: String, tag: String, change: (AtlasSprite) -> AtlasSprite): Pair<String, List<String>> {
        val have = Atlas.names(stored)
        val group = frames(name, have)
        val made = group.map { copyName(it, tag) }
        require((have + made).toSet().size <= Atlas.MAX_SPRITES) { "A project holds ${Atlas.MAX_SPRITES} sprites" }
        var next = stored
        group.forEachIndexed { i, n -> next = write(next, made[i], change(load(stored, n))) }
        return next to made
    }

    // ------------------------------------------------------------------ team colour

    fun isTeam(layer: AtlasLayer): Boolean = layer.name.lowercase().startsWith("team")

    /** [px] painted [color], keeping its shading: the brightest pixel gets the colour as it is. */
    fun recolor(px: IntArray, color: Int): IntArray {
        fun light(p: Int): Int = max(max((p ushr 16) and 255, (p ushr 8) and 255), p and 255)
        var top = 0
        for (p in px) if (p ushr 24 != 0) top = max(top, light(p))
        return IntArray(px.size) { i ->
            val p = px[i]
            if (p ushr 24 == 0) p else {
                val l = if (top == 0) 1 else light(p)
                val t = if (top == 0) 1 else top
                fun channel(s: Int): Int = ((color ushr s) and 255) * l / t
                (p and 0xFF000000.toInt()) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
            }
        }
    }

    fun teamCopy(stored: String, name: String, color: Int): Pair<String, List<String>> {
        val group = frames(name, Atlas.names(stored))
        require(group.any { n -> load(stored, n).layers.any { isTeam(it) } }) { "Add a layer named team and paint the team parts on it" }
        val hex = (color and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()
        return copies(stored, name, "-$hex") { s ->
            for (l in s.layers) if (isTeam(l)) l.pixels = recolor(l.pixels, color)
            s
        }
    }

    // ------------------------------------------------------------------ night

    fun isGlow(layer: AtlasLayer): Boolean = layer.name.lowercase().let { it.startsWith("glow") || it.startsWith("light") }

    /** Only what shines at night: the glow layers, minus what covers them, plus a soft halo. */
    fun night(s: AtlasSprite): IntArray {
        val n = s.size
        val core = IntArray(n * n)
        for (l in s.layers) {
            if (!l.visible) continue
            val glow = isGlow(l)
            for (i in core.indices) {
                if (glow) core[i] = Atlas.over(l.pixels[i], core[i], l.opacity)
                else {
                    val cover = (l.pixels[i] ushr 24) * l.opacity / 100
                    if (cover > 0 && core[i] != 0) core[i] = (core[i] and 0xFFFFFF) or (((core[i] ushr 24) * (255 - cover) / 255) shl 24)
                }
            }
        }
        val out = core.copyOf()
        val r = max(2, n / 32)
        for (y in 0 until n) for (x in 0 until n) {
            val p = core[y * n + x]
            val a = p ushr 24
            if (a == 0) continue
            for (j in -r..r) for (i in -r..r) {
                val tx = x + i
                val ty = y + j
                if (tx < 0 || ty < 0 || tx >= n || ty >= n) continue
                val d = sqrt((i * i + j * j).toFloat())
                if (d > r) continue
                val halo = (a * 0.35f * (1f - d / (r + 1))).toInt()
                val at = ty * n + tx
                if (halo > (out[at] ushr 24)) out[at] = (halo shl 24) or (p and 0xFFFFFF)
            }
        }
        return out
    }

    /** The editor's night view: the picture darkened and bluish, with the lights on top. */
    fun nightPreview(s: AtlasSprite): IntArray {
        val day = s.composite()
        val lit = night(s)
        return IntArray(day.size) { i ->
            val p = day[i]
            val red = (((p ushr 16) and 255) * 0.28f).toInt()
            val green = (((p ushr 8) and 255) * 0.32f).toInt()
            val blue = ((p and 255) * 0.5f).toInt()
            Atlas.over(lit[i], (p and 0xFF000000.toInt()) or (red shl 16) or (green shl 8) or blue, 100)
        }
    }

    /** name-night (and one per frame): draw it over the building with glow = true. */
    fun nightCopy(stored: String, name: String): Pair<String, List<String>> {
        val group = frames(name, Atlas.names(stored))
        require(group.any { n -> load(stored, n).layers.any { isGlow(it) } }) { "Add a layer named glow or use the Light tool first" }
        return copies(stored, name, "-night") { s -> AtlasSprite(s.size, mutableListOf(AtlasLayer("glow", night(s))), s.pivotX, s.pivotY) }
    }

    /** A light point: bright in the middle, fading to the edge. */
    fun light(px: IntArray, size: Int, x: Int, y: Int, radius: Int, color: Int, mx: Boolean, my: Boolean) {
        fun one(cx: Int, cy: Int) {
            for (j in -radius..radius) for (i in -radius..radius) {
                val tx = cx + i
                val ty = cy + j
                if (tx < 0 || ty < 0 || tx >= size || ty >= size) continue
                val d = sqrt((i * i + j * j).toFloat())
                if (d > radius) continue
                val a = (255 * (1f - d / (radius + 1))).toInt()
                px[ty * size + tx] = Atlas.over((a shl 24) or (color and 0xFFFFFF), px[ty * size + tx], 100)
            }
        }
        one(x, y)
        if (mx) one(size - 1 - x, y)
        if (my) one(x, size - 1 - y)
        if (mx && my) one(size - 1 - x, size - 1 - y)
    }

    // ------------------------------------------------------------------ buildings

    private fun shade(color: Int, k: Float): Int {
        fun channel(s: Int): Int = (((color ushr s) and 255) * k).toInt().coerceIn(0, 255)
        return 0xFF000000.toInt() or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /** An isometric tower: two walls, a roof, rows of windows, some of them lit on the glow layer. */
    fun building(size: Int, floors: Int, wall: Int, litPercent: Int, seed: Long): AtlasSprite {
        val names = listOf("shadow", "walls", "windows", "roof", "glow")
        val layers = names.map { AtlasLayer(it, IntArray(size * size)) }
        val (shadow, walls, windows, roof, glow) = layers.map { it.pixels }
        fun set(px: IntArray, x: Int, y: Int, color: Int) { if (x >= 0 && y >= 0 && x < size && y < size) px[y * size + x] = color }

        val half = max(8, size * 3 / 10)
        val middle = size / 2
        val ground = size - 3
        val room = max(3, size - 8 - half)
        val floorHeight = (room / floors.coerceAtLeast(1)).coerceIn(3, max(3, size / 10))
        val count = floors.coerceIn(1, max(1, room / floorHeight))
        val height = count * floorHeight
        val step = max(3, half / 4)
        val columns = half / step + 1
        val random = java.util.Random(seed)
        val lit = BooleanArray(2 * count * columns) { random.nextInt(100) < litPercent }
        val slide = size / 12

        for (dx in -half until half) {
            val x = middle + dx
            val side = if (dx < 0) 0 else 1
            val u = if (dx < 0) -dx - 1 else dx
            val bottom = ground - u / 2
            val face = if (side == 0) 0.68f else 1f
            for (y in bottom - (half - u) + 1..bottom) set(shadow, x + slide, y + 1, 0x66000000)
            for (v in 0 until height) set(walls, x, bottom - v, shade(wall, face))
            val top = bottom - height
            for (y in top - (half - u) + 1..top) set(roof, x, y, shade(wall, 1.25f))
            val column = u / step
            val inColumn = u % step
            if (inColumn >= 1 && inColumn < step - 1) {
                for (floor in 0 until count) for (row in 1 until floorHeight - 1) {
                    val y = bottom - (floor * floorHeight + row)
                    set(windows, x, y, shade(0x7FA6C9, face))
                    if (lit[(side * count + floor) * columns + column]) set(glow, x, y, 0xFFFFD978.toInt())
                }
            }
        }
        if (count >= 8) {
            val centre = ground - height - half / 2
            val tip = max(1, centre - half / 2 - 3)
            Atlas.line(roof, size, middle, centre, middle, tip, 1, shade(wall, 0.5f), false, false)
            set(glow, middle, tip, 0xFFFF3B30.toInt())
        }
        return AtlasSprite(size, layers.toMutableList())
    }
}
