package com.expressive.keyboard

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 12.2.0 beta 60: the memory budget of a plugin and the stop at 95%. Plain JVM, no Android classes. */
class PluginMemoryTest {
    private val mb = MemoryBudgetLogic.MB

    private class FakeEnv(val kb: Long, val is64: Boolean = true, val avail: Long = 0L, val low: Long = 0L) : MemEnv {
        override fun totalKb(): Long = kb
        override fun is64Bit(): Boolean = is64
        override fun availBytes(): Long = avail
        override fun lowBytes(): Long = low
    }

    @Before
    fun setUp() {
        PluginMemory.reset()
    }

    @After
    fun tearDown() {
        PluginMemory.reset()
    }

    @Test
    fun budgetIsAnEighthOfTheRamBetweenTheBounds() {
        assertEquals(512 * mb, MemoryBudgetLogic.budgetBytes(4L * 1024 * 1024, true))
        assertEquals(128 * mb, MemoryBudgetLogic.budgetBytes(1L * 1024 * 1024, true))
        assertEquals(128 * mb, MemoryBudgetLogic.budgetBytes(512L * 1024, true))
        assertEquals(1024 * mb, MemoryBudgetLogic.budgetBytes(16L * 1024 * 1024, true))
    }

    @Test
    fun aThirtyTwoBitAppGetsAtMost384Mb() {
        assertEquals(384 * mb, MemoryBudgetLogic.budgetBytes(8L * 1024 * 1024, false))
    }

    @Test
    fun unknownMemoryGivesTheDefaultBudget() {
        assertEquals(MemoryBudgetLogic.UNKNOWN_BUDGET, MemoryBudgetLogic.budgetBytes(0L, true))
    }

    @Test
    fun theStopIsAtNinetyFivePercent() {
        assertTrue(MemoryBudgetLogic.tripped(95L, 100L))
        assertTrue(MemoryBudgetLogic.tripped(100L, 100L))
        assertFalse(MemoryBudgetLogic.tripped(94L, 100L))
        assertFalse(MemoryBudgetLogic.tripped(10L, 0L))
        assertEquals(50, MemoryBudgetLogic.percent(50L, 100L))
        assertEquals(0, MemoryBudgetLogic.percent(50L, 0L))
    }

    @Test
    fun theBudgetShrinksWhenThePhoneIsLowOnFreeMemoryButNeverBelowWhatIsHeld() {
        val budget = 512 * mb
        // unknown free memory: the fixed budget
        assertEquals(budget, MemoryBudgetLogic.effective(budget, 10 * mb, 0L, 0L))
        // 100 MB above the low-memory line: three quarters of it stay available on top of what the plugin holds
        assertEquals(175 * mb, MemoryBudgetLogic.effective(budget, 100 * mb, 200 * mb, 100 * mb))
        // a small plugin is never stopped because the phone is low
        assertEquals(MemoryBudgetLogic.FLOOR, MemoryBudgetLogic.effective(budget, 0L, 50 * mb, 100 * mb))
        // plenty of free memory: the fixed budget
        assertEquals(budget, MemoryBudgetLogic.effective(budget, 10 * mb, 4096 * mb, 100 * mb))
    }

    @Test
    fun aPluginBelowTheLimitIsNotStopped() {
        PluginMemory.configure(FakeEnv(4L * 1024 * 1024))
        var tripped: PluginMemory.Report? = null
        PluginMemory.tripHandler = { tripped = it }
        PluginMemory.set("a", PluginMemory.MODELS, "scene", 200 * mb)
        assertNull(tripped)
        assertFalse(PluginMemory.isStopped("a"))
        assertEquals(200 * mb, PluginMemory.used("a"))
    }

    @Test
    fun aPluginAtNinetyFivePercentIsStoppedOnceWithAReport() {
        PluginMemory.configure(FakeEnv(4L * 1024 * 1024))
        val reports = ArrayList<PluginMemory.Report>()
        PluginMemory.tripHandler = { reports.add(it) }
        PluginMemory.set("a", PluginMemory.MODELS, "scene", 300 * mb)
        PluginMemory.set("a", PluginMemory.TEXTURES, "scene", 190 * mb, "picture big.png was loaded")
        assertEquals(1, reports.size)
        assertTrue(PluginMemory.isStopped("a"))
        val r = reports[0]
        assertEquals("a", r.pluginId)
        assertEquals(490 * mb, r.usedBytes)
        assertEquals(512 * mb, r.budgetBytes)
        assertTrue(r.percent >= 95)
        assertEquals("picture big.png was loaded", r.cause)
        assertEquals(300 * mb, r.parts[PluginMemory.MODELS])
        assertNotNull(PluginMemory.lastReport("a"))
        // a stopped plugin is not counted or stopped again
        PluginMemory.set("a", PluginMemory.MODELS, "scene", 500 * mb)
        assertEquals(1, reports.size)
        assertEquals(490 * mb, PluginMemory.used("a"))
    }

    @Test
    fun anotherPluginIsNotAffected() {
        PluginMemory.configure(FakeEnv(4L * 1024 * 1024))
        PluginMemory.tripHandler = { }
        PluginMemory.set("a", PluginMemory.MODELS, "scene", 500 * mb)
        PluginMemory.set("b", PluginMemory.MODELS, "scene", 50 * mb)
        assertTrue(PluginMemory.isStopped("a"))
        assertFalse(PluginMemory.isStopped("b"))
    }

    @Test
    fun loadingThePluginAgainStartsFromZero() {
        PluginMemory.configure(FakeEnv(4L * 1024 * 1024))
        PluginMemory.tripHandler = { }
        PluginMemory.set("a", PluginMemory.MODELS, "scene", 500 * mb)
        assertTrue(PluginMemory.isStopped("a"))
        PluginMemory.onLoaded("a")
        assertFalse(PluginMemory.isStopped("a"))
        assertEquals(0L, PluginMemory.used("a"))
    }

    @Test
    fun theSourcesOfOneKindAreAddedUp() {
        PluginMemory.configure(FakeEnv(4L * 1024 * 1024))
        PluginMemory.tripHandler = { }
        PluginMemory.set("a", PluginMemory.TEXTURES, "layer1", 10 * mb)
        PluginMemory.set("a", PluginMemory.TEXTURES, "layer2", 5 * mb)
        PluginMemory.set("a", PluginMemory.LUA, "plugin", 2 * mb)
        val b = PluginMemory.breakdown("a")
        assertEquals(15 * mb, b[PluginMemory.TEXTURES])
        assertEquals(2 * mb, b[PluginMemory.LUA])
        assertEquals(17 * mb, PluginMemory.used("a"))
    }

    @Test
    fun objectsAreCountedWithAnEstimatePerObject() {
        PluginMemory.configure(FakeEnv(4L * 1024 * 1024))
        PluginMemory.tripHandler = { }
        PluginMemory.setObjects("a", "scene", 1000)
        PluginMemory.setObjects("a", "map", 500)
        assertEquals(1500L * MemoryBudgetLogic.OBJECT_BYTES, PluginMemory.used("a"))
    }

    @Test
    fun aHugeSceneStopsThePluginByItsObjects() {
        PluginMemory.configure(FakeEnv(4L * 1024 * 1024))
        val reports = ArrayList<PluginMemory.Report>()
        PluginMemory.tripHandler = { reports.add(it) }
        // 512 MB budget, 1200 bytes an object: about 425,000 objects reach 95%
        PluginMemory.setObjects("a", "scene", 400_000)
        assertTrue(reports.isEmpty())
        PluginMemory.setObjects("a", "scene", 430_000)
        assertEquals(1, reports.size)
        assertEquals(430_000, reports[0].objects)
    }

    @Test
    fun stopNowStopsAtOnceWhateverTheNumbersSay() {
        PluginMemory.configure(FakeEnv(4L * 1024 * 1024))
        val reports = ArrayList<PluginMemory.Report>()
        PluginMemory.tripHandler = { reports.add(it) }
        PluginMemory.set("a", PluginMemory.LUA, "plugin", 1 * mb)
        PluginMemory.stopNow("a", "the Lua VM ran into its own limit")
        assertEquals(1, reports.size)
        assertTrue(PluginMemory.isStopped("a"))
        PluginMemory.stopNow("a", "again")
        assertEquals(1, reports.size)
    }

    @Test
    fun theStatusLineNamesTheBudgetAndAStoppedPlugin() {
        PluginMemory.configure(FakeEnv(4L * 1024 * 1024))
        PluginMemory.tripHandler = { }
        assertTrue(PluginMemory.statusLine().contains("512.0 MB"))
        PluginMemory.set("a", PluginMemory.MODELS, "scene", 420 * mb)
        assertTrue(PluginMemory.statusLine().contains("close to the limit"))
        PluginMemory.set("a", PluginMemory.MODELS, "scene", 500 * mb)
        assertTrue(PluginMemory.statusLine().contains("STOPPED for memory: a"))
    }
}
