package com.expressive.keyboard

internal interface PluginScriptRuntime : AutoCloseable {
    fun load(bindings: Map<String, Any?>, prelude: String, source: String, filename: String)
    fun call(function: PluginScriptFunction, args: Array<out Any?>, readResult: Boolean = false): Any?
    fun <T> execute(budgetMs: Long, block: () -> T): T
}

internal interface PluginScriptFunction
internal class ScriptBinding(
    val name: String,
    /**
     * 12.1.0 beta 15: a way for a Lua call to put its arguments straight into place, with the reader of the flat arguments (and the
     * number of them). Returns [NOT_HANDLED] when the arguments are not of the shape it knows; the caller then reads them as before
     * and calls [invoke]. It must change nothing before it knows it can handle the call.
     */
    val flat: ((FlatReader, Int) -> Any?)? = null,
    val invoke: (Array<Any?>) -> Any?,
) {
    companion object {
        val NOT_HANDLED = Any()
    }
}
internal class ScriptJson(val source: String)

/** JavaScript's `undefined` as the runtimes hand it to the keyboard (a call with no argument, a function with no result). */
internal object ScriptUndefined {
    override fun toString() = "undefined"
}

internal fun Any?.scriptFunction(): PluginScriptFunction? = this as? PluginScriptFunction

internal class ScriptTimeout : Error("script ran too long and was stopped")

/** What `String(x)` gives in JavaScript for the values the runtimes pass over: 5.0 is "5", not "5.0". */
internal fun jsString(x: Any?): String = when (x) {
    null -> "null"
    is Double -> when {
        x.isNaN() -> "NaN"
        x.isInfinite() -> if (x > 0) "Infinity" else "-Infinity"
        x == Math.rint(x) && Math.abs(x) < 1e15 -> x.toLong().toString()
        else -> x.toString()
    }
    is Number -> jsString(x.toDouble())
    is List<*> -> x.joinToString(",") { if (it == null || it === ScriptUndefined) "" else jsString(it) }
    is Map<*, *> -> "[object Object]"
    else -> x.toString()
}

/** What `Number(x)` gives in JavaScript: "" is 0, a word is NaN, true is 1. */
internal fun jsNumber(x: Any?): Double = when (x) {
    null -> 0.0
    is Number -> x.toDouble()
    is Boolean -> if (x) 1.0 else 0.0
    is CharSequence -> x.toString().trim().let { s ->
        when {
            s.isEmpty() -> 0.0
            s == "Infinity" || s == "+Infinity" -> Double.POSITIVE_INFINITY
            s == "-Infinity" -> Double.NEGATIVE_INFINITY
            // Kotlin's parser also takes "1f", "0x1p3" and "NaN": JavaScript does not
            !Regex("[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?").matches(s) -> Double.NaN
            else -> s.toDouble()
        }
    }
    else -> Double.NaN
}

/** What `Boolean(x)` gives in JavaScript. */
internal fun jsBoolean(x: Any?): Boolean = when (x) {
    null, ScriptUndefined -> false
    is Boolean -> x
    is Number -> x.toDouble().let { it != 0.0 && !it.isNaN() }
    is CharSequence -> x.isNotEmpty()
    else -> true
}
