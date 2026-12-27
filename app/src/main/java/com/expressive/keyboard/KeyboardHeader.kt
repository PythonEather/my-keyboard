@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class
)

package com.expressive.keyboard

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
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
import androidx.compose.foundation.gestures.scrollBy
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

// ============================================================================
// ВЕРХНЯЯ СТРОКА: ПОДСКАЗКИ, АВТОЗАПОЛНЕНИЕ, ПАНЕЛЬ ИНСТРУМЕНТОВ
// ============================================================================

/** Что сейчас в строке над клавиатурой. */
internal enum class HeaderMode { TOOLS, CANDIDATES, INLINE, OFFER, CALCULATION, SUGGESTIONS }

@Composable
internal fun HeaderBar(
    state: KeyboardState,
    actions: KeyboardActions,
    settings: KeyboardSettings,
    palette: KeyPalette,
    font: FontFamily,
    spec: WavySpec
) {
    val panel = state.panel
    val candidates = state.candidates
    val showCandidates = candidates.isNotEmpty() && (panel == ActivePanel.KEYBOARD)
    // пароли и логины от службы автозаполнения — пока ничего не набрано; потом уступают подсказкам слов
    val inline = state.inlineSuggestions.takeIf {
        it.isNotEmpty() && panel == ActivePanel.KEYBOARD && !state.toolbarOpen && !showCandidates &&
            state.suggestions.none { c -> !c.isEmpty && !c.isUndo && c.isKeepExact && c.isPrimary }
    }
    // только что скопированное — предложить вставить, даже если подсказки выключены
    val offer = state.clipOffer.takeIf { inline == null && panel == ActivePanel.KEYBOARD && !state.toolbarOpen && !showCandidates && !settings.clipOfferTop && settings.topBarMode == TopBarMode.PLAIN }
    // пустое поле — меню функций вместо подсказок
    // в переводчике — подсказки для набираемого там слова
    val translating = panel == ActivePanel.TRANSLATE && settings.showSuggestions
    // 12.2.1 beta 19: while editing without a pinned toolbar the toolbar stays here, it holds the button that ends editing
    val editing = KeyEdit.on && panel == ActivePanel.KEYBOARD
    val holdTools = editing && !settings.pinnedTools
    val tools = holdTools || !showCandidates && offer == null && inline == null &&
        (state.toolbarOpen || (!translating && (panel != ActivePanel.KEYBOARD || !settings.showSuggestions || (state.fieldEmpty && !state.toolsDismissed && !settings.pinnedTools))))
    val headerH = (if (settings.landscape) settings.headerHeightDp - 8f else settings.headerHeightDp).dp
    val button = headerH - 2.dp
    val skinButtons = LocalSkin.current?.buttons
    val btnFg = skinButtons?.let { it.text ?: palette.onFunc } ?: palette.onAccent
    val headerButton: @Composable (() -> Unit, (() -> Unit)?, @Composable BoxScope.() -> Unit) -> Unit = { onClick, onLong, content ->
        if (skinButtons != null) SkinButton(skinButtons, palette, button, onClick, onLong, content)
        else CookieButton(spec, palette.accent, button, onClick, onLong, content)
    }
    val context = LocalContext.current
    // «подсказкам вся ширина»: пока в строке есть слова, кнопки меню и микрофона уходят
    val wordsShown = panel == ActivePanel.KEYBOARD && !tools && !showCandidates && inline == null && offer == null &&
        state.suggestions.any { !it.isEmpty }
    val sideHidden = settings.suggestionsFullWidth && wordsShown
    val sideButton: @Composable (String) -> Unit = { act ->
            // beta 69: where the button is, so the text styles panel grows out of it and closes back into it
            val micCoords = remember { arrayOfNulls<LayoutCoordinates>(1) }
            val onMic: () -> Unit = when (act) {
                "STYLE" -> { { PanelMorph.note(ActivePanel.TEXT_STYLE, micCoords[0], color = palette.accent); actions.togglePanel(ActivePanel.TEXT_STYLE) } }
                "EMOJI" -> { { actions.togglePanel(ActivePanel.EMOJI) } }
                "CLIPBOARD" -> { { actions.togglePanel(ActivePanel.CLIPBOARD) } }
                "TRANSLATE" -> { { actions.togglePanel(ActivePanel.TRANSLATE) } }
                "GIF" -> { { actions.togglePanel(ActivePanel.GIF) } }
                "UNDO" -> { { actions.editKey("undo") } }
                "HIDE" -> { { actions.hideKeyboard() } }
                "LANG" -> { { actions.switchLanguage() } }
                else -> { { actions.togglePanel(ActivePanel.VOICE) } }
            }
            // удержание — Rambler: диктовка без спешки, ИИ убирает «э-э», повторы и оговорки (у микрофона);
            // у других действий удержание — обычный голосовой ввод, чтобы он не потерялся совсем
            val onRambler: () -> Unit = if (act == "VOICE") { { actions.rambler() } } else { { actions.togglePanel(ActivePanel.VOICE) } }
            val micIcon = when (act) {
                "EMOJI" -> Icons.Rounded.EmojiEmotions
                "CLIPBOARD" -> Icons.Rounded.ContentPaste
                "TRANSLATE" -> Icons.Rounded.Translate
                "GIF" -> Icons.Rounded.Gif
                "UNDO" -> Icons.AutoMirrored.Rounded.Undo
                "HIDE" -> Icons.Rounded.KeyboardHide
                "LANG" -> Icons.Rounded.Language
                "STYLE" -> Icons.Rounded.TextFields
                else -> Icons.Outlined.Mic
            }
            val mic: @Composable BoxScope.() -> Unit = {
                Box(Modifier.matchParentSize().onGloballyPositioned { micCoords[0] = it })
                when (act) {
                    // with a style on, the button shows "Aa" written in that style, so it is seen at a glance that typing is styled
                    "STYLE" -> {
                        val sid = state.textStyle
                        if (sid != null) {
                            Text(
                                TextStyles.apply(sid, "Aa"), color = btnFg, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, softWrap = false
                            )
                        } else Icon(micIcon, null, tint = btnFg, modifier = Modifier.size(22.dp))
                    }
                    "VOICE" -> SlotIcon("mic", btnFg, 22.dp) { Icon(micIcon, null, tint = btnFg, modifier = Modifier.size(22.dp)) }
                    "LANG" -> SlotIcon("globe", btnFg, 22.dp) { Icon(micIcon, null, tint = btnFg, modifier = Modifier.size(22.dp)) }
                    else -> Icon(micIcon, null, tint = btnFg, modifier = Modifier.size(22.dp))
                }
            }
            headerButton(onMic, onRambler, mic)
    }
    // 12.2.1 beta 19: the order of the top bar, changed by dragging its buttons in edit mode
    var order by remember(settings.headerCfg.order) { mutableStateOf(HeaderOrder.parse(settings.headerCfg.order)) }
    val centers = remember { HashMap<String, Float>() }
    val jiggle = rememberJiggle(editing && settings.panelAnimations)
    val slot: @Composable (String, @Composable () -> Unit) -> Unit = { id, content ->
        EditSlot(
            editing, jiggle, if (id == "extra") -1f else 1f,
            onCenter = { centers[id] = it },
            onTick = { actions.keyTick() },
            onDrop = { x ->
                val next = HeaderOrder.move(order, id, x, centers.filterKeys { k ->
                    k == "bar" || k == "menu" && settings.toolsButton || k == "mic" && settings.showMicButton ||
                        k == "extra" && settings.headerCfg.extraAction != "OFF"
                })
                val changed = next != order
                if (changed) {
                    order = next
                    KeyboardPrefs.edit(context) { putString("header_order", next.joinToString(",")) }
                }
                changed
            },
            content = content
        )
    }
    val incognitoBadge: @Composable BoxScope.() -> Unit = {
        if (panel == ActivePanel.KEYBOARD && (settings.incognito || state.fieldIncognito)) {

                Box(
                    Modifier.align(Alignment.TopEnd).size(18.dp).clip(CircleShape).background(palette.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    SlotIcon("incognito", palette.onAccentSoft, 12.dp) {
                        Icon(Icons.Rounded.VisibilityOff, null, tint = palette.onAccentSoft, modifier = Modifier.size(12.dp))
                    }
                }
            }
    }
    val menuButton: @Composable (Boolean) -> Unit = { badge ->
        Box(contentAlignment = Alignment.Center) {
            headerButton({ actions.headerMenu() }, {
                // удержание на клавиатуре: по настройке — панель функций строкой над подсказками или панель редактирования
                if (panel == ActivePanel.KEYBOARD) {
                    if (settings.toolsLongPress == "EDIT_BAR") KeyboardPrefs.edit(context) { putBoolean("edit_bar", !settings.editBar) }
                    else KeyboardPrefs.edit(context) { putBoolean("pinned_tools", !settings.pinnedTools) }
                }
            }) {
                if (panel != ActivePanel.KEYBOARD) {
                    SlotIcon("back", btnFg, 22.dp) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = btnFg, modifier = Modifier.size(22.dp)) }
                } else {
                    SlotIcon("menu", btnFg, 22.dp) { GlyphIcon(Glyph.GRID, btnFg, 22.dp) }
                }
            }
            // значок инкогнито: включён в клавиатуре или приложение (вкладка инкогнито) просит ничего не запоминать
            if (badge) incognitoBadge()
        }
    }
    // 12.2.1 beta 40: the side buttons as one stack. Edit keys shows them apart, so they can still be moved
    val sideIds = order.filter {
        it == "menu" && settings.toolsButton || it == "mic" && settings.showMicButton ||
            it == "extra" && settings.headerCfg.extraAction != "OFF"
    }
    val stacked = settings.headerCfg.stack && !editing && !sideHidden && sideIds.size > 1
    Row(
        modifier = Modifier.fillMaxWidth().height(headerH),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (sideHidden) 0.dp else 6.dp)
    ) {
        for (part in order) key(part) {
            if (stacked && part != "bar") {
                if (part == sideIds.first()) {
                    // in a panel the stack turns into the back button
                    if (panel != ActivePanel.KEYBOARD) menuButton(true)
                    else ButtonStack(
                        sideIds, settings.headerCfg.stackTop, button, palette.onFunc,
                        onTick = { actions.keyTick() },
                        onTurned = { id -> KeyboardPrefs.edit(context) { putString("button_stack_top", id) } },
                        card = { id ->
                            when (id) {
                                "menu" -> menuButton(false)
                                "mic" -> sideButton(settings.micAction)
                                else -> sideButton(settings.headerCfg.extraAction)
                            }
                        },
                        overlay = incognitoBadge,
                    )
                }
            } else when (part) {
                "menu" -> {
        // кнопку панели функций можно убрать; «назад» в панелях остаётся всегда
        if ((panel != ActivePanel.KEYBOARD || settings.toolsButton) && !sideHidden) slot("menu") { menuButton(true) }
                }
                "bar" -> {
        val hideOnSwipe = settings.swipeDownHide && panel == ActivePanel.KEYBOARD
        val cActionsHide by rememberUpdatedState(actions)
        // 12.2.1 beta 20: with frosted keys the middle strip is frosted too, its icons were hard to read over the sharp video
        val barFrost = LocalFrostKeys.current
        val barKey = remember { Any() }
        if (barFrost) DisposableEffect(barKey) { onDispose { FrostKeys.remove(barKey) } }
        Box(
            Modifier.weight(1f).fillMaxHeight().onGloballyPositioned { centers["bar"] = it.positionInRoot().x + it.size.width / 2f }.then(
                if (barFrost) Modifier.onGloballyPositioned { FrostKeys.put(barKey, it, it.size.height / 2f) } else Modifier
            ).then(
                if (!hideOnSwipe) Modifier else Modifier.pointerInput(Unit) {
                    // свайп вниз закрывает клавиатуру; события не забираем — подсказки и их прокрутка работают как раньше
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val threshold = 28.dp.toPx()
                        var fired = false
                        while (!fired) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            val dy = ch.position.y - down.position.y
                            val dx = kotlin.math.abs(ch.position.x - down.position.x)
                            if (dy > threshold && dy > dx * 1.5f) {
                                fired = true
                                cActionsHide.hideKeyboard()
                            } else if (dx > threshold * 1.5f) break
                        }
                    }
                }
            ),
            contentAlignment = Alignment.Center
        ) {
            val mode = when {
                holdTools -> HeaderMode.TOOLS
                panel == ActivePanel.KEYBOARD && !state.toolbarOpen && settings.inlineCalculator && state.calculation != null -> HeaderMode.CALCULATION
                tools -> HeaderMode.TOOLS
                showCandidates -> HeaderMode.CANDIDATES
                inline != null -> HeaderMode.INLINE
                offer != null -> HeaderMode.OFFER
                else -> HeaderMode.SUGGESTIONS
            }
            // каждое состояние рисует только своё: раньше уходящая строка на время перехода показывала то же,
            // что и новая, — две копии поверх друг друга мелькали
            val content: @Composable (HeaderMode) -> Unit = { m ->
                when (m) {
                    HeaderMode.TOOLS -> ToolbarPill(state, actions, settings, palette)
                    HeaderMode.CANDIDATES -> CandidateStrip(candidates, actions, palette, font)
                    HeaderMode.INLINE -> inline?.let { InlineSuggestionStrip(it) }
                    HeaderMode.OFFER -> state.clipOffer?.let { ClipOfferStrip(it, actions, palette, font, secret = state.clipOfferSecret) }
                    HeaderMode.CALCULATION -> state.calculation?.let {
                        SuggestionStrip(listOf(SuggestionChipModel.EMPTY, it, SuggestionChipModel.EMPTY), actions, palette, font)
                    }
                    HeaderMode.SUGGESTIONS -> SuggestionStrip(state.suggestions, actions, palette, font)
                }
            }
            if (settings.panelAnimations && mode != HeaderMode.INLINE) {
                AnimatedContent(
                    targetState = mode,
                    transitionSpec = {
                        // окно только появилось — без анимации; иначе короткое проявление
                        if (state.instantUi) EnterTransition.None togetherWith ExitTransition.None
                        // старая строка гаснет ДО того, как проявляется новая: раньше обе шли одновременно, и иконки панели
                        // просвечивали сквозь подсказки; без обрезки по размеру углы плашек остаются скруглёнными
                        else (fadeIn(tween(100, delayMillis = 70)) togetherWith fadeOut(tween(70))) using SizeTransform(clip = false)
                    },
                    label = "headerSwap"
                ) { m -> content(m) }
            } else content(mode)
        }
                }
                "mic" -> if (settings.showMicButton && !sideHidden) slot("mic") { sideButton(settings.micAction) }
                "extra" -> if (settings.headerCfg.extraAction != "OFF" && !sideHidden) slot("extra") { sideButton(settings.headerCfg.extraAction) }
            }
            Unit
        }
    }
}

@Composable
internal fun SuggestionStrip(chips: List<SuggestionChipModel>, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    val skin = LocalSkin.current
    if (skin?.plainChips == true) {
        val plainFg = skin.chips?.text ?: palette.onLetter
        PlainSuggestionStrip(chips, actions, plainFg, font, skin.chips?.pressedText ?: plainFg)
        return
    }
    val chipStyle = skin?.chips
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until 3) {
            val chip = chips.getOrNull(i) ?: SuggestionChipModel.EMPTY
            val primary = i == 1
            val fg = chipStyle?.let { if (primary) it.pressedText ?: it.text else it.text } ?: if (primary) palette.onAccentSoft else palette.onFunc
            val interaction = remember { MutableInteractionSource() }
            val down by interaction.collectIsPressedAsState()
            val corner by animateDpAsState(if (down) 10.dp else 20.dp, spring(dampingRatio = 0.6f, stiffness = 800f), label = "chipCorner")
            val chipFill = chipStyle?.let { if (primary && it.pressedFill != null) it.copy(fill = it.pressedFill) else it }
            Box(
                modifier = Modifier
                    // длинное слово получает больше места, короткие соседи — меньше
                    .weight((if (primary) 1.15f else 1f) * chipWeight(chip))
                    .height(40.dp)
                    .chipBackground(chipFill, if (primary) palette.accentSoft else palette.func, RoundedCornerShape(corner))
                    .combinedClickable(
                        interactionSource = interaction,
                        indication = null,
                        enabled = !chip.isEmpty,
                        // долгое нажатие — забыть выученное слово
                        onLongClick = { if (!chip.isEmoji) actions.forgetSuggestion(chip.commitWord) }
                    ) { actions.pickSuggestion(chip) }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                FitText(
                    text = if (chip.isEmpty) "…" else chip.displayText,
                    color = if (chip.isEmpty) fg.copy(alpha = 0.5f) else fg,
                    font = font,
                    maxSize = if (chip.isEmoji) 21f else 15f,
                    weight = if (primary) FontWeight.ExtraBold else FontWeight.SemiBold
                )
            }
        }
    }
}

/**
 * Улучшение текста в стиле Material You: клавиши мягко притушены, в центре — тональная плашка
 * с морфящимся индикатором (как LoadingIndicator из Material 3 Expressive). Готово — индикатор
 * сменяется галочкой, плашка ненадолго задерживается и уходит.
 */
@Composable
internal fun BoxScope.AiGlowOverlay(busy: Boolean, done: Int, palette: KeyPalette, font: FontFamily?) {
    var doneShown by remember { mutableStateOf(false) }
    LaunchedEffect(done) {
        if (done == 0) return@LaunchedEffect
        doneShown = true
        delay(900)
        doneShown = false
    }
    val visible = busy || doneShown
    val scrim by animateFloatAsState(if (visible) 1f else 0f, tween(if (visible) 250 else 400), label = "aiScrim")
    if (scrim > 0.001f) Box(Modifier.matchParentSize().background(palette.background.copy(alpha = 0.55f * scrim)))
    AnimatedVisibility(
        visible,
        Modifier.align(Alignment.Center),
        enter = fadeIn(tween(200)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.8f),
        exit = fadeOut(tween(250)) + scaleOut(tween(250), targetScale = 0.92f)
    ) {
        Row(
            Modifier
                .shadow(6.dp, RoundedCornerShape(50), clip = false)
                .clip(RoundedCornerShape(50))
                .glassFill(palette.accentSoft, RoundedCornerShape(50))
                .padding(start = 14.dp, end = 22.dp, top = 12.dp, bottom = 12.dp)
                .animateContentSize(spring(stiffness = Spring.StiffnessMedium)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Crossfade(doneShown && !busy, label = "aiState") { ok ->
                Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                    if (ok) {
                        Box(Modifier.size(28.dp).clip(CircleShape).background(palette.accent), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Check, null, tint = palette.onAccent, modifier = Modifier.size(20.dp))
                        }
                    } else MorphIndicator(palette.accent, Modifier.size(30.dp))
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                tr(if (doneShown && !busy) "Готово" else "Улучшаю текст…"),
                color = palette.onAccentSoft, fontFamily = font, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1
            )
        }
    }
}

/** Индикатор загрузки M3 Expressive: фигура, которая вращается и перетекает между формами MaterialShapes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MorphIndicator(color: Color, modifier: Modifier) {
    LoadingIndicator(modifier = modifier, color = color)
}

/** Пароли и логины от службы автозаполнения: система сама рисует чипы, мы их только расставляем. */
@Composable
internal fun InlineSuggestionStrip(views: List<android.view.View>) {
    // подсказки автозаполнения рисует система на отдельной поверхности поверх окна: обрезка Compose на неё
    // не действует, и при прокрутке они наезжали на кнопки меню и микрофона. Поэтому без прокрутки:
    // показываем только те, что целиком помещаются, остальные уводим за пределы экрана
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    androidx.compose.ui.layout.Layout(
        content = {
            for (v in views) {
                key(v) {
                    androidx.compose.ui.viewinterop.AndroidView(
                        factory = { (v.parent as? android.view.ViewGroup)?.removeView(v); v },
                        modifier = Modifier.wrapContentSize()
                    )
                }
            }
        },
        modifier = Modifier.fillMaxWidth().height(40.dp).clipToBounds()
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            var x = 0
            var hidden = false
            for (p in placeables) {
                val y = (constraints.maxHeight - p.height) / 2
                if (!hidden && x + p.width <= constraints.maxWidth) {
                    p.place(x, y)
                    x += p.width + gap
                } else {
                    hidden = true
                    p.place(OFFSCREEN_PX, y)
                }
            }
        }
    }
}

/** Куда уводить подсказки, которые не поместились: за любой экран. */
private const val OFFSCREEN_PX = 100_000

/** Панель редактирования: курсор, выделение, копировать и вставить. Стрелки повторяются при удержании. */
@Composable
internal fun EditBar(state: KeyboardState, actions: KeyboardActions, palette: KeyPalette) {
    val tint = LocalSkin.current?.buttons?.text ?: palette.onFunc
    Row(
        Modifier.fillMaxWidth().height(40.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        EditButton(Icons.Rounded.FirstPage, "home", tint, palette, actions)
        EditButton(Icons.Rounded.SelectAll, "select_all", tint, palette, actions)
        EditButton(Icons.Rounded.KeyboardArrowUp, "up", tint, palette, actions, repeat = true)
        EditButton(Icons.Rounded.KeyboardArrowLeft, "left", tint, palette, actions, repeat = true)
        EditButton(Icons.Rounded.TextFields, "select", tint, palette, actions, selected = state.selectMode)
        EditButton(Icons.Rounded.KeyboardArrowRight, "right", tint, palette, actions, repeat = true)
        EditButton(Icons.Rounded.KeyboardArrowDown, "down", tint, palette, actions, repeat = true)
        EditButton(Icons.Rounded.ContentCut, "cut", tint, palette, actions)
        EditButton(Icons.Rounded.ContentCopy, "copy", tint, palette, actions)
        EditButton(Icons.Rounded.ContentPaste, "paste", tint, palette, actions)
        EditButton(Icons.AutoMirrored.Rounded.Backspace, "backspace", tint, palette, actions, repeat = true)
        EditButton(Icons.Rounded.LastPage, "end", tint, palette, actions)
    }
}

@Composable
private fun RowScope.EditButton(
    icon: ImageVector,
    id: String,
    tint: Color,
    palette: KeyPalette,
    actions: KeyboardActions,
    repeat: Boolean = false,
    selected: Boolean = false
) {
    val cActions by rememberUpdatedState(actions)
    var down by remember { mutableStateOf(false) }
    Box(
        Modifier.weight(1f).height(40.dp)
            .pointerInput(id, repeat) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    down = true
                    cActions.editKey(id)
                    try {
                        if (repeat) {
                            // удержание стрелки — курсор едет дальше, всё быстрее
                            var delayMs = 380L
                            while (true) {
                                val up = withTimeoutOrNull(delayMs) { waitForUpOrCancellation() }
                                if (up != null) break
                                if (currentEvent.changes.none { it.pressed }) break
                                cActions.editKey(id)
                                delayMs = 60L
                            }
                        } else waitForUpOrCancellation()
                    } finally {
                        down = false
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape)
                .glassFill(if (selected) palette.accent else if (down) tint.copy(alpha = 0.14f) else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = if (selected) palette.onAccent else tint, modifier = Modifier.size(21.dp))
        }
    }
}

/**
 * 12.1.0 alpha 9: the paste offer in its own row above the toolbar. Before, the row was inserted into the layout with no
 * animation: the keyboard window grew at once and every key was measured and drawn again (flicker). Now the row has a fixed
 * height and its content fades and slides inside it, so the window changes height only once when the offer comes and once
 * after it is gone ([reserve]: never, the row stays). Both off = the old way.
 */
@Composable
internal fun ClipOfferTop(
    offer: String?, secret: Boolean, actions: KeyboardActions, palette: KeyPalette, font: FontFamily,
    reserve: Boolean, slide: Boolean,
    /** alpha 10: the top bar sets the row's height and how solid the offer's background is. */
    barHeight: androidx.compose.ui.unit.Dp = 40.dp, chipAlpha: Float = 1f
) {
    if (!reserve && !slide) {
        if (offer != null) ClipOfferStrip(offer, actions, palette, font, secret = secret, barHeight = barHeight, chipAlpha = chipAlpha)
        return
    }
    val last = remember { arrayOfNulls<String>(1) }
    val lastSecret = remember { BooleanArray(1) }
    if (offer != null) {
        last[0] = offer
        lastSecret[0] = secret
    }
    var hold by remember { mutableStateOf(false) }
    LaunchedEffect(offer != null) {
        if (offer != null) hold = true else {
            delay(180)
            hold = false
        }
    }
    if (!reserve && offer == null && !hold) return
    Box(Modifier.fillMaxWidth().height(barHeight)) {
        AnimatedVisibility(
            visible = offer != null,
            enter = fadeIn(tween(120)) + slideInVertically(tween(160)) { it / 2 },
            exit = fadeOut(tween(90)) + slideOutVertically(tween(120)) { it / 2 }
        ) {
            val shown = last[0]
            if (shown != null) ClipOfferStrip(shown, actions, palette, font, secret = lastSecret[0], barHeight = barHeight, chipAlpha = chipAlpha)
        }
    }
}

/** Только что скопированное: нажатие вставляет, ✕ убирает. Как в Gboard. */
@Composable
internal fun ClipOfferStrip(
    entry: String, actions: KeyboardActions, palette: KeyPalette, font: FontFamily, secret: Boolean = false,
    barHeight: androidx.compose.ui.unit.Dp = 40.dp, chipAlpha: Float = 1f
) {
    val queue = ClipOffers.list.toList()
    if (!secret && queue.size > 1 && entry in queue) {
        ClipOfferTabs(queue, actions, palette, font, barHeight, chipAlpha)
        return
    }
    val image = !secret && ClipImages.isImage(entry)
    val chipH = barHeight - 2.dp
    val icon = (chipH - 10.dp).coerceAtMost(28.dp)
    // 12.1.0 beta 63: a plugin that draws behind the keyboard (a game's HUD text) showed through the chip's see-through colour.
    // With plugin layers on screen the chip gets the keyboard colour under it; with none, it looks as before.
    val drawnBehind = ScriptHost.overlayItems.isNotEmpty() || ScriptHost.backgroundItems.isNotEmpty()
    val frostChip = LocalBackdrop.current?.let { (it.frostPanels || it.glassAll) && it.bitmap != null } == true
    Row(Modifier.fillMaxWidth().height(barHeight), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f, fill = false).height(chipH).clip(RoundedCornerShape(chipH / 2))
                .then(
                    if (frostChip) Modifier.frostSurface(RoundedCornerShape(chipH / 2), palette.accentSoft.copy(alpha = 0.55f), palette.accentSoft)
                    else Modifier
                        .then(if (drawnBehind) Modifier.background(palette.background.copy(alpha = 1f)) else Modifier)
                        .background(palette.accentSoft.copy(alpha = palette.accentSoft.alpha * chipAlpha))
                )
                .clickable { actions.pasteClipOffer() }.padding(start = 6.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (image) {
                ClipThumb(entry, Modifier.size(icon).clip(RoundedCornerShape(8.dp)), palette.func, maxPx = 96)
            } else {
                Box(Modifier.size(icon).clip(CircleShape).background(palette.accent), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.ContentPaste, null, tint = palette.onAccent, modifier = Modifier.size(16.dp))
                }
            }
            Text(
                if (image) tr("Вставить картинку") else if (secret) tr("Вставить пароль") + "  ••••••••" else if (LongTexts.isLong(entry)) LongTexts.offerLabel(entry) else entry.take(200).replace('\n', ' '),
                color = palette.onAccentSoft, fontFamily = font, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier.size((barHeight - 6.dp).coerceIn(24.dp, 34.dp)).clip(CircleShape).clickable { actions.dismissClipOffer() },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Close, tr("Скрыть"), tint = palette.onFunc.copy(alpha = 0.7f), modifier = Modifier.size(18.dp)) }
    }
}

/** Several copied things waiting: each one is a tab. A tap pastes that one and only that one leaves the row. */
@Composable
private fun ClipOfferTabs(
    entries: List<String>, actions: KeyboardActions, palette: KeyPalette, font: FontFamily,
    barHeight: androidx.compose.ui.unit.Dp, chipAlpha: Float
) {
    val chipH = barHeight - 2.dp
    val icon = (chipH - 12.dp).coerceAtMost(26.dp)
    val shape = RoundedCornerShape(chipH / 2)
    val drawnBehind = ScriptHost.overlayItems.isNotEmpty() || ScriptHost.backgroundItems.isNotEmpty()
    val frostChip = LocalBackdrop.current?.let { (it.frostPanels || it.glassAll) && it.bitmap != null } == true
    val scroll = rememberScrollState()
    LaunchedEffect(entries.firstOrNull()) { scroll.scrollTo(0) }
    Row(
        Modifier.fillMaxWidth().height(barHeight).horizontalScroll(scroll),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for (e in entries) key(e) {
            val image = ClipImages.isImage(e)
            Row(
                Modifier.height(chipH).clip(shape)
                    .then(
                        if (frostChip) Modifier.frostSurface(shape, palette.accentSoft.copy(alpha = 0.55f), palette.accentSoft)
                        else Modifier
                            .then(if (drawnBehind) Modifier.background(palette.background.copy(alpha = 1f)) else Modifier)
                            .background(palette.accentSoft.copy(alpha = palette.accentSoft.alpha * chipAlpha))
                    )
                    .clickable { actions.pasteOfferEntry(e) }.padding(start = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (image) {
                    ClipThumb(e, Modifier.size(icon).clip(RoundedCornerShape(8.dp)), palette.func, maxPx = 96)
                } else {
                    Box(Modifier.size(icon).clip(CircleShape).background(palette.accent), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.ContentPaste, null, tint = palette.onAccent, modifier = Modifier.size(14.dp))
                    }
                }
                Text(
                    if (image) ts("Картинка", "Picture") else if (LongTexts.isLong(e)) LongTexts.offerLabel(e) else e.take(80).replace('\n', ' '),
                    modifier = Modifier.widthIn(max = 110.dp),
                    color = palette.onAccentSoft, fontFamily = font, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Box(
                    Modifier.size(chipH).clip(CircleShape).clickable { actions.dismissOfferEntry(e) },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.Close, tr("Скрыть"), tint = palette.onAccentSoft.copy(alpha = 0.7f), modifier = Modifier.size(16.dp)) }
            }
        }
    }
}

/** Подсказки как в Gboard и iOS: три слова через тонкие разделители, главное — жирное по центру. */
@Composable
internal fun PlainSuggestionStrip(chips: List<SuggestionChipModel>, actions: KeyboardActions, fg: Color, font: FontFamily, primaryFg: Color = fg) {
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until 3) {
            val chip = chips.getOrNull(i) ?: SuggestionChipModel.EMPTY
            val primary = i == 1
            if (i > 0) Box(Modifier.width(1.dp).height(20.dp).background(fg.copy(alpha = 0.18f)))
            val interaction = remember { MutableInteractionSource() }
            val down by interaction.collectIsPressedAsState()
            Box(
                modifier = Modifier
                    .weight(chipWeight(chip))
                    .fillMaxHeight()
                    .padding(vertical = 2.dp)
                    .clip(CircleShape)
                    .background(if (down) fg.copy(alpha = 0.1f) else Color.Transparent)
                    .combinedClickable(
                        interactionSource = interaction,
                        indication = null,
                        enabled = !chip.isEmpty,
                        onLongClick = { if (!chip.isEmoji) actions.forgetSuggestion(chip.commitWord) }
                    ) { actions.pickSuggestion(chip) }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                if (!chip.isEmpty) {
                    FitText(
                        text = chip.displayText,
                        color = if (primary) primaryFg else fg.copy(alpha = 0.82f),
                        font = font,
                        maxSize = 16f,
                        weight = if (primary) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
    }
}

/** Варианты китайского и японского ввода: прокручиваемая лента, первый вариант — главный (его вставит пробел). */
@Composable
internal fun CandidateStrip(candidates: List<String>, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    val listState = rememberLazyListState()
    val plain = LocalSkin.current?.plainChips == true
    LaunchedEffect(candidates) { listState.scrollToItem(0) }
    val videoBar = LocalFrostKeys.current && FrostKeys.live
    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth().height(40.dp).clip(CircleShape).glassFill(if (plain) Color.Transparent else palette.func.copy(alpha = if (videoBar) 0.35f else palette.func.alpha), CircleShape),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(horizontal = 4.dp)
    ) {
        itemsIndexed(candidates) { i, c ->
            val first = i == 0
            Box(
                Modifier.height(34.dp).clip(RoundedCornerShape(17.dp))
                    .glassFill(if (first) palette.accentSoft else Color.Transparent, RoundedCornerShape(17.dp))
                    .combinedClickable(onLongClick = { actions.forgetSuggestion(c) }) { actions.pickCandidate(i) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    c, color = if (first) palette.onAccentSoft else palette.onFunc, fontFamily = font,
                    fontSize = 18.sp, fontWeight = if (first) FontWeight.ExtraBold else FontWeight.SemiBold, maxLines = 1
                )
            }
        }
    }
}

/** Кнопка панели инструментов: встроенная, закреплённое действие плагина или кнопка скрипта. */
@Immutable
data class ToolDef(val id: String, val title: String, val slot: String?, val icon: ImageVector?, val spec: String?)

object Toolbar {
    /** Все кнопки в порядке по умолчанию. Читает состояние плагинов — вызывать из композиции или главного потока. */
    fun catalog(): List<ToolDef> = buildList {
        add(ToolDef("plugins", tr("Плагины"), "plugins", Icons.Rounded.Extension, null))
        add(ToolDef(KeyEdit.ID, ts("Изменить клавиши", "Edit keys"), null, Icons.Rounded.OpenWith, null))
        for (p in PluginRepository.active) {
            p.actions.forEachIndexed { i, a ->
                if (a.pinned) add(ToolDef("pin:${p.id}#$i", tr(a.title), if (a.icon == "@layout_swap") "layout_swap" else null, null, a.icon))
            }
        }
        for (b in ScriptHost.buttons) if (b.toolbar) add(ToolDef("btn:${b.pluginId}:${b.id}", tr(b.title), null, null, b.icon))
        add(ToolDef("translate", tr("Переводчик"), "translate", Icons.Rounded.Translate, null))
        add(ToolDef("voice", ts("Голосовой ввод", "Voice typing"), "mic", Icons.Rounded.Mic, null))
        add(ToolDef("ai_fix", tr("Исправить текст"), "ai_fix", Icons.Rounded.AutoFixHigh, null))
        add(ToolDef("gif", "GIF", "gif", Icons.Rounded.GifBox, null))
        add(ToolDef("clipboard", tr("Буфер обмена"), "clipboard", Icons.Rounded.ContentPaste, null))
        add(ToolDef("text_edit", tr("Text editing"), "text_edit", Icons.Rounded.Edit, null))
        add(ToolDef("undo", ts("Отменить", "Undo"), null, Icons.AutoMirrored.Rounded.Undo, null))
        add(ToolDef("redo", ts("Повторить", "Redo"), null, Icons.AutoMirrored.Rounded.Redo, null))
        add(ToolDef("text_style", tr("Text styles"), null, Icons.Rounded.TextFields, null))
        add(ToolDef("emoji", tr("Эмодзи"), "emoji", Icons.Rounded.EmojiEmotions, null))
        add(ToolDef("one_handed", tr("Одна рука"), "one_handed", Icons.Rounded.SwapHoriz, null))
        add(ToolDef("resize", ts("Размер клавиатуры", "Resize keyboard"), null, Icons.Rounded.AspectRatio, null))
        add(ToolDef("floating", tr("Плавающая клавиатура"), "floating", Icons.Rounded.PictureInPictureAlt, null))
        add(ToolDef("incognito", tr("Инкогнито"), "incognito", Icons.Rounded.VisibilityOff, null))
        add(ToolDef("settings", tr("Настройки"), "settings", Icons.Rounded.Settings, null))
        add(ToolDef("hide", tr("Скрыть клавиатуру"), "hide", Icons.Rounded.KeyboardHide, null))
    }

    /** Сохранённый порядок; новые кнопки встают рядом со своими соседями по умолчанию. */
    fun arrange(available: List<String>, order: List<String>, hidden: Set<String>, includeHidden: Boolean = false): List<String> {
        val result = ArrayList<String>()
        for (id in order) if (id in available && id !in result) result += id
        available.forEachIndexed { i, id ->
            if (id in result) return@forEachIndexed
            val prev = available.subList(0, i).lastOrNull { it in result }
            result.add(if (prev == null) 0 else result.indexOf(prev) + 1, id)
        }
        return if (includeHidden) result else result.filter { it !in hidden }
    }

    /** Видимые кнопки в новом порядке; скрытые остаются на своих местах в конце списка. */
    fun save(context: Context, visible: List<String>, hidden: Set<String>) {
        val all = visible + catalog().map { it.id }.filter { it in hidden && it !in visible }
        KeyboardPrefs.edit(context) { putString("toolbar_order", all.joinToString(",")) }
    }

    fun setHidden(context: Context, hidden: Set<String>) =
        KeyboardPrefs.edit(context) { putString("toolbar_hidden", hidden.joinToString(",")) }
}

/** Долгое нажатие на кнопку и перетаскивание меняет порядок; порядок также настраивается в настройках. */
@Composable
internal fun ToolbarPill(state: KeyboardState, actions: KeyboardActions, settings: KeyboardSettings, palette: KeyPalette) {
    val context = LocalContext.current
    val chipStyle = LocalSkin.current?.chips
    val fg = chipStyle?.text ?: palette.onFunc
    // Bold icons: the clipboard button shows how many entries are saved
    val bold = BoldIcons.isOn(context)
    val clips by androidx.compose.runtime.produceState(0, bold, state.panel, state.clipOffer) {
        value = if (bold) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ClipStore.load(context, settings).size } else 0
    }
    // 12.1.0 alpha 32: the list is built again only when what it reads changes (the plugins, their buttons, the language): all three are
    // state, so a change still redraws the toolbar. Off = at every redraw, as before.
    val cacheOn = remember { BetaPrefs.toolbarCache }
    val catalog = if (cacheOn) {
        val plugins = PluginRepository.active
        val buttons = ScriptHost.buttons
        val lang = I18n.lang
        remember(plugins, buttons, lang) { Toolbar.catalog() }
    } else Toolbar.catalog()
    val byId = remember(catalog) { catalog.associateBy { it.id } }
    // 12.0.0 beta 6: the clipboard categories are read from the file here, off the main thread, so the clipboard panel opens without that wait
    LaunchedEffect(Unit) { kotlinx.coroutines.withContext(Dispatchers.IO) { ClipCategories.load(context) } }
    // a plugin with the toolbar_layout permission may put its buttons first and hide others (see PluginToolbarLayout)
    val layoutSpec = PluginToolbarLayout.owner(settings.pluginToolbarLayout)?.toolbarLayout
    val ids = remember(catalog, settings.toolbarOrder, settings.toolbarHidden, layoutSpec) {
        PluginToolbarLayout.effective(catalog.map { it.id }, settings.toolbarOrderList, settings.toolbarHiddenSet, layoutSpec)
    }
    var order by remember(ids) { mutableStateOf(ids) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragDx by remember { mutableFloatStateOf(0f) }
    // отпускание после долгого нажатия/перетаскивания не считается нажатием
    var dragEndedAt by remember { mutableLongStateOf(0L) }
    val dragTravel = remember { FloatArray(1) }
    val scroll = rememberScrollState()
    val hidden = settings.toolbarHiddenSet
    val jiggle = rememberJiggle(KeyEdit.on && settings.panelAnimations)

    // beta 46: where each toolbar button is, so a panel can grow out of the button that opened it and close back into it
    val toolCoords = remember { HashMap<String, LayoutCoordinates>() }
    fun morphPanel(id: String): ActivePanel? = when (id) {
        "plugins" -> ActivePanel.PLUGINS
        "translate" -> ActivePanel.TRANSLATE
        "ai_fix" -> ActivePanel.AI_WRITE
        "gif" -> ActivePanel.GIF
        "clipboard" -> ActivePanel.CLIPBOARD
        "text_edit" -> ActivePanel.TEXT_EDIT
        "text_style" -> ActivePanel.TEXT_STYLE
        "emoji" -> ActivePanel.EMOJI
        else -> null
    }
    fun noteMorph(id: String) {
        val panel = morphPanel(id) ?: return
        PanelMorph.note(panel, toolCoords[id], color = palette.func)
    }

    fun click(id: String) {
        if (dragging != null || SystemClock.uptimeMillis() - dragEndedAt < 400L) return
        noteMorph(id)
        when {
            id == KeyEdit.ID -> {
                if (state.panel != ActivePanel.KEYBOARD) actions.togglePanel(state.panel)
                KeyEdit.toggle()
            }
            id == "plugins" -> actions.togglePanel(ActivePanel.PLUGINS)
            id == "translate" -> actions.togglePanel(ActivePanel.TRANSLATE)
            id == "voice" -> actions.togglePanel(ActivePanel.VOICE)
            id == "undo" -> actions.editKey("undo")
            id == "redo" -> actions.editKey("redo")
            id == "resize" -> {
                SettingsNav.jump = SettingsPage.SIZE
                actions.openSettings()
            }
            id == "ai_fix" -> actions.togglePanel(ActivePanel.AI_WRITE)
            id == "gif" -> actions.togglePanel(ActivePanel.GIF)
            id == "clipboard" -> actions.togglePanel(ActivePanel.CLIPBOARD)
            id == "text_edit" -> actions.togglePanel(ActivePanel.TEXT_EDIT)
            id == "text_style" -> actions.togglePanel(ActivePanel.TEXT_STYLE)
            id == "emoji" -> actions.togglePanel(ActivePanel.EMOJI)
            id == "one_handed" -> KeyboardPrefs.edit(context) { putString("one_handed", if (settings.oneHanded == "OFF") "RIGHT" else "OFF") }
            id == "floating" -> KeyboardPrefs.edit(context) { putBoolean("floating_keyboard", !settings.floating) }
            id == "incognito" -> {
                KeyboardPrefs.edit(context) { putBoolean("incognito", !settings.incognito) }
                Toast.makeText(context, tr(if (settings.incognito) "Инкогнито выключено" else "Инкогнито: слова и буфер не запоминаются"), Toast.LENGTH_SHORT).show()
            }
            id == "settings" -> actions.openSettings()
            id == "hide" -> actions.hideKeyboard()
            id.startsWith("pin:") -> {
                val rest = id.removePrefix("pin:")
                actions.runPluginAction(rest.substringBeforeLast('#'), rest.substringAfterLast('#').toIntOrNull() ?: return)
            }
            id.startsWith("btn:") -> {
                val rest = id.removePrefix("btn:")
                actions.runScriptButton(rest.substringBefore(':'), rest.substringAfter(':'))
            }
        }
    }

    // жест — на всём ряду: координаты ряда не меняются, когда кнопки меняются местами
    val gapPx = with(LocalDensity.current) { 2.dp.toPx() }
    // 12.1.0 beta 6: the security shield sits at the right end, outside the buttons that can be dragged; the row leaves room for it
    val shieldOn = settings.securityShield
    // beta 44: "Frost the toolbar" shows the frozen blur of the picture under the toolbar; without that picture it keeps its normal look
    val frostBar = settings.frostToolbar && LocalBackdrop.current?.bitmap != null
    // over a frosted video the strip behind is already blurred, so the toolbar is only tinted
    val videoBar = LocalFrostKeys.current && FrostKeys.live
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(44.dp).then(
            if (videoBar) Modifier.clip(CircleShape).background(palette.func.copy(alpha = 0.35f))
            else if (frostBar) Modifier.frostSurface(CircleShape, palette.func.copy(alpha = if (LocalBackdrop.current?.glassAll == true) 0.32f else 0.5f), palette.func)
            else Modifier.chipBackground(chipStyle, palette.func, CircleShape)
        )
    ) {
    val minWidth = maxWidth
    // Auto fit: the buttons get narrower so they all stay on screen. When they would go under 32 dp, auto fit turns
    // itself off: the buttons go back to 40 dp and the bar scrolls.
    val shieldRoom = if (shieldOn) 46.dp else 0.dp
    val count = order.count { it in byId }.coerceAtLeast(1)
    val fit = kotlin.math.floor(((minWidth - shieldRoom - 8.dp - 2.dp * (count - 1)) / count).value).dp
    val buttonW = if (fit >= 32.dp && fit < 40.dp) fit else 40.dp
    val density = LocalDensity.current
    val step = with(density) { (buttonW + 2.dp).toPx() }
    val viewportPx = with(density) { (minWidth - shieldRoom).toPx() }
    val sidePx = with(density) { 4.dp.toPx() }
    fun moveDrag(dx: Float) {
        val id = dragging ?: return
        dragDx += dx
        var cur = order.indexOf(id)
        if (cur < 0) return
        while (dragDx > step / 2f && cur < order.lastIndex) {
            order = order.toMutableList().also { java.util.Collections.swap(it, cur, cur + 1) }
            dragDx -= step
            cur++
            actions.keyTick()
        }
        while (dragDx < -step / 2f && cur > 0) {
            order = order.toMutableList().also { java.util.Collections.swap(it, cur, cur - 1) }
            dragDx += step
            cur--
            actions.keyTick()
        }
    }
    // a button held near an edge scrolls the bar, so it can be dragged to any place
    LaunchedEffect(dragging, step, viewportPx) {
        while (dragging != null) {
            withFrameNanos { }
            val i = order.indexOf(dragging ?: break)
            if (i < 0) break
            val center = sidePx + i * step + (step - gapPx) / 2f + dragDx
            val dir = when {
                dragTravel[0] > step / 4f && center > scroll.value + viewportPx - step -> 1f
                dragTravel[0] < -step / 4f && center < scroll.value + step -> -1f
                else -> 0f
            }
            if (dir != 0f) {
                val moved = scroll.scrollBy(dir * step / 8f)
                if (moved != 0f) moveDrag(moved)
            }
        }
    }
    Row(
        // кнопок мало — они стоят по центру; много — ряд прокручивается
        // the shield's room is cut off BEFORE the scroll, so buttons scroll inside what is left and never slide under the shield
        modifier = Modifier.fillMaxHeight().padding(end = if (shieldOn) 46.dp else 0.dp).horizontalScroll(scroll)
            .widthIn(min = if (shieldOn) minWidth - 46.dp else minWidth).padding(horizontal = 4.dp)
            .pointerInput(ids, step) {
                detectDragGesturesAfterLongPress(
                    onDragStart = start@{ at ->
                        // while a plugin arranges the toolbar the order is the plugin's; dragging would not stick
                        if (layoutSpec != null) return@start
                        val used = order.size * step - gapPx
                        val offset = max(0f, (size.width - used) / 2f)
                        val i = ((at.x - offset) / step).toInt()
                        dragging = order.getOrNull(i) ?: return@start
                        dragDx = 0f
                        dragTravel[0] = 0f
                        actions.keyTick()
                    },
                    onDrag = drag@{ change, amount ->
                        if (dragging == null) return@drag
                        change.consume()
                        dragTravel[0] += amount.x
                        moveDrag(amount.x)
                    },
                    onDragEnd = {
                        if (dragging != null) Toolbar.save(context, order, hidden)
                        dragging = null
                        dragDx = 0f
                        dragEndedAt = SystemClock.uptimeMillis()
                    },
                    onDragCancel = {
                        dragging = null
                        dragDx = 0f
                        dragEndedAt = SystemClock.uptimeMillis()
                    }
                )
            },
        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (id in order) {
            val def = byId[id] ?: continue
            key(id) {
                val selected = when (id) {
                    "plugins" -> state.panel == ActivePanel.PLUGINS
                    "translate" -> state.panel == ActivePanel.TRANSLATE
                    "voice" -> state.panel == ActivePanel.VOICE
                    "ai_fix" -> state.aiBusy || state.panel == ActivePanel.AI_WRITE || state.panel == ActivePanel.AI_PROMPT
                    "gif" -> state.panel == ActivePanel.GIF || state.panel == ActivePanel.GIF_SEARCH
                    "clipboard" -> state.panel == ActivePanel.CLIPBOARD
                    "text_edit" -> state.panel == ActivePanel.TEXT_EDIT
                    "text_style" -> state.panel == ActivePanel.TEXT_STYLE || state.textStyle != null
                    "emoji" -> state.panel == ActivePanel.EMOJI || state.panel == ActivePanel.EMOJI_SEARCH
                    "one_handed" -> settings.oneHanded != "OFF"
                    "floating" -> settings.floating
                    "incognito" -> settings.incognito
                    KeyEdit.ID -> KeyEdit.on
                    else -> false
                }
                val isDrag = dragging == id
                Box(
                    Modifier
                        .zIndex(if (isDrag) 1f else 0f)
                        .graphicsLayer {
                            if (isDrag) {
                                translationX = dragDx
                                scaleX = 1.18f
                                scaleY = 1.18f
                            } else if (jiggle != null) rotationZ = jiggle.value * if (order.indexOf(id) % 2 == 0) 6f else -6f
                        }
                        .onGloballyPositioned {
                            toolCoords[id] = it
                            // beta 50: every panel button tells where it is, so a panel opened another way still goes to its button
                            morphPanel(id)?.let { panel -> PanelMorph.track(panel, it, palette.func) }
                        }
                ) {
                    ToolButton(def, selected || isDrag, palette, fg, buttonW, if (id == "clipboard") clips else 0) { click(id) }
                }
            }
        }
    }
    if (shieldOn) Box(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)) { SecurityShield(palette, fg) }
    }
}

@Composable
internal fun ToolButton(
    def: ToolDef, selected: Boolean, palette: KeyPalette, tint: Color,
    width: androidx.compose.ui.unit.Dp = 40.dp, badge: Int = 0, onClick: () -> Unit
) {
    val color by animateColorAsState(if (selected) palette.onAccent else tint, tween(160), label = "toolFg")
    Box(
        modifier = Modifier.toolHighlight(selected, palette.accent, width).washClickable(if (selected) palette.onAccent else palette.accent, onClick),
        contentAlignment = Alignment.Center
    ) {
        val slot = def.slot
        when {
            slot != null && def.icon != null -> SlotIcon(slot, color, 20.dp, selected) { Icon(def.icon, def.title, tint = color, modifier = Modifier.size(20.dp)) }
            def.spec != null -> SpecIcon(def.spec, color, 20.dp)
            def.icon != null -> Icon(def.icon, def.title, tint = color, modifier = Modifier.size(20.dp))
        }
        if (badge > 0) Box(
            Modifier.align(Alignment.TopEnd).padding(top = 1.dp, end = 1.dp).background(color, androidx.compose.foundation.shape.RoundedCornerShape(5.dp)).padding(horizontal = 3.dp)
        ) {
            androidx.compose.material3.Text(
                if (badge > 99) "99+" else "$badge", color = if (color.luminance() > 0.5f) Color.Black else Color.White,
                fontSize = 9.sp, lineHeight = 11.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1
            )
        }
    }
}

@Composable
internal fun ToolIcon(icon: ImageVector, selected: Boolean, palette: KeyPalette, tint: Color = palette.onFunc, onClick: () -> Unit) {
    val color by animateColorAsState(if (selected) palette.onAccent else tint, tween(160), label = "toolFg")
    Box(
        modifier = Modifier.toolHighlight(selected, palette.accent).washClickable(if (selected) palette.onAccent else palette.accent, onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
    }
}

/**
 * Кнопка панели 40×36 в «таблетке» 44 dp: подсветка выбранной — тоже таблетка с отступом 4 dp, то есть повторяет
 * скругление панели и у краёв не торчит квадратом. Появляется пружинкой из центра, а не скачком.
 */
@Composable
private fun Modifier.toolHighlight(selected: Boolean, accent: Color, width: androidx.compose.ui.unit.Dp = 40.dp): Modifier {
    val t by animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = 700f), label = "toolSel")
    return this
        .size(width = width, height = 36.dp)
        .clip(CircleShape)
        .drawBehind {
            if (t > 0.01f) {
                val s = 0.6f + 0.4f * t
                val w = size.width * s
                val h = size.height * s
                drawRoundRect(
                    accent.copy(alpha = accent.alpha * t.coerceIn(0f, 1f)),
                    topLeft = Offset((size.width - w) / 2f, (size.height - h) / 2f),
                    size = Size(w, h), cornerRadius = CornerRadius(h / 2f)
                )
            }
        }
}

@Composable
internal fun ToolText(text: String, tint: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(width = 40.dp, height = 36.dp).clip(RoundedCornerShape(18.dp)).washClickable(tint, onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = tint, fontSize = if (text.length > 2) 11.sp else 17.sp, maxLines = 1, fontWeight = FontWeight.Bold)
    }
}

/** Доля ширины подсказки: длинное слово (до 1,8×) теснит короткие, чтобы не обрезаться. */
private fun chipWeight(chip: SuggestionChipModel): Float =
    if (chip.isEmpty) 0.8f else (chip.displayText.length / 7f).coerceIn(1f, 1.8f)

/**
 * Подсказка целиком: если слово не влезает, шрифт плавно уменьшается (до 10 sp), и только потом — «…».
 * Раньше длинные подсказки просто обрезались.
 */
@Composable
private fun FitText(text: String, color: Color, font: FontFamily, maxSize: Float, weight: FontWeight) {
    androidx.compose.foundation.text.BasicText(
        text = text,
        style = androidx.compose.ui.text.TextStyle(color = color, fontFamily = font, fontWeight = weight, fontSize = maxSize.sp),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = maxSize.sp, stepSize = 0.5.sp)
    )
}
