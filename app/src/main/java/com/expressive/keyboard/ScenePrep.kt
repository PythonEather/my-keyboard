package com.expressive.keyboard

import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * 12.3.0 beta 61: runs one job over a list in parts, one part on the calling thread and the others on spare cores, and returns
 * when all are done. The parts must not touch anything they share. Idle threads end by themselves. Pure Kotlin.
 */
internal class ScenePrep(val workers: Int = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(0, 3)) {
    private val pool: ThreadPoolExecutor? = if (workers <= 0) null else ThreadPoolExecutor(
        workers, workers, 2L, TimeUnit.SECONDS, LinkedBlockingQueue<Runnable>()
    ) { r -> Thread(r, "kb-scene-prep").apply { isDaemon = true } }.apply { allowCoreThreadTimeOut(true) }

    /** [job] gets the range from (included) to (excluded). Returns the sum of what the parts returned. */
    fun run(count: Int, job: (from: Int, to: Int) -> Int): Int {
        val p = pool ?: return job(0, count)
        val parts = workers + 1
        val size = (count + parts - 1) / parts
        val waiting = ArrayList<Future<Int>>(workers)
        var sum = 0
        var failed: Throwable? = null
        try {
            for (i in 1 until parts) {
                val from = minOf(count, i * size)
                val to = minOf(count, from + size)
                if (from < to) waiting.add(p.submit<Int> { job(from, to) })
            }
            sum = job(0, minOf(count, size))
        } finally {
            // never return while a part is still writing
            for (w in waiting) {
                try { sum += w.get() } catch (e: ExecutionException) { failed = e.cause ?: e }
            }
        }
        failed?.let { throw RuntimeException(it) }
        return sum
    }
}
