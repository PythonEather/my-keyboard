package com.expressive.keyboard

import kotlin.math.sqrt

/*
 * Animation import: `models: { hero: { src: "hero.glb", anims: ["walk.glb", "run.glb"] } }` adds the clips of other files to a
 * model, the way Mixamo works (a model file plus animation-only files). The engine stores a clip by bone number, so a clip is
 * moved onto the model by bone NAME: "mixamorig:Hips" in the animation file drives "mixamorig:Hips" in the model. Names are
 * compared without prefix, case and punctuation, so "Hips", "hips" and "mixamorig9:Hips" meet too.
 * Rotations are kept as they are (both files are expected to share the pose the bones rest in). Translations are scaled by
 * how long the bone's rest offset is in the model against the animation file, so a hip that bobs 1 unit in a big rig bobs
 * the right amount in a small one. Bones the model does not have are dropped. No Android classes here, so it is unit-tested
 * on a plain JVM.
 */
object AnimRetarget {
    const val MAX_CLIPS = 64

    class Result(val clips: List<AnimClip>, val matchedChannels: Int, val totalChannels: Int, val missingBones: List<String>)

    private val MIXAMO = Regex("^mixamorig\\d*")

    /** A bone name as it is compared: no namespace ("a:b", "a|b"), no "mixamorig" prefix, lower case, letters and digits only. */
    fun key(name: String): String {
        val s = name.substringAfterLast(':').substringAfterLast('|').lowercase().filter { it.isLetterOrDigit() }
        return s.replace(MIXAMO, "")
    }

    private fun restLen(s: Skeleton, i: Int): Float {
        val x = s.restT[i * 3]; val y = s.restT[i * 3 + 1]; val z = s.restT[i * 3 + 2]
        return sqrt(x * x + y * y + z * z)
    }

    /** The clips of [source] as clips of [target]'s bones. */
    fun retarget(target: Skeleton, source: Skeleton, clips: Collection<AnimClip>): Result {
        val byKey = HashMap<String, Int>()
        for (i in target.names.indices) byKey.putIfAbsent(key(target.names[i]), i)
        val map = IntArray(source.size) { j ->
            val exact = target.indexOf(source.names[j])
            if (exact >= 0) exact else (byKey[key(source.names[j])] ?: -1)
        }
        // translation ratio per source bone: how long its rest offset is in the model against the animation file
        val ratio = FloatArray(source.size) { j ->
            val t = map[j]
            if (t < 0) 1f else {
                val a = restLen(source, j)
                val b = restLen(target, t)
                if (a > 1e-6f && b > 1e-6f) b / a else 1f
            }
        }
        val out = ArrayList<AnimClip>()
        var matched = 0
        var total = 0
        val missing = LinkedHashSet<String>()
        for (clip in clips) {
            val chans = ArrayList<AnimChannel>()
            for (c in clip.channels) {
                total++
                val t = if (c.joint in map.indices) map[c.joint] else -1
                if (t < 0) { if (c.joint in source.names.indices) missing.add(source.names[c.joint]); continue }
                matched++
                val values = if (c.path == AnimChannel.T && ratio[c.joint] != 1f) FloatArray(c.values.size) { c.values[it] * ratio[c.joint] } else c.values
                chans.add(AnimChannel(t, c.path, c.times, values, c.interp))
            }
            if (chans.isNotEmpty()) out.add(AnimClip(clip.name, chans))
        }
        return Result(out, matched, total, missing.toList())
    }

    /**
     * [model] with the clips of the animation files [files] added. A file with one clip gives it the file's name ("walk.glb" →
     * "walk", since exporters call it "mixamo.com" or "Take 001"); a file with several keeps their names and puts the file's
     * name in front of a name the model already has.
     */
    fun attach(model: ModelData, files: List<String>, readBytes: (String) -> ByteArray?): ModelData {
        if (files.isEmpty()) return model
        val sk = model.skeleton ?: throw IllegalArgumentException("this model has no bones, so animations cannot be added to it")
        val clips = LinkedHashMap(model.clips)
        for (f in files) {
            val bytes = readBytes(f) ?: throw IllegalArgumentException("no animation file \"$f\" in the plugin")
            require(bytes.size <= GlTextures.MAX_FILE_BYTES) { "file \"$f\" is larger than 16 MB" }
            val ext = f.substringAfterLast('.', "").lowercase()
            require(ext == "glb" || ext == "gltf") { "\"$f\" is not a .glb or .gltf file" }
            val dir = f.substringBeforeLast('/', "")
            val data = GltfParser.parseAnimations(bytes) { uri -> readBytes(joinPath(dir, uri.replace("%20", " "))) }
            val from = data.skeleton ?: throw IllegalArgumentException("\"$f\" has no bones")
            val r = retarget(sk, from, data.clips.values)
            require(r.clips.isNotEmpty()) {
                "none of the bones of \"$f\" match this model" + (if (r.missingBones.isNotEmpty()) " (it has " + r.missingBones.take(3).joinToString(", ") + " …)" else "")
            }
            val stem = f.substringAfterLast('/').substringBeforeLast('.')
            for (c in r.clips) {
                if (clips.size >= MAX_CLIPS) break
                var name = if (data.clips.size == 1) stem else c.name
                if (clips.containsKey(name)) name = "$stem:$name"
                var n = name
                var k = 2
                while (clips.containsKey(n)) n = "$name#${k++}"
                clips[n] = AnimClip(n, c.channels)
            }
        }
        return ModelData(model.parts, sk, clips)
    }
}
