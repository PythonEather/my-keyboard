package com.expressive.keyboard

/**
 * 12.1.0 beta 69: quality tiers. One name (Low, Medium, High) stands for a set of limits that the 3D renderer and the GL layer obey:
 * how many lights are shaded per pixel, the highest resolution factor, the highest frame rate, a draw distance for scenes that set none,
 * and the cheap sun shadow. Pure logic (no Android classes), unit-tested. The phone-specific parts are in [GlTierStore].
 *
 * Changing the tier while a game runs changes the limits that need no new shader (lights, resolution, frame rate, draw distance).
 * The cheap sun shadow is part of the shader, so it is applied when the 3D program is built, the next time a game screen opens.
 */
enum class QualityTier(
    val id: String, val label: String,
    /** Lights shaded per pixel (at most 8). */
    val lights: Int,
    /** The picture is never drawn above this fraction of the layer's resolution. */
    val maxScale: Float,
    /** The frame rate is never above this. */
    val fpsCap: Int,
    /** Draw distance in metres for a scene that sets none (0 = no limit). A scene's own `drawDistance` is also cut to this. */
    val distance: Float,
    /** One shadow read per pixel instead of nine (applies when the 3D program is built). */
    val fastShadow: Boolean
) {
    LOW("low", "Low", 2, 0.7f, 30, 100f, true),
    MEDIUM("medium", "Medium", 4, 1f, 60, 0f, true),
    HIGH("high", "High", 8, 1f, 60, 0f, false);

    fun lower(): QualityTier? = if (ordinal > 0) entries[ordinal - 1] else null
    fun higher(): QualityTier? = if (ordinal < entries.size - 1) entries[ordinal + 1] else null

    companion object {
        fun byId(id: String?): QualityTier? = entries.firstOrNull { it.id == id }

        /** The tier a phone starts on when nobody chose one: by memory. A phone that says it is low on memory, or has 2 GB or less, starts on Low. */
        fun classify(totalMb: Long, lowRam: Boolean): QualityTier = when {
            lowRam || (totalMb in 1..2200) -> LOW
            totalMb in 1..3600 -> MEDIUM
            else -> HIGH
        }
    }
}

/**
 * Decides when the tier should change, from how long frames take and whether the resolution has nowhere left to go.
 * Down: the resolution step is already at its lowest (or locked) and the smoothed frame time is still over 90% of the budget for [DOWN_FRAMES] frames.
 * Up: the resolution is at full size and the frame time is under 55% of the budget for [upNeeded] frames. A step up that is followed by a step
 * down within [FLIP_FRAMES] frames doubles the wait for the next step up (up to [MAX_UP_FRAMES]), and the wait resets after [STABLE_FRAMES] calm frames.
 * Returns -1 (one tier down), 1 (one tier up) or 0.
 */
class TierGovernor {
    private var avg = 0.0
    private var pressure = 0
    private var calm = 0
    private var upNeeded = UP_FRAMES
    private var sinceUp = NEVER
    private var stable = 0

    fun frame(ms: Double, budgetMs: Double, resolutionAtMinimum: Boolean, resolutionAtFull: Boolean): Int {
        avg = if (avg == 0.0) ms else avg * 0.9 + ms * 0.1
        if (sinceUp < NEVER) sinceUp++
        stable++
        if (stable >= STABLE_FRAMES) upNeeded = UP_FRAMES
        pressure = if (resolutionAtMinimum && avg > budgetMs * 0.9) pressure + 1 else 0
        calm = if (resolutionAtFull && avg < budgetMs * 0.55) calm + 1 else 0
        if (pressure >= DOWN_FRAMES) {
            pressure = 0
            calm = 0
            stable = 0
            avg = 0.0
            if (sinceUp < FLIP_FRAMES) upNeeded = minOf(upNeeded * 2, MAX_UP_FRAMES)
            return -1
        }
        if (calm >= upNeeded) {
            calm = 0
            stable = 0
            avg = 0.0
            sinceUp = 0
            return 1
        }
        return 0
    }

    fun reset() {
        avg = 0.0; pressure = 0; calm = 0; upNeeded = UP_FRAMES; sinceUp = NEVER; stable = 0
    }

    private companion object {
        const val DOWN_FRAMES = 300
        const val UP_FRAMES = 1800
        const val MAX_UP_FRAMES = 14400
        const val FLIP_FRAMES = 3600
        const val STABLE_FRAMES = 18000
        const val NEVER = 1_000_000
    }
}

/**
 * The tier in force for the whole app (every GL layer reads it). `auto` = the tier follows the phone and the frame times; otherwise the
 * author of the phone chose it in Settings and it never moves by itself.
 */
object GlTier {
    @Volatile var current: QualityTier = QualityTier.HIGH
        private set
    @Volatile var auto: Boolean = true
        private set
    @Volatile private var note: String? = null
    @Volatile private var changes = 0

    /** Where the tier comes from now: `mode` is "auto" or a tier id; `start` is the tier an automatic phone begins on. */
    fun configure(mode: String, start: QualityTier) {
        val fixed = QualityTier.byId(mode)
        auto = fixed == null
        val next = fixed ?: start
        if (next != current) {
            current = next
            note = if (fixed != null) "chosen in Settings" else "start tier of this phone"
        } else if (note == null) {
            note = if (fixed != null) "chosen in Settings" else "start tier of this phone"
        }
    }

    /** One step by the frame-time rule. Returns the new tier, or null when nothing changed (a fixed tier, or already at the end). */
    fun move(delta: Int, why: String): QualityTier? {
        if (!auto) return null
        val next = (if (delta < 0) current.lower() else current.higher()) ?: return null
        current = next
        changes++
        note = (if (delta < 0) "lowered: " else "raised: ") + why
        return next
    }

    /** One line for the report and the plugin docs. */
    fun line(): String =
        "Quality tier: " + (if (auto) "auto" else "fixed") + ", now " + current.label + " (" + current.lights + " lights, resolution up to x" +
            String.format(java.util.Locale.US, "%.2f", current.maxScale) + ", up to " + current.fpsCap + " fps" +
            (if (current.distance > 0f) ", draw distance " + current.distance.toInt() + " m" else "") +
            (if (current.fastShadow) ", cheap sun shadow" else "") + "), " + (note ?: "not set yet") + ", changes since start: " + changes

    /**
     * 12.2.0 beta 66: the view distance picked on the Studio toolbar, in metres: 0 is no limit, below 0 is not picked (the tier decides).
     * It counts only while a Studio is open ([studioOpen]) and then wins over the scene's own distance and the tier's.
     */
    @Volatile var studioDistance: Float = -1f
    @Volatile var studioOpen: Boolean = false

    /** The draw distance in force: the scene's own, cut to the tier's when the tier has one. 0 = none. */
    fun distanceFor(scene: Float): Float {
        if (studioOpen && studioDistance >= 0f) return studioDistance
        val t = current.distance
        return if (t <= 0f) scene else if (scene <= 0f) t else minOf(scene, t)
    }
}
