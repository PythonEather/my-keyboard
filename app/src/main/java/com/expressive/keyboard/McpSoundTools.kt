package com.expressive.keyboard

import org.json.JSONObject

/* 12.2.0 beta 22, PocketLight Sound Lab: the MCP tools. No Android classes. 12.2.0 beta 23: make_sfx type custom (your own wave).
 * 12.2.0 beta 27: a safer make_sfx (capped noise, smoothed waves, powerup and whoosh) remix_sound and import_sound. */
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
        val side = recipePath(path)
        val puts = mutableListOf(path to SoundLab.wav(s))
        if (recipe != null) puts.add(side to JsonOut.write(recipe.toMap(), 2).toByteArray())
        return PluginPackage.putAll(stored, puts, if (recipe == null) listOf(side) else emptyList())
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
                wave != null -> SoundLab.safeWave(wave)
                harmonics != null -> SoundLab.harmonics(harmonics)
                shape.isNotBlank() -> SoundLab.shape(shape)
                else -> null
            }
        } catch (e: IllegalArgumentException) { bad("${e.message}.", "Shapes: ${SoundLab.SHAPES.joinToString()}. A wave needs 4 to ${SoundLab.MAX_WAVE} numbers, must not be flat and must not wiggle like static (more than ${SoundLab.MAX_WAVE_CROSSINGS} zero crossings in a cycle is refused): use harmonics or shape for a bright sound.") }
        val p = d.copy(length = n("length", d.length), pitch = n("pitch", d.pitch), punch = n("punch", d.punch),
            noise = n("noise", d.noise).coerceIn(0f, if (type == "whoosh") SoundLab.WHOOSH_NOISE_MAX else SoundLab.NOISE_MAX), decay = n("decay", d.decay), volume = n("volume", d.volume), seed = a.optInt("seed", d.seed),
            sweep = n("sweep", d.sweep).coerceIn(-1f, 1f), wave = if (type == "custom") (table ?: SoundLab.shape("sine")) else null)
        val used = PluginPackage.list(stored).map { it.path }.toSet()
        val given = a.optString("path")
        val path = if (given.isBlank()) generateSequence(1) { it + 1 }.map { "sounds/${type}_$it.wav" }.first { it !in used } else wavPath(given)
        if (path in used && !a.optBoolean("replace")) bad("\"$path\" already exists.", "Send replace: true or another path.")
        return save(w, id, stored, path, SoundLab.render(p), p)
    }

    /** 12.2.0 beta 27: a new sound from one or two WAVs that are already in the project. The sources are not changed. */
    /** Files in one import_sound call. */
    const val IMPORT_MAX_FILES = 6

    /** The most one imported sound may take as a 16-bit mono WAV. */
    const val IMPORT_MAX_BYTES = 2 * 1024 * 1024

    /** 12.2.0 beta 27, import_sound: ready-made 16-bit WAV files (as base64) go into the sounds folder, at most 44.1 kHz and 40 s, as mono. */
    private fun importSound(w: StudioWriter, a: JSONObject): String {
        writable(w)
        val (id, stored) = project(w, a)
        val list = a.optJSONArray("files") ?: bad("Missing argument \"files\".", "Send { \"files\": [ { \"name\": \"boom.wav\", \"base64\": \"...\" } ] }.")
        if (list.length() < 1 || list.length() > IMPORT_MAX_FILES) bad("Send 1 to $IMPORT_MAX_FILES files (got ${list.length()}).", "Split the sounds over several calls.")
        val folder = a.optString("folder").trim().trim('/').ifBlank { "sounds" }
        val replace = a.optBoolean("replace")
        val loop = a.optBoolean("loop")
        val used = PluginPackage.list(stored).map { it.path }.toMutableSet()
        val puts = ArrayList<Pair<String, ByteArray>>()
        val sides = ArrayList<String>()
        val lines = ArrayList<String>()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: bad("File ${i + 1} is not an object.", "Send { \"name\": \"boom.wav\", \"base64\": \"...\" }.")
            val name = o.optString("name")
            if (name.isBlank()) bad("File ${i + 1} has no name.", "Send \"name\", for example \"boom.wav\".")
            val b64 = o.optString("base64")
            if (b64.isEmpty()) bad("File \"$name\" has no \"base64\".", "Send the bytes of the WAV file as standard base64.")
            val bytes = try {
                java.util.Base64.getMimeDecoder().decode(b64.substringAfter("base64,", b64))
            } catch (e: IllegalArgumentException) {
                bad("File \"$name\": base64 is not valid.", "Send the bytes as standard base64.")
            }
            val stem = name.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_.-]"), "_").replace("..", "_").trim('.', '_').ifBlank { "sound" + (i + 1) }
            val path = wavPath("$folder/$stem.wav")
            val raw = SoundLab.readWav(bytes) ?: bad(
                "\"$name\" is not a 16-bit PCM WAV file. MP3, OGG, M4A and WAV files with another sample format cannot be read here.",
                "Convert it to a 16-bit WAV first, or ask the user to open it with Import in the Sound Lab on the phone."
            )
            if (raw.data.isEmpty()) bad("\"$name\" has no sound in it.", "Send another file.")
            if (raw.data.size.toDouble() / raw.rate > SoundLab.MAX_IMPORT_SECONDS) bad("\"$name\" is longer than ${SoundLab.MAX_IMPORT_SECONDS.toInt()} seconds.", "Send a shorter sound, or cut it first.")
            if (path in used && !replace) bad("\"$path\" already exists.", "Send replace: true to overwrite it, or another name.")
            val fitted = SoundLab.fit(raw)
            if (fitted.data.size * 2 > IMPORT_MAX_BYTES) bad("\"$name\" is more than ${IMPORT_MAX_BYTES / 1048576} MB as a 16-bit mono WAV.", "Send a shorter sound, or cut it first.")
            val s = if (loop) SoundLab.loopEnds(fitted) else fitted
            puts.add(path to SoundLab.wav(s))
            sides.add(recipePath(path))
            used += path
            val loopText = if (loop) "\nLoop length " + String.format(java.util.Locale.US, "%.3f", s.data.size.toDouble() / s.rate) + " s (${s.data.size} samples at ${s.rate} Hz), the first and last 10 ms are faded so it does not click." else ""
            lines += "$path: " + SoundLab.report(s) + loopText
        }
        val next = try { PluginPackage.putAll(stored, puts, sides) } catch (e: IllegalArgumentException) { bad("Not imported: ${e.message}", "Nothing was changed.") }
        w.save(id, stored, next)
        return "Imported ${lines.size} sound${if (lines.size == 1) "" else "s"} into $id. Use them with sound_info, remix_sound and kb.playAudio(\"path\"). The undo tool brings back the previous version.\n" +
            lines.joinToString("\n") + "\nYou cannot hear them: ask the user to press Play in the Sound Lab. Keep only sounds the user has the right to use."
    }

    private fun remix(w: StudioWriter, a: JSONObject): String {
        writable(w)
        val (id, stored) = project(w, a)
        fun n(k: String, v: Float) = a.optDouble(k, v.toDouble()).toFloat().let { if (it.isFinite()) it else v }
        fun load(raw: String, what: String): Sound {
            val p = wavPath(raw)
            val bytes = PluginPackage.bytes(stored, p)
                ?: throw McpError("E_NOT_FOUND", "No $what \"$p\" (or it is a big file on disk).", "Call sound_info for the sounds of the project.")
            return SoundLab.readWav(bytes) ?: bad("Only 16-bit WAV files can be remixed.", "Open \"$p\" in the Sound Lab and save it as WAV.")
        }
        val source = wavPath(a.optString("path"))
        val base = load(source, "sound")
        val layerPath = a.optString("layer")
        val layer = if (layerPath.isBlank()) null else load(layerPath, "layer sound")
        val used = PluginPackage.list(stored).map { it.path }.toSet()
        val given = a.optString("out")
        val path = if (given.isBlank()) generateSequence(1) { it + 1 }.map { source.removeSuffix(".wav") + "_remix" + it + ".wav" }.first { it !in used } else wavPath(given)
        if (path in used && !a.optBoolean("replace")) bad("\"$path\" already exists.", "Send replace: true or another out path.")
        val out = try {
            SoundLab.mix(base, n("pitch", 1f), n("volume", 1f), layer, n("layer_pitch", 1f), n("layer_volume", 0.8f), n("layer_delay", 0f))
        } catch (e: IllegalArgumentException) { bad("${e.message}.", "The sound may be empty.") }
        return save(w, id, stored, path, out, null)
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
            "Makes a sound effect with the Sound Lab synth and saves it as a WAV in the project: a preset (jump, laser, hit, explosion, coin, click, powerup, whoosh) or type custom, which plays a wave you define. Use this for game sounds instead of generating samples in kb code. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"type":{"type":"string","enum":["jump","laser","hit","explosion","coin","click","powerup","whoosh","custom"]},"path":{"type":"string"},"length":{"type":"number"},"pitch":{"type":"number"},"punch":{"type":"number"},"noise":{"type":"number"},"decay":{"type":"number"},"volume":{"type":"number"},"seed":{"type":"integer"},"sweep":{"type":"number"},"wave":{"type":"array","items":{"type":"number"}},"harmonics":{"type":"array","items":{"type":"number"}},"shape":{"type":"string","enum":["sine","square","saw","triangle","pulse"]},"replace":{"type":"boolean"}},"required":["project","type"]}""",
            "length is in seconds (up to 10). pitch, punch, decay and volume are 0 to 1. noise is 0 to 0.7 (0.9 for whoosh); more is cut down, because pure noise is the sound of a TV with no signal. Leave them out for the preset. The recipe is kept beside the sound as .sfx.json. For type custom send the wave as one of: `wave` (the points of one cycle, 4 to 512 numbers from -1 to 1; it is smoothed, centred and scaled for you, must not be flat and is refused when it crosses zero more than 40 times in a cycle, because that is static), `harmonics` (1 to 16 strengths of sine waves, the first is the pitch itself, the next twice that, and so on) or `shape` (sine, square, saw, triangle, pulse); with none of them it plays a sine. The wave repeats at the pitch (0 is low, 1 is high), and sweep (-1 to 1) slides the pitch down or up by two octaves over the length. wave, harmonics, shape and sweep only work with type custom. The recipe keeps the wave, so the user can open the sound in the Sound Lab (Draw wave) and keep drawing on it. Errors: `E_WRITE_OFF`, `E_ARGS`.",
            readOnly = false
        ) { a -> make(w, a) },
        McpTool(
            "edit_sound", "Edit a sound",
            "Edits one WAV of a project: trim, fade_in, fade_out, reverse, echo, normalize, volume or speed. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string"},"op":{"type":"string","enum":["trim","fade_in","fade_out","reverse","echo","normalize","volume","speed"]},"amount":{"type":"number"},"start":{"type":"number"},"end":{"type":"number"}},"required":["project","path","op"]}""",
            "trim uses start and end (0 to 1 of the length). volume and speed use amount (1 is unchanged); speed also changes the pitch. The file is replaced and its .sfx.json recipe is removed. Undo brings the old project back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.",
            readOnly = false
        ) { a -> change(w, a) },
        McpTool(
            "remix_sound", "Remix sounds from the library",
            "Makes a new sound from a WAV that is already in the project: it changes the pitch and the volume and can lay a second WAV over it. The first file is not changed. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string"},"out":{"type":"string"},"pitch":{"type":"number"},"volume":{"type":"number"},"layer":{"type":"string"},"layer_pitch":{"type":"number"},"layer_volume":{"type":"number"},"layer_delay":{"type":"number"},"replace":{"type":"boolean"}},"required":["project","path"]}""",
            "path is the sound to start from, a .wav in the project (call sound_info to see which ones there are, and pick by file name). pitch is a ratio from 0.5 to 2 (2 is one octave up and half as long) and volume is 0 to 2. layer is a second .wav that is mixed on top, with layer_pitch (0.5 to 2), layer_volume (0 to 2, default 0.8) and layer_delay (seconds, 0 to 1). out is the new file (default: the name of path with _remix and a number); a file that exists is an error unless you send replace: true. The result is cut down to a peak of 0.95 when it would be louder, so it cannot clip. Sounds made from real recordings never turn into static this way, which is why a library of WAV files is the safest source. The sources change only when out is one of them. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.",
            readOnly = false
        ) { a -> remix(w, a) },
        McpTool(
            "import_sound", "Import ready-made WAV sounds",
            "Adds ready-made 16-bit WAV sounds to the project's sounds folder, so remix_sound and kb.playAudio can use them. Stereo is mixed to mono, a rate above 44.1 kHz is lowered to it, and a sound longer than 40 s is refused. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"files":{"type":"array","items":{"type":"object","properties":{"name":{"type":"string"},"base64":{"type":"string"}},"required":["name","base64"]}},"folder":{"type":"string"},"replace":{"type":"boolean"},"loop":{"type":"boolean"}},"required":["project","files"]}""",
            "Send each WAV as base64 with a name, for example { \"name\": \"coin_soft.wav\", \"base64\": \"...\" }. The file is saved as sounds/coin_soft.wav (letters, digits, _ . and - only; other characters become _). folder is another folder than sounds. loop: true fades the first and last 10 ms so the sound can be looped without a click, and the answer gives the loop length. Only 16-bit PCM WAV is read: convert an MP3, OGG or M4A to WAV first, or ask the user to open it with Import in the Sound Lab. A sound longer than 40 s, or over 2 MB as a 16-bit mono WAV, is refused. Up to 6 files in one call, and about 700 KB of files, because the request body is limited to 1 MB and base64 adds a third. A name that is already used is an error unless replace is true, and then a recipe (.sfx.json) beside it is dropped. Nothing is saved when one file is refused. Only use sounds the user has the right to use: ask for the licence of a pack you did not make. The answer measures each sound like sound_info does. undo brings back the previous version.",
            readOnly = false
        ) { a -> importSound(w, a) }
    )
}
