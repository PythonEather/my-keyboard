@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class
)

package com.expressive.keyboard

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveable
import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.graphics.Paint as AndroidPaint
import android.graphics.Typeface as AndroidTypeface
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ============================================================================
// НАСТРОЙКИ: ПЛАГИНЫ И МОДЫ
// ============================================================================

@Composable
internal fun PluginsPage(settings: KeyboardSettings) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val plugins = PluginRepository.plugins
    val errors = PluginRepository.errors
    var expanded by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<KeyboardPlugin?>(null) }
    var studioId by remember { mutableStateOf<String?>(null) }
    var bulkOpen by remember { mutableStateOf(false) }
    var newPluginDialog by remember { mutableStateOf(false) }
    // 12.1.0 beta 79: the PocketLight button plays the intro and then opens the Studio start screen (no "coming soon" page, no alpha warning)
    var introOpen by remember { mutableStateOf(false) }
    // beta 64: the Studio start screen (templates, projects) replaces the old pick dialog
    var startOpen by remember { mutableStateOf(false) }
    var studioFromStart by remember { mutableStateOf(false) }
    var studioScene by remember { mutableStateOf<String?>(null) }
    var studioLandscape by remember { mutableStateOf(false) }
    var studioTestOf by remember { mutableStateOf<String?>(null) }
    var pendingNetwork by remember { mutableStateOf<KeyboardPlugin?>(null) }
    // 12.2.0 beta 108: Plugin Studio is gone. Lua projects open in PocketLight, QuickJS mods in PocketKey
    val openEditor: (KeyboardPlugin) -> Unit = { p ->
        when {
            p.script == null -> Toast.makeText(context, tr("This plugin has no script. Export it to edit the file."), Toast.LENGTH_LONG).show()
            p.scriptEngine == PluginScriptEngine.LUA -> { studioFromStart = false; studioScene = null; studioLandscape = true; studioId = p.id }
            else -> context.startActivity(android.content.Intent(context, PocketKeyActivity::class.java).putExtra(PocketKeyActivity.EXTRA_MOD, p.id))
        }
    }

    var linkDialog by remember { mutableStateOf(false) }
    var linkText by remember { mutableStateOf("") }
    var linkBusy by remember { mutableStateOf(false) }

    fun onImported(r: Result<KeyboardPlugin>, message: String? = null) {
        r.onSuccess { p ->
            Toast.makeText(context, message ?: tr("Плагин «{0}» установлен", tr(p.name)), Toast.LENGTH_SHORT).show()
            expanded = p.id
            if (p.usesNetwork || p.permissions.any { it in setOf("read_text", "clipboard", "launch", "ai", "sensors", "microphone", "app_info", "screen", "media", "notifications", "overlay", "settings_layout", "toolbar_layout") }) pendingNetwork = p
        }.onFailure { Toast.makeText(context, tr("Ошибка: {0}", it.message), Toast.LENGTH_LONG).show() }
    }
    val modExampleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/javascript")) { uri: Uri? ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.assets.open("examples/my-mod.js").use { it.readBytes() }
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                }.isSuccess
            }
            Toast.makeText(context, if (ok) tr("Пример мода сохранён — отредактируйте и импортируйте") else tr("Не удалось сохранить"), Toast.LENGTH_SHORT).show()
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch { onImported(withContext(Dispatchers.IO) { PluginRepository.importFrom(context, uri) }) }
    }
    val exampleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(PluginRepository.EXAMPLE.toByteArray()) } }.isSuccess
            }
            Toast.makeText(context, if (ok) tr("Пример сохранён — отредактируйте и импортируйте") else tr("Не удалось сохранить"), Toast.LENGTH_SHORT).show()
        }
    }

    // Export: save a plugin (or only its script) to a file, so a deleted original can be restored with "Import from file".
    var exporting by remember { mutableStateOf<KeyboardPlugin?>(null) }
    fun writeExport(uri: Uri?, asScript: Boolean) {
        val p = exporting
        exporting = null
        if (uri == null || p == null) return
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    // 12.2.0 beta 107: an imported plugin is copied straight from its file, so a big one does not run out of memory
                    val own = java.io.File(java.io.File(context.filesDir, "plugins"), "${p.id}.json")
                    if (!asScript && !p.builtIn && own.exists()) {
                        val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("cannot open file")
                        out.use { o -> own.inputStream().use { it.copyTo(o) } }
                        return@runCatching
                    }
                    val text = (if (asScript) PluginRepository.exportScript(context, p) else PluginRepository.exportSource(context, p)?.second)
                        ?: error("nothing to export")
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } ?: error("cannot open file")
                }.isSuccess
            }
            Toast.makeText(
                context,
                if (ok) tr("Plugin exported: import it from the file to restore it") else tr("Export failed"),
                Toast.LENGTH_LONG
            ).show()
        }
    }
    // 12.2.0 beta 83: a plugin with files (models, textures, scenes) or a Lua script is saved as a .zip for the Community tab: plugin.json, the script and every file inside
    fun writeExportZip(uri: Uri?) {
        val p = exporting
        exporting = null
        if (uri == null || p == null) return
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val stored = PluginRepository.exportSource(context, p)?.second ?: error("nothing to export")
                    val z = PluginPackage.toZip(stored) { mark -> PluginParser.mediaFile(context, p.id, mark)?.readBytes() }
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(z.bytes) } ?: error("cannot open file")
                    z
                }
            }
            val z = r.getOrNull()
            val msg = when {
                z == null -> tr("Export failed")
                z.missing.isNotEmpty() -> tr("Saved, but {0} file(s) of the plugin could not be read", z.missing.size)
                z.bytes.size.toLong() > CommunityCatalog.MAX_ZIP_BYTES -> tr("Saved, but the file is over the 20 MB limit of the catalog")
                else -> tr("Plugin exported: import it from the file to restore it")
            }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }
    val exportZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? -> writeExportZip(uri) }
    val exportJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? -> writeExport(uri, false) }
    val exportScriptLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/javascript")) { uri: Uri? -> writeExport(uri, true) }
    // octet-stream: with a text type the file picker would add its own extension to the .lua name
    val exportLuaLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? -> writeExport(uri, true) }
    fun fileStem(p: KeyboardPlugin) = p.id.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "plugin" }
    val startExport: (KeyboardPlugin, Boolean) -> Unit = { p, asScript ->
        exporting = p
        if (asScript) {
            if (p.scriptEngine == PluginScriptEngine.LUA) exportLuaLauncher.launch(fileStem(p) + ".lua") else exportScriptLauncher.launch(fileStem(p) + ".js")
        } else exportJsonLauncher.launch(fileStem(p) + ".json")
    }

    val startCommunityExport: (KeyboardPlugin, Boolean) -> Unit = { p, zip ->
        exporting = p
        val file = CommunityCatalog.shareFileName(p.id, zip)
        if (zip) exportZipLauncher.launch(file) else exportJsonLauncher.launch(file)
    }

    // 12.1.0 alpha 35: Material 3 Expressive layout (PluginsExpressive.kt); every action and every dialog is the same as before
    val intro = rememberPageIntro(true)
    var query by rememberSaveable { mutableStateOf("") }
    var onlyOn by rememberSaveable { mutableStateOf(false) }
    val uiLinkTitle = uiL("From a link", "По ссылке")
    val helpText = "Как установить: нажмите «Импорт из файла» и выберите плагин (.json, .js или .zip) или скопируйте его текст " +
            "и нажмите «Импорт из буфера обмена». Плагин появится в списке ниже — его можно включить, выключить или удалить.\n\n" +
            "Как пользоваться: на клавиатуре нажмите кнопку с сеткой слева вверху, затем кнопку «Плагины» — откроются вкладки плагинов " +
            "с их кнопками и панелями. Кнопки, отмеченные плагином, появляются прямо на панели инструментов.\n\n" +
            "Как сделать свой: сохраните пример кнопкой ниже, отредактируйте и импортируйте. Описание формата — в файле PLUGINS.md."
    val linkedCount = PluginRepository.linkSources(context).keys.count { id -> plugins.any { it.id == id && !it.builtIn } }
    val user = plugins.filter { !it.builtIn }
    val builtIn = plugins.filter { it.builtIn }
    // alpha 36: the plugin list, the add tiles and the help card belong to the Plugins tab only (the Security tab shows just the security section)
    val onPluginsTab = LocalPageTabs.current?.shows("Мои плагины") ?: true
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (onPluginsTab) PluginFilterBar(query, { query = it }, onlyOn, { onlyOn = it }, plugins.size)
        if (onPluginsTab) PluginHeroTiles { introOpen = true }
        val addItems = buildList {
                add(PluginMoreItem(Icons.Rounded.FileOpen, "Импорт из файла", ".js · .zip · .json") {
                    importLauncher.launch(arrayOf("application/json", "application/javascript", "text/javascript", "application/zip", "text/plain", "application/octet-stream", "*/*"))
                })
                add(PluginMoreItem(Icons.Rounded.Link, uiLinkTitle, "https://") { linkDialog = true })
                add(PluginMoreItem(Icons.Rounded.Add, "New in Studio", "Lua · QuickJS") { studioLandscape = false; newPluginDialog = true })
                add(PluginMoreItem(Icons.Rounded.ContentPaste, "Импорт из буфера обмена", "Скопируйте JSON плагина или код мода и нажмите") {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    if (text.isBlank()) Toast.makeText(context, tr("Буфер обмена пуст"), Toast.LENGTH_SHORT).show()
                    else onImported(PluginRepository.importText(context, text))
                })
                add(PluginMoreItem(Icons.Rounded.Code, "Сохранить пример мода (.js)", "Своя панель, кнопка, реакция на слова и хранилище") {
                    modExampleLauncher.launch("my-mod.js")
                })
                add(PluginMoreItem(Icons.Rounded.Download, "Сохранить пример плагина", "Шаблон со всеми возможностями формата") {
                    exampleLauncher.launch("my-plugin.json")
                })
                if (linkedCount > 0) add(PluginMoreItem(Icons.Rounded.Refresh, "Check linked plugins for updates", "$linkedCount plugin(s) were installed from a link") {
                    Toast.makeText(context, tr("Checking for updates…"), Toast.LENGTH_SHORT).show()
                    scope.launch {
                        val rs = withContext(Dispatchers.IO) { PluginRepository.checkLinkUpdates(context) }
                        val updated = rs.count { it.second.getOrNull()?.kind == PluginRepository.LinkResult.Kind.UPDATED }
                        val failed = rs.count { it.second.isFailure }
                        Toast.makeText(
                            context,
                            tr("Updated: {0}, already up to date: {1}, failed: {2}", updated, rs.size - updated - failed, failed),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                })
            }
        // 12.2.0 beta 83: the Community tab has its own + button: Share a plugin (hidden while a Share page is open)
        val onCommunityTab = LocalPageTabs.current?.shows("Community") ?: false
        val shareItem = PluginMoreItem(Icons.Rounded.Share, "Share a plugin", "Send one of yours to the community") { CommunityStore.shareRequested = true }
        val shareOpen = CommunityStore.shareOpen
        val layoutItem = PluginMoreItem(Icons.Rounded.Keyboard, "Share my layout", "Send your keyboard layout to the community") { CommunityStore.layoutShareRequested = true }
        SideEffect { PageFab.items = if (onPluginsTab) addItems else if (onCommunityTab && !shareOpen) listOf(shareItem, layoutItem) else emptyList() }
        DisposableEffect(Unit) { onDispose { PageFab.items = emptyList() } }
        PluginSecuritySection(settings)
        // 12.2.0 beta 82: the Community tab (catalog on GitHub); an install goes through the same permission questions as any import
        CommunitySection({ r -> onImported(r) }, startCommunityExport)
        if (errors.isNotEmpty()) {
            SettingsSection("Не загрузились") {
                errors.forEach { e ->
                    GroupItem {
                        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Warning, null, tint = cs.error)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(e, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
                                val name = e.substringBefore(": ")
                                val file = java.io.File(java.io.File(context.filesDir, "plugins"), name)
                                if (file.isFile) SaveFileButton(file, name, "Save a copy")
                                val old = SafeSave.backup(file)
                                if (old.isFile) SaveFileButton(old, "previous-$name", "Save previous version")
                            }
                        }
                    }
                }
            }
        }
        if (onPluginsTab) {
            fun match(p: KeyboardPlugin) = (query.isBlank() || p.name.contains(query.trim(), ignoreCase = true)) &&
                (!onlyOn || (PluginRepository.isEnabled(p.id) && p.id !in PluginRepository.disabled))
            val card: @Composable (Int, Int, KeyboardPlugin) -> Unit = { i, n, p ->
                key(p.id) {
                    CompositionLocalProvider(LocalRowCorners provides ((i == 0) to (i == n - 1))) {
                        Box(Modifier.popIn(i)) {
                            PluginCard(p, expanded == p.id, onExpand = { expanded = if (expanded == p.id) null else p.id },
                                onDelete = if (p.builtIn) null else ({ confirmDelete = p }), onExport = startExport, onEdit = openEditor)
                        }
                    }
                }
            }
            val group: @Composable (List<KeyboardPlugin>) -> Unit = { list ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) { list.forEachIndexed { i, p -> card(i, list.size, p) } }
            }
            if (user.isNotEmpty()) FilledTonalButton(onClick = { bulkOpen = true }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(Icons.Rounded.DeleteSweep, null)
                Spacer(Modifier.width(10.dp))
                Text(uiL("Delete several", "Удалить несколько"), fontWeight = FontWeight.Bold)
            }
            val testName = Regex("\\b(benchmark|test)", RegexOption.IGNORE_CASE)
            val (tests, mine) = user.filter { match(it) }.partition { testName.containsMatchIn(it.name) }
            if (query.isNotBlank() || onlyOn) {
                group((user + builtIn).filter { match(it) })
            } else {
                if (mine.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginGroupTitle("Мои плагины", mine.size)
                    group(mine)
                }
                if (tests.isNotEmpty()) PluginFoldGroup("Benchmarks & tests", tests.size) { group(tests) }
                PluginFoldGroup("Встроенные", builtIn.size) { group(builtIn) }
            }
            PluginHowCard(helpText)
        }
    }

    // one call for the start screen and the Studio, so the turn to landscape is not undone and done again between them
    if (introOpen || startOpen || (studioLandscape && studioId != null)) LandscapeWhileOpen()
    studioId?.let { sid ->
        plugins.firstOrNull { it.id == sid }?.let { sp ->
            // a new Studio for each project, so nothing of the real one leaks into its test copy
            androidx.compose.runtime.key(sp.id) {
                PluginStudioDialog(
                    sp, unity = studioLandscape, startScene = if (studioTestOf == null) studioScene else null,
                    testOf = studioTestOf,
                    onTest = { testId -> studioTestOf = sp.id; studioId = testId },
                    onClose = {
                        val real = studioTestOf
                        if (real != null) {
                            studioTestOf = null; studioId = real
                            GuardDesk.removeTest(context, real)
                        } else {
                            studioId = null; studioLandscape = false; studioScene = null
                            // a project opened from the start screen goes back to it
                            if (studioFromStart) { studioFromStart = false; startOpen = true }
                        }
                    }
                )
            }
        }
    }

    if (introOpen) PocketLightIntro(onDone = { startOpen = true }, onCancel = { introOpen = false })
    LaunchedEffect(startOpen) { if (startOpen && introOpen) { kotlinx.coroutines.delay(450); introOpen = false } }
    if (startOpen) {
        PocketLightStartPage(
            plugins = plugins, onClose = { startOpen = false; introOpen = false },
            onOpenProject = { pid, scene ->
                startOpen = false
                studioFromStart = true; studioLandscape = true; studioScene = scene; studioId = pid
            }
        )
    }
    if (newPluginDialog) {
        var newName by remember { mutableStateOf("") }
        var newLua by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { newPluginDialog = false; if (studioId == null) studioLandscape = false },
            title = { Text(tr("New plugin in Studio")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = newName, onValueChange = { newName = it }, singleLine = true, label = { Text(tr("Plugin name")) })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = newLua, onClick = { newLua = true }, label = { Text("Lua") })
                        FilterChip(selected = !newLua, onClick = { newLua = false }, label = { Text("QuickJS") })
                    }
                    Text(tr("The plugin starts with main script, maps/start.json and entities/marker.json. Edit them in Studio and press Update plugin."), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(enabled = newName.isNotBlank(), onClick = {
                    val id = PluginPackage.idFromName(newName, plugins.map { it.id }.toSet())
                    val stored = PluginPackage.newPlugin(id, newName.trim(), newLua)
                    PluginRepository.importText(context, stored)
                        .onSuccess { openEditor(it) }
                        .onFailure { Toast.makeText(context, it.message ?: "", Toast.LENGTH_LONG).show() }
                    newPluginDialog = false
                }) { Text(tr("Create")) }
            },
            dismissButton = { TextButton(onClick = { newPluginDialog = false; if (studioId == null) studioLandscape = false }) { Text(tr("Cancel")) } }
        )
    }

    if (linkDialog) {
        AlertDialog(
            onDismissRequest = { if (!linkBusy) linkDialog = false },
            icon = { Icon(Icons.Rounded.Link, null) },
            title = { Text(tr("Install from a link")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        tr("Paste an https link to a plugin file (.js, .json or .zip), for example a GitHub link. If the plugin is already installed, it is replaced only when the link has a newer version.") +
                            "\n\n" + tr("Only install plugins from sources you trust: a plugin runs code inside your keyboard."),
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = linkText,
                        onValueChange = { linkText = it },
                        singleLine = true,
                        enabled = !linkBusy,
                        placeholder = { Text("https://raw.githubusercontent.com/…") }
                    )
                    if (linkBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(enabled = !linkBusy && linkText.isNotBlank(), onClick = {
                    linkBusy = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { PluginRepository.installFromUrl(context, linkText) }
                        linkBusy = false
                        r.onSuccess { res ->
                            linkDialog = false
                            val p = res.plugin
                            when (res.kind) {
                                PluginRepository.LinkResult.Kind.UP_TO_DATE ->
                                    Toast.makeText(context, tr("Already up to date (version {0})", res.previous ?: res.version), Toast.LENGTH_LONG).show()
                                PluginRepository.LinkResult.Kind.UPDATED ->
                                    if (p != null) onImported(Result.success(p), tr("Updated: {0} → {1}", res.previous ?: "?", res.version))
                                PluginRepository.LinkResult.Kind.INSTALLED ->
                                    if (p != null) onImported(Result.success(p))
                            }
                        }.onFailure { Toast.makeText(context, tr("Ошибка: {0}", it.message), Toast.LENGTH_LONG).show() }
                    }
                }) { Text(tr("Install")) }
            },
            dismissButton = { TextButton(enabled = !linkBusy, onClick = { linkDialog = false }) { Text(tr("Отмена")) } }
        )
    }
    if (bulkOpen) BulkDeletePage(user, settings) { bulkOpen = false }
    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            icon = { Icon(Icons.Rounded.DeleteOutline, null) },
            title = { Text(tr("Удалить «{0}»?", tr(p.name))) },
            text = { Text(tr("Файл плагина будет удалён. Его можно импортировать заново.")) },
            confirmButton = {
                Button(onClick = {
                    PluginRepository.delete(context, p.id)
                    confirmDelete = null
                }) { Text(tr("Удалить")) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(tr("Отмена")) } }
        )
    }
    pendingNetwork?.let { p ->
        AlertDialog(
            onDismissRequest = { pendingNetwork = null },
            icon = { Icon(Icons.Rounded.Security, null) },
            title = { Text(tr("Разрешения плагина")) },
            text = {
                Text(
                    tr("«{0}» просит:", tr(p.name)) + "\n\n" + buildList {
                        if ("read_text" in p.permissions) add("• " + tr("читать набираемый текст и текст в поле"))
                        if ("clipboard" in p.permissions) add("• " + tr("читать историю буфера обмена"))
                        if ("launch" in p.permissions) add("• " + tr("открывать ссылки, приложения и окно «Поделиться»"))
                        if ("ai" in p.permissions) add("• " + tr("отправлять запросы ИИ по вашему ключу (расходует лимит ключа)"))
                        if ("sensors" in p.permissions) add("• " + tr("видеть наклон и движение телефона, пока открыта клавиатура"))
                        if ("microphone" in p.permissions) add("• " + tr("слышать громкость и частоты с микрофона, пока открыта клавиатура (сам звук мод не получает)"))
                        if ("app_info" in p.permissions) add("• " + tr("знать, в каком приложении вы печатаете"))
                        if ("media" in p.permissions) add("• " + tr("see what music is playing and control the player"))
                        if ("notifications" in p.permissions) add("• " + tr("see which app sent a notification (not what it says)"))
                        if ("overlay" in p.permissions) add("• " + tr("show its pill over other apps, even when the keyboard is closed"))
                        if ("settings_layout" in p.permissions) add("• " + tr("arrange the Settings home screen: order, pinned and hidden pages"))
                        if ("toolbar_layout" in p.permissions) add("• " + tr("arrange the keyboard toolbar: button order and hidden buttons"))
                        if ("screen" in p.permissions) add("• " + trs("показывать свой экран: на весь экран или плавающей панелью поверх приложения"))
                        if ("network" in p.permissions) add(
                            "• " + tr("выходить в интернет") + p.actions.filter { it.type == PluginActionType.HTTP }
                                .joinToString("") { "\n   ${tr(it.title)}: ${Uri.parse(it.url).host}" }
                        )
                    }.joinToString("\n") + "\n\n" + tr("Устанавливайте моды только из источников, которым доверяете. Оставить плагин включённым?")
                )
            },
            confirmButton = { Button(onClick = { pendingNetwork = null }) { Text(tr("Оставить")) } },
            dismissButton = {
                TextButton(onClick = {
                    PluginRepository.setEnabled(context, p.id, false)
                    pendingNetwork = null
                }) { Text(tr("Выключить")) }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PluginCard(p: KeyboardPlugin, expanded: Boolean, onExpand: () -> Unit, onDelete: (() -> Unit)?, onExport: ((KeyboardPlugin, Boolean) -> Unit)? = null, onEdit: ((KeyboardPlugin) -> Unit)? = null) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val settings by KeyboardPrefs.observe()
    val enabled = PluginRepository.isEnabled(p.id) && p.id !in PluginRepository.disabled
    val spec = remember(p.id, settings.shapeAmount) {
        val presets = ExpressiveShapePreset.decorative
        val pr = presets[(p.id.hashCode() and 0x7fffffff) % presets.size]
        WavySpec.of(pr).decor(settings)
    }
    // 12.1.0 alpha 35: the blob of an opened card wobbles; the value is read while drawing, so the card does not recompose
    val blobRot = animateFloatAsState(if (expanded) 28f else 0f, spring(dampingRatio = 0.45f, stiffness = 260f), label = "pluginBlob")
    PluginCardShell(enabled, onExpand) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    Modifier.size(54.dp).wavyBackground(spec, if (enabled) cs.primaryContainer else cs.surfaceContainerHighest) { blobRot.value },
                    contentAlignment = Alignment.Center
                ) { SpecIcon(p.icon, if (enabled) cs.onPrimaryContainer else cs.onSurfaceVariant, 24.dp) }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tr(p.name), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (p.usesNetwork) Icon(Icons.Rounded.Public, "Использует сеть", tint = cs.tertiary, modifier = Modifier.size(16.dp))
                    }
                    Text(
                        listOf("v${p.version}", p.author, p.summary).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { PluginRepository.setEnabled(context, p.id, it) },
                    thumbContent = if (enabled) {
                        { Icon(Icons.Rounded.Check, null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                    } else null
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = 400f)) + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // a long history inside the description is moved out to its own page; the card keeps the short text
                    val parts = remember(p.id, p.description, p.changelog) {
                        val (intro, fromText) = PluginChangelog.split(p.description)
                        intro to p.changelog.ifEmpty { fromText }
                    }
                    if (parts.first.isNotBlank()) Text(tr(parts.first), style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
                    if (parts.second.isNotEmpty()) ChangelogTeaser(p, parts.second)
                    val perms = p.permissions.filter { it in PluginParser.PERMISSIONS }
                    if (perms.isNotEmpty()) {
                        Text(tr("Разрешения"), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                        Text(
                            perms.joinToString("  ·  ") {
                                when (it) {
                                    "read_text" -> tr("читает текст")
                                    "clipboard" -> tr("буфер обмена")
                                    "launch" -> tr("открывает приложения")
                                    "ai" -> tr("ИИ по вашему ключу")
                                    "sensors" -> tr("датчики движения")
                                    "microphone" -> tr("громкость микрофона")
                                    "app_info" -> tr("видит приложение")
                                    "screen" -> trs("свой экран")
                                    "media" -> tr("music playing now and player controls")
                                    "notifications" -> tr("notification apps")
                                    "overlay" -> tr("draws over apps")
                                    "settings_layout" -> tr("arranges the Settings screen")
                                    "toolbar_layout" -> tr("arranges the toolbar")
                                    else -> tr("интернет")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall, color = cs.tertiary
                        )
                    }
                    if (p.config.isNotEmpty()) {
                        Text(tr("Настройки мода"), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                        ModConfigEditor(p)
                    }
                    if (p.actions.isNotEmpty()) {
                        Text(tr("Действия"), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                        Text(
                            p.actions.joinToString("  ·  ") { if (it.icon.startsWith("@") || it.icon.startsWith("data:")) tr(it.title) else "${it.icon} ${tr(it.title)}" },
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                        )
                    }
                    if (p.script != null) {
                        val lines = ScriptHost.logs[p.id].orEmpty()
                        var minLevel by remember(p.id) { mutableIntStateOf(0) }
                        var showMore by remember(p.id) { mutableStateOf(false) }
                        var refresh by remember(p.id) { mutableIntStateOf(0) }
                        val stamp = remember { java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US) }
                        val diag = remember(p.id, lines.size, refresh, enabled) { ScriptHost.diagnostics(p.id) }
                        val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                        val box = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainerHighest).padding(10.dp)
                        Text(tr("Журнал скрипта"), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                        if (diag != null) Text(diag, style = mono, color = cs.onSurfaceVariant, modifier = box)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            for ((lv, name) in listOf(0 to "Все записи", 2 to "Предупреждения", 3 to "Ошибки")) {
                                FilterChip(selected = minLevel == lv, onClick = { minLevel = lv }, label = { Text(trl(name)) })
                            }
                        }
                        val shown = lines.filter { it.level >= minLevel }.takeLast(if (showMore) 150 else 14)
                        val palette = listOf(cs.outline, cs.onSurfaceVariant, cs.tertiary, cs.error)
                        val logText = androidx.compose.ui.text.buildAnnotatedString {
                            shown.forEachIndexed { i, l ->
                                if (i > 0) append("\n")
                                pushStyle(androidx.compose.ui.text.SpanStyle(color = palette[l.level.coerceIn(0, 3)]))
                                append(stamp.format(java.util.Date(l.at)) + "  " + l.text)
                                pop()
                            }
                        }
                        if (shown.isEmpty()) {
                            Text(tr(if (enabled) "Пусто" else "Мод выключен"), style = mono, color = cs.onSurfaceVariant, modifier = box)
                        } else {
                            Text(logText, style = mono, modifier = box)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { refresh++ }) { Text(trl("Обновить сводку")) }
                            TextButton(onClick = { showMore = !showMore }) { Text(trl(if (showMore) "Показать меньше" else "Показать больше")) }
                            TextButton(onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(android.content.ClipData.newPlainText("script log", ScriptHost.exportLog(p.id)))
                                Toast.makeText(context, trl("Журнал скопирован"), Toast.LENGTH_SHORT).show()
                            }) { Text(trl("Копировать журнал")) }
                            TextButton(onClick = { ScriptHost.clearLog(p.id) }) { Text(trl("Очистить журнал")) }
                        }
                    }
                    if (p.shortcuts.isNotEmpty()) {
                        Text(tr("Сокращения (по пробелу)"), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                        Text(
                            p.shortcuts.entries.take(12).joinToString("\n") { (k, v) -> "$k → ${v.replace("\n", "⏎").take(40)}" } +
                                if (p.shortcuts.size > 12) "\n… " + tr("ещё {0}", p.shortcuts.size - 12) else "",
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                        )
                    }
                    if (p.symbols.isNotEmpty()) {
                        Text(tr("Символы"), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                        Text(p.symbols.joinToString("  ·  ") { "${it.icon} ${tr(it.title)} (${it.items.size})" }, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    if (p.layouts.isNotEmpty()) {
                        Text(tr("Раскладки"), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                        Text(
                            p.layouts.entries.joinToString("\n") { (id, rows) -> "$id: " + rows.joinToString(" / ") { r -> r.keys.joinToString("") { it.label.take(1) } } },
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 6, overflow = TextOverflow.Ellipsis
                        )
                    }
                    val skinOn = p.skin != null && settings.skinPlugin == p.id
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onEdit != null && (p.script != null || !p.builtIn)) {
                            FilledTonalButton(onClick = { onEdit(p) }) {
                                Icon(Icons.Rounded.Code, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr(if (p.builtIn || p.files.isNotEmpty()) "View code" else "Edit code"))
                            }
                        }
                        if (p.hasLook && !skinOn) {
                            FilledTonalButton(onClick = {
                                if (!enabled) PluginRepository.setEnabled(context, p.id, true)
                                PluginRepository.applyLook(context, p)
                                Toast.makeText(context, tr("Оформление «{0}» применено", tr(p.name)), Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(Icons.Rounded.FormatPaint, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Применить оформление"))
                            }
                        }
                        if (skinOn) {
                            OutlinedButton(onClick = { PluginRepository.removeSkin(context) }) {
                                Icon(Icons.Rounded.FormatColorReset, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Снять оформление"))
                            }
                        }
                        if (!p.builtIn) {
                            val old = SafeSave.backup(java.io.File(java.io.File(LocalContext.current.filesDir, "plugins"), "${p.id}.json"))
                            if (old.isFile) SaveFileButton(old, "previous-${p.id}.json", "Save previous version")
                        }
                        if (onExport != null) {
                            OutlinedButton(onClick = { onExport(p, false) }) {
                                Icon(Icons.Rounded.Upload, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Export plugin"))
                            }
                            if (p.script != null) {
                                OutlinedButton(onClick = { onExport(p, true) }) {
                                    Icon(Icons.Rounded.Code, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr("Export script (.js)"))
                                }
                            }
                        }
                        if (onDelete != null) {
                            OutlinedButton(onClick = onDelete) {
                                Icon(Icons.Rounded.DeleteOutline, null, modifier = Modifier.size(18.dp), tint = cs.error)
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Удалить"), color = cs.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ----------------------------------------------------------------------- резервная копия
