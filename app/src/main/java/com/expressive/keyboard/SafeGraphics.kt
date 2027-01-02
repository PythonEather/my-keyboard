package com.expressive.keyboard

import java.io.File

/**
 * 12.3.0 beta 52: the way back when a scene is too heavy to open. It is switched on from the project page, outside the scene, and turns
 * the extra effects off over whatever the game's code, scene file or World panel ask for. Nothing of the project is changed: switching it
 * off brings everything back. Kept as one empty file per plugin, so the game's own process sees it too.
 */
internal object SafeGraphics {
    /** Set from the app's files folder before the first use. */
    @Volatile var root: File? = null

    val OFF: Map<String, Any?> = mapOf(
        "quality" to "", "shadows" to false, "dropShadows" to "off", "contactShading" to 0, "bloom" to false, "ao" to false,
        "gi" to false, "motionBlur" to 0, "rim" to 0, "edgeShine" to 0, "fogSun" to 0
    )

    fun init(filesDir: File) {
        root = File(filesDir, "safe_graphics")
    }

    private fun mark(pluginId: String): File? = root?.let { File(it, pluginId.replace(Regex("[^A-Za-z0-9_.-]"), "_")) }

    fun isOn(pluginId: String): Boolean = mark(pluginId)?.exists() == true

    /** Reads the switch from disk. True when what the scenes show changed. */
    fun load(pluginId: String): Boolean = SceneWorld.setSafe(pluginId, isOn(pluginId))

    /** False when the switch could not be saved. */
    fun set(pluginId: String, on: Boolean): Boolean {
        val f = mark(pluginId) ?: return false
        try {
            if (on) { f.parentFile?.mkdirs(); f.createNewFile() } else f.delete()
        } catch (e: java.io.IOException) {
            return false
        }
        load(pluginId)
        return f.exists() == on
    }
}
