package com.expressive.keyboard

import java.util.Locale

/** 12.3.0 beta 57: frame pacing numbers for the report. Counted for all GL layers of this process since it started or the settings changed. */
internal object GlPacing {
    private var drawn = 0L
    private var repeated = 0L
    private var missed = 0L
    private var wakes = 0L
    private var delaySumNs = 0L
    private var delayMaxNs = 0L
    private var lateWakes = 0L
    private var timeouts = 0L
    private var ownClock = false
    private var fps = 60
    private var peakHeapMb = 0L
    private var heapAt = 0L

    @Synchronized fun frame(repeat: Boolean, own: Boolean, target: Int) {
        drawn++
        if (repeat) repeated++
        ownClock = own
        fps = target
        val now = System.currentTimeMillis()
        if (now - heapAt >= 1000L) {
            heapAt = now
            val rt = Runtime.getRuntime()
            peakHeapMb = maxOf(peakHeapMb, (rt.totalMemory() - rt.freeMemory()) shr 20)
        }
    }

    @Synchronized fun missed(n: Long) {
        if (n > 0L) missed += n
    }

    @Synchronized fun woke(delayNs: Long) {
        val d = delayNs.coerceAtLeast(0L)
        wakes++
        delaySumNs += d
        if (d > delayMaxNs) delayMaxNs = d
        if (d > 4_000_000L) lateWakes++
    }

    @Synchronized fun timeout() {
        timeouts++
    }

    @Synchronized fun reset() {
        drawn = 0L; repeated = 0L; missed = 0L; wakes = 0L; delaySumNs = 0L
        delayMaxNs = 0L; lateWakes = 0L; timeouts = 0L; peakHeapMb = 0L; heapAt = 0L
    }

    @Synchronized fun line(): String? {
        if (drawn == 0L) return null
        val avg = if (wakes > 0L) delaySumNs / 1e6 / wakes else 0.0
        val maxHeap = Runtime.getRuntime().maxMemory() shr 20
        val clock = if (ownClock) "own thread" else "main thread"
        val warn = if (peakHeapMb * 100 >= maxHeap * 85) " (WARNING: nearly full)" else ""
        return String.format(
            Locale.US,
            "Frame pacing (last layer: %s vsync clock, target %d fps): %d frames drawn, %d display refreshes missed, " +
                "vsync delay avg %.1f ms, max %.1f ms, %d wake-ups over 4 ms late, %d vsync timeouts, " +
                "%d frames drawn with no new data from the script (animations still move in these)\nJava heap peak while drawing: %d/%d MB%s",
            clock, fps, drawn, missed, avg, delayMaxNs / 1e6, lateWakes, timeouts, repeated, peakHeapMb, maxHeap, warn
        )
    }
}

/** 12.3.0 beta 57: what a SurfaceView really did, to find out why it does not show inside the keyboard window. */
internal object GlSurfaceProbe {
    @Volatile var view: String? = null
    private val ok = java.util.concurrent.atomic.AtomicLong()
    private val failed = java.util.concurrent.atomic.AtomicLong()

    fun swap(done: Boolean) {
        if (done) ok.incrementAndGet() else failed.incrementAndGet()
    }

    fun reset() {
        view = null
        ok.set(0L)
        failed.set(0L)
    }

    fun line(): String? = view?.let { "SurfaceView probe: $it, ${ok.get()} frames swapped, ${failed.get()} swaps failed" }
}
