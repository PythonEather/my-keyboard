package com.expressive.keyboard

/**
 * 12.1.0 beta 66: the native syntax checks (syntax_lua.c, syntax_js.c). Each compiles a script without running it, in a state of its
 * own, and returns the compiler's message, or null when the script compiles. No Android classes here.
 */
internal object NativeSyntax {
    @Volatile private var loaded = false
    @Volatile private var failed = false

    private fun ensure(): Boolean {
        if (loaded) return true
        if (failed) return false
        return try {
            System.loadLibrary("materialboard_lua")
            System.loadLibrary("materialboard_quickjs")
            loaded = true
            true
        } catch (t: Throwable) {
            failed = true
            false
        }
    }

    /** Whether the native checker loaded on this phone (12.1.0 beta 70: the MCP tool check_syntax says so instead of answering OK). */
    fun available(): Boolean = ensure()

    /** The compiler's message for a Lua script that does not compile; null when it compiles or the check cannot run. */
    fun luaCheck(code: ByteArray, name: String): String? = if (!ensure()) null else try { luaCheck0(code, name) } catch (t: Throwable) { null }

    /** The same for a QuickJS script. */
    fun jsCheck(code: ByteArray, name: String): String? = if (!ensure()) null else try { jsCheck0(code, name) } catch (t: Throwable) { null }

    @JvmStatic private external fun luaCheck0(code: ByteArray, name: String): String?
    @JvmStatic private external fun jsCheck0(code: ByteArray, name: String): String?
}
