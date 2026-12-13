package com.expressive.keyboard

import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.asin
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * PocketLight, Texture import and create: texture import and create (the pure part).
 *
 *  - [TextureInspector] reads a picture's size from its header and says what it costs and what to watch for. It changes nothing.
 *  - [PngWriter] writes a PNG without any Android class, so the Studio, the MCP tool make_texture and the tests share one writer.
 *  - [TextureMaker] makes flat colour and gradient pictures; [TextureResize] makes a picture smaller; [PaintCanvas] is the small
 *    paint tool's picture (brush, fill, tile preview).
 *  - [SpherePreview] draws a lit sphere with a picture and the material numbers, for the preview of the Textures screen.
 *
 * No Android classes here, so it can run on a plain JVM. The limits are rules of thumb for a Redmi 9C, not measurements.
 */

internal class TextureReport(
    val path: String,
    val width: Int,
    val height: Int,
    val fileBytes: Int,
    /** true or false for a PNG and a JPEG; null when this reader cannot tell (a .webp). */
    val hasAlpha: Boolean?,
    val warnings: List<String>
) {
    /** The picture as plain RGBA, 4 bytes a pixel, no mipmaps. */
    val rgbaBytes: Long get() = width.toLong() * height * 4

    /** What ETC1 (4 bits a pixel, in blocks of 4 x 4) would take. ETC1 has no alpha, so it only applies to a picture without transparency. */
    val etc1Bytes: Long get() = ((width + 3) / 4).toLong() * ((height + 3) / 4) * 8

    fun lines(): List<String> {
        val out = ArrayList<String>()
        out += "$path: $width x $height pixels, file ${ModelReport.sizeText(fileBytes)}"
        out += "Memory as plain RGBA: ${TextureInspector.memText(rgbaBytes)} (without mipmaps)" +
            if (hasAlpha == false) ", as ETC1 about ${TextureInspector.memText(etc1Bytes)}" else ""
        out += when (hasAlpha) {
            true -> "Transparency: yes"
            false -> "Transparency: no"
            null -> "Transparency: not checked for this file type"
        }
        for (w in warnings) out += "Warning: $w"
        return out
    }
}

internal object TextureInspector {
    /** Rules of thumb for a Redmi 9C, not measurements. */
    const val SIDE_BIG = 1024
    const val FILE_BIG = 1024 * 1024

    val EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")

    fun isPicture(path: String): Boolean = path.substringAfterLast('.', "").lowercase(Locale.ROOT) in EXTENSIONS

    fun memText(b: Long): String = if (b >= 1048576L) String.format(Locale.US, "%.1f MB", b / 1048576.0) else (b / 1024 + 1).toString() + " KB"

    /** PNG: true when the colour type has an alpha channel, or a palette picture carries a tRNS chunk. JPEG: false. Else null. */
    fun alphaOf(b: ByteArray): Boolean? {
        if (b.size >= 33 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte()) {
            val colour = b[25].toInt() and 0xFF
            if (colour == 4 || colour == 6) return true
            return pngHasChunk(b, "tRNS")
        }
        if (b.size > 4 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()) return false
        return null
    }

    private fun pngHasChunk(b: ByteArray, name: String): Boolean {
        var i = 8
        while (i + 12 <= b.size) {
            val len = ((b[i].toInt() and 0xFF) shl 24) or ((b[i + 1].toInt() and 0xFF) shl 16) or ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
            val type = String(b, i + 4, 4, Charsets.ISO_8859_1)
            if (type == name) return true
            if (type == "IDAT" || type == "IEND" || len < 0) return false
            i += 12 + len
        }
        return false
    }

    /** null when the bytes are not a PNG or JPEG this can read the size of. */
    fun inspect(path: String, bytes: ByteArray): TextureReport? {
        val size = ImageSize.of(bytes) ?: return null
        val w = size[0]
        val h = size[1]
        val alpha = alphaOf(bytes)
        val warn = ArrayList<String>()
        if (w > SIDE_BIG || h > SIDE_BIG) warn += "bigger than $SIDE_BIG pixels on a side. A cheap phone keeps it in memory at $w x $h; make it smaller with Resize."
        if (!isPow2(w) || !isPow2(h)) warn += "the size is not a power of two. A power of two (256, 512, 1024) is the safest on a cheap phone."
        if (bytes.size > FILE_BIG) warn += "the file is over 1 MB (${ModelReport.sizeText(bytes.size)})."
        if (alpha == true) warn += "it has transparency. ETC1 has no alpha, so it cannot be packed that way. ETC2 and ASTC copies of such pictures were never checked here."
        return TextureReport(path, w, h, bytes.size, alpha, warn)
    }

    fun isPow2(n: Int) = n > 0 && (n and (n - 1)) == 0
}

/** Writes a PNG (8 bits a channel). RGB when every pixel is opaque, else RGBA. [argb] is 0xAARRGGBB, row by row. */
internal object PngWriter {
    fun encode(width: Int, height: Int, argb: IntArray): ByteArray {
        require(width in 1..16384 && height in 1..16384) { "bad picture size $width x $height" }
        require(argb.size == width * height) { "the pixels do not fit $width x $height" }
        val opaque = argb.all { (it ushr 24) == 255 }
        val channels = if (opaque) 3 else 4
        val raw = ByteArray(height * (1 + width * channels))
        var o = 0
        var p = 0
        for (y in 0 until height) {
            raw[o++] = 0 // filter: none
            for (x in 0 until width) {
                val c = argb[p++]
                raw[o++] = (c shr 16).toByte()
                raw[o++] = (c shr 8).toByte()
                raw[o++] = c.toByte()
                if (!opaque) raw[o++] = (c ushr 24).toByte()
            }
        }
        val deflater = Deflater(6)
        deflater.setInput(raw)
        deflater.finish()
        val z = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!deflater.finished()) z.write(buf, 0, deflater.deflate(buf))
        deflater.end()
        val out = java.io.ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A))
        val ihdr = ByteArray(13)
        putInt(ihdr, 0, width)
        putInt(ihdr, 4, height)
        ihdr[8] = 8
        ihdr[9] = if (opaque) 2 else 6
        chunk(out, "IHDR", ihdr)
        chunk(out, "IDAT", z.toByteArray())
        chunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun putInt(b: ByteArray, at: Int, v: Int) {
        b[at] = (v ushr 24).toByte(); b[at + 1] = (v ushr 16).toByte(); b[at + 2] = (v ushr 8).toByte(); b[at + 3] = v.toByte()
    }

    private fun chunk(out: java.io.ByteArrayOutputStream, type: String, data: ByteArray) {
        val len = ByteArray(4)
        putInt(len, 0, data.size)
        out.write(len)
        val t = type.toByteArray(Charsets.ISO_8859_1)
        out.write(t)
        out.write(data)
        val crc = CRC32()
        crc.update(t)
        crc.update(data)
        val c = ByteArray(4)
        putInt(c, 0, crc.value.toInt())
        out.write(c)
    }
}

internal object TextureMaker {
    const val MIN_SIDE = 4
    const val MAX_SIDE = 1024
    const val FOLDER = "textures/"

    /** `#RRGGBB` (or `RRGGBB`) as an opaque 0xAARRGGBB, or null. */
    fun parseColor(text: String): Int? {
        val t = text.trim().removePrefix("#")
        if (t.length != 6 || !t.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return 0xFF000000.toInt() or t.toInt(16)
    }

    fun hex(argb: Int): String = String.format(Locale.US, "#%06X", argb and 0xFFFFFF)

    fun flat(w: Int, h: Int, color: Int): IntArray = IntArray(w * h) { color or 0xFF000000.toInt() }

    /** From [a] to [b]: top to bottom when [vertical], else left to right. */
    fun gradient(w: Int, h: Int, a: Int, b: Int, vertical: Boolean): IntArray {
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val t = if (vertical) (if (h > 1) y / (h - 1f) else 0f) else (if (w > 1) x / (w - 1f) else 0f)
            out[y * w + x] = mix(a, b, t)
        }
        return out
    }

    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int): Int {
            val x = (a ushr shift) and 0xFF
            val y = (b ushr shift) and 0xFF
            return (x + (y - x) * t).roundToInt().coerceIn(0, 255)
        }
        return 0xFF000000.toInt() or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** `textures/<safe name>.png`, with _2, _3 ... added while the project already has the path. */
    fun freePath(name: String, existing: Set<String>): String {
        val stem = name.substringAfterLast('/').substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').take(40).ifEmpty { "texture" }
        var path = "$FOLDER$stem.png"
        var n = 2
        while (path in existing) { path = "$FOLDER${stem}_$n.png"; n++ }
        return path
    }

    private fun stemOf(name: String): String =
        name.substringAfterLast('/').substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').take(40).ifEmpty { "texture" }

    /** The path a picture picked from the phone gets: `textures/<safe name>.<its extension>`, with _2, _3 ... added while the project has it. */
    fun importPath(name: String, existing: Set<String>): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT).takeIf { it in TextureInspector.EXTENSIONS } ?: "png"
        val stem = stemOf(name)
        var path = "$FOLDER$stem.$ext"
        var n = 2
        while (path in existing) { path = "$FOLDER${stem}_$n.$ext"; n++ }
        return path
    }

    /** The path of a smaller copy: `textures/brick.png` made 512 pixels becomes `textures/brick_512.png` (a PNG, whatever the first was). */
    fun resizedPath(path: String, side: Int, existing: Set<String>): String {
        val folder = path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        val stem = path.substringAfterLast('/').substringBeforeLast('.')
        var out = "$folder${stem}_$side.png"
        var n = 2
        while (out in existing) { out = "$folder${stem}_${side}_$n.png"; n++ }
        return out
    }
}

internal object TextureResize {
    /** The size with the longest side at [longest], keeping the shape. It never makes a picture bigger. */
    fun fit(w: Int, h: Int, longest: Int): IntArray {
        val m = max(w, h)
        if (m <= longest) return intArrayOf(w, h)
        val f = longest.toFloat() / m
        return intArrayOf(max(1, (w * f).roundToInt()), max(1, (h * f).roundToInt()))
    }

    /** Box filter: every new pixel is the average of the source pixels it covers, weighted by alpha. */
    fun resize(src: IntArray, sw: Int, sh: Int, dw: Int, dh: Int): IntArray {
        require(src.size == sw * sh && dw >= 1 && dh >= 1) { "bad resize" }
        val out = IntArray(dw * dh)
        for (y in 0 until dh) {
            val y0 = (y.toLong() * sh / dh).toInt()
            val y1 = max(y0 + 1, ((y + 1).toLong() * sh / dh).toInt()).coerceAtMost(sh)
            for (x in 0 until dw) {
                val x0 = (x.toLong() * sw / dw).toInt()
                val x1 = max(x0 + 1, ((x + 1).toLong() * sw / dw).toInt()).coerceAtMost(sw)
                var a = 0L; var r = 0L; var g = 0L; var b = 0L
                var n = 0
                for (yy in y0 until y1) for (xx in x0 until x1) {
                    val c = src[yy * sw + xx]
                    val al = c ushr 24
                    a += al
                    r += ((c shr 16) and 0xFF) * al
                    g += ((c shr 8) and 0xFF) * al
                    b += (c and 0xFF) * al
                    n++
                }
                out[y * dw + x] = if (a == 0L) 0 else
                    (((a / n).toInt()) shl 24) or ((r / a).toInt() shl 16) or ((g / a).toInt() shl 8) or (b / a).toInt()
            }
        }
        return out
    }
}

/** The picture of the small paint tool. Pixels are 0xAARRGGBB. */
internal class PaintCanvas(val width: Int, val height: Int, initial: IntArray? = null) {
    val pixels: IntArray = initial?.copyOf() ?: IntArray(width * height) { 0xFFFFFFFF.toInt() }

    init { require(width in 1..256 && height in 1..256 && pixels.size == width * height) { "bad paint size" } }

    fun inside(x: Int, y: Int) = x in 0 until width && y in 0 until height

    /** A round dot. [radius] 0 is one pixel. */
    fun dot(cx: Int, cy: Int, radius: Int, color: Int) {
        val r = radius.coerceIn(0, 32)
        for (y in cy - r..cy + r) for (x in cx - r..cx + r) {
            if (!inside(x, y)) continue
            val dx = x - cx
            val dy = y - cy
            if (dx * dx + dy * dy <= r * r + r) pixels[y * width + x] = color
        }
    }

    /** A line of dots from one point to another, so a fast finger leaves no gaps. */
    fun line(x0: Int, y0: Int, x1: Int, y1: Int, radius: Int, color: Int) {
        val steps = max(abs(x1 - x0), abs(y1 - y0))
        if (steps == 0) { dot(x0, y0, radius, color); return }
        for (i in 0..steps) dot(x0 + (x1 - x0) * i / steps, y0 + (y1 - y0) * i / steps, radius, color)
    }

    /** Flood fill of the area that has the colour of the pixel at (x, y), across the four neighbours. */
    fun fill(x: Int, y: Int, color: Int) {
        if (!inside(x, y)) return
        val target = pixels[y * width + x]
        if (target == color) return
        val stack = IntArray(width * height)
        var top = 0
        stack[top++] = y * width + x
        while (top > 0) {
            val p = stack[--top]
            if (pixels[p] != target) continue
            pixels[p] = color
            val px = p % width
            val py = p / width
            if (px > 0 && pixels[p - 1] == target) stack[top++] = p - 1
            if (px < width - 1 && pixels[p + 1] == target) stack[top++] = p + 1
            if (py > 0 && pixels[p - width] == target) stack[top++] = p - width
            if (py < height - 1 && pixels[p + width] == target) stack[top++] = p + width
        }
    }

    /** The picture repeated [times] x [times], to see the seams. */
    fun tiled(times: Int): IntArray {
        val t = times.coerceIn(1, 8)
        val out = IntArray(width * t * height * t)
        for (y in 0 until height * t) for (x in 0 until width * t) out[y * width * t + x] = pixels[(y % height) * width + (x % width)]
        return out
    }
}

/**
 * A lit sphere for the preview of the Textures screen. It follows the maths of the game's fragment shader (Scene3dShaders.kt):
 * colour times picture, ambient plus the light times N.L, a Blinn-Phong highlight (specular * pow(N.H, shininess)), then emission added.
 * It is a drawing, not the real renderer: the light and the ambient are fixed here, and the sphere is seen from the front.
 */
internal object FloorPreview {
    /** A ground plane seen in perspective with the picture on it: [repeat] pictures across the near edge. 0xAARRGGBB. */
    fun render(w: Int, h: Int, tex: IntArray?, tw: Int, th: Int, color: Int, emissive: Int, repeat: Int): IntArray {
        val out = IntArray(w * h) { 0xFF4A4E55.toInt() }
        val horizon = h / 6
        for (py in horizon + 1 until h) {
            val near = (py - horizon).toFloat() / (h - horizon) // 1 at the bottom, 0 at the horizon
            val z = 1f / near
            if (z > 7f) continue
            val light = 0.6f + 0.4f * near
            for (px in 0 until w) {
                val x = (px - w / 2f) / w * z
                if (x < -2f || x > 2f) continue
                var t = 0xFFB0B0B0.toInt()
                if (tex != null && tw > 0 && th > 0) {
                    val u = (x + 2f) * repeat
                    val v = z * repeat
                    val tx = ((u - kotlin.math.floor(u)) * tw).toInt().coerceIn(0, tw - 1)
                    val ty = ((v - kotlin.math.floor(v)) * th).toInt().coerceIn(0, th - 1)
                    t = tex[ty * tw + tx]
                }
                var rgb = 0xFF000000.toInt()
                for (shift in intArrayOf(16, 8, 0)) {
                    val c = ((t shr shift) and 0xFF) * ((color shr shift) and 0xFF) / 255f * light + ((emissive shr shift) and 0xFF)
                    rgb = rgb or (c.toInt().coerceIn(0, 255) shl shift)
                }
                out[py * w + px] = rgb
            }
        }
        return out
    }
}

internal object SpherePreview {
    /** The same defaults the renderer uses when a material has none (Scene3dRenderer.kt). */
    const val DEFAULT_SPECULAR = 0.2f
    const val DEFAULT_SHININESS = 32f

    private val L = norm(floatArrayOf(-0.45f, 0.65f, 0.62f))
    private val H = norm(floatArrayOf(L[0], L[1], L[2] + 1f))
    private const val AMBIENT = 0.35f

    private fun norm(v: FloatArray): FloatArray {
        val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        return floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
    }

    /**
     * [tex] is the picture (0xAARRGGBB, [tw] x [th]) or null for none. [color] is the colour multiplier, [emissive] is added after lighting.
     * Returns size x size pixels, 0xAARRGGBB, transparent outside the sphere.
     */
    fun render(size: Int, tex: IntArray?, tw: Int, th: Int, color: Int, emissive: Int, specular: Float, shininess: Float, tiles: Float = 1f): IntArray {
        val out = IntArray(size * size)
        val cr = ((color shr 16) and 0xFF) / 255f
        val cg = ((color shr 8) and 0xFF) / 255f
        val cb = (color and 0xFF) / 255f
        val er = ((emissive shr 16) and 0xFF) / 255f
        val eg = ((emissive shr 8) and 0xFF) / 255f
        val eb = (emissive and 0xFF) / 255f
        val shin = shininess.coerceIn(1f, 512f)
        for (py in 0 until size) for (px in 0 until size) {
            val x = (px + 0.5f) / size * 2f - 1f
            val y = 1f - (py + 0.5f) / size * 2f
            val r2 = x * x + y * y
            if (r2 >= 1f) continue
            val z = sqrt(1f - r2)
            val cover = ((1f - sqrt(r2)) * size * 0.5f).coerceIn(0f, 1f)
            var br = cr
            var bg = cg
            var bb = cb
            if (tex != null && tw > 0 && th > 0) {
                val u = (0.5f + atan2(x, z) / (2f * PI.toFloat())) * tiles
                val v = (0.5f - asin(y.coerceIn(-1f, 1f)) / PI.toFloat()) * tiles
                val tx = ((u - kotlin.math.floor(u)) * tw).toInt().coerceIn(0, tw - 1)
                val ty = ((v - kotlin.math.floor(v)) * th).toInt().coerceIn(0, th - 1)
                val t = tex[ty * tw + tx]
                br *= ((t shr 16) and 0xFF) / 255f
                bg *= ((t shr 8) and 0xFF) / 255f
                bb *= (t and 0xFF) / 255f
            }
            val nl = max(x * L[0] + y * L[1] + z * L[2], 0f)
            val lit = AMBIENT + nl
            val spec = if (nl > 0f) max(x * H[0] + y * H[1] + z * H[2], 0f).pow(shin) * specular else 0f
            val rr = (br * lit + spec + er).coerceIn(0f, 1f)
            val gg = (bg * lit + spec + eg).coerceIn(0f, 1f)
            val bl = (bb * lit + spec + eb).coerceIn(0f, 1f)
            out[py * size + px] = ((cover * 255f).roundToInt() shl 24) or ((rr * 255f).roundToInt() shl 16) or ((gg * 255f).roundToInt() shl 8) or (bl * 255f).roundToInt()
        }
        return out
    }

    /** Smoothness 0..1 on the Textures screen is the shininess 1..512 on a square scale; the screen also shows the real number. */
    fun shininessOf(smoothness: Float): Float = 1f + smoothness.coerceIn(0f, 1f).let { it * it } * 511f

    fun smoothnessOf(shininess: Float): Float = sqrt(((shininess.coerceIn(1f, 512f) - 1f) / 511f))
}
