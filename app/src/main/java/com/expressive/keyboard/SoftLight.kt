package com.expressive.keyboard

import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp

/*
 * 12.2.1 beta 42: the soft light edge of Expressive Launcher Pro: a thin white edge that catches light at the top left and
 * bottom right, a small bloom inside those corners and a faint light from the top. It is drawn over whatever is under it, so
 * it needs no blurred picture: photo, live wallpaper, the app behind the keyboard and flat keys all get it.
 * [inner] = false draws only the sheen and the edge, with no clipPath.
 */
private fun white(a: Float) = Color.White.copy(alpha = a)

internal fun DrawScope.drawSoftLight(path: Path, inner: Boolean = true) {
    val b = path.getBounds()
    if (b.width < 1f || b.height < 1f) return
    val sheen = Brush.verticalGradient(
        0f to white(0.07f), 0.4f to Color.Transparent, 1f to Color.Transparent,
        startY = b.top, endY = b.bottom
    )
    val rim = Brush.linearGradient(
        0f to white(0.9f), 0.28f to white(0.16f), 0.72f to white(0.13f), 1f to white(0.77f),
        start = b.topLeft, end = b.bottomRight
    )
    drawPath(path, sheen)
    if (!inner) {
        drawPath(path, rim, style = Stroke(1.2.dp.toPx()))
        return
    }
    val bloom = Brush.linearGradient(
        0f to white(0.14f), 0.3f to Color.Transparent, 0.72f to Color.Transparent, 1f to white(0.10f),
        start = b.topLeft, end = b.bottomRight
    )
    // half of each stroke is clipped away: the edge is 1.2 dp on screen
    clipPath(path) {
        drawPath(path, bloom, style = Stroke(7.dp.toPx()))
        drawPath(path, rim, style = Stroke(2.4.dp.toPx()))
    }
}

/** The edge over a plain (not glass) background of [shape]; draws nothing while the switch is off. */
internal fun Modifier.softLightOver(shape: Shape): Modifier = composed {
    val bd = LocalBackdrop.current
    val path = remember { Path() }
    drawWithCache {
        path.reset()
        path.addOutline(shape.createOutline(size, layoutDirection, this))
        onDrawBehind { if (bd?.softLight == true) drawSoftLight(path) }
    }
}
