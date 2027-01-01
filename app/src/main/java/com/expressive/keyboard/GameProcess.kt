package com.expressive.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/*
 * 12.3.0 beta 10: a full-screen Lua game runs in a process of its own (":game"), so a game that crashes or runs out of memory does not take the
 * keyboard with it.
 *
 * Two processes share no objects. The game process therefore loads the one plugin itself and runs it; nothing of the keyboard's Lua state goes
 * over. SharedPreferences are not safe with two writers, so the keyboard process stays the only writer: the game process reads and writes the
 * plugin's storage, saves and settings through GameLinkProvider.
 */

/** What opened the screen in the keyboard process, so the game process can do the same thing again. [kind]: "button", "command" or "panel". */
internal data class GameTrigger(val kind: String, val id: String, val index: Int = 0, val args: String = "[]")

private const val EX_SESSION = "g_session"
private const val EX_PLUGIN = "g_plugin"
private const val EX_FILE = "g_file"
private const val EX_PANEL = "g_panel"
private const val EX_EXIT = "g_exit"
private const val EX_KIND = "g_kind"
private const val EX_ID = "g_id"
private const val EX_INDEX = "g_index"
private const val EX_ARGS = "g_args"
private const val EX_W = "g_w"
private const val EX_H = "g_h"
private const val EX_AT = "g_at"

internal fun gameText(en: String, ru: String): String = if (I18n.lang == "ru") ru else en

private const val GAME_REPORT = "game_process_report.txt"
private const val GAME_CRASH = "game_process_crash.txt"

/** Preferences that are written by one process only: the real ones in the keyboard process, a remote view of them in the game process. */
internal object ProcPrefs {
    fun of(context: Context, name: String): SharedPreferences =
        if (GameProc.isGame) RemotePrefs.of(context, name) else context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
}

/** The key names alone: in the game process this does not copy every value over (plugin_saves holds the saves of all plugins). */
internal fun SharedPreferences.keyNames(): Collection<String> = (this as? RemotePrefs)?.allKeys() ?: all.keys

/** The game process side of the calls to [GameLinkProvider]. */
internal object GameLink {
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "game-link").apply { isDaemon = true } }

    fun call(context: Context, method: String, extras: Bundle): Bundle? = runCatching {
        val app = context.applicationContext
        app.contentResolver.call(Uri.parse("content://" + app.packageName + ".gamelink"), method, null, extras)
    }.getOrNull()

    /** A write: in order, off the game's main thread. One retry, because the keyboard process may just be starting again. */
    fun write(context: Context, method: String, extras: Bundle) {
        val app = context.applicationContext
        writer.execute { if (call(app, method, extras) == null) call(app, method, extras) }
    }

    /** Waits for the writes that are queued. */
    fun flush(ms: Long = 3000L) {
        runCatching { writer.submit {}.get(ms, TimeUnit.MILLISECONDS) }
    }

    fun putValue(b: Bundle, key: String, v: Any?) {
        when (v) {
            is String -> b.putString(key, v)
            is Boolean -> b.putBoolean(key, v)
            is Int -> b.putInt(key, v)
            is Long -> b.putLong(key, v)
            is Float -> b.putFloat(key, v)
            is Set<*> -> b.putStringArrayList(key, ArrayList(v.filterIsInstance<String>()))
        }
    }

    @Suppress("DEPRECATION")
    fun readValue(b: Bundle, key: String): Any? {
        val v = b.get(key)
        return if (v is ArrayList<*>) v.filterIsInstance<String>().toHashSet() else v
    }
}

/** SharedPreferences of the keyboard process, seen from the game process. Values are asked for once and then kept here. */
internal class RemotePrefs private constructor(private val app: Context, private val name: String) : SharedPreferences {
    /** A key that is here with null is known to be absent. */
    private val cache = HashMap<String, Any?>()
    private var keys: LinkedHashSet<String>? = null

    private fun value(key: String?): Any? {
        val k = key ?: return null
        synchronized(cache) {
            if (cache.containsKey(k)) return cache[k]
            val known = keys
            if (known != null && k !in known) return null
            val r = GameLink.call(app, "get", Bundle().apply { putString("file", name); putString("key", k) }) ?: return null
            val v = GameLink.readValue(r, "v")
            cache[k] = v
            return v
        }
    }

    fun allKeys(): List<String> {
        synchronized(cache) {
            keys?.let { return it.toList() }
            val r = GameLink.call(app, "keys", Bundle().apply { putString("file", name) })
                ?: return cache.filterValues { it != null }.keys.toList()
            val set = LinkedHashSet<String>(r.getStringArrayList("keys") ?: ArrayList<String>())
            for ((k, v) in cache) {
                if (v != null) set.add(k) else set.remove(k)
            }
            keys = set
            return set.toList()
        }
    }

    override fun getAll(): MutableMap<String, *> {
        val out = HashMap<String, Any?>()
        for (k in allKeys()) value(k)?.let { out[k] = it }
        return out
    }

    override fun getString(key: String?, defValue: String?): String? = value(key) as? String ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = (value(key) as? MutableSet<String>) ?: defValues

    override fun getInt(key: String?, defValue: Int): Int = value(key) as? Int ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = value(key) as? Long ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = value(key) as? Float ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = value(key) as? Boolean ?: defValue
    override fun contains(key: String?): Boolean = value(key) != null
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun edit(): SharedPreferences.Editor = Edit()

    private inner class Edit : SharedPreferences.Editor {
        private var clearAll = false
        /** null = remove. */
        private val changes = LinkedHashMap<String, Any?>()

        private fun set(key: String?, v: Any?): SharedPreferences.Editor {
            if (key != null) changes[key] = v
            return this
        }

        override fun putString(key: String?, value: String?) = set(key, value)
        override fun putStringSet(key: String?, values: MutableSet<String>?) = set(key, values?.toHashSet())
        override fun putInt(key: String?, value: Int) = set(key, value)
        override fun putLong(key: String?, value: Long) = set(key, value)
        override fun putFloat(key: String?, value: Float) = set(key, value)
        override fun putBoolean(key: String?, value: Boolean) = set(key, value)
        override fun remove(key: String?) = set(key, null)

        override fun clear(): SharedPreferences.Editor {
            clearAll = true
            return this
        }

        override fun apply() {
            synchronized(cache) {
                if (clearAll) {
                    cache.clear()
                    keys = LinkedHashSet()
                    GameLink.write(app, "clear", Bundle().apply { putString("file", name) })
                }
                // one call per value: a few large saves in one call would pass the size limit of a call between processes
                for ((k, v) in changes) {
                    cache[k] = v
                    if (v != null) keys?.add(k) else keys?.remove(k)
                    GameLink.write(app, "put", Bundle().apply {
                        putString("file", name)
                        putString("key", k)
                        GameLink.putValue(this, "v", v)
                    })
                }
            }
        }

        override fun commit(): Boolean {
            apply()
            GameLink.flush()
            return true
        }
    }

    companion object {
        private val instances = HashMap<String, RemotePrefs>()

        fun of(context: Context, name: String): RemotePrefs = synchronized(instances) {
            instances.getOrPut(name) { RemotePrefs(context.applicationContext, name) }
        }

        fun forget() = synchronized(instances) { instances.clear() }
    }
}

/** Lives in the keyboard process. Only this app can call it (not exported, and the caller's user id is checked). */
class GameLinkProvider : ContentProvider() {
    override fun onCreate(): Boolean = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (Binder.getCallingUid() != Process.myUid()) return null
        val app = context?.applicationContext ?: return null
        val x = extras ?: return null
        return runCatching { GameSessions.handle(app, method, x) }.getOrNull()
    }
}

/** The keyboard process side: which game process is running, and what it asks for. */
internal object GameSessions {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private const val START_LIMIT_MS = 10_000L

    @Volatile private var session = 0L
    @Volatile private var helloed = false
    private var pluginId = ""
    private var appContext: Context? = null

    /** What the last game in its own process did, for the report. */
    @Volatile var status: String? = null

    /** A game is running in the game process. */
    val active: Boolean get() = session != 0L

    /** Only these preference files may be read or written from the game process. */
    private fun allowed(file: String): Boolean =
        file.startsWith("plugin_storage_") || file.startsWith("plugin_config_") || file == "plugin_saves" || file == "v12_part_guard" || file == "gl_levels"

    /** Asks Android for the game screen in the game process. False = it refused, and the screen opens the old way. Main thread. */
    fun start(context: Context, plugin: KeyboardPlugin, turn: Int, orient: String?, panel: String?, exit: String, trigger: GameTrigger?): Boolean {
        val app = context.applicationContext
        if (active) finish(session, null)
        appContext = app
        val s = SystemClock.elapsedRealtime()
        session = s
        helloed = false
        pluginId = plugin.id
        runCatching { File(app.filesDir, GAME_CRASH).delete() }
        val id = GameHost.launch(app, turn, orient, ownProcess = true) { i ->
            val size = GameHost.expected
            i.putExtra(EX_SESSION, s)
                .putExtra(EX_PLUGIN, plugin.id)
                .putExtra(EX_FILE, PluginRepository.storedName(plugin.id))
                .putExtra(EX_PANEL, panel)
                .putExtra(EX_EXIT, exit)
                .putExtra(EX_KIND, trigger?.kind)
                .putExtra(EX_ID, trigger?.id)
                .putExtra(EX_INDEX, trigger?.index ?: 0)
                .putExtra(EX_ARGS, trigger?.args)
                .putExtra(EX_W, size?.getOrNull(0) ?: 0f)
                .putExtra(EX_H, size?.getOrNull(1) ?: 0f)
                .putExtra(EX_AT, GameHost.launchAt)
        }
        if (id < 0) {
            session = 0L
            return false
        }
        status = plugin.id + ": starting in its own process"
        GameHost.status = "own process (:game)"
        RunMarker.opened(app, plugin.id, "fullscreen (own process)")
        main.postDelayed({ if (session == s && !helloed) finish(s, "did not start within ${START_LIMIT_MS / 1000} s") }, START_LIMIT_MS)
        return true
    }

    /** The game is over. [problem] null = it closed normally. Main thread. */
    private fun finish(s: Long, problem: String?) {
        if (s == 0L || session != s) return
        session = 0L
        val app = appContext ?: return
        val id = pluginId
        RunMarker.closed(app)
        PartGuard.reload(app)
        status = id + ": " + (problem ?: "closed normally")
        if (problem != null) {
            val crash = runCatching { File(app.filesDir, GAME_CRASH).takeIf { it.exists() }?.readText() }.getOrNull()
            ScriptHost.log(id, "✕ the game process $problem" + (crash?.let { "\n" + it.take(1500) } ?: ""))
            if (!BuildConfig.PLAYER) Toast.makeText(app, gameText("The game stopped. Your keyboard is fine.", "Игра остановилась. Клавиатура работает."), Toast.LENGTH_LONG).show()
        }
        ScriptHost.resumeAfterGame(id)
    }

    fun handle(app: Context, method: String, x: Bundle): Bundle {
        val ok = Bundle()
        when (method) {
            "hello" -> {
                val s = x.getLong("session")
                val token: IBinder? = x.getBinder("token")
                if (s == session) {
                    helloed = true
                    // the only way to hear of a crash or a kill: Android tells us when the other process is gone
                    token?.linkToDeath({ main.post { finish(s, "stopped unexpectedly (crash or out of memory)") } }, 0)
                }
            }
            "done" -> {
                val s = x.getLong("session")
                val id = x.getString("plugin").orEmpty()
                val levels = x.getIntArray("levels") ?: IntArray(0)
                val lines = x.getStringArrayList("lines") ?: ArrayList<String>()
                val problem = x.getString("problem")
                main.post {
                    for (i in lines.indices) ScriptHost.logAt(id, levels.getOrElse(i) { 1 }, "[game] " + lines[i])
                    finish(s, problem)
                }
            }
            "disable" -> {
                val id = x.getString("plugin").orEmpty()
                main.post {
                    PluginRepository.ensureLoaded(app)
                    PluginRepository.setEnabled(app, id, false)
                }
            }
            "settings" -> {
                val o = JSONObject(x.getString("json") ?: "{}")
                val values = HashMap<String, Any>()
                for (k in o.keys()) values[k] = o.get(k)
                main.post { KeyboardPrefs.applyPluginSettings(app, values) }
            }
            "get", "keys", "put", "clear" -> {
                val file = x.getString("file").orEmpty()
                require(allowed(file)) { "file not allowed" }
                val p = app.getSharedPreferences(file, Context.MODE_PRIVATE)
                val key = x.getString("key").orEmpty()
                when (method) {
                    "get" -> GameLink.putValue(ok, "v", p.all[key])
                    "keys" -> ok.putStringArrayList("keys", ArrayList(p.all.keys))
                    "clear" -> p.edit().clear().apply()
                    else -> {
                        val v = GameLink.readValue(x, "v")
                        val e = p.edit()
                        when (v) {
                            null -> e.remove(key)
                            is String -> e.putString(key, v)
                            is Boolean -> e.putBoolean(key, v)
                            is Int -> e.putInt(key, v)
                            is Long -> e.putLong(key, v)
                            is Float -> e.putFloat(key, v)
                            is Set<*> -> e.putStringSet(key, v.filterIsInstance<String>().toSet())
                        }
                        e.apply()
                    }
                }
            }
        }
        return ok
    }

    /** The lines the keyboard's report adds about games that ran in their own process. */
    fun reportText(context: Context): String? {
        val saved = runCatching { File(context.filesDir, GAME_REPORT).takeIf { it.exists() }?.readText() }.getOrNull()
        val crash = runCatching { File(context.filesDir, GAME_CRASH).takeIf { it.exists() }?.readText() }.getOrNull()
        if (saved == null && crash == null && status == null) return null
        return buildString {
            append("\n===== LAST FULL-SCREEN LUA GAME (its own process) =====\n")
            status?.let { append(it).append('\n') }
            crash?.let { append("Crash:\n").append(it.take(4000)).append('\n') }
            saved?.let { append(it.take(30_000)).append('\n') }
        }
    }
}

/** The game process side: starting the one plugin, and saying goodbye. */
internal object GameProc {
    /** True in the ":game" process. Asked very early, so it reads the process name the kernel has. */
    val isGame: Boolean by lazy {
        runCatching { File("/proc/self/cmdline").readText().trim { it <= ' ' }.endsWith(":game") }.getOrDefault(false)
    }

    /** Which screens go to the game process. Pure, so it can be tested without a phone. */
    fun handsOff(lua: Boolean, switchOn: Boolean, activityOn: Boolean, mode: String, keys: Boolean, sdk: Int): Boolean =
        lua && switchOn && activityOn && mode == "fullscreen" && !keys && sdk >= 26

    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** Held while the keyboard process watches it: when this process dies, the keyboard is told. */
    private var token: Binder? = null

    /** Screens of this process that are alive; with none left the process ends, so every game starts clean. */
    private var alive = 0

    /** Game screens among them (the out of memory notice is not one). */
    private var games = 0

    fun gameCreated() {
        games++
        hold()
    }

    fun hold() {
        alive++
    }

    fun release() {
        alive--
        if (alive > 0) return
        main.postDelayed({
            if (alive <= 0) {
                GameLink.flush()
                Process.killProcess(Process.myPid())
            }
        }, 300L)
    }

    /** [prepare] ran in this process. */
    private var prepared = false

    /** Why the game could not start, for the keyboard process. */
    private var problem: String? = null

    /** Before the Activity builds anything. */
    fun prepare(context: Context, intent: Intent) {
        val app = context.applicationContext
        prepared = true
        problem = null
        installCrashFile(app)
        RemotePrefs.forget()
        KeyboardPrefs.ensureInit(app)
        BetaPrefs.init(app)
        ScriptHost.bridge = GameBridge(app)
        val w = intent.getFloatExtra(EX_W, 0f)
        val h = intent.getFloatExtra(EX_H, 0f)
        GameHost.expected = if (w > 0f && h > 0f) floatArrayOf(w, h) else null
        GameHost.launchAt = intent.getLongExtra(EX_AT, SystemClock.elapsedRealtime())
        GameHost.kind = "own process"
        val t = token ?: Binder().also { token = it }
        GameLink.call(app, "hello", Bundle().apply {
            putLong("session", intent.getLongExtra(EX_SESSION, 0L))
            putBinder("token", t)
        })
    }

    /** After the first frame: loads the plugin and does what opened its screen. */
    fun start(activity: GameActivity) {
        val app = activity.applicationContext
        val intent = activity.intent
        val id = intent.getStringExtra(EX_PLUGIN).orEmpty()
        fun fail(why: String) {
            ScriptHost.log(id, "✕ $why")
            problem = "could not start the game: $why"
            activity.finish()
        }
        runCatching {
            IconStore.ensureLoaded(app)
            val plugin = PluginRepository.loadOnly(app, id, intent.getStringExtra(EX_FILE))
                ?: return fail(gameText("The game's plugin was not found.", "Плагин игры не найден."))
            if (!ScriptHost.gameLoad(app, plugin)) return fail(gameText("The game did not load. See the plugin's log.", "Игра не загрузилась. Смотрите журнал плагина."))
            val kind = intent.getStringExtra(EX_KIND)
            val trigger = if (kind == null) null
            else GameTrigger(kind, intent.getStringExtra(EX_ID).orEmpty(), intent.getIntExtra(EX_INDEX, 0), intent.getStringExtra(EX_ARGS) ?: "[]")
            ScriptHost.gameOpen(id, trigger, intent.getStringExtra(EX_PANEL), intent.getStringExtra(EX_EXIT) ?: "topEnd",
                GameHost.turnOf(intent), GameHost.orientOf(intent))
        }.onFailure { fail("Game: " + (it.message ?: it.javaClass.simpleName)) }
    }

    /** The game screen is gone: keep its numbers for the report, hand over its log, wait for the saves. */
    fun end(activity: GameActivity) {
        games--
        // a newer game screen already took over (it says goodbye itself), or this one never started
        if (games > 0 || !prepared) {
            release()
            return
        }
        val app = activity.applicationContext
        val id = activity.intent.getStringExtra(EX_PLUGIN).orEmpty()
        runCatching {
            val full = Diag.report(app)
            fun part(from: String, to: String): String {
                val a = full.indexOf(from)
                if (a < 0) return ""
                val b = full.indexOf(to, a)
                return full.substring(a, if (b < 0) full.length else b)
            }
            val text = part("===== DIAGNOSIS", "===== STARTUP AND TYPING") + part("===== GAME SCREEN", "===== EARLIER RUNS")
            val head = "Plugin " + id + ", ended " + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + "\n"
            File(app.filesDir, GAME_REPORT).writeText(head + text.ifEmpty { full }.take(30_000))
        }
        GameLink.flush()
        val log = ScriptHost.logs[id].orEmpty().takeLast(60)
        GameLink.call(app, "done", Bundle().apply {
            putLong("session", activity.intent.getLongExtra(EX_SESSION, 0L))
            putString("plugin", id)
            putString("problem", problem)
            putIntArray("levels", log.map { it.level }.toIntArray())
            putStringArrayList("lines", ArrayList(log.map { it.text.take(300) }))
        })
        release()
    }

    fun disable(context: Context, id: String) = GameLink.write(context, "disable", Bundle().apply { putString("plugin", id) })

    fun setSetting(context: Context, key: String, value: Any) {
        val json = runCatching { JSONObject().put(key, JSONObject.wrap(value)).toString() }.getOrNull() ?: return
        GameLink.write(context, "settings", Bundle().apply { putString("json", json) })
    }

    /** The values a panel handler was called with, to text and back. */
    fun encodeArgs(args: Array<out Any?>): String = runCatching {
        val a = JSONArray()
        for (v in args) a.put(if (v == null) JSONObject.NULL else JSONObject.wrap(v) ?: JSONObject.NULL)
        a.toString()
    }.getOrDefault("[]")

    fun decodeArgs(text: String): Array<Any?> {
        fun plain(v: Any?): Any? = when (v) {
            null, JSONObject.NULL -> null
            is JSONObject -> LinkedHashMap<String, Any?>().also { m -> for (k in v.keys()) m[k] = plain(v.get(k)) }
            is JSONArray -> (0 until v.length()).map { plain(v.get(it)) }
            is Number -> v.toDouble()
            else -> v
        }
        return runCatching {
            val a = JSONArray(text)
            Array(a.length()) { plain(a.get(it)) }
        }.getOrDefault(arrayOfNulls<Any?>(0))
    }

    /** A crash here must not count for the keyboard's safe mode: it only leaves a note and ends this process. */
    private fun installCrashFile(app: Context) {
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                File(app.filesDir, GAME_CRASH).writeText(("thread " + t.name + "\n" + android.util.Log.getStackTraceString(e)).take(8000))
            }
            Process.killProcess(Process.myPid())
        }
    }
}

/** What a game in its own process can ask of the phone. There is no text field and no keyboard here, so the typing calls do nothing. */
internal class GameBridge(private val app: Context) : ScriptBridge {
    override fun scriptCommit(text: String) {}
    override fun scriptDelete(before: Int, after: Int) {}
    override fun scriptTextBefore(n: Int): String = ""
    override fun scriptTextAfter(n: Int): String = ""
    override fun scriptSelected(): String = ""
    override fun scriptSetSelection(start: Int, end: Int) {}
    override fun scriptKey(name: String) {}
    override fun scriptLanguage(): String =
        app.getSharedPreferences(WordPredictorEngine.DATA_PREFS, Context.MODE_PRIVATE).getString("last_language", null) ?: "en"
    override fun scriptSetLanguage(id: String): Boolean = false
    override fun scriptShift(): String = "off"
    override fun scriptSetShift(state: String) {}
    override fun scriptField(): Map<String, Any?> = emptyMap()
    override fun scriptOpenPanel(id: String) {}
    override fun scriptStatus(text: String) {}

    override fun scriptVibrate(ms: Int) {
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= 31) (app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            else @Suppress("DEPRECATION") (app.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
            if (Build.VERSION.SDK_INT >= 26) vib.vibrate(VibrationEffect.createOneShot(ms.toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private fun clipboard() = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    override fun scriptClipboard(): List<String> =
        runCatching { listOfNotNull(clipboard().primaryClip?.getItemAt(0)?.text?.toString()) }.getOrDefault(emptyList())

    override fun scriptCopy(text: String) {
        runCatching { clipboard().setPrimaryClip(ClipData.newPlainText("plugin", text)) }
    }

    override fun scriptSuggestions(words: List<String>, pick: ((String, Int) -> Unit)?) {}
    override fun scriptHide() {
        ScriptHost.closeScreen()
    }
}

/** The game screen in the ":game" process (AndroidManifest.xml). Everything it draws is GameActivity's. */
open class LuaGameActivity : GameActivity() {
    override fun screenGone(saved: Bundle?): Boolean = saved != null

    override fun onCreate(savedInstanceState: Bundle?) {
        GameProc.gameCreated()
        if (savedInstanceState == null) GameProc.prepare(this, intent)
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        if (!BuildConfig.PLAYER) {
            window.decorView.postDelayed({ if (!isFinishing && !isDestroyed) GameProc.start(this) }, 60L)
            return
        }
        // the volume buttons move the media volume, also while nothing plays
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        val splash = pocketLightSplash()
        window.decorView.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            // loads on this thread: the logo stays on screen until the game is ready
            GameProc.start(this)
            splash.postDelayed({
                splash.animate().alpha(0f).setDuration(300L).withEndAction { (splash.parent as? android.view.ViewGroup)?.removeView(splash) }
            }, 400L)
        }, 1400L)
    }

    /** 12.3.0 beta 35: "Made with PocketLight" over a player build while the game loads. */
    private fun pocketLightSplash(): android.view.View {
        val dp = resources.displayMetrics.density
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            alpha = 0f
        }
        box.addView(android.widget.TextView(this).apply {
            text = "Made with"
            textSize = 15f
            letterSpacing = 0.25f
            gravity = android.view.Gravity.CENTER
            setTextColor(0xFFB8C0CC.toInt())
        })
        box.addView(
            android.widget.ImageView(this).apply {
                setImageResource(R.drawable.pocketlight_logo)
                adjustViewBounds = true
                contentDescription = "PocketLight"
            },
            android.widget.LinearLayout.LayoutParams((260 * dp).toInt(), android.view.ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (14 * dp).toInt() }
        )
        val splash = android.widget.FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            isClickable = true   // no touches reach the game behind the logo
            // a soft blue light behind the logo
            addView(
                android.view.View(context).apply {
                    background = android.graphics.drawable.GradientDrawable().apply {
                        gradientType = android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT
                        gradientRadius = 180 * dp
                        colors = intArrayOf(0x338CB4F0, 0x008CB4F0)
                    }
                },
                android.widget.FrameLayout.LayoutParams((360 * dp).toInt(), (360 * dp).toInt(), android.view.Gravity.CENTER)
            )
            addView(box, android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT))
        }
        addContentView(splash, android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT))
        box.animate().alpha(1f).setDuration(500L)
        return splash
    }

    override fun onDestroy() {
        super.onDestroy()
        GameProc.end(this)
    }
}

class LuaGameActivityLandscape : LuaGameActivity()
class LuaGameActivityReverseLandscape : LuaGameActivity()
class LuaGameActivityPortrait : LuaGameActivity()
class LuaGameActivityLocked : LuaGameActivity()

/** The out of memory notice for a game in its own process: the numbers it shows are in that process. */
class PluginOomGameActivity : PluginOomActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        GameProc.hold()
        super.onCreate(savedInstanceState)
    }

    override fun onDestroy() {
        super.onDestroy()
        GameProc.release()
    }
}
