package com.expressive.keyboard

import org.json.JSONObject

/*
 * 12.2.0 beta 65, PocketLight Voice Acting: the MCP tools. The MCP is the director, the user is the voice actor.
 *
 * voice_line sends lines, voice_status reads (and can wait for) what the user did, voice_feedback puts a note under a take and voice_clear
 * empties the panel. The panel and the state are in PluginStudioVoice.kt and VoiceActing.kt. None of these tools needs the Write switch:
 * they write nothing to the project, the user saves a take with Keep. No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object McpVoice {
    private fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    private fun project(w: StudioWriter, a: JSONObject): Pair<String, String> {
        val id = a.optString("project")
        if (id.isBlank()) bad("Missing argument \"project\".", "Call list_projects for the ids.")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids.")
        return id to stored
    }

    private fun clip(raw: String, max: Int, what: String): String {
        val t = raw.trim()
        if (t.length > max) bad("\"$what\" is ${t.length} characters, more than $max.", "Send a shorter $what.")
        return t
    }

    private fun cleanName(raw: String): String = raw.trim().removeSuffix(".wav").replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').take(40)

    private fun one(o: JSONObject, who: String): VoiceDirector.NewLine {
        val text = clip(o.optString("text"), VoiceDirector.MAX_TEXT, "text")
        if (text.isEmpty()) bad("$who has no \"text\".", "Send the words the user should say, for example \"Help\".")
        val note = clip(o.optString("note"), VoiceDirector.MAX_NOTE, "note")
        val raw = o.optString("name")
        val name = if (raw.isBlank()) "" else cleanName(raw).ifEmpty { bad("$who: \"$raw\" is not a usable file name.", "Use letters, digits, _ and -.") }
        return VoiceDirector.NewLine(text, note, name)
    }

    private fun send(w: StudioWriter, a: JSONObject): String {
        val (id, stored) = project(w, a)
        val files = PluginPackage.list(stored).map { it.path }.toSet()
        val news = ArrayList<VoiceDirector.NewLine>()
        val given = a.optJSONArray("lines")
        if (given != null) {
            if (a.has("text")) bad("Send either \"text\" or \"lines\", not both.", "One line: text and note. Several: lines.")
            if (given.length() < 1 || given.length() > VoiceDirector.MAX_LINES) bad("Send 1 to ${VoiceDirector.MAX_LINES} lines (got ${given.length()}).", "Split the lines over several calls.")
            for (i in 0 until given.length()) {
                val o = given.optJSONObject(i) ?: bad("Line ${i + 1} is not an object.", "Send { \"text\": \"Help\", \"note\": \"Panicked\" }.")
                news += one(o, "Line ${i + 1}")
            }
        } else {
            news += one(a, "The line")
        }
        val replace = a.optBoolean("replace")
        val chosen = HashSet<String>()
        val ready = news.map { n ->
            var name = n.name
            fun exists(x: String) = "${VoiceDirector.FOLDER}/$x.wav" in files
            if (name.isNotEmpty()) {
                if (name in chosen || VoiceDirector.nameTaken(id, name)) bad("The name \"$name\" is already used by another line.", "Use another name, or call voice_clear first.")
                if (exists(name) && !replace) bad("${VoiceDirector.FOLDER}/$name.wav already exists in $id.", "Send replace: true to record over it, or another name.")
            } else {
                val base = VoiceDirector.slug(n.text).ifEmpty { "line" }
                name = base
                var k = 1
                while (name in chosen || VoiceDirector.nameTaken(id, name) || exists(name)) { k++; name = base + "_" + k }
            }
            chosen += name
            VoiceDirector.NewLine(n.text, n.note, name)
        }
        val added = try {
            VoiceDirector.add(id, ready)
        } catch (e: IllegalArgumentException) {
            bad("Not sent: ${e.message}.", "Nothing was changed.")
        }
        VoiceDirector.log(id, "voice acting: the MCP sent ${added.size} line${if (added.size == 1) "" else "s"}")
        return "Sent ${added.size} line${if (added.size == 1) "" else "s"} to the voice actor of $id (${VoiceDirector.open(id)} waiting in all).\n" +
            added.joinToString("\n") { "#${it.id} \"${it.text}\" -> ${it.path}" + (if (it.note.isEmpty()) "" else " (note: ${it.note})") } +
            "\nThe user records them in the Plugin Studio: open $id and tap Voice on the toolbar (a red number shows a line is waiting). " +
            "Nothing is written to the project until the user presses Keep. " +
            "You cannot hear a take: call voice_status with wait_seconds to learn when it is recorded and kept, then sound_info on its path."
    }

    private fun describe(l: VoiceDirector.Line): String {
        val head = "#${l.id} \"${l.text}\" " + when (l.status) {
            VoiceDirector.Status.WAITING -> if (l.takes == 0) "waiting for the user to record it" else "waiting for a new take (${l.takes} so far)"
            VoiceDirector.Status.DRAFT -> "take ${l.takes} recorded, the user has not kept it yet"
            VoiceDirector.Status.KEPT -> "kept as ${l.path} (take ${l.takes})"
            VoiceDirector.Status.SKIPPED -> "skipped by the user"
        }
        val sb = StringBuilder(head)
        if (l.note.isNotEmpty()) sb.append("\n   note: ").append(l.note)
        val st = l.stats
        if (st != null && (l.status == VoiceDirector.Status.DRAFT || l.status == VoiceDirector.Status.KEPT)) sb.append("\n   take: ").append(st.report().replace("\n", "\n   "))
        if (l.feedback.isNotEmpty()) sb.append("\n   your feedback: ").append(l.feedback).append(if (l.retake) " (you asked for a retake)" else "")
        return sb.toString()
    }

    private fun status(w: StudioWriter, a: JSONObject): String {
        val (id, _) = project(w, a)
        val wait = if (!a.has("wait_seconds") || a.isNull("wait_seconds")) 0 else a.optInt("wait_seconds", -1)
        if (wait < 0 || wait > VoiceDirector.MAX_WAIT_SECONDS) bad("wait_seconds must be 0 to ${VoiceDirector.MAX_WAIT_SECONDS}.", "Send a whole number of seconds.")
        if (wait > 0) {
            val base = a.optString("since").ifBlank { VoiceDirector.signature(id) }
            val end = System.nanoTime() + wait * 1_000_000_000L
            while (true) {
                // the version is read first, so a change between the two reads cannot be missed
                val v = VoiceDirector.version()
                if (VoiceDirector.signature(id) != base) break
                val left = end - System.nanoTime()
                if (left <= 0L) break
                VoiceDirector.await(v, left / 1_000_000L)
            }
        }
        val all = VoiceDirector.lines(id)
        val token = VoiceDirector.signature(id)
        if (all.isEmpty()) return "No voice lines for $id. Send one with voice_line.\nstate: $token"
        val c = all.groupingBy { it.status }.eachCount()
        return all.joinToString("\n") { describe(it) } + "\n" +
            "waiting ${c[VoiceDirector.Status.WAITING] ?: 0}, recorded not kept ${c[VoiceDirector.Status.DRAFT] ?: 0}, kept ${c[VoiceDirector.Status.KEPT] ?: 0}, skipped ${c[VoiceDirector.Status.SKIPPED] ?: 0}, of ${all.size}\n" +
            "You cannot hear a take: judge the level and the length from the numbers, not the emotion.\n" +
            "state: $token (send it as since with wait_seconds to wait for the next change)"
    }

    private fun feedback(w: StudioWriter, a: JSONObject): String {
        val (id, _) = project(w, a)
        val text = clip(a.optString("text"), VoiceDirector.MAX_FEEDBACK, "text")
        if (text.isEmpty()) bad("Missing argument \"text\".", "Send a short note, for example \"Too quiet: try again closer to the mic.\"")
        val drafts = VoiceDirector.lines(id).filter { it.status == VoiceDirector.Status.DRAFT }
        val target = if (a.has("line") && !a.isNull("line")) {
            val n = a.optInt("line", -1)
            drafts.firstOrNull { it.id == n } ?: throw McpError("E_NOT_FOUND", "Line $n has no take waiting for review.", "Call voice_status: only a take that is recorded and not kept yet can get a note.")
        } else {
            drafts.firstOrNull() ?: throw McpError("E_NOT_FOUND", "No take waits for review in $id.", "Call voice_status. A note fits a take that is recorded and not kept yet.")
        }
        val l = VoiceDirector.feedback(target.id, text, a.optBoolean("retake"))
            ?: throw McpError("E_NOT_FOUND", "That take was kept or retaken just now.", "Call voice_status.")
        return "Note shown under take ${l.takes} of #${l.id} \"${l.text}\"" + (if (l.retake) ", with Retake suggested" else "") + ". The user decides: Keep, Retake or Skip."
    }

    private fun clear(w: StudioWriter, a: JSONObject): String {
        val (id, _) = project(w, a)
        val n = VoiceDirector.clear(id)
        return if (n == 0) "No voice lines for $id." else "Cleared $n voice line${if (n == 1) "" else "s"} of $id. Files the user already kept stay in the project."
    }

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "voice_line", "Send a line to the voice actor",
            "Sends one line, or up to 12, for the user to act out with their own voice: the words to say and a delivery note such as \"panicked, barely a whisper\". The user records them in the Voice panel of the Plugin Studio (the Voice button on the toolbar); nothing is generated by the phone or by you. A take the user keeps is saved as sounds/voice/NAME.wav in the project. Needs no Write switch, because the user decides on every take.",
            """{"type":"object","properties":{"project":{"type":"string"},"text":{"type":"string"},"note":{"type":"string"},"name":{"type":"string"},"lines":{"type":"array","items":{"type":"object","properties":{"text":{"type":"string"},"note":{"type":"string"},"name":{"type":"string"}},"required":["text"]}},"replace":{"type":"boolean"}},"required":["project"]}""",
            "Send one line with text and note, or several with lines (up to 12, shown in that order as LINE 1 OF N). text is the words to say, up to 300 characters. note is the delivery note, how to say it, for example \"Panicked and hopeless. Barely a whisper. Out of breath.\" (up to 300 characters). name is the file name without .wav (letters, digits, _ and -); leave it out and it is made from the text, so \"Help\" becomes sounds/voice/help.wav. A name that is already a file in the project is an error unless replace is true, so a take can never overwrite a sound by accident. The user opens the Studio on the project and taps Voice (a red number shows that a line is waiting). A line is held in memory only: nothing is written to the project until the user presses Keep. After sending, call voice_status with wait_seconds to learn when the take is recorded and kept, then measure the file with sound_info. To ask for another take of a kept line, send it again with the same name and replace: true. Errors: `E_ARGS`, `E_NOT_FOUND`.",
            readOnly = false
        ) { a -> send(w, a) },
        McpTool(
            "voice_status", "See the voice lines and takes",
            "Lists the voice lines of a project with the state of each one: waiting for the user, a take recorded but not kept yet, kept (with its file) or skipped. With wait_seconds it waits until something changes, so the AI hears when the user records or keeps a take. It changes nothing and needs no Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"wait_seconds":{"type":"integer"},"since":{"type":"string"}},"required":["project"]}""",
            "Each line shows its number, the words, the note and its state. A recorded take is measured the way sound_info measures a file: length, peak, rms, clipped samples, a level word (Silent, Clipping, Very quiet, Quiet or Good) and a picture of the loudness over time. You cannot hear a take, so judge the level and the length from the numbers and never guess the emotion. The answer ends with a line `state:` and a short code. Send that code back as since together with wait_seconds (1 to 20): the call returns at once when anything changed since that code, otherwise it waits up to wait_seconds for the next change. Without since, wait_seconds waits for a change after the call began. A wait that ends with no change answers with the same state. Errors: `E_ARGS`, `E_NOT_FOUND`.",
            readOnly = true
        ) { a -> status(w, a) },
        McpTool(
            "voice_feedback", "Comment on a take",
            "Puts a short note from the director under the take that waits for review in the Voice panel, for example that it was too quiet. With retake: true the panel suggests Retake. The user decides: Keep, Retake and Skip stay theirs. Needs no Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"text":{"type":"string"},"retake":{"type":"boolean"},"line":{"type":"integer"}},"required":["project","text"]}""",
            "Only a take that is recorded and not kept yet can get a note. The panel shows one line at a time, so line is usually left out; send the number voice_status shows to be sure. text is up to 300 characters. Base it on the numbers of voice_status or sound_info (too quiet, too short, clipped), never on how it sounds, because you cannot hear it. The note stays on the line while the user retakes it and goes when the new take is recorded. Errors: `E_ARGS`, `E_NOT_FOUND`.",
            readOnly = false
        ) { a -> feedback(w, a) },
        McpTool(
            "voice_clear", "Clear the voice lines",
            "Takes every voice line of a project off the Voice panel, whether waiting, recorded, kept or skipped. Files the user already kept stay in the project. Needs no Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"}},"required":["project"]}""",
            "Use it to start a new scene or to drop lines the user does not need any more. A take that is being recorded is thrown away. The answer says how many lines went. Errors: `E_ARGS`, `E_NOT_FOUND`.",
            readOnly = false
        ) { a -> clear(w, a) }
    )
}
