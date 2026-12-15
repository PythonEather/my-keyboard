package com.expressive.keyboard

/*
 * 12.2.0 beta 31, PocketLight terrain: a height map picture becomes a terrain file.
 *
 * A height map is a grey picture: black is the lowest ground, white is the highest. [GrayPicture] holds one as plain numbers 0..1, so
 * this part needs no Android class and is unit-tested on a plain JVM. [HeightMapDecoder] makes a GrayPicture from a .png, .jpg or
 * .webp file on the phone. The top of the picture becomes the -z edge of the terrain and the left of the picture the -x edge.
 */
class GrayPicture(val width: Int, val height: Int, val values: FloatArray) {
    init { require(width > 0 && height > 0 && values.size == width * height) { "a picture of $width x $height needs ${width.toLong() * height} values" } }

    /** The picture at (u, v), both 0..1, blended between the four pixels around it. */
    fun sample(u: Float, v: Float): Float {
        val fx = (u.coerceIn(0f, 1f)) * (width - 1)
        val fy = (v.coerceIn(0f, 1f)) * (height - 1)
        val x0 = Math.min(fx.toInt(), Math.max(width - 2, 0))
        val y0 = Math.min(fy.toInt(), Math.max(height - 2, 0))
        val x1 = Math.min(x0 + 1, width - 1)
        val y1 = Math.min(y0 + 1, height - 1)
        val tx = fx - x0
        val ty = fy - y0
        val a = values[y0 * width + x0]; val b = values[y0 * width + x1]
        val c = values[y1 * width + x0]; val e = values[y1 * width + x1]
        val top = a + (b - a) * tx
        val bottom = c + (e - c) * tx
        return top + (bottom - top) * ty
    }
}

object TerrainImport {
    /** The most smoothing passes. A picture has 256 grey levels, so a tall terrain made from it shows steps; smoothing rounds them. */
    const val MAX_SMOOTH = 8

    /**
     * A terrain from a height map. The terrain is [sizeX] by [sizeZ] metres with [res] points on each side (2..[Terrain.MAX_RES]); black
     * is at [low] metres and white at [high] metres ([invert] swaps them). [smooth] passes of a light blur follow (0 keeps the picture as
     * it is). [stretch] makes a picture on the terrain cover all of it.
     */
    fun fromPicture(
        p: GrayPicture, name: String, sizeX: Float, sizeZ: Float, res: Int,
        low: Float, high: Float, invert: Boolean, smooth: Int, stretch: Boolean
    ): Terrain.Data {
        val n = res.coerceIn(Terrain.MIN_RES, Terrain.MAX_RES)
        val h = FloatArray(n * n)
        for (iz in 0 until n) for (ix in 0 until n) {
            var g = p.sample(ix / (n - 1f), iz / (n - 1f))
            if (invert) g = 1f - g
            h[iz * n + ix] = (low + (high - low) * g).coerceIn(-Terrain.LIMIT_H, Terrain.LIMIT_H)
        }
        val d = Terrain.Data(name.take(60).ifBlank { "Terrain" }, sizeX.coerceIn(1f, Terrain.MAX_SIZE), sizeZ.coerceIn(1f, Terrain.MAX_SIZE), n, n, h)
        d.uvStretch = stretch
        repeat(smooth.coerceIn(0, MAX_SMOOTH)) { blur(d) }
        return d
    }

    /** One light blur: every point moves a quarter of the way to the mean of its four neighbours (read as they were before the pass). */
    private fun blur(d: Terrain.Data) {
        val before = d.heights.copyOf()
        for (iz in 0 until d.resZ) for (ix in 0 until d.resX) {
            fun at(x: Int, z: Int) = before[z.coerceIn(0, d.resZ - 1) * d.resX + x.coerceIn(0, d.resX - 1)]
            val avg = (at(ix - 1, iz) + at(ix + 1, iz) + at(ix, iz - 1) + at(ix, iz + 1)) / 4f
            val i = iz * d.resX + ix
            d.heights[i] = before[i] + (avg - before[i]) * 0.5f
        }
    }

    /** A small picture of a terrain in text, for an AI that cannot see it: [cols] by [cols] digits, 0 is the lowest ground and 9 the highest. */
    fun sketch(d: Terrain.Data, cols: Int = 16): String {
        val lo = d.minH()
        val span = d.maxH() - lo
        val sb = StringBuilder()
        for (r in 0 until cols) {
            for (c in 0 until cols) {
                val x = (c / (cols - 1f) - 0.5f) * d.sizeX
                val z = (r / (cols - 1f) - 0.5f) * d.sizeZ
                val t = if (span <= 1e-6f) 0f else (Terrain.heightAt(d, x, z) - lo) / span
                sb.append(Math.min(9, (t * 10f).toInt()).coerceAtLeast(0))
            }
            if (r < cols - 1) sb.append('\n')
        }
        return sb.toString()
    }
}
