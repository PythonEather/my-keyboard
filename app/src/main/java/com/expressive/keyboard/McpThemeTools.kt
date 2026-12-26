package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject

/*
 * 12.2.1 beta 6: theme editor MCP. An AI can read, make, change and apply keyboard themes. It can only write themes: a file with a
 * script, extra files or any other field is refused, so this can never install a mod.
 *
 * No Android classes here. These tools are added only when a theme store is given (see McpRuntime), so docs/MCP.md is unchanged.
 */

/** Which tool set a tool belongs to, and which tools the user switched off on the MCP page. */
object McpSwitches {
    const val LIGHT = "light"
    const val KEY = "key"
    const val THEME = "theme"
    private val KEY_TOOLS = setOf("list_mods", "read_mod", "mod_log", "edit_mod", "write_mod", "run_mod", "mod_versions", "restore_mod", "pocketkey_kit")
    private val THEME_TOOLS = setOf("theme_docs", "list_themes", "read_theme", "write_theme", "edit_theme", "apply_theme")

    fun group(name: String): String = when (name) { in KEY_TOOLS -> KEY; in THEME_TOOLS -> THEME; else -> LIGHT }

    @Volatile var off: Set<String> = emptySet()

    fun on(name: String): Boolean = name !in off
}

interface McpThemeStore {
    class Item(val id: String, val name: String, val builtIn: Boolean, val active: Boolean)

    fun themes(): List<Item>
    /** The stored JSON of a theme, or null when there is no theme with this id. */
    fun json(id: String): String?
    /** Any plugin has this id, theme or not. */
    fun taken(id: String): Boolean
    /** Checks and installs; throws [McpError] when the app refuses it. */
    fun save(json: String)
    fun apply(id: String)
    fun canWrite(): Boolean
}

private const val KEEP = "<keep>"
private val TOP_FIELDS = setOf("id", "name", "version", "author", "description", "icon", "skin", "options")

private const val THEME_DOCS = """A theme is JSON: {"id":"user.theme.x","name":"...","version":"1.0","icon":"🎨","skin":{...}}.
skin.colors: background, key, keyText, func, funcText, accent, accentText (#RRGGBB or #AARRGGBB).
skin.keyboard: background (a colour, {"colors":[..],"angle":90} or {"pattern":"pixels|planks|dots","colors":[..],"cell":3}), corner, edge, image, windowBlur, blurTint, trail, font (sans, pixel, mono, serif, cursive), orbs [{"color","x","y","r"}].
skin.keys.<group>: group is *, letter, digit, func, shift, backspace, mode, globe, emoji, space, enter or key:a.
Style fields: material (solid, glass, outline, neumorph, bevel, none), background, pressedBackground, text, pressedText, border, borderWidth, borderStyle (solid, dots, dashed), shape (rounded, pill, cut, squircle, wavy), radius, pressedRadius, shadow, shadowY, shadowColor, glow, textGlow, textShadow, fontScale, fontWeight, italic, label, hideHint, inset, bevel, press (scale, jelly, bounce, sink, none), pressScale, sound.
glass: {"frost","blur","tint","highlight","rim","grain","refraction","dispersion"}.
skin.popup, skin.chips, skin.buttons, skin.panel take the same style fields.
skin.dark: the night version, same layout, only what differs.
A picture shows as "<keep>" when read; send "<keep>" back to leave it as it is."""

private fun args(a: JSONObject, key: String): String =
    (a.opt(key) as? String)?.takeIf { it.isNotBlank() } ?: throw McpError("E_ARGS", "Missing argument \"$key\".", "Add \"$key\" (a string).")

private fun needWrite(store: McpThemeStore) {
    if (!store.canWrite()) throw McpError("E_WRITE_OFF", "Write is off, so themes cannot be changed.", "Ask the user to switch Write on in Settings, MCP.")
}

private fun hidePictures(o: Any?) {
    if (o is JSONObject) o.keys().asSequence().toList().forEach { k ->
        val v = o.opt(k)
        if (k == "image" && v is String && v.length > 100) o.put(k, KEEP) else hidePictures(v)
    } else if (o is JSONArray) for (i in 0 until o.length()) hidePictures(o.opt(i))
}

private fun keepPictures(new: Any?, old: Any?) {
    if (new !is JSONObject) return
    new.keys().asSequence().toList().forEach { k ->
        val v = new.opt(k)
        val before = (old as? JSONObject)?.opt(k)
        if (v == KEEP) {
            if (before is String) new.put(k, before) else new.remove(k)
        } else keepPictures(v, before)
    }
}

private fun read(store: McpThemeStore, id: String): JSONObject = store.json(id)?.let { JSONObject(it) }
    ?: throw McpError("E_NOT_FOUND", "There is no theme \"$id\".", "Call list_themes for the ids.")

/** Built-in themes carry this app-only flag. A copy of one must not be refused because of it. */
private const val APP_ONLY = "enabledByDefault"

/** Some AI apps send an object argument as JSON text. */
private fun obj(a: JSONObject, key: String): JSONObject? =
    a.optJSONObject(key) ?: (a.opt(key) as? String)?.let { runCatching { JSONObject(it) }.getOrNull() }

/** The only way a theme gets written: checked fields, a user id, never over something that is not a theme. */
private fun write(store: McpThemeStore, theme: JSONObject): String {
    needWrite(store)
    theme.remove(APP_ONLY)
    val extra = theme.keys().asSequence().filter { it !in TOP_FIELDS }.toList()
    if (extra.isNotEmpty()) throw McpError("E_DENIED", "A theme cannot have these fields: ${extra.joinToString()}.", "Send only ${TOP_FIELDS.joinToString()}.")
    if (theme.optJSONObject("skin") == null) throw McpError("E_ARGS", "A theme needs a \"skin\" object.", "Call theme_docs.")
    var id = theme.optString("id")
    if (id.isEmpty()) id = "user.theme.${System.currentTimeMillis()}"
    if (!id.startsWith("user.")) throw McpError("E_DENIED", "Only your own themes (id starting with user.) can be written.", "Use a new id such as user.theme.ocean.")
    val old = store.json(id)
    if (old == null && store.taken(id)) throw McpError("E_DENIED", "\"$id\" is a mod, not a theme.", "Use another id.")
    theme.put("id", id)
    if (theme.optString("name").isBlank()) theme.put("name", "AI theme")
    if (!theme.has("version")) theme.put("version", "1.0")
    keepPictures(theme, old?.let { runCatching { JSONObject(it) }.getOrNull() })
    val text = theme.toString(2)
    if (text.length > 2_000_000) throw McpError("E_TOO_BIG", "The theme is over 2 MB.", "Leave the picture out.")
    store.save(text)
    return id
}

internal fun mcpThemeTools(store: McpThemeStore): List<McpTool> = listOf(
    McpTool("theme_docs", "Theme format", "How a keyboard theme is written: every field and its values. Read this before writing a theme.",
        """{"type":"object","properties":{},"additionalProperties":false}""", "No arguments.") { _ -> THEME_DOCS },
    McpTool("list_themes", "List themes", "Lists the themes on the phone: id, name, built in or not, and which one is in use.",
        """{"type":"object","properties":{},"additionalProperties":false}""", "No arguments.") { _ ->
        JSONArray().also { arr ->
            for (t in store.themes()) arr.put(JSONObject().put("id", t.id).put("name", t.name).put("builtIn", t.builtIn).put("active", t.active))
        }.toString(2)
    },
    McpTool("read_theme", "Read a theme", "The JSON of one theme. Pictures show as <keep>.",
        """{"type":"object","properties":{"id":{"type":"string"}},"required":["id"],"additionalProperties":false}""", "Arguments: `id`.") { a ->
        read(store, args(a, "id")).also { it.remove(APP_ONLY); hidePictures(it) }.toString(2)
    },
    McpTool("write_theme", "Write a theme", "Creates or replaces one of the user's themes. Needs Write. Set apply true to put it on the keyboard.",
        """{"type":"object","properties":{"theme":{"type":"object","description":"The whole theme, see theme_docs."},"apply":{"type":"boolean"}},"required":["theme"],"additionalProperties":false}""",
        "Arguments: `theme`, `apply`.", readOnly = false) { a ->
        val theme = obj(a, "theme") ?: throw McpError("E_ARGS", "Missing argument \"theme\".", "Send the theme as an object.")
        val id = write(store, theme)
        if (a.optBoolean("apply")) store.apply(id)
        "Saved $id" + if (a.optBoolean("apply")) " and applied it." else "."
    },
    McpTool("edit_theme", "Change theme values", "Changes single values of one of the user's themes. Needs Write. Paths are inside skin, for example keys.letter.background or dark.colors.accent. null removes a value.",
        """{"type":"object","properties":{"id":{"type":"string"},"changes":{"type":"object","description":"path to value"}},"required":["id","changes"],"additionalProperties":false}""",
        "Arguments: `id`, `changes`.", readOnly = false) { a ->
        needWrite(store)
        val theme = read(store, args(a, "id"))
        val changes = obj(a, "changes") ?: throw McpError("E_ARGS", "Missing argument \"changes\".", "Send {\"keys.*.radius\": 16}.")
        val skin = theme.optJSONObject("skin") ?: JSONObject().also { theme.put("skin", it) }
        for (path in changes.keys()) {
            // "skin.colors.accent" means the same as "colors.accent"; without this it made skin.skin and changed nothing
            val parts = path.removePrefix("skin.").split('.').filter { it.isNotEmpty() }
            if (parts.isEmpty()) continue
            var at: JSONObject = skin
            for (p in parts.dropLast(1)) at = at.optJSONObject(p) ?: JSONObject().also { at.put(p, it) }
            if (changes.isNull(path)) at.remove(parts.last()) else at.put(parts.last(), changes.get(path))
        }
        "Saved " + write(store, theme) + "."
    },
    McpTool("apply_theme", "Apply a theme", "Puts a theme on the keyboard. Needs Write.",
        """{"type":"object","properties":{"id":{"type":"string"}},"required":["id"],"additionalProperties":false}""",
        "Arguments: `id`.", readOnly = false) { a ->
        needWrite(store)
        val id = args(a, "id")
        read(store, id)
        store.apply(id)
        "Applied $id."
    }
)
