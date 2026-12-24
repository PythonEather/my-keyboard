package com.expressive.keyboard

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * 12.2.0 beta 117: the pictures of the 3D particles, made in code. One 512 x 512 RGBA picture holds every shape and every sheet, so the
 * renderer binds one texture for all particles and draws them in one go.
 *
 * Layout (cells of 64 x 64, 8 x 8 cells):
 *  - top left 4 x 4 cells: the `smoke` sheet (16 pictures, a puff that grows and thins out)
 *  - top right 4 x 4: the `fire` sheet (a flame that shrinks while it rises)
 *  - bottom left 4 x 4: the `blast` sheet (a fireball that grows, then turns into a ring and fades)
 *  - bottom right 4 x 4: the shapes, the cell number is the number of the [ParticleShape] (soft, disc, square, spark)
 *
 * The sheets are grey values with an alpha: the emitter's colour tints them. Every picture is see-through at the edge of its cell, so the
 * smooth scaling of the graphics chip never mixes a picture with its neighbour. Row 0 of the data is the top of the picture.
 *
 * Plain Kotlin with no Android classes, so it runs in the unit tests. [warm] makes the picture on another thread as soon as an emitter exists.
 */
internal object ParticleAtlas {
    const val SIZE = 512
    const val CELL = 64
    /** A sheet is GRID x GRID pictures. */
    const val GRID = 4

    @Volatile private var made: ByteArray? = null
    private var building = false

    /** Starts making the picture on another thread, once. */
    @Synchronized fun warm() {
        if (made != null || building) return
        building = true
        Thread({
            try {
                val p = render()
                synchronized(this@ParticleAtlas) { if (made == null) made = p }
            } catch (_: Throwable) {
                // pixels() makes it again where it is needed
            } finally {
                synchronized(this@ParticleAtlas) { building = false }
            }
        }, "particle-atlas").apply { isDaemon = true; start() }
    }

    /** The finished picture: SIZE x SIZE RGBA, 8 bits. Made here when the other thread has not finished (or never started). */
    fun pixels(): ByteArray {
        made?.let { return it }
        val p = render()
        synchronized(this) { if (made == null) made = p }
        return made ?: p
    }

    /** The column and the row (in cells) of a picture: a particle with a [sheet] number above 0 uses the picture [frame] of its sheet, others their [shape]. */
    fun cellX(sheet: Int, shape: Int, frame: Int): Int {
        val f = frame.coerceIn(0, GRID * GRID - 1)
        return when (sheet) {
            ParticleSheet.SMOKE.ordinal -> f % GRID
            ParticleSheet.FIRE.ordinal -> GRID + f % GRID
            ParticleSheet.BLAST.ordinal -> f % GRID
            else -> GRID + shape.coerceIn(0, GRID * GRID - 1) % GRID
        }
    }

    fun cellY(sheet: Int, shape: Int, frame: Int): Int {
        val f = frame.coerceIn(0, GRID * GRID - 1)
        return when (sheet) {
            ParticleSheet.SMOKE.ordinal -> f / GRID
            ParticleSheet.FIRE.ordinal -> f / GRID
            ParticleSheet.BLAST.ordinal -> GRID + f / GRID
            else -> GRID + shape.coerceIn(0, GRID * GRID - 1) / GRID
        }
    }

    /** Writes the texture rectangle of a picture into [out]: left, top, right, bottom (the top has the smaller v). One texel inside the cell. */
    fun uv(sheet: Int, shape: Int, frame: Int, out: FloatArray) {
        val cx = cellX(sheet, shape, frame)
        val cy = cellY(sheet, shape, frame)
        out[0] = (cx * CELL + 1f) / SIZE
        out[1] = (cy * CELL + 1f) / SIZE
        out[2] = ((cx + 1) * CELL - 1f) / SIZE
        out[3] = ((cy + 1) * CELL - 1f) / SIZE
    }

    // ------------------------------------------------------------------ making the picture

    /** Every pixel of the atlas, the same on every run. */
    fun render(): ByteArray {
        val px = ByteArray(SIZE * SIZE * 4)
        for (shape in ParticleShape.entries) fillShape(px, shape, GRID + shape.ordinal % GRID, GRID + shape.ordinal / GRID)
        for (f in 0 until GRID * GRID) {
            fillSheet(px, ParticleSheet.SMOKE, f, f % GRID, f / GRID)
            fillSheet(px, ParticleSheet.FIRE, f, GRID + f % GRID, f / GRID)
            fillSheet(px, ParticleSheet.BLAST, f, f % GRID, GRID + f / GRID)
        }
        return px
    }

    private fun put(px: ByteArray, cx: Int, cy: Int, ix: Int, iy: Int, grey: Float, alpha: Float) {
        val o = (((cy * CELL + iy) * SIZE) + cx * CELL + ix) * 4
        val v = (grey.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        px[o] = v.toByte(); px[o + 1] = v.toByte(); px[o + 2] = v.toByte()
        px[o + 3] = (alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
    }

    private fun smooth(t: Float) = t * t * (3f - 2f * t)

    /** 1 inside, falling to 0 at the edge of the cell (d is the distance from the middle: 1 at the middle of an edge). */
    private fun window(d: Float) = 1f - smooth(((d - 0.78f) / 0.2f).coerceIn(0f, 1f))

    /** The alpha of a shape at the distance [r] from the middle of its cell (0 in the middle, 1 at the middle of an edge). */
    fun shapeAlpha(shape: ParticleShape, r: Float): Float = when (shape) {
        ParticleShape.SOFT -> { val k = (1f - r).coerceIn(0f, 1f); k * k * (3f - 2f * k) }
        ParticleShape.DISC -> ((0.95f - r) * 8f).coerceIn(0f, 1f)
        ParticleShape.SQUARE -> 1f
        ParticleShape.SPARK -> (exp(-r * r * 18f) + 0.35f * exp(-r * r * 4f)).coerceIn(0f, 1f) * window(r)
    }

    private fun fillShape(px: ByteArray, shape: ParticleShape, cx: Int, cy: Int) {
        for (iy in 0 until CELL) for (ix in 0 until CELL) {
            val x = ((ix + 0.5f) / CELL - 0.5f) * 2f
            val y = (0.5f - (iy + 0.5f) / CELL) * 2f
            put(px, cx, cy, ix, iy, 1f, shapeAlpha(shape, sqrt(x * x + y * y)))
        }
    }

    private fun hash(ix: Int, iy: Int, seed: Int): Float {
        var h = ix * 374761393 + iy * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777215f
    }

    private fun vnoise(x: Float, y: Float, seed: Int): Float {
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val fx = smooth(x - x0)
        val fy = smooth(y - y0)
        val a = hash(x0, y0, seed)
        val b = hash(x0 + 1, y0, seed)
        val c = hash(x0, y0 + 1, seed)
        val d = hash(x0 + 1, y0 + 1, seed)
        val top = a + (b - a) * fx
        val bottom = c + (d - c) * fx
        return top + (bottom - top) * fy
    }

    /** Four layers of value noise, about 0 to 0.94 (the middle is near 0.45). */
    private fun fbm(x: Float, y: Float, seed: Int): Float {
        var sum = 0f
        var amp = 0.5f
        var f = 1f
        for (o in 0 until 4) {
            sum += amp * vnoise(x * f, y * f, seed + o * 17)
            f *= 2f
            amp *= 0.5f
        }
        return sum
    }

    private fun fillSheet(px: ByteArray, sheet: ParticleSheet, frame: Int, cx: Int, cy: Int) {
        val t = frame / (GRID * GRID - 1f)
        for (iy in 0 until CELL) for (ix in 0 until CELL) {
            val x = ((ix + 0.5f) / CELL - 0.5f) * 2f
            val y = (0.5f - (iy + 0.5f) / CELL) * 2f   // +1 at the top
            val d = sqrt(x * x + y * y)
            val w = window(d)
            var grey = 1f
            var alpha = 0f
            if (w > 0f) when (sheet) {
                ParticleSheet.SMOKE -> {
                    // a puff that grows and drifts up a little; its edge is eaten by noise, and it thins out in the last pictures
                    val r = 0.30f + 0.36f * t
                    val dy = y - 0.08f * t
                    val dd = sqrt(x * x + dy * dy)
                    val n = fbm(x * 2.2f + 3.1f, y * 2.2f + t * 0.9f, 11) - 0.45f
                    val dens = ((r + 0.5f * n * (0.5f + t) - dd) / 0.24f).coerceIn(0f, 1f)
                    alpha = dens * (1f - 0.85f * t * t) * 0.9f
                    // light from the top left, so the puff has a form
                    val lit = (0.5f + 0.5f * (-0.5f * x + 0.6f * y + 1.2f * n)).coerceIn(0f, 1f)
                    grey = 0.62f + 0.38f * lit
                }
                ParticleSheet.FIRE -> {
                    // a flame that shrinks while it rises; the middle is the brightest
                    val r = 0.50f - 0.28f * t
                    val dx = x * 1.15f
                    val dy = (y - (-0.12f + 0.5f * t)) * 0.8f
                    val dd = sqrt(dx * dx + dy * dy)
                    val n = fbm(x * 2.6f + 7.0f, y * 2.6f - t * 2.4f, 23) - 0.45f
                    val dens = ((r + 0.42f * n - dd) / 0.2f).coerceIn(0f, 1f)
                    val core = (1f - dd / (r * 0.85f + 0.001f)).coerceIn(0f, 1f)
                    alpha = dens * (1f - 0.65f * t * t)
                    grey = 0.72f + 0.28f * core
                }
                ParticleSheet.BLAST -> {
                    // a fireball that grows fast, then opens into a ring and fades
                    val rr = 0.12f + 0.62f * sqrt(t)
                    val n = fbm(x * 2.4f + 9.0f, y * 2.4f + 4.0f + t * 0.6f, 37) - 0.45f
                    val outer = ((rr + 0.34f * n * (0.4f + t) - d) / 0.16f).coerceIn(0f, 1f)
                    val hollow = smooth(((t - 0.3f) / 0.7f).coerceIn(0f, 1f))
                    val hole = ((d - rr * 0.6f * hollow * (0.6f + n)) / 0.22f).coerceIn(0f, 1f)
                    alpha = outer * (1f - hollow + hollow * hole) * (1f - 0.8f * t * t * t)
                    val core = (1f - d / (rr + 0.001f)).coerceIn(0f, 1f)
                    grey = 0.7f + 0.3f * core
                }
                else -> {}
            }
            put(px, cx, cy, ix, iy, grey, alpha * w)
        }
    }
}

/**
 * 12.2.0 beta 117: puts particles in order far to near without a comparison sort: the depths are cut into 64 steps between the nearest and
 * the farthest, and the order inside one step is kept. Good enough for see-through puffs, and it costs a few passes over the list and no garbage.
 */
internal class ParticleSorter {
    private val counts = IntArray(BUCKETS + 1)

    /** Orders `ids[0 until n]` so the largest [depth] (indexed by the id) comes first. [tmp] must hold at least n numbers. */
    fun farToNear(ids: IntArray, n: Int, depth: FloatArray, tmp: IntArray) {
        if (n < 2) return
        var lo = Float.MAX_VALUE
        var hi = -Float.MAX_VALUE
        for (k in 0 until n) {
            val d = depth[ids[k]]
            if (d < lo) lo = d
            if (d > hi) hi = d
        }
        val range = hi - lo
        if (range < 1e-6f) return
        java.util.Arrays.fill(counts, 0)
        val scale = (BUCKETS - 1) / range
        for (k in 0 until n) counts[((hi - depth[ids[k]]) * scale).toInt().coerceIn(0, BUCKETS - 1) + 1]++
        for (b in 0 until BUCKETS) counts[b + 1] += counts[b]
        for (k in 0 until n) {
            val b = ((hi - depth[ids[k]]) * scale).toInt().coerceIn(0, BUCKETS - 1)
            tmp[counts[b]++] = ids[k]
        }
        System.arraycopy(tmp, 0, ids, 0, n)
    }

    companion object {
        const val BUCKETS = 64
    }
}
