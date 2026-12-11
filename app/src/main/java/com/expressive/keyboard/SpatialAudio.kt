package com.expressive.keyboard

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * 12.1.0 beta 75, PocketLight positional audio (Lua plugins).
 *
 * The listener and the sound sources are points in the same world as the 3D scene (+Y up, yaw 0 faces -Z, a positive yaw turns left,
 * units are the author's own, 1 unit = 1 metre for the doppler effect). A plugin tells the engine where the listener is once per frame
 * with kb.audioListener, and gives a sound a position with `pos` in kb.playAudio / kb.setAudio. The engine then works out pan and
 * distance for every positional sound (and, if asked, the doppler pitch) and feeds them to the voice, which already knows how to
 * turn pan and distance into left and right volume (VoiceMath in ModVoice.kt).
 *
 * No Android classes here, so it is unit-tested on a plain JVM (SpatialAudioTest).
 */
internal object SpatialAudio {
    const val SPEED_OF_SOUND = 343f

    /** Under this horizontal distance a sound is pulled to the centre: a sound inside your head has no side. */
    const val PAN_FADE = 1f

    class Listener(var x: Float = 0f, var y: Float = 0f, var z: Float = 0f, var yaw: Float = 0f)

    /** Straight-line distance from the listener to a point. */
    fun distance(l: Listener, x: Float, y: Float, z: Float): Float {
        val dx = x - l.x
        val dy = y - l.y
        val dz = z - l.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /**
     * Pan -1 (left) .. 1 (right). Only the flat direction counts (height does not move a sound sideways). A sound straight ahead or
     * straight behind is 0. The listener faces -Z at yaw 0 and a positive yaw turns left, the same as the scene camera.
     */
    fun pan(l: Listener, x: Float, z: Float): Float {
        val dx = x - l.x
        val dz = z - l.z
        val flat = sqrt(dx * dx + dz * dz)
        if (flat < 1e-4f) return 0f
        val a = Math.toRadians(l.yaw.toDouble())
        val right = (dx * cos(a) - dz * sin(a)).toFloat() / flat
        return (right * minOf(1f, flat / PAN_FADE)).coerceIn(-1f, 1f)
    }

    /** Values are rounded so that a small move does not make a call to the media service: pan 0.02, distance 0.05, pitch 0.01. */
    fun roundPan(v: Float): Float = Math.round(v * 50f) / 50f
    fun roundDistance(v: Float): Float = Math.round(v * 20f) / 20f
    fun roundPitch(v: Float): Float = Math.round(v * 100f) / 100f

    /**
     * Follows how fast the distance to one sound changes. [radial] is in units per second, positive when the sound moves away.
     * It is smoothed (a frame-to-frame difference is noisy) and a jump (a teleport, a long pause) does not count as speed.
     */
    class Doppler {
        private var lastDistance = Float.NaN
        private var lastMs = 0L
        var radial = 0f
            private set

        fun update(distance: Float, nowMs: Long): Float {
            if (lastDistance.isNaN()) {
                lastDistance = distance
                lastMs = nowMs
                return radial
            }
            val dt = (nowMs - lastMs) / 1000f
            if (dt < 0.005f) return radial
            val raw = (distance - lastDistance) / dt
            val jump = dt > 0.5f || abs(raw) > 2f * SPEED_OF_SOUND
            if (jump) {
                radial = 0f
            } else {
                val k = 1f - exp(-dt * 12f)
                radial += (raw - radial) * k
            }
            lastDistance = distance
            lastMs = nowMs
            return radial
        }

        /** The pitch factor for a sound that moves with this speed. [strength] 0 is no effect, 1 is real physics, 2 is twice as much. */
        fun factor(strength: Float): Float = pitchFactor(radial, strength)

        fun reset() {
            lastDistance = Float.NaN
            radial = 0f
        }
    }

    /** A sound moving away (positive [radial]) is lower, a sound coming closer is higher. The result stays between 0.5 and 2. */
    fun pitchFactor(radial: Float, strength: Float): Float {
        if (strength <= 0f) return 1f
        val r = radial.coerceIn(-0.7f * SPEED_OF_SOUND, 0.7f * SPEED_OF_SOUND)
        val real = SPEED_OF_SOUND / (SPEED_OF_SOUND + r)
        return (1f + (real - 1f) * strength).coerceIn(0.5f, 2f)
    }

    /** What the voice needs for one moment: pan, distance and the doppler factor of its pitch. */
    class Placement(val pan: Float, val distance: Float, val pitchFactor: Float)

    /** One call for everything above: used by the script host for each positional voice. */
    fun place(l: Listener, x: Float, y: Float, z: Float, doppler: Doppler?, strength: Float, nowMs: Long): Placement {
        val d = distance(l, x, y, z)
        var factor = 1f
        if (doppler != null && strength > 0f) {
            doppler.update(d, nowMs)
            factor = roundPitch(doppler.factor(strength))
        }
        return Placement(roundPan(pan(l, x, z)), roundDistance(d), factor)
    }
}
