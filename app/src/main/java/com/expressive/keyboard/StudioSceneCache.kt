package com.expressive.keyboard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 12.1.0 beta 57: the Studio needs a 3D scene to show, and a game makes its scene only when its screen opens. This keeps the first scene
 * layer a plugin sent on disk, so the Studio can show it after the app was restarted, without starting the game. It is the plugin's own
 * kb.overlay item, written as JSON and read back through the same parser the keyboard uses.
 */
internal object StudioSceneCache {
    private fun file(ctx: Context, pluginId: String) =
        File(File(ctx.applicationContext.cacheDir, "studio-scenes"), pluginId.replace(Regex("[^A-Za-z0-9_.-]"), "_") + ".json")

    /** Writes the layer's raw item (the map a script passed in kb.overlay). Never throws: a scene that cannot be written is just not kept. */
    fun save(ctx: Context, pluginId: String, raw: Map<*, *>) {
        try {
            val f = file(ctx, pluginId)
            f.parentFile?.mkdirs()
            f.writeText(JSONObject(raw).toString())
        } catch (_: Throwable) {
        }
    }

    /** The kept scene layer of a plugin, or an empty list. */
    fun load(ctx: Context, pluginId: String): List<OverlayItem.Gl> {
        return try {
            val f = file(ctx, pluginId)
            if (!f.exists() || f.length() > 8L * 1024 * 1024) return emptyList()
            val raw = toKotlin(JSONObject(f.readText())) as? Map<*, *> ?: return emptyList()
            listOfNotNull(layerFrom(pluginId, raw))
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * The scene layer of a plugin made from a kb.overlay item (a map with `type: "gl"` and a `scene`), or null when it is none.
     * 12.1.0 beta 63: also used to open a scene file without running the plugin.
     */
    fun layerFrom(pluginId: String, raw: Map<*, *>): OverlayItem.Gl? {
        val gl = (OverlayItem.parse(raw) as? OverlayItem.Gl)?.takeIf { it.scene != null } ?: return null
        val withPlugin = gl.copy(pluginId = pluginId)
        return if (SceneHost.isDefaultBackground(withPlugin.frag)) {
            withPlugin.copy(frag = SceneHost.BACKGROUND_FRAG + "// " + pluginId + "/" + (withPlugin.id ?: "") + "\n")
        } else withPlugin
    }

    private fun toKotlin(v: Any?): Any? = when (v) {
        JSONObject.NULL -> null
        is JSONObject -> LinkedHashMap<String, Any?>().also { m -> for (k in v.keys()) m[k] = toKotlin(v.opt(k)) }
        is JSONArray -> (0 until v.length()).map { toKotlin(v.opt(it)) }
        else -> v
    }
}
