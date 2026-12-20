package com.expressive.keyboard

import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * 12.2.0 beta 85, PocketLight Textures: MCP tools that make pictures for an AI that cannot paint.
 *
 *  - generate_texture draws a whole picture set for one material from a preset and a seed (TextureGen): colour, a normal map made from
 *    the height, roughness or gloss, metallic, occlusion, glow and packed ORM or RMA pictures. It can put the colour and the normal map
 *    on a material slot of a scene file in the same call. It needs the Write switch, keeps the old project for undo (one step for the
 *    whole call) and does not replace a file unless it is told to.
 *  - stamp_texture draws rect, circle, line, rivets, panel lines, mud and text onto a PNG of the project.
 *  - view_texture sends a PNG of the project back as an image, repeated to check the seams. It changes nothing.
 *
 * No Android classes here, so it is unit-tested on a plain JVM. The list of tools is at the end of the file.
 */
internal object McpTextureGen {
    const val MAX_PALETTE = 8
    const val MAX_STAMPS = 40
    const val MAX_TEXT = 16
    const val PREVIEW_SIDE = 256

    private val MAP_NAMES = listOf("albedo", "normal", "roughness", "metallic", "ao", "emissive", "orm", "rma")

    /** The maps that are only pictures: no material field of the engine reads them. */
    private val LOOSE_MAPS = setOf("roughness", "metallic", "ao", "emissive", "orm", "rma")

    private fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    private fun writeOff(): Nothing = throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")

    // ------------------------------------------------------------------------------------------------ arguments

    private fun intArg(a: JSONObject, key: String, def: Int, lo: Int, hi: Int): Int {
        if (!a.has(key) || a.isNull(key)) return def
        val v = a.optInt(key, Int.MIN_VALUE)
        if (v < lo || v > hi) bad("\"$key\" must be a whole number from $lo to $hi.", "For example $def.")
        return v
    }

    private fun numArg(a: JSONObject, key: String, def: Double, lo: Double, hi: Double): Double {
        if (!a.has(key) || a.isNull(key)) return def
        val v = a.optDouble(key, Double.NaN)
        if (v.isNaN() || v < lo || v > hi) bad("\"$key\" must be a number from $lo to $hi.", "For example $def.")
        return v
    }

    private fun stemOf(name: String): String =
        name.substringAfterLast('/').substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').take(40).ifEmpty { "texture" }

    private fun suffixOf(map: String, gloss: Boolean): String = when (map) {
        "albedo" -> ""
        "normal" -> "_n"
        "roughness" -> if (gloss) "_g" else "_r"
        "metallic" -> "_m"
        "ao" -> "_ao"
        "emissive" -> "_e"
        "orm" -> "_orm"
        else -> "_rma"
    }

    /** `textures/<name>` with _2, _3 ... added while any of the files of the set already exists. */
    private fun freeStem(name: String, maps: Collection<String>, gloss: Boolean, existing: Set<String>): String {
        val stem = stemOf(name)
        var base = "${TextureMaker.FOLDER}$stem"
        var n = 2
        while (maps.any { (base + suffixOf(it, gloss) + ".png") in existing }) {
            base = "${TextureMaker.FOLDER}${stem}_$n"
            n++
        }
        return base
    }

    private fun imageTag(png: ByteArray): String = "\n[[image:image/png;base64," + java.util.Base64.getEncoder().encodeToString(png) + "]]"

    // ------------------------------------------------------------------------------------------------ generate_texture

    fun generateTexture(w: StudioWriter, a: JSONObject): String {
        if (!w.allowed()) writeOff()
        return synchronized(w) {
            val (id, stored) = McpMaterials.project(w, a)
            val preset = a.optString("preset")
            if (preset !in TextureGen.PRESETS) bad("\"preset\" must be one of: ${TextureGen.PRESETS.joinToString(", ")}.", "For example \"brick\".")
            val width = TextureGen.roundPow2(intArg(a, "width", 256, TextureGen.MIN_SIDE, TextureGen.MAX_SIDE))
            val height = TextureGen.roundPow2(intArg(a, "height", 256, TextureGen.MIN_SIDE, TextureGen.MAX_SIDE))
            val resized = (a.has("width") && a.optInt("width") != width) || (a.has("height") && a.optInt("height") != height)
            val seed = a.optInt("seed", 1)
            val scale = intArg(a, "scale", TextureGen.defaultScale(preset), 1, 64)
            val tileX = intArg(a, "tile_x", 1, 1, 8)
            val tileY = intArg(a, "tile_y", 1, 1, 8)
            val strength = numArg(a, "normal_strength", 2.0, 0.1, 10.0).toFloat()
            val gloss = a.optBoolean("gloss", false)

            val given = ArrayList<Int>()
            a.optJSONArray("palette")?.let { arr ->
                if (arr.length() > MAX_PALETTE) bad("\"palette\" holds at most $MAX_PALETTE colours.", "Send fewer colours.")
                for (i in 0 until arr.length()) {
                    given += TextureMaker.parseColor(arr.optString(i)) ?: bad("Colour ${i + 1} of \"palette\" must look like #RRGGBB.", "For example \"#8B4A2B\".")
                }
            }
            val def = TextureGen.defaultPalette(preset)
            val size = if (preset == "camo") max(def.size, given.size) else def.size
            val palette = IntArray(size) { i -> if (i < given.size) given[i] else def[i % def.size] }

            val wanted = LinkedHashSet<String>()
            val arr = a.optJSONArray("maps")
            if (arr == null) {
                wanted += "albedo"
                if (preset != "terrain_mask") wanted += "normal"
            } else {
                for (i in 0 until arr.length()) {
                    val n = arr.optString(i)
                    if (n !in MAP_NAMES) bad("\"maps\" can hold: ${MAP_NAMES.joinToString(", ")} (got \"$n\").", "For example [\"albedo\", \"normal\", \"roughness\"].")
                    wanted += n
                }
            }
            val glowColor = if (a.has("emissive") && !a.isNull("emissive")) {
                TextureMaker.parseColor(a.optString("emissive")) ?: bad("\"emissive\" must look like #RRGGBB.", "For example \"#FFB020\".")
            } else {
                0xFFFFFFFF.toInt()
            }
            if (a.has("emissive") && !a.isNull("emissive")) wanted += "emissive"
            if (wanted.isEmpty()) bad("\"maps\" is empty.", "Send at least one of: ${MAP_NAMES.joinToString(", ")}.")
            if ("emissive" in wanted && preset !in TextureGen.GLOW_PRESETS) {
                bad("The preset $preset has no glowing parts.", "emissive works with ${TextureGen.GLOW_PRESETS.joinToString(", ")}.")
            }
            if (preset == "terrain_mask" && wanted.any { it != "albedo" }) bad("terrain_mask makes only the albedo picture (the mask).", "Send maps [\"albedo\"] or leave maps out.")

            val existing = PluginPackage.list(stored).map { it.path }.toSet()
            val replace = a.optBoolean("replace", false)
            val wantedPath = a.optString("path")
            val stem = if (wantedPath.isBlank()) {
                freeStem(a.optString("name", preset).ifBlank { preset }, wanted, gloss, existing)
            } else {
                val clean = PluginPackage.cleanPath(wantedPath) ?: bad("\"$wantedPath\" is not a valid file name.", "Use letters, digits, _ . - and / only, for example textures/brick.png.")
                if (!clean.endsWith(".png")) bad("\"path\" must end in .png.", "The albedo is written to that file; the other maps add a suffix, for example textures/brick_n.png.")
                clean.removeSuffix(".png")
            }
            val paths = LinkedHashMap<String, String>()
            for (n in wanted) paths[n] = stem + suffixOf(n, gloss) + ".png"
            if (!replace) {
                val taken = paths.values.filter { it in existing }
                if (taken.isNotEmpty()) bad("${taken.joinToString(", ")} already exist${if (taken.size == 1) "s" else ""}.", "Send replace: true to replace them (undo brings the old project back), or leave path out for free names.")
            }
            val slot = a.optString("slot")
            if (slot.isNotBlank()) {
                if (!SceneMaterials.slotNameOk(slot)) bad("\"$slot\" is not a valid slot name.", "A slot name uses letters, digits, _ and - only, for example \"brick\".")
                if (!paths.containsKey("albedo") && !paths.containsKey("normal")) bad("A slot takes the albedo and the normal map, and maps has neither.", "Add \"albedo\" or \"normal\" to maps.")
            } else if (a.has("objects") && !a.isNull("objects")) {
                bad("\"objects\" needs \"slot\".", "Send slot, the name of the material slot the objects get.")
            }

            val maps = TextureGen.generate(TexParams(preset, width, height, seed, palette, scale, tileX, tileY))
            val pics = LinkedHashMap<String, IntArray>()
            for (n in wanted) {
                pics[n] = when (n) {
                    "albedo" -> maps.albedo
                    "normal" -> TextureGen.normalMap(maps.height, width, height, strength)
                    "roughness" -> TextureGen.gray(maps.rough, gloss)
                    "metallic" -> TextureGen.gray(maps.metal, false)
                    "ao" -> TextureGen.gray(maps.ao, false)
                    "emissive" -> TextureGen.glowPicture(maps.glow, glowColor)
                    "orm" -> TextureGen.pack(maps.ao, maps.rough, maps.metal)
                    else -> TextureGen.pack(maps.rough, maps.metal, maps.ao)
                }
            }

            var cur = stored
            val sb = StringBuilder()
            val warnings = LinkedHashSet<String>()
            var total = 0L
            sb.append("Made ${paths.size} picture${if (paths.size == 1) "" else "s"} of the $preset preset ($width x $height, seed $seed) in $id.\n")
            if (resized) sb.append("The size was rounded to a power of two.\n")
            for ((n, path) in paths) {
                val png = PngWriter.encode(width, height, pics[n]!!)
                cur = try {
                    PluginPackage.putBytes(cur, path, png, replace = true)
                } catch (e: IllegalArgumentException) {
                    bad("Not made: ${e.message}", "Nothing was saved.")
                }
                total += TextureGen.memWithMips(width, height)
                sb.append("- $path ($n): $width x $height, file ${ModelReport.sizeText(png.size)}\n")
                TextureInspector.inspect(path, png)?.warnings?.let { warnings.addAll(it) }
            }
            sb.append("Memory: about ${TextureInspector.memText(total)} for the set as plain RGBA with mipmaps.\n")
            if (total > TextureGen.SET_WARN_BYTES) warnings += "the set is over ${TextureInspector.memText(TextureGen.SET_WARN_BYTES)} as plain RGBA with mipmaps. Make the pictures smaller or leave maps out."
            for (m in warnings) sb.append("Warning: $m\n")

            if (slot.isNotBlank()) {
                val scene = McpMaterials.scenePath(cur, JSONObject().put("path", a.optString("scene")))
                val fields = LinkedHashMap<String, Any?>()
                paths["albedo"]?.let { fields["texture"] = it }
                paths["normal"]?.let { fields["normalMap"] = it }
                paths["orm"]?.let { fields["ormMap"] = it }
                paths["emissive"]?.let { fields["emissiveMap"] = it }
                val assign = ArrayList<String>()
                a.optJSONArray("objects")?.let { list -> for (i in 0 until list.length()) assign += list.optString(i) }
                if (assign.any { it.isBlank() }) bad("\"objects\" must be a list of object ids.", "For example [\"wall1\", \"wall2\"].")
                val edit = try {
                    SceneMaterials.setSlot(scene, McpMaterials.sceneText(cur, scene), slot, fields, assign)
                } catch (e: IllegalArgumentException) {
                    bad("Not changed: ${e.message}", "Nothing was saved. Call scene_materials to see the scene file.")
                }
                cur = try {
                    PluginPackage.write(cur, scene, edit.text)
                } catch (e: IllegalArgumentException) {
                    bad("Not saved: ${e.message}", "Nothing was changed.")
                }
                sb.append("Slot \"$slot\" in $scene: ${edit.summary}\n")
            }
            w.save(id, stored, cur)

            if ("normal" in wanted) sb.append("A normal map is read only by a shader file that has the line // kb: normalmap.\n")
            val loose = wanted.filter { it in LOOSE_MAPS && !(slot.isNotBlank() && (it == "orm" || it == "emissive")) }
            if (slot.isNotBlank() && ("orm" in wanted || "emissive" in wanted)) sb.append("The orm picture (red ambient occlusion, green roughness, blue metallic) and the emissive picture are on the slot as ormMap and emissiveMap. A shader file reads them with the line // kb: orm or // kb: emissive (the pbr_lite starter has both).\n")
            if (loose.isNotEmpty()) sb.append("No material field reads ${loose.joinToString(", ")}: ${if (loose.size == 1) "it is a picture" else "they are pictures"} only, so ${if (loose.size == 1) "it is" else "they are"} not put on a slot.\n")
            sb.append("The undo tool brings the previous version back.")
            val shown = pics["albedo"] ?: pics[wanted.first()]!!
            val preview = TextureGen.tiledPreview(shown, width, height, 2, PREVIEW_SIDE)
            val side = max(1, PREVIEW_SIDE / 2) * 2
            sb.append(imageTag(PngWriter.encode(side, side, preview)))
            sb.toString()
        }
    }

    // ------------------------------------------------------------------------------------------------ view_texture and stamp_texture

    private class Loaded(val path: String, val dec: MeshTex.Decoded, val fileBytes: Int, val alpha: Boolean?)

    private fun load(stored: String, raw: String): Loaded {
        if (raw.isBlank()) bad("Missing argument \"path\".", "Send a picture of the project, for example textures/brick.png. texture_info lists them.")
        val clean = PluginPackage.cleanPath(raw) ?: bad("\"$raw\" is not a valid file name.", "Use a path of the project such as textures/brick.png.")
        val entry = PluginPackage.list(stored).firstOrNull { it.path == clean }
            ?: throw McpError("E_NOT_FOUND", "No picture \"$clean\" in this project.", "Call texture_info for the pictures of the project.")
        if (!TextureInspector.isPicture(clean)) bad("\"$clean\" is not a picture (.png, .jpg, .jpeg, .webp).", "Call texture_info for the pictures of the project.")
        val bytes = if (entry.big) null else PluginPackage.bytes(stored, clean)
        if (bytes == null) throw McpError("E_FAILED", "\"$clean\" is kept on disk as a big file, so it cannot be read here.", "Use a smaller picture.")
        val dec = MeshTex.decodePng(bytes) ?: throw McpError(
            "E_FAILED",
            "\"$clean\" cannot be read here: only 8-bit PNG pictures (RGB or RGBA, not interlaced, up to 2048 pixels on a side) can.",
            "texture_info still measures a .jpg or .webp. Make a picture with generate_texture or make_texture instead."
        )
        return Loaded(clean, dec, bytes.size, TextureInspector.alphaOf(bytes))
    }

    fun viewTexture(w: StudioWriter, a: JSONObject): String {
        val (_, stored) = McpMaterials.project(w, a)
        val pic = load(stored, a.optString("path"))
        val tiles = intArg(a, "tiles", 1, 1, 4)
        val size = intArg(a, "size", PREVIEW_SIDE, 64, 512)
        val preview = TextureGen.tiledPreview(pic.dec.pixels, pic.dec.w, pic.dec.h, tiles, size)
        val side = max(1, size / tiles) * tiles
        val sb = StringBuilder()
        sb.append("${pic.path}: ${pic.dec.w} x ${pic.dec.h} pixels, file ${ModelReport.sizeText(pic.fileBytes)}")
        sb.append(", transparency ${if (pic.alpha == true) "yes" else "no"}.\n")
        sb.append("The picture is drawn ${if (tiles == 1) "once" else "$tiles x $tiles times"} in a square of $side pixels")
        sb.append(if (pic.alpha == true) ", over a grey chequer where it is see-through." else ".")
        sb.append(imageTag(PngWriter.encode(side, side, preview)))
        return sb.toString()
    }

    fun stampTexture(w: StudioWriter, a: JSONObject): String {
        if (!w.allowed()) writeOff()
        return synchronized(w) {
            val (id, stored) = McpMaterials.project(w, a)
            val pic = load(stored, a.optString("path"))
            val list = a.optJSONArray("stamps") ?: bad("Missing argument \"stamps\".", "Send a list, for example [{\"kind\":\"rect\",\"x\":0.1,\"y\":0.1,\"w\":0.2,\"h\":0.05,\"color\":\"#CC2222\"}].")
            if (list.length() == 0 || list.length() > MAX_STAMPS) bad("\"stamps\" must hold 1 to $MAX_STAMPS stamps.", "Send fewer stamps in one call.")
            val px = pic.dec.pixels.copyOf()
            for (i in 0 until list.length()) {
                val s = list.optJSONObject(i) ?: bad("Stamp ${i + 1} is not an object.", "Every stamp is an object with a \"kind\".")
                try {
                    applyStamp(px, pic.dec.w, pic.dec.h, s)
                } catch (e: IllegalArgumentException) {
                    bad("Stamp ${i + 1}: ${e.message}", "Nothing was saved.")
                }
            }
            val existing = PluginPackage.list(stored).map { it.path }.toSet()
            val wantedOut = a.optString("out")
            val outPath = if (wantedOut.isBlank()) {
                pic.path
            } else {
                val clean = PluginPackage.cleanPath(wantedOut) ?: bad("\"$wantedOut\" is not a valid file name.", "Use letters, digits, _ . - and / only, for example textures/brick_marked.png.")
                if (!clean.endsWith(".png")) bad("\"out\" must end in .png.", "stamp_texture writes a PNG.")
                if (clean in existing && clean != pic.path && !a.optBoolean("replace", false)) bad("\"$clean\" already exists.", "Send replace: true to replace it (undo brings the old project back), or send another out.")
                clean
            }
            val png = PngWriter.encode(pic.dec.w, pic.dec.h, px)
            val saved = try {
                PluginPackage.putBytes(stored, outPath, png, replace = true)
            } catch (e: IllegalArgumentException) {
                bad("Not made: ${e.message}", "Nothing was saved.")
            }
            w.save(id, stored, saved)
            val sb = StringBuilder()
            sb.append("Stamped ${list.length()} shape${if (list.length() == 1) "" else "s"} onto $outPath (${pic.dec.w} x ${pic.dec.h}, ${ModelReport.sizeText(png.size)}) in $id. The undo tool brings the previous version back.")
            val preview = TextureGen.tiledPreview(px, pic.dec.w, pic.dec.h, 1, PREVIEW_SIDE)
            val side = max(1, PREVIEW_SIDE)
            sb.append(imageTag(PngWriter.encode(side, side, preview)))
            sb.toString()
        }
    }

    // ------------------------------------------------------------------------------------------------ stamps

    private fun num(s: JSONObject, key: String, def: Double, lo: Double, hi: Double): Double {
        if (!s.has(key) || s.isNull(key)) return def
        val v = s.optDouble(key, Double.NaN)
        require(!v.isNaN() && v >= lo && v <= hi) { "\"$key\" must be a number from $lo to $hi" }
        return v
    }

    private fun chan(o: Int, c: Int, k: Float): Int = (o + (c - o) * k + 0.5f).toInt().coerceIn(0, 255)

    /** [k] of the colour over the pixel. A see-through pixel takes the colour, and [k] becomes its alpha. */
    private fun put(px: IntArray, i: Int, color: Int, k: Float) {
        if (k <= 0f) return
        val kk = if (k > 1f) 1f else k
        val old = px[i]
        val oa = old ushr 24
        if (oa == 0) {
            px[i] = ((kk * 255f + 0.5f).toInt() shl 24) or (color and 0x00FFFFFF)
            return
        }
        val r = chan((old shr 16) and 0xFF, (color shr 16) and 0xFF, kk)
        val g = chan((old shr 8) and 0xFF, (color shr 8) and 0xFF, kk)
        val b = chan(old and 0xFF, color and 0xFF, kk)
        px[i] = (oa shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun fillRect(px: IntArray, w: Int, h: Int, x0: Int, y0: Int, x1: Int, y1: Int, color: Int, op: Float) {
        for (y in max(0, y0) until min(h, y1)) {
            for (x in max(0, x0) until min(w, x1)) put(px, y * w + x, color, op)
        }
    }

    private fun disc(px: IntArray, w: Int, h: Int, cx: Float, cy: Float, r: Float, ring: Float, color: Int, op: Float) {
        val x0 = max(0, floor(cx - r - 1f).toInt())
        val x1 = min(w - 1, ceil(cx + r + 1f).toInt())
        val y0 = max(0, floor(cy - r - 1f).toInt())
        val y1 = min(h - 1, ceil(cy + r + 1f).toInt())
        for (y in y0..y1) {
            for (x in x0..x1) {
                val dx = x + 0.5f - cx
                val dy = y + 0.5f - cy
                val d = sqrt(dx * dx + dy * dy)
                var cov = r - d + 0.5f
                if (ring > 0f) cov = min(cov, d - (r - ring) + 0.5f)
                put(px, y * w + x, color, cov.coerceIn(0f, 1f) * op)
            }
        }
    }

    private fun line(px: IntArray, w: Int, h: Int, x1: Float, y1: Float, x2: Float, y2: Float, width: Float, color: Int, op: Float) {
        val half = width / 2f
        val xa = max(0, floor(min(x1, x2) - half - 1f).toInt())
        val xb = min(w - 1, ceil(max(x1, x2) + half + 1f).toInt())
        val ya = max(0, floor(min(y1, y2) - half - 1f).toInt())
        val yb = min(h - 1, ceil(max(y1, y2) + half + 1f).toInt())
        val dx = x2 - x1
        val dy = y2 - y1
        val len2 = dx * dx + dy * dy
        for (y in ya..yb) {
            for (x in xa..xb) {
                val qx = x + 0.5f
                val qy = y + 0.5f
                val t = if (len2 == 0f) 0f else (((qx - x1) * dx + (qy - y1) * dy) / len2).coerceIn(0f, 1f)
                val ex = qx - (x1 + t * dx)
                val ey = qy - (y1 + t * dy)
                val d = sqrt(ex * ex + ey * ey)
                put(px, y * w + x, color, (half - d + 0.5f).coerceIn(0f, 1f) * op)
            }
        }
    }

    private fun applyStamp(px: IntArray, w: Int, h: Int, s: JSONObject) {
        val kind = s.optString("kind")
        val colorText = s.optString("color", "")
        val color = if (colorText.isEmpty()) {
            if (kind == "mud") 0xFF5A4630.toInt() else 0xFFFFFFFF.toInt()
        } else {
            requireNotNull(TextureMaker.parseColor(colorText)) { "\"color\" must look like #RRGGBB" }
        }
        val op = num(s, "opacity", 1.0, 0.0, 1.0).toFloat()
        val fw = w.toFloat()
        val fh = h.toFloat()
        when (kind) {
            "rect" -> {
                val x0 = (num(s, "x", 0.0, -1.0, 2.0) * fw).roundToInt()
                val y0 = (num(s, "y", 0.0, -1.0, 2.0) * fh).roundToInt()
                val rw = (num(s, "w", 0.1, 0.0, 2.0) * fw).roundToInt()
                val rh = (num(s, "h", 0.1, 0.0, 2.0) * fh).roundToInt()
                fillRect(px, w, h, x0, y0, x0 + rw, y0 + rh, color, op)
            }
            "circle" -> {
                val cx = (num(s, "x", 0.5, -1.0, 2.0) * fw).toFloat()
                val cy = (num(s, "y", 0.5, -1.0, 2.0) * fh).toFloat()
                val r = (num(s, "r", 0.1, 0.0, 2.0) * fw).toFloat()
                val ring = num(s, "ring", 0.0, 0.0, 512.0).toFloat()
                disc(px, w, h, cx, cy, r, ring, color, op)
            }
            "line" -> {
                val x1 = (num(s, "x1", 0.0, -1.0, 2.0) * fw).toFloat()
                val y1 = (num(s, "y1", 0.0, -1.0, 2.0) * fh).toFloat()
                val x2 = (num(s, "x2", 1.0, -1.0, 2.0) * fw).toFloat()
                val y2 = (num(s, "y2", 1.0, -1.0, 2.0) * fh).toFloat()
                line(px, w, h, x1, y1, x2, y2, num(s, "width", 2.0, 0.5, 64.0).toFloat(), color, op)
            }
            "rivets" -> {
                val ax = (num(s, "x", 0.0, -1.0, 2.0) * fw).toFloat()
                val ay = (num(s, "y", 0.0, -1.0, 2.0) * fh).toFloat()
                val aw = (num(s, "w", 1.0, 0.0, 2.0) * fw).toFloat()
                val ah = (num(s, "h", 1.0, 0.0, 2.0) * fh).toFloat()
                val cols = num(s, "cols", 2.0, 1.0, 32.0).roundToInt()
                val rows = num(s, "rows", 2.0, 1.0, 32.0).roundToInt()
                val r = num(s, "r", 3.0, 1.0, 40.0).toFloat()
                val light = TextureGen.shade(color, 1.4f)
                for (j in 0 until rows) {
                    for (i in 0 until cols) {
                        val cx = ax + (i + 0.5f) / cols * aw
                        val cy = ay + (j + 0.5f) / rows * ah
                        disc(px, w, h, cx, cy, r, 0f, color, op)
                        disc(px, w, h, cx - r * 0.3f, cy - r * 0.3f, r * 0.35f, 0f, light, op)
                    }
                }
            }
            "panel_lines" -> {
                val ax = (num(s, "x", 0.0, -1.0, 2.0) * fw).toFloat()
                val ay = (num(s, "y", 0.0, -1.0, 2.0) * fh).toFloat()
                val aw = (num(s, "w", 1.0, 0.0, 2.0) * fw).toFloat()
                val ah = (num(s, "h", 1.0, 0.0, 2.0) * fh).toFloat()
                val cols = num(s, "cols", 2.0, 1.0, 32.0).roundToInt()
                val rows = num(s, "rows", 2.0, 1.0, 32.0).roundToInt()
                val lw = num(s, "width", 2.0, 0.5, 64.0).toFloat()
                for (i in 0..cols) line(px, w, h, ax + i.toFloat() / cols * aw, ay, ax + i.toFloat() / cols * aw, ay + ah, lw, color, op)
                for (j in 0..rows) line(px, w, h, ax, ay + j.toFloat() / rows * ah, ax + aw, ay + j.toFloat() / rows * ah, lw, color, op)
            }
            "mud" -> {
                val x0 = (num(s, "x", 0.0, -1.0, 2.0) * fw).roundToInt()
                val y0 = (num(s, "y", 0.0, -1.0, 2.0) * fh).roundToInt()
                val rw = (num(s, "w", 1.0, 0.0, 2.0) * fw).roundToInt()
                val rh = (num(s, "h", 1.0, 0.0, 2.0) * fh).roundToInt()
                val amount = num(s, "amount", 0.4, 0.0, 1.0).toFloat()
                val seed = s.optInt("seed", 1)
                val thr = 0.75f - amount * 0.35f
                for (y in max(0, y0) until min(h, y0 + rh)) {
                    for (x in max(0, x0) until min(w, x0 + rw)) {
                        val n = TexNoise.fbm(x.toFloat() / w, y.toFloat() / h, 6, 6, 4, seed)
                        put(px, y * w + x, color, ((n - thr) / 0.08f).coerceIn(0f, 1f) * op)
                    }
                }
            }
            "text" -> {
                val text = s.optString("text").uppercase()
                require(text.isNotEmpty() && text.length <= MAX_TEXT) { "\"text\" must be 1 to $MAX_TEXT characters" }
                val size = num(s, "size", 3.0, 1.0, 32.0).roundToInt()
                val x0 = (num(s, "x", 0.0, -1.0, 2.0) * fw).roundToInt()
                val y0 = (num(s, "y", 0.0, -1.0, 2.0) * fh).roundToInt()
                for ((n, ch) in text.withIndex()) {
                    if (ch == ' ') continue
                    val rows = GLYPHS[ch]?.split(',')
                        ?: throw IllegalArgumentException("the character \"$ch\" is not in the stamp font (0-9, A-Z, space, - . /)")
                    for (ry in 0 until 7) {
                        for (rx in 0 until 5) {
                            if (rows[ry][rx] != '1') continue
                            val bx = x0 + (n * 6 + rx) * size
                            val by = y0 + ry * size
                            fillRect(px, w, h, bx, by, bx + size, by + size, color, op)
                        }
                    }
                }
            }
            else -> throw IllegalArgumentException("\"kind\" must be rect, circle, line, rivets, panel_lines, mud or text (got \"$kind\")")
        }
    }

    /** A 5 x 7 font: seven rows of five dots, the top row first, 1 is a dot. */
    private val GLYPHS: Map<Char, String> = mapOf(
        '0' to "01110,10001,10011,10101,11001,10001,01110",
        '1' to "00100,01100,00100,00100,00100,00100,01110",
        '2' to "01110,10001,00001,00010,00100,01000,11111",
        '3' to "11110,00001,00001,01110,00001,00001,11110",
        '4' to "00010,00110,01010,10010,11111,00010,00010",
        '5' to "11111,10000,11110,00001,00001,10001,01110",
        '6' to "00110,01000,10000,11110,10001,10001,01110",
        '7' to "11111,00001,00010,00100,01000,01000,01000",
        '8' to "01110,10001,10001,01110,10001,10001,01110",
        '9' to "01110,10001,10001,01111,00001,00010,01100",
        'A' to "01110,10001,10001,11111,10001,10001,10001",
        'B' to "11110,10001,10001,11110,10001,10001,11110",
        'C' to "01110,10001,10000,10000,10000,10001,01110",
        'D' to "11110,10001,10001,10001,10001,10001,11110",
        'E' to "11111,10000,10000,11110,10000,10000,11111",
        'F' to "11111,10000,10000,11110,10000,10000,10000",
        'G' to "01110,10001,10000,10111,10001,10001,01111",
        'H' to "10001,10001,10001,11111,10001,10001,10001",
        'I' to "01110,00100,00100,00100,00100,00100,01110",
        'J' to "00111,00010,00010,00010,00010,10010,01100",
        'K' to "10001,10010,10100,11000,10100,10010,10001",
        'L' to "10000,10000,10000,10000,10000,10000,11111",
        'M' to "10001,11011,10101,10101,10001,10001,10001",
        'N' to "10001,10001,11001,10101,10011,10001,10001",
        'O' to "01110,10001,10001,10001,10001,10001,01110",
        'P' to "11110,10001,10001,11110,10000,10000,10000",
        'Q' to "01110,10001,10001,10001,10101,10010,01101",
        'R' to "11110,10001,10001,11110,10100,10010,10001",
        'S' to "01111,10000,10000,01110,00001,00001,11110",
        'T' to "11111,00100,00100,00100,00100,00100,00100",
        'U' to "10001,10001,10001,10001,10001,10001,01110",
        'V' to "10001,10001,10001,10001,10001,01010,00100",
        'W' to "10001,10001,10001,10101,10101,10101,01010",
        'X' to "10001,10001,01010,00100,01010,10001,10001",
        'Y' to "10001,10001,01010,00100,00100,00100,00100",
        'Z' to "11111,00001,00010,00100,01000,10000,11111",
        '-' to "00000,00000,00000,11111,00000,00000,00000",
        '.' to "00000,00000,00000,00000,00000,01100,01100",
        '/' to "00001,00010,00010,00100,01000,01000,10000"
    )

    // ------------------------------------------------------------------------------------------------ the tools

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "generate_texture", "Make a set of textures from a preset",
            "Draws a seamless picture set for one material from a preset (camo, panel_seam, concrete, metal_wear, brick, wood, foliage_alpha or terrain_mask) and a seed, and puts the PNG files into the project (by default in textures/). It can write the colour, a normal map made from the height, roughness or gloss, metallic, ambient occlusion, emissive and packed ORM or RMA pictures, can give the colour and the normal map to a material slot of a scene file in the same call, and answers with the memory cost and a preview that is repeated 2 x 2 so a seam shows. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"preset":{"type":"string","enum":["camo","panel_seam","concrete","metal_wear","brick","wood","foliage_alpha","terrain_mask"]},"seed":{"type":"integer","description":"The same preset, seed, palette, scale and size always give the same pictures. Default 1."},"width":{"type":"integer","description":"16 to 1024, rounded to a power of two. Default 256."},"height":{"type":"integer","description":"16 to 1024, rounded to a power of two. Default 256."},"palette":{"type":"array","items":{"type":"string"},"description":"Up to 8 colours as #RRGGBB. Colours you leave out keep the preset's own."},"scale":{"type":"integer","description":"How many features fit across the picture, 1 to 64: bricks in a row, planks, panels, leaves, or blotches."},"tile_x":{"type":"integer","description":"Repeat the pattern 1 to 8 times across the picture. Default 1."},"tile_y":{"type":"integer","description":"Repeat the pattern 1 to 8 times down the picture. Default 1."},"maps":{"type":"array","items":{"type":"string","enum":["albedo","normal","roughness","metallic","ao","emissive","orm","rma"]},"description":"Which pictures to write. Default [\"albedo\", \"normal\"] (only [\"albedo\"] for terrain_mask)."},"normal_strength":{"type":"number","description":"0.1 to 10. Default 2."},"gloss":{"type":"boolean","description":"true: the roughness picture is written as gloss (inverted) in a file ending _g."},"emissive":{"type":"string","description":"#RRGGBB. Writes a glow picture in this colour where the preset glows (panel_seam, brick, concrete, metal_wear)."},"name":{"type":"string","description":"The file name stem when path is left out. Default: the preset."},"path":{"type":"string","description":"The albedo file, for example textures/brick.png. The other maps add a suffix."},"replace":{"type":"boolean"},"slot":{"type":"string","description":"A material slot of a scene file that gets the albedo (texture) and the normal map (normalMap)."},"scene":{"type":"string","description":"The scene file for slot. Default: the first scene file."},"objects":{"type":"array","items":{"type":"string"},"description":"Ids of objects of the scene file that use the slot from now on. Needs slot."}},"required":["project","preset"]}""",
            "Pictures are 16 to 1024 pixels on a side, rounded to a power of two (default 256 x 256). The same preset, seed, palette, scale and size always give the same pictures. Every picture repeats at its edges, so a tiled surface shows no seam; tile_x and tile_y repeat the pattern 1 to 8 times across the picture. scale is how many features fit across: bricks in a row, planks, panels, leaves, or the size of the blotches (default 4, 6 for concrete, 3 for terrain_mask). palette is up to 8 colours as #RRGGBB. camo uses all of them; the other presets use the first two (the surface, then the mortar, the seam, the rust, the dark wood or the second leaf green), and a colour you leave out keeps the preset's own. foliage_alpha has see-through pixels around its leaves, a cutout for leaves, grates and decals. terrain_mask is a splat mask: its red, green and blue are the weights of three ground layers, and it makes only the albedo picture.\n\nmaps picks the files (default albedo and normal). The file name is the name plus a suffix: albedo has none (textures/brick.png), normal _n, roughness _r (gloss _g when gloss is true), metallic _m, ao _ao, emissive _e, orm _orm (red ao, green roughness, blue metallic) and rma _rma (red roughness, green metallic, blue ao). The normal map is tangent space, OpenGL style (green up), worked out from the height of the preset; normal_strength is 0.1 to 10 (default 2). emissive (#RRGGBB) writes a glow picture where the preset glows: the seams of panel_seam, the mortar of brick, the cracks of concrete and the rust of metal_wear. Other presets refuse it.\n\nWith path the albedo is that file (it must end in .png) and the other maps take its name plus the suffix; without path the files go in textures/ under name (default the preset), with _2, _3 added while any file of the set is taken. A file that exists is replaced only when replace is true. With slot the albedo goes in the texture field and the normal map in the normalMap field of that material slot of a scene file (scene, default the first scene file), and objects hands the slot to those objects. For a team slot this needs the scenes permission as well as assets. A material reads the albedo and, through a shader file with the line // kb: normalmap, the normal map. Roughness, metallic, ao, emissive, orm and rma are made as pictures, but no material field reads them, so they are not put on the slot.\n\nThe answer lists every file with its size, the memory of the set as plain RGBA with mipmaps (a rule of thumb for a Redmi 9C, not a measurement), warnings, and a picture of the albedo (or of the first map) repeated 2 x 2. One undo brings back the project as it was before the call. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.",
            readOnly = false
        ) { a -> generateTexture(w, a) },
        McpTool(
            "stamp_texture", "Stamp shapes and text onto a picture",
            "Draws onto a picture of the project: rect, circle, line, rivets, panel_lines, mud and text, up to 40 stamps in one call, and writes the result over the same picture or to a new file. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"A .png picture of the project, for example textures/brick.png."},"stamps":{"type":"array","items":{"type":"object"},"description":"1 to 40 stamps. Each has kind (rect, circle, line, rivets, panel_lines, mud or text) and the numbers of that kind."},"out":{"type":"string","description":"A new .png file for the result. Without it the picture is written over."},"replace":{"type":"boolean"}},"required":["project","path","stamps"]}""",
            "Only 8-bit PNG pictures (RGB or RGBA, not interlaced, up to 2048 pixels on a side) can be stamped; the pictures of generate_texture and make_texture are. Positions and sizes are fractions of the picture (0 to 1, from the top left) unless the name says pixels. Every stamp has kind, color (#RRGGBB, default white, brown for mud) and opacity (0 to 1). rect: x, y, w, h. circle: x, y (the centre), r (a fraction of the width) and ring (the width of the ring in pixels; 0 is a filled disc). line: x1, y1, x2, y2 and width (pixels). rivets: x, y, w, h (the area), cols and rows (1 to 32, one rivet in the middle of every cell) and r (pixels). panel_lines: the area, cols and rows (1 to 32) and width (pixels). mud: the area, amount (0 to 1, how much of it is covered) and seed. text: text (up to 16 characters of 0-9, A-Z, space, - . /), x, y (the top left) and size (pixels for each dot of a 5 x 7 letter). A pixel that was see-through takes the colour of the stamp, and the opacity of the stamp becomes its alpha. Without out the picture is written over (undo brings it back); with out the result is a new file, and an out that exists is replaced only when replace is true. The answer gives the size and a preview. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`, `E_FAILED` (the picture cannot be read here).",
            readOnly = false
        ) { a -> stampTexture(w, a) },
        McpTool(
            "view_texture", "See a picture of the project",
            "Sends a picture of the project (a .png) back as an image, repeated 2 x 2 or more if you ask, so an AI with eyes can look at a texture and check its seams. It changes nothing.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"A .png picture of the project, for example textures/brick.png."},"tiles":{"type":"integer","description":"Show the picture this many times across and down, 1 to 4, to check that it repeats well. Default 1."},"size":{"type":"integer","description":"The side of the preview in pixels, 64 to 512. Default 256."}},"required":["project","path"]}""",
            "Only 8-bit PNG pictures (RGB or RGBA, not interlaced, up to 2048 pixels on a side) can be drawn; a .jpg or .webp can only be measured with texture_info. tiles repeats the picture 1 to 4 times across and down inside a preview of size pixels (64 to 512, default 256), so tiles 2 shows four copies and a seam shows where the copies meet. A see-through picture is drawn over a grey chequer. The answer gives the size, the file size, whether the picture has transparency, and the image. It needs no Write switch. Errors: `E_ARGS`, `E_NOT_FOUND`, `E_FAILED` (the picture cannot be read here).",
            readOnly = true
        ) { a -> viewTexture(w, a) }
    )
}
