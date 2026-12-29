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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PushPin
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
// 9. ПАНЕЛИ: ПЕРЕВОДЧИК, ЭМОДЗИ, GIF, БУФЕР, ГОЛОС
// ============================================================================

internal val PanelShape = RoundedCornerShape(24.dp)

@Composable
internal fun PillButton(text: String, bg: Color, fg: Color, font: FontFamily, onClick: () -> Unit) {
    Box(
        modifier = Modifier.height(44.dp).clip(CircleShape).glassFill(bg, CircleShape).clickable(onClick = onClick).padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1)
    }
}

@Composable
internal fun RepeatingBackspace(palette: KeyPalette, onDelete: () -> Unit) {
    val cb by rememberUpdatedState(onDelete)
    Box(
        modifier = Modifier
            .size(width = 64.dp, height = 44.dp)
            .clip(CircleShape)
            .glassFill(palette.func, CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    cb()
                    var interval = 420L
                    while (true) {
                        val ended = withTimeoutOrNull(interval) { awaitPressEnd(down.id) }
                        if (ended != null) break
                        cb()
                        interval = 55L
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        GlyphIcon(Glyph.BACKSPACE, palette.onFunc, 20.dp)
    }
}

/** Язык в панели выбора перевода: код для настройки, название на самом языке и пояснение. */
private class TranslateLang(val code: String, val name: String, val sub: String)

/** Свои языки, потом разновидности английского, потом все остальные языки приложения по алфавиту. */
private fun translateLanguages(settings: KeyboardSettings): Triple<List<TranslateLang>, List<TranslateLang>, List<TranslateLang>> {
    fun of(l: KeyboardLanguage) = TranslateLang(l.id, l.spaceLabel.substringBefore(" · "), l.displayTitle().substringBefore(" ("))
    val english = EnglishVariants.LIST.map { (code, name, sub) -> TranslateLang(code, name, tr(sub)) }
    val mine = Languages.enabled(settings).filter { !it.id.startsWith("en-") && it.id != "en" }.map(::of)
    val mineIds = mine.map { it.code }.toSet()
    val rest = Languages.all.filter { !it.id.startsWith("en-") && it.id != "en" && it.id !in mineIds }.sortedBy { it.displayTitle() }.map(::of)
    return Triple(mine, english, rest)
}

@Composable
private fun TranslatePill(l: TranslateLang, target: String, palette: KeyPalette, font: FontFamily, onPick: (String) -> Unit) {
    val sel = l.code == target
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .glassFill(if (sel) palette.accent else palette.func, RoundedCornerShape(16.dp))
            .clickable { onPick(l.code) }
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Text(
            l.name, color = if (sel) palette.onAccent else palette.onFunc, fontFamily = font, fontWeight = FontWeight.ExtraBold,
            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Text(
            l.sub, color = (if (sel) palette.onAccent else palette.onFunc).copy(alpha = 0.65f), fontFamily = font,
            fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TranslateHeader(title: String, palette: KeyPalette, font: FontFamily) {
    Text(title, color = palette.muted, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
}

/** Перевод с автоопределением языка; нажатие на чип языка открывает панель выбора. Текст виден целиком. */
@Composable
internal fun TranslatorBar(state: KeyboardState, actions: KeyboardActions, settings: KeyboardSettings, palette: KeyPalette, font: FontFamily) {
    val context = LocalContext.current
    val input = state.translatorInput
    val target = settings.translateTarget
    val groups = remember(settings.languages, Languages.extra) { translateLanguages(settings) }
    val targetName = remember(target, groups) {
        (groups.second + groups.first + groups.third).firstOrNull { it.code == target }?.let { l ->
            if (l.code.startsWith("en")) "EN" + l.code.removePrefix("en").uppercase() else l.name
        } ?: target.uppercase()
    }
    var pick by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(input, target) {
        failed = false
        if (input.isBlank()) {
            state.translatorResult = ""
            state.translatorLoading = false
            return@LaunchedEffect
        }
        state.translatorLoading = true
        // региональный английский переводит ИИ по ключу пользователя: запросов меньше — ждём, пока допечатают
        val region = EnglishVariants.regionName(target)
        val keys = AiKeys.of(settings)
        val viaAi = region != null && AiFix.hasLlm(keys)
        delay(if (viaAi) 900L else 350L)
        // нет сети в первый раз — ещё одна попытка, прежде чем сдаться
        // языки раскладок — подсказка, на каком языке набран текст (текущая — первой)
        val hints = (listOf(state.language.id) + Languages.enabled(settings).map { it.id }).map { it.substringBefore('-') }.distinct()
        var r: Result<String> = Result.failure(IllegalStateException())
        if (viaAi) {
            val ai = AiFix.run(
                context, input, keys, "en", AiTask.CUSTOM,
                "Translate the text into $region: use that region's spelling, vocabulary and idioms. " +
                    "Keep the meaning, tone and formatting. Output only the translation, nothing else."
            )
            r = ai.map { it.first.trim() }.let { if (it.getOrNull().isNullOrBlank()) Result.failure(IllegalStateException()) else it }
        }
        if (r.isFailure) r = Translator.translate(input, "auto", target, hints)
        if (r.isFailure) {
            delay(800L)
            r = Translator.translate(input, "auto", target, hints)
        }
        state.translatorResult = r.getOrElse { "" }
        failed = r.isFailure
        state.translatorLoading = false
    }
    if (pick) {
        Column(Modifier.fillMaxWidth().panelSurface(palette).padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tr("Язык перевода"), color = palette.onLetter, fontFamily = font, fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp, modifier = Modifier.weight(1f).padding(start = 6.dp)
                )
                Box(Modifier.size(36.dp).clip(CircleShape).clickable { pick = false }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, null, tint = palette.muted, modifier = Modifier.size(20.dp))
                }
            }
            val gridState = rememberLazyGridState()
            LazyVerticalGrid(
                columns = GridCells.Adaptive(108.dp),
                state = gridState,
                modifier = Modifier.fillMaxWidth().heightIn(max = if (settings.landscape) 120.dp else 230.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (groups.first.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { TranslateHeader(tr("Ваши языки"), palette, font) }
                    gridItems(groups.first) { TranslatePill(it, target, palette, font) { code -> KeyboardPrefs.edit(context) { putString("translate_target", code) }; pick = false } }
                }
                item(span = { GridItemSpan(maxLineSpan) }) { TranslateHeader(tr("Английский"), palette, font) }
                gridItems(groups.second) { TranslatePill(it, target, palette, font) { code -> KeyboardPrefs.edit(context) { putString("translate_target", code) }; pick = false } }
                item(span = { GridItemSpan(maxLineSpan) }) { TranslateHeader(tr("Все языки"), palette, font) }
                gridItems(groups.third) { TranslatePill(it, target, palette, font) { code -> KeyboardPrefs.edit(context) { putString("translate_target", code) }; pick = false } }
            }
        }
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth().panelSurface(palette).padding(6.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier.clip(CircleShape).glassFill(palette.func, CircleShape).clickable { pick = true }
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(tr("Авто") + " → $targetName", color = palette.onFunc, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, maxLines = 1)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // набранное: тап ставит курсор в любое слово — можно вернуться и исправить ранее набранное
            val inputScroll = rememberScrollState()
            var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
            val cursor = state.translatorCursor.coerceIn(0, input.length)
            LaunchedEffect(input, cursor, textLayout) {
                val layout = textLayout ?: return@LaunchedEffect
                if (inputScroll.maxValue <= 0) return@LaunchedEffect
                if (cursor >= input.length) inputScroll.scrollTo(inputScroll.maxValue)
                else {
                    val r = layout.getCursorRect(cursor)
                    val viewport = inputScroll.viewportSize
                    when {
                        r.top < inputScroll.value -> inputScroll.scrollTo(r.top.toInt())
                        viewport > 0 && r.bottom > inputScroll.value + viewport ->
                            inputScroll.scrollTo((r.bottom - viewport).toInt())
                    }
                }
            }
            Box(Modifier.fillMaxWidth().heightIn(max = 78.dp).verticalScroll(inputScroll)) {
                val empty = input.isEmpty()
                Text(
                    if (empty) tr("Печатайте — переведу") else input,
                    color = if (empty) palette.muted else palette.onLetter,
                    fontFamily = font, fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth()
                        .then(
                            if (empty) Modifier else Modifier.pointerInput(input, textLayout) {
                                detectTapGestures { offset ->
                                    textLayout?.let { layout ->
                                        actions.setTranslatorCursor(layout.getOffsetForPosition(offset))
                                    }
                                }
                            }
                        )
                        .drawWithContent {
                            drawContent()
                            val layout = textLayout
                            if (!empty && layout != null) {
                                val r = layout.getCursorRect(cursor)
                                drawRect(
                                    color = palette.accent,
                                    topLeft = Offset(r.left, r.top),
                                    size = Size(1.5.dp.toPx(), r.height)
                                )
                            }
                        },
                    onTextLayout = { textLayout = it }
                )
            }
            val result = when {
                state.translatorLoading -> tr("Перевожу…")
                failed -> tr("Не удалось перевести — проверьте интернет")
                else -> state.translatorResult
            }
            if (result.isNotEmpty()) {
                Box(Modifier.fillMaxWidth().heightIn(max = 150.dp).verticalScroll(rememberScrollState())) {
                    Text(result, color = palette.accent, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
            }
        }
        if (input.isEmpty()) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).glassFill(palette.func, CircleShape).clickable { actions.pasteIntoTranslator() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.ContentPaste, tr("Вставить"), tint = palette.onFunc, modifier = Modifier.size(20.dp))
            }
        } else {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable {
                    state.translatorInput = ""
                    state.translatorCursor = 0
                },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Close, null, tint = palette.muted, modifier = Modifier.size(20.dp))
            }
            Box(
                Modifier.size(44.dp).clip(CircleShape).glassFill(palette.accent, CircleShape).clickable { actions.insertTranslation() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, null, tint = palette.onAccent, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/**
 * 12.1.0 beta 2: false in the first frame of a panel and true from the next one. The panel frame shows at once and the heavy list is built
 * one frame later, so opening a panel is two short frames instead of one of 166 to 216 ms. Off (BetaPrefs.panelSteps) = true at once.
 */
@Composable
internal fun rememberSecondFrame(): Boolean {
    if (!BetaPrefs.panelSteps) return true
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        ready = true
    }
    return ready
}

/** Вкладки внизу между ABC и ⌫, как в Gboard; удержание эмодзи с тонами кожи — выбор тона. */
@Composable
internal fun EmojiPanel(recents: List<String>, actions: KeyboardActions, settings: KeyboardSettings, palette: KeyPalette, font: FontFamily) {
    val context = LocalContext.current
    val cats = EmojiCatalog.categories
    var tab by remember { mutableIntStateOf(if (recents.isEmpty()) 1 else 0) }
    var variantsOf by remember { mutableStateOf<EmojiItem?>(null) }
    val style = settings.emojiStyle
    val emojiFont = remember(settings.emojiFontVersion) { FontRepository.emoji(context, settings.emojiFontVersion) }
    val imageStyle = EmojiStyles.isImageStyle(style)
    val ahead = remember { BetaPrefs.emojiAhead }
    // 12.1.0 alpha 9: decode the picture sheets of this category and of its neighbours in the background
    LaunchedEffect(tab, style, cats) {
        if (!ahead || !imageStyle || !EmojiPacks.installed(context, style)) return@LaunchedEffect
        delay(150)
        for (t in intArrayOf(tab, tab + 1, tab - 1)) {
            val c = cats.getOrNull(t - 1) ?: continue
            for (n in c.items.map { it.index / 256 }.distinct()) EmojiStyles.sheet(context, style, n)
        }
    }
    // 12.1.0 alpha 16: the list is built again when an emoji pack finishes downloading
    val packsVersion = EmojiPacks.version
    val list: List<String> = remember(tab, cats, recents, style, packsVersion) {
        if (tab == 0) recents
        else cats.getOrNull(tab - 1)?.items.orEmpty()
            .filter { it.system || (imageStyle && EmojiStyles.has(context, style, it.index)) || style == EmojiStyles.CUSTOM }
            .map { it.emoji }
    }
    // каждая категория открывается с начала (раньше прокрутка переносилась из прошлой), полоса вкладок едет за выбранной
    val grid = rememberLazyGridState()
    val tabsRow = rememberLazyListState()
    LaunchedEffect(tab) {
        grid.scrollToItem(0)
        // +1: перед «Недавними» стоит кнопка поиска
        runCatching { tabsRow.animateScrollToItem((tab + 1 - 2).coerceAtLeast(0)) }
    }
    val lastTab = cats.size
    val gridReady = rememberSecondFrame()
    Column(Modifier.fillMaxSize().panelSurface(palette)) {
        val v = variantsOf
        if (v != null) {
            // выбор тона кожи: основной вариант и все тона
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp).clip(RoundedCornerShape(18.dp))
                    .glassFill(palette.accentSoft, RoundedCornerShape(18.dp)).horizontalScroll(rememberScrollState()).padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                (listOf(v.emoji) + v.variants).forEach { e ->
                    Box(
                        Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).clickable {
                            actions.commitEmoji(e)
                            variantsOf = null
                        },
                        contentAlignment = Alignment.Center
                    ) { EmojiGlyph(e, 32.dp, style, emojiFont) }
                }
                Box(Modifier.size(40.dp).clip(CircleShape).clickable { variantsOf = null }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, tr("Закрыть"), tint = palette.onAccentSoft, modifier = Modifier.size(20.dp))
                }
            }
        }
        // свайп влево-вправо по эмодзи — соседняя категория; вертикальную прокрутку сетки он не трогает
        Box(Modifier.weight(1f).fillMaxWidth().pointerInput(lastTab) {
            var dx = 0f
            detectHorizontalDragGestures(
                onDragStart = { dx = 0f },
                onDragEnd = {
                    val step = 56.dp.toPx()
                    if (dx <= -step && tab < lastTab) { tab++; variantsOf = null }
                    else if (dx >= step && tab > 0) { tab--; variantsOf = null }
                }
            ) { change, d -> change.consume(); dx += d }
        }) {
            if (list.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (cats.isEmpty()) LoadingIndicator(Modifier.size(40.dp), color = palette.accent)
                    else Text(tr("Пока пусто"), color = palette.muted, fontFamily = font)
                }
            } else if (gridReady) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(44.dp),
                    state = grid,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 6.dp)
                ) {
                    gridItems(list, key = { it }) { e ->
                        val item = remember(e) { EmojiCatalog.item(e) }
                        Box(
                            Modifier.height(46.dp).clip(RoundedCornerShape(14.dp)).combinedClickable(
                                onLongClick = { if (item != null && item.variants.isNotEmpty()) variantsOf = item }
                            ) { actions.commitEmoji(e) },
                            contentAlignment = Alignment.Center
                        ) {
                            EmojiGlyph(e, 32.dp, style, emojiFont, waitForImage = ahead)
                            if (item != null && item.variants.isNotEmpty() && item.emoji == e) {
                                // точка в углу: у эмодзи есть тона кожи
                                Box(
                                    Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 4.dp).size(4.dp)
                                        .clip(CircleShape).background(palette.muted)
                                )
                            }
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp, top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PillButton("ABC", palette.func, palette.onFunc, font) { actions.togglePanel(ActivePanel.KEYBOARD) }
            LazyRow(
                modifier = Modifier.weight(1f),
                state = tabsRow,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    Box(
                        Modifier.size(width = 40.dp, height = 36.dp).clip(CircleShape)
                            .clickable { actions.togglePanel(ActivePanel.EMOJI_SEARCH) },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Search, tr("Поиск эмодзи"), tint = palette.onLetter, modifier = Modifier.size(22.dp)) }
                }
                item { EmojiTab(tab == 0, palette, "emoji_recent", "🕒", style, emojiFont) { tab = 0; variantsOf = null } }
                itemsIndexed(cats) { i, c ->
                    EmojiTab(tab == i + 1, palette, "emoji_cat_$i", c.icon, style, emojiFont) { tab = i + 1; variantsOf = null }
                }
            }
            RepeatingBackspace(palette) { actions.deleteBackward() }
        }
    }
}

@Composable
private fun EmojiTab(sel: Boolean, palette: KeyPalette, slot: String, icon: String, style: String, font: FontFamily?, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 40.dp, height = 36.dp).clip(CircleShape)
            .glassFill(if (sel) palette.accentSoft else Color.Transparent, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        SlotIcon(slot, if (sel) palette.onAccentSoft else palette.onLetter, 22.dp) { EmojiGlyph(icon, 24.dp, style, font) }
    }
}

/** Поиск эмодзи: запрос печатается обычной клавиатурой, результаты — лентой над ней. */
@Composable
internal fun EmojiSearchBar(state: KeyboardState, actions: KeyboardActions, settings: KeyboardSettings, palette: KeyPalette, font: FontFamily) {
    val context = LocalContext.current
    val query = state.emojiQuery
    val cats = EmojiCatalog.categories
    val style = settings.emojiStyle
    val emojiFont = remember(settings.emojiFontVersion) { FontRepository.emoji(context, settings.emojiFontVersion) }
    // Поиск по всему каталогу — не работа для главного потока: пока он идёт, клавиатура должна успевать набирать.
    // Небольшая пауза склеивает быстрый набор: следующая буква отменяет предыдущий запрос.
    val recents = state.emojiRecents
    val results by produceState(
        initialValue = if (query.isBlank()) recents.mapNotNull { EmojiCatalog.item(it) }.distinct() else emptyList(),
        query, cats
    ) {
        if (query.isBlank()) {
            value = recents.mapNotNull { EmojiCatalog.item(it) }.distinct()
        } else {
            delay(40L)
            value = withContext(Dispatchers.Default) { EmojiCatalog.search(query) }
        }
    }
    Column(
        Modifier.fillMaxWidth().panelSurface(palette).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Search, null, tint = palette.muted, modifier = Modifier.padding(start = 6.dp).size(20.dp))
            Text(
                query.ifEmpty { tr("Найти эмодзи: кот, сердце, smile…") }, Modifier.weight(1f),
                color = if (query.isEmpty()) palette.muted else palette.onLetter, fontFamily = font, fontSize = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable { actions.togglePanel(ActivePanel.EMOJI) },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Close, tr("Закрыть"), tint = palette.muted, modifier = Modifier.size(20.dp)) }
        }
        LazyRow(Modifier.fillMaxWidth().height(46.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (results.isEmpty()) item {
                Box(Modifier.height(46.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                    Text(tr("Ничего не найдено"), color = palette.muted, fontFamily = font, fontSize = 14.sp)
                }
            }
            items(results.size) { i ->
                val item = results[i]
                Box(
                    Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).clickable { actions.commitEmoji(item.emoji) },
                    contentAlignment = Alignment.Center
                ) { EmojiGlyph(item.emoji, 32.dp, style, emojiFont) }
            }
        }
    }
}

/** Строка поиска GIF над клавиатурой: печатаете запрос, Enter или 🔍 — результаты в панели GIF. */
@Composable
internal fun GifSearchBar(state: KeyboardState, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    val query = state.gifQuery
    Row(
        Modifier.fillMaxWidth().height(48.dp).panelSurface(palette).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Rounded.Search, null, tint = palette.muted, modifier = Modifier.padding(start = 6.dp).size(20.dp))
        Text(
            query.ifEmpty { tr("Найти GIF: привет, котик, ура…") }, Modifier.weight(1f),
            color = if (query.isEmpty()) palette.muted else palette.onLetter, fontFamily = font, fontSize = 15.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Box(
            Modifier.height(36.dp).clip(CircleShape).glassFill(palette.accent, CircleShape)
                .clickable { actions.togglePanel(ActivePanel.GIF) }.padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) { Text(tr("Найти"), color = palette.onAccent, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
    }
}

@Composable
internal fun GifPanel(state: KeyboardState, actions: KeyboardActions, settings: KeyboardSettings, palette: KeyPalette, font: FontFamily) {
    val context = LocalContext.current
    val loader = remember { GifImageLoader.get(context) }
    // запрос из строки поиска важнее категории; пустой запрос — выбранная категория
    val search = state.gifQuery.trim()
    var cat by remember { mutableIntStateOf(0) }
    val online = GifCatalog.online(settings.klipyKey, settings.giphyKey)
    val gifs = remember { mutableStateListOf<TenorGifResult>() }
    var next by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val (title, catQuery) = GifCatalog.categories[cat]
    val query = search.ifEmpty { catQuery }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    suspend fun load(reset: Boolean) {
        if (loading) return
        loading = true
        val page = GifCatalog.fetch(title, query, if (reset) null else next, settings.klipyKey, settings.giphyKey)
        if (reset) gifs.clear()
        gifs.addAll(page.items.filter { n -> gifs.none { it.id == n.id } })
        next = page.next
        error = page.error
        loading = false
    }
    LaunchedEffect(query, settings.klipyKey, settings.giphyKey) {
        next = null
        loading = false
        load(true)
        grid.scrollToItem(0)
    }
    // докручено почти до конца — следующая страница
    val nearEnd by remember { derivedStateOf { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= gifs.size - 8 } == true } }
    LaunchedEffect(nearEnd, next) {
        if (nearEnd && next != null && !loading) load(false)
    }

    Column(
        modifier = Modifier.fillMaxSize().panelSurface(palette).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // поиск: открывает строку над клавиатурой
            Box(
                Modifier.clip(CircleShape).glassFill(if (search.isNotEmpty()) palette.accent else palette.func, CircleShape)
                    .clickable { actions.togglePanel(ActivePanel.GIF_SEARCH) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.Search, tr("Поиск"), tint = if (search.isNotEmpty()) palette.onAccent else palette.onFunc, modifier = Modifier.size(16.dp))
                    if (search.isNotEmpty()) {
                        Text(search.take(18), color = palette.onAccent, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
            GifCatalog.categories.forEachIndexed { i, (label, _) ->
                val sel = i == cat && search.isEmpty()
                Box(
                    Modifier.clip(CircleShape).glassFill(if (sel) palette.accent else palette.func, CircleShape)
                        .clickable {
                            cat = i
                            // категория сбрасывает поиск
                            if (state.gifQuery.isNotEmpty()) state.gifQuery = ""
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(tr(label), color = if (sel) palette.onAccent else palette.onFunc, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
        if (!online) {
            Text(
                tr("Сейчас — встроенная подборка. Чтобы искать любые GIF, добавьте бесплатный ключ KLIPY в настройках → «Цвета и фон» → Effects."),
                color = palette.muted, fontFamily = font, fontSize = 12.sp, lineHeight = 15.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 110.dp),
                state = grid,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                gridItems(gifs, key = { it.id }) { gif ->
                    Box(
                        Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(14.dp)).glassFill(palette.func, RoundedCornerShape(14.dp))
                            .clickable { actions.commitGif(gif) }
                    ) {
                        AsyncImage(
                            model = gif.previewUrl,
                            imageLoader = loader,
                            contentDescription = gif.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                if (loading) item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                        LoadingIndicator(Modifier.size(30.dp), color = palette.accent)
                    }
                }
            }
            if (!loading && gifs.isEmpty()) {
                Column(Modifier.align(Alignment.Center).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (error != null) tr("Не удалось загрузить GIF: {0}", error.orEmpty()) else tr("Ничего не найдено"),
                        color = palette.muted, fontFamily = font, fontSize = 14.sp, textAlign = TextAlign.Center
                    )
                    if (error != null) {
                        Spacer(Modifier.height(8.dp))
                        PillButton(tr("Повторить"), palette.func, palette.onFunc, font) { scope.launch { load(true) } }
                    }
                }
            }
        }
    }
}

/**
 * Нажатие — вставить, ✕ — удалить запись, 📌 — закрепить (закреплённые не стираются «Очистить»).
 * Долгое нажатие — отнести запись в категорию. Сверху фильтры: всё, картинки, ссылки и свои категории.
 */
@Composable
internal fun ClipboardPanel(state: KeyboardState, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    val context = LocalContext.current
    // 12.0.0 beta 6: the file is read off the main thread (it was read inside the opening frame)
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { ClipCategories.load(context) } }
    val pinned = state.pinnedClips.toList()
    val pinnedSet = remember(pinned) { pinned.toHashSet() }
    val clips = state.clipboard.toList()
    val all = remember(pinned, clips) { pinned + clips.filter { it !in pinnedSet } }
    val cats = ClipCategories.categories.toList()
    var filter by remember { mutableStateOf("ALL") }
    var assigning by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var reveal by remember { mutableStateOf(false) }
    // удалённая категория (в настройках) — просто возвращаемся ко всем записям
    val active = if (filter == "ALL" || filter == "IMAGES" || filter == "LINKS" || cats.any { it.id == filter }) filter else "ALL"
    val gridReady = rememberSecondFrame()
    val items = when (active) {
        "ALL" -> all
        "IMAGES" -> all.filter { ClipImages.isImage(it) }
        "LINKS" -> all.filter { ClipCategories.isLink(it) }
        else -> all.filter { ClipCategories.assigned[it] == active }
    }
    Column(
        modifier = Modifier.fillMaxSize().panelSurface(palette).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // высота шапки постоянная — записи не прыгают, когда «Очистить» пропадает
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Буфер обмена"), Modifier.weight(1f), color = palette.onLetter, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            if (cats.any { it.secret }) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).clickable { reveal = !reveal },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        tr(if (reveal) "Скрыть текст" else "Показать текст"), tint = palette.muted, modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (active == "ALL" && all.size > pinned.size) PillButton(tr("Очистить"), palette.func, palette.onFunc, font) { actions.clearClipboard() }
        }
        val moving = assigning
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(horizontal = 2.dp)
        ) {
            if (moving == null) {
                item(key = "f:ALL") { ClipChip(tr("Все"), active == "ALL", palette, font) { filter = "ALL" } }
                item(key = "f:IMAGES") { ClipChip(tr("Картинки"), active == "IMAGES", palette, font, Icons.Rounded.Image) { filter = "IMAGES" } }
                item(key = "f:LINKS") { ClipChip(tr("Ссылки"), active == "LINKS", palette, font, Icons.Rounded.Link) { filter = "LINKS" } }
                items(cats, key = { "c:${it.id}" }) { c ->
                    ClipChip(c.name, active == c.id, palette, font, if (c.secret) Icons.Rounded.Lock else Icons.AutoMirrored.Rounded.Label) { filter = c.id }
                }
                item(key = "f:ADD") { ClipChip("", adding, palette, font, Icons.Rounded.Add) { adding = !adding } }
            } else {
                item(key = "m:close") { ClipChip(tr("Отмена"), false, palette, font, Icons.Rounded.Close) { assigning = null } }
                item(key = "m:none") {
                    ClipChip(tr("Без категории"), ClipCategories.assigned[moving] == null, palette, font) {
                        ClipCategories.assign(context, moving, null)
                        assigning = null
                    }
                }
                items(cats, key = { "m:${it.id}" }) { c ->
                    ClipChip(c.name, ClipCategories.assigned[moving] == c.id, palette, font, if (c.secret) Icons.Rounded.Lock else Icons.AutoMirrored.Rounded.Label) {
                        ClipCategories.assign(context, moving, c.id)
                        // запись в категории закрепляется: её не сотрёт «Очистить» и срок хранения
                        if (moving !in state.pinnedClips) actions.togglePinClip(moving)
                        assigning = null
                    }
                }
                item(key = "m:add") { ClipChip("", adding, palette, font, Icons.Rounded.Add) { adding = !adding } }
            }
        }
        // создание категории: готовые имена одним нажатием, своё имя — в настройках (там есть поле ввода)
        AnimatedVisibility(adding, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(horizontal = 2.dp)) {
                items(ClipCategories.presets.filter { (n, _) -> cats.none { it.name.equals(tr(n), ignoreCase = true) } }, key = { "p:${it.first}" }) { (n, secret) ->
                    ClipChip("+ " + tr(n), false, palette, font) {
                        val made = ClipCategories.create(context, tr(n), secret)
                        if (made != null && moving != null) {
                            ClipCategories.assign(context, moving, made.id)
                            if (moving !in state.pinnedClips) actions.togglePinClip(moving)
                            assigning = null
                        }
                        adding = false
                    }
                }
                item(key = "p:custom") {
                    ClipChip(tr("Своё имя"), false, palette, font, Icons.Rounded.Settings) {
                        adding = false
                        actions.openSettings()
                    }
                }
            }
        }
        if (items.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    tr(if (all.isEmpty()) "Скопируйте текст или картинку — они появятся здесь" else if (active == "ALL" || active == "IMAGES" || active == "LINKS") "Здесь пока ничего нет" else "Пусто: нажмите на запись и подержите, чтобы отнести её сюда"),
                    color = palette.muted, fontFamily = font, textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp)
                )
            }
        } else if (gridReady) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                gridItems(items, key = { it }) { t ->
                    val isPinned = t in pinnedSet
                    val image = ClipImages.isImage(t)
                    val longText = remember(t) { LongTexts.info(t) }
                    val cat = ClipCategories.byId(ClipCategories.assigned[t])
                    val moveTarget = assigning == t
                    Box(
                        Modifier.fillMaxWidth().animateItem().clip(RoundedCornerShape(16.dp))
                            .glassFill(if (isPinned) palette.accentSoft else palette.onLetter.copy(alpha = 0.07f).compositeOver(palette.letter), RoundedCornerShape(16.dp))
                            .then(if (isPinned || moveTarget) Modifier.border(1.5.dp, palette.accent.copy(alpha = if (moveTarget) 1f else 0.6f), RoundedCornerShape(16.dp)) else Modifier)
                            .combinedClickable(onLongClick = { assigning = if (moveTarget) null else t }) { actions.commitClip(t) }
                    ) {
                        if (image) {
                            // картинка — во всю плитку, как в Gboard
                            ClipThumb(t, Modifier.fillMaxWidth().height(112.dp), palette.func)
                            if (cat != null) {
                                Text(
                                    cat.name, color = Color.White, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1,
                                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        } else if (longText != null) {
                            // long copied text: a card with its size and first words; the text itself lives in a .txt file
                            Column(Modifier.heightIn(min = 96.dp).padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 34.dp)) {
                                if (cat != null) {
                                    Text(
                                        cat.name, color = palette.accent, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1,
                                        modifier = Modifier.padding(bottom = 2.dp)
                                    )
                                }
                                Text(
                                    tr("Long text") + " · " + LongTexts.sizeLabel(longText.bytes),
                                    color = palette.accent, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 2.dp)
                                )
                                Text(
                                    if (cat?.secret == true && !reveal) ClipCategories.mask(longText.preview) else longText.preview,
                                    color = if (isPinned) palette.onAccentSoft else palette.onLetter, fontFamily = font, fontSize = 14.sp,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Column(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 34.dp)) {
                                if (cat != null) {
                                    Text(
                                        cat.name, color = palette.accent, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1,
                                        modifier = Modifier.padding(bottom = 2.dp)
                                    )
                                }
                                // beta 91: only the start is laid out; measuring a whole long copy froze the panel. Tapping still pastes all of it.
                                val shown = remember(t) { t.take(400) }
                                Text(
                                    if (cat?.secret == true && !reveal) ClipCategories.mask(shown) else shown,
                                    color = if (isPinned) palette.onAccentSoft else palette.onLetter, fontFamily = font, fontSize = 14.sp,
                                    maxLines = 4, overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        // на картинке значки — на тёмной подложке, чтобы читались на любом фоне
                        val badgeBg = if (image) Color.Black.copy(alpha = 0.45f) else Color.Transparent
                        val badgeFg = if (image) Color.White else palette.muted
                        Column(Modifier.align(Alignment.TopEnd).padding(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Box(
                                Modifier.size(28.dp).clip(CircleShape).glassFill(badgeBg, CircleShape).clickable {
                                    ClipCategories.assign(context, t, null)
                                    actions.removeClip(t)
                                },
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Rounded.Close, tr("Удалить"), tint = badgeFg, modifier = Modifier.size(16.dp)) }
                            Box(
                                Modifier.size(28.dp).clip(CircleShape).glassFill(badgeBg, CircleShape).clickable { actions.togglePinClip(t) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (isPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin, tr("Закрепить"),
                                    tint = if (isPinned) palette.accent else badgeFg, modifier = Modifier.size(16.dp)
                                )
                            }
                            if (longText != null) {
                                Box(
                                    Modifier.size(28.dp).clip(CircleShape).clickable { actions.shareLongText(t) },
                                    contentAlignment = Alignment.Center
                                ) { Icon(Icons.Rounded.Share, tr("Share the file"), tint = badgeFg, modifier = Modifier.size(16.dp)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Фильтр-таблетка панели буфера: выбранная заливается акцентом, цвет меняется плавно. */
@Composable
private fun ClipChip(label: String, selected: Boolean, palette: KeyPalette, font: FontFamily, icon: ImageVector? = null, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) palette.accent else palette.func, tween(180), label = "clipChipBg")
    val fg by animateColorAsState(if (selected) palette.onAccent else palette.onFunc, tween(180), label = "clipChipFg")
    Row(
        Modifier.height(34.dp).clip(CircleShape).glassFill(bg, CircleShape).clickable(onClick = onClick)
            .padding(horizontal = if (label.isEmpty()) 9.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp))
        if (label.isNotEmpty()) Text(label, color = fg, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
    }
}

// ============================================================================
// ГОЛОСОВАЯ ПАНЕЛЬ (12.2.0 beta 71): Material 3 Expressive
// Микрофон-«печенька» перетекает в другую форму, когда вы говорите, и дышит в такт голосу; волны, мягкие круги
// и пружинные нажатия. Цвет и обе формы можно менять; приложение, которое слушает, выбирается отдельно.
// ============================================================================

private enum class VoiceView { MIC, METHODS, LOOK }

internal class VoiceMethod(val id: String, val title: String, val subtitle: String)

private val VOICE_ACCENTS = listOf("#D97757", "#9B4521", "#6750A4", "#00897B", "#1E88E5", "#C2185B", "#2E7D32", "#F9A825", "#E53935")

internal fun parseVoiceAccent(s: String): Color? =
    if (s.length == 7 && s[0] == '#') runCatching { Color(AndroidColor.parseColor(s)) }.getOrNull() else null

private fun readableOn(c: Color): Color = if (c.luminance() > 0.5f) Color(0xFF1B1B1B) else Color.White

private fun saveVoicePref(context: Context, key: String, value: String) =
    KeyboardPrefs.edit(context) { putString(key, value) }

/** Кто может слушать: встроенное распознавание, голосовые клавиатуры и приложения с окном «Говорите». */
internal var voiceMethodsCache: List<VoiceMethod>? = null

internal fun voiceMethods(context: Context): List<VoiceMethod> {
    val out = ArrayList<VoiceMethod>()
    out += VoiceMethod("auto", tr("Системный по умолчанию"), tr("Выбирает лучший вариант сам"))
    val pm = context.packageManager
    runCatching {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.enabledInputMethodList.filter { it.packageName != context.packageName }.forEach { ime ->
            val hasVoice = imm.getEnabledInputMethodSubtypeList(ime, true).any { it.mode == "voice" }
            if (hasVoice) out += VoiceMethod("ime:${ime.id}", ime.loadLabel(pm).toString(), tr("Голосовая клавиатура"))
        }
    }
    runCatching {
        val seen = HashSet<String>()
        pm.queryIntentActivities(VoiceBridge.recognizeIntent("en-US"), 0).forEach { info ->
            val pkg = info.activityInfo.packageName
            if (seen.add(pkg)) out += VoiceMethod("app:$pkg", info.loadLabel(pm).toString(), tr("Окно распознавания"))
        }
    }
    return out
}

/** Пружинное нажатие: элемент сжимается под пальцем и отскакивает. */
@Composable
private fun Modifier.voicePress(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.88f else 1f, spring(dampingRatio = 0.45f, stiffness = 700f), label = "voicePress")
    return this.graphicsLayer {
        scaleX = s
        scaleY = s
    }
}

@Composable
private fun VoiceSquircle(icon: ImageVector, label: String, palette: KeyPalette, boxSize: Dp = 56.dp, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.size(boxSize).voicePress(source).clip(RoundedCornerShape(boxSize * 0.36f)).glassFill(palette.func, RoundedCornerShape(boxSize * 0.36f))
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, label, tint = palette.onFunc, modifier = Modifier.size(boxSize * 0.46f))
    }
}

@Composable
private fun VoiceDot(color: Color, pulsing: Boolean) {
    val scale: State<Float> = if (pulsing) {
        rememberInfiniteTransition(label = "voiceDot").animateFloat(
            0.6f, 1.25f, infiniteRepeatable(tween(700, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "voiceDotScale"
        )
    } else remember { mutableFloatStateOf(1f) }
    Box(Modifier.size(10.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value }.background(color, CircleShape))
}

@Composable
private fun VoiceChip(
    text: String, bg: Color, fg: Color, font: FontFamily,
    leading: (@Composable () -> Unit)? = null, trailing: ImageVector? = null, onClick: (() -> Unit)? = null
) {
    val source = remember { MutableInteractionSource() }
    val base = Modifier.height(38.dp).voicePress(source).clip(CircleShape).glassFill(bg, CircleShape)
    Row(
        (if (onClick != null) base.clickable(interactionSource = source, indication = null, onClick = onClick) else base)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        leading?.invoke()
        Text(
            text, color = fg, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp)
        )
        if (trailing != null) Icon(trailing, null, tint = fg, modifier = Modifier.size(18.dp))
    }
}

/** Кольца вокруг микрофона: расходятся и гаснут, пока идёт запись, и чуть шире при громком голосе. */
@Composable
private fun VoiceHalo(color: Color, micSize: Dp, level: () -> Float) {
    val phase by rememberInfiniteTransition(label = "voiceHalo").animateFloat(
        0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart), label = "voiceHaloPhase"
    )
    Canvas(Modifier.size(micSize + 36.dp)) {
        val base = micSize.toPx() / 2f
        for (i in 0..1) {
            val p = (phase + i * 0.5f) % 1f
            drawCircle(color.copy(alpha = (1f - p) * 0.28f), radius = base * (1f + 0.42f * p + level() * 0.12f), center = center)
        }
    }
}

@Composable
private fun VoiceMicButton(
    voice: VoiceInput, idleSpec: WavySpec, activeSpec: WavySpec, accent: Color, onAccent: Color,
    palette: KeyPalette, micSize: Dp, onClick: () -> Unit
) {
    val listening = voice.listening
    // форма перетекает пружиной, а при речи ещё и «дышит» вместе с громкостью
    val listenP by animateFloatAsState(if (listening) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = 130f), label = "micMorph")
    val level by animateFloatAsState(
        if (listening) voice.rms.coerceIn(0f, 10f) / 10f else 0f, spring(dampingRatio = 0.7f, stiffness = 320f), label = "micLevel"
    )
    val bg by animateColorAsState(if (listening) accent else palette.func, tween(320), label = "micBg")
    val fg by animateColorAsState(if (listening) onAccent else palette.onFunc, tween(320), label = "micFg")
    // вращение крутится только во время записи — в покое панель не перерисовывается каждый кадр
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(listening) {
        if (listening) {
            while (true) {
                rotation.animateTo(rotation.value + 360f, tween(14000, easing = LinearEasing))
            }
        } else {
            rotation.snapTo(rotation.value % 360f)
            rotation.animateTo(if (rotation.value > 180f) 360f else 0f, spring(dampingRatio = 0.6f, stiffness = 120f))
        }
    }
    val source = remember { MutableInteractionSource() }
    Box(Modifier.size(micSize + 36.dp), contentAlignment = Alignment.Center) {
        if (listening) VoiceHalo(accent, micSize) { level }
        Box(
            Modifier.size(micSize)
                .voicePress(source)
                .graphicsLayer {
                    val s = 1f + level * 0.1f
                    scaleX = s
                    scaleY = s
                }
                .then(
                    LocalSkin.current?.buttons?.let { b -> Modifier.skinButtonSurface(b, palette, listening) }
                        ?: Modifier.glassMorph(idleSpec, activeSpec, { listenP * (0.55f + 0.45f * level) }, bg) { rotation.value % 360f }
                )
                .clickable(interactionSource = source, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            val skinTint = LocalSkin.current?.buttons?.text
            Icon(Icons.Outlined.Mic, null, tint = skinTint ?: fg, modifier = Modifier.size(micSize * 0.42f))
        }
    }
}

/** Живые столбики: выше при громком голосе, волной бегут слева направо. */
@Composable
private fun VoiceLevelBars(voice: VoiceInput, accent: Color, idleColor: Color, modifier: Modifier = Modifier) {
    val listening = voice.listening
    val level by animateFloatAsState(
        if (listening) voice.rms.coerceIn(0f, 10f) / 10f else 0f, spring(dampingRatio = 0.8f, stiffness = 260f), label = "barsLevel"
    )
    val on by animateFloatAsState(if (listening) 1f else 0f, tween(400), label = "barsOn")
    val phase = remember { Animatable(0f) }
    LaunchedEffect(listening) {
        if (listening) {
            while (true) {
                phase.animateTo(phase.value + 1f, tween(1500, easing = LinearEasing))
            }
        }
    }
    Canvas(modifier) {
        val bars = 19
        val gap = 5.dp.toPx()
        val w = ((size.width - gap * (bars - 1)) / bars).coerceIn(2f, 9.dp.toPx())
        val left = (size.width - (w * bars + gap * (bars - 1))) / 2f
        val mid = (bars - 1) / 2f
        val color = androidx.compose.ui.graphics.lerp(idleColor, accent, on)
        val amp = (level + 0.12f * on).coerceAtMost(1f)
        for (i in 0 until bars) {
            val envelope = 1f - 0.6f * (kotlin.math.abs(i - mid) / mid)
            val wobble = 0.4f + 0.6f * kotlin.math.abs(kotlin.math.sin(2f * Math.PI.toFloat() * phase.value + i * 0.62f))
            val h = w + (size.height - w) * amp * envelope * wobble
            drawRoundRect(
                color = color.copy(alpha = 0.35f + 0.65f * on),
                topLeft = Offset(left + i * (w + gap), (size.height - h) / 2f),
                size = Size(w, h),
                cornerRadius = CornerRadius(w / 2f)
            )
        }
    }
}

@Composable
private fun VoiceSubHeader(title: String, subtitle: String, palette: KeyPalette, font: FontFamily, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        VoiceSquircle(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад"), palette, boxSize = 44.dp, onClick = onBack)
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.onLetter, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = palette.muted, fontFamily = font, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun VoiceMethodRow(
    index: Int, method: VoiceMethod, selected: Boolean, accent: Color, onAccent: Color,
    palette: KeyPalette, font: FontFamily, onClick: () -> Unit
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(45L * index)
        shown = true
    }
    val appear by animateFloatAsState(if (shown) 1f else 0f, spring(dampingRatio = 0.75f, stiffness = 300f), label = "voiceRowIn")
    val bg by animateColorAsState(if (selected) accent.copy(alpha = 0.2f) else palette.func.copy(alpha = 0.55f), tween(260), label = "voiceRowBg")
    val ring by animateFloatAsState(if (selected) 1f else 0f, tween(260), label = "voiceRowRing")
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(24.dp)
    Row(
        Modifier.fillMaxWidth()
            .graphicsLayer {
                alpha = appear.coerceIn(0f, 1f)
                translationY = (1f - appear) * 24.dp.toPx()
            }
            .voicePress(source)
            .clip(shape).glassFill(bg, shape).border(2.dp, accent.copy(alpha = ring), shape)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(16.dp)).glassFill(if (selected) accent else palette.func, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (method.id == "auto") Icons.Rounded.AutoAwesome else Icons.Outlined.Mic, null,
                tint = if (selected) onAccent else palette.onFunc, modifier = Modifier.size(22.dp)
            )
        }
        Column(Modifier.weight(1f)) {
            Text(method.title, color = palette.onLetter, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(method.subtitle, color = palette.muted, fontFamily = font, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        AnimatedVisibility(
            visible = selected,
            enter = scaleIn(spring(dampingRatio = 0.5f, stiffness = 400f)) + fadeIn(),
            exit = scaleOut() + fadeOut()
        ) {
            Icon(Icons.Rounded.Check, null, tint = accent, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun VoiceMethodsView(
    methods: List<VoiceMethod>, selectedId: String, accent: Color, onAccent: Color,
    palette: KeyPalette, font: FontFamily, onPick: (String) -> Unit, onBack: () -> Unit
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        VoiceSubHeader(tr("Приложение для голоса"), tr("Выберите, кто слушает, когда вы нажимаете на микрофон"), palette, font, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            methods.forEachIndexed { i, m ->
                VoiceMethodRow(i, m, m.id == selectedId, accent, onAccent, palette, font) { onPick(m.id) }
            }
        }
    }
}

@Composable
private fun VoiceSwatch(color: Color, selected: Boolean, label: String, ringColor: Color, onClick: () -> Unit) {
    val s by animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = 450f), label = "voiceSwatch")
    Box(
        Modifier.size(42.dp).clip(CircleShape).border(2.dp, ringColor.copy(alpha = s.coerceIn(0f, 1f)), CircleShape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(5.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.fillMaxSize().clip(CircleShape).glassFill(color, CircleShape), contentAlignment = Alignment.Center) {
            Icon(
                Icons.Rounded.Check, label, tint = readableOn(color),
                modifier = Modifier.size(18.dp).graphicsLayer {
                    alpha = s.coerceIn(0f, 1f)
                    scaleX = s
                    scaleY = s
                }
            )
        }
    }
}

@Composable
private fun VoiceShapeChip(preset: ExpressiveShapePreset, selected: Boolean, accent: Color, palette: KeyPalette, onClick: () -> Unit) {
    val s by animateFloatAsState(if (selected) 1.12f else 1f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "voiceShapeChip")
    val bg by animateColorAsState(if (selected) accent else palette.func, tween(220), label = "voiceShapeChipBg")
    val spec = remember(preset) { WavySpec.of(preset) }
    Box(
        Modifier.size(50.dp)
            .graphicsLayer {
                scaleX = s
                scaleY = s
            }
            .glassWavy(spec, bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
    )
}

@Composable
private fun VoiceSectionLabel(text: String, palette: KeyPalette, font: FontFamily) {
    Text(text, color = palette.muted, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
}

@Composable
private fun VoiceLookView(
    settings: KeyboardSettings, idleSpec: WavySpec, accent: Color, palette: KeyPalette, font: FontFamily,
    context: Context, onBack: () -> Unit
) {
    val shapes = remember { ExpressiveShapePreset.decorative }
    val activeId = settings.voiceShapeActive.ifEmpty {
        if (idleSpec.preset == ExpressiveShapePreset.FLOWER_6) ExpressiveShapePreset.SUNNY_8.id else ExpressiveShapePreset.FLOWER_6.id
    }
    val idleId = settings.voiceShapeIdle.ifEmpty { idleSpec.preset?.id ?: "" }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        VoiceSubHeader(tr("Внешний вид"), tr("Цвет и форму микрофона можно менять"), palette, font, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            VoiceSectionLabel(uiL("Voice typing style", "Вид голосового ввода"), palette, font)
            var bar by remember { mutableStateOf(VoiceBarStyle.isOn(context)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(true to uiL("Listening bar", "Полоса"), false to uiL("Classic panel", "Классическая панель")).forEach { (value, label) ->
                    VoiceChip(label, if (bar == value) accent else palette.func, if (bar == value) readableOn(accent) else palette.onFunc, font, onClick = {
                        bar = value
                        VoiceBarStyle.set(context, value)
                    })
                }
            }
            VoiceSectionLabel(tr("Цвет акцента"), palette, font)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VoiceSwatch(palette.accent, settings.voiceAccent.isEmpty(), tr("Из темы"), palette.onLetter) { saveVoicePref(context, "voice_accent", "") }
                VOICE_ACCENTS.forEach { hex ->
                    VoiceSwatch(Color(AndroidColor.parseColor(hex)), settings.voiceAccent.equals(hex, ignoreCase = true), hex, palette.onLetter) {
                        saveVoicePref(context, "voice_accent", hex)
                    }
                }
            }
            VoiceSectionLabel(tr("Форма в покое"), palette, font)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                items(shapes) { p ->
                    VoiceShapeChip(p, p.id == idleId, accent, palette) { saveVoicePref(context, "voice_shape_idle", p.id) }
                }
            }
            VoiceSectionLabel(tr("Форма при записи"), palette, font)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                items(shapes) { p ->
                    VoiceShapeChip(p, p.id == activeId, accent, palette) { saveVoicePref(context, "voice_shape_active", p.id) }
                }
            }
        }
    }
}

@Composable
private fun VoiceMicView(
    state: KeyboardState, actions: KeyboardActions, voice: VoiceInput, palette: KeyPalette, font: FontFamily,
    idleSpec: WavySpec, activeSpec: WavySpec, accent: Color, onAccent: Color, chosen: VoiceMethod, onView: (VoiceView) -> Unit
) {
    val listening = voice.listening
    val external = chosen.id != "auto"
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val base = if (state.rambler) "Rambler" else if (listening) tr("Слушаю…") else tr("Готов слушать")
            VoiceChip(
                "$base · ${state.language.label}", accent.copy(alpha = 0.2f), palette.onLetter, font,
                leading = { VoiceDot(accent, listening) }
            )
            VoiceChip(
                if (external) chosen.title else tr("Авто"), palette.func, palette.onFunc, font,
                trailing = Icons.Rounded.KeyboardArrowDown, onClick = { onView(VoiceView.METHODS) }
            )
        }
        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
            // beta 72: the typed sentence stays here for 4 seconds, even when the speech service sends no live words
            val heard = voice.lastHeard
            LaunchedEffect(heard) {
                if (heard.isNotEmpty()) {
                    delay(4000)
                    voice.clearHeard()
                }
            }
            val live = voice.partial
            val partial = live.ifEmpty { heard }
            Crossfade(targetState = partial.isEmpty(), animationSpec = tween(260), label = "voiceText") { empty ->
                if (!empty) {
                    val shown = if (partial.length > 90) "…" + partial.takeLast(90) else partial
                    val cut = if (live.isEmpty()) shown.length else shown.trimEnd().lastIndexOf(' ') + 1
                    val text = buildAnnotatedString {
                        withStyle(SpanStyle(color = palette.onLetter)) { append(shown.substring(0, cut)) }
                        withStyle(SpanStyle(color = accent, fontWeight = FontWeight.ExtraBold)) { append(shown.substring(cut)) }
                    }
                    Text(
                        text, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 27.sp,
                        textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (external && !listening) tr("Нажмите на микрофон, чтобы говорить через {0}", chosen.title) else voice.status,
                            color = palette.muted, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
                        )
                        if (!voice.permissionGranted) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PillButton(tr("Разрешить микрофон"), accent, onAccent, font) { actions.requestMicPermission() }
                                PillButton(tr("Другой голосовой ввод"), palette.func, palette.onFunc, font) { actions.openVoiceFallback() }
                            }
                        } else if (voice.needsFallback) {
                            PillButton(tr("Другой голосовой ввод"), accent, onAccent, font) { actions.openVoiceFallback() }
                        }
                    }
                }
            }
        }
        VoiceLevelBars(voice, accent, palette.muted.copy(alpha = 0.5f), Modifier.fillMaxWidth(0.82f).height(34.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            VoiceSquircle(Icons.Rounded.Keyboard, tr("Клавиатура"), palette) { actions.togglePanel(ActivePanel.VOICE) }
            VoiceMicButton(voice, idleSpec, activeSpec, accent, onAccent, palette, 88.dp) { actions.toggleVoice() }
            VoiceSquircle(Icons.Rounded.Palette, tr("Внешний вид"), palette) { onView(VoiceView.LOOK) }
        }
    }
}

@Composable
internal fun VoicePanel(
    state: KeyboardState,
    actions: KeyboardActions,
    voice: VoiceInput,
    palette: KeyPalette,
    font: FontFamily,
    spec: WavySpec,
    settings: KeyboardSettings
) {
    val context = LocalContext.current
    val custom = remember(settings.voiceAccent) { parseVoiceAccent(settings.voiceAccent) }
    val accent = custom ?: palette.accent
    val onAccent = if (custom == null) palette.onAccent else readableOn(custom)
    val idleSpec = remember(settings.voiceShapeIdle, spec) {
        if (settings.voiceShapeIdle.isEmpty()) spec else WavySpec.of(ExpressiveShapePreset.fromId(settings.voiceShapeIdle))
    }
    val activeSpec = remember(settings.voiceShapeActive, idleSpec) {
        if (settings.voiceShapeActive.isNotEmpty()) WavySpec.of(ExpressiveShapePreset.fromId(settings.voiceShapeActive))
        else WavySpec.of(if (idleSpec.preset == ExpressiveShapePreset.FLOWER_6) ExpressiveShapePreset.SUNNY_8 else ExpressiveShapePreset.FLOWER_6)
    }
    // reading the names of other voice apps loads their files: done off the main thread, and kept for the next opening
    val methods by produceState(voiceMethodsCache ?: listOf(VoiceMethod("auto", tr("Системный по умолчанию"), tr("Выбирает лучший вариант сам")))) {
        value = withContext(Dispatchers.IO) { voiceMethods(context) }.also { voiceMethodsCache = it }
    }
    val chosen = methods.firstOrNull { it.id == settings.voiceMethod } ?: methods.first()
    var view by remember { mutableStateOf(if (state.voicePickApp) VoiceView.METHODS else VoiceView.MIC) }
    LaunchedEffect(Unit) { state.voicePickApp = false }
    var picked by remember { mutableStateOf(false) }
    LaunchedEffect(picked) {
        if (picked) {
            delay(320)
            picked = false
            view = VoiceView.MIC
        }
    }
    Box(Modifier.fillMaxSize().panelSurface(palette).padding(14.dp)) {
        AnimatedContent(
            targetState = view,
            transitionSpec = {
                val toSub = targetState != VoiceView.MIC
                (fadeIn(tween(260, delayMillis = 60)) +
                    scaleIn(initialScale = if (toSub) 0.92f else 1.06f, animationSpec = spring(dampingRatio = 0.8f, stiffness = 380f))) togetherWith
                    fadeOut(tween(140))
            },
            label = "voiceView"
        ) { v ->
            when (v) {
                VoiceView.MIC -> VoiceMicView(state, actions, voice, palette, font, idleSpec, activeSpec, accent, onAccent, chosen) { view = it }
                VoiceView.METHODS -> VoiceMethodsView(
                    methods, chosen.id, accent, onAccent, palette, font,
                    onPick = { id ->
                        saveVoicePref(context, "voice_method", id)
                        picked = true
                    },
                    onBack = { view = VoiceView.MIC }
                )
                VoiceView.LOOK -> VoiceLookView(settings, idleSpec, accent, palette, font, context) { view = VoiceView.MIC }
            }
        }
    }
}

@Immutable
internal data class PluginTab(
    val key: String,
    val icon: String,
    val title: String,
    val plugin: KeyboardPlugin,
    val pack: SymbolPack?,
    val panel: ScriptPanel? = null
)

/** Кнопка на вкладке действий: декларативное действие плагина или кнопка скрипта. */
@Immutable
internal data class PluginEntry(val icon: String, val title: String, val actionIndex: Int, val buttonId: String?)

@Composable
internal fun PluginsPanel(state: KeyboardState, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    val active = PluginRepository.active
    val scriptButtons = ScriptHost.buttons
    val scriptPanels = ScriptHost.panels
    val tabs = remember(active, scriptButtons, scriptPanels) {
        buildList {
            for (p in active) {
                if (p.actions.isNotEmpty() || scriptButtons.any { it.pluginId == p.id }) add(PluginTab("${p.id}#a", p.icon, p.name, p, null))
                scriptPanels.filter { it.pluginId == p.id }.forEach { sp -> add(PluginTab("${p.id}#p:${sp.id}", sp.icon, sp.title, p, null, sp)) }
                p.symbols.forEachIndexed { i, s -> add(PluginTab("${p.id}#s$i", s.icon, s.title, p, s)) }
            }
        }
    }
    val selected = tabs.indexOfFirst { it.key == state.pluginTab }.coerceAtLeast(0)
    val tab = tabs.getOrNull(selected)
    Column(Modifier.fillMaxSize().panelSurface(palette)) {
        if (tab == null) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
            ) {
                Icon(Icons.Rounded.Extension, null, tint = palette.muted, modifier = Modifier.size(36.dp))
                Text(
                    tr("Нет плагинов с действиями или символами"),
                    color = palette.onLetter, fontFamily = font, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
                )
                PillButton(tr("Открыть плагины"), palette.accent, palette.onAccent, font) { actions.openSettings() }
            }
        } else {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(tabs, key = { _, t -> t.key }) { i, t ->
                    val sel = i == selected
                    // вкладка всегда таблетка: квадратная выбранная вкладка выбивалась из скруглённой панели
                    val bg by animateColorAsState(if (sel) palette.accent else palette.func, tween(180), label = "ptabBg")
                    val fg by animateColorAsState(if (sel) palette.onAccent else palette.onFunc, tween(180), label = "ptabFg")
                    Row(
                        Modifier.height(36.dp).clip(CircleShape)
                            .glassFill(bg, CircleShape)
                            .clickable { state.pluginTab = t.key }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SpecIcon(t.icon, fg, 18.dp)
                        Text(
                            tr(t.title), color = fg, fontFamily = font,
                            fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1
                        )
                    }
                }
            }
            val pack = tab.pack
            val scriptPanel = tab.panel
            if (scriptPanel != null) {
                ScriptPanelView(scriptPanel, palette, font, Modifier.weight(1f).fillMaxWidth())
            } else if (pack != null) {
                val wide = remember(pack) { pack.items.any { it.length > 3 } }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(if (wide) 96.dp else 46.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    gridItems(pack.items) { s ->
                        Box(
                            Modifier.height(46.dp).clip(RoundedCornerShape(14.dp))
                                .glassFill(if (wide) palette.letter else Color.Transparent, RoundedCornerShape(14.dp))
                                .clickable { actions.commitSymbol(s) }.padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                tr(s), color = palette.onLetter, fontFamily = font, fontSize = if (wide) 14.sp else 24.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            } else {
                val plugin = tab.plugin
                val entries = remember(plugin, scriptButtons) {
                    plugin.actions.mapIndexed { i, a -> PluginEntry(a.icon, a.title, i, null) } +
                        scriptButtons.filter { it.pluginId == plugin.id }.map { PluginEntry(it.icon, it.title, -1, it.id) }
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(104.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    gridItems(entries) { e ->
                        val interaction = remember { MutableInteractionSource() }
                        val down by interaction.collectIsPressedAsState()
                        val corner by animateDpAsState(if (down) 26.dp else 16.dp, spring(dampingRatio = 0.55f, stiffness = 700f), label = "pact")
                        Row(
                            Modifier.height(48.dp).clip(RoundedCornerShape(corner)).glassFill(palette.letter, RoundedCornerShape(corner))
                                .clickable(interactionSource = interaction, indication = null) {
                                    if (e.buttonId != null) actions.runScriptButton(plugin.id, e.buttonId) else actions.runPluginAction(plugin.id, e.actionIndex)
                                }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SpecIcon(e.icon, palette.onLetter, 18.dp)
                            Text(
                                tr(e.title), color = palette.onLetter, fontFamily = font, fontWeight = FontWeight.Bold,
                                fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp
                            )
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PillButton("ABC", palette.func, palette.onFunc, font) { actions.togglePanel(ActivePanel.KEYBOARD) }
            Text(
                tr(state.pluginStatus), Modifier.weight(1f), color = palette.muted, fontFamily = font, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
            )
            RepeatingBackspace(palette) { actions.deleteBackward() }
        }
    }
}
// ----------------------------------------------------------------------------- панели скриптов

/** Панель, которую рисует скрипт плагина: render() вызывается заново после kb.refresh(). */
@Composable
internal fun ScriptPanelView(panel: ScriptPanel, palette: KeyPalette, font: FontFamily, modifier: Modifier) {
    val tick = ScriptHost.renderTick
    var clicks by remember { mutableIntStateOf(0) }
    val nodes = remember(panel, tick, clicks) { ScriptHost.render(panel) }
    val onClick: (ScriptCall, Any?) -> Unit = { call, value ->
        ScriptHost.invoke(call, value)
        clicks++
    }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for (n in nodes) ScriptNode(n, palette, font, onClick)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScriptNode(n: UiNode, palette: KeyPalette, font: FontFamily, onClick: (ScriptCall, Any?) -> Unit) {
    when (n) {
        is UiNode.Text -> Text(
            tr(n.text), color = n.color?.let { Color(it) } ?: palette.onLetter,
            fontFamily = if (n.mono) FontFamily.Monospace else font, fontSize = n.size.sp,
            fontWeight = if (n.bold) FontWeight.ExtraBold else FontWeight.Medium,
            fontStyle = if (n.italic) androidx.compose.ui.text.font.FontStyle.Italic else null,
            textAlign = when (n.align) {
                "center" -> TextAlign.Center
                "end", "right" -> TextAlign.End
                else -> TextAlign.Start
            },
            maxLines = n.maxLines, overflow = TextOverflow.Ellipsis,
            modifier = if (n.align != "start") Modifier.fillMaxWidth() else Modifier
        )
        is UiNode.Button -> {
            val bg = n.color?.let { Color(it) } ?: if (n.accent) palette.accent else palette.letter
            val fg = n.textColor?.let { Color(it) } ?: if (n.accent) palette.onAccent else palette.onLetter
            val enabled = !n.disabled && (n.action != null || n.longAction != null)
            Row(
                Modifier.then(if (n.wide) Modifier.fillMaxWidth() else Modifier).height(44.dp).clip(RoundedCornerShape(18.dp))
                    .glassFill(if (n.disabled) bg.copy(alpha = bg.alpha * 0.4f) else bg, RoundedCornerShape(18.dp))
                    .combinedClickable(
                        enabled = enabled,
                        onLongClick = n.longAction?.let { la -> { onClick(la, n.value) } }
                    ) { n.action?.let { onClick(it, n.value) } }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                if (n.icon.isNotEmpty()) SpecIcon(n.icon, fg, 18.dp)
                if (n.text.isNotEmpty()) Text(tr(n.text), color = fg, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
            }
        }
        is UiNode.Input -> {
            val empty = n.value.isEmpty()
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (n.title.isNotEmpty()) Text(tr(n.title), color = palette.muted, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(16.dp)).glassFill(palette.letter, RoundedCornerShape(16.dp))
                        .border(1.5.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .clickable { ScriptHost.openInput(n) }.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("✎", color = palette.accent, fontSize = 14.sp)
                    Text(
                        if (empty) tr(n.hint).ifEmpty { tr("Нажмите, чтобы ввести") } else n.value,
                        color = if (empty) palette.muted else palette.onLetter, fontFamily = font, fontSize = 14.sp,
                        maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        is UiNode.Toggle -> Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).glassFill(palette.letter, RoundedCornerShape(16.dp))
                .clickable(enabled = n.action != null) { n.action?.let { onClick(it, !n.checked) } }
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr(n.text), color = palette.onLetter, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Switch(
                checked = n.checked, onCheckedChange = { v -> n.action?.let { onClick(it, v) } },
                colors = SwitchDefaults.colors(checkedTrackColor = palette.accent, checkedThumbColor = palette.onAccent)
            )
        }
        is UiNode.Slider -> {
            var v by remember(n.value) { mutableFloatStateOf(n.value) }
            Column(Modifier.fillMaxWidth()) {
                if (n.text.isNotEmpty()) {
                    val shown = if (n.step >= 1f || (n.max - n.min) >= 20f) v.roundToInt().toString() else "%.2f".format(v)
                    Text("${tr(n.text)}: $shown", color = palette.onLetter, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                Slider(
                    value = v,
                    onValueChange = { x -> v = if (n.step > 0f) (kotlin.math.round((x - n.min) / n.step) * n.step + n.min).coerceIn(n.min, n.max) else x },
                    onValueChangeFinished = { n.action?.let { onClick(it, v.toDouble()) } },
                    valueRange = n.min..n.max,
                    colors = SliderDefaults.colors(thumbColor = palette.accent, activeTrackColor = palette.accent)
                )
            }
        }
        is UiNode.Progress -> {
            val p = n.value
            if (p == null) LinearWavyProgressIndicator(Modifier.fillMaxWidth(), color = palette.accent, trackColor = palette.letter)
            else LinearWavyProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth(), color = palette.accent, trackColor = palette.letter)
        }
        is UiNode.Divider -> HorizontalDivider(color = palette.muted.copy(alpha = 0.3f))
        is UiNode.Box -> {
            val shape = RoundedCornerShape(n.radius.dp)
            Column(
                Modifier.fillMaxWidth().clip(shape).glassFill(n.color?.let { Color(it) } ?: palette.letter, shape)
                    .then(if (n.border != null) Modifier.border(1.5.dp, Color(n.border), shape) else Modifier)
                    .clickable(enabled = n.action != null) { n.action?.let { onClick(it, n.value) } }
                    .padding(n.padding.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (c in n.children) ScriptNode(c, palette, font, onClick)
            }
        }
        is UiNode.Tabs -> Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (item in n.items) {
                val sel = item.value == n.selected || item.text == n.selected?.toString()
                Row(
                    Modifier.clip(CircleShape).glassFill(if (sel) palette.accent else palette.func, CircleShape)
                        .clickable(enabled = n.action != null) { n.action?.let { onClick(it, item.value) } }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val fg = if (sel) palette.onAccent else palette.onFunc
                    if (item.icon.isNotEmpty()) SpecIcon(item.icon, fg, 16.dp)
                    if (item.text.isNotEmpty()) Text(tr(item.text), color = fg, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                }
            }
        }
        is UiNode.Canvas -> {
            val measurer = rememberTextMeasurer()
            val path = remember { Path() }
            val dens = LocalDensity.current.density
            Box(
                Modifier.fillMaxWidth().height(n.height.dp).clip(RoundedCornerShape(16.dp))
                    .then(
                        if (n.action != null) Modifier.pointerInput(n.action) {
                            detectTapGestures { p -> onClick(n.action, mapOf("x" to (p.x / dens).toDouble(), "y" to (p.y / dens).toDouble())) }
                        } else Modifier
                    )
                    .drawBehind { drawOverlayItems(n.items, measurer, path) }
            )
        }
        is UiNode.Scroll -> {
            val sized = if (n.height > 0f) Modifier.heightIn(max = n.height.dp) else Modifier
            if (n.horizontal) Row(
                Modifier.fillMaxWidth().then(sized).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (c in n.children) ScriptNode(c, palette, font, onClick)
            } else Column(
                Modifier.fillMaxWidth().then(sized).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (c in n.children) ScriptNode(c, palette, font, onClick)
            }
        }
        is UiNode.Row -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in n.children) ScriptNode(c, palette, font, onClick)
        }
        is UiNode.Column -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in n.children) ScriptNode(c, palette, font, onClick)
        }
        is UiNode.Grid -> if (n.columns > 0) {
            // фиксированное число колонок: ширина ячейки считается от ширины панели, а не от dpi
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in n.items.chunked(n.columns)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (item in row) {
                            ScriptGridItem(item, n, palette, font, onClick, Modifier.weight(1f))
                        }
                        repeat(n.columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        } else FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (item in n.items) {
                ScriptGridItem(item, n, palette, font, onClick, Modifier.widthIn(min = n.minWidth.dp))
            }
        }
        is UiNode.Spacer -> Spacer(Modifier.height(n.size.dp))
        is UiNode.Image -> {
            val img = remember(n.src) { IconStore.decodeDataUri(n.src) }
            if (img != null) Image(
                img, null,
                Modifier.size(n.size.dp).clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = n.action != null) { n.action?.let { onClick(it, n.value) } }
            )
        }
        is UiNode.Error -> Text("⚠ ${n.message}", color = palette.accent, fontFamily = font, fontSize = 13.sp)
    }
}

/** Ячейка сетки мода: одинаковая ширина в режиме фиксированных колонок, иначе — по minWidth. */
@Composable
private fun ScriptGridItem(
    item: GridItem,
    grid: UiNode.Grid,
    palette: KeyPalette,
    font: FontFamily,
    onClick: (ScriptCall, Any?) -> Unit,
    modifier: Modifier
) {
    Row(
        modifier.height(grid.height.dp).clip(RoundedCornerShape(14.dp))
            .glassFill(palette.letter.copy(alpha = palette.letter.alpha * 0.7f), RoundedCornerShape(14.dp))
            .clickable(enabled = grid.action != null) { grid.action?.let { onClick(it, item.value) } }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
    ) {
        if (item.icon.isNotEmpty()) SpecIcon(item.icon, palette.onLetter, 20.dp)
        if (item.text.isNotEmpty()) Text(
            tr(item.text), color = palette.onLetter, fontFamily = font,
            fontSize = if (item.text.length <= 2) 22.sp else 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

/** Поле ввода мода над клавиатурой: заголовок, набранный текст, ← закрыть, ✓ отправить. */
@Composable
internal fun ScriptInputBar(actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    val text = ScriptHost.promptText
    val title = ScriptHost.promptTitle
    Row(
        Modifier.fillMaxWidth().panelSurface(palette).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).glassFill(palette.func, CircleShape).clickable { actions.scriptPromptDone(false) },
            contentAlignment = Alignment.Center
        ) { Text("←", color = palette.onFunc, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp) }
        Column(Modifier.weight(1f)) {
            if (title.isNotEmpty()) Text(tr(title), color = palette.accent, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
            Text(
                if (text.isEmpty()) tr(ScriptHost.promptHint).ifEmpty { tr("Введите текст") } else text + "▏",
                color = if (text.isEmpty()) palette.muted else palette.onLetter,
                fontFamily = font, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            Modifier.size(40.dp).clip(CircleShape).glassFill(palette.accent, CircleShape).clickable { actions.scriptPromptDone(true) },
            contentAlignment = Alignment.Center
        ) { Text("✓", color = palette.onAccent, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp) }
    }
}

/**
 * Панель ИИ над клавиатурой (как инструменты письма Gboard в PixelBoard): исправить, тон, короче, эмодзи, дописать
 * и своё указание. Работает с выделением или со всем текстом поля; последнюю правку можно отменить.
 */
@Composable
internal fun AiWriteBar(state: KeyboardState, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    if (state.panel == ActivePanel.AI_PROMPT) {
        val prompt = state.aiPrompt
        Row(
            Modifier.fillMaxWidth().panelSurface(palette).padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).glassFill(palette.func, CircleShape).clickable { actions.togglePanel(ActivePanel.AI_WRITE) },
                contentAlignment = Alignment.Center
            ) { Text("←", color = palette.onFunc, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp) }
            Text(
                if (prompt.isEmpty()) tr("Что сделать? Например: «ответь вежливо», «переведи на английский»") else prompt,
                color = if (prompt.isEmpty()) palette.muted else palette.onLetter,
                fontFamily = font, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            val ready = prompt.isNotBlank()
            val bg by animateColorAsState(if (ready) palette.accent else palette.func, label = "aiSend")
            Box(
                Modifier.size(40.dp).clip(CircleShape).glassFill(bg, CircleShape).clickable(enabled = ready) { actions.aiTool("send") },
                contentAlignment = Alignment.Center
            ) { Text("↑", color = if (ready) palette.onAccent else palette.muted, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp) }
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().panelSurface(palette).horizontalScroll(rememberScrollState()).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AnimatedVisibility(state.aiCanUndo, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
            AiChip("↶", tr("Отменить"), false, true, palette, font) { actions.aiTool("undo") }
        }
        for (task in AiTask.TOOLS) {
            AiChip(task.icon, tr(task.title), state.aiTask == task.id, task == AiTask.PROOFREAD, palette, font) { actions.aiTool(task.id) }
        }
        AiChip(AiTask.CUSTOM.icon, tr(AiTask.CUSTOM.title), false, false, palette, font) { actions.aiTool("prompt") }
    }
}

@Composable
private fun AiChip(icon: String, title: String, busy: Boolean, accent: Boolean, palette: KeyPalette, font: FontFamily, onClick: () -> Unit) {
    // кнопка, над которой думает ИИ, мягко «дышит»
    val pulse = if (busy) {
        rememberInfiniteTransition(label = "aiChip").animateFloat(0.55f, 1f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "aiChipA").value
    } else 1f
    val bg = if (accent || busy) palette.accent else palette.func
    val fg = if (accent || busy) palette.onAccent else palette.onFunc
    Row(
        Modifier.clip(CircleShape).glassFill(bg.copy(alpha = bg.alpha * pulse), CircleShape).clickable(enabled = !busy, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(icon, fontSize = 14.sp, color = fg)
        Text(if (busy) tr("ИИ думает…") else title, color = fg, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, maxLines = 1)
    }
}
