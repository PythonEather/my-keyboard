package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.InflaterInputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * 12.3.0 beta 16: the Atlas editor core, for kb.world2d pictures.
 *
 * A sprite is a square of up to 256 pixels made of layers, saved as atlas/<name>.sprite.json. "Pack" puts every sprite into
 * atlas/sheet.png, 8 cells in a row. A sprite keeps its cell number when others are added, renamed or deleted
 * (atlas/sheet.json remembers the order), so a game's sprite = 3 stays the same picture.
 *
 * No Android classes here: the Studio dialog and the MCP tools share it.
 */

internal class AtlasLayer(var name: String, var pixels: IntArray, var visible: Boolean = true, var opacity: Int = 100)

/** [pivotX], [pivotY] is the point a unit or a turret turns around; Pack puts it in the middle of the cell. */
internal class AtlasSprite(val size: Int, val layers: MutableList<AtlasLayer>, var pivotX: Int = size / 2, var pivotY: Int = size / 2) {
    /** The visible layers, bottom first, blended into one picture (0xAARRGGBB). */
    fun composite(): IntArray {
        val out = IntArray(size * size)
        for (l in layers) {
            if (!l.visible) continue
            for (i in out.indices) out[i] = Atlas.over(l.pixels[i], out[i], l.opacity)
        }
        return out
    }
}

internal class AtlasSheet(val stored: String, val order: List<String>, val rows: Int, val cell: Int, val clipped: List<String> = emptyList())

internal object Atlas {
    const val FOLDER = "atlas/"
    const val SUFFIX = ".sprite.json"
    const val SHEET_PNG = "atlas/sheet.png"
    const val SHEET_JSON = "atlas/sheet.json"
    const val COLS = 8
    const val MAX_SPRITES = 128
    const val MAX_LAYERS = 8
    val SIZES = listOf(32, 64, 128, 256)

    fun path(name: String): String = "$FOLDER$name$SUFFIX"

    fun cleanName(raw: String): String? {
        val t = raw.trim()
        val ok = t.length in 1..32 && t.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' }
        return if (ok) t else null
    }

    fun names(stored: String): List<String> = runCatching { PluginPackage.list(stored) }.getOrDefault(emptyList())
        .map { it.path }.filter { it.startsWith(FOLDER) && it.endsWith(SUFFIX) }
        .map { it.removePrefix(FOLDER).removeSuffix(SUFFIX) }.sorted()

    fun freeName(base: String, taken: List<String>): String {
        if (base !in taken) return base
        var n = 2
        while ("${base}_$n" in taken) n++
        return "${base}_$n"
    }

    /** True for a 2D project: it has sprites already, or a script uses kb.world2d. A 3D-only project has neither. */
    fun uses(stored: String): Boolean {
        if (names(stored).isNotEmpty()) return true
        val files = runCatching { PluginPackage.list(stored) }.getOrDefault(emptyList())
        return files.any { e ->
            !e.big && (e.path.endsWith(".lua") || e.path.endsWith(".js")) &&
                runCatching { PluginPackage.read(stored, e.path) }.getOrNull()?.contains("world2d") == true
        }
    }

    fun blank(size: Int): AtlasSprite = AtlasSprite(
        size, mutableListOf(AtlasLayer("shadow", IntArray(size * size)), AtlasLayer("body", IntArray(size * size)))
    )

    /** [src] drawn over [dst]; [opacity] is 0..100. */
    fun over(src: Int, dst: Int, opacity: Int): Int {
        val sa = (src ushr 24) * opacity / 100
        if (sa <= 0) return dst
        if (sa >= 255) return src
        val keep = (dst ushr 24) * (255 - sa) / 255
        val a = sa + keep
        fun channel(s: Int) = (((src ushr s) and 255) * sa + ((dst ushr s) and 255) * keep) / a
        return (a shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    // ------------------------------------------------------------------ saving

    fun encode(sprite: AtlasSprite): String {
        val layers = JSONArray()
        for (l in sprite.layers) {
            val raw = ByteBuffer.allocate(l.pixels.size * 4)
            for (p in l.pixels) raw.putInt(p)
            val deflater = Deflater(6)
            deflater.setInput(raw.array())
            deflater.finish()
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
            deflater.end()
            layers.put(
                JSONObject().put("name", l.name).put("visible", l.visible).put("opacity", l.opacity)
                    .put("data", Base64.getEncoder().encodeToString(out.toByteArray()))
            )
        }
        val json = JSONObject().put("size", sprite.size).put("layers", layers)
        if (sprite.pivotX != sprite.size / 2 || sprite.pivotY != sprite.size / 2) json.put("pivot", JSONArray().put(sprite.pivotX).put(sprite.pivotY))
        return json.toString()
    }

    fun decode(text: String): AtlasSprite? = runCatching {
        val o = JSONObject(text)
        val size = o.getInt("size")
        require(size in SIZES)
        val array = o.getJSONArray("layers")
        require(array.length() in 1..MAX_LAYERS)
        val layers = ArrayList<AtlasLayer>()
        for (i in 0 until array.length()) {
            val l = array.getJSONObject(i)
            val bytes = ByteArray(size * size * 4)
            val input = InflaterInputStream(Base64.getDecoder().decode(l.getString("data")).inputStream())
            var at = 0
            while (at < bytes.size) {
                val n = input.read(bytes, at, bytes.size - at)
                if (n < 0) break
                at += n
            }
            input.close()
            require(at == bytes.size)
            val raw = ByteBuffer.wrap(bytes)
            layers.add(AtlasLayer(l.getString("name"), IntArray(size * size) { raw.getInt() }, l.optBoolean("visible", true), l.optInt("opacity", 100).coerceIn(0, 100)))
        }
        val pivot = o.optJSONArray("pivot")
        AtlasSprite(
            size, layers, pivot?.optInt(0, size / 2)?.coerceIn(0, size) ?: (size / 2),
            pivot?.optInt(1, size / 2)?.coerceIn(0, size) ?: (size / 2)
        )
    }.getOrNull()

    fun load(stored: String, name: String): AtlasSprite? =
        runCatching { PluginPackage.bytes(stored, path(name)) }.getOrNull()?.let { decode(String(it, Charsets.UTF_8)) }

    // ------------------------------------------------------------------ drawing (mx mirrors left/right, my mirrors top/bottom)

    fun put(px: IntArray, size: Int, x: Int, y: Int, color: Int, mx: Boolean, my: Boolean) {
        fun one(a: Int, b: Int) { if (a in 0 until size && b in 0 until size) px[b * size + a] = color }
        one(x, y)
        if (mx) one(size - 1 - x, y)
        if (my) one(x, size - 1 - y)
        if (mx && my) one(size - 1 - x, size - 1 - y)
    }

    fun dot(px: IntArray, size: Int, x: Int, y: Int, width: Int, color: Int, mx: Boolean, my: Boolean) {
        val half = (width - 1) / 2f
        val limit = width / 2f * (width / 2f) + 0.25f
        for (j in 0 until width) for (i in 0 until width) {
            val dx = i - half
            val dy = j - half
            if (dx * dx + dy * dy <= limit) put(px, size, x - (width - 1) / 2 + i, y - (width - 1) / 2 + j, color, mx, my)
        }
    }

    fun line(px: IntArray, size: Int, x1: Int, y1: Int, x2: Int, y2: Int, width: Int, color: Int, mx: Boolean, my: Boolean) {
        var x = x1
        var y = y1
        val dx = abs(x2 - x1)
        val dy = -abs(y2 - y1)
        val sx = if (x1 < x2) 1 else -1
        val sy = if (y1 < y2) 1 else -1
        var err = dx + dy
        while (true) {
            dot(px, size, x, y, width, color, mx, my)
            if (x == x2 && y == y2) break
            val e = 2 * err
            if (e >= dy) { err += dy; x += sx }
            if (e <= dx) { err += dx; y += sy }
        }
    }

    fun rect(px: IntArray, size: Int, x1: Int, y1: Int, x2: Int, y2: Int, filled: Boolean, width: Int, color: Int, mx: Boolean, my: Boolean) {
        val l = min(x1, x2)
        val r = max(x1, x2)
        val t = min(y1, y2)
        val b = max(y1, y2)
        if (filled) {
            for (y in t..b) for (x in l..r) put(px, size, x, y, color, mx, my)
        } else {
            line(px, size, l, t, r, t, width, color, mx, my)
            line(px, size, l, b, r, b, width, color, mx, my)
            line(px, size, l, t, l, b, width, color, mx, my)
            line(px, size, r, t, r, b, width, color, mx, my)
        }
    }

    fun oval(px: IntArray, size: Int, x1: Int, y1: Int, x2: Int, y2: Int, filled: Boolean, width: Int, color: Int, mx: Boolean, my: Boolean) {
        val l = min(x1, x2)
        val r = max(x1, x2)
        val t = min(y1, y2)
        val b = max(y1, y2)
        val cx = (l + r + 1) / 2f
        val cy = (t + b + 1) / 2f
        val rx = (r - l + 1) / 2f
        val ry = (b - t + 1) / 2f
        fun inside(x: Int, y: Int): Boolean {
            val u = (x + 0.5f - cx) / rx
            val v = (y + 0.5f - cy) / ry
            return u * u + v * v <= 1f
        }
        for (y in t..b) for (x in l..r) {
            if (!inside(x, y)) continue
            if (filled) put(px, size, x, y, color, mx, my)
            else if (!inside(x - 1, y) || !inside(x + 1, y) || !inside(x, y - 1) || !inside(x, y + 1)) dot(px, size, x, y, width, color, mx, my)
        }
    }

    fun fill(px: IntArray, size: Int, x: Int, y: Int, color: Int, mx: Boolean, my: Boolean) {
        fun from(sx: Int, sy: Int) {
            if (sx !in 0 until size || sy !in 0 until size) return
            val old = px[sy * size + sx]
            if (old == color) return
            val stack = IntArray(size * size)
            var n = 0
            fun push(i: Int) { if (px[i] == old) { px[i] = color; stack[n++] = i } }
            push(sy * size + sx)
            while (n > 0) {
                val i = stack[--n]
                if (i % size > 0) push(i - 1)
                if (i % size < size - 1) push(i + 1)
                if (i >= size) push(i - size)
                if (i < size * (size - 1)) push(i + size)
            }
        }
        from(x, y)
        if (mx) from(size - 1 - x, y)
        if (my) from(x, size - 1 - y)
        if (mx && my) from(size - 1 - x, size - 1 - y)
    }

    /** A picture of any size made to fit a square of [size]: shrunk (never enlarged), shape kept, centred. */
    fun fit(src: IntArray, w: Int, h: Int, size: Int): IntArray {
        val scale = min(1f, size.toFloat() / max(w, h))
        val tw = max(1, (w * scale).toInt())
        val th = max(1, (h * scale).toInt())
        val out = IntArray(size * size)
        for (y in 0 until th) for (x in 0 until tw) {
            out[(y + (size - th) / 2) * size + x + (size - tw) / 2] = src[(y * h / th) * w + x * w / tw]
        }
        return out
    }

    // ------------------------------------------------------------------ the sheet

    private fun sheetOrder(stored: String): MutableList<String> = runCatching {
        val a = JSONObject(String(PluginPackage.bytes(stored, SHEET_JSON)!!, Charsets.UTF_8)).getJSONArray("order")
        MutableList(a.length()) { a.getString(it) }
    }.getOrDefault(ArrayList())

    /** Cell number (from 1) of each packed sprite, "" for a free cell. Empty before the first pack. */
    fun packed(stored: String): List<String> = sheetOrder(stored)

    fun pack(stored: String): AtlasSheet {
        val have = names(stored)
        require(have.isNotEmpty()) { "There are no sprites to pack" }
        val order = sheetOrder(stored).map { if (it in have) it else "" }.toMutableList()
        for (n in have) {
            if (n in order) continue
            val free = order.indexOf("")
            if (free >= 0) order[free] = n else order.add(n)
        }
        while (order.isNotEmpty() && order.last().isEmpty()) order.removeAt(order.lastIndex)
        require(order.size <= MAX_SPRITES) { "A sheet holds $MAX_SPRITES sprites" }
        val sprites = order.map { n -> if (n.isEmpty()) null else requireNotNull(load(stored, n)) { "Sprite $n cannot be read" } }
        val cell = sprites.maxOf { it?.size ?: 0 }
        val rows = (order.size + COLS - 1) / COLS
        val w = COLS * cell
        val px = IntArray(w * rows * cell)
        val clipped = ArrayList<String>()
        sprites.forEachIndexed { i, s ->
            if (s == null) return@forEachIndexed
            val picture = s.composite()
            val cellX = (i % COLS) * cell
            val cellY = (i / COLS) * cell
            val left = cellX + (cell - s.size) / 2 + s.size / 2 - s.pivotX
            val top = cellY + (cell - s.size) / 2 + s.size / 2 - s.pivotY
            var lost = false
            for (y in 0 until s.size) for (x in 0 until s.size) {
                val p = picture[y * s.size + x]
                if (p ushr 24 == 0) continue
                val tx = left + x
                val ty = top + y
                if (tx >= cellX && tx < cellX + cell && ty >= cellY && ty < cellY + cell) px[ty * w + tx] = p else lost = true
            }
            if (lost) clipped.add(order[i])
        }
        val info = JSONObject().put("order", JSONArray(order)).put("cell", cell).put("cols", COLS).put("rows", rows)
        val next = PluginPackage.putAll(
            stored, listOf(SHEET_PNG to PngWriter.encode(w, rows * cell, px), SHEET_JSON to info.toString().toByteArray(Charsets.UTF_8))
        )
        return AtlasSheet(next, order, rows, cell, clipped)
    }

    /** Renames a sprite and keeps its cell. */
    fun rename(stored: String, from: String, to: String): String {
        var next = PluginPackage.move(stored, path(from), path(to))
        val order = sheetOrder(next)
        if (from in order) {
            val info = JSONObject(String(PluginPackage.bytes(next, SHEET_JSON)!!, Charsets.UTF_8))
                .put("order", JSONArray(order.map { if (it == from) to else it }))
            next = PluginPackage.putAll(next, listOf(SHEET_JSON to info.toString().toByteArray(Charsets.UTF_8)))
        }
        return next
    }
}
