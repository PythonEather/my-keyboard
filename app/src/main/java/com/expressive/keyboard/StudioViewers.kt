package com.expressive.keyboard

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** One model file: drag to turn, pinch to zoom, tap a clip to play it. */
@Composable
internal fun ModelViewDialog(path: String, pkg: String, onClose: () -> Unit) {
    val spec = remember(path) { singleModelScene(path) }
    val cache = remember(path) { spec?.let { s -> ScenePreview.ModelCache(s) { PluginPackage.bytes(pkg, it) } } }
    val state = remember(path) { spec?.initial?.copy() }
    val orbit = remember(path) { arrayOfNulls<ScenePreview.OrbitCamera>(1) }
    var tick by remember(path) { mutableIntStateOf(0) }
    var bitmap by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    var clips by remember(path) { mutableStateOf(emptyList<String>()) }
    var playing by remember(path) { mutableStateOf<String?>(null) }
    LaunchedEffect(path, tick) {
        if (cache == null || state == null) return@LaunchedEffect
        val r = withContext(Dispatchers.Default) {
            val o = orbit[0] ?: ScenePreview.frameAll(state, cache).also { orbit[0] = it }
            ScenePreview.render(state, cache, o.toCamera(), 360, 360, null)
        }
        bitmap = Bitmap.createBitmap(r.pixels, 360, 360, Bitmap.Config.ARGB_8888).asImageBitmap()
        clips = cache.clipsOf("m").keys.toList()
    }
    LaunchedEffect(path) {
        while (true) {
            delay(120)
            if (cache != null && state != null && cache.isAnimating(state, SceneClock.nowNs())) tick++
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(path.substringAfterLast('/'), maxLines = 1) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Color(0xFF20242B)).pointerInput(path) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val o = orbit[0] ?: return@detectTransformGestures
                        o.turn(pan.x * 0.4f, pan.y * 0.4f)
                        if (zoom != 1f) o.zoom(zoom)
                        tick++
                    }
                }) { bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) } }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (c in clips) FilterChip(selected = c == playing, label = { Text(c) }, onClick = {
                        playing = if (playing == c) null else c
                        state?.apply(mapOf("objects" to mapOf("model" to mapOf("anim" to playing))))
                        tick++
                    })
                }
                cache?.problemList()?.forEach { Text("⚠ $it", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(tr("Close")) } }
    )
}

/** A source too long for one text field: 300 lines at a time. Apply puts the part back into the whole source. */
@Composable
internal fun PartEditor(source: String, editable: Boolean, onApply: (String) -> Unit) {
    var index by remember { mutableIntStateOf(0) }
    val starts = remember(source) { SourceParts.starts(source) }
    val i = index.coerceIn(0, starts.lastIndex)
    val from = starts[i]
    val to = starts.getOrElse(i + 1) { source.length }
    val original = source.substring(from, to)
    // unapplied text is kept until another part is opened or the source changes
    var text by remember(source, i) { mutableStateOf(original) }
    val changed = text != original
    Column(Modifier.fillMaxSize().padding(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { index = i - 1 }, enabled = i > 0 && !changed) { Text("◀") }
            TextButton(onClick = { index = i + 1 }, enabled = i < starts.lastIndex && !changed) { Text("▶") }
            Text("${i + 1}/${starts.size} · " + tr("line {0}", i * SourceParts.LINES + 1), Modifier.weight(1f).padding(top = 12.dp))
            Button(onClick = { onApply(SourceParts.replace(source, from, to, text)) }, enabled = editable && changed) { Text(tr("Apply")) }
        }
        if (changed) TextButton(onClick = { text = original }) { Text(tr("Discard changes to this part")) }
        Slider(value = i.toFloat(), onValueChange = { if (!changed) index = it.toInt() }, valueRange = 0f..maxOf(1, starts.lastIndex).toFloat())
        OutlinedTextField(
            value = text, onValueChange = { text = it }, readOnly = !editable,
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp), modifier = Modifier.fillMaxWidth().weight(1f)
        )
    }
}
