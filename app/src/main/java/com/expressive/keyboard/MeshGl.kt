package com.expressive.keyboard

import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** What the GPU view shows. A new object means something changed; the GL thread works out how much of it has to be uploaded. */
internal class MeshGlScene(
    /** The faces that are drawn, in the rest pose. */
    val surface: EditMesh,
    val surfaceWeights: MeshRig.Weights?,
    /** The plain faces, for the picked faces, lines and points. */
    val base: EditMesh,
    val baseWeights: MeshRig.Weights?,
    val tex: MeshTex?,
    val sel: Set<Int>,
    val creases: Array<IntArray?>?,
    val points: IntArray?,
    val pickedPoints: Set<Int>,
    val edges: LongArray?,
    val pickedEdges: Set<Long>
)

/** The pose of one moment: three rows of four numbers for each bone, or for each part. */
internal class MeshGlPose(val bones: Array<FloatArray>?, val parts: Array<FloatArray>?) {
    companion object {
        val REST = MeshGlPose(null, null)
    }
}

/**
 * 12.3.0 beta 18: the model editor's own GPU renderer. The mesh goes straight into vertex buffers (no .glb, no PNG, no model loader):
 *  - a drag that keeps the faces only rewrites the positions and normals
 *  - bones and parts are moved by the vertex shader, so playing a clip uploads nothing
 *  - painting uploads only the rectangle of the picture that changed
 *  - picked faces, sharp edges, edges and points are drawn from their own buffer, moved by the same shader
 *  - the shadow map is drawn again only when the shape, the pose or the light changes, not when the view turns
 * When anything goes wrong it says so through onProblem and the editor falls back to the CPU picture.
 */
internal class MeshGlHost(private val onProblem: (String) -> Unit) : TextureView.SurfaceTextureListener {
    private val thread = HandlerThread("mesh-gl").also { it.start() }
    private val handler = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())

    private class Want(val scene: MeshGlScene, val pose: MeshGlPose, val cam: MeshCam, val light: String, val shadows: Boolean)

    private class Batch(val part: Int, val kind: Int, val first: Int, val count: Int)

    @Volatile private var want: Want? = null
    private val pending = AtomicBoolean(false)

    /** How many frames were drawn: the editor looks at it to see that the GPU view started. */
    @Volatile var frames = 0
        private set

    /** The last words of trouble, or null. */
    @Volatile var problem: String? = null
        private set

    @Volatile private var failed = false
    @Volatile private var released = false

    // the GL thread only
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var surfaceProg: Prog? = null
    private var lineProg: Prog? = null
    private var depthProg: Prog? = null
    private var dynVbo = 0
    private var statVbo = 0
    private var overVbo = 0
    private var paintTex = 0
    private var paintSize = 0
    private var paintCopy: IntArray? = null
    private val camoTex = HashMap<String, Int>()
    private var shadowFbo = 0
    private var shadowTex = 0
    private var shadowDepth = 0
    private var shadowOk = false
    private var maxLine = 1f

    private var built: MeshGlScene? = null
    /** For every drawn corner: the face and the corner of the face, so a drag can rewrite positions without building anything else. */
    private var order = IntArray(0)
    private var batches: List<Batch> = emptyList()
    private var overBatches: List<Batch> = emptyList()
    private var shadowPose: MeshGlPose? = null
    private var shadowFor: MeshGlScene? = null
    private val sunMatrix = FloatArray(16)

    private class Prog(val id: Int) {
        private fun u(n: String) = GLES20.glGetUniformLocation(id, n)
        val viewProj = u("uViewProj")
        val sun = u("uSun")
        val part = u("uPart")
        val bone = u("uBone")
        val skin = u("uSkin")
        val point = u("uPoint")
        val tex = u("uTex")
        val hasTex = u("uHasTex")
        val shadowMap = u("uShadowMap")
        val shadow = u("uShadow")
        val ambient = u("uAmbient")
        val dir0 = u("uDir0")
        val col0 = u("uCol0")
        val dir1 = u("uDir1")
        val col1 = u("uCol1")
        val color = u("uColor")
        val round = u("uRound")
    }

    /** The editor's wish for the next frame. Cheap when nothing changed. */
    fun submit(scene: MeshGlScene, pose: MeshGlPose, cam: MeshCam, light: String, shadows: Boolean) {
        val w = want
        if (w != null && w.scene === scene && w.pose === pose && w.cam == cam && w.light == light && w.shadows == shadows) return
        want = Want(scene, pose, cam, light, shadows)
        requestDraw()
    }

    private fun requestDraw() {
        if (failed || released) return
        if (pending.compareAndSet(false, true)) {
            if (!handler.post { pending.set(false); drawFrame() }) pending.set(false)
        }
    }

    fun release() {
        if (released) return
        released = true
        val latch = CountDownLatch(1)
        if (handler.post { try { stopEgl() } finally { latch.countDown() } }) latch.await(600, TimeUnit.MILLISECONDS)
        thread.quitSafely()
    }

    private fun fail(msg: String) {
        if (failed) return
        failed = true
        problem = msg
        Log.w(TAG, msg)
        main.post { onProblem(msg) }
    }

    // ------------------------------------------------------------------------------------------------ the surface

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        if (released) return
        handler.post { startEgl(st); drawFrame() }
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
        requestDraw()
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        val latch = CountDownLatch(1)
        if (handler.post { try { stopEgl() } finally { latch.countDown() } }) latch.await(600, TimeUnit.MILLISECONDS)
        return true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}

    // ------------------------------------------------------------------------------------------------ EGL

    private fun startEgl(st: SurfaceTexture) {
        if (failed || released) return
        try {
            stopEgl()
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(display != EGL14.EGL_NO_DISPLAY) { "no EGL display" }
            val ver = IntArray(2)
            check(EGL14.eglInitialize(display, ver, 0, ver, 1)) { "eglInitialize failed" }
            var cfg: EGLConfig? = null
            for ((version, bit) in listOf(3 to EGLExt.EGL_OPENGL_ES3_BIT_KHR, 2 to EGL14.EGL_OPENGL_ES2_BIT)) {
                for (depth in intArrayOf(24, 16)) {
                    val attrs = intArrayOf(
                        EGL14.EGL_RENDERABLE_TYPE, bit,
                        EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                        EGL14.EGL_DEPTH_SIZE, depth,
                        EGL14.EGL_NONE
                    )
                    val found = arrayOfNulls<EGLConfig>(1)
                    val n = IntArray(1)
                    if (!EGL14.eglChooseConfig(display, attrs, 0, found, 0, 1, n, 0) || n[0] < 1) continue
                    val c = EGL14.eglCreateContext(display, found[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, version, EGL14.EGL_NONE), 0)
                    if (c != EGL14.EGL_NO_CONTEXT) { context = c; cfg = found[0]; break }
                }
                if (cfg != null) break
            }
            val config = checkNotNull(cfg) { "no OpenGL ES context with a depth buffer" }
            surface = EGL14.eglCreateWindowSurface(display, config, st, intArrayOf(EGL14.EGL_NONE), 0)
            check(surface != EGL14.EGL_NO_SURFACE) { "no EGL surface" }
            check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed" }
            surfaceProg = program(VERT, SURFACE_FRAG)
            lineProg = program(VERT, LINE_FRAG)
            depthProg = program(VERT, DEPTH_FRAG)
            val ids = IntArray(3)
            GLES20.glGenBuffers(3, ids, 0)
            dynVbo = ids[0]; statVbo = ids[1]; overVbo = ids[2]
            val range = FloatArray(2)
            GLES20.glGetFloatv(GLES20.GL_ALIASED_LINE_WIDTH_RANGE, range, 0)
            maxLine = max(1f, range[1])
            makeShadowTarget()
        } catch (t: Throwable) {
            fail("the GPU view could not start (" + (t.message ?: t.javaClass.simpleName) + ")")
            stopEgl()
        }
    }

    private fun stopEgl() {
        try {
            if (display != EGL14.EGL_NO_DISPLAY) {
                // the buffers, textures and programs go with the context
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "egl release", t)
        }
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
        surface = EGL14.EGL_NO_SURFACE
        surfaceProg = null; lineProg = null; depthProg = null
        dynVbo = 0; statVbo = 0; overVbo = 0
        paintTex = 0; paintSize = 0; paintCopy = null
        camoTex.clear()
        shadowFbo = 0; shadowTex = 0; shadowDepth = 0; shadowOk = false
        built = null; order = IntArray(0); batches = emptyList(); overBatches = emptyList()
        shadowPose = null; shadowFor = null
    }

    private fun program(vert: String, frag: String): Prog {
        fun shader(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "shader: " + GLES20.glGetShaderInfoLog(s) }
            return s
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vert))
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, frag))
        for ((i, name) in listOf("aPos", "aNrm", "aColor", "aUv", "aJoint", "aWeight").withIndex()) GLES20.glBindAttribLocation(p, i, name)
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "program: " + GLES20.glGetProgramInfoLog(p) }
        return Prog(p)
    }

    /** A shadow map in the four colour channels, which every phone can do. Without it the view just has no shadow. */
    private fun makeShadowTarget() {
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        shadowTex = id[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, shadowTex)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, SHADOW, SHADOW, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        sampling(GLES20.GL_NEAREST, GLES20.GL_NEAREST, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glGenRenderbuffers(1, id, 0)
        shadowDepth = id[0]
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, shadowDepth)
        GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, GLES20.GL_DEPTH_COMPONENT16, SHADOW, SHADOW)
        GLES20.glGenFramebuffers(1, id, 0)
        shadowFbo = id[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, shadowFbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, shadowTex, 0)
        GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT, GLES20.GL_RENDERBUFFER, shadowDepth)
        shadowOk = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    private fun sampling(min: Int, mag: Int, wrap: Int) {
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, min)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, mag)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap)
    }

    // ------------------------------------------------------------------------------------------------ uploads

    private fun partOf(mesh: EditMesh, part: Int): Int = if (part in mesh.parts.indices) part else 0

    private fun camoOf(mesh: EditMesh, part: Int): MeshMod? = mesh.parts.getOrNull(part)?.mods?.firstOrNull { it.type == "camo" }

    private fun camoKey(m: MeshMod): String = m.colors.joinToString(",") + "|" + m.seed

    /** True when only points moved: the drawn corners, colours, pictures and bones are the same as before. */
    private fun sameShape(a: MeshGlScene, b: MeshGlScene): Boolean {
        val x = a.surface
        val y = b.surface
        if (x.pos.size != y.pos.size || x.faces.size != y.faces.size || x.parts.size != y.parts.size) return false
        if (a.tex?.uv !== b.tex?.uv || a.surfaceWeights !== b.surfaceWeights) return false
        for (i in x.parts.indices) {
            val c = camoOf(x, i)
            val d = camoOf(y, i)
            if (c?.let { camoKey(it) + it.size } != d?.let { camoKey(it) + it.size }) return false
            // the camouflage pattern is laid out by position, so a moved point changes it
            if (c != null && x !== y) return false
        }
        if (x.faces === y.faces) return true
        for (i in x.faces.indices) {
            val f = x.faces[i]
            val g = y.faces[i]
            if (f !== g && (f.color != g.color || f.part != g.part || !f.ids.contentEquals(g.ids))) return false
        }
        return true
    }

    private fun upload(vbo: Int, data: FloatArray, usage: Int) {
        val b = ByteBuffer.allocateDirect(max(4, data.size * 4)).order(ByteOrder.nativeOrder())
        b.asFloatBuffer().put(data)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.size * 4, b, usage)
    }

    /** Position and flat normal of every drawn corner. */
    private fun geometry(mesh: EditMesh): FloatArray {
        val out = FloatArray(order.size / 2 * 6)
        val p = mesh.pos
        var at = 0
        var i = 0
        while (i + 5 < order.size) {
            val f = mesh.faces[order[i]].ids
            val a = f[order[i + 1]] * 3
            val b = f[order[i + 3]] * 3
            val c = f[order[i + 5]] * 3
            val ux = p[b] - p[a]; val uy = p[b + 1] - p[a + 1]; val uz = p[b + 2] - p[a + 2]
            val vx = p[c] - p[a]; val vy = p[c + 1] - p[a + 1]; val vz = p[c + 2] - p[a + 2]
            var nx = uy * vz - uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy - uy * vx
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-12f) { nx /= len; ny /= len; nz /= len } else { nx = 0f; ny = 1f; nz = 0f }
            for (q in intArrayOf(a, b, c)) {
                out[at++] = p[q]; out[at++] = p[q + 1]; out[at++] = p[q + 2]
                out[at++] = nx; out[at++] = ny; out[at++] = nz
            }
            i += 6
        }
        return out
    }

    private fun skinOf(list: FloatList, w: MeshRig.Weights?, mesh: EditMesh, v: Int) {
        if (w != null && w.w.size == mesh.vertexCount * 4) {
            for (k in 0 until 4) list.add(w.joints[v * 4 + k].toFloat())
            for (k in 0 until 4) list.add(w.w[v * 4 + k])
        } else {
            for (k in 0 until 8) list.add(0f)
        }
    }

    private fun buildSurface(s: MeshGlScene) {
        val mesh = s.surface
        val painted = s.tex != null && s.tex.fits(mesh)
        // one draw call for every part and picture
        val groups = LinkedHashMap<Pair<Int, Int>, ArrayList<Int>>()
        for ((fi, f) in mesh.faces.withIndex()) {
            if (f.ids.size < 3) continue
            val pi = partOf(mesh, f.part)
            val kind = if (flatLook) NONE else if (camoOf(mesh, pi) != null) CAMO else if (painted) PAINT else NONE
            groups.getOrPut(pi to kind) { ArrayList() }.add(fi)
        }
        var corners = 0
        for (list in groups.values) for (fi in list) corners += (mesh.faces[fi].ids.size - 2) * 3
        order = IntArray(corners * 2)
        val stat = FloatList(max(64, corners * 13))
        val made = ArrayList<Batch>()
        var at = 0
        for ((key, list) in groups) {
            val pi = key.first
            val kind = key.second
            val camo = if (kind == CAMO) camoOf(mesh, pi) else null
            if (camo != null) loadCamo(camo)
            val first = at / 2
            for (fi in list) {
                val f = mesh.faces[fi]
                val r = (f.color shr 16 and 255) / 255f
                val g = (f.color shr 8 and 255) / 255f
                val b = (f.color and 255) / 255f
                val uv = if (kind == PAINT) s.tex?.uv?.getOrNull(fi) else null
                for (k in 1 until f.ids.size - 1) {
                    val tri = intArrayOf(0, k, k + 1)
                    // the flat normal of the triangle, for laying out the camouflage
                    val a0 = f.ids[0] * 3
                    val a1 = f.ids[k] * 3
                    val a2 = f.ids[k + 1] * 3
                    val p = mesh.pos
                    val ux = p[a1] - p[a0]; val uy = p[a1 + 1] - p[a0 + 1]; val uz = p[a1 + 2] - p[a0 + 2]
                    val vx = p[a2] - p[a0]; val vy = p[a2 + 1] - p[a0 + 1]; val vz = p[a2 + 2] - p[a0 + 2]
                    val nx = uy * vz - uz * vy
                    val ny = uz * vx - ux * vz
                    val nz = ux * vy - uy * vx
                    for (c in tri) {
                        order[at++] = fi
                        order[at++] = c
                        val v = f.ids[c]
                        stat.add(r); stat.add(g); stat.add(b)
                        if (uv != null) { stat.add(uv[c * 2]); stat.add(uv[c * 2 + 1]) }
                        else if (camo != null) MeshCamo.addUv(stat, p[v * 3], p[v * 3 + 1], p[v * 3 + 2], nx, ny, nz, camo.size)
                        else { stat.add(0f); stat.add(0f) }
                        skinOf(stat, s.surfaceWeights, mesh, v)
                    }
                }
            }
            made.add(Batch(pi, kind, first, at / 2 - first))
        }
        batches = made
        upload(statVbo, stat.toArray(), GLES20.GL_STATIC_DRAW)
        upload(dynVbo, geometry(mesh), GLES20.GL_DYNAMIC_DRAW)
    }

    private fun buildOverlay(s: MeshGlScene) {
        val mesh = s.base
        val layers = Array(LAYERS) { LinkedHashMap<Int, FloatList>() }
        fun add(layer: Int, part: Int, v: Int) {
            if (v < 0 || v >= mesh.vertexCount) return
            val list = layers[layer].getOrPut(part) { FloatList() }
            list.add(mesh.pos[v * 3]); list.add(mesh.pos[v * 3 + 1]); list.add(mesh.pos[v * 3 + 2])
            skinOf(list, s.baseWeights, mesh, v)
        }
        // the flat look (Lit off) outlines every face, as the CPU drawing did
        if (flatLook) for (f in mesh.faces) {
            val pi = partOf(mesh, f.part)
            for (k in f.ids.indices) { add(WIRE, pi, f.ids[k]); add(WIRE, pi, f.ids[(k + 1) % f.ids.size]) }
        }
        val creases = s.creases
        if (creases != null) for ((fi, f) in mesh.faces.withIndex()) {
            val cr = creases.getOrNull(fi) ?: continue
            val pi = partOf(mesh, f.part)
            var q = 0
            while (q + 1 < cr.size) { add(CREASE, pi, cr[q]); add(CREASE, pi, cr[q + 1]); q += 2 }
        }
        for (fi in s.sel) {
            val f = mesh.faces.getOrNull(fi) ?: continue
            if (f.ids.size < 3) continue
            val pi = partOf(mesh, f.part)
            for (k in 1 until f.ids.size - 1) { add(SEL_FILL, pi, f.ids[0]); add(SEL_FILL, pi, f.ids[k]); add(SEL_FILL, pi, f.ids[k + 1]) }
            for (k in f.ids.indices) { add(SEL_LINE, pi, f.ids[k]); add(SEL_LINE, pi, f.ids[(k + 1) % f.ids.size]) }
        }
        val partOfPoint = IntArray(mesh.vertexCount)
        for (f in mesh.faces) for (v in f.ids) if (v in partOfPoint.indices) partOfPoint[v] = partOf(mesh, f.part)
        s.edges?.let { edges ->
            for (e in edges) {
                val a = MeshPoints.edgeA(e)
                val b = MeshPoints.edgeB(e)
                if (a !in partOfPoint.indices || b !in partOfPoint.indices) continue
                val layer = if (e in s.pickedEdges) EDGE_ON else EDGE
                add(layer, partOfPoint[a], a); add(layer, partOfPoint[a], b)
            }
        }
        s.points?.let { points ->
            for (v in points) if (v in partOfPoint.indices) add(if (v in s.pickedPoints) POINT_ON else POINT, partOfPoint[v], v)
        }
        val all = FloatList()
        val made = ArrayList<Batch>()
        var count = 0
        for (layer in 0 until LAYERS) for ((part, list) in layers[layer]) {
            val data = list.toArray()
            for (x in data) all.add(x)
            made.add(Batch(part, layer, count, data.size / 11))
            count += data.size / 11
        }
        overBatches = made
        upload(overVbo, all.toArray(), GLES20.GL_DYNAMIC_DRAW)
    }

    private fun loadCamo(m: MeshMod) {
        val key = camoKey(m)
        if (camoTex.containsKey(key)) return
        val png = MeshCamo.png(m)
        val bmp = BitmapFactory.decodeByteArray(png, 0, png.size) ?: return
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        sampling(GLES20.GL_LINEAR_MIPMAP_LINEAR, GLES20.GL_LINEAR, GLES20.GL_REPEAT)
        bmp.recycle()
        camoTex[key] = id[0]
    }

    /** The painted picture: the whole of it once, then only the rectangle that changed (strokes, fills and undo alike). */
    private fun syncPaint(tex: MeshTex) {
        val n = tex.size
        val src = tex.pixels
        if (src.size < n * n) return
        var copy = paintCopy
        var x0 = 0
        var y0 = 0
        var x1 = n - 1
        var y1 = n - 1
        val fresh = copy == null || paintSize != n || paintTex == 0
        if (fresh) {
            copy = src.copyOf()
        } else {
            x0 = n; y0 = n; x1 = -1; y1 = -1
            var i = 0
            for (y in 0 until n) for (x in 0 until n) {
                val c = src[i]
                if (c != copy!![i]) {
                    copy!![i] = c
                    if (x < x0) x0 = x
                    if (x > x1) x1 = x
                    if (y < y0) y0 = y
                    if (y > y1) y1 = y
                }
                i++
            }
            if (x1 < 0) return
        }
        val now = copy ?: return
        val w = x1 - x0 + 1
        val h = y1 - y0 + 1
        val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        for (y in y0..y1) for (x in x0..x1) {
            val c = now[y * n + x]
            buf.put((c shr 16).toByte()); buf.put((c shr 8).toByte()); buf.put(c.toByte()); buf.put((c ushr 24).toByte())
        }
        buf.position(0)
        if (paintTex == 0) {
            val id = IntArray(1)
            GLES20.glGenTextures(1, id, 0)
            paintTex = id[0]
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, paintTex)
        if (fresh) {
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, n, n, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
            sampling(GLES20.GL_LINEAR, GLES20.GL_LINEAR, GLES20.GL_REPEAT)
        } else {
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, x0, y0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        }
        paintCopy = now
        paintSize = n
    }

    private var flatLook = false
    private var builtFlat = false

    private fun sync(w: Want) {
        val s = w.scene
        flatLook = w.light == FLAT
        val old = built
        val tex = s.tex
        if (tex != null && !flatLook) syncPaint(tex)
        if (old === s && builtFlat == flatLook) return
        if (old == null || builtFlat != flatLook || !sameShape(old, s)) buildSurface(s)
        else if (old.surface !== s.surface) upload(dynVbo, geometry(s.surface), GLES20.GL_DYNAMIC_DRAW)
        val overlaySame = old != null && builtFlat == flatLook && old.base === s.base && old.baseWeights === s.baseWeights && old.sel == s.sel && old.creases === s.creases &&
            old.points === s.points && old.pickedPoints == s.pickedPoints && old.edges === s.edges && old.pickedEdges == s.pickedEdges
        if (!overlaySame) buildOverlay(s)
        built = s
        builtFlat = flatLook
    }

    // ------------------------------------------------------------------------------------------------ one frame

    private fun setPose(p: Prog, pose: MeshGlPose, part: Int) {
        val bones = pose.bones
        GLES20.glUniform1f(p.skin, if (bones != null) 1f else 0f)
        GLES20.glUniform4fv(p.part, 3, pose.parts?.getOrNull(part) ?: IDENTITY, 0)
    }

    private fun setBones(p: Prog, pose: MeshGlPose) {
        val bones = pose.bones ?: return
        val n = min(bones.size, MeshRig.MAX_BONES)
        val rows = FloatArray(n * 12)
        for (i in 0 until n) bones[i].copyInto(rows, i * 12, 0, 12)
        if (n > 0) GLES20.glUniform4fv(p.bone, n * 3, rows, 0)
    }

    private fun attr(i: Int, size: Int, stride: Int, offset: Int) {
        GLES20.glEnableVertexAttribArray(i)
        GLES20.glVertexAttribPointer(i, size, GLES20.GL_FLOAT, false, stride, offset)
    }

    private fun bindSurface() {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, dynVbo)
        attr(0, 3, 24, 0)
        attr(1, 3, 24, 12)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, statVbo)
        attr(2, 3, 52, 0)
        attr(3, 2, 52, 12)
        attr(4, 4, 52, 20)
        attr(5, 4, 52, 36)
    }

    private fun drawShadow(w: Want, depth: Prog, dir: FloatArray) {
        val b = w.scene.surface.bounds()
        val extent = max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2])).coerceAtLeast(0.5f)
        val half = extent * 1.2f
        val cx = (b[0] + b[3]) / 2f
        val cy = (b[1] + b[4]) / 2f
        val cz = (b[2] + b[5]) / 2f
        val view = FloatArray(16)
        val proj = FloatArray(16)
        Matrix.setLookAtM(view, 0, cx + dir[0] * half * 2f, cy + dir[1] * half * 2f, cz + dir[2] * half * 2f, cx, cy, cz, 0f, 1f, 0f)
        Matrix.orthoM(proj, 0, -half, half, -half, half, 0.01f, half * 4f)
        Matrix.multiplyMM(sunMatrix, 0, proj, 0, view, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, shadowFbo)
        GLES20.glViewport(0, 0, SHADOW, SHADOW)
        GLES20.glClearColor(1f, 1f, 1f, 1f)
        GLES20.glDepthMask(true)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glUseProgram(depth.id)
        GLES20.glUniformMatrix4fv(depth.viewProj, 1, false, sunMatrix, 0)
        setBones(depth, w.pose)
        bindSurface()
        for (batch in batches) {
            setPose(depth, w.pose, batch.part)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, batch.first, batch.count)
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    private fun drawFrame() {
        if (failed || released) return
        val w = want ?: return
        val main = surfaceProg ?: return
        val line = lineProg ?: return
        val depth = depthProg ?: return
        if (display == EGL14.EGL_NO_DISPLAY || surface == EGL14.EGL_NO_SURFACE) return
        try {
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) { fail("eglMakeCurrent failed"); return }
            val sw = IntArray(1)
            val sh = IntArray(1)
            EGL14.eglQuerySurface(display, surface, EGL14.EGL_WIDTH, sw, 0)
            EGL14.eglQuerySurface(display, surface, EGL14.EGL_HEIGHT, sh, 0)
            val width = max(1, sw[0])
            val height = max(1, sh[0])
            sync(w)

            val cam = w.cam
            val frame = SceneFrame.of(MeshLit.camera(cam, width, height), width.toFloat() / height)

            // the lights: the same numbers as the engine's sun view, the old flat look, or a light at the eye
            var ambient = MeshLit.ambient()
            var dir0 = floatArrayOf(0f, 1f, 0f)
            var col0 = floatArrayOf(0f, 0f, 0f)
            var dir1 = floatArrayOf(0f, 1f, 0f)
            var col1 = floatArrayOf(0f, 0f, 0f)
            when (w.light) {
                MeshLit.SUN -> {
                    val lights = MeshLit.lights(MeshLit.SUN)
                    dir0 = lights[0].vector; col0 = lights[0].color
                    dir1 = lights[1].vector; col1 = lights[1].color
                }
                FLAT -> {
                    ambient = floatArrayOf(0.38f, 0.38f, 0.38f)
                    dir0 = floatArrayOf(0.36f, 0.78f, 0.51f); col0 = floatArrayOf(0.62f, 0.62f, 0.62f)
                }
                else -> {
                    dir0 = floatArrayOf(cos(cam.pitch) * sin(cam.yaw), sin(cam.pitch), cos(cam.pitch) * cos(cam.yaw))
                    col0 = floatArrayOf(0.6f, 0.6f, 0.6f)
                }
            }

            val shadow = w.shadows && w.light == MeshLit.SUN && shadowOk && batches.isNotEmpty()
            if (shadow && (shadowFor !== w.scene || shadowPose !== w.pose)) {
                val old = shadowFor
                // a new scene with the same shape (paint, a new selection) casts the same shadow
                if (old == null || old.surface !== w.scene.surface || shadowPose !== w.pose) drawShadow(w, depth, dir0)
                shadowFor = w.scene
                shadowPose = w.pose
            }
            if (!shadow) { shadowFor = null; shadowPose = null }

            GLES20.glViewport(0, 0, width, height)
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glDepthMask(true)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthFunc(GLES20.GL_LESS)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glEnable(GLES20.GL_CULL_FACE)

            if (batches.isNotEmpty()) {
                GLES20.glUseProgram(main.id)
                GLES20.glUniformMatrix4fv(main.viewProj, 1, false, frame.viewProj, 0)
                GLES20.glUniformMatrix4fv(main.sun, 1, false, sunMatrix, 0)
                GLES20.glUniform3fv(main.ambient, 1, ambient, 0)
                GLES20.glUniform3fv(main.dir0, 1, dir0, 0)
                GLES20.glUniform3fv(main.col0, 1, col0, 0)
                GLES20.glUniform3fv(main.dir1, 1, dir1, 0)
                GLES20.glUniform3fv(main.col1, 1, col1, 0)
                GLES20.glUniform1f(main.shadow, if (shadow) 1f else 0f)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (shadow) shadowTex else 0)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glUniform1i(main.tex, 0)
                GLES20.glUniform1i(main.shadowMap, 1)
                setBones(main, w.pose)
                bindSurface()
                // pushed back a little, so the lines on the surface are not eaten by it
                GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)
                GLES20.glPolygonOffset(1f, 1f)
                for (batch in batches) {
                    val texture = when (batch.kind) {
                        PAINT -> paintTex
                        CAMO -> camoOf(w.scene.surface, batch.part)?.let { camoTex[camoKey(it)] } ?: 0
                        else -> 0
                    }
                    GLES20.glUniform1f(main.hasTex, if (texture != 0) 1f else 0f)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
                    setPose(main, w.pose, batch.part)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLES, batch.first, batch.count)
                }
                GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)
            }

            if (overBatches.isNotEmpty()) {
                GLES20.glUseProgram(line.id)
                GLES20.glUniformMatrix4fv(line.viewProj, 1, false, frame.viewProj, 0)
                setBones(line, w.pose)
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, overVbo)
                for (i in 1..3) GLES20.glDisableVertexAttribArray(i)
                attr(0, 3, 44, 0)
                attr(4, 4, 44, 12)
                attr(5, 4, 44, 28)
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                GLES20.glDepthMask(false)
                GLES20.glDepthFunc(GLES20.GL_LEQUAL)
                for (batch in overBatches) {
                    val kind = batch.kind
                    // creases hide behind nearer faces; picked things and the things a tap can pick stay on top
                    if (kind == CREASE || kind == WIRE) GLES20.glEnable(GLES20.GL_DEPTH_TEST) else GLES20.glDisable(GLES20.GL_DEPTH_TEST)
                    if (kind == SEL_FILL) GLES20.glEnable(GLES20.GL_CULL_FACE) else GLES20.glDisable(GLES20.GL_CULL_FACE)
                    val c = COLORS[kind]
                    GLES20.glUniform4f(line.color, c[0], c[1], c[2], c[3])
                    GLES20.glLineWidth(min(SIZES[kind], maxLine))
                    GLES20.glUniform1f(line.point, SIZES[kind])
                    val points = kind == POINT || kind == POINT_ON
                    GLES20.glUniform1f(line.round, if (points) 1f else 0f)
                    setPose(line, w.pose, batch.part)
                    val mode = if (kind == SEL_FILL) GLES20.GL_TRIANGLES else if (points) GLES20.GL_POINTS else GLES20.GL_LINES
                    GLES20.glDrawArrays(mode, batch.first, batch.count)
                }
                GLES20.glDepthMask(true)
            }

            if (!EGL14.eglSwapBuffers(display, surface)) {
                val err = EGL14.eglGetError()
                if (err == EGL14.EGL_BAD_SURFACE || err == EGL14.EGL_BAD_NATIVE_WINDOW || err == EGL14.EGL_CONTEXT_LOST) return
            }
            frames++
        } catch (t: Throwable) {
            fail("the GPU view stopped (" + (t.message ?: t.javaClass.simpleName) + ")")
        }
    }

    companion object {
        private const val TAG = "MeshGl"

        /** The light name of the flat look (the view with Lit off). */
        const val FLAT = "flat"

        private const val SHADOW = 1024

        private const val NONE = 0
        private const val PAINT = 1
        private const val CAMO = 2

        private const val WIRE = 0
        private const val CREASE = 1
        private const val SEL_FILL = 2
        private const val SEL_LINE = 3
        private const val EDGE = 4
        private const val EDGE_ON = 5
        private const val POINT = 6
        private const val POINT_ON = 7
        private const val LAYERS = 8

        /** Colour with alpha, and line width or point size in pixels, of each overlay layer. */
        private val COLORS = arrayOf(
            floatArrayOf(0f, 0f, 0f, 0.4f),
            floatArrayOf(1f, 1f, 1f, 0.6f),
            floatArrayOf(1f, 0.757f, 0.027f, 0.4f),
            floatArrayOf(1f, 0.757f, 0.027f, 1f),
            floatArrayOf(1f, 1f, 1f, 0.53f),
            floatArrayOf(1f, 0.757f, 0.027f, 1f),
            floatArrayOf(1f, 1f, 1f, 0.8f),
            floatArrayOf(1f, 0.757f, 0.027f, 1f)
        )
        private val SIZES = floatArrayOf(1f, 1.6f, 1f, 3f, 1.5f, 5f, 8f, 18f)

        private val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f)

        /** Moves every corner by its part, or by up to four bones. 96 rows for 32 bones fit in what every OpenGL ES 2 phone has. */
        private const val VERT = """
attribute vec3 aPos;
attribute vec3 aNrm;
attribute vec3 aColor;
attribute vec2 aUv;
attribute vec4 aJoint;
attribute vec4 aWeight;
uniform mat4 uViewProj;
uniform mat4 uSun;
uniform vec4 uPart[3];
uniform vec4 uBone[96];
uniform float uSkin;
uniform float uPoint;
varying vec3 vNormal;
varying vec3 vColor;
varying vec2 vUv;
varying vec4 vSun;
void main() {
  vec4 r0 = uPart[0];
  vec4 r1 = uPart[1];
  vec4 r2 = uPart[2];
  if (uSkin > 0.5) {
    int a = int(aJoint.x) * 3;
    int b = int(aJoint.y) * 3;
    int c = int(aJoint.z) * 3;
    int d = int(aJoint.w) * 3;
    r0 = uBone[a] * aWeight.x + uBone[b] * aWeight.y + uBone[c] * aWeight.z + uBone[d] * aWeight.w;
    r1 = uBone[a + 1] * aWeight.x + uBone[b + 1] * aWeight.y + uBone[c + 1] * aWeight.z + uBone[d + 1] * aWeight.w;
    r2 = uBone[a + 2] * aWeight.x + uBone[b + 2] * aWeight.y + uBone[c + 2] * aWeight.z + uBone[d + 2] * aWeight.w;
  }
  vec4 p = vec4(aPos, 1.0);
  vec4 world = vec4(dot(r0, p), dot(r1, p), dot(r2, p), 1.0);
  vNormal = vec3(dot(r0.xyz, aNrm), dot(r1.xyz, aNrm), dot(r2.xyz, aNrm));
  vColor = aColor;
  vUv = aUv;
  vSun = uSun * world;
  gl_PointSize = uPoint;
  gl_Position = uViewProj * world;
}
"""

        private const val PRECISION = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
"""

        private const val SURFACE_FRAG = PRECISION + """
varying vec3 vNormal;
varying vec3 vColor;
varying vec2 vUv;
varying vec4 vSun;
uniform sampler2D uTex;
uniform sampler2D uShadowMap;
uniform float uHasTex;
uniform float uShadow;
uniform vec3 uAmbient;
uniform vec3 uDir0;
uniform vec3 uCol0;
uniform vec3 uDir1;
uniform vec3 uCol1;
float tap(vec2 at, float z) {
  float d = dot(texture2D(uShadowMap, at), vec4(1.0, 1.0 / 255.0, 1.0 / 65025.0, 1.0 / 16581375.0));
  return z - 0.004 > d ? 1.0 : 0.0;
}
float inSun() {
  vec3 p = vSun.xyz / vSun.w * 0.5 + 0.5;
  if (p.x <= 0.0 || p.x >= 1.0 || p.y <= 0.0 || p.y >= 1.0 || p.z >= 1.0) return 1.0;
  float t = 1.0 / 1024.0;
  float dark = tap(p.xy + vec2(-t, -t) * 0.5, p.z) + tap(p.xy + vec2(t, -t) * 0.5, p.z)
    + tap(p.xy + vec2(-t, t) * 0.5, p.z) + tap(p.xy + vec2(t, t) * 0.5, p.z);
  return 1.0 - 0.6 * dark * 0.25;
}
void main() {
  vec3 base = vColor;
  if (uHasTex > 0.5) {
    vec4 t = texture2D(uTex, vUv);
    base = t.a > 0.001 ? t.rgb / t.a : t.rgb;
  }
  vec3 n = normalize(vNormal);
  float sun = 1.0;
  if (uShadow > 0.5) sun = inSun();
  vec3 lit = uAmbient + uCol0 * max(dot(n, uDir0), 0.0) * sun + uCol1 * max(dot(n, uDir1), 0.0);
  gl_FragColor = vec4(base * lit, 1.0);
}
"""

        private const val DEPTH_FRAG = PRECISION + """
void main() {
  vec4 e = fract(gl_FragCoord.z * vec4(1.0, 255.0, 65025.0, 16581375.0));
  e -= e.yzww * vec4(1.0 / 255.0, 1.0 / 255.0, 1.0 / 255.0, 0.0);
  gl_FragColor = e;
}
"""

        private const val LINE_FRAG = """
precision mediump float;
uniform vec4 uColor;
uniform float uRound;
void main() {
  if (uRound > 0.5) {
    vec2 d = gl_PointCoord - 0.5;
    if (dot(d, d) > 0.25) discard;
  }
  gl_FragColor = vec4(uColor.rgb * uColor.a, uColor.a);
}
"""
    }
}

/**
 * The pictures of a model for a [Scene3dRenderer] that has no overlay layer of its own (the 3D pre-render). Without this, a textured
 * model is drawn black there.
 */
internal class MeshGlPictures(private val read: (String) -> ByteArray?) {
    private val made = HashMap<String, Int>()

    fun bind(spec: GlTexSpec, location: Int, unit: Int) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        val id = made.getOrPut(spec.name) { load(spec) }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glUniform1i(location, unit)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    private fun load(spec: GlTexSpec): Int {
        val bytes = if (spec.src.startsWith("data:")) java.util.Base64.getDecoder().decode(spec.src.substringAfter("base64,")) else read(spec.src)
        val bmp = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } ?: return 0
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        // OpenGL ES 2 can only repeat pictures whose sides are powers of two
        val pot = bmp.width and (bmp.width - 1) == 0 && bmp.height and (bmp.height - 1) == 0
        val wrap = if (pot) spec.wrap.gl else GLES20.GL_CLAMP_TO_EDGE
        val filter = if (spec.nearest) GLES20.GL_NEAREST else GLES20.GL_LINEAR
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, filter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, filter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap)
        bmp.recycle()
        return id[0]
    }
}

/**
 * The GPU view as a layer of the editor. It fills [modifier], draws [scene] in [pose] seen through [cam] and tells [onProblem] (on the UI
 * thread) when the GPU view cannot be used, so the editor can fall back. [onHost] gets the host once, so the editor can see how many frames
 * were drawn.
 */
@Composable
internal fun MeshGlLayer(
    modifier: Modifier,
    scene: MeshGlScene,
    pose: MeshGlPose,
    cam: MeshCam,
    light: String,
    shadows: Boolean,
    onHost: (MeshGlHost) -> Unit,
    onProblem: (String) -> Unit
) {
    val problemNow by rememberUpdatedState(onProblem)
    val host = remember { MeshGlHost { msg -> problemNow(msg) } }
    DisposableEffect(host) {
        onHost(host)
        onDispose { host.release() }
    }
    SideEffect { host.submit(scene, pose, cam, light, shadows) }
    AndroidView(
        factory = { c -> TextureView(c).apply { isOpaque = false; surfaceTextureListener = host } },
        modifier = modifier
    )
}
