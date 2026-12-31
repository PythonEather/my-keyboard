package com.expressive.keyboard

import org.json.JSONObject
import java.util.Base64

/* 12.3.0 beta 16, PocketLight MCP: the Atlas editor tools. 2D projects only. No Android classes here. */
internal object McpAtlas {
    private const val MAX_OPS = 500

    private fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    private fun project(w: StudioWriter, a: JSONObject): Pair<String, String> {
        val id = a.optString("project")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id '$id'.", "Call list_projects for the ids.")
        if (!Atlas.uses(stored)) bad("The atlas editor is for 2D and 2.5D projects.", "This project has no kb.world2d script and no sprites. For 3D use make_texture or mesh_edit.")
        return id to stored
    }

    private fun writable(w: StudioWriter) {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
    }

    private fun image(w: Int, h: Int, px: IntArray): String {
        val k = maxOf(1, 256 / maxOf(w, h))
        val big = if (k == 1) px else IntArray(w * k * h * k) { px[(it / (w * k) / k) * w + it % (w * k) / k] }
        return "\n[[image:image/png;base64," + Base64.getEncoder().encodeToString(PngWriter.encode(w * k, h * k, big)) + "]]"
    }

    fun info(w: StudioWriter, a: JSONObject): String {
        val (_, stored) = project(w, a)
        val order = Atlas.packed(stored)
        val names = Atlas.names(stored)
        if (names.isEmpty()) return "No sprites yet. Make one with atlas_draw."
        return names.joinToString("\n") { n ->
            val s = Atlas.load(stored, n) ?: return@joinToString "$n: cannot be read"
            val cell = order.indexOf(n)
            "$n: ${s.size}x${s.size}, cell ${if (cell < 0) "none (call atlas_pack)" else (cell + 1).toString()}, layers bottom to top: " +
                s.layers.joinToString { it.name + (if (it.visible) "" else " (hidden)") }
        }
    }

    fun view(w: StudioWriter, a: JSONObject): String {
        val (_, stored) = project(w, a)
        val name = a.optString("name")
        if (name.isBlank()) {
            val sheet = PluginPackage.bytes(stored, Atlas.SHEET_PNG)?.let { MeshTex.decodePng(it) } ?: bad("No readable sheet yet.", "Call atlas_pack first, or send name.")
            return "atlas/sheet.png, ${sheet.w}x${sheet.h}." + image(sheet.w, sheet.h, sheet.pixels)
        }
        val s = Atlas.load(stored, name) ?: throw McpError("E_NOT_FOUND", "No sprite '$name'.", "Call atlas_info.")
        return "$name, ${s.size}x${s.size}." + image(s.size, s.size, if (a.optBoolean("night")) AtlasExtras.nightPreview(s) else s.composite())
    }

    fun prerender(w: StudioWriter, a: JSONObject): String {
        writable(w)
        val cache = ScriptHost.cacheFolder() ?: throw McpError("E_FAILED", "The app is not ready.", "Open the keyboard once and try again.")
        return synchronized(w) {
            val (id, before) = project(w, a)
            val directions = a.optInt("directions", 8)
            val size = a.optInt("size", 64)
            val name = a.optString("name").trim()
            val next = try {
                val frames = PreRender.render(cache, before, a.optString("model"), directions, size, a.optString("view", "top"), a.optInt("front", 0))
                PreRender.intoAtlas(before, name, frames, size)
            } catch (e: IllegalArgumentException) {
                bad(e.message ?: "Bad arguments.", "Models in this project: " + PreRender.models(before).joinToString().ifEmpty { "none" })
            } catch (e: IllegalStateException) {
                throw McpError("E_FAILED", e.message ?: "The render failed.", "Check the model with model_info.")
            }
            w.save(id, before, next)
            val first = Atlas.load(next, name + "_00")!!
            "Rendered $directions frames ${name}_00.. and packed the sheet. ${name}_00 is cell ${Atlas.packed(next).indexOf(name + "_00") + 1}." +
                image(first.size, first.size, first.composite())
        }
    }

    fun draw(w: StudioWriter, a: JSONObject): String {
        writable(w)
        return synchronized(w) {
            val (id, before) = project(w, a)
            var stored = before
            var name = Atlas.cleanName(a.optString("name")) ?: bad("'name' must be 1 to 32 letters, digits, _ or -.", "For example tank_hull.")
            if (name == "sheet") bad("'sheet' is taken.", "Choose another name.")
            val renameTo = a.optString("rename_to")
            if (renameTo.isNotBlank()) {
                val to = Atlas.cleanName(renameTo) ?: bad("'rename_to' is not a valid name.", "Letters, digits, _ or -.")
                if (to == "sheet" || to in Atlas.names(stored)) bad("'$to' is taken.", "Choose another name.")
                stored = Atlas.rename(stored, name, to)
                name = to
            }
            val existing = Atlas.load(stored, name)
            if (existing == null && name in Atlas.names(stored)) bad("Sprite '$name' cannot be read.", "It was not changed.")
            if (existing == null && Atlas.names(stored).size >= Atlas.MAX_SPRITES) bad("A project holds ${Atlas.MAX_SPRITES} sprites.", "Delete one with delete_file.")
            val size = a.optInt("size", 64)
            if (existing == null && size !in Atlas.SIZES) bad("'size' must be one of ${Atlas.SIZES}.", "64 suits a unit.")
            val sprite = existing ?: Atlas.blank(size)
            val layerName = a.optString("layer", "body").take(24)
            var layer = sprite.layers.firstOrNull { it.name == layerName }
            if (layer == null) {
                if (sprite.layers.size >= Atlas.MAX_LAYERS) bad("A sprite holds ${Atlas.MAX_LAYERS} layers.", "Use one of: ${sprite.layers.joinToString { it.name }}.")
                layer = AtlasLayer(layerName, IntArray(sprite.size * sprite.size))
                sprite.layers.add(layer)
            }
            if (a.has("opacity")) layer.opacity = a.optInt("opacity").coerceIn(0, 100)
            if (a.has("visible")) layer.visible = a.optBoolean("visible")
            val mx = a.optBoolean("mirror_lr")
            val my = a.optBoolean("mirror_ud")
            val ops = a.optJSONArray("ops")
            val count = ops?.length() ?: 0
            if (count > MAX_OPS) bad("At most $MAX_OPS ops in one call.", "Split the drawing.")
            val n = sprite.size
            for (i in 0 until count) {
                val o = ops!!.optJSONObject(i) ?: bad("ops[$i] is not an object.", "For example { op: 'box', x: 8, y: 8, x2: 40, y2: 30, color: '#556B2F' }.")
                fun at(key: String, def: Int) = o.optInt(key, def).coerceIn(-n, 2 * n)
                val x = at("x", 0)
                val y = at("y", 0)
                val x2 = at("x2", x)
                val y2 = at("y2", y)
                val width = o.optInt("width", 1).coerceIn(1, 32)
                val op = o.optString("op")
                fun color(): Int = TextureMaker.parseColor(o.optString("color")) ?: bad("ops[$i] needs color like #RRGGBB.", "Nothing was saved.")
                when (op) {
                    "pixel" -> Atlas.dot(layer.pixels, n, x, y, width, color(), mx, my)
                    "line" -> Atlas.line(layer.pixels, n, x, y, x2, y2, width, color(), mx, my)
                    "rect", "box" -> Atlas.rect(layer.pixels, n, x, y, x2, y2, op == "box", width, color(), mx, my)
                    "oval", "disc" -> Atlas.oval(layer.pixels, n, x, y, x2, y2, op == "disc", width, color(), mx, my)
                    "fill" -> Atlas.fill(layer.pixels, n, x, y, color(), mx, my)
                    "light" -> AtlasExtras.light(layer.pixels, n, x, y, width, color(), mx, my)
                    "erase" -> Atlas.line(layer.pixels, n, x, y, x2, y2, width, 0, mx, my)
                    "clear" -> layer.pixels.fill(0)
                    "image" -> {
                        val picture = PluginPackage.bytes(stored, o.optString("path"))?.let { MeshTex.decodePng(it) }
                            ?: bad("ops[$i]: path must be an 8-bit PNG of the project.", "import_texture brings one in.")
                        val fitted = Atlas.fit(picture.pixels, picture.w, picture.h, n)
                        for (p in fitted.indices) layer.pixels[p] = Atlas.over(fitted[p], layer.pixels[p], 100)
                    }
                    else -> bad("ops[$i]: unknown op '$op'.", "pixel, line, rect, box, oval, disc, fill, light, erase, clear or image.")
                }
            }
            val saved = try {
                PluginPackage.putBytes(stored, Atlas.path(name), Atlas.encode(sprite).toByteArray(Charsets.UTF_8), replace = true)
            } catch (e: IllegalArgumentException) {
                bad("Not saved: ${e.message}", "Nothing was changed.")
            }
            w.save(id, before, saved)
            "Saved $name ($count ops on layer $layerName). Call atlas_pack to put it into the sheet." + image(n, n, sprite.composite())
        }
    }

    fun pack(w: StudioWriter, a: JSONObject): String {
        writable(w)
        return synchronized(w) {
            val (id, stored) = project(w, a)
            val sheet = try {
                Atlas.pack(stored)
            } catch (e: IllegalArgumentException) {
                bad("Not packed: ${e.message}", "Nothing was changed.")
            }
            w.save(id, stored, sheet.stored)
            val cells = sheet.order.mapIndexed { i, n -> if (n.isEmpty()) null else "${i + 1} = $n" }.filterNotNull().joinToString()
            val anims = AtlasExtras.animationText(sheet.order)
            val cut = if (sheet.clipped.isEmpty()) "" else " Cut off by the pivot: ${sheet.clipped.joinToString()}."
            "Packed atlas/sheet.png. In Lua: atlas = 'atlas/sheet.png', cols = ${Atlas.COLS}, rows = ${sheet.rows}. Cells: $cells.$cut" +
                if (anims.isEmpty()) "" else "\nAnimations:\n$anims"
        }
    }

    fun make(w: StudioWriter, a: JSONObject): String {
        writable(w)
        return synchronized(w) {
            val (id, before) = project(w, a)
            val name = Atlas.cleanName(a.optString("name")) ?: bad("'name' must be 1 to 32 letters, digits, _ or -.", "For example tank_00.")
            val kind = a.optString("kind")
            if (kind != "building" && name !in Atlas.names(before)) throw McpError("E_NOT_FOUND", "No sprite '$name'.", "Call atlas_info.")
            val made: Pair<String, List<String>> = try {
                when (kind) {
                    "frame" -> AtlasExtras.addFrame(before, name).let { it.first to listOf(it.second) }
                    "night" -> AtlasExtras.nightCopy(before, name)
                    "team" -> AtlasExtras.teamCopy(before, name, TextureMaker.parseColor(a.optString("color")) ?: bad("'color' must be like #RRGGBB.", "Nothing was saved."))
                    "building" -> {
                        val size = a.optInt("size", 128)
                        if (size !in Atlas.SIZES) bad("'size' must be one of ${Atlas.SIZES}.", "128 suits a tower.")
                        if (name == "sheet" || name in Atlas.names(before)) bad("'$name' is taken.", "Choose another name.")
                        if (Atlas.names(before).size >= Atlas.MAX_SPRITES) bad("A project holds ${Atlas.MAX_SPRITES} sprites.", "Delete one with delete_file.")
                        val wall = TextureMaker.parseColor(a.optString("color", "#8A93A6")) ?: bad("'color' must be like #RRGGBB.", "Nothing was saved.")
                        val sprite = AtlasExtras.building(
                            size, a.optInt("floors", 8).coerceIn(1, 30), wall, a.optInt("lit", 60).coerceIn(0, 100), a.optLong("seed", 1L)
                        )
                        PluginPackage.putBytes(before, Atlas.path(name), Atlas.encode(sprite).toByteArray(Charsets.UTF_8), replace = true) to listOf(name)
                    }
                    else -> bad("Unknown kind '$kind'.", "frame, night, team or building.")
                }
            } catch (e: IllegalArgumentException) {
                bad("Not made: ${e.message}", "Nothing was changed.")
            }
            w.save(id, before, made.first)
            val first = Atlas.load(made.first, made.second.first())!!
            "Made ${made.second.joinToString()}. Call atlas_pack to put it into the sheet." + image(first.size, first.size, first.composite())
        }
    }

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "atlas_info", "List the 2D sprites of a project",
            "Lists the sprites made with the Atlas editor: size, layers and cell number on atlas/sheet.png. 2D and 2.5D projects only.",
            """{"type":"object","properties":{"project":{"type":"string"}},"required":["project"]}""",
            "Call it before drawing, so you use the names and layers that are there. A 3D-only project is refused.",
            readOnly = true
        ) { a -> info(w, a) },
        McpTool(
            "atlas_view", "Look at a sprite or the sprite sheet",
            "Returns a picture of one sprite, or of atlas/sheet.png when name is left out.",
            """{"type":"object","properties":{"project":{"type":"string"},"name":{"type":"string"},"night":{"type":"boolean"}},"required":["project"]}""",
            "Call it after drawing to check the result. Small pictures are enlarged with hard pixel edges. night shows one sprite as it looks after dark.",
            readOnly = true
        ) { a -> view(w, a) },
        McpTool(
            "atlas_draw", "Draw on a 2D sprite",
            "Makes or edits a sprite with layers: pixel, line, rect, box, oval, disc, fill, erase, clear and image operations, with mirroring and renaming. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"name":{"type":"string"},"size":{"type":"integer","enum":[32,64,128,256]},"layer":{"type":"string"},"opacity":{"type":"integer"},"visible":{"type":"boolean"},"mirror_lr":{"type":"boolean"},"mirror_ud":{"type":"boolean"},"rename_to":{"type":"string"},"ops":{"type":"array","items":{"type":"object","properties":{"op":{"type":"string"},"x":{"type":"integer"},"y":{"type":"integer"},"x2":{"type":"integer"},"y2":{"type":"integer"},"width":{"type":"integer"},"color":{"type":"string"},"path":{"type":"string"}},"required":["op"]}}},"required":["project","name"]}""",
            "x goes right and y goes down from the top left pixel. rect and oval are outlines, box and disc are filled. A top view unit should face right, so mirror_ud gives both sides of a tank at once. image puts an 8-bit PNG of the project onto the layer. light makes a glowing point, width is its radius; put it on a layer named glow.",
            readOnly = false
        ) { a -> draw(w, a) },
        McpTool(
            "atlas_make", "Make a frame, night sprite, team colour copy or building",
            "Makes new sprites from the Atlas editor extras: the next animation frame, the night lights of a sprite, a team colour copy, or an isometric building with lit windows. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"name":{"type":"string"},"kind":{"type":"string","enum":["frame","night","team","building"]},"color":{"type":"string"},"size":{"type":"integer","enum":[32,64,128,256]},"floors":{"type":"integer"},"lit":{"type":"integer"},"seed":{"type":"integer"}},"required":["project","name","kind"]}""",
            "frame copies name as the next frame (walk becomes walk_00 and walk_01). team repaints the layers named team in color. night keeps only the layers named glow or light; draw it over the sprite with world:sprite and glow = true. building makes a new sprite called name; color is the wall, lit is the percent of lit windows.",
            readOnly = false
        ) { a -> make(w, a) },
        McpTool(
            "atlas_pack", "Pack the sprites into one sheet",
            "Puts every sprite into atlas/sheet.png, 8 cells in a row, and returns the cell numbers to use in kb.world2d. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"}},"required":["project"]}""",
            "A sprite keeps its cell number when others are added, renamed or deleted. Use the rows number from the answer in kb.world2d.new.",
            readOnly = false
        ) { a -> pack(w, a) },
        McpTool(
            "atlas_prerender", "Pre-render a 3D model into sprites",
            "Draws a model of the project on the phone GPU from 4, 8, 16 or 32 headings into sprites name_00, name_01 and packs the sheet. Needs the Write switch.",
            """{"type":"object","properties":{"project":{"type":"string"},"model":{"type":"string"},"name":{"type":"string"},"directions":{"type":"integer","enum":[4,8,16,32]},"size":{"type":"integer","enum":[32,64,128,256]},"view":{"type":"string","enum":["top","iso"]},"front":{"type":"integer","enum":[0,90,180,270]}},"required":["project","model","name"]}""",
            "model is a .glb, .gltf, .obj or .mesh.json under models/. view iso suits 2.5D. Frame 0 faces right, headings go clockwise. If the model faces the wrong way, change front. In kb.world2d give a unit sprite = the cell of name_00 and dirs = the number of headings.",
            readOnly = false
        ) { a -> prerender(w, a) }
    )
}
