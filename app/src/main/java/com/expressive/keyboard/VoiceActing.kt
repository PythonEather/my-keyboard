package com.expressive.keyboard

import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/*
 * 12.2.0 beta 65, PocketLight Voice Acting: the state shared by the Voice panel and the MCP tools (McpVoiceTools.kt).
 *
 * The MCP is the director: it sends lines (the words to say and a delivery note). The user is the voice actor: the panel records their own
 * voice, nothing is generated. A take stays in memory as a draft until the user presses Keep, and only then is it saved as a WAV in the
 * project (sounds/voice/<name>.wav). The MCP cannot be pushed to, so it asks: voice_status can wait for the next change.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */

/** What was measured on a take. Numbers only: neither the app nor an AI can tell panic from calm by measuring. */
data class VoiceStats(
    val seconds: Float, val rate: Int, val peakDb: Float, val rmsDb: Float, val clipped: Int,
    /** One of Silent, Clipping, Very quiet, Quiet, Good. */
    val level: String,
    /** 32 characters, the loudest sample of each 1/32 of the take, from " " (silence) to "#" (full scale). */
    val shape: String
) {
    fun report(): String = String.format(
        Locale.US, "length %.2f s, %d Hz mono, peak %.1f dB, rms %.1f dB, clipped samples %d, level %s\nloudness over time: [%s]",
        seconds, rate, peakDb, rmsDb, clipped, level, shape
    )

    companion object {
        private const val LEVELS = " .:-=+*#"

        fun db(x: Float): Float = if (x <= 0.00001f) -100f else (20.0 * log10(x.toDouble())).toFloat()

        fun of(s: Sound): VoiceStats {
            val n = s.data.size
            var peak = 0f
            var sum = 0.0
            var clipped = 0
            for (v in s.data) {
                val a = abs(v)
                if (a > peak) peak = a
                sum += v.toDouble() * v
                if (a >= 0.999f) clipped++
            }
            val rms = if (n > 0) sqrt(sum / n).toFloat() else 0f
            val peakDb = db(peak)
            val level = when {
                n == 0 || peakDb < -60f -> "Silent"
                clipped >= 3 -> "Clipping"
                peakDb < -24f -> "Very quiet"
                peakDb < -12f -> "Quiet"
                else -> "Good"
            }
            val shape = (0 until 32).map { c ->
                var m = 0f
                val from = (c.toLong() * n / 32).toInt()
                val to = ((c + 1L) * n / 32).toInt()
                for (i in from until to) m = maxOf(m, abs(s.data[i]))
                LEVELS[(m * (LEVELS.length - 1)).toInt().coerceIn(0, LEVELS.length - 1)]
            }.joinToString("")
            return VoiceStats(s.seconds, s.rate, peakDb, db(rms), clipped, level, shape)
        }
    }
}

internal object VoiceDirector {
    /** Lines in one voice_line call. */
    const val MAX_LINES = 12

    /** Lines the panel remembers per project; finished ones are dropped first. */
    const val KEEP_LINES = 60
    const val MAX_TEXT = 300
    const val MAX_NOTE = 300
    const val MAX_FEEDBACK = 300

    /** A take is cut here: 20 s of 16-bit mono at 44.1 kHz is 1.7 MB, under the 2 MB a sound may take in a project. */
    const val MAX_TAKE_SECONDS = 20
    const val MIN_TAKE_SECONDS = 0.3f

    /** The longest voice_status may wait. */
    const val MAX_WAIT_SECONDS = 20
    const val FOLDER = "sounds/voice"

    enum class Status { WAITING, DRAFT, KEPT, SKIPPED }

    /** [retake] is true when the MCP asked for another take of this line. */
    data class Line(
        val id: Int, val project: String, val name: String, val text: String, val note: String,
        val status: Status = Status.WAITING, val takes: Int = 0, val stats: VoiceStats? = null,
        val feedback: String = "", val retake: Boolean = false
    ) {
        val path: String get() = "$FOLDER/$name.wav"
    }

    /** A line as the MCP sent it. [name] is blank when the tool has to pick one. */
    class NewLine(val text: String, val note: String, val name: String)

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val lines = ArrayList<Line>()
    private val drafts = HashMap<Int, Sound>()
    private var nextId = 1
    private var version = 0L
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /** Set by the Studio so that what happens shows in the project's log (project id, text). */
    @Volatile var log: (String, String) -> Unit = { _, _ -> }

    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }

    private fun <T> change(block: () -> T): T {
        val r = lock.withLock {
            val x = block()
            version++
            changed.signalAll()
            x
        }
        for (l in listeners) runCatching { l() }
        return r
    }

    private fun indexOf(id: Int): Int = lines.indexOfFirst { it.id == id }

    // ------------------------------------------------------------------------------------------------ reading

    fun version(): Long = lock.withLock { version }

    fun lines(project: String): List<Line> = lock.withLock { lines.filter { it.project == project } }

    fun line(id: Int): Line? = lock.withLock { lines.firstOrNull { it.id == id } }

    /** Lines the user still has to deal with: waiting for a take, or with a take that is not kept yet. */
    fun open(project: String): Int = lock.withLock { lines.count { it.project == project && (it.status == Status.WAITING || it.status == Status.DRAFT) } }

    /** The line the panel shows: the first one that is not finished. */
    fun current(project: String): Line? = lock.withLock {
        lines.firstOrNull { it.project == project && (it.status == Status.WAITING || it.status == Status.DRAFT) }
    }

    fun draft(id: Int): Sound? = lock.withLock { drafts[id] }

    /** True when a line of this project that is not skipped already uses the file name [name]. */
    fun nameTaken(project: String, name: String): Boolean = lock.withLock {
        lines.any { it.project == project && it.name == name && it.status != Status.SKIPPED }
    }

    /** A short text that changes whenever anything about the lines of [project] changes. voice_status gives it out and waits on it. */
    fun signature(project: String): String = lock.withLock {
        lines.filter { it.project == project }
            .joinToString("|") { "${it.id}:${it.status}:${it.takes}:${it.feedback.hashCode()}:${it.retake}" }
            .hashCode().toUInt().toString(16)
    }

    /** Blocks until the version is above [since] or [ms] milliseconds passed; returns the version. */
    fun await(since: Long, ms: Long): Long {
        var left = ms * 1_000_000L
        lock.lock()
        try {
            while (version <= since && left > 0L) left = changed.awaitNanos(left)
            return version
        } finally {
            lock.unlock()
        }
    }

    // ------------------------------------------------------------------------------------------------ the MCP side

    fun slug(text: String): String = text.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24)

    /** Adds lines in the order given. Every name must be free; nothing is added when one is not. */
    fun add(project: String, news: List<NewLine>): List<Line> = change {
        val seen = HashSet<String>()
        for (n in news) {
            require(n.name.isNotBlank()) { "a line has no file name" }
            require(seen.add(n.name)) { "the name \"${n.name}\" is used twice" }
            require(!lines.any { it.project == project && it.name == n.name && it.status != Status.SKIPPED }) { "the name \"${n.name}\" is already used by another line" }
        }
        val out = ArrayList<Line>()
        for (n in news) {
            val l = Line(nextId++, project, n.name, n.text, n.note)
            lines.add(l)
            out.add(l)
        }
        // finished lines go first when the list grows too long
        var mine = lines.count { it.project == project }
        val walk = lines.iterator()
        while (mine > KEEP_LINES && walk.hasNext()) {
            val x = walk.next()
            if (x.project == project && (x.status == Status.KEPT || x.status == Status.SKIPPED)) { walk.remove(); drafts.remove(x.id); mine-- }
        }
        out
    }

    /** The MCP's note on the take that waits for review. A null result means there is no such take. */
    fun feedback(id: Int, text: String, retake: Boolean): Line? = change {
        val i = indexOf(id)
        if (i < 0 || lines[i].status != Status.DRAFT) null
        else {
            lines[i] = lines[i].copy(feedback = text, retake = retake)
            lines[i]
        }
    }

    /** Takes every line of the project off the panel. Kept files stay in the project. Returns how many lines went. */
    fun clear(project: String): Int = change {
        val gone = lines.filter { it.project == project }
        lines.removeAll(gone.toSet())
        for (g in gone) drafts.remove(g.id)
        gone.size
    }

    // ------------------------------------------------------------------------------------------------ the panel side

    /** A take was recorded: it waits in memory for Keep, Retake or Skip. */
    fun drafted(id: Int, s: Sound): Line? {
        val r = change {
            val i = indexOf(id)
            if (i < 0 || lines[i].status == Status.KEPT || lines[i].status == Status.SKIPPED) null
            else {
                drafts[id] = s
                lines[i] = lines[i].copy(status = Status.DRAFT, takes = lines[i].takes + 1, stats = VoiceStats.of(s), feedback = "", retake = false)
                lines[i]
            }
        }
        if (r != null) log(r.project, "voice acting: take ${r.takes} of \"${r.name}\" recorded (${r.stats?.level ?: ""}), not kept yet")
        return r
    }

    /** The user wants another take: the draft is dropped and the line waits again. The MCP's note stays until the next take. */
    fun retake(id: Int): Line? = change {
        val i = indexOf(id)
        if (i < 0 || lines[i].status != Status.DRAFT) null
        else {
            drafts.remove(id)
            lines[i] = lines[i].copy(status = Status.WAITING, retake = false)
            lines[i]
        }
    }

    /** The take was saved to the project. */
    fun kept(id: Int): Line? {
        val r = change {
            val i = indexOf(id)
            if (i < 0 || lines[i].status != Status.DRAFT) null
            else {
                drafts.remove(id)
                lines[i] = lines[i].copy(status = Status.KEPT)
                lines[i]
            }
        }
        if (r != null) log(r.project, "voice acting: kept ${r.path} (take ${r.takes})")
        return r
    }

    fun skip(id: Int): Line? {
        val r = change {
            val i = indexOf(id)
            if (i < 0 || lines[i].status == Status.KEPT || lines[i].status == Status.SKIPPED) null
            else {
                drafts.remove(id)
                lines[i] = lines[i].copy(status = Status.SKIPPED)
                lines[i]
            }
        }
        if (r != null) log(r.project, "voice acting: skipped \"${r.name}\"")
        return r
    }

    /** Forgets everything. For tests. */
    fun reset() {
        change {
            lines.clear(); drafts.clear(); nextId = 1
        }
        log = { _, _ -> }
    }
}
