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

internal class LuaPluginRuntime(private val assets: AssetManager) : PluginScriptRuntime {
    // 12.1.0 alpha 29: what the native runtime is made with is read once, here (Diagnostics -> Performance): bit 1 = the VM checks the time limit itself, bit 2 = pooled small blocks
    private var handle = nativeCreate(
        (if (BetaPrefs.luaFastDeadline) 1 else 0) or (if (BetaPrefs.luaPool) 2 else 0),
        if (BetaPrefs.luaMemScale) memoryLimitMb() else 0
    ).also { check(it != 0L) { "Could not create Lua runtime" } }
    private var deadline = Long.MAX_VALUE
    private var closePending = false
    private val bindings = ArrayList<ScriptBinding>()
    private val collectedFunctions = ReferenceQueue<Callback>()
    private val callbacks = HashMap<Int, CallbackRef>()
    // 12.1.0 alpha 4: numbers cross as one double[] per list (Diagnostics -> Performance). Off = one boxed Double per number, as before.
    private val packed = BetaPrefs.luaPacked

    init {
        nativeSetPacked(handle, packed)
        nativeSetFlat(handle, BetaPrefs.luaFlat)
        nativeSetNativeJson(handle, BetaPrefs.luaNativeJson)
        nativeSetNativeNoise(handle, BetaPrefs.nativeNoise)
        // 12.1.0 alpha 6: Lua 5.5 lets the heap grow to 2.5 times its live size before it collects. A 145 MB world then reaches the 256 MB limit, and Lua runs a full stop-the-world collection (172 ms on a PC). 130 keeps the peak near 1.45 times
        nativeSetGcPause(handle, if (BetaPrefs.luaGcTight) GC_PAUSE_TIGHT else GC_PAUSE_LUA55)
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
    fun gcStats(): LongArray? = if (handle != 0L && !closePending) nativeGcStats(handle, true, true) else null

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
        if (handle != 0L) nativeClose(handle)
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

    // 12.1.0 alpha 7: a host call arrives as three flat arrays and one count of arguments (see "Lua -> Java, flat" in plugin_lua.c):
    // bytes = a tag per value plus counts and text lengths, nums = every number, chars = every text as UTF-16, each in reading order.
    // The values come out as the same objects decode() gives for the old path. The arrays belong to the native side and are reused
    // by the next call, so nothing here may keep them: the whole argument list is read before the keyboard function runs.
    private var flatBytes = NO_BYTES
    private var flatNums = NO_NUMBERS
    private var flatChars = NO_CHARS
    private var flatByte = 0
    private var flatNum = 0
    private var flatChar = 0
    private val textCache = arrayOfNulls<String>(TEXT_CACHE)

    @Suppress("unused") // Called synchronously by the native runtime on the keyboard thread.
    private fun dispatchHostFlat(id: Int, bytes: ByteArray, nums: DoubleArray, chars: CharArray, argc: Int): Any? {
        return try {
            val timed = FrameCost.on
            val t0 = if (timed) System.nanoTime() else 0L
            val values = arrayOfNulls<Any>(argc)
            try {
                flatBytes = bytes
                flatNums = nums
                flatChars = chars
                flatByte = 0
                flatNum = 0
                flatChar = 0
                for (i in 0 until argc) values[i] = readFlat()
            } finally {
                flatBytes = NO_BYTES
                flatNums = NO_NUMBERS
                flatChars = NO_CHARS
            }
            val t1 = if (timed) System.nanoTime() else 0L
            val binding = bindings[id]
            val result = binding.invoke(values)
            if (timed) LuaHostStats.add(binding.name, t1 - t0, System.nanoTime() - t1)
            encode(result)
        } catch (timeout: ScriptTimeout) {
            throw timeout
        } catch (error: Exception) {
            LuaHostError(error.message ?: error.javaClass.simpleName)
        }
    }

    private fun readFlat(): Any? {
        val tag = flatBytes[flatByte++].toInt()
        return when (tag) {
            W_NIL -> null
            W_FALSE -> false
            W_TRUE -> true
            W_NUM -> flatNums[flatNum++]
            W_STR -> readText()
            W_LIST -> {
                val n = readVarint()
                val list = ArrayList<Any?>(n)
                for (i in 0 until n) list.add(readFlat())
                list
            }
            W_MAP -> {
                val n = readVarint()
                val map = LinkedHashMap<String, Any?>(n * 4 / 3 + 1)
                for (i in 0 until n) {
                    val key = readText()
                    val value = readFlat()
                    map[key] = value
                }
                map
            }
            W_NUMS -> {
                val n = readVarint()
                val from = flatNum
                flatNum += n
                PackedNumbers(flatNums.copyOfRange(from, from + n))
            }
            W_FN -> functionOf(readVarint())
            else -> error("Unknown Lua value")
        }
    }

    private fun readVarint(): Int {
        var result = 0
        var shift = 0
        while (true) {
            val b = flatBytes[flatByte++].toInt() and 0xFF
            result = result or ((b and 0x7F) shl shift)
            if (b < 0x80) return result
            shift += 7
        }
    }

    /** The next text. Short ones (keys, names, kinds) come from a small cache: the same ones return every frame, so no new String is made for them. */
    private fun readText(): String {
        val n = readVarint()
        val start = flatChar
        flatChar += n
        if (n == 0) return ""
        val chars = flatChars
        if (n > TEXT_CACHE_MAX) return String(chars, start, n)
        var h = n
        for (i in start until start + n) h = h * 31 + chars[i].code
        val slot = (h xor (h ushr 15)) and (TEXT_CACHE - 1)
        val hit = textCache[slot]
        if (hit != null && hit.length == n) {
            var same = true
            for (i in 0 until n) {
                if (hit[i] != chars[start + i]) {
                    same = false
                    break
                }
            }
            if (same) return hit
        }
        val text = String(chars, start, n)
        textCache[slot] = text
        return text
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

        const val BOOTSTRAP = 0
        const val EVAL = 1
        const val GC_PAUSE_TIGHT = 130
        const val GC_PAUSE_LUA55 = 250
        const val PACK_MIN = 8   // the same number as PACK_MIN in plugin_lua.c
        // the tags of the flat host-call arguments: the same numbers as the W_ enum in plugin_lua.c
        const val W_NIL = 0
        const val W_FALSE = 1
        const val W_TRUE = 2
        const val W_NUM = 3
        const val W_STR = 4
        const val W_LIST = 5
        const val W_MAP = 6
        const val W_NUMS = 7
        const val W_FN = 8
        const val TEXT_CACHE = 512       // a power of two
        const val TEXT_CACHE_MAX = 32    // longer texts are not cached
        val NO_BYTES = ByteArray(0)
        val NO_NUMBERS = DoubleArray(0)
        val NO_CHARS = CharArray(0)

        init {
            System.loadLibrary("materialboard_lua")
        }
    }
}
