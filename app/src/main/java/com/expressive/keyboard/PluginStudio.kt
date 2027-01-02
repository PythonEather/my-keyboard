package com.expressive.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.lifecycle.repeatOnLifecycle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.draggable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// Plugin Studio: edit a plugin inside the app, run it at once, see its errors, undo a bad edit.
// The pure parts (patches, saved versions, the shell) are in PluginStudioCore.kt.

/**
 * Up to this size the whole text is coloured on every key press. Longer sources (beta 66) colour only the lines around the ones on
 * screen, so a big script stays smooth to type in.
 */
private const val HIGHLIGHT_FULL = 20_000
/** Lines coloured before and after the screen window, and how many lines the window moves in one step (so scrolling does not redo the colours at every pixel). */
private const val HIGHLIGHT_BEFORE = 60
private const val HIGHLIGHT_AFTER = 140
private const val HIGHLIGHT_STEP = 25
/** Longer sources are not shown in the editor at all (the text field gets slow); patches still work on them. */
private const val EDITOR_LIMIT = 250_000

private val JS_WORDS = setOf(
    "var", "let", "const", "function", "return", "if", "else", "for", "while", "do", "switch", "case", "break", "continue",
    "new", "this", "typeof", "instanceof", "in", "of", "try", "catch", "finally", "throw", "true", "false", "null", "undefined",
    "async", "await", "class", "extends", "default", "delete", "void"
)
private val LUA_WORDS = setOf(
    "local", "function", "return", "if", "then", "else", "elseif", "end", "for", "while", "do", "repeat", "until", "break",
    "in", "and", "or", "not", "true", "false", "nil", "goto"
)

/** Colours for the editor: comments, strings, numbers and keywords. */
private class CodeHighlight(
    private val lua: Boolean,
    private val comment: Color,
    private val string: Color,
    private val number: Color,
    private val keyword: Color,
    /** The first line (0-based) of the block of lines on screen; only used for long sources. */
    private val block: Int = 0
) : VisualTransformation {
    private val rx: Regex = if (lua)
        Regex("(--\\[(=*)\\[[\\s\\S]*?\\]\\2\\]|--[^\\n]*)|(\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*')|(\\b\\d+(?:\\.\\d+)?\\b)|(\\b[A-Za-z_][A-Za-z_0-9]*\\b)")
    else
        Regex("(/\\*[\\s\\S]*?\\*/|//[^\\n]*)|(\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'|`[^`]*`)|(\\b\\d+(?:\\.\\d+)?\\b)|(\\b[A-Za-z_\$][A-Za-z_\$0-9]*\\b)")

    override fun filter(text: AnnotatedString): TransformedText {
        val src = text.text
        // beta 66: a long source is coloured only around the screen: [from, to) are the characters of those lines
        var from = 0
        var to = src.length
        if (src.length > HIGHLIGHT_FULL) {
            val firstLine = (block * HIGHLIGHT_STEP - HIGHLIGHT_BEFORE).coerceAtLeast(0)
            val lastLine = block * HIGHLIGHT_STEP + HIGHLIGHT_STEP + HIGHLIGHT_AFTER
            var line = 0
            var i = 0
            from = if (firstLine == 0) 0 else src.length
            to = src.length
            while (i < src.length) {
                if (src[i] == '\n') {
                    line++
                    if (line == firstLine) from = i + 1
                    if (line == lastLine) { to = i; break }
                }
                i++
            }
            if (from > to) from = to
        }
        val words = if (lua) LUA_WORDS else JS_WORDS
        // the Lua pattern has an extra group (the = signs of a long comment), so its groups are numbered one higher after the comment
        val out = buildAnnotatedString {
            append(src)
            val window = if (from == 0 && to == src.length) src else src.substring(from, to)
            for (m in rx.findAll(window)) {
                val g = m.groups
                val color: Color? = if (lua) when {
                    g[1] != null -> comment
                    g[3] != null -> string
                    g[4] != null -> number
                    g[5] != null && g[5]!!.value in words -> keyword
                    else -> null
                } else when {
                    g[1] != null -> comment
                    g[2] != null -> string
                    g[3] != null -> number
                    g[4] != null && g[4]!!.value in words -> keyword
                    else -> null
                }
                if (color != null) addStyle(SpanStyle(color = color), from + m.range.first, from + m.range.last + 1)
            }
        }
        return TransformedText(out, OffsetMapping.Identity)
    }
}

/** A plain-text report to paste to whoever is helping with the plugin: versions, errors, the last log lines and the code around the error. */
internal fun buildPluginReport(context: Context, p: KeyboardPlugin, source: String): String {
    val sb = StringBuilder()
    sb.append("Plugin report\n")
    sb.append("Plugin: ").append(p.name).append(" (").append(p.id).append(") v").append(p.version).append('\n')
    sb.append("Engine: ").append(p.scriptEngine.name.lowercase()).append("  ·  enabled: ").append(PluginRepository.isEnabled(p.id)).append('\n')
    if (p.permissions.isNotEmpty()) sb.append("Permissions: ").append(p.permissions.sorted().joinToString(", ")).append('\n')
    sb.append("App: Expressive Keyboard Pro ").append(BuildConfig.VERSION_NAME).append('\n')
    sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")  ·  ")
        .append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
    sb.append("Source: ").append(source.length).append(" characters, ").append(source.count { it == '\n' } + 1).append(" lines\n")
    ScriptHost.diagnostics(p.id)?.let { sb.append("\nDiagnostics\n").append(it).append('\n') }
    PluginRepository.errors.filter { it.contains(p.id) }.takeIf { it.isNotEmpty() }?.let {
        sb.append("\nLoad errors\n").append(it.joinToString("\n")).append('\n')
    }
    val log = ScriptHost.exportLog(p.id).lines().filter { it.isNotBlank() }
    if (log.isNotEmpty()) sb.append("\nLast log lines\n").append(log.takeLast(20).joinToString("\n")).append('\n')
    val lastError = ScriptHost.logs[p.id].orEmpty().lastOrNull { it.level >= 3 }
    val lineNo = lastError?.let { errorLine(it.text) }
    if (lineNo != null) {
        val lines = source.lines()
        if (lineNo in 1..lines.size) {
            sb.append("\nCode around line ").append(lineNo).append('\n')
            for (i in (lineNo - 3).coerceAtLeast(1)..(lineNo + 3).coerceAtMost(lines.size)) {
                sb.append(if (i == lineNo) ">> " else "   ").append(i).append(": ").append(lines[i - 1].take(200)).append('\n')
            }
        }
    }
    return sb.toString().trimEnd()
}

/** The line number an error message points to ("line 42", ":42:" or "42:"), or null. */
internal fun errorLine(text: String): Int? {
    val m = Regex("(?:line\\s+|:)(\\d{1,6})(?:\\b|:)").find(text) ?: return null
    return m.groupValues[1].toIntOrNull()?.takeIf { it > 0 }
}

private fun copyText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun clipboardText(context: Context): String {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
}

private class ConsoleLine(val text: String, val kind: Int) // 0 output, 1 command, 2 error, 3 info

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PluginStudioDialog(
    plugin: KeyboardPlugin, unity: Boolean = false, startScene: String? = null,
    /** The real project's id when this Studio shows its AI test copy. */
    testOf: String? = null, onTest: (String) -> Unit = {}, onClose: () -> Unit
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val id = plugin.id
    val snaps = remember { PluginSnapshots(File(context.filesDir, "plugin_snapshots")) }
    // a plugin with files (a .zip, or one made in Studio) is edited as a package: the main script in the Code tab, the rest in Files
    val isPkg = !plugin.builtIn && plugin.files.isNotEmpty()
    val editable = !plugin.builtIn
    val lua = plugin.scriptEngine == PluginScriptEngine.LUA
    var pkg by remember(id) { mutableStateOf("") }
    var pkgSaved by remember(id) { mutableStateOf("") }
    var mapRequest by remember(id) { mutableStateOf<String?>(null) }

    // the source as it is installed now; "saved" follows what was last written by Save & Run
    var loaded by remember(id) { mutableStateOf(false) }
    var saved by remember(id) { mutableStateOf("") }
    var tfv by remember(id) { mutableStateOf(TextFieldValue("")) }
    LaunchedEffect(id) {
        val r = withContext(Dispatchers.IO) {
            if (isPkg) {
                val stored = PluginRepository.exportSource(context, plugin)?.second.orEmpty()
                val script = runCatching { PluginPackage.read(stored, PluginPackage.mainPath(stored)) }.getOrNull() ?: plugin.script.orEmpty()
                stored to script
            } else {
                null to (PluginRepository.exportScript(context, plugin) ?: PluginRepository.exportSource(context, plugin)?.second ?: "")
            }
        }
        r.first?.let { pkg = it; pkgSaved = it }
        saved = r.second
        tfv = TextFieldValue(r.second)
        loaded = true
    }
    // beta 63: the scene file open in the Scene tab (no code runs), its text, and a number that goes up when the text is replaced
    var sceneFilePath by remember(id) { mutableStateOf<String?>(null) }
    var sceneFileText by remember(id) { mutableStateOf("") }
    var sceneFileRev by remember(id) { mutableIntStateOf(0) }
    // 12.3.0 beta 51: scene changes that are not in the plugin's files yet count as unsaved too
    var sceneEdited by remember(id) { mutableStateOf(false) }
    var askPlay by remember(id) { mutableStateOf(false) }
    val pkgDirty = isPkg && pkg != pkgSaved
    val dirty = loaded && (tfv.text != saved || pkgDirty || sceneEdited)
    val tooBig = tfv.text.length > EDITOR_LIMIT

    // beta 66: terrains held in memory for the scene view are let go when the Studio closes
    DisposableEffect(id) { onDispose { StudioTerrain.clear(id); StudioMapEdits.clear(id) } }

    // beta 66: the syntax check. While typing it runs after a short pause (off the main thread) and shows its result above the code;
    // Save & Run checks again and stops with a popup when the code does not compile
    var syntax by remember(id) { mutableStateOf<SyntaxCheck.Problem?>(null) }
    var syntaxChecked by remember(id) { mutableStateOf(false) }
    var syntaxPopup by remember(id) { mutableStateOf<SyntaxCheck.Problem?>(null) }
    LaunchedEffect(id, loaded, tfv.text, lua) {
        if (!loaded || tfv.text.length > SyntaxCheck.LIVE_LIMIT) { syntax = null; syntaxChecked = false; return@LaunchedEffect }
        delay(if (syntaxChecked) 700L else 100L)
        val text = tfv.text
        val r = withContext(Dispatchers.Default) { SyntaxCheck.check(text, lua) }
        syntax = r
        syntaxChecked = true
    }

    // undo inside the editor (separate from the saved versions)
    val history = remember(id) { mutableStateListOf<String>() }
    var lastPush by remember(id) { mutableLongStateOf(0L) }
    fun edit(v: TextFieldValue) {
        if (v.text != tfv.text) {
            val now = System.currentTimeMillis()
            if (now - lastPush > 700L || history.isEmpty()) {
                history += tfv.text
                if (history.size > 60) history.removeAt(0)
            }
            lastPush = now
        }
        tfv = v
    }

    // unity: the docked, Unity-style editor of PocketLight (beta 55); it opens on the Scene
    var tab by remember { mutableIntStateOf(if (unity) 1 else 0) }
    var split by remember { mutableStateOf(false) }
    // the files opened from the Project panel (page 10), and the one on screen
    var openPaths by remember(id) { mutableStateOf(emptyList<String>()) }
    var openPath by remember(id) { mutableStateOf<String?>(null) }
    var splitAt by remember { mutableFloatStateOf(0.5f) }
    var viewMenu by remember { mutableStateOf(false) }
    var sceneSelect by remember { mutableStateOf<String?>(null) }
    var runAt by remember(id) { mutableLongStateOf(0L) }
    var status by remember(id) { mutableStateOf<String?>(null) }
    var confirmClose by remember { mutableStateOf(false) }
    var versionsOpen by remember { mutableStateOf(false) }
    var texturing by remember { mutableStateOf(false) }
    var handTools by remember { mutableStateOf(false) }
    var navEditing by remember { mutableStateOf(false) }
    // 12.3.0 beta 16: the Atlas editor, shown only for 2D projects
    var atlasEditing by remember { mutableStateOf(false) }
    // 12.2.0 beta 22: the Sound Lab
    var soundLab by remember { mutableStateOf(false) }
    // 12.2.0 beta 65: Voice Acting. The MCP sends lines, the user records them; [voiceOpen] is how many still wait (the red number on the Voice button)
    var voiceActing by remember { mutableStateOf(false) }
    var voiceOpen by remember(plugin.id) { mutableIntStateOf(VoiceDirector.open(plugin.id)) }
    DisposableEffect(plugin.id) {
        val changed: () -> Unit = { voiceOpen = VoiceDirector.open(plugin.id) }
        VoiceDirector.listen(changed)
        VoiceDirector.log = { project, line -> ScriptHost.log(project, line) }
        voiceOpen = VoiceDirector.open(plugin.id)
        onDispose { VoiceDirector.unlisten(changed) }
    }
    // 12.2.0 beta 66: the view distance of the Studio scene, picked on the toolbar (below 0: the quality tier decides). It counts only while this Studio is open.
    var viewDistance by remember { mutableFloatStateOf(GlTier.studioDistance) }
    DisposableEffect(Unit) {
        GlTier.studioOpen = true
        GlSupport.liveVersion++
        onDispose { GlTier.studioOpen = false; GlSupport.liveVersion++ }
    }
    var importingModel by remember { mutableStateOf(false) }
    // 12.2.0 beta 16: the mesh editor (the Mesh button of the docked top bar)
    var meshEditing by remember { mutableStateOf(false) }
    // 12.2.0 beta 12: the shader editor beside the scene (the Shader button of the docked top bar)
    var shaderOpen by remember { mutableStateOf(false) }
    // 12.3.0 beta 23: the docked Studio opens in the simple editor; Advanced shows every panel and tool, and the choice is remembered.
    // 2D and 2.5D projects have their own editor and are not changed.
    val editorPrefs = remember { context.getSharedPreferences("pocketlight_editor", android.content.Context.MODE_PRIVATE) }
    var advanced by remember { mutableStateOf(editorPrefs.getBoolean("advanced", false)) }
    val project2d = remember(pkg) { isPkg && Scene2d.isProject(pkg) }
    val simpleMode = unity && !advanced && !project2d
    fun chooseAdvanced(on: Boolean) {
        advanced = on
        if (!on) shaderOpen = false
        editorPrefs.edit().putBoolean("advanced", on).apply()
    }
    // beta 10: a model that was imported but not taken by a scene does not wait for the next time the Studio opens
    DisposableEffect(plugin.id) { onDispose { StudioAddModels.clear(plugin.id) } }
    val vScroll = rememberScrollState()
    val lineHeightPx = with(if (unity) studioDensity(context) else density) { 18.sp.toPx() }

    fun jumpToLine(n: Int) {
        val lines = tfv.text.split('\n')
        val target = n.coerceIn(1, lines.size)
        var off = 0
        for (i in 0 until target - 1) off += lines[i].length + 1
        tfv = tfv.copy(selection = TextRange(off))
        tab = 0
        scope.launch { vScroll.animateScrollTo(((target - 4).coerceAtLeast(0) * lineHeightPx).toInt()) }
    }

    /** Puts the open scene file's changes into the plugin's files. False when that failed. */
    fun flushScene(): Boolean {
        val open = sceneFilePath
        if (!sceneEdited || open == null) return true
        return try {
            val there = PluginPackage.list(pkg).any { it.path == open }
            pkg = if (there) PluginPackage.write(pkg, open, sceneFileText) else PluginPackage.add(pkg, open, sceneFileText)
            sceneEdited = false
            true
        } catch (e: Exception) {
            Toast.makeText(context, tr("Could not save the scene: {0}", e.message ?: ""), Toast.LENGTH_LONG).show()
            false
        }
    }

    fun saveAndRun(text: String = tfv.text, closeAfter: Boolean = false, force: Boolean = false, then: () -> Unit = {}) {
        scope.launch {
            // beta 66: a script that does not compile is not saved and run; the popup says where, and Save anyway still saves it
            if (!force) {
                val problem = withContext(Dispatchers.Default) { SyntaxCheck.check(text, lua) }
                if (problem != null) {
                    syntax = problem
                    syntaxChecked = true
                    syntaxPopup = problem
                    return@launch
                }
            }
            if (!flushScene()) return@launch
            // for a package the saved versions hold the whole stored plugin, for a single script only its text
            val previous = if (isPkg) pkgSaved else saved
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val full = if (isPkg) PluginPackage.write(pkg, PluginPackage.mainPath(pkg), text) else text
                    snaps.save(id, previous)
                    // the docked PocketLight Studio keeps a project that is off, off: Play (project page) is what turns it on
                    PluginRepository.importText(context, full, startOn = if (unity && !PluginRepository.isEnabled(id)) false else null).getOrThrow() to full
                }
            }
            r.onSuccess { (p, full) ->
                saved = text
                if (isPkg) { pkg = full; pkgSaved = full }
                if (text != tfv.text) tfv = TextFieldValue(text)
                runAt = System.currentTimeMillis()
                status = null
                val added = p.permissions - plugin.permissions
                val msg = when {
                    p.id != id -> tr("The id changed, so a new plugin «{0}» was installed; the old one is still there", p.name)
                    added.isNotEmpty() -> tr("Saved and reloaded. New permissions: {0}", added.joinToString(", "))
                    else -> tr("Saved and reloaded")
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                then()
                if (closeAfter) onClose()
            }.onFailure {
                status = it.message ?: it.toString()
                runAt = System.currentTimeMillis()
                Toast.makeText(context, tr("Not saved: {0}", it.message), Toast.LENGTH_LONG).show()
            }
        }
    }

    fun restore(text: String) {
        history += tfv.text
        sceneEdited = false
        if (isPkg) {
            val script = runCatching { PluginPackage.read(text, PluginPackage.mainPath(text)) }.getOrNull() ?: tfv.text
            pkg = text
            tfv = TextFieldValue(script)
            saveAndRun(script)
        } else {
            tfv = TextFieldValue(text)
            saveAndRun(text)
        }
    }

    // Build .zip: the whole plugin (as it is in the Studio, saved or not) written to a file the user picks
    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val full = PluginPackage.write(pkg, PluginPackage.mainPath(pkg), tfv.text)
                    val z = PluginPackage.toZip(full) { mark -> PluginParser.mediaFile(context, id, mark)?.readBytes() }
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(z.bytes) } ?: error("cannot open file")
                    z.missing
                }
            }
            val msg = r.fold(
                { missing -> if (missing.isEmpty()) tr("Saved the .zip") else tr("Saved the .zip without: {0}", missing.joinToString(", ")) },
                { tr("Could not build the .zip: {0}", it.message) }
            )
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    fun requestClose() { if (dirty) confirmClose = true else onClose() }

    // tab codes: 0 Code, 1 Scene, 2 Log, 3 Patch, 4 Shell, 5 Files (plugins with files only, after Code)
    val tabCodes = if (isPkg) listOf(0, 5, 1, 2, 3, 4) else listOf(0, 1, 2, 3, 4)
    val tabNames = mapOf(0 to tr("Code"), 1 to tr("Scene"), 2 to tr("Log"), 3 to tr("Patch"), 4 to tr("Shell"), 5 to tr("Files"))
    // the files of the plugin for the Project panel of the docked editor
    val projectFiles = remember(pkg, isPkg) { if (isPkg) runCatching { PluginPackage.list(pkg) }.getOrDefault(emptyList()).map { it.path }.sorted() else emptyList() }
    // 12.2.0 beta 66: when the MCP installs a new version of this project, read it again at once (like Roblox Studio), so the scene,
    // the code and the Project panel show it without closing the Studio. Unsaved edits here are never thrown away.
    val externalRev = StudioExternal.rev
    LaunchedEffect(id, externalRev) {
        if (externalRev == 0 || StudioExternal.lastProject != id || !loaded) return@LaunchedEffect
        // 12.2.0 beta 84: say what the AI just changed (a newer change cancels this one, so a long build shows the latest)
        kotlinx.coroutines.delay(350)
        McpActivity.latestChange(McpRuntime.console.snapshot(), id, System.currentTimeMillis())?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        val r = withContext(Dispatchers.IO) {
            if (isPkg) {
                val stored = PluginRepository.exportSource(context, plugin)?.second.orEmpty()
                val script = runCatching { PluginPackage.read(stored, PluginPackage.mainPath(stored)) }.getOrNull() ?: plugin.script.orEmpty()
                stored to script
            } else {
                null to (PluginRepository.exportScript(context, plugin) ?: PluginRepository.exportSource(context, plugin)?.second ?: "")
            }
        }
        val newPkg = r.first
        val newScript = r.second
        if (newScript == saved && (newPkg == null || newPkg == pkgSaved)) return@LaunchedEffect
        if (tfv.text != saved || (isPkg && pkg != pkgSaved) || sceneEdited) {
            Toast.makeText(context, tr("The project was changed from outside, but you have unsaved edits here. Save & Run keeps yours."), Toast.LENGTH_LONG).show()
            return@LaunchedEffect
        }
        newPkg?.let { pkg = it; pkgSaved = it }
        saved = newScript
        tfv = TextFieldValue(newScript)
        // an open scene file is made again from the new text (the number goes up)
        val open = sceneFilePath
        if (open != null && newPkg != null) {
            val t = runCatching { PluginPackage.read(newPkg, open) }.getOrNull()
            if (t != null && t != sceneFileText) { sceneFileText = t; sceneFileRev++ }
        }
    }
    fun openSceneFile(path: String) {
        val text = runCatching { PluginPackage.read(pkg, path) }.getOrNull()
        if (text == null) { Toast.makeText(context, tr("This file is not text: it cannot be edited here"), Toast.LENGTH_SHORT).show(); return }
        StudioMapEdits.clear(id)   // beta 68: a file opened again starts from what is saved
        sceneFilePath = path; sceneFileText = text; sceneFileRev++; sceneEdited = false
        mapRequest = null; tab = 1
    }
    /** Writes a scene file into the plugin's files (made new, or replaced). The plugin changes when Update plugin is pressed. */
    fun saveSceneFile(path: String, text: String): String {
        return try {
            val exists = PluginPackage.list(pkg).any { it.path == path }
            pkg = if (exists) PluginPackage.write(pkg, path, text) else PluginPackage.add(pkg, path, text)
            if (sceneFilePath == path) { sceneFileText = text; sceneEdited = false }
            tr("Saved to {0}. Update plugin keeps it, and kb.loadScene(\"{0}\") reads it.", path)
        } catch (e: Exception) {
            tr("Could not save the scene: {0}", e.message ?: "")
        }
    }
    fun worldFrom(text: String) {
        SafeGraphics.init(context.filesDir)
        if (SafeGraphics.load(plugin.id)) GlSupport.touchScenes(plugin.id)
        val world = if (isPkg) SceneWorldFile.decode(runCatching { PluginPackage.read(text, SceneWorldFile.PATH) }.getOrNull()) else null
        if (SceneWorld.set(plugin.id, world)) GlSupport.touchScenes(plugin.id)
        SceneEdits.load(plugin.id, if (isPkg) runCatching { PluginPackage.read(text, SceneEdits.PATH) }.getOrNull() else null)
    }
    LaunchedEffect(plugin.id, pkg, loaded) { if (loaded) worldFrom(pkg) }
    val savedNow by androidx.compose.runtime.rememberUpdatedState(pkgSaved)
    val loadedNow by androidx.compose.runtime.rememberUpdatedState(loaded)
    DisposableEffect(plugin.id) { onDispose { if (loadedNow) worldFrom(savedNow) } }
    // beta 64: a project made from a template opens on its scene file (once the files are loaded)
    var startSceneDone by remember(id) { mutableStateOf(false) }
    LaunchedEffect(loaded, startScene) {
        if (loaded && !startSceneDone && startScene != null && isPkg && sceneFilePath == null) {
            startSceneDone = true
            if (runCatching { PluginPackage.list(pkg).any { it.path == startScene } }.getOrDefault(false)) {
                // the game's own scene wins over the file, unless the code only shows the file or the game never made a scene
                val hasScene = ScriptHost.lastScenesOf(plugin.id).isNotEmpty() ||
                    StudioSceneCache.load(context.applicationContext, plugin.id).isNotEmpty()
                if (!hasScene || PocketLightTemplates.isStarterScript(tfv.text)) openSceneFile(startScene)
            }
        }
    }
    fun openProjectFile(path: String) {
        val kind = StudioFileKind.of(path)
        if (kind == StudioFileKind.SCENE) { openSceneFile(path); return }
        // a map also shows its preview in the scene, beside its text
        if (kind == StudioFileKind.MAP) mapRequest = path
        if (path !in openPaths) openPaths = openPaths + path
        openPath = path
        split = true
        tab = 10
    }

    val statusBlock: @Composable (Boolean) -> Unit = { compact ->
        // ---------- result of the last run
        val lastError = ScriptHost.logs[id].orEmpty().lastOrNull { it.level >= 3 && it.at >= runAt && runAt > 0L }
        val banner = status ?: lastError?.text
        if (banner != null) {
            val n = errorLine(banner)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.errorContainer)
                    .clickable { if (n != null) jumpToLine(n) else tab = 2 }.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(18.dp))
                Text(
                    banner.take(if (compact) 160 else 220) + if (n != null) "  → " + tr("tap to go to line {0}", n) else "",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onErrorContainer, maxLines = if (compact) 2 else 4
                )
            }
        } else if (!compact && runAt > 0L && ScriptHost.stoppedMods[id] == null) {
            Text(tr("Running the saved version"), Modifier.padding(horizontal = 16.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        ScriptHost.stoppedMods[id]?.let {
            Text(it, Modifier.padding(horizontal = 16.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
    // 12.2.0 beta 12: the shader editor, shown on the right of the docked scene while the Shader button is on
    val shaderPanelContent: @Composable () -> Unit = {
        // 12.2.0 beta 15: the material list on the left of the editor (it works on the scene file that is open in the Scene tab)
        var openShader by remember { mutableStateOf<String?>(null) }
        var requestPath by remember { mutableStateOf<String?>(null) }
        var requestRev by remember { mutableIntStateOf(0) }
        var materialsShown by remember { mutableStateOf(true) }
        Row(Modifier.fillMaxSize()) {
            if (materialsShown) MaterialStrip(
                pluginId = plugin.id,
                sceneFile = sceneFilePath?.let { StudioSceneFile(it, sceneFileText, sceneFileRev) },
                openShader = openShader,
                shaderFiles = projectFiles.filter { ShaderHook.cleanPath(it) != null },
                pictureFiles = projectFiles.filter { f -> f.substringAfterLast('.', "").lowercase().let { it == "png" || it == "jpg" || it == "jpeg" || it == "webp" } },
                editable = editable,
                onSceneText = { sceneFileText = it; sceneFileRev++; sceneEdited = true },
                onOpenShader = { requestPath = it; requestRev++ },
                modifier = Modifier.fillMaxHeight()
            )
            Box(Modifier.weight(1f).fillMaxHeight()) {
                ShaderEditorPanel(
                    pkg = pkg, pluginId = plugin.id, projectFiles = projectFiles, editable = editable,
                    onPkg = { pkg = it }, onClose = { shaderOpen = false },
                    requestPath = requestPath, requestRev = requestRev, onFile = { openShader = it },
                    materialsShown = materialsShown, onToggleMaterials = { materialsShown = !materialsShown }
                )
            }
        }
    }
    // the Scene tab (with the map preview of a package), also used by the docked editor, which keeps it composed under the other tabs
    val sceneContent: @Composable () -> Unit = {
        val sceneTab: @Composable () -> Unit = {
            StudioSceneTab(
                plugin = plugin, source = tfv.text, lua = lua, editable = editable,
                selectRequest = sceneSelect, onSelectRequestHandled = { sceneSelect = null },
                onSourceEdit = { edit(TextFieldValue(it, tfv.selection)) },
                onGoToLine = { jumpToLine(it) },
                docked = unity, projectFiles = projectFiles, onOpenFile = { openProjectFile(it) },
                sceneFile = sceneFilePath?.let { StudioSceneFile(it, sceneFileText, sceneFileRev) },
                onSceneFileText = { sceneFileText = it; sceneFileRev++; sceneEdited = true },
                onSaveSceneFile = { p, t -> saveSceneFile(p, t) },
                onCloseSceneFile = { if (flushScene()) { sceneFilePath = null; StudioMapEdits.clear(id) } },
                onSaveProject = { saveAndRun() },
                canSaveScene = isPkg && editable,
                projectText = { p -> if (isPkg) runCatching { PluginPackage.read(pkg, p) }.getOrNull() else null },
                sidePanel = if (unity && isPkg && shaderOpen) shaderPanelContent else null,
                simple = simpleMode || (unity && split && tab != 1 && !project2d)
            )
        }
        // 12.3.0 beta 16: a 2D or 2.5D project has its own Scene tab; 3D projects keep theirs
        val is2d = remember(pkg) { isPkg && Scene2d.isProject(pkg) }
        if (is2d) Box(Modifier.fillMaxSize()) {
            Studio2dScene(
                pkg = pkg, pluginId = plugin.id, editable = editable && loaded, atlasOpen = atlasEditing,
                onOpenAtlas = { atlasEditing = true }, onChange = { pkg = it },
                narrow = split && tab != 1
            )
            if (StudioRuntime.session) StudioGameWindow(plugin.id)
        } else if (isPkg) StudioSceneOrMaps(pkg, mapRequest, { mapRequest = null }, sceneTab) else sceneTab()
    }
    val tabBody: @Composable () -> Unit = {
        when {
            !loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            tab == 0 -> StudioCodeTab(
                tfv = tfv, onChange = { edit(it) }, editable = editable, tooBig = tooBig, lua = lua,
                vScroll = vScroll, plugin = plugin,
                syntax = syntax, syntaxChecked = syntaxChecked, onGoToLine = { jumpToLine(it) },
                onShowInScene = { sceneSelect = it; tab = 1 }
            )
            tab == 1 -> sceneContent()
            tab == 5 -> StudioFilesTab(
                showTextures = !unity,
                showSounds = !unity,
                showImport = !unity,
                pkg = pkg, editable = editable, plugin = plugin,
                onChange = { pkg = it },
                onOpenMain = { tab = 0 },
                onPreviewMap = { mapRequest = it; tab = 1 },
                onOpenScene = { openSceneFile(it) },
                onBuildZip = {
                    val stem = id.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "plugin" }
                    zipLauncher.launch("$stem.zip")
                }
            )
            tab == 2 -> StudioLogTab(plugin, tfv.text, onJump = { jumpToLine(it) })
            tab == 3 -> StudioPatchTab(
                editable = editable,
                current = tfv.text,
                onApplied = { text, run ->
                    history += tfv.text
                    tfv = TextFieldValue(text)
                    if (run) saveAndRun(text) else tab = 0
                }
            )
            else -> StudioShellTab(
                plugin = plugin, source = tfv.text,
                onUndo = {
                    val last = snaps.list(id).firstOrNull()
                    if (last == null) "no saved versions yet" else { restore(snaps.read(last)); "restored the version from " + java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(last.at)) }
                },
                onVersions = { snaps.list(id).size }
            )
        }
    }
    var allFiles by remember { mutableStateOf(false) }
    val tabContent: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (!loaded || tab == 1 || (tab == 0 && tooBig) || (tab == 5 && allFiles)) Column(Modifier.fillMaxSize()) {
                    if (tab == 5 && allFiles) GlassPill("Back to simple list", Modifier.padding(8.dp)) { allFiles = false }
                    if (loaded && tab != 1) KitHint(tab)
                    Box(Modifier.weight(1f).fillMaxWidth()) { tabBody() }
                } else when (tab) {
                    0 -> NextCodePage(tfv, editable, syntax, { edit(it) }, { jumpToLine(it) }, vScroll)
                    5 -> NextFilesPage(pkg, editable, { pkg = it }, { tab = 0 }, { openSceneFile(it) }, {
                        zipLauncher.launch(id.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "plugin" } + ".zip")
                    }, { allFiles = true }, { openProjectFile(it) })
                    10 -> StudioOpenPage(
                        pkg, editable, openPaths, openPath,
                        onPick = { openPath = it },
                        onCloseFile = { p ->
                            val at = openPaths.indexOf(p)
                            val left = openPaths - p
                            openPaths = left
                            if (openPath == p) openPath = left.getOrNull(at.coerceAtMost(left.lastIndex))
                            if (left.isEmpty()) { split = false; tab = 1 }
                        },
                        onChange = { pkg = it },
                        mainEditor = {
                            if (tooBig) PartEditor(tfv.text, editable) { edit(TextFieldValue(it)) }
                            // Find scrolls here instead of leaving for the Code page
                            else NextCodePage(tfv, editable, syntax, { edit(it) }, { n -> scope.launch { vScroll.animateScrollTo(((n - 4).coerceAtLeast(0) * lineHeightPx).toInt()) } }, vScroll)
                        }
                    )
                    2 -> NextLogPage(plugin, tfv.text, { jumpToLine(it) })
                    3 -> NextPatchPage(editable, tfv.text, { text, run ->
                        history += tfv.text
                        tfv = TextFieldValue(text)
                        if (run) saveAndRun(text) else tab = 0
                    })
                    else -> NextShellPage()
                }
            }
        }
    }
    // 12.2.0 beta 65: a voice take that was kept goes into the installed project at once (so sound_info and kb.playAudio see it) and into the open
    // package, without saving anything else that is waiting in the Studio. Returns null when it worked, or the reason it did not.
    suspend fun keepVoice(path: String, wav: ByteArray): String? {
        if (!isPkg || !editable) return uiL("This project cannot hold sound files.", "В этот проект нельзя добавлять звуки.")
        val r = withContext(Dispatchers.IO) {
            runCatching {
                val before = pkgSaved
                val after = PluginPackage.putBytes(before, path, wav, replace = true)
                snaps.save(id, before)
                PluginRepository.importText(context, after, startOn = if (unity && !PluginRepository.isEnabled(id)) false else null).getOrThrow()
                after
            }
        }
        return r.fold(
            { after ->
                pkgSaved = after
                pkg = PluginPackage.putBytes(pkg, path, wav, replace = true)
                null
            },
            { it.message ?: it.toString() }
        )
    }
    // Play, Pause and Stop, the same in both top bars. With unsaved code the green button saves and runs first.
    val playButtons: @Composable () -> Unit = {
        if (editable) {
            val playingNow = StudioRuntime.playing
            if (dirty) GlassPill(tr("Save & Run"), Modifier.height(32.dp), color = GlassBlue, enabled = loaded) {
                saveAndRun()
                val game = plugin.display != null
                StudioRuntime.session = !game; StudioRuntime.playing = !game
            }
            if (StudioRuntime.session) GlassPill(tr("Stop"), Modifier.height(32.dp), color = GlassRed, enabled = loaded) { ScriptHost.studioStop() }
            GlassPill(tr(if (playingNow) "Pause" else "Play"), Modifier.widthIn(min = 72.dp).height(32.dp), color = GlassGreen, enabled = loaded) {
                if (!playingNow && dirty) askPlay = true
                else if (!StudioRuntime.session) ScriptHost.studioPlay()
                else if (playingNow) ScriptHost.studioPause()
                else StudioRuntime.playing = true
            }
        }
    }
    val undoButton: @Composable () -> Unit = {
        if (editable) GlassPill(tr("Undo"), Modifier.height(32.dp), enabled = history.isNotEmpty()) {
            if (history.isNotEmpty()) { tfv = TextFieldValue(history.removeAt(history.lastIndex)); lastPush = 0L }
        }
    }
    val usesAtlas by androidx.compose.runtime.produceState(false, pkg) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { Atlas.uses(pkg) }.getOrDefault(false) }
    }
    val pageTabs: () -> List<RibbonItem> = {
        fun page(code: Int, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector) =
            RibbonItem(label, icon, tab == code) { allFiles = false; tab = code }
        buildList<RibbonItem> {
            add(page(1, "Scene", Icons.Rounded.ViewInAr))
            add(page(0, "Code", Icons.Rounded.Code))
            if (isPkg) add(page(5, "Files", Icons.Rounded.Folder))
            add(page(2, "Log", Icons.Rounded.BugReport))
            if (openPaths.isNotEmpty()) add(page(10, "Open", Icons.Rounded.Description))
            add(RibbonItem("Split", Icons.Rounded.VerticalSplit, split) {
                split = !split
                if (split && tab == 1) tab = 0
            })
        }
    }
    val railGroups: () -> List<List<RibbonItem>> = {
        val build = mutableListOf<RibbonItem>()
        val look = mutableListOf<RibbonItem>()
        val audio = mutableListOf<RibbonItem>()
        if (isPkg && editable && loaded) {
            build.add(RibbonItem("Mesh", Icons.Rounded.Category) { meshEditing = true })
            build.add(RibbonItem("Import", Icons.Rounded.FileOpen) { importingModel = true })
            if (usesAtlas || project2d) build.add(RibbonItem("Sprites", Icons.Rounded.GridOn) { atlasEditing = true })
            look.add(RibbonItem("Textures", Icons.Rounded.Image) { texturing = true })
            look.add(RibbonItem("Tools", Icons.Rounded.Build) { handTools = true })
            look.add(RibbonItem("Shader", Icons.Rounded.AutoAwesome, shaderOpen) { shaderOpen = !shaderOpen; tab = 1 })
            audio.add(RibbonItem("Sound", Icons.Rounded.GraphicEq) { soundLab = true })
            audio.add(RibbonItem(if (voiceOpen > 0) "Voice ($voiceOpen)" else "Voice", Icons.Rounded.Mic) { voiceActing = true })
        }
        fun expert(code: Int, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector) =
            RibbonItem(label, icon, tab == code) { tab = code }
        listOf(build, look, audio, listOf(expert(3, "Patch", Icons.Rounded.ContentPaste), expert(4, "Shell", Icons.Rounded.Terminal)))
    }
    val viewItems: () -> List<Pair<String, () -> Unit>> = {
        buildList<Pair<String, () -> Unit>> {
            if (!project2d) add((if (advanced) "Simple editor" else "Advanced editor") to { chooseAdvanced(!advanced); tab = 1 })
            if (simpleMode) add("Camera" to { tab = 1; SimpleHud.cameraMenu = true })
            if (simpleMode && SimpleHud.flicker != null) add("Flicker list" to { tab = 1; SimpleHud.flickerOpen = !SimpleHud.flickerOpen })
            add((if (viewDistance < 0f) "Distance: Auto" else if (viewDistance == 0f) "Distance: all" else "Distance: ${viewDistance.toInt()} m") to {
                val steps = floatArrayOf(-1f, 100f, 250f, 500f, 1000f, 0f)
                viewDistance = steps[(steps.indexOfFirst { it == viewDistance } + 1) % steps.size]
                GlTier.studioDistance = viewDistance
                GlSupport.liveVersion++
            })
            add("Reset scene" to { StudioRuntime.resetTick++; Unit })
            if (editable) {
                add("Step one frame" to { StudioRuntime.stepTick++; Unit })
                add("Versions" to { versionsOpen = true })
            }
        }
    }
    val tabIcon: (Int) -> androidx.compose.ui.graphics.vector.ImageVector = { code ->
        when (code) {
            0 -> Icons.Rounded.Code
            1 -> Icons.Rounded.ViewInAr
            2 -> Icons.Rounded.BugReport
            3 -> Icons.Rounded.ContentPaste
            5 -> Icons.Rounded.Folder
            else -> Icons.Rounded.Terminal
        }
    }
    val unityTopBar: @Composable () -> Unit = {
        val ucs = MaterialTheme.colorScheme
        Row(
            Modifier.fillMaxWidth().height(38.dp).background(RibbonBack).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            GlassPill(uiL("Back", "Назад"), Modifier.height(32.dp)) { requestClose() }
            undoButton()
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                pageTabs().forEach { StudioTab(it) }
                // 12.3.0 beta 43: navigation drawing and baking, in the top bar
                if (isPkg && editable && loaded) StudioTab(RibbonItem("Nav", Icons.Rounded.Route, navEditing) { navEditing = true })
                Box {
                    StudioTab(RibbonItem("View", Icons.Rounded.Visibility, viewMenu) { viewMenu = true })
                    KitMenu(viewMenu, { viewMenu = false }) {
                        viewItems().forEach { (name, go) ->
                            androidx.compose.material3.DropdownMenuItem(text = { Text(name) }, onClick = { viewMenu = false; go() })
                        }
                    }
                }
                Text(
                    tr(plugin.name) + (if (!editable) " (" + tr("read only") + ")" else if (dirty) " *" else ""),
                    Modifier.padding(start = 8.dp), color = if (dirty) ucs.tertiary else ucs.onSurfaceVariant, fontSize = 11.sp, maxLines = 1, softWrap = false
                )
            }
            playButtons()
        }
    }

    Dialog(
        onDismissRequest = { requestClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        MaterialTheme(colorScheme = StudioNewDark, shapes = StudioNewShapes) {
        if (navEditing) NavDialog(pkg = pkg, pluginId = plugin.id, onChange = { pkg = it }, onClose = { navEditing = false })
        if (handTools) HandToolsDialog(pkg = pkg, pluginId = plugin.id, onChange = { pkg = it }, onClose = { handTools = false })
        if (texturing) TexturesDialog(pkg = pkg, pluginId = plugin.id, onChange = { pkg = it }, onClose = { texturing = false })
        if (atlasEditing) AtlasEditorDialog(pkg = pkg, pluginId = plugin.id, onChange = { pkg = it }, onClose = { atlasEditing = false })
        if (soundLab) SoundLabDialog(pkg = pkg, pluginId = plugin.id, onChange = { pkg = it }, onClose = { soundLab = false })
        if (voiceActing) VoiceActingDialog(project = plugin.id, onKeep = { path, wav -> keepVoice(path, wav) }, onClose = { voiceActing = false })
        if (meshEditing) MeshEditorDialog(
            pkg = pkg, pluginId = plugin.id,
            onSaved = { stored, glbPath ->
                pkg = stored
                Toast.makeText(context, uiL("Saved $glbPath. Save the project to keep it.", "Сохранено: $glbPath. Сохраните проект, чтобы оно осталось."), Toast.LENGTH_LONG).show()
            },
            onClose = { meshEditing = false }
        )
        if (importingModel) ImportModelDialog(
            pkg = pkg, pluginId = plugin.id,
            onApply = { stored, count ->
                pkg = stored
                importingModel = false
                Toast.makeText(context, uiL("Files imported into models/: $count. Save the project to keep them.", "Файлов импортировано в models/: $count. Сохраните проект, чтобы они остались."), Toast.LENGTH_LONG).show()
            },
            onClose = { importingModel = false }
        )
        }
        if (unity) {
            // beta 80: PocketLight's landscape Studio is full screen
            HideSystemBarsInDialog()
            // beta 56: the Studio sends the plugin's frame events itself while it is playing, and stops when it closes
            DisposableEffect(Unit) { onDispose { StudioRuntime.reset(); StudioShaders.clear(plugin.id); ShaderStatus.clear(plugin.id) } }
            // beta 58: the plugin's frames are sent only while the scene is on screen, so typing in the Code tab is not slowed by the game
            SideEffect { StudioRuntime.sceneVisible = tab == 1 || split }
            StudioFrameDriver()
            // a test copy starts playing by itself
            LaunchedEffect(loaded) {
                if (testOf != null && loaded) {
                    kotlinx.coroutines.delay(900)
                    if (!StudioRuntime.session) { ScriptHost.studioPlay(); StudioRuntime.autoSession = StudioRuntime.sessionId }
                }
            }
            // beta 59: the game's screen is opened for the Studio while it is on screen, and closed when it leaves
            val studioOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            LaunchedEffect(plugin.id, studioOwner) {
                studioOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                    try {
                        while (true) { ScriptHost.studioOpen(plugin.id); kotlinx.coroutines.delay(500) }
                    } finally {
                        ScriptHost.studioEnd()
                    }
                }
            }
            val base = MaterialTheme.typography
            val compactType = base.copy(
                titleMedium = base.titleMedium.copy(fontSize = 14.sp), titleSmall = base.titleSmall.copy(fontSize = 12.sp),
                bodyMedium = base.bodyMedium.copy(fontSize = 12.sp), bodySmall = base.bodySmall.copy(fontSize = 11.sp),
                labelLarge = base.labelLarge.copy(fontSize = 12.sp)
            )
            StudioCompact {
            MaterialTheme(colorScheme = if (project2d) StudioDark else StudioNewDark, shapes = if (project2d) StudioShapes else StudioNewShapes, typography = compactType) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                        // another tab than the scene (a jump to the code, say) always gets the full bar with its tabs
                        unityTopBar()
                        statusBlock(true)
                        StudioAiBar(testOf ?: id, testOf != null, dirty, pkgSaved.hashCode(), onTest, onClose)
                        Row(Modifier.weight(1f).fillMaxWidth()) {
                            StudioRail(railGroups())
                            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                                if (!loaded) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                                else {
                                    // Split: the scene on the left and the open page on the right, like a two pane file manager
                                    val side = split && tab != 1
                                    val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                                    val total = maxWidth
                                    // the scene stays composed when another page is open, so its 3D view is not built again at every switch
                                    Box(Modifier.fillMaxHeight().fillMaxWidth(if (side) splitAt else 1f).graphicsLayer { alpha = if (tab == 1 || side) 1f else 0f }) { sceneContent() }
                                    if (tab != 1) Box(
                                        Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(if (side) 1f - splitAt else 1f)
                                            .background(MaterialTheme.colorScheme.background)
                                            // blocks touches from the scene behind without eating them: consuming them here
                                            // cancelled the taps of the page's own rows whenever the finger moved a little
                                            .pointerInput(Unit) {}
                                    ) { tabContent() }
                                    if (side) Box(
                                        Modifier.padding(start = (total * splitAt - 8.dp).coerceAtLeast(0.dp)).width(16.dp).fillMaxHeight()
                                            .draggable(
                                                androidx.compose.foundation.gestures.rememberDraggableState { d -> splitAt = (splitAt + d / widthPx).coerceIn(0.3f, 0.7f) },
                                                androidx.compose.foundation.gestures.Orientation.Horizontal
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) { Box(Modifier.width(3.dp).fillMaxHeight().background(Color(0xFF00A2FF))) }
                                }
                            }
                        }
                    }
                }
            }
            }
        } else Surface(Modifier.fillMaxSize(), color = cs.surface) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Acts {
                        Act(Icons.Rounded.Close, "Close") { requestClose() }
                        Column {
                            Text(tr(plugin.name), color = cs.onSurface, fontSize = 16.sp, maxLines = 1)
                            Text(if (!editable) tr("read only") else if (dirty) tr("not saved") else tr("saved"), fontSize = 11.sp, color = cs.onSurfaceVariant)
                        }
                        if (editable) {
                            Act(Icons.Rounded.PlayArrow, if (isPkg) "Update plugin" else "Save and Run", main = true, enabled = loaded) { saveAndRun() }
                            Act(Icons.Rounded.Undo, "Undo", enabled = history.isNotEmpty()) {
                                if (history.isNotEmpty()) { tfv = TextFieldValue(history.removeAt(history.lastIndex)); lastPush = 0L }
                            }
                            Act(Icons.Rounded.History, "Versions") { versionsOpen = true }
                            if (isPkg && loaded) Act(Icons.Rounded.Route, "Nav") { navEditing = true }
                        }
                    }
                    Acts { tabCodes.forEach { code -> Act(tabIcon(code), tabNames[code].orEmpty(), main = tab == code) { tab = code } } }
                }
                statusBlock(false)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    tabContent()
                }
            }
        }
    }

    if (askPlay) {
        KitDialog(
            onDismissRequest = { askPlay = false },
            title = { Text(tr("Save before playing?")) },
            text = { Text(tr("Play runs the saved game. Your new changes are not in it yet.")) },
            confirmButton = {
                KitSoftBtn(onClick = {
                    askPlay = false
                    val game = plugin.display != null
                    if (StudioRuntime.session) ScriptHost.studioStop()
                    saveAndRun(then = {
                        if (!game) { StudioRuntime.session = true; StudioRuntime.playing = true }
                        else scope.launch {
                            // the saved game needs a moment to be loaded again
                            kotlinx.coroutines.delay(900)
                            if (!StudioRuntime.session) ScriptHost.studioPlay()
                        }
                    })
                }) { Text(tr("Save & Play")) }
            },
            dismissButton = {
                Row {
                    KitSoftBtn(onClick = { askPlay = false }) { Text(tr("Cancel")) }
                    KitSoftBtn(onClick = {
                        askPlay = false
                        if (!StudioRuntime.session) ScriptHost.studioPlay() else StudioRuntime.playing = true
                    }) { Text(tr("Play old version")) }
                }
            }
        )
    }
    if (confirmClose) {
        KitDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text(tr("Save your changes?")) },
            text = { Text(tr("If you discard them, they are gone.")) },
            confirmButton = { KitSoftBtn(onClick = { confirmClose = false; saveAndRun(closeAfter = true) }) { Text(tr("Save & close")) } },
            dismissButton = {
                Row {
                    KitSoftBtn(onClick = { confirmClose = false }) { Text(tr("Keep editing")) }
                    KitSoftBtn(onClick = { confirmClose = false; onClose() }) { Text(tr("Discard"), color = cs.error) }
                }
            }
        )
    }
    // beta 66: Save & Run found a mistake in the code
    syntaxPopup?.let { prob ->
        val lineTxt = remember(prob, tfv.text) { SyntaxCheck.lineText(tfv.text, prob.line) }
        KitDialog(
            onDismissRequest = { syntaxPopup = null },
            icon = { Icon(Icons.Rounded.ErrorOutline, null, tint = cs.error) },
            title = { Text(tr("The code has a syntax error")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(prob.toString(), style = MaterialTheme.typography.bodyMedium)
                    if (lineTxt.isNotEmpty()) {
                        Text(
                            lineTxt, fontFamily = FontFamily.Monospace, fontSize = 12.sp, maxLines = 2,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(cs.surfaceContainerHighest).padding(8.dp)
                        )
                    }
                    if (prob.opened > 0) Text(tr("The block that starts on line {0} is not closed.", prob.opened), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    Text(tr("Nothing was saved or run. Fix it, or use Save anyway if you know the check is wrong."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            },
            confirmButton = {
                KitSoftBtn(onClick = { syntaxPopup = null; if (prob.line > 0) jumpToLine(prob.line) else tab = 0 }) { Text(if (prob.line > 0) tr("Go to line") else tr("Close")) }
            },
            dismissButton = {
                KitSoftBtn(onClick = { syntaxPopup = null; saveAndRun(force = true) }) { Text(tr("Save anyway")) }
            }
        )
    }

    if (versionsOpen) {
        val list = remember(versionsOpen, saved) { snaps.list(id) }
        val fmt = remember { java.text.SimpleDateFormat("d MMM HH:mm:ss", java.util.Locale.getDefault()) }
        KitDialog(
            onDismissRequest = { versionsOpen = false },
            title = { Text(tr("Saved versions")) },
            text = {
                if (list.isEmpty()) Text(tr("Each Save & Run keeps the version it replaces. Nothing is saved yet."))
                else Column(Modifier.verticalScroll(rememberScrollState())) {
                    list.forEach { s ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                versionsOpen = false
                                restore(snaps.read(s))
                            }.padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(fmt.format(java.util.Date(s.at)))
                            Text("${s.size / 1024 + 1} KB", color = cs.onSurfaceVariant)
                        }
                    }
                    Text(tr("Tap a version to restore it and run it. The current text is kept as a version too."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            },
            confirmButton = { KitSoftBtn(onClick = { versionsOpen = false }) { Text(tr("Close")) } }
        )
    }
}

/** A tip over the code of a long script. It blocks nothing. */
@Composable
private fun SplitTip(lines: Int, lua: Boolean) {
    if (lines < ScriptSize.SOFT) return
    val how = ScriptSize.loader(lua)
    val strong = lines >= ScriptSize.STRONG
    Text(
        if (strong) uiL("$lines lines. Split this script before adding more: move one system into its own file and load it with $how.", "Строк: $lines. Разделите скрипт, прежде чем добавлять ещё: вынесите одну систему в отдельный файл и подключите через $how.")
        else uiL("$lines lines. Think about moving one system into its own file ($how).", "Строк: $lines. Подумайте, не вынести ли одну систему в отдельный файл ($how)."),
        color = if (strong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

@Composable
private fun StudioCodeTab(
    tfv: TextFieldValue, onChange: (TextFieldValue) -> Unit, editable: Boolean, tooBig: Boolean, lua: Boolean,
    vScroll: androidx.compose.foundation.ScrollState, plugin: KeyboardPlugin,
    syntax: SyntaxCheck.Problem?, syntaxChecked: Boolean, onGoToLine: (Int) -> Unit,
    onShowInScene: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    if (tooBig) {
        Column(Modifier.fillMaxSize()) {
            SplitTip(remember(tfv.text) { ScriptSize.lines(tfv.text) }, lua)
            Box(Modifier.weight(1f)) { PartEditor(tfv.text, editable) { onChange(TextFieldValue(it)) } }
        }
        return
    }
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp, color = cs.onSurface)
    // beta 66: a long source is coloured only around the lines on screen; the block changes once per HIGHLIGHT_STEP lines of scrolling
    val lineHeightPx = with(LocalDensity.current) { 18.sp.toPx() }
    val block by remember(vScroll, lineHeightPx) { derivedStateOf { (vScroll.value / (lineHeightPx * HIGHLIGHT_STEP)).toInt() } }
    val long = tfv.text.length > HIGHLIGHT_FULL
    val highlight = remember(lua, cs.outline, cs.tertiary, cs.secondary, cs.primary, if (long) block else 0) {
        CodeHighlight(lua, cs.outline, cs.tertiary, cs.secondary, cs.primary, if (long) block else 0)
    }
    val lineCount = remember(tfv.text) { tfv.text.count { it == '\n' } + 1 }
    val errLine = syntax?.line ?: 0
    val openLine = syntax?.opened ?: 0
    val gutter = remember(lineCount, errLine, openLine, cs.error, cs.tertiary) {
        buildAnnotatedString {
            for (i in 1..lineCount) {
                if (i > 1) append('\n')
                val start = length
                append(i.toString())
                if (i == errLine) addStyle(SpanStyle(color = cs.error, fontWeight = FontWeight.Bold), start, length)
                else if (i == openLine) addStyle(SpanStyle(color = cs.tertiary, fontWeight = FontWeight.Bold), start, length)
            }
        }
    }
    val hScroll = rememberScrollState()
    Column(Modifier.fillMaxSize()) {
        SplitTip(lineCount, lua)
        if (!editable && plugin.files.isNotEmpty()) {
            Text(tr("Plugins installed from a .zip cannot be edited here yet: they carry pictures and data files. Edit the files on your computer and import the .zip again."), Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        // beta 66: the syntax check, as the code stands now
        if (editable && !tooBig) {
            if (syntax != null) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp).clip(RoundedCornerShape(3.dp))
                        .background(cs.errorContainer).clickable { if (syntax.line > 0) onGoToLine(syntax.line) }.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(18.dp), tint = cs.onErrorContainer)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(syntax.toString(), style = MaterialTheme.typography.bodySmall, color = cs.onErrorContainer, maxLines = 3)
                        if (syntax.opened > 0) Text(tr("The block that starts on line {0} is not closed.", syntax.opened), style = MaterialTheme.typography.labelSmall, color = cs.onErrorContainer)
                    }
                    if (syntax.line > 0) TextButton(onClick = { onGoToLine(syntax.line) }) { Text(tr("Go to line")) }
                }
            } else if (syntaxChecked) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CheckCircle, null, Modifier.size(14.dp), tint = cs.primary)
                    Spacer(Modifier.width(6.dp))
                    Text(tr("No syntax errors"), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                }
            }
        }
        // the line under the cursor names a 3D object of the running scene: offer to show it
        val cur = tfv.selection.start.coerceIn(0, tfv.text.length)
        val lineText = remember(tfv.text, cur) {
            val ls = tfv.text.lastIndexOf('\n', cur - 1) + 1
            val le = tfv.text.indexOf('\n', cur).let { if (it < 0) tfv.text.length else it }
            tfv.text.substring(ls, le)
        }
        val sceneIds = remember(lineText) { if (lineText.length > 400) emptyList() else studioSceneIds(plugin.id).filter { lineText.contains("\"$it\"") || lineText.contains("'$it'") } }
        if (sceneIds.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                sceneIds.forEach { sid ->
                    AssistChip(onClick = { onShowInScene(sid) }, label = { Text(tr("Show «{0}» in the scene", sid)) }, leadingIcon = { Icon(Icons.Rounded.ViewInAr, null, Modifier.size(16.dp)) })
                }
            }
        }
        if (editable) {
            // keys a phone keyboard hides behind other layers
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Tab" to "  ", "{" to "{", "}" to "}", "(" to "(", ")" to ")", "[" to "[", "]" to "]", ";" to ";", "=" to "=", "\"" to "\"", "'" to "'", ":" to ":", "." to ".", "," to ",", "<" to "<", ">" to ">", "/" to "/", "\\" to "\\", "_" to "_", "+" to "+", "-" to "-", "*" to "*", "!" to "!", "&" to "&", "|" to "|", "#" to "#", "\$" to "\$").forEach { (label, ins) ->
                    FilledTonalButton(
                        onClick = {
                            val s = tfv.selection
                            val t = tfv.text.replaceRange(s.min, s.max, ins)
                            onChange(TextFieldValue(t, TextRange(s.min + ins.length)))
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(34.dp).widthIn(min = 36.dp)
                    ) { Text(label, fontFamily = FontFamily.Monospace) }
                }
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth().verticalScroll(vScroll).padding(top = 4.dp)) {
            Text(gutter, style = mono.copy(color = cs.outline, textAlign = TextAlign.End), modifier = Modifier.padding(start = 6.dp, end = 8.dp).widthIn(min = 28.dp))
            Box(Modifier.weight(1f).horizontalScroll(hScroll)) {
                BasicTextField(
                    value = tfv,
                    onValueChange = onChange,
                    readOnly = !editable,
                    textStyle = mono,
                    cursorBrush = SolidColor(cs.primary),
                    visualTransformation = highlight,
                    modifier = Modifier.padding(end = 24.dp).defaultMinSize(minWidth = 300.dp, minHeight = 300.dp)
                )
            }
        }
    }
}

@Composable
private fun StudioLogTab(plugin: KeyboardPlugin, source: String, onJump: (Int) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val id = plugin.id
    val lines = ScriptHost.logs[id].orEmpty()
    var minLevel by remember { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    val stamp = remember { java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US) }
    val diag = remember(id, lines.size, refresh) { ScriptHost.diagnostics(id) }
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    val palette = listOf(cs.outline, cs.onSurfaceVariant, cs.tertiary, cs.error)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                copyText(context, "plugin report", buildPluginReport(context, plugin, source))
                Toast.makeText(context, tr("Report copied: paste it where you ask for help"), Toast.LENGTH_SHORT).show()
            }) { Icon(Icons.Rounded.BugReport, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Copy report")) }
            OutlinedButton(onClick = { refresh++ }) { Text(tr("Refresh")) }
            OutlinedButton(onClick = { ScriptHost.clearLog(id) }) { Text(tr("Clear")) }
        }
        if (diag != null) {
            Text(diag, style = mono, color = cs.onSurfaceVariant, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(cs.surfaceContainerHighest).padding(10.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((lv, name) in listOf(0 to "All", 2 to "Warnings", 3 to "Errors")) {
                FilterChip(selected = minLevel == lv, onClick = { minLevel = lv }, label = { Text(tr(name)) })
            }
        }
        val shown = lines.filter { it.level >= minLevel }.takeLast(200)
        if (shown.isEmpty()) {
            Text(tr("Empty"), style = mono, color = cs.onSurfaceVariant)
        } else {
            shown.forEach { l ->
                val n = errorLine(l.text)
                Text(
                    stamp.format(java.util.Date(l.at)) + "  " + l.text,
                    style = mono, color = palette[l.level.coerceIn(0, 3)],
                    modifier = Modifier.fillMaxWidth().then(if (n != null) Modifier.clickable { onJump(n) } else Modifier)
                )
            }
            Text(tr("Lines with a number can be tapped: the editor jumps to that line."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun StudioPatchTab(editable: Boolean, current: String, onApplied: (String, Boolean) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var patch by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = cs.onSurface)
    fun run(andRun: Boolean) {
        runCatching { PluginPatch.apply(current, patch) }
            .onSuccess { r ->
                failed = false
                message = tr("Applied {0} change(s)", r.blocks)
                onApplied(r.text, andRun)
            }
            .onFailure { failed = true; message = it.message ?: it.toString() }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            tr("Paste a patch to change a few lines without importing the whole plugin again. All changes are applied together, or none if one of them does not match."),
            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
        )
        Text(
            "@@ find\nvar speed = 4;\n@@ replace\nvar speed = 6;\n@@ end",
            style = mono.copy(color = cs.onSurfaceVariant), modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(cs.surfaceContainerHighest).padding(10.dp)
        )
        Box(Modifier.fillMaxWidth().heightIn(min = 160.dp).clip(RoundedCornerShape(3.dp)).background(cs.surfaceContainerHigh).padding(10.dp)) {
            BasicTextField(value = patch, onValueChange = { patch = it; message = null }, textStyle = mono, cursorBrush = SolidColor(cs.primary), modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp))
            if (patch.isEmpty()) Text(tr("Patch text"), style = mono, color = cs.outline)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { patch = clipboardText(context); message = null }) {
                Icon(Icons.Rounded.ContentPaste, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Paste"))
            }
            OutlinedButton(onClick = { run(false) }, enabled = editable && patch.isNotBlank()) { Text(tr("Apply")) }
            Button(onClick = { run(true) }, enabled = editable && patch.isNotBlank()) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(tr("Apply & Run"))
            }
        }
        message?.let { Text(it, color = if (failed) cs.error else cs.primary, style = MaterialTheme.typography.bodyMedium) }
        if (!editable) Text(tr("This plugin cannot be edited here."), color = cs.onSurfaceVariant)
    }
}

@Composable
private fun StudioShellTab(plugin: KeyboardPlugin, source: String, onUndo: () -> String, onVersions: () -> Int) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val shell = remember { PluginShell(context.filesDir) }
    val out = remember { mutableStateListOf(
        ConsoleLine("Basic shell (/system/bin/sh). Type help. It runs with the keyboard's own permissions and only from this screen: plugins cannot use it.", 3)
    ) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var prompt by remember { mutableStateOf(shell.prompt()) }
    val listScroll = rememberScrollState()
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp)
    fun add(t: String, kind: Int = 0) {
        if (t.isEmpty()) return
        out += ConsoleLine(t, kind)
        while (out.size > 300) out.removeAt(0)
    }
    LaunchedEffect(out.size) { listScroll.animateScrollTo(listScroll.maxValue) }

    fun runCommand(raw: String) {
        val cmd = raw.trim()
        if (cmd.isEmpty()) return
        add(prompt + " " + cmd, 1)
        val parts = cmd.split(Regex("\\s+"), limit = 2)
        val arg = parts.getOrElse(1) { "" }
        when (parts[0]) {
            "help" -> add(
                "help            this list\n" +
                    "reload          load all plugins again\n" +
                    "log [n]         last n log lines of this plugin (default 20)\n" +
                    "errors          errors of this plugin and plugins that did not load\n" +
                    "report          copy the report for this plugin\n" +
                    "undo            restore the previous saved version and run it\n" +
                    "versions        how many saved versions exist\n" +
                    "plugins         ids of all installed plugins\n" +
                    "version         app version\n" +
                    "clear           clear this screen\n" +
                    "cd, pwd, ls, cat, grep …  any other command goes to the shell\n" +
                    "the keyboard's private files are in ~ (plugins are in ~/plugins)", 3
            )
            "clear" -> out.clear()
            "reload" -> { PluginRepository.reload(context); add("plugins reloaded", 3) }
            "log" -> {
                val n = arg.toIntOrNull()?.coerceIn(1, 200) ?: 20
                val lines = ScriptHost.exportLog(plugin.id).lines().filter { it.isNotBlank() }.takeLast(n)
                add(if (lines.isEmpty()) "(log is empty)" else lines.joinToString("\n"))
            }
            "errors" -> {
                val errs = ScriptHost.exportLog(plugin.id).lines().filter { it.contains("[E]") }.takeLast(20) + PluginRepository.errors
                add(if (errs.isEmpty()) "no errors" else errs.joinToString("\n"), if (errs.isEmpty()) 0 else 2)
            }
            "report" -> { copyText(context, "plugin report", buildPluginReport(context, plugin, source)); add("report copied", 3) }
            "undo" -> add(onUndo(), 3)
            "versions" -> add("${onVersions()} saved version(s)", 3)
            "plugins" -> add(PluginRepository.plugins.joinToString("\n") { it.id + (if (it.builtIn) "  (built-in)" else "") + (if (PluginRepository.isEnabled(it.id)) "" else "  (off)") })
            "version" -> add("Expressive Keyboard Pro " + BuildConfig.VERSION_NAME + "  ·  Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")")
            "cd" -> { shell.cd(arg)?.let { add(it, 2) }; prompt = shell.prompt() }
            else -> {
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) { shell.run(cmd) }
                    add(r.text, if (r.exitCode == 0) 0 else 2)
                    if (r.timedOut) add("stopped: the command took longer than 10 seconds", 2)
                    else if (r.exitCode != null && r.exitCode != 0 && r.text.isEmpty()) add("exit code ${r.exitCode}", 2)
                    busy = false
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("help", "reload", "log", "errors", "undo", "ls", "pwd").forEach { c ->
                AssistChip(onClick = { runCommand(c) }, label = { Text(c, fontFamily = FontFamily.Monospace) })
            }
        }
        SelectionContainer(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(cs.surfaceContainerHighest)) {
            Column(Modifier.fillMaxSize().verticalScroll(listScroll).padding(10.dp)) {
                out.forEach { l ->
                    Text(
                        l.text, style = mono,
                        color = when (l.kind) { 1 -> cs.primary; 2 -> cs.error; 3 -> cs.tertiary; else -> cs.onSurface }
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(prompt, style = mono, color = cs.primary)
            Box(Modifier.weight(1f).clip(RoundedCornerShape(3.dp)).background(cs.surfaceContainerHigh).padding(horizontal = 10.dp, vertical = 10.dp)) {
                BasicTextField(
                    value = input, onValueChange = { input = it.replace("\n", "") },
                    textStyle = mono.copy(color = cs.onSurface), cursorBrush = SolidColor(cs.primary), singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send, autoCorrectEnabled = false),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { val c = input; input = ""; runCommand(c) }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            IconButton(onClick = { val c = input; input = ""; runCommand(c) }, enabled = !busy) { Icon(Icons.AutoMirrored.Rounded.Send, tr("Run")) }
        }
    }
}
