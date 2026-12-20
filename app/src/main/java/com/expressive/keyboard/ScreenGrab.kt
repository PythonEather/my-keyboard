package com.expressive.keyboard

import java.util.Locale

/*
 * 12.2.0 beta 84, PocketLight MCP: screenshots of the running game for an AI.
 *
 * An AI cannot see the phone, and what a game does with Lua (a suspension, scrolling tracks, a recoil, a camera) cannot be checked with the mesh
 * tools. play_project can ask for screenshots at some seconds into the run (capture: [1, 3, 5]) and game_screenshot can take one now, also while
 * the user plays in the Studio. The GL thread does the grabbing (GlLayer.kt): just before it swaps buffers it asks [wantNow], and when a shot
 * is due it reads the pixels of the finished frame and hands them to [submit], which shrinks the picture (the longest side is at most
 * [MAX_SIDE] pixels, so an answer stays small) and keeps it. [sheet] puts the shots side by side in one picture for the tool answer.
 * Only the game's own GL surface is read, never the rest of the phone's screen.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object ScreenGrab {
    const val MAX_SHOTS = 12
    const val MAX_SIDE = 400
    const val MAX_WAIT_SECONDS = 30
    private const val EXTRA_LIFE_NS = 5_000_000_000L

    class Shot(val t: Float, val w: Int, val h: Int, val px: IntArray)

    /** What the last round holds: the shots (oldest first), a problem or null, and whether more shots are still due. */
    class Round(val shots: List<Shot>, val problem: String?, val waiting: Boolean)

    private class Small(val w: Int, val h: Int, val px: IntArray)

    private val lock = Any()
    @Volatile private var active = false
    private var project = ""
    private var startNs = 0L
    private var endNs = 0L
    private val due = ArrayList<Float>()
    private var nowAsked = false
    private val shots = ArrayList<Shot>()
    private var problem: String? = null

    /** Replaced in tests. */
    @Volatile var clock: () -> Long = { System.nanoTime() }

    fun f1(v: Float): String = String.format(Locale.US, "%.1f", v)

    /** Forgets everything. For tests. */
    fun reset() {
        synchronized(lock) {
            active = false
            project = ""
            startNs = 0L
            endNs = 0L
            due.clear()
            nowAsked = false
            shots.clear()
            problem = null
        }
    }

    /** A new round: one screenshot at each of [times] (seconds from now). Shots of the round before are dropped. */
    fun arm(project: String, times: List<Float>) {
        synchronized(lock) {
            shots.clear()
            problem = null
            nowAsked = false
            this.project = project
            startNs = clock()
            due.clear()
            due.addAll(times.sorted())
            endNs = startNs + ((due.lastOrNull() ?: 0f) * 1_000_000_000f).toLong() + EXTRA_LIFE_NS
            active = due.isNotEmpty()
        }
    }

    /** One screenshot as soon as the next frame is drawn. Inside a round that is going on it adds a shot; otherwise it starts a round of its own. */
    fun grabNow(project: String) {
        synchronized(lock) {
            if (!active) {
                shots.clear()
                problem = null
                due.clear()
                this.project = project
                startNs = clock()
            }
            nowAsked = true
            endNs = maxOf(endNs, clock() + EXTRA_LIFE_NS)
            active = true
        }
    }

    /** True while a shot is due or the round has not ended; the GL loop then draws a frame even when nothing moves. */
    fun pending(): Boolean = active

    /** Asked by the GL thread for every frame it draws, with the id of the plugin it draws. True when a shot is due from this frame. */
    fun wantNow(plugin: String): Boolean {
        if (!active) return false
        return synchronized(lock) {
            if (!active) {
                false
            } else if (clock() > endNs) {
                expire()
                false
            } else if (project.isNotEmpty() && plugin.isNotEmpty() && plugin != project) {
                false
            } else if (nowAsked) {
                true
            } else {
                due.isNotEmpty() && (clock() - startNs) / 1e9f >= due[0]
            }
        }
    }

    private fun expire() {
        if (shots.isEmpty() && problem == null) problem = "No frame was drawn in time: the game screen was not on show."
        due.clear()
        nowAsked = false
        active = false
    }

    /** The GL thread could not read the screen. */
    fun fail(message: String) {
        synchronized(lock) {
            problem = message
            due.clear()
            nowAsked = false
            active = false
        }
    }

    /** The GL thread hands over a finished frame: [rgba] holds w * h pixels as red, green, blue, alpha bytes, the bottom row first (glReadPixels). */
    fun submit(w: Int, h: Int, rgba: ByteArray) {
        if (w < 1 || h < 1 || rgba.size < w * h * 4) {
            fail("The screen read came back in the wrong size.")
            return
        }
        val small = shrink(w, h, rgba)
        synchronized(lock) {
            val t = (clock() - startNs) / 1e9f
            while (due.isNotEmpty() && due[0] <= t) due.removeAt(0)
            nowAsked = false
            shots.add(Shot(t, small.w, small.h, small.px))
            while (shots.size > MAX_SHOTS) shots.removeAt(0)
            if (due.isEmpty()) active = false
        }
    }

    /** The shots of the last round. */
    fun round(): Round = synchronized(lock) { Round(shots.toList(), problem, active) }

    /** The picture made smaller by a whole factor so that its longest side is at most [MAX_SIDE], turned right way up (the rows came bottom first). */
    private fun shrink(w: Int, h: Int, rgba: ByteArray): Small {
        val f = maxOf(1, (maxOf(w, h) + MAX_SIDE - 1) / MAX_SIDE)
        val ow = maxOf(1, w / f)
        val oh = maxOf(1, h / f)
        val out = IntArray(ow * oh)
        val n = f * f
        for (oy in 0 until oh) {
            for (ox in 0 until ow) {
                var r = 0
                var g = 0
                var b = 0
                for (dy in 0 until f) {
                    val sy = h - 1 - (oy * f + dy)
                    for (dx in 0 until f) {
                        val i = (sy * w + ox * f + dx) * 4
                        r += rgba[i].toInt() and 255
                        g += rgba[i + 1].toInt() and 255
                        b += rgba[i + 2].toInt() and 255
                    }
                }
                out[oy * ow + ox] = (255 shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
        return Small(ow, oh, out)
    }

    /** The shots side by side in one picture (3 to a row, 2 when they are wide), every cell as big as the biggest shot. Returns the pixels, the width and the height. */
    fun sheet(list: List<Shot>): Triple<IntArray, Int, Int> {
        val cw = list.maxOf { it.w }
        val ch = list.maxOf { it.h }
        val cols = minOf(list.size, if (cw > ch) 2 else 3)
        val rows = (list.size + cols - 1) / cols
        val width = cols * cw
        val height = rows * ch
        val out = IntArray(width * height) { MeshRead.BACKGROUND }
        for ((i, s) in list.withIndex()) {
            val ox = (i % cols) * cw
            val oy = (i / cols) * ch
            for (y in 0 until s.h) System.arraycopy(s.px, y * s.w, out, (oy + y) * width + ox, s.w)
        }
        return Triple(out, width, height)
    }
}
