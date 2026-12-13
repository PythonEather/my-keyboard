package com.expressive.keyboard

import java.util.concurrent.ConcurrentHashMap

/*
 * 12.2.0 beta 12, PocketLight Shaders: what the shader editor and the MCP tool shader_status share with the renderer.
 *
 *  - [ShaderStatus] is what the renderer found the last time it tried a shader file of a plugin: it compiled, or why not (with the lines of
 *    the shader file). The GL thread writes it, the editor and the MCP server read it.
 *  - [StudioShaders] holds the text of the shader files the editor has changed, so that the scene keeps drawing with what is typed (the
 *    Studio makes the scene again at times, and it would read the saved files then), like StudioTerrain does for a terrain.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
internal object ShaderStatus {
    /** [stamp] is the stamp of the file text that was tried (the same number the renderer asks the plugin's files for), [ok] says it compiled and linked. */
    class Result(val stamp: Int, val ok: Boolean, val problems: List<ShaderHook.Problem>)

    private const val MAX = 128
    private val map = ConcurrentHashMap<String, Result>()

    private fun key(pluginId: String, path: String) = "$pluginId/$path"

    fun put(pluginId: String, path: String, r: Result) {
        if (map.size >= MAX && !map.containsKey(key(pluginId, path))) map.clear()
        map[key(pluginId, path)] = r
    }

    fun get(pluginId: String, path: String): Result? = map[key(pluginId, path)]

    fun clear(pluginId: String) {
        val prefix = "$pluginId/"
        map.keys.removeAll { it.startsWith(prefix) }
    }

    /** The status of the shader file [path] of a plugin, as the MCP tool says it. */
    fun text(pluginId: String, path: String): String {
        val r = get(pluginId, path)
            ?: return "$path: the phone has not tried this shader yet. It compiles a shader the first time a scene draws an object that names it, with the Scene tab of the Studio open or the plugin running. " +
                "Check that an object names the file (scene_materials) and that the Scene tab shows it."
        val sb = StringBuilder()
        if (r.ok) sb.append(path).append(": compiled and linked on this phone.") else sb.append(path).append(": did NOT compile or link on this phone. The last version that worked is still drawn, or the built-in shader if none ever worked.")
        for (p in r.problems) {
            sb.append('\n').append(if (p.warning) "Warning: " else "Problem: ")
            if (p.line != null) sb.append("line ").append(p.line).append(": ")
            sb.append(p.text)
        }
        sb.append("\nThis is the result for the text the phone tried last. If you changed the file since, the scene must draw once more (open the Scene tab) before this changes.")
        return sb.toString()
    }
}

internal object StudioShaders {
    private val texts = ConcurrentHashMap<String, String>()

    private fun key(pluginId: String, path: String) = "$pluginId/$path"

    fun put(pluginId: String, path: String, text: String) {
        texts[key(pluginId, path)] = text
    }

    fun text(pluginId: String, path: String): String? = texts[key(pluginId, path)]

    /** The files held for [pluginId]: path to text. */
    fun pending(pluginId: String): Map<String, String> {
        val prefix = "$pluginId/"
        val out = LinkedHashMap<String, String>()
        for ((k, v) in texts) if (k.startsWith(prefix)) out[k.removePrefix(prefix)] = v
        return out
    }

    fun clear(pluginId: String) {
        val prefix = "$pluginId/"
        texts.keys.removeAll { it.startsWith(prefix) }
    }

    /** The stamp the renderer sees for a file whose bytes are [text]: the same sum GlTextureFiles.registerBytes makes. */
    fun stampOf(text: String): Int {
        val b = text.toByteArray(Charsets.UTF_8)
        return b.contentHashCode() * 31 + b.size
    }
}
