package com.expressive.keyboard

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

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = cs.surface) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, uiL("Close", "Закрыть")) }
                    Text(uiL("Textures", "Текстуры"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                }
                val scene: @Composable () -> Unit = {
                    Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF3A3D42)), contentAlignment = Alignment.Center) {
                        Image(view, null, Modifier.fillMaxSize(), contentScale = if (floorView) ContentScale.Crop else ContentScale.Fit, filterQuality = FilterQuality.Low)
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = floorView, onClick = { floorView = true }, label = { Text(uiL("Floor", "Пол")) })
                        FilterChip(selected = !floorView, onClick = { floorView = false }, label = { Text(uiL("Sphere", "Шар")) })
                        for (n in listOf(1, 3)) FilterChip(selected = tiles == n, onClick = { tiles = n }, label = { Text("$n×") })
                    }
                    Text(uiL("Approximate preview; repeat is for looking only. The Scene tab shows the real renderer.", "Примерный просмотр; повтор только для просмотра. Настоящий рендер во вкладке Scene."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    Text(uiL("Project pictures", "Картинки проекта"), style = MaterialTheme.typography.titleSmall)
                    // null = no picture, "+" = add from the phone
                    for (line in (listOf<String?>(null) + pictures.map { it.path } + "+").chunked(4)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (path in line) {
                                Column(Modifier.weight(1f).clickable(enabled = !busy) { if (path == "+") picker.launch(arrayOf("image/*")) else picked = path }, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(cs.surfaceVariant)
                                            .border(2.dp, if (path == picked) cs.primary else Color.Transparent, RoundedCornerShape(8.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val thumb = path?.let { thumbs[it] }
                                        if (thumb != null) Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        else if (path == "+") Icon(Icons.Rounded.Add, uiL("Add pictures", "Добавить картинки"))
                                    }
                                    Text(
                                        when (path) { null -> uiL("None", "Нет"); "+" -> uiL("Add", "Добавить"); else -> path.substringAfterLast('/') },
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                            repeat(4 - line.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                val inspector: @Composable () -> Unit = {
                    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.primary) }
                    Text(uiL("Material", "Материал"), style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(colorText, { colorText = it }, Modifier.fillMaxWidth(), singleLine = true, isError = TextureMaker.parseColor(colorText) == null, label = { Text(uiL("Colour #RRGGBB (it multiplies the picture)", "Цвет #RRGGBB (умножается на картинку)")) })
                    Text(uiL("Smoothness", "Гладкость") + "  (shininess ${SpherePreview.shininessOf(smooth).toInt()})", style = MaterialTheme.typography.titleSmall)
                    Slider(value = smooth, onValueChange = { smooth = it }, valueRange = 0f..1f)
                    OutlinedTextField(emissionText, { emissionText = it }, Modifier.fillMaxWidth(), singleLine = true, isError = TextureMaker.parseColor(emissionText) == null, label = { Text(uiL("Emission #RRGGBB (light the surface gives)", "Свечение #RRGGBB (свет поверхности)")) })

                    // ---------------- what the picture costs
                    val r = report
                    if (r != null) {
                        Text(uiL("The picture", "Картинка"), style = MaterialTheme.typography.titleSmall)
                        for (line in r.lines()) Text(line, style = MaterialTheme.typography.bodySmall, color = if (line.startsWith("Warning:")) cs.error else cs.onSurface)
                        val sides = listOf(1024, 512, 256, 128).filter { it < max(r.width, r.height) }
                        if (sides.isNotEmpty()) {
                            Text(uiL("Resize (saves a smaller copy beside it)", "Уменьшить (сохраняет копию рядом)"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (side in sides) FilledTonalButton(enabled = !busy, onClick = {
                                    val from = picked ?: return@FilledTonalButton
                                    val bytes = pickedBytes ?: return@FilledTonalButton
                                    if (r.width.toLong() * r.height > 16_000_000L) { message = uiL("This picture is too big to resize on the phone (over 16 million pixels).", "Картинка слишком большая для уменьшения на телефоне (больше 16 млн пикселей)."); return@FilledTonalButton }
                                    busy = true
                                    scope.launch {
                                        val made = withContext(Dispatchers.Default) {
                                            runCatching {
                                                val d = decodePixels(bytes, Int.MAX_VALUE) ?: error("the phone could not decode it")
                                                val to = TextureResize.fit(d.second, d.third, side)
                                                val px = TextureResize.resize(d.first, d.second, d.third, to[0], to[1])
                                                PngWriter.encode(to[0], to[1], px)
                                            }
                                        }
                                        busy = false
                                        made.onSuccess { png ->
                                            val taken = runCatching { PluginPackage.list(pkg) }.getOrDefault(emptyList()).map { it.path }.toSet()
                                            put(TextureMaker.resizedPath(from, side, taken), png, "resized $from to $side")
                                        }.onFailure { message = it.message ?: it.toString() }
                                    }
                                }) { Text("$side px") }
                            }
                        }
                    } else if (picked != null) {
                        Text(uiL("The size of this file could not be read here (only .png and .jpg are).", "Размер этого файла здесь не прочитать (читаются только .png и .jpg)."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }

                    // ---------------- pictures from the phone
                    Text(uiL("Add pictures from the phone", "Добавить картинки с телефона"), style = MaterialTheme.typography.titleSmall)
                    FilledTonalButton(enabled = !busy, onClick = { picker.launch(arrayOf("image/*")) }) {
                        Icon(Icons.Rounded.Image, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(uiL("Choose pictures", "Выбрать картинки"))
                    }
                    for (b in refused) Text(b, style = MaterialTheme.typography.bodySmall, color = cs.error)
                    for (s in staged) {
                        Text(s.path, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                        val rep = s.report
                        if (rep == null) Text(uiL("The size could not be read from the header.", "Размер не удалось прочитать из заголовка."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        else for (line in rep.lines().drop(1)) Text(line, style = MaterialTheme.typography.bodySmall, color = if (line.startsWith("Warning:")) cs.error else cs.onSurface)
                    }
                    if (staged.isNotEmpty()) {
                        Button(enabled = !busy, onClick = {
                            var cur = pkg
                            var added = 0
                            for (s in staged) {
                                runCatching { PluginPackage.putBytes(cur, s.path, s.bytes, replace = false) }
                                    .onSuccess { cur = it; added++; ScriptHost.log(pluginId, "texture: added ${s.path} (${ModelReport.sizeText(s.bytes.size)})") }
                                    .onFailure { message = it.message ?: it.toString() }
                            }
                            if (added > 0) {
                                onChange(cur)
                                message = uiL("Added $added pictures to textures/. Save the project to keep them.", "Добавлено картинок в textures/: $added. Сохраните проект, чтобы они остались.")
                            }
                            staged = emptyList()
                        }) { Text(uiL("Add ${staged.size} to the project", "Добавить в проект: ${staged.size}")) }
                    }

                    // ---------------- create
                    Text(uiL("Create", "Создать"), style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = maker == 1, onClick = { maker = if (maker == 1) 0 else 1 }, label = { Text(uiL("Flat colour", "Один цвет")) })
                        FilterChip(selected = maker == 2, onClick = { maker = if (maker == 2) 0 else 2 }, label = { Text(uiL("Gradient", "Градиент")) })
                        FilterChip(selected = maker == 3, onClick = { maker = if (maker == 3) 0 else 3 }, label = { Text(uiL("Paint", "Рисовать")) })
                    }
                    if (maker != 0) {
                        OutlinedTextField(makeName, { makeName = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(uiL("Name (for example brick)", "Имя (например brick)")) })
                    }
                    if (maker == 1 || maker == 2) {
                        Text(uiL("Size", "Размер"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (n in SIZES) FilterChip(selected = makeSize == n, onClick = { makeSize = n }, label = { Text("$n") })
                        }
                        OutlinedTextField(makeColor, { makeColor = it }, Modifier.fillMaxWidth(), singleLine = true, isError = TextureMaker.parseColor(makeColor) == null, label = { Text(if (maker == 1) uiL("Colour #RRGGBB", "Цвет #RRGGBB") else uiL("From #RRGGBB", "От #RRGGBB")) })
                        if (maker == 2) {
                            OutlinedTextField(makeColor2, { makeColor2 = it }, Modifier.fillMaxWidth(), singleLine = true, isError = TextureMaker.parseColor(makeColor2) == null, label = { Text(uiL("To #RRGGBB", "До #RRGGBB")) })
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = vertical, onClick = { vertical = true }, label = { Text(uiL("Top to bottom", "Сверху вниз")) })
                                FilterChip(selected = !vertical, onClick = { vertical = false }, label = { Text(uiL("Left to right", "Слева направо")) })
                            }
                        }
                        Button(onClick = {
                            val c1 = TextureMaker.parseColor(makeColor)
                            val c2 = if (maker == 2) TextureMaker.parseColor(makeColor2) else c1
                            if (c1 == null || c2 == null) { message = uiL("A colour must look like #RRGGBB.", "Цвет должен выглядеть как #RRGGBB."); return@Button }
                            val px = if (maker == 1) TextureMaker.flat(makeSize, makeSize, c1) else TextureMaker.gradient(makeSize, makeSize, c1, c2, vertical)
                            val taken = runCatching { PluginPackage.list(pkg) }.getOrDefault(emptyList()).map { it.path }.toSet()
                            val path = TextureMaker.freePath(makeName.ifBlank { if (maker == 1) "flat" else "gradient" }, taken)
                            put(path, PngWriter.encode(makeSize, makeSize, px), if (maker == 1) "made flat" else "made gradient")
                        }) { Text(uiL("Make picture", "Создать картинку")) }
                    }
                    if (maker == 3) {
                        Text(uiL("Size", "Размер"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (n in listOf(32, 64, 128)) FilterChip(selected = paintSize == n, onClick = { paintSize = n; last = null }, label = { Text("$n") })
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = tool == 0, onClick = { tool = 0 }, label = { Text(uiL("Brush", "Кисть")) })
                            FilterChip(selected = tool == 1, onClick = { tool = 1 }, label = { Text(uiL("Fill", "Заливка")) })
                            for (rad in listOf(0, 1, 3)) FilterChip(selected = brush == rad, onClick = { brush = rad }, label = { Text("${rad * 2 + 1} px") })
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            for (c in PAINT_COLOURS) Box(
                                Modifier.size(32.dp).clip(CircleShape).background(Color(c)).clickable { ink = c; inkText = TextureMaker.hex(c) }
                            )
                        }
                        OutlinedTextField(inkText, {
                            inkText = it
                            TextureMaker.parseColor(it)?.let { c -> ink = c }
                        }, Modifier.fillMaxWidth(), singleLine = true, isError = TextureMaker.parseColor(inkText) == null, label = { Text(uiL("Paint colour #RRGGBB", "Цвет кисти #RRGGBB")) })
                        val bmp = remember(rev, paintSize) { Bitmap.createBitmap(canvas.pixels, canvas.width, canvas.height, Bitmap.Config.ARGB_8888).asImageBitmap() }
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(1f).background(Color.Gray).onSizeChanged { boxSize = it }
                                .pointerInput(tool, brush, ink, paintSize) {
                                    detectDragGestures(
                                        onDragStart = { o ->
                                            if (tool == 0) {
                                                pushUndo()
                                                val c = cellOf(o)
                                                canvas.dot(c[0], c[1], brush, ink)
                                                last = c
                                                rev++
                                            }
                                        },
                                        onDrag = { change, _ ->
                                            if (tool == 0) {
                                                val c = cellOf(change.position)
                                                val l = last ?: c
                                                canvas.line(l[0], l[1], c[0], c[1], brush, ink)
                                                last = c
                                                rev++
                                            }
                                        },
                                        onDragEnd = { last = null },
                                        onDragCancel = { last = null }
                                    )
                                }
                                .pointerInput(tool, brush, ink, paintSize) {
                                    detectTapGestures(onTap = { o ->
                                        pushUndo()
                                        val c = cellOf(o)
                                        if (tool == 0) canvas.dot(c[0], c[1], brush, ink) else canvas.fill(c[0], c[1], ink)
                                        rev++
                                    })
                                }
                        ) { Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None) }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(enabled = undo.isNotEmpty(), onClick = {
                                if (undo.isNotEmpty()) {
                                    val back = undo.removeAt(undo.size - 1)
                                    back.copyInto(canvas.pixels)
                                    rev++
                                }
                            }) { Text(uiL("Undo", "Отменить")) }
                            OutlinedButton(onClick = { pushUndo(); canvas.pixels.fill(0xFFFFFFFF.toInt()); rev++ }) { Text(uiL("Clear", "Очистить")) }
                            FilterChip(selected = tilePreview, onClick = { tilePreview = !tilePreview }, label = { Text(uiL("Tile 2 x 2", "Плитка 2 x 2")) })
                        }
                        if (tilePreview) {
                            val tiled = remember(rev, paintSize) { canvas.tiled(2) }
                            val tb = remember(rev, paintSize) { Bitmap.createBitmap(tiled, canvas.width * 2, canvas.height * 2, Bitmap.Config.ARGB_8888).asImageBitmap() }
                            Text(uiL("How it looks repeated. A seam at the edges means it will show on a surface.", "Как она выглядит повторённой. Шов на краях будет виден на поверхности."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            Image(tb, null, Modifier.size(160.dp), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None)
                        }
                        Button(onClick = {
                            val taken = runCatching { PluginPackage.list(pkg) }.getOrDefault(emptyList()).map { it.path }.toSet()
                            val path = TextureMaker.freePath(makeName.ifBlank { "paint" }, taken)
                            put(path, PngWriter.encode(canvas.width, canvas.height, canvas.pixels), "painted")
                        }) { Text(uiL("Save picture", "Сохранить картинку")) }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    if (maxWidth > 560.dp) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1.2f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { scene() }
                            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { inspector() }
                        }
                    } else {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            scene()
                            inspector()
                        }
                    }
                }
            }
        }
    }
}
