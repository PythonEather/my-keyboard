package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt

/** 12.2.0 beta 27, PocketLight Sound Lab: the safe synth (capped noise, powerup, whoosh, smoothed AI waves, the noise warning) and mix for remix_sound. */
class SoundLabSafeTest {
    private val rate = SoundLab.RATE

    private fun white(n: Int = rate): Sound {
        val r = Random(7)
        return Sound(FloatArray(n) { r.nextFloat() * 2f - 1f }, rate)
    }

    private fun sine(hz: Double, n: Int = rate): Sound = Sound(FloatArray(n) { (0.5 * Math.sin(2 * Math.PI * hz * it / rate)).toFloat() }, rate)

    private fun peak(a: FloatArray): Float { var m = 0f; for (v in a) m = maxOf(m, abs(v)); return m }

    private fun rms(a: FloatArray, from: Int, to: Int): Double {
        var sum = 0.0
        for (i in from until to) sum += a[i].toDouble() * a[i]
        return sqrt(sum / (to - from))
    }

    private fun crossings(a: FloatArray, from: Int, to: Int): Int {
        var c = 0
        for (i in from + 1 until to) if ((a[i] >= 0f) != (a[i - 1] >= 0f)) c++
        return c
    }

    private fun refused(block: () -> Unit): Boolean = try { block(); false } catch (e: IllegalArgumentException) { true }

    @Test fun whiteNoiseGetsTheStaticWarning() {
        val r = SoundLab.report(white())
        assertTrue(r, r.contains("plain noise"))
    }

    @Test fun aPlainToneGetsNoWarning() {
        val r = SoundLab.report(sine(440.0))
        assertTrue(r, !r.contains("Warning"))
    }

    @Test fun aShrillToneIsWarned() {
        val r = SoundLab.report(sine(9000.0))
        assertTrue(r, r.contains("Warning"))
    }

    @Test fun aHarshToneGetsTheMilderWarning() {
        val r = SoundLab.report(sine(5000.0))
        assertTrue(r, r.contains("harsh and hissy"))
        assertTrue(r, !r.contains("plain noise"))
    }

    @Test fun noiseIsCappedWhateverIsAskedFor() {
        val hit = SoundLab.preset("hit")
        assertTrue(SoundLab.render(hit.copy(noise = 1f)).data.contentEquals(SoundLab.render(hit.copy(noise = SoundLab.NOISE_MAX)).data))
        val whoosh = SoundLab.preset("whoosh")
        assertTrue(SoundLab.render(whoosh.copy(noise = 1f)).data.contentEquals(SoundLab.render(whoosh.copy(noise = SoundLab.WHOOSH_NOISE_MAX)).data))
    }

    @Test fun everyPresetStaysInsideTheLimitsAndIsNotStatic() {
        for (t in SoundLab.TYPES) {
            val s = SoundLab.render(SoundLab.preset(t))
            assertTrue("$t is empty", s.data.isNotEmpty())
            assertTrue("$t has a value that is not a number", s.data.all { it.isFinite() })
            assertTrue("$t is too loud", peak(s.data) <= 0.951f)
            val r = SoundLab.report(s)
            assertTrue("$t: $r", !r.contains("plain noise"))
        }
    }

    @Test fun theNewPresetsAreInTheLists() {
        assertTrue("powerup" in SoundLab.TYPES && "whoosh" in SoundLab.TYPES)
        assertTrue("powerup" in SoundLab.KINDS && "whoosh" in SoundLab.KINDS)
    }

    @Test fun aPowerupRises() {
        val a = SoundLab.render(SoundLab.preset("powerup")).data
        val n = a.size
        val early = crossings(a, 0, n / 5) / (0.2 * n)
        val late = crossings(a, n * 4 / 5, n * 19 / 20) / (0.15 * n)
        assertTrue("early $early, late $late", late > early * 1.3)
    }

    @Test fun aWhooshSwellsAndFades() {
        val a = SoundLab.render(SoundLab.preset("whoosh")).data
        val n = a.size
        val middle = rms(a, n * 2 / 5, n * 3 / 5)
        assertTrue(middle > 3 * rms(a, 0, n / 10))
        assertTrue(middle > 3 * rms(a, n * 9 / 10, n))
    }

    @Test fun aSineWaveFromAnAiSurvives() {
        val w = SoundLab.safeWave(SoundLab.shape("sine"))
        assertEquals(64, w.size)
        assertTrue(abs(w.maxOf { abs(it) } - 1f) < 1e-4f)
    }

    @Test fun aStaticWaveFromAnAiIsRefused() {
        val r = Random(3)
        assertTrue(refused { SoundLab.safeWave(List(512) { r.nextFloat() * 2f - 1f }) })
        assertTrue(refused { SoundLab.safeWave(List(3) { 1f }) })
    }

    @Test fun smoothingRoundsTheCorners() {
        val w = SoundLab.safeWave(SoundLab.shape("square"))
        for (i in w.indices) assertTrue("step $i", abs(w[(i + 1) % w.size] - w[i]) < 1.5f)
    }

    @Test fun aHigherPitchIsShorter() {
        val a = sine(440.0, 22050)
        assertEquals(11025, SoundLab.mix(a, pitch = 2f).data.size)
        assertEquals(44100, SoundLab.mix(a, pitch = 0.5f).data.size)
    }

    @Test fun volumeLowersAndNeverRaises() {
        val s = SoundLab.mix(sine(440.0, 22050), volume = 0.5f)
        assertTrue(peak(s.data) < 0.3f)
    }

    @Test fun aLayerNeverClips() {
        val loud = Sound(FloatArray(22050) { 0.9f }, rate)
        val s = SoundLab.mix(loud, 1f, 1f, loud, 1f, 1f, 0f)
        assertEquals(22050, s.data.size)
        assertTrue(peak(s.data) <= 0.951f)
    }

    @Test fun aLayerCanStartLater() {
        val b = sine(880.0, 11025)
        val s = SoundLab.mix(b, layer = b, layerDelay = 0.5f)
        assertEquals(22050 + 11025, s.data.size)
    }

    @Test fun aLayerAtAnotherRateIsMixedAtTheRateOfTheBase() {
        val base = sine(440.0, 22050)
        val slow = Sound(FloatArray(11025) { 0.3f }, 22050)
        val s = SoundLab.mix(base, layer = slow)
        assertEquals(rate, s.rate)
        assertEquals(22050, s.data.size)
    }
}
