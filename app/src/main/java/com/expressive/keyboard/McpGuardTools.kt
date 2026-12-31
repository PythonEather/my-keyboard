package com.expressive.keyboard

import org.json.JSONObject

/* 12.2.1 beta 46: workspace, merge request and job tools. None of them reads Pocket Guard. No Android classes. */
internal object McpGuard {
    fun tools(w: StudioWriter): List<McpTool> {
        fun desk() = w.desk ?: throw McpError("E_UNAVAILABLE", "Workspaces are not available here.", "Update the app.")
        fun writable() {
            if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
        }
        fun project(a: JSONObject): Pair<String, String> {
            val id = a.optString("project")
            val now = w.current(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with that id.", "Call list_projects for the ids.")
            return id to now
        }
        return listOf(
        McpTool(
            "workspace_status", "AI workspace of a project",
            "Says whether the project has a workspace, whether the installed project changed since, which requests wait for the user and which helper scripts are kept.",
            """{"type":"object","properties":{"project":{"type":"string"}},"required":["project"]}""",
            "Call it before you change a project. Your changes go into a workspace copy. play_project and the game itself run the installed version until the user presses Merge. While the user has Test open on your version, play_project, game_screenshot and read_log with this project id work on that version.",
            readOnly = true
        ) { a ->
            val (id, now) = project(a)
            val d = desk()
            val out = StringBuilder()
            out.append(if (d.has(id)) "Workspace: open. You read and write the copy." else "Workspace: none yet. The first change makes one.")
            if (d.has(id) && d.changedSince(id, now)) out.append("\nThe installed project changed after the workspace was made. A merge would overwrite that change.")
            if (d.pending(id, Workspaces.MERGE) != null) out.append("\nA merge request is waiting for the user.")
            if (d.pending(id, Workspaces.RESTORE) != null) out.append("\nA restore request is waiting for the user.")
            val scripts = d.tools(id)
            out.append("\nHelper scripts: ").append(if (scripts.isEmpty()) "none" else scripts.joinToString()).toString()
        },
        McpTool(
            "workspace_tools", "Read helper scripts",
            "Lists the helper scripts kept in a workspace, or shows one.",
            """{"type":"object","properties":{"project":{"type":"string"},"name":{"type":"string"}},"required":["project"]}""",
            "Without name it lists them. A script such as tank.py was left by an AI for the next one. PocketLight does not run it: run it on your own machine.",
            readOnly = true
        ) { a ->
            val (id, _) = project(a)
            val d = desk()
            val name = a.optString("name")
            if (name.isBlank()) d.tools(id).joinToString("\n").ifEmpty { "No helper scripts." }
            else d.tool(id, name) ?: throw McpError("E_NOT_FOUND", "No helper script of that name.", "Call workspace_tools without name.")
        },
        McpTool(
            "workspace_tool_save", "Keep a helper script",
            "Saves a helper script (for example tank.py) in the workspace for other AIs. It is never part of the game. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"name":{"type":"string"},"text":{"type":"string"}},"required":["project","name","text"]}""",
            "Helper scripts stay after a merge or after the workspace is thrown away.",
            readOnly = false
        ) { a ->
            writable()
            val (id, _) = project(a)
            desk().saveTool(id, a.optString("name"), a.optString("text"))?.let { throw McpError("E_ARGS", it, "Nothing was saved.") }
            "Kept " + a.optString("name") + "."
        },
        McpTool(
            "request_merge", "Ask the user to merge",
            "Asks the user to merge the workspace into the installed project. Only the user can merge. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"message":{"type":"string"},"agent":{"type":"string"}},"required":["project","message"]}""",
            "Call it when your work is finished and checked. In message say what changed. Only one merge request can wait at a time.",
            readOnly = false
        ) { a ->
            writable()
            val (id, _) = project(a)
            val d = desk()
            if (!d.has(id)) throw McpError("E_ARGS", "There is no workspace to merge.", "Change something first.")
            if (!d.ask(id, Workspaces.MERGE, a.optString("message"), a.optString("agent"))) "A merge request is already waiting. Wait for the user."
            else {
                w.notice(id, "A new version of " + id + " is waiting for you to merge")
                "Asked. The user decides on the AI (MCP) page."
            }
        },
        McpTool(
            "request_restore", "Ask the user to restore",
            "Asks the user to bring back an older version from Pocket Guard. No AI can read or restore it. No answer means no. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"reason":{"type":"string"},"agent":{"type":"string"}},"required":["project","reason"]}""",
            "Say why in reason. Only one restore request can wait at a time.",
            readOnly = false
        ) { a ->
            writable()
            val (id, _) = project(a)
            if (!desk().ask(id, Workspaces.RESTORE, a.optString("reason"), a.optString("agent"))) "A restore request is already waiting. No answer means no."
            else {
                w.notice(id, "An AI asks to restore an older version of " + id)
                "Asked. The user decides on the AI (MCP) page. No answer means no."
            }
        },
        McpTool(
            "job_status", "State of the last changes",
            "Shows the change that is running now and the last ten changes.",
            """{"type":"object","properties":{}}""",
            "After a timeout call it before you send the same change again.",
            readOnly = true
        ) { _ -> McpGate.summary() }
        )
    }
}
