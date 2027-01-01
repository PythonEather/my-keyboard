package com.expressive.keyboard

import androidx.compose.material.icons.rounded.*
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

/*
 * PocketLight, Texture import and create: the Textures dialog of the Studio Files tab.
 *
 *  - A preview sphere with the picture, a colour, smoothness and emission (SpherePreview, a drawing that follows the game's shader maths,
 *    not the real renderer).
 *  - The size, memory and warnings of a picture (TextureInspector), and Resize, which saves a smaller copy beside it.
 *  - Add pictures from the phone (they go into textures/ after the report is shown).
 *  - Create: a flat colour, a gradient, or a small paint tool (brush, fill, undo, tile preview). Each saves a PNG into textures/.
 *
 * Every change goes into the Studio's copy of the project through [onChange]; it is kept when the project is saved.
 * The rules are in TextureTools.kt, which has no Android classes. This file only draws and calls them.
 */

/** Decodes a picture to 0xAARRGGBB pixels, at most about [maxSide] on the longest side. Null when the phone cannot decode it. */
internal fun decodePixels(bytes: ByteArray, maxSide: Int): Triple<IntArray, Int, Int>? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
    val w = bmp.width
    val h = bmp.height
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    bmp.recycle()
    return Triple(px, w, h)
}

private class StagedPicture(val path: String, val bytes: ByteArray, val report: TextureReport?)

private val SIZES = listOf(64, 128, 256, 512)
private val PAINT_COLOURS = listOf(0xFF000000, 0xFFFFFFFF, 0xFFD32F2F, 0xFFF57C00, 0xFFFBC02D, 0xFF388E3C, 0xFF1976D2, 0xFF6D4C41).map { it.toInt() }

@Composable
internal fun TexturesDialog(pkg: String, pluginId: String, onChange: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }

    // ---- the pictures the project has
    val pictures = remember(pkg) { runCatching { PluginPackage.list(pkg) }.getOrDefault(emptyList()).filter { !it.big && TextureInspector.isPicture(it.path) } }
    var picked by remember { mutableStateOf(pictures.firstOrNull()?.path) }
    val thumbs by produceState<Map<String, ImageBitmap>>(emptyMap(), pkg) {
        value = withContext(Dispatchers.Default) {
            pictures.take(48).mapNotNull { e ->
                runCatching {
                    val d = PluginPackage.bytes(pkg, e.path)?.let { decodePixels(it, 96) } ?: return@runCatching null
                    e.path to Bitmap.createBitmap(d.first, d.second, d.third, Bitmap.Config.ARGB_8888).asImageBitmap()
                }.getOrNull()
            }.toMap()
        }
    }
    val pickedBytes = remember(pkg, picked) { picked?.let { runCatching { PluginPackage.bytes(pkg, it) }.getOrNull() } }
    val report = remember(pickedBytes) { pickedBytes?.let { b -> picked?.let { TextureInspector.inspect(it, b) } } }
    val tex by produceState<Triple<IntArray, Int, Int>?>(null, pickedBytes) {
        value = pickedBytes?.let { b -> withContext(Dispatchers.Default) { runCatching { decodePixels(b, 256) }.getOrNull() } }
    }

    // ---- the material of the preview
    var colorText by remember { mutableStateOf("#FFFFFF") }
    var emissionText by remember { mutableStateOf("#000000") }
    var smooth by remember { mutableStateOf(SpherePreview.smoothnessOf(SpherePreview.DEFAULT_SHININESS)) }
    var floorView by remember { mutableStateOf(true) }
    var tiles by remember { mutableIntStateOf(1) } // preview only
    val view = remember(tex, colorText, emissionText, smooth, floorView, tiles) {
        val t = tex
        val tint = TextureMaker.parseColor(colorText) ?: 0xFFFFFFFF.toInt()
        val glow = TextureMaker.parseColor(emissionText) ?: 0xFF000000.toInt()
        if (floorView) {
            Bitmap.createBitmap(FloorPreview.render(360, 220, t?.first, t?.second ?: 0, t?.third ?: 0, tint, glow, tiles), 360, 220, Bitmap.Config.ARGB_8888).asImageBitmap()
        } else {
            val px = SpherePreview.render(220, t?.first, t?.second ?: 0, t?.third ?: 0, tint, glow, SpherePreview.DEFAULT_SPECULAR, SpherePreview.shininessOf(smooth), tiles.toFloat())
            Bitmap.createBitmap(px, 220, 220, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }

    // ---- writing into the project
    fun put(path: String, data: ByteArray, what: String) {
        runCatching { PluginPackage.putBytes(pkg, path, data, replace = false) }
            .onSuccess {
                onChange(it)
                ScriptHost.log(pluginId, "texture: $what $path (${ModelReport.sizeText(data.size)})")
                message = uiL("Saved $path. Save the project to keep it.", "Сохранено: $path. Сохраните проект, чтобы оно осталось.")
            }
            .onFailure { message = it.message ?: it.toString() }
    }

    // ---- pictures from the phone
    var staged by remember { mutableStateOf<List<StagedPicture>>(emptyList()) }
    var refused by remember { mutableStateOf<List<String>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val taken = HashSet(runCatching { PluginPackage.list(pkg) }.getOrDefault(emptyList()).map { it.path })
            val okList = ArrayList<StagedPicture>()
            val bad = ArrayList<String>()
            withContext(Dispatchers.IO) {
                for (u in uris.take(12)) {
                    val f = readPicked(context, u)
                    val ext = f.name.substringAfterLast('.', "").lowercase()
                    val b = f.bytes
                    when {
                        ext !in TextureInspector.EXTENSIONS -> bad += "${f.name}: " + "not a .png, .jpg, .jpeg or .webp picture"
                        b == null -> bad += "${f.name}: could not be read, or it is more than ${PluginPackage.IMPORT_LIMIT / 1048576} MB"
                        b.isEmpty() -> bad += "${f.name}: the file is empty"
                        else -> {
                            val path = TextureMaker.importPath(f.name, taken)
                            taken += path
                            okList += StagedPicture(path, b, TextureInspector.inspect(path, b))
                        }
                    }
                }
            }
            staged = okList
            refused = bad
            busy = false
        }
    }

    // ---- create
    var maker by remember { mutableIntStateOf(0) } // 0 nothing, 1 flat, 2 gradient, 3 paint
    var makeName by remember { mutableStateOf("") }
    var makeSize by remember { mutableIntStateOf(256) }
    var makeColor by remember { mutableStateOf("#8B4A2B") }
    var makeColor2 by remember { mutableStateOf("#F2D9B0") }
    var vertical by remember { mutableStateOf(true) }
    var seed by remember { mutableIntStateOf(1) }

    // ---- paint
    var paintSize by remember { mutableIntStateOf(64) }
    val canvas = remember(paintSize) { PaintCanvas(paintSize, paintSize) }
    var rev by remember { mutableIntStateOf(0) }
    var tool by remember { mutableIntStateOf(0) } // 0 brush, 1 fill
    var brush by remember { mutableIntStateOf(1) } // radius
    var ink by remember { mutableIntStateOf(0xFF000000.toInt()) }
    var inkText by remember { mutableStateOf("#000000") }
    var tilePreview by remember { mutableStateOf(false) }
    var boxSize by remember { mutableStateOf(IntSize(1, 1)) }
    var last by remember { mutableStateOf<IntArray?>(null) }
    val undo = remember(paintSize) { ArrayList<IntArray>() }
    fun pushUndo() { undo.add(canvas.pixels.copyOf()); if (undo.size > 12) undo.removeAt(0) }
    fun cellOf(o: Offset): IntArray = intArrayOf(
        (o.x / max(boxSize.width, 1) * canvas.width).toInt().coerceIn(0, canvas.width - 1),
        (o.y / max(boxSize.height, 1) * canvas.height).toInt().coerceIn(0, canvas.height - 1)
    )

    // ---------------- Unity-style layout: fixed panels, the page itself never scrolls
    var tab by remember { mutableIntStateOf(0) } // bottom panel: 0 project, 1 create
    fun names() = runCatching { PluginPackage.list(pkg) }.getOrDefault(emptyList()).map { it.path }.toSet()

    fun resize(side: Int) {
        val from = picked ?: return
        val bytes = pickedBytes ?: return
        val r = report ?: return
        if (r.width.toLong() * r.height > 16_000_000L) { message = uiL("Too big to resize on the phone.", "Слишком большая для уменьшения на телефоне."); return }
        busy = true
        scope.launch {
            val made = withContext(Dispatchers.Default) {
                runCatching {
                    val d = decodePixels(bytes, Int.MAX_VALUE) ?: error("the phone could not decode it")
                    val to = TextureResize.fit(d.second, d.third, side)
                    PngWriter.encode(to[0], to[1], TextureResize.resize(d.first, d.second, d.third, to[0], to[1]))
                }
            }
            busy = false
            made.onSuccess { put(TextureMaker.resizedPath(from, side, names()), it, "resized $from to $side") }
                .onFailure { message = it.message ?: it.toString() }
        }
    }

    fun addStaged() {
        val have = PluginPackage.list(pkg).map { it.path }.toMutableSet()
        val puts = ArrayList<Pair<String, ByteArray>>()
        for (s in staged) {
            if (!have.add(s.path)) message = "\"${s.path}\" already exists"
            else if (s.bytes.size > PluginPackage.IMPORT_LIMIT) message = "\"${s.path}\" is too big"
            else puts.add(s.path to s.bytes)
        }
        if (puts.isNotEmpty()) {
            runCatching { PluginPackage.putAll(pkg, puts) }
                .onSuccess { next ->
                    onChange(next)
                    puts.forEach { ScriptHost.log(pluginId, "texture: added ${it.first} (${ModelReport.sizeText(it.second.size)})") }
                    message = uiL("Added ${puts.size}. Save the project to keep them.", "Добавлено: ${puts.size}. Сохраните проект.")
                }
                .onFailure { message = it.message ?: it.toString() }
        }
        staged = emptyList()
    }

    fun generate(gradient: Boolean) {
        val c1 = TextureMaker.parseColor(makeColor)
        val c2 = if (gradient) TextureMaker.parseColor(makeColor2) else c1
        if (c1 == null || c2 == null) { message = uiL("A colour must look like #RRGGBB.", "Цвет должен выглядеть как #RRGGBB."); return }
        val px = if (gradient) TextureMaker.gradient(makeSize, makeSize, c1, c2, vertical) else TextureMaker.flat(makeSize, makeSize, c1)
        val path = TextureMaker.freePath(makeName.ifBlank { if (gradient) "gradient" else "flat" }, names())
        put(path, PngWriter.encode(makeSize, makeSize, px), if (gradient) "made gradient" else "made flat")
    }

    fun generatePreset(preset: String) {
        if (busy) return
        busy = true
        val side = TextureGen.roundPow2(makeSize)
        val wanted = makeName.ifBlank { preset }
        val usedSeed = seed
        scope.launch {
            val made = runCatching {
                withContext(Dispatchers.Default) {
                    val p = TexParams(preset, side, side, usedSeed, TextureGen.defaultPalette(preset), TextureGen.defaultScale(preset), 1, 1)
                    PngWriter.encode(side, side, TextureGen.generate(p).albedo)
                }
            }
            made.onSuccess { put(TextureMaker.freePath(wanted, names()), it, "generated $preset") }
                .onFailure { message = it.message ?: it.toString() }
            busy = false
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        StudioToolsFrame {
        if (newPagesOn(context)) {
            var step by remember { mutableIntStateOf(0) }
            Column(Modifier.fillMaxSize().background(NextBack).systemBarsPadding().imePadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassTop("Textures", onClose)
                val tabs: @Composable () -> Unit = { Acts {
                    Act(Icons.Rounded.Image, "Pictures", main = step == 0) { step = 0 }
                    Act(Icons.Rounded.Palette, "New colour", main = step == 1) { step = 1 }
                    Act(Icons.Rounded.Brush, "Paint", main = step == 2) { step = 2 }
                } }
                if (step == 2) {
                    val bmp = remember(rev, paintSize) { Bitmap.createBitmap(canvas.pixels, canvas.width, canvas.height, Bitmap.Config.ARGB_8888).asImageBitmap() }
                    Box(
                        Modifier.height(170.dp).aspectRatio(1f, true).align(Alignment.CenterHorizontally).background(Color.Gray).onSizeChanged { boxSize = it }
                            .pointerInput(tool, brush, ink, paintSize) {
                                detectDragGestures(
                                    onDragStart = { o -> if (tool == 0) { pushUndo(); val c = cellOf(o); canvas.dot(c[0], c[1], brush, ink); last = c; rev++ } },
                                    onDrag = { ch, _ -> if (tool == 0) { val c = cellOf(ch.position); val l = last ?: c; canvas.line(l[0], l[1], c[0], c[1], brush, ink); last = c; rev++ } },
                                    onDragEnd = { last = null },
                                    onDragCancel = { last = null }
                                )
                            }
                            .pointerInput(tool, brush, ink, paintSize) {
                                detectTapGestures(onTap = { o -> pushUndo(); val c = cellOf(o); if (tool == 0) canvas.dot(c[0], c[1], brush, ink) else canvas.fill(c[0], c[1], ink); rev++ })
                            }
                    ) { Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None) }
                } else {
                    Image(view, null, Modifier.fillMaxWidth().height(110.dp), contentScale = ContentScale.Fit)
                }
                message?.let { Text(it, color = Color(0xFFBDBDBD), fontSize = 13.sp) }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (step == 0) {
                        Act(Icons.Rounded.AddPhotoAlternate, "Add from phone", main = true, enabled = !busy) { picker.launch(arrayOf("image/*")) }
                        if (staged.isNotEmpty()) Act(Icons.Rounded.Check, "Put ${staged.size} in project", main = true) { addStaged() }
                        for (bad in refused) Text(bad, color = Color(0xFFFF7A7A), fontSize = 13.sp)
                        for (row in pictures.chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (e in row) Column(Modifier.width(100.dp).clickable { picked = e.path }) {
                                Box(Modifier.size(100.dp).background(NextCard).border(3.dp, if (picked == e.path) KitAccent else NextCard)) {
                                    thumbs[e.path]?.let { Image(it, null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Crop) }
                                }
                                Text(e.path.substringAfterLast('/'), color = Color.White, fontSize = 11.sp, maxLines = 1)
                            }
                        }
                        NextSlider("Shine", smooth, 0f..1f) { smooth = it }
                        report?.let { r ->
                            for (t in r.lines()) Text(t, color = Color(0xFFBDBDBD), fontSize = 12.sp)
                            Acts { for (side in listOf(1024, 512, 256, 128).filter { it < max(r.width, r.height) }) Act(Icons.Rounded.PhotoSizeSelectSmall, "Copy at $side", enabled = !busy) { resize(side) } }
                        }
                    } else if (step == 1) {
                        Box1(makeName, "Name", Modifier.fillMaxWidth()) { makeName = it }
                        Acts { for (n in SIZES) Act(Icons.Rounded.GridOn, "$n", main = makeSize == n) { makeSize = n } }
                        Box1(makeColor, "#RRGGBB", Modifier.fillMaxWidth()) { makeColor = it }
                        Act(Icons.Rounded.FormatColorFill, "Make one colour", main = true) { generate(false) }
                        Box1(makeColor2, "Second colour #RRGGBB", Modifier.fillMaxWidth()) { makeColor2 = it }
                        Acts {
                            Act(Icons.Rounded.SwapVert, if (vertical) "Top to bottom" else "Left to right") { vertical = !vertical }
                            Act(Icons.Rounded.Gradient, "Make gradient", main = true) { generate(true) }
                        }
                    } else {
                        Acts { for (c in PAINT_COLOURS) Box(Modifier.size(42.dp).background(Color(c)).border(3.dp, if (ink == c) KitAccent else NextCard).clickable { ink = c }) }
                        Acts {
                            Act(Icons.Rounded.Brush, "Brush", main = tool == 0) { tool = 0 }
                            Act(Icons.Rounded.FormatColorFill, "Fill", main = tool == 1) { tool = 1 }
                            for (rad in listOf(0, 1, 3)) Act(Icons.Rounded.Circle, "${rad * 2 + 1}px", main = brush == rad) { brush = rad }
                        }
                        Acts {
                            Act(Icons.Rounded.Undo, "Undo", enabled = rev >= 0 && undo.isNotEmpty()) { if (undo.isNotEmpty()) { undo.removeAt(undo.size - 1).copyInto(canvas.pixels); rev++ } }
                            Act(Icons.Rounded.Delete, "Clear") { pushUndo(); canvas.pixels.fill(0xFFFFFFFF.toInt()); rev++ }
                            Act(Icons.Rounded.Save, "Save", main = true) { put(TextureMaker.freePath(makeName.ifBlank { "paint" }, names()), PngWriter.encode(canvas.width, canvas.height, canvas.pixels), "painted") }
                        }
                        Box1(makeName, "Name", Modifier.fillMaxWidth()) { makeName = it }
                    }
                }
                tabs()
            }
            return@StudioToolsFrame
        }
        Column(Modifier.fillMaxSize().background(U_BACK).systemBarsPadding().imePadding(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth().height(38.dp).background(U_PANEL).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) { Icon(Icons.Rounded.Close, uiL("Close", "Закрыть"), tint = U_TEXT) }
                UText(uiL("Textures", "Текстуры"))
                Spacer(Modifier.width(12.dp))
                UBtn(uiL("Floor", "Пол"), maker != 3 && floorView) { maker = 0; floorView = true }
                UBtn(uiL("Sphere", "Шар"), maker != 3 && !floorView) { maker = 0; floorView = false }
                UBtn(uiL("Paint", "Рисовать"), maker == 3) { maker = 3 }
                Spacer(Modifier.width(12.dp))
                for (n in listOf(1, 3)) UBtn("$n×", tiles == n) { tiles = n }
            }

            val center: @Composable (Modifier) -> Unit = { m ->
                if (maker != 3) {
                    Box(m.background(Color(0xFF46494F)), contentAlignment = Alignment.BottomStart) {
                        Image(view, null, Modifier.fillMaxSize(), contentScale = if (floorView) ContentScale.Crop else ContentScale.Fit, filterQuality = FilterQuality.Low)
                        Box(Modifier.padding(4.dp).background(Color(0x99000000)).padding(horizontal = 4.dp)) { UText(uiL("approximate preview", "примерный вид")) }
                    }
                } else {
                    Row(m.background(U_PANEL).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val bmp = remember(rev, paintSize, tilePreview) {
                            val k = if (tilePreview) 2 else 1
                            val px = if (tilePreview) canvas.tiled(2) else canvas.pixels
                            Bitmap.createBitmap(px, canvas.width * k, canvas.height * k, Bitmap.Config.ARGB_8888).asImageBitmap()
                        }
                        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                            Box(
                                Modifier.aspectRatio(1f).background(Color.Gray).onSizeChanged { boxSize = it }
                                    .pointerInput(tool, brush, ink, paintSize, tilePreview) {
                                        if (tilePreview) return@pointerInput
                                        detectDragGestures(
                                            onDragStart = { o -> if (tool == 0) { pushUndo(); val c = cellOf(o); canvas.dot(c[0], c[1], brush, ink); last = c; rev++ } },
                                            onDrag = { change, _ -> if (tool == 0) { val c = cellOf(change.position); val l = last ?: c; canvas.line(l[0], l[1], c[0], c[1], brush, ink); last = c; rev++ } },
                                            onDragEnd = { last = null },
                                            onDragCancel = { last = null }
                                        )
                                    }
                                    .pointerInput(tool, brush, ink, paintSize, tilePreview) {
                                        if (tilePreview) return@pointerInput
                                        detectTapGestures(onTap = { o -> pushUndo(); val c = cellOf(o); if (tool == 0) canvas.dot(c[0], c[1], brush, ink) else canvas.fill(c[0], c[1], ink); rev++ })
                                    }
                            ) { Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None) }
                        }
                        Column(Modifier.width(150.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { UBtn(uiL("Brush", "Кисть"), tool == 0) { tool = 0 }; UBtn(uiL("Fill", "Заливка"), tool == 1) { tool = 1 } }
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { for (rad in listOf(0, 1, 3)) UBtn("${rad * 2 + 1}px", brush == rad) { brush = rad } }
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { for (n in listOf(32, 64, 128)) UBtn("$n", paintSize == n) { paintSize = n; last = null } }
                            for (four in PAINT_COLOURS.chunked(4)) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (c in four) Box(Modifier.size(28.dp).background(Color(c)).border(1.dp, if (ink == c) Color.White else U_BACK).clickable { ink = c; inkText = TextureMaker.hex(c) })
                            }
                            UHex(inkText) { inkText = it; TextureMaker.parseColor(it)?.let { c -> ink = c } }
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                UBtn(uiL("Undo", "Отмена"), false, undo.isNotEmpty()) { if (undo.isNotEmpty()) { undo.removeAt(undo.size - 1).copyInto(canvas.pixels); rev++ } }
                                UBtn(uiL("Clear", "Очистить"), false) { pushUndo(); canvas.pixels.fill(0xFFFFFFFF.toInt()); rev++ }
                            }
                            UBtn(uiL("Tile 2×2", "Плитка 2×2"), tilePreview) { tilePreview = !tilePreview }
                            UBtn(uiL("Save picture", "Сохранить"), false) { put(TextureMaker.freePath(makeName.ifBlank { "paint" }, names()), PngWriter.encode(canvas.width, canvas.height, canvas.pixels), "painted") }
                        }
                    }
                }
            }

            val project: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth().height(116.dp).background(U_PANEL)) {
                    Row(Modifier.fillMaxWidth().padding(3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        UBtn(uiL("Project", "Проект"), tab == 0) { tab = 0 }
                        UBtn(uiL("Create", "Создать"), tab == 1) { tab = 1 }
                        if (staged.isNotEmpty()) UBtn(uiL("Add ${staged.size} to project", "Добавить: ${staged.size}"), true, !busy) { addStaged() }
                    }
                    Row(Modifier.fillMaxWidth().weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (tab == 0) {
                            for (path in listOf<String?>(null) + pictures.map { it.path } + "+") {
                                Column(Modifier.width(60.dp).clickable(enabled = !busy) { if (path == "+") picker.launch(arrayOf("image/*")) else picked = path }, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(Modifier.size(54.dp).background(Color(0xFF2B2B2B)).border(2.dp, if (path == picked) U_PICK else Color.Transparent), contentAlignment = Alignment.Center) {
                                        val thumb = path?.let { thumbs[it] }
                                        if (thumb != null) Image(thumb, null, Modifier.fillMaxSize().padding(2.dp), contentScale = ContentScale.Crop)
                                        else if (path == "+") Icon(Icons.Rounded.Add, uiL("Add pictures", "Добавить картинки"), tint = U_TEXT)
                                    }
                                    UText(when (path) { null -> uiL("None", "Нет"); "+" -> uiL("Add", "Добавить"); else -> path.substringAfterLast('/') })
                                }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    UText(uiL("Name", "Имя")); UField(makeName, 110) { makeName = it }
                                    for (n in SIZES) UBtn("$n", makeSize == n) { makeSize = n }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    UHex(makeColor) { makeColor = it }
                                    UBtn(uiL("Flat colour", "Один цвет"), false) { generate(false) }
                                    UHex(makeColor2) { makeColor2 = it }
                                    UBtn(if (vertical) "Down" else "Right", false) { vertical = !vertical }
                                    UBtn(uiL("Gradient", "Градиент"), false) { generate(true) }
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    UText(uiL("Generate", "Создать"))
                                    UBtn(uiL("Variant $seed", "Вариант $seed"), false) { seed++ }
                                    for (preset in TextureGen.PRESETS) UBtn(preset.replace('_', ' '), false, !busy) { generatePreset(preset) }
                                }
                            }
                        }
                    }
                }
            }

            val inspector: @Composable (Modifier) -> Unit = { m ->
                Column(m.background(U_PANEL).verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    UText(uiL("Inspector", "Инспектор"))
                    UText(picked?.substringAfterLast('/') ?: uiL("no picture", "без картинки"))
                    URow(uiL("Albedo", "Альбедо")) { UHex(colorText) { colorText = it } }
                    URow(uiL("Emission", "Свечение")) { UHex(emissionText) { emissionText = it } }
                    URow(uiL("Smoothness", "Гладкость")) { Slider(value = smooth, onValueChange = { smooth = it }, valueRange = 0f..1f, modifier = Modifier.weight(1f).height(24.dp)) }
                    report?.let { r ->
                        for (line in r.lines()) UText(line, if (line.startsWith("Warning:")) Color(0xFFFF8A80) else U_DIM, 4)
                        val sides = listOf(1024, 512, 256, 128).filter { it < max(r.width, r.height) }
                        if (sides.isNotEmpty()) {
                            UText(uiL("Resize copy", "Копия меньше"))
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { for (side in sides) UBtn("$side", false, !busy) { resize(side) } }
                        }
                    }
                    for (b in refused) UText(b, Color(0xFFFF8A80), 3)
                    for (s in staged) UText(s.path + (s.report?.lines()?.drop(1)?.filter { it.startsWith("Warning:") }?.joinToString(" ", " ") ?: ""), U_DIM, 3)
                }
            }

            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                if (maxWidth > 560.dp) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            center(Modifier.fillMaxWidth().weight(1f))
                            project()
                        }
                        inspector(Modifier.width(230.dp).fillMaxHeight())
                    }
                } else {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        center(Modifier.fillMaxWidth().weight(1f))
                        project()
                        inspector(Modifier.fillMaxWidth().weight(1f))
                    }
                }
            }
            message?.let { Box(Modifier.fillMaxWidth().background(U_PANEL).padding(horizontal = 6.dp)) { UText(it, U_TEXT, 2) } }
        }
        }
    }
}

private val U_BACK = Color(0xFF1E1E1E)
private val U_PANEL = Color(0xFF383838)
private val U_PICK = Color(0xFF0074BD)
private val U_TEXT = Color(0xFFD8D8D8)
private val U_DIM = Color(0xFFA8A8A8)

@Composable
private fun UText(text: String, color: Color = U_TEXT, lines: Int = 1) =
    Text(text, color = color, fontSize = 11.sp, lineHeight = 14.sp, maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
private fun UBtn(text: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    KitButton(text, selected = selected, enabled = enabled, onClick = onClick)
}

@Composable
private fun UField(value: String, width: Int, onChange: (String) -> Unit) {
    BasicTextField(
        value, onChange, singleLine = true, textStyle = TextStyle(color = U_TEXT, fontSize = 12.sp), cursorBrush = SolidColor(U_TEXT),
        modifier = Modifier.width(width.dp).background(Color(0xFF2A2A2A), RoundedCornerShape(3.dp)).padding(horizontal = 6.dp, vertical = 6.dp)
    )
}

/** A colour swatch with its #RRGGBB beside it. */
@Composable
private fun UHex(value: String, onChange: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        val c = TextureMaker.parseColor(value)
        Box(Modifier.size(22.dp).background(if (c != null) Color(c) else Color.Transparent).border(1.dp, if (c != null) U_DIM else Color.Red))
        UField(value, 76, onChange)
    }
}

@Composable
private fun URow(label: String, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(78.dp)) { UText(label) }
        content()
    }
}
