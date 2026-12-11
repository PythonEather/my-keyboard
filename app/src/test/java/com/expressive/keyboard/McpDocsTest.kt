package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 12.1.0 beta 70, PocketLight MCP: docs/MCP.md is the text McpDocs.render builds from the tool list, and every tool has its doc text. */
class McpDocsTest {
    private val tools = McpToolbox(FakeCommands(), McpConsole(), object : StudioWriter {
        override fun allowed() = false
        override fun stored(project: String): String? = null
        override fun save(project: String, old: String, new: String) {}
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    }).tools

    @Test fun everyToolHasDocTextAndADescription() {
        for (t in tools) {
            assertTrue("${t.name} has no doc text", t.doc.isNotBlank())
            assertTrue("${t.name} has no description", t.description.isNotBlank())
        }
    }

    @Test fun theDocsFileMatchesTheToolList() {
        val file = listOf(File("../docs/MCP.md"), File("docs/MCP.md")).firstOrNull { it.exists() }
        assertTrue("docs/MCP.md is missing. Write McpDocs.render(tools) into it.", file != null)
        val onDisk = file!!.readText().replace("\r\n", "\n")
        val want = McpDocs.render(tools)
        if (onDisk != want) {
            val a = onDisk.split("\n")
            val b = want.split("\n")
            val i = (0 until minOf(a.size, b.size)).firstOrNull { a[it] != b[it] } ?: minOf(a.size, b.size)
            throw AssertionError(
                "docs/MCP.md is out of date with the tool list. First difference at line ${i + 1}:\n  file: ${a.getOrNull(i)}\n  code: ${b.getOrNull(i)}\n" +
                    "Write the text of McpDocs.render(tools) into docs/MCP.md (the PocketLight MCP tools are documented from the code)."
            )
        }
        assertEquals(want, onDisk)
    }

    @Test fun everyErrorCodeAToolCanThrowIsListed() {
        val listed = McpErrors.ALL.map { it.first }.toSet()
        val used = Regex("\"(E_[A-Z_]+)\"").findAll(File("src/main/java/com/expressive/keyboard/McpTools.kt").takeIf { it.exists() }?.readText() ?: "").map { it.groupValues[1] }.toSet()
        for (c in used) assertTrue("$c is used by a tool but not in McpErrors.ALL", c in listed)
    }
}
