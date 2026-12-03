package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 12.1.0 alpha 19: the word-pair model kept in buffers and saved to a file that is mapped back. Nothing here needs a phone. */
class BigramModelTest {
    private val small = listOf("a b/4 c/6", "b c/5", "c a/7 b/9 d/9", "я тебя/3 его/8", "ё ж/2")

    private fun temp(name: String): File = File.createTempFile(name, ".bgm").also { it.deleteOnExit() }

    @Test
    fun smallModelAnswersLikeTheFileSays() {
        val m = BigramModel(small)
        assertTrue(m.known("a"))
        assertFalse(m.known("zzz"))
        assertEquals(listOf("b", "c"), m.next("a"))
        assertEquals(listOf("a", "b", "d"), m.next("c"))
        assertEquals(2.0f, m.cost("a", "b"), 0.0001f)
        assertEquals(3.0f, m.cost("a", "c"), 0.0001f)
        assertEquals(-1f, m.cost("a", "d"), 0.0001f)
        assertEquals(-1f, m.cost("nobody", "b"), 0.0001f)
        assertEquals(1.5f, m.cost("я", "тебя"), 0.0001f)
        assertEquals(listOf("тебя", "его"), m.next("я"))
        assertEquals(emptyList<String>(), m.next("d"))
    }

    @Test
    fun counts() {
        val m = BigramModel(small)
        assertEquals(5, m.rowCount)
        assertEquals(9, m.pairCount)
        assertTrue(m.wordCount >= 9)
    }

    @Test
    fun savedModelAnswersTheSame() {
        val m = BigramModel(small)
        val f = temp("small")
        m.save(f)
        val back = BigramModel.load(f)
        assertNotNull(back)
        back!!
        assertEquals(m.wordCount, back.wordCount)
        assertEquals(m.rowCount, back.rowCount)
        assertEquals(m.pairCount, back.pairCount)
        for (p in listOf("a", "b", "c", "я", "ё", "zzz", "d")) {
            assertEquals(m.known(p), back.known(p))
            assertEquals(m.next(p), back.next(p))
            for (w in listOf("a", "b", "c", "d", "тебя", "его", "ж", "nope")) assertEquals(m.cost(p, w), back.cost(p, w), 0f)
        }
    }

    @Test
    fun aCutOffOrForeignFileIsRefused() {
        val m = BigramModel(small)
        val f = temp("cut")
        m.save(f)
        val bytes = f.readBytes()
        for (keep in listOf(0, 10, 23, 24, bytes.size / 2, bytes.size - 1)) {
            val g = temp("cutpart")
            g.writeBytes(bytes.copyOf(keep))
            assertNull("kept $keep of ${bytes.size}", BigramModel.load(g))
        }
        val longer = temp("longer")
        longer.writeBytes(bytes + byteArrayOf(1, 2, 3, 4))
        assertNull(BigramModel.load(longer))
        val wrong = temp("wrong")
        wrong.writeBytes(bytes.copyOf().also { it[0] = 0 })
        assertNull(BigramModel.load(wrong))
        val other = temp("other")
        other.writeText("not a word list at all, just some text that is longer than a header")
        assertNull(BigramModel.load(other))
        assertNull(BigramModel.load(File("/no/such/file.bgm")))
    }

    @Test
    fun emptyModelWorks() {
        val m = BigramModel(emptyList())
        assertFalse(m.known("a"))
        assertEquals(-1f, m.cost("a", "b"), 0f)
        val f = temp("empty")
        m.save(f)
        val back = BigramModel.load(f)
        assertNotNull(back)
        assertFalse(back!!.known("a"))
    }

    private fun dictLines(name: String): List<String>? = File("src/main/assets/dict/$name").takeIf { it.exists() }?.readLines()

    /** The real English and Russian pairs: the new model, built from text and read back from a file, gives the answers of the old one. */
    private fun sameAsTheOldModel(name: String, trigrams: Boolean) {
        val raw = dictLines(name) ?: return // a checkout without the dictionaries has nothing to compare
        val lines = if (!trigrams) raw else raw.mapNotNull { l -> val a = l.indexOf(' '); if (a <= 0) null else l.substring(0, a) + "|" + l.substring(a + 1) }
        val old = ReferenceBigramModel(lines)
        val fresh = BigramModel(lines)
        val f = temp(name)
        fresh.save(f)
        val mapped = BigramModel.load(f)
        assertNotNull(mapped)
        val models = listOf(fresh, mapped!!)
        var checked = 0
        var pairs = 0
        for ((n, l) in lines.withIndex()) {
            if (n % 7 != 0) continue
            val parts = l.split(' ')
            if (parts.size < 2) continue
            val prev = parts[0]
            val expectedNext = old.next(prev)
            for (m in models) {
                assertEquals("known($prev)", old.known(prev), m.known(prev))
                assertEquals("next($prev)", expectedNext, m.next(prev))
            }
            for (i in 1 until parts.size) {
                val w = parts[i].substringBefore('/')
                for (m in models) assertEquals("cost($prev, $w)", old.cost(prev, w), m.cost(prev, w), 0f)
                pairs++
            }
            for (m in models) {
                assertEquals(old.cost(prev, "qqqq-not-a-word"), m.cost(prev, "qqqq-not-a-word"), 0f)
                assertEquals(old.known(prev + "x"), m.known(prev + "x"))
            }
            checked++
        }
        assertTrue("checked $checked rows of $name", checked > 100)
        assertTrue(pairs > 100)
        assertEquals(old.known("zzzzzzzz"), mapped.known("zzzzzzzz"))
    }

    @Test fun englishPairsMatchTheOldModel() = sameAsTheOldModel("en_bi.txt", trigrams = false)
    @Test fun russianPairsMatchTheOldModel() = sameAsTheOldModel("ru_bi.txt", trigrams = false)
}
