package com.expressive.keyboard

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity

// 12.2.0 beta 54: the settings screens with the floating bar, live waves and springy controls.

/** The pages that got the beta 54 layout: floating tab bar, pinned preview, moving waves. */
internal val EXPRESSIVE_PAGES = setOf(SettingsPage.SIZE, SettingsPage.KEYS, SettingsPage.ANIMATIONS, SettingsPage.EXTRAS,
    SettingsPage.GESTURES, SettingsPage.TYPING, SettingsPage.FEEDBACK, SettingsPage.TOOLBAR, SettingsPage.LANGUAGES)

/** Every page whose tabs live in the floating bar. */
internal val FLOATING_PAGES = CONCEPT_PAGES + EXPRESSIVE_PAGES

/** One shared wave phase for all sliders of a page. It is read only while drawing, so nothing recomposes. Null means still. */
internal val LocalWavePhase = compositionLocalOf<State<Float>?> { null }

@Composable
internal fun rememberWavePhase(enabled: Boolean): State<Float>? {
    if (!enabled) return null
    val transition = rememberInfiniteTransition(label = "wave")
    return transition.animateFloat(
        0f, 6.2831855f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "wavePhase"
    )
}

/** The badge of a switch makes a full springy turn when the switch goes on, and turns back when it goes off. */
@Composable
internal fun Modifier.spinOn(checked: Boolean): Modifier {
    val turn = animateFloatAsState(if (checked) 360f else 0f, spring(dampingRatio = 0.45f, stiffness = 200f), label = "badgeSpin")
    return graphicsLayer { rotationZ = turn.value }
}

/** True while a keyboard covers the bottom of the screen: the floating bar gets out of its way. */
@Composable
internal fun keyboardUp(): Boolean = WindowInsets.ime.getBottom(LocalDensity.current) > 0
