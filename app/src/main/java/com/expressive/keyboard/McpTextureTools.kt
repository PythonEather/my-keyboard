package com.expressive.keyboard

import org.json.JSONObject

/*
 * PocketLight, Texture import and create: MCP tools for pictures (textures).
 *
 *  - texture_info reads the pictures of a project (.png, .jpg, .jpeg, .webp) and reports size, memory cost and warnings for a cheap
 *    phone (TextureInspector). It changes nothing.
 *  - make_texture makes a flat colour or a gradient picture and puts it into the project as a PNG (TextureMaker, PngWriter). It needs
 *    the Write switch, keeps the old project for undo, and does not replace a file unless it is told to.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object McpTextures {
    /** Pictures shown by one texture_info call without a path. */
    const val MAX_SHOWN = 12

    private fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)

    private fun project(w: StudioWriter, a: JSONObject): Pair<String, String> {
        val id = a.optString("project")
        if (id.isBlank()) bad("Missing argument \"project\".", "Add \"project\" (a string). Call list_projects for the ids.")
        val stored = w.stored(id) ?: throw McpError("E_NOT_FOUND", "No project of yours with id \"$id\".", "Call list_projects for the ids. Built-in plugins cannot be read this way.")
        return id to stored
    }

    fun textureInfo(w: StudioWriter, a: JSONObject): String {
        val (_, stored) = project(w, a)
        val pictures = PluginPackage.list(stored).filter { TextureInspector.isPicture(it.path) }
        val wanted = a.optString("path")
        val targets = if (wanted.isNotBlank()) {
            pictures.filter { it.path == wanted }.ifEmpty { throw McpError("E_NOT_FOUND", "No picture \"$wanted\" in this project.", "Use list_files. A picture is a .png, .jpg, .jpeg or .webp file.") }
        } else {
            pictures
        }
        if (targets.isEmpty()) return "This project has no pictures (.png, .jpg, .jpeg, .webp). Add one with the Textures button of the Files tab, or make one with make_texture."
        val out = ArrayList<String>()
        for (e in targets.take(MAX_SHOWN)) {
            val bytes = if (e.big) null else PluginPackage.bytes(stored, e.path)
            if (bytes == null) {
                out += "${e.path}: kept on disk as a big file, so it cannot be read here."
                continue
            }
            val r = TextureInspector.inspect(e.path, bytes)
            out += r?.lines()?.joinToString("\n") ?: "${e.path}: file ${ModelReport.sizeText(bytes.size)}. The size could not be read from its header (only .png and .jpg are read here)."
        }
        if (targets.size > MAX_SHOWN) out += "${targets.size - MAX_SHOWN} more pictures are not shown. Send path to look at one."
        return out.joinToString("\n\n")
    }

    fun makeTexture(w: StudioWriter, a: JSONObject): String {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
        return synchronized(w) {
            val (id, stored) = project(w, a)
            val kind = a.optString("kind")
            if (kind != "flat" && kind != "gradient") bad("\"kind\" must be \"flat\" or \"gradient\".", "Send kind: \"flat\" with color, or kind: \"gradient\" with color and color2.")
            val width = a.optInt("width", 256)
            val height = a.optInt("height", 256)
            if (width !in TextureMaker.MIN_SIDE..TextureMaker.MAX_SIDE || height !in TextureMaker.MIN_SIDE..TextureMaker.MAX_SIDE) {
                bad("The size must be ${TextureMaker.MIN_SIDE} to ${TextureMaker.MAX_SIDE} pixels on each side (got $width x $height).", "Send width and height, for example 256.")
            }
            val c1 = TextureMaker.parseColor(a.optString("color")) ?: bad("\"color\" must look like #RRGGBB.", "For example \"#8B4A2B\".")
            val pixels = if (kind == "flat") {
                TextureMaker.flat(width, height, c1)
            } else {
                val c2 = TextureMaker.parseColor(a.optString("color2")) ?: bad("A gradient needs \"color2\" like #RRGGBB.", "Send color (the start) and color2 (the end).")
                val dir = a.optString("direction", "vertical")
                if (dir != "vertical" && dir != "horizontal") bad("\"direction\" must be \"vertical\" or \"horizontal\".", "Vertical goes from top to bottom.")
                TextureMaker.gradient(width, height, c1, c2, dir == "vertical")
            }
            val existing = PluginPackage.list(stored).map { it.path }.toSet()
            val wantedPath = a.optString("path")
            val replace = a.optBoolean("replace", false)
            val path = if (wantedPath.isBlank()) {
                TextureMaker.freePath(a.optString("name", kind), existing)
            } else {
                val clean = PluginPackage.cleanPath(wantedPath) ?: bad("\"$wantedPath\" is not a valid file name.", "Use letters, digits, _ . - and / only, for example textures/brick.png.")
                if (!clean.endsWith(".png")) bad("\"path\" must end in .png.", "make_texture writes a PNG.")
                if (clean in existing && !replace) bad("\"$clean\" already exists.", "Send replace: true to replace it (undo brings the old project back), or leave path out for a free name.")
                clean
            }
            val png = PngWriter.encode(width, height, pixels)
            val saved = try {
                PluginPackage.putBytes(stored, path, png, replace = true)
            } catch (e: IllegalArgumentException) {
                bad("Not made: ${e.message}", "Nothing was saved.")
            }
            w.save(id, stored, saved)
            "Made $path ($width x $height, ${ModelReport.sizeText(png.size)}) in $id. The undo tool brings back the previous version.\n" +
                (TextureInspector.inspect(path, png)?.lines()?.drop(1)?.joinToString("\n") ?: "")
        }.trimEnd()
    }

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "texture_info", "Look at the pictures of a project",
            "Reads the pictures of a project (.png, .jpg, .jpeg, .webp) and reports the size in pixels, the memory they take, whether they have transparency and warnings for a cheap phone. Without path it reports up to $MAX_SHOWN pictures.",
            """{"type":"object","properties":{"project":{"type":"string"},"path":{"type":"string","description":"One picture, for example textures/brick.png."}},"required":["project"]}""",
            "Call it before you use a picture on a material, to learn what it costs. The memory number is the picture as plain RGBA without mipmaps (4 bytes a pixel); " +
                "for a picture without transparency it also gives what ETC1 would take. The limits behind the warnings (over ${TextureInspector.SIDE_BIG} pixels on a side, not a power of two, a file over 1 MB) are rules of thumb for a Redmi 9C, not measurements. " +
                "Only .png and .jpg are read for their size here. It changes nothing and needs no Write switch.",
            readOnly = true
        ) { a -> textureInfo(w, a) },
        McpTool(
            "make_texture", "Make a flat colour or gradient picture",
            "Makes a PNG of one flat colour, or a gradient between two colours, and puts it into the project (by default in textures/). Sizes are ${TextureMaker.MIN_SIDE} to ${TextureMaker.MAX_SIDE} pixels a side. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"kind":{"type":"string","enum":["flat","gradient"]},"color":{"type":"string","description":"#RRGGBB. The flat colour, or the start of a gradient."},"color2":{"type":"string","description":"#RRGGBB. The end of a gradient."},"direction":{"type":"string","enum":["vertical","horizontal"]},"width":{"type":"integer"},"height":{"type":"integer"},"name":{"type":"string"},"path":{"type":"string"},"replace":{"type":"boolean"}},"required":["project","kind","color"]}""",
            "Use it for the flat colour and gradient pictures of a low poly look: a ground colour, a sky ramp, a simple wall. A gradient goes from color to color2, top to bottom when direction is vertical (the default) and left to right when it is horizontal. " +
                "Without path the file is textures/<name>.png, with _2, _3 added when the name is taken; with path you choose the file, and a file that is already there is only replaced when you send replace: true. " +
                "Undo brings the old project back. The answer gives the size and the same numbers as texture_info. Use a material's texture option with the path to put the picture on an object.",
            readOnly = false
        ) { a -> makeTexture(w, a) }
    )
}
