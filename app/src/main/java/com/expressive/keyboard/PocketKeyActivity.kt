package com.expressive.keyboard

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ============================================================================
// 12.2.0 beta 2: PocketKey, the editor for QuickJS mods. It replaces Plugin Studio on 25 December 2026.
// It is not a game engine: it writes small mods (themes and effects, key sounds, tiny games) and tries them on the real keyboard.
//   Home      templates, your mods with on/off, + New mod
//   Editor    Code tab (script, console, symbol row) and Preview tab (the real keyboard with the mod running)
// PocketLight (the 3D engine and its landscape Studio) is a separate thing and stays.
// ============================================================================

class PocketKeyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        KeyboardPrefs.ensureInit(this)
        PluginRepository.ensureLoaded(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = AndroidColor.TRANSPARENT
            window.navigationBarColor = AndroidColor.TRANSPARENT
        }
        setContent {
            val settings by KeyboardPrefs.observe()
            ExpressiveTheme(settings, appUi = true) {
                val cs = MaterialTheme.colorScheme
                val light = cs.background.luminance() > 0.5f
                SideEffect {
                    val c = WindowCompat.getInsetsController(window, window.decorView)
                    c.isAppearanceLightStatusBars = light
                    c.isAppearanceLightNavigationBars = light
                }
                Surface(Modifier.fillMaxSize(), color = cs.background) {
                    PocketKeyApp(intent.getStringExtra(EXTRA_MOD))
                }
            }
        }
    }

    companion object {
        const val EXTRA_MOD = "pocketkey_mod"
    }
}

/** The card on the Plugins page that opens PocketKey. */
@Composable
internal fun PocketKeyEntryCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = { context.startActivity(Intent(context, PocketKeyActivity::class.java)) },
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp, bottomEnd = 12.dp, bottomStart = 32.dp),
        color = cs.primaryContainer,
        contentColor = cs.onPrimaryContainer
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Rounded.Code, null, Modifier.size(32.dp))
            Column(Modifier.weight(1f)) {
                Text("PocketKey", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    uiL(
                        "Write QuickJS mods and try them on your real keyboard",
                        "Пишите моды QuickJS и пробуйте их на настоящей клавиатуре"
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Icon(Icons.Rounded.ChevronRight, null)
        }
    }
}

@Composable
private fun PocketKeyApp(initialId: String?) {
    var editing by rememberSaveable { mutableStateOf(initialId) }
    BackHandler(enabled = editing != null) { editing = null }
    AnimatedContent(targetState = editing, label = "pocketkey") { id ->
        if (id == null) PocketKeyHome(onOpen = { editing = it }) else PocketKeyEditor(id, onClose = { editing = null })
    }
}

// ---------------------------------------------------------------------------------------------------------------------------------
// Home
// ---------------------------------------------------------------------------------------------------------------------------------

@Composable
private fun PkCard(
    color: Color, onColor: Color, shape: RoundedCornerShape, onClick: () -> Unit, modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "pkPress")
    Surface(
        onClick = onClick,
        modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale },
        shape = shape,
        color = color,
        contentColor = onColor,
        interactionSource = source
    ) { content() }
}

@Composable
private fun PkTemplateCard(kind: PocketKeyStore.Kind, modifier: Modifier, color: Color, onColor: Color, shape: RoundedCornerShape, onClick: () -> Unit) {
    PkCard(color, onColor, shape, onClick, modifier) {
        Column(Modifier.fillMaxWidth().heightIn(min = 124.dp).padding(horizontal = 22.dp, vertical = 20.dp), verticalArrangement = Arrangement.Bottom) {
            Text(uiL(kind.title, kind.titleRu), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(uiL(kind.blurb, kind.blurbRu), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun PocketKeyHome(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val mods = PocketKeyStore.mods()
    var pending by remember { mutableStateOf<PocketKeyStore.Kind?>(null) }
    var pendingRecipe by remember { mutableStateOf<PkRecipes.Recipe?>(null) }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
                .padding(horizontal = 20.dp).padding(bottom = 128.dp)
        ) {
            Spacer(Modifier.height(32.dp))
            Text("PocketKey", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, color = cs.onBackground)
            Text(
                uiL("Make mods for your keyboard", "Делайте моды для своей клавиатуры"),
                style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant
            )
            Spacer(Modifier.height(28.dp))
            Text(uiL("Start from a template", "Начать с шаблона"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = cs.onBackground)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PkTemplateCard(
                    PocketKeyStore.Kind.THEME, Modifier.weight(1f), cs.primaryContainer, cs.onPrimaryContainer,
                    RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp, bottomEnd = 14.dp, bottomStart = 44.dp)
                ) { pending = PocketKeyStore.Kind.THEME }
                PkTemplateCard(
                    PocketKeyStore.Kind.SOUNDS, Modifier.weight(1f), cs.secondaryContainer, cs.onSecondaryContainer,
                    RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp, bottomEnd = 44.dp, bottomStart = 14.dp)
                ) { pending = PocketKeyStore.Kind.SOUNDS }
            }
            Spacer(Modifier.height(12.dp))
            PkTemplateCard(
                PocketKeyStore.Kind.GAME, Modifier.fillMaxWidth(), cs.tertiaryContainer, cs.onTertiaryContainer,
                RoundedCornerShape(44.dp)
            ) { pending = PocketKeyStore.Kind.GAME }
            Spacer(Modifier.height(28.dp))
            Text(uiL("Recipes", "Рецепты"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = cs.onBackground)
            Spacer(Modifier.height(12.dp))
            PkRecipeRow { pendingRecipe = it }
            Spacer(Modifier.height(28.dp))
            Text(uiL("Your mods", "Ваши моды"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = cs.onBackground)
            Spacer(Modifier.height(12.dp))
            if (mods.isEmpty()) {
                Text(
                    uiL("Nothing here yet. Pick a template or press + New mod.", "Пока пусто. Выберите шаблон или нажмите + Новый мод."),
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
                )
            }
            mods.forEach { p ->
                val on = PluginRepository.isEnabled(p.id) && p.id !in PluginRepository.disabled
                val kind = p.description.lineSequence().firstOrNull().orEmpty().take(40).ifBlank { uiL("Mod", "Мод") }
                PkCard(cs.surfaceContainerHigh, cs.onSurface, RoundedCornerShape(30.dp), { onOpen(p.id) }, Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 24.dp, end = 16.dp, top = 16.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                kind + " · " + (if (on) uiL("on", "вкл") else uiL("off", "выкл")) +
                                    (if (p.files.isNotEmpty()) " · " + uiL("package", "пакет") else ""),
                                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(checked = on, onCheckedChange = { PluginRepository.setEnabled(context, p.id, it) })
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
        FloatingActionButton(
            onClick = { pending = PocketKeyStore.Kind.BLANK },
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp),
            shape = RoundedCornerShape(30.dp),
            containerColor = cs.primary,
            contentColor = cs.onPrimary
        ) {
            Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Add, null)
                Text(uiL("New mod", "Новый мод"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }

    pending?.let { kind ->
        var name by remember(kind) { mutableStateOf(kind.defaultName) }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(uiL("New mod", "Новый мод")) },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text(uiL("Name", "Название")) })
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    PocketKeyStore.create(context, kind, name)
                        .onSuccess { pending = null; onOpen(it.id) }
                        .onFailure { Toast.makeText(context, it.message ?: "", Toast.LENGTH_LONG).show() }
                }) { Text(uiL("Create", "Создать")) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(uiL("Cancel", "Отмена")) } }
        )
    }

    pendingRecipe?.let { recipe ->
        var rname by remember(recipe) { mutableStateOf(recipe.title) }
        AlertDialog(
            onDismissRequest = { pendingRecipe = null },
            title = { Text(uiL("New mod from a recipe", "Новый мод из рецепта")) },
            text = {
                OutlinedTextField(value = rname, onValueChange = { rname = it }, singleLine = true, label = { Text(uiL("Name", "Название")) })
            },
            confirmButton = {
                TextButton(enabled = rname.isNotBlank(), onClick = {
                    PocketKeyStore.createFromRecipe(context, recipe, rname)
                        .onSuccess { pendingRecipe = null; onOpen(it.id) }
                        .onFailure { Toast.makeText(context, it.message ?: "", Toast.LENGTH_LONG).show() }
                }) { Text(uiL("Create", "Создать")) }
            },
            dismissButton = { TextButton(onClick = { pendingRecipe = null }) { Text(uiL("Cancel", "Отмена")) } }
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------------------------
// Editor
// ---------------------------------------------------------------------------------------------------------------------------------

@Composable
private fun PocketKeyEditor(id: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val doc = remember(id) { PluginRepository.plugins.firstOrNull { it.id == id }?.let { PocketKeyStore.load(context, it) } }
    if (doc == null) {
        LaunchedEffect(id) {
            Toast.makeText(context, uiL("This mod cannot be opened here", "Этот мод нельзя открыть здесь"), Toast.LENGTH_LONG).show()
            onClose()
        }
    } else {
        PocketKeyEditorBody(id, doc, onClose)
    }
}

@Composable
private fun PocketKeyEditorBody(id: String, doc: PocketKeyStore.Doc, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    var installed by remember(id) { mutableStateOf(doc.body) }
    var tfv by remember(id) { mutableStateOf(TextFieldValue(PocketKeyStore.readDraft(context, id) ?: doc.body)) }
    var name by remember(id) { mutableStateOf(doc.json.optString("name", id)) }
    var tab by remember(id) { mutableIntStateOf(0) }
    var runError by remember(id) { mutableStateOf<String?>(null) }
    var problem by remember(id) { mutableStateOf<SyntaxCheck.Problem?>(null) }
    var info by remember(id) { mutableStateOf(false) }
    var consoleOpen by remember(id) { mutableStateOf(false) }
    var permTick by remember(id) { mutableIntStateOf(0) }
    var reloadTick by remember(id) { mutableIntStateOf(0) }
    var tweakStart by remember(id) { mutableIntStateOf(-1) }
    var tweakTick by remember(id) { mutableIntStateOf(0) }
    var autoRun by remember(id) { mutableStateOf(PocketKeyStore.autoRun(context)) }
    var findOpen by remember(id) { mutableStateOf(false) }
    var findText by remember(id) { mutableStateOf("") }
    var replText by remember(id) { mutableStateOf("") }
    var focusTick by remember(id) { mutableIntStateOf(0) }
    var snapsOpen by remember(id) { mutableStateOf(false) }
    var speedOpen by remember(id) { mutableStateOf(false) }
    var needed by remember(id) { mutableStateOf(emptySet<String>()) }
    val dirty = tfv.text != installed

    // 12.2.0 beta 19: an AI over MCP never overwrites what is being typed here, and when nothing is being typed it shows the new script
    LaunchedEffect(id, dirty) {
        PocketKeyStore.editing = id
        PocketKeyStore.editingDirty = dirty
    }
    DisposableEffect(id) {
        onDispose {
            if (PocketKeyStore.editing == id) {
                PocketKeyStore.editing = null
                PocketKeyStore.editingDirty = false
            }
        }
    }
    val externalTick = PocketKeyStore.externalTick
    LaunchedEffect(externalTick) {
        if (externalTick > 0 && PocketKeyStore.externalId == id) {
            val fresh = PocketKeyStore.externalBody
            if (fresh != installed && tfv.text == installed) {
                installed = fresh
                tfv = TextFieldValue(fresh)
                reloadTick++
            }
        }
    }

    // the draft is kept while typing; Run is what puts it into the mod
    LaunchedEffect(tfv.text) {
        delay(600L)
        withContext(Dispatchers.IO) {
            if (tfv.text != installed) PocketKeyStore.writeDraft(context, id, tfv.text) else PocketKeyStore.clearDraft(context, id)
        }
    }
    // the syntax check runs while typing (the same QuickJS that runs the mod, compiling only)
    LaunchedEffect(tfv.text) {
        if (tfv.text.length > SyntaxCheck.LIVE_LIMIT) { problem = null; return@LaunchedEffect }
        delay(900L)
        val text = tfv.text
        problem = withContext(Dispatchers.Default) { runCatching { SyntaxCheck.check(text, lua = false) }.getOrNull() }
    }
    LaunchedEffect(tab) {
        if (tab != 0) { keyboard?.hide(); focus.clearFocus() }
    }
    // 12.2.0 beta 18: the permission scan ran at every key press on the main thread; now it runs after a pause, in the background
    LaunchedEffect(tfv.text) {
        delay(500L)
        val t = tfv.text
        needed = withContext(Dispatchers.Default) { PocketKeyStore.neededPermissions(t) }
    }
    val missing = remember(needed, permTick) { needed - PocketKeyStore.permissionsOf(doc.json) }

    fun runMod() {
        val text = tfv.text
        keyboard?.hide()
        focus.clearFocus()
        scope.launch {
            val p = withContext(Dispatchers.Default) { runCatching { SyntaxCheck.check(text, lua = false) }.getOrNull() }
            problem = p
            if (p != null) {
                runError = null
                tab = 0
                consoleOpen = true
                if (p.line > 0) tfv = TextFieldValue(text, TextRange(PocketKeyStore.offsetOfLine(text, p.line)))
                return@launch
            }
            ScriptHost.clearLog(id)
            withContext(Dispatchers.IO) { PocketKeyStore.addSnapshot(context, id, text) }
            PocketKeyStore.saveFast(context, doc.json, text)
                .onSuccess {
                    installed = text
                    PocketKeyStore.clearDraft(context, id)
                    runError = null
                    reloadTick++
                    tab = 2
                }
                .onFailure {
                    runError = it.message ?: "error"
                    tab = 0
                    consoleOpen = true
                }
        }
    }

    // the Tweak tab puts the mod in again a third of a second after the finger stops: no tab switch, no keyboard change
    suspend fun installQuiet(openConsole: Boolean = true) {
        val text = tfv.text
        if (text == installed) return
        val p = withContext(Dispatchers.Default) { runCatching { SyntaxCheck.check(text, lua = false) }.getOrNull() }
        problem = p
        if (p != null) { if (openConsole) consoleOpen = true; return }
        ScriptHost.clearLog(id)
        PocketKeyStore.saveFast(context, doc.json, text)
            .onSuccess {
                installed = text
                PocketKeyStore.clearDraft(context, id)
                runError = null
                reloadTick++
            }
            .onFailure {
                runError = it.message ?: "error"
                if (openConsole) consoleOpen = true
            }
    }
    // auto run: the mod is put in again 1.2 s after the typing stops, when the code has no syntax error
    LaunchedEffect(tfv.text, autoRun, tab) {
        if (autoRun && tab == 0 && tfv.text != installed) {
            delay(1200L)
            installQuiet(openConsole = false)
        }
    }
    LaunchedEffect(tweakTick) {
        if (tweakTick > 0) {
            delay(330L)
            installQuiet()
        }
    }

    fun setText(t: String) {
        val sel = tfv.selection
        tfv = TextFieldValue(t, TextRange(sel.start.coerceAtMost(t.length), sel.end.coerceAtMost(t.length)))
        tweakTick++
    }

    fun tweakBump(start: Int, steps: Int, mult: Double) {
        val src = tfv.text
        val lit = PkLiterals.scan(src).firstOrNull { it.start == start } ?: return
        val n = PkLiterals.bump(src, lit, steps, mult) ?: return
        tweakStart = start
        setText(PkLiterals.replace(src, lit, n))
    }

    fun tweakColor(start: Int, color: String) {
        val src = tfv.text
        val lit = PkLiterals.scan(src).firstOrNull { it.start == start && it.isColor } ?: return
        tweakStart = start
        setText(PkLiterals.replace(src, lit, color))
    }

    fun findNext() {
        val src = tfv.text
        val i = PkFind.next(src, findText, tfv.selection.max)
        if (i >= 0) {
            tfv = TextFieldValue(src, TextRange(i, i + findText.length))
            focusTick++
        }
    }

    fun replaceOne() {
        val src = tfv.text
        val sel = tfv.selection
        if (!sel.collapsed && src.substring(sel.min, sel.max).equals(findText, ignoreCase = true)) {
            tfv = TextFieldValue(PkFind.replaceAt(src, sel.min, sel.max - sel.min, replText), TextRange(sel.min + replText.length))
        }
        findNext()
    }

    fun replaceEvery() {
        if (findText.isEmpty()) return
        scope.launch(Dispatchers.IO) { PocketKeyStore.addSnapshot(context, id, tfv.text) }
        tfv = TextFieldValue(PkFind.replaceAll(tfv.text, findText, replText), TextRange(0))
    }

    LaunchedEffect(focusTick) {
        if (focusTick > 0) {
            delay(60L)
            keyboard?.hide()
        }
    }

    fun insertAtCaret(s: String) {
        val sel = tfv.selection
        val t = tfv.text.replaceRange(sel.min, sel.max, s).toString()
        tfv = TextFieldValue(t, TextRange(sel.min + s.length))
    }

    fun onEdit(new: TextFieldValue) {
        val old = tfv
        val c = new.selection.start
        // Enter keeps the indentation of the line above, one level deeper after an opening brace
        if (new.selection.collapsed && new.text.length == old.text.length + 1 && c > 0 && new.text[c - 1] == '\n') {
            val prevStart = new.text.lastIndexOf('\n', c - 2) + 1
            val prev = new.text.substring(prevStart, c - 1)
            val indent = prev.takeWhile { it == ' ' } + if (prev.trimEnd().endsWith("{")) "  " else ""
            if (indent.isNotEmpty()) {
                tfv = TextFieldValue(new.text.substring(0, c) + indent + new.text.substring(c), TextRange(c + indent.length))
                return
            }
        }
        tfv = new
    }

    val console: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (missing.isNotEmpty()) {
                Surface(shape = RoundedCornerShape(22.dp), color = cs.secondaryContainer, contentColor = cs.onSecondaryContainer) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            uiL("Needs permission: ", "Нужно разрешение: ") + missing.joinToString(", "),
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            PocketKeyStore.setPermissions(doc.json, PocketKeyStore.permissionsOf(doc.json) + missing)
                            permTick++
                            runMod()
                        }) { Text(uiL("Add and run", "Добавить и запустить")) }
                    }
                }
            }
            PkConsole(id, problem, runError, consoleOpen) { consoleOpen = !consoleOpen }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FilledTonalIconButton(onClick = onClose, modifier = Modifier.size(52.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null) }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "main.js · " + if (dirty) uiL("draft saved", "черновик сохранён") else uiL("saved", "сохранено"),
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
                )
            }
            IconButton(onClick = { info = true }) { Icon(Icons.Rounded.Tune, null) }
            PkCard(cs.primary, cs.onPrimary, RoundedCornerShape(26.dp), { runMod() }) {
                Row(Modifier.padding(horizontal = 22.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Text(uiL("Run", "Запуск"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
        PkTabs(tab) { tab = it }
        Spacer(Modifier.height(12.dp))
        if (tab == 0) {
            Column(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PkChip(uiL("Find", "Найти"), on = findOpen) { findOpen = !findOpen }
                    PkChip(uiL("Versions", "Версии")) { snapsOpen = true }
                    PkChip(uiL("Share", "Поделиться")) { PkShare.share(context, name, PocketKeyStore.permissionsOf(doc.json) + needed, tfv.text) }
                    PkChip(uiL("Speed", "Скорость")) { speedOpen = true }
                    PkChip(uiL("Auto run", "Автозапуск"), on = autoRun) {
                        autoRun = !autoRun
                        PocketKeyStore.setAutoRun(context, autoRun)
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (findOpen) {
                    PkFindBar(
                        find = findText, onFind = { findText = it },
                        repl = replText, onRepl = { replText = it },
                        count = remember(tfv.text, findText) { PkFind.count(tfv.text, findText) },
                        onNext = { findNext() }, onReplace = { replaceOne() }, onAll = { replaceEvery() },
                        onClose = { findOpen = false }
                    )
                    Spacer(Modifier.height(8.dp))
                }
                PkCodeEditor(tfv, { onEdit(it) }, Modifier.weight(1f).fillMaxWidth(), focusTick, errorLine = problem?.line ?: 0)
                Spacer(Modifier.height(12.dp))
                console()
                Spacer(Modifier.height(8.dp))
                // 12.2.0 beta 20: autocomplete for kb calls and event names, from the text before the caret
                val hit = remember(tfv.text, tfv.selection) { if (tfv.selection.collapsed) PkAutocomplete.suggest(tfv.text, tfv.selection.start) else null }
                if (hit != null) {
                    PkSuggestRow(hit) { item ->
                        val (t, c) = PkAutocomplete.apply(tfv.text, hit, item)
                        tfv = TextFieldValue(t, TextRange(c))
                    }
                    Spacer(Modifier.height(8.dp))
                }
                PkSymbolRow { insertAtCaret(it) }
                Spacer(Modifier.height(8.dp))
            }
        } else {
            // 12.2.0 beta 18: Tweak and Preview share one preview, so switching between them does not build the keyboard again
            Column(Modifier.weight(1f).fillMaxWidth()) {
                if (tab == 1) {
                    val caretLine = remember(tfv.text, tfv.selection.start) { tfv.text.take(tfv.selection.start).count { it == '\n' } + 1 }
                    PktPane(
                        source = tfv.text, caretLine = caretLine, selectedStart = tweakStart,
                        onSelect = { tweakStart = it },
                        onBump = { start, steps, mult -> tweakBump(start, steps, mult) },
                        onColor = { start, color -> tweakColor(start, color) },
                        modifier = Modifier.weight(0.42f).fillMaxWidth()
                    )
                }
                PocketKeyLivePreview(
                    Modifier.weight(if (tab == 1) 0.58f else 1f).fillMaxWidth(),
                    reloadTick = reloadTick, compact = tab == 1, middle = console
                )
            }
        }
    }

    if (snapsOpen) {
        var snaps by remember { mutableStateOf<List<PocketKeyStore.Snap>>(emptyList()) }
        LaunchedEffect(snapsOpen) { snaps = withContext(Dispatchers.IO) { PocketKeyStore.snapshots(context, id) } }
        PkSnapshotsDialog(
            snaps = snaps,
            onSaveNow = {
                scope.launch {
                    withContext(Dispatchers.IO) { PocketKeyStore.addSnapshot(context, id, tfv.text) }
                    snaps = withContext(Dispatchers.IO) { PocketKeyStore.snapshots(context, id) }
                }
            },
            onRestore = { snap ->
                scope.launch {
                    val old = withContext(Dispatchers.IO) {
                        PocketKeyStore.addSnapshot(context, id, tfv.text)
                        PocketKeyStore.readSnapshot(snap)
                    }
                    if (old != null) tfv = TextFieldValue(old, TextRange(0))
                    snapsOpen = false
                }
            },
            onDismiss = { snapsOpen = false }
        )
    }

    if (speedOpen) PkSpeedDialog(id) { speedOpen = false }

    if (info) {
        PkInfoDialog(
            doc = doc, name = name,
            onDismiss = { info = false },
            onApply = { newName ->
                name = newName
                permTick++
                PocketKeyStore.save(context, doc.json, installed)
                info = false
            },
            onDelete = {
                info = false
                PocketKeyStore.delete(context, id)
                onClose()
            }
        )
    }
}

@Composable
private fun PkTabs(selected: Int, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(cs.surfaceContainerHigh).padding(4.dp)) {
        listOf(uiL("Code", "Код"), uiL("Tweak", "Настройка"), uiL("Preview", "Просмотр")).forEachIndexed { i, label ->
            val on = i == selected
            val bg by animateColorAsState(if (on) cs.primary else Color.Transparent, label = "pkTab")
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(50)).background(bg).clickable { onSelect(i) }.padding(vertical = 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = if (on) cs.onPrimary else cs.onSurfaceVariant, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PkConsole(id: String, problem: SyntaxCheck.Problem?, runError: String?, open: Boolean, onToggle: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val logs = ScriptHost.logs[id].orEmpty()
    val stopped = ScriptHost.stoppedMods[id]
    val lastError = logs.lastOrNull { it.level >= 3 }
    val lastLog = logs.lastOrNull()
    val (bad, text) = when {
        runError != null -> true to runError
        problem != null -> true to problem.toString()
        stopped != null -> true to (uiL("Stopped: ", "Остановлен: ") + stopped)
        lastError != null -> true to lastError.text
        lastLog != null -> false to lastLog.text
        else -> false to uiL("no errors", "ошибок нет")
    }
    val container = if (bad) cs.errorContainer else cs.tertiaryContainer
    val onContainer = if (bad) cs.onErrorContainer else cs.onTertiaryContainer
    Surface(onClick = onToggle, shape = RoundedCornerShape(26.dp), color = container, contentColor = onContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 16.dp)) {
            Text(
                uiL("Console", "Консоль") + " · " + (if (open) text else text.lineSequence().firstOrNull().orEmpty()),
                style = MaterialTheme.typography.bodyLarge, maxLines = if (open) 8 else 1, overflow = TextOverflow.Ellipsis
            )
            if (open && logs.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                logs.takeLast(12).forEach {
                    Text(it.text, fontFamily = FontFamily.Monospace, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun PkSymbolRow(onInsert: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val keys = listOf("{", "}", "(", ")", ";", "\"", "=", "[", "]", "'", ".", ",", ":", "!", "+", "-", "*", "/", "<", ">", "|", "&", "  ")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        keys.forEach { k ->
            PkCard(cs.secondaryContainer, cs.onSecondaryContainer, RoundedCornerShape(20.dp), { onInsert(k) }) {
                Box(Modifier.size(width = 52.dp, height = 48.dp), contentAlignment = Alignment.Center) {
                    Text(if (k.isBlank()) "⇥" else k, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

/** The colours of the code area: dark in both app themes, like an editor. */
private object PkCode {
    val bg = Color(0xFF2B2320)
    val text = Color(0xFFF3E7DF)
    val gutter = Color(0xFF8E7F75)
    val cursor = Color(0xFFFFB68A)
    private val comment = SpanStyle(color = Color(0xFF9A8B80), fontStyle = FontStyle.Italic)
    private val string = SpanStyle(color = Color(0xFFA8D5A2))
    private val number = SpanStyle(color = Color(0xFFF2B27C))
    private val keyword = SpanStyle(color = Color(0xFFE8A0BF))
    private val api = SpanStyle(color = Color(0xFFFFB68A), fontWeight = FontWeight.Bold)

    private val TOKEN = Regex(
        """(//[^\n]*|/\*.*?\*/)|("(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'|`(?:\\.|[^`\\])*`)|\b(\d+(?:\.\d+)?)\b|\b(var|let|const|function|return|if|else|for|while|do|switch|case|break|continue|new|typeof|in|of|true|false|null|undefined|this)\b|\b(kb)\b""",
        RegexOption.DOT_MATCHES_ALL
    )

    fun paint(src: String): AnnotatedString {
        if (src.length > 80_000) return AnnotatedString(src)
        return buildAnnotatedString {
            append(src)
            for (m in TOKEN.findAll(src)) {
                val style = when {
                    m.groups[1] != null -> comment
                    m.groups[2] != null -> string
                    m.groups[3] != null -> number
                    m.groups[4] != null -> keyword
                    else -> api
                }
                addStyle(style, m.range.first, m.range.last + 1)
            }
        }
    }
}

/**
 * 12.2.0 beta 18: the colours come from [painted], a highlight made in the background a moment after the typing stops. While the text is
 * newer than that, the old colours are moved over the change (PkShift), so a key press never waits for the regex run.
 */
private class PkJsHighlight(private val painted: AnnotatedString) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val now = text.text
        if (painted.text == now) return TransformedText(painted, OffsetMapping.Identity)
        if (painted.text.isEmpty() || now.length > 80_000) return TransformedText(AnnotatedString(now), OffsetMapping.Identity)
        val edit = PkShift.of(painted.text, now)
        val moved = buildAnnotatedString {
            append(now)
            for (sp in painted.spanStyles) {
                val r = PkShift.map(edit, sp.start, sp.end) ?: continue
                addStyle(sp.item, r.first, r.second)
            }
        }
        return TransformedText(moved, OffsetMapping.Identity)
    }
}

@Composable
private fun PkCodeEditor(value: TextFieldValue, onChange: (TextFieldValue) -> Unit, modifier: Modifier, focusTick: Int = 0, errorLine: Int = 0) {
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()
    val lines = remember(value.text) { value.text.count { it == '\n' } + 1 }
    // 12.2.0 beta 20: the line with the syntax error is red on the line numbers
    val gutter = remember(lines, errorLine) {
        buildAnnotatedString {
            for (n in 1..lines) {
                if (n > 1) append('\n')
                if (n == errorLine) {
                    withStyle(SpanStyle(color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold, background = Color(0x33FF6B6B))) { append(n.toString()) }
                } else {
                    append(n.toString())
                }
            }
        }
    }
    val mono = remember { TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 21.sp, color = PkCode.text) }
    var painted by remember { mutableStateOf(AnnotatedString("")) }
    LaunchedEffect(value.text) {
        if (painted.text == value.text) return@LaunchedEffect
        // the first colouring comes at once, later ones after a short pause in the typing
        if (painted.text.isNotEmpty()) delay(90L)
        val t = value.text
        painted = withContext(Dispatchers.Default) { PkCode.paint(t) }
    }
    val highlight = remember(painted) { PkJsHighlight(painted) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(focusTick) { if (focusTick > 0) runCatching { focusRequester.requestFocus() } }
    val gutterWidth = (lines.toString().length * 9 + 30).dp
    Box(
        modifier.clip(RoundedCornerShape(36.dp)).background(PkCode.bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { focusRequester.requestFocus() }
    ) {
        Row(Modifier.fillMaxSize().verticalScroll(vScroll).padding(vertical = 18.dp)) {
            Text(
                gutter,
                style = mono.copy(color = PkCode.gutter, textAlign = TextAlign.End),
                modifier = Modifier.width(gutterWidth).padding(end = 12.dp)
            )
            Box(Modifier.weight(1f).horizontalScroll(hScroll)) {
                BasicTextField(
                    value = value,
                    onValueChange = onChange,
                    textStyle = mono,
                    cursorBrush = SolidColor(PkCode.cursor),
                    visualTransformation = highlight,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                    modifier = Modifier.widthIn(min = 320.dp).defaultMinSize(minHeight = 320.dp).padding(end = 24.dp).focusRequester(focusRequester)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PkInfoDialog(doc: PocketKeyStore.Doc, name: String, onDismiss: () -> Unit, onApply: (String) -> Unit, onDelete: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var n by remember { mutableStateOf(name) }
    var icon by remember { mutableStateOf(doc.json.optString("icon", "")) }
    var perms by remember { mutableStateOf(PocketKeyStore.permissionsOf(doc.json)) }
    var confirmDelete by remember { mutableStateOf(false) }
    val all = listOf(
        "read_text" to uiL("Read text", "Читать текст"),
        "sensors" to uiL("Motion sensors", "Датчики"),
        "network" to uiL("Internet", "Интернет"),
        "clipboard" to uiL("Clipboard", "Буфер обмена"),
        "microphone" to uiL("Microphone level", "Микрофон"),
        "app_info" to uiL("Which app", "Какое приложение"),
        "launch" to uiL("Open links and apps", "Открывать ссылки и приложения")
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiL("Mod info", "О моде")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = n, onValueChange = { n = it }, singleLine = true, label = { Text(uiL("Name", "Название")) })
                OutlinedTextField(value = icon, onValueChange = { icon = it.take(8) }, singleLine = true, label = { Text(uiL("Icon (emoji)", "Значок (эмодзи)")) })
                Text(uiL("Permissions", "Разрешения"), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    all.forEach { (key, label) ->
                        FilterChip(
                            selected = key in perms,
                            onClick = { perms = if (key in perms) perms - key else perms + key },
                            label = { Text(label) }
                        )
                    }
                }
                TextButton(onClick = { confirmDelete = true }, colors = ButtonDefaults.textButtonColors(contentColor = cs.error)) {
                    Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(uiL("Delete this mod", "Удалить мод"))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                doc.json.put("name", n.trim().ifEmpty { name })
                if (icon.isNotBlank()) doc.json.put("icon", icon.trim())
                PocketKeyStore.setPermissions(doc.json, perms)
                onApply(n.trim().ifEmpty { name })
            }) { Text(uiL("Apply", "Применить")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiL("Cancel", "Отмена")) } }
    )
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(uiL("Delete this mod?", "Удалить мод?")) },
            text = { Text(uiL("The mod and its unsaved draft are removed from the keyboard.", "Мод и его черновик будут удалены из клавиатуры.")) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(uiL("Delete", "Удалить")) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(uiL("Cancel", "Отмена")) } }
        )
    }
}
