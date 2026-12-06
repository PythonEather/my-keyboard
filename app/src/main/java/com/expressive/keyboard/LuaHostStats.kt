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

    /** 12.1.0 beta 18: a host call that took this long or longer is remembered by name and time (the last [SLOW_KEEP]). */
    private const val SLOW_NS = 50_000_000L
    private const val SLOW_KEEP = 6

    private class Slow(val name: String, val ns: Long, val clockMs: Long)

    private val slow = ArrayList<Slow>()

    /** 12.1.0 beta 18: parts of one host call that are timed on their own (for example kb.overlay: parse and publish). Not part of the totals above. */
    private val parts = HashMap<String, Entry>()

    fun add(name: String, readNs: Long, workNs: Long) {
        synchronized(lock) {
            val whole = readNs + workNs
            if (whole >= SLOW_NS) {
                slow.add(Slow(name, whole, System.currentTimeMillis()))
                if (slow.size > SLOW_KEEP) slow.removeAt(0)
            }
            if (entries.size >= 64 && !entries.containsKey(name)) return
            val e = entries.getOrPut(name) { Entry() }
            e.calls++; e.readNs += readNs; e.workNs += workNs
            if (whole > e.maxNs) e.maxNs = whole
        }
    }

    /** 12.1.0 beta 18: the time of one named part of a host call. Called by the keyboard function itself, only while timings are collected. */
    fun part(name: String, ns: Long) {
        synchronized(lock) {
            if (parts.size >= 16 && !parts.containsKey(name)) return
            val e = parts.getOrPut(name) { Entry() }
            e.calls++; e.workNs += ns
            if (ns > e.maxNs) e.maxNs = ns
        }
    }

    fun reset() {
        synchronized(lock) { entries.clear(); slow.clear(); parts.clear() }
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

    /** One line with the parts timed on their own, or null when there are none. */
    fun partsLine(): String? = synchronized(lock) {
        if (parts.isEmpty()) return null
        "Parts of host calls (inside the times above): " + parts.entries.sortedByDescending { it.value.workNs }.joinToString(", ") {
            val e = it.value
            "${it.key} ${ms(e.workNs)} ms in ${e.calls} calls (longest ${ms(e.maxNs)})"
        }
    }

    /** One line with the slowest recent host calls (50 ms or more), oldest first, or null when none was that slow. */
    fun slowLine(): String? = synchronized(lock) {
        if (slow.isEmpty()) return null
        val clock = java.text.SimpleDateFormat("HH:mm:ss", Locale.US)
        "Slow Lua host calls (50 ms or more, last ${slow.size}): " + slow.joinToString(", ") {
            "${it.name} ${ms(it.ns)} ms at ${clock.format(java.util.Date(it.clockMs))}"
        }
    }
}
