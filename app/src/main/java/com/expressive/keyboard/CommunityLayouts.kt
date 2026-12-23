package com.expressive.keyboard

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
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
import android.content.Intent
import android.widget.Toast
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString

internal const val LAYOUT_SUFFIX = ".layout.json"

/** Downloads a published layout, checks it is the file the catalog lists and returns its text. */
private suspend fun fetchLayout(c: Context, e: CommunityEntry): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val tmp = File.createTempFile("layout", ".tmp", c.cacheDir)
        try {
            PluginLink.download(CommunityCatalog.fileUrl(e), tmp, CommunityCatalog.MAX_SINGLE_BYTES)
            check(CommunityCatalog.sha256Hex(tmp) == e.sha256) { "The file does not match the catalog" }
            JSONObject(tmp.readText()).getString("layout_text")
        } finally {
            tmp.delete()
        }
    }
}

/**
 * 12.2.0 beta 109: layouts that people publish go through the same GitHub catalog as plugins: a small .layout.json file,
 * an issue, and the maintainer's merge. Copy and paste stays for sending one directly.
 */
@Composable
internal fun LayoutShare() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val settings by KeyboardPrefs.observe()
    val languages = remember(settings.languages, settings.langLayouts, Languages.extra) { Languages.enabled(settings) }
    var langId by remember { mutableStateOf(languages.first().id) }
    val lang = languages.firstOrNull { it.id == langId } ?: languages.first()
    val user = settings.userLayoutMap
    val pageIds = remember(lang, user) { LayoutSlots.pageIds(lang) }
    val mine = remember(lang, user, settings) {
        val sb = StringBuilder(FullLayouts.BEGIN).append('\n')
        for (p in 0..2) {
            if (p > 0) sb.append('\n')
            val saved = user[FullLayouts.id(pageIds[p])]
            val body = if (saved != null) FullLayouts.pageBody(saved) else FullLayouts.exportRows(
                KeyboardLayouts.rows(
                    lang, p, settings.showNumberRow && p == 0, settings.showGlobeKey, settings.showEmojiKey, settings.punctuationKeys,
                    languages.map { it.label }, settings.spaceLeftKey, settings.spaceRightKey, user
                )
            ).trim('\n')
            sb.append(body).append('\n')
        }
        sb.append(FullLayouts.END).toString()
    }
    var view by remember { mutableStateOf("browse") }
    var pasted by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var before by remember { mutableStateOf<Map<String, List<String>?>?>(null) }
    var preview by remember { mutableStateOf<Pair<String, String>?>(null) }
    var name by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var about by remember { mutableStateOf("") }
    fun toast(t: String) = Toast.makeText(context, t, Toast.LENGTH_LONG).show()

    fun apply(text: String) {
        val parsed = FullLayouts.parsePages(text)
        val pages = parsed.pages
        if (pages == null) message = parsed.error
        else {
            val changes = LinkedHashMap<String, List<String>?>()
            pages.take(pageIds.size).forEachIndexed { i, lines -> changes[FullLayouts.id(pageIds[i])] = lines }
            changes[FullLayouts.SLOT_ACTIVE] = null
            before = changes.keys.associateWith { user[it] }
            UserLayouts.saveMany(context, user, changes)
            message = tr("Layout applied")
        }
    }

    val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(32).ifEmpty { "my-layout" }
    val fileName = slug + LAYOUT_SUFFIX
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) runCatching {
            val json = JSONObject().put("id", "layout.$slug").put("name", name.trim()).put("version", "1.0")
                .put("author", author.trim()).put("description", about.trim()).put("layout_lang", lang.id).put("layout_text", mine)
            context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toString(2).toByteArray()) }
            toast(tr("Saved. Now tap Open GitHub and attach this file."))
        }.onFailure { toast(tr("Export failed")) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("browse" to "Published", "publish" to "Publish mine", "paste" to "Copy and paste").forEach { (id, label) ->
                FilterChip(selected = view == id, onClick = { view = id; message = null }, label = { Text(tr(label)) })
            }
        }
        Text(tr("Keyboard language"), style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            languages.forEach { l -> FilterChip(selected = l.id == lang.id, onClick = { langId = l.id; message = null; before = null }, label = { Text(l.label) }) }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        before?.let { old -> FilledTonalButton(onClick = { UserLayouts.saveMany(context, user, old); before = null; message = null }) { Text(tr("Undo")) } }

        when (view) {
            "browse" -> {
                val list = CommunityStore.entries.filter { it.file.endsWith(LAYOUT_SUFFIX) }
                if (list.isEmpty()) Text(tr("No published layouts yet. Be the first one."))
                list.forEach { e ->
                    RoundCard {
                        Text(e.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                        Text(e.author + " · " + e.description)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { scope.launch { fetchLayout(context, e).onSuccess { apply(it) }.onFailure { toast(it.message ?: "error") } } }) { Text(tr("Apply")) }
                            FilledTonalButton(onClick = { scope.launch { fetchLayout(context, e).onSuccess { preview = e.name to it }.onFailure { toast(it.message ?: "error") } } }) { Text(tr("Preview")) }
                        }
                    }
                }
                TextButton(onClick = { scope.launch { CommunityStore.refresh(context, true) } }) { Text(tr("Refresh")) }
            }
            "publish" -> RoundCard("Publish your layout", MaterialTheme.colorScheme.tertiaryContainer) {
                OutlinedTextField(name, { name = it.take(CommunityCatalog.MAX_NAME) }, Modifier.fillMaxWidth(), label = { Text(tr("Layout name")) }, singleLine = true)
                OutlinedTextField(author, { author = it.take(CommunityCatalog.MAX_AUTHOR) }, Modifier.fillMaxWidth(), label = { Text(tr("Your name or nickname")) }, singleLine = true)
                OutlinedTextField(about, { about = it.take(CommunityCatalog.MAX_DESCRIPTION) }, Modifier.fillMaxWidth(), label = { Text(tr("Description (at least 20 characters)")) })
                val ready = name.isNotBlank() && CommunityCatalog.authorIsReal(author) && about.trim().length >= CommunityCatalog.MIN_DESCRIPTION
                Text(tr("1. Save the file. 2. Open GitHub and attach it. 3. It is listed after the maintainer merges it."))
                Button(enabled = ready, onClick = { save.launch(fileName) }) { Text(tr("1. Save file")) }
                Button(enabled = ready, onClick = {
                    val issue = CommunityCatalog.submissionBody(name, author, "1.0", "tools", about, fileName, null)
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CommunityCatalog.issueUrl("New plugin: " + name.trim(), issue))))
                    }.onFailure { toast(tr("No browser found")) }
                }) { Text(tr("2. Open GitHub")) }
            }
            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { clipboard.setText(AnnotatedString(mine)); toast(tr("Copied")) }) { Text(tr("Copy my layout")) }
                    FilledTonalButton(onClick = { pasted = clipboard.getText()?.text.orEmpty() }) { Text(tr("Paste")) }
                }
                OutlinedTextField(value = pasted, onValueChange = { pasted = it; message = null }, modifier = Modifier.fillMaxWidth(),
                    label = { Text(tr("Paste a layout here")) }, minLines = 4, maxLines = 10)
                Button(enabled = pasted.isNotBlank(), onClick = { apply(pasted) }) { Text(tr("Apply")) }
            }
        }
    }
    preview?.let { (title, text) ->
        AlertDialog(
            onDismissRequest = { preview = null }, title = { Text(title) },
            text = { Text(text, Modifier.horizontalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) },
            confirmButton = { Button(onClick = { apply(text); preview = null }) { Text(tr("Apply")) } },
            dismissButton = { TextButton(onClick = { preview = null }) { Text(tr("Cancel")) } }
        )
    }
}
