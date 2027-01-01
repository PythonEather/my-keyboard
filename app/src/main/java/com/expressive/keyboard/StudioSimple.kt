package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 12.3.0 beta 24: the new look of the 3D editor and the parts of its simple mode. No animations of its own.

internal val StudioNewDark = darkColorScheme(
    primary = Color(0xFF0074BD), onPrimary = Color.White,
    primaryContainer = Color(0xFF0B5394), onPrimaryContainer = Color.White,
    secondaryContainer = Color(0xFF454545), onSecondaryContainer = Color.White,
    tertiary = Color(0xFFF2C14E), background = Color(0xFF2E2E2E), onBackground = Color(0xFFF1F3F6),
    surface = Color(0xFF353535), onSurface = Color(0xFFF1F3F6),
    surfaceVariant = Color(0xFF404040), onSurfaceVariant = Color(0xFFC4C4C4),
    surfaceContainerLowest = Color(0xFF222222), surfaceContainerLow = Color(0xFF2A2A2A),
    surfaceContainer = Color(0xFF353535), surfaceContainerHigh = Color(0xFF3A3A3A),
    surfaceContainerHighest = Color(0xFF404040), outline = Color(0xFF6B7280), outlineVariant = Color(0xFF454545)
)

internal val StudioNewShapes = Shapes(
    extraSmall = RoundedCornerShape(3.dp), small = RoundedCornerShape(3.dp), medium = RoundedCornerShape(3.dp),
    large = RoundedCornerShape(3.dp), extraLarge = RoundedCornerShape(3.dp)
)

/** The grid lines of the map templates (gx-32, gz28 and so on). */
private val GRID_ID = Regex("^g[xz]-?\\d+$")

@Composable
private fun SimpleChoice(label: String, modifier: Modifier = Modifier, selected: Boolean = false, swatch: Color? = null, icon: ImageVector? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.height(48.dp).clip(RoundedCornerShape(3.dp)).background(if (selected) cs.primary else cs.surfaceVariant)
            .clickable(onClick = onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = if (selected) cs.onPrimary else cs.onSurface)
        if (swatch != null) Box(Modifier.size(18.dp).clip(RoundedCornerShape(5.dp)).background(swatch))
        Text(label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (selected) cs.onPrimary else cs.onSurface)
    }
}

/** Choices two to a row. */
@Composable
private fun <T> SimpleGrid(items: List<T>, cell: @Composable (T, Modifier) -> Unit) {
    items.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            pair.forEach { cell(it, Modifier.weight(1f)) }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

private val SIMPLE_SWATCHES = listOf(
    floatArrayOf(0.95f, 0.95f, 0.95f), floatArrayOf(0.45f, 0.47f, 0.50f), floatArrayOf(0.12f, 0.12f, 0.14f), floatArrayOf(0.55f, 0.36f, 0.20f),
    floatArrayOf(0.85f, 0.20f, 0.18f), floatArrayOf(0.95f, 0.75f, 0.20f), floatArrayOf(0.25f, 0.62f, 0.30f), floatArrayOf(0.20f, 0.45f, 0.85f)
)

private val SIMPLE_COLOR_NAMES = listOf("White", "Gray", "Black", "Brown", "Red", "Yellow", "Green", "Blue")

/** One line of the object card: the name on the left, the value on a chip. */
@Composable
private fun SimpleProp(name: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(42.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), fontSize = 14.sp, color = Color.White)
        Box(Modifier.clip(RoundedCornerShape(3.dp)).background(GlassChip).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(value, fontSize = 13.sp, color = Color.White, maxLines = 1)
        }
    }
}

/** The small card of the selected object: colour, size, copy, delete. */
@Composable
internal fun SimpleObjectCard(id: String, scale: FloatArray, color: FloatArray?, onColor: (FloatArray) -> Unit, onResize: (Float) -> Unit, onCopy: () -> Unit, onDelete: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    // delete needs two taps: Undo does not bring a scene object back
    var armed by remember(id) { mutableStateOf(false) }
    var open by remember(id) { mutableStateOf("") }
    val colorName = if (color == null) uiL("Default", "Обычный") else {
        val near = SIMPLE_SWATCHES.indices.minByOrNull { i -> (0..2).sumOf { Math.abs(SIMPLE_SWATCHES[i][it] - color[it]).toDouble() } } ?: 0
        tr(SIMPLE_COLOR_NAMES[near])
    }
    SimpleProp(tr("Color"), colorName) { open = if (open == "color") "" else "color" }
    if (open == "color") SIMPLE_SWATCHES.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            row.forEach { c ->
                Box(Modifier.size(40.dp).clip(CircleShape).background(Color(c[0], c[1], c[2])).border(1.dp, cs.outline, CircleShape).clickable { onColor(c) })
            }
        }
    }
    SimpleProp(uiL("Size", "Размер"), scale.take(3).joinToString(" × ") { SceneSource.fmt(it) }) { open = if (open == "size") "" else "size" }
    if (open == "size") Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassPill(uiL("Smaller", "Меньше"), Modifier.weight(1f), GlassChip) { onResize(0.8f) }
        GlassPill(uiL("Bigger", "Больше"), Modifier.weight(1f), GlassChip) { onResize(1.25f) }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassPill(uiL("Copy", "Копия"), Modifier.weight(1f), GlassChip) { onCopy() }
        GlassPill(if (armed) uiL("Sure?", "Точно?") else uiL("Delete", "Удалить"), Modifier.weight(1f), GlassRed) { if (armed) onDelete() else armed = true }
    }
}

private fun libraryIcon(key: String): ImageVector = when (key) {
    "tree" -> Icons.Rounded.Park
    "bush" -> Icons.Rounded.Grass
    "rock" -> Icons.Rounded.Landscape
    "house" -> Icons.Rounded.House
    "wall" -> Icons.Rounded.Dashboard
    "fence" -> Icons.Rounded.Fence
    "lamp" -> Icons.Rounded.Lightbulb
    "crate" -> Icons.Rounded.Inventory2
    "car" -> Icons.Rounded.DirectionsCar
    "tower" -> Icons.Rounded.Apartment
    "ramp" -> Icons.Rounded.ChangeHistory
    "table" -> Icons.Rounded.TableRestaurant
    else -> Icons.Rounded.Category
}

/** The object library: three picture tiles to a row. */
@Composable
internal fun SimpleAddGrid(onPlace: (ObjectLibrary.Item) -> Unit) {
    val cs = MaterialTheme.colorScheme
    ObjectLibrary.items.toList().chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { item ->
                val c = item.parts.first().color
                Column(
                    Modifier.weight(1f).height(78.dp).clip(RoundedCornerShape(3.dp)).background(cs.surfaceVariant).clickable { onPlace(item) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    Icon(libraryIcon(item.key), null, Modifier.size(34.dp), tint = Color(c[0], c[1], c[2]))
                    Text(tr(item.label), fontSize = 12.sp, maxLines = 1)
                }
            }
            repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun SimpleObjectRow(name: String, color: Color, visible: Boolean, selected: Boolean, onPick: () -> Unit, depth: Int = 0, fold: Boolean? = null, onFold: () -> Unit = {}, onEye: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(3.dp)).background(if (selected) cs.primaryContainer else cs.surfaceVariant)
            .clickable(onClick = onPick).padding(start = (10 + 12 * minOf(depth, 6)).dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (fold != null) Text(if (fold) "▸" else "▾", Modifier.clickable(onClick = onFold).padding(6.dp))
        Box(Modifier.size(16.dp).clip(RoundedCornerShape(4.dp)).background(color))
        Text(name, Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        IconButton(onClick = onEye) {
            Icon(if (visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, tr("Show or hide"), Modifier.size(20.dp))
        }
    }
}

/** The object list without the grid lines, which are one row together. Nothing is removed from the scene. */
@Composable
internal fun SimpleObjects(objects: List<SceneObject>, selected: String?, onPick: (String) -> Unit, onShow: (List<String>, Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val grid = objects.filter { GRID_ID.matches(it.id) }
    val rest = objects.filterNot { GRID_ID.matches(it.id) }
    var folded by remember { mutableStateOf(emptySet<String>()) }
    val rows = SceneParents.tree(rest, folded)
    rows.take(80).forEach { row ->
        val o = row.o
        val c = o.material.color
        SimpleObjectRow(
            o.id, if (c != null) Color(c[0], c[1], c[2]) else cs.outline, o.visible, o.id == selected, { onPick(o.id) },
            depth = row.depth, fold = if (row.hasChildren) o.id in folded else null,
            onFold = { folded = if (o.id in folded) folded - o.id else folded + o.id }
        ) {
            onShow(listOf(o.id), !o.visible)
        }
    }
    if (rows.size > 80) Text("… " + (rows.size - 80) + " " + tr("more"), fontSize = 12.sp, color = cs.onSurfaceVariant)
    if (grid.isNotEmpty()) {
        val anyVisible = grid.any { it.visible }
        SimpleObjectRow(uiL("Grid lines", "Линии сетки") + " (" + grid.size + ")", cs.outline, anyVisible, false, {}) {
            onShow(grid.map { it.id }, !anyVisible)
        }
    }
}

/** Sky, fog and look as one-tap choices. */
@Composable
internal fun SimpleWorld(fog: SceneFog?, render: SceneRender, onChange: (SceneFog?, SceneRender) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Text(tr("Sky"), fontSize = 13.sp, color = cs.onSurfaceVariant)
    SimpleGrid(listOf<SkyPresets.Preset?>(null) + SkyPresets.all.toList()) { p, m ->
        if (p == null) SimpleChoice(uiL("No sky", "Без неба"), m, selected = !render.skybox) { onChange(fog, render.copy(skybox = false)) }
        else SimpleChoice(
            tr(p.name.replaceFirstChar { it.uppercase() }), m,
            selected = render.skybox && render.skyTop == p.top && render.skyHorizon == p.horizon,
            swatch = Color(p.horizon[0], p.horizon[1], p.horizon[2])
        ) {
            val f = fog?.copy(color = floatArrayOf(p.fog[0], p.fog[1], p.fog[2]))
            onChange(f, render.copy(skybox = true, skyTop = p.top, skyHorizon = p.horizon, skyBottom = p.bottom))
        }
    }
    Text(tr("Fog"), fontSize = 13.sp, color = cs.onSurfaceVariant)
    val nearest = fog?.let { f -> listOf(0.008f, 0.02f, 0.05f).minByOrNull { Math.abs(it - f.density) } }
    SimpleGrid(listOf(0f to "Off", 0.008f to "Light", 0.02f to "Medium", 0.05f to "Thick")) { (density, name), m ->
        SimpleChoice(tr(name), m, selected = if (density == 0f) fog == null else nearest == density) {
            if (density == 0f) onChange(null, render) else {
                val c = fog?.color ?: (if (render.skybox) render.skyHorizon else listOf(0.72f, 0.80f, 0.88f)).let { floatArrayOf(it[0], it[1], it[2]) }
                onChange(fog?.copy(density = density, mode = SceneFog.EXP2) ?: SceneFog(c, density), render)
            }
        }
    }
    if (fog != null) FogOptions(fog) { onChange(it, render) }
    Text(tr("Look"), fontSize = 13.sp, color = cs.onSurfaceVariant)
    SimpleChoice(tr("Clean"), Modifier.fillMaxWidth(), selected = render.look.neutral) { onChange(fog, render.copy(look = SceneLook())) }
    SimpleChoice(tr("War Film"), Modifier.fillMaxWidth(), selected = render.look.preset == SceneLook.WAR_FILM.preset) { onChange(fog, render.copy(look = SceneLook.WAR_FILM)) }
    SimpleChoice(tr("Legacy Sunset"), Modifier.fillMaxWidth(), selected = render.look.preset == SceneLook.LEGACY_SUNSET.preset) { onChange(fog, render.copy(look = SceneLook.LEGACY_SUNSET)) }
    WorldGraphics(render) { onChange(fog, it) }
}
