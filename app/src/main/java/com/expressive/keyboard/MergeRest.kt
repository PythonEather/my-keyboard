package com.expressive.keyboard

/**
 * 12.3.0 beta 61: decides whether merging still objects is worth its own cost. Over each window of frames it takes the average
 * number of draw calls the merged buffers saved. Too few, and merging is switched off for a while, then tried again; each failed
 * try doubles the wait. Pure Kotlin.
 */
internal class MergeRest {
    private var frames = 0
    private var total = 0L
    private var left = 0
    private var next = FIRST_REST

    val resting: Boolean get() = left > 0

    /** Call once a frame before merging. True while merging stays off. */
    fun skip(): Boolean {
        if (left <= 0) return false
        left--
        return true
    }

    /** Call once a frame after merging. True when merging should stop now. */
    fun measure(savedCalls: Int, visible: Int): Boolean {
        total += savedCalls
        if (++frames < WINDOW) return false
        val average = total / frames
        frames = 0
        total = 0L
        if (average >= maxOf(MIN_SAVED, visible / VISIBLE_PER_CALL)) {
            next = FIRST_REST
            return false
        }
        left = next
        next = minOf(next * 2, LONGEST_REST)
        return true
    }

    fun reset() {
        frames = 0
        total = 0L
        left = 0
        next = FIRST_REST
    }

    companion object {
        const val WINDOW = 300
        const val FIRST_REST = 1800
        const val LONGEST_REST = 14400
        const val MIN_SAVED = 8
        const val VISIBLE_PER_CALL = 50
    }
}
