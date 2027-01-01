@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class
)

package com.expressive.keyboard

import androidx.compose.ui.layout.positionInWindow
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
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.zIndex
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.composed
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
import kotlinx.coroutines.CoroutineStart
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
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import androidx.compose.ui.input.pointer.util.VelocityTracker

// ============================================================================
// 8. UI КЛАВИАТУРЫ (MATERIAL 3 EXPRESSIVE ПО МАКЕТУ)
// ============================================================================

/** onBackground(цвет, прозрачная навигация) — фон под системной панелью навигации. */
@Composable
fun KeyboardRoot(
    state: KeyboardState,
    actions: KeyboardActions,
    voice: VoiceInput,
    onBackground: (Color, Boolean) -> Unit,
    onWindowBlur: (Int, Color, Float) -> Unit = { _, _, _ -> },
    /** Плавающая клавиатура: её границы в окне (только там окно ловит касания); null — обычная, внизу. */
    onFloatBounds: (android.graphics.Rect?) -> Unit = {},
    /** Плавающая панель мода: границы клавиатуры и панели в окне (там окно ловит касания); null — панели нет. */
    onScreenRects: (android.graphics.Rect?, android.graphics.Rect?) -> Unit = { _, _ -> }
) {
    val prefs by KeyboardPrefs.observe()
    val base = remember(prefs, PowerState.saver, SimpleMode.active, SimpleMode.material) {
        SimpleMode.apply(prefs.forPower(PowerState.saver))
    }
    // theme editor open: this keyboard shows the draft, in the light or dark version being edited
    val editingTheme = ThemeEditor.live
    val raw = if (!editingTheme) base else base.copy(
        themeMode = if (!ThemeEditor.editDark) "LIGHT" else if (base.themeMode == "AMOLED") "AMOLED" else "DARK",
        designStyle = "CUSTOM"
    )
    val systemDark = isSystemInDarkTheme()
    val dark = when (raw.themeMode) {
        "DARK", "AMOLED" -> true
        "LIGHT" -> false
        else -> systemDark
    }
    val activePlugins = PluginRepository.active
    val scriptSkin = ScriptHost.skinOverride
    // тема с её настройками и в акцентном цвете пользователя; пересчёт — только когда что-то из этого меняется
    val skin = remember(
        activePlugins, scriptSkin, raw.skinPlugin, raw.skinOptions, raw.userAccent, raw.colorAccentText, raw.keyOpacity, raw.liquidGlass,
        raw.canUseLiquidGlass, raw.colorBackground, raw.colorKey, raw.colorKeyText, raw.colorFunc, raw.colorFuncText, dark,
        editingTheme, if (editingTheme) ThemeEditor.json else ""
    ) {
        // 12.0.0 beta 6: the user's own colours win over a layout's colours (the layout adapts instead of overriding)
        if (editingTheme) ThemeEditor.preview(raw)?.adaptTo(raw)
        else PluginRepository.resolvedSkin(raw, dark)?.adaptTo(raw)
    }
    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    // экран мода: плавающая панель не сочетается с плавающей клавиатурой, а на весь экран клавиатура не «плавает»
    // beta 24: a screen that runs in the game Activity is not drawn here (the keyboard window is hidden by Android while the game is up)
    val inGame = ScriptHost.screenInActivity
    val screenMode = ScriptHost.screenMode?.takeUnless { (it == "floating" && raw.floating) || inGame || ScriptHost.screenOverlay }
    val fullscreen = screenMode == "fullscreen"
    val floating = raw.floating && !fullscreen
    val fill = if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth()
    val settings = remember(raw, skin, landscape, configuration.screenHeightDp) {
        val s0 = skin?.applyColors(raw) ?: raw
        val s = if (landscape) s0.forLandscape(configuration.screenHeightDp) else s0
        // плавающая — компактнее: клавиши ниже, без режима одной руки и своей ширины (ширину задаёт окно)
        if (s.floating) s.copy(
            bottomOffsetDp = s.bottomOffsetDp.coerceIn(0f, 4f),
            oneHanded = "OFF", keyboardWidth = 1f
        ) else s
    }
    // own DPI for the keyboard: every dp inside the keyboard is measured with this density, so the layout rescales by itself
    val systemDensity = LocalDensity.current
    val keyboardDensity = if (settings.customDpi > 0) androidx.compose.ui.unit.Density(settings.customDpi / 160f, systemDensity.fontScale) else systemDensity
    CompositionLocalProvider(LocalDensity provides keyboardDensity) {
    ExpressiveTheme(settings) {
        val palette = rememberKeyPalette(settings)
        // tones ("key", "func", "accent") are resolved against the user's palette, so a layout never hides their colours
        val toned = remember(skin, palette) { skin?.resolveTones(palette) }
        val baseFont = LocalKeyFont.current
        val font = remember(baseFont, skin) { skin?.fontFamily(baseFont) ?: baseFont }
        val image = if (settings.hasBackgroundImage) rememberBackgroundBitmap(settings.bgImageVersion) else null
        val density = LocalDensity.current
        SideEffect { PatternTiles.density = density.density }
        val backdrop = remember { Backdrop() }
        var rootSize by remember { mutableStateOf(IntSize.Zero) }
        // настоящее стекло: окно клавиатуры размывает приложение под собой (Android 12+, если система разрешает)
        val blurSupported = rememberWindowBlurSupported()
        // размытие: как в оформлении, или включено/выключено для любой темы
        val wantBlur = when (settings.windowBlur) {
            "ON" -> settings.windowBlurDp
            "OFF" -> null
            else -> skin?.windowBlur?.let { if (raw.windowBlurDp != 32f) raw.windowBlurDp else it }
        }
        // размытие окна плавающей клавиатуре не подходит: окно во весь экран, размылось бы всё приложение
        // то же с экраном мода: окно во весь экран, размылось бы всё приложение
        val blurDp = wantBlur?.takeIf { it > 0f && blurSupported && image == null && !floating && screenMode == null }
        // дымка поверх размытия: у темы своя, иначе — полупрозрачный фон клавиатуры
        val blurTint0 = skin?.blurTint ?: palette.background.copy(alpha = if (palette.background.luminance() < 0.5f) 0.62f else 0.55f)
        // прозрачный фон: сквозь клавиатуру видно приложение, остаются только клавиши
        val bgAlpha = 1f - settings.bgTransparency
        val blurTint = blurTint0.copy(alpha = blurTint0.alpha * bgAlpha)
        val decorated = image != null || skin?.hasBackground == true || blurDp != null || bgAlpha < 0.99f || floating
        LaunchedEffect(palette.background, decorated) { onBackground(palette.background, decorated) }
        // без верхней панели скруглять верх фона нечем: первый ряд клавиш стоял бы впритык
        // к вырезу, и углы выглядели обрезанными — делаем верх листа прямым
        val corner = if (fullscreen) 0f else if (floating) min(skin?.corner ?: 24f, 24f) else if (settings.showHeader) skin?.corner ?: 28f else 0f
        LaunchedEffect(blurDp, blurTint, corner) {
            onWindowBlur(if (blurDp == null) 0 else with(density) { blurDp.dp.roundToPx() }, blurTint, corner)
        }
        // подложку для стекла считаем в фоне и только когда оформление стеклянное (при размытии окна она не нужна)
        // beta 44: the frost switch and radius, and the frosted toolbar / plugin panel, rebuild it too (they were not watched before)
        val glassAll = settings.liquidGlass && settings.canUseLiquidGlass
        val partsFrost = settings.frostToolbar || settings.frostPluginPanel || settings.frostPanels || glassAll
        SideEffect {
            backdrop.frostPanels = settings.frostPanels
            backdrop.glassAll = glassAll
            backdrop.flatGlass = glassAll && settings.flatGlass
            backdrop.softLight = settings.softLight
            backdrop.gpuGlass = settings.blurCfg.gpuGlass
            backdrop.softVideo = settings.liveBgVersion != 0L && bgAlpha > 0.01f
            SoftGlass.wanted = settings.softLight
        }
        // soft light glass: the colour map of whatever is behind the keys
        val softContext = LocalContext.current
        val wallColors = WallpaperSeeds.version
        LaunchedEffect(
            settings.softLight, skin, image, palette, settings.bgDim, settings.photoFrame, settings.bgImageVersion,
            rootSize, blurDp, bgAlpha, wallColors
        ) {
            if (!settings.softLight || rootSize.width == 0 || rootSize.height == 0) {
                backdrop.softMap = null
                return@LaunchedEffect
            }
            // a picture is only the colour source while it shows: not behind window blur or a see-through background
            val picture = bgAlpha > 0.01f && (image != null || (skin?.hasBackground == true && blurDp == null))
            delay(50L)
            backdrop.softMap = withContext(Dispatchers.Default) {
                softColorMap(
                    softContext, rootSize, density, skin, palette.background, image, settings.photoFrame,
                    settings.bgDim, picture, palette.accent
                )
            }
        }
        LaunchedEffect(
            skin, image, palette.background, settings.bgDim, settings.photoFrame, rootSize, blurDp, settings.liquidGlass, settings.canUseLiquidGlass,
            settings.bgFrostStatic, settings.bgBlurDp, partsFrost,
            settings.flatGlass, settings.frostToolbar, settings.frostPluginPanel, settings.frostPanels, settings.blurCfg.gpuGlass
        ) {
            val needsBackdrop = skin != null && (skin.usesGlass || partsFrost) && (blurDp == null || skin.usesLiquid)
            backdrop.overWindowBlur = blurDp != null
            if (skin == null || !needsBackdrop || rootSize.width == 0 || rootSize.height == 0) {
                backdrop.bitmap = null
                return@LaunchedEffect
            }
            // static liquid glass always gets some frost, even if the theme asks for clear glass
            val liquidMin = if (settings.liquidGlass && settings.staticGlassOnly && settings.canUseLiquidGlass) 4f else 0f
            // static frosted glass: the glass containers are frozen at the blur the user chose (a frosted toolbar or panel alone gets a medium one)
            // Android 8-12 Liquid Glass with no frost setting of its own stays at 4 dp, so the bending can be seen
            val onlyGlass = settings.blurCfg.gpuGlass && liquidMin > 0f && !settings.flatGlass && !settings.frostToolbar && !settings.frostPluginPanel && !settings.frostPanels
            val frostMin = if (settings.bgFrostStatic && settings.bgBlurDp > 0.5f) settings.bgBlurDp
            else if (onlyGlass) 4f else if (partsFrost) 12f else 0f
            val minBlur = max(liquidMin, frostMin)
            // beta 8: the picture made last time is used again when nothing it is made from has changed (it was made at every open)
            val cacheKey = listOf(
                skin, image != null, settings.bgImageVersion, palette.background, settings.bgDim, settings.photoFrame,
                rootSize, density.density, minBlur, glassAll
            )
            val hit = BackdropCache.find(cacheKey)
            if (hit != null) {
                backdrop.scale = hit.second
                backdrop.bitmap = hit.first
                return@LaunchedEffect
            }
            // окно раскладывается за несколько кадров: пауза не даёт перерисовывать подложку на каждый промежуточный размер
            delay(50L)
            val (bmp, s) = withContext(Dispatchers.Default) {
                renderBackdrop(rootSize.width, rootSize.height, density, skin, palette.background, image, settings.photoFrame, settings.bgDim, minBlur, vivid = glassAll)
            }
            BackdropCache.put(cacheKey, bmp, s)
            backdrop.scale = s
            backdrop.bitmap = bmp
        }
        val navigation = WindowInsets.navigationBars.union(WindowInsets.tappableElement).union(WindowInsets.captionBar)
        val safeEdges = WindowInsets.displayCutout.union(navigation)
        val bottom = with(density) {
            val usedByButtons = WindowInsets.tappableElement.getBottom(this).toDp()
            val nav = WindowInsets.navigationBars.getBottom(this).toDp()
            val cutout = WindowInsets.displayCutout.getBottom(this).toDp()
            val systemMinimum = maxOf(cutout, usedByButtons, min(nav, 12.dp))
            // Сдвигаем клавиши внутри регулируемого зазора, сохраняя место под системную навигацию.
            val adjustableGap = (settings.bottomOffsetDp - BOTTOM_OFFSET_RANGE.start).dp
            // mod full screen: no keyboard padding, otherwise on the turned canvas it becomes a white strip on one side
            if (fullscreen) 0.dp
            else if (floating) settings.bottomOffsetDp.dp
            else systemMinimum + adjustableGap
        }
        SideEffect { ThemeSound.skin = toned }
        CompositionLocalProvider(LocalSkin provides toned, LocalBackdrop provides backdrop) {
          // landscape full screen: on a portrait display the whole window is drawn on a landscape canvas turned by 90 degrees
          ScreenTurn(if (fullscreen && !landscape) ScriptHost.screenTurn else 0) {
          ScreenFrame(screenMode, ScriptHost.screenPanel, ScriptHost.screenSize, palette, font, corner, onScreenRects) {
          FloatingFrame(floating, settings, safeEdges, palette, corner, onFloatBounds) { keyHeight ->
            Surface(
                modifier = fill,
                shape = if (floating || fullscreen) RectangleShape else RoundedCornerShape(topStart = corner.dp, topEnd = corner.dp),
                // при размытии окна фон рисует само окно (дымка поверх размытия)
                // размытие просили, но система его не даёт — фон «матовый»: почти непрозрачный, а не прозрачный
                color = if (blurDp != null) Color.Transparent
                else palette.background.copy(alpha = palette.background.alpha * if (wantBlur != null && wantBlur > 0f && image == null) max(bgAlpha, 0.92f) else bgAlpha)
            ) {
                Box(
                    fill.onGloballyPositioned {
                        val first = backdrop.coords == null
                        backdrop.coords = it
                        if (first || it.size != rootSize) backdrop.placed.intValue++
                        if (it.size != rootSize) rootSize = it.size
                    }
                ) {
                    if (skin != null && skin.hasBackground && blurDp == null && bgAlpha > 0.01f) {
                        Canvas(Modifier.matchParentSize().graphicsLayer { alpha = bgAlpha }) { drawSkinBackground(skin, size) }
                    }
                    // live wallpaper: a muted looping video; it replaces the photo while it is set
                    val liveFile = if (settings.liveBgVersion != 0L) LiveWallpaper.file(LocalContext.current, "keyboard") else null
                    val frostWanted = liveFile != null && bgAlpha > 0.01f && !fullscreen &&
                        settings.blurCfg.frostKeys && settings.blurCfg.videoDp > 0f
                    if (liveFile != null && bgAlpha > 0.01f) {
                        LiveWallpaperView(
                            liveFile, settings.liveBgVersion,
                            Modifier.matchParentSize().then(
                                if (frostWanted) Modifier.onGloballyPositioned { FrostKeys.origin(it.positionInWindow()) } else Modifier
                            ),
                            frostKeys = frostWanted, alpha = bgAlpha,
                            scrim = palette.background.copy(alpha = settings.bgDim * bgAlpha), blurDp = settings.blurCfg.videoDp, backBlurDp = settings.blurCfg.videoBackDp
                        )
                    }
                    if (image != null && liveFile == null && bgAlpha > 0.01f) {
                        KeyboardPhoto(image, settings, Modifier.matchParentSize(), bgAlpha)
                        if (settings.bgDim > 0f) Box(Modifier.matchParentSize().background(palette.background.copy(alpha = settings.bgDim * bgAlpha)))
                    }
                    if (KeyArt.moving != "NONE" && bgAlpha > 0.01f) {
                        MovingWallpaper(KeyArt.moving, palette.accent, settings.pressAnimation > 0f, Modifier.matchParentSize().graphicsLayer { alpha = bgAlpha })
                    }
                    // фон — до самых краёв экрана, клавиши — в стороне от выреза камеры, боковой панели навигации
                    // и скруглённых углов экрана; отступы одинаковые с обеих сторон, иначе в альбомной одна
                    // половина упиралась в край, а у другой был пустой вырез
                    val side = with(density) {
                        val l = safeEdges.getLeft(this, LayoutDirection.Ltr)
                        val r = safeEdges.getRight(this, LayoutDirection.Ltr)
                        max(max(l, r).toDp(), if (settings.landscape) 20.dp else 0.dp)
                    }
                    Box(
                        fill
                            // плавающая не стоит у края экрана: отступы под панель навигации и вырез ей не нужны
                            .then(
                                if (floating || fullscreen) Modifier
                                else Modifier.padding(horizontal = side)
                            )
                            .padding(bottom = bottom)
                    ) {
                        val screenSettings = remember(settings, keyHeight) {
                            if (settings.keyHeightDp == keyHeight) settings else settings.copy(keyHeightDp = keyHeight)
                        }
                        CompositionLocalProvider(LocalFrostKeys provides frostWanted) {
                            KeyboardScreen(state, actions, voice, screenSettings, palette, font)
                        }
                    }
                    // ободок стеклянного листа: светлая линия по верхнему краю, по скруглениям уходит в ничто
                    skin?.edge?.let { edge ->
                        Canvas(Modifier.matchParentSize()) { drawTopEdge(edge, corner.dp.toPx()) }
                    }
                    // улучшение текста: плашка с индикатором поверх клавиатуры
                    AiGlowOverlay(state.aiBusy, state.aiDone, palette, font)
                }
            }
          }
          }
          }
        }
    }
    }
}

/**
 * Landscape full screen on a portrait display. The window keeps its portrait size, but the content is laid out on a
 * landscape canvas (width and height swapped) and turned by [turn] degrees around the window center.
 * Compose maps touches back through the layer, so the keyboard, panels and mod layers work as usual.
 * With turn = 0 the content is drawn as it is.
 */
@Composable
internal fun ScreenTurn(turn: Int, content: @Composable () -> Unit) {
    // 12.1.0 alpha 33: with turn 0 the content used to be drawn directly, and with a turn inside the Layout below. Compose cannot move a
    // group between the two places, so a game that turned the screen on or off made it build the whole keyboard again (reports: redraws
    // of 433 to 916 ms). Now the Layout is always there, and at turn 0 it passes the constraints on and places the content at the corner.
    val stable = remember { BetaPrefs.stableScreenTurn }
    if (turn == 0 && !stable) {
        content()
        return
    }
    val density = LocalDensity.current
    val conf = LocalConfiguration.current
    val fallbackW = with(density) { conf.screenWidthDp.dp.roundToPx() }
    val fallbackH = with(density) { conf.screenHeightDp.dp.roundToPx() }
    Layout(content = content) { measurables, constraints ->
        if (turn == 0) {
            val straight = measurables.map { it.measure(constraints) }
            val sw = (straight.maxOfOrNull { it.width } ?: 0).coerceIn(constraints.minWidth, constraints.maxWidth)
            val sh = (straight.maxOfOrNull { it.height } ?: 0).coerceIn(constraints.minHeight, constraints.maxHeight)
            return@Layout layout(sw, sh) { straight.forEach { it.place(0, 0) } }
        }
        val w = if (constraints.hasBoundedWidth) constraints.maxWidth else fallbackW
        val h = if (constraints.hasBoundedHeight) constraints.maxHeight else fallbackH
        val placeables = measurables.map { it.measure(Constraints.fixed(h, w)) }
        layout(w, h) {
            placeables.forEach { it.placeWithLayer((w - h) / 2, (h - w) / 2) { rotationZ = turn.toFloat() } }
        }
    }
}

/**
 * Плавающая клавиатура: окно клавиатуры во весь экран и прозрачное, сама клавиатура — карточка, которую
 * таскают за ручку сверху. Касания мимо карточки уходят приложению (границы сообщаются сервису).
 * Положение читается только при раскладке: перетаскивание не перекомпоновывает клавиатуру.
 */
@Composable
internal fun FloatingFrame(
    enabled: Boolean,
    settings: KeyboardSettings,
    safeEdges: WindowInsets,
    palette: KeyPalette,
    cornerDp: Float,
    onBounds: (android.graphics.Rect?) -> Unit,
    content: @Composable (Float) -> Unit
) {
    if (!enabled) {
        LaunchedEffect(Unit) { onBounds(null) }
        content(settings.keyHeightDp)
        return
    }
    val context = LocalContext.current
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(safeEdges)) {
        val density = LocalDensity.current
        val conf = LocalConfiguration.current
        // на случай прошивки, где окно клавиатуры не ограничивает высоту: берём высоту экрана
        val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth.toFloat() else with(density) { conf.screenWidthDp.dp.toPx() }
        val maxH = if (constraints.hasBoundedHeight) constraints.maxHeight.toFloat() else with(density) { conf.screenHeightDp.dp.toPx() }
        // ширину можно тянуть за уголок на ручке: во время жеста — живая, при отпускании сохраняется
        val liveWidth = remember { mutableStateOf(settings.floatWidth) }
        val liveHeight = remember { mutableStateOf(settings.floatKeyHeightDp) }
        LaunchedEffect(settings.floatWidth, settings.floatKeyHeightDp) {
            liveWidth.value = settings.floatWidth
            liveHeight.value = settings.floatKeyHeightDp
        }
        val widthPx = maxW * liveWidth.value
        val kbH = remember { mutableIntStateOf(0) }
        val pos = remember(maxW, maxH) { mutableStateOf<Offset?>(null) }
        // пока тянут уголок: правый и нижний края карточки стоят на месте, растёт она влево-вверх, к пальцу
        val anchorRight = remember { mutableStateOf<Float?>(null) }
        val anchorBottom = remember { mutableStateOf<Float?>(null) }
        val fx = settings.floatX
        val fy = settings.floatY
        fun place(): Offset {
            val width = maxW * liveWidth.value
            val freeX = (maxW - width).coerceAtLeast(0f)
            val freeY = (maxH - kbH.intValue).coerceAtLeast(0f)
            val base = pos.value ?: Offset(freeX * fx, freeY * (1f - fy))
            val p = Offset(anchorRight.value?.let { it - width } ?: base.x, anchorBottom.value?.let { it - kbH.intValue } ?: base.y)
            return Offset(p.x.coerceIn(0f, freeX), p.y.coerceIn(0f, freeY))
        }
        fun save() {
            val p = place()
            val freeX = (maxW * (1f - liveWidth.value)).coerceAtLeast(1f)
            val freeY = (maxH - kbH.intValue).coerceAtLeast(1f)
            KeyboardPrefs.edit(context) {
                putFloat("float_x", (p.x / freeX).coerceIn(0f, 1f))
                putFloat("float_y", (1f - p.y / freeY).coerceIn(0f, 1f))
            }
        }
        val shape = RoundedCornerShape(cornerDp.dp)
        val handleBg = palette.background.copy(alpha = max(palette.background.alpha, 0.94f))
        Column(
            Modifier
                .offset { place().let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }
                .width(with(density) { widthPx.toDp() })
                .onSizeChanged { kbH.intValue = it.height }
                .onGloballyPositioned { c ->
                    val b = c.boundsInWindow()
                    onBounds(android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.roundToInt(), b.bottom.roundToInt()))
                }
                .shadow(10.dp, shape)
                .clip(shape)
        ) {
            Box(
                Modifier.fillMaxWidth().height(26.dp).background(handleBg)
                    .pointerInput(maxW, maxH, widthPx) {
                        detectDragGestures(onDragEnd = { save() }, onDragCancel = { save() }) { change, drag ->
                            change.consume()
                            pos.value = place() + drag
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(width = 44.dp, height = 5.dp).clip(CircleShape).background(palette.onFunc.copy(alpha = 0.45f)))
                // уголок (левый верхний угол карточки): влево — шире, вверх — выше клавиши; размер меняется сразу.
                Box(
                    Modifier.align(Alignment.CenterStart).padding(start = 2.dp).size(width = 36.dp, height = 26.dp)
                        .pointerInput(maxW) {
                            var startW = 0f
                            var startH = 0f
                            var dxSum = 0f
                            var dySum = 0f
                            fun finish() {
                                val p = place()
                                anchorRight.value = null
                                anchorBottom.value = null
                                pos.value = p
                                KeyboardPrefs.edit(context) {
                                    putFloat("float_width", liveWidth.value)
                                    putFloat("float_key_height_dp", liveHeight.value)
                                }
                                save()
                            }
                            detectDragGestures(
                                onDragStart = {
                                    val p = place()
                                    startW = liveWidth.value
                                    startH = liveHeight.value
                                    dxSum = 0f
                                    dySum = 0f
                                    anchorRight.value = p.x + maxW * startW
                                    anchorBottom.value = p.y + kbH.intValue
                                },
                                onDragEnd = { finish() },
                                onDragCancel = { finish() }
                            ) { change, drag ->
                                change.consume()
                                dxSum += drag.x
                                dySum += drag.y
                                liveWidth.value = (startW - dxSum / maxW).coerceIn(0.5f, 1f)
                                // ~4 ряда клавиш: палец вверх на N dp — клавиатура выше примерно на столько же
                                val h = ((startH - dySum / density.density / 4f) * 2f).roundToInt() / 2f
                                liveHeight.value = h.coerceIn(28f, 68f)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.size(22.dp).clip(CircleShape).background(palette.func), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.OpenInFull, tr("Изменить размер"), tint = palette.onFunc, modifier = Modifier.size(14.dp))
                    }
                }
                // вернуть клавиатуру вниз, на обычное место
                Box(
                    Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).size(22.dp).clip(CircleShape).background(palette.func)
                        .clickable { KeyboardPrefs.edit(context) { putBoolean("floating_keyboard", false) } },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.VerticalAlignBottom, tr("Закрепить внизу"), tint = palette.onFunc, modifier = Modifier.size(15.dp))
                }
            }
            content(liveHeight.value)
        }
    }
}

/**
 * Плавающая панель мода (display: "floating"): окно клавиатуры во весь экран и прозрачное, клавиатура стоит внизу как обычно,
 * а панель — карточка, которую таскают за ручку. Касания мимо клавиатуры и карточки уходят приложению
 * (границы сообщаются сервису). Без панели или в другом режиме клавиатура рисуется как обычно.
 */
@Composable
internal fun ScreenFrame(
    mode: String?,
    panel: ScriptPanel?,
    dims: FloatArray?,
    palette: KeyPalette,
    font: FontFamily,
    cornerDp: Float,
    onRects: (android.graphics.Rect?, android.graphics.Rect?) -> Unit,
    content: @Composable () -> Unit
) {
    if (mode != "floating" || panel == null) {
        LaunchedEffect(mode) { onRects(null, null) }
        content()
        return
    }
    val rects = remember { arrayOfNulls<android.graphics.Rect>(2) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val conf = LocalConfiguration.current
        val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth.toFloat() else with(density) { conf.screenWidthDp.dp.toPx() }
        val maxH = if (constraints.hasBoundedHeight) constraints.maxHeight.toFloat() else with(density) { conf.screenHeightDp.dp.toPx() }
        val cardW = with(density) { (dims?.get(0) ?: 320f).dp.toPx() }.coerceAtMost(maxW * 0.96f)
        val cardH = with(density) { (dims?.get(1) ?: 340f).dp.toPx() }.coerceAtMost(maxH * 0.7f)
        var pos by remember(maxW, maxH) { mutableStateOf(Offset((maxW - cardW) / 2f, maxH * 0.12f)) }
        val pill = ScriptHost.screenPill
        // the pill stands right above the keyboard until the user drags it
        var kbTop by remember { mutableFloatStateOf(0f) }
        val context = LocalContext.current
        val owner = ScriptHost.screenOwnerId
        var pillPos by remember(maxW, maxH, owner) {
            mutableStateOf(PillPositions.load(context, "kb:$owner")?.let { Offset(it.x * maxW, it.y * maxH) })
        }
        val shape = RoundedCornerShape(cornerDp.coerceAtLeast(16f).dp)
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().onGloballyPositioned { c ->
                kbTop = c.positionInParent().y
                val b = c.boundsInWindow()
                rects[0] = android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.roundToInt(), b.bottom.roundToInt())
                onRects(rects[0], rects[1])
            }
        ) { content() }
        if (pill) {
            PillWindow(panel, dims, palette, font, maxW, maxH, pillPos, kbTop, { pillPos = it }, { pillPos?.let { PillPositions.save(context, "kb:$owner", Offset(it.x / maxW, it.y / maxH)) } }) { r ->
                rects[1] = r
                onRects(rects[0], rects[1])
            }
        } else Column(
            Modifier
                .offset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()) }
                .size(with(density) { cardW.toDp() }, with(density) { cardH.toDp() })
                .onGloballyPositioned { c ->
                    val b = c.boundsInWindow()
                    rects[1] = android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.roundToInt(), b.bottom.roundToInt())
                    onRects(rects[0], rects[1])
                }
                .shadow(10.dp, shape)
                .clip(shape)
                .background(palette.background.copy(alpha = max(palette.background.alpha, 0.96f)))
        ) {
            Row(
                Modifier.fillMaxWidth().height(34.dp)
                    .pointerInput(maxW, maxH, cardW, cardH) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            pos = Offset(
                                (pos.x + drag.x).coerceIn(0f, (maxW - cardW).coerceAtLeast(0f)),
                                (pos.y + drag.y).coerceIn(0f, (maxH - cardH).coerceAtLeast(0f))
                            )
                        }
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.width(12.dp))
                Text(
                    tr(panel.title), Modifier.weight(1f), color = palette.onFunc, fontSize = 13.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Box(Modifier.size(34.dp).clickable { ScriptHost.closeScreen() }, contentAlignment = Alignment.Center) {
                    Text("✕", color = palette.onFunc, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
            ScriptPanelView(panel, palette, font, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

/**
 * The pill: a small floating panel without a title row or ✕. Dragging moves it, a quick sideways flick dismisses it.
 * The gesture is read before the panel's own content gets it, so a plugin cannot block it.
 */
@Composable
private fun PillWindow(
    panel: ScriptPanel,
    dims: FloatArray?,
    palette: KeyPalette,
    font: FontFamily,
    maxW: Float,
    maxH: Float,
    dragged: Offset?,
    kbTop: Float,
    onMove: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onRect: (android.graphics.Rect) -> Unit
) {
    val density = LocalDensity.current
    val width by animateDpAsState((dims?.get(0) ?: 320f).dp, spring(dampingRatio = 0.8f, stiffness = 500f), label = "pillW")
    val height by animateDpAsState((dims?.get(1) ?: 64f).dp, spring(dampingRatio = 0.8f, stiffness = 500f), label = "pillH")
    val w = with(density) { width.toPx() }.coerceAtMost(maxW * 0.96f)
    val h = with(density) { height.toPx() }.coerceAtMost(maxH * 0.5f)
    // anchored to the keyboard's top edge, so a bigger pill grows upwards
    val gapPx = with(density) { 8.dp.toPx() }
    val x = (dragged?.x ?: ((maxW - w) / 2f)).coerceIn(0f, (maxW - w).coerceAtLeast(0f))
    val y = (dragged?.y ?: (kbTop - h - gapPx)).coerceIn(0f, (maxH - h).coerceAtLeast(0f))
    val at by rememberUpdatedState(Offset(x, y))
    val box by rememberUpdatedState(Offset(w, h))
    val move by rememberUpdatedState(onMove)
    val end by rememberUpdatedState(onDragEnd)
    PillBody(
        panel, palette, font,
        Modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .size(with(density) { w.toDp() }, with(density) { h.toDp() })
            .onGloballyPositioned { c ->
                val b = c.boundsInWindow()
                onRect(android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.roundToInt(), b.bottom.roundToInt()))
            },
        Modifier
            .pointerInput(maxW, maxH) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val velocity = VelocityTracker()
                    var total = Offset.Zero
                    var here = at
                    var dragging = false
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        // positions are local to a box that moves, so add up the changes instead
                        val step = change.positionChange()
                        total += step
                        velocity.addPosition(change.uptimeMillis, total)
                        if (!change.pressed) {
                            if (dragging) change.consume()
                            break
                        }
                        if (!dragging && total.getDistance() > viewConfiguration.touchSlop) dragging = true
                        if (dragging) {
                            here = Offset(
                                (here.x + step.x).coerceIn(0f, (maxW - box.x).coerceAtLeast(0f)),
                                (here.y + step.y).coerceIn(0f, (maxH - box.y).coerceAtLeast(0f))
                            )
                            move(here)
                            change.consume()
                        }
                    }
                    val v = velocity.calculateVelocity()
                    if (dragging) end()
                    if (dragging && abs(v.x) > 900.dp.toPx() && abs(v.x) > abs(v.y) * 1.5f) ScriptHost.leaveScreen("dismissed")
                }
            }
    )
}

/** The pill itself: entry and exit animation, timeout, background and content. Where it stands is up to the caller. */
@Composable
internal fun PillBody(
    panel: ScriptPanel,
    palette: KeyPalette,
    font: FontFamily,
    placement: Modifier,
    gestures: Modifier
) {
    // 0 = gone, 1 = fully there
    val shown = remember { Animatable(0f) }
    val leaving = ScriptHost.screenLeaving
    val style = if (leaving == null) ScriptHost.screenAnimIn else ScriptHost.screenAnimOut
    LaunchedEffect(leaving) {
        val target = if (leaving == null) 1f else 0f
        when (style) {
            "none" -> shown.snapTo(target)
            "spring" -> shown.animateTo(target, spring(dampingRatio = if (leaving == null) 0.6f else 1f, stiffness = 400f))
            else -> shown.animateTo(target, tween(220))
        }
        if (leaving != null) ScriptHost.closeScreen(leaving)
    }
    LaunchedEffect(ScriptHost.screenSerial) {
        val wait = ScriptHost.screenTimeout
        if (wait > 0) {
            delay(wait)
            ScriptHost.leaveScreen("timeout")
        }
    }
    val shape = RoundedCornerShape(50)
    Box(
        placement
            .graphicsLayer {
                val p = shown.value
                alpha = p.coerceIn(0f, 1f)
                if (style == "slide") translationY = (1f - p) * size.height
                if (style == "spring" || style == "grow") {
                    val k = 0.4f + 0.6f * p
                    scaleX = k
                    scaleY = k
                }
            }
            .shadow(10.dp, shape)
            .clip(shape)
            .background(palette.background.copy(alpha = max(palette.background.alpha, 0.96f)))
            .then(gestures),
        contentAlignment = Alignment.Center
    ) {
        ScriptPanelView(panel, palette, font, Modifier.fillMaxWidth().padding(horizontal = 8.dp))
    }
}

/** Панель мода на весь экран (display: "fullscreen" и panel в kb.screenOpen): над клавишами, если они есть. */
@Composable
internal fun ScreenPanelLayer(keysPx: Int, palette: KeyPalette, font: FontFamily) {
    val panel = ScriptHost.screenPanel ?: return
    val bottom = with(LocalDensity.current) { keysPx.toDp() }
    ScriptPanelView(panel, palette, font, Modifier.fillMaxSize().padding(top = 44.dp, bottom = bottom))
}

/** ✕ экрана мода: есть всегда, мод его не убирает. Если касания перехвачены, ✕ уже есть у их слоя — он закрывает и экран. */
@Composable
internal fun BoxScope.ScreenExitButton() {
    if (BuildConfig.PLAYER || ScriptHost.touchCapture) return   // a game app closes with Back
    val corner = when (ScriptHost.screenExit) {
        "topStart" -> Alignment.TopStart
        "bottomEnd" -> Alignment.BottomEnd
        "bottomStart" -> Alignment.BottomStart
        else -> Alignment.TopEnd
    }
    Box(
        Modifier.align(corner).padding(6.dp).size(34.dp).clip(CircleShape).background(Color(0x99000000))
            .clickable { ScriptHost.closeScreen() },
        contentAlignment = Alignment.Center
    ) { Text("✕", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
}

@Composable
internal fun KeyboardScreen(
    state: KeyboardState,
    actions: KeyboardActions,
    voice: VoiceInput,
    settings: KeyboardSettings,
    palette: KeyPalette,
    font: FontFamily
) {
    val popup = remember { PopupController() }
    val glide = remember { GlideController() }
    val layer = remember { CoordsHolder() }
    val panelTr = remember(settings.animPanel, settings.animPanelCfg) { Transitions.panel(settings) }
    // появление клавиатуры при открытии окна: прогресс 0 → 1, играет заново на каждый показ
    val openTr = remember(settings.animOpen, settings.animOpenCfg) { Transitions.open(settings) }
    val openFlair = remember(openTr.style) { Flair.get(openTr.style) }
    val panelFlair = remember(panelTr.style) { Flair.get(panelTr.style) }
    val openCur by rememberUpdatedState(openTr)
    val openSpeed by rememberUpdatedState(settings.animSpeed)
    val openProgress = remember { Animatable(1f) }
    var openPlayed by remember { mutableIntStateOf(0) }
    LaunchedEffect(state.showTick) {
        val tr = openCur
        openPlayed = state.showTick
        if (state.showTick == 0 || tr.style == "NONE") {
            openProgress.snapTo(1f)
            return@LaunchedEffect
        }
        openProgress.snapTo(0f)
        // beta 91: the spring is timed by the clock, so a slow first frame (keys composed and measured) used to eat the start of
        // the animation. Two frames pass with the keyboard still hidden, then the movement starts.
        // 12.2.0 beta 103: and it stays hidden while frames are still slow (at most 6 more), so the movement does not start inside a stall.
        withFrameNanos { }
        var last = withFrameNanos { it }
        for (i in 0 until 6) {
            val now = withFrameNanos { it }
            val smooth = now - last < 34_000_000L
            last = now
            if (smooth) break
        }
        val k = openSpeed
        if (tr.style == "FADE") openProgress.animateTo(1f, tween((tr.enterMs / k).toInt()))
        else openProgress.animateTo(1f, spring(dampingRatio = tr.damping, stiffness = tr.stiffness * k * k))
    }
    val spec = remember(settings.shapePreset, settings.waveCount, settings.waveAmplitudePercent, settings.shapeAmount) { settings.accentSpec().accent(settings) }
    // the letter popup may have its own shape (Keys and font > Button shape)
    val popupSpec = remember(settings.popupShapePreset, spec) {
        if (settings.popupShapePreset.isEmpty()) spec else WavySpec.of(ExpressiveShapePreset.fromId(settings.popupShapePreset))
    }
    val panel = state.panel
    LaunchedEffect(panel) { if (panel != ActivePanel.KEYBOARD) KeyEdit.off() }
    val lang = remember(state.language, settings.langLayouts, Languages.extra) {
        Languages.applyUserLayouts(settings.langLayouts)
        Languages.withUser(state.language)
    }
    // The letter layout sets the height; symbol rows share that space.
    val letters = if (state.numberPad) 4 else lang.rows.size + 1
    val numbers = settings.showNumberRow && !state.numberPad
    // свой полный макет текстом сам задаёт число и высоту рядов
    val fullSize = remember(settings.userLayouts, lang, settings.numberRowScale) {
        FullLayouts.size(settings.userLayoutMap[FullLayouts.id(KeyboardLayouts.userLayoutId(lang, 0))], settings.numberRowScale)
    }
    val useFull = fullSize != null && !state.numberPad
    val rowWeight = if (useFull) fullSize!!.first else letters + if (numbers) settings.numberRowScale else 0f
    val rowGaps = if (useFull) fullSize!!.second - 1 else letters - if (numbers) 0 else 1
    val bodyHeight = (settings.keyHeightDp * rowWeight + settings.rowSpacingDp * rowGaps).dp
    val trailColor = LocalSkin.current?.trail ?: palette.accent.copy(alpha = 0.85f)
    val density = LocalDensity.current
    val edgeContext = LocalContext.current
    SideEffect {
        // beta 25: while the game screen runs in its Activity, its canvas is the geometry (GameActivity puts the keyboard's back when it ends)
        if (!ScriptHost.screenInActivity) {
            KeyboardGeometry.layer = layer
            KeyboardGeometry.density = density
        }
        KeyboardGeometry.actions = actions
        KeyboardGeometry.palette = palette
        PillOverlay.palette = palette
        PillOverlay.font = font
    }
    DisposableEffect(layer) {
        onDispose { if (KeyboardGeometry.layer === layer) KeyboardGeometry.layer = null }
    }
    val gap = if (settings.landscape) 4.dp else 8.dp
    // экран мода на весь экран: слой мода занимает окно, клавиши (если нужны) прижаты к низу
    val inGame = ScriptHost.screenInActivity
    val fullscreen = ScriptHost.screenMode == "fullscreen" && !inGame
    val showKeys = !fullscreen || ScriptHost.screenKeys
    var keysPx by remember { mutableIntStateOf(0) }

    Box(
        (if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth()).onGloballyPositioned { layer.coords = it }
            .then(if (ModFx.wantsPointer) Modifier.modPointerWatch() else Modifier)
            .then(
                if (openTr.style == "NONE") Modifier else Modifier.graphicsLayer {
                    // пока эффект не начался, но окно уже показалось, держим клавиатуру на нуле: без вспышки целиком
                    val p = if (state.showTick != openPlayed) 0f else openProgress.value
                    // iOS: the keyboard is not faded in slowly, it rises from the bottom almost at full strength
                    // beta 91: fade each draw call, not an offscreen picture of the whole keyboard (costly on a weak GPU)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = (if (openTr.style == "IOS") p * 3f else p).coerceIn(0f, 1f)
                    when (openTr.style) {
                        "SCALE" -> {
                            val sc = openTr.scaleFrom + (1f - openTr.scaleFrom) * p
                            scaleX = sc
                            scaleY = sc
                            transformOrigin = TransformOrigin(0.5f, 1f)
                        }
                        "SLIDE", "IOS" -> translationY = (1f - p) * openTr.slideIn * size.height
                        "HYPEROS3" -> {
                            val sc = openTr.scaleFrom + (1f - openTr.scaleFrom) * p
                            scaleX = sc
                            scaleY = sc
                            transformOrigin = TransformOrigin(0.5f, 1f)
                            translationY = (1f - p) * openTr.slideIn * size.height
                        }
                        // beta 90: the 30 Flair styles
                        else -> openFlair?.let { applyFlair(it, p) }
                    }
                }
            )
    ) {
        // слой мода под клавишами — первым, чтобы клавиши легли поверх (beta 24: не пока игра в своём окне, иначе слои рисовались бы дважды)
        if (!inGame) ScriptBackgroundLayer()
        // 12.2.0 beta 20: the ambient glow lies under the keys, over the mod's background layer
        AmbientGlowLayer(settings, palette)
        GlassMergeLayer(
            settings.glassMerge && LocalSkin.current?.usesGlass == true,
            palette.background,
            settings.cornerRadiusDp
        )
        if (showKeys) Column(
            modifier = Modifier.fillMaxWidth()
                .then(if (fullscreen) Modifier.align(Alignment.BottomCenter).onSizeChanged { keysPx = it.height } else Modifier)
                .then(if (ModFx.layerActive) Modifier.modKeyboardLayer() else Modifier)
                // over a video wallpaper the window is redrawn for every video frame: keep the keys as one finished picture,
                // so a frame costs one image and not every shadow and fill of every key
                // glass keys too: an animation above them then does not draw every key again
                .then(
                    if (settings.liveBgVersion != 0L || LocalSkin.current?.usesGlass == true) Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    else Modifier
                )
                .edgeSwipeOneHand(settings, edgeContext, panel == ActivePanel.KEYBOARD && !settings.landscape)
                .padding(horizontal = settings.sidePaddingDp.dp, vertical = gap),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            if (settings.editBar && !settings.landscape) EditBar(state, actions, palette)
            // the rows of the toolbar: the pinned tool pill, or the header with the toolbar; with the top bar on they lie on its backdrop
            val toolbarRows: @Composable () -> Unit = {
                if (state.voiceBar != VoiceBarPhase.OFF && panel == ActivePanel.KEYBOARD) {
                    VoiceBarStrip(state, actions, voice, settings, palette, font)
                } else {
                // закреплённая панель функций — одна: если строку инструментов открыли в заголовке, вторая не нужна
                if (settings.pinnedTools && panel == ActivePanel.KEYBOARD && !state.toolbarOpen) {
                    Box(Modifier.fillMaxWidth().height((if (settings.landscape) settings.headerHeightDp - 8f else settings.headerHeightDp).dp), contentAlignment = Alignment.Center) {
                        ToolbarPill(state, actions, settings, palette)
                    }
                }
                // верхнюю панель можно убрать совсем; в панелях она остаётся ради кнопки «назад»,
                // а панель инструментов показывается, если её открыли вручную
                if (settings.showHeader || panel != ActivePanel.KEYBOARD || state.toolbarOpen) {
                    HeaderBar(state, actions, settings, palette, font, spec)
                }
                }
            }
            // just-copied offer in its own row above the toolbar, so the toolbar and the suggestions stay where they are
            // alpha 13: with the top bar on (picture or theme) its backdrop runs from the top edge behind the toolbar rows, the offer shows in its first row
            if (settings.topBarMode != TopBarMode.PLAIN && panel == ActivePanel.KEYBOARD && !state.toolbarOpen) {
                TopBarBlock(
                    settings, state.clipOffer, state.clipOfferSecret, actions, palette, font,
                    sidePad = settings.sidePaddingDp.dp, gap = gap, extendUp = !(settings.editBar && !settings.landscape),
                    content = toolbarRows
                )
            } else {
                if (settings.clipOfferTop && panel == ActivePanel.KEYBOARD && !state.toolbarOpen) {
                    ClipOfferTop(state.clipOffer, state.clipOfferSecret, actions, palette, font, BetaPrefs.clipOfferReserve, BetaPrefs.clipOfferSlide)
                }
                toolbarRows()
            }
            if (panel == ActivePanel.TRANSLATE) TranslatorBar(state, actions, settings, palette, font)
            if (panel == ActivePanel.EMOJI_SEARCH) EmojiSearchBar(state, actions, settings, palette, font)
            if (panel == ActivePanel.GIF_SEARCH) GifSearchBar(state, actions, palette, font)
            if (panel == ActivePanel.AI_WRITE || panel == ActivePanel.AI_PROMPT) AiWriteBar(state, actions, palette, font)
            if (panel == ActivePanel.SCRIPT_INPUT) ScriptInputBar(actions, palette, font)
            Box(Modifier.fillMaxWidth().height(bodyHeight)) {
                val body = if (panel == ActivePanel.TRANSLATE || panel == ActivePanel.EMOJI_SEARCH || panel == ActivePanel.GIF_SEARCH ||
                    panel == ActivePanel.AI_WRITE || panel == ActivePanel.AI_PROMPT || panel == ActivePanel.SCRIPT_INPUT) {
                    ActivePanel.KEYBOARD
                } else panel
                if (settings.panelAnimations && panelTr.style != "NONE") {
                    val k = settings.animSpeed
                    AnimatedContent(
                        targetState = body,
                        transitionSpec = {
                            // панель сменилась, пока клавиатура была скрыта: при появлении — сразу, без проявления
                            if (state.instantUi) EnterTransition.None togetherWith ExitTransition.None
                            // beta 90: a Flair style moves the pictures itself (FlairPanel); closing a panel keeps the panel above the keys
                            // beta 91: every style moves its own layer (FlairPanel or ClassicPanel). A panel closing back to the keys leaves
                            // over them, and the key grid, the heaviest thing to build, is simply there.
                            else ContentTransform(
                                EnterTransition.None, ExitTransition.None,
                                targetContentZIndex = if (targetState == ActivePanel.KEYBOARD && initialState != ActivePanel.KEYBOARD) -1f else 0f,
                                // beta 46: a panel growing out of a button draws over the toolbar above it, so nothing may clip it to the panel's size
                                sizeTransform = if (panelFlair != null && PanelMorph.wants(panelFlair)) null else SizeTransform()
                            )
                        },
                        label = "body"
                    ) { target ->
                        PanelBlur {
                        if (panelFlair != null) {
                            FlairPanel(
                                panelFlair, this.transition, panelTr, k, target == ActivePanel.KEYBOARD,
                                // beta 47: the six button-growing styles: the panel grows out of the button that opened it (null keeps the style's own
                                // movement), the keys fade under it, and nothing of this runs while the keyboard was hidden
                                morphOn = PanelMorph.wants(panelFlair) && !state.instantUi,
                                // beta 50: asked again at every frame, so the panel goes to where its button is now, or fades when there is none
                                morph = if (state.instantUi || !PanelMorph.wants(panelFlair)) null else ({ PanelMorph.get(target) }),
                                accent = palette.accent
                            ) {
                                PanelBody(target, state, lang, actions, voice, settings, palette, font, spec, popup, layer, glide)
                            }
                        } else ClassicPanel(panelTr, this.transition, k, target == ActivePanel.KEYBOARD, state.instantUi) {
                            PanelBody(target, state, lang, actions, voice, settings, palette, font, spec, popup, layer, glide)
                        }
                        }
                    }
                } else {
                    PanelBody(body, state, lang, actions, voice, settings, palette, font, spec, popup, layer, glide)
                }
            }
        }
        GlideTrailLayer(glide, trailColor, settings.glideTrail)
        DynamicShadowEffect(settings.dynamicShadow)
        PressHighlightEffect(settings.pressHighlight)
        KeyPushEffect(settings)
        ButtonWashEffect(settings)
        ShockwaveEffect(settings)
        TiltParallaxEffect(settings)
        ShockwaveLayer(settings.shockwave && settings.shockwaveRing, palette.accent)
        // the typing glow belongs to the typing keys: it is not drawn over the clipboard, emoji, GIF, voice and plugin panels
        val glowPanel = panel != ActivePanel.CLIPBOARD && panel != ActivePanel.EMOJI && panel != ActivePanel.GIF && panel != ActivePanel.TEXT_EDIT &&
            panel != ActivePanel.TEXT_STYLE && panel != ActivePanel.VOICE && panel != ActivePanel.PLUGINS
        if (glowPanel) TypingGlowLayer(settings, palette.accent)
        if (!inGame) ScriptOverlayLayer()
        if (fullscreen) {
            ScreenPanelLayer(if (showKeys) keysPx else 0, palette, font)
            ScreenExitButton()
        }
        PopupLayer(popup, palette, font, popupSpec.decor(settings), settings.animPopup, settings.animSpeed, settings.popupStyle)
        if (!inGame) {
            ScriptFrameTicker()
            ModFxTicker()
        }
        SecurityIndicatorLayer(settings, palette)
    }
}

@Composable
internal fun PanelBody(
    target: ActivePanel,
    state: KeyboardState,
    lang: KeyboardLanguage,
    actions: KeyboardActions,
    voice: VoiceInput,
    settings: KeyboardSettings,
    palette: KeyPalette,
    font: FontFamily,
    spec: WavySpec,
    popup: PopupController,
    layer: CoordsHolder,
    glide: GlideController
) {
    when (target) {
        ActivePanel.EMOJI -> EmojiPanel(state.emojiRecents, actions, settings, palette, font)
        ActivePanel.GIF -> GifPanel(state, actions, settings, palette, font)
        ActivePanel.CLIPBOARD -> ClipboardPanel(state, actions, palette, font)
        ActivePanel.TEXT_EDIT -> TextEditPanel(state, actions, palette, font)
        ActivePanel.TEXT_STYLE -> TextStylePanel(state, actions, palette, font)
        ActivePanel.VOICE -> VoicePanel(state, actions, voice, palette, font, spec, settings)
        ActivePanel.PLUGINS -> PluginTrustGate(settings, scrollable = true) { PluginsPanel(state, actions, palette, font) }
        else -> KeyArea(state, lang, actions, settings, palette, font, popup, layer, glide)
    }
}

/** Режим одной руки: клавиатура сжимается к краю, на свободном месте — кнопки «перенести» и «развернуть». */
@Composable
internal fun KeyArea(
    state: KeyboardState,
    lang: KeyboardLanguage,
    actions: KeyboardActions,
    settings: KeyboardSettings,
    palette: KeyPalette,
    font: FontFamily,
    popup: PopupController,
    layer: CoordsHolder,
    glide: GlideController
) {
    val mode = settings.oneHanded
    if (mode != "LEFT" && mode != "RIGHT") {
        // своя ширина (на планшете клавиши во всю ширину слишком длинные) — клавиши по центру
        if (settings.keyboardWidth < 0.99f) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth(settings.keyboardWidth)) { KeyGrid(state, lang, actions, settings, palette, font, popup, layer, glide) }
            }
        } else KeyGrid(state, lang, actions, settings, palette, font, popup, layer, glide)
        return
    }
    val context = LocalContext.current
    val w = settings.oneHandedWidth
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (mode == "RIGHT") OneHandRail(Modifier.weight(1f - w), palette, mode, context)
        Box(Modifier.weight(w).fillMaxHeight()) { KeyGrid(state, lang, actions, settings, palette, font, popup, layer, glide) }
        if (mode == "LEFT") OneHandRail(Modifier.weight(1f - w), palette, mode, context)
    }
}

@Composable
internal fun OneHandRail(modifier: Modifier, palette: KeyPalette, mode: String, context: Context) {
    Column(
        modifier.fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(16.dp)).glassFill(palette.func, RoundedCornerShape(16.dp))
                .clickable { KeyboardPrefs.edit(context) { putString("one_handed", if (mode == "LEFT") "RIGHT" else "LEFT") } },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.SwapHoriz, "Перенести", tint = palette.onFunc) }
        Box(
            Modifier.size(44.dp).clip(CircleShape).glassFill(palette.accentSoft, CircleShape)
                .clickable { KeyboardPrefs.edit(context) { putString("one_handed", "OFF") } },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.OpenInFull, "Развернуть", tint = palette.onAccentSoft) }
    }
}

@Composable
internal fun KeyGrid(
    state: KeyboardState,
    lang: KeyboardLanguage,
    actions: KeyboardActions,
    settings: KeyboardSettings,
    palette: KeyPalette,
    font: FontFamily,
    popup: PopupController,
    layer: CoordsHolder,
    glide: GlideController
) {
    DeepProfile.composed(DeepProfile.KEY_GRID)
    val artContext = LocalContext.current
    LaunchedEffect(Unit) { KeyArt.load(artContext); KeySoundFx.load(artContext) }
    val artFrame = remember { ArtFrame() }
    val page = state.symbolsPage
    val shift = state.shift
    val enter = state.enterAction
    val pluginLayouts = PluginRepository.layouts
    // alpha 10: read here once, not in every key (each key used to subscribe to the same state on its own)
    val activePlugins = PluginRepository.active
    val scriptLayouts = ScriptHost.layoutOverrides
    val editingTheme = ThemeEditor.live
    val langLabels = remember(settings.languages, Languages.extra) { Languages.enabled(settings).map { it.label } }
    val split = !settings.floating && settings.landscape && settings.landscapeSplit
    val letterRows = remember(
        lang, lang.rows, page, settings.showNumberRow, settings.showGlobeKey, settings.showEmojiKey, settings.punctuationKeys,
        settings.spaceLeftKey, settings.spaceRightKey, langLabels, pluginLayouts, scriptLayouts, settings.userLayouts,
        settings.emojiKeyWidth, settings.emojiKeyPos
    ) {
        KeyboardLayouts.rows(
            lang, page, settings.showNumberRow, settings.showGlobeKey, settings.showEmojiKey, settings.punctuationKeys,
            langLabels, settings.spaceLeftKey, settings.spaceRightKey, settings.userLayoutMap,
            settings.emojiKeyWidth, settings.emojiKeyPos
        )
    }
    val padRows = remember(state.phoneField) { KeyboardLayouts.numberPad(state.phoneField) }
    val baseRows = if (state.numberPad) padRows else letterRows
    // own key sizes, and editing them on the keyboard itself
    val layoutId = KeyboardLayouts.userLayoutId(lang, page)
    val saved = remember(settings.userLayouts, layoutId) { KeySizes.parse(settings.userLayoutMap[KeySizes.PREFIX + layoutId]) }
    val draft = KeyEdit.draft
    val sizes = if (draft != null && draft.first == layoutId) draft.second else saved
    val sized = remember(baseRows, sizes, state.numberPad) { if (state.numberPad) baseRows else KeySizes.apply(baseRows, sizes) }
    val rows = remember(sized, split) { if (split) KeyboardLayouts.split(sized) else sized }
    val editingKeys = KeyEdit.on && !state.numberPad && !split && !editingTheme
    val keyIds = if (editingKeys) remember(baseRows) { KeySizes.ids(baseRows) } else null
    LaunchedEffect(settings.userLayouts) { KeyEdit.draft = null }
    val editEnter = animateFloatAsState(if (editingKeys) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 420f), label = "keyEditIn")
    val wiggle: State<Float>? = if (editingKeys && settings.panelAnimations) {
        rememberInfiniteTransition(label = "keyWiggle").animateFloat(0f, 1f, infiniteRepeatable(tween(520, easing = LinearEasing)), label = "keyWigglePhase")
    } else null
    val editContext = LocalContext.current
    // удержание как в Gboard: символ с того же места на странице «?123»
    val holdSymbols = remember(lang, page, settings.holdMode, sized, pluginLayouts, settings.userLayouts) {
        if (settings.holdMode != "SYMBOLS" || page != 0) emptyMap()
        else KeyboardLayouts.holdSymbols(sized, KeyboardLayouts.rows(lang, 1, false, user = settings.userLayoutMap))
    }
    val upper = shift != ShiftState.OFF && page == 0
    val glideEnabled = !editingKeys && settings.glideTyping && state.glideAllowed && page == 0 && lang.composer == Composer.NONE
    val dense = page == 0 && rows.any { r -> r.keys.count { it.type == KeyType.CHARACTER } >= 11 }
    val hSpace = (if (dense) min(settings.keySpacingDp, 4f) else settings.keySpacingDp).dp

    // soft fade when the page changes (letters / numbers / symbols): one layer, no second copy of the keys
    val pageFade = remember { Animatable(1f) }
    val pageId = if (state.numberPad) -1 else page
    var shownPage by remember { mutableIntStateOf(pageId) }
    LaunchedEffect(pageId) {
        if (pageId == shownPage) return@LaunchedEffect
        shownPage = pageId
        val strength = if (settings.panelAnimations) settings.pageSwitchAnim else 0f
        if (strength < 0.05f || state.instantUi) { pageFade.snapTo(1f); return@LaunchedEffect }
        pageFade.snapTo(1f - 0.5f * strength)
        pageFade.animateTo(1f, tween((140 / settings.animSpeed).toInt().coerceIn(70, 280), easing = FastOutSlowInEasing))
    }
    Column(
        Modifier.fillMaxSize().onPlaced { artFrame.coords = it }.graphicsLayer { alpha = pageFade.value },
        verticalArrangement = Arrangement.spacedBy(settings.rowSpacingDp.dp)
    ) {
        rows.forEachIndexed { rowIndex, row ->
            val rowName = "row#" + (rows.lastIndex - rowIndex)
            val rowScale = if (state.numberPad) 1f else sizes[rowName] ?: 1f
            val rowTotal = row.keys.fold(0f) { sum, k -> sum + k.weight }
            val dragHere = editingKeys && keyIds?.getOrNull(rowIndex)?.contains(KeyEdit.dragId ?: "") == true
            val isNumberRow = row.heightWeight == KeyboardLayouts.NUMBER_ROW_WEIGHT
            Row(Modifier.fillMaxWidth().zIndex(if (dragHere) 1f else 0f).weight((if (isNumberRow) settings.numberRowScale else row.heightWeight) * rowScale), horizontalArrangement = Arrangement.spacedBy(hSpace)) {
                for ((keyIndex, key) in row.keys.withIndex()) {
                    if (key.type == KeyType.SPACER) {
                        Spacer(Modifier.weight(key.weight))
                        continue
                    }
                    val isChar = key.type == KeyType.CHARACTER
                    val keyModifier = Modifier.weight(if (key.type == KeyType.ENTER) key.weight * settings.enterWidth else key.weight).fillMaxHeight()
                        .keyArt(key, settings, palette, artFrame)
                    val cell: @Composable (Modifier) -> Unit = { cellModifier ->
                        KeyView(
                            key = key,
                            label = when {
                                key.type == KeyType.SPACE && (settings.incognito || state.fieldIncognito) -> "🕶 ${key.label}"
                                key.type == KeyType.GLOBE -> lang.label
                                isChar -> key.shownLabel(upper)
                                else -> key.label
                            },
                            upper = upper && isChar,
                            shift = if (key.type == KeyType.SHIFT) shift else ShiftState.OFF,
                            enterAction = if (key.type == KeyType.ENTER) enter else 0,
                            settings = settings,
                            palette = palette,
                            font = font,
                            popup = popup,
                            layer = layer,
                            glide = glide,
                            actions = actions,
                            glideEnabled = glideEnabled,
                            numberRow = isNumberRow,
                            modifier = cellModifier,
                            holdSymbol = if (isChar) holdSymbols[key] else null,
                            translatorSpace = state.panel == ActivePanel.TRANSLATE,
                            editorEnter = state.panel == ActivePanel.KEYBOARD,
                            liveUpper = { state.shift != ShiftState.OFF && state.symbolsPage == 0 },
                            gapX = hSpace,
                            gapY = settings.rowSpacingDp.dp,
                            activePlugins = activePlugins
                        )
                    }
                    val editId = keyIds?.getOrNull(rowIndex)?.getOrNull(keyIndex)
                    if (editId == null) {
                        ThemePickable(editingTheme, key, keyModifier, cell)
                    } else {
                        androidx.compose.runtime.key(editId) {
                            EditKey(
                                id = editId, order = rowIndex * 3 + keyIndex, weight = key.weight, rowWeight = rowTotal, rowScale = rowScale,
                                wiggle = wiggle, enter = editEnter, palette = palette,
                                onTick = { actions.keyTick() },
                                // ?123, =\< and ABC still switch the page while the keys are edited
                                onTap = if (key.type == KeyType.MODE_SYMBOLS || key.type == KeyType.SYMBOLS_PAGE) {
                                    { actions.commitKey(key, key.label) }
                                } else null,
                                onResize = { w, h -> KeyEdit.draft = layoutId to (sizes + (editId to w) + (rowName to h)) },
                                onResizeEnd = {
                                    KeyEdit.draft?.let { (id, map) ->
                                        UserLayouts.save(editContext, settings.userLayoutMap, KeySizes.PREFIX + id, map.map { "${it.key}=${it.value}" })
                                    }
                                },
                                onDrop = { from ->
                                    val mine = KeyEdit.bounds[from]
                                    val moved = KeyEdit.carry[from]
                                    val to = if (mine == null || moved == null) null else {
                                        val at = mine.center + moved
                                        keyIds.orEmpty().flatten().filterNotNull().firstOrNull { it != from && KeyEdit.bounds[it]?.contains(at) == true }
                                    }
                                    to != null && KeySizes.swap(editContext, baseRows, settings.userLayoutMap, layoutId, from, to)
                                },
                                modifier = keyModifier, content = cell
                            )
                        }
                    }
                }
            }
        }
    }
}
