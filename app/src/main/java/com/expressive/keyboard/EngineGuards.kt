package com.expressive.keyboard

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong

/** 12.3.0 beta 65: what the engine did with tasks, dug terrain, rigs and buffers, for the report. Pure Kotlin. */
internal object EngineCounters {
    val tasksQueued = AtomicLong()
    val tasksDone = AtomicLong()
    val tasksFailed = AtomicLong()
    val tasksDropped = AtomicLong()
    private val maxWaitNs = Array(3) { AtomicLong() }
    private val maxRunNs = AtomicLong()
    val digs = AtomicLong()
    val digsHeld = AtomicLong()
    val chunkBuilds = AtomicLong()
    val rigged = AtomicLong()
    val childrenPlaced = AtomicLong()
    val parentsSolved = AtomicLong()
    val scratchReused = AtomicLong()
    val scratchMade = AtomicLong()
    val memoryTight = AtomicLong()

    private fun max(a: AtomicLong, v: Long) {
        while (true) {
            val old = a.get()
            if (v <= old || a.compareAndSet(old, v)) return
        }
    }

    fun waited(lane: Int, ns: Long) = max(maxWaitNs[lane], ns)
    fun ran(ns: Long) = max(maxRunNs, ns)

    fun line(): String? {
        val out = ArrayList<String>()
        if (tasksQueued.get() > 0) out.add(
            "Tasks: ${tasksQueued.get()} queued, ${tasksDone.get()} done, ${tasksFailed.get()} failed, ${tasksDropped.get()} dropped as stale or cancelled; " +
                "longest wait high ${maxWaitNs[0].get() / 1_000_000} ms, normal ${maxWaitNs[1].get() / 1_000_000} ms, low ${maxWaitNs[2].get() / 1_000_000} ms; longest run ${maxRunNs.get() / 1_000_000} ms"
        )
        if (digs.get() > 0) out.add("Dug terrain: ${digs.get()} digs, ${digsHeld.get()} held and merged for physics, ${chunkBuilds.get()} chunk bodies built")
        if (childrenPlaced.get() > 0 || rigged.get() > 0) out.add(
            "Rigs: ${rigged.get()} parts attached by kb.sceneRig, ${childrenPlaced.get()} part places worked out from ${parentsSolved.get()} parent places"
        )
        if (scratchMade.get() + scratchReused.get() > 0 || memoryTight.get() > 0) out.add(
            "Memory guard: tight ${memoryTight.get()} time(s); scratch buffer reused ${scratchReused.get()}, made ${scratchMade.get()}; RSS now ${MemGuard.rssMb()} MB"
        )
        return if (out.isEmpty()) null else out.joinToString("\n")
    }
}

/**
 * 12.3.0 beta 65: says when memory is short: little left on the phone, or this process has grown large. The engine then runs one task
 * at a time and keeps no spare task states or buffers.
 */
internal object MemGuard {
    const val MIN_FREE_MB = 450L
    const val MAX_RSS_MB = 750L
    private const val PAGE = 4096L
    @Volatile private var at = 0L
    @Volatile private var was = false

    private fun read(path: String): String? = runCatching { File(path).readText() }.getOrNull()

    /** MemAvailable of /proc/meminfo, or null. */
    fun freeMb(meminfo: String?): Long? = meminfo?.lineSequence()?.firstOrNull { it.startsWith("MemAvailable:") }
        ?.filter { it.isDigit() }?.toLongOrNull()?.let { it / 1024 }

    /** The second number of /proc/self/statm is the resident size in pages. */
    fun rssMb(statm: String?): Long? = statm?.trim()?.split(' ')?.getOrNull(1)?.toLongOrNull()?.let { it * PAGE / (1024 * 1024) }

    fun rssMb(): Long = rssMb(read("/proc/self/statm")) ?: 0L

    fun isTight(freeMb: Long?, rssMb: Long?): Boolean = (freeMb != null && freeMb < MIN_FREE_MB) || (rssMb != null && rssMb > MAX_RSS_MB)

    /** Read from the phone twice a second at most. */
    fun tight(): Boolean {
        val now = System.nanoTime()
        if (at != 0L && now - at < 500_000_000L) return was
        at = now
        val t = isTight(freeMb(read("/proc/meminfo")), rssMb(read("/proc/self/statm")))
        if (t && !was) EngineCounters.memoryTight.incrementAndGet()
        was = t
        return t
    }
}

/** 12.3.0 beta 65: one direct buffer per thread for uploads that are thrown away at once. Never larger than [MAX_BYTES]. */
internal object ScratchPool {
    const val MAX_BYTES = 2 * 1024 * 1024
    private val local = ThreadLocal<ByteBuffer>()

    /** [size] bytes, good until the next call on the same thread. */
    fun direct(size: Int): ByteBuffer {
        if (size > MAX_BYTES || MemGuard.tight()) {
            local.remove()
            EngineCounters.scratchMade.incrementAndGet()
            return ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        }
        var b = local.get()
        if (b == null || b.capacity() < size) {
            b = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
            local.set(b)
            EngineCounters.scratchMade.incrementAndGet()
        } else {
            EngineCounters.scratchReused.incrementAndGet()
        }
        b.clear()
        b.limit(size)
        return b
    }
}
