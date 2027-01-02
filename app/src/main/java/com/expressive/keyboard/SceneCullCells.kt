package com.expressive.keyboard

import kotlin.math.floor
import kotlin.math.max

/** One block of space. Its sphere holds every object that was filed in it, so one test answers for all of them. */
internal class CullCell(val x: Float, val y: Float, val z: Float) {
    var radius = 0f
    var stamp = -1
    var outside = false
}

/**
 * 12.3.0 beta 56: objects found out of view are filed by the block of space they stand in. While a whole block is outside the view
 * and outside the sun's shadow box, its objects are skipped without their own tests. Used by the GL thread only.
 */
internal class CullCells {
    private val map = HashMap<Long, CullCell>()
    private var frame = 0

    fun nextFrame() {
        frame++
    }

    /** The block of an object with centre ([x], [y], [z]) and radius [r]; null for an object too large to group. */
    fun of(x: Float, y: Float, z: Float, r: Float): CullCell? {
        if (!(r <= MAX_RADIUS)) return null
        val i = floor(x / SIZE).toInt()
        val j = floor(y / SIZE).toInt()
        val k = floor(z / SIZE).toInt()
        val key = ((i.toLong() and MASK) shl 42) or ((j.toLong() and MASK) shl 21) or (k.toLong() and MASK)
        if (map.size > 2048) map.clear()
        val cell = map.getOrPut(key) { CullCell((i + 0.5f) * SIZE, (j + 0.5f) * SIZE, (k + 0.5f) * SIZE) }
        cell.radius = max(cell.radius, HALF_DIAGONAL + r)
        return cell
    }

    /** True when nothing in [c] can be seen or cast a shadow this frame. Worked out once a frame per block. */
    fun outside(c: CullCell, view: Frustum, sun: Frustum?): Boolean {
        if (c.stamp != frame) {
            c.stamp = frame
            c.outside = view.sphereOutside(c.x, c.y, c.z, c.radius) && (sun == null || sun.sphereOutside(c.x, c.y, c.z, c.radius))
        }
        return c.outside
    }

    private companion object {
        const val SIZE = 8f
        const val HALF_DIAGONAL = 6.93f
        const val MAX_RADIUS = 4f
        const val MASK = 0x1FFFFFL
    }
}
