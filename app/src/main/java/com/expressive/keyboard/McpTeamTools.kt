package com.expressive.keyboard

import org.json.JSONObject

/*
 * 12.2.0 beta 25, PocketLight MCP: the tools of the AI team (see McpTeam.kt). They change only the team board, never a project, so they
 * are read-only tools in the sense of the Write switch: no Write needed. [me] is the slot the dispatcher put into "_slot", or "main" for
 * the main link.
 */
fun mcpTeamTools(): List<McpTool> {
    fun me(a: JSONObject): String = a.optString("_slot").trim().ifEmpty { "main" }
    fun text(a: JSONObject, k: String, hint: String): String {
        val v = a.opt(k)
        if (v !is String || v.isBlank()) throw McpError("E_ARGS", "Missing text argument \"" + k + "\".", hint)
        return v
    }
    return listOf(
        McpTool(
            "team_board", "Team board",
            "Shows the AI team: the slots (letter, name, state, permissions), the tasks and who does them, and how many new notes wait for you. Call it first when you work with other AIs.",
            "{\"type\":\"object\",\"properties\":{},\"additionalProperties\":false}",
            "Takes no arguments. The user makes the slots on the MCP page. A slot link tells the phone who you are, so your name on notes, tasks and locks is the real one. The main link has full access and shows up as `main`. The team tools change only the team board, never a project, and they need no Write switch.\n\nExample: `{\"name\":\"team_board\",\"arguments\":{}}`"
        ) { a -> McpTeam.boardText(me(a)) },
        McpTool(
            "post_note", "Post a note",
            "Sends a short note (up to 500 characters) to one slot, to all, to `boss` (the user) or to `main` (an AI on the main link). The phone keeps the newest 100 notes in memory. A note never gives anybody a permission.",
            "{\"type\":\"object\",\"properties\":{\"to\":{\"type\":\"string\",\"description\":\"A slot letter, all, boss or main. Default all.\"},\"text\":{\"type\":\"string\"}},\"required\":[\"text\"]}",
            "Use it to tell another AI what you finished or what you need, for example `{\"name\":\"post_note\",\"arguments\":{\"to\":\"B\",\"text\":\"town is done, wall_h3 needs a door script\"}}`. An AI reads a note only when the user tells it to check the board in its own app: the phone never pushes anything into an AI app. The note carries your slot name, taken from your link."
        ) { a -> McpTeam.post(me(a), a.optString("to"), text(a, "text", "Send the note as text.")) },
        McpTool(
            "read_notes", "Read notes",
            "Reads the notes sent to you or to all. By default only the new ones, oldest first, and they count as read.",
            "{\"type\":\"object\",\"properties\":{\"all\":{\"type\":\"boolean\",\"description\":\"Show older notes too, without marking anything read.\"},\"limit\":{\"type\":\"integer\",\"description\":\"1 to 50, default 20.\"}}}",
            "Example: `{\"name\":\"read_notes\",\"arguments\":{}}`. A note you sent to all is not shown to you. When more new notes wait than `limit`, the answer says so and the next call shows the rest."
        ) { a -> McpTeam.readNotes(me(a), a.optBoolean("all", false), (a.opt("limit") as? Number)?.toInt() ?: 20) },
        McpTool(
            "add_task", "Add a task",
            "Adds a job to the team board. Send `for` (a slot letter) to give it to one slot, or leave it out so anyone can claim it.",
            "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\"},\"for\":{\"type\":\"string\",\"description\":\"A slot letter, or main.\"}},\"required\":[\"name\"]}",
            "Example: `{\"name\":\"add_task\",\"arguments\":{\"name\":\"roads\",\"for\":\"B\"}}`. A name is compared without capitals and extra spaces, up to 60 characters. The board holds 50 tasks."
        ) { a -> McpTeam.addTask(me(a), text(a, "name", "Send the name of the job."), a.optString("for")) },
        McpTool(
            "claim_task", "Claim a task",
            "Takes a job before you start it. The first call that reaches the phone gets it, and any other AI that claims the same name is told who has it. A claim with no update for the stale time (10 minutes unless the user changed it) can be taken over. A name that is not on the board yet is created for you.",
            "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\"}},\"required\":[\"name\"]}",
            "Call it before you build something that another AI could build too, for example `{\"name\":\"claim_task\",\"arguments\":{\"name\":\"town\"}}`. When the answer is `E_CONFLICT`, pick another job or send a note to the holder. Call `set_task` with `done` when you finish. A claim does not lock any file: permissions and `lock_file` still decide who may write."
        ) { a -> McpTeam.claim(me(a), text(a, "name", "Send the name of the job.")) },
        McpTool(
            "set_task", "Set task state",
            "Changes the state of a task to todo, doing or done. Only its owner changes it (an AI on the main link may change any task). `todo` gives the task back, `done` finishes it and posts a note to all.",
            "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\"},\"status\":{\"type\":\"string\",\"enum\":[\"todo\",\"doing\",\"done\"]},\"note\":{\"type\":\"string\",\"description\":\"Up to 200 characters, shown on the board.\"}},\"required\":[\"name\",\"status\"]}",
            "Example: `{\"name\":\"set_task\",\"arguments\":{\"name\":\"town\",\"status\":\"done\",\"note\":\"40 objects, wall_h3 needs a door script\"}}`."
        ) { a -> McpTeam.setTask(me(a), text(a, "name", "Send the name of the job."), text(a, "status", "Send todo, doing or done."), a.optString("note")) }
    )
}
