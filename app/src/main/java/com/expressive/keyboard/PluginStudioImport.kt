package com.expressive.keyboard

import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.rounded.*
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * 12.2.0 beta 4, PocketLight Phase 6.1: the Import model dialog of the Studio Files tab.
 *
 * The user picks the files of a model (a .glb, or a .gltf with its .bin and pictures, or a .obj with its .mtl and pictures). The dialog reads
 * them, shows what ModelImport.plan found (the files that would be written, what the model is made of, warnings for a cheap phone) and asks
 * for the licence, the author and the source. Import writes into the Studio's copy of the project; it is kept when the project is saved.
 * The rules are in ModelImport.kt and ModelInspect.kt, which have no Android classes.
 */

/** At most this many files in one pick (a glTF with many pictures); the rest are ignored and the dialog says so. */
private const val MAX_PICKED = 24

@Composable
internal fun ImportModelDialog(pkg: String, pluginId: String, onApply: (stored: String, files: Int) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var plan by remember { mutableStateOf<ModelImport.Plan?>(null) }
    var ignored by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var license by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        error = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val picked = uris.take(MAX_PICKED).map { readPicked(context, it) }
                    val existing = PluginPackage.list(pkg).map { it.path }.toSet()
                    ModelImport.plan(picked, existing) { p -> PluginPackage.bytes(pkg, p) }
                }
            }
            busy = false
            ignored = (uris.size - MAX_PICKED).coerceAtLeast(0)
            result.onSuccess { plan = it }.onFailure { error = it.message ?: it.javaClass.simpleName }
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        if (newPagesOn(context)) {
            Column(Modifier.fillMaxSize().background(NextBack).systemBarsPadding().imePadding().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Acts {
                    Act(Icons.Rounded.Close, "Close") { onClose() }
                    Text("Import a 3D model", color = Color.White, fontSize = 20.sp)
                }
                Text("Step 1: choose every file of the model. Step 2: check it. Step 3: import.", color = Color(0xFF9AA6B8), fontSize = 13.sp)
                Act(Icons.Rounded.FileOpen, "1. Choose files", main = plan == null, enabled = !busy) { picker.launch(arrayOf("*/*")) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = Color(0xFFFF7A7A), fontSize = 13.sp) }
                val p = plan
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (p != null) {
                        for (r in p.refused) Text(r, color = Color(0xFFFF7A7A), fontSize = 13.sp)
                        for (f in p.files) Text(f.path + "  " + ModelReport.sizeText(f.bytes.size) + (if (f.replaces) "  (replaces)" else ""), color = Color.White, fontSize = 13.sp)
                        for (r in p.reports) for (t in r.lines()) Text(t, color = Color(0xFF9AA6B8), fontSize = 12.sp)
                        Box1(license, "Licence, for example CC0", Modifier.fillMaxWidth()) { license = it }
                        Box1(author, "Author", Modifier.fillMaxWidth()) { author = it }
                        Box1(source, "Link where it came from", Modifier.fillMaxWidth()) { source = it }
                    }
                }
                if (p != null) Act(Icons.Rounded.Check, "3. Import", main = true, enabled = !busy && p.files.isNotEmpty() && p.reports.none { it.error != null }) {
                    runCatching { ModelImport.apply(pkg, p, ModelImport.Credit(license, author, source)) }
                        .onSuccess {
                            ScriptHost.log(pluginId, "import: ${p.files.size} files into ${ModelImport.FOLDER}")
                            for (f in p.files) GlTextureFiles.registerBytes(pluginId, f.path, f.bytes)
                            val replaced = p.files.filter { it.replaces }.map { it.path }.toSet()
                            StudioAddModels.request(pluginId, p.reports.filter { it.error == null && it.path !in replaced }.map { it.path })
                            onApply(it, p.files.size)
                        }
                        .onFailure { error = it.message ?: it.toString() }
                }
            }
        } else Surface(Modifier.fillMaxSize(), color = cs.surface) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, uiL("Close", "Закрыть")) }
                    Text(uiL("Import model", "Импорт модели"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    val p = plan
                    if (p != null) {
                        Button(
                            enabled = !busy && p.files.isNotEmpty() && p.reports.none { it.error != null },
                            onClick = {
                                runCatching { ModelImport.apply(pkg, p, ModelImport.Credit(license, author, source)) }
                                    .onSuccess {
                                        // the project's log (Log tab) says what went in; the MCP tool is shown in the MCP console instead
                                        ScriptHost.log(pluginId, "import: ${p.files.size} files into ${ModelImport.FOLDER} (" + p.files.joinToString { it.path.removePrefix(ModelImport.FOLDER) } + ")")
                                        for (r in p.reports) {
                                            ScriptHost.log(pluginId, "import: ${r.path} " + (if (r.error != null) "could not be read" else "${r.triangles} triangles, ${r.bones} bones, ${r.clips.size} clips, ${r.warnings.size} warnings"))
                                        }
                                        // beta 10: the Studio's scene shows the new files at once, and the models that were not there before go into the scene
                                        for (f in p.files) GlTextureFiles.registerBytes(pluginId, f.path, f.bytes)
                                        val replaced = p.files.filter { it.replaces }.map { it.path }.toSet()
                                        StudioAddModels.request(pluginId, p.reports.filter { it.error == null && it.path !in replaced }.map { it.path })
                                        onApply(it, p.files.size)
                                    }
                                    .onFailure { error = it.message ?: it.toString() }
                            }
                        ) { Text(uiL("Import", "Импортировать")) }
                        Spacer(Modifier.width(4.dp))
                    }
                }
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        uiL(
                            "Pick every file of the model at once: a .glb, or a .gltf with its .bin and pictures, or a .obj with its .mtl and pictures. They go into models/. Each file can be up to ${PluginPackage.IMPORT_LIMIT / 1048576} MB.",
                            "Выберите сразу все файлы модели: .glb, или .gltf вместе с .bin и картинками, или .obj вместе с .mtl и картинками. Они попадут в models/. Один файл до ${PluginPackage.IMPORT_LIMIT / 1048576} МБ."
                        ),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                    )
                    FilledTonalButton(enabled = !busy, onClick = { picker.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Rounded.Description, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (plan == null) uiL("Choose files", "Выбрать файлы") else uiL("Choose other files", "Выбрать другие файлы"))
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    error?.let { Text(it, color = cs.error, style = MaterialTheme.typography.bodySmall) }
                    val p = plan
                    if (p != null) {
                        if (ignored > 0) Text(uiL("$ignored files after the first $MAX_PICKED were ignored.", "Файлы после первых $MAX_PICKED пропущены: $ignored."), color = cs.error, style = MaterialTheme.typography.bodySmall)
                        for (r in p.refused) Text("$r", color = cs.error, style = MaterialTheme.typography.bodySmall)
                        if (p.files.isNotEmpty()) {
                            Text(uiL("Files that will be written", "Файлы, которые будут записаны"), style = MaterialTheme.typography.titleSmall)
                            for (f in p.files) {
                                Text(
                                    f.path + " · " + ModelReport.sizeText(f.bytes.size) + (if (f.replaces) " · " + uiL("replaces the file that is there", "заменяет имеющийся файл") else ""),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = if (f.replaces) cs.error else cs.onSurface
                                )
                            }
                        }
                        for (r in p.reports) {
                            Text(uiL("What the engine reads", "Что видит движок"), style = MaterialTheme.typography.titleSmall)
                            for (line in r.lines()) {
                                val bad = line.startsWith("Warning:") || line.startsWith("Missing") || line.startsWith("Could not")
                                Text(line, style = MaterialTheme.typography.bodySmall, color = if (bad) cs.error else cs.onSurface)
                            }
                        }
                        if (p.reports.isNotEmpty()) {
                            Text(uiL("Licence of the model (kept in models/<name>.license.json)", "Лицензия модели (хранится в models/<имя>.license.json)"), style = MaterialTheme.typography.titleSmall)
                            OutlinedTextField(license, { license = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(uiL("Licence, for example CC0 or CC-BY 4.0", "Лицензия, например CC0 или CC-BY 4.0")) })
                            OutlinedTextField(author, { author = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(uiL("Author", "Автор")) })
                            OutlinedTextField(source, { source = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(uiL("Where it came from (a link)", "Откуда модель (ссылка)")) })
                            if (license.isBlank()) Text(
                                uiL("A model of someone else without a stated licence should stay out of a project you share.", "Чужая модель без указанной лицензии не должна попадать в проект, которым вы делитесь."),
                                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One picked file: its name and its bytes (null when it cannot be read or is longer than [PluginPackage.IMPORT_LIMIT]). */
internal fun readPicked(context: Context, uri: Uri): ModelImport.Picked {
    val name = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    val bytes = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0
            var tooBig = false
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > PluginPackage.IMPORT_LIMIT) { tooBig = true; break }
                out.write(buf, 0, n)
            }
            if (tooBig) null else out.toByteArray()
        }
    }.getOrNull()
    return ModelImport.Picked(name, bytes)
}
