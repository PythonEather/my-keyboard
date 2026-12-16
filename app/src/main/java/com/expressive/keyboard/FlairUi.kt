package com.expressive.keyboard

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Puts the picture at spring progress p of a Flair style. Used by the keyboard opening, the panels and the picker. */
internal fun GraphicsLayerScope.applyFlair(style: FlairStyle, p: Float) {
    val z = Flair.pose(style, p)
    alpha = (z.alpha * Flair.FADE_BOOST).coerceAtMost(1f)
    scaleX = z.sx
    scaleY = z.sy
    translationX = z.tx * size.width
    translationY = z.ty * size.height
    rotationX = z.rx
    rotationY = z.ry
    rotationZ = z.rz
    if (style.is3d) cameraDistance = 14f * density
    transformOrigin = TransformOrigin(style.ox, style.oy)
}

/**
 * One panel inside the panel switcher, moving in a Flair style. The new panel comes in with the style's spring.
 * The old panel leaves a little the same way and fades. The key grid itself never moves: it is the heaviest thing to
 * build, so it is simply there and the panel above it moves.
 */
@Composable
internal fun FlairPanel(
    style: FlairStyle,
    transition: Transition<EnterExitState>,
    tr: TransitionAnim,
    speed: Float,
    isKeys: Boolean,
    content: @Composable () -> Unit
) {
    val enter by transition.animateFloat(
        transitionSpec = { spring(dampingRatio = tr.damping, stiffness = tr.stiffness * speed * speed) },
        label = "flairIn"
    ) { st -> if (st == EnterExitState.PreEnter) 0f else 1f }
    val leave by transition.animateFloat(
        transitionSpec = { tween((tr.exitMs / speed).toInt().coerceAtLeast(1)) },
        label = "flairOut"
    ) { st -> if (st == EnterExitState.PostExit) 1f else 0f }
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                if (isKeys) return@graphicsLayer
                if (leave > 0f) {
                    applyFlair(style, 1f - 0.5f * leave)
                    alpha = (1f - leave).coerceIn(0f, 1f)
                } else applyFlair(style, enter)
            }
        ) { content() }
    }
}

@Composable
private fun FlairSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float>, format: (Float) -> String, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr(title), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Text(format(value), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1)
        }
        SettingsSlider(value = value, onValueChange = onChange, valueRange = range)
    }
}

/**
 * The picker for the 30 new styles: a sample on top that plays again after every change, the styles in four groups,
 * and the spring sliders. Used for the keyboard opening (withExit false) and for the panels (withExit true).
 */
@Composable
internal fun FlairPickerDialog(
    title: String,
    initial: TransitionAnim,
    withExit: Boolean,
    speed: Float,
    onDismiss: () -> Unit,
    onSave: (TransitionAnim) -> Unit
) {
    var a by remember { mutableStateOf(if (Flair.has(initial.style)) initial else Flair.preset(Flair.ALL.first().id)) }
    var replay by remember { mutableIntStateOf(0) }
    val progress = remember { Animatable(1f) }
    val cs = MaterialTheme.colorScheme
    val current = Flair.get(a.style) ?: Flair.ALL.first()
    LaunchedEffect(a, replay, speed) {
        progress.snapTo(0f)
        delay(200)
        progress.animateTo(1f, spring(dampingRatio = a.damping, stiffness = a.stiffness * speed * speed))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(title)) },
        text = {
            Column {
                Box(
                    Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(16.dp)).background(cs.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier.width(220.dp).height(56.dp)
                            .graphicsLayer { applyFlair(current, progress.value) }
                            .clip(RoundedCornerShape(14.dp)).background(cs.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("q w e r t y", color = cs.onPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                }
                TextButton(onClick = { replay += 1 }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(tr("Показать")) }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Flair.ALL.groupBy { it.group }.forEach { (group, styles) ->
                        Text(group, style = MaterialTheme.typography.titleSmall, color = cs.primary, modifier = Modifier.padding(top = 6.dp))
                        styles.chunked(2).forEach { pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                pair.forEach { s ->
                                    FilterChip(
                                        selected = a.style == s.id,
                                        onClick = { a = Flair.preset(s.id) },
                                        label = { Text(s.name) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) Box(Modifier.weight(1f))
                            }
                        }
                    }
                    if (withExit) FlairSlider("Исчезновение, мс", a.exitMs.toFloat(), 0f..800f, { "${it.roundToInt()} ms" }) { a = a.copy(exitMs = it.roundToInt()) }
                    FlairSlider("Упругость (меньше — дольше качается)", a.damping, 0.15f..1f, { "%.2f".format(it) }) { a = a.copy(damping = it) }
                    FlairSlider("Скорость пружины", a.stiffness, 150f..2000f, { "${it.roundToInt()}" }) { a = a.copy(stiffness = it) }
                }
            }
        },
        confirmButton = { Button(onClick = { onSave(a) }) { Text(tr("Сохранить")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена")) } }
    )
}
