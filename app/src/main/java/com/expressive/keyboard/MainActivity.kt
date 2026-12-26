@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class
)

package com.expressive.keyboard

import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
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
import kotlinx.coroutines.flow.first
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
// 11. ЭКРАН НАСТРОЕК В СТИЛЕ MATERIAL 3 EXPRESSIVE (ANDROID 16)
// ============================================================================

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        // a look worn for an app or for the time of day must not leak into the Settings screen
        KeyboardPrefs.setLookOverride(this, null)
        SimpleMode.off(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        CrashLog.install(this)
        super.onCreate(savedInstanceState)
        KeyboardPrefs.ensureInit(this)
        WordPredictorEngine.ensureInitialized(this)
        enableEdgeToEdge()
        setContent {
            val settings by KeyboardPrefs.observe()
            ExpressiveTheme(settings, appUi = true) {
                // «Разрешить микрофон» из панели голосового ввода: системный запрос сразу при открытии
                val micPromptLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
                LaunchedEffect(MicPermissionPrompt.pending) {
                    if (MicPermissionPrompt.pending) {
                        MicPermissionPrompt.pending = false
                        if (!hasMicPermission(this@MainActivity)) micPromptLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
                // новым пользователям — сначала первая настройка: тема, формы, нужные функции
                // 12.2.0 beta 90: the icons, plugins and the rest are read behind a splash, one step at a time, in the same order as before
                val warmUp = remember {
                    listOf<() -> Unit>(
                        { IconStore.ensureLoaded(this@MainActivity) },
                        { AppIcons.repair(this@MainActivity) },
                        { PluginRepository.ensureLoaded(this@MainActivity) },
                        { McpRuntime.startIfEnabled(this@MainActivity) },
                        { EmojiCatalog.warmUp(this@MainActivity) }
                    )
                }
                AppLaunchGate(settings, warmUp) {
                    var onboarding by remember { mutableStateOf(Onboarding.needed(this@MainActivity)) }
                    if (onboarding || Onboarding.replay) OnboardingScreen(settings) {
                        Onboarding.finish(this@MainActivity)
                        onboarding = false
                        Onboarding.replay = false
                    } else SubPageLayer { SettingsScreen(settings) }
                }
            }
        }
    }
}

enum class SettingsPage(val title: String, val subtitle: String, val icon: ImageVector, val shape: ExpressiveShapePreset) {
    HOME("Expressive Keyboard Pro", "", Icons.Rounded.Keyboard, ExpressiveShapePreset.COOKIE_12),
    WHATS_NEW("Новое", "Всё, что появилось в этом обновлении, можно настроить прямо здесь", Icons.Rounded.NewReleases, ExpressiveShapePreset.SUNNY_8),
    THEMES("Темы", "Светлая или тёмная; Minecraft, Samsung, Nothing, стекло; настройки темы и свои темы", Icons.Rounded.Style, ExpressiveShapePreset.FLOWER_6),
    THEME_EDITOR("Редактор темы", "Всё оформление: фон, клавиши, форма, тени, шрифт", Icons.Rounded.Brush, ExpressiveShapePreset.SUNNY_8),
    COLORS("Цвета и фон", "Акцентный цвет, палитра Material You, цвета клавиш, картинка и размытие", Icons.Rounded.ColorLens, ExpressiveShapePreset.FLOWER_6),
    SIZE("Размер и положение", "Высота, ширина, плавающий режим и режим одной руки", Icons.Rounded.Straighten, ExpressiveShapePreset.CLOVER_4),
    KEYS("Клавиши и шрифт", "Ряд цифр, кнопки у пробела, символы при удержании и шрифт", Icons.Rounded.Keyboard, ExpressiveShapePreset.CLOVER_4),
    LAYOUT("Свои места клавиш", "Поменяйте местами любые клавиши: буквы, цифры, пробел, запятую, эмодзи…", Icons.Rounded.SwapHoriz, ExpressiveShapePreset.SUNNY_8),
    LONG_PRESS("Символы при удержании", "Свои символы на любой клавише: ғ на «г», $ на «d»", Icons.Rounded.TouchApp, ExpressiveShapePreset.FLOWER_6),
    ANIMATIONS("Анимации", "Нажатие клавиш, свои анимации, скорость, подсказки и панели", Icons.Rounded.Animation, ExpressiveShapePreset.CLOVER_4),
    AUTO_THEMES("Themes by app and time", "A theme for each app, and day and night themes by time or sunset", Icons.Rounded.DarkMode, ExpressiveShapePreset.FLOWER_6),
    LAYOUT_PROFILES("Layout profiles", "Save size, position, DPI and gaps under a name, switch, and share a profile as a file", Icons.Rounded.Straighten, ExpressiveShapePreset.CLOVER_4),
    TYPING_STATS("Typing stats", "Speed, streaks and most used words, kept on this phone only", Icons.Rounded.BarChart, ExpressiveShapePreset.COOKIE_12),
    DIAGNOSTICS("Diagnostics", "Timings, memory, language packs and the slow-frame log", Icons.Rounded.Speed, ExpressiveShapePreset.CLOVER_4),
    BETA_PROGRAM("Beta program", "Try test versions before everyone else, and leave any time", Icons.Rounded.Bolt, ExpressiveShapePreset.FLOWER_6),
    TOOLBAR("Панель, эмодзи и иконки", "Кнопки панели инструментов, стиль эмодзи, свои иконки", Icons.Rounded.DragIndicator, ExpressiveShapePreset.FLOWER_6),
    LANGUAGES("Языки", "Раскладки, китайский и японский ввод, словари подсказок", Icons.Rounded.Language, ExpressiveShapePreset.COOKIE_12),
    MY_WORDS("Мой словарь", "Добавьте свои слова: с диакритикой, имена, термины", Icons.Rounded.MenuBook, ExpressiveShapePreset.SUNNY_8),
    TYPING("Подсказки и исправления", "Автоисправление, тире, заглавные буквы, ИИ-исправление, инкогнито", Icons.Rounded.Spellcheck, ExpressiveShapePreset.SUNNY_8),
    GESTURES("Жесты и скорость", "Свайп-набор, свайпы по пробелу и ⌫, удержание, парные скобки", Icons.Rounded.Gesture, ExpressiveShapePreset.CLOVER_4),
    CLIPBOARD("Буфер обмена", "История, шаблоны, вставка и ввод", Icons.Rounded.ContentPaste, ExpressiveShapePreset.FLOWER_6),
    FEEDBACK("Вибрация и звук", "Сила, длительность и характер отклика", Icons.Rounded.Vibration, ExpressiveShapePreset.COOKIE_12),
    POWER("Энергосбережение", "Когда включается и что при этом выключается", Icons.Rounded.BatterySaver, ExpressiveShapePreset.CLOVER_4),
    PLUGINS("Плагины и моды", "Скрипты, свои панели и кнопки, рисование поверх клавиатуры, темы", Icons.Rounded.Extension, ExpressiveShapePreset.FLOWER_6),
    MCP("MCP", "AI assistants: PocketLight, PocketKey and the theme editor", Icons.Rounded.SmartToy, ExpressiveShapePreset.SUNNY_8),
    BACKUP("Резервная копия", "Экспорт и импорт настроек, сброс, выученные слова", Icons.Rounded.Backup, ExpressiveShapePreset.CLOVER_4),
    ABOUT("О приложении", "Версия, возможности и лицензии", Icons.Rounded.Info, ExpressiveShapePreset.CIRCLE);

    /** Куда ведёт «Назад»: вложенные страницы — в свой раздел, остальные — на главную. */
    val parent: SettingsPage
        get() = when (this) {
            THEME_EDITOR -> THEMES
            LONG_PRESS -> KEYS
            BETA_PROGRAM -> ABOUT
            else -> HOME
        }
}

internal const val FEATURE_AVAILABLE = com.google.mlkit.genai.common.FeatureStatus.AVAILABLE
internal const val FEATURE_DOWNLOADABLE = com.google.mlkit.genai.common.FeatureStatus.DOWNLOADABLE
internal const val FEATURE_DOWNLOADING = com.google.mlkit.genai.common.FeatureStatus.DOWNLOADING

internal fun isImeEnabled(context: Context): Boolean = runCatching {
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    imm.enabledInputMethodList.any { it.packageName == context.packageName }
}.getOrDefault(false)

internal fun isImeSelected(context: Context): Boolean = runCatching {
    val id = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
    id.substringBefore('/') == context.packageName
}.getOrDefault(false)

internal fun hasMicPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** «Разрешить микрофон» из клавиатуры: открыть настройки и сразу показать системный запрос. */
internal object MicPermissionPrompt {
    var pending by mutableStateOf(false)
}

internal fun importCustomFont(context: Context, uri: Uri): String? = runCatching {
    var name = "CustomFont.ttf"
    context.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: name
    }
    val temp = File(context.cacheDir, "font_check.ttf")
    context.contentResolver.openInputStream(uri)?.use { input -> temp.outputStream().use { input.copyTo(it) } } ?: return null
    if (AndroidTypeface.Builder(temp).build() == null) {
        temp.delete()
        return null
    }
    temp.copyTo(File(context.filesDir, KeyboardPrefs.CUSTOM_FONT_FILENAME), overwrite = true)
    temp.delete()
    name
}.getOrNull()

/** Картинка уменьшается до ~1600 px и пересжимается — клавиатура не держит в памяти 50-мегапиксельное фото. */
internal fun importBackground(context: Context, uri: Uri): Boolean = runCatching {
    val bmp = if (Build.VERSION.SDK_INT >= 28) {
        android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            val edge = max(info.size.width, info.size.height)
            if (edge > 1600) decoder.setTargetSize(
                (info.size.width * (1600f / edge)).toInt().coerceAtLeast(1),
                (info.size.height * (1600f / edge)).toInt().coerceAtLeast(1)
            )
        }
    } else {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        val maxSide = max(bounds.outWidth, bounds.outHeight)
        if (maxSide <= 0) return false
        var sample = 1
        while (maxSide / (sample * 2) >= 1600) sample *= 2
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) } ?: return false
    }
    val file = android.util.AtomicFile(File(context.filesDir, KeyboardPrefs.BG_IMAGE_FILENAME))
    try {
        val stream = file.startWrite()
        try {
            check(bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, stream))
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    } finally {
        bmp.recycle()
    }
    true
}.getOrDefault(false)

/** Settings: an optional wallpaper (static frosted glass) behind the pages; the cards on top turn into glass with it. */
@Composable
fun SettingsScreen(settings: KeyboardSettings) {
    val wallpaper = rememberSettingsWallpaper(settings)
    val liveFile = if (settings.liveSettingsVersion != 0L) LiveWallpaper.file(androidx.compose.ui.platform.LocalContext.current, "settings") else null
    Box(Modifier.fillMaxSize()) {
        if (liveFile != null) {
            LiveWallpaperView(liveFile, settings.liveSettingsVersion, Modifier.fillMaxSize(), scrim = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.32f))
        } else if (wallpaper != null) SettingsWallpaperLayer(wallpaper, Modifier.fillMaxSize())
        CompositionLocalProvider(LocalSettingsGlass provides (wallpaper != null || liveFile != null)) { SettingsScreenBody(settings) }
    }
}

@Composable
private fun SettingsScreenBody(settings: KeyboardSettings) {
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(SettingsPage.HOME) }
    // the keyboard's Resize button asks for a page
    androidx.compose.runtime.LaunchedEffect(SettingsNav.jump) {
        SettingsNav.jump?.let { page = it; SettingsNav.jump = null }
    }
    // M3, классы размера окна: от 840 dp (expanded) — две панели «список — подробности»,
    // слева разделы, справа выбранный; на 600–839 dp — одна панель, но не шире 720 dp (строки не растягиваются)
    val widthDp = LocalConfiguration.current.screenWidthDp
    if (widthDp >= 840) {
        val detail = if (page == SettingsPage.HOME) SettingsPage.THEMES else page
        androidx.activity.compose.BackHandler(enabled = detail.parent != SettingsPage.HOME) { page = detail.parent }
        Row(Modifier.fillMaxSize().background(settingsPageBg())) {
            Box(Modifier.width(if (widthDp >= 1200) 420.dp else 360.dp).fillMaxHeight()) {
                SettingsPageScaffold(SettingsPage.HOME, settings, onNavigate = { page = it }, selected = detail)
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                AnimatedContent(
                    targetState = detail,
                    transitionSpec = { AppTransitions.detail(AppTransitions.norm(settings.animApp)) },
                    contentKey = { hubKey(it) },
                    label = "detailPane"
                ) { p ->
                    Box(pageBlur()) {
                        SettingsPageScaffold(
                            p, settings, onNavigate = { page = it }, showBack = p.parent != SettingsPage.HOME,
                            settled = { transition.currentState == EnterExitState.Visible }
                        )
                    }
                }
            }
        }
        return
    }
    val subPages = LocalSubPageHost.current
    LaunchedEffect(page) { subPages?.closeAll() }
    androidx.activity.compose.BackHandler(enabled = page != SettingsPage.HOME) {
        page = page.parent
    }
    AnimatedContent(
        targetState = page,
        transitionSpec = {
            val forward = initialState == targetState.parent || initialState == SettingsPage.HOME || isHubForward(initialState, targetState)
            AppTransitions.page(AppTransitions.norm(settings.animApp), forward)
        },
        contentKey = { hubKey(it) },
        label = "settingsPage"
    ) { p ->
        Box(Modifier.fillMaxSize().then(pageBlur()).background(settingsPageBg()), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 720.dp)) {
                SettingsPageScaffold(p, settings, onNavigate = { page = it }, settled = { transition.currentState == EnterExitState.Visible })
            }
        }
    }
}

@Composable
internal fun SettingsPageScaffold(
    page: SettingsPage, settings: KeyboardSettings, onNavigate: (SettingsPage) -> Unit,
    selected: SettingsPage? = null, showBack: Boolean = page != SettingsPage.HOME,
    /** 12.1.0 alpha 14: true once the slide of this page has stopped; the body is built after that, so building it cannot stall the slide. */
    settled: (() -> Boolean)? = null
) {
    // the theme editor fills the screen above the real keyboard, without the usual header and long scroll
    if (page == SettingsPage.THEME_EDITOR) {
        ThemeEditorScreen(settings, onNavigate)
        return
    }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val cs = MaterialTheme.colorScheme
    var testText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    // long pages are split into tabs (see SettingsPanels.kt); the open tab is remembered per page
    val tabDefs = remember(page) { PageTabs.of(page) }
    var tabIndex by androidx.compose.runtime.saveable.rememberSaveable(page) { mutableStateOf(0) }
    val tabInfo = remember(tabDefs, tabIndex) { tabDefs?.let { PageTabsInfo(it, tabIndex.coerceIn(0, it.lastIndex), PageTabs.pinned(page)) } }
    val pageScroll = key(page) { rememberScrollState() }
    // 12.2.0 beta 56: on pages with the floating bar the test field opens from the button beside the bar
    var tryOpen by remember(page) { mutableStateOf(false) }
    val tryFocus = remember { FocusRequester() }
    // the sections of the open page (and tab) for the jump bar under the header
    val sections = remember(page, tabIndex) { SectionIndex() }
    CompactSettings.load(LocalContext.current)
    val compactOn = CompactSettings.on
    val accordion = remember(page, tabIndex, compactOn) { if (!compactOn || page in ACCORDION_SKIP) null else SectionAccordion() }
    LaunchedEffect(tabIndex) { pageScroll.animateScrollTo(0) }
    // The page body (often hundreds of items in one column) used to be built in the very first frame of the slide, so
    // opening a page waited for all of it. Now the bar and the slide start at once and the body is built two frames later
    // and fades in. The first screen after launch, and a page restored with its scroll position, are built at once.
    var bodyReady by remember(page) { mutableStateOf(!SettingsNav.warm || pageScroll.value > 0 || MotionBlur.pages) }
    LaunchedEffect(page) {
        if (!bodyReady) {
            withFrameNanos { }
            withFrameNanos { }
            // alpha 14: build the body when the slide has stopped (at most 700 ms), not in the middle of it
            val slideDone = settled
            if (slideDone != null) kotlinx.coroutines.withTimeoutOrNull(700L) {
                androidx.compose.runtime.snapshotFlow { slideDone() }.first { it }
            }
            bodyReady = true
        }
        SettingsNav.warm = true
    }
    val bodyAlpha by animateFloatAsState(if (bodyReady) 1f else 0f, tween(160), label = "bodyReveal")
    val showTest = page in setOf(SettingsPage.SIZE, SettingsPage.KEYS, SettingsPage.LAYOUT, SettingsPage.LANGUAGES,
        SettingsPage.GESTURES, SettingsPage.TYPING, SettingsPage.FEEDBACK) ||
        (page == SettingsPage.COLORS && tabIndex == COLORS_EFFECTS_TAB)
    // every page except Home and About gets the new look, unless it is turned off in Themes -> App (read when a page opens)
    val appContext = LocalContext.current
    val newLook = remember(page) {
        page != SettingsPage.HOME && page != SettingsPage.ABOUT &&
            runCatching { BetaPrefs.prefs(appContext).getBoolean(BetaPrefs.NEW_LOOK, true) }.getOrDefault(true)
    }
    val cardTint = remember(page) { readCardTint(appContext) }
    val clean = newLook && page != SettingsPage.PLUGINS && page != SettingsPage.DIAGNOSTICS && page != SettingsPage.BETA_PROGRAM
    val rise by animateFloatAsState(if (bodyReady) 0f else 1f, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow), label = "bodyRise")
    // 12.1.0 alpha 35: wavy sliders (Diagnostics), read when a page opens
    val effectsOpen = page == SettingsPage.COLORS && tabIndex == COLORS_EFFECTS_TAB
    val wavySliders = BetaPrefs.wavySliders || page in EXPRESSIVE_PAGES || effectsOpen
    val wavePhase = rememberWavePhase(page in EXPRESSIVE_PAGES || effectsOpen)
    // 12.1.0 alpha 31: "Fading top bar" (Themes -> App). The header floats over the page; a page with fixed parts above its scrolling part starts
    // below the header, a page without them (the main menu) scrolls under it.
    val fadeBar = remember(page) { runCatching { BetaPrefs.prefs(appContext).getBoolean(BetaPrefs.FADE_TOP_BAR, true) }.getOrDefault(true) }
    val hubFamily = hubFamilyOf(page)?.takeIf { it.pages.size == 1 }
    val fixedAbove = newLook || showTest || tabInfo != null || page == SettingsPage.ANIMATIONS || hubFamily != null
    // 12.1.0 alpha 35: on phones the main menu draws its own header (the big title and the round search button), see HomeMenu.kt
    val ownHeader = page == SettingsPage.HOME && selected == null
    var headerPx by remember { mutableStateOf(0) }
    val headerDp = with(androidx.compose.ui.platform.LocalDensity.current) { headerPx.toDp() }
    Scaffold(
        // the collapsing bar must not see the scrolling when the compact header is used: it would swallow it
        modifier = if (newLook || fadeBar || ownHeader) Modifier else Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = settingsPageBg(),
        topBar = {
            if (ownHeader) { /* the main menu draws its own header */ }
            else if (fadeBar) { /* the header is drawn over the page below */ }
            else if (newLook) CompactHeader(hubFamily?.title?.text ?: page.title, showBack) { onNavigate(page.parent) }
            else LargeTopAppBar(
                title = { Text(tr(page.title), fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    if (showBack) {
                        FilledTonalIconButton(onClick = { onNavigate(page.parent) }, modifier = Modifier.padding(start = 8.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад"))
                        }
                    }
                },
                colors = TopAppBarDefaults.largeTopAppBarColors(
                    containerColor = settingsPageBg(),
                    scrolledContainerColor = if (LocalSettingsGlass.current) cs.surfaceContainer.copy(alpha = 0.85f) else cs.surfaceContainer
                ),
                scrollBehavior = scrollBehavior
            )
        },
        // a page can pin a bar under its scrolling part (see PinnedBar in SettingsLive.kt); only the bar of this page is shown
        bottomBar = {
            val pinned = SettingsNav.pinned
            if (pinned != null && pinned.first == page) pinned.second()
        }
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(padding).padding(top = if (fadeBar && fixedAbove) headerDp else 0.dp)) {
            if (showTest && (page !in FLOATING_PAGES || tryOpen)) {
                LaunchedEffect(tryOpen) {
                    if (tryOpen) { withFrameNanos { }; runCatching { tryFocus.requestFocus() } }
                }
                PillField(
                    testText, { testText = it }, "Проверьте клавиатуру здесь…", Icons.Rounded.Keyboard,
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(tryFocus),
                    singleLine = false,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
                )
            }
            if (tabInfo != null && page !in FLOATING_PAGES) PageTabBar(tabInfo.tabs, tabInfo.selected, { tabIndex = it }, Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            if (page == SettingsPage.ANIMATIONS && bodyReady) {
                AnimLivePreview(settings, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            // 12.0.0 beta 3: the pages that change the look of the keyboard dock its picture here, outside the scrolling part
            // 12.1.0 beta 92: the Themes page pins a short "Now wearing" strip instead of the big picture
            if (newLook && bodyReady && page == SettingsPage.THEMES) NowWearingStrip(settings, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            else if (newLook && bodyReady && page in DOCK_PAGES) PreviewDock(settings, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            if (newLook && !clean && bodyReady && page !in CONCEPT_PAGES && page != SettingsPage.ANIMATIONS) SectionChips(sections, pageScroll)
            Column(
                modifier = Modifier.fillMaxSize().onPlaced { sections.viewport = it }
                    .verticalScroll(pageScroll).padding(horizontal = 16.dp).navigationBarsPadding()
                    .graphicsLayer {
                        alpha = bodyAlpha
                        if (clean) translationY = rise * 40.dp.toPx()
                    },
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Spacer(Modifier.height(if (fadeBar && !fixedAbove) headerDp + 4.dp else 4.dp))
                if (bodyReady) {
                val expressiveLook = DesignStyle.keepsExpressiveSettings(settings.designStyle) && settings.shapeAmount == ShapeAmount.FULL
                val subLook = remember(page, expressiveLook) { if (page == SettingsPage.HOME) null else SubpageLook(expressiveLook) }
                // every page except Home gets the new look (see SettingsRedesign.kt)
                CompositionLocalProvider(LocalCleanSettings provides clean, LocalWavySliders provides wavySliders, LocalSubpageLook provides subLook, LocalPageTabs provides tabInfo, LocalNewLook provides newLook, LocalSectionIndex provides sections, LocalAccordion provides accordion, LocalCardTint provides cardTint, LocalFlatSections provides (page in FLOATING_PAGES), LocalWavePhase provides wavePhase) {
                    if (page != SettingsPage.HOME && page != SettingsPage.WHATS_NEW && page != SettingsPage.THEMES) PageHeader(page, expressiveLook)
                    if (clean) SettingsHero(page)
                    if (page == SettingsPage.LANGUAGES && (tabInfo?.selected ?: 0) == 0) {
                        val names = Languages.enabled(settings).size
                        BetaHero(uiL("$names active", "Активно: $names"), uiL("Layouts and suggestion dictionaries", "Раскладки и словари подсказок"), Icons.Rounded.Language)
                    }
                    if (page == SettingsPage.GESTURES && (tabInfo?.selected ?: 0) == 0) {
                        BetaHero(
                            if (settings.glideTyping) uiL("Glide on", "Свайп включён") else uiL("Glide off", "Свайп выключен"),
                            uiL("Slide from letter to letter to type", "Ведите от буквы к букве"), Icons.Rounded.Gesture
                        )
                    }
                    when (page) {
                        SettingsPage.HOME -> HomePage(settings, onNavigate, selected)
                        SettingsPage.WHATS_NEW -> WhatsNewPage(onNavigate)
                        SettingsPage.POWER -> PowerPage(settings)
                        SettingsPage.THEMES -> {
                            ThemesPage(settings, onNavigate)
                            MergedTab(tabInfo) { AutoThemesPage(settings) }
                        }
                        SettingsPage.THEME_EDITOR -> Unit // has its own screen, see the top of this function
                        SettingsPage.ANIMATIONS -> AnimationsPage(settings)
                        SettingsPage.AUTO_THEMES -> AutoThemesPage(settings)
                        SettingsPage.LAYOUT_PROFILES -> LayoutProfilesPage()
                        SettingsPage.TYPING_STATS -> TypingStatsPage(settings)
                        SettingsPage.DIAGNOSTICS -> DiagnosticsPage(settings)
                        SettingsPage.BETA_PROGRAM -> BetaProgramPage()
                        SettingsPage.COLORS -> {
                            ColorsPage(settings)
                            MergedTab(tabInfo) { EffectsTab(settings) }
                        }
                        SettingsPage.SIZE -> {
                            KeyboardSizePage(settings)
                            MergedTab(tabInfo) { LayoutProfilesPage() }
                        }
                        SettingsPage.KEYS -> KeysPage(settings, onNavigate)
                        SettingsPage.LAYOUT -> LayoutEditorPage(settings)
                        SettingsPage.LONG_PRESS -> LongPressPage(settings)
                        SettingsPage.TOOLBAR -> {
                            ToolbarPage(settings)
                            IconsPage(settings)
                        }
                        SettingsPage.LANGUAGES -> {
                            LanguagesPage(settings)
                            MergedTab(tabInfo) { MyWordsPage(settings) }
                        }
                        SettingsPage.MY_WORDS -> MyWordsPage(settings)
                        SettingsPage.TYPING -> {
                            TypingPage(settings, SettingsPage.TYPING)
                            MergedTab(tabInfo) { TypingStatsPage(settings) }
                        }
                        SettingsPage.GESTURES -> TypingPage(settings, SettingsPage.GESTURES)
                        SettingsPage.CLIPBOARD -> {
                            ClipboardTabHero(tabInfo?.selected ?: 0)
                            TypingPage(settings, SettingsPage.CLIPBOARD)
                            SnippetsSection()
                            PastingTypingSection()
                        }
                        SettingsPage.FEEDBACK -> FeedbackPage(settings)
                        SettingsPage.PLUGINS -> PluginTrustGate(settings, scrollable = false) { PluginsPage(settings) }
                        SettingsPage.BACKUP -> BackupPage()
                        SettingsPage.MCP -> McpHubPage()
                        SettingsPage.ABOUT -> AboutPage(onNavigate)
                    }
                }
                }
                Spacer(Modifier.height(if (page in FLOATING_PAGES || ownHeader) 120.dp else 24.dp))
            }
        }
        if (page in FLOATING_PAGES && !keyboardUp()) FloatingFrame(tabInfo, { tabIndex = it }, Modifier.align(Alignment.BottomCenter), if (showTest) ({ tryOpen = !tryOpen }) else null)
        // beta 53: the floating dock of the Settings home (phones)
        if (ownHeader) HomeDockBar(pageScroll, { sections.viewport }, Modifier.align(Alignment.BottomCenter))
        if (ownHeader) HomeStatusScrim(Modifier.align(Alignment.TopStart))
        else if (fadeBar) {
            FadingHeader(hubFamily?.title?.text ?: page.title, showBack, cs.surfaceContainer, { headerPx = it }, Modifier.align(Alignment.TopStart)) { onNavigate(page.parent) }
        }
        }
    }
}

/** Set once the first settings screen has been shown; later page changes build their body after the slide starts. */
internal object SettingsNav {
    @Volatile var warm = false

    /** A page the keyboard wants opened. */
    var jump by mutableStateOf<SettingsPage?>(null)

    /** The bar a page pinned under its content (the page it belongs to, and the bar). Set by PinnedBar. */
    var pinned by mutableStateOf<Pair<SettingsPage, @Composable () -> Unit>?>(null)
}

@Composable
internal fun rememberSpec(settings: KeyboardSettings) =
    remember(settings.shapePreset, settings.waveCount, settings.waveAmplitudePercent, settings.shapeAmount) { settings.accentSpec().accent(settings) }

/** Предпросмотр клавиатуры: с выбранной темой — её настоящие клавиши (раньше всегда показывалась стандартная). */
@Composable
internal fun PreviewSection(settings: KeyboardSettings) {
    val dark = keyboardIsDark(settings)
    val plugin = PluginRepository.skinPlugin(settings)
    SettingsSection("Предпросмотр") {
        GroupItem {
            val base = plugin?.skin
            if (plugin != null && base != null) {
                val skin = remember(plugin, settings.skinOptions, settings.userAccent, settings.colorAccentText, settings.keyOpacity, dark) {
                    runCatching { ThemeOptions.build(plugin, base, ThemeOptions.values(settings, plugin.id), settings, dark) }.getOrNull()
                }
                SkinMiniPreview(skin, settings, Modifier.fillMaxWidth().height(170.dp).padding(12.dp), interactive = true)
            } else StylePreview(settings, rememberSpec(settings))
        }
    }
}

// ----------------------------------------------------------------------- главная

@Composable
internal fun HomePage(settings: KeyboardSettings, onNavigate: (SettingsPage) -> Unit, selected: SettingsPage? = null) {
    val context = LocalContext.current
    val focused = LocalWindowInfo.current.isWindowFocused
    var imeEnabled by remember { mutableStateOf(isImeEnabled(context)) }
    var imeSelected by remember { mutableStateOf(isImeSelected(context)) }
    var micGranted by remember { mutableStateOf(hasMicPermission(context)) }
    // окно получает фокус после возврата из системных настроек и после закрытия выбора клавиатуры
    LaunchedEffect(focused) {
        if (focused) {
            imeEnabled = isImeEnabled(context)
            imeSelected = isImeSelected(context)
            micGranted = hasMicPermission(context)
        }
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { micGranted = it }
    // возврат из системных настроек: разрешение могли выдать, а окно об этом ещё не знает
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                imeEnabled = isImeEnabled(context)
                imeSelected = isImeSelected(context)
                micGranted = hasMicPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var editingPins by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // phones: the big title with the round search button (HomeMenu.kt); the two-pane layout keeps the compact search
    if (selected == null) HomeHeader(query) { query = it }
    else ExpandingSearch(query, { query = it }, "Найти настройку: вибрация, шрифт, свайп…")
    val searching = query.isNotBlank()
    if (searching) {
        val found = remember(query) { SettingsSearch.find(query) }
        SettingsSection(tr("Найдено: {0}", found.size)) {
            if (found.isEmpty()) GroupItem { Text(tr("Ничего не нашлось"), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            found.forEach { (title, p) ->
                // найден сам раздел — под заголовком его описание, а не то же название ещё раз
                ActionItem(p.icon, title, if (title == tr(p.title)) tr(p.subtitle) else tr(p.title), onClick = { onNavigate(p) })
            }
        }
    }
    // The normal screen stays composed while the search results are shown (it is only collapsed to nothing), so
    // typing does not tear it down and clearing the search does not rebuild every tile: that rebuild was the lag.
    Column(
        Modifier.collapsedIf(searching).padding(horizontal = if (selected == null) 4.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(if (selected == null) 22.dp else 20.dp)
    ) {
        var i = 0
        // order of the entrance: every block starts a little after the one before, all on one clock
        var ord = 0
        // phones (one pane): pill cards and a soft staggered entrance; the two-pane tablet layout keeps the list
        val grid = selected == null
        val play = remember { !HomeIntro.played }
        val clock = rememberPageIntro(play)
        LaunchedEffect(Unit) { delay(1500); HomeIntro.played = true }
        // beta 53: one icon at a time plays its little move (phones only, while the menu is on screen and not searching)
        LaunchedEffect(grid, focused, searching) {
            if (grid && focused && !searching) {
                delay(2200)
                while (true) {
                    var n = kotlin.random.Random.nextInt(24)
                    if (n == IconPing.current) n = (n + 1) % 24
                    IconPing.current = n
                    delay(1300)
                }
            }
        }
        // a plugin with the settings_layout permission may pin, reorder and hide pages (never Plugins, Backup or About)
        val arranger = PluginSettingsLayout.owner(settings.pluginSettingsLayout)
        val layout = arranger?.settingsLayout
        // read once here: every tile used to watch all settings by itself
        val expressive = DesignStyle.keepsExpressiveSettings(settings.designStyle) && settings.shapeAmount == ShapeAmount.FULL
        // the user's own "Important" slots; while a plugin arranges Settings, the plugin decides
        val whatsNew = SettingsPage.WHATS_NEW
        val showWhatsNew = PluginSettingsLayout.arrange(listOf(whatsNew), layout).isNotEmpty()
        // What's new already has its own card above: a pinned copy would show it twice (still pinned in the editor)
        val pins = if (arranger == null) HomePins.parse(settings.homePins).filter { !(showWhatsNew && it == whatsNew) } else emptyList()
        if (grid) {
            if (showWhatsNew) {
                HomeFeatured(whatsNew, expressive, clock, ord++) { onNavigate(whatsNew) }
                i++
            }
            HomeQuickSwitches(settings, clock, ord)
            ord += 3
        } else SettingsSection(null) {
            AppLanguageItem(settings)
            if (showWhatsNew) CategoryTile(whatsNew, i++, selected = whatsNew == selected, expressive = expressive) { onNavigate(whatsNew) }
        }
        if (!imeEnabled || !imeSelected) HeroCard(
            spec = rememberSpec(settings),
            imeEnabled = imeEnabled,
            imeSelected = imeSelected,
            micGranted = micGranted,
            onEnable = {
                runCatching { context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            },
            onSelect = { (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() },
            onMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
        )
        if (arranger != null) {
            val pinned = PluginSettingsLayout.pinned(layout)
            SettingsSection(tr(arranger.name)) {
                for (p in pinned) CategoryTile(p, i++, selected = p == selected || p == selected?.parent, expressive = expressive) { onNavigate(p) }
                ActionItem(
                    Icons.Rounded.Extension, tr("Settings are arranged by a plugin"), tr("Tap to restore the normal order"),
                    onClick = { KeyboardPrefs.edit(context) { putBoolean("plugin_settings_layout", false) } }
                )
            }
        }
        if (arranger == null) {
            if (editingPins) {
                PinEditor(settings) { editingPins = false }
            } else {
                if (pins.isNotEmpty()) {
                    if (grid) {
                        HomeSectionTitle("Important", clock, ord++)
                        HomeTileGrid(pins, i, expressive, clock, ord, onNavigate)
                        ord += pins.size
                        i += pins.size
                    } else SettingsSection("Important") {
                        for (p in pins) CategoryTile(p, i++, selected = p == selected || p == selected?.parent, expressive = expressive) { onNavigate(p) }
                    }
                }
            }
        }
        if (!editingPins) {
            val looks = PluginSettingsLayout.arrange(
                listOf(SettingsPage.SIZE, SettingsPage.KEYS, SettingsPage.THEMES, SettingsPage.COLORS, SettingsPage.ANIMATIONS), layout
            ).filter { it !in pins }
            if (looks.isNotEmpty()) {
                if (grid) {
                    HomeSectionTitle("Внешний вид", clock, ord++)
                    HomeBentoGrid(looks, i, expressive, clock, ord, onNavigate)
                    ord += looks.size
                    i += looks.size
                } else SettingsSection("Внешний вид") {
                    for (p in looks) {
                        CategoryTile(p, i++, selected = p == selected || p == selected?.parent, expressive = expressive) { onNavigate(p) }
                    }
                }
            }
            val groups = listOf(
                "Ввод" to listOf(SettingsPage.LANGUAGES, SettingsPage.GESTURES, SettingsPage.TYPING, SettingsPage.FEEDBACK),
                "Инструменты" to listOf(SettingsPage.LAYOUT, SettingsPage.TOOLBAR, SettingsPage.CLIPBOARD, SettingsPage.PLUGINS, SettingsPage.MCP),
                "Приложение" to listOf(SettingsPage.POWER, SettingsPage.BACKUP, SettingsPage.DIAGNOSTICS, SettingsPage.ABOUT)
            )
            for ((title, allPages) in groups) {
                val pages = PluginSettingsLayout.arrange(allPages, layout).filter { it !in pins }
                if (pages.isEmpty()) continue
                val showMic = SettingsPage.TOOLBAR in allPages && imeSelected && !micGranted
                if (grid) {
                    HomeSectionTitle(title, clock, ord++)
                    if (title == "Ввод") HomeListGroup(pages, i, expressive, clock, ord, onNavigate)
                    else HomeChipFlow(pages, i, expressive, clock, ord, onNavigate)
                    ord += pages.size
                    i += pages.size
                    if (showMic) HomeWideCard(
                        Icons.Rounded.Mic, tr("Микрофон для голосового ввода"), null, 1, expressive, clock, ord++
                    ) { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                } else SettingsSection(title) {
                    for (p in pages) {
                        val idx = i++
                        CategoryTile(p, idx, selected = p == selected || p == selected?.parent, expressive = expressive) { onNavigate(p) }
                    }
                    if (showMic) {
                        ActionItem(Icons.Rounded.Mic, "Микрофон для голосового ввода", null,
                            onClick = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) })
                    }
                }
            }
            if (arranger == null) HomeWideCard(
                Icons.Rounded.Edit, tr("Arrange important settings"),
                uiL("Pin pages to the top, drag into your order", "Закрепите страницы сверху и расставьте по порядку"),
                3, expressive, clock, ord++
            ) { editingPins = true }
            // on phones the language switcher moved from the top (it was a big card on every visit) to the bottom
            if (grid) SettingsSection(null) { AppLanguageItem(settings) }
            HomeLookSection(settings)
        }
        UpdateCard()
    }
}

@Composable
internal fun AppLanguageItem(settings: KeyboardSettings) {
    val context = LocalContext.current
    ChoiceItemFit(
        Icons.Rounded.Translate, "Язык приложения", null,
        listOf("SYSTEM" to "Как в системе", "ru" to "Русский", "en" to "English"), settings.appLanguage, true
    ) { v -> KeyboardPrefs.edit(context) { putString("app_language", v) } }
}

// ----------------------------------------------------------------------- внешний вид

/** Автор и канал — синие ссылки на Telegram. */
@Composable
internal fun AuthorLine() {
    val context = LocalContext.current
    val blue = androidx.compose.ui.graphics.Color(0xFF2AABEE)
    fun open(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    val label = MaterialTheme.typography.bodyMedium
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // две строки по центру: ник не переносится посреди слова, даже на узком экране и с крупным шрифтом
    @Composable
    fun Link(title: String, handle: String, url: String) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr(title), style = label, color = muted, maxLines = 1, softWrap = false)
            Text(
                "@$handle", style = label, fontWeight = FontWeight.Bold, color = blue, maxLines = 1, softWrap = false,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { open(url) }.padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Link("Автор:", "PythonEather", "https://github.com/PythonEather")
        Link("Канал:", "PythonEather", "https://t.me/PythonEather")
        // MIT: честная ссылка на оригинальный проект
        Text(
            tr("Основано на Expressive Keyboard от kotlalipopus (MIT)"), style = MaterialTheme.typography.bodySmall, color = muted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .clickable { open("https://github.com/kotlalipopus/Expressive-Keyboard") }.padding(horizontal = 6.dp, vertical = 6.dp)
        )
    }
}
