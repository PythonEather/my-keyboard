package com.expressive.keyboard

/** Pure helpers of Plugin Studio: big sources are edited in parts, and one model file can be viewed on its own. */
object SourceParts {
    const val LINES = 300

    /** The offsets where the parts begin; each part is [lines] lines and ends after a line break. */
    fun starts(s: String, lines: Int = LINES): List<Int> {
        val out = arrayListOf(0)
        var n = 0
        for (i in s.indices) if (s[i] == '\n' && ++n % lines == 0 && i + 1 < s.length) out.add(i + 1)
        return out
    }

    /** [s] with the characters [from] until [to] replaced; the line break before the next part is kept. */
    fun replace(s: String, from: Int, to: Int, part: String): String {
        val p = if (to < s.length && !part.endsWith("\n")) part + "\n" else part
        return s.substring(0, from) + p + s.substring(to)
    }
}

/** A scene with just the model file [path], standing on the origin. */
fun singleModelScene(path: String): SceneSpec? = SceneParser.parse(
    mapOf(
        "models" to mapOf("m" to mapOf("src" to path, "fit" to 2, "center" to "base")),
        "objects" to listOf(mapOf("id" to "model", "model" to "m"))
    )
)

/** What a project file is, for the icon of the Project panel. Pure, so it is tested on a plain JVM. */
object StudioFileKind {
    const val MODEL = 0
    const val PICTURE = 1
    const val MAP = 2
    const val SCRIPT = 3
    const val OTHER = 4
    /** 12.1.0 beta 63: a scene file (scenes/<name>.json), opened in the Scene tab without running the plugin. */
    const val SCENE = 5

    fun of(path: String): Int {
        val p = path.lowercase()
        return when {
            WorldFiles.isMapPath(path) -> MAP
            SceneFile.isScenePath(path) -> SCENE
            Terrain.isTerrainPath(path) -> MODEL
            p.endsWith(".glb") || p.endsWith(".gltf") || p.endsWith(".obj") -> MODEL
            p.endsWith(".png") || p.endsWith(".jpg") || p.endsWith(".jpeg") || p.endsWith(".webp") || p.endsWith(".gif") || p.endsWith(".bmp") -> PICTURE
            p.endsWith(".lua") || p.endsWith(".js") -> SCRIPT
            else -> OTHER
        }
    }

    /** The name under an icon: the file name without its folder. */
    fun label(path: String): String = path.substringAfterLast('/')
}
