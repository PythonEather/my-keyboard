package com.expressive.keyboard

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import kotlin.math.abs

/** The order of the top bar: the menu button, the middle strip ("bar"), the second button and the mic button. */
internal object HeaderOrder {
    const val DEFAULT = "menu,bar,extra,mic"

    fun parse(saved: String): List<String> {
        val all = DEFAULT.split(',')
        val out = saved.split(',').filter { it in all }.distinct().toMutableList()
        for (id in all) if (id !in out) out.add(all.indexOf(id).coerceAtMost(out.size), id)
        return out
    }

    /** [id] was let go with its middle at [x]: it goes before the first shown thing whose middle is further right. */
    fun move(order: List<String>, id: String, x: Float, centers: Map<String, Float>): List<String> {
        val rest = order.filter { it != id }.toMutableList()
        val at = rest.indexOfFirst { (centers[it] ?: -1f) > x }
        rest.add(if (at < 0) rest.size else at, id)
        return rest
    }
}

/** A value swinging between -1 and 1 while the edit mode is on, null when it is off. */
@Composable
internal fun rememberJiggle(on: Boolean): State<Float>? =
    if (on) rememberInfiniteTransition(label = "jiggle").animateFloat(
        -1f, 1f, infiniteRepeatable(tween(170, easing = LinearEasing), RepeatMode.Reverse), label = "jigglePhase"
    ) else null

/**
 * A top bar button. In edit mode it jiggles, does not press, and can be held and dragged sideways.
 * [onDrop] gets where its middle was let go and returns true when the order changed.
 */
@Composable
internal fun EditSlot(
    editing: Boolean,
    jiggle: State<Float>?,
    side: Float,
    onCenter: (Float) -> Unit,
    onTick: () -> Unit,
    onDrop: (Float) -> Boolean,
    content: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val move = remember { Animatable(0f) }
    var held by remember { mutableStateOf(false) }
    val place = remember { floatArrayOf(Float.NaN, 0f) }   // left, width
    val carry = remember { floatArrayOf(0f) }
    val tick by rememberUpdatedState(onTick)
    val drop by rememberUpdatedState(onDrop)

    Box(
        Modifier.zIndex(if (held) 2f else 0f).onGloballyPositioned { c ->
            val left = c.positionInRoot().x
            val old = place[0]
            place[0] = left
            place[1] = c.size.width.toFloat()
            onCenter(left + c.size.width / 2f)
            if (editing && !old.isNaN() && abs(old - left) > 1f) {
                val from = old - left + carry[0]
                carry[0] = 0f
                scope.launch {
                    move.snapTo(from)
                    move.animateTo(0f, spring(dampingRatio = 0.62f, stiffness = 380f))
                }
            }
        }
    ) {
        Box(
            Modifier.graphicsLayer {
                translationX = move.value
                val s = if (held) 1.18f else 1f
                scaleX = s
                scaleY = s
                if (jiggle != null && !held) rotationZ = jiggle.value * 7f * side
            }
        ) { content() }
        if (editing) Box(
            Modifier.matchParentSize()
                .pointerInput(Unit) { detectTapGestures { } }
                .pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { held = true; tick() },
                        onDrag = { change, amount ->
                            change.consume()
                            scope.launch { move.snapTo(move.value + amount.x) }
                        },
                        onDragEnd = {
                            held = false
                            carry[0] = move.value
                            if (!drop(place[0] + place[1] / 2f + move.value)) {
                                carry[0] = 0f
                                scope.launch { move.animateTo(0f, spring(dampingRatio = 0.55f)) }
                            } else tick()
                        },
                        onDragCancel = {
                            held = false
                            scope.launch { move.animateTo(0f, spring(dampingRatio = 0.55f)) }
                        }
                    )
                }
        )
    }
}
