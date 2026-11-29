package com.expressive.keyboard

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Draws the glow inside the key: a faint tint, then rings from the edge inward that fade out. No blur and no extra layer,
 * so it costs a few strokes per glowing key and nothing while the key does not change.
 */
internal fun DrawScope.drawKeyGlow(color: Color, strength: Float, cornerPx: Float) {
    val step = 1.4.dp.toPx()
    drawRoundRect(color = color.copy(alpha = 0.10f * strength.coerceIn(0f, 1f)), cornerRadius = CornerRadius(cornerPx, cornerPx))
    for (i in 0 until KeyGlow.RINGS) {
        val a = KeyGlow.ringAlpha(i, strength)
        if (a < 0.01f) continue
        val inset = step * i + step / 2f
        val w = size.width - 2f * inset
        val h = size.height - 2f * inset
        if (w <= 0f || h <= 0f) break
        val r = (cornerPx - inset).coerceAtLeast(0f)
        drawRoundRect(
            color = color.copy(alpha = a), topLeft = Offset(inset, inset), size = Size(w, h),
            cornerRadius = CornerRadius(r, r), style = Stroke(step)
        )
    }
}
