package com.expressive.keyboard

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PhotoFit { COVER, FIT, STRETCH }

data class PhotoFrame(
    val mode: PhotoFit = PhotoFit.COVER,
    val zoom: Float = 1f,
    val width: Float = 1f,
    val height: Float = 1f,
    val x: Float = 0f,
    val y: Float = 0f
)

@Composable
internal fun KeyboardPhoto(image: ImageBitmap, settings: KeyboardSettings, modifier: Modifier, alpha: Float = 1f) {
    val blur = settings.bgBlurDp
    // static frosted glass: blurred once into a small picture, no per-frame blur and no Android 12 requirement
    val frost = settings.bgFrostStatic && blur > 0.5f
    val radius = blur.roundToInt()
    // beta 44: the blur is made off the main thread (it used to freeze the keyboard while it ran) and the result is kept for the next show
    val frosted by produceState<ImageBitmap?>(if (frost) FrostCache.peek(image, radius) else null, image, radius, frost) {
        if (!frost) {
            value = null
            return@produceState
        }
        value = FrostCache.peek(image, radius) ?: withContext(Dispatchers.Default) {
            // softer than the other frosted pictures: at 160 px and full strength a busy photo turned into flat grey
            frostImage(image, radius.toFloat(), side = 240f, strength = 0.025f)
        }.also { FrostCache.put(image, radius, it) }
    }
    // until the frosted picture is ready nothing is drawn (the plain background shows), never the sharp picture for a moment
    val shown = (if (frost) frosted else image) ?: return
    Canvas(modifier.then(
        if (!frost && blur > 0f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(blur.dp) else Modifier
    )) {
        drawKeyboardPhoto(shown, size, settings.photoFrame, alpha)
    }
}

internal fun DrawScope.drawKeyboardPhoto(image: ImageBitmap, area: Size, frame: PhotoFrame, alpha: Float = 1f) {
    val scaleX = area.width / image.width
    val scaleY = area.height / image.height
    val scale = when (frame.mode) {
        PhotoFit.COVER -> max(scaleX, scaleY)
        PhotoFit.FIT -> min(scaleX, scaleY)
        PhotoFit.STRETCH -> 1f
    }
    val width = (if (frame.mode == PhotoFit.STRETCH) area.width else image.width * scale) * frame.zoom * frame.width
    val height = (if (frame.mode == PhotoFit.STRETCH) area.height else image.height * scale) * frame.zoom * frame.height
    val left = (area.width - width + area.width * frame.x) / 2f
    val top = (area.height - height + area.height * frame.y) / 2f
    clipRect(right = area.width, bottom = area.height) {
        drawImage(
            image,
            dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
            dstSize = IntSize(width.roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1)),
            alpha = alpha,
            filterQuality = FilterQuality.Medium
        )
    }
}
