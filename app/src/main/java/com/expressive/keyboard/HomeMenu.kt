@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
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
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.text.input.ImeAction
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
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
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

// ============================================================================
// 12.1.0 alpha 35: the new main menu of Settings (phones). A big title with a round search button, a bold "What's new" card,
// pill cards with a blob icon, and group titles with a wavy line. Every animated value is read inside graphicsLayer / draw
// lambdas, so a moving card never recomposes, and the whole entrance runs on ONE clock (no coroutine per card).
// The same blocks (ExpressivePress, the intro clock) are used by the About and Plugins pages.
// ============================================================================

private const val INTRO_MS = 1300f
private const val INTRO_STEP_MS = 55f
private const val INTRO_ITEM_MS = 560f
private const val INTRO_MAX_ORDER = 16

/** Text in the language of the app: English, or Russian when the app is in Russian. */
internal fun uiL(en: String, ru: String): String = if (I18n.lang == "ru") ru else en

/** 0..1 for one item of an entrance. [t] is the shared clock (0..1); items start [order] steps after each other. */
private fun introLocal(t: Float, order: Int): Float =
    ((t * INTRO_MS - order.coerceIn(0, INTRO_MAX_ORDER) * INTRO_STEP_MS) / INTRO_ITEM_MS).coerceIn(0f, 1f)

/** Ease-out with a small overshoot: the "settles with a bounce" feel without a spring per item. */
private fun easeOutBack(x: Float): Float {
    val y = x - 1f
    return 1f + 2.25f * y * y * y + 1.25f * y * y
}

/** One clock for a whole page entrance. [play] false = already played, the clock starts at the end. Read it only inside layer / draw lambdas. */
@Composable
internal fun rememberPageIntro(play: Boolean): () -> Float {
    val clock = remember { Animatable(if (play) 0f else 1f) }
    LaunchedEffect(Unit) { if (play) clock.animateTo(1f, tween(INTRO_MS.toInt(), easing = LinearEasing)) }
    return remember(clock) { { clock.value } }
}

/** Fade and rise of one block of a page, driven by the shared clock of [rememberPageIntro]. Nothing is recomposed while it runs. */
internal fun Modifier.introReveal(t: () -> Float, order: Int): Modifier = graphicsLayer {
    val local = introLocal(t(), order)
    if (local < 1f) {
        alpha = local
        translationY = (1f - easeOutBack(local)) * 36.dp.toPx()
    }
}

/**
 * The surface every card of the new pages is built on: a squish and a corner swell while it is pressed, and a blob that wobbles.
 * [bg] is drawn in the draw phase; the corner and the scale are read in graphicsLayer, so a press never recomposes the content.
 */
@Composable
internal fun ExpressivePress(
    bg: Color,
    restCorner: Dp,
    pressCorner: Dp,
    modifier: Modifier,
    onClick: () -> Unit,
    outline: Color = Color.Unspecified,
    content: @Composable (rot: () -> Float) -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val rot = animateFloatAsState(if (pressed) 40f else 0f, spring(dampingRatio = 0.5f, stiffness = 300f), label = "pressRot")
    val corner = animateDpAsState(if (pressed) pressCorner else restCorner, spring(dampingRatio = 0.6f, stiffness = 700f), label = "pressCorner")
    val scale = animateFloatAsState(if (pressed) 0.96f else 1f, spring(dampingRatio = 0.55f, stiffness = 520f), label = "pressScale")
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .roundedLayer { corner.value }
            .drawBehind {
                drawRect(bg)
                if (outline != Color.Unspecified) drawRect(outline, style = Stroke(width = 3.dp.toPx()))
            }
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick),
        contentAlignment = Alignment.CenterStart
    ) { content { rot.value } }
}

private val HOME_BLOBS = listOf(
    ExpressiveShapePreset.BLOB_1, ExpressiveShapePreset.BLOB_2, ExpressiveShapePreset.BLOB_3, ExpressiveShapePreset.BLOB_4,
    ExpressiveShapePreset.BLOB_5, ExpressiveShapePreset.BLOB_6, ExpressiveShapePreset.BLOB_7, ExpressiveShapePreset.BLOB_8
)

/**
 * 12.1.0 beta 1: the outline of the main menu cards. Flat (no outline) unless it is turned on in Colors & background -> Main menu cards.
 * Read once when the menu opens.
 */
@Composable
internal fun rememberMenuOutline(): Color {
    val context = LocalContext.current
    val line = MaterialTheme.colorScheme.outlineVariant
    return remember(context, line) {
        runCatching {
            val p = BetaPrefs.prefs(context)
            if (p.getBoolean(BetaPrefs.MENU_OUTLINE, false)) line.copy(alpha = p.getInt(BetaPrefs.MENU_OUTLINE_STRENGTH, 60).coerceIn(10, 100) / 100f)
            else Color.Unspecified
        }.getOrDefault(Color.Unspecified)
    }
}

/** The blob a card at [index] uses (a circle when expressive shapes are off). */
@Composable
internal fun rememberBlobSpec(index: Int, expressive: Boolean): WavySpec =
    remember(index, expressive) { if (expressive) WavySpec.of(HOME_BLOBS[index.mod(HOME_BLOBS.size)]) else WavySpec.Circle }

/** Colour pairs of the blob icons, one after another: peach, green, beige, soft mix. */
@Composable
internal fun blobColors(index: Int): Pair<Color, Color> {
    val cs = MaterialTheme.colorScheme
    // alpha 36: the soft pastel containers looked washed out, so each blob leans towards its accent colour (less on dark themes)
    val k = if (cs.surface.luminance() < 0.4f) 0.12f else 0.35f
    fun strong(container: Color, accent: Color): Color = androidx.compose.ui.graphics.lerp(container, accent, k)
    return when (index.mod(4)) {
        0 -> strong(cs.primaryContainer, cs.primary) to cs.onPrimaryContainer
        1 -> strong(cs.tertiaryContainer, cs.tertiary) to cs.onTertiaryContainer
        2 -> strong(cs.secondaryContainer, cs.secondary) to cs.onSecondaryContainer
        else -> androidx.compose.ui.graphics.lerp(strong(cs.primaryContainer, cs.primary), strong(cs.tertiaryContainer, cs.tertiary), 0.45f) to cs.onPrimaryContainer
    }
}

// ----------------------------------------------------------------------- header

/**
 * The top of the main menu: the app name in big letters and a round search button. Tapping the button grows it into the search
 * field over the title (the title fades and slides away). The width is animated in the layout phase and the colour in the draw
 * phase. Back, the X button on an empty field, or clearing the search closes it again.
 */
@Composable
internal fun HomeHeader(query: String, onQueryChange: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var open by rememberSaveable { mutableStateOf(query.isNotEmpty()) }
    var wantFocus by remember { mutableStateOf(false) }
    val progress = remember { Animatable(if (open) 1f else 0f) }
    // the field exists only while the search is (almost) open, so the closed button costs nothing
    val showField by remember { derivedStateOf { progress.value > 0.02f } }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(open) {
        progress.animateTo(if (open) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
    }
    LaunchedEffect(showField, wantFocus) {
        if (wantFocus && showField) {
            withFrameNanos { }
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
            wantFocus = false
        }
    }
    fun close() {
        onQueryChange("")
        open = false
        wantFocus = false
        focusManager.clearFocus()
    }
    BackHandler(enabled = open) { close() }
    // beta 53: the round search button of the floating dock opens and closes this search too
    val openTick0 = remember { HomeDock.searchTick }
    val closeTick0 = remember { HomeDock.closeTick }
    LaunchedEffect(HomeDock.searchTick) {
        if (HomeDock.searchTick != openTick0 && !open) {
            open = true
            wantFocus = true
        }
    }
    LaunchedEffect(HomeDock.closeTick) { if (HomeDock.closeTick != closeTick0 && open) close() }
    LaunchedEffect(open) { HomeDock.searchOpen = open }
    DisposableEffect(Unit) { onDispose { HomeDock.searchOpen = false } }

    val closedColor = cs.primaryContainer
    val openColor = glassSurface(cs.surfaceBright)
    val iconTint = if (open) cs.primary else cs.onPrimaryContainer
    val shape = RoundedCornerShape(30.dp)

    Box(
        Modifier.fillMaxWidth().statusBarsPadding().padding(top = 28.dp, bottom = 2.dp).heightIn(min = 88.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(end = 76.dp)
                .graphicsLayer {
                    val p = progress.value
                    alpha = (1f - p * 1.6f).coerceIn(0f, 1f)
                    translationX = -p * 28.dp.toPx()
                }
        ) {
            Text(
                tr("Expressive Keyboard Pro"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurfaceVariant
            )
            Text(
                uiL("Settings", "Настройки"),
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 44.sp, lineHeight = 48.sp),
                fontWeight = FontWeight.ExtraBold,
                color = cs.onSurface
            )
        }
        Row(
            Modifier
                .layout { measurable, constraints ->
                    val h = 60.dp.roundToPx()
                    val maxW = maxOf(h, constraints.maxWidth)
                    val w = (h + (maxW - h) * progress.value).roundToInt().coerceIn(h, maxW)
                    val placeable = measurable.measure(Constraints.fixed(w, h))
                    layout(w, h) { placeable.place(0, 0) }
                }
                .clip(shape)
                .drawBehind { drawRect(androidx.compose.ui.graphics.lerp(closedColor, openColor, progress.value.coerceIn(0f, 1f))) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(60.dp).clickable(enabled = !open) {
                    open = true
                    wantFocus = true
                },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Search, tr("Поиск"), tint = iconTint)
            }
            if (showField) {
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester)
                        .graphicsLayer { alpha = ((progress.value - 0.35f) / 0.65f).coerceIn(0f, 1f) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focusManager.clearFocus()
                        keyboard?.hide()
                    }),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    tr("Найти настройку: вибрация, шрифт, свайп…"),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            inner()
                        }
                    }
                )
                Box(
                    Modifier
                        .size(52.dp)
                        .graphicsLayer { alpha = ((progress.value - 0.5f) / 0.5f).coerceIn(0f, 1f) }
                        .clickable(enabled = open) { if (query.isNotEmpty()) onQueryChange("") else close() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Close, tr("Очистить"), tint = cs.onSurfaceVariant)
                }
            }
        }
    }
}

/** The colour of the page over the status bar, fading out downwards: what scrolls up under the clock fades instead of being cut. */
@Composable
internal fun HomeStatusScrim(modifier: Modifier = Modifier) {
    val bg = settingsPageBg()
    Box(
        modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).drawBehind {
            drawRect(Brush.verticalGradient(listOf(bg.copy(alpha = 0.96f), bg.copy(alpha = 0f))))
        }
    )
}

// ----------------------------------------------------------------------- cards

/**
 * beta 91: the "What's new" card is a hero. The accent colour, the version, the line from the page and a little keyboard drawn
 * in the colour of the text. The keys are drawn once (no animation), so the card costs nothing while it is on the screen.
 */
@Composable
internal fun HomeFeatured(page: SettingsPage, expressive: Boolean, intro: () -> Float, order: Int, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val version = remember { BuildConfig.VERSION_NAME.substringBefore('-') }
    ExpressivePress(cs.primary, 36.dp, 22.dp, Modifier.fillMaxWidth().introReveal(intro, order), onClick) { _ ->
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                tr(page.title).uppercase() + " \u00B7 " + version,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp,
                color = cs.onPrimary.copy(alpha = 0.9f)
            )
            Text(
                tr(page.subtitle),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                color = cs.onPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            HomeMiniKeys(Modifier.fillMaxWidth().padding(top = 8.dp).height(72.dp), cs.onPrimary)
        }
    }
}

/** Three rows of ten rounded keys, one of them dimmer like an accent key. Drawn once. */
@Composable
private fun HomeMiniKeys(modifier: Modifier, color: Color) {
    Canvas(modifier) {
        val rows = 3
        val cols = 10
        val gap = 4.dp.toPx()
        val kw = (this.size.width - gap * (cols - 1)) / cols
        val kh = (this.size.height - gap * (rows - 1)) / rows
        val radius = CornerRadius(kh * 0.4f, kh * 0.4f)
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val dim = row == 1 && col == 3
                drawRoundRect(
                    color = color.copy(alpha = if (dim) 0.45f else 0.92f),
                    topLeft = Offset(col * (kw + gap), row * (kh + gap)),
                    size = Size(kw, kh),
                    cornerRadius = radius
                )
            }
        }
    }
}

// ----------------------------------------------------------------------- beta 91: quick switches, bento, list and chips

/** One of the quick switches: a label, its state, and what a tap does. */
private class QuickSwitch(val label: String, val on: Boolean, val state: String, val toggle: () -> Unit)

/** A row of three quick switches under the hero card: haptics, key sound and one-handed mode. */
@Composable
internal fun HomeQuickSwitches(settings: KeyboardSettings, intro: () -> Float, order: Int) {
    val context = LocalContext.current
    val on = uiL("On", "Вкл")
    val off = uiL("Off", "Выкл")
    val items = listOf(
        QuickSwitch(uiL("Haptics", "Вибро"), settings.hapticsEnabled, if (settings.hapticsEnabled) on else off) {
            KeyboardPrefs.edit(context) { putBoolean("haptics_enabled", !settings.hapticsEnabled) }
        },
        QuickSwitch(uiL("Sound", "Звук"), settings.soundEnabled, if (settings.soundEnabled) on else off) {
            KeyboardPrefs.edit(context) { putBoolean("sound_enabled", !settings.soundEnabled) }
        },
        QuickSwitch(uiL("One-hand", "Одной рукой"), settings.oneHanded != "OFF", if (settings.oneHanded != "OFF") on else off) {
            KeyboardPrefs.edit(context) { putString("one_handed", if (settings.oneHanded == "OFF") "RIGHT" else "OFF") }
        }
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items.forEachIndexed { n, q ->
            HomeQuickChip(q, Modifier.weight(1f).introReveal(intro, order + n))
        }
    }
}

@Composable
private fun HomeQuickChip(q: QuickSwitch, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val bg = if (q.on) cs.primaryContainer else glassSurface(cs.surfaceBright)
    val fg = if (q.on) cs.onPrimaryContainer else cs.onSurface
    ExpressivePress(bg, 26.dp, 14.dp, modifier.height(64.dp), q.toggle, outline = rememberMenuOutline()) { _ ->
        Column(Modifier.fillMaxSize().padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(q.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(q.state, style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.78f), maxLines = 1)
        }
    }
}

/**
 * The Appearance group as a bento: Themes is tall with the colours of the theme, two pages sit beside it, Animations is a wide
 * dark card, and what is left is two columns of pills. Works for any list: a missing page just leaves its slot out, and a
 * plugin that rearranges the pages still gets every page shown.
 */
@Composable
internal fun HomeBentoGrid(pages: List<SettingsPage>, firstIndex: Int, expressive: Boolean, intro: () -> Float, firstOrder: Int, onNavigate: (SettingsPage) -> Unit) {
    val wide = pages.firstOrNull { it == SettingsPage.ANIMATIONS }
    val tall = pages.firstOrNull { it == SettingsPage.THEMES }
    val others = pages.filter { it != wide && it != tall }
    val useTall = tall != null && others.size >= 2
    val side = if (useTall) others.take(2) else emptyList()
    val tail = if (useTall) others.drop(2) else if (tall != null) listOf(tall) + others else others
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (useTall && tall != null) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeBentoTall(tall, firstIndex + pages.indexOf(tall), expressive, intro, firstOrder + pages.indexOf(tall), Modifier.weight(1f).fillMaxHeight().heightIn(min = 160.dp)) { onNavigate(tall) }
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (p in side) {
                        HomeTile(p, firstIndex + pages.indexOf(p), expressive, intro, firstOrder + pages.indexOf(p), Modifier.fillMaxWidth().weight(1f)) { onNavigate(p) }
                    }
                }
            }
        }
        if (wide != null) {
            HomeBentoWide(wide, firstIndex + pages.indexOf(wide), expressive, intro, firstOrder + pages.indexOf(wide)) { onNavigate(wide) }
        }
        if (tail.isNotEmpty()) {
            HomeTileGrid(tail, firstIndex + 3, expressive, intro, firstOrder + 3, onNavigate)
        }
    }
}

@Composable
private fun HomeBentoTall(page: SettingsPage, index: Int, expressive: Boolean, intro: () -> Float, order: Int, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val spec = rememberBlobSpec(index, expressive)
    val (bg, fg) = blobColors(index)
    ExpressivePress(glassSurface(cs.surfaceBright), 34.dp, 18.dp, modifier.introReveal(intro, order), onClick, outline = rememberMenuOutline()) { rot ->
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.size(48.dp).wavyBackground(spec, bg, rot), contentAlignment = Alignment.Center) {
                MotionIcon(page.icon, fg, page.motion(), Modifier.size(26.dp), id = index, active = { rot() > 20f })
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr(page.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (c in listOf(cs.primary, cs.secondary, cs.tertiary, cs.inverseSurface)) {
                        Box(Modifier.size(20.dp).clip(CircleShape).background(c))
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeBentoWide(page: SettingsPage, index: Int, expressive: Boolean, intro: () -> Float, order: Int, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val spec = rememberBlobSpec(index, expressive)
    ExpressivePress(cs.inverseSurface, 36.dp, 20.dp, Modifier.fillMaxWidth().introReveal(intro, order), onClick) { rot ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(Modifier.size(48.dp).wavyBackground(spec, cs.primaryContainer, rot), contentAlignment = Alignment.Center) {
                MotionIcon(page.icon, cs.onPrimaryContainer, page.motion(), Modifier.size(26.dp), id = index, continuous = page == SettingsPage.ANIMATIONS, active = { rot() > 20f })
            }
            Column(Modifier.weight(1f)) {
                Text(tr(page.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.inverseOnSurface)
                Text(tr(page.subtitle), style = MaterialTheme.typography.bodySmall, color = cs.inverseOnSurface.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.inverseOnSurface.copy(alpha = 0.8f))
        }
    }
}

/** A group of pages as one rounded card with rows and thin dividers (the Input group). */
@Composable
internal fun HomeListGroup(pages: List<SettingsPage>, firstIndex: Int, expressive: Boolean, intro: () -> Float, order: Int, onNavigate: (SettingsPage) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val surface = glassSurface(cs.surfaceBright)
    val outline = rememberMenuOutline()
    Column(
        Modifier
            .fillMaxWidth()
            .introReveal(intro, order)
            .clip(RoundedCornerShape(32.dp))
            .drawBehind {
                drawRect(surface)
                if (outline != Color.Unspecified) drawRect(outline, style = Stroke(width = 3.dp.toPx()))
            }
    ) {
        pages.forEachIndexed { n, p ->
            val spec = rememberBlobSpec(firstIndex + n, expressive)
            val (bg, fg) = blobColors(firstIndex + n)
            val rowSource = remember { MutableInteractionSource() }
            val rowPressed = rowSource.collectIsPressedAsState()
            Row(
                Modifier.fillMaxWidth().clickable(interactionSource = rowSource, indication = LocalIndication.current) { onNavigate(p) }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(Modifier.size(40.dp).wavyBackground(spec, bg), contentAlignment = Alignment.Center) {
                    MotionIcon(p.icon, fg, p.motion(), Modifier.size(22.dp), id = firstIndex + n, active = { rowPressed.value })
                }
                Text(tr(p.title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.onSurfaceVariant)
            }
            if (n < pages.lastIndex) {
                Box(Modifier.fillMaxWidth().padding(start = 70.dp).height(1.dp).background(cs.outlineVariant.copy(alpha = 0.5f)))
            }
        }
    }
}

/** A group of pages as small pills that wrap onto as many rows as they need (Tools and App). */
@Composable
internal fun HomeChipFlow(pages: List<SettingsPage>, firstIndex: Int, expressive: Boolean, intro: () -> Float, firstOrder: Int, onNavigate: (SettingsPage) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        pages.forEachIndexed { n, p ->
            HomeChip(p, firstIndex + n, expressive, intro, firstOrder + n) { onNavigate(p) }
        }
    }
}

@Composable
private fun HomeChip(page: SettingsPage, index: Int, expressive: Boolean, intro: () -> Float, order: Int, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val spec = rememberBlobSpec(index, expressive)
    val (bg, fg) = blobColors(index)
    ExpressivePress(glassSurface(cs.surfaceBright), 28.dp, 16.dp, Modifier.heightIn(min = 52.dp).introReveal(intro, order), onClick, outline = rememberMenuOutline()) { rot ->
        Row(
            Modifier.padding(start = 8.dp, end = 18.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.size(36.dp).wavyBackground(spec, bg, rot), contentAlignment = Alignment.Center) {
                MotionIcon(page.icon, fg, page.motion(), Modifier.size(20.dp), id = index, active = { rot() > 20f })
            }
            Text(tr(page.title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = cs.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A wide pill with a blob icon, a title and a short line (Arrange important settings, the microphone permission). */
@Composable
internal fun HomeWideCard(icon: ImageVector, title: String, subtitle: String?, blobIndex: Int, expressive: Boolean, intro: () -> Float, order: Int, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val spec = rememberBlobSpec(blobIndex, expressive)
    val (bg, fg) = blobColors(blobIndex)
    ExpressivePress(glassSurface(cs.surfaceBright), 40.dp, 22.dp, Modifier.fillMaxWidth().introReveal(intro, order), onClick, outline = rememberMenuOutline()) { rot ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(Modifier.size(52.dp).wavyBackground(spec, bg, rot), contentAlignment = Alignment.Center) {
                MotionIcon(icon, fg, IconMotion.WIGGLE, Modifier.size(26.dp), id = 20 + blobIndex, active = { rot() > 20f })
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface.copy(alpha = 0.82f))
            }
        }
    }
}

/** A group title in capitals with a wavy line under it. */
@Composable
internal fun HomeSectionTitle(title: String, intro: () -> Float, order: Int) {
    val cs = MaterialTheme.colorScheme
    // beta 53: the floating dock jumps to these titles
    DisposableEffect(title) { onDispose { HomeDock.place(title, null) } }
    Column(Modifier.fillMaxWidth().onPlaced { HomeDock.place(title, it) }.padding(horizontal = 4.dp).introReveal(intro, order), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            tr(title).uppercase(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.4.sp, color = cs.primary
        )
        HomeWave(Modifier.fillMaxWidth())
    }
}

/** The wavy line under a group title. Built once per size; a straight line when wavy shapes are off. */
@Composable
private fun HomeWave(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
    val wavy = LocalWavySliders.current
    Box(
        modifier.height(16.dp).drawWithCache {
            val stroke = 4.dp.toPx()
            val amp = if (wavy) 3.dp.toPx() else 0f
            val wave = 22.dp.toPx()
            val cy = size.height / 2f
            val end = size.width - stroke / 2f
            val path = Path()
            var px = stroke / 2f
            path.moveTo(px, cy)
            while (px < end) {
                px = minOf(px + 4f, end)
                path.lineTo(px, cy + amp * kotlin.math.sin(px / wave * 6.2831855f))
            }
            onDrawBehind { drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Round)) }
        }
    )
}

/** One page of the menu as a pill: a blob icon and the title. */
@Composable
private fun HomeTile(page: SettingsPage, index: Int, expressive: Boolean, intro: () -> Float, order: Int, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val spec = rememberBlobSpec(index, expressive)
    val (bg, fg) = blobColors(index)
    ExpressivePress(
        glassSurface(cs.surfaceBright), 34.dp, 18.dp, modifier.introReveal(intro, order), onClick,
        outline = rememberMenuOutline()
    ) { rot ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.size(40.dp).wavyBackground(spec, bg, rot), contentAlignment = Alignment.Center) {
                MotionIcon(page.icon, fg, page.motion(), Modifier.size(22.dp), id = index, active = { rot() > 20f })
            }
            TileTitle(tr(page.title), cs.onSurface, Modifier.weight(1f))
        }
    }
}

/**
 * The title of a pill. The size steps down (15 sp to 11 sp) until the longest word fits the width, so a word is never cut in the
 * middle; the steps are measured once per width and the result is remembered.
 */
@Composable
private fun TileTitle(text: String, color: Color, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val base = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
    var widthPx by remember { mutableIntStateOf(0) }
    val longest = remember(text) { text.split(' ', '\n').maxByOrNull { it.length } ?: text }
    val sizeSp = remember(longest, widthPx, base) {
        var s = 15f
        if (widthPx > 0) {
            while (s > 11f && measurer.measure(longest, base.copy(fontSize = s.sp)).size.width > widthPx) s -= 0.5f
        }
        s
    }
    Text(
        text, modifier.onSizeChanged { if (it.width != widthPx) widthPx = it.width },
        style = base.copy(fontSize = sizeSp.sp, lineHeight = (sizeSp * 1.2f).sp), color = color, maxLines = 3, overflow = TextOverflow.Ellipsis
    )
}

/** A group of pages as two columns of pills. A lone last pill takes the whole row. */
@Composable
internal fun HomeTileGrid(pages: List<SettingsPage>, firstIndex: Int, expressive: Boolean, intro: () -> Float, firstOrder: Int, onNavigate: (SettingsPage) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        pages.chunked(2).forEachIndexed { row, pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEachIndexed { col, p ->
                    val n = row * 2 + col
                    HomeTile(p, firstIndex + n, expressive, intro, firstOrder + n, Modifier.weight(1f).fillMaxHeight()) { onNavigate(p) }
                }
            }
        }
    }
}

// ----------------------------------------------------------------------- 12.2.1 beta 32: the hub as big colour cards

/**
 * The groups of the main menu as big tinted cards, two to a row (a lone last one takes the whole row), each with a large blob icon,
 * the name and one line. Used instead of the stacked rows while "Short pages" is on.
 */
@Composable
internal fun HomeHubGrid(
    rows: List<Pair<HubFamily, List<SettingsPage>>>, firstIndex: Int, expressive: Boolean,
    intro: () -> Float, firstOrder: Int, onNavigate: (SettingsPage) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.chunked(2).forEachIndexed { r, pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEachIndexed { c, (family, members) ->
                    val n = r * 2 + c
                    HomeHubCard(
                        family, members.first(), firstIndex + n, expressive, pair.size == 1, intro, firstOrder + n,
                        Modifier.weight(1f).fillMaxHeight()
                    ) { onNavigate(members.first()) }
                }
            }
        }
    }
}

@Composable
private fun HomeHubCard(
    family: HubFamily, target: SettingsPage, index: Int, expressive: Boolean, wide: Boolean,
    intro: () -> Float, order: Int, modifier: Modifier, onClick: () -> Unit
) {
    val spec = rememberBlobSpec(index, expressive)
    val (bg, fg) = blobColors(index)
    ExpressivePress(bg, 36.dp, 20.dp, modifier.introReveal(intro, order), onClick) { rot ->
        if (wide) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(Modifier.size(56.dp).wavyBackground(spec, fg.copy(alpha = 0.16f), rot), contentAlignment = Alignment.Center) {
                    MotionIcon(target.icon, fg, target.motion(), Modifier.size(28.dp), id = index, active = { rot() > 20f })
                }
                Column(Modifier.weight(1f)) {
                    Text(family.title.text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(family.hint.text, style = MaterialTheme.typography.bodyMedium, color = fg.copy(alpha = 0.8f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize().heightIn(min = 156.dp).padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Box(Modifier.size(56.dp).wavyBackground(spec, fg.copy(alpha = 0.16f), rot), contentAlignment = Alignment.Center) {
                    MotionIcon(target.icon, fg, target.motion(), Modifier.size(28.dp), id = index, active = { rot() > 20f })
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(family.title.text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(family.hint.text, style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.8f), maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
