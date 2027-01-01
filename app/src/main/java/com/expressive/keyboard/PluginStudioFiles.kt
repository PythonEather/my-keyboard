package com.expressive.keyboard

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Plugin Studio for plugins with several files (a zip, or a plugin made in Studio): the file list, the file editor,
// new maps and entities, and the map preview. The rules for the files are in PluginPackage.kt and WorldFiles.kt.

/** Longer files are not opened in the phone editor (the text field gets slow). */
private const val FILE_EDITOR_LIMIT = 250_000
private const val MAP_VIEW_W = 360
private const val MAP_VIEW_H = 270

private enum class NewKind { FILE, MAP, ENTITY }

@Composable
internal fun StudioFilesTab(
    pkg: String,
    editable: Boolean,
    onChange: (String) -> Unit,
    onOpenMain: () -> Unit,
    onPreviewMap: (String) -> Unit,
    /** beta 63: opens a scene file (scenes/<name>.json) in the Scene tab. */
    onOpenScene: (String) -> Unit = {},
    onBuildZip: () -> Unit,
    onExportGame: () -> Unit,
    plugin: KeyboardPlugin,
    showTextures: Boolean = true,
    showSounds: Boolean = true,
    showImport: Boolean = true
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val entries = remember(pkg) { runCatching { PluginPackage.list(pkg) }.getOrDefault(emptyList()) }
    // problems of the map, entity and scene files, found when the list is built
    val problems = remember(pkg) {
        val out = HashMap<String, List<String>>()
        for (e in entries) {
            if (!WorldFiles.isWorldPath(e.path) && !SceneFile.isScenePath(e.path) && !Terrain.isTerrainPath(e.path)) continue
            val text = runCatching { PluginPackage.read(pkg, e.path) }.getOrNull() ?: continue
            val list = runCatching { WorldFiles.check(e.path, text) }.getOrDefault(emptyList())
            if (list.isNotEmpty()) out[e.path] = list
        }
        out
    }
    var editing by remember { mutableStateOf<String?>(null) }
    var viewing by remember { mutableStateOf<String?>(null) }
    viewing?.let { ModelViewDialog(it, pkg) { viewing = null } }
    var adding by remember { mutableStateOf<NewKind?>(null) }
    var importing by remember { mutableStateOf(false) }
    var texturing by remember { mutableStateOf(false) }
    var soundLab by remember { mutableStateOf(false) }
    if (soundLab) SoundLabDialog(pkg = pkg, pluginId = plugin.id, onChange = onChange, onClose = { soundLab = false })
    var removing by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var packing by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            tr("The files of this plugin. The main script is in the Code tab. A map is a file in maps/, a thing you can place many times is a file in entities/, and models go in models/. The script reads a map with kb.loadMap(\"maps/name.json\"), and the Scene tab draws it."),
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (editable) {
                if (showImport) KitSoftBtn(onClick = { importing = true }) { Icon(Icons.Rounded.ViewInAr, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(uiL("Import model", "Импорт модели")) }
                if (showTextures) KitSoftBtn(onClick = { texturing = true }) { Icon(Icons.Rounded.Image, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(uiL("Textures", "Текстуры")) }
                if (showSounds) KitSoftBtn(onClick = { soundLab = true }) { Text(uiL("Sound Lab", "Звуки")) }
                KitSoftBtn(onClick = { adding = NewKind.MAP }) { Icon(Icons.Rounded.Map, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(tr("New map")) }
                KitSoftBtn(onClick = { adding = NewKind.ENTITY }) { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(tr("New entity")) }
                KitSoftBtn(onClick = { adding = NewKind.FILE }) { Icon(Icons.Rounded.Description, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(tr("New file")) }
            }
            KitSoftBtn(onClick = onBuildZip) { Icon(Icons.Rounded.Archive, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(tr("Build .zip")) }
            KitSoftBtn(onClick = onExportGame) { Text(uiL("Export for APK", "Экспорт для APK")) }
        }
        // 12.1.0 beta 50: packs the models of the installed plugin (what a game start reads), not unsaved Studio edits
        if (plugin.files.keys.any { PackStore.isModel(it) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KitSoftBtn(enabled = !packing, onClick = {
                    packing = true
                    val app = context.applicationContext
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                var pictures = 0
                                val encode = { b: ByteArray -> TextureEncoder.encode(b).also { if (it != null) pictures++ } }
                                val models = PackStore.build(PackStore.file(app.filesDir, plugin.id), plugin.files.keys, encode) { path ->
                                    if (GlTextureFiles.register(app, plugin, path)) GlTextureFiles.get(plugin.id, path)?.load?.invoke() else null
                                }
                                models to pictures
                            }
                        }
                        packing = false
                        val msg = result.fold(
                            { uiL("Packed ${it.first.first}, skipped ${it.first.second}, pictures ${it.second}", "Упаковано ${it.first.first}, пропущено ${it.first.second}, картинок ${it.second}") },
                            { uiL("Packing failed", "Не удалось упаковать") + ": " + it.javaClass.simpleName }
                        )
                        Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
                    }
                }) { Text(uiL("Pack models", "Упаковать модели")) }
                KitSoftBtn(enabled = !packing, onClick = {
                    PackStore.file(context.applicationContext.filesDir, plugin.id).delete()
                    Toast.makeText(context, uiL("Pack removed", "Пакет удалён"), Toast.LENGTH_SHORT).show()
                }) { Text(uiL("Remove pack", "Удалить пакет")) }
            }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(cs.surfaceContainerHigh)) {
            entries.forEach { e ->
                val list = problems[e.path].orEmpty()
                Row(
                    Modifier.fillMaxWidth().clickable {
                        if (e.kind == PluginPackage.Kind.MAIN) {
                            onOpenMain()
                        } else if (e.kind == PluginPackage.Kind.BINARY || e.big) {
                            Toast.makeText(context, tr("This file is not text: it cannot be edited here"), Toast.LENGTH_SHORT).show()
                        } else {
                            editing = e.path
                        }
                    }.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        if (WorldFiles.isMapPath(e.path)) Icons.Rounded.Map else if (SceneFile.isScenePath(e.path)) Icons.Rounded.Layers else Icons.Rounded.Description, null,
                        Modifier.size(18.dp), tint = if (list.isNotEmpty()) cs.error else cs.onSurfaceVariant
                    )
                    Column(Modifier.weight(1f)) {
                        Text(e.path, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), maxLines = 1)
                        val kindText = when (e.kind) {
                            PluginPackage.Kind.MANIFEST -> tr("manifest")
                            PluginPackage.Kind.MAIN -> tr("main script")
                            PluginPackage.Kind.TEXT -> tr("text")
                            PluginPackage.Kind.BINARY -> tr("not text")
                        }
                        Text(
                            kindText + (if (e.big) "" else " · " + (e.bytes / 1024 + 1) + " KB") + (if (list.isNotEmpty()) " · " + list.size else ""),
                            style = MaterialTheme.typography.labelSmall, color = if (list.isNotEmpty()) cs.error else cs.onSurfaceVariant
                        )
                    }
                    if (listOf(".glb", ".gltf", ".obj").any { e.path.endsWith(it, ignoreCase = true) }) {
                        IconButton(onClick = { viewing = e.path }, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.ViewInAr, tr("View model"), Modifier.size(20.dp)) }
                    }
                    if (WorldFiles.isMapPath(e.path)) {
                        IconButton(onClick = { onPreviewMap(e.path) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.Visibility, tr("Preview"), Modifier.size(20.dp)) }
                    }
                    if (SceneFile.isScenePath(e.path) && e.kind == PluginPackage.Kind.TEXT && !e.big) {
                        IconButton(onClick = { onOpenScene(e.path) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.Visibility, tr("Open in Scene"), Modifier.size(20.dp)) }
                    }
                    if (editable && e.kind != PluginPackage.Kind.MANIFEST && e.kind != PluginPackage.Kind.MAIN) {
                        IconButton(onClick = { removing = e.path }, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.Delete, tr("Remove"), Modifier.size(20.dp)) }
                    }
                }
            }
        }
        problems.entries.take(4).forEach { (path, list) ->
            list.take(3).forEach { Text("$path: $it", style = MaterialTheme.typography.bodySmall, color = cs.error) }
        }
        Text(
            tr("Changes stay in the Studio until you press Update plugin. Build .zip saves the whole plugin as a .zip you can share or import again."),
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
        )
    }

    if (importing) {
        ImportModelDialog(
            pkg = pkg,
            pluginId = plugin.id,
            onApply = { stored, count ->
                onChange(stored)
                importing = false
                Toast.makeText(context, uiL("Files imported into models/: $count. Save the project to keep them.", "Файлов импортировано в models/: $count. Сохраните проект, чтобы они остались."), Toast.LENGTH_LONG).show()
            },
            onClose = { importing = false }
        )
    }
    if (texturing) {
        TexturesDialog(
            pkg = pkg,
            pluginId = plugin.id,
            onChange = { stored -> onChange(stored) },
            onClose = { texturing = false }
        )
    }
    editing?.let { path ->
        FileEditDialog(
            path = path, pkg = pkg, editable = editable,
            onSave = { text -> onChange(PluginPackage.write(pkg, path, text)); editing = null },
            onClose = { editing = null }
        )
    }
    adding?.let { kind ->
        AddFileDialog(
            kind = kind,
            onAdd = { raw ->
                val stored = when (kind) {
                    NewKind.FILE -> PluginPackage.add(pkg, raw, "")
                    NewKind.MAP -> {
                        val n = WorldFiles.safeName(raw) ?: throw IllegalArgumentException("A name: letters, digits, _ and - only (up to 40)")
                        PluginPackage.add(pkg, "maps/$n.json", WorldFiles.newMapText(n))
                    }
                    NewKind.ENTITY -> {
                        val n = WorldFiles.safeName(raw) ?: throw IllegalArgumentException("A name: letters, digits, _ and - only (up to 40)")
                        PluginPackage.add(pkg, "entities/$n.json", WorldFiles.newEntityText(n))
                    }
                }
                onChange(stored)
                adding = null
            },
            onClose = { adding = null }
        )
    }
    removing?.let { path ->
        KitDialog(
            onDismissRequest = { removing = null },
            title = { Text(tr("Remove the file?")) },
            text = { Text(path) },
            confirmButton = {
                KitSoftBtn(onClick = {
                    runCatching { PluginPackage.remove(pkg, path) }
                        .onSuccess { onChange(it) }
                        .onFailure { Toast.makeText(context, it.message ?: "", Toast.LENGTH_LONG).show() }
                    removing = null
                }) { Text(tr("Remove"), color = cs.error) }
            },
            dismissButton = { KitSoftBtn(onClick = { removing = null }) { Text(tr("Cancel")) } }
        )
    }
}

@Composable
private fun FileEditDialog(path: String, pkg: String, editable: Boolean, onSave: (String) -> Unit, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val initial = remember(path) { runCatching { PluginPackage.read(pkg, path) }.getOrNull().orEmpty() }
    var tfv by remember(path) { mutableStateOf(TextFieldValue(if (initial.length > FILE_EDITOR_LIMIT) "" else initial)) }
    var error by remember(path) { mutableStateOf<String?>(null) }
    val tooBig = initial.length > FILE_EDITOR_LIMIT
    val check = remember(tfv.text) { if (tooBig) emptyList() else runCatching { WorldFiles.check(path, tfv.text) }.getOrDefault(emptyList()) }
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp, color = cs.onSurface)
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = cs.surface) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, tr("Close")) }
                    Text(path, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace), maxLines = 1)
                    if (editable && !tooBig) {
                        KitBtn(onClick = {
                            runCatching { onSave(tfv.text) }.onFailure { error = it.message ?: it.toString() }
                        }) { Text(tr("Done")) }
                        Spacer(Modifier.width(4.dp))
                    }
                }
                error?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = cs.error, style = MaterialTheme.typography.bodySmall) }
                check.take(3).forEach { Text("$it", Modifier.padding(horizontal = 16.dp, vertical = 2.dp), color = cs.error, style = MaterialTheme.typography.bodySmall) }
                if (tooBig) {
                    Text(
                        tr("This file is {0} characters: too long for the phone editor. Change it in Termux or on a computer and import the .zip again.", initial.length),
                        Modifier.padding(16.dp), color = cs.onSurfaceVariant
                    )
                } else {
                    OutlinedTextField(
                        value = tfv, onValueChange = { tfv = it }, readOnly = !editable, textStyle = mono,
                        modifier = Modifier.fillMaxWidth().weight(1f).padding(8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AddFileDialog(kind: NewKind, onAdd: (String) -> Unit, onClose: () -> Unit) {
    var name by remember(kind) { mutableStateOf("") }
    var error by remember(kind) { mutableStateOf<String?>(null) }
    KitDialog(
        onDismissRequest = onClose,
        title = { Text(when (kind) { NewKind.MAP -> tr("New map"); NewKind.ENTITY -> tr("New entity"); NewKind.FILE -> tr("New file") }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it; error = null }, singleLine = true,
                    label = { Text(if (kind == NewKind.FILE) tr("File name, for example lib/util.lua") else tr("Name, for example village")) },
                    isError = error != null
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (kind == NewKind.MAP) Text(tr("It is saved as maps/<name>.json"), style = MaterialTheme.typography.bodySmall)
                if (kind == NewKind.ENTITY) Text(tr("It is saved as entities/<name>.json"), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            KitSoftBtn(onClick = { runCatching { onAdd(name.trim()) }.onFailure { error = it.message ?: it.toString() } }, enabled = name.isNotBlank()) { Text(tr("Add")) }
        },
        dismissButton = { KitSoftBtn(onClick = onClose) { Text(tr("Cancel")) } }
    )
}

// ------------------------------------------------------------------------------------------------ scene tab with maps

/**
 * The Scene tab of a plugin with files: a choice between the scene the plugin is running and every map file of the plugin.
 * [running] draws the usual scene explorer.
 */
@Composable
internal fun StudioSceneOrMaps(pkg: String, mapRequest: String?, onMapRequestHandled: () -> Unit, running: @Composable () -> Unit) {
    val maps = remember(pkg) { runCatching { PluginPackage.list(pkg) }.getOrDefault(emptyList()).map { it.path }.filter { WorldFiles.isMapPath(it) } }
    var choice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(mapRequest) {
        if (mapRequest != null) { choice = mapRequest; onMapRequestHandled() }
    }
    val shown = choice?.takeIf { it in maps }
    Column(Modifier.fillMaxSize()) {
        if (maps.isNotEmpty()) {
            // 12.2.0 beta 34: one thin strip of small tabs (the same as the docked editor's), not a row of big chips, so the scene keeps the room
            val strip = MaterialTheme.colorScheme.surfaceContainerHigh
            Row(
                Modifier.fillMaxWidth().background(strip).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                StudioDockTab(tr("Running scene"), shown == null) { choice = null }
                maps.forEach { m -> StudioDockTab(m.removePrefix("maps/").removeSuffix(".json"), shown == m) { choice = m } }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (shown == null) running() else StudioMapPreview(pkg, shown)
        }
    }
}

private class MapBuilt(val spec: SceneSpec, val notes: List<String>, val total: Int)

private class MapHolder {
    var orbit: ScenePreview.OrbitCamera? = null
}

@Composable
private fun StudioMapPreview(pkg: String, path: String) {
    val cs = MaterialTheme.colorScheme
    var built by remember(pkg, path) { mutableStateOf<Result<MapBuilt>?>(null) }
    LaunchedEffect(pkg, path) {
        built = withContext(Dispatchers.Default) {
            runCatching {
                val text = PluginPackage.read(pkg, path) ?: throw IllegalArgumentException("There is no file \"$path\"")
                val resolved = WorldFiles.resolve(WorldFiles.parseMap(path, text)) { p -> PluginPackage.read(pkg, p) }
                val preview = WorldFiles.preview(resolved)
                val spec = SceneParser.parse(preview.scene) ?: throw IllegalArgumentException("The map has nothing to draw")
                MapBuilt(spec, preview.notes, resolved.objects.size)
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val r = built
        when {
            r == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            r.isFailure -> Text("" + (r.exceptionOrNull()?.message ?: ""), color = cs.error)
            else -> {
                val b = r.getOrThrow()
                MapViewport(pkg, b)
                Text(
                    path + " · " + b.total + " " + tr("objects"),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = cs.onSurfaceVariant
                )
                b.notes.take(8).forEach { Text("$it", style = MaterialTheme.typography.bodySmall, color = cs.error) }
            }
        }
    }
}

@Composable
private fun MapViewport(pkg: String, b: MapBuilt) {
    val cs = MaterialTheme.colorScheme
    val cache = remember(b) { ScenePreview.ModelCache(b.spec) { p -> PluginPackage.bytes(pkg, p) } }
    val state = remember(b) { b.spec.initial.copy() }
    val holder = remember(b) { MapHolder() }
    var camTick by remember(b) { mutableIntStateOf(0) }
    var useMapCamera by remember(b) { mutableStateOf(false) }
    var selected by remember(b) { mutableStateOf<String?>(null) }
    var frame by remember(b) { mutableStateOf<ScenePreview.Frame?>(null) }
    var bitmap by remember(b) { mutableStateOf<ImageBitmap?>(null) }
    var viewSize by remember { mutableStateOf(IntSize(1, 1)) }

    LaunchedEffect(b, camTick, selected, useMapCamera) {
        val result = StudioRenderGate.run {
            val cam = if (useMapCamera) state.camera else {
                val o = holder.orbit ?: ScenePreview.frameAll(state, cache).also { holder.orbit = it }
                o.toCamera()
            }
            ScenePreview.render(state, cache, cam, MAP_VIEW_W, MAP_VIEW_H, selected)
        }
        frame = result
        bitmap = Bitmap.createBitmap(result.pixels, MAP_VIEW_W, MAP_VIEW_H, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        KitChip(selected = !useMapCamera, onClick = { useMapCamera = false; camTick++ }, label = { Text(tr("Orbit view")) }, leadingIcon = { Icon(Icons.Rounded.ViewInAr, null, Modifier.size(16.dp)) })
        KitChip(selected = useMapCamera, onClick = { useMapCamera = true; camTick++ }, label = { Text(tr("Map camera")) }, leadingIcon = { Icon(Icons.Rounded.Videocam, null, Modifier.size(16.dp)) })
        Spacer(Modifier.weight(1f))
        IconButton(onClick = {
            holder.orbit = ScenePreview.frameAll(state, cache, holder.orbit ?: ScenePreview.OrbitCamera())
            useMapCamera = false; camTick++
        }) { Icon(Icons.Rounded.CenterFocusStrong, tr("Frame all")) }
    }
    // 12.2.0 beta 36: in landscape a full-width 4:3 picture was taller than the screen and its drag gesture took every swipe, so the page
    // could not be scrolled. The picture now keeps to 60% of the screen height and sits in the middle; a swipe beside it scrolls the page.
    val capH = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.6f).dp
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    Box(
        Modifier.heightIn(max = capH).aspectRatio(MAP_VIEW_W.toFloat() / MAP_VIEW_H).clip(RoundedCornerShape(3.dp)).background(Color(0xFF20242B))
            .onSizeChanged { viewSize = it }
            .pointerInput(b, useMapCamera) {
                detectTransformGestures { _, pan, zoom, _ ->
                    if (!useMapCamera) {
                        val o = holder.orbit ?: ScenePreview.frameAll(state, cache).also { holder.orbit = it }
                        o.turn(pan.x * 0.4f, pan.y * 0.4f)
                        if (zoom != 1f) o.zoom(zoom)
                        camTick++
                    }
                }
            }
            .pointerInput(b) {
                detectTapGestures { off ->
                    val f = frame ?: return@detectTapGestures
                    val x = (off.x / viewSize.width * f.w).toInt()
                    val y = (off.y / viewSize.height * f.h).toInt()
                    selected = f.pick(x, y)
                }
            }
    ) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.Low) }
        val f = frame
        Text(
            tr("map file") + " · " + state.objects.size + " " + tr("objects") + (if (f != null && f.drawn >= 0 && f.triangles > 45_000) " · " + tr("thinned out for speed") else ""),
            Modifier.align(Alignment.BottomStart).padding(8.dp).background(Color(0x66000000), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
            color = Color.White, style = MaterialTheme.typography.labelSmall
        )
    }
    }
    Text(
        tr("Drag to turn, pinch to zoom, tap an object to select it. This is a quick look at shapes, places and colours; pictures and shaders are not drawn."),
        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
    )
    val sel = selected?.let { state.objects[it] }
    if (sel != null) {
        Text(
            sel.id + "  ←  " + sel.model + "\npos " + sel.pos.joinToString(", ") { SceneSource.fmt(it) },
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
        )
    }
    val problems = remember(frame) { cache.problemList() }
    problems.forEach { Text("$it", style = MaterialTheme.typography.bodySmall, color = cs.error) }
}
