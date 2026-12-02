package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 alpha 18: the arithmetic of the GL data feed (uniform block and data texture). Nothing here needs a phone. */
class GlFeedTest {
    private val row = GlFeed.FLOATS_PER_ROW

    @Test
    fun rowsForCountsWholeRowsAndStaysInTheLimits() {
        assertEquals(1, GlFeed.rowsFor(0))
        assertEquals(1, GlFeed.rowsFor(1))
        assertEquals(1, GlFeed.rowsFor(row))
        assertEquals(2, GlFeed.rowsFor(row + 1))
        assertEquals(GlFeed.DATA_MAX_ROWS, GlFeed.rowsFor(GlFeed.DATA_MAX_FLOATS))
        assertEquals(GlFeed.DATA_MAX_ROWS, GlFeed.rowsFor(GlFeed.DATA_MAX_FLOATS * 3))
        assertEquals(1, GlFeed.rowsFor(-5))
    }

    @Test
    fun growRowsKeepsWhatIsThereAndDoublesOtherwise() {
        assertEquals(4, GlFeed.growRows(1, 0))
        assertEquals(4, GlFeed.growRows(4, 0))
        assertEquals(8, GlFeed.growRows(5, 4))
        assertEquals(8, GlFeed.growRows(3, 8))
        assertEquals(64, GlFeed.growRows(33, 4))
        assertEquals(GlFeed.DATA_MAX_ROWS, GlFeed.growRows(GlFeed.DATA_MAX_ROWS, 4))
        assertEquals(GlFeed.DATA_MAX_ROWS, GlFeed.growRows(1000, 4))
    }

    @Test
    fun theFirstUploadIsEveryRowOfTheList() {
        assertEquals(0..0, GlFeed.changedRows(null, FloatArray(10)))
        assertEquals(0..2, GlFeed.changedRows(null, FloatArray(row * 2 + 1)))
        assertEquals(0..0, GlFeed.changedRows(null, FloatArray(0)))
    }

    @Test
    fun unchangedDataUploadsNothing() {
        val a = FloatArray(3000) { it.toFloat() }
        assertNull(GlFeed.changedRows(a, a))
        assertNull(GlFeed.changedRows(a, a.copyOf()))
    }

    @Test
    fun onlyTheRowsThatDifferAreUploaded() {
        val a = FloatArray(row * 4) { it.toFloat() }
        val b = a.copyOf()
        b[row + 5] = -1f
        assertEquals(1..1, GlFeed.changedRows(a, b))
        b[row * 3 + 7] = -2f
        assertEquals(1..3, GlFeed.changedRows(a, b))
        val c = a.copyOf()
        c[0] = 99f
        assertEquals(0..0, GlFeed.changedRows(a, c))
        val d = a.copyOf()
        d[row * 4 - 1] = 99f
        assertEquals(3..3, GlFeed.changedRows(a, d))
    }

    @Test
    fun aShorterListClearsTheRowsItNoLongerFills() {
        val a = FloatArray(row * 3) { 1f }
        val b = FloatArray(row) { 1f }
        // rows 1 and 2 held ones, now they must be zeros
        assertEquals(1..2, GlFeed.changedRows(a, b))
        // a list that was already zero beyond its end has nothing to clear
        val z = FloatArray(row * 3)
        for (i in 0 until row) z[i] = 1f
        assertNull(GlFeed.changedRows(z, b))
    }

    @Test
    fun aLongerListUploadsTheNewTail() {
        val a = FloatArray(row) { 1f }
        val b = FloatArray(row * 2) { 1f }
        assertEquals(1..1, GlFeed.changedRows(a, b))
        // new numbers that are zeros match the zero padding: nothing to send
        val c = FloatArray(row * 2)
        for (i in 0 until row) c[i] = 1f
        assertNull(GlFeed.changedRows(a, c))
    }

    @Test
    fun numbersBeyondTheLimitAreIgnored() {
        val a = FloatArray(GlFeed.DATA_MAX_FLOATS + 10)
        val b = a.copyOf()
        b[GlFeed.DATA_MAX_FLOATS + 5] = 3f
        assertNull(GlFeed.changedRows(a, b))
        b[GlFeed.DATA_MAX_FLOATS - 1] = 3f
        assertEquals((GlFeed.DATA_MAX_ROWS - 1)..(GlFeed.DATA_MAX_ROWS - 1), GlFeed.changedRows(a, b))
    }

    @Test
    fun aNanThatStaysANanIsNotAChange() {
        val a = floatArrayOf(Float.NaN, 1f)
        val b = floatArrayOf(Float.NaN, 1f)
        assertNull(GlFeed.changedRows(a, b))
    }

    @Test
    fun memberNamesAreMatchedWithAndWithoutAnInstanceName() {
        assertEquals(GlFeed.M_TIME, GlFeed.memberOf("iTime"))
        assertEquals(GlFeed.M_TOUCH, GlFeed.memberOf("KbBuiltins.iTouch"))
        assertEquals(GlFeed.M_AUDIO, GlFeed.memberOf("kb.iAudio"))
        assertEquals(-1, GlFeed.memberOf("iPrev"))
        assertEquals(-1, GlFeed.memberOf("tint"))
        assertEquals(3, GlFeed.componentsOf(GlFeed.M_TOUCH))
        assertEquals(1, GlFeed.componentsOf(GlFeed.M_DENSITY))
    }

    @Test
    fun theBlockWritesEachMemberAtTheOffsetTheDriverGave() {
        // std140: float iTime at 0, vec3 iResolution at 16, float iDensity at 28 (it fits in the vec3's last slot), vec3 iTouch at 32
        val d = GlBlockData(48)
        d.setOffset(GlFeed.M_TIME, 0)
        d.setOffset(GlFeed.M_RESOLUTION, 16)
        d.setOffset(GlFeed.M_DENSITY, 28)
        d.setOffset(GlFeed.M_TOUCH, 32)
        d.put(GlFeed.M_TIME, 1.5f)
        d.put(GlFeed.M_RESOLUTION, 1080f, 540f, 1f)
        d.put(GlFeed.M_DENSITY, 2.75f)
        d.put(GlFeed.M_TOUCH, 10f, 20f, 1f)
        assertEquals(1.5f, d.data[0], 0f)
        assertEquals(1080f, d.data[4], 0f)
        assertEquals(540f, d.data[5], 0f)
        assertEquals(1f, d.data[6], 0f)
        assertEquals(2.75f, d.data[7], 0f)
        assertEquals(10f, d.data[8], 0f)
        assertEquals(20f, d.data[9], 0f)
        assertEquals(1f, d.data[10], 0f)
    }

    @Test
    fun aMemberThatIsNotInTheBlockIsIgnored() {
        val d = GlBlockData(16)
        d.setOffset(GlFeed.M_TIME, 0)
        d.clean()
        d.put(GlFeed.M_AUDIO, 0.5f)
        d.put(GlFeed.M_TILT, 1f, 2f, 3f)
        assertFalse(d.dirty)
        assertTrue(d.data.all { it == 0f })
    }

    @Test
    fun aMemberThatDoesNotFitIsIgnored() {
        val d = GlBlockData(16)
        d.setOffset(GlFeed.M_TOUCH, 8)
        d.put(GlFeed.M_TOUCH, 1f, 2f, 3f)
        assertTrue(d.data.all { it == 0f })
        d.setOffset(GlFeed.M_TILT, 3) // not a multiple of 4
        assertFalse(d.has(GlFeed.M_TILT))
    }

    @Test
    fun theBlockIsDirtyOnlyWhenANumberChanged() {
        val d = GlBlockData(16)
        d.setOffset(GlFeed.M_TIME, 0)
        d.setOffset(GlFeed.M_DENSITY, 4)
        assertTrue(d.dirty)
        d.clean()
        d.put(GlFeed.M_DENSITY, 3f)
        assertTrue(d.dirty)
        d.clean()
        d.put(GlFeed.M_DENSITY, 3f)
        assertFalse(d.dirty)
        d.put(GlFeed.M_TIME, 0f)
        assertFalse(d.dirty)
        d.put(GlFeed.M_TIME, 0.016f)
        assertTrue(d.dirty)
    }

    @Test
    fun aBlockWithTimeIsAnimatedAndOneWithoutIsNot() {
        val a = GlBlockData(16)
        a.setOffset(GlFeed.M_RESOLUTION, 0)
        a.setOffset(GlFeed.M_DENSITY, 12)
        assertFalse(a.hasDynamic())
        a.setOffset(GlFeed.M_TILT, 0)
        assertTrue(a.hasDynamic())
        val b = GlBlockData(16)
        b.setOffset(GlFeed.M_TIME, 0)
        assertTrue(b.hasDynamic())
    }

    @Test
    fun stagingPadsTheLastRowWithZerosAndCutsToWhatTheListHolds() {
        val st = GlStaging()
        val src = floatArrayOf(1f, 2f, 3f, 4f, 5f)
        val b = st.floatsPadded(src, 2, 3, 8)
        assertEquals(8, b.remaining())
        val got = FloatArray(8)
        b.get(got)
        assertEquals(listOf(3f, 4f, 5f, 0f, 0f, 0f, 0f, 0f), got.toList())
        // asking for more than the list holds, or from past its end, gives zeros and never throws
        val c = st.floatsPadded(src, 4, 10, 4)
        val g2 = FloatArray(4)
        c.get(g2)
        assertEquals(listOf(5f, 0f, 0f, 0f), g2.toList())
        val d = st.floatsPadded(src, 99, 3, 4)
        val g3 = FloatArray(4)
        d.get(g3)
        assertEquals(listOf(0f, 0f, 0f, 0f), g3.toList())
    }

    @Test
    fun theDataTextureNamesAreNotTakenByAPicture() {
        val parsed = GlTextures.parse(mapOf("iData" to "a.png", "iDataSize" to "b.png", "iTex0" to "c.png"))
        assertEquals(listOf("iTex0"), parsed.map { it.name })
    }
}
