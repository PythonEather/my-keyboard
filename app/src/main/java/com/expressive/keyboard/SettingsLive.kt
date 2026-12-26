package com.expressive.keyboard

import androidx.compose.material3.IconButton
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.SwitchDefaults
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ============================================================================
// 12.0.0 beta 2: pieces of the new settings look that more than one page uses
//   - StatTile / StatGrid: the dashboard tiles (Diagnostics)
//   - PinnedBar: a bar that stays at the bottom of a page while the page scrolls (Share report, live preview)
//   - CompactHeader, ToggleTile, TileGrid: the Material 3 Expressive look of the pages (beta 3)
//   - AnimLivePreview: the Preview card on the Animations page. The press animation, the neighbours' push and the colour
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

// ----------------------------------------------------------------------------------------- page header

/**
 * One row: a round back button and the page title. It replaces the tall collapsing bar in the new look.
 * Material 3 Expressive: while it is pressed the button springs from a circle into a rounded square.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompactHeader(title: String, showBack: Boolean, solid: Boolean = true, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().then(if (solid) Modifier.background(settingsPageBg()) else Modifier).statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (showBack) {
            val source = remember { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            val corner by animateDpAsState(if (pressed) 16.dp else 26.dp, spring(dampingRatio = 0.6f, stiffness = 800f), label = "backCorner")
            FilledTonalIconButton(
                onClick = onBack, modifier = Modifier.size(52.dp), shape = RoundedCornerShape(corner), interactionSource = source
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад"))
            }
        }
        Text(
            tr(title), Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 12.1.0 alpha 31: the header of a page with "Fading top bar" on. No solid box: the colour of the page is nearly solid at the top (under
 * the clock and the status icons) and fades to clear below the title, over [FADE_DP], so what scrolls under it fades out instead of being
 * cut off. The fade is drawn below the header's own bounds, so it takes no room and does not catch touches. [onHeight] gets the height of the
 * header itself in pixels (without the fade), for the page to start its content below it.
 */
@Composable
internal fun FadingHeader(title: String, showBack: Boolean, tint: androidx.compose.ui.graphics.Color, onHeight: (Int) -> Unit, modifier: Modifier = Modifier, onBack: () -> Unit) {
    Box(
        modifier.fillMaxWidth()
            .onSizeChanged { onHeight(it.height) }
            .drawBehind {
                val h = size.height
                val f = 28.dp.toPx()
                val solidColor = tint.copy(alpha = 0.94f)
                drawRect(
                    brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to solidColor,
                        (h / (h + f)).coerceIn(0f, 1f) to solidColor,
                        1f to androidx.compose.ui.graphics.Color.Transparent,
                        startY = 0f, endY = h + f
                    ),
                    size = androidx.compose.ui.geometry.Size(size.width, h + f)
                )
            }
    ) { CompactHeader(title, showBack, solid = false, onBack = onBack) }
}

// ----------------------------------------------------------------------------------------- live preview

internal class PreviewKey {
    val press = Animatable(0f)
    val wash = Animatable(0f)
    var coords by mutableStateOf<LayoutCoordinates?>(null)
    var down by mutableStateOf(false)
}

/** What the Preview card needs to react like the keyboard. Without it the card is the still picture it always was. */
internal class PreviewLive(
    val keys: List<PreviewKey>,
    val anim: PressAnim,
    val strength: Float,
    val speed: Float,
    val bubble: String
)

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

/** Touch, press animation and neighbours' push for one key of the Preview card. */
@Composable
internal fun Modifier.liveKey(live: PreviewLive?, index: Int, washKey: Boolean = false): Modifier {
    val scope = rememberCoroutineScope()
    if (live == null) return this
    val st = live.keys[index]
    // the touch cell stays where it is; only the drawing layer after it moves, like on the real keyboard
    return this
        .onGloballyPositioned { st.coords = it }
        .pointerInput(st, live.anim, live.speed, washKey) {
            awaitEachGesture {
                awaitFirstDown()
                st.pressDown(scope, live.speed, washKey)
                while (true) {
                    val ev = awaitPointerEvent()
                    if (ev.changes.none { it.pressed }) break
                }
                st.pressUp(scope, live.anim, live.speed)
            }
        }
        .graphicsLayer {
            Anims.apply(this, live.anim, st.press.value, live.strength)
            KeyPush.apply(this, st.coords)
        }
}

/** The colour wave of ?123 and Enter. Goes after the key's background. */
internal fun Modifier.liveWash(live: PreviewLive?, index: Int, corner: Dp): Modifier =
    if (live == null) this else drawBehind { drawWash(live.keys[index].wash.value, Color.White, corner.toPx()) }

/** How the bubble above a pressed key arrives, for the five styles of "How it appears". */
private fun bubbleEnter(style: String, k: Float): EnterTransition = when (style) {
    "ZOOM" -> fadeIn(tween((120 / k).toInt())) + scaleIn(tween((140 / k).toInt()), initialScale = 0.3f)
    "SLIDE" -> fadeIn(tween((120 / k).toInt())) + slideInVertically(tween((140 / k).toInt())) { it / 2 }
    "FADE" -> fadeIn(tween((140 / k).toInt()))
    "NONE" -> EnterTransition.None
    else -> fadeIn(tween((80 / k).toInt())) + scaleIn(spring(dampingRatio = 0.45f, stiffness = 700f * k * k), initialScale = 0.5f)
}

@Composable
internal fun BoxScope.LiveBubble(live: PreviewLive, index: Int, label: String, bg: Color, fg: Color) {
    androidx.compose.animation.AnimatedVisibility(
        visible = live.keys[index].down,
        modifier = Modifier.align(Alignment.TopCenter).offset(y = (-42).dp),
        enter = bubbleEnter(live.bubble, live.speed),
        exit = fadeOut(tween(90))
    ) {
        Box(Modifier.size(width = 40.dp, height = 38.dp).clip(RoundedCornerShape(12.dp)).background(bg), contentAlignment = Alignment.Center) {
            Text(label, color = fg, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
    }
}

/**
 * The Preview card of the Animations page: the same keyboard picture as on the other pages (your colours, shapes, font,
 * photo, or your plugin theme), but its keys play the current animation settings. "Panel" and "Open" play the two
 * transitions. After every change of an animation setting one key presses itself.
 */
@Composable
internal fun AnimLivePreview(settings: KeyboardSettings, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    // the real engines read their numbers from these objects; the keyboard fills them in, here the page does
    ButtonWashEffect(settings)
    KeyPushEffect(settings)
    val speed = settings.animSpeed
    val themeAnim = Anims.fromEffect(PluginRepository.activeSkin(settings)?.styleFor(KeyType.CHARACTER, "a")?.press, null)
    val anim = if (settings.animPress == "THEME") themeAnim else (Anims.all(settings).firstOrNull { it.id == settings.animPress } ?: themeAnim)
    val panelAnim = Transitions.panel(settings)
    val openAnim = Transitions.open(settings)

    val keys = remember { List(11) { PreviewKey() } }
    val live = PreviewLive(keys, anim, settings.pressAnimation, speed, settings.animPopup)
    var collapsed by remember { mutableStateOf(false) }
    var panelShown by remember { mutableStateOf(false) }
    var keysShown by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf("key") }
    var taps by remember { mutableStateOf(0) }

    // the real engine is shared with the keyboard: never leave it pushed when the page goes away
    DisposableEffect(Unit) { onDispose { KeyPush.reset() } }

    val changeKey = listOf(
        settings.animPress, settings.pressAnimation, settings.animSpeed, settings.animPopup, settings.customAnims,
        settings.keyPush, settings.keyPushStrength, settings.keyPushRings, settings.keyPushBounce,
        settings.keyPushMode, settings.keyPushSquash, settings.keyPushSpeed
    ).joinToString("|")
    LaunchedEffect(changeKey) {
        delay(320)
        val k = keys[2]
        k.pressDown(scope, speed, false)
        try {
            delay(340)
        } finally {
            k.pressUp(scope, anim, speed)
        }
    }

    val dark = keyboardIsDark(settings)
    val plugin = PluginRepository.skinPlugin(settings)
    val base = plugin?.skin
    val skin = if (plugin != null && base != null) {
        remember(plugin, settings.skinOptions, settings.userAccent, settings.colorAccentText, settings.keyOpacity, dark) {
            runCatching { ThemeOptions.build(plugin, base, ThemeOptions.values(settings, plugin.id), settings, dark) }.getOrNull()
        }
    } else null
    val usesSkin = plugin != null && base != null
    // the height is fixed, so the page does not jump while "Open" hides the keyboard
    val header = if (settings.showHeader) 40.dp + settings.rowSpacingDp.dp else 0.dp
    val height = if (usesSkin) 170.dp else (settings.keyHeightDp * 1.8f).dp + settings.rowSpacingDp.dp + header + 40.dp

    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(40.dp)).background(glassSurface(cs.primaryContainer)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AnimatedVisibility(visible = !collapsed) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(glassSurface(cs.surfaceBright))) {
                Box(Modifier.fillMaxWidth().height(height)) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = keysShown, enter = Transitions.enter(openAnim, speed), exit = Transitions.exit(openAnim, speed)
                    ) {
                        if (usesSkin) SkinMiniPreview(
                            skin, settings, Modifier.fillMaxWidth().height(170.dp).padding(12.dp),
                            interactive = true, autoPlay = "$changeKey|$taps"
                        ) else StylePreview(settings, rememberSpec(settings), live)
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = panelShown, modifier = Modifier.matchParentSize().padding(12.dp),
                        enter = Transitions.enter(panelAnim, speed), exit = Transitions.exit(panelAnim, speed)
                    ) {
                        Box(
                            Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp)).background(cs.tertiaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("😀  😎  🥳  ❤️", fontSize = 26.sp)
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                ButtonGroup(listOf("key" to "Key", "panel" to "Panel", "open" to "Open"), playing) { what ->
                    playing = what
                    scope.launch {
                        when (what) {
                            "panel" -> { panelShown = true; delay(1000); panelShown = false }
                            "open" -> { keysShown = false; delay(450); keysShown = true }
                            else -> {
                                taps++
                                val key = keys[2]
                                key.pressDown(scope, speed, false)
                                try { delay(340) } finally { key.pressUp(scope, anim, speed) }
                            }
                        }
                    }
                }
            }
            IconButton(onClick = { collapsed = !collapsed }) {
                Icon(if (collapsed) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp, tr("Предпросмотр"), tint = cs.onPrimaryContainer)
            }
        }
    }
}

// ----------------------------------------------------------------------------------------- tiles

/** True inside a section of the new look: short switches draw themselves as tiles there. */
internal val LocalTileGrid = compositionLocalOf { false }

internal const val TILE_ID = "tile"

/**
 * AnimatedVisibility for a switch that draws as a tile. The grid tells a tile from a row by the id on the wrapper, so a tile
 * inside a plain AnimatedVisibility was taken for a row and got a second card behind it (the "Finger trail" tile).
 */
@Composable
internal fun TileVisibility(visible: Boolean, content: @Composable () -> Unit) {
    // beta 58: on the floating-bar pages ToggleItem draws a full-width row, not a tile. The tile id made the grid squeeze two such rows
    // into half a width each (the text ran one letter per line) and left a lone one without its card (Finger trail).
    val asTile = LocalTileGrid.current && !LocalFlatSections.current
    AnimatedVisibility(visible, modifier = if (asTile) Modifier.layoutId(TILE_ID) else Modifier) { content() }
}

/**
 * A switch as a tile: icon and switch on top, the name under them. The whole tile is the button.
 * Material 3 Expressive: springs with a little bounce move the shape (pressed: squarer, on: rounder), the size and the colour.
 */
@Composable
internal fun ToggleTile(icon: ImageVector, title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val corner by animateDpAsState(
        if (pressed) 14.dp else if (checked) 36.dp else 24.dp, spring(dampingRatio = 0.6f, stiffness = 800f), label = "tileCorner"
    )
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.6f, stiffness = 800f), label = "tileScale")
    val fill by animateColorAsState(if (checked) cs.primaryContainer else cs.surfaceBright, spring(dampingRatio = 1f, stiffness = 1600f), label = "tileFill")
    val ink = if (checked) cs.onPrimaryContainer else cs.onSurface
    val inkSoft = if (checked) cs.onPrimaryContainer else cs.onSurfaceVariant
    Column(
        Modifier.layoutId(TILE_ID).fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(corner))
            .background(glassSurface(fill))
            .clickable(interactionSource = source, indication = null) { onChange(!checked) }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, if (checked) cs.primary else cs.secondaryContainer, if (checked) cs.onPrimary else cs.onSecondaryContainer, Modifier.burstOn(checked).spinOn(checked))
            Spacer(Modifier.weight(1f))
            Switch(
                checked = checked, onCheckedChange = onChange
            )
        }
        Text(plain(tr(title)), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = ink)
        if (subtitle != null) {
            Text(tr(subtitle), style = MaterialTheme.typography.bodySmall, color = inkSoft)
        }
    }
}

/** The gap between the pieces of a group. It is cut from the top of every row, which also hides the row's separator line. */
private val SEG_GAP = 2.dp

/**
 * The corners of one piece of a group, top and bottom: round (28 dp) on the outside of the group, small (6 dp) inside.
 * [swell] is how far the piece is pressed (0..1): its inside corners open up to 20 dp.
 */
private fun Density.segRadii(first: Boolean, last: Boolean, swell: Float): Pair<CornerRadius, CornerRadius> {
    val outer = 28.dp.toPx()
    val inner = 6.dp.toPx() + (20.dp.toPx() - 6.dp.toPx()) * swell
    return CornerRadius(if (first) outer else inner) to CornerRadius(if (last) outer else inner)
}

/**
 * One row of a group as its own rounded piece (Material 3 Expressive): the first piece of a group is round at the top,
 * the last one at the bottom, every other corner is small and springs open while the piece is pressed.
 */
private class RunShape(val first: Boolean, val last: Boolean, val swell: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val cut = with(density) { SEG_GAP.toPx() }
        val (top, bottom) = density.segRadii(first, last, swell)
        return Outline.Rounded(
            RoundRect(
                left = 0f, top = cut, right = size.width, bottom = size.height,
                topLeftCornerRadius = top, topRightCornerRadius = top,
                bottomRightCornerRadius = bottom, bottomLeftCornerRadius = bottom
            )
        )
    }
}

private class Cell(
    val item: Placeable, val x: Int, val y: Int, val row: Boolean,
    var first: Boolean = false, var last: Boolean = false, val state: RowState? = null
)

/** The place of one row inside the body of a section, whether it opens or closes its group, and its pressed state. */
private data class Seg(val top: Int, val bottom: Int, val first: Boolean, val last: Boolean, val state: RowState? = null)

private class Runs {
    var seen: List<Seg> = emptyList()
    val shown = mutableStateOf<List<Seg>>(emptyList())
}

/**
 * The body of a section in the new look. Tiles stand two to a row (a lone one takes the full width); every other row
 * is its own piece, and the pieces of a group sit close together with only the outer corners fully round.
 */
@Composable
internal fun TileGrid(content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    val card = glassSurface(if (LocalCleanSettings.current && !LocalPremium.current) androidx.compose.ui.graphics.lerp(cs.surfaceBright, cs.primaryContainer, 0.28f) else cs.surfaceBright)
    val runs = remember { Runs() }
    val tiles = !LocalCleanSettings.current
    Column(Modifier.fillMaxWidth()) {
        val column = this
        Layout(
            content = { CompositionLocalProvider(LocalTileGrid provides tiles) { column.content() } },
            modifier = Modifier.fillMaxWidth().drawBehind {
                val cut = SEG_GAP.toPx()
                for (s in runs.shown.value) {
                    val (top, bottom) = segRadii(s.first, s.last, s.state?.swell ?: 0f)
                    val path = androidx.compose.ui.graphics.Path().apply {
                        addRoundRect(
                            RoundRect(
                                left = 0f, top = s.top + cut, right = size.width, bottom = s.bottom.toFloat(),
                                topLeftCornerRadius = top, topRightCornerRadius = top,
                                bottomRightCornerRadius = bottom, bottomLeftCornerRadius = bottom
                            )
                        )
                    }
                    drawPath(path, card)
                }
            }
        ) { measurables, constraints ->
            val gap = 8.dp.roundToPx()
            val width = constraints.maxWidth
            val half = (width - gap) / 2
            val cells = ArrayList<Cell>()
            val found = ArrayList<Seg>()
            var y = 0
            var lastSeg = -1
            var lastRow: Cell? = null
            fun closeRun() {
                val end = lastRow
                if (end != null) {
                    end.last = true
                    found[lastSeg] = found[lastSeg].copy(last = true)
                }
                lastRow = null
            }
            var i = 0
            while (i < measurables.size) {
                val m = measurables[i]
                if (m.layoutId == TILE_ID || m.layoutId == WIDE_TILE_ID) {
                    closeRun()
                    val next = measurables.getOrNull(i + 1)
                    // a tile that is shut (TileVisibility closed) has no height: it takes no room and no gap, and does not stand in a pair
                    val pair = m.layoutId == TILE_ID && next != null && next.layoutId == TILE_ID && m.minIntrinsicHeight(half) > 0 && next.minIntrinsicHeight(half) > 0
                    if (pair && next != null) {
                        if (y > 0) y += gap
                        val h = maxOf(m.minIntrinsicHeight(half), next.minIntrinsicHeight(half))
                        cells.add(Cell(m.measure(Constraints.fixed(half, h)), 0, y, false))
                        cells.add(Cell(next.measure(Constraints.fixed(half, h)), half + gap, y, false))
                        y += h
                        i += 2
                    } else {
                        val item = m.measure(Constraints(minWidth = width, maxWidth = width, maxHeight = constraints.maxHeight))
                        i++
                        if (item.height == 0) {
                            cells.add(Cell(item, 0, y, false))
                            continue
                        }
                        if (y > 0) y += gap
                        cells.add(Cell(item, 0, y, false))
                        y += item.height
                    }
                } else {
                    val item = m.measure(Constraints(maxWidth = width, maxHeight = constraints.maxHeight))
                    i++
                    if (item.height == 0) {
                        cells.add(Cell(item, 0, y, false))
                        continue
                    }
                    val starts = lastRow == null
                    if (starts && y > 0) y += gap
                    val state = m.layoutId as? RowState
                    val cell = Cell(item, 0, y, true, first = starts, state = state)
                    cells.add(cell)
                    lastRow = cell
                    found.add(Seg(y, y + item.height, starts, false, state))
                    lastSeg = found.lastIndex
                    y += item.height
                }
            }
            closeRun()
            if (runs.seen != found) {
                runs.seen = found
                runs.shown.value = found
            }
            layout(width, y.coerceAtMost(constraints.maxHeight)) {
                for (c in cells) {
                    if (c.row) {
                        // the layer block reads the pressed state, so a press redraws the clip without recomposing
                        c.item.placeRelativeWithLayer(c.x, c.y) { clip = true; shape = RunShape(c.first, c.last, c.state?.swell ?: 0f) }
                    } else c.item.placeRelative(c.x, c.y)
                }
            }
        }
    }
}
