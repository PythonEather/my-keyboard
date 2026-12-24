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
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.saveable.rememberSaveable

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
 * Published layouts: browse, preview and apply. Sharing your own layout is the + button of the Community tab ([LayoutShareForm]).
 */
@Composable
internal fun LayoutShare() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by KeyboardPrefs.observe()
    val languages = remember(settings.languages, settings.langLayouts, Languages.extra) { Languages.enabled(settings) }
    val lang = languages.first()
    val user = settings.userLayoutMap
    val pageIds = remember(lang, user) { LayoutSlots.pageIds(lang) }
    var message by remember { mutableStateOf<String?>(null) }
    var before by remember { mutableStateOf<Map<String, List<String>?>?>(null) }
    var preview by remember { mutableStateOf<Pair<String, String>?>(null) }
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

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        before?.let { old -> FilledTonalButton(onClick = { UserLayouts.saveMany(context, user, old); before = null; message = null }) { Text(tr("Undo")) } }
        val list = CommunityStore.entries.filter { it.file.endsWith(LAYOUT_SUFFIX) }
        if (list.isEmpty()) Text(tr("No published layouts yet. Tap + to share yours."))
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
    preview?.let { (title, text) ->
        AlertDialog(
            onDismissRequest = { preview = null }, title = { Text(title) },
            text = { Text(text, Modifier.horizontalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) },
            confirmButton = { Button(onClick = { apply(text); preview = null }) { Text(tr("Apply")) } },
            dismissButton = { TextButton(onClick = { preview = null }) { Text(tr("Cancel")) } }
        )
    }
}

/**
 * 12.2.0 beta 115: the page behind "Share my layout" in the + button of the Community tab. The layout sent is the one on the keyboard now.
 * It is saved as a small .layout.json file and attached to a GitHub issue, the same way a plugin is.
 */
@Composable
internal fun LayoutShareForm(onBack: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val settings by KeyboardPrefs.observe()
    val languages = remember(settings.languages, settings.langLayouts, Languages.extra) { Languages.enabled(settings) }
    val lang = languages.first()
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
    var name by rememberSaveable { mutableStateOf("") }
    var author by rememberSaveable { mutableStateOf("") }
    var about by rememberSaveable { mutableStateOf("") }
    fun toast(t: String) = Toast.makeText(context, t, Toast.LENGTH_LONG).show()

    val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(32).ifEmpty { "my-layout" }
    val fileName = slug + LAYOUT_SUFFIX
    val nameOk = name.trim().lowercase().count { it in 'a'..'z' || it in '0'..'9' } >= 2
    val taken = name.isNotBlank() && CommunityCatalog.listedFor(CommunityStore.entries, name) != null
    val ready = nameOk && !taken && CommunityCatalog.authorIsReal(author) && about.trim().length >= CommunityCatalog.MIN_DESCRIPTION

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) {
            val saved = runCatching {
                val json = JSONObject().put("id", "layout.$slug").put("name", name.trim()).put("version", "1.0")
                    .put("author", author.trim()).put("description", about.trim()).put("layout_text", mine)
                context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toString(2).toByteArray()) }
            }
            if (saved.isFailure) toast(tr("Export failed"))
            else {
                val body = CommunityCatalog.submissionBody(name, author, "1.0", "tools", about, fileName, null)
                runCatching {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("layout submission", body))
                }
                toast(tr("Saved. The details are copied. Attach the file on the GitHub page."))
                // the bot only answers an issue whose title starts with "New plugin:"
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CommunityCatalog.issueUrl("New plugin: " + name.trim(), body)))) }
                    .onFailure { toast(tr("Could not open GitHub. The details are copied.")) }
            }
        }
    }

    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Back")) }
    RoundCard("Share my layout", cs.primaryContainer) {
        Text(
            tr("This sends the layout your keyboard has now to the catalog on GitHub, so you need a GitHub account. The maintainer reads it and merges it. Nothing goes online from the app itself."),
            style = MaterialTheme.typography.bodyMedium
        )
    }
    OutlinedTextField(
        name, { name = it.take(CommunityCatalog.MAX_NAME) }, Modifier.fillMaxWidth(), label = { Text(tr("Layout name")) }, singleLine = true,
        isError = name.isNotBlank() && (!nameOk || taken),
        supportingText = { Text(tr(if (taken) "A layout or plugin with this name is already listed. Pick another name." else "At least two letters or digits from A to Z.")) }
    )
    OutlinedTextField(
        author, { author = it.take(CommunityCatalog.MAX_AUTHOR) }, Modifier.fillMaxWidth(), label = { Text(tr("Your name or nickname")) }, singleLine = true,
        isError = author.isNotEmpty() && !CommunityCatalog.authorIsReal(author),
        supportingText = { Text(tr("Your name or nickname, as people should see it.")) }
    )
    OutlinedTextField(
        about, { about = it.take(CommunityCatalog.MAX_DESCRIPTION) }, Modifier.fillMaxWidth(), label = { Text(tr("What is special about it")) },
        isError = about.isNotEmpty() && about.trim().length < CommunityCatalog.MIN_DESCRIPTION,
        supportingText = { Text(about.trim().length.toString() + " / " + CommunityCatalog.MAX_DESCRIPTION + " · " + tr("at least {0}", CommunityCatalog.MIN_DESCRIPTION)) }
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(
            "Press Save and open GitHub and save the file ({0}). GitHub opens with the title and the details filled in. They are also copied. Sign in first if it asks.",
            "Under the text box, tap the button that adds files, and pick the file you saved. Wait until its link shows up in the box.",
            "If GitHub does not accept a .json file, rename it so it ends in .txt and attach it again.",
            "Press Submit new issue. Within a minute a bot answers and makes a pull request. After the maintainer merges it, the layout shows up in Layouts.",
            "Share only a layout you made. Everyone can apply it on their keyboard."
        ).forEachIndexed { n, line ->
            Text((n + 1).toString() + ". " + tr(line, fileName), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
    }
    Button(enabled = ready, modifier = Modifier.fillMaxWidth(), onClick = { save.launch(fileName) }) { Text(tr("Save and open GitHub")) }
    if (!ready) Text(tr("Fill in the name, your nickname and a description of at least 20 characters to go on."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
}
