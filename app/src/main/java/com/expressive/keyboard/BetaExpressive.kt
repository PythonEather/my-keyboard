package com.expressive.keyboard

import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// 12.2.0 beta 56: playful hero cards and a little burst of dots when a switch tile turns on.

/** The one bold card of a page. It pops in, and its cookie slowly turns (turning is read only while drawing). */
@Composable
internal fun BetaHero(big: String, sub: String, icon: ImageVector) {
    val cs = MaterialTheme.colorScheme
    val spec = remember { WavySpec.of(ExpressiveShapePreset.COOKIE_12) }
    val turn = rememberInfiniteTransition(label = "hero")
        .animateFloat(0f, 360f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "heroTurn")
    val enter = remember { Animatable(0.85f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 300f)) }
    Row(
        Modifier.fillMaxWidth().graphicsLayer { scaleX = enter.value; scaleY = enter.value }
            .clip(RoundedCornerShape(40.dp, 40.dp, 40.dp, 12.dp)).background(cs.primary).padding(22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(big, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.ExtraBold, color = cs.onPrimary)
            Text(sub, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = cs.onPrimary)
        }
        Box(Modifier.size(76.dp).wavyBackground(spec, PlayButter) { turn.value }, contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(34.dp), tint = PlayInk)
        }
    }
}

internal val PlayButter = Color(0xFFFFD45C)
internal val PlayInk = Color(0xFF2E1608)

/** Two big numbers side by side, with mirrored corners. */
@Composable
internal fun BetaStatPair(first: String, firstLabel: String, second: String, secondLabel: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Triple(first, firstLabel, true), Triple(second, secondLabel, false)).forEach { (value, label, left) ->
            Column(
                Modifier.weight(1f)
                    .clip(if (left) RoundedCornerShape(40.dp, 12.dp, 40.dp, 40.dp) else RoundedCornerShape(12.dp, 40.dp, 40.dp, 40.dp))
                    .background(if (left) PlayButter else cs.primaryContainer).padding(20.dp)
            ) {
                val ink = if (left) PlayInk else cs.onPrimaryContainer
                Text(value, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black, color = ink)
                Text(label, style = MaterialTheme.typography.labelLarge, color = ink)
            }
        }
    }
}

/** Ten dots fly out when [checked] changes to true. Nothing is drawn (or animated) otherwise. */
@Composable
internal fun Modifier.burstOn(checked: Boolean): Modifier {
    val cs = MaterialTheme.colorScheme
    val progress = remember { Animatable(1f) }
    var before by remember { mutableStateOf(checked) }
    LaunchedEffect(checked) {
        val turnedOn = checked && !before
        before = checked
        if (turnedOn) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(600, easing = FastOutSlowInEasing))
        } else progress.snapTo(1f)
    }
    return drawWithContent {
        drawContent()
        val t = progress.value
        if (t < 1f) repeat(10) { i ->
            val a = i * 0.6283f
            val r = size.minDimension * (0.45f + 0.9f * t)
            val color = if (i % 2 == 0) cs.tertiary else cs.primary
            drawCircle(color.copy(alpha = 1f - t), 3.5.dp.toPx() * (1f - t * 0.5f),
                center + Offset(kotlin.math.cos(a) * r, kotlin.math.sin(a) * r))
        }
    }
}
