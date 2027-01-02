package com.expressive.keyboard

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.ui.graphics.toArgb
import java.net.HttpURLConnection
import java.net.URL

// ============================================================================
// 14. МОДЫ: JAVASCRIPT-СКРИПТЫ ПЛАГИНОВ
// Плагин с полем "script" (или файл .js / архив .zip) получает свою песочницу JavaScript
// (ES6, без доступа к Java-классам и файлам) и объект kb: события клавиатуры, ввод и
// чтение текста, свои кнопки, панели, клавиши-команды, хранилище, сеть, таймеры, иконки.
// Каждый вызов ограничен по времени — зависший скрипт не подвесит клавиатуру.
// Полное описание API — PLUGINS.md.
// ============================================================================

/** То, что скрипты могут попросить у сервиса клавиатуры. Реализует ComposeKeyboardService. */
interface ScriptBridge {
    fun scriptCommit(text: String)
    fun scriptDelete(before: Int, after: Int)
    fun scriptTextBefore(n: Int): String
    fun scriptTextAfter(n: Int): String
    fun scriptSelected(): String
    fun scriptSetSelection(start: Int, end: Int)
    fun scriptKey(name: String)
    fun scriptLanguage(): String
    fun scriptSetLanguage(id: String): Boolean
    fun scriptShift(): String
    fun scriptSetShift(state: String)
    fun scriptField(): Map<String, Any?>
    fun scriptOpenPanel(id: String)
    fun scriptStatus(text: String)
    fun scriptVibrate(ms: Int)
    fun scriptClipboard(): List<String>
    fun scriptCopy(text: String)
    /** pick — свой обработчик выбора подсказки (слово, номер); null — подсказка просто вставляется. */
    fun scriptSuggestions(words: List<String>, pick: ((String, Int) -> Unit)? = null)
    fun scriptHide()
    fun scriptSetComposing(text: String) {}
    fun scriptFinishComposing() {}
    /** [начало, конец] выделения в поле; пусто — поле не сказало. */
    fun scriptCursor(): List<Int> = emptyList()
    fun scriptAllText(): String = ""
    fun scriptReplaceSelection(text: String) {}
    fun scriptReplaceAll(text: String) {}
    fun scriptSendKey(code: Int, meta: Int) {}
    fun scriptEditorAction(name: String) {}
    fun scriptCommitImage(bytes: ByteArray, mime: String): Boolean = false
    /** Открыть (true) или закрыть поле ввода мода. */
    fun scriptPrompt(open: Boolean) {}
}

@Immutable
data class ScriptButton(val pluginId: String, val id: String, val title: String, val icon: String, val toolbar: Boolean)

@Immutable
data class ScriptPanel(val pluginId: String, val id: String, val title: String, val icon: String)

/** Ссылка на функцию скрипта (обработчик нажатия в панели). */
@Stable
class ScriptCall internal constructor(
    val pluginId: String,
    internal val fn: PluginScriptFunction,
    internal val runtime: PluginScriptRuntime
) {
    /** 12.3.0 beta 10: the panel this handler was rendered in and its place in that render, so the game process can find the same button again. */
    internal var panelId: String? = null
    internal var ordinal = 0
}

/** Элементы панели, которую рисует скрипт: render() возвращает массив таких объектов. */
@Immutable
sealed interface UiNode {
    data class Text(
        val text: String, val size: Float, val bold: Boolean, val color: Int?, val center: Boolean,
        val align: String = "start", val maxLines: Int = Int.MAX_VALUE, val mono: Boolean = false, val italic: Boolean = false
    ) : UiNode
    data class Button(
        val text: String, val icon: String, val accent: Boolean, val wide: Boolean, val action: ScriptCall?, val value: Any?,
        val color: Int? = null, val textColor: Int? = null, val longAction: ScriptCall? = null, val disabled: Boolean = false
    ) : UiNode
    /** Поле ввода: по нажатию клавиатура печатает в него (onChange — на каждую букву, onSubmit — по ✓/Enter). */
    data class Input(
        val title: String, val hint: String, val value: String, val onSubmit: ScriptCall?, val onChange: ScriptCall?
    ) : UiNode
    data class Toggle(val text: String, val checked: Boolean, val action: ScriptCall?) : UiNode
    data class Slider(val text: String, val value: Float, val min: Float, val max: Float, val step: Float, val action: ScriptCall?) : UiNode
    /** value null — бесконечная полоса «работаю». */
    data class Progress(val value: Float?) : UiNode
    object Divider : UiNode
    data class Box(
        val children: List<UiNode>, val color: Int?, val radius: Float, val padding: Float, val border: Int?,
        val action: ScriptCall?, val value: Any?
    ) : UiNode
    data class Tabs(val items: List<GridItem>, val selected: Any?, val action: ScriptCall?) : UiNode
    /** Холст: элементы как у kb.overlay (координаты от угла холста); onTap(x, y) — касание. */
    data class Canvas(val height: Float, val items: List<OverlayItem>, val action: ScriptCall?) : UiNode
    data class Scroll(val children: List<UiNode>, val horizontal: Boolean, val height: Float) : UiNode
    data class Row(val children: List<UiNode>) : UiNode
    data class Column(val children: List<UiNode>) : UiNode
    /** columns > 0 — ровно столько колонок одинаковой ширины (калькулятор не «прыгает» на другом dpi). */
    data class Grid(
        val items: List<GridItem>, val minWidth: Float, val height: Float, val action: ScriptCall?,
        val columns: Int = 0
    ) : UiNode
    data class Spacer(val size: Float) : UiNode
    data class Image(val src: String, val size: Float, val action: ScriptCall?, val value: Any?) : UiNode
    data class Error(val message: String) : UiNode
}

@Immutable
data class GridItem(val text: String, val icon: String, val value: Any?)

/** Строка журнала мода: время, уровень (0 debug, 1 info, 2 warn, 3 error) и текст. */
class ScriptLogLine(val at: Long, val level: Int, val text: String)

/** Счётчики вызовов скрипта для диагностики в карточке мода. */
internal class ScriptStats {
    var calls = 0L
    var totalMs = 0L
    var maxMs = 0L
    var slowest = ""
    var slow = 0L
    var timeouts = 0L
    var errors = 0L
    /** 12.2.0 beta 20: the speed meter of PocketKey. Per kind of call (frame, press, button, ...): calls, total nanoseconds, longest call in nanoseconds. */
    val byEvent = HashMap<String, LongArray>()
}

/** Options of kb.screenOpen({ shape: "pill" }). */
private class PillOptions(val animIn: String, val animOut: String, val timeoutMs: Long, val overApps: Boolean)

private class Mod(val plugin: KeyboardPlugin) {
    /** 12.2.0 beta 60: when the Lua heap of this plugin was last counted (uptime ms). */
    var heapAt = 0L
    /** 12.3.0 beta 55: the scene pictures last made known after a kb.scene call, and when. */
    var sceneTextures: Collection<String>? = null
    var sceneTexturesAt = 0L
    lateinit var runtime: PluginScriptRuntime
    /** 12.3.0 beta 64: the background tasks of this plugin (kb.task); made on the first one. */
    var tasks: PluginTasks? = null
    val handlers = HashMap<String, MutableList<PluginScriptFunction>>()
    val commands = HashMap<String, PluginScriptFunction>()
    val buttons = LinkedHashMap<String, Pair<ScriptButton, PluginScriptFunction?>>()
    val panels = LinkedHashMap<String, Pair<ScriptPanel, PluginScriptFunction?>>()
    val timers = HashMap<Int, Runnable>()
    /** Таймеры, которые сработали, пока клавиатура скрыта: ждут показа, а не крутят процесс в фоне. */
    val parked = ArrayList<Runnable>()
    var nextTimer = 1
    /** Что мод рисует поверх клавиатуры (kb.overlay). */
    var overlay: List<OverlayItem> = emptyList()
    /** Что мод рисует под клавишами, поверх фона клавиатуры (kb.background). */
    var background: List<OverlayItem> = emptyList()
    /** 12.1.0 beta 79: the ids of the 3D layers that stood over the keys when this mod's screen opened (see ScriptHost.closeScreen). */
    var screenGl: Set<String> = emptySet()
    /** Раскладки, заданные на лету (kb.setLayout). */
    val layouts = HashMap<String, List<KeyRow>>()
    /** Сколько раз мод не уложился во время: после трёх раз его обработчики отключаются до перезагрузки. */
    var timeouts = 0
    val stats = ScriptStats()
    var lastSlowLogAt = 0L
    /** Время последних запросов kb.http — не больше 20 в минуту. */
    val httpTimes = ArrayDeque<Long>()
    /** Оформление, заданное на лету (kb.setSkin). */
    var skin: KeyboardSkin? = null
    /** Время последних запросов kb.ai — не больше 10 в минуту. */
    val aiTimes = ArrayDeque<Long>()
    /** Звуки, которые мод сейчас играет (kb.playAudio). */
    val players = HashMap<Int, ModVoice>()
    var nextPlayer = 1
    /** 12.1.0 beta 75: where the listener is (kb.audioListener); a sound with a `pos` is placed against it. */
    val listener = SpatialAudio.Listener()
    var listenerSet = false
    var placedLogged = 0
    /** 12.1.0 beta 76, pathfinding: grids and waypoint graphs a plugin made (kb.path in Lua), by handle. */
    val pathGrids = HashMap<Int, PathGrid>()
    val pathGraphs = HashMap<Int, PathGraph>()
    var nextPath = 1
    var pathLogged = 0
    var pathFailLogged = 0
    var pathSlowLogged = 0
    /** Одна реверберация на мод: голоса с reverb > 0 отправляют в неё сигнал. */
    val reverb = ModReverb()
    /** Мод хочет касания по клавиатуре (kb.captureTouches): пока так, печатать нельзя. */
    var touches = false
    /** Зона перехвата {x, y, w, h} в dp (null — вся клавиатура) и угол кнопки ✕. */
    var touchZone: FloatArray? = null
    var touchExit = "topEnd"
    /** Мод включил kb.panZoom: клавиатура сама двигает и масштабирует группы world: true. */
    var panZoom = false
    /** Когда мод последний раз не уложился во время: старые штрафы за медленные вызовы сгорают. */
    var lastTimeoutAt = 0L
    /** Мод отключён хостом за три превышения лимита подряд: его обработчики и таймеры сняты до перезагрузки. */
    var stopped = false
    /** Эффекты клавиш (kb.keyEffects). */
    var keyFx: Map<String, KeyFx> = emptyMap()
    /** Мод слушает микрофон (kb.audio.start). */
    var audio = false
    /** When the mod last called an API that needs a sensitive permission (for the security indicator). */
    val used = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** 12.1.0 beta 6: how many times the keyboard gave this mod something sensitive since it loaded (counts only, for the security list). */
    val counts = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
    fun has(p: String) = p in plugin.permissions
}

object ScriptHost {
    /**
     * 12.1.0 alpha 24: how long each plugin script took to start in this run (runtime creation, prelude and the script's own top level),
     * for the share report. Written on the thread that loads the plugins, read when the report is built.
     */
    private val loadTimes: MutableMap<String, String> = java.util.Collections.synchronizedMap(LinkedHashMap())

    internal fun loadTimesLine(): String? = synchronized(loadTimes) {
        if (loadTimes.isEmpty()) null else "Plugin scripts (start of each, this run): " + loadTimes.values.joinToString("; ")
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO + BackgroundErrors)
    private var mods: Map<String, Mod> = emptyMap()
    private var appContext: Context? = null

    /** 12.3.0 beta 17: the cache folder for GPU work outside the keyboard screen. */
    internal fun cacheFolder(): java.io.File? = appContext?.cacheDir

    @Volatile var bridge: ScriptBridge? = null

    var buttons by mutableStateOf<List<ScriptButton>>(emptyList())
        private set
    var panels by mutableStateOf<List<ScriptPanel>>(emptyList())
        private set
    /** Увеличивается по kb.refresh() — панели скриптов перерисовываются. */
    var renderTick by mutableIntStateOf(0)
        private set
    /** Журнал скриптов: console.log, ошибки и время работы. */
    val logs = mutableStateMapOf<String, List<ScriptLogLine>>()
    /** Моды, которые хост сам отключил (id -> причина): экран плагинов показывает это в карточке. Сбрасывается при перезагрузке мода. */
    val stoppedMods = mutableStateMapOf<String, String>()
    /** Всё, что моды рисуют поверх клавиатуры. */
    var overlayItems by mutableStateOf<List<OverlayItem>>(emptyList())
        private set
    /** Всё, что моды рисуют под клавишами. */
    var backgroundItems by mutableStateOf<List<OverlayItem>>(emptyList())
        private set
    /** Есть подписчики на "frame" — клавиатура шлёт кадры анимации. */
    var wantsFrames by mutableStateOf(false)
        private set
    /** Раскладки из kb.setLayout: важнее раскладок из манифестов плагинов. */
    var layoutOverrides by mutableStateOf<Map<String, List<KeyRow>>>(emptyMap())
        private set
    /** Оформление из kb.setSkin: важнее выбранного в настройках. */
    var skinOverride by mutableStateOf<KeyboardSkin?>(null)
        private set
    /**
     * Поле пароля или режим инкогнито: события с набираемым текстом и буфером (key, word, suggest, press,
     * start, clipboard) модам не приходят — даже с разрешением read_text.
     */
    @Volatile var privateMode = false
        set(value) {
            if (field == value) return
            field = value
            main.post { syncDevices() }
        }

    /** Открыт голосовой ввод: микрофон нужен ему, моды его не занимают. */
    var voiceBusy = false
        set(value) {
            if (field == value) return
            field = value
            syncDevices()
        }

    // --- поле ввода мода (kb.prompt, элемент input)
    private class Prompt(val m: Mod, val onSubmit: PluginScriptFunction?, val onChange: PluginScriptFunction?, val call: ScriptCall?, val change: ScriptCall?)
    private var prompt: Prompt? = null
    var promptTitle by mutableStateOf("")
        private set
    var promptHint by mutableStateOf("")
        private set
    var promptText by mutableStateOf("")
        private set

    /** Мод перехватывает касания клавиатуры (kb.captureTouches) — слой мода ловит их вместо клавиш. */
    var touchCapture by mutableStateOf(false)
        private set
    var touchZone by mutableStateOf<FloatArray?>(null)
        private set
    var touchExit by mutableStateOf("topEnd")
        private set

    /**
     * Свой экран мода (kb.screenOpen): null — обычная клавиатура, "fullscreen" — на весь экран,
     * "floating" — плавающая панель над приложением. Вид задаёт поле display в манифесте, одновременно открыт один экран.
     */
    var screenMode by mutableStateOf<String?>(null)
        private set
    /** Полный экран: клавиши остаются внизу (true) или убраны совсем (false). */
    var screenKeys by mutableStateOf(true)
        private set
    /** 12.1.0 beta 24: the full-screen screen is drawn by the game Activity (GameActivity), not by the keyboard window. */
    var screenInActivity by mutableStateOf(false)
        private set
    /** Панель мода (kb.addPanel), которую показывает экран; для плавающей панели обязательна. */
    var screenPanel by mutableStateOf<ScriptPanel?>(null)
        private set
    /** Размер плавающей панели {ширина, высота} в dp; null — по умолчанию. */
    var screenSize by mutableStateOf<FloatArray?>(null)
        private set
    var screenExit by mutableStateOf("topEnd")
        private set
    /** The floating screen is a pill: no title row, no ✕, a swipe dismisses it. */
    var screenPill by mutableStateOf(false)
        private set
    var screenAnimIn by mutableStateOf("spring")
        private set
    var screenAnimOut by mutableStateOf("fade")
        private set
    /** Milliseconds until the pill leaves by itself; 0 = stays. */
    var screenTimeout by mutableStateOf(0L)
        private set
    /** Grows with every screenOpen, so the timeout starts again. */
    var screenSerial by mutableIntStateOf(0)
        private set
    /** Set while the pill plays its leaving animation: the close reason it will report. */
    var screenLeaving by mutableStateOf<String?>(null)
        private set
    /** The open pill lives in its own window over other apps (PillOverlay), not in the keyboard window. */
    var screenOverlay by mutableStateOf(false)
        private set
    val screenOwnerId: String? get() = screenOwner?.plugin?.id
    private var overlayAskedAt = 0L
    private var pillBlockedMod: String? = null
    private var pillBlockedUntil = 0L

    /** Asks the pill to animate out, then ScreenFrame calls closeScreen. Other screens close at once. */
    fun leaveScreen(reason: String) {
        if (screenOwner == null) return
        if (screenPill && screenMode == "floating") {
            if (screenLeaving == null) screenLeaving = reason
        } else closeScreen(reason)
    }

    /** Opens Android's "Display over other apps" page. Only from the visible keyboard, at most twice a minute. */
    private fun askOverlay() {
        val ctx = appContext ?: return
        val now = android.os.SystemClock.uptimeMillis()
        if (!shown || android.provider.Settings.canDrawOverlays(ctx) || (overlayAskedAt != 0L && now - overlayAskedAt < 30_000L)) return
        overlayAskedAt = now
        runCatching {
            ctx.startActivity(
                android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + ctx.packageName))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** A plugin that may draw over apps keeps getting media and notification events while the keyboard is closed. */
    private fun overApps(m: Mod) = m.has("overlay") && appContext?.let { android.provider.Settings.canDrawOverlays(it) } == true

    private fun resizeScreen(m: Mod, w: Float, h: Float) {
        if (screenOwner !== m || screenMode != "floating" || !w.isFinite() || !h.isFinite()) return
        screenSize = floatArrayOf(w.coerceIn(160f, 600f), h.coerceIn(if (screenPill) 48f else 120f, if (screenPill) 200f else 700f))
    }
    /**
     * Landscape full screen on a portrait display: 90 (phone turned counterclockwise), -90 (clockwise) or 0.
     * The whole keyboard window is drawn on a landscape canvas turned by this angle (see ScreenTurn).
     */
    var screenTurn by mutableIntStateOf(0)
        private set
    private var screenOwner: Mod? = null

    /** Обёртки на промисах поверх функций с обратным вызовом: kb.fetch(url).then(...). */
    private val PRELUDE = """
        (function () {
          var storage = kb.storage;
          var read = storage.get, write = storage.set;
          var parse = JSON.parse, stringify = JSON.stringify;
          storage.get = function (key, fallback) {
            var raw = read(key);
            return raw === null ? fallback : parse(raw);
          };
          storage.set = function (key, value) { write(key, stringify(value)); };
          function later(fn) { return new Promise(fn); }
          function done(res, rej) { return function (e, r) { if (e) rej(new Error(e)); else res(r); }; }
          kb.fetch = function (url, o) {
            var q = {}; o = o || {};
            for (var k in o) q[k] = o[k];
            q.url = url;
            return later(function (res, rej) { kb.http(q, done(res, rej)); });
          };
          kb.ask = function (prompt, text) { return later(function (res, rej) { kb.ai({ prompt: prompt, text: text || "" }, done(res, rej)); }); };
          kb.translateAsync = function (text, to) { return later(function (res, rej) { kb.translate(text, to, done(res, rej)); }); };
          kb.sleep = function (ms) { return later(function (res) { setTimeout(res, ms || 0); }); };
          kb.input = function (o) { return later(function (res) { kb.prompt(o || {}, res); }); };
        })();
    """.trimIndent()

    /** Вторая часть prelude (kb.require, kb.saves…) лежит файлом в assets: её же гоняет проверка плагинов в CI. */
    private var extraPrelude: String? = null

    private fun preludeExtra(ctx: Context): String = extraPrelude ?: runCatching {
        ctx.assets.open("kb/prelude-extra.js").bufferedReader().use { it.readText() }
    }.getOrDefault("").also { extraPrelude = it }

    private const val CALL_BUDGET_MS = 300L
    private const val LOAD_BUDGET_MS = 2000L
    /**
     * 12.1.0: a "frame" call has its own, much shorter limit (before, it got the same 300 ms as a button press, so one slow frame
     * froze typing and touch for that long). A mod that sets callBudgetMs above 300 keeps what it asked for. Off switch:
     * Diagnostics → Performance → Short frame limit.
     */
    private const val FRAME_LIMIT_MS = 50L
    /** A frame that takes longer than this makes the ticker rest for twice as long as the frame took (see ScriptFrameTicker). */
    const val FRAME_SOFT_MS = 8L
    private const val MAX_TIMERS = 64
    /** События, которые показывают набираемый текст или буфер, приходят только плагинам с разрешением. */
    private val EVENT_PERMS = mapOf(
        "key" to "read_text", "word" to "read_text", "suggest" to "read_text", "start" to "read_text", "press" to "read_text",
        "selection" to "read_text", "pick" to "read_text", "voice" to "read_text", "autocorrect" to "read_text", "glide" to "read_text",
        // координаты пальца на клавиатуре — это и есть набираемый текст
        "pointer" to "read_text",
        // темп набора (без букв): по времени нажатий тоже видно, как человек печатает
        "typing" to "read_text",
        "clipboard" to "clipboard",
        "tilt" to "sensors", "gyro" to "sensors", "shake" to "sensors", "audio" to "microphone", "app" to "app_info",
        "media" to "media", "notification" to "notifications"
    )

    private const val MAX_LOG_LINES = 300
    private const val MAX_LOG_PER_SECOND = 60
    private const val SLOW_CALL_MS = 120L
    private val logRate = HashMap<String, LongArray>()

    fun log(pluginId: String, line: String) =
        logAt(pluginId, if (line.startsWith("✕")) 3 else if (line.startsWith("⏸")) 2 else 1, line)

    /** level: 0 debug, 1 info, 2 warn, 3 error. Ошибки пишутся всегда, остальное — не больше 60 строк в секунду на мод. */
    fun logAt(pluginId: String, level: Int, text: String) {
        val now = System.currentTimeMillis()
        val r = logRate.getOrPut(pluginId) { LongArray(3) }
        if (now - r[0] >= 1000L) {
            if (r[2] > 0L) appendLog(pluginId, 2, "… " + r[2] + " log lines dropped (limit " + MAX_LOG_PER_SECOND + " per second)", now)
            r[0] = now
            r[1] = 0L
            r[2] = 0L
        }
        if (level < 3 && r[1] >= MAX_LOG_PER_SECOND) {
            r[2]++
            return
        }
        r[1]++
        appendLog(pluginId, level, text.take(2000), now)
    }

    private fun appendLog(pluginId: String, level: Int, text: String, at: Long) {
        logs[pluginId] = ((logs[pluginId] ?: emptyList()) + ScriptLogLine(at, level, text)).takeLast(MAX_LOG_LINES)
    }

    fun clearLog(pluginId: String) {
        logs[pluginId] = emptyList()
    }

    /** Весь журнал мода текстом (кнопка «Копировать журнал»). */
    fun exportLog(pluginId: String): String {
        val f = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
        return logs[pluginId].orEmpty().joinToString("\n") { l ->
            f.format(java.util.Date(l.at)) + " [" + "DIWE"[l.level.coerceIn(0, 3)] + "] " + l.text
        }
    }

    /** What a plugin draws over the keyboard (kb.overlay) and under the keys (kb.background) right now: the Plugin Studio shows it. */
    fun overlayOf(pluginId: String): List<OverlayItem> = mods[pluginId]?.overlay.orEmpty()
    fun backgroundOf(pluginId: String): List<OverlayItem> = mods[pluginId]?.background.orEmpty()
    /** Titles of the toolbar buttons and panels a plugin added, for the Studio's explorer. */
    fun buttonsOf(pluginId: String): List<ScriptButton> = mods[pluginId]?.buttons?.values?.map { it.first }.orEmpty()
    fun panelsOf(pluginId: String): List<ScriptPanel> = mods[pluginId]?.panels?.values?.map { it.first }.orEmpty()

    /** 12.2.0 beta 20: the numbers behind the speed meter of PocketKey; null when the mod is not running. */
    internal fun speedOf(pluginId: String): PkModSpeed? {
        val m = mods[pluginId] ?: return null
        val s = m.stats
        val rows = synchronized(s.byEvent) { s.byEvent.map { PkEventSpeed(it.key, it.value[0], it.value[1], it.value[2]) } }
        return PkModSpeed(s.calls, s.totalMs, s.maxMs, s.slow, s.timeouts, s.errors, rows.sortedByDescending { it.totalNs })
    }

    /** Сводка по вызовам мода: движок, лимит, число и время вызовов, медленные, таймауты. */
    fun diagnostics(pluginId: String): String? {
        val m = mods[pluginId] ?: return null
        val s = m.stats
        val avg = if (s.calls > 0L) s.totalMs.toDouble() / s.calls else 0.0
        val limit = maxOf(CALL_BUDGET_MS, m.plugin.callBudgetMs.toLong())
        return "engine: " + m.plugin.scriptEngine.name.lowercase() + "  ·  limit: " + limit + " ms  ·  frame limit: " + frameLimitOf(m) + " ms\n" +
            "calls: " + s.calls + "  ·  avg: " + String.format(java.util.Locale.US, "%.1f", avg) + " ms  ·  max: " + s.maxMs + " ms" +
            (if (s.slowest.isNotEmpty()) " (" + s.slowest + ")" else "") + "\n" +
            "slow (>=" + SLOW_CALL_MS + " ms): " + s.slow + "  ·  timeouts: " + s.timeouts + "  ·  errors: " + s.errors + "\n" +
            (stoppedMods[pluginId]?.let { "STOPPED by the keyboard: $it. Reload the plugin to run it again.\n" } ?: "") +
            "handlers: " + m.handlers.values.sumOf { it.size } + "  ·  timers: " + m.timers.size +
            (GlSupport.statsLine()?.let { "\n" + it } ?: "")
    }

    private fun record(m: Mod, t0: Long, what: String, failed: Boolean, ns: Long = 0L) {
        val ms = SystemClock.uptimeMillis() - t0
        if (FrameCost.on) FrameCost.plugin(m.plugin.id, ms, what)
        if (GlSupport.perfVisible.value) {
            GlSupport.statScriptMs.addAndGet(ms)
            GlSupport.statScriptCalls.incrementAndGet()
        }
        val s = m.stats
        // 12.2.0 beta 20: the same call, counted per kind of call and in nanoseconds (the milliseconds above are too coarse for a frame handler)
        synchronized(s.byEvent) {
            val kind = what.substringBefore(':').ifEmpty { "other" }
            val row = s.byEvent.getOrPut(kind) { LongArray(3) }
            row[0]++
            row[1] += ns
            if (ns > row[2]) row[2] = ns
        }
        s.calls++
        s.totalMs += ms
        if (ms > s.maxMs) {
            s.maxMs = ms
            s.slowest = what
        }
        if (failed) s.errors++
        if (ms >= SLOW_CALL_MS) {
            s.slow++
            // не чаще раза в секунду: медленный кадровый обработчик иначе завалит журнал
            if (!failed && t0 - m.lastSlowLogAt > 1000L) {
                m.lastSlowLogAt = t0
                logAt(m.plugin.id, 2, "slow call: " + ms + " ms" + (if (what.isNotEmpty()) " in " + what else ""))
            }
        }
    }

    /** Текст для журнала: объекты и массивы — как JSON, а не «[object Object]». */
    private fun logText(v: Any?): String {
        if (v === ScriptUndefined) return "undefined"
        return when (val x = fromJs(v)) {
            null -> "null"
            is Map<*, *> -> runCatching { org.json.JSONObject(x).toString() }.getOrElse { x.toString() }
            is Collection<*> -> runCatching { org.json.JSONArray(x).toString() }.getOrElse { x.toString() }
            else -> jsString(x)
        }
    }

    private fun describe(t: Throwable): String = when (t) {
        is ScriptTimeout -> t.message.orEmpty()
        else -> t.message ?: t.javaClass.simpleName
    }

    /**
     * 12.3.0 beta 64: hands the result of a task to the plugin, on the keyboard thread. It is kept as a timer of the plugin, so that
     * while the keyboard is hidden it is parked and woken the same way as one.
     */
    private fun deliverTask(
        m: Mod, tasks: PluginTasks, taskId: Int, done: PluginScriptFunction, result: Any?, error: String?, fromUser: Boolean
    ) {
        val id = m.plugin.id
        if (mods[id] !== m || m.stopped || !tasks.pending(taskId)) return
        val tid = m.nextTimer++
        val r = object : Runnable {
            override fun run() {
                if (mods[id] !== m) return
                val allowed = if (id == studioPlugin) studioRuns(m) else visible
                if (!allowed) {
                    if (m.timers.containsKey(tid)) m.parked += this
                    return
                }
                m.timers.remove(tid)
                if (!tasks.finish(taskId)) return
                if (error != null) log(id, "✕ " + error + "  [task]")
                val before = userTimer
                userTimer = fromUser
                try {
                    exec(m, CALL_BUDGET_MS, "task") { m.runtime.call(done, arrayOf(result, error)) }
                } finally {
                    userTimer = before
                }
            }
        }
        m.timers[tid] = r
        r.run()
    }

    private fun <T> exec(m: Mod, budgetMs: Long, what: String = "", block: () -> T): Result<T> {
        // обычный вызов (300 мс) мод может расширить в манифесте: "callBudgetMs"; загрузка (2 с) остаётся как есть
        val budget = if (budgetMs == CALL_BUDGET_MS) maxOf(budgetMs, m.plugin.callBudgetMs.toLong()) else budgetMs
        val t0 = SystemClock.uptimeMillis()
        val ns0 = System.nanoTime()
        // 12.1.0 alpha 25: only measuring (BridgeSplit); ordinary QuickJS calls, not loading, and only while timings are on
        val split = FrameCost.on && budgetMs == CALL_BUDGET_MS && m.runtime is QuickJsPluginRuntime && !BridgeSplit.counting
        val n0 = if (split) System.nanoTime() else 0L
        if (split) BridgeSplit.counting = true
        return try {
            val r = m.runtime.execute(budget, block)
            if (split) { BridgeSplit.counting = false; BridgeSplit.call(System.nanoTime() - n0) }
            record(m, t0, what, false, System.nanoTime() - ns0)
            sampleHeap(m)
            // «три раза подряд»: вызов, уложившийся во время, обрывает серию
            m.timeouts = 0
            Result.success(r)
        } catch (t: Throwable) {
            if (split) { BridgeSplit.counting = false; BridgeSplit.call(System.nanoTime() - n0) }
            record(m, t0, what, true, System.nanoTime() - ns0)
            log(m.plugin.id, "✕ " + describe(t) + (if (what.isNotEmpty()) "  [" + what + "]" else ""))
            // мод, который трижды подвесил клавиатуру, больше не получает событий и таймеров
            if (t is ScriptTimeout) {
                m.stats.timeouts++
                val now = SystemClock.uptimeMillis()
                // редкие медленные вызовы не копятся вечно: после минуты без новых штрафы сгорают
                if (now - m.lastTimeoutAt > 60_000L) m.timeouts = 0
                m.lastTimeoutAt = now
                if (++m.timeouts >= 3 && m.handlers.isNotEmpty()) {
                    m.handlers.clear()
                    m.timers.values.forEach(main::removeCallbacks)
                    m.timers.clear()
                    m.stopped = true
                    stoppedMods[m.plugin.id] = "blew its time limit 3 times in a row"
                    log(m.plugin.id, "⏸ mod slowed the keyboard down and was turned off until restart")
                    guardPlugin(m, "blew its time limit 3 times in a row")
                }
            }
            Result.failure(t)
        }
    }

    // ------------------------------------------------------------------ загрузка

    /** Первая загрузка модов ждёт, пока клавиатура покажется: запуск JavaScript не задерживает первый кадр. */
    private var firstLoad = true
    /** Первый запуск скриптов отложен: сюда — самый свежий список модов к этому моменту. */
    private var deferred: Pair<Context, List<KeyboardPlugin>>? = null

    fun reload(context: Context, plugins: List<KeyboardPlugin>) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { reload(context, plugins) }
            return
        }
        if (deferred != null) {
            deferred = context to plugins
            return
        }
        if (firstLoad && plugins.any { it.script != null }) {
            firstLoad = false
            deferred = context to plugins
            // скрипты модов запускаются, когда главный поток свободен, — не в момент первых нажатий
            main.postDelayed({
                Looper.myQueue().addIdleHandler {
                    val d = deferred
                    deferred = null
                    if (d != null) reload(d.first, d.second)
                    false
                }
            }, 1200L)
            return
        }
        firstLoad = false
        appContext = context.applicationContext
        PartGuard.attach(context)
        ensureMemory(context)
        mods.values.forEach(::stop)
        mods = emptyMap()
        studioOpened = null
        studioTried = null
        stoppedMods.clear()
        if (prompt != null) {
            prompt = null
            bridge?.scriptPrompt(false)
        }
        touchCapture = false
        ScriptView.reset()
        OverlayGroups.clear()
        appContext?.let { RunMarker.closed(it) }
        screenOwner = null
        screenMode = null
        screenTurn = 0
        screenPanel = null
        screenSize = null
        screenPill = false
        screenLeaving = null
        screenOverlay = false
        PillOverlay.hide()
        if (screenInActivity) {
            screenInActivity = false
            GameHost.finish()
        }
        ModFx.reset()
        val next = LinkedHashMap<String, Mod>()
        loadTimes.clear()
        for (p in plugins) loadOne(context, p)?.let { next[p.id] = it }
        mods = next
        lastApp = ""
        publish()
        renderTick++
    }

    /** Starts one plugin's script (runtime, prelude, its own top level). Returns null if it could not start. */
    private fun loadOne(context: Context, p: KeyboardPlugin): Mod? {
        val src = p.script ?: return null
        val m = Mod(p)
        // 12.2.0 beta 60: a plugin that starts has its memory numbers from zero and may be stopped for memory again
        PluginMemory.onLoaded(p.id)
        val started = SystemClock.uptimeMillis()
        val runtime = runCatching {
            when (p.scriptEngine) {
                PluginScriptEngine.QUICKJS -> QuickJsPluginRuntime(context.assets)
                PluginScriptEngine.LUA -> LuaPluginRuntime(context.assets)
            }
        }.onFailure { log(p.id, "✕ " + describe(it)) }.getOrNull() ?: return null
        m.runtime = runtime
        // 12.3.0 beta 42: holes saved by an earlier run are back before the game draws or asks for a height
        DugTerrain.root = java.io.File(context.filesDir, "terrain_dug")
        DugTerrain.load(p.id) { path -> pluginText(context, m, path) }
        // 12.1.0 beta 19: a script that uses physics gets the library loaded on another thread now, not on the main thread at its first call
        if (src.contains("kb.physics")) PluginPhysics.warmUp()
        // 12.2.0 beta 73: the same for navigation meshes (kb.nav)
        if (src.contains("kb.nav")) PluginNav.warmUp()
        // 12.2.0 beta 77: the same for the lightmap baker (kb.bake)
        if (src.contains("kb.bake")) PluginBake.warmUp()
        var ok = false
        exec(m, maxOf(LOAD_BUDGET_MS, m.plugin.callBudgetMs.toLong()), "load") {
            runtime.load(bindings(m), PRELUDE + "\n" + preludeExtra(context), src, p.id + (if (p.scriptEngine == PluginScriptEngine.LUA) ".lua" else ".js"))
        }.onSuccess {
            ok = true
            val took = SystemClock.uptimeMillis() - started
            loadTimes[p.id] = p.id + " (" + p.scriptEngine.name.lowercase() + ") " + took + " ms"
            log(p.id, "✓ loaded in " + took + " ms")
            if (!GameProc.isGame) GuardDesk.started(context, p)
        }.onFailure { stop(m); if (!GameProc.isGame) GuardDesk.startFailed(context, p) }
        return if (ok) m else null
    }

    /**
     * 12.1.0 beta 5: loads ONE plugin again and leaves the others as they are (the part guard uses it after a plugin was stopped
     * for being too slow). The plugin's own state is lost, as with any reload of it.
     */
    private fun restartMod(id: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { restartMod(id) }
            return
        }
        val ctx = appContext ?: return
        val old = mods[id] ?: return
        stop(old)
        stoppedMods.remove(id)
        val fresh = loadOne(ctx, old.plugin)
        val next = LinkedHashMap(mods)
        if (fresh != null) next[id] = fresh else next.remove(id)
        mods = next
        publish()
        renderTick++
    }

    /**
     * 12.2.0 beta 18: runs a NEW version of one plugin in place of the old one and leaves every other mod as it is (PocketKey Run and Tweak).
     * False when that plugin is not running now, so the caller does a full reload.
     */
    fun replaceMod(context: Context, p: KeyboardPlugin): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) return false
        val old = mods[p.id] ?: return false
        stop(old)
        stoppedMods.remove(p.id)
        val fresh = loadOne(context.applicationContext, p)
        val next = LinkedHashMap(mods)
        if (fresh != null) next[p.id] = fresh else next.remove(p.id)
        mods = next
        publish()
        renderTick++
        return true
    }

    // ------------------------------------------------------------------ 12.3.0 beta 10: full-screen Lua games in their own process

    /** Keyboard process: the plugin's game now runs elsewhere, so its timers, sounds and memory here are given up. */
    private fun suspendForGame(id: String) {
        val old = mods[id] ?: return
        // 12.3.0 beta 57: remembered, so that its timers can be held in the keyboard from now on
        appContext?.let { BetaPrefs.addGamePlugin(it, id) }
        stop(old)
        val next = LinkedHashMap(mods)
        next.remove(id)
        mods = next
        publish()
        renderTick++
    }

    /** Keyboard process: the game ended, so the plugin starts again and reads what the game saved. */
    internal fun resumeAfterGame(id: String) {
        if (BuildConfig.PLAYER) return
        val ctx = appContext ?: return
        if (deferred != null) return
        val p = PluginRepository.active.firstOrNull { it.id == id } ?: return
        mods[id]?.let { stop(it) }
        stoppedMods.remove(id)
        // a script that opens its screen as it loads must not start the game again the moment the person has left it
        resumingId = id
        val fresh = try {
            loadOne(ctx, p)
        } finally {
            resumingId = null
        }
        val next = LinkedHashMap(mods)
        if (fresh != null) next[id] = fresh else next.remove(id)
        mods = next
        publish()
        renderTick++
    }

    private var resumingId: String? = null

    /** Game process: the game screen has been opened at least once since the plugin loaded. */
    private var gameOpened = false

    /** Game process: starts the one plugin. False when its script did not start. */
    internal fun gameLoad(context: Context, p: KeyboardPlugin): Boolean {
        firstLoad = false
        deferred = null
        gameOpened = false
        appContext = context.applicationContext
        PartGuard.attach(context)
        ensureMemory(context)
        mods.values.forEach(::stop)
        mods = emptyMap()
        screenOwner = null
        screenMode = null
        val m = loadOne(context, p) ?: return false
        mods = linkedMapOf(p.id to m)
        publish()
        renderTick++
        setVisible(true)
        emit("show")
        return true
    }

    /**
     * Game process: does again what opened the screen in the keyboard, so the plugin sets its game up the same way. When that does not open a
     * screen (it was opened by a timer or an event), the screen is opened directly.
     */
    internal fun gameOpen(id: String, t: GameTrigger?, panelId: String?, exit: String, turn: Int, orient: String?) {
        val m = mods[id] ?: return
        if (t != null) when (t.kind) {
            // player app: there is no toolbar, so press the game's toolbar button for the person
            "auto" -> (m.buttons.entries.firstOrNull { it.value.first.toolbar } ?: m.buttons.entries.firstOrNull())?.let { runButton(id, it.key) }
            "button" -> runButton(id, t.id)
            "command" -> runCommand(id + "/" + t.id)
            "panel" -> m.panels[t.id]?.first?.let { panel ->
                render(panel)
                lastRender.getOrNull(t.index)?.let { invoke(it, *GameProc.decodeArgs(t.args)) }
            }
        }
        // queued after a kb.screenOpen of the handler above (or of the script's own top level)
        main.post {
            if (!gameOpened && mods[id] === m) openScreen(m, "fullscreen", false, panelId?.let { m.panels[it]?.first }, null, exit, turn, orient)
        }
    }

    /** 12.1.0 beta 5: a stopped plugin goes to the part guard: reload it (twice), then leave it off until the person turns it back on. */
    private fun guardPlugin(m: Mod, reason: String) {
        val ctx = appContext ?: return
        val id = m.plugin.id
        val action = PartGuard.fail(ctx, PartGuard.plugin(id), reason)
        if (action == PartGuardLogic.Action.SWITCH_OFF) main.post { PluginRepository.setEnabled(ctx, id, false) }
        else main.postDelayed({ restartMod(id) }, 500L)
    }

    private fun stop(m: Mod) {
        m.timers.values.forEach(main::removeCallbacks)
        m.timers.clear()
        m.parked.clear()
        GlSupport.gameFps.remove(m.plugin.id)
        m.players.values.forEach { runCatching { it.stop() } }
        m.players.clear()
        m.reverb.release()
        m.tasks?.close()
        m.tasks = null
        m.runtime.close()
        PluginPhysics.release(m.plugin.id)
        DugTerrain.unload(m.plugin.id)
        PluginNav.release(m.plugin.id)
        PluginBake.release(m.plugin.id)
        PluginFnl.release(m.plugin.id)
        PluginWorld2d.release(m.plugin.id)
        GlSupport.tiles.clearPlugin(m.plugin.id)
        PluginMemory.onUnloaded(m.plugin.id)
    }

    // ------------------------------------------------------------------ 12.2.0 beta 60: the memory budget of a plugin (PluginMemory)

    private var memoryReady = false

    /** Gives PluginMemory the phone's numbers and the stop; once. */
    private fun ensureMemory(context: Context) {
        if (memoryReady) return
        memoryReady = true
        PluginMemory.configure(AndroidMemEnv(context))
        PluginMemory.tripHandler = { r -> main.post { stopForMemory(r) } }
    }

    /**
     * A plugin reached 95% of its memory budget. It stops at once (no more events, timers or drawing), the notice opens on top of whatever is on
     * screen, and the plugin is switched off until the person turns it on again, so it cannot start and run out of memory in a loop (the same way
     * the part guard leaves a failing plugin off). The keyboard and the other plugins go on. Main thread.
     */
    private fun stopForMemory(r: PluginMemory.Report) {
        val id = r.pluginId
        log(id, "✕ out of memory: " + r.percent + "% of its budget (" + MemoryBudgetLogic.mb(r.usedBytes) + " of " + MemoryBudgetLogic.mb(r.budgetBytes) + "). " + r.cause)
        val m = mods[id]
        if (m != null) {
            m.handlers.clear()
            m.timers.values.forEach(main::removeCallbacks)
            m.timers.clear()
            m.stopped = true
            stoppedMods[id] = "out of memory (" + r.percent + "% of its memory budget)"
        }
        val ctx = appContext ?: return
        PluginOom.show(ctx, r)
        if (m != null) PluginRepository.setEnabled(ctx, id, false)
    }

    /** Counts the Lua heap of [m] (at most four times a second): one JNI call. QuickJS plugins are not counted here. */
    private fun sampleHeap(m: Mod) {
        val rt = m.runtime as? LuaPluginRuntime ?: return
        val now = SystemClock.uptimeMillis()
        if (now - m.heapAt < 250L) return
        m.heapAt = now
        val kb = rt.memoryKb()
        if (kb > 0) PluginMemory.set(m.plugin.id, PluginMemory.LUA, "plugin", kb * 1024L, "the Lua heap is now " + MemoryBudgetLogic.mb(kb * 1024L))
    }

    private fun publish() {
        buttons = mods.values.flatMap { m -> m.buttons.values.map { it.first } }
        panels = mods.values.flatMap { m -> m.panels.values.map { it.first } }
        publishOverlay()
        wantsFrames = mods.values.any { it.handlers["frame"]?.isNotEmpty() == true }
        val lay = HashMap<String, List<KeyRow>>()
        for (m in mods.values) for ((k, v) in m.layouts) lay.putIfAbsent(k, v)
        if (lay != layoutOverrides) layoutOverrides = lay
        val skin = mods.values.firstNotNullOfOrNull { it.skin }
        if (skin !== skinOverride) skinOverride = skin
        publishKeyFx()
        syncDevices()
    }

    private fun publishKeyFx() {
        val fx = HashMap<String, KeyFx>()
        for (m in mods.values) fx.putAll(m.keyFx)
        ModFx.updateKeyFx(fx)
    }

    private fun listens(event: String): Boolean {
        val perm = EVENT_PERMS[event]
        return mods.values.any { m -> m.handlers[event]?.isNotEmpty() == true && (perm == null || m.has(perm)) }
    }

    /** Re-evaluates sensors after a setting that needs them changed (dynamic shadow). */
    fun refreshDevices() = syncDevices()

    /** Датчики, микрофон и слежение за пальцем: только пока клавиатура на экране и они кому-то нужны. */
    private fun syncDevices() {
        val ctx = appContext ?: return
        if (!shown) ModFx.clearPointers()
        val usable = shown && !privateMode
        val nativeTilt = ModFx.usesTilt() || ModFx.shaderItems || ModFx.glItems || ModFx.post != null
        ModSensors.sync(ctx, shown && (nativeTilt || DynShadow.enabled || DynShadow.parallaxOn) || usable && listens("tilt"), usable && listens("gyro"), usable && listens("shake"))
        ModAudio.sync(ctx, usable && !voiceBusy && mods.values.any { it.audio && it.has("microphone") })
        ModFx.usesPointer(!privateMode && listens("pointer"))
        MediaBridge.sync(ctx, !privateMode && listens("media") && (shown || mods.values.any { overApps(it) && it.handlers["media"]?.isNotEmpty() == true }))
    }

    /** Plugin id -> permission -> how many times it was used or delivered since the plugin loaded. Counts only. */
    internal fun accessCounts(): Map<String, Map<String, Int>> {
        val out = HashMap<String, Map<String, Int>>()
        for (m in mods.values) {
            if (m.counts.isEmpty()) continue
            out[m.plugin.id] = m.counts.entries.associate { it.key to it.value.get() }
        }
        return out
    }

    /** What each enabled plugin with sensitive permissions is using right now: for the security chip and shield. */
    internal fun sensitiveUse(): List<SensitiveUse> {
        val now = SystemClock.uptimeMillis()
        val out = ArrayList<SensitiveUse>()
        for (m in mods.values) {
            val perms = m.plugin.permissions.filter { it in PluginSafety.SENSITIVE }.toSet()
            if (perms.isEmpty()) continue
            val live = HashSet<String>()
            if (m.audio && "microphone" in perms) live += "microphone"
            // handlers are registered by the script thread: a clash only means "look again in two seconds"
            runCatching {
                for ((ev, hs) in m.handlers) {
                    val perm = EVENT_PERMS[ev] ?: continue
                    if (perm in perms && hs.isNotEmpty()) live += perm
                }
            }
            for ((perm, t) in m.used) if (perm in perms && now - t < 30_000L) live += perm
            out += SensitiveUse(m.plugin.id, m.plugin.name, m.plugin.permissions, live)
        }
        return out
    }

    private val glWatched = HashSet<String>()

    /** Шейдер собирается в потоке GL, уже после kb.overlay: через секунду смотрим, не было ли ошибки, и пишем её в журнал мода. */
    private fun watchGl(pluginId: String, frag: String) {
        if (glWatched.size > 64) glWatched.clear()
        if (!glWatched.add(pluginId + "/" + frag.hashCode())) return
        io.launch {
            kotlinx.coroutines.delay(1200)
            val err = GlSupport.error(frag) ?: return@launch
            withContext(Dispatchers.Main) { log(pluginId, "✕ gl: $err") }
        }
    }

    private val texWarned = HashSet<String>()

    /** Files named by `textures: {...}` are made known to the GL thread; a missing file is written to the mod's log once. */
    private fun registerGlTextures(m: Mod, g: OverlayItem.Gl) {
        if (g.textures.isEmpty()) return
        val ctx = appContext ?: return
        for (spec in g.textures) {
            if (spec.isEmpty || spec.src.startsWith("data:")) continue
            if (GlTextureFiles.register(ctx, m.plugin, spec.src)) continue
            if (texWarned.size > 64) texWarned.clear()
            if (texWarned.add(m.plugin.id + "/" + spec.src)) {
                val what = if (GlTextures.userOption(spec.src) != null) "no picture chosen for that setting (or it is not an image setting of this plugin)" else "no file \"${spec.src}\" in the plugin's .zip"
                log(m.plugin.id, "✕ gl: texture ${spec.name}: $what")
            }
        }
    }

    /** [registerSceneTextures] with its time counted (only while timings are on) for the numbers of kb.scene calls. */
    private fun registerSceneTexturesTimed(m: Mod, sources: Collection<String>) {
        if (!SceneCallStats.on) { registerChangedSceneTextures(m, sources); return }
        val t = System.nanoTime()
        registerChangedSceneTextures(m, sources)
        SceneCallStats.addRegister(System.nanoTime() - t)
    }

    /**
     * 12.3.0 beta 55: the same list of pictures as last time is looked at once a second only, not after every kb.scene call. A picture
     * kept as a file on disk (or chosen by the user) can change by itself, which is why it is still looked at.
     */
    private fun registerChangedSceneTextures(m: Mod, sources: Collection<String>) {
        val now = SystemClock.uptimeMillis()
        if (now - m.sceneTexturesAt < 1000L && sources == m.sceneTextures) return
        m.sceneTextures = sources
        m.sceneTexturesAt = now
        registerSceneTextures(m, sources)
    }

    /** Pictures a scene's objects name (at the start and after every kb.scene): made known to the GL thread; a missing one is written to the log once. */
    private fun registerSceneTextures(m: Mod, sources: Collection<String>) {
        val ctx = appContext ?: return
        for (src in SceneFiles.named(sources)) {
            if (GlTextureFiles.register(ctx, m.plugin, src)) continue
            if (texWarned.size > 64) texWarned.clear()
            if (texWarned.add(m.plugin.id + "/" + src)) {
                val what = if (GlTextures.userOption(src) != null) "no picture chosen for that setting (or it is not an image setting of this plugin)" else "no file \"$src\" in the plugin's .zip"
                log(m.plugin.id, "✕ scene: texture: $what")
            }
        }
    }

    /** Makes the models, .mtl/.bin files and pictures of the plugin known to the GL thread, which loads a model the first time the layer is drawn. */
    private fun registerScene(m: Mod, g: OverlayItem.Gl, spec: SceneSpec) {
        val ctx = appContext ?: return
        for (f in SceneFiles.readable(m.plugin.files.keys)) GlTextureFiles.register(ctx, m.plugin, f)
        for (f in SceneFiles.missingModels(spec, m.plugin.files.keys)) {
            if (texWarned.size > 64) texWarned.clear()
            if (texWarned.add(m.plugin.id + "/" + f)) log(m.plugin.id, "✕ scene: no model file \"$f\" in the plugin's .zip (model files need a .zip plugin; built-in shapes need nothing)")
        }
        registerSceneTextures(m, spec.initial.textureSources())
        if (g.id == null && texWarned.add(m.plugin.id + "/scene-without-id")) log(m.plugin.id, "scene: this layer has no id, so kb.scene cannot change it")
    }

    private fun parseItems(m: Mod, raw: Any?): List<OverlayItem> {
        val list = raw as? List<*> ?: listOfNotNull(raw)
        return list.take(4000).mapNotNull { v ->
            OverlayItem.parse(v)?.let { parsed ->
                if (parsed is OverlayItem.Gl) {
                    val withPlugin = parsed.copy(pluginId = m.plugin.id)
                    if (parsed.scene != null && worldRead.add(m)) appContext?.let { c ->
                        SafeGraphics.init(c.filesDir)
                        SafeGraphics.load(m.plugin.id)
                        SceneWorld.set(m.plugin.id, runCatching { SceneWorldFile.decode(pluginText(c, m, SceneWorldFile.PATH)) }.getOrNull())
                        SceneEdits.load(m.plugin.id, runCatching { pluginText(c, m, SceneEdits.PATH) }.getOrNull())
                    }
                    // a scene layer with no shader of its own: the stand-in is made unique, so that errors and logs are told apart
                    val g = if (withPlugin.scene != null && SceneHost.isDefaultBackground(withPlugin.frag)) {
                        withPlugin.copy(frag = SceneHost.BACKGROUND_FRAG + "// " + m.plugin.id + "/" + (withPlugin.id ?: "") + "\n")
                    } else withPlugin
                    val scene = g.scene
                    // новый kb.overlay задаёт uniform заново: прежние kb.glUniforms больше не действуют (и сцена начинается сначала)
                    g.liveKey?.let { k ->
                        GlSupport.dropLive(k)
                        if (scene != null) {
                            // 12.2.0 beta 66: the Studio opening the game's screen keeps what the game played on the phone, while the project is the same
                            val stamp = m.plugin.script.hashCode() * 31 + m.plugin.files.hashCode()
                            val played = if (studioKeepPlayed && studioPlugin == m.plugin.id) SceneStore.playedState(k, stamp) else null
                            GlSupport.resetSceneKeeping(k, scene, stamp, played)
                        } else GlSupport.dropScene(k)
                    }
                    watchGl(m.plugin.id, g.frag)
                    registerGlTextures(m, g)
                    if (scene != null) registerScene(m, g, scene)
                    // beta 57: the first scene layer of this load is kept on disk, so the Studio can show it after a restart
                    if (scene != null && v is Map<*, *> && sceneKept.add(m)) appContext?.let { StudioSceneCache.save(it, m.plugin.id, v) }
                    g
                } else if (parsed is OverlayItem.Group) parsed.copy(pluginId = m.plugin.id) else parsed
            } ?: null.also {
                val o = v as? Map<*, *>
                if (o?.get("type") == "gl") log(m.plugin.id, "✕ gl: frag is required (the fragment shader source), unless the layer has a scene: { ... }")
                if (o?.get("type") == "batch") log(m.plugin.id, "✕ batch: needs shapes (rect, circle, oval or line elements) or the key of a batch sent before")
                if (o?.get("type") == "group") log(m.plugin.id, "✕ group: key is required (the name given to kb.defineGroup)")
                if (o?.get("type") == "shader") {
                    val src = o["src"]?.toString().orEmpty()
                    log(m.plugin.id, "✕ shader: " + (ModShaders.error(src) ?: "needs Android 13 or newer"))
                }
            }
        }
    }

    private var lastPointerEvent = 0L

    /** Палец на клавиатуре: движения — не чаще 60 раз в секунду, нажатие и отпускание — всегда. */
    fun pointerEvent(type: String, x: Float, y: Float, id: Int) {
        if (!has("pointer")) return
        val now = SystemClock.uptimeMillis()
        if (type == "move" && now - lastPointerEvent < 16L) return
        lastPointerEvent = now
        emit("pointer", mapOf("type" to type, "x" to x, "y" to y, "pointer" to id))
    }

    private var lastApp = ""

    /** Открылось поле другого приложения: событие "app" с его названием и цветом значка. */
    fun appChanged(pkg: String) {
        if (pkg == lastApp || pkg.isEmpty()) return
        lastApp = pkg
        if (!has("app") || privateMode) return
        val ctx = appContext ?: return
        io.launch {
            val info = appInfoOf(ctx, pkg)
            withContext(Dispatchers.Main) { if (lastApp == pkg) emit("app", info) }
        }
    }

    private fun appInfoOf(ctx: Context, pkg: String): Map<String, Any?> =
        mapOf("package" to pkg, "name" to ModApps.label(ctx, pkg), "color" to ModApps.color(ctx, pkg))

    private val glCapWarned = HashSet<String>()

    private val worldRead: MutableSet<Mod> = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Mod, Boolean>())
    /** The loads (one per start of a plugin) whose first scene layer was already kept for the Studio. */
    private val sceneKept: MutableSet<Mod> = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Mod, Boolean>())

    /** The 3D scene layers each plugin published last, kept after it clears them so that the Studio can still show them. */
    private val lastScenes = java.util.concurrent.ConcurrentHashMap<String, List<OverlayItem.Gl>>()
    fun lastScenesOf(pluginId: String): List<OverlayItem.Gl> = lastScenes[pluginId].orEmpty()

    // 12.1.0 beta 59: the Studio opens a game's screen by itself, without a game window, so its scene loads without playing it first
    @Volatile private var studioPlugin: String? = null
    private var studioTried: Mod? = null
    private var studioOpened: Mod? = null
    /** 12.3.0 beta 16: the size (dp) of the Studio's 2D view; the game it plays takes it for the screen size. */
    @Volatile var studio2dView: FloatArray? = null
    private var studioKeptOverlay: List<OverlayItem> = emptyList()
    private var studioKeptBackground: List<OverlayItem> = emptyList()
    private var studioFrameNow = false
    // 12.2.0 beta 66: true while the Studio opens the game's screen for the first time in a load (not for Play or Stop): the scene keeps what was played
    @Volatile private var studioKeepPlayed = false
    // beta 60: edit mode. A game the Studio opened stands still and is silent until Play; its timers only run while it loads
    private var studioLoadUntil = 0L
    private var studioLoadCap = 0L

    private fun studioLive() = StudioRuntime.session && StudioRuntime.playing

    /** Does this mod's timers run for the Studio right now? */
    private fun studioRuns(m: Mod): Boolean {
        if (!StudioRuntime.sceneVisible) return false
        if (m.plugin.display == null) return true
        return studioLive() || SystemClock.uptimeMillis() < studioLoadUntil
    }

    /** A game the Studio opened makes no sound, vibration or speech outside a play session. */
    private fun studioMuted(m: Mod) = m === studioOpened && m.plugin.display != null && !studioLive()

    private fun silence(m: Mod) {
        m.players.values.forEach { runCatching { it.stop() } }
        m.players.clear()
        tts?.stop()
    }

    /** Unity's Play: the game starts again from its edit state, with sound and timers. */
    fun studioPlay() {
        if (StudioRuntime.session) { StudioRuntime.playing = true; return }
        val id = studioPlugin
        val m = studioOpened
        StudioRuntime.session = true
        StudioRuntime.sessionId++
        StudioRuntime.playing = true
        studioKeepPlayed = false
        if (m != null && id != null) { studioClose(); mods[id]?.let(::studioScreen) }
    }

    /** 12.1.0 beta 78: the project the docked Studio has open right now (it sets this while it is on screen), or null. Used by the MCP play tools. */
    fun studioProject(): String? = studioPlugin

    // 12.2.0 beta 28: background play for the MCP play tools. With no Studio on screen nothing sends the game's frame events, so a small loop on the main
    // thread does it (about 60 a second) and opens the game's screen the way the Studio does. It only ever runs for a play_project call and ends with it.
    @Volatile private var headless: String? = null
    private var headlessLast = 0L
    private var headlessOpenAt = 0L
    private val headlessTick = object : Runnable {
        override fun run() {
            val id = headless ?: return
            val now = SystemClock.uptimeMillis()
            // the Studio calls studioOpen twice a second: it opens the screen once per load and wakes the timers that were parked
            if (now - headlessOpenAt >= 500L) { headlessOpenAt = now; studioOpen(id, true) }
            val dt = now - headlessLast
            if (dt >= 15L) {
                headlessLast = now
                if (StudioRuntime.playing && wantsFrames) studioFrame(dt.coerceAtMost(250L))
            }
            if (headless != null) main.postDelayed(this, 16L)
        }
    }

    /** The project that a background run is playing, or null. */
    fun headlessProject(): String? = headless

    /**
     * Plays [project] with no Studio on screen (main thread). Returns null when it started, otherwise why it could not. The project has to be
     * running already (it is a plugin that is on), because a project that is off is not loaded and there is nothing to play.
     */
    fun headlessStart(project: String): String? {
        if (headless != null) return "A background run is already going."
        if (studioPlugin != null) return "The Studio is open, so the Studio plays."
        if (mods[project] == null) return "$project is not running. Call set_enabled with on true, wait a second, and call play_project again."
        StudioRuntime.reset()
        headless = project
        headlessLast = SystemClock.uptimeMillis()
        headlessOpenAt = headlessLast
        studioOpen(project, true)
        studioPlay()
        main.postDelayed(headlessTick, 16L)
        return null
    }

    /** Ends a background run (main thread): back to the edit state, the game's screen closed, nothing left on. */
    fun headlessStop() {
        if (headless == null) return
        headless = null
        main.removeCallbacks(headlessTick)
        studioStop()
        studioEnd()
        StudioRuntime.reset()
    }

    /**
     * 12.1.0 beta 78: runs [block] on the main thread and waits up to [waitMs] for it. Returns false when it did not finish in time (the block may
     * still run later). A failure inside [block] is thrown again on the calling thread.
     */
    fun runOnMain(waitMs: Long, block: () -> Unit): Boolean {
        if (Looper.myLooper() === Looper.getMainLooper()) { block(); return true }
        val done = java.util.concurrent.CountDownLatch(1)
        val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        main.post {
            try { block() } catch (t: Throwable) { failure.set(t) } finally { done.countDown() }
        }
        val finished = done.await(waitMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        failure.get()?.let { throw it }
        return finished
    }

    /** Unity's Pause: frames and timers stop, and the sound is cut. */
    fun studioPause() {
        StudioRuntime.playing = false
        studioOpened?.let(::silence)
    }

    /** Unity's Stop: back to the edit state, the game's screen opened again and still. */
    fun studioStop() {
        val id = studioPlugin
        val m = studioOpened
        StudioRuntime.playing = false
        StudioRuntime.session = false
        studioKeepPlayed = false
        if (m != null && id != null) { silence(m); studioClose(); mods[id]?.let(::studioScreen) }
    }
    /** Grows when the plugin the Studio opened publishes: its layers are not in [overlayItems], so the Studio watches this. */
    var studioTick by mutableStateOf(0)
        private set

    /** Called by the open Studio a few times a second; it opens the screen only once for each load of the plugin. */
    fun studioOpen(pluginId: String, fromHeadless: Boolean = false) {
        // 12.2.0 beta 28: a Studio that opens takes the screen from a background run and ends it
        if (!fromHeadless && headless != null) headlessStop()
        studioPlugin = pluginId
        val m = mods[pluginId] ?: return
        if (studioRuns(m) && m.parked.isNotEmpty()) {
            val waiting = m.parked.toList()
            m.parked.clear()
            for (r in waiting) if (m.timers.containsValue(r)) main.post(r)
        }
        if (studioTried === m || screenOwner === m) return
        studioTried = m
        if (m.plugin.display == null) return
        studioKeepPlayed = !StudioRuntime.session
        // the plugin's own button is tried first; its kb.screenOpen comes here instead of opening a window
        val button = m.buttons.entries.firstOrNull { it.value.first.toolbar } ?: m.buttons.entries.firstOrNull()
        if (button != null) runButton(pluginId, button.key)
        // queued after a kb.screenOpen of the button: without one, the "screen" handler is called directly
        main.post {
            if (studioPlugin == pluginId && mods[pluginId] === m) studioScreen(m)
            studioKeepPlayed = false
        }
    }

    private fun studioScreen(m: Mod) {
        if (studioOpened === m) return
        studioKeptOverlay = m.overlay
        studioKeptBackground = m.background
        studioOpened = m
        studioLoadUntil = SystemClock.uptimeMillis() + 3000L
        studioLoadCap = SystemClock.uptimeMillis() + 8000L
        publishOverlay()
        studioScreenEvent(m, true)
        publishTouches()
    }

    private fun studioScreenEvent(m: Mod, open: Boolean) {
        val hs = m.handlers["screen"] ?: return
        for (h in hs.toList()) exec(m, CALL_BUDGET_MS, "screen") {
            m.runtime.call(h, arrayOf(mapOf("open" to open, "mode" to if (open) "fullscreen" else "")))
        }
    }

    private fun studioClose() {
        val m = studioOpened ?: return
        if (mods[m.plugin.id] === m) {
            silence(m)
            studioScreenEvent(m, false)
            m.touches = false
            m.overlay = studioKeptOverlay
            m.background = studioKeptBackground
        }
        studioOpened = null
        publishTouches()
        publishOverlay()
    }

    /** The Studio closed or left the screen: the game is told its screen is closed. */
    fun studioEnd() {
        studioClose()
        studioPlugin = null
        studioTried = null
    }

    /** A frame sent by the Studio. The keyboard's own frames skip the game the Studio opened, so typing code does not run it. */
    fun studioFrame(dt: Long) {
        studioFrameNow = true
        try { frame(dt) } finally { studioFrameNow = false }
    }

    private fun publishOverlay() {
        for ((id, m) in mods) {
            val scenes = (m.overlay + m.background).filterIsInstance<OverlayItem.Gl>().filter { it.scene != null }
            if (scenes.isNotEmpty()) lastScenes[id] = scenes
        }
        // beta 59: what the Studio opened is drawn in the Studio only, not over the keys
        if (studioOpened != null) {
            studioTick++
            // a scene published while the game loads gives it a little more time, up to a limit
            studioLoadUntil = maxOf(studioLoadUntil, minOf(SystemClock.uptimeMillis() + 800L, studioLoadCap))
        }
        val items = mods.values.filter { it !== studioOpened }.flatMap { it.overlay }
        if (items.isNotEmpty() || overlayItems.isNotEmpty()) overlayItems = items
        val back = mods.values.filter { it !== studioOpened }.flatMap { it.background }
        if (back.isNotEmpty() || backgroundItems.isNotEmpty()) backgroundItems = back
        for ((label, list) in listOf("overlay" to items, "background" to back)) {
            var n = 0
            for (g in list) {
                if (g is OverlayItem.Gl && ++n > GlSupport.MAX_LAYERS) {
                    if (glCapWarned.size > 32) glCapWarned.clear()
                    if (glCapWarned.add(label + "/" + g.pluginId)) {
                        log(g.pluginId, "✕ gl: only " + GlSupport.MAX_LAYERS + " GL layers are drawn per list (" + label + "), the rest are ignored")
                    }
                }
            }
        }
        val shaders = items.any { it is OverlayItem.Shader } || back.any { it is OverlayItem.Shader }
        val gl = items.any { it is OverlayItem.Gl } || back.any { it is OverlayItem.Gl }
        if (shaders != ModFx.shaderItems || gl != ModFx.glItems) {
            ModFx.shaderItems = shaders
            ModFx.glItems = gl
            syncDevices()
        }
    }

    /** Клавиатура на экране. Пока скрыта, таймеры модов стоят: иначе мод с setInterval будит процесс каждый тик. */
    @Volatile var visible = true
        private set

    /** Окно клавиатуры правда показано. Моды загружаются и из настроек: там микрофон и датчики включаться не должны. */
    @Volatile private var shown = false

    fun setVisible(v: Boolean) {
        if (shown != v) {
            shown = v
            syncDevices()
        }
        if (visible == v) return
        visible = v
        if (!v) return
        for (m in mods.values) {
            val waiting = m.parked.toList()
            m.parked.clear()
            for (r in waiting) if (m.timers.containsValue(r)) main.post(r)
        }
    }

    /** The memory of all Lua mods' heaps together, in KB (for the slow-frame log). Called on the keyboard thread, between plugin calls. */
    fun luaMemoryKb(): Long {
        var total = 0L
        for (m in mods.values) total += (m.runtime as? LuaPluginRuntime)?.memoryKb() ?: 0
        return total
    }

    /**
     * What the Lua collectors of all Lua mods did since the last call, for the slow-frame log: "12.3 ms in 40 steps (longest 9.1 ms)",
     * or an empty text when no step ran (or the timing has only just been turned on). Called on the keyboard thread, between plugin calls.
     */
    fun luaGcSummary(): String {
        var nanos = 0L
        var steps = 0L
        var longest = 0L
        for (m in mods.values) {
            val s = (m.runtime as? LuaPluginRuntime)?.gcStats() ?: continue
            if (s.size < 3) continue
            nanos += s[0]
            steps += s[1]
            if (s[2] > longest) longest = s[2]
        }
        if (steps <= 0L) return ""
        return String.format(java.util.Locale.US, "%.1f ms in %d steps (longest %.1f ms)", nanos / 1.0e6, steps, longest / 1.0e6)
    }

    /** 12.1.0 beta 39: what the Lua collectors of all Lua plugins used (also those already closed), as [nanoseconds, steps, longest step in nanoseconds]; null without a Lua plugin. */
    fun luaGcTotals(): LongArray? {
        var any = false
        val t = LuaGcClosed.get()
        for (m in mods.values) {
            val r = (m.runtime as? LuaPluginRuntime) ?: continue
            any = true
            val s = r.gcTotals() ?: continue
            t[0] += s[0]; t[1] += s[1]; if (s[2] > t[2]) t[2] = s[2]
        }
        return if (any || t[1] > 0L) t else null
    }

    /** 12.1.0 beta 39: "generational", "incremental", "mixed" or null when no Lua plugin is loaded. */
    fun luaGcMode(): String? {
        var gen = 0
        var inc = 0
        for (m in mods.values) {
            val r = (m.runtime as? LuaPluginRuntime) ?: continue
            if (r.generational) gen++ else inc++
        }
        return when {
            gen > 0 && inc > 0 -> "mixed (some plugins generational)"
            gen > 0 -> "generational"
            inc > 0 -> "incremental"
            else -> null
        }
    }

    /** 12.1.0 beta 39: the report was reset, so the collector totals start again. */
    fun luaGcReset() {
        LuaGcClosed.reset()
        for (m in mods.values) (m.runtime as? LuaPluginRuntime)?.gcReset()
    }

    /**
     * 12.1.0 beta 18: the report lines of the Lua profiler (Diagnostics -> Performance): per Lua mod, the slowest functions by the time they
     * were running (host calls they made included). Null while the profiler is off or nothing was sampled.
     */
    fun luaProfileReport(): String? {
        val hasLua = mods.values.any { it.runtime is LuaPluginRuntime }
        // 12.1.0 beta 19: the report always says whether the profiler was on, so a missing section is never a guess
        if (!BetaPrefs.luaProfiler) return if (hasLua) "Lua profiler: off (turn it on in Diagnostics -> Performance, then restart the keyboard)" else null
        val out = StringBuilder()
        for (m in mods.values) {
            val rows = (m.runtime as? LuaPluginRuntime)?.profile(8) ?: continue
            val total = rows.firstOrNull()?.split('\t')?.getOrNull(0)?.toLongOrNull() ?: continue
            if (total <= 0L) continue
            out.append("Lua profile of ").append(m.plugin.id).append(": ")
                .append(String.format(java.util.Locale.US, "%.0f ms", total / 1.0e6))
                .append(" sampled, slowest functions by their own time (a slow host call counts for the function around it):\n")
            for (i in 1 until rows.size) {
                val p = rows[i].split('\t')
                if (p.size < 4) continue
                val ns = p[0].toLongOrNull() ?: continue
                out.append(String.format(java.util.Locale.US, "  %.0f ms (%.0f%%)  %s  %s\n", ns / 1.0e6, 100.0 * ns / total, p[2].ifEmpty { "(no name)" }, p[3]))
                // 12.2.0 beta 81: who called it, so a hot helper points at the loop that calls it too often
                if (i <= 4) {
                    val callers = LuaProfRows.callersText(LuaProfRows.parseCallers(p.getOrElse(4) { "" }, ns))
                    if (callers.isNotEmpty()) out.append("      called from: ").append(callers).append('\n')
                }
            }
        }
        if (out.isEmpty() && !BetaPrefs.luaFastDeadline) return "Lua profiler: needs \"fast deadline check\" to be on (Diagnostics -> Performance)"
        return out.toString().trimEnd('\n').ifEmpty { if (hasLua) "Lua profiler: on, but nothing was sampled yet (restart the keyboard after turning it on, then play)" else null }
    }

    /** 12.2.0 beta 81: the rows of the Lua profiler as data, with the callers of each function (for the diagnosis at the top of the report). */
    internal fun luaProfileRows(top: Int): List<LuaProfRow> {
        val out = ArrayList<LuaProfRow>()
        if (!BetaPrefs.luaProfiler) return out
        for (m in mods.values) {
            val rows = (m.runtime as? LuaPluginRuntime)?.profile(top) ?: continue
            val total = rows.firstOrNull()?.split('\t')?.getOrNull(0)?.toLongOrNull() ?: continue
            if (total <= 0L) continue
            for (i in 1 until rows.size) {
                val p = rows[i].split('\t')
                if (p.size < 4) continue
                val ns = p[0].toLongOrNull() ?: continue
                out.add(LuaProfRow(m.plugin.id, ns, 100.0 * ns / total, p[2].ifEmpty { "(no name)" }, p[3], LuaProfRows.parseCallers(p.getOrElse(4) { "" }, ns)))
            }
        }
        return out
    }

    /** 12.1.0 beta 18: starts the profiler of every Lua mod again from zero (the report was reset). */
    fun luaProfileReset() {
        for (m in mods.values) (m.runtime as? LuaPluginRuntime)?.profileReset()
    }

    /** The Lua mod with the biggest heap, as "id KB" (for the slow-frame log), or an empty text. */
    fun luaMemoryTop(): String {
        var best = 0L
        var id = ""
        for (m in mods.values) {
            val kb = ((m.runtime as? LuaPluginRuntime)?.memoryKb() ?: 0).toLong()
            if (kb > best) { best = kb; id = m.plugin.id }
        }
        return if (best > 0) "$id ${best / 1024} MB" else ""
    }

    /** Кадр анимации для подписчиков "frame": dt — миллисекунды с прошлого кадра. */
    fun frame(dt: Long) {
        emitWithBudget("frame", { m -> frameLimitOf(m) }, arrayOf<Any?>(dt.toDouble()))
    }

    // ------------------------------------------------------------------ события

    fun has(event: String): Boolean = mods.values.any { it.handlers[event]?.isNotEmpty() == true }

    /** Вызывает обработчики события во всех модах. Результаты (уже в Kotlin-виде) — по порядку. */
    /** События, обработчики которых сейчас выполняются: kb.enter() внутри "enter" не вызовет "enter" снова. */
    private val running = HashSet<String>()

    fun emit(event: String, vararg args: Any?): List<Any?> = emitWithBudget(event, null, args)

    private val notifiedAt = HashMap<String, Long>()

    /** A new notification: only which app sent it, never its title or text. Only while the keyboard is on screen. */
    fun notificationPosted(pkg: String, app: String) {
        if (privateMode || !has("notification") || !(shown || mods.values.any { overApps(it) })) return
        val now = SystemClock.uptimeMillis()
        if (now - (notifiedAt[pkg] ?: -10_000L) < 2000L) return
        notifiedAt[pkg] = now
        emit("notification", mapOf("package" to pkg, "app" to app))
    }

    /** The time limit of one "frame" call of [m]: [FRAME_LIMIT_MS], unless the mod asked for more or the switch is off. */
    private fun frameLimitOf(m: Mod): Long = when {
        !BetaPrefs.frameBudget -> CALL_BUDGET_MS
        m.plugin.callBudgetMs > CALL_BUDGET_MS -> m.plugin.callBudgetMs.toLong()
        else -> FRAME_LIMIT_MS
    }

    private fun emitWithBudget(event: String, budgetOf: ((Mod) -> Long)?, args: Array<out Any?>): List<Any?> {
        if (!has(event) || !running.add(event)) return emptyList()
        val out = ArrayList<Any?>()
        try {
            for (m in mods.values) {
                if (event == "frame" && m === studioOpened && !studioFrameNow) continue
                val hs = m.handlers[event] ?: continue
                val perm = EVENT_PERMS[event]
                if (perm != null && (privateMode || !m.has(perm))) continue
                // with the keyboard closed only the plugins that draw over apps hear about media and notifications
                if ((event == "media" || event == "notification") && !shown && !overApps(m)) continue
                // one cheap increment per delivery: the count shown in the security list (never what was delivered)
                if (perm != null && perm in PluginSafety.SENSITIVE) m.counts.getOrPut(perm) { java.util.concurrent.atomic.AtomicInteger() }.incrementAndGet()
                for (h in hs.toList()) {
                    exec(m, budgetOf?.invoke(m) ?: CALL_BUDGET_MS, event) {
                        fromJs(m.runtime.call(h, args, readResult = true))
                    }.onSuccess { out += it }
                }
            }
        } finally {
            running.remove(event)
        }
        return out
    }

    /** "key": обработчик может вернуть строку (ввести её вместо буквы) или false (отменить нажатие). */
    fun filterKey(text: String): String? {
        val results = emit("key", mapOf("text" to text))
        var cur: String? = text
        for (r in results) {
            if (r == false) return null
            if (r is String) cur = r
        }
        return cur
    }

    /** true — какой-то обработчик вернул false (отменить стандартное действие). */
    fun cancelled(event: String, vararg args: Any?): Boolean = emit(event, *args).any { it == false }

    fun suggestions(word: String, previous: String): List<String> =
        emit("suggest", mapOf("word" to word, "previous" to previous))
            .flatMap { r -> (r as? List<*>)?.mapNotNull { it?.toString()?.takeIf(String::isNotBlank) } ?: emptyList() }
            .distinct()

    /** 12.3.0 beta 10: what the person pressed, while its handler runs; kb.screenOpen keeps it for the game process. */
    private var trigger: GameTrigger? = null
    /** 12.3.0 beta 57: a timer that came from the person's own action is running. */
    private var userTimer = false

    private fun <T> withTrigger(t: GameTrigger?, block: () -> T): T {
        val old = trigger
        trigger = t
        try {
            return block()
        } finally {
            trigger = old
        }
    }

    fun runButton(pluginId: String, id: String) {
        val m = mods[pluginId] ?: return
        val fn = m.buttons[id]?.second ?: return
        withTrigger(GameTrigger("button", id)) { exec(m, CALL_BUDGET_MS, "button:" + id) { m.runtime.call(fn, emptyArray()) } }
    }

    /** Клавиша раскладки с "action": "pluginId/команда". */
    fun runCommand(spec: String): Boolean {
        val m = mods[spec.substringBefore('/')] ?: return false
        val fn = m.commands[spec.substringAfter('/')] ?: return false
        withTrigger(GameTrigger("command", spec.substringAfter('/'))) { exec(m, CALL_BUDGET_MS, "command") { m.runtime.call(fn, emptyArray()) } }
        return true
    }

    fun invoke(call: ScriptCall, vararg args: Any?) {
        val m = mods[call.pluginId]?.takeIf { it.runtime === call.runtime } ?: return
        val t = call.panelId?.let { GameTrigger("panel", it, call.ordinal, GameProc.encodeArgs(args)) }
        withTrigger(t) {
            exec(m, CALL_BUDGET_MS, "callback") {
                m.runtime.call(call.fn, args)
            }
        }
    }

    /** The handlers of the panel render that is running, in order, and of the last one that finished. */
    private var renderCalls: ArrayList<ScriptCall>? = null
    private var renderPanel = ""
    private var lastRender: List<ScriptCall> = emptyList()

    fun render(panel: ScriptPanel): List<UiNode> {
        val m = mods[panel.pluginId] ?: return listOf(UiNode.Error("Plugin is turned off"))
        val fn = m.panels[panel.id]?.second ?: return emptyList()
        val before = renderCalls
        val calls = ArrayList<ScriptCall>()
        renderCalls = calls
        renderPanel = panel.id
        try {
            return exec(m, CALL_BUDGET_MS, "panel:" + panel.id) { parseNodes(m, m.runtime.call(fn, emptyArray(), readResult = true)) }
                .getOrElse { listOf(UiNode.Error(describe(it))) }
        } finally {
            lastRender = calls
            renderCalls = before
        }
    }

    // ------------------------------------------------------------------ поле ввода мода

    private fun openPrompt(p: Prompt, title: String, hint: String, value: String) {
        prompt = p
        promptTitle = title
        promptHint = hint
        promptText = value
        bridge?.scriptPrompt(true)
    }

    /** Поле ввода из элемента input панели мода. */
    fun openInput(node: UiNode.Input) {
        val m = mods[node.onSubmit?.pluginId ?: node.onChange?.pluginId ?: return] ?: return
        openPrompt(Prompt(m, null, null, node.onSubmit, node.onChange), node.title, node.hint, node.value)
    }

    /** Клавиатура изменила текст в поле мода. */
    fun promptChanged(text: String) {
        promptText = text
        val p = prompt ?: return
        p.change?.let { invoke(it, text) }
        p.onChange?.let { fn -> exec(p.m, CALL_BUDGET_MS) { p.m.runtime.call(fn, arrayOf(text)) } }
    }

    /** ✓ или Enter. true — обработчик сразу открыл следующее поле. */
    fun promptSubmit(): Boolean {
        val p = prompt ?: return false
        prompt = null
        val text = promptText
        p.call?.let { invoke(it, text) }
        p.onSubmit?.let { fn -> exec(p.m, CALL_BUDGET_MS) { p.m.runtime.call(fn, arrayOf(text)) } }
        renderTick++
        return prompt != null
    }

    /** Поле закрыли без отправки: kb.prompt получает null. */
    fun promptClosed(): Boolean {
        val p = prompt ?: return false
        prompt = null
        p.onSubmit?.let { fn -> exec(p.m, CALL_BUDGET_MS) { p.m.runtime.call(fn, arrayOf(null)) } }
        return prompt != null
    }

    /** Пользователь поменял настройку мода в его карточке: событие "option" этому моду. */
    fun optionChanged(pluginId: String, id: String, value: Any?) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { optionChanged(pluginId, id, value) }
            return
        }
        val m = mods[pluginId] ?: return
        val hs = m.handlers["option"] ?: return
        for (h in hs.toList()) exec(m, CALL_BUDGET_MS, "option") {
            m.runtime.call(h, arrayOf(mapOf("id" to id, "value" to value)))
        }
        renderTick++
    }

    // ------------------------------------------------------------------ касания, устройство, сообщения

    /** Касание слоя мода (dp от угла клавиатуры); type — down, move, up. */
    fun touch(type: String, x: Float, y: Float, pointer: Int) {
        for (m in mods.values) {
            if (!m.touches) continue
            val hs = m.handlers["touch"] ?: continue
            for (h in hs.toList()) exec(m, CALL_BUDGET_MS, "touch") {
                // wx, wy: the same point in world coordinates of kb.panZoom / kb.view (equal to x, y while the camera is not moved)
                val z = ScriptView.zoom.toDouble()
                m.runtime.call(
                    h,
                    arrayOf(
                        mapOf(
                            "type" to type, "x" to x, "y" to y, "pointer" to pointer,
                            "wx" to (x - ScriptView.panX) / z, "wy" to (y - ScriptView.panY) / z
                        )
                    )
                )
            }
        }
    }

    private var lastViewEvent = 0L

    /** The camera moved by a finger gesture: the "view" event goes out at most 10 times a second, and once more when the gesture ends. */
    fun viewChanged(ended: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (!ended && now - lastViewEvent < 100L) return
        lastViewEvent = now
        if (!has("view")) return
        emit("view", ScriptView.toMap())
    }

    private fun publishPanZoom() {
        ScriptView.enabled = mods.values.any { it.panZoom }
    }

    private fun publishTouches() {
        val held = mods.values.filter { it.touches && it !== studioOpened }
        touchCapture = held.isNotEmpty()
        // если хоть один мод ловит всю клавиатуру, зона не нужна
        touchZone = if (held.isEmpty() || held.any { it.touchZone == null }) null else held.first().touchZone
        touchExit = held.firstOrNull()?.touchExit ?: "topEnd"
    }

    /** Кнопка ✕ поверх клавиатуры: снять перехват касаний у всех модов (им приходит touch с type "cancel"). */
    fun releaseTouches() {
        val held = mods.values.filter { it.touches }
        held.forEach { it.touches = false }
        publishTouches()
        for (m in held) {
            val hs = m.handlers["touch"] ?: continue
            for (h in hs.toList()) exec(m, CALL_BUDGET_MS, "touch") {
                m.runtime.call(h, arrayOf(mapOf("type" to "cancel", "x" to 0, "y" to 0, "pointer" to 0)))
            }
        }
        // ✕ слоя касаний закрывает и экран мода: на полном экране второй кнопки нет
        closeScreen()
    }

    private fun openScreen(m: Mod, mode: String, keys: Boolean, panel: ScriptPanel?, size: FloatArray?, exit: String, turn: Int = 0, orient: String? = null, pill: PillOptions? = null, from: GameTrigger? = null) {
        // мод могли выключить, пока вызов ждал очереди
        if (mods[m.plugin.id] !== m) return
        // a pill the user just swiped away cannot come straight back
        if (pill != null && pillBlockedMod == m.plugin.id && android.os.SystemClock.uptimeMillis() < pillBlockedUntil) return
        // 12.3.0 beta 10: a full-screen Lua game runs in a process of its own. The keyboard's copy of the plugin stops until the game ends.
        val appCtx = appContext
        if (appCtx != null && !GameProc.isGame && pill == null && GameProc.handsOff(
                m.plugin.scriptEngine == PluginScriptEngine.LUA, BetaPrefs.gameProcess, BetaPrefs.gameActivity, mode, keys, android.os.Build.VERSION.SDK_INT
            )
        ) {
            if (screenOwner != null) closeScreen("replaced")
            if (GameSessions.start(appCtx, m.plugin, turn, orient, panel?.id, exit, from)) {
                suspendForGame(m.plugin.id)
                return
            }
        }
        if (screenOwner != null && screenOwner !== m) closeScreen("replaced")
        screenOwner = m
        screenPill = pill != null
        screenAnimIn = pill?.animIn ?: "spring"
        screenAnimOut = pill?.animOut ?: "fade"
        screenTimeout = pill?.timeoutMs ?: 0L
        screenLeaving = null
        screenSerial++
        val ov = pill?.overApps == true && m.has("overlay") && appContext?.let { android.provider.Settings.canDrawOverlays(it) } == true
        screenOverlay = ov
        m.screenGl = glKeysOf(m.overlay)
        // the game process has no keyboard to put under the screen
        screenKeys = keys && !GameProc.isGame
        screenPanel = panel
        screenSize = size
        screenExit = exit
        screenTurn = turn
        // 12.1.0 beta 24: a full-screen screen may run in an Activity of its own (switch in Diagnostics). Set before the Activity is asked for,
        // because Android hides the keyboard window as the Activity starts, and the service must know that is not the end of the screen.
        val ctx = appContext
        val why = GameHost.whyNot(ctx != null && BetaPrefs.gameActivity, mode, keys, android.os.Build.VERSION.SDK_INT)
        screenInActivity = false
        // the game process keeps what its own Activity already noted (status, canvas size)
        if (mode == "fullscreen" && !GameProc.isGame) {
            GameHost.status = "keyboard window" + (why?.let { " ($it)" } ?: "")
            GameHost.canvas = null
        }
        if (GameProc.isGame) {
            // this process IS the game screen: nothing is started, the Activity that is up draws it
            screenInActivity = true
            gameOpened = true
        } else if (why == null && ctx != null) {
            screenInActivity = true
            val id = GameHost.launch(ctx, turn, orient)
            if (id < 0) screenInActivity = false
            else main.postDelayed({
                // Android may drop a start from a service without saying so: then the screen goes on in the keyboard window
                if (GameHost.launchIsCurrent(id) && screenInActivity && screenOwner === m && !GameHost.attached) {
                    screenInActivity = false
                    GameHost.status = "keyboard window (Android did not start the game screen within 1.5 s)"
                }
            }, 1500L)
        }
        screenMode = mode
        if (screenOverlay) appContext?.let { if (!PillOverlay.show(it)) screenOverlay = false } else PillOverlay.hide()
        // 12.1.0 beta 21: note that a plugin screen is open (a note that is still there at the next start means the process ended)
        appContext?.let { RunMarker.opened(it, m.plugin.id, if (screenInActivity) "$mode (own Activity)" else mode) }
        val hs = m.handlers["screen"] ?: return
        for (h in hs.toList()) exec(m, CALL_BUDGET_MS, "screen") {
            m.runtime.call(h, arrayOf(mapOf("open" to true, "mode" to mode)))
        }
    }

    /** Закрыть экран мода: кнопка ✕, скрытие клавиатуры или экран другого мода. Владелец получает событие "screen" с open: false. */
    fun closeScreen(reason: String = "exit") {
        val m = screenOwner ?: return
        if (reason == "dismissed") {
            pillBlockedMod = m.plugin.id
            pillBlockedUntil = android.os.SystemClock.uptimeMillis() + 3000L
        }
        screenOwner = null
        screenPill = false
        screenLeaving = null
        screenOverlay = false
        PillOverlay.hide()
        screenMode = null
        screenTurn = 0
        screenPanel = null
        screenSize = null
        if (screenInActivity) {
            screenInActivity = false
            // 12.1.0 beta 31: from here the close of the game screen is traced (Game screen: close: in the report)
            CloseTrace.begin()
            // in the game process a plugin may close and reopen at once (next level): finish only if nothing reopened it
            if (GameProc.isGame) main.post { if (screenOwner == null) GameHost.finish() } else GameHost.finish()
        }
        CloseTrace.timed("run marker") { appContext?.let { RunMarker.closed(it) } }
        val hs = m.handlers["screen"]
        if (hs != null) CloseTrace.timed("plugin screen handler") {
            for (h in hs.toList()) exec(m, CALL_BUDGET_MS, "screen") {
                m.runtime.call(h, arrayOf(mapOf("open" to false, "mode" to "", "reason" to reason)))
            }
        }
        endScreenLayers(m)
    }

    private fun glKeysOf(items: List<OverlayItem>): Set<String> = items.filterIsInstance<OverlayItem.Gl>().map { it.id ?: "gl" }.toSet()

    /**
     * 12.1.0 beta 79: the 3D layers a mod put over the keys while its screen was open go away with the screen. A game that did not clear its
     * layers when it ended left them in its overlay list, and the next time the keyboard showed, the old game picture was drawn over the keys
     * until the mod was switched off. Layers that were already there when the screen opened (an effect of the mod) stay, and so do the layers
     * under the keys (kb.background).
     */
    private fun endScreenLayers(m: Mod) {
        val base = m.screenGl
        m.screenGl = emptySet()
        val left = m.overlay.filter { it is OverlayItem.Gl && (it.id ?: "gl") !in base }
        if (left.isEmpty()) return
        m.overlay = m.overlay.filter { it !in left }
        log(m.plugin.id, "screen closed: ${left.size} 3D layer(s) it left over the keys were removed")
        publishOverlay()
    }

    /** Что мод может узнать об устройстве и экране — без личных данных. */
    fun device(): Map<String, Any?> {
        val ctx = appContext ?: return emptyMap()
        val cfg = ctx.resources.configuration
        val bat = runCatching { ctx.getSystemService(Context.BATTERY_SERVICE) as android.os.BatteryManager }.getOrNull()
        return mapOf(
            "sdk" to android.os.Build.VERSION.SDK_INT,
            "android" to android.os.Build.VERSION.RELEASE,
            "manufacturer" to android.os.Build.MANUFACTURER,
            "model" to android.os.Build.MODEL,
            "dark" to ((cfg.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES),
            "landscape" to (cfg.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE),
            "screenWidth" to cfg.screenWidthDp,
            "screenHeight" to cfg.screenHeightDp,
            "locale" to cfg.locales[0].toLanguageTag(),
            "battery" to bat?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY),
            "charging" to (bat?.isCharging ?: false),
            "powerSave" to PowerState.saver,
            "appVersion" to runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull(),
            "time" to System.currentTimeMillis(),
            "timezone" to java.util.TimeZone.getDefault().id
        )
    }

    /** kb.broadcast: событие "message" во всех модах, кроме отправителя. */
    private fun broadcast(from: Mod, name: String, data: Any?) {
        main.post {
            for (m in mods.values) {
                if (m === from) continue
                val hs = m.handlers["message"] ?: continue
                for (h in hs.toList()) exec(m, CALL_BUDGET_MS, "message") {
                    m.runtime.call(h, arrayOf(mapOf("from" to from.plugin.id, "name" to name, "data" to data)))
                }
            }
        }
    }

    // ------------------------------------------------------------------ звук и голос

    private var tts: android.speech.tts.TextToSpeech? = null
    private var ttsReady = false
    private val pendingSpeech = ArrayList<Triple<String, String, Pair<Float, Float>>>()
    private var activeTones = 0

    private fun speak(ctx: Context, text: String, lang: String, rate: Float, pitch: Float) {
        if (tts == null) {
            tts = android.speech.tts.TextToSpeech(ctx) { status ->
                main.post {
                    ttsReady = status == android.speech.tts.TextToSpeech.SUCCESS
                    if (ttsReady) pendingSpeech.forEach { (tx, l, rp) -> speakNow(tx, l, rp.first, rp.second) }
                    pendingSpeech.clear()
                }
            }
        }
        if (!ttsReady) {
            if (pendingSpeech.size < 20) pendingSpeech += Triple(text, lang, rate to pitch)
            return
        }
        speakNow(text, lang, rate, pitch)
    }

    private fun speakNow(text: String, lang: String, rate: Float, pitch: Float) {
        val t = tts ?: return
        if (lang.isNotEmpty()) runCatching { t.language = java.util.Locale.forLanguageTag(lang) }
        t.setSpeechRate(rate)
        t.setPitch(pitch)
        t.speak(text, android.speech.tts.TextToSpeech.QUEUE_ADD, null, "mod-${SystemClock.uptimeMillis()}")
    }

    /** Синтезированный звук: частота (Гц), длительность, громкость 0..1, форма волны. */
    private fun tone(freq: Double, ms: Int, volume: Float, wave: String) {
        if (activeTones >= 8) return
        activeTones++
        io.launch {
            try {
                val rate = 22050
                val n = (rate.toLong() * ms / 1000).toInt().coerceIn(1, rate * 5)
                val buf = ShortArray(n)
                val fadeIn = rate * 0.004
                val fadeOut = rate * 0.012
                for (i in 0 until n) {
                    val ph = (i * freq / rate) % 1.0
                    val v = when (wave) {
                        "square" -> if (ph < 0.5) 1.0 else -1.0
                        "saw" -> 2 * ph - 1
                        "triangle" -> 4 * kotlin.math.abs(ph - 0.5) - 1
                        "noise" -> Math.random() * 2 - 1
                        else -> kotlin.math.sin(2 * Math.PI * ph)
                    }
                    val env = minOf(1.0, i / fadeIn, (n - i) / fadeOut)
                    buf[i] = (v * env * volume * 0.6 * Short.MAX_VALUE).toInt().toShort()
                }
                val track = android.media.AudioTrack.Builder()
                    .setAudioAttributes(
                        android.media.AudioAttributes.Builder()
                            .setUsage(if (BuildConfig.PLAYER) android.media.AudioAttributes.USAGE_GAME else android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(if (BuildConfig.PLAYER) android.media.AudioAttributes.CONTENT_TYPE_MUSIC else android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                    )
                    .setAudioFormat(
                        android.media.AudioFormat.Builder().setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(rate).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build()
                    )
                    .setBufferSizeInBytes(n * 2)
                    .setTransferMode(android.media.AudioTrack.MODE_STATIC)
                    .build()
                try {
                    track.write(buf, 0, n)
                    track.play()
                    kotlinx.coroutines.delay(ms + 80L)
                } finally {
                    track.release()
                }
            } finally {
                withContext(Dispatchers.Main) { activeTones-- }
            }
        }
    }

    /** Файл архива мода как base64. Мелкие лежат в JSON плагина, большие (музыка) — настоящими файлами в его папке. */
    private fun fileBase64(ctx: Context, m: Mod, path: String): String? {
        val v = m.plugin.files[path] ?: return null
        if (!v.startsWith(PluginParser.MEDIA_MARK)) return v
        val f = PluginParser.mediaFile(ctx, m.plugin.id, v) ?: throw IllegalArgumentException("file \"$path\" is missing")
        require(f.length() <= 16L * 1024 * 1024) { "file \"$path\" is larger than 16 MB: only playAudio can use a file that big" }
        return android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP)
    }

    /** A text file of the mod's archive (a map, an entity …); null if the mod has no such file. */
    private fun pluginText(ctx: Context, m: Mod, path: String): String? {
        // 12.3.0 beta 57: a file kept as media is read as text straight from disk, without a trip through base64
        val stored = m.plugin.files[path] ?: return null
        if (stored.startsWith(PluginParser.MEDIA_MARK)) {
            val f = PluginParser.mediaFile(ctx, m.plugin.id, stored) ?: throw IllegalArgumentException("file \"$path\" is missing")
            require(f.length() <= WorldFiles.MAX_FILE_CHARS) { "file \"$path\" is larger than 4 MB" }
            return f.readText(Charsets.UTF_8)
        }
        val b64 = fileBase64(ctx, m, path) ?: return null
        val bytes = runCatching { android.util.Base64.decode(b64.substringAfter("base64,", b64), android.util.Base64.DEFAULT) }.getOrNull() ?: return null
        require(bytes.size <= WorldFiles.MAX_FILE_CHARS) { "file \"$path\" is larger than 4 MB" }
        return bytes.toString(Charsets.UTF_8)
    }

    /** 12.1.0 beta 2: where the sound of a plugin was written once (key: plugin, length and hash of its text). */
    private val voiceFiles = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Звук из data: URI или файла архива мода. Большие файлы архива (музыка) играют прямо с диска, без загрузки в память. */
    private fun playAudio(ctx: Context, m: Mod, src: String, o: Map<String, Any?>): Int {
        val loop = o["loop"] == true
        val gapless = o["gapless"] == true
        require(m.players.size < 8) { "playAudio: at most 8 sounds at once" }
        val stored = if (src.startsWith("data:")) null else m.plugin.files[src] ?: throw IllegalArgumentException("playAudio: no file \"$src\"")
        val path: String = if (stored != null && stored.startsWith(PluginParser.MEDIA_MARK)) {
            (PluginParser.mediaFile(ctx, m.plugin.id, stored) ?: throw IllegalArgumentException("playAudio: file \"$src\" is missing")).absolutePath
        } else {
            // 12.1.0 beta 2: a sound that was decoded once is played from its file again; before, every call decoded the whole base64 text first
            val raw = stored ?: src
            val cacheKey = if (BetaPrefs.voiceThread) "${m.plugin.id}|${raw.length}|${raw.hashCode()}" else null
            val known = cacheKey?.let { voiceFiles[it] }?.takeIf { java.io.File(it).exists() }
            known ?: run {
                val bytes = android.util.Base64.decode(stored ?: src.substringAfter(','), android.util.Base64.DEFAULT)
                require(bytes.size < 8 * 1024 * 1024) { "playAudio: file is larger than 8 MB" }
                val dir = java.io.File(ctx.cacheDir, "mod_audio").apply { mkdirs() }
                val f = java.io.File(dir, "${m.plugin.id.hashCode()}_${src.hashCode()}_${raw.hashCode()}.bin")
                if (!f.exists() || f.length() != bytes.size.toLong()) f.writeBytes(bytes)
                f.absolutePath.also { p -> if (cacheKey != null) voiceFiles[cacheKey] = p }
            }
        }
        val pid = m.nextPlayer++
        val voice = ModVoice(path, loop, gapless, m.reverb) { m.players.remove(pid) }
        applyVoiceOptions(voice, o)
        placeVoice(m, pid, voice, true)
        m.players[pid] = voice
        voice.start()
        return pid
    }

    /** 12.1.0 beta 76: log lines for pathfinding. The first three finds, every failure up to five, and a slow find (10 ms or more) up to three times. */
    private fun logPath(m: Mod, what: String, error: String?, points: Int, expanded: Int, ms: Double) {
        val msText = String.format(java.util.Locale.US, "%.1f", ms)
        if (error != null) {
            if (m.pathFailLogged < 5) { m.pathFailLogged++; log(m.plugin.id, "path: $what: $error after $expanded steps ($msText ms)") }
        } else if (m.pathLogged < 3) {
            m.pathLogged++
            log(m.plugin.id, "path: $what: $points points, $expanded steps, $msText ms")
        } else if (ms >= 10.0 && m.pathSlowLogged < 3) {
            m.pathSlowLogged++
            log(m.plugin.id, "path: $what: slow search, $expanded steps, $msText ms (lower maxNodes, use a bigger cell or fewer searches per second)")
        }
    }

    /** 12.1.0 beta 75: a voice with a `pos` gets its pan, distance and doppler pitch from the listener. Without a `pos` nothing changes. */
    private fun placeVoice(m: Mod, pid: Int, v: ModVoice, logIt: Boolean) {
        if (!v.place(m.listener, SystemClock.uptimeMillis())) return
        if (logIt && m.placedLogged < 3) {
            m.placedLogged++
            val p = v.pos!!
            log(m.plugin.id, "audio: sound $pid at ${fmt(p[0])}, ${fmt(p[1])}, ${fmt(p[2])}: distance ${fmt(v.distance)}, pan ${fmt(v.pan)}, pitch x${fmt(v.dopplerFactor)}" +
                if (!m.listenerSet) " (kb.audioListener was not called yet, the listener is at 0, 0, 0)" else "")
        }
    }

    private fun fmt(v: Float): String = if (v.isFinite()) String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.').let { if (it.isEmpty() || it == "-0") "0" else it } else "0"

    /** A place from a script: { x, y, z } or a list of three numbers. false, null or anything else is no place. */
    private fun readPos(v: Any?): FloatArray? {
        fun n(x: Any?): Float? = (x as? Number)?.toFloat()?.takeIf { it.isFinite() }
        val out = when (v) {
            is Map<*, *> -> floatArrayOf(n(v["x"]) ?: return null, n(v["y"]) ?: return null, n(v["z"]) ?: return null)
            is List<*> -> if (v.size >= 3) floatArrayOf(n(v[0]) ?: return null, n(v[1]) ?: return null, n(v[2]) ?: return null) else return null
            else -> return null
        }
        return out
    }

    /** Общие поля kb.playAudio и kb.setAudio: volume, pan, pitch, rate, distance, maxDistance, reverb, reverbSize. */
    private fun applyVoiceOptions(v: ModVoice, o: Map<String, Any?>) {
        fun f(k: String): Float? = (o[k] as? Number)?.toFloat()?.takeIf { it.isFinite() }
        f("volume")?.let { v.volume = it.coerceIn(0f, 1f) }
        f("pan")?.let { v.pan = it.coerceIn(-1f, 1f) }
        f("pitch")?.let { v.pitch = it.coerceIn(0.25f, 4f) }
        f("rate")?.let { v.rate = it.coerceIn(0.25f, 4f) }
        f("distance")?.let { v.distance = it.coerceAtLeast(0f) }
        f("maxDistance")?.let { v.maxDistance = it.coerceAtLeast(1f) }
        f("reverb")?.let { v.reverbSend = it.coerceIn(0f, 1f) }
        f("reverbSize")?.let { v.reverbSize = it.coerceIn(0f, 1f) }
        // 12.1.0 beta 75, positional audio: pos = { x, y, z } puts the sound in the world (pos = false takes it out again), doppler 0..4 is the
        // strength of the pitch shift (0 off, 1 real physics), refDistance and rolloff shape how the volume falls with distance
        if (o.containsKey("pos")) {
            v.pos = readPos(o["pos"])
            if (v.pos == null) {
                v.dopplerFactor = 1f
                v.dopplerTracker.reset()
            }
        }
        f("doppler")?.let { v.doppler = it.coerceIn(0f, 4f); if (v.doppler <= 0f) { v.dopplerFactor = 1f; v.dopplerTracker.reset() } }
        f("refDistance")?.let { v.refDistance = it.coerceIn(0.01f, 10_000f) }
        f("rolloff")?.let { v.rolloff = it.coerceIn(0f, 10f) }
    }

    /**
     * 12.1.0 beta 19: the vibrator is a call to another process, and it was seen holding the main thread for 86 ms (kb.haptic in the slow
     * host call list, BinderProxy.transactNative in the slow-frame log). It now runs on one background thread. Up to 4 are waiting;
     * a haptic that would be the fifth is dropped, because a vibration that late is no use.
     */
    private val hapticQueue = java.util.concurrent.ThreadPoolExecutor(
        1, 1, 10L, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.ArrayBlockingQueue<Runnable>(4),
        { r -> Thread(r, "haptic").apply { isDaemon = true } },
        java.util.concurrent.ThreadPoolExecutor.DiscardPolicy()
    ).apply { allowCoreThreadTimeOut(true) }

    private fun haptic(ctx: Context, kind: String, pattern: LongArray?) {
        hapticQueue.execute { hapticNow(ctx, kind, pattern) }
    }

    private fun hapticNow(ctx: Context, kind: String, pattern: LongArray?) {
        runCatching {
            val vib = if (android.os.Build.VERSION.SDK_INT >= 31) {
                (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as android.os.VibratorManager).defaultVibrator
            } else @Suppress("DEPRECATION") (ctx.getSystemService(Context.VIBRATOR_SERVICE) as android.os.Vibrator)
            val effect = when {
                pattern != null -> android.os.VibrationEffect.createWaveform(pattern, -1)
                android.os.Build.VERSION.SDK_INT >= 29 -> android.os.VibrationEffect.createPredefined(
                    when (kind) {
                        "click" -> android.os.VibrationEffect.EFFECT_CLICK
                        "heavy" -> android.os.VibrationEffect.EFFECT_HEAVY_CLICK
                        "double" -> android.os.VibrationEffect.EFFECT_DOUBLE_CLICK
                        else -> android.os.VibrationEffect.EFFECT_TICK
                    }
                )
                else -> android.os.VibrationEffect.createOneShot(if (kind == "heavy") 40L else 15L, android.os.VibrationEffect.DEFAULT_AMPLITUDE)
            }
            vib.vibrate(effect)
        }
    }

    /** Файлы мода: своя папка, только простые имена, всего не больше 32 МБ. */
    private fun modDir(ctx: Context, m: Mod): java.io.File =
        java.io.File(java.io.File(ctx.filesDir, "plugin_files"), m.plugin.id.replace(Regex("[^A-Za-z0-9._-]"), "_")).apply { mkdirs() }

    private fun modFile(ctx: Context, m: Mod, name: String): java.io.File {
        require(Regex("^[A-Za-z0-9._-]{1,100}$").matches(name) && name != "." && name != "..") {
            "files: file names may use Latin letters, digits and . _ - (up to 100 characters)"
        }
        return java.io.File(modDir(ctx, m), name)
    }

    private fun checkQuota(ctx: Context, m: Mod, adding: Int, replacing: java.io.File) {
        val used = modDir(ctx, m).listFiles()?.filter { it != replacing }?.sumOf { it.length() } ?: 0L
        require(used + adding <= 32L * 1024 * 1024) { "files: a mod may keep at most 32 MB of files" }
    }

    private fun digest(algo: String, text: String): String =
        java.security.MessageDigest.getInstance(algo).digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Клавиша по имени для kb.sendKey: "a", "f5", "tab", "page_up" или число — код Android. */
    private fun keyCodeOf(v: Any?): Int {
        if (v is Number) return v.toInt()
        val name = v?.toString()?.trim()?.lowercase().orEmpty()
        val alias = when (name) {
            "esc" -> "escape"
            "backspace" -> "del"
            "delete" -> "forward_del"
            "home" -> "move_home"
            "end" -> "move_end"
            "pageup" -> "page_up"
            "pagedown" -> "page_down"
            "return" -> "enter"
            " " -> "space"
            else -> name
        }
        val code = android.view.KeyEvent.keyCodeFromString("KEYCODE_" + alias.uppercase())
        require(code != android.view.KeyEvent.KEYCODE_UNKNOWN) { "sendKey: unknown key \"$name\"" }
        return code
    }

    // ------------------------------------------------------------------ преобразования JS ⇄ Kotlin

    /**
     * The runtimes (QuickJS, Lua) already hand over plain values: null, ScriptUndefined, String, Boolean, Double, List, Map
     * and script functions. This only flattens the few odd cases (undefined, other number types, text-like values).
     */
    internal fun fromJs(v: Any?): Any? = when {
        v == null || v === ScriptUndefined -> null
        v is CharSequence -> v.toString()
        v is Boolean -> v
        v is Number -> v.toDouble()
        v is PluginScriptFunction || v is Map<*, *> || v is List<*> -> v
        else -> v.toString()
    }

    private fun str(a: Array<Any?>, i: Int, def: String = ""): String =
        a.getOrNull(i)?.takeIf { it !== ScriptUndefined }?.let { jsString(it) } ?: def

    private fun num(a: Array<Any?>, i: Int, def: Double): Double =
        a.getOrNull(i)?.takeIf { it !== ScriptUndefined }?.let { jsNumber(it) }?.takeIf { !it.isNaN() } ?: def

    private fun opts(a: Array<Any?>, i: Int): Map<String, Any?> = (fromJs(a.getOrNull(i)) as? Map<*, *>)
        ?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()

    private fun need(m: Mod, perm: String) {
        if (!m.has(perm)) throw IllegalStateException("permission \"$perm\" is required in the permissions field")
        m.used[perm] = SystemClock.uptimeMillis()
        if (perm in PluginSafety.SENSITIVE) m.counts.getOrPut(perm) { java.util.concurrent.atomic.AtomicInteger() }.incrementAndGet()
    }

    // ------------------------------------------------------------------ API kb.*

    private fun bindings(m: Mod): Map<String, Any?> {
        val globals = linkedMapOf<String, Any?>()
        val ctx = appContext!!
        val id = m.plugin.id
        fun def(obj: MutableMap<String, Any?>, name: String, body: (Array<Any?>) -> Any?) {
            obj[name] = ScriptBinding(name, invoke = body)
        }
        fun b() = bridge

        val kb = linkedMapOf<String, Any?>("pluginId" to id, "apiVersion" to 4)
        // --- регистрация
        def(kb, "on") { a ->
            val ev = str(a, 0)
            val fn = a.getOrNull(1).scriptFunction() ?: throw IllegalArgumentException("kb.on(event, function)")
            m.handlers.getOrPut(ev) { ArrayList() } += fn
            main.post { publish() }
            Unit
        }
        def(kb, "off") { a -> m.handlers.remove(str(a, 0)); main.post { publish() }; Unit }
        def(kb, "addButton") { a ->
            val o = opts(a, 0)
            val title = o["title"]?.toString() ?: throw IllegalArgumentException("addButton: title is required")
            val bid = o["id"]?.toString() ?: title
            m.buttons[bid] = ScriptButton(id, bid, title, o["icon"]?.toString() ?: "🔘", o["toolbar"] == true) to (o["onClick"].scriptFunction())
            main.post { publish() }
            bid
        }
        def(kb, "removeButton") { a -> m.buttons.remove(str(a, 0)); main.post { publish() }; Unit }
        def(kb, "addPanel") { a ->
            val o = opts(a, 0)
            val title = o["title"]?.toString() ?: throw IllegalArgumentException("addPanel: title is required")
            val pid = o["id"]?.toString() ?: title
            m.panels[pid] = ScriptPanel(id, pid, title, o["icon"]?.toString() ?: m.plugin.icon) to (o["render"].scriptFunction())
            main.post { publish() }
            pid
        }
        def(kb, "addCommand") { a ->
            val fn = a.getOrNull(1).scriptFunction() ?: throw IllegalArgumentException("kb.addCommand(name, function)")
            m.commands[str(a, 0)] = fn
            Unit
        }
        def(kb, "refresh") { _ -> main.post { renderTick++ }; Unit }

        // --- текст
        def(kb, "commit") { a -> b()?.scriptCommit(str(a, 0)); Unit }
        def(kb, "insert") { a -> b()?.scriptCommit(str(a, 0)); Unit }
        def(kb, "deleteBefore") { a -> b()?.scriptDelete(num(a, 0, 1.0).toInt().coerceIn(0, 5_000), 0); Unit }
        def(kb, "deleteAfter") { a -> b()?.scriptDelete(0, num(a, 0, 1.0).toInt().coerceIn(0, 100_000)); Unit }
        def(kb, "replaceBefore") { a ->
            b()?.scriptDelete(num(a, 0, 0.0).toInt().coerceIn(0, 100_000), 0)
            b()?.scriptCommit(str(a, 1))
            Unit
        }
        def(kb, "textBefore") { a -> need(m, "read_text"); if (privateMode) "" else b()?.scriptTextBefore(num(a, 0, 200.0).toInt().coerceIn(0, 5_000)).orEmpty() }
        def(kb, "textAfter") { a -> need(m, "read_text"); if (privateMode) "" else b()?.scriptTextAfter(num(a, 0, 200.0).toInt().coerceIn(0, 5_000)).orEmpty() }
        def(kb, "selectedText") { _ -> need(m, "read_text"); b()?.scriptSelected().orEmpty() }
        def(kb, "currentWord") { _ ->
            need(m, "read_text")
            Regex("[\\p{L}\\p{M}\\p{N}'_-]+$").find(b()?.scriptTextBefore(64).orEmpty())?.value.orEmpty()
        }
        def(kb, "setSelection") { a -> b()?.scriptSetSelection(num(a, 0, 0.0).toInt(), num(a, 1, num(a, 0, 0.0)).toInt()); Unit }
        def(kb, "key") { a -> b()?.scriptKey(str(a, 0).lowercase()); Unit }
        def(kb, "enter") { _ -> b()?.scriptKey("enter"); Unit }

        // --- состояние клавиатуры
        def(kb, "language") { _ -> b()?.scriptLanguage() ?: "" }
        def(kb, "setLanguage") { a -> b()?.scriptSetLanguage(str(a, 0)) ?: false }
        def(kb, "languages") { _ -> Languages.enabled(KeyboardPrefs.current(ctx)).map { it.id } }
        def(kb, "shift") { _ -> b()?.scriptShift() ?: "off" }
        def(kb, "setShift") { a -> b()?.scriptSetShift(str(a, 0)); Unit }
        // приложение и подсказка поля выдают, где человек печатает (банк, мессенджер) — только с read_text
        def(kb, "field") { _ ->
            val f = b()?.scriptField() ?: emptyMap<String, Any?>()
            if (m.has("read_text") && !privateMode) f else f - setOf("package", "hint")
        }
        def(kb, "openPanel") { a -> b()?.scriptOpenPanel(str(a, 0, "keyboard")); Unit }
        def(kb, "closePanel") { _ -> b()?.scriptOpenPanel("keyboard"); Unit }
        def(kb, "hide") { _ -> b()?.scriptHide(); Unit }
        def(kb, "status") { a -> b()?.scriptStatus(str(a, 0)); Unit }
        def(kb, "toast") { a -> Toast.makeText(ctx, str(a, 0), Toast.LENGTH_SHORT).show(); Unit }
        def(kb, "vibrate") { a -> b()?.scriptVibrate(num(a, 0, 20.0).toInt().coerceIn(1, 400)); Unit }
        // 12.1.0 alpha 15: kb.bench("begin", name, objectCount) starts a measured run and returns "" or the reason it did not start;
        // kb.bench("end", note) saves the run (frames, memory, collections, battery, heat) and returns its line. Numbers only.
        // 12.1.0 alpha 27: a grid of noise values in one call, for both engines (a QuickJS plugin cannot afford one call per value)
        def(kb, "noiseGrid") { a ->
            if (!BetaPrefs.nativeNoise) throw IllegalStateException("kb.noiseGrid is switched off (Diagnostics > Performance > Native noise functions)")
            NoiseMath.grid(opts(a, 0))
        }
        def(kb, "bench") { a ->
            when (str(a, 0)) {
                "begin" -> Bench.begin(ctx, str(a, 1, "run"), num(a, 2, 0.0).toInt())
                "end" -> Bench.end(ctx, str(a, 1).take(60)).orEmpty()
                "cancel" -> { Bench.cancel(); "" }
                else -> throw IllegalArgumentException("kb.bench(\"begin\" | \"end\" | \"cancel\", ...)")
            }
        }

        // --- слой поверх клавиатуры, клавиши и анимация
        def(kb, "overlay") { a ->
            val timed = FrameCost.on
            val t0 = if (timed) System.nanoTime() else 0L
            m.overlay = parseItems(m, fromJs(a.getOrNull(0)))
            val t1 = if (timed) System.nanoTime() else 0L
            publishOverlay()
            if (timed) {
                LuaHostStats.part("overlay parse", t1 - t0)
                LuaHostStats.part("overlay publish", System.nanoTime() - t1)
            }
            Unit
        }
        def(kb, "clearOverlay") { _ -> m.overlay = emptyList(); publishOverlay(); Unit }
        // retained groups: send a set of elements once, then draw it with { type: "group", key } in kb.overlay / kb.background
        // 12.3.0 beta 3: from a Lua plugin, plain shapes and text are read straight from the flat arguments (see OverlayFlat).
        // Anything else goes the old way.
        val groupFlat = fun(r: FlatReader, argc: Int): Any? {
            if (argc != 2 || r.peekTag() != FlatReader.W_STR) return ScriptBinding.NOT_HANDLED
            r.readTag()
            val key = r.readText().take(64)
            if (key.isBlank()) return ScriptBinding.NOT_HANDLED
            // 12.3.0 beta 55: the same group sent again is not read again
            if (OverlayGroups.unchanged(id, key, r)) return true
            r.markValue()
            val items = OverlayFlat.read(r) ?: return ScriptBinding.NOT_HANDLED
            OverlayGroups.put(id, key, items, r.sliceSinceMark())
            return true
        }
        kb["defineGroup"] = ScriptBinding("defineGroup", groupFlat) { a ->
            val key = str(a, 0).take(64)
            if (key.isBlank()) false
            else {
                OverlayGroups.put(id, key, parseItems(m, fromJs(a.getOrNull(1))))
                true
            }
        }
        def(kb, "removeGroup") { a -> OverlayGroups.remove(id, str(a, 0).take(64)) }
        // the camera of world groups: kb.view() reads it, kb.view({ x, y, zoom }) sets it (x, y in dp), kb.panZoom() lets fingers move it
        def(kb, "view") { a ->
            val o = opts(a, 0)
            if (o.isNotEmpty()) {
                ScriptView.set((o["x"] as? Number)?.toFloat(), (o["y"] as? Number)?.toFloat(), (o["zoom"] as? Number)?.toFloat())
            }
            ScriptView.toMap()
        }
        def(kb, "toWorld") { a ->
            val z = ScriptView.zoom.toDouble()
            mapOf("x" to (num(a, 0, 0.0) - ScriptView.panX) / z, "y" to (num(a, 1, 0.0) - ScriptView.panY) / z)
        }
        def(kb, "toScreen") { a ->
            val z = ScriptView.zoom.toDouble()
            mapOf("x" to num(a, 0, 0.0) * z + ScriptView.panX, "y" to num(a, 1, 0.0) * z + ScriptView.panY)
        }
        // kb.panZoom({ min: 0.5, max: 6, mode: "two" | "any" }) / kb.panZoom(false); works while kb.captureTouches is on
        def(kb, "panZoom") { a ->
            val first = fromJs(a.getOrNull(0))
            m.panZoom = !(first is Boolean && !first)
            val o = (first as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: opts(a, 1)
            (o["min"] as? Number)?.toFloat()?.takeIf { it > 0f }?.let { ScriptView.minZoom = it }
            (o["max"] as? Number)?.toFloat()?.takeIf { it > 0f }?.let { ScriptView.maxZoom = it }
            (o["mode"]?.toString())?.takeIf { it == "two" || it == "any" }?.let { ScriptView.mode = it }
            if (ScriptView.maxZoom < ScriptView.minZoom) ScriptView.maxZoom = ScriptView.minZoom
            publishPanZoom()
            Unit
        }
        // то же, но под клавишами: фон, волны, частицы — клавиши остаются сверху
        def(kb, "background") { a ->
            m.background = parseItems(m, fromJs(a.getOrNull(0)))
            publishOverlay()
            Unit
        }
        def(kb, "clearBackground") { _ -> m.background = emptyList(); publishOverlay(); Unit }
        // --- наклон и эффекты клавиш, шейдер на всю клавиатуру
        def(kb, "keyEffects") { a ->
            val v = fromJs(a.getOrNull(0)) as? Map<*, *>
            m.keyFx = v?.entries?.take(200)?.mapNotNull { (k, x) -> (x as? Map<*, *>)?.let { k.toString() to KeyFx.parse(it) } }?.toMap() ?: emptyMap()
            publishKeyFx()
            Unit
        }
        def(kb, "keyboardEffect") { a ->
            ModFx.keyboardFx = (fromJs(a.getOrNull(0)) as? Map<*, *>)?.let { KeyFx.parse(it) }
            Unit
        }
        def(kb, "postEffect") { a ->
            val o = fromJs(a.getOrNull(0)) as? Map<*, *>
            if (o == null) {
                ModFx.post = null
                syncDevices()
                return@def true
            }
            val src = o["src"]?.toString().orEmpty()
            val prog = ModShaders.program(src)
            if (prog == null || !prog.hasContent) {
                log(id, "✕ postEffect: " + (ModShaders.error(src) ?: if (prog == null) "needs Android 13 or newer" else "the shader needs a uniform shader content"))
                ModFx.post = null
                syncDevices()
                return@def false
            }
            ModFx.post = PostEffect(prog, (o["uniforms"] as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap())
            syncDevices()
            true
        }
        def(kb, "shaderError") { a -> ModShaders.error(str(a, 0)) }
        def(kb, "glError") { a -> GlSupport.error(str(a, 0)) }
        // отладочная строка поверх GL-слоёв: fps, время кадра, коэффициент разрешения, нагрев телефона, последняя ошибка шейдера
        def(kb, "glDebug") { a ->
            val v = a.getOrNull(0)
            val on = v == true || (v is Number && v.toInt() != 0)
            GlSupport.perfVisible.value = on
            on
        }
        // меняет uniform GL-слоя с этим id (поле id в элементе type: "gl") без пересылки списка: рендерер подхватит значения на следующем кадре
        def(kb, "glUniforms") { a ->
            val gid = str(a, 0)
            val patch = fromJs(a.getOrNull(1)) as? Map<*, *>
            if (gid.isEmpty() || patch == null) return@def false
            GlSupport.putUniforms(GlSupport.liveKey(id, gid), patch.entries.associate { it.key.toString() to it.value })
            true
        }
        // streamed meshes: kb.glTile(set, tile, { attribs, indices, mode, center?, radius? }) adds or replaces one tile of the set a layer names in `tiles`;
        // kb.glTile(set, tile, null) removes it; kb.glTileView(set, [x, y, z], radius) hides tiles further away; kb.glTileClear(set); kb.glTiles(set) -> { tiles, numbers }
        def(kb, "glTile") { a ->
            val setId = TileSets.cleanId(str(a, 0)) ?: throw IllegalArgumentException("glTile: the set name is 1 to 64 characters from A-Z a-z 0-9 . _ : -")
            val tileId = TileSets.cleanId(str(a, 1)) ?: throw IllegalArgumentException("glTile: the tile name is 1 to 64 characters from A-Z a-z 0-9 . _ : -")
            val setKey = GlSupport.liveKey(id, setId)
            val raw = fromJs(a.getOrNull(2))
            if (raw == null) return@def GlSupport.tiles.remove(setKey, tileId)
            val o = raw as? Map<*, *> ?: throw IllegalArgumentException("glTile: the third argument is { attribs, indices, ... } or null")
            val mesh = GlMesh.parse(o.filterKeys { it != "key" }) ?: throw IllegalArgumentException("glTile: the tile has no mesh data (attribs)")
            val numbers = mesh.attribs.values.sumOf { it.data.size } + (mesh.indices?.size ?: 0)
            val center = (o["center"] as? List<*>)?.takeIf { it.size >= 3 }?.let { c -> FloatArray(3) { i -> (c[i] as? Number)?.toFloat() ?: 0f } }
            val radius = (o["radius"] as? Number)?.toFloat() ?: 0f
            GlSupport.tiles.put(setKey, tileId, mesh, numbers, center, radius, o["soft"] == true)?.let { throw IllegalArgumentException("glTile: $it") }
            true
        }
        // 12.3.0 beta 7: the units of kb.world2d (used by the Lua prelude), see World2dCore
        def(kb, "world2dNew") { a -> PluginWorld2d.create(id, str(a, 0), num(a, 1, 64.0).toInt(), num(a, 2, 64.0).toInt()); true }
        def(kb, "world2dSync") { a -> PluginWorld2d.sync(id, str(a, 0), fromJs(a.getOrNull(1))); true }
        def(kb, "world2dStep") { a -> PluginWorld2d.step(id, str(a, 0), fromJs(a.getOrNull(1))) }
        def(kb, "world2dOrder") { a -> PluginWorld2d.order(id, str(a, 0), num(a, 1, 0.0), num(a, 2, 0.0), num(a, 3, 0.0).toInt(), num(a, 4, 0.0).toInt(), fromJs(a.getOrNull(5))) }
        def(kb, "world2dPositions") { a -> PluginWorld2d.positions(id, str(a, 0), num(a, 1, -1.0).toInt()) }
        def(kb, "world2dFog") { a -> PluginWorld2d.fogAt(id, str(a, 0), num(a, 1, 0.0).toInt(), num(a, 2, 0.0).toInt()) }
        def(kb, "world2dFree") { a -> PluginWorld2d.free(id, str(a, 0)); true }
        def(kb, "glTileView") { a ->
            val setId = TileSets.cleanId(str(a, 0)) ?: return@def false
            val pos = (fromJs(a.getOrNull(1)) as? List<*>)?.takeIf { it.size >= 3 }?.let { c -> FloatArray(3) { i -> (c[i] as? Number)?.toFloat() ?: 0f } }
            GlSupport.tiles.setView(GlSupport.liveKey(id, setId), pos, num(a, 2, 0.0).toFloat())
        }
        def(kb, "glTileClear") { a ->
            val setId = TileSets.cleanId(str(a, 0)) ?: return@def false
            GlSupport.tiles.clear(GlSupport.liveKey(id, setId))
        }
        def(kb, "glTiles") { a ->
            val setId = TileSets.cleanId(str(a, 0)) ?: return@def null
            GlSupport.tiles.info(GlSupport.liveKey(id, setId))?.let { (n, f) -> mapOf("tiles" to n, "numbers" to f.toDouble()) }
        }
        // changes the 3D scene of the gl layer with this id (scene: { ... } in the element), see PLUGINS.md "3D scenes": the renderer picks the change up on its next frame
        val sceneCall = { a: Array<Any?> ->
            val pushT0 = System.nanoTime()
            val gid = str(a, 0)
            val patch = fromJs(a.getOrNull(1)) as? Map<*, *>
            if (gid.isEmpty() || patch == null) false
            else {
                val named = GlSupport.patchScene(GlSupport.liveKey(id, gid), patch)
                if (named == null) false else {
                    registerSceneTexturesTimed(m, named)
                    // 12.2.0 beta 31: the time of this call and the objects it carried, for the tick recorder (PerfTicks)
                    val carried = patch["objects"]
                    PerfTicks.push(System.nanoTime() - pushT0, (carried as? Map<*, *>)?.size ?: (carried as? List<*>)?.size ?: 0, 0)
                    true
                }
            }
        }
        // 12.1.0 beta 15: from a Lua plugin the patch is read straight from the flat arguments into the scene (no map and list per object).
        // Anything but (text, table) goes the old way, and so does a call with the switch off.
        val sceneFlat = fun(r: FlatReader, argc: Int): Any? {
            if (argc != 2 || r.peekTag() != FlatReader.W_STR) return ScriptBinding.NOT_HANDLED
            val pushT0 = System.nanoTime()
            r.readTag()
            val gid = r.readText()
            if (gid.isEmpty() || r.peekTag() != FlatReader.W_MAP) return ScriptBinding.NOT_HANDLED
            val named = GlSupport.patchSceneFlat(GlSupport.liveKey(id, gid), r) ?: return false
            registerSceneTexturesTimed(m, named)
            // 12.2.0 beta 31: the time of this call and the objects it carried (SceneFlatPatch counted them), for the tick recorder (PerfTicks)
            PerfTicks.push(System.nanoTime() - pushT0, SceneFlatPatch.lastObjects, SceneFlatPatch.lastCreated)
            return true
        }
        kb["scene"] = ScriptBinding("scene", sceneFlat) { a -> sceneCall(a) }
        // 12.3.0 beta 63, bulk move: kb.sceneGroup(id, name, ids) remembers a list of object ids of a layer; kb.sceneMove(id, name, pos, rot)
        // then moves them all with flat lists of numbers, three per object in the order of the ids (see SceneMove). Nil for ids forgets a group.
        val moveGroups = HashMap<String, Array<String>>()
        def(kb, "sceneGroup") { a ->
            val gid = str(a, 0)
            val name = str(a, 1)
            val list = fromJs(a.getOrNull(2)) as? List<*>
            val key = gid + "\n" + name
            if (gid.isEmpty() || name.isEmpty()) false
            else if (list == null) moveGroups.remove(key) != null
            else {
                if (list.size > SceneMove.MAX_IDS) throw IllegalArgumentException("sceneGroup: ${SceneMove.MAX_IDS} ids at most")
                if (key !in moveGroups && moveGroups.size >= SceneMove.MAX_GROUPS) throw IllegalArgumentException("sceneGroup: ${SceneMove.MAX_GROUPS} groups at most")
                moveGroups[key] = Array(list.size) { list[it]?.toString() ?: "" }
                true
            }
        }
        def(kb, "sceneMove") { a ->
            val pushT0 = System.nanoTime()
            val gid = str(a, 0)
            val ids = moveGroups[gid + "\n" + str(a, 1)]
            val pos = fromJs(a.getOrNull(2)) as? List<*>
            val rot = fromJs(a.getOrNull(3)) as? List<*>
            if (ids == null || (pos == null && rot == null)) false
            else {
                val moved = GlSupport.moveScene(GlSupport.liveKey(id, gid), ids, pos, rot)
                if (moved < 0) false
                else {
                    // counted with the kb.scene calls of the tick recorder
                    PerfTicks.push(System.nanoTime() - pushT0, moved, 0)
                    true
                }
            }
        }
        // 12.3.0 beta 65, rigs: kb.sceneRig(id, root, parts) hangs the parts on the root object where they stand now. From then on a move
        // or turn of the root carries them. A nil root lets them go, again where they stand. Returns how many changed, or false.
        def(kb, "sceneRig") { a ->
            val gid = str(a, 0)
            val root = (a.getOrNull(1) as? CharSequence)?.toString()?.takeIf { it.isNotEmpty() }
            val parts = fromJs(a.getOrNull(2)) as? List<*>
            if (parts == null) false
            else {
                if (parts.size > SceneMove.MAX_IDS) throw IllegalArgumentException("sceneRig: ${SceneMove.MAX_IDS} parts at most")
                val changed = GlSupport.rigScene(GlSupport.liveKey(id, gid), root, Array(parts.size) { parts[it]?.toString() ?: "" })
                if (changed < 0) false else changed
            }
        }
        // kb.scenePick(id, x, y, width, height): the id of the object under a tap, or nil
        kb["scenePick"] = ScriptBinding("scenePick") { a ->
            fun num(i: Int) = (a.getOrNull(i) as? Number)?.toFloat() ?: 0f
            val state = SceneStore.peek(GlSupport.liveKey(id, str(a, 0)))
            val w = num(3).toInt()
            val hgt = num(4).toInt()
            if (state == null || w <= 0 || hgt <= 0) null
            else ScenePick.at(state, w, hgt, num(1), num(2))
        }
        // physics (Jolt): kb.physics.create / addBody / addCharacter / step ..., see PLUGINS.md "Physics". The library is loaded on the first call.
        // navigation meshes (Recast + Detour): kb.nav.create / addMesh / addBoxes / bake / find ..., see POCKETLIGHT.md "Navigation meshes". The library is loaded on the first call.
        // lightmap baker: kb.bake.create / addSurface / addBoxes / addLight / run / status / texture ..., see POCKETLIGHT.md "Lightmap baker". The library is loaded on the first call.
        kb["bake"] = PluginBake.api(id, BakeIo(
            write = { name, bytes -> val f = modFile(ctx, m, name); checkQuota(ctx, m, bytes.size, f); f.writeBytes(bytes) },
            read = { name -> modFile(ctx, m, name).takeIf { it.exists() }?.readBytes() }
        ))
        // terrain noise (FastNoiseLite): kb.fnl.create / get / warp / grid / destroy, see POCKETLIGHT.md "Terrain noise". Plain Java, nothing to load.
        kb["fnl"] = PluginFnl.api(id)
        // maps, entities and models as separate files of the mod: kb.loadMap("maps/valley.json"), kb.loadEntity("villager")
        def(kb, "loadMap") { a ->
            val path = WorldFiles.cleanPath(str(a, 0)) ?: throw IllegalArgumentException("loadMap: \"${str(a, 0)}\" is not a valid file name")
            val text = pluginText(ctx, m, path) ?: throw IllegalArgumentException("loadMap: the mod has no file \"$path\"")
            val resolved = WorldFiles.resolve(WorldFiles.parseMap(path, text)) { p -> pluginText(ctx, m, p) }
            for (p in resolved.problems.take(8)) log(id, "⚠ " + p)
            WorldFiles.toScript(resolved)
        }
        def(kb, "loadEntity") { a ->
            val path = WorldFiles.entityPath(str(a, 0)) ?: throw IllegalArgumentException("loadEntity: \"${str(a, 0)}\" is not a valid entity name")
            val text = pluginText(ctx, m, path) ?: throw IllegalArgumentException("loadEntity: the mod has no file \"$path\"")
            val problems = ArrayList<String>()
            val e = WorldFiles.parseEntity(path, text, problems)
            for (p in problems.take(8)) log(id, "⚠ " + p)
            e?.let { WorldFiles.entityToScript(it) }
        }
        // 12.3.0 beta 51: the creator's Studio changes, read before the script builds its collision
        SceneEdits.load(id, runCatching { pluginText(ctx, m, SceneEdits.PATH) }.getOrNull())
        def(kb, "sceneEdits") { a -> SceneEdits.report(id, str(a, 0)) }
        // the object as it really is now, Studio changes included: read this instead of keeping your own copy of a position
        def(kb, "sceneGet") { a ->
            SceneStore.objectNow(GlSupport.liveKey(id, str(a, 0)), str(a, 1))?.let { o ->
                linkedMapOf<String, Any?>(
                    "id" to o.id, "model" to o.model, "pos" to o.pos.toList(), "rot" to o.rot.toList(),
                    "scale" to o.scale.toList(), "visible" to o.visible, "parent" to o.parent
                )
            }
        }
        // 12.1.0 beta 63: a scene saved by the Plugin Studio (scenes/<name>.json): the scene fields, ready for the `scene` of a gl element
        def(kb, "loadScene") { a ->
            val path = WorldFiles.cleanPath(str(a, 0)) ?: throw IllegalArgumentException("loadScene: \"${str(a, 0)}\" is not a valid file name")
            val text = pluginText(ctx, m, path) ?: throw IllegalArgumentException("loadScene: the mod has no file \"$path\"")
            val problems = ArrayList<String>()
            // beta 66: the file's `map` link and `entity` names are followed (see SceneFile.load)
            val scene = SceneFile.load(path, text, { p -> pluginText(ctx, m, p) }, problems)?.scene
            for (p in problems.take(8)) log(id, "⚠ " + p)
            scene ?: throw IllegalArgumentException("loadScene: " + (problems.firstOrNull() ?: "\"$path\" is not a scene file"))
        }
        // 12.1.0 beta 68: collision for terrain files. A file is read once for each run of the plugin (terrainHeight is called every frame).
        val terrains = HashMap<String, Terrain.Data>()
        fun terrain(fn: String, raw: String): Terrain.Data {
            val path = WorldFiles.cleanPath(raw) ?: throw IllegalArgumentException("$fn: \"$raw\" is not a valid file name")
            DugTerrain.get(id, path)?.let { return it.data }
            return terrains.getOrPut(path) {
                val text = pluginText(ctx, m, path) ?: throw IllegalArgumentException("$fn: the mod has no file \"$path\"")
                val problems = ArrayList<String>()
                Terrain.parse(path, text, problems) ?: throw IllegalArgumentException("$fn: " + (problems.firstOrNull() ?: "\"$path\" is not a terrain file"))
            }
        }
        // 12.3.0 beta 43: kb.nav.load and rebake read the scene, its models and the terrain as it is now (dug holes included)
        kb["nav"] = PluginNav.api(
            id, { p -> pluginText(ctx, m, p) },
            { p -> fileBase64(ctx, m, p)?.let { b -> runCatching { android.util.Base64.decode(b.substringAfter("base64,", b), android.util.Base64.DEFAULT) }.getOrNull() } },
            { p -> runCatching { terrain("nav", p) }.getOrNull() }
        )
        // where the terrain object stands: { pos = {x, y, z}, scale = {x, y, z} or one number }, as in the scene
        fun placeOf(v: Any?): Pair<FloatArray, FloatArray> {
            val o = fromJs(v) as? Map<*, *>
            fun list(x: Any?): Any? = fromJs(x)
            return SceneValues.vec3(list(o?.get("pos")), floatArrayOf(0f, 0f, 0f), false) to
                SceneValues.vec3(list(o?.get("scale")), floatArrayOf(1f, 1f, 1f), true)
        }
        // 12.3.0 beta 42: digging and filling while the game runs. The place is the same table terrainHeight takes.
        fun liveTerrain(fn: String, raw: String): Pair<String, DugTerrain.Live> {
            val path = WorldFiles.cleanPath(raw) ?: throw IllegalArgumentException("$fn: \"$raw\" is not a valid file name")
            return path to DugTerrain.open(id, path, terrain(fn, raw))
        }
        fun digAt(fn: String, a: Array<Any?>, way: Float): Boolean {
            fun n(i: Int, name: String) = (a.getOrNull(i) as? Number)?.toFloat()?.takeIf { it.isFinite() }
                ?: throw IllegalArgumentException("$fn(path, x, z, radius, depth): $name is a number")
            val x = n(1, "x"); val z = n(2, "z")
            val radius = n(3, "radius").coerceIn(0f, 100f)
            val depth = n(4, "depth").coerceIn(0f, 100f)
            val (path, live) = liveTerrain(fn, str(a, 0))
            val (pos, scale) = placeOf(a.getOrNull(5))
            if (scale[0] == 0f || scale[1] == 0f || scale[2] == 0f) return false
            val ref = SceneTerrain.Ref(path, pos, scale)
            val move = SceneTerrain.move(id, ref)
            if (move?.gone == true) return false
            val hit = move?.let { SceneTerrain.hit(it, live.data, ref, x, z) ?: return false }
            val gx = hit?.point?.get(0) ?: x
            val gz = hit?.point?.get(2) ?: z
            val y = hit?.y ?: Terrain.worldHeight(live.data, x, z, pos, scale) ?: pos[1]
            val done = DugTerrain.edit(
                id, path, live, (gx - pos[0]) / scale[0], (gz - pos[2]) / scale[2],
                radius / (move?.growX ?: 1f), way * depth / (move?.growY ?: 1f) / scale[1], scale[0], scale[2]
            )
            if (done) {
                PluginPhysics.terrainChanged(id, live, x, y, z, radius + depth + 2f)
                GlSupport.touchScenes(id)
            }
            return done
        }
        def(kb, "terrainDig") { a -> digAt("terrainDig", a, 1f) }
        def(kb, "terrainFill") { a -> digAt("terrainFill", a, -1f) }
        def(kb, "terrainReset") { a ->
            val path = WorldFiles.cleanPath(str(a, 0)) ?: throw IllegalArgumentException("terrainReset(path): not a valid file name")
            DugTerrain.wipe(id, path)?.let { PluginPhysics.terrainChanged(id, it, 0f, 0f, 0f, 10_000f) }
            GlSupport.touchScenes(id)
            true
        }
        kb["physics"] = PluginPhysics.api(id, { raw -> liveTerrain("physics.addTerrain", raw).second }, { v -> placeOf(v) })
        // terrain questions follow the terrain object the creator moved (see SceneTerrain)
        fun terrainRef(path: String, place: Any?): SceneTerrain.Ref {
            val (pos, scale) = placeOf(place)
            return SceneTerrain.Ref(WorldFiles.cleanPath(path) ?: path, pos, scale)
        }
        def(kb, "terrainMesh") { a ->
            val d = terrain("terrainMesh", str(a, 0))
            val r = terrainRef(str(a, 0), a.getOrNull(1))
            // "terrain" and "at" tell addMesh which object this mesh belongs to
            LinkedHashMap(Terrain.collisionMesh(d, r.pos, r.scale)).also { out ->
                out["terrain"] = r.path
                out["at"] = listOf(r.pos[0], r.pos[1], r.pos[2], r.scale[0], r.scale[1], r.scale[2])
            }
        }
        def(kb, "terrainHeight") { a ->
            val d = terrain("terrainHeight", str(a, 0))
            val x = (a.getOrNull(1) as? Number)?.toFloat() ?: throw IllegalArgumentException("terrainHeight(path, x, z): x is a number")
            val z = (a.getOrNull(2) as? Number)?.toFloat() ?: throw IllegalArgumentException("terrainHeight(path, x, z): z is a number")
            val r = terrainRef(str(a, 0), a.getOrNull(3))
            val move = SceneTerrain.move(id, r)
            if (move == null) Terrain.worldHeight(d, x, z, r.pos, r.scale)?.toDouble()
            else if (move.gone) null
            else SceneTerrain.hit(move, d, r, x, z)?.y?.toDouble()
        }
        // 12.2.0 beta 31: how the land leans at a point. terrainNormal gives { x, y, z } (a unit vector, y is up) for a tank's pitch and roll;
        // terrainSlope gives degrees (0 flat, 90 a wall). Both are nil outside the terrain, and read the same file and place as terrainHeight.
        def(kb, "terrainNormal") { a ->
            val d = terrain("terrainNormal", str(a, 0))
            val x = (a.getOrNull(1) as? Number)?.toFloat() ?: throw IllegalArgumentException("terrainNormal(path, x, z): x is a number")
            val z = (a.getOrNull(2) as? Number)?.toFloat() ?: throw IllegalArgumentException("terrainNormal(path, x, z): z is a number")
            val r = terrainRef(str(a, 0), a.getOrNull(3))
            SceneTerrain.normalAt(id, d, r, x, z)?.let { n -> linkedMapOf<String, Any?>("x" to n[0].toDouble(), "y" to n[1].toDouble(), "z" to n[2].toDouble()) }
        }
        def(kb, "terrainSlope") { a ->
            val d = terrain("terrainSlope", str(a, 0))
            val x = (a.getOrNull(1) as? Number)?.toFloat() ?: throw IllegalArgumentException("terrainSlope(path, x, z): x is a number")
            val z = (a.getOrNull(2) as? Number)?.toFloat() ?: throw IllegalArgumentException("terrainSlope(path, x, z): z is a number")
            val r = terrainRef(str(a, 0), a.getOrNull(3))
            SceneTerrain.normalAt(id, d, r, x, z)?.let { n -> Math.toDegrees(Math.acos(n[1].coerceIn(-1f, 1f).toDouble())) }
        }
        // 12.1.0 beta 53: the PocketLight engine number of this app (docs/POCKETLIGHT.md). A plugin that needs more asks for it in "engine".
        def(kb, "engine") { PocketLightContract.ENGINE }
        // 12.3.0 beta 57: kb.frameRate(30 or 60) asks for a 3D frame rate, another number takes the wish back; with no number it only reads
        def(kb, "frameRate") { a ->
            if (a.isNotEmpty()) {
                val want = num(a, 0, 0.0).toInt()
                if (want == 30 || want == 60) GlSupport.gameFps[id] = want else GlSupport.gameFps.remove(id)
            }
            GlSupport.gameFps[id] ?: 60
        }
        // 12.1.0 beta 69: the quality tier in force now: "low", "medium" or "high" (it can change while the game runs)
        def(kb, "quality") { GlTier.current.id }
        def(kb, "supports") { a ->
            when (str(a, 0)) {
                "shader", "postEffect" -> ModShaders.supported
                "gl", "batch", "groups", "panZoom", "glFeedback", "glInstancing", "glDebug", "glQuality", "glTextures", "glData", "glCull", "glBigMesh", "glTiles", "bigScript", "worldFiles", "sceneFiles", "sceneMapLink", "terrainFiles", "terrainCollision", "terrainNormal", "terrainDig", "navBake", "qualityTiers", "uiKit", "frameRate", "positionalAudio", "saveData", "animMachine", "particles3d", "imageSettings", "scene3d", "sceneMove", "sceneRig", "task", "taskLanes", "scene3dSkin", "sceneDrawDistance", "sceneLod", "vertexFog", "fogCards", "gouraud", "screenOrientation" -> true
                "labelBlur" -> android.os.Build.VERSION.SDK_INT >= 31
                "particles", "keyEffects", "pointer" -> true
                "sensors" -> ModSensors.available(ctx)
                "microphone" -> m.has("microphone") && ModAudio.hasPermission(ctx)
                "media" -> m.has("media")
                "mediaInfo" -> m.has("media") && MediaBridge.hasAccess(ctx)
                "dynamicShadow" -> true
                "bench" -> true
                "packedLists" -> m.plugin.scriptEngine == PluginScriptEngine.QUICKJS && BetaPrefs.qjsPacked
                "luaMath", "luaSlice", "pathfinding", "world2d", "world2dSprites", "world2dDepth", "world2dTerrain", "world2dPhysics", "world2dBig" -> m.plugin.scriptEngine == PluginScriptEngine.LUA   // luaSlice (12.1.0 beta 20): kb.clock, kb.slice, kb.pause, kb.over, kb.budgetLeft
                "luaNativeJson" -> m.plugin.scriptEngine == PluginScriptEngine.LUA && BetaPrefs.luaNativeJson
                "luaNoise" -> m.plugin.scriptEngine == PluginScriptEngine.LUA && BetaPrefs.nativeNoise
                "noiseGrid" -> BetaPrefs.nativeNoise
                "physics" -> PluginPhysics.available
                "nav" -> PluginNav.available
                "bake" -> PluginBake.available
                "fnl" -> PluginFnl.available
                else -> false
            }
        }

        // --- частицы: считаются клавиатурой, а не скриптом
        val particles = linkedMapOf<String, Any?>()
        fun sysKey(name: String) = "$id/$name"
        def(particles, "set") { a ->
            val name = str(a, 0, "default")
            require(ModFx.system(sysKey(name)) != null || ModFx.systemsOf("$id/") < 8) { "particles: at most 8 systems per mod" }
            ModFx.setSystem(sysKey(name), ParticleConfig.parse(opts(a, 1)))
            syncDevices()
            Unit
        }
        def(particles, "emit") { a ->
            val sys = ModFx.system(sysKey(str(a, 0, "default"))) ?: throw IllegalArgumentException("particles.emit: call particles.set first")
            val o = opts(a, 1)
            fun f(k: String, def: Float) = (o[k] as? Number)?.toFloat() ?: def
            sys.emit(f("count", 10f).toInt(), f("x", 0f), f("y", 0f), f("w", 0f), f("h", 0f), f("speed", 0f), f("angle", 0f), f("spread", 360f))
            Unit
        }
        def(particles, "clear") { a -> ModFx.system(sysKey(str(a, 0, "default")))?.clear(); Unit }
        def(particles, "remove") { a -> ModFx.removeSystem(sysKey(str(a, 0, "default"))); syncDevices(); Unit }
        def(particles, "count") { a -> ModFx.system(sysKey(str(a, 0, "default")))?.count ?: 0 }
        kb["particles"] = particles

        // --- микрофон: только громкость и полосы частот, не сам звук
        val audio = linkedMapOf<String, Any?>()
        def(audio, "start") { _ ->
            need(m, "microphone")
            if (!ModAudio.hasPermission(ctx)) return@def false
            m.audio = true
            syncDevices()
            true
        }
        def(audio, "stop") { _ -> m.audio = false; syncDevices(); Unit }
        def(audio, "level") { _ -> if (m.audio && m.has("microphone") && !privateMode) ModAudio.level else 0f }
        kb["audio"] = audio

        // --- "media" permission: what is playing and the player controls (title, artist and cover need Notification access)
        val media = linkedMapOf<String, Any?>()
        def(media, "state") { _ -> need(m, "media"); if (privateMode) MediaBridge.EMPTY else MediaBridge.state(ctx) }
        def(media, "art") { _ -> need(m, "media"); if (privateMode) "" else MediaBridge.art(ctx) }
        for (cmd in listOf("play", "pause", "toggle", "next", "previous")) {
            def(media, cmd) { _ -> need(m, "media"); !privateMode && MediaBridge.control(ctx, cmd) }
        }
        def(media, "seek") { a -> need(m, "media"); !privateMode && MediaBridge.control(ctx, "seek", num(a, 0, 0.0).toLong()) }
        kb["media"] = media

        def(kb, "tilt") { _ ->
            need(m, "sensors")
            if (privateMode) mapOf("x" to 0f, "y" to 0f, "z" to 0f)
            else mapOf("x" to ModSensors.tiltX, "y" to ModSensors.tiltY, "z" to ModSensors.tiltZ)
        }
        def(kb, "appInfo") { _ ->
            need(m, "app_info")
            val pkg = lastApp
            if (privateMode || pkg.isEmpty()) emptyMap<String, Any?>() else appInfoOf(ctx, pkg)
        }

        def(kb, "keyboardSize") { _ ->
            val view = studio2dView
            if (view != null && m === studioOpened) return@def mapOf("width" to view[0], "height" to view[1])
            // beta 25: while the game screen has not laid out yet, the size it will have; later its own canvas (see GameActivity), never the hidden keyboard window
            val ex = if ((screenInActivity || GameProc.isGame) && !GameHost.layerReady) GameHost.expected else null
            if (ex != null) mapOf("width" to ex[0], "height" to ex[1])
            else {
                val sz = KeyboardGeometry.size()
                mapOf("width" to (sz?.width ?: 0f), "height" to (sz?.height ?: 0f))
            }
        }
        def(kb, "keys") { _ ->
            KeyboardGeometry.visible().mapNotNull { (h, r) ->
                val name = KeyboardGeometry.nameOf(h)
                if (name.isEmpty()) null
                else mapOf(
                    "label" to name, "type" to h.key.type.name.lowercase(), "x" to r.left, "y" to r.top,
                    "w" to r.width, "h" to r.height, "cx" to r.center.x, "cy" to r.center.y
                )
            }
        }
        def(kb, "keyRect") { a ->
            val h = KeyboardGeometry.find(str(a, 0)) ?: return@def null
            val r = KeyboardGeometry.rectOf(h) ?: return@def null
            mapOf("x" to r.left, "y" to r.top, "w" to r.width, "h" to r.height, "cx" to r.center.x, "cy" to r.center.y)
        }
        def(kb, "pressKey") { a ->
            val h = KeyboardGeometry.find(str(a, 0)) ?: return@def false
            h.pulse()
            if (opts(a, 1)["type"] != false) {
                val k = h.key
                val text = when (k.type) {
                    KeyType.CHARACTER -> k.text(b()?.scriptShift().let { it != null && it != "off" })
                    KeyType.SPACE -> " "
                    else -> ""
                }
                KeyboardGeometry.actions?.commitKey(k, text)
            }
            true
        }
        def(kb, "colors") { _ ->
            val p = KeyboardGeometry.palette ?: return@def emptyMap<String, Any?>()
            fun hex(c: androidx.compose.ui.graphics.Color) = String.format("#%08X", c.toArgb())
            mapOf(
                "background" to hex(p.background), "key" to hex(p.letter), "keyText" to hex(p.onLetter),
                "func" to hex(p.func), "funcText" to hex(p.onFunc), "accent" to hex(p.accent), "accentText" to hex(p.onAccent)
            )
        }
        def(kb, "setLayout") { a ->
            val lid = str(a, 0)
            require(lid in PluginParser.LAYOUT_IDS || Regex("^[a-z]{2,3}([-_][a-z0-9]{2,8})?$").matches(lid)) { "setLayout: a language code, symbols or symbols2" }
            val rows = fromJs(a.getOrNull(1)) as? List<*>
            if (rows == null) m.layouts.remove(lid)
            else m.layouts[lid] = rows.take(8).mapNotNull { r ->
                (r as? List<*>)?.let { keys ->
                    KeyboardLayouts.parseRow(JSONArray(keys.map { x -> if (x is Map<*, *>) JSONObject(x) else x }), lid !in PluginParser.LAYOUT_IDS, id)
                }
            }.filter { it.keys.isNotEmpty() }
            publish()
            Unit
        }
        def(kb, "setSkin") { a ->
            val v = fromJs(a.getOrNull(0)) as? Map<*, *>
            m.skin = v?.let { SkinParser.parse(JSONObject(it)) }
            publish()
            Unit
        }

        // --- буфер обмена
        def(kb, "clipboard") { _ -> need(m, "clipboard"); b()?.scriptClipboard() ?: emptyList<String>() }
        // запись в буфер обмена — тоже только с разрешением: иначе мод мог бы незаметно подменить скопированное
        def(kb, "copy") { a -> need(m, "clipboard"); b()?.scriptCopy(str(a, 0).take(100_000)); Unit }

        // --- иконки
        def(kb, "setIcon") { a -> IconStore.setPluginIcon(id, str(a, 0), str(a, 1)); Unit }
        def(kb, "resetIcon") { a -> IconStore.setPluginIcon(id, str(a, 0), ""); Unit }

        // 12.3.0 beta 64, tasks: kb.task(file, input, function(result, err), ms) runs a Lua file on a background thread (see PluginTasks)
        def(kb, "task") { a ->
            val name = str(a, 0)
            val done = a.getOrNull(2).scriptFunction()
                ?: throw IllegalArgumentException("kb.task(file, input, function(result, err) ... end)")
            // a file of the plugin, or for a one-file plugin the task's code itself
            val source: String = (if (m.plugin.files.containsKey(name)) pluginText(ctx, m, name) else name.takeIf { "onTask" in it })
                ?: throw IllegalArgumentException("kb.task: the plugin has no file \"$name\"")
            val input = fromJs(a.getOrNull(1))
            val budget = num(a, 3, PluginTasks.DEFAULT_MS.toDouble()).toLong().coerceIn(100L, PluginTasks.MAX_MS)
            // 12.3.0 beta 65: the lane, as the 4th or 5th value
            val lane = when ((a.getOrNull(4) as? CharSequence ?: a.getOrNull(3) as? CharSequence)?.toString()) {
                "high" -> TaskLanes.HIGH
                "low" -> TaskLanes.LOW
                else -> TaskLanes.NORMAL
            }
            val tasks = m.tasks ?: PluginTasks(ctx.assets).also { m.tasks = it }
            require(!tasks.full) { "kb.task: ${PluginTasks.MAX_PENDING} tasks are waiting already" }
            val fromUser = trigger != null || userTimer
            tasks.start(name, source, input, budget, lane) { taskId, result, error ->
                main.post { deliverTask(m, tasks, taskId, done, result, error, fromUser) }
            }
        }
        def(kb, "taskCancel") { a -> m.tasks?.cancel(num(a, 0, -1.0).toInt()) == true }
        def(kb, "taskNewWorld") { _ -> m.tasks?.newWorld() ?: 0 }

        // --- файлы из архива плагина
        def(kb, "asset") { a ->
            val path = str(a, 0)
            val data = fileBase64(ctx, m, path) ?: return@def null
            if (path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".webp") || path.endsWith(".gif")) {
                "data:image/${path.substringAfterLast('.')};base64,$data"
            } else String(android.util.Base64.decode(data, android.util.Base64.DEFAULT))
        }

        // --- хранилище плагина (переживает перезапуск)
        val prefs = ProcPrefs.of(ctx, "plugin_storage_$id")
        val storage = linkedMapOf<String, Any?>()
        def(storage, "get") { a -> prefs.getString(str(a, 0), null) }
        def(storage, "set") { a ->
            val raw = str(a, 1, "undefined")
            require(raw.length < 256 * 1024) { "storage: value is larger than 256 KB" }
            prefs.edit().putString(str(a, 0), raw).apply()
            Unit
        }
        def(storage, "remove") { a -> prefs.edit().remove(str(a, 0)).apply(); Unit }
        def(storage, "keys") { _ -> prefs.keyNames().toList() }
        def(storage, "clear") { _ -> prefs.edit().clear().apply(); Unit }
        kb["storage"] = storage

        // --- сохранения: именованные слоты и рекорды. Лежат в одном файле, который входит в системную резервную копию;
        // удобный интерфейс (save/load/list/highScore/exportText…) надстраивает assets/kb/prelude-extra.js
        val savePrefs = ProcPrefs.of(ctx, "plugin_saves")
        val savePrefix = "$id/"
        val saves = linkedMapOf<String, Any?>()
        def(saves, "rawGet") { a -> savePrefs.getString(savePrefix + str(a, 0), null) }
        def(saves, "rawSet") { a ->
            val key = savePrefix + str(a, 0)
            val raw = str(a, 1, "null")
            require(raw.length < 256 * 1024) { "saves: value is larger than 256 KB" }
            require(savePrefs.contains(key) || savePrefs.keyNames().count { it.startsWith(savePrefix) } < 100) { "saves: at most 100 slots and boards per plugin" }
            savePrefs.edit().putString(key, raw).apply()
            Unit
        }
        // 12.1.0 beta 76: the wall clock in milliseconds, for the Lua kb.saves (Lua has no os library)
        def(saves, "now") { _ -> System.currentTimeMillis().toDouble() }
        def(saves, "rawRemove") { a -> savePrefs.edit().remove(savePrefix + str(a, 0)).apply(); Unit }
        def(saves, "rawKeys") { _ -> savePrefs.keyNames().filter { it.startsWith(savePrefix) }.map { it.removePrefix(savePrefix) } }
        kb["saves"] = saves

        // --- настройки клавиатуры
        val settings = linkedMapOf<String, Any?>()
        def(settings, "get") { a -> KeyboardPrefs.prefs(ctx).all[str(a, 0)] }
        def(settings, "set") { a ->
            val v = fromJs(a.getOrNull(1)) ?: return@def false
            if (GameProc.isGame) {
                GameProc.setSetting(ctx, str(a, 0), v)
                true
            } else KeyboardPrefs.applyPluginSettings(ctx, mapOf(str(a, 0) to v)) > 0
        }
        kb["settings"] = settings

        // --- сеть
        def(kb, "http") { a ->
            need(m, "network")
            val o = opts(a, 0)
            val cb = a.getOrNull(1).scriptFunction()
            val url = o["url"]?.toString() ?: throw IllegalArgumentException("http: url is required")
            require(url.startsWith("https://")) { "http: only https addresses are allowed" }
            require(!isPrivateHost(url)) { "http: local network and phone addresses are blocked" }
            val now = SystemClock.uptimeMillis()
            while (m.httpTimes.isNotEmpty() && now - m.httpTimes.first() > 60_000L) m.httpTimes.removeFirst()
            require(m.httpTimes.size < 60) { "http: at most 60 requests per minute" }
            m.httpTimes.addLast(now)
            // 12.1.0 beta 6: the internet ledger keeps the address and the amounts, never the content
            val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
            PluginWatch.noteHost(ctx, m.plugin, host)
            val sentChars = (o["body"]?.toString()?.length ?: 0).toLong()
            io.launch {
                val r = runCatching { httpCall(url, o) }
                r.getOrNull()?.let { (_, body) -> PluginWatch.traffic(id, host, sentChars, body.length.toLong()) }
                    ?: PluginWatch.traffic(id, host, sentChars, 0L)
                withContext(Dispatchers.Main) {
                    if (cb == null || mods[id] !== m) return@withContext
                    exec(m, CALL_BUDGET_MS) {
                        r.fold(
                            onSuccess = { (code, body) ->
                                val b64 = o["responseType"] == "base64"
                                val res = linkedMapOf<String, Any?>(
                                    "status" to code, (if (b64) "base64" else "text") to body, "ok" to (code in 200..299)
                                )
                                if (!b64) res["json"] = ScriptJson(body)
                                m.runtime.call(cb, arrayOf(null, res))
                            },
                            onFailure = { e -> m.runtime.call(cb, arrayOf(e.message ?: "network error", null)) }
                        )
                    }
                }
            }
            Unit
        }
        def(kb, "translate") { a ->
            need(m, "network")
            PluginWatch.noteHost(ctx, m.plugin, "translation service")
            val text = str(a, 0)
            val to = str(a, 1, "en")
            val cb = a.getOrNull(2).scriptFunction()
            io.launch {
                val r = Translator.translate(text, "auto", to)
                withContext(Dispatchers.Main) {
                    if (cb == null || mods[id] !== m) return@withContext
                    exec(m, CALL_BUDGET_MS) { m.runtime.call(cb, arrayOf(r.exceptionOrNull()?.message, r.getOrNull())) }
                }
            }
            Unit
        }

        // --- журнал
        // kb.log / warn / error / debug и console.* пишут только в журнал этого мода: отдельное разрешение не нужно
        fun logFor(level: Int): (Array<Any?>) -> Any? = { a ->
            logAt(id, level, a.joinToString(" ") { v -> logText(v) })
            Unit
        }
        def(kb, "log", logFor(1))
        def(kb, "warn", logFor(2))
        def(kb, "error", logFor(3))
        def(kb, "debug", logFor(0))
        def(kb, "logClear") { _ -> clearLog(id); Unit }
        val console = linkedMapOf<String, Any?>()
        def(console, "log", logFor(1))
        def(console, "info", logFor(1))
        def(console, "debug", logFor(0))
        def(console, "warn", logFor(2))
        def(console, "error", logFor(3))
        globals["console"] = console

        // --- таймеры
        fun timer(a: Array<Any?>, repeat: Boolean): Int {
            val fn = a.getOrNull(0).scriptFunction() ?: throw IllegalArgumentException("a function is required")
            require(m.timers.size < MAX_TIMERS) { "too many timers" }
            require(mods.values.sumOf { it.timers.size } < MAX_TIMERS * 2) { "too many timers across all mods" }
            val delay = num(a, 1, 0.0).toLong().coerceIn(if (repeat) 50L else 0L, 24 * 3600_000L)
            val tid = m.nextTimer++
            // 12.3.0 beta 57: a timer the person's own action started (button, command, panel), or started by such a timer
            val fromUser = trigger != null || userTimer
            val r = object : Runnable {
                override fun run() {
                    if (mods[id] !== m) return
                    // beta 59: a game the Studio opened runs its timers while the Scene tab is shown, keyboard up or not
                    val allowed = if (id == studioPlugin) studioRuns(m) else visible
                    if (!allowed) {
                        // клавиатура скрыта: не выполняем мод и не перезапускаем таймер — продолжит при показе
                        if (m.timers.containsKey(tid)) m.parked += this
                        return
                    }
                    // 12.3.0 beta 57: the keyboard's copy of a full-screen game does not run the game's own timers
                    if (!fromUser && !GameProc.isGame && id != studioPlugin && BetaPrefs.holdGameTimers && BetaPrefs.isGamePlugin(id)) {
                        if (m.timers.containsKey(tid)) m.parked += this
                        return
                    }
                    if (!repeat) m.timers.remove(tid)
                    val before = userTimer
                    userTimer = fromUser
                    try {
                        exec(m, CALL_BUDGET_MS, "timer") { m.runtime.call(fn, emptyArray()) }
                    } finally {
                        userTimer = before
                    }
                    if (repeat && m.timers.containsKey(tid)) main.postDelayed(this, delay)
                }
            }
            m.timers[tid] = r
            main.postDelayed(r, delay)
            return tid
        }
        val clear: (Array<Any?>) -> Any? = { a -> m.timers.remove(num(a, 0, -1.0).toInt())?.let(main::removeCallbacks); Unit }
        def(globals, "setTimeout") { a -> timer(a, false) }
        def(globals, "setInterval") { a -> timer(a, true) }
        def(globals, "clearTimeout", clear)
        def(globals, "clearInterval", clear)

        // ================================================================ API 3: всё остальное

        // --- свой набор: «подчёркнутое» слово, курсор, весь текст, настоящие клавиши
        def(kb, "setComposing") { a -> b()?.scriptSetComposing(str(a, 0).take(5_000)); Unit }
        def(kb, "finishComposing") { _ -> b()?.scriptFinishComposing(); Unit }
        def(kb, "cursor") { _ ->
            need(m, "read_text")
            val c = b()?.scriptCursor().orEmpty()
            if (c.size < 2 || privateMode) null else mapOf("start" to c[0], "end" to c[1])
        }
        def(kb, "allText") { _ -> need(m, "read_text"); if (privateMode) "" else b()?.scriptAllText().orEmpty() }
        def(kb, "replaceSelection") { a -> b()?.scriptReplaceSelection(str(a, 0).take(1_000_000)); Unit }
        def(kb, "replaceAll") { a -> b()?.scriptReplaceAll(str(a, 0).take(1_000_000)); Unit }
        def(kb, "sendKey") { a ->
            val o = opts(a, 1)
            var meta = 0
            if (o["ctrl"] == true) meta = meta or android.view.KeyEvent.META_CTRL_ON or android.view.KeyEvent.META_CTRL_LEFT_ON
            if (o["alt"] == true) meta = meta or android.view.KeyEvent.META_ALT_ON or android.view.KeyEvent.META_ALT_LEFT_ON
            if (o["shift"] == true) meta = meta or android.view.KeyEvent.META_SHIFT_ON or android.view.KeyEvent.META_SHIFT_LEFT_ON
            if (o["meta"] == true) meta = meta or android.view.KeyEvent.META_META_ON or android.view.KeyEvent.META_META_LEFT_ON
            b()?.scriptSendKey(keyCodeOf(fromJs(a.getOrNull(0))), meta)
            Unit
        }
        def(kb, "editorAction") { a -> b()?.scriptEditorAction(str(a, 0, "done")); Unit }
        def(kb, "commitImage") { a ->
            val src = str(a, 0)
            val data = if (src.startsWith("data:")) src else fileBase64(ctx, m, src)?.let { "data:image/${src.substringAfterLast('.')};base64,$it" }
                ?: throw IllegalArgumentException("commitImage: expects data:image/… or a file from the mod archive")
            val mime = data.substringAfter("data:").substringBefore(';').ifEmpty { "image/png" }
            val bytes = android.util.Base64.decode(data.substringAfter(','), android.util.Base64.DEFAULT)
            require(bytes.size < 16 * 1024 * 1024) { "commitImage: image is larger than 16 MB" }
            b()?.scriptCommitImage(bytes, if (mime == "image/jpg") "image/jpeg" else mime) ?: false
        }
        // подсказки со своим обработчиком: так моды делают свои способы ввода, меню и автодополнение
        def(kb, "setSuggestions") { a ->
            val words = (fromJs(a.getOrNull(0)) as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
            val fn = a.getOrNull(1).scriptFunction()
            val pick: ((String, Int) -> Unit)? = fn?.let { f ->
                { w: String, i: Int ->
                    if (mods[id] === m) exec(m, CALL_BUDGET_MS) { m.runtime.call(f, arrayOf<Any?>(w, i.toDouble())) }
                }
            }
            b()?.scriptSuggestions(words, pick)
            Unit
        }

        // --- поле ввода мода: клавиатура печатает в него вместо приложения
        def(kb, "prompt") { a ->
            val o = opts(a, 0)
            val fn = a.getOrNull(1).scriptFunction() ?: (o["onSubmit"].scriptFunction())
            openPrompt(
                Prompt(m, fn, o["onChange"].scriptFunction(), null, null),
                o["title"]?.toString().orEmpty(), o["hint"]?.toString().orEmpty(), o["value"]?.toString().orEmpty()
            )
            Unit
        }
        def(kb, "closePrompt") { _ ->
            if (prompt?.m === m) {
                promptClosed()
                bridge?.scriptPrompt(false)
            }
            Unit
        }

        // --- касания клавиатуры: игры и рисование поверх клавиш (пока включено, клавиши не нажимаются)
        def(kb, "captureTouches") { a ->
            m.touches = a.getOrNull(0).let { it == null || it === ScriptUndefined || jsBoolean(it) }
            // kb.captureTouches(true, { zone: {x, y, w, h}, exit: "topEnd" | "topStart" | "bottomEnd" | "bottomStart" })
            val o = opts(a, 1)
            m.touchZone = (o["zone"] as? Map<*, *>)?.let { z ->
                fun n(k: String) = (z[k] as? Number)?.toFloat() ?: 0f
                if (n("w") > 0f && n("h") > 0f) floatArrayOf(n("x"), n("y"), n("w"), n("h")) else null
            }
            m.touchExit = (o["exit"]?.toString() ?: "topEnd").takeIf { it in setOf("topEnd", "topStart", "bottomEnd", "bottomStart") } ?: "topEnd"
            publishTouches()
            Unit
        }

        // --- свой экран мода: на весь экран или плавающая панель (что из двух — поле display в манифесте, одно из двух)
        // kb.screenOpen({ keys: true|false, panel: "id", width: 320, height: 360, exit: "topEnd" }); kb.screenClose()
        def(kb, "screenOpen") { a ->
            need(m, "screen")
            val display = m.plugin.display
                ?: throw IllegalStateException("screenOpen needs \"display\": \"fullscreen\", \"landscape\", \"landscape-right\" or \"floating\" in the manifest")
            // landscape is a full screen drawn on a turned canvas: every other part of the host sees plain "fullscreen"
            val mode = if (display == "landscape" || display == "landscape-right") "fullscreen" else display
            val turn = when (display) {
                "landscape" -> 90
                "landscape-right" -> -90
                else -> 0
            }
            val o = opts(a, 0)
            val panel = o["panel"]?.toString()?.let { m.panels[it]?.first }
            if (mode == "floating" && panel == null) {
                throw IllegalArgumentException("screenOpen: a floating panel needs panel (an id from kb.addPanel)")
            }
            val keys = o["keys"] != false
            val w = (o["width"] as? Number)?.toFloat()
            val h = (o["height"] as? Number)?.toFloat()
            val pill = if (mode == "floating" && o["shape"]?.toString() == "pill") {
                val anims = setOf("spring", "slide", "grow", "fade", "none")
                val seconds = (o["timeout"] as? Number)?.toDouble()?.takeIf { it > 0 } ?: 0.0
                PillOptions(
                    o["animIn"]?.toString()?.takeIf { it in anims } ?: "spring",
                    o["animOut"]?.toString()?.takeIf { it in anims } ?: "fade",
                    (seconds.coerceAtMost(600.0) * 1000).toLong(),
                    o["overApps"] == true
                )
            } else null
            val size = if (pill != null) floatArrayOf((w ?: 320f).coerceIn(160f, 600f), (h ?: 64f).coerceIn(48f, 200f))
                else if (w != null && h != null) floatArrayOf(w.coerceIn(160f, 600f), h.coerceIn(120f, 700f)) else null
            val exit = (o["exit"]?.toString() ?: "topEnd").takeIf { it in setOf("topEnd", "topStart", "bottomEnd", "bottomStart") } ?: "topEnd"
            if (resumingId == m.plugin.id) return@def true
            val from = trigger
            main.post {
                if (studioPlugin == m.plugin.id) { if (mods[m.plugin.id] === m) studioScreen(m) }
                else openScreen(m, mode, keys, panel, size, exit, turn, m.plugin.orientation, pill, from)
            }
            true
        }
        def(kb, "overlayAllowed") { _ -> need(m, "overlay"); appContext?.let { android.provider.Settings.canDrawOverlays(it) } == true }
        def(kb, "requestOverlay") { _ ->
            need(m, "overlay")
            main.post { askOverlay() }
            true
        }
        def(kb, "screenResize") { a ->
            need(m, "screen")
            val w = num(a, 0, 0.0).toFloat()
            val h = num(a, 1, 0.0).toFloat()
            main.post { resizeScreen(m, w, h) }
            true
        }
        def(kb, "screenClose") { _ ->
            main.post { if (studioOpened === m) studioClose() else if (screenOwner === m) leaveScreen("closed") }
            Unit
        }

        // --- устройство и моды
        def(kb, "device") { _ -> device() }
        // свои настройки мода из блока "config": kb.config("id") или kb.config() — все сразу
        def(kb, "config") { a ->
            val key = str(a, 0)
            if (key.isEmpty()) ModConfig.all(ctx, m.plugin)
            else m.plugin.config.firstOrNull { it.id == key }?.let { ModConfig.get(ctx, m.plugin, it) }
        }
        def(kb, "setConfig") { a ->
            val key = str(a, 0)
            require(m.plugin.config.any { it.id == key }) { "setConfig: no option \"$key\" in the config block" }
            ModConfig.set(ctx, m.plugin, key, fromJs(a.getOrNull(1)))
            Unit
        }
        // несколько настроек разом (свой пресет): карточка мода сразу покажет новые значения
        def(kb, "setConfigs") { a ->
            val v = fromJs(a.getOrNull(0)) as? Map<*, *> ?: throw IllegalArgumentException("setConfigs: an object is required")
            ModConfig.setAll(ctx, m.plugin, v.entries.associate { it.key.toString() to it.value })
        }
        def(kb, "mods") { _ -> mods.values.map { mapOf("id" to it.plugin.id, "name" to it.plugin.name, "version" to it.plugin.version) } }
        def(kb, "broadcast") { a -> broadcast(m, str(a, 0), fromJs(a.getOrNull(1))); Unit }

        // --- звук, вибрация, голос
        def(kb, "tone") { a ->
            if (studioMuted(m)) return@def Unit
            val o = opts(a, 2)
            tone(num(a, 0, 440.0).coerceIn(20.0, 20_000.0), num(a, 1, 120.0).toInt().coerceIn(5, 5000),
                (o["volume"] as? Double)?.toFloat()?.coerceIn(0f, 1f) ?: 0.5f, o["wave"]?.toString() ?: "sine")
            Unit
        }
        // { volume 0..1, loop, gapless (бесшовный цикл без щелчка на стыке), pan −1..1, pitch и rate 0.25..4,
        //   distance / maxDistance (тише с расстоянием), reverb 0..1 и reverbSize 0..1,
        //   12.1.0 beta 75: pos { x, y, z } (a place in the world, with kb.audioListener), doppler 0..4, refDistance, rolloff }
        def(kb, "playAudio") { a -> if (studioMuted(m)) -1 else playAudio(ctx, m, str(a, 0), opts(a, 1)) }
        // kb.setAudio(id, { pan, volume, pitch, rate, distance, maxDistance, reverb }): меняет играющий звук на лету
        def(kb, "setAudio") { a ->
            val pid = num(a, 0, -1.0).toInt()
            val v = m.players[pid] ?: return@def false
            applyVoiceOptions(v, opts(a, 1))
            placeVoice(m, pid, v, false)
            v.update()
            true
        }
        // 12.1.0 beta 76: pathfinding. Lua uses it as kb.path (see assets/lua/prelude.lua). A* on a grid or on waypoints, no navmesh.
        // Handles are plain numbers; every search stops at maxNodes (default 20000) so one call cannot freeze a frame.
        def(kb, "pathGrid") { a ->
            val o = opts(a, 0)
            fun n(k: String, d: Double) = (o[k] as? Number)?.toDouble()?.takeIf { it.isFinite() } ?: d
            val w = n("width", 0.0).toInt()
            val h = n("height", 0.0).toInt()
            require(w in 1..PluginWorld2d.MAX_SIDE && h in 1..PluginWorld2d.MAX_SIDE) { "path: width and height must be 1 to ${PluginWorld2d.MAX_SIDE} cells" }
            val cell = n("cell", 1.0).toFloat()
            require(cell > 0f) { "path: cell must be above 0" }
            require(m.pathGrids.size < 8) { "path: at most 8 grids at once, free one with grid:free()" }
            PluginWorld2d.room(w.toLong() * h * 24, "a ${w}x$h path grid")
            val diagonal = o["diagonal"] != false
            val id = m.nextPath++
            m.pathGrids[id] = PathGrid(w, h, cell, n("x", 0.0).toFloat(), n("z", 0.0).toFloat(), diagonal)
            log(m.plugin.id, "path: grid $id, ${w}x$h cells of ${fmt(cell)}, ${if (diagonal) "8" else "4"} directions")
            id.toDouble()
        }
        def(kb, "pathBlock") { a ->
            val g = m.pathGrids[num(a, 0, -1.0).toInt()] ?: throw IllegalArgumentException("path: unknown grid")
            g.setBlocked(g.cellX(num(a, 1, 0.0).toFloat()), g.cellZ(num(a, 2, 0.0).toFloat()), a.getOrNull(3) != false)
            Unit
        }
        def(kb, "pathBlockRect") { a ->
            val g = m.pathGrids[num(a, 0, -1.0).toInt()] ?: throw IllegalArgumentException("path: unknown grid")
            g.setRect(num(a, 1, 0.0).toFloat(), num(a, 2, 0.0).toFloat(), num(a, 3, 0.0).toFloat(), num(a, 4, 0.0).toFloat(), a.getOrNull(5) != false).toDouble()
        }
        def(kb, "pathCost") { a ->
            val g = m.pathGrids[num(a, 0, -1.0).toInt()] ?: throw IllegalArgumentException("path: unknown grid")
            g.setCost(g.cellX(num(a, 1, 0.0).toFloat()), g.cellZ(num(a, 2, 0.0).toFloat()), num(a, 3, 1.0).toFloat())
            Unit
        }
        def(kb, "pathBlocked") { a ->
            val g = m.pathGrids[num(a, 0, -1.0).toInt()] ?: throw IllegalArgumentException("path: unknown grid")
            g.isBlocked(g.cellX(num(a, 1, 0.0).toFloat()), g.cellZ(num(a, 2, 0.0).toFloat()))
        }
        def(kb, "pathFind") { a ->
            val pid = num(a, 0, -1.0).toInt()
            val g = m.pathGrids[pid] ?: throw IllegalArgumentException("path: unknown grid")
            val o = opts(a, 5)
            val t0 = System.nanoTime()
            val r = g.find(
                num(a, 1, 0.0).toFloat(), num(a, 2, 0.0).toFloat(), num(a, 3, 0.0).toFloat(), num(a, 4, 0.0).toFloat(),
                o["smooth"] != false, ((o["radius"] as? Number)?.toInt() ?: 2).coerceIn(0, 20), ((o["maxNodes"] as? Number)?.toInt() ?: 20_000).coerceIn(10, 400_000)
            )
            val ms = (System.nanoTime() - t0) / 1_000_000.0
            logPath(m, "grid $pid", r.error, r.points.size / 2, r.expanded, ms)
            if (r.error != null) linkedMapOf<String, Any?>("error" to r.error, "expanded" to r.expanded.toDouble())
            else linkedMapOf<String, Any?>("points" to r.points, "length" to r.length.toDouble(), "expanded" to r.expanded.toDouble(), "ms" to ms)
        }
        def(kb, "pathGraph") { _ ->
            require(m.pathGraphs.size < 8) { "path: at most 8 graphs at once, free one with graph:free()" }
            val id = m.nextPath++
            m.pathGraphs[id] = PathGraph()
            log(m.plugin.id, "path: graph $id")
            id.toDouble()
        }
        def(kb, "pathNode") { a ->
            val g = m.pathGraphs[num(a, 0, -1.0).toInt()] ?: throw IllegalArgumentException("path: unknown graph")
            require(g.nodeCount < 10_000) { "path: at most 10000 nodes in a graph" }
            g.addNode(num(a, 1, 0.0).toFloat(), num(a, 2, 0.0).toFloat(), num(a, 3, 0.0).toFloat()).toDouble()
        }
        def(kb, "pathLink") { a ->
            val g = m.pathGraphs[num(a, 0, -1.0).toInt()] ?: throw IllegalArgumentException("path: unknown graph")
            val x = num(a, 1, 0.0).toInt()
            val y = num(a, 2, 0.0).toInt()
            require(g.has(x) && g.has(y) && x != y) { "path: link needs two different nodes of this graph" }
            if (a.getOrNull(3) == false) g.unlink(x, y) else g.link(x, y, num(a, 3, 1.0).toFloat())
            Unit
        }
        def(kb, "pathNearest") { a ->
            val g = m.pathGraphs[num(a, 0, -1.0).toInt()] ?: throw IllegalArgumentException("path: unknown graph")
            g.nearest(num(a, 1, 0.0).toFloat(), num(a, 2, 0.0).toFloat(), num(a, 3, 0.0).toFloat()).toDouble()
        }
        def(kb, "pathNodePos") { a ->
            val g = m.pathGraphs[num(a, 0, -1.0).toInt()] ?: throw IllegalArgumentException("path: unknown graph")
            val n = num(a, 1, 0.0).toInt()
            if (g.has(n)) doubleArrayOf(g.x(n).toDouble(), g.y(n).toDouble(), g.z(n).toDouble()) else null
        }
        def(kb, "pathFindGraph") { a ->
            val pid = num(a, 0, -1.0).toInt()
            val g = m.pathGraphs[pid] ?: throw IllegalArgumentException("path: unknown graph")
            val o = opts(a, 3)
            val t0 = System.nanoTime()
            val r = g.find(num(a, 1, 0.0).toInt(), num(a, 2, 0.0).toInt(), ((o["maxNodes"] as? Number)?.toInt() ?: 20_000).coerceIn(10, 400_000))
            val ms = (System.nanoTime() - t0) / 1_000_000.0
            logPath(m, "graph $pid", r.error, r.nodes.size, r.expanded, ms)
            if (r.error != null) linkedMapOf<String, Any?>("error" to r.error, "expanded" to r.expanded.toDouble())
            else linkedMapOf<String, Any?>("nodes" to DoubleArray(r.nodes.size) { r.nodes[it].toDouble() }, "length" to r.length.toDouble(), "expanded" to r.expanded.toDouble(), "ms" to ms)
        }
        def(kb, "pathFree") { a ->
            val id = num(a, 0, -1.0).toInt()
            m.pathGrids.remove(id)
            m.pathGraphs.remove(id)
            Unit
        }
        // 12.1.0 beta 75: kb.audioListener({ x, y, z, yaw }) says where the listener is (call it once per frame, with the camera).
        // yaw is in degrees, 0 faces -Z and a positive yaw turns left, the same as the scene camera. Fields that are left out stay as they were.
        def(kb, "audioListener") { a ->
            val o = opts(a, 0)
            val l = m.listener
            fun f(k: String): Float? = (o[k] as? Number)?.toFloat()?.takeIf { it.isFinite() }
            val before = floatArrayOf(l.x, l.y, l.z, l.yaw)
            f("x")?.let { l.x = it }
            f("y")?.let { l.y = it }
            f("z")?.let { l.z = it }
            f("yaw")?.let { l.yaw = it }
            if (!m.listenerSet) {
                m.listenerSet = true
                log(m.plugin.id, "audio: listener at ${fmt(l.x)}, ${fmt(l.y)}, ${fmt(l.z)}, yaw ${fmt(l.yaw)}")
            }
            val moved = before[0] != l.x || before[1] != l.y || before[2] != l.z || before[3] != l.yaw
            if (moved && m.players.isNotEmpty()) {
                val now = SystemClock.uptimeMillis()
                m.players.values.forEach { v -> if (v.place(l, now)) v.update() }
            }
            Unit
        }
        def(kb, "stopAudio") { a ->
            val pid = num(a, 0, -1.0).toInt()
            val list = if (pid < 0) m.players.keys.toList() else listOf(pid)
            list.forEach { k -> m.players.remove(k)?.stop() }
            Unit
        }
        def(kb, "sound") { a ->
            if (studioMuted(m)) return@def Unit
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val fx = when (str(a, 0)) {
                "space" -> android.media.AudioManager.FX_KEYPRESS_SPACEBAR
                "delete" -> android.media.AudioManager.FX_KEYPRESS_DELETE
                "enter", "return" -> android.media.AudioManager.FX_KEYPRESS_RETURN
                "click" -> android.media.AudioManager.FX_KEY_CLICK
                else -> android.media.AudioManager.FX_KEYPRESS_STANDARD
            }
            am.playSoundEffect(fx, num(a, 1, 0.6).toFloat().coerceIn(0f, 1f))
            Unit
        }
        def(kb, "haptic") { a ->
            if (studioMuted(m)) return@def Unit
            val v = fromJs(a.getOrNull(0))
            val pattern = (v as? List<*>)?.mapNotNull { (it as? Double)?.toLong()?.coerceIn(0L, 2000L) }?.take(40)?.toLongArray()
            if (pattern != null) require(pattern.sum() <= 6000L) { "haptic: the pattern must not be longer than 6 seconds" }
            haptic(ctx, v?.toString() ?: "tick", pattern)
            Unit
        }
        def(kb, "speak") { a ->
            if (studioMuted(m)) return@def Unit
            val o = opts(a, 1)
            speak(ctx, str(a, 0).take(4000), o["lang"]?.toString() ?: (b()?.scriptLanguage() ?: ""),
                (o["rate"] as? Double)?.toFloat()?.coerceIn(0.1f, 4f) ?: 1f, (o["pitch"] as? Double)?.toFloat()?.coerceIn(0.1f, 4f) ?: 1f)
            Unit
        }
        def(kb, "stopSpeaking") { _ -> tts?.stop(); Unit }

        // --- ссылки, приложения, «Поделиться»
        fun start(i: android.content.Intent): Boolean = runCatching {
            ctx.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        def(kb, "openUrl") { a ->
            need(m, "launch")
            val url = str(a, 0)
            val scheme = url.substringBefore(':').lowercase()
            require(scheme in setOf("https", "http", "mailto", "tel", "sms", "geo", "market", "tg", "whatsapp")) { "openUrl: this kind of link cannot be opened" }
            start(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        }
        def(kb, "share") { a ->
            need(m, "launch")
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_TEXT, str(a, 0).take(100_000))
            start(android.content.Intent.createChooser(send, null))
        }
        def(kb, "launchApp") { a ->
            need(m, "launch")
            val i = ctx.packageManager.getLaunchIntentForPackage(str(a, 0)) ?: return@def false
            start(i)
        }

        // --- ИИ по ключу пользователя (Gemini, Claude, OpenAI, Groq — что настроено)
        def(kb, "ai") { a ->
            need(m, "ai")
            val o = opts(a, 0)
            val cb = a.getOrNull(1).scriptFunction()
            val promptText = o["prompt"]?.toString() ?: throw IllegalArgumentException("ai: prompt is required")
            val now = SystemClock.uptimeMillis()
            while (m.aiTimes.isNotEmpty() && now - m.aiTimes.first() > 60_000L) m.aiTimes.removeFirst()
            require(m.aiTimes.size < 10) { "ai: at most 10 requests per minute" }
            m.aiTimes.addLast(now)
            val st = KeyboardPrefs.current(ctx)
            val keys = AiKeys.of(st)
            val lang = (b()?.scriptLanguage() ?: "en").substringBefore('-')
            io.launch {
                val r = AiFix.run(ctx, o["text"]?.toString().orEmpty().take(8000), keys, lang, AiTask.CUSTOM, promptText.take(4000))
                withContext(Dispatchers.Main) {
                    if (cb == null || mods[id] !== m) return@withContext
                    exec(m, CALL_BUDGET_MS) { m.runtime.call(cb, arrayOf(r.exceptionOrNull()?.message, r.getOrNull()?.first)) }
                }
            }
            Unit
        }

        // --- словарь и подсказки клавиатуры
        val dict = linkedMapOf<String, Any?>()
        fun langOf(a: Array<Any?>, i: Int): KeyboardLanguage {
            val lid = str(a, i).ifEmpty { b()?.scriptLanguage().orEmpty() }
            return Languages.withUser(Languages.byId(lid) ?: Languages.byId(b()?.scriptLanguage().orEmpty()) ?: KeyboardLanguage.RU)
        }
        def(dict, "predict") { a ->
            val lang = langOf(a, 2)
            WordPredictorEngine.predict(str(a, 0), str(a, 1), null, lang, false)
                ?.chips?.filter { !it.isEmpty }?.map { it.commitWord }.orEmpty()
        }
        def(dict, "correct") { a -> WordPredictorEngine.autoCorrectionFor(str(a, 0), langOf(a, 1), "SAFE") }
        def(dict, "learn") { a -> if (!privateMode) WordPredictorEngine.learn(langOf(a, 1), "", str(a, 0).take(64)); Unit }
        def(dict, "forget") { a -> WordPredictorEngine.forget(langOf(a, 1), str(a, 0)); Unit }
        def(dict, "nextLetters") { a ->
            WordPredictorEngine.nextLetters(langOf(a, 1), str(a, 0)).entries.sortedByDescending { it.value }.take(30)
                .associate { it.key.toString() to it.value.toDouble() }
        }
        kb["dictionary"] = dict

        // --- эмодзи
        val emoji = linkedMapOf<String, Any?>()
        def(emoji, "search") { a ->
            EmojiCatalog.search(str(a, 0), num(a, 1, 40.0).toInt().coerceIn(1, 500)).map { mapOf("emoji" to it.emoji, "name" to it.nameEn) }
        }
        def(emoji, "recent") { _ -> EmojiRecents.items }
        kb["emoji"] = emoji

        // --- файлы мода (своя папка, до 32 МБ)
        val files = linkedMapOf<String, Any?>()
        def(files, "write") { a ->
            val f = modFile(ctx, m, str(a, 0))
            val bytes = str(a, 1).toByteArray()
            checkQuota(ctx, m, bytes.size, f)
            f.writeBytes(bytes)
            Unit
        }
        def(files, "append") { a ->
            val f = modFile(ctx, m, str(a, 0))
            val bytes = str(a, 1).toByteArray()
            checkQuota(ctx, m, (f.length() + bytes.size).toInt(), f)
            f.appendBytes(bytes)
            Unit
        }
        def(files, "read") { a -> modFile(ctx, m, str(a, 0)).takeIf { it.exists() }?.readText() }
        def(files, "writeBase64") { a ->
            val f = modFile(ctx, m, str(a, 0))
            val bytes = android.util.Base64.decode(str(a, 1).substringAfter("base64,"), android.util.Base64.DEFAULT)
            checkQuota(ctx, m, bytes.size, f)
            f.writeBytes(bytes)
            Unit
        }
        def(files, "readBase64") { a ->
            modFile(ctx, m, str(a, 0)).takeIf { it.exists() }?.let { android.util.Base64.encodeToString(it.readBytes(), android.util.Base64.NO_WRAP) }
        }
        def(files, "exists") { a -> modFile(ctx, m, str(a, 0)).exists() }
        def(files, "delete") { a -> modFile(ctx, m, str(a, 0)).delete() }
        def(files, "list") { _ ->
            modDir(ctx, m).listFiles()?.map { mapOf("name" to it.name, "size" to it.length(), "modified" to it.lastModified()) }.orEmpty()
        }
        kb["files"] = files

        // --- полезное: хэши, base64, uuid, даты
        val util = linkedMapOf<String, Any?>()
        def(util, "sha256") { a -> digest("SHA-256", str(a, 0)) }
        def(util, "sha1") { a -> digest("SHA-1", str(a, 0)) }
        def(util, "md5") { a -> digest("MD5", str(a, 0)) }
        def(util, "base64Encode") { a -> android.util.Base64.encodeToString(str(a, 0).toByteArray(), android.util.Base64.NO_WRAP) }
        def(util, "base64Decode") { a -> String(android.util.Base64.decode(str(a, 0), android.util.Base64.DEFAULT)) }
        def(util, "urlEncode") { a -> java.net.URLEncoder.encode(str(a, 0), "UTF-8") }
        def(util, "urlDecode") { a -> java.net.URLDecoder.decode(str(a, 0), "UTF-8") }
        def(util, "uuid") { _ -> java.util.UUID.randomUUID().toString() }
        def(util, "now") { _ -> System.currentTimeMillis().toDouble() }
        def(util, "formatDate") { a ->
            java.text.SimpleDateFormat(str(a, 1, "yyyy-MM-dd HH:mm"), java.util.Locale.getDefault()).format(java.util.Date(num(a, 0, System.currentTimeMillis().toDouble()).toLong()))
        }
        // все преобразования действий transform: upper, translit, layout_swap, calc, bold, …
        def(util, "transform") { a ->
            val o = opts(a, 2)
            val name = str(a, 0)
            require(name in PluginParser.TRANSFORMS) { "transform: unknown transform \"$name\"" }
            PluginTransforms.apply(
                PluginAction("", "", PluginActionType.TRANSFORM, transform = name, prefix = o["prefix"]?.toString().orEmpty(),
                    suffix = o["suffix"]?.toString().orEmpty(), pattern = o["pattern"]?.toString().orEmpty(),
                    replacement = o["replacement"]?.toString().orEmpty()),
                str(a, 1)
            )
        }
        kb["util"] = util
        def(globals, "btoa") { a -> android.util.Base64.encodeToString(str(a, 0).toByteArray(Charsets.ISO_8859_1), android.util.Base64.NO_WRAP) }
        def(globals, "atob") { a -> String(android.util.Base64.decode(str(a, 0), android.util.Base64.DEFAULT), Charsets.ISO_8859_1) }

        globals["kb"] = kb
        return globals
    }

    /** Роутер, сам телефон, локальная сеть: моды не должны сканировать домашнюю сеть. */
    internal fun isPrivateHost(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase()?.trim('[', ']') ?: return true
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".localhost") || host.endsWith(".internal") || host.endsWith(".lan")) return true
        val isIpLiteral = host.all { it.isDigit() || it == '.' } || (':' in host && host.all { it.isLetterOrDigit() || it == ':' || it == '.' })
        if (!isIpLiteral) return false
        val addr = runCatching { java.net.InetAddress.getByName(host) }.getOrNull() ?: return true
        return addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isAnyLocalAddress ||
            addr.isMulticastAddress || (addr is java.net.Inet6Address && (addr.address[0].toInt() and 0xFE) == 0xFC)
    }

    private fun httpCall(url: String, o: Map<String, Any?>): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            // перенаправление могло бы увести запрос в домашнюю сеть в обход проверки адреса
            conn.instanceFollowRedirects = false
            val method = o["method"]?.toString()?.uppercase() ?: "GET"
            conn.requestMethod = if (method in setOf("GET", "POST", "PUT", "DELETE", "PATCH")) method else "GET"
            conn.setRequestProperty("User-Agent", "ExpressiveKeyboard-Plugin")
            (o["headers"] as? Map<*, *>)?.forEach { (k, v) -> conn.setRequestProperty(k.toString(), v.toString()) }
            val body = o["body"]?.let { if (it is Map<*, *> || it is List<*>) JSONObject.wrap(it).toString() else it.toString() }
            if (body != null && conn.requestMethod != "GET") {
                conn.doOutput = true
                if (conn.getRequestProperty("Content-Type") == null) conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            // картинки и прочие файлы — base64 (до 10 МБ)
            if (o["responseType"] == "base64") {
                val bytes = stream?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (out.size() < 10 * 1024 * 1024) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                } ?: ByteArray(0)
                return code to android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            }
            val text = stream?.bufferedReader()?.use { r ->
                val sb = StringBuilder()
                val buf = CharArray(8192)
                while (sb.length < 1_000_000) {
                    val n = r.read(buf)
                    if (n < 0) break
                    sb.append(buf, 0, n)
                }
                sb.toString()
            }.orEmpty()
            return code to text
        } finally {
            conn.disconnect()
        }
    }

    // ------------------------------------------------------------------ панели скриптов

    private fun parseNodes(m: Mod, raw: Any?): List<UiNode> {
        val list = when (val v = fromJs(raw)) {
            is List<*> -> v
            null -> emptyList<Any?>()
            else -> listOf(v)
        }
        return list.mapNotNull { node(m, it) }
    }

    private fun call(m: Mod, v: Any?) = (v.scriptFunction())?.let { f ->
        ScriptCall(m.plugin.id, f, m.runtime).also { c ->
            renderCalls?.let { list ->
                c.panelId = renderPanel
                c.ordinal = list.size
                list.add(c)
            }
        }
    }

    private fun node(m: Mod, v: Any?): UiNode? {
        if (v is String) return UiNode.Text(v, 14f, false, null, false)
        val o = v as? Map<*, *> ?: return null
        fun s(k: String, def: String = "") = o[k]?.toString() ?: def
        fun f(k: String, def: Float) = (o[k] as? Double)?.toFloat() ?: def
        fun kids() = (o["children"] as? List<*>)?.mapNotNull { node(m, it) } ?: emptyList()
        fun color(k: String) = PluginParser.parseColor(o[k]?.toString())
        fun items(k: String) = (o[k] as? List<*>)?.take(2000)?.map { it2 ->
            when (it2) {
                is Map<*, *> -> GridItem(it2["text"]?.toString().orEmpty(), it2["icon"]?.toString().orEmpty(), it2["value"] ?: it2["text"])
                else -> GridItem(it2?.toString().orEmpty(), "", it2)
            }
        } ?: emptyList()
        return when (s("type", "text")) {
            "text" -> UiNode.Text(
                s("text"), f("size", 14f).coerceIn(8f, 40f), o["bold"] == true, color("color"), o["center"] == true,
                s("align", if (o["center"] == true) "center" else "start"), f("maxLines", 1000f).toInt().coerceIn(1, 1000),
                o["mono"] == true, o["italic"] == true
            )
            "button" -> UiNode.Button(
                s("text"), s("icon"), o["accent"] == true, o["wide"] == true, call(m, o["onClick"]), o["value"],
                color("color"), color("textColor"), call(m, o["onLongClick"]), o["disabled"] == true
            )
            "input" -> UiNode.Input(s("title"), s("hint"), s("value"), call(m, o["onSubmit"]), call(m, o["onChange"]))
            "toggle", "switch" -> UiNode.Toggle(s("text"), o["checked"] == true || o["value"] == true, call(m, o["onChange"]))
            "slider" -> {
                val min = f("min", 0f)
                val max = f("max", 1f).coerceAtLeast(min + 0.0001f)
                UiNode.Slider(s("text"), f("value", min).coerceIn(min, max), min, max, f("step", 0f).coerceAtLeast(0f), call(m, o["onChange"]))
            }
            "progress" -> UiNode.Progress((o["value"] as? Double)?.toFloat()?.coerceIn(0f, 1f))
            "divider" -> UiNode.Divider
            "box", "card" -> UiNode.Box(
                kids(), color("color"), f("radius", 18f).coerceIn(0f, 100f), f("padding", 10f).coerceIn(0f, 64f), color("border"),
                call(m, o["onClick"]), o["value"]
            )
            "tabs", "chips" -> UiNode.Tabs(items("items"), o["selected"], call(m, o["onClick"]))
            "canvas" -> UiNode.Canvas(
                f("height", 120f).coerceIn(8f, 600f),
                (o["items"] as? List<*>)?.take(4000)?.mapNotNull { v ->
                    OverlayItem.parse(v)?.let { p -> if (p is OverlayItem.Group) p.copy(pluginId = m.plugin.id) else p }
                } ?: emptyList(),
                call(m, o["onTap"])
            )
            "scroll" -> UiNode.Scroll(kids(), o["horizontal"] == true, f("height", 0f).coerceIn(0f, 800f))
            "row" -> UiNode.Row(kids())
            "column" -> UiNode.Column(kids())
            "grid" -> UiNode.Grid(
                (o["items"] as? List<*>)?.take(2000)?.map { it2 ->
                    when (it2) {
                        is Map<*, *> -> GridItem(it2["text"]?.toString().orEmpty(), it2["icon"]?.toString().orEmpty(), it2["value"] ?: it2["text"])
                        else -> GridItem(it2?.toString().orEmpty(), "", it2)
                    }
                } ?: emptyList(),
                f("minWidth", 46f).coerceIn(24f, 400f),
                f("height", 46f).coerceIn(24f, 200f),
                call(m, o["onClick"]),
                f("columns", 0f).toInt().coerceIn(0, 20)
            )
            "spacer" -> UiNode.Spacer(f("size", 8f).coerceIn(0f, 200f))
            "image" -> UiNode.Image(s("src"), f("size", 48f).coerceIn(8f, 300f), call(m, o["onClick"]), o["value"])
            else -> UiNode.Text(s("text"), 14f, false, null, false)
        }
    }
}
