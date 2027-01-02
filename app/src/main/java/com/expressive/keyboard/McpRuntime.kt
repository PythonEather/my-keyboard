package com.expressive.keyboard

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.SecureRandom

/*
 * 12.1.0 beta 70, PocketLight MCP: the part that knows about Android.
 *
 * [AndroidStudioCommands] answers the command list (McpTools.kt) from the same things the Plugin Studio reads: the plugin repository, the
 * stored plugin package (PluginPackage), the script log (ScriptHost.exportLog) and the syntax checker (SyntaxCheck). [McpRuntime] owns the
 * switch, the token, the server and the console. The switch starts OFF. The token lives in its own preferences file "pocketlight_mcp", which
 * is on the device-only list of FullBackup, so it is never in a backup or an export.
 */
internal class AndroidStudioCommands(private val app: Context) : StudioCommands {
    private fun find(id: String): KeyboardPlugin? = PluginRepository.plugins.firstOrNull { it.id == id }

    private fun stored(p: KeyboardPlugin): String? = runCatching { PluginRepository.exportSource(app, p)?.second }.getOrNull()

    private fun mainName(p: KeyboardPlugin) = if (p.scriptEngine == PluginScriptEngine.LUA) "main.lua" else "main.js"

    private fun entries(p: KeyboardPlugin): List<PluginPackage.Entry> {
        val s = stored(p)
        val listed = if (s != null) runCatching { PluginPackage.list(s) }.getOrNull() else null
        if (listed != null) return listed
        // a built-in plugin that is one plain script: it has no package, only its main script
        return p.script?.let { listOf(PluginPackage.Entry(mainName(p), PluginPackage.Kind.MAIN, it.length)) } ?: emptyList()
    }

    override fun appVersion(): String = BuildConfig.VERSION_NAME

    override fun projects(): List<StudioCommands.Project> = PluginRepository.plugins.map { p ->
        StudioCommands.Project(
            p.id, p.name, p.version, if (p.scriptEngine == PluginScriptEngine.LUA) "lua" else "js", p.builtIn,
            PluginRepository.isEnabled(p.id), 1 + (if (p.script != null) 1 else 0) + p.files.size
        )
    }

    override fun files(project: String): List<StudioCommands.FileEntry>? {
        val p = find(project) ?: return null
        return entries(p).map {
            StudioCommands.FileEntry(
                it.path,
                when (it.kind) {
                    PluginPackage.Kind.MANIFEST -> "manifest"
                    PluginPackage.Kind.MAIN -> "main"
                    PluginPackage.Kind.TEXT -> "text"
                    PluginPackage.Kind.BINARY -> "binary"
                },
                it.bytes
            )
        }
    }

    override fun readText(project: String, path: String): String? {
        val p = find(project) ?: return null
        val s = stored(p)
        val text = if (s != null) runCatching { PluginPackage.read(s, path) }.getOrNull() else null
        if (text != null) return text
        return if (path == mainName(p)) p.script else null
    }

    override fun log(project: String): List<String>? {
        if (find(project) == null) return null
        val lines = ScriptHost.exportLog(project).split("\n")
        // while the Studio tests the AI version, its lines come last (read_log shows the newest)
        val test = TestCopy.idOf(project)
        return if (ScriptHost.studioProject() == test) lines + ScriptHost.exportLog(test).split("\n") else lines
    }

    override fun saves(project: String): Map<String, String>? {
        val p = find(project) ?: return null
        val prefix = p.id + "/"
        val prefs = app.getSharedPreferences("plugin_saves", Context.MODE_PRIVATE)
        return prefs.all.filter { it.key.startsWith(prefix) }.entries.associate { it.key.removePrefix(prefix) to (it.value?.toString() ?: "") }
    }

    override fun isLua(project: String): Boolean? = find(project)?.let { it.scriptEngine == PluginScriptEngine.LUA }

    override fun syntax(source: String, lua: Boolean): String? {
        if (!NativeSyntax.available()) throw McpError("E_UNAVAILABLE", "The syntax checker could not be loaded on this phone.", "Check the script by pressing Save & Run in the Plugin Studio.")
        return SyntaxCheck.check(source, lua)?.toString()
    }
}

internal class AndroidStudioWriter(private val app: Context) : StudioWriter {
    init { SafeGraphics.init(app.filesDir) }

    private val snaps = PluginSnapshots(java.io.File(app.filesDir, "plugin_snapshots"))
    private fun find(id: String) = PluginRepository.plugins.firstOrNull { it.id == id && !it.builtIn }
    override fun allowed() = McpRuntime.writeOn
    override fun exists(project: String): Boolean = find(project) != null
    override fun size(project: String): Long = if (find(project) == null) 0L else PluginRepository.storedSize(app, project)
    override fun stored(project: String): String? = find(project)?.let { PluginRepository.exportSource(app, it)?.second }
    private fun install(project: String, text: String) {
        PluginRepository.importText(app, text, startOn = if (PluginRepository.isEnabled(project)) null else false).getOrThrow()
        StudioExternal.bump(project)   // beta 66: an open Studio reads the project again
    }
    override fun validate(stored: String) { PluginParser.parse(stored, false) }
    override fun notice(project: String, text: String) { GuardDesk.toast(app, text) }
    override fun save(project: String, old: String, new: String) { snaps.save(project, old); install(project, new) }
    override fun undo(project: String): Boolean {
        val last = snaps.list(project).firstOrNull() ?: return false
        install(project, last.file.readText())
        last.file.delete()
        return true
    }
    override fun setEnabled(project: String, on: Boolean) { PluginRepository.setEnabled(app, project, on) }
    override fun exportApk(project: String, name: String?, appId: String?, version: String?): String =
        ApkExport.toDownloads(app, project, name, appId, version)
}

/** 12.1.0 beta 78: presses Play and Stop in the docked Studio for the play_project and stop_project tools (see McpPlayTools.kt). */
internal class AndroidStudioPlayer : StudioPlayer {
    private var timer: java.util.concurrent.ScheduledExecutorService? = null

    private fun mainOrFail(what: String, block: () -> Unit) {
        if (!ScriptHost.runOnMain(2000L, block)) {
            throw McpError("E_FAILED", "The phone did not answer within 2 seconds ($what).", "Try again; if it keeps failing, copy the console and the log.")
        }
    }

    override fun openProject(): String? = if (ScriptHost.headlessProject() != null) null else ScriptHost.studioProject()?.let { TestCopy.realOf(it) }
    private fun testOpen(): Boolean = ScriptHost.studioProject()?.let { TestCopy.isOne(it) } == true
    override fun restartable(): Boolean = testOpen() && StudioRuntime.session && StudioRuntime.sessionId == StudioRuntime.autoSession
    override fun note(project: String): String = if (testOpen()) {
        " The user has Test open, so the Studio runs your workspace version. A change you write reaches it after about 3 seconds."
    } else ""
    override fun backgroundOn(): Boolean = McpRuntime.backgroundPlay
    override fun playHeadless(project: String): Int {
        var problem: String? = null
        mainOrFail("Play in the background") { problem = ScriptHost.headlessStart(project) }
        val why = problem
        if (why != null) throw McpError("E_UNAVAILABLE", why, "Check list_projects, set_enabled and the project's log, then try again.")
        PerfRecorder.mark("mcp play started (background)")
        return session()
    }
    override fun sceneVisible(): Boolean = StudioRuntime.sceneVisible
    override fun session(): Int = if (StudioRuntime.session) StudioRuntime.sessionId else 0
    override fun play(): Int {
        mainOrFail("Play") { ScriptHost.studioPlay() }
        PerfRecorder.mark("mcp play started")
        return session()
    }
    override fun stop() {
        mainOrFail("Stop") { if (ScriptHost.headlessProject() != null) ScriptHost.headlessStop() else ScriptHost.studioStop() }
        PerfRecorder.mark("mcp play stopped")
    }

    @Synchronized
    override fun later(ms: Long, r: () -> Unit): () -> Unit {
        val t = timer ?: java.util.concurrent.Executors.newSingleThreadScheduledExecutor { run ->
            Thread(run, "mcp-play").also { it.isDaemon = true }
        }.also { timer = it }
        val f = t.schedule({
            try { r() } catch (e: Throwable) {
                McpRuntime.console.problem("play_project", "time limit", "E_FAILED", e.toString(), "Press Stop in the Studio.")
            }
        }, ms, java.util.concurrent.TimeUnit.MILLISECONDS)
        return { f.cancel(false) }
    }

    override fun log(project: String, text: String) = ScriptHost.log(project, text)
    override fun nowMs(): Long = android.os.SystemClock.elapsedRealtime()

    @Synchronized fun close() { timer?.shutdownNow(); timer = null }
}

/**
 * 12.2.0 beta 30: what read_perf needs from the phone (see McpPerfTools.kt): the diagnostic report that "Share diagnostic report" sends, and one
 * line that says whether Collect timings is on and whether a game screen is open. The report is built on the thread of the call; it reads
 * numbers that were already collected, so it does not slow the game.
 */
internal class AndroidDiagSource(private val app: Context) : McpDiagSource {
    override fun report(): String? = try { Diag.report(app) } catch (e: Throwable) { null }

    /** 12.2.0 beta 78: starts the live monitor (it samples for 10 minutes after each ask) and answers with its numbers. */
    override fun monitor(seconds: Int): String = try {
        val wasRunning = LiveMonitor.running()
        LiveMonitor.keepAlive(app, 10)
        val have = LiveMonitor.history(seconds).size
        val intro = if (have >= 5) "" else "# The monitor " + (if (wasRunning) "has only $have samples so far" else "was started by this call") +
            ". It samples once a second for 10 minutes after each read. Let the game run on the phone for 30 seconds, then read monitor again.\n"
        intro + LiveMonitor.summaryText(seconds) + (if (have >= 5) "\n\n" + LiveMonitor.timelineText(minOf(seconds, 60)) else "")
    } catch (e: Throwable) {
        ""
    }

    override fun state(): String = try {
        BetaPrefs.init(app)
        "Collect timings: " + (if (Diag.timing) "on" else "off (many report lines stay empty)") + ", game screen: " + (if (GameHost.attached) "open" else "closed") + "."
    } catch (e: Throwable) {
        ""
    }
}

/** 12.2.0 beta 28: the manuals that read_docs serves are files in the app's assets (assets/docs/). They are read once and kept. */
internal class AndroidDocSource(private val app: Context) : McpDocSource {
    private val cache = HashMap<String, String>()

    @Synchronized
    override fun read(name: String): String? {
        cache[name]?.let { return it }
        val file = McpManuals.FILES[name] ?: return null
        val text = try {
            app.assets.open("docs/$file").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            return null
        }
        cache[name] = text
        return text
    }

    override fun names(): List<String> = McpManuals.KEYS.filter { read(it) != null }
}

/** 12.2.0 beta 25: the team slots are saved in the same device-only file as the token. */
internal class PrefsTeamStore(c: Context) : TeamStore {
    private val prefs = c.applicationContext.getSharedPreferences("pocketlight_mcp", Context.MODE_PRIVATE)
    override fun read(): String? = prefs.getString("team", null)
    override fun write(text: String) { prefs.edit().putString("team", text).apply() }
}

internal object McpRuntime {
    /** Not saved: writing is off again after the app restarts. */
    var writeOn by mutableStateOf(false)

    /** 12.2.0 beta 28: saved. The user lets play_project run a project with no Studio open (see McpPlayTools.kt). Off by default; play_project still needs Write. */
    var backgroundPlay by mutableStateOf(false)
        private set

    fun loadBackgroundPlay(c: Context) { backgroundPlay = prefs(c).getBoolean("bgPlay", false) }

    fun setBackgroundPlay(c: Context, value: Boolean) {
        prefs(c).edit().putBoolean("bgPlay", value).apply()
        backgroundPlay = value
        // switching it off ends a run that has no Studio: nothing may keep playing that the switch no longer allows
        if (!value && ScriptHost.headlessProject() != null) {
            try { play?.shutdown("background play was switched off") } catch (e: Exception) { console.problem("play_project", "background", "E_FAILED", e.toString(), "Press Stop in the Studio.") }
        }
    }

    private const val PREFS = "pocketlight_mcp"
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"

    /** The one console of the app: the MCP page and the read_console tool show it. */
    val console = McpConsole()

    /** True while the server is listening. */
    var on by mutableStateOf(false)
        private set

    /** The port it listens on, 0 while it is off. */
    var port by mutableStateOf(0)
        private set

    /** The address it really listens on ("127.0.0.1"), or empty while it is off. */
    var address by mutableStateOf("")
        private set

    /** "ok" or why the check that connects to the server's own address failed; null before it ran or while it is off. */
    val selfCheck: String? get() = server?.selfCheckResult

    /** Why it could not start, or null. */
    var error by mutableStateOf<String?>(null)
        private set

    /** Bumped when the token changes, so the page redraws the link. */
    var tokenRevision by mutableStateOf(0)
        private set

    /** "" while the public link is off, else the McpRelay state. */
    var relayState by mutableStateOf("")
        private set
    private var relay: McpRelay? = null
    private var dispatcher: McpDispatcher? = null
    private var play: McpPlay? = null
    private var player: AndroidStudioPlayer? = null
    private var toolbox: McpToolbox? = null
    private val slotDispatchers = HashMap<String, McpDispatcher>()
    private val slotRelays = HashMap<String, McpRelay>()

    fun relayWanted(c: Context): Boolean = prefs(c).getBoolean("relay", false)

    fun publicLink(c: Context): String = "https://${McpRelay.HOST}/${token(c)}/mcp"

    @Synchronized fun setRelay(c: Context, enabled: Boolean) {
        prefs(c).edit().putBoolean("relay", enabled).apply()
        restartRelay(c)
    }

    private fun stopRelay() {
        relay?.stop()
        relay = null
        for (r in slotRelays.values) r.stop()
        slotRelays.clear()
        relayState = ""
    }

    /** 12.2.0 beta 25: loads the saved team slots (also while the server is off, so the page can show them). */
    fun attachTeam(c: Context) { McpTeam.attach(PrefsTeamStore(c)) }

    /** The page calls this after a slot was made, removed or got a new token: the public links of the slots follow. */
    @Synchronized fun teamChanged(c: Context) { restartRelay(c) }

    fun slotLink(slot: McpSlotInfo): String = "http://127.0.0.1:${if (port > 0) port else McpServer.DEFAULT_PORT}/${slot.token}/mcp"

    fun slotPublicLink(slot: McpSlotInfo): String = "https://${McpRelay.HOST}/${slot.token}/mcp"

    @Synchronized private fun dispatcherOfSlot(id: String): McpDispatcher? {
        val tb = toolbox ?: return null
        return slotDispatchers.getOrPut(id) { McpDispatcher(tb, console, id) { BuildConfig.VERSION_NAME } }
    }

    private fun slotDispatcherFor(token: String): McpDispatcher? = McpTeam.slotIdByToken(token)?.let { dispatcherOfSlot(it) }

    private fun restartRelay(c: Context) {
        stopRelay()
        val d = dispatcher ?: return
        if (relayWanted(c)) {
            relay = McpRelay(d, console, token(c)) { relayState = it }.also { it.start() }
            // each slot gets its own connection under its own token, so the relay (which routes by token) needs no change
            for (s in McpTeam.all()) {
                val sd = dispatcherOfSlot(s.id) ?: continue
                slotRelays[s.id] = McpRelay(sd, console, s.token) {}.also { it.start() }
            }
        }
    }

    @Volatile private var tokenValue: String = ""
    private var server: McpServer? = null

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Every tool the server can offer, for the switches on the MCP page (the server does not have to be on). */
    fun catalog(c: Context): List<McpTool> {
        val app = c.applicationContext
        return McpToolbox(
            AndroidStudioCommands(app), console, AndroidStudioWriter(app), McpPlay(AndroidStudioPlayer()), AndroidPocketKeyMods(app),
            AndroidDocSource(app), AndroidDiagSource(app), AndroidThemeStore(app)
        ).tools
    }

    fun toolsOff(c: Context): Set<String> = prefs(c).getStringSet("tools_off", emptySet())?.toSet() ?: emptySet()

    fun setToolsOff(c: Context, off: Set<String>) {
        McpSwitches.off = off
        prefs(c).edit().putStringSet("tools_off", off).apply()
    }

    fun wanted(c: Context): Boolean = prefs(c).getBoolean("on", false)

    fun token(c: Context): String {
        if (tokenValue.isEmpty()) {
            val saved = prefs(c).getString("token", null)
            tokenValue = if (saved != null && saved.length >= 32) saved else make().also { prefs(c).edit().putString("token", it).apply() }
        }
        return tokenValue
    }

    /** A new token: the old link stops working at once, also while the server runs. */
    fun newToken(c: Context): String {
        writeOn = false
        val t = make()
        prefs(c).edit().putString("token", t).apply()
        tokenValue = t
        tokenRevision++
        synchronized(this) { restartRelay(c) }
        console.info("server", "new token", "the old link no longer works")
        return t
    }

    fun link(c: Context): String = "http://127.0.0.1:${if (port > 0) port else McpServer.DEFAULT_PORT}/${token(c)}/mcp"

    @Synchronized fun setOn(c: Context, enabled: Boolean) {
        prefs(c).edit().putBoolean("on", enabled).apply()
        if (enabled) start(c) else stop("the switch was turned off")
    }

    @Synchronized fun startIfEnabled(c: Context) {
        if (wanted(c) && server == null) start(c)
    }

    private fun start(c: Context) {
        if (server != null) return
        val app = c.applicationContext
        token(app)
        McpTeam.attach(PrefsTeamStore(app))
        loadBackgroundPlay(app)
        val androidPlayer = AndroidStudioPlayer()
        val mcpPlay = McpPlay(androidPlayer)
        val spaces = GuardDesk.workspaces(app)
        val toolbox = McpToolbox(WorkspaceCommands(AndroidStudioCommands(app), spaces), console, WorkspaceWriter(AndroidStudioWriter(app), spaces), mcpPlay, AndroidPocketKeyMods(app), AndroidDocSource(app), AndroidDiagSource(app), AndroidThemeStore(app))
        McpSwitches.off = toolsOff(app)
        val dispatcher = McpDispatcher(toolbox, console) { BuildConfig.VERSION_NAME }
        val s = McpServer(dispatcher, console, { tokenValue }, slotFor = { given -> slotDispatcherFor(given) })
        try {
            port = s.start(McpServer.DEFAULT_PORT)
            address = s.address
            server = s
            on = true
            error = null
            this.dispatcher = dispatcher
            this.toolbox = toolbox
            this.play = mcpPlay
            this.player = androidPlayer
            restartRelay(app)
        } catch (e: Exception) {
            on = false
            port = 0
            error = "Could not start: no free port from ${McpServer.DEFAULT_PORT} to ${McpServer.DEFAULT_PORT + 19}."
            console.problem("server", "start", "E_FAILED", e.toString(), "Close the app that uses the port, then switch MCP off and on again.")
        }
    }

    private fun stop(reason: String) {
        writeOn = false
        // a run that MCP started ends with MCP (its Stop is pressed here, and the run's log says why)
        try { play?.shutdown("MCP was switched off") } catch (e: Exception) { console.problem("server", "stop", "E_FAILED", e.toString(), "Press Stop in the Studio.") }
        play = null
        player?.close()
        player = null
        stopRelay()
        dispatcher = null
        toolbox = null
        slotDispatchers.clear()
        server?.stop(reason)
        server = null
        on = false
        port = 0
        address = ""
    }

    private fun make(): String {
        val r = SecureRandom()
        return buildString { repeat(40) { append(ALPHABET[r.nextInt(ALPHABET.length)]) } }
    }
}
