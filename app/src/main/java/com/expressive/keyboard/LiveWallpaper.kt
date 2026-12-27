package com.expressive.keyboard

import android.os.SystemClock
import android.os.HandlerThread
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Live wallpaper: a muted looping video behind the keyboard keys or behind the Settings pages.
 * Plain MediaPlayer + TextureView, so it works on every Android version. The clip is copied into the app's private
 * storage when picked, and it pauses whenever the window is hidden, so a closed keyboard costs nothing.
 */
internal object LiveWallpaper {
    private const val MAX_BYTES = 60L * 1024 * 1024

    fun file(context: Context, target: String) = File(context.filesDir, "live_$target.mp4")

    fun remove(context: Context, target: String) {
        file(context, target).delete()
    }

    /** Copies the picked clip and checks that it really has a video track. Returns false if it does not work. */
    fun import(context: Context, uri: Uri, target: String): Boolean = runCatching {
        val dest = file(context, target)
        val tmp = File(dest.parentFile, dest.name + ".tmp")
        var total = 0L
        context.contentResolver.openInputStream(uri)?.use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_BYTES) { tmp.delete(); return false }
                    out.write(buf, 0, n)
                }
            }
        } ?: return false
        val mmr = MediaMetadataRetriever()
        val hasVideo = try {
            mmr.setDataSource(tmp.absolutePath)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
        } finally {
            runCatching { mmr.release() }
        }
        if (!hasVideo) { tmp.delete(); return false }
        dest.delete()
        tmp.renameTo(dest)
    }.getOrDefault(false)

    /** Runs [import] off the main thread and reports back on it. */
    fun importAsync(context: Context, uri: Uri, target: String, done: (Boolean) -> Unit) {
        val app = context.applicationContext
        Thread {
            val ok = import(app, uri, target)
            Handler(Looper.getMainLooper()).post { done(ok) }
        }.start()
    }
}

/** A looping muted video that fills its bounds like "cover". [version] restarts it when the clip is replaced. */
@Composable
internal fun LiveWallpaperView(
    file: File,
    version: Long,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
    scrim: Color = Color.Transparent,
    blurDp: Float = 0f,
    frostKeys: Boolean = false,
    backBlurDp: Float = 0f
) {
    Box(modifier) {
        // the blurred and the plain view are set up differently, so switching between them makes a new one
        key(blurDp > 0f) {
            AndroidView(
                modifier = Modifier.matchParentSize().graphicsLayer { this.alpha = alpha },
                factory = { ctx -> LiveVideoView(ctx).also { it.blurDp = blurDp; it.backDp = backBlurDp; it.frost = frostKeys; it.setClip(file.absolutePath, version) } },
                update = { it.blurDp = blurDp; it.backDp = backBlurDp; it.frost = frostKeys; it.setClip(file.absolutePath, version) },
                onRelease = { it.shutDown() }
            )
        }
        if (scrim.alpha > 0f) Box(Modifier.matchParentSize().background(scrim))
    }
}

internal class LiveVideoView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    // 12.2.1 beta 18: the player lives on its own thread, opening a video froze the main thread for 333 ms
    private var player: MediaPlayer? = null   // video thread only
    private var prepared = false              // video thread only
    @Volatile private var generation = 0
    private var surface: Surface? = null
    private var path: String? = null
    private var version = -1L
    private var videoW = 0
    private var videoH = 0
    @Volatile private var windowShown = true
    private var pipe: VideoBlurPipe? = null
    var blurDp = 0f
        set(value) {
            field = value
            if (value > 0f) pipe?.strength = value
        }

    var backDp = 0f
        set(value) {
            field = value
            pipe?.back = value
        }

    var frost = false
        set(value) {
            if (field == value) return
            field = value
            pipe?.frost = value
            if (!value) FrostKeys.live = false
        }

    init {
        surfaceTextureListener = this
        isOpaque = false
    }

    fun setClip(newPath: String, newVersion: Long) {
        if (newPath == path && newVersion == version) return
        path = newPath
        version = newVersion
        if (surface != null) start()
    }

    private fun start() {
        stop()
        val p = path ?: return
        val s = surface ?: return
        // battery saver: the clip does not play, the normal background shows instead
        val power = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        if (power?.isPowerSaveMode == true) return
        val gen = generation
        video.post {
            if (gen != generation) return@post
            runCatching {
                val began = SystemClock.uptimeMillis()
                val mp = MediaPlayer()
                player = mp
                mp.setDataSource(p)
                mp.setSurface(s)
                mp.isLooping = true
                mp.setVolume(0f, 0f)
                mp.setOnVideoSizeChangedListener { _, w, h ->
                    main.post { if (gen == generation) { videoW = w; videoH = h; pipe?.video(w, h); applyCover() } }
                }
                mp.setOnPreparedListener { m ->
                    if (player !== m) return@setOnPreparedListener
                    prepared = true
                    openLine = "Video open: ${SystemClock.uptimeMillis() - began} ms, off the main thread"
                    if (windowShown) runCatching { m.start() }
                }
                // a broken clip must never take the keyboard down: drop the player and keep the normal background
                mp.setOnErrorListener { m, _, _ -> if (player === m) releasePlayer(); true }
                mp.prepareAsync()
            }.onFailure { releasePlayer() }
        }
    }

    private fun stop() {
        generation++
        video.post { releasePlayer() }
    }

    /** Video thread only. */
    private fun releasePlayer() {
        val mp = player ?: return
        player = null
        prepared = false
        runCatching { mp.setOnPreparedListener(null); mp.setOnErrorListener(null); mp.reset() }
        runCatching { mp.release() }
    }

    /** Frees the surface after the player on the video thread has let go of it. */
    private fun dropSurface() {
        val old = surface ?: return
        surface = null
        video.post { old.release() }
    }

    fun shutDown() {
        SoftGlass.video = null
        stop()
        dropSurface()
    }

    /** TextureView stretches the video over the view; this scales it back so the picture fills the view uncropped-aspect ("cover"). */
    private fun applyCover() {
        // with blur the pipe crops the video itself
        if (pipe != null) { setTransform(Matrix()); return }
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f || videoW <= 0 || videoH <= 0) return
        val scale = max(vw / videoW, vh / videoH)
        val m = Matrix()
        m.setScale(scale * videoW / vw, scale * videoH / vh, vw / 2f, vh / 2f)
        setTransform(m)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyCover()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        windowShown = visibility == VISIBLE
        video.post {
            val mp = player ?: return@post
            if (!prepared) return@post
            runCatching { if (windowShown) { if (!mp.isPlaying) mp.start() } else if (mp.isPlaying) mp.pause() }
        }
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
        if (blurDp <= 0f) {
            surface = Surface(st)
            start()
            return
        }
        var made: VideoBlurPipe? = null
        made = VideoBlurPipe(
            st, w, h, resources.displayMetrics.density, blurDp,
            onReady = { input ->
                if (pipe === made) {
                    surface = Surface(input)
                    made?.video(videoW, videoH)
                    start()
                }
            },
            onFail = {
                if (pipe === made) {
                    stop()
                    dropSurface()
                    if (frost) FrostKeys.live = false
                    made?.quit()
                    pipe = null
                    surfaceTexture?.let { surface = Surface(it) }
                    applyCover()
                    start()
                }
            }
        )
        made.frost = frost
        made.back = backDp
        made.onFrost = { on -> if (pipe === made && frost) FrostKeys.live = on }
        pipe = made
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
        pipe?.resize(w, h)
        applyCover()
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        stop()
        dropSurface()
        if (frost) FrostKeys.live = false
        val blur = pipe
        if (blur == null) {
            // released after the player, which may still be drawing into it
            video.post { st.release() }
            return false
        }
        pipe = null
        // the GL thread releases the texture after it has stopped drawing into it
        blur.release()
        return false
    }

    private var sampled = 0L

    /** Soft light glass takes its colours from the video, a little less than twice a second. */
    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
        if (!SoftGlass.wanted) return
        val now = SystemClock.uptimeMillis()
        if (now - sampled < 600L) return
        sampled = now
        runCatching { sample()?.let { SoftGlass.video = it } }
    }

    private fun sample(): ImageBitmap? {
        val frame = getBitmap(48, 32) ?: return null
        // the blur pipe crops the video itself
        if (pipe != null || videoW <= 0 || videoH <= 0 || width <= 0 || height <= 0) return frame.asImageBitmap()
        val scale = max(width.toFloat() / videoW, height.toFloat() / videoH)
        val w = (48 * width / (scale * videoW)).roundToInt().coerceIn(1, 48)
        val h = (32 * height / (scale * videoH)).roundToInt().coerceIn(1, 32)
        return Bitmap.createBitmap(frame, (48 - w) / 2, (32 - h) / 2, w, h).asImageBitmap()
    }

    companion object {
        private val main by lazy { Handler(Looper.getMainLooper()) }
        private val video by lazy { Handler(HandlerThread("live-video").apply { start() }.looper) }
        @Volatile private var openLine = ""

        /** One line for the Diagnostics report. */
        fun report() = openLine.ifEmpty { "Video open: no video in this run" }
    }
}
