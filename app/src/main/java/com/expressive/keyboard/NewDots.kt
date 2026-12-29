package com.expressive.keyboard

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/** 12.2.1 beta 48: a small dot on pages with something new. It goes away once the page is opened. */
internal object NewDots {
    /** Change this (and [pages]) when a new round of features should get dots again. */
    private const val WAVE = "12.2.1"
    private val pages: Set<SettingsPage>
        get() = setOf(SettingsPage.WHATS_NEW, SettingsPage.THEMES, SettingsPage.COLORS, SettingsPage.KEYS, SettingsPage.TOOLBAR, SettingsPage.GESTURES)

    private var seen by mutableStateOf<Set<String>?>(null)

    private fun prefs(context: Context) = context.getSharedPreferences("new_dots", Context.MODE_PRIVATE)

    fun load(context: Context) {
        if (seen != null) return
        var saved = prefs(context).getString(WAVE, null)
        if (saved == null) {
            // a fresh install gets no dots: everything is new there
            val fresh = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).let { it.firstInstallTime == it.lastUpdateTime }
            }.getOrDefault(false)
            saved = if (fresh) pages.joinToString(",") { it.name } else ""
            prefs(context).edit().putString(WAVE, saved).apply()
        }
        seen = saved.split(",").toSet()
    }

    fun has(page: SettingsPage): Boolean = seen.let { it != null && page in pages && page.name !in it }

    fun open(context: Context, page: SettingsPage) {
        load(context)
        if (!has(page)) return
        val next = seen.orEmpty() + page.name
        seen = next
        prefs(context).edit().putString(WAVE, next.joinToString(",")).apply()
    }
}

/** A little red cookie at the top end: pops in, turns once, then sits still so it costs nothing. */
@Composable
internal fun Modifier.newDot(page: SettingsPage, inset: Dp = 12.dp): Modifier {
    val context = LocalContext.current
    remember { NewDots.load(context) }
    if (!NewDots.has(page)) return this
    val color = MaterialTheme.colorScheme.error
    val ring = MaterialTheme.colorScheme.surface
    val pop = remember { Animatable(0f) }
    val turn = remember { Animatable(0f) }
    val path = remember { Path() }
    LaunchedEffect(Unit) {
        delay(450)
        pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 300f))
        turn.animateTo(1f, tween(1200))
    }
    return this.drawWithContent {
        drawContent()
        val r = 5.5.dp.toPx() * pop.value
        if (r <= 0f) return@drawWithContent
        val x = if (layoutDirection == LayoutDirection.Rtl) inset.toPx() else size.width - inset.toPx()
        val center = Offset(x, inset.toPx())
        val phase = turn.value * 2f * PI.toFloat()
        path.reset()
        for (i in 0..36) {
            val a = i / 36f * 2f * PI.toFloat()
            val rr = r * (1f + 0.14f * cos(6f * a + phase))
            val px = center.x + rr * cos(a)
            val py = center.y + rr * sin(a)
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        drawCircle(ring, r * 1.5f, center)
        drawPath(path, color)
    }
}
