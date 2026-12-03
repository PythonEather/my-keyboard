package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 alpha 24: QuickJS is the default engine, and Rhino is refused with a clear message. */
class ScriptEngineChoiceTest {
    @Test
    fun emptyAndQuickJsGiveQuickJs() {
        assertEquals(PluginScriptEngine.QUICKJS, parseScriptEngine(""))
        assertEquals(PluginScriptEngine.QUICKJS, parseScriptEngine("quickjs"))
        assertEquals(PluginScriptEngine.QUICKJS, parseScriptEngine("  QuickJS "))
    }

    @Test
    fun luaStaysLua() {
        assertEquals(PluginScriptEngine.LUA, parseScriptEngine("lua"))
    }

    @Test
    fun rhinoIsRefusedWithTheClearMessage() {
        for (name in listOf("rhino", "Rhino", " RHINO ")) {
            val e = runCatching { parseScriptEngine(name) }.exceptionOrNull()
            assertTrue("$name should be refused", e is IllegalArgumentException)
            assertEquals(RHINO_NOT_SUPPORTED, e?.message)
        }
        assertTrue(RHINO_NOT_SUPPORTED.contains("no longer supports"))
        assertTrue(RHINO_NOT_SUPPORTED.contains("quickjs"))
    }

    @Test
    fun anythingElseIsRefused() {
        val e = runCatching { parseScriptEngine("v8") }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException)
        assertFalse(e?.message.orEmpty().contains("Rhino script engine"))
    }

    @Test
    fun javascriptValuesConvertLikeJavaScript() {
        assertEquals("5", jsString(5.0))
        assertEquals("0.5", jsString(0.5))
        assertEquals("-3", jsString(-3.0))
        assertEquals("NaN", jsString(Double.NaN))
        assertEquals("1,2", jsString(listOf(1.0, 2.0)))
        assertEquals(0.0, jsNumber(""), 0.0)
        assertEquals(12.5, jsNumber(" 12.5 "), 0.0)
        assertTrue(jsNumber("abc").isNaN())
        assertTrue(jsNumber("1f").isNaN())
        assertEquals(1.0, jsNumber(true), 0.0)
        assertFalse(jsBoolean(""))
        assertFalse(jsBoolean(0.0))
        assertFalse(jsBoolean(ScriptUndefined))
        assertTrue(jsBoolean("0"))
        assertTrue(jsBoolean(listOf<Any>()))
    }
}
