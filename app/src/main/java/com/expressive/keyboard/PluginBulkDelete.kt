package com.expressive.keyboard

import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.LocalIndication
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Full-screen page to pick several of your own plugins and delete them in one go. Built-in ones are never listed. */
@Composable
internal fun BulkDeletePage(plugins: List<KeyboardPlugin>, settings: KeyboardSettings, onClose: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var picked by remember { mutableStateOf(emptySet<String>()) }
    var asking by remember { mutableStateOf(false) }
    val ids = plugins.map { it.id }.toSet()
    val chosen = picked.filter { it in ids }.toSet()
    val all = ids.isNotEmpty() && chosen.size == ids.size

    // the button gives a little bounce every time the count changes
    val bounce = remember { Animatable(1f) }
    LaunchedEffect(chosen.size) {
        bounce.snapTo(0.93f)
        bounce.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f))
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = cs.surfaceContainer) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalIconButton(onClick = onClose) { Icon(Icons.Rounded.Close, uiL("Close", "Закрыть")) }
                    Spacer(Modifier.weight(1f))
                    FilledTonalButton(onClick = { picked = if (all) emptySet() else ids }) {
                        Text(if (all) uiL("Clear", "Снять всё") else uiL("Select all", "Выбрать всё"))
                    }
                }
                BetaHero(
                    uiL("${chosen.size} picked", "Выбрано: ${chosen.size}"),
                    uiL("Tap the plugins you want gone", "Нажмите на лишние плагины"),
                    Icons.Rounded.DeleteSweep
                )
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(plugins, key = { _, p -> p.id }) { i, p ->
                        BulkRow(p, p.id in chosen, Modifier.popIn(i)) {
                            picked = if (p.id in picked) picked - p.id else picked + p.id
                        }
                    }
                }
                Button(
                    onClick = { asking = true },
                    enabled = chosen.isNotEmpty(),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                    modifier = Modifier.fillMaxWidth().height(64.dp).graphicsLayer { scaleX = bounce.value; scaleY = bounce.value }
                ) {
                    Icon(Icons.Rounded.DeleteForever, null)
                    Spacer(Modifier.width(12.dp))
                    Text(uiL("Delete ${chosen.size}", "Удалить: ${chosen.size}"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        icon = { Icon(Icons.Rounded.DeleteForever, null) },
        title = { Text(uiL("Delete ${chosen.size} plugin(s)?", "Удалить плагины: ${chosen.size}?")) },
        text = {
            Text(
                plugins.filter { it.id in chosen }.take(8).joinToString("\n") { "• " + tr(it.name) } +
                    (if (chosen.size > 8) "\n…" else "") + "\n\n" +
                    uiL("Their files are removed. You can import them again.", "Файлы будут удалены. Их можно импортировать заново.")
            )
        },
        confirmButton = {
            Button(onClick = {
                asking = false
                if (settings.skinPlugin in chosen) PluginRepository.removeSkin(context)
                PluginRepository.deleteMany(context, chosen)
                Toast.makeText(context, uiL("Deleted: ${chosen.size}", "Удалено: ${chosen.size}"), Toast.LENGTH_SHORT).show()
                onClose()
            }) { Text(tr("Удалить")) }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(tr("Отмена")) } }
    )
}

@Composable
private fun BulkRow(p: KeyboardPlugin, on: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.4f, stiffness = 500f), label = "bulkScale")
    val corner by animateDpAsState(if (on) 36.dp else 18.dp, spring(dampingRatio = 0.5f, stiffness = 400f), label = "bulkCorner")
    val bg by animateColorAsState(if (on) cs.errorContainer else cs.surfaceBright, label = "bulkBg")
    val turn = animateFloatAsState(if (on) 135f else 0f, spring(dampingRatio = 0.4f, stiffness = 250f), label = "bulkTurn")
    val pop by animateFloatAsState(if (on) 1.15f else 1f, spring(dampingRatio = 0.3f, stiffness = 500f), label = "bulkPop")
    val spec = remember { WavySpec.of(ExpressiveShapePreset.COOKIE_12) }
    val ink = if (on) cs.onErrorContainer else cs.onSurface
    Row(
        modifier.fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
            .background(bg)
            .semantics { role = Role.Checkbox; selected = on }
            .clickable(interactionSource = press, indication = LocalIndication.current, onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.size(46.dp).graphicsLayer { scaleX = pop; scaleY = pop }, contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().wavyBackground(spec, if (on) cs.error else cs.secondaryContainer) { turn.value })
            if (on) Icon(Icons.Rounded.Check, null, tint = cs.onError)
            else Icon(Icons.Rounded.Extension, null, tint = cs.onSecondaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(tr(p.name), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(p.version, style = MaterialTheme.typography.bodySmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
