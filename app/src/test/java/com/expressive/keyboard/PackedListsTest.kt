package com.expressive.keyboard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 12.1.0 alpha 19: the Kotlin end of the packed lists of the QuickJS bridge. */
class PackedListsTest {
    private fun text(size: Int, fill: (ByteBuffer) -> Unit): String {
        val b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        fill(b)
        return String(b.array(), Charsets.ISO_8859_1)
    }

    @Test
    fun aPlainListBecomesAListOfDoubles() {
        val values = doubleArrayOf(1.5, -0.0, Double.NaN, Double.POSITIVE_INFINITY, 5e-324, 1.7976931348623157e308, 3.0)
        val t = text(values.size * 8) { b -> values.forEach { b.putDouble(it) } }
        val got = PackedLists.unpack("d", t)
        assertTrue(got is List<*>)
        got as List<*>
        assertEquals(values.size, got.size)
        for (i in values.indices) assertEquals(values[i].toRawBits(), (got[i] as Double).toRawBits())
    }

    @Test
    fun aPlainListIsAPackedNumbersViewSoNothingIsBoxedUntilItIsRead() {
        val values = doubleArrayOf(1.0, 2.5, -3.0)
        val got = PackedLists.unpack("d", text(24) { b -> values.forEach { b.putDouble(it) } })
        assertTrue(got is PackedNumbers)
        got as PackedNumbers
        assertArrayEquals(values, got.data, 0.0)
        assertArrayEquals(floatArrayOf(1f, 2.5f, -3f), got.toFloatArray(), 0f)
        assertEquals(listOf(1.0, 2.5, -3.0), got)   // still an ordinary list of Doubles to the code that reads it as one
    }

    @Test
    fun typedArraysKeepTheirType() {
        val d = doubleArrayOf(0.1, 0.2)
        assertArrayEquals(d, PackedLists.unpack("D", text(16) { b -> d.forEach { b.putDouble(it) } }) as DoubleArray, 0.0)
        val f = floatArrayOf(1.25f, -2f, 3.5f)
        assertArrayEquals(f, PackedLists.unpack("F", text(12) { b -> f.forEach { b.putFloat(it) } }) as FloatArray, 0f)
        val i = intArrayOf(1, -2, Int.MAX_VALUE, Int.MIN_VALUE)
        assertArrayEquals(i, PackedLists.unpack("I", text(16) { b -> i.forEach { b.putInt(it) } }) as IntArray)
    }

    @Test
    fun emptyListsWork() {
        assertEquals(0, (PackedLists.unpack("d", "") as List<*>).size)
        assertEquals(0, (PackedLists.unpack("F", "") as FloatArray).size)
    }

    @Test
    fun badInputIsRefused() {
        for ((kind, t) in listOf("d" to "12345", "D" to "1234567", "F" to "123", "I" to "12345", "x" to "1234", "d" to "\u0100234567")) {
            try {
                PackedLists.unpack(kind, t)
                fail("$kind should have been refused")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    private fun segment(kind: Char, t: String) = "\u0001" + kind + t.length + ":" + t

    @Test
    fun listsAfterTheJsonAreReadInOrder() {
        val d = doubleArrayOf(0.0, 1.0, 2.5)
        val f = floatArrayOf(1.25f, -2f)
        // the bytes of these numbers hold 0, 1 and ':' themselves: the length, not a mark, says where a list ends
        val text = "[[\"p\",0],[\"p\",1]]" + segment('D', text(24) { b -> d.forEach { b.putDouble(it) } }) + segment('F', text(8) { b -> f.forEach { b.putFloat(it) } })
        val cut = text.indexOf('\u0001')
        assertEquals("[[\"p\",0],[\"p\",1]]", text.substring(0, cut))
        val got = PackedLists.parseAll(text, cut)
        assertEquals(2, got.size)
        assertArrayEquals(d, got[0] as DoubleArray, 0.0)
        assertArrayEquals(f, got[1] as FloatArray, 0f)
    }

    @Test
    fun aBrokenTailIsRefused() {
        val ok = segment('I', text(8) { b -> b.putInt(7); b.putInt(8) })
        for (tail in listOf(ok.dropLast(1), "\u0001I9:" + "x".repeat(8), "\u0001I-1:", "\u0001Iab:xx", "\u0001I8", "x" + ok)) {
            try {
                PackedLists.parseAll(tail, 0)
                fail("should have been refused: $tail")
            } catch (_: IllegalArgumentException) {
            }
        }
        assertEquals(1, PackedLists.parseAll(ok, 0).size)
    }
}
