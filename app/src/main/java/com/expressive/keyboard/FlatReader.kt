package com.expressive.keyboard

/** The bytes, numbers and characters of one value in the arguments of a Lua call. */
internal class FlatSlice(val bytes: ByteArray, val nums: DoubleArray, val chars: CharArray)

/**
 * 12.1.0 beta 15: the reader of the flat arguments of a Lua host call, moved out of LuaPluginRuntime so that it needs no Android class
 * and is tested on a plain JVM. What it reads is described in "Lua -> Java, flat" in plugin_lua.c:
 * bytes = a tag per value plus counts and text lengths, nums = every number, chars = every text as UTF-16, each in reading order.
 *
 * [readValue] gives the same objects the old reader gave (null, Boolean, Double, String, ArrayList, LinkedHashMap, PackedNumbers, a function).
 * A few more functions read the parts of a value one by one, for the paths that put the values straight into their place
 * instead of making a map and a list for each (see SceneFlatPatch).
 *
 * The arrays belong to the native side and are reused by the next call, so nothing here may keep them: [start] gives them in and
 * [clear] takes them out again, and the whole argument list is read before the keyboard function returns.
 */
internal class FlatReader(private val functionOf: (Int) -> Any?) {
    private var bytes = NO_BYTES
    private var nums = NO_NUMBERS
    private var chars = NO_CHARS
    private var bi = 0
    private var ni = 0
    private var ci = 0
    private val textCache = arrayOfNulls<String>(TEXT_CACHE)

    fun start(b: ByteArray, n: DoubleArray, c: CharArray) {
        bytes = b
        nums = n
        chars = c
        bi = 0
        ni = 0
        ci = 0
    }

    fun clear() {
        bytes = NO_BYTES
        nums = NO_NUMBERS
        chars = NO_CHARS
    }

    private var markB = 0
    private var markN = 0
    private var markC = 0

    /** Remembers where the reader stands, to go back there ([rewind]) when a faster path finds that it cannot read the arguments. One place only. */
    fun mark() {
        markB = bi
        markN = ni
        markC = ci
    }

    fun rewind() {
        bi = markB
        ni = markN
        ci = markC
    }

    // 12.3.0 beta 55: the raw form of a value, to tell that a call sends the very same thing again without reading it
    private var valueB = 0
    private var valueN = 0
    private var valueC = 0

    fun markValue() {
        valueB = bi
        valueN = ni
        valueC = ci
    }

    /** What was read since [markValue]. */
    fun sliceSinceMark(): FlatSlice = FlatSlice(bytes.copyOfRange(valueB, bi), nums.copyOfRange(valueN, ni), chars.copyOfRange(valueC, ci))

    /** Steps over the next value and returns true when it is the same as [s]; else stays where it is. */
    fun skipIfSame(s: FlatSlice): Boolean {
        if (bi + s.bytes.size > bytes.size || ni + s.nums.size > nums.size || ci + s.chars.size > chars.size) return false
        for (i in s.bytes.indices) if (bytes[bi + i] != s.bytes[i]) return false
        for (i in s.nums.indices) if (nums[ni + i].toRawBits() != s.nums[i].toRawBits()) return false
        for (i in s.chars.indices) if (chars[ci + i] != s.chars[i]) return false
        bi += s.bytes.size
        ni += s.nums.size
        ci += s.chars.size
        return true
    }

    /** The tag of the next value, not read yet. */
    fun peekTag(): Int = bytes[bi].toInt()

    fun readTag(): Int = bytes[bi++].toInt()

    fun readValue(): Any? {
        val tag = bytes[bi++].toInt()
        return when (tag) {
            W_NIL -> null
            W_FALSE -> false
            W_TRUE -> true
            W_NUM -> nums[ni++]
            W_STR -> readText()
            W_LIST -> {
                val n = readVarint()
                val list = ArrayList<Any?>(n)
                for (i in 0 until n) list.add(readValue())
                list
            }
            W_MAP -> {
                val n = readVarint()
                val map = LinkedHashMap<String, Any?>(n * 4 / 3 + 1)
                for (i in 0 until n) {
                    val key = readText()
                    val value = readValue()
                    map[key] = value
                }
                map
            }
            W_NUMS -> {
                val n = readVarint()
                val from = ni
                ni += n
                PackedNumbers(nums.copyOfRange(from, from + n))
            }
            W_FN -> functionOf(readVarint())
            else -> error("Unknown Lua value")
        }
    }

    fun readVarint(): Int {
        var result = 0
        var shift = 0
        while (true) {
            val b = bytes[bi++].toInt() and 0xFF
            result = result or ((b and 0x7F) shl shift)
            if (b < 0x80) return result
            shift += 7
        }
    }

    /** The next text. Short ones (keys, names, kinds) come from a small cache: the same ones return every frame, so no new String is made for them. */
    fun readText(): String {
        val n = readVarint()
        val start = ci
        ci += n
        if (n == 0) return ""
        val chars = chars
        if (n > TEXT_CACHE_MAX) return String(chars, start, n)
        var h = n
        for (i in start until start + n) h = h * 31 + chars[i].code
        val slot = (h xor (h ushr 15)) and (TEXT_CACHE - 1)
        val hit = textCache[slot]
        if (hit != null && hit.length == n) {
            var same = true
            for (i in 0 until n) {
                if (hit[i] != chars[start + i]) {
                    same = false
                    break
                }
            }
            if (same) return hit
        }
        val text = String(chars, start, n)
        textCache[slot] = text
        return text
    }

    /** The value at the reader's position as a number, or NaN when it is something else. The value is read in every case. */
    fun readNumberOrNaN(): Float {
        if (bytes[bi].toInt() == W_NUM) {
            bi++
            return nums[ni++].toFloat()
        }
        readValue()
        return Float.NaN
    }

    /**
     * The value at the reader's position as [SceneValues.vec3] reads it (the first three numbers of a list, or one number for all
     * three when [spread] is on), but without making a list: the three numbers come straight from the number array.
     * Null when the value is none of those (vec3 then gives back [fallback] itself, so the caller keeps what it has). The value is read in every case.
     * A number that is not finite is replaced by the one in [fallback], as vec3 does.
     */
    fun readVec3(fallback: FloatArray, spread: Boolean): FloatArray? {
        when (bytes[bi].toInt()) {
            W_NUMS -> {
                bi++
                val n = readVarint()
                val from = ni
                ni += n
                if (n < 3) return null
                return floatArrayOf(finite(nums[from], fallback[0]), finite(nums[from + 1], fallback[1]), finite(nums[from + 2], fallback[2]))
            }
            W_LIST -> {
                bi++
                val n = readVarint()
                if (n < 3) {
                    for (i in 0 until n) readValue()
                    return null
                }
                val out = FloatArray(3)
                for (i in 0 until n) {
                    if (i < 3 && bytes[bi].toInt() == W_NUM) {
                        bi++
                        out[i] = finite(nums[ni++], fallback[i])
                    } else {
                        readValue()
                        if (i < 3) out[i] = fallback[i]
                    }
                }
                return out
            }
            W_NUM -> {
                if (!spread) {
                    bi++
                    ni++
                    return null
                }
                bi++
                val x = finite(nums[ni++], fallback[0])
                return floatArrayOf(x, x, x)
            }
            else -> {
                readValue()
                return null
            }
        }
    }

    /** The value at the reader's position as `value != false` (the way an object's `visible` is read). The value is read in every case. */
    fun readNotFalse(): Boolean {
        if (bytes[bi].toInt() == W_FALSE) {
            bi++
            return false
        }
        readValue()
        return true
    }

    private fun finite(d: Double, fallback: Float): Float {
        val f = d.toFloat()
        return if (f.isFinite()) f else fallback
    }

    companion object {
        // the tags of the flat host-call arguments: the same numbers as the W_ enum in plugin_lua.c
        const val W_NIL = 0
        const val W_FALSE = 1
        const val W_TRUE = 2
        const val W_NUM = 3
        const val W_STR = 4
        const val W_LIST = 5
        const val W_MAP = 6
        const val W_NUMS = 7
        const val W_FN = 8
        const val TEXT_CACHE = 512       // a power of two
        const val TEXT_CACHE_MAX = 32    // longer texts are not cached
        val NO_BYTES = ByteArray(0)
        val NO_NUMBERS = DoubleArray(0)
        val NO_CHARS = CharArray(0)
    }
}
