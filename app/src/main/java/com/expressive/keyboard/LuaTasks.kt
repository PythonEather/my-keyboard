package com.expressive.keyboard

import android.content.res.AssetManager
import android.os.Process
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 12.3.0 beta 64: the threads that run `kb.task`, shared by all plugins: one less than the phone has cores, three at most.
 * Jobs wait in one queue. A thread with no work ends after a few seconds.
 */
internal object TaskPool {
    val threads = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 3)
    private val number = AtomicInteger()
    private val pool = ThreadPoolExecutor(
        threads, threads, 5L, TimeUnit.SECONDS, LinkedBlockingQueue<Runnable>()
    ) { r ->
        // a larger stack than the default, for scripts that recurse
        Thread(null, {
            // a little below the drawing threads; not the background group, which is kept on a small share of the slow cores
            Process.setThreadPriority(2)
            r.run()
        }, "kb-task-" + number.incrementAndGet(), 2L * 1024 * 1024).apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }

    fun post(job: () -> Unit) = pool.execute { job() }
}

/**
 * The tasks of one plugin. A task runs in a Lua state of its own, never in the plugin's: only plain data (numbers, text, booleans
 * and tables of them) goes in and comes out. A state is used by one thread at a time and is kept for the next task of the same file.
 * [start], [cancel], [pending], [finish] and [close] are called on the keyboard thread.
 */
internal class PluginTasks(private val assets: AssetManager) {
    private class Worker(val file: String, val runtime: LuaPluginRuntime, val fn: PluginScriptFunction)

    private val open = ConcurrentHashMap<Int, Boolean>()
    private val lock = Any()
    private val idle = ArrayList<Worker>()
    private var closed = false
    private var next = 1

    val full: Boolean get() = open.size >= MAX_PENDING

    fun pending(id: Int): Boolean = open.containsKey(id)

    /** True once for a task that was not cancelled: its result may be handed to the plugin. */
    fun finish(id: Int): Boolean = open.remove(id) != null

    fun cancel(id: Int): Boolean = open.remove(id) != null

    /** Queues one run of [source]. [done] is called on a task thread. Returns the id of the task. */
    fun start(file: String, source: String, input: Any?, budgetMs: Long, done: (Int, Any?, String?) -> Unit): Int {
        val id = next++
        open[id] = true
        TaskPool.post {
            // cancelled, or the plugin was stopped, while it waited
            if (!open.containsKey(id)) return@post
            var result: Any? = null
            var error: String? = null
            var used: Worker? = null
            try {
                val w = take(file) ?: make(file, source, budgetMs)
                used = w
                result = w.runtime.execute(budgetMs) { w.runtime.call(w.fn, arrayOf(input), readResult = true) }
                give(w)
            } catch (t: Throwable) {
                error = t.message ?: t.javaClass.simpleName
                // a state that failed or ran out of time is not used again
                used?.let { w -> runCatching { w.runtime.close() } }
            }
            done(id, result, error)
        }
        return id
    }

    private fun make(file: String, source: String, budgetMs: Long): Worker {
        val runtime = LuaPluginRuntime(assets, MEMORY_MB)
        try {
            var registered: PluginScriptFunction? = null
            val onTask = ScriptBinding("onTask") { a ->
                registered = a.getOrNull(0).scriptFunction() ?: throw IllegalArgumentException("kb.onTask(function)")
                null
            }
            val kb = linkedMapOf<String, Any?>("onTask" to onTask)
            val chunk = if (file == source) "task.lua" else file
            runtime.execute(budgetMs) { runtime.loadBare(mapOf("kb" to kb), source, chunk) }
            val fn = registered ?: throw IllegalStateException("the task script did not call kb.onTask(function)")
            return Worker(file, runtime, fn)
        } catch (t: Throwable) {
            runCatching { runtime.close() }
            throw t
        }
    }

    private fun take(file: String): Worker? = synchronized(lock) {
        val i = idle.indexOfLast { it.file == file }
        if (i < 0) null else idle.removeAt(i)
    }

    private fun give(w: Worker) {
        val drop: Worker? = synchronized(lock) {
            if (closed) {
                w
            } else {
                idle.add(w)
                if (idle.size > TaskPool.threads) idle.removeAt(0) else null
            }
        }
        drop?.runtime?.close()
    }

    /** The plugin stops: nothing waiting starts, nothing running reports back, and a running state is closed when it ends. */
    fun close() {
        open.clear()
        val all = synchronized(lock) {
            closed = true
            val copy = ArrayList(idle)
            idle.clear()
            copy
        }
        all.forEach { it.runtime.close() }
    }

    companion object {
        const val MAX_PENDING = 32
        const val DEFAULT_MS = 10_000L
        const val MAX_MS = 60_000L
        /** The memory limit of one task state. */
        const val MEMORY_MB = 48
    }
}
