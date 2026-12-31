package com.expressive.keyboard

import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * 12.2.0 beta 12, PocketLight Shaders: the shader editor, code version.
 *
 * The docked Studio shows the real scene on the left and this panel on the right (the Shader button of the top bar). The panel edits one
 * shader file of the project (a .frag or .glsl, see ShaderHook):
 *
 *  - 0.3 s after the last key the typed text is given to the scene (GlTextureFiles.registerBytes, as a painted terrain is), and the scene
 *    draws again: an object whose material names this file changes while you type. The renderer keeps the last version that compiled when
 *    the new one does not.
 *  - 1.5 s after the last key the text is written into the project (not installed: Save & Run or Update plugin installs it), and when the
 *    panel closes or another file is picked.
 *  - Problems show with their line: the text check (ShaderHook.check) at once, and what the phone's compiler said (ShaderStatus, written by
 *    the renderer) when the scene has drawn the typed text. The line numbers in the gutter are red for an error and orange for a warning.
 *
 * The scene shows a shader only when an object names the file (`"material": { "shader": "shaders/pulse.frag" }`).
 *
 * 12.2.0 beta 13: a shader can also be made by a node graph (ShaderGraph.kt). Its graph is the file `shaders/<name>.graph.json` beside the
 * `shaders/<name>.frag` it makes. For such a file the panel has two views, Graph and Code. Every change of the graph writes the shader text
 * again, and from there the text goes to the scene and into the project as it does for typed text, so the code view is the generated text
 * (read only: the graph is the author). The graph file goes into the project together with the shader text.
 */
@Composable
internal fun ShaderEditorPanel(
    pkg: String,
    pluginId: String,
    projectFiles: List<String>,
    editable: Boolean,
    onPkg: (String) -> Unit,
    onClose: () -> Unit,
    // 12.2.0 beta 15: the material list on the left. [requestPath] (with a new [requestRev] each time) asks the panel to open a shader file;
    // [onFile] says which shader file is open; the Materials button of the title bar shows only when [onToggleMaterials] is given.
    requestPath: String? = null,
    requestRev: Int = 0,
    onFile: (String?) -> Unit = {},
    materialsShown: Boolean = false,
    onToggleMaterials: (() -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val pkgNow by rememberUpdatedState(pkg)
    val onPkgNow by rememberUpdatedState(onPkg)
    val shaderFiles = remember(projectFiles) { projectFiles.filter { ShaderHook.cleanPath(it) != null } }
    var path by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(shaderFiles) { if (path == null || path !in shaderFiles) path = shaderFiles.firstOrNull() }
    val file = path

    // the text being edited, the text last written into the project, and the text last given to the scene (null: not yet)
    val inProject = remember(file) { file?.let { f -> runCatching { PluginPackage.read(pkgNow, f) }.getOrNull() } }
    var tfv by remember(file) { mutableStateOf(TextFieldValue(file?.let { StudioShaders.text(pluginId, it) } ?: inProject.orEmpty())) }
    var saved by remember(file) { mutableStateOf(inProject) }
    var fed by remember(file) { mutableStateOf<String?>(null) }
    var writeError by remember(file) { mutableStateOf<String?>(null) }

    // 12.2.0 beta 13: a shader made by a graph has its graph in a file beside it
    val graphPath = remember(file) { file?.let { ShaderGraph.graphPathOf(it) } }
    val graphInProject = remember(file) { graphPath?.let { gp -> runCatching { PluginPackage.read(pkgNow, gp) }.getOrNull() } }
    val graphLoaded = remember(file) { graphInProject?.let { t -> try { ShaderGraph.parse(t) } catch (e: IllegalArgumentException) { null } } }
    val graphError = remember(file) { graphInProject?.let { t -> try { ShaderGraph.parse(t); null } catch (e: IllegalArgumentException) { e.message ?: "unreadable" } } }
    var graph by remember(file) { mutableStateOf(graphLoaded) }
    var savedGraph by remember(file) { mutableStateOf(graphInProject) }
    var view by remember(file) { mutableStateOf(0) } // 0 the graph, 1 the code
    val graphJson = remember(graph) { graph?.let { ShaderGraph.toJson(it) } }
    val graphDirty = graphJson != null && graphJson != savedGraph

    /** The project with what is typed and drawn so far put into it. Nothing is marked as saved here. */
    fun withPending(base: String): String {
        var p = base
        val f = file
        if (f != null && saved != null) {
            if (tfv.text != saved) p = PluginPackage.write(p, f, tfv.text)
            val gp = graphPath
            val gj = graphJson
            if (gp != null && gj != null && gj != savedGraph) p = ShaderGraph.putText(p, gp, gj)
        }
        return p
    }

    /** Writes the text (and the graph) into the project. Returns false (and says why) when the project refuses it. */
    fun flush(): Boolean = try {
        onPkgNow(withPending(pkgNow))
        saved = tfv.text
        graphJson?.let { savedGraph = it }
        writeError = null
        true
    } catch (e: Exception) {
        writeError = e.message ?: e.javaClass.simpleName
        false
    }

    /** A change of the graph: the shader text is made again from it. */
    fun setGraph(g: ShaderGraph.Graph) {
        graph = g
        val f = file ?: return
        val code = try { ShaderGraph.generate(g, ShaderGraph.graphPathOf(f) ?: f) } catch (e: IllegalArgumentException) { writeError = e.message; return }
        if (code != tfv.text) tfv = TextFieldValue(code)
    }

    /** A new shader made by a graph: shaders/graphN.frag and shaders/graphN.graph.json, with the starter graph. Nothing that exists is changed. */
    fun newGraph() {
        if (!editable) return
        try {
            val frag = ShaderGraph.freshName(projectFiles)
            val gp = ShaderGraph.graphPathOf(frag) ?: throw IllegalStateException("no graph file name for $frag")
            val g0 = ShaderGraph.starter()
            var p = withPending(pkgNow)
            p = PluginPackage.add(p, frag, ShaderGraph.generate(g0, gp))
            p = PluginPackage.add(p, gp, ShaderGraph.toJson(g0))
            onPkgNow(p)
            path = frag
            writeError = null
            ScriptHost.log(pluginId, "shader graph: made $frag with its graph $gp")
        } catch (e: Exception) {
            writeError = e.message ?: e.javaClass.simpleName
        }
    }

    // typing: the scene gets the text after a pause, the project after a longer one
    LaunchedEffect(file, tfv.text, graphJson) {
        val f = file ?: return@LaunchedEffect
        val t = tfv.text
        if (fed != t) {
            if (fed != null) delay(300)
            StudioShaders.put(pluginId, f, t)
            GlTextureFiles.registerBytes(pluginId, f, t.toByteArray(Charsets.UTF_8))
            GlSupport.liveVersion++
            fed = t
        }
        if (editable && saved != null && (t != saved || graphDirty)) {
            delay(1200)
            flush()
        }
    }

    // leaving the panel: what is typed goes into the project
    val fileNow by rememberUpdatedState(file)
    val textNow by rememberUpdatedState(tfv.text)
    val graphPathNow by rememberUpdatedState(graphPath)
    val graphJsonNow by rememberUpdatedState(graphJson)
    val savedGraphNow by rememberUpdatedState(savedGraph)
    DisposableEffect(Unit) {
        onDispose {
            val f = fileNow
            if (f != null && editable && saved != null) {
                val gp = graphPathNow
                val gj = graphJsonNow
                val textDirty = textNow != saved
                val graphChanged = gp != null && gj != null && gj != savedGraphNow
                if (textDirty || graphChanged) {
                    runCatching {
                        var p = if (textDirty) PluginPackage.write(pkgNow, f, textNow) else pkgNow
                        if (gp != null && gj != null && graphChanged) p = ShaderGraph.putText(p, gp, gj)
                        onPkgNow(p)
                    }
                }
            }
        }
    }

    // what the phone's compiler said (written by the renderer when the scene drew the text)
    var status by remember(file) { mutableStateOf<ShaderStatus.Result?>(null) }
    LaunchedEffect(file) {
        while (true) {
            status = file?.let { ShaderStatus.get(pluginId, it) }
            delay(250)
        }
    }

    val text = tfv.text
    val check = remember(text) { if (text.isBlank()) null else ShaderHook.check(text) }
    val fedStamp = remember(fed) { fed?.let { StudioShaders.stampOf(it) } }
    val waiting = fed != text
    val compiled = status?.takeIf { fedStamp != null && it.stamp == fedStamp && !waiting }
    val textProblems: List<ShaderHook.Problem> = check?.let { c -> c.errors.map { ShaderHook.Problem(null, it) } + c.warnings.map { ShaderHook.Problem(null, it, true) } }.orEmpty()
    val shownProblems: List<ShaderHook.Problem> =
        if (check != null && !check.ok) textProblems else (compiled?.problems.orEmpty().ifEmpty { textProblems.filter { it.warning } }.let { phone ->
            // the phone's own lines first, then the warnings of the text check that it did not repeat
            phone + textProblems.filter { w -> w.warning && phone.none { it.text == w.text } }
        })

    // 12.2.0 beta 15: tell the material list which file is open, and open the file it asks for (the text typed so far goes into the project first)
    val onFileNow by rememberUpdatedState(onFile)
    LaunchedEffect(file) { onFileNow(file) }
    LaunchedEffect(requestPath, requestRev) {
        val r = requestPath
        if (r != null && r in shaderFiles && r != path) {
            if (file != null && editable && saved != null && (tfv.text != saved || graphDirty)) flush()
            path = r
        }
    }

    val lineHeight = 17.sp
    val lineHeightPx = with(LocalDensity.current) { lineHeight.toPx() }
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = lineHeight, color = cs.onSurface)
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()

    fun goTo(line: Int) {
        val t = tfv.text
        var off = 0
        var n = 1
        while (n < line) {
            val i = t.indexOf('\n', off)
            if (i < 0) { off = t.length; break }
            off = i + 1
            n++
        }
        tfv = tfv.copy(selection = TextRange(off.coerceIn(0, t.length)))
        scope.launch { vScroll.animateScrollTo(((line - 1) * lineHeightPx - 2 * lineHeightPx).toInt().coerceAtLeast(0)) }
    }

    if (newPagesOn(androidx.compose.ui.platform.LocalContext.current)) {
        Column(Modifier.fillMaxSize().background(NextBack).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Acts {
                Act(Icons.Rounded.Close, "Close") { onClose() }
                if (editable) Act(Icons.Rounded.Add, "New shader", main = file == null) { newGraph() }
                Act(Icons.Rounded.Save, "Save", enabled = editable && file != null && saved != null) { flush() }
                if (onToggleMaterials != null) Act(Icons.Rounded.Palette, "Materials", main = materialsShown) { onToggleMaterials() }
            }
            Acts { for (f in shaderFiles) Act(Icons.Rounded.AutoAwesome, f.substringAfterLast('/'), main = f == file) {
                if (f != file) { if (file != null && editable && saved != null && (tfv.text != saved || graphDirty)) flush(); path = f }
            } }
            if (file == null) Text("A shader changes how an object looks. Tap New shader to start.", color = Color.White, fontSize = 15.sp)
            else {
                val bad = check != null && !check.ok || compiled != null && !compiled.ok
                Text(
                    if (bad) "There is an error. The scene keeps the last good shader." else if (waiting) "Typing..." else if (compiled?.ok == true) "Working on this phone." else "Put this shader on an object to see it.",
                    color = if (bad) Color(0xFFFF7A7A) else Color.White, fontSize = 13.sp
                )
                writeError?.let { Text(it, color = Color(0xFFFF7A7A), fontSize = 12.sp) }
                for (p in shownProblems.take(3)) Text((if (p.line != null) "Line ${p.line}: " else "") + p.text, color = Color(0xFF9AA6B8), fontSize = 12.sp,
                    modifier = Modifier.clickable { p.line?.let { if (graph != null) view = 1; goTo(it) } })
                val g = graph
                if (g != null) Acts {
                    Act(Icons.Rounded.AccountTree, "Blocks", main = view == 0) { view = 0 }
                    Act(Icons.Rounded.Code, "Code", main = view == 1) { view = 1 }
                }
                if (g != null && view == 0) ShaderGraphPane(graph = g, editable = editable, onGraph = { setGraph(it) }, modifier = Modifier.weight(1f))
                else Box(Modifier.weight(1f).fillMaxWidth().background(NextCard, RoundedCornerShape(12.dp)).verticalScroll(vScroll).padding(10.dp)) {
                    BasicTextField(tfv, { if (editable && g == null) tfv = it }, Modifier.fillMaxWidth(), readOnly = !editable || g != null, textStyle = mono.copy(color = Color.White), cursorBrush = SolidColor(KitAccent))
                }
            }
        }
        return
    }

    Column(Modifier.fillMaxSize().background(cs.surface)) {
        // ---- the title bar: the files of the project that are shaders, and the buttons
        Row(
            Modifier.fillMaxWidth().background(cs.surfaceContainerHigh).padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(uiL("Shader", "Шейдер"), Modifier.padding(horizontal = 6.dp), fontSize = 13.sp, color = cs.onSurface, maxLines = 1)
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                shaderFiles.forEach { f ->
                    StudioDockTab(f, f == file) {
                        if (f != file) {
                            // the text typed so far goes into the project before the other file is opened
                            if (file != null && editable && saved != null && (tfv.text != saved || graphDirty)) flush()
                            path = f
                        }
                    }
                }
            }
            if (onToggleMaterials != null) Box(
                Modifier.height(26.dp).clip(RoundedCornerShape(4.dp)).background(if (materialsShown) cs.primaryContainer else cs.surfaceVariant)
                    .clickable { onToggleMaterials() }.padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center
            ) { Text(uiL("Materials", "Материалы"), fontSize = 11.sp, color = if (materialsShown) cs.onPrimaryContainer else cs.onSurface, maxLines = 1) }
            IconButton(onClick = { if (file != null) flush() }, enabled = editable && file != null && saved != null && (text != saved || graphDirty), modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Save, uiL("Save into the project", "Сохранить в проект"), Modifier.size(18.dp))
            }
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) { Icon(Icons.Rounded.Close, uiL("Close the shader editor", "Закрыть редактор шейдеров"), Modifier.size(18.dp)) }
        }

        // ---- 12.2.0 beta 13: Graph and Code (for a shader a graph makes), and a new graph
        Row(
            Modifier.fillMaxWidth().background(cs.surfaceContainerHigh).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (graph != null) {
                StudioDockTab(uiL("Graph", "Граф"), view == 0) { view = 0 }
                StudioDockTab(uiL("Code", "Код"), view == 1) { view = 1 }
            }
            Spacer(Modifier.weight(1f))
            if (editable) Box(
                Modifier.height(26.dp).clip(RoundedCornerShape(4.dp)).background(cs.surfaceVariant).clickable { newGraph() }.padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) { Text(uiL("+ New graph", "+ Новый граф"), fontSize = 12.sp, color = cs.onSurface, maxLines = 1) }
        }

        if (file == null) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    uiL(
                        "This project has no shader file yet. Make one in the Files tab, for example shaders/pulse.frag, with the function:",
                        "В проекте пока нет файла шейдера. Создайте его во вкладке Files, например shaders/pulse.frag, с функцией:"
                    ),
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
                )
                Text(ShaderHook.SIGNATURE + " { … }", style = mono, color = cs.primary)
            }
            return@Column
        }

        // ---- the state line: typing, the phone's answer, or why there is none
        val stateColor = if (check != null && !check.ok || compiled != null && !compiled.ok) cs.error else cs.primary
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            val bad = check != null && !check.ok || compiled != null && !compiled.ok
            Icon(if (bad) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle, null, Modifier.size(14.dp), tint = if (waiting) cs.outline else stateColor)
            Spacer(Modifier.width(6.dp))
            val line = when {
                !editable -> uiL("Read only: this project cannot be changed here.", "Только чтение: этот проект здесь нельзя менять.")
                check == null -> uiL("The file is empty.", "Файл пуст.")
                !check.ok -> uiL("The text has a problem. The scene keeps the last shader that worked.", "В тексте ошибка. Сцена оставляет последний рабочий шейдер.")
                waiting -> uiL("Typing…", "Набор…")
                compiled == null && status == null -> uiL("The text looks right. No object in the scene draws with this file yet: add \"material\": { \"shader\": \"$file\" } to an object of the scene file.", "Текст выглядит верно. Ни один объект сцены пока не рисуется этим файлом: добавьте \"material\": { \"shader\": \"$file\" } объекту в файле сцены.")
                compiled == null -> uiL("The phone is compiling it…", "Телефон компилирует…")
                compiled?.ok == true -> uiL("Compiled on this phone. The scene shows it.", "Скомпилировано на этом телефоне. Сцена показывает его.")
                else -> uiL("The phone did not compile it. The scene keeps the last shader that worked.", "Телефон не скомпилировал. Сцена оставляет последний рабочий шейдер.")
            }
            Text(line, style = MaterialTheme.typography.labelSmall, color = if (waiting) cs.onSurfaceVariant else stateColor, maxLines = 3, modifier = Modifier.weight(1f))
            val dirtyNow = editable && saved != null && (text != saved || graphDirty)
            Text(
                if (!editable) "" else if (dirtyNow) uiL("not in the project yet", "ещё не в проекте") else uiL("in the project", "в проекте"),
                style = MaterialTheme.typography.labelSmall, color = if (dirtyNow) cs.tertiary else cs.outline, maxLines = 1
            )
        }
        writeError?.let { Text("$it", Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.labelSmall, color = cs.error) }
        graphError?.let {
            Text(
                "" + uiL("The graph file ${graphPath ?: ""} cannot be used, so this shader is edited as code: ", "Файл графа ${graphPath ?: ""} не подходит, поэтому шейдер правится как код: ") + it,
                Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.labelSmall, color = cs.error
            )
        }
        if (shownProblems.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().heightIn(max = 84.dp).verticalScroll(rememberScrollState()).padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                shownProblems.take(12).forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(if (p.warning) cs.surfaceContainerHigh else cs.errorContainer)
                            .clickable(enabled = p.line != null) { p.line?.let { if (graph != null) view = 1; goTo(it) } }.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            (if (p.line != null) uiL("line ${p.line}: ", "строка ${p.line}: ") else "") + p.text,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = if (p.warning) cs.onSurfaceVariant else cs.onErrorContainer, maxLines = 3
                        )
                    }
                }
            }
        }

        val graphNow = graph
        val codeEditable = editable && graphNow == null
        if (graphNow != null && view == 0) {
            // ---- 12.2.0 beta 13: the graph
            ShaderGraphPane(graph = graphNow, editable = editable, onGraph = { setGraph(it) }, modifier = Modifier.weight(1f))
            return@Column
        }
        if (graphNow != null) {
            Text(
                uiL("This text is made by the graph $graphPath. Change the graph. To write the code yourself, delete that file in the Files tab.", "Этот текст делает граф $graphPath. Меняйте граф. Чтобы писать код самому, удалите этот файл во вкладке Files."),
                Modifier.padding(horizontal = 10.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant
            )
        }

        // ---- the keys a phone keyboard hides
        if (codeEditable) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                listOf("Tab" to "  ", "{" to "{", "}" to "}", "(" to "(", ")" to ")", ";" to ";", "=" to "=", "." to ".", "," to ",", "+" to "+", "-" to "-", "*" to "*", "/" to "/", "vec3" to "vec3(", "vec4" to "vec4(", "float" to "float ", "time" to "time").forEach { (label, ins) ->
                    Box(
                        Modifier.height(30.dp).widthIn(min = 32.dp).clip(RoundedCornerShape(4.dp)).background(cs.surfaceVariant).clickable {
                            val s = tfv.selection
                            val t = tfv.text.replaceRange(s.min, s.max, ins)
                            tfv = TextFieldValue(t, TextRange(s.min + ins.length))
                        }.padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) { Text(label, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = cs.onSurface) }
                }
            }
        }

        // ---- the code, with its line numbers
        val lineCount = remember(text) { text.count { it == '\n' } + 1 }
        val errLines = shownProblems.filter { !it.warning }.mapNotNull { it.line }.toSet()
        val warnLines = shownProblems.filter { it.warning }.mapNotNull { it.line }.toSet()
        val gutter = remember(lineCount, errLines, warnLines, cs.error, cs.tertiary) {
            buildAnnotatedString {
                for (i in 1..lineCount) {
                    if (i > 1) append('\n')
                    val start = length
                    append(i.toString())
                    if (i in errLines) addStyle(SpanStyle(color = cs.error, fontWeight = FontWeight.Bold), start, length)
                    else if (i in warnLines) addStyle(SpanStyle(color = cs.tertiary, fontWeight = FontWeight.Bold), start, length)
                }
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth().verticalScroll(vScroll).padding(top = 4.dp)) {
            Text(gutter, style = mono.copy(color = cs.outline, textAlign = TextAlign.End), modifier = Modifier.padding(start = 6.dp, end = 8.dp).widthIn(min = 24.dp))
            Box(Modifier.weight(1f).horizontalScroll(hScroll)) {
                BasicTextField(
                    value = tfv,
                    onValueChange = { if (codeEditable) tfv = it },
                    readOnly = !codeEditable,
                    textStyle = mono,
                    cursorBrush = SolidColor(cs.primary),
                    modifier = Modifier.padding(end = 24.dp).defaultMinSize(minWidth = 240.dp, minHeight = 240.dp)
                )
            }
        }
    }
}
