package com.expressive.keyboard

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 12.2.0 beta 30: the flight recorder of the 3D layers and the bottleneck verdict. Plain JVM, no Android classes. */
class PerfRecorderTest {
    private var now = 1_000_000L

    @Before
    fun setUp() {
        PerfRecorder.on = true
        PerfRecorder.env = null
        PerfRecorder.clock = { now }
        PerfRecorder.reset()
    }

    @After
    fun tearDown() {
        PerfRecorder.reset()
        PerfRecorder.clock = { System.currentTimeMillis() }
    }

    private fun ns(ms: Double): Long = (ms * 1_000_000.0).toLong()

    /** Records [n] frames of one layer; [gapMs] may be a function of the frame number so a test can make uneven frames. */
    private fun frames(
        n: Int, layer: String = "world", gapMs: (Int) -> Double, drawMs: Double, sceneMs: Double = drawMs * 0.7, collectMs: Double = 0.5,
        groupMs: Double = 0.5, swapMs: Double = 1.0, skips: Int = 0
    ) {
        for (i in 0 until n) {
            now += 17L
            PerfRecorder.frame(
                layer, ns(gapMs(i)), ns(drawMs), ns(sceneMs), ns(collectMs), ns(groupMs), 0L, ns(swapMs),
                20, 100, 300, skips, 100, 0, "high", true
            )
        }
    }

    @Test
    fun nothingRecordedSaysSo() {
        assertEquals(0L, PerfRecorder.frameCount())
        assertEquals(PerfRecorder.EMPTY_TEXT, PerfRecorder.verdictText())
    }

    @Test
    fun tooFewFramesAreNotJudged() {
        frames(10, gapMs = { 16.7 }, drawMs = 6.0)
        assertTrue(PerfRecorder.verdictText().contains("too few to judge"))
    }

    @Test
    fun aSmoothGameIsCalledSmooth() {
        frames(80, gapMs = { 16.7 }, drawMs = 6.0)
        val v = PerfRecorder.verdictText()
        assertTrue(v, v.contains("Smooth"))
        assertFalse(v, v.contains("Bottleneck"))
    }

    @Test
    fun aLongBufferSwapIsTheGpu() {
        frames(80, gapMs = { 33.0 }, drawMs = 28.0, sceneMs = 20.0, swapMs = 15.0)
        val v = PerfRecorder.verdictText()
        assertTrue(v, v.contains("Bottleneck: GPU"))
    }

    @Test
    fun anEvenFrameTimeWithLittleDrawIsACapNotLag() {
        frames(80, gapMs = { 33.3 }, drawMs = 6.0)
        val v = PerfRecorder.verdictText()
        assertTrue(v, v.contains("Steady frame cap"))
    }

    @Test
    fun idleGapsAreNotSlowFrames() {
        frames(60, gapMs = { 16.7 }, drawMs = 6.0)
        frames(1, gapMs = { 500.0 }, drawMs = 6.0, skips = 5)
        val v = PerfRecorder.verdictText()
        assertTrue(v, v.contains("1 idle gaps"))
        assertFalse(v, v.contains("Spikes"))
    }

    @Test
    fun unevenFramesWithAnIdleLoopPointToTheScript() {
        frames(80, gapMs = { if (it % 2 == 0) 20.0 else 46.0 }, drawMs = 5.0, skips = 2)
        val v = PerfRecorder.verdictText()
        assertTrue(v, v.contains("Bottleneck: the script"))
    }

    @Test
    fun resetEmptiesFramesAndMarks() {
        frames(40, gapMs = { 16.7 }, drawMs = 6.0)
        PerfRecorder.mark("drive start")
        assertEquals(40L, PerfRecorder.frameCount())
        assertTrue(PerfRecorder.marksText().contains("drive start"))
        PerfRecorder.reset()
        assertEquals(0L, PerfRecorder.frameCount())
        assertEquals("", PerfRecorder.marksText())
    }

    @Test
    fun whenOffNothingIsRecorded() {
        PerfRecorder.on = false
        frames(40, gapMs = { 16.7 }, drawMs = 6.0)
        assertEquals(0L, PerfRecorder.frameCount())
    }

    @Test
    fun theReportBlockHoldsVerdictAndMarks() {
        assertEquals(null, PerfRecorder.reportBlock())
        frames(60, gapMs = { 16.7 }, drawMs = 6.0)
        PerfRecorder.mark("run two")
        val block = PerfRecorder.reportBlock()!!
        assertTrue(block, block.startsWith("Bottleneck finder"))
        assertTrue(block, block.contains("run two"))
    }

    // ---- 12.2.0 beta 31

    /** Records [n] frames of [layer] with no objects and a draw of [drawMs]; the last one is drawn off the game screen when [lastOnGame] is false. */
    private fun emptyFrames(n: Int, layer: String, gapMs: Double, drawMs: Double, lastOnGame: Boolean) {
        for (i in 0 until n) {
            now += 17L
            PerfRecorder.frame(
                layer, ns(gapMs), ns(drawMs), ns(drawMs * 0.7), ns(0.1), ns(0.1), 0L, ns(1.0),
                1, 0, 10, 0, 100, 0, "medium", if (i == n - 1) lastOnGame else true
            )
        }
    }

    @Test
    fun aSecondLayerThatDrawsNothingButCostsIsNamed() {
        frames(80, layer = "world", gapMs = { 16.7 }, drawMs = 6.0)
        emptyFrames(80, "fx", 18.9, 6.2, true)
        val v = PerfRecorder.verdictText()
        assertTrue(v, v.contains("All layers together spend"))
        assertTrue(v, v.contains("Layer fx draws no objects"))
        assertFalse(v, v.contains("Layer world draws no objects"))
    }

    @Test
    fun oneLayerGetsNoAllLayersLine() {
        frames(80, gapMs = { 16.7 }, drawMs = 6.0)
        assertFalse(PerfRecorder.verdictText().contains("All layers together"))
    }

    @Test
    fun theScreenLabelCountsFramesAndNotJustTheLastOne() {
        emptyFrames(100, "world", 16.7, 5.0, false)
        val t = PerfRecorder.layersText()
        assertTrue(t, t.contains("(on the game screen,"))
        assertFalse(t, t.contains("not on the game screen"))
    }

    @Test
    fun aLayerNeverOnTheGameScreenSaysSo() {
        for (i in 0 until 50) {
            now += 17L
            PerfRecorder.frame("studio", ns(16.7), ns(5.0), ns(3.0), ns(0.1), ns(0.1), 0L, ns(1.0), 1, 10, 10, 0, 100, 0, "high", false)
        }
        assertTrue(PerfRecorder.layersText().contains("(not on the game screen,"))
    }
}
