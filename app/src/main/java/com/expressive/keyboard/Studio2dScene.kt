package com.expressive.keyboard

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.roundToInt

/*
 * 12.3.0 beta 16: the Scene tab of a 2D or 2.5D project. Hierarchy, toolbar, Inspector and Project panels as in the 3D scene;
 * Play shows the running game in the same view. The data is in Scene2d.kt.
 */

private const val MOVE = 0
private const val ROTATE = 1
private const val SCALE = 2
private const val PAINT = 3
private const val ERASE = 4
private const val BY_BRUSH = 0
private const val BY_FILL = 1
private const val BY_BOX = 2
private const val BY_LINE = 3
private const val BY_PICK = 4
private val PAINT_BASICS = listOf("road", "water", "#4C8C3F", "#8A9A5B", "#C2B280", "#6B6F76", "#6D4C41", "#FFFFFF")

private fun colorOf(text: String, fallback: Color = Color(0xFF888888)): Color =
    TextureMaker.parseColor(text)?.let { Color(it) } ?: fallback

private fun tileColor(value: String): Color = when (value) {
    "road" -> Color(0xFF565B63)
    "water" -> Color(0xFF2C6FB3)
    else -> colorOf(value)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun Studio2dScene(
    pkg: String, pluginId: String, editable: Boolean, atlasOpen: Boolean, onOpenAtlas: () -> Unit, onChange: (String) -> Unit,
    /** beta 27: half the screen (split view): the side panels are left out */
    narrow: Boolean = false
) {
    val cs = MaterialTheme.colorScheme
    var lastText by remember { mutableStateOf(runCatching { PluginPackage.read(pkg, Scene2d.PATH) }.getOrNull()) }
    var map by remember { mutableStateOf(lastText?.let { Scene2d.parse(it) } ?: Map2d()) }
    var broken by remember { mutableStateOf(lastText?.let { Scene2d.parse(it) == null } == true) }
    val latestPkg by rememberUpdatedState(pkg)
    val canEdit by rememberUpdatedState(editable)
    var selected by remember { mutableStateOf<String?>(null) }
    var tool by remember { mutableIntStateOf(MOVE) }
    var placeType by remember { mutableStateOf<String?>(null) }
    var placeSprite by remember { mutableStateOf("") }
    var paintValue by remember { mutableStateOf("road") }
    var brushSize by remember { mutableIntStateOf(1) }
    var shape by remember { mutableIntStateOf(BY_BRUSH) }
    var high by remember { mutableIntStateOf(2) }
    var snap by remember { mutableStateOf(true) }
    var grid by remember { mutableStateOf(true) }
    var hierOpen by remember { mutableStateOf(true) }
    var inspOpen by remember { mutableStateOf(true) }
    var projOpen by remember { mutableStateOf(true) }
    var fullView by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val undo = remember { mutableStateListOf<Map2d>() }
    val redo = remember { mutableStateListOf<Map2d>() }

    var view by remember { mutableStateOf(IntSize(0, 0)) }
    var viewAt by remember { mutableStateOf(Offset.Zero) }
    var cam by remember { mutableStateOf<Offset?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var drag by remember { mutableStateOf<Offset?>(null) }

    // a change from outside (the AI, the Code or Files tab) is loaded again
    LaunchedEffect(pkg) {
        val now = runCatching { PluginPackage.read(pkg, Scene2d.PATH) }.getOrNull()
        if (now != lastText) {
            lastText = now
            val next = now?.let { Scene2d.parse(it) }
            broken = now != null && next == null
            if (next != null) { map = next; undo.clear(); redo.clear() }
        }
    }

    // the sprites of the atlas, read again when the Atlas editor closes
    val pictures: Map<String, ImageBitmap> = remember(atlasOpen) {
        Atlas.names(pkg).mapNotNull { name ->
            val sprite = Atlas.load(pkg, name) ?: return@mapNotNull null
            name to android.graphics.Bitmap.createBitmap(
                sprite.composite(), sprite.size, sprite.size, android.graphics.Bitmap.Config.ARGB_8888
            ).asImageBitmap()
        }.toMap()
    }

    /** The map is written into the project at once; Save & Run then applies it to the game. */
    fun write(next: Map2d) {
        if (!canEdit || broken) return
        runCatching { Scene2d.save(latestPkg, next) }
            .onSuccess { lastText = Scene2d.toJson(next); onChange(it) }
            .onFailure { message = it.message ?: it.toString() }
    }
    fun remember1(before: Map2d) {
        undo.add(before)
        if (undo.size > 50) undo.removeAt(0)
        redo.clear()
    }
    fun change(next: Map2d) {
        if (next == map) return
        remember1(map)
        map = next
        write(next)
    }
    fun step(from: MutableList<Map2d>, to: MutableList<Map2d>) {
        if (from.isEmpty()) return
        to.add(map)
        map = from.removeAt(from.lastIndex)
        write(map)
    }

    // ---------------- projection: tiles to view pixels (the same shape kb.world2d draws)
    fun project(x: Float, y: Float): Offset {
        val t = map.tile.toFloat()
        return if (map.iso) Offset((x - y) * t, (x + y) * t * 0.5f) else Offset(x * t, y * t)
    }
    fun camera(): Offset = cam ?: project(map.width / 2f, map.height / 2f)
    fun toView(x: Float, y: Float): Offset = (project(x, y) - camera()) * zoom + Offset(view.width / 2f, view.height / 2f)
    fun toTile(p: Offset): Offset {
        val w = (p - Offset(view.width / 2f, view.height / 2f)) / zoom + camera()
        val t = map.tile.toFloat()
        return if (map.iso) {
            val a = w.x / t
            val b = w.y * 2f / t
            Offset((a + b) / 2f, (b - a) / 2f)
        } else Offset(w.x / t, w.y / t)
    }
    fun frameAll() {
        if (view.width == 0) return
        val worldW = (if (map.iso) map.width + map.height else map.width) * map.tile.toFloat()
        val worldH = (if (map.iso) (map.width + map.height) * 0.5f else map.height.toFloat()) * map.tile
        zoom = min(view.width / worldW, view.height / worldH) * 0.95f
        cam = project(map.width / 2f, map.height / 2f)
    }
    LaunchedEffect(view.width > 0, map.iso) { frameAll() }

    fun anchor(o: Obj2d): Offset = if (o.type == "building") toView(o.x + o.w / 2f, o.y + o.h / 2f) else toView(o.x, o.y)

    fun hit(p: Offset): Obj2d? {
        val tile = toTile(p)
        return map.objects.filter { it.visible }.sortedBy { if (map.iso) it.x + it.y else it.y }.lastOrNull { o ->
            if (o.type == "building") tile.x >= o.x && tile.x < o.x + o.w && tile.y >= o.y && tile.y < o.y + o.h
            else (p - anchor(o)).getDistance() <= max(36f, o.size * map.tile * zoom * 0.5f)
        }
    }

    fun place(at: Offset) {
        val type = placeType ?: return
        if (type == "tile") {
            val t = toTile(at)
            val tx = floor(t.x).toInt()
            val ty = floor(t.y).toInt()
            val value = placeSprite.ifEmpty { paintValue }
            change(if (value == Scene2d.HILL) map.hill(tx, ty, brushSize, high) else map.apply(map.square(tx, ty, 1), value, high))
            return
        }
        if (map.objects.size >= Scene2d.MAX_OBJECTS) { message = uiL("1000 objects is the limit.", "Максимум 1000 объектов."); return }
        var t = toTile(at)
        if (snap) t = if (type == "building") Offset(floor(t.x), floor(t.y)) else Offset(floor(t.x) + 0.5f, floor(t.y) + 0.5f)
        val id = map.freeId(type)
        val color = when (type) { "building" -> "#8D99A6"; "light" -> "#FFD9A0"; else -> "#E53935" }
        val sprite = if (type == "light") "" else placeSprite
        change(map.put(Obj2d(id, type, t.x, t.y, sprite = sprite, color = color)))
        selected = id
    }

    val mapView: @Composable (Modifier) -> Unit = { m ->
        Box(m) {
                        val density = LocalDensity.current.density
                        Canvas(
                            Modifier.fillMaxSize().clipToBounds()
                                .onSizeChanged {
                                    view = it
                                    ScriptHost.studio2dView = floatArrayOf(it.width / density, it.height / density)
                                }
                                .onGloballyPositioned { viewAt = it.positionInRoot() }
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown()
                                        val start = down.position
                                        val before = map
                                        val painting = (tool == PAINT || tool == ERASE) && placeType == null
                                        val target = if (painting || placeType != null) null
                                        else if (tool == MOVE) hit(start)
                                        else map.objects.firstOrNull { it.id == selected } ?: hit(start)
                                        if (target != null) selected = target.id
                                        val startTile = toTile(start)
                                        var moved = false
                                        var pinched = false
                                        var last = start
                                        val done = HashSet<Int>()
                                        val terrain = paintValue in Scene2d.TERRAIN
                                        // the eraser takes paint away, or flattens when a terrain tool is chosen
                                        val value = if (tool != ERASE) paintValue else if (terrain) Scene2d.LEVEL else ""
                                        val target2 = if (tool == ERASE) 0 else high
                                        val fromX = floor(startTile.x).toInt()
                                        val fromY = floor(startTile.y).toInt()
                                        fun brush(p: Offset) {
                                            val t = toTile(p)
                                            val tx = floor(t.x).toInt()
                                            val ty = floor(t.y).toInt()
                                            if (shape == BY_PICK && tool == PAINT) {
                                                if (terrain) high = before.level(tx, ty).coerceAtLeast(1)
                                                else before.tiles["$tx,$ty"]?.let { paintValue = it }
                                                return
                                            }
                                            map = when {
                                                shape == BY_BOX -> before.apply(before.box(fromX, fromY, tx, ty), if (value == Scene2d.HILL) Scene2d.RAISE else value, target2)
                                                shape == BY_LINE -> before.apply(before.line(fromX, fromY, tx, ty, brushSize), if (value == Scene2d.HILL) Scene2d.RAISE else value, target2)
                                                value == Scene2d.HILL -> map.hill(tx, ty, brushSize, high)
                                                shape == BY_FILL -> if (done.isNotEmpty()) map else {
                                                    val cells = map.region(tx, ty, terrain)
                                                    done.addAll(cells)
                                                    map.apply(cells, value, target2)
                                                }
                                                // one stroke changes a tile once, so Raise does not shoot up under a resting finger
                                                else -> map.apply(map.square(tx, ty, brushSize).filter { done.add(it) }, value, target2)
                                            }
                                        }
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val count = event.changes.count { it.pressed }
                                            if (count >= 2) {
                                                if (!pinched) { map = before; pinched = true }
                                                cam = camera() - event.calculatePan() / zoom
                                                zoom = (zoom * event.calculateZoom()).coerceIn(0.05f, 12f)
                                            } else if (count == 1 && !pinched) {
                                                val p = event.changes.first { it.pressed }.position
                                                if (!moved && (p - start).getDistance() > viewConfiguration.touchSlop) {
                                                    moved = true
                                                    if (painting) brush(start)
                                                }
                                                if (moved) {
                                                    if (painting) {
                                                        // fill the gap between two events, so a fast finger leaves no holes
                                                        val n = max(1, ((p - last).getDistance() / max(4f, map.tile * zoom * 0.3f)).toInt())
                                                        for (i in 1..n) brush(last + (p - last) * (i / n.toFloat()))
                                                    } else if (target != null && canEdit) {
                                                        val next = when (tool) {
                                                            ROTATE -> {
                                                                val d = p - anchor(target)
                                                                var a = Math.toDegrees(atan2(d.y, d.x).toDouble()).toFloat()
                                                                if (snap) a = (a / 15f).roundToInt() * 15f
                                                                target.copy(angle = a)
                                                            }
                                                            SCALE -> {
                                                                val k = (p - anchor(target)).getDistance() / max(24f, (start - anchor(target)).getDistance())
                                                                if (target.type == "building") target.copy(
                                                                    w = (target.w * k).roundToInt(), h = (target.h * k).roundToInt()
                                                                )
                                                                else if (target.type == "light") target.copy(radius = target.radius * k)
                                                                else target.copy(size = if (snap) (target.size * k * 4f).roundToInt() / 4f else target.size * k)
                                                            }
                                                            else -> {
                                                                val now = toTile(p)
                                                                var x = target.x + now.x - startTile.x
                                                                var y = target.y + now.y - startTile.y
                                                                if (snap) {
                                                                    if (target.type == "building") { x = x.roundToInt().toFloat(); y = y.roundToInt().toFloat() }
                                                                    else { x = floor(x) + 0.5f; y = floor(y) + 0.5f }
                                                                }
                                                                target.copy(x = x, y = y)
                                                            }
                                                        }
                                                        map = before.put(next)
                                                    } else {
                                                        cam = camera() - (p - last) / zoom
                                                    }
                                                }
                                                last = p
                                            }
                                            event.changes.forEach { it.consume() }
                                            if (count == 0) break
                                        }
                                        if (!moved && !pinched) {
                                            if (placeType != null) place(start)
                                            else if (painting) { brush(start) }
                                            else selected = hit(start)?.id
                                        }
                                        if (painting && shape == BY_PICK) shape = BY_BRUSH
                                        if (map != before) {
                                            // a drag or a paint stroke is one undo step ("place" has already made its own)
                                            if (placeType == null || moved) {
                                                if (canEdit && !broken) { remember1(before); write(map) } else map = before
                                            }
                                        }
                                    }
                                }
                        ) {
                            drawMap(map, pictures, selected, grid, zoom, ::toView)
                        }
                        val hint = when {
                            broken -> uiL("scenes2d/main.json cannot be read. Fix it in the Files tab.", "scenes2d/main.json не читается. Исправьте его во вкладке Файлы.")
                            placeType != null -> uiL("Tap the map to place: ", "Нажмите на карту: ") + placeType + " " + placeSprite
                            else -> message
                        }
                        if (hint != null) Text(
                            hint, fontSize = 11.sp, color = Color.White,
                            modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color(0xAA000000), RoundedCornerShape(4.dp))
                                .clickable { message = null; placeType = null }.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
    }
    if (newPagesOn(androidx.compose.ui.platform.LocalContext.current) && !StudioRuntime.session) {
        var sheet by remember { mutableStateOf("") }
        Column(Modifier.fillMaxSize().background(NextBack).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Acts {
                Act(Icons.Rounded.Undo, "Undo") { step(undo, redo) }
                Act(Icons.Rounded.Redo, "Redo") { step(redo, undo) }
                Act(Icons.Rounded.CenterFocusStrong, "Fit") { frameAll() }
                Act(Icons.Rounded.Brush, "Sprites") { onOpenAtlas() }
                Act(Icons.Rounded.Save, "Save", main = true) { write(map); message = "Saved. Tap Save and Run to apply it." }
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                mapView(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(320.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val o = map.objects.firstOrNull { it.id == selected }
            if (sheet == "add") {
                Acts { for (type in Scene2d.TYPES + "tile") Act(Icons.Rounded.AddBox, type, main = placeType == type) { placeType = type } }
                Acts { for (name in pictures.keys) Act(Icons.Rounded.Image, name, main = placeSprite == name) { placeSprite = name; if (placeType == null) placeType = "unit" } }
            }
            if (sheet == "paint") {
                Acts { for (value in PAINT_BASICS + pictures.keys) {
                    if (value.startsWith("#")) Box(Modifier.size(44.dp).background(tileColor(value)).border(3.dp, if (paintValue == value) Color.White else NextBack).clickable { paintValue = value })
                    else Act(Icons.Rounded.Image, value, main = paintValue == value) { paintValue = value }
                } }
                Acts {
                    listOf("Brush", "Fill", "Box", "Line", "Pick").forEachIndexed { i, label -> Act(Icons.Rounded.Brush, label, main = shape == i) { shape = i } }
                }
                Acts {
                    listOf("Raise", "Lower", "Level", "Smooth", "Hill").forEachIndexed { i, label -> Act(Icons.Rounded.Landscape, label, main = paintValue == Scene2d.TERRAIN[i]) { paintValue = Scene2d.TERRAIN[i] } }
                    Act(Icons.Rounded.Remove, "Lower height") { if (high > 1) high-- }
                    Act(Icons.Rounded.Add, "Height $high") { if (high < Scene2d.MAX_LEVEL) high++ }
                    Act(Icons.Rounded.Remove, "Smaller brush") { if (brushSize > 1) brushSize-- }
                    Act(Icons.Rounded.Add, "Brush $brushSize") { if (brushSize < 9) brushSize++ }
                }
            }
            if (o != null) Acts {
                Text(o.id, color = Color.White, fontSize = 14.sp)
                Act(Icons.Rounded.ZoomOut, "Smaller") { change(map.put(if (o.type == "building") o.copy(w = max(1, o.w - 1), h = max(1, o.h - 1)) else o.copy(size = o.size * 0.8f))) }
                Act(Icons.Rounded.ZoomIn, "Bigger") { change(map.put(if (o.type == "building") o.copy(w = o.w + 1, h = o.h + 1) else o.copy(size = o.size * 1.25f))) }
                Act(Icons.Rounded.RotateRight, "Turn") { change(map.put(o.copy(angle = (o.angle + 45f) % 360f))) }
                Act(Icons.Rounded.ContentCopy, "Copy") { val id = map.freeId(o.type); change(map.put(o.copy(id = id, x = o.x + 1))); selected = id }
                Act(Icons.Rounded.Delete, "Delete") { change(map.remove(o.id)); selected = null }
            }
            if (sheet == "settings") Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (o == null) {
                    NumberLine("Map width", map.width.toFloat(), sizeStep(map.width)) { change(map.resized(it.toInt(), map.height)) }
                    NumberLine("Map height", map.height.toFloat(), sizeStep(map.height)) { change(map.resized(map.width, it.toInt())) }
                    NumberLine("Tile size", map.tile.toFloat(), 8f) { cam = null; change(map.copy(tile = it.toInt().coerceIn(8, 128))) }
                    TextLine("Ground colour", map.ground) { if (TextureMaker.parseColor(it) != null) change(map.copy(ground = it)) }
                    TextLine("Night colour (empty = day)", map.ambient) { if (it.isEmpty() || TextureMaker.parseColor(it) != null) change(map.copy(ambient = it)) }
                } else {
                    NumberLine("X", o.x, 0.5f) { change(map.put(o.copy(x = it))) }
                    NumberLine("Y", o.y, 0.5f) { change(map.put(o.copy(y = it))) }
                    if (o.type == "building") NumberLine("Tall", o.tall, 8f) { change(map.put(o.copy(tall = it))) }
                    if (o.type == "light") {
                        NumberLine("Radius", o.radius, 0.5f) { change(map.put(o.copy(radius = it))) }
                        NumberLine("Strength", o.strength, 0.25f) { change(map.put(o.copy(strength = it))) }
                    }
                    if (o.type == "unit") NumberLine("Speed", o.speed, 0.5f) { change(map.put(o.copy(speed = it))) }
                    TextLine("Colour", o.color) { if (TextureMaker.parseColor(it) != null) change(map.put(o.copy(color = it))) }
                }
            }
            Acts {
                Act(Icons.Rounded.Tune, "Settings", main = sheet == "settings") { sheet = if (sheet == "settings") "" else "settings" }
                Act(Icons.Rounded.OpenWith, "Move", main = tool == MOVE && sheet != "add") { tool = MOVE; placeType = null; sheet = "" }
                Act(Icons.Rounded.AddBox, "Add", main = sheet == "add") { tool = MOVE; sheet = "add" }
                Act(Icons.Rounded.Brush, "Paint", main = tool == PAINT) { tool = PAINT; placeType = null; sheet = "paint" }
                Act(Icons.Rounded.AutoFixNormal, "Erase", main = tool == ERASE) { tool = ERASE; placeType = null; sheet = "" }
                Act(Icons.Rounded.ViewInAr, if (map.iso) "2.5D" else "2D") { cam = null; change(map.copy(iso = !map.iso)) }
                Act(Icons.Rounded.GridOn, "Grid", main = grid) { grid = !grid }
            }
                }
            }
        }
        DisposableEffect(Unit) { onDispose { ScriptHost.studio2dView = null } }
        return
    }

    Box(Modifier.fillMaxSize().background(cs.surface)) {
        if (StudioRuntime.session) Studio2dPlay(pluginId)
        else Column(Modifier.fillMaxSize()) {
                    androidx.compose.foundation.layout.FlowRow(
                        Modifier.fillMaxWidth().background(cs.surfaceContainerHigh).padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Chip(tr("Move"), tool == MOVE) { tool = MOVE; placeType = null }
                        Chip(tr("Rotate"), tool == ROTATE) { tool = ROTATE; placeType = null }
                        Chip(tr("Scale"), tool == SCALE) { tool = SCALE; placeType = null }
                        Chip(uiL("Paint", "Кисть"), tool == PAINT) { tool = PAINT; placeType = null; projOpen = true }
                        Chip(uiL("Erase", "Ластик"), tool == ERASE) { tool = ERASE; placeType = null }
                        Chip(uiL("Atlas", "Атлас"), false) { onOpenAtlas() }
                        Chip(if (map.iso) "2.5D" else "2D", false) { cam = null; change(map.copy(iso = !map.iso)) }
                        Chip(tr("Frame all"), false) { frameAll() }
                        Chip(tr("Gizmos"), grid) { grid = !grid }
                        Chip(tr("Snap to grid"), snap) { snap = !snap }
                        Chip(uiL("Undo", "Отмена"), false) { step(undo, redo) }
                        Chip(uiL("Redo", "Повтор"), false) { step(redo, undo) }
                        Chip(tr("Save scene"), false) { write(map); ScriptHost.log(pluginId, "scene2d: saved ${map.objects.size} objects, ${map.tiles.size} tiles"); message = uiL("Saved. Tap Save & Run to apply it.", "Сохранено. Нажмите Сохранить и запустить.") }
                        Chip(tr("Hierarchy"), hierOpen) { hierOpen = !hierOpen }
                        Chip(tr("Inspector"), inspOpen) { inspOpen = !inspOpen }
                        Chip(tr("Project"), projOpen) { projOpen = !projOpen }
                        Chip(tr("Full view"), fullView) { fullView = !fullView }
                    }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (hierOpen && !fullView && !narrow) Column(Modifier.width(132.dp).fillMaxHeight().background(cs.surface)) {
                    StudioPanelTitle(tr("Hierarchy"))
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (o in map.objects) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Chip(if (o.visible) "Shown" else "Hidden", false) { change(map.put(o.copy(visible = !o.visible))) }
                                Chip(o.id, selected == o.id, Modifier.weight(1f)) { selected = o.id; placeType = null }
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    mapView(Modifier.weight(1f).fillMaxWidth())
                }
                if (inspOpen && !fullView && !narrow) Column(Modifier.width(200.dp).fillMaxHeight().background(cs.surface)) {
                    StudioPanelTitle(tr("Inspector"))
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        val o = map.objects.firstOrNull { it.id == selected }
                        if (o == null) {
                            Label(tr("Nothing selected."))
                            NumberLine(uiL("Width", "Ширина"), map.width.toFloat(), sizeStep(map.width)) { change(map.resized(it.toInt(), map.height)) }
                            NumberLine(uiL("Height", "Высота"), map.height.toFloat(), sizeStep(map.height)) { change(map.resized(map.width, it.toInt())) }
                            NumberLine(uiL("Tile", "Клетка"), map.tile.toFloat(), 8f) { cam = null; change(map.copy(tile = it.toInt().coerceIn(8, 128))) }
                            TextLine(uiL("Ground", "Земля"), map.ground) { if (TextureMaker.parseColor(it) != null) change(map.copy(ground = it)) }
                            TextLine(uiL("Night colour (empty = day)", "Цвет ночи (пусто = день)"), map.ambient) {
                                if (it.isEmpty() || TextureMaker.parseColor(it) != null) change(map.copy(ambient = it))
                            }
                        } else {
                            fun set(next: Obj2d) = change(map.put(next))
                            Label("${o.id} · ${o.type}")
                            NumberLine("X", o.x, if (o.type == "building") 1f else 0.5f) { set(o.copy(x = it)) }
                            NumberLine("Y", o.y, if (o.type == "building") 1f else 0.5f) { set(o.copy(y = it)) }
                            when (o.type) {
                                "building" -> {
                                    NumberLine(uiL("Width", "Ширина"), o.w.toFloat(), 1f) { set(o.copy(w = it.toInt())) }
                                    NumberLine(uiL("Depth", "Глубина"), o.h.toFloat(), 1f) { set(o.copy(h = it.toInt())) }
                                    NumberLine(uiL("Tall", "Высота"), o.tall, 8f) { set(o.copy(tall = it)) }
                                }
                                "light" -> {
                                    NumberLine(uiL("Radius", "Радиус"), o.radius, 0.5f) { set(o.copy(radius = it)) }
                                    NumberLine(uiL("Strength", "Сила"), o.strength, 0.25f) { set(o.copy(strength = it)) }
                                }
                                else -> {
                                    NumberLine(tr("Rotation"), o.angle, 15f) { set(o.copy(angle = it)) }
                                    NumberLine(tr("Scale"), o.size, 0.25f) { set(o.copy(size = it)) }
                                    if (o.type == "unit") NumberLine(uiL("Speed", "Скорость"), o.speed, 0.5f) { set(o.copy(speed = it)) }
                                }
                            }
                            TextLine(tr("Colour"), o.color) { if (TextureMaker.parseColor(it) != null) set(o.copy(color = it)) }
                            if (o.type != "light") {
                                Label(tr("Picture"))
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Chip(tr("none"), o.sprite.isEmpty()) { set(o.copy(sprite = "")) }
                                    for (name in pictures.keys) Chip(name, o.sprite == name) { set(o.copy(sprite = name)) }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Chip(uiL("Duplicate", "Копия"), false) {
                                    val id = map.freeId(o.type)
                                    change(map.put(o.copy(id = id, x = o.x + if (o.type == "building") o.w else 1, y = o.y)))
                                    selected = id
                                }
                                Chip(uiL("Delete", "Удалить"), false) { change(map.remove(o.id)); selected = null }
                            }
                        }
                    }
                }
            }
            if (projOpen && !fullView) Column(Modifier.fillMaxWidth().background(cs.surfaceContainer).padding(4.dp)) {
                val painting = (tool == PAINT || tool == ERASE) && placeType == null
                if (painting) Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    val shapes = listOf(uiL("Brush", "Кисть"), uiL("Fill", "Заливка"), uiL("Box", "Блок"), uiL("Road line", "Линия"), uiL("Pick", "Пипетка"))
                    shapes.forEachIndexed { i, label -> Chip(label, shape == i) { shape = i } }
                    Label(uiL("Ground:", "Земля:"))
                    val names = listOf(uiL("Raise", "Выше"), uiL("Lower", "Ниже"), uiL("= Level", "= Уровень"), uiL("Smooth", "Сгладить"), uiL("Hill", "Холм"))
                    Scene2d.TERRAIN.forEachIndexed { i, value -> Chip(names[i], paintValue == value) { paintValue = value } }
                    Chip("−", false) { if (high > 1) high-- }
                    Label(uiL("height $high", "высота $high"))
                    Chip("+", false) { if (high < Scene2d.MAX_LEVEL) high++ }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(tr("Project") + " · " + if (painting) uiL("paint with:", "красить:") else uiL("add:", "добавить:"))
                    if (painting) {
                        Chip("−", false) { if (brushSize > 1) brushSize-- }
                        Label("$brushSize×$brushSize")
                        Chip("+", false) { if (brushSize < 9) brushSize++ }
                        for (value in PAINT_BASICS) Box(
                            Modifier.height(28.dp).background(tileColor(value), RoundedCornerShape(3.dp))
                                .border(if (paintValue == value) 2.dp else 0.dp, if (paintValue == value) Color.White else Color.Transparent)
                                .clickable { paintValue = value }.padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) { Label(if (value.startsWith("#")) " " else value) }
                    } else {
                        for (type in Scene2d.TYPES + "tile") Chip(type, placeType == type) {
                            placeType = if (placeType == type) null else type
                        }
                    }
                }
                // tap a sprite then tap the map, or hold it and drag it onto the map
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (pictures.isEmpty()) Label(uiL("No sprites yet. Tap Atlas to draw one.", "Спрайтов пока нет. Нажмите Атлас."))
                    for ((name, picture) in pictures) key(name) {
                        var chipAt by remember { mutableStateOf(Offset.Zero) }
                        val on = if (painting) paintValue == name else placeSprite == name && placeType != null
                        Column(
                            Modifier.width(56.dp).border(if (on) 2.dp else 1.dp, if (on) cs.primary else cs.outlineVariant)
                                .onGloballyPositioned { chipAt = it.positionInRoot() }
                                .clickable {
                                    if (painting) paintValue = name
                                    else {
                                        placeSprite = name
                                        if (placeType == null || placeType == "light") placeType = "unit"
                                    }
                                }
                                .pointerInput(name) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { drag = chipAt + it; placeSprite = name; if (placeType == null) placeType = "unit" },
                                        onDrag = { change, amount -> change.consume(); drag = drag?.plus(amount) },
                                        onDragEnd = {
                                            val at = drag
                                            drag = null
                                            if (at != null && Rect(viewAt, Size(view.width.toFloat(), view.height.toFloat())).contains(at)) place(at - viewAt)
                                            placeType = null
                                        },
                                        onDragCancel = { drag = null; placeType = null }
                                    )
                                }.padding(3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Image(picture, name, Modifier.size(36.dp), filterQuality = FilterQuality.None)
                            Label(name)
                        }
                    }
                }
            }
        }
    }
    DisposableEffect(Unit) { onDispose { ScriptHost.studio2dView = null } }
}

/** Play: the running game drawn in the Scene view, with its touches, as the game screen shows it. */
@Composable
internal fun Studio2dPlay(pluginId: String, gameCamera: Boolean = false) {
    val tick = ScriptHost.studioTick
    val shown = ScriptHost.overlayItems
    val items = remember(tick, shown, pluginId) { ScriptHost.backgroundOf(pluginId) + ScriptHost.overlayOf(pluginId) }
    val measurer = rememberTextMeasurer(cacheSize = 128)
    val path = remember { Path() }
    val dp = LocalDensity.current.density
    Box(
        Modifier.fillMaxSize().clipToBounds().background(Color.Black)
            .onSizeChanged { ScriptHost.studio2dView = floatArrayOf(it.width / dp, it.height / dp) }
            .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    for (c in event.changes) {
                        val type = when {
                            c.pressed && !c.previousPressed -> "down"
                            !c.pressed && c.previousPressed -> "up"
                            c.pressed -> "move"
                            else -> continue
                        }
                        ScriptHost.touch(type, c.position.x / density, c.position.y / density, c.id.value.toInt())
                        c.consume()
                    }
                }
            }
        }
    ) {
        GlItems(if (gameCamera) items.map { if (it is OverlayItem.Gl) it.copy(gameCamera = true) else it } else items)
        Canvas(Modifier.matchParentSize()) { drawOverlayItems(items, measurer, path) }
        if (items.isEmpty()) Text(
            uiL("Nothing is running yet. Tap Stop, tap Save & Run, then Play.", "Пока ничего не запущено. Стоп, Сохранить и запустить, затем Играть."),
            color = Color.White, fontSize = 12.sp, modifier = Modifier.align(Alignment.Center).padding(16.dp)
        )
    }
}

private fun DrawScope.quad(path: Path, a: Offset, b: Offset, c: Offset, d: Offset, color: Color) {
    path.reset()
    path.moveTo(a.x, a.y); path.lineTo(b.x, b.y); path.lineTo(c.x, c.y); path.lineTo(d.x, d.y); path.close()
    drawPath(path, color)
}

/** A picture laid on the ground: [o] is its top left corner, [u] its top edge, [v] its left edge (all in view pixels). */
private fun DrawScope.laid(picture: ImageBitmap, o: Offset, u: Offset, v: Offset) {
    val m = Matrix()
    m.values[0] = u.x / 100f; m.values[1] = u.y / 100f
    m.values[4] = v.x / 100f; m.values[5] = v.y / 100f
    m.values[12] = o.x; m.values[13] = o.y
    withTransform({ transform(m) }) { drawImage(picture, dstSize = IntSize(100, 100), filterQuality = FilterQuality.None) }
}

private fun DrawScope.drawMap(
    map: Map2d, pictures: Map<String, ImageBitmap>, selected: String?, grid: Boolean, zoom: Float, at: (Float, Float) -> Offset
) {
    val path = Path()
    val w = map.width.toFloat()
    val h = map.height.toFloat()
    quad(path, at(0f, 0f), at(w, 0f), at(w, h), at(0f, h), colorOf(map.ground, Color(0xFF4C8C3F)))
    val margin = map.tile * zoom * 2f
    for ((key, value) in map.tiles) {
        val x = key.substringBefore(',').toFloat()
        val y = key.substringAfter(',').toFloat()
        val a = at(x, y)
        if (a.x < -margin || a.y < -margin || a.x > size.width + margin || a.y > size.height + margin) continue
        val b = at(x + 1f, y)
        val d = at(x, y + 1f)
        val picture = pictures[value]
        if (picture != null) laid(picture, a, b - a, d - a)
        else quad(path, a, b, at(x + 1f, y + 1f), d, tileColor(value))
    }
    // heights: lighter the higher, a line where the ground drops (thick brown for a cliff), the number when zoomed in
    val number = android.graphics.Paint().apply {
        color = android.graphics.Color.WHITE
        textSize = map.tile * zoom * 0.4f
        textAlign = android.graphics.Paint.Align.CENTER
        isAntiAlias = true
    }
    for ((key, level) in map.levels) {
        val x = key.substringBefore(',').toInt()
        val y = key.substringAfter(',').toInt()
        val a = at(x.toFloat(), y.toFloat())
        if (a.x < -margin || a.y < -margin || a.x > size.width + margin || a.y > size.height + margin) continue
        val b = at(x + 1f, y.toFloat())
        val c = at(x + 1f, y + 1f)
        val d = at(x.toFloat(), y + 1f)
        quad(path, a, b, c, d, Color.White.copy(alpha = 0.07f * level))
        fun edge(nx: Int, ny: Int, from: Offset, to: Offset) {
            val drop = level - map.level(nx, ny)
            if (drop > 0) drawLine(if (drop >= 2) Color(0xFF4A2E1F) else Color(0x99000000), from, to, if (drop >= 2) 6f else 2f)
        }
        edge(x, y - 1, a, b)
        edge(x + 1, y, b, c)
        edge(x, y + 1, d, c)
        edge(x - 1, y, a, d)
        if (map.tile * zoom >= 28f) {
            val middle = at(x + 0.5f, y + 0.5f)
            drawContext.canvas.nativeCanvas.drawText("$level", middle.x, middle.y + number.textSize * 0.35f, number)
        }
    }
    if (grid) {
        val faint = Color(0x35000000)
        for (i in 0..map.width) drawLine(faint, at(i.toFloat(), 0f), at(i.toFloat(), h))
        for (i in 0..map.height) drawLine(faint, at(0f, i.toFloat()), at(w, i.toFloat()))
    }
    val unit = map.tile * zoom
    for (o in map.objects.sortedBy { if (map.iso) it.x + it.y else it.y }) {
        if (!o.visible) continue
        val picture = pictures[o.sprite]
        val color = colorOf(o.color)
        if (o.type == "building") {
            val a = at(o.x, o.y)
            val b = at(o.x + o.w, o.y)
            val c = at(o.x + o.w, o.y + o.h)
            val d = at(o.x, o.y + o.h)
            val up = Offset(0f, -o.tall * zoom)
            val side = Color(color.red * 0.65f, color.green * 0.65f, color.blue * 0.65f)
            quad(path, d, c, c + up, d + up, side)
            if (map.iso) quad(path, c, b, b + up, c + up, Color(color.red * 0.8f, color.green * 0.8f, color.blue * 0.8f))
            if (picture != null) laid(picture, a + up, b - a, d - a)
            else quad(path, a + up, b + up, c + up, d + up, color)
        } else if (o.type == "light") {
            val p = at(o.x, o.y)
            drawCircle(color, max(6f, unit * 0.18f), p)
            if (grid || o.id == selected) drawCircle(color.copy(alpha = 0.5f), o.radius * unit, p, style = Stroke(1.5f))
        } else {
            val p = at(o.x, o.y)
            val side = o.size * unit
            rotate(o.angle, p) {
                if (picture != null) drawImage(
                    picture, dstOffset = androidx.compose.ui.unit.IntOffset((p.x - side / 2f).toInt(), (p.y - side / 2f).toInt()),
                    dstSize = IntSize(max(1, side.toInt()), max(1, side.toInt())), filterQuality = FilterQuality.None
                ) else {
                    if (o.type == "unit") drawCircle(color, side * 0.4f, p)
                    else drawRect(color, p - Offset(side / 2f, side / 2f), Size(side, side))
                    // which way it faces
                    drawLine(Color.White, p, p + Offset(side * 0.4f, 0f), 2f)
                }
            }
        }
    }
    if (map.ambient.isNotEmpty()) {
        quad(path, at(0f, 0f), at(w, 0f), at(w, h), at(0f, h), colorOf(map.ambient).copy(alpha = 0.55f))
        for (o in map.objects) if (o.visible && o.type == "light") {
            val p = at(o.x, o.y)
            val r = max(1f, o.radius * unit)
            drawCircle(
                Brush.radialGradient(listOf(colorOf(o.color).copy(alpha = (o.strength * 0.5f).coerceIn(0f, 1f)), Color.Transparent), p, r),
                r, p, blendMode = BlendMode.Plus
            )
        }
    }
    map.objects.firstOrNull { it.id == selected }?.let { o ->
        val gold = Color(0xFFFFC107)
        if (o.type == "building") {
            val a = at(o.x, o.y)
            val b = at(o.x + o.w, o.y)
            val c = at(o.x + o.w, o.y + o.h)
            val d = at(o.x, o.y + o.h)
            for ((p, q) in listOf(a to b, b to c, c to d, d to a)) drawLine(gold, p, q, 3f)
        } else {
            val p = at(o.x, o.y)
            val r = max(14f, o.size * unit * 0.6f)
            drawCircle(gold, r, p, style = Stroke(3f))
            val d = Math.toRadians(o.angle.toDouble())
            drawLine(gold, p, p + Offset(kotlin.math.cos(d).toFloat(), kotlin.math.sin(d).toFloat()) * (r * 1.5f), 3f)
        }
    }
}

@Composable
private fun Label(text: String) =
    Text(text, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)

@Composable
private fun Chip(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.height(28.dp).background(if (on) cs.primary else cs.surfaceVariant, RoundedCornerShape(3.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (on) cs.onPrimary else cs.onSurface) }
}

/** Bigger maps change in bigger steps. */
private fun sizeStep(n: Int): Float = if (n >= 1024) 512f else if (n >= 256) 128f else if (n >= 64) 32f else 4f

@Composable
private fun NumberLine(label: String, value: Float, step: Float, onSet: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(Modifier.width(62.dp)) { Label(label) }
        Chip("−", false) { onSet(value - step) }
        Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
            Label(if (value == value.toInt().toFloat()) value.toInt().toString() else "%.2f".format(value))
        }
        Chip("+", false) { onSet(value + step) }
    }
}

/** A text value that is handed on when the tick next to it is tapped. */
@Composable
private fun TextLine(label: String, value: String, onSet: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var text by remember(value) { mutableStateOf(value) }
    Label(label)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            text, { text = it }, singleLine = true, textStyle = TextStyle(color = cs.onSurface, fontSize = 12.sp), cursorBrush = SolidColor(cs.onSurface),
            modifier = Modifier.width(150.dp).background(cs.surfaceVariant, RoundedCornerShape(3.dp)).padding(6.dp)
        )
        Chip("OK", false) { onSet(text.trim()) }
    }
}
