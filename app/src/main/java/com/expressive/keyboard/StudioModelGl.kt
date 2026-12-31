package com.expressive.keyboard

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.TextureView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.min

/** The model viewer's GPU picture: a TextureView with its own GL thread that runs the engine's scene renderer. */
internal class ModelGlHost(
    private val spec: SceneSpec,
    private val readBytes: (String) -> ByteArray?,
    private val cacheDir: java.io.File,
    private val onProblem: (String) -> Unit
) : TextureView.SurfaceTextureListener {
    private class Want(val state: SceneState, val cam: ScenePreview.OrbitCamera)

    private val thread = HandlerThread("model-view-gl").also { it.start() }
    private val handler = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val redraw = Runnable { draw() }

    @Volatile private var want: Want? = null
    @Volatile private var released = false

    // the GL thread only
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var renderer: Scene3dRenderer? = null
    private var width = 1
    private var height = 1
    private var failed = false

    fun submit(state: SceneState, cam: ScenePreview.OrbitCamera) {
        want = Want(state, cam)
        post()
    }

    private fun post() {
        if (released) return
        handler.removeCallbacks(redraw)
        handler.post(redraw)
    }

    fun release() {
        if (released) return
        released = true
        handler.removeCallbacks(redraw)
        val latch = CountDownLatch(1)
        if (handler.post { try { stop() } finally { latch.countDown() } }) latch.await(600, TimeUnit.MILLISECONDS)
        thread.quitSafely()
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
        handler.post { width = w; height = h; start(st); draw() }
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
        handler.post { width = w; height = h }
        post()
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        handler.removeCallbacks(redraw)
        val latch = CountDownLatch(1)
        if (handler.post { try { stop() } finally { latch.countDown() } }) latch.await(600, TimeUnit.MILLISECONDS)
        return true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}

    private fun fail(msg: String) {
        failed = true
        main.post { onProblem(msg) }
    }

    private fun start(st: SurfaceTexture) {
        if (released) return
        try {
            stop()
            failed = false
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val ver = IntArray(2)
            check(EGL14.eglInitialize(display, ver, 0, ver, 1)) { "eglInitialize failed" }
            var cfg: EGLConfig? = null
            var glVersion = 2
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
                    if (c != EGL14.EGL_NO_CONTEXT) { context = c; cfg = found[0]; glVersion = version; break }
                }
                if (cfg != null) break
            }
            val config = checkNotNull(cfg) { "no OpenGL ES context" }
            surface = EGL14.eglCreateWindowSurface(display, config, st, intArrayOf(EGL14.EGL_NONE), 0)
            check(surface != EGL14.EGL_NO_SURFACE) { "no EGL surface" }
            check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed" }
            val v = glVersion
            val uintOk = v >= 3 || (GLES20.glGetString(GLES20.GL_EXTENSIONS) ?: "").contains("GL_OES_element_index_uint")
            val driver = GLES20.glGetString(GLES20.GL_RENDERER) ?: "gl"
            val pictures = MeshGlPictures(readBytes)
            renderer = Scene3dRenderer(
                readFile = readBytes,
                stampOf = { 1 },
                report = { msg -> main.post { onProblem(msg) } },
                glVersion = { v },
                uintOk = { uintOk },
                cacheDir = cacheDir,
                driver = { driver },
                fromPack = { _, _ -> null },
                bindTexture = { tex, loc, unit -> pictures.bind(tex, loc, unit) },
                optimize = false,
                asyncLoad = false
            )
        } catch (t: Throwable) {
            fail("The 3D view could not start: " + (t.message ?: t.javaClass.simpleName))
            stop()
        }
    }

    private fun draw() {
        if (released || failed) return
        val r = renderer ?: return
        val w = want ?: return
        try {
            val aspect = width.toFloat() / height.coerceAtLeast(1)
            // a narrow pane steps back so the sides of the model stay in the picture
            val cam = w.cam.copy().also { it.distance = it.distance / min(1f, aspect).coerceAtLeast(0.3f) }.toCamera()
            GLES20.glViewport(0, 0, width, height)
            GLES20.glClearColor(0.19f, 0.20f, 0.24f, 1f)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glDepthMask(true)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            val moving = r.draw(spec, w.state, SceneFrame.of(cam, aspect), true, false, 1000f)
            EGL14.eglSwapBuffers(display, surface)
            if (moving) handler.postDelayed(redraw, 33L)
        } catch (t: Throwable) {
            fail("The 3D view stopped: " + (t.message ?: t.javaClass.simpleName))
        }
    }

    private fun stop() {
        runCatching { renderer?.release() }
        renderer = null
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
        surface = EGL14.EGL_NO_SURFACE
    }
}
