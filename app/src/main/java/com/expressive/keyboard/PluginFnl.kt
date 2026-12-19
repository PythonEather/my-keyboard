package com.expressive.keyboard

import com.expressive.keyboard.fnl.FastNoiseLite

/**
 * kb.fnl: FastNoiseLite (Jordan Peck, MIT; the Java file in fnl/FastNoiseLite.java) for mods, the same for QuickJS and Lua.
 * A generator is a number. A mod creates one with its settings (noise type, frequency, fractal layers, cellular and domain warp
 * settings), then asks for single values, warped positions, or a whole grid in one call (the way to go for terrain and for QuickJS).
 * Every call checks that the generator belongs to the mod and that every number is finite before it reaches the noise code.
 * Limits: 8 generators per mod, 262144 values in one grid. No native library: there is nothing to load.
 */
internal object PluginFnl {
    private const val MAX_PER_MOD = 8
    const val MAX_GRID = 262144
    private const val SLOW_MS = 50.0

    private class Gen(val owner: String, val noise: FastNoiseLite, val unit: Boolean) {
        var alive = true
        var gridLogged = 0
        var slowLogged = 0

        /** FastNoiseLite gives about -1 to 1; range = "unit" maps that to 0 to 1, like kb.noise. */
        fun shape(v: Float): Double = if (unit) ((v + 1f) * 0.5f).toDouble() else v.toDouble()
    }

    private val gens = HashMap<Int, Gen>()
    private var nextId = 1

    val available: Boolean get() = true

    /** A mod stopped or was removed: its generators go with it. */
    @Synchronized
    fun release(pluginId: String) {
        val mine = gens.entries.filter { it.value.owner == pluginId }
        for (e in mine) {
            e.value.alive = false
            gens.remove(e.key)
        }
    }

    private val TYPES = linkedMapOf(
        "opensimplex2" to FastNoiseLite.NoiseType.OpenSimplex2,
        "opensimplex2s" to FastNoiseLite.NoiseType.OpenSimplex2S,
        "cellular" to FastNoiseLite.NoiseType.Cellular,
        "perlin" to FastNoiseLite.NoiseType.Perlin,
        "valuecubic" to FastNoiseLite.NoiseType.ValueCubic,
        "value" to FastNoiseLite.NoiseType.Value
    )
    private val ROTATIONS = linkedMapOf(
        "none" to FastNoiseLite.RotationType3D.None,
        "xy" to FastNoiseLite.RotationType3D.ImproveXYPlanes,
        "xz" to FastNoiseLite.RotationType3D.ImproveXZPlanes
    )
    private val FRACTALS = linkedMapOf(
        "none" to FastNoiseLite.FractalType.None,
        "fbm" to FastNoiseLite.FractalType.FBm,
        "ridged" to FastNoiseLite.FractalType.Ridged,
        "pingpong" to FastNoiseLite.FractalType.PingPong,
        "warpprogressive" to FastNoiseLite.FractalType.DomainWarpProgressive,
        "warpindependent" to FastNoiseLite.FractalType.DomainWarpIndependent
    )
    private val DISTANCES = linkedMapOf(
        "euclidean" to FastNoiseLite.CellularDistanceFunction.Euclidean,
        "euclideansq" to FastNoiseLite.CellularDistanceFunction.EuclideanSq,
        "manhattan" to FastNoiseLite.CellularDistanceFunction.Manhattan,
        "hybrid" to FastNoiseLite.CellularDistanceFunction.Hybrid
    )
    private val RETURNS = linkedMapOf(
        "cellvalue" to FastNoiseLite.CellularReturnType.CellValue,
        "distance" to FastNoiseLite.CellularReturnType.Distance,
        "distance2" to FastNoiseLite.CellularReturnType.Distance2,
        "distance2add" to FastNoiseLite.CellularReturnType.Distance2Add,
        "distance2sub" to FastNoiseLite.CellularReturnType.Distance2Sub,
        "distance2mul" to FastNoiseLite.CellularReturnType.Distance2Mul,
        "distance2div" to FastNoiseLite.CellularReturnType.Distance2Div
    )
    private val WARPS = linkedMapOf(
        "opensimplex2" to FastNoiseLite.DomainWarpType.OpenSimplex2,
        "opensimplex2reduced" to FastNoiseLite.DomainWarpType.OpenSimplex2Reduced,
        "basicgrid" to FastNoiseLite.DomainWarpType.BasicGrid
    )
    private val RANGES = linkedMapOf("signed" to false, "unit" to true)

    /** The `kb.fnl` table of one mod. */
    fun api(pluginId: String): LinkedHashMap<String, Any?> {
        val p = LinkedHashMap<String, Any?>()
        fun def(name: String, body: (Array<Any?>) -> Any?) {
            p[name] = ScriptBinding(name) { a ->
                synchronized(this) { body(a) }
            }
        }
        // create({ type, seed, frequency, fractal, octaves, ... }) gives the generator number
        def("create") { a -> create(pluginId, opts(a, 0)) }
        def("destroy") { a ->
            val g = gen(pluginId, a) ?: return@def false
            g.alive = false
            gens.values.remove(g)
            true
        }
        // one value: get(fnl, x, z) in 2D (the ground plane, y is up), get(fnl, x, y, z) in 3D
        def("get") { a ->
            val g = gen(pluginId, a) ?: return@def null
            val x = coord(a.getOrNull(1), "x")
            if (ScriptHost.fromJs(a.getOrNull(3)) is Number) {
                val y = coord(a.getOrNull(2), "y")
                val z = coord(a.getOrNull(3), "z")
                g.shape(g.noise.GetNoise(x, y, z))
            } else {
                val z = coord(a.getOrNull(2), "z")
                g.shape(g.noise.GetNoise(x, z))
            }
        }
        // a position pushed around by the domain warp settings: warp(fnl, x, z) gives [x, z], warp(fnl, x, y, z) gives [x, y, z]
        def("warp") { a ->
            val g = gen(pluginId, a) ?: return@def null
            val x = coord(a.getOrNull(1), "x")
            if (ScriptHost.fromJs(a.getOrNull(3)) is Number) {
                val y = coord(a.getOrNull(2), "y")
                val z = coord(a.getOrNull(3), "z")
                val v = FastNoiseLite.Vector3(x, y, z)
                g.noise.DomainWarp(v)
                listOf(v.x.toDouble(), v.y.toDouble(), v.z.toDouble())
            } else {
                val z = coord(a.getOrNull(2), "z")
                val v = FastNoiseLite.Vector2(x, z)
                g.noise.DomainWarp(v)
                listOf(v.x.toDouble(), v.y.toDouble())
            }
        }
        // a whole grid in one call: grid(fnl, { x, z, dx, dz, nx, nz, warp }), 3D when y or ny is given: { x, y, z, dx, dy, dz, nx, ny, nz, warp }
        def("grid") { a ->
            val g = gen(pluginId, a) ?: return@def null
            grid(pluginId, g, opts(a, 1))
        }
        return p
    }

    private fun create(pluginId: String, o: Map<String, Any?>): Int {
        if (gens.values.count { it.owner == pluginId } >= MAX_PER_MOD) {
            throw IllegalStateException("fnl: at most $MAX_PER_MOD noise generators per mod, free one with kb.fnl.destroy")
        }
        // every setting is read (and checked) before the generator is made, so a bad word leaves nothing behind
        val seed = num(o["seed"], 1337.0).toLong().toInt()
        val noiseType = pick(o["type"], "type", TYPES, FastNoiseLite.NoiseType.OpenSimplex2)
        val frequency = num(o["frequency"], 0.01).toFloat()
        val rotation = pick(o["rotation3d"], "rotation3d", ROTATIONS, FastNoiseLite.RotationType3D.None)
        val fractal = pick(o["fractal"], "fractal", FRACTALS, FastNoiseLite.FractalType.None)
        val octaves = num(o["octaves"], 3.0).toInt().coerceIn(1, 16)
        val lacunarity = num(o["lacunarity"], 2.0).toFloat()
        val gain = num(o["gain"], 0.5).toFloat()
        val weighted = num(o["weighted"], 0.0).toFloat()
        val pingPong = num(o["pingpong"], 2.0).toFloat()
        val distance = pick(o["distance"], "distance", DISTANCES, FastNoiseLite.CellularDistanceFunction.EuclideanSq)
        val returns = pick(o["returns"], "returns", RETURNS, FastNoiseLite.CellularReturnType.Distance)
        val jitter = num(o["jitter"], 1.0).toFloat()
        val warpType = pick(o["warpType"], "warpType", WARPS, FastNoiseLite.DomainWarpType.OpenSimplex2)
        val warpAmp = num(o["warpAmp"], 1.0).toFloat()
        val unit = pick(o["range"], "range", RANGES, false)

        val n = FastNoiseLite(seed)
        n.SetNoiseType(noiseType)
        n.SetFrequency(frequency)
        n.SetRotationType3D(rotation)
        n.SetFractalType(fractal)
        n.SetFractalOctaves(octaves)
        n.SetFractalLacunarity(lacunarity)
        n.SetFractalGain(gain)
        n.SetFractalWeightedStrength(weighted)
        n.SetFractalPingPongStrength(pingPong)
        n.SetCellularDistanceFunction(distance)
        n.SetCellularReturnType(returns)
        n.SetCellularJitter(jitter)
        n.SetDomainWarpType(warpType)
        n.SetDomainWarpAmp(warpAmp)

        val id = nextId++
        gens[id] = Gen(pluginId, n, unit)
        ScriptHost.log(pluginId, "fnl: generator $id, ${noiseType.name}, fractal ${fractal.name}, seed $seed, frequency ${fmt(frequency.toDouble(), 4)}")
        return id
    }

    private fun grid(pluginId: String, g: Gen, o: Map<String, Any?>): PackedNumbers {
        val threeD = has(o["ny"]) || has(o["y"])
        val nx = count(o["nx"], "nx")
        val nz = count(o["nz"], "nz")
        val ny = if (threeD && has(o["ny"])) count(o["ny"], "ny") else 1
        val total = nx.toLong() * ny.toLong() * nz.toLong()
        if (total > MAX_GRID) throw IllegalArgumentException("kb.fnl.grid: $total values is too many, at most $MAX_GRID in one grid")
        val x0 = num(o["x"], 0.0)
        val y0 = num(o["y"], 0.0)
        val z0 = num(o["z"], 0.0)
        val dx = num(o["dx"], 1.0)
        val dy = num(o["dy"], 1.0)
        val dz = num(o["dz"], 1.0)
        val warp = ScriptHost.fromJs(o["warp"]) == true
        val out = DoubleArray(total.toInt())
        val t0 = System.nanoTime()
        var k = 0
        if (!threeD) {
            val v = FastNoiseLite.Vector2(0f, 0f)
            for (j in 0 until nz) {
                val pz = z0 + j * dz
                for (i in 0 until nx) {
                    var fx = (x0 + i * dx).toFloat()
                    var fz = pz.toFloat()
                    if (warp) {
                        v.x = fx
                        v.y = fz
                        g.noise.DomainWarp(v)
                        fx = v.x
                        fz = v.y
                    }
                    out[k++] = g.shape(g.noise.GetNoise(fx, fz))
                }
            }
        } else {
            val v = FastNoiseLite.Vector3(0f, 0f, 0f)
            for (m in 0 until ny) {
                val py = y0 + m * dy
                for (j in 0 until nz) {
                    val pz = z0 + j * dz
                    for (i in 0 until nx) {
                        var fx = (x0 + i * dx).toFloat()
                        var fy = py.toFloat()
                        var fz = pz.toFloat()
                        if (warp) {
                            v.x = fx
                            v.y = fy
                            v.z = fz
                            g.noise.DomainWarp(v)
                            fx = v.x
                            fy = v.y
                            fz = v.z
                        }
                        out[k++] = g.shape(g.noise.GetNoise(fx, fy, fz))
                    }
                }
            }
        }
        val ms = (System.nanoTime() - t0) / 1_000_000.0
        val dims = if (threeD) "$nx x $ny x $nz" else "$nx x $nz"
        if (g.gridLogged < 3) {
            g.gridLogged++
            ScriptHost.log(pluginId, "fnl: grid $dims ($total values), ${fmt(ms, 1)} ms")
        } else if (ms >= SLOW_MS && g.slowLogged < 3) {
            g.slowLogged++
            ScriptHost.log(pluginId, "fnl: slow grid $dims, ${fmt(ms, 1)} ms (fewer values or octaves, or fractal none)")
        }
        return PackedNumbers(out)
    }

    private fun gen(pluginId: String, a: Array<Any?>): Gen? {
        val id = int(a.getOrNull(0)) ?: return null
        val g = gens[id] ?: return null
        return if (g.owner == pluginId && g.alive) g else null
    }

    private fun fmt(v: Double, digits: Int): String = String.format(java.util.Locale.US, "%." + digits + "f", v)

    // --- argument helpers: numbers cross the script boundary as Double, lists as List, tables as Map ---

    private fun opts(a: Array<Any?>, i: Int): Map<String, Any?> =
        (ScriptHost.fromJs(a.getOrNull(i)) as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()

    /** A setting that was given (a missing one and an undefined one count as not given). */
    private fun has(v: Any?): Boolean = ScriptHost.fromJs(v) != null

    private fun int(v: Any?): Int? = (ScriptHost.fromJs(v) as? Number)?.toDouble()?.takeIf { it.isFinite() && it >= 0 && it <= Int.MAX_VALUE }?.toInt()

    /** A number setting: the default when it is missing or not a finite number. */
    private fun num(v: Any?, def: Double): Double {
        val x = (ScriptHost.fromJs(v) as? Number)?.toDouble() ?: return def
        return if (x.isFinite()) x else def
    }

    /** A position: an error that names it when it is not a finite number. */
    private fun coord(v: Any?, what: String): Float {
        val x = (ScriptHost.fromJs(v) as? Number)?.toFloat()
        if (x == null || !x.isFinite()) throw IllegalArgumentException("kb.fnl: $what must be a finite number")
        return x
    }

    /** A size of the grid: a whole number from 1 to MAX_GRID. */
    private fun count(v: Any?, what: String): Int {
        val d = (ScriptHost.fromJs(v) as? Number)?.toDouble()
        if (d == null || !d.isFinite() || d < 1.0 || d != Math.floor(d) || d > MAX_GRID) {
            throw IllegalArgumentException("kb.fnl.grid: $what must be a whole number from 1 to $MAX_GRID")
        }
        return d.toInt()
    }

    /** A setting that is one word of a list, in any case, ignoring "_" and "-": the default when it is missing, an error that lists the words when it is wrong. */
    private fun <T> pick(v: Any?, what: String, table: Map<String, T>, def: T): T {
        val raw = ScriptHost.fromJs(v) ?: return def
        val key = (raw as? String)?.lowercase()?.filter { it.isLetterOrDigit() }
        val hit = if (key == null) null else table[key]
        return hit ?: throw IllegalArgumentException("kb.fnl.create: $what must be one of ${table.keys.joinToString(", ")}")
    }
}
