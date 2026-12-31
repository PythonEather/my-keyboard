package com.expressive.keyboard

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import kotlinx.coroutines.launch
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.floor
import kotlin.math.min

/*
 * 12.3.0 beta 16: the Atlas editor screen. Tools on the left, the sprite in the middle, colour, layers and sprites on the right.
 * One finger draws, two fingers move and zoom. The rules are in AtlasTools.kt.
 */

private val A_BACK = Color(0xFF1E1E1E)
private val A_PANEL = Color(0xFF383838)
private val A_PICK = Color(0xFF0074BD)
private val A_TEXT = Color(0xFFD8D8D8)
private val A_SWATCHES = listOf(
    0xFF000000, 0xFF20242A, 0xFF6B6F76, 0xFFFFFFFF, 0xFF3E4A24, 0xFF556B2F, 0xFF8A9A5B, 0xFFC2B280,
    0xFF6D4C41, 0xFFD32F2F, 0xFFF57C00, 0xFFFBC02D, 0xFF388E3C, 0xFF1976D2, 0xFF80DEEA, 0xFF7B1FA2
).map { it.toInt() }

private const val BRUSH = 0
private const val ERASER = 1
private const val FILL = 2
private const val LINE = 3
private const val RECT = 4
private const val BOX = 5
private const val OVAL = 6
private const val DISC = 7
private const val PICK = 8
private const val PIVOT = 9
private const val LIGHT = 10

private fun atlasBitmap(pixels: IntArray, size: Int) = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()

@Composable
internal fun AtlasEditorDialog(pkg: String, pluginId: String, onChange: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val names = remember(pkg) { Atlas.names(pkg) }
    var name by remember { mutableStateOf(Atlas.names(pkg).firstOrNull() ?: "sprite") }
    var sprite by remember { mutableStateOf(Atlas.load(pkg, name) ?: Atlas.blank(64)) }
    var nameText by remember { mutableStateOf(name) }
    var active by remember { mutableIntStateOf(sprite.layers.lastIndex) }
    var rev by remember { mutableIntStateOf(0) }
    var dirty by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var help by remember { mutableStateOf(names.isEmpty()) }
    var closeFailed by remember { mutableStateOf(false) }
    var from3d by remember { mutableStateOf<String?>(null) }

    var tool by remember { mutableIntStateOf(BRUSH) }
    var width by remember { mutableIntStateOf(1) }
    var ink by remember { mutableIntStateOf(0xFF556B2F.toInt()) }
    var inkText by remember { mutableStateOf("#556B2F") }
    var mirrorUD by remember { mutableStateOf(false) }
    var mirrorLR by remember { mutableStateOf(false) }
    var grid by remember { mutableStateOf(true) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize(1, 1)) }

    var onion by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var fps by remember { mutableIntStateOf(8) }
    var frameAt by remember { mutableIntStateOf(0) }
    var nightView by remember { mutableStateOf(false) }
    var building by remember { mutableStateOf(false) }
    var floors by remember { mutableIntStateOf(8) }
    var litPercent by remember { mutableIntStateOf(60) }
    val group = remember(pkg, name) { AtlasExtras.frames(name, Atlas.names(pkg)) }
    val playImages = remember(pkg, playing) {
        if (!playing) emptyList() else group.mapNotNull { n -> Atlas.load(pkg, n)?.let { atlasBitmap(it.composite(), it.size) } }
    }
    val ghost = remember(pkg, name, onion) {
        val at = group.indexOf(name)
        if (!onion || group.size < 2 || at < 0) null
        else Atlas.load(pkg, group[(at + group.size - 1) % group.size])?.let { atlasBitmap(it.composite(), it.size) }
    }
    LaunchedEffect(playing, fps) {
        while (playing) {
            kotlinx.coroutines.delay(1000L / fps)
            frameAt++
        }
    }

    val undo = remember { ArrayList<Pair<Int, IntArray>>() }
    val redo = remember { ArrayList<Pair<Int, IntArray>>() }

    fun setInk(c: Int) { ink = c; inkText = TextureMaker.hex(c) }
    fun changed() { rev++; dirty = true; closeFailed = false }
    fun forget() { undo.clear(); redo.clear() }
    fun step(from: ArrayList<Pair<Int, IntArray>>, to: ArrayList<Pair<Int, IntArray>>) {
        val (at, pixels) = from.removeLastOrNull() ?: return
        if (at !in sprite.layers.indices) return
        to.add(at to sprite.layers[at].pixels)
        sprite.layers[at].pixels = pixels
        changed()
    }

    // ---------------- drawing
    fun cellSize(): Float = min(box.width, box.height) * 0.9f / sprite.size * zoom
    fun origin(): Offset = Offset(box.width / 2f, box.height / 2f) + pan - Offset(sprite.size * cellSize() / 2f, sprite.size * cellSize() / 2f)
    fun cellOf(p: Offset): IntOffset {
        val o = origin()
        val c = cellSize()
        return IntOffset(floor((p.x - o.x) / c).toInt(), floor((p.y - o.y) / c).toInt())
    }

    /** Draws from [a] to [b] on the active layer; [base] is the layer as it was when the finger went down. */
    fun stroke(base: IntArray, a: IntOffset, previous: IntOffset, b: IntOffset) {
        val layer = sprite.layers[active]
        val n = sprite.size
        val px = if (tool >= LINE) base.copyOf() else layer.pixels
        when (tool) {
            BRUSH -> Atlas.line(px, n, previous.x, previous.y, b.x, b.y, width, ink, mirrorLR, mirrorUD)
            ERASER -> Atlas.line(px, n, previous.x, previous.y, b.x, b.y, width, 0, mirrorLR, mirrorUD)
            FILL -> Atlas.fill(px, n, b.x, b.y, ink, mirrorLR, mirrorUD)
            LIGHT -> AtlasExtras.light(px, n, b.x, b.y, width * 2 + 1, ink, mirrorLR, mirrorUD)
            LINE -> Atlas.line(px, n, a.x, a.y, b.x, b.y, width, ink, mirrorLR, mirrorUD)
            RECT, BOX -> Atlas.rect(px, n, a.x, a.y, b.x, b.y, tool == BOX, width, ink, mirrorLR, mirrorUD)
            OVAL, DISC -> Atlas.oval(px, n, a.x, a.y, b.x, b.y, tool == DISC, width, ink, mirrorLR, mirrorUD)
        }
        layer.pixels = px
        changed()
    }

    /** Light points go on a glow layer: picks one, or makes it. False when the sprite has no room for it. */
    fun glowLayer(): Boolean {
        if (sprite.layers.getOrNull(active)?.let { AtlasExtras.isGlow(it) } == true) return true
        val at = sprite.layers.indexOfLast { AtlasExtras.isGlow(it) }
        if (at >= 0) { active = at; return true }
        if (sprite.layers.size >= Atlas.MAX_LAYERS) { message = uiL("Free one layer for the lights.", "Освободите слой для света."); return false }
        sprite.layers.add(AtlasLayer("glow", IntArray(sprite.size * sprite.size)))
        active = sprite.layers.lastIndex
        changed()
        return true
    }

    // ---------------- the project
    /** The project with the open sprite written into it, or null when that failed. */
    fun saved(): String? {
        if (!dirty) return pkg
        return runCatching { PluginPackage.putBytes(pkg, Atlas.path(name), Atlas.encode(sprite).toByteArray(Charsets.UTF_8), replace = true) }
            .onSuccess {
                onChange(it)
                dirty = false
                ScriptHost.log(pluginId, "atlas: saved $name (${sprite.size}x${sprite.size}, ${sprite.layers.size} layers)")
                message = uiL("Saved $name. Save the project to keep it.", "Сохранено: $name. Сохраните проект.")
            }
            .onFailure { message = it.message ?: it.toString() }
            .getOrNull()
    }

    fun show(next: AtlasSprite, nextName: String) {
        sprite = next
        name = nextName
        nameText = nextName
        active = next.layers.lastIndex
        zoom = 1f
        pan = Offset.Zero
        playing = false
        forget()
        rev++
    }

    fun open(other: String) {
        if (saved() == null) return
        val next = Atlas.load(pkg, other)
        if (next == null) { message = uiL("Could not read $other.", "Не удалось прочитать $other."); return }
        // another frame of the same set keeps the zoom, so you can flip between frames
        val same = AtlasExtras.base(other) == AtlasExtras.base(name) && next.size == sprite.size
        val keepZoom = zoom
        val keepPan = pan
        show(next, other)
        if (same) { zoom = keepZoom; pan = keepPan }
    }

    fun addFrame() {
        if (name !in Atlas.names(pkg)) dirty = true
        val project = saved() ?: return
        runCatching { AtlasExtras.addFrame(project, name) }
            .onSuccess { (next, made) ->
                onChange(next)
                Atlas.load(next, made)?.let {
                    val keepZoom = zoom
                    val keepPan = pan
                    show(it, made)
                    zoom = keepZoom
                    pan = keepPan
                }
                ScriptHost.log(pluginId, "atlas: added frame $made")
                message = uiL("Frame $made added. Change it, then Pack sheet.", "Кадр $made добавлен. Измените его и соберите лист.")
            }
            .onFailure { message = it.message ?: it.toString() }
    }

    fun makeCopies(make: (String) -> Pair<String, List<String>>) {
        if (name !in Atlas.names(pkg)) dirty = true
        val project = saved() ?: return
        runCatching { make(project) }
            .onSuccess { (next, made) ->
                onChange(next)
                ScriptHost.log(pluginId, "atlas: made ${made.joinToString()}")
                message = uiL("Made ${made.joinToString()}. Tap Pack sheet.", "Готово: ${made.joinToString()}. Соберите лист.")
            }
            .onFailure { message = it.message ?: it.toString() }
    }

    fun makeBuilding() {
        val project = saved() ?: return
        val have = Atlas.names(project)
        if (have.size >= Atlas.MAX_SPRITES) { message = uiL("${Atlas.MAX_SPRITES} sprites is the limit.", "Максимум спрайтов: ${Atlas.MAX_SPRITES}."); return }
        val made = AtlasExtras.building(sprite.size, floors, ink and 0xFFFFFF, litPercent, System.nanoTime())
        show(made, Atlas.freeName("tower", have))
        active = 1
        dirty = true
    }

    fun create(size: Int) {
        val project = saved() ?: return
        val have = Atlas.names(project)
        if (have.size >= Atlas.MAX_SPRITES) { message = uiL("${Atlas.MAX_SPRITES} sprites is the limit.", "Максимум спрайтов: ${Atlas.MAX_SPRITES}."); return }
        val wanted = Atlas.cleanName(nameText)?.takeIf { it != "sheet" } ?: "sprite"
        show(Atlas.blank(size), Atlas.freeName(wanted, have))
        dirty = true
    }

    fun rename() {
        val to = Atlas.cleanName(nameText)
        if (to == null || to == "sheet") { message = uiL("Use letters, digits, _ or -.", "Только латиница, цифры, _ и -."); return }
        if (to == name) return
        if (to in names) { message = uiL("That name is taken.", "Имя занято."); return }
        if (name !in names) { name = to; dirty = true; return }
        val project = saved() ?: return
        runCatching { Atlas.rename(project, name, to) }
            .onSuccess { onChange(it); name = to; message = uiL("Renamed to $to.", "Переименовано: $to.") }
            .onFailure { message = it.message ?: it.toString() }
    }

    fun delete() {
        if (name !in names) { show(Atlas.blank(sprite.size), name); dirty = false; return }
        runCatching { PluginPackage.remove(pkg, Atlas.path(name)) }
            .onSuccess { next ->
                onChange(next)
                ScriptHost.log(pluginId, "atlas: deleted $name")
                val other = Atlas.names(next).firstOrNull()
                dirty = false
                show(other?.let { Atlas.load(next, it) } ?: Atlas.blank(64), other ?: "sprite")
                message = uiL("Deleted. Pack again to update the sheet.", "Удалено. Соберите лист заново.")
            }
            .onFailure { message = it.message ?: it.toString() }
    }

    fun pack() {
        val project = saved() ?: return
        runCatching { Atlas.pack(project) }
            .onSuccess {
                onChange(it.stored)
                ScriptHost.log(pluginId, "atlas: packed ${it.order.count { n -> n.isNotEmpty() }} sprites, cell ${it.cell}, rows ${it.rows}")
                val cells = it.order.mapIndexed { i, n -> if (n.isEmpty()) null else "${i + 1}=$n" }.filterNotNull().joinToString()
                val anims = AtlasExtras.animationText(it.order)
                val cut = if (it.clipped.isEmpty()) "" else uiL("  Cut off by the pivot: ", "  Обрезано из-за опоры: ") + it.clipped.joinToString()
                if (anims.isNotEmpty()) ScriptHost.log(pluginId, "atlas: $anims")
                message = "atlas/sheet.png  cols=8 rows=${it.rows}  $cells$cut" + if (anims.isEmpty()) "" else "\n$anims"
            }
            .onFailure { message = it.message ?: it.toString() }
    }

    val importPng = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            if (sprite.layers.size >= Atlas.MAX_LAYERS) message = uiL("8 layers is the limit.", "Максимум 8 слоёв.")
            else {
                val picture = runCatching { readPicked(context, uri).bytes?.let { decodePixels(it, 1024) } }.getOrNull()
                if (picture == null) message = uiL("Could not read that picture.", "Не удалось прочитать картинку.")
                else {
                    sprite.layers.add(AtlasLayer("import", Atlas.fit(picture.first, picture.second, picture.third, sprite.size)))
                    active = sprite.layers.lastIndex
                    changed()
                }
            }
        }
    }
    val exportPng = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)!!.use { it.write(PngWriter.encode(sprite.size, sprite.size, sprite.composite())) }
            }
                .onSuccess { message = uiL("PNG exported.", "PNG сохранён.") }
                .onFailure { message = it.message ?: it.toString() }
        }
    }

    fun close() {
        if (saved() != null || closeFailed) onClose()
        else { closeFailed = true; message = (message ?: "") + uiL(" — close again to leave without saving.", " — закройте ещё раз, чтобы выйти без сохранения.") }
    }

    from3d?.let { project ->
        PreRenderDialog(project, { from3d = null }) { next, first ->
            onChange(next)
            dirty = false
            Atlas.load(next, first)?.let { show(it, first) }
            ScriptHost.log(pluginId, "atlas: pre-rendered $first")
            message = uiL("Rendered and packed. Save the project to keep it.", "Готово. Сохраните проект.")
            from3d = null
        }
    }

    Dialog(
        onDismissRequest = { close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = A_BACK) {
            val tick = rev
            val picture = remember(tick, sprite, nightView) {
                atlasBitmap(if (nightView) AtlasExtras.nightPreview(sprite) else sprite.composite(), sprite.size)
            }
            val board: @Composable (Modifier) -> Unit = { m ->
                val tick = rev
                Canvas(
                        m.clipToBounds().onSizeChanged { box = it }.pointerInput(Unit) {
                            awaitEachGesture {
                                val first = awaitFirstDown()
                                val start = cellOf(first.position)
                                var previous = start
                                val inside = start.x in 0 until sprite.size && start.y in 0 until sprite.size
                                val picking = tool == PICK
                                if (picking) {
                                    if (inside) {
                                        val c = sprite.composite()[start.y * sprite.size + start.x]
                                        if (c ushr 24 != 0) { setInk(c or 0xFF000000.toInt()); tool = BRUSH }
                                    }
                                }
                                val pivoting = tool == PIVOT
                                val drawing = !playing && !nightView && !picking && !pivoting &&
                                    (tool != LIGHT || (inside && glowLayer())) && active in sprite.layers.indices
                                val base = if (drawing) sprite.layers[active].pixels.copyOf() else IntArray(0)
                                var painted = false
                                var pinched = false
                                val wasDirty = dirty
                                if (drawing) {
                                    stroke(base, start, start, start)
                                    painted = true
                                }
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val down = event.changes.count { it.pressed }
                                    if (down >= 2) {
                                        // a second finger means move or zoom: take back what the first one drew
                                        if (painted) {
                                            sprite.layers[active].pixels = base
                                            painted = false
                                            dirty = wasDirty
                                            rev++
                                        }
                                        pinched = true
                                        zoom = (zoom * event.calculateZoom()).coerceIn(0.5f, 16f)
                                        pan += event.calculatePan()
                                    } else if (down == 1 && painted && !pinched && tool != FILL && tool != LIGHT) {
                                        val now = cellOf(event.changes.first { it.pressed }.position)
                                        if (now != previous) {
                                            stroke(base, start, previous, now)
                                            previous = now
                                        }
                                    }
                                    event.changes.forEach { it.consume() }
                                    if (down == 0) break
                                }
                                if (pivoting && !pinched && inside) {
                                    val o = origin()
                                    val c = cellSize()
                                    sprite.pivotX = kotlin.math.round((first.position.x - o.x) / c).toInt().coerceIn(0, sprite.size)
                                    sprite.pivotY = kotlin.math.round((first.position.y - o.y) / c).toInt().coerceIn(0, sprite.size)
                                    changed()
                                }
                                if (painted) {
                                    undo.add(active to base)
                                    if (undo.size > 30) undo.removeAt(0)
                                    redo.clear()
                                }
                            }
                        }
                    ) {
                        val c = cellSize()
                        val o = origin()
                        val side = sprite.size * c
                        val block = side / 8f
                        for (y in 0 until 8) for (x in 0 until 8) {
                            val even = (x + y) % 2 == 0
                            val shade = if (nightView) { if (even) Color(0xFF151A2A) else Color(0xFF101422) } else if (even) Color(0xFF9A9A9A) else Color(0xFF777777)
                            drawRect(shade, o + Offset(x * block, y * block), Size(block, block))
                        }
                        val shown = if (playing && playImages.isNotEmpty()) playImages[frameAt % playImages.size] else picture
                        drawImage(
                            shown,
                            dstOffset = IntOffset(o.x.toInt(), o.y.toInt()),
                            dstSize = IntSize(side.toInt(), side.toInt()),
                            filterQuality = FilterQuality.None
                        )
                        if (!playing) ghost?.let {
                            drawImage(
                                it,
                                dstOffset = IntOffset(o.x.toInt(), o.y.toInt()),
                                dstSize = IntSize(side.toInt(), side.toInt()),
                                alpha = 0.35f,
                                filterQuality = FilterQuality.None
                            )
                        }
                        if (tool == PIVOT && tick >= 0) {
                            val at = o + Offset(sprite.pivotX * c, sprite.pivotY * c)
                            drawLine(Color.Red, at - Offset(14f, 0f), at + Offset(14f, 0f), 3f)
                            drawLine(Color.Red, at - Offset(0f, 14f), at + Offset(0f, 14f), 3f)
                        }
                        if (grid && c >= 8f) {
                            val faint = Color(0x30000000)
                            for (i in 0..sprite.size) {
                                drawLine(faint, o + Offset(i * c, 0f), o + Offset(i * c, side))
                                drawLine(faint, o + Offset(0f, i * c), o + Offset(side, i * c))
                            }
                        }
                        if (mirrorUD) drawLine(A_PICK, o + Offset(0f, side / 2f), o + Offset(side, side / 2f), 2f)
                        if (mirrorLR) drawLine(A_PICK, o + Offset(side / 2f, 0f), o + Offset(side / 2f, side), 2f)
                    }
            }
            StudioToolsFrame {
            if (newPagesOn(context)) Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().background(NextBack).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                var panel by remember { mutableIntStateOf(0) }
                GlassTop("Sprites", { close() }) {
                    GlassPill("Undo") { step(undo, redo) }
                    GlassPill("Redo") { step(redo, undo) }
                    GlassPill("Fit") { zoom = 1f; pan = Offset.Zero }
                    GlassPill("Help") { help = true }
                    GlassPill("Save", color = GlassGreen) { saved() }
                }
                Text(name + (if (dirty) " (not saved)" else "") + ". One finger draws, two fingers move.", color = Color.White, fontSize = 12.sp)
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                board(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(320.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                message?.let { Text(it, color = Color(0xFFBDBDBD), fontSize = 12.sp, maxLines = 3) }
                Acts {
                    val icons = listOf(Icons.Rounded.Brush, Icons.Rounded.AutoFixNormal, Icons.Rounded.FormatColorFill, Icons.Rounded.HorizontalRule, Icons.Rounded.CropSquare, Icons.Rounded.Square, Icons.Rounded.RadioButtonUnchecked, Icons.Rounded.Circle, Icons.Rounded.Colorize, Icons.Rounded.CenterFocusWeak, Icons.Rounded.Lightbulb)
                    val labels = listOf("Brush", "Eraser", "Fill", "Line", "Frame", "Box", "Ring", "Disc", "Pick", "Pivot", "Light")
                    labels.forEachIndexed { i, label -> Act(icons[i], label, main = tool == i) { tool = i } }
                }
                Acts { for (c in A_SWATCHES) Box(Modifier.size(38.dp).background(Color(c)).border(3.dp, if (ink == c) Color.White else NextBack).clickable { setInk(c) }) }
                Acts {
                    listOf("Draw", "Layers", "Frames", "Sprites", "More").forEachIndexed { i, label -> Act(Icons.Rounded.ExpandMore, label, main = panel == i) { panel = i } }
                }
                Column(Modifier.fillMaxWidth().heightIn(max = 160.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    when (panel) {
                        0 -> Acts {
                            Act(Icons.Rounded.Remove, "Thinner") { if (width > 1) width-- }
                            Act(Icons.Rounded.Add, "Thicker ($width)") { if (width < 32) width++ }
                            Act(Icons.Rounded.SwapVert, "Mirror up/down", main = mirrorUD) { mirrorUD = !mirrorUD }
                            Act(Icons.Rounded.SwapHoriz, "Mirror left/right", main = mirrorLR) { mirrorLR = !mirrorLR }
                            Act(Icons.Rounded.GridOn, "Grid", main = grid) { grid = !grid }
                        }
                        1 -> {
                            for (i in sprite.layers.indices.reversed()) {
                                val layer = sprite.layers[i]
                                Acts {
                                    Act(if (layer.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, if (layer.visible) "Shown" else "Hidden") { layer.visible = !layer.visible; changed() }
                                    Act(Icons.Rounded.Layers, layer.name, main = active == i && rev >= 0) { active = i; rev++ }
                                }
                            }
                            Acts {
                                Act(Icons.Rounded.Add, "Add layer", enabled = sprite.layers.size < Atlas.MAX_LAYERS) {
                                    sprite.layers.add(AtlasLayer(Atlas.freeName("layer", sprite.layers.map { it.name }), IntArray(sprite.size * sprite.size)))
                                    active = sprite.layers.lastIndex; forget(); changed()
                                }
                                Act(Icons.Rounded.Delete, "Delete layer", enabled = sprite.layers.size > 1) {
                                    if (sprite.layers.size > 1) { sprite.layers.removeAt(active); active = active.coerceAtMost(sprite.layers.lastIndex); forget(); changed() }
                                }
                            }
                        }
                        2 -> {
                            Acts {
                                if (group.size > 1) for (n in group) Act(Icons.Rounded.Image, n.takeLast(2), main = n == name) { if (n != name) open(n) }
                                Act(Icons.Rounded.Add, "Add frame") { addFrame() }
                            }
                            Acts {
                                Act(if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, if (playing) "Stop" else "Play") { if (playing) playing = false else if (saved() != null) { frameAt = 0; playing = true } }
                                Act(Icons.Rounded.Remove, "Slower") { if (fps > 1) fps-- }
                                Act(Icons.Rounded.Add, "Faster ($fps)") { if (fps < 30) fps++ }
                                Act(Icons.Rounded.Flip, "Onion", main = onion) { onion = !onion }
                            }
                        }
                        3 -> {
                            Acts { for (n in names) Act(Icons.Rounded.Image, n, main = n == name) { if (n != name) open(n) } }
                            Box1(nameText, "Name", Modifier.fillMaxWidth()) { nameText = it }
                            Acts { for (size in Atlas.SIZES) Act(Icons.Rounded.Add, "New $size") { create(size) } }
                            Acts {
                                Act(Icons.Rounded.Edit, "Rename") { rename() }
                                Act(Icons.Rounded.Delete, "Delete sprite") { delete() }
                            }
                        }
                        else -> Acts {
                            Act(Icons.Rounded.GridView, "Pack sheet", main = true) { pack() }
                            Act(Icons.Rounded.FileOpen, "Import PNG") { importPng.launch(arrayOf("image/png", "image/jpeg", "image/webp")) }
                            Act(Icons.Rounded.FileDownload, "Export PNG") { exportPng.launch("$name.png") }
                            Act(Icons.Rounded.ViewInAr, "3D to sprites") { from3d = saved() }
                            Act(Icons.Rounded.Apartment, "Building") { building = true }
                            Act(Icons.Rounded.Group, "Team copy") { makeCopies { AtlasExtras.teamCopy(it, name, ink) } }
                            Act(Icons.Rounded.DarkMode, "Night view", main = nightView) { nightView = !nightView }
                            Act(Icons.Rounded.NightsStay, "Night sprite") { makeCopies { AtlasExtras.nightCopy(it, name) } }
                        }
                    }
                }
                }
            }
            }
            else Column(Modifier.fillMaxSize().systemBarsPadding().imePadding(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    Modifier.fillMaxWidth().background(A_PANEL).horizontalScroll(rememberScrollState()).padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    AtlasBtn("Close") { close() }
                    AtlasText(uiL("Atlas editor", "Редактор атласа") + " · $name" + (if (dirty) " *" else ""))
                    AtlasField(nameText, 110) { nameText = it }
                    AtlasBtn(uiL("Rename", "Переименовать")) { rename() }
                    AtlasText(uiL("New:", "Новый:"))
                    for (s in Atlas.SIZES) AtlasBtn("$s") { create(s) }
                    AtlasBtn(uiL("Save", "Сохранить")) { saved() }
                    AtlasBtn(uiL("Import PNG", "Импорт PNG")) { importPng.launch(arrayOf("image/png", "image/jpeg", "image/webp")) }
                    AtlasBtn(uiL("Export PNG", "Экспорт PNG")) { exportPng.launch("$name.png") }
                    AtlasBtn(uiL("Pack sheet", "Собрать лист")) { pack() }
                    AtlasBtn(uiL("3D to sprites", "3D в спрайты")) { from3d = saved() }
                    AtlasBtn("?") { help = true }
                }
                Row(
                    Modifier.fillMaxWidth().background(A_PANEL).horizontalScroll(rememberScrollState()).padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    AtlasText(uiL("Frames:", "Кадры:"))
                    if (group.size > 1) for (n in group) AtlasBtn(n.takeLast(2), n == name) { if (n != name) open(n) }
                    AtlasBtn(uiL("+ Frame", "+ Кадр")) { addFrame() }
                    AtlasBtn(uiL("Onion", "Калька"), onion) { onion = !onion }
                    AtlasBtn(if (playing) "Stop" else "Play", playing) {
                        if (playing) { playing = false } else if (saved() != null) { frameAt = 0; playing = true }
                    }
                    AtlasBtn("−") { if (fps > 1) fps-- }
                    AtlasText("$fps fps")
                    AtlasBtn("+") { if (fps < 30) fps++ }
                    AtlasBtn(uiL("Team copy", "Цвет команды")) { makeCopies { AtlasExtras.teamCopy(it, name, ink) } }
                    AtlasBtn(uiL("Night view", "Ночной вид"), nightView) { nightView = !nightView }
                    AtlasBtn(uiL("Night sprite", "Ночной спрайт")) { makeCopies { AtlasExtras.nightCopy(it, name) } }
                    AtlasBtn(uiL("Building", "Здание")) { building = true }
                }
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Column(
                        Modifier.width(92.dp).fillMaxHeight().background(A_PANEL).verticalScroll(rememberScrollState()).padding(4.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        val labels = listOf(
                            uiL("Brush", "Кисть"), uiL("Eraser", "Ластик"), uiL("Fill", "Заливка"), uiL("Line", "Линия"),
                            uiL("Rect", "Рамка"), uiL("Box", "Блок"), uiL("Oval", "Овал"), uiL("Disc", "Круг"), uiL("Pick", "Пипетка"),
                            uiL("Pivot", "Опора"), uiL("Light", "Свет")
                        )
                        labels.forEachIndexed { i, label -> AtlasBtn(label, tool == i, Modifier.fillMaxWidth()) { tool = i } }
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                            AtlasBtn("−") { if (width > 1) width-- }
                            AtlasText("$width")
                            AtlasBtn("+") { if (width < 32) width++ }
                        }
                        AtlasBtn(uiL("Mirror up/down", "Зеркало вверх/вниз"), mirrorUD, Modifier.fillMaxWidth()) { mirrorUD = !mirrorUD }
                        AtlasBtn(uiL("Mirror left/right", "Зеркало влево/вправо"), mirrorLR, Modifier.fillMaxWidth()) { mirrorLR = !mirrorLR }
                        AtlasBtn(uiL("Grid", "Сетка"), grid, Modifier.fillMaxWidth()) { grid = !grid }
                        AtlasBtn(uiL("Undo", "Отмена"), false, Modifier.fillMaxWidth()) { step(undo, redo) }
                        AtlasBtn(uiL("Redo", "Повтор"), false, Modifier.fillMaxWidth()) { step(redo, undo) }
                        AtlasBtn(uiL("Fit", "Вписать"), false, Modifier.fillMaxWidth()) { zoom = 1f; pan = Offset.Zero }
                    }

                    board(Modifier.weight(1f).fillMaxHeight())

                    Column(
                        Modifier.width(190.dp).fillMaxHeight().background(A_PANEL).verticalScroll(rememberScrollState()).padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(26.dp).background(Color(ink)).border(1.dp, A_TEXT))
                            AtlasField(inkText, 90) { text -> inkText = text; TextureMaker.parseColor(text)?.let { ink = it } }
                        }
                        for (row in A_SWATCHES.chunked(8)) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            for (c in row) Box(Modifier.size(20.dp).background(Color(c)).clickable { setInk(c) })
                        }

                        AtlasText(uiL("Layers (top first)", "Слои (верхний первый)"))
                        for (i in sprite.layers.indices.reversed()) {
                            val layer = sprite.layers[i]
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                AtlasBtn(if (layer.visible) "Shown" else "Hidden") { layer.visible = !layer.visible; changed() }
                                AtlasBtn(layer.name, active == i, Modifier.weight(1f)) { active = i }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            AtlasBtn("+") {
                                if (sprite.layers.size < Atlas.MAX_LAYERS) {
                                    val label = Atlas.freeName("layer", sprite.layers.map { it.name })
                                    sprite.layers.add(AtlasLayer(label, IntArray(sprite.size * sprite.size)))
                                    active = sprite.layers.lastIndex
                                    forget()
                                    changed()
                                }
                            }
                            AtlasBtn("Delete") {
                                if (sprite.layers.size > 1) {
                                    sprite.layers.removeAt(active)
                                    active = active.coerceAtMost(sprite.layers.lastIndex)
                                    forget()
                                    changed()
                                }
                            }
                            AtlasBtn("Up") {
                                if (active < sprite.layers.lastIndex) {
                                    sprite.layers.add(active + 1, sprite.layers.removeAt(active))
                                    active++
                                    forget()
                                    changed()
                                }
                            }
                            AtlasBtn("Down") {
                                if (active > 0) {
                                    sprite.layers.add(active - 1, sprite.layers.removeAt(active))
                                    active--
                                    forget()
                                    changed()
                                }
                            }
                        }
                        sprite.layers.getOrNull(active)?.let { layer ->
                            AtlasText(uiL("Opacity ", "Непрозрачность ") + "${layer.opacity}%")
                            Slider(
                                value = layer.opacity.toFloat(), onValueChange = { layer.opacity = it.toInt(); changed() },
                                valueRange = 0f..100f, modifier = Modifier.height(24.dp)
                            )
                        }

                        AtlasText(uiL("Sprites", "Спрайты"))
                        for (n in names) AtlasBtn(n, n == name, Modifier.fillMaxWidth()) { if (n != name) open(n) }
                        AtlasBtn(uiL("Delete sprite", "Удалить спрайт")) { delete() }
                    }
                }
                message?.let { Box(Modifier.fillMaxWidth().background(A_PANEL).padding(horizontal = 6.dp, vertical = 2.dp)) { AtlasText(it, 2) } }
            }
            }
        }
        if (building && newPagesOn(context)) Dialog(onDismissRequest = { building = false }) {
            Column(Modifier.background(NextBack, RoundedCornerShape(3.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Make a building", color = Color.White, fontSize = 20.sp)
                Text("The walls take your brush colour.", color = Color(0xFFBDBDBD), fontSize = 13.sp)
                NextSlider("Floors: $floors", floors.toFloat(), 1f..30f) { floors = it.toInt() }
                NextSlider("Windows lit: $litPercent%", litPercent.toFloat(), 0f..100f) { litPercent = it.toInt() }
                Acts {
                    Act(Icons.Rounded.Close, "Cancel") { building = false }
                    Act(Icons.Rounded.Apartment, "Build", main = true) { building = false; makeBuilding() }
                }
            }
        }
        if (building && !newPagesOn(context)) AlertDialog(
            onDismissRequest = { building = false },
            title = { Text(uiL("Make a building", "Построить здание")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AtlasText(uiL("Wall colour = your brush colour. Size = this sprite's size.", "Цвет стен = цвет кисти. Размер = размер спрайта."), 3)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        AtlasText(uiL("Floors", "Этажи"))
                        AtlasBtn("−") { if (floors > 1) floors-- }
                        AtlasText("$floors")
                        AtlasBtn("+") { if (floors < 30) floors++ }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        AtlasText(uiL("Lit windows", "Горящие окна"))
                        for (v in listOf(30, 60, 90)) AtlasBtn("$v%", litPercent == v) { litPercent = v }
                    }
                }
            },
            confirmButton = { AtlasBtn(uiL("Build", "Построить")) { building = false; makeBuilding() } },
            dismissButton = { AtlasBtn(uiL("Close", "Закрыть")) { building = false } }
        )
        if (help) KitDialog(
            onDismissRequest = { help = false },
            confirmButton = { KitSoftBtn(onClick = { help = false }) { Text("OK") } },
            title = { Text(uiL("Make your first tank", "Твой первый танк")) },
            text = {
                Text(
                    uiL(
                        "One finger draws, two fingers move and zoom. The tank faces RIGHT.\n\n" +
                            "1. Type tank_hull, tap New 64.\n" +
                            "2. Turn on Mirror, so you draw only one side.\n" +
                            "3. Layer body: Box in dark colour for a track, then a green Box for the hull.\n" +
                            "4. Turn Mirror off. Layer shadow: a dark Box a little lower and to the left of the hull.\n" +
                            "5. Type tank_turret, tap New 64, turn Mirror on. Draw a Disc in the middle and a thick Line to the right for the gun.\n" +
                            "6. Tap Pack sheet. It shows the cell numbers and rows.\n" +
                            "7. In a 2D project, open the Scene tab and drag the sprite from Project onto the map. Or in Lua:\n\n",
                        "Один палец рисует, два двигают и приближают. Танк смотрит ВПРАВО.\n\n" +
                            "1. Напиши tank_hull, нажми Новый 64.\n" +
                            "2. Включи Зеркало: рисуешь только одну сторону.\n" +
                            "3. Слой body: тёмный Блок для гусеницы, потом зелёный Блок для корпуса.\n" +
                            "4. Выключи Зеркало. Слой shadow: тёмный Блок чуть ниже и левее корпуса.\n" +
                            "5. Напиши tank_turret, нажми Новый 64, включи Зеркало. Круг в центре и толстая Линия вправо — пушка.\n" +
                            "6. Нажми Собрать лист. Появятся номера клеток и rows.\n" +
                            "7. В 2D-проекте откройте вкладку сцены и перетащите спрайт из Проекта на карту. Или в Lua:\n\n"
                    ) +
                        uiL(
                            "Animate: + Frame copies the picture, change it, Onion shows the frame before, Play runs them.\n" +
                                "Turret or wing: tap Pivot, then tap the point it turns around.\n" +
                                "Team colour: paint a layer named team, pick a colour, Team copy.\n" +
                                "City: Building, then Night view. Night sprite makes the lights to draw with glow = true.\n\n",
                            "Анимация: + Кадр копирует картинку, измените её, Калька показывает прошлый кадр, Play проигрывает.\n" +
                                "Башня или крыло: Опора, затем тап по точке вращения.\n" +
                                "Цвет команды: раскрасьте слой team, выберите цвет, Цвет команды.\n" +
                                "Город: Здание, затем Ночной вид. Ночной спрайт даёт огни для glow = true.\n\n"
                        ) +
                        "local world = kb.world2d.new({ atlas = \"atlas/sheet.png\", cols = 8, rows = 1 })\n" +
                        "local tank = world:unit({ x = 5.5, y = 5.5, sprite = 1, turn = true, size = 1 })\n" +
                        "world:sprite({ parent = tank, sprite = 2, size = 1 })",
                    Modifier.verticalScroll(rememberScrollState())
                )
            }
        )
    }
}

@Composable
private fun PreRenderDialog(start: String, onDismiss: () -> Unit, onDone: (String, String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var project by remember { mutableStateOf(start) }
    val models = remember(project) { PreRender.models(project) }
    var model by remember { mutableStateOf(PreRender.models(start).firstOrNull() ?: "") }
    var name by remember { mutableStateOf("unit") }
    var directions by remember { mutableIntStateOf(8) }
    var size by remember { mutableIntStateOf(64) }
    var view by remember { mutableStateOf("top") }
    var front by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val resolver = context.contentResolver
            val file = resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "model.glb"
            val ext = file.substringAfterLast('.', "").lowercase()
            require(ext == "glb" || ext == "obj") { uiL("Pick a .glb or .obj file", "Выберите .glb или .obj") }
            val bytes = requireNotNull(resolver.openInputStream(uri)?.use { it.readBytes() })
            val path = "models/" + file.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").take(32) + "." + ext
            project = PluginPackage.putBytes(project, path, bytes, replace = true)
            model = path
        }.onFailure { error = it.message ?: it.toString() }
    }

    @Composable
    fun <T> Choices(label: String, all: List<T>, now: T, set: (T) -> Unit) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            AtlasText(label)
            for (v in all) AtlasBtn("$v", v == now) { set(v) }
        }
    }

    if (newPagesOn(context)) {
        Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
            Column(Modifier.background(NextBack, RoundedCornerShape(3.dp)).padding(18.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Turn a 3D model into sprites", color = Color.White, fontSize = 18.sp)
                Act(Icons.Rounded.FileOpen, "Import a .glb or .obj") { pick.launch(arrayOf("*/*")) }
                for (m in models) Act(Icons.Rounded.ViewInAr, m.removePrefix("models/"), main = m == model) { model = m }
                Box1(name, "Name", Modifier.fillMaxWidth()) { name = it }
                Text("Directions", color = Color.White, fontSize = 13.sp)
                Acts { for (v in PreRender.DIRECTIONS) Act(Icons.Rounded.Explore, "$v", main = v == directions) { directions = v } }
                Text("Size", color = Color.White, fontSize = 13.sp)
                Acts { for (v in Atlas.SIZES) Act(Icons.Rounded.GridOn, "$v", main = v == size) { size = v } }
                Text("Camera", color = Color.White, fontSize = 13.sp)
                Acts { for (v in PreRender.VIEWS) Act(Icons.Rounded.Videocam, v, main = v == view) { view = v } }
                Text("Turn the front", color = Color.White, fontSize = 13.sp)
                Acts { for (v in listOf(0, 90, 180, 270)) Act(Icons.Rounded.RotateRight, "$v", main = v == front) { front = v } }
                error?.let { Text(it, color = Color(0xFFFF7A7A), fontSize = 13.sp) }
                Acts {
                    Act(Icons.Rounded.Close, "Cancel", enabled = !busy) { onDismiss() }
                    Act(Icons.Rounded.PlayArrow, if (busy) "Rendering..." else "Render", main = true) {
                if (!busy && model.isNotEmpty()) {
                    busy = true
                    error = null
                    scope.launch {
                        val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching {
                                val frames = PreRender.render(context.cacheDir, project, model, directions, size, view, front)
                                PreRender.intoAtlas(project, name.trim(), frames, size)
                            }
                        }
                        busy = false
                        result.onSuccess { onDone(it, name.trim() + "_00") }.onFailure { error = it.message ?: it.toString() }
                    }
                }
                    }
                }
            }
        }
        return
    }

    KitDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { androidx.compose.material3.Text(uiL("3D model → sprites", "3D-модель → спрайты")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AtlasBtn(uiL("Import .glb / .obj", "Импорт .glb / .obj")) { pick.launch(arrayOf("*/*")) }
                for (m in models) AtlasBtn(m.removePrefix("models/"), m == model) { model = m }
                AtlasField(name, 160) { name = it }
                Choices(uiL("Headings", "Направления"), PreRender.DIRECTIONS, directions) { directions = it }
                Choices(uiL("Size", "Размер"), Atlas.SIZES, size) { size = it }
                Choices(uiL("View", "Вид"), PreRender.VIEWS, view) { view = it }
                Choices(uiL("Turn front", "Поворот"), listOf(0, 90, 180, 270), front) { front = it }
                error?.let { AtlasText(it, 4) }
            }
        },
        confirmButton = {
            AtlasBtn(if (busy) uiL("Rendering…", "Рендер…") else uiL("Render", "Рендер")) {
                if (!busy && model.isNotEmpty()) {
                    busy = true
                    error = null
                    scope.launch {
                        val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching {
                                val frames = PreRender.render(context.cacheDir, project, model, directions, size, view, front)
                                PreRender.intoAtlas(project, name.trim(), frames, size)
                            }
                        }
                        busy = false
                        result.onSuccess { onDone(it, name.trim() + "_00") }.onFailure { error = it.message ?: it.toString() }
                    }
                }
            }
        },
        dismissButton = { AtlasBtn(uiL("Close", "Закрыть")) { if (!busy) onDismiss() } }
    )
}

@Composable
private fun AtlasText(text: String, lines: Int = 1) =
    Text(text, color = A_TEXT, fontSize = 11.sp, lineHeight = 14.sp, maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
private fun AtlasBtn(text: String, selected: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    KitButton(text, modifier, selected, onClick = onClick)
}

@Composable
private fun AtlasField(value: String, width: Int, onChange: (String) -> Unit) {
    BasicTextField(
        value, onChange, singleLine = true, textStyle = TextStyle(color = A_TEXT, fontSize = 12.sp), cursorBrush = SolidColor(A_TEXT),
        modifier = Modifier.width(width.dp).background(Color(0xFF2A2A2A), RoundedCornerShape(3.dp)).padding(horizontal = 6.dp, vertical = 6.dp)
    )
}
