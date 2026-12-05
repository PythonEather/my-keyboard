package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityLogicTest {
    private val text = setOf("read_text")

    @Test fun aPluginSeenForTheFirstTimeShowsAChip() {
        val r = SecurityLogic.reason(null, "1.0", false, text)
        assertEquals(SecurityLogic.Kind.FIRST, r?.kind)
        assertEquals(text, r?.perms)
    }

    @Test fun nothingInUseShowsNothing() {
        assertNull(SecurityLogic.reason(null, "1.0", false, emptySet()))
        assertNull(SecurityLogic.reason(SecurityLogic.Seen("1.0", text, emptySet()), "2.0", false, emptySet()))
    }

    @Test fun aKnownPluginStaysQuiet() {
        val seen = SecurityLogic.Seen("1.0", text, emptySet())
        assertNull(SecurityLogic.reason(seen, "1.0", false, text))
    }

    @Test fun aNewVersionShowsOneChipThenStaysQuiet() {
        val seen = SecurityLogic.Seen("1.0", text, emptySet())
        assertEquals(SecurityLogic.Kind.UPDATED, SecurityLogic.reason(seen, "1.1", false, text)?.kind)
        val after = SecurityLogic.after(seen, "1.1", false, text)
        assertEquals("1.1", after.version)
        assertNull(SecurityLogic.reason(after, "1.1", false, text))
    }

    @Test fun anUpdateIsNotLostWhileThePluginUsesNothing() {
        val seen = SecurityLogic.Seen("1.0", text, emptySet())
        // new version, but nothing in use yet: the old version stays remembered so the chip still comes later
        assertEquals("1.0", SecurityLogic.after(seen, "1.1", false, emptySet()).version)
        assertEquals(SecurityLogic.Kind.UPDATED, SecurityLogic.reason(seen, "1.1", false, text)?.kind)
    }

    @Test fun builtInPluginsFollowTheAppAndNeverShowUpdated() {
        val seen = SecurityLogic.Seen("1.0", text, emptySet())
        assertNull(SecurityLogic.reason(seen, "2.0", true, text))
        assertEquals("2.0", SecurityLogic.after(seen, "2.0", true, emptySet()).version)
    }

    @Test fun aNewPermissionInUseShowsAChipForThatPermissionOnly() {
        val seen = SecurityLogic.Seen("1.0", text, emptySet())
        val r = SecurityLogic.reason(seen, "1.0", false, setOf("read_text", "clipboard"))
        assertEquals(SecurityLogic.Kind.NEW_PERM, r?.kind)
        assertEquals(setOf("clipboard"), r?.perms)
        assertEquals(setOf("read_text", "clipboard"), SecurityLogic.after(seen, "1.0", false, setOf("read_text", "clipboard")).perms)
    }

    @Test fun theFirstLookAtAnExistingInstallMakesEverythingKnown() {
        val seen = SecurityLogic.baseline("1.0", setOf("read_text", "clipboard"))
        assertNull(SecurityLogic.reason(seen, "1.0", false, setOf("read_text", "clipboard")))
    }

    @Test fun anAddressIsNewOnlyOnce() {
        val a = SecurityLogic.withHost(null, "1.0", "api.example.com")
        assertTrue(SecurityLogic.isNewHost(null, "api.example.com"))
        assertFalse(SecurityLogic.isNewHost(a, "api.example.com"))
        assertTrue(SecurityLogic.isNewHost(a, "other.example.com"))
    }

    @Test fun onlyTheNewestAddressesAreKept() {
        var s: SecurityLogic.Seen? = null
        for (i in 1..(SecurityLogic.MAX_HOSTS + 5)) s = SecurityLogic.withHost(s, "1.0", "h$i.example.com")
        assertEquals(SecurityLogic.MAX_HOSTS, s!!.hosts.size)
        assertFalse("h1.example.com" in s.hosts)
        assertTrue("h${SecurityLogic.MAX_HOSTS + 5}.example.com" in s.hosts)
    }

    @Test fun dangerIsTheMicrophoneOrTextWithInternet() {
        assertTrue(SecurityLogic.dangerous(setOf("microphone"), setOf("microphone")))
        assertTrue(SecurityLogic.dangerous(setOf("read_text", "network"), setOf("read_text")))
        assertTrue(SecurityLogic.dangerous(setOf("clipboard", "network"), setOf("clipboard")))
        assertTrue(SecurityLogic.dangerous(setOf("media", "network"), setOf("media")))
        assertFalse(SecurityLogic.dangerous(setOf("read_text"), setOf("read_text")))
        assertFalse(SecurityLogic.dangerous(setOf("read_text", "network"), emptySet()))
        assertFalse(SecurityLogic.dangerous(setOf("sensors", "network"), setOf("sensors")))
    }

    @Test fun dangerStartsAtOnceThenRepeatsEveryFifteenMinutes() {
        val t0 = 1_000_000L
        assertTrue(SecurityLogic.dangerDue(true, 0L, t0, 0L))
        assertFalse(SecurityLogic.dangerDue(true, t0, t0 + 60_000L, 0L))
        assertFalse(SecurityLogic.dangerDue(true, t0, t0 + SecurityLogic.DANGER_REPEAT_MS - 1L, 0L))
        assertTrue(SecurityLogic.dangerDue(true, t0, t0 + SecurityLogic.DANGER_REPEAT_MS, 0L))
        assertFalse(SecurityLogic.dangerDue(false, 0L, t0, 0L))
    }

    @Test fun muteSilencesTheReminderForAnHour() {
        val t0 = 5_000_000L
        val until = t0 + SecurityLogic.MUTE_MS
        assertFalse(SecurityLogic.dangerDue(true, 0L, t0 + 1L, until))
        assertFalse(SecurityLogic.dangerDue(true, 0L, until - 1L, until))
        assertTrue(SecurityLogic.dangerDue(true, 0L, until, until))
    }

    @Test fun theShieldIsRedOnlyForUntrustedDanger() {
        assertEquals(0, SecurityLogic.shieldState(false, false))
        assertEquals(1, SecurityLogic.shieldState(true, false))
        assertEquals(2, SecurityLogic.shieldState(true, true))
    }

    @Test fun wordsNameTheMainThing() {
        assertEquals("mic live", SecurityLogic.dangerPhrase(setOf("microphone", "read_text")))
        assertEquals("reading text + internet", SecurityLogic.dangerPhrase(setOf("read_text")))
        assertEquals("reading clipboard + internet", SecurityLogic.dangerPhrase(setOf("clipboard", "media")))
        assertEquals("microphone", SecurityLogic.primary(setOf("read_text", "microphone")))
        assertEquals("reading text", SecurityLogic.phrase("read_text"))
        assertEquals("read typed text", SecurityLogic.countVerb("read_text"))
    }

    @Test fun amountsAreRounded() {
        assertEquals("0 B", SecurityLogic.size(0))
        assertEquals("900 B", SecurityLogic.size(900))
        assertEquals("12 KB", SecurityLogic.size(12 * 1024L + 300L))
        assertEquals("1.5 MB", SecurityLogic.size(1_572_864L))
    }

    @Test fun whatIsRememberedSurvivesSavingAndLoading() {
        val map = linkedMapOf(
            "hoi.world" to SecurityLogic.Seen("2.47.0", setOf("read_text", "network"), setOf("a.example.com", "b.example.com")),
            "builtin.notes" to SecurityLogic.Seen("1", setOf("read_text"), emptySet())
        )
        assertEquals(map, SecurityLogic.decode(SecurityLogic.encode(map)))
        assertEquals(emptyMap<String, SecurityLogic.Seen>(), SecurityLogic.decode(""))
        assertEquals(emptyMap<String, SecurityLogic.Seen>(), SecurityLogic.decode("broken line\n\n"))
    }

    @Test fun tabsAndNewlinesInNamesCannotBreakTheRecord() {
        val map = mapOf("a\tb" to SecurityLogic.Seen("1\n2", setOf("p"), setOf("h")))
        val back = SecurityLogic.decode(SecurityLogic.encode(map))
        assertEquals(1, back.size)
        assertEquals(setOf("p"), back.values.first().perms)
    }
}
