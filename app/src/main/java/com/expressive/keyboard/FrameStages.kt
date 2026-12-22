package com.expressive.keyboard

import java.util.Locale

/**
 * 12.2.0 beta 99: where the time of a 3D frame goes and what happens to the objects in it, averaged over the frames of one renderer
 * (the first frames, which load the models, are left out). Only the GL thread of that renderer touches an instance.
 */
internal class FrameStages {
    // filled in during one frame
    var mergeNs = 0L
    var hidden = 0
    var merged = 0
    var far = 0
    var tiny = 0
    var outOfView = 0
    var shadowNs = 0L
    var shadowDraws = 0
    var skyNs = 0L
    var drawSources = ""

    // since the renderer started
    var built = 0
    var dropped = 0

    private var seenFrames = 0
    private var frames = 0
    private val ns = LongArray(5)   // whole, merge, objects, sort and groups, draw calls
    private val sums = LongArray(9)
    private var uploadNs = 0L
    private var shadowSum = 0L
    private var shadowDrawSum = 0L
    private var skySum = 0L
    private var census = ""

    fun startFrame() {
        mergeNs = 0L
        hidden = 0; merged = 0; far = 0; tiny = 0; outOfView = 0
        shadowNs = 0L; shadowDraws = 0; skyNs = 0L
    }

    fun wantsCensus(): Boolean = frames % 120 == 1

    fun setCensus(text: String) { census = text }

    /** Adds the frame; returns the new report text now and then, else null. */
    fun endFrame(wholeNs: Long, collectNs: Long, groupNs: Long, upload: Long, objects: Int, surfaces: Int, draws: Int, calls: Int): String? {
        if (surfaces == 0 || seenFrames++ < SKIP) return null
        frames++
        ns[0] += wholeNs
        ns[1] += mergeNs
        ns[2] += collectNs - mergeNs
        ns[3] += groupNs
        ns[4] += wholeNs - collectNs - groupNs
        val now = intArrayOf(objects, hidden, merged, far, tiny, outOfView, surfaces, draws, calls)
        for (k in now.indices) sums[k] += now[k].toLong()
        uploadNs += upload
        shadowSum += shadowNs
        shadowDrawSum += shadowDraws.toLong()
        skySum += skyNs
        return if (frames % 30 == 0) text() else null
    }

    private fun ms(total: Long): String = String.format(Locale.US, "%.2f", total / 1_000_000.0 / frames)
    private fun avg(k: Int): Long = sums[k] / frames

    private fun text(): String =
        "===== FRAME STAGES (3D layer with objects, average of $frames frames) =====\n" +
            "GL thread, one frame without the swap: ${ms(ns[0])} ms = merge check ${ms(ns[1])} + object loop ${ms(ns[2])} + sort and groups ${ms(ns[3])}" +
            " + shadows, sky and draw calls ${ms(ns[4])} (model uploads inside the object loop: ${ms(uploadNs)})\n" +
            "Of the last part: shadow pass ${ms(shadowSum)} ms (${shadowDrawSum / frames} draw calls), sky ${ms(skySum)} ms, the rest is the main drawing\n" +
            "Objects per frame: ${avg(0)} in the scene = ${avg(1)} hidden, ${avg(2)} in merged buffers, ${avg(3)} beyond draw distance, ${avg(4)} tiny, ${avg(5)} out of view, the rest drawn\n" +
            "Surfaces ${avg(6)}, draw calls ${avg(7)}, GL calls ${avg(8)}\n" +
            "Merged groups since the start: $built made, $dropped dropped\n" +
            drawSources +
            census

    private companion object {
        const val SKIP = 60
    }
}
