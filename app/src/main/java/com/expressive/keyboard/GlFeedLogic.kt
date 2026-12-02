package com.expressive.keyboard

/**
 * 12.1.0 alpha 18: the plain arithmetic of the GL data feed, with no Android classes so GlFeedTest runs on the computer.
 *
 * Two things reach a shader in a cheaper way than one uniform call per value (both need OpenGL ES 3.0, both are opt-in by what the shader declares):
 *  - the block `KbBuiltins`: the built-in uniforms (iTime, iFrame, iResolution, iDensity, iTouch, iTilt, iAudio) in one uniform buffer,
 *    written with one call per frame. Where each member sits is asked from the driver, so any std140 order the shader declares works.
 *  - the data texture `iData`: a plugin's long list of numbers (kb.glUniforms(id, { iData: [...] })) as a float texture of 256 texels per row,
 *    4 numbers per texel. Only the rows that changed since the last frame are uploaded.
 */
internal object GlFeed {
    /** The uniform block a shader declares to read the built-ins from the buffer. */
    const val BLOCK_NAME = "KbBuiltins"
    /** The binding point the block is attached to. */
    const val BLOCK_BINDING = 0

    /** The built-ins a block may hold, with how many numbers each has. The order is the index used everywhere below. */
    val MEMBERS = arrayOf("iTime", "iFrame", "iResolution", "iDensity", "iTouch", "iTilt", "iAudio")
    private val COMPONENTS = intArrayOf(1, 1, 3, 1, 3, 3, 1)

    /** How many numbers a built-in has: 1 for a float, 3 for a vec3. */
    fun componentsOf(member: Int): Int = if (member in COMPONENTS.indices) COMPONENTS[member] else 0
    const val M_TIME = 0
    const val M_FRAME = 1
    const val M_RESOLUTION = 2
    const val M_DENSITY = 3
    const val M_TOUCH = 4
    const val M_TILT = 5
    const val M_AUDIO = 6

    /** The index of a built-in in [MEMBERS] for a name the driver reports (`iTime`, or `KbBuiltins.iTime` when the block has an instance name), or -1. */
    fun memberOf(reported: String): Int {
        val name = reported.substringAfterLast('.').removeSuffix("[0]")
        return MEMBERS.indexOf(name)
    }

    /** These change every frame, so a shader that reads them in the block is an animated one. */
    fun isDynamic(member: Int): Boolean = member == M_TIME || member == M_FRAME || member == M_TOUCH || member == M_TILT || member == M_AUDIO

    /** Name of the data texture and of its optional size uniform (`vec2`: texels per row, rows). */
    const val DATA_NAME = "iData"
    const val DATA_SIZE_NAME = "iDataSize"
    /** Texels per row of the data texture. */
    const val DATA_WIDTH = 256
    /** Numbers in one row (4 per texel). */
    const val FLOATS_PER_ROW = DATA_WIDTH * 4
    const val DATA_MAX_ROWS = 256
    /** The most numbers the data texture holds: 262144, which is 1 MiB on the GPU. Longer lists are cut. */
    const val DATA_MAX_FLOATS = FLOATS_PER_ROW * DATA_MAX_ROWS
    private const val DATA_MIN_ROWS = 4

    /** Rows needed for [floatCount] numbers (at least 1, at most [DATA_MAX_ROWS]). */
    fun rowsFor(floatCount: Int): Int {
        val n = floatCount.coerceIn(0, DATA_MAX_FLOATS)
        return maxOf(1, (n + FLOATS_PER_ROW - 1) / FLOATS_PER_ROW)
    }

    /** How many rows to allocate when [need] rows are wanted and [have] exist: the rows already there, or the next power of two (4 at least). Never above the limit. */
    fun growRows(need: Int, have: Int): Int {
        if (need <= have) return have
        var r = DATA_MIN_ROWS
        while (r < need) r = r shl 1
        return minOf(r, DATA_MAX_ROWS)
    }

    /**
     * The rows that differ between what the texture holds ([prev], null = nothing yet) and [next], looking at no more than [DATA_MAX_FLOATS] numbers.
     * A list that is shorter counts as padded with zeros, which is what the texture holds after an upload. Null when nothing differs.
     * The arrays are never changed in place by the keyboard, so [prev] still is what was uploaded.
     */
    fun changedRows(prev: FloatArray?, next: FloatArray): IntRange? {
        val n = minOf(next.size, DATA_MAX_FLOATS)
        if (prev == null) return 0..(rowsFor(n) - 1)
        if (prev === next) return null
        val p = minOf(prev.size, DATA_MAX_FLOATS)
        val end = maxOf(n, p)
        var first = -1
        var last = -1
        var i = 0
        while (i < end) {
            val a = if (i < p) prev[i] else 0f
            val b = if (i < n) next[i] else 0f
            // compare the bits, so a NaN that stays a NaN is not a change
            if (java.lang.Float.floatToRawIntBits(a) != java.lang.Float.floatToRawIntBits(b)) {
                if (first < 0) first = i
                last = i
            }
            i++
        }
        if (first < 0) return null
        return (first / FLOATS_PER_ROW)..(last / FLOATS_PER_ROW)
    }
}

/**
 * The CPU side of the `KbBuiltins` block: the block's bytes as floats, and where each built-in sits (asked from the driver once per program).
 * A member the shader did not put in the block has no offset and is ignored.
 */
internal class GlBlockData(val sizeBytes: Int) {
    /** The block as numbers, rounded up to whole vec4s (std140 sizes are already multiples of 16). */
    val data = FloatArray((sizeBytes + 3) / 4)
    private val offsets = IntArray(GlFeed.MEMBERS.size) { -1 }

    /** Set when a number changed since [clean]. */
    var dirty = true
        private set

    fun setOffset(member: Int, byteOffset: Int) {
        if (member !in offsets.indices || byteOffset < 0 || byteOffset % 4 != 0) return
        offsets[member] = byteOffset
    }

    fun has(member: Int): Boolean = member in offsets.indices && offsets[member] >= 0

    /** True when the block holds any built-in that changes every frame. */
    fun hasDynamic(): Boolean = offsets.indices.any { has(it) && GlFeed.isDynamic(it) }

    /** Writes the numbers of [member]; the ones the member does not have (a float has one) are not touched. Does nothing when the member is not in the block or does not fit. */
    fun put(member: Int, a: Float, b: Float = 0f, c: Float = 0f) {
        if (!has(member)) return
        val at = offsets[member] / 4
        val n = GlFeed.componentsOf(member)
        if (at + n > data.size) return
        if (set(at, a)) dirty = true
        if (n > 1 && set(at + 1, b)) dirty = true
        if (n > 2 && set(at + 2, c)) dirty = true
    }

    private fun set(i: Int, v: Float): Boolean {
        if (java.lang.Float.floatToRawIntBits(data[i]) == java.lang.Float.floatToRawIntBits(v)) return false
        data[i] = v
        return true
    }

    fun clean() { dirty = false }
}
