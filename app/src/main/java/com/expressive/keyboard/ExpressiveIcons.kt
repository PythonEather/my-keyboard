package com.expressive.keyboard

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

// ============================================================================
// 12.2.0 beta 64: the Expressive icon set.
// One drawing language for the toolbar, the keys and the emoji tabs: a chunky 2.4 stroke with round ends and a soft
// second tone behind it (the same colour at low alpha, so every theme and every pressed state keeps working).
// Each icon is a few lines of SVG path data on a 24 x 24 grid, drawn straight on a canvas: no font, no extra files.
// Every icon has its own small spring move that plays when its key is pressed (or its toolbar panel opens).
// The old look is still there: Settings > Icons > Expressive icons off brings back the Google Material icons.
// ============================================================================

/** The little move an icon makes when it is pressed. */
internal enum class IconMove { POP, SPIN, NUDGE, NUDGE_BACK, WIGGLE, LIFT }

/** One icon: [stroke] is the outline, [fill] the soft shape behind it (null for none), [label] a bold word drawn inside (GIF). */
internal class ExpressiveDef(val move: IconMove, strokeOf: () -> Path, fillOf: (() -> Path?)? = null, val label: String? = null) {
    val stroke: Path by lazy(strokeOf)
    val fill: Path? by lazy { fillOf?.invoke() }
}

internal object ExpressiveIcons {
    /** Alpha of the soft second tone. */
    const val FILL_ALPHA = 0.28f
    /** Stroke width on the 24 x 24 grid. */
    const val STROKE = 2.4f

    private const val CIRCLE = "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18z"
    private const val FACE = "M8.5 14.3c1 1.5 2.2 2.2 3.5 2.2s2.5-.7 3.5-2.2M9 9.8v.4M15 9.8v.4"

    private fun parse(d: String): Path = PathParser().parsePathString(d).toPath()

    /** [fill] "=" means the same shape as the outline. */
    private fun def(move: IconMove, d: String, fill: String? = null, label: String? = null): ExpressiveDef =
        ExpressiveDef(move, { parse(d) }, fill?.let { f -> { parse(if (f == "=") d else f) } }, label)

    /** A wavy ring, like the cookie badges of the app: [n] soft bumps. */
    private fun wave(cx: Float, cy: Float, r: Float, a: Float, n: Int): Path = Path().apply {
        val steps = 96
        for (i in 0..steps) {
            val t = i / steps.toFloat() * 6.2832f
            val q = r + a * cos(n * t)
            val x = cx + q * cos(t)
            val y = cy + q * sin(t)
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    private val defs: Map<String, ExpressiveDef> by lazy {
        val emoji = def(IconMove.WIGGLE, CIRCLE + FACE, CIRCLE)
        val search = def(IconMove.POP, "M10.5 4a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13zM15.5 15.5L20 20", "M10.5 4a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13z")
        mapOf(
            // top bar
            "menu" to def(IconMove.POP, "M5 5h5v5H5zM14 5h5v5h-5zM5 14h5v5H5zM14 14h5v5h-5z", "="),
            "back" to def(IconMove.NUDGE_BACK, "M19 12H6M11 6l-6 6 6 6"),
            "mic" to def(
                IconMove.POP, "M12 3a3 3 0 0 0-3 3v5a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3zM6 11a6 6 0 0 0 12 0M12 17v4M9 21h6",
                "M12 3a3 3 0 0 0-3 3v5a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3z"
            ),
            "plugins" to def(IconMove.WIGGLE, "M6 6h4a2 2 0 0 1 4 0h4v4a2 2 0 0 1 0 4v6H6v-6a2 2 0 0 0 0-4z", "="),
            "translate" to def(
                IconMove.WIGGLE, "M4 5h9M8.5 3v2M6 5c.5 4 3 7 7 9M12 5c-.5 4-3.5 7-8 9M12 20l4.5-10 4.5 10M13.8 16.5h5.4",
                "M4 5h9v9H4z"
            ),
            "gif" to def(IconMove.POP, "M3 6h18v12H3z", "=", label = "GIF"),
            "clipboard" to def(
                IconMove.LIFT, "M8 5H6a1 1 0 0 0-1 1v14a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V6a1 1 0 0 0-1-1h-2M9 3h6v4H9z",
                "M9 3h6v4H9z"
            ),
            "emoji" to emoji,
            "one_handed" to def(IconMove.NUDGE, "M4 8h14M14 4l4 4-4 4M20 16H6M10 12l-4 4 4 4"),
            "incognito" to def(
                IconMove.POP,
                "M3 12s3.5-6 9-6 9 6 9 6-3.5 6-9 6-9-6-9-6zM12 9.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5zM4 4l16 16",
                "M3 12s3.5-6 9-6 9 6 9 6-3.5 6-9 6-9-6-9-6z"
            ),
            "settings" to ExpressiveDef(
                IconMove.SPIN,
                { Path().apply { addPath(wave(12f, 12f, 7.6f, 1.5f, 8)); addOval(Rect(9.7f, 9.7f, 14.3f, 14.3f)) } },
                { wave(12f, 12f, 7.6f, 1.5f, 8) }
            ),
            "hide" to def(
                IconMove.LIFT,
                "M4 5h16a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM7 9h.01M11 9h.01M15 9h.01M8 12h8M9 19l3 2 3-2",
                "M4 5h16a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z"
            ),
            "layout_swap" to def(
                IconMove.WIGGLE, "M5 5h6v6H5zM13 13h6v6h-6zM15 8h4M17 6l2 2-2 2M9 16H5M7 14l-2 2 2 2",
                "M5 5h6v6H5zM13 13h6v6h-6z"
            ),
            "ai_fix" to def(
                IconMove.POP, "M17 3l1.2 3.3 3.3 1.2-3.3 1.2L17 12l-1.2-3.3-3.3-1.2 3.3-1.2zM13 11L4 20",
                "M17 3l1.2 3.3 3.3 1.2-3.3 1.2L17 12l-1.2-3.3-3.3-1.2 3.3-1.2z"
            ),
            "text_edit" to def(IconMove.WIGGLE, "M4 20l1-4L16 5l3 3L8 19zM14 7l3 3", "M4 20l1-4L16 5l3 3L8 19z"),
            "floating" to def(IconMove.LIFT, "M9 11H3V5h14v6M9 11h12v8H9z", "M9 11h12v8H9z"),
            // keys
            "globe" to def(
                IconMove.SPIN,
                CIRCLE + "M3 12h18M12 3c2.5 2.5 3.5 5.5 3.5 9S14.5 18.5 12 21c-2.5-2.5-3.5-5.5-3.5-9S9.5 5.5 12 3z", CIRCLE
            ),
            "emoji_key" to emoji,
            "shift" to def(IconMove.LIFT, "M12 4l8 9h-5v6H9v-6H4z", "="),
            "caps" to def(IconMove.LIFT, "M12 3l8 8.5h-5V16H9v-4.5H4zM9 20h6", "M12 3l8 8.5h-5V16H9v-4.5H4z"),
            "backspace" to def(
                IconMove.WIGGLE, "M9 5h10a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H9l-6-7zM11.5 9.5l4 4M15.5 9.5l-4 4",
                "M9 5h10a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H9l-6-7z"
            ),
            "enter" to def(IconMove.NUDGE_BACK, "M19 5v7a2 2 0 0 1-2 2H5M9 10l-4 4 4 4"),
            "go" to def(IconMove.NUDGE, "M5 12h14M13 6l6 6-6 6"),
            "send" to def(IconMove.NUDGE, "M3.5 11L20 4l-5 16-3.5-6.5zM11.5 13.5L20 4", "M3.5 11L20 4l-5 16-3.5-6.5z"),
            "search" to search,
            "done" to def(IconMove.POP, "M5 12.5l4.5 4.5L19 7"),
            // emoji tabs (shown in the settings list; the emoji panel keeps its real emoji)
            "emoji_recent" to def(IconMove.SPIN, CIRCLE + "M12 7v5l3 2", CIRCLE),
            "emoji_cat_0" to emoji,
            "emoji_cat_1" to def(
                IconMove.WIGGLE,
                "M9 11a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM3 19c0-3 2.5-5 6-5s6 2 6 5M17 10a2.5 2.5 0 1 0 0-5M16.5 14c3 0 4.5 1.8 4.5 4.5",
                "M9 11a3 3 0 1 0 0-6 3 3 0 0 0 0 6z"
            ),
            "emoji_cat_2" to def(
                IconMove.POP,
                "M6.5 8.9a1.6 1.6 0 1 0 0 3.2 1.6 1.6 0 0 0 0-3.2zM10 5a1.6 1.6 0 1 0 0 3.2A1.6 1.6 0 0 0 10 5zM14 5a1.6 1.6 0 1 0 0 3.2A1.6 1.6 0 0 0 14 5zM17.5 8.9a1.6 1.6 0 1 0 0 3.2 1.6 1.6 0 0 0 0-3.2zM12 12.5c-3 0-5 2.5-5 4.5 0 1.6 1.5 2.5 3 2.2 1.2-.3 1.5-.5 2-.5s.8.2 2 .5c1.5.3 3-.6 3-2.2 0-2-2-4.5-5-4.5z",
                "M12 12.5c-3 0-5 2.5-5 4.5 0 1.6 1.5 2.5 3 2.2 1.2-.3 1.5-.5 2-.5s.8.2 2 .5c1.5.3 3-.6 3-2.2 0-2-2-4.5-5-4.5z"
            ),
            "emoji_cat_3" to def(IconMove.LIFT, "M6 3v6a2 2 0 0 0 4 0V3M8 11v10M17 21V3c-2.2 1.2-3 3.5-3 6.5V13h3"),
            "emoji_cat_4" to def(
                IconMove.NUDGE,
                "M21 15v-1.5L13.5 9V4.5a1.5 1.5 0 0 0-3 0V9L3 13.5V15l7.5-2.2V18L9 19.5V21l3-.8 3 .8v-1.5L13.5 18v-5.2z", "="
            ),
            "emoji_cat_5" to def(
                IconMove.SPIN,
                CIRCLE + "M12 8.5l3 2.2-1.1 3.5h-3.8L9 10.7zM12 8.5V3.2M15 10.7l5.5-1.5M13.9 14.2l3.4 4.4M10.1 14.2l-3.4 4.4M9 10.7L3.5 9.2",
                CIRCLE
            ),
            "emoji_cat_6" to def(
                IconMove.POP,
                "M9 17h6M10 20h4M12 3a6 6 0 0 0-3.5 10.9c.6.5 1 1.2 1 2.1h5c0-.9.4-1.6 1-2.1A6 6 0 0 0 12 3z",
                "M12 3a6 6 0 0 0-3.5 10.9c.6.5 1 1.2 1 2.1h5c0-.9.4-1.6 1-2.1A6 6 0 0 0 12 3z"
            ),
            "emoji_cat_7" to def(IconMove.POP, "M12 20s-8-4.6-8-10.2A4.3 4.3 0 0 1 12 7.4 4.3 4.3 0 0 1 20 9.8C20 15.4 12 20 12 20z", "="),
            "emoji_cat_8" to def(IconMove.WIGGLE, "M6 21V4M6 5h11l-2 4 2 4H6", "M6 5h11l-2 4 2 4H6z"),
            // not a slot: for plugin buttons, "@helmet"
            "helmet" to def(IconMove.WIGGLE, "M4 15a8 8 0 0 1 16 0zM2.5 18h19", "M4 15a8 8 0 0 1 16 0z")
        )
    }

    /** What plugins write after "@" that has an Expressive drawing: the name to the key in [defs]. */
    private val aliases = mapOf(
        "translate" to "translate", "search" to "search", "mic" to "mic", "clipboard" to "clipboard", "emoji" to "emoji",
        "gif" to "gif", "settings" to "settings", "heart" to "emoji_cat_7", "send" to "send", "check" to "done",
        "edit" to "text_edit", "magic" to "ai_fix", "language" to "globe", "extension" to "plugins", "helmet" to "helmet"
    )

    fun def(slot: String): ExpressiveDef? = defs[slot]

    /** Slots drawn by [SlotIcon]. The emoji panel tabs are left out: they show real emoji in the chosen emoji style. */
    fun has(slot: String): Boolean = !slot.startsWith("emoji_cat_") && slot != "emoji_recent" && slot in defs

    /** Every slot with a drawing, the emoji tabs too (used by the settings list). */
    fun hasAny(slot: String): Boolean = slot in defs

    /** "@name" from a plugin to the key of its Expressive drawing, or null. */
    fun named(name: String): String? = aliases[name]
}

/**
 * Draws one Expressive icon. [pressed] turning true plays the icon's spring move (if icon animations are on): a rising edge only,
 * so an icon that is drawn already pressed does not jump. The move runs in its own scope, so a quick tap lets it finish.
 */
@Composable
internal fun ExpressiveIcon(slot: String, tint: Color, size: Dp, pressed: Boolean = false) {
    val def = ExpressiveIcons.def(slot) ?: return
    val kick = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pressed) {
        if (pressed && IconStore.animate) {
            scope.launch {
                kick.snapTo(1f)
                kick.animateTo(0f, spring(dampingRatio = 0.38f, stiffness = 420f))
            }
        }
    }
    val paint = remember(def.label) {
        if (def.label == null) null
        else Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
    }
    Canvas(
        Modifier.size(size).graphicsLayer {
            val v = kick.value
            if (v != 0f) when (def.move) {
                IconMove.POP -> { val s = 1f + 0.3f * v; scaleX = s; scaleY = s; rotationZ = -6f * v }
                IconMove.SPIN -> rotationZ = 360f * (1f - v)
                IconMove.NUDGE -> translationX = 4.dp.toPx() * v
                IconMove.NUDGE_BACK -> translationX = -4.dp.toPx() * v
                IconMove.WIGGLE -> rotationZ = 14f * v
                IconMove.LIFT -> translationY = -5.dp.toPx() * v
            }
        }
    ) {
        val u = this.size.minDimension / 24f
        scale(u, u, pivot = Offset.Zero) {
            def.fill?.let { drawPath(it, tint.copy(alpha = ExpressiveIcons.FILL_ALPHA), style = Fill) }
            drawPath(def.stroke, tint, style = Stroke(width = ExpressiveIcons.STROKE, cap = StrokeCap.Round, join = StrokeJoin.Round))
            if (paint != null && def.label != null) drawIntoCanvas { c ->
                paint.color = tint.toArgb()
                paint.textSize = 7f
                c.nativeCanvas.drawText(def.label, 12f, 15.2f, paint)
            }
        }
    }
}
