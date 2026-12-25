package com.expressive.keyboard

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow

/** True inside a keyboard that wants frosted keys over its sharp video wallpaper. */
internal val LocalFrostKeys = staticCompositionLocalOf { false }

/** 12.2.1 beta 18: where the keys are, so the video thread can blur the video behind them only. */
internal object FrostKeys {
    /** True once the video is really drawn with frosted keys; only then the keys turn see-through. */
    var live by mutableStateOf(false)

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
