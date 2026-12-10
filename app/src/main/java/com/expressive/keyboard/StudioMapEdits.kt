package com.expressive.keyboard

import java.util.concurrent.ConcurrentHashMap

/**
 * 12.1.0 beta 68: map objects moved in an open scene file and not saved yet. Only the moves are kept, not a copy of the map file, so
 * an edit made to the file by hand is not overwritten. Save scene writes them into the map. No Android classes here.
 */
internal object StudioMapEdits {
    private val data = ConcurrentHashMap<String, Map<String, Map<String, WorldFiles.Move>>>()

    fun add(pluginId: String, path: String, moves: Map<String, WorldFiles.Move>) {
        if (moves.isEmpty()) return
        val maps = LinkedHashMap(data[pluginId].orEmpty())
        val ids = LinkedHashMap(maps[path].orEmpty())
        for ((id, m) in moves) ids[id] = ids[id]?.then(m) ?: m
        maps[path] = ids
        data[pluginId] = maps
    }

    /** [text] of the map at [path] with the unsaved moves in it. */
    fun apply(pluginId: String, path: String, text: String, readText: (String) -> String?): String {
        val moves = data[pluginId]?.get(path) ?: return text
        return WorldFiles.applyMoves(path, text, moves, readText) ?: text
    }

    /** The maps with unsaved moves. */
    fun paths(pluginId: String): List<String> = data[pluginId]?.keys?.toList() ?: emptyList()

    fun saved(pluginId: String, path: String) {
        val maps = LinkedHashMap(data[pluginId] ?: return)
        maps.remove(path)
        data[pluginId] = maps
    }

    fun clear(pluginId: String) { data.remove(pluginId) }
}
