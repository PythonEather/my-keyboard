@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.expressive.keyboard

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.Toast
import androidx.activity.compose.BackHandler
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

    var mode by rememberSaveable { mutableStateOf("home") }
    var section by rememberSaveable { mutableStateOf("") }
    var single by rememberSaveable { mutableStateOf(false) }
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
    LaunchedEffect(focused, mode, section, field) {
        if (focused && section != "name") {
            delay(350L)
            if (!ThemeEditor.liveInput) showKeyboard()
        }
    }
    LaunchedEffect(mode) { if (mode != "key") ThemeEditor.picked = null }
    LaunchedEffect(ThemeEditor.pickCount) {
        if (ThemeEditor.pickCount != seenPick) {
            seenPick = ThemeEditor.pickCount
            single = false
            section = ""
            mode = "key"
        }
    }

    fun back() {
        when {
            mode == "more" && section.isNotEmpty() -> section = ""
            mode != "home" -> mode = "home"
            else -> {
                hideKeyboard()
                onNavigate(SettingsPage.THEMES)
            }
        }
    }
    BackHandler(enabled = mode != "home") { back() }

    val error = remember(json) { ThemeEditor.error() }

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
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад")) }
            Text(
                ts("Редактор темы", "Theme editor"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            IconButton(onClick = { ThemeEditor.undo() }, enabled = ThemeEditor.canUndo) { Icon(Icons.AutoMirrored.Rounded.Undo, ts("Отменить", "Undo")) }
            IconButton(onClick = { ThemeEditor.redo() }, enabled = ThemeEditor.canRedo) { Icon(Icons.AutoMirrored.Rounded.Redo, ts("Повторить", "Redo")) }
            Button(
                onClick = {
                    ThemeEditor.save(context)
                        .onSuccess {
                            Toast.makeText(context, tr("Тема «{0}» сохранена и применена", it.name), Toast.LENGTH_SHORT).show()
                            hideKeyboard()
                            onNavigate(SettingsPage.THEMES)
                        }
                        .onFailure { Toast.makeText(context, tr("Ошибка: {0}", it.message), Toast.LENGTH_LONG).show() }
                }, enabled = error == null
            ) { Text(ts("Сохранить", "Save")) }
        }
        if (error != null) Text(error, Modifier.padding(horizontal = 16.dp), color = cs.error, style = MaterialTheme.typography.bodySmall)

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            val scroll = rememberScrollState()
            LaunchedEffect(mode, section) { scroll.scrollTo(0) }
            Column(
                Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (mode != "home" && !ThemeEditor.liveInput) {
                    FilledTonalButton(onClick = { showKeyboard() }, modifier = Modifier.fillMaxWidth()) { Text(ts("Открыть клавиатуру", "Show keyboard")) }
                }
                when (mode) {
                    "key" -> KeyQuickPanel(single, { single = it }, onClose = { mode = "home" }, onMore = { mode = "more"; section = "keys" })
                    "more" -> MoreThemeSettings(settings, section, { section = it }, onLeave = { hideKeyboard(); onNavigate(SettingsPage.THEMES) })
                    else -> ThemeStart(settings, { showKeyboard() }, onMore = { mode = "more"; section = "" })
                }
            }
        }
    }
}

@Composable
private fun ThemeStart(settings: KeyboardSettings, showKeyboard: () -> Unit, onMore: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var corners by rememberSaveable { mutableStateOf(false) }
    val pickPicture = rememberThemePicturePicker { data ->
        ThemeEditor.update { ThemeEditor.target(it, listOf("keyboard"), true, false)!!.put("image", data) }
    }
    if (ThemeEditor.liveInput) {
        Text(
            ts("Нажмите любую клавишу, чтобы изменить её", "Tap any key to change it"),
            style = MaterialTheme.typography.titleMedium, color = cs.onSurface
        )
    } else {
        var selected by remember { mutableStateOf(isImeSelected(context)) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(800L)
                selected = isImeSelected(context)
            }
        }
        val skin = remember(ThemeEditor.json, ThemeEditor.editDark, settings) { ThemeEditor.preview(settings) }
        SkinMiniPreview(skin, settings, Modifier.fillMaxWidth().height(170.dp))
        Button(
            onClick = {
                if (selected) showKeyboard()
                else (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (selected) ts("Открыть клавиатуру", "Show keyboard") else ts("Выбрать эту клавиатуру", "Choose this keyboard"))
        }
    }
    Text(ts("Готовые цвета", "Ready colours"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        READY.forEach { r ->
            val name = ts(r.ru, r.en)
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(themeColor(r.accent)).border(3.dp, themeColor(r.back), CircleShape)
                    .semantics { contentDescription = name }.clickable { applyReady(r) }
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = pickPicture, modifier = Modifier.weight(1f)) { Text(ts("Фото на фон", "Photo background")) }
        FilledTonalButton(onClick = { corners = !corners }, modifier = Modifier.weight(1f)) { Text(ts("Углы клавиш", "Corners")) }
    }
    if (corners) CornerSlider("*")
    if (ThemeEditor.get(listOf("keyboard"), "image") != null || ThemeEditor.inherited(listOf("keyboard"), "image") != null) {
        TextButton(onClick = {
            ThemeEditor.update { o ->
                for (dark in listOf(false, true)) ThemeEditor.target(o, listOf("keyboard"), false, dark)?.remove("image")
            }
        }) { Text(ts("Убрать фото", "Remove photo")) }
    }
    OutlinedButton(onClick = onMore, modifier = Modifier.fillMaxWidth()) { Text(ts("Больше настроек", "More settings")) }
}

@Composable
private fun KeyQuickPanel(single: Boolean, onSingle: (Boolean) -> Unit, onClose: () -> Unit, onMore: () -> Unit) {
    val key = ThemeEditor.picked
    if (key == null) {
        TextButton(onClick = onClose) { Text(tr("Назад")) }
        return
    }
    val one = singleThemeGroup(key)
    val group = if (single && one != null) one else broadThemeGroup(key)
    LaunchedEffect(group) { ThemeEditor.group = group }
    val path = listOf("keys", group)
    val title = when (broadThemeGroup(key)) {
        "letter" -> ts("Буквы", "Letter keys")
        "digit" -> ts("Цифры", "Number keys")
        "space" -> ts("Пробел", "Space key")
        "enter" -> "Enter"
        else -> ts("Служебные клавиши", "Function keys")
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (single && one != null) ts("Клавиша «${key.label}»", "Key \"${key.label}\"") else title,
            Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold
        )
        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, ts("Готово", "Done")) }
    }
    if (one != null) ButtonGroup(
        listOf("all" to title, "one" to ts("Только эта", "Only this key")), if (single) "one" else "all"
    ) { onSingle(it == "one") }
    ColorRow(ts("Цвет клавиши", "Key colour"), KEY_COLORS, path, "background")
    ColorRow(ts("Цвет букв", "Letter colour"), LETTER_COLORS, path, "text")
    CornerSlider(group)
    TextButton(onClick = onMore) { Text(ts("Ещё для этих клавиш", "More for these keys")) }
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

@Composable
private fun MoreThemeSettings(settings: KeyboardSettings, section: String, onSection: (String) -> Unit, onLeave: () -> Unit) {
    val context = LocalContext.current
    val root = ThemeEditor.root()
    ButtonGroup(listOf("light" to ts("Светлая", "Light"), "dark" to ts("Тёмная", "Dark")), if (ThemeEditor.editDark) "dark" else "light") {
        ThemeEditor.editDark = it == "dark"
    }
    if (section.isEmpty()) {
        Text(
            ts("Здесь всё необязательно. Отменить можно стрелкой сверху.", "Nothing here is needed. The arrow at the top undoes a change."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        listOf(
            Triple("name", ts("Название, значок и шрифт", "Name, icon and font"), ts("Имя темы и вид букв", "Theme name and letter style")) to Icons.Rounded.TextFields,
            Triple("back", ts("Фон", "Background"), ts("Цвет, фото или размытие за клавишами", "Colour, photo or blur behind the keys")) to Icons.Rounded.Wallpaper,
            Triple("lines", ts("Линия свайпа", "Swipe line"), ts("Цвет линии при наборе свайпом", "Colour of the line when you swipe-type")) to Icons.Rounded.Gesture,
            Triple("keys", ts("Клавиши и звуки", "Keys and sounds"), ts("Контур, тень, звук нажатия", "Border, shadow, press sound")) to Icons.Rounded.Keyboard,
            Triple("panels", ts("Подсказки и панели", "Popups and panels"), ts("Слова сверху, эмодзи, буфер", "Word bar, emoji, clipboard")) to Icons.Rounded.Dashboard,
            Triple("studio", ts("Для опытных", "Expert"), ts("Можно пропустить", "You can skip this")) to Icons.Rounded.Layers,
            Triple("file", ts("Поделиться", "Share"), ts("Сохранить тему файлом", "Save the theme as a file")) to Icons.Rounded.Share
        ).forEach { (row, icon) -> ActionItem(icon, row.second, row.third, onClick = { onSection(row.first) }) }
        return
    }
    TextButton(onClick = { onSection("") }) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(ts("Все настройки", "All settings"))
    }
    when (section) {
        "name" -> {
            OutlinedTextField(
                value = root.optString("name"), onValueChange = { v -> ThemeEditor.update { it.put("name", v.take(40)) } },
                label = { Text(tr("Название")) }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = root.optString("icon"), onValueChange = { v -> ThemeEditor.update { it.put("icon", v.take(4)) } },
                label = { Text(tr("Значок (эмодзи)")) }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
            )
            EChoice(listOf("keyboard"), "font", "Шрифт", listOf("" to "Из настроек", "sans" to "Системный", "pixel" to "Пиксели", "mono" to "Моно", "serif" to "Serif", "cursive" to "Курсив"))
        }
        "back" -> {
            EFill(listOf("keyboard"), "background", "Фон клавиатуры")
            ESlider(listOf("keyboard"), "corner", "Скругление углов клавиатуры", 0f..48f, "dp")
            EToggleNum(listOf("keyboard"), "windowBlur", "Размытие приложения под клавиатурой", 32.0)
            if (ThemeEditor.effective(listOf("keyboard"), "windowBlur") != null) {
                ESlider(listOf("keyboard"), "windowBlur", "Сила размытия", 4f..100f, "dp")
                EColor(listOf("keyboard"), "blurTint", "Дымка поверх размытия")
            }
            SettingsSection("Цвета темы") {
                listOf(
                    "background" to "Фон (для панелей)", "key" to "Клавиши", "keyText" to "Текст клавиш", "func" to "Служебные клавиши",
                    "funcText" to "Текст служебных", "accent" to "Акцент", "accentText" to "Текст на акценте"
                ).forEach { (k, t) -> EColor(listOf("colors"), k, t) }
            }
            StudioMedia()
            StudioOrbs()
        }
        "lines" -> {
            EColor(listOf("keyboard"), "trail", "След свайп-набора")
            EColor(listOf("keyboard"), "edge", "Контур по верхнему краю")
        }
        "keys" -> KeyStyles(settings)
        "panels" -> {
            SettingsSection("Подсказка над клавишей") { StyleEditor(listOf("popup"), full = false) }
            SettingsSection("Подсказки слов") { StyleEditor(listOf("chips"), full = false) }
            SettingsSection("Круглые кнопки сверху") { StyleEditor(listOf("buttons"), full = false) }
            SettingsSection("Панели (эмодзи, буфер, переводчик)") { StyleEditor(listOf("panel"), full = false) }
        }
        "studio" -> {
            StudioVariables()
            StudioLayers { to, group ->
                if (group != null) ThemeEditor.group = group
                onSection(
                    when (to) {
                        "colors", "studio" -> "back"
                        else -> to
                    }
                )
            }
        }
        "file" -> {
            OutlinedButton(onClick = { ThemeEditor.shareText(context, root.toString(2), root.optString("name")) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Share, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Поделиться файлом темы"))
            }
            StudioExport()
            TextButton(onClick = onLeave, modifier = Modifier.fillMaxWidth()) { Text(tr("Выйти без сохранения")) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyStyles(settings: KeyboardSettings) {
    val cs = MaterialTheme.colorScheme
    var keyInput by remember { mutableStateOf(false) }
    var expert by rememberSaveable { mutableStateOf(false) }
    val root = ThemeEditor.root()
    Text(tr("Что настраиваем: сначала «Все клавиши», потом отличия групп"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val light = ThemeEditor.target(root, listOf("keys"), false, dark = false)
        val dark = ThemeEditor.target(root, listOf("keys"), false, dark = true)
        val own = listOfNotNull(light, dark).flatMap {
            it.keys().asSequence().filter { key -> key.startsWith("key:") }.toList()
        }.distinct()
        (GROUPS + own.map { it to it.removePrefix("key:") }).forEach { (id, title) ->
            FilterChip(selected = ThemeEditor.group == id, onClick = { ThemeEditor.group = id }, label = { Text(tr(title)) })
        }
        AssistChip(onClick = { keyInput = true }, label = { Text(tr("Одна клавиша…")) }, leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)) })
    }
    if (expert) StudioKeyTools(ThemeEditor.group, settings)
    StyleEditor(listOf("keys", ThemeEditor.group), full = expert, simple = !expert)
    OutlinedButton(onClick = { expert = !expert }, modifier = Modifier.fillMaxWidth()) {
        Text(if (expert) ts("Меньше настроек", "Show fewer options") else ts("Все настройки и звуки", "Show all options and sounds"))
    }
    if (keyInput) {
        TextInputDialog("Своя клавиша", "", "Буква или символ на клавише, например «я»", onDismiss = { keyInput = false }) { t ->
            keyInput = false
            val k = t.trim().lowercase().take(4)
            if (k.isNotEmpty()) {
                ThemeEditor.update { o -> ThemeEditor.target(o, listOf("keys", "key:$k"), true) }
                ThemeEditor.group = "key:$k"
            }
        }
    }
}
