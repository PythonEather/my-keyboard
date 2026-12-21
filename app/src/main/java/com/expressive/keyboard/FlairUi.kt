package com.expressive.keyboard

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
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
    // beta 47: true for the six styles that grow out of a button (and not while the keyboard was hidden). Then the panel grows out of the
    // button it came from, the key grid fades under it at the same time, and the spring is kept smooth.
    morphOn: Boolean = false,
    // beta 50: where the button of this panel is right now, asked at every frame; null from it means there is no button on screen and
    // the panel fades. The parameter itself is null when the style keeps its own movement.
    morph: (() -> PanelMorph.Origin?)? = null,
    accent: Color = Color.Unspecified,
    content: @Composable () -> Unit
) {
    val grow = morphOn && !isKeys
    val damping = if (morphOn) maxOf(tr.damping, PanelMorph.MIN_DAMPING) else tr.damping
    val enter by transition.animateFloat(
        transitionSpec = { spring(dampingRatio = damping, stiffness = tr.stiffness * speed * speed) },
        label = "flairIn"
    ) { st -> if (st == EnterExitState.PreEnter) 0f else 1f }
    val leaveMs = if (morphOn) maxOf(tr.exitMs, PanelMorph.MIN_CLOSE_MS) else tr.exitMs
    val leave by transition.animateFloat(
        transitionSpec = { tween((leaveMs / speed).toInt().coerceAtLeast(1)) },
        label = "flairOut"
    ) { st -> if (st == EnterExitState.PostExit) 1f else 0f }
    if (grow && morph != null) {
        // opening: the spring runs 0 -> 1. Closing: the eased tween runs back, 1 -> 0
        MorphPanel(morph ?: { null }, accent, { if (leave > 0f) 1f - leave else enter }, content)
        return
    }
    // beta 67: a panel that moves is cropped to the panel area, but a panel at rest is not. The key grid used to be cropped all the time,
    // so a pressed key of the top row (it grows and lifts) was cut flat at the top edge of the grid, as if the toolbar lay over it.
    // Only the key grid is left uncropped at rest; the other panels keep their crop as before.
    Box(Modifier.fillMaxSize().graphicsLayer { clip = !isKeys || enter < 0.999f || enter > 1.001f || leave > 0.001f }) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                if (isKeys) {
                    // beta 47: with a morphing panel the key grid fades in parallel with it instead of standing still
                    if (morphOn) {
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        alpha = PanelMorph.keysAlpha(enter, leave)
                    }
                    return@graphicsLayer
                }
                compositingStrategy = CompositingStrategy.ModulateAlpha
                if (leave > 0f) {
                    applyFlair(style, 1f - 0.5f * leave)
                    alpha = (1f - leave).coerceIn(0f, 1f)
                } else applyFlair(style, enter)
            }
        ) { content() }
    }
}

/**
 * beta 91: the classic styles (Scale, Slide, Fade, iOS, HyperOS 3) for the panels, moved on one layer that fades each draw call.
 * The built-in fade of AnimatedContent drew every fading panel into an offscreen picture first.
 */
@Composable
internal fun ClassicPanel(
    a: TransitionAnim,
    transition: Transition<EnterExitState>,
    speed: Float,
    isKeys: Boolean,
    // the panel changed while the keyboard was hidden: no movement
    instant: Boolean,
    content: @Composable () -> Unit
) {
    // the styles that still move on the way out (Scale only grows on the way in)
    val moves = a.style == "SLIDE" || a.style == "IOS" || a.style == "HYPEROS3"
    val move by transition.animateFloat(
        transitionSpec = {
            val leaving = targetState == EnterExitState.PostExit
            when {
                // the returning key grid does not move, and a style that only fades on the way out must not keep the old panel alive
                instant || (isKeys && !leaving) || (leaving && !moves) -> snap<Float>()
                leaving -> spring<Float>(dampingRatio = 1f, stiffness = 900f * speed * speed)
                else -> spring<Float>(dampingRatio = a.damping, stiffness = a.stiffness * speed * speed)
            }
        },
        label = "classicMove"
    ) { st -> if (st == EnterExitState.Visible) 1f else 0f }
    val fade by transition.animateFloat(
        transitionSpec = {
            val leaving = targetState == EnterExitState.PostExit
            if (instant || (isKeys && !leaving)) snap<Float>()
            else tween<Float>(((if (leaving) a.exitMs else a.enterMs) / speed).toInt())
        },
        label = "classicFade"
    ) { st -> if (st == EnterExitState.Visible) 1f else 0f }
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val leaving = transition.targetState == EnterExitState.PostExit
            if (isKeys && !leaving) return@graphicsLayer
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = fade.coerceIn(0f, 1f)
            val away = 1f - move
            when (a.style) {
                "SLIDE", "IOS" -> translationY = away * (if (leaving) a.slideOut else a.slideIn) * size.height
                "HYPEROS3" -> {
                    val from = if (leaving) 1f - (1f - a.scaleFrom) * 0.5f else a.scaleFrom
                    val sc = from + (1f - from) * move
                    scaleX = sc
                    scaleY = sc
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    if (!leaving) translationY = away * a.slideIn * size.height
                }
                "SCALE" -> if (!leaving) {
                    val sc = a.scaleFrom + (1f - a.scaleFrom) * move
                    scaleX = sc
                    scaleY = sc
                }
            }
        }
    ) { content() }
}

/**
 * beta 47: the panel as a container that grows from the tapped button's rectangle to the whole panel (and back). The panel is not
 * cropped by a window: its whole picture is scaled to fit the container at every moment, so the shape, the picture and the colour of
 * the button all change together, and the picture fades in while the button's colour fades out. At rest it is drawn as the plain
 * panel, with no clip and no scale. Nothing here clips to the panel's bounds, because the button is above the panel.
 */
@Composable
private fun MorphPanel(source: () -> PanelMorph.Origin?, accent: Color, progress: () -> Float, content: @Composable () -> Unit) {
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val path = remember { Path() }
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .drawWithContent {
                val b = bounds
                val p = progress()
                val g = PanelMorph.soft(p)
                // beta 50: the button as it is at this moment; none on screen: the panel is drawn plainly and only fades (see below)
                val origin = source()
                if (origin == null || b == null || size.width < 1f || size.height < 1f || (g >= 0.999f && PanelMorph.contentAlpha(p) >= 0.999f)) {
                    drawContent()
                    return@drawWithContent
                }
                val o = origin.rect
                val l = PanelMorph.lerp(o.left - b.left, 0f, g)
                val t = PanelMorph.lerp(o.top - b.top, 0f, g)
                val r = PanelMorph.lerp(o.right - b.left, size.width, g)
                val bt = PanelMorph.lerp(o.bottom - b.top, size.height, g)
                val rad = PanelMorph.lerp(origin.radius, 0f, g.coerceAtMost(1f)).coerceAtMost(minOf(r - l, bt - t) / 2f).coerceAtLeast(0f)
                path.rewind()
                path.addRoundRect(RoundRect(l, t, r, bt, CornerRadius(rad)))
                val sx = ((r - l) / size.width).coerceAtLeast(0.001f)
                val sy = ((bt - t) / size.height).coerceAtLeast(0.001f)
                val fill = PanelMorph.fillAlpha(p)
                // beta 48: the shape starts in the colour of the button it grows out of (the accent only when that is not known)
                val fillColor = if (origin.color != Color.Unspecified) origin.color else accent
                clipPath(path) {
                    if (fill > 0.01f && fillColor != Color.Unspecified) drawPath(path, fillColor, alpha = fill)
                    withTransform({
                        translate(l, t)
                        scale(sx, sy, Offset.Zero)
                    }) { this@drawWithContent.drawContent() }
                }
            }
    ) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = if (source() == null) PanelMorph.fadeAlpha(progress()) else PanelMorph.contentAlpha(progress())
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
