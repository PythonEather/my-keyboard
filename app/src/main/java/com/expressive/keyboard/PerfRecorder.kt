package com.expressive.keyboard

import java.util.Locale

/*
 * 12.2.0 beta 30: the flight recorder of the 3D layers, and the bottleneck finder that reads it.
 *
 * Why it exists: the old "3D frames" line of the diagnostic report only counted a frame when the frame before it had been drawn too, and it
 * skipped the first 30 seconds of every open. A game whose script updates the scene at 30 Hz while the GL loop runs at 60 Hz therefore showed
 * almost no frames, and nobody (the user, or an AI that plays blind over MCP) could tell where the time went.
 *
 * What it does: every frame that a 3D layer draws is recorded, always, with no switch to turn on and nothing skipped. A frame holds the gap to
 * the frame before it, and where the GL thread spent its time: the scene (collect, sort and group, the rest), the scene snapshot, the buffer swap.
 * It also holds the draw calls, objects, resolution, heat and how many idle passes the loop made waiting for the script. Each layer keeps
 * totals, a histogram, one row per second for the last [MAX_SECONDS] seconds, and the [MAX_SPIKES] worst frames with a cause each.
 *
 * The verdict ([diagnose]) is plain rules over those numbers: it says whether the GL thread is the limit (GPU, scene preparation or draw
 * calls) or is waiting (script, frame cap), and what to change first. A gap of 100 ms or more that follows idle passes is a still scene that
 * had nothing to draw, so it is counted as an idle gap and never as a slow frame.
 *
 * Cost: a few clock reads and additions per frame, under one lock. The garbage collector numbers are read once a second.
 * No Android classes here, so it is unit-tested on a plain JVM (PerfRecorderTest).
 */
object PerfRecorder {
    /** The 3D layers record themselves while this is true. */
    @Volatile @JvmField var on = true

    /** Heap used (MB), garbage collections so far, milliseconds spent in them so far. Set by the app (PerfEnv); null in tests. */
    @Volatile @JvmField var env: (() -> LongArray)? = null

    /** The clock in milliseconds. A test replaces it. */
    @Volatile @JvmField var clock: () -> Long = { System.currentTimeMillis() }

    const val MAX_LAYERS = 8
    const val MAX_SECONDS = 300
    const val MAX_SPIKES = 24
    const val MAX_MARKS = 40
    const val MIN_FRAMES = 30L
    const val SPIKE_MIN_MS = 34.0
    private const val IDLE_GAP_MS = 100.0

    const val EMPTY_TEXT = "No 3D frames recorded yet. The recorder fills while a 3D game draws on the phone, on the game screen or on the Studio Scene tab. " +
        "Play the game for 30 seconds with the camera moving, then read again. play_project in the background draws nothing."

    private class Bucket(val sec: Long) {
        var n = 0
        var gaps = 0
        var gapSum = 0.0
        var gapMax = 0.0
        var over34 = 0
        var drawSum = 0.0
        var drawMax = 0.0
        var sceneSum = 0.0
        var collectSum = 0.0
        var groupSum = 0.0
        var snapSum = 0.0
        var swapSum = 0.0
        var draws = 0L
        var objs = 0L
        var calls = 0L
        var skips = 0L
        var scale = 100
        var heat = 0
        var heapMb = 0L
        var gcRuns = 0L
        var gcMs = 0L
    }

    private class Layer(val id: String) {
        val gapHist = IntArray(1000)
        val drawHist = IntArray(500)
        val total = Bucket(-1L)
        val buckets = ArrayList<Bucket>()
        var idleGaps = 0L
        var over50 = 0L
        var firstMs = 0L
        var lastMs = 0L
        var scaleSum = 0.0
        var heatMax = 0
        var tier = ""
        var onGame = false
        /** 12.2.0 beta 31: how many of the frames were drawn on the game screen (onGame is only the state of the last frame). */
        var gameFrames = 0L
        /** 12.2.0 beta 81: the GL thread's own CPU time and the draw time of the frames that had it measured. */
        var cpuSum = 0.0
        var cpuDrawSum = 0.0
    }

    /** One slow frame with where its time went. [prepMs] is collect plus sort and groups. */
    class Spike(
        val atMs: Long, val layer: String, val gapMs: Double, val drawMs: Double, val sceneMs: Double, val prepMs: Double,
        val swapMs: Double, val skips: Int, val objs: Int, val draws: Int,
        /** 12.2.0 beta 81: the CPU time the GL thread itself used for this frame, in ms (-1 when not measured). A frame whose wall time is far above it was waiting, not working. */
        val cpuMs: Double = -1.0
    )

    class Mark(val atMs: Long, val label: String)

    /** The numbers of one layer that the verdict reads. Averages are per drawn frame, gaps are per counted gap. */
    class Facts(
        val layer: String, val frames: Long, val seconds: Double,
        val gapAvg: Double, val gapP95: Int, val gapP99: Int, val gapMax: Double, val over34Pct: Double, val over50: Long,
        val drawAvg: Double, val drawP95: Int, val drawMax: Double,
        val sceneAvg: Double, val collectAvg: Double, val groupAvg: Double, val snapAvg: Double, val swapAvg: Double,
        val drawsAvg: Double, val objsAvg: Double, val callsAvg: Double, val skipsPerFrame: Double, val idleGaps: Long,
        val scaleAvg: Double, val heatMax: Int, val tier: String
    ) {
        val fps: Double get() = if (gapAvg > 0.0) 1000.0 / gapAvg else 0.0
    }

    private val layers = LinkedHashMap<String, Layer>()
    private val spikes = ArrayList<Spike>()
    private val marks = ArrayList<Mark>()
    private var envSec = -1L
    private var envVals = longArrayOf(0L, 0L, 0L)

    // ------------------------------------------------------------------------------------------------ recording

    /**
     * Records one drawn frame of [layer]. [gapNs] is the time since the layer's previous frame (0 when it is not known: the first frame, or
     * the first one after a pause). [drawNs] is the whole draw on the GL thread. [skips] is how many idle passes the loop made since the
     * previous frame because nothing had changed (it waits for the script then). [scalePct] is the resolution the frame was drawn at.
     */
    @Synchronized
    fun frame(
        layer: String, gapNs: Long, drawNs: Long, sceneNs: Long, collectNs: Long, groupNs: Long, snapNs: Long, swapNs: Long,
        draws: Int, objs: Int, calls: Int, skips: Int, scalePct: Int, heat: Int, tier: String, onGameScreen: Boolean,
        cpuNs: Long = -1L
    ) {
        if (!on) return
        val now = clock()
        val l = layers[layer] ?: (if (layers.size < MAX_LAYERS) Layer(layer).also { layers[layer] = it } else return)
        if (l.firstMs == 0L) l.firstMs = now
        l.lastMs = now
        l.tier = tier
        l.onGame = onGameScreen
        if (onGameScreen) l.gameFrames++
        if (heat > l.heatMax) l.heatMax = heat
        l.scaleSum += scalePct
        val draw = drawNs / 1e6
        val scene = sceneNs / 1e6
        val collect = collectNs / 1e6
        val group = groupNs / 1e6
        val snap = snapNs / 1e6
        val swap = swapNs / 1e6
        val gap = gapNs / 1e6
        if (cpuNs >= 0L) {
            l.cpuSum += cpuNs / 1e6
            l.cpuDrawSum += draw
        }
        val idle = gap >= IDLE_GAP_MS && skips > 0
        val counted = gapNs > 0L && gap < 2000.0 && !idle
        if (idle) l.idleGaps++
        val b = bucketFor(l, now)
        add(l.total, counted, gap, draw, scene, collect, group, snap, swap, draws, objs, calls, skips, scalePct, heat)
        add(b, counted, gap, draw, scene, collect, group, snap, swap, draws, objs, calls, skips, scalePct, heat)
        l.drawHist[minOf(draw.toInt(), l.drawHist.size - 1)]++
        if (counted) {
            l.gapHist[minOf(gap.toInt(), l.gapHist.size - 1)]++
            if (gap > 50.0) l.over50++
            if (gap >= SPIKE_MIN_MS) noteSpike(Spike(now, layer, gap, draw, scene, collect + group, swap, skips, objs, draws, if (cpuNs >= 0L) cpuNs / 1e6 else -1.0))
        }
    }

    private fun add(
        a: Bucket, counted: Boolean, gap: Double, draw: Double, scene: Double, collect: Double, group: Double, snap: Double, swap: Double,
        draws: Int, objs: Int, calls: Int, skips: Int, scalePct: Int, heat: Int
    ) {
        a.n++
        a.drawSum += draw
        if (draw > a.drawMax) a.drawMax = draw
        a.sceneSum += scene
        a.collectSum += collect
        a.groupSum += group
        a.snapSum += snap
        a.swapSum += swap
        a.draws += draws
        a.objs += objs
        a.calls += calls
        a.skips += skips
        a.scale = scalePct
        if (heat > a.heat) a.heat = heat
        if (counted) {
            a.gaps++
            a.gapSum += gap
            if (gap > a.gapMax) a.gapMax = gap
            if (gap > 34.0) a.over34++
        }
    }

    private fun noteSpike(s: Spike) {
        if (spikes.size >= MAX_SPIKES && s.gapMs <= spikes[spikes.size - 1].gapMs) return
        var i = 0
        while (i < spikes.size && spikes[i].gapMs >= s.gapMs) i++
        spikes.add(i, s)
        if (spikes.size > MAX_SPIKES) spikes.removeAt(spikes.size - 1)
    }

    private fun bucketFor(l: Layer, now: Long): Bucket {
        val sec = now / 1000L
        val last = if (l.buckets.isEmpty()) null else l.buckets[l.buckets.size - 1]
        if (last != null && last.sec == sec) return last
        val b = Bucket(sec)
        val e = envAt(sec)
        b.heapMb = e[0]
        b.gcRuns = e[1]
        b.gcMs = e[2]
        l.buckets.add(b)
        if (l.buckets.size > MAX_SECONDS) l.buckets.removeAt(0)
        return b
    }

    /** The memory numbers, read at most once a second however many layers draw. */
    private fun envAt(sec: Long): LongArray {
        if (sec != envSec) {
            envSec = sec
            val read: LongArray? = try { env?.invoke() } catch (e: Throwable) { null }
            if (read != null && read.size >= 3) envVals = read
        }
        return envVals
    }

    /** A note on the timeline ("started driving"). The MCP play tools write one at the start and the end of a run. */
    @Synchronized
    fun mark(label: String) {
        if (marks.size >= MAX_MARKS) marks.removeAt(0)
        marks.add(Mark(clock(), label.trim().take(80)))
    }

    @Synchronized
    fun reset() {
        layers.clear()
        spikes.clear()
        marks.clear()
        envSec = -1L
        PerfTicks.reset()
    }

    /** 12.2.0 beta 81: the slowest frames recorded, slowest first (a copy). */
    @Synchronized
    fun spikeList(): List<Spike> = ArrayList(spikes)

    /** 12.2.0 beta 81: the share (0 to 1) of the GL thread's draw time that was its own CPU work, or -1 when it was not measured. The rest was waiting. */
    @Synchronized
    fun threadCpuShare(layerId: String): Double {
        val l = pick(layerId) ?: return -1.0
        return if (l.cpuDrawSum > 0.0) (l.cpuSum / l.cpuDrawSum).coerceIn(0.0, 1.0) else -1.0
    }

    /** 12.2.0 beta 81: garbage collections and their milliseconds in the second of a frame, as [runs, ms]; zeros when not known. */
    @Synchronized
    fun gcAt(layerId: String, atMs: Long): LongArray {
        val l = layers[layerId] ?: return longArrayOf(0L, 0L)
        val sec = atMs / 1000L
        val i = l.buckets.indexOfFirst { it.sec == sec }
        if (i < 0 || i + 1 >= l.buckets.size) return longArrayOf(0L, 0L)
        return longArrayOf(l.buckets[i + 1].gcRuns - l.buckets[i].gcRuns, l.buckets[i + 1].gcMs - l.buckets[i].gcMs)
    }

    @Synchronized
    fun frameCount(): Long = layers.values.sumOf { it.total.n.toLong() }

    @Synchronized
    fun layerNames(): List<String> = layers.keys.toList()

    /** One line for the top of an answer: how much the recorder holds. */
    @Synchronized
    fun statusLine(): String {
        if (layers.isEmpty()) return "Recorder: " + (if (on) "on" else "off") + ", no 3D frames yet."
        return "Recorder: " + (if (on) "on" else "off") + ", " + frameCount() + " 3D frames in " + layers.size + " layer(s): " +
            layers.values.joinToString(", ") { it.id + (if (it.gameFrames * 2L > it.total.n.toLong()) " (game screen)" else "") } + ", " + marks.size + " mark(s)."
    }

    // ------------------------------------------------------------------------------------------------ the numbers

    private fun percentile(hist: IntArray, total: Long, q: Double): Int {
        if (total <= 0L) return 0
        val need = total * q
        var seen = 0L
        for (i in hist.indices) {
            seen += hist[i]
            if (seen.toDouble() >= need) return i
        }
        return hist.size - 1
    }

    private fun factsOf(l: Layer): Facts {
        val t = l.total
        val frames = t.n.toLong()
        val n = if (t.n > 0) t.n.toDouble() else 1.0
        val g = if (t.gaps > 0) t.gaps.toDouble() else 1.0
        return Facts(
            l.id, frames, (l.lastMs - l.firstMs) / 1000.0,
            t.gapSum / g, percentile(l.gapHist, t.gaps.toLong(), 0.95), percentile(l.gapHist, t.gaps.toLong(), 0.99), t.gapMax,
            if (t.gaps > 0) 100.0 * t.over34 / t.gaps else 0.0, l.over50,
            t.drawSum / n, percentile(l.drawHist, frames, 0.95), t.drawMax,
            t.sceneSum / n, t.collectSum / n, t.groupSum / n, t.snapSum / n, t.swapSum / n,
            t.draws / n, t.objs / n, t.calls / n, t.skips / n, l.idleGaps,
            l.scaleSum / n, l.heatMax, l.tier
        )
    }

    /** The facts of one layer (null: the layer that costs the most), or null when nothing was recorded. */
    @Synchronized
    fun facts(layerId: String? = null): Facts? = pick(layerId)?.let { factsOf(it) }

    /**
     * 12.2.0 beta 78: what the live monitor shows for the layer that costs the most, over the last seconds that were drawn:
     * frames a second, the average frame time, draw and swap time, draw calls and objects a frame, and the frame time of every second.
     */
    class Live(
        val layer: String, val fps: Double, val gapMs: Double, val drawMs: Double, val swapMs: Double,
        val drawCalls: Double, val objects: Double, val gapSeries: List<Float>
    )

    /** The last seconds of the busiest layer, or null when no frame was drawn in the last 3 seconds (no game is drawing). */
    @Synchronized
    fun live(seconds: Int): Live? {
        val l = pick(null) ?: return null
        if (l.buckets.isEmpty()) return null
        val nowSec = clock() / 1000L
        if (nowSec - l.buckets[l.buckets.size - 1].sec > 3L) return null
        var recent = l.buckets.filter { it.sec >= nowSec - 3L && it.sec < nowSec && it.n > 0 }
        if (recent.isEmpty()) recent = l.buckets.filter { it.sec >= nowSec - 3L && it.n > 0 }
        if (recent.isEmpty()) return null
        val frames = recent.sumOf { it.n.toDouble() }
        val gaps = recent.sumOf { it.gaps.toDouble() }
        val gapMs = if (gaps > 0.0) recent.sumOf { it.gapSum } / gaps else 0.0
        val series = l.buckets.filter { it.sec >= nowSec - seconds && it.gaps > 0 }.map { (it.gapSum / it.gaps).toFloat() }
        return Live(
            l.id, frames / recent.size, gapMs, recent.sumOf { it.drawSum } / frames, recent.sumOf { it.swapSum } / frames,
            recent.sumOf { it.draws.toDouble() } / frames, recent.sumOf { it.objs.toDouble() } / frames, series
        )
    }

    private fun pick(id: String?): Layer? {
        if (id == null) return layers.values.maxByOrNull { it.total.drawSum }
        return layers[id] ?: layers.values.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }

    private fun f1(v: Double) = String.format(Locale.US, "%.1f", v)
    private fun f0(v: Double) = String.format(Locale.US, "%.0f", v)
    private fun share(v: Double) = f0(v * 100.0)

    private fun notFound(id: String?): String = "No layer named \"" + id + "\" was recorded. Layers: " + layers.keys.joinToString(", ") + "."

    // ------------------------------------------------------------------------------------------------ the verdict

    /** The rules. Pure: it reads only [f], so the tests feed it frames and check the words. The first line is the headline of the layer. */
    fun diagnose(f: Facts): List<String> {
        val out = ArrayList<String>()
        val busy = if (f.gapAvg > 0.0) f.drawAvg / f.gapAvg else 0.0
        out.add(
            f.layer + ": " + f0(f.fps) + " fps, frame " + f1(f.gapAvg) + " ms on average, p95 " + f.gapP95 + " ms, p99 " + f.gapP99 + " ms, worst " + f0(f.gapMax) +
                " ms, " + f1(f.over34Pct) + "% of frames over 34 ms (" + f.frames + " frames in " + f0(f.seconds) + " s)"
        )
        if (f.frames < MIN_FRAMES) {
            out.add("Only " + f.frames + " frames so far: too few to judge. Play longer with the camera moving, then read again.")
            return out
        }
        val smooth = f.gapAvg <= 18.5 && f.over34Pct < 2.0
        // a draw longer than one 60 Hz refresh (16.7 ms) is shown on the next refresh, so the frame is two refreshes long although the GL thread was not busy all of it
        val vsyncBound = f.drawAvg >= 14.0 && f.skipsPerFrame < 0.5
        val steadyCap = f.gapP95 - f.gapAvg < 6.0 && f.gapAvg >= 28.0 && f.gapAvg <= 38.0 && busy < 0.7 && !vsyncBound
        when {
            smooth -> out.add("Smooth: a frame arrives about every " + f1(f.gapAvg) + " ms and almost none are slow.")
            steadyCap -> out.add(
                "Steady frame cap: the frame time is even at " + f1(f.gapAvg) + " ms while the GL thread draws for only " + f1(f.drawAvg) +
                    " ms. This is a cap (a 30 fps game, the quality tier or heat), not lag."
            )
            busy >= 0.7 || vsyncBound -> {
                val swapShare = if (f.drawAvg > 0.0) f.swapAvg / f.drawAvg else 0.0
                val sceneShare = if (f.drawAvg > 0.0) f.sceneAvg / f.drawAvg else 0.0
                val prep = f.collectAvg + f.groupAvg
                out.add("The GL thread is busy " + share(busy) + "% of every frame (draw " + f1(f.drawAvg) + " ms of " + f1(f.gapAvg) + " ms): the cost is rendering, not waiting.")
                if (f.drawAvg > 16.7 && busy < 0.7) {
                    out.add("A draw over 16.7 ms misses one display refresh and is shown on the next, so the frame time jumps to two refreshes (about 33 ms). Getting the draw under 16.7 ms is what brings back 60 fps.")
                }
                if (swapShare >= 0.35) {
                    out.add(
                        "Bottleneck: GPU. " + f1(f.swapAvg) + " ms of each draw (" + share(swapShare) + "%) is the buffer swap waiting for the GPU. " +
                            "Cheaper pixels help most: lower the resolution, fewer lights (Medium or Low tier), a simpler fragment shader, fewer big overlapping triangles."
                    )
                } else if (f.sceneAvg > 0.0 && prep >= 3.0 && prep >= 0.3 * f.sceneAvg) {
                    out.add(
                        "Bottleneck: CPU scene preparation. Collecting, sorting and grouping take " + f1(prep) + " ms per frame for " + f0(f.objsAvg) +
                            " objects. Draw fewer objects, hide far ones, set a draw distance, keep static pieces in one model."
                    )
                } else if (sceneShare >= 0.6) {
                    out.add(
                        "Bottleneck: draw calls. The scene draw takes " + f1(f.sceneAvg) + " ms for " + f0(f.drawsAvg) + " draw calls and " + f0(f.callsAvg) +
                            " GL calls (" + f0(f.objsAvg) + " objects). The driver spends the time sending work. Share models and materials so objects group into instanced calls."
                    )
                } else {
                    out.add(
                        "Bottleneck: the GL thread outside the scene draw (" + f1(maxOf(0.0, f.drawAvg - f.sceneAvg)) +
                            " ms per frame: a full-screen shader pass, the upscale blit or the swap set-up). Check the resolution step and any full-screen shader."
                    )
                }
            }
            busy < 0.45 -> {
                out.add("The GL thread is busy only " + share(busy) + "% of each frame (draw " + f1(f.drawAvg) + " ms of " + f1(f.gapAvg) + " ms): rendering is not the limit.")
                if (f.skipsPerFrame >= 0.5) {
                    out.add(
                        "Bottleneck: the script. The loop found nothing new to draw " + f1(f.skipsPerFrame) + " times per frame, so the game changes the scene less often than " +
                            "the display wants. Read the Lua profile and the scene call lines of the report for the slow function."
                    )
                } else {
                    out.add(
                        "Frames are spaced by something else: a frame cap (tier " + f.tier + ", heat " + f.heatMax + "), vsync, or a busy main thread. " +
                            "Check the UI frame lines of the report."
                    )
                }
            }
            else -> out.add(
                "Mixed: the GL thread is busy " + share(busy) + "% of each frame (draw " + f1(f.drawAvg) + " ms, frame " + f1(f.gapAvg) +
                    " ms). Both the draw cost and the time between scene updates count. Lower the draw cost first, then look at how often the script updates the scene."
            )
        }
        if (f.over50 > 0 || f.gapP99 > 2.0 * f.gapAvg + 5.0) {
            out.add("Spikes: " + f.over50 + " frames over 50 ms, p99 " + f.gapP99 + " ms, worst " + f0(f.gapMax) + " ms. The worst frames list says what each one was.")
        }
        if (f.scaleAvg in 1.0..96.0) {
            out.add("The resolution ran at " + f0(f.scaleAvg) + "% on average: the engine (or a RES lock) already lowered the picture.")
        }
        if (f.heatMax > 0) {
            out.add("The phone reported heat level " + f.heatMax + ": heat lowers the frame rate and the resolution.")
        }
        if (f.idleGaps > 0) {
            out.add(f.idleGaps.toString() + " idle gaps (a still scene with nothing to draw) were left out of the frame times.")
        }
        return out
    }

    /**
     * 12.2.0 beta 31: what the layers cost together. Each layer draws on its own thread ("mod-gl", one per layer), so a second layer does not take
     * time from the first one's thread, but the threads share the GPU and the CPU cores. Beta 30 judged every layer alone and said nothing of a
     * second layer that draws no objects and still costs. Only for two layers or more.
     */
    fun diagnoseAll(all: List<Facts>): List<String> {
        val out = ArrayList<String>()
        if (all.size < 2) return out
        var totalMs = 0.0
        val parts = ArrayList<String>()
        for (f in all) {
            val perSec = f.drawAvg * f.fps
            totalMs += perSec
            parts.add(f.layer + " " + f0(perSec) + " ms")
        }
        out.add("All layers together spend " + f0(totalMs) + " ms of draw time per second (" + parts.joinToString(", ") + "). Each layer draws on its own thread, and the threads share the GPU and the CPU cores.")
        for (f in all) {
            val own = f.drawAvg * f.fps / 1000.0
            if (f.objsAvg < 1.0 && own >= 0.10) {
                out.add(
                    "Layer " + f.layer + " draws no objects, yet its thread is busy " + share(own) + "% of the time (" + f1(f.drawAvg) + " ms per frame at " + f0(f.fps) +
                        " fps). Test with it off: its cost is shared with the layers that matter."
                )
            }
        }
        return out
    }

    /** What a slow frame was, from its own numbers. */
    fun cause(s: Spike): String = when {
        s.gapMs > 0.0 && s.swapMs >= 0.5 * s.gapMs -> "GPU stall (the swap waited)"
        // 12.2.0 beta 81: the thread's own CPU time says whether a long draw was work or waiting
        s.cpuMs >= 0.0 && s.drawMs >= 60.0 && s.drawMs >= 0.7 * s.gapMs && s.cpuMs < 0.35 * s.drawMs ->
            "starved (the GL thread worked " + f0(s.cpuMs) + " ms of its " + f0(s.drawMs) + " ms: it waited for CPU time, a lock or the driver)"
        s.drawMs >= 0.7 * s.gapMs && s.sceneMs > 0.0 && s.prepMs >= 4.0 && s.prepMs >= 0.4 * s.sceneMs -> "scene preparation"
        s.drawMs >= 0.7 * s.gapMs -> "heavy draw"
        s.skips >= 3 -> "scene not updated (script or load)"
        else -> "outside the draw (load, garbage collection, main thread or another app)"
    }

    // ------------------------------------------------------------------------------------------------ the text

    /** The verdict of one layer, or of every layer (the costliest first). */
    @Synchronized
    fun verdictText(layerId: String? = null): String {
        if (layers.isEmpty()) return EMPTY_TEXT
        val picked: List<Layer> = if (layerId != null) listOfNotNull(pick(layerId)) else layers.values.sortedByDescending { it.total.drawSum }
        if (picked.isEmpty()) return notFound(layerId)
        val sb = StringBuilder()
        for (l in picked) {
            val lines = diagnose(factsOf(l))
            for (i in lines.indices) sb.append(if (i == 0) "" else "  ").append(lines[i]).append('\n')
        }
        if (layerId == null) {
            val together = diagnoseAll(picked.map { factsOf(it) })
            for (line in together) sb.append("  ").append(line).append('\n')
        }
        return sb.toString().trimEnd()
    }

    /** Where the GL thread's time went, per layer. */
    @Synchronized
    fun layersText(layerId: String? = null): String {
        if (layers.isEmpty()) return EMPTY_TEXT
        val picked: List<Layer> = if (layerId != null) listOfNotNull(pick(layerId)) else layers.values.sortedByDescending { it.total.drawSum }
        if (picked.isEmpty()) return notFound(layerId)
        val sb = StringBuilder()
        for (l in picked) {
            val f = factsOf(l)
            val rest = maxOf(0.0, f.drawAvg - f.sceneAvg - f.snapAvg - f.swapAvg)
            sb.append(l.id).append(" (").append(screenWord(l)).append(", tier ").append(f.tier).append("): ")
                .append(f.frames).append(" frames over ").append(f0(f.seconds)).append(" s\n")
            sb.append("  frame: avg ").append(f1(f.gapAvg)).append(" ms, p95 ").append(f.gapP95).append(", p99 ").append(f.gapP99).append(", worst ").append(f0(f.gapMax))
                .append(", over 34 ms ").append(f1(f.over34Pct)).append("%, over 50 ms ").append(f.over50).append(", idle gaps ").append(f.idleGaps).append('\n')
            sb.append("  GL thread: draw avg ").append(f1(f.drawAvg)).append(" ms, p95 ").append(f.drawP95).append(", worst ").append(f0(f.drawMax))
                .append(" = scene ").append(f1(f.sceneAvg)).append(" (collect ").append(f1(f.collectAvg)).append(", sort and groups ").append(f1(f.groupAvg))
                .append(") + snapshot ").append(f1(f.snapAvg)).append(" + swap ").append(f1(f.swapAvg)).append(" + rest ").append(f1(rest)).append('\n')
            if (l.cpuDrawSum > 0.0) {
                sb.append("  GL thread CPU: ").append(f0(100.0 * (l.cpuSum / l.cpuDrawSum).coerceIn(0.0, 1.0))).append("% of its draw time was its own CPU work, the rest was waiting (for the GPU, the driver, a lock or the CPU itself)\n")
            }
            sb.append("  per frame: ").append(f0(f.objsAvg)).append(" objects, ").append(f0(f.drawsAvg)).append(" draw calls, ").append(f0(f.callsAvg))
                .append(" GL calls, ").append(f1(f.skipsPerFrame)).append(" idle passes waiting for the script\n")
            sb.append("  picture: resolution ").append(f0(f.scaleAvg)).append("% on average, heat level ").append(f.heatMax).append('\n')
        }
        return sb.toString().trimEnd()
    }

    /** 12.2.0 beta 31: where the frames were drawn. Beta 30 printed the state of the last frame, so a report shared after closing the game said "not on the game screen". */
    private fun screenWord(l: Layer): String {
        val n = l.total.n.toLong()
        val pct = if (n > 0L) (100L * l.gameFrames / n).toInt() else 0
        return when {
            pct >= 95 -> "on the game screen"
            pct <= 5 -> "not on the game screen"
            else -> "on the game screen for $pct% of its frames"
        }
    }

    private fun gcNote(l: Layer?, atMs: Long): String {
        if (l == null) return ""
        val sec = atMs / 1000L
        val i = l.buckets.indexOfFirst { it.sec == sec }
        if (i < 0 || i + 1 >= l.buckets.size) return ""
        val runs = l.buckets[i + 1].gcRuns - l.buckets[i].gcRuns
        val ms = l.buckets[i + 1].gcMs - l.buckets[i].gcMs
        return if (runs > 0L) " | the garbage collector ran $runs time(s), $ms ms, in that second" else ""
    }

    /** The slowest frames with their numbers and a cause each. */
    @Synchronized
    fun worstText(limit: Int = 20, layerId: String? = null): String {
        val list = spikes.filter { layerId == null || it.layer.equals(layerId, ignoreCase = true) }.take(limit)
        if (list.isEmpty()) return if (layers.isEmpty()) EMPTY_TEXT else "No frame was slower than " + f0(SPIKE_MIN_MS) + " ms."
        val nowMs = clock()
        val sb = StringBuilder("Worst frames, slowest first (ago, layer, frame time, then where the GL thread's time went):\n")
        for (s in list) {
            sb.append("  -").append((nowMs - s.atMs) / 1000L).append("s ").append(s.layer).append(' ').append(f0(s.gapMs)).append(" ms: draw ").append(f1(s.drawMs))
                .append(" (scene ").append(f1(s.sceneMs)).append(", prep ").append(f1(s.prepMs)).append(", swap ").append(f1(s.swapMs)).append("), idle passes ").append(s.skips)
                .append(", ").append(s.objs).append(" objects, ").append(s.draws).append(" draws").append(if (s.cpuMs >= 0.0) ", thread CPU " + f1(s.cpuMs) + " ms" else "")
                .append(" -> ").append(cause(s)).append(gcNote(layers[s.layer], s.atMs)).append('\n')
        }
        return sb.toString().trimEnd()
    }

    /** One row per second, newest last. */
    @Synchronized
    fun timelineText(seconds: Int = 30, layerId: String? = null): String {
        if (layers.isEmpty()) return EMPTY_TEXT
        val l = pick(layerId) ?: return notFound(layerId)
        val nowSec = clock() / 1000L
        val from = maxOf(0, l.buckets.size - seconds.coerceIn(1, MAX_SECONDS))
        val sb = StringBuilder()
        sb.append("Timeline of ").append(l.id).append(" (one row per second, newest last; ago = seconds back, gap and draw in ms, scene and swap are averages, res = resolution %, gc = collections in that second, heap in MB):\n")
        sb.append(" ago  fps  gap avg  gap max  draw avg  draw max  scene  swap  objs  draws  res  heat  heap  gc\n")
        for (i in from until l.buckets.size) {
            val b = l.buckets[i]
            val n = if (b.n > 0) b.n.toDouble() else 1.0
            val g = if (b.gaps > 0) b.gaps.toDouble() else 1.0
            val gc = if (i + 1 < l.buckets.size) l.buckets[i + 1].gcRuns - b.gcRuns else 0L
            sb.append(String.format(Locale.US, "%4ds %4d %8.1f %8.1f %9.1f %9.1f %6.1f %5.1f %5.0f %6.0f %3d%% %5d %5d %3d",
                nowSec - b.sec, b.n, b.gapSum / g, b.gapMax, b.drawSum / n, b.drawMax, b.sceneSum / n, b.swapSum / n, b.objs / n, b.draws / n, b.scale, b.heat, b.heapMb, gc))
            for (m in marks) if (m.atMs / 1000L == b.sec) sb.append("  <- ").append(m.label)
            sb.append('\n')
        }
        return sb.toString().trimEnd()
    }

    @Synchronized
    fun marksText(): String {
        if (marks.isEmpty()) return ""
        val nowMs = clock()
        return "Marks: " + marks.joinToString("; ") { "-" + ((nowMs - it.atMs) / 1000L) + "s " + it.label }
    }

    /** The block for the diagnostic report: verdict, where the time went, the worst frames and the last 20 seconds. Null when nothing was recorded. */
    @Synchronized
    fun reportBlock(): String? {
        if (layers.isEmpty()) return null
        val sb = StringBuilder("Bottleneck finder (flight recorder: every 3D frame, nothing skipped, no switch needed):\n")
        sb.append(verdictText(null)).append("\n\n")
        sb.append(layersText(null)).append("\n\n")
        sb.append(worstText(8, null)).append("\n\n")
        sb.append(timelineText(20, null))
        val m = marksText()
        if (m.isNotEmpty()) sb.append('\n').append(m)
        return sb.toString()
    }
}
