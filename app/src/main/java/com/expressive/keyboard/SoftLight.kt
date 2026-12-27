package com.expressive.keyboard

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp

/*
 * 12.2.1 beta 41: HyperOS style soft light on top of the glass: light falling from the top, a lit edge at the top left and
 * bottom right, and a faint glow inside that edge. [inner] = false draws only the sheen and the edge, with no clipPath.
 */
private fun white(a: Float) = Color.White.copy(alpha = a)

internal fun DrawScope.drawSoftLight(path: Path, inner: Boolean = true) {
    val b = path.getBounds()
    if (b.width < 1f || b.height < 1f) return
    val end = Offset(b.left + b.width * 0.6f, b.bottom)
    val sheen = Brush.verticalGradient(
        0f to white(0.16f), 0.45f to white(0.03f), 0.75f to Color.Transparent, 1f to white(0.07f),
        startY = b.top, endY = b.bottom
    )
    val rim = Brush.linearGradient(
        0f to white(0.85f), 0.3f to white(0.12f), 0.7f to white(0.08f), 1f to white(0.55f),
        start = b.topLeft, end = end
    )
    drawPath(path, sheen)
    if (!inner) {
        drawPath(path, rim, style = Stroke(1.2.dp.toPx()))
        return
    }
    val glow = Brush.linearGradient(
        0f to white(0.20f), 0.4f to Color.Transparent, 0.7f to Color.Transparent, 1f to white(0.12f),
        start = b.topLeft, end = end
    )
    clipPath(path) {
        drawPath(path, glow, style = Stroke(9.dp.toPx()))
        drawPath(path, rim, style = Stroke(2.4.dp.toPx()))
    }
}
