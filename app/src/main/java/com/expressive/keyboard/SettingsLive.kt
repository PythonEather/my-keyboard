package com.expressive.keyboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ============================================================================
// 12.0.0 beta 2: pieces of the new settings look that more than one page uses
//   - StatTile / StatGrid: the dashboard tiles (Diagnostics)
//   - PinnedBar: a bar that stays at the bottom of a page while the page scrolls (Share report, live preview)
//   - AnimLivePreview: a small keyboard on the Animations page. The press animation, the neighbours' push and the colour
//     wave on ?123 / Enter run through the same code as the real keyboard (Anims.apply, KeyPush, ButtonWash), and the
//     panel and open transitions use the same Transitions. The bubble above the key is a close copy of the real one.
// ============================================================================

internal class StatSpec(val icon: ImageVector, val label: String, val value: String, val unit: String? = null)

/** One tile of the dashboard: a cookie icon and a label, and under them a big number with its unit. */
@Composable
internal fun StatTile(spec: StatSpec, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(28.dp)).background(glassSurface(cs.surfaceBright)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IconBadge(spec.icon)
            Text(
                tr(spec.label), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                spec.value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold,
                color = cs.onSurface, maxLines = 1
            )
            if (spec.unit != null) {
                Text(
                    spec.unit, Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant, maxLines = 1
                )
            }
        }
    }
}

/** Tiles two to a row, all tiles of a row as tall as the tallest. */
@Composable
internal fun StatGrid(tiles: List<StatSpec>) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in tiles.chunked(2)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (t in row) StatTile(t, Modifier.weight(1f).fillMaxHeight())
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/**
 * Puts [content] in a bar under the page, outside the scrolling part. It belongs to [page] and goes away with it, so a page
 * that is sliding out never shows the bar of the page that is sliding in. The bar looks after the navigation bar itself.
 */
@Composable
internal fun PinnedBar(page: SettingsPage, content: @Composable () -> Unit) {
    val latest by rememberUpdatedState(content)
    DisposableEffect(page) {
        val mine: @Composable () -> Unit = { latest() }
        SettingsNav.pinned = page to mine
        onDispose { if (SettingsNav.pinned?.second === mine) SettingsNav.pinned = null }
    }
}

// ----------------------------------------------------------------------------------------- live preview

private class PreviewKey {
    val press = Animatable(0f)
    val wash = Animatable(0f)
    var coords by mutableStateOf<LayoutCoordinates?>(null)
    var down by mutableStateOf(false)
}

private fun PreviewKey.pressDown(scope: CoroutineScope, speed: Float, washKey: Boolean) {
    if (down) return
    down = true
    KeyPush.press(coords, scope)
    if (washKey) ButtonWash.play(wash, scope)
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        press.snapTo(0.6f)
        press.animateTo(1f, spring(dampingRatio = 1f, stiffness = 3500f * speed * speed))
    }
}

private fun PreviewKey.pressUp(scope: CoroutineScope, anim: PressAnim, speed: Float) {
    if (!down) return
    down = false
    KeyPush.release(scope)
    scope.launch { press.animateTo(0f, spring(dampingRatio = anim.damping, stiffness = anim.stiffness * speed * speed)) }
}

/** How the bubble above a pressed key arrives, for the five styles of "How it appears". */
private fun bubbleEnter(style: String, k: Float): EnterTransition = when (style) {
    "ZOOM" -> fadeIn(tween((120 / k).toInt())) + scaleIn(tween((140 / k).toInt()), initialScale = 0.3f)
    "SLIDE" -> fadeIn(tween((120 / k).toInt())) + slideInVertically(tween((140 / k).toInt())) { it / 2 }
    "FADE" -> fadeIn(tween((140 / k).toInt()))
    "NONE" -> EnterTransition.None
    else -> fadeIn(tween((80 / k).toInt())) + scaleIn(spring(dampingRatio = 0.45f, stiffness = 700f * k * k), initialScale = 0.5f)
}

@Composable
private fun PreviewKeyView(
    label: String,
    st: PreviewKey,
    anim: PressAnim,
    strength: Float,
    speed: Float,
    washKey: Boolean,
    bubbleStyle: String,
    modifier: Modifier
) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    // the cell (touch area) stays where it is; only the drawing layer inside it moves, like on the real keyboard
    Box(
        modifier
            .onGloballyPositioned { st.coords = it }
            .pointerInput(anim, speed, washKey) {
                awaitEachGesture {
                    awaitFirstDown()
                    st.pressDown(scope, speed, washKey)
                    while (true) {
                        val ev = awaitPointerEvent()
                        if (ev.changes.none { it.pressed }) break
                    }
                    st.pressUp(scope, anim, speed)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (!washKey) {
            AnimatedVisibility(
                visible = st.down,
                modifier = Modifier.align(Alignment.TopCenter).offset(y = (-42).dp),
                enter = bubbleEnter(bubbleStyle, speed),
                exit = fadeOut(tween(90))
            ) {
                Box(
                    Modifier.size(width = 40.dp, height = 38.dp).clip(RoundedCornerShape(12.dp)).background(cs.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = cs.onPrimary, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                }
            }
        }
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    Anims.apply(this, anim, st.press.value, strength)
                    KeyPush.apply(this, st.coords)
                }
                .clip(RoundedCornerShape(12.dp))
                .background(if (washKey) cs.primaryContainer else cs.secondaryContainer)
                .drawBehind { drawWash(st.wash.value, Color.White, 12.dp.toPx()) },
            contentAlignment = Alignment.Center
        ) {
            Text(
                label,
                color = if (washKey) cs.onPrimaryContainer else cs.onSecondaryContainer,
                fontWeight = FontWeight.Bold,
                fontSize = if (label.length > 1) 12.sp else 17.sp,
                maxLines = 1
            )
        }
    }
}

/**
 * A small keyboard that follows the animation settings. Touch a key to feel the press animation, the neighbours' push and
 * the bubble. ?123 and Enter play the colour wave. "Panel" and "Open" play the two transitions with the current values. Every
 * time one of the animation settings changes, a key presses itself once so the change can be seen without touching anything.
 */
@Composable
internal fun AnimLivePreview(settings: KeyboardSettings) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    // the real engines read their numbers from these objects; the keyboard fills them in, here the page does
    ButtonWashEffect(settings)
    KeyPushEffect(settings)
    val speed = settings.animSpeed
    val strength = settings.pressAnimation
    val themeAnim = Anims.fromEffect(PluginRepository.activeSkin(settings)?.styleFor(KeyType.CHARACTER, "a")?.press, null)
    val anim = if (settings.animPress == "THEME") themeAnim else (Anims.all(settings).firstOrNull { it.id == settings.animPress } ?: themeAnim)
    val panelAnim = Transitions.panel(settings)
    val openAnim = Transitions.open(settings)

    val keys = remember { List(18) { PreviewKey() } }
    var collapsed by remember { mutableStateOf(false) }
    var panelShown by remember { mutableStateOf(false) }
    var keysShown by remember { mutableStateOf(true) }

    // the real engine is shared with the keyboard: never leave it pushed when the page goes away
    DisposableEffect(Unit) { onDispose { KeyPush.reset() } }

    val changeKey = listOf(
        settings.animPress, settings.pressAnimation, settings.animSpeed, settings.animPopup, settings.customAnims,
        settings.keyPush, settings.keyPushStrength, settings.keyPushRings, settings.keyPushBounce,
        settings.keyPushMode, settings.keyPushSquash, settings.keyPushSpeed
    ).joinToString("|")
    LaunchedEffect(changeKey) {
        delay(320)
        val k = keys[8]
        k.pressDown(scope, speed, false)
        try {
            delay(340)
        } finally {
            k.pressUp(scope, anim, speed)
        }
    }

    val rows = listOf(
        listOf("q", "w", "e", "r", "t", "y"),
        listOf("a", "s", "d", "f", "g", "h"),
        listOf("?123", "z", "x", "c", "v", "⏎")
    )

    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(cs.surfaceContainerHigh)
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp)
    ) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp)).clickable { collapsed = !collapsed }.padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(tr("Live preview"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = cs.primary)
                Icon(if (collapsed) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, tint = cs.primary)
            }
            TextButton(onClick = { scope.launch { panelShown = true; delay(1000); panelShown = false } }) { Text(tr("Panel")) }
            TextButton(onClick = { scope.launch { keysShown = false; delay(450); keysShown = true } }) { Text(tr("Open")) }
        }
        AnimatedVisibility(visible = !collapsed, enter = fadeIn(), exit = fadeOut()) {
            // the top gap is the room for the bubbles of the first row
            Box(Modifier.fillMaxWidth().padding(top = 42.dp).height(132.dp)) {
                // the full name is needed here: inside a Box that sits in a Column the short name picks the Column version and does not compile
                androidx.compose.animation.AnimatedVisibility(
                    visible = keysShown, modifier = Modifier.fillMaxSize(),
                    enter = Transitions.enter(openAnim, speed), exit = Transitions.exit(openAnim, speed)
                ) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (r in 0 until 3) {
                            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (c in 0 until 6) {
                                    val label = rows[r][c]
                                    PreviewKeyView(
                                        label, keys[r * 6 + c], anim, strength, speed,
                                        washKey = r == 2 && (c == 0 || c == 5),
                                        bubbleStyle = settings.animPopup,
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                }
                            }
                        }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = panelShown, modifier = Modifier.fillMaxSize(),
                    enter = Transitions.enter(panelAnim, speed), exit = Transitions.exit(panelAnim, speed)
                ) {
                    Box(
                        Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(cs.tertiaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("😀  😎  🥳  ❤️", fontSize = 26.sp)
                    }
                }
            }
        }
    }
}
