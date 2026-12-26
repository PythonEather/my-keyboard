@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.expressive.keyboard

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.json.JSONObject
import kotlin.math.roundToInt

// ------------------------------------------------------------------ picking a key on the real keyboard

/** The group a tapped key belongs to ("all letters", "all function keys"…). */
internal fun broadThemeGroup(key: KeyModel): String = when (key.type) {
    KeyType.CHARACTER -> if (key.label.length == 1 && key.label[0].isDigit()) "digit" else "letter"
    KeyType.SPACE -> "space"
    KeyType.ENTER -> "enter"
    else -> "func"
}

/** The group of this one key, or null when the broad group already is this key. */
internal fun singleThemeGroup(key: KeyModel): String? = when (key.type) {
    KeyType.CHARACTER -> "key:${key.label.lowercase().take(4)}"
    KeyType.SHIFT -> "shift"
    KeyType.BACKSPACE -> "backspace"
    KeyType.MODE_SYMBOLS, KeyType.SYMBOLS_PAGE -> "mode"
    KeyType.GLOBE -> "globe"
    KeyType.STICKERS -> "emoji"
    else -> null
}

private fun themeGroupHas(group: String, key: KeyModel): Boolean =
    group == "*" || group == singleThemeGroup(key) || group == broadThemeGroup(key) ||
        (group == "letter" && key.type == KeyType.CHARACTER)

/** While the theme editor is open a tap on a real key selects it instead of typing it. */
@Composable
internal fun ThemePickable(editing: Boolean, key: KeyModel, modifier: Modifier, content: @Composable (Modifier) -> Unit) {
    if (!editing) {
        content(modifier)
        return
    }
    Box(modifier) {
        content(Modifier.fillMaxSize())
        val selected = ThemeEditor.picked != null && themeGroupHas(ThemeEditor.group, key)
        Box(
            Modifier.matchParentSize()
                .then(if (selected) Modifier.border(2.dp, Color(0xFFFF2D6F), RoundedCornerShape(12.dp)) else Modifier)
                .pointerInput(key) { detectTapGestures { ThemeEditor.pick(key) } }
        )
    }
}

// ------------------------------------------------------------------ the editor screen

private class Ready(val ru: String, val en: String, val back: String, val key: String, val text: String, val func: String, val accent: String)

private val READY = listOf(
    Ready("Роза", "Rose", "#F1DDE2", "#FFFFFF", "#2E1A20", "#DCC3CB", "#D0305A"),
    Ready("Океан", "Ocean", "#DCEBF5", "#FFFFFF", "#0E2A40", "#BBD6EA", "#1F6FB2"),
    Ready("Лес", "Forest", "#DFEDE2", "#FFFFFF", "#13301F", "#BFD9C6", "#2F7D4F"),
    Ready("Солнце", "Sun", "#FBEBD0", "#FFFFFF", "#3A2A08", "#F1D49C", "#B86E00"),
    Ready("Виноград", "Grape", "#E7E0F5", "#FFFFFF", "#231640", "#CFC2EA", "#6E4AB5"),
    Ready("Ночь", "Night", "#101014", "#2A2A31", "#F2F2F5", "#1C1C22", "#7B8FFF")
)

private val KEY_COLORS = listOf("#FFFFFF", "#F4C0D1", "#B5D4F4", "#C0DD97", "#222228")
private val LETTER_COLORS = listOf("#1B1B1F", "#FFFFFF", "#A32D2D", "#185FA5", "#3B6D11")

private fun themeColor(value: String): Color = Color(PluginParser.parseColor(value) ?: 0)

/** A ready set of colours, for the light and the dark version at once. */
private fun applyReady(r: Ready) = ThemeEditor.update { o ->
    for (dark in listOf(false, true)) {
        ThemeEditor.target(o, listOf("colors"), true, dark)!!.apply {
            put("background", r.back); put("key", r.key); put("keyText", r.text)
            put("func", r.func); put("funcText", r.text); put("accent", r.accent); put("accentText", "#FFFFFF")
        }
        ThemeEditor.target(o, listOf("keyboard"), true, dark)!!.apply { put("background", r.back); remove("orbs") }
        val keys = ThemeEditor.target(o, listOf("keys"), true, dark)!!
        keys.keys().asSequence().toList().forEach { id ->
            keys.optJSONObject(id)?.apply { remove("background"); remove("text"); remove("pressedBackground"); remove("pressedText") }
        }
        fun style(id: String) = keys.optJSONObject(id) ?: JSONObject().also { keys.put(id, it) }
        style("*").put("background", r.key).put("text", r.text)
        style("func").put("background", r.func)
        style("enter").put("background", r.accent).put("text", "#FFFFFF")
    }
}

/** Corner roundness is a shape, so both versions get it. For "*" every group follows. */
private fun setKeyCorners(group: String, value: Int) = ThemeEditor.update { o ->
    if (group == "*") for (dark in listOf(false, true)) {
        val keys = ThemeEditor.target(o, listOf("keys"), false, dark) ?: continue
        keys.keys().asSequence().toList().forEach { keys.optJSONObject(it)?.remove("radius") }
    }
    ThemeEditor.target(o, listOf("keys", group), true, false)!!.put("radius", value)
    ThemeEditor.target(o, listOf("keys", group), false, true)?.remove("radius")
}


private class EditorTab(val id: String, val ru: String, val en: String, val icon: ImageVector)

private val TABS = listOf(
    EditorTab("start", "Начать", "Start", Icons.Rounded.AutoAwesome),
    EditorTab("keys", "Клавиши", "Keys", Icons.Rounded.Keyboard),
    EditorTab("back", "Фон", "Background", Icons.Rounded.Wallpaper),
    EditorTab("extra", "Окошки", "Extras", Icons.Rounded.Widgets),
    EditorTab("save", "Имя", "Name", Icons.Rounded.Badge)
)

private val KEY_GROUPS = listOf(
    "*" to ("Все клавиши" to "All keys"), "letter" to ("Буквы" to "Letters"), "digit" to ("Цифры" to "Numbers"),
    "func" to ("Боковые" to "Side keys"), "shift" to ("Shift" to "Shift"), "backspace" to ("Стереть" to "Delete"),
    "mode" to ("?123" to "?123"), "globe" to ("Язык" to "Language"), "emoji" to ("Эмодзи" to "Emoji"),
    "space" to ("Пробел" to "Space"), "enter" to ("Enter" to "Enter")
)

@Composable
internal fun ThemeEditorScreen(settings: KeyboardSettings, onNavigate: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val json = ThemeEditor.json
    if (json.isEmpty()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Откройте редактор из раздела «Темы»"), color = cs.onSurfaceVariant)
            Button(onClick = { onNavigate(SettingsPage.THEMES) }) { Text(tr("Назад")) }
        }
        return
    }

    var tab by rememberSaveable { mutableStateOf("start") }
    var help by rememberSaveable { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var versionChosen by rememberSaveable { mutableStateOf(false) }
    var seenPick by remember { mutableStateOf(ThemeEditor.pickCount) }
    val systemDark = isSystemInDarkTheme()
    val imm = remember { context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager }
    var field by remember { mutableStateOf<EditText?>(null) }

    fun showKeyboard() {
        val f = field ?: return
        f.requestFocus()
        f.post { imm.showSoftInput(f, 0) }
    }
    fun hideKeyboard() {
        field?.windowToken?.let { imm.hideSoftInputFromWindow(it, 0) }
    }
    fun leave() {
        hideKeyboard()
        onNavigate(SettingsPage.THEMES)
    }

    DisposableEffect(Unit) {
        ThemeEditor.editorOpen = true
        onDispose {
            hideKeyboard()
            ThemeEditor.editorOpen = false
        }
    }
    LaunchedEffect(Unit) {
        // start with the version the phone is showing now
        if (!versionChosen) {
            ThemeEditor.editDark = settings.themeMode == "DARK" || settings.themeMode == "AMOLED" ||
                (settings.themeMode == "SYSTEM" && systemDark)
            versionChosen = true
        }
    }
    // a colour window or the photo picker closes the keyboard: bring it back when this screen is in front again
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused, tab, field) {
        if (focused && tab != "save") {
            delay(350L)
            if (!ThemeEditor.liveInput) showKeyboard()
        }
    }
    LaunchedEffect(tab) {
        if (tab != "keys") ThemeEditor.picked = null
        if (tab == "save") hideKeyboard()
    }
    LaunchedEffect(ThemeEditor.pickCount) {
        if (ThemeEditor.pickCount != seenPick) {
            seenPick = ThemeEditor.pickCount
            tab = "keys"
        }
    }

    BackHandler {
        when {
            tab != "start" -> tab = "start"
            ThemeEditor.canUndo -> leaving = true
            else -> leave()
        }
    }

    val error = remember(json) { ThemeEditor.error() }
    val subPageTop: @Composable () -> Unit = {
        DayNight()
        if (!ThemeEditor.liveInput) KeyboardHelper(settings) { showKeyboard() }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        // an invisible text field: it is what brings up the real keyboard
        AndroidView(
            factory = {
                EditText(it).apply {
                    privateImeOptions = ThemeEditor.IME_TAG
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
                    background = null
                    alpha = 0f
                    isCursorVisible = false
                    field = this
                }
            },
            modifier = Modifier.size(1.dp)
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (ThemeEditor.canUndo) leaving = true else leave() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад")) }
            Text(
                ts("Моя тема", "My theme"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            IconButton(onClick = { help = true }) { Icon(Icons.Rounded.HelpOutline, ts("Помощь", "Help")) }
            IconButton(onClick = { ThemeEditor.undo() }, enabled = ThemeEditor.canUndo) { Icon(Icons.AutoMirrored.Rounded.Undo, ts("Отменить", "Undo")) }
            IconButton(onClick = { ThemeEditor.redo() }, enabled = ThemeEditor.canRedo) { Icon(Icons.AutoMirrored.Rounded.Redo, ts("Повторить", "Redo")) }
            Button(
                onClick = {
                    ThemeEditor.save(context)
                        .onSuccess {
                            Toast.makeText(context, tr("Тема «{0}» сохранена и применена", it.name), Toast.LENGTH_SHORT).show()
                            leave()
                        }
                        .onFailure { Toast.makeText(context, tr("Ошибка: {0}", it.message), Toast.LENGTH_LONG).show() }
                }, enabled = error == null, contentPadding = PaddingValues(horizontal = 16.dp)
            ) { Text(ts("Готово", "Save")) }
        }
        TabBar(tab) { tab = it }
        if (error != null) Text(error, Modifier.padding(horizontal = 16.dp), color = cs.error, style = MaterialTheme.typography.bodySmall)

        CompositionLocalProvider(LocalSubPageTop provides subPageTop) {
        AnimatedContent(
            targetState = tab,
            transitionSpec = {
                val dir = if (TABS.indexOfFirst { it.id == targetState } > TABS.indexOfFirst { it.id == initialState }) 1 else -1
                (slideInHorizontally(spring(dampingRatio = 0.8f, stiffness = 420f)) { it / 5 * dir } + fadeIn(tween(160))) togetherWith fadeOut(tween(90))
            },
            modifier = Modifier.weight(1f).fillMaxWidth(), label = "themeTab"
        ) { shown ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (shown != "save") {
                    DayNight()
                    if (!ThemeEditor.liveInput) KeyboardHelper(settings) { showKeyboard() }
                }
                when (shown) {
                    "start" -> StartTab()
                    "keys" -> KeysTab(settings)
                    "back" -> BackTab()
                    "extra" -> ExtrasTab()
                    else -> SaveTab(onLeave = { if (ThemeEditor.canUndo) leaving = true else leave() })
                }
                Spacer(Modifier.height(24.dp))
            }
        }
        }
    }

    if (help) AlertDialog(
        onDismissRequest = { help = false },
        confirmButton = { TextButton(onClick = { help = false }) { Text(ts("Понятно", "Got it")) } },
        title = { Text(ts("Как это работает", "How this works")) },
        text = {
            Text(
                ts(
                    "1. «Начать»: выберите готовый вид или фото.\n\n2. Нажмите любую клавишу на клавиатуре, чтобы изменить её.\n\n3. «День» и «Ночь» — два разных вида. Меняется тот, что выбран.\n\n4. Не понравилось? Нажмите стрелку отмены.\n\n5. Нажмите «Готово», чтобы сохранить.",
                    "1. Start: pick a ready look or a photo.\n\n2. Tap any key on your keyboard to change it.\n\n3. Day and Night are two different looks. You change the one that is selected.\n\n4. Don't like a change? Tap the undo arrow.\n\n5. Tap Save to keep your theme."
                )
            )
        }
    )
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text(ts("Выйти без сохранения?", "Leave without saving?")) },
        text = { Text(ts("Ваши изменения пропадут.", "Your changes will be lost.")) },
        confirmButton = { TextButton(onClick = { leaving = false; leave() }) { Text(ts("Выйти", "Leave")) } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text(ts("Остаться", "Stay")) } }
    )
}

@Composable
private fun TabBar(selected: String, onSelect: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TABS.forEach { t ->
            val on = t.id == selected
            // the chosen tab turns from a soft square into a pill
            val corner by animateDpAsState(if (on) 28.dp else 14.dp, spring(dampingRatio = 0.5f, stiffness = 500f), label = "tabCorner")
            val back by animateColorAsState(if (on) cs.primaryContainer else cs.surfaceContainer, label = "tabColor")
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(corner.coerceAtLeast(0.dp))).background(back)
                    .clickable { onSelect(t.id) }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(t.icon, null, Modifier.size(20.dp), tint = if (on) cs.onPrimaryContainer else cs.onSurfaceVariant)
                Text(
                    ts(t.ru, t.en), style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    color = if (on) cs.onPrimaryContainer else cs.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DayNight() {
    ButtonGroup(listOf("light" to ts("☀ Дневной вид", "☀ Day look"), "dark" to ts("🌙 Ночной вид", "🌙 Night look")), if (ThemeEditor.editDark) "dark" else "light") {
        ThemeEditor.editDark = it == "dark"
    }
}

/** Shown while the real keyboard is closed: a small picture and one button to open it. */
@Composable
private fun KeyboardHelper(settings: KeyboardSettings, showKeyboard: () -> Unit) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(isImeSelected(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(800L)
            selected = isImeSelected(context)
        }
    }
    val skin = remember(ThemeEditor.json, ThemeEditor.editDark, settings) { ThemeEditor.preview(settings) }
    SkinMiniPreview(skin, settings, Modifier.fillMaxWidth().height(150.dp))
    Button(
        onClick = {
            if (selected) showKeyboard()
            else (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        },
        modifier = Modifier.fillMaxWidth()
    ) { Text(if (selected) ts("Открыть клавиатуру", "Open the keyboard") else ts("Выбрать эту клавиатуру", "Switch to this keyboard first")) }
}

/** A title, one line that says what it is for, and the controls, which open with a soft spring. */
@Composable
private fun HelpCard(
    id: String, icon: ImageVector, title: String, help: String, startOpen: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val host = LocalSubPageHost.current
    if (host != null) {
        SubPageEntry(host, title, {
            Text(help, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }) { openPage -> NavCard(title, help, openPage) }
        return
    }
    var open by rememberSaveable(id) { mutableStateOf(startOpen) }
    val turn by animateFloatAsState(if (open) 180f else 0f, spring(dampingRatio = 0.6f), label = "cardArrow")
    Surface(shape = RoundedCornerShape(26.dp), color = cs.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.animateContentSize(spring(dampingRatio = 0.8f, stiffness = 450f))) {
            Row(
                Modifier.fillMaxWidth().clickable { open = !open }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(15.dp)).background(cs.secondaryContainer), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = cs.onSecondaryContainer)
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(help, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                Icon(Icons.Rounded.ExpandMore, null, Modifier.graphicsLayer { rotationZ = turn })
            }
            if (open) Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
}

@Composable
private fun PhotoButtons() {
    val pickPicture = rememberThemePicturePicker { data ->
        ThemeEditor.update { ThemeEditor.target(it, listOf("keyboard"), true, false)!!.put("image", data) }
    }
    FilledTonalButton(onClick = pickPicture, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Rounded.Image, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(ts("Фото позади клавиш", "Put my photo behind the keys"))
    }
    if (ThemeEditor.get(listOf("keyboard"), "image") != null || ThemeEditor.inherited(listOf("keyboard"), "image") != null) {
        TextButton(onClick = {
            ThemeEditor.update { o ->
                for (dark in listOf(false, true)) ThemeEditor.target(o, listOf("keyboard"), false, dark)?.remove("image")
            }
        }, modifier = Modifier.fillMaxWidth()) { Text(ts("Убрать фото", "Remove the photo")) }
    }
}

@Composable
private fun StartTab() {
    val cs = MaterialTheme.colorScheme
    Hint(ts("Выберите готовый вид. Или нажмите клавишу на клавиатуре, чтобы изменить только её.", "Pick a ready look. Or tap a key on your keyboard to change it."))
    READY.chunked(3).forEach { line ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            line.forEach { r ->
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(themeColor(r.back))
                        .border(1.dp, cs.outlineVariant, RoundedCornerShape(22.dp)).clickable { applyReady(r) }.padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // three tiny keys in the look's own colours
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        listOf(r.key, r.func, r.accent).forEach {
                            Box(Modifier.size(width = 18.dp, height = 24.dp).clip(RoundedCornerShape(6.dp)).background(themeColor(it)))
                        }
                    }
                    Text(ts(r.ru, r.en), style = MaterialTheme.typography.labelLarge, color = themeColor(r.text))
                }
            }
        }
    }
    PhotoButtons()
    HelpCard("start_photo_colours", Icons.Rounded.Palette, ts("Цвета из фото", "Colours from a photo"), ts("Приложение само подберёт цвета по картинке", "The app picks matching colours from a picture")) {
        StudioMedia()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeysTab(settings: KeyboardSettings) {
    val picked = ThemeEditor.picked
    val group = ThemeEditor.group
    var keyInput by remember { mutableStateOf(false) }
    val view = ThemeEditor.view()
    val styles = listOfNotNull(
        ThemeEditor.target(view, listOf("keys"), false, dark = false),
        ThemeEditor.target(view, listOf("keys"), false, dark = true)
    )
    val own = styles.flatMap { o -> o.keys().asSequence().filter { it.startsWith("key:") }.toList() }.distinct()

    Hint(ts("Нажмите клавишу на клавиатуре или выберите здесь, что менять.", "Tap a key on your keyboard, or choose here what to change."))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        KEY_GROUPS.forEach { (id, name) ->
            FilterChip(selected = group == id, onClick = { ThemeEditor.group = id }, label = { Text(ts(name.first, name.second)) })
        }
        own.forEach { id ->
            FilterChip(selected = group == id, onClick = { ThemeEditor.group = id }, label = { Text("“${id.removePrefix("key:")}”") })
        }
        AssistChip(onClick = { keyInput = true }, label = { Text(ts("Одна клавиша…", "One key…")) }, leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)) })
    }
    val single = picked?.let { singleThemeGroup(it) }
    if (picked != null && single != null) {
        ButtonGroup(
            listOf("all" to ts("Все такие", "All like it"), "one" to ts("Только «${picked.label}»", "Only “${picked.label}”")),
            if (group == single) "one" else "all"
        ) { ThemeEditor.group = if (it == "one") single else broadThemeGroup(picked) }
    }

    val path = listOf("keys", group)
    ColorRow(ts("Цвет клавиши", "Key colour"), KEY_COLORS, path, "background")
    ColorRow(ts("Цвет букв", "Letter colour"), LETTER_COLORS, path, "text")
    CornerSlider(group)
    if (group == "*") Hint(ts("Боковые клавиши и Enter имеют свой цвет: выберите их, чтобы изменить.", "Side keys and Enter have their own colour. Choose them to change it."))

    // the same cards for every group; a card stays open while you switch between groups
    HelpCard("key_fill", Icons.Rounded.FormatColorFill, ts("Заливка и контур", "Colour fill and border"), ts("Переходы цветов, узоры и линия вокруг клавиши", "Colour fades, patterns and the line around a key")) {
        FillAndBorder(path, pressed = true)
    }
    HelpCard("key_shape", Icons.Rounded.Interests, ts("Форма и тень", "Shape and shadow"), ts("Стекло, капсула, тень и свечение", "Glass, pill shape, shadow and glow")) {
        MaterialChoice(path)
        EChoice(path, "shape", ts("Форма клавиши", "Key shape"), listOf("" to ts("Как у всех", "Same as all"), "rounded" to ts("Скруглённая", "Rounded"), "pill" to ts("Капсула", "Pill"), "cut" to ts("Срезанные углы", "Cut corners"), "squircle" to ts("Мягкий квадрат", "Soft square"), "wavy" to ts("Волна", "Wavy")))
        ESlider(path, "shadow", ts("Размер тени", "Shadow size"), 0f..16f, "dp")
        ESlider(path, "shadowY", ts("Тень выше или ниже", "Shadow higher or lower"), -8f..8f, "dp")
        EColor(path, "shadowColor", ts("Цвет тени", "Shadow colour"))
        EColor(path, "glow", ts("Свечение вокруг клавиши", "Glow around the key"))
        ESlider(path, "inset", ts("Зазор вокруг клавиши", "Space around the key"), 0f..8f, "dp1")
        if (ThemeEditor.effective(path, "material")?.toString() == "bevel") ESlider(path, "bevel", ts("Толщина 3D-края", "3D edge thickness"), 0f..6f, "dp1")
    }
    if (ThemeEditor.effective(path, "material")?.toString() == "glass") {
        HelpCard("key_glass", Icons.Rounded.BlurOn, ts("Настройки стекла", "Glass options"), ts("Насколько стекло мутное и блестящее", "How cloudy and shiny the glass is"), startOpen = true) {
            GlassLook(path)
        }
    }
    HelpCard("key_letters", Icons.Rounded.TextFields, ts("Буквы на клавишах", "Letters on the keys"), ts("Размер, толщина и свечение букв", "Letter size, thickness and glow")) {
        ESlider(path, "fontScale", ts("Размер букв", "Letter size"), 0.5f..1.6f, "x")
        ESlider(path, "fontWeight", ts("Жирность букв", "How bold the letters are"), 100f..900f, "int", steps = 7)
        EToggle(path, "italic", ts("Наклонные буквы", "Slanted letters"))
        EChoice(path, "labelEffect", ts("Стиль букв", "Letter style"), listOf("" to ts("Как у всех", "Same as all"), "none" to ts("Обычные", "Plain"), "dots" to ts("Из точек", "Made of dots")))
        EColor(path, "textGlow", ts("Свечение букв", "Glow around letters"))
        EColor(path, "textShadow", ts("Тень букв", "Letter shadow"))
        EText(path, "label", ts("Своя надпись (не для букв)", "Own text on the key (not for letters)"))
        EToggle(path, "hideHint", ts("Убрать маленький значок в углу", "Hide the small symbol in the corner"))
    }
    HelpCard("key_press", Icons.Rounded.TouchApp, ts("Когда нажимаете", "When you press a key"), ts("Анимация и цвет при нажатии", "Animation and colours while pressed")) {
        EChoice(path, "press", ts("Анимация нажатия", "Press animation"), listOf("" to ts("Как у всех", "Same as all"), "scale" to ts("Сжатие", "Shrink"), "jelly" to ts("Желе", "Jelly"), "bounce" to ts("Пружина", "Bounce"), "sink" to ts("Вдавливание", "Push in"), "none" to ts("Нет", "None")))
        ESlider(path, "pressScale", ts("Размер при нажатии", "Size while pressed"), 0.8f..1.2f, "x")
        ESlider(path, "pressedRadius", ts("Углы при нажатии", "Corners while pressed"), 0f..40f, "dp")
    }
    HelpCard("key_sound", Icons.Rounded.MusicNote, ts("Звук и копирование", "Sound and copy"), ts("Свой звук, или тот же вид на другие клавиши", "A sound for these keys, or copy this look to others")) {
        StudioKeyTools(group, settings)
    }
    TextButton(
        onClick = { ThemeEditor.update { o -> ThemeEditor.target(o, listOf("keys"), false)?.remove(group) } },
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Rounded.RestartAlt, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(ts("Сбросить вид этих клавиш", "Reset the look of these keys"))
    }
    if (keyInput) {
        TextInputDialog(ts("Одна клавиша", "One key"), "", ts("Буква на клавише, например «a»", "The letter on the key, for example “a”"), onDismiss = { keyInput = false }) { t ->
            keyInput = false
            val k = t.trim().lowercase().take(4)
            if (k.isNotEmpty()) {
                ThemeEditor.update { o -> ThemeEditor.target(o, listOf("keys", "key:$k"), true) }
                ThemeEditor.picked = null
                ThemeEditor.group = "key:$k"
            }
        }
    }
}

@Composable
private fun MaterialChoice(path: List<String>) {
    EChoice(
        path, "material", ts("Из чего сделана", "Style of surface"),
        listOf("" to ts("Как у всех", "Same as all"), "solid" to ts("Обычная", "Flat"), "glass" to ts("Стекло", "Glass"), "outline" to ts("Только контур", "Border only"), "neumorph" to ts("Мягкий объём", "Soft 3D"), "bevel" to ts("Пиксельный объём", "Block 3D"), "none" to ts("Без фона", "Invisible"))
    )
}

@Composable
private fun FillAndBorder(path: List<String>, pressed: Boolean) {
    EFill(path, "background", ts("Заливка", "Fill"))
    if (pressed) EFill(path, "pressedBackground", ts("Заливка при нажатии", "Fill while pressed"))
    EColor(path, "text", ts("Цвет текста", "Text colour"))
    if (pressed) EColor(path, "pressedText", ts("Текст при нажатии", "Text while pressed"))
    EColor(path, "border", ts("Цвет контура", "Border colour"))
    ESlider(path, "borderWidth", ts("Толщина контура", "Border thickness"), 0f..6f, "dp1")
    EChoice(path, "borderStyle", ts("Линия контура", "Border line"), listOf("" to ts("Как у всех", "Same as all"), "solid" to ts("Сплошная", "Solid"), "dots" to ts("Точки", "Dots"), "dashed" to ts("Пунктир", "Dashes")))
}

@Composable
private fun GlassLook(path: List<String>) {
    val g = path + "glass"
    ESlider(g, "frost", ts("Мутность", "Cloudiness"), 0f..1f, "pct")
    ESlider(g, "blur", ts("Размытие позади", "Blur behind"), 0f..40f, "dp")
    EColor(g, "tint", ts("Оттенок стекла", "Glass colour"))
    ESlider(g, "highlight", ts("Блеск", "Shine"), 0f..1f, "pct")
    ESlider(g, "rim", ts("Светлый край", "Bright edge"), 0f..1f, "pct")
    ESlider(g, "grain", ts("Зернистость", "Grain"), 0f..1f, "pct")
    ESlider(g, "refraction", ts("Искажение", "Bending"), 0f..1f, "pct")
    ESlider(g, "dispersion", ts("Радужный край", "Rainbow edge"), 0f..1f, "pct")
}

@Composable
private fun BackTab() {
    Hint(ts("Всё, что находится позади клавиш.", "Everything behind the keys."))
    PhotoButtons()
    HelpCard("back_fill", Icons.Rounded.FormatColorFill, ts("Цвет фона", "Background colour"), ts("Один цвет, переход или узор", "One colour, a fade or a pattern"), startOpen = true) {
        EFill(listOf("keyboard"), "background", ts("Фон клавиатуры", "Keyboard background"))
        ESlider(listOf("keyboard"), "corner", ts("Круглые углы клавиатуры", "Round keyboard corners"), 0f..48f, "dp")
        EColor(listOf("keyboard"), "edge", ts("Линия по верхнему краю", "Line along the top edge"))
    }
    HelpCard("back_blur", Icons.Rounded.BlurOn, ts("Размытие приложения", "Blur the app behind"), ts("Приложение видно сквозь клавиатуру (Android 12+)", "See the app softly through the keyboard (Android 12+)")) {
        EToggleNum(listOf("keyboard"), "windowBlur", ts("Включить размытие", "Turn blur on"), 32.0)
        if (ThemeEditor.effective(listOf("keyboard"), "windowBlur") != null) {
            ESlider(listOf("keyboard"), "windowBlur", ts("Сила размытия", "Blur strength"), 4f..100f, "dp")
            EColor(listOf("keyboard"), "blurTint", ts("Цветная дымка", "Colour tint on the blur"))
        }
    }
    HelpCard("back_orbs", Icons.Rounded.Lightbulb, ts("Светящиеся пятна", "Glowing spots"), ts("Мягкие круги света позади клавиш", "Soft circles of light behind the keys")) {
        StudioOrbs()
    }
    HelpCard("back_colors", Icons.Rounded.Palette, ts("Главные цвета", "Main colours"), ts("Их берут клавиши и панели без своего цвета", "Used by keys and screens that have no colour of their own")) {
        listOf(
            "background" to ts("Фон экранов", "Screen background"), "key" to ts("Клавиши", "Keys"), "keyText" to ts("Буквы", "Letters"),
            "func" to ts("Боковые клавиши", "Side keys"), "funcText" to ts("Значки на боковых", "Side key icons"),
            "accent" to ts("Выделение", "Highlight"), "accentText" to ts("Текст на выделении", "Text on the highlight")
        ).forEach { (k, t) -> EColor(listOf("colors"), k, t) }
    }
}

@Composable
private fun ExtrasTab() {
    Hint(ts("Маленькие части вокруг клавиш. Это можно пропустить.", "The small parts around the keys. You can skip these."))
    listOf(
        Triple("popup", Icons.Rounded.ChatBubble, ts("Пузырёк над клавишей", "Key bubble") to ts("Появляется, когда вы нажимаете букву", "Pops up when you press a letter")),
        Triple("chips", Icons.Rounded.Spellcheck, ts("Подсказки слов", "Word suggestions") to ts("Слова над клавиатурой", "The words above the keyboard")),
        Triple("buttons", Icons.Rounded.RadioButtonChecked, ts("Кнопки сверху", "Top buttons") to ts("Ряд круглых кнопок", "The row of round buttons")),
        Triple("panel", Icons.Rounded.EmojiEmotions, ts("Экраны эмодзи и буфера", "Emoji and clipboard screens") to ts("Также переводчик", "Also the translator"))
    ).forEach { (id, icon, words) ->
        HelpCard("extra_$id", icon, words.first, words.second) {
            val path = listOf(id)
            MaterialChoice(path)
            FillAndBorder(path, pressed = id != "panel")
            ESlider(path, "radius", ts("Круглые углы", "Round corners"), 0f..40f, "dp")
            if (ThemeEditor.effective(path, "material")?.toString() == "glass") GlassLook(path)
        }
    }
    HelpCard("extra_swipe", Icons.Rounded.Gesture, ts("Линия свайпа", "Swipe line"), ts("Линия, когда вы ведёте пальцем по буквам", "The line when you slide across letters")) {
        EColor(listOf("keyboard"), "trail", ts("Цвет линии", "Line colour"))
    }
}

@Composable
private fun SaveTab(onLeave: () -> Unit) {
    val context = LocalContext.current
    val view = ThemeEditor.view()
    Hint(ts("Дайте теме имя и нажмите «Готово» сверху.", "Give your theme a name, then tap Save at the top."))
    OutlinedTextField(
        value = view.optString("name"), onValueChange = { v -> ThemeEditor.update { it.put("name", v.take(40)) } },
        label = { Text(ts("Название темы", "Theme name")) }, singleLine = true, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = view.optString("icon"), onValueChange = { v -> ThemeEditor.update { it.put("icon", v.take(4)) } },
        label = { Text(ts("Значок (эмодзи)", "Icon (an emoji)")) }, singleLine = true, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()
    )
    EChoice(listOf("keyboard"), "font", ts("Шрифт клавиатуры", "Keyboard font"), listOf("" to ts("Из настроек", "From settings"), "sans" to ts("Системный", "Phone font"), "pixel" to ts("Пиксели", "Pixel"), "mono" to ts("Моно", "Typewriter"), "serif" to "Serif", "cursive" to ts("Рукописный", "Handwriting")))
    HelpCard("save_share", Icons.Rounded.Share, ts("Поделиться или сохранить файлом", "Share or save as a file"), ts("Отправить тему другу", "Send your theme to a friend")) {
        OutlinedButton(onClick = { ThemeEditor.shareText(context, ThemeEditor.view().toString(2), view.optString("name")) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Share, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(ts("Поделиться темой", "Share the theme"))
        }
        StudioExport()
    }
    HelpCard("save_expert", Icons.Rounded.Science, ts("Для опытных", "For experts"), ts("Общие цвета: поменял один раз, изменилось везде", "Shared colours: change one and it updates everywhere")) {
        StudioVariables()
    }
    TextButton(onClick = onLeave, modifier = Modifier.fillMaxWidth()) { Text(ts("Выйти без сохранения", "Leave without saving")) }
}

@Composable
private fun ColorRow(title: String, colors: List<String>, path: List<String>, field: String) {
    val cs = MaterialTheme.colorScheme
    var picking by remember { mutableStateOf(false) }
    val current = ThemeEditor.color(ThemeEditor.get(path, field) ?: ThemeEditor.inherited(path, field))
    Text(title, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        colors.forEach { hex ->
            val chosen = current != null && current == PluginParser.parseColor(hex)
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(themeColor(hex))
                    .border(if (chosen) 4.dp else 1.dp, if (chosen) cs.primary else cs.outlineVariant, CircleShape)
                    .semantics { contentDescription = hex }.clickable { ThemeEditor.set(path, field, hex) }
            )
        }
        val custom = ts("Свой цвет", "Custom colour")
        Box(
            Modifier.size(44.dp).clip(CircleShape)
                .background(Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)))
                .semantics { contentDescription = custom }.clickable { picking = true }
        )
    }
    if (picking) ColorPickerDialog(title, current ?: 0xFF4F6BFF.toInt(), allowAuto = false, onDismiss = { picking = false }, withAlpha = true) { c ->
        ThemeEditor.set(path, field, String.format("#%08X", c))
        picking = false
    }
}

@Composable
private fun CornerSlider(group: String) {
    val path = listOf("keys", group)
    val value = (ThemeEditor.get(path, "radius") ?: ThemeEditor.inherited(path, "radius")
        ?: ThemeEditor.get(listOf("keys", "*"), "radius") ?: ThemeEditor.inherited(listOf("keys", "*"), "radius")) as? Number
    val radius = value?.toFloat() ?: 12f
    // while dragging only the small sample moves; the keyboard is redrawn once, when the finger lifts
    var local by remember(group, ThemeEditor.editDark, radius) { mutableFloatStateOf(radius.coerceIn(0f, 30f)) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(ts("Углы", "Corners"), style = MaterialTheme.typography.labelLarge)
        Slider(
            value = local, onValueChange = { local = it }, onValueChangeFinished = { setKeyCorners(group, local.roundToInt()) },
            valueRange = 0f..30f, modifier = Modifier.weight(1f)
        )
        Box(Modifier.size(width = 34.dp, height = 42.dp).clip(RoundedCornerShape(local.dp)).background(MaterialTheme.colorScheme.primary))
    }
}

