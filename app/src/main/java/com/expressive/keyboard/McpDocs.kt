package com.expressive.keyboard

/*
 * 12.1.0 beta 70, PocketLight MCP: docs/MCP.md is built from the tool list.
 *
 * [render] writes the whole file from the tools themselves (name, description, schema, doc text) and the error codes, so the file cannot
 * disagree with the code. McpDocsTest compares the committed docs/MCP.md with [render] and fails when they differ, and fails when a tool has
 * no doc text. To change the docs, change the tool, then write the new text of [render] into docs/MCP.md (the failing test prints a diff hint).
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
object McpDocs {
    fun render(tools: List<McpTool>): String {
        val sb = StringBuilder()
        sb.append("# PocketLight MCP\n\n")
        sb.append("This file is generated from the tool list in the app (`McpTools.kt`, `McpDocs.render`). A test fails when it is out of date or a tool has no doc text. Do not edit it by hand.\n\n")
        sb.append("MCP (Model Context Protocol) lets an AI assistant call tools on your phone. PocketLight's MCP server runs inside Expressive Keyboard Pro, shows every call in its own console, and starts switched off.\n\n")
        sb.append("## How it works\n\n")
        sb.append("- The phone is the server. The AI app is the client.\n")
        sb.append("- PocketLight makes the token. Anyone who has the token has the same access as you, so treat the link like a password. **New token** on the MCP page kills the old link at once.\n")
        sb.append("- Local address: `http://127.0.0.1:<port>/<token>/mcp` (the port is shown on the MCP page; it starts at 8765). It listens on the IPv4 loopback `127.0.0.1` only, so only an app on the same phone can reach it; the name `localhost` can point at IPv6 and is not guaranteed to work, so use `127.0.0.1`. The MCP page runs a self-check after a start (it connects to its own address) and shows the result. The same address with `Authorization: Bearer <token>` and the path `/mcp` also works.\n")
        sb.append("- One JSON-RPC request per POST, one JSON answer. Methods: `initialize`, `ping`, `tools/list`, `tools/call`. Protocol versions ${McpDispatcher.SUPPORTED.joinToString(", ") { "`$it`" }}.\n")
        sb.append("- A wrong token gets 401. After ${McpThrottle.LIMIT} wrong tokens in a minute every request gets 429 for the rest of the minute.\n")
        sb.append("- Tools that change a project work only while **Write** is on (MCP page, off by default). The public link goes through the PocketLight relay.\n")
        sb.append("- Team slots: the user can make up to 4 slots on the MCP page (A to D). Each slot has its own link, `/<slot token>/mcp`, and its own token. The first call on a slot is a request that the user accepts or rejects. A slot holds permissions: **scripts**, **scenes**, **assets** and **play**, and each permission belongs to one slot at a time. A slot sees only the tools its permissions allow, a refused call answers `E_DENIED`, and the slot's name goes on its notes, tasks and file locks. The main link is not a slot and keeps full access. The team tools (`team_board`, `post_note`, `read_notes`, `add_task`, `claim_task`, `set_task`) change only the team board, never a project, and need no Write switch.\n")
        sb.append("- Permissions: **scripts** is for `.lua`, `.js` and `plugin.json` files, `set_controls` and the PocketKey mod tools `write_mod` and `edit_mod`. **scenes** is for other text files (scene, map, entity, terrain), `edit_object`, `add_object`, `move_objects`, `remove_objects`, `make_terrain`, `import_heightmap`, `edit_terrain`, `reset_dug_terrain`, `nav_setup`, `nav_draw`, `nav_bake` and the tools that set the texture or shader of an object or a material slot. **assets** is for `.frag`, `.vert`, `.glsl`, `.mesh.json` and `.sfx.json` files and for `import_model`, `mesh_edit`, `make_texture`, `generate_texture`, `stamp_texture`, `write_shader_graph`, `make_sfx`, `edit_sound`, `remix_sound`, `import_sound`, `voice_line`, `voice_feedback`, `voice_clear` and `import_texture`. `move_file` and `delete_file` need the permission of their file, and sounds, pictures and models (`.wav`, `.ogg`, `.mp3`, `.m4a`, `.png`, `.jpg`, `.jpeg`, `.webp`, `.glb` and `.bin`) count as assets. **play** is for `play_project`, `stop_project`, `set_enabled`, `undo`, `run_mod`, `restore_mod` and `export_apk`. `lock_file` needs the permission of its file, `unlock_file` and `file_locks` are open, and reading is open to every slot.\n\n")
        sb.append("Test from Termux:\n\n```\n")
        sb.append("curl -s -X POST http://127.0.0.1:8765/<token>/mcp \\\n")
        sb.append("  -H 'Content-Type: application/json' \\\n")
        sb.append("  -d '{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}'\n")
        sb.append("```\n\n")
        sb.append("## Tools\n\n")
        sb.append("| Tool | What it does |\n|---|---|\n")
        for (t in tools) sb.append("| `").append(t.name).append("` | ").append(t.title).append(if (t.readOnly) " (read-only)" else " (changes a project)").append(" |\n")
        sb.append("\n")
        for (t in tools) {
            sb.append("### `").append(t.name).append("`\n\n")
            sb.append(t.description).append("\n\n")
            sb.append(t.doc).append("\n\n")
            sb.append("Arguments (JSON schema):\n\n```json\n").append(pretty(t.schema)).append("\n```\n\n")
        }
        sb.append("## Errors\n\n")
        sb.append("A tool that fails still answers normally: the result has `isError: true` and its text starts with an error code, then the message, then a hint. A call to a tool that does not exist is a JSON-RPC error (`-32602`); a method that does not exist is `-32601`; a body that is not JSON is `-32700`.\n\n")
        sb.append("| Code | Meaning |\n|---|---|\n")
        for ((code, meaning) in McpErrors.ALL) sb.append("| `").append(code).append("` | ").append(meaning).append(" |\n")
        sb.append("\n## The console\n\n")
        sb.append("Every call is one entry on the MCP page: time, tool, what was asked, what came back, milliseconds, and for a failure the code and the hint. **Copy console** puts all of it on the clipboard. The newest 300 entries are kept in memory only, and the token is never in them. An AI can read the same console with `read_console`.\n")
        return sb.toString()
    }

    /**
     * The schema text with line breaks and two-space indents, in the order it was written (org.json would reorder the keys, and the
     * test must give the same text on every JVM, so this works on the text itself).
     */
    fun pretty(json: String): String {
        val sb = StringBuilder()
        var depth = 0
        var inString = false
        var escaped = false
        fun newline() { sb.append('\n'); repeat(depth) { sb.append("  ") } }
        for (c in json) {
            if (inString) {
                sb.append(c)
                if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') inString = false
                continue
            }
            when (c) {
                '"' -> { inString = true; sb.append(c) }
                '{', '[' -> { sb.append(c); depth++; newline() }
                '}', ']' -> { depth--; newline(); sb.append(c) }
                ',' -> { sb.append(c); newline() }
                ':' -> sb.append(": ")
                ' ', '\n', '\t', '\r' -> {}
                else -> sb.append(c)
            }
        }
        return sb.toString().replace(Regex("\\{\\s*\\}"), "{}").replace(Regex("\\[\\s*\\]"), "[]")
    }
}
