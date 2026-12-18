package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Expressive icon set (12.2.0 beta 64): every icon slot has a drawing, and the plugin names map to drawings that exist. */
class ExpressiveIconsTest {
    @Test fun everySlotHasADrawing() {
        for (slot in IconStore.slots) {
            assertTrue("no Expressive drawing for slot ${slot.id}", ExpressiveIcons.hasAny(slot.id))
            assertNotNull(ExpressiveIcons.def(slot.id))
        }
    }

    @Test fun emojiTabsStayRealEmoji() {
        assertFalse(ExpressiveIcons.has("emoji_recent"))
        for (i in 0..8) assertFalse(ExpressiveIcons.has("emoji_cat_$i"))
        assertTrue(ExpressiveIcons.has("shift"))
        assertTrue(ExpressiveIcons.has("text_edit"))
        assertTrue(ExpressiveIcons.has("floating"))
    }

    @Test fun pluginNamesPointAtDrawings() {
        for (name in listOf("translate", "search", "mic", "clipboard", "emoji", "gif", "settings", "heart", "send", "check", "edit", "magic", "language", "extension", "helmet")) {
            val key = ExpressiveIcons.named(name)
            assertNotNull("@$name has no mapping", key)
            assertNotNull("@$name points at a missing drawing ($key)", ExpressiveIcons.def(key!!))
        }
        assertNull(ExpressiveIcons.named("calc"))
        assertEquals("emoji_cat_7", ExpressiveIcons.named("heart"))
    }
}
