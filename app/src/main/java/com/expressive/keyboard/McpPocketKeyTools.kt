package com.expressive.keyboard

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/*
 * 12.2.0 beta 19, PocketKey MCP: the tools an AI assistant uses to work on PocketKey mods (the QuickJS mods of the PocketKey editor).
 *
 *  - list_mods, read_mod, mod_log, mod_versions, pocketkey_kit only read. write_mod, edit_mod, restore_mod and run_mod need the Write switch.
 *  - They sit in the same MCP server, behind the same link and token, as every other tool. Nothing new to connect.
 *  - Saving goes through the same fast path as the editor's Run button (only this one mod restarts, the others stay), keeps the old script as a
 *    version (the Versions list of the editor), and answers with the mod's own log lines so the AI sees errors at once.
 *  - A mod that is open in the PocketKey editor with unsaved changes is never overwritten: the write tools answer E_BUSY. When the editor is open
 *    without unsaved changes it shows the new script by itself.
 *  - plugin.json (the permissions) cannot be changed over MCP; a script that needs a permission the mod lacks gets a warning in the answer.
 *
 * No Android classes here, so it is unit-tested on a plain JVM. [AndroidPocketKeyMods] (McpPocketKeyRuntime.kt) is the real [PocketKeyMods].
 */
interface PocketKeyMods {
    class Mod(val id: String, val name: String, val enabled: Boolean, val bytes: Int, val permissions: List<String>, val versions: Int, val draft: Boolean)

    /** A saved version of a mod: [time] (milliseconds since 1970) is also its number for restore_mod. */
    class Version(val time: Long, val bytes: Long)

    fun mods(): List<Mod>

    /** The installed script of the mod (without the optional @plugin header comment), or null when there is no such mod. */
    fun source(id: String): String?

    /** True when the mod is open in the PocketKey editor with changes that are not run yet. */
    fun editorHasUnsavedChanges(id: String): Boolean

    /** The permissions [body] clearly needs and the mod does not have, for example "read_text". */
    fun missingPermissions(id: String, body: String): List<String>

    /** Keeps the old script as a version, puts [body] in (only this mod restarts) and clears the mod's log. Throws [McpError]. */
    fun install(id: String, body: String)

    /** Restarts the mod with its installed script and clears its log. Throws [McpError] (for example E_UNAVAILABLE when the mod is off). */
    fun restart(id: String)

    /** The log of the mod as lines, oldest first, or null when there is no such mod. */
    fun log(id: String): List<String>?

    /** The saved versions of the mod, newest first, or null when there is no such mod. */
    fun versions(id: String): List<Version>?

    /** The script of one saved version, or null. */
    fun versionText(id: String, time: Long): String?
}

/** Used where there is no phone (tests of other tools): there are no mods. */
object NoPocketKeyMods : PocketKeyMods {
    override fun mods(): List<PocketKeyMods.Mod> = emptyList()
    override fun source(id: String): String? = null
    override fun editorHasUnsavedChanges(id: String) = false
    override fun missingPermissions(id: String, body: String): List<String> = emptyList()
    override fun install(id: String, body: String) { throw McpError("E_UNAVAILABLE", "This phone cannot change PocketKey mods from here.", "Update the app.") }
    override fun restart(id: String) { throw McpError("E_UNAVAILABLE", "This phone cannot run PocketKey mods from here.", "Update the app.") }
    override fun log(id: String): List<String>? = null
    override fun versions(id: String): List<PocketKeyMods.Version>? = null
    override fun versionText(id: String, time: Long): String? = null
}

internal object McpPocketKey {
    /** The longest script text one read_mod call answers with; longer scripts are read in line ranges. */
    const val MAX_READ = 60_000

    /** The longest script write_mod accepts. */
    const val MAX_WRITE = 400_000

    const val MAX_LOG = 300

    fun time(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms)) + " UTC"

    private fun text(a: JSONObject, key: String): String {
        if (!a.has(key) || a.isNull(key)) throw McpError("E_ARGS", "Missing argument \"$key\".", "Add \"$key\" (a string) to the arguments.")
        val v = a.get(key)
        if (v !is String) throw McpError("E_ARGS", "Argument \"$key\" must be a string.", "Send \"$key\" as text.")
        return v
    }

    private fun whole(a: JSONObject, key: String, def: Int, min: Int, max: Int): Int {
        if (!a.has(key) || a.isNull(key)) return def
        val v = a.get(key)
        val n = when (v) {
            is Int -> v.toLong()
            is Long -> v
            is Double -> if (v == Math.rint(v)) v.toLong() else null
            else -> null
        } ?: throw McpError("E_ARGS", "Argument \"$key\" must be a whole number.", "Send \"$key\" as a number such as $def.")
        if (n < min || n > max) throw McpError("E_ARGS", "Argument \"$key\" must be from $min to $max (got $n).", "Send a number from $min to $max.")
        return n.toInt()
    }

    /** The mod id of the arguments, checked against the list (a near miss gets a hint). */
    fun mod(m: PocketKeyMods, a: JSONObject): String {
        val id = text(a, "mod").trim()
        if (id.isEmpty()) throw McpError("E_ARGS", "Argument \"mod\" is empty.", "Send the id from list_mods.")
        if (m.source(id) == null) {
            val known = m.mods().map { it.id }
            val near = known.filter { it.contains(id, ignoreCase = true) || id.contains(it, ignoreCase = true) }.take(5)
            throw McpError(
                "E_NOT_FOUND", "There is no PocketKey mod \"$id\".",
                if (near.isNotEmpty()) "Did you mean: ${near.joinToString(", ")}? Call list_mods for every id." else "Call list_mods for the ids. Only QuickJS mods of your own are listed."
            )
        }
        return id
    }

    private fun needWrite(w: StudioWriter) {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
    }

    fun lineCount(s: String): Int = if (s.isEmpty()) 0 else s.count { it == '\n' } + if (s.endsWith("\n")) 0 else 1

    // ------------------------------------------------------------------------------------------------ read tools

    fun list(m: PocketKeyMods): String {
        val all = m.mods()
        if (all.isEmpty()) return "There are no PocketKey mods yet. The user makes one with New mod in PocketKey (Settings, Plugins and mods)."
        return "${all.size} PocketKey mod${if (all.size == 1) "" else "s"}:\n" + all.joinToString("\n") { x ->
            "${x.id} | ${x.name} | ${if (x.enabled) "on" else "off"} | ${x.bytes} bytes | permissions: ${x.permissions.ifEmpty { listOf("none") }.joinToString(", ")} | ${x.versions} version${if (x.versions == 1) "" else "s"}" +
                if (x.draft) " | the editor has an unsaved draft" else ""
        }
    }

    fun read(m: PocketKeyMods, a: JSONObject): String {
        val id = mod(m, a)
        val src = m.source(id) ?: throw McpError("E_NOT_FOUND", "There is no PocketKey mod \"$id\".", "Call list_mods for the ids.")
        val info = m.mods().firstOrNull { it.id == id }
        val total = lineCount(src)
        val from = whole(a, "from", 1, 1, 1_000_000)
        val to = whole(a, "to", Int.MAX_VALUE, 1, Int.MAX_VALUE)
        if (to < from) throw McpError("E_ARGS", "\"to\" is smaller than \"from\".", "Send from <= to, for example from 1 and to 80.")
        val numbers = a.optBoolean("numbers", false)
        val lines = src.split("\n").let { if (it.isNotEmpty() && it.last().isEmpty() && src.endsWith("\n")) it.dropLast(1) else it }
        val fullScript = from == 1 && to >= total
        val picked = lines.withIndex().filter { (i, _) -> i + 1 in from..to }
        val body = picked.joinToString("\n") { (i, l) -> if (numbers) "${i + 1}: $l" else l }
        if (body.length > MAX_READ) throw McpError("E_TOO_BIG", "The script is ${src.length} characters; one answer holds at most $MAX_READ.", "Read it in pieces with from and to (it has $total lines), for example from 1 and to 150.")
        val head = "Mod $id" + (info?.let { " (${it.name}), ${if (it.enabled) "on" else "off"}" } ?: "") + ", $total lines, ${src.length} characters" +
            (info?.let { ", permissions: ${it.permissions.ifEmpty { listOf("none") }.joinToString(", ")}" } ?: "") + "." +
            (if (!fullScript) " Lines $from to ${minOf(to, total)} follow." else "") +
            (if (info?.draft == true) " The editor holds an unsaved draft that is not in this installed script." else "")
        return head + "\n\n" + body
    }

    fun logAnswer(lines: List<String>, last: Int, errorsOnly: Boolean): String {
        val real = lines.filter { it.isNotBlank() }
        if (real.isEmpty()) return "The log is empty: the mod printed nothing since it was started."
        val errors = real.count { " [E] " in it }
        val warns = real.count { " [W] " in it }
        val shown = (if (errorsOnly) real.filter { " [E] " in it } else real).takeLast(last)
        val head = "Log: ${real.size} lines, $errors error${if (errors == 1) "" else "s"}, $warns warning${if (warns == 1) "" else "s"}."
        if (shown.isEmpty()) return "$head No errors."
        return head + (if (shown.size < real.size) " Showing the newest ${shown.size}." else "") + "\n" + shown.joinToString("\n")
    }

    fun modLog(m: PocketKeyMods, a: JSONObject): String {
        val id = mod(m, a)
        val lines = m.log(id) ?: throw McpError("E_NOT_FOUND", "There is no PocketKey mod \"$id\".", "Call list_mods for the ids.")
        return logAnswer(lines, whole(a, "last", 60, 1, MAX_LOG), a.optBoolean("errors_only", false))
    }

    fun versions(m: PocketKeyMods, a: JSONObject): String {
        val id = mod(m, a)
        val list = m.versions(id) ?: throw McpError("E_NOT_FOUND", "There is no PocketKey mod \"$id\".", "Call list_mods for the ids.")
        val at = a.optLong("version", 0L)
        if (at != 0L) {
            val t = m.versionText(id, at) ?: throw McpError("E_NOT_FOUND", "There is no version $at of $id.", "Call mod_versions without version for the numbers.")
            if (t.length > MAX_READ) throw McpError("E_TOO_BIG", "That version is ${t.length} characters; one answer holds at most $MAX_READ.", "Restore it with restore_mod and read it in pieces with read_mod.")
            return "Version $at of $id (${time(at)}), ${lineCount(t)} lines:\n\n$t"
        }
        if (list.isEmpty()) return "$id has no saved versions yet. A version is kept at every Run in PocketKey and at every write_mod, edit_mod and restore_mod."
        return "${list.size} version${if (list.size == 1) "" else "s"} of $id, newest first (the number is what restore_mod and mod_versions take):\n" +
            list.joinToString("\n") { "${it.time} | ${time(it.time)} | ${it.bytes} bytes" }
    }

    // ------------------------------------------------------------------------------------------------ write tools

    /** The one way every write tool puts a script in: checks, version, install, then the log and the warnings. */
    fun commit(host: StudioCommands, w: StudioWriter, m: PocketKeyMods, id: String, body: String, what: String): String {
        needWrite(w)
        if (body.isBlank()) throw McpError("E_ARGS", "The script is empty.", "Send the whole script text. To switch a mod off use set_enabled.")
        if (body.length > MAX_WRITE) throw McpError("E_ARGS", "The script is ${body.length} characters; the limit is $MAX_WRITE.", "Split it into smaller parts.")
        if (m.editorHasUnsavedChanges(id)) throw McpError("E_BUSY", "The user has unsaved changes open in the PocketKey editor for \"$id\".", "Ask the user to press Run or close the editor, then try again.")
        host.syntax(body, false)?.let { throw McpError("E_ARGS", "Not saved, syntax error: $it", "Fix it and send again. check_syntax checks a text without saving.") }
        m.install(id, body)
        val missing = m.missingPermissions(id, body)
        val warn = if (missing.isEmpty()) "" else "\nWarning: the script uses features that need the permission ${missing.joinToString(", ")} and the mod does not have it, so those calls fail quietly. " +
            "MCP cannot change permissions: ask the user to allow it in the mod's info in PocketKey."
        return "$what $id (${lineCount(body)} lines). The mod was restarted; the previous script is kept in mod_versions. Call mod_log to see what the mod printed.$warn"
    }

    fun write(host: StudioCommands, w: StudioWriter, m: PocketKeyMods, a: JSONObject): String {
        needWrite(w)
        val id = mod(m, a)
        return commit(host, w, m, id, text(a, "text"), "Saved")
    }

    fun edit(host: StudioCommands, w: StudioWriter, m: PocketKeyMods, a: JSONObject): String {
        needWrite(w)
        val id = mod(m, a)
        val old = text(a, "old_str")
        val new = text(a, "new_str")
        val src = m.source(id) ?: throw McpError("E_NOT_FOUND", "There is no PocketKey mod \"$id\".", "Call list_mods for the ids.")
        val at = if (old.isEmpty()) -1 else src.indexOf(old)
        if (at < 0 || src.indexOf(old, at + 1) >= 0) throw McpError("E_ARGS", "old_str must occur exactly once in the script.", "Call read_mod and send a longer, exact piece of the script.")
        return commit(host, w, m, id, src.replaceRange(at, at + old.length, new), "Edited")
    }

    fun restore(host: StudioCommands, w: StudioWriter, m: PocketKeyMods, a: JSONObject): String {
        needWrite(w)
        val id = mod(m, a)
        val at = a.optLong("version", 0L)
        if (at == 0L) throw McpError("E_ARGS", "Missing argument \"version\".", "Call mod_versions for the numbers.")
        val t = m.versionText(id, at) ?: throw McpError("E_NOT_FOUND", "There is no version $at of $id.", "Call mod_versions for the numbers.")
        return commit(host, w, m, id, t, "Restored version $at of")
    }

    fun run(w: StudioWriter, m: PocketKeyMods, a: JSONObject): String {
        needWrite(w)
        val id = mod(m, a)
        val wait = whole(a, "wait_ms", 800, 0, 3000)
        m.restart(id)
        if (wait > 0) try { Thread.sleep(wait.toLong()) } catch (e: InterruptedException) { Thread.currentThread().interrupt() }
        val lines = m.log(id).orEmpty()
        return "Restarted $id and waited $wait ms.\n" + logAnswer(lines, 40, false)
    }

    // ------------------------------------------------------------------------------------------------ the reference

    const val REFERENCE = "PocketKey mods are JavaScript (QuickJS), one script per mod. PocketKey keeps the manifest, so the script needs no @plugin header. " +
        "Events: kb.on(event, function (e) { ... }). Events are key, word, suggest, space, enter, backspace, start, finish, show, hide, language, clipboard, press, frame, selection, pick, autocorrect, voice, glide, panel, shift, device, touch, view, message, option, pointer, tilt, gyro, audio, app, media. " +
        "key can return a string (typed instead of the key) or false (cancels the press); suggest returns an array of words; pick, autocorrect, voice and glide can return false. frame gives the milliseconds since the last frame, up to 60 times a second; a script with expensive frames is moved to 30 or 15 by the engine. kb.off(event) removes the handlers. " +
        "Text: kb.commit(text), kb.deleteBefore(n), kb.deleteAfter(n), kb.replaceBefore(n, text), kb.textBefore(n), kb.textAfter(n), kb.selectedText(), kb.currentWord(), kb.cursor(), kb.allText(), kb.setSelection(a, b), kb.key(name). " +
        "Interface: kb.addButton({ id, title, icon, toolbar, onClick }), kb.addPanel({ id, title, icon, render }), kb.refresh(), kb.toast(text), kb.status(text), kb.vibrate(ms). " +
        "Permissions (the user allows them in the mod's info in PocketKey, MCP cannot): read_text for the events key, word, suggest, start, selection, pick, autocorrect, voice, glide and press and for kb.textBefore, textAfter, selectedText, currentWord, cursor and allText; sensors for tilt and gyro; network for kb.http and kb.translate; microphone for kb.audio; clipboard for kb.clipboard and the clipboard event. " +
        "console.log and kb.log write to the mod's log, which mod_log and run_mod show. Work loop: read_mod, edit_mod or write_mod, then read the answer and mod_log. A script that fails to compile is refused with its line number and nothing is changed."

    fun kit(m: PocketKeyMods, a: JSONObject): String {
        val id = a.optString("mod")
        if (id.isBlank()) return REFERENCE
        val src = m.source(id) ?: throw McpError("E_NOT_FOUND", "There is no PocketKey mod \"$id\".", "Call list_mods for the ids.")
        val missing = m.missingPermissions(id, src)
        return REFERENCE + "\n\nMod $id: " + if (missing.isEmpty()) "the script does not need a permission that the mod lacks." else "the script needs the permission ${missing.joinToString(", ")} and the mod lacks it."
    }

    fun tools(host: StudioCommands, w: StudioWriter, m: PocketKeyMods): List<McpTool> {
        val modProp = "\"mod\":{\"type\":\"string\",\"description\":\"The mod id from list_mods.\"}"
        fun schema(props: String, required: String = "\"mod\"") = "{\"type\":\"object\",\"properties\":{$modProp$props},\"required\":[$required]}"
        return listOf(
            McpTool(
                "list_mods", "List the PocketKey mods",
                "Lists the QuickJS mods of the user that PocketKey edits: id, name, on or off, size, permissions and how many versions are saved.",
                "{\"type\":\"object\",\"properties\":{}}",
                "Start here for PocketKey work. The id it prints is the \"mod\" argument of every other PocketKey tool. Only mods of the user are listed, not built-in ones, and only QuickJS (JavaScript) mods; a Lua project is a PocketLight project and is worked on with list_projects, read_file and write_file. " +
                    "A mod marked \"the editor has an unsaved draft\" has text in the editor that is not installed yet.",
                readOnly = true
            ) { _ -> list(m) },
            McpTool(
                "read_mod", "Read a PocketKey mod",
                "Reads the installed script of a PocketKey mod. Send from and to (line numbers) to read a piece, and numbers to put line numbers in front.",
                schema(",\"from\":{\"type\":\"integer\"},\"to\":{\"type\":\"integer\"},\"numbers\":{\"type\":\"boolean\"}"),
                "The first line of the answer says how many lines the script has, whether the mod is on and which permissions it has. One answer holds at most ${MAX_READ} characters; a longer script is read in pieces with from and to. " +
                    "Line numbers are only for you: send old_str to edit_mod without them.",
                readOnly = true
            ) { a -> read(m, a) },
            McpTool(
                "mod_log", "Read the log of a PocketKey mod",
                "Reads the log of a mod (console.log, kb.log and the errors of the script): the newest lines, or only the errors.",
                schema(",\"last\":{\"type\":\"integer\",\"description\":\"How many of the newest lines, 1 to $MAX_LOG. Default 60.\"},\"errors_only\":{\"type\":\"boolean\"}"),
                "The log is cleared every time the mod is saved or run, so after write_mod, edit_mod or run_mod it holds only what the new script printed. An error line has [E], a warning [W]. " +
                    "A mod that was stopped because it was too slow says so here.",
                readOnly = true
            ) { a -> modLog(m, a) },
            McpTool(
                "mod_versions", "List or read the saved versions of a mod",
                "Lists the saved versions of a PocketKey mod (newest first). With version it shows the script of that version.",
                schema(",\"version\":{\"type\":\"integer\",\"description\":\"A number from the list. Omit it to list.\"}"),
                "A version is kept at every Run in PocketKey and every write_mod, edit_mod and restore_mod; the newest 20 stay. The number of a version is its time in milliseconds, which is also what restore_mod takes.",
                readOnly = true
            ) { a -> versions(m, a) },
            McpTool(
                "pocketkey_kit", "PocketKey mod reference",
                "A short reference for writing a PocketKey mod: the events, the text and interface calls, and which permission each needs. With mod it also says whether that mod lacks a permission its script needs.",
                "{\"type\":\"object\",\"properties\":{\"mod\":{\"type\":\"string\"}}}",
                "Call it before you write a new mod or add a feature. It is a summary, not the whole API; the engine's own error message in mod_log is the last word.",
                readOnly = true
            ) { a -> kit(m, a) },
            McpTool(
                "write_mod", "Save the script of a PocketKey mod",
                "Replaces the whole script of a PocketKey mod and restarts that mod. Needs the Write switch on the phone.",
                schema(",\"text\":{\"type\":\"string\",\"description\":\"The whole new script.\"}", "\"mod\",\"text\""),
                "The script is checked first: a syntax error refuses the save and names the line. Then the old script is kept as a version, the new one is put in, only this mod restarts, and the answer says what to read next. " +
                    "It never overwrites a mod that is open in the editor with unsaved changes (E_BUSY). For a small change use edit_mod. It does not change permissions: if the script needs one the mod lacks, the answer says which. The mod stays off if it was off.",
                readOnly = false
            ) { a -> write(host, w, m, a) },
            McpTool(
                "edit_mod", "Change one piece of a PocketKey mod",
                "Replaces one exact piece of text that occurs once in a PocketKey mod's script, then restarts the mod. Needs the Write switch on the phone.",
                schema(",\"old_str\":{\"type\":\"string\"},\"new_str\":{\"type\":\"string\"}", "\"mod\",\"old_str\",\"new_str\""),
                "Best for long scripts: call read_mod, copy an exact piece (without line numbers) that appears once, and send the replacement. It has the same checks as write_mod: syntax, version kept, E_BUSY when the editor has unsaved changes.",
                readOnly = false
            ) { a -> edit(host, w, m, a) },
            McpTool(
                "restore_mod", "Bring back a saved version of a mod",
                "Puts a saved version of a PocketKey mod back (the current script is kept as a version first) and restarts the mod. Needs the Write switch on the phone.",
                schema(",\"version\":{\"type\":\"integer\",\"description\":\"A number from mod_versions.\"}", "\"mod\",\"version\""),
                "Use it to undo a write_mod or edit_mod. Restoring is itself a version, so it can be undone the same way.",
                readOnly = false
            ) { a -> restore(host, w, m, a) },
            McpTool(
                "run_mod", "Restart a PocketKey mod and read its log",
                "Restarts a PocketKey mod with its installed script, waits a moment and answers with the log lines it printed. Needs the Write switch on the phone.",
                schema(",\"wait_ms\":{\"type\":\"integer\",\"description\":\"How long to wait before reading the log, 0 to 3000. Default 800.\"}"),
                "It runs the mod's script (with its sound, vibration and key handling), so it needs Write like play_project. The mod must be on; an off mod answers E_UNAVAILABLE (switch it on with set_enabled). " +
                    "A mod that waits for a key press prints nothing until the user types; for that case ask the user to type and call mod_log afterwards.",
                readOnly = false
            ) { a -> run(w, m, a) }
        )
    }
}
