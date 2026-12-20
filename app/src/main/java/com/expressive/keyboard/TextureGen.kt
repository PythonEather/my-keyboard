package com.expressive.keyboard

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * PocketLight, Texture generator (the pure part): draws a whole set of pictures for one material from a preset and a seed.
 *
 *  - [TexNoise] is value noise and cellular (Worley) noise that repeat over the picture, so the edges of a picture meet and a tiled
 *    surface shows no seam. Every number comes from a hash of the cell and the seed, so one seed always gives the same picture.
 *  - [TextureGen] has the presets (camo, panel_seam, concrete, metal_wear, brick, wood, foliage_alpha, terrain_mask). A preset fills a
 *    [TexMaps]: colour, height, roughness, metal, occlusion and a glow mask. The normal map is worked out from the height.
 *
 * No Android classes here, so it is unit-tested on a plain JVM. The tools that use it are in McpTextureGen.kt.
 */

/** Value and cellular noise that repeat over the unit square. u and v are 0 up to (not including) 1. */
internal object TexNoise {
    fun wrap(i: Int, n: Int): Int {
        val r = i % n
        return if (r < 0) r + n else r
    }

    fun frac(f: Float): Float = f - floor(f)

    fun smooth(t: Float): Float = t * t * (3f - 2f * t)

    /** A lattice point to a number from 0 up to 1. The Int arithmetic wraps to 32 bits. */
    fun hash(ix: Int, iy: Int, seed: Int): Float {
        var h = ix * 374761393 + iy * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777216f
    }

    /** Value noise with [cx] x [cy] cells across the picture; the last cell joins the first, so it tiles. */
    fun value(u: Float, v: Float, cx: Int, cy: Int, seed: Int): Float {
        val x = u * cx
        val y = v * cy
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val sx = smooth(x - x0)
        val sy = smooth(y - y0)
        val xa = wrap(x0, cx)
        val xb = wrap(x0 + 1, cx)
        val ya = wrap(y0, cy)
        val yb = wrap(y0 + 1, cy)
        val a = hash(xa, ya, seed)
        val b = hash(xb, ya, seed)
        val c = hash(xa, yb, seed)
        val d = hash(xb, yb, seed)
        return a + (b - a) * sx + (c - a) * sy + (a - b - c + d) * sx * sy
    }

    /** Several layers of [value], each with twice the cells and half the weight. The answer is about 0 to 1. */
    fun fbm(u: Float, v: Float, cx: Int, cy: Int, octaves: Int, seed: Int): Float {
        var sum = 0f
        var amp = 0.5f
        var norm = 0f
        var fx = cx
        var fy = cy
        for (i in 0 until octaves) {
            sum += amp * value(u, v, fx, fy, seed + i * 31)
            norm += amp
            amp *= 0.5f
            fx *= 2
            fy *= 2
        }
        return sum / norm
    }

    /**
     * Cellular noise with [cx] x [cy] cells that tile. One point lives in every cell. [out] (5 numbers) gets: the distance to the
     * nearest point, the distance to the second nearest (both in cells), a number from 0 to 1 that belongs to the nearest cell, and
     * the vector from the nearest point to the pixel (x, then y, in cells).
     */
    fun worley(u: Float, v: Float, cx: Int, cy: Int, seed: Int, out: FloatArray) {
        val x = u * cx
        val y = v * cy
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        var f1 = 9f
        var f2 = 9f
        var id = 0f
        var vx = 0f
        var vy = 0f
        for (j in -1..1) {
            for (i in -1..1) {
                val gx = x0 + i
                val gy = y0 + j
                val wx = wrap(gx, cx)
                val wy = wrap(gy, cy)
                val px = gx + hash(wx, wy, seed + 11)
                val py = gy + hash(wx, wy, seed + 29)
                val dx = x - px
                val dy = y - py
                val d = sqrt(dx * dx + dy * dy)
                if (d < f1) {
                    f2 = f1
                    f1 = d
                    id = hash(wx, wy, seed + 53)
                    vx = dx
                    vy = dy
                } else if (d < f2) {
                    f2 = d
                }
            }
        }
        out[0] = f1
        out[1] = f2
        out[2] = id
        out[3] = vx
        out[4] = vy
    }
}

/** The maps of one material, one number or colour for every pixel. Colours are 0xAARRGGBB. */
internal class TexMaps(val w: Int, val h: Int) {
    val albedo = IntArray(w * h) { 0xFF000000.toInt() }
    val height = FloatArray(w * h) { 0.5f }
    val rough = FloatArray(w * h) { 0.7f }
    val metal = FloatArray(w * h)
    val ao = FloatArray(w * h) { 1f }

    /** Where the surface may glow (0 none, 1 full). Only some presets fill it. */
    val glow = FloatArray(w * h)
}

internal class TexParams(
    val preset: String,
    val w: Int,
    val h: Int,
    val seed: Int,
    val palette: IntArray,
    val scale: Int,
    val tileX: Int,
    val tileY: Int
)

internal object TextureGen {
    const val MIN_SIDE = 16
    const val MAX_SIDE = 1024

    val PRESETS = listOf("camo", "panel_seam", "concrete", "metal_wear", "brick", "wood", "foliage_alpha", "terrain_mask")

    /** The presets that have a glow mask (seams, mortar, cracks, rust). */
    val GLOW_PRESETS = setOf("panel_seam", "brick", "concrete", "metal_wear")

    /** Rule of thumb for a Redmi 9C, not a measurement: a set of pictures bigger than this as plain RGBA with mipmaps gets a warning. */
    const val SET_WARN_BYTES = 8L * 1024 * 1024

    fun defaultPalette(preset: String): IntArray = when (preset) {
        "camo" -> intArrayOf(0xFF4B5320.toInt(), 0xFF6B5B3A.toInt(), 0xFF2F3A24.toInt(), 0xFF8A8F5A.toInt())
        "panel_seam" -> intArrayOf(0xFF8A9096.toInt(), 0xFF1E2125.toInt())
        "concrete" -> intArrayOf(0xFF9A9A94.toInt(), 0xFF6F6F6A.toInt())
        "metal_wear" -> intArrayOf(0xFF7A7F85.toInt(), 0xFF8B4A2B.toInt())
        "brick" -> intArrayOf(0xFF9C4A32.toInt(), 0xFFA8A49A.toInt())
        "wood" -> intArrayOf(0xFF9A6A38.toInt(), 0xFF5E3A1A.toInt())
        "foliage_alpha" -> intArrayOf(0xFF2F6B2A.toInt(), 0xFF6FA83A.toInt())
        else -> intArrayOf(0xFFFFFFFF.toInt())
    }

    fun defaultScale(preset: String): Int = when (preset) {
        "concrete" -> 6
        "terrain_mask" -> 3
        else -> 4
    }

    /** 16 to 1024, the nearest power of two (a size in between goes to the nearer one, a tie goes up). */
    fun roundPow2(n: Int): Int {
        var p = MIN_SIDE
        while (p < n && p < MAX_SIDE) p *= 2
        val lo = p / 2
        return if (p > MIN_SIDE && n - lo < p - n) lo else p
    }

    /** Plain RGBA with mipmaps, the number the answers give for a cheap phone. */
    fun memWithMips(w: Int, h: Int): Long = w.toLong() * h * 4L * 4L / 3L

    fun shade(c: Int, f: Float): Int {
        val r = (((c shr 16) and 0xFF) * f).roundToInt().coerceIn(0, 255)
        val g = (((c shr 8) and 0xFF) * f).roundToInt().coerceIn(0, 255)
        val b = ((c and 0xFF) * f).roundToInt().coerceIn(0, 255)
        return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
    }

    private fun mix(a: Int, b: Int, t: Float): Int = TextureMaker.mix(a, b, t.coerceIn(0f, 1f))

    private fun to255(f: Float): Int = (f.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    private fun argb(r: Int, g: Int, b: Int): Int = 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b

    private fun uOf(x: Int, size: Int, tiles: Int): Float = TexNoise.frac(x.toFloat() * tiles / size)

    private fun cellsY(p: TexParams, m: TexMaps): Int = max(1, (p.scale.toFloat() * m.h / m.w).roundToInt())

    fun generate(p: TexParams): TexMaps {
        val m = TexMaps(p.w, p.h)
        when (p.preset) {
            "camo" -> camo(m, p)
            "panel_seam" -> panelSeam(m, p)
            "concrete" -> concrete(m, p)
            "metal_wear" -> metalWear(m, p)
            "brick" -> brick(m, p)
            "wood" -> wood(m, p)
            "foliage_alpha" -> foliage(m, p)
            "terrain_mask" -> terrainMask(m, p)
            else -> throw IllegalArgumentException("no preset \"${p.preset}\"")
        }
        return m
    }

    // ------------------------------------------------------------------------------------------------ presets

    private fun camo(m: TexMaps, p: TexParams) {
        val n = p.palette.size
        val cx = p.scale
        val cy = cellsY(p, m)
        for (y in 0 until m.h) {
            for (x in 0 until m.w) {
                val u = uOf(x, m.w, p.tileX)
                val v = uOf(y, m.h, p.tileY)
                val f = TexNoise.fbm(u, v, cx, cy, 4, p.seed)
                val t = ((f - 0.25f) / 0.5f).coerceIn(0f, 0.9999f)
                val i = y * m.w + x
                m.albedo[i] = p.palette[(t * n).toInt()]
                m.height[i] = f * 0.2f
                m.rough[i] = 0.85f
            }
        }
    }

    private fun panelSeam(m: TexMaps, p: TexParams) {
        val cols = p.scale
        val rows = cellsY(p, m)
        val seam = 0.035f
        for (y in 0 until m.h) {
            for (x in 0 until m.w) {
                val u = uOf(x, m.w, p.tileX)
                val v = uOf(y, m.h, p.tileY)
                val gu = u * cols
                val gv = v * rows
                val pc = floor(gu).toInt()
                val pr = floor(gv).toInt()
                val fu = gu - pc
                val fv = gv - pr
                val d = min(min(fu, 1f - fu), min(fv, 1f - fv))
                val id = TexNoise.hash(TexNoise.wrap(pc, cols), TexNoise.wrap(pr, rows), p.seed)
                val grain = TexNoise.fbm(u, v, cols * 8, rows * 8, 2, p.seed + 5)
                val rx = if (fu < 0.5f) fu - 0.11f else fu - 0.89f
                val ry = if (fv < 0.5f) fv - 0.11f else fv - 0.89f
                val rivet = sqrt(rx * rx + ry * ry) < 0.035f
                val i = y * m.w + x
                if (d < seam) {
                    m.albedo[i] = shade(p.palette[1], 0.8f + 0.4f * grain)
                    m.height[i] = 0f
                    m.ao[i] = 0.35f
                    m.rough[i] = 0.8f
                    m.metal[i] = 0.2f
                    m.glow[i] = 1f
                } else {
                    val edge = ((d - seam) / 0.06f).coerceIn(0f, 1f)
                    var tone = 0.9f + 0.2f * id + 0.1f * (grain - 0.5f)
                    var hgt = 0.7f + 0.05f * grain
                    if (rivet) {
                        tone *= 1.25f
                        hgt = 1f
                    }
                    m.albedo[i] = shade(p.palette[0], tone)
                    m.height[i] = hgt
                    m.ao[i] = 0.5f + 0.5f * edge
                    m.rough[i] = 0.4f + 0.25f * grain
                    m.metal[i] = 0.9f
                }
            }
        }
    }

    private fun concrete(m: TexMaps, p: TexParams) {
        val cx = p.scale
        val cy = cellsY(p, m)
        val w5 = FloatArray(5)
        for (y in 0 until m.h) {
            for (x in 0 until m.w) {
                val u = uOf(x, m.w, p.tileX)
                val v = uOf(y, m.h, p.tileY)
                val blotch = TexNoise.fbm(u, v, cx, cy, 4, p.seed)
                val speck = TexNoise.value(u, v, cx * 16, cy * 16, p.seed + 3)
                TexNoise.worley(u, v, cx * 3, cy * 3, p.seed + 9, w5)
                val pit = w5[0] < 0.16f && w5[2] > 0.55f
                TexNoise.worley(u, v, cx, cy, p.seed + 17, w5)
                val crack = (w5[1] - w5[0]) < 0.03f
                var tone = 0.9f + 0.2f * speck
                var hgt = 0.6f + 0.25f * blotch + 0.1f * speck
                var occ = 1f
                if (pit) {
                    tone *= 0.55f
                    hgt -= 0.25f
                    occ = 0.5f
                }
                if (crack) {
                    tone *= 0.6f
                    hgt -= 0.2f
                    occ = min(occ, 0.6f)
                }
                val i = y * m.w + x
                m.albedo[i] = shade(mix(p.palette[0], p.palette[1], blotch), tone)
                m.height[i] = hgt.coerceIn(0f, 1f)
                m.ao[i] = occ
                m.rough[i] = 0.85f + 0.1f * speck
                m.glow[i] = if (crack) 1f else 0f
            }
        }
    }

    private fun metalWear(m: TexMaps, p: TexParams) {
        val cx = p.scale
        val cy = cellsY(p, m)
        for (y in 0 until m.h) {
            for (x in 0 until m.w) {
                val u = uOf(x, m.w, p.tileX)
                val v = uOf(y, m.h, p.tileY)
                // many cells down and few across: the noise changes fast from row to row and slowly along a row, so it makes streaks
                val streak = TexNoise.value(u, v, 4, 96, p.seed)
                val scratch = TexNoise.value(u, v, 128, 6, p.seed + 3)
                val patch = TexNoise.fbm(u, v, cx, cy, 5, p.seed + 7)
                val rust = ((patch - 0.55f) / 0.1f).coerceIn(0f, 1f)
                var tone = 0.85f + 0.3f * streak
                if (scratch > 0.93f) tone *= 1.35f
                val bare = shade(p.palette[0], tone)
                val i = y * m.w + x
                m.albedo[i] = mix(bare, shade(p.palette[1], 0.8f + 0.4f * patch), rust * 0.9f)
                m.height[i] = (0.5f + 0.1f * streak - 0.15f * rust).coerceIn(0f, 1f)
                m.rough[i] = 0.35f + 0.5f * rust
                m.metal[i] = 0.95f - 0.9f * rust
                m.ao[i] = 1f - 0.3f * rust
                m.glow[i] = rust
            }
        }
    }

    private fun brick(m: TexMaps, p: TexParams) {
        val per = p.scale
        // a brick is twice as wide as it is tall; the row count is even so the rows keep alternating where the picture joins itself
        val rows = max(2, ((p.scale * 2f * m.h / m.w).roundToInt() / 2) * 2)
        val mortarU = 0.035f
        val mortarV = 0.07f
        for (y in 0 until m.h) {
            for (x in 0 until m.w) {
                val u = uOf(x, m.w, p.tileX)
                val v = uOf(y, m.h, p.tileY)
                val gv = v * rows
                val row = min(rows - 1, floor(gv).toInt())
                val fv = gv - row
                val shift = if (row % 2 == 1) 0.5f else 0f
                val gu = u * per + shift
                val col = floor(gu).toInt()
                val fu = gu - col
                val id = TexNoise.hash(TexNoise.wrap(col, per), row, p.seed)
                val grain = TexNoise.fbm(u, v, per * 6, rows * 6, 3, p.seed + 7)
                val i = y * m.w + x
                val inMortar = fu < mortarU || fu > 1f - mortarU || fv < mortarV || fv > 1f - mortarV
                if (inMortar) {
                    m.albedo[i] = shade(p.palette[1], 0.85f + 0.3f * grain)
                    m.height[i] = 0.15f + 0.1f * grain
                    m.ao[i] = 0.55f
                    m.rough[i] = 0.95f
                    m.glow[i] = 1f
                } else {
                    val e = min(min(fu - mortarU, 1f - mortarU - fu), min(fv - mortarV, 1f - mortarV - fv))
                    val edge = (e / 0.05f).coerceIn(0f, 1f)
                    m.albedo[i] = shade(p.palette[0], 0.8f + 0.3f * id + 0.25f * (grain - 0.5f))
                    m.height[i] = 0.6f + 0.3f * edge + 0.1f * grain
                    m.ao[i] = 0.75f + 0.25f * edge
                    m.rough[i] = 0.8f + 0.15f * grain
                }
            }
        }
    }

    private fun wood(m: TexMaps, p: TexParams) {
        val planks = p.scale
        val twoPi = 2f * PI.toFloat()
        for (y in 0 until m.h) {
            for (x in 0 until m.w) {
                val u = uOf(x, m.w, p.tileX)
                val v = uOf(y, m.h, p.tileY)
                val gu = u * planks
                val pc = floor(gu).toInt()
                val fu = gu - pc
                val id = TexNoise.hash(TexNoise.wrap(pc, planks), 3, p.seed)
                // every plank starts at another height, so the grain of two planks does not line up
                val vv = TexNoise.frac(v + id)
                val warp = TexNoise.fbm(u, vv, planks * 2, 3, 3, p.seed + 2)
                val grain = 0.5f + 0.5f * sin((fu * 9f + warp * 3f) * twoPi)
                val i = y * m.w + x
                if (min(fu, 1f - fu) < 0.02f) {
                    m.albedo[i] = shade(p.palette[1], 0.3f)
                    m.height[i] = 0f
                    m.ao[i] = 0.35f
                    m.rough[i] = 0.9f
                } else {
                    val base = mix(p.palette[1], p.palette[0], 0.2f + 0.6f * grain)
                    m.albedo[i] = shade(base, 0.88f + 0.24f * id)
                    m.height[i] = 0.6f + 0.1f * grain
                    m.rough[i] = 0.55f + 0.2f * (1f - grain)
                }
            }
        }
    }

    private fun foliage(m: TexMaps, p: TexParams) {
        val cx = p.scale
        val cy = cellsY(p, m)
        val w5 = FloatArray(5)
        val ra = 0.42f
        val rb = 0.2f
        for (y in 0 until m.h) {
            for (x in 0 until m.w) {
                val u = uOf(x, m.w, p.tileX)
                val v = uOf(y, m.h, p.tileY)
                TexNoise.worley(u, v, cx, cy, p.seed, w5)
                val ang = w5[2] * 2f * PI.toFloat()
                val ca = cos(ang)
                val sa = sin(ang)
                val lx = w5[3] * ca + w5[4] * sa
                val ly = -w5[3] * sa + w5[4] * ca
                val t = abs(lx) / ra
                val half = rb * (1f - t * t)
                val cover = if (t >= 1f) 0f else ((half - abs(ly)) / 0.02f + 0.5f).coerceIn(0f, 1f)
                val i = y * m.w + x
                if (cover <= 0f) {
                    // see-through; the colour under the alpha is kept dark green so a filtered edge shows no pale halo
                    m.albedo[i] = shade(p.palette[0], 0.5f) and 0x00FFFFFF
                    m.height[i] = 0f
                    m.ao[i] = 1f
                } else {
                    val inner = ((half - abs(ly)) / max(half, 0.001f)).coerceIn(0f, 1f)
                    var c = mix(p.palette[0], p.palette[1], w5[2])
                    c = shade(c, 0.75f + 0.35f * inner)
                    val vein = abs(ly) < 0.012f
                    if (vein) c = shade(c, 1.25f)
                    val a = (cover * 255f + 0.5f).toInt().coerceIn(0, 255)
                    m.albedo[i] = (a shl 24) or (c and 0x00FFFFFF)
                    m.height[i] = 0.4f + 0.3f * inner + (if (vein) 0.15f else 0f)
                    m.ao[i] = 0.6f + 0.4f * inner
                    m.rough[i] = 0.6f
                }
            }
        }
    }

    private fun terrainMask(m: TexMaps, p: TexParams) {
        val cx = p.scale
        val cy = cellsY(p, m)
        for (y in 0 until m.h) {
            for (x in 0 until m.w) {
                val u = uOf(x, m.w, p.tileX)
                val v = uOf(y, m.h, p.tileY)
                val a = TexNoise.fbm(u, v, cx, cy, 5, p.seed)
                val b = TexNoise.fbm(u, v, cx, cy, 5, p.seed + 101)
                val c = TexNoise.fbm(u, v, cx, cy, 5, p.seed + 202)
                // cubed, so one layer wins most places and the layers still blend at the edges
                val r = a * a * a
                val g = b * b * b
                val bl = c * c * c
                val s = r + g + bl + 0.0001f
                m.albedo[y * m.w + x] = argb(to255(r / s), to255(g / s), to255(bl / s))
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ outputs

    /**
     * A tangent-space normal map from the height, OpenGL style (green up), with the edges wrapping round so a tiled picture has no seam.
     * [strength] 1 is a mild bump; the number is scaled with the size of the picture so the same preset looks the same at 128 and 1024.
     */
    fun normalMap(height: FloatArray, w: Int, h: Int, strength: Float): IntArray {
        val out = IntArray(w * h)
        val k = strength * 8f * (w + h) / 512f
        for (y in 0 until h) {
            val yu = TexNoise.wrap(y - 1, h)
            val yd = TexNoise.wrap(y + 1, h)
            for (x in 0 until w) {
                val xl = TexNoise.wrap(x - 1, w)
                val xr = TexNoise.wrap(x + 1, w)
                val tl = height[yu * w + xl]
                val tc = height[yu * w + x]
                val tr = height[yu * w + xr]
                val ml = height[y * w + xl]
                val mr = height[y * w + xr]
                val bl = height[yd * w + xl]
                val bc = height[yd * w + x]
                val br = height[yd * w + xr]
                val dx = (tr + 2f * mr + br) - (tl + 2f * ml + bl)
                val dy = (bl + 2f * bc + br) - (tl + 2f * tc + tr)
                var nx = -dx / 8f * k
                var ny = dy / 8f * k
                var nz = 1f
                val len = sqrt(nx * nx + ny * ny + nz * nz)
                nx /= len
                ny /= len
                nz /= len
                out[y * w + x] = argb(to255(nx * 0.5f + 0.5f), to255(ny * 0.5f + 0.5f), to255(nz * 0.5f + 0.5f))
            }
        }
        return out
    }

    /** One map as a grey picture; [invert] turns roughness into gloss. */
    fun gray(v: FloatArray, invert: Boolean): IntArray = IntArray(v.size) { i ->
        val g = to255(if (invert) 1f - v[i] else v[i])
        argb(g, g, g)
    }

    /** Three maps in the red, green and blue channels of one picture. */
    fun pack(r: FloatArray, g: FloatArray, b: FloatArray): IntArray = IntArray(r.size) { i -> argb(to255(r[i]), to255(g[i]), to255(b[i])) }

    /** The glow mask times a colour: black where nothing glows. */
    fun glowPicture(mask: FloatArray, color: Int): IntArray = IntArray(mask.size) { i -> shade(color, mask[i].coerceIn(0f, 1f)) }

    /**
     * The picture [tiles] x [tiles] times, in a square of about [size] pixels, to check that it repeats well. Where it is see-through it
     * is drawn over a grey chequer.
     */
    fun tiledPreview(px: IntArray, w: Int, h: Int, tiles: Int, size: Int): IntArray {
        val cell = max(1, size / tiles)
        val small = if (w == cell && h == cell) px else TextureResize.resize(px, w, h, cell, cell)
        val total = cell * tiles
        val out = IntArray(total * total)
        for (y in 0 until total) {
            for (x in 0 until total) {
                val c = small[(y % cell) * cell + (x % cell)]
                val a = c ushr 24
                out[y * total + x] = if (a == 255) c else over(c, a, ((x / 8) + (y / 8)) % 2 == 0)
            }
        }
        return out
    }

    private fun over(c: Int, a: Int, light: Boolean): Int {
        val bg = if (light) 0x90 else 0x60
        val r = (((c shr 16) and 0xFF) * a + bg * (255 - a)) / 255
        val g = (((c shr 8) and 0xFF) * a + bg * (255 - a)) / 255
        val b = ((c and 0xFF) * a + bg * (255 - a)) / 255
        return argb(r, g, b)
    }
}
