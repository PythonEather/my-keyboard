package com.expressive.keyboard

/*
 * 12.2.0 beta 6, PocketLight Textures: put a picture on an object, and material slots, edited in the text of a scene file.
 *
 *  - [setObjectTexture] puts a picture (or "no picture", or the model's own again) on one object of a scene file.
 *  - [setSlot] makes or changes a material slot (`materials` of the scene file) and can hand it to objects.
 *  - [describe] lists the slots and what each object of a scene file has, for the MCP tool scene_materials.
 *  - 12.2.0 beta 11: [setObjectShader] puts a shader file (see [ShaderHook]) on one object, for the MCP tool set_object_shader.
 *
 * Both edits work on the JSON of the file as it is (MiniJson in, SceneFile.toText out), so every other field stays as it was; only the
 * layout of the text is the Studio's own (one line for each top-level field and one for each object), as when Save scene writes it.
 * Only the objects the file itself lists can be edited: an object of a linked map is changed in the map file.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object SceneMaterials {
    const val MAX_SLOTS = 32
    private val NAME = Regex("[A-Za-z0-9_-]{1,40}")

    fun slotNameOk(n: String): Boolean = NAME.matches(n)

    class Edit(val text: String, val summary: String)

    private fun root(path: String, text: String): LinkedHashMap<String, Any?> {
        val v = try { MiniJson.parse(text.removePrefix("\uFEFF")) } catch (e: Exception) { throw IllegalArgumentException("$path is not valid JSON: ${e.message}") }
        require(v is Map<*, *>) { "$path must be a JSON object { … }" }
        val format = v["format"]
        require(format == null || format == SceneFile.FORMAT) { "$path has \"format\": \"$format\"; a scene file says \"${SceneFile.FORMAT}\"" }
        val out = LinkedHashMap<String, Any?>()
        for ((k, x) in v) if (k is String) out[k] = x
        return out
    }

    private fun plain(m: Map<*, *>): LinkedHashMap<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for ((k, x) in m) if (k is String) out[k] = x
        return out
    }

    private fun objectsOf(m: Map<String, Any?>): ArrayList<Any?> {
        val o = m["objects"]
        require(o == null || o is List<*>) { "\"objects\" must be a list" }
        return ArrayList((o as? List<*>) ?: emptyList<Any?>())
    }

    private fun indexOf(objects: List<Any?>, id: String): Int =
        objects.indexOfFirst { (it as? Map<*, *>)?.get("id") == id }

    private fun notThere(id: String): Nothing =
        throw IllegalArgumentException("The scene file does not list an object \"$id\" itself. An object of a linked map is changed in the map file, and an object that only the plugin's code adds is not in the file.")

    private fun slotsOf(m: Map<String, Any?>): LinkedHashMap<String, Any?> {
        val t = m["materials"]
        require(t == null || t is Map<*, *>) { "\"materials\" must be an object like { \"brick\": { \"texture\": \"textures/brick.png\" } }" }
        return plain((t as? Map<*, *>) ?: emptyMap<Any?, Any?>())
    }

    /**
     * Puts [texture] on the object [objectId]: a picture path, "" for no picture, or null to go back to the model's own picture. An object that
     * used a material slot takes the slot's values as its own first (it lets go of the slot), because the slot is shared.
     */
    fun setObjectTexture(path: String, text: String, objectId: String, texture: String?): Edit {
        val m = root(path, text)
        val objects = objectsOf(m)
        val i = indexOf(objects, objectId)
        if (i < 0) notThere(objectId)
        val clean = when {
            texture == null -> null
            texture.isEmpty() -> ""
            else -> GlTextures.cleanSrc(texture) ?: throw IllegalArgumentException("\"$texture\" is not a usable picture name")
        }
        val t = plain(objects[i] as Map<*, *>)
        val had = t["material"]
        val own = LinkedHashMap<String, Any?>()
        var left: String? = null
        when (had) {
            is Map<*, *> -> own.putAll(plain(had))
            is String -> {
                (slotsOf(m)[had] as? Map<*, *>)?.let { own.putAll(plain(it)) }
                left = had
            }
            else -> {}
        }
        if (clean == null) own.remove("texture") else own["texture"] = clean
        if (own.isEmpty()) t.remove("material") else t["material"] = own
        objects[i] = t
        m["objects"] = objects
        val what = when (clean) { null -> "the model's own picture"; "" -> "no picture"; else -> clean }
        val summary = "$objectId now has $what" + (left?.let { " (it let go of the material slot \"$it\"; the slot itself is unchanged)" } ?: "") + "."
        return Edit(SceneFile.toText(m), summary)
    }

    /**
     * 12.2.0 beta 11: puts the shader file [shader] on the object [objectId] (a project path ending in .frag or .glsl), or takes it off with null or "".
     * Like [setObjectTexture], an object that used a material slot takes the slot's values as its own first (it lets go of the slot).
     */
    fun setObjectShader(path: String, text: String, objectId: String, shader: String?): Edit {
        val m = root(path, text)
        val objects = objectsOf(m)
        val i = indexOf(objects, objectId)
        if (i < 0) notThere(objectId)
        val clean: String? = if (shader.isNullOrEmpty()) null else (ShaderHook.cleanPath(shader)
            ?: throw IllegalArgumentException("\"$shader\" is not a usable shader file name (a .frag or .glsl file of the project, for example shaders/pulse.frag)"))
        val t = plain(objects[i] as Map<*, *>)
        val had = t["material"]
        val own = LinkedHashMap<String, Any?>()
        var left: String? = null
        when (had) {
            is Map<*, *> -> own.putAll(plain(had))
            is String -> {
                (slotsOf(m)[had] as? Map<*, *>)?.let { own.putAll(plain(it)) }
                left = had
            }
            else -> {}
        }
        if (clean == null) own.remove("shader") else own["shader"] = clean
        if (own.isEmpty()) t.remove("material") else t["material"] = own
        objects[i] = t
        m["objects"] = objects
        val what = if (clean == null) "no shader of its own (the built-in shader)" else "the shader $clean"
        val summary = "$objectId now has $what" + (left?.let { " (it let go of the material slot \"$it\"; the slot itself is unchanged)" } ?: "") + "."
        return Edit(SceneFile.toText(m), summary)
    }

    /**
     * 12.2.0 beta 75: puts the picture [picture] (a file of the project) in the material field [field] (`normalMap` or `envMap`) of the object [objectId],
     * or takes it off with null or "". Like [setObjectShader], an object that used a material slot takes the slot's values as its own first.
     */
    fun setObjectPicture(path: String, text: String, objectId: String, field: String, picture: String?): Edit {
        require(field == "normalMap" || field == "envMap" || field == "ormMap" || field == "emissiveMap") { "\"$field\" is not a picture field of a material" }
        val m = root(path, text)
        val objects = objectsOf(m)
        val i = indexOf(objects, objectId)
        if (i < 0) notThere(objectId)
        val clean: String? = if (picture.isNullOrEmpty()) null else (GlTextures.cleanSrc(picture)
            ?: throw IllegalArgumentException("\"$picture\" is not a usable picture file name (a file of the project, for example textures/brick_n.png)"))
        val t = plain(objects[i] as Map<*, *>)
        val had = t["material"]
        val own = LinkedHashMap<String, Any?>()
        var left: String? = null
        when (had) {
            is Map<*, *> -> own.putAll(plain(had))
            is String -> {
                (slotsOf(m)[had] as? Map<*, *>)?.let { own.putAll(plain(it)) }
                left = had
            }
            else -> {}
        }
        if (clean == null) own.remove(field) else own[field] = clean
        if (own.isEmpty()) t.remove("material") else t["material"] = own
        objects[i] = t
        m["objects"] = objects
        val what = if (clean == null) "no $field" else "the $field $clean"
        val summary = "$objectId now has $what" + (left?.let { " (it let go of the material slot \"$it\"; the slot itself is unchanged)" } ?: "") + "."
        return Edit(SceneFile.toText(m), summary)
    }

    /**
     * Makes the slot [name], or changes it: each key of [fields] (texture, color, emissive, specular, shininess ...) replaces that key of the
     * slot, a null value removes it, and keys not named stay as they were. [assign] are ids of objects that then use the slot (what they had
     * as their own material is replaced by the name).
     */
    fun setSlot(path: String, text: String, name: String, fields: Map<String, Any?>, assign: List<String>): Edit {
        require(slotNameOk(name)) { "\"$name\" is not a usable slot name (letters, digits, _ and - only, up to 40)" }
        val m = root(path, text)
        val slots = slotsOf(m)
        val existed = slots[name] is Map<*, *>
        if (!existed && slots.size >= MAX_SLOTS) throw IllegalArgumentException("A scene file holds at most $MAX_SLOTS material slots")
        val slot = plain((slots[name] as? Map<*, *>) ?: emptyMap<Any?, Any?>())
        for ((k, v) in fields) if (v == null) slot.remove(k) else slot[k] = v
        slots[name] = slot
        val objects = objectsOf(m)
        for (id in assign.distinct()) {
            val i = indexOf(objects, id)
            if (i < 0) notThere(id)
            val t = plain(objects[i] as Map<*, *>)
            t["material"] = name
            objects[i] = t
        }
        // the table goes after "models" (or "name") the first time, and stays where it is after that
        val out = LinkedHashMap<String, Any?>()
        val had = m.containsKey("materials")
        val after = if (m.containsKey("models")) "models" else "name"
        var placed = false
        for ((k, v) in m) {
            if (k == "materials") { out[k] = slots; placed = true; continue }
            out[k] = if (k == "objects" && assign.isNotEmpty()) objects else v
            if (!had && !placed && k == after) { out["materials"] = slots; placed = true }
        }
        if (!placed) out["materials"] = slots
        if (assign.isNotEmpty() && !out.containsKey("objects")) out["objects"] = objects
        val used = assign.distinct()
        val summary = (if (existed) "Changed the material slot \"$name\"" else "Made the material slot \"$name\"") +
            (if (used.isEmpty()) "." else "; " + used.joinToString(", ") + (if (used.size == 1) " uses" else " use") + " it now.")
        return Edit(SceneFile.toText(out), summary)
    }

    private fun hex(c: FloatArray): String =
        "#%02x%02x%02x".format((c[0] * 255f + 0.5f).toInt().coerceIn(0, 255), (c[1] * 255f + 0.5f).toInt().coerceIn(0, 255), (c[2] * 255f + 0.5f).toInt().coerceIn(0, 255))

    private fun slotLine(name: String, s: SceneMaterial, users: Int): String {
        val parts = ArrayList<String>()
        s.texture?.let { parts += if (it.isEmpty()) "no picture" else "picture $it" }
        s.color?.let { parts += "colour ${hex(it)}" }
        s.emissive?.let { parts += "emission ${hex(it)}" }
        s.shininess?.let { parts += "shininess ${SceneSource.fmt(it)}" }
        s.specular?.let { parts += "specular ${SceneSource.fmt(it)}" }
        s.shader?.let { parts += "shader $it" }
        return "  $name: " + (if (parts.isEmpty()) "nothing set" else parts.joinToString(", ")) + " (used by $users object" + (if (users == 1) "" else "s") + ")"
    }

    /**
     * What the file holds, for the MCP tool scene_materials: the slots, and the objects that have a picture or a slot. [exists] says
     * whether a picture path is a file of the project (a missing one is marked). Throws IllegalArgumentException for a file that cannot be read.
     */
    fun describe(path: String, text: String, readText: (String) -> String?, exists: (String) -> Boolean, maxObjects: Int): String {
        val problems = ArrayList<String>()
        val loaded = SceneFile.load(path, text, readText, problems)
            ?: throw IllegalArgumentException("$path is not a scene file: ${problems.firstOrNull() ?: "unknown format"}")
        val objects = (loaded.scene["objects"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        val slots = loaded.keep.slots
        val sb = StringBuilder(path).append('\n')
        val users = HashMap<String, Int>()
        for (o in objects) ((o["material"] as? Map<*, *>)?.get("slot") as? String)?.let { users[it] = (users[it] ?: 0) + 1 }
        if (slots.isEmpty()) sb.append("Material slots: none.\n")
        else {
            sb.append("Material slots (${slots.size}):\n")
            for ((n, s) in slots) sb.append(slotLine(n, s, users[n] ?: 0)).append('\n')
        }
        val lines = ArrayList<String>()
        var plainCount = 0
        for (o in objects) {
            val mat = o["material"] as? Map<*, *>
            val tex = mat?.get("texture") as? String
            val slot = mat?.get("slot") as? String
            val shader = mat?.get("shader") as? String
            if (tex == null && slot == null && shader == null) { plainCount++; continue }
            val bits = ArrayList<String>()
            if (slot != null) bits += "slot $slot"
            if (tex != null) bits += if (tex.isEmpty()) "no picture" else "picture $tex" + (if (!tex.startsWith("data:") && !exists(tex)) " (not in the project)" else "")
            if (shader != null) bits += "shader $shader" + (if (!exists(shader)) " (not in the project)" else "")
            lines += "  ${o["id"] ?: "?"}: " + bits.joinToString(", ")
        }
        sb.append("Objects: ${objects.size}; ${lines.size} with a picture or a slot, $plainCount without.\n")
        for (l in lines.take(maxObjects)) sb.append(l).append('\n')
        if (lines.size > maxObjects) sb.append("${lines.size - maxObjects} more are not shown. Send a bigger max_objects.\n")
        for (p in problems.take(8)) sb.append("Problem: ").append(p).append('\n')
        return sb.toString().trimEnd()
    }
}
