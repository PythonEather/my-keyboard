package com.expressive.keyboard

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

internal enum class PopupMotion { BOUNCE, SPIN, WOBBLE, SQUISH, TWIST, DROP }

/** 12.2.1 beta 9: a popup style that turns one shape into another while it moves. */
internal class PopupMorph(val id: String, val title: String, val from: WavySpec, val to: WavySpec, val motion: PopupMotion) {
    private val matrix = android.graphics.Matrix()

    /** [t]: the entrance, 0..1 with overshoot. [e]: how selected the bubble is, 0..1. Main thread only. */
    fun build(path: Path, cx: Float, cy: Float, r: Float, t: Float, e: Float) {
        buildMorphPath(from, to, (t * e).coerceIn(0f, 1f), cx, cy, r, path)
        val pi = PI.toFloat()
        var sx = 1f
        var sy = 1f
        var deg = 0f
        var dy = 0f
        when (motion) {
            PopupMotion.BOUNCE -> { sx = 1f + (t - 1f) * 0.6f + sin(e * pi) * 0.12f; sy = sx }
            PopupMotion.SPIN -> deg = (1f - t) * 180f + e * 45f
            PopupMotion.WOBBLE -> deg = sin(t * pi * 3f) * 18f + sin(e * pi * 2f) * 14f
            PopupMotion.SQUISH -> { sx = 1f + sin(t * pi * 2f) * 0.22f + sin(e * pi) * 0.14f; sy = 2f - sx }
            PopupMotion.TWIST -> { deg = (1f - t) * -120f - e * 30f; sx = 1f + sin(e * pi) * 0.18f; sy = sx }
            PopupMotion.DROP -> { dy = -(1f - t) * r * 0.8f; sy = 1f + (1f - t) * 0.3f; sx = 2f - sy }
        }
        matrix.reset()
        matrix.postTranslate(-cx, -cy)
        matrix.postScale(sx, sy)
        matrix.postRotate(deg)
        matrix.postTranslate(cx, cy + dy)
        path.asAndroidPath().transform(matrix)
    }
}

internal object PopupMorphs {
    private fun m(n: Int, title: String, a: ExpressiveShapePreset, b: ExpressiveShapePreset, motion: PopupMotion) =
        PopupMorph("M$n", title, WavySpec.of(a), WavySpec.of(b), motion)

    val all: List<PopupMorph> by lazy { listOf(
        m(1, "Cookie Pop", ExpressiveShapePreset.CIRCLE, ExpressiveShapePreset.COOKIE_9, PopupMotion.BOUNCE),
        m(2, "Sunburst", ExpressiveShapePreset.CIRCLE, ExpressiveShapePreset.VERY_SUNNY, PopupMotion.SPIN),
        m(3, "Bloom", ExpressiveShapePreset.CIRCLE, ExpressiveShapePreset.FLOWER_6, PopupMotion.TWIST),
        m(4, "Lucky", ExpressiveShapePreset.SQUARE, ExpressiveShapePreset.CLOVER_4, PopupMotion.BOUNCE),
        m(5, "Jelly", ExpressiveShapePreset.SQUARE, ExpressiveShapePreset.PUFFY, PopupMotion.SQUISH),
        m(6, "Gem Drop", ExpressiveShapePreset.CIRCLE, ExpressiveShapePreset.GEM, PopupMotion.DROP),
        m(7, "Pentapop", ExpressiveShapePreset.SQUARE, ExpressiveShapePreset.PENTAGON, PopupMotion.WOBBLE),
        m(8, "Star Spin", ExpressiveShapePreset.PENTAGON, ExpressiveShapePreset.SOFT_BURST, PopupMotion.SPIN),
        m(9, "Daisy", ExpressiveShapePreset.COOKIE_12, ExpressiveShapePreset.FLOWER_6, PopupMotion.TWIST),
        m(10, "Gear", ExpressiveShapePreset.CIRCLE, ExpressiveShapePreset.COOKIE_12, PopupMotion.SPIN),
        m(11, "Cloud", ExpressiveShapePreset.CIRCLE, ExpressiveShapePreset.PUFFY, PopupMotion.WOBBLE),
        m(12, "Four Leaf", ExpressiveShapePreset.CIRCLE, ExpressiveShapePreset.CLOVER_4, PopupMotion.SPIN),
        m(13, "Octo Bloom", ExpressiveShapePreset.SQUARE, ExpressiveShapePreset.CLOVER_8, PopupMotion.TWIST),
        m(14, "Sunrise", ExpressiveShapePreset.COOKIE_6, ExpressiveShapePreset.SUNNY_8, PopupMotion.BOUNCE),
        m(15, "Firework", ExpressiveShapePreset.CIRCLE, ExpressiveShapePreset.SOFT_BURST, PopupMotion.BOUNCE),
        m(16, "Biscuit", ExpressiveShapePreset.SQUARE, ExpressiveShapePreset.COOKIE_6, PopupMotion.DROP),
        m(17, "Marshmallow", ExpressiveShapePreset.PUFFY, ExpressiveShapePreset.CIRCLE, PopupMotion.SQUISH),
        m(18, "Diamond Cut", ExpressiveShapePreset.GEM, ExpressiveShapePreset.SQUARE, PopupMotion.TWIST),
        m(19, "Melt", ExpressiveShapePreset.VERY_SUNNY, ExpressiveShapePreset.CIRCLE, PopupMotion.DROP),
        m(20, "Cog Flower", ExpressiveShapePreset.CLOVER_8, ExpressiveShapePreset.COOKIE_12, PopupMotion.SPIN),
        m(21, "Wiggle", ExpressiveShapePreset.COOKIE_7, ExpressiveShapePreset.COOKIE_9, PopupMotion.WOBBLE),
        m(22, "Pudding", ExpressiveShapePreset.COOKIE_9, ExpressiveShapePreset.PUFFY, PopupMotion.SQUISH),
        m(23, "Comet", ExpressiveShapePreset.CIRCLE, ExpressiveShapePreset.PENTAGON, PopupMotion.DROP),
        m(24, "Pinwheel", ExpressiveShapePreset.SQUARE, ExpressiveShapePreset.SOFT_BURST, PopupMotion.SPIN),
        m(25, "Petal", ExpressiveShapePreset.CLOVER_4, ExpressiveShapePreset.FLOWER_6, PopupMotion.TWIST),
        m(26, "Boing", ExpressiveShapePreset.CIRCLE, ExpressiveShapePreset.SQUARE, PopupMotion.SQUISH),
        m(27, "Solar", ExpressiveShapePreset.SUNNY_8, ExpressiveShapePreset.VERY_SUNNY, PopupMotion.SPIN),
        m(28, "Crystal", ExpressiveShapePreset.PENTAGON, ExpressiveShapePreset.GEM, PopupMotion.WOBBLE),
        m(29, "Snowflake", ExpressiveShapePreset.COOKIE_6, ExpressiveShapePreset.SOFT_BURST, PopupMotion.TWIST),
        m(30, "Candy", ExpressiveShapePreset.FLOWER_6, ExpressiveShapePreset.COOKIE_7, PopupMotion.BOUNCE),
    ) }

    fun of(id: String): PopupMorph? = if (id.startsWith("M")) all.firstOrNull { it.id == id } else null
}

/** The 30 morph styles as a grid of live shapes. Only the chosen one keeps moving, so the page stays light. */
@Composable
internal fun PopupMorphPicker(selected: String, onSelect: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val chosen = PopupMorphs.of(selected)
    GroupItem {
        Column(
            Modifier.animateContentSize(spring(dampingRatio = 0.75f, stiffness = 450f)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(Modifier.fillMaxWidth().clickable { open = !open }) {
                ItemTitle(
                    Icons.Rounded.AutoAwesome, uiL("30 morph styles", "30 меняющихся форм"),
                    chosen?.title ?: uiL("Tap to open", "Нажмите, чтобы открыть")
                )
            }
            if (open) PopupMorphs.all.chunked(5).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { style -> MorphTile(style, style.id == selected, Modifier.weight(1f)) { onSelect(style.id) } }
                }
            }
        }
    }
}

@Composable
private fun MorphTile(style: PopupMorph, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (on) 1.12f else 0.92f, spring(dampingRatio = 0.4f, stiffness = 500f), label = "morphTile")
    val loop: State<Float>? = if (!on) null else rememberInfiniteTransition(label = "morph")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "morphT")
    val color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest
    val path = remember { Path() }
    Canvas(modifier.aspectRatio(1f).graphicsLayer { scaleX = scale; scaleY = scale }.clickable(onClick = onClick)) {
        val t = loop?.value
        style.build(path, size.width / 2f, size.height / 2f, size.minDimension * 0.4f, t ?: 1f, t ?: 0f)
        drawPath(path, color)
    }
}
