package com.expressive.keyboard

import java.util.Locale

/*
 * 12.2.0 beta 4, PocketLight Phase 6.1: what Import model does with the files the user picked.
 *
 * [plan] turns the picked files into the files that would be written (names made safe, references inside a .gltf, .obj or .mtl
 * changed to match) and a [ModelReport] for every model among them, found with the same loader a game uses. It changes nothing.
 * [apply] writes the plan into a project's stored text, one new text back, so a failure half way leaves the project as it was.
 *
 * No Android classes here, so it can run on a plain JVM.
 */
internal object ModelImport {
    /** The folder in the project where imported files go. A model's other files must sit next to it. */
    const val FOLDER = "models/"

    val EXTENSIONS = setOf("glb", "gltf", "obj", "mtl", "bin", "png", "jpg", "jpeg", "webp")

    /** A file the user picked. [bytes] is null when it could not be read or is longer than [PluginPackage.IMPORT_LIMIT]. */
    class Picked(val name: String, val bytes: ByteArray?)

    /** A file that would be written. [replaces] is true when the project already has a file at [path]. */
    class Planned(val path: String, val bytes: ByteArray, val replaces: Boolean)

    class Plan(val files: List<Planned>, val reports: List<ModelReport>, val refused: List<String>)

    class Credit(val license: String, val author: String, val source: String) {
        fun isEmpty(): Boolean = license.isBlank() && author.isBlank() && source.isBlank()
    }

    /** A file name made of letters, digits, `_`, `-` and one dot before the extension (the extension in lower case). */
    fun safeName(raw: String): String {
        val base = raw.replace('\\', '/').substringAfterLast('/').trim()
        val ext = base.substringAfterLast('.', "").lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        val stem = base.substringBeforeLast('.', base).replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').take(60).ifEmpty { "model" }
        return if (ext.isEmpty()) stem else "$stem.$ext"
    }

    /**
     * [picked] are the files the user chose, [existing] the paths the project already has, [read] gives the bytes of a file the
     * project already has (a model may use a picture that is there already).
     */
    fun plan(picked: List<Picked>, existing: Set<String>, read: (String) -> ByteArray?): Plan {
        class Item(val original: String, val name: String, val bytes: ByteArray)

        val refused = ArrayList<String>()
        val taken = HashSet<String>()
        val items = ArrayList<Item>()
        for (p in picked) {
            val ext = p.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            val bytes = p.bytes
            if (ext !in EXTENSIONS) {
                refused += "${p.name}: not a model, a picture, a .bin or an .mtl file"
                continue
            }
            if (bytes == null) {
                refused += "${p.name}: could not be read, or it is more than ${PluginPackage.IMPORT_LIMIT / 1024} KB. Put big files into a .zip and import that as a project."
                continue
            }
            if (bytes.isEmpty()) {
                refused += "${p.name}: the file is empty"
                continue
            }
            val safe = safeName(p.name)
            var name = safe
            var n = 2
            while (!taken.add(name)) {
                name = safe.substringBeforeLast('.') + "_" + n + "." + safe.substringAfterLast('.')
                n++
            }
            items += Item(p.name.replace('\\', '/').substringAfterLast('/'), name, bytes)
        }

        // a renamed file is renamed inside the texts that name it, so the model still finds it
        val renames = items.filter { it.original != it.name }.sortedByDescending { it.original.length }
        val textTypes = setOf("gltf", "obj", "mtl")
        fun fixed(item: Item): ByteArray {
            if (renames.isEmpty() || item.name.substringAfterLast('.') !in textTypes) return item.bytes
            var text = String(item.bytes, Charsets.UTF_8)
            for (r in renames) text = text.replace(r.original, r.name).replace(r.original.replace(" ", "%20"), r.name)
            return text.toByteArray(Charsets.UTF_8)
        }

        val files = items.map { Planned(FOLDER + it.name, fixed(it), (FOLDER + it.name) in existing) }
        val byPath = files.associateBy { it.path }
        val lookup: (String) -> ByteArray? = { path -> byPath[path]?.bytes ?: read(path) }
        val reports = files.filter { ModelInspector.format(it.path) != null }.map { ModelInspector.inspect(it.path, it.bytes, lookup) }
        return Plan(files, reports, refused)
    }

    /** Writes the plan (and the credit file of every model, when [credit] has anything) into the stored project text. */
    fun apply(stored: String, plan: Plan, credit: Credit): String {
        val puts = ArrayList<Pair<String, ByteArray>>()
        for (f in plan.files) puts.add(f.path to f.bytes)
        if (!credit.isEmpty()) {
            for (r in plan.reports) puts.add(creditPath(r.path) to creditText(r.path, credit).toByteArray(Charsets.UTF_8))
        }
        return if (puts.isEmpty()) stored else PluginPackage.putAll(stored, puts)
    }

    /** `models/fox.glb` has its credit in `models/fox.license.json`. */
    fun creditPath(modelPath: String): String = modelPath.substringBeforeLast('.') + ".license.json"

    fun creditText(modelPath: String, c: Credit): String {
        val m = LinkedHashMap<String, Any?>()
        m["format"] = "kb-model-credit"
        m["version"] = 1
        m["model"] = modelPath
        if (c.license.isNotBlank()) m["license"] = c.license.trim()
        if (c.author.isNotBlank()) m["author"] = c.author.trim()
        if (c.source.isNotBlank()) m["source"] = c.source.trim()
        return JsonOut.write(m, 2) + "\n"
    }
}
