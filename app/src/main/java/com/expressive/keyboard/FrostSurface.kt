package com.expressive.keyboard

import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/**
 * beta 44: a container made of the frozen blur of the keyboard picture that lies under it (the same small blurred copy the glass keys look
 * through), with a tint over it so the text stays readable. It is only a cut of one finished picture, so it costs a single image draw.
 * Where there is no such picture (a theme without glass, or the window blur is on) it draws [fallback], the normal look of the container.
 */
internal fun Modifier.frostSurface(shape: Shape, tint: Color, fallback: Color): Modifier = composed {
    val backdrop = LocalBackdrop.current
    val holder = remember { CoordsHolder() }
    this.onGloballyPositioned { holder.coords = it }
        .clip(shape)
        .drawBehind {
            val bd = backdrop
            val bmp = bd?.bitmap
            val pos = if (bd != null && bmp != null) keyPosIn(holder, bd) else null
            if (bd == null || bmp == null || pos == null || size.width < 1f || size.height < 1f) {
                drawRect(fallback)
                if (bd?.softLight == true) drawSoftLight(Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawBehind)) }, bd, keyPosIn(holder, bd))
                return@drawBehind
            }
            val s = bd.scale
            val sw = (size.width * s).coerceIn(1f, bmp.width.toFloat())
            val sh = (size.height * s).coerceIn(1f, bmp.height.toFloat())
            val sx = (pos.x * s).coerceIn(0f, bmp.width - sw)
            val sy = (pos.y * s).coerceIn(0f, bmp.height - sh)
            val srcX = sx.roundToInt()
            val srcY = sy.roundToInt()
            drawImage(
                bmp,
                IntOffset(srcX, srcY),
                IntSize(sw.roundToInt().coerceIn(1, bmp.width - srcX), sh.roundToInt().coerceIn(1, bmp.height - srcY)),
                IntOffset.Zero,
                IntSize(size.width.roundToInt(), size.height.roundToInt()),
                filterQuality = FilterQuality.Low
            )
            drawRect(tint)
            if (bd.softLight) drawSoftLight(Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawBehind)) }, bd, pos)
            else if (bd.glassAll && !bd.flatGlass) drawOutline(shape.createOutline(size, layoutDirection, this), GLASS_RIM, style = Stroke(2.dp.toPx()))
        }
}
