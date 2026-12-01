package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Random

/** TypingScan must give the same answers as the regexes it replaced (they are written out here, as they were in KeyboardService). */
class TypingScanTest {
    private val tail = Regex("(\\S+\\s*|\\s+)$")
    private val word = Regex("([\\p{L}\\p{M}'’-]+)\\s+$")

    @Test
    fun tailTokenIsTheLastWordWithItsSpaces() {
        assertEquals(3, TypingScan.tailTokenLength("hello bar"))
        assertEquals(5, TypingScan.tailTokenLength("hello bar  "))
        assertEquals(4, TypingScan.tailTokenLength("a foo\n"))
        assertEquals(4, TypingScan.tailTokenLength("a   "))
        assertEquals(0, TypingScan.tailTokenLength(""))
        assertEquals(2, TypingScan.tailTokenLength("abc", 2))
    }

    @Test
    fun wordBeforeSpacesFindsThePreviousWord() {
        assertEquals("hello", TypingScan.wordBeforeSpaces("say hello "))
        assertEquals("it’s", TypingScan.wordBeforeSpaces("it’s  "))
        assertEquals("привет", TypingScan.wordBeforeSpaces("а привет\t"))
        assertEquals("", TypingScan.wordBeforeSpaces("hello"))
        assertEquals("", TypingScan.wordBeforeSpaces("hello, "))
        assertEquals("", TypingScan.wordBeforeSpaces("   "))
        assertEquals("one", TypingScan.wordBeforeSpaces("one two", 4))
    }

    @Test
    fun oddLineEndsGiveTheSameAnswerAsTheOldRegex() {
        for (end in listOf("\u0085", "\u2028", "\u2029")) {
            for (text in listOf("ab $end", "ab$end", " $end", "ab  $end", "$end")) {
                assertEquals(text, tail.find(text)?.value?.length ?: 0, TypingScan.tailTokenLength(text))
                assertEquals(text, word.find(text)?.groupValues?.get(1).orEmpty(), TypingScan.wordBeforeSpaces(text))
            }
        }
    }

    @Test
    fun randomTextsGiveTheSameAnswersAsTheOldRegexes() {
        val alphabet = listOf(
            "a", "B", "я", "é", "\u0301", "'", "’", "-", "1", ".", "!", " ", " ", "\t", "\n", "\r", "\u000B", "\u000C",
            "\u00A0", "\u2003", "\u0085", "\u2028", "\u2029", "😀", "\uD83D", "\uDE00", "中", "_"
        )
        val rnd = Random(7)
        repeat(60_000) {
            val sb = StringBuilder()
            repeat(rnd.nextInt(14)) { sb.append(alphabet[rnd.nextInt(alphabet.size)]) }
            val s = sb.toString()
            val end = if (s.isEmpty()) 0 else rnd.nextInt(s.length + 1)
            val sub = s.substring(0, end)
            assertEquals(s, tail.find(sub)?.value?.length ?: 0, TypingScan.tailTokenLength(s, end))
            assertEquals(s, word.find(sub)?.groupValues?.get(1).orEmpty(), TypingScan.wordBeforeSpaces(s, end))
        }
    }

    @Test
    fun aLongTextIsScannedFromTheEnd() {
        val long = "x".repeat(300_000) + " y" + " ".repeat(3)
        assertEquals(5, TypingScan.tailTokenLength(long))
        assertEquals("", TypingScan.wordBeforeSpaces("x".repeat(300_000)))
    }
}
