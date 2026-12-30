package com.expressive.keyboard

import android.content.res.AssetManager
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference

internal class QuickJsPluginRuntime(private val assets: AssetManager) : PluginScriptRuntime {
    private var handle = nativeCreate().also { check(it != 0L) { "Could not create QuickJS runtime" } }
    private var deadline = Long.MAX_VALUE
    private var closePending = false
    private var nativeDepth = 0
    private val bindings = ArrayList<ScriptBinding>()
    private val collectedFunctions = ReferenceQueue<Callback>()
    private val callbacks = HashMap<Int, CallbackRef>()
    // 12.1.0 beta 3: reads the arguments of a plugin call straight into maps and lists (see WireDecoder)
    private val wire = WireDecoder({ callbackFor(it) }, ScriptUndefined)

    private inner class Callback(val id: Int) : PluginScriptFunction {
        fun belongsTo(runtime: QuickJsPluginRuntime) = this@QuickJsPluginRuntime === runtime
    }

    private class CallbackRef(val id: Int, callback: Callback, queue: ReferenceQueue<Callback>) :
        WeakReference<Callback>(callback, queue)

    private fun callbackFor(id: Int): Any =
        callbacks[id]?.get() ?: Callback(id).also { callbacks[id] = CallbackRef(id, it, collectedFunctions) }

    override fun load(bindings: Map<String, Any?>, prelude: String, source: String, filename: String) {
        // the switch is read here, when a plugin loads; the bridge reads it once and removes it (see plugin-bridge.js)
        val bootstrap = "globalThis.__kbPack = ${BetaPrefs.qjsPacked};\nglobalThis.__kbRaw = ${BetaPrefs.qjsRaw};\n" +
            bridgeSource(assets)
        run(BOOTSTRAP, bootstrap, "quickjs-bridge.js")
        dispatch("install", encode(bindings))
        run(EVAL, prelude, "kb-prelude.js")
        run(EVAL, source, filename)
    }

    override fun call(function: PluginScriptFunction, args: Array<out Any?>, readResult: Boolean): Any? {
        val callback = function as Callback
        check(callback.belongsTo(this))
        val expired = JSONArray()
        while (true) {
            val ref = collectedFunctions.poll() as? CallbackRef ?: break
            if (callbacks[ref.id] === ref) {
                callbacks.remove(ref.id)
                expired.put(ref.id)
            }
        }
        return decode(dispatch("call", callback.id, encode(args.asList()), expired, readResult), topLevel = true)
    }

    override fun <T> execute(budgetMs: Long, block: () -> T): T {
        check(handle != 0L && !closePending) { "QuickJS runtime is closed" }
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

    private fun dispatch(vararg command: Any?): Any? {
        val response = run(DISPATCH, JSONArray(command.asList()).toString(), "quickjs-bridge.js")
        return JSONArray(response).get(0)
    }

    private fun run(mode: Int, source: String, filename: String): String {
        val remaining = deadline - SystemClock.uptimeMillis()
        if (remaining <= 0) throw ScriptTimeout()
        // 12.1.0 alpha 25: only measuring (BridgeSplit); the outermost native call of a call is the one that is counted
        val timed = BridgeSplit.on && nativeDepth == 0
        val t0 = if (timed) System.nanoTime() else 0L
        nativeDepth++
        val response = try {
            nativeRun(handle, mode, source.toByteArray(), filename, remaining) ?: throw ScriptTimeout()
        } finally {
            nativeDepth--
            if (timed) BridgeSplit.native(System.nanoTime() - t0)
        }
        val result = response.decodeToString(startIndex = 1)
        if (response[0].toInt() != 0) throw IllegalStateException(result)
        return result
    }

    @Suppress("unused") // Called synchronously by the native runtime on the keyboard thread.
    private fun dispatchHost(id: Int, payload: ByteArray): ByteArray {
        // 12.1.0 alpha 25: only measuring (BridgeSplit); three clock reads per host call, and none when timings are off
        val timed = BridgeSplit.on
        val t0 = if (timed) System.nanoTime() else 0L
        var t1 = t0
        var t2 = t0
        val reply = try {
            // packed lists follow the JSON text: as raw bytes after a byte 0x02 (12.1.0 alpha 26), or as text after a U+0001 (alpha 20); see plugin-bridge.js
            val mark = PackedLists.firstMark(payload)
            val json: String
            val packed: List<Any>
            if (mark < 0) {
                json = payload.decodeToString()
                packed = emptyList()
            } else if (payload[mark] == PackedLists.RAW_MARK) {
                json = payload.decodeToString(0, mark)
                packed = PackedLists.parseRaw(payload, mark)
            } else {
                val text = payload.decodeToString()
                val cut = text.indexOf('\u0001')
                json = text.substring(0, cut)
                packed = PackedLists.parseAll(text, cut)
            }
            // 12.1.0 beta 3: the text is read once, into the final maps and lists. Text the new reader does not accept is read the old way, through org.json
            val values = try {
                wire.decodeArgs(json, packed)
            } catch (unreadable: Exception) {
                val args = JSONArray(json)
                Array(args.length()) { decode(args.get(it), topLevel = true, packed = packed) }
            }
            if (timed) t1 = System.nanoTime()
            val answer = bindings[id].invoke(values)
            if (timed) t2 = System.nanoTime()
            tag(true, encode(answer))
        } catch (timeout: ScriptTimeout) {
            throw timeout
        } catch (error: Exception) {
            tag(false, error.message ?: error.javaClass.simpleName)
        }
        val bytes = reply.toString().toByteArray()
        if (timed) {
            val t3 = System.nanoTime()
            if (t1 == t0) t1 = t3
            if (t2 == t0) t2 = t3
            BridgeSplit.host(t1 - t0, t2 - t1, t3 - t2, payload.size, bindings.getOrNull(id)?.name ?: "?")
        }
        return bytes
    }

    private fun encode(value: Any?, depth: Int = 0): Any = when {
        value == null || depth > 32 -> JSONObject.NULL
        value is Unit || value === ScriptUndefined -> tag("u")
        value is String || value is Boolean -> value
        value is Number -> value.toDouble().let { if (it.isFinite()) it else tag("n", it.toString()) }
        value is ScriptBinding -> tag("b", bindings.size.also { bindings += value }, value.name)
        value is ScriptJson -> tag("j", value.source)
        value is Callback && value.belongsTo(this) -> tag("f", value.id)
        value is PluginScriptFunction -> JSONObject.NULL
        value is List<*> -> tag("a", JSONArray(value.map { encode(it, depth + 1) }))
        value is DoubleArray -> tag("a", JSONArray(value.map { encode(it, depth + 1) }))
        value is Map<*, *> -> tag("o", JSONArray(value.map { (key, item) ->
            tag(key.toString(), encode(item, depth + 1))
        }))
        else -> value.toString()
    }

    private fun decode(value: Any?, topLevel: Boolean = false, packed: List<Any> = emptyList()): Any? = when (value) {
        null, JSONObject.NULL -> null
        is Number -> value.toDouble()
        is JSONArray -> when (value.getString(0)) {
            "u" -> if (topLevel) ScriptUndefined else null
            "n" -> value.getString(1).toDouble()
            "f" -> {
                val id = value.getInt(1)
                callbacks[id]?.get() ?: Callback(id).also { callbacks[id] = CallbackRef(id, it, collectedFunctions) }
            }
            "p" -> packed.getOrNull(value.getInt(1)) ?: error("Unknown packed list")
            "a" -> value.getJSONArray(1).let { array -> List(array.length()) { decode(array.get(it), packed = packed) } }
            "r" -> plain(value.get(1))
            "o" -> value.getJSONArray(1).let { entries ->
                buildMap {
                    for (i in 0 until entries.length()) {
                        val entry = entries.getJSONArray(i)
                        put(entry.getString(0), decode(entry.get(1), packed = packed))
                    }
                }
            }
            else -> error("Unknown QuickJS value")
        }
        else -> value
    }

    /** 12.1.0 beta 4: a value written as plain JSON (tag "r"), turned into the same maps and lists; only used when WireDecoder could not read the call. */
    private fun plain(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is Number -> value.toDouble()
        is JSONArray -> List(value.length()) { plain(value.get(it)) }
        is JSONObject -> buildMap {
            val names = value.keys()
            while (names.hasNext()) {
                val name = names.next()
                put(name, plain(value.get(name)))
            }
        }
        else -> value
    }

    private fun tag(vararg values: Any?): JSONArray = JSONArray(values.asList())

    private external fun nativeCreate(): Long
    private external fun nativeRun(handle: Long, mode: Int, code: ByteArray, filename: String, budgetMs: Long): ByteArray?
    private external fun nativeClose(handle: Long)

    private companion object {
        /** The bridge script is read from the app once, not once per plugin: every plugin runs on QuickJS now, so startup loads it several times. */
        @Volatile private var bridge: String? = null

        fun bridgeSource(assets: AssetManager): String = bridge
            ?: assets.open("quickjs/plugin-bridge.js").bufferedReader().use { it.readText() }.also { bridge = it }

        const val BOOTSTRAP = 0
        const val EVAL = 1
        const val DISPATCH = 2

        init {
            System.loadLibrary("materialboard_quickjs")
        }
    }
}
