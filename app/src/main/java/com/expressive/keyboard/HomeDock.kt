@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)

package com.expressive.keyboard

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.launch

// ============================================================================
// 12.2.0 beta 53: the floating dock of the Settings home and the little moves of its icons.
//
// The dock is a small dark pill of five round buttons (Home, Look, Input, Tools, App) and a round search button. It looks
// nothing like the tab bar of Plugins and Colors: no labels on the idle buttons, the button you are in grows to show its
// name, and the search button is a filled round button that turns into a squircle with a cross while the search is open.
// The icons keep their Material shapes; each one plays its own short move when pressed, and one icon at a time plays by itself.
// Every animated value is read inside graphicsLayer, so nothing recomposes while an icon moves.
// ============================================================================

/** State shared by the dock, the header with the search button, and the group titles the dock jumps to. */
internal object HomeDock {
    /** Raised by the dock to open the search in the header; the header opens it when the number changes. */
    var searchTick by mutableIntStateOf(0)
    /** Raised by the dock to close the search. */
    var closeTick by mutableIntStateOf(0)
    /** Set by the header: is the search open right now. */
    var searchOpen by mutableStateOf(false)

    /** The group titles of the menu the dock jumps to, in the order of the screen. */
    val titles = listOf("Внешний вид", "Ввод", "Инструменты", "Приложение")
    private val anchors = HashMap<String, LayoutCoordinates>()

    fun place(title: String, coords: LayoutCoordinates?) {
        if (title !in titles) return
        if (coords == null) anchors.remove(title) else anchors[title] = coords
    }

    fun anchor(i: Int): LayoutCoordinates? = anchors[titles[i]]

    suspend fun scrollToSection(scroll: ScrollState, view: LayoutCoordinates?, i: Int, topPx: Float) {
        val target = anchor(i)
        if (target != null && view != null && target.isAttached && view.isAttached) {
            val delta = target.positionInRoot().y - view.positionInRoot().y
            scroll.animateScrollTo((scroll.value + delta - topPx).toInt().coerceAtLeast(0))
        }
    }
}

/** Which icon plays its move by itself right now (the menu changes it every second or so). */
internal object IconPing {
    var current by mutableIntStateOf(-1)
}

internal enum class IconMotion { NONE, WIGGLE, HOP, SPIN, PULSE, SHAKE, SLIDE, FLIP, SWING }

/** The move of the icon of a page: it says something about what the page does. */
internal fun SettingsPage.motion(): IconMotion = when (this) {
    SettingsPage.KEYS, SettingsPage.TOOLBAR, SettingsPage.CLIPBOARD, SettingsPage.HOME, SettingsPage.ABOUT, SettingsPage.WHATS_NEW -> IconMotion.HOP
    SettingsPage.ANIMATIONS, SettingsPage.BETA_PROGRAM -> IconMotion.SPIN
    SettingsPage.EXTRAS, SettingsPage.SIZE, SettingsPage.LAYOUT_PROFILES, SettingsPage.POWER, SettingsPage.TYPING_STATS -> IconMotion.PULSE
    SettingsPage.FEEDBACK, SettingsPage.LONG_PRESS -> IconMotion.SHAKE
    SettingsPage.LAYOUT, SettingsPage.SMART_TOOLS, SettingsPage.GESTURES, SettingsPage.BACKUP, SettingsPage.TYPING -> IconMotion.SLIDE
    SettingsPage.LANGUAGES, SettingsPage.MY_WORDS -> IconMotion.FLIP
    SettingsPage.DIAGNOSTICS -> IconMotion.SWING
    else -> IconMotion.WIGGLE
}

private const val TAU_F = 6.2831855f
private const val PI_F = 3.1415927f
private const val MOTION_MS = 900

private suspend fun Animatable<Float, AnimationVector1D>.runOnce() {
    snapTo(0f)
    animateTo(1f, tween(MOTION_MS, easing = LinearEasing))
}

/** False when the system animations are turned off in Android's developer or accessibility settings. */
@Composable
private fun rememberMotionOn(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }.getOrDefault(true)
    }
}

/**
 * A Material icon with a move. The move plays: while [active] is true (a press), when [playWhen] turns true, and when the menu
 * picks this icon ([id]) to play by itself and it is on the screen. [continuous] turns it round all the time.
 */
@Composable
internal fun MotionIcon(
    icon: ImageVector,
    tint: Color,
    motion: IconMotion,
    modifier: Modifier = Modifier,
    id: Int = -1,
    playWhen: Boolean = false,
    continuous: Boolean = false,
    active: () -> Boolean = { false }
) {
    val motionOn = rememberMotionOn()
    val p = remember { Animatable(0f) }
    val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val screenPx = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    if (motionOn && motion != IconMotion.NONE) {
        LaunchedEffect(Unit) { snapshotFlow { active() }.collect { if (it) p.runOnce() } }
        LaunchedEffect(playWhen) { if (playWhen) p.runOnce() }
        if (id >= 0) LaunchedEffect(Unit) {
            snapshotFlow { IconPing.current }.collect { n ->
                val c = holder[0]
                if (n == id && c != null && c.isAttached) {
                    val b = c.boundsInWindow()
                    if (b.bottom > 0f && b.top < screenPx) p.runOnce()
                }
            }
        }
    }
    val spin = if (continuous && motionOn) {
        rememberInfiniteTransition(label = "iconSpin").animateFloat(
            0f, 360f, infiniteRepeatable(tween(5000, easing = LinearEasing)), label = "iconSpinValue"
        )
    } else null
    Icon(
        icon, null, tint = tint,
        modifier = modifier
            .onPlaced { holder[0] = it }
            .graphicsLayer {
                val t = p.value
                val amp = 1f - t
                when (motion) {
                    IconMotion.WIGGLE -> rotationZ = sin(t * TAU_F * 2f) * amp * 20f
                    IconMotion.HOP -> translationY = -abs(sin(t * PI_F * 2f)) * amp * 5.dp.toPx()
                    IconMotion.SPIN -> rotationZ = t * t * (3f - 2f * t) * 360f
                    IconMotion.PULSE -> {
                        val s = 1f + sin(t * PI_F) * 0.35f
                        scaleX = s
                        scaleY = s
                    }
                    IconMotion.SHAKE -> translationX = sin(t * TAU_F * 4f) * amp * 3.dp.toPx()
                    IconMotion.SLIDE -> translationX = sin(t * TAU_F) * 3.dp.toPx()
                    IconMotion.FLIP -> rotationY = t * 360f
                    IconMotion.SWING -> rotationZ = sin(t * TAU_F * 1.5f) * amp * 35f
                    else -> {}
                }
                if (spin != null) rotationZ = spin.value
            }
    )
}

private class DockEntry(val icon: ImageVector, val en: String, val ru: String, val motion: IconMotion)

private val DOCK = listOf(
    DockEntry(Icons.Rounded.Home, "Home", "Главная", IconMotion.HOP),
    DockEntry(Icons.Rounded.Palette, "Look", "Вид", IconMotion.WIGGLE),
    DockEntry(Icons.Rounded.Keyboard, "Input", "Ввод", IconMotion.HOP),
    DockEntry(Icons.Rounded.Tune, "Tools", "Инстр.", IconMotion.SLIDE),
    DockEntry(Icons.Rounded.Info, "App", "Прил.", IconMotion.HOP)
)

/**
 * The floating dock of the Settings home (phones). It hides while the page scrolls down and comes back when it scrolls up,
 * hides while the keyboard is up, and the button of the group you are looking at grows to show its name.
 */
@Composable
internal fun HomeDockBar(scroll: ScrollState, viewport: () -> LayoutCoordinates?, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val imeUp = WindowInsets.ime.getBottom(density) > 0
    var hidden by remember { mutableStateOf(false) }
    val lockUntil = remember { LongArray(1) }
    val topPx = with(density) { WindowInsets.statusBars.getTop(density).toFloat() + 16.dp.toPx() }

    // hide on the way down, show on the way up (a few dp of travel in one direction first); a jump made by the dock itself is ignored
    LaunchedEffect(scroll) {
        var last = scroll.value
        var acc = 0
        snapshotFlow { scroll.value }.collect { v ->
            val d = v - last
            last = v
            if (SystemClock.uptimeMillis() < lockUntil[0]) {
                acc = 0
            } else {
                if (d != 0) acc = if ((d > 0) == (acc >= 0)) acc + d else d
                if (acc > 40 && v > 400) hidden = true
                else if (acc < -40 || v < 200) hidden = false
            }
        }
    }

    // 0 = Home, 1..4 = the group the middle of the screen is in
    val active by remember {
        derivedStateOf {
            val sv = scroll.value
            val v = viewport()
            if (sv < 0 || v == null || !v.isAttached) 0
            else {
                val limit = v.size.height * 0.45f
                var a = 0
                for (i in HomeDock.titles.indices) {
                    val t = HomeDock.anchor(i)
                    if (t != null && t.isAttached && t.positionInRoot().y - v.positionInRoot().y <= limit) a = i + 1
                }
                a
            }
        }
    }

    AnimatedVisibility(
        visible = !hidden && !imeUp,
        modifier = modifier,
        enter = slideInVertically(spring(dampingRatio = 0.6f, stiffness = 380f)) { it * 2 } + fadeIn(),
        exit = slideOutVertically(tween(180)) { it * 2 } + fadeOut(tween(120))
    ) {
        Row(
            Modifier.navigationBarsPadding().padding(bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(shape = CircleShape, color = cs.inverseSurface, shadowElevation = 8.dp) {
                Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    DOCK.forEachIndexed { i, d ->
                        DockItem(d, i == active) {
                            lockUntil[0] = SystemClock.uptimeMillis() + 1100L
                            hidden = false
                            scope.launch {
                                if (i == 0) scroll.animateScrollTo(0)
                                else HomeDock.scrollToSection(scroll, viewport(), i - 1, topPx)
                            }
                        }
                    }
                }
            }
            val open = HomeDock.searchOpen
            val corner by animateDpAsState(if (open) 18.dp else 28.dp, spring(dampingRatio = 0.5f, stiffness = 400f), label = "dockFabCorner")
            Surface(
                onClick = {
                    if (open) {
                        HomeDock.closeTick = HomeDock.closeTick + 1
                    } else {
                        HomeDock.searchTick = HomeDock.searchTick + 1
                        scope.launch { scroll.animateScrollTo(0) }
                    }
                },
                modifier = Modifier.size(56.dp),
                shape = RoundedCornerShape(corner),
                color = cs.primary,
                contentColor = cs.onPrimary,
                shadowElevation = 8.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    MotionIcon(
                        if (open) Icons.Rounded.Close else Icons.Rounded.Search, cs.onPrimary, IconMotion.WIGGLE,
                        Modifier.size(26.dp), playWhen = open
                    )
                }
            }
        }
    }
}

@Composable
private fun DockItem(entry: DockEntry, on: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val bg = animateColorAsState(if (on) cs.primaryContainer else Color.Transparent, spring(stiffness = 500f), label = "dockBg")
    val fg = animateColorAsState(if (on) cs.onPrimaryContainer else cs.inverseOnSurface, spring(stiffness = 500f), label = "dockFg")
    val interaction = remember { MutableInteractionSource() }
    val pressed = interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed.value) 0.86f else 1f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "dockScale")
    val label = uiL(entry.en, entry.ru)
    Row(
        Modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .height(44.dp)
            .clip(CircleShape)
            .drawBehind { drawRect(bg.value) }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MotionIcon(entry.icon, fg.value, entry.motion, Modifier.size(24.dp), playWhen = on)
        AnimatedVisibility(
            visible = on,
            enter = expandHorizontally(spring(dampingRatio = 0.7f, stiffness = 400f)) + fadeIn(),
            exit = shrinkHorizontally(spring(stiffness = 500f)) + fadeOut()
        ) {
            Text(
                label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold, color = fg.value, maxLines = 1
            )
        }
    }
}
