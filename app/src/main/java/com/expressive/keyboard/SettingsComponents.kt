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
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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
// 13. КОМПОНЕНТЫ НАСТРОЕК (MATERIAL 3 EXPRESSIVE)
// ============================================================================

@Composable
internal fun HeroCard(
    spec: WavySpec,
    imeEnabled: Boolean,
    imeSelected: Boolean,
    micGranted: Boolean,
    onEnable: () -> Unit,
    onSelect: () -> Unit,
    onMic: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ready = imeEnabled && imeSelected
    // вращаем «печеньку», только пока клавиатура не настроена — привлекает внимание и не тратит кадры потом
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(ready) {
        if (!ready) while (true) rotation.animateTo(rotation.value + 360f, tween(16000, easing = LinearEasing))
        else rotation.animateTo(rotation.value + 45f, spring(dampingRatio = 0.5f, stiffness = 120f))
    }
    val container by animateColorAsState(if (ready) cs.primaryContainer else cs.tertiaryContainer, label = "heroBg")
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(container).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier.size(84.dp).wavyBackground(spec, if (ready) cs.primary else cs.tertiary) { rotation.value % 360f },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (ready) Icons.Rounded.Check else Icons.Rounded.Keyboard, null,
                    tint = if (ready) cs.onPrimary else cs.onTertiary, modifier = Modifier.size(38.dp)
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    tr(if (ready) "Всё готово" else "Почти готово"),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (ready) cs.onPrimaryContainer else cs.onTertiaryContainer
                )
                Text(
                    tr(if (ready) "Клавиатура включена и выбрана" else "Включите клавиатуру и выберите её по умолчанию"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = (if (ready) cs.onPrimaryContainer else cs.onTertiaryContainer).copy(alpha = 0.8f)
                )
            }
        }
        AnimatedVisibility(
            visible = !ready || !micGranted,
            enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = 400f)) + fadeIn(),
            exit = shrinkVertically(spring(dampingRatio = 0.9f, stiffness = 400f)) + fadeOut()
        ) {
            Column(Modifier.clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                // следующий шаг — тот, что ещё не сделан первым: только он залит цветом
                val next = when { !imeEnabled -> 1; !imeSelected -> 2; !micGranted -> 3; else -> 0 }
                StepRow(1, "Включить в системе", imeEnabled, "Включить", next == 1, ready, onEnable)
                StepRow(2, "Выбрать по умолчанию", imeSelected, "Выбрать", next == 2, ready, onSelect)
                StepRow(3, "Микрофон для голосового ввода", micGranted, "Разрешить", next == 3, ready, onMic)
            }
        }
    }
}

@Composable
internal fun StepRow(n: Int, title: String, done: Boolean, action: String, isNext: Boolean, ready: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    // строки — светлее карточки того же оттенка, а не серые плашки поверх цветного фона
    val accent = if (ready) cs.primary else cs.tertiary
    val onAccent = if (ready) cs.onPrimary else cs.onTertiary
    val text = if (ready) cs.onPrimaryContainer else cs.onTertiaryContainer
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(text.copy(alpha = 0.07f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(32.dp).clip(CircleShape).background(if (done) accent else accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            if (done) Icon(Icons.Rounded.Check, null, tint = onAccent, modifier = Modifier.size(18.dp))
            else Text("$n", color = text, fontWeight = FontWeight.ExtraBold)
        }
        Text(
            tr(title), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
            color = if (done) text.copy(alpha = 0.6f) else text
        )
        if (!done) {
            // главный шаг — залитая кнопка, остальные — тональные: сразу видно, что нажать
            if (isNext) Button(
                onClick = onClick, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent)
            ) { Text(tr(action), fontWeight = FontWeight.Bold) }
            else FilledTonalButton(
                onClick = onClick, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = accent.copy(alpha = 0.16f), contentColor = text)
            ) { Text(tr(action), fontWeight = FontWeight.Bold) }
        }
    }
}

/** Поле-«таблетка» M3 Expressive: залитое, без рамки; при фокусе меняет оттенок и подсвечивает иконку. */
@Composable
internal fun PillField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    /** Тональное поле (поиск) заметнее нейтрального (проба клавиатуры). */
    tonal: Boolean = false
) {
    val cs = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val rest = glassSurface(if (tonal) cs.surfaceBright else cs.surfaceContainerHighest)
    val bg by animateColorAsState(if (focused) cs.primaryContainer else rest, label = "pillBg")
    val tint by animateColorAsState(
        if (focused) cs.onPrimaryContainer else if (tonal) cs.primary else cs.onSurfaceVariant, label = "pillTint"
    )
    TextField(
        value = value,
        onValueChange = onValueChange,
        // многострочная проба клавиатуры не растёт бесконечно: после пары строк текст прокручивается внутри,
        // а поле остаётся той же «таблеткой», а не вытягивается в овал
        modifier = modifier.fillMaxWidth().then(
            if (singleLine) Modifier.heightIn(min = 56.dp)
            else Modifier.heightIn(min = 56.dp, max = 112.dp)
        ),
        shape = RoundedCornerShape(28.dp),
        singleLine = singleLine,
        interactionSource = interaction,
        placeholder = { Text(tr(placeholder), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(icon, null, tint = tint, modifier = Modifier.padding(start = 6.dp)) },
        trailingIcon = {
            AnimatedVisibility(value.isNotEmpty(), enter = scaleIn(spring(dampingRatio = 0.5f, stiffness = 600f)) + fadeIn(), exit = scaleOut() + fadeOut()) {
                IconButton(onClick = { onValueChange("") }) { Icon(Icons.Rounded.Close, tr("Очистить")) }
            }
        },
        keyboardOptions = keyboardOptions,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = bg, unfocusedContainerColor = bg,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent
        )
    )
}

/** Группа в стиле Android 16: общие крупные скругления снаружи, мелкие между пунктами. */
@Composable
internal fun SettingsSection(title: String?, collapsible: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val sub = LocalSubpageLook.current != null
    val newLook = LocalNewLook.current
    // new look: a collapsible section stays folded until its label is tapped
    var open by remember(title) { mutableStateOf(!(newLook && collapsible)) }
    // tabbed pages: a section that is not in the open tab is not composed at all
    val tabs = LocalPageTabs.current
    if (tabs != null && !tabs.shows(title)) return
    // 12.2.1 beta 32: a page is a list of section cards; a tap opens one section on its own and the others are gone until Back
    val acc = LocalAccordion.current
    val useAcc = acc != null && newLook && title != null
    if (acc != null && useAcc && acc.opened != null && acc.opened != title) return
    if (acc != null && useAcc && acc.opened == title) androidx.activity.compose.BackHandler { acc.opened = null }
    // sections of a freshly opened tab settle in one after another; a section that appears later (a switch turned on) does not wait
    val clean = LocalCleanSettings.current
    val born = remember { SystemClock.uptimeMillis() }
    val reveal = remember { Animatable(if (clean || (tabs != null && born - tabs.createdAt < 700L)) 0f else 1f) }
    val order = remember { if (tabs != null) tabs.counter[0]++ else 0 }
    LaunchedEffect(Unit) {
        if (reveal.value < 1f) {
            delay(order.coerceAtMost(5) * 55L)
            reveal.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
        }
    }
    Column(
        Modifier.then(
            if (tabs != null || clean) Modifier.graphicsLayer {
                val r = reveal.value
                alpha = r.coerceIn(0f, 1f)
                translationY = (1f - r) * 40.dp.toPx()
                scaleX = 0.94f + 0.06f * r
                scaleY = 0.94f + 0.06f * r
            } else Modifier
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (newLook) {
            SectionCard(
                title, collapsible || useAcc,
                if (acc != null && useAcc) acc.opened == title else open,
                {
                    if (acc != null && useAcc) {
                        acc.opened = if (acc.opened == title) null else title
                    } else {
                        open = !open
                    }
                },
                content
            )
        } else {
            if (title != null) {
                Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (sub) Box(Modifier.size(width = 5.dp, height = 16.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                    Text(
                        tr(title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Column(
                Modifier.fillMaxWidth().then(if (sub) Modifier else Modifier.clip(RoundedCornerShape(28.dp))),
                verticalArrangement = Arrangement.spacedBy(if (sub) 6.dp else 2.dp),
                content = content
            )
        }
    }
}

// ----------------------------------------------------------------------------------------- 12.0.0 beta 3: section cards

/** One section of the page the jump bar can scroll to. */
internal class SectionRef(val title: String) {
    var coords: LayoutCoordinates? = null
}

/** The sections on the open page, in the order they appeared, and the scrolling area they sit in. */
internal class SectionIndex {
    val items = mutableStateListOf<SectionRef>()
    var viewport: LayoutCoordinates? = null
}

internal val LocalSectionIndex = compositionLocalOf<SectionIndex?> { null }

/** 12.2.1 beta 32: one section of a page is open at a time, the others are folded, so a page is a short list of cards. */
internal class SectionAccordion {
    var opened by mutableStateOf<String?>(null)
    var claimed = false
}

internal val LocalAccordion = compositionLocalOf<SectionAccordion?> { null }

/** The "Short pages" switch (Settings home -> This screen). A state, so the pages change at once when it is flipped. */
internal object CompactSettings {
    var on by mutableStateOf(true)
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        on = runCatching { BetaPrefs.prefs(context).getBoolean(BetaPrefs.COMPACT_SETTINGS, true) }.getOrDefault(true)
    }

    fun set(context: Context, value: Boolean) {
        loaded = true
        on = value
        runCatching { BetaPrefs.setBool(context, BetaPrefs.COMPACT_SETTINGS, value) }
    }
}

/** Pages that keep their own long layout: Home, What's new, the theme editor, Plugins, Diagnostics, About, Beta program, MCP. */
internal val ACCORDION_SKIP = setOf(
    SettingsPage.HOME, SettingsPage.WHATS_NEW, SettingsPage.THEME_EDITOR, SettingsPage.PLUGINS,
    SettingsPage.DIAGNOSTICS, SettingsPage.ABOUT, SettingsPage.BETA_PROGRAM, SettingsPage.MCP
)

/** The colour of the section cards (Diagnostics -> Section card colour). [mode] is mix, primary, secondary, tertiary, neutral or custom. */
@Immutable
internal data class CardTint(val mode: String, val color: Int)

internal val LocalCardTint = compositionLocalOf { CardTint("mix", 0) }

/** Read once when a page opens, like the new look switch. */
internal fun readCardTint(context: Context): CardTint = runCatching {
    val p = BetaPrefs.prefs(context)
    CardTint(p.getString(BetaPrefs.CARD_TINT, "mix") ?: "mix", p.getInt(BetaPrefs.CARD_COLOR, 0xFFFFE08A.toInt()))
}.getOrDefault(CardTint("mix", 0))

/** The tint of a section card and the colour of its bullet. In the mixed mode it is picked from the title, so a section keeps its colour. */
@Composable
private fun sectionTone(title: String?): Pair<Color, Color> {
    val cs = MaterialTheme.colorScheme
    val tint = LocalCardTint.current
    return when (tint.mode) {
        "primary" -> cs.primaryContainer to cs.primary
        "secondary" -> cs.secondaryContainer to cs.secondary
        "tertiary" -> cs.tertiaryContainer to cs.tertiary
        "neutral" -> cs.surfaceContainerHighest to cs.primary
        "custom" -> Color(tint.color) to lerp(Color(tint.color), cs.onSurface, 0.45f)
        else -> when (((title ?: "").hashCode() and 0x7fffffff) % 3) {
            0 -> cs.primaryContainer to cs.primary
            1 -> cs.secondaryContainer to cs.secondary
            else -> cs.tertiaryContainer to cs.tertiary
        }
    }
}

/**
 * A section in the new look: a big tinted card (36 dp corners) with a wavy bullet and the name on top, and the rows
 * inside it as lighter pieces (see TileGrid). A foldable section turns its arrow with a spring.
 */
@Composable
internal fun SectionCard(title: String?, collapsible: Boolean, open: Boolean, onToggle: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    val look = LocalSubpageLook.current
    val (tint, accent) = sectionTone(title)
    val clean = LocalCleanSettings.current
    val flat = LocalFlatSections.current || clean
    val spec = remember(look?.wavy) { if (look?.wavy == true) WavySpec.of(ExpressiveShapePreset.COOKIE_12) else WavySpec.Circle }
    val index = LocalSectionIndex.current
    val ref = remember(title) { SectionRef(title ?: "") }
    if (index != null && title != null) {
        DisposableEffect(index, ref) {
            index.items.add(ref)
            onDispose { index.items.remove(ref) }
        }
    }
    Column(
        Modifier.fillMaxWidth()
            .onPlaced { ref.coords = it }
            .clip(RoundedCornerShape(if (clean) 0.dp else if (flat) 24.dp else 36.dp))
            .background(if (flat) Color.Transparent else glassSurface(tint.copy(alpha = 0.55f)))
            .padding(if (flat) 0.dp else 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (title != null) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp))
                    .then(if (collapsible) Modifier.clickable(onClick = onToggle) else Modifier)
                    .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!clean) Box(Modifier.size(if (flat) 14.dp else 22.dp).wavyBackground(spec, accent))
                Text(plain(tr(title)), Modifier.weight(1f), style = if (clean) MaterialTheme.typography.titleSmall else if (flat) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = if (clean) cs.primary else cs.onSurface)
                if (collapsible) {
                    val turn by animateFloatAsState(if (open) 180f else 0f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "sectionChevron")
                    Icon(Icons.Rounded.KeyboardArrowDown, null, tint = accent, modifier = Modifier.graphicsLayer { rotationZ = turn })
                }
            }
        }
        AnimatedVisibility(
            visible = open,
            enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) + expandVertically(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow)),
            exit = fadeOut(spring(stiffness = Spring.StiffnessMedium)) + shrinkVertically(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium))
        ) {
            TileGrid(content)
        }
    }
}

/** A row of pills under the page header that scrolls the page to a section. Only shown when the open page (or tab) has three sections or more. */
@Composable
internal fun SectionChips(index: SectionIndex, scroll: ScrollState) {
    if (index.items.size < 3 || LocalAccordion.current != null) return
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val acc = LocalAccordion.current
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        index.items.forEach { ref ->
            Box(
                Modifier.clip(CircleShape).background(glassSurface(cs.surfaceBright))
                    .clickable {
                        scope.launch {
                            if (acc != null) { acc.opened = ref.title; delay(350) }
                            val target = ref.coords
                            val view = index.viewport
                            if (target != null && view != null && target.isAttached && view.isAttached) {
                                val delta = target.positionInRoot().y - view.positionInRoot().y
                                scroll.animateScrollTo((scroll.value + delta - with(density) { 8.dp.toPx() }).toInt().coerceAtLeast(0))
                            }
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 9.dp)
            ) {
                Text(tr(ref.title), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

/** Скругление, которое можно анимировать без перекомпоновки: радиус читается при отрисовке слоя. */
internal fun Modifier.roundedLayer(radius: () -> androidx.compose.ui.unit.Dp): Modifier = graphicsLayer {
    shape = RoundedCornerShape(radius())
    clip = true
}

/** Пункт группы. New look: a piece of a group (see TileGrid) whose corners swell when pressed; before: a card whose corners swell when pressed. */
@Composable
internal fun GroupItem(onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    if (LocalNewLook.current) SegmentItem(onClick, content) else CardGroupItem(onClick, content)
}

/**
 * How far the corners of one piece of a group have swollen: 0 at rest, 1 pressed. The row writes it, the section (TileGrid)
 * reads it while it draws, so a press moves the shape without recomposing anything.
 */
internal class RowState {
    var swell by mutableFloatStateOf(0f)
}

/**
 * A row of the new look. It has no background of its own: the section draws it (round on the outside of the group, small
 * inside) and finds this row by its layout id. Pressed, the small corners spring open (Material 3 Expressive).
 */
@Composable
private fun SegmentItem(onClick: (() -> Unit)?, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val row = remember { RowState() }
    val swell = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        // a row at rest has nothing to animate: skip the first run, so opening a page does not start a coroutine per row
        if (pressed || swell.value != 0f) swell.animateTo(if (pressed) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 700f)) { row.swell = value }
    }
    val squish = animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.4f, stiffness = 600f), label = "rowSquish")
    Box(
        Modifier.fillMaxWidth().layoutId(row)
            .graphicsLayer { scaleX = squish.value; scaleY = squish.value }
            .then(
                if (onClick != null) Modifier.clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
                else Modifier
            )
    ) { content() }
}

/** Пункт группы: при нажатии углы «набухают» — морфинг формы M3 Expressive. */
@Composable
private fun CardGroupItem(onClick: (() -> Unit)?, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // sub pages: every item is its own soft card (22 dp corners, squeezes a little when pressed);
    // Home keeps the joined group: 4 dp corners inside, that swell when pressed
    val sub = LocalSubpageLook.current != null
    val corner = animateDpAsState(
        if (pressed) (if (sub) 12.dp else 22.dp) else (if (sub) 22.dp else 4.dp),
        spring(dampingRatio = 0.6f, stiffness = 700f), label = "itemCorner"
    )
    val scale = animateFloatAsState(if (sub && pressed) 0.985f else 1f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "itemScale")
    // corner and scale are read only inside the layer: while an item moves it is not recomposed on every frame
    Box(
        Modifier.fillMaxWidth()
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                shape = RoundedCornerShape(corner.value)
                clip = true
            }
            .background(glassSurface(MaterialTheme.colorScheme.surfaceBright))
            .then(
                if (onClick != null) Modifier.clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
                else Modifier
            )
    ) { content() }
}

@Composable
internal fun IconBadge(icon: ImageVector, container: Color = if (LocalCleanSettings.current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer, tint: Color = if (LocalCleanSettings.current) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer, modifier: Modifier = Modifier) {
    val look = LocalSubpageLook.current
    if (look != null) {
        // sub pages: a soft cookie shape (a circle when expressive shapes are off), the same family as the Home cards
        val spec = remember(look.wavy) { if (look.wavy) WavySpec.of(ExpressiveShapePreset.COOKIE_12) else WavySpec.Circle }
        Box(modifier.size(40.dp).wavyBackground(spec, container), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        }
    } else Box(modifier.size(40.dp).clip(CircleShape).background(container), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
internal fun ItemTitle(icon: ImageVector, title: String, subtitle: String?, badge: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        IconBadge(icon, modifier = badge)
        Column(Modifier.weight(1f)) {
            Text(plain(tr(title)), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) {
                Text(tr(subtitle), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun ToggleItem(icon: ImageVector, title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    // new look: a switch with a short description is a tile; long descriptions stay full-width rows so nothing is cut
    if (LocalTileGrid.current && !LocalFlatSections.current && (subtitle == null || tr(subtitle).length <= 70)) {
        ToggleTile(icon, title, subtitle, checked, onChange)
        return
    }
    GroupItem(onClick = { onChange(!checked) }) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.weight(1f)) { ItemTitle(icon, title, subtitle, Modifier.spinOn(checked)) }
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                thumbContent = if (checked) {
                    { Icon(Icons.Rounded.Check, null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                } else null
            )
        }
    }
}

@Composable
internal fun ActionItem(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    GroupItem(onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.weight(1f)) { ItemTitle(icon, title, subtitle) }
            if (trailing != null) trailing()
            else if (LocalNewLook.current) Box(
                Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
            else Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The minus and plus of a slider. A plain round box: a Material icon button costs several times more to build, and a page has dozens of them. */
@Composable
private fun StepButton(icon: ImageVector, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(cs.secondaryContainer).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = cs.onSecondaryContainer) }
}

/**
 * Пока ползунок тянут — значение локальное; в настройки пишется один раз при отпускании.
 * New look: the name and the big value on one row, and under them the slider between a minus and a plus button
 * (each press moves it by one step, or by a twentieth of the range when the slider has no steps).
 */
@Composable
internal fun SliderItem(
    icon: ImageVector,
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String,
    onCommit: (Float) -> Unit,
    steps: Int = 0,
    onDrag: ((Float) -> Unit)? = null
) {
    var local by remember(value) { mutableFloatStateOf(value) }
    var lastPreview by remember { mutableLongStateOf(0L) }
    val newLook = LocalNewLook.current
    val onChange: (Float) -> Unit = { v ->
        local = v
        if (onDrag != null) {
            val now = SystemClock.uptimeMillis()
            if (now - lastPreview > 90L) {
                lastPreview = now
                onDrag(v)
            }
        }
    }
    GroupItem {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)) {
            if (newLook) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconBadge(icon)
                    Text(plain(tr(title)), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        format(local), style = if (LocalCleanSettings.current) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary
                    )
                }
                val stepSize = if (steps > 0) (range.endInclusive - range.start) / (steps + 1) else (range.endInclusive - range.start) / 20f
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    StepButton(Icons.Rounded.Remove) {
                        val v = (local - stepSize).coerceIn(range.start, range.endInclusive)
                        local = v
                        onCommit(v)
                    }
                    SettingsSlider(
                        value = local,
                        onValueChange = onChange,
                        onValueChangeFinished = { onCommit(local) },
                        valueRange = range,
                        steps = steps,
                        modifier = Modifier.weight(1f)
                    )
                    StepButton(Icons.Rounded.Add) {
                        val v = (local + stepSize).coerceIn(range.start, range.endInclusive)
                        local = v
                        onCommit(v)
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    IconBadge(icon)
                    Text(tr(title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Box(
                        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(format(local), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                SettingsSlider(
                    value = local,
                    onValueChange = onChange,
                    onValueChangeFinished = { onCommit(local) },
                    valueRange = range,
                    steps = steps,
                    modifier = Modifier.padding(start = 56.dp)
                )
            }
        }
    }
}

/** 12.1.0 alpha 35: true when the sliders and group titles of Settings are drawn wavy (set when a page opens, from Diagnostics). */
internal val LocalWavySliders = compositionLocalOf { false }

/** One wave line: the filled part of a slider is a wave that flattens out before the handle, the rest is a straight line with a gap. */
@Composable
internal fun WavyTrackLine(fraction: Float, active: Color, inactive: Color, modifier: Modifier = Modifier, handle: Boolean = false) {
    val phase = LocalWavePhase.current
    Canvas(modifier.fillMaxWidth().height(32.dp)) {
        val w = size.width
        val cy = size.height / 2f
        val stroke = 4.dp.toPx()
        val amp = 3.dp.toPx()
        val wave = 18.dp.toPx()
        val gap = 8.dp.toPx()
        val taper = 14.dp.toPx()
        val x = w * fraction.coerceIn(0f, 1f)
        val activeEnd = (x - gap).coerceAtLeast(0f)
        if (activeEnd > 0f) {
            val path = Path()
            var px = 0f
            path.moveTo(0f, cy - amp * minOf(1f, activeEnd / taper) * kotlin.math.sin(phase?.value ?: 0f))
            while (px < activeEnd) {
                px = minOf(px + 3f, activeEnd)
                val a = amp * minOf(1f, (activeEnd - px) / taper)
                path.lineTo(px, cy + a * kotlin.math.sin(px / wave * 6.2831855f - (phase?.value ?: 0f)))
            }
            drawPath(path, active, style = Stroke(width = stroke, cap = StrokeCap.Round))
        }
        val from = x + gap
        if (from < w) drawLine(inactive, Offset(from, cy), Offset(w, cy), strokeWidth = stroke, cap = StrokeCap.Round)
        if (handle) {
            val hx = x.coerceIn(3.dp.toPx(), w - 3.dp.toPx())
            drawLine(active, Offset(hx, cy - 11.dp.toPx()), Offset(hx, cy + 11.dp.toPx()), strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

/** A slider of the settings pages. With wavy sliders on, the track is [WavyTrackLine]; the thumb and the touch behaviour are the standard ones. */
@Composable
internal fun SettingsSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null
) {
    if (!LocalWavySliders.current) {
        Slider(
            value = value, onValueChange = onValueChange, modifier = modifier, valueRange = valueRange,
            steps = steps, onValueChangeFinished = onValueChangeFinished
        )
        return
    }
    val cs = MaterialTheme.colorScheme
    // material3 1.6: the slider with a custom track takes a SliderState (the value is still ours: it is written into the state each time)
    val state = remember(steps, valueRange) { SliderState(value, steps, valueRange) }
    state.value = value
    Slider(
        state = state, onValueChange = onValueChange, modifier = modifier,
        onValueChangeFinished = onValueChangeFinished,
        track = { st ->
            val span = st.trackRange.endInclusive - st.trackRange.start
            val f = if (span > 0f) (st.value - st.trackRange.start) / span else 0f
            WavyTrackLine(f, cs.primary, cs.secondaryContainer)
        }
    )
}

/** Связанная группа кнопок M3 Expressive: выбранная кнопка становится «таблеткой» и шире соседей. */
@Composable
internal fun ButtonGroup(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) =
    ButtonGroupFit(options, selected, false, onSelect)

/** [ButtonGroup] with an option: [fitLabels] makes a long name get a wider button than a short one, so nothing is cut. */
@Composable
internal fun ButtonGroupFit(options: List<Pair<String, String>>, selected: String, fitLabels: Boolean, onSelect: (String) -> Unit) {
    // connected button group из M3 Expressive: крайние кнопки скруглены снаружи, выбранная становится «пилюлей»
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, (id, label) ->
            ToggleButton(
                checked = id == selected,
                onCheckedChange = { onSelect(id) },
                // fitLabels: a long name (System default) gets a wider button than a short one, so nothing is cut
                modifier = Modifier.weight(if (fitLabels) tr(label).length.coerceIn(6, 16).toFloat() else 1f).semantics { role = Role.RadioButton },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = 6.dp)
            ) {
                Text(tr(label), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun ChoiceItem(icon: ImageVector, title: String, subtitle: String?, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) =
    ChoiceItemFit(icon, title, subtitle, options, selected, false, onSelect)

@Composable
internal fun ChoiceItemFit(
    icon: ImageVector, title: String, subtitle: String?, options: List<Pair<String, String>>, selected: String,
    fitLabels: Boolean, onSelect: (String) -> Unit
) {
    GroupItem {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ItemTitle(icon, title, subtitle)
            // много вариантов в одну строку не помещаются — по два в ряд
            if (options.size > 4) options.chunked(2).forEach { ButtonGroup(it, selected, onSelect) }
            else ButtonGroupFit(options, selected, fitLabels, onSelect)
        }
    }
}

/** Живой мини-предпросмотр клавиатуры: цвета, фон, форма, шрифт и размеры берутся из настроек. */
@Composable
internal fun StylePreview(settings: KeyboardSettings, spec: WavySpec, live: PreviewLive? = null) {
    val palette = rememberKeyPalette(settings)
    val font = LocalKeyFont.current
    val weight = LocalKeyWeight.current
    val image = if (settings.hasBackgroundImage) rememberBackgroundBitmap(settings.bgImageVersion) else null
    val keyH = (settings.keyHeightDp * 0.9f).dp
    val gap = settings.keySpacingDp.dp
    val corner = settings.cornerRadiusDp.dp
    val labelSize = (20f * settings.keyLabelScale).sp
    Box(Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(24.dp)).background(palette.background)) {
        if (image != null) {
            KeyboardPhoto(image, settings, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(palette.background.copy(alpha = settings.bgDim)))
        }
        Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(settings.rowSpacingDp.dp)) {
            if (settings.showHeader) {
                Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(38.dp).wavyBackground(spec, palette.accent), contentAlignment = Alignment.Center) {
                        GlyphIcon(Glyph.GRID, palette.onAccent, 18.dp)
                    }
                    if (settings.showSuggestions) {
                        listOf("как", "привет", "дела").forEachIndexed { i, w ->
                            Box(
                                Modifier.weight(1f).height(34.dp).clip(CircleShape).background(if (i == 1) palette.accentSoft else palette.func),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    w, color = if (i == 1) palette.onAccentSoft else palette.onFunc, fontFamily = font,
                                    fontWeight = if (i == 1) FontWeight.ExtraBold else FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1
                                )
                            }
                        }
                    } else {
                        Box(Modifier.weight(1f).height(34.dp).clip(CircleShape).background(palette.func))
                    }
                    if (settings.showMicButton) {
                        Box(Modifier.size(38.dp).wavyBackground(spec, palette.accent), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Mic, null, tint = palette.onAccent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(keyH), horizontalArrangement = Arrangement.spacedBy(gap)) {
                (if (I18n.isEnglish) listOf("h", "e", "l", "l", "o", "!") else listOf("п", "р", "и", "в", "е", "т")).forEachIndexed { i, ch ->
                    val pressed = if (live != null) live.keys[i].down else i == 2
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                    Box(
                        Modifier.fillMaxSize()
                            .liveKey(live, i)
                            .clip(if (pressed) CircleShape else RoundedCornerShape(corner))
                            // без подложки в предпросмотре видны только буквы, как и на самой клавиатуре
                            .background(if (pressed) palette.accent else if (settings.keyBackground) palette.letter else Color.Transparent)
                            .then(
                                if (settings.showKeyBorders) Modifier.border(1.dp, palette.outline, RoundedCornerShape(corner)) else Modifier
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(ch, color = if (pressed) palette.onAccent else palette.onLetter, fontFamily = font, fontWeight = weight, fontSize = labelSize)
                        if (settings.showHints && !pressed) {
                            val hint = hintFor(ch, KeyVariantsCatalog.getVariantsFor(ch, false))
                            if (hint != null) {
                                Text(
                                    hint, Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 4.dp),
                                    color = palette.onLetter.copy(alpha = 0.5f), fontSize = 8.sp, fontFamily = font
                                )
                            }
                        }
                    }
                    if (live != null) LiveBubble(live, i, ch, palette.accent, palette.onAccent)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(keyH), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Box(Modifier.weight(1.3f).fillMaxHeight().liveKey(live, 6).clip(RoundedCornerShape(corner)).background(palette.accentSoft), contentAlignment = Alignment.Center) {
                    GlyphIcon(Glyph.SHIFT, palette.onAccentSoft, 20.dp)
                }
                if (settings.showEmojiKey) {
                    Box(Modifier.weight(1.1f).fillMaxHeight().liveKey(live, 7).clip(RoundedCornerShape(corner)).background(palette.letter), contentAlignment = Alignment.Center) {
                        GlyphIcon(Glyph.EMOJI, palette.onLetter, 22.dp)
                    }
                }
                Box(Modifier.weight(3f).fillMaxHeight().liveKey(live, 8).clip(CircleShape).background(palette.func), contentAlignment = Alignment.Center) {
                    Text(if (I18n.isEnglish) "English" else "Русский", color = palette.onFunc.copy(alpha = 0.72f), fontFamily = font, fontWeight = weight, fontSize = 13.sp)
                }
                Box(Modifier.weight(1.3f).fillMaxHeight().liveKey(live, 9).clip(CircleShape).background(palette.func), contentAlignment = Alignment.Center) {
                    GlyphIcon(Glyph.BACKSPACE, palette.onFunc, 20.dp)
                }
                Box(Modifier.weight(1.6f).fillMaxHeight().liveKey(live, 10, washKey = true).clip(RoundedCornerShape(corner)).background(palette.accent).liveWash(live, 10, corner), contentAlignment = Alignment.Center) {
                    GlyphIcon(Glyph.ARROW, palette.onAccent, 22.dp)
                }
            }
        }
    }
}

/** Плитка категории на главном экране: иконка в фигуре Expressive своего цвета. */
@Composable
internal fun CategoryTile(page: SettingsPage, index: Int, selected: Boolean = false, expressive: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (index % 3) {
        0 -> cs.primaryContainer to cs.onPrimaryContainer
        1 -> cs.secondaryContainer to cs.onSecondaryContainer
        else -> cs.tertiaryContainer to cs.onTertiaryContainer
    }
    // «expressive» comes from the home screen once, instead of every tile watching all settings
    val spec = remember(page, expressive) { if (expressive) WavySpec.of(page.shape) else WavySpec.Circle }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val rot by animateFloatAsState(if (pressed) 40f else 0f, spring(dampingRatio = 0.5f, stiffness = 300f), label = "tileRot")
    // выбранный пункт (две панели на планшете) — primaryContainer и 16 dp на всех углах, как в спецификации списков M3
    val corner = animateDpAsState(if (pressed) 22.dp else if (selected) 16.dp else 4.dp, spring(dampingRatio = 0.6f, stiffness = 700f), label = "tileCorner")
    val tileBg = androidx.compose.animation.animateColorAsState(if (selected) cs.primaryContainer else glassSurface(cs.surfaceBright), label = "tileBg")
    Row(
        Modifier.fillMaxWidth().roundedLayer { corner.value }.drawBehind { drawRect(tileBg.value) }
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(Modifier.size(48.dp).wavyBackground(spec, bg) { rot }, contentAlignment = Alignment.Center) {
            Icon(page.icon, null, tint = fg, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(tr(page.title), style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            Text(tr(page.subtitle), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = cs.onSurfaceVariant)
    }
}

// ----------------------------------------------------------------------- home cards (phones)

/** Remembers that the home entrance animation already played in this app run, so coming back to Home does not replay it. */
internal object HomeIntro { var played = false }

// ----------------------------------------------------------------------- выбор цвета

internal val SWATCHES = listOf(
    0xFF6750A4, 0xFF8E4EC6, 0xFFB5338A, 0xFFD32F5B, 0xFFE5484D, 0xFFF76B15,
    0xFFFFA000, 0xFFE2B714, 0xFF8BC34A, 0xFF30A46C, 0xFF12A594, 0xFF00A2C7,
    0xFF0090FF, 0xFF3E63DD, 0xFF5B5BD6, 0xFF795548, 0xFF607D8B, 0xFF1C1B1F
).map { it.toInt() }

/** Цвет в виде «печеньки» с галочкой, если выбран. */
@Composable
internal fun ColorDot(color: Color, selected: Boolean, size: Dp = 44.dp, onClick: () -> Unit) {
    val full = KeyboardPrefs.observe().value.shapeAmount == ShapeAmount.FULL
    val spec = remember(full) { if (full) WavySpec(ShapeProfile.SINE, 9, 0.07f) else WavySpec.Circle }
    val scale by animateFloatAsState(if (selected) 1f else 0.86f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "dotScale")
    val rot by animateFloatAsState(if (selected) 40f else 0f, spring(dampingRatio = 0.6f, stiffness = 200f), label = "dotRot")
    Box(
        Modifier.size(size).graphicsLayer {
            scaleX = scale
            scaleY = scale
        }.wavyBackground(if (selected) spec else WavySpec.Circle, color) { rot }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (selected) Icon(Icons.Rounded.Check, null, tint = contentColorFor(color), modifier = Modifier.size(20.dp))
    }
}

/** Полоса с градиентом и бегунком: тап или перетаскивание задают значение 0..1. */
@Composable
internal fun GradientBar(value: Float, brush: Brush, thumb: Color, onChange: (Float) -> Unit) {
    val cb by rememberUpdatedState(onChange)
    Box(
        Modifier.fillMaxWidth().height(32.dp).clip(CircleShape).background(brush)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    cb((down.position.x / w).coerceIn(0f, 1f))
                    while (true) {
                        val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        ch.consume()
                        cb((ch.position.x / w).coerceIn(0f, 1f))
                    }
                }
            }
            .drawWithContent {
                drawContent()
                val r = size.height / 2f
                val x = r + (size.width - 2 * r) * value.coerceIn(0f, 1f)
                drawCircle(Color.White, r - 3.dp.toPx(), Offset(x, r))
                drawCircle(thumb, r - 7.dp.toPx(), Offset(x, r))
            }
    )
}

internal fun hsvColor(h: Float, s: Float, v: Float): Color = Color(AndroidColor.HSVToColor(floatArrayOf(h, s, v)))

@Composable
internal fun ColorPickerDialog(
    title: String,
    initial: Int,
    allowAuto: Boolean,
    onDismiss: () -> Unit,
    withAlpha: Boolean = false,
    autoLabel: String = "Авто",
    onPick: (Int) -> Unit
) {
    val start = remember { FloatArray(3).also { AndroidColor.colorToHSV(if (initial == 0) 0xFF6750A4.toInt() else initial, it) } }
    var h by remember { mutableFloatStateOf(start[0]) }
    var s by remember { mutableFloatStateOf(start[1]) }
    var v by remember { mutableFloatStateOf(start[2]) }
    var alpha by remember { mutableFloatStateOf(if (initial == 0 || !withAlpha) 1f else (initial ushr 24) / 255f) }
    val color = hsvColor(h, s, v).copy(alpha = alpha)
    var hex by remember { mutableStateOf(String.format("%06X", color.toArgb() and 0xFFFFFF)) }
    fun setFrom(argb: Int) {
        val t = FloatArray(3)
        AndroidColor.colorToHSV(argb, t)
        h = t[0]; s = t[1]; v = t[2]
        hex = String.format("%06X", argb and 0xFFFFFF)
    }
    fun syncHex() {
        hex = String.format("%06X", hsvColor(h, s, v).toArgb() and 0xFFFFFF)
    }
    val cs = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val spec = remember { WavySpec(ShapeProfile.SINE, 12, 0.06f) }
                    Box(Modifier.size(72.dp).wavyBackground(spec, color), contentAlignment = Alignment.Center) {
                        Text(tr("Аа"), color = contentColorFor(color), fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                    }
                    OutlinedTextField(
                        value = hex,
                        onValueChange = { t ->
                            val clean = t.removePrefix("#").uppercase().filter { it in "0123456789ABCDEF" }.take(6)
                            hex = clean
                            if (clean.length == 6) {
                                val argb = (0xFF000000 or clean.toLong(16)).toInt()
                                val tmp = FloatArray(3)
                                AndroidColor.colorToHSV(argb, tmp)
                                h = tmp[0]; s = tmp[1]; v = tmp[2]
                            }
                        },
                        prefix = { Text("#") },
                        singleLine = true,
                        label = { Text("HEX") },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(tr("Оттенок"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                GradientBar(h / 360f, remember { Brush.horizontalGradient((0..6).map { hsvColor(it * 60f, 1f, 1f) }) }, hsvColor(h, 1f, 1f)) {
                    h = it * 360f
                    syncHex()
                }
                Text(tr("Насыщенность"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                GradientBar(s, Brush.horizontalGradient(listOf(hsvColor(h, 0f, v), hsvColor(h, 1f, v))), color) {
                    s = it
                    syncHex()
                }
                Text(tr("Яркость"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                GradientBar(v, Brush.horizontalGradient(listOf(Color.Black, hsvColor(h, s, 1f))), color) {
                    v = it
                    syncHex()
                }
                if (withAlpha) {
                    Text(tr("Непрозрачность") + " · ${(alpha * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                    GradientBar(alpha, Brush.horizontalGradient(listOf(hsvColor(h, s, v).copy(alpha = 0f), hsvColor(h, s, v))), color) { alpha = it }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SWATCHES.chunked(6).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            row.forEach { c -> ColorDot(Color(c), c == color.copy(alpha = 1f).toArgb(), 38.dp) { setFrom(c) } }
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onPick(color.toArgb()) }) { Text(tr("Готово")) } },
        dismissButton = {
            Row {
                if (allowAuto) TextButton(onClick = { onPick(0) }) { Text(tr(autoLabel)) }
                TextButton(onClick = onDismiss) { Text(tr("Отмена")) }
            }
        }
    )
}

/** Строка «элемент → цвет»; «Авто» показывает цвет темы пунктиром. */
@Composable
internal fun ColorRow(title: String, value: Int, auto: Color, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    GroupItem(onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val shown = if (value == 0) auto else Color(value)
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(shown)
                    .border(1.dp, cs.outlineVariant, RoundedCornerShape(14.dp))
            )
            Column(Modifier.weight(1f)) {
                Text(tr(title), style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                Text(
                    if (value == 0) tr("Авто (из темы)") else "#" + String.format("%06X", value and 0xFFFFFF),
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
                )
            }
            Icon(Icons.Rounded.Edit, null, tint = cs.onSurfaceVariant)
        }
    }
}

@Composable
internal fun TextInputDialog(title: String, initial: String, hint: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(title)) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                placeholder = { Text(tr(hint)) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = { Button(onClick = { onDone(text.trim()) }) { Text(tr("Сохранить")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена")) } }
    )
}

@Composable
internal fun InfoCard(icon: ImageVector, text: String) {
    val cs = MaterialTheme.colorScheme
    // Same surface as every other card of the panel (translucent over a wallpaper, solid without one);
    // a solid tonal fill made the notes look like a foreign block next to the glass cards.
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(glassSurface(cs.surfaceBright)).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = cs.primary)
        Text(tr(text), style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
    }
}
