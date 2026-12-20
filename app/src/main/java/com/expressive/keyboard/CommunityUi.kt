@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)

package com.expressive.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 12.2.0 beta 82: the Community tab of the Plugins page (Browse, Library, Share). It follows the concept screens.
 * The list comes from index.json of the catalog repository ([CommunityCatalog]); the app never uploads or approves anything.
 */
internal object CommunityStore {
    var entries by mutableStateOf<List<CommunityEntry>>(emptyList())
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    private var loadedAt = 0L

    /** The + button of the Community tab asks the tab to open the Share pages; the tab takes the request once. */
    var shareRequested by mutableStateOf(false)

    /** True while a Share page is open (the + button is hidden then). */
    var shareOpen by mutableStateOf(false)

    private fun cacheFile(app: Context) = File(app.cacheDir, "community_index.json")

    /** The list saved by the last good load, so the tab is not empty while the phone is offline. */
    fun loadCache(context: Context) {
        if (entries.isNotEmpty()) return
        runCatching {
            val f = cacheFile(context.applicationContext)
            if (f.exists()) entries = CommunityCatalog.parse(f.readText())
        }
    }

    suspend fun refresh(context: Context, force: Boolean) {
        if (loading) return
        if (!force && entries.isNotEmpty() && SystemClock.elapsedRealtime() - loadedAt < 10 * 60_000L) return
        loading = true
        error = null
        val app = context.applicationContext
        val r = withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File.createTempFile("community_index", ".tmp", app.cacheDir)
                try {
                    // a new address every minute: the raw file is cached by GitHub for a few minutes, and a plugin just listed should show up
                    PluginLink.download(CommunityCatalog.INDEX_URL + "?t=" + (System.currentTimeMillis() / 60_000L), tmp, CommunityCatalog.MAX_INDEX_BYTES)
                    val text = tmp.readText()
                    val list = CommunityCatalog.parse(text)
                    cacheFile(app).writeText(text)
                    list
                } finally {
                    tmp.delete()
                }
            }
        }
        r.onSuccess {
            entries = it
            loadedAt = SystemClock.elapsedRealtime()
            error = null
        }.onFailure {
            error = if (entries.isEmpty()) (it.message ?: "Could not load the catalog") else "No connection: showing the list saved last time"
        }
        loading = false
    }

    suspend fun install(context: Context, e: CommunityEntry): Result<KeyboardPlugin> = withContext(Dispatchers.IO) {
        PluginRepository.installVerified(context, CommunityCatalog.fileUrl(e), e.sha256)
    }

    /** The installed plugin that came from this catalog line (the app remembers the address a plugin was installed from). */
    fun installedFor(e: CommunityEntry, sources: Map<String, String>, plugins: List<KeyboardPlugin>): KeyboardPlugin? {
        val url = CommunityCatalog.fileUrl(e)
        return plugins.firstOrNull { !it.builtIn && sources[it.id] == url }
    }
}

private fun openLink(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun appVersionName(context: Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""

private val TILE_COLORS = listOf(
    Color(0xFF2E5CAA), Color(0xFF1E7048), Color(0xFF8A2E6B), Color(0xFF3B6D80), Color(0xFFA64B00), Color(0xFF6A4FA3)
)

private fun categoryLabel(c: String): String = c.replaceFirstChar { it.uppercase() }

@Composable
internal fun CommunitySection(onInstalled: (Result<KeyboardPlugin>) -> Unit, onExport: (KeyboardPlugin, Boolean) -> Unit) {
    SettingsSection("Community") { CommunityBody(onInstalled, onExport) }
}

@Composable
private fun CommunityBody(onInstalled: (Result<KeyboardPlugin>) -> Unit, onExport: (KeyboardPlugin, Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    var view by rememberSaveable { mutableStateOf("browse") }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var sharePickId by rememberSaveable { mutableStateOf<String?>(null) }
    var busyId by remember { mutableStateOf<String?>(null) }
    val entries = CommunityStore.entries
    val plugins = PluginRepository.plugins
    // read again on every recompose: the link of a plugin is saved just after the plugin list changes, and the end of the install redraws this
    val sources = PluginRepository.linkSources(context)
    val appVersion = remember { appVersionName(context) }

    LaunchedEffect(Unit) {
        CommunityStore.loadCache(context)
        CommunityStore.refresh(context, false)
    }
    // the + button of the tab: take the request once and open the first Share page
    LaunchedEffect(CommunityStore.shareRequested) {
        if (CommunityStore.shareRequested) {
            CommunityStore.shareRequested = false
            view = "share"
            detailId = null
            sharePickId = null
        }
    }
    SideEffect { CommunityStore.shareOpen = view == "share" }
    DisposableEffect(Unit) { onDispose { CommunityStore.shareOpen = false } }

    fun install(e: CommunityEntry) {
        if (busyId != null) return
        busyId = e.id
        scope.launch {
            val r = CommunityStore.install(context, e)
            busyId = null
            onInstalled(r)
        }
    }

    fun installAll(list: List<CommunityEntry>) {
        if (busyId != null) return
        scope.launch {
            for (e in list) {
                busyId = e.id
                val r = CommunityStore.install(context, e)
                busyId = null
                onInstalled(r)
            }
        }
    }

    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val detail = entries.firstOrNull { it.id == detailId }
        if (detail != null && view == "browse") {
            CommunityDetail(
                e = detail,
                installed = CommunityStore.installedFor(detail, sources, plugins),
                tooOld = CommunityCatalog.needsNewerApp(detail, appVersion),
                busy = busyId == detail.id,
                onBack = { detailId = null },
                onInstall = { install(detail) }
            )
            return@Column
        }
        if (view == "share") {
            val picked = plugins.firstOrNull { !it.builtIn && it.id == sharePickId }
            if (picked == null) CommunitySharePick(plugins = plugins, onBack = { view = "browse" }, onPick = { sharePickId = it.id })
            else CommunityShareForm(p = picked, onBack = { sharePickId = null }, onExport = onExport)
            return@Column
        }
        Text(tr("Plugins and mods shared by other people. A plugin is listed only after the maintainer approved it on GitHub."), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("browse" to "Browse", "library" to "Library").forEach { (id, label) ->
                FilterChip(selected = view == id, onClick = { view = id; detailId = null }, label = { Text(tr(label)) })
            }
        }
        when (view) {
            "library" -> CommunityLibrary(
                entries = entries,
                plugins = plugins,
                sources = sources,
                busyId = busyId,
                onUpdate = { install(it) },
                onUpdateAll = { installAll(it) },
                onRefresh = { scope.launch { CommunityStore.refresh(context, true) } }
            )
            else -> CommunityBrowse(
                entries = entries,
                plugins = plugins,
                sources = sources,
                appVersion = appVersion,
                busyId = busyId,
                onOpen = { detailId = it.id },
                onGet = { install(it) },
                onRetry = { scope.launch { CommunityStore.refresh(context, true) } }
            )
        }
    }
}

@Composable
private fun PluginTile(e: CommunityEntry, size: Int) {
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape((size / 3).dp)).background(TILE_COLORS[(e.id.hashCode() and 0x7fffffff) % TILE_COLORS.size]),
        contentAlignment = Alignment.Center
    ) {
        Text(CommunityCatalog.initials(e.name), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = (size / 3).sp)
    }
}

@Composable
private fun CommunityBrowse(
    entries: List<CommunityEntry>,
    plugins: List<KeyboardPlugin>,
    sources: Map<String, String>,
    appVersion: String,
    busyId: String?,
    onOpen: (CommunityEntry) -> Unit,
    onGet: (CommunityEntry) -> Unit,
    onRetry: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        placeholder = { Text(tr("Search plugins and mods")) }
    )
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = category == null, onClick = { category = null }, label = { Text(tr("All")) })
        CommunityCatalog.CATEGORIES.forEach { c ->
            FilterChip(selected = category == c, onClick = { category = if (category == c) null else c }, label = { Text(tr(categoryLabel(c))) })
        }
    }
    val err = CommunityStore.error
    if (CommunityStore.loading && entries.isEmpty()) {
        Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
    }
    if (err != null) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.errorContainer).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr(err), color = cs.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onRetry) { Text(tr("Try again")) }
        }
    }
    val shown = CommunityCatalog.filter(entries, category, query)
    if (!CommunityStore.loading && err == null && entries.isEmpty()) {
        Text(tr("Nothing is listed yet. Be the first: open Share and send a plugin."), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    } else if (entries.isNotEmpty() && shown.isEmpty()) {
        Text(tr("No plugin matches your search."), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
    shown.forEach { e ->
        val have = CommunityStore.installedFor(e, sources, plugins)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceVariant).clickable { onOpen(e) }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            PluginTile(e, 52)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(e.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurface)
                Text(e.description, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                Text(
                    "v" + e.version + " · " + CommunityCatalog.sizeText(e.size) + " · " + tr(categoryLabel(e.category)),
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant
                )
            }
            CommunityButton(e, have?.version, CommunityCatalog.needsNewerApp(e, appVersion), busyId == e.id, onGet)
        }
    }
}

/** The Get / Update / Installed button of a row. */
@Composable
private fun CommunityButton(e: CommunityEntry, installedVersion: String?, tooOld: Boolean, busy: Boolean, onGet: (CommunityEntry) -> Unit) {
    when {
        busy -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
        tooOld -> Text(tr("Needs a newer app"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        else -> when (CommunityCatalog.stateOf(e, installedVersion)) {
            CommunityCatalog.State.GET -> Button(onClick = { onGet(e) }) { Text(tr("Get")) }
            CommunityCatalog.State.UPDATE -> Button(onClick = { onGet(e) }) { Text(tr("Update")) }
            CommunityCatalog.State.INSTALLED -> FilledTonalButton(onClick = {}, enabled = false) { Text(tr("Installed")) }
        }
    }
}

@Composable
private fun CommunityDetail(
    e: CommunityEntry,
    installed: KeyboardPlugin?,
    tooOld: Boolean,
    busy: Boolean,
    onBack: () -> Unit,
    onInstall: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Back")) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        PluginTile(e, 72)
        Column(Modifier.weight(1f)) {
            Text(e.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = cs.onSurface)
            Text(
                "v" + e.version + (if (e.author.isNotBlank()) " · " + tr("by") + " " + e.author else ""),
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant
            )
        }
    }
    val state = CommunityCatalog.stateOf(e, installed?.version)
    when {
        busy -> Row(Modifier.fillMaxWidth().height(56.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator() }
        tooOld -> Text(tr("This plugin needs app version {0} or newer.", e.minApp ?: ""), color = cs.error)
        state == CommunityCatalog.State.INSTALLED -> FilledTonalButton(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(tr("Installed")) }
        else -> Button(onClick = onInstall, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text(if (state == CommunityCatalog.State.UPDATE) tr("Update to v{0}", e.version) else tr("Install"), fontWeight = FontWeight.Bold)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatBox(CommunityCatalog.sizeText(e.size), tr("file size"), Modifier.weight(1f))
        StatBox(tr(categoryLabel(e.category)), tr("category"), Modifier.weight(1f))
        StatBox("v" + e.version, tr("version"), Modifier.weight(1f))
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.primaryContainer).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Safety check"), fontWeight = FontWeight.ExtraBold, color = cs.onPrimaryContainer)
        CheckRow(true, tr("Approved by the maintainer on GitHub before it was listed"))
        CheckRow(true, tr("The file matches the checksum in the catalog, or it is not installed"))
        CheckRow(true, tr("No private keys or tokens found inside"))
        if (e.network) CheckRow(false, tr("Has web addresses or network calls: it may use the internet"))
        else CheckRow(true, tr("No web addresses or network calls found"))
        if (e.review) CheckRow(false, tr("Runs dynamic code (eval or similar); the maintainer read it by hand"))
        Text(
            tr("The check reads the text of the file. It cannot prove a plugin is safe, so after the install the app asks which permissions to allow."),
            style = MaterialTheme.typography.bodySmall,
            color = cs.onPrimaryContainer
        )
    }
    if (e.description.isNotBlank()) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceVariant).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("About"), fontWeight = FontWeight.ExtraBold, color = cs.onSurface)
            Text(e.description, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun StatBox(big: String, small: String, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(cs.surfaceVariant).padding(12.dp)) {
        Text(big, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurface)
        Text(small, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
    }
}

@Composable
private fun CheckRow(ok: Boolean, text: String) {
    val cs = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Icon(
            if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
            null,
            tint = if (ok) cs.primary else cs.tertiary,
            modifier = Modifier.size(20.dp)
        )
        Text(text, style = MaterialTheme.typography.bodyMedium, color = cs.onPrimaryContainer)
    }
}

@Composable
private fun CommunityLibrary(
    entries: List<CommunityEntry>,
    plugins: List<KeyboardPlugin>,
    sources: Map<String, String>,
    busyId: String?,
    onUpdate: (CommunityEntry) -> Unit,
    onUpdateAll: (List<CommunityEntry>) -> Unit,
    onRefresh: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val mine = entries.mapNotNull { e -> CommunityStore.installedFor(e, sources, plugins)?.let { e to it } }
    val outdated = mine.filter { (e, p) -> CommunityCatalog.stateOf(e, p.version) == CommunityCatalog.State.UPDATE }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = onRefresh, enabled = !CommunityStore.loading) { Text(if (CommunityStore.loading) tr("Checking…") else tr("Check for updates")) }
        if (outdated.isNotEmpty()) Button(onClick = { onUpdateAll(outdated.map { it.first }) }, enabled = busyId == null) {
            Text(tr("Update all") + " (" + outdated.size + ")")
        }
    }
    if (mine.isEmpty()) {
        Text(tr("Nothing installed from Community yet. Plugins you get in Browse show up here with their updates."), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
    mine.forEach { (e, p) ->
        val state = CommunityCatalog.stateOf(e, p.version)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceVariant).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            PluginTile(e, 48)
            Column(Modifier.weight(1f)) {
                Text(e.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurface)
                Text(
                    tr("Installed v{0}", p.version) + if (state == CommunityCatalog.State.UPDATE) " · " + tr("v{0} is out", e.version) else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
            if (busyId == e.id) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
            else if (state == CommunityCatalog.State.UPDATE) Button(onClick = { onUpdate(e) }, enabled = busyId == null) { Text(tr("Update")) }
        }
    }
}

@Composable
private fun CommunitySharePick(plugins: List<KeyboardPlugin>, onBack: () -> Unit, onPick: (KeyboardPlugin) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val mine = plugins.filter { !it.builtIn }
    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Back")) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.primaryContainer).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("Share a plugin"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = cs.onPrimaryContainer)
        Text(
            tr("You send the plugin to the catalog on GitHub. A pull request is made for you, and the maintainer reads the plugin and merges it. Nobody can approve their own plugin, and nothing goes online from the app itself."),
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onPrimaryContainer
        )
    }
    Text(tr("Pick one of your plugins"), fontWeight = FontWeight.Bold, color = cs.onSurface)
    if (mine.isEmpty()) Text(tr("You have no imported plugins yet."), color = cs.onSurfaceVariant)
    mine.forEach { p ->
        val zip = CommunityCatalog.sharesAsZip(p.files.isNotEmpty(), p.scriptEngine == PluginScriptEngine.LUA)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.surfaceVariant).clickable { onPick(p) }.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Public, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text(tr(p.name), maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurface)
                Text(
                    "v" + p.version + " · " + (if (p.scriptEngine == PluginScriptEngine.LUA) "Lua" else "QuickJS") + " · " + (if (zip) ".zip" else ".json"),
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CommunityShareForm(p: KeyboardPlugin, onBack: () -> Unit, onExport: (KeyboardPlugin, Boolean) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val zip = CommunityCatalog.sharesAsZip(p.files.isNotEmpty(), p.scriptEngine == PluginScriptEngine.LUA)
    val fileName = CommunityCatalog.shareFileName(p.id, zip)
    var name by rememberSaveable(p.id) { mutableStateOf(p.name) }
    var what by rememberSaveable(p.id) { mutableStateOf(p.description) }
    var category by rememberSaveable(p.id) { mutableStateOf("other") }

    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Back")) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(p.icon.ifBlank { "🧩" }, fontSize = 40.sp)
        Column(Modifier.weight(1f)) {
            Text(tr(p.name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = cs.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("v" + p.version + " · " + fileName, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        }
    }
    if (zip) {
        Text(
            tr("This plugin has its own files or a Lua script, so it is saved as one .zip with everything inside. The catalog takes a .zip up to 20 MB."),
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant
        )
    }
    Text(tr("1. Describe it"), fontWeight = FontWeight.Bold, color = cs.onSurface)
    OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, label = { Text(tr("Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = what, onValueChange = { what = it.take(200) }, label = { Text(tr("What it does")) }, modifier = Modifier.fillMaxWidth())
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CommunityCatalog.CATEGORIES.forEach { c ->
            FilterChip(selected = category == c, onClick = { category = c }, label = { Text(tr(categoryLabel(c))) })
        }
    }
    Text(tr("2. Save the file"), fontWeight = FontWeight.Bold, color = cs.onSurface)
    OutlinedButton(onClick = { onExport(p, zip) }, modifier = Modifier.fillMaxWidth()) { Text(tr("Save {0}", fileName)) }
    Text(tr("3. Open GitHub and attach it"), fontWeight = FontWeight.Bold, color = cs.onSurface)
    Text(
        tr("Drag the saved file into the text box on GitHub, then press Submit new issue. A pull request is made from it."),
        style = MaterialTheme.typography.bodySmall,
        color = cs.onSurfaceVariant
    )
    Button(
        enabled = name.isNotBlank() && what.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            val body = CommunityCatalog.submissionBody(name, p.author, p.version, category, what, fileName)
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("plugin submission", body))
            Toast.makeText(context, tr("Details copied. They are filled in on GitHub too."), Toast.LENGTH_LONG).show()
            openLink(context, CommunityCatalog.issueUrl("New plugin: " + name.trim(), body))
        }
    ) { Text(tr("Open GitHub")) }
}
