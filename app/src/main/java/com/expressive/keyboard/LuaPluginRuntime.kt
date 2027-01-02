package com.expressive.keyboard

import android.content.res.AssetManager
import android.os.SystemClock
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference

// Values cross the Lua boundary as plain Java objects (plugin_lua.c converts them with JNI, no JSON text):
//   null, String, Boolean, Double      as they are
//   Array<Any?>                        a list
//   LuaMap                             a table: key0, value0, key1, value1, ...
//   LuaHostRef                         a keyboard function the script can call
//   LuaFnRef                           a Lua function, called back by id
//   LuaJsonText                        JSON text that Lua parses into plain tables
//   LuaHostError                       a keyboard function that threw (returned to Lua, which raises the error)
// The native code looks these classes and their fields up by name: keep them in proguard-rules.pro.
internal class LuaMap(@JvmField val flat: Array<Any?>)
internal class LuaHostRef(@JvmField val id: Int, @JvmField val name: String)
internal class LuaFnRef(@JvmField val id: Int)
internal class LuaJsonText(@JvmField val text: String)
internal class LuaHostError(@JvmField val message: String)

/** 12.1.0 beta 39: what the collectors of Lua runtimes that are already closed used, so the report's total does not lose a plugin that was unloaded. */
internal object LuaGcClosed {
    private val lock = Any()
    private var nanos = 0L
    private var steps = 0L
    private var longest = 0L

    fun add(s: LongArray) {
        synchronized(lock) {
            nanos += s[0]
            steps += s[1]
            if (s[2] > longest) longest = s[2]
        }
    }

    fun get(): LongArray = synchronized(lock) { longArrayOf(nanos, steps, longest) }

    fun reset() {
        synchronized(lock) {
            nanos = 0L
            steps = 0L
            longest = 0L
        }
    }
}

internal class LuaPluginRuntime(private val assets: AssetManager, private val limitMb: Int = 0) : PluginScriptRuntime {
    // 12.1.0 alpha 29: what the native runtime is made with is read once, here (Diagnostics -> Performance): bit 1 = the VM checks the time limit itself, bit 2 = pooled small blocks
    private var handle = nativeCreate(
        (if (BetaPrefs.luaFastDeadline) 1 else 0) or (if (BetaPrefs.luaPool) 2 else 0),
        if (limitMb > 0) limitMb else if (BetaPrefs.luaMemScale) memoryLimitMb() else 0
    ).also { check(it != 0L) { "Could not create Lua runtime" } }
    private var deadline = Long.MAX_VALUE
    private var closePending = false
    private val bindings = ArrayList<ScriptBinding>()
    private val collectedFunctions = ReferenceQueue<Callback>()
    private val callbacks = HashMap<Int, CallbackRef>()
    // 12.1.0 alpha 4: numbers cross as one double[] per list (Diagnostics -> Performance). Off = one boxed Double per number, as before.
    private val packed = BetaPrefs.luaPacked
    // 12.1.0 beta 79: the generational collector test is gone; every Lua runtime uses the incremental collector. The report still asks.
    @Volatile var generational = false
        private set
    // 12.1.0 beta 39: what the collector used before the last read that reset the counters, so the report can show a total
    private val gcLock = Any()
    private var gcAccNanos = 0L
    private var gcAccSteps = 0L
    private var gcAccLongest = 0L

    init {
        nativeSetPacked(handle, packed)
        nativeSetFlat(handle, BetaPrefs.luaFlat)
        nativeSetNativeJson(handle, BetaPrefs.luaNativeJson)
        nativeSetNativeNoise(handle, BetaPrefs.nativeNoise)
        // 12.1.0 alpha 6: Lua 5.5 lets the heap grow to 2.5 times its live size before it collects. A 145 MB world then reaches the 256 MB limit, and Lua runs a full stop-the-world collection (172 ms on a PC). 130 keeps the peak near 1.45 times
        nativeSetGcPause(handle, if (BetaPrefs.luaGcTight) GC_PAUSE_TIGHT else GC_PAUSE_LUA55)
        // 12.1.0 beta 39: the collector is timed from the start (two clock reads per step), so the report has a total for the whole run
        nativeGcStats(handle, true, true)
        // 12.1.0 beta 18: the profiler (Diagnostics -> Performance). It does nothing unless the VM checks the deadline itself.
        if (BetaPrefs.luaProfiler) nativeProfile(handle, 1, 0)
    }

    private inner class Callback(val id: Int) : PluginScriptFunction {
        fun belongsTo(runtime: LuaPluginRuntime) = this@LuaPluginRuntime === runtime
    }

    private class CallbackRef(val id: Int, callback: Callback, queue: ReferenceQueue<Callback>) :
        WeakReference<Callback>(callback, queue)

    override fun load(bindings: Map<String, Any?>, prelude: String, source: String, filename: String) {
        val bootstrap = assets.open("lua/plugin-bridge.lua").bufferedReader().use { it.readText() }
        run(BOOTSTRAP, bootstrap, "lua-bridge.lua")
        install(encode(bindings))
        // the JavaScript prelude passed in is for JS engines: a Lua plugin gets its own helpers
        val luaPrelude = assets.open("lua/prelude.lua").bufferedReader().use { it.readText() }
        run(EVAL, luaPrelude, "kb-prelude.lua")
        run(EVAL, source, filename)
    }

    /** 12.3.0 beta 64: a state for a task thread: the bridge and the script only, without the prelude and the keyboard's functions. */
    fun loadBare(bindings: Map<String, Any?>, source: String, filename: String) {
        val bootstrap = assets.open("lua/plugin-bridge.lua").bufferedReader().use { it.readText() }
        run(BOOTSTRAP, bootstrap, "lua-bridge.lua")
        install(encode(bindings))
        run(EVAL, BARE_HARDENING, "kb-task-prelude.lua")
        run(EVAL, source, filename)
    }

    override fun call(function: PluginScriptFunction, args: Array<out Any?>, readResult: Boolean): Any? {
        val callback = function as Callback
        check(callback.belongsTo(this))
        val expired = ArrayList<Int>()
        while (true) {
            val ref = collectedFunctions.poll() as? CallbackRef ?: break
            if (callbacks[ref.id] === ref) {
                callbacks.remove(ref.id)
                expired.add(ref.id)
            }
        }
        val encoded = Array(args.size) { encode(args[it]) }
        val remaining = remainingBudget()
        val response = nativeCall(
            handle, callback.id, encoded, if (expired.isEmpty()) null else expired.toIntArray(), readResult, remaining,
        ) ?: throw ScriptTimeout()
        return decode(response[0])
    }

    /** The size of this runtime's Lua heap in KB; 0 once closed. */
    fun memoryKb(): Int = if (handle != 0L && !closePending) nativeMemoryKb(handle) else 0

    /**
     * 12.1.0 alpha 28: the time the Lua collector of this runtime used since the last call, as [nanoseconds, steps, longest step in
     * nanoseconds]; null once closed. The first call turns the timing on (two clock reads per collector step), so it is only called
     * while "Collect timings" is on. For the slow-frame log.
     */
    fun gcStats(): LongArray? {
        if (handle == 0L || closePending) return null
        val s = nativeGcStats(handle, true, true) ?: return null
        if (s.size >= 3) synchronized(gcLock) {
            gcAccNanos += s[0]
            gcAccSteps += s[1]
            if (s[2] > gcAccLongest) gcAccLongest = s[2]
        }
        return s
    }

    /** 12.1.0 beta 39: everything the collector of this runtime used since the last [gcReset], as [nanoseconds, steps, longest step in nanoseconds]; reads without resetting. */
    private fun gcNow(): LongArray? {
        if (handle == 0L) return null
        val s = nativeGcStats(handle, true, false) ?: return null
        if (s.size < 3) return null
        synchronized(gcLock) { return longArrayOf(gcAccNanos + s[0], gcAccSteps + s[1], maxOf(gcAccLongest, s[2])) }
    }

    fun gcTotals(): LongArray? = if (closePending) null else gcNow()

    /** The report was reset: the totals start again from zero. */
    fun gcReset() {
        if (handle == 0L || closePending) return
        nativeGcStats(handle, true, true)
        synchronized(gcLock) { gcAccNanos = 0L; gcAccSteps = 0L; gcAccLongest = 0L }
    }

    /**
     * 12.1.0 beta 18: the slowest Lua functions of this runtime while the profiler is on: the first item is "total ns, other ns, functions",
     * each other item is "ns, samples, name, file:line" (tab separated), slowest first. Null when the profiler is off or the runtime is closed.
     */
    fun profile(top: Int): Array<String>? = if (handle != 0L && !closePending) nativeProfile(handle, 2, top) else null

    /** Starts counting again from zero (the report was reset). Does nothing while the profiler is off. */
    fun profileReset() {
        if (handle != 0L && !closePending && BetaPrefs.luaProfiler) nativeProfile(handle, 1, 0)
    }

    override fun <T> execute(budgetMs: Long, block: () -> T): T {
        check(handle != 0L && !closePending) { "Lua runtime is closed" }
        val previous = deadline
        deadline = minOf(previous, SystemClock.uptimeMillis() + budgetMs)
        return try {
            block()
        } finally {
            deadline = previous
            if (previous == Long.MAX_VALUE && closePending) close()
        }
    }

    override fun close() {
        if (deadline != Long.MAX_VALUE) {
            closePending = true
            return
        }
        if (handle != 0L) {
            gcNow()?.let { LuaGcClosed.add(it) }
            nativeClose(handle)
        }
        handle = 0
        bindings.clear()
        callbacks.clear()
    }

    private fun remainingBudget(): Long {
        val remaining = deadline - SystemClock.uptimeMillis()
        if (remaining <= 0) throw ScriptTimeout()
        return remaining
    }

    private fun install(encodedBindings: Any?) {
        if (!nativeInstall(handle, encodedBindings, remainingBudget())) throw ScriptTimeout()
    }

    private fun run(mode: Int, source: String, filename: String): String {
        val response = nativeRun(handle, mode, source.toByteArray(), filename, remainingBudget()) ?: throw ScriptTimeout()
        val result = response.decodeToString(startIndex = 1)
        if (response[0].toInt() != 0) throw IllegalStateException(result)
        return result
    }

    @Suppress("unused") // Called synchronously by the native runtime on the keyboard thread.
    private fun dispatchHost(id: Int, args: Array<Any?>): Any? {
        return try {
            val values = Array(args.size) { decode(args[it]) }
            encode(bindings[id].invoke(values))
        } catch (timeout: ScriptTimeout) {
            throw timeout
        } catch (error: Exception) {
            LuaHostError(error.message ?: error.javaClass.simpleName)
        }
    }

    // 12.1.0 alpha 7: a host call arrives as three flat arrays and one count of arguments (see "Lua -> Java, flat" in plugin_lua.c).
    // 12.1.0 beta 15: the reading is in FlatReader (no Android class, tested on a plain JVM). The arrays belong to the native side and are
    // reused by the next call, so nothing here may keep them. A call is read in one of two ways:
    //  - a keyboard function that can read its arguments straight into place (ScriptBinding.flat, now kb.scene) does so, with the switch on;
    //  - every other call, and a call that function does not know the shape of, has all its arguments read into the same objects decode()
    //    gives for the old path, and the arrays are let go before the keyboard function runs.
    private val reader = FlatReader { functionOf(it) }

    @Suppress("unused") // Called synchronously by the native runtime on the keyboard thread.
    private fun dispatchHostFlat(id: Int, bytes: ByteArray, nums: DoubleArray, chars: CharArray, argc: Int): Any? {
        return try {
            val timed = FrameCost.on
            val t0 = if (timed) System.nanoTime() else 0L
            val binding = bindings[id]
            var values: Array<Any?>? = null
            var direct: Any? = ScriptBinding.NOT_HANDLED
            reader.start(bytes, nums, chars)
            try {
                val fast = binding.flat
                if (fast != null && BetaPrefs.sceneFlat) {
                    reader.mark()
                    direct = fast(reader, argc)
                    if (direct === ScriptBinding.NOT_HANDLED) reader.rewind()
                }
                if (direct === ScriptBinding.NOT_HANDLED) {
                    val read = arrayOfNulls<Any>(argc)
                    for (i in 0 until argc) read[i] = reader.readValue()
                    values = read
                }
            } finally {
                reader.clear()
            }
            if (values == null) {
                if (timed) LuaHostStats.add(binding.name, 0L, System.nanoTime() - t0)
                return encode(direct)
            }
            val t1 = if (timed) System.nanoTime() else 0L
            val result = binding.invoke(values)
            if (timed) LuaHostStats.add(binding.name, t1 - t0, System.nanoTime() - t1)
            encode(result)
        } catch (timeout: ScriptTimeout) {
            throw timeout
        } catch (error: Exception) {
            LuaHostError(error.message ?: error.javaClass.simpleName)
        }
    }

    private fun functionOf(id: Int): Callback =
        callbacks[id]?.get() ?: Callback(id).also { callbacks[id] = CallbackRef(id, it, collectedFunctions) }

    private fun encode(value: Any?, depth: Int = 0): Any? = when {
        value == null || depth > 32 -> null
        value is Unit || value === ScriptUndefined -> null
        value is String || value is Boolean -> value
        value is Number -> value.toDouble()
        value is ScriptBinding -> LuaHostRef(bindings.size.also { bindings += value }, value.name)
        value is ScriptJson -> LuaJsonText(value.source)
        value is Callback && value.belongsTo(this) -> LuaFnRef(value.id)
        value is PluginScriptFunction -> null
        value is PackedNumbers -> value.data
        value is DoubleArray -> value
        value is FloatArray -> DoubleArray(value.size) { value[it].toDouble() }
        value is IntArray -> DoubleArray(value.size) { value[it].toDouble() }
        value is List<*> -> numbersOf(value) ?: Array(value.size) { encode(value[it], depth + 1) }
        value is Map<*, *> -> {
            val flat = arrayOfNulls<Any?>(value.size * 2)
            var i = 0
            for ((key, item) in value) {
                flat[i++] = key.toString()
                flat[i++] = encode(item, depth + 1)
            }
            LuaMap(flat)
        }
        else -> value.toString()
    }

    /** The list as one double[] when the packed path is on and every item is a number; null otherwise. */
    private fun numbersOf(list: List<*>): DoubleArray? {
        if (!packed || list.size < PACK_MIN) return null
        for (item in list) if (item !is Number) return null
        val out = DoubleArray(list.size)
        var i = 0
        for (item in list) out[i++] = (item as Number).toDouble()
        return out
    }

    private fun decode(value: Any?): Any? = when (value) {
        null -> null
        is Double, is String, is Boolean -> value
        is LuaFnRef -> functionOf(value.id)
        is DoubleArray -> PackedNumbers(value)
        is Array<*> -> List(value.size) { decode(value[it]) }
        is LuaMap -> {
            val flat = value.flat
            val map = LinkedHashMap<String, Any?>()
            var i = 0
            while (i + 1 < flat.size) {
                map[flat[i] as String] = decode(flat[i + 1])
                i += 2
            }
            map
        }
        else -> error("Unknown Lua value")
    }

    private external fun nativeCreate(options: Int, limitMb: Int): Long
    private external fun nativeRun(handle: Long, mode: Int, code: ByteArray, filename: String, budgetMs: Long): ByteArray?
    private external fun nativeInstall(handle: Long, bindings: Any?, budgetMs: Long): Boolean
    private external fun nativeCall(
        handle: Long, id: Int, args: Array<Any?>, expired: IntArray?, readResult: Boolean, budgetMs: Long,
    ): Array<Any?>?
    private external fun nativeSetPacked(handle: Long, on: Boolean)
    private external fun nativeSetFlat(handle: Long, on: Boolean)
    private external fun nativeSetNativeJson(handle: Long, on: Boolean)
    private external fun nativeSetNativeNoise(handle: Long, on: Boolean)
    private external fun nativeMemoryKb(handle: Long): Int
    private external fun nativeGcStats(handle: Long, enable: Boolean, reset: Boolean): LongArray?
    private external fun nativeProfile(handle: Long, op: Int, top: Int): Array<String>?
    private external fun nativeSetGcPause(handle: Long, pause: Int)
    private external fun nativeClose(handle: Long)

    private companion object {
        @Volatile private var memLimitMb = 0

        /** 12.1.0 alpha 29: a Lua plugin's memory limit is a sixth of the phone's memory, between 96 and 256 MB (the native code also caps a 32-bit app at 128 MB). */
        fun memoryLimitMb(): Int {
            if (memLimitMb == 0) {
                val totalKb = runCatching {
                    java.io.File("/proc/meminfo").bufferedReader().use { r -> r.readLine()?.let { Regex("\\d+").find(it)?.value?.toLong() } ?: 0L }
                }.getOrDefault(0L)
                memLimitMb = if (totalKb <= 0L) 256 else (totalKb / 1024 / 6).toInt().coerceIn(96, 256)
            }
            return memLimitMb
        }

        /** The same rule as in prelude.lua: load() takes text only, because precompiled chunks can crash the VM. */
        const val BARE_HARDENING = """
local raw_load = load
load = function(chunk, name, _, env)
    if env == nil then env = _ENV end
    return raw_load(chunk, name or "=load", "t", env)
end
print = function() end
"""
        const val BOOTSTRAP = 0
        const val EVAL = 1
        const val GC_PAUSE_TIGHT = 130
        const val GC_PAUSE_LUA55 = 250
        const val PACK_MIN = 8   // the same number as PACK_MIN in plugin_lua.c

        init {
            System.loadLibrary("materialboard_lua")
        }
    }
}
