package com.expressive.keyboard

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

private class StackRun {
    var job: Job? = null
    var step = 0
}

/** Several top bar buttons in one place: the top one follows the finger and the next one waits underneath. */
@Composable
internal fun ButtonStack(
    ids: List<String>,
    savedTop: String,
    side: Dp,
    dot: Color,
    onTick: () -> Unit,
    onTurned: (String) -> Unit,
    card: @Composable (String) -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
) {
    var topId by remember { mutableStateOf(savedTop) }
    LaunchedEffect(savedTop) { topId = savedTop }
    var pull by remember { mutableFloatStateOf(0f) }
    val run = remember { StackRun() }
    val scope = rememberCoroutineScope()
    val tick by rememberUpdatedState(onTick)
    val turned by rememberUpdatedState(onTurned)
    val at = ids.indexOf(topId).coerceAtLeast(0)
    val dir by remember { derivedStateOf { sign(pull) } }
    val under = if (dir == 0f) null else ids[(at + if (dir < 0f) 1 else ids.size - 1) % ids.size]

    fun turn(step: Int) {
        val from = ids.indexOf(topId).coerceAtLeast(0)
        topId = ids[(from + step + ids.size) % ids.size]
        pull = 0f
        turned(topId)
    }

    /** [speed] is in button heights per second. A long pull or a flick turns the stack. */
    fun release(speed: Float) {
        val start = pull
        val flick = start + speed * 0.12f
        val step = if (abs(flick) > 0.25f && flick * start > 0f) (if (start < 0f) 1 else -1) else 0
        run.step = step
        if (step != 0) tick()
        run.job = scope.launch {
            animate(start, -1.3f * step, speed, spring(dampingRatio = 0.9f, stiffness = 320f, visibilityThreshold = 0.004f)) { v, _ ->
                pull = v
            }
            if (step != 0) {
                run.step = 0
                turn(step)
            }
        }
    }

    val dots by animateFloatAsState(
        if (dir != 0f) 1f else 0f,
        if (dir != 0f) tween(120) else tween(260, delayMillis = 900),
        label = "buttonStackDots",
    )
    Box(
        Modifier.size(side).zIndex(1f).pointerInput(ids) {
            val tracker = VelocityTracker()
            detectVerticalDragGestures(
                onDragStart = {
                    run.job?.cancel()
                    // a new swipe while the last one is still settling keeps that turn
                    if (run.step != 0) turn(run.step)
                    run.step = 0
                    pull = 0f
                    tracker.resetTracking()
                },
                onDragEnd = { release(tracker.calculateVelocity().y / size.height) },
                onDragCancel = { release(0f) },
            ) { change, dy ->
                change.consume()
                tracker.addPosition(change.uptimeMillis, change.position)
                pull = (pull + dy / size.height).coerceIn(-1f, 1f)
            }
        }
    ) {
        listOfNotNull(under, ids[at]).forEach { id ->
            key(id) {
                val top = id == ids[at]
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        val v = abs(pull).coerceAtMost(1f)
                        if (top) {
                            translationY = pull * size.height * 1.05f
                            scaleX = 1f - 0.07f * v
                            scaleY = scaleX
                            alpha = 1f - ((abs(pull) - 0.75f) / 0.5f).coerceIn(0f, 1f)
                        } else {
                            scaleX = 0.84f + 0.16f * v
                            scaleY = scaleX
                            alpha = 0.25f + 0.75f * v
                        }
                    },
                    contentAlignment = Alignment.Center,
                ) { card(id) }
            }
        }
        Column(
            Modifier.align(Alignment.CenterEnd).offset(x = 3.dp).graphicsLayer { alpha = dots },
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            repeat(ids.size) { i ->
                Box(Modifier.size(4.dp).clip(CircleShape).background(dot.copy(alpha = if (i == at) 1f else 0.4f)))
            }
        }
        overlay()
    }
}
