package com.expressive.keyboard

import java.io.File
import java.lang.ref.SoftReference

/** 12.1.0 beta 50: where a plugin's pack lives, how it is made, and what the last model loads did. No Android classes. */
internal object PackStore {
    private var openKey = ""
    private var open = SoftReference<ModelPack.Pack>(null)
    private val loads = ArrayList<String>()
    private val pictures = ArrayList<String>()
    private var checkNanos = 0L

    fun isPicture(path: String): Boolean = path.endsWith(".png", true) || path.endsWith(".jpg", true) || path.endsWith(".jpeg", true) || path.endsWith(".webp", true)

    fun file(dir: File, pluginId: String): File =
        File(File(dir, "plpack"), pluginId.replace(Regex("[^A-Za-z0-9_.-]"), "_") + ".plpack")

    fun isModel(path: String): Boolean = path.endsWith(".glb", true) || path.endsWith(".gltf", true) || path.endsWith(".obj", true)

    /** What a pack item is checked against: the model file, and for .obj also the .mtl files it names, so an edited material is noticed. */
    fun source(path: String, bytes: ByteArray, read: (String) -> ByteArray?): ByteArray {
        if (!path.endsWith(".obj", true)) return bytes
        val out = java.io.ByteArrayOutputStream()
        out.write(bytes)
        for (name in materialFiles(bytes)) {
            read(joinPath(path.substringBeforeLast('/', ""), name))?.let { out.write(0); out.write(it) }
        }
        return out.toByteArray()
    }

    /** The names after `mtllib` at the start of a line. Looks at the bytes, so only those few lines become text. */
    fun materialFiles(b: ByteArray): List<String> {
        val found = ArrayList<String>()
        val n = b.size
        var i = 0
        while (i < n) {
            while (i < n && (b[i] == ' '.code.toByte() || b[i] == '\t'.code.toByte())) i++
            if (i + 6 < n && b[i] == 'm'.code.toByte() && b[i + 1] == 't'.code.toByte() && b[i + 2] == 'l'.code.toByte() &&
                b[i + 3] == 'l'.code.toByte() && b[i + 4] == 'i'.code.toByte() && b[i + 5] == 'b'.code.toByte() &&
                (b[i + 6] == ' '.code.toByte() || b[i + 6] == '\t'.code.toByte())
            ) {
                var e = i + 6
                while (e < n && b[e] != '\n'.code.toByte() && b[e] != '\r'.code.toByte()) e++
                val name = String(b, i + 6, e - i - 6, Charsets.UTF_8).trim()
                if (name.isNotEmpty()) found.add(name)
                i = e
            }
            while (i < n && b[i] != '\n'.code.toByte() && b[i] != '\r'.code.toByte()) i++
            i++
        }
        return found
    }

    /** Packs every .obj, and every glTF model that needs no other file. Returns packed to skipped. */
    fun build(out: File, paths: Collection<String>, encode: ((ByteArray) -> TexturePack.Image?)? = null, read: (String) -> ByteArray?): Pair<Int, Int> {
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
        val images = ArrayList<ModelPack.Picture>()
        if (encode != null) {
            for (path in paths.filter(::isPicture).sorted()) {
                val bytes = read(path)?.takeIf { it.size <= GlTextures.MAX_FILE_BYTES } ?: continue
                val img = runCatching { encode(bytes) }.getOrNull() ?: continue
                images.add(ModelPack.Picture(path, bytes, TexturePack.write(img)))
            }
        }
        if (entries.isEmpty() && images.isEmpty()) {
            out.delete()
        } else {
            out.parentFile?.mkdirs()
            val tmp = File(out.path + ".tmp")
            tmp.writeBytes(ModelPack.write(entries, images))
            check(tmp.renameTo(out)) { "could not save the pack" }
        }
        return entries.size to skipped
    }

    private fun packOf(dir: File, pluginId: String): ModelPack.Pack? {
        val f = file(dir, pluginId)
        if (!f.isFile) return null
        val key = f.path + ":" + f.lastModified() + ":" + f.length()
        return open.get()?.takeIf { key == openKey }
            ?: runCatching { ModelPack.read(f.readBytes()) }.getOrNull()?.also { openKey = key; open = SoftReference(it) }
    }

    /** The packed model for [path], or null: load the file the old way. */
    @Synchronized
    fun model(dir: File, pluginId: String, path: String, bytes: ByteArray, read: (String) -> ByteArray?): ModelData? {
        val pack = packOf(dir, pluginId)?.takeIf { it.has(path) } ?: return null
        val t0 = System.nanoTime()
        val src = source(path, bytes, read)
        checkNanos = System.nanoTime() - t0
        return pack.model(path, src)
    }

    /** The compressed picture for [path], or null: decode the file the old way. */
    @Synchronized
    fun picture(dir: File, pluginId: String, path: String, bytes: ByteArray): TexturePack.Image? =
        packOf(dir, pluginId)?.takeIf { it.hasPicture(path) }?.picture(path, bytes)?.let { TexturePack.read(it) }

    private fun ms(nanos: Long): Double = (nanos / 100_000) / 10.0

    @Synchronized
    fun note(path: String, packed: Boolean, nanos: Long) {
        if (loads.size >= 48) loads.removeAt(0)
        loads.add(path.substringAfterLast('/') + (if (packed) " pack " else " parsed ") + ms(nanos) + " ms" + (if (packed) " (check " + ms(checkNanos) + ")" else ""))
    }

    @Synchronized
    fun notePicture(path: String, packed: Boolean, nanos: Long, graphicsBytes: Long) {
        if (pictures.size >= 24) pictures.removeAt(0)
        pictures.add(path.substringAfterLast('/') + (if (packed) " etc1 " else " rgba ") + ms(nanos) + " ms " + graphicsBytes / 1024 + " KB")
    }

    @Synchronized
    fun line(): String? = if (loads.isEmpty()) null else "3D model loads: " + loads.joinToString("; ")

    @Synchronized
    fun pictureLine(): String? = if (pictures.isEmpty()) null else "3D pictures: " + pictures.joinToString("; ")
}
