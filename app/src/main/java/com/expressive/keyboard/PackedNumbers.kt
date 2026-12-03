package com.expressive.keyboard

/**
 * A list of numbers that crossed a plugin boundary as one double[]: the list view of it. Nothing is boxed until an item is read,
 * and code that knows the type reads [data] directly. A Lua list comes this way when it has 8 or more numbers (12.1.0 alpha 4,
 * numbers_to_java in plugin_lua.c), a QuickJS list of 64 or more numbers sent as bytes too (alpha 19, PackedLists).
 */
internal class PackedNumbers(@JvmField val data: DoubleArray) : AbstractList<Double>(), RandomAccess {
    override val size: Int get() = data.size
    override fun get(index: Int): Double = data[index]
    fun toFloatArray(): FloatArray = FloatArray(data.size) { data[it].toFloat() }
}
