@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class
)

package com.expressive.keyboard

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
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
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.inputmethod.EditorInfo
import androidx.annotation.RequiresApi
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import kotlinx.coroutines.asCoroutineDispatcher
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
// 10. СОСТОЯНИЕ, ГОЛОС И СЕРВИС КЛАВИАТУРЫ
// ============================================================================

private val OFFER_BREAKERS = setOf(KeyType.CHARACTER, KeyType.SPACE, KeyType.BACKSPACE, KeyType.ENTER)

/** 12.1.0 alpha 35: what the last hold on Enter did and what the text field told us (flags only, never typed text): shown in the Diagnostics report. */
internal object HoldEnterLog {
    @Volatile var last: String = "not used yet"
}

/** Скорость набора для события "typing" (только время и вид клавиши, без букв). */
private val typingStats = TypingStats()

private val PAIRS = mapOf('(' to ')', '[' to ']', '{' to '}', '«' to '»')

/** Поле ввода не удалось определить — сохраняем страницу символов при ближайшем перезапуске окна. */
private const val KEEP_PAGE_ANY_FIELD = "*"

/** 12.1.0 alpha 12: kinds of question to the typing app that go to the helper thread (see askAsync). */
private const val READ_KINDS = 4
private const val KIND_CURSOR = 0
private const val KIND_CALC = 1
private const val KIND_SENTENCE = 2
private const val KIND_EMPTY = 3

/** 12.1.0 alpha 12: a question to the typing app on the calling thread, timed by the function that asked (see TextReads in Diagnostics.kt). */
private fun InputConnection.timedBefore(n: Int, site: String): CharSequence? {
    val t0 = System.nanoTime()
    return try { getTextBeforeCursor(n, 0) } finally { TextReads.main(site, (System.nanoTime() - t0) / 1_000_000L) }
}

private fun InputConnection.timedAfter(n: Int, site: String): CharSequence? {
    val t0 = System.nanoTime()
    return try { getTextAfterCursor(n, 0) } finally { TextReads.main(site, (System.nanoTime() - t0) / 1_000_000L) }
}

internal data class FieldFlags(
    val isPassword: Boolean = false,
    val suggestions: Boolean = true,
    val autoCorrect: Boolean = true,
    val autoCap: Boolean = false,
    /** Приложение просит не запоминать набранное (вкладка инкогнито в браузере: IME_FLAG_NO_PERSONALIZED_LEARNING). */
    val noLearning: Boolean = false
)

/** Подсказка «↶ …»: вернуть только что стёртый кусок текста. */
private const val RESTORE_DELETED = "\u0000restore"

/** Два последних слова перед курсором, между ними — только пробелы. */
private val PREV2_RE = Regex("([\\p{L}\\p{M}'’-]+)\\s+([\\p{L}\\p{M}'’-]+)\\s*$")

// Regexes used on the typing path live here and are built once (before 12.1.0 each call built its own).
private val TOKEN_AT_END_RE = Regex("\\S+$")
private val WORD_AT_END_RE = Regex("[\\p{L}\\p{M}]+(?:['’-][\\p{L}\\p{M}]+)*$")
private val LAST_TOKEN_RE = Regex("(\\S+)(\\s*)$")
private val SPACES_RE = Regex("\\s+")
private val BLANKS_RE = Regex("[ \\t]+")
private val LINE_BREAKS_RE = Regex("\\s*\\n+\\s*")

/** beta 48: a hide followed by a show this soon is the same show: the opening animation does not play again. */
private const val QUICK_RESHOW_MS = 400L

class ComposeKeyboardService : InputMethodService(),
    LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner, KeyboardActions, ScriptBridge {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateController = SavedStateRegistryController.create(this)
    // ошибка в фоновой задаче (подсказки, буфер, GIF) пишется в журнал, а не роняет клавиатуру
    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate +
            kotlinx.coroutines.CoroutineExceptionHandler { _, e -> android.util.Log.e("ExpressiveKeyboard", "background task failed", e) }
    )

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private val kb = KeyboardState()
    /**
     * Поле, где язык сменили со страницы символов. Смена языка переключает подтип ввода, и система может заново
     * открыть окно ввода в том же поле — тогда страницу символов надо вернуть, иначе выбрасывает на буквы.
     */
    private var keepSymbolsPageFor: String? = null
    /** Действия для интерфейса: сбой одного нажатия сбрасывает набор, а не роняет клавиатуру. */
    private val safeActions: KeyboardActions = SafeActions(this) { recoverInputState() }
    private lateinit var voice: VoiceInput
    private var clipboardManager: ClipboardManager? = null
    /** Время копирования последней записи буфера, которую уже видели. */
    private var lastClipStamp = -1L
    private var clipOfferAt = 0L
    /** Слово, на которое нажали: его варианты в строке подсказок, выбор заменяет слово целиком. */
    private data class TapWord(val start: Int, val end: Int, val word: String)
    private var tapWord: TapWord? = null
    private var inputView: View? = null
    private var composeView: ComposeView? = null
    private var navColor: Int? = null
    /** Размытие под окном клавиатуры (px) и дымка поверх него — «Жидкое стекло». */
    private var blurRadius = 0
    private var blurTint = AndroidColor.TRANSPARENT
    private var blurCornerDp = 28f
    private var navLight = false
    /** Что уже поставлено окну: фон и размытие меняем только при изменении — иначе окно перекладывается
     *  при каждом показе, и приложение под клавиатурой дёргается и прокручивается. */
    private var appliedBg: Any? = null
    private var appliedWindow: Window? = null
    private var appliedEco: Boolean? = null
    /** Фон окна, который мы поставили для размытия: если система или прошивка его подменили, ставим заново. */
    private var blurDrawable: android.graphics.drawable.Drawable? = null
    private var overflowStreak = 0
    /** Пауза между проверками размытия: пока всё в порядке, растёт — не нужно будить главный поток каждые 1.5 с. */
    private var blurWatchDelay = 1500L
    private val blurWatch = object : Runnable {
        override fun run() {
            val v = inputView ?: return
            if (!v.isAttachedToWindow) return
            if (isInputViewShown) {
                fitBlurToKeyboard()
                restoreBlurIfLost()
            }
            v.postDelayed(this, blurWatchDelay)
            blurWatchDelay = (blurWatchDelay + 1500L).coerceAtMost(6000L)
        }
    }

    /** Режим энергосбережения системы: анимации нажатий отключаются. */
    private val powerReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = PowerState.update(this@ComposeKeyboardService)
    }

    // --- отслеживание текста (без синхронных IPC-запросов к полю ввода) ---
    private var composing = ""
    private var composingStart = -1
    private var expSelStart = -1
    private var expSelEnd = -1
    private var lastCommittedWord = ""
        // 12.1.0 alpha 8: every assignment (even of the same word) starts a new "epoch" for the word-before-previous cache
        set(value) { field = value; prev2Epoch++ }
    private var prev2Epoch = 0
    private var prev2CacheEpoch = -1
    private var prev2CacheCursor = -1
    private var prev2CachePrev = ""
    private var prev2CacheValue = ""
    private var lastTypedChar: Char? = null
    private var undo: UndoAutoCorrectState? = null
    /** 12.2.0 beta 70: the shortcut the person just took back with backspace; the next space types it as it is instead of expanding it again. */
    private var snippetDeclined: String? = null
    private var autoSpace = false
    private var lastActionWasSpace = false
    private var charBeforeSpace: Char? = null
    private var charBeforeAutoSpace: Char? = null
    /** Пробел поставили сами после запятой/«!»/«?» — его убирает следующий «/», «@» или скобка. */
    private var punctSpace = false
    private var lastSpaceTime = 0L
    private var lastShiftTime = 0L
    private var lastDeleteAt = 0L
    private var flags = FieldFlags()
    private var predictionJob: Job? = null
    private var precomputed: String? = null
    private var precomputedOwn: String? = null
    private var precomputedFor = ""
    /** В текущем «слове» до курсора есть не-буквы (например «:date») — только тогда автозамене нужно читать поле. */
    private var tokenHasSymbol = true
    /** Shift включила сама клавиатура (начало предложения), а не пользователь. */
    private var autoShift = false
    /** Слово начато с заглавной вручную (имя, название) или после @ # / — его не исправляем. */
    private var noCorrectWord = false
    /** Последнее слово вставлено свайпом: следующая буква начнёт новое слово, ⌫ удалит его целиком. */
    private var glideWord = false
    private var glideJob: Job? = null
    /** Регистр до последней буквы — чтобы вернуть его, если касание превратилось в свайп. */
    private var shiftBeforeKey = ShiftState.OFF
    /** Нажатые клавиши текущего слова для корейского (слоги) и вьетнамского (Telex): composing = compose(raw). */
    private var rawComposing = ""
    /** Точка касания последней клавиши и касания по буквам текущего слова (для автоисправления). */
    private var pendingTouch: KeyTouch? = null
    private val wordTouches = ArrayList<KeyTouch?>()
    private var touchesFor = ""
    /** Варианты для текущего набора пиньинем/ромадзи и для какого набора они посчитаны. */
    private var cjk: List<CjkCandidate> = emptyList()
    private var cjkFor = ""
    /** Фраза, собираемая по частям из одного набора: запомнится целиком, когда набор кончится. */
    private var cjkPhraseRaw = ""
    private val cjkPhrase = StringBuilder()
    private var cjkPieces = 0

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { syncClipboard() }

    /**
     * forPower() копирует объект настроек при включённом энергосбережении, а settings читается на каждое нажатие
     * и на каждую перерисовку. Держим последний результат: исходный объект меняется только при правке настроек.
     */
    private var settingsBase: KeyboardSettings? = null
    private var settingsSaver: Boolean? = null
    private var settingsSimple = 0
    @Volatile private var settingsCached: KeyboardSettings? = null

    private val settings: KeyboardSettings get() {
        val base = KeyboardPrefs.current(this)
        val saver = PowerState.saver
        val simple = (if (SimpleMode.active) 1 else 0) + (if (SimpleMode.material) 2 else 0)
        val cached = settingsCached
        if (cached != null && base === settingsBase && saver == settingsSaver && simple == settingsSimple) return cached
        return SimpleMode.apply(base.forPower(saver)).also {
            settingsBase = base
            settingsSaver = saver
            settingsSimple = simple
            settingsCached = it
        }
    }

    /** Строка, в которую сейчас печатает клавиатура вместо поля: переводчик или поиск эмодзи. */
    private var panelInput: String?
        get() = when (kb.panel) {
            ActivePanel.TRANSLATE -> kb.translatorInput
            ActivePanel.EMOJI_SEARCH -> kb.emojiQuery
            ActivePanel.GIF_SEARCH -> kb.gifQuery
            ActivePanel.AI_PROMPT -> kb.aiPrompt
            ActivePanel.SCRIPT_INPUT -> ScriptHost.promptText
            else -> null
        }
        set(v) {
            when (kb.panel) {
                ActivePanel.TRANSLATE -> {
                    val text = v.orEmpty()
                    kb.translatorInput = text
                    kb.translatorCursor = kb.translatorCursor.coerceIn(0, text.length)
                }
                ActivePanel.EMOJI_SEARCH -> kb.emojiQuery = v.orEmpty()
                ActivePanel.GIF_SEARCH -> kb.gifQuery = v.orEmpty()
                ActivePanel.AI_PROMPT -> kb.aiPrompt = v.orEmpty()
                ActivePanel.SCRIPT_INPUT -> ScriptHost.promptChanged(v.orEmpty())
                else -> Unit
            }
            // в переводчике — подсказки и исправления для набираемого слова, как в обычном поле
            if (kb.panel == ActivePanel.TRANSLATE) schedulePanelPredictions()
        }

    private class PanelWord(val text: String, val start: Int, val end: Int, val prev: String)
    private class PanelFix(val start: Int, val end: Int, val word: String, val fix: String)
    private class PanelUndo(val after: String, val before: String, val cursor: Int)

    /** Курсор переводчика, всегда в границах текста. */
    private fun translatorCursor(): Int = kb.translatorCursor.coerceIn(0, kb.translatorInput.length)

    private fun isPanelWordChar(ch: Char) = isWordLetter(ch) || ch == '\'' || ch == '’' || ch == '-'

    /** Слово под курсором: тап внутри слова редактирует его целиком, а не только часть после курсора. */
    private fun panelWordAt(text: String, cursor: Int): PanelWord? {
        var probe = cursor.coerceIn(0, text.length)
        if (probe >= text.length || !isPanelWordChar(text[probe])) {
            if (probe > 0 && isPanelWordChar(text[probe - 1])) probe-- else return null
        }
        var start = probe
        while (start > 0 && isPanelWordChar(text[start - 1])) start--
        var end = probe + 1
        while (end < text.length && isPanelWordChar(text[end])) end++
        val word = text.substring(start, end)
        val prev = TypingScan.wordBeforeSpaces(text, start)
        return PanelWord(word, start, end, prev)
    }

    /** Вставить текст в позицию курсора переводчика. */
    private fun translatorInsert(text: String) {
        val t = kb.translatorInput
        val c = translatorCursor()
        panelUndo = null
        kb.translatorCursor = c + text.length
        panelInput = t.substring(0, c) + text + t.substring(c)
    }

    /** Заменить кусок текста переводчика (например, слово выбранной подсказкой). */
    private fun translatorReplace(start: Int, end: Int, text: String) {
        val t = kb.translatorInput
        val s = start.coerceIn(0, t.length)
        val e = end.coerceIn(s, t.length)
        panelUndo = null
        kb.translatorCursor = s + text.length
        panelInput = t.substring(0, s) + text + t.substring(e)
    }

    /** Исправление слова под курсором: (границы, слово, исправление), считается заранее. */
    private var panelCorrection: PanelFix? = null
    /** Пробел в переводчике исправил слово: (текст после, текст до, курсор) — ⌫ возвращает как было. */
    private var panelUndo: PanelUndo? = null

    private fun schedulePanelPredictions() {
        predictionJob?.cancel()
        panelCorrection = null
        if (!settings.showSuggestions) return
        val text = kb.translatorInput
        val cursor = translatorCursor()
        val at = panelWordAt(text, cursor)
        val word = at?.text.orEmpty()
        val prev = at?.prev ?: TypingScan.wordBeforeSpaces(text, cursor.coerceIn(0, text.length))
        val lang = Languages.withUser(kb.language)
        val s = settings
        predictionJob = serviceScope.launch {
            val snap = withContext(Dispatchers.Default) {
                val me = coroutineContext[Job]
                WordPredictorEngine.predict(word, prev, null, lang, false, s.autoCorrectStrength, s.autoCorrect, null, null) { me?.isActive == false }
            } ?: return@launch
            // курсор мог уйти на другое слово, пока считали, — подсказки для старого уже не нужны
            if (kb.translatorInput != text || kb.translatorCursor != cursor || kb.panel != ActivePanel.TRANSLATE) return@launch
            kb.suggestions = snap.chips
            if (at != null && word.isNotEmpty()) {
                panelCorrection = snap.autoCorrection?.takeIf { it != word && s.autoCorrect }
                    ?.let { PanelFix(at.start, at.end, word, it) }
            }
        }
    }

    /** Пробел в переводчике: в конце текста слово с ошибкой исправляется, ⌫ сразу после — отменяет. */
    private fun panelSpace(t: String) {
        // поиск эмодзи, GIF и поле мода по-прежнему дописывают в конец
        if (kb.panel != ActivePanel.TRANSLATE) {
            panelInput = "$t "
            return
        }
        val c = translatorCursor()
        val fix = panelCorrection?.takeIf { c == t.length && it.end == c && it.word.isNotEmpty() }
        if (fix != null) {
            val next = t.substring(0, fix.start) + fix.fix + " " + t.substring(fix.end)
            panelUndo = PanelUndo(next, t, t.length)
            kb.translatorCursor = fix.start + fix.fix.length + 1
            panelInput = next
        } else translatorInsert(" ")
    }

    private fun dataPrefs() = getSharedPreferences(WordPredictorEngine.DATA_PREFS, Context.MODE_PRIVATE)

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        // 12.0.0 beta: safe mode decides first (it may start without your plugins or put the settings back) and the timers start
        Diag.serviceCreated()
        StartProbe.begin(this)
        SafeMode.begin(this)
        RunMarker.collectLeftover(this)
        McpRuntime.startIfEnabled(this)
        PartGuard.attach(this)
        BackgroundBatch.attach(this)
        SlowFrameLog.attach(this)
        Diag.describeWith { "panel=${kb.panel.name} language=${kb.language.id}" + GameHost.phaseNote().let { if (it.isEmpty()) "" else " $it" } }
        IdleAudit.watch("motion sensors") { if (ModSensors.listening) 1 else 0 }
        IdleAudit.watch("timing sampler") { if (Diag.isRunning()) 1 else 0 }
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        KeyboardPrefs.ensureInit(this)
        WordPredictorEngine.ensureInitialized(this)
        // the typing library import is gone as of 12.2.0 beta 114: delete the file an earlier beta saved
        serviceScope.launch(Dispatchers.IO) { runCatching { java.io.File(filesDir, "typing_library.js").delete() } }
        EmojiCatalog.warmUp(this)
        serviceScope.launch(Dispatchers.Default) { KeyVariantsCatalog.warmUp() }
        // 12.1.0 beta 17: the first toFloatOrNull / toDoubleOrNull of a process compiles a large regular expression (about 190 ms on the Redmi 9C,
        // seen on the main thread in KeyAccuracy.load at the first key press). Do it here, on another thread, long before a key is pressed.
        serviceScope.launch(Dispatchers.Default) { "1.5".toFloatOrNull(); "1.5".toDoubleOrNull() }
        EmojiRecents.load(this)
        IconStore.ensureLoaded(this)
        ScriptHost.bridge = this
        PluginRepository.ensureLoaded(this)
        // язык, на котором закончили в прошлый раз
        val enabled = Languages.enabled(settings)
        kb.language = dataPrefs().getString("last_language", null)?.let { id -> enabled.firstOrNull { it.id == id } } ?: enabled.first()
        WordPredictorEngine.onDictionaryLoaded = { if (composing.isEmpty() || precomputedFor != composing) schedulePredictions() }
        // ответ системной проверки пришёл, пока слово ещё набирается, — обновить подсказки
        SystemSpell.onResult = { w -> if (composing == w || (composing.isEmpty() && tapWord?.word == w)) schedulePredictions() }
        WordPredictorEngine.prepare(this, kb.language)
        Cjk.prepare(this, kb.language)
        runCatching {
            val arr = JSONArray(dataPrefs().getString("pinned_clips", "[]"))
            for (i in 0 until arr.length()) kb.pinnedClips += arr.getString(i)
        }
        // история буфера переживает закрытие клавиатуры системой. Диск и JSON-разбор уводим в фон:
        // на длинной истории это заметная пауза перед первым кадром
        val bootSettings = settings
        val pinned = kb.pinnedClips.toList()
        if (bootSettings.clipboardHistory && !bootSettings.incognito) {
            serviceScope.launch(Dispatchers.IO) {
                val loaded = ClipStore.load(this@ComposeKeyboardService, bootSettings).take(bootSettings.clipboardSize)
                val keep = withContext(Dispatchers.Main.immediate) {
                    // скопированное уже после запуска остаётся сверху и не дублируется
                    val fresh = kb.clipboard.filter { it !in loaded }
                    val older = loaded.filter { it !in fresh }
                    kb.clipboard.clear()
                    kb.clipboard.addAll(fresh + older)
                    kb.pinnedClips + kb.clipboard
                }
                ClipImages.cleanup(this@ComposeKeyboardService, keep)
            }
        } else {
            serviceScope.launch(Dispatchers.IO) {
                ClipImages.cleanup(this@ComposeKeyboardService, pinned)
            }
        }
        voice = VoiceInput(this, onResult = ::commitVoice, onNoEngine = ::launchVoiceWindow)
        voice.onEnd = ::voiceBarEnd
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboardManager?.addPrimaryClipChangedListener(clipListener)
        syncClipboard()
        PowerState.update(this)
        runCatching { registerReceiver(powerReceiver, android.content.IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)) }
        Subtypes.register(this, enabled)
        // события модов о смене панели и Shift — из состояния, где бы его ни поменяли
        serviceScope.launch {
            var lastPanel = kb.panel
            androidx.compose.runtime.snapshotFlow { kb.panel }.collect { p ->
                if (lastPanel == ActivePanel.SCRIPT_INPUT && p != ActivePanel.SCRIPT_INPUT) ScriptHost.promptClosed()
                lastPanel = p
                ScriptHost.voiceBusy = p == ActivePanel.VOICE || kb.voiceBar != VoiceBarPhase.OFF
                if (ScriptHost.has("panel")) ScriptHost.emit("panel", p.name.lowercase())
            }
        }
        serviceScope.launch {
            androidx.compose.runtime.snapshotFlow { kb.shift }.collect { s ->
                if (ScriptHost.has("shift")) ScriptHost.emit("shift", scriptShift())
            }
        }
        Diag.createDone()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        StartProbe.mark("onConfigurationChanged")
        invalidatePredictions()
        pendingTouch = null
        DynamicZones.disable()
        super.onConfigurationChanged(newConfig)
        if (isInputViewShown) {
            runCatching { SimpleMode.update(this, currentInputEditorInfo?.packageName.orEmpty(), newConfig.orientation) }
            schedulePredictions()
        }
        if (ScriptHost.has("device")) ScriptHost.emit("device", ScriptHost.device())
    }

    /** Новый скриншот: в историю буфера и, если он свежий, — предложение вставить над клавиатурой. */
    private fun onScreenshot(uri: Uri, mime: String, at: Long) {
        val s = settings
        if (!s.clipboardHistory || !s.clipScreenshots || s.incognito) return
        serviceScope.launch {
            val entry = ClipImages.save(this@ComposeKeyboardService, uri, mime, at) ?: return@launch
            if (kb.clipboard.contains(entry) || kb.pinnedClips.contains(entry)) return@launch
            addClip(entry, at)
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    /** Границы плавающей клавиатуры в окне; null — клавиатура обычная, внизу экрана. */
    private var floatRect: android.graphics.Rect? = null

    /**
     * Плавающая клавиатура: приложение не сжимается и не сдвигается (клавиатура для него «нулевой высоты»),
     * а касания ловятся только на самой карточке — мимо неё они уходят приложению.
     */
    override fun onComputeInsets(outInsets: InputMethodService.Insets) {
        super.onComputeInsets(outInsets)
        val h = window?.window?.decorView?.height ?: return
        if (h <= 0) return
        // beta 24: a screen in the game Activity leaves the keyboard window as it is
        val mode = ScriptHost.screenMode?.takeUnless { ScriptHost.screenInActivity || ScriptHost.screenOverlay }
        // экран мода на весь экран: приложение не сжимается, касания ловит всё окно
        if (mode == "fullscreen") {
            outInsets.contentTopInsets = h
            outInsets.visibleTopInsets = h
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_FRAME
            return
        }
        val card = if (mode == "floating") screenCardRect else null
        val r = floatRect
        if (r != null) {
            outInsets.contentTopInsets = h
            outInsets.visibleTopInsets = h
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
            outInsets.touchableRegion.set(r)
            card?.let { outInsets.touchableRegion.union(it) }
            return
        }
        if (mode == "floating") {
            // обычная клавиатура внизу и плавающая панель мода над приложением: приложение сжимается только до клавиатуры
            val k = screenKbRect
            val top = k?.top ?: h
            outInsets.contentTopInsets = top
            outInsets.visibleTopInsets = top
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
            val region = outInsets.touchableRegion
            if (k != null) region.set(k) else region.setEmpty()
            card?.let { region.union(it) }
        }
    }

    /** Границы клавиатуры и плавающей панели мода в окне (только пока открыта плавающая панель). */
    private var screenKbRect: android.graphics.Rect? = null
    private var screenCardRect: android.graphics.Rect? = null

    /** Поверхность против мигания размытия (см. BlurGuard); есть только на Android 16+. */
    private var blurGuard: View? = null

    override fun onCreateInputView(): View {
        Diag.inputViewRequested()
        // Android пересоздаёт окно клавиатуры (поворот, смена темы): старая разметка живёт до уничтожения сервиса,
        // и её клавиши путаются с новыми — освобождаем её явно
        composeView?.disposeComposition()
        window?.window?.decorView?.let { d ->
            d.setViewTreeLifecycleOwner(this)
            d.setViewTreeViewModelStoreOwner(this)
            d.setViewTreeSavedStateRegistryOwner(this)
        }
        KeyTree.refresh(this)
        val view = ComposeView(this).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setViewTreeLifecycleOwner(this@ComposeKeyboardService)
            setViewTreeViewModelStoreOwner(this@ComposeKeyboardService)
            setViewTreeSavedStateRegistryOwner(this@ComposeKeyboardService)
            // при арабском/иврите в системе окно получало направление справа налево, и Compose зеркалил ряды
            // (p o i … q). Раскладки сами задают порядок клавиш, текст в подсказках всё равно идёт по bidi
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setContent {
              CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                // beta 45: no key tree for accessibility while nothing enabled can read it (see KeyTree)
                androidx.compose.foundation.layout.Box(
                    modifier = if (KeyTree.hidden) androidx.compose.ui.Modifier.clearAndSetSemantics {} else androidx.compose.ui.Modifier,
                    propagateMinConstraints = true
                ) {
                    KeyboardRoot(kb, safeActions, voice, onBackground = { bg, transparent ->
                        navColor = if (transparent) AndroidColor.TRANSPARENT else bg.toArgb()
                        navLight = bg.luminance() > 0.5f
                        applyWindowColors()
                    }, onWindowBlur = { radius, tint, corner ->
                        blurRadius = radius
                        blurTint = tint.toArgb()
                        blurCornerDp = corner
                        applyWindowColors()
                    }, onFloatBounds = { r ->
                        if (r != floatRect) {
                            floatRect = r
                            // окно пересчитает, где ловить касания, при следующем проходе отрисовки
                            inputView?.invalidate()
                        }
                    }, onScreenRects = { k, c ->
                        if (k != screenKbRect || c != screenCardRect) {
                            screenKbRect = k
                            screenCardRect = c
                            inputView?.invalidate()
                        }
                    })
                }
              }
            }
        }
        composeView = view
        // под клавиатурой — невидимая поверхность в 1 px (см. BlurGuard), сама клавиатура поверх.
        // Только на Android 16+ и только пока включено размытие: лишняя поверхность в окне клавиатуры
        // не нужна там, где нет мигания, которое она лечит
        blurGuard = null
        val root = android.widget.FrameLayout(this).apply {
            if (Build.VERSION.SDK_INT >= 36) {
                val g = BlurGuard(this@ComposeKeyboardService).apply { visibility = View.GONE }
                blurGuard = g
                addView(g, android.widget.FrameLayout.LayoutParams(1, 1, android.view.Gravity.BOTTOM or android.view.Gravity.START))
            }
            addView(view, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        inputView = root
        applyWindowColors()
        serviceScope.launch(Dispatchers.Main) {
            snapshotFlow { ScriptHost.screenMode == "fullscreen" && !ScriptHost.screenInActivity }.collect { applyFullscreenWindow(it) }
        }
        return root
    }

    private fun moveLifecycle(target: Lifecycle.State) {
        if (lifecycleRegistry.currentState == Lifecycle.State.DESTROYED) return
        lifecycleRegistry.currentState = target
    }

    // 12.1.0 alpha 16: when Android calls these first, in the start wait probe's report (they do nothing else)
    override fun onEvaluateInputViewShown(): Boolean {
        StartProbe.mark("onEvaluateInputViewShown")
        return super.onEvaluateInputViewShown()
    }

    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        StartProbe.mark("onShowInputRequested")
        WindowTrace.add("show input requested")
        return super.onShowInputRequested(flags, configChange)
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        StartProbe.mark("onStartInput")
        super.onStartInput(attribute, restarting)
        // приложение снова в фокусе после окна распознавания — вставить сказанное (чуть позже: поле должно ожить)
        if (VoiceBridge.hasPending) serviceScope.launch {
            delay(150)
            commitPendingVoice()
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        ThemeEditor.liveInput = info?.packageName == packageName && info?.privateImeOptions?.contains(ThemeEditor.IME_TAG) == true
        super.onStartInputView(info, restarting)
        KeyTree.refresh(this)
        // beta 69: a text style is for the field it was turned on in
        if (!restarting) kb.textStyle = null
        WindowTrace.add("input view start, restarting=$restarting")
        moveLifecycle(Lifecycle.State.RESUMED)
        // разрешение могли выдать, пока клавиатура была скрыта (например, из настроек) — обновляем панель
        voice.refreshPermission()
        // окно только появляется: панели и строка подсказок встают на место сразу, без анимаций
        if (!isInputViewShown) kb.instantUi = true
        WordPredictorEngine.loadPersonalDictionary(this)
        if (PrivateData.wipeClipboard) {
            PrivateData.wipeClipboard = false
            kb.clipboard.clear()
            kb.pinnedClips.clear()
            kb.clipOffer = null
            ClipOffers.clear()
            ClipStore.clear(this)
        }
        // simple mode first: it stops or restarts the plugin scripts before they are told about this field
        runCatching { SimpleMode.update(this, info?.packageName.orEmpty(), resources.configuration.orientation) }
        // the look for this app and this time of day: worn only while typing, nothing is saved
        runCatching { AutoLook.update(this, KeyboardPrefs.current(this), info?.packageName.orEmpty()) }
        resetForInput(info, restarting)
        if (BetaPrefs.autoScript) autoSwitchScript()
        reofferParked()
        applyWindowColors()
        // подтип ввода (язык проверки правописания в приложении) — под текущий язык клавиатуры
        val enabled = Languages.enabled(settings)
        // после показа окна: переключение подтипа в самом начале ввода сбивало бы приложение
        // 12.1.0 alpha 22: both calls talk to Android (binder) and blocked the main thread for 150 to 250 ms in alpha 21 reports, so with
        // the switch on they run in the background (the API 28+ path only: before it the call needs the window token). Switch: BetaPrefs.subtypeOffThread
        val subtypeLang = kb.language
        val subtypeVerify = !restarting
        val subtypeOffMain = BetaPrefs.subtypeOffThread && Build.VERSION.SDK_INT >= 28
        serviceScope.launch(if (subtypeOffMain) Dispatchers.Default else Dispatchers.Main) {
            Subtypes.register(this@ComposeKeyboardService, enabled)
            Subtypes.switchTo(this@ComposeKeyboardService, if (subtypeOffMain) subtypeLang else kb.language, verify = subtypeVerify)
        }
        ClipStore.scanScreenshots(this, settings, ::onScreenshot)
    }

    // ------------------------------------------------------------------ автозаполнение (Android 11+)

    /** Просим у службы автозаполнения (Google Пароли и др.) подсказки для поля — как Gboard. */
    @RequiresApi(Build.VERSION_CODES.R)
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? = runCatching {
        val d = resources.displayMetrics.density
        val p = KeyboardGeometry.palette
        val chipColor = (p?.func ?: androidx.compose.ui.graphics.Color(0xFF3A3F4B)).toArgb()
        val textColor = (p?.onFunc ?: androidx.compose.ui.graphics.Color.White).toArgb()
        val chip = androidx.autofill.inline.common.ViewStyle.Builder()
            .setBackground(android.graphics.drawable.Icon.createWithResource(this, R.drawable.inline_chip).setTint(chipColor))
            .setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            .build()
        val style = androidx.autofill.inline.v1.InlineSuggestionUi.newStyleBuilder()
            .setSingleIconChipStyle(chip)
            .setChipStyle(chip)
            .setTitleStyle(androidx.autofill.inline.common.TextViewStyle.Builder().setTextColor(textColor).setTextSize(14f).build())
            .setSubtitleStyle(
                androidx.autofill.inline.common.TextViewStyle.Builder()
                    .setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(textColor, 170)).setTextSize(12f).build()
            )
            .setStartIconStyle(androidx.autofill.inline.common.ImageViewStyle.Builder().setLayoutMargin(0, 0, (6 * d).toInt(), 0).build())
            .build()
        val styles = androidx.autofill.inline.UiVersions.newStylesBuilder().addStyle(style).build()
        val spec = android.widget.inline.InlinePresentationSpec.Builder(
            // не шире места между кнопками меню и микрофона: широкая подсказка там бы не поместилась
            android.util.Size((64 * d).toInt(), (34 * d).toInt()),
            android.util.Size((200 * d).toInt(), (38 * d).toInt())
        ).setStyle(styles).build()
        InlineSuggestionsRequest.Builder(listOf(spec)).setMaxSuggestionCount(6).build()
    }.getOrNull()

    /** Подсказки пришли: раздуваем их в View и показываем в строке подсказок. */
    @RequiresApi(Build.VERSION_CODES.R)
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        val list = response.inlineSuggestions
        if (list.isEmpty()) {
            kb.inlineSuggestions = emptyList()
            return true
        }
        val views = arrayOfNulls<View>(list.size)
        var left = list.size
        val size = android.util.Size(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        list.forEachIndexed { i, s ->
            runCatching {
                s.inflate(this, size, mainExecutor) { v ->
                    views[i] = v
                    if (--left == 0) kb.inlineSuggestions = views.filterNotNull()
                }
            }.onFailure { if (--left == 0) kb.inlineSuggestions = views.filterNotNull() }
        }
        return true
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        ThemeEditor.liveInput = false
        KeyEdit.off()
        super.onFinishInputView(finishingInput)
        WindowTrace.add("input view finish, finishingInput=$finishingInput")
        TypingHistory.flush(this)
        invalidatePredictions()
        inputGeneration++
        kb.inlineSuggestions = emptyList()
        composing = ""
        composingStart = -1
        rawComposing = ""
        undo = null
        autoSpace = false
        // «Отменить» правку ИИ относится только к этому полю и этому показу клавиатуры
        clearAiUndo()
        if (kb.panel == ActivePanel.VOICE) voice.stop()
        voiceBarClose()
        WordPredictorEngine.flush()
        ScriptHost.emit("finish")
    }

    /** beta 48: when the window was last hidden; a hide followed by a show within [QUICK_RESHOW_MS] is the same show, not a new one. */
    private var windowHiddenAt = 0L

    /**
     * beta 49: true at the start and from every hide until the next show. A show while it is false is Android saying "show" again for a
     * window that is already on screen (a tap on a text field does that): the keyboard stays as it is.
     */
    private var windowGone = true

    override fun onWindowShown() {
        super.onWindowShown()
        GameHost.keyboardWindowShown = true
        // tapping a text field can make Android hide and show the window again at once; the opening animation must not play again then
        val now = SystemClock.uptimeMillis()
        val quickReshow = windowHiddenAt != 0L && now - windowHiddenAt < QUICK_RESHOW_MS
        val newShow = windowGone && !quickReshow
        WindowTrace.add(
            when {
                newShow -> "window shown: the opening animation plays"
                !windowGone -> "window shown again while on screen: no animation"
                else -> "window shown ${now - windowHiddenAt} ms after it was hidden: no animation"
            }
        )
        windowGone = false
        if (newShow) kb.showTick++
        Diag.firstShown()
        Diag.windowShown(this)
        IdleAudit.shown(true)
        BackgroundBatch.keyboardShown(true)
        // on screen for four seconds without a crash: the start was good (safe mode forgets its failed starts)
        inputView?.postDelayed({ SafeMode.markStable(this); AutoBackup.runIfDue(this) }, 4000L)
        serviceScope.launch(Dispatchers.IO) { UpdateHealth.runIfNeeded(this@ComposeKeyboardService) }
        moveLifecycle(Lifecycle.State.RESUMED)
        voice.refreshPermission()
        syncClipboard()
        ClipOffers.prune(System.currentTimeMillis(), kb.clipboard)
        kb.clipOffer?.let {
            val stale = if (kb.clipOfferSecret) System.currentTimeMillis() - clipOfferAt > CLIP_OFFER_MS else it !in ClipOffers.list
            if (stale) showNextOffer()
        }
        expireClips()
        applyWindowColors()
        // система иногда молча сбрасывает размытие окна (после чужого окна поверх, мастера настройки, смены темы):
        // фон-дымка остаётся, а размытия нет — клавиатура выглядела просто полупрозрачной. Радиус ставим заново при
        // каждом показе: это дёшево и не мигает, фон окна не трогаем
        if (Build.VERSION.SDK_INT >= 31 && blurRadius > 0 && blurDrawable != null) {
            runCatching { window?.window?.setBackgroundBlurRadius(blurRadius) }
        }
        // высоту окна сравниваем с клавиатурой один раз, когда окно уже показалось: раньше это делалось при каждой
        // перекладке, и посреди анимации ответ на миг менялся — размытие выключалось и включалось, вся клавиатура
        // перерисовывалась и «прыгала»
        inputView?.postDelayed({ fitBlurToKeyboard() }, 450L)
        // проверка раз в полторы секунды, пока клавиатура на экране: размытие и подложка не должны пропадать
        // «в случайный момент», а высота окна могла измениться уже после первой проверки
        inputView?.let { it.removeCallbacks(blurWatch); blurWatchDelay = 1500L; it.postDelayed(blurWatch, 1500L) }
        ScriptHost.setVisible(true)
        ScriptHost.emit("show")
        if (kb.instantUi) serviceScope.launch {
            delay(400L)
            kb.instantUi = false
        }
    }

    /** Записи старше срока из настройки «Хранить» уходят из истории (закреплённые остаются). */
    private fun expireClips() {
        cleanLongTexts()
        val now = System.currentTimeMillis()
        val codes = if (!BetaPrefs.codeExpiry) emptyList() else kb.clipboard.filter {
            it !in kb.pinnedClips && !ClipImages.isImage(it) && !LongTexts.isLong(it) &&
                OneTimeCode.expired(it, ClipStore.timeOf(it) ?: now, now, BetaPrefs.codeExpirySec)
        }
        val old = (ClipStore.expired(kb.clipboard, settings).filter { it !in kb.pinnedClips } + codes).distinct()
        if (old.isEmpty()) return
        kb.clipboard.removeAll(old.toSet())
        old.forEach {
            ClipStore.forget(it)
            dropOffer(it)
            if (it != kb.clipOffer) {
                ClipImages.delete(it)
                LongTexts.deleteLater(this, it)
            }
        }
        ClipStore.save(this, kb.clipboard)
    }

    override fun onWindowHidden() {
        ThemeEditor.liveInput = false
        super.onWindowHidden()
        windowHiddenAt = SystemClock.uptimeMillis()
        windowGone = true
        WindowTrace.add("window hidden")
        GameHost.keyboardWindowShown = false
        // beta 24: Android hides the keyboard window when the game Activity starts. The game goes on: its screen stays open, the plugins keep
        // their timers, sensors and frames, and the timings follow the game window. GameHost.ended() does the rest when the game ends.
        val gameUp = ScriptHost.screenInActivity
        if (!gameUp) Diag.windowHidden()
        IdleAudit.shown(false)
        KeyAccuracyStore.save(this)
        SafeMode.endedOnPurpose(this)
        BackgroundBatch.keyboardShown(false)
        inputView?.removeCallbacks(blurWatch)
        voice.stop()
        voiceBarClose()
        kb.panel = ActivePanel.KEYBOARD
        kb.toolbarOpen = false
        WordPredictorEngine.flush()
        moveLifecycle(Lifecycle.State.CREATED)
        if (gameUp) return
        // экран мода не остаётся без клавиатуры: окно скрыто — экран закрыт
        if (!ScriptHost.screenOverlay) ScriptHost.closeScreen("hidden")
        ScriptHost.emit("hide")
        ScriptHost.setVisible(false)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        RunMarker.trim(this, level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && !isInputViewShown) WordPredictorEngine.trimMemory(enabledDictCodes())
    }

    override fun onConfigureWindow(win: Window, isFullscreen: Boolean, isCandidatesOnly: Boolean) {
        super.onConfigureWindow(win, isFullscreen, isCandidatesOnly)
        applyWindowColors()
    }

    override fun onDestroy() {
        ScriptHost.closeScreen("hidden")
        PillOverlay.hide()
        SafeMode.endedOnPurpose(this)
        RunMarker.closed(this, sync = true)
        BackgroundBatch.flush()
        SlowFrameLog.flush(this)
        if (ScriptHost.bridge === this) ScriptHost.bridge = null
        WordPredictorEngine.onDictionaryLoaded = null
        SystemSpell.onResult = null
        SystemSpell.close()
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        ClipStore.stop(this)
        runCatching { unregisterReceiver(powerReceiver) }
        predictionJob?.cancel()
        voice.release()
        WordPredictorEngine.flush()
        serviceScope.cancel()
        super.onDestroy()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
    }

    private var appliedFullscreen = false

    /** Mod full screen: the keyboard window may extend under the status bar and cutout (edge to edge). */
    private fun applyFullscreenWindow(full: Boolean) {
        if (full == appliedFullscreen) return
        val w = window?.window ?: return
        appliedFullscreen = full
        runCatching {
            val lp = w.attributes
            if (full) {
                w.addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
                lp.height = android.view.ViewGroup.LayoutParams.MATCH_PARENT
                lp.gravity = android.view.Gravity.BOTTOM
            } else {
                w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
            }
            w.attributes = lp
        }
    }

    private fun applyWindowColors() {
        val w = window?.window ?: return
        runCatching {
            val blur = Build.VERSION.SDK_INT >= 31 && blurRadius > 0
            blurGuard?.let { g -> (if (blur) View.VISIBLE else View.GONE).let { v -> if (g.visibility != v) g.visibility = v } }
            val bg = if (blur) Triple(blurRadius, blurTint, blurCornerDp) else 0
            if (w !== appliedWindow) {
                // один раз на окно: повторный вызов заново раздаёт отступы окна, и клавиатура на кадр сдвигалась
                WindowCompat.setDecorFitsSystemWindows(w, false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) w.isNavigationBarContrastEnforced = false
                // в альбомной ориентации окно заходит и под вырез камеры — по бокам не видно приложения под клавиатурой
                if (Build.VERSION.SDK_INT >= 30) w.attributes = w.attributes.apply {
                    layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else if (Build.VERSION.SDK_INT >= 28) w.attributes = w.attributes.apply {
                    layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            if (bg != appliedBg || w !== appliedWindow) {
                appliedWindow = w
                appliedBg = bg
                if (blur) {
                    // размытие повторяет форму фона окна: скруглённый сверху прямоугольник с дымкой
                    val r = blurCornerDp * resources.displayMetrics.density
                    val shape = android.graphics.drawable.GradientDrawable().apply {
                        setColor(blurTint)
                        // одинаковый радиус у всех углов: только тогда контур фона — скруглённый прямоугольник,
                        // и система скругляет по нему размытие (иначе оно торчит за углами клавиатуры)
                        cornerRadius = r
                    }
                    blurDrawable = shape
                    w.setBackgroundDrawable(shape)
                    w.setBackgroundBlurRadius(blurRadius)
                } else {
                    blurDrawable = null
                    w.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
                    if (Build.VERSION.SDK_INT >= 31) w.setBackgroundBlurRadius(0)
                }
            }
            // частоту экрана клавиатура не трогает: ограничение до 60 Гц переводило в 60 Гц весь экран
            // (на телефонах 90/120 Гц всё начинало «лагать»), а переключение частоты давало мелькание
            if (appliedEco != false) {
                appliedEco = false
                if (w.attributes.preferredRefreshRate != 0f) w.attributes = w.attributes.apply { preferredRefreshRate = 0f }
            }
            navColor?.let {
                @Suppress("DEPRECATION")
                if (w.navigationBarColor != it) w.navigationBarColor = it
            }
            val insets = WindowInsetsControllerCompat(w, w.decorView)
            if (insets.isAppearanceLightNavigationBars != navLight) insets.isAppearanceLightNavigationBars = navLight
        }
    }

    /**
     * Размытие делает система по границам окна. На части прошивок окно клавиатуры выше самой клавиатуры —
     * тогда размытие легло бы на весь экран; в этом случае отключаем его и рисуем обычный фон темы.
     */
    private fun restoreBlurIfLost() {
        if (Build.VERSION.SDK_INT < 31 || blurRadius <= 0) return
        val w = window?.window ?: return
        // фон окна подменили (смена окна, конфигурации, прошивка) — размытие осталось бы без подложки и дымки:
        // клавиатура выглядела бы просто прозрачной. Ставим всё заново. Сам объект система может оборачивать,
        // поэтому сравниваем не его, а наличие: фона нет или он стал пустым цветом
        val bg = w.decorView.background
        if (blurDrawable != null && (bg == null || bg is ColorDrawable)) {
            appliedBg = null
            // что-то изменилось — проверяем чаще, пока фон снова не устоится
            blurWatchDelay = 1500L
            applyWindowColors()
        }
    }

    private fun fitBlurToKeyboard() {
        if (Build.VERSION.SDK_INT < 31) return
        val decor = window?.window?.decorView ?: return
        val v = inputView ?: return
        if (!v.isAttachedToWindow || v.height == 0 || decor.height == 0 || !isInputViewShown) return
        val d = resources.displayMetrics.density
        // снизу окно может быть выше клавиатуры на полосу навигации, которую с Android 13 рисует сама система
        // в окне клавиатуры: размытие под ней только продолжает фон вниз. Раньше из-за этого размытие
        // выключалось у многих (жестовая навигация, Android 13+). Выключаем, только если окно намного выше.
        val overflow = decor.height - v.height > (96 * d).toInt() || decor.width - v.width > (4 * d).toInt()
        // выключаем размытие только если окно высокое несколько проверок подряд: на миг оно бывает выше при анимации
        overflowStreak = if (overflow) overflowStreak + 1 else 0
        val off = overflowStreak >= 3
        if (off != WindowBlur.overflow) {
            WindowBlur.overflow = off
            // окно изменилось — ближайшие проверки делаем чаще
            blurWatchDelay = 1500L
        }
    }

    // ------------------------------------------------------------------ поле ввода

    private fun computeFlags(info: EditorInfo?): FieldFlags {
        if (info == null) return FieldFlags()
        val type = info.inputType
        val cls = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        val text = cls == InputType.TYPE_CLASS_TEXT
        val password = (text && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
            (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        val addressLike = text && (variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_URI)
        val noSuggest = (type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        val capFlags = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_CAP_WORDS or
            InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        val suggestions = text && !password && !addressLike
        return FieldFlags(
            isPassword = password,
            suggestions = suggestions,
            // многие приложения ставят «без подсказок» в обычные поля сообщений — из-за этого исправления
            // работали лишь в части приложений; по настройке исправляем везде, кроме паролей, почты и адресов
            autoCorrect = suggestions && (!noSuggest || settings.correctEverywhere),
            autoCap = text && !password && !addressLike && (type and capFlags) != 0,
            noLearning = (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        )
    }

    /** Ничего не запоминать: инкогнито в самой клавиатуре или в поле приложения (вкладка инкогнито). */
    private val privateNow: Boolean get() = settings.incognito || flags.noLearning

    /** Поле ввода, чтобы отличить перезапуск окна в том же поле от перехода в новое. */
    private fun fieldKey(info: EditorInfo?): String =
        (info?.packageName ?: "") + "/" + (info?.fieldId ?: -1)

    private fun resetForInput(info: EditorInfo?, restarting: Boolean) {
        invalidatePredictions()
        pendingTouch = null
        wordTouches.clear()
        touchesFor = ""
        inputGeneration++
        flags = computeFlags(info)
        kb.fieldIncognito = flags.noLearning
        // в поле пароля и в инкогнито моды не видят ни набираемого текста, ни буфера
        ScriptHost.privateMode = flags.isPassword || settings.incognito || flags.noLearning
        kb.glideAllowed = flags.suggestions
        glideWord = false
        tokenHasSymbol = true
        composing = ""
        composingStart = -1
        rawComposing = ""
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        lastTypedChar = null
        // язык могли выключить в настройках
        val enabled = Languages.enabled(settings)
        if (enabled.none { it == kb.language }) kb.language = enabled.first()
        expSelStart = info?.initialSelStart ?: -1
        expSelEnd = info?.initialSelEnd ?: -1
        val imeOptions = info?.imeOptions ?: 0
        kb.enterAction = if ((imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) ENTER_NEWLINE
        else imeOptions and EditorInfo.IME_MASK_ACTION
        if (!restarting) {
            kb.panel = ActivePanel.KEYBOARD
            kb.toolbarOpen = false
            kb.toolsDismissed = false
            kb.translatorInput = ""
            kb.translatorCursor = 0
        }
        val cls = (info?.inputType ?: 0) and InputType.TYPE_MASK_CLASS
        val numeric = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE ||
            cls == InputType.TYPE_CLASS_DATETIME
        // смена языка переподключает подтип ввода, и окно может перезапуститься в том же поле: страница
        // символов остаётся («?123» не превращается в буквы); при restarting — тот же сеанс ввода
        val keepPage = keepSymbolsPageFor?.let { it == KEEP_PAGE_ANY_FIELD || it == fieldKey(info) } == true
        keepSymbolsPageFor = null
        kb.symbolsPage = when {
            numeric -> 1
            restarting || keepPage -> kb.symbolsPage
            else -> 0
        }
        kb.numberPad = settings.numberPad && (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE)
        kb.phoneField = cls == InputType.TYPE_CLASS_PHONE
        tapWord = null
        kb.selectMode = false
        // 12.1.0 alpha 9: reading the text before the cursor is a blocking call to the typing app (373 ms in one report) and the
        // keyboard could not appear until it came back. Now: a first guess from the field's own start position, the real text
        // is read a moment later (checkSentenceStartSoon). Switch: BetaPrefs.askLater
        val askLater = BetaPrefs.askLater
        kb.shift = if (autoCapAllowed() && (if (askLater) (info?.initialSelStart ?: -1) == 0 else startsSentence(info))) ShiftState.SINGLE else ShiftState.OFF
        autoShift = kb.shift == ShiftState.SINGLE
        if (askLater && autoCapAllowed()) checkSentenceStartSoon()
        noCorrectWord = false
        schedulePredictions()
        if (ScriptHost.has("start")) ScriptHost.emit("start", scriptField())
        ScriptHost.appChanged(info?.packageName.orEmpty())
    }

    /**
     * Курсор стоит в начале предложения. Смотрим на сам текст: многие приложения отдают initialCapsMode
     * и initialSelStart как попало, и после скрытия клавиатуры посреди фразы она открывалась с заглавной.
     */
    private fun startsSentence(info: EditorInfo?): Boolean {
        val before = runCatching { currentInputConnection?.timedBefore(64, "startsSentence") }.getOrNull()
            ?: return (info?.initialCapsMode ?: 0) != 0 || (info?.initialSelStart ?: -1) == 0
        return capsAfter(before)
    }

    /** The real check of [startsSentence], a moment after the field opened. Skipped if anything happened meanwhile. */
    private fun checkSentenceStartSoon() {
        val generation = inputGeneration
        val shiftThen = kb.shift
        selectionHandler.postDelayed({
            if (generation != inputGeneration || composing.isNotEmpty() || lastTypedChar != null) return@postDelayed
            if (!autoCapAllowed() || kb.shift != shiftThen || kb.shift == ShiftState.CAPS_LOCK) return@postDelayed
            val ic = currentInputConnection ?: return@postDelayed
            if (BetaPrefs.askOffThread) {
                // 12.1.0 alpha 10: the question to the typing app is a blocking call (174 ms in one report). It is asked on a helper
                // thread; the answer is applied on the main thread only if nothing happened meanwhile (alpha 12: through askAsync).
                askAsync(KIND_SENTENCE, 64, 0) { before, _ ->
                    if (before == null || composing.isNotEmpty() || lastTypedChar != null) return@askAsync
                    if (!autoCapAllowed() || kb.shift != shiftThen || kb.shift == ShiftState.CAPS_LOCK) return@askAsync
                    val cap = capsAfter(before)
                    if (cap != (kb.shift == ShiftState.SINGLE)) {
                        kb.shift = if (cap) ShiftState.SINGLE else ShiftState.OFF
                        autoShift = cap
                    }
                }
                return@postDelayed
            }
            val before = runCatching { ic.timedBefore(64, "checkSentenceStartSoon") }.getOrNull() ?: return@postDelayed
            val cap = capsAfter(before)
            if (cap != (kb.shift == ShiftState.SINGLE)) {
                kb.shift = if (cap) ShiftState.SINGLE else ShiftState.OFF
                autoShift = cap
            }
        }, 80L)
    }

    /** One helper thread for questions to the typing app that must not block the keyboard (see [checkSentenceStartSoon]). */
    private val textReader: java.util.concurrent.ExecutorService by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "kb-text-reader").apply { isDaemon = true } }
    }

    /** 12.1.0 alpha 23: the same helper thread as a coroutine dispatcher, for the questions asked inside a coroutine. */
    private val textReaderDispatcher by lazy { textReader.asCoroutineDispatcher() }

    /**
     * 12.1.0 alpha 23: asks the typing app for the text before the cursor on the helper thread and waits for the answer for at most
     * [maxMs] (the keyboard must decide at once what a space does). No answer in time gives null, which the caller treats as "nothing
     * found", so a slow app can cost one missed shortcut but never a frozen keyboard (243 ms and 209 ms stalls in the alpha 22 report).
     * Switch: BetaPrefs.fieldWaitsOffMain (off = the old question on the main thread).
     */
    private fun readBeforeBounded(ic: InputConnection, n: Int, site: String, maxMs: Long): String? {
        if (!(BetaPrefs.askOffThread && BetaPrefs.fieldWaitsOffMain)) return runCatching { ic.timedBefore(n, site)?.toString() }.getOrNull()
        val t0 = System.nanoTime()
        val who = currentInputEditorInfo?.packageName ?: "?"
        val task = textReader.submit(java.util.concurrent.Callable<String?> {
            val s0 = System.nanoTime()
            try { runCatching { ic.getTextBeforeCursor(n, 0)?.toString() }.getOrNull() } finally { TextReads.helper((System.nanoTime() - s0) / 1_000_000L, "$site in $who") }
        })
        return try {
            task.get(maxMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (_: java.util.concurrent.TimeoutException) {
            task.cancel(false)
            null
        } catch (_: Exception) {
            null
        } finally {
            TextReads.main(site, (System.nanoTime() - t0) / 1_000_000L)
        }
    }

    /**
     * 12.1.0 alpha 12: asks the typing app for the text around the cursor on the helper thread and hands the answer to [apply] on the
     * main thread. The question blocks until the app answers (199 ms and 282 ms in alpha 10 reports), so the main thread never asks it
     * while typing. [kind] numbers a kind of question: when a newer question of the same kind is asked before the helper starts on an
     * older one, the older one is dropped, and an answer that arrives after a newer question or a new field is dropped too, so a slow
     * app never builds a queue. Returns false when there is no connection to ask. Switch: BetaPrefs.askOffThread (the callers keep
     * their old on-main-thread path for it).
     */
    private val readSeq = java.util.concurrent.atomic.AtomicIntegerArray(READ_KINDS)

    private fun askAsync(kind: Int, before: Int, after: Int, apply: (String?, String?) -> Unit): Boolean {
        val ic = currentInputConnection ?: return false
        val mine = readSeq.incrementAndGet(kind)
        val generation = inputGeneration
        val who = currentInputEditorInfo?.packageName ?: "?"
        textReader.execute {
            if (readSeq.get(kind) != mine) return@execute
            val t0 = System.nanoTime()
            val b = if (before > 0) runCatching { ic.getTextBeforeCursor(before, 0)?.toString() }.getOrNull() else null
            val a = if (after > 0) runCatching { ic.getTextAfterCursor(after, 0)?.toString() }.getOrNull() else null
            TextReads.helper((System.nanoTime() - t0) / 1_000_000L, "ask $kind in $who")
            selectionHandler.post {
                if (generation != inputGeneration || readSeq.get(kind) != mine) return@post
                apply(b, a)
            }
        }
        return true
    }

    private var inspectPos = -1
    private var inspectGeneration = 0
    private val inspectLater = Runnable {
        val pos = inspectPos
        inspectPos = -1
        // typing, another move or another field in the meantime: that path did its own inspection
        if (pos < 0 || inspectGeneration != inputGeneration || composing.isNotEmpty() || expSelStart != pos || expSelEnd != pos) return@Runnable
        inspectCursorThenPredict(pos)
    }

    /** [inspectCursor] and then the predictions: right away, or (alpha 9) once, 60 ms after the last cursor move of a burst. */
    private fun inspectCursorAndPredict(pos: Int) {
        if (!BetaPrefs.askLater) {
            inspectCursorThenPredict(pos)
            return
        }
        inspectPos = pos
        inspectGeneration = inputGeneration
        selectionHandler.removeCallbacks(inspectLater)
        selectionHandler.postDelayed(inspectLater, 60L)
    }

    private fun capsAfter(before: CharSequence): Boolean {
        val trimmed = before.trimEnd()
        if (trimmed.isEmpty()) return true
        if (before.lastOrNull() == '\n') return true
        // заглавная — только после знака конца предложения и пробела
        return trimmed.length < before.length && trimmed.last() in ".!?…"
    }

    /** У письменностей без заглавных Shift включает второй ряд букв — его нельзя включать автоматически. */
    private fun autoCapAllowed() = flags.autoCap && settings.autoCapitalize && kb.language.hasCase

    private fun requestAutoCap() {
        if (autoCapAllowed() && kb.shift == ShiftState.OFF) {
            kb.shift = ShiftState.SINGLE
            autoShift = true
        }
    }

    /** Поле в нашем же приложении: обработка сдвигов курсора отложена до конца текущей правки. */
    private val selectionHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var deferredSelection = false
    private var inputGeneration = 0

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        // поле в этом же приложении (проверка клавиатуры в настройках): система зовёт onUpdateSelection прямо изнутри
        // setComposingText — раньше, чем клавиатура запомнила, что набрала. Сдвиг курсора выглядел чужим, слово
        // «отпускалось», и следующая буква вставляла его заново: «ПрПривПривет». Разбираем такие сдвиги после правки
        if (!deferredSelection && currentInputEditorInfo?.packageName == packageName) {
            val generation = inputGeneration
            selectionHandler.post {
                if (generation != inputGeneration) return@post
                deferredSelection = true
                try {
                    onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
                } finally {
                    deferredSelection = false
                }
            }
            return
        }
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (ScriptHost.has("selection")) ScriptHost.emit("selection", mapOf("start" to newSelStart, "end" to newSelEnd))
        // в поле появился текст — панель функций уступает подсказкам сразу, без ожидания предсказаний
        if (kb.fieldEmpty && (newSelStart > 0 || newSelEnd > 0 || candidatesEnd > 0)) kb.fieldEmpty = false
        if (expSelStart < 0 || expSelEnd < 0) {
            if (composing.isNotEmpty()) {
                composingStart = if (candidatesStart >= 0) candidatesStart else newSelStart
                expect(composingStart + composing.length)
            } else {
                expSelStart = newSelStart
                expSelEnd = newSelEnd
                if (newSelStart == newSelEnd && newSelStart >= 0) inspectCursorAndPredict(newSelStart)
            }
            return
        }
        if (isBelatedUpdate(oldSelStart, newSelStart, oldSelEnd, newSelEnd)) return
        // приложение сдвинуло текст по-своему (что-то вставило перед словом, пересчитало позиции), но набираемое
        // слово цело и курсор сразу за ним — это всё ещё наш набор. Раньше слово тут обрывалось: подсказки и
        // исправления в таких приложениях почти не работали
        if (composing.isNotEmpty() && candidatesStart >= 0 && candidatesEnd - candidatesStart == composing.length &&
            newSelStart == newSelEnd && newSelStart == candidatesEnd
        ) {
            composingStart = candidatesStart
            expect(candidatesEnd)
            return
        }
        // курсор переместил пользователь или само приложение
        deletedText = null
        tokenHasSymbol = true
        expSelStart = newSelStart
        expSelEnd = newSelEnd
        if (composing.isNotEmpty()) {
            currentInputConnection?.finishComposingText()
            composing = ""
            composingStart = -1
        }
        lastCommittedWord = ""
        lastTypedChar = null
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        glideWord = false
        tapWord = null
        if (newSelStart == newSelEnd && newSelStart >= 0) inspectCursorAndPredict(newSelStart) else schedulePredictions()
    }

    /** Курсор переставили: Shift по месту в предложении и слово под курсором для исправления. */
    /**
     * 12.1.0 alpha 12: [inspectCursor] and then the predictions. With the helper thread on, both texts around the cursor are read
     * there in one go and the rest runs on the main thread when they are in, if the cursor and the field are still as they were.
     */
    private fun inspectCursorThenPredict(pos: Int) {
        if (BetaPrefs.askOffThread) {
            val needAfter = flags.suggestions && !flags.isPassword && kb.language.composer == Composer.NONE
            val asked = askAsync(KIND_CURSOR, 48, if (needAfter) 48 else 0) { before, after ->
                // typing or another move in the meantime: that path did its own inspection and its own predictions
                if (composing.isNotEmpty() || expSelStart != pos || expSelEnd != pos) return@askAsync
                if (before != null) applyInspection(pos, before, after)
                schedulePredictions()
            }
            if (!asked) schedulePredictions()
            return
        }
        inspectCursor(pos)
        schedulePredictions()
    }

    private fun inspectCursor(pos: Int) {
        val ic = currentInputConnection ?: return
        val before = runCatching { ic.timedBefore(48, "inspectCursor") }.getOrNull() ?: return
        val after = if (flags.suggestions && !flags.isPassword && kb.language.composer == Composer.NONE) {
            runCatching { ic.timedAfter(48, "inspectCursor") }.getOrNull()
        } else null
        applyInspection(pos, before, after)
    }

    /** The part of [inspectCursor] that decides: the capital letter after a sentence end and the word under the cursor. */
    private fun applyInspection(pos: Int, before: CharSequence, after: CharSequence?) {
        if (autoCapAllowed() && kb.shift != ShiftState.CAPS_LOCK) {
            val cap = capsAfter(before)
            if (cap != (kb.shift == ShiftState.SINGLE)) {
                kb.shift = if (cap) ShiftState.SINGLE else ShiftState.OFF
                autoShift = cap
            }
        }
        if (!flags.suggestions || flags.isPassword || kb.language.composer != Composer.NONE) return
        if (after == null) return
        var l = before.length
        while (l > 0 && (isWordLetter(before[l - 1]) || before[l - 1] in "'’")) l--
        var r = 0
        while (r < after.length && (isWordLetter(after[r]) || after[r] in "'’")) r++
        // слово должно уместиться в прочитанный кусок целиком
        if ((l == 0 && before.length == 48) || r == 48) return
        val word = (before.substring(l) + after.substring(0, r)).trim('\'', '’')
        if (word.length < 2 || word.any { it.isDigit() }) return
        val left = before.substring(l).takeWhile { it in "'’" }.length
        val start = pos - (before.length - l) + left
        tapWord = TapWord(start, start + word.length, word)
    }

    private fun isBelatedUpdate(oldStart: Int, newStart: Int, oldEnd: Int, newEnd: Int): Boolean {
        if (expSelStart == newStart && expSelEnd == newEnd) return true
        if (expSelStart == oldStart && expSelEnd == oldEnd && (oldStart != newStart || oldEnd != newEnd)) return false
        return newStart == newEnd &&
            (newStart - oldStart).toLong() * (expSelStart - newStart) >= 0 &&
            (newEnd - oldEnd).toLong() * (expSelEnd - newEnd) >= 0
    }

    private fun expect(pos: Int) {
        expSelStart = pos
        expSelEnd = pos
    }

    private fun expectUnknown() {
        expSelStart = -1
        expSelEnd = -1
    }

    private fun selectionStart(): Int = if (expSelStart < 0) -1 else min(expSelStart, expSelEnd)

    private fun icSetComposing(ic: InputConnection, word: String) {
        tapWord = null
        if (composing.isEmpty() || composingStart < 0) composingStart = selectionStart()
        composing = word
        lastTypedChar = word.lastOrNull()
        if (composingStart >= 0) expect(composingStart + word.length) else expectUnknown()
        ic.setComposingText(word, 1)
    }

    private fun icCommit(ic: InputConnection, text: String) {
        tapWord = null
        val base = if (composing.isNotEmpty()) composingStart else selectionStart()
        composing = ""
        composingStart = -1
        if (text.isNotEmpty()) lastTypedChar = text.last()
        if (base >= 0) expect(base + text.length) else expectUnknown()
        // очень длинный текст (из буфера) уходит в приложение частями: один вызов упирается в лимит системы
        if (text.length > 50_000) text.chunked(50_000).forEach { ic.commitText(it, 1) } else ic.commitText(text, 1)
    }

    private fun icDeleteBefore(ic: InputConnection, count: Int) {
        tapWord = null
        ic.deleteSurroundingText(count, 0)
        if (expSelStart >= 0 && expSelStart == expSelEnd) expect(max(0, expSelStart - count)) else expectUnknown()
        lastTypedChar = null
    }

    private fun resolveCorrection(word: String): String? {
        if (!settings.autoCorrect || !flags.autoCorrect) return null
        if (word == "i" && kb.language.baseId == "en") return "I"
        if (noCorrectWord) return null
        if (ownCorrector()) return null
        val lang = Languages.withUser(kb.language)
        val strength = settings.autoCorrectStrength
        val own = if (precomputedFor == word) precomputedOwn else runCatching {
            WordPredictorEngine.autoCorrectionFor(word, lang, strength, lastCommittedWord, touchesOf(word))
        }.getOrNull()
        // ответ системной проверки обычно уже пришёл; ждём его (недолго) только если собираемся менять слово —
        // иначе каждый пробел при быстром наборе подвешивал клавиатуру
        val sys = if (!systemSpellAllowed()) null
        else SystemSpell.cached(lang, word) ?: if (own != null) SystemSpell.await(lang, word, 8L) else null
        var c = if (systemSpellAllowed()) WordPredictorEngine.mergeSystem(word, own, sys, lang, strength) else own
        // мод может отменить исправление (false) или предложить своё (строка)
        if (ScriptHost.has("autocorrect") && !flags.isPassword) {
            for (r in ScriptHost.emit("autocorrect", mapOf("word" to word, "correction" to c))) {
                if (r == false) return null
                if (r is String && r.isNotEmpty()) c = r
            }
        }
        return if (c != null && c != word) c else null
    }

    /** Системная проверка правописания: не для паролей, инкогнито и письменностей без пробелов или со сборкой слогов. */
    private fun systemSpellAllowed(): Boolean {
        val s = settings
        return s.systemSpellcheck && !s.incognito && !flags.noLearning && flags.suggestions && !flags.isPassword &&
            kb.language.autoCorrect && kb.language.composer == Composer.NONE
    }

    /** Касания по буквам слова — только если они точно относятся к нему (слово набрано по буквам). */
    private fun rawTouchesOf(word: String): List<KeyTouch?>? =
        if (word.isNotEmpty() && touchesFor == word && wordTouches.size == word.length) wordTouches.toList() else null

    /** beta 10: where this finger usually lands, per layout. Kept in memory only; no words are stored. */
    private val calibration = HashMap<String, TouchCalibration>()

    private fun touchProfile(): TouchCalibration = calibration.getOrPut(kb.language.id) { TouchCalibration() }

    private fun touchesOf(word: String): List<KeyTouch?>? = touchProfile().adjust(rawTouchesOf(word), word)

    private fun trackTouch(before: String, after: String, touch: KeyTouch?) {
        if (touchesFor != before || wordTouches.size != before.length) {
            wordTouches.clear()
            repeat(before.length) { wordTouches.add(null) }
        }
        repeat(after.length - before.length) { wordTouches.add(touch) }
        touchesFor = after
    }

    private fun trimTouches(before: String, after: String) {
        if (touchesFor != before) return
        while (wordTouches.size > after.length) wordTouches.removeAt(wordTouches.lastIndex)
        touchesFor = after
    }

    private fun invalidatePredictions() {
        predictionJob?.cancel()
        precomputed = null
        precomputedOwn = null
        precomputedFor = ""
        kb.suggestions = SuggestionChipModel.EMPTY_ROW
        kb.candidates = emptyList()
        cjk = emptyList()
        cjkFor = ""
        kb.calculation = null
    }

    /** 12.0.0 beta (opt-in): `"` becomes the quotation mark of the language («» in Russian, curly in English). The apostrophe stays. */
    private fun typographic(text: String): String {
        if (!BetaPrefs.smartQuotes || text != "\"" || flags.isPassword || kb.language.composer != Composer.NONE) return text
        val prev = composing.lastOrNull() ?: runCatching { currentInputConnection?.timedBefore(1, "typographic")?.lastOrNull() }.getOrNull()
        return LocaleTypography.quote(kb.language.locale, prev) ?: text
    }

    /** 12.0.0 beta: `5 km in miles` while the last word is typed: the answer for the suggestion strip, or null. */
    private fun editorConversion(): String? {
        val n = conversionLookback()
        if (n == 0) return null
        val before = runCatching { currentInputConnection?.timedBefore(n, "editorConversion") }.getOrNull() ?: return null
        return UnitConvert.resultAtEnd(before)
    }

    /** How many characters the unit converter needs from the app, or 0 when it has nothing to do (no question to the app then). */
    private fun conversionLookback(): Int {
        if (!BetaPrefs.unitConvert || !flags.suggestions || flags.isPassword || kb.panel != ActivePanel.KEYBOARD) return 0
        if (expSelStart >= 0 && expSelStart != expSelEnd) return 0
        // cheap test first, so ordinary typing never asks the app for its text: the word being typed must be a unit
        if (!UnitConvert.isUnitWord(composing)) return 0
        return 90
    }

    /** 12.0.0 beta (opt-in): the field already holds text in another writing system: switch to the enabled language that writes it. */
    private fun autoSwitchScript() {
        if (flags.isPassword || kb.panel != ActivePanel.KEYBOARD) return
        val enabled = Languages.enabled(settings)
        if (enabled.size < 2) return
        val before = runCatching { currentInputConnection?.timedBefore(24, "autoSwitchScript") }.getOrNull() ?: return
        val script = ScriptSwitch.dominant(before) ?: return
        if (ScriptSwitch.ofLetters(kb.language.rows.flatten()) == script) return
        val target = enabled.firstOrNull { ScriptSwitch.ofLetters(it.rows.flatten()) == script } ?: return
        setLanguage(target)
    }

    /** 12.0.0 beta: what a paste is changed into: invisible characters out (opt-in) and tracking parameters out of links. */
    private fun shapePaste(text: String): String {
        var t = text
        if (BetaPrefs.plainPaste) t = LinkCleaner.plain(t)
        if (BetaPrefs.linkCleaner && !flags.isPassword) {
            val r = LinkCleaner.clean(t)
            if (r.removed > 0) t = r.text
        }
        return t
    }

    /** 12.0.0 beta: dictionary codes of the enabled languages and the one in use; everything else may leave memory when the system asks. */
    private fun enabledDictCodes(): Set<String> =
        runCatching { (Languages.enabled(settings) + kb.language).map { it.dict ?: it.id }.toSet() }.getOrDefault(emptySet())

    private fun editorCalculation(): String? {
        if (calculationLookback() == 0) return null
        val before = runCatching { currentInputConnection?.timedBefore(Calc.EDITOR_LOOKBACK, "editorCalculation") }.getOrNull() ?: return null
        return Calc.resultAfterEquals(before)
    }

    private fun calculationLookback(): Int {
        if (!settings.inlineCalculator || !flags.suggestions || kb.panel != ActivePanel.KEYBOARD) return 0
        if (expSelStart >= 0 && expSelStart != expSelEnd) return 0
        return Calc.EDITOR_LOOKBACK
    }

    /**
     * The answer chip of the calculator (after "=") or of the unit converter. 12.1.0 alpha 12: the question to the typing app goes
     * to the helper thread (editorConversion blocked the main thread for 282 ms in an alpha 10 report); the chip appears when the
     * answer is in, and only if the typing has not moved on. Without a question to ask the chip is cleared right away, as before.
     */
    private fun refreshCalculation() {
        if (!BetaPrefs.askOffThread) {
            kb.calculation = (if (lastTypedChar == '=') editorCalculation() else editorConversion())?.let {
                SuggestionChipModel(it, it, isPrimary = true, isKeepExact = true, isCalculation = true)
            }
            return
        }
        val equals = lastTypedChar == '='
        val n = if (equals) calculationLookback() else conversionLookback()
        if (n == 0) {
            kb.calculation = null
            return
        }
        val wordThen = composing
        val asked = askAsync(KIND_CALC, n, 0) { before, _ ->
            if (composing != wordThen || (lastTypedChar == '=') != equals) return@askAsync
            val answer = before?.let { if (equals) Calc.resultAfterEquals(it) else UnitConvert.resultAtEnd(it) }
            kb.calculation = answer?.let { SuggestionChipModel(it, it, isPrimary = true, isKeepExact = true, isCalculation = true) }
        }
        if (!asked) kb.calculation = null
    }

    private fun schedulePredictions() {
        refreshCalculation()
        if (kb.panel == ActivePanel.TRANSLATE) {
            schedulePanelPredictions()
            return
        }
        // в поле мода подсказки для текста приложения были бы не к месту
        if (kb.panel == ActivePanel.SCRIPT_INPUT) {
            predictionJob?.cancel()
            if (scriptPickRow == null || kb.suggestions !== scriptPickRow) kb.suggestions = SuggestionChipModel.EMPTY_ROW
            return
        }
        predictionJob?.cancel()
        deletedText?.let { d ->
            val shown = d.trim().replace(SPACES_RE, " ").let { if (it.length > 18) "…" + it.takeLast(17) else it }
            kb.suggestions = listOf(
                SuggestionChipModel.EMPTY,
                SuggestionChipModel("↶ $shown", RESTORE_DELETED, isPrimary = true),
                SuggestionChipModel.EMPTY
            )
            return
        }
        val comp = kb.language.composer
        if (Cjk.isCjk(comp) && flags.suggestions && composing.isNotEmpty() && rawComposing.isNotEmpty()) {
            val raw = rawComposing
            val lang = Languages.withUser(kb.language)
            kb.suggestions = SuggestionChipModel.EMPTY_ROW
            predictionJob = serviceScope.launch {
                val list = withContext(Dispatchers.Default) { Cjk.candidates(lang, raw) }
                cjk = list
                cjkFor = raw
                kb.candidates = list.map { it.text }
            }
            return
        }
        if (kb.candidates.isNotEmpty()) kb.candidates = emptyList()
        updateZones()
        if (!flags.suggestions) {
            kb.suggestions = SuggestionChipModel.EMPTY_ROW
            precomputed = null
            precomputedOwn = null
            precomputedFor = ""
            return
        }
        val tw = tapWord
        updateFieldEmpty()
        if (tw != null && composing.isEmpty()) {
            scheduleTapWord(tw)
            return
        }
        val word = composing
        val prev = lastCommittedWord
        val u = undo
        val lang = Languages.withUser(kb.language)
        val capNext = kb.shift != ShiftState.OFF && lang.hasCase
        val s = settings
        val correct = s.autoCorrect && flags.autoCorrect && !(noCorrectWord && word.isNotEmpty()) && !ownCorrector()
        val touches = touchesOf(word)
        val shortcut = if (word.isNotEmpty()) PluginRepository.shortcuts[word.lowercase()] else null
        // 12.2.0 beta 63: the person's own snippets come after the shortcuts of plugins and before Android's personal dictionary
        val snippet = if (word.isNotEmpty() && shortcut == null && BetaPrefs.snippetsOn) SnippetStore.find(this, word) else null
        val personalShortcut = if (word.isNotEmpty() && shortcut == null && snippet == null) WordPredictorEngine.personalShortcuts[word.lowercase()] else null
        val sys = if (word.isNotEmpty() && systemSpellAllowed()) {
            // в чужой процесс — только когда пальцы остановились; к пробелу запрос уходит сразу (flush)
            SystemSpell.request(this, lang, word, debounceMs = 90L)
            SystemSpell.cached(lang, word)
        } else null
        predictionJob = serviceScope.launch {
            // Запрос контекста к приложению и выполнение модов не нужны для промежуточных нажатий.
            delay(24L)
            val prev2 = if (flags.isPassword) "" else wordBeforePrevious(prev)
            val extra = if (ScriptHost.has("suggest")) ScriptHost.suggestions(word, prev) else emptyList()
            val t0 = if (Diag.timing) System.nanoTime() else 0L
            val snap = withContext(PredictionThread.dispatcher) {
                val me = coroutineContext[Job]
                WordPredictorEngine.predict(word, prev, u, lang, capNext, s.autoCorrectStrength, correct, touches, sys, previous2 = prev2, cancelled = { me?.isActive == false })
            } ?: return@launch
            if (t0 != 0L) Diag.suggestionDone(System.nanoTime() - t0)
            val chips = snap.chips.toMutableList()
            if (extra.isNotEmpty()) {
                chips[0] = SuggestionChipModel(extra[0], extra[0], isKeepExact = true)
                extra.getOrNull(1)?.let { chips[2] = SuggestionChipModel(it, it, isKeepExact = true) }
            }
            if (shortcut != null) {
                // сокращение плагина показываем главной подсказкой
                val expanded = PluginTemplates.expand(shortcut, clipboard = firstTextClip())
                chips[1] = SuggestionChipModel("→ " + expanded.replace('\n', ' ').take(24), expanded, isPrimary = true, isKeepExact = true)
            } else if (snippet != null) {
                val (out, back) = SnippetStore.splitCursor(PluginTemplates.expand(snippet, clipboard = firstTextClip()))
                chips[1] = SuggestionChipModel("→ " + out.replace('\n', ' ').take(24), out, isPrimary = true, isKeepExact = true, isSnippet = true, cursorBack = back)
            } else if (personalShortcut != null) {
                // сокращение из личного словаря Android
                chips[1] = SuggestionChipModel("→ " + personalShortcut.take(24), personalShortcut, isPrimary = true, isKeepExact = true)
            } else if (BetaPrefs.emojiSuggestions && extra.isEmpty() && !flags.isPassword) {
                // 12.1.0 beta 40 (from the original 11.3.1): an emoji for the word being typed, or the one just typed before a space
                val emojiQuery = when {
                    word.isNotEmpty() -> word
                    lastActionWasSpace && prev.isNotEmpty() -> prev
                    else -> ""
                }
                if (emojiQuery.isNotEmpty()) {
                    EmojiCatalog.suggestForWord(emojiQuery)?.let { em -> chips[2] = SuggestionChipModel(em, em, isEmoji = true) }
                }
            }
            kb.suggestions = chips
            precomputed = snap.autoCorrection
            precomputedOwn = snap.ownCorrection
            precomputedFor = snap.forWord
            aiAssist(word, prev)
        }
    }

    /** Динамические зоны клавиш — по набираемому слову; в паролях, почте и без словаря их нет. */
    private fun updateZones() {
        val lang = kb.language
        val split = settings.landscapeSplit && !settings.floating &&
            resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val ok = settings.dynamicZones && flags.suggestions && !flags.isPassword && lang.composer == Composer.NONE &&
            !split && kb.symbolsPage == 0 && panelInput == null && (composing.isEmpty() || composing.all { isWordLetter(it) })
        if (!ok || !WordPredictorEngine.hasDictionary(Languages.withUser(lang))) DynamicZones.disable()
        else DynamicZones.update(Languages.withUser(lang), composing)
    }

    /** Пусто ли поле: запрос к полю — только когда курсор в самом начале или неизвестен. */
    private fun updateFieldEmpty() {
        // 12.1.0 alpha 22: with the cursor at the start the keyboard asked the app twice (before and after the cursor) and waited for both
        // (10 ms on average, 52 ms at most, 35 times in one alpha 21 report). Now it keeps what it knows, asks on the helper thread
        // and applies the answer when it comes. Switch: BetaPrefs.fieldWaitsOffMain
        val later = BetaPrefs.askOffThread && BetaPrefs.fieldWaitsOffMain
        var ask = false
        val empty = composing.isEmpty() && rawComposing.isEmpty() && !flags.isPassword && run {
            val pos = selectionStart()
            if (pos > 0) return@run false
            // позиция неизвестна — не спрашиваем поле на каждой букве, оставляем как было
            if (pos < 0) return@run kb.fieldEmpty
            val ic = currentInputConnection ?: return@run false
            if (later) {
                ask = true
                return@run kb.fieldEmpty
            }
            runCatching {
                ic.timedBefore(1, "updateFieldEmpty").isNullOrEmpty() && ic.timedAfter(1, "updateFieldEmpty").isNullOrEmpty()
            }.getOrDefault(false)
        }
        applyFieldEmpty(empty)
        if (ask) {
            askAsync(KIND_EMPTY, 1, 1) { before, after ->
                // typing or a move in the meantime: that path asked its own question
                if (composing.isNotEmpty() || rawComposing.isNotEmpty() || flags.isPassword || selectionStart() != 0) return@askAsync
                applyFieldEmpty(before.isNullOrEmpty() && after.isNullOrEmpty())
            }
        }
    }

    private fun applyFieldEmpty(empty: Boolean) {
        if (kb.fieldEmpty != empty) kb.fieldEmpty = empty
        if (empty) reofferParked()
        if (!empty && kb.toolsDismissed) kb.toolsDismissed = false
    }

    /** Варианты для слова, на которое нажали: только если оно с ошибкой или незнакомо. */
    private fun scheduleTapWord(tw: TapWord) {
        val lang = Languages.withUser(kb.language)
        val s = settings
        val sys = if (systemSpellAllowed()) {
            SystemSpell.request(this, lang, tw.word)
            SystemSpell.cached(lang, tw.word)
        } else null
        // строку подсказок не очищаем заранее: пустая строка на миг, а потом варианты — мелькание
        predictionJob = serviceScope.launch {
            val snap = withContext(PredictionThread.dispatcher) {
                val me = coroutineContext[Job]
                WordPredictorEngine.predict(tw.word, "", null, lang, false, s.autoCorrectStrength, true, null, sys, true) { me?.isActive == false }
            } ?: return@launch
            if (tapWord != tw) return@launch
            val useful = !(snap.known && snap.autoCorrection == null) && snap.chips.any { !it.isEmpty && it.commitWord != tw.word }
            kb.suggestions = if (useful) snap.chips else SuggestionChipModel.EMPTY_ROW
        }
    }

    /** Заменить слово под курсором выбранным вариантом. */
    private fun replaceTapWord(ic: InputConnection, tw: TapWord, chip: SuggestionChipModel) {
        val word = chip.commitWord
        if (chip.isKeepExact && word == tw.word) {
            WordPredictorEngine.rejectCorrection(kb.language, word)
            learn("", word, WordPredictorEngine.LEARNED_TYPO)
        } else {
            ic.beginBatchEdit()
            ic.setComposingRegion(tw.start, tw.end)
            ic.commitText(word, 1)
            ic.endBatchEdit()
            expect(tw.start + word.length)
            learn("", word, starter = false)
        }
        tapWord = null
        // дальше — подсказки следующего слова, а не пустая строка до первой буквы
        lastCommittedWord = word
        schedulePredictions()
    }

    /**
     * Слово перед предыдущим — для троек слов («я не» → «знаю»). Берётся из текста перед курсором, только если
     * между словами одни пробелы: через знак препинания контекст уже другой.
     */
    private suspend fun wordBeforePrevious(prev: String): String {
        if (prev.isEmpty()) return ""
        // 12.1.0 alpha 8: asking the typing app for the text is a blocking call; while letters are added to the current word the answer
        // cannot change, so it is asked once per word. Key: nothing assigned to lastCommittedWord, the same word, and the cursor
        // is at the same place relative to the start of the word being typed. Any doubt is a miss, which is the old behaviour.
        val sel = selectionStart()
        val comp = composing
        val cursor = if (sel >= 0 && BetaPrefs.prevWordCache) sel - comp.length else -1
        if (cursor >= 0 && prev2CacheEpoch == prev2Epoch && prev2CacheCursor == cursor && prev2CachePrev == prev) return prev2CacheValue
        val ic = currentInputConnection ?: return ""
        // 12.1.0 alpha 23: the question was still asked on the main thread (81 times, 10 ms on average, 83 ms at most in the alpha 22
        // report). It is asked on the helper thread now, from this coroutine, and the answer is used only if nothing moved meanwhile.
        // Switch: BetaPrefs.fieldWaitsOffMain (off = the old question on the main thread)
        val later = BetaPrefs.askOffThread && BetaPrefs.fieldWaitsOffMain
        val epoch = prev2Epoch
        val before = (if (later) withContext(textReaderDispatcher) {
            val t0 = System.nanoTime()
            try { runCatching { ic.getTextBeforeCursor(96, 0)?.toString() }.getOrNull() } finally { TextReads.helper((System.nanoTime() - t0) / 1_000_000L) }
        } else runCatching { ic.timedBefore(96, "wordBeforePrevious")?.toString() }.getOrNull()) ?: return ""
        if (later && (composing != comp || prev2Epoch != epoch || selectionStart() != sel)) return ""
        val text = if (comp.isNotEmpty() && before.endsWith(comp)) before.dropLast(comp.length) else before
        val m = PREV2_RE.find(text)
        val result = if (m != null && m.groupValues[2].equals(prev, ignoreCase = true)) m.groupValues[1] else ""
        if (cursor >= 0) {
            prev2CacheEpoch = prev2Epoch
            prev2CacheCursor = cursor
            prev2CachePrev = prev
            prev2CacheValue = result
        }
        return result
    }

    private fun learn(previous: String, word: String, boost: Int = 1, starter: Boolean = previous.isEmpty() && boost == 1) {
        // латиница пиньиня/ромадзи — не слова языка
        if (Cjk.isCjk(kb.language.composer)) return
        if (!flags.isPassword && flags.suggestions && !privateNow) WordPredictorEngine.learn(kb.language, previous, word, boost, starter)
        if (settings.typingStats && !flags.isPassword && !privateNow) TypingHistory.word(this, word)
        if (ScriptHost.has("word") && !flags.isPassword && !privateNow) ScriptHost.emit("word", mapOf("word" to word, "previous" to previous))
    }

    // ------------------------------------------------------------------ корейский и Telex

    private fun composeRaw(c: Composer, raw: String): String = when (c) {
        Composer.HANGUL -> Hangul.compose(raw)
        Composer.TELEX -> Telex.compose(raw)
        Composer.KANA -> Kana.compose(raw)
        Composer.ETHIOPIC -> Ethiopic.compose(raw)
        Composer.AVRO -> Avro.compose(raw)
        Composer.PINYIN, Composer.NONE -> raw
    }

    /** Буква или знак огласовки (хинди, тайский) — продолжают слово. */
    private fun isWordLetter(ch: Char): Boolean {
        // ZWNJ joins two parts of one Persian or Kurdish word
        if (ch.isLetter() || ch == '\u200C') return true
        val t = Character.getType(ch)
        return t == Character.NON_SPACING_MARK.toInt() || t == Character.COMBINING_SPACING_MARK.toInt()
    }

    // ------------------------------------------------------------------ набор текста

    private fun typeCharacter(text: String, touch: KeyTouch? = null, typingShift: ShiftState = kb.shift) {
        val ic = currentInputConnection ?: return
        // может понадобиться стереть поставленный сам пробел — тогда стирание и ввод одним действием,
        // иначе пробел в поле на кадр пропадал и появлялся
        val batch = punctSpace
        if (batch) ic.beginBatchEdit()
        try {
            typeCharacterIn(ic, text, touch, typingShift)
        } finally {
            if (batch) ic.endBatchEdit()
        }
    }

    private fun typeCharacterIn(ic: InputConnection, text: String, touch: KeyTouch?, typingShift: ShiftState) {
        val afterSpace = lastActionWasSpace
        lastActionWasSpace = false
        val ch = text.singleOrNull()
        val comp = kb.language.composer
        val compoundLetter = ch == null && text.isNotEmpty() && comp == Composer.NONE && text.all(::isWordLetter)
        // «http:» + «/» или «слово,» + «@»: поставленный сам пробел здесь лишний
        if (punctSpace) {
            punctSpace = false
            if (autoSpace && composing.isEmpty() && ch != null && ch in "/\\@)]}") {
                icDeleteBefore(ic, 1)
                autoSpace = false
            }
        }
        if (!compoundLetter && (ch == null || (!isWordLetter(ch) && !ch.isWhitespace()))) tokenHasSymbol = true
        if (ch != null && ch.isWhitespace()) tokenHasSymbol = false
        // буква сразу после слова из свайпа начинает новое слово
        if (glideWord && composing.isNotEmpty() && (compoundLetter || ch?.isLetter() == true)) {
            learn(lastCommittedWord, composing)
            lastCommittedWord = composing
            icCommit(ic, "$composing ")
        }
        glideWord = false
        if (ch != null && settings.autoPair && tryAutoPair(ic, ch)) return
        // «--» → «—» (не в паролях, адресах и почте: там два дефиса — это два дефиса)
        if (ch == '-' && flags.suggestions && settings.dashMerge && mergeDash(ic)) return
        if (!flags.suggestions && (comp == Composer.NONE || Cjk.isCjk(comp))) {
            icCommit(ic, composing + text)
            undo = null
            autoSpace = false
            return
        }
        if (Cjk.isCjk(comp)) {
            typeCjk(ic, comp, text, ch)
            return
        }
        if (compoundLetter || (ch != null && (isWordLetter(ch) || ((ch == '\'' || ch == '-') && composing.isNotEmpty())))) {
            undo = null
            autoSpace = false
            if (comp != Composer.NONE) {
                // слово собирается из нажатых клавиш: ㅎㅏㄴ → 한, tieengs → tiếng
                if (composeRaw(comp, rawComposing) != composing) rawComposing = composing
                rawComposing += text
                icSetComposing(ic, composeRaw(comp, rawComposing))
            } else {
                val before = composing
                if (before.isEmpty()) {
                    noCorrectWord = typingShift == ShiftState.CAPS_LOCK || (typingShift == ShiftState.SINGLE && !autoShift) ||
                        lastTypedChar?.let { it in "@#/_\\" } == true
                }
                icSetComposing(ic, before + text)
                trackTouch(before, composing, touch)
            }
            schedulePredictions()
            return
        }
        if (ch != null && ch in ".,!?:;") {
            // после слова (не после цифры: «1,5», «12:30») за запятой, «!», «?», «;» и «:» сразу встаёт пробел
            var afterWord = composing.isNotEmpty() || (afterSpace && charBeforeSpace?.let { isWordLetter(it) } == true) ||
                (autoSpace && charBeforeAutoSpace?.let { isWordLetter(it) } == true) || lastTypedChar?.let { isWordLetter(it) } == true
            // курсор поставили после слова, набранного раньше: что перед ним — спрашиваем у поля (один символ)
            if (!afterWord && !afterSpace && !autoSpace && settings.autoSpacePunct && ch in ",!?;:" && composing.isEmpty()) {
                afterWord = runCatching { ic.timedBefore(1, "typeCharacterIn")?.lastOrNull() }.getOrNull()?.let { isWordLetter(it) } == true
            }
            val spaceAfter = settings.autoSpacePunct && ch in ",!?;:" && afterWord
            // «слово ,» → «слово, »: пробел после слова переезжает за знак, как в Gboard
            if (settings.smartPunctuation && afterSpace && !autoSpace && composing.isEmpty() && charBeforeSpace?.isLetterOrDigit() == true) {
                ic.beginBatchEdit()
                icDeleteBefore(ic, 1)
                icCommit(ic, "$text ")
                ic.endBatchEdit()
                tokenHasSymbol = true
                undo = null
                markPunctSpace(ch)
                schedulePredictions()
                return
            }
            commitWithBoundary(ic, if (spaceAfter) "$text " else text)
            if (spaceAfter) markPunctSpace(ch)
            return
        }
        val word = composing
        if (word.isNotEmpty()) {
            learn(lastCommittedWord, word)
            lastCommittedWord = word
        }
        icCommit(ic, word + text)
        undo = null
        autoSpace = false
        schedulePredictions()
    }

    /** Второй дефис подряд: пара «--» становится длинным тире «—». */
    private fun mergeDash(ic: InputConnection): Boolean {
        if (composing.isNotEmpty()) {
            // «слово-» набирается как одно слово — дефис в конце его и есть первый из пары
            if (!composing.endsWith('-') || kb.language.composer != Composer.NONE) return false
            val word = composing.dropLast(1)
            ic.beginBatchEdit()
            if (word.isNotEmpty()) {
                learn(lastCommittedWord, word)
                lastCommittedWord = word
            }
            icCommit(ic, "$word—")
            ic.endBatchEdit()
        } else {
            if (lastTypedChar != '-') return false
            if (runCatching { ic.timedBefore(1, "mergeDash") }.getOrNull()?.toString() != "-") return false
            ic.beginBatchEdit()
            icDeleteBefore(ic, 1)
            icCommit(ic, "—")
            ic.endBatchEdit()
        }
        undo = null
        autoSpace = false
        tokenHasSymbol = true
        schedulePredictions()
        return true
    }

    /** Пиньинь и ромадзи: латинские буквы копятся в набираемом, остальное сначала вставляет лучший вариант. */
    private fun typeCjk(ic: InputConnection, comp: Composer, text: String, ch: Char?) {
        undo = null
        autoSpace = false
        val latin = ch != null && (ch in 'a'..'z' || ch in 'A'..'Z')
        val joiner = composing.isNotEmpty() && ((ch == '\'' && comp == Composer.PINYIN) || (ch == '-' && comp == Composer.KANA))
        if (latin || joiner) {
            if (composing.isEmpty()) {
                rawComposing = ""
                cjkPieces = 0
                cjkPhrase.clear()
            }
            rawComposing += ch!!.lowercaseChar()
            icSetComposing(ic, Cjk.display(comp, rawComposing))
            schedulePredictions()
            return
        }
        ic.beginBatchEdit()
        if (composing.isNotEmpty() && rawComposing.isNotEmpty()) commitCjk(ic, 0, all = true)
        icCommit(ic, Cjk.punctuation(comp, text))
        ic.endBatchEdit()
        schedulePredictions()
    }

    /** Вставляет вариант; если он покрыл только начало набранного, остаток продолжает набираться. */
    private fun commitCjk(ic: InputConnection, index: Int, all: Boolean = false) {
        val raw = rawComposing
        val list = if (cjkFor == raw && cjk.isNotEmpty()) cjk else Cjk.candidates(kb.language, raw)
        val c = list.getOrNull(index) ?: CjkCandidate(raw, raw.length)
        var text = c.text
        var rest = raw.drop(c.consumed).trimStart('\'')
        // перед знаком препинания вставляется всё набранное: лучший вариант и остаток как есть
        if (all && rest.isNotEmpty()) {
            text += Cjk.display(kb.language.composer, rest)
            rest = ""
        }
        ic.beginBatchEdit()
        icCommit(ic, text)
        rawComposing = rest
        if (rest.isNotEmpty()) icSetComposing(ic, Cjk.display(kb.language.composer, rest))
        ic.endBatchEdit()
        cjk = emptyList()
        cjkFor = ""
        // запомнить выбор: и кусок, и всю фразу, если её собирали по частям
        if (!flags.isPassword && !privateNow) {
            val lang = kb.language
            val usedRaw = raw.substring(0, minOf(raw.length, raw.length - rest.length))
            if (c.text != raw) CjkUser.learn(lang, usedRaw.trimEnd('\''), c.text)
            if (cjkPieces == 0) cjkPhraseRaw = raw
            cjkPhrase.append(c.text)
            cjkPieces++
            if (rest.isEmpty()) {
                if (cjkPieces > 1) CjkUser.learn(lang, cjkPhraseRaw, cjkPhrase.toString())
                cjkPhrase.clear()
                cjkPieces = 0
            }
        }
    }

    override fun pickCandidate(index: Int) {
        val ic = currentInputConnection ?: return
        if (composing.isEmpty() || rawComposing.isEmpty()) return
        HapticsEngine.keyPress(this, inputView, settings, false)
        commitCjk(ic, index)
        schedulePredictions()
    }

    /** «(» вставляет «()» и ставит курсор внутрь; закрывающая скобка перед такой же просто перешагивает её. */
    private fun tryAutoPair(ic: InputConnection, ch: Char): Boolean {
        var close = PAIRS[ch]
        // 12.2.0: the straight quote pairs too, when it opens; after a word it stays a single closing quote
        if (ch == '"') {
            val prev = composing.lastOrNull() ?: ic.timedBefore(1, "tryAutoPair")?.lastOrNull()
            if (prev == null || prev.isWhitespace() || prev in "([{") close = '"'
        }
        if (close != null) {
            val word = composing
            if (word.isNotEmpty()) {
                learn(lastCommittedWord, word)
                lastCommittedWord = word
            }
            icCommit(ic, "$word$ch$close")
            val pos = expSelStart
            if (pos > 0) {
                ic.setSelection(pos - 1, pos - 1)
                expect(pos - 1)
            } else {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
                expectUnknown()
            }
            undo = null
            autoSpace = false
            schedulePredictions()
            return true
        }
        if ((ch in PAIRS.values || ch == '"') && composing.isEmpty() && ic.timedAfter(1, "tryAutoPair")?.toString() == ch.toString()) {
            val pos = expSelStart
            if (pos >= 0) {
                ic.setSelection(pos + 1, pos + 1)
                expect(pos + 1)
            } else {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT)
                expectUnknown()
            }
            lastTypedChar = ch
            schedulePredictions()
            return true
        }
        return false
    }

    /** Пробел за знаком уже стоит: следующий пробел не удвоит его, «!» и «?» начинают предложение. */
    private fun markPunctSpace(ch: Char) {
        autoSpace = true
        punctSpace = true
        charBeforeAutoSpace = ch
        lastActionWasSpace = false
        if (ch in ".!?") requestAutoCap()
    }

    /**
     * Приложение само «отпустило» набираемое слово (пересчитало текст, сбросило подчёркивание), и клавиатура его
     * потеряла: по пробелу исправлять было нечего — в части приложений автоисправление «не работало». Читаем слово
     * перед курсором у самого поля и исправляем его оттуда.
     */
    private fun lateCorrect(ic: InputConnection, suffix: String): Boolean {
        if (!settings.autoCorrect || !flags.autoCorrect || kb.language.composer != Composer.NONE) return false
        val first = suffix.firstOrNull() ?: return false
        if (first != ' ' && first !in ".,!?;:") return false
        if (autoSpace || lastActionWasSpace) return false
        if (lastTypedChar?.let { !isWordLetter(it) } == true) return false
        val before = runCatching { ic.timedBefore(48, "lateCorrect") }.getOrNull()?.toString() ?: return false
        var l = before.length
        while (l > 0 && (isWordLetter(before[l - 1]) || before[l - 1] in "'’")) l--
        val tail = before.substring(l)
        if (tail.length < 2) return false
        // слово не должно быть частью другого: после курсора буквы нет, перед словом — не цифра/символ слитного токена
        val after = runCatching { ic.timedAfter(1, "lateCorrect") }.getOrNull()?.toString().orEmpty()
        if (after.isNotEmpty() && isWordLetter(after[0])) return false
        if (l > 0 && before[l - 1] in "@#/_\\.:") return false
        val correction = resolveCorrection(tail) ?: return false
        ic.beginBatchEdit()
        icDeleteBefore(ic, tail.length)
        icCommit(ic, correction + suffix)
        ic.endBatchEdit()
        undo = UndoAutoCorrectState(tail, correction + suffix)
        if (!correction.equals(tail, ignoreCase = true)) WordPredictorEngine.noteCorrectionApplied()
        if (' ' !in correction) learn(lastCommittedWord, correction)
        lastCommittedWord = correction.substringAfterLast(' ')
        autoSpace = false
        schedulePredictions()
        return true
    }

    private fun commitWithBoundary(ic: InputConnection, suffix: String) {
        if (suffix.isNotBlank()) tokenHasSymbol = true
        val word = composing
        if (word.isEmpty()) {
            if (lateCorrect(ic, suffix)) return
            if (autoSpace && suffix.firstOrNull()?.let { it in ".,!?:;" } == true) {
                ic.beginBatchEdit()
                icDeleteBefore(ic, 1)
                icCommit(ic, suffix.trimEnd() + " ")
                ic.endBatchEdit()
            } else {
                icCommit(ic, suffix)
                autoSpace = false
            }
            undo = null
            if (suffix.firstOrNull()?.let { it in ".!?" } == true && autoSpace) requestAutoCap()
            schedulePredictions()
            return
        }
        val correction = resolveCorrection(word)
        if (correction != null) {
            val committed = correction + suffix
            icCommit(ic, committed)
            undo = UndoAutoCorrectState(word, committed)
            if (!correction.equals(word, ignoreCase = true)) WordPredictorEngine.noteCorrectionApplied()
            // исправленное слово тоже учится — растут частота и пары слов, как в Gboard
            if (' ' !in correction) learn(lastCommittedWord, correction)
            lastCommittedWord = correction.substringAfterLast(' ')
        } else {
            // beta 10: a word you kept as typed teaches the tap calibration
            if (suffix == " " && !noCorrectWord && !flags.isPassword) rawTouchesOf(word)?.let { touchProfile().observe(it, word) }
            icCommit(ic, word + suffix)
            undo = null
            learn(lastCommittedWord, word)
            lastCommittedWord = word
        }
        autoSpace = false
        schedulePredictions()
    }

    /** Автозамена сокращений из плагинов по пробелу. IPC к полю — только если есть сокращения с символами. */
    private fun tryExpandShortcut(ic: InputConnection): Boolean {
        val map = PluginRepository.shortcuts
        if (map.isEmpty() || flags.isPassword) return false
        var token: String? = composing.takeIf { it.isNotEmpty() && map.containsKey(it.lowercase()) }
        if (token == null && PluginRepository.hasSymbolShortcuts && tokenHasSymbol) {
            // 12.1.0 alpha 23: asked on the helper thread and waited for at most 40 ms (stalls of 243 ms and 209 ms in the alpha 22 report)
            val before = readBeforeBounded(ic, 64, "tryExpandShortcut", 40L).orEmpty()
            token = TOKEN_AT_END_RE.find(before)?.value?.takeIf { map.containsKey(it.lowercase()) }
        }
        val t = token ?: return false
        val template = map[t.lowercase()] ?: return false
        val text = PluginTemplates.expand(template, clipboard = firstTextClip())
        ic.beginBatchEdit()
        if (composing.isNotEmpty()) {
            ic.finishComposingText()
            composing = ""
            composingStart = -1
        }
        ic.deleteSurroundingText(t.length, 0)
        ic.commitText("$text ", 1)
        ic.endBatchEdit()
        expectUnknown()
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        lastTypedChar = ' '
        schedulePredictions()
        return true
    }

    /**
     * 12.2.0 beta 70: a snippet expands by itself when space is pressed right after its shortcut (switch: BetaPrefs.snippetsAuto).
     * Shortcuts of plugins are asked first (tryExpandShortcut). The text is typed exactly as saved. A snippet with {cursor} gets no
     * trailing space and the cursor walks back to the marker. Backspace right after puts the shortcut back as the word being typed,
     * and the next space does not expand it again. Not used in password fields. Nothing here is learned as a word.
     */
    private fun trySnippetOnSpace(ic: InputConnection): Boolean {
        if (!BetaPrefs.snippetsOn || !BetaPrefs.snippetsAuto || flags.isPassword) return false
        val word = composing
        if (word.isEmpty()) return false
        val declined = snippetDeclined
        snippetDeclined = null
        if (declined != null && declined.equals(word, ignoreCase = true)) return false
        val template = SnippetStore.find(this, word) ?: return false
        val (out, back) = SnippetStore.splitCursor(PluginTemplates.expand(template, clipboard = firstTextClip()))
        val committed = if (back >= 0) out else "$out "
        ic.beginBatchEdit()
        icCommit(ic, committed)
        ic.endBatchEdit()
        if (back > 0) {
            expectUnknown()
            repeat(back) { sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT) }
        }
        undo = if (back < 0) UndoAutoCorrectState(word, committed, isSnippet = true) else null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        schedulePredictions()
        return true
    }

    private fun typeSpace() {
        val ic = currentInputConnection ?: return
        glideWord = false
        if (ScriptHost.has("space") && ScriptHost.cancelled("space")) return
        if (Cjk.isCjk(kb.language.composer) && composing.isNotEmpty() && rawComposing.isNotEmpty()) {
            commitCjk(ic, 0)
            schedulePredictions()
            return
        }
        if (tryExpandShortcut(ic)) {
            tokenHasSymbol = false
            return
        }
        if (trySnippetOnSpace(ic)) {
            tokenHasSymbol = false
            return
        }
        tokenHasSymbol = false
        val now = SystemClock.uptimeMillis()
        if (composing.isEmpty() && lastActionWasSpace && settings.doubleSpacePeriod &&
            now - lastSpaceTime < 450L && charBeforeSpace?.isLetterOrDigit() == true && !autoSpace
        ) {
            ic.beginBatchEdit()
            icDeleteBefore(ic, 1)
            icCommit(ic, ". ")
            ic.endBatchEdit()
            undo = null
            lastActionWasSpace = false
            requestAutoCap()
            schedulePredictions()
            return
        }
        if (BetaPrefs.ruDash && composing.isEmpty() && lastTypedChar == '-' && !flags.isPassword) {
            val fix = runCatching { ic.timedBefore(4, "typeSpace") }.getOrNull()?.let { LocaleTypography.dashOnSpace(kb.language.locale, it) }
            if (fix != null) {
                ic.beginBatchEdit()
                icDeleteBefore(ic, fix.first)
                icCommit(ic, fix.second + " ")
                ic.endBatchEdit()
                undo = null
                autoSpace = false
                charBeforeSpace = '—'
                lastActionWasSpace = true
                lastSpaceTime = now
                schedulePredictions()
                return
            }
        }
        val prevChar = if (autoSpace && composing.isEmpty()) charBeforeAutoSpace else composing.lastOrNull() ?: lastTypedChar
        if (composing.isNotEmpty()) {
            commitWithBoundary(ic, " ")
        } else if (autoSpace) {
            autoSpace = false // пробел после подсказки уже стоит
        } else {
            icCommit(ic, " ")
            undo = null
        }
        charBeforeSpace = prevChar
        if (prevChar != null && prevChar in ".!?") requestAutoCap()
        lastActionWasSpace = true
        lastSpaceTime = now
        if (kb.symbolsPage != 0 && flags.suggestions) kb.symbolsPage = 0
        schedulePredictions()
    }

    override fun deleteBackward() {
        deletedText = null
        clearAiUndo()
        panelInput?.let { t ->
            val u = panelUndo
            panelUndo = null
            if (u != null && u.after == t) {
                kb.translatorCursor = u.cursor.coerceIn(0, u.before.length)
                panelInput = u.before
            } else if (kb.panel == ActivePanel.TRANSLATE) {
                val c = translatorCursor()
                if (c > 0) {
                    kb.translatorCursor = c - 1
                    panelInput = t.removeRange(c - 1, c)
                }
            } else if (t.isNotEmpty()) panelInput = t.dropLast(1)
            return
        }
        val ic = currentInputConnection ?: return
        if (ScriptHost.has("backspace") && ScriptHost.cancelled("backspace")) return
        lastActionWasSpace = false
        if (glideWord && composing.isNotEmpty()) {
            // слово из свайпа стирается целиком, как в Gboard
            glideWord = false
            icCommit(ic, "")
            schedulePredictions()
            return
        }
        glideWord = false
        if (composing.isNotEmpty()) {
            val comp = kb.language.composer
            if (comp != Composer.NONE && rawComposing.isNotEmpty() && composeRaw(comp, rawComposing) == composing) {
                // стираем последнюю нажатую клавишу: 한 → 하
                rawComposing = rawComposing.dropLast(1)
                val c = composeRaw(comp, rawComposing)
                if (c.isEmpty()) icCommit(ic, "") else icSetComposing(ic, c)
                schedulePredictions()
                return
            }
            val before = composing
            val trimmed = if (composing.length >= 2 && composing.last().isLowSurrogate()) composing.dropLast(2) else composing.dropLast(1)
            if (trimmed.isEmpty()) icCommit(ic, "") else icSetComposing(ic, trimmed)
            trimTouches(before, trimmed)
            schedulePredictions()
            return
        }
        val u = undo
        if (u != null) {
            ic.beginBatchEdit()
            icDeleteBefore(ic, u.committedText.length)
            icSetComposing(ic, u.originalWord)
            ic.endBatchEdit()
            undo = null
            // отменённое исправление какое-то время не повторяется. Одна отмена слово навсегда не запоминает (⌫ часто
            // жмут не ради отмены), но вторая отмена того же слова выучивает его: клавиатура больше его не исправляет
            if (u.isSnippet) {
                // 12.2.0 beta 70: a snippet taken back is not a mistake of the autocorrect: nothing is learned, and the next space keeps the shortcut
                snippetDeclined = u.originalWord
            } else {
                WordPredictorEngine.rejectCorrection(kb.language, u.originalWord)
                learn("", u.originalWord, WordPredictorEngine.UNDO_BOOST)
            }
            schedulePredictions()
            return
        }
        // при удержании ⌫ (повтор каждые ~55 мс) поле не читаем: лишний запрос к приложению на каждый символ
        val now = SystemClock.uptimeMillis()
        val repeating = now - lastDeleteAt < 250L
        lastDeleteAt = now
        if (!repeating && resumeWordAfterDelete(ic)) return
        autoSpace = false
        tokenHasSymbol = true
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        if (expSelStart >= 0) {
            if (expSelStart != expSelEnd) expect(min(expSelStart, expSelEnd)) else expect(max(0, expSelStart - 1))
        }
        lastTypedChar = null
        if (expSelStart == 0) requestAutoCap()
        schedulePredictions()
    }

    /**
     * «привет,» + ⌫ → «привет» снова набирается: подсказки дополняют это слово, а выбранная подсказка
     * заменяет его целиком. Раньше подсказка приклеивалась к нему: «прив» + «привет» → «привпривет».
     */
    private fun resumeWordAfterDelete(ic: InputConnection): Boolean {
        if (!flags.suggestions || kb.language.composer != Composer.NONE) return false
        val pos = expSelStart
        if (pos < 2 || expSelEnd != pos) return false
        // beta 8: the answer is waited for 40 ms at most (a slow app froze the delete key for up to 965 ms); no answer = a plain delete
        val before = readBeforeBounded(ic, 48, "resumeWordAfterDelete", 40L) ?: return false
        val last = before.lastOrNull() ?: return false
        if (last.isSurrogate() || isWordLetter(last) || last.isDigit()) return false
        val rest = before.dropLast(1)
        val word = WORD_AT_END_RE.find(rest)?.value ?: return false
        // слово целиком: перед ним начало текста или не-буква
        if (rest.length > word.length && isWordLetter(rest[rest.length - word.length - 1])) return false
        val end = pos - 1
        ic.beginBatchEdit()
        ic.deleteSurroundingText(1, 0)
        ic.setComposingRegion(end - word.length, end)
        ic.endBatchEdit()
        composing = word
        composingStart = end - word.length
        rawComposing = ""
        expect(end)
        lastTypedChar = word.last()
        lastCommittedWord = TypingScan.wordBeforeSpaces(rest, rest.length - word.length)
        undo = null
        autoSpace = false
        tokenHasSymbol = false
        schedulePredictions()
        return true
    }

    private fun performEnter(forceNewline: Boolean = false) {
        val ic = currentInputConnection ?: return
        if (ScriptHost.has("enter") && ScriptHost.cancelled("enter")) return
        glideWord = false
        if (Cjk.isCjk(kb.language.composer) && composing.isNotEmpty() && rawComposing.isNotEmpty()) {
            // Enter во время набора вставляет набранное как есть: латиницу пиньиня или кану
            icCommit(ic, Cjk.display(kb.language.composer, rawComposing))
            rawComposing = ""
            schedulePredictions()
            return
        }
        if (composing.isNotEmpty()) {
            // Enter тоже исправляет последнее слово — как пробел: в чатах сообщение уходит по Enter без пробела в конце
            val fix = runCatching { resolveCorrection(composing) }.getOrNull()
            if (fix != null) {
                learn(lastCommittedWord, fix)
                icCommit(ic, fix)
            } else {
                learn(lastCommittedWord, composing)
                ic.finishComposingText()
                composing = ""
                composingStart = -1
            }
        }
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        val info = currentInputEditorInfo
        val action = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val noEnterAction = info != null && (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val customAction = info?.takeIf { it.actionLabel != null }?.actionId
        val actionable = !noEnterAction && (customAction != null ||
            (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED))
        val multiline = ((info?.inputType ?: 0) and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        when {
            // 12.1.0 alpha 33: holding Enter where it sends the message types a new line instead (like holding the send key in Gboard)
            forceNewline -> {
                // alpha 35: an Enter key event triggers the send action again in most chat fields, so a held Enter commits the line break as text
                icCommit(ic, "\n")
                // some fields strip line breaks from committed text: Shift+Enter is the key most of them accept for a new line
                val before = runCatching { ic.getTextBeforeCursor(1, 0) }.getOrNull()
                if (before != null && !before.endsWith("\n")) {
                    val t = SystemClock.uptimeMillis()
                    ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0, KeyEvent.META_SHIFT_ON))
                    ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0, KeyEvent.META_SHIFT_ON))
                    expectUnknown()
                    HoldEnterLog.last += "; the field dropped the line break, sent Shift+Enter"
                }
            }
            actionable -> {
                ic.performEditorAction(customAction ?: action)
                expectUnknown()
            }
            multiline -> icCommit(ic, "\n")
            else -> {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                expectUnknown()
            }
        }
        lastTypedChar = '\n'
        tokenHasSymbol = false
        requestAutoCap()
        schedulePredictions()
    }

    override fun holdEnter() {
        if (kb.panel != ActivePanel.KEYBOARD) { HoldEnterLog.last = "hold seen, but a panel is open (${kb.panel}), ignored"; return }
        val info = currentInputEditorInfo
        val connection = currentInputConnection
        if (info == null || connection == null) { HoldEnterLog.last = "hold seen, but no text field is connected"; return }
        val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val customAction = info.takeIf { it.actionLabel != null }?.actionId
        val realAction = customAction != null || (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED)
        val multiline = (info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        // Search, Go, Next and Previous move around: a held Enter there stays what it was
        val navigation = customAction == null && (action == EditorInfo.IME_ACTION_SEARCH || action == EditorInfo.IME_ACTION_GO ||
            action == EditorInfo.IME_ACTION_NEXT || action == EditorInfo.IME_ACTION_PREVIOUS)
        val facts = "action=$action custom=${customAction != null} noEnterAction=$noEnterAction multiline=$multiline"
        if (noEnterAction) {
            // A multiline editor can advertise Send while reserving a short Enter for a new line: holding sends.
            if (!settings.enterHoldSend) { HoldEnterLog.last = "hold seen ($facts), hold-to-send is off"; return }
            if (!realAction || navigation) { HoldEnterLog.last = "hold seen ($facts), nothing to send, ignored"; return }
            if (ScriptHost.has("enter") && ScriptHost.cancelled("enter")) { HoldEnterLog.last = "hold seen ($facts), a plugin cancelled it"; return }
            connection.performEditorAction(customAction ?: action)
            HoldEnterLog.last = "hold seen ($facts): sent"
            return
        }
        // The short Enter already sends here (an editor action, or a key event in a field without one): holding gives the other choice, a new line.
        if (!settings.enterHoldNewline) { HoldEnterLog.last = "hold seen ($facts), hold-for-new-line is off"; return }
        if (navigation || (!realAction && multiline)) { HoldEnterLog.last = "hold seen ($facts), the short Enter already types a new line here, ignored"; return }
        HoldEnterLog.last = "hold seen ($facts): new line"
        performEnter(forceNewline = true)
    }

    private fun toggleShift() {
        autoShift = false
        val now = SystemClock.uptimeMillis()
        kb.shift = when {
            kb.shift == ShiftState.CAPS_LOCK -> ShiftState.OFF
            now - lastShiftTime < 300L -> ShiftState.CAPS_LOCK
            kb.shift == ShiftState.SINGLE -> ShiftState.OFF
            else -> ShiftState.SINGLE
        }
        lastShiftTime = now
        schedulePredictions()
    }

    /** Следующий включённый язык (или предыдущий при direction < 0). */
    private fun toggleLanguage(direction: Int = 1) {
        val list = Languages.enabled(settings)
        if (list.size < 2) return
        // текущий язык мог остаться от прежнего набора — тогда начинаем с первого, а не прыгаем наугад
        val i = list.indexOf(kb.language).let { if (it < 0) 0 else it }
        setLanguage(list[(i + (if (direction < 0) -1 else 1)).mod(list.size)])
    }

    /**
     * Системная кнопка «Сменить язык» (в панели навигации, в шторке, Ctrl+Пробел) переключает подтип ввода.
     * Подтипов у клавиатуры два, а языков может быть больше, — поэтому листаем свои языки по кругу.
     */
    override fun onCurrentInputMethodSubtypeChanged(newSubtype: android.view.inputmethod.InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        runCatching {
            // ответ на собственное переключение подтипа при смене языка
            if (Subtypes.isOwnSwitch(newSubtype)) return
            Subtypes.noteCurrent(newSubtype)
            val enabled = Languages.enabled(settings)
            val lang = Subtypes.languageOf(newSubtype, enabled, kb.language)
            if (lang != null) {
                if (lang != kb.language) {
                    if (isInputViewShown) HapticsEngine.tick(this, inputView, settings)
                    setLanguage(lang, syncSubtype = false)
                }
                return
            }
            // при выборе клавиатуры из списка подтип тоже «меняется» — язык листаем, только когда она на экране
            if (!isInputViewShown || enabled.size < 2) return
            HapticsEngine.tick(this, inputView, settings)
            toggleLanguage()
        }
    }

    private fun setLanguage(lang: KeyboardLanguage, syncSubtype: Boolean = true) {
        currentInputConnection?.let { ic ->
            if (composing.isNotEmpty()) {
                learn(lastCommittedWord, composing)
                lastCommittedWord = composing
                ic.finishComposingText()
                composing = ""
                composingStart = -1
            }
        }
        rawComposing = ""
        undo = null
        if (kb.language == lang) return
        // смена языка на странице символов не должна уводить на буквы: подтип ввода перезапускает окно
        if (isInputViewShown && kb.symbolsPage != 0) {
            keepSymbolsPageFor = currentInputEditorInfo?.let(::fieldKey) ?: KEEP_PAGE_ANY_FIELD
        }
        kb.language = lang
        if (!lang.hasCase && kb.shift == ShiftState.SINGLE) kb.shift = ShiftState.OFF
        WordPredictorEngine.prepare(this, lang)
        Cjk.prepare(this, lang)
        // проверка правописания в приложении следует за подтипом — переключаем его вместе с языком
        if (syncSubtype) Subtypes.switchTo(this, lang)
        dataPrefs().edit().putString("last_language", lang.id).apply()
        schedulePredictions()
        ScriptHost.emit("language", lang.id)
    }

    // ------------------------------------------------------------------ KeyboardActions

    override fun keyDown(key: KeyModel) {
        if (kb.voiceBar == VoiceBarPhase.DONE || kb.voiceBar == VoiceBarPhase.READY) voiceBarClose()
        if (Diag.timing) Diag.keyPressed()
        val special = key.type == KeyType.SPACE || key.type == KeyType.ENTER ||
            key.type == KeyType.BACKSPACE || key.type == KeyType.SHIFT
        // a theme may give a key group its own sound: the usual one is then muted for this press
        val own = if (settings.soundEnabled) ThemeSound.skin?.styleFor(key.type, key.label)?.sound else null
        // a sound or vibration the person gave this key wins over the theme and the usual ones
        val fxId = KeyArt.id(key)
        val mySound = settings.soundEnabled && KeySoundFx.hasSound(fxId)
        val myVibe = if (settings.hapticsEnabled) KeySoundFx.vibes[fxId] else null
        var fx = settings
        if (own != null || mySound) fx = fx.copy(soundEnabled = false)
        if (myVibe != null) fx = fx.copy(hapticsEnabled = false)
        HapticsEngine.keyPress(this, inputView, fx, special, key.label.lowercase())
        if (mySound) KeySoundFx.play(fxId, settings.soundVolume)
        else if (own != null) ThemeSound.play(this, own, special, settings.soundVolume)
        if (myVibe != null) KeySoundFx.buzz(this, myVibe)
        // only real typing lights the glow: ?123, emoji, language, shift and the panel buttons do not
        if (settings.typingGlow && (key.type == KeyType.CHARACTER || key.type == KeyType.SPACE ||
                key.type == KeyType.BACKSPACE || key.type == KeyType.ENTER)) TypingGlow.press()
        if (settings.typingStats && !flags.isPassword && !privateNow &&
            (key.type == KeyType.CHARACTER || key.type == KeyType.SPACE || key.type == KeyType.ENTER)
        ) TypingHistory.press(this)
        if (ScriptHost.has("press") && !flags.isPassword) {
            ScriptHost.emit("press", mapOf("label" to KeyboardGeometry.nameOf(key), "type" to key.type.name.lowercase()))
        }
        // "typing": скорость набора и стирания без самих букв (для мода, который реагирует на темп печати)
        if (ScriptHost.has("typing") && !flags.isPassword && !privateNow) {
            val kind = when (key.type) {
                KeyType.SPACE -> "space"
                KeyType.ENTER -> "enter"
                KeyType.BACKSPACE -> "backspace"
                KeyType.SHIFT -> "shift"
                KeyType.CHARACTER -> "letter"
                else -> "other"
            }
            val s = typingStats.press(kind, android.os.SystemClock.uptimeMillis())
            ScriptHost.emit(
                "typing",
                mapOf("kind" to s.kind, "cps" to s.cps.toDouble(), "backspaceCps" to s.backspaceCps.toDouble(), "burst" to s.burst, "gapMs" to s.gapMs.toDouble())
            )
        }
    }

    override fun keyUp() = HapticsEngine.release(this, settings)

    override fun keyTick() = HapticsEngine.tick(this, inputView, settings)

    override fun commitKey(key: KeyModel, text: String) {
        deletedText = null
        clearAiUndo()
        // ошибка в обработке одного нажатия (поле ввода, словарь, мод) не должна ронять всю клавиатуру
        val t0 = if (Diag.timing) System.nanoTime() else 0L
        try {
            commitKeySafe(key, text)
        } catch (e: RuntimeException) {
            android.util.Log.e("ExpressiveKeyboard", "key ${key.type} failed", e)
            recoverInputState()
        } finally {
            if (t0 != 0L) Diag.keyHandled(System.nanoTime() - t0)
        }
    }

    /** После сбоя — забыть, что набиралось: следующее нажатие начнётся с чистого состояния. */
    private fun recoverInputState() {
        runCatching { currentInputConnection?.finishComposingText() }
        composing = ""
        composingStart = -1
        rawComposing = ""
        undo = null
        autoSpace = false
        tapWord = null
        expectUnknown()
        runCatching { schedulePredictions() }
    }

    private fun commitKeySafe(key: KeyModel, text: String) {
        // любое нажатие меняет текст — слово под курсором и его границы больше не верны
        tapWord = null
        if (kb.fieldEmpty && panelInput == null && (key.type == KeyType.CHARACTER || key.type == KeyType.SPACE)) kb.fieldEmpty = false
        if (kb.clipOffer != null && key.type in OFFER_BREAKERS && panelInput == null) {
            // typing hides the offers but does not lose them: an empty field or a new field brings them back (reofferParked)
            kb.clipOffer = null
        }
        when (key.type) {
            KeyType.CHARACTER -> {
                // клавиша-команда: встроенная («@key/home» из своего макета) или из раскладки плагина
                key.action?.let { a ->
                    if (a.startsWith(FullLayouts.BUILTIN)) {
                        scriptKey(a.removePrefix(FullLayouts.BUILTIN))
                        return
                    }
                    if (ScriptHost.runCommand(a)) return
                }
                val typingShift = kb.shift
                shiftBeforeKey = typingShift
                val pi = panelInput
                val typed = if (pi == null && ScriptHost.has("key") && !flags.isPassword) {
                    ScriptHost.filterKey(text) ?: return
                } else text
                if (typingShift == ShiftState.SINGLE && typed.any { isWordLetter(it) || it.isDigit() }) kb.shift = ShiftState.OFF
                if (pi != null) {
                    if (kb.panel == ActivePanel.TRANSLATE) {
                        val c = translatorCursor()
                        when {
                            kb.language.id == "my" -> {
                                val e = MyanmarInput.edit(pi.substring(0, c), text, settings.myanmarVisual, myanmarPending)
                                myanmarPending = e.pending
                                translatorReplace(c - e.delete, c, e.insert)
                            }
                            text == "-" && c > 0 && pi[c - 1] == '-' && settings.dashMerge -> translatorReplace(c - 1, c, "—")
                            else -> translatorInsert(text)
                        }
                    } else panelInput = if (kb.language.id == "my") {
                        val e = MyanmarInput.edit(pi, text, settings.myanmarVisual, myanmarPending)
                        myanmarPending = e.pending
                        pi.dropLast(e.delete) + e.insert
                    } else if (text == "-" && pi.endsWith('-') && settings.dashMerge) pi.dropLast(1) + "—" else pi + text
                } else {
                    if (typed.isNotEmpty() && (kb.language.id != "my" || !typeMyanmar(typed))) {
                        // 12.0.0 beta (opt-in): counts and finger offsets per key, never the text; nothing in password fields or incognito
                        if (BetaPrefs.keyHeatmap && !flags.isPassword && !privateNow && typed.length == 1) {
                            KeyAccuracyStore.press(this, typed.lowercase(), pendingTouch?.dx, pendingTouch?.dy)
                        }
                        // beta 69: with a text style on, the letters are typed in that style (not in password fields)
                        val styled = kb.textStyle?.let { if (flags.isPassword) null else TextStyles.typed(it, typed) }
                        if (styled != null) typeStyled(styled) else typeCharacter(typographic(typed), pendingTouch, typingShift)
                    }
                }
                pendingTouch = null
                if (kb.symbolsPage != 0 && (text == "'" || text == "’")) kb.symbolsPage = 0
            }
            KeyType.SHIFT -> toggleShift()
            KeyType.BACKSPACE -> {
                if (BetaPrefs.keyHeatmap && !flags.isPassword && !privateNow) KeyAccuracyStore.backspace()
                if (text == DELETE_WORD) deleteWord() else deleteBackward()
            }
            KeyType.MODE_SYMBOLS -> {
                kb.symbolsPage = if (kb.symbolsPage == 0) 1 else 0
                if (kb.shift == ShiftState.SINGLE && kb.symbolsPage != 0) kb.shift = ShiftState.OFF
            }
            KeyType.SYMBOLS_PAGE -> kb.symbolsPage = if (kb.symbolsPage == 1) 2 else 1
            // нажатие — следующий язык, удержание — выбор из списка (text = код языка)
            KeyType.GLOBE -> {
                // на странице символов смена языка возвращает к буквам нового языка
                if (kb.symbolsPage != 0) kb.symbolsPage = 0
                Languages.enabled(settings).firstOrNull { it.label == text }?.let { setLanguage(it) } ?: toggleLanguage()
            }
            KeyType.STICKERS -> togglePanel(ActivePanel.EMOJI)
            KeyType.SPACE -> panelInput?.let { panelSpace(it) } ?: typeSpace()
            KeyType.ENTER -> when {
                kb.panel == ActivePanel.EMOJI_SEARCH -> kb.panel = ActivePanel.EMOJI
                kb.panel == ActivePanel.GIF_SEARCH -> kb.panel = ActivePanel.GIF
                kb.panel == ActivePanel.TRANSLATE && kb.translatorResult.isNotBlank() -> insertTranslation()
                kb.panel == ActivePanel.AI_PROMPT -> aiTool("send")
                kb.panel == ActivePanel.SCRIPT_INPUT -> scriptPromptDone(true)
                else -> performEnter()
            }
            KeyType.SPACER -> Unit
        }
    }

    /** Сколько букв ေ и ြ ждут следующую согласную. */
    private var myanmarPending = 0

    /** true — буква уже вставлена с перестановкой; false — вставлять как обычно. */
    private fun typeMyanmar(text: String): Boolean {
        val ic = currentInputConnection ?: return false
        val before = ic.timedBefore(16, "typeMyanmar")?.toString().orEmpty()
        val e = MyanmarInput.edit(before, text, settings.myanmarVisual, myanmarPending)
        myanmarPending = e.pending
        if (e.delete == 0) return false
        ic.beginBatchEdit()
        finishComposing(ic)
        icDeleteBefore(ic, e.delete)
        icCommit(ic, e.insert)
        ic.endBatchEdit()
        schedulePredictions()
        return true
    }

    override fun keyTouch(fx: Float, fy: Float) {
        pendingTouch = KeyTouch(fx, fy)
    }

    override fun swipeSpace(direction: Int) {
        if (kb.panel == ActivePanel.TRANSLATE) {
            spaceCursor(direction)
            return
        }
        // язык меняет только свайп, который для этого выбран в настройках; остальные жесты — курсор
        when (settings.spaceSwipe) {
            "LANGUAGE", "BOTH" -> toggleLanguage(direction)
            "CURSOR" -> if (panelInput == null) moveCursor(direction)
        }
    }

    override fun spaceCursor(direction: Int) {
        if (kb.panel == ActivePanel.TRANSLATE) {
            val text = kb.translatorInput
            val cursor = translatorCursor()
            val boundaries = android.icu.text.BreakIterator.getCharacterInstance().apply { setText(text) }
            val next = if (direction > 0) boundaries.following(cursor) else boundaries.preceding(cursor)
            if (next != android.icu.text.BreakIterator.DONE) {
                setTranslatorCursor(next)
                keyTick()
            }
        } else if (panelInput == null) moveCursor(direction)
    }

    private fun finishComposing(ic: InputConnection) {
        if (composing.isEmpty()) return
        learn(lastCommittedWord, composing)
        ic.finishComposingText()
        composing = ""
        composingStart = -1
    }

    private fun moveCursor(direction: Int) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        expectUnknown()
        sendDownUpKeyEvents(if (direction > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
        HapticsEngine.cursorTick(this, inputView, settings, false)
        schedulePredictions()
    }

    override fun spaceCursorLine(direction: Int) {
        if (kb.panel == ActivePanel.TRANSLATE || panelInput != null) return
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        expectUnknown()
        sendDownUpKeyEvents(if (direction > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP)
        HapticsEngine.cursorTick(this, inputView, settings, true)
        schedulePredictions()
    }

    override fun spaceSwipeLanguage(direction: Int) {
        if (kb.panel == ActivePanel.TRANSLATE) return
        toggleLanguage(direction)
    }

    private fun deleteWord() {
        if (kb.panel == ActivePanel.TRANSLATE) {
            val t = kb.translatorInput
            val c = translatorCursor()
            if (c > 0) {
                val n = TypingScan.tailTokenLength(t, c.coerceAtMost(t.length)).takeIf { it > 0 } ?: 1
                kb.translatorCursor = (c - n).coerceAtLeast(0)
                panelInput = t.removeRange(c - n, c)
            }
            return
        }
        panelInput?.let { t ->
            if (t.isNotEmpty()) panelInput = t.trimEnd().substringBeforeLast(' ', "").let { if (it.isEmpty()) "" else "$it " }
            return
        }
        val ic = currentInputConnection ?: return
        lastActionWasSpace = false
        undo = null
        autoSpace = false
        if (composing.isNotEmpty()) {
            icCommit(ic, "")
            rawComposing = ""
            schedulePredictions()
            return
        }
        if (!ic.getSelectedText(0).isNullOrEmpty()) {
            ic.commitText("", 1)
            expectUnknown()
            schedulePredictions()
            return
        }
        val before = ic.timedBefore(64, "deleteWord")?.toString().orEmpty()
        if (before.isEmpty()) return
        val n = TypingScan.tailTokenLength(before).takeIf { it > 0 } ?: 1
        icDeleteBefore(ic, n)
        if (expSelStart == 0 || before.length == n) requestAutoCap()
        schedulePredictions()
    }

    // ------------------------------------------------------------------ выделение свайпом по ⌫

    /** Где стоял курсор, когда начался свайп по ⌫ (-1 — свайпа нет), и текст перед ним. */
    private var swipeAnchor = -1
    private var swipeBefore = ""
    /** Только что стёртый кусок (свайп по ⌫, выделение): в подсказках — «↶ …», как в Gboard. */
    private var deletedText: String? = null
    private var swipeLength = 0
    private var swipeWords = 0
    /** Выделение было ещё до свайпа — стираем его целиком, слова не считаем. */
    private var swipeHadSelection = false

    override fun backspaceSelect(words: Int) {
        swipeWords = words
        if (panelInput != null) return
        val ic = currentInputConnection ?: return
        if (swipeAnchor < 0) {
            finishComposing(ic)
            rawComposing = ""
            undo = null
            autoSpace = false
            lastActionWasSpace = false
            swipeHadSelection = !runCatching { ic.getSelectedText(0) }.getOrNull().isNullOrEmpty()
            if (swipeHadSelection) {
                swipeAnchor = 0
                return
            }
            val known = if (expSelStart >= 0 && expSelStart == expSelEnd) expSelStart else -1
            swipeAnchor = if (known >= 0) known else runCatching {
                ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)?.let { it.startOffset + it.selectionEnd }
            }.getOrNull() ?: -1
            if (swipeAnchor < 0) return
            swipeBefore = runCatching { ic.timedBefore(2000, "backspaceSelect")?.toString() }.getOrNull().orEmpty()
            swipeLength = 0
        }
        if (swipeHadSelection) return
        // границы слов — как у стирания слова: слово вместе с пробелами после него
        var len = 0
        repeat(words) {
            val restEnd = swipeBefore.length - len
            if (restEnd <= 0) return@repeat
            len += TypingScan.tailTokenLength(swipeBefore, restEnd).takeIf { it > 0 } ?: 1
        }
        if (len == swipeLength) return
        swipeLength = len
        val start = swipeAnchor - len
        ic.setSelection(start, swipeAnchor)
        expSelStart = start
        expSelEnd = swipeAnchor
    }

    override fun backspaceSelectDone(delete: Boolean) {
        val anchor = swipeAnchor
        val len = swipeLength
        val hadSelection = swipeHadSelection
        val before = swipeBefore
        swipeAnchor = -1
        swipeBefore = ""
        swipeLength = 0
        swipeHadSelection = false
        panelInput?.let {
            if (delete) repeat(swipeWords) { deleteWord() }
            return
        }
        val ic = currentInputConnection ?: return
        if (hadSelection) {
            if (delete) {
                deletedText = runCatching { ic.getSelectedText(0)?.toString() }.getOrNull()?.takeIf { it.isNotEmpty() }
                ic.commitText("", 1)
                expectUnknown()
                schedulePredictions()
            }
            return
        }
        if (anchor < 0) {
            // поле не сказало, где курсор: стираем по словам, как раньше
            if (delete) repeat(swipeWords) { deleteWord() }
            return
        }
        if (delete && len > 0) deletedText = before.takeLast(len).takeIf { it.isNotBlank() }
        ic.beginBatchEdit()
        ic.setSelection(anchor, anchor)
        if (delete && len > 0) ic.deleteSurroundingText(len, 0)
        ic.endBatchEdit()
        expect(if (delete) anchor - len else anchor)
        if (delete && len > 0) {
            HapticsEngine.tick(this, inputView, settings)
            if (anchor - len == 0) requestAutoCap()
        }
        schedulePredictions()
    }

    override fun pickSuggestion(chip: SuggestionChipModel) {
        if (chip.isEmpty) return
        if (chip.isCalculation) {
            val result = editorCalculation() ?: editorConversion()
            if (result == chip.commitWord) {
                HapticsEngine.keyPress(this, inputView, settings, false)
                // a unit answer ("= 3.1 mi") goes after the text with a space; the calculator's answer goes right after "="
                commitText(if (result.startsWith("= ")) " $result" else result)
            }
            return
        }
        if (chip.commitWord == RESTORE_DELETED) {
            val d = deletedText
            deletedText = null
            val ic = currentInputConnection
            if (d != null && ic != null) {
                HapticsEngine.keyPress(this, inputView, settings, false)
                ic.commitText(d, 1)
                expectUnknown()
            }
            schedulePredictions()
            return
        }
        deletedText = null
        // подсказки, которые показал мод со своим обработчиком: выбор достаётся ему
        val pick = scriptPick
        if (pick != null && kb.suggestions === scriptPickRow) {
            HapticsEngine.keyPress(this, inputView, settings, false)
            pick(chip.commitWord, kb.suggestions.indexOf(chip).let { listOf(1, 0, 2).getOrElse(it) { it } })
            return
        }
        if (ScriptHost.has("pick") && !flags.isPassword && ScriptHost.cancelled("pick", mapOf("word" to chip.commitWord))) return
        HapticsEngine.keyPress(this, inputView, settings, false)
        // подсказка в переводчике заменяет слово под курсором (не только последнее)
        if (kb.panel == ActivePanel.TRANSLATE) {
            val t = kb.translatorInput
            val at = panelWordAt(t, translatorCursor())
            panelUndo = null
            if (at == null) {
                translatorInsert(chip.commitWord + " ")
            } else {
                val rest = t.substring(at.end)
                val nextChar = rest.firstOrNull()
                // после слова: пробел только если дальше идёт новое слово, а не знак препинания
                val sep = when {
                    nextChar == null -> " "
                    nextChar.isWhitespace() -> ""
                    nextChar in ".,!?;:…)]}\"'»" -> ""
                    else -> " "
                }
                val word = chip.commitWord
                val next = t.substring(0, at.start) + word + sep + rest
                // курсор встаёт после слова (и пробела), чтобы можно было печатать дальше
                val advance = when {
                    sep.isNotEmpty() -> sep.length
                    nextChar != null && nextChar.isWhitespace() -> 1
                    else -> 0
                }
                kb.translatorCursor = at.start + word.length + advance
                panelInput = next
            }
            return
        }
        val ic = currentInputConnection ?: return
        glideWord = false
        if (chip.isEmoji) {
            // 12.1.0 beta 40: the emoji goes after the word, it does not replace it
            EmojiRecents.add(this, chip.commitWord)
            val glue = composing.isEmpty() && ic.getTextBeforeCursor(1, 0)?.lastOrNull()?.let { isWordLetter(it) || it.isDigit() } == true
            icCommit(ic, (if (glue) " " else "") + chip.commitWord + " ")
            undo = null
            autoSpace = true
            lastActionWasSpace = false
            if (kb.shift == ShiftState.SINGLE) kb.shift = ShiftState.OFF
            schedulePredictions()
            return
        }
        val tw = tapWord
        if (tw != null && composing.isEmpty() && !chip.isUndo) {
            replaceTapWord(ic, tw, chip)
            return
        }
        val u = undo
        if (chip.isUndo && u != null) {
            ic.beginBatchEdit()
            icDeleteBefore(ic, u.committedText.length)
            icCommit(ic, u.originalWord + " ")
            ic.endBatchEdit()
            if (!u.isSnippet) {
                WordPredictorEngine.rejectCorrection(kb.language, u.originalWord)
                learn("", u.originalWord, WordPredictorEngine.LEARNED_TYPO)
            }
            lastCommittedWord = u.originalWord
        } else {
            var word = chip.commitWord
            // «оставить как есть» — это слово больше не исправлять
            if (chip.isKeepExact && composing.isNotEmpty() && word == composing) WordPredictorEngine.rejectCorrection(kb.language, word)
            if (composing.isEmpty() && kb.shift != ShiftState.OFF) word = word.replaceFirstChar { it.uppercase() }
            // курсор стоит вплотную к слову (его переставили) — следующее слово не должно к нему приклеиться
            // 12.1.0 alpha 22: the question blocked the main thread (14 ms on average, 64 ms at most in an alpha 21 report). It is not asked when the
            // keyboard knows what stands before the cursor: a space it put there or that was just typed (both are forgotten when the cursor moves),
            // or the start of the field. Any doubt is the old question. Switch: BetaPrefs.fieldWaitsOffMain
            val knownNoGlue = BetaPrefs.fieldWaitsOffMain && (autoSpace || lastActionWasSpace || selectionStart() == 0)
            val glue = composing.isEmpty() && !knownNoGlue && ic.timedBefore(1, "pickSuggestion")?.lastOrNull()?.let { isWordLetter(it) || it.isDigit() } == true
            // 12.2.0 beta 63: a snippet with {cursor} gets no trailing space and the cursor walks back to the marker
            icCommit(ic, (if (glue) " " else "") + (if (chip.cursorBack >= 0) word else "$word "))
            charBeforeAutoSpace = word.lastOrNull()
            if (chip.isSnippet) {
                // the person's own text: not learned as a word
                lastCommittedWord = ""
                if (chip.cursorBack > 0) {
                    expectUnknown()
                    repeat(chip.cursorBack) { sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT) }
                }
            } else {
                // выбранная подсказка — сигнал сильнее, чем просто набранное слово
                learn(lastCommittedWord, word, if (chip.isKeepExact) WordPredictorEngine.LEARNED_TYPO else 2)
                lastCommittedWord = word
            }
        }
        undo = null
        autoSpace = chip.cursorBack < 0
        lastActionWasSpace = false
        if (kb.shift == ShiftState.SINGLE) kb.shift = ShiftState.OFF
        schedulePredictions()
    }

    override fun commitText(text: String) {
        deletedText = null
        val ic = currentInputConnection ?: return
        // набор пиньинем/ромадзи сначала превращается в иероглифы/кану, а не уходит латиницей
        if (Cjk.isCjk(kb.language.composer) && composing.isNotEmpty() && rawComposing.isNotEmpty()) commitCjk(ic, 0, all = true)
        val word = composing
        if (word.isNotEmpty()) {
            learn(lastCommittedWord, word)
            lastCommittedWord = word
        }
        icCommit(ic, word + text)
        tokenHasSymbol = true
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        schedulePredictions()
    }

    override fun commitEmoji(emoji: String) {
        deletedText = null
        HapticsEngine.keyPress(this, inputView, settings, false)
        EmojiRecents.add(this, emoji)
        commitText(emoji)
        // как в Gboard: выбрали эмодзи — сразу вернулись к буквам, не закрывая панель вручную
        if (settings.emojiReturnToKeyboard && (kb.panel == ActivePanel.EMOJI || kb.panel == ActivePanel.EMOJI_SEARCH)) {
            kb.panel = ActivePanel.KEYBOARD
            kb.emojiQuery = ""
            kb.toolbarOpen = false
        }
    }

    override fun headerMenu() {
        HapticsEngine.keyPress(this, inputView, settings, false)
        if (kb.panel != ActivePanel.KEYBOARD) {
            if (kb.panel == ActivePanel.VOICE) voice.stop()
            val wasTranslate = kb.panel == ActivePanel.TRANSLATE
            kb.panel = ActivePanel.KEYBOARD
            kb.toolbarOpen = false
            if (wasTranslate) schedulePredictions()
        } else if (settings.pinnedTools) {
            // панель функций закреплена над подсказками: повторное нажатие убирает её,
            // а не открывает вторую такую же строку ниже
            KeyboardPrefs.edit(this) { putBoolean("pinned_tools", false) }
            kb.toolbarOpen = false
            if (kb.fieldEmpty) kb.toolsDismissed = true
        } else if (kb.toolbarOpen || (kb.fieldEmpty && !kb.toolsDismissed)) {
            // панель открыта сама (поле пустое) или вручную — убираем, на пустом поле остаются подсказки
            kb.toolbarOpen = false
            if (kb.fieldEmpty) kb.toolsDismissed = true
        } else kb.toolbarOpen = true
    }

    override fun togglePanel(panel: ActivePanel) {
        HapticsEngine.keyPress(this, inputView, settings, false)
        val old = kb.panel
        if (panel == ActivePanel.VOICE && old != ActivePanel.VOICE && VoiceBarStyle.isOn(this)) {
            if (kb.voiceBar != VoiceBarPhase.OFF) voiceBarClose() else voiceBarOpen(false)
            return
        }
        voiceBarClose()
        val next = if (old == panel) ActivePanel.KEYBOARD else panel
        if (old == ActivePanel.VOICE && next != ActivePanel.VOICE) voice.stop()
        if (next == ActivePanel.EMOJI || next == ActivePanel.EMOJI_SEARCH) EmojiCatalog.warmUp(this, now = true)
        if (next == ActivePanel.EMOJI_SEARCH) {
            kb.emojiQuery = ""
            kb.symbolsPage = 0
        }
        if (next == ActivePanel.GIF_SEARCH) {
            kb.gifQuery = ""
            kb.symbolsPage = 0
        }
        if (next == ActivePanel.AI_PROMPT) {
            kb.aiPrompt = ""
            kb.symbolsPage = 0
        }
        kb.panel = next
        // 12.0.0 beta 6: the clipboard panel opens first; reading the system clipboard (a slow call on some phones) follows a moment later
        if (next == ActivePanel.CLIPBOARD) android.os.Handler(android.os.Looper.getMainLooper()).post { syncClipboard() }
        if (next == ActivePanel.KEYBOARD) kb.toolbarOpen = false
        if (next == ActivePanel.VOICE) {
            kb.rambler = false
            // a voice app picked in the panel starts only when the mic is tapped, so the panel (and the picker) stays reachable
            if (settings.voiceMethod == "auto") voice.start(kb.language)
        }
        // подсказки переводчика или обычного поля — по тому, куда теперь печатаем
        if (next == ActivePanel.TRANSLATE || old == ActivePanel.TRANSLATE) schedulePredictions()
    }

    override fun toggleVoice() {
        HapticsEngine.keyPress(this, inputView, settings, true)
        if (voice.listening) { voice.stop(); return }
        if (settings.voiceMethod != "auto" && launchChosenVoice(settings.voiceMethod)) return
        voice.start(kb.language, kb.rambler)
    }

    /**
     * 12.2.0 beta 71: the voice typing app chosen in the voice panel. "ime:<id>" switches to that keyboard's voice mode,
     * "app:<package>" opens that app's speech window. false = it could not be started: the built-in recognition runs instead.
     */
    private fun launchChosenVoice(method: String): Boolean {
        val ok = when {
            method.startsWith("app:") -> runCatching {
                val pkg = method.removePrefix("app:")
                VoiceBridge.launch(this, kb.language.locale, pkg).also { if (it) kb.panel = ActivePanel.KEYBOARD }
            }.getOrDefault(false)
            method.startsWith("ime:") -> runCatching {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                val id = method.removePrefix("ime:")
                val ime = imm.enabledInputMethodList.firstOrNull { it.id == id }
                val sub = ime?.let { m -> imm.getEnabledInputMethodSubtypeList(m, true).firstOrNull { it.mode == "voice" } }
                if (ime != null && sub != null && Build.VERSION.SDK_INT >= 28) {
                    switchInputMethod(ime.id, sub)
                    true
                } else false
            }.getOrDefault(false)
            else -> false
        }
        if (!ok) Toast.makeText(this, tr("Выбранное приложение не открылось, работает встроенное распознавание"), Toast.LENGTH_SHORT).show()
        return ok
    }

    override fun rambler() {
        HapticsEngine.tick(this, inputView, settings)
        val s = settings
        val keys = AiKeys.of(s)
        if (VoiceBarStyle.isOn(this)) {
            voiceBarOpen(true)
            return
        }
        if (kb.panel == ActivePanel.VOICE) voice.stop()
        kb.rambler = true
        kb.panel = ActivePanel.VOICE
        kb.toolbarOpen = false
        voice.start(kb.language, rambler = true)
    }

    override fun openSettings() {
        runCatching {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun requestMicPermission() {
        MicPermissionPrompt.pending = true
        runCatching {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Распознавание через окно другого приложения; текст вставится, когда поле снова получит фокус. */
    private fun launchVoiceWindow(): Boolean {
        if (!VoiceBridge.available(this)) return false
        if (!VoiceBridge.launch(this, kb.language.locale)) return false
        voiceBarClose()
        kb.panel = ActivePanel.KEYBOARD
        return true
    }

    /** Текст из окна распознавания, если он пришёл, пока поле было без фокуса. */
    private fun commitPendingVoice() {
        val text = VoiceBridge.take() ?: return
        runCatching { commitVoice(text) }
    }

    /**
     * Распознанная фраза: в начале предложения — с заглавной (сервис часто отдаёт всё строчными),
     * вплотную к слову — через пробел, чтобы не склеилась с ним.
     */
    private fun commitVoice(text: String) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        var t = text.trim()
        if (t.isEmpty()) return
        // мод может заменить распознанное (строка) или не вставлять его (false)
        if (ScriptHost.has("voice")) for (r in ScriptHost.emit("voice", mapOf("text" to t))) {
            if (r == false) return
            if (r is String) t = r.trim()
        }
        if (t.isEmpty()) return
        if (kb.shift != ShiftState.OFF && kb.language.hasCase) t = t.replaceFirstChar { it.uppercase() }
        val before = runCatching { ic.timedBefore(1, "commitVoice") }.getOrNull()?.lastOrNull()
        if (before != null && !before.isWhitespace() && before !in "([{«\"'„“") t = " $t"
        commitText("$t ")
        if (kb.shift == ShiftState.SINGLE) kb.shift = ShiftState.OFF
        // with the listening bar the whole session is cleaned once, at the end
        if (kb.voiceBar == VoiceBarPhase.LISTENING) {
            kb.voiceSaid += "$t "
            kb.voiceShown = kb.voiceSaid
        } else cleanVoice("$t ")
    }

    /**
     * Чистая диктовка, как Rambler в Pixel: фраза сразу в поле, а ИИ в фоне убирает «э-э», повторы и оговорки и
     * расставляет знаки. Заменяем, только если фраза всё ещё стоит прямо перед курсором (её не успели изменить).
     */
    private fun cleanVoice(committed: String) {
        val s = settings
        // в Rambler чистим всегда, даже короткие фразы и с выключенной очисткой диктовки
        val rambler = kb.rambler
        if ((!s.aiVoiceCleanup && !rambler) || flags.isPassword || committed.trim().split(' ').size < (if (rambler) 2 else 3)) return
        val keys = AiKeys.of(s)
        val llm = AiFix.hasLlm(keys)
        val langId = kb.language.id.substringBefore('-')
        serviceScope.launch {
            // без ключа ИИ — локальная очистка (слова-паразиты, повторы), без сети
            val clean = if (llm) AiFix.run(this@ComposeKeyboardService, committed.trim(), keys, langId, AiTask.DICTATION)
                .getOrNull()?.first?.trim()?.takeIf { it.isNotEmpty() } ?: return@launch
            else LocalSpeechClean.clean(committed, langId).takeIf { it.isNotEmpty() } ?: return@launch
            val ic = currentInputConnection ?: return@launch
            val lead = committed.takeWhile { it == ' ' }
            val out = lead + clean + " "
            if (out == committed) return@launch
            val b = runCatching { ic.timedBefore(committed.length, "cleanVoice")?.toString() }.getOrNull()
            if (b != committed || composing.isNotEmpty()) return@launch
            ic.beginBatchEdit()
            ic.deleteSurroundingText(committed.length, 0)
            ic.commitText(out, 1)
            ic.endBatchEdit()
            expectUnknown()
        }
    }

    // ---- 12.2.1 beta 25: the listening bar (VoiceBar.kt) ----

    private var voiceSession = 0
    private var voiceJob: kotlinx.coroutines.Job? = null

    private fun voiceBarOpen(rambler: Boolean) {
        voiceBarClose()
        if (kb.panel == ActivePanel.VOICE) voice.stop()
        kb.panel = ActivePanel.KEYBOARD
        kb.toolbarOpen = false
        kb.rambler = rambler
        kb.voiceSaid = ""
        kb.voiceShown = ""
        kb.voiceTone = "said"
        kb.voiceNote = ""
        currentInputConnection?.let { finishComposing(it) }
        ScriptHost.voiceBusy = true
        // a third party voice app starts only from the mic button, so the user can still change the app first
        if (!rambler && settings.voiceMethod != "auto") kb.voiceBar = VoiceBarPhase.READY else voiceBarListen()
    }

    private fun voiceBarListen() {
        kb.voiceNote = ""
        kb.voiceBar = VoiceBarPhase.LISTENING
        voice.start(kb.language, kb.rambler)
        if (kb.voiceBar == VoiceBarPhase.LISTENING && !voice.listening) {
            kb.voiceNote = voice.status
            kb.voiceBar = VoiceBarPhase.READY
        }
    }

    private fun voiceBarClose() {
        if (kb.voiceBar == VoiceBarPhase.OFF) return
        voiceSession++
        voiceJob?.cancel()
        kb.voiceBar = VoiceBarPhase.OFF
        kb.rambler = false
        voice.stop()
        ScriptHost.voiceBusy = false
    }

    private fun voiceBarEnd() {
        if (kb.voiceBar != VoiceBarPhase.LISTENING) return
        voiceSession++
        when {
            kb.voiceSaid.isBlank() -> {
                kb.voiceNote = voice.status
                kb.voiceBar = VoiceBarPhase.READY
            }
            !flags.isPassword && (settings.aiVoiceCleanup || kb.rambler) -> voiceBarRewrite("clean")
            else -> kb.voiceBar = VoiceBarPhase.DONE
        }
    }

    /** Replaces the dictated text, only while it still stands right before the cursor. */
    private fun voiceBarSwap(new: String): Boolean {
        val old = kb.voiceShown
        if (new == old) return true
        val ic = currentInputConnection ?: return false
        val before = runCatching { ic.timedBefore(old.length, "voiceBar")?.toString() }.getOrNull()
        if (before != old || composing.isNotEmpty()) {
            kb.voiceNote = uiL("The text changed, left as it is", "Текст изменили, оставляю как есть")
            return false
        }
        ic.beginBatchEdit()
        ic.deleteSurroundingText(old.length, 0)
        if (new.isNotEmpty()) ic.commitText(new, 1)
        ic.endBatchEdit()
        expectUnknown()
        kb.voiceShown = new
        return true
    }

    private fun voiceBarRewrite(tone: String) {
        voiceJob?.cancel()
        kb.voiceNote = ""
        if (tone == "said") {
            if (voiceBarSwap(kb.voiceSaid)) kb.voiceTone = "said"
            kb.voiceBar = VoiceBarPhase.DONE
            return
        }
        val keys = AiKeys.of(settings)
        val llm = AiFix.hasLlm(keys)
        if (flags.isPassword || (!llm && tone != "clean")) {
            kb.voiceNote = uiL("Needs an AI key (AI settings)", "Нужен ключ ИИ (настройки «ИИ»)")
            kb.voiceBar = VoiceBarPhase.DONE
            return
        }
        val said = kb.voiceSaid
        val lang = kb.language.id.substringBefore('-')
        val task = when (tone) { "formal" -> AiTask.PROFESSIONAL; "short" -> AiTask.CONCISE; else -> AiTask.DICTATION }
        val session = voiceSession
        kb.voiceBar = VoiceBarPhase.CLEANING
        voiceJob = serviceScope.launch {
            val out = if (llm) AiFix.run(this@ComposeKeyboardService, said.trim(), keys, lang, task).getOrNull()?.first?.trim()
            else LocalSpeechClean.clean(said, lang).trim()
            if (session != voiceSession) return@launch
            if (out.isNullOrEmpty()) kb.voiceNote = uiL("AI did not answer, kept your words", "ИИ не ответил, оставил ваши слова")
            else if (voiceBarSwap(said.takeWhile { it == ' ' } + out + " ")) kb.voiceTone = tone
            kb.voiceBar = VoiceBarPhase.DONE
        }
    }

    override fun voiceBarMain() {
        HapticsEngine.keyPress(this, inputView, settings, true)
        when (kb.voiceBar) {
            VoiceBarPhase.READY -> {
                voice.refreshPermission()
                val method = settings.voiceMethod
                if (!kb.rambler && method != "auto" && launchChosenVoice(method)) voiceBarClose()
                else if (!voice.permissionGranted) requestMicPermission()
                else voiceBarListen()
            }
            VoiceBarPhase.LISTENING -> {
                voice.finish()
                // some recognizers never answer after stopListening
                val session = voiceSession
                serviceScope.launch {
                    kotlinx.coroutines.delay(3000)
                    if (session == voiceSession && kb.voiceBar == VoiceBarPhase.LISTENING) {
                        voice.stop()
                        voiceBarEnd()
                    }
                }
            }
            else -> voiceBarClose()
        }
    }

    override fun voiceBarCancel() {
        HapticsEngine.keyPress(this, inputView, settings, false)
        when (kb.voiceBar) {
            VoiceBarPhase.LISTENING -> {
                voice.stop()
                voiceBarSwap("")
                voiceBarClose()
            }
            VoiceBarPhase.CLEANING -> {
                voiceSession++
                voiceJob?.cancel()
                kb.voiceBar = VoiceBarPhase.DONE
            }
            VoiceBarPhase.DONE -> if (kb.voiceShown != kb.voiceSaid) voiceBarRewrite("said") else {
                voiceBarSwap("")
                voiceBarClose()
            }
            else -> voiceBarClose()
        }
    }

    override fun voiceTone(id: String) {
        HapticsEngine.tick(this, inputView, settings)
        if (kb.voiceBar == VoiceBarPhase.DONE) voiceBarRewrite(id)
    }

    override fun voiceBarPanel(pickApp: Boolean) {
        voiceBarClose()
        kb.voicePickApp = pickApp
        kb.rambler = false
        kb.panel = ActivePanel.VOICE
        kb.toolbarOpen = false
    }

    override fun openVoiceFallback() {
        if (launchVoiceWindow()) return
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        // клавиатура с голосовым режимом (Google voice typing, Gboard и т. п.): переключаемся прямо в него
        val voiceIme = runCatching {
            imm.enabledInputMethodList.filter { it.packageName != packageName }.firstNotNullOfOrNull { ime ->
                imm.getEnabledInputMethodSubtypeList(ime, true).firstOrNull { it.mode == "voice" }?.let { ime to it }
            }
        }.getOrNull()
        if (voiceIme != null && Build.VERSION.SDK_INT >= 28) {
            runCatching { switchInputMethod(voiceIme.first.id, voiceIme.second) }.onSuccess { return }
        }
        // распознавать нечем совсем — предложить установить распознавание речи Google
        val store = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=com.google.android.tts"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { startActivity(store) }.isSuccess) {
            Toast.makeText(this, tr("Установите «Распознавание и синтез речи Google»"), Toast.LENGTH_LONG).show()
            return
        }
        imm.showInputMethodPicker()
    }

    override fun hideKeyboard() {
        requestHideSelf(0)
    }

    override fun clearClipboard() {
        val keep = kb.pinnedClips.toSet()
        kb.clipboard.filter { it !in keep }.forEach {
            ClipImages.delete(it)
            LongTexts.deleteLater(this, it)
            ClipStore.forget(it)
        }
        kb.clipboard.retainAll(keep)
        ClipOffers.list.filter { it !in keep }.forEach { dropOffer(it) }
        if (kb.clipOffer?.let { it !in keep } == true) kb.clipOffer = null
        ClipStore.save(this, kb.clipboard)
    }

    override fun removeClip(text: String) {
        HapticsEngine.tick(this, inputView, settings)
        kb.clipboard.remove(text)
        if (kb.pinnedClips.remove(text)) savePinned()
        dropOffer(text)
        ClipImages.delete(text)
        LongTexts.deleteLater(this, text)
        ClipStore.forget(text)
        ClipStore.save(this, kb.clipboard)
    }

    /** Takes entries out of the history and the pinned list and deletes their long-text files. */
    private fun dropClipEntries(gone: Collection<String>) {
        val set = gone.toSet()
        if (set.isEmpty()) return
        var pinChanged = false
        for (e in set) {
            kb.clipboard.remove(e)
            if (kb.pinnedClips.remove(e)) pinChanged = true
            ClipStore.forget(e)
            LongTexts.deleteLater(this, e)
            dropOffer(e)
        }
        if (pinChanged) savePinned()
        ClipStore.save(this, kb.clipboard)
    }

    /** Long texts the keyboard made: older than the limit, beyond the newest N, or deleted from outside. */
    private fun cleanLongTexts() {
        val extra = LongTexts.overflow(kb.clipboard.toList(), kb.pinnedClips.toList(), settings).filter { it != kb.clipOffer && it !in ClipOffers.list }
        if (extra.isNotEmpty()) dropClipEntries(extra)
        val known = (kb.clipboard + kb.pinnedClips).filter { LongTexts.isLong(it) }.distinct()
        if (known.isEmpty()) return
        serviceScope.launch(Dispatchers.IO) {
            val gone = LongTexts.missing(this@ComposeKeyboardService, known)
            if (gone.isNotEmpty()) withContext(Dispatchers.Main.immediate) { dropClipEntries(gone) }
        }
    }

    /** Вставленная запись поднимается наверх — последние использованные всегда под рукой. */
    private fun bumpClip(entry: String) {
        ClipStore.touch(entry)
        val p = kb.pinnedClips.indexOf(entry)
        if (p > 0) {
            kb.pinnedClips.removeAt(p)
            kb.pinnedClips.add(0, entry)
            savePinned()
        }
        val i = kb.clipboard.indexOf(entry)
        if (i > 0) {
            kb.clipboard.removeAt(i)
            kb.clipboard.add(0, entry)
        }
        if (i >= 0 && !settings.incognito) ClipStore.save(this, kb.clipboard)
    }

    override fun commitClip(entry: String) {
        bumpClip(entry)
        if (!ClipImages.isImage(entry)) dropOffer(entry)
        if (LongTexts.isLong(entry)) {
            pasteLongText(entry)
            return
        }
        if (!ClipImages.isImage(entry)) {
            commitPastedText(entry)
            return
        }
        HapticsEngine.keyPress(this, inputView, settings, false)
        val info = currentInputEditorInfo ?: return
        val ic = currentInputConnection ?: return
        val mime = ClipImages.mime(entry)
        val accepts = EditorInfoCompat.getContentMimeTypes(info).any { ClipDescription.compareMimeTypes(mime, it) }
        if (!accepts) {
            Toast.makeText(this, tr("Это поле не принимает картинки"), Toast.LENGTH_SHORT).show()
            return
        }
        val ok = runCatching {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", ClipImages.file(entry))
            val content = InputContentInfoCompat(uri, ClipDescription("image", arrayOf(mime)), null)
            InputConnectionCompat.commitContent(ic, info, content, InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
        }.getOrDefault(false)
        if (ok) dropOffer(entry)
        else Toast.makeText(this, tr("Не удалось вставить картинку"), Toast.LENGTH_SHORT).show()
    }

    /** Tap on a long-text card: pastes the first part of the text (the share button sends the whole file). */
    private fun pasteLongText(entry: String) {
        val info = LongTexts.info(entry) ?: return
        serviceScope.launch {
            val part = withContext(Dispatchers.IO) { LongTexts.readStart(this@ComposeKeyboardService, entry) }
            if (part == null) {
                Toast.makeText(this@ComposeKeyboardService, tr("The file of this long text is gone, so its card was removed"), Toast.LENGTH_LONG).show()
                dropClipEntries(listOf(entry))
                return@launch
            }
            commitPastedText(part)
            if (info.chars > part.length) {
                Toast.makeText(
                    this@ComposeKeyboardService,
                    tr("Pasted the first {0} of {1} characters. Use the share button on the card to send the whole file", LongTexts.countLabel(part.length), LongTexts.countLabel(info.chars)),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun shareLongText(entry: String) {
        HapticsEngine.tick(this, inputView, settings)
        if (!LongTexts.share(this, entry)) {
            Toast.makeText(this, tr("The file of this long text is gone, so its card was removed"), Toast.LENGTH_LONG).show()
            dropClipEntries(listOf(entry))
        }
    }

    override fun pasteClipOffer() {
        pasteOfferEntry(kb.clipOffer ?: return)
    }

    override fun pasteOfferEntry(entry: String) {
        // пароль вставляется как есть: ни в историю, ни в «недавние»
        if (kb.clipOfferSecret && kb.clipOffer == entry) {
            showNextOffer()
            commitText(entry)
        } else commitClip(entry)
    }

    /** Puts the newest waiting offer in the bar, or closes the bar when none is left. */
    private fun showNextOffer() {
        ClipOffers.prune(System.currentTimeMillis(), kb.clipboard)
        val next = ClipOffers.list.firstOrNull()
        kb.clipOfferSecret = false
        kb.clipOffer = next
        if (next != null) clipOfferAt = ClipOffers.timeOf(next)
    }

    /** Takes one offer away (pasted, closed or deleted); the others stay. */
    private fun dropOffer(entry: String) {
        ClipOffers.remove(entry)
        if (kb.clipOffer == entry && !kb.clipOfferSecret) showNextOffer()
    }

    private fun commitPastedText(raw: String) {
        if (raw.isEmpty()) return
        val text = shapePaste(raw)
        if (text.isEmpty()) return
        val suffix = if (flags.suggestions && !text.last().isWhitespace()) " " else ""
        commitText(text + suffix)
    }

    private fun pasteFromEditorToolbar(ic: InputConnection) {
        val text = runCatching {
            val clip = clipboardManager?.primaryClip ?: return@runCatching null
            if (clip.itemCount != 1 || clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) {
                return@runCatching null
            }
            val item = clip.getItemAt(0)
            if (item.htmlText != null || item.uri != null || item.intent != null || item.text is android.text.Spanned) {
                return@runCatching null
            }
            item.text?.toString()?.takeIf { it.isNotEmpty() }
        }.getOrNull()
        if (text == null || !flags.suggestions) {
            ic.performContextMenuAction(android.R.id.paste)
        } else {
            commitPastedText(text)
        }
    }

    override fun spaceHold() {
        if (kb.panel == ActivePanel.TRANSLATE) return
        when (settings.spaceLongAction) {
            "AI_FIX" -> aiFix()
            "LANGUAGE" -> toggleLanguage()
            "VOICE" -> togglePanel(ActivePanel.VOICE)
            "EMOJI" -> togglePanel(ActivePanel.EMOJI)
            "CLIPBOARD" -> togglePanel(ActivePanel.CLIPBOARD)
            "TOOLBAR" -> headerMenu()
            "SETTINGS" -> openSettings()
            "OFF" -> Unit
            else -> switchKeyboard()
        }
    }

    /** Что ИИ вставил последним и что было до этого: (вставленный текст перед курсором, прежний текст). */
    private var aiBackup: Pair<String, String>? = null

    /** Пользователь продолжил печатать или закрыл клавиатуру — отменять правку ИИ уже нечего. */
    private fun clearAiUndo() {
        if (aiBackup == null && !kb.aiCanUndo) return
        aiBackup = null
        kb.aiCanUndo = false
    }

    override fun aiTool(id: String) {
        when (id) {
            "prompt" -> {
                togglePanel(ActivePanel.AI_PROMPT)
                return
            }
            "undo" -> {
                val (inserted, original) = aiBackup ?: return
                val ic = currentInputConnection ?: return
                HapticsEngine.keyPress(this, inputView, settings, false)
                val b = runCatching { ic.timedBefore(inserted.length, "aiTool")?.toString() }.getOrNull()
                if (b != inserted) {
                    Toast.makeText(this, tr("Текст изменился — нажмите ещё раз"), Toast.LENGTH_SHORT).show()
                } else {
                    finishComposing(ic)
                    ic.beginBatchEdit()
                    ic.deleteSurroundingText(inserted.length, 0)
                    ic.commitText(original, 1)
                    ic.endBatchEdit()
                    expectUnknown()
                    schedulePredictions()
                }
                aiBackup = null
                kb.aiCanUndo = false
                return
            }
            "send" -> {
                val instruction = kb.aiPrompt.trim()
                if (instruction.isEmpty()) return
                kb.panel = ActivePanel.AI_WRITE
                aiRun(AiTask.CUSTOM, instruction)
            }
            else -> aiRun(AiTask.from(id), "")
        }
    }

    private fun aiRun(task: AiTask, instruction: String) {
        if (kb.aiBusy) return
        val ic = currentInputConnection ?: return
        if (flags.isPassword) return
        HapticsEngine.keyPress(this, inputView, settings, false)
        val t = runCatching {
            if (task == AiTask.CONTINUE) {
                finishComposing(ic)
                val b = ic.timedBefore(4000, "aiRun")?.toString().orEmpty()
                if (b.isBlank()) null else TextTarget(b, false, "", "", "")
            } else takeTarget(ic, "selection_or_text")
        }.getOrNull()
        if ((t == null || t.text.isBlank()) && task != AiTask.CUSTOM) {
            Toast.makeText(this, tr("Нет текста для исправления"), Toast.LENGTH_SHORT).show()
            return
        }
        val s = settings
        val keys = AiKeys.of(s)
        kb.aiBusy = true
        kb.aiTask = task.id
        val started = SystemClock.uptimeMillis()
        serviceScope.launch {
            val r = try {
                AiFix.run(this@ComposeKeyboardService, t?.text.orEmpty(), keys, kb.language.id.substringBefore('-'), task, instruction).also {
                    if (it.isSuccess) delay(MIN_AI_ANIM_MS - (SystemClock.uptimeMillis() - started))
                }
            } finally {
                kb.aiBusy = false
                kb.aiTask = ""
            }
            val c = currentInputConnection ?: return@launch
            r.onSuccess { (out0, _) ->
                when {
                    // дописать и написать с нуля — вставка у курсора
                    task == AiTask.CONTINUE || t == null -> {
                        finishComposing(c)
                        val before = runCatching { c.timedBefore(1, "aiRun")?.toString() }.getOrNull().orEmpty()
                        var out = out0
                        if (before.isNotEmpty() && !before.last().isWhitespace() && out.firstOrNull()?.let { it.isLetterOrDigit() } == true) out = " $out"
                        if (out.isBlank()) return@onSuccess
                        c.commitText(out, 1)
                        expectUnknown()
                        aiBackup = out to ""
                        kb.aiCanUndo = true
                        kb.aiDone++
                        schedulePredictions()
                    }
                    out0 == t.text -> Toast.makeText(this@ComposeKeyboardService, tr(if (task == AiTask.PROOFREAD) "Ошибок не найдено" else "Текст не изменился"), Toast.LENGTH_SHORT).show()
                    !targetStillValid(c, t) -> Toast.makeText(this@ComposeKeyboardService, tr("Текст изменился — нажмите ещё раз"), Toast.LENGTH_SHORT).show()
                    else -> {
                        replaceTarget(c, t, out0)
                        aiBackup = if (t.selection) out0 to t.text
                        else if (t.afterText.isEmpty()) (out0 + t.trailing) to (t.beforeText) else null
                        kb.aiCanUndo = aiBackup != null
                        kb.aiDone++
                    }
                }
            }.onFailure { e ->
                Toast.makeText(this@ComposeKeyboardService, e.message ?: tr("Не удалось обработать текст"), Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun aiFix() {
        if (kb.aiBusy) return
        val ic = currentInputConnection ?: return
        if (flags.isPassword) return
        HapticsEngine.keyPress(this, inputView, settings, false)
        val t = runCatching { takeTarget(ic, "selection_or_text") }.getOrNull()
        if (t == null || t.text.isBlank()) {
            Toast.makeText(this, tr("Нет текста для исправления"), Toast.LENGTH_SHORT).show()
            return
        }
        val s = settings
        val keys = AiKeys.of(s)
        kb.aiBusy = true
        val started = SystemClock.uptimeMillis()
        serviceScope.launch {
            val r = try {
                AiFix.fix(this@ComposeKeyboardService, t.text, keys, kb.language.id.substringBefore('-')).also {
                    // быстрый ответ — дать анимации «зарядиться», чтобы она не мелькнула и не пропала
                    if (it.isSuccess) delay(MIN_AI_ANIM_MS - (SystemClock.uptimeMillis() - started))
                }
            } finally {
                kb.aiBusy = false
            }
            val c = currentInputConnection ?: return@launch
            r.onSuccess { (out, _) ->
                when {
                    out == t.text -> Toast.makeText(this@ComposeKeyboardService, tr("Ошибок не найдено"), Toast.LENGTH_SHORT).show()
                    // пока ждали ответ, текст поменяли — не затираем то, что пользователь успел набрать
                    !targetStillValid(c, t) -> Toast.makeText(this@ComposeKeyboardService, tr("Текст изменился — нажмите ещё раз"), Toast.LENGTH_SHORT).show()
                    else -> {
                        replaceTarget(c, t, out)
                        kb.aiDone++
                    }
                }
            }.onFailure { e ->
                Toast.makeText(this@ComposeKeyboardService, e.message ?: tr("Не удалось исправить текст"), Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ======================================================================= Advanced text editing (12.0.0 beta 6)

    private val teCtrl = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
    private val teShift = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON

    private val teIds = setOf(
        "w_left", "w_right", "doc_start", "doc_end", "sel_home", "sel_end", "sel_doc_start", "sel_doc_end", "sel_word", "sel_line",
        "sel_all", "sel_none", "del_word_back", "del_word_fwd", "del_line", "del_to_end", "dup_line", "line_up", "line_down",
        "case_upper", "case_lower", "case_title", "case_sentence", "case_swap", "trim", "one_line", "clear_all"
    )

    /** A line of the field: absolute start and end, its text, where the cursor is in it, and whether lines follow on either side. */
    private class TeLine(val start: Int, val end: Int, val text: String, val col: Int, val hasPrev: Boolean, val hasNext: Boolean)

    /** The selection (start, end) as absolute offsets in the field, or null when the app does not tell. */
    private fun teSelection(ic: InputConnection): Pair<Int, Int>? {
        val req = android.view.inputmethod.ExtractedTextRequest().apply { hintMaxChars = 20000 }
        val et = runCatching { ic.getExtractedText(req, 0) }.getOrNull()
        if (et != null && et.selectionStart >= 0 && et.selectionEnd >= 0) {
            val a = et.startOffset + minOf(et.selectionStart, et.selectionEnd)
            val b = et.startOffset + maxOf(et.selectionStart, et.selectionEnd)
            return a to b
        }
        val s = expSelStart
        val e = expSelEnd
        return if (s >= 0 && e >= 0) minOf(s, e) to maxOf(s, e) else null
    }

    /** Selection off: the cursor goes to the end of what was selected. */
    private fun teCollapse(ic: InputConnection) {
        val sel = teSelection(ic) ?: return
        if (sel.first != sel.second) ic.setSelection(sel.second, sel.second)
    }

    private fun teLine(ic: InputConnection): TeLine? {
        val sel = teSelection(ic) ?: return null
        val before = ic.timedBefore(4000, "teLine")?.toString() ?: return null
        val after = ic.timedAfter(4000, "teLine")?.toString() ?: return null
        val ls = before.lastIndexOf('\n') + 1
        val le = after.indexOf('\n').let { if (it < 0) after.length else it }
        val start = sel.first - (before.length - ls)
        val text = before.substring(ls) + after.substring(0, le)
        return TeLine(start, start + text.length, text, before.length - ls, ls > 0, le < after.length)
    }

    private fun teSelectWord(ic: InputConnection): Boolean {
        val sel = teSelection(ic) ?: return false
        val before = ic.timedBefore(80, "teSelectWord")?.toString().orEmpty()
        val after = ic.timedAfter(80, "teSelectWord")?.toString().orEmpty()
        fun inWord(c: Char) = c.isLetterOrDigit() || c == '_' || c == '\'' || c == '\u2019'
        var b0 = before.length
        while (b0 > 0 && inWord(before[b0 - 1])) b0--
        var a0 = 0
        while (a0 < after.length && inWord(after[a0])) a0++
        val from = sel.first - (before.length - b0)
        val to = sel.second + a0
        if (to <= from) return false
        ic.setSelection(from, to)
        return true
    }

    /** Changes the selected text (the word at the cursor when nothing is selected, or all text when [wholeIfNone]) and keeps it selected. */
    private fun teTransform(ic: InputConnection, wholeIfNone: Boolean = false, f: (String) -> String) {
        var text = ic.getSelectedText(0)?.toString()
        if (text.isNullOrEmpty()) {
            if (wholeIfNone) ic.performContextMenuAction(android.R.id.selectAll) else if (!teSelectWord(ic)) return
            text = ic.getSelectedText(0)?.toString()
        }
        if (text.isNullOrEmpty()) return
        val sel = teSelection(ic)
        val out = f(text)
        if (out == text) return
        ic.commitText(out, 1)
        if (sel != null) ic.setSelection(sel.first, sel.first + out.length)
    }

    private fun teTitle(s: String): String {
        val sb = StringBuilder(s.length)
        var up = true
        for (c in s) {
            if (c.isLetter()) {
                sb.append(if (up) c.uppercaseChar() else c.lowercaseChar())
                up = false
            } else {
                sb.append(c)
                up = !(c == '\'' || c == '\u2019' || c.isDigit())
            }
        }
        return sb.toString()
    }

    private fun teSentence(s: String): String {
        val sb = StringBuilder(s.length)
        var up = true
        for (c in s.lowercase()) {
            if (c.isLetter()) {
                sb.append(if (up) c.uppercaseChar() else c)
                up = false
            } else {
                sb.append(c)
                if (c == '.' || c == '!' || c == '?' || c == '\n' || c == '\u2026') up = true
            }
        }
        return sb.toString()
    }

    private fun teDeleteForward(ic: InputConnection) {
        if (!ic.getSelectedText(0).isNullOrEmpty()) {
            ic.commitText("", 1)
            return
        }
        val after = ic.timedAfter(80, "teDeleteForward")?.toString().orEmpty()
        if (after.isEmpty()) return
        var i = 0
        while (i < after.length && after[i].isWhitespace()) i++
        while (i < after.length && !after[i].isWhitespace()) i++
        ic.deleteSurroundingText(0, maxOf(i, 1))
    }

    private fun teDeleteToEnd(ic: InputConnection) {
        if (!ic.getSelectedText(0).isNullOrEmpty()) {
            ic.commitText("", 1)
            return
        }
        val after = ic.timedAfter(4000, "teDeleteToEnd")?.toString() ?: return
        if (after.isEmpty()) return
        val le = after.indexOf('\n')
        ic.deleteSurroundingText(0, if (le < 0) after.length else if (le == 0) 1 else le)
    }

    private fun teDeleteLine(ic: InputConnection) {
        teCollapse(ic)
        val ln = teLine(ic) ?: return
        val from = if (ln.hasNext || !ln.hasPrev) ln.start else ln.start - 1
        val to = if (ln.hasNext) ln.end + 1 else ln.end
        ic.setSelection(from, to)
        ic.commitText("", 1)
    }

    private fun teDuplicateLine(ic: InputConnection) {
        teCollapse(ic)
        val ln = teLine(ic) ?: return
        ic.setSelection(ln.end, ln.end)
        ic.commitText("\n" + ln.text, 1)
        val pos = ln.end + 1 + ln.col
        ic.setSelection(pos, pos)
    }

    private fun teMoveLine(ic: InputConnection, up: Boolean) {
        teCollapse(ic)
        val ln = teLine(ic) ?: return
        if (up) {
            if (!ln.hasPrev) return
            val before = ic.timedBefore(8000, "teMoveLine")?.toString() ?: return
            val upto = before.length - ln.col - 1
            if (upto < 0) return
            val ps = before.lastIndexOf('\n', upto - 1) + 1
            val prev = before.substring(ps, upto)
            val prevStart = ln.start - 1 - prev.length
            ic.setSelection(prevStart, ln.end)
            ic.commitText(ln.text + "\n" + prev, 1)
            val pos = prevStart + ln.col
            ic.setSelection(pos, pos)
        } else {
            if (!ln.hasNext) return
            val after = ic.timedAfter(8000, "teMoveLine")?.toString() ?: return
            val ne0 = after.indexOf('\n')
            if (ne0 < 0) return
            val ns = ne0 + 1
            val ne = after.indexOf('\n', ns).let { if (it < 0) after.length else it }
            val next = after.substring(ns, ne)
            ic.setSelection(ln.start, ln.end + 1 + next.length)
            ic.commitText(next + "\n" + ln.text, 1)
            val pos = ln.start + next.length + 1 + ln.col
            ic.setSelection(pos, pos)
        }
    }

    /** Buttons of the Advanced text editing panel. True when [id] is one of them (and was done). */
    private fun advancedEdit(ic: InputConnection, id: String): Boolean {
        if (id !in teIds) return false
        finishComposing(ic)
        val sh = if (kb.selectMode) teShift else 0
        when (id) {
            "w_left" -> sendChord(ic, KeyEvent.KEYCODE_DPAD_LEFT, teCtrl or sh)
            "w_right" -> sendChord(ic, KeyEvent.KEYCODE_DPAD_RIGHT, teCtrl or sh)
            "doc_start" -> sendChord(ic, KeyEvent.KEYCODE_MOVE_HOME, teCtrl or sh)
            "doc_end" -> sendChord(ic, KeyEvent.KEYCODE_MOVE_END, teCtrl or sh)
            "sel_home" -> sendChord(ic, KeyEvent.KEYCODE_MOVE_HOME, teShift)
            "sel_end" -> sendChord(ic, KeyEvent.KEYCODE_MOVE_END, teShift)
            "sel_doc_start" -> sendChord(ic, KeyEvent.KEYCODE_MOVE_HOME, teCtrl or teShift)
            "sel_doc_end" -> sendChord(ic, KeyEvent.KEYCODE_MOVE_END, teCtrl or teShift)
            "sel_word" -> teSelectWord(ic)
            "sel_line" -> {
                teCollapse(ic)
                teLine(ic)?.let { ic.setSelection(it.start, it.end) }
            }
            "sel_all" -> ic.performContextMenuAction(android.R.id.selectAll)
            "sel_none" -> {
                teCollapse(ic)
                kb.selectMode = false
            }
            "del_word_back" -> deleteWord()
            "del_word_fwd" -> teDeleteForward(ic)
            "del_to_end" -> teDeleteToEnd(ic)
            "del_line" -> teDeleteLine(ic)
            "dup_line" -> teDuplicateLine(ic)
            "line_up" -> teMoveLine(ic, true)
            "line_down" -> teMoveLine(ic, false)
            "case_upper" -> teTransform(ic) { it.uppercase() }
            "case_lower" -> teTransform(ic) { it.lowercase() }
            "case_title" -> teTransform(ic) { teTitle(it) }
            "case_sentence" -> teTransform(ic) { teSentence(it) }
            "case_swap" -> teTransform(ic) { s -> s.map { c -> if (c.isUpperCase()) c.lowercaseChar() else c.uppercaseChar() }.joinToString("") }
            "trim" -> teTransform(ic, true) { s -> s.split('\n').joinToString("\n") { line -> line.trim().replace(BLANKS_RE, " ") }.trim() }
            "one_line" -> teTransform(ic, true) { s -> s.replace(LINE_BREAKS_RE, " ").trim() }
            "clear_all" -> {
                ic.performContextMenuAction(android.R.id.selectAll)
                ic.commitText("", 1)
            }
        }
        expectUnknown()
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        schedulePredictions()
        return true
    }

    override fun editKey(id: String) {
        val ic = currentInputConnection ?: return
        HapticsEngine.tick(this, inputView, settings)
        // beta 69: text styles. "style:<id>" writes the selection (or the word) in the style, "style:plain" takes styles off,
        // "styletype:<id>" types in the style from now on, "styletype:off" goes back to plain typing
        if (id.startsWith("style:")) {
            applyTextStyle(ic, id.removePrefix("style:"))
            return
        }
        if (id.startsWith("styletype:")) {
            val sid = id.removePrefix("styletype:")
            kb.textStyle = if (TextStyles.get(sid) != null) sid else null
            return
        }
        if (advancedEdit(ic, id)) return
        if (id == "select") {
            kb.selectMode = !kb.selectMode
            return
        }
        if (id == "backspace") {
            deleteBackward()
            return
        }
        val arrow = when (id) {
            "left" -> KeyEvent.KEYCODE_DPAD_LEFT
            "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
            "up" -> KeyEvent.KEYCODE_DPAD_UP
            "down" -> KeyEvent.KEYCODE_DPAD_DOWN
            "home" -> KeyEvent.KEYCODE_MOVE_HOME
            "end" -> KeyEvent.KEYCODE_MOVE_END
            else -> null
        }
        runCatching {
            if (arrow != null && kb.selectMode) {
                // стрелка с Shift — выделение растёт или сжимается
                finishComposing(ic)
                sendChord(ic, arrow, KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON)
                expectUnknown()
                undo = null
                autoSpace = false
                lastCommittedWord = ""
                schedulePredictions()
            } else {
                pluginKey(ic, id)
                // скопировали или вставили — выделение больше не нужно
                if (id == "copy" || id == "paste" || id == "cut") kb.selectMode = false
            }
        }
    }

    override fun globeHold() {
        when (settings.globeLongPress) {
            "SYSTEM" -> (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showInputMethodPicker()
            "EMOJI" -> togglePanel(ActivePanel.EMOJI)
            "CLIPBOARD" -> togglePanel(ActivePanel.CLIPBOARD)
            "VOICE" -> togglePanel(ActivePanel.VOICE)
            "SETTINGS" -> openSettings()
            "ONE_HANDED" -> KeyboardPrefs.edit(this) { putString("one_handed", if (settings.oneHanded == "OFF") "RIGHT" else "OFF") }
        }
    }

    /** Кнопка «смена языка» справа вверху: листает включённые языки по кругу. */
    override fun switchLanguage() {
        if (Languages.enabled(settings).size < 2) {
            Toast.makeText(this, tr("Включите второй язык в настройках"), Toast.LENGTH_SHORT).show()
            return
        }
        // на странице символов смена языка возвращает к буквам нового языка, как кнопка глобуса
        if (kb.symbolsPage != 0) kb.symbolsPage = 0
        toggleLanguage()
    }

    override fun dismissClipOffer() {
        HapticsEngine.tick(this, inputView, settings)
        val entry = kb.clipOffer ?: return
        if (kb.clipOfferSecret) showNextOffer() else dropOffer(entry)
    }

    override fun dismissOfferEntry(entry: String) {
        HapticsEngine.tick(this, inputView, settings)
        dropOffer(entry)
    }

    /** Shows the offers again that typing hid, if they are still fresh and were not pasted or closed. */
    private fun reofferParked() {
        if (kb.clipOffer != null || flags.isPassword) return
        showNextOffer()
    }

    /** Первая текстовая запись буфера — для шаблонов {clipboard}. */
    private fun firstTextClip(): String = kb.clipboard.firstOrNull { !ClipImages.isImage(it) && !LongTexts.isLong(it) }.orEmpty()

    private fun addClip(entry: String, stamp: Long) {
        val s = settings
        ClipStore.touch(entry, if (stamp > 0) stamp else System.currentTimeMillis())
        if (kb.clipboard.firstOrNull() != entry) {
            kb.clipboard.remove(entry)
            kb.clipboard.add(0, entry)
            while (kb.clipboard.size > s.clipboardSize) {
                val gone = kb.clipboard.removeAt(kb.clipboard.lastIndex)
                ClipStore.forget(gone)
                dropOffer(gone)
                if (gone !in kb.pinnedClips && gone != kb.clipOffer) {
                    ClipImages.delete(gone)
                    LongTexts.deleteLater(this, gone)
                }
            }
        }
        ClipStore.save(this, kb.clipboard)
        if (LongTexts.isLong(entry)) {
            val extra = LongTexts.overflow(kb.clipboard.toList(), kb.pinnedClips.toList(), s).filter { it != entry }
            if (extra.isNotEmpty()) dropClipEntries(extra)
        }
        // скопировали только что — предложить вставить (как в Gboard)
        val now = System.currentTimeMillis()
        if (stamp > 0 && now - stamp in 0..CLIP_OFFER_MS && !flags.isPassword) {
            ClipOffers.push(entry, stamp)
            ClipOffers.prune(now, kb.clipboard)
            kb.clipOffer = entry
            kb.clipOfferSecret = false
            clipOfferAt = stamp
        }
    }

    override fun togglePinClip(text: String) {
        HapticsEngine.tick(this, inputView, settings)
        if (!kb.pinnedClips.remove(text)) kb.pinnedClips.add(0, text)
        savePinned()
    }

    private fun savePinned() {
        val arr = JSONArray()
        kb.pinnedClips.forEach { arr.put(it) }
        dataPrefs().edit().putString("pinned_clips", arr.toString()).apply()
    }

    override fun forgetSuggestion(word: String) {
        if (word.isBlank()) return
        HapticsEngine.tick(this, inputView, settings)
        WordPredictorEngine.forget(kb.language, word)
        if (Cjk.isCjk(kb.language.composer)) CjkUser.forget(kb.language, word)
        Toast.makeText(this, tr("«{0}» удалено из выученных слов", word), Toast.LENGTH_SHORT).show()
        schedulePredictions()
    }

    override fun runScriptButton(pluginId: String, id: String) {
        HapticsEngine.keyPress(this, inputView, settings, false)
        ScriptHost.runButton(pluginId, id)
    }

    override fun insertTranslation() {
        val result = kb.translatorResult
        if (result.isBlank()) return
        kb.translatorInput = ""
        kb.translatorCursor = 0
        kb.translatorResult = ""
        commitText("$result ")
    }

    private val TRANSLATE_PASTE_MAX = 4500

    override fun pasteIntoTranslator() {
        if (kb.panel != ActivePanel.TRANSLATE) return
        HapticsEngine.tick(this, inputView, settings)
        val text = runCatching {
            val clip = clipboardManager?.primaryClip ?: return@runCatching null
            // a password marked by the system is never sent to the translation service
            if (clip.itemCount == 0 || clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) null
            else clip.getItemAt(0).text?.toString()?.trim()
        }.getOrNull()
        if (text.isNullOrEmpty()) {
            Toast.makeText(this, tr("No text to paste"), Toast.LENGTH_SHORT).show()
            return
        }
        if (text.length > TRANSLATE_PASTE_MAX) Toast.makeText(this, tr("Only the first {0} characters were pasted", TRANSLATE_PASTE_MAX), Toast.LENGTH_SHORT).show()
        translatorInsert(text.take(TRANSLATE_PASTE_MAX))
    }

    override fun setTranslatorCursor(pos: Int) {
        if (kb.panel != ActivePanel.TRANSLATE) return
        val cursor = pos.coerceIn(0, kb.translatorInput.length)
        if (cursor == kb.translatorCursor) return
        panelUndo = null
        kb.translatorCursor = cursor
        schedulePanelPredictions()
    }

    private fun syncClipboard() {
        val s = settings
        if (s.incognito) return
        // пароль из менеджера паролей: в историю и к модам не попадает, но один раз предлагается вставить
        // (скрытым, как в Gboard) — в том числе в поле пароля
        if (offerSecretClip()) return
        // поле пароля: скопированное не попадает ни в историю, ни к модам
        if (flags.isPassword) return
        if (!s.clipboardHistory) {
            if (kb.clipboard.isNotEmpty()) {
                kb.clipboard.filter { it !in kb.pinnedClips }.forEach { LongTexts.deleteLater(this, it) }
                kb.clipboard.clear()
                ClipOffers.clear()
                kb.clipOffer = null
                ClipStore.clear(this)
            }
            return
        }
        runCatching {
            val clip = clipboardManager?.primaryClip ?: return
            if (clip.itemCount == 0) return
            val desc = clip.description
            // пароли, помеченные системой как чувствительные, в историю не попадают
            // (менеджеры паролей ставят этот флаг и на старых Android — проверяем всегда)
            if (desc?.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return
            val stamp = if (Build.VERSION.SDK_INT >= 26) desc?.timestamp ?: 0L else 0L
            // эту запись уже обработали (stamp 0 — старые Android: сравниваем по содержимому ниже)
            if (stamp != 0L && stamp == lastClipStamp) return
            val item = clip.getItemAt(0)
            val uri = item.uri
            val imageMime = desc?.let { d -> (0 until d.mimeTypeCount).map { d.getMimeType(it) }.firstOrNull { it.startsWith("image/") } }
            if (uri != null && imageMime != null) {
                lastClipStamp = stamp
                serviceScope.launch {
                    val entry = ClipImages.save(this@ComposeKeyboardService, uri, imageMime, if (stamp > 0) stamp else System.currentTimeMillis())
                    if (entry != null) addClip(entry, stamp)
                }
                return
            }
            // a very long copy never goes through the history as a string: it is written to a .txt file in the
            // background and a short entry stands for it (11.2.37)
            val rawText = item.text
            if (rawText != null && LongTexts.isTooLong(rawText.length, s)) {
                lastClipStamp = stamp
                val at = if (stamp > 0) stamp else System.currentTimeMillis()
                serviceScope.launch {
                    val saved = LongTexts.save(this@ComposeKeyboardService, rawText, s.longTextPlace, at)
                    if (saved != null) addClip(saved, stamp)
                    else Toast.makeText(this@ComposeKeyboardService, tr("Could not save the long text as a file"), Toast.LENGTH_SHORT).show()
                }
                return
            }
            val text = item.coerceToText(this)?.toString()?.trim()
            // пока клавиатура скрыта, система может отдать пустую запись — перечитаем, когда она появится
            if (text.isNullOrEmpty()) return
            lastClipStamp = stamp
            if (stamp == 0L && kb.clipboard.firstOrNull() == text) return
            addClip(text, stamp)
            val entry = text
            if (!ScriptHost.privateMode) ScriptHost.emit("clipboard", entry)
        }
    }

    /** true — в буфере пароль (флаг IS_SENSITIVE); свежий предлагается вставить, нигде не сохраняясь. */
    private fun offerSecretClip(): Boolean = runCatching {
        val clip = clipboardManager?.primaryClip ?: return false
        val desc = clip.description ?: return false
        if (desc.extras?.getBoolean("android.content.extra.IS_SENSITIVE") != true) return false
        val stamp = if (Build.VERSION.SDK_INT >= 26) desc.timestamp else 0L
        if (stamp != 0L && stamp == lastClipStamp) return true
        lastClipStamp = stamp
        val text = clip.getItemAt(0).coerceToText(this)?.toString()?.trim()
        val now = System.currentTimeMillis()
        if (!text.isNullOrEmpty() && stamp > 0 && now - stamp in 0..CLIP_OFFER_MS) {
            kb.clipOffer = text
            kb.clipOfferSecret = true
            clipOfferAt = stamp
        }
        true
    }.getOrDefault(false)

    override fun commitSymbol(text: String) {
        HapticsEngine.keyPress(this, inputView, settings, false)
        commitText(text)
    }

    // ------------------------------------------------------------------ мгновенный ввод и свайп

    override fun replaceLast(old: String, new: String) {
        panelInput?.let { t ->
            if (kb.panel == ActivePanel.TRANSLATE) {
                val c = translatorCursor()
                if (c >= old.length && t.substring(c - old.length, c) == old) {
                    translatorReplace(c - old.length, c, new)
                }
                if (new.isEmpty()) kb.shift = shiftBeforeKey
                return
            }
            if (t.endsWith(old)) panelInput = t.dropLast(old.length) + new
            if (new.isEmpty()) kb.shift = shiftBeforeKey
            return
        }
        val ic = currentInputConnection ?: return
        // бирманская буква могла уйти внутрь слога: конец текста уже не она, и стирать там нечего
        if (kb.language.id == "my" && ic.timedBefore(old.length, "replaceLast")?.toString() != old) return
        ic.beginBatchEdit()
        if (composing.isNotEmpty() && composing.endsWith(old)) {
            val rest = composing.dropLast(old.length)
            if (rest.isEmpty()) icCommit(ic, "") else icSetComposing(ic, rest)
        } else {
            icDeleteBefore(ic, old.length)
        }
        if (new.isNotEmpty()) typeCharacter(new)
        ic.endBatchEdit()
        if (new.isEmpty()) {
            kb.shift = shiftBeforeKey
            schedulePredictions()
        }
    }

    override fun commitGlide(path: List<Offset>, keys: Map<Char, Offset>, keyWidth: Float, tapLetter: String?) {
        val lang = kb.language
        // буква с первой клавиши уже сняла одиночный Shift — слово берёт регистр, каким он был до неё
        val shift = if (tapLetter != null) shiftBeforeKey else kb.shift
        // слово перед свайпом: набираемое (оно сейчас станет предыдущим) или последнее вставленное
        val prev = if (panelInput == null) composing.ifEmpty { lastCommittedWord } else ""
        glideJob?.cancel()
        glideJob = serviceScope.launch {
            val words = withContext(Dispatchers.Default) {
                val found = GlideDecoder.decode(path, keys, keyWidth, WordPredictorEngine.glideLexicon(lang), 16, WordPredictorEngine.glideContext(lang, prev))
                NeuralSwipe.rerank(applicationContext, found, path, keys, keyWidth).take(3)
            }
            if (words.isEmpty()) {
                // слово не распозналось — остаётся буква, с которой начали, ничего не теряется
                HapticsEngine.tick(this@ComposeKeyboardService, inputView, settings)
                return@launch
            }
            insertGlideWords(words.map { w ->
                when (shift) {
                    ShiftState.CAPS_LOCK -> w.uppercase()
                    ShiftState.SINGLE -> w.replaceFirstChar { it.uppercase() }
                    ShiftState.OFF -> w
                }
            }, tapLetter)
        }
    }

    private fun insertGlideWords(words: List<String>, tapLetter: String? = null) {
        var best = words.first()
        if (ScriptHost.has("glide")) for (r in ScriptHost.emit("glide", mapOf("word" to best, "alternatives" to words))) {
            if (r == false) return
            if (r is String && r.isNotBlank()) best = r
        }
        panelInput?.let { t0 ->
            if (kb.panel == ActivePanel.TRANSLATE) {
                val c = translatorCursor()
                // буква, вставленная касанием в начале свайпа, была прямо перед курсором
                val remove = tapLetter != null && c >= tapLetter.length &&
                    t0.substring(c - tapLetter.length, c) == tapLetter
                val start = if (remove) c - tapLetter.length else c
                val before = t0.getOrNull(start - 1)
                val after = t0.getOrNull(c)
                val glue = if (before != null && !before.isWhitespace()) " " else ""
                val tail = if (after != null && isPanelWordChar(after)) " " else ""
                val insert = glue + best + tail
                kb.translatorCursor = start + insert.length
                panelInput = t0.substring(0, start) + insert + t0.substring(c)
                return
            }
            val t = if (tapLetter != null && t0.endsWith(tapLetter)) t0.dropLast(tapLetter.length) else t0
            panelInput = if (t.isEmpty() || t.endsWith(' ')) t + best else "$t $best"
            return
        }
        val ic = currentInputConnection ?: return
        // что стоит перед словом — читаем ДО правок: посреди своей же правки многие приложения отдают старый текст
        // (ещё с буквой, снятой ниже), и перед словом вставлялся второй пробел
        val removeTap = tapLetter != null && (
            (composing.isNotEmpty() && composing.endsWith(tapLetter)) ||
                (composing.isEmpty() && lastTypedChar?.toString() == tapLetter.takeLast(1)))
        val keepComposing = if (removeTap && composing.isNotEmpty()) composing.dropLast(tapLetter!!.length) else composing
        val beforeWord: Char? = if (keepComposing.isNotEmpty()) ' ' else {
            val drop = if (removeTap) tapLetter!!.length else composing.length
            val t = runCatching { ic.timedBefore(drop + 1, "insertGlideWords")?.toString() }.getOrNull().orEmpty()
            t.dropLast(min(drop, t.length)).lastOrNull()
        }
        ic.beginBatchEdit()
        // убрать букву, вставленную касанием в начале свайпа, — одним действием со вставкой слова
        if (removeTap) {
            if (composing.isNotEmpty()) {
                if (keepComposing.isEmpty()) icCommit(ic, "") else icSetComposing(ic, keepComposing)
            } else {
                icDeleteBefore(ic, tapLetter!!.length)
            }
        }
        if (composing.isNotEmpty()) {
            learn(lastCommittedWord, composing)
            lastCommittedWord = composing
            icCommit(ic, "$composing ")
        } else if (beforeWord != null && !beforeWord.isWhitespace() && beforeWord !in "([{«\"'„“/@#") {
            icCommit(ic, " ")
        }
        icSetComposing(ic, best)
        ic.endBatchEdit()
        glideWord = true
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        tokenHasSymbol = false
        if (kb.shift == ShiftState.SINGLE) kb.shift = ShiftState.OFF
        // остальные варианты — в подсказки; выбор подсказки заменит слово
        predictionJob?.cancel()
        precomputed = null
        precomputedOwn = null
        precomputedFor = best
        kb.suggestions = listOf(
            words.getOrNull(1)?.let { SuggestionChipModel(it, it) } ?: SuggestionChipModel.EMPTY,
            SuggestionChipModel(best, best, isPrimary = true),
            words.getOrNull(2)?.let { SuggestionChipModel(it, it) } ?: SuggestionChipModel.EMPTY
        )
        aiSwipe(words, best)
    }

    // 12.2.0 beta 108: help from the person's own AI key (AiTyping.kt). A late answer is dropped if the text moved on
    private var aiJob: kotlinx.coroutines.Job? = null
    private var aiSwipeJob: kotlinx.coroutines.Job? = null

    private fun aiAllowed() = !flags.isPassword && !privateNow && flags.suggestions && panelInput == null

    private fun aiBefore(): String = runCatching { currentInputConnection?.timedBefore(200, "aiTyping")?.toString() }.getOrNull().orEmpty()

    /** 12.2.0 beta 110: the person picked their own key for autocorrect, so the built-in corrector stays out. */
    private fun ownCorrector() = aiAllowed() && AiTyping.on(this, AiTyping.CORRECT) && AiTyping.keys(this, settings, AiTyping.CORRECT) != null

    private fun aiAssist(word: String, prev: String) {
        aiJob?.cancel()
        if (!aiAllowed()) return
        val suggest = AiTyping.on(this, AiTyping.SUGGEST)
        val afterSpace = word.isEmpty() && lastActionWasSpace && prev.isNotEmpty()
        val correct = afterSpace && flags.autoCorrect && AiTyping.on(this, AiTyping.CORRECT)
        if (!suggest && !correct) return
        val correctKeys = if (correct) AiTyping.keys(this, settings, AiTyping.CORRECT) else null
        val suggestKeys = if (suggest) AiTyping.keys(this, settings, AiTyping.SUGGEST) else null
        if (correctKeys == null && suggestKeys == null) return
        val lang = kb.language.id.substringBefore('-')
        aiJob = serviceScope.launch {
            kotlinx.coroutines.delay(if (correct) 300L else 700L)
            val before = aiBefore()
            if (before.isBlank()) return@launch
            if (correctKeys != null && before.endsWith("$prev ")) {
                val fix = AiTyping.ask(this@ComposeKeyboardService, correctKeys, lang,
                    "The last word of the text is \"$prev\". If it is misspelled, reply with the corrected word only. Otherwise reply with it unchanged.", before)
                val ic = currentInputConnection
                if (ic != null && fix != null && fix != prev && fix.none { it.isWhitespace() } && fix.length <= prev.length + 4 &&
                    aiAllowed() && composing.isEmpty() && aiBefore() == before) {
                    ic.beginBatchEdit()
                    icDeleteBefore(ic, prev.length + 1)
                    icCommit(ic, "$fix ")
                    ic.endBatchEdit()
                    lastCommittedWord = fix
                }
            }
            if (suggestKeys == null) return@launch
            val ask = if (word.isEmpty()) "Suggest the 2 most likely next words." else "Suggest 2 likely completions of the unfinished word \"$word\"."
            val out = AiTyping.ask(this@ComposeKeyboardService, suggestKeys, lang, "$ask Reply with the words only, separated by a comma, in the language of the text.", before) ?: return@launch
            val words = out.split(',', '\n').map { it.trim().trim('.', '"') }.filter { it.isNotEmpty() && it.length <= 24 && ' ' !in it }.take(2)
            if (words.isEmpty() || composing != word || !aiAllowed()) return@launch
            val row = kb.suggestions.toMutableList()
            if (row.size < 3) return@launch
            words.forEachIndexed { i, w -> row[i * 2] = SuggestionChipModel(w, w) }
            kb.suggestions = row
        }
    }

    private fun aiSwipe(words: List<String>, best: String) {
        aiSwipeJob?.cancel()
        if (words.size < 2 || !aiAllowed() || !AiTyping.on(this, AiTyping.SWIPE)) return
        val keys = AiTyping.keys(this, settings, AiTyping.SWIPE) ?: return
        val lang = kb.language.id.substringBefore('-')
        aiSwipeJob = serviceScope.launch {
            val before = aiBefore()
            val out = AiTyping.ask(this@ComposeKeyboardService, keys, lang,
                "The last word was typed by swiping. Which of these fits the text best: ${words.joinToString(", ")}? Reply with that word only.", before) ?: return@launch
            val pick = words.firstOrNull { it.equals(out.trim('.', '"'), ignoreCase = true) } ?: return@launch
            val ic = currentInputConnection ?: return@launch
            if (pick == best || composing != best || !aiAllowed()) return@launch
            icSetComposing(ic, pick)
            precomputedFor = pick
            kb.suggestions = listOf(SuggestionChipModel(best, best), SuggestionChipModel(pick, pick, isPrimary = true), SuggestionChipModel.EMPTY)
        }
    }

    override fun switchKeyboard() {
        HapticsEngine.tick(this, inputView, settings)
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showInputMethodPicker()
    }

    // ------------------------------------------------------------------ плагины

    private class TextTarget(val text: String, val selection: Boolean, val beforeText: String, val afterText: String, val trailing: String)

    private fun takeTarget(ic: InputConnection, scope: String): TextTarget? {
        finishComposing(ic)
        val sel = ic.getSelectedText(0)?.toString().orEmpty()
        if (scope != "text" && scope != "word" && sel.isNotEmpty()) return TextTarget(sel, true, "", "", "")
        if (scope == "selection") return null
        if (scope == "text" || scope == "selection_or_text") {
            val b = ic.timedBefore(20000, "takeTarget")?.toString().orEmpty()
            val a = ic.timedAfter(20000, "takeTarget")?.toString().orEmpty()
            return if (b.isEmpty() && a.isEmpty()) null else TextTarget(b + a, false, b, a, "")
        }
        val before = ic.timedBefore(128, "takeTarget")?.toString().orEmpty()
        val m = LAST_TOKEN_RE.find(before) ?: return null
        return TextTarget(m.groupValues[1], false, m.value, "", m.groupValues[2])
    }

    private fun targetStillValid(ic: InputConnection, t: TextTarget): Boolean = runCatching {
        if (t.selection) return ic.getSelectedText(0)?.toString() == t.text
        val b = ic.timedBefore(t.beforeText.length, "targetStillValid")?.toString().orEmpty()
        val a = if (t.afterText.isEmpty()) "" else ic.timedAfter(t.afterText.length, "targetStillValid")?.toString().orEmpty()
        b == t.beforeText && a == t.afterText
    }.getOrDefault(false)

    private fun replaceTarget(ic: InputConnection, t: TextTarget, out: String) {
        ic.beginBatchEdit()
        if (t.selection) {
            ic.commitText(out, 1)
        } else {
            ic.deleteSurroundingText(t.beforeText.length, t.afterText.length)
            ic.commitText(out + t.trailing, 1)
        }
        ic.endBatchEdit()
        expectUnknown()
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        schedulePredictions()
    }

    private fun sendChord(ic: InputConnection, code: Int, meta: Int) {
        val t = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta))
    }

    private fun pluginKey(ic: InputConnection, key: String) {
        if (key == "enter") return performEnter()
        if (key == "delete_word") return deleteWord()
        finishComposing(ic)
        val ctrl = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        when (key) {
            "tab" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_TAB)
            "left" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
            "right" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT)
            "up" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_UP)
            "down" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_DOWN)
            "home" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_HOME)
            "end" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_END)
            "escape" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_ESCAPE)
            "forward_delete" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_FORWARD_DEL)
            "select_all" -> ic.performContextMenuAction(android.R.id.selectAll)
            "copy" -> ic.performContextMenuAction(android.R.id.copy)
            "cut" -> ic.performContextMenuAction(android.R.id.cut)
            "paste" -> pasteFromEditorToolbar(ic)
            "undo" -> sendChord(ic, KeyEvent.KEYCODE_Z, ctrl)
            "redo" -> sendChord(ic, KeyEvent.KEYCODE_Z, ctrl or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON)
        }
        expectUnknown()
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        schedulePredictions()
    }

    override fun runPluginAction(pluginId: String, index: Int) {
        val plugin = PluginRepository.active.firstOrNull { it.id == pluginId } ?: return
        val a = plugin.actions.getOrNull(index) ?: return
        HapticsEngine.keyPress(this, inputView, settings, false)
        val ic = currentInputConnection ?: return
        val clip = firstTextClip()
        runCatching {
            when (a.type) {
                PluginActionType.INSERT -> {
                    val sel = ic.getSelectedText(0)?.toString().orEmpty()
                    commitText(PluginTemplates.expand(a.text, sel, clip))
                    kb.pluginStatus = "✓ ${tr(a.title)}"
                }
                PluginActionType.TRANSFORM -> {
                    val t = takeTarget(ic, a.scope)
                    if (t == null) {
                        kb.pluginStatus = tr("Нет текста для «{0}»", tr(a.title))
                    } else {
                        replaceTarget(ic, t, PluginTransforms.apply(a, t.text))
                        kb.pluginStatus = "✓ ${tr(a.title)}"
                    }
                }
                PluginActionType.KEY -> {
                    pluginKey(ic, a.key)
                    kb.pluginStatus = "✓ ${tr(a.title)}"
                }
                PluginActionType.HTTP -> {
                    val t = takeTarget(ic, a.scope)
                    kb.pluginStatus = "⏳ ${tr(a.title)}…"
                    serviceScope.launch {
                        val r = PluginHttp.run(a, t?.text.orEmpty(), clip)
                        val ic2 = currentInputConnection ?: return@launch
                        r.onSuccess { out ->
                            if (a.output == "replace" && t != null && targetStillValid(ic2, t)) replaceTarget(ic2, t, out)
                            else commitText(out)
                            kb.pluginStatus = "✓ ${tr(a.title)}"
                        }.onFailure { kb.pluginStatus = "✕ ${tr(a.title)}: ${it.message ?: tr("ошибка сети")}" }
                    }
                }
            }
        }.onFailure { kb.pluginStatus = "✕ ${tr(a.title)}: ${it.message ?: tr("ошибка")}" }
    }

    // ------------------------------------------------------------------ ScriptBridge: что могут скрипты модов

    override fun scriptCommit(text: String) = commitText(text)

    override fun scriptDelete(before: Int, after: Int) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        ic.deleteSurroundingText(before, after)
        expectUnknown()
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        schedulePredictions()
    }

    override fun scriptTextBefore(n: Int): String = currentInputConnection?.timedBefore(n, "scriptTextBefore")?.toString().orEmpty()

    override fun scriptTextAfter(n: Int): String = currentInputConnection?.timedAfter(n, "scriptTextAfter")?.toString().orEmpty()

    override fun scriptSelected(): String = currentInputConnection?.getSelectedText(0)?.toString().orEmpty()

    override fun scriptSetSelection(start: Int, end: Int) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        ic.setSelection(max(0, start), max(0, end))
        expectUnknown()
        schedulePredictions()
    }

    override fun scriptKey(name: String) {
        val ic = currentInputConnection ?: return
        when (name) {
            "space" -> typeSpace()
            "backspace", "delete" -> deleteBackward()
            "shift" -> toggleShift()
            "language", "globe" -> toggleLanguage()
            else -> if (name.startsWith(FullLayouts.SLOT_COMMAND)) {
                useLayoutSlot(name.removePrefix(FullLayouts.SLOT_COMMAND).toIntOrNull() ?: return)
            } else pluginKey(ic, name)
        }
    }

    /** beta 69: a [SLOT:n] key switches the keyboard to the saved layout n. */
    private fun useLayoutSlot(n: Int) {
        val problem = LayoutSlots.use(this, settings.userLayoutMap, kb.language, n)
        HapticsEngine.tick(this, inputView, settings)
        Toast.makeText(this, problem ?: tr("Layout {0}", n), Toast.LENGTH_SHORT).show()
    }

    /** beta 69: letters typed while a text style is on; typed as plain text, the word predictor does not follow them. */
    private fun typeStyled(text: String) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        tokenHasSymbol = true
        ic.beginBatchEdit()
        try {
            icCommit(ic, text)
        } finally {
            ic.endBatchEdit()
        }
    }

    /**
     * beta 69: the word around the cursor, selected. Like the editing panel's word, but a word written in a text style counts as well:
     * its letters are outside the basic plane (two chars each), circled or marked with combining lines.
     */
    private fun styleSelectWord(ic: InputConnection): Boolean {
        val sel = teSelection(ic) ?: return false
        val before = ic.timedBefore(80, "styleSelectWord")?.toString().orEmpty()
        val after = ic.timedAfter(80, "styleSelectWord")?.toString().orEmpty()
        fun inWord(c: Char): Boolean {
            if (c.isLetterOrDigit() || c.isSurrogate() || c == '_' || c == '\'' || c == '\u2019') return true
            val t = Character.getType(c)
            return t == Character.NON_SPACING_MARK.toInt() || t == Character.OTHER_SYMBOL.toInt() || t == Character.OTHER_NUMBER.toInt()
        }
        var b0 = before.length
        while (b0 > 0 && inWord(before[b0 - 1])) b0--
        // the 80 characters may start in the middle of a letter written with two chars
        if (b0 == 0 && before.isNotEmpty() && before[0].isLowSurrogate()) b0 = 1
        var a0 = 0
        while (a0 < after.length && inWord(after[a0])) a0++
        if (a0 > 0 && after[a0 - 1].isHighSurrogate()) a0--
        val from = sel.first - (before.length - b0)
        val to = sel.second + a0
        if (to <= from) return false
        ic.setSelection(from, to)
        return true
    }

    /** beta 69: the selection (or the word at the cursor) written in the text style, or made plain. A word is not left selected. */
    private fun applyTextStyle(ic: InputConnection, styleId: String) {
        finishComposing(ic)
        val hadSelection = !ic.getSelectedText(0).isNullOrEmpty()
        if (!hadSelection && !styleSelectWord(ic)) return
        val text = ic.getSelectedText(0)?.toString().orEmpty()
        if (text.isEmpty()) return
        val out = if (styleId == "plain") TextStyles.plain(text) else TextStyles.apply(styleId, text)
        val sel = teSelection(ic)
        if (out != text) {
            ic.commitText(out, 1)
            // a selection stays selected, so another style can be tried on the same text; a word ends with the cursor behind it
            if (hadSelection && sel != null) ic.setSelection(sel.first, sel.first + out.length)
        } else if (!hadSelection && sel != null) {
            ic.setSelection(sel.second, sel.second)
        }
        tapWord = null
        undo = null
        lastTypedChar = null
        expectUnknown()
    }

    override fun scriptLanguage(): String = kb.language.id

    override fun scriptSetLanguage(id: String): Boolean {
        val lang = Languages.byId(id) ?: return false
        setLanguage(lang)
        return true
    }

    override fun scriptShift(): String = when (kb.shift) {
        ShiftState.OFF -> "off"
        ShiftState.SINGLE -> "single"
        ShiftState.CAPS_LOCK -> "caps"
    }

    override fun scriptSetShift(state: String) {
        kb.shift = when (state.lowercase()) {
            "single", "on" -> ShiftState.SINGLE
            "caps", "lock" -> ShiftState.CAPS_LOCK
            else -> ShiftState.OFF
        }
    }

    override fun scriptField(): Map<String, Any?> {
        val info = currentInputEditorInfo
        val type = info?.inputType ?: 0
        return mapOf(
            "package" to (info?.packageName ?: ""),
            "inputType" to type,
            "password" to flags.isPassword,
            "multiLine" to ((type and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0),
            "action" to when (kb.enterAction) {
                EditorInfo.IME_ACTION_SEARCH -> "search"
                EditorInfo.IME_ACTION_SEND -> "send"
                EditorInfo.IME_ACTION_GO -> "go"
                EditorInfo.IME_ACTION_DONE -> "done"
                EditorInfo.IME_ACTION_NEXT -> "next"
                else -> "enter"
            },
            "hint" to (info?.hintText?.toString() ?: "")
        )
    }

    override fun scriptOpenPanel(id: String) {
        if (id.startsWith("plugin:")) {
            // "plugin:<id плагина>/<id панели>" — сразу нужная вкладка
            val spec = id.removePrefix("plugin:")
            kb.pluginTab = if ('/' in spec) "${spec.substringBefore('/')}#p:${spec.substringAfter('/')}" else "$spec#a"
            if (kb.panel != ActivePanel.PLUGINS) togglePanel(ActivePanel.PLUGINS)
            return
        }
        val panel = when (id.lowercase()) {
            "emoji" -> ActivePanel.EMOJI
            "clipboard" -> ActivePanel.CLIPBOARD
            "text_edit", "edit", "editing" -> ActivePanel.TEXT_EDIT
            "text_style", "style", "styles" -> ActivePanel.TEXT_STYLE
            "translate", "translator" -> ActivePanel.TRANSLATE
            "gif" -> ActivePanel.GIF
            "voice" -> ActivePanel.VOICE
            "plugins" -> ActivePanel.PLUGINS
            else -> ActivePanel.KEYBOARD
        }
        if (panel == ActivePanel.KEYBOARD) {
            if (kb.panel == ActivePanel.VOICE) voice.stop()
            kb.panel = ActivePanel.KEYBOARD
            kb.toolbarOpen = false
        } else if (kb.panel != panel) togglePanel(panel)
    }

    override fun scriptStatus(text: String) {
        kb.pluginStatus = text
    }

    override fun scriptVibrate(ms: Int) {
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= 31) (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            else @Suppress("DEPRECATION") (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
            vib.vibrate(VibrationEffect.createOneShot(ms.toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    override fun scriptClipboard(): List<String> = (kb.pinnedClips + kb.clipboard).distinct().filter { !ClipImages.isImage(it) && !LongTexts.isLong(it) }

    override fun scriptCopy(text: String) {
        runCatching { clipboardManager?.setPrimaryClip(android.content.ClipData.newPlainText("plugin", text)) }
    }

    /** Подсказки, которые мод показал со своим обработчиком выбора, и сама эта строка подсказок. */
    private var scriptPick: ((String, Int) -> Unit)? = null
    private var scriptPickRow: List<SuggestionChipModel>? = null

    override fun scriptSuggestions(words: List<String>, pick: ((String, Int) -> Unit)?) {
        val w = words.filter { it.isNotBlank() }
        val row = listOf(
            w.getOrNull(1)?.let { SuggestionChipModel(it, it, isKeepExact = true) } ?: SuggestionChipModel.EMPTY,
            w.getOrNull(0)?.let { SuggestionChipModel(it, it, isPrimary = true, isKeepExact = true) } ?: SuggestionChipModel.EMPTY.copy(isPrimary = true),
            w.getOrNull(2)?.let { SuggestionChipModel(it, it, isKeepExact = true) } ?: SuggestionChipModel.EMPTY
        )
        kb.suggestions = row
        scriptPick = pick
        scriptPickRow = if (pick != null) row else null
    }

    override fun scriptHide() = requestHideSelf(0)

    /** Своё «набираемое» слово мода (подчёркнутое, как у обычного набора): так моды делают свои способы ввода. */
    override fun scriptSetComposing(text: String) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        ic.setComposingText(text, 1)
        expectUnknown()
    }

    override fun scriptFinishComposing() {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        ic.finishComposingText()
        expectUnknown()
        schedulePredictions()
    }

    override fun scriptCursor(): List<Int> {
        val ic = currentInputConnection ?: return emptyList()
        val et = runCatching { ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0) }.getOrNull() ?: return emptyList()
        return listOf(et.startOffset + et.selectionStart, et.startOffset + et.selectionEnd)
    }

    override fun scriptAllText(): String {
        val ic = currentInputConnection ?: return ""
        val et = runCatching {
            ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest().apply { hintMaxChars = 100_000 }, 0)
        }.getOrNull()
        et?.text?.let { return it.toString() }
        return scriptTextBefore(50_000) + scriptSelected() + scriptTextAfter(50_000)
    }

    override fun scriptReplaceSelection(text: String) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        ic.commitText(text, 1)
        expectUnknown()
        schedulePredictions()
    }

    override fun scriptReplaceAll(text: String) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        ic.beginBatchEdit()
        ic.performContextMenuAction(android.R.id.selectAll)
        ic.commitText(text, 1)
        ic.endBatchEdit()
        expectUnknown()
        schedulePredictions()
    }

    /** Настоящее нажатие клавиши (с Ctrl, Alt, Shift, Meta): Ctrl+Z, Ctrl+B, F5, стрелки — что поймёт приложение. */
    override fun scriptSendKey(code: Int, meta: Int) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        val now = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta))
        expectUnknown()
    }

    override fun scriptEditorAction(name: String) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        val action = when (name.lowercase()) {
            "search" -> EditorInfo.IME_ACTION_SEARCH
            "send" -> EditorInfo.IME_ACTION_SEND
            "go" -> EditorInfo.IME_ACTION_GO
            "next" -> EditorInfo.IME_ACTION_NEXT
            "previous" -> EditorInfo.IME_ACTION_PREVIOUS
            else -> EditorInfo.IME_ACTION_DONE
        }
        ic.performEditorAction(action)
    }

    /** Картинка от мода — как картинка из буфера: файлом в папке буфера и через commitContent. */
    override fun scriptCommitImage(bytes: ByteArray, mime: String): Boolean {
        val info = currentInputEditorInfo ?: return false
        val ic = currentInputConnection ?: return false
        if (EditorInfoCompat.getContentMimeTypes(info).none { ClipDescription.compareMimeTypes(mime, it) }) return false
        return runCatching {
            val dir = java.io.File(filesDir, "clips").apply { mkdirs() }
            dir.listFiles { f -> f.name.startsWith("mod_") && System.currentTimeMillis() - f.lastModified() > 3_600_000L }?.forEach { it.delete() }
            val ext = mime.substringAfter('/').substringBefore('+').ifEmpty { "png" }
            val f = java.io.File(dir, "mod_${System.currentTimeMillis()}.$ext")
            f.writeBytes(bytes)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
            val content = InputContentInfoCompat(uri, ClipDescription("image", arrayOf(mime)), null)
            InputConnectionCompat.commitContent(ic, info, content, InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
        }.getOrDefault(false)
    }

    /** Куда вернуться, когда поле ввода мода закроется: на панель мода или к клавиатуре. */
    private var promptBack = ActivePanel.KEYBOARD

    /** Поле ввода мода: клавиатура печатает в него, пока оно открыто. */
    override fun scriptPrompt(open: Boolean) {
        if (open) {
            if (kb.panel == ActivePanel.VOICE) voice.stop()
            if (kb.panel != ActivePanel.SCRIPT_INPUT) promptBack = kb.panel
            kb.symbolsPage = 0
            kb.panel = ActivePanel.SCRIPT_INPUT
            kb.toolbarOpen = false
            schedulePredictions()
        } else if (kb.panel == ActivePanel.SCRIPT_INPUT) {
            kb.panel = promptBack
        }
    }

    override fun scriptPromptDone(submit: Boolean) {
        // обработчик мог сразу открыть следующее поле (диалог в несколько шагов) — тогда остаёмся в нём
        val reopened = if (submit) ScriptHost.promptSubmit() else ScriptHost.promptClosed()
        if (!reopened && kb.panel == ActivePanel.SCRIPT_INPUT) kb.panel = promptBack
    }

    override fun commitGif(gif: TenorGifResult) {
        HapticsEngine.keyPress(this, inputView, settings, false)
        val info = currentInputEditorInfo ?: return
        val ic = currentInputConnection ?: return
        val supports = EditorInfoCompat.getContentMimeTypes(info).any {
            ClipDescription.compareMimeTypes(it, "image/gif") || ClipDescription.compareMimeTypes(it, "image/*")
        }
        if (!supports) {
            commitText("${gif.fullGifUrl} ")
            Toast.makeText(this, tr("Поле не принимает GIF — вставлена ссылка"), Toast.LENGTH_SHORT).show()
            return
        }
        serviceScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(cacheDir, "gifs").apply { mkdirs() }
                    val file = File(dir, "gif_${gif.id}.gif")
                    if (!file.exists() || file.length() == 0L) {
                        URL(gif.fullGifUrl).openStream().use { input -> file.outputStream().use { input.copyTo(it) } }
                    }
                    val uri = FileProvider.getUriForFile(this@ComposeKeyboardService, "$packageName.fileprovider", file)
                    val content = InputContentInfoCompat(uri, ClipDescription(gif.title, arrayOf("image/gif")), Uri.parse(gif.fullGifUrl))
                    uri to content
                }.getOrNull()
            }
            val committed = ok != null && InputConnectionCompat.commitContent(
                ic, info, ok.second, InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null
            )
            if (!committed) commitText("${gif.fullGifUrl} ")
        }
    }
}

/**
 * Невидимая поверхность в 1 px под окном клавиатуры. Когда клавиатура размывает приложение и при этом всё время
 * перерисовывается (анимированные моды), система (замечено на Android 17, Pixel) «запекает» картинку приложения
 * вместе с размытием в кэш и при вводе на кадр показывает этот старый кэш: набранный текст исчезает и появляется.
 * Так система делает, только если между приложением и размывающим окном нет других слоёв — этот слой и есть
 * «другой»: кэш строится обычным образом, без размытия, и мигание пропадает.
 */
private class BlurGuard(context: Context) : android.view.SurfaceView(context), android.view.SurfaceHolder.Callback {
    init {
        holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
        holder.addCallback(this)
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun paint(h: android.view.SurfaceHolder) {
        val c = runCatching { h.lockCanvas() }.getOrNull() ?: return
        try {
            // почти прозрачный пиксель: слой с пустым буфером система может не учитывать
            c.drawColor(AndroidColor.argb(1, 0, 0, 0), android.graphics.PorterDuff.Mode.SRC)
        } finally {
            runCatching { h.unlockCanvasAndPost(c) }
        }
    }

    override fun surfaceCreated(holder: android.view.SurfaceHolder) = paint(holder)
    override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) = paint(holder)
    override fun surfaceDestroyed(holder: android.view.SurfaceHolder) = Unit
}
