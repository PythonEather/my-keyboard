package com.expressive.keyboard

import java.util.Locale

/*
 * 12.2.0 beta 31: the tick recorder. It sits beside the flight recorder ([PerfRecorder]) and answers the question that one cannot: how often does the
 * game's script run, how long does one run take, and where inside it does the time go?
 *
 * A "tick" is one call of the scripts' "frame" event. [ScriptFrameTicker] (Overlay.kt) makes it. The ticker slows itself down when a tick is
 * expensive (above 6 ms on average it runs 30 ticks a second, above 14 ms only 15), so a game whose script is a little too slow is held to 15
 * scene updates a second by the ticker itself, whatever the GL thread could do. Beta 30 could not see this: it saw the scene arrive every 66 ms
 * and could only say "the script". This recorder writes down the step the ticker chose for every tick, so it is measured and not guessed.
 *
 * What it records (always on, no switch, a few clock reads per tick):
 *  - per tick: the time since the tick before it, the step the ticker chose, how long the tick took, how much of that was the kb.scene call
 *    (everything else is the rest of the script: its simulation, the Lua that builds the objects table, every other host call), and whether a rest
 *    after the previous slow tick delayed it;
 *  - per kb.scene call (inside a tick or not): its time, the objects it carried and how many of them were new;
 *  - once a second: the app's allocated bytes (ART's counter, all threads), so the allocation per second and per tick can be read.
 *
 * It is written on the main thread (the ticker and the script both run there) and read from other threads, so every entry point is synchronized.
 * No Android classes here, so it is unit-tested on a plain JVM (PerfTicksTest).
 */
object PerfTicks {
    /** Ticks and pushes are recorded while this is true. */
    @Volatile @JvmField var on = true

    /** The clock in milliseconds. A test replaces it. */
    @Volatile @JvmField var clock: () -> Long = { System.currentTimeMillis() }

    /** Bytes the app has allocated since the process started (PerfEnv.allocBytes), or 0 when the phone does not say. Set by the ticker; null in tests. */
    @Volatile @JvmField var alloc: (() -> Long)? = null

    const val MAX_SECONDS = 300
    const val MIN_TICKS = 30L

    // These mirror ScriptFrameTicker (Overlay.kt). If the ticker's steps change, change them here too.
    private const val STEP_SLOW_MS = 66L
    private const val STEP_MID_MS = 32L
    private const val STEP_FAST_MS = 15L
    private const val SLOW_COST_MS = 14
    private const val MID_COST_MS = 6
    private const val REST_COST_MS = 8

    /** 12.2.0 beta 81: the same limit on the game screen (its own Activity: nobody types there, so the main thread can give the script more). */
    const val SLOW_COST_GAME_MS = 24

    /** 12.2.0 beta 81: a step is left only when the cost has fallen this far under the line that chose it (beta 80 had no margin). */
    private const val SLOW_EXIT_MARGIN_MS = 3f
    private const val MID_EXIT_MARGIN_MS = 1.5f

    /**
     * 12.2.0 beta 81: the ticker's choice of step, in one place for the ticker (Overlay.kt) and this recorder.
     * [prevStep] is the step it used before (15, 32 or 66), [costMs] its smoothed tick cost, [gameScreen] whether the game runs on its own screen.
     * Going down uses the old lines (above 6 ms: 32 ms, above 14 ms: 66 ms; 24 ms instead of 14 on the game screen). Going up needs the cost to be
     * under the line by a margin, so a cost that sits on a line no longer flips the step, and on the game screen a script of 12 to 17 ms per tick
     * (which beta 80 held at 15 ticks a second) keeps 30.
     */
    fun nextStep(prevStep: Long, costMs: Float, gameScreen: Boolean): Long {
        val slowIn = if (gameScreen) SLOW_COST_GAME_MS.toFloat() else SLOW_COST_MS.toFloat()
        val slowOut = slowIn - SLOW_EXIT_MARGIN_MS
        val midIn = MID_COST_MS.toFloat()
        val midOut = midIn - MID_EXIT_MARGIN_MS
        return if (prevStep >= STEP_SLOW_MS) {
            if (costMs >= slowOut) STEP_SLOW_MS else if (costMs >= midOut) STEP_MID_MS else STEP_FAST_MS
        } else if (prevStep >= STEP_MID_MS) {
            if (costMs > slowIn) STEP_SLOW_MS else if (costMs >= midOut) STEP_MID_MS else STEP_FAST_MS
        } else {
            if (costMs > slowIn) STEP_SLOW_MS else if (costMs > midIn) STEP_MID_MS else STEP_FAST_MS
        }
    }

    private class Bucket(val sec: Long, val allocAt: Long) {
        var ticks = 0
        var costMs = 0.0
        var costMax = 0.0
        var pushInTickMs = 0.0
        var stepSum = 0L
        var pushes = 0
        var pushMs = 0.0
        var pushMax = 0.0
        var objects = 0L
        var created = 0L
    }

    /** The numbers the verdict reads. Times are in milliseconds, averages are per tick (or per push where the name says so). */
    class Facts(
        val ticks: Long, val seconds: Double,
        val gapAvg: Double, val gapP95: Int, val gapMax: Long,
        val costAvg: Double, val costP95: Int, val costMax: Double, val pushInTickAvg: Double,
        val pushes: Long, val pushAvg: Double, val pushMax: Double, val pushesPerTick: Double, val objectsPerPush: Double, val createdPerPush: Double,
        val slowShare: Double, val midShare: Double, val fastShare: Double, val smoothedAvg: Double, val heldShare: Double, val heldAvg: Double,
        val allocMbPerSec: Double
    ) {
        /** Ticks per second, from the time between ticks (pauses of the game are not counted). */
        val perSecond: Double get() = if (gapAvg > 0.0) 1000.0 / gapAvg else 0.0

        /** The tick's time outside the kb.scene call. */
        val scriptAvg: Double get() = maxOf(0.0, costAvg - pushInTickAvg)

        /** Megabytes allocated per tick, or -1 when the allocation counter is not available. */
        val allocMbPerTick: Double get() = if (allocMbPerSec >= 0.0 && perSecond > 0.0) allocMbPerSec / perSecond else -1.0
    }

    private val total = Bucket(-1L, 0L)
    private val buckets = ArrayList<Bucket>()
    private val gapHist = IntArray(500)
    private val costHist = IntArray(300)
    private var gaps = 0L
    private var gapSum = 0.0
    private var gapMax = 0L
    private var stepSlow = 0L
    private var stepMid = 0L
    private var stepFast = 0L
    private var smoothSum = 0.0
    private var held = 0L
    private var heldSum = 0L
    private var firstMs = 0L
    private var lastMs = 0L
    private var inTick = false
    private var pendingPushNs = 0L

    // 12.2.0 beta 81: what a tick costs on each step, and how often the step changed
    private var costSlowSum = 0.0
    private var costSlowN = 0L
    private var costMidSum = 0.0
    private var costMidN = 0L
    private var costFastSum = 0.0
    private var costFastN = 0L
    private var stepLast = 0L
    private var stepChanges = 0L

    // ------------------------------------------------------------------------------------------------ recording

    /** The ticker is about to call the scripts' frame event. kb.scene calls until [tick] count as part of this tick. */
    @Synchronized
    fun begin() {
        if (!on) return
        inTick = true
        pendingPushNs = 0L
    }

    /**
     * The ticker has made the call. [dtMs] is the time since the tick before it, [stepMs] the step the ticker had chosen (15, 32 or 66), [durNs] how
     * long the call took, [smoothedCostMs] the ticker's smoothed tick cost that chose the step, and [heldMs] how long a rest after the tick before
     * held this one back beyond the step.
     */
    @Synchronized
    fun tick(dtMs: Long, stepMs: Long, durNs: Long, smoothedCostMs: Double, heldMs: Long) {
        inTick = false
        if (!on) return
        val now = clock()
        if (firstMs == 0L) firstMs = now
        lastMs = now
        val cost = durNs / 1e6
        val inPush = pendingPushNs / 1e6
        pendingPushNs = 0L
        val b = bucketFor(now)
        addTick(total, cost, inPush, stepMs)
        addTick(b, cost, inPush, stepMs)
        costHist[minOf(cost.toInt(), costHist.size - 1)]++
        if (dtMs in 1L..1999L) {
            gaps++
            gapSum += dtMs.toDouble()
            if (dtMs > gapMax) gapMax = dtMs
            gapHist[minOf(dtMs.toInt(), gapHist.size - 1)]++
        }
        if (stepMs >= 50L) stepSlow++ else if (stepMs >= 25L) stepMid++ else stepFast++
        if (stepMs >= 50L) { costSlowSum += cost; costSlowN++ } else if (stepMs >= 25L) { costMidSum += cost; costMidN++ } else { costFastSum += cost; costFastN++ }
        if (stepLast != 0L && stepLast != stepMs) stepChanges++
        stepLast = stepMs
        smoothSum += smoothedCostMs
        if (heldMs > 0L) {
            held++
            heldSum += heldMs
        }
    }

    /** One kb.scene call: how long it took, how many objects the patch carried and how many of those were new (0 when not known). */
    @Synchronized
    fun push(ns: Long, objects: Int, created: Int) {
        if (!on) return
        val ms = ns / 1e6
        if (inTick) pendingPushNs += ns
        val b = bucketFor(clock())
        addPush(total, ms, objects, created)
        addPush(b, ms, objects, created)
    }

    private fun addTick(a: Bucket, cost: Double, inPush: Double, stepMs: Long) {
        a.ticks++
        a.costMs += cost
        if (cost > a.costMax) a.costMax = cost
        a.pushInTickMs += inPush
        a.stepSum += stepMs
    }

    private fun addPush(a: Bucket, ms: Double, objects: Int, created: Int) {
        a.pushes++
        a.pushMs += ms
        if (ms > a.pushMax) a.pushMax = ms
        a.objects += objects.toLong()
        a.created += created.toLong()
    }

    private fun allocNow(): Long = try { alloc?.invoke() ?: 0L } catch (e: Throwable) { 0L }

    private fun bucketFor(now: Long): Bucket {
        val sec = now / 1000L
        val last = if (buckets.isEmpty()) null else buckets[buckets.size - 1]
        if (last != null && last.sec == sec) return last
        val b = Bucket(sec, allocNow())
        buckets.add(b)
        if (buckets.size > MAX_SECONDS) buckets.removeAt(0)
        return b
    }

    @Synchronized
    fun reset() {
        buckets.clear()
        java.util.Arrays.fill(gapHist, 0)
        java.util.Arrays.fill(costHist, 0)
        gaps = 0L; gapSum = 0.0; gapMax = 0L
        stepSlow = 0L; stepMid = 0L; stepFast = 0L
        smoothSum = 0.0; held = 0L; heldSum = 0L
        firstMs = 0L; lastMs = 0L
        inTick = false; pendingPushNs = 0L
        costSlowSum = 0.0; costSlowN = 0L; costMidSum = 0.0; costMidN = 0L; costFastSum = 0.0; costFastN = 0L
        stepLast = 0L; stepChanges = 0L
        total.ticks = 0; total.costMs = 0.0; total.costMax = 0.0; total.pushInTickMs = 0.0; total.stepSum = 0L
        total.pushes = 0; total.pushMs = 0.0; total.pushMax = 0.0; total.objects = 0L; total.created = 0L
    }

    @Synchronized
    fun tickCount(): Long = total.ticks.toLong()

    /** 12.2.0 beta 81: the average tick cost in ms on the slow (66 ms), middle (32 ms) and fast (15 ms) step; -1 for a step that was never used. */
    @Synchronized
    fun stepCosts(): DoubleArray = doubleArrayOf(
        if (costSlowN > 0L) costSlowSum / costSlowN else -1.0,
        if (costMidN > 0L) costMidSum / costMidN else -1.0,
        if (costFastN > 0L) costFastSum / costFastN else -1.0
    )

    /** 12.2.0 beta 81: how many times the ticker changed its step. */
    @Synchronized
    fun stepFlips(): Long = stepChanges

    // ------------------------------------------------------------------------------------------------ the numbers

    private fun percentile(hist: IntArray, count: Long, q: Double): Int {
        if (count <= 0L) return 0
        val need = count * q
        var seen = 0L
        for (i in hist.indices) {
            seen += hist[i]
            if (seen.toDouble() >= need) return i
        }
        return hist.size - 1
    }

    /** Megabytes allocated per second over the recorded seconds, or -1 when the counter gave nothing. */
    private fun allocRate(): Double {
        if (buckets.size < 2) return -1.0
        val a = buckets[0]
        val z = buckets[buckets.size - 1]
        val secs = z.sec - a.sec
        if (secs < 3L || a.allocAt <= 0L || z.allocAt <= a.allocAt) return -1.0
        return (z.allocAt - a.allocAt) / 1048576.0 / secs
    }

    /** The facts of the recording, or null when no tick was recorded. */
    @Synchronized
    fun facts(): Facts? {
        val t = total
        if (t.ticks == 0) return null
        val n = t.ticks.toDouble()
        val g = if (gaps > 0L) gaps.toDouble() else 1.0
        val p = if (t.pushes > 0) t.pushes.toDouble() else 1.0
        val sum = (stepSlow + stepMid + stepFast).toDouble().coerceAtLeast(1.0)
        return Facts(
            t.ticks.toLong(), (lastMs - firstMs) / 1000.0,
            gapSum / g, percentile(gapHist, gaps, 0.95), gapMax,
            t.costMs / n, percentile(costHist, t.ticks.toLong(), 0.95), t.costMax, t.pushInTickMs / n,
            t.pushes.toLong(), t.pushMs / p, t.pushMax, t.pushes / n, t.objects / p, t.created / p,
            stepSlow / sum, stepMid / sum, stepFast / sum, smoothSum / n, held / n, if (held > 0L) heldSum.toDouble() / held else 0.0,
            allocRate()
        )
    }

    private fun f1(v: Double) = String.format(Locale.US, "%.1f", v)
    private fun f0(v: Double) = String.format(Locale.US, "%.0f", v)
    private fun share(v: Double) = f0(v * 100.0)

    // ------------------------------------------------------------------------------------------------ the verdict

    /** The rules. Pure: they read only [f], so the tests feed them ticks and check the words. */
    fun diagnose(f: Facts): List<String> {
        val out = ArrayList<String>()
        out.add(
            "Script ticks: " + f0(f.perSecond) + " per second (a tick every " + f1(f.gapAvg) + " ms on average, p95 " + f.gapP95 + " ms, worst " + f.gapMax +
                " ms; " + f.ticks + " ticks in " + f0(f.seconds) + " s)"
        )
        if (f.ticks < MIN_TICKS) {
            out.add("Only " + f.ticks + " ticks so far: too few to judge. Play longer, then read again.")
            return out
        }
        out.add(
            "A tick costs " + f1(f.costAvg) + " ms on average (p95 " + f.costP95 + " ms, worst " + f0(f.costMax) + " ms) = kb.scene call " + f1(f.pushInTickAvg) +
                " ms + the rest of the script " + f1(f.scriptAvg) + " ms. The rest holds the simulation, the Lua that builds the objects table and every other host call; " +
                "the Lua profile of the report says which functions."
        )
        out.add(
            "The ticker's step: " + share(f.fastShare) + "% of ticks on 15 ms (60 per second), " + share(f.midShare) + "% on 32 ms (30 per second), " + share(f.slowShare) +
                "% on 66 ms (15 per second). Its smoothed tick cost averaged " + f1(f.smoothedAvg) + " ms: above " + MID_COST_MS + " ms it steps down to 32 ms, above " +
                SLOW_COST_MS + " ms to 66 ms (" + SLOW_COST_GAME_MS + " ms on the game screen), and it goes back up only after the cost has fallen 3 ms under that line."
        )
        when {
            f.perSecond >= 27.0 -> out.add("The script ticks " + f0(f.perSecond) + " times a second, so " + (if (f.pushes > 0L) "the ticker is not what holds the scene back." else "the ticker is not slow."))
            f.slowShare >= 0.5 -> out.add(
                "Bottleneck: the ticker's own throttle. It ran on its slowest step (" + STEP_SLOW_MS + " ms) for " + share(f.slowShare) + "% of the ticks because the smoothed tick cost " +
                    "averaged " + f1(f.smoothedAvg) + " ms. The scene can then change at most 15 times a second, however fast the GL thread is. A tick that costs under " +
                    SLOW_COST_MS + " ms lets the ticker speed up to 30 a second, under " + MID_COST_MS + " ms to 60."
            )
            f.slowShare + f.midShare >= 0.5 -> out.add(
                "The ticker ran on a slow step (" + STEP_MID_MS + " ms or " + STEP_SLOW_MS + " ms) for " + share(f.slowShare + f.midShare) + "% of the ticks, because the smoothed tick cost averaged " +
                    f1(f.smoothedAvg) + " ms. A cheaper tick lets it run faster."
            )
            else -> out.add(
                "The ticker was on its fast step, yet ticks come only " + f0(f.perSecond) + " times a second: something else keeps the main thread busy between ticks " +
                    "(read the UI frame and main-thread-stuck lines of the report)."
            )
        }
        if (f.heldShare >= 0.2) {
            out.add(
                "After a tick over " + REST_COST_MS + " ms the ticker also rests for twice the tick's length: " + share(f.heldShare) + "% of the ticks were held back by it, " +
                    f0(f.heldAvg) + " ms extra on average."
            )
        }
        if (f.pushes > 0L) {
            out.add(
                "kb.scene: " + f.pushes + " calls (" + f1(f.pushesPerTick) + " per tick), " + f1(f.pushAvg) + " ms on average, worst " + f0(f.pushMax) + " ms; " +
                    f0(f.objectsPerPush) + " objects per call, " + f1(f.createdPerPush) + " of them new (the rest were updated in place)."
            )
        }
        if (f.allocMbPerSec >= 0.0) {
            out.add(
                "Allocation: " + f1(f.allocMbPerSec) + " MB per second for the whole app (all threads), about " + String.format(Locale.US, "%.2f", f.allocMbPerTick) +
                    " MB per tick. The garbage collector runs more often the faster this is."
            )
        } else {
            out.add("Allocation: the phone gave no allocation counter, so it is not measured.")
        }
        return out
    }

    // ------------------------------------------------------------------------------------------------ the text

    private fun emptyText(): String {
        val pushes = synchronized(this) { total.pushes }
        return "No script ticks recorded yet. They are recorded while a game or mod that listens to the frame event runs on the phone (the keyboard or the game screen)." +
            (if (pushes > 0) " kb.scene was called $pushes times outside ticks (timers or touch)." else "")
    }

    /** The verdict on the ticks, or an empty text when nothing was recorded (so a caller can leave it out). */
    @Synchronized
    fun verdictText(): String {
        val f = facts() ?: return ""
        val lines = diagnose(f)
        val sb = StringBuilder()
        for (i in lines.indices) sb.append(if (i == 0) "" else "  ").append(lines[i]).append('\n')
        return sb.toString().trimEnd()
    }

    /** The same, for a read that asks for the ticks on purpose: says so when nothing was recorded. */
    @Synchronized
    fun ticksText(): String = verdictText().ifEmpty { emptyText() }

    /** One row per second, newest last. */
    @Synchronized
    fun timelineText(seconds: Int = 30): String {
        if (buckets.isEmpty()) return emptyText()
        val nowSec = clock() / 1000L
        val from = maxOf(0, buckets.size - seconds.coerceIn(1, MAX_SECONDS))
        val sb = StringBuilder()
        sb.append("Ticks per second, newest last (ago = seconds back, cost and push in ms, step = the ticker's step in ms, objs = objects per kb.scene call, alloc in MB, whole app):\n")
        sb.append(" ago  ticks  cost avg  cost max  push calls  push avg  objs  step  alloc\n")
        for (i in from until buckets.size) {
            val b = buckets[i]
            val n = if (b.ticks > 0) b.ticks.toDouble() else 1.0
            val p = if (b.pushes > 0) b.pushes.toDouble() else 1.0
            val next = if (i + 1 < buckets.size) buckets[i + 1] else null
            val mb = if (next != null && b.allocAt > 0L && next.allocAt >= b.allocAt) (next.allocAt - b.allocAt) / 1048576.0 else -1.0
            sb.append(
                String.format(
                    Locale.US, "%4ds %6d %9.1f %9.1f %11d %9.1f %5.0f %5.0f %6s", nowSec - b.sec, b.ticks, b.costMs / n, b.costMax, b.pushes, b.pushMs / p,
                    b.objects / p, b.stepSum / n, if (mb >= 0.0) String.format(Locale.US, "%.1f", mb) else "-"
                )
            ).append('\n')
        }
        return sb.toString().trimEnd()
    }

    /** The block for the diagnostic report. Null when no tick was recorded. */
    @Synchronized
    fun reportBlock(): String? {
        if (total.ticks == 0) return null
        val sc = stepCosts()
        fun at(v: Double) = if (v >= 0.0) f1(v) + " ms" else "never used"
        val steps = "Cost by step: a tick costs " + at(sc[0]) + " on the 66 ms step, " + at(sc[1]) + " on the 32 ms step, " + at(sc[2]) + " on the 15 ms step; " +
            "the step changed " + stepChanges + " times."
        return "Script ticks (every call of the frame event, nothing skipped, no switch needed):\n" + verdictText() + "\n  " + steps + "\n\n" + timelineText(15)
    }
}
