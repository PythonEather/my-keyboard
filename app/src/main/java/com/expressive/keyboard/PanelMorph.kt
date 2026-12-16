package com.expressive.keyboard

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot

/**
 * beta 46: a panel that opens out of the button you tapped and closes back into it (the iOS 26 and HyperOS 3 way).
 *
 * Six of the 30 Flair styles grow from a small shape, so they can grow from a button: [IDS]. The other 24 keep their own
 * movement. This object only remembers where the button was when it was tapped (a plain rectangle, so it still works after
 * the keys under it were rebuilt) and holds the small numbers the drawing needs; the drawing is in FlairUi.kt (MorphPanel).
 */
internal object PanelMorph {
    /** The styles that grow from a button. */
    val IDS: Set<String> = setOf("BLOOM", "IRIS", "CORNER", "SPROUT", "BALLOON", "SPIN_POP")

    /** The most the shape may grow past the panel while a spring overshoots (2%, so a bounce never spills far over the toolbar). */
    const val MAX_GROW = 1.02f

    /** Closing takes at least this long, so the panel is seen going back into the button. */
    const val MIN_CLOSE_MS = 220

    /** Where the button was and how round it is (radius in pixels). */
    class Origin(val rect: Rect, val radius: Float)

    private val origins = HashMap<ActivePanel, Origin>()

    fun wants(style: FlairStyle?): Boolean = style != null && style.id in IDS

    /**
     * Remembers the button that opens [panel]. [insetX] and [insetY] shrink the rectangle on each side (a key's gap).
     * [radiusShare] is the corner radius as a share of the shorter side: 0.5 is a pill, a key is rounder than square.
     * Nothing is remembered when the button is not on screen; the panel then keeps its own animation.
     */
    fun note(panel: ActivePanel, c: LayoutCoordinates?, insetX: Float = 0f, insetY: Float = 0f, radiusShare: Float = 0.5f) {
        if (c == null || !c.isAttached) return
        val r = c.boundsInRoot()
        val rect = Rect(r.left + insetX, r.top + insetY, r.right - insetX, r.bottom - insetY)
        if (rect.width < 1f || rect.height < 1f) return
        origins[panel] = Origin(rect, minOf(rect.width, rect.height) * radiusShare)
    }

    fun get(panel: ActivePanel): Origin? = origins[panel]

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /** 0 until [from], 1 from [to], a smooth S in between. */
    fun ramp(p: Float, from: Float, to: Float): Float {
        val t = ((p - from) / (to - from)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** How much of the panel's own picture shows at progress p: the button shape grows first, then the panel appears inside it. */
    fun contentAlpha(p: Float): Float = ramp(p, 0.3f, 0.7f)
}
