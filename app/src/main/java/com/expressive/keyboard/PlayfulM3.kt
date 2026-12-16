@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.expressive.keyboard

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import android.content.Intent
import androidx.compose.animation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** A springy entrance, one item after another. */
@Composable
internal fun Modifier.popIn(order: Int): Modifier {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(order.coerceAtMost(8) * 40L)
        a.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 380f))
    }
    return graphicsLayer {
        val t = a.value
        scaleX = 0.85f + 0.15f * t
        scaleY = 0.85f + 0.15f * t
        alpha = t.coerceIn(0f, 1f)
        translationY = (1f - t) * 32.dp.toPx()
    }
}

@Composable
internal fun PluginFilterBar(query: String, onQuery: (String) -> Unit, onlyOn: Boolean, onOnlyOn: (Boolean) -> Unit, total: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextField(
            value = query, onValueChange = onQuery, singleLine = true, shape = CircleShape,
            modifier = Modifier.fillMaxWidth(),
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            placeholder = { Text(uiL("Search $total plugins", "Поиск: $total")) },
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent)
        )
        ButtonGroup(listOf("ALL" to uiL("All", "Все"), "ON" to uiL("On", "Вкл")), if (onlyOn) "ON" else "ALL") { onOnlyOn(it == "ON") }
    }
}

internal class KeyTile(val label: String, val value: Int, val auto: Color, val onClick: () -> Unit)

/** Key colors as shape swatches, four in a row. A hand-picked color gets an accent ring. */
@Composable
internal fun KeyColorTiles(tiles: List<KeyTile>) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(4).forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEachIndexed { i, t ->
                    val n = r * 4 + i
                    val spec = rememberBlobSpec(n, true)
                    ExpressivePress(cs.surfaceBright, 28.dp, 12.dp, Modifier.weight(1f).popIn(n), t.onClick) { rot ->
                        Column(Modifier.fillMaxWidth().padding(4.dp, 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(46.dp).wavyBackground(spec, if (t.value != 0) cs.primary else cs.outlineVariant, rot), contentAlignment = Alignment.Center) {
                                Box(Modifier.size(40.dp).wavyBackground(spec, if (t.value == 0) t.auto else Color(t.value), rot))
                            }
                            Text(tr(t.label), style = MaterialTheme.typography.labelMedium, color = cs.onSurface, textAlign = TextAlign.Center, minLines = 2, maxLines = 2)
                        }
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Pages rebuilt to the concept: floating toolbar, no intro card, no jump chips, flat sections. */
internal val CONCEPT_PAGES = setOf(SettingsPage.PLUGINS, SettingsPage.COLORS)
internal val LocalFlatSections = compositionLocalOf { false }
/** Is this row the first / the last of its group. */
internal val LocalRowCorners = compositionLocalOf { true to true }

internal object PageFab { var items by mutableStateOf<List<PluginMoreItem>>(emptyList()) }

@Composable
internal fun FloatingFrame(info: PageTabsInfo?, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, onTry: (() -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val items = PageFab.items
    val light = cs.surface.luminance() > 0.5f
    val barColor = lerp(cs.primary, Color.Black, if (light) 0.72f else 0.78f)
    val barInk = lerp(cs.primary, Color.White, 0.8f)
    val pill = if (light) cs.inversePrimary else cs.primary
    if (items.isEmpty()) open = false
    val turn = animateFloatAsState(if (open) 135f else 0f, spring(dampingRatio = 0.45f, stiffness = 350f), label = "fabTurn")
    Column(modifier.navigationBarsPadding().padding(16.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEachIndexed { i, item ->
            val bounce = spring<Float>(dampingRatio = 0.55f, stiffness = 250f + i * 80f)
            AnimatedVisibility(open, enter = scaleIn(bounce, transformOrigin = TransformOrigin(1f, 1f)) + fadeIn(), exit = scaleOut() + fadeOut()) {
                Surface(onClick = { open = false; item.onClick() }, shape = CircleShape, color = cs.primaryContainer, shadowElevation = 4.dp) {
                    Row(Modifier.padding(20.dp, 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(item.icon, null)
                        Text(tr(item.title), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (info != null) Surface(Modifier.weight(1f), shape = CircleShape, color = barColor, shadowElevation = 10.dp) {
                Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    info.tabs.forEachIndexed { i, tab ->
                        val on = i == info.selected
                        val grow = animateFloatAsState(if (!on) 1f else if (info.tabs.size < 4) 1.5f else 2.2f, spring(dampingRatio = 0.55f, stiffness = 400f), label = "tabGrow")
                        Surface(onClick = { open = false; onSelect(i) }, modifier = Modifier.weight(grow.value).height(52.dp), shape = CircleShape,
                            color = if (on) pill else Color.Transparent, contentColor = if (on) PlayInk else barInk) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Icon(tab.icon, tr(tab.label).takeIf { !on && info.tabs.size >= 4 }, Modifier.size(18.dp))
                                if (on || info.tabs.size < 4) Text(tr(tab.label), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            }
                        }
                    }
                }
            } else Spacer(Modifier.weight(1f))
            if (items.isEmpty() && onTry != null) FloatingActionButton(
                onClick = onTry, shape = RoundedCornerShape(22.dp), modifier = Modifier.size(68.dp),
                containerColor = PlayButter, contentColor = PlayInk
            ) { Icon(Icons.Rounded.Keyboard, uiL("Try the keyboard", "Проверить клавиатуру")) }
            if (items.isNotEmpty()) FloatingActionButton(onClick = { open = !open }, shape = RoundedCornerShape(if (open) 32.dp else 20.dp), modifier = Modifier.size(64.dp)) {
                Icon(Icons.Rounded.Add, uiL("Add plugin", "Добавить плагин"), Modifier.graphicsLayer { rotationZ = turn.value })
            }
        }
    }
}

@Composable
private fun HeroTile(icon: ImageVector, title: String, sub: String, bg: Color, fg: Color, shape: RoundedCornerShape, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier.popIn(1), shape = shape, color = bg, contentColor = fg) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, null, Modifier.size(32.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(sub, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun PluginHeroTiles(onLight: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HeroTile(Icons.Rounded.ViewInAr, "PocketLight", uiL("Game engine", "Игровой движок"), Color(0xFF0B0B0D), Color.White,
            RoundedCornerShape(32.dp, 32.dp, 12.dp, 32.dp), Modifier.weight(1f), onLight)
        HeroTile(Icons.Rounded.Code, "PocketKey", uiL("Write mods", "Свои моды"), cs.tertiaryContainer, cs.onTertiaryContainer,
            RoundedCornerShape(32.dp, 32.dp, 32.dp, 12.dp), Modifier.weight(1f)) { context.startActivity(Intent(context, PocketKeyActivity::class.java)) }
    }
}
