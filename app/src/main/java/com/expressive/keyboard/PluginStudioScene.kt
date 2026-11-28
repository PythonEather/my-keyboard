package com.expressive.keyboard

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max

// Plugin Studio, part 3: the Scene tab. A viewport that shows the plugin's 3D scene (orbit with a finger, pinch to zoom, tap an
// object to select it), an explorer of what the plugin has made, and a properties panel whose sliders change the object live and
// write the new numbers into the code. The drawing is in ScenePreview.kt, the code editing in SceneSource.kt.

private const val VIEW_W = 360
private const val VIEW_H = 270

/** Ids of the 3D objects the plugin has on screen now, for "Show in scene" in the code tab. */
internal fun studioSceneIds(pluginId: String): List<String> {
    val out = LinkedHashSet<String>()
    for (g in (ScriptHost.overlayOf(pluginId) + ScriptHost.backgroundOf(pluginId))) {
        if (g is OverlayItem.Gl && g.scene != null) {
            out += g.scene.initial.objects.keys
            val k = g.liveKey
            if (k != null && SceneStore.has(k)) out += SceneStore.read(k, g.scene, null).state.objects.keys
        }
    }
    return out.toList()
}

private fun readPluginFile(p: KeyboardPlugin, path: String): ByteArray? {
    val raw = p.files[path] ?: return null
    return runCatching { android.util.Base64.decode(raw.substringAfter("base64,", raw), android.util.Base64.DEFAULT) }.getOrNull()
}

private fun hexOf(c: FloatArray): String =
    "#%02x%02x%02x".format((c[0] * 255f + 0.5f).toInt().coerceIn(0, 255), (c[1] * 255f + 0.5f).toInt().coerceIn(0, 255), (c[2] * 255f + 0.5f).toInt().coerceIn(0, 255))

private class SceneHolder {
    var snap: SceneSnapshot? = null
    var orbit: ScenePreview.OrbitCamera? = null
}

@Composable
internal fun StudioSceneTab(
    plugin: KeyboardPlugin,
    source: String,
    lua: Boolean,
    editable: Boolean,
    selectRequest: String?,
    onSelectRequestHandled: () -> Unit,
    onSourceEdit: (String) -> Unit,
    onGoToLine: (Int) -> Unit
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp)

    // what the plugin has drawn: read the two state lists so that this recomposes when the plugin publishes again
    val overlayNow = ScriptHost.overlayItems
    val backgroundNow = ScriptHost.backgroundItems
    val all = remember(overlayNow, backgroundNow, plugin.id) { ScriptHost.overlayOf(plugin.id) + ScriptHost.backgroundOf(plugin.id) }
    val sceneLayers = remember(all) { all.filterIsInstance<OverlayItem.Gl>().filter { it.scene != null } }
    val shaderLayers = remember(all) { all.filterIsInstance<OverlayItem.Gl>().filter { it.scene == null } }
    val flat = remember(all) { all.filter { it !is OverlayItem.Gl } }
    var layerId by remember(plugin.id) { mutableStateOf<String?>(null) }
    val layer = sceneLayers.firstOrNull { it.id == layerId } ?: sceneLayers.firstOrNull()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (layer == null) {
            Text(
                tr("No 3D scene is running for this plugin. A scene appears when the plugin sends kb.overlay([...]) with a gl element that has scene: { … }. Turn the plugin on and open the keyboard once, then come back."),
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
            )
        } else {
            SceneViewport(
                plugin = plugin, source = source, lua = lua, editable = editable, layer = layer, layers = sceneLayers,
                onPickLayer = { layerId = it }, selectRequest = selectRequest, onSelectRequestHandled = onSelectRequestHandled,
                onSourceEdit = onSourceEdit, onGoToLine = onGoToLine
            )
        }
        FlatPreview(flat)
        ExplorerExtras(plugin, shaderLayers, flat, mono)
    }
}

@Composable
private fun SceneViewport(
    plugin: KeyboardPlugin, source: String, lua: Boolean, editable: Boolean,
    layer: OverlayItem.Gl, layers: List<OverlayItem.Gl>, onPickLayer: (String?) -> Unit,
    selectRequest: String?, onSelectRequestHandled: () -> Unit,
    onSourceEdit: (String) -> Unit, onGoToLine: (Int) -> Unit
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val spec = layer.scene!!
    val currentSpec by rememberUpdatedState(spec)
    val currentLayer by rememberUpdatedState(layer)
    val modelSig = spec.models.entries.joinToString("|") { it.key + "=" + it.value.key }
    val layerKey = plugin.id + "/" + (layer.id ?: "") + "/" + modelSig

    val holder = remember(layerKey) { SceneHolder() }
    val cache = remember(layerKey) { ScenePreview.ModelCache(spec) { readPluginFile(plugin, it) } }
    val local = remember(layerKey) { spec.initial.copy() }
    var shown by remember(layerKey) { mutableStateOf(spec.initial.copy()) }
    var tick by remember(layerKey) { mutableIntStateOf(0) }
    var camTick by remember(layerKey) { mutableIntStateOf(0) }
    var animTick by remember(layerKey) { mutableIntStateOf(0) }
    var selected by remember(layerKey) { mutableStateOf<String?>(null) }
    var useSceneCamera by remember(layerKey) { mutableStateOf(false) }
    var frame by remember(layerKey) { mutableStateOf<ScenePreview.Frame?>(null) }
    var bitmap by remember(layerKey) { mutableStateOf<ImageBitmap?>(null) }
    var viewSize by remember { mutableStateOf(IntSize(1, 1)) }
    var updateCode by remember { mutableStateOf(true) }
    var note by remember(layerKey) { mutableStateOf<String?>(null) }

    fun isLive(): Boolean { val k = currentLayer.liveKey; return k != null && SceneStore.has(k) }

    fun refresh() {
        val k = currentLayer.liveKey
        if (k != null && SceneStore.has(k)) {
            val s = SceneStore.read(k, currentSpec, holder.snap)
            if (s !== holder.snap) { holder.snap = s; shown = s.state; tick++ }
        } else {
            shown = local.copy(); tick++
        }
    }

    /** Changes the live scene (what the keyboard draws) or, when the scene is not running, the preview's own copy. */
    fun patch(p: Map<String, Any?>) {
        val k = currentLayer.liveKey
        if (k != null && SceneStore.has(k)) GlSupport.patchScene(k, p) else local.apply(p)
        holder.snap = null
        refresh()
    }

    // follow the running scene
    LaunchedEffect(layerKey) {
        while (true) {
            if (isLive()) refresh()
            delay(300)
        }
    }
    // a playing skeletal animation: draw again about 8 times a second for as long as something moves
    LaunchedEffect(layerKey) {
        while (true) {
            delay(120)
            if (cache.isAnimating(shown, SceneClock.nowNs())) animTick++
        }
    }
    LaunchedEffect(selectRequest) {
        if (selectRequest != null) { selected = selectRequest; onSelectRequestHandled() }
    }
    // draw
    LaunchedEffect(layerKey, tick, camTick, animTick, selected, useSceneCamera) {
        val st = shown
        val result = withContext(Dispatchers.Default) {
            val cam = if (useSceneCamera) st.camera else {
                val o = holder.orbit ?: ScenePreview.frameAll(st, cache).also { holder.orbit = it }
                o.toCamera()
            }
            ScenePreview.render(st, cache, cam, VIEW_W, VIEW_H, selected)
        }
        frame = result
        bitmap = Bitmap.createBitmap(result.pixels, VIEW_W, VIEW_H, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    LaunchedEffect(tick) { if (selected != null && shown.objects[selected!!] == null) selected = null }

    // ---- layer chooser and camera
    if (layers.size > 1) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            layers.forEach { l ->
                FilterChip(selected = l.id == layer.id, onClick = { onPickLayer(l.id) }, label = { Text(l.id ?: "layer") })
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = !useSceneCamera, onClick = { useSceneCamera = false; camTick++ }, label = { Text(tr("Orbit view")) },
            leadingIcon = { Icon(Icons.Rounded.ViewInAr, null, Modifier.size(16.dp)) })
        FilterChip(selected = useSceneCamera, onClick = { useSceneCamera = true; camTick++ }, label = { Text(tr("Plugin camera")) },
            leadingIcon = { Icon(Icons.Rounded.Videocam, null, Modifier.size(16.dp)) })
        Spacer(Modifier.weight(1f))
        IconButton(onClick = {
            holder.orbit = ScenePreview.frameAll(shown, cache, holder.orbit ?: ScenePreview.OrbitCamera())
            useSceneCamera = false; camTick++
        }) { Icon(Icons.Rounded.CenterFocusStrong, tr("Frame all")) }
    }

    // ---- viewport
    Box(
        Modifier.fillMaxWidth().aspectRatio(VIEW_W.toFloat() / VIEW_H).clip(RoundedCornerShape(14.dp)).background(Color(0xFF20242B))
            .onSizeChanged { viewSize = it }
            .pointerInput(layerKey, useSceneCamera) {
                detectTransformGestures { _, pan, zoom, _ ->
                    if (!useSceneCamera) {
                        val o = holder.orbit ?: ScenePreview.frameAll(shown, cache).also { holder.orbit = it }
                        o.turn(pan.x * 0.4f, pan.y * 0.4f)
                        if (zoom != 1f) o.zoom(zoom)
                        camTick++
                    }
                }
            }
            .pointerInput(layerKey) {
                detectTapGestures { off ->
                    val f = frame ?: return@detectTapGestures
                    val x = (off.x / viewSize.width * f.w).toInt()
                    val y = (off.y / viewSize.height * f.h).toInt()
                    selected = f.pick(x, y)
                    note = null
                }
            }
    ) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.Low) }
        val f = frame
        Text(
            (if (isLive()) tr("live") else tr("not running: first state")) + " · " + shown.objects.size + " " + tr("objects") +
                (if (f != null && f.drawn >= 0 && f.triangles > 45_000) " · " + tr("thinned out for speed") else ""),
            Modifier.align(Alignment.BottomStart).padding(8.dp).background(Color(0x66000000), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
            color = Color.White, style = MaterialTheme.typography.labelSmall
        )
    }
    Text(
        tr("Drag to turn, pinch to zoom, tap an object to select it. Pictures and shaders are not drawn here; this is a quick look at shapes, places and colours."),
        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
    )
    val problems = remember(tick, frame) { cache.problemList() }
    problems.forEach { Text("⚠ $it", style = MaterialTheme.typography.bodySmall, color = cs.error) }

    // ---- properties of the selected object
    val sel = selected?.let { shown.objects[it] }
    if (sel != null) {
        PropertiesPanel(
            obj = sel, source = source, lua = lua, editable = editable, updateCode = updateCode,
            onUpdateCode = { updateCode = it }, note = note,
            clips = remember(tick, frame) { cache.clipsOf(sel.model).keys.toList() },
            extent = ScenePreview.bounds(shown, cache)?.let { b -> max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2])) } ?: 10f,
            onPatch = { p -> patch(p) },
            onWrite = { edit ->
                if (edit != null) { onSourceEdit(edit.source); note = tr("Written to line {0} of the code. Save & Run keeps it.", edit.line) }
                else note = if (SceneSource.lineOf(source, sel.id, lua) == null)
                    tr("«{0}» is not written as a plain {1} in the code (made by a loop or a formula?), so the change is live only", sel.id, "{ id: \"…\" }")
                else tr("That value in the code is a formula, not plain numbers, so the change is live only")
            },
            onGoToLine = {
                val ln = SceneSource.lineOf(source, sel.id, lua)
                if (ln != null) onGoToLine(ln) else Toast.makeText(context, tr("«{0}» is not declared in the code as a plain object", sel.id), Toast.LENGTH_SHORT).show()
            }
        )
    } else {
        Text(tr("Nothing selected."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
    }

    // ---- explorer: the objects, lights and camera of the scene
    Text(tr("Explorer"), style = MaterialTheme.typography.titleSmall)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainerHigh)) {
        ExplorerHeader(tr("Objects") + " (" + shown.objects.size + ")")
        shown.objects.values.take(80).forEach { o ->
            Row(
                Modifier.fillMaxWidth().clickable { selected = o.id; note = null }.background(if (o.id == selected) cs.primaryContainer else Color.Transparent).padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val c = o.material.color
                Box(Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(if (c != null) Color(c[0], c[1], c[2]) else cs.outline))
                Text(o.id, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                Text(o.model, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                IconButton(onClick = { patch(mapOf("objects" to mapOf(o.id to mapOf("visible" to !o.visible)))) }, modifier = Modifier.size(28.dp)) {
                    Icon(if (o.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, tr("Show or hide"), Modifier.size(18.dp), tint = if (o.visible) cs.onSurface else cs.outline)
                }
            }
        }
        if (shown.objects.size > 80) Text("… " + (shown.objects.size - 80) + " " + tr("more"), Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        ExplorerHeader(tr("Camera"))
        val cam = shown.camera
        Text(
            "pos " + cam.pos.joinToString(", ") { SceneSource.fmt(it) } + (cam.target?.let { "  →  " + it.joinToString(", ") { v -> SceneSource.fmt(v) } } ?: "  yaw ${SceneSource.fmt(cam.yaw)} pitch ${SceneSource.fmt(cam.pitch)}") + "  fov ${SceneSource.fmt(cam.fov)}",
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
        )
        ExplorerHeader(tr("Lights") + " (" + shown.lights.size + ")")
        if (shown.lights.isEmpty()) Text(tr("none: the preview uses its own light"), Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        shown.lights.forEach { l ->
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.LightMode, null, Modifier.size(16.dp), tint = cs.tertiary)
                Text((if (l.directional) "sun" else "point") + "  " + l.vector.joinToString(", ") { SceneSource.fmt(it) }, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            }
        }
        if (spec.models.isNotEmpty()) {
            ExplorerHeader(tr("Models") + " (" + spec.models.size + ")")
            spec.models.forEach { (n, m) -> Text("$n  ←  ${m.src}", Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)) }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ExplorerHeader(text: String) {
    Text(text, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun PropertiesPanel(
    obj: SceneObject, source: String, lua: Boolean, editable: Boolean, updateCode: Boolean, onUpdateCode: (Boolean) -> Unit,
    note: String?, clips: List<String>, extent: Float,
    onPatch: (Map<String, Any?>) -> Unit, onWrite: (SceneSource.Edit?) -> Unit, onGoToLine: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val id = obj.id
    val range = max(5f, extent * 1.2f)

    fun setVec(field: String, v: FloatArray) = onPatch(mapOf("objects" to mapOf(id to mapOf(field to v.toList()))))
    fun writeVec(field: String, v: FloatArray) { if (updateCode && editable) onWrite(SceneSource.setVec3(source, id, field, v, lua)) }

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cs.surfaceContainerHigh).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(id, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(obj.model, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            FilledTonalButton(onClick = onGoToLine) {
                Icon(Icons.Rounded.Code, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(tr("Go to code"))
            }
        }
        VecRows(tr("Position"), obj.pos, -range, range, { setVec("pos", it) }, { writeVec("pos", it) })
        VecRows(tr("Rotation"), obj.rot, -180f, 180f, { setVec("rot", it) }, { writeVec("rot", it) })
        VecRows(tr("Scale"), obj.scale, 0.01f, max(5f, (obj.scale.maxOrNull() ?: 1f) * 2f), { setVec("scale", it) }, { writeVec("scale", it) })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Visible"), Modifier.weight(1f))
            Switch(checked = obj.visible, onCheckedChange = {
                onPatch(mapOf("objects" to mapOf(id to mapOf("visible" to it))))
                if (updateCode && editable) onWrite(SceneSource.setBool(source, id, "visible", it, lua))
            })
        }
        if (clips.isNotEmpty()) {
            // the clips of the model: tap one to play it (live only: the code is not changed), tap it again to stop
            Text(tr("Animation"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val playing = obj.anim.cur?.clip
                for (name in clips) {
                    FilterChip(
                        selected = name == playing,
                        onClick = { onPatch(mapOf("objects" to mapOf(id to mapOf("anim" to (if (name == playing) null else name))))) },
                        label = { Text(name, maxLines = 1) }
                    )
                }
            }
        }
        // colour
        val current = obj.material.color
        Text(tr("Colour"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("#e74c3c", "#e67e22", "#f1c40f", "#2ecc71", "#1abc9c", "#3498db", "#9b59b6", "#ecf0f1", "#95a5a6", "#34495e", "#2c3e50", "#000000").forEach { hex ->
                val on = current != null && hexOf(current) == hex
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(Color(android.graphics.Color.parseColor(hex)))
                        .border(if (on) 3.dp else 1.dp, if (on) cs.primary else cs.outlineVariant, CircleShape)
                        .clickable {
                            onPatch(mapOf("objects" to mapOf(id to mapOf("material" to mapOf("color" to hex)))))
                            if (updateCode && editable) onWrite(SceneSource.setColor(source, id, hex, lua))
                        }
                )
            }
        }
        if (editable) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Update the code as I edit"))
                    Text(tr("Written into the editor when you let go of a slider"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                Switch(checked = updateCode, onCheckedChange = onUpdateCode)
            }
            if (!updateCode) {
                OutlinedButton(onClick = {
                    var out = source
                    var last: SceneSource.Edit? = null
                    for ((f, v) in listOf("pos" to obj.pos, "rot" to obj.rot, "scale" to obj.scale)) {
                        SceneSource.setVec3(out, id, f, v, lua)?.let { out = it.source; last = it }
                    }
                    onWrite(last?.let { SceneSource.Edit(out, it.line) })
                }) { Text(tr("Write position, rotation and scale to the code")) }
            }
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.primary) }
    }
}

@Composable
private fun VecRows(label: String, v: FloatArray, min: Float, max: Float, onChange: (FloatArray) -> Unit, onFinish: (FloatArray) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Text(label, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
    listOf("X", "Y", "Z").forEachIndexed { axis, name ->
        val value = v[axis]
        val lo = kotlin.math.min(min, value - 0.01f)
        val hi = kotlin.math.max(max, value + 0.01f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.width(18.dp), style = MaterialTheme.typography.labelMedium)
            Slider(
                value = value, onValueChange = { nv -> onChange(v.copyOf().also { it[axis] = nv }) },
                onValueChangeFinished = { onFinish(v.copyOf()) }, valueRange = lo..hi, modifier = Modifier.weight(1f)
            )
            Text(SceneSource.fmt(value), Modifier.width(52.dp), style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
    }
}

/** The 2D elements of kb.overlay / kb.background, drawn by the same code the keyboard uses. */
@Composable
private fun FlatPreview(items: List<OverlayItem>) {
    if (items.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val path = remember { Path() }
    Text(tr("2D overlay (top-left 360 × 240 dp of the keyboard)"), style = MaterialTheme.typography.titleSmall)
    Canvas(Modifier.fillMaxWidth().aspectRatio(360f / 240f).clip(RoundedCornerShape(14.dp)).background(Color(0xFF14171C)).border(1.dp, cs.outlineVariant, RoundedCornerShape(14.dp))) {
        val s = size.width / (360f * density)
        scale(s, s, pivot = Offset.Zero) { drawOverlayItems(items, measurer, path) }
    }
}

@Composable
private fun ExplorerExtras(plugin: KeyboardPlugin, shaderLayers: List<OverlayItem.Gl>, flat: List<OverlayItem>, mono: TextStyle) {
    val cs = MaterialTheme.colorScheme
    val overlayNow = ScriptHost.overlayItems
    val buttons = remember(overlayNow, plugin.id) { ScriptHost.buttonsOf(plugin.id) }
    val panels = remember(overlayNow, plugin.id) { ScriptHost.panelsOf(plugin.id) }
    val counts = remember(flat) { flat.groupingBy { it::class.simpleName ?: "item" }.eachCount() }
    if (shaderLayers.isEmpty() && counts.isEmpty() && buttons.isEmpty() && panels.isEmpty()) return
    Text(tr("Everything else the plugin made"), style = MaterialTheme.typography.titleSmall)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainerHigh)) {
        if (shaderLayers.isNotEmpty()) {
            ExplorerHeader(tr("GL shader layers") + " (" + shaderLayers.size + ")")
            shaderLayers.forEach { g ->
                Text((g.id ?: "(no id)") + "  ·  " + g.w.toInt() + "×" + g.h.toInt() + " dp  ·  " + g.fps + " fps", Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = mono)
            }
            Text(tr("Shaders run on the keyboard itself; they are not drawn in this preview."), Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        if (counts.isNotEmpty()) {
            ExplorerHeader(tr("2D elements") + " (" + flat.size + ")")
            Text(counts.entries.joinToString("   ") { it.key + " ×" + it.value }, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = mono)
        }
        if (buttons.isNotEmpty()) {
            ExplorerHeader(tr("Toolbar buttons") + " (" + buttons.size + ")")
            buttons.forEach { Text(it.id + "  ·  " + it.title, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = mono) }
        }
        if (panels.isNotEmpty()) {
            ExplorerHeader(tr("Panels") + " (" + panels.size + ")")
            panels.forEach { Text(it.id + "  ·  " + it.title, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = mono) }
        }
        Spacer(Modifier.height(6.dp))
    }
}
