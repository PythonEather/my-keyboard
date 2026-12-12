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

    val closedColor = cs.primaryContainer
    val openColor = glassSurface(cs.surfaceBright)
    val iconTint = if (open) cs.primary else cs.onPrimaryContainer
    val shape = RoundedCornerShape(30.dp)

    Box(
        Modifier.fillMaxWidth().statusBarsPadding().padding(top = 28.dp, bottom = 2.dp).heightIn(min = 88.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        Text(
            tr("Expressive Keyboard Pro"),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(end = 76.dp)
                .graphicsLayer {
                    val p = progress.value
                    alpha = (1f - p * 1.6f).coerceIn(0f, 1f)
                    translationX = -p * 28.dp.toPx()
                },
            style = MaterialTheme.typography.headlineLarge.copy(fontSize = 38.sp, lineHeight = 42.sp),
            fontWeight = FontWeight.ExtraBold,
            color = cs.onSurface
        )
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

/** The "What's new" card: the accent colour, a blob and the text in white (beta 80: smaller, was 68 dp blob and 26 dp padding). */
@Composable
internal fun HomeFeatured(page: SettingsPage, expressive: Boolean, intro: () -> Float, order: Int, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val spec = rememberBlobSpec(2, expressive)
    ExpressivePress(cs.primary, 36.dp, 22.dp, Modifier.fillMaxWidth().introReveal(intro, order), onClick) { rot ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(Modifier.size(52.dp).wavyBackground(spec, cs.primaryContainer, rot), contentAlignment = Alignment.Center) {
                Icon(page.icon, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(26.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr(page.title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = cs.onPrimary)
                Text(tr(page.subtitle), style = MaterialTheme.typography.bodyMedium, color = cs.onPrimary.copy(alpha = 0.92f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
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
                Icon(icon, null, tint = fg, modifier = Modifier.size(26.dp))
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
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp).introReveal(intro, order), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                Icon(page.icon, null, tint = fg, modifier = Modifier.size(22.dp))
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
