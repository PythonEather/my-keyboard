package com.expressive.keyboard

import android.content.Context
import android.os.Build
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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

internal object PageBlurPrefs {
    fun on(c: Context) = c.applicationContext.getSharedPreferences("polish", Context.MODE_PRIVATE).getBoolean("page_blur", false)
    fun set(c: Context, v: Boolean) = c.applicationContext.getSharedPreferences("polish", Context.MODE_PRIVATE).edit().putBoolean("page_blur", v).apply()
}

/**
 * 12.2.0 beta 108: motion blur while a settings page moves. Android 12 and newer blur sideways; older versions have no
 * blur effect for views, so they draw two faint trailing copies instead.
 */
@Composable
@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
internal fun AnimatedVisibilityScope.pageBlur(): Modifier {
    val context = LocalContext.current
    val on = remember { PageBlurPrefs.on(context) }
    if (!on) return Modifier
    val amount by transition.animateFloat(transitionSpec = { tween(320) }, label = "pageBlur") {
        if (it == EnterExitState.Visible) 0f else 1f
    }
    return if (Build.VERSION.SDK_INT >= 31) Modifier.graphicsLayer {
        val x = amount * 20.dp.toPx()
        renderEffect = if (x > 0.5f) BlurEffect(x, 0.1f, TileMode.Clamp) else null
    } else Modifier.drawWithContent {
        drawContent()
        val a = amount
        if (a > 0.02f) for (i in 1..2) {
            drawIntoCanvas { canvas ->
                canvas.saveLayer(Rect(0f, 0f, size.width, size.height), Paint().apply { alpha = a * 0.3f / i })
                translate(left = a * 18.dp.toPx() * i) { this@drawWithContent.drawContent() }
                canvas.restore()
            }
        }
    }
}
