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
import android.util.Log
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

/*
 * 12.2.0 beta 35, PocketLight Model editor: the lit view on the GPU.
 *
 * Beta 34 drew the lit view with the engine's CPU renderer (MeshLit). From beta 35 the view is drawn by the same GL renderer the keyboard
 * and the games use ([Scene3dRenderer]): the mesh is written as the .glb that Save writes ([MeshGlb]), the renderer loads it, and the
 * picture is drawn by the GPU with the sun, the fill light, ambient light and (new) the sun's real-time shadow, so the parts shade each
 * other the way they will in the game.
 *
 * How it is put together:
 *  - A [TextureView] (not a SurfaceView) is the surface, so the editor's grid and reference picture can lie under it and the editor's lines,
 *    handles and picked faces over it, as in the CPU version. It is not opaque: the GL picture is cleared to alpha 0.
 *  - [MeshGlHost] owns a thread of its own with an EGL context (OpenGL ES 3 when the phone has it, else 2) and one [Scene3dRenderer]. The
 *    editor hands it the mesh, the camera, the light and the shadow switch; it draws when something changed. Nothing here runs on the UI thread.
 *  - The camera is [MeshLit.camera], the same one the CPU version used, so the picture lies exactly under the editor's lines and handles.
 *  - If anything goes wrong (no context, a shader that does not compile, a model the renderer refuses) the host says so once through
 *    onProblem and stops drawing; the editor then falls back to the CPU lit picture, so the editor is never left blank.
 *
 * This file was written without a device. It is the part of beta 35 that most needs a test on the phone.
 */
internal class MeshGlHost(private val cacheDir: java.io.File, private val onProblem: (String) -> Unit) : TextureView.SurfaceTextureListener {
    private val thread = HandlerThread("mesh-gl").also { it.start() }
    private val handler = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())

    // what the editor wants: set on the UI thread, read on the GL thread
    @Volatile private var mesh: EditMesh? = null
    @Volatile private var cam: MeshCam = MeshCam()
    @Volatile private var light: String = MeshLit.SUN
    @Volatile private var shadows: Boolean = true
    // 12.2.0 beta 39: the painted picture (the bones are posed by the editor, so only the picture goes in)
    @Volatile private var extras: MeshExtras = MeshExtras.NONE
    private var loadedExtras: MeshExtras? = null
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
    private var glVersion = 2
    private var uintOk = false
    private var depthOk = false
    private var renderer: Scene3dRenderer? = null
    private var bytes: ByteArray? = null
    private var stamp = 0
    private var loaded: EditMesh? = null
    private val spec = SceneSpec(mapOf(OBJECT to SceneModelSpec(FILE, null, "none", 0f, 1f)), SceneState())

    /** The editor's wish for the next frame. Cheap when nothing changed. */
    fun submit(m: EditMesh, c: MeshCam, l: String, s: Boolean, x: MeshExtras = MeshExtras.NONE) {
        if (m === mesh && c == cam && l == light && s == shadows && x === extras) return
        mesh = m; cam = c; light = l; shadows = s; extras = x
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

    private fun chooseConfig(depth: Int, renderable: Int): EGLConfig? {
        val attrs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, renderable,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, depth,
            EGL14.EGL_NONE
        )
        val cfgs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attrs, 0, cfgs, 0, 1, n, 0) || n[0] < 1) return null
        return cfgs[0]
    }

    private fun tryContext(version: Int, renderable: Int): EGLConfig? {
        for (d in intArrayOf(16, 0)) {
            val cfg = chooseConfig(d, renderable) ?: continue
            val ctx = EGL14.eglCreateContext(display, cfg, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, version, EGL14.EGL_NONE), 0)
            if (ctx != EGL14.EGL_NO_CONTEXT) {
                context = ctx
                glVersion = version
                depthOk = d > 0
                return cfg
            }
        }
        return null
    }

    private fun startEgl(st: SurfaceTexture) {
        if (failed || released) return
        try {
            stopEgl()
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(display != EGL14.EGL_NO_DISPLAY) { "no EGL display" }
            val ver = IntArray(2)
            check(EGL14.eglInitialize(display, ver, 0, ver, 1)) { "eglInitialize failed" }
            val cfg = tryContext(3, EGLExt.EGL_OPENGL_ES3_BIT_KHR) ?: tryContext(2, EGL14.EGL_OPENGL_ES2_BIT) ?: throw IllegalStateException("no OpenGL ES context")
            surface = EGL14.eglCreateWindowSurface(display, cfg, st, intArrayOf(EGL14.EGL_NONE), 0)
            check(surface != EGL14.EGL_NO_SURFACE) { "no EGL surface" }
            check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed" }
            uintOk = glVersion >= 3 || (GLES20.glGetString(GLES20.GL_EXTENSIONS) ?: "").contains("GL_OES_element_index_uint")
            GLES20.glDisable(GLES20.GL_DITHER)
            val driver = GLES20.glGetString(GLES20.GL_RENDERER) ?: "gl"
            renderer = Scene3dRenderer(
                readFile = { path -> if (path == FILE) bytes else null },
                stampOf = { stamp },
                report = { msg -> if (msg.contains("model") || msg.contains("shader")) fail(msg) },
                glVersion = { glVersion },
                uintOk = { uintOk },
                cacheDir = cacheDir,
                driver = { driver },
                fromPack = { _, _ -> null },
                bindTexture = { _, _, _ -> },
                optimize = false,
                asyncLoad = false
            )
            Log.i(TAG, "GL view started: OpenGL ES $glVersion, depth buffer $depthOk, $driver")
        } catch (t: Throwable) {
            fail("the GPU view could not start (" + (t.message ?: t.javaClass.simpleName) + ")")
            stopEgl()
        }
    }

    private fun stopEgl() {
        try {
            if (display != EGL14.EGL_NO_DISPLAY && surface != EGL14.EGL_NO_SURFACE && context != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglMakeCurrent(display, surface, surface, context)
                renderer?.release()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "release of the renderer", t)
        }
        renderer = null
        loaded = null
        bytes = null
        try {
            if (display != EGL14.EGL_NO_DISPLAY) {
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
    }

    // ------------------------------------------------------------------------------------------------ one frame

    private fun drawFrame() {
        if (failed || released) return
        val r = renderer ?: return
        val m = mesh ?: return
        if (display == EGL14.EGL_NO_DISPLAY || surface == EGL14.EGL_NO_SURFACE) return
        try {
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) { fail("eglMakeCurrent failed"); return }
            val sw = IntArray(1)
            val sh = IntArray(1)
            EGL14.eglQuerySurface(display, surface, EGL14.EGL_WIDTH, sw, 0)
            EGL14.eglQuerySurface(display, surface, EGL14.EGL_HEIGHT, sh, 0)
            val w = max(1, sw[0])
            val h = max(1, sh[0])
            GLES20.glViewport(0, 0, w, h)
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            if (depthOk) GLES20.glEnable(GLES20.GL_DEPTH_TEST) else GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glDepthMask(true)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or (if (depthOk) GLES20.GL_DEPTH_BUFFER_BIT else 0))
            var drawable = !m.isEmpty()
            val xNow = extras
            if (drawable && (loaded !== m || loadedExtras !== xNow)) {
                // a new mesh: the .glb is written again and the renderer loads it (a new stamp makes it drop the old one)
                try {
                    bytes = MeshGlb.write(m, "lit", xNow)
                    stamp++
                    loaded = m
                    loadedExtras = xNow
                } catch (e: IllegalArgumentException) {
                    drawable = false // no face with an area: nothing to draw
                }
            }
            if (drawable) {
                val camNow = cam
                val lightNow = light
                val sceneCam = MeshLit.camera(camNow, w, h)
                val state = SceneState(sceneCam, MeshLit.ambient(), null, MeshLit.lights(lightNow))
                state.objects[OBJECT] = SceneObject(OBJECT, OBJECT)
                if (shadows && lightNow == MeshLit.SUN && depthOk) {
                    val b = m.bounds()
                    val extent = max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2])).coerceAtLeast(0.5f)
                    // the shadow stays round the model (baked place), so turning the view does not redraw it
                    state.render = SceneRender(
                        shadows = true, shadowStrength = 0.6f, shadowSize = 1024, shadowArea = extent * 2.4f,
                        shadowBaked = true, shadowCenter = listOf((b[0] + b[3]) / 2f, (b[1] + b[4]) / 2f, (b[2] + b[5]) / 2f)
                    )
                }
                val frame = SceneFrame.of(sceneCam, w.toFloat() / h)
                r.draw(spec, state, frame, depthOk, false, 33f)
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
        private const val OBJECT = "mesh"
        private const val FILE = "models/lit.glb"
    }
}

/**
 * The GPU view as a layer of the editor. It fills [modifier], draws [mesh] seen through [cam] and tells [onProblem] (on the UI thread) when
 * the GPU view cannot be used, so the editor can fall back. [onHost] gets the host once, so the editor can see how many frames were drawn.
 */
@Composable
internal fun MeshGlLayer(
    modifier: Modifier,
    mesh: EditMesh,
    cam: MeshCam,
    light: String,
    shadows: Boolean,
    onHost: (MeshGlHost) -> Unit,
    onProblem: (String) -> Unit,
    extras: MeshExtras = MeshExtras.NONE
) {
    val ctx = LocalContext.current
    val problemNow by rememberUpdatedState(onProblem)
    val host = remember { MeshGlHost(ctx.applicationContext.cacheDir) { msg -> problemNow(msg) } }
    DisposableEffect(host) {
        onHost(host)
        onDispose { host.release() }
    }
    SideEffect { host.submit(mesh, cam, light, shadows, extras) }
    AndroidView(
        factory = { c -> TextureView(c).apply { isOpaque = false; surfaceTextureListener = host } },
        modifier = modifier
    )
}
