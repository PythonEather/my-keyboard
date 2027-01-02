package com.expressive.keyboard

import org.json.JSONObject

/**
 * 12.3.0 beta 51: the World panel's choices for a game whose scene is made by its code. Only what the creator changed is kept, in
 * studio/world.json, and the engine lays it over every scene of the plugin (see [SceneWorld]).
 */
internal object SceneWorldFile {
    const val PATH = "studio/world.json"

    fun encode(m: Map<String, Any?>): String = JSONObject(m).toString(2)

    /** Null when there is no file, it is empty or it cannot be read. */
    fun decode(text: String?): Map<String, Any?>? {
        if (text.isNullOrBlank()) return null
        return try {
            @Suppress("UNCHECKED_CAST")
            (StudioSceneCache.toKotlin(JSONObject(text)) as? Map<String, Any?>)?.takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        }
    }
}
