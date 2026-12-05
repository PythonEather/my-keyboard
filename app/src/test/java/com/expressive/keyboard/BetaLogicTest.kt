package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkCleanerTest {
    @Test fun trackingParametersGoAndTheRestStays() {
        val r = LinkCleaner.clean("look https://example.com/a?id=7&utm_source=x&utm_medium=y&fbclid=abc#top ok")
        assertEquals("look https://example.com/a?id=7#top ok", r.text)
        assertEquals(3, r.removed)
    }

    @Test fun aLinkWithOnlyTrackingLosesItsQuestionMark() {
        assertEquals("https://example.com/p", LinkCleaner.clean("https://example.com/p?utm_campaign=1&gclid=2").text)
    }

    @Test fun punctuationAfterALinkIsKept() {
        assertEquals("see (https://example.com/x).", LinkCleaner.clean("see (https://example.com/x?utm_source=a).").text)
        assertEquals("https://example.com/x, then", LinkCleaner.clean("https://example.com/x?igsh=1, then").text)
    }

    @Test fun youtubeKeepsTheVideoAndLosesTheShareId() {
        assertEquals("https://youtu.be/abc123?t=42", LinkCleaner.clean("https://youtu.be/abc123?si=XYZ&t=42").text)
        assertEquals("https://www.youtube.com/watch?v=abc", LinkCleaner.clean("https://www.youtube.com/watch?v=abc&feature=share").text)
    }

    @Test fun parametersThatChooseContentAreNeverTouched() {
        val s = "https://example.com/search?q=cats&page=2&s=big"
        assertEquals(s, LinkCleaner.clean(s).text)
        assertEquals(0, LinkCleaner.clean(s).removed)
    }

    @Test fun twitterShareParametersGo() {
        assertEquals("https://x.com/u/status/1", LinkCleaner.clean("https://x.com/u/status/1?s=20&t=abc").text)
    }

    @Test fun amazonTrackingInPathAndQueryGoes() {
        assertEquals("https://www.amazon.com/dp/B012", LinkCleaner.clean("https://www.amazon.com/dp/B012/ref=sr_1_3?tag=x-20&pd_rd_r=1").text)
    }

    @Test fun textWithoutLinksIsUntouched() {
        assertEquals("no links here, utm_source=x", LinkCleaner.clean("no links here, utm_source=x").text)
    }

    @Test fun plainTextRemovesInvisibleCharacters() {
        assertEquals("a b\nc", LinkCleaner.plain("a\u200B\u00A0b\r\nc\uFEFF"))
    }
}

class OneTimeCodeTest {
    @Test fun bareCodesAreCodes() {
        assertTrue(OneTimeCode.looksLikeCode("482913"))
        assertTrue(OneTimeCode.looksLikeCode("G-482913"))
        assertTrue(OneTimeCode.looksLikeCode("123 456"))
        assertTrue(OneTimeCode.looksLikeCode(" 4829 "))
    }

    @Test fun messagesWithACodeAreCodes() {
        assertTrue(OneTimeCode.looksLikeCode("Your verification code is 482913. Do not share it."))
        assertTrue(OneTimeCode.looksLikeCode("Код подтверждения: 5821"))
    }

    @Test fun ordinaryClipsAreNot() {
        assertFalse(OneTimeCode.looksLikeCode("meet at 5"))
        assertFalse(OneTimeCode.looksLikeCode("https://example.com/verify?code=482913"))
        assertFalse(OneTimeCode.looksLikeCode("call 8005550199 now"))
        assertFalse(OneTimeCode.looksLikeCode("1234567890123"))
        assertFalse(OneTimeCode.looksLikeCode(""))
    }

    @Test fun expiryOnlyHitsCodesThatAreOldEnough() {
        assertTrue(OneTimeCode.expired("482913", 0L, 121_000L, 120))
        assertFalse(OneTimeCode.expired("482913", 0L, 60_000L, 120))
        assertFalse(OneTimeCode.expired("hello there", 0L, 999_000L, 120))
        assertFalse(OneTimeCode.expired("482913", 0L, 999_000L, 0))
    }
}

class ContrastGuardTest {
    @Test fun blackOnWhiteIsTheMaximum() {
        assertEquals(21.0, ContrastGuard.ratio(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.01)
    }

    @Test fun greyOnGreyIsLow() {
        assertEquals(ContrastGuard.Grade.LOW, ContrastGuard.grade(ContrastGuard.ratio(0xFF888888.toInt(), 0xFF999999.toInt())))
        assertEquals(ContrastGuard.Grade.GOOD, ContrastGuard.grade(ContrastGuard.ratio(0xFF1B1B1F.toInt(), 0xFFFFFFFF.toInt())))
    }

    @Test fun bestLabelPicksReadableText() {
        assertEquals(ContrastGuard.DARK_LABEL, ContrastGuard.bestLabel(0xFFEEEEEE.toInt()))
        assertEquals(ContrastGuard.LIGHT_LABEL, ContrastGuard.bestLabel(0xFF202020.toInt()))
    }

    @Test fun translucentKeysAreMixedWithThePicture() {
        val mixed = ContrastGuard.over(0xFFFFFFFF.toInt(), 0.5f, 0xFF000000.toInt())
        assertEquals(0xFF7F7F7F.toInt(), mixed)
        assertEquals(0xFF808080.toInt(), ContrastGuard.average(IntArray(0)))
        assertEquals(0xFF0A0A0A.toInt(), ContrastGuard.average(intArrayOf(0xFF000000.toInt(), 0xFF141414.toInt())))
    }
}

class UnitConvertTest {
    private fun r(s: String) = UnitConvert.resultAtEnd(s)

    @Test fun lengthMassAndVolume() {
        assertEquals("= 3.106856 mi", r("5 km in mi"))
        assertEquals("= 3.106856 miles", r("it is 5 km to miles"))
        assertEquals("= 2.204623 lb", r("1 kg in lb"))
        assertEquals("= 3.785412 l", r("1 gal in l"))
    }

    @Test fun temperature() {
        assertEquals("= 212 f", r("100 c in f"))
        assertEquals("= -40 c", r("-40 f to c"))
        assertEquals("= 273.15 k", r("0 c in k"))
    }

    @Test fun russianWordsAndDecimalComma() {
        assertEquals("= 3.106856 миль", r("5 км в миль"))
        assertEquals("= 1500 м", r("1,5 км на м"))
    }

    @Test fun inchIsNotConfusedWithTheWordIn() {
        assertEquals("= 12.7 cm", r("5 in in cm"))
    }

    @Test fun incompatibleOrUnknownUnitsGiveNothing() {
        assertNull(r("5 kg in km"))
        assertNull(r("5 foo in bar"))
        assertNull(r("5 km in"))
        assertNull(r("hello world"))
        assertNull(r("x5 km in mi"))
    }

    @Test fun speedAreaTimeAndData() {
        assertEquals("= 62.13712 mph", r("100 km/h in mph"))
        assertEquals("= 2.471054 acre", r("1 ha in acre"))
        assertEquals("= 90 min", r("1.5 h in min"))
        assertEquals("= 1024 kb", r("1000 kib to kb"))
        assertEquals("= 1.024 kb", r("1024 b in kb"))
    }

    @Test fun unitWordCheckIsCaseInsensitive() {
        assertTrue(UnitConvert.isUnitWord("KM"))
        assertTrue(UnitConvert.isUnitWord("миль"))
        assertFalse(UnitConvert.isUnitWord("hello"))
    }
}

class ScriptSwitchTest {
    @Test fun lastLettersDecideTheScript() {
        assertEquals(ScriptSwitch.Script.CYRILLIC, ScriptSwitch.dominant("Привет, как дела? 12"))
        assertEquals(ScriptSwitch.Script.LATIN, ScriptSwitch.dominant("Hello there!"))
        assertEquals(ScriptSwitch.Script.ARABIC, ScriptSwitch.dominant("مرحبا"))
    }

    @Test fun mixedOrEmptyTextSwitchesNothing() {
        assertNull(ScriptSwitch.dominant("abc абв"))
        assertNull(ScriptSwitch.dominant("1234 !!"))
        assertNull(ScriptSwitch.dominant(""))
    }

    @Test fun languageScriptComesFromItsLetters() {
        assertEquals(ScriptSwitch.Script.CYRILLIC, ScriptSwitch.ofLetters(listOf("йцукен", "фыва")))
        assertEquals(ScriptSwitch.Script.LATIN, ScriptSwitch.ofLetters(listOf("1", "qwerty")))
        assertNull(ScriptSwitch.ofLetters(emptyList()))
    }
}

class LocaleTypographyTest {
    @Test fun quotesFollowTheLanguage() {
        assertEquals("“", LocaleTypography.quote("en", null))
        assertEquals("”", LocaleTypography.quote("en", 'd'))
        assertEquals("«", LocaleTypography.quote("ru", ' '))
        assertEquals("»", LocaleTypography.quote("ru", 'а'))
        assertEquals("„", LocaleTypography.quote("de", ' '))
        assertEquals("“", LocaleTypography.quote("de", 'x'))
        assertEquals("«", LocaleTypography.quote("ru-RU", '('))
    }

    @Test fun unknownLanguagesKeepTheStraightQuote() {
        assertNull(LocaleTypography.quote("zh", ' '))
        assertNull(LocaleTypography.quote("ja", null))
    }

    @Test fun russianDashBetweenWords() {
        assertEquals(1 to "—", LocaleTypography.dashOnSpace("ru", "слово -"))
        assertNull(LocaleTypography.dashOnSpace("en", "word -"))
        assertNull(LocaleTypography.dashOnSpace("ru", "-"))
        assertNull(LocaleTypography.dashOnSpace("ru", "слово-"))
        assertNull(LocaleTypography.dashOnSpace("ru", "a  -"))
    }
}

class KeyAccuracyTest {
    @Test fun missesAreCountedWhenTheKeyIsErasedAtOnce() {
        val a = KeyAccuracy()
        for (i in 0 until 20) {
            a.press("e", 0.2f, -0.2f, i * 1000L)
            if (i % 4 == 0) a.backspace(i * 1000L + 300)
        }
        for (i in 0 until 25) a.press("a", 0f, 0f, 100_000L + i * 1000L)
        val rows = a.rows(20)
        assertEquals(2, rows.size)
        assertEquals("e", rows[0].key)
        assertEquals(0.25f, rows[0].missRate, 0.001f)
        assertEquals(0.2f, rows[0].meanDx, 0.001f)
        assertEquals("high right", KeyAccuracy.direction(rows[0].meanDx, rows[0].meanDy))
    }

    @Test fun lateBackspaceIsNotAMiss() {
        val a = KeyAccuracy()
        repeat(20) { a.press("t", null, null, 0L) }
        a.backspace(10_000L)
        assertEquals(0f, a.rows(20)[0].missRate, 0f)
    }

    @Test fun multiCharacterKeysAreIgnoredAndTextRoundTrips() {
        val a = KeyAccuracy()
        a.press("ab", 0f, 0f, 0L)
        assertTrue(a.isEmpty)
        repeat(30) { a.press("k", 0.1f, 0.3f, it * 10L) }
        val copy = KeyAccuracy().also { it.load(a.serialize()) }
        assertEquals(30, copy.total)
        assertEquals("low", KeyAccuracy.direction(0f, 0.3f))
        assertEquals("centred", KeyAccuracy.direction(0f, 0f))
    }
}

class SettingsDiffTest {
    @Test fun onlyDifferencesAreListed() {
        val stored = mapOf<String, Any?>("key_height_dp" to 60f, "haptics_enabled" to true, "theme_mode" to "DARK", "unknown_thing" to 1)
        val defaults = mapOf<String, Any>("key_height_dp" to 54f, "haptics_enabled" to true, "theme_mode" to "SYSTEM")
        val list = SettingsDiff.changed(stored, defaults)
        assertEquals(listOf("key_height_dp", "theme_mode"), list.map { it.key })
        assertEquals("60", list[0].value)
        assertEquals("54", list[0].default)
        assertEquals("Key height dp", list[0].label)
    }

    @Test fun floatsCompareWithATolerance() {
        assertTrue(SettingsDiff.changed(mapOf<String, Any?>("a" to 0.1f + 0.2f), mapOf<String, Any>("a" to 0.3f)).isEmpty())
    }

    @Test fun secretsAreNotShown() {
        val c = SettingsDiff.changed(mapOf<String, Any?>("gemini_api_key" to "abc"), mapOf<String, Any>("gemini_api_key" to ""))
        assertEquals("set", c[0].value)
        assertTrue(c[0].secret)
    }
}

class SafeModeLogicTest {
    @Test fun aCleanStartResetsTheCount() {
        assertEquals(SafeModeLogic.Decision(0, false), SafeModeLogic.decide(false, false, 3))
        assertEquals(SafeModeLogic.Decision(0, false), SafeModeLogic.decide(false, true, 3))
    }

    @Test fun onlyARecordedCrashCounts() {
        assertEquals(SafeModeLogic.Decision(1, false), SafeModeLogic.decide(true, true, 0))
        assertEquals(SafeModeLogic.Decision(2, true), SafeModeLogic.decide(true, true, 1))
        assertEquals(SafeModeLogic.Decision(5, true), SafeModeLogic.decide(true, true, 4))
    }

    @Test fun aKillBySystemBlamesNothing() {
        assertEquals(SafeModeLogic.Decision(0, false), SafeModeLogic.decide(true, false, 0))
        assertEquals(SafeModeLogic.Decision(1, false), SafeModeLogic.decide(true, false, 1))
        // a count left by an older version plus a kill: not blamed, plugins stay on
        assertEquals(SafeModeLogic.Decision(3, false), SafeModeLogic.decide(true, false, 3))
    }
}

class PartGuardLogicTest {
    private val t0 = 1_000_000L

    @Test fun failuresEscalateReloadLighterOff() {
        val a = PartGuardLogic.fail(PartGuardLogic.State(), t0)
        assertEquals(PartGuardLogic.Action.RELOAD, a.action)
        val b = PartGuardLogic.fail(a.state, t0 + 120_000)
        assertEquals(PartGuardLogic.Action.RELOAD_LIGHT, b.action)
        val c = PartGuardLogic.fail(b.state, t0 + 240_000)
        assertEquals(PartGuardLogic.Action.SWITCH_OFF, c.action)
    }

    @Test fun failuresAreForgivenAfterADay() {
        val a = PartGuardLogic.fail(PartGuardLogic.State(), t0)
        val later = t0 + PartGuardLogic.FORGIVE_MS + 1
        assertEquals(PartGuardLogic.State(), PartGuardLogic.settled(a.state, later))
        assertEquals(PartGuardLogic.Action.RELOAD, PartGuardLogic.fail(a.state, later).action)
    }

    @Test fun aBurstSwitchesThePartOff() {
        var st = PartGuardLogic.State()
        var last = PartGuardLogic.Action.RELOAD
        // strikes would escalate anyway; the burst rule must act on its own even when strikes were forgiven in between
        for (i in 0..3) {
            val o = PartGuardLogic.fail(st.copy(strikes = 0), t0 + i * 1000L)
            st = o.state
            last = o.action
        }
        assertEquals(PartGuardLogic.Action.SWITCH_OFF, last)
    }

    @Test fun lighterModeLastsUntilForgiven() {
        val s = PartGuardLogic.State(2, t0, listOf(t0))
        assertTrue(PartGuardLogic.light(s, t0 + 1000))
        assertFalse(PartGuardLogic.light(s, t0 + PartGuardLogic.FORGIVE_MS + 1))
    }

    @Test fun stateSurvivesTheRoundTrip() {
        val s = PartGuardLogic.State(2, 123L, listOf(1L, 2L))
        assertEquals(s, PartGuardLogic.State.decode(s.encode()))
        assertEquals(PartGuardLogic.State(), PartGuardLogic.State.decode(null))
        assertEquals(PartGuardLogic.State(), PartGuardLogic.State.decode("junk"))
    }
}

class DiagStatsTest {
    @Test fun ringKeepsTheNewestSamples() {
        val r = TimingRing(4)
        for (i in 1..6) r.add(i.toLong())
        assertEquals(listOf(3L, 4L, 5L, 6L), r.snapshot().toList())
    }

    @Test fun summaryHasAverageP95AndMax() {
        val s = TimingSummary.of(LongArray(100) { (it + 1).toLong() })
        assertEquals(100, s.count)
        assertEquals(50.5, s.avg, 0.001)
        assertEquals(95L, s.p95)
        assertEquals(100L, s.max)
        assertEquals(TimingSummary.EMPTY, TimingSummary.of(LongArray(0)))
        assertNotNull(TimingRing().snapshot())
    }
}
