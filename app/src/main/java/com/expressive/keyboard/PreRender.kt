package com.expressive.keyboard

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/*
 * 12.3.0 beta 17: 3D pre-render. A model of the project is drawn by the GPU with the game's own renderer (Scene3dRenderer), once for
 * each heading, into atlas sprites name_00, name_01, ... Frame 0 faces right and the headings go clockwise, like unit angles in
 * kb.world2d. There is no CPU fallback: without OpenGL this reports an error.
 */
internal object PreRender {
    val DIRECTIONS = listOf(4, 8, 16, 32)
    val VIEWS = listOf("top", "iso")
    private const val FILE = "models/prerender.glb"
    private const val OBJECT = "mesh"
    private const val ISO_PITCH = 0.5236f
    private const val ISO_YAW = 0.7854f
    private const val SUPER = 4

    fun isModel(path: String): Boolean = path.startsWith("models/") &&
        (path.endsWith(".glb") || path.endsWith(".gltf") || path.endsWith(".obj") || MeshJson.isMeshPath(path))

    fun models(stored: String): List<String> =
        runCatching { PluginPackage.list(stored) }.getOrDefault(emptyList()).map { it.path }.filter { isModel(it) }.sorted()

    /** The pictures, frame 0 first. Blocks: call it off the main thread. [front] turns a model that does not face +Z (degrees). */
    fun render(cacheDir: File, stored: String, model: String, directions: Int, size: Int, view: String, front: Int): List<IntArray> {
        require(directions in DIRECTIONS) { "Directions must be one of $DIRECTIONS" }
        require(size in Atlas.SIZES) { "Size must be one of ${Atlas.SIZES}" }
        require(view in VIEWS) { "View must be top or iso" }
        require(isModel(model)) { "Not a model of this project: $model" }
        val file: String
        val bytes: ByteArray
        if (MeshJson.isMeshPath(model)) {
            val text = requireNotNull(PluginPackage.read(stored, model)) { "$model cannot be read" }
            val extras = runCatching { MeshExtras.readFrom(stored, model, text) }.getOrDefault(MeshExtras.NONE)
            bytes = MeshGlb.write(MeshJson.read(text), "prerender", extras)
            file = FILE
        } else {
            bytes = requireNotNull(PluginPackage.bytes(stored, model)) { "$model cannot be read" }
            file = model
        }
        var out: List<IntArray>? = null
        var failure: Throwable? = null
        val thread = Thread({
            try {
                out = onGpu(cacheDir, stored, file, bytes, directions, size, view == "iso", front)
            } catch (t: Throwable) {
                failure = t
            }
        }, "prerender-gl")
        thread.start()
        thread.join(60_000)
        failure?.let { throw IllegalStateException("The GPU render failed: ${it.message ?: it.javaClass.simpleName}") }
        return checkNotNull(out) { "The GPU render took too long" }
    }

    private fun onGpu(
        cacheDir: File, stored: String, file: String, bytes: ByteArray,
        directions: Int, size: Int, iso: Boolean, front: Int
    ): List<IntArray> {
        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var context: EGLContext = EGL14.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        var renderer: Scene3dRenderer? = null
        val side = size * SUPER
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val ver = IntArray(2)
            check(EGL14.eglInitialize(display, ver, 0, ver, 1)) { "eglInitialize failed" }
            var config: EGLConfig? = null
            var glVersion = 2
            for ((version, bit) in listOf(3 to EGLExt.EGL_OPENGL_ES3_BIT_KHR, 2 to EGL14.EGL_OPENGL_ES2_BIT)) {
                val wanted = intArrayOf(
                    EGL14.EGL_RENDERABLE_TYPE, bit, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                    EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_NONE
                )
                val found = arrayOfNulls<EGLConfig>(1)
                val n = IntArray(1)
                if (!EGL14.eglChooseConfig(display, wanted, 0, found, 0, 1, n, 0) || n[0] < 1) continue
                val c = EGL14.eglCreateContext(
                    display, found[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, version, EGL14.EGL_NONE), 0
                )
                if (c != EGL14.EGL_NO_CONTEXT) { context = c; config = found[0]; glVersion = version; break }
            }
            checkNotNull(config) { "no OpenGL ES context" }
            surface = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, side, EGL14.EGL_HEIGHT, side, EGL14.EGL_NONE), 0)
            check(surface != EGL14.EGL_NO_SURFACE) { "no off-screen surface" }
            check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed" }
            val uintOk = glVersion >= 3 || (GLES20.glGetString(GLES20.GL_EXTENSIONS) ?: "").contains("GL_OES_element_index_uint")
            val driver = GLES20.glGetString(GLES20.GL_RENDERER) ?: "gl"
            val problems = ArrayList<String>()
            val pictures = MeshGlPictures { p -> PluginPackage.bytes(stored, p) }
            val r = Scene3dRenderer(
                readFile = { p -> if (p == file) bytes else PluginPackage.bytes(stored, p) },
                stampOf = { 1 },
                report = { msg -> problems.add(msg) },
                glVersion = { glVersion },
                uintOk = { uintOk },
                cacheDir = cacheDir,
                driver = { driver },
                fromPack = { _, _ -> null },
                bindTexture = { tex, loc, unit -> pictures.bind(tex, loc, unit) },
                optimize = false,
                asyncLoad = false
            )
            renderer = r
            // the longest side of the model is 1 unit and its middle is at the origin, so every heading uses the same scale
            val spec = SceneSpec(mapOf(OBJECT to SceneModelSpec(file, null, "center", 1f, 1f)), SceneState())
            val pitch = if (iso) ISO_PITCH else MeshViews.TOP_PITCH
            val yaw = if (iso) ISO_YAW else 0f
            val buf = ByteBuffer.allocateDirect(side * side * 4).order(ByteOrder.nativeOrder())
            val raw = ByteArray(side * side * 4)

            var shrinker: Shrinker? = null

            fun frame(i: Int, half: Float): IntArray {
                val heading = i * 2.0 * Math.PI / directions
                val turn = yaw + atan2(cos(heading), sin(heading) / sin(pitch.toDouble()))
                val cam = MeshLit.camera(MeshCam(yaw = yaw, pitch = pitch, dist = half / 0.4663f, ortho = true), side, side)
                val state = SceneState(cam, MeshLit.ambient(), null, MeshLit.lights(MeshLit.SUN))
                val obj = SceneObject(OBJECT, OBJECT)
                obj.rot = floatArrayOf(0f, Math.toDegrees(turn).toFloat() + front, 0f)
                state.objects[OBJECT] = obj
                state.render = SceneRender(shadows = true, shadowStrength = 0.6f, shadowSize = 1024, shadowArea = 2.4f, shadowCenter = listOf(0f, 0f, 0f))
                GLES20.glViewport(0, 0, side, side)
                GLES20.glClearColor(0f, 0f, 0f, 0f)
                GLES20.glEnable(GLES20.GL_DEPTH_TEST)
                GLES20.glDisable(GLES20.GL_BLEND)
                GLES20.glDepthMask(true)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
                r.draw(spec, state, SceneFrame.of(cam, 1f), true, false, 1000f)
                val small = shrinker ?: Shrinker(side, size).also { shrinker = it }
                if (small.ok) return small.take()
                buf.position(0)
                GLES20.glReadPixels(0, 0, side, side, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
                buf.position(0)
                buf.get(raw)
                return shrink(raw, side, size)
            }

            var half = 0.9f
            val rough = (0 until directions).map { frame(it, half) }
            var extent = 0f
            for (px in rough) for (i in px.indices) {
                if (px[i] ushr 24 <= 16) continue
                extent = max(extent, max(abs(i % size + 0.5f - size / 2f), abs(i / size + 0.5f - size / 2f)) + 0.5f)
            }
            check(extent > 0f) { "nothing was drawn" + (problems.firstOrNull()?.let { ": $it" } ?: "") }
            half = half * extent / (size / 2f) / 0.96f
            return (0 until directions).map { frame(it, half) }
        } finally {
            runCatching { renderer?.release() }
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
        }
    }

    /** 12.3.0 beta 18: the big picture is made small by the GPU ([SUPER] by [SUPER] pixels into one), so only the small one is read back. */
    private class Shrinker(private val side: Int, private val size: Int) {
        private val source: Int
        private val fbo: Int
        private val program: Int
        private val quad: Int
        private val out = ByteBuffer.allocateDirect(size * size * 4).order(ByteOrder.nativeOrder())

        /** False when the phone cannot do it; the CPU then shrinks as before. */
        val ok: Boolean

        init {
            val id = IntArray(3)
            GLES20.glGenTextures(2, id, 0)
            source = id[0]
            val small = id[1]
            for ((tex, w) in listOf(source to side, small to size)) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, w, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            }
            GLES20.glGenFramebuffers(1, id, 0)
            fbo = id[0]
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, small, 0)
            val complete = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)

            program = GLES20.glCreateProgram()
            val vert = "attribute vec2 aPos; void main() { gl_Position = vec4(aPos, 0.0, 1.0); }"
            val frag = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uTex;
void main() {
  vec2 p = floor(gl_FragCoord.xy) * $SUPER.0;
  vec3 rgb = vec3(0.0);
  float a = 0.0;
  for (int j = 0; j < $SUPER; j++) {
    for (int i = 0; i < $SUPER; i++) {
      vec4 c = texture2D(uTex, (p + vec2(float(i), float(j)) + 0.5) / $side.0);
      rgb += c.rgb * c.a;
      a += c.a;
    }
  }
  gl_FragColor = a > 0.0 ? vec4(rgb / a, a / ${SUPER * SUPER}.0) : vec4(0.0);
}
"""
            for ((type, src) in listOf(GLES20.GL_VERTEX_SHADER to vert, GLES20.GL_FRAGMENT_SHADER to frag)) {
                val s = GLES20.glCreateShader(type)
                GLES20.glShaderSource(s, src)
                GLES20.glCompileShader(s)
                GLES20.glAttachShader(program, s)
            }
            GLES20.glBindAttribLocation(program, 0, "aPos")
            GLES20.glLinkProgram(program)
            val linked = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
            ok = complete && linked[0] != 0

            GLES20.glGenBuffers(1, id, 0)
            quad = id[0]
            val corners = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder())
            corners.asFloatBuffer().put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quad)
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, 32, corners, GLES20.GL_STATIC_DRAW)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        }

        /** The picture that is on the surface now, as 0xAARRGGBB, top row first. */
        fun take(): IntArray {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, source)
            GLES20.glCopyTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, 0, 0, side, side)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glViewport(0, 0, size, size)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glUseProgram(program)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uTex"), 0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quad)
            GLES20.glEnableVertexAttribArray(0)
            GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 8, 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            out.position(0)
            GLES20.glReadPixels(0, 0, size, size, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, out)
            GLES20.glDisableVertexAttribArray(0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
            GLES20.glUseProgram(0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            return IntArray(size * size) { at ->
                val o = ((size - 1 - at / size) * size + at % size) * 4
                ((out.get(o + 3).toInt() and 255) shl 24) or ((out.get(o).toInt() and 255) shl 16) or
                    ((out.get(o + 1).toInt() and 255) shl 8) or (out.get(o + 2).toInt() and 255)
            }
        }
    }

    /** RGBA bytes, bottom row first, to a smaller 0xAARRGGBB picture, top row first. */
    private fun shrink(raw: ByteArray, side: Int, size: Int): IntArray {
        val k = side / size
        return IntArray(size * size) { at ->
            var a = 0
            var r = 0
            var g = 0
            var b = 0
            for (j in 0 until k) for (i in 0 until k) {
                val o = ((side - 1 - (at / size * k + j)) * side + at % size * k + i) * 4
                val pa = raw[o + 3].toInt() and 255
                a += pa
                r += (raw[o].toInt() and 255) * pa
                g += (raw[o + 1].toInt() and 255) * pa
                b += (raw[o + 2].toInt() and 255) * pa
            }
            if (a == 0) 0 else ((a / (k * k)) shl 24) or ((r / a) shl 16) or ((g / a) shl 8) or (b / a)
        }
    }

    /** Writes the frames as sprites base_00.. in neighbouring cells of the sheet and packs it. Returns the project. */
    fun intoAtlas(stored: String, base: String, frames: List<IntArray>, size: Int): String {
        require(Atlas.cleanName(base) != null && base.length <= 29 && base != "sheet") { "Use a name of 1 to 29 letters, digits, _ or -" }
        val names = frames.indices.map { base + "_" + it.toString().padStart(2, '0') }
        val frameName = Regex(Regex.escape(base) + "_\\d\\d")
        var next = stored
        // frames of an earlier render with more headings
        for (old in Atlas.names(stored)) if (frameName.matches(old) && old !in names) next = PluginPackage.remove(next, Atlas.path(old))
        require((Atlas.names(next).toSet() + names).size <= Atlas.MAX_SPRITES) { "A project holds ${Atlas.MAX_SPRITES} sprites" }
        next = PluginPackage.putAll(next, names.mapIndexed { i, n ->
            val sprite = AtlasSprite(size, mutableListOf(AtlasLayer("shadow", IntArray(size * size)), AtlasLayer("body", frames[i])))
            Atlas.path(n) to Atlas.encode(sprite).toByteArray(Charsets.UTF_8)
        })
        val have = Atlas.names(next)
        val order = Atlas.packed(next).map { if (it in names || it !in have) "" else it }.toMutableList()
        var at = 0
        while (!names.indices.all { order.getOrElse(at + it) { "" }.isEmpty() }) at++
        while (order.size < at + names.size) order.add("")
        names.forEachIndexed { i, n -> order[at + i] = n }
        next = PluginPackage.putAll(next, listOf(Atlas.SHEET_JSON to JSONObject().put("order", JSONArray(order)).toString().toByteArray(Charsets.UTF_8)))
        return Atlas.pack(next).stored
    }
}
