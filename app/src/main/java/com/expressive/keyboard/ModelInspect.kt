package com.expressive.keyboard

import java.util.Locale
import kotlin.math.max

/*
 * 12.2.0 beta 4, PocketLight Phase 6.1: look at a model file before it goes into a project.
 *
 * [ModelInspector.inspect] loads the model with the engine's own parsers (ObjParser and GltfParser, the code a game uses), counts what
 * is in it, and says what is likely to cost too much on a cheap phone. It changes nothing. The Files tab (Import model) and the MCP
 * tools model_info and import_model show the text of [ModelReport.lines].
 *
 * The limits are rules of thumb, not measurements: the real cost of an object is in the Cost panel of the Scene tab.
 * No Android classes here, so it can run on a plain JVM.
 */

/** The size of a PNG or JPEG read from its header, without decoding the picture. */
internal object ImageSize {
    /** width and height, or null when the bytes are not a PNG or a JPEG this can read */
    fun of(b: ByteArray): IntArray? {
        if (b.size >= 24 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte()) {
            val w = be32(b, 16)
            val h = be32(b, 20)
            return if (w in 1..65535 && h in 1..65535) intArrayOf(w, h) else null
        }
        if (b.size > 4 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()) {
            var i = 2
            while (i + 9 < b.size) {
                if (b[i] != 0xFF.toByte()) { i++; continue }
                val m = b[i + 1].toInt() and 0xFF
                if (m == 0xFF) { i++; continue }
                if (m == 0xD9) return null
                if (m == 0xD8 || m == 0x01 || m in 0xD0..0xD7) { i += 2; continue }
                val len = ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
                if (m in 0xC0..0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) {
                    val h = ((b[i + 5].toInt() and 0xFF) shl 8) or (b[i + 6].toInt() and 0xFF)
                    val w = ((b[i + 7].toInt() and 0xFF) shl 8) or (b[i + 8].toInt() and 0xFF)
                    return if (w > 0 && h > 0) intArrayOf(w, h) else null
                }
                if (len < 2) return null
                i += 2 + len
            }
        }
        return null
    }

    private fun be32(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)
}

/** What [ModelInspector.inspect] found. [error] is set when the model could not be read; the counts are then zero. */
internal class ModelReport(
    val path: String,
    val bytes: Int,
    val format: String,
    val parts: Int,
    val triangles: Int,
    val vertices: Int,
    val materials: Int,
    val pictures: List<Picture>,
    /** files the model asks for and the project does not have */
    val missing: List<String>,
    val bones: Int,
    val clips: List<Clip>,
    /** width (x), height (y) and depth (z) in the model's own units */
    val size: FloatArray,
    val error: String?,
    val warnings: List<String>,
    /** 12.2.0 beta 61: what the model gets in the game (lower-detail copies). Empty where the native library is not there. */
    val lod: List<String> = emptyList()
) {
    class Picture(val name: String, val width: Int, val height: Int, val bytes: Int)
    class Clip(val name: String, val seconds: Float)

    fun longestSide(): Float = max(size[0], max(size[1], size[2]))

    /** The report as plain English lines: the same text the Studio dialog and the MCP tools show. */
    fun lines(): List<String> {
        val out = ArrayList<String>()
        out += "$path ($format, ${sizeText(bytes)})"
        if (error != null) {
            out += "Could not read the model: $error"
        } else {
            out += "Triangles $triangles, vertices $vertices, parts $parts, materials $materials"
            out += "Size ${num(size[0])} x ${num(size[1])} x ${num(size[2])} units (x, y, z), longest side ${num(longestSide())}"
            if (bones > 0 || clips.isNotEmpty()) {
                out += "Bones $bones, clips ${clips.size}" + (if (clips.isNotEmpty()) ": " + clips.joinToString(", ") { it.name + " " + num(it.seconds) + " s" } else "")
            }
            for (p in pictures) out += "Picture ${p.name}" + (if (p.width > 0) " ${p.width}x${p.height}" else "") + ", " + sizeText(p.bytes)
        }
        out += lod
        if (missing.isNotEmpty()) out += "Missing files: " + missing.joinToString(", ")
        for (w in warnings) out += "Warning: $w"
        return out
    }

    companion object {
        fun num(x: Float): String = String.format(Locale.US, "%.2f", x)

        fun sizeText(b: Int): String = if (b >= 1024 * 1024) String.format(Locale.US, "%.1f MB", b / 1048576f) else (b / 1024 + 1).toString() + " KB"
    }
}

internal object ModelInspector {
    /** Rules of thumb for a Redmi 9C, not measurements. */
    const val TRIANGLES_BIG = 5_000
    const val TRIANGLES_HEAVY = 20_000
    const val TRIANGLES_BUDGET = 140_000
    const val PICTURE_BIG = 1024
    const val FILE_BIG = 1024 * 1024

    /** "OBJ", "GLB" or "glTF" by the file name, or null when it is not a model the engine reads. */
    fun format(path: String): String? = when (path.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "obj" -> "OBJ"
        "glb" -> "GLB"
        "gltf" -> "glTF"
        else -> null
    }

    /**
     * Reads [bytes] as the model at [path]. [read] gives the bytes of another file of the project by its full path (a .bin, a .mtl,
     * a picture) or null. It never throws: a model that cannot be read comes back with [ModelReport.error] set.
     */
    fun inspect(path: String, bytes: ByteArray, read: (String) -> ByteArray?): ModelReport {
        val fmt = format(path) ?: return failed(path, bytes.size, "?", "it is not a .obj, .glb or .gltf file", emptyList())
        val dir = path.substringBeforeLast('/', "")
        val missing = LinkedHashSet<String>()
        fun tracked(p: String): ByteArray? = read(p).also { if (it == null) missing.add(p) }
        val parsed = runCatching {
            if (fmt == "OBJ") ObjParser.parse(String(bytes, Charsets.UTF_8), dir) { p -> tracked(p)?.let { String(it, Charsets.UTF_8) } }
            else GltfParser.parse(bytes) { uri -> tracked(joinPath(dir, uri.replace("%20", " "))) }
        }
        val model = parsed.getOrNull()
            ?: return failed(path, bytes.size, fmt, parsed.exceptionOrNull()?.message ?: parsed.exceptionOrNull()?.javaClass?.simpleName ?: "unknown error", missing.toList())

        val materials = model.parts.mapNotNull { it.material }.distinct()
        val pictures = ArrayList<ModelReport.Picture>()
        val seen = HashSet<String>()
        for (m in materials) {
            val file = m.textureFile
            val embedded = m.textureBytes
            if (file != null) {
                if (seen.add(file)) {
                    val data = read(file)
                    if (data == null) missing.add(file) else pictures.add(picture(file.substringAfterLast('/'), data))
                }
            } else if (embedded != null && seen.add("#" + System.identityHashCode(embedded))) {
                pictures.add(picture("embedded " + (pictures.size + 1), embedded))
            }
        }

        val b = model.bounds()
        val size = floatArrayOf(b[3] - b[0], b[4] - b[1], b[5] - b[2])
        val bones = model.skeleton?.paletteSize ?: 0
        val clips = model.clips.values.map { ModelReport.Clip(it.name, it.duration) }

        val warnings = ArrayList<String>()
        val tris = model.triangleCount
        if (tris > TRIANGLES_BUDGET) {
            warnings += "$tris triangles is over the budget of 140,000 for one model (150,000 for a map). Check the Cost panel in the Scene tab."
        } else if (tris >= TRIANGLES_HEAVY) {
            warnings += "$tris triangles is heavy for a Redmi 9C, and worse if the model is placed many times. This is a rule of thumb, not a measurement: check the Cost panel in the Scene tab."
        } else if (tris >= TRIANGLES_BIG) {
            warnings += "$tris triangles is a lot for a model you place many times. This is a rule of thumb, not a measurement: check the Cost panel in the Scene tab."
        }
        if (bones > Skeleton.MAX_PALETTE) {
            warnings += "$bones bones is more than ${Skeleton.MAX_PALETTE}, so the engine draws this model in its rest pose and it will not animate."
        }
        val longest = max(size[0], max(size[1], size[2]))
        if (longest <= 0f) {
            warnings += "The model has no size: every point is in the same place."
        } else if (longest > 30f) {
            warnings += "The longest side is ${ModelReport.num(longest)} units. If your scene counts in metres this is huge: the model may have been made in centimetres. Add scale: 0.01, or fit: <the size you want>, to its entry in models."
        } else if (longest < 0.1f) {
            warnings += "The longest side is ${ModelReport.num(longest)} units, tiny for a scene in metres. Add fit: <the size you want> to its entry in models."
        }
        for (p in pictures) {
            if (p.width > PICTURE_BIG || p.height > PICTURE_BIG) {
                warnings += "${p.name} is ${p.width}x${p.height}. As a plain picture it takes about ${ModelReport.num(p.width.toFloat() * p.height * 4f / 1048576f)} MB of graphics memory. 512 or 1024 pixels is enough for a low-poly look."
            }
        }
        if (bytes.size > FILE_BIG) {
            warnings += "The file is ${ModelReport.sizeText(bytes.size)}. A project keeps it inside itself as base64 text, so many big files make the project slower to open and save. Not measured."
        }

        val lod = runCatching { MeshOptimize.preview(model) }.getOrDefault(emptyList())
        return ModelReport(path, bytes.size, fmt, model.parts.size, tris, model.vertexCount, materials.size, pictures, missing.toList(), bones, clips, size, null, warnings, lod)
    }

    private fun picture(name: String, data: ByteArray): ModelReport.Picture {
        val s = ImageSize.of(data)
        return ModelReport.Picture(name, s?.get(0) ?: 0, s?.get(1) ?: 0, data.size)
    }

    private fun failed(path: String, size: Int, fmt: String, why: String, missing: List<String>) =
        ModelReport(path, size, fmt, 0, 0, 0, 0, emptyList(), missing, 0, emptyList(), FloatArray(3), why, emptyList())
}
