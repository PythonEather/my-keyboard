package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

// ============================================================================
// 12.2.0 beta 17: the Tweak tab of PocketKey. It lists the numbers and colours written in the code near the caret. Pick one and change it
// with your finger (drag the bar, tap + or -, move the colour bars) while the real keyboard below keeps running the mod: the code is
// rewritten at once and the mod is put in again a third of a second after the finger moves. The logic is in PocketKeyTweak.kt.
// ============================================================================

/**
 * [source] is the code, [caretLine] the line the caret is on, [selectedStart] the offset of the literal that is open for changing
 * (a literal that is not in the list falls back to the nearest one). [onBump] gets (literal offset, steps, step multiplier),
 * [onColor] gets (literal offset, the colour text to write).
 */
@Composable
internal fun PktPane(
    source: String,
    caretLine: Int,
    selectedStart: Int,
    onSelect: (Int) -> Unit,
    onBump: (Int, Int, Double) -> Unit,
    onColor: (Int, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val literals = remember(source) { PkLiterals.scan(source) }
    var showAll by remember { mutableStateOf(false) }
    var mult by remember { mutableStateOf(1.0) }
    val rows = remember(literals, caretLine, showAll) {
        if (showAll) literals.take(300) else literals.sortedBy { abs(it.line - caretLine) }.take(12).sortedBy { it.start }
    }
    val open = rows.firstOrNull { it.start == selectedStart } ?: rows.minByOrNull { abs(it.line - caretLine) }

    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (showAll) uiL("All numbers and colours (${literals.size})", "Все числа и цвета (${literals.size})")
                else uiL("Near line $caretLine", "Рядом со строкой $caretLine"),
                style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f)
            )
            if (literals.size > 12 || showAll) PktChip(if (showAll) uiL("Near", "Рядом") else uiL("All", "Все")) { showAll = !showAll }
        }
        if (rows.isEmpty()) {
            Text(
                uiL(
                    "No numbers or colours in the code yet. Write one, like size = 24 or \"#FF8800\", and it shows up here.",
                    "В коде пока нет чисел и цветов. Напишите, например, size = 24 или \"#FF8800\", и они появятся здесь."
                ),
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
            )
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp)
            ) {
                items(rows, key = { it.start }) { lit ->
                    PktRow(
                        src = source, lit = lit, open = lit.start == open?.start, mult = mult,
                        onMult = { mult = when (mult) { 1.0 -> 10.0; 10.0 -> 0.1; else -> 1.0 } },
                        onOpen = { onSelect(lit.start) },
                        onSteps = { n -> onBump(lit.start, n, mult) },
                        onColor = { t -> onColor(lit.start, t) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PktRow(
    src: String,
    lit: PkLiteral,
    open: Boolean,
    mult: Double,
    onMult: () -> Unit,
    onOpen: () -> Unit,
    onSteps: (Int) -> Unit,
    onColor: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val snippet = remember(src, lit) { PkLiterals.snippet(src, lit) }
    val accent = cs.primary
    val code = remember(snippet, accent) {
        buildAnnotatedString {
            append(snippet.first)
            addStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold), snippet.second, snippet.third)
        }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(if (open) cs.secondaryContainer else cs.surfaceContainerHigh)
            .clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("L${lit.line}", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, fontFamily = FontFamily.Monospace)
            Text(
                code, fontFamily = FontFamily.Monospace, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = cs.onSurface, modifier = Modifier.weight(1f)
            )
            if (!open) Text(lit.text, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = accent)
        }
        if (open) {
            Spacer(Modifier.height(10.dp))
            if (lit.isColor) {
                PktColorControls(lit, onColor)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PktRound("−") { onSteps(-1) }
                    PktScrub(lit.text, onSteps, Modifier.weight(1f))
                    PktRound("+") { onSteps(1) }
                    PktChip(
                        when (mult) {
                            10.0 -> "×10"
                            0.1 -> "×0.1"
                            else -> "×1"
                        },
                        onMult
                    )
                }
            }
        }
    }
}

/** The bar you drag sideways: every 14 dp is one step. */
@Composable
private fun PktScrub(value: String, onSteps: (Int) -> Unit, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val unit = with(LocalDensity.current) { 14.dp.toPx() }
    var acc by remember { mutableFloatStateOf(0f) }
    val steps by rememberUpdatedState(onSteps)
    Box(
        modifier.height(52.dp).clip(RoundedCornerShape(26.dp)).background(cs.primary).pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragStart = { acc = 0f },
                onDragEnd = { acc = 0f },
                onDragCancel = { acc = 0f }
            ) { change, dx ->
                change.consume()
                acc += dx
                val n = (acc / unit).toInt()
                if (n != 0) {
                    acc -= n * unit
                    steps(n)
                }
            }
        },
        contentAlignment = Alignment.Center
    ) {
        Text("◂   $value   ▸", color = cs.onPrimary, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun PktRound(label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.size(52.dp).clip(CircleShape).background(cs.surfaceContainerHighest).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.headlineSmall, color = cs.onSurface)
    }
}

@Composable
private fun PktChip(label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(cs.tertiaryContainer).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = cs.onTertiaryContainer)
    }
}

/** Shown in the Code tab when the caret is on a number or a colour: one tap opens it in the Tweak tab. */
@Composable
internal fun PktJumpChip(lit: PkLiteral, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(cs.tertiaryContainer).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("🎚", style = MaterialTheme.typography.titleMedium)
        Text(
            uiL("Tweak ", "Настроить ") + lit.text,
            style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = cs.onTertiaryContainer
        )
    }
}

/** Hue, saturation, value (and alpha when the colour has it) as bars to drag. */
@Composable
private fun PktColorControls(lit: PkLiteral, onColor: (String) -> Unit) {
    val base = remember(lit.text) { PkColors.parse(lit.text) } ?: return
    var hsv by remember(lit.start) { mutableStateOf(PkColors.toHsv(base)) }
    var alpha by remember(lit.start) { mutableFloatStateOf(base.a / 255f) }
    val pushed by rememberUpdatedState(onColor)
    val baseNow by rememberUpdatedState(base)

    fun push(h: Float, s: Float, v: Float, a: Float) {
        hsv = floatArrayOf(h, s, v)
        alpha = a
        val c = PkColors.fromHsv(h, s, v, baseNow.copy(a = (a * 255f).roundToInt().coerceIn(0, 255)))
        pushed(PkColors.format(c))
    }

    val h = hsv[0]
    val s = hsv[1]
    val v = hsv[2]
    val now = Color.hsv(h.coerceIn(0f, 359.9f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(now.copy(alpha = if (base.hasAlpha) alpha else 1f)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PktBar(
                h / 360f,
                Brush.horizontalGradient(listOf(0f, 60f, 120f, 180f, 240f, 300f, 359.9f).map { Color.hsv(it, 1f, 1f) })
            ) { f -> push(f * 360f, s, v, alpha) }
            PktBar(
                s,
                Brush.horizontalGradient(listOf(Color.hsv(h.coerceIn(0f, 359.9f), 0f, v.coerceIn(0f, 1f)), Color.hsv(h.coerceIn(0f, 359.9f), 1f, v.coerceIn(0f, 1f))))
            ) { f -> push(h, f, v, alpha) }
            PktBar(
                v,
                Brush.horizontalGradient(listOf(Color.hsv(h.coerceIn(0f, 359.9f), s.coerceIn(0f, 1f), 0f), Color.hsv(h.coerceIn(0f, 359.9f), s.coerceIn(0f, 1f), 1f)))
            ) { f -> push(h, s, f, alpha) }
            if (base.hasAlpha) {
                PktBar(alpha, Brush.horizontalGradient(listOf(now.copy(alpha = 0f), now.copy(alpha = 1f)))) { f -> push(h, s, v, f) }
            }
        }
    }
}

/** A bar with a colour gradient: tap or drag to set a value between 0 and 1. */
@Composable
private fun PktBar(fraction: Float, brush: Brush, onFraction: (Float) -> Unit) {
    val pick by rememberUpdatedState(onFraction)
    Box(
        Modifier.fillMaxWidth().height(30.dp).clip(RoundedCornerShape(15.dp)).background(brush)
            .pointerInput(Unit) {
                detectTapGestures { p -> pick((p.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    pick((change.position.x / size.width).coerceIn(0f, 1f))
                }
            }
            .drawBehind {
                drawCircle(
                    Color.White, radius = size.height / 2f - 3.dp.toPx(),
                    center = Offset(fraction.coerceIn(0f, 1f) * size.width, size.height / 2f), style = Stroke(width = 3.dp.toPx())
                )
            }
    )
}
