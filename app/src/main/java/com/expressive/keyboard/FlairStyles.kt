package com.expressive.keyboard

// ============================================================================
// FLAIR (beta 90): 30 more ways for the keyboard to open and for panels to change.
// No Android code in this file, so the numbers can be tested on a computer (FlairTest).
//
// One style is one row of the table below: where it starts (shift, size, tilt, twist), the point it moves
// around (origin), how fast it becomes visible, and the spring that drives it (damping: 1 is smooth, 0.3 is jelly).
// The spring's progress p runs 0 -> 1 and may pass 1 a little; every start value is moved by (1 - p),
// so a spring that overshoots makes the style overshoot, and a stiff critically damped spring makes it silk.
// Shift is a share of the keyboard's width (tx) or height (ty); sizes are added to 1; angles are degrees.
// ============================================================================

class FlairPose(
    val alpha: Float,
    val sx: Float, val sy: Float,
    val tx: Float, val ty: Float,
    val rx: Float, val ry: Float, val rz: Float
)

class FlairStyle(
    val id: String,
    val name: String,
    val group: String,
    /** Start shift: share of the width (right is plus) and of the height (down is plus). */
    val dtx: Float = 0f, val dty: Float = 0f,
    /** Start size added to 1: -0.3 starts at 70%, +0.18 starts at 118%. */
    val dsx: Float = 0f, val dsy: Float = 0f,
    /** Start tilt around the horizontal axis, twist around the vertical axis, and spin, in degrees. */
    val drx: Float = 0f, val dry: Float = 0f, val drz: Float = 0f,
    /** The point everything turns and grows around (0..1 of width and height). */
    val ox: Float = 0.5f, val oy: Float = 0.5f,
    /** Progress at which it starts to show and at which it is fully shown. */
    val fadeFrom: Float = 0f, val fadeTo: Float = 0.5f,
    val damping: Float = 0.9f, val stiffness: Float = 300f,
    /** How long the old picture takes to leave (milliseconds at speed x1). */
    val exitMs: Int = 140
) {
    val is3d: Boolean get() = drx != 0f || dry != 0f

    /** Every number that makes the style what it is; two styles never share all of them. */
    fun fingerprint(): List<Float> = listOf(
        dtx, dty, dsx, dsy, drx, dry, drz, ox, oy, fadeFrom, fadeTo, damping, stiffness
    )
}

object Flair {
    val ALL: List<FlairStyle> = listOf(
        // ---- Premium: smooth, almost no bounce
        FlairStyle("SILK", "Silk", "Premium", dty = 0.10f, oy = 1f, fadeTo = 0.6f, damping = 1f, stiffness = 300f),
        FlairStyle("DRIFT", "Drift", "Premium", dtx = -0.06f, dty = 0.08f, fadeTo = 0.7f, damping = 0.9f, stiffness = 170f, exitMs = 170),
        FlairStyle("GLIDE", "Glide", "Premium", dtx = -0.30f, fadeTo = 0.5f, damping = 0.95f, stiffness = 320f),
        FlairStyle("SKATE", "Skate", "Premium", dtx = 0.30f, dty = 0.04f, drz = 3f, ox = 1f, oy = 1f, fadeTo = 0.45f, damping = 0.8f, stiffness = 420f),
        FlairStyle("DESCEND", "Descend", "Premium", dty = -0.12f, oy = 0f, fadeTo = 0.6f, damping = 0.95f, stiffness = 300f),
        FlairStyle("SHEET", "Sheet", "Premium", dty = 1f, oy = 1f, fadeTo = 0.05f, damping = 1f, stiffness = 220f, exitMs = 160),
        FlairStyle("BLOOM", "Bloom", "Premium", dsx = -0.30f, dsy = -0.30f, oy = 1f, fadeTo = 0.6f, damping = 0.78f, stiffness = 320f),
        FlairStyle("IRIS", "Iris", "Premium", dsx = -0.65f, dsy = -0.65f, fadeTo = 0.3f, damping = 1f, stiffness = 280f),
        FlairStyle("ZOOM", "Zoom", "Premium", dsx = 0.18f, dsy = 0.18f, fadeTo = 0.5f, damping = 1f, stiffness = 260f),
        FlairStyle("TILT_RISE", "Tilt rise", "Premium", dty = 0.10f, drx = 24f, oy = 1f, fadeTo = 0.6f, damping = 0.95f, stiffness = 240f),
        // ---- Shapes: the picture grows out of an edge or a corner
        FlairStyle("SNAP", "Snap", "Shapes", dsx = 0.05f, dsy = 0.05f, oy = 1f, fadeTo = 0.15f, damping = 0.6f, stiffness = 900f, exitMs = 90),
        FlairStyle("CURTAIN", "Curtain", "Shapes", dsy = -0.98f, oy = 1f, fadeTo = 0.2f, damping = 1f, stiffness = 300f),
        FlairStyle("SHADE", "Shade", "Shapes", dsy = -0.98f, oy = 0f, fadeTo = 0.2f, damping = 0.55f, stiffness = 360f),
        FlairStyle("UNFOLD", "Unfold", "Shapes", dsx = -0.98f, ox = 0f, fadeTo = 0.2f, damping = 0.9f, stiffness = 300f),
        FlairStyle("SQUEEZE", "Squeeze", "Shapes", dsx = -0.40f, dsy = 0.05f, fadeTo = 0.5f, damping = 0.7f, stiffness = 380f),
        FlairStyle("CORNER", "Corner", "Shapes", dsx = -0.85f, dsy = -0.85f, ox = 0f, oy = 1f, fadeTo = 0.4f, damping = 0.75f, stiffness = 320f),
        FlairStyle("SPROUT", "Sprout", "Shapes", dsx = -0.70f, dsy = -0.90f, drz = -8f, ox = 1f, oy = 1f, fadeTo = 0.4f, damping = 0.5f, stiffness = 340f),
        // ---- Playful: low damping, so it overshoots and settles
        FlairStyle("JELLY", "Jelly", "Playful", dsx = 0.22f, dsy = -0.55f, oy = 1f, fadeTo = 0.25f, damping = 0.32f, stiffness = 380f),
        FlairStyle("BALLOON", "Balloon", "Playful", dsx = -0.80f, dsy = -0.80f, oy = 1f, fadeTo = 0.2f, damping = 0.38f, stiffness = 260f),
        FlairStyle("DROP", "Drop", "Playful", dty = -0.55f, dsx = -0.06f, dsy = 0.14f, oy = 1f, fadeTo = 0.2f, damping = 0.42f, stiffness = 420f),
        FlairStyle("WOBBLE", "Wobble", "Playful", dty = 0.08f, drz = 14f, oy = 1f, fadeTo = 0.4f, damping = 0.26f, stiffness = 300f),
        FlairStyle("PENDULUM", "Pendulum", "Playful", drz = -20f, oy = 0f, fadeTo = 0.4f, damping = 0.3f, stiffness = 240f),
        FlairStyle("SPIN_POP", "Spin pop", "Playful", dsx = -0.55f, dsy = -0.55f, drz = -200f, fadeTo = 0.3f, damping = 0.6f, stiffness = 300f),
        FlairStyle("ROCKET", "Rocket", "Playful", dty = 0.9f, dsy = 0.25f, oy = 1f, fadeTo = 0.1f, damping = 0.5f, stiffness = 520f),
        FlairStyle("SWOOP", "Swoop", "Playful", dtx = 0.40f, dty = 0.40f, drz = 10f, ox = 1f, oy = 1f, fadeTo = 0.4f, damping = 0.6f, stiffness = 300f),
        // ---- 3D: a turn in space, never past the edge-on view, so nothing shows mirrored
        FlairStyle("DOOR", "Door", "3D", dry = 75f, ox = 0f, fadeTo = 0.3f, damping = 0.7f, stiffness = 260f),
        FlairStyle("LID", "Lid", "3D", drx = 70f, oy = 1f, fadeTo = 0.35f, damping = 0.6f, stiffness = 300f),
        FlairStyle("FLAP", "Flap", "3D", drx = -70f, oy = 0f, fadeTo = 0.35f, damping = 0.6f, stiffness = 300f),
        FlairStyle("CAROUSEL", "Carousel", "3D", dtx = 0.25f, dry = -60f, fadeTo = 0.4f, damping = 0.75f, stiffness = 280f),
        FlairStyle("FLIP", "Flip", "3D", dry = 88f, fadeTo = 0.2f, damping = 0.7f, stiffness = 320f)
    )

    val IDS: Set<String> = ALL.map { it.id }.toSet()

    /** The most a picture may grow past its own size while a spring overshoots (4%). */
    const val MAX_GROW = 1.04f

    /** The fade-in runs this many times faster than the table says: the new picture covers what is under it sooner, so no ghost of both. */
    const val FADE_BOOST = 1.8f

    private val byId: Map<String, FlairStyle> = ALL.associateBy { it.id }

    fun get(id: String): FlairStyle? = byId[id]

    fun has(id: String): Boolean = byId.containsKey(id)

    /** 0 until [from], 1 from [to], a smooth S in between. */
    private fun ramp(p: Float, from: Float, to: Float): Float {
        val t = ((p - from) / (to - from)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** The picture at spring progress p (0 = start, 1 = at rest; a little past 1 is the overshoot). */
    fun pose(s: FlairStyle, p: Float): FlairPose {
        val u = 1f - p
        // A springy style pushes p past 1. A picture that grows from small would then swell past its own size and be cropped
        // by the panel (Sprout reached about 1.14), so growing stops a little above 1. A style that starts bigger keeps its start size.
        val capX = maxOf(MAX_GROW, 1f + s.dsx)
        val capY = maxOf(MAX_GROW, 1f + s.dsy)
        return FlairPose(
            alpha = ramp(p, s.fadeFrom, s.fadeTo),
            sx = (1f + s.dsx * u).coerceIn(0.001f, capX),
            sy = (1f + s.dsy * u).coerceIn(0.001f, capY),
            tx = s.dtx * u,
            ty = s.dty * u,
            rx = s.drx * u,
            ry = s.dry * u,
            rz = s.drz * u
        )
    }

    /** The ready-made values of a style: its own spring, and how long the old picture takes to leave. */
    fun preset(id: String): TransitionAnim {
        val s = byId[id] ?: return TransitionAnim("SCALE")
        return TransitionAnim(style = s.id, enterMs = 200, exitMs = s.exitMs, damping = s.damping, stiffness = s.stiffness)
    }
}
