package com.expressive.keyboard

/**
 * 12.3.0 beta 63, bulk move (`kb.sceneMove`): many objects get a new place and turn from flat lists of numbers, three per
 * object, so a script makes no table per object. Pure Kotlin.
 */
internal object SceneMove {
    /** The most ids one group holds, and the most groups one plugin keeps. */
    const val MAX_IDS = 20000
    const val MAX_GROUPS = 256

    /**
     * The three numbers of object [i] in [list] as a new array, or [cur] itself when the list has none for it or they are the
     * same. A value that is not a finite number keeps the old one. The arrays of an object are never written into.
     */
    fun triple(list: List<*>?, i: Int, cur: FloatArray): FloatArray {
        if (list == null) return cur
        val at = i * 3
        if (at + 2 >= list.size) return cur
        val x = value(list, at, cur[0])
        val y = value(list, at + 1, cur[1])
        val z = value(list, at + 2, cur[2])
        return if (x == cur[0] && y == cur[1] && z == cur[2]) cur else floatArrayOf(x, y, z)
    }

    private fun value(list: List<*>, at: Int, old: Float): Float {
        // a long list of numbers from Lua is one packed array: read without boxing
        val d = if (list is PackedNumbers) list.data[at] else (list[at] as? Number)?.toDouble() ?: return old
        val f = d.toFloat()
        return if (f.isFinite()) f else old
    }
}
