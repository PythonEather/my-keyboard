package com.expressive.keyboard

import android.content.Context
import java.util.Locale

/*
 * 12.2.0 beta 81: the diagnosis at the top of the diagnostic report.
 *
 * The details of the report (frames, ticks, the monitor, the profile) are all there below it, but reading them meant guessing which one is the
 * cause and what to change. This block does that reading from the same recorders, in the same second, and writes: what is wrong, the numbers
 * that show it, what to change, what was checked and is not the problem, what the phone does not let the app see, and one test to run next.
 *
 * Every finding carries a label. MEASURED: read from the phone. ESTIMATE: worked out from counters (the whole-phone CPU load). INFERRED: a reasoned
 * guess, never dressed up as a number. A finding the data cannot support is left out; it is never filled in from a general rule.
 *
 * [build] is pure (it reads only a [DxInput] made of plain numbers), so ReportDiagnosisTest feeds it numbers from a real report and checks the words.
 */

/** One 3D layer: the numbers of the flight recorder that the diagnosis needs. [cpuShare] is the part of the GL thread's draw time that was its own CPU work (0..1), -1 when not measured. */
internal class DxLayer(
    val id: String, val frames: Long, val fps: Double, val gapAvg: Double, val over34Pct: Double,
    val drawAvg: Double, val sceneAvg: Double, val prepAvg: Double, val swapAvg: Double,
    val objsAvg: Double, val drawsAvg: Double, val skipsPerFrame: Double, val scaleAvg: Double,
    val cpuShare: Double
) {
    /** The share of the frame the GL thread spent drawing (0..1). */
    val busy: Double get() = if (gapAvg > 0.0) drawAvg / gapAvg else 0.0
}

/** A frame of 100 ms or more. [cpuMs] is -1 when the thread's CPU time was not measured. */
internal class DxFreeze(
    val layer: String, val gapMs: Double, val drawMs: Double, val prepMs: Double, val cpuMs: Double,
    val gcMs: Long, val gcRuns: Long, val skips: Int, val objs: Int
)

internal class DxThread(val name: String, val pct: Int)

internal class DxLua(val name: String, val where: String, val pct: Double, val callers: List<Pair<String, Double>>)

internal class DxBackup(
    val ran: Boolean, val tookMs: Long, val cpuMs: Long, val pausedMs: Long, val note: String,
    val keep: Int, val schedule: String, val enabled: Boolean
)

/** The live monitor over its last seconds. A number the phone does not give is -1. */
internal class DxMonitor(
    val seconds: Int, val appAvg: Int, val appPeak: Int, val phoneAvg: Int, val phonePeak: Int, val phoneEstimate: Boolean,
    /** Average clock of the cores as a percent of their top clock, -1 when unknown. */
    val clockPct: Int,
    val thermalStatus: Int, val zonesReadable: Int, val gpuKnown: Boolean,
    val storageFreeB: Long, val storageTotalB: Long,
    val ramFreeMinMb: Int, val ramLowMb: Int,
    val threads: List<DxThread>
)

internal class DxInput(
    val layers: List<DxLayer>, val freezes: List<DxFreeze>,
    val ticks: PerfTicks.Facts?, val stepCosts: DoubleArray?, val stepFlips: Long,
    val monitor: DxMonitor?, val lua: List<DxLua>, val luaOn: Boolean, val backup: DxBackup?
)

internal object ReportDiagnosis {
    private class Finding(val weight: Int, val tag: String, val title: String, val evidence: List<String>, val fix: List<String>, val next: String)

    private fun f0(v: Double) = String.format(Locale.US, "%.0f", v)
    private fun f1(v: Double) = String.format(Locale.US, "%.1f", v)
    private fun pct(v: Double) = (100.0 * v).toInt()
    private fun gb(b: Long) = String.format(Locale.US, "%.1f", b / 1.0e9)

    /** The block for the top of the report, or null when nothing at all was recorded. Never throws. */
    fun block(context: Context): String? {
        return try {
            val input = collect(context)
            if (input.layers.isEmpty() && input.ticks == null && input.monitor == null && input.lua.isEmpty()) null else build(input)
        } catch (e: Throwable) {
            "Diagnosis: could not be built (" + e.javaClass.simpleName + "); the details below are complete."
        }
    }

    // ------------------------------------------------------------------------------------------------ reading the recorders

    internal fun collect(context: Context): DxInput {
        val layers = ArrayList<DxLayer>()
        for (id in PerfRecorder.layerNames()) {
            val f = PerfRecorder.facts(id) ?: continue
            if (f.frames < PerfRecorder.MIN_FRAMES) continue
            layers.add(
                DxLayer(
                    id, f.frames, f.fps, f.gapAvg, f.over34Pct, f.drawAvg, f.sceneAvg, f.collectAvg + f.groupAvg, f.swapAvg,
                    f.objsAvg, f.drawsAvg, f.skipsPerFrame, f.scaleAvg, PerfRecorder.threadCpuShare(id)
                )
            )
        }
        val freezes = ArrayList<DxFreeze>()
        for (s in PerfRecorder.spikeList()) {
            if (s.gapMs < 100.0) continue
            val gc = PerfRecorder.gcAt(s.layer, s.atMs)
            freezes.add(DxFreeze(s.layer, s.gapMs, s.drawMs, s.prepMs, s.cpuMs, gc[1], gc[0], s.skips, s.objs))
            if (freezes.size >= 12) break
        }
        val ticks = PerfTicks.facts()
        return DxInput(
            layers, freezes, ticks, if (ticks != null) PerfTicks.stepCosts() else null, PerfTicks.stepFlips(),
            monitorOf(), // biggest real time first: 84% of a mod that only ran for 80 ms is not a hot function
            ScriptHost.luaProfileRows(8).filter { it.ns >= 200_000_000L }.sortedByDescending { it.ns }.map { DxLua(it.name, it.where, it.pctOfTotal, it.callers) }, BetaPrefs.luaProfiler,
            AutoBackup.lastRunInfo(context)
        )
    }

    private fun monitorOf(): DxMonitor? {
        val h = LiveMonitor.history(60)
        if (h.isEmpty()) return null
        val apps = h.filter { it.appPct >= 0 }
        val loads = h.filter { it.loadPct >= 0 }
        var clockSum = 0.0
        var clockN = 0
        for (s in h) {
            for (c in s.clocksMhz.indices) {
                val top = s.maxMhz.getOrElse(c) { 0 }
                val now = s.clocksMhz[c]
                if (top > 0 && now > 0) {
                    clockSum += 100.0 * now / top
                    clockN++
                }
            }
        }
        val perThread = HashMap<String, Int>()
        for (s in h) for (t in s.threads) perThread[t.name] = (perThread[t.name] ?: 0) + t.percent
        val threads = perThread.entries.sortedByDescending { it.value }.take(8).map { DxThread(it.key, it.value / h.size) }
        val zones = LiveMonitor.probe().firstOrNull { it.contains("thermal zones readable") }
            ?.let { Regex("""readable:\s*(\d+)""").find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: -1
        val last = h[h.size - 1]
        val withStorage = h.lastOrNull { it.extra.storageTotalB > 0L }
        val frees = h.map { it.freeMb }.filter { it >= 0 }
        return DxMonitor(
            h.size,
            if (apps.isEmpty()) -1 else apps.map { it.appPct }.average().toInt(), apps.maxOfOrNull { it.appPct } ?: -1,
            if (loads.isEmpty()) -1 else loads.map { it.loadPct }.average().toInt(), loads.maxOfOrNull { it.loadPct } ?: -1,
            loads.isNotEmpty() && loads.all { it.loadSource == "idle" },
            if (clockN > 0) (clockSum / clockN).toInt() else -1,
            h.maxOf { it.thermal }, zones,
            h.any { it.gpuLoad >= 0 || it.extra.gpuAppMs >= 0f },
            withStorage?.extra?.storageFreeB ?: -1L, withStorage?.extra?.storageTotalB ?: -1L,
            if (frees.isEmpty()) -1 else frees.minOrNull() ?: -1, last.lowMb,
            threads
        )
    }

    // ------------------------------------------------------------------------------------------------ the words

    internal fun build(i: DxInput): String {
        val found = ArrayList<Finding>()
        val clear = ArrayList<String>()
        val notes = ArrayList<String>()
        val gameRan = i.layers.isNotEmpty() || i.freezes.isNotEmpty()
        val unknown = ArrayList<String>()
        val m = i.monitor
        val main = i.layers.maxByOrNull { it.drawAvg * it.frames }

        // ---- the frame rate of the layer that costs the most
        if (main != null) {
            if (main.fps < 45.0) {
                val perObjectUs = if (main.objsAvg >= 1.0) main.prepAvg / main.objsAvg * 1000.0 else 0.0
                val ev = ArrayList<String>()
                val fix = ArrayList<String>()
                val title: String
                val next: String
                ev.add(
                    "Layer \"" + main.id + "\": " + f0(main.fps) + " fps, frame " + f1(main.gapAvg) + " ms on average, " + f0(main.over34Pct) + "% of frames over 34 ms. " +
                        "The GL thread drew for " + f1(main.drawAvg) + " ms of each frame (" + pct(main.busy) + "% busy): scene preparation " + f1(main.prepAvg) +
                        " ms, swap " + f1(main.swapAvg) + " ms, " + f0(main.objsAvg) + " objects, " + f0(main.drawsAvg) + " draw calls."
                )
                if (main.cpuShare >= 0.0) {
                    ev.add(
                        pct(main.cpuShare).toString() + "% of that draw time was the thread's own CPU work; the rest was waiting (for the GPU, the driver or a lock)."
                    )
                }
                when {
                    main.skipsPerFrame >= 1.0 && main.busy < 0.5 -> {
                        title = "The \"" + main.id + "\" layer waits for the script, not for the GPU"
                        ev.add("The GL thread is busy only " + pct(main.busy) + "% of each frame and made " + f1(main.skipsPerFrame) + " idle passes per frame with nothing new to draw.")
                        fix.add("The scene arrives too rarely: see the script ticker finding and the hot Lua functions. Nothing in the renderer needs to change.")
                        next = "Play the same 30 seconds again and compare the script ticks per second; the frame rate follows it."
                    }
                    main.swapAvg >= 0.35 * main.drawAvg -> {
                        title = "The \"" + main.id + "\" layer is limited by the GPU (the swap waits)"
                        fix.add("Lower the resolution step or the triangle count in view. Fewer objects will not help much: the CPU part is small.")
                        next = "Repeat with the resolution at a lower step; if the frame time drops with it, the GPU is confirmed."
                    }
                    main.prepAvg >= 0.3 * main.drawAvg -> {
                        title = "The \"" + main.id + "\" layer is limited by CPU scene preparation"
                        if (perObjectUs > 0.0) {
                            fix.add("Preparation costs about " + f0(perObjectUs) + " us per object (" + f1(main.prepAvg) + " ms for " + f0(main.objsAvg) + " objects). Fewer objects in view is the lever.")
                            val need = main.drawAvg - 22.0
                            if (need > 0.0) {
                                val fewer = (need / (perObjectUs / 1000.0)).toInt()
                                if (fewer in 1 until main.objsAvg.toInt()) {
                                    fix.add("ESTIMATE: to bring the draw from " + f1(main.drawAvg) + " ms to about 22 ms (a steady 30 fps with room to spare) preparation must shed " + f1(need) + " ms, about " + fewer + " objects fewer in view, if the rest stays.")
                                }
                            }
                        }
                        fix.add("Hide or skip objects beyond a draw distance, keep static pieces in one merged model, and give the script a limit on how many pieces a building or a wall is made of.")
                        next = "Repeat the same 30 seconds with the draw distance halved (or half the objects). The frame time should fall by about the preparation time saved."
                    }
                    else -> {
                        title = "The \"" + main.id + "\" layer is limited by the draw itself"
                        fix.add("There are " + f0(main.drawsAvg) + " draw calls per frame. Instancing or merging models into fewer draw calls is the lever.")
                        next = "Repeat with a smaller scene; if the frame time follows the draw call count, that is the cause."
                    }
                }
                found.add(Finding(if (main.fps < 30.0) 90 else 75, "MEASURED", title, ev, fix, next))
            } else {
                clear.add("Frame rate: \"" + main.id + "\" ran at " + f0(main.fps) + " fps with " + f0(main.over34Pct) + "% of frames over 34 ms.")
            }
            if (main.swapAvg < 0.2 * main.drawAvg) {
                clear.add("GPU waiting: the swap took " + f1(main.swapAvg) + " ms of the " + f1(main.drawAvg) + " ms draw on \"" + main.id + "\".")
            }
        }

        // ---- layers that draw nothing but still cost
        for (l in i.layers) {
            if (l === main || l.objsAvg >= 1.0 || l.drawAvg < 3.0) continue
            found.add(
                Finding(
                    40, "MEASURED", "Layer \"" + l.id + "\" draws nothing but costs " + f1(l.drawAvg) + " ms on every frame",
                    listOf(f0(l.fps) + " fps, 0 objects, swap " + f1(l.swapAvg) + " ms of the " + f1(l.drawAvg) + " ms. It shares the GPU and the CPU cores with \"" + (main?.id ?: "the main layer") + "\"."),
                    listOf("Switch that layer off while it has nothing to show, or draw its effects in the main layer."),
                    "Run once with that layer off and compare the frame time of the main layer."
                )
            )
        }

        // ---- freezes
        val big = i.freezes
        if (big.isNotEmpty()) {
            val worst = big.maxByOrNull { it.gapMs }!!
            var starved = 0
            var worked = 0
            var late = 0
            var unsure = 0
            var mixed = 0
            for (f in big) {
                when {
                    f.cpuMs < 0.0 -> unsure++
                    f.drawMs < 0.7 * f.gapMs -> late++
                    f.cpuMs < 0.35 * f.drawMs -> starved++
                    f.cpuMs >= 0.65 * f.drawMs -> worked++
                    else -> mixed++
                }
            }
            val ev = ArrayList<String>()
            ev.add(big.size.toString() + " frames took 100 ms or more (worst " + f0(worst.gapMs) + " ms on \"" + worst.layer + "\").")
            ev.add(
                "What they were: " + starved + " waiting (the thread did little CPU work), " + worked + " real CPU work, " + late +
                    " late with a short draw (the thread was not running yet), " +
                    (if (mixed > 0) "$mixed part own work and part waiting, " else "") + unsure + " not classifiable."
            )
            ev.add(
                "Worst frame: draw " + f0(worst.drawMs) + " ms (scene preparation " + f0(worst.prepMs) + " ms)" +
                    (if (worst.cpuMs >= 0.0) ", the thread's own CPU work " + f0(worst.cpuMs) + " ms" else ", thread CPU time not measured") +
                    (if (worst.gcRuns > 0L) "; the garbage collector ran " + worst.gcRuns + " time(s) for " + worst.gcMs + " ms in that second" else "") + "."
            )
            val fix = ArrayList<String>()
            val tag: String
            val next: String
            when {
                starved > 0 && starved >= worked && starved >= late -> {
                    tag = "MEASURED"
                    val seen = ArrayList<String>()
                    val gcWorst = big.maxOf { it.gcMs }
                    if (gcWorst > 0L) seen.add("the garbage collector (" + gcWorst + " ms in the worst second)")
                    val backupThread = m?.threads?.firstOrNull { it.name.contains("backup") }
                    if (backupThread != null && backupThread.pct >= 3) seen.add("the backup thread (" + backupThread.pct + "% of a core)")
                    if (m != null && m.phoneAvg >= 0) seen.add("the whole phone (" + m.phoneAvg + "% CPU on average" + (if (m.phoneEstimate) ", an estimate" else "") + ")")
                    fix.add("The GL thread was waiting, so making its own work cheaper will not fix these. Something else held the CPU or a lock at that moment.")
                    if (seen.isNotEmpty()) fix.add("What the report can see competing: " + seen.joinToString(", ") + ".")
                    fix.add("If the garbage collector is in the list, the cause is allocation in the script (see the Allocation line of the script ticks): fewer new tables and strings per tick.")
                    next = "Play 3 minutes with every other app closed and the automatic backup off. If the freezes vanish, it was CPU contention; if not, send the new report."
                }
                worked > 0 && worked >= late -> {
                    tag = "MEASURED"
                    fix.add("The GL thread itself worked for hundreds of milliseconds in one frame: a one-off rebuild, such as a big spawn (an explosion, a collapse, a new area) putting many new objects into one kb.scene call.")
                    fix.add("Spread new objects over several ticks, or create them ahead of time hidden and show them when needed.")
                    next = "Note what happened in the game at the time of the worst frame (the report says how many seconds ago), then trigger the same event again."
                }
                late > 0 -> {
                    tag = "MEASURED"
                    fix.add("The draw itself was short, so the frame was late before drawing started: the script did not hand over a scene in time, or the CPU was busy elsewhere.")
                    next = "Compare with the script ticker finding; its worst tick shows whether the script stalled."
                }
                mixed > 0 -> {
                    tag = "INFERRED"
                    fix.add("These frames were part the GL thread's own work and part waiting, so neither explains them alone. Check the worst frames list for a garbage collection in the same second, or a first-time load.")
                    next = "Play again and compare the worst frames: freezes only in the first seconds of a run point to loading."
                }
                else -> {
                    tag = "INFERRED"
                    fix.add("The recorder could not tell work from waiting for these frames (the thread CPU time was not measured). Run again with this version and the report will say.")
                    next = "Play again and send a new report."
                }
            }
            found.add(Finding(if (worst.gapMs >= 300.0) 95 else 70, tag, big.size.toString() + " freezes of 100 ms or more (worst " + f0(worst.gapMs) + " ms)", ev, fix, next))
        } else if (i.layers.isNotEmpty()) {
            clear.add("Freezes: no frame took 100 ms or more.")
        }

        // ---- the script ticker
        val t = i.ticks
        if (t != null && t.ticks >= PerfTicks.MIN_TICKS) {
            if (t.perSecond < 27.0) {
                val ev = ArrayList<String>()
                val fix = ArrayList<String>()
                ev.add("A tick every " + f1(t.gapAvg) + " ms; a tick costs " + f1(t.costAvg) + " ms on average (p95 " + t.costP95 + " ms, worst " + f0(t.costMax) + " ms).")
                ev.add(
                    "Steps used: " + pct(t.fastShare) + "% on 15 ms, " + pct(t.midShare) + "% on 32 ms, " + pct(t.slowShare) + "% on 66 ms; the step changed " + i.stepFlips + " times."
                )
                val sc = i.stepCosts
                if (sc != null && sc.size >= 3 && sc[0] >= 0.0 && sc[1] >= 0.0) {
                    ev.add("A tick costs " + f1(sc[0]) + " ms on the 66 ms step but " + f1(sc[1]) + " ms on the 32 ms step.")
                }
                if (t.heldShare >= 0.2) ev.add(pct(t.heldShare).toString() + "% of the ticks were also held back by the rest after a slow tick (" + f0(t.heldAvg) + " ms extra on average).")
                fix.add(
                    "The ticker lets a tick cost up to " + 14 + " ms in the keyboard and " + PerfTicks.SLOW_COST_GAME_MS + " ms on the game screen; above that it slows the script down so typing stays smooth."
                )
                fix.add("Bring the tick cost under that line. The hot Lua functions are the way (next finding, or the Lua profile in the details).")
                if (sc != null && sc.size >= 3 && sc[0] >= 0.0 && sc[1] > 0.0 && sc[0] > sc[1] * 1.15) {
                    fix.add("Ticks cost more on the slow step because each one covers more game time. A fixed small step per tick (and a cap on dt) keeps the cost flat, so the ticker can stay on the faster step.")
                }
                found.add(Finding(if (t.perSecond < 20.0) 85 else 70, "MEASURED", "The script ticks only " + f0(t.perSecond) + " times a second", ev, fix, "After the Lua change, play the same 30 seconds and read the ticks per second line first."))
            } else {
                clear.add("Script ticker: " + f0(t.perSecond) + " ticks a second, a tick costs " + f1(t.costAvg) + " ms.")
            }
        }

        // ---- hot Lua functions
        if (i.lua.isNotEmpty()) {
            val hot = i.lua.filter { it.pct >= 5.0 }.take(4)
            if (hot.isNotEmpty()) {
                val ev = ArrayList<String>()
                for (h in hot) {
                    ev.add(
                        h.name + " (" + h.where + ") used " + f0(h.pct) + "% of the Lua time" +
                            (if (h.callers.isNotEmpty()) ", called from " + LuaProfRows.callersText(h.callers) else "")
                    )
                }
                found.add(
                    Finding(
                        68, "MEASURED", "Hot Lua functions: " + hot.joinToString(", ") { it.name },
                        ev,
                        listOf(
                            "A small function this high up is called very many times per tick. Cache its answer for the tick (or per cell or per target), or stop calling it from the loop that calls it most; the share per caller says which loop to change first.",
                            "A function's own time includes the host calls it makes (kb.scene, kb.physics), so a name like pushScene can be mostly host time. The details show the host call lines."
                        ),
                        "Change the biggest caller first, then compare the Lua profile of the next report."
                    )
                )
            }
        } else if (!i.luaOn) {
            unknown.add("which Lua functions are slow (the Lua profiler is off: Diagnostics -> Performance -> Lua profiler, then restart the keyboard)")
        }

        // ---- the phone around the app
        if (m != null) {
            val bk = i.backup
            val backupThread = m.threads.firstOrNull { it.name.contains("backup") }
            if (backupThread != null && backupThread.pct >= 5) {
                val ev = ArrayList<String>()
                ev.add("The auto-backup thread used " + backupThread.pct + "% of one core on average over the last " + m.seconds + " s.")
                if (bk != null && bk.ran) {
                    ev.add("Last copy of this run: " + bk.note + ", took " + bk.tookMs / 1000L + " s, its thread used " + bk.cpuMs / 1000L + " s of CPU, waited " + bk.pausedMs / 1000L + " s for the keyboard or a game screen.")
                }
                found.add(
                    Finding(
                        if (backupThread.pct >= 15) 62 else 50, "MEASURED", "The automatic backup was using the CPU",
                        ev,
                        listOf(
                            "Since beta 81 an automatic copy waits between files while the keyboard or a game screen is on. If it still shows here, the copy was inside one large file when the game opened.",
                            "While testing, set the automatic backup to \"Only after updates\" (Settings -> Backup -> Automatic backup)."
                        ),
                        "Play 3 minutes after the setting change; the backup thread should be gone from the thread list."
                    )
                )
            }
            if (m.storageTotalB > 0L && m.storageFreeB >= 0L) {
                val free = m.storageFreeB.toDouble() / m.storageTotalB
                if (free < 0.10) {
                    val ev = ArrayList<String>()
                    ev.add(gb(m.storageFreeB) + " of " + gb(m.storageTotalB) + " GB are free (" + pct(free) + "%).")
                    if (bk != null) ev.add("The automatic backup keeps " + bk.keep + " full copies in Download/ExpressiveKeyboardPro (schedule: " + bk.schedule + ").")
                    ev.add("INFERRED: a phone this full writes and caches more slowly. That effect is not measured here, only the free space.")
                    found.add(
                        Finding(
                            48, "MEASURED", "Storage is almost full",
                            ev,
                            listOf(
                                "Free 5 GB or more. In the automatic backup lower \"Copies kept\" to 3 and delete the old copies in a file manager (the folder is Download/ExpressiveKeyboardPro)."
                            ),
                            "Free the space, restart the phone, play the same 30 seconds and compare the freezes."
                        )
                    )
                } else {
                    clear.add("Storage: " + gb(m.storageFreeB) + " of " + gb(m.storageTotalB) + " GB free (" + pct(free) + "%).")
                }
            }
            val busyOutside = m.phoneAvg >= 0 && m.appAvg >= 0 && m.phoneAvg - m.appAvg >= 25
            if (busyOutside && !gameRan) {
                notes.add("The whole phone averaged " + m.phoneAvg + "% CPU and this app " + m.appAvg + "% over " + m.seconds + " s. No game ran, so this is not shown to have slowed anything.")
            } else if (busyOutside) {
                val ev = ArrayList<String>()
                ev.add(
                    "Over the last " + m.seconds + " s the whole phone averaged " + m.phoneAvg + "% CPU (peak " + m.phonePeak + "%) and this app " + m.appAvg + "% (peak " + m.appPeak + "%). " +
                        "Android does not tell an app which other app it is."
                )
                if (m.clockPct in 1..74 && m.phoneAvg >= 50) {
                    ev.add("INFERRED: the cores ran at about " + m.clockPct + "% of their top clock while the phone was busy, which looks like throttling or a power-saving state. Heat cannot be measured here.")
                }
                found.add(
                    Finding(
                        if (m.phoneAvg >= 70) 75 else 60, if (m.phoneEstimate) "ESTIMATE" else "MEASURED",
                        "Other apps or the system use most of the CPU (" + m.phoneAvg + "% for the whole phone, " + m.appAvg + "% for this app)",
                        ev,
                        listOf(
                            "Close other apps, downloads and Google Play updates, then run the same test.",
                            "If the phone stays that busy with nothing open, the system itself is busy (memory compression, indexing, an update)."
                        ),
                        "Restart the phone, open nothing else, play the same 30 seconds and send the report."
                    )
                )
            } else if (m.phoneAvg >= 0 && m.appAvg >= 0) {
                clear.add("Other apps: the whole phone averaged " + m.phoneAvg + "% CPU and this app " + m.appAvg + "%.")
            }
            if (m.ramFreeMinMb >= 0 && m.ramLowMb > 0) {
                if (m.ramFreeMinMb >= 1.5 * m.ramLowMb) {
                    clear.add("Memory: the phone had at least " + m.ramFreeMinMb + " MB free; Android's low-memory line is " + m.ramLowMb + " MB.")
                } else {
                    found.add(
                        Finding(
                            72, "MEASURED", "The phone is close to its low-memory line",
                            listOf("At its lowest the phone had " + m.ramFreeMinMb + " MB free; Android starts killing apps at " + m.ramLowMb + " MB."),
                            listOf("Close other apps. Lower the texture and model load of the game if it keeps growing."),
                            "Restart the phone and play again."
                        )
                    )
                }
            }
            if (m.phoneAvg < 0) unknown.add("the CPU load of the whole phone (Android blocks it and the core idle counters do not move)")
            if (m.zonesReadable == 0) {
                unknown.add("the chip temperature (no thermal zone can be read" + (if (m.thermalStatus >= 0) "; Android's own thermal status says " + LiveMonitor.thermalLabel(m.thermalStatus) + ", which only moves at high heat" else "") + ")")
            }
            if (!m.gpuKnown) unknown.add("the GPU load in percent (no readable load file and no GPU timer on this driver; the \"GL thread CPU\" line is the nearest measurement)")
        } else {
            unknown.add("the phone around the app (the live monitor was not running; open Diagnostics -> Live, or let the MCP tool read_perf ask for the monitor view, then play)")
        }

        // ---- the text
        val sb = StringBuilder()
        sb.append("===== DIAGNOSIS (read this first) =====\n")
        val ordered = found.sortedByDescending { it.weight }.take(7)
        if (ordered.isEmpty() && !gameRan) {
            sb.append("Verdict: no game ran, so this block checked little. For typing and opening, see STARTUP AND TYPING and the slow frames below.\n")
        } else if (ordered.isEmpty()) {
            sb.append("Verdict: nothing in this run is outside normal limits.\n")
        } else {
            sb.append("Verdict: ").append(ordered.take(2).joinToString("; ") { it.title }).append(".\n")
        }
        val frames = i.layers.sumOf { it.frames }
        sb.append("Based on: ").append(frames).append(" 3D frames, ").append(i.ticks?.ticks ?: 0L).append(" script ticks, ")
            .append(m?.seconds ?: 0).append(" s of phone monitor, Lua profile ").append(if (i.luaOn) "on" else "off").append(".\n")
        sb.append("Labels: MEASURED = read from the phone. ESTIMATE = worked out from counters. INFERRED = a reasoned guess, never a number.\n")
        var n = 1
        for (f in ordered) {
            sb.append('\n').append(n).append(". [").append(f.tag).append("] ").append(f.title).append('\n')
            for (e in f.evidence) sb.append("   Evidence: ").append(e).append('\n')
            for (x in f.fix) sb.append("   Fix: ").append(x).append('\n')
            n++
        }
        if (clear.isNotEmpty()) {
            sb.append("\nChecked and not the problem:\n")
            for (c in clear) sb.append("  - ").append(c).append('\n')
        }
        if (unknown.isNotEmpty()) {
            sb.append("\nThe phone does not let the app see:\n")
            for (u in unknown) sb.append("  - ").append(u).append('\n')
        }
        if (notes.isNotEmpty()) {
            sb.append("\nWorth knowing:\n")
            for (x in notes) sb.append("  - ").append(x).append('\n')
        }
        if (ordered.isNotEmpty()) {
            val next = ordered[0].next
            sb.append("\nNext test: ").append(if (!gameRan && next.contains("30 seconds")) "Do what felt slow again, then send the report." else next).append('\n')
        }
        sb.append("===== END OF DIAGNOSIS: the details follow =====")
        return sb.toString()
    }
}
