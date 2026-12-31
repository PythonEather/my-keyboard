package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.view.TextureView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One model file on the GPU: drag to turn, pinch to zoom, tap a clip to play it. */
@Composable
internal fun ModelViewer(path: String, pkg: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val spec = remember(path, pkg) { singleModelScene(path) }
    if (spec == null) {
        Text(tr("This model cannot be shown."), modifier.padding(12.dp), color = MaterialTheme.colorScheme.error)
        return
    }
    val state = remember(spec) { spec.initial.copy().also {
        it.ambient = MeshLit.ambient()
        it.lights = MeshLit.lights(MeshLit.SUN)
    } }
    var problem by remember(spec) { mutableStateOf<String?>(null) }
    var orbit by remember(path) { mutableStateOf<ScenePreview.OrbitCamera?>(null) }
    var clips by remember(spec) { mutableStateOf(emptyList<String>()) }
    var playing by remember(spec) { mutableStateOf<String?>(null) }
    val host = remember(spec) { ModelGlHost(spec, { PluginPackage.bytes(pkg, it) }, context.cacheDir) { problem = it } }
    DisposableEffect(host) { onDispose { host.release() } }
    LaunchedEffect(spec) {
        // the size and the clip names are read once, off the main thread; drawing is all on the GPU
        val (cam, names, bad) = withContext(Dispatchers.Default) {
            val cache = ScenePreview.ModelCache(spec) { PluginPackage.bytes(pkg, it) }
            val c = ScenePreview.frameAll(state, cache)
            Triple(c, cache.clipsOf("m").keys.toList(), cache.problemList().firstOrNull())
        }
        if (orbit == null) orbit = cam
        clips = names
        if (bad != null) problem = bad
    }
    LaunchedEffect(host, orbit, playing) { orbit?.let { host.submit(state.copy(), it.copy()) } }
    Column(modifier) {
        key(host) {
            AndroidView(
                factory = { TextureView(it).also { v -> v.surfaceTextureListener = host } },
                modifier = Modifier.fillMaxWidth().weight(1f).pointerInput(path) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val o = orbit ?: return@detectTransformGestures
                        val n = o.copy()
                        n.turn(pan.x * 0.4f, pan.y * 0.4f)
                        if (zoom != 1f) n.zoom(zoom)
                        orbit = n
                    }
                }
            )
        }
        problem?.let { Text(it, Modifier.padding(6.dp), color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
        if (clips.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in clips) ViewerChip(c, c == playing) {
                playing = if (playing == c) null else c
                state.apply(mapOf("objects" to mapOf("model" to mapOf("anim" to playing))))
            }
        }
    }
}

/** A small flat button of the viewers. */
@Composable
internal fun ViewerChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(4.dp)).background(if (selected) Color(0xFF1F6FEB) else Color(0xFF3A3D45))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        color = Color.White, fontSize = 12.sp, maxLines = 1
    )
}

@Composable
internal fun ModelViewDialog(path: String, pkg: String, onClose: () -> Unit) {
    KitDialog(
        onDismissRequest = onClose,
        title = { Text(path.substringAfterLast('/'), maxLines = 1) },
        text = { ModelViewer(path, pkg, Modifier.fillMaxWidth().aspectRatio(1f)) },
        confirmButton = { KitSoftBtn(onClick = onClose) { Text(tr("Close")) } }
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
            KitSoftBtn(onClick = { index = i - 1 }, enabled = i > 0 && !changed) { Text("Prev") }
            KitSoftBtn(onClick = { index = i + 1 }, enabled = i < starts.lastIndex && !changed) { Text("Next") }
            Text("${i + 1}/${starts.size} · " + tr("line {0}", i * SourceParts.LINES + 1), Modifier.weight(1f).padding(top = 12.dp))
            KitBtn(onClick = { onApply(SourceParts.replace(source, from, to, text)) }, enabled = editable && changed) { Text(tr("Apply")) }
        }
        if (changed) KitSoftBtn(onClick = { text = original }) { Text(tr("Discard changes to this part")) }
        Slider(value = i.toFloat(), onValueChange = { if (!changed) index = it.toInt() }, valueRange = 0f..maxOf(1, starts.lastIndex).toFloat())
        OutlinedTextField(
            value = text, onValueChange = { text = it }, readOnly = !editable,
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp), modifier = Modifier.fillMaxWidth().weight(1f)
        )
    }
}
