package com.expressive.keyboard

import android.content.Context
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext

/*
 * 12.2.1 beta 27: the optional bold icons, off by default. The Icon() calls of the app go through the functions below. With the switch
 * on, the main icons get their own solid shapes and all others get a round outline in the same color, so they turn chunky too.
 */
internal object BoldIcons {
    private const val KEY = "bold_icons"
    private var state: MutableState<Boolean>? = null
    private val cache = HashMap<ImageVector, ImageVector>()

    private fun read(c: Context) = state ?: mutableStateOf(KeyboardPrefs.prefs(c).getBoolean(KEY, false)).also { state = it }
    fun isOn(c: Context): Boolean = read(c).value
    fun set(c: Context, on: Boolean) {
        read(c).value = on
        KeyboardPrefs.edit(c) { putBoolean(KEY, on) }
    }

    fun of(v: ImageVector): ImageVector = cache.getOrPut(v) { redraw(v) }

    /** A filled path when [stroke] is 0, else a round line. */
    private class P(val d: String, val stroke: Float = 0f)

    private fun own(name: String): List<P>? = when (name) {
        "Settings" -> listOf(P("M6.5 12a5.5 5.5 0 1 0 11.0 0a5.5 5.5 0 1 0 -11.0 0Z", 5f), P("M12 3v1.5M12 19.5V21M3 12h1.5M19.5 12H21M5.6 5.6l1 1M17.4 17.4l1 1M18.4 5.6l-1 1M6.6 17.4l-1 1", 3.6f))
        "EmojiEmotions", "Mood", "SentimentSatisfied", "SentimentSatisfiedAlt", "InsertEmoticon" -> listOf(P("M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20ZM8.500 8a1.6 1.6 0 1 0 0 3.2 1.6 1.6 0 0 0 0-3.2Zm7 0a1.6 1.6 0 1 0 0 3.2 1.6 1.6 0 0 0 0-3.2ZM7 13.500c.6 2.7 2.6 4.3 5 4.3s4.4-1.6 5-4.3Z"))
        "ContentPaste" -> listOf(P("M9.500 2h5a1 1 0 0 1 1 1v3h-7V3a1 1 0 0 1 1-1ZM7 4H6.500A2.500 2.500 0 0 0 4 6.500v13A2.500 2.500 0 0 0 6.500 22h11a2.500 2.500 0 0 0 2.500-2.500v-13A2.500 2.500 0 0 0 17.500 4H17v3.500H7ZM8 12v2h8v-2Zm0 4v2h5v-2Z"))
        "Palette" -> listOf(P("M12 2.500a9.500 9.500 0 1 0 0 19c1.5 0 2.1-1.100 1.700-2.200-.4-1.300.3-2.500 1.800-2.500H18a3.500 3.500 0 0 0 3.500-3.500C21.500 7 17.200 2.500 12 2.500ZM7.500 13.500a1.6 1.6 0 1 1 0-3.200 1.6 1.6 0 0 1 0 3.2Zm2.500-5a1.6 1.6 0 1 1 0-3.200 1.6 1.6 0 0 1 0 3.2Zm6 .5a1.6 1.6 0 1 1 0-3.200 1.6 1.6 0 0 1 0 3.2Z"))
        "Mic", "KeyboardVoice" -> listOf(P("M8.5 5.5a3.5 3.5 0 0 1 7 0V11a3.5 3.5 0 0 1-7 0Z"), P("M5 11a7 7 0 0 0 14 0M12 18v3.5", 2.6f))
        "Language" -> listOf(P("M11 2.1A10 10 0 0 0 2.1 11H7C7.200 7.500 8.800 4.300 11 2.100ZM13 2.100c2.2 2.200 3.8 5.4 4 8.900h4.9A10 10 0 0 0 13 2.100ZM12 4c-1.7 1.700-2.9 4.200-3 7h6c-.1-2.8-1.3-5.3-3-7ZM2.100 13A10 10 0 0 0 11 21.900C8.800 19.700 7.200 16.500 7 13ZM9 13c.1 2.800 1.3 5.3 3 7 1.7-1.700 2.9-4.2 3-7ZM17 13c-.2 3.5-1.8 6.7-4 8.900A10 10 0 0 0 21.9 13Z"))
        "Search" -> listOf(P("M4.0 10.5a6.5 6.5 0 1 0 13.0 0a6.5 6.5 0 1 0 -13.0 0Z", 3.2f), P("M16 16l5 5", 3.6f))
        "Keyboard" -> listOf(P("M4.500 5h15A2.500 2.500 0 0 1 22 7.500v9a2.500 2.500 0 0 1-2.5 2.500h-15A2.500 2.500 0 0 1 2 16.500v-9A2.500 2.500 0 0 1 4.500 5ZM5 8.500v2.200h2.2V8.500Zm4 0v2.200h2.2V8.500Zm3.8 0v2.200H15V8.500Zm4 0v2.200H19V8.500ZM7.500 14v2h9v-2Z"))
        else -> null
    }

    private fun builder(v: ImageVector, w: Float, h: Float) = ImageVector.Builder(
        "Bold." + v.name, v.defaultWidth, v.defaultHeight, w, h, v.tintColor, v.tintBlendMode, v.autoMirror
    )

    private fun redraw(v: ImageVector): ImageVector {
        val parts = own(v.name.substringAfterLast('.'))
        if (parts != null) {
            val b = builder(v, 24f, 24f)
            val ink = SolidColor(Color.Black)
            for (p in parts) b.addPath(
                addPathNodes(p.d), pathFillType = PathFillType.EvenOdd,
                fill = if (p.stroke == 0f) ink else null, stroke = if (p.stroke > 0f) ink else null,
                strokeLineWidth = p.stroke, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
            )
            return b.build()
        }
        val b = builder(v, v.viewportWidth, v.viewportHeight)
        thicken(b, v.root, v.viewportWidth / 24f)
        return b.build()
    }

    private fun thicken(b: ImageVector.Builder, group: VectorGroup, unit: Float) {
        for (n in group) when (n) {
            is VectorPath -> b.addPath(
                n.pathData, n.pathFillType, n.name, n.fill, n.fillAlpha,
                stroke = n.stroke ?: n.fill, strokeAlpha = if (n.stroke != null) n.strokeAlpha else n.fillAlpha,
                strokeLineWidth = (if (n.stroke != null) n.strokeLineWidth else 0f) + unit,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
            )
            is VectorGroup -> {
                b.addGroup(n.name, n.rotation, n.pivotX, n.pivotY, n.scaleX, n.scaleY, n.translationX, n.translationY, n.clipPathData)
                thicken(b, n, unit)
                b.clearGroup()
            }
        }
    }
}

@Composable
internal fun Icon(imageVector: ImageVector, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    val on = BoldIcons.isOn(LocalContext.current)
    val shown = remember(imageVector, on) { if (on) BoldIcons.of(imageVector) else imageVector }
    androidx.compose.material3.Icon(shown, contentDescription, modifier, tint)
}

@Composable
internal fun Icon(painter: Painter, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    androidx.compose.material3.Icon(painter, contentDescription, modifier, tint)

@Composable
internal fun Icon(bitmap: ImageBitmap, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    androidx.compose.material3.Icon(bitmap, contentDescription, modifier, tint)
