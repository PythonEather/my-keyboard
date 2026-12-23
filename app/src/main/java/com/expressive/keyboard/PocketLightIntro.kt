package com.expressive.keyboard

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay

/**
 * 12.1.0 beta 79: the PocketLight button on Plugins and mods is a Launch button. It plays this intro (the PocketLight logo fades and grows
 * out of black, a blue ring spreads behind it, a white glow breathes) and then opens the Studio start screen. The old "coming soon" page is gone.
 * Tap to skip, Back to cancel. With the system animations turned off the intro is a short pause. Every moving value is read in the draw phase,
 * so the intro does not recompose while it plays.
 */
private val PL_RING = Color(0xFF8CB4F0)

@Composable
internal fun PocketLightIntro(onDone: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val still = remember { runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false) }
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        HideSystemBarsInDialog()
        // black in every theme: light status bar icons would vanish on it
        val dialogView = LocalView.current
        SideEffect {
            val w = (dialogView.parent as? DialogWindowProvider)?.window
            if (w != null) {
                val c = WindowCompat.getInsetsController(w, dialogView)
                c.isAppearanceLightStatusBars = false
                c.isAppearanceLightNavigationBars = false
                // no window fade and no white first frame while the screen turns
                w.setWindowAnimations(0)
                w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
            }
        }
        val enter = remember { Animatable(0f) }
        val leave = remember { Animatable(0f) }
        val glow = rememberInfiniteTransition(label = "plIntroGlow").animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1700, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "plIntroGlowT"
        )
        val doneNow = rememberUpdatedState(onDone)
        val finish: () -> Unit = remember {
            var called = false
            val f: () -> Unit = { if (!called) { called = true; doneNow.value() } }
            f
        }
        LaunchedEffect(Unit) {
            if (still) {
                delay(350)
                finish()
                return@LaunchedEffect
            }
            delay(250)   // the screen is turning to landscape while the intro starts
            enter.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
            delay(650)
            leave.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
            finish()
        }
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() },
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val e = enter.value
                val fade = 1f - leave.value
                val c = Offset(size.width / 2f, size.height / 2f)
                val gr = 230.dp.toPx()
                val ga = (0.10f + 0.10f * glow.value) * e * fade
                drawCircle(
                    brush = Brush.radialGradient(listOf(Color.White.copy(alpha = ga), Color.Transparent), center = c, radius = gr),
                    radius = gr, center = c
                )
                // the ring spreads out and fades as the logo settles
                val rr = (70.dp.toPx() + 190.dp.toPx() * e)
                drawCircle(PL_RING.copy(alpha = (1f - e) * 0.55f * fade), radius = rr, center = c, style = Stroke(width = 2.dp.toPx()))
            }
            Image(
                painterResource(R.drawable.pocketlight_logo), "PocketLight",
                modifier = Modifier.width(240.dp).graphicsLayer {
                    val e = enter.value
                    val l = leave.value
                    alpha = e * (1f - l)
                    val s = (0.78f + 0.22f * e) * (1f + 0.08f * l)
                    scaleX = s
                    scaleY = s
                },
                contentScale = ContentScale.FillWidth
            )
        }
    }
}

/**
 * 12.1.0 beta 47: keeps the screen in landscape while this is in the composition and puts the old direction back when it leaves. Used for
 * Plugin Studio opened from PocketLight. MainActivity handles the turn itself (configChanges), so the open Studio is not rebuilt by it.
 */
@Composable
internal fun LandscapeWhileOpen() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        var c: android.content.Context? = context
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        val act = c as? android.app.Activity
        val before = act?.requestedOrientation
        act?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { if (act != null && before != null) act.requestedOrientation = before }
    }
}

/**
 * 12.1.0 beta 80: hides the status and navigation bars of the dialog window this is composed in, so PocketLight (the intro, the start screen and
 * the landscape Studio) is full screen. A swipe from the screen edge shows the bars for a moment. A dialog window is gone when it closes, so
 * nothing has to be put back, and the app's own window keeps its bars.
 */
@Composable
internal fun HideSystemBarsInDialog() {
    val view = LocalView.current
    SideEffect {
        val w = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        val c = WindowCompat.getInsetsController(w, view)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }
}
