package com.expressive.keyboard

/*
 * 12.1.0 beta 66, PocketLight Phase 4: terrain. A terrain is a grid of heights kept in a file of the plugin:
 *
 *   terrain/<n>.json   { "format": "kb-terrain", "version": 1, "name": "Hills", "size": [64, 64], "res": [33, 33],
 *                        "color": [0.30, 0.55, 0.25], "uv": "tile", "heights": [ ... 33 x 33 numbers, row by row (z), each row left to right (x) ... ] }
 *
 * A scene uses it like any model file: `models: { ground: "terrain/hills.json" }`. The model is centred on the origin in x and z,
 * its heights are in y (metres), and it is drawn with one colour (the object's `material.color` changes it). The Plugin Studio
 * makes the file and paints it with brushes (raise, lower, smooth, flatten).
 *
 * 12.2.0 beta 31: `"uv": "stretch"` (optional, `"tile"` is the default) lets one picture cover the whole terrain, the left edge of the picture
 * on the -x edge and the top of the picture on the -z edge, instead of repeating every 8 metres. A height map picture can be turned into a
 * terrain ([TerrainImport]), and the slope of the land can be asked ([worldNormal], [worldSlope]).
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
object Terrain {
    const val FORMAT = "kb-terrain"
    const val MIN_RES = 2
    /** 12.3.0 beta 42: 400 points give 25 cm detail over 100 m. Above 65,535 vertices the model is cut into chunks. */
    const val MAX_RES = 400
    /** Grid squares on a side of one chunk. */
    const val CHUNK = 40
    const val MAX_SIZE = 100_000f
    const val LIMIT_H = 10_000f

    fun isTerrainPath(p: String) = p.startsWith("terrain/") && p.endsWith(".json")

    fun nameOf(path: String): String = path.substringAfterLast('/').removeSuffix(".json")

    /** `terrain/<n>.json` for a wanted name; characters a file name may not have become `_`, a number is added until the path is free. */
    fun freePath(wanted: String, taken: Collection<String>): String {
        val base = wanted.replace(Regex("[^A-Za-z0-9_-]"), "_").take(34).ifEmpty { "terrain" }
        var path = "terrain/$base.json"
        var n = 2
        while (path in taken && n < 1000) { path = "terrain/$base$n.json"; n++ }
        return path
    }

    class Data(
        val name: String,
        val sizeX: Float, val sizeZ: Float,
        val resX: Int, val resZ: Int,
        val heights: FloatArray,
        val color: FloatArray = floatArrayOf(0.30f, 0.55f, 0.25f),
        /** 12.2.0 beta 31: one picture over the whole terrain (uv 0..1) instead of a picture that repeats every 8 metres. */
        var uvStretch: Boolean = false
    ) {
        val stepX: Float get() = sizeX / (resX - 1)
        val stepZ: Float get() = sizeZ / (resZ - 1)
        fun at(ix: Int, iz: Int): Float = heights[iz.coerceIn(0, resZ - 1) * resX + ix.coerceIn(0, resX - 1)]
        fun copy() = Data(name, sizeX, sizeZ, resX, resZ, heights.copyOf(), color.copyOf(), uvStretch)
        fun minH(): Float = heights.minOrNull() ?: 0f
        fun maxH(): Float = heights.maxOrNull() ?: 0f
    }

    // ------------------------------------------------------------------------------------------------ the file

    fun toText(d: Data): String {
        val sb = StringBuilder("{\n")
        sb.append("  \"format\": \"").append(FORMAT).append("\",\n")
        sb.append("  \"version\": ").append(PocketLightContract.FILE_VERSION).append(",\n")
        sb.append("  \"name\": \"").append(d.name.replace("\\", "").replace("\"", "'").replace("\n", " ")).append("\",\n")
        sb.append("  \"size\": [").append(num(d.sizeX)).append(", ").append(num(d.sizeZ)).append("],\n")
        sb.append("  \"res\": [").append(d.resX).append(", ").append(d.resZ).append("],\n")
        sb.append("  \"color\": [").append(num(d.color[0])).append(", ").append(num(d.color[1])).append(", ").append(num(d.color[2])).append("],\n")
        if (d.uvStretch) sb.append("  \"uv\": \"stretch\",\n")
        sb.append("  \"heights\": [")
        for (i in d.heights.indices) {
            if (i > 0) sb.append(if (i % d.resX == 0) ",\n    " else ", ") else sb.append("\n    ")
            sb.append(num(d.heights[i]))
        }
        sb.append("\n  ]\n}\n")
        return sb.toString()
    }

    /** At most two decimals, no `.0`, no `-0`. */
    private fun num(f: Float): String {
        if (!f.isFinite()) return "0"
        val r = Math.round(f * 100f) / 100f
        if (r == 0f) return "0"
        val s = r.toString()
        return if (s.endsWith(".0")) s.dropLast(2) else s
    }

    /** The terrain of a file, or null when it cannot be used ([problems] says why). */
    fun parse(path: String, text: String, problems: MutableList<String> = ArrayList()): Data? {
        if (text.length > WorldFiles.MAX_FILE_CHARS) { problems += "$path: larger than ${WorldFiles.MAX_FILE_CHARS} characters"; return null }
        val v = try { MiniJson.parse(text.removePrefix("\uFEFF")) } catch (e: Exception) { problems += "$path: ${e.message}"; return null }
        if (v !is Map<*, *>) { problems += "$path: the file must be a JSON object { … }"; return null }
        val format = v["format"]
        if (format != null && format != FORMAT) { problems += "$path: \"format\" is \"$format\", a terrain file says \"$FORMAT\""; return null }
        if (!PocketLightContract.checkFileVersion(path, v["version"], problems)) return null
        val sizeList = v["size"] as? List<*>
        val sx = (sizeList?.getOrNull(0) as? Number)?.toFloat() ?: 64f
        val sz = (sizeList?.getOrNull(1) as? Number)?.toFloat() ?: sx
        val res = (v["res"] as? List<*>)?.map { (it as? Number)?.toInt() }
        val rx = res?.getOrNull(0)
        val rz = res?.getOrNull(1)
        if (rx == null || rz == null || rx !in MIN_RES..MAX_RES || rz !in MIN_RES..MAX_RES) {
            problems += "$path: \"res\" must be two whole numbers from $MIN_RES to $MAX_RES"; return null
        }
        if (!(sx > 0f && sz > 0f && sx <= MAX_SIZE && sz <= MAX_SIZE)) { problems += "$path: \"size\" must be two numbers above 0 and at most ${MAX_SIZE.toInt()}"; return null }
        val raw = v["heights"] as? List<*>
        if (raw == null || raw.size != rx * rz) { problems += "$path: \"heights\" must list ${rx * rz} numbers (res $rx x $rz)"; return null }
        val h = FloatArray(raw.size) { ((raw[it] as? Number)?.toFloat() ?: 0f).takeIf { x -> x.isFinite() }?.coerceIn(-LIMIT_H, LIMIT_H) ?: 0f }
        val c = SceneValues.color(v["color"], floatArrayOf(0.30f, 0.55f, 0.25f, 1f))
        val name = (v["name"] as? String)?.take(60)?.takeIf { it.isNotBlank() } ?: nameOf(path)
        return Data(name, sx, sz, rx, rz, h, floatArrayOf(c[0], c[1], c[2]), v["uv"] == "stretch")
    }

    /** What is wrong with a terrain file, for the Studio file list. */
    fun check(path: String, text: String): List<String> = ArrayList<String>().also { parse(path, text, it) }

    // ------------------------------------------------------------------------------------------------ making one

    const val SHAPE_HILLS = 0
    const val SHAPE_FLAT = 1
    const val SHAPE_ISLAND = 2
    const val SHAPE_VALLEY = 3

    /**
     * A new terrain: [size] metres across, [res] points on a side, up to [maxHeight] metres high. [roughness] (0..1) is how much small
     * bumps there are on top of the big shapes. The same [seed] gives the same land.
     */
    fun create(name: String, size: Float, res: Int, maxHeight: Float, roughness: Float, seed: Int, shape: Int): Data {
        val n = res.coerceIn(MIN_RES, MAX_RES)
        val s = size.coerceIn(1f, MAX_SIZE)
        val h = FloatArray(n * n)
        val rough = roughness.coerceIn(0f, 1f)
        for (iz in 0 until n) for (ix in 0 until n) {
            val u = ix / (n - 1f)
            val v = iz / (n - 1f)
            var y = when (shape) {
                SHAPE_FLAT -> 0.04f * fbm(u * 6f, v * 6f, seed, 3, rough)
                SHAPE_ISLAND -> {
                    val dx = u * 2f - 1f
                    val dz = v * 2f - 1f
                    val fall = (1f - Math.sqrt((dx * dx + dz * dz).toDouble()).toFloat() * 1.15f).coerceIn(0f, 1f)
                    smooth(fall) * (0.55f + 0.45f * fbm(u * 5f, v * 5f, seed, 4, rough))
                }
                SHAPE_VALLEY -> {
                    val dx = Math.abs(u * 2f - 1f)
                    smooth(dx.coerceIn(0f, 1f)) * (0.6f + 0.4f * fbm(u * 4f, v * 4f, seed, 4, rough))
                }
                else -> fbm(u * 4f, v * 4f, seed, 5, rough)
            }
            y *= maxHeight
            h[iz * n + ix] = y
        }
        return Data(name.take(60).ifBlank { "Terrain" }, s, s, n, n, h)
    }

    private fun smooth(t: Float): Float = t * t * (3f - 2f * t)

    private fun hash(x: Int, z: Int, seed: Int): Float {
        var h = x * 374761393 + z * 668265263 + seed * 1274126177
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777215f
    }

    private fun valueNoise(x: Float, z: Float, seed: Int): Float {
        val x0 = Math.floor(x.toDouble()).toInt()
        val z0 = Math.floor(z.toDouble()).toInt()
        val fx = smooth(x - x0)
        val fz = smooth(z - z0)
        val a = hash(x0, z0, seed); val b = hash(x0 + 1, z0, seed)
        val c = hash(x0, z0 + 1, seed); val d = hash(x0 + 1, z0 + 1, seed)
        return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fz
    }

    /** Layers of noise, 0..1. [rough] sets how much the finer layers count. */
    private fun fbm(x: Float, z: Float, seed: Int, octaves: Int, rough: Float): Float {
        var sum = 0f
        var amp = 1f
        var norm = 0f
        var f = 1f
        val gain = 0.25f + 0.5f * rough
        for (o in 0 until octaves) {
            sum += valueNoise(x * f, z * f, seed + o * 101) * amp
            norm += amp
            amp *= gain
            f *= 2f
        }
        return sum / norm
    }

    // ------------------------------------------------------------------------------------------------ reading heights

    /** The height at (x, z) in the terrain's own metres (centred on 0), by bilinear blending; outside it the edge height. */
    fun heightAt(d: Data, x: Float, z: Float): Float {
        val fx = ((x / d.sizeX + 0.5f) * (d.resX - 1)).coerceIn(0f, d.resX - 1f)
        val fz = ((z / d.sizeZ + 0.5f) * (d.resZ - 1)).coerceIn(0f, d.resZ - 1f)
        val ix = Math.min(fx.toInt(), d.resX - 2)
        val iz = Math.min(fz.toInt(), d.resZ - 2)
        val tx = fx - ix
        val tz = fz - iz
        val a = d.at(ix, iz); val b = d.at(ix + 1, iz); val c = d.at(ix, iz + 1); val e = d.at(ix + 1, iz + 1)
        return (a + (b - a) * tx) + ((c + (e - c) * tx) - (a + (b - a) * tx)) * tz
    }

    /**
     * beta 68: the height of the drawn (and collided) surface at (x, z), in the terrain's own metres; null outside the terrain.
     * Unlike [heightAt] it follows the two triangles of each grid square exactly, so a thing set on it does not sink or float.
     */
    fun surfaceAt(d: Data, x: Float, z: Float): Float? {
        val fx = (x / d.sizeX + 0.5f) * (d.resX - 1)
        val fz = (z / d.sizeZ + 0.5f) * (d.resZ - 1)
        if (!(fx >= 0f && fz >= 0f && fx <= d.resX - 1f && fz <= d.resZ - 1f)) return null
        val ix = Math.min(fx.toInt(), d.resX - 2)
        val iz = Math.min(fz.toInt(), d.resZ - 2)
        val tx = fx - ix
        val tz = fz - iz
        val b = d.at(ix + 1, iz)
        val c = d.at(ix, iz + 1)
        return if (tx + tz <= 1f) {
            val a = d.at(ix, iz)
            a + (b - a) * tx + (c - a) * tz
        } else {
            val e = d.at(ix + 1, iz + 1)
            e + (c - e) * (1f - tx) + (b - e) * (1f - tz)
        }
    }

    /** beta 68: the surface height at the world point (x, z) for a terrain object standing at [pos] with size [scale] (not rotated). */
    fun worldHeight(d: Data, x: Float, z: Float, pos: FloatArray, scale: FloatArray): Float? {
        if (scale[0] == 0f || scale[2] == 0f) return null
        val y = surfaceAt(d, (x - pos[0]) / scale[0], (z - pos[2]) / scale[2]) ?: return null
        return pos[1] + y * scale[1]
    }

    /** beta 68: the surface as the lists `kb.physics.addMesh` takes: the same vertices and triangles as [toModel], placed in the world. */
    fun collisionMesh(d: Data, pos: FloatArray, scale: FloatArray): Map<String, Any?> {
        val v = FloatArray(d.resX * d.resZ * 3)
        for (iz in 0 until d.resZ) for (ix in 0 until d.resX) {
            val i = (iz * d.resX + ix) * 3
            v[i] = (ix / (d.resX - 1f) - 0.5f) * d.sizeX
            v[i + 1] = d.at(ix, iz)
            v[i + 2] = (iz / (d.resZ - 1f) - 0.5f) * d.sizeZ
        }
        val vertices = List(v.size) { (pos[it % 3] + v[it] * scale[it % 3]).toDouble() }
        // a mirrored size turns the triangles over; swap two corners so the ground still faces up
        val flip = scale[0] * scale[2] < 0f
        val idx = IntArray((d.resX - 1) * (d.resZ - 1) * 6)
        var n = 0
        for (iz in 0 until d.resZ - 1) for (ix in 0 until d.resX - 1) {
            val a = iz * d.resX + ix
            val bb = a + d.resX
            for (k in intArrayOf(a, bb, a + 1, bb, bb + 1, a + 1)) idx[n++] = k
        }
        val indices = List(idx.size) { idx[if (flip && it % 3 != 0) (if (it % 3 == 1) it + 1 else it - 1) else it] }
        return linkedMapOf("vertices" to vertices, "indices" to indices)
    }

    /**
     * 12.2.0 beta 31: how steep the land is at (x, z), in the terrain's own metres: [dh/dx, dh/dz] (metres of height for each metre
     * across). The slope of the grid points is blended between them, the same way the drawn normals are made, so it changes smoothly
     * and a tank that tilts by it does not jump at the edge of a square. Null outside the terrain.
     */
    fun gradientAt(d: Data, x: Float, z: Float): FloatArray? {
        val fx = (x / d.sizeX + 0.5f) * (d.resX - 1)
        val fz = (z / d.sizeZ + 0.5f) * (d.resZ - 1)
        if (!(fx >= 0f && fz >= 0f && fx <= d.resX - 1f && fz <= d.resZ - 1f)) return null
        val ix = Math.min(fx.toInt(), d.resX - 2)
        val iz = Math.min(fz.toInt(), d.resZ - 2)
        val tx = fx - ix
        val tz = fz - iz
        var gx = 0f
        var gz = 0f
        for (k in 0 until 4) {
            val cx = ix + (k and 1)
            val cz = iz + (k shr 1)
            val w = (if ((k and 1) == 0) 1f - tx else tx) * (if ((k shr 1) == 0) 1f - tz else tz)
            gx += w * (d.at(cx + 1, cz) - d.at(cx - 1, cz)) / ((if (cx == 0 || cx == d.resX - 1) 1f else 2f) * d.stepX)
            gz += w * (d.at(cx, cz + 1) - d.at(cx, cz - 1)) / ((if (cz == 0 || cz == d.resZ - 1) 1f else 2f) * d.stepZ)
        }
        return floatArrayOf(gx, gz)
    }

    /** beta 31: [dh/dx, dh/dz] at the world point (x, z) for a terrain object at [pos] with size [scale] (not rotated); null outside it. */
    private fun worldGradient(d: Data, x: Float, z: Float, pos: FloatArray, scale: FloatArray): FloatArray? {
        if (scale[0] == 0f || scale[1] == 0f || scale[2] == 0f) return null
        val g = gradientAt(d, (x - pos[0]) / scale[0], (z - pos[2]) / scale[2]) ?: return null
        return floatArrayOf(g[0] * scale[1] / scale[0], g[1] * scale[1] / scale[2])
    }

    /** beta 31: the unit normal of the land at the world point (x, z) as x, y, z (y is up); null outside the terrain. For a tank's pitch and roll. */
    fun worldNormal(d: Data, x: Float, z: Float, pos: FloatArray, scale: FloatArray): FloatArray? {
        val g = worldGradient(d, x, z, pos, scale) ?: return null
        val len = Math.sqrt((g[0] * g[0] + 1f + g[1] * g[1]).toDouble()).toFloat()
        return floatArrayOf(-g[0] / len, 1f / len, -g[1] / len)
    }

    /** beta 31: the slope of the land at the world point (x, z) in degrees (0 is flat, 90 is a wall); null outside the terrain. */
    fun worldSlope(d: Data, x: Float, z: Float, pos: FloatArray, scale: FloatArray): Float? {
        val g = worldGradient(d, x, z, pos, scale) ?: return null
        return Math.toDegrees(Math.atan(Math.sqrt((g[0] * g[0] + g[1] * g[1]).toDouble()))).toFloat()
    }

    /** beta 31: the steepest slope of the whole terrain in degrees, read at every grid point (for a report). */
    fun steepestSlope(d: Data): Float {
        var best = 0.0
        for (iz in 0 until d.resZ) for (ix in 0 until d.resX) {
            val gx = (d.at(ix + 1, iz) - d.at(ix - 1, iz)) / ((if (ix == 0 || ix == d.resX - 1) 1f else 2f) * d.stepX)
            val gz = (d.at(ix, iz + 1) - d.at(ix, iz - 1)) / ((if (iz == 0 || iz == d.resZ - 1) 1f else 2f) * d.stepZ)
            val a = Math.atan(Math.sqrt((gx * gx + gz * gz).toDouble()))
            if (a > best) best = a
        }
        return Math.toDegrees(best).toFloat()
    }

    /**
     * Where a ray ([o] + t * [dir], in the terrain's own metres) first meets the land, as x, y, z; null when it misses.
     * [dir] need not be a unit vector.
     */
    fun raycast(d: Data, o: FloatArray, dir: FloatArray): FloatArray? {
        val lo = floatArrayOf(-d.sizeX / 2f, d.minH() - 0.01f, -d.sizeZ / 2f)
        val hi = floatArrayOf(d.sizeX / 2f, d.maxH() + 0.01f, d.sizeZ / 2f)
        var t0 = 0f
        var t1 = Float.MAX_VALUE
        for (a in 0 until 3) {
            if (Math.abs(dir[a]) < 1e-9f) { if (o[a] < lo[a] || o[a] > hi[a]) return null; continue }
            var ta = (lo[a] - o[a]) / dir[a]
            var tb = (hi[a] - o[a]) / dir[a]
            if (ta > tb) { val x = ta; ta = tb; tb = x }
            if (ta > t0) t0 = ta
            if (tb < t1) t1 = tb
            if (t0 > t1) return null
        }
        val len = Math.sqrt((dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2]).toDouble()).toFloat().takeIf { it > 1e-9f } ?: return null
        val step = Math.min(d.stepX, d.stepZ) * 0.5f / len
        fun above(t: Float) = o[1] + dir[1] * t - heightAt(d, o[0] + dir[0] * t, o[2] + dir[2] * t)
        var prev = t0
        if (above(prev) <= 0f) return floatArrayOf(o[0] + dir[0] * prev, o[1] + dir[1] * prev, o[2] + dir[2] * prev)
        var t = t0 + step
        var guard = 0
        while (t <= t1 + step && guard++ < 100_000) {
            val tt = Math.min(t, t1)
            if (above(tt) <= 0f) {
                var a = prev
                var b = tt
                for (i in 0 until 10) { val m = (a + b) / 2f; if (above(m) > 0f) a = m else b = m }
                val r = (a + b) / 2f
                return floatArrayOf(o[0] + dir[0] * r, o[1] + dir[1] * r, o[2] + dir[2] * r)
            }
            prev = tt
            if (tt >= t1) break
            t += step
        }
        return null
    }

    // ------------------------------------------------------------------------------------------------ brushes

    const val BRUSH_RAISE = 0
    const val BRUSH_LOWER = 1
    const val BRUSH_SMOOTH = 2
    const val BRUSH_FLATTEN = 3
    const val BRUSH_DIG = 4
    const val BRUSH_FILL = 5

    /** The shape of a hole: a flat bottom out to 0.6 of the radius, then a smooth wall. [t] is distance / radius. */
    private fun bowl(t: Float): Float = if (t <= 0.6f) 1f else smooth((1f - t) / 0.4f)

    /**
     * 12.3.0 beta 42: lowers (amount above 0) or raises the ground around (cx, cz). [radius] is in world metres; [scaleX] and
     * [scaleZ] are the size of the object in the scene. Returns the changed points as ix0, iz0, ix1, iz1, or null.
     */
    fun dig(d: Data, cx: Float, cz: Float, radius: Float, amount: Float, scaleX: Float, scaleZ: Float): IntArray? {
        val sx = Math.abs(scaleX)
        val sz = Math.abs(scaleZ)
        if (!(radius > 0f) || amount == 0f || !amount.isFinite() || !cx.isFinite() || !cz.isFinite() || sx == 0f || sz == 0f) return null
        // a hole smaller than a grid square still moves the nearest points
        val r = Math.max(radius, Math.max(d.stepX * sx, d.stepZ * sz))
        val ix0 = Math.max(0, Math.floor(((cx - r / sx) / d.sizeX + 0.5f) * (d.resX - 1).toDouble()).toInt())
        val ix1 = Math.min(d.resX - 1, Math.ceil(((cx + r / sx) / d.sizeX + 0.5f) * (d.resX - 1).toDouble()).toInt())
        val iz0 = Math.max(0, Math.floor(((cz - r / sz) / d.sizeZ + 0.5f) * (d.resZ - 1).toDouble()).toInt())
        val iz1 = Math.min(d.resZ - 1, Math.ceil(((cz + r / sz) / d.sizeZ + 0.5f) * (d.resZ - 1).toDouble()).toInt())
        var changed = false
        for (iz in iz0..iz1) for (ix in ix0..ix1) {
            val dx = ((ix / (d.resX - 1f) - 0.5f) * d.sizeX - cx) * sx
            val dz = ((iz / (d.resZ - 1f) - 0.5f) * d.sizeZ - cz) * sz
            val dist = Math.sqrt((dx * dx + dz * dz).toDouble()).toFloat()
            if (dist >= r) continue
            val i = iz * d.resX + ix
            val old = d.heights[i]
            val now = (old - amount * bowl(dist / r)).coerceIn(-LIMIT_H, LIMIT_H)
            if (now != old) { d.heights[i] = now; changed = true }
        }
        return if (changed) intArrayOf(ix0, iz0, ix1, iz1) else null
    }

    /**
     * Paints on [d] around (cx, cz) (the terrain's own metres): [radius] metres, [strength] 0..1 for one touch. Raise and lower move the
     * ground by up to [strength] x [reach] metres at the centre, smooth pulls each point toward its neighbours, flatten toward [level].
     * The edge of the brush fades out. True when a height changed.
     */
    fun brush(d: Data, kind: Int, cx: Float, cz: Float, radius: Float, strength: Float, reach: Float, level: Float): Boolean {
        if (radius <= 0f || strength <= 0f) return false
        val r = radius
        val ix0 = Math.max(0, Math.floor(((cx - r) / d.sizeX + 0.5f) * (d.resX - 1).toDouble()).toInt())
        val ix1 = Math.min(d.resX - 1, Math.ceil(((cx + r) / d.sizeX + 0.5f) * (d.resX - 1).toDouble()).toInt())
        val iz0 = Math.max(0, Math.floor(((cz - r) / d.sizeZ + 0.5f) * (d.resZ - 1).toDouble()).toInt())
        val iz1 = Math.min(d.resZ - 1, Math.ceil(((cz + r) / d.sizeZ + 0.5f) * (d.resZ - 1).toDouble()).toInt())
        // smoothing reads the heights as they were before this touch
        val before = if (kind == BRUSH_SMOOTH) d.heights.copyOf() else d.heights
        var changed = false
        for (iz in iz0..iz1) for (ix in ix0..ix1) {
            val x = (ix / (d.resX - 1f) - 0.5f) * d.sizeX
            val z = (iz / (d.resZ - 1f) - 0.5f) * d.sizeZ
            val dist = Math.sqrt(((x - cx) * (x - cx) + (z - cz) * (z - cz)).toDouble()).toFloat()
            if (dist >= r) continue
            val w = smooth(1f - dist / r)
            val i = iz * d.resX + ix
            val old = d.heights[i]
            val now = when (kind) {
                BRUSH_RAISE -> old + strength * reach * w
                BRUSH_LOWER -> old - strength * reach * w
                BRUSH_SMOOTH -> {
                    val avg = (at(before, d, ix - 1, iz) + at(before, d, ix + 1, iz) + at(before, d, ix, iz - 1) + at(before, d, ix, iz + 1)) / 4f
                    old + (avg - old) * Math.min(1f, strength * w)
                }
                BRUSH_FLATTEN -> old + (level - old) * Math.min(1f, strength * w)
                BRUSH_DIG -> old - strength * reach * bowl(dist / r)
                BRUSH_FILL -> old + strength * reach * bowl(dist / r)
                else -> old
            }.coerceIn(-LIMIT_H, LIMIT_H)
            if (now != old) { d.heights[i] = now; changed = true }
        }
        return changed
    }

    private fun at(h: FloatArray, d: Data, ix: Int, iz: Int): Float = h[iz.coerceIn(0, d.resZ - 1) * d.resX + ix.coerceIn(0, d.resX - 1)]

    // ------------------------------------------------------------------------------------------------ the model

    /** The points ix0..ix1, iz0..iz1 as one mesh part; the normals read the whole grid, so chunks join without a seam. */
    private fun part(d: Data, ix0: Int, iz0: Int, ix1: Int, iz1: Int): ModelPart {
        val b = PartBuilder(ModelMaterial("terrain", floatArrayOf(d.color[0], d.color[1], d.color[2], 1f), floatArrayOf(0f, 0f, 0f), 0.05f, 8f))
        val sx = d.stepX
        val sz = d.stepZ
        for (iz in iz0..iz1) for (ix in ix0..ix1) {
            val x = (ix / (d.resX - 1f) - 0.5f) * d.sizeX
            val z = (iz / (d.resZ - 1f) - 0.5f) * d.sizeZ
            val dhx = (d.at(ix + 1, iz) - d.at(ix - 1, iz)) / ((if (ix == 0 || ix == d.resX - 1) 1f else 2f) * sx)
            val dhz = (d.at(ix, iz + 1) - d.at(ix, iz - 1)) / ((if (iz == 0 || iz == d.resZ - 1) 1f else 2f) * sz)
            val len = Math.sqrt((dhx * dhx + 1f + dhz * dhz).toDouble()).toFloat()
            // 12.2.0 beta 31: with uv "stretch" the picture covers the whole terrain (0..1), else it repeats every 8 metres
            val u = if (d.uvStretch) ix / (d.resX - 1f) else x / 8f
            val vv = if (d.uvStretch) iz / (d.resZ - 1f) else z / 8f
            b.vertex(x, d.at(ix, iz), z, -dhx / len, 1f / len, -dhz / len, u, vv)
        }
        val w = ix1 - ix0 + 1
        for (iz in 0 until iz1 - iz0) for (ix in 0 until ix1 - ix0) {
            val a = iz * w + ix
            val bb = (iz + 1) * w + ix
            b.tri(a, bb, a + 1)
            b.tri(bb, bb + 1, a + 1)
        }
        return b.build()
    }

    fun chunksX(d: Data): Int = (d.resX - 2) / CHUNK + 1
    fun chunksZ(d: Data): Int = (d.resZ - 2) / CHUNK + 1
    fun chunkCount(d: Data): Int = chunksX(d) * chunksZ(d)

    fun chunkPart(d: Data, c: Int): ModelPart {
        val ix = (c % chunksX(d)) * CHUNK
        val iz = (c / chunksX(d)) * CHUNK
        return part(d, ix, iz, Math.min(ix + CHUNK, d.resX - 1), Math.min(iz + CHUNK, d.resZ - 1))
    }

    fun chunkParts(d: Data): List<ModelPart> = List(chunkCount(d)) { chunkPart(d, it) }

    /** The mesh of a terrain: two triangles for each square of the grid, smooth normals, uv in tiles of 8 metres (or 0..1 with uv stretch). */
    fun toModel(d: Data): ModelData =
        ModelData(if (d.resX * d.resZ <= 65535) listOf(part(d, 0, 0, d.resX - 1, d.resZ - 1)) else chunkParts(d))

    /** One chunk as the lists a physics mesh takes, placed in the world. */
    fun chunkCollision(d: Data, c: Int, pos: FloatArray, scale: FloatArray): Pair<FloatArray, IntArray> {
        val p = chunkPart(d, c)
        val v = FloatArray(p.positions.size) { pos[it % 3] + p.positions[it] * scale[it % 3] }
        val flip = scale[0] * scale[2] < 0f
        val idx = p.indices
        return v to IntArray(idx.size) { idx[if (flip && it % 3 != 0) (if (it % 3 == 1) it + 1 else it - 1) else it] }
    }

    /** The model a terrain file makes; throws a message the scene log shows when the file cannot be used. */
    fun load(path: String, bytes: ByteArray): ModelData {
        val problems = ArrayList<String>()
        val d = parse(path, String(bytes, Charsets.UTF_8), problems)
        return toModel(d ?: throw IllegalArgumentException(problems.firstOrNull() ?: "\"$path\" is not a terrain file"))
    }
}
