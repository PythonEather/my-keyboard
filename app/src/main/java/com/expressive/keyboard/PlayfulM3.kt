@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.expressive.keyboard

import androidx.compose.animation.*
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

/** One button for every way to add a plugin: the plus spins and the choices spring out. */
@Composable
internal fun PluginAddMenu(items: List<PluginMoreItem>, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    var open by rememberSaveable { mutableStateOf(false) }
    val turn = animateFloatAsState(if (open) 135f else 0f, spring(dampingRatio = 0.45f, stiffness = 350f), label = "addTurn")
    val spec = rememberBlobSpec(3, true)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.End) {
        ExpressivePress(cs.primary, if (open) 40.dp else 24.dp, 14.dp, Modifier.fillMaxWidth(), { open = !open }) { _ ->
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(48.dp).wavyBackground(spec, cs.onPrimary, { turn.value }), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, null, tint = cs.primary, modifier = Modifier.graphicsLayer { rotationZ = turn.value })
                }
                Text(uiL("Add plugin", "Добавить плагин"), style = MaterialTheme.typography.titleLarge, color = cs.onPrimary)
            }
        }
        items.forEachIndexed { i, item ->
            val bounce = spring<Float>(dampingRatio = 0.55f, stiffness = (600f - i * 60f).coerceAtLeast(200f))
            AnimatedVisibility(
                open,
                enter = scaleIn(bounce, transformOrigin = TransformOrigin(1f, 0f)) + fadeIn() + expandVertically(),
                exit = scaleOut(transformOrigin = TransformOrigin(1f, 0f)) + fadeOut() + shrinkVertically()
            ) {
                Surface(onClick = { open = false; item.onClick() }, shape = CircleShape, color = cs.primaryContainer) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(item.icon, null)
                        Text(tr(item.title), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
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
