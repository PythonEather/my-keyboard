package com.expressive.keyboard

import org.json.JSONObject
import java.util.Locale

/*
 * 12.2.0 beta 30, PocketLight MCP: read_perf, perf_objects and mark_perf.
 *
 * An AI that plays a game over MCP cannot see the screen, so it cannot tell whether the game is slow. These three tools give it the numbers:
 * [PerfRecorder] (the flight recorder of the 3D layers, always on) answers read_perf with a verdict that names the bottleneck, the worst frames
 * and a timeline; ObjectProfile answers perf_objects with the cost of each 3D object; mark_perf writes a note on the timeline and can empty the
 * recorder. read_perf can also return the whole diagnostic report (what "Share diagnostic report" sends), which is why [McpDiagSource] exists:
 * building that report needs the phone.
 *
 * None of them changes a project, so none needs the Write switch, and a team slot may call all of them.
 *
 * No Android classes here, so it is unit-tested on a plain JVM. [AndroidDiagSource] (McpRuntime.kt) is the real [McpDiagSource].
 */

/** What read_perf needs from the phone. */
interface McpDiagSource {
    /** The whole diagnostic report text (what Share diagnostic report sends), or null when it cannot be built. */
    fun report(): String?

    /** One short line for the top of an answer: whether Collect timings is on and whether a game screen is open. */
    fun state(): String

    /**
     * 12.2.0 beta 78: the live monitor (CPU load, core clocks, heat, GPU load where the phone gives it, memory, busiest threads) for the last
     * [seconds] seconds. Asking starts the monitor and keeps it sampling for 10 minutes. Empty when the phone has no monitor.
     */
    fun monitor(seconds: Int): String = ""
}

/** Used where there is no app (a toolbox in a test). */
object NoDiagSource : McpDiagSource {
    override fun report(): String? = null
    override fun state(): String = ""
}

private const val REPORT_PART = 24_000
private val PERF_VIEWS = setOf("verdict", "layers", "worst", "timeline", "ticks", "all", "report", "monitor")

fun mcpPerfTools(diag: McpDiagSource): List<McpTool> {
    fun fail(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    fun text(a: JSONObject, key: String): String? = (a.opt(key) as? String)?.trim()?.takeIf { it.isNotEmpty() }

    fun whole(a: JSONObject, key: String, def: Int, min: Int, max: Int): Int {
        if (!a.has(key) || a.isNull(key)) return def
        val v = a.get(key)
        val n = when (v) {
            is Int -> v.toLong()
            is Long -> v
            is Double -> if (v == Math.rint(v)) v.toLong() else null
            else -> null
        } ?: fail("Argument \"$key\" must be a whole number.", "Send \"$key\" as a number such as $def.")
        if (n < min || n > max) fail("Argument \"$key\" must be from $min to $max (got $n).", "Send a number from $min to $max.")
        return n.toInt()
    }

    val readPerf = McpTool(
        "read_perf", "Read the performance recorder",
        "Reads what the 3D layers recorded while a game ran on the phone: a verdict that names the bottleneck (GPU, scene preparation, draw calls or the script), where the GL thread's time went, the worst frames with a cause each, a timeline with one row per second, how often the game's script ticks and how long a tick takes, or the whole diagnostic report. The recorder is always on and needs no Write switch.",
        """{"type":"object","properties":{"view":{"type":"string","enum":["verdict","layers","worst","timeline","ticks","all","report","monitor"],"description":"What to read: verdict (default), layers, worst, timeline, ticks (how often the script ticks, what a tick costs and the ticker's step), all (verdict, layers, worst and the last 20 seconds) report (the whole diagnostic report, in parts) or monitor (CPU load, core clocks, heat, GPU load where the phone gives it, memory and the busiest threads of the app, once a second)."},"layer":{"type":"string","description":"One 3D layer, for example world. Default: the layer that costs the most."},"seconds":{"type":"integer","description":"For timeline, ticks and monitor: how many of the newest seconds, 5 to 300. Default 30."},"offset":{"type":"integer","description":"For report: where to continue a long report, from the continues line of the last answer. Default 0."}},"additionalProperties":false}""",
        "Use it when a game is slow, or when you cannot tell whether it is. You play blind, and this is how you see. The recorder fills while a 3D game draws on the phone (the game screen, or the Studio's Scene tab) and nothing has to be switched on. A run that `play_project` makes in the background draws nothing, so it leaves nothing to read.\n\nStart with `verdict`. It says in plain words whether the GL thread is the limit or is waiting, and which part is the bottleneck: the GPU (the buffer swap waits), CPU scene preparation (too many objects), draw calls, or the script (the loop has nothing new to draw). Then `layers` shows where each millisecond of the draw went (scene, collect, sort and groups, snapshot, swap), `worst` lists the slowest frames with a cause each (and says when the garbage collector ran in that second), and `timeline` gives one row per second with fps, frame and draw times, objects, resolution, heat, heap and collections, so you see when it got bad. `ticks` is about the script and not the GL thread: how many times a second the game's script ticks, what a tick costs (the kb.scene call and the rest of the script apart), the step the ticker chose (it holds a game to 15 ticks a second when a tick is expensive), the objects per kb.scene call and the allocation per second. The verdict adds the same lines at its end, so read `ticks` when the verdict says the script. `report` returns the whole diagnostic report that Share diagnostic report sends, in parts of about 24,000 characters; the answer ends with the offset to continue from. Many lines of that report fill only while Collect timings is on (Diagnostics page), and the answer says whether it is.\n\nEvery answer starts with a memory line: the memory budget of one plugin on this phone (an eighth of its RAM, between 128 MB and 1 GB), how much each plugin holds and how close that is to the stop (from 80% it says close to the limit), and a STOPPED for memory note for a plugin that reached 95%, which is stopped and switched off. The report view has a Plugin memory block with the numbers by kind (scene objects, models on the GPU, pictures on the GPU, Lua heap). Only those are counted, so the real use is a little higher: slow down when the line says close to the limit, and send fewer objects or smaller pictures.\n\nTo measure one thing: `mark_perf` with `reset` true, let the game run for 30 seconds with the camera moving, then `read_perf`. Compare two runs only with the same resolution setting. A gap of 100 ms or more after idle passes is a still scene with nothing to draw, so it is counted apart and never as a slow frame.\n\n`monitor` is about the phone and not the game: total CPU load (or only this app's when the phone hides the rest), the clock of every core against its hardware maximum (a clock far under the maximum under load is throttling), the thermal status, the GPU load where the phone has a readable file for it (it says when it has none), the memory of the app and of the phone, and the busiest threads of the app. Reading it starts the monitor, which then samples once a second for 10 minutes, so the first read after a long pause holds only a few seconds: call `mark_perf`, let the game run for 30 seconds, then read `monitor` and `verdict` together to tell a GPU limit from heat or a busy thread.\n\nExamples: `{\"name\":\"read_perf\",\"arguments\":{}}`, `{\"name\":\"read_perf\",\"arguments\":{\"view\":\"timeline\",\"seconds\":60}}` and `{\"name\":\"read_perf\",\"arguments\":{\"view\":\"report\"}}`.\n\nErrors: `E_ARGS` for an unknown view, `E_UNAVAILABLE` when the report or the monitor cannot be built."
    ) { a ->
        val view = (text(a, "view") ?: "verdict").lowercase()
        if (view !in PERF_VIEWS) fail("Unknown view \"$view\".", "Send verdict, layers, worst, timeline, ticks, all, report or monitor.")
        val layer = text(a, "layer")
        val seconds = whole(a, "seconds", 30, 5, PerfRecorder.MAX_SECONDS)
        val offset = whole(a, "offset", 0, 0, 100_000_000)
        val state = diag.state()
        val head = "# " + PerfRecorder.statusLine() + (if (state.isEmpty()) "" else " $state") + "\n" + "# " + PluginMemory.statusLine() + "\n"
        val marks = PerfRecorder.marksText()
        if (view == "report") {
            val full = diag.report() ?: throw McpError("E_UNAVAILABLE", "The diagnostic report cannot be built on this phone.", "Ask the user to open the Diagnostics page and use Share diagnostic report.")
            if (offset > full.length) fail("offset $offset is past the end (the report has ${full.length} characters).", "Send an offset from 0 to ${full.length}.")
            val stop = minOf(full.length, offset + REPORT_PART)
            val tail = if (stop < full.length) "\n# continues: send offset $stop for the next part" else "\n# end of the report"
            "# report chars $offset-$stop of ${full.length}\n" + head + full.substring(offset, stop) + tail
        } else if (view == "monitor") {
            // 12.2.0 beta 78: needs no 3D frame, so it works for any app that runs on the phone
            val m = diag.monitor(seconds)
            if (m.isEmpty()) throw McpError("E_UNAVAILABLE", "The live monitor is not available on this phone.", "Ask the user to open the Diagnostics page and use the CPU, GPU and Memory tabs.")
            head + m + (if (marks.isEmpty()) "" else "\n$marks")
        } else if (view == "ticks") {
            // 12.2.0 beta 31: the script's ticks need no 3D frame, so this view works before the first frame too
            head + PerfTicks.ticksText() + (if (PerfTicks.tickCount() > 0L) "\n\n" + PerfTicks.timelineText(seconds) else "") + (if (marks.isEmpty()) "" else "\n$marks")
        } else if (PerfRecorder.frameCount() == 0L) {
            val t = PerfTicks.verdictText()
            head + PerfRecorder.EMPTY_TEXT + (if (t.isEmpty()) "" else "\n\n$t") + (if (marks.isEmpty()) "" else "\n$marks")
        } else {
            val ticks = PerfTicks.verdictText()
            val ticksBlock = if (ticks.isEmpty()) "" else "\n\n$ticks"
            when (view) {
                "layers" -> head + PerfRecorder.layersText(layer)
                "worst" -> head + PerfRecorder.worstText(20, layer)
                "timeline" -> head + PerfRecorder.timelineText(seconds, layer) + (if (marks.isEmpty()) "" else "\n$marks")
                "all" -> head + PerfRecorder.verdictText(layer) + ticksBlock + "\n\n" + PerfRecorder.layersText(layer) + "\n\n" + PerfRecorder.worstText(10, layer) + "\n\n" +
                    PerfRecorder.timelineText(20, layer) + (if (marks.isEmpty()) "" else "\n$marks")
                else -> head + PerfRecorder.verdictText(layer) + ticksBlock
            }
        }
    }

    val perfObjects = McpTool(
        "perf_objects", "Measure the cost of each object",
        "Switches the per-object cost measuring on or off and reads it: for each 3D object the milliseconds the renderer spends sending it, its share of the scene, its triangles and draw calls. It names the objects that cost the most.",
        """{"type":"object","properties":{"action":{"type":"string","enum":["start","read","stop"],"description":"start switches the measuring on, read shows the table (default), stop switches it off."},"sync":{"type":"boolean","description":"With start: wait for the GPU after every object, so the time also holds the GPU work. Exact, but the game runs much slower. Default false."},"limit":{"type":"integer","description":"With read: how many objects, 1 to 40. Default 15."}},"additionalProperties":false}""",
        "Use it after `read_perf` says the scene is the cost, to find which objects cost it. Call `start`, let the game run on the phone for 10 seconds or more with the camera moving, then call `read` (it can be read again and again while it runs), and call `stop` when you are done: measuring adds a clock read to every object. The table lists the most expensive objects first: `ms` per frame, the `share` of all measured objects, triangles and draw calls per frame, and the cost in ms per 1,000 triangles. Objects that are drawn together as instances of one call share that call's time in equal parts, and an object that was not drawn lately (hidden, behind the camera) is not listed.\n\nWithout `sync` the time is the cost of sending the object, because a phone's GPU works after the calls are sent. With `sync` true the renderer waits for the GPU after every object, so the time also holds the GPU work, but the game runs much slower and every wait has a fixed cost: compare objects with each other and do not add them up to the frame time. The Studio's cost panel uses the same switch, and it switches the measuring off when the user leaves the Scene tab, so call `start` again if `read` says it is off.\n\nExample: `{\"name\":\"perf_objects\",\"arguments\":{\"action\":\"start\"}}`, then later `{\"name\":\"perf_objects\",\"arguments\":{\"action\":\"read\",\"limit\":10}}`."
    ) { a ->
        val action = (text(a, "action") ?: "read").lowercase()
        when (action) {
            "start" -> {
                ObjectProfile.reset()
                ObjectProfile.sync = a.optBoolean("sync", false)
                ObjectProfile.on = true
                "Per-object cost measuring is on" + (if (ObjectProfile.sync) " with GPU sync (the game runs much slower)" else "") +
                    ". Let the game run on the phone for 10 seconds or more with the camera moving, then call perf_objects with action read. Call stop when you are done."
            }
            "stop" -> {
                ObjectProfile.on = false
                ObjectProfile.sync = false
                ObjectProfile.reset()
                "Per-object cost measuring is off."
            }
            "read" -> {
                val limit = whole(a, "limit", 15, 1, 40)
                if (!ObjectProfile.on) {
                    "Per-object cost measuring is off. Call perf_objects with action start, let the game run on the phone, then read again."
                } else {
                    val rows = ObjectProfile.rows(limit)
                    if (rows.isEmpty()) {
                        "Per-object cost measuring is on, but no object was drawn yet. Play on the phone with the objects in view, then read again."
                    } else {
                        "# per-object cost: " + ObjectProfile.count() + " objects measured, " + String.format(Locale.US, "%.2f", ObjectProfile.totalMs()) + " ms per frame in all" +
                            (if (ObjectProfile.sync) ", GPU synced" else ", the cost of sending each object") + "\n" +
                            rows.withIndex().joinToString("\n") { (i, r) ->
                                "${i + 1}. ${r.id}: " + ObjectProfile.line(r) +
                                    (if (r.triangles > 0) String.format(Locale.US, " · %.2f ms per 1000 triangles", r.ms / (r.triangles / 1000.0)) else "")
                            }
                    }
                }
            }
            else -> fail("Unknown action \"$action\".", "Send start, read or stop.")
        }
    }

    val markPerf = McpTool(
        "mark_perf", "Mark the recorder or start a clean run",
        "Writes a note on the recorder's timeline (for example \"started driving\") and can empty the recorder first, so the next read_perf holds only the run you are about to make.",
        """{"type":"object","properties":{"label":{"type":"string","description":"The note, up to 80 characters. Default mark."},"reset":{"type":"boolean","description":"Empty the recorder before the note. Default false."}},"additionalProperties":false}""",
        "Use it to cut a measurement into runs. `reset` true empties everything the recorder holds (frames, timeline, worst frames and notes), then writes the label as the first note. Without `reset` the note only goes on the timeline, in the row of the second it was written, so you can match a stutter to what you did. `play_project` and `stop_project` write their own notes (`mcp play started` and `mcp play stopped`). It changes only the recorder, never a project, so it needs no Write switch.\n\nExample: `{\"name\":\"mark_perf\",\"arguments\":{\"label\":\"drive start\",\"reset\":true}}`"
    ) { a ->
        val label = (text(a, "label") ?: "mark").take(80)
        val reset = a.optBoolean("reset", false)
        if (reset) PerfRecorder.reset()
        PerfRecorder.mark(label)
        "Marked \"" + label + "\"" + (if (reset) " after emptying the recorder" else "") + ". " + PerfRecorder.statusLine()
    }

    return listOf(readPerf, perfObjects, markPerf)
}
