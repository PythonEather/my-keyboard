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
    primary = Color(0xFF4C7EBF),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF3E5F96),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFFA8A8A8),
    onSecondary = Color(0xFF000000),
    secondaryContainer = Color(0xFF505050),
    onSecondaryContainer = Color(0xFFEEEEEE),
    tertiary = Color(0xFFF2A33A),
    background = Color(0xFF282828),
    onBackground = Color(0xFFD8D8D8),
    surface = Color(0xFF383838),
    onSurface = Color(0xFFD8D8D8),
    surfaceVariant = Color(0xFF454545),
    onSurfaceVariant = Color(0xFFB4B4B4),
    surfaceContainerLowest = Color(0xFF222222),
    surfaceContainerLow = Color(0xFF303030),
    surfaceContainer = Color(0xFF383838),
    surfaceContainerHigh = Color(0xFF3C3C3C),
    surfaceContainerHighest = Color(0xFF464646),
    outline = Color(0xFF6A6A6A),
    outlineVariant = Color(0xFF232323)
)

/** Editor style: square corners in the whole Studio. */
internal val StudioShapes = androidx.compose.material3.Shapes(
    extraSmall = RoundedCornerShape(2.dp), small = RoundedCornerShape(3.dp), medium = RoundedCornerShape(3.dp),
    large = RoundedCornerShape(4.dp), extraLarge = RoundedCornerShape(4.dp)
)

/** A small tab or toggle of the docked editor: text on a flat button, blue when it is on. */
@Composable
internal fun StudioDockTab(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.clip(RoundedCornerShape(14.dp)).background(if (selected) cs.primary else cs.surfaceVariant)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label, maxLines = 1, softWrap = false, fontSize = 13.sp,
            color = if (selected) cs.onPrimary else cs.onSurface
        )
    }
}

/** 12.3.0 beta 23: a button of the simple editor: an icon with its name under it, big enough for a finger. */
@Composable
internal fun StudioBigButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, selected: Boolean = false, enabled: Boolean = true, active: Boolean = false, onClick: () -> Unit) {
    val tint = if (enabled) Color.White else Color.Gray
    Column(
        Modifier.widthIn(min = 62.dp).height(54.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) GlassBlue else if (active) GlassOn else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = tint)
        Text(label, fontSize = 11.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1, softWrap = false, color = tint)
    }
}

/** The title bar of a docked panel ("Hierarchy", "Inspector"). */
@Composable
internal fun StudioPanelTitle(text: String) {
    val cs = MaterialTheme.colorScheme
    Text(
        text, Modifier.fillMaxWidth().background(cs.primaryContainer).padding(horizontal = 14.dp, vertical = 10.dp),
        fontSize = 15.sp, color = cs.onPrimaryContainer, maxLines = 1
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
    Column(Modifier.fillMaxWidth().height(132.dp).background(cs.surface)) {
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
