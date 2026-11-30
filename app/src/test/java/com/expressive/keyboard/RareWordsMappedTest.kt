package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random

/** The rare-word dictionary read straight from its cache file (memory-mapped) must answer exactly like the one built in memory. */
class RareWordsMappedTest {
    private fun words(): List<Pair<String, Int>> {
        val rnd = Random(7)
        val alphabet = "abcdefghijklmnopqrstuvwxyzабвгдеёжзийклмнопрстуфхцчшщъыьэюя-'"
        val seen = LinkedHashSet<String>()
        while (seen.size < 4000) {
            val len = 2 + rnd.nextInt(9)
            seen.add(String(CharArray(len) { alphabet[rnd.nextInt(alphabet.length)] }))
        }
        return seen.mapIndexed { i, w -> w to i }
    }

    private fun tmp(): File = File.createTempFile("rare", ".bin").also { it.deleteOnExit() }

    @Test
    fun mappedAndBuiltDictionariesAnswerTheSame() {
        val entries = words()
        val built = RareWords(entries, 1000)
        val f = tmp()
        built.save(f)
        val mapped = RareWords.load(f, 1000)
        assertNotNull(mapped)
        assertEquals(built.size, mapped!!.size)
        for ((w, _) in entries) assertEquals(w, built.rankOf(w), mapped.rankOf(w))
        for (w in listOf("zzzzzzzzzzzz", "ёёёё", "", "q-q-q")) assertEquals(w, built.rankOf(w), mapped.rankOf(w))
        for (p in listOf("a", "ab", "по", "про", "ё", "zz", "-", "abc")) {
            assertEquals(p, built.completions(p, 6), mapped.completions(p, 6))
        }
    }

    @Test
    fun aCutOffOrForeignFileIsRebuiltNotRead() {
        val built = RareWords(words(), 0)
        val f = tmp()
        built.save(f)
        val bytes = f.readBytes()
        val cut = tmp().also { it.writeBytes(bytes.copyOf(bytes.size / 2)) }
        assertNull(RareWords.load(cut, 0))
        val junk = tmp().also { it.writeBytes(ByteArray(64) { 9 }) }
        assertNull(RareWords.load(junk, 0))
        assertNull(RareWords.load(File(f.parentFile, "does-not-exist.bin"), 0))
        assertTrue(RareWords.load(f, 0) != null)
    }

    @Test
    fun aMappedDictionaryKeepsWorkingAfterItsFileIsDeleted() {
        val entries = words()
        val f = tmp()
        RareWords(entries, 0).save(f)
        val mapped = RareWords.load(f, 0)!!
        f.delete()
        assertEquals(entries[10].second, mapped.rankOf(entries[10].first))
    }
}
