package com.expressive.keyboard

import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 81: the diagnosis block, fed with numbers from a real report (a CPU-bound 3D layer, two freezes, a busy phone). Plain JVM. */
class ReportDiagnosisTest {
    private fun world(cpuShare: Double = 0.9) = DxLayer(
        "world", 3899L, 26.0, 39.2, 72.0, 28.5, 19.8, 11.5, 5.0, 671.0, 137.0, 0.0, 100.0, cpuShare
    )

    private fun monitor() = DxMonitor(
        59, 22, 45, 53, 95, true, 85, 0, 0, false, 3_300_000_000L, 55_600_000_000L, 960, 333,
        listOf(DxThread("mod-gl", 51), DxThread("auto-backup", 20))
    )

    private fun input(freezes: List<DxFreeze>) = DxInput(
        listOf(world()), freezes, null, null, 0L, monitor(),
        listOf(DxLua("solidAt", "main.lua:872", 13.0, listOf(Pair("blocked main.lua:877", 62.0)))), true,
        DxBackup(true, 18000L, 4000L, 35000L, "backup.zip (40 MB)", 7, "every day", true)
    )

    @Test
    fun aSceneBoundLayerIsNamedWithItsNumbersAndAFix() {
        val t = ReportDiagnosis.build(input(emptyList()))
        assertTrue(t, t.startsWith("===== DIAGNOSIS"))
        assertTrue(t, t.contains("CPU scene preparation"))
        assertTrue(t, t.contains("671 objects"))
        assertTrue(t, t.contains("Fix:"))
        assertTrue(t, t.contains("Next test:"))
        assertTrue(t, t.endsWith("the details follow ====="))
    }

    @Test
    fun aFreezeWhereTheThreadWaitedIsCalledWaiting() {
        val t = ReportDiagnosis.build(input(listOf(DxFreeze("world", 701.0, 680.0, 590.0, 40.0, 333L, 2L, 0, 643))))
        assertTrue(t, t.contains("freezes of 100 ms or more"))
        assertTrue(t, t.contains("1 waiting"))
        assertTrue(t, t.contains("garbage collector"))
    }

    @Test
    fun aFreezeWhereTheThreadWorkedIsCalledWork() {
        val t = ReportDiagnosis.build(input(listOf(DxFreeze("world", 600.0, 587.0, 566.0, 560.0, 0L, 0L, 0, 442))))
        assertTrue(t, t.contains("1 real CPU work"))
        assertTrue(t, t.contains("Spread new objects"))
    }

    @Test
    fun theHotLuaFunctionAndItsCallerAreListedAndTheBackupAndStorageAreFound() {
        val t = ReportDiagnosis.build(input(emptyList()))
        assertTrue(t, t.contains("solidAt"))
        assertTrue(t, t.contains("blocked main.lua:877 (62%)"))
        assertTrue(t, t.contains("automatic backup"))
        assertTrue(t, t.contains("Storage is almost full"))
        assertTrue(t, t.contains("Other apps or the system"))
    }

    @Test
    fun aHealthyRunSaysSo() {
        val ok = DxLayer("world", 500L, 60.0, 16.7, 1.0, 6.0, 3.0, 2.0, 1.0, 100.0, 20.0, 0.0, 100.0, 0.9)
        val t = ReportDiagnosis.build(DxInput(listOf(ok), emptyList(), null, null, 0L, null, emptyList(), true, null))
        assertTrue(t, t.contains("nothing in this run is outside normal limits"))
        assertTrue(t, t.contains("Checked and not the problem"))
    }
}
