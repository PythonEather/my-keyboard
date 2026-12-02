package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EmojiPackManifestTest {
    @Test
    fun readsOnlyTheLinesOfOneStyle() {
        val text = "noto/0.webp 100\nnoto/index.txt 3781\nblob/0.webp 200\n"
        assertEquals(listOf("0.webp" to 100L, "index.txt" to 3781L), EmojiPackManifest.parse(text, "noto"))
        assertEquals(listOf("0.webp" to 200L), EmojiPackManifest.parse(text, "blob"))
        assertTrue(EmojiPackManifest.parse(text, "openmoji").isEmpty())
    }

    @Test
    fun skipsBrokenAndDangerousLines() {
        val text = "noto/../x.webp 5\nnoto/a/b.webp 5\nnoto/c.webp\nnoto/d.webp abc\nnoto/e.webp 0\n\nnoto/ok.webp 7\nnoto/ 9\n"
        assertEquals(listOf("ok.webp" to 7L), EmojiPackManifest.parse(text, "noto"))
    }

    @Test
    fun aStyleNameIsNotMatchedByItsPrefix() {
        assertTrue(EmojiPackManifest.parse("notoX/0.webp 5\n", "noto").isEmpty())
    }

    /** The real manifest in the repository lists every file of every pack, with the size on disk, and index.txt is in each. */
    @Test
    fun theManifestInTheRepositoryMatchesTheFiles() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "emoji-packs") }.firstOrNull { it.isDirectory } ?: return
        val text = File(root, "manifest.txt").readText()
        for (style in listOf("noto", "blob", "openmoji")) {
            val files = EmojiPackManifest.parse(text, style)
            assertTrue("$style has index.txt", files.any { it.first == "index.txt" })
            val onDisk = File(root, style).listFiles().orEmpty().map { it.name }.toSet()
            assertEquals("$style file list", onDisk, files.map { it.first }.toSet())
            for ((name, size) in files) assertEquals("$style/$name size", size, File(File(root, style), name).length())
        }
    }
}
