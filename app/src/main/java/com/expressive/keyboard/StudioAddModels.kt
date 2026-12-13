package com.expressive.keyboard

import androidx.compose.runtime.mutableStateMapOf

/*
 * 12.2.0 beta 10, PocketLight Phase One: models that were just imported and that the Scene tab should put into the scene.
 *
 * The Import model dialog calls [request] after it has written the files. The Scene tab looks at [next] and adds one model at a time
 * (in the middle of its view), then calls [done]. A model that is not taken (no scene is open) is dropped by [clear].
 */
internal object StudioAddModels {
    private val queue = mutableStateMapOf<String, List<String>>()

    /** Model files (like `models/fox.glb`) of project [pluginId] that wait for the scene. */
    fun request(pluginId: String, paths: List<String>) {
        if (paths.isEmpty()) return
        queue[pluginId] = (queue[pluginId].orEmpty() + paths).distinct()
    }

    /** The model that is first in line, or null. */
    fun next(pluginId: String): String? = queue[pluginId]?.firstOrNull()

    fun pending(pluginId: String): Boolean = !queue[pluginId].isNullOrEmpty()

    /** [path] was taken: it leaves the line. */
    fun done(pluginId: String, path: String) {
        val rest = queue[pluginId].orEmpty() - path
        if (rest.isEmpty()) queue.remove(pluginId) else queue[pluginId] = rest
    }

    fun clear(pluginId: String) {
        queue.remove(pluginId)
    }
}
