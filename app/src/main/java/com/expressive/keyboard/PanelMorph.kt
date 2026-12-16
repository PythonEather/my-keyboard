package com.expressive.keyboard

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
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

    /** The most the shape may grow past the panel while a spring overshoots (3%, so a bounce never spills far over the toolbar). */
    const val MAX_GROW = 1.03f

    /** The springs of these styles are kept at least this smooth: a container that bounces in and out of its size looks like a jitter, not a morph. */
    const val MIN_DAMPING = 0.7f

    /** Closing, and the keys fading under the panel, take at least this long, so the panel is seen going back into the button. */
    const val MIN_CLOSE_MS = 240

    /** Where the button is now, how round it is (radius in pixels) and what colour it is; the growing shape starts in that colour. */
    class Origin(val rect: Rect, val radius: Float, val color: Color = Color.Unspecified)

    /**
     * beta 50: a button that opens a panel, kept as the live layout (not as a rectangle noted once), so the panel goes to where the
     * button is at this moment: after the toolbar was scrolled or the buttons were moved, and not to a place the button has left.
     */
    private class Source(
        val coords: LayoutCoordinates, val insetX: Float, val insetY: Float, val radiusShare: Float, val color: Color
    ) {
        fun origin(): Origin? {
            if (!coords.isAttached) return null
            val w = coords.size.width.toFloat()
            val h = coords.size.height.toFloat()
            if (w < 1f || h < 1f) return null
            val r = coords.boundsInRoot()
            // the visible part is what boundsInRoot returns: a button that is mostly scrolled out of the toolbar is not a place to go to
            if (r.width < w * VISIBLE_SHARE || r.height < h * VISIBLE_SHARE) return null
            val rect = Rect(r.left + insetX, r.top + insetY, r.right - insetX, r.bottom - insetY)
            if (rect.width < 1f || rect.height < 1f) return null
            return Origin(rect, minOf(rect.width, rect.height) * radiusShare, color)
        }
    }

    /** At least this share of a button must be on screen for a panel to grow out of it; otherwise the panel fades. */
    private const val VISIBLE_SHARE = 0.6f

    /** The button that was tapped to open a panel (the emoji key, or a toolbar button). */
    private val tapped = HashMap<ActivePanel, Source>()

    /** The toolbar's own button for a panel, kept up to date by the toolbar. */
    private val toolbar = HashMap<ActivePanel, Source>()

    fun wants(style: FlairStyle?): Boolean = style != null && style.id in IDS

    /**
     * Remembers the button that was tapped to open [panel]. [insetX] and [insetY] shrink the rectangle on each side (a key's gap).
     * [radiusShare] is the corner radius as a share of the shorter side: 0.5 is a pill, a key is rounder than square.
     * [color] is the colour the button has at rest; without it the shape starts in the accent colour.
     * When the button is not there, the tapped button is forgotten, and the toolbar's own button for the panel is used instead.
     */
    fun note(panel: ActivePanel, c: LayoutCoordinates?, insetX: Float = 0f, insetY: Float = 0f, radiusShare: Float = 0.5f, color: Color = Color.Unspecified) {
        if (c == null || !c.isAttached) tapped.remove(panel)
        else tapped[panel] = Source(c, insetX, insetY, radiusShare, color)
    }

    /** The toolbar tells where its button for [panel] is; it keeps the newest layout of that button. */
    fun track(panel: ActivePanel, c: LayoutCoordinates, color: Color) {
        toolbar[panel] = Source(c, 0f, 0f, 0.5f, color)
    }

    /**
     * Where the button for [panel] is right now: the tapped one, else the toolbar's. Null when there is no such button on screen
     * (scrolled away, hidden, or never on the toolbar): the panel then fades instead of growing out of a place that is empty.
     */
    fun get(panel: ActivePanel): Origin? = tapped[panel]?.origin() ?: toolbar[panel]?.origin()

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /** 0 until [from], 1 from [to], a smooth S in between. */
    fun ramp(p: Float, from: Float, to: Float): Float {
        val t = ((p - from) / (to - from)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** The progress of the shape: the spring's overshoot is cut to a fifth, so the edge never stalls at a hard limit. */
    fun soft(p: Float): Float = if (p <= 1f) maxOf(p, 0f) else minOf(1f + (p - 1f) * 0.2f, MAX_GROW)

    /** How much of the panel shows at progress p when there is no button to grow out of: a plain, slower fade in and out. */
    fun fadeAlpha(p: Float): Float = ramp(p, 0f, 1f)

    /** How much of the panel's own picture shows at progress p. It starts almost at once, so the shape and the picture move together. */
    fun contentAlpha(p: Float): Float = ramp(p, 0.05f, 0.5f)

    /** The button's colour inside the shape: it fades as the picture fades in (a cross-fade), and at both ends it fades into the button itself. */
    fun fillAlpha(p: Float): Float = (1f - ramp(p, 0f, 0.45f)) * ramp(p, 0f, 0.12f) * 0.9f

    /** The key grid under the panel: it fades out as the panel opens and in as it closes, at the same time as the shape moves. */
    fun keysAlpha(enter: Float, leave: Float): Float = minOf(ramp(enter, 0f, 0.7f), 1f - ramp(leave, 0f, 0.8f))
}
