package com.expressive.keyboard

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Where the glowing keys are (in root px), so that their light can fall on the keys around them. */
internal object GlowSources {
    val rects = mutableStateMapOf<Any, Rect>()
}

/** The outline of a key body: the same inset, corner radius and shape as the theme draws (see drawSkinKey). */
internal class KeyOutline(val rect: Rect, val radius: Float, val shape: SkinShape)

internal fun DrawScope.keyOutline(st: KeyStyle?, p: Float, restR: Float, pressR: Float): KeyOutline {
    val inset = (st?.inset ?: 0f).dp.toPx()
    val rect = Rect(inset, inset, size.width - inset, size.height - inset)
    val m = min(rect.width, rect.height).coerceAtLeast(0f)
    val cap = m * 0.34f
    val themeR = st?.radius?.dp?.toPx()?.coerceAtMost(cap)
    val r0 = themeR ?: restR
    val r1 = st?.pressedRadius?.dp?.toPx()?.coerceAtMost(cap) ?: if (themeR != null) r0 else pressR
    val r = lerpF(r0, r1, p).coerceIn(0f, m / 2f)
    return KeyOutline(rect, r, st?.shape ?: SkinShape.ROUNDED)
}

/**
 * Draws the glow of a glowing key, clipped to [o] (or to the user's own size and position when "sync" is off).
 * No blur and no extra layer: gradients and a few strokes, redrawn only when the key changes.
 */
internal fun DrawScope.drawKeyGlow(o: KeyOutline, s: KeyboardSettings, color: Color, p: Float, path: Path, flat: Boolean = false) {
    val b = KeyGlow.box(
        floatArrayOf(o.rect.left, o.rect.top, o.rect.right, o.rect.bottom), s.keyGlowSync,
        s.keyGlowSize.dp.toPx(), s.keyGlowX.dp.toPx(), s.keyGlowY.dp.toPx()
    )
    val rect = Rect(b[0], b[1], b[2], b[3])
    if (rect.width <= 1f || rect.height <= 1f) return
    val half = min(rect.width, rect.height) / 2f
    val r = if (s.keyGlowSync) o.radius.coerceAtMost(half) else half * s.keyGlowRound.coerceIn(0f, 1f)
    buildKeyPath(path, if (s.keyGlowSync) o.shape else SkinShape.ROUNDED, rect, r)
    val k = s.keyGlowStrength.coerceIn(0f, 1f)
    when (s.keyGlowStyle) {
        "PHOTO" -> {
            // on a layout (flat = true) the glow key is one crisp colour: no see-through fill and a barely visible gradient
            val a = if (flat) 1f else 0.45f + 0.55f * k
            val up = if (flat) 0.03f else 0.12f
            val down = if (flat) 0.03f else 0.10f
            drawPath(
                path, Brush.verticalGradient(
                    listOf(lerp(color, Color.White, up).copy(alpha = a), lerp(color, Color.Black, down).copy(alpha = a)),
                    rect.top, rect.bottom
                )
            )
            if (p > 0.001f) drawPath(path, Color.White.copy(alpha = 0.22f * p.coerceIn(0f, 1f)))
        }
        "BOTTOM" -> {
            val h = min(rect.height, s.keyGlowWidth.dp.toPx() * 2.5f).coerceAtLeast(1f)
            drawPath(path, Brush.verticalGradient(listOf(Color.Transparent, color.copy(alpha = k)), rect.bottom - h, rect.bottom))
        }
        else -> clipPath(path) {
            drawPath(path, color.copy(alpha = 0.10f * k))
            // strokes along the outline, wide and faint to narrow and bright: only their inner half is visible
            val step = s.keyGlowWidth.dp.toPx() / KeyGlow.RINGS
            for (i in KeyGlow.RINGS - 1 downTo 0) {
                val a = KeyGlow.ringAlpha(i, k) * 0.4f
                if (a >= 0.005f) drawPath(path, color.copy(alpha = a), style = Stroke(2f * step * (i + 1)))
            }
        }
    }
}

/** One key's glow as a finished picture and what it was drawn from. */
internal class GlowCache {
    var look: Any? = null
    var picture: ImageBitmap? = null
}

/**
 * 12.2.1 beta 6, the glow lag: every key near a glow key made new gradient shaders and filled a path with each of them on every
 * redraw. Now [draw] runs only when [look] changes, into a small picture ([detail] 0.5 = half size, enough for soft light), and
 * a redraw is one image.
 */
internal fun DrawScope.drawCachedGlow(cache: GlowCache, look: Any, detail: Float, draw: DrawScope.() -> Unit) {
    val full = size
    if (full.width < 2f || full.height < 2f) return
    var picture = cache.picture
    if (picture == null || cache.look != look) {
        val w = (full.width * detail).roundToInt().coerceAtLeast(1)
        val h = (full.height * detail).roundToInt().coerceAtLeast(1)
        val made = ImageBitmap(w, h)
        CanvasDrawScope().draw(this, layoutDirection, Canvas(made), full) {
            scale(w / full.width, h / full.height, pivot = Offset.Zero) { draw() }
        }
        picture = made
        cache.picture = made
        cache.look = look
    }
    drawImage(picture, dstSize = IntSize(full.width.roundToInt(), full.height.roundToInt()), filterQuality = FilterQuality.Low)
}

/** The light of the glowing keys falling on a key that does not glow itself; [at] is that key's position in root px. */
internal fun DrawScope.drawGlowSpill(o: KeyOutline, s: KeyboardSettings, color: Color, at: Offset, path: Path) {
    val peak = (s.keyGlowSpill * s.keyGlowStrength).coerceIn(0f, 1f) * 0.75f
    if (peak < 0.01f || o.rect.width <= 1f || o.rect.height <= 1f) return
    buildKeyPath(path, o.shape, o.rect, o.radius)
    val mine = Rect(at.x, at.y, at.x + size.width, at.y + size.height)
    for (src in GlowSources.rects.values) {
        // a little below the source, so the bottom of the keys catches the light first
        val c = Offset(src.center.x, src.center.y + src.height * 0.4f)
        val reach = max(src.height, size.height) * s.keyGlowSpread
        if (reach <= 1f) continue
        val nx = c.x.coerceIn(mine.left, mine.right) - c.x
        val ny = c.y.coerceIn(mine.top, mine.bottom) - c.y
        if (nx * nx + ny * ny >= reach * reach) continue
        drawPath(path, Brush.radialGradient(listOf(color.copy(alpha = peak), Color.Transparent), center = c - at, radius = reach))
    }
}
