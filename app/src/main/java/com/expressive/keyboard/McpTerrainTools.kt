package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject

/*
 * 12.2.0 beta 31, PocketLight terrain: the MCP tools.
 *
 *  - terrain_info reads the terrain files of a project (size, heights, slope, a picture in digits). It changes nothing.
 *  - make_terrain makes hills, flat, island or valley land; import_heightmap makes land from a grey picture of the project;
 *    edit_terrain changes the heights with brush strokes. They write terrain/<name>.json, need the Write switch and keep the old project for undo.
 *  - import_texture puts ready-made pictures (base64) into the project, for a height map or a ground picture.
 *
 * The picture reader is the phone's own ([HeightMapDecoder]); a test puts another one in [decoder]. No other Android class here.
 */
internal object McpTerrains {
    /** Reads a picture as a grey picture. Only a test changes it. */
    var decoder: (ByteArray) -> GrayPicture? = { HeightMapDecoder.decode(it) }

    /** Terrain files listed by one terrain_info call without a path. */
    const val MAX_SHOWN = 12

    /** Points one terrain_info call may read. */
    const val MAX_POINTS = 20

    /** Strokes one edit_terrain call may carry. */
    const val MAX_STROKES = 100

    /** Pictures in one import_texture call. */
    const val IMPORT_MAX_FILES = 4

    /** The most one imported picture may be, in bytes (the request body is limited to 1 MB, and base64 adds a third). */
    const val IMPORT_MAX_BYTES = 700_000

    private const val MAX_SIZE_M = 5000f

    private fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    private fun project(w: StudioWriter, a: JSONObject): Pair<String, String> {
        val id = a.optString("project")
        if (id.isBlank()) bad("Missing argument \"project\".", "Add \"project\" (a string). Call list_projects for the ids.")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids. Built-in plugins cannot be read this way.")
        return id to stored
    }

    private fun writable(w: StudioWriter) {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
    }

    /** A number argument: null when it is not given, an E_ARGS error when it is not a number. */
    private fun number(o: JSONObject, key: String): Double? {
        if (!o.has(key) || o.isNull(key)) return null
        val v = (o.opt(key) as? Number)?.toDouble()
        if (v == null || !v.isFinite()) bad("\"$key\" must be a number.", "Send \"$key\" as a number, for example 10.")
        return v
    }

    private fun floatArg(o: JSONObject, key: String, def: Float, min: Float, max: Float): Float {
        val v = number(o, key) ?: return def
        if (v < min || v > max) bad("\"$key\" must be from ${fmt(min)} to ${fmt(max)} (got ${fmt(v.toFloat())}).", "Send a number in that range.")
        return v.toFloat()
    }

    private fun intArg(o: JSONObject, key: String, def: Int, min: Int, max: Int): Int {
        val v = number(o, key) ?: return def
        if (v != Math.floor(v) || v < min || v > max) bad("\"$key\" must be a whole number from $min to $max (got ${fmt(v.toFloat())}).", "Send a whole number in that range.")
        return v.toInt()
    }

    private fun fmt(f: Float): String {
        val s = String.format(java.util.Locale.US, "%.2f", f).trimEnd('0').trimEnd('.')
        return if (s == "-0" || s.isEmpty()) "0" else s
    }

    private fun uvOf(a: JSONObject): Boolean = when (val u = a.optString("uv", "tile")) {
        "tile" -> false
        "stretch" -> true
        else -> bad("\"uv\" must be \"tile\" or \"stretch\" (got \"$u\").", "tile repeats a picture every 8 metres, stretch puts one picture over the whole terrain.")
    }

    /** The path for a new terrain file: terrain/<name>.json, a free one when [a] names none. */
    private fun newPath(a: JSONObject, existing: Set<String>, fallbackName: String): String {
        val wanted = a.optString("path")
        if (wanted.isBlank()) return Terrain.freePath(a.optString("name").ifBlank { fallbackName }, existing)
        val clean = PluginPackage.cleanPath(wanted) ?: bad("\"$wanted\" is not a valid file name.", "Use letters, digits, _ . - and / only, for example terrain/hills.json.")
        if (!Terrain.isTerrainPath(clean)) bad("\"path\" must look like terrain/<name>.json (got \"$clean\").", "For example terrain/hills.json.")
        if (clean in existing && !a.optBoolean("replace", false)) bad("\"$clean\" already exists.", "Send replace: true to replace it (undo brings the old project back), or leave path out for a free name.")
        return clean
    }

    /** An existing terrain file of the project, read. */
    private fun readTerrain(stored: String, rawPath: String): Pair<String, Terrain.Data> {
        if (rawPath.isBlank()) bad("Missing argument \"path\".", "Send the terrain file, for example terrain/hills.json.")
        val path = PluginPackage.cleanPath(rawPath) ?: bad("\"$rawPath\" is not a valid file name.", "For example terrain/hills.json.")
        if (!Terrain.isTerrainPath(path)) bad("\"$path\" is not a terrain file name.", "A terrain file looks like terrain/<name>.json.")
        val text = PluginPackage.read(stored, path) ?: throw McpError("E_NOT_FOUND", "No terrain file \"$path\" in this project.", "Call terrain_info without path for the terrain files, or make one with make_terrain.")
        val problems = ArrayList<String>()
        val d = Terrain.parse(path, text, problems) ?: bad("\"$path\" cannot be used: ${problems.firstOrNull() ?: "it is not a terrain file"}", "Fix the file or make a new one with make_terrain.")
        return path to d
    }

    private fun report(d: Terrain.Data, path: String): String =
        "$path: ${d.resX} x ${d.resZ} points, ${fmt(d.sizeX)} x ${fmt(d.sizeZ)} m (a point every ${fmt(d.stepX)} m), heights ${fmt(d.minH())} to ${fmt(d.maxH())} m, " +
            "steepest slope ${fmt(Terrain.steepestSlope(d))} degrees. " + (if (d.uvStretch) "A picture covers the whole terrain." else "A picture repeats every 8 m.")

    private fun describe(d: Terrain.Data, path: String): String =
        report(d, path) + "\nHeights as digits (0 lowest, 9 highest, the top row is the -z edge, the left column the -x edge):\n" + TerrainImport.sketch(d)

    private fun howToUse(path: String): String =
        "To use it, name it in the models of a scene file and add an object with that model (read_docs pocketlight, Terrain files). A script reads the ground with kb.terrainHeight, kb.terrainNormal and kb.terrainSlope(\"$path\", x, z)."

    /** Writes [d] to [path] and keeps the old project for undo. */
    private fun put(w: StudioWriter, id: String, stored: String, path: String, d: Terrain.Data) {
        val saved = try {
            PluginPackage.putBytes(stored, path, Terrain.toText(d).toByteArray(Charsets.UTF_8), replace = true)
        } catch (e: IllegalArgumentException) {
            bad("Not saved: ${e.message}", "Nothing was changed.")
        }
        w.save(id, stored, saved)
    }

    private fun colorOf(a: JSONObject, d: Terrain.Data) {
        val raw = a.optString("color")
        if (raw.isBlank()) return
        val c = TextureMaker.parseColor(raw) ?: bad("\"color\" must look like #RRGGBB.", "For example \"#4D8C40\".")
        d.color[0] = ((c shr 16) and 255) / 255f
        d.color[1] = ((c shr 8) and 255) / 255f
        d.color[2] = (c and 255) / 255f
    }

    private fun terrainInfo(w: StudioWriter, a: JSONObject): String {
        val (_, stored) = project(w, a)
        val wanted = a.optString("path")
        if (wanted.isBlank()) {
            val files = PluginPackage.list(stored).map { it.path }.filter { Terrain.isTerrainPath(it) }
            if (files.isEmpty()) return "This project has no terrain files. Make one with make_terrain, or from a picture with import_heightmap."
            val out = ArrayList<String>()
            for (p in files.take(MAX_SHOWN)) {
                val problems = ArrayList<String>()
                val d = PluginPackage.read(stored, p)?.let { Terrain.parse(p, it, problems) }
                out += if (d != null) report(d, p) else "$p: cannot be used (${problems.firstOrNull() ?: "it could not be read"})"
            }
            if (files.size > MAX_SHOWN) out += "${files.size - MAX_SHOWN} more terrain files are not shown. Send path to look at one."
            return out.joinToString("\n")
        }
        val (path, d) = readTerrain(stored, wanted)
        val lines = ArrayList<String>()
        lines += describe(d, path)
        val at = a.optJSONArray("at")
        if (at != null) {
            if (at.length() > MAX_POINTS) bad("at has ${at.length()} points; the most is $MAX_POINTS.", "Send fewer points, or call again.")
            val one = floatArrayOf(1f, 1f, 1f)
            val origin = floatArrayOf(0f, 0f, 0f)
            for (i in 0 until at.length()) {
                val pt = at.optJSONArray(i)
                val x = (pt?.opt(0) as? Number)?.toFloat()
                val z = (pt?.opt(1) as? Number)?.toFloat()
                if (x == null || z == null || !x.isFinite() || !z.isFinite()) bad("Point ${i + 1} of at must be [x, z], two numbers.", "For example [10, -4].")
                val h = Terrain.worldHeight(d, x, z, origin, one)
                val n = Terrain.worldNormal(d, x, z, origin, one)
                val s = Terrain.worldSlope(d, x, z, origin, one)
                lines += if (h == null || n == null || s == null) "(${fmt(x)}, ${fmt(z)}): outside the terrain"
                else "(${fmt(x)}, ${fmt(z)}): height ${fmt(h)} m, slope ${fmt(s)} degrees, normal (${fmt(n[0])}, ${fmt(n[1])}, ${fmt(n[2])})"
            }
        }
        return lines.joinToString("\n")
    }

    private fun makeTerrain(w: StudioWriter, a: JSONObject): String {
        writable(w)
        return synchronized(w) {
            val (id, stored) = project(w, a)
            val shapeName = a.optString("shape", "hills")
            val shape = when (shapeName) {
                "hills" -> Terrain.SHAPE_HILLS
                "flat" -> Terrain.SHAPE_FLAT
                "island" -> Terrain.SHAPE_ISLAND
                "valley" -> Terrain.SHAPE_VALLEY
                else -> bad("\"shape\" must be hills, flat, island or valley (got \"$shapeName\").", "Leave it out for hills.")
            }
            val size = floatArg(a, "size", 64f, 1f, MAX_SIZE_M)
            val res = intArg(a, "res", 65, Terrain.MIN_RES, Terrain.MAX_RES)
            val height = floatArg(a, "height", 10f, 0f, 1000f)
            val rough = floatArg(a, "roughness", 0.5f, 0f, 1f)
            val seed = intArg(a, "seed", 1, 0, Int.MAX_VALUE)
            val stretch = uvOf(a)
            val existing = PluginPackage.list(stored).map { it.path }.toSet()
            val path = newPath(a, existing, shapeName)
            val d = Terrain.create(a.optString("name").ifBlank { shapeName }, size, res, height, rough, seed, shape)
            d.uvStretch = stretch
            colorOf(a, d)
            put(w, id, stored, path, d)
            "Made " + describe(d, path) + "\n" + howToUse(path) + "\nThe undo tool brings back the previous version."
        }
    }

    private fun importHeightmap(w: StudioWriter, a: JSONObject): String {
        writable(w)
        return synchronized(w) {
            val (id, stored) = project(w, a)
            val rawPic = a.optString("picture")
            if (rawPic.isBlank()) bad("Missing argument \"picture\".", "Send the path of a picture of the project, for example textures/hills.png. Put one there with import_texture first.")
            val picPath = PluginPackage.cleanPath(rawPic) ?: bad("\"$rawPic\" is not a valid file name.", "For example textures/hills.png.")
            if (!TextureInspector.isPicture(picPath)) bad("\"$picPath\" is not a picture (.png, .jpg, .jpeg or .webp).", "Send a picture file of the project.")
            if (PluginPackage.list(stored).none { it.path == picPath }) throw McpError("E_NOT_FOUND", "No picture \"$picPath\" in this project.", "Call list_files, or put the picture there with import_texture.")
            val bytes = PluginPackage.bytes(stored, picPath)
                ?: throw McpError("E_NOT_FOUND", "\"$picPath\" is a big file kept on disk, so it cannot be read here.", "Use a smaller picture, or ask the user to import it with Import height map in the Studio's Terrain panel.")
            val pic = (try { decoder(bytes) } catch (e: Exception) { null })
                ?: bad("\"$picPath\" could not be read as a picture.", "Use a .png, .jpg or .webp file that opens on the phone.")
            val size = floatArg(a, "size", 64f, 1f, MAX_SIZE_M)
            val sizeZ = floatArg(a, "size_z", size, 1f, MAX_SIZE_M)
            val res = intArg(a, "res", 129, Terrain.MIN_RES, Terrain.MAX_RES)
            val high = floatArg(a, "height", 10f, -1000f, 1000f)
            val low = floatArg(a, "low", 0f, -1000f, 1000f)
            val smooth = intArg(a, "smooth", 1, 0, TerrainImport.MAX_SMOOTH)
            val stem = picPath.substringAfterLast('/').substringBeforeLast('.')
            val existing = PluginPackage.list(stored).map { it.path }.toSet()
            val path = newPath(a, existing, stem)
            val d = TerrainImport.fromPicture(pic, a.optString("name").ifBlank { stem }, size, sizeZ, res, low, high, a.optBoolean("invert", false), smooth, uvOf(a))
            put(w, id, stored, path, d)
            "Made " + describe(d, path) + "\nFrom $picPath (${pic.width} x ${pic.height} pixels). A picture has 256 grey levels, so the heights move in steps of " +
                fmt(Math.abs(high - low) / 255f) + " m before smoothing ($smooth pass${if (smooth == 1) "" else "es"}).\n" + howToUse(path) + "\nThe undo tool brings back the previous version."
        }
    }

    private fun editTerrain(w: StudioWriter, a: JSONObject): String {
        writable(w)
        return synchronized(w) {
            val (id, stored) = project(w, a)
            val (path, d) = readTerrain(stored, a.optString("path"))
            val list = a.optJSONArray("strokes") ?: bad("Missing argument \"strokes\".", "Send a list, for example [{\"kind\":\"raise\",\"x\":0,\"z\":0,\"radius\":10,\"amount\":3}].")
            if (list.length() < 1 || list.length() > MAX_STROKES) bad("Send 1 to $MAX_STROKES strokes (got ${list.length()}).", "Split the work over several calls.")
            var changed = 0
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: bad("Stroke ${i + 1} is not an object.", "Send { \"kind\": \"raise\", \"x\": 0, \"z\": 0 }.")
                val kindName = o.optString("kind")
                val kind = when (kindName) {
                    "raise" -> Terrain.BRUSH_RAISE
                    "lower" -> Terrain.BRUSH_LOWER
                    "smooth" -> Terrain.BRUSH_SMOOTH
                    "flatten" -> Terrain.BRUSH_FLATTEN
                    "dig" -> Terrain.BRUSH_DIG
                    "fill" -> Terrain.BRUSH_FILL
                    else -> bad("Stroke ${i + 1}: \"kind\" must be raise, lower, smooth, flatten, dig or fill (got \"$kindName\").", "Send kind as one of those words.")
                }
                val x = (number(o, "x") ?: bad("Stroke ${i + 1} has no \"x\".", "x and z are metres from the centre of the terrain.")).toFloat()
                val z = (number(o, "z") ?: bad("Stroke ${i + 1} has no \"z\".", "x and z are metres from the centre of the terrain.")).toFloat()
                val radius = floatArg(o, "radius", 8f, 0.5f, 5000f)
                val did = when (kind) {
                    Terrain.BRUSH_RAISE, Terrain.BRUSH_LOWER, Terrain.BRUSH_DIG, Terrain.BRUSH_FILL -> Terrain.brush(d, kind, x, z, radius, 1f, floatArg(o, "amount", 1f, 0f, 1000f), 0f)
                    Terrain.BRUSH_SMOOTH -> Terrain.brush(d, kind, x, z, radius, floatArg(o, "strength", 0.5f, 0f, 1f), 0f, 0f)
                    else -> {
                        val level = (number(o, "level") ?: bad("Stroke ${i + 1} (flatten) has no \"level\".", "level is the height in metres to pull the ground toward.")).toFloat()
                        Terrain.brush(d, kind, x, z, radius, floatArg(o, "strength", 1f, 0f, 1f), 0f, level)
                    }
                }
                if (did) changed++
            }
            put(w, id, stored, path, d)
            "Edited $path: $changed of ${list.length()} strokes changed the ground.\n" + describe(d, path) + "\nThe undo tool brings back the previous version."
        }
    }

    /** "png", "jpg" or "webp" from the first bytes of a file, else null. */
    private fun pictureKind(b: ByteArray): String? {
        if (b.size >= 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte()) return "png"
        if (b.size >= 4 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte()) return "jpg"
        if (b.size >= 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP") return "webp"
        return null
    }

    private fun importTexture(w: StudioWriter, a: JSONObject): String {
        writable(w)
        return synchronized(w) {
            val (id, stored) = project(w, a)
            val list: JSONArray = a.optJSONArray("files") ?: bad("Missing argument \"files\".", "Send { \"files\": [ { \"name\": \"ground.png\", \"base64\": \"...\" } ] }.")
            if (list.length() < 1 || list.length() > IMPORT_MAX_FILES) bad("Send 1 to $IMPORT_MAX_FILES files (got ${list.length()}).", "Split the pictures over several calls.")
            val folder = a.optString("folder").trim().trim('/').ifBlank { "textures" }
            val replace = a.optBoolean("replace")
            val used = PluginPackage.list(stored).map { it.path }.toMutableSet()
            val puts = ArrayList<Pair<String, ByteArray>>()
            val lines = ArrayList<String>()
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: bad("File ${i + 1} is not an object.", "Send { \"name\": \"ground.png\", \"base64\": \"...\" }.")
                val name = o.optString("name")
                if (name.isBlank()) bad("File ${i + 1} has no name.", "Send \"name\", for example \"ground.png\".")
                val b64 = o.optString("base64")
                if (b64.isEmpty()) bad("File \"$name\" has no \"base64\".", "Send the bytes of the picture as standard base64.")
                val bytes = try {
                    java.util.Base64.getMimeDecoder().decode(b64.substringAfter("base64,", b64))
                } catch (e: IllegalArgumentException) {
                    bad("File \"$name\": base64 is not valid.", "Send the bytes as standard base64.")
                }
                if (bytes.size > IMPORT_MAX_BYTES) bad("\"$name\" is ${bytes.size / 1000} KB, more than the ${IMPORT_MAX_BYTES / 1000} KB limit.", "Make the picture smaller first (a height map of 512 x 512 is plenty).")
                val kind = pictureKind(bytes) ?: bad("\"$name\" is not a .png, .jpg or .webp picture.", "Convert it first. Other picture types cannot be read here.")
                val stem = name.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_.-]"), "_").replace("..", "_").trim('.', '_').ifBlank { "picture" + (i + 1) }
                val path = PluginPackage.cleanPath("$folder/$stem.$kind") ?: bad("\"$folder/$stem.$kind\" is not a valid file name.", "Use letters, digits, _ . - and / only in folder.")
                if (path in used && !replace) bad("\"$path\" already exists.", "Send replace: true to overwrite it, or another name.")
                puts.add(path to bytes)
                used += path
                lines += TextureInspector.inspect(path, bytes)?.lines()?.joinToString("\n") ?: "$path: $kind file ${ModelReport.sizeText(bytes.size)}. The size could not be read from its header."
            }
            val next = try { PluginPackage.putAll(stored, puts) } catch (e: IllegalArgumentException) { bad("Not imported: ${e.message}", "Nothing was changed.") }
            w.save(id, stored, next)
            "Imported ${lines.size} picture${if (lines.size == 1) "" else "s"} into $id. Use one as a height map with import_heightmap, or on an object with set_object_texture. The undo tool brings back the previous version.\n" +
                lines.joinToString("\n") + "\nKeep only pictures the user has the right to use."
        }
    }

    private fun resetDug(w: StudioWriter, a: JSONObject): String {
        writable(w)
        val (id, stored) = project(w, a)
        val (path, _) = readTerrain(stored, a.optString("path"))
        if (DugTerrain.root == null) bad("The game has not run since the app started.", "Call play_project once, then try again.")
        DugTerrain.wipe(id, path)?.let { PluginPhysics.terrainChanged(id, it, 0f, 0f, 0f, 10_000f) }
        GlSupport.touchScenes(id)
        return "Removed the holes dug in $path while playing. The terrain file is unchanged."
    }

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "terrain_info", "Look at a terrain",
            "Reads the terrain files of a project (terrain/<name>.json): size, points, lowest and highest ground, the steepest slope and a small picture of the heights in digits. With at it also gives the height, slope and normal at points. It changes nothing.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"One terrain file, for example terrain/hills.json."},"at":{"type":"array","items":{"type":"array","items":{"type":"number"}},"description":"Points [x, z] in metres from the centre of the terrain."}},"required":["project"]}""",
            "Use it to see land you cannot look at. Without path it lists up to 12 terrain files. With path it reports one terrain and draws it as 16 rows of 16 digits: 0 is the lowest ground and 9 the highest, the top row is the -z edge and the left column the -x edge. at is a list of up to 20 points, each [x, z] in metres from the centre of the terrain (read with the terrain at the origin and size 1). Each point gives the ground height, the slope in degrees (0 is flat, 90 is a wall) and the normal, or says that it is outside the terrain. Needs no Write switch.",
            readOnly = true
        ) { a -> terrainInfo(w, a) },
        McpTool(
            "make_terrain", "Make a terrain",
            "Makes a terrain file (terrain/<name>.json): hills, flat, island or valley land with a size, a number of points and a highest point. The same seed gives the same land. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"shape":{"type":"string","enum":["hills","flat","island","valley"]},"size":{"type":"number"},"res":{"type":"integer"},"height":{"type":"number"},"roughness":{"type":"number"},"seed":{"type":"integer"},"color":{"type":"string"},"uv":{"type":"string","enum":["tile","stretch"]},"name":{"type":"string"},"path":{"type":"string"},"replace":{"type":"boolean"}},"required":["project"]}""",
            "shape is hills (the default), flat, island or valley. size is the metres across, 1 to 5000 (default 64). res is the points on a side, 2 to 400 (default 65); every point is a vertex, so 129 points make about 16,600 vertices. height is the highest point in metres (default 10). roughness is 0 to 1 (default 0.5) and seed a whole number (default 1). color is #RRGGBB for the ground. uv is tile (a picture repeats every 8 metres, the default) or stretch (one picture covers the whole terrain). Without path the file is terrain/<name>.json, with a number added when the name is taken; with path you choose the file, and a file that is already there is only replaced when you send replace: true. The answer reports the land and draws it in digits. To use it, name it in the models of a scene file (read_docs pocketlight, Terrain files) and add an object that uses that model; a picture goes on it with set_object_texture. undo brings back the previous version. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.",
            readOnly = false
        ) { a -> makeTerrain(w, a) },
        McpTool(
            "import_heightmap", "Make a terrain from a height map picture",
            "Makes a terrain file from a grey picture of the project (.png, .jpg or .webp): black is the lowest ground and white the highest. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"picture":{"type":"string"},"size":{"type":"number"},"size_z":{"type":"number"},"res":{"type":"integer"},"height":{"type":"number"},"low":{"type":"number"},"invert":{"type":"boolean"},"smooth":{"type":"integer"},"uv":{"type":"string","enum":["tile","stretch"]},"name":{"type":"string"},"path":{"type":"string"},"replace":{"type":"boolean"}},"required":["project","picture"]}""",
            "picture is the path of a picture of the project, for example textures/hills.png; put one there first with import_texture or the Textures button of the Files tab. The top of the picture becomes the -z edge of the terrain and the left of the picture the -x edge. size is the metres across (default 64) and size_z the other side (default the same as size). res is the points on a side, 2 to 400 (default 129); a picture larger than 1024 pixels on a side is read at a smaller size. height is the height of white in metres (default 10) and low the height of black (default 0); invert swaps them. smooth is 0 to 8 light blur passes (default 1): a picture has only 256 grey levels, so a tall terrain shows steps, and smoothing rounds them. uv is tile or stretch as in make_terrain; stretch lets a ground picture cover the whole land. name, path and replace work as in make_terrain. The answer reports the land and draws it in digits. undo brings back the previous version. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.",
            readOnly = false
        ) { a -> importHeightmap(w, a) },
        McpTool(
            "edit_terrain", "Shape a terrain with strokes",
            "Changes the heights of a terrain file with brush strokes: raise, lower, smooth or flatten. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string"},"strokes":{"type":"array","items":{"type":"object","properties":{"kind":{"type":"string","enum":["raise","lower","smooth","flatten","dig","fill"]},"x":{"type":"number"},"z":{"type":"number"},"radius":{"type":"number"},"amount":{"type":"number"},"strength":{"type":"number"},"level":{"type":"number"}},"required":["kind","x","z"]}}},"required":["project","path","strokes"]}""",
            "path is the terrain file. strokes is a list of up to 100 strokes, applied in order: { kind, x, z, radius, amount, strength, level }. x and z are metres from the centre of the terrain. kind is dig or fill (a hole or heap with a flat middle, amount in metres), raise or lower (amount is the metres moved at the centre of the stroke, default 1), smooth (strength 0 to 1, default 0.5) or flatten (level is the height to pull toward, required; strength 0 to 1, default 1). radius is in metres (default 8) and a stroke fades out toward its edge. The file is written again with the same size, points, colour and uv. The answer says how many strokes changed the ground and draws the land in digits. undo brings back the previous version. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.",
            readOnly = false
        ) { a -> editTerrain(w, a) },
        McpTool(
            "reset_dug_terrain", "Remove dug holes",
            "Removes the holes and heaps a game made in a terrain while it was played (kb.terrainDig). The terrain file is not changed. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string"}},"required":["project","path"]}""",
            "path is the terrain file. The saved holes of that terrain are deleted, so the next look shows the land as the file has it. This cannot be undone. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.",
            readOnly = false
        ) { a -> resetDug(w, a) },
        McpTool(
            "import_texture", "Import pictures",
            "Adds ready-made pictures (.png, .jpg or .webp) to the project's textures folder, sent as base64. A height map or a ground picture can come this way. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"files":{"type":"array","items":{"type":"object","properties":{"name":{"type":"string"},"base64":{"type":"string"}},"required":["name","base64"]}},"folder":{"type":"string"},"replace":{"type":"boolean"}},"required":["project","files"]}""",
            "Send each picture as base64 with a name, for example { name: 'ground.png', base64: '...' }. The kind of picture is read from the first bytes of the file and the file gets the matching ending (.png, .jpg or .webp), so a wrong ending in the name does not matter. Only letters, digits, _ . and - are kept in the name. folder is another folder than textures. Up to 4 files in one call, and about 700 KB of files, because the request body is limited to 1 MB and base64 adds a third; a file over 700,000 bytes is refused. A name that is already used is an error unless replace is true. Nothing is saved when one file is refused. The answer gives the size in pixels and what the picture costs, as texture_info does. Use a picture as a height map with import_heightmap, or on an object with set_object_texture. Only use pictures the user has the right to use. undo brings back the previous version. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.",
            readOnly = false
        ) { a -> importTexture(w, a) }
    )
}
