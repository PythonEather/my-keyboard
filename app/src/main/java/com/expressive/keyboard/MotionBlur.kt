package com.expressive.keyboard

import android.content.Context
import android.os.Build
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sin

/** 12.2.0 beta 109: the motion blur settings, kept as state so a switch works at once. */
internal object MotionBlur {
    var pages by mutableStateOf(false)
        private set
    var panels by mutableStateOf(false)
        private set
    var strength by mutableStateOf(1f)
        private set
    private var loaded = false

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("polish", Context.MODE_PRIVATE)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(c)
        pages = p.getBoolean("page_blur", false)
        panels = p.getBoolean("panel_blur", false)
        strength = p.getFloat("blur_strength", 1f)
    }

    fun set(c: Context, pages: Boolean = this.pages, panels: Boolean = this.panels, strength: Float = this.strength) {
        this.pages = pages
        this.panels = panels
        this.strength = strength
        prefs(c).edit().putBoolean("page_blur", pages).putBoolean("panel_blur", panels).putFloat("blur_strength", strength).apply()
    }
}

/**
 * [amount] is 0 (still) to 1 (fast). Android 12 and newer: a real sideways blur. Older Android has no blur effect for views,
 * so it is imitated with four strong shifted copies.
 */
internal fun Modifier.motionTrail(amount: () -> Float): Modifier =
    if (Build.VERSION.SDK_INT >= 31) graphicsLayer {
        val x = amount() * 36.dp.toPx() * MotionBlur.strength
        renderEffect = if (x > 0.5f) BlurEffect(x, 0.1f, TileMode.Clamp) else null
    } else drawWithContent {
        drawContent()
        val a = amount()
        if (a > 0.02f) {
            val spread = a * 56.dp.toPx() * MotionBlur.strength
            for (step in floatArrayOf(-1f, -0.5f, 0.5f, 1f)) drawIntoCanvas { canvas ->
                canvas.saveLayer(Rect(0f, 0f, size.width, size.height), Paint().apply { alpha = if (abs(step) > 0.7f) 0.3f else 0.45f })
                translate(left = spread * step) { this@drawWithContent.drawContent() }
                canvas.restore()
            }
        }
    }

@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
private fun AnimatedVisibilityScope.blurAmount(ms: Int): State<Float> =
    transition.animateFloat(transitionSpec = { tween(ms) }, label = "motionBlur") { if (it == EnterExitState.Visible) 0f else 1f }

@Composable
internal fun AnimatedVisibilityScope.pageBlur(): Modifier {
    MotionBlur.load(LocalContext.current)
    if (!MotionBlur.pages) return Modifier
    val amount = blurAmount(360)
    return Modifier.motionTrail { amount.value }
}

/** The keyboard panels. With the option off the content is composed exactly as before, with nothing around it. */
@Composable
internal fun AnimatedVisibilityScope.PanelBlur(content: @Composable () -> Unit) {
    MotionBlur.load(LocalContext.current)
    if (!MotionBlur.panels) content()
    else {
        val amount = blurAmount(220)
        Box(Modifier.motionTrail { amount.value }) { content() }
    }
}

@Composable
internal fun MotionBlurCard() {
    val context = LocalContext.current
    MotionBlur.load(context)
    var right by remember { mutableStateOf(false) }
    val t by animateFloatAsState(if (right) 1f else 0f, tween(700, easing = FastOutSlowInEasing), label = "blurDemo")
    val cs = MaterialTheme.colorScheme
    AnimStack {
        Text(tr("Motion blur"), Modifier.padding(start = 4.dp), style = androidx.compose.material3.MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold)
        AnimGroup {
            AnimSwitchRow("Settings pages", "Blur while a page slides in", MotionBlur.pages) { MotionBlur.set(context, pages = it) }
            AnimSwitchRow("Keyboard panels", "Blur when emoji, clipboard and other panels open", MotionBlur.panels) { MotionBlur.set(context, panels = it) }
            AnimValueRow("Strength", MotionBlur.strength, 0.4f..2f, { "${(it * 100).toInt()}%" }) { MotionBlur.set(context, strength = it) }
        }
        Box(Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(24.dp)).background(cs.surface)) {
            Box(Modifier.fillMaxSize().motionTrail { abs(sin(t * Math.PI.toFloat())) }) {
                Box(Modifier.padding(start = 56.dp + 180.dp * t, top = 16.dp).size(40.dp).clip(RoundedCornerShape(14.dp)).background(cs.primary))
            }
        }
        FilledTonalButton(onClick = { right = !right }) { Text(tr("Play preview")) }
    }
}
