package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** beta 89: the Bangla phonetic composer (Avro-style typing). Pure Kotlin, no Android needed. */
class AvroTest {
    private fun check(vararg pairs: Pair<String, String>) {
        for ((typed, bangla) in pairs) assertEquals("typing $typed", bangla, Avro.compose(typed))
    }

    @Test
    fun vowelsAndSigns() = check(
        "ami" to "আমি", "tumi" to "তুমি", "amar" to "আমার", "tOmar" to "তোমার", "ek" to "এক",
        "o" to "অ", "ao" to "আও", "boi" to "বই", "bou" to "বউ", "bol" to "বল", "OI" to "ঐ"
    )

    @Test
    fun consonantsAndAnusvara() = check(
        "bangla" to "বাংলা", "bangladesh" to "বাংলাদেশ", "Bangla" to "বাংলা", "dhaka" to "ধাকা"
    )

    @Test
    fun conjunctsAndPhalas() = check(
        "prem" to "প্রেম", "kroma" to "ক্রমা", "bondhu" to "বন্ধু", "biggan" to "বিজ্ঞান", "shikkha" to "শিক্ষা",
        "bzakoroN" to "ব্যাকরণ", "swadhIn" to "স্বাধীন", "ShTho" to "ষ্ঠ"
    )

    @Test
    fun rephBeforeAConsonant() = check("kormo" to "কর্ম", "dhormo" to "ধর্ম", "bhalObasi" to "ভালোবাসি")

    @Test
    fun otherCharactersPassThrough() = check("ৎ" to "ৎ", "ami১" to "আমি১", "" to "")

    @Test
    fun everyPrefixComposesWithoutError() {
        // the keyboard re-composes after each Backspace, so every prefix of a word must work
        for (word in listOf("bhalObasi", "shikkha", "bangladesh", "NGj", "Rhk", "rrikt")) {
            for (n in 0..word.length) Avro.compose(word.substring(0, n))
        }
    }
}
