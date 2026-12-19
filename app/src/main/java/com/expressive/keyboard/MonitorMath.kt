package com.expressive.keyboard

/**
 * 12.2.0 beta 78: the parsing behind the live monitor (LiveMonitor). No Android classes here, so a plain JVM test runs it (MonitorMathTest).
 * Every function answers null when the text is not what it expects, so a phone with other files shows "not readable" and never a wrong number.
 */
internal object MonitorMath {
    /** The first "cpu " line of /proc/stat as [busy ticks, all ticks]. Idle and iowait count as not busy. */
    fun parseCpuLine(text: String): LongArray? {
        val line = text.lineSequence().firstOrNull { it.startsWith("cpu ") } ?: return null
        val nums = line.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (nums.size < 4) return null
        val idle = nums[3] + (if (nums.size > 4) nums[4] else 0L)
        val total = nums.take(8).sum()
        return longArrayOf(total - idle, total)
    }

    /** Percent busy between two [parseCpuLine] results; null when the counters did not move forward. */
    fun percent(prev: LongArray?, cur: LongArray?): Int? {
        if (prev == null || cur == null) return null
        val total = cur[1] - prev[1]
        val busy = cur[0] - prev[0]
        if (total <= 0L || busy < 0L) return null
        return (busy * 100L / total).toInt().coerceIn(0, 100)
    }

    class ThreadTicks(val name: String, val ticks: Long)

    /** One /proc/<pid>/task/<tid>/stat: the thread name and user plus system ticks. The name sits in brackets and may hold spaces. */
    fun parseThreadStat(text: String): ThreadTicks? {
        val open = text.indexOf('(')
        val close = text.lastIndexOf(')')
        if (open < 0 || close < open) return null
        val rest = text.substring(close + 1).trim().split(' ')
        // after the name the fields start at field 3 (state), so utime (field 14) is rest[11] and stime (field 15) is rest[12]
        if (rest.size < 13) return null
        val u = rest[11].toLongOrNull() ?: return null
        val s = rest[12].toLongOrNull() ?: return null
        return ThreadTicks(text.substring(open + 1, close), u + s)
    }

    /** Percent of one core that [dTicks] ticks are, in [dtMs] milliseconds at [hz] ticks a second. A process with several busy threads goes over 100. */
    fun busyPercent(dTicks: Long, dtMs: Long, hz: Int): Int {
        if (dTicks <= 0L || dtMs <= 0L || hz <= 0) return 0
        return (dTicks * 100_000L / (dtMs * hz)).toInt()
    }

    /** The same for one thread, which can never use more than one core. */
    fun threadPercent(dTicks: Long, dtMs: Long, hz: Int): Int = busyPercent(dTicks, dtMs, hz).coerceIn(0, 100)

    /** The first whole number of a GPU load file, when it is 0 to 100. */
    fun parseLoad(text: String): Int? {
        val m = Regex("\\d+").find(text) ?: return null
        val v = m.value.toIntOrNull() ?: return null
        return if (v in 0..100) v else null
    }

    /** Vulkan version that Android stores in a feature (major in the top bits, minor in the middle), as "1.1". */
    fun vulkanText(encoded: Int): String = "" + (encoded shr 22) + "." + ((encoded shr 12) and 0x3ff)

    /** A window of the newest [count] values. */
    fun tail(values: List<Float>, count: Int): List<Float> = if (values.size <= count) values else values.subList(values.size - count, values.size)
}
