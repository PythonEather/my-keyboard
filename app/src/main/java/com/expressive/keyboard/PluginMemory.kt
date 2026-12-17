package com.expressive.keyboard

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/*
 * 12.2.0 beta 60, PocketLight: the memory budget.
 *
 * Before beta 60 a scene held at most 256 objects (4096 with instanced drawing), 1024 models and 4096 files, and instanced drawing made
 * at most 64 groups. Those numbers are gone. What a plugin may hold now depends on the phone's memory, like in Unity: the budget is an
 * eighth of the phone's RAM (between 128 MB and 1 GB, at most 384 MB for a 32-bit app), and it also shrinks when Android has little free
 * memory left. A plugin that reaches 95% of it is stopped on the spot (the out of memory notice, see PluginOom.kt) instead of taking the
 * whole app down when Android kills it, which is how the keyboard's safe mode treats a part that fails.
 *
 * What is counted, per plugin: the objects of its scenes (an estimate per object), the models on the GPU (real bytes of the buffers),
 * the pictures on the GPU (width times height times 4) and the Lua heap (the VM's own count). Everything else stays out, so the
 * numbers are a floor, not the whole truth. The budget is a share of the phone's RAM, so Android's own overhead stays in the other seven eighths.
 *
 * No Android classes here, so it is unit-tested on a plain JVM (PluginMemoryTest). The phone's numbers come in through [MemEnv].
 */

/** The decisions, as plain functions of numbers. */
internal object MemoryBudgetLogic {
    /** A plugin that uses this share of its budget is stopped. */
    const val TRIP_PERCENT = 95
    /** From this share the numbers say "close to the limit" (read_perf shows it so an AI can slow down before the stop). */
    const val WARN_PERCENT = 80
    const val MB = 1024L * 1024L
    const val MIN_BUDGET = 128L * MB
    const val MAX_BUDGET = 1024L * MB
    const val MAX_BUDGET_32 = 384L * MB
    /** What the budget is when the phone's memory is not known. */
    const val UNKNOWN_BUDGET = 256L * MB
    /** A plugin below this many bytes is never stopped because the phone is low on free memory (only the fixed budget can stop it). */
    const val FLOOR = 64L * MB
    /** What one scene object costs on the CPU side (the object, its maps and matrices), an estimate. */
    const val OBJECT_BYTES = 1_200L

    /** An eighth of the phone's RAM, between 128 MB and 1 GB (384 MB at most for a 32-bit app). [totalRamKb] is MemTotal in KB, 0 when unknown. */
    fun budgetBytes(totalRamKb: Long, is64Bit: Boolean): Long {
        if (totalRamKb <= 0L) return UNKNOWN_BUDGET
        val cap = if (is64Bit) MAX_BUDGET else MAX_BUDGET_32
        return (totalRamKb * 1024L / 8L).coerceIn(MIN_BUDGET, cap)
    }

    /**
     * The budget now: the fixed one, or less when the phone cannot give that much. [availBytes] is what Android says is free, [lowBytes] its
     * low-memory line; a quarter of what lies above the line stays in reserve. [usedBytes] (what the plugin holds now) is always allowed, and so
     * is [FLOOR], so another app that hogs memory never stops a small plugin. [availBytes] of 0 or less means unknown.
     */
    fun effective(budget: Long, usedBytes: Long, availBytes: Long, lowBytes: Long): Long {
        if (availBytes <= 0L) return budget
        val room = ((availBytes - lowBytes) * 3L / 4L).coerceAtLeast(0L)
        return minOf(budget, maxOf(FLOOR, usedBytes + room))
    }

    fun percent(used: Long, budget: Long): Int = if (budget <= 0L) 0 else (used * 100L / budget).coerceAtMost(999L).toInt()

    fun tripped(used: Long, budget: Long): Boolean = budget > 0L && used * 100L >= budget * TRIP_PERCENT

    fun mb(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / MB.toDouble())
}

/** What the phone says about its memory. [AndroidMemEnv] (PluginOom.kt) is the real one. */
internal interface MemEnv {
    /** MemTotal in KB, or 0. */
    fun totalKb(): Long
    fun is64Bit(): Boolean
    /** Free memory Android reports, in bytes, or 0 when unknown. */
    fun availBytes(): Long
    /** Android's low-memory line, in bytes, or 0. */
    fun lowBytes(): Long
}

/** The memory use of each plugin, the budget, and the stop at 95%. */
internal object PluginMemory {
    const val OBJECTS = "scene objects"
    const val MODELS = "models on the GPU"
    const val TEXTURES = "pictures on the GPU"
    const val LUA = "Lua heap"

    /** The text of the notice. The word is plugin, not mod. */
    const val MESSAGE = "Out of memory click for more details or contact the developer of this plugin"

    /** What a stopped plugin left behind, for the notice's details and for read_perf. */
    class Report(
        val pluginId: String,
        val atMs: Long,
        val usedBytes: Long,
        val budgetBytes: Long,
        val parts: Map<String, Long>,
        val objects: Int,
        val cause: String
    ) {
        val percent: Int get() = MemoryBudgetLogic.percent(usedBytes, budgetBytes)

        /** Plain lines: who, how much of what, and the reason. */
        fun text(name: String = pluginId): String = buildString {
            append("Plugin: ").append(name).append(" (").append(pluginId).append(")\n")
            append("Stopped because it reached ").append(percent).append("% of its memory budget (").append(MemoryBudgetLogic.TRIP_PERCENT).append("% stops a plugin).\n")
            append("Used ").append(MemoryBudgetLogic.mb(usedBytes)).append(" of ").append(MemoryBudgetLogic.mb(budgetBytes)).append(".\n")
            for ((k, v) in parts.entries.sortedByDescending { it.value }) if (v > 0L) append("  ").append(k).append(": ").append(MemoryBudgetLogic.mb(v)).append('\n')
            append("Scene objects: ").append(objects).append('\n')
            append("Last change: ").append(cause).append('\n')
            append("The plugin is switched off. The keyboard and the other plugins keep running. Switch the plugin on again on the Plugins page to run it again.")
        }
    }

    private class Plugin {
        /** "category|source" -> bytes. A source is one scene layer, or the plugin itself. */
        val parts = ConcurrentHashMap<String, Long>()
        /** Objects per scene layer. */
        val counts = ConcurrentHashMap<String, Int>()
        @Volatile var objects = 0
    }

    private val plugins = ConcurrentHashMap<String, Plugin>()
    private val stopped = ConcurrentHashMap.newKeySet<String>()
    private val reports = ConcurrentHashMap<String, Report>()

    @Volatile private var env: MemEnv? = null
    @Volatile private var fixedBudget = 0L
    @Volatile private var clock: () -> Long = { System.currentTimeMillis() }

    /** Called with the report of a plugin that has to stop. Set by the script engine. May be called from any thread. */
    @Volatile var tripHandler: ((Report) -> Unit)? = null

    /** On: a plugin is stopped at 95%. Always on; the field exists so a test can turn the stop off to look at the numbers. */
    @Volatile var guardOn = true

    fun configure(e: MemEnv?) {
        env = e
        fixedBudget = 0L
    }

    internal fun setClock(c: () -> Long) { clock = c }

    /** The fixed budget of this phone (the phone's free memory is not looked at here). */
    fun budget(): Long {
        val b = fixedBudget
        if (b > 0L) return b
        val e = env
        val v = if (e == null) MemoryBudgetLogic.UNKNOWN_BUDGET else MemoryBudgetLogic.budgetBytes(e.totalKb(), e.is64Bit())
        fixedBudget = v
        return v
    }

    /** The budget for a plugin that holds [used] bytes now: the fixed one, or less when the phone is low on free memory. */
    fun effectiveBudget(used: Long): Long {
        val e = env ?: return budget()
        return MemoryBudgetLogic.effective(budget(), used, e.availBytes(), e.lowBytes())
    }

    fun used(pluginId: String): Long {
        val p = plugins[pluginId] ?: return 0L
        var sum = 0L
        for (v in p.parts.values) sum += v
        return sum
    }

    /** Bytes per category (the sources of a category are added up). */
    fun breakdown(pluginId: String): Map<String, Long> {
        val p = plugins[pluginId] ?: return emptyMap()
        val out = LinkedHashMap<String, Long>()
        for ((k, v) in p.parts) {
            val cat = k.substringBefore('|')
            out[cat] = (out[cat] ?: 0L) + v
        }
        return out
    }

    fun isStopped(pluginId: String): Boolean = pluginId in stopped

    fun lastReport(pluginId: String): Report? = reports[pluginId]

    /** The newest report of any plugin, or null. */
    fun newestReport(): Report? = reports.values.maxByOrNull { it.atMs }

    /**
     * Records that [source] of [pluginId] now holds [bytes] in [category]. The same number again does nothing. Past 95% of the budget the
     * plugin is stopped once ([tripHandler]). Cheap enough for every frame. Ignored for a plugin that was already stopped.
     */
    fun set(pluginId: String, category: String, source: String, bytes: Long, cause: String = "") {
        if (pluginId.isEmpty() || pluginId in stopped) return
        val p = plugins.getOrPut(pluginId) { Plugin() }
        val key = "$category|$source"
        val now = bytes.coerceAtLeast(0L)
        val old = p.parts.put(key, now)
        if (old != null && old == now) return
        evaluate(pluginId, p, if (cause.isEmpty()) "$category of $source is now ${MemoryBudgetLogic.mb(bytes)}" else cause)
    }

    /** The objects of one scene layer: the count is kept for the notice, the bytes are an estimate. */
    fun setObjects(pluginId: String, source: String, count: Int) {
        if (pluginId.isEmpty() || pluginId in stopped) return
        val p = plugins.getOrPut(pluginId) { Plugin() }
        p.counts[source] = count
        var total = 0
        for (v in p.counts.values) total += v
        p.objects = total
        set(pluginId, OBJECTS, source, count.toLong() * MemoryBudgetLogic.OBJECT_BYTES, "$count objects in the scene of $source")
    }

    private fun evaluate(pluginId: String, p: Plugin, cause: String) {
        if (!guardOn) return
        val used = used(pluginId)
        val budget = effectiveBudget(used)
        if (!MemoryBudgetLogic.tripped(used, budget)) return
        if (!stopped.add(pluginId)) return
        val report = Report(pluginId, clock(), used, budget, breakdown(pluginId), p.objects, cause)
        reports[pluginId] = report
        tripHandler?.invoke(report)
    }

    /** Makes the plugin stop now whatever the numbers say (the Lua VM ran into its own limit). */
    fun stopNow(pluginId: String, cause: String) {
        if (pluginId.isEmpty() || !stopped.add(pluginId)) return
        val used = used(pluginId)
        val report = Report(pluginId, clock(), used, effectiveBudget(used), breakdown(pluginId), plugins[pluginId]?.objects ?: 0, cause)
        reports[pluginId] = report
        tripHandler?.invoke(report)
    }

    /** A plugin was (re)loaded: its numbers start from zero and it may be stopped again. */
    fun onLoaded(pluginId: String) {
        plugins.remove(pluginId)
        stopped.remove(pluginId)
    }

    /** The plugin is gone (switched off, removed): nothing is kept, the report stays for the notice. */
    fun onUnloaded(pluginId: String) {
        plugins.remove(pluginId)
    }

    fun reset() {
        plugins.clear()
        stopped.clear()
        reports.clear()
        env = null
        fixedBudget = 0L
        tripHandler = null
        guardOn = true
        clock = { System.currentTimeMillis() }
    }

    /** One line for the top of a read_perf answer: the budget and the plugins that use memory, with how close each is. */
    fun statusLine(): String {
        val ids = plugins.keys.filter { used(it) > 0L }.sorted()
        val head = "Memory budget " + MemoryBudgetLogic.mb(budget()) + " per plugin (stop at " + MemoryBudgetLogic.TRIP_PERCENT + "%)"
        if (ids.isEmpty() && reports.isEmpty()) return "$head, no plugin has reported memory yet."
        val sb = StringBuilder(head).append(": ")
        sb.append(ids.joinToString(", ") { id ->
            val u = used(id)
            val pc = MemoryBudgetLogic.percent(u, effectiveBudget(u))
            id + " " + MemoryBudgetLogic.mb(u) + " (" + pc + "%" + (if (pc >= MemoryBudgetLogic.WARN_PERCENT) ", close to the limit" else "") + ")"
        })
        val s = reports.keys.filter { it in stopped }.sorted()
        if (s.isNotEmpty()) {
            if (ids.isNotEmpty()) sb.append("; ")
            sb.append("STOPPED for memory: ").append(s.joinToString(", "))
        }
        return sb.append('.').toString()
    }

    /** The block for the diagnostic report: the budget, each plugin's numbers by category, and every stop. */
    fun reportBlock(): String {
        val sb = StringBuilder("Plugin memory (beta 60): budget ").append(MemoryBudgetLogic.mb(budget())).append(" per plugin, a plugin is stopped at ")
            .append(MemoryBudgetLogic.TRIP_PERCENT).append("%.\n")
        val e = env
        if (e != null) sb.append("Phone: ").append(e.totalKb() / 1024L).append(" MB RAM, ").append(if (e.is64Bit()) "64-bit" else "32-bit app")
            .append(", free ").append(MemoryBudgetLogic.mb(e.availBytes())).append(", low-memory line ").append(MemoryBudgetLogic.mb(e.lowBytes())).append(".\n")
        val ids = plugins.keys.sorted()
        if (ids.isEmpty()) sb.append("No plugin has reported memory.\n")
        for (id in ids) {
            val u = used(id)
            sb.append(id).append(": ").append(MemoryBudgetLogic.mb(u)).append(" of ").append(MemoryBudgetLogic.mb(effectiveBudget(u)))
                .append(" (").append(MemoryBudgetLogic.percent(u, effectiveBudget(u))).append("%), ").append(plugins[id]?.objects ?: 0).append(" objects: ")
                .append(breakdown(id).entries.joinToString(", ") { it.key + " " + MemoryBudgetLogic.mb(it.value) }).append('\n')
        }
        for (r in reports.values.sortedBy { it.atMs }) sb.append("STOPPED ").append(r.pluginId).append(" at ").append(r.percent).append("%: ").append(r.cause).append('\n')
        return sb.toString().trimEnd()
    }
}
