package com.expressive.keyboard

import org.json.JSONObject

/*
 * 12.2.0 beta 84, PocketLight MCP: game_screenshot.
 *
 * An AI that plays a game with play_project cannot see it. game_screenshot answers with a picture of the game screen: the shots that
 * play_project asked for with capture, or one taken right now (now true) of the game that is on screen, also while the user plays in the Studio.
 * The picture is a PNG in an MCP image block after the text (the same way mesh_render sends one). Only the game's own GL surface is read.
 * It changes nothing, so it needs no Write switch.
 *
 * No Android classes here, so it is unit-tested on a plain JVM. The GL side is in GlLayer.kt and ScreenGrab.kt.
 */
fun mcpScreenTools(): List<McpTool> {
    fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    fun answer(r: ScreenGrab.Round): String {
        if (r.shots.isEmpty()) {
            val why = r.problem ?: if (r.waiting) "A screenshot is still due, but no frame of the game has been drawn yet." else "No screenshot has been taken."
            return "$why Start a run with play_project and capture (for example [1, 3, 5]) with the Studio's Scene tab on screen, or send now true while the game is on screen."
        }
        val sb = StringBuilder()
        val sheet = ScreenGrab.sheet(r.shots)
        sb.append("${r.shots.size} screenshot(s) of the game screen in one picture, ${sheet.second} x ${sheet.third} pixels, read left to right, top to bottom. Seconds from the start of the run: ")
        sb.append(r.shots.joinToString(", ") { ScreenGrab.f1(it.t) })
        sb.append(".")
        if (r.waiting) sb.append(" More are still due: call game_screenshot again with wait_seconds.")
        val problem = r.problem
        if (problem != null) sb.append(" Problem: ").append(problem)
        sb.append("\n[[image:image/png;base64,")
        sb.append(java.util.Base64.getEncoder().encodeToString(MeshRead.png(sheet.first, sheet.second, sheet.third)))
        sb.append("]]")
        return sb.toString()
    }

    val shot = McpTool(
        "game_screenshot", "See the game screen",
        "Gives you eyes on the running game: a picture of the game screen. It returns the screenshots that play_project took (capture), or takes one now of the game that is on screen (now true), also while the user plays in the Studio. Needs no Write switch.",
        """{"type":"object","properties":{"project":{"type":"string","description":"Optional project id. Only that project's game is read."},"now":{"type":"boolean","description":"Take one screenshot as soon as the next frame is drawn."},"wait_seconds":{"type":"integer","description":"Wait up to this many seconds (0 to 30) for shots that are still due. Default 0, or 4 with now."}}}""",
        "Two ways to use it. 1) Call play_project with capture, for example [1, 3, 5], then call game_screenshot with wait_seconds 6: it waits until the last shot is taken and answers with all of them in one picture, read left to right and top to bottom, with the second of each shot. " +
            "2) Send now true while a game is on the screen (the Studio's Scene tab, or the game screen) and you get a picture of what the user sees. With no arguments it gives the shots of the last round again.\n\n" +
            "Use it to check what Lua does and the mesh tools cannot show: a suspension, scrolling tracks, a recoil, the camera, the effects. Each shot is shrunk so that its longest side is at most 400 pixels and at most 12 shots are kept. " +
            "Only the game's own GL surface is read, never the rest of the phone's screen. A run in the background draws nothing, so there is nothing to see. " +
            "If no frame is drawn in time the answer says so: put the Studio on its Scene tab and try again.\n\n" +
            "Example: `{\"name\":\"game_screenshot\",\"arguments\":{\"now\":true}}`.",
        readOnly = true
    ) { a ->
        val project = (a.opt("project") as? String).orEmpty().trim()
        val now = a.optBoolean("now", false)
        val wait = if (!a.has("wait_seconds") || a.isNull("wait_seconds")) -1 else a.optInt("wait_seconds", -2)
        if (wait < -1 || wait > ScreenGrab.MAX_WAIT_SECONDS) bad("wait_seconds must be 0 to ${ScreenGrab.MAX_WAIT_SECONDS}.", "Send a whole number of seconds.")
        if (now) ScreenGrab.grabNow(project)
        val waitMs = (if (wait >= 0) wait else if (now) 4 else 0) * 1000L
        val until = System.currentTimeMillis() + waitMs
        var r = ScreenGrab.round()
        while (r.waiting && System.currentTimeMillis() < until) {
            Thread.sleep(100)
            r = ScreenGrab.round()
        }
        answer(r)
    }
    return listOf(shot)
}
