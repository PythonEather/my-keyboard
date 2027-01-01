package com.expressive.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 12.3.0 beta 25: new Studio pages, written from scratch. Optional: the old pages stay one switch away.
private val Back = Color(0xFF2E2E2E)
private val Card = Color(0xFF353535)
private val Accent = Color(0xFF0074BD)
private val Ink = Color(0xFFF2F5FA)
private val Dim = Color(0xFFBDBDBD)
private val Bad = Color(0xFFFF7A7A)
private val Mono = TextStyle(color = Ink, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp)

@Composable
internal fun Act(icon: ImageVector, label: String, main: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    if (label == "Close") { GlassPill("Back", enabled = enabled, onClick = onClick); return }
    val tint = if (enabled) Color.White else Color(0xFF6B7280)
    val green = main && (label == "Save" || label.startsWith("Save ") || label == "Play")
    val fill = if (green) GlassGreen else if (main) GlassBlue else null
    val box = Modifier.clip(RoundedCornerShape(3.dp))
    if (LocalInDock.current) Column(
        box.widthIn(min = 52.dp).height(40.dp).background(fill ?: Color.Transparent).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = tint)
        Text(label, color = tint, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    } else Row(
        box.height(36.dp).background(fill ?: GlassDark).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = tint)
        Text(label, color = tint, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

/** The dock: one dark rounded bar that scrolls sideways. */
@Composable
internal fun Acts(content: @Composable RowScope.() -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier.clip(RoundedCornerShape(3.dp)).background(GlassDark).horizontalScroll(rememberScrollState()).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            val dock = this
            CompositionLocalProvider(LocalInDock provides true) { dock.content() }
        }
    }
}

@Composable
internal fun Box1(value: String, hint: String, modifier: Modifier = Modifier, single: Boolean = true, onChange: (String) -> Unit) {
    Box(modifier.clip(RoundedCornerShape(3.dp)).background(Card).padding(horizontal = 10.dp, vertical = 8.dp)) {
        if (value.isEmpty()) Text(hint, color = Dim, fontSize = 13.sp)
        BasicTextField(value, onChange, Modifier.fillMaxWidth(), singleLine = single, textStyle = Mono, cursorBrush = SolidColor(Accent))
    }
}

@Composable
private fun NextPage(title: String, help: String, tools: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(Back).padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(help, Modifier.weight(1f), color = Dim, fontSize = 11.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            tools()
        }
        content()
    }
}

// beta 27: every tool page opens with all its tools
internal fun newPagesOn(@Suppress("UNUSED_PARAMETER") c: Context) = false

internal val NextBack = Color(0xFF2E2E2E)
internal val NextCard = Color(0xFF353535)

private fun clip(c: Context) = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
private fun put(c: Context, t: String) = clip(c).setPrimaryClip(ClipData.newPlainText("studio", t))

@Composable
internal fun NextCodePage(tfv: TextFieldValue, editable: Boolean, error: SyntaxCheck.Problem?, onChange: (TextFieldValue) -> Unit, onGoToLine: (Int) -> Unit, scroll: ScrollState) {
    var find by remember { mutableStateOf("") }
    val numbers = remember(tfv.text) { (1..tfv.text.count { it == '\n' } + 1).joinToString("\n") }
    fun insert(s: String) {
        val sel = tfv.selection
        onChange(TextFieldValue(tfv.text.replaceRange(sel.min, sel.max, s), TextRange(sel.min + s.length)))
    }
    NextPage("Code", "", tools = {
        Box1(find, "Find a word", Modifier.width(220.dp)) { find = it }
        Act(Icons.Rounded.Search, "Next", enabled = find.isNotEmpty()) {
            var at = tfv.text.indexOf(find, tfv.selection.max, ignoreCase = true)
            if (at < 0) at = tfv.text.indexOf(find, ignoreCase = true)
            if (at >= 0) {
                onChange(tfv.copy(selection = TextRange(at, at + find.length)))
                onGoToLine(tfv.text.substring(0, at).count { it == '\n' } + 1)
            }
        }
    }) {
        if (error != null) Act(Icons.Rounded.ErrorOutline, "Error on line ${error.line}. Tap to go there.") { if (error.line > 0) onGoToLine(error.line) }
        Row(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(Card).verticalScroll(scroll).padding(8.dp)) {
            Text(numbers, style = Mono.copy(color = Dim), modifier = Modifier.padding(end = 10.dp))
            Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                BasicTextField(tfv, onChange, Modifier.defaultMinSize(minWidth = 300.dp, minHeight = 300.dp), readOnly = !editable, textStyle = Mono, cursorBrush = SolidColor(Accent))
            }
        }
        if (editable) Acts {
            Act(Icons.Rounded.KeyboardTab, "Tab") { insert("  ") }
            listOf("{", "}", "(", ")", "=", "\"", "'", "[", "]", ".", ",", ":").forEach { k ->
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(3.dp)).background(Card).clickable { insert(k) }, contentAlignment = Alignment.Center) { Text(k, style = Mono) }
            }
        }
    }
}

@Composable
internal fun NextFilesPage(pkg: String, editable: Boolean, onChange: (String) -> Unit, onOpenMain: () -> Unit, onOpenScene: (String) -> Unit, onZip: () -> Unit, onExport: () -> Unit, onMore: () -> Unit, onView: (String) -> Unit) {
    var open by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    var find by remember { mutableStateOf("") }
    val all = remember(pkg) { runCatching { PluginPackage.list(pkg) }.getOrDefault(emptyList()) }
    val path = open
    if (path != null) {
        NextPage(path.substringAfterLast('/'), path) {
            note?.let { Text(it, color = Dim, fontSize = 13.sp) }
            Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Box1(text, "Empty file", Modifier.fillMaxWidth(), single = false) { text = it } }
            Acts {
                Act(Icons.Rounded.ArrowBack, "Back") { open = null; note = null }
                var sure by remember { mutableStateOf(false) }
                Act(Icons.Rounded.Delete, if (sure) "Tap again" else "Delete file", enabled = editable) {
                    if (!sure) sure = true else runCatching { PluginPackage.remove(pkg, path) }.onSuccess { onChange(it); open = null }.onFailure { note = it.message }
                }
                Act(Icons.Rounded.Save, "Keep changes", main = true, enabled = editable) {
                    runCatching { PluginPackage.write(pkg, path, text) }
                        .onSuccess { onChange(it); note = "Changes kept. Save the project to store them." }
                        .onFailure { note = it.message }
                }
            }
        }
        return
    }
    NextPage("Files", "Tap a file to open it. Use All file tools for pictures, maps and imports.") {
        var fresh by remember { mutableStateOf("") }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box1(find, "Search files", Modifier.weight(1f)) { find = it }
            if (editable) {
                Box1(fresh, "New file, e.g. scripts/car.lua", Modifier.weight(1.4f)) { fresh = it }
                Act(Icons.Rounded.Add, "Add", enabled = fresh.isNotBlank()) {
                    runCatching { PluginPackage.add(pkg, fresh.trim(), "") }.onSuccess { onChange(it); fresh = ""; note = "File added." }.onFailure { note = it.message }
                }
            }
        }
        note?.let { Text(it, color = Dim, fontSize = 13.sp) }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(all.filter { it.path.contains(find, ignoreCase = true) }) { e ->
                val ext = e.path.substringAfterLast('.').lowercase()
                val icon = when (ext) {
                    "png", "jpg", "jpeg", "webp" -> Icons.Rounded.Image
                    "wav", "ogg", "mp3" -> Icons.Rounded.MusicNote
                    "glb", "gltf", "obj" -> Icons.Rounded.ViewInAr
                    "lua", "js" -> Icons.Rounded.Code
                    else -> Icons.Rounded.Description
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(Card).clickable {
                        val t = runCatching { PluginPackage.read(pkg, e.path) }.getOrNull()
                        when {
                            StudioFileKind.of(e.path).let { it == StudioFileKind.MODEL || it == StudioFileKind.PICTURE } -> onView(e.path)
                            e.path.startsWith("scenes/") && ext == "json" -> onOpenScene(e.path)
                            ext == "lua" || ext == "js" -> if (e.path.startsWith("main.")) onOpenMain() else if (t != null) { text = t; open = e.path }
                            t != null -> { text = t; open = e.path }
                            else -> note = "This file cannot be opened as text."
                        }
                    }.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(icon, null, tint = Accent)
                    Column(Modifier.weight(1f)) {
                        Text(e.path, color = Ink, fontSize = 14.sp)
                        Text("${e.bytes / 1024 + 1} KB", color = Dim, fontSize = 11.sp)
                    }
                }
            }
        }
        Acts {
            Act(Icons.Rounded.Archive, "Build zip", main = true, onClick = onZip)
            Act(Icons.Rounded.Archive, "Export APK", onClick = onExport)
            Act(Icons.Rounded.Apps, "All file tools", onClick = onMore)
        }
    }
}

@Composable
internal fun NextLogPage(plugin: KeyboardPlugin, source: String, onJump: (Int) -> Unit) {
    val context = LocalContext.current
    var errorsOnly by remember { mutableStateOf(false) }
    val lines = ScriptHost.logs[plugin.id].orEmpty().filter { !errorsOnly || it.level >= 3 }.takeLast(200)
    NextPage("Log", "What your game says. Tap a line with a number to see the code.") {
        if (lines.isEmpty()) Text("Nothing here yet.", color = Dim)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(lines) { l ->
                val n = errorLine(l.text)
                Text(
                    l.text, style = Mono.copy(color = if (l.level >= 3) Bad else Ink),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(Card).clickable(enabled = n != null) { onJump(n!!) }.padding(10.dp)
                )
            }
        }
        Acts {
            Act(Icons.Rounded.FilterList, if (errorsOnly) "Show all" else "Errors only") { errorsOnly = !errorsOnly }
            Act(Icons.Rounded.ContentCopy, "Copy report", main = true) { put(context, buildPluginReport(context, plugin, source)) }
            Act(Icons.Rounded.DeleteSweep, "Clear") { ScriptHost.clearLog(plugin.id) }
        }
    }
}

@Composable
internal fun NextPatchPage(editable: Boolean, current: String, onApplied: (String, Boolean) -> Unit) {
    val context = LocalContext.current
    var patch by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    fun run(andRun: Boolean) {
        runCatching { PluginPatch.apply(current, patch) }
            .onSuccess { note = "Applied ${it.blocks} change(s)."; onApplied(it.text, andRun) }
            .onFailure { note = it.message }
    }
    NextPage("Patch", "Step 1: paste the change from your AI. Step 2: apply it.") {
        note?.let { Text(it, color = Ink, fontSize = 13.sp) }
        Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Box1(patch, "The patch text shows here", Modifier.fillMaxWidth(), single = false) { patch = it } }
        Acts {
            Act(Icons.Rounded.ContentPaste, "Paste", main = patch.isEmpty()) { patch = clip(context).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString() ?: ""; note = null }
            Act(Icons.Rounded.Check, "Apply", enabled = editable && patch.isNotBlank()) { run(false) }
            Act(Icons.Rounded.PlayArrow, "Apply and run", main = patch.isNotEmpty(), enabled = editable && patch.isNotBlank()) { run(true) }
        }
    }
}

@Composable
internal fun NextShellPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shell = remember { PluginShell(context.filesDir) }
    var input by remember { mutableStateOf("") }
    var out by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun run(cmd: String) {
        if (cmd.isBlank() || busy) return
        input = ""
        if (cmd.startsWith("cd")) { out += "\n> $cmd\n" + (shell.cd(cmd.removePrefix("cd").trim()) ?: ""); return }
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { shell.run(cmd) }
            out = (out + "\n> $cmd\n" + r.text).takeLast(20000)
            busy = false
        }
    }
    NextPage("Shell", "For experts. You do not need this to make a game.") {
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(Card).verticalScroll(rememberScrollState()).padding(10.dp)) { Text(out, style = Mono) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box1(input, "Type a command", Modifier.weight(1f)) { input = it }
            Act(Icons.Rounded.Send, "Run", main = true, enabled = !busy) { run(input) }
        }
        Acts {
            Act(Icons.Rounded.List, "List files") { run("ls") }
            Act(Icons.Rounded.Folder, "Where am I") { run("pwd") }
            Act(Icons.Rounded.DeleteSweep, "Clear") { out = "" }
        }
    }
}

@Composable
internal fun NextSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onDone: () -> Unit = {}, onChange: (Float) -> Unit) {
    Column {
        Text(label, color = Ink, fontSize = 13.sp)
        Slider(value.coerceIn(range.start, range.endInclusive), onChange, valueRange = range, onValueChangeFinished = onDone)
    }
}

