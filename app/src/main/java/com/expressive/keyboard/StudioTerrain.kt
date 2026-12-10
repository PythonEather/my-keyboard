package com.expressive.keyboard

import java.util.concurrent.ConcurrentHashMap

/**
 * 12.1.0 beta 66: the terrains the Plugin Studio holds in memory while they are painted. The file in the plugin only changes when the
 * Studio writes it (at the end of a stroke) and the plugin is updated; until then the scene view reads these. No Android classes here.
 */
internal object StudioTerrain {
    private val data = ConcurrentHashMap<String, Terrain.Data>()
    private val texts = ConcurrentHashMap<String, String>()

    private fun key(pluginId: String, path: String) = "$pluginId/$path"

    /** Keeps [d] as the terrain at [path] (and its file text, made now). */
    fun put(pluginId: String, path: String, d: Terrain.Data): String {
        val text = Terrain.toText(d)
        data[key(pluginId, path)] = d
        texts[key(pluginId, path)] = text
        return text
    }

    fun get(pluginId: String, path: String): Terrain.Data? = data[key(pluginId, path)]

    fun text(pluginId: String, path: String): String? = texts[key(pluginId, path)]

    /** The files held for [pluginId]: path to text. */
    fun pending(pluginId: String): Map<String, String> {
        val prefix = "$pluginId/"
        val out = LinkedHashMap<String, String>()
        for ((k, v) in texts) if (k.startsWith(prefix)) out[k.removePrefix(prefix)] = v
        return out
    }

    /** The terrain at [path]: the one held, else read from [readText] (the installed file). Null when there is none or it does not read. */
    fun working(pluginId: String, path: String, readText: (String) -> String?): Terrain.Data? {
        get(pluginId, path)?.let { return it }
        val t = readText(path) ?: return null
        val d = Terrain.parse(path, t) ?: return null
        data[key(pluginId, path)] = d
        texts[key(pluginId, path)] = t
        return d
    }

    fun clear(pluginId: String) {
        val prefix = "$pluginId/"
        data.keys.removeAll { it.startsWith(prefix) }
        texts.keys.removeAll { it.startsWith(prefix) }
    }
}
