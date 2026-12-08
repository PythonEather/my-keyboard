package com.expressive.keyboard

import java.io.File
import java.lang.ref.SoftReference

/** 12.1.0 beta 50: where a plugin's pack lives, how it is made, and what the last model loads did. No Android classes. */
internal object PackStore {
    private var openKey = ""
    private var open = SoftReference<ModelPack.Pack>(null)
    private val loads = ArrayList<String>()

    fun file(dir: File, pluginId: String): File =
        File(File(dir, "plpack"), pluginId.replace(Regex("[^A-Za-z0-9_.-]"), "_") + ".plpack")

    fun isModel(path: String): Boolean = path.endsWith(".glb", true) || path.endsWith(".gltf", true) || path.endsWith(".obj", true)

    /** What a pack item is checked against: the model file, and for .obj also the .mtl files it names, so an edited material is noticed. */
    fun source(path: String, bytes: ByteArray, read: (String) -> ByteArray?): ByteArray {
        if (!path.endsWith(".obj", true)) return bytes
        val out = java.io.ByteArrayOutputStream()
        out.write(bytes)
        for (raw in String(bytes, Charsets.UTF_8).lineSequence()) {
            val line = raw.trim()
            if (!line.startsWith("mtllib ") && !line.startsWith("mtllib\t")) continue
            read(joinPath(path.substringBeforeLast('/', ""), line.substring(6).trim()))?.let { out.write(0); out.write(it) }
        }
        return out.toByteArray()
    }

    /** Packs every .obj, and every glTF model that needs no other file. Returns packed to skipped. */
    fun build(out: File, paths: Collection<String>, read: (String) -> ByteArray?): Pair<Int, Int> {
        val entries = ArrayList<ModelPack.Entry>()
        var skipped = 0
        for (path in paths.filter(::isModel).sorted()) {
            val bytes = read(path)?.takeIf { it.size <= GlTextures.MAX_FILE_BYTES }
            var outside = false
            val model = bytes?.let { b ->
                runCatching {
                    val dir = path.substringBeforeLast('/', "")
                    if (path.endsWith(".obj", true)) ObjParser.parse(String(b, Charsets.UTF_8), dir) { read(it)?.let { m -> String(m, Charsets.UTF_8) } }
                    else GltfParser.parse(b) { uri ->
                        outside = true
                        read(joinPath(path.substringBeforeLast('/', ""), uri.replace("%20", " ")))
                    }
                }.getOrNull()
            }
            if (bytes != null && model != null && !outside) entries.add(ModelPack.Entry(path, source(path, bytes, read), model)) else skipped++
        }
        if (entries.isEmpty()) {
            out.delete()
        } else {
            out.parentFile?.mkdirs()
            val tmp = File(out.path + ".tmp")
            tmp.writeBytes(ModelPack.write(entries))
            check(tmp.renameTo(out)) { "could not save the pack" }
        }
        return entries.size to skipped
    }

    /** The packed model for [path], or null: load the file the old way. */
    @Synchronized
    fun model(dir: File, pluginId: String, path: String, bytes: ByteArray, read: (String) -> ByteArray?): ModelData? {
        val f = file(dir, pluginId)
        if (!f.isFile) return null
        val key = f.path + ":" + f.lastModified() + ":" + f.length()
        val pack = open.get()?.takeIf { key == openKey }
            ?: runCatching { ModelPack.read(f.readBytes()) }.getOrNull()?.also { openKey = key; open = SoftReference(it) }
        return pack?.takeIf { it.has(path) }?.model(path, source(path, bytes, read))
    }

    @Synchronized
    fun note(path: String, packed: Boolean, nanos: Long) {
        if (loads.size >= 48) loads.removeAt(0)
        loads.add(path.substringAfterLast('/') + (if (packed) " pack " else " parsed ") + (nanos / 100_000) / 10.0 + " ms")
    }

    @Synchronized
    fun line(): String? = if (loads.isEmpty()) null else "3D model loads: " + loads.joinToString("; ")
}
