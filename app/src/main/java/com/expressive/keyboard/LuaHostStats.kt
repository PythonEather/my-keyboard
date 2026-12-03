package com.expressive.keyboard

import java.util.Locale

/**
 * 12.1.0 alpha 32: where the time of the host calls of Lua plugins goes (the keyboard functions a plugin calls, such as kb.physics.addMesh).
 * This only measures: nothing about how plugins run changes, and nothing is measured unless "Collect timings" is on (FrameCost.on).
 * The QuickJS plugins have the same in BridgeSplit; a report had nothing for Lua.
 *
 * Per function: how many calls, the time to turn the arguments into Kotlin values (read), the time of the function itself (work, which
 * includes the time of a plugin function it calls back) and the longest single call. The report line names the three that took the most time.
 * The main thread writes, the report is read from another thread, so every change is under a lock.
 */
internal object LuaHostStats {
    private val lock = Any()

    private class Entry(var calls: Long = 0, var readNs: Long = 0, var workNs: Long = 0, var maxNs: Long = 0)

    private val entries = HashMap<String, Entry>()

    fun add(name: String, readNs: Long, workNs: Long) {
        synchronized(lock) {
            if (entries.size >= 64 && !entries.containsKey(name)) return
            val e = entries.getOrPut(name) { Entry() }
            e.calls++; e.readNs += readNs; e.workNs += workNs
            if (readNs + workNs > e.maxNs) e.maxNs = readNs + workNs
        }
    }

    fun reset() {
        synchronized(lock) { entries.clear() }
    }

    private fun ms(ns: Long) = String.format(Locale.US, "%.1f", ns / 1_000_000.0)

    /** One line for the report, or null when no Lua host call was measured. */
    fun line(): String? = synchronized(lock) {
        if (entries.isEmpty()) return null
        var calls = 0L
        var total = 0L
        for (e in entries.values) { calls += e.calls; total += e.readNs + e.workNs }
        val top = entries.entries.sortedByDescending { it.value.readNs + it.value.workNs }.take(3)
        "Lua host calls: $calls calls, ${ms(total)} ms; most in " + top.joinToString(", ") {
            val e = it.value
            "${it.key} ${ms(e.readNs + e.workNs)} ms in ${e.calls} calls (arguments ${ms(e.readNs)}, longest ${ms(e.maxNs)})"
        }
    }
}
