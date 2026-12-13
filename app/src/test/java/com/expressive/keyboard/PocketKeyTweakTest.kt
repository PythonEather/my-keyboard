package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.2.0 beta 17, PocketKey: the number and colour finder behind the Tweak tab, and the preview's text model. Started by hand from the Actions tab (Test PocketKey). */
class PocketKeyTweakTest {
    private fun texts(src: String) = PkLiterals.scan(src).map { it.text }

    @Test fun findsNumbersAndColours() {
        val src = "var size = 24;\nkb.glow({ color: \"#FF8800\", r: 0.5 });"
        val found = PkLiterals.scan(src)
        assertEquals(listOf("24", "#FF8800", "0.5"), found.map { it.text })
        assertEquals(listOf(1, 2, 2), found.map { it.line })
        assertEquals(listOf(false, true, false), found.map { it.isColor })
        found.forEach { assertEquals(it.text, src.substring(it.start, it.end)) }
    }

    @Test fun leavesOutCommentsStringsAndNames() {
        assertEquals(emptyList<String>(), texts("// size = 24\n/* 12\n 13 */ var a2 = x.5; var s = \"width 40\";"))
        assertEquals(listOf("7"), texts("var a = 0xFF + 1e3 + 10n + 5px + 7;"))
    }

    @Test fun keepsASignWhenItIsASign() {
        assertEquals(listOf("-3", "2", "-1.5"), texts("f(-3); a - 2; return -1.5;"))
        assertEquals(listOf("-4"), texts("x = -4"))
        assertEquals(listOf("3"), texts("a -3"))
    }

    @Test fun countsLinesInsideTemplatesAndComments() {
        val src = "/* a\nb */\nvar t = `x\ny`;\nvar n = 9;"
        assertEquals(listOf(5), PkLiterals.scan(src).map { it.line })
    }

    @Test fun coloursNeedSixOrEightDigits() {
        assertEquals(listOf("#aabbcc", "#80FFFFFF"), texts("a(\"#aabbcc\"); b('#80FFFFFF'); c(\"#abc\"); d(\"#aabbccd\"); e(\"#aabbccddee\")"))
    }

    @Test fun nothingIsScannedInBigSources() {
        assertEquals(0, PkLiterals.scan("1;".repeat(PkLiterals.MAX_SOURCE)).size)
    }

    @Test fun atCaretFindsTheLiteralUnderTheCursor() {
        val src = "var a = 12 + 345;"
        val l = PkLiterals.scan(src)
        assertEquals("12", PkLiterals.atCaret(l, src.indexOf("12") + 1)?.text)
        assertEquals("12", PkLiterals.atCaret(l, src.indexOf("12") + 2)?.text)
        assertEquals("345", PkLiterals.atCaret(l, src.indexOf("345"))?.text)
        assertNull(PkLiterals.atCaret(l, 1))
    }

    private fun bump(src: String, steps: Int, mult: Double = 1.0, pick: Int = 0): String? {
        val lit = PkLiterals.scan(src)[pick]
        return PkLiterals.bump(src, lit, steps, mult)
    }

    @Test fun stepsFollowTheSizeOfTheNumber() {
        assertEquals("25", bump("x = 24", 1))
        assertEquals("21", bump("x = 24", -3))
        assertEquals("260", bump("x = 250", 1))
        assertEquals("0.6", bump("x = 0.5", 1))
        assertEquals("0.54", bump("x = 0.55", -1))
        assertEquals("25.0", bump("x = 24.0", 1))
        assertEquals("1", bump("x = 0", 1))
        assertEquals("0.1", bump("x = 0.0", 1)?.let { it.take(3) })
    }

    @Test fun aSmallMultiplierAddsDecimalsAndALargeOneSkips() {
        assertEquals("24.1", bump("x = 24", 1, 0.1))
        assertEquals("34", bump("x = 24", 1, 10.0))
        assertEquals("0.51", bump("x = 0.5", 1, 0.1))
    }

    @Test fun signsAreHandled() {
        assertEquals("-1", bump("x = -3", 2))
        assertEquals("2", bump("x = -3", 5))
        // with a space the minus is a subtraction, so a negative number is fine: a - -6
        assertEquals("-6", bump("a - 3", -9))
        // glued to the minus it would turn into a decrement (a --6), so it stops at 0
        assertEquals("0", bump("a -3", -9))
        assertEquals("0", bump("x = -1", 1))
    }

    @Test fun coloursAndOddTextAreNotBumped() {
        assertNull(bump("c(\"#FF8800\")", 1))
        assertNull(PkLiterals.bump("x", PkLiteral(0, 1, "abc", 1, false), 1))
    }

    @Test fun replaceKeepsTheRestOfTheCode() {
        val src = "a(1);\nb(2);"
        val lit = PkLiterals.scan(src)[1]
        assertEquals("a(1);\nb(250);", PkLiterals.replace(src, lit, "250"))
    }

    @Test fun snippetKeepsTheLiteralInView() {
        val src = "    kb.glow(\"#FF8800\", 3);\nnext(9)"
        val lit = PkLiterals.scan(src)[1]
        val (text, from, to) = PkLiterals.snippet(src, lit)
        assertEquals("3", text.substring(from, to))
        assertTrue(text.startsWith("kb.glow"))
        val long = "var x = " + "a + ".repeat(40) + "42 + " + "b + ".repeat(40) + "1;"
        val l2 = PkLiterals.scan(long).first { it.text == "42" }
        val (t2, f2, e2) = PkLiterals.snippet(long, l2, 30)
        assertEquals("42", t2.substring(f2, e2))
        assertTrue(t2.length <= 32)
        assertTrue(t2.startsWith("…") && t2.endsWith("…"))
    }

    @Test fun coloursParseAndWriteBackTheSameWay() {
        assertEquals("#FF8800", PkColors.format(PkColors.parse("#FF8800")!!))
        assertEquals("#ff8800", PkColors.format(PkColors.parse("#ff8800")!!))
        assertEquals("#80FFFFFF", PkColors.format(PkColors.parse("#80FFFFFF")!!))
        val c = PkColors.parse("#80102030")!!
        assertEquals(listOf(0x80, 0x10, 0x20, 0x30), listOf(c.a, c.r, c.g, c.b))
        assertNull(PkColors.parse("#abc"))
        assertNull(PkColors.parse("#GGGGGG"))
    }

    @Test fun hsvRoundTripsAndKnowsTheBasics() {
        val red = PkColors.parse("#FF0000")!!
        assertEquals(listOf(0f, 1f, 1f), PkColors.toHsv(red).toList())
        val green = PkColors.toHsv(PkColors.parse("#00FF00")!!)
        assertEquals(120f, green[0], 0.01f)
        val blue = PkColors.toHsv(PkColors.parse("#0000FF")!!)
        assertEquals(240f, blue[0], 0.01f)
        for (hex in listOf("#FF8800", "#123456", "#FEDCBA", "#808080", "#000000", "#FFFFFF", "#10A0F0")) {
            val c = PkColors.parse(hex)!!
            val h = PkColors.toHsv(c)
            assertEquals(hex, PkColors.format(PkColors.fromHsv(h[0], h[1], h[2], c)))
        }
        val grey = PkColors.fromHsv(200f, 0f, 0.5f, red)
        assertEquals(listOf(128, 128, 128), listOf(grey.r, grey.g, grey.b))
    }

    @Test fun commitReplacesTheSelectionAndTheComposingText() {
        assertEquals(PkText("Hello, ", "", "world"), PkText("Hello, ", "", "world").commit(""))
        assertEquals(PkText("a-X", "", "c"), PkText("a-", "b", "c").commit("X"))
        val composing = PkText("go ", "", "").compose("fo")
        assertEquals(PkText("go fo", "", "", 2), composing)
        assertEquals(PkText("go foo", "", "", 0), composing.commit("foo"))
    }

    @Test fun editActsOnTheTextBeforeTheCursor() {
        assertEquals(PkText("abcd", "", "XY"), PkText("abc", "", "XY").edit { it + "d" })
        assertEquals(PkText("ab", "", "XY"), PkText("abc", "", "XY").edit { it.dropLast(1) })
        // a deletion with a selection removes only the selection
        assertEquals(PkText("abc", "", "XY"), PkText("abc", "mid", "XY").edit { it.dropLast(1) })
        // typing with a selection replaces it
        assertEquals(PkText("abcd", "", "XY"), PkText("abc", "mid", "XY").edit { it + "d" })
    }

    @Test fun backspaceAndDeleteForward() {
        assertEquals(PkText("ab", "", "XY"), PkText("abc", "", "XY").backspace())
        assertEquals(PkText("abc", "", "XY"), PkText("abc", "mid", "XY").backspace())
        assertEquals(PkText(), PkText().backspace())
        assertEquals(PkText("abc", "", "Y"), PkText("abc", "", "XY").deleteForward())
        assertEquals("", PkText("😀", "", "").backspace().before)
        assertEquals("one ", PkText("one two", "", "!").deleteWord().before)
        assertEquals("", PkText("one", "", "!").deleteWord().before)
    }

    @Test fun deleteSurroundingKeepsTheSelection() {
        val t = PkText("abc", "SEL", "xyz").deleteSurrounding(2, 1)
        assertEquals(PkText("a", "SEL", "yz"), t)
        assertEquals(PkText("abc", "SEL", "xyz"), PkText("abc", "SEL", "xyz").deleteSurrounding(-3, -3))
    }

    @Test fun selectAcceptsEitherOrderAndCutsToTheText() {
        val t = PkText("hello world", "", "")
        assertEquals(PkText("hello ", "world", ""), t.select(6, 11))
        assertEquals(PkText("hello ", "world", ""), t.select(11, 6))
        assertEquals(PkText("hello world", "", ""), t.select(40, 99))
        assertEquals(PkText("", "", "hello world"), t.select(-5, -1))
        assertEquals(6, t.select(6, 11).start)
        assertEquals(11, t.select(6, 11).end)
        assertEquals("hello world", t.select(3, 3).all)
    }

    @Test fun movingTheCursor() {
        val t = PkText("ab", "", "cd")
        assertEquals(PkText("a", "", "bcd"), t.moveBy(-1))
        assertEquals(PkText("abc", "", "d"), t.moveBy(1))
        assertEquals(PkText("", "", "abcd"), t.moveBy(-9))
        assertEquals(PkText("abcd", "", ""), t.moveBy(9))
        val sel = PkText("a", "bc", "d")
        assertEquals(PkText("a", "", "bcd"), sel.moveBy(-1))
        assertEquals(PkText("abc", "", "d"), sel.moveBy(1))
    }

    @Test fun lineMovesKeepTheColumn() {
        val text = "first line\nab\nthird line here"
        val atEnd = PkText(text, "", "").select(text.length - 4, text.length - 4)
        val up = atEnd.moveLine(-1)
        assertEquals("first line\nab", up.before)
        val up2 = up.moveLine(-1)
        assertEquals(2, up2.start)
        assertEquals(0, up2.moveLine(-1).moveLine(-1).start)
        val down = PkText("", "", text).select(4, 4).moveLine(1)
        assertEquals("first line\nab", down.before)
        assertEquals(text.length, PkText("", "", text).select(text.length - 1, text.length - 1).moveLine(1).start)
    }

    @Test fun homeAndEndStayOnTheLine() {
        val t = PkText("one\ntw", "", "o\nthree")
        assertEquals("one\n", t.home().before)
        assertEquals("one\ntwo", t.end().before)
        assertEquals("", PkText("", "", "x").home().before)
    }

    @Test fun wordRangeFindsTheWordUnderTheFinger() {
        val t = PkText("don't stop", "", "")
        assertEquals(Pair(0, 5), t.wordRange(2))
        assertEquals(Pair(0, 5), t.wordRange(5))
        assertEquals(Pair(6, 10), t.wordRange(8))
        assertNull(PkText("a  b", "", "").wordRange(2))
        assertNull(PkText().wordRange(0))
    }

    @Test fun composingTextIsReplacedThenFinished() {
        val a = PkText("hi ", "", "!").compose("th")
        val b = a.compose("the")
        assertEquals("hi the", b.before)
        assertEquals(3, b.composingLen)
        assertEquals(0, b.finishComposing().composingLen)
        assertEquals("hi the", b.finishComposing().before)
        val c = b.backspace()
        assertEquals("hi th", c.before)
        assertEquals(2, c.composingLen)
    }

    @Test fun limitAndSample() {
        assertEquals("cdef", PkText("abcdef", "", "x").limit(4).before)
        assertEquals("abc", PkText("abc", "", "x").limit(4).before)
        val s = PkText.sample()
        assertEquals(PkText.SAMPLE, s.all)
        assertEquals("The quick ", s.before)
        assertTrue(s.selected.isEmpty())
        assertFalse(s.isEmpty)
        assertNotNull(PkText.SAMPLE.lines().getOrNull(1))
    }

    @Test fun wordsAroundTheCursor() {
        assertEquals("fox's", PkWords.trailing("the fox's"))
        assertEquals("", PkWords.trailing("the fox "))
        assertEquals("abc1", PkWords.trailing("x abc1"))
    }
}
