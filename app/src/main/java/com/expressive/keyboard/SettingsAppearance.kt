@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class
)

package com.expressive.keyboard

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
// НАСТРОЙКИ: ТЕМА, ШРИФТ, ЦВЕТА И ФОН, КЛАВИШИ
// ============================================================================

/** Режим темы: светлая, тёмная, AMOLED или как в системе — вверху раздела «Темы». */
@Composable
internal fun ThemeModeItem(settings: KeyboardSettings) {
    val context = LocalContext.current
    ChoiceItem(
        Icons.Rounded.DarkMode, "Светлая или тёмная", "AMOLED — чистый чёрный для OLED-экранов",
        listOf("SYSTEM" to "Авто", "LIGHT" to "Светлая", "DARK" to "Тёмная", "AMOLED" to "AMOLED"),
        settings.themeMode
    ) { mode -> KeyboardPrefs.edit(context) { putString("theme_mode", mode) } }
}

/** Шрифт клавиш и форма кнопок-«печенек» — часть раздела «Клавиши и шрифт». */
@Composable
internal fun FontSections(settings: KeyboardSettings) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val fontLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val name = withContext(Dispatchers.IO) { importCustomFont(context, uri) }
            if (name != null) {
                KeyboardPrefs.saveCustomFont(context, name)
                Toast.makeText(context, tr("Шрифт «{0}» применён", name), Toast.LENGTH_SHORT).show()
            } else Toast.makeText(context, tr("Нужен корректный файл .ttf или .otf"), Toast.LENGTH_LONG).show()
        }
    }
    SettingsSection("Шрифт") {
        if (settings.skinPlugin.isNotEmpty()) {
            GroupItem {
                Text(
                    tr("У темы может быть свой шрифт — выбрать, какой важнее, можно в «Темы» → «Шрифт в этой теме»."),
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                )
            }
        }
        ChoiceItem(
            Icons.Rounded.TextFields, "Начертание",
            if (settings.fontStyle == "CUSTOM") tr("Свой шрифт: {0}", settings.customFontName) else "Округлый — как на макете",
            listOf("ROUNDED" to "Округлый", "SYSTEM" to "Системный", "SERIF" to "Serif", "MONOSPACE" to "Mono", "PIXEL" to "Пиксели"),
            settings.fontStyle
        ) { f -> KeyboardPrefs.edit(context) { putString("font_style", f) } }
        SliderItem(
            icon = Icons.Rounded.FormatBold, title = "Толщина букв",
            value = settings.fontWeight.toFloat(), range = 300f..900f, steps = 5,
            format = {
                when (it.roundToInt() / 100 * 100) {
                    300 -> tr("Тонкий"); 400 -> tr("Обычный"); 500 -> tr("Средний"); 600 -> tr("Полужирный"); 700 -> tr("Жирный"); 800 -> tr("Очень жирный")
                    else -> tr("Чёрный")
                }
            },
            onCommit = { v -> KeyboardPrefs.edit(context) { putInt("font_weight", (v / 100f).roundToInt() * 100) } }
        )
        SliderItem(
            icon = Icons.Rounded.FormatSize, title = "Размер букв",
            value = settings.keyLabelScale, range = 0.7f..1.4f,
            format = { "${(it * 100).roundToInt()}%" },
            onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("key_label_scale", v) } }
        )
        ActionItem(
            icon = Icons.Rounded.FontDownload,
            title = "Загрузить свой шрифт",
            subtitle = "Файл .ttf или .otf",
            onClick = { fontLauncher.launch("*/*") },
            trailing = if (settings.customFontName.isNotEmpty()) {
                {
                    IconButton(onClick = { KeyboardPrefs.resetCustomFont(context) }) {
                        Icon(Icons.Rounded.DeleteOutline, tr("Удалить шрифт"), tint = cs.error)
                    }
                }
            } else null
        )
    }
    // волнистая форма «печенек»: кнопки меню и микрофона, подсказка над клавишей (если у темы нет своих)
    SettingsSection("Форма кнопок") {
        GroupItem { Column(Modifier.padding(vertical = 16.dp)) { ShapePicker(settings) } }
        // у готовых форм (сердце, ромб, стрелка…) и круга волн нет
        val tunable = ExpressiveShapePreset.fromId(settings.shapePreset).tunable
        if (tunable) SliderItem(
            icon = Icons.Rounded.AutoAwesome, title = "Количество волн",
            value = settings.waveCount.toFloat(), range = 4f..18f, steps = 13,
            format = { "${it.roundToInt()}" },
            onCommit = { v -> KeyboardPrefs.edit(context) { putInt("wave_count", v.roundToInt()) } }
        )
        if (tunable) SliderItem(
            icon = Icons.Rounded.Tune, title = "Глубина волн",
            value = settings.waveAmplitudePercent, range = 0f..14f,
            format = { "${it.roundToInt()}%" },
            onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("wave_amplitude_percent", v) } }
        )
        // the bubble that shows a letter while a key is pressed can have a different shape from the buttons
        ChoiceItem(
            Icons.Rounded.ChatBubble, "Letter popup shape",
            "The bubble above a pressed key. It only takes a shape when Shapes is set to Many (Colors and background)",
            listOf("SAME" to "Same as the buttons", "OWN" to "Its own shape"),
            if (settings.popupShapePreset.isEmpty()) "SAME" else "OWN"
        ) { v -> KeyboardPrefs.edit(context) { putString("popup_shape_preset", if (v == "SAME") "" else settings.shapePreset) } }
        if (settings.popupShapePreset.isNotEmpty()) GroupItem { Column(Modifier.padding(vertical = 16.dp)) { PopupShapePicker(settings) } }
    }
}

// ----------------------------------------------------------------------- цвета и фон

private data class ColorTarget(val key: String, val title: String)

@Composable
internal fun ColorsPage(settings: KeyboardSettings) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var picker by remember { mutableStateOf<ColorTarget?>(null) }
    val auto = remember(cs) { buildKeyPalette(cs, KeyboardSettings()) }
    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { importBackground(context, uri) }
            if (ok) KeyboardPrefs.setBackgroundImage(context)
            else Toast.makeText(context, tr("Не удалось открыть картинку"), Toast.LENGTH_LONG).show()
        }
    }
    val monet = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val wallVersion = WallpaperSeeds.version
    val wallChoices = remember(wallVersion, cs, settings.colorSource, settings.classicColors) {
        if (settings.colorSource == "DYNAMIC" && !settings.classicColors) WallpaperSeeds.choices(context) else emptyList()
    }
    val filesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) WallpaperSeeds.refresh()
        else Toast.makeText(context, uiL("Allow Files access in the app's system settings", "Разрешите доступ к файлам в настройках приложения"), Toast.LENGTH_LONG).show()
    }

    // new look: the preview is docked above the page (PreviewDock), so it stays visible while the page scrolls
    if (!LocalNewLook.current) PreviewSection(settings)
    SettingsSection("Save as a theme") { SaveThemeAction() }
    // акцент — главный цвет клавиатуры: вверху и в одном месте (раньше он терялся среди цветов клавиш)
    val themeColors = PluginRepository.skinPlugin(settings)?.skin?.forMode(keyboardIsDark(settings))?.colors
    val themeAccent = themeColors?.get("accent")?.let { Color(it) }
    val themeAccentText = themeColors?.get("accentText")?.let { Color(it) }
    // 12.1.0 beta 1: how the cards of the main menu look; flat by default
    SettingsSection("Main menu cards") {
        var outlineOn by remember { mutableStateOf(BetaPrefs.prefs(context).getBoolean(BetaPrefs.MENU_OUTLINE, false)) }
        ToggleItem(
            Icons.Rounded.BorderOuter, "Card outline",
            "A thin line around the cards on the main menu. Off = flat cards. Takes effect when the main menu opens", outlineOn
        ) { outlineOn = it; BetaPrefs.setBool(context, BetaPrefs.MENU_OUTLINE, it) }
        if (outlineOn) {
            var strength by remember { mutableFloatStateOf(BetaPrefs.prefs(context).getInt(BetaPrefs.MENU_OUTLINE_STRENGTH, 60).toFloat()) }
            SliderItem(
                Icons.Rounded.Tune, "Outline strength", strength, 10f..100f, { "${it.roundToInt()}%" },
                onCommit = { strength = it; BetaPrefs.setInt(context, BetaPrefs.MENU_OUTLINE_STRENGTH, it.roundToInt()) }
            )
        }
    }
    SettingsSection("Формы") {
        GroupItem {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ShapeAmountPicker(settings)
                Text(
                    tr("«Печеньки», цветы и клевер из Material 3 Expressive. «Только акценты» оставляет их у меню, микрофона и главной карточки, «Без форм» убирает совсем."),
                    Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                )
            }
        }
    }
    SettingsSection("Палитра") {
        ChoiceItem(
            Icons.Rounded.Palette, "Палитра Material You",
            if (settings.colorSource == "OFF") uiL("Off: plain basic colours", "Выключено: обычные базовые цвета")
            else if (settings.colorSource == "SEED") "Вся тема строится из выбранного цвета"
            else if (settings.classicColors && monet) uiL("Colours come from your wallpaper", "Цвета берутся из обоев")
            else if (settings.classicColors) uiL("Classic: the basic purple palette", "Классика: базовая фиолетовая палитра")
            else if (wallChoices.isNotEmpty()) uiL("Colours come from your wallpaper", "Цвета берутся из обоев")
            else uiL("No wallpaper colours yet, using the basic palette", "Цвета обоев пока не получены — базовая палитра"),
            listOf("DYNAMIC" to "Из обоев", "SEED" to "Свой цвет", "OFF" to uiL("Off", "Выкл")),
            settings.colorSource
        ) { v -> KeyboardPrefs.edit(context) { putString("color_source", v) } }
        if (settings.colorSource != "OFF") {
            ToggleItem(
                Icons.Rounded.History, uiL("Classic colours", "Классические цвета"),
                uiL("Colours as they were before 12.2.1 beta 37", "Цвета как до 12.2.1 beta 37"),
                settings.classicColors
            ) { on -> KeyboardPrefs.edit(context) { putBoolean("classic_colors", on) } }
        }
        AnimatedVisibility(
            visible = settings.colorSource == "SEED",
            enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = 400f)) + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            GroupItem {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SWATCHES.chunked(6).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            row.forEach { c ->
                                ColorDot(Color(c), settings.seedColor == c) { KeyboardPrefs.edit(context) { putInt("seed_color", c) } }
                            }
                        }
                    }
                    FilledTonalButton(onClick = { picker = ColorTarget("seed_color", "Основной цвет") }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Colorize, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Выбрать любой цвет"))
                    }
                }
            }
        }
    }
    if (settings.colorSource != "OFF" && !settings.classicColors) {
        SettingsSection(uiL("Palette style and contrast", "Стиль палитры и контраст")) {
            if (settings.colorSource == "DYNAMIC" && wallChoices.size > 1) {
                GroupItem {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        wallChoices.forEachIndexed { i, c ->
                            ColorDot(Color(c), settings.wallpaperColor == i) { KeyboardPrefs.edit(context) { putInt("wallpaper_color", i) } }
                        }
                    }
                }
            }
            if (!monet && settings.colorSource == "DYNAMIC" && wallChoices.isEmpty() && !WallpaperSeeds.canReadPicture(context)) {
                ActionItem(
                    icon = Icons.Rounded.Wallpaper,
                    title = uiL("Read colours from the wallpaper", "Взять цвета из обоев"),
                    subtitle = uiL("This phone needs the Files permission for it", "На этом телефоне нужен доступ к файлам"),
                    onClick = { filesLauncher.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE) }
                )
            }
            ChoiceItem(
                Icons.Rounded.Palette, uiL("Palette style", "Стиль палитры"), null,
                listOf(
                    "TONAL_SPOT" to "Tonal Spot", "VIBRANT" to "Vibrant", "EXPRESSIVE" to "Expressive",
                    "NEUTRAL" to "Neutral", "MONOCHROME" to "Mono", "FIDELITY" to "Fidelity"
                ),
                settings.paletteStyle
            ) { v -> KeyboardPrefs.edit(context) { putString("palette_style", v) } }
            ChoiceItem(
                Icons.Rounded.Tune, uiL("Contrast level", "Уровень контраста"), null,
                listOf("STANDARD" to uiL("Standard", "Обычный"), "MEDIUM" to uiL("Medium", "Средний"), "HIGH" to uiL("High", "Высокий")),
                settings.contrastLevel
            ) { v -> KeyboardPrefs.edit(context) { putString("contrast_level", v) } }
        }
    }
    SettingsSection("Цвета клавиш") {
        if (settings.skinPlugin.isNotEmpty()) {
            GroupItem {
                Text(
                    tr("У темы свои цвета клавиш — здесь они меняются только там, где тема их не задаёт."),
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                )
            }
        }
        GroupItem {
            KeyColorTiles(listOf(
                KeyTile("Фон клавиатуры", settings.colorBackground, auto.background) { picker = ColorTarget("color_background", "Фон клавиатуры") },
                KeyTile("Клавиши букв", settings.colorKey, auto.letter) { picker = ColorTarget("color_key", "Клавиши букв") },
                KeyTile("Текст на буквах", settings.colorKeyText, auto.onLetter) { picker = ColorTarget("color_key_text", "Текст на буквах") },
                KeyTile("Служебные клавиши", settings.colorFunc, auto.func) { picker = ColorTarget("color_func", "Служебные клавиши") },
                KeyTile("Текст служебных", settings.colorFuncText, auto.onFunc) { picker = ColorTarget("color_func_text", "Текст служебных") },
                KeyTile("Акцент", settings.colorAccent, themeAccent ?: auto.accent) { picker = ColorTarget("color_accent", "Акцент") },
                KeyTile("Текст на акценте", settings.colorAccentText, themeAccentText ?: auto.onAccent) { picker = ColorTarget("color_accent_text", "Текст на акценте") }
            ))
        }
        ToggleItem(
            Icons.Rounded.Layers, "Подложка клавиш",
            if (settings.keyBackground) "Плашки под буквами — как в теме"
            else "Без плашек: только буквы на фоне. Их не видно и при размытии",
            settings.keyBackground
        ) { on -> KeyboardPrefs.edit(context) { putBoolean("key_background", on) } }
        SliderItem(
            icon = Icons.Rounded.Opacity, title = "Непрозрачность клавиш",
            value = settings.keyOpacity, range = 0.2f..1f,
            format = { "${(it * 100).roundToInt()}%" },
            onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("key_opacity", v) } }
        )
        SliderItem(
            icon = Icons.Rounded.Opacity, title = "Прозрачность фона",
            value = settings.bgTransparency, range = 0f..1f,
            format = { if (it < 0.01f) tr("Нет") else "${(it * 100).roundToInt()}%" },
            onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("bg_transparency", v) } }
        )
        ActionItem(Icons.Rounded.RestartAlt, "Вернуть цвета темы", "Сбросить акцент, ручные цвета и прозрачность", onClick = { KeyboardPrefs.resetColors(context) })
    }
    // система может запретить размытие окон: экономия заряда, «Уменьшить прозрачность», слабая видеокарта
    val blurAllowed = rememberWindowBlurSupported()
    SettingsSection("Размытие") {
        ChoiceItem(
            Icons.Rounded.BlurOn, "Размытие под клавиатурой",
            when {
                Build.VERSION.SDK_INT < 31 -> "Нужен Android 12 или новее"
                settings.windowBlur != "OFF" && !blurAllowed -> "Сейчас система не разрешает размытие окон: включена экономия заряда, «Уменьшить прозрачность/размытие» в спец. возможностях, или телефон его не поддерживает"
                settings.windowBlur == "ON" -> "Приложение под клавиатурой видно сквозь матовый фон. Расходует заряд: экран перерисовывается видеокартой"
                settings.windowBlur == "OFF" -> "Обычный фон — экономнее всего"
                else -> "Если тема его просит (например, «Жидкое стекло»)"
            },
            listOf("THEME" to "Как в теме", "ON" to "Вкл", "OFF" to "Выкл"), settings.windowBlur
        ) { v -> KeyboardPrefs.edit(context) { putString("window_blur", v) } }
        if (settings.windowBlur != "OFF") {
            SliderItem(
                Icons.Rounded.Opacity, "Сила размытия", settings.windowBlurDp, 4f..100f, { "${it.roundToInt()} dp" },
                onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("window_blur_dp", v) } }
            )
        }
    }
    val liveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) LiveWallpaper.importAsync(context, uri, "keyboard") { ok ->
            if (ok) KeyboardPrefs.edit(context) { putLong("live_bg_version", System.currentTimeMillis()) }
            else Toast.makeText(context, tr("Не удалось открыть видео. Нужен ролик до 60 МБ"), Toast.LENGTH_LONG).show()
        }
    }
    KeyArtSection(settings)
    SettingsSection("Живые обои под клавишами") {
        ActionItem(
            icon = Icons.Rounded.Wallpaper,
            title = if (settings.liveBgVersion != 0L) "Сменить видео" else "Выбрать видео",
            subtitle = "Ролик играет по кругу без звука под клавишами и заменяет фоновую картинку. Пока клавиатура закрыта, он стоит",
            onClick = { liveLauncher.launch("video/*") },
            trailing = if (settings.liveBgVersion != 0L) {
                {
                    IconButton(onClick = {
                        LiveWallpaper.remove(context, "keyboard")
                        KeyboardPrefs.edit(context) { putLong("live_bg_version", 0L) }
                    }) {
                        Icon(Icons.Rounded.DeleteOutline, "Убрать видео", tint = cs.error)
                    }
                }
            } else null
        )
        if (settings.liveBgVersion != 0L) {
            SliderItem(
                Icons.Rounded.BlurOn, if (settings.blurCfg.frostKeys) uiL("Key and panel blur", "Размытие клавиш и панелей") else uiL("Video blur", "Размытие видео"), settings.blurCfg.videoDp, 0f..24f,
                { if (it < 1f) uiL("Off", "Выкл") else "${it.roundToInt()} dp" },
                onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("video_blur_dp", if (v < 1f) 0f else v) } }
            )
            if (settings.blurCfg.videoDp > 0f) ToggleItem(
                Icons.Rounded.AutoAwesome,
                uiL("Frosted keys", "Матовые клавиши"),
                uiL("Stronger blur behind keys and panels", "Сильнее размытие под клавишами и панелями"),
                settings.blurCfg.frostKeys
            ) { v -> KeyboardPrefs.edit(context) { putBoolean("video_frost_keys", v) } }
            if (settings.blurCfg.videoDp > 0f && settings.blurCfg.frostKeys) SliderItem(
                Icons.Rounded.BlurOn, uiL("Background blur", "Размытие фона"), settings.blurCfg.videoBackDp, 0f..16f,
                { if (it < 1f) uiL("Off", "Выкл") else "${it.roundToInt()} dp" },
                onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("video_back_blur_dp", if (v < 1f) 0f else v) } }
            )
        }
    }
    SettingsSection("Фоновая картинка") {
        ActionItem(
            icon = Icons.Rounded.Wallpaper,
            title = if (settings.hasBackgroundImage) "Сменить картинку" else "Выбрать картинку",
            subtitle = "Фото из галереи под клавишами",
            onClick = { bgLauncher.launch("image/*") },
            trailing = if (settings.hasBackgroundImage) {
                {
                    IconButton(onClick = { KeyboardPrefs.clearBackgroundImage(context) }) {
                        Icon(Icons.Rounded.DeleteOutline, "Убрать картинку", tint = cs.error)
                    }
                }
            } else null
        )
        AnimatedVisibility(settings.hasBackgroundImage) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val frame = settings.photoFrame
                val image = rememberBackgroundBitmap(settings.bgImageVersion)
                if (image != null) {
                    val palette = rememberKeyPalette(settings)
                    Box(Modifier.fillMaxWidth().height(128.dp).clip(RoundedCornerShape(20.dp)).background(palette.background)) {
                        KeyboardPhoto(image, settings, Modifier.matchParentSize(), 1f - settings.bgTransparency)
                        Box(Modifier.matchParentSize().background(palette.background.copy(alpha = settings.bgDim)))
                    }
                }
                ChoiceItem(Icons.Rounded.Crop, "Размещение фото", null,
                    listOf("COVER" to "Заполнить", "FIT" to "Вписать", "STRETCH" to "Растянуть"), frame.mode.name
                ) { mode -> KeyboardPrefs.edit(context) { putString("photo_fit", mode) } }
                val sliders = listOf(
                    Triple("Масштаб фото", "photo_zoom", frame.zoom to (0.5f..3f)),
                    Triple("Ширина фото", "photo_width", frame.width to (0.5f..2f)),
                    Triple("Высота фото", "photo_height", frame.height to (0.5f..2f)),
                    Triple("Сдвиг фото по горизонтали", "photo_x", frame.x to (-1f..1f)),
                    Triple("Сдвиг фото по вертикали", "photo_y", frame.y to (-1f..1f))
                )
                for ((title, pref, control) in sliders) {
                    SliderItem(
                        icon = Icons.Rounded.Tune, title = title, value = control.first, range = control.second,
                        format = { "${(it * 100).roundToInt()}%" },
                        onCommit = { v -> KeyboardPrefs.edit(context) { putFloat(pref, v) } }
                    )
                }
                ActionItem(Icons.Rounded.RestartAlt, "Сбросить положение фото", null, onClick = {
                    KeyboardPrefs.edit(context) {
                        remove("photo_fit")
                        sliders.forEach { remove(it.second) }
                    }
                })
                SliderItem(
                    icon = Icons.Rounded.Brightness6, title = "Затемнение",
                    value = settings.bgDim, range = 0f..0.9f,
                    format = { "${(it * 100).roundToInt()}%" },
                    onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("bg_dim", v) } }
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S || settings.bgFrostStatic) {
                    SliderItem(
                        icon = Icons.Rounded.BlurOn, title = "Размытие",
                        value = settings.bgBlurDp, range = 0f..24f,
                        format = { if (it < 0.5f) tr("Нет") else "${it.roundToInt()} dp" },
                        onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("bg_blur_dp", v) } }
                    )
                }
                ToggleItem(
                    Icons.Rounded.BlurOn, tr("Static frosted glass"),
                    tr("Blurs the picture once instead of every frame: no battery cost and works on any Android version"),
                    settings.bgFrostStatic
                ) { v -> KeyboardPrefs.edit(context) { putBoolean("bg_frost_static", v) } }
                ToggleItem(
                    Icons.Rounded.BlurOn, tr("Frost the toolbar"),
                    tr("The toolbar shows the same frozen blur of the picture under it. Needs a theme with glass; without one the toolbar keeps its look"),
                    settings.frostToolbar
                ) { v -> KeyboardPrefs.edit(context) { putBoolean("frost_toolbar", v) } }
                ToggleItem(
                    Icons.Rounded.BlurOn, tr("Frost the plugin panel"),
                    tr("The \"What plugins can reach\" panel shows the frozen blur of the picture under it. Needs a theme with glass"),
                    settings.frostPluginPanel
                ) { v -> KeyboardPrefs.edit(context) { putBoolean("frost_plugin_panel", v) } }
                ToggleItem(
                    Icons.Rounded.BlurOn, tr("Frost the panels"),
                    tr("Clipboard, emoji, plugin and text editing panels and the paste offer show the frozen blur of the picture. Needs a theme"),
                    settings.frostPanels
                ) { v -> KeyboardPrefs.edit(context) { putBoolean("frost_panels", v) } }
            }
        }
    }
    SettingsSection(tr("Shadows")) {
        ToggleItem(
            Icons.Rounded.Opacity, tr("Dynamic shadow"),
            tr("Key shadows lean away from the tilt of the phone. Uses the motion sensor only while the keyboard is open; themes without shadows get a soft one"),
            settings.dynamicShadow
        ) { v -> KeyboardPrefs.edit(context) { putBoolean("dynamic_shadow", v) } }
    }

    picker?.let { t ->
        val current = when (t.key) {
            "seed_color" -> settings.seedColor
            "color_background" -> settings.colorBackground
            "color_key" -> settings.colorKey
            "color_key_text" -> settings.colorKeyText
            "color_func" -> settings.colorFunc
            "color_func_text" -> settings.colorFuncText
            "color_accent" -> settings.colorAccent
            else -> settings.colorAccentText
        }
        ColorPickerDialog(t.title, current, allowAuto = t.key != "seed_color", onDismiss = { picker = null }) { c ->
            KeyboardPrefs.edit(context) {
                putInt(t.key, c)
                if (t.key == "seed_color") putString("color_source", "SEED")
            }
            picker = null
        }
    }
}

// ----------------------------------------------------------------------- клавиши

@Composable
internal fun KeyboardSizePage(settings: KeyboardSettings) {
    val context = LocalContext.current
    val tabs = LocalPageTabs.current
    val tall = LocalConfiguration.current.smallestScreenWidthDp >= 600
    // the picture belongs to the first tab (Size); the Position and Profiles tabs start with their own sections
    // beta 54: with the new look the preview is pinned above the page, so the card here would be a second one
    if (!LocalNewLook.current && (tabs == null || tabs.shows("Клавиши: размер и форма"))) SizeLivePreview(settings)
    SettingsSection("Клавиши: размер и форма") {
        GridTiles(3, listOfNotNull(
            // на планшете (от 600 dp) клавиши можно сделать заметно выше
            sliderCell("Высота клавиш", settings.keyHeightDp, 32f..(if (tall) 96f else 68f), { "${it.roundToInt()} dp" },
                { v -> KeyboardPrefs.edit(context) { putFloat("key_height_dp", v) } }),
            sliderCell("Скругление клавиш", settings.cornerRadiusDp, 6f..30f, { "${it.roundToInt()} dp" },
                { v -> KeyboardPrefs.edit(context) { putFloat("corner_radius_dp", v) } }),
            sliderCell("Промежуток между клавишами", settings.keySpacingDp, 2f..8f, { "${it.roundToInt()} dp" },
                { v -> KeyboardPrefs.edit(context) { putFloat("key_spacing_dp", v) } }),
            sliderCell("Промежуток между рядами", settings.rowSpacingDp, 2f..12f, { "${it.roundToInt()} dp" },
                { v -> KeyboardPrefs.edit(context) { putFloat("row_spacing_dp", v) } }),
            sliderCell("Размер букв", settings.keyLabelScale, 0.7f..1.4f, { "${(it * 100).roundToInt()}%" },
                { v -> KeyboardPrefs.edit(context) { putFloat("key_label_scale", v) } }),
            sliderCell("Ширина клавиши ввода", settings.enterWidth, 1f..1.8f, { "${(it * 100).roundToInt()}%" },
                { v -> KeyboardPrefs.edit(context) { putFloat("enter_width", v) } }),
            if (settings.showNumberRow) sliderCell("Высота ряда цифр", settings.numberRowScale, 0.6f..1.1f, { "${(it * 100).roundToInt()}%" },
                { v -> KeyboardPrefs.edit(context) { putFloat("number_row_scale", v) } }) else null
        ))
    }
    if (settings.showEmojiKey) SettingsSection("Кнопка эмодзи: размер и место") {
        EmojiStripPreview(settings)
        GridTiles(2, listOf(
            sliderCell("Ширина кнопки эмодзи", settings.emojiKeyWidth, 0.7f..2.2f, { "${(it * 100).roundToInt()}%" },
                { v -> KeyboardPrefs.edit(context) { putFloat("emoji_key_width", v) } }),
            sliderCell("Размер значка эмодзи", settings.emojiKeyIconScale, 0.7f..1.8f, { "${(it * 100).roundToInt()}%" },
                { v -> KeyboardPrefs.edit(context) { putFloat("emoji_key_icon_scale", v) } })
        ))
        OptionPillCard(
            "Где стоит кнопка эмодзи", "Нижний ряд: ширина пробела подстраивается сама",
            listOf("DEFAULT" to "Рядом с языком", "START" to "Первой в ряду", "AFTER_SPACE" to "После пробела"), settings.emojiKeyPos
        ) { v -> KeyboardPrefs.edit(context) { putString("emoji_key_pos", v) } }
        ActionCard(Icons.Rounded.RestartAlt, "Сбросить кнопку эмодзи", "Ширина, значок и место — как по умолчанию", onClick = {
            KeyboardPrefs.edit(context) {
                putFloat("emoji_key_width", 1f)
                putFloat("emoji_key_icon_scale", 1f)
                putString("emoji_key_pos", "DEFAULT")
            }
        }, trailing = {})
    }
    SettingsSection("Рамка и отступы клавиатуры") {
        FramePreview(settings)
        GridTiles(2, listOf(
            sliderCell("Ширина клавиатуры", settings.keyboardWidth, 0.5f..1f, { "${(it * 100).roundToInt()}%" },
                { v -> KeyboardPrefs.edit(context) { putFloat("keyboard_width", if (v > 0.98f) 1f else v) } }),
            sliderCell("Отступы по бокам", settings.sidePaddingDp, 0f..32f, { "${it.roundToInt()} dp" },
                { v -> KeyboardPrefs.edit(context) { putFloat("side_padding_dp", v) } }),
            sliderCell("Отступ снизу", settings.bottomOffsetDp, BOTTOM_OFFSET_RANGE, { "${it.roundToInt()} dp" },
                { v -> KeyboardPrefs.edit(context) { putFloat("bottom_offset_dp", v) } }),
            sliderCell("Размер клавиатуры в альбомной", settings.landscapeScale, 0.7f..1.8f, { "${(it * 100).roundToInt()}%" },
                { v -> KeyboardPrefs.edit(context) { putFloat("landscape_scale", v) } })
        ))
    }
    SettingsSection("Панель над клавишами") {
        BarPreview(settings.headerHeightDp, settings.topBarHeightDp)
        TopBarSizeTiles(settings)
    }
    SettingsSection("Масштаб клавиатуры (DPI)") {
        DpiCard(settings.customDpi.toString(), context.resources.displayMetrics.densityDpi) { v ->
            KeyboardPrefs.edit(context) { putInt("custom_dpi", v.toIntOrNull() ?: 0) }
        }
        SliderCard(
            Icons.Rounded.Straighten, "Своё значение DPI",
            if (settings.customDpi == 0) 160f else settings.customDpi.toFloat(), 160f..640f,
            { if (it <= 165f) tr("Как в системе") else "${it.roundToInt()} dpi" },
            { v -> KeyboardPrefs.edit(context) { putInt("custom_dpi", if (v <= 165f) 0 else (v / 10f).roundToInt() * 10) } }
        )
    }
    SettingsSection("Режим одной руки") {
        OneHandCard(settings.oneHanded) { v -> KeyboardPrefs.edit(context) { putString("one_handed", v) } }
        SliderCard(
            Icons.Rounded.Straighten, "Ширина клавиатуры", settings.oneHandedWidth, 0.55f..0.9f,
            { "${(it * 100).roundToInt()}%" },
            { v -> KeyboardPrefs.edit(context) { putFloat("one_handed_w", v) } }
        )
    }
    SettingsSection("Плавающая клавиатура") {
        FloatingPreview()
        ToggleCard(
            Icons.Rounded.PictureInPictureAlt, "Плавающая клавиатура",
            "Небольшое окно поверх приложения: перетаскивайте за полоску сверху. Также включается кнопкой на панели инструментов",
            settings.floating
        ) { KeyboardPrefs.edit(context) { putBoolean("floating_keyboard", it) } }
        AnimatedVisibility(settings.floating) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SliderCard(
                    Icons.Rounded.Straighten, "Ширина плавающей клавиатуры", settings.floatWidth, 0.5f..1f,
                    { "${(it * 100).roundToInt()}%" },
                    { v -> KeyboardPrefs.edit(context) { putFloat("float_width", v) } }
                )
                SliderCard(
                    Icons.Rounded.Height, "Высота клавиш плавающей клавиатуры", settings.floatKeyHeightDp, 28f..68f,
                    { "${it.roundToInt()} dp" },
                    { v -> KeyboardPrefs.edit(context) { putFloat("float_key_height_dp", v) } }
                )
            }
        }
    }
}

@Composable
internal fun KeysPage(settings: KeyboardSettings, onNavigate: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    SettingsSection("Клавиши и кнопки") {
        ToggleItem(Icons.Rounded.Dialpad, "Ряд цифр", null, settings.showNumberRow) {
            KeyboardPrefs.edit(context) { putBoolean("show_number_row", it) }
        }
        AnimatedVisibility(settings.showNumberRow) {
            SliderItem(
                icon = Icons.Rounded.Height, title = "Высота ряда цифр",
                value = settings.numberRowScale, range = 0.6f..1.1f,
                format = { "${(it * 100).roundToInt()}%" },
                onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("number_row_scale", v) } }
            )
        }
        SliderItem(
            icon = Icons.Rounded.KeyboardReturn, title = "Ширина клавиши ввода",
            value = settings.enterWidth, range = 1f..1.8f,
            format = { "${(it * 100).roundToInt()}%" },
            onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("enter_width", v) } }
        )
        ToggleItem(Icons.AutoMirrored.Rounded.Label, "Подсказки на клавишах", "Маленький символ, доступный по удержанию", settings.showHints) {
            KeyboardPrefs.edit(context) { putBoolean("show_hints", it) }
        }
        ChoiceItem(
            Icons.Rounded.PanTool, "Удержание буквы",
            if (settings.holdMode == "SYMBOLS") "Символ, который стоит на том же месте на странице «?123», — как в Gboard"
            else "Варианты буквы (ё, ъ, буквы с ударением) и символы",
            listOf("VARIANTS" to "Варианты", "SYMBOLS" to "Как в Gboard"), settings.holdMode
        ) { v -> KeyboardPrefs.edit(context) { putString("hold_mode", v) } }
        ToggleItem(
            Icons.Rounded.ScreenRotation, "Раздельная клавиатура в альбомной",
            "Повернули телефон — клавиатура делится на две половины по краям, до всех букв легко дотянуться",
            settings.landscapeSplit
        ) { KeyboardPrefs.edit(context) { putBoolean("landscape_split", it) } }
        ChoiceItem(
            Icons.Rounded.Interests, "Вид окна удержания", "Как выглядят символы, которые всплывают при удержании клавиши",
            listOf("SHAPE" to "Фигуры", "CIRCLE" to "Круги", "BOX" to "Квадраты", "PANEL" to "Одна панель"), settings.popupStyle
        ) { v -> KeyboardPrefs.edit(context) { putString("popup_style", v) } }
        PopupMorphPicker(settings.popupStyle) { v -> KeyboardPrefs.edit(context) { putString("popup_style", v) } }
        ToggleItem(Icons.Rounded.TouchApp, "Всплывающая буква при нажатии", null, settings.keyPreview) {
            KeyboardPrefs.edit(context) { putBoolean("key_preview", it) }
        }
        ToggleItem(Icons.Rounded.BorderOuter, "Контур клавиш", null, settings.showKeyBorders) {
            KeyboardPrefs.edit(context) { putBoolean("show_key_borders", it) }
        }
        ToggleItem(Icons.Rounded.SelectAll, "Панель редактирования", "Над клавиатурой: курсор, выделение, копировать и вставить", settings.editBar) {
            KeyboardPrefs.edit(context) { putBoolean("edit_bar", it) }
        }
        ChoiceItem(
            Icons.Rounded.TouchApp, "Удержание кнопки панели функций",
            "Короткое нажатие открывает и закрывает панель инструментов",
            listOf("PIN" to "Закрепить панель", "EDIT_BAR" to "Панель редактирования"),
            settings.toolsLongPress
        ) { v ->
            KeyboardPrefs.edit(context) {
                putString("tools_long_press", v)
                // выбор «панель редактирования» освобождает кнопку от закреплённой строки инструментов
                if (v == "EDIT_BAR") putBoolean("pinned_tools", false)
            }
        }
        ToggleItem(Icons.Rounded.Language, "Кнопка смены языка", "Без неё язык меняется свайпом по пробелу", settings.showGlobeKey) {
            KeyboardPrefs.edit(context) { putBoolean("show_globe_key", it) }
        }
        if (settings.showGlobeKey) {
            val globeActions = listOf(
                "LANGUAGES" to "Список языков", "SYSTEM" to "Выбор клавиатуры", "EMOJI" to "Эмодзи", "CLIPBOARD" to "Буфер обмена",
                "VOICE" to "Голосовой ввод", "SETTINGS" to "Настройки", "ONE_HANDED" to "Режим одной руки", "OFF" to "Ничего"
            )
            ChoiceItem(
                Icons.Rounded.TouchApp, "Удержание кнопки языка",
                globeActions.firstOrNull { it.first == settings.globeLongPress }?.second ?: "Список языков",
                globeActions, settings.globeLongPress
            ) { v -> KeyboardPrefs.edit(context) { putString("globe_long_press", v) } }
        }
        ToggleItem(Icons.Rounded.MoreHoriz, "Запятая и точка на странице ?123", "По бокам пробела. Удержание — другие знаки: ; : ' \" ? ! …", settings.punctuationKeys) {
            KeyboardPrefs.edit(context) { putBoolean("punctuation_keys", it) }
        }
        ToggleItem(Icons.Rounded.EmojiEmotions, "Кнопка эмодзи", null, settings.showEmojiKey) {
            KeyboardPrefs.edit(context) { putBoolean("show_emoji_key", it) }
        }
        SpaceSlotItem(
            Icons.Rounded.SpaceBar, "Клавиша слева от пробела", settings.spaceLeftKey, "space_left_key",
            "Например, запятая. Удержание «,» — ; : ' \" и другие знаки"
        )
        SpaceSlotItem(
            Icons.Rounded.SpaceBar, "Клавиша справа от пробела", settings.spaceRightKey, "space_right_key",
            "Например, точка. Удержание «.» — ? ! … и другие знаки"
        )
        ToggleItem(Icons.Outlined.Mic, "Кнопка микрофона", null, settings.showMicButton) {
            KeyboardPrefs.edit(context) { putBoolean("show_mic_button", it) }
        }
        // beta 69: the quick switch. On, the button opens the text styles (bold, script, bubble...); hold it for voice input
        AnimatedVisibility(settings.showMicButton) {
            ToggleItem(
                Icons.Rounded.TextFields, "Text style button", "Swap the microphone for the text styles button. Hold it for voice input",
                settings.micAction == "STYLE"
            ) { KeyboardPrefs.edit(context) { putString("mic_action", if (it) "STYLE" else "VOICE") } }
        }
        AnimatedVisibility(settings.showMicButton) {
            ChoiceItem(
                Icons.Rounded.TouchApp, "Кнопка справа вверху", "Что делает кнопка микрофона. Удержание — голосовой ввод",
                listOf(
                    "VOICE" to "Микрофон", "EMOJI" to "Эмодзи", "CLIPBOARD" to "Буфер", "TRANSLATE" to "Перевод",
                    "GIF" to "GIF", "UNDO" to "Отменить", "HIDE" to "Скрыть", "LANG" to "Смена языка", "STYLE" to "Text styles"
                ), settings.micAction
            ) { v -> KeyboardPrefs.edit(context) { putString("mic_action", v) } }
        }
        ChoiceItem(
            Icons.Rounded.AddCircle, uiL("Second button", "Вторая кнопка"),
            uiL("Another button next to the mic. To move buttons and keys, tap Edit keys in the toolbar, then hold and drag",
                "Ещё одна кнопка рядом с микрофоном. Чтобы двигать кнопки и клавиши, нажмите «Изменить клавиши» и перетащите"),
            listOf(
                "OFF" to uiL("Off", "Выкл"), "CLIPBOARD" to "Буфер", "VOICE" to "Микрофон", "EMOJI" to "Эмодзи", "TRANSLATE" to "Перевод",
                "GIF" to "GIF", "UNDO" to "Отменить", "HIDE" to "Скрыть", "LANG" to "Смена языка", "STYLE" to "Text styles"
            ), settings.headerCfg.extraAction
        ) { v -> KeyboardPrefs.edit(context) { putString("extra_button", v) } }
        ToggleItem(
            Icons.Rounded.Layers, uiL("Button stack", "Стопка кнопок"),
            uiL("The grid, mic and second button share one place. Swipe it up or down to switch",
                "Сетка, микрофон и вторая кнопка на одном месте. Смахните вверх или вниз, чтобы переключить"),
            settings.headerCfg.stack
        ) { KeyboardPrefs.edit(context) { putBoolean("button_stack", it) } }
        ToggleItem(
            Icons.Rounded.WidthFull, "Подсказкам вся ширина",
            "Пока предлагаются слова, кнопки меню и микрофона прячутся", settings.suggestionsFullWidth
        ) { KeyboardPrefs.edit(context) { putBoolean("suggestions_full_width", it) } }
        ToggleItem(
            Icons.Rounded.Dialpad, "Цифровая клавиатура для чисел",
            "В полях ввода числа и номера телефона — крупные цифры 4×4, как у системной клавиатуры",
            settings.numberPad
        ) { KeyboardPrefs.edit(context) { putBoolean("number_pad", it) } }
        ToggleItem(
            Icons.Rounded.VerticalAlignTop, "Верхняя панель",
            "Подсказки, микрофон и кнопки над клавиатурой. Если выключить, клавиатура станет ниже",
            settings.showHeader
        ) { KeyboardPrefs.edit(context) { putBoolean("show_header", it) } }
        ToggleItem(Icons.Rounded.Lightbulb, "Строка подсказок", "Если выключить, наверху всегда будут инструменты", settings.showSuggestions) {
            KeyboardPrefs.edit(context) { putBoolean("show_suggestions", it) }
        }
        ActionItem(Icons.Rounded.TouchApp, "Символы при удержании", "Свои символы на любой клавише: ғ на «г», $ на «d»", onClick = {
            onNavigate(SettingsPage.LONG_PRESS)
        })
    }
    FontSections(settings)
}

/** Своя клавиша у пробела на буквенной раскладке: нет, «,», «.» или любой символ (до 4 знаков). */
@Composable
private fun SpaceSlotItem(icon: ImageVector, title: String, value: String, prefKey: String, subtitle: String) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf(false) }
    val selected = when (value) {
        "", ",", "." -> value
        else -> "custom"
    }
    ChoiceItem(
        icon, title, if (selected == "custom") tr("Своя: «{0}»", value) else subtitle,
        listOf("" to "Нет", "," to ",", "." to ".", "custom" to "Своя…"), selected
    ) { v ->
        if (v == "custom") dialog = true else KeyboardPrefs.edit(context) { putString(prefKey, v) }
    }
    if (dialog) {
        TextInputDialog(title, if (selected == "custom") value else "", "Символ, буква или эмодзи — до 4 знаков", onDismiss = { dialog = false }) { v ->
            KeyboardPrefs.edit(context) { putString(prefKey, v.trim().take(4)) }
            dialog = false
        }
    }
}

// ----------------------------------------------------------------------- ввод
