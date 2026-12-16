package com.expressive.keyboard

import android.os.SystemClock

/**
 * beta 49: the last events of the keyboard window (shown, hidden, input started or finished) with their times, kept in memory
 * and listed in the Diagnostics report. It shows what Android sent when a tap on a text field made the opening animation play.
 */
internal object WindowTrace {
    private const val MAX = 40
    private val lines = ArrayDeque<String>()
    private var t0 = 0L

    @Synchronized
    fun add(what: String) {
        val now = SystemClock.elapsedRealtime()
        if (t0 == 0L) t0 = now
        val ms = now - t0
        lines.addLast("+${ms / 1000}.${(ms % 1000).toString().padStart(3, '0')} s  $what")
        while (lines.size > MAX) lines.removeFirst()
    }

    @Synchronized
    fun report(): String? = if (lines.isEmpty()) null else "Keyboard window events (newest last):\n" + lines.joinToString("\n")
}
