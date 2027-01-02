package com.expressive.keyboard

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.view.Choreographer
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * The display's vsync as a clock for the GL threads. A GL thread waits here for the Choreographer tick, draws, and the frame is ready for
 * the next screen refresh. The Choreographer callback is posted only while a GL thread is waiting, so a paused or idle layer costs nothing.
 *
 * There are two clocks. The main one gets its tick on the main thread (a TextureView shows a frame when the main thread draws, so it stays
 * with that). The own one (12.3.0 beta 57) gets it on a small thread of its own: a SurfaceView does not need the main thread to show a
 * frame, so a busy main thread (a script tick, a garbage collection it waits on) cannot delay the signal through its message queue.
 */
internal class VsyncClock(handlerOf: () -> Handler) {
    private val handler by lazy(handlerOf)
    private val lock = ReentrantLock()
    private val ticked = lock.newCondition()
    private var tick = 0L
    private var lastNs = 0L
    private var armed = false
    private val callback = Choreographer.FrameCallback { ts -> onFrame(ts) }

    /** The length of one display frame in ns, learned from the ticks (16.7 ms until the first ones arrive). */
    @Volatile
    var periodNs = 16_666_667L
        private set

    /**
     * Waits for the next vsync and returns its time on the System.nanoTime clock. Returns 0 when no vsync came within [timeoutMs]
     * (the thread of the clock is stuck or the display is off) or the thread was interrupted: the caller then falls back to a timed wait.
     */
    fun await(timeoutMs: Long): Long {
        lock.lock()
        try {
            val start = tick
            if (!armed) {
                armed = true
                handler.post {
                    // the Choreographer of the thread this runs on
                    val c = Choreographer.getInstance()
                    c.removeFrameCallback(callback)
                    c.postFrameCallback(callback)
                }
            }
            var left = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
            while (tick == start) {
                if (left <= 0L) {
                    armed = false
                    return 0L
                }
                left = ticked.awaitNanos(left)
            }
            return lastNs
        } catch (e: InterruptedException) {
            return 0L
        } finally {
            lock.unlock()
        }
    }

    private fun onFrame(ts: Long) {
        lock.withLock {
            val d = ts - lastNs
            // only gaps of about one display frame teach the period: a long gap is a frame the GL thread skipped, or a pause
            if (lastNs != 0L && d in 4_000_000L..60_000_000L && d < periodNs * 3 / 2) periodNs += (d - periodNs) / 8
            lastNs = ts
            tick++
            armed = false
            ticked.signalAll()
        }
    }
}

internal object GlVsync {
    private val main = VsyncClock { Handler(Looper.getMainLooper()) }
    private val own = VsyncClock {
        val t = HandlerThread("gl-vsync", Process.THREAD_PRIORITY_DISPLAY)
        t.start()
        Handler(t.looper)
    }

    fun clock(ownThread: Boolean): VsyncClock = if (ownThread) own else main
}
