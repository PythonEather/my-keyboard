package com.expressive.keyboard

import android.content.Context

/** The phone's side of the theme tools: a theme is a plugin with a skin and no script. */
internal class AndroidThemeStore(private val app: Context) : McpThemeStore {
    private fun theme(id: String) = PluginRepository.plugins.firstOrNull { it.id == id && it.skin != null && it.script == null }

    override fun themes(): List<McpThemeStore.Item> {
        val active = KeyboardPrefs.current(app).skinPlugin
        return PluginRepository.plugins.filter { it.skin != null && it.script == null }
            .map { McpThemeStore.Item(it.id, it.name, it.builtIn, it.id == active) }
    }

    override fun json(id: String): String? {
        val p = theme(id) ?: return null
        val raw = PluginRepository.exportSource(app, p)?.second ?: return null
        val clean = raw.removePrefix("\uFEFF").trim()
        return if (clean.startsWith("{")) clean else runCatching { PluginParser.jsToJson(clean) }.getOrNull()
    }

    override fun taken(id: String): Boolean = PluginRepository.plugins.any { it.id == id }

    override fun save(json: String) {
        PluginRepository.importText(app, json).getOrElse {
            throw McpError("E_ARGS", "The app refused the theme: ${it.message}", "Call theme_docs and fix that field.")
        }
    }

    override fun apply(id: String) = ThemeEditor.apply(app, id)

    override fun canWrite(): Boolean = McpRuntime.writeOn
}
