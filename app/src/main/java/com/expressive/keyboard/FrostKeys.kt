package com.expressive.keyboard

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

/** True inside a keyboard that wants frosted keys over its sharp video wallpaper. */
internal val LocalFrostKeys = staticCompositionLocalOf { false }

/** 12.2.1 beta 18: where the keys are, so the video thread can blur the video behind them only. */
internal object FrostKeys {
    /** True once the video is really drawn with frosted keys; only then the keys turn see-through. */
    var live by mutableStateOf(false)

    /** A tiny blurred copy of the video, with the size of the video view. */
    class Snap(val image: ImageBitmap, val viewW: Int, val viewH: Int)

    @Volatile var snap: Snap? = null

    /** Where a place in the window lies on the video view. */
    fun local(c: LayoutCoordinates): Offset = c.positionInWindow() - origin

    /** left, top, right, bottom, corner radius of every key, in pixels of the video view. */
    @Volatile var rects = FloatArray(0)
        private set

    // main thread only
    private val keys = HashMap<Any, FloatArray>()
    private var origin = Offset.Zero
    private var posted = false
    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun origin(at: Offset) {
        if (at != origin) { origin = at; publish() }
    }

    fun put(key: Any, c: LayoutCoordinates, radius: Float) {
        val at = c.positionInWindow()
        val v = floatArrayOf(at.x, at.y, at.x + c.size.width, at.y + c.size.height, radius)
        if (keys[key]?.contentEquals(v) != true) { keys[key] = v; publish() }
    }

    fun remove(key: Any) {
        if (keys.remove(key) != null) publish()
    }

    private fun publish() {
        if (posted) return
        posted = true
        main.post {
            posted = false
            val out = FloatArray(keys.size * 5)
            var i = 0
            for (v in keys.values) {
                out[i++] = v[0] - origin.x
                out[i++] = v[1] - origin.y
                out[i++] = v[2] - origin.x
                out[i++] = v[3] - origin.y
                out[i++] = v[4]
            }
            rects = out
        }
    }
}

/** A panel over a video with frosted keys: see-through with a tint, the video thread blurs the video behind it. */
internal fun Modifier.videoFrost(radius: Dp, color: Color, tint: Float = 0.55f): Modifier = composed {
    val id = remember { Any() }
    val holder = remember { CoordsHolder() }
    val backdrop = LocalBackdrop.current
    val px = with(LocalDensity.current) { radius.toPx() }
    DisposableEffect(id) { onDispose { FrostKeys.remove(id) } }
    // the opening animation moves the panel without a new layout, so its place is read again while it runs
    LaunchedEffect(id) {
        repeat(45) {
            withFrameNanos { }
            holder.coords?.takeIf { it.isAttached }?.let { FrostKeys.put(id, it, px) }
        }
    }
    onGloballyPositioned { holder.place(it); FrostKeys.put(id, it, px) }
        .clip(RoundedCornerShape(radius))
        .drawBehind {
            drawRect(if (FrostKeys.live) color.copy(alpha = color.alpha * tint) else color)
            if (backdrop?.softLight == true) {
                val round = CornerRadius(px, px)
                drawSoftLight(Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), round)) }, backdrop, keyPosIn(holder, backdrop))
            }
        }
}
