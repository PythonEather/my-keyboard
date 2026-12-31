package com.expressive.keyboard

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

private val OpenBack = Color(0xFF1E1E1E)
private val OpenBar = Color(0xFF2B2B2B)
private val OpenInk = Color(0xFFE6E6E6)
private val OpenDim = Color(0xFF9A9A9A)
private val OpenCode = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp, color = OpenInk)

/** The files opened from the Project panel: a row of tabs, and under it the right viewer for the picked file. */
@Composable
internal fun StudioOpenPage(
    pkg: String, editable: Boolean, paths: List<String>, active: String?,
    onPick: (String) -> Unit, onCloseFile: (String) -> Unit, onChange: (String) -> Unit,
    mainEditor: @Composable () -> Unit
) {
    val main = remember(pkg) { runCatching { PluginPackage.mainPath(pkg) }.getOrNull() }
    Column(Modifier.fillMaxSize().background(OpenBack)) {
        Row(Modifier.fillMaxWidth().background(OpenBar).horizontalScroll(rememberScrollState())) {
            for (p in paths) {
                Row(
                    Modifier.height(34.dp).background(if (p == active) OpenBack else OpenBar).clickable { onPick(p) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(StudioFileKind.label(p), Modifier.padding(start = 10.dp), color = if (p == active) Color.White else OpenDim, fontSize = 12.sp, maxLines = 1)
                    Box(Modifier.size(34.dp).clickable { onCloseFile(p) }, contentAlignment = Alignment.Center) {
                        Text("×", color = OpenDim, fontSize = 17.sp)
                    }
                }
            }
        }
        val path = active
        if (path != null) Box(Modifier.weight(1f).fillMaxWidth()) {
            key(path) {
                when {
                    path == main -> mainEditor()
                    StudioFileKind.of(path) == StudioFileKind.MODEL -> ModelViewer(path, pkg, Modifier.fillMaxSize())
                    StudioFileKind.of(path) == StudioFileKind.PICTURE -> OpenPicture(pkg, path)
                    else -> OpenText(pkg, path, editable, onChange)
                }
            }
        }
    }
}

/** A text file. What is typed is kept in the open project after a short pause, and when the tab is left. */
@Composable
private fun OpenText(pkg: String, path: String, editable: Boolean, onChange: (String) -> Unit) {
    val latestPkg by rememberUpdatedState(pkg)
    val latestChange by rememberUpdatedState(onChange)
    var text by remember { mutableStateOf(TextFieldValue("")) }
    var kept by remember { mutableStateOf<String?>(null) }
    var stored by remember { mutableStateOf<String?>(null) }
    var missing by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    // loads the file, and loads it again when something else changed it
    LaunchedEffect(pkg) {
        val now = runCatching { PluginPackage.read(pkg, path) }.getOrNull()
        missing = now == null
        if (now != null && now != stored) {
            stored = now
            kept = now
            text = TextFieldValue(now)
        }
    }
    fun keep() {
        val t = text.text
        if (!editable || kept == null || t == kept) return
        runCatching { PluginPackage.write(latestPkg, path, t) }
            .onSuccess {
                kept = t
                stored = PluginPackage.read(it, path)
                problem = null
                latestChange(it)
            }
            .onFailure { problem = it.message }
    }
    LaunchedEffect(text.text) { delay(700); keep() }
    DisposableEffect(Unit) { onDispose { keep() } }

    if (missing) {
        OpenNote(tr("This file cannot be shown here (a sound, too big, or removed)."))
        return
    }
    Column(Modifier.fillMaxSize()) {
        problem?.let { Text(it, Modifier.padding(8.dp), color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
        if (text.text.length > 60_000) {
            PartEditor(text.text, editable) { text = TextFieldValue(it) }
        } else {
            val numbers = remember(text.text) { (1..text.text.count { it == '\n' } + 1).joinToString("\n") }
            Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp)) {
                Text(numbers, Modifier.padding(end = 10.dp), style = OpenCode.copy(color = OpenDim))
                Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                    BasicTextField(
                        text, { text = it }, Modifier.defaultMinSize(minWidth = 320.dp, minHeight = 240.dp),
                        readOnly = !editable, textStyle = OpenCode, cursorBrush = SolidColor(Color(0xFF00A2FF))
                    )
                }
            }
        }
    }
}

@Composable
private fun OpenNote(text: String) {
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) { Text(text, color = OpenDim, fontSize = 13.sp) }
}

private class Picture(val image: ImageBitmap, val width: Int, val height: Int, val bytes: Int)

/** A picture: pinch to zoom, drag to move, and switches for actual size, tiling and the alpha channel. */
@Composable
private fun OpenPicture(pkg: String, path: String) {
    var picture by remember { mutableStateOf<Picture?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(pkg) {
        val made = withContext(Dispatchers.Default) {
            runCatching {
                val data = PluginPackage.bytes(pkg, path) ?: return@runCatching null
                val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(data, 0, data.size, size)
                var sample = 1
                while (size.outWidth / sample > 2048 || size.outHeight / sample > 2048) sample *= 2
                val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?: return@runCatching null
                Picture(bitmap.asImageBitmap(), size.outWidth, size.outHeight, data.size)
            }.getOrNull()
        }
        picture = made
        failed = made == null
    }
    val p = picture
    if (p == null) {
        OpenNote(if (failed) tr("This picture cannot be shown here.") else "…")
        return
    }
    var view by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(0f) } // 0: fit to the view
    var move by remember { mutableStateOf(Offset.Zero) }
    var tile by remember { mutableStateOf(false) }
    var alpha by remember { mutableStateOf(false) }
    val fit = if (view.width == 0) 1f else min(view.width.toFloat() / p.image.width, view.height.toFloat() / p.image.height) * 0.92f
    val scale = if (zoom > 0f) zoom else if (tile) fit / 3f else fit
    Column(Modifier.fillMaxSize()) {
        Text("${p.width} × ${p.height} · ${p.bytes / 1024 + 1} KB", Modifier.padding(8.dp), color = OpenDim, fontSize = 12.sp)
        Canvas(
            Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged { view = it }.pointerInput(p) {
                detectTransformGestures { centroid, pan, pinch, _ ->
                    val base = if (zoom > 0f) zoom else {
                        val f = min(size.width.toFloat() / p.image.width, size.height.toFloat() / p.image.height) * 0.92f
                        if (tile) f / 3f else f
                    }
                    val next = (base * pinch).coerceIn(0.05f, 64f)
                    val from = centroid - Offset(size.width / 2f, size.height / 2f)
                    move = from + (move - from) * (next / base) + pan
                    zoom = next
                }
            }
        ) {
            val cell = 12.dp.toPx()
            var y = 0
            while (y * cell < size.height) {
                var x = 0
                while (x * cell < size.width) {
                    drawRect(if ((x + y) % 2 == 0) Color(0xFF3A3D45) else Color(0xFF2B2E35), Offset(x * cell, y * cell), Size(cell, cell))
                    x++
                }
                y++
            }
            val w = (p.image.width * scale).roundToInt().coerceAtLeast(1)
            val h = (p.image.height * scale).roundToInt().coerceAtLeast(1)
            val left = (size.width / 2f + move.x - w / 2f).roundToInt()
            val top = (size.height / 2f + move.y - h / 2f).roundToInt()
            val filter = if (alpha) ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
                0f, 0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f, 0f,
                0f, 0f, 0f, 0f, 255f
            ))) else null
            val around = if (tile) -1..1 else 0..0
            for (i in around) for (j in around) drawImage(
                p.image, dstOffset = IntOffset(left + i * w, top + j * h), dstSize = IntSize(w, h),
                colorFilter = filter, filterQuality = if (scale >= 2f) FilterQuality.None else FilterQuality.Low
            )
        }
        Row(Modifier.padding(6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ViewerChip("Fit", zoom == 0f) { zoom = 0f; move = Offset.Zero }
            // one picture pixel on one screen pixel (of the decoded picture, for one wider than 2048)
            ViewerChip("1:1", zoom == 1f) { zoom = 1f; move = Offset.Zero }
            ViewerChip("Tile 3×3", tile) { tile = !tile; zoom = 0f; move = Offset.Zero }
            ViewerChip("Alpha", alpha) { alpha = !alpha }
        }
    }
}
