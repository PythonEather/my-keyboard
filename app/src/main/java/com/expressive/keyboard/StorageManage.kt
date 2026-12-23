package com.expressive.keyboard

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Root(val name: String, val dir: File)

private fun roots(c: Context) = listOfNotNull(
    Root("App data", c.dataDir), c.getExternalFilesDir(null)?.let { Root("External files", it) }, c.externalCacheDir?.let { Root("External cache", it) }
)

private fun isLink(f: File): Boolean = java.nio.file.Files.isSymbolicLink(f.toPath())
private fun sizeOf(f: File): Long = if (isLink(f)) 0L else if (f.isDirectory) f.listFiles()?.sumOf { sizeOf(it) } ?: 0L else f.length()
private fun mb(b: Long) = if (b < 1048576) String.format(java.util.Locale.US, "%.1f KB", b / 1024.0) else String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0)

/** Never follows a link out of the folder being removed. */
private fun wipe(f: File) {
    if (!isLink(f) && f.isDirectory) f.listFiles()?.forEach { wipe(it) }
    f.delete()
}

/** Losing these loses projects, settings or learned words. */
private fun risky(f: File): Boolean {
    val p = f.path
    return p.contains("/shared_prefs") || p.contains("/databases") || p.contains("/files/plugins") || f.name == "files" || f.name == "plugin_media"
}

private fun leftovers(c: Context): List<File> {
    val stored = File(c.filesDir, "plugins").listFiles { f -> f.name.endsWith(".json") || f.name.endsWith(".json.bak") }
        ?.map { it.name.removeSuffix(".bak").removeSuffix(".json") }.orEmpty()
    val keep = (stored + PluginRepository.plugins.filter { it.builtIn }.map { it.id }).map { "p_" + it.replace(Regex("[^A-Za-z0-9._-]"), "_") }.toSet()
    return File(c.filesDir, "plugin_media").listFiles()?.filter { it.name !in keep }.orEmpty()
}

private class Tool(val title: String, val note: String, val files: (Context) -> List<File>)

private val TOOLS = listOf(
    Tool("Clear every cache", "App, code and external cache") { c -> listOfNotNull(c.cacheDir, c.codeCacheDir, c.externalCacheDir).flatMap { it.listFiles()?.toList().orEmpty() } },
    Tool("Old project versions", "The safety copies made before each save") { c -> File(c.filesDir, "plugins").listFiles { f -> f.name.endsWith(".bak") || f.name.endsWith(".tmp") }?.toList().orEmpty() },
    Tool("Packed 3D models", "Built again with Pack models") { c -> File(c.filesDir, "plpack").listFiles()?.toList().orEmpty() },
    Tool("Leftover plugin files", "Files of plugins that are gone", ::leftovers),
    Tool("Unfinished downloads and temp files", ".tmp and .part files anywhere in the app") { c -> roots(c).flatMap { r -> r.dir.walkTopDown().onEnter { !isLink(it) }.filter { it.isFile && (it.name.endsWith(".tmp") || it.name.endsWith(".part")) }.toList() } }
)

@Composable
internal fun StorageSection() {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var total by remember { mutableStateOf("…") }
    LaunchedEffect(open) { total = withContext(Dispatchers.IO) { mb(runCatching { roots(context).sumOf { sizeOf(it.dir) } }.getOrDefault(0L)) } }
    BigCard("Storage manager", tr("{0} used by the keyboard", total)) { open = true }
    if (open) StoragePage { open = false }
}

@Composable
private fun StoragePage(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    var dir by remember { mutableStateOf<File?>(null) }
    var tick by remember { mutableStateOf(0) }
    var rows by remember { mutableStateOf<List<Pair<File, Long>>>(emptyList()) }
    var tools by remember { mutableStateOf<List<Long>>(emptyList()) }
    var backups by remember { mutableStateOf(0L) }
    var picked by remember { mutableStateOf(setOf<File>()) }
    var doomed by remember { mutableStateOf<List<File>?>(null) }
    var doBackups by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf<File?>(null) }
    val top = roots(context)

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        val f = saving
        saving = null
        if (uri != null && f != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { o -> f.inputStream().use { it.copyTo(o) } } }.isSuccess }
            Toast.makeText(context, tr(if (ok) "Saved" else "Export failed"), Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(tab, dir, tick) {
        busy = true
        picked = emptySet()
        rows = emptyList()
        withContext(Dispatchers.IO) {
            runCatching {
                when (tab) {
                    0 -> rows = (dir?.listFiles()?.toList() ?: top.map { it.dir }).map { it to sizeOf(it) }.sortedByDescending { it.second }
                    1 -> rows = top.flatMap { r -> r.dir.walkTopDown().onEnter { !isLink(it) }.filter { it.isFile && !isLink(it) }.toList() }
                        .map { it to it.length() }.sortedByDescending { it.second }.take(60)
                    else -> {
                        tools = TOOLS.map { t -> t.files(context).sumOf { sizeOf(it) } }
                        backups = AutoBackup.storedSize(context)
                    }
                }
            }
        }
        busy = false
    }
    fun label(f: File) = top.firstOrNull { it.dir == f }?.name ?: f.name

    FullPage("Storage manager", onClose) {
        BackHandler(enabled = tab == 0 && dir != null) { dir = dir?.let { d -> if (top.any { it.dir == d }) null else d.parentFile } }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Browse", "Biggest", "Tools").forEachIndexed { i, t -> FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(tr(t)) }) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
        if (tab == 0) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (dir != null) IconButton(onClick = { dir = dir?.let { d -> if (top.any { it.dir == d }) null else d.parentFile } }) { Icon(Icons.Rounded.ArrowUpward, null) }
                Text(dir?.path?.removePrefix(context.dataDir.path)?.ifEmpty { "/" } ?: tr("All storage"), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (tab == 2) Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TOOLS.forEachIndexed { i, t ->
                val size = tools.getOrNull(i) ?: 0L
                RoundCard(t.title) {
                    Text(mb(size) + " · " + tr(t.note))
                    FilledTonalButton(enabled = size > 0L, onClick = { doomed = t.files(context) }) { Text(tr("Clean")) }
                }
            }
            RoundCard("Automatic backups") {
                Text(mb(backups))
                FilledTonalButton(enabled = backups > 0L, onClick = { doBackups = true }) { Text(tr("Delete all")) }
            }
        } else {
            val biggest = rows.maxOfOrNull { it.second }?.coerceAtLeast(1L) ?: 1L
            LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(rows) { (f, size) ->
                    val isRoot = top.any { it.dir == f }
                    Surface(shape = RoundedCornerShape(20.dp), color = if (f in picked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.fillMaxWidth().clickable { if (tab == 0 && f.isDirectory && !isLink(f)) dir = f }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (!isRoot) Checkbox(checked = f in picked, onCheckedChange = { picked = if (it) picked + f else picked - f })
                            Icon(if (f.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Description, null, Modifier.padding(horizontal = 6.dp))
                            Column(Modifier.weight(1f)) {
                                Text(label(f) + if (risky(f)) "  ⚠" else "", fontWeight = FontWeight.Bold)
                                Text(mb(size), style = MaterialTheme.typography.bodySmall)
                                LinearProgressIndicator(progress = { size.toFloat() / biggest }, modifier = Modifier.fillMaxWidth())
                            }
                            if (f.isFile) IconButton(onClick = { saving = f; save.launch(f.name) }) { Icon(Icons.Rounded.Download, null) }
                        }
                    }
                }
            }
            if (picked.isNotEmpty()) Button(onClick = { doomed = picked.toList() }, modifier = Modifier.fillMaxWidth().padding(16.dp).height(56.dp)) {
                Text(tr("Delete {0} item(s)", picked.size))
            }
        }
    }

    doomed?.let { list ->
        val danger = list.any { risky(it) }
        var typed by remember(list) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { doomed = null },
            title = { Text(tr("Delete {0} item(s)", list.size)) },
            text = {
                Column {
                    Text(list.take(6).joinToString("\n") { it.name })
                    Text(tr(if (danger) "Warning: this can erase projects, settings or learned words. Type DELETE to go on." else "This cannot be undone."))
                    if (danger) OutlinedTextField(typed, { typed = it }, singleLine = true)
                }
            },
            confirmButton = {
                Button(enabled = !danger || typed.trim() == "DELETE", onClick = {
                    doomed = null
                    scope.launch {
                        withContext(Dispatchers.IO) { list.forEach { runCatching { wipe(it) } } }
                        if (list.any { it.path.contains("/files/") || it.name == "files" }) PluginRepository.reload(context)
                        tick++
                    }
                }) { Text(tr("Delete")) }
            },
            dismissButton = { TextButton(onClick = { doomed = null }) { Text(tr("Cancel")) } }
        )
    }
    if (doBackups) AlertDialog(
        onDismissRequest = { doBackups = false },
        title = { Text(tr("Delete every automatic backup?")) },
        confirmButton = { Button(onClick = { doBackups = false; scope.launch { withContext(Dispatchers.IO) { runCatching { AutoBackup.deleteAll(context) } }; tick++ } }) { Text(tr("Delete")) } },
        dismissButton = { TextButton(onClick = { doBackups = false }) { Text(tr("Cancel")) } }
    )
}
