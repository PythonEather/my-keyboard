package com.expressive.keyboard

import org.json.JSONObject

/* 12.2.0 beta 22, PocketLight Sound Lab: the MCP tools. No Android classes. 12.2.0 beta 23: make_sfx type custom (your own wave). */
internal object McpSounds {
    private fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    private fun project(w: StudioWriter, a: JSONObject): Pair<String, String> {
        val id = a.optString("project")
        if (id.isBlank()) bad("Missing argument \"project\".", "Call list_projects for the ids.")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids.")
        return id to stored
    }

    private fun writable(w: StudioWriter) {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
    }

    private fun wavPath(raw: String): String {
        val p = PluginPackage.cleanPath(raw)
        if (p == null || !p.endsWith(".wav")) bad("\"$raw\" is not a valid .wav file name.", "For example sounds/boom.wav.")
        return p
    }

    fun recipePath(wav: String): String = wav.removeSuffix(".wav") + ".sfx.json"

    /** Writes the WAV and keeps (or drops) its recipe, so a sound made from sliders can be changed later. */
    fun put(stored: String, path: String, s: Sound, recipe: SfxParams?): String {
        var out = PluginPackage.putBytes(stored, path, SoundLab.wav(s), replace = true)
        val side = recipePath(path)
        if (recipe != null) out = PluginPackage.putBytes(out, side, JsonOut.write(recipe.toMap(), 2).toByteArray(), replace = true)
        else if (PluginPackage.list(out).any { it.path == side }) out = PluginPackage.remove(out, side)
        return out
    }

    private fun save(w: StudioWriter, id: String, stored: String, path: String, s: Sound, recipe: SfxParams?): String {
        val saved = try { put(stored, path, s, recipe) } catch (e: IllegalArgumentException) { bad("Not saved: ${e.message}", "Nothing was changed.") }
        w.save(id, stored, saved)
        return "Saved $path in $id. Play it with kb.playAudio(\"$path\"). The undo tool brings back the previous version.\n" +
            SoundLab.report(s) + "\nYou cannot hear it: ask the user to press Play in the Sound Lab."
    }

    private fun info(w: StudioWriter, a: JSONObject): String {
        val (_, stored) = project(w, a)
        val wanted = a.optString("path")
        if (wanted.isBlank()) {
            val all = PluginPackage.list(stored).filter { it.path.substringAfterLast('.').lowercase() in listOf("wav", "mp3", "ogg", "m4a") }
            return if (all.isEmpty()) "This project has no sounds. Make one with make_sfx."
            else all.joinToString("\n") { it.path + if (it.big) " (big file on disk)" else " (${it.bytes} bytes)" }
        }
        val bytes = PluginPackage.bytes(stored, wanted)
            ?: throw McpError("E_NOT_FOUND", "\"$wanted\" is missing or is a big file on disk.", "Call sound_info without path.")
        val s = SoundLab.readWav(bytes) ?: bad("Only 16-bit WAV files can be measured here.", "Open it in the Sound Lab and save it as WAV.")
        return "$wanted: " + SoundLab.report(s)
    }

    /** A list of numbers argument: null when it is not given, an E_ARGS error when it is not a list of numbers or has the wrong length. */
    private fun numbers(a: JSONObject, key: String, min: Int, max: Int): List<Float>? {
        if (!a.has(key) || a.isNull(key)) return null
        val list = a.optJSONArray(key) ?: bad("\"$key\" must be a list of numbers.", "For example [0, 0.5, 1, 0.5, 0, -0.5, -1, -0.5].")
        if (list.length() < min || list.length() > max) bad("\"$key\" has ${list.length()} numbers; send $min to $max.", "Send between $min and $max numbers.")
        return List(list.length()) { i ->
            val v = list.optDouble(i, Double.NaN)
            if (!v.isFinite()) bad("\"$key\" item $i is not a number.", "Send only numbers.")
            v.toFloat()
        }
    }

    private fun make(w: StudioWriter, a: JSONObject): String {
        writable(w)
        val (id, stored) = project(w, a)
        val type = a.optString("type")
        if (type !in SoundLab.KINDS) bad("Unknown type \"$type\".", "Types: ${SoundLab.KINDS.joinToString()}.")
        val d = SoundLab.preset(type)
        fun n(k: String, v: Float) = a.optDouble(k, v.toDouble()).toFloat().let { if (it.isFinite()) it else v }
        val wave = numbers(a, "wave", 4, SoundLab.MAX_WAVE)
        val harmonics = numbers(a, "harmonics", 1, SoundLab.MAX_HARMONICS)
        val shape = a.optString("shape")
        val chosen = listOf(wave != null, harmonics != null, shape.isNotBlank()).count { it }
        if (type != "custom" && (chosen > 0 || a.has("sweep"))) bad("wave, harmonics, shape and sweep only work with type custom.", "Send type custom.")
        if (chosen > 1) bad("Send only one of wave, harmonics and shape.", "wave is the points of one cycle, harmonics are sine strengths, shape is a named wave.")
        val table = try {
            when {
                wave != null -> SoundLab.cleanWave(wave)
                harmonics != null -> SoundLab.harmonics(harmonics)
                shape.isNotBlank() -> SoundLab.shape(shape)
                else -> null
            }
        } catch (e: IllegalArgumentException) { bad("${e.message}.", "Shapes: ${SoundLab.SHAPES.joinToString()}. A wave needs 4 to ${SoundLab.MAX_WAVE} numbers and must not be flat.") }
        val p = d.copy(length = n("length", d.length), pitch = n("pitch", d.pitch), punch = n("punch", d.punch),
            noise = n("noise", d.noise), decay = n("decay", d.decay), volume = n("volume", d.volume), seed = a.optInt("seed", d.seed),
            sweep = n("sweep", d.sweep).coerceIn(-1f, 1f), wave = if (type == "custom") (table ?: SoundLab.shape("sine")) else null)
        val used = PluginPackage.list(stored).map { it.path }.toSet()
        val given = a.optString("path")
        val path = if (given.isBlank()) generateSequence(1) { it + 1 }.map { "sounds/${type}_$it.wav" }.first { it !in used } else wavPath(given)
        if (path in used && !a.optBoolean("replace")) bad("\"$path\" already exists.", "Send replace: true or another path.")
        return save(w, id, stored, path, SoundLab.render(p), p)
    }

    private fun change(w: StudioWriter, a: JSONObject): String {
        writable(w)
        val (id, stored) = project(w, a)
        val path = wavPath(a.optString("path"))
        val bytes = PluginPackage.bytes(stored, path) ?: throw McpError("E_NOT_FOUND", "No sound \"$path\".", "Call sound_info.")
        val s = SoundLab.readWav(bytes) ?: bad("Only 16-bit WAV files can be edited.", "Open it in the Sound Lab and save it as WAV.")
        val out = try {
            SoundLab.edit(s, a.optString("op"), a.optDouble("amount", 1.0).toFloat(), a.optDouble("start", 0.0).toFloat(), a.optDouble("end", 1.0).toFloat())
        } catch (e: IllegalArgumentException) { bad("${e.message}.", "Edits: ${SoundLab.EDITS.joinToString()}.") }
        return save(w, id, stored, path, out, null)
    }

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "sound_info", "Look at the sounds of a project",
            "Lists the sound files of a project, or with path measures one WAV: length, peak, loudness over time and a warning when it sounds like plain noise.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string"}},"required":["project"]}""",
            "Call it before and after you change a sound. It changes nothing and needs no Write switch. Errors: `E_NOT_FOUND`, `E_ARGS`.",
            readOnly = true
        ) { a -> info(w, a) },
        McpTool(
            "make_sfx", "Make a sound effect",
            "Makes a sound effect with the Sound Lab synth and saves it as a WAV in the project: a preset (jump, laser, hit, explosion, coin, click) or type custom, which plays a wave you define. Use this for game sounds instead of generating samples in kb code. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"type":{"type":"string","enum":["jump","laser","hit","explosion","coin","click","custom"]},"path":{"type":"string"},"length":{"type":"number"},"pitch":{"type":"number"},"punch":{"type":"number"},"noise":{"type":"number"},"decay":{"type":"number"},"volume":{"type":"number"},"seed":{"type":"integer"},"sweep":{"type":"number"},"wave":{"type":"array","items":{"type":"number"}},"harmonics":{"type":"array","items":{"type":"number"}},"shape":{"type":"string","enum":["sine","square","saw","triangle","pulse"]},"replace":{"type":"boolean"}},"required":["project","type"]}""",
            "length is in seconds (up to 10). pitch, punch, noise, decay and volume are 0 to 1; leave them out for the preset. The recipe is kept beside the sound as .sfx.json. For type custom send the wave as one of: `wave` (the points of one cycle, 4 to 512 numbers from -1 to 1; it is centred and scaled for you and must not be flat), `harmonics` (1 to 16 strengths of sine waves, the first is the pitch itself, the next twice that, and so on) or `shape` (sine, square, saw, triangle, pulse); with none of them it plays a sine. The wave repeats at the pitch (0 is low, 1 is high), and sweep (-1 to 1) slides the pitch down or up by two octaves over the length. wave, harmonics, shape and sweep only work with type custom. The recipe keeps the wave, so the user can open the sound in the Sound Lab (Draw wave) and keep drawing on it. Errors: `E_WRITE_OFF`, `E_ARGS`.",
            readOnly = false
        ) { a -> make(w, a) },
        McpTool(
            "edit_sound", "Edit a sound",
            "Edits one WAV of a project: trim, fade_in, fade_out, reverse, echo, normalize, volume or speed. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string"},"op":{"type":"string","enum":["trim","fade_in","fade_out","reverse","echo","normalize","volume","speed"]},"amount":{"type":"number"},"start":{"type":"number"},"end":{"type":"number"}},"required":["project","path","op"]}""",
            "trim uses start and end (0 to 1 of the length). volume and speed use amount (1 is unchanged); speed also changes the pitch. The file is replaced and its .sfx.json recipe is removed. Undo brings the old project back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.",
            readOnly = false
        ) { a -> change(w, a) }
    )
}
