package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A constructor or method call in the compiled app can pass 255 words at most (a Long or Double takes two, `this` takes one).
 * KeyboardSettings has an argument for every setting, and so do its default-argument constructor and copy(). In 11.2.46 they went
 * over the limit, the call was cut, and the app crashed at start, a thing no other test could see.
 * When this fails: put the settings of one feature into one small data class (see KeyboardSettingGroups.kt) instead of adding more fields.
 */
class KeyboardSettingsLimitTest {
    private fun words(types: Array<Class<*>>): Int {
        var n = 1
        for (t in types) n += if (t == java.lang.Long.TYPE || t == java.lang.Double.TYPE) 2 else 1
        return n
    }

    @Test fun settingsCallsStayFarBelowTheLimit() {
        val c = KeyboardSettings::class.java
        val sizes = c.declaredConstructors.map { "constructor" to words(it.parameterTypes) } +
            c.declaredMethods.filter { it.name == "copy" || it.name == "copy\$default" }.map { it.name to words(it.parameterTypes) }
        assertTrue("KeyboardSettings has no constructor?", sizes.isNotEmpty())
        // 255 is where the app breaks; the JVM count is a little above the compiled one, so stop at 245 to have room for the next feature.
        val worst = sizes.maxByOrNull { it.second }!!
        assertTrue(
            "KeyboardSettings ${worst.first} takes ${worst.second} words (limit 245, the app breaks at 255): group a feature's settings into one small class",
            worst.second <= 245
        )
    }

    @Test fun groupedSettingsReadUnderTheirOldNames() {
        val s = KeyboardSettings(keyGlowCfg = KeyGlowSettings(on = true, keys = "ALL", color = 0x123456, spread = 3f), keyPushCfg = KeyPushSettings(on = true, mode = "SWIRL"))
        assertTrue(s.keyGlow)
        assertEquals("ALL", s.keyGlowKeys)
        assertEquals(0x123456, s.keyGlowColor)
        assertEquals(3f, s.keyGlowSpread, 0f)
        assertTrue(s.keyPush)
        assertEquals("SWIRL", s.keyPushMode)
        assertEquals(false, KeyboardSettings().typingGlow)
        assertEquals(64f, KeyboardSettings().edgeSwipeDistanceDp, 0f)
    }
}
