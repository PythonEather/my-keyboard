package com.expressive.keyboard

import android.os.SystemClock

/** 12.1.0 beta 42: times between the frames a 3D layer really shows on a game screen, by layer and resolution. */
internal object GlPlayStats {
    private class Row { val ms = IntArray(1000); var n = 0; var sum = 0.0; var draw = 0.0; var over34 = 0; var over50 = 0; var max = 0.0; var idle = 0 }
    private val rows = LinkedHashMap<String, Row>()

    /**
     * 12.2.0 beta 30: [skips] is how many idle passes the loop made since the previous frame. A gap of 100 ms or more after idle passes is a still
     * scene that had nothing to draw: it is counted as a wait of its own and not as a slow frame. The old rule dropped the frame after every idle
     * pass, which hid almost every frame of a game whose script updates the scene less often than the display refreshes.
     */
    @Synchronized fun frame(layer: String, percent: Int, scalePct: Int, gapNs: Long, drawNs: Long, skips: Int = 0) {
        if (!GameHost.attached || SystemClock.elapsedRealtime() - GameHost.launchAt < 30_000L) return
        val gap = gapNs / 1e6
        if (gap >= 1000.0) return
        val key = "$layer at $percent% (layer scale $scalePct%)"
        val r = rows[key] ?: if (rows.size < 24) Row().also { rows[key] = it } else return
        if (skips > 0 && gap >= 100.0) { r.idle++; return }
        r.n++; r.sum += gap; r.draw += drawNs / 1e6; r.ms[gap.toInt()]++
        if (gap > 34) r.over34++
        if (gap > 50) r.over50++
        if (gap > r.max) r.max = gap
    }

    @Synchronized fun reset() = rows.clear()

    @Synchronized fun line(): String? {
        if (rows.isEmpty()) return null
        return "3D frames (game screen, first 30 s of each open skipped):" + rows.entries.joinToString("") { (key, r) ->
            var seen = 0
            var p95 = 0
            while (p95 < 999) { seen += r.ms[p95]; if (seen >= r.n * 0.95) break; p95++ }
            String.format(java.util.Locale.US, "\n  %s: %d frames, %.1f fps, avg %.1f ms, p95 %d ms, over 34 ms %.1f%%, over 50 ms %d, longest %.0f ms, draw avg %.1f ms, still-scene waits %d",
                key, r.n, 1000.0 * r.n / r.sum, r.sum / r.n, p95, 100.0 * r.over34 / r.n, r.over50, r.max, r.draw / r.n, r.idle)
        }
    }
}
