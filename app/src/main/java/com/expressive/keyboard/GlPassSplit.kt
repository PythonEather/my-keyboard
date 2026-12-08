package com.expressive.keyboard

import android.os.SystemClock

/**
 * 12.1.0 beta 43: with the 3D pass split switch on, the graphics chip is drained (glFinish) after each pass of a 3D layer, so the time
 * of each pass is the chip's own time. Averages per frame, by resolution. Frames run slower while it is on.
 */
internal object GlPassSplit {
    private class Row { var n = 0; var bg = 0.0; var scene = 0.0; var last = 0.0; var swap = 0.0 }
    private val rows = LinkedHashMap<String, Row>()

    @Synchronized fun frame(layer: String, percent: Int, scalePct: Int, bgNs: Long, sceneNs: Long, lastNs: Long, swapNs: Long) {
        if (!GameHost.attached || SystemClock.elapsedRealtime() - GameHost.launchAt < 30_000L) return
        val key = "$layer at $percent% (layer scale $scalePct%)"
        val r = rows[key] ?: if (rows.size < 12) Row().also { rows[key] = it } else return
        r.n++
        r.bg += bgNs / 1e6
        r.scene += sceneNs / 1e6
        r.last += lastNs / 1e6
        r.swap += swapNs / 1e6
    }

    @Synchronized fun reset() = rows.clear()

    @Synchronized fun line(): String? {
        if (rows.isEmpty()) return null
        return "3D pass split (test, the chip is drained after each pass so frames run slower; game screen, first 30 s of each open skipped):" + rows.entries.joinToString("") { (key, r) ->
            String.format(java.util.Locale.US, "\n  %s: %d frames, average per frame: background %.1f ms, 3D scene %.1f ms, last pass %.1f ms, swap %.1f ms",
                key, r.n, r.bg / r.n, r.scene / r.n, r.last / r.n, r.swap / r.n)
        }
    }
}
