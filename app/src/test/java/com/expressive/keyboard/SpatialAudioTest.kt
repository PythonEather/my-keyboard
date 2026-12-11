package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 75, PocketLight positional audio: pan, distance and the doppler pitch, on a plain JVM. */
class SpatialAudioTest {
    private fun listener(x: Float = 0f, z: Float = 0f, yaw: Float = 0f) = SpatialAudio.Listener(x, 0f, z, yaw)

    @Test fun soundAheadOrBehindIsInTheCentre() {
        val l = listener()
        assertEquals(0f, SpatialAudio.pan(l, 0f, -10f), 1e-4f)
        assertEquals(0f, SpatialAudio.pan(l, 0f, 10f), 1e-4f)
    }

    @Test fun soundOnTheRightPansRightAndLeftPansLeft() {
        val l = listener()
        assertEquals(1f, SpatialAudio.pan(l, 10f, 0f), 1e-4f)
        assertEquals(-1f, SpatialAudio.pan(l, -10f, 0f), 1e-4f)
    }

    @Test fun turningLeftMovesASoundToTheRight() {
        // yaw 90 faces -X, so a sound that was ahead (-Z) is now on the right
        val l = listener(yaw = 90f)
        assertEquals(1f, SpatialAudio.pan(l, 0f, -10f), 1e-3f)
        assertEquals(0f, SpatialAudio.pan(l, -10f, 0f), 1e-3f)
    }

    @Test fun soundInsideTheHeadHasNoSide() {
        val l = listener()
        assertEquals(0f, SpatialAudio.pan(l, 0f, 0f), 0f)
        assertEquals(0.5f, SpatialAudio.pan(l, 0.5f, 0f), 1e-4f)
    }

    @Test fun heightDoesNotPan() {
        val l = listener()
        assertEquals(0f, SpatialAudio.pan(l, 0f, -5f), 1e-4f)
        assertEquals(5f, SpatialAudio.distance(l, 0f, 5f, 0f), 1e-4f)
    }

    @Test fun distanceIsStraightLine() {
        assertEquals(5f, SpatialAudio.distance(listener(), 3f, 0f, 4f), 1e-4f)
        assertEquals(13f, SpatialAudio.distance(listener(x = 1f), 6f, 12f, 0f), 1e-4f)
    }

    @Test fun roundingKeepsSmallMovesQuiet() {
        assertEquals(SpatialAudio.roundPan(0.301f), SpatialAudio.roundPan(0.309f), 0f)
        assertEquals(SpatialAudio.roundDistance(10.01f), SpatialAudio.roundDistance(10.02f), 0f)
        assertEquals(1.0f, SpatialAudio.roundPitch(1.004f), 0f)
    }

    @Test fun dopplerIsLowerWhenMovingAwayAndHigherWhenComingCloser() {
        assertTrue(SpatialAudio.pitchFactor(30f, 1f) < 1f)
        assertTrue(SpatialAudio.pitchFactor(-30f, 1f) > 1f)
        assertEquals(1f, SpatialAudio.pitchFactor(0f, 1f), 1e-6f)
        assertEquals(1f, SpatialAudio.pitchFactor(50f, 0f), 0f)
    }

    @Test fun dopplerFollowsRealPhysicsAtStrengthOne() {
        // a sound coming closer at 34.3 m/s: f = c / (c - v) = 343 / 308.7
        assertEquals(343f / (343f - 34.3f), SpatialAudio.pitchFactor(-34.3f, 1f), 1e-4f)
        // strength 2 shifts twice as far
        val one = SpatialAudio.pitchFactor(-34.3f, 1f) - 1f
        assertEquals(one * 2f, SpatialAudio.pitchFactor(-34.3f, 2f) - 1f, 1e-4f)
    }

    @Test fun dopplerStaysBetweenHalfAndDouble() {
        assertTrue(SpatialAudio.pitchFactor(-10_000f, 4f) <= 2f)
        assertTrue(SpatialAudio.pitchFactor(10_000f, 4f) >= 0.5f)
    }

    @Test fun trackerReadsASpeedFromDistanceChanges() {
        val d = SpatialAudio.Doppler()
        var dist = 100f
        var t = 1000L
        d.update(dist, t)
        repeat(60) {
            t += 16
            dist -= 0.5f // 31.25 units a second towards the listener
            d.update(dist, t)
        }
        assertEquals(-31.25f, d.radial, 1.5f)
        assertTrue(d.factor(1f) > 1f)
    }

    @Test fun aTeleportIsNotSpeed() {
        val d = SpatialAudio.Doppler()
        d.update(10f, 1000L)
        d.update(10.1f, 1016L)
        d.update(900f, 1032L) // 55 000 units a second: a jump
        assertEquals(0f, d.radial, 0f)
        d.update(900f, 3000L) // a long pause is a jump too
        assertEquals(0f, d.radial, 0f)
    }

    @Test fun twoUpdatesInTheSameFrameDoNotCountTwice() {
        val d = SpatialAudio.Doppler()
        d.update(10f, 1000L)
        d.update(10.5f, 1016L)
        val r = d.radial
        d.update(10.5f, 1017L) // 1 ms later: ignored
        assertEquals(r, d.radial, 0f)
    }

    @Test fun placeGivesPanDistanceAndPitchTogether() {
        val l = listener()
        val dop = SpatialAudio.Doppler()
        val p = SpatialAudio.place(l, 3f, 0f, -4f, dop, 1f, 1000L)
        assertEquals(5f, p.distance, 1e-3f)
        assertEquals(0.6f, p.pan, 0.02f)
        assertEquals(1f, p.pitchFactor, 0f) // the first look has no speed yet
        val q = SpatialAudio.place(l, 3f, 0f, -4f, null, 0f, 1016L)
        assertEquals(1f, q.pitchFactor, 0f)
    }

    @Test fun volumeFallsWithDistanceThroughTheVoiceMath() {
        val near = VoiceMath.distanceGain(1f, 50f, 1f, 1f)
        val mid = VoiceMath.distanceGain(10f, 50f, 1f, 1f)
        val far = VoiceMath.distanceGain(50f, 50f, 1f, 1f)
        assertEquals(1f, near, 1e-4f)
        assertTrue(mid < near && mid > far)
        assertEquals(0f, far, 1e-4f)
        // a bigger refDistance keeps a sound loud for longer; a bigger rolloff makes it fade faster
        assertTrue(VoiceMath.distanceGain(10f, 50f, 8f, 1f) > mid)
        assertTrue(VoiceMath.distanceGain(10f, 50f, 1f, 3f) < mid)
    }
}
