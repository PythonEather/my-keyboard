package com.expressive.keyboard

/*
 * 12.2.0 beta 15, PocketLight Shaders: the material list of the shader editor (the model; the part you see is PluginStudioMaterials.kt).
 *
 * The list shows two things of the scene file that is open in the Scene tab:
 *  - the material slots (the `materials` table: a name, and the shader the slot names, if any), and
 *  - the objects the file itself lists (an object of a linked map is not in the file, so it is not here), each with the slot it names or
 *    the shader of its own material.
 *
 * Every change is a function of the scene file text that gives back a new text (SceneMaterials.Edit), so the Studio can put it in
 * place of the old one exactly as the Inspector does, and the MCP tools can use the same editing rules:
 *  - [useOnObject]   puts a shader file on one object (or takes it off), like the MCP tool set_object_shader. An object that named a slot
 *                    takes the slot's values as its own first and lets go of the slot (the slot is not changed).
 *  - [useOnSlot]     puts a shader file on a slot (or takes it off). Every object that names the slot gets it.
 *  - [newSlot]       makes a slot that already names the shader, with the first free name `materialN`.
 *  - [giveToSlot]    makes one object name a slot; the values it had of its own are replaced by the slot.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object MaterialList {
    /** The most objects the list shows; the rest are counted. */
    const val MAX_OBJECTS = 300

    class SlotRow(val name: String, val shader: String?, val users: Int)

    /** [slot] is the slot the object names, [shader] the shader file that applies to it (the slot's, or its own), [ownMaterial] says the object has a material of its own. */
    class ObjectRow(val id: String, val slot: String?, val shader: String?, val ownMaterial: Boolean)

    class Listing(val slots: List<SlotRow>, val objects: List<ObjectRow>, val objectCount: Int)

    /** Reads the slots and objects of a scene file text. Throws IllegalArgumentException with a plain message when the text is not a scene file. */
    fun read(path: String, text: String): Listing {
        val v = try { MiniJson.parse(text.removePrefix("\uFEFF")) } catch (e: Exception) { throw IllegalArgumentException("$path is not valid JSON: ${e.message}") }
        require(v is Map<*, *>) { "$path must be a JSON object { … }" }
        val slotShader = LinkedHashMap<String, String?>()
        (v["materials"] as? Map<*, *>)?.forEach { (k, s) ->
            if (k is String && s is Map<*, *>) slotShader[k] = (s["shader"] as? String)?.takeIf { it.isNotEmpty() }
        }
        val objects = (v["objects"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        val users = HashMap<String, Int>()
        val rows = ArrayList<ObjectRow>()
        for (o in objects) {
            val id = o["id"] as? String ?: continue
            when (val mat = o["material"]) {
                is String -> {
                    users[mat] = (users[mat] ?: 0) + 1
                    rows += ObjectRow(id, mat, slotShader[mat], false)
                }
                is Map<*, *> -> rows += ObjectRow(id, null, (mat["shader"] as? String)?.takeIf { it.isNotEmpty() }, true)
                else -> rows += ObjectRow(id, null, null, false)
            }
        }
        val slots = slotShader.map { (name, shader) -> SlotRow(name, shader, users[name] ?: 0) }
        return Listing(slots, rows.take(MAX_OBJECTS), rows.size)
    }

    private fun shaderOk(shader: String): String =
        ShaderHook.cleanPath(shader) ?: throw IllegalArgumentException("\"$shader\" is not a shader file name (a .frag or .glsl file of the project).")

    private fun needSlot(path: String, text: String, slot: String) {
        require(read(path, text).slots.any { it.name == slot }) { "The scene file has no material slot \"$slot\"." }
    }

    fun useOnObject(path: String, text: String, objectId: String, shader: String?): SceneMaterials.Edit =
        SceneMaterials.setObjectShader(path, text, objectId, if (shader.isNullOrEmpty()) null else shaderOk(shader))

    fun useOnSlot(path: String, text: String, slot: String, shader: String?): SceneMaterials.Edit {
        needSlot(path, text, slot)
        val clean: String? = if (shader.isNullOrEmpty()) null else shaderOk(shader)
        return SceneMaterials.setSlot(path, text, slot, mapOf("shader" to clean), emptyList())
    }

    /** 12.2.0 beta 75: a picture file name for the `normalMap` / `envMap` fields ("" or null takes the picture off). */
    private fun pictureOk(picture: String): String =
        GlTextures.cleanSrc(picture) ?: throw IllegalArgumentException("\"$picture\" is not a picture file name (a file of the project, for example textures/brick_n.png).")

    fun pictureOnObject(path: String, text: String, objectId: String, field: String, picture: String?): SceneMaterials.Edit =
        SceneMaterials.setObjectPicture(path, text, objectId, field, if (picture.isNullOrEmpty()) null else pictureOk(picture))

    fun pictureOnSlot(path: String, text: String, slot: String, field: String, picture: String?): SceneMaterials.Edit {
        require(field == "normalMap" || field == "envMap" || field == "ormMap" || field == "emissiveMap") { "\"$field\" is not a picture field of a material." }
        needSlot(path, text, slot)
        val clean: String? = if (picture.isNullOrEmpty()) null else pictureOk(picture)
        return SceneMaterials.setSlot(path, text, slot, mapOf(field to clean), emptyList())
    }

    /** The first free `materialN` among [existing]. */
    fun freshSlotName(existing: Collection<String>): String {
        var n = 1
        while (existing.contains("material$n")) n++
        return "material$n"
    }

    /** Makes a slot that names [shader]. Returns its name and the new text. */
    fun newSlot(path: String, text: String, shader: String): Pair<String, SceneMaterials.Edit> {
        val clean = shaderOk(shader)
        val name = freshSlotName(read(path, text).slots.map { it.name })
        return name to SceneMaterials.setSlot(path, text, name, mapOf("shader" to clean), emptyList())
    }

    fun giveToSlot(path: String, text: String, objectId: String, slot: String): SceneMaterials.Edit {
        needSlot(path, text, slot)
        return SceneMaterials.setSlot(path, text, slot, emptyMap(), listOf(objectId))
    }
}
