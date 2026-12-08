package com.expressive.keyboard

import android.os.SystemClock

/** 12.1.0 beta 42: times between the frames a 3D layer really shows on a game screen, by layer and resolution. */
internal object GlPlayStats {
    private class Row { val ms = IntArray(1000); var n = 0; var sum = 0.0; var draw = 0.0; var over34 = 0; var over50 = 0; var max = 0.0 }
    private val rows = LinkedHashMap<String, Row>()

    @Synchronized fun frame(layer: String, percent: Int, scalePct: Int, gapNs: Long, drawNs: Long) {
        if (!GameHost.attached || SystemClock.elapsedRealtime() - GameHost.launchAt < 30_000L) return
        val gap = gapNs / 1e6
        if (gap >= 1000.0) return
        val key = "$layer at $percent% (layer scale $scalePct%)"
        val r = rows[key] ?: if (rows.size < 24) Row().also { rows[key] = it } else return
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
            String.format(java.util.Locale.US, "\n  %s: %d frames, %.1f fps, avg %.1f ms, p95 %d ms, over 34 ms %.1f%%, over 50 ms %d, longest %.0f ms, draw avg %.1f ms",
                key, r.n, 1000.0 * r.n / r.sum, r.sum / r.n, p95, 100.0 * r.over34 / r.n, r.over50, r.max, r.draw / r.n)
        }
    }
}
