package com.expressive.keyboard

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URL

/*
 * 12.2.0 beta 87, PocketLight MCP: set_material_maps and fetch_texture.
 *
 * set_material_maps puts the normal, packed ORM (ambient occlusion, roughness, metallic), emissive and environment pictures on a material slot of
 * a scene file. fetch_texture is the bridge for an AI picture maker: it downloads one picture from a public https address into the project.
 *
 * fetch_texture is careful because the address comes from an AI, not from the user: https only, no user name, the standard port only, every
 * address the host resolves to must be public (not loopback, link-local, private, carrier-grade NAT, multicast or unique-local), redirects are
 * followed by hand (3 at most) and each step is checked again, the size is capped while reading, and the kind of picture is read from the bytes.
 * One honest limit: the host is checked and then connected by name, so a server that changes its answer between the two (DNS rebinding) is not
 * stopped by this check alone. The picture is only stored as a file and never run.
 *
 * The texts of the tools (and docs/MCP.md, which is built from them) were written together, so edit both or run McpDocs.render again.
 */
object McpTextureMapTools {
    private const val FETCH_MAX_BYTES = 4_000_000
    private const val FETCH_MAX_HOPS = 3
    private val MAP_FIELDS = listOf("normalMap", "ormMap", "emissiveMap", "envMap")

    private fun bad(message: String, hint: String): Nothing = throw McpError("E_ARGS", message, hint)
    private fun fetchFailed(message: String, hint: String): Nothing = throw McpError("E_FETCH", message, hint)

    private fun writable(w: StudioWriter) {
        if (!w.allowed()) throw McpError("E_WRITE_OFF", "Writing is switched off.", "Ask the user to turn on Write on the AI (MCP) page.")
    }

    // ------------------------------------------------------------------------------------------------ set_material_maps

    private fun setMaterialMaps(w: StudioWriter, a: JSONObject): String {
        writable(w)
        return synchronized(w) {
            val (id, stored) = McpMaterials.project(w, a)
            val slot = a.optString("slot").trim()
            if (!SceneMaterials.slotNameOk(slot)) bad("\"$slot\" is not a valid slot name.", "A slot name uses letters, digits, _ and - only, for example \"brick\".")
            val files = PluginPackage.list(stored).map { it.path }.toSet()
            val fields = LinkedHashMap<String, Any?>()
            for (f in MAP_FIELDS) {
                if (!a.has(f)) continue
                val raw = if (a.isNull(f)) "" else a.optString(f).trim()
                if (raw.isEmpty()) { fields[f] = null; continue }
                val clean = GlTextures.cleanSrc(raw) ?: bad("\"$raw\" is not a picture file name.", "Send a picture of the project, for example textures/brick_orm.png.")
                if (clean !in files) throw McpError("E_NOT_FOUND", "No picture \"$clean\" in this project.", "Make it with generate_texture, or put it there with import_texture or fetch_texture first.")
                fields[f] = clean
            }
            if (fields.isEmpty()) bad("No map was named.", "Send at least one of: ${MAP_FIELDS.joinToString(", ")}.")
            val scene = McpMaterials.scenePath(stored, JSONObject().put("path", a.optString("scene")))
            val edit = try {
                SceneMaterials.setSlot(scene, McpMaterials.sceneText(stored, scene), slot, fields, emptyList())
            } catch (e: IllegalArgumentException) {
                bad("Not changed: ${e.message}", "Nothing was saved. Call scene_materials to see the scene file.")
            }
            val next = try {
                PluginPackage.write(stored, scene, edit.text)
            } catch (e: IllegalArgumentException) {
                bad("Not saved: ${e.message}", "Nothing was changed.")
            }
            w.save(id, stored, next)
            "In $scene: ${edit.summary}\n" +
                "A map is read only by a shader file that asks for it: // kb: normalmap, // kb: orm (kbAo, kbRough, kbMetal) or // kb: emissive (kbEmissive), or kbEnv for envMap. " +
                "The slot needs a shader (set_material_slot, or write_starter_shader pbr_lite, which asks for all of them). The undo tool brings the previous version back."
        }
    }

    // ------------------------------------------------------------------------------------------------ fetch_texture

    private class Fetched(val bytes: ByteArray, val finalUrl: String)

    /** True for an address that is not a public internet address. */
    internal fun blockedAddress(a: InetAddress): Boolean {
        if (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return true
        val b = a.address
        if (b.size == 4) {
            val x = b[0].toInt() and 0xFF
            val y = b[1].toInt() and 0xFF
            if (x == 0 || x >= 224) return true                    // "this" network, multicast and reserved
            if (x == 100 && y in 64..127) return true              // carrier-grade NAT
            if (x == 169 && y == 254) return true
            if (x == 192 && y == 0 && (b[2].toInt() and 0xFF) == 0) return true
            if (x == 198 && (y == 18 || y == 19)) return true      // benchmarking range
        } else if (b.size == 16) {
            if ((b[0].toInt() and 0xFE) == 0xFC) return true       // fc00::/7, unique local
        }
        return false
    }

    private fun checkHost(host: String) {
        val all = try { InetAddress.getAllByName(host) } catch (e: Exception) { fetchFailed("The host \"$host\" cannot be found.", "Check the address.") }
        if (all.isEmpty() || all.any { blockedAddress(it) }) bad("\"$host\" is a private or local address.", "Only public internet addresses can be fetched.")
    }

    private fun download(start: String): Fetched {
        var url = start
        var hops = 0
        while (hops <= FETCH_MAX_HOPS) {
            val uri = try { URI(url) } catch (e: Exception) { bad("\"$url\" is not a valid address.", "Send a full https:// address.") }
            if (!"https".equals(uri.scheme, ignoreCase = true)) bad("Only https:// addresses can be fetched.", "Use the https:// version of the address.")
            if (uri.userInfo != null) bad("An address with a user name or password is not allowed.", "Remove it from the address.")
            if (uri.port != -1 && uri.port != 443) bad("Only the standard https port is allowed.", "Remove the port from the address.")
            val host = uri.host ?: bad("The address has no host.", "Send a full https:// address.")
            checkHost(host)
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 8000
                c.readTimeout = 12000
                c.requestMethod = "GET"
                c.setRequestProperty("User-Agent", "PocketLight-MCP/1 (texture fetch)")
                c.setRequestProperty("Accept", "image/png,image/jpeg,image/webp;q=0.9,*/*;q=0.1")
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location") ?: fetchFailed("The server redirected without a new address.", "Try another address.")
                    url = uri.resolve(loc).toString()
                    hops++
                    continue
                }
                if (code != 200) fetchFailed("The server answered $code.", "Check the address, or send the picture with import_texture.")
                val len = c.contentLengthLong
                if (len > FETCH_MAX_BYTES) fetchFailed("The picture is ${len / 1000} KB, more than the ${FETCH_MAX_BYTES / 1000} KB limit.", "Use a smaller picture.")
                val out = ByteArrayOutputStream()
                c.inputStream.use { ins ->
                    val buf = ByteArray(16384)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > FETCH_MAX_BYTES) fetchFailed("The picture is more than ${FETCH_MAX_BYTES / 1000} KB.", "Use a smaller picture.")
                    }
                }
                return Fetched(out.toByteArray(), url)
            } catch (e: IOException) {
                fetchFailed("The download failed: ${e.message}", "Try again, or send the picture with import_texture.")
            } finally {
                c.disconnect()
            }
        }
        fetchFailed("The address redirected more than $FETCH_MAX_HOPS times.", "Try the final address.")
    }

    private fun pictureKind(b: ByteArray): String? {
        if (b.size >= 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte()) return "png"
        if (b.size >= 4 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte()) return "jpg"
        if (b.size >= 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP") return "webp"
        return null
    }

    private fun fetchTexture(w: StudioWriter, a: JSONObject): String {
        writable(w)
        val url = a.optString("url").trim()
        if (url.isEmpty()) bad("Missing argument \"url\".", "Send an https:// address of a picture.")
        if (!a.optBoolean("confirm_rights", false)) bad("confirm_rights must be true.", "Send confirm_rights: true only when the picture is the user's own, was made for them, or is free to use for this.")
        val got = download(url)   // outside the lock: a slow server must not hold up other tools
        return synchronized(w) {
            val (id, stored) = McpMaterials.project(w, a)
            val kind = pictureKind(got.bytes) ?: bad("The download is not a .png, .jpg or .webp picture.", "Other kinds of file cannot be used here.")
            val given = a.optString("name").trim()
            val fromAddress = try { URI(got.finalUrl).path.orEmpty().substringAfterLast('/').substringBeforeLast('.') } catch (e: Exception) { "" }
            val stem = (if (given.isNotEmpty()) given.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.') else fromAddress)
                .replace(Regex("[^A-Za-z0-9_.-]"), "_").replace("..", "_").trim('.', '_').ifBlank { "fetched" }
            val folder = a.optString("folder").trim().trim('/').ifBlank { "textures" }
            val path = PluginPackage.cleanPath("$folder/$stem.$kind") ?: bad("\"$folder/$stem.$kind\" is not a valid file name.", "Use letters, digits, _ . - and / only in folder.")
            if (!a.optBoolean("replace") && PluginPackage.list(stored).any { it.path == path }) bad("\"$path\" already exists.", "Send replace: true to overwrite it, or another name.")
            val next = try {
                PluginPackage.putBytes(stored, path, got.bytes, replace = true)
            } catch (e: IllegalArgumentException) {
                bad("Not imported: ${e.message}", "Nothing was changed.")
            }
            w.save(id, stored, next)
            val report = TextureInspector.inspect(path, got.bytes)?.lines()?.joinToString("\n") ?: "$path: $kind file ${ModelReport.sizeText(got.bytes.size)}. The size could not be read from its header."
            "Fetched 1 picture into $id from ${got.finalUrl}.\n$report\nThe undo tool brings back the previous version. Keep only pictures the user has the right to use."
        }
    }

    fun tools(w: StudioWriter): List<McpTool> = listOf(
        McpTool(
            "set_material_maps", "Put maps on a material slot",
            "Sets the normal, packed ORM, emissive or environment picture of a material slot in a scene file, from pictures that are already in the project. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"slot":{"type":"string","description":"The material slot to change (made if it is new)."},"scene":{"type":"string","description":"Optional. The scene file, for example scenes/main.json. Default: the first scene file."},"normalMap":{"type":"string","description":"A picture of the project, or an empty text to take the map off."},"ormMap":{"type":"string","description":"The packed picture: red ambient occlusion, green roughness, blue metallic."},"emissiveMap":{"type":"string","description":"The glow picture."},"envMap":{"type":"string","description":"The environment picture (2:1, or a cube map as 6:1 or 4:3)."}},"required":["slot"]}""",
            "slot is the name of the material slot (made if it is new). Each map is the path of a picture of the project, for example textures/brick_orm.png, or an empty text to take that map off; maps you leave out stay as they were. normalMap is read by a shader file with the line // kb: normalmap. ormMap is a packed picture (red is ambient occlusion, green is roughness, blue is metallic; generate_texture makes one with maps [\"orm\"]); a shader file reads it with the line // kb: orm and the functions kbAo(), kbRough(x) and kbMetal(x), which scale the number you give by the picture. emissiveMap is the glow: a shader file with the line // kb: emissive calls kbEmissive() and adds it. envMap is the environment picture that kbEnv reads. The pbr_lite starter shader (write_starter_shader) asks for all of them. scene is the scene file (default: the first one). The undo tool brings the previous version back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.",
            readOnly = false
        ) { a -> setMaterialMaps(w, a) },
        McpTool(
            "fetch_texture", "Fetch a picture from the web",
            "Downloads one picture (.png, .jpg or .webp, up to 4 MB) from a public https address into the project's textures folder, so a picture made by an AI picture maker, or taken from a site the user may use, can become a texture. Needs the Write switch on the phone.",
            """{"type":"object","properties":{"project":{"type":"string"},"url":{"type":"string","description":"An https:// address of a picture."},"name":{"type":"string","description":"The file name without folder. Default: taken from the address."},"folder":{"type":"string","description":"Default textures."},"replace":{"type":"boolean","description":"Overwrite a file of the same name."},"confirm_rights":{"type":"boolean","description":"Must be true: the picture is the user's own, was made for them, or is free to use for this."}},"required":["url","confirm_rights"]}""",
            "url must start with https:// and point at a public address: localhost, the phone's own network and other private ranges are refused, a user name in the address is refused, and redirects are followed up to 3 times with every step checked the same way. The kind of picture is read from the first bytes of the file, not from what the server says, and the file gets the matching ending. name is the file name without folder (default: taken from the address); folder defaults to textures; replace: true overwrites a file of the same name. confirm_rights must be true: it says the picture is the user's own, was made for them, or is free to use for this; the tool does not run without it. The answer gives the final address, the size and the memory the picture needs. A picture made by a picture maker is usually only colour: fetch it, look at it with view_texture, use it as the albedo, and make the normal, roughness and occlusion maps with generate_texture or send your own with import_texture, then put them on a slot with set_material_maps. The undo tool brings the previous version back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_FETCH`.",
            readOnly = false
        ) { a -> fetchTexture(w, a) }
    )
}
