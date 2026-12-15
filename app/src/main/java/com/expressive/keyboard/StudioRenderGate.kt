package com.expressive.keyboard

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 12.2.0 beta 36: one software render at a time for the Studio's quick-look views (the Scene tab and the map tabs).
 *
 * Before, every camera turn or 300 ms refresh started a new render in the thread pool. A render cannot be stopped half way, so a drag
 * on a map with thousands of objects piled up several renders that all ran at once and fought for the CPU: the view lagged long after
 * the finger stopped. Now the renders wait in a line: a render that is still waiting when a newer one is asked for is cancelled and
 * never starts, so at most one runs and the one that follows it is always the newest picture.
 */
internal object StudioRenderGate {
    private val lock = Mutex()

    suspend fun <T> run(block: () -> T): T = lock.withLock { withContext(Dispatchers.Default) { block() } }
}
