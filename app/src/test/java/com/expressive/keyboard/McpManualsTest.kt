package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 12.2.0 beta 28: read_docs, and the copies of the manuals that are built into the app. */
class McpManualsTest {
    private val text = "# Top\n\nintro\n\n## Physics\n\nkb.physics uses Jolt.\n\n```\n# not a heading\n```\n\n## Sound\n\nbeep\n"

    private val source = object : McpDocSource {
        override fun names() = listOf("plugins")
        override fun read(name: String) = if (name == "plugins") text else null
    }

    private fun find(path: String): File = listOf(File(path), File("../$path")).first { it.exists() }

    @Test fun headingsAreFoundAndCodeFencesAreSkipped() {
        assertEquals(listOf("Top", "Physics", "Sound"), McpManuals.sections(text).map { it.title })
    }

    @Test fun oneSectionIsReturnedByAWordOfItsHeading() {
        val out = McpManuals.section("plugins", text, "phys", 0)
        assertTrue(out, out.contains("uses Jolt"))
        assertTrue(out, !out.contains("beep"))
    }

    @Test fun searchNamesTheSection() {
        val out = McpManuals.search(source, null, "jolt")
        assertTrue(out, out.contains("Physics"))
    }

    @Test fun theCopiesInTheAppEqualTheOriginals() {
        val originals = mapOf("PLUGINS.md" to "PLUGINS.md", "RENDERING.md" to "docs/RENDERING.md", "POCKETLIGHT.md" to "docs/POCKETLIGHT.md")
        assertEquals(McpManuals.FILES.values.toSet(), originals.keys)
        for ((copy, original) in originals) {
            val asset = listOf(File("src/main/assets/docs/$copy"), File("app/src/main/assets/docs/$copy")).first { it.exists() }
            assertEquals("copy $original to app/src/main/assets/docs/$copy", find(original).readText(), asset.readText())
        }
    }
}
