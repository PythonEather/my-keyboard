package com.expressive.keyboard

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** Editing the keys on the real keyboard: hold a key to move it, drag its corner line to resize it. */
internal object KeyEdit {
    const val ID = "key_edit"
    var on by mutableStateOf(false)
    var dragId by mutableStateOf<String?>(null)
    /** Sizes while a corner is being dragged: layout id to sizes. */
    var draft by mutableStateOf<Pair<String, Map<String, Float>>?>(null)
    val places = HashMap<String, Offset>()
    val bounds = HashMap<String, Rect>()
    val carry = HashMap<String, Offset>()

    fun off() {
        on = false
        dragId = null
        draft = null
        places.clear()
        bounds.clear()
        carry.clear()
    }

    fun toggle() {
        if (on) off() else on = true
    }
}

/**
 * Own key sizes, kept next to the own key places ("user_layouts"), so the reset on the Layout page clears them too
 * and the settings backup carries them. "q#0=1.5" is a key's width, "row#0=1.2" the height of the bottom row.
 */
internal object KeySizes {
    const val PREFIX = "size:"

    fun parse(list: List<String>?): Map<String, Float> = list.orEmpty().mapNotNull { s ->
        val at = s.lastIndexOf('=')
        val v = if (at > 0) s.substring(at + 1).toFloatOrNull() else null
        if (v == null) null else s.substring(0, at) to v
    }.toMap()

    /** A lasting name for every key (spacers have none). */
    fun ids(rows: List<KeyRow>): List<List<String?>> {
        val seen = HashMap<String, Int>()
        return rows.map { r ->
            r.keys.map { k ->
                if (k.type == KeyType.SPACER) null else {
                    val t = UserLayouts.token(k)
                    val n = seen.getOrDefault(t, 0)
                    seen[t] = n + 1
                    "$t#$n"
                }
            }
        }
    }

    fun apply(rows: List<KeyRow>, sizes: Map<String, Float>): List<KeyRow> {
        if (sizes.isEmpty()) return rows
        val ids = ids(rows)
        return rows.mapIndexed { ri, r ->
            KeyRow(r.keys.mapIndexed { i, k ->
                val w = ids[ri][i]?.let { sizes[it] }
                if (w == null) k else k.copy(weight = w.coerceIn(0.4f, 12f))
            }, r.heightWeight)
        }
    }

    /** Swap two keys with the same saving the Layout page uses. */
    fun swap(context: Context, rows: List<KeyRow>, user: Map<String, List<String>>, layoutId: String, a: String, b: String): Boolean {
        fun say(ru: String, en: String): Boolean {
            Toast.makeText(context, ts(ru, en), Toast.LENGTH_SHORT).show()
            return false
        }
        if (user.containsKey(FullLayouts.id(layoutId))) return say("В своём полном макете клавиши меняются текстом", "Move keys of a full custom layout in its text")
        val ids = ids(rows)
        val ar = ids.indexOfFirst { a in it }
        val br = ids.indexOfFirst { b in it }
        if (ar < 0 || br < 0) return false
        val numbers = rows.first().heightWeight == KeyboardLayouts.NUMBER_ROW_WEIGHT
        if (numbers && (ar == 0) != (br == 0)) return say("Ряд цифр меняется только внутри себя", "Number keys stay in the number row")
        val ka = rows[ar].keys[ids[ar].indexOf(a)]
        val kb = rows[br].keys[ids[br].indexOf(b)]
        if (UserLayouts.token(ka) == UserLayouts.token(kb)) return false
        if (ar != br && (ka.type != KeyType.CHARACTER || kb.type != KeyType.CHARACTER)) {
            return say("Служебные клавиши двигаются только в своём ряду", "Special keys move inside their own row")
        }
        val grid = rows.map { r -> r.keys.filter { it.type != KeyType.SPACER }.toMutableList() }
        val ai = ids[ar].filterNotNull().indexOf(a)
        val bi = ids[br].filterNotNull().indexOf(b)
        grid[ar][ai] = kb
        grid[br][bi] = ka
        val section = if (numbers && ar == 0) UserLayouts.NUMBERS else layoutId
        val part = if (!numbers) grid else if (ar == 0) grid.take(1) else grid.drop(1)
        UserLayouts.save(context, user, section, UserLayouts.encode(part))
        return true
    }
}

/**
 * One key in edit mode. The picture wiggles and follows the finger inside graphicsLayer (no recomposition);
 * the touch areas above it stay in place, so the key under them never types.
 */
@Composable
internal fun EditKey(
    id: String,
    order: Int,
    weight: Float,
    rowWeight: Float,
    rowScale: Float,
    wiggle: State<Float>?,
    enter: State<Float>,
    palette: KeyPalette,
    onTick: () -> Unit,
    onResize: (Float, Float) -> Unit,
    onResizeEnd: () -> Unit,
    onDrop: (String) -> Boolean,
    modifier: Modifier,
    onTap: (() -> Unit)? = null,
    content: @Composable (Modifier) -> Unit
) {
    val scope = rememberCoroutineScope()
    val move = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var held by remember { mutableStateOf(false) }
    val lift = animateFloatAsState(if (held) 1f else 0f, spring(dampingRatio = 0.45f, stiffness = 500f), label = "keyLift")
    val now by rememberUpdatedState(floatArrayOf(weight, rowWeight, rowScale))
    val tick by rememberUpdatedState(onTick)
    val resize by rememberUpdatedState(onResize)
    val resizeEnd by rememberUpdatedState(onResizeEnd)
    val drop by rememberUpdatedState(onDrop)
    val tap by rememberUpdatedState(onTap)
    var width by remember { mutableFloatStateOf(1f) }
    var height by remember { mutableFloatStateOf(1f) }
    val slack = with(LocalDensity.current) { 14.dp.toPx() }

    Box(
        modifier.zIndex(if (held) 2f else 0f).onGloballyPositioned { c ->
            val p = c.positionInRoot()
            width = c.size.width.toFloat()
            height = c.size.height.toFloat()
            KeyEdit.bounds[id] = Rect(p, c.size.toSize())
            val old = KeyEdit.places.put(id, p)
            // the key moved to a new place: fly there from the old one
            if (old != null && (old - p).getDistance() > 1f) {
                val from = old - p + (KeyEdit.carry.remove(id) ?: Offset.Zero)
                scope.launch {
                    move.snapTo(from)
                    move.animateTo(Offset.Zero, spring(dampingRatio = 0.62f, stiffness = 380f))
                }
            }
        }
    ) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val e = enter.value
                val up = lift.value
                translationX = move.value.x
                translationY = move.value.y
                val s = 1f - 0.07f * e + 0.2f * up
                scaleX = s
                scaleY = s
                val w = wiggle
                if (w != null && !held) rotationZ = sin(w.value * 2f * PI.toFloat() + order * 1.9f) * 1.6f * e / weight.coerceAtLeast(1f)
                shape = RoundedCornerShape(12.dp)
                shadowElevation = 14.dp.toPx() * up
            }
        ) {
            content(Modifier.fillMaxSize())
            // the curved corner line, like the one in the iOS control centre
            Canvas(Modifier.align(Alignment.BottomEnd).size(22.dp).graphicsLayer {
                val e = enter.value
                alpha = e.coerceIn(0f, 1f)
                scaleX = e
                scaleY = e
            }) {
                val line = 4.dp.toPx()
                val d = size.minDimension * 1.3f
                val at = Offset(size.width - d - line, size.height - d - line)
                drawArc(Color(0x66000000), 10f, 70f, false, at, Size(d, d), style = Stroke(line + 2.dp.toPx(), cap = StrokeCap.Round))
                drawArc(palette.accent, 10f, 70f, false, at, Size(d, d), style = Stroke(line, cap = StrokeCap.Round))
            }
        }
        // hold and drag: move
        Box(
            Modifier.matchParentSize()
                .pointerInput(id) { detectTapGestures { tap?.invoke() } }
                .pointerInput(id) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            held = true
                            KeyEdit.dragId = id
                            tick()
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            scope.launch { move.snapTo(move.value + amount) }
                        },
                        onDragEnd = {
                            held = false
                            KeyEdit.dragId = null
                            KeyEdit.carry[id] = move.value
                            if (!drop(id)) {
                                KeyEdit.carry.remove(id)
                                scope.launch { move.animateTo(Offset.Zero, spring(dampingRatio = 0.55f)) }
                            }
                        },
                        onDragCancel = {
                            held = false
                            KeyEdit.dragId = null
                            scope.launch { move.animateTo(Offset.Zero, spring(dampingRatio = 0.55f)) }
                        }
                    )
                }
        )
        // drag the corner: sideways for the key's width, up or down for the row's height
        Box(
            Modifier.align(Alignment.BottomEnd).size(26.dp).pointerInput(id) {
                var startWeight = 1f
                var others = 1f
                var startScale = 1f
                var startWidth = 1f
                var startHeight = 1f
                var total = Offset.Zero
                var lastWeight = 1f
                var lastScale = 1f
                detectDragGestures(
                    onDragStart = {
                        startWeight = now[0]
                        others = (now[1] - now[0]).coerceAtLeast(0.1f)
                        startScale = now[2]
                        startWidth = width.coerceAtLeast(1f)
                        startHeight = height.coerceAtLeast(1f)
                        total = Offset.Zero
                        lastWeight = startWeight
                        lastScale = startScale
                        held = true
                        tick()
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        total += amount
                        // the edge of the key follows the finger
                        val rowPx = startWidth * (startWeight + others) / startWeight
                        val share = ((startWidth + total.x) / rowPx).coerceIn(0.04f, 0.8f)
                        val w = ((share * others / (1f - share)) * 8f).roundToInt() / 8f
                        val dy = if (total.y > slack) total.y - slack else if (total.y < -slack) total.y + slack else 0f
                        val h = ((startScale * (1f + dy / startHeight)).coerceIn(0.7f, 1.6f) * 20f).roundToInt() / 20f
                        val nw = w.coerceIn(0.5f, 12f)
                        if (nw != lastWeight || h != lastScale) {
                            lastWeight = nw
                            lastScale = h
                            resize(nw, h)
                            tick()
                        }
                    },
                    onDragEnd = { held = false; resizeEnd() },
                    onDragCancel = { held = false; resizeEnd() }
                )
            }
        )
    }
}
