package com.expressive.keyboard

import java.util.Locale

/*
 * 12.1.0 beta 78, PocketLight MCP: play_project and stop_project.
 *
 * An AI assistant can press Play in the docked Studio, let the game run for a short time (30 seconds at most) and read the project's log
 * with read_log. The run always ends by itself: Stop is pressed for it when the time is up.
 *
 *  - The Studio must already be open on that project with its Scene tab on screen. That is where a game runs (the Studio sends the frame
 *    events and opens the game's screen), so there is nothing to Play without it.
 *  - 12.2.0 beta 28: unless the user switched on "Play in the background" (MCP page). Then, with no Studio open, play_project runs the project
 *    with no screen at all: the phone sends its frame events itself (see ScriptHost.headlessStart). The scripts, timers, physics, sound and
 *    log run as in the Studio; nothing is drawn, because there is no GL surface. The project must be on (set_enabled). The 30 s limit and
 *    the rules below stay the same. A Studio that the user opens during the run takes over and ends it.
 *  - play_project needs the Write switch (it runs the project's script, with its sound and vibration). stop_project does not: ending a run
 *    is always allowed, also after Write was switched off.
 *  - MCP only ends a run it started. A Play that the user pressed in the Studio is never stopped by a tool, and the time limit never
 *    touches it: the run is told apart by a session number that the Studio raises on every new Play.
 *  - Log lines: the project's own log gets "mcp: play requested", "mcp: play started" and "mcp: play stopped (why) after N s", so read_log
 *    shows where the run began and ended. The MCP console shows the calls as for every tool.
 *
 * No Android classes here, so it is unit-tested on a plain JVM. [AndroidStudioPlayer] (McpRuntime.kt) is the real [StudioPlayer].
 */

/** What a tool needs from the docked Studio. */
interface StudioPlayer {
    /** The project the docked Studio has open right now, or null when no Studio is on screen. */
    fun openProject(): String?

    /** True while the Studio's Scene tab is on screen (a game runs only there). */
    fun sceneVisible(): Boolean

    /** The number of the play session that is running (started in the Studio or over MCP), or 0 when none. */
    fun session(): Int

    /** Presses Play and returns the number of the new session. Throws [McpError] when the phone does not answer. */
    fun play(): Int

    /** Presses Stop (back to edit mode). */
    fun stop()

    /** True when the running session is one a test copy started by itself, so play_project may start it again. */
    fun restartable(): Boolean = false

    /** What to add to play_project's answer about the project on screen. */
    fun note(project: String): String = ""

    /** 12.2.0 beta 28: true when the user switched on "Play in the background" on the MCP page. */
    fun backgroundOn(): Boolean = false

    /**
     * 12.2.0 beta 28: plays [project] with no Studio on screen and returns the number of the new session. Used only when [openProject] is null and
     * [backgroundOn] is true. Throws [McpError] when the project is not running or the phone does not answer. [stop] ends it.
     */
    fun playHeadless(project: String): Int = throw McpError("E_UNAVAILABLE", "This phone cannot play in the background from here.", "Update the app.")

    /** Calls [r] once, after [ms] milliseconds, on another thread. The returned function cancels it. */
    fun later(ms: Long, r: () -> Unit): () -> Unit

    /** Writes a line into the project's own log. */
    fun log(project: String, text: String)

    /** A clock in milliseconds that only goes forward. */
    fun nowMs(): Long
}

/** Used where there is no Studio to drive (tests of other tools, a toolbox without a phone). */
object NoStudioPlayer : StudioPlayer {
    override fun openProject(): String? = null
    override fun sceneVisible() = false
    override fun session() = 0
    override fun play(): Int = throw McpError("E_UNAVAILABLE", "This phone cannot press Play from here.", "Update the app.")
    override fun stop() {}
    override fun later(ms: Long, r: () -> Unit): () -> Unit = {}
    override fun log(project: String, text: String) {}
    override fun nowMs() = 0L
}

/** The one run that MCP can have going. Thread-safe: tool calls, the time limit and the MCP switch all come from different threads. */
class McpPlay(private val p: StudioPlayer) {
    companion object {
        const val MAX_SECONDS = 30
    }

    private class Run(val project: String, val session: Int, val startedAt: Long, val endsAt: Long, val cancel: () -> Unit)

    private var run: Run? = null

    private fun secs(ms: Long) = String.format(Locale.US, "%.1f", ms / 1000.0)

    /** A run whose session is gone (the user pressed Stop or closed the Studio): write the note and forget it. */
    private fun dropStale() {
        val r = run ?: return
        if (p.session() == r.session) return
        r.cancel()
        run = null
        p.log(r.project, "mcp: play ended after ${secs(p.nowMs() - r.startedAt)} s (stopped in the Studio)")
    }

    @Synchronized
    fun start(project: String, seconds: Int): String {
        dropStale()
        val open = p.openProject()
        // 12.2.0 beta 28: with the background switch on and no Studio open, the project is played with no screen at all
        val background = open == null && p.backgroundOn()
        if (!background) {
            if (open == null) throw McpError(
                "E_NOT_OPEN", "The Studio is not open on a project.",
                "On the phone: PocketLight, Open Studio, Edit in Studio on $project, and leave the Scene tab on screen. Then call play_project again. " +
                    "Or ask the user to switch on \"Play in the background\" on the AI (MCP) page: then no Studio is needed."
            )
            if (open != project) throw McpError(
                "E_NOT_OPEN", "The Studio has \"$open\" open, not \"$project\".",
                "Open $project in the Studio, or send project \"$open\"."
            )
            if (!p.sceneVisible()) throw McpError(
                "E_NOT_OPEN", "The Studio is open, but its Scene tab is not on screen, and a game runs only there.",
                "Tap the Scene tab on the phone and call play_project again."
            )
        }
        if (run == null && p.session() != 0 && p.restartable()) p.stop()
        if (p.session() != 0) {
            val mine = run
            if (mine != null) {
                val left = maxOf(1L, (mine.endsAt - p.nowMs() + 999) / 1000)
                throw McpError("E_BUSY", "${mine.project} is already playing (started over MCP, about $left s left).", "Call stop_project to end it now, or wait for it.")
            }
            throw McpError("E_BUSY", "A play session that was started in the Studio is running.", "Press Stop in the Studio first. A tool never ends a session you started yourself.")
        }
        p.log(project, "mcp: play requested ($seconds s limit" + (if (background) ", in the background" else "") + ")")
        val id = if (background) p.playHeadless(project) else p.play()
        val started = p.nowMs()
        val cancel = p.later(seconds * 1000L) { timeUp(id, seconds) }
        run = Run(project, id, started, started + seconds * 1000L, cancel)
        p.log(project, "mcp: play started" + (if (background) " in the background" else "") + ", it stops by itself after $seconds s")
        return "Playing $project" + (if (background) " in the background (no Studio needed)" else "") + " for up to $seconds s. It stops by itself; stop_project ends it sooner. " +
            "Read what happened with read_log (lines that start with \"mcp:\" mark the start and the end of the run), " +
            "and read the log again after a few seconds to see the game move." +
            (if (background) " Nothing is drawn in the background: have the script kb.log what you want to check, then read_log." else p.note(project))
    }

    private fun timeUp(session: Int, seconds: Int) {
        synchronized(this) {
            val r = run ?: return
            if (r.session != session) return
            end(r, "the $seconds s limit")
        }
    }

    /** Ends [r]: presses Stop only if its session is still the one running, and writes the note. */
    private fun end(r: Run, why: String): Boolean {
        r.cancel()
        run = null
        val still = p.session() == r.session
        if (still) p.stop()
        p.log(r.project, "mcp: play stopped ($why) after ${secs(p.nowMs() - r.startedAt)} s" + if (still) "" else ", the session had already ended")
        return still
    }

    /** stop_project. Never touches a session that MCP did not start. */
    @Synchronized
    fun stop(): String {
        dropStale()
        val r = run
        if (r == null) return if (p.session() != 0) {
            "Nothing was started over MCP. A play session that you started in the Studio is running; stop_project leaves it alone."
        } else {
            "Nothing is playing."
        }
        end(r, "stop_project")
        return "Stopped ${r.project} after ${secs(p.nowMs() - r.startedAt)} s. The Studio is back in edit mode. Read the log with read_log."
    }

    /** The MCP switch was turned off: end a run that MCP started. */
    @Synchronized
    fun shutdown(why: String) {
        val r = run ?: return
        end(r, why)
    }

    /** For the tests and the status line: the project that MCP is playing, or null. */
    @Synchronized
    fun playing(): String? {
        dropStale()
        return run?.project
    }
}

fun mcpPlayTools(w: StudioWriter, play: McpPlay): List<McpTool> {
    fun fail(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    val playProject = McpTool(
        "play_project", "Play a project for up to 30 seconds",
        "Presses Play in the Studio for a project and lets it run for up to ${McpPlay.MAX_SECONDS} seconds, then presses Stop by itself. The Studio must be open on that project with its Scene tab on screen, unless the user switched on Play in the background (MCP page). Needs the Write switch on the phone.",
        """{"type":"object","properties":{"project":{"type":"string","description":"The project id from list_projects. The Studio must have it open, unless Play in the background is on."},"seconds":{"type":"integer","description":"How long to let it run, 1 to 30. Default 30."},"capture":{"type":"array","items":{"type":"number"},"description":"Seconds into the run at which to take a screenshot of the game screen, for example [1, 3, 5] (up to 12). Read them with game_screenshot. Needs the Studio's Scene tab on screen: a background run draws nothing."}},"required":["project"]}""",
        "Use it to try a project the way a player would, then read what happened with `read_log` (and `scene_objects` for where things are). " +
            "The answer comes back at once; the game keeps running on the phone until the time is up or you call `stop_project`. " +
            "Before Play the Studio is in edit mode: the game stands still and is silent. Play starts it again from its edit state, with its timers, sound and vibration, exactly as the Play button does.\n\n" +
            "Rules: the user has to have the project open in the Studio (PocketLight, Open Studio, Edit in Studio) with the Scene tab on screen, because a game only runs there. " +
            "The one exception is the switch Play in the background on the AI (MCP) page (off by default): with it on and no Studio open, the project is played with no screen at all, so you can play and stop without the user in the scene. " +
            "The project must be on (`set_enabled`); nothing is drawn, so make the script `kb.log` what you want to check and use `read_log` (`scene_objects` reads the scene file, not the running game). If the user opens the Studio during a background run, the Studio takes over and the run ends. " +
            "A Play that the user pressed in the Studio is never ended by a tool (`E_BUSY`). The limit is 30 seconds for every run, so ask for fewer seconds when a short look is enough.\n\n" +
            "Log lines in the project's own log: `mcp: play requested (N s limit)`, `mcp: play started, it stops by itself after N s` (a background run says `in the background` in both) and `mcp: play stopped (why) after N s`. " +
            "The why is `the N s limit`, `stop_project`, or the MCP switch being turned off; if the user pressed Stop in the Studio first the note says `stopped in the Studio`.\n\n" +
            "Example: `{\"name\":\"play_project\",\"arguments\":{\"project\":\"my.game\",\"seconds\":20}}`, wait about 20 seconds, then `read_log` with `project` `my.game`.\n\n" +
            "Screenshots: send capture, for example [1, 3, 5], to have the game screen photographed at those seconds of the run (up to 12 shots), then call game_screenshot with wait_seconds to see them in one picture. It needs the Studio's Scene tab on screen, because a game is drawn only there; a background run draws nothing, so capture is ignored there and the answer says so.",
        readOnly = false
    ) { a ->
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
        val project = (a.opt("project") as? String)?.takeIf { it.isNotBlank() } ?: fail("Missing text argument \"project\".", "Send the project id from list_projects.")
        val seconds = if (!a.has("seconds") || a.isNull("seconds")) McpPlay.MAX_SECONDS else {
            val v = a.get("seconds")
            val n = when (v) {
                is Int -> v.toLong()
                is Long -> v
                is Double -> if (v == Math.rint(v)) v.toLong() else null
                else -> null
            } ?: fail("Argument \"seconds\" must be a whole number.", "Send a number from 1 to ${McpPlay.MAX_SECONDS}.")
            if (n < 1 || n > McpPlay.MAX_SECONDS) fail("Argument \"seconds\" must be from 1 to ${McpPlay.MAX_SECONDS} (got $n).", "A run is never longer than ${McpPlay.MAX_SECONDS} seconds.")
            n.toInt()
        }
        val capture: List<Float> = a.optJSONArray("capture")?.let { arr ->
            if (arr.length() > ScreenGrab.MAX_SHOTS) fail("Argument \"capture\" holds more than ${ScreenGrab.MAX_SHOTS} times.", "Send up to ${ScreenGrab.MAX_SHOTS} seconds, for example [1, 3, 5].")
            (0 until arr.length()).map { i ->
                val v = (arr.opt(i) as? Number)?.toDouble()?.takeIf { it.isFinite() && it >= 0.0 && it <= seconds }
                    ?: fail("Argument \"capture\" must hold seconds from 0 to $seconds (the length of the run).", "For example \"capture\": [1, 3, 5].")
                v.toFloat()
            }
        } ?: emptyList()
        val started = play.start(project, seconds)
        if (capture.isEmpty()) {
            started
        } else if (started.contains("in the background")) {
            started + " No screenshots: nothing is drawn in a background run."
        } else {
            ScreenGrab.arm(project, capture)
            started + " Screenshots are set for second " + capture.joinToString(", ") { ScreenGrab.f1(it) } + ": call game_screenshot with wait_seconds to see them."
        }
    }

    val stopProject = McpTool(
        "stop_project", "Stop a run that play_project started",
        "Presses Stop in the Studio for a run that play_project started, and says what is playing. Does not need the Write switch.",
        """{"type":"object","properties":{}}""",
        "Use it to end a `play_project` run before its time is up, or to find out whether one is still going: it answers `Nothing is playing.` when there is none. " +
            "It never ends a Play that the user pressed in the Studio; it says so instead. It is always allowed, also after Write was switched off, because ending a run is the safe direction.\n\n" +
            "Example: `{\"name\":\"stop_project\",\"arguments\":{}}`. The run's own log gets `mcp: play stopped (stop_project) after N s`.",
        readOnly = false
    ) { _ -> play.stop() }

    return listOf(playProject, stopProject)
}
