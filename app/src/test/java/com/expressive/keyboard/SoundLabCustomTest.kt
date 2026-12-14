package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 12.2.0 beta 23, PocketLight Sound Lab: custom waves (type "custom"), their checks, and the recipe that keeps them. */
class SoundLabCustomTest {
    private fun hz(a: FloatArray, rate: Int): Double {
        var crossings = 0
        for (i in 1 until a.size) if ((a[i] >= 0f) != (a[i - 1] >= 0f)) crossings++
        return crossings / 2.0 / (a.size.toDouble() / rate)
    }

    private fun refused(block: () -> Unit): Boolean = try { block(); false } catch (e: IllegalArgumentException) { true }

    private val sine = SfxParams("custom", 0.5f, 0.4f, 0f, 0f, 0f, 1f, 1, 0f, SoundLab.shape("sine"))

    @Test fun aCustomSinePlaysAtThePitchTheSliderSays() {
        val s = SoundLab.render(sine)
        val want = 60.0 * Math.pow(2.0, 0.4 * 5)
        assertTrue("got ${hz(s.data, s.rate)} Hz, wanted $want", abs(hz(s.data, s.rate) - want) / want < 0.05)
    }

    @Test fun sweepSlidesThePitch() {
        val up = SoundLab.render(sine.copy(sweep = 1f)).data
        val down = SoundLab.render(sine.copy(sweep = -1f)).data
        val half = up.size / 2
        assertTrue(hz(up.copyOfRange(half, up.size), SoundLab.RATE) > hz(up.copyOfRange(0, half), SoundLab.RATE) * 1.5)
        assertTrue(hz(down.copyOfRange(half, down.size), SoundLab.RATE) < hz(down.copyOfRange(0, half), SoundLab.RATE) * 0.7)
    }

    @Test fun aDifferentWaveIsADifferentSound() {
        val a = SoundLab.render(sine).data
        val b = SoundLab.render(sine.copy(wave = SoundLab.shape("square"))).data
        assertTrue(!a.contentEquals(b))
    }

    @Test fun aWaveIsCentredAndScaled() {
        val w = SoundLab.cleanWave(List(32) { 0.5f + 0.3f * Math.sin(2 * Math.PI * it / 32).toFloat() })
        assertTrue(abs(w.sum() / w.size) < 1e-4f)
        assertTrue(abs(w.maxOf { abs(it) } - 1f) < 1e-4f)
    }

    @Test fun badWavesAreRefused() {
        assertTrue(refused { SoundLab.cleanWave(List(3) { 1f }) })
        assertTrue(refused { SoundLab.cleanWave(List(SoundLab.MAX_WAVE + 1) { 1f }) })
        assertTrue(refused { SoundLab.cleanWave(List(16) { 0f }) })
        assertTrue(refused { SoundLab.cleanWave(List(16) { Float.NaN }) })
        assertTrue(refused { SoundLab.shape("blob") })
        assertTrue(refused { SoundLab.harmonics(emptyList()) })
        assertTrue(refused { SoundLab.harmonics(List(SoundLab.MAX_HARMONICS + 1) { 1f }) })
    }

    @Test fun aFlatWaveInARecipePlaysAsASineInsteadOfFailing() {
        val s = SoundLab.render(sine.copy(wave = List(16) { 0f }))
        assertTrue(s.data.any { abs(it) > 0.1f })
    }

    @Test fun harmonicsMakeAWaveOfThePointsAsked() {
        assertEquals(128, SoundLab.harmonics(listOf(1f, 0.5f, 0.25f)).size)
        repeat(100) { SoundLab.randomWave() }
    }

    @Test fun theRecipeKeepsTheWave() {
        val p = sine.copy(wave = SoundLab.shape("triangle"), sweep = 0.25f)
        val back = SfxParams.fromMap(p.toMap())
        assertEquals("custom", back.type)
        assertEquals(0.25f, back.sweep, 0f)
        assertEquals(64, back.wave!!.size)
        val want = SoundLab.cleanWave(SoundLab.shape("triangle"))
        assertTrue(back.wave!!.zip(want).all { abs(it.first - it.second) < 0.002f })
    }

    @Test fun presetsAndOlderRecipesStillWork() {
        for (t in SoundLab.TYPES) assertTrue(SoundLab.render(SoundLab.preset(t)).data.isNotEmpty())
        val old = SfxParams.fromMap(SfxParams("laser").toMap())
        assertEquals("laser", old.type)
        assertNull(old.wave)
        assertTrue(!SfxParams("laser").toMap().containsKey("wave"))
        assertTrue(refused { SfxParams.fromMap(mapOf("type" to "nope")) })
    }
}
