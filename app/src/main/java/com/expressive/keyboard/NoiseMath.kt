package com.expressive.keyboard

/**
 * 12.1.0 alpha 27: value noise for plugins, with the same arithmetic in the same order as lua_helpers.c (kb.noise of a Lua plugin)
 * and as the Lua code documented in PLUGINS.md, so a plugin gets the same numbers whichever way it asks. Used by kb.noiseGrid,
 * which fills a whole grid in one call (QuickJS plugins, where one call per value would cost more than the noise itself).
 */
internal object NoiseMath {
    const val MAX_OCTAVES = 32
    const val MAX_GRID = 65536

    /** A lattice point to a number in [0, 1). Int arithmetic wraps to 32 bits, as the "& 0xFFFFFFFF" of the Lua code does. */
    fun hash(x: Long, z: Long): Double {
        var h = x.toInt() * 374761393 + z.toInt() * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h.toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
    }

    private fun cell(v: Double): Double {
        val f = Math.floor(v)
        require(Math.abs(f) < 4.0e18) { "noise coordinate out of range" }
        return f
    }

    fun value(x: Double, z: Double): Double {
        val fx = cell(x)
        val fz = cell(z)
        val xi = fx.toLong()
        val zi = fz.toLong()
        val xf = x - fx
        val zf = z - fz
        val u = xf * xf * (3 - 2 * xf)
        val v = zf * zf * (3 - 2 * zf)
        val a = hash(xi, zi)
        val b = hash(xi + 1, zi)
        val c = hash(xi, zi + 1)
        val d = hash(xi + 1, zi + 1)
        return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v
    }

    fun fbm(x: Double, z: Double, octaves: Int, lacunarity: Double, gain: Double, offsetX: Double, offsetZ: Double): Double =
        sum(x, z, octaves, lacunarity, gain, offsetX, offsetZ, false)

    fun ridged(x: Double, z: Double, octaves: Int, lacunarity: Double, gain: Double, offsetX: Double, offsetZ: Double): Double =
        sum(x, z, octaves, lacunarity, gain, offsetX, offsetZ, true)

    private fun sum(x: Double, z: Double, octaves: Int, lacunarity: Double, gain: Double, offsetX: Double, offsetZ: Double, ridged: Boolean): Double {
        var s = 0.0
        var a = 0.5
        var f = 1.0
        var n = 0.0
        for (i in 0 until octaves) {
            var v = value(x * f + i * offsetX, z * f + i * offsetZ)
            if (ridged) {
                v = 1 - Math.abs(2 * v - 1)
                s += a * v * v
            } else {
                s += a * v
            }
            n += a
            a *= gain
            f *= lacunarity
        }
        return s / n
    }

    /**
     * kb.noiseGrid({ kind, x, z, dx, dz, nx, nz, octaves, lacunarity, gain, offsetX, offsetZ }): nx * nz numbers, row by row
     * (x runs fastest). The point of cell (i, j) is (x + i * dx, z + j * dz). kind is "value", "fbm" (the default) or "ridged";
     * the other settings have the defaults of kb.noise: octaves 4, lacunarity 2, gain 0.5, offsets 17.3 and 9.1 (31.7 and -13.9 for "ridged").
     */
    fun grid(o: Map<String, Any?>): PackedNumbers {
        fun n(key: String, def: Double): Double = (o[key] as? Number)?.toDouble() ?: def
        val kind = (o["kind"] as? String) ?: "fbm"
        require(kind == "value" || kind == "fbm" || kind == "ridged") { "kb.noiseGrid: kind must be \"value\", \"fbm\" or \"ridged\"" }
        val nxD = n("nx", Double.NaN)
        val nzD = n("nz", Double.NaN)
        require(nxD.isFinite() && nzD.isFinite() && nxD >= 1 && nzD >= 1 && nxD == Math.floor(nxD) && nzD == Math.floor(nzD)) {
            "kb.noiseGrid: nx and nz must be whole numbers of 1 or more"
        }
        require(nxD * nzD <= MAX_GRID) { "kb.noiseGrid: at most $MAX_GRID values a call" }
        val nx = nxD.toInt()
        val nz = nzD.toInt()
        val x0 = n("x", 0.0)
        val z0 = n("z", 0.0)
        val dx = n("dx", 1.0)
        val dz = n("dz", 1.0)
        val ridged = kind == "ridged"
        val octavesD = n("octaves", 4.0)
        require(octavesD == Math.floor(octavesD) && octavesD >= 1 && octavesD <= MAX_OCTAVES) { "kb.noiseGrid: octaves must be 1 to $MAX_OCTAVES" }
        val octaves = octavesD.toInt()
        val lacunarity = n("lacunarity", 2.0)
        val gain = n("gain", 0.5)
        val offsetX = n("offsetX", if (ridged) 31.7 else 17.3)
        val offsetZ = n("offsetZ", if (ridged) -13.9 else 9.1)
        val out = DoubleArray(nx * nz)
        var k = 0
        for (j in 0 until nz) {
            val z = z0 + j * dz
            for (i in 0 until nx) {
                val x = x0 + i * dx
                out[k++] = if (kind == "value") value(x, z) else sum(x, z, octaves, lacunarity, gain, offsetX, offsetZ, ridged)
            }
        }
        return PackedNumbers(out)
    }
}
