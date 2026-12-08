package com.expressive.keyboard

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * The Plugin Studio viewport: draws a plugin's 3D scene (the same SceneState the keyboard draws) on the CPU, into a small
 * picture, so that the editor can show it, orbit around it and tell which object was tapped.
 * It is a preview, not the real renderer: pictures (textures) and shaders are not drawn, lighting is simple.
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
object ScenePreview {
    class Frame(
        val w: Int, val h: Int,
        /** ARGB */
        val pixels: IntArray,
        /** per pixel: 0 = background, otherwise 1 + the index of the object in [ids] */
        val owner: IntArray,
        val ids: List<String>,
        val triangles: Int,
        val drawn: Int
    ) {
        /** The id of the object under a pixel, or null. */
        fun pick(x: Int, y: Int): String? {
            if (x < 0 || y < 0 || x >= w || y >= h) return null
            val o = owner[y * w + x]
            return if (o > 0) ids[o - 1] else null
        }
    }

    /** Models by the names a scene uses; loads each one once. */
    class ModelCache(private val spec: SceneSpec, private val readBytes: (String) -> ByteArray?) {
        private val loaded = HashMap<String, ModelData?>()
        val problems = LinkedHashSet<String>()
        private val unit: ModelData by lazy { Primitives.cube() }

        @Synchronized
        fun get(name: String): ModelData? {
            if (loaded.containsKey(name)) return loaded[name]
            val ms = spec.models[name]
            val data: ModelData? = try {
                when {
                    ms != null -> ModelLoader.loadSpec(ms, readBytes)
                    name in Primitives.NAMES -> Primitives.byName(name)
                    else -> { problems += "model \"$name\" is not declared in models: { … }"; null }
                }
            } catch (e: Exception) {
                problems += "model \"$name\": ${e.message}"
                null
            }
            loaded[name] = data
            return data
        }

        @Synchronized fun problemList(): List<String> = problems.toList()

        /** The animation clips of a model that is already loaded (never loads one: the screen thread asks this). */
        @Synchronized fun clipsOf(name: String): Map<String, AnimClip> = loaded[name]?.clips ?: emptyMap()

        /** True when something in [state] plays an animation right now, so the preview must be drawn again. */
        fun isAnimating(state: SceneState, nowNs: Long): Boolean =
            state.objects.values.any { it.visible && it.anim.isMoving(nowNs, clipsOf(it.model)) }

        /** What is drawn for a model that could not be loaded. */
        fun placeholder(): ModelData = unit
    }

    /** A camera that orbits a point: drag turns it, pinch changes the distance. */
    class OrbitCamera(
        var target: FloatArray = floatArrayOf(0f, 0f, 0f),
        var distance: Float = 6f,
        /** degrees: 0 looks from +Z toward the target */
        var yaw: Float = 30f,
        var pitch: Float = 25f,
        var fov: Float = 50f
    ) {
        fun copy() = OrbitCamera(target.copyOf(), distance, yaw, pitch, fov)

        fun toCamera(): SceneCamera {
            val y = Math.toRadians(yaw.toDouble())
            val p = Math.toRadians(pitch.toDouble())
            val pos = floatArrayOf(
                target[0] + distance * (sin(y) * cos(p)).toFloat(),
                target[1] + distance * sin(p).toFloat(),
                target[2] + distance * (cos(y) * cos(p)).toFloat()
            )
            return SceneCamera(pos = pos, fov = fov, near = max(distance / 200f, 0.001f), far = max(distance * 200f, 10f), target = target.copyOf())
        }

        fun turn(dxDeg: Float, dyDeg: Float) {
            yaw -= dxDeg
            pitch = (pitch + dyDeg).coerceIn(-85f, 85f)
        }

        /** Looks around from where the camera stands: the point it looks at moves, the camera does not. */
        fun look(dxDeg: Float, dyDeg: Float) {
            val from = toCamera().pos
            turn(dxDeg, dyDeg)
            val now = toCamera().pos
            for (a in 0 until 3) target[a] += from[a] - now[a]
        }

        fun zoom(factor: Float) {
            distance = (distance / factor).coerceIn(0.05f, 100_000f)
        }

        /**
         * Flies: the camera and the point it looks at move together. [forward] goes along the view, [right] sideways, [up] straight up (each
         * -1..1); [dt] is the time in seconds. The speed follows the distance to the target, so it suits a small scene and a big one.
         */
        fun fly(forward: Float, right: Float, up: Float, dt: Float) {
            val y = Math.toRadians(yaw.toDouble())
            val p = Math.toRadians(pitch.toDouble())
            val fx = (-sin(y) * cos(p)).toFloat()
            val fy = (-sin(p)).toFloat()
            val fz = (-cos(y) * cos(p)).toFloat()
            val rx = cos(y).toFloat()
            val rz = (-sin(y)).toFloat()
            val speed = distance * 0.9f * dt
            target[0] += (fx * forward + rx * right) * speed
            target[1] += (fy * forward + up) * speed
            target[2] += (fz * forward + rz * right) * speed
        }
    }

    /** minX, minY, minZ, maxX, maxY, maxZ of one object in the world (the box of its model, turned and scaled). */
    fun objectBox(o: SceneObject, cache: ModelCache): FloatArray {
        val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        val tmp = FloatArray(3)
        val mb = (cache.get(o.model) ?: cache.placeholder()).bounds()
        val m = Mat4.trs(o.pos, o.rot, o.scale)
        for (i in 0 until 8) {
            Mat4.transformPoint(m, if (i and 1 == 0) mb[0] else mb[3], if (i and 2 == 0) mb[1] else mb[4], if (i and 4 == 0) mb[2] else mb[5], tmp, 0)
            for (a in 0 until 3) { b[a] = min(b[a], tmp[a]); b[3 + a] = max(b[3 + a], tmp[a]) }
        }
        return b
    }

    /** minX, minY, minZ, maxX, maxY, maxZ of everything visible, or null for an empty scene. */
    fun bounds(state: SceneState, cache: ModelCache): FloatArray? {
        val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        var any = false
        val tmp = FloatArray(3)
        for (o in state.objects.values) {
            if (!o.visible) continue
            val mb = (cache.get(o.model) ?: cache.placeholder()).bounds()
            val m = Mat4.trs(o.pos, o.rot, o.scale)
            for (i in 0 until 8) {
                Mat4.transformPoint(m, if (i and 1 == 0) mb[0] else mb[3], if (i and 2 == 0) mb[1] else mb[4], if (i and 4 == 0) mb[2] else mb[5], tmp, 0)
                for (a in 0 until 3) { b[a] = min(b[a], tmp[a]); b[3 + a] = max(b[3 + a], tmp[a]) }
            }
            any = true
        }
        return if (any) b else null
    }

    /** A camera that sees the whole scene. */
    fun frameAll(state: SceneState, cache: ModelCache, keep: OrbitCamera = OrbitCamera()): OrbitCamera {
        val b = bounds(state, cache) ?: return keep.copy().also { it.target = floatArrayOf(0f, 0f, 0f); it.distance = 6f }
        val c = floatArrayOf((b[0] + b[3]) / 2f, (b[1] + b[4]) / 2f, (b[2] + b[5]) / 2f)
        val r = max(0.05f, 0.5f * sqrt((b[3] - b[0]).let { it * it } + (b[4] - b[1]).let { it * it } + (b[5] - b[2]).let { it * it }))
        val cam = keep.copy()
        cam.target = c
        cam.distance = (r / sin(Math.toRadians(cam.fov / 2.0)).toFloat()) * 1.05f
        return cam
    }

    fun render(
        state: SceneState, cache: ModelCache, cam: SceneCamera, w: Int, h: Int,
        selectedId: String? = null, maxTriangles: Int = 45_000
    ): Frame {
        val pixels = IntArray(w * h)
        val owner = IntArray(w * h)
        val depth = FloatArray(w * h) { Float.MAX_VALUE }
        val bgTop = state.fog?.color?.let { pack(it[0], it[1], it[2]) } ?: 0xFF20242B.toInt()
        val bgBottom = state.fog?.color?.let { pack(it[0], it[1], it[2]) } ?: 0xFF3A4150.toInt()
        for (y in 0 until h) {
            val t = y / (h - 1f).coerceAtLeast(1f)
            val c = lerpColor(bgTop, bgBottom, t)
            java.util.Arrays.fill(pixels, y * w, y * w + w, c)
        }
        val frame = SceneFrame.of(cam, w.toFloat() / h)
        val vp = frame.viewProj
        val now = SceneClock.nowNs()
        val objs = state.objects.values.filter { it.visible }
        val ids = objs.map { it.id }

        var total = 0
        val models = objs.map { cache.get(it.model) ?: cache.placeholder() }
        for (m in models) total += m.triangleCount
        val stride = if (total > maxTriangles) ceil(total / maxTriangles.toDouble()).toInt() else 1

        // lights: with none given, a soft light from the camera's side keeps the shapes readable
        val dirs = ArrayList<FloatArray>()
        val dirCols = ArrayList<FloatArray>()
        val pts = ArrayList<FloatArray>()
        val ptCols = ArrayList<FloatArray>()
        for (l in state.lights) {
            if (l.directional) { dirs += Mat4.normalize(l.vector); dirCols += l.color } else { pts += l.vector; ptCols += l.color }
        }
        if (dirs.isEmpty() && pts.isEmpty()) {
            dirs += Mat4.normalize(floatArrayOf(-frame.forward[0] + 0.3f, -frame.forward[1] + 0.6f, -frame.forward[2] + 0.2f))
            dirCols += floatArrayOf(0.9f, 0.9f, 0.9f)
        }
        val amb = if (state.lights.isEmpty()) floatArrayOf(0.35f, 0.35f, 0.38f) else state.ambient
        val fog = state.fog

        var drawn = 0
        val clip = FloatArray(4)
        for ((oi, o) in objs.withIndex()) {
            val model = models[oi]
            val m = Mat4.trs(o.pos, o.rot, o.scale)
            val mvp = Mat4.multiply(vp, m)
            val nm = Mat4.normalMatrix(m)
            val selected = o.id == selectedId
            // a model with a skeleton is moved by the clip it plays and the joint poses of the mod, as on the keyboard
            val sk = model.skeleton
            val palette = if (sk != null && model.parts.any { it.skinned }) Skinning.palette(sk, model.clips, o.anim, o.pose, now) else null
            for (part in model.parts) {
                val n = part.vertexCount
                if (n == 0) continue
                var partPos = part.positions
                var partNor = part.normals
                if (palette != null && part.skinned) {
                    partPos = FloatArray(n * 3)
                    partNor = FloatArray(n * 3)
                    Skinning.skinPart(part, palette, partPos, partNor)
                }
                val base = o.material.color ?: part.material?.color ?: floatArrayOf(1f, 1f, 1f, 1f)
                val unlit = o.material.unlit == true
                val emissive = o.material.emissive ?: part.material?.emissive ?: floatArrayOf(0f, 0f, 0f)
                // per vertex: clip x y z w, then lit colour r g b
                val vx = FloatArray(n * 7)
                val wn = FloatArray(3)
                val world = FloatArray(3)
                for (i in 0 until n) {
                    val px = partPos[i * 3]; val py = partPos[i * 3 + 1]; val pz = partPos[i * 3 + 2]
                    clip[0] = mvp[0] * px + mvp[4] * py + mvp[8] * pz + mvp[12]
                    clip[1] = mvp[1] * px + mvp[5] * py + mvp[9] * pz + mvp[13]
                    clip[2] = mvp[2] * px + mvp[6] * py + mvp[10] * pz + mvp[14]
                    clip[3] = mvp[3] * px + mvp[7] * py + mvp[11] * pz + mvp[15]
                    val o7 = i * 7
                    vx[o7] = clip[0]; vx[o7 + 1] = clip[1]; vx[o7 + 2] = clip[2]; vx[o7 + 3] = clip[3]
                    ModelData.applyNormal(nm, partNor, i * 3, wn, 0)
                    // the normal is turned toward the viewer, so that back faces are lit too (the preview draws both sides)
                    Mat4.transformPoint(m, px, py, pz, world, 0)
                    var lr: Float; var lg: Float; var lb: Float
                    if (unlit) { lr = 1f; lg = 1f; lb = 1f }
                    else {
                        val toEye0 = frame.pos[0] - world[0]; val toEye1 = frame.pos[1] - world[1]; val toEye2 = frame.pos[2] - world[2]
                        val facing = if (wn[0] * toEye0 + wn[1] * toEye1 + wn[2] * toEye2 < 0f) -1f else 1f
                        lr = amb[0]; lg = amb[1]; lb = amb[2]
                        for (k in dirs.indices) {
                            val d = max(0f, facing * (wn[0] * dirs[k][0] + wn[1] * dirs[k][1] + wn[2] * dirs[k][2]))
                            lr += dirCols[k][0] * d; lg += dirCols[k][1] * d; lb += dirCols[k][2] * d
                        }
                        for (k in pts.indices) {
                            val lx = pts[k][0] - world[0]; val ly = pts[k][1] - world[1]; val lz = pts[k][2] - world[2]
                            val dist = sqrt(lx * lx + ly * ly + lz * lz).coerceAtLeast(1e-4f)
                            val nd = max(0f, facing * (wn[0] * lx + wn[1] * ly + wn[2] * lz) / dist)
                            val att = 1f / (1f + 0.05f * dist * dist)
                            lr += ptCols[k][0] * nd * att; lg += ptCols[k][1] * nd * att; lb += ptCols[k][2] * nd * att
                        }
                    }
                    var r = (base[0] * lr + emissive[0]).coerceIn(0f, 1f)
                    var g = (base[1] * lg + emissive[1]).coerceIn(0f, 1f)
                    var b = (base[2] * lb + emissive[2]).coerceIn(0f, 1f)
                    if (selected) { r = r * 0.8f + 0.2f; g = g * 0.8f + 0.1f }
                    if (fog != null) {
                        val dx = frame.pos[0] - world[0]; val dy = frame.pos[1] - world[1]; val dz = frame.pos[2] - world[2]
                        val k = (1f - exp(-fog.density * sqrt(dx * dx + dy * dy + dz * dz))).coerceIn(0f, 1f)
                        r = r * (1f - k) + fog.color[0] * k; g = g * (1f - k) + fog.color[1] * k; b = b * (1f - k) + fog.color[2] * k
                    }
                    vx[o7 + 4] = r; vx[o7 + 5] = g; vx[o7 + 6] = b
                }
                val idx = part.indices
                var t = 0
                val tri = FloatArray(7 * 3)
                val tris = idx.size / 3
                var ti = 0
                while (ti < tris) {
                    t = ti * 3
                    ti += stride
                    val a = idx[t]; val b2 = idx[t + 1]; val c2 = idx[t + 2]
                    System.arraycopy(vx, a * 7, tri, 0, 7)
                    System.arraycopy(vx, b2 * 7, tri, 7, 7)
                    System.arraycopy(vx, c2 * 7, tri, 14, 7)
                    drawn += drawTriangle(tri, w, h, pixels, depth, owner, oi + 1)
                }
            }
        }
        // outline of the selected object
        val sel = if (selectedId == null) -1 else ids.indexOf(selectedId)
        if (sel >= 0) {
            val mark = sel + 1
            val edge = ArrayList<Int>()
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                if (owner[i] != mark) continue
                val border = x == 0 || y == 0 || x == w - 1 || y == h - 1 ||
                    owner[i - 1] != mark || owner[i + 1] != mark || owner[i - w] != mark || owner[i + w] != mark
                if (border) edge += i
            }
            for (i in edge) pixels[i] = 0xFFFFA726.toInt()
        }
        return Frame(w, h, pixels, owner, ids, total, drawn)
    }

    /** Draws one triangle (7 numbers per corner: clip x y z w, then r g b). Returns 1 if anything was drawn. */
    private fun drawTriangle(tri: FloatArray, w: Int, h: Int, pixels: IntArray, depth: FloatArray, owner: IntArray, mark: Int): Int {
        // near plane: z + w must be > 0 (OpenGL clip space)
        val insideCount = (if (tri[2] + tri[3] > 1e-5f) 1 else 0) + (if (tri[9] + tri[10] > 1e-5f) 1 else 0) + (if (tri[16] + tri[17] > 1e-5f) 1 else 0)
        if (insideCount == 0) return 0
        if (insideCount == 3) return raster(tri, 0, 7, 14, w, h, pixels, depth, owner, mark)
        // clip against the near plane, giving 3 or 4 corners
        val poly = ArrayList<FloatArray>(4)
        for (i in 0 until 3) {
            val a = i * 7
            val b = ((i + 1) % 3) * 7
            val da = tri[a + 2] + tri[a + 3]
            val db = tri[b + 2] + tri[b + 3]
            if (da > 1e-5f) poly += tri.copyOfRange(a, a + 7)
            if ((da > 1e-5f) != (db > 1e-5f)) {
                val t = (1e-5f - da) / (db - da)
                poly += FloatArray(7) { k -> tri[a + k] + (tri[b + k] - tri[a + k]) * t }
            }
        }
        if (poly.size < 3) return 0
        var any = 0
        for (k in 1 until poly.size - 1) {
            val buf = FloatArray(21)
            System.arraycopy(poly[0], 0, buf, 0, 7)
            System.arraycopy(poly[k], 0, buf, 7, 7)
            System.arraycopy(poly[k + 1], 0, buf, 14, 7)
            any = any or raster(buf, 0, 7, 14, w, h, pixels, depth, owner, mark)
        }
        return any
    }

    private fun raster(t: FloatArray, a: Int, b: Int, c: Int, w: Int, h: Int, pixels: IntArray, depth: FloatArray, owner: IntArray, mark: Int): Int {
        val iwa = 1f / t[a + 3]; val iwb = 1f / t[b + 3]; val iwc = 1f / t[c + 3]
        val ax = (t[a] * iwa * 0.5f + 0.5f) * w; val ay = (0.5f - t[a + 1] * iwa * 0.5f) * h; val az = t[a + 2] * iwa
        val bx = (t[b] * iwb * 0.5f + 0.5f) * w; val by = (0.5f - t[b + 1] * iwb * 0.5f) * h; val bz = t[b + 2] * iwb
        val cx = (t[c] * iwc * 0.5f + 0.5f) * w; val cy = (0.5f - t[c + 1] * iwc * 0.5f) * h; val cz = t[c + 2] * iwc
        val area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
        if (abs(area) < 1e-6f) return 0
        val minX = max(0, floor(min(ax, min(bx, cx))).toInt())
        val maxX = min(w - 1, ceil(max(ax, max(bx, cx))).toInt())
        val minY = max(0, floor(min(ay, min(by, cy))).toInt())
        val maxY = min(h - 1, ceil(max(ay, max(by, cy))).toInt())
        if (minX > maxX || minY > maxY) return 0
        val inv = 1f / area
        var did = 0
        for (y in minY..maxY) {
            val py = y + 0.5f
            for (x in minX..maxX) {
                val px = x + 0.5f
                val w0 = ((bx - px) * (cy - py) - (by - py) * (cx - px)) * inv
                val w1 = ((cx - px) * (ay - py) - (cy - py) * (ax - px)) * inv
                val w2 = 1f - w0 - w1
                if (w0 < 0f || w1 < 0f || w2 < 0f) continue
                val z = w0 * az + w1 * bz + w2 * cz
                val i = y * w + x
                if (z >= depth[i] || z < -1f) continue
                depth[i] = z
                val r = w0 * t[a + 4] + w1 * t[b + 4] + w2 * t[c + 4]
                val g = w0 * t[a + 5] + w1 * t[b + 5] + w2 * t[c + 5]
                val bl = w0 * t[a + 6] + w1 * t[b + 6] + w2 * t[c + 6]
                pixels[i] = pack(r, g, bl)
                owner[i] = mark
                did = 1
            }
        }
        return did
    }

    private fun pack(r: Float, g: Float, b: Float): Int =
        (0xFF shl 24) or ((r.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 16) or ((g.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 8) or (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    private fun lerpColor(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = ((a shr s and 0xFF) + ((b shr s and 0xFF) - (a shr s and 0xFF)) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

}
