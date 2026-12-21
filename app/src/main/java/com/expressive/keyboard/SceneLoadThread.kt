package com.expressive.keyboard

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** 12.2.0 beta 94: one background thread that reads and decodes the models and pictures of 3D scenes. No GL calls may run on it. */
internal object SceneLoadThread {
    /** The GL thread stops starting new uploads in a frame once they have taken this long (one upload always goes through). */
    const val UPLOAD_BUDGET_NS = 6_000_000L

    private val pool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "kb-scene-load").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }

    fun <T> submit(job: () -> T): Future<T> = pool.submit(Callable { job() })
}
