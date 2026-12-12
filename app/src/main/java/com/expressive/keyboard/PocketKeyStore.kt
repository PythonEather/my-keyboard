package com.expressive.keyboard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 12.2.0 beta 2: the data side of PocketKey, the QuickJS mod editor that replaces Plugin Studio.
 * PocketKey is not a game engine: it edits ordinary QuickJS mods (the same stored plugins Plugin Studio and the Plugins page use),
 * keeps an unsaved draft of the script next to them, and makes new mods from three small templates.
 */
internal object PocketKeyStore {

    enum class Kind(
        val title: String, val titleRu: String, val blurb: String, val blurbRu: String,
        val icon: String, val defaultName: String, val permissions: List<String>
    ) {
        THEME("Theme effect", "Эффект темы", "Glow and colours", "Свечение и цвета", "✨", "Rainbow taps", listOf("read_text")),
        SOUNDS("Key sounds", "Звуки клавиш", "A sound per key", "Звук на каждую клавишу", "🎵", "Key notes", listOf("read_text")),
        GAME("Mini game", "Мини-игра", "Small games, no game screen", "Маленькие игры без игрового экрана", "🎯", "Dot catcher", emptyList()),
        BLANK("Empty mod", "Пустой мод", "", "", "🧩", "My mod", emptyList())
    }

    /** The stored plugin (all its manifest fields and files stay in [json]) and the script without the optional @plugin header comment. */
    class Doc(val json: JSONObject, val body: String)

    /** The QuickJS mods PocketKey lists: user mods that have a script. */
    fun mods(): List<KeyboardPlugin> =
        PluginRepository.plugins
            .filter { !it.builtIn && it.script != null && it.scriptEngine == PluginScriptEngine.QUICKJS }
            .sortedBy { it.name.lowercase() }

    private val HEAD = Regex("^\\s*/\\*\\s*@plugin\\b.*?\\*/\\s*", RegexOption.DOT_MATCHES_ALL)

    fun stripHeader(src: String): String = HEAD.find(src)?.let { src.substring(it.range.last + 1) } ?: src

    fun load(context: Context, p: KeyboardPlugin): Doc? {
        val raw = PluginRepository.exportSource(context, p)?.second?.removePrefix("\uFEFF")?.trim() ?: return null
        if (!raw.startsWith("{")) return null
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        return Doc(json, stripHeader(p.script ?: ""))
    }

    /** Stores [body] as the script of the mod in [json] (every other field and file is kept) and reloads the mods. */
    fun save(context: Context, json: JSONObject, body: String): Result<KeyboardPlugin> {
        json.put("script", body)
        return PluginRepository.importText(context, json.toString(2))
    }

    fun create(context: Context, kind: Kind, name: String): Result<KeyboardPlugin> = runCatching {
        val title = name.trim().ifEmpty { kind.defaultName }
        val id = PluginPackage.idFromName(title, PluginRepository.plugins.map { it.id }.toSet())
        val json = JSONObject()
            .put("id", id)
            .put("name", title)
            .put("version", "1.0")
            .put("author", "PocketKey")
            .put("description", kind.title)
            .put("icon", kind.icon)
            .put("permissions", JSONArray(kind.permissions))
            .put("script", body(kind))
        PluginRepository.importText(context, json.toString(2)).getOrThrow()
    }

    fun delete(context: Context, id: String) {
        clearDraft(context, id)
        PluginRepository.delete(context, id)
    }

    fun permissionsOf(json: JSONObject): Set<String> {
        val a = json.optJSONArray("permissions") ?: return emptySet()
        return (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }.toSet()
    }

    fun setPermissions(json: JSONObject, perms: Collection<String>) {
        json.put("permissions", JSONArray(perms.toList()))
    }

    /** Permissions the script clearly needs, found by reading it (a mod without one fails quietly, so PocketKey says so). */
    fun neededPermissions(body: String): Set<String> {
        if (body.length > 200_000) return emptySet()
        val need = LinkedHashSet<String>()
        if (Regex("""kb\.on\(\s*["'](key|word|suggest|start|selection|pick|autocorrect|voice|glide|press)["']""").containsMatchIn(body) ||
            Regex("""kb\.(textBefore|textAfter|selectedText|currentWord|cursor|allText)\b""").containsMatchIn(body)
        ) need += "read_text"
        if (Regex("""kb\.on\(\s*["'](tilt|gyro)["']""").containsMatchIn(body)) need += "sensors"
        if (Regex("""kb\.(http|translate)\b""").containsMatchIn(body)) need += "network"
        if (Regex("""kb\.audio\b|kb\.on\(\s*["']audio["']""").containsMatchIn(body)) need += "microphone"
        if (Regex("""kb\.clipboard\b|kb\.on\(\s*["']clipboard["']""").containsMatchIn(body)) need += "clipboard"
        return need
    }

    fun offsetOfLine(text: String, line: Int): Int {
        var off = 0
        var n = 1
        while (n < line) {
            val i = text.indexOf('\n', off)
            if (i < 0) return text.length
            off = i + 1
            n++
        }
        return off
    }

    // ---- drafts: the edited script is kept here until Run puts it into the mod --------------------------------------------------

    private fun draftFile(context: Context, id: String): File {
        val dir = File(context.filesDir, "pocketkey_drafts").apply { mkdirs() }
        return File(dir, id.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".js")
    }

    fun readDraft(context: Context, id: String): String? =
        draftFile(context, id).takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() }

    fun writeDraft(context: Context, id: String, text: String) {
        runCatching { draftFile(context, id).writeText(text) }
    }

    fun clearDraft(context: Context, id: String) {
        runCatching { draftFile(context, id).delete() }
    }

    // ---- templates ------------------------------------------------------------------------------------------------------------

    fun body(kind: Kind): String = when (kind) {
        Kind.THEME -> THEME_BODY
        Kind.SOUNDS -> SOUNDS_BODY
        Kind.GAME -> GAME_BODY
        Kind.BLANK -> BLANK_BODY
    }.trimIndent() + "\n"

    private const val THEME_BODY = """
        // Rainbow taps: a coloured ring grows from every key you press.
        var rings = [];
        var hue = 0;
        var drawn = false;

        function hex(n) {
          var s = Math.round(n).toString(16);
          return s.length < 2 ? "0" + s : s;
        }

        function rainbow(h) {
          return "#" + hex(127.5 * (1 + Math.sin(h))) + hex(127.5 * (1 + Math.sin(h + 2.094))) + hex(127.5 * (1 + Math.sin(h + 4.188)));
        }

        kb.on("press", function (e) {
          var k = kb.keyRect(e.label);
          if (!k) return;
          rings.push({ x: k.x + k.w / 2, y: k.y + k.h / 2, age: 0, color: rainbow(hue) });
          hue += 0.6;
          if (rings.length > 24) rings.shift();
        });

        kb.on("frame", function (dt) {
          if (!rings.length) {
            if (drawn) { kb.clearOverlay(); drawn = false; }
            return;
          }
          var items = [];
          for (var i = rings.length - 1; i >= 0; i--) {
            var ring = rings[i];
            ring.age += dt;
            if (ring.age > 500) { rings.splice(i, 1); continue; }
            var t = ring.age / 500;
            var r = 8 + 30 * t;
            items.push({ type: "circle", x: ring.x - r, y: ring.y - r, r: r, color: ring.color, stroke: 3, alpha: 1 - t });
          }
          kb.overlay(items);
          drawn = true;
        });
    """

    private const val SOUNDS_BODY = """
        // Key notes: every key plays a note of a pentatonic scale.
        var NOTES = [262, 294, 330, 392, 440, 523, 587, 659, 784, 880];

        kb.on("press", function (e) {
          if (e.type === "character") {
            var n = e.label.toLowerCase().charCodeAt(0) % NOTES.length;
            kb.tone(NOTES[n], 80, { volume: 0.35, wave: "sine" });
          } else if (e.type === "space") {
            kb.tone(196, 110, { volume: 0.35, wave: "triangle" });
          } else if (e.type === "backspace") {
            kb.tone(147, 70, { volume: 0.3, wave: "square" });
          }
        });
    """

    private const val GAME_BODY = """
        // Dot catcher: tap the dot before it fades. Start it from the button on the toolbar.
        // The x in the corner of the keyboard ends the game.
        var playing = false;
        var dot = null;
        var score = 0;
        var W = 360;
        var H = 220;
        var ink = "#FFFFFF";
        var best = kb.storage.get("best", 0);

        function spawn() {
          var r = Math.max(12, 26 - score);
          dot = {
            x: r + 8 + Math.random() * (W - 2 * r - 16),
            y: r + 24 + Math.random() * (H - 2 * r - 32),
            r: r,
            life: 1600
          };
        }

        function tick(dt) {
          if (!playing || !dot) return;
          dot.life -= dt;
          if (dot.life <= 0) { stop(); return; }
          kb.overlay([
            { type: "text", x: 12, y: 8, text: "Score " + score + "   Best " + best, size: 16, color: ink },
            { type: "circle", x: dot.x - dot.r, y: dot.y - dot.r, r: dot.r, color: "#FF7043", alpha: 0.4 + 0.6 * (dot.life / 1600) }
          ]);
        }

        function stop() {
          if (!playing) return;
          playing = false;
          dot = null;
          kb.off("frame");
          kb.captureTouches(false);
          kb.clearOverlay();
          if (score > best) { best = score; kb.storage.set("best", best); }
          kb.toast("Score " + score + " - best " + best);
        }

        function start() {
          var s = kb.keyboardSize();
          W = s.width;
          H = s.height;
          ink = kb.colors().keyText;
          score = 0;
          playing = true;
          spawn();
          kb.captureTouches(true);
          kb.on("frame", tick);
        }

        kb.addButton({ id: "play", title: "Dot catcher", icon: "🎯", toolbar: true, onClick: start });

        kb.on("touch", function (e) {
          if (!playing) return;
          if (e.type === "cancel") { stop(); return; }
          if (e.type !== "down" || !dot) return;
          var dx = e.x - dot.x;
          var dy = e.y - dot.y;
          if (dx * dx + dy * dy <= dot.r * dot.r * 1.5) {
            score++;
            kb.haptic("tick");
            spawn();
          }
        });
    """

    private const val BLANK_BODY = """
        // Your mod starts here. Press Run to try it on the keyboard in the Preview tab.
        kb.on("show", function () {
          kb.toast("Hello from my mod");
        });
    """
}
