package com.expressive.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/*
 * Soft light glass: every key, button and panel takes the colours of what is behind it, across its whole face, and its edge
 * is a lighter shade of those colours. The source is a small colour map stretched over the keyboard: the background picture or
 * theme background, the video wallpaper, or else the colours of the phone wallpaper (another app behind the keyboard cannot
 * be read).
 */
internal object SoftGlass {
    /** Set while the switch is on: only then the video wallpaper is sampled. */
    @Volatile var wanted = false

    /** A tiny copy of the video wallpaper's latest frame. */
    var video by mutableStateOf<ImageBitmap?>(null)
}

/** The colour map for a background picture or theme background, or for the phone wallpaper's colours. */
internal fun softColorMap(
    context: Context,
    size: IntSize,
    density: Density,
    skin: KeyboardSkin?,
    background: Color,
    image: ImageBitmap?,
    photoFrame: PhotoFrame,
    dim: Float,
    picture: Boolean,
    accent: Color
): ImageBitmap {
    if (picture && skin != null) {
        return renderBackdrop(size.width, size.height, density, skin, background, image, photoFrame, dim, 24f).first
    }
    if (picture && image != null) {
        val w = (size.width / 8).coerceAtLeast(1)
        val h = (size.height / 8).coerceAtLeast(1)
        val map = ImageBitmap(w, h, ImageBitmapConfig.Argb8888)
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(map), Size(w.toFloat(), h.toFloat())) {
            scale(w.toFloat() / size.width, h.toFloat() / size.height, pivot = Offset.Zero) {
                drawKeyboardPhoto(image, Size(size.width.toFloat(), size.height.toFloat()), photoFrame)
            }
        }
        return map
    }
    val wall = WallpaperSeeds.colors(context).ifEmpty { listOf(accent.toArgb()) }
    val colors = intArrayOf(wall[0], wall.getOrElse(1) { wall[0] }, wall.getOrElse(2) { wall[0] })
    val map = Bitmap.createBitmap(64, 40, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(map).drawPaint(Paint().apply {
        shader = LinearGradient(0f, 0f, 64f, 40f, colors, null, Shader.TileMode.CLAMP)
    })
    return map.asImageBitmap()
}

/** Richer colours, moved [lift] of the way to white. */
private fun glassColors(lift: Float): ColorMatrixColorFilter {
    val colors = ColorMatrix().apply { setSaturation(1.9f) }
    val keep = 1f - lift
    val add = 255f * lift
    colors.postConcat(
        ColorMatrix(
            floatArrayOf(
                keep, 0f, 0f, 0f, add,
                0f, keep, 0f, 0f, add,
                0f, 0f, keep, 0f, add,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    return ColorMatrixColorFilter(colors)
}

/** The two paints for one colour map; main thread only. */
private class SoftPaints(val map: ImageBitmap) {
    val shader = BitmapShader(map.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val matrix = Matrix()
    val face = paint(0.46f, 0.08f)
    val edge = paint(0.7f, 0.45f).apply { style = Paint.Style.STROKE }

    private fun paint(opacity: Float, lift: Float) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).also {
        it.shader = shader
        it.alpha = (opacity * 255f).roundToInt()
        it.colorFilter = glassColors(lift)
    }
}

private var softPaints: SoftPaints? = null

/** Fills [path] with the colours behind it. [origin] is where this canvas sits on the keyboard. */
internal fun DrawScope.drawSoftLight(path: Path, bd: Backdrop?, origin: Offset?) {
    if (bd == null) return
    val map = (if (bd.softVideo) SoftGlass.video else null) ?: bd.softMap ?: return
    val root = bd.coords?.takeIf { it.isAttached }?.size ?: return
    val paints = softPaints?.takeIf { it.map === map } ?: SoftPaints(map).also { softPaints = it }
    val at = origin ?: Offset.Zero
    paints.matrix.setScale(root.width.toFloat() / map.width, root.height.toFloat() / map.height)
    paints.matrix.postTranslate(-at.x, -at.y)
    paints.shader.setLocalMatrix(paints.matrix)
    paints.edge.strokeWidth = 1.2.dp.toPx()
    val shape = path.asAndroidPath()
    drawIntoCanvas {
        it.nativeCanvas.drawPath(shape, paints.face)
        it.nativeCanvas.drawPath(shape, paints.edge)
    }
}

/** The glass over a plain (not glass) background of [shape]; draws nothing while the switch is off. */
internal fun Modifier.softLightOver(shape: Shape): Modifier = composed {
    val bd = LocalBackdrop.current
    val path = remember { Path() }
    val holder = remember { CoordsHolder() }
    onGloballyPositioned { holder.place(it) }.drawWithCache {
        path.reset()
        path.addOutline(shape.createOutline(size, layoutDirection, this))
        onDrawBehind { if (bd?.softLight == true) drawSoftLight(path, bd, keyPosIn(holder, bd)) }
    }
}
