package com.expressive.keyboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * 12.2.0 beta 90: the opening of the app and the loading of the Community tab.
 * The app used to show an empty window while the plugins and icons were read on the main thread; now a splash is on the screen first
 * and that work runs behind it, one step at a time, with a frame drawn between the steps so the animation keeps moving.
 */

/** The splash: a big wavy shape with the keyboard icon that pops in, breathes and turns, the name under it and the morphing loading shape. */
@Composable
internal fun AppLaunchSplash(settings: KeyboardSettings) {
    val cs = MaterialTheme.colorScheme
    val spec = remember(settings.shapeAmount) { WavySpec.of(ExpressiveShapePreset.COOKIE_12).accent(settings) }
    val pop = remember { Animatable(0.5f) }
    val fade = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { fade.animateTo(1f, tween(260)) }
        pop.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessLow))
    }
    val t = rememberInfiniteTransition(label = "launch")
    val rot by t.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "launchRot")
    val breathe by t.animateFloat(
        1f, 1.07f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "launchBreathe"
    )
    Box(Modifier.fillMaxSize().background(cs.background), contentAlignment = Alignment.Center) {
        Column(
            Modifier.graphicsLayer { alpha = fade.value },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            Box(
                Modifier
                    .size(132.dp)
                    .graphicsLayer {
                        val s = pop.value * breathe
                        scaleX = s
                        scaleY = s
                    }
                    .wavyBackground(spec, cs.primaryContainer) { rot },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Keyboard, null, tint = cs.onPrimaryContainer,
                    modifier = Modifier.size(56.dp).graphicsLayer { rotationZ = (pop.value - 1f) * -50f }
                )
            }
            Text("Expressive Keyboard Pro", style = MaterialTheme.typography.titleLargeEmphasized, color = cs.onSurface)
            LoadingIndicator(Modifier.size(40.dp), color = cs.primary)
        }
    }
}

/**
 * Shows the splash, runs [warmUp] behind it (on the main thread, as before: these objects are shared with the keyboard service),
 * then lets the splash grow and fade while the real screen scales in. The screen is not composed before the work is done.
 */
@Composable
internal fun AppLaunchGate(settings: KeyboardSettings, warmUp: List<() -> Unit>, content: @Composable () -> Unit) {
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // first frame: the splash is drawn before any work starts
        androidx.compose.runtime.withFrameNanos { }
        for (step in warmUp) {
            runCatching { step() }
            androidx.compose.runtime.withFrameNanos { }
        }
        ready = true
    }
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = ready,
            enter = fadeIn(tween(380)) + scaleIn(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow), initialScale = 0.94f),
            exit = fadeOut(tween(120))
        ) { content() }
        AnimatedVisibility(
            visible = !ready,
            enter = fadeIn(tween(0)),
            exit = fadeOut(tween(320)) + scaleOut(tween(380), targetScale = 1.18f)
        ) { AppLaunchSplash(settings) }
    }
}

/** A row that slides up, grows and fades in; [index] staggers the rows one after another (the first eight only). */
@Composable
internal fun Modifier.staggerIn(index: Int): Modifier {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index.coerceIn(0, 8) * 45L)
        p.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow))
    }
    return this.graphicsLayer {
        alpha = p.value.coerceIn(0f, 1f)
        translationY = (1f - p.value) * 36.dp.toPx()
        val s = 0.94f + 0.06f * p.value
        scaleX = s
        scaleY = s
    }
}

@Composable
private fun rememberShimmer(): Brush {
    val base = MaterialTheme.colorScheme.onSurfaceVariant
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(-300f, 1000f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "shimmerX")
    return Brush.linearGradient(
        listOf(base.copy(alpha = 0.08f), base.copy(alpha = 0.22f), base.copy(alpha = 0.08f)),
        start = Offset(x, 0f), end = Offset(x + 320f, 140f)
    )
}

/** What the Community tab shows while the catalog is being read: the morphing shape and rows of shimmering placeholders. */
@Composable
internal fun CommunityLoading() {
    val cs = MaterialTheme.colorScheme
    val shimmer = rememberShimmer()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LoadingIndicator(Modifier.size(36.dp), color = cs.primary)
            Text(tr("Loading plugins…"), style = MaterialTheme.typography.titleMediumEmphasized, color = cs.onSurfaceVariant)
        }
        for (i in 0 until 4) {
            Row(
                Modifier.staggerIn(i).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceVariant).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(shimmer))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth(0.55f).height(14.dp).clip(RoundedCornerShape(7.dp)).background(shimmer))
                    Box(Modifier.fillMaxWidth().height(11.dp).clip(RoundedCornerShape(6.dp)).background(shimmer))
                    Box(Modifier.width(110.dp).height(9.dp).clip(RoundedCornerShape(5.dp)).background(shimmer))
                }
            }
        }
    }
}
