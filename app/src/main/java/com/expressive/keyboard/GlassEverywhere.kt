package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import kotlin.math.min

/*
 * 12.2.1 beta 6: static glass on everything. With liquid glass on, the chips, buttons, panels and the held-key popup are cut from the
 * same frozen blur of the keyboard picture that the glass keys use. One finished picture, so it costs one image draw per surface.
 */
internal val GLASS_RIM = Color.White.copy(alpha = 0.42f)

internal fun Backdrop?.glassReady(): Boolean = this != null && glassAll && bitmap != null

/**
 * The blurred picture as a paint. A shape is filled with it directly, with no clipPath: cutting the picture to a wavy shape
 * left square patches of a wrong colour on some phones (seen on the side buttons, Android 10).
 */
internal class GlassPaint {
    private var picture: ImageBitmap? = null
    private var at = Offset.Zero
    private var scale = 0f
    private var brush: ShaderBrush? = null

    fun of(bd: Backdrop, origin: Offset): ShaderBrush? {
        val bmp = bd.bitmap ?: return null
        if (brush == null || bmp !== picture || origin != at || bd.scale != scale) {
            val shader = ImageShader(bmp, TileMode.Clamp, TileMode.Clamp)
            shader.setLocalMatrix(android.graphics.Matrix().apply {
                setScale(1f / bd.scale, 1f / bd.scale)
                postTranslate(-origin.x, -origin.y)
            })
            picture = bmp
            at = origin
            scale = bd.scale
            brush = ShaderBrush(shader)
        }
        return brush
    }
}

/** The blur inside [path] with a tint and a light rim. [origin] is where this canvas sits on the blurred picture. */
internal fun DrawScope.drawGlassCut(path: Path, bd: Backdrop?, origin: Offset?, tint: Color, paint: GlassPaint): Boolean {
    if (bd == null || origin == null || !bd.glassReady()) return false
    drawPath(path, paint.of(bd, origin) ?: return false)
    drawPath(path, tint)
    if (bd.softLight) drawSoftLight(path, bd, origin)
    else if (!bd.flatGlass) drawPath(path, GLASS_RIM, style = Stroke(1.dp.toPx()))
    return true
}

/** Like background(color, shape), but static glass when it is on. */
internal fun Modifier.glassFill(color: Color, shape: Shape = RectangleShape, strength: Float = 0.6f): Modifier = composed {
    val bd = LocalBackdrop.current
    if (color.alpha == 0f) return@composed this.background(color, shape)
    if (bd == null || !bd.glassReady()) {
        val plain = this.background(color, shape)
        return@composed if (shape == RectangleShape) plain else plain.softLightOver(shape)
    }
    val holder = remember { CoordsHolder() }
    val paint = remember { GlassPaint() }
    this.onGloballyPositioned { holder.coords = it }
        .drawWithCache {
            val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
            val tint = color.copy(alpha = color.alpha * strength)
            onDrawBehind {
                val origin = keyPosIn(holder, bd)
                val blur = origin?.let { paint.of(bd, it) }
                if (blur == null) drawPath(path, color)
                else {
                    drawPath(path, blur)
                    drawPath(path, tint)
                    // no rim on a plain rectangle: the parent's clip would cut it into loose lines
                    if (shape != RectangleShape) {
                        if (bd.softLight) drawSoftLight(path, bd, origin)
                        else if (!bd.flatGlass) drawPath(path, GLASS_RIM, style = Stroke(1.dp.toPx()))
                    }
                }
            }
        }
}

/** The wavy buttons (both sides of the toolbar and the round panel buttons) as static glass. The shape turns, the picture does not. */
internal fun Modifier.glassWavy(spec: WavySpec, color: Color, rotation: () -> Float = { 0f }): Modifier = composed {
    val bd = LocalBackdrop.current
    if (bd == null || !bd.glassReady()) {
        val place = remember { CoordsHolder() }
        return@composed this.wavyBackground(spec, color, rotation).onGloballyPositioned { place.place(it) }.drawWithCache {
            val path = buildWavyPath(spec, size.width / 2f, size.height / 2f, min(size.width, size.height) / 2f)
            val turned = Path()
            onDrawBehind {
                if (bd?.softLight == true && color.alpha > 0f) drawSoftLightTurned(path, turned, rotation(), bd, keyPosIn(place, bd))
            }
        }
    }
    val holder = remember { CoordsHolder() }
    val paint = remember { GlassPaint() }
    this.onGloballyPositioned { holder.coords = it }
        .drawWithCache {
            val path = buildWavyPath(spec, size.width / 2f, size.height / 2f, min(size.width, size.height) / 2f)
            val turned = Path()
            onDrawBehind { drawGlassTurned(path, turned, bd, keyPosIn(holder, bd), paint, color, rotation()) }
        }
}

/** The microphone: a shape that morphs, as static glass. */
internal fun Modifier.glassMorph(from: WavySpec, to: WavySpec, progress: () -> Float, color: Color, rotation: () -> Float = { 0f }): Modifier = composed {
    val bd = LocalBackdrop.current
    if (bd == null || !bd.glassReady()) {
        val place = remember { CoordsHolder() }
        return@composed this.morphingBackground(from, to, progress, color, rotation).onGloballyPositioned { place.place(it) }.drawWithCache {
            val path = Path()
            val turned = Path()
            val radius = min(size.width, size.height) / 2f
            onDrawBehind {
                if (bd?.softLight == true && color.alpha > 0f) {
                    buildMorphPath(from, to, progress(), size.width / 2f, size.height / 2f, radius, path)
                    drawSoftLightTurned(path, turned, rotation(), bd, keyPosIn(place, bd))
                }
            }
        }
    }
    val holder = remember { CoordsHolder() }
    val paint = remember { GlassPaint() }
    this.onGloballyPositioned { holder.coords = it }
        .drawWithCache {
            val path = Path()
            val turned = Path()
            val radius = min(size.width, size.height) / 2f
            onDrawBehind {
                buildMorphPath(from, to, progress(), size.width / 2f, size.height / 2f, radius, path)
                drawGlassTurned(path, turned, bd, keyPosIn(holder, bd), paint, color, rotation())
            }
        }
}

private fun DrawScope.drawSoftLightTurned(path: Path, turned: Path, degrees: Float, bd: Backdrop?, origin: Offset?) {
    val turn = android.graphics.Matrix().apply { setRotate(degrees, center.x, center.y) }
    path.asAndroidPath().transform(turn, turned.asAndroidPath())
    drawSoftLight(turned, bd, origin)
}

/** The shape is turned, not the canvas, so the picture under it stays still. */
private fun DrawScope.drawGlassTurned(
    path: Path, turned: Path, bd: Backdrop, origin: Offset?, paint: GlassPaint, color: Color, degrees: Float
) {
    var shape = path
    if (degrees != 0f) {
        val turn = android.graphics.Matrix().apply { setRotate(degrees, center.x, center.y) }
        path.asAndroidPath().transform(turn, turned.asAndroidPath())
        shape = turned
    }
    val blur = origin?.let { paint.of(bd, it) }
    if (blur == null) {
        drawPath(shape, color)
        return
    }
    drawPath(shape, blur)
    drawPath(shape, color.copy(alpha = color.alpha * 0.65f))
    // wavy shapes are not clipped (see GlassPaint), so no wide inner glow here
    if (bd.softLight) drawSoftLight(shape, bd, origin)
    else if (!bd.flatGlass) drawPath(shape, GLASS_RIM, style = Stroke(1.dp.toPx()))
}

/** A theme's button style turned into glass while static glass is on; "icon only" buttons stay as they are. */
internal fun KeyStyle.asGlass(): KeyStyle =
    if (material == SkinMaterial.NONE || material == SkinMaterial.GLASS) this
    else copy(
        material = SkinMaterial.GLASS,
        glass = glass ?: GlassSpec(refraction = 0.5f, dispersion = 0.08f, highlight = 0.6f, rim = 0.7f),
        fill = fill?.mapColors { it.copy(alpha = it.alpha * 0.4f) }
    )
