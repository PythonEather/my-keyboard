package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 12.1.0 beta 55, PocketLight Phase 4: the docked editor of Plugin Studio. This file holds its small parts: the dark colours (the grey of
// the Unity editor), the kinds of project files, the Project panel with its Console tab, and the small tab of the top bar.

/** The dark colours of the docked editor: the greys of the Unity editor with a blue selection. */
internal val StudioDark = darkColorScheme(
    primary = Color(0xFF4C9BE8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF2C5D87),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF9AA0A6),
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF3F4A56),
    onSecondaryContainer = Color(0xFFE6E6E6),
    tertiary = Color(0xFFF2A33A),
    background = Color(0xFF1E1E1E),
    onBackground = Color(0xFFE6E6E6),
    surface = Color(0xFF282828),
    onSurface = Color(0xFFE6E6E6),
    surfaceVariant = Color(0xFF3A3A3A),
    onSurfaceVariant = Color(0xFF9AA0A6),
    surfaceContainerLowest = Color(0xFF1E1E1E),
    surfaceContainerLow = Color(0xFF242424),
    surfaceContainer = Color(0xFF2B2B2B),
    surfaceContainerHigh = Color(0xFF333333),
    surfaceContainerHighest = Color(0xFF3A3A3A),
    outline = Color(0xFF5A5A5A),
    outlineVariant = Color(0xFF3F3F3F),
    error = Color(0xFFFF6B6B),
    onError = Color.Black,
    errorContainer = Color(0xFF5A2323),
    onErrorContainer = Color(0xFFFFDAD6)
)

/** A small tab or toggle of the docked editor: text on a flat button, blue when it is on. */
@Composable
internal fun StudioDockTab(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.clip(RoundedCornerShape(4.dp)).background(if (selected) cs.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 9.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label, maxLines = 1, softWrap = false, fontSize = 13.sp,
            color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant
        )
    }
}

/** The title bar of a docked panel ("Hierarchy", "Inspector"). */
@Composable
internal fun StudioPanelTitle(text: String) {
    val cs = MaterialTheme.colorScheme
    Text(
        text, Modifier.fillMaxWidth().background(cs.surfaceContainerHigh).padding(horizontal = 10.dp, vertical = 5.dp),
        fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1
    )
}

/** The panel along the bottom: the files of the plugin as icons (Project), and the last lines of its log (Console). */
@Composable
internal fun StudioProjectPanel(
    plugin: KeyboardPlugin, files: List<String>, onOpenFile: (String) -> Unit,
    /** beta 62: a model held and dragged out of the panel reports (file, finger position in the window, phase: 0 start, 1 move, 2 drop, 3 cancel). */
    onModelDrag: ((String, androidx.compose.ui.geometry.Offset, Int) -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth().height(92.dp).background(cs.surface)) {
        Row(Modifier.fillMaxWidth().background(cs.surfaceContainerHigh).padding(horizontal = 4.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            StudioDockTab(tr("Project"), tab == 0) { tab = 0 }
            StudioDockTab(tr("Console"), tab == 1) { tab = 1 }
            Spacer(Modifier.weight(1f))
            if (tab == 0 && onModelDrag != null && files.any { StudioFileKind.of(it) == StudioFileKind.MODEL }) Text(tr("Hold a model and drag it into the scene"), Modifier.align(Alignment.CenterVertically).padding(end = 8.dp), fontSize = 12.sp, color = cs.onSurfaceVariant)
            if (tab == 0 && files.isNotEmpty()) Text(files.size.toString() + " " + tr("files"), Modifier.align(Alignment.CenterVertically).padding(end = 8.dp), fontSize = 12.sp, color = cs.onSurfaceVariant)
        }
        if (tab == 0) {
            if (files.isEmpty()) {
                Text(tr("This plugin is a single script and has no other files. Add models and pictures in the Files tab."), Modifier.padding(10.dp), fontSize = 13.sp, color = cs.onSurfaceVariant)
            } else {
                Row(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    files.forEach { path -> key(path) {
                        val kind = StudioFileKind.of(path)
                        var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                        var lastRoot by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                        val drag = onModelDrag
                        Column(
                            Modifier.width(68.dp).fillMaxHeight().clip(RoundedCornerShape(6.dp))
                                .onGloballyPositioned { origin = it.positionInRoot() }
                                .clickable { onOpenFile(path) }
                                .then(
                                    // press and hold a model, then drag it into the scene view
                                    if (kind == StudioFileKind.MODEL && drag != null) Modifier.pointerInput(path) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { o -> lastRoot = origin + o; drag(path, lastRoot, 0) },
                                            onDrag = { change, _ -> change.consume(); lastRoot = origin + change.position; drag(path, lastRoot, 1) },
                                            onDragEnd = { drag(path, lastRoot, 2) },
                                            onDragCancel = { drag(path, lastRoot, 3) }
                                        )
                                    } else Modifier
                                )
                                .padding(horizontal = 2.dp, vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                        ) {
                            Box(Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(if (kind == StudioFileKind.OTHER) cs.surfaceVariant else cs.primaryContainer), contentAlignment = Alignment.Center) {
                                Icon(
                                    when (kind) {
                                        StudioFileKind.MODEL -> Icons.Rounded.ViewInAr
                                        StudioFileKind.PICTURE -> Icons.Rounded.Image
                                        StudioFileKind.MAP -> Icons.Rounded.Map
                                        StudioFileKind.SCENE -> Icons.Rounded.Layers
                                        StudioFileKind.SCRIPT -> Icons.Rounded.Code
                                        else -> Icons.Rounded.Description
                                    },
                                    null, Modifier.size(20.dp), tint = cs.onSurface
                                )
                            }
                            Text(StudioFileKind.label(path), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurface)
                        }
                    } }
                }
            }
        } else {
            val lines = ScriptHost.logs[plugin.id].orEmpty().takeLast(5)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp)) {
                if (lines.isEmpty()) Text(tr("The log of this plugin is empty."), fontSize = 13.sp, color = cs.onSurfaceVariant)
                lines.forEach { l ->
                    Text(
                        l.text.take(300), style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                        color = if (l.level >= 3) cs.error else cs.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
