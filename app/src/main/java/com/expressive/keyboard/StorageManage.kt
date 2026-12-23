package com.expressive.keyboard

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class StorageItem(val title: String, val note: String, val files: (Context) -> List<File>)

private fun safeId(id: String) = id.replace(Regex("[^A-Za-z0-9._-]"), "_")

/** Media folders whose plugin file is gone. A plugin that only failed to load still has its file, so it is kept. */
private fun leftovers(c: Context): List<File> {
    val stored = File(c.filesDir, "plugins").listFiles { f -> f.name.endsWith(".json") || f.name.endsWith(".json.bak") }
        ?.map { it.name.removeSuffix(".bak").removeSuffix(".json") }.orEmpty()
    val builtIn = PluginRepository.plugins.filter { it.builtIn }.map { it.id }
    val keep = (stored + builtIn).map { "p_" + safeId(it) }.toSet()
    return File(c.filesDir, "plugin_media").listFiles()?.filter { it.name !in keep }.orEmpty()
}

private val STORAGE_ITEMS = listOf(
    StorageItem("Previous project versions", "The safety copies made before each save") { c ->
        File(c.filesDir, "plugins").listFiles { f -> f.name.endsWith(".bak") || f.name.endsWith(".tmp") }?.toList().orEmpty()
    },
    StorageItem("Cache", "Temporary files, made again when needed") { c -> c.cacheDir.listFiles()?.toList().orEmpty() },
    StorageItem("Packed 3D models", "Built again with Pack models in the Studio") { c -> File(c.filesDir, "plpack").listFiles()?.toList().orEmpty() },
    StorageItem("Leftover plugin files", "Files of plugins that are no longer installed", ::leftovers)
)

private fun sizeOf(f: File): Long = f.walkTopDown().filter { it.isFile }.sumOf { it.length() }

private fun mb(b: Long) = String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0)

@Composable
internal fun StorageSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableStateOf(0) }
    var confirm by remember { mutableStateOf<Int?>(null) }
    var sizes by remember { mutableStateOf<List<Long>>(emptyList()) }
    LaunchedEffect(tick) {
        sizes = withContext(Dispatchers.IO) {
            STORAGE_ITEMS.map { i -> runCatching { i.files(context).sumOf(::sizeOf) }.getOrDefault(0L) } +
                runCatching { AutoBackup.storedSize(context) }.getOrDefault(0L)
        }
    }
    val titles = STORAGE_ITEMS.map { it.title to it.note } + ("Automatic backups" to "Every automatic backup file in Download")
    SettingsSection("Storage") {
        titles.forEachIndexed { i, (title, note) ->
            val size = sizes.getOrNull(i)
            ActionItem(Icons.Rounded.DeleteForever, title, (size?.let { mb(it) + " · " } ?: "") + tr(note), onClick = {
                if (size != null && size > 0L) confirm = i
            })
        }
    }
    confirm?.let { i ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(tr("Delete {0}?", tr(titles[i].first))) },
            text = { Text(tr("This cannot be undone.")) },
            confirmButton = {
                Button(onClick = {
                    confirm = null
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                if (i < STORAGE_ITEMS.size) STORAGE_ITEMS[i].files(context).forEach { it.deleteRecursively() }
                                else AutoBackup.deleteAll(context)
                            }
                        }
                        tick++
                    }
                }) { Text(tr("Delete")) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(tr("Cancel")) } }
        )
    }
}
