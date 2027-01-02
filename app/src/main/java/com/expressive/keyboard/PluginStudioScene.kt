package com.expressive.keyboard

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.ui.graphics.drawscope.Stroke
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
    // beta 66: a terrain painted in the Studio is read from memory until the plugin is updated
    StudioTerrain.text(p.id, path)?.let { return it.toByteArray(Charsets.UTF_8) }
    val raw = p.files[path] ?: return null
    return runCatching { android.util.Base64.decode(raw.substringAfter("base64,", raw), android.util.Base64.DEFAULT) }.getOrNull()
}

private fun readPluginText(p: KeyboardPlugin, path: String): String? = readPluginFile(p, path)?.toString(Charsets.UTF_8)

/**
 * beta 68: a file as the project has it now (a map or an entity saved in the Studio counts before Update plugin), with the map
 * moves not saved yet. Other files, and a plugin without project files, are read as installed.
 */
private fun readSceneText(p: KeyboardPlugin, project: (String) -> String?, path: String): String? {
    if (!WorldFiles.isWorldPath(path)) return readPluginText(p, path)
    val text = project(path) ?: readPluginText(p, path) ?: return null
    if (!WorldFiles.isMapPath(path)) return text
    return StudioMapEdits.apply(p.id, path, text) { e -> project(e) ?: readPluginText(p, e) }
}

/** beta 66: what a scene file links to (its map, its entities), looked up again from its text, so that writing it back keeps the links. */
private fun keepOf(plugin: KeyboardPlugin, f: StudioSceneFile?, project: (String) -> String?): SceneFile.Keep? =
    f?.let { SceneFile.load(it.path, it.text, { p -> readSceneText(plugin, project, p) }, ArrayList())?.keep }

/**
 * The text of the open scene file for [state]. The objects of its map are not in that text, so beta 68 notes first which of them
 * were moved, turned or resized (see [StudioMapEdits]); without that, writing the scene would put them back.
 */
private fun sceneFileTextOf(
    plugin: KeyboardPlugin, f: StudioSceneFile?, name: String, models: Map<String, SceneModelSpec>, state: SceneState,
    project: (String) -> String?, addSlots: Map<String, SceneMaterial> = emptyMap()
): String {
    val keep = keepOf(plugin, f, project)?.withSlots(addSlots)
    val link = keep?.mapLink
    if (link != null) {
        val read = { p: String -> readSceneText(plugin, project, p) }
        read(link)?.let { text ->
            val resolved = WorldFiles.resolve(WorldFiles.parseMap(link, text), read)
            StudioMapEdits.add(plugin.id, link, WorldFiles.moves(resolved, keep.mapIds) { id ->
                state.objects[id]?.let { Triple(it.pos, it.rot, it.scale) }
            })
        }
    }
    return SceneFile.toText(SceneFile.toMap(name, models, state, keep))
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
    onSaveProject: () -> Unit = {},
    onCloseSceneFile: () -> Unit = {},
    canSaveScene: Boolean = true,
    /** beta 68: the text of a file of the project as it is now in the Studio, or null. */
    projectText: (String) -> String? = { null },
    /** 12.2.0 beta 12: a panel on the right of the docked scene (the shader editor). The Hierarchy, Inspector and Project panels give way to it. */
    sidePanel: (@Composable () -> Unit)? = null,
    /** 12.3.0 beta 23: the simple editor: the scene, one toolbar and one side panel at a time. */
    simple: Boolean = false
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
            // beta 66: the file's map link and entity names are followed, so the Studio shows what the game will show
            val scene = SceneFile.load(f.path, f.text, { p -> readSceneText(plugin, projectText, p) }, problems)?.scene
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
            if (layer == null && sidePanel != null) {
                // 12.2.0 beta 12: no scene to show, but the shader editor is open
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(12.dp)) {
                        Text(
                            uiL(
                                "No 3D scene to show next to the shader. Open a scene file from the Files tab (one whose objects name the shader), or start the plugin.",
                                "Нет 3D-сцены рядом с шейдером. Откройте файл сцены во вкладке Files (с объектами, у которых указан шейдер) или запустите плагин."
                            ),
                            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
                        )
                    }
                    Box(Modifier.weight(1f).fillMaxHeight().background(cs.surface)) { sidePanel() }
                }
            } else if (layer == null) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp)) {
                    NoSceneForImport(plugin.id)
                    if (sceneFile != null) {
                        Text(sceneFile.path, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
                        fileProblems.forEach { Text("$it", style = MaterialTheme.typography.bodySmall, color = cs.error) }
                        KitSoftBtn(onClick = onCloseSceneFile) { Text(tr("Close the scene file")) }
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
                    sceneFile = sceneFile, onSceneFileText = onSceneFileText, onSaveSceneFile = onSaveSceneFile, onSaveProject = onSaveProject,
                    onCloseSceneFile = onCloseSceneFile, canSaveScene = canSaveScene, projectText = projectText,
                    sidePanel = sidePanel, simple = simple
                )
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (layer == null) {
            NoSceneForImport(plugin.id)
            if (sceneFile != null) {
                Text(sceneFile.path, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
                fileProblems.forEach { Text("$it", style = MaterialTheme.typography.bodySmall, color = cs.error) }
                KitSoftBtn(onClick = onCloseSceneFile) { Text(tr("Close the scene file")) }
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
                sceneFile = sceneFile, onSceneFileText = onSceneFileText, onSaveSceneFile = onSaveSceneFile, onSaveProject = onSaveProject,
                onCloseSceneFile = onCloseSceneFile, canSaveScene = canSaveScene, projectText = projectText
            )
        }
        FlatPreview(flat)
        ExplorerExtras(plugin, shaderLayers, flat, mono)
    }
}

/**
 * beta 10: a model was imported while the Scene tab has no scene to show. It is not added anywhere; this says so once and forgets it,
 * so the model does not jump into a scene that is opened much later. The model stays in models/ and can be dragged in from the Project panel.
 */
@Composable
private fun NoSceneForImport(pluginId: String) {
    if (!StudioAddModels.pending(pluginId)) return
    LaunchedEffect(Unit) {
        ScriptHost.log(pluginId, "import: no scene is open, so the model was not added to one")
        StudioAddModels.clear(pluginId)
    }
    Text(
        tr("The model was imported, but there is no scene open to put it in. Open a scene file (Save scene makes one), then drag the model from the Project panel."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error
    )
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
    onCloseSceneFile: () -> Unit = {}, onSaveProject: () -> Unit = {}, canSaveScene: Boolean = true, projectText: (String) -> String? = { null },
    sidePanel: (@Composable () -> Unit)? = null,
    simple: Boolean = false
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
    // 12.3.0 beta 45: Select mode (several objects at once)
    var multiOn by remember(layerKey) { mutableStateOf(false) }
    var boxOn by remember(layerKey) { mutableStateOf(false) }
    var marked by remember(layerKey) { mutableStateOf(emptySet<String>()) }
    var boxFrom by remember(layerKey) { mutableStateOf<Offset?>(null) }
    var boxTo by remember(layerKey) { mutableStateOf<Offset?>(null) }
    val groupUndo = remember(layerKey) { mutableStateListOf<Map<String, Any?>>() }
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
    // beta 66: the terrain brush (-1: off, else a Terrain.BRUSH_ number), its size in metres and its strength
    var brush by remember(layerKey) { mutableIntStateOf(-1) }
    var brushRadius by remember { mutableFloatStateOf(4f) }
    var brushStrength by remember { mutableFloatStateOf(0.4f) }
    val brushNow by rememberUpdatedState(brush)
    val brushRadiusNow by rememberUpdatedState(brushRadius)
    val brushStrengthNow by rememberUpdatedState(brushStrength)
    val inFileNow by rememberUpdatedState(sceneFile != null)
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
    // 12.2.0 beta 36: the Project strip starts closed (the Project tab opens it), so the scene gets its height; Full view hides every panel
    var projOpen by remember { mutableStateOf(false) }
    var fullView by remember { mutableStateOf(false) }
    var lookOpen by remember { mutableStateOf(false) }
    // which move handle a finger holds now (StudioGizmo.NONE when none): the handle is drawn bigger
    var dragging by remember(layerKey) { mutableIntStateOf(StudioGizmo.NONE) }
    // the finger handler below lives as long as the layer, so it reads the current values through these
    val shownNow by rememberUpdatedState(shown)
    // 12.3.0 beta 39: `shown` keeps the stored values (a child is relative to its parent); `world` is what is looked at
    val world = remember(shown) { SceneParents.view(shown) }
    val worldNow by rememberUpdatedState(world)
    var folded by remember(layerKey) { mutableStateOf(emptySet<String>()) }
    // 12.2.0 beta 37: the flicker warning. Surfaces in the same place flicker; the scene is checked off the main thread, at most every 1.5 s, and
    // only when it changed. The last result is also what the MCP tool scene_flicker reads.
    val tickNow by rememberUpdatedState(tick)
    var flicker by remember(layerKey) { mutableStateOf<SceneFlicker.Report?>(null) }
    var flickOpen by remember(layerKey) { mutableStateOf(false) }
    LaunchedEffect(layerKey) {
        var seen = -1
        while (true) {
            val t = tickNow
            var took = 0L
            if (t != seen) {
                seen = t
                val snap = worldNow
                val t0 = System.nanoTime()
                val rep = try { withContext(Dispatchers.Default) { SceneFlicker.analyze(snap, cache) } } catch (e: Exception) { null }
                took = (System.nanoTime() - t0) / 1_000_000L
                if (rep != null) {
                    flicker = rep
                    SceneFlickerBoard.set(plugin.id + (layer.id?.let { "/$it" } ?: ""), rep)
                }
            }
            delay(maxOf(1500L, took * 10L))
        }
    }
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

    // 12.3.0 beta 51: in a scene the game's code makes, changes to single objects are kept in studio/objects.json
    val sceneFileNow by rememberUpdatedState(sceneFile)
    var editsTick by remember(layerKey) { mutableIntStateOf(0) }
    var editsPending by remember(layerKey) { mutableStateOf(false) }
    fun editsKey(): String? = currentLayer.liveKey?.takeIf { sceneFileNow == null && canSaveScene }
    // 12.3.0 beta 52: world settings are shown at once and written after a pause, not on every step of a slider
    var worldPending by remember(layerKey) { mutableStateOf<Map<String, Any?>?>(null) }
    var worldTick by remember(layerKey) { mutableIntStateOf(0) }
    fun writeWorld() {
        val w = worldPending ?: return
        worldPending = null
        onSaveSceneFile(SceneWorldFile.PATH, SceneWorldFile.encode(w))
    }
    LaunchedEffect(worldTick) { if (worldTick > 0) { delay(400); writeWorld() } }
    fun writeEdits() {
        writeWorld()
        if (!editsPending) return
        editsPending = false
        onSaveSceneFile(SceneEdits.PATH, SceneEdits.encode(plugin.id))
    }
    fun editsChanged() { editsPending = true; editsTick++ }
    // written a moment after the last change, not on every step of a drag
    LaunchedEffect(editsTick) { if (editsTick > 0) { delay(300); writeEdits() } }
    DisposableEffect(layerKey) { onDispose { writeEdits() } }

    fun isLive(): Boolean { val k = currentLayer.liveKey; return k != null && SceneStore.has(k) }

    // beta 56: the real renderer reads the scene from the live store. When the plugin is not running the Studio makes the scene
    // itself (from its first state) and drops it again when it closes, unless the plugin has taken it over by then
    var studioOwned by remember(layerKey) { mutableStateOf(false) }
    if (real) {
        DisposableEffect(layerKey) {
            val k = currentLayer.liveKey
            val app = context.applicationContext
            for (f in SceneFiles.readable(plugin.files.keys)) GlTextureFiles.register(app, plugin, f)
            // beta 66: terrains the Studio holds (new, or painted since the plugin was updated) win over the installed files
            for ((tp, tt) in StudioTerrain.pending(plugin.id)) GlTextureFiles.registerBytes(plugin.id, tp, tt.toByteArray(Charsets.UTF_8))
            // 12.2.0 beta 12: shader files the editor has changed win over the installed ones too
            for ((sp, st) in StudioShaders.pending(plugin.id)) GlTextureFiles.registerBytes(plugin.id, sp, st.toByteArray(Charsets.UTF_8))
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
        else (holder.orbit ?: ScenePreview.frameAll(worldNow, cache).also { holder.orbit = it }).toCamera()

    /** Tells what happened to the code after an edit: where it was written, or why it was not. */
    fun reportWrite(edit: SceneSource.Edit?, id: String) {
        if (edit != null) { onSourceEditNow(edit.source); note = tr("Written to line {0} of the code. Save & Run keeps it.", edit.line) }
        else if (editsKey() != null) note = uiL("Kept. Press Save to use it in the game.", "Запомнено. Нажмите «Сохранить», чтобы это было в игре.")
        else note = if (SceneSource.lineOf(sourceNow, id, lua) == null)
            tr("«{0}» is not written as a plain {1} in the code (made by a loop or a formula?), so the change is live only", id, "{ id: \"…\" }")
        else tr("That value in the code is a formula, not plain numbers, so the change is live only")
    }

    /** A finger let go of a move handle: the new position goes into the code, like a slider's does. */
    fun finishDrag(id: String, field: String, v: FloatArray) {
        if (updateCodeNow && editableNow) reportWrite(SceneSource.setVec3(sourceNow, id, field, v, lua), id)
        else note = if (editsKey() != null) uiL("Kept. Press Save to use it in the game.", "Запомнено. Нажмите «Сохранить», чтобы это было в игре.") else null
    }

    fun refresh() {
        val k = currentLayer.liveKey
        if (k != null && SceneStore.has(k)) {
            val s = SceneStore.read(k, currentSpec, holder.snap, resolve = false)
            if (s !== holder.snap) { holder.snap = s; shown = s.state; tick++ }
        } else {
            shown = local.copy().also { c -> SceneWorld.of(plugin.id)?.let { c.apply(it) } }; tick++
        }
    }
    // 12.3.0 beta 51: a scene that is not running shows the kept world settings too
    LaunchedEffect(layerKey) { delay(200); refresh() }

    // 12.2.0 beta 66: Reset scene (toolbar) puts the scene back to its first state, e.g. after a game left its progress in it
    val resetTickNow = StudioRuntime.resetTick
    var lastReset by remember { mutableIntStateOf(StudioRuntime.resetTick) }
    LaunchedEffect(resetTickNow) {
        if (resetTickNow == lastReset) return@LaunchedEffect
        lastReset = resetTickNow
        val k = currentLayer.liveKey
        if (k != null) GlSupport.resetScene(k, currentSpec)
        holder.snap = null
        selected = null
        marked = emptySet()
        groupUndo.clear()
        refresh()
    }

    /** Changes the live scene (what the keyboard draws) or, when the scene is not running, the preview's own copy. */
    fun patch(p: Map<String, Any?>) {
        val k = currentLayer.liveKey
        val keptIn = editsKey()
        val changes = p["objects"] as? Map<*, *>
        if (keptIn != null && changes != null) {
            // the project's file may be newer than what is in memory (a game restarted with the installed one)
            if (!editsPending) SceneEdits.load(plugin.id, projectText(SceneEdits.PATH))
            // recorded before the scene changes: the game's own value is needed
            for ((id, v) in changes) {
                val name = id.toString()
                SceneEdits.record(keptIn, name, SceneStore.objectNow(keptIn, name) ?: local.objects[name], v, SceneStore.runOf(keptIn, name))
            }
            editsChanged()
        }
        // the last snapshot is kept: only the objects this patch touched are copied, not the whole scene
        if (k != null && SceneStore.has(k)) GlSupport.patchScene(k, p) else local.apply(p)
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
        val box = ScenePreview.bounds(worldNow, cache)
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
            if (!writeCode) { note = if (sceneFile != null) tr("Added «{0}». Save scene keeps it.", id) else uiL("Added. Press Save to use it in the game.", "Добавлено. Нажмите «Сохранить», чтобы это было в игре."); return }
            val e = SceneSource.addObject(sourceNow, id, known, pos, lua)
            if (e != null) {
                editsKey()?.let { SceneEdits.forget(it, id); editsChanged() }   // the code makes it now
                onSourceEditNow(e.source); note = tr("Added «{0}» to the scene and to the code (line {1}). Save & Run keeps it.", id, e.line)
            }
            else note = tr("Added «{0}» to the scene (live only): the code has no plain list of objects to put it in.", id)
            return
        }
        // beta 63: in a scene file the model and the object are written into the file's text, and the Studio opens that text again
        if (sceneFile != null) {
            var fileKey = name
            var fk = 2
            while (currentSpec.models.containsKey(fileKey)) { fileKey = name + fk; fk++ }
            val models = LinkedHashMap(currentSpec.models)
            models[fileKey] = SceneModelSpec(path, null, "none", 0f, 1f)
            val st = shownNow.copy()
            st.objects[id] = SceneObject(id, fileKey).also { it.pos = pos }
            onSceneFileText(sceneFileTextOf(plugin, sceneFile, SceneFile.nameOf(sceneFile.path), models, st, projectText))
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

    // beta 10: a model that was just imported is put into the scene, one at a time, in the middle of the view. The message of dropModel
    // (or "added") goes into the Log tab
    val importNext = StudioAddModels.next(plugin.id)
    val importReady = viewBounds?.let { it.width >= 1f && it.height >= 1f } == true
    LaunchedEffect(importNext, importReady) {
        val p = importNext ?: return@LaunchedEffect
        val b = viewBounds ?: return@LaunchedEffect
        if (b.width < 1f || b.height < 1f) return@LaunchedEffect
        StudioAddModels.done(plugin.id, p)
        note = null
        dropModel(p, b.center)
        ScriptHost.log(plugin.id, "import: " + p + ": " + (note ?: if (sceneFile != null) "added to the scene file" else "done"))
    }

    /** beta 66: the terrain file an object draws, or null when its model is not a terrain. */
    fun terrainPathOf(o: SceneObject): String? = currentSpec.models[o.model]?.src?.takeIf { Terrain.isTerrainPath(it) }

    /** beta 66: the terrain of [path] kept in memory (read from the plugin the first time). */
    fun terrainData(path: String): Terrain.Data? = StudioTerrain.working(plugin.id, path) { p -> readPluginText(plugin, p) }

    /** beta 66: shows a changed terrain at once: the renderer reads the new heights from memory. */
    fun pushTerrain(path: String, d: Terrain.Data) {
        val text = StudioTerrain.put(plugin.id, path, d)
        DugTerrain.forget(plugin.id, path)
        GlTextureFiles.registerBytes(plugin.id, path, text.toByteArray(Charsets.UTF_8))
        GlSupport.liveVersion++
    }

    /** beta 66: where the ray through the view point (px, py) meets the nearest terrain of the scene, in the world, or null. */
    fun terrainWorldHit(px: Float, py: Float): FloatArray? {
        val w = vwNow
        val h = vhNow
        val ray = StudioGizmo.ray(SceneFrame.of(cameraNow(), w.toFloat() / h), w, h, px, py)
        var best: FloatArray? = null
        var bestD = Float.MAX_VALUE
        for (o in worldNow.objects.values) {
            if (!o.visible) continue
            val tp = terrainPathOf(o) ?: continue
            val d = terrainData(tp) ?: continue
            val sx = o.scale[0].takeIf { it > 0.0001f } ?: 1f
            val sy = o.scale[1].takeIf { it > 0.0001f } ?: 1f
            val sz = o.scale[2].takeIf { it > 0.0001f } ?: 1f
            val lo = floatArrayOf((ray[0][0] - o.pos[0]) / sx, (ray[0][1] - o.pos[1]) / sy, (ray[0][2] - o.pos[2]) / sz)
            val ld = floatArrayOf(ray[1][0] / sx, ray[1][1] / sy, ray[1][2] / sz)
            val hit = Terrain.raycast(d, lo, ld) ?: continue
            val world = floatArrayOf(hit[0] * sx + o.pos[0], hit[1] * sy + o.pos[1], hit[2] * sz + o.pos[2])
            val dist = (world[0] - ray[0][0]) * (world[0] - ray[0][0]) + (world[1] - ray[0][1]) * (world[1] - ray[0][1]) + (world[2] - ray[0][2]) * (world[2] - ray[0][2])
            if (dist < bestD) { bestD = dist; best = world }
        }
        return best
    }

    /**
     * beta 66: a new terrain: its file is written into the plugin's files, and it is added to the open scene file as a model and an
     * object. A terrain lives in a scene file, so one has to be open.
     */
    fun addTerrain(label: String, d: Terrain.Data) {
        val sf = sceneFile
        if (sf == null) { note = tr("A terrain is kept with a scene file. Open one first (Save scene makes one)."); return }
        val path = Terrain.freePath(label.lowercase(), projectFiles)
        val text = StudioTerrain.put(plugin.id, path, d)
        DugTerrain.forget(plugin.id, path)
        GlTextureFiles.registerBytes(plugin.id, path, text.toByteArray(Charsets.UTF_8))
        onSaveSceneFile(path, text)
        val base = Terrain.nameOf(path).replace(Regex("[^A-Za-z0-9_.-]"), "_").ifEmpty { "terrain" }
        var key = base
        var k = 2
        while (currentSpec.models.containsKey(key)) { key = base + k; k++ }
        var n = 1
        while (shownNow.objects.containsKey(base + n)) n++
        val id = base + n
        val models = LinkedHashMap(currentSpec.models)
        models[key] = SceneModelSpec(path, null, "none", 0f, 1f)
        val st = shownNow.copy()
        st.objects[id] = SceneObject(id, key)
        onSceneFileText(sceneFileTextOf(plugin, sf, SceneFile.nameOf(sf.path), models, st, projectText))
        pendingSelect = id
        note = tr("Made the terrain «{0}» ({1} m). Pick a brush to paint it; Save scene keeps it, Update plugin installs it.", id, d.sizeX.toInt())
    }

    fun createTerrain(shape: Int, size: Float, res: Int, height: Float, stretch: Boolean = false) {
        val label = listOf("Hills", "Flat", "Island", "Valley").getOrElse(shape) { "Terrain" }
        val d = Terrain.create(label, size, res, height, 0.5f, (System.nanoTime() and 0x7FFFFFFFL).toInt(), shape)
        d.uvStretch = stretch
        addTerrain(label, d)
    }

    /**
     * 12.2.0 beta 31: a terrain from a height map picture (black is the ground level, white is [height] metres high). The picture is made smaller
     * when it is bigger than 1024 pixels on a side. It is added to the open scene file like a terrain from [createTerrain].
     */
    fun importTerrain(bytes: ByteArray, fileName: String, size: Float, res: Int, height: Float, stretch: Boolean) {
        if (sceneFile == null) { note = tr("A terrain is kept with a scene file. Open one first (Save scene makes one)."); return }
        val pic = try { HeightMapDecoder.decode(bytes) } catch (e: Exception) { null }
        if (pic == null) { note = tr("That file could not be read as a picture (.png, .jpg or .webp)."); return }
        val label = fileName.substringBeforeLast('.').ifBlank { "Heightmap" }
        addTerrain(label, TerrainImport.fromPicture(pic, label, size, size, res, 0f, height, false, 1, stretch))
    }


    /** The world settings as a patch names them. */
    fun worldMap(fog: SceneFog?, render: SceneRender): Map<String, Any?> {
        val skybox: Any = if (render.skybox) mapOf("top" to render.skyTop, "horizon" to render.skyHorizon, "bottom" to render.skyBottom, "sun" to render.skySun) else false
        val shadows: Any = if (render.shadows) mapOf("strength" to render.shadowStrength, "size" to render.shadowSize, "area" to render.shadowArea, "baked" to render.shadowBaked, "center" to render.shadowCenter) else false
        val gi: Any = if (render.gi) mapOf("sky" to render.sky, "ground" to render.ground) else false
        val ao: Any = if (render.ao) mapOf("strength" to render.aoStrength, "ground" to render.aoGround, "height" to render.aoHeight) else false
        val bloom: Any = if (render.bloom > 0) mapOf("level" to render.bloom, "strength" to render.bloomStrength, "threshold" to render.bloomThreshold) else false
        return mapOf(
            "fog" to fog?.toMap(), "tonemap" to render.tonemapName, "exposure" to render.exposure,
            "lighting" to render.lightingName, "rim" to render.rim, "shadowFilter" to render.shadowFilterName,
            "fogSun" to render.fogSun, "fogSky" to render.fogSky, "timeOfDay" to render.timeOfDay,
            "dropShadows" to render.dropShadowName, "dropShadowStrength" to render.dropShadowStrength, "shadowFloor" to render.shadowFloor,
            "contactShading" to render.contact, "edgeShine" to render.edgeShine, "skybox" to skybox, "look" to render.look.toValue(),
            "quality" to render.quality, "shadows" to shadows, "gi" to gi, "ao" to ao, "bloom" to bloom,
            "drawDistance" to render.drawDistance, "motionBlur" to render.motionBlur, "lod" to render.lod, "autoQuality" to render.autoQuality
        )
    }

    /** Takes the kept object changes off this scene. */
    fun dropEdits() {
        val k = currentLayer.liveKey ?: return
        val back = SceneStore.peek(k)?.let { SceneEdits.undo(k, it) }.orEmpty()
        SceneEdits.clear(k)
        SceneStore.forgetRuns(k)
        if (back.isNotEmpty()) GlSupport.patchScene(k, mapOf("objects" to back))
        holder.snap = null
        refresh()
        editsChanged()
    }

    fun keptWorld(): Map<String, Any?> = worldPending ?: SceneWorldFile.decode(projectText(SceneWorldFile.PATH)).orEmpty()

    /** Writes studio/world.json (an empty map clears it) and shows it at once. */
    fun keepWorld(world: Map<String, Any?>) {
        worldPending = world
        worldTick++
        if (SceneWorld.set(plugin.id, world)) GlSupport.touchScenes(plugin.id)
    }

    /**
     * beta 67: fog and sky. In an open scene file they are written into the file text. In a running scene, 12.3.0 beta 51 keeps what was
     * changed in studio/world.json, which wins over the game's code.
     */
    fun setEnvironment(fog: SceneFog?, render: SceneRender) {
        val before = worldMap(shown.fog, shown.render)
        // "off" is written as false: a null would not survive the file
        val changed = worldMap(fog, render).filter { before[it.key] != it.value }.mapValues { it.value ?: false }
        val sf = sceneFile
        if (sf != null) {
            val st = shownNow.copy()
            st.fog = fog
            st.render = render
            onSceneFileText(sceneFileTextOf(plugin, sf, SceneFile.nameOf(sf.path), currentSpec.models, st, projectText))
            val kept = keptWorld()
            if (kept.keys.any { it in changed }) keepWorld(kept.filterKeys { it !in changed })
            note = tr("Changed in the scene file text. Save scene keeps it.")
        } else if (canSaveScene) {
            if (changed.isEmpty()) return
            keepWorld(keptWorld() + changed)
            refresh()
            note = tr("World settings changed. Press Save to keep them in the game.")
        } else {
            patch(worldMap(fog, render))
            note = tr("Changed live only. Save scene keeps it in a scene file.")
        }
        if (SafeGraphics.isOn(plugin.id)) note = uiL("Safe graphics is on, so heavy effects stay off. Turn it off on the project page.", "Включена безопасная графика: тяжёлые эффекты выключены. Отключите её на странице проекта.")
    }

    /** A fixed 2.5D view: a narrow lens looking down at the middle of the scene from one corner. */
    fun isoCamera() {
        val box = ScenePreview.bounds(worldNow, cache)
        val cx = box?.let { (it[0] + it[3]) / 2f } ?: 0f
        val cy = box?.let { (it[1] + it[4]) / 2f } ?: 0f
        val cz = box?.let { (it[2] + it[5]) / 2f } ?: 0f
        val extent = box?.let { maxOf(it[3] - it[0], it[4] - it[1], it[5] - it[2]) } ?: 10f
        val d = (extent * 2.8f).coerceIn(8f, 2000f)
        val cam = mapOf(
            "pos" to listOf(cx + d * 0.579f, cy + d * 0.574f, cz + d * 0.579f),
            "target" to listOf(cx, cy, cz), "fov" to 25f, "far" to d * 3f
        )
        val sf = sceneFile
        if (sf != null) {
            val st = shownNow.copy()
            st.camera.apply(cam)
            onSceneFileText(sceneFileTextOf(plugin, sf, SceneFile.nameOf(sf.path), currentSpec.models, st, projectText))
            note = tr("2.5D camera set. Save scene keeps it.")
        } else {
            patch(mapOf("camera" to cam))
            note = tr("2.5D camera set (live only).")
        }
    }

    /** beta 66: puts an item of the object library where the camera looks (on the terrain when there is one). */
    fun placeLibrary(item: ObjectLibrary.Item) {
        val w = vwNow
        val h = vhNow
        val fr = SceneFrame.of(cameraNow(), w.toFloat() / h)
        val box = ScenePreview.bounds(worldNow, cache)
        val floorY = box?.get(1) ?: 0f
        val at = terrainWorldHit(w / 2f, h * 0.6f)
            ?: StudioGizmo.floorPoint(fr, w, h, floorY, w / 2f, h * 0.6f)?.let { floatArrayOf(it[0], floorY, it[2]) }
            ?: floatArrayOf(0f, floorY, 0f)
        val base = ObjectLibrary.freeBase(item) { shownNow.objects.containsKey(it) || SceneSource.lineOf(sourceNow, it, lua) != null }
        val placed = ObjectLibrary.place(item, base, at)
        val sf = sceneFile
        if (sf != null) {
            val st = shownNow.copy()
            for ((oid, f) in placed) st.objects[oid] = SceneObject(oid, f["model"] as String).also { it.apply(f) }
            onSceneFileText(sceneFileTextOf(plugin, sf, SceneFile.nameOf(sf.path), currentSpec.models, st, projectText))
            note = tr("Added «{0}». Save scene keeps it.", base)
        } else {
            patch(mapOf("objects" to placed))
            note = uiL("Added. Press Save to use it in the game.", "Добавлено. Нажмите «Сохранить», чтобы это было в игре.")
        }
        pendingSelect = base + "_1"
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
        val st = worldNow
        val result = StudioRenderGate.run {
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
        val text = sceneFileTextOf(plugin, sceneFile, SceneFile.nameOf(target), currentSpec.models, shownNow, projectText)
        note = onSaveSceneFile(target, text)
        // beta 68: the moved objects of the linked map go into the map file
        for (mp in StudioMapEdits.paths(plugin.id)) {
            val map = readSceneText(plugin, projectText, mp) ?: continue
            onSaveSceneFile(mp, map)
            if (projectText(mp) == map) {
                StudioMapEdits.saved(plugin.id, mp)
                note = tr("Saved the scene and the moved objects in {0}. Update plugin keeps them.", mp)
            } else note = tr("Could not save the moved objects into {0}.", mp)
        }
        if (sceneFile == null) savedAs = target
        writeEdits()
        // 12.3.0 beta 51: one press saves the plugin too
        onSaveProject()
    }

    // ---- 12.2.0 beta 6, Textures: a picture on the selected object, and material slots of the scene file
    val sceneKeep = remember(sceneFile?.text) { keepOf(plugin, sceneFile, projectText) }

    /** A picture on an object: a picture of the project, "" for no picture, null for the model's own picture again. Save scene keeps it. */
    fun applyTexture(id: String, path: String?) {
        var known = true
        if (!path.isNullOrEmpty()) known = GlTextureFiles.register(context.applicationContext, plugin, path)
        patch(mapOf("objects" to mapOf(id to mapOf("material" to mapOf("texture" to path)))))
        val what = when { path == null -> tr("the model's own picture"); path.isEmpty() -> tr("no picture"); else -> path }
        note = if (known) tr("«{0}» has {1}. Save scene keeps it.", id, what)
        else tr("«{0}» has {1}. The picture is new: Update plugin installs it, then the scene shows it. Save scene keeps the choice.", id, what)
        ScriptHost.log(plugin.id, "texture: $id <- ${path ?: "(model's own)"}")
    }

    /** The object takes the values of the slot [name] and keeps the name. */
    fun useSlot(id: String, name: String) {
        val sf = sceneFile
        val slot = sceneKeep?.slots?.get(name)
        if (sf == null || slot == null) { note = tr("Material slots are kept in a scene file. Open one first (Save scene makes one)."); return }
        if (sceneKeep?.mapIds?.contains(id) == true) { note = tr("«{0}» comes from the map file. A slot can only be given to an object the scene file lists itself.", id); return }
        val st = shownNow.copy()
        val o = st.objects[id] ?: return
        o.material = slot.copy().also { it.slot = name }
        onSceneFileText(sceneFileTextOf(plugin, sf, SceneFile.nameOf(sf.path), currentSpec.models, st, projectText))
        note = tr("«{0}» uses the slot «{1}». Save scene keeps it.", id, name)
        ScriptHost.log(plugin.id, "texture: $id uses slot $name")
    }

    /** The material of the object becomes the slot [raw] (a new one, or a changed one: the objects that use it change too). */
    fun makeSlot(id: String, raw: String) {
        val sf = sceneFile
        val keep = sceneKeep
        if (sf == null || keep == null) { note = tr("Material slots are kept in a scene file. Open one first (Save scene makes one)."); return }
        val name = raw.trim()
        if (!SceneMaterials.slotNameOk(name)) { note = tr("A slot name uses letters, digits, _ and - only (up to 40)."); return }
        if (keep.mapIds.contains(id)) { note = tr("«{0}» comes from the map file. A slot can only be made from an object the scene file lists itself.", id); return }
        if (name !in keep.slots && keep.slots.size >= SceneMaterials.MAX_SLOTS) { note = tr("A scene file holds at most {0} slots.", SceneMaterials.MAX_SLOTS); return }
        val st = shownNow.copy()
        val o = st.objects[id] ?: return
        val values = o.material.copy().also { it.slot = null }
        for ((k, x) in st.objects) if (k == id || x.material.slot == name) x.material = values.copy().also { it.slot = name }
        onSceneFileText(sceneFileTextOf(plugin, sf, SceneFile.nameOf(sf.path), currentSpec.models, st, projectText, mapOf(name to values)))
        note = tr("Saved the material of «{0}» as the slot «{1}». Save scene keeps it.", id, name)
        ScriptHost.log(plugin.id, "texture: slot $name made from $id")
    }

    LaunchedEffect(tick) {
        val p = pendingSelect
        if (p != null && shown.objects[p] != null) { selected = p; pendingSelect = null }
        if (selected != null && shown.objects[selected!!] == null) selected = null
    }

    /** The object under a finger on the real picture: a ray from the camera through the point against the boxes of the visible objects. */
    // ---- 12.3.0 beta 45: Select mode
    /** How far the object reaches from its own position along +X, +Y, +Z: the handles start there. */
    fun clearOf(o: SceneObject): FloatArray {
        val b = ScenePreview.objectBox(o, cache)
        return FloatArray(3) { maxOf(0f, b[3 + it] - o.pos[it]) }
    }

    fun toggleMulti() {
        if (multiOn) { multiOn = false; boxOn = false; marked = emptySet(); boxFrom = null; boxTo = null }
        else { multiOn = true; marked = listOfNotNull(selected).toSet() }
    }

    /** A tap on an object (in the picture or the list): picks it, or in Select mode adds and removes it. */
    fun tapped(id: String?) {
        note = null
        if (!multiOn) { selected = id; return }
        if (id == null) return
        marked = if (id in marked) marked - id else marked + id
        selected = if (id in marked) id else marked.lastOrNull()
    }

    /** The marked objects that do not hang on another marked one: moving these moves them all. */
    fun rootsOf(ids: Set<String>): List<String> = ids.filter { x ->
        var up = shownNow.objects[x]?.parent
        var hops = 0
        while (up != null && up !in ids && hops++ < 64) up = shownNow.objects[up]?.parent
        shownNow.objects.containsKey(x) && (up == null || up !in ids)
    }

    /** Everything visible whose middle is inside the dragged rectangle (view pixels). The ground is left out. */
    fun selectBox(a: Offset, b: Offset) {
        val vs = viewSizeNow
        if (vs.width <= 1 || vs.height <= 1) return
        val w = vwNow
        val h = vhNow
        val fr = SceneFrame.of(cameraNow(), w.toFloat() / h)
        val xs = minOf(a.x, b.x) * w / vs.width..maxOf(a.x, b.x) * w / vs.width
        val ys = minOf(a.y, b.y) * h / vs.height..maxOf(a.y, b.y) * h / vs.height
        val found = worldNow.objects.values.filter { o ->
            if (!o.visible || terrainPathOf(o) != null) return@filter false
            val box = ScenePreview.objectBox(o, cache)
            val p = StudioGizmo.project(fr, w, h, floatArrayOf((box[0] + box[3]) / 2f, (box[1] + box[4]) / 2f, (box[2] + box[5]) / 2f))
            p != null && p[0] in xs && p[1] in ys
        }.map { it.id }
        marked = marked + found
        selected = marked.lastOrNull()
    }

    fun deleteMarked() {
        val locked = sceneKeep?.mapIds
        val gone = marked.filter { shownNow.objects.containsKey(it) && locked?.contains(it) != true }.toSet()
        if (gone.isEmpty()) { note = uiL("Nothing to delete here. Map file objects are deleted in the map file.", "Удалять нечего. Объекты карты удаляются в файле карты."); return }
        val back = LinkedHashMap<String, Any?>()
        val changes = LinkedHashMap<String, Any?>()
        for (id in gone) { back[id] = LinkedHashMap(SceneFile.fieldsOf(shownNow.objects.getValue(id))); changes[id] = null }
        for (child in shownNow.objects.values) {
            val up = child.parent ?: continue
            if (up !in gone || child.id in gone) continue
            back[child.id] = mapOf("parent" to up, "pos" to child.pos.toList(), "rot" to child.rot.toList(), "scale" to child.scale.toList())
            changes[child.id] = SceneParents.reparent(shownNow.objects, child, null)
        }
        patch(mapOf("objects" to changes))
        groupUndo.add(back)
        marked = emptySet()
        selected = null
        note = uiL("Deleted ${gone.size}. Undo is on the Select bar; Save scene keeps it.", "Удалено: ${gone.size}. «Отменить» на панели выбора; «Сохранить сцену» сохранит.")
    }

    fun undoGroup() {
        if (groupUndo.isEmpty()) return
        patch(mapOf("objects" to groupUndo.removeAt(groupUndo.lastIndex)))
        note = uiL("Brought back.", "Возвращено.")
    }

    fun pickReal(x: Float, y: Float): String? {
        val w = vwNow
        val h = vhNow
        val ray = StudioGizmo.ray(SceneFrame.of(cameraNow(), w.toFloat() / h), w, h, x, y)
        val boxes = worldNow.objects.values.filter { it.visible }.map { it.id to ScenePreview.objectBox(it, cache) }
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
            val o = holder.orbit ?: ScenePreview.frameAll(worldNow, cache).also { holder.orbit = it }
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
                    KitChip(selected = l.id == layer.id, onClick = { onPickLayer(l.id) }, label = { Text(l.id ?: "layer") })
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            KitChip(selected = !useSceneCamera, onClick = { useSceneCamera = false; camTick++ }, label = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Icon(Icons.Rounded.ViewInAr, null, Modifier.size(16.dp)); Text(tr("Orbit view")) } })
            KitChip(selected = useSceneCamera, onClick = { useSceneCamera = true; camTick++ }, label = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Icon(Icons.Rounded.Videocam, null, Modifier.size(16.dp)); Text(tr("Plugin camera")) } })
            Spacer(Modifier.weight(1f))
            IconButton(onClick = {
                holder.orbit = ScenePreview.frameAll(world, cache, holder.orbit ?: ScenePreview.OrbitCamera())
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
                    fun orbit() = holder.orbit ?: ScenePreview.frameAll(worldNow, cache).also { holder.orbit = it }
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
                        if (real) { tapped(pickReal(off.x, off.y)); return@detectTapGestures }
                        val f = frame ?: return@detectTapGestures
                        val x = (off.x / viewSize.width * f.w).toInt()
                        val y = (off.y / viewSize.height * f.h).toInt()
                        tapped(f.pick(x, y))
                    }
                }
                // 12.3.0 beta 45, Box select: one finger draws a rectangle; two fingers are left to the camera
                .pointerInput(layerKey) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!multiOn || !boxOn || brushNow >= 0 || down.isConsumed) return@awaitEachGesture
                        var end = down.position
                        var drawing = false
                        while (true) {
                            val ev = awaitPointerEvent()
                            if (ev.changes.count { it.pressed } > 1) { boxFrom = null; boxTo = null; return@awaitEachGesture }
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            end = ch.position
                            if (!drawing && (end - down.position).getDistance() > viewConfiguration.touchSlop) drawing = true
                            if (drawing) { ch.consume(); boxFrom = down.position; boxTo = end }
                        }
                        boxFrom = null
                        boxTo = null
                        if (drawing) selectBox(down.position, end)
                    }
                }
                // the move handles: a finger that goes down on an arrow of the selected object drags the object. This is the inner
                // modifier, so it sees the touch first; when it takes it, turning and tapping above do not start.
                .pointerInput(layerKey) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!gizmosNow || brushNow >= 0) return@awaitEachGesture
                        val id = selectedNow ?: return@awaitEachGesture
                        val obj = worldNow.objects[id] ?: return@awaitEachGesture
                        val parentId = shownNow.objects[id]?.parent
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
                            StudioGizmo.MODE_ROTATE -> StudioGizmo.hitRing(StudioGizmo.ringLayout(fr, w, h, obj.pos, obj.rot, minRadius = clearOf(obj).max()), fromX, fromY)
                            StudioGizmo.MODE_SCALE -> StudioGizmo.hit(StudioGizmo.layout(fr, w, h, obj.pos, axes = axes, clear = clearOf(obj)), fromX, fromY)
                            else -> StudioGizmo.hit(StudioGizmo.layout(fr, w, h, obj.pos, clear = clearOf(obj)), fromX, fromY)
                        }
                        if (handle == StudioGizmo.NONE) return@awaitEachGesture
                        down.consume()
                        val field = when (mode) { StudioGizmo.MODE_ROTATE -> "rot"; StudioGizmo.MODE_SCALE -> "scale"; else -> "pos" }
                        val start = when (mode) { StudioGizmo.MODE_ROTATE -> obj.rot; StudioGizmo.MODE_SCALE -> obj.scale; else -> obj.pos }.copyOf()
                        val armLen = StudioGizmo.layout(fr, w, h, obj.pos, axes = axes).worldLength
                        val origin = obj.pos.copyOf()
                        val rotNow = obj.rot.copyOf()
                        var last = start
                        var stored = start
                        val extent = ScenePreview.bounds(worldNow, cache)?.let { b -> max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2])) } ?: 10f
                        val step = if (!snapNow) 0f else when (mode) { StudioGizmo.MODE_ROTATE -> 15f; StudioGizmo.MODE_SCALE -> 0.1f; else -> StudioGizmo.niceStep(extent) }
                        // 12.3.0 beta 45: moving one marked object moves all of them
                        val group = if (mode == StudioGizmo.MODE_MOVE && multiOn && id in marked && marked.size > 1) rootsOf(marked) else emptyList()
                        val groupFrom = group.mapNotNull { r -> worldNow.objects[r]?.pos?.let { r to it.copyOf() } }.toMap()
                        val groupBefore: Map<String, Any?> = group.mapNotNull { r -> shownNow.objects[r]?.pos?.let { r to mapOf("pos" to it.toList()) } }.toMap()
                        val groupNow = LinkedHashMap<String, FloatArray>()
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
                                    if (group.isEmpty()) {
                                        stored = SceneParents.toLocal(shownNow.objects, parentId, field, np)
                                        patch(mapOf("objects" to mapOf(id to mapOf(field to stored.toList()))))
                                    } else {
                                        val changes = LinkedHashMap<String, Any?>()
                                        for ((r, p) in groupFrom) {
                                            val to = floatArrayOf(p[0] + np[0] - origin[0], p[1] + np[1] - origin[1], p[2] + np[2] - origin[2])
                                            val local = SceneParents.toLocal(shownNow.objects, shownNow.objects[r]?.parent, "pos", to)
                                            groupNow[r] = local
                                            changes[r] = mapOf("pos" to local.toList())
                                        }
                                        patch(mapOf("objects" to changes))
                                    }
                                }
                            }
                        } finally {
                            dragging = StudioGizmo.NONE
                        }
                        if (!last.contentEquals(start)) {
                            if (group.isEmpty()) finishDrag(id, field, stored) else {
                                groupUndo.add(groupBefore)
                                var out = sourceNow
                                var written: SceneSource.Edit? = null
                                if (updateCodeNow && editableNow) for ((r, v) in groupNow) SceneSource.setVec3(out, r, "pos", v, lua)?.let { out = it.source; written = it }
                                val edit = written
                                if (edit != null) reportWrite(SceneSource.Edit(out, edit.line), id)
                                else note = uiL("Moved ${group.size}. Save scene keeps it.", "Перемещено: ${group.size}. «Сохранить сцену» сохранит.")
                            }
                        }
                    }
                }
                // beta 66: the terrain brush. It sees the touch before the move handles and the camera; a touch that misses the terrain is left to them.
                .pointerInput(layerKey) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val kind = brushNow
                        if (kind < 0 || !inFileNow) return@awaitEachGesture
                        val obj = selectedNow?.let { worldNow.objects[it] } ?: return@awaitEachGesture
                        val path = terrainPathOf(obj) ?: return@awaitEachGesture
                        if (obj.rot.any { it != 0f }) { note = tr("Painting needs the terrain unturned (rotation 0, 0, 0)."); return@awaitEachGesture }
                        val data = terrainData(path) ?: return@awaitEachGesture
                        val vs = viewSizeNow
                        if (vs.width <= 1 || vs.height <= 1) return@awaitEachGesture
                        val w = vwNow
                        val h = vhNow
                        val kx = w.toFloat() / vs.width
                        val ky = h.toFloat() / vs.height
                        val sx = obj.scale[0].takeIf { it > 0.0001f } ?: 1f
                        val sy = obj.scale[1].takeIf { it > 0.0001f } ?: 1f
                        val sz = obj.scale[2].takeIf { it > 0.0001f } ?: 1f
                        fun hitAt(p: Offset): FloatArray? {
                            val ray = StudioGizmo.ray(SceneFrame.of(cameraNow(), w.toFloat() / h), w, h, p.x * kx, p.y * ky)
                            val lo = floatArrayOf((ray[0][0] - obj.pos[0]) / sx, (ray[0][1] - obj.pos[1]) / sy, (ray[0][2] - obj.pos[2]) / sz)
                            val ld = floatArrayOf(ray[1][0] / sx, ray[1][1] / sy, ray[1][2] / sz)
                            return Terrain.raycast(data, lo, ld)
                        }
                        var hit = hitAt(down.position) ?: return@awaitEachGesture
                        down.consume()
                        val level = hit[1]
                        var painted = false
                        var lastStamp = 0L
                        fun stamp(at: FloatArray) {
                            val r = brushRadiusNow / sx
                            if (Terrain.brush(data, kind, at[0], at[2], r, brushStrengthNow, r * 0.08f, level)) { painted = true; pushTerrain(path, data) }
                        }
                        stamp(hit)
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            ch.consume()
                            if (!ch.pressed) break
                            val now = ch.uptimeMillis
                            if (now - lastStamp < 60L) continue
                            lastStamp = now
                            hit = hitAt(ch.position) ?: hit
                            stamp(hit)
                        }
                        if (painted) {
                            StudioTerrain.text(plugin.id, path)?.let { onSaveSceneFile(path, it) }
                            note = tr("Painted «{0}». Save scene keeps the link, Update plugin installs the heights.", obj.id)
                        }
                    }
                }
        ) {
            if (real) {
                // the game's own GL layer, filling the view; the layer id and plugin id stay, so models, pictures and the live scene are the game's
                val glItem = remember(layer) { layer.copy(x = 0f, y = 0f, w = 0f, h = 0f, alpha = 1f, rotation = 0f) }
                GlItemLayer(glItem)
                // the outline of the selected object: its box in the world, drawn over the picture
                val outlined = selected?.let { world.objects[it] }?.takeIf { it.visible }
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
            // 12.3.0 beta 43: the baked navmesh drawn over the 3D view ("Show in 3D scene" on the Nav page)
            val navPolys = StudioNavOverlay.polys?.takeIf { StudioNavOverlay.pluginId == plugin.id }
            if (navPolys != null) Canvas(Modifier.fillMaxSize()) {
                @Suppress("UNUSED_VARIABLE") val redraw = camTick + tick + dragging
                val fr = SceneFrame.of(cameraNow(), vw.toFloat() / vh)
                val k = size.width / vw
                var i = 0
                var drawn = 0
                while (i + 1 < navPolys.size && drawn < 3000) {
                    val n = navPolys[i].toInt()
                    if (n < 3 || i + 2 + n * 3 > navPolys.size) break
                    val pts = (0 until n).map { c -> StudioGizmo.project(fr, vw, vh, floatArrayOf(navPolys[i + 2 + c * 3], navPolys[i + 3 + c * 3] + 0.05f, navPolys[i + 4 + c * 3])) }
                    for (c in 0 until n) {
                        val a = pts[c] ?: continue
                        val b = pts[(c + 1) % n] ?: continue
                        drawLine(Color(0xFF40E080), Offset(a[0] * k, a[1] * k), Offset(b[0] * k, b[1] * k), strokeWidth = 1.dp.toPx())
                    }
                    i += 2 + n * 3
                    drawn++
                }
            }
            if (multiOn) {
                Canvas(Modifier.fillMaxSize()) {
                    @Suppress("UNUSED_VARIABLE") val redraw = camTick + tick
                    val fr = SceneFrame.of(cameraNow(), vw.toFloat() / vh)
                    val k = size.width / vw
                    for (m in marked.take(300)) {
                        val o = world.objects[m] ?: continue
                        val corners = StudioGizmo.boxCorners(ScenePreview.objectBox(o, cache)).map { StudioGizmo.project(fr, vw, vh, it) }
                        for (e in StudioGizmo.BOX_EDGES) {
                            val a = corners[e[0]] ?: continue
                            val b = corners[e[1]] ?: continue
                            drawLine(Color(0xFF3DA5F4), Offset(a[0] * k, a[1] * k), Offset(b[0] * k, b[1] * k), strokeWidth = 1.dp.toPx())
                        }
                    }
                    val from = boxFrom
                    val to = boxTo
                    if (from != null && to != null) {
                        val corner = Offset(minOf(from.x, to.x), minOf(from.y, to.y))
                        val area = Size(maxOf(from.x, to.x) - corner.x, maxOf(from.y, to.y) - corner.y)
                        drawRect(Color(0x333DA5F4), corner, area)
                        drawRect(Color(0xFF3DA5F4), corner, area, style = Stroke(1.5.dp.toPx()))
                    }
                }
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = if (docked && simple) 90.dp else 8.dp).clip(RoundedCornerShape(3.dp))
                        .background(Color(0xE61D2026)).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("${marked.size} " + uiL("selected", "выбрано"), color = Color.White, fontSize = 12.sp)
                    KitChip(selected = boxOn, onClick = { boxOn = !boxOn }, label = { Text(uiL("Box", "Рамка")) })
                    KitChip(selected = false, enabled = marked.isNotEmpty(), onClick = { deleteMarked() }, label = { Text(uiL("Delete", "Удалить")) })
                    KitChip(selected = false, enabled = groupUndo.isNotEmpty(), onClick = { undoGroup() }, label = { Text(uiL("Undo", "Отменить")) })
                    KitChip(selected = false, onClick = { toggleMulti() }, label = { Text(uiL("Done", "Готово")) })
                }
            }
            val handlesOf = selected?.let { world.objects[it] }?.takeIf { it.visible && gizmosOn }
            if (handlesOf != null) {
                Canvas(Modifier.fillMaxSize()) {
                    @Suppress("UNUSED_VARIABLE") val redraw = camTick + tick + dragging   // read here so that the handles are drawn again when the picture changes
                    val frame = SceneFrame.of(cameraNow(), vw.toFloat() / vh)
                    val k = size.width / vw
                    val shade = Color(0xAA000000)
                    if (gizmoMode == StudioGizmo.MODE_ROTATE) {
                        // beta 61: three rings, one for each Euler angle
                        val rl = StudioGizmo.ringLayout(frame, vw, vh, handlesOf.pos, handlesOf.rot, minRadius = clearOf(handlesOf).max())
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
                    val lay = if (scaleMode) StudioGizmo.layout(frame, vw, vh, handlesOf.pos, axes = StudioGizmo.localAxes(handlesOf.rot), clear = clearOf(handlesOf))
                              else StudioGizmo.layout(frame, vw, vh, handlesOf.pos, clear = clearOf(handlesOf))
                    val c = lay.centre ?: return@Canvas
                    val cc = Offset(c[0] * k, c[1] * k)
                    for (a in 0 until 3) {
                        val t = lay.tips[a] ?: continue
                        val tp = Offset(t[0] * k, t[1] * k)
                        val bp = lay.bases[a]?.let { Offset(it[0] * k, it[1] * k) } ?: cc
                        val on = dragging == a
                        // thin and see-through; while one is held the others fade
                        val tint = AXIS_COLORS[a].copy(alpha = if (on) 1f else if (dragging == StudioGizmo.NONE) 0.85f else 0.25f)
                        drawLine(tint, bp, tp, strokeWidth = (if (on) 3.dp else 2.dp).toPx(), cap = StrokeCap.Round)
                        if (scaleMode) {
                            val hs = (if (on) 7.dp else 5.dp).toPx()
                            drawRect(tint, Offset(tp.x - hs, tp.y - hs), Size(2f * hs, 2f * hs))
                        } else drawCircle(tint, (if (on) 8.dp else 6.dp).toPx(), tp)
                    }
                    // the middle (slide over the floor) is only an outline, so the object shows through
                    val sq = (if (dragging == StudioGizmo.FLOOR) 9.dp else 6.dp).toPx()
                    drawRect(Color.White.copy(alpha = 0.8f), Offset(cc.x - sq, cc.y - sq), Size(2f * sq, 2f * sq), style = Stroke(1.5.dp.toPx()))
                }
            }
            if (real && !useSceneCamera && freeCam) {
                Row(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = if (docked && simple) 90.dp else 12.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
            if (selected != null && !(docked && simple)) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(10.dp).size(36.dp).clip(CircleShape).background(Color(0x99000000))
                        .clickable { selected = null; note = null },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.Close, tr("Deselect"), Modifier.size(20.dp), tint = Color.White) }
            }
            val f = frame
            if (!(docked && simple)) Text(
                (if (real && StudioRuntime.playing) tr("playing") else if (real && studioOwned) tr("edit mode") else if (isLive()) tr("live") else tr("not running: first state")) + " · " + shown.objects.size + " " + tr("objects") +
                    (if (!real && f != null && f.drawn >= 0 && f.triangles > 45_000) " · " + tr("thinned out for speed") else ""),
                Modifier.align(Alignment.BottomEnd).padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = if (docked && simple) 72.dp else 8.dp).background(Color(0x66000000), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                color = Color.White, style = MaterialTheme.typography.labelSmall
            )
            // 12.2.0 beta 37: the flicker warning, small, at the top left; a tap shows a few of the pairs
            val fl = flicker
            if (fl != null && fl.any && !(docked && simple && !SimpleHud.flickerOpen)) {
                Column(
                    Modifier.align(Alignment.TopStart).padding(start = 6.dp, end = 6.dp, bottom = 6.dp, top = 6.dp).background(Color(0xCC4A3200), RoundedCornerShape(6.dp))
                        .clickable { flickOpen = !flickOpen }.padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(if (docked && simple && !flickOpen && fl.objects > 0) "" + fl.objects + " flicker" else fl.badge(), color = Color(0xFFFFD27A), fontSize = 9.sp, lineHeight = 11.sp)
                    if (flickOpen || (docked && simple)) Text(fl.detail(), color = Color.White, fontSize = 9.sp, lineHeight = 11.sp)
                }
            }
        }
    }
    fun setParent(id: String, parent: String?) {
        val o = shownNow.objects[id] ?: return
        if (sceneKeep?.mapIds?.contains(id) == true) {
            note = uiL("This object comes from the map file, so it cannot have a parent.", "Этот объект из файла карты, у него не может быть родителя.")
            return
        }
        patch(mapOf("objects" to mapOf(id to SceneParents.reparent(shownNow.objects, o, parent))))
        note = uiL("Parent changed. Save scene keeps it.", "Родитель изменён. «Сохранить сцену» сохранит.")
    }
    val propertiesUi: @Composable () -> Unit = {
        // ---- properties of the selected object
        val sel = selected?.let { shown.objects[it] }
        // animation files this model could take clips from: the plugin's other .glb / .gltf files
        val selModel = sel?.let { spec.models[it.model] }
        val animFiles = if (sel != null && selModel != null && editable && isGltfName(selModel.src))
            plugin.files.keys.filter { f -> isGltfName(f) && f != selModel.src && f !in selModel.anims }.sorted().take(40)
        else emptyList()
        if (sel != null) {
            ParentPicker(shown.objects, sel) { setParent(sel.id, it) }
            if (sel.parent != null) Text(uiL("Position, rotation and scale are relative to the parent.", "Позиция, поворот и масштаб заданы относительно родителя."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            PropertiesPanel(
                obj = sel, source = source, lua = lua, editable = editable, updateCode = updateCode,
                onUpdateCode = { updateCode = it }, note = note,
                clips = remember(tick, frame) { cache.clipsOf(sel.model).keys.toList() },
                extent = ScenePreview.bounds(world, cache)?.let { b -> max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2])) } ?: 10f,
                onPatch = { p -> patch(p) },
                onWrite = { edit -> reportWrite(edit, sel.id) },
                pictures = remember(projectFiles) { projectFiles.filter { TextureInspector.isPicture(it) }.sortedWith(compareBy({ !it.startsWith("textures/") }, { it })).take(40) },
                onTexture = { applyTexture(sel.id, it) },
                slotNames = sceneKeep?.slots?.keys?.toList().orEmpty(),
                canSlots = sceneFile != null && sceneKeep != null,
                onUseSlot = { useSlot(sel.id, it) },
                mode = editsTick.let { editsKey()?.let { k -> SceneEdits.of(k)?.get(sel.id)?.mode } },
                onMode = editsKey()?.takeIf { k -> SceneEdits.of(k)?.get(sel.id)?.to?.let { "pos" in it || "rot" in it } == true }?.let { k ->
                    { value: String? ->
                        SceneEdits.setMode(k, sel.id, value)
                        GlSupport.patchScene(k, mapOf<String, Any?>())
                        editsChanged()
                    }
                },
                onMakeSlot = { makeSlot(sel.id, it) },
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
            Text(uiL("Tap an object in the scene or the list to edit it.", "Нажмите объект в сцене или списке, чтобы изменить его."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
    }
    val holesContext = LocalContext.current
    fun resetHoles() {
        val path = selected?.let { shown.objects[it] }?.let { terrainPathOf(it) } ?: return
        DugTerrain.root = java.io.File(holesContext.filesDir, "terrain_dug")
        DugTerrain.wipe(plugin.id, path)?.let { PluginPhysics.terrainChanged(plugin.id, it, 0f, 0f, 0f, 10_000f) }
        GlSupport.touchScenes(plugin.id)
        note = tr("The holes dug while playing are gone.")
    }
    val terrainUi: @Composable () -> Unit = {
        val selTerrain = selected?.let { shown.objects[it] }?.let { terrainPathOf(it) } != null
        TerrainPanel(
            canCreate = sceneFile != null, selectedIsTerrain = selTerrain, brush = brush, onBrush = { brush = it; if (it >= 0) note = null },
            radius = brushRadius, onRadius = { brushRadius = it }, strength = brushStrength, onStrength = { brushStrength = it },
            onCreate = { shape, size, res, height, stretch -> createTerrain(shape, size, res, height, stretch) },
            onResetHoles = { resetHoles() },
            onImport = { bytes, name, size, res, height, stretch -> importTerrain(bytes, name, size, res, height, stretch) }
        )
    }
    val inspectorUi: @Composable () -> Unit = {
        propertiesUi()
        // beta 66: what the objects cost the renderer (needs the real renderer, so the docked editor only)
        if (real) {
            EnvironmentPanel(shown.fog, shown.render) { f, r -> setEnvironment(f, r) }
            if (canSaveScene && keptWorld().isNotEmpty()) KitSoftBtn(onClick = { keepWorld(emptyMap()); refresh() }) {
                Text(uiL("Use the game's own settings", "Вернуть настройки игры"))
            }
            if (editsKey()?.let { SceneEdits.of(it) } != null) KitSoftBtn(onClick = { dropEdits() }) {
                Text(uiL("Use the game's own objects", "Вернуть объекты игры"))
            }
            terrainUi()
            ObjectLibraryPanel { placeLibrary(it) }
            TileMapPanel { placeLibrary(it) }
            var toolsOpen by remember { mutableStateOf(false) }
            InspectorHeader(uiL("Tools", "Инструменты"), uiL("Camera angle, and which objects cost the most speed.", "Угол камеры и какие объекты тормозят сильнее."), toolsOpen) { toolsOpen = !toolsOpen }
            if (toolsOpen) {
                OutlinedButton(onClick = { isoCamera() }) { Text(tr("2.5D camera")) }
                ObjectCostPanel(selected) { selected = it; note = null }
            }
        }
    }
    val explorerUi: @Composable (Boolean) -> Unit = { compact ->
        // ---- explorer: the objects, lights and camera of the scene
        if (!compact) Text(tr("Explorer"), style = MaterialTheme.typography.titleSmall)
        Column(if (compact) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(cs.surfaceContainerHigh)) {
            ExplorerHeader(tr("Objects") + " (" + shown.objects.size + ")")
            val rows = SceneParents.tree(shown.objects.values, folded)
            rows.take(80).forEach { row ->
                val o = row.o
                Row(
                    Modifier.fillMaxWidth().clickable { tapped(o.id) }.background(if (o.id == selected || o.id in marked) cs.primaryContainer else Color.Transparent).padding(start = (12 + 12 * minOf(row.depth, 6)).dp, end = 12.dp, top = if (compact) 6.dp else 9.dp, bottom = if (compact) 6.dp else 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val c = o.material.color
                    if (row.hasChildren) Text(if (o.id in folded) "▸" else "▾", Modifier.clickable { folded = if (o.id in folded) folded - o.id else folded + o.id }.padding(horizontal = 4.dp))
                    Box(Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(if (c != null) Color(c[0], c[1], c[2]) else cs.outline))
                    Text(o.id, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    if (!compact) Text(o.model, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    IconButton(onClick = { patch(mapOf("objects" to mapOf(o.id to mapOf("visible" to !o.visible)))) }, modifier = Modifier.size(28.dp)) {
                        Icon(if (o.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, tr("Show or hide"), Modifier.size(18.dp), tint = if (o.visible) cs.onSurface else cs.outline)
                    }
                }
            }
            if (rows.size > 80) Text("… " + (rows.size - 80) + " " + tr("more"), Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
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
    if (docked && simple) {
        // ---- 12.3.0 beta 24: the simple editor: the scene fills the screen, everything else floats over it
        var panel by remember { mutableStateOf<String?>(null) }
        var cameraMenu by remember { mutableStateOf(false) }
        var more by remember(selected) { mutableStateOf(true) }
        // the terrain brush is switched on in the Add panel only, so it never stays on where it cannot be switched off
        LaunchedEffect(panel) { if (panel != "add") brush = -1 }
        // picking an object shows its card (the Add panel stays, to place more and to paint terrain)
        LaunchedEffect(selected) { if (selected != null && panel != "add" && !multiOn) panel = null }
        val fl0 = flicker
        SideEffect { SimpleHud.flicker = if (fl0 != null && fl0.any) (if (fl0.objects > 0) "! " + fl0.objects + " flicker" else "! flicker") else null }
        DisposableEffect(Unit) { onDispose { SimpleHud.flicker = null; SimpleHud.flickerOpen = false; SimpleHud.cameraMenu = false } }
        val side = panel ?: if (selected != null) "object" else null
        fun toggle(name: String) { panel = if (panel == name) null else name }
        fun change(id: String, fields: Map<String, Any?>) = patch(mapOf("objects" to mapOf(id to fields)))
        fun copyObject(o: SceneObject) {
            val stem = o.id.replace(Regex("_\\d+$"), "")
            var n = 2
            while (shownNow.objects.containsKey(stem + "_" + n) || SceneSource.lineOf(sourceNow, stem + "_" + n, lua) != null) n++
            val id = stem + "_" + n
            val box = ScenePreview.objectBox(o, cache)
            val fields = LinkedHashMap<String, Any?>(SceneFile.fieldsOf(o))
            fields["pos"] = listOf(o.pos[0] + (box[3] - box[0]) + 0.25f, o.pos[1], o.pos[2])
            change(id, fields)
            selected = id
            note = if (sceneFile != null) uiL("Copied. Save scene keeps it.", "Скопировано. «Сохранить сцену» сохранит.")
                   else uiL("Copied. Press Save to use it in the game.", "Скопировано. Нажмите «Сохранить», чтобы это было в игре.")
        }
        fun deleteObject(id: String) {
            if (sceneKeep?.mapIds?.contains(id) == true) {
                note = uiL("This object comes from the map file, so delete it there.", "Этот объект из файла карты, удалите его там.")
                return
            }
            // 12.3.0 beta 39: what hangs on the deleted object stays where it is, without a parent
            val changes = LinkedHashMap<String, Any?>()
            for (child in shownNow.objects.values) if (child.parent == id) changes[child.id] = SceneParents.reparent(shownNow.objects, child, null)
            changes[id] = null
            patch(mapOf("objects" to changes))
            selected = null
            note = if (sceneFile != null) uiL("Deleted. Save scene keeps it.", "Удалено. «Сохранить сцену» сохранит.")
                   else uiL("Deleted. Press Save to use it in the game.", "Удалено. Нажмите «Сохранить», чтобы это было в игре.")
        }
        Box(Modifier.fillMaxSize()) {
            viewportUi(Modifier.fillMaxSize())
            if (real && StudioRuntime.session) StudioGameWindow(plugin.id)
            val message = problems.firstOrNull()?.let { "$it" } ?: note
            if (message != null) Text(
                message,
                Modifier.align(Alignment.TopCenter).padding(top = 8.dp, start = 8.dp, end = 8.dp).widthIn(max = 360.dp)
                    .background(Color(0xE61D2026), RoundedCornerShape(3.dp)).clickable { note = null }.padding(horizontal = 12.dp, vertical = 6.dp),
                color = Color.White, fontSize = 12.sp, maxLines = 2
            )
            val cardWidth = if (side == "object" && more) 300.dp else 214.dp
            // the camera choices, opened by the Camera button of the top bar
            Box(Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 150.dp)) {
                KitMenu(expanded = SimpleHud.cameraMenu, onDismissRequest = { SimpleHud.cameraMenu = false }) {
                        DropdownMenuItem(text = { Text(tr("Orbit view")) }, onClick = {
                            useSceneCamera = false; freeCam = false; stickX = 0f; stickY = 0f; stickUp = 0f; camTick++; SimpleHud.cameraMenu = false
                        })
                        if (real) DropdownMenuItem(text = { Text(tr("Free fly")) }, onClick = { useSceneCamera = false; freeCam = true; camTick++; SimpleHud.cameraMenu = false })
                        if (real && freeCam && !useSceneCamera) {
                            DropdownMenuItem(text = { Text(uiL("Fly faster", "Лететь быстрее") + " (" + speedLevel + ")") }, onClick = { if (speedLevel < FLY_SPEEDS.size) speedLevel++ })
                            DropdownMenuItem(text = { Text(uiL("Fly slower", "Лететь медленнее")) }, onClick = { if (speedLevel > 1) speedLevel-- })
                        }
                        DropdownMenuItem(text = { Text(tr("Plugin camera")) }, onClick = { useSceneCamera = true; camTick++; SimpleHud.cameraMenu = false })
                        DropdownMenuItem(text = { Text(tr("Frame all")) }, onClick = {
                            holder.orbit = ScenePreview.frameAll(world, cache, holder.orbit ?: ScenePreview.OrbitCamera())
                            useSceneCamera = false; camTick++; SimpleHud.cameraMenu = false
                        })
                        if (layers.size > 1) layers.forEach { l ->
                            DropdownMenuItem(text = { Text(l.id ?: "layer") }, onClick = { onPickLayer(l.id); SimpleHud.cameraMenu = false })
                        }
                    }
            }
            Row(
                Modifier.align(if (side == null) Alignment.BottomCenter else Alignment.BottomStart)
                    .padding(start = 12.dp, bottom = 12.dp, end = if (side == null) 12.dp else cardWidth + 24.dp)
                    .clip(RoundedCornerShape(3.dp)).background(GlassDark).horizontalScroll(rememberScrollState()).padding(5.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (real) StudioBigButton(Icons.Rounded.Add, uiL("Add", "Добавить"), true) { toggle("add") }
                StudioBigButton(Icons.Rounded.OpenWith, tr("Move"), active = gizmoMode == StudioGizmo.MODE_MOVE) { gizmoMode = StudioGizmo.MODE_MOVE }
                StudioBigButton(Icons.Rounded.RotateRight, tr("Rotate"), active = gizmoMode == StudioGizmo.MODE_ROTATE) { gizmoMode = StudioGizmo.MODE_ROTATE }
                StudioBigButton(Icons.Rounded.OpenInFull, uiL("Size", "Размер"), active = gizmoMode == StudioGizmo.MODE_SCALE) { gizmoMode = StudioGizmo.MODE_SCALE }
                StudioBigButton(Icons.Rounded.SelectAll, uiL("Select", "Выбрать"), active = multiOn) { toggleMulti() }
                StudioBigButton(Icons.Rounded.Menu, uiL("Objects", "Объекты"), active = panel == "objects") { toggle("objects") }
                if (real) StudioBigButton(Icons.Rounded.Public, uiL("World", "Мир"), active = panel == "world") { toggle("world") }
                if (canSaveScene) StudioBigButton(Icons.Rounded.Save, uiL("Save", "Сохранить")) { saveScene() }
            }
            // the card floats on the right, so opening it does not resize the 3D view
            if (side != null) Column(
                Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 12.dp, bottom = 12.dp).width(cardWidth).fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp)).background(GlassDark).pointerInput(Unit) {}
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (side) {
                            "add" -> uiL("Add", "Добавить")
                            "objects" -> uiL("Objects", "Объекты")
                            "world" -> uiL("World", "Мир")
                            else -> selected ?: ""
                        },
                        Modifier.weight(1f).padding(horizontal = 12.dp), fontSize = 16.sp, maxLines = 1
                    )
                    IconButton(onClick = { if (side == "object") selected = null; panel = null }) {
                        Icon(Icons.Rounded.Close, tr("Close"), Modifier.size(20.dp))
                    }
                }
                key(side) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        when (side) {
                            "add" -> { SimpleAddGrid { placeLibrary(it) }; terrainUi() }
                            "objects" -> SimpleObjects(shown.objects.values.toList(), selected, { tapped(it); if (!multiOn) panel = null }) { ids, visible ->
                                patch(mapOf("objects" to ids.associateWith { mapOf("visible" to visible) }))
                            }
                            "world" -> {
                                SimpleWorld(shown.fog, shown.render) { f, r -> setEnvironment(f, r) }
                                if (canSaveScene && keptWorld().isNotEmpty()) KitSoftBtn(onClick = { keepWorld(emptyMap()); refresh() }) {
                                    Text(uiL("Use the game's own settings", "Вернуть настройки игры"))
                                }
                                if (editsKey()?.let { SceneEdits.of(it) } != null) KitSoftBtn(onClick = { dropEdits() }) {
                                    Text(uiL("Use the game's own objects", "Вернуть объекты игры"))
                                }
                            }
                            else -> {
                                val o = selected?.let { shown.objects[it] }
                                if (o != null) {
                                    SimpleObjectCard(
                                        o.id, o.scale, o.material.color,
                                        onColor = { c -> change(o.id, mapOf("material" to mapOf("color" to c.toList()))) },
                                        onResize = { f ->
                                            val v = FloatArray(3) { o.scale[it] * f }
                                            change(o.id, mapOf("scale" to v.toList()))
                                            finishDrag(o.id, "scale", v)
                                        },
                                        onCopy = { copyObject(o) },
                                        onDelete = { deleteObject(o.id) }
                                    )
                                    ShineSliders(o.material) { key, v -> change(o.id, mapOf("material" to mapOf(key to v))) }
                                    if (!more) ParentPicker(shown.objects, o) { setParent(o.id, it) }
                                    GlassPill(if (more) uiL("Fewer settings", "Меньше настроек") else uiL("More settings", "Ещё настройки"), Modifier.fillMaxWidth(), GlassChip) { more = !more }
                                    if (more) propertiesUi()
                                }
                            }
                        }
                    }
                }
            }
        }
    } else if (docked) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (hierOpen && !fullView && sidePanel == null) Column(Modifier.width(150.dp).fillMaxHeight().background(cs.surface)) {
                    StudioPanelTitle(tr("Hierarchy"))
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { explorerUi(true) }
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        viewportUi(Modifier.fillMaxSize())
                        if (real && StudioRuntime.session) StudioGameWindow(plugin.id)
                    }
                    var viewMenu by remember { mutableStateOf(false) }
                    Box(Modifier.fillMaxWidth().padding(6.dp), contentAlignment = Alignment.Center) {
                        Acts {
                            Act(Icons.Rounded.OpenWith, "Move", main = gizmoMode == StudioGizmo.MODE_MOVE) { gizmoMode = StudioGizmo.MODE_MOVE }
                            Act(Icons.Rounded.RotateRight, "Rotate", main = gizmoMode == StudioGizmo.MODE_ROTATE) { gizmoMode = StudioGizmo.MODE_ROTATE }
                            Act(Icons.Rounded.OpenInFull, "Size", main = gizmoMode == StudioGizmo.MODE_SCALE) { gizmoMode = StudioGizmo.MODE_SCALE }
                            Act(Icons.Rounded.SelectAll, "Select", main = multiOn) { toggleMulti() }
                            Act(Icons.Rounded.Menu, "Objects", main = hierOpen) { hierOpen = !hierOpen }
                            Act(Icons.Rounded.Tune, "Settings", main = inspOpen) { inspOpen = !inspOpen }
                            Act(Icons.Rounded.Folder, "Project", main = projOpen) { projOpen = !projOpen }
                            if (canSaveScene) Act(Icons.Rounded.Save, "Save") { saveScene() }
                            Box {
                                Act(Icons.Rounded.Videocam, "View") { viewMenu = true }
                                KitMenu(expanded = viewMenu, onDismissRequest = { viewMenu = false }) {
                                DropdownMenuItem(text = { Text((if (!useSceneCamera && !freeCam) "✓ " else "") + tr("Orbit")) }, onClick = { useSceneCamera = false; freeCam = false; stickX = 0f; stickY = 0f; stickUp = 0f; camTick++; viewMenu = false })
                                if (real) DropdownMenuItem(text = { Text((if (!useSceneCamera && freeCam) "✓ " else "") + tr("Fly")) }, onClick = { useSceneCamera = false; freeCam = true; camTick++; viewMenu = false })
                                if (real && freeCam && !useSceneCamera) DropdownMenuItem(text = { Text((if (false) "✓ " else "") + tr("Fly faster")) }, onClick = { if (speedLevel < FLY_SPEEDS.size) speedLevel++; viewMenu = false })
                                if (real && freeCam && !useSceneCamera) DropdownMenuItem(text = { Text((if (false) "✓ " else "") + tr("Fly slower")) }, onClick = { if (speedLevel > 1) speedLevel--; viewMenu = false })
                                DropdownMenuItem(text = { Text((if (useSceneCamera) "✓ " else "") + tr("Game camera")) }, onClick = { useSceneCamera = true; camTick++; viewMenu = false })
                                DropdownMenuItem(text = { Text((if (false) "✓ " else "") + tr("Frame all")) }, onClick = { holder.orbit = ScenePreview.frameAll(world, cache, holder.orbit ?: ScenePreview.OrbitCamera()); useSceneCamera = false; camTick++; viewMenu = false })
                                if (real) DropdownMenuItem(text = { Text((if (lookOpen) "✓ " else "") + tr("Look")) }, onClick = { lookOpen = !lookOpen; viewMenu = false })
                                DropdownMenuItem(text = { Text((if (gizmosOn) "✓ " else "") + tr("Handles")) }, onClick = { gizmosOn = !gizmosOn; viewMenu = false })
                                DropdownMenuItem(text = { Text((if (snapOn) "✓ " else "") + tr("Snap")) }, onClick = { snapOn = !snapOn; viewMenu = false })
                                DropdownMenuItem(text = { Text((if (fullView) "✓ " else "") + tr("Full view")) }, onClick = { fullView = !fullView; viewMenu = false })
                                if (sceneFile != null) DropdownMenuItem(text = { Text((if (false) "✓ " else "") + tr("Close scene file")) }, onClick = { onCloseSceneFile(); viewMenu = false })
                                if (layers.size > 1) layers.forEach { l -> DropdownMenuItem(text = { Text((if (l.id == layer.id) "✓ " else "") + (l.id ?: "layer")) }, onClick = { onPickLayer(l.id); viewMenu = false }) }
                                }
                            }
                        }
                    }
                }
                if (lookOpen && real && sidePanel == null) Column(Modifier.width(230.dp).fillMaxHeight().background(cs.surface)) {
                    StudioPanelTitle(tr("Look"))
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LookPanel(shown.render.look) { setEnvironment(shown.fog, shown.render.copy(look = it)) }
                    }
                }
                if (inspOpen && !lookOpen && !fullView && sidePanel == null) Column(Modifier.width(230.dp).fillMaxHeight().background(cs.surface)) {
                    StudioPanelTitle(tr("Inspector"))
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        inspectorUi()
                        problems.forEach { Text("$it", style = MaterialTheme.typography.bodySmall, color = cs.error) }
                    }
                }
                // 12.2.0 beta 12: the shader editor, as wide as the scene
                if (sidePanel != null) Box(Modifier.weight(1f).fillMaxHeight().background(cs.surface)) { sidePanel() }
            }
            if (projOpen && !fullView && sidePanel == null) StudioProjectPanel(plugin, projectFiles, onOpenFile, onModelDrag = { path, root, phase ->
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
            KitChip(selected = snapOn, onClick = { snapOn = !snapOn }, label = { Text(tr("Snap to grid")) })
            Text(
                tr("Select an object, then drag an arrow to move it along one axis or the white square to slide it over the floor. The code is updated when you let go."),
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
            )
        }
        Text(
            tr("Drag to turn, pinch to zoom, tap an object to select it. Pictures and shaders are not drawn here; this is a quick look at shapes, places and colours."),
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
        )
        problems.forEach { Text("$it", style = MaterialTheme.typography.bodySmall, color = cs.error) }
        inspectorUi()
        explorerUi(false)
    }
}

/** 12.3.0 beta 1: the look of this scene: ready presets and sliders. A slider is written when the finger lets go. */
@Composable
private fun LookPanel(look: SceneLook, onChange: (SceneLook) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        KitChip(selected = look.neutral, onClick = { onChange(SceneLook()) }, label = { Text(tr("Clean")) })
        KitChip(selected = look.preset == SceneLook.WAR_FILM.preset, onClick = { onChange(SceneLook.WAR_FILM) }, label = { Text(tr("War Film")) })
        KitChip(selected = look.preset == SceneLook.LEGACY_SUNSET.preset, onClick = { onChange(SceneLook.LEGACY_SUNSET) }, label = { Text(tr("Legacy Sunset")) })
    }
    LookSlider(tr("Brightness"), look.brightness, -0.3f..0.3f) { onChange(look.copy(preset = "", brightness = it)) }
    LookSlider(tr("Contrast"), look.contrast, 0.5f..1.5f) { onChange(look.copy(preset = "", contrast = it)) }
    LookSlider(tr("Saturation"), look.saturation, 0f..2f) { onChange(look.copy(preset = "", saturation = it)) }
    LookSlider(tr("Dark edges"), look.vignette, 0f..1f) { onChange(look.copy(preset = "", vignette = it)) }
    listOf("Red tint", "Green tint", "Blue tint").forEachIndexed { i, name ->
        LookSlider(tr(name), look.tint[i], 0.5f..1.5f) { v -> onChange(look.copy(preset = "", tint = look.tint.mapIndexed { j, old -> if (i == j) v else old })) }
    }
}

@Composable
private fun LookSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onDone: (Float) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value) }
    val done by rememberUpdatedState(onDone)
    Text(label + "  " + String.format(java.util.Locale.US, "%.2f", v), style = MaterialTheme.typography.bodySmall)
    Slider(value = v.coerceIn(range.start, range.endInclusive), onValueChange = { v = it }, onValueChangeFinished = { done(v) }, valueRange = range)
}

@Composable
private fun WorldTitle(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun <T> WorldChoices(items: List<Pair<T, String>>, selected: T, pick: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (v, n) -> KitChip(selected = v == selected, onClick = { pick(v) }, label = { Text(n) }) }
    }
}

@Composable
private fun WorldEffect(name: String, hint: String, on: Boolean, set: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = on, onCheckedChange = set)
    }
}

/** The two reflection settings of one object's material. */
@Composable
private fun ShineSliders(material: SceneMaterial, set: (String, Any) -> Unit) {
    LookSlider(uiL("Reflection (shiny)", "Отражение (блеск)"), material.reflect ?: 0f, 0f..1f) { set("reflect", it) }
    LookSlider(uiL("Mirror (flat floor or water)", "Зеркало (плоский пол или вода)"), material.mirror ?: 0f, 0f..1f) { set("mirror", it) }
    val scrollU = material.scroll?.get(0) ?: 0f
    val scrollV = material.scroll?.get(1) ?: 0f
    LookSlider(uiL("Picture scroll sideways", "Прокрутка картинки вбок"), scrollU, -1f..1f) { set("scroll", listOf(it, scrollV)) }
    LookSlider(uiL("Picture scroll up and down", "Прокрутка картинки вверх-вниз"), scrollV, -1f..1f) { set("scroll", listOf(scrollU, it)) }
    WorldEffect(uiL("Picture is a MatCap", "Картинка — MatCap"), uiL("Give the object a ball picture in Textures.", "Дайте объекту картинку шара в Textures."), material.matcap == true) { set("matcap", it) }
    WorldEffect(uiL("Simple shadow", "Простая тень"), uiL("Used with blob or flat shadows.", "Для теней «пятно» и «плоские»."), material.dropShadow != false) { set("dropShadow", it) }
}

/** 12.3.0 beta 48: the kind of distance fog, and fog that lies low. */
@Composable
internal fun FogOptions(fog: SceneFog, onChange: (SceneFog) -> Unit) {
    WorldTitle(uiL("Fog type", "Тип тумана"))
    WorldChoices(listOf(SceneFog.LINEAR to "Linear", SceneFog.EXP to "Exp", SceneFog.EXP2 to "Exp2"), fog.mode) {
        onChange(fog.copy(mode = it, density = if (fog.density > 0f) fog.density else 0.02f))
    }
    if (fog.mode == SceneFog.LINEAR) {
        LookSlider(uiL("Fog starts at", "Туман начинается с"), fog.start, 0f..200f) { onChange(fog.copy(start = it, end = maxOf(fog.end, it + 1f))) }
        LookSlider(uiL("Fog is full at", "Туман полный на"), fog.end, 1f..400f) { onChange(fog.copy(end = maxOf(it, fog.start + 1f))) }
    }
    WorldEffect(uiL("Height fog", "Туман по высоте"), uiL("Fog that lies low in valleys.", "Туман, лежащий в низинах."), fog.height > 0f) {
        onChange(fog.copy(height = if (it) 0.05f else 0f))
    }
    LookSlider(uiL("Ground mist (moving)", "Дымка у земли (движется)"), fog.mist, 0f..1f) { onChange(fog.copy(mist = it)) }
    WorldEffect(uiL("Vertex fog", "Туман по вершинам"), uiL("Cheaper fog, worked out at the corners. Big flat pieces can look uneven.", "Дешевле: считается по углам. Большие плоские части могут выглядеть неровно."), fog.vertex) { onChange(fog.copy(vertex = it)) }
    WorldEffect(uiL("Fog cards", "Клочья тумана"), uiL("Six soft patches round the middle of the map. Off removes every card.", "Шесть мягких клочьев вокруг центра карты. Выключение убирает все."), fog.cards.isNotEmpty()) {
        onChange(fog.copy(cards = if (it) FogCard.ring(fog.heightBase) else emptyList()))
    }
    if (fog.cards.isNotEmpty()) {
        LookSlider(uiL("Fog card size", "Размер клочьев"), fog.cards[0].size, 1f..40f) { v -> onChange(fog.copy(cards = fog.cards.map { it.copy(size = v) })) }
        LookSlider(uiL("Fog card thickness", "Плотность клочьев"), fog.cards[0].alpha, 0.05f..1f) { v -> onChange(fog.copy(cards = fog.cards.map { it.copy(alpha = v) })) }
    }
    if (fog.height > 0f || fog.mist > 0f) LookSlider(uiL("Ground level", "Уровень земли"), fog.heightBase, -20f..50f) { onChange(fog.copy(heightBase = it)) }
    if (fog.height > 0f) {
        LookSlider(uiL("Height fog amount", "Густота тумана по высоте"), fog.height, 0.01f..0.5f) { onChange(fog.copy(height = it)) }
        LookSlider(uiL("Thins out upwards", "Редеет с высотой"), fog.heightFalloff, 0.02f..1f) { onChange(fog.copy(heightFalloff = it)) }
    }
}

/** Every graphics effect of the scene as a button or slider. */
@Composable
internal fun WorldGraphics(render: SceneRender, onChange: (SceneRender) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var colours by remember { mutableStateOf(false) }

    WorldTitle(uiL("Graphics quality", "Качество графики"))
    WorldChoices(listOf("" to uiL("Custom", "Своё"), "low" to uiL("Low", "Низкое"), "medium" to uiL("Medium", "Среднее"), "high" to uiL("High", "Высокое")), render.quality) {
        onChange(if (it.isEmpty()) render.copy(quality = "", lightMax = 4) else render.apply(mapOf("quality" to it)))
    }

    WorldEffect(uiL("Shadows", "Тени"), uiL("Needs a sun light in the scene.", "Нужен солнечный свет в сцене."), render.shadows) { onChange(render.copy(shadows = it)) }
    if (render.shadows) LookSlider(uiL("Shadow strength", "Сила теней"), render.shadowStrength, 0f..1f) { onChange(render.copy(shadowStrength = it)) }

    WorldEffect(uiL("Soft ground shading", "Мягкая тень у земли"), uiL("Darkens where things meet the ground.", "Затемняет там, где предметы касаются земли."), render.ao) { onChange(render.copy(ao = it)) }
    if (render.ao) LookSlider(uiL("Shading strength", "Сила затенения"), render.aoStrength, 0f..1f) { onChange(render.copy(aoStrength = it)) }

    WorldEffect(uiL("Bounce light", "Отражённый свет"), uiL("Soft colour from the sky and the ground.", "Мягкий цвет от неба и земли."), render.gi) { onChange(render.copy(gi = it)) }

    WorldTitle(uiL("Glow (bloom)", "Свечение (bloom)"))
    WorldChoices(listOf(0 to uiL("Off", "Выкл"), 1 to uiL("Soft", "Мягкое"), 2 to uiL("Strong", "Сильное")), render.bloom) { onChange(render.copy(bloom = it)) }
    if (render.bloom > 0) LookSlider(uiL("Glow strength", "Сила свечения"), render.bloomStrength, 0f..3f) { onChange(render.copy(bloomStrength = it)) }

    WorldTitle(uiL("Motion blur (costs some speed)", "Размытие в движении (немного медленнее)"))
    WorldChoices(listOf(0f to uiL("Off", "Выкл"), 0.3f to uiL("Light", "Лёгкое"), 0.55f to uiL("Strong", "Сильное")), render.motionBlur) { onChange(render.copy(motionBlur = it)) }

    WorldTitle(uiL("Lighting style", "Стиль освещения"))
    WorldChoices(listOf(0 to "Blinn-Phong", 1 to "Lambert", 2 to "Half-Lambert", 3 to "Gouraud"), render.lighting) { onChange(render.copy(lighting = it)) }
    LookSlider(uiL("Rim light", "Контровой свет"), render.rim, 0f..1f) { onChange(render.copy(rim = it)) }
    if (render.lighting == 0) LookSlider(uiL("Shine at edges", "Блеск по краям"), render.edgeShine, 0f..1f) { onChange(render.copy(edgeShine = it)) }
    if (render.shadows) {
        WorldTitle(uiL("Shadow edges", "Края теней"))
        WorldChoices(listOf(0 to uiL("Auto", "Авто"), 1 to uiL("Hard", "Жёсткие"), 2 to uiL("4-tap", "4 выборки"), 3 to uiL("Soft", "Мягкие")), render.shadowFilter) { onChange(render.copy(shadowFilter = it)) }
    }
    WorldTitle(uiL("Simple shadows", "Простые тени"))
    WorldChoices(listOf(0 to uiL("Off", "Выкл"), 1 to uiL("Blob", "Пятно"), 2 to uiL("Flat floor", "Плоские")), render.dropShadow) { onChange(render.copy(dropShadow = it)) }
    if (render.dropShadow > 0) LookSlider(uiL("Simple shadow strength", "Сила простых теней"), render.dropShadowStrength, 0f..1f) { onChange(render.copy(dropShadowStrength = it)) }
    if (render.dropShadow == 2) LookSlider(uiL("Shadow floor height", "Высота пола теней"), render.shadowFloor, -10f..10f) { onChange(render.copy(shadowFloor = it)) }
    LookSlider(uiL("Contact shading", "Контактное затенение"), render.contact, 0f..1f) { onChange(render.copy(contact = it)) }
    LookSlider(uiL("Sun glow in fog", "Свет солнца в тумане"), render.fogSun, 0f..1f) { onChange(render.copy(fogSun = it)) }
    WorldEffect(uiL("Fog matches sky", "Туман под цвет неба"), uiL("Needs a sky.", "Нужно небо."), render.fogSky) { onChange(render.copy(fogSky = it)) }
    WorldEffect(uiL("Day and night", "День и ночь"), uiL("Sun, light and sky follow the hour.", "Солнце, свет и небо по времени суток."), render.timeOfDay >= 0f) {
        onChange(if (it) render.copy(timeOfDay = 12f, skybox = true) else render.copy(timeOfDay = -1f))
    }
    if (render.timeOfDay >= 0f) LookSlider(uiL("Hour", "Час"), render.timeOfDay, 0f..23.9f) { onChange(render.copy(timeOfDay = it)) }

    WorldTitle(uiL("Tonemapping", "Тональная компрессия"))
    WorldChoices(listOf(0 to uiL("Off", "Выкл"), 1 to uiL("Soft", "Мягкая"), 2 to uiL("Film", "Кино")), render.tonemap) { onChange(render.copy(tonemap = it)) }
    LookSlider(uiL("Exposure", "Экспозиция"), render.exposure, 0.25f..4f) { onChange(render.copy(exposure = it)) }

    WorldTitle(uiL("Draw distance", "Дальность прорисовки"))
    WorldChoices(listOf(0f to uiL("All", "Всё"), 100f to "100", 300f to "300", 1000f to "1000"), render.drawDistance) { onChange(render.copy(drawDistance = it)) }

    WorldEffect(uiL("Simpler far models", "Упрощать дальние модели"), uiL("Faster. Far things use less detail.", "Быстрее. Дальние предметы менее детальны."), render.lod) { onChange(render.copy(lod = it)) }
    WorldEffect(uiL("Auto quality", "Автокачество"), uiL("Lowers quality when the game slows down.", "Снижает качество, когда игра тормозит."), render.autoQuality) { onChange(render.copy(autoQuality = it)) }

    KitChip(selected = colours, onClick = { colours = !colours }, label = { Text(uiL("Colour controls", "Настройки цвета")) })
    if (colours) LookPanel(render.look) { onChange(render.copy(look = it)) }
}

/** beta 67: fog (on or off, how thick) and the sky (on or off, a preset). */
@Composable
private fun EnvironmentPanel(fog: SceneFog?, render: SceneRender, onChange: (SceneFog?, SceneRender) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(cs.surfaceContainerHigh).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        InspectorHeader(uiL("World and graphics", "Мир и графика"), uiL("Sky, fog, shadows, glow and colour.", "Небо, туман, тени, свечение и цвет."), open) { open = !open }
        if (open) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Fog"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(checked = fog != null, onCheckedChange = { on ->
                    if (on) {
                        val c = if (render.skybox) render.skyHorizon else listOf(0.72f, 0.80f, 0.88f)
                        onChange(SceneFog(floatArrayOf(c[0], c[1], c[2]), 0.02f), render)
                    } else onChange(null, render)
                })
            }
            if (fog != null) {
                val levels = listOf(0.008f to "Light", 0.02f to "Medium", 0.05f to "Thick")
                val nearest = levels.minByOrNull { Math.abs(it.first - fog.density) }?.first
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    levels.forEach { (v, n) -> KitChip(selected = nearest == v, onClick = { onChange(fog.copy(density = v, mode = SceneFog.EXP2), render) }, label = { Text(tr(n)) }) }
                }
                FogOptions(fog) { onChange(it, render) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Sky"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(checked = render.skybox, onCheckedChange = { on -> onChange(fog, render.copy(skybox = on)) })
            }
            if (render.skybox) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SkyPresets.all.forEach { p ->
                        KitChip(
                            selected = render.skyTop == p.top && render.skyHorizon == p.horizon,
                            onClick = {
                                // the fog takes the colour of the horizon, so the land melts into the sky
                                val f = fog?.copy(color = floatArrayOf(p.fog[0], p.fog[1], p.fog[2]))
                                onChange(f, render.copy(skybox = true, skyTop = p.top, skyHorizon = p.horizon, skyBottom = p.bottom))
                            },
                            label = { Text(tr(p.name.replaceFirstChar { it.uppercase() })) }
                        )
                    }
                }
                Text(tr("The sun's glow follows the first sun light of the scene."), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }
            WorldGraphics(render) { onChange(fog, it) }
        }
    }
}

/** beta 66: the object library: tap a thing to put it in the scene where the camera looks. */
@Composable
private fun ObjectLibraryPanel(startOpen: Boolean = false, onPlace: (ObjectLibrary.Item) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(startOpen) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(cs.surfaceContainerHigh).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        InspectorHeader(uiL("Add object", "Добавить объект"), uiL("Ready-made things to drop into your scene.", "Готовые предметы для сцены."), open) { open = !open }
        if (open) {
            Text(tr("Tap one to put it where the camera looks. Made of basic shapes, so nothing to load."), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ObjectLibrary.items.forEach { item -> KitChip(selected = false, onClick = { onPlace(item) }, label = { Text(tr(item.label)) }) }
            }
        }
    }
}

/** beta 66: terrain tools: make a terrain, and paint the selected one with a brush. */
@Composable
private fun TerrainPanel(
    canCreate: Boolean, selectedIsTerrain: Boolean, brush: Int, onBrush: (Int) -> Unit,
    radius: Float, onRadius: (Float) -> Unit, strength: Float, onStrength: (Float) -> Unit,
    onCreate: (Int, Float, Int, Float, Boolean) -> Unit,
    onResetHoles: () -> Unit,
    onImport: (ByteArray, String, Float, Int, Float, Boolean) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    var shape by remember { mutableIntStateOf(Terrain.SHAPE_HILLS) }
    var size by remember { mutableFloatStateOf(64f) }
    var res by remember { mutableIntStateOf(65) }
    var height by remember { mutableFloatStateOf(10f) }
    // 12.2.0 beta 31: one picture over the whole terrain, and a height map picture from the phone
    var stretch by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)!!.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        require(out.size() <= 12 * 1024 * 1024) { "the file is over 12 MB" }
                    }
                    out.toByteArray()
                }
            }.getOrNull() ?: ByteArray(0)
            val name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "heightmap"
            onImport(bytes, name, size, res, height, stretch)
        }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(cs.surfaceContainerHigh).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        InspectorHeader(uiL("Terrain (the ground)", "Рельеф (земля)"), uiL("Make the ground your game stands on, then shape it with a brush.", "Создайте землю для игры и придайте ей форму кистью."), open) { open = !open }
        if (open) {
            if (!canCreate) Text(tr("A terrain is kept with a scene file: open one first (Save scene makes one)."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            Text(tr("Shape"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(Terrain.SHAPE_HILLS to "Hills", Terrain.SHAPE_FLAT to "Flat", Terrain.SHAPE_ISLAND to "Island", Terrain.SHAPE_VALLEY to "Valley").forEach { (k, n) ->
                    KitChip(selected = shape == k, onClick = { shape = k }, label = { Text(tr(n)) })
                }
            }
            Text(tr("Size (metres)"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(32f, 64f, 128f, 256f).forEach { v -> KitChip(selected = size == v, onClick = { size = v }, label = { Text(v.toInt().toString()) }) }
            }
            Text(tr("Detail"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(33 to "Low", 65 to "Medium", 129 to "High", 257 to "Very high", 400 to "Max").forEach { (v, n) -> KitChip(selected = res == v, onClick = { res = v }, label = { Text(tr(n)) }) }
            }
            Text(tr("Highest point (metres)"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(4f, 10f, 25f, 60f).forEach { v -> KitChip(selected = height == v, onClick = { height = v }, label = { Text(v.toInt().toString()) }) }
            }
            KitChip(selected = stretch, onClick = { stretch = !stretch }, label = { Text(tr("One picture over all")) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KitBtn(onClick = { onCreate(shape, size, res, height, stretch) }, enabled = canCreate) { Text(tr("Make terrain")) }
                KitSoftBtn(onClick = { picker.launch(arrayOf("image/*")) }, enabled = canCreate) { Text(tr("Import height map")) }
            }
            Text(tr("A height map is a grey picture: black is the ground level, white is the highest point above. Size, detail and highest point are read from the chips above."), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            Text(tr("Brush"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            if (!selectedIsTerrain) Text(tr("Select a terrain in the scene to paint it."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(-1 to "Off", Terrain.BRUSH_RAISE to "Raise", Terrain.BRUSH_LOWER to "Lower", Terrain.BRUSH_SMOOTH to "Smooth", Terrain.BRUSH_FLATTEN to "Flatten", Terrain.BRUSH_DIG to "Dig", Terrain.BRUSH_FILL to "Fill").forEach { (k, n) ->
                    KitChip(selected = brush == k, onClick = { onBrush(k) }, enabled = k < 0 || selectedIsTerrain, label = { Text(tr(n)) })
                }
            }
            KitSoftBtn(onClick = onResetHoles, enabled = selectedIsTerrain) { Text(tr("Reset dug holes")) }
            if (brush >= 0) {
                Text(tr("Size {0} m", radius.toInt()), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                Slider(value = radius, onValueChange = onRadius, valueRange = 1f..40f)
                Text(tr("Strength {0}%", (strength * 100).toInt()), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                Slider(value = strength, onValueChange = onStrength, valueRange = 0.1f..1f)
                Text(tr("Drag a finger over the terrain. Flatten pulls the ground toward the height where you first touched."), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

/**
 * beta 66: the cost of each object, measured by the renderer while this is switched on (ObjectProfile). It is off when the Studio
 * closes. While it is on the scene view is drawn again every quarter of a second, so the numbers keep coming when nothing moves.
 */
@Composable
private fun ObjectCostPanel(selected: String?, onPick: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var on by remember { mutableStateOf(ObjectProfile.on) }
    var exact by remember { mutableStateOf(ObjectProfile.sync) }
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { ObjectProfile.on = false; ObjectProfile.sync = false; ObjectProfile.reset() } }
    LaunchedEffect(on) {
        while (on) {
            GlSupport.liveVersion++
            delay(250)
            tick++
        }
    }
    val rows = remember(tick, on) { if (on) ObjectProfile.rows(8) else emptyList() }
    val mine = remember(tick, selected, on) { if (on && selected != null) ObjectProfile.costOf(selected) else null }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(cs.surfaceContainerHigh).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Cost"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Switch(checked = on, onCheckedChange = {
                on = it
                ObjectProfile.reset()
                ObjectProfile.on = it
                if (!it) { ObjectProfile.sync = false; exact = false }
            })
        }
        if (!on) {
            Text(tr("Turn this on to see what each object costs the renderer."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        } else {
            if (selected != null) {
                Text(
                    selected + ": " + (mine?.let { ObjectProfile.line(it) } ?: tr("not drawn lately (hidden, outside the view, or not measured yet)")),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Exact (slower)"), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Switch(checked = exact, onCheckedChange = { exact = it; ObjectProfile.sync = it })
            }
            if (rows.isNotEmpty()) {
                Text(tr("Heaviest first"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                rows.forEach { r ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(r.id) }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(r.id, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, color = if (r.id == selected) cs.primary else cs.onSurface)
                        Text(String.format(java.util.Locale.US, "%.2f ms", r.ms), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                }
            }
            Text(
                tr("This is the time the renderer spends sending each object. Exact also waits for the graphics chip after every object, so the scene runs slowly while it is on: compare objects with each other, do not add them up."),
                style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant
            )
        }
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
    animFiles: List<String> = emptyList(), onAddAnim: (String) -> Unit = {}, docked: Boolean = false,
    pictures: List<String> = emptyList(), onTexture: (String?) -> Unit = {},
    slotNames: List<String> = emptyList(), canSlots: Boolean = false, onUseSlot: (String) -> Unit = {}, onMakeSlot: (String) -> Unit = {},
    mode: String? = null, onMode: ((String?) -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    val id = obj.id
    val range = max(5f, extent * 1.2f)

    fun setVec(field: String, v: FloatArray) = onPatch(mapOf("objects" to mapOf(id to mapOf(field to v.toList()))))
    fun writeVec(field: String, v: FloatArray) { if (updateCode && editable) onWrite(SceneSource.setVec3(source, id, field, v, lua)) }

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(cs.surfaceContainerHigh).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(id, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(obj.model, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            KitSoftBtn(onClick = onGoToLine) {
                Icon(Icons.Rounded.Code, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(tr("Go to code"))
            }
        }
        var transformOpen by remember { mutableStateOf(true) }
        var animOpen by remember { mutableStateOf(false) }
        var lookOpen by remember { mutableStateOf(true) }
        var slotOpen by remember { mutableStateOf(false) }
        var codeOpen by remember { mutableStateOf(true) }
        InspectorHeader(uiL("Transform", "Положение"), uiL("Where the object is, how it is turned and how big it is.", "Где объект, как повёрнут и какого размера."), transformOpen) { transformOpen = !transformOpen }
        if (transformOpen) {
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
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Visible"), Modifier.weight(1f))
            Switch(checked = obj.visible, onCheckedChange = {
                onPatch(mapOf("objects" to mapOf(id to mapOf("visible" to it))))
                if (updateCode && editable) onWrite(SceneSource.setBool(source, id, "visible", it, lua))
            })
        }
        if (onMode != null) {
            Text(uiL("While playing", "Во время игры"), style = MaterialTheme.typography.bodySmall)
            Row {
                listOf(null to uiL("Auto", "Авто"), "stay" to uiL("Stays", "Стоит"), "move" to uiL("Moves", "Движется")).forEach { (value, label) ->
                    KitSoftBtn(onClick = { onMode(value) }) { Text(if (mode == value) "✓ $label" else label) }
                }
            }
        }
        if (clips.isNotEmpty() || animFiles.isNotEmpty()) InspectorHeader(uiL("Animation", "Анимация"), uiL("Tap a clip to play it on this object.", "Нажмите клип, чтобы проиграть его."), animOpen) { animOpen = !animOpen }
        if (animOpen) {
        if (clips.isNotEmpty()) {
            // the clips of the model: tap one to play it (live only: the code is not changed), tap it again to stop
            Text(tr("Animation"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            obj.anim.machine?.let { mc -> Text(tr("State machine") + ": " + (mc.currentState() ?: "-"), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant) }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val playing = obj.anim.cur?.clip
                for (name in clips) {
                    KitChip(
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
                for (f in animFiles) KitChip(selected = false, onClick = { onAddAnim(f) }, label = { Text(f.substringAfterLast('/'), maxLines = 1) })
            }
        }
        }
        InspectorHeader(uiL("Appearance", "Внешний вид"), uiL("The object's colour and picture.", "Цвет и картинка объекта."), lookOpen) { lookOpen = !lookOpen }
        val current = obj.material.color
        if (lookOpen) {
        // colour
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
        ShineSliders(obj.material) { key, v -> onPatch(mapOf("objects" to mapOf(id to mapOf("material" to mapOf(key to v))))) }
        // 12.2.0 beta 6, Textures: the picture on this object, and its material slot
        Text(tr("Picture"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
        val tex = obj.material.texture
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            KitChip(selected = tex == null, onClick = { onTexture(null) }, label = { Text(tr("model's own")) })
            KitChip(selected = tex == "", onClick = { onTexture("") }, label = { Text(tr("none")) })
            for (pic in pictures) KitChip(selected = tex == pic, onClick = { onTexture(pic) }, label = { Text(pic.substringAfterLast('/'), maxLines = 1) })
        }
        if (pictures.isEmpty()) Text(tr("No pictures in the project yet. The Textures button of the Files tab adds or makes one."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        InspectorHeader(uiL("Material slot (advanced)", "Слот материала (для опытных)"), uiL("One named look that many objects can share.", "Один именованный вид для многих объектов."), slotOpen) { slotOpen = !slotOpen }
        if (slotOpen) {
        if (!canSlots) {
            Text(tr("A slot is a named material kept in a scene file. Open a scene file first (Save scene makes one)."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        } else {
            if (slotNames.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (n in slotNames) KitChip(selected = obj.material.slot == n, onClick = { onUseSlot(n) }, label = { Text(n, maxLines = 1) })
            }
            var slotName by remember(id) { mutableStateOf(obj.material.slot ?: "") }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(slotName, { slotName = it }, Modifier.weight(1f), singleLine = true, label = { Text(tr("Slot name (for example brick)")) })
                KitSoftBtn(onClick = { onMakeSlot(slotName) }) { Text(tr("Save as slot")) }
            }
            Text(tr("Save as slot keeps this object's picture and colour under that name. An existing slot of the same name changes, and every object that uses it with it."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        }
        if (editable) InspectorHeader(uiL("Code", "Код"), uiL("Your edits are written into the code. Tap Go to code to see the line.", "Изменения пишутся в код. «К коду» покажет строку."), codeOpen) { codeOpen = !codeOpen }
        if (editable && codeOpen) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Update the code as I edit"))
                    Text(tr("Written into the editor when you let go of a slider"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                Switch(checked = updateCode, onCheckedChange = onUpdateCode)
            }
            if (!updateCode) {
                KitSoftBtn(onClick = {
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
    Canvas(Modifier.fillMaxWidth().aspectRatio(360f / 240f).clip(RoundedCornerShape(3.dp)).background(Color(0xFF14171C)).border(1.dp, cs.outlineVariant, RoundedCornerShape(3.dp))) {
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
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(cs.surfaceContainerHigh)) {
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
