package com.expressive.keyboard

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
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

/** The move handles: X red, Y green, Z blue (the colours of every 3D editor). */
private val AXIS_COLORS = arrayOf(Color(0xFFE74C3C), Color(0xFF2ECC71), Color(0xFF3498DB))

private fun isGltfName(n: String) = n.endsWith(".glb", ignoreCase = true) || n.endsWith(".gltf", ignoreCase = true)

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

/** 12.1.0 beta 63: a scene file (scenes/<name>.json) open in the Scene tab: its path, its text and a number that goes up whenever the text is replaced. */
internal class StudioSceneFile(val path: String, val text: String, val rev: Int)

@Composable
internal fun StudioSceneTab(
    plugin: KeyboardPlugin,
    source: String,
    lua: Boolean,
    editable: Boolean,
    selectRequest: String?,
    onSelectRequestHandled: () -> Unit,
    onSourceEdit: (String) -> Unit,
    onGoToLine: (Int) -> Unit,
    docked: Boolean = false,
    projectFiles: List<String> = emptyList(),
    onOpenFile: (String) -> Unit = {},
    /** beta 63: the scene file the Studio shows instead of the plugin's own scene (no code runs), and what the Save scene button does with it. */
    sceneFile: StudioSceneFile? = null,
    onSceneFileText: (String) -> Unit = {},
    onSaveSceneFile: (String, String) -> String = { _, _ -> "" },
    onCloseSceneFile: () -> Unit = {},
    canSaveScene: Boolean = true
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp)

    // what the plugin has drawn: read the two state lists so that this recomposes when the plugin publishes again
    val overlayNow = ScriptHost.overlayItems
    val backgroundNow = ScriptHost.backgroundItems
    val studioNow = ScriptHost.studioTick
    val all = remember(overlayNow, backgroundNow, studioNow, plugin.id) { ScriptHost.overlayOf(plugin.id) + ScriptHost.backgroundOf(plugin.id) }
    val running = remember(all) { all.filterIsInstance<OverlayItem.Gl>().filter { it.scene != null } }
    // a game that closed its screen has cleared its layers: show the scene it published last
    // beta 57: or the scene kept on disk, when the game has not opened its screen since the app started
    val keptScenes = remember(plugin.id) { StudioSceneCache.load(context.applicationContext, plugin.id) }
    // beta 63: a scene file that is open is shown instead, made from the file alone
    val fileView = remember(plugin.id, sceneFile?.path, sceneFile?.rev) {
        sceneFile?.let { f ->
            val problems = ArrayList<String>()
            val scene = SceneFile.parse(f.path, f.text, problems)
            val made = scene?.let { StudioSceneCache.layerFrom(plugin.id, mapOf("type" to "gl", "id" to "scene-file-" + f.rev, "scene" to it)) }
            if (scene != null && made == null) problems += f.path + ": no scene to show"
            made to problems
        }
    }
    val sceneLayers = fileView?.first?.let { listOf(it) } ?: running.ifEmpty { ScriptHost.lastScenesOf(plugin.id) }.ifEmpty { keptScenes }
    val fileProblems = fileView?.second.orEmpty()
    val viewEditable = editable && sceneFile == null
    val shaderLayers = remember(all) { all.filterIsInstance<OverlayItem.Gl>().filter { it.scene == null } }
    val flat = remember(all) { all.filter { it !is OverlayItem.Gl } }
    var layerId by remember(plugin.id) { mutableStateOf<String?>(null) }
    val layer = sceneLayers.firstOrNull { it.id == layerId } ?: sceneLayers.firstOrNull()

    if (docked) {
        // the docked editor (beta 55): panels around the scene, no scrolling page
        Column(Modifier.fillMaxSize()) {
            if (layer == null) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp)) {
                    if (sceneFile != null) {
                        Text(sceneFile.path, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
                        fileProblems.forEach { Text("⚠ $it", style = MaterialTheme.typography.bodySmall, color = cs.error) }
                        TextButton(onClick = onCloseSceneFile) { Text(tr("Close the scene file")) }
                    } else Text(
                        tr("No 3D scene is running for this plugin. A scene appears when the plugin sends kb.overlay([...]) with a gl element that has scene: { … }. Turn the plugin on and open the keyboard once, then come back."),
                        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
                    )
                }
                StudioProjectPanel(plugin, projectFiles, onOpenFile)
            } else {
                SceneViewport(
                    plugin = plugin, source = source, lua = lua, editable = viewEditable, layer = layer, layers = sceneLayers,
                    onPickLayer = { layerId = it }, selectRequest = selectRequest, onSelectRequestHandled = onSelectRequestHandled,
                    onSourceEdit = onSourceEdit, onGoToLine = onGoToLine,
                    docked = true, projectFiles = projectFiles, onOpenFile = onOpenFile,
                    sceneFile = sceneFile, onSceneFileText = onSceneFileText, onSaveSceneFile = onSaveSceneFile,
                    onCloseSceneFile = onCloseSceneFile, canSaveScene = canSaveScene
                )
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (layer == null) {
            if (sceneFile != null) {
                Text(sceneFile.path, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
                fileProblems.forEach { Text("⚠ $it", style = MaterialTheme.typography.bodySmall, color = cs.error) }
                TextButton(onClick = onCloseSceneFile) { Text(tr("Close the scene file")) }
            } else Text(
                tr("No 3D scene is running for this plugin. A scene appears when the plugin sends kb.overlay([...]) with a gl element that has scene: { … }. Turn the plugin on and open the keyboard once, then come back."),
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
            )
        } else {
            if (sceneFile != null) Text(
                tr("Scene file {0}: nothing runs. Move, rotate and scale, then press Save scene.", sceneFile.path),
                style = MaterialTheme.typography.bodySmall, color = cs.primary
            ) else if (running.isEmpty()) Text(
                tr("Not running now: this is the last scene the plugin made, in its first state. Use the eye in the Explorer to show hidden objects."),
                style = MaterialTheme.typography.bodySmall, color = cs.primary
            )
            SceneViewport(
                plugin = plugin, source = source, lua = lua, editable = viewEditable, layer = layer, layers = sceneLayers,
                onPickLayer = { layerId = it }, selectRequest = selectRequest, onSelectRequestHandled = onSelectRequestHandled,
                onSourceEdit = onSourceEdit, onGoToLine = onGoToLine,
                sceneFile = sceneFile, onSceneFileText = onSceneFileText, onSaveSceneFile = onSaveSceneFile,
                onCloseSceneFile = onCloseSceneFile, canSaveScene = canSaveScene
            )
        }
        FlatPreview(flat)
        ExplorerExtras(plugin, shaderLayers, flat, mono)
    }
}

/** Fly speed levels 1 to 7, as parts of the old joystick speed. */
private val FLY_SPEEDS = floatArrayOf(0.05f, 0.1f, 0.2f, 0.35f, 0.6f, 1f, 1.7f)

@Composable
private fun SceneViewport(
    plugin: KeyboardPlugin, source: String, lua: Boolean, editable: Boolean,
    layer: OverlayItem.Gl, layers: List<OverlayItem.Gl>, onPickLayer: (String?) -> Unit,
    selectRequest: String?, onSelectRequestHandled: () -> Unit,
    onSourceEdit: (String) -> Unit, onGoToLine: (Int) -> Unit,
    docked: Boolean = false, projectFiles: List<String> = emptyList(), onOpenFile: (String) -> Unit = {},
    sceneFile: StudioSceneFile? = null, onSceneFileText: (String) -> Unit = {}, onSaveSceneFile: (String, String) -> String = { _, _ -> "" },
    onCloseSceneFile: () -> Unit = {}, canSaveScene: Boolean = true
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
    // beta 62: where the scene view is in the window, a model being dragged out of the Project panel (file, finger position), and an
    // object that was just added and gets selected as soon as the scene shows it
    var viewBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var modelDrag by remember { mutableStateOf<Pair<String, Offset>?>(null) }
    var pendingSelect by remember(layerKey) { mutableStateOf<String?>(null) }
    // beta 63: the scene file this plugin scene was saved to (so a second Save scene writes the same file)
    var savedAs by remember(layerKey) { mutableStateOf<String?>(null) }
    var updateCode by remember { mutableStateOf(true) }
    var note by remember(layerKey) { mutableStateOf<String?>(null) }
    var snapOn by remember { mutableStateOf(false) }
    // beta 59: free fly is a camera mode of its own, with a speed level
    var freeCam by remember(layerKey) { mutableStateOf(false) }
    var speedLevel by remember { mutableIntStateOf(3) }
    // beta 58: the joystick and the up / down buttons fly the orbit camera
    var stickX by remember(layerKey) { mutableFloatStateOf(0f) }
    var stickY by remember(layerKey) { mutableFloatStateOf(0f) }
    var stickUp by remember(layerKey) { mutableFloatStateOf(0f) }
    // the docked editor: the move handles can be hidden, and each panel can be folded away
    var gizmosOn by remember { mutableStateOf(true) }
    // beta 61: what the handles do (Move, Rotate or Scale)
    var gizmoMode by remember { mutableIntStateOf(StudioGizmo.MODE_MOVE) }
    var hierOpen by remember { mutableStateOf(true) }
    var inspOpen by remember { mutableStateOf(true) }
    var projOpen by remember { mutableStateOf(true) }
    // which move handle a finger holds now (StudioGizmo.NONE when none): the handle is drawn bigger
    var dragging by remember(layerKey) { mutableIntStateOf(StudioGizmo.NONE) }
    // the finger handler below lives as long as the layer, so it reads the current values through these
    val shownNow by rememberUpdatedState(shown)
    val selectedNow by rememberUpdatedState(selected)
    val sourceNow by rememberUpdatedState(source)
    val onSourceEditNow by rememberUpdatedState(onSourceEdit)
    val updateCodeNow by rememberUpdatedState(updateCode)
    val editableNow by rememberUpdatedState(editable)
    val snapNow by rememberUpdatedState(snapOn)
    val viewSizeNow by rememberUpdatedState(viewSize)
    // the picture is VIEW_W × VIEW_H in the portrait tab; docked, it takes the shape of the scene view so that nothing is stretched
    // beta 56: the docked editor shows the scene with the real renderer (the GL layer of the game, with its own orbit camera), so its
    // pictures are in view pixels; the portrait tab keeps the quick preview
    val real = docked && layer.liveKey != null
    val vh = if (real) max(1, viewSize.height) else VIEW_H
    val vw = if (real) max(1, viewSize.width) else if (docked && viewSize.width > 1 && viewSize.height > 1) (VIEW_H * viewSize.width.toFloat() / viewSize.height).toInt().coerceIn(240, 640) else VIEW_W
    val vwNow by rememberUpdatedState(vw)
    val vhNow by rememberUpdatedState(vh)
    val gizmosNow by rememberUpdatedState(gizmosOn)
    val modeNow by rememberUpdatedState(gizmoMode)

    fun isLive(): Boolean { val k = currentLayer.liveKey; return k != null && SceneStore.has(k) }

    // beta 56: the real renderer reads the scene from the live store. When the plugin is not running the Studio makes the scene
    // itself (from its first state) and drops it again when it closes, unless the plugin has taken it over by then
    var studioOwned by remember(layerKey) { mutableStateOf(false) }
    if (real) {
        DisposableEffect(layerKey) {
            val k = currentLayer.liveKey
            val app = context.applicationContext
            for (f in SceneFiles.readable(plugin.files.keys)) GlTextureFiles.register(app, plugin, f)
            for (src in SceneFiles.named(spec.initial.textureSources())) GlTextureFiles.register(app, plugin, src)
            var owned = false
            if (k != null && !SceneStore.has(k)) { GlSupport.resetScene(k, currentSpec); owned = true; studioOwned = true }
            onDispose {
                if (k != null) {
                    StudioView.clear(k)
                    val runs = (ScriptHost.overlayOf(plugin.id) + ScriptHost.backgroundOf(plugin.id)).any { it is OverlayItem.Gl && it.liveKey == k }
                    if (owned && !runs) GlSupport.dropScene(k)
                }
            }
        }
    }

    /** The camera the picture is drawn with: the orbit camera, or the plugin's own. */
    fun cameraNow(): SceneCamera =
        if (useSceneCamera) shownNow.camera
        else (holder.orbit ?: ScenePreview.frameAll(shownNow, cache).also { holder.orbit = it }).toCamera()

    /** Tells what happened to the code after an edit: where it was written, or why it was not. */
    fun reportWrite(edit: SceneSource.Edit?, id: String) {
        if (edit != null) { onSourceEditNow(edit.source); note = tr("Written to line {0} of the code. Save & Run keeps it.", edit.line) }
        else note = if (SceneSource.lineOf(sourceNow, id, lua) == null)
            tr("«{0}» is not written as a plain {1} in the code (made by a loop or a formula?), so the change is live only", id, "{ id: \"…\" }")
        else tr("That value in the code is a formula, not plain numbers, so the change is live only")
    }

    /** A finger let go of a move handle: the new position goes into the code, like a slider's does. */
    fun finishDrag(id: String, field: String, v: FloatArray) {
        if (updateCodeNow && editableNow) reportWrite(SceneSource.setVec3(sourceNow, id, field, v, lua), id) else note = null
    }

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

    /**
     * beta 62: a model was dropped from the Project panel at [root] (a position in the window): it lands on the floor under the finger.
     * A model the scene already has appears at once; any other is written into the code (its models and its objects) and Save & Run
     * loads it.
     */
    fun dropModel(path: String, root: Offset) {
        val b = viewBounds ?: return
        if (b.width < 1f || b.height < 1f || !b.contains(root)) return
        val w = vwNow
        val h = vhNow
        val fr = SceneFrame.of(cameraNow(), w.toFloat() / h)
        val box = ScenePreview.bounds(shownNow, cache)
        val floorY = box?.get(1) ?: 0f
        val extent = box?.let { bb -> max(bb[3] - bb[0], max(bb[4] - bb[1], bb[5] - bb[2])) } ?: 10f
        val cx = box?.let { (it[0] + it[3]) / 2f } ?: 0f
        val cz = box?.let { (it[2] + it[5]) / 2f } ?: 0f
        val reach = extent * 3f + 20f
        val hit = StudioGizmo.floorPoint(fr, w, h, floorY, (root.x - b.left) * w / b.width, (root.y - b.top) * h / b.height)
            ?: floatArrayOf(cx, floorY, cz)
        val step = if (snapNow) StudioGizmo.niceStep(extent) else 0f
        val pos = floatArrayOf(
            StudioGizmo.snap(hit[0].coerceIn(cx - reach, cx + reach), step), floorY,
            StudioGizmo.snap(hit[2].coerceIn(cz - reach, cz + reach), step)
        )
        val raw = path.substringAfterLast('/').substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_]"), "_").ifEmpty { "model" }
        val name = if (raw[0].isDigit()) "m$raw" else raw
        var n = 1
        while (shownNow.objects.containsKey(name + n) || SceneSource.lineOf(sourceNow, name + n, lua) != null) n++
        val id = name + n
        val writeCode = updateCodeNow && editableNow
        val known = currentSpec.models.entries.firstOrNull { it.value.src == path }?.key
        if (known != null) {
            patch(mapOf("objects" to mapOf(id to mapOf("model" to known, "pos" to pos.toList()))))
            pendingSelect = id
            if (!writeCode) { note = if (sceneFile != null) tr("Added «{0}». Save scene keeps it.", id) else tr("Added «{0}» to the scene (live only).", id); return }
            val e = SceneSource.addObject(sourceNow, id, known, pos, lua)
            if (e != null) { onSourceEditNow(e.source); note = tr("Added «{0}» to the scene and to the code (line {1}). Save & Run keeps it.", id, e.line) }
            else note = tr("Added «{0}» to the scene (live only): the code has no plain list of objects to put it in.", id)
            return
        }
        // beta 63: in a scene file the model and the object are written into the file's text, and the Studio opens that text again
        if (sceneFile != null) {
            if (currentSpec.models.size >= SceneParser.MAX_MODELS) { note = tr("A scene holds at most {0} models.", SceneParser.MAX_MODELS); return }
            var fileKey = name
            var fk = 2
            while (currentSpec.models.containsKey(fileKey)) { fileKey = name + fk; fk++ }
            val models = LinkedHashMap(currentSpec.models)
            models[fileKey] = SceneModelSpec(path, null, "none", 0f, 1f)
            val st = shownNow.copy()
            st.objects[id] = SceneObject(id, fileKey).also { it.pos = pos }
            onSceneFileText(SceneFile.toText(SceneFile.toMap(SceneFile.nameOf(sceneFile.path), models, st)))
            return
        }
        // a model the scene does not have yet: it has to go into the code, and Save & Run loads it
        if (!writeCode) { note = tr("«{0}» is not one of the scene's models yet. Turn on updating the code, then drop it again.", path); return }
        var key = name
        var k = 2
        while (currentSpec.models.containsKey(key)) { key = name + k; k++ }
        val withModel = SceneSource.addModel(sourceNow, key, path, lua)
        if (withModel == null) { note = tr("Could not add the model: the code has no plain models block. Add «{0}» to it yourself.", path); return }
        val withObject = SceneSource.addObject(withModel.source, id, key, pos, lua)
        if (withObject == null) {
            onSourceEditNow(withModel.source)
            note = tr("Added the model to the code (line {0}) but found no plain list of objects: add the object yourself.", withModel.line)
            return
        }
        onSourceEditNow(withObject.source)
        note = tr("Added the model «{0}» and the object «{1}» to the code (line {2}). Save & Run loads them.", key, id, withObject.line)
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
    // the orbit camera of the real renderer (the plugin's own camera is used when "Plugin camera" is on)
    if (real) LaunchedEffect(layerKey, camTick, useSceneCamera) {
        val k = currentLayer.liveKey ?: return@LaunchedEffect
        if (useSceneCamera) StudioView.clear(k)
        else StudioView.set(k, withContext(Dispatchers.Default) { cameraNow() })
    }
    // draw
    LaunchedEffect(layerKey, tick, camTick, animTick, selected, useSceneCamera, vw) {
        if (real) return@LaunchedEffect
        val st = shown
        val result = withContext(Dispatchers.Default) {
            val cam = if (useSceneCamera) st.camera else {
                val o = holder.orbit ?: ScenePreview.frameAll(st, cache).also { holder.orbit = it }
                o.toCamera()
            }
            ScenePreview.render(st, cache, cam, vw, vh, selected)
        }
        frame = result
        bitmap = Bitmap.createBitmap(result.pixels, vw, vh, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    /**
     * beta 63: writes the scene as it is now (every object where it stands, the camera, lights, fog and effects) into a scene file of the
     * plugin: the open file, or scenes/<name>.json for the plugin's own scene. Save & Run keeps it.
     */
    fun saveScene() {
        if (!canSaveScene) { note = tr("A scene file needs a plugin with files (a .zip, or one made in the Studio)."); return }
        val target = sceneFile?.path ?: savedAs ?: SceneFile.freePath(currentLayer.id ?: "scene", projectFiles)
        val text = SceneFile.toText(SceneFile.toMap(SceneFile.nameOf(target), currentSpec.models, shownNow))
        note = onSaveSceneFile(target, text)
        if (sceneFile == null) savedAs = target
    }

    LaunchedEffect(tick) {
        val p = pendingSelect
        if (p != null && shown.objects[p] != null) { selected = p; pendingSelect = null }
        if (selected != null && shown.objects[selected!!] == null) selected = null
    }

    /** The object under a finger on the real picture: a ray from the camera through the point against the boxes of the visible objects. */
    fun pickReal(x: Float, y: Float): String? {
        val w = vwNow
        val h = vhNow
        val ray = StudioGizmo.ray(SceneFrame.of(cameraNow(), w.toFloat() / h), w, h, x, y)
        val boxes = shownNow.objects.values.filter { it.visible }.map { it.id to ScenePreview.objectBox(it, cache) }
        return StudioGizmo.pickBoxes(ray, boxes)
    }

    /** The orbit camera moved: the GL thread gets the new one at once, without waiting for the effect. */
    fun pushCamera() {
        val k = currentLayer.liveKey
        val o = holder.orbit
        if (real && !useSceneCamera && k != null && o != null) StudioView.set(k, o.toCamera())
    }

    // flying: while the stick or a button is held the camera moves every frame
    val flying = stickX != 0f || stickY != 0f || stickUp != 0f
    if (real) LaunchedEffect(flying, layerKey, useSceneCamera, freeCam) {
        if (!flying || useSceneCamera || !freeCam) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            val dt = ((now - last) / 1000f).coerceAtMost(0.1f)
            last = now
            val o = holder.orbit ?: ScenePreview.frameAll(shownNow, cache).also { holder.orbit = it }
            o.fly(stickY, stickX, stickUp, dt * FLY_SPEEDS[speedLevel - 1])
            pushCamera()
            camTick++
        }
    }
    // ---- the parts of the screen: the portrait tab stacks them, the docked editor puts them around the scene
    val cameraUi: @Composable () -> Unit = {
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

    }
    val viewportUi: @Composable (Modifier) -> Unit = { mod ->
        // ---- viewport
        Box(
            mod.clip(RoundedCornerShape(if (docked) 0.dp else 14.dp)).background(Color(0xFF20242B))
                .onSizeChanged { viewSize = it }
                .onGloballyPositioned { viewBounds = it.boundsInRoot() }
                .pointerInput(layerKey, useSceneCamera, freeCam) {
                    if (useSceneCamera) return@pointerInput
                    fun orbit() = holder.orbit ?: ScenePreview.frameAll(shownNow, cache).also { holder.orbit = it }
                    if (!freeCam) detectTransformGestures { _, pan, zoom, _ ->
                        val o = orbit()
                        o.turn(pan.x * 0.4f, pan.y * 0.4f)
                        if (zoom != 1f) o.zoom(zoom)
                        camTick++
                        pushCamera()
                    } else awaitPointerEventScope {
                        // free fly: its own finger looks around, whatever the finger on the joystick does
                        var look: PointerId? = null
                        var travelled = Offset.Zero
                        while (true) {
                            val ev = awaitPointerEvent()
                            if (look == null) {
                                look = ev.changes.firstOrNull { it.changedToDown() }?.id
                                travelled = Offset.Zero
                                continue
                            }
                            val ch = ev.changes.firstOrNull { it.id == look } ?: continue
                            if (!ch.pressed) { look = null; continue }
                            val delta = ch.positionChange()
                            travelled += delta
                            if (delta != Offset.Zero && travelled.getDistance() > viewConfiguration.touchSlop) {
                                orbit().look(delta.x * 0.2f, delta.y * 0.2f)
                                ch.consume()
                                camTick++
                                pushCamera()
                            }
                        }
                    }
                }
                .pointerInput(layerKey) {
                    detectTapGestures { off ->
                        if (real) { selected = pickReal(off.x, off.y); note = null; return@detectTapGestures }
                        val f = frame ?: return@detectTapGestures
                        val x = (off.x / viewSize.width * f.w).toInt()
                        val y = (off.y / viewSize.height * f.h).toInt()
                        selected = f.pick(x, y)
                        note = null
                    }
                }
                // the move handles: a finger that goes down on an arrow of the selected object drags the object. This is the inner
                // modifier, so it sees the touch first; when it takes it, turning and tapping above do not start.
                .pointerInput(layerKey) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!gizmosNow) return@awaitEachGesture
                        val id = selectedNow ?: return@awaitEachGesture
                        val obj = shownNow.objects[id] ?: return@awaitEachGesture
                        if (!obj.visible) return@awaitEachGesture
                        val vs = viewSizeNow
                        if (vs.width <= 1 || vs.height <= 1) return@awaitEachGesture
                        val w = vwNow
                        val h = vhNow
                        val kx = w.toFloat() / vs.width
                        val ky = h.toFloat() / vs.height
                        val fr = SceneFrame.of(cameraNow(), w.toFloat() / h)
                        val fromX = down.position.x * kx
                        val fromY = down.position.y * ky
                        val mode = modeNow
                        val axes = StudioGizmo.localAxes(obj.rot)
                        val handle = when (mode) {
                            StudioGizmo.MODE_ROTATE -> StudioGizmo.hitRing(StudioGizmo.ringLayout(fr, w, h, obj.pos, obj.rot), fromX, fromY)
                            StudioGizmo.MODE_SCALE -> StudioGizmo.hit(StudioGizmo.layout(fr, w, h, obj.pos, axes = axes), fromX, fromY)
                            else -> StudioGizmo.hit(StudioGizmo.layout(fr, w, h, obj.pos), fromX, fromY)
                        }
                        if (handle == StudioGizmo.NONE) return@awaitEachGesture
                        down.consume()
                        val field = when (mode) { StudioGizmo.MODE_ROTATE -> "rot"; StudioGizmo.MODE_SCALE -> "scale"; else -> "pos" }
                        val start = when (mode) { StudioGizmo.MODE_ROTATE -> obj.rot; StudioGizmo.MODE_SCALE -> obj.scale; else -> obj.pos }.copyOf()
                        val armLen = StudioGizmo.layout(fr, w, h, obj.pos, axes = axes).worldLength
                        val origin = obj.pos.copyOf()
                        val rotNow = obj.rot.copyOf()
                        var last = start
                        val extent = ScenePreview.bounds(shownNow, cache)?.let { b -> max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2])) } ?: 10f
                        val step = if (!snapNow) 0f else when (mode) { StudioGizmo.MODE_ROTATE -> 15f; StudioGizmo.MODE_SCALE -> 0.1f; else -> StudioGizmo.niceStep(extent) }
                        dragging = handle
                        try {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                ch.consume()
                                if (!ch.pressed) break
                                val tx = ch.position.x * kx
                                val ty = ch.position.y * ky
                                val np = when (mode) {
                                    StudioGizmo.MODE_ROTATE -> StudioGizmo.rotated(fr, w, h, origin, start, handle, fromX, fromY, tx, ty, step)
                                    StudioGizmo.MODE_SCALE -> StudioGizmo.scaled(fr, w, h, origin, rotNow, start, handle, armLen, fromX, fromY, tx, ty, step)
                                    else -> StudioGizmo.moved(fr, w, h, start, handle, fromX, fromY, tx, ty, step)
                                }
                                if (np != null && !np.contentEquals(last)) {
                                    last = np
                                    patch(mapOf("objects" to mapOf(id to mapOf(field to np.toList()))))
                                }
                            }
                        } finally {
                            dragging = StudioGizmo.NONE
                        }
                        if (!last.contentEquals(start)) finishDrag(id, field, last)
                    }
                }
        ) {
            if (real) {
                // the game's own GL layer, filling the view; the layer id and plugin id stay, so models, pictures and the live scene are the game's
                val glItem = remember(layer) { layer.copy(x = 0f, y = 0f, w = 0f, h = 0f, alpha = 1f, rotation = 0f) }
                GlItemLayer(glItem)
                // the outline of the selected object: its box in the world, drawn over the picture
                val outlined = selected?.let { shown.objects[it] }?.takeIf { it.visible }
                if (outlined != null) Canvas(Modifier.fillMaxSize()) {
                    @Suppress("UNUSED_VARIABLE") val redraw = camTick + tick + dragging
                    val fr = SceneFrame.of(cameraNow(), vw.toFloat() / vh)
                    val corners = StudioGizmo.boxCorners(ScenePreview.objectBox(outlined, cache)).map { StudioGizmo.project(fr, vw, vh, it) }
                    for (e in StudioGizmo.BOX_EDGES) {
                        val a = corners[e[0]] ?: continue
                        val b = corners[e[1]] ?: continue
                        drawLine(Color(0xFFF2A33A), Offset(a[0], a[1]), Offset(b[0], b[1]), strokeWidth = 1.5.dp.toPx())
                    }
                }
            } else bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.Low) }
            val handlesOf = selected?.let { shown.objects[it] }?.takeIf { it.visible && gizmosOn }
            if (handlesOf != null) {
                Canvas(Modifier.fillMaxSize()) {
                    @Suppress("UNUSED_VARIABLE") val redraw = camTick + tick + dragging   // read here so that the handles are drawn again when the picture changes
                    val frame = SceneFrame.of(cameraNow(), vw.toFloat() / vh)
                    val k = size.width / vw
                    val shade = Color(0xAA000000)
                    if (gizmoMode == StudioGizmo.MODE_ROTATE) {
                        // beta 61: three rings, one for each Euler angle
                        val rl = StudioGizmo.ringLayout(frame, vw, vh, handlesOf.pos, handlesOf.rot)
                        for (a in 0 until 3) {
                            val on = dragging == a
                            val pts = rl.rings[a]
                            for (i in 0 until pts.size - 1) {
                                val p = pts[i] ?: continue
                                val q = pts[i + 1] ?: continue
                                drawLine(shade, Offset(p[0] * k, p[1] * k), Offset(q[0] * k, q[1] * k), strokeWidth = (if (on) 6.dp else 4.5.dp).toPx(), cap = StrokeCap.Round)
                            }
                            for (i in 0 until pts.size - 1) {
                                val p = pts[i] ?: continue
                                val q = pts[i + 1] ?: continue
                                drawLine(AXIS_COLORS[a], Offset(p[0] * k, p[1] * k), Offset(q[0] * k, q[1] * k), strokeWidth = (if (on) 3.5.dp else 2.5.dp).toPx(), cap = StrokeCap.Round)
                            }
                        }
                        return@Canvas
                    }
                    val scaleMode = gizmoMode == StudioGizmo.MODE_SCALE
                    val lay = if (scaleMode) StudioGizmo.layout(frame, vw, vh, handlesOf.pos, axes = StudioGizmo.localAxes(handlesOf.rot))
                              else StudioGizmo.layout(frame, vw, vh, handlesOf.pos)
                    val c = lay.centre ?: return@Canvas
                    val cc = Offset(c[0] * k, c[1] * k)
                    for (a in 0 until 3) {
                        val t = lay.tips[a] ?: continue
                        val tp = Offset(t[0] * k, t[1] * k)
                        val on = dragging == a
                        drawLine(shade, cc, tp, strokeWidth = (if (on) 7.dp else 5.dp).toPx(), cap = StrokeCap.Round)
                        drawLine(AXIS_COLORS[a], cc, tp, strokeWidth = (if (on) 4.dp else 3.dp).toPx(), cap = StrokeCap.Round)
                        if (scaleMode) {
                            // a square at the end of the arrow, like Unity's scale handle
                            val hs = (if (on) 9.dp else 7.dp).toPx()
                            drawRect(shade, Offset(tp.x - hs - 1.5f, tp.y - hs - 1.5f), Size(2f * hs + 3f, 2f * hs + 3f))
                            drawRect(AXIS_COLORS[a], Offset(tp.x - hs, tp.y - hs), Size(2f * hs, 2f * hs))
                        } else {
                            drawCircle(shade, (if (on) 11.dp else 9.dp).toPx(), tp)
                            drawCircle(AXIS_COLORS[a], (if (on) 9.dp else 7.dp).toPx(), tp)
                        }
                    }
                    val sq = (if (dragging == StudioGizmo.FLOOR) 11.dp else 9.dp).toPx()
                    drawRect(shade, Offset(cc.x - sq - 1.5f, cc.y - sq - 1.5f), Size(2f * sq + 3f, 2f * sq + 3f))
                    drawRect(Color.White, Offset(cc.x - sq, cc.y - sq), Size(2f * sq, 2f * sq))
                }
            }
            if (real && !useSceneCamera && freeCam) {
                Row(Modifier.align(Alignment.BottomStart).padding(12.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StudioJoystick(onStick = { x, y -> stickX = x; stickY = y })
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudioHoldButton(up = true) { on -> stickUp = if (on) 1f else 0f }
                        StudioHoldButton(up = false) { on -> stickUp = if (on) -1f else 0f }
                    }
                }
            }
            // beta 62: a model being dragged in from the Project panel: a marker where it will land and its name
            val dragging62 = modelDrag
            val vb62 = viewBounds
            if (dragging62 != null && vb62 != null && vb62.contains(dragging62.second)) {
                val fx = dragging62.second.x - vb62.left
                val fy = dragging62.second.y - vb62.top
                Canvas(Modifier.fillMaxSize()) { drawCircle(Color(0x66F2A33A), 14.dp.toPx(), Offset(fx, fy)) }
                Box(
                    Modifier.offset { IntOffset(fx.toInt() - 40.dp.roundToPx(), fy.toInt() - 52.dp.roundToPx()) }
                        .background(Color(0xCC2C5D87), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp)
                ) { Text(dragging62.first.substringAfterLast('/'), color = Color.White, fontSize = 12.sp, maxLines = 1) }
            }
            // the X: lets go of the selected object
            if (selected != null) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(10.dp).size(36.dp).clip(CircleShape).background(Color(0x99000000))
                        .clickable { selected = null; note = null },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.Close, tr("Deselect"), Modifier.size(20.dp), tint = Color.White) }
            }
            val f = frame
            Text(
                (if (real && StudioRuntime.playing) tr("playing") else if (real && studioOwned) tr("edit mode") else if (isLive()) tr("live") else tr("not running: first state")) + " · " + shown.objects.size + " " + tr("objects") +
                    (if (!real && f != null && f.drawn >= 0 && f.triangles > 45_000) " · " + tr("thinned out for speed") else ""),
                Modifier.align(Alignment.BottomEnd).padding(8.dp).background(Color(0x66000000), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                color = Color.White, style = MaterialTheme.typography.labelSmall
            )
        }
    }
    val inspectorUi: @Composable () -> Unit = {
        // ---- properties of the selected object
        val sel = selected?.let { shown.objects[it] }
        // animation files this model could take clips from: the plugin's other .glb / .gltf files
        val selModel = sel?.let { spec.models[it.model] }
        val animFiles = if (sel != null && selModel != null && editable && isGltfName(selModel.src))
            plugin.files.keys.filter { f -> isGltfName(f) && f != selModel.src && f !in selModel.anims }.sorted().take(40)
        else emptyList()
        if (sel != null) {
            PropertiesPanel(
                obj = sel, source = source, lua = lua, editable = editable, updateCode = updateCode,
                onUpdateCode = { updateCode = it }, note = note,
                clips = remember(tick, frame) { cache.clipsOf(sel.model).keys.toList() },
                extent = ScenePreview.bounds(shown, cache)?.let { b -> max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2])) } ?: 10f,
                onPatch = { p -> patch(p) },
                onWrite = { edit -> reportWrite(edit, sel.id) },
                docked = docked,
                animFiles = animFiles,
                onAddAnim = { f ->
                    val e = SceneSource.addAnim(sourceNow, sel.model, f, lua)
                    if (e != null) { onSourceEdit(e.source); note = tr("Added to models in the code (line {0}). Save & Run loads it, and its clips appear above.", e.line) }
                    else note = tr("The model «{0}» is not written as a plain entry of models: { … } in the code, so add anims: [\"{1}\"] to it yourself", sel.model, f)
                },
                onGoToLine = {
                    val ln = SceneSource.lineOf(source, sel.id, lua)
                    if (ln != null) onGoToLine(ln) else Toast.makeText(context, tr("«{0}» is not declared in the code as a plain object", sel.id), Toast.LENGTH_SHORT).show()
                }
            )
        } else {
            Text(tr("Nothing selected."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }

    }
    val explorerUi: @Composable (Boolean) -> Unit = { compact ->
        // ---- explorer: the objects, lights and camera of the scene
        if (!compact) Text(tr("Explorer"), style = MaterialTheme.typography.titleSmall)
        Column(if (compact) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainerHigh)) {
            ExplorerHeader(tr("Objects") + " (" + shown.objects.size + ")")
            shown.objects.values.take(80).forEach { o ->
                Row(
                    Modifier.fillMaxWidth().clickable { selected = o.id; note = null }.background(if (o.id == selected) cs.primaryContainer else Color.Transparent).padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val c = o.material.color
                    Box(Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(if (c != null) Color(c[0], c[1], c[2]) else cs.outline))
                    Text(o.id, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    if (!compact) Text(o.model, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    IconButton(onClick = { patch(mapOf("objects" to mapOf(o.id to mapOf("visible" to !o.visible)))) }, modifier = Modifier.size(28.dp)) {
                        Icon(if (o.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, tr("Show or hide"), Modifier.size(18.dp), tint = if (o.visible) cs.onSurface else cs.outline)
                    }
                }
            }
            if (shown.objects.size > 80) Text("… " + (shown.objects.size - 80) + " " + tr("more"), Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            if (!compact) {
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
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    val problems = remember(tick, frame) { cache.problemList() }
    if (docked) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (hierOpen) Column(Modifier.width(150.dp).fillMaxHeight().background(cs.surface)) {
                    StudioPanelTitle(tr("Hierarchy"))
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { explorerUi(true) }
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Row(
                        Modifier.fillMaxWidth().background(cs.surfaceContainerHigh).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        StudioDockTab(tr("Orbit view"), !useSceneCamera && !freeCam) {
                            useSceneCamera = false; freeCam = false; stickX = 0f; stickY = 0f; stickUp = 0f; camTick++
                        }
                        if (real) StudioDockTab(tr("Free fly"), !useSceneCamera && freeCam) { useSceneCamera = false; freeCam = true; camTick++ }
                        if (real && freeCam && !useSceneCamera) {
                            StudioDockTab("−", false) { if (speedLevel > 1) speedLevel-- }
                            Text(tr("Speed {0}", speedLevel), style = MaterialTheme.typography.labelSmall, color = cs.onSurface)
                            StudioDockTab("+", false) { if (speedLevel < FLY_SPEEDS.size) speedLevel++ }
                        }
                        StudioDockTab(tr("Plugin camera"), useSceneCamera) { useSceneCamera = true; camTick++ }
                        IconButton(onClick = {
                            holder.orbit = ScenePreview.frameAll(shown, cache, holder.orbit ?: ScenePreview.OrbitCamera())
                            useSceneCamera = false; camTick++
                        }, modifier = Modifier.size(32.dp)) { Icon(Icons.Rounded.CenterFocusStrong, tr("Frame all"), Modifier.size(18.dp)) }
                        StudioDockTab(tr("Move"), gizmoMode == StudioGizmo.MODE_MOVE) { gizmoMode = StudioGizmo.MODE_MOVE }
                        StudioDockTab(tr("Rotate"), gizmoMode == StudioGizmo.MODE_ROTATE) { gizmoMode = StudioGizmo.MODE_ROTATE }
                        StudioDockTab(tr("Scale"), gizmoMode == StudioGizmo.MODE_SCALE) { gizmoMode = StudioGizmo.MODE_SCALE }
                        StudioDockTab(tr("Gizmos"), gizmosOn) { gizmosOn = !gizmosOn }
                        StudioDockTab(tr("Snap to grid"), snapOn) { snapOn = !snapOn }
                        StudioDockTab(tr("Save scene"), false) { saveScene() }
                        if (sceneFile != null) {
                            Text(sceneFile.path, style = MaterialTheme.typography.labelSmall, color = cs.tertiary, maxLines = 1)
                            StudioDockTab(tr("Close file"), false) { onCloseSceneFile() }
                        }
                        if (layers.size > 1) layers.forEach { l -> StudioDockTab(l.id ?: "layer", l.id == layer.id) { onPickLayer(l.id) } }
                        Spacer(Modifier.width(12.dp))
                        StudioDockTab(tr("Hierarchy"), hierOpen) { hierOpen = !hierOpen }
                        StudioDockTab(tr("Inspector"), inspOpen) { inspOpen = !inspOpen }
                        StudioDockTab(tr("Project"), projOpen) { projOpen = !projOpen }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) { viewportUi(Modifier.fillMaxSize()) }
                }
                if (inspOpen) Column(Modifier.width(230.dp).fillMaxHeight().background(cs.surface)) {
                    StudioPanelTitle(tr("Inspector"))
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        inspectorUi()
                        problems.forEach { Text("⚠ $it", style = MaterialTheme.typography.bodySmall, color = cs.error) }
                    }
                }
            }
            if (projOpen) StudioProjectPanel(plugin, projectFiles, onOpenFile, onModelDrag = { path, root, phase ->
                when (phase) {
                    0, 1 -> modelDrag = path to root
                    2 -> { modelDrag = null; dropModel(path, root) }
                    else -> modelDrag = null
                }
            })
        }
    } else {
        cameraUi()
        viewportUi(Modifier.fillMaxWidth().aspectRatio(VIEW_W.toFloat() / VIEW_H))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = snapOn, onClick = { snapOn = !snapOn }, label = { Text(tr("Snap to grid")) })
            Text(
                tr("Select an object, then drag an arrow to move it along one axis or the white square to slide it over the floor. The code is updated when you let go."),
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
            )
        }
        Text(
            tr("Drag to turn, pinch to zoom, tap an object to select it. Pictures and shaders are not drawn here; this is a quick look at shapes, places and colours."),
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
        )
        problems.forEach { Text("⚠ $it", style = MaterialTheme.typography.bodySmall, color = cs.error) }
        inspectorUi()
        explorerUi(false)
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
    onPatch: (Map<String, Any?>) -> Unit, onWrite: (SceneSource.Edit?) -> Unit, onGoToLine: () -> Unit,
    animFiles: List<String> = emptyList(), onAddAnim: (String) -> Unit = {}, docked: Boolean = false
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
        if (docked) {
            // beta 56: number fields like the Unity Inspector (tap to type, drag the letter to scrub)
            NumberRows(tr("Position"), obj.pos, max(0.01f, range / 400f), { setVec("pos", it) }, { writeVec("pos", it) })
            NumberRows(tr("Rotation"), obj.rot, 0.5f, { setVec("rot", it) }, { writeVec("rot", it) })
            NumberRows(tr("Scale"), obj.scale, 0.01f, { setVec("scale", it) }, { writeVec("scale", it) })
        } else {
            VecRows(tr("Position"), obj.pos, -range, range, { setVec("pos", it) }, { writeVec("pos", it) })
            VecRows(tr("Rotation"), obj.rot, -180f, 180f, { setVec("rot", it) }, { writeVec("rot", it) })
            VecRows(tr("Scale"), obj.scale, 0.01f, max(5f, (obj.scale.maxOrNull() ?: 1f) * 2f), { setVec("scale", it) }, { writeVec("scale", it) })
        }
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
        if (animFiles.isNotEmpty()) {
            // clips from other files: written into the code as `anims: [...]` of the model, matched to the bones by name
            Text(tr("Add an animation from a file"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            Text(
                tr("The file needs the same bone names as this model (Mixamo: download the animation without skin). Import files in the Files tab first."),
                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (f in animFiles) AssistChip(onClick = { onAddAnim(f) }, label = { Text(f.substringAfterLast('/'), maxLines = 1) })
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

/** A row of three number fields, X Y Z in the axis colours of the move handles. */
@Composable
private fun NumberRows(label: String, v: FloatArray, step: Float, onChange: (FloatArray) -> Unit, onFinish: (FloatArray) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Text(label, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        listOf("X", "Y", "Z").forEachIndexed { axis, name ->
            StudioNumberField(
                name, AXIS_COLORS[axis], v[axis], step,
                onChange = { nv -> onChange(v.copyOf().also { it[axis] = nv }) },
                onFinish = { nv -> onFinish(v.copyOf().also { it[axis] = nv }) },
                modifier = Modifier.weight(1f)
            )
        }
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
