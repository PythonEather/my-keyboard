package com.expressive.keyboard

/** Timing numbers for the diagnostics page: a fixed-size ring of samples and the usual summary. Pure logic, see DiagStatsTest. */
internal class TimingRing(private val capacity: Int = 256) {
    private val data = LongArray(capacity)
    private var next = 0
    private var filled = 0

    @Synchronized
    fun add(value: Long) {
        data[next] = value
        next = (next + 1) % capacity
        if (filled < capacity) filled++
    }

    @Synchronized
    fun clear() { next = 0; filled = 0 }

    @Synchronized
    fun snapshot(): LongArray = LongArray(filled) { data[(next - filled + it + capacity * 2) % capacity] }
}

internal data class TimingSummary(val count: Int, val avg: Double, val p95: Long, val max: Long) {
    companion object {
        val EMPTY = TimingSummary(0, 0.0, 0, 0)

        fun of(samples: LongArray): TimingSummary {
            if (samples.isEmpty()) return EMPTY
            val sorted = samples.sortedArray()
            val p95 = sorted[((sorted.size - 1) * 0.95).toInt()]
            return TimingSummary(samples.size, samples.average(), p95, sorted.last())
        }
    }
}
