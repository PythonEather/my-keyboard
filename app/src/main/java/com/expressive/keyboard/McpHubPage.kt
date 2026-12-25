package com.expressive.keyboard

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** 12.2.1 beta 6: the MCP page on the settings home: the three tool sets, each tool with a switch, then the server and its link. */
@Composable
internal fun McpHubPage() {
    val context = LocalContext.current
    val tools = remember { McpRuntime.catalog(context) }
    var off by remember { mutableStateOf(McpRuntime.toolsOff(context)) }
    val change: (Set<String>) -> Unit = { off = it; McpRuntime.setToolsOff(context, it) }
    val cs = MaterialTheme.colorScheme

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            uiL("Let an AI app on this phone help you. Turn the server on, then pick what it may use.", "Пусть ИИ-приложение на этом телефоне помогает вам. Включите сервер и выберите, что ему можно."),
            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
        )
        // the server panel is made for a dark page
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0xFF0B0B10))) { McpPanel(logs = false) }
        McpToolSet(
            McpSwitches.LIGHT, Icons.Rounded.ViewInAr, "PocketLight MCP",
            uiL("Games and 3D projects", "Игры и 3D-проекты"), tools, off, change
        )
        McpToolSet(
            McpSwitches.KEY, Icons.Rounded.Code, "PocketKey MCP",
            uiL("Keyboard mods", "Моды клавиатуры"), tools, off, change
        )
        McpToolSet(
            McpSwitches.THEME, Icons.Rounded.Brush, uiL("Theme editor MCP", "MCP редактора тем"),
            uiL("Make and change themes", "Создавать и менять темы"), tools, off, change
        )
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0xFF0B0B10))) { McpPanel(logs = true) }
    }
}

@Composable
private fun McpToolSet(
    group: String, icon: ImageVector, title: String, about: String,
    all: List<McpTool>, off: Set<String>, change: (Set<String>) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val tools = remember(all, group) { all.filter { McpSwitches.group(it.name) == group } }
    val names = remember(tools) { tools.map { it.name }.toSet() }
    val onCount = names.count { it !in off }
    var open by rememberSaveable(group) { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, spring(dampingRatio = 0.6f), label = "mcpArrow")
    Surface(shape = RoundedCornerShape(28.dp), color = cs.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.animateContentSize(spring(dampingRatio = 0.8f, stiffness = 450f))) {
            Row(
                Modifier.fillMaxWidth().clickable { open = !open }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(Modifier.size(46.dp).clip(RoundedCornerShape(16.dp)).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = cs.onPrimaryContainer)
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("$about · $onCount/${names.size}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                Icon(Icons.Rounded.ExpandMore, null, Modifier.graphicsLayer { rotationZ = turn })
                Switch(checked = onCount > 0, onCheckedChange = { change(if (it) off - names else off + names) })
            }
            if (open) Column(Modifier.padding(start = 16.dp, end = 14.dp, bottom = 10.dp)) {
                tools.forEach { t ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                            Text(t.title, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                t.name + if (t.readOnly) "" else uiL(" · needs Write", " · нужна запись"),
                                style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant
                            )
                        }
                        Switch(checked = t.name !in off, onCheckedChange = { change(if (it) off - t.name else off + t.name) })
                    }
                }
            }
        }
    }
}
