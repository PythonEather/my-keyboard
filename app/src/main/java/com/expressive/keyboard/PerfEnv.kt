package com.expressive.keyboard

import android.os.Debug

/**
 * 12.2.0 beta 30: the phone's memory numbers for the flight recorder (PerfRecorder.env): heap used in MB, how many times the Java garbage
 * collector has run since the process started, and how many milliseconds it has spent. The recorder calls this once a second, and the
 * runtime statistics are plain text numbers, so a phone that does not give one answers 0 for it.
 */
internal object PerfEnv {
    fun read(): LongArray {
        val rt = Runtime.getRuntime()
        val heapMb = (rt.totalMemory() - rt.freeMemory()) shr 20
        return longArrayOf(heapMb, stat("art.gc.gc-count"), stat("art.gc.gc-time"))
    }

    private fun stat(name: String): Long = try {
        Debug.getRuntimeStat(name)?.toLongOrNull() ?: 0L
    } catch (e: Throwable) {
        0L
    }
}
