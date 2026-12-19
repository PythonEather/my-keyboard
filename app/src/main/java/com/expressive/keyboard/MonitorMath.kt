package com.expressive.keyboard

import java.util.Locale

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

    // ------------------------------------------------------------------------------------------------ 12.2.0 beta 79

    // Positions in the array that memArray gives (kilobytes, -1 when the phone has no such line in /proc/meminfo).
    const val MEM_TOTAL = 0
    const val MEM_AVAIL = 1
    const val MEM_FREE = 2
    const val MEM_BUFFERS = 3
    const val MEM_CACHED = 4
    const val MEM_SWAP_TOTAL = 5
    const val MEM_SWAP_FREE = 6
    const val MEM_SWAP_CACHED = 7
    const val MEM_ACTIVE = 8
    const val MEM_INACTIVE = 9
    const val MEM_SHMEM = 10
    const val MEM_SLAB = 11
    const val MEM_ANON = 12
    const val MEM_MAPPED = 13
    const val MEM_DIRTY = 14
    const val MEM_COUNT = 15

    private val MEM_KEYS = arrayOf(
        "MemTotal", "MemAvailable", "MemFree", "Buffers", "Cached", "SwapTotal", "SwapFree", "SwapCached",
        "Active", "Inactive", "Shmem", "Slab", "AnonPages", "Mapped", "Dirty"
    )
    private val NUMBER = Regex("\\d+")

    /** /proc/meminfo as kilobytes in the order of the MEM_ constants, -1 for a line the phone does not have. Null when it is not a meminfo text. */
    fun memArray(text: String): LongArray? {
        val m = HashMap<String, Long>()
        for (line in text.lineSequence()) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val v = NUMBER.find(line, colon)?.value?.toLongOrNull() ?: continue
            m[line.substring(0, colon).trim()] = v
        }
        val total = m["MemTotal"] ?: return null
        if (total <= 0L) return null
        val out = LongArray(MEM_COUNT) { m[MEM_KEYS[it]] ?: -1L }
        // old kernels have no MemAvailable: free memory plus what can be dropped
        if (out[MEM_AVAIL] < 0L && out[MEM_FREE] >= 0L) out[MEM_AVAIL] = out[MEM_FREE] + maxOf(out[MEM_BUFFERS], 0L) + maxOf(out[MEM_CACHED], 0L)
        return out
    }

    /** The same array when /proc/meminfo cannot be read and only Android's own total and available memory (in MiB) are known. */
    fun memFromTotals(totalMb: Int, freeMb: Int): LongArray {
        val out = LongArray(MEM_COUNT) { -1L }
        if (totalMb > 0) {
            out[MEM_TOTAL] = totalMb * 1024L
            out[MEM_AVAIL] = freeMb.coerceAtLeast(0) * 1024L
        }
        return out
    }

    /** The sum of two kilobyte values where either may be unknown (-1); -1 when both are. */
    fun sumKb(a: Long, b: Long): Long = if (a < 0L && b < 0L) -1L else maxOf(a, 0L) + maxOf(b, 0L)

    // Decimal units, like DevCheck: 2772 MiB of RAM is shown as 2.91 GB.
    fun gb(kb: Long): Float = (kb * 1024.0 / 1e9).toFloat()
    fun mb(kb: Long): Float = (kb * 1024.0 / 1e6).toFloat()
    fun gbText(kb: Long): String = if (kb < 0L) "-" else String.format(Locale.US, "%.2f", kb * 1024.0 / 1e9)
    fun mbText(kb: Long): String = if (kb < 0L) "-" else Math.round(kb * 1024.0 / 1e6).toString()

    /** Groups of core numbers that have the same top clock, in the order of their first core: a phone with 2.3 GHz and 1.8 GHz cores gives two groups. */
    fun clusters(maxMhz: IntArray): List<IntArray> {
        if (maxMhz.isEmpty()) return emptyList()
        val order = ArrayList<Int>()
        for (m in maxMhz) if (!order.contains(m)) order.add(m)
        return order.map { v -> maxMhz.indices.filter { maxMhz[it] == v }.toIntArray() }
    }

    /** "cpu0-3" for cores 0 to 3, "cpu5" for one core, "cpu0,1,4" when the numbers are not in a row. */
    fun coreLabel(cores: IntArray): String {
        if (cores.isEmpty()) return "cpu"
        if (cores.size == 1) return "cpu" + cores[0]
        var inRow = true
        for (k in 1 until cores.size) if (cores[k] != cores[k - 1] + 1) inRow = false
        return if (inRow) "cpu" + cores[0] + "-" + cores[cores.size - 1] else "cpu" + cores.joinToString(",")
    }

    /** Percent busy of one core when it sat in idle states for [idleDeltaUs] of the [wallUs] microseconds that passed; null for a counter that went backwards. */
    fun idleLoad(idleDeltaUs: Long, wallUs: Long): Int? {
        if (wallUs <= 0L || idleDeltaUs < 0L) return null
        val idle = minOf(idleDeltaUs, wallUs)
        return (100L - idle * 100L / wallUs).toInt().coerceIn(0, 100)
    }

    /** The mean of the loads of [cores] that are known (not -1); -1 when none is. */
    fun averageLoad(loads: IntArray, cores: IntArray): Int {
        var sum = 0
        var n = 0
        for (c in cores) if (c >= 0 && c < loads.size && loads[c] >= 0) { sum += loads[c]; n++ }
        return if (n == 0) -1 else (sum + n / 2) / n
    }

    /**
     * One sentence for whoever reads a report: does a slowdown come from this app? [appAvg] and [sysAvg] are percents of the whole phone
     * (-1 when unknown), [clockPct] is the average clock of all cores as a percent of their top clock (-1 when unknown).
     * It never says more than the numbers allow: when the load of other apps cannot be read it says so, and it only says "suggests".
     */
    fun verdict(appAvg: Int, sysAvg: Int, clockPct: Int, ru: Boolean): String {
        fun t(en: String, ruText: String): String = if (ru) ruText else en
        if (appAvg < 0) return t(
            "This app's CPU use could not be read, so there is no verdict.",
            "Нагрузку этого приложения прочитать не удалось, вывода нет."
        )
        if (sysAvg >= 0) {
            if (sysAvg < 25) return t(
                "The phone's CPU is mostly idle ($sysAvg% overall, this app $appAvg%). A slowdown is not caused by CPU load.",
                "Процессор телефона почти не занят (всего $sysAvg%, это приложение $appAvg%). Тормоза не из-за нагрузки на процессор."
            )
            if (appAvg * 2 >= sysAvg) return t(
                "This app is a large part of the CPU load (this app $appAvg% of $sysAvg% overall).",
                "Это приложение даёт большую часть нагрузки (приложение $appAvg% из $sysAvg% всего)."
            )
            return t(
                "Most of the CPU load comes from outside this app (overall $sysAvg%, this app $appAvg%): other apps or the system are busy.",
                "Основная нагрузка идёт не от этого приложения (всего $sysAvg%, приложение $appAvg%): заняты другие приложения или система."
            )
        }
        if (appAvg < 15 && clockPct >= 70) return t(
            "Whole-phone CPU load cannot be read on this phone (Android blocks it). The cores run at about $clockPct% of their top clock while this app uses only $appAvg%, which suggests something else is using the CPU. This cannot be confirmed from inside the app.",
            "Общую нагрузку этого телефона прочитать нельзя (Android её скрывает). Ядра работают примерно на $clockPct% максимальной частоты, а это приложение занимает только $appAvg%: похоже, процессор грузит что-то другое. Из приложения это подтвердить нельзя."
        )
        if (appAvg < 15 && clockPct in 0..40) return t(
            "This app uses only $appAvg% and the clocks are low, so the CPU is probably not the bottleneck. Whole-phone CPU load cannot be read on this phone.",
            "Это приложение занимает только $appAvg%, частоты низкие, поэтому процессор, скорее всего, не узкое место. Общую нагрузку этого телефона прочитать нельзя."
        )
        return t(
            "Whole-phone CPU load cannot be read on this phone (Android blocks it), so the share of other apps is unknown. This app used $appAvg%.",
            "Общую нагрузку этого телефона прочитать нельзя (Android её скрывает), поэтому доля других приложений неизвестна. Это приложение заняло $appAvg%."
        )
    }

    /** The battery current in mA from what BatteryManager gives: microamps on most phones, milliamps on some (10000 or more is taken as microamps). [Int.MIN_VALUE] when not given. */
    fun currentMa(raw: Int): Int = if (raw == Int.MIN_VALUE || raw == 0) Int.MIN_VALUE else if (Math.abs(raw) >= 10000) raw / 1000 else raw

    /** A window of the newest [count] values. */
    fun tail(values: List<Float>, count: Int): List<Float> = if (values.size <= count) values else values.subList(values.size - count, values.size)
}
