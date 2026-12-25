package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * 12.2.1 beta 6: static glass on everything. With liquid glass on, the chips, buttons, panels and the held-key popup are cut from the
 * same frozen blur of the keyboard picture that the glass keys use. One finished picture, so it costs one image draw per surface.
 */
internal val GLASS_RIM = Color.White.copy(alpha = 0.42f)

internal fun Backdrop?.glassReady(): Boolean = this != null && glassAll && bitmap != null

private fun DrawScope.drawBlur(bd: Backdrop, origin: Offset) {
    val bmp = bd.bitmap ?: return
    val s = bd.scale
    drawImage(
        image = bmp,
        dstOffset = IntOffset((-origin.x).roundToInt(), (-origin.y).roundToInt()),
        dstSize = IntSize((bmp.width / s).roundToInt(), (bmp.height / s).roundToInt()),
        filterQuality = FilterQuality.Low
    )
}

/** The blur inside [path] with a tint and a light rim. [origin] is where this canvas sits on the blurred picture. */
internal fun DrawScope.drawGlassCut(path: Path, bd: Backdrop?, origin: Offset?, tint: Color): Boolean {
    if (bd == null || origin == null || !bd.glassReady()) return false
    clipPath(path) { drawBlur(bd, origin) }
    drawPath(path, tint)
    drawPath(path, GLASS_RIM, style = Stroke(1.dp.toPx()))
    return true
}

/** Like background(color, shape), but static glass when it is on. */
internal fun Modifier.glassFill(color: Color, shape: Shape = RectangleShape): Modifier = composed {
    val bd = LocalBackdrop.current
    if (color.alpha == 0f || bd == null || !bd.glassReady()) return@composed this.background(color, shape)
    val holder = remember { CoordsHolder() }
    this.onGloballyPositioned { holder.coords = it }
        .drawWithCache {
            val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
            val tint = color.copy(alpha = color.alpha * 0.6f)
            onDrawBehind {
                val origin = keyPosIn(holder, bd)
                if (origin == null || bd.bitmap == null) drawPath(path, color)
                else {
                    clipPath(path) { drawBlur(bd, origin) }
                    drawPath(path, tint)
                    // no rim on a plain rectangle: the parent's clip would cut it into loose lines
                    if (shape != RectangleShape) drawPath(path, GLASS_RIM, style = Stroke(1.dp.toPx()))
                }
            }
        }
}

/** The wavy buttons (both sides of the toolbar and the round panel buttons) as static glass. The shape turns, the picture does not. */
internal fun Modifier.glassWavy(spec: WavySpec, color: Color, rotation: () -> Float = { 0f }): Modifier = composed {
    val bd = LocalBackdrop.current
    if (bd == null || !bd.glassReady()) return@composed this.wavyBackground(spec, color, rotation)
    val holder = remember { CoordsHolder() }
    this.onGloballyPositioned { holder.coords = it }
        .drawWithCache {
            val path = buildWavyPath(spec, size.width / 2f, size.height / 2f, min(size.width, size.height) / 2f)
            onDrawBehind { drawGlassTurned(path, bd, keyPosIn(holder, bd), color, rotation()) }
        }
}

/** The microphone: a shape that morphs, as static glass. */
internal fun Modifier.glassMorph(from: WavySpec, to: WavySpec, progress: () -> Float, color: Color, rotation: () -> Float = { 0f }): Modifier = composed {
    val bd = LocalBackdrop.current
    if (bd == null || !bd.glassReady()) return@composed this.morphingBackground(from, to, progress, color, rotation)
    val holder = remember { CoordsHolder() }
    this.onGloballyPositioned { holder.coords = it }
        .drawWithCache {
            val path = Path()
            val radius = min(size.width, size.height) / 2f
            onDrawBehind {
                buildMorphPath(from, to, progress(), size.width / 2f, size.height / 2f, radius, path)
                drawGlassTurned(path, bd, keyPosIn(holder, bd), color, rotation())
            }
        }
}

private fun DrawScope.drawGlassTurned(path: Path, bd: Backdrop, origin: Offset?, color: Color, degrees: Float) {
    if (origin == null || bd.bitmap == null) {
        rotate(degrees, center) { drawPath(path, color) }
        return
    }
    rotate(degrees, center) {
        clipPath(path) { rotate(-degrees, center) { drawBlur(bd, origin) } }
        drawPath(path, color.copy(alpha = color.alpha * 0.65f))
        drawPath(path, GLASS_RIM, style = Stroke(1.dp.toPx()))
    }
}

/** A theme's button style turned into glass while static glass is on; "icon only" buttons stay as they are. */
internal fun KeyStyle.asGlass(): KeyStyle =
    if (material == SkinMaterial.NONE || material == SkinMaterial.GLASS) this
    else copy(
        material = SkinMaterial.GLASS,
        glass = glass ?: GlassSpec(refraction = 0.5f, dispersion = 0.08f, highlight = 0.6f, rim = 0.7f),
        fill = fill?.mapColors { it.copy(alpha = it.alpha * 0.4f) }
    )
