package com.expressive.keyboard

import androidx.compose.runtime.mutableStateListOf

/** The paste offers waiting to be pasted, newest first. They are shown as tabs; pasting or closing one keeps the others. */
internal object ClipOffers {
    private const val MAX = 8
    val list = mutableStateListOf<String>()
    private val times = HashMap<String, Long>()

    fun push(entry: String, stamp: Long) {
        list.remove(entry)
        list.add(0, entry)
        times[entry] = stamp
        while (list.size > MAX) times.remove(list.removeAt(list.lastIndex))
    }

    fun remove(entry: String) {
        list.remove(entry)
        times.remove(entry)
    }

    fun timeOf(entry: String): Long = times[entry] ?: 0L

    /** Drops offers that are too old or no longer in the clipboard history. */
    fun prune(now: Long, keep: Collection<String>) {
        list.filter { now - timeOf(it) > CLIP_OFFER_MS || it !in keep }.forEach { remove(it) }
    }

    fun clear() {
        list.clear()
        times.clear()
    }
}
