package com.expressive.keyboard

import android.content.Context
import android.net.Uri
import java.io.File

/**
 * 12.2.0 beta 112: a typing engine library the person imports on the Typing page. It is one JavaScript file that calls
 * engine.register({ suggest, correct, swipe }). It gets no kb.* functions, so it cannot reach the network or the clipboard.
 */
internal object TypingLibrary {
    private const val FILE = "typing_library.js"
    private const val MAX_BYTES = 8 * 1024 * 1024
    private var runtime: PluginScriptRuntime? = null
    private var functions: Map<*, *> = emptyMap<String, Any?>()
    private var loaded = false

    private fun file(c: Context) = File(c.applicationContext.filesDir, FILE)
    fun installed(c: Context) = file(c).exists()

    private fun unload() {
        runCatching { runtime?.close() }
        runtime = null
        functions = emptyMap<String, Any?>()
        loaded = false
    }

    private fun load(c: Context, source: String) {
        unload()
        val r = QuickJsPluginRuntime(c.applicationContext.assets)
        try {
            var found: Map<*, *>? = null
            val engine = mapOf("register" to ScriptBinding("register") { a -> found = a.getOrNull(0) as? Map<*, *>; Unit })
            r.execute(5000L) { r.load(mapOf("engine" to engine), "", source, FILE) }
            functions = requireNotNull(found) { "The file did not call engine.register" }
            runtime = r
            loaded = true
        } catch (e: Throwable) {
            r.close()
            throw e
        }
    }

    /** Checks that the file loads before it replaces the old one. */
    fun import(c: Context, uri: Uri): Result<Unit> = runCatching {
        val bytes = c.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        require(bytes.size <= MAX_BYTES) { "The file is larger than 8 MB" }
        load(c, bytes.decodeToString())
        file(c).writeBytes(bytes)
    }

    fun remove(c: Context) {
        file(c).delete()
        unload()
    }

    /** null: no library, no such function, or it failed. The built-in engine's result then stays. */
    fun ask(c: Context, name: String, data: Map<String, Any?>): Any? {
        if (!installed(c)) return null
        return runCatching {
            if (!loaded) load(c, file(c).readText())
            val r = runtime!!
            val fn = functions[name] as? PluginScriptFunction ?: return null
            r.execute(60L) { r.call(fn, arrayOf<Any?>(data), readResult = true) }
        }.getOrNull()
    }

    fun words(c: Context, name: String, data: Map<String, Any?>): List<String> =
        (ask(c, name, data) as? List<*>)?.mapNotNull { (it as? String)?.takeIf(String::isNotBlank) }?.distinct().orEmpty()
}
