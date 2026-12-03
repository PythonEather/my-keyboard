package com.expressive.keyboard

import java.util.Locale

/**
 * 12.1.0 alpha 25: where the time of a QuickJS plugin call goes. This only measures; nothing about how plugins run changes,
 * and nothing is measured unless "Collect timings" is on (FrameCost.on).
 *
 * One plugin call (a timer, a key event, a panel draw) is split into:
 *  - script: the plugin's own JavaScript and the bridge's JavaScript (packing lists, JSON.stringify), plus the copy of the
 *    text across JNI. It is the time inside the native call minus the time the keyboard spent answering host calls.
 *  - host, in three parts: read (the text and packed lists from the script turned into Kotlin values), work (the keyboard
 *    function the plugin asked for, such as the GL data feed) and reply (the answer turned back into text).
 *  - outside: arguments encoded and the result decoded on the Kotlin side, before and after the native call.
 *
 * Everything runs on the keyboard's main thread, but the report is read from another one, so every change is under a lock.
 * A host function that calls back into the script is counted in "work", and a call inside a call is counted once.
 */
internal object BridgeSplit {
    private val lock = Any()

    private class Window {
        var calls = 0L
        var totalNs = 0L
        var nativeNs = 0L
        var hostCalls = 0L
        var readNs = 0L
        var workNs = 0L
        var replyNs = 0L
        var bytes = 0L
        fun clear() {
            calls = 0; totalNs = 0; nativeNs = 0; hostCalls = 0; readNs = 0; workNs = 0; replyNs = 0; bytes = 0
        }
    }

    private class Binding(var calls: Long = 0, var ns: Long = 0, var maxNs: Long = 0)

    private val run = Window()      // since the last reset (a benchmark run, or the session)
    private val frame = Window()    // since the last logged frame
    private val bindings = HashMap<String, Binding>()

    /** True only inside an ordinary QuickJS call while "Collect timings" is on; set by ScriptEngine.exec (main thread). */
    @Volatile @JvmField var counting = false

    val on: Boolean get() = counting && FrameCost.on

    fun reset() {
        synchronized(lock) { run.clear(); frame.clear(); bindings.clear() }
    }

    /** One plugin call, start to end, as the keyboard saw it. */
    fun call(totalNs: Long) {
        synchronized(lock) {
            run.calls++; run.totalNs += totalNs
            frame.calls++; frame.totalNs += totalNs
        }
    }

    /** Time inside the native call (only the outermost one of a call inside a call). */
    fun native(ns: Long) {
        synchronized(lock) { run.nativeNs += ns; frame.nativeNs += ns }
    }

    /** One host call: read, work and reply in nanoseconds, the size of the text it carried and the function that did the work. */
    fun host(readNs: Long, workNs: Long, replyNs: Long, bytes: Int, name: String) {
        synchronized(lock) {
            run.hostCalls++; run.readNs += readNs; run.workNs += workNs; run.replyNs += replyNs; run.bytes += bytes
            frame.hostCalls++; frame.readNs += readNs; frame.workNs += workNs; frame.replyNs += replyNs; frame.bytes += bytes
            if (bindings.size < 64 || bindings.containsKey(name)) {
                val b = bindings.getOrPut(name) { Binding() }
                b.calls++; b.ns += workNs
                if (workNs > b.maxNs) b.maxNs = workNs
            }
        }
    }

    private fun ms(ns: Long, digits: Int = 1) = String.format(Locale.US, "%.${digits}f", ns / 1_000_000.0)

    /** For one slow-frame line: what the plugin calls of that frame were made of. Empty when there were none. Clears the frame. */
    fun takeFrame(): String = synchronized(lock) {
        val w = frame
        val s = if (w.calls == 0L) "" else describe(w, perCall = false)
        w.clear()
        s
    }

    /** One line for the benchmark and the report: the average call and its parts. Null when no QuickJS call was measured. */
    fun line(): String? = synchronized(lock) {
        val w = run
        if (w.calls == 0L) return null
        var s = "QuickJS plugin calls: ${w.calls} calls, avg ${ms(w.totalNs / w.calls, 2)} ms; " + describe(w, perCall = true)
        if (bindings.isNotEmpty()) {
            val top = bindings.entries.sortedByDescending { it.value.ns }.take(3)
            s += "; most host work in " + top.joinToString(", ") {
                "${it.key} ${ms(it.value.ns)} ms in ${it.value.calls} calls (longest ${ms(it.value.maxNs)})"
            }
        }
        s
    }

    private fun describe(w: Window, perCall: Boolean): String {
        val n = if (perCall) w.calls else 1L
        val host = w.readNs + w.workNs + w.replyNs
        val script = (w.nativeNs - host).coerceAtLeast(0L)
        val outside = (w.totalNs - w.nativeNs).coerceAtLeast(0L)
        val unit = if (perCall) "per call: " else ""
        val d = if (perCall) 2 else 1
        return unit + "script ${ms(script / n, d)} ms, host ${ms(host / n, d)} ms " +
            "(read ${ms(w.readNs / n, d)}, work ${ms(w.workNs / n, d)}, reply ${ms(w.replyNs / n, d)}; ${w.hostCalls} host calls, ${w.bytes / 1024} KB of text), " +
            "outside the native call ${ms(outside / n, d)} ms"
    }
}
