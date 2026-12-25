@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.expressive.keyboard

import android.content.Context
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

/** One button of the control centre: its size in grid cells, its colour (0 = theme) and whether it was removed. */
internal data class CcTile(val id: String, val w: Int = 1, val h: Int = 1, val color: Int = 0, val hidden: Boolean = false)

internal object ControlCenter {
    const val ID = "control_center"
    private const val PREFS = "control_center"
    private const val KEY = "tiles"
    var open by mutableStateOf(false)
    var editing by mutableStateOf(false)
    var tiles by mutableStateOf<List<CcTile>>(emptyList())
    private var loaded = false

    fun close() {
        open = false
        editing = false
    }

    fun load(context: Context) {
        if (loaded) return
        runCatching {
            val text = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
            tiles = text.split(';').mapNotNull { row ->
                val p = row.split('|')
                if (p.size != 5 || p[0].isBlank()) null
                else CcTile(p[0], (p[1].toIntOrNull() ?: 1).coerceIn(1, 4), (p[2].toIntOrNull() ?: 1).coerceIn(1, 2), p[3].toIntOrNull() ?: 0, p[4] == "1")
            }
            loaded = true
        }
    }

    fun save(context: Context) {
        runCatching {
            val text = tiles.joinToString(";") { "${it.id}|${it.w}|${it.h}|${it.color}|${if (it.hidden) 1 else 0}" }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, text).apply()
        }
    }

    /** The saved tiles, then any button that has none yet. */
    fun all(ids: List<String>): List<CcTile> = tiles + ids.filter { id -> tiles.none { it.id == id } }.map { CcTile(it) }
}

private val TILE_COLORS = listOf(Color(0xFFCECBF6), Color(0xFF9FE1CB), Color(0xFFF5C4B3), Color(0xFFF4C0D1), Color(0xFFB5D4F4), Color(0xFFFAC775))

private const val COLUMNS = 4

/** First free place for each tile, left to right and top to bottom. Returns column and row. */
private fun placeTiles(tiles: List<CcTile>): List<Pair<Int, Int>> {
    val used = HashSet<Int>()
    fun free(col: Int, row: Int, t: CcTile) = (0 until t.h).all { dy -> (0 until t.w).all { dx -> (row + dy) * COLUMNS + col + dx !in used } }
    fun spot(t: CcTile): Pair<Int, Int> {
        var row = 0
        while (true) {
            for (col in 0..COLUMNS - t.w) if (free(col, row, t)) return col to row
            row++
        }
    }
    return tiles.map { t ->
        val (col, row) = spot(t)
        for (dy in 0 until t.h) for (dx in 0 until t.w) used += (row + dy) * COLUMNS + col + dx
        col to row
    }
}

@Composable
internal fun ControlCenterPanel(state: KeyboardState, actions: KeyboardActions, settings: KeyboardSettings, palette: KeyPalette, modifier: Modifier) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { ControlCenter.load(context) }
    val catalog = Toolbar.catalog().filter { it.id != ControlCenter.ID }
    val byId = catalog.associateBy { it.id }
    val all = ControlCenter.all(catalog.map { it.id })
    val shown = all.filter { !it.hidden && it.id in byId }
    val removed = all.filter { it.hidden && it.id in byId }
    val editing = ControlCenter.editing
    val fg = palette.onFunc

    fun change(id: String, block: (CcTile) -> CcTile) {
        ControlCenter.tiles = ControlCenter.all(catalog.map { it.id }).map { if (it.id == id) block(it) else it }
    }

    Column(
        modifier.background(palette.background.copy(alpha = 1f)).pointerInput(Unit) { detectTapGestures { } }
    ) {
        Row(Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (editing) ts("Угол: размер · удерживать: двигать · нажать: цвет", "Corner: size · hold: move · tap: colour")
                else ts("Пункт управления", "Control centre"),
                Modifier.weight(1f), color = palette.onLetter, fontSize = if (editing) 11.sp else 14.sp, maxLines = 2
            )
            if (editing) {
                PanelButton(ts("Сброс", "Reset"), palette) {
                    ControlCenter.tiles = emptyList()
                    ControlCenter.save(context)
                }
                PanelButton(ts("Цвета", "Colours"), palette) {
                    ControlCenter.tiles = all.map { it.copy(color = (1..TILE_COLORS.size).random()) }
                    ControlCenter.save(context)
                }
                PanelButton(ts("Готово", "Done"), palette) { ControlCenter.editing = false }
            } else {
                PanelButton(ts("Изменить", "Edit"), palette) { ControlCenter.editing = true }
                PanelButton(ts("Закрыть", "Close"), palette) { ControlCenter.close() }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val gap = 8.dp
                val cell = (maxWidth - gap * (COLUMNS - 1)) / COLUMNS
                val rowH = 52.dp
                val spots = placeTiles(shown)
                val rows = shown.indices.maxOfOrNull { spots[it].second + shown[it].h } ?: 0
                val density = LocalDensity.current
                val stepX = with(density) { (cell + gap).toPx() }
                val stepY = with(density) { (rowH + gap).toPx() }
                // a dragged tile takes the place of the tile its middle is over
                val drop by rememberUpdatedState { id: String, dx: Float, dy: Float ->
                    val from = shown.indexOfFirst { it.id == id }
                    if (from >= 0) {
                        val cx = spots[from].first + shown[from].w / 2f + dx / stepX
                        val cy = spots[from].second + shown[from].h / 2f + dy / stepY
                        var to = shown.indices.firstOrNull {
                            cx >= spots[it].first && cx < spots[it].first + shown[it].w && cy >= spots[it].second && cy < spots[it].second + shown[it].h
                        } ?: -1
                        if (to < 0 && cy >= rows) to = shown.lastIndex
                        if (to >= 0 && to != from) {
                            val target = shown[to].id
                            val list = ControlCenter.all(catalog.map { it.id }).toMutableList()
                            val a = list.indexOfFirst { it.id == id }
                            val b = list.indexOfFirst { it.id == target }
                            if (a >= 0 && b >= 0) {
                                list.add(b, list.removeAt(a))
                                ControlCenter.tiles = list
                                ControlCenter.save(context)
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(if (rows == 0) 0.dp else rowH * rows + gap * (rows - 1))) {
                    shown.forEachIndexed { i, tile ->
                        key(tile.id) {
                            val def = byId.getValue(tile.id)
                            val x by animateDpAsState((cell + gap) * spots[i].first, label = "ccX")
                            val y by animateDpAsState((rowH + gap) * spots[i].second, label = "ccY")
                            var moving by remember { mutableStateOf(false) }
                            var moved by remember { mutableStateOf(Offset.Zero) }
                            val current by rememberUpdatedState(tile)
                            val selected = when (tile.id) {
                                "one_handed" -> settings.oneHanded != "OFF"
                                "floating" -> settings.floating
                                "incognito" -> settings.incognito
                                else -> false
                            }
                            val back = when {
                                selected -> palette.accent
                                tile.color in 1..TILE_COLORS.size -> TILE_COLORS[tile.color - 1]
                                else -> palette.func
                            }
                            val ink = when {
                                selected -> palette.onAccent
                                tile.color in 1..TILE_COLORS.size -> Color(0xFF1B1B1F)
                                else -> fg
                            }
                            // the outer box stays put and takes the gestures, the inner one follows the finger
                            Box(
                                Modifier.offset(x, y).size(cell * tile.w + gap * (tile.w - 1), rowH * tile.h + gap * (tile.h - 1))
                                    .zIndex(if (moving) 1f else 0f)
                                    .then(
                                        if (!editing) Modifier.combinedClickable(
                                            onClick = {
                                                // switches stay in the control centre; everything else closes it first
                                                if (tile.id != "one_handed" && tile.id != "floating" && tile.id != "incognito") ControlCenter.close()
                                                runToolbarTool(tile.id, context, actions, settings)
                                            },
                                            onLongClick = {
                                                ControlCenter.editing = true
                                                actions.keyTick()
                                            }
                                        ) else Modifier
                                            .pointerInput(tile.id) {
                                                detectTapGestures {
                                                    change(tile.id) { it.copy(color = (it.color + 1) % (TILE_COLORS.size + 1)) }
                                                    ControlCenter.save(context)
                                                }
                                            }
                                            .pointerInput(tile.id) {
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = {
                                                        moving = true
                                                        moved = Offset.Zero
                                                        actions.keyTick()
                                                    },
                                                    onDrag = { c, amount -> c.consume(); moved += amount },
                                                    onDragEnd = { drop(tile.id, moved.x, moved.y); moving = false; moved = Offset.Zero },
                                                    onDragCancel = { moving = false; moved = Offset.Zero }
                                                )
                                            }
                                    )
                            ) {
                                val jiggle = if (editing && !moving && settings.panelAnimations) {
                                    rememberInfiniteTransition(label = "ccJiggle").animateFloat(
                                        -1f, 1f, infiniteRepeatable(tween(140 + (i % 3) * 20), RepeatMode.Reverse), label = "ccAngle"
                                    )
                                } else null
                                Box(
                                    Modifier.fillMaxSize()
                                        .graphicsLayer {
                                            rotationZ = (jiggle?.value ?: 0f) * 1.2f / tile.w
                                            if (moving) {
                                                translationX = moved.x
                                                translationY = moved.y
                                                scaleX = 1.08f
                                                scaleY = 1.08f
                                            }
                                        }
                                        .clip(RoundedCornerShape(20.dp)).background(back)
                                ) {
                                    TileContent(def, tile, ink, selected)
                                    if (editing) {
                                        Box(
                                            Modifier.align(Alignment.TopStart).padding(3.dp).size(22.dp).clip(CircleShape).background(Color(0xCC000000))
                                                .clickable {
                                                    change(tile.id) { it.copy(hidden = true) }
                                                    ControlCenter.save(context)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) { Icon(Icons.Rounded.Remove, ts("Убрать", "Remove"), tint = Color.White, modifier = Modifier.size(16.dp)) }
                                        // the corner handle: drag it to resize
                                        var startW by remember { mutableIntStateOf(1) }
                                        var startH by remember { mutableIntStateOf(1) }
                                        var total by remember { mutableStateOf(Offset.Zero) }
                                        Canvas(
                                            Modifier.align(Alignment.BottomEnd).size(30.dp).pointerInput(tile.id, stepX) {
                                                detectDragGestures(
                                                    onDragStart = {
                                                        startW = current.w
                                                        startH = current.h
                                                        total = Offset.Zero
                                                    },
                                                    onDrag = { c, amount ->
                                                        c.consume()
                                                        total += amount
                                                        val w = (startW + total.x / stepX).roundToInt().coerceIn(1, COLUMNS)
                                                        val h = (startH + total.y / stepY).roundToInt().coerceIn(1, 2)
                                                        if (w != current.w || h != current.h) {
                                                            change(tile.id) { it.copy(w = w, h = h) }
                                                            actions.keyTick()
                                                        }
                                                    },
                                                    onDragEnd = { ControlCenter.save(context) },
                                                    onDragCancel = { ControlCenter.save(context) }
                                                )
                                            }
                                        ) {
                                            val s = 3.5.dp.toPx()
                                            drawArc(
                                                ink, 0f, 90f, false, topLeft = Offset(0f, 0f), size = Size(size.width - 7.dp.toPx(), size.height - 7.dp.toPx()),
                                                style = Stroke(s, cap = StrokeCap.Round)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (editing && removed.isNotEmpty()) {
                Text(ts("Добавить", "Add"), color = palette.onLetter, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    removed.forEach { tile ->
                        PanelButton("+ " + byId.getValue(tile.id).title, palette) {
                            change(tile.id) { it.copy(hidden = false) }
                            ControlCenter.save(context)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PanelButton(text: String, palette: KeyPalette, onClick: () -> Unit) {
    Box(
        Modifier.height(30.dp).clip(CircleShape).background(palette.func).clickable(onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = palette.onFunc, fontSize = 13.sp, maxLines = 1) }
}

@Composable
private fun BoxScope.TileContent(def: ToolDef, tile: CcTile, ink: Color, selected: Boolean) {
    val size = if (tile.w > 1 && tile.h > 1) 34.dp else 22.dp
    @Composable
    fun icon() {
        val slot = def.slot
        when {
            slot != null && def.icon != null -> SlotIcon(slot, ink, size, selected) { Icon(def.icon, def.title, tint = ink, modifier = Modifier.size(size)) }
            def.spec != null -> SpecIcon(def.spec, ink, size)
            def.icon != null -> Icon(def.icon, def.title, tint = ink, modifier = Modifier.size(size))
        }
    }
    when {
        tile.w == 1 && tile.h == 1 -> Box(Modifier.align(Alignment.Center)) { icon() }
        tile.h == 1 -> Row(
            Modifier.align(Alignment.CenterStart).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            icon()
            Text(def.title, color = ink, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        else -> Column(Modifier.align(Alignment.Center).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            icon()
            Text(def.title, color = ink, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
