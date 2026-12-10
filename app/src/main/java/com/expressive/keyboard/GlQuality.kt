package com.expressive.keyboard

import android.content.Context
import android.os.Build
import android.os.SystemClock
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min

/**
 * Heat of the phone (Android 10+). The GL layers lower their frame rate and resolution BEFORE the system throttles the CPU/GPU:
 * a throttled phone stutters much worse than one that dropped quality early.
 */
object GlThermal {
    @Volatile var status = 0
        private set
    private var lastPoll = 0L

    /** Cheap: asks the system at most once every 4 seconds. Called from the GL thread. */
    fun poll(ctx: Context) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastPoll < 4000L) return
        lastPoll = now
        if (Build.VERSION.SDK_INT >= 29) {
            status = try {
                (ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).currentThermalStatus
            } catch (t: Throwable) {
                0
            }
        }
    }

    /** Frame-rate ceiling for the current heat level (THERMAL_STATUS_MODERATE = 2, SEVERE = 3, CRITICAL = 4 and up). */
    fun fpsCap(): Int = capFor(status)

    /** Resolution factor for the current heat level. */
    fun scaleFactor(): Float = factorFor(status)

    fun capFor(s: Int): Int = when {
        s >= 4 -> 12
        s >= 3 -> 20
        s >= 2 -> 30
        else -> 60
    }

    fun factorFor(s: Int): Float = when {
        s >= 4 -> 0.5f
        s >= 3 -> 0.7f
        s >= 2 -> 0.85f
        else -> 1f
    }
}

/**
 * Picks a resolution factor from how long frames really take. Pure logic (no Android classes), unit-tested.
 * The factor only takes values from a fixed ladder (1, 0.85, 0.72, 0.61 ... down to the minimum), because every new factor makes the
 * layer reallocate its buffers, which is a visible hitch of its own. Over 90% of the frame budget for ten frames in a row: one step
 * down. Under half the budget for 150 frames: one step up. A step up that is followed by a step down within ten seconds was too
 * eager, so the next step up waits twice as long (up to 1200 frames), and the wait resets after 3000 stable frames.
 * The minimum is a multiplier on the layer's scale; a minimum of 1 locks the resolution.
 */
class GlGovernor(private val step: Float = 0.85f) {
    var factor = 1f
        private set
    private var level = 0

    /** The ladder step now (0 = full resolution). */
    val currentLevel: Int get() = level

    /** 12.1.0 beta 69: the resolution is at its lowest allowed step (or locked at full), so only the quality tier can help any more. */
    var atFloor = false
        private set

    /** 12.1.0 beta 69: the resolution is at full size, so there is room to try a higher quality tier. */
    var atFull = true
        private set

    /** Frames since the step last changed (or since restore). */
    var stableFrames = 0
        private set

    /** Starts from a step that was remembered, not from full resolution. A minimum that is higher than the step allows still wins on the next frame. */
    fun restore(l: Int) {
        level = l.coerceIn(0, MAX_LEVEL)
        avg = 0.0
        slow = 0
        fast = 0
        stableFrames = 0
        factor = factorAt(level, 0.1f)
    }
    private var avg = 0.0
    private var slow = 0
    private var fast = 0
    private var upNeeded = UP_FRAMES
    private var sinceUp = NEVER
    /** 12.1.0 beta 42: also try one step up after a long run without slow frames. */
    var probe = false
    private var calm = 0
    private var probeWait = PROBE_FRAMES

    fun frame(ms: Double, budgetMs: Double, minScale: Float) {
        val floor = minScale.coerceIn(0.1f, 1f)
        val last = lastLevel(floor)
        if (level > last) level = last
        if (sinceUp < NEVER) sinceUp++
        stableFrames++
        if (sinceUp >= STABLE_FRAMES) { upNeeded = UP_FRAMES; probeWait = PROBE_FRAMES }
        avg = if (avg == 0.0) ms else avg * 0.9 + ms * 0.1
        when {
            avg > budgetMs * 0.9 -> {
                slow++
                fast = 0
            }
            avg < budgetMs * 0.5 -> {
                fast++
                slow = 0
            }
            else -> {
                slow = 0
                fast = 0
            }
        }
        if (avg > budgetMs * 0.9) calm = 0 else calm++
        if (slow >= 10) {
            slow = 0
            if (level < last) {
                level++
                stableFrames = 0
                avg = 0.0
                if (sinceUp < FLIP_FRAMES) {
                    upNeeded = min(upNeeded * 2, MAX_UP_FRAMES)
                    probeWait = min(probeWait * 2, MAX_PROBE_FRAMES)
                }
            }
        } else if ((fast >= upNeeded || (probe && calm >= probeWait)) && level > 0) {
            fast = 0
            calm = 0
            level--
            stableFrames = 0
            sinceUp = 0
            avg = 0.0
        }
        factor = factorAt(level, floor)
        atFloor = level >= last
        atFull = level == 0
    }

    fun reset() {
        factor = 1f
        level = 0
        avg = 0.0
        slow = 0
        fast = 0
        upNeeded = UP_FRAMES
        sinceUp = NEVER
        stableFrames = 0
    }

    private fun factorAt(level: Int, floor: Float): Float {
        var f = 1f
        repeat(level) { f *= step }
        return max(floor, f)
    }

    /** The lowest ladder step for this minimum (0 when the minimum is 1: the resolution never drops). */
    private fun lastLevel(floor: Float): Int {
        var l = 0
        var f = 1f
        while (f > floor && l < MAX_LEVEL) {
            f *= step
            l++
        }
        return l
    }

    private companion object {
        const val MAX_LEVEL = 32
        const val UP_FRAMES = 150
        const val MAX_UP_FRAMES = 1200
        const val FLIP_FRAMES = 600
        const val STABLE_FRAMES = 3000
        const val NEVER = 1_000_000
        const val PROBE_FRAMES = 300
        const val MAX_PROBE_FRAMES = 2400
    }
}

/**
 * 12.1.0 beta 69: the quality tier of this phone (see [GlTier]). The setting is "auto" or a tier. In auto the tier starts where the phone was
 * last left (a tier the frame times moved it to is kept for the next start), or, the first time, by the memory of the phone.
 */
object GlTierStore {
    private const val FILE = "gl_levels"
    private const val KEY = "auto_tier"

    /** Called when a GL layer starts: reads the setting again and puts the tier in force. */
    fun ensure(ctx: Context) {
        BetaPrefs.init(ctx)
        val kept = try {
            QualityTier.byId(ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null))
        } catch (t: Throwable) {
            null
        }
        GlTier.configure(BetaPrefs.glTier, kept ?: classify(ctx))
    }

    private fun classify(ctx: Context): QualityTier = try {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val info = android.app.ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        QualityTier.classify(info.totalMem / (1024L * 1024L), am.isLowRamDevice)
    } catch (t: Throwable) {
        QualityTier.HIGH
    }

    /** The tier moved by the frame times: kept for the next start. */
    fun keep(ctx: Context, t: QualityTier) {
        try {
            ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, t.id).apply()
        } catch (e: Throwable) {
            // only an optimisation
        }
    }
}

/**
 * 12.1.0 beta 26: the resolution step a GL layer last settled on, by layer ("plugin/id"). A layer that starts from it does not spend its first
 * seconds at full resolution on a phone that cannot hold it. The step is saved after it has held for a few seconds, so a passing spike is not kept.
 */
object GlLevelStore {
    private const val FILE = "gl_levels"

    fun load(ctx: Context, key: String): Int = try {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt(key, 0)
    } catch (t: Throwable) {
        0
    }

    fun save(ctx: Context, key: String, level: Int) {
        try {
            ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putInt(key, level).apply()
        } catch (t: Throwable) {
            // only an optimisation
        }
    }
}

/**
 * Compiled shader programs on disk (OpenGL ES 3.0 program binaries). A heavy shader then links in a few milliseconds on the next
 * launch instead of freezing the first frames. The key includes the driver, so an updated GPU driver never loads a stale binary.
 * File format: 4 bytes binaryFormat, then the binary.
 */
/**
 * 12.1.0 beta 31: how long building shader programs took (compiling, linking, and the check that it linked), for the report. The first frame of a
 * game screen showed a GL draw of 148 ms, 133 ms of it in the 3D scene; this says whether that is the shaders. A program that came from the disk
 * cache of a GL layer counts too, so a fast row there means the cache worked. Counted since the process started.
 */
object ShaderTimes {
    private class Row {
        var n = 0; var totalMs = 0.0; var maxMs = 0.0
        var cached = 0; var compiled = 0; var refused = 0
        var now: String? = null      // where the programs of the build in progress came from
        var maxFrom: String? = null  // the same for the longest build
    }
    private val rows = LinkedHashMap<String, Row>()

    const val CACHE = "from the cache"
    const val COMPILED = "compiled"
    const val REFUSED = "refused"

    /** 12.1.0 beta 41: one program of the build in progress was loaded, compiled, or had its cache file refused. */
    @Synchronized fun from(what: String, how: String) {
        val r = rows.getOrPut(what) { Row() }
        if (how == REFUSED) { r.refused++; return }
        if (how == CACHE) r.cached++ else r.compiled++
        r.now = if (r.now == null || r.now == how) how else "partly from the cache"
    }

    @Synchronized fun add(what: String, ns: Long) {
        val r = rows.getOrPut(what) { Row() }
        val ms = ns / 1_000_000.0
        r.n++
        r.totalMs += ms
        if (ms > r.maxMs) { r.maxMs = ms; r.maxFrom = r.now }
        r.now = null
    }

    inline fun <T> time(what: String, block: () -> T): T {
        val t0 = System.nanoTime()
        try {
            return block()
        } finally {
            add(what, System.nanoTime() - t0)
        }
    }

    @Synchronized fun line(): String? {
        if (rows.isEmpty()) return null
        return "Shader programs built (since the process started): " + rows.entries.joinToString("; ") {
            val r = it.value
            it.key + " " + r.n + "x, total " + String.format(java.util.Locale.US, "%.0f", r.totalMs) + " ms, longest " + String.format(java.util.Locale.US, "%.0f", r.maxMs) + " ms" +
                (r.maxFrom?.let { f -> " ($f)" } ?: "") + ", programs: " + r.cached + " from the cache, " + r.compiled + " compiled" +
                (if (r.refused > 0) ", " + r.refused + " cache file(s) refused" else "")
        }
    }
}

object GlProgramCache {
    private const val MAX_FILES = 48
    val hits = AtomicInteger()
    val stores = AtomicInteger()

    fun key(driver: String, vert: String, frag: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-1")
        md.update(driver.toByteArray())
        md.update(0)
        md.update(vert.toByteArray())
        md.update(0)
        md.update(frag.toByteArray())
        return md.digest().joinToString("") { b -> "%02x".format(b) }
    }

    private fun file(dir: File, key: String) = File(File(dir, "glbin"), "$key.bin")

    fun load(dir: File, key: String): Pair<Int, ByteArray>? = try {
        val f = file(dir, key)
        if (!f.isFile || f.length() < 8) {
            null
        } else {
            java.io.DataInputStream(f.inputStream().buffered()).use { s ->
                val fmt = s.readInt()
                val bytes = s.readBytes()
                f.setLastModified(System.currentTimeMillis())
                fmt to bytes
            }
        }
    } catch (e: Exception) {
        null
    }

    fun store(dir: File, key: String, format: Int, bytes: ByteArray) {
        try {
            val d = File(dir, "glbin")
            d.mkdirs()
            val tmp = File(d, "$key.tmp")
            DataOutputStream(tmp.outputStream().buffered()).use { s ->
                s.writeInt(format)
                s.write(bytes)
            }
            val dst = file(dir, key)
            if (!tmp.renameTo(dst)) {
                tmp.delete()
                return
            }
            stores.incrementAndGet()
            val all = d.listFiles { x -> x.name.endsWith(".bin") }?.sortedBy { it.lastModified() } ?: return
            if (all.size > MAX_FILES) all.take(all.size - MAX_FILES).forEach { it.delete() }
        } catch (e: Exception) {
            // the cache is only an optimisation
        }
    }
}
