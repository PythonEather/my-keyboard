#!/data/data/com.termux/files/usr/bin/bash
# PocketKey patch for the Expressive Keyboard fork (12.2.0 beta 1 -> beta 2).
# Run it from the repo root: bash pocketkey_patch.sh
set -e
[ -f app/build.gradle.kts ] || { echo "Run this from the repo root (the folder with app/ and CHANGELOG.md)."; exit 1; }
SRC=app/src/main/java/com/expressive/keyboard
[ -d "$SRC" ] || { echo "Missing $SRC"; exit 1; }
grep -q 'versionName = "12.2.0beta1"' app/build.gradle.kts || { echo "Expected 12.2.0beta1. Already patched, or a different base."; exit 1; }
cat > "$SRC/PocketKeyStore.kt" <<'__PK_EOF__'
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
__PK_EOF__
cat > "$SRC/PocketKeyHost.kt" <<'__PK_EOF__'
package com.expressive.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// ============================================================================
// 12.2.0 beta 2: the live preview of PocketKey. It is not a picture and not a small copy of the keyboard: it is KeyboardRoot, the
// same composable the keyboard window shows, with the real ScriptHost running the mod. The typed text goes into a box above it
// instead of an input field. What it does not have: suggestions, glide typing, voice, GIF, AI and the mod text-input panel.
// ============================================================================

/** The keyboard's actions with the mod hooks the keyboard service runs (press, key, space, enter, backspace, buttons, panels). */
internal class PocketActions(
    state: KeyboardState,
    context: Context,
    view: View,
    settings: () -> KeyboardSettings,
    edit: ((String) -> String) -> Unit
) : PreviewActions(state, context, view, settings, edit) {

    override fun keyDown(key: KeyModel) {
        super.keyDown(key)
        if (ScriptHost.has("press")) {
            ScriptHost.emit("press", mapOf("label" to KeyboardGeometry.nameOf(key), "type" to key.type.name.lowercase()))
        }
    }

    override fun commitKey(key: KeyModel, text: String) {
        when (key.type) {
            KeyType.CHARACTER -> {
                key.action?.let { if (ScriptHost.runCommand(it)) return }
                val typed = if (ScriptHost.has("key")) (ScriptHost.filterKey(text) ?: return) else text
                super.commitKey(key, typed)
            }
            KeyType.SPACE -> if (!ScriptHost.cancelled("space")) super.commitKey(key, text)
            KeyType.ENTER -> if (!ScriptHost.cancelled("enter")) super.commitKey(key, text)
            KeyType.BACKSPACE -> if (!ScriptHost.cancelled("backspace")) super.commitKey(key, text)
            else -> super.commitKey(key, text)
        }
    }

    override fun togglePanel(panel: ActivePanel) {
        val next = if (state.panel == panel) ActivePanel.KEYBOARD else panel
        if (next == ActivePanel.EMOJI || next == ActivePanel.EMOJI_SEARCH) runCatching { EmojiCatalog.warmUp(context, now = true) }
        state.panel = next
    }

    override fun runScriptButton(pluginId: String, id: String) {
        ScriptHost.runButton(pluginId, id)
    }
}

/** What a mod can ask of the keyboard, answered against the preview's text box. The cursor is always at the end of the text. */
internal class PocketBridge(
    private val context: Context,
    private val view: View,
    private val state: KeyboardState,
    private val settings: () -> KeyboardSettings,
    private val current: () -> String,
    private val edit: ((String) -> String) -> Unit
) : ScriptBridge {

    var status by mutableStateOf("")

    override fun scriptCommit(text: String) { edit { it + text } }
    override fun scriptDelete(before: Int, after: Int) { edit { it.dropLast(before.coerceAtLeast(0)) } }
    override fun scriptTextBefore(n: Int): String = current().takeLast(n.coerceAtLeast(0))
    override fun scriptTextAfter(n: Int): String = ""
    override fun scriptSelected(): String = ""
    override fun scriptSetSelection(start: Int, end: Int) {}

    override fun scriptKey(name: String) {
        when (name) {
            "enter" -> edit { it + "\n" }
            "space" -> edit { it + " " }
            "tab" -> edit { it + "\t" }
            "backspace", "delete_word" -> edit { it.dropLast(1) }
            "shift" -> state.shift = if (state.shift == ShiftState.OFF) ShiftState.SINGLE else ShiftState.OFF
            else -> {}
        }
    }

    override fun scriptLanguage(): String = state.language.id

    override fun scriptSetLanguage(id: String): Boolean {
        val l = Languages.enabled(settings()).firstOrNull { it.id == id } ?: return false
        state.language = l
        return true
    }

    override fun scriptShift(): String = when (state.shift) {
        ShiftState.OFF -> "off"
        ShiftState.SINGLE -> "single"
        ShiftState.CAPS_LOCK -> "caps"
    }

    override fun scriptSetShift(state: String) {
        this.state.shift = when (state) {
            "single" -> ShiftState.SINGLE
            "caps" -> ShiftState.CAPS_LOCK
            else -> ShiftState.OFF
        }
    }

    override fun scriptField(): Map<String, Any?> = mapOf(
        "package" to context.packageName, "inputType" to 1, "password" to false,
        "multiLine" to true, "action" to "none", "hint" to "PocketKey preview"
    )

    override fun scriptOpenPanel(id: String) {
        ActivePanel.values().firstOrNull { it.name.equals(id, ignoreCase = true) }?.let { state.panel = it }
    }

    override fun scriptStatus(text: String) { status = text }
    override fun scriptVibrate(ms: Int) { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
    override fun scriptClipboard(): List<String> = emptyList()

    override fun scriptCopy(text: String) {
        runCatching {
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("PocketKey", text))
        }
    }

    override fun scriptSuggestions(words: List<String>, pick: ((String, Int) -> Unit)?) {}
    override fun scriptHide() {}
}

/**
 * The real keyboard with the mods running, and a box above it that takes what is typed. [middle] sits between the box and the keys
 * (PocketKey puts the console there). [reloadTick] goes up each time Run put a new script in, so the mod gets its `show` event again.
 */
@Composable
internal fun PocketKeyLivePreview(modifier: Modifier = Modifier, reloadTick: Int = 0, middle: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val view = LocalView.current
    val cs = MaterialTheme.colorScheme
    val prefs by KeyboardPrefs.observe()
    var typed by remember { mutableStateOf("") }
    val state = remember {
        KeyboardState().also {
            Languages.applyUserLayouts(prefs.langLayouts)
            it.language = Languages.enabled(prefs).first()
            it.glideAllowed = false
        }
    }
    val latest = rememberUpdatedState(prefs)
    val actions = remember(state) {
        PocketActions(state, context, view, { latest.value }) { change -> typed = change(typed).takeLast(4000) }
    }
    val bridge = remember(state) {
        PocketBridge(context, view, state, { latest.value }, { typed }) { change -> typed = change(typed).takeLast(4000) }
    }
    val voice = remember { VoiceInput(context.applicationContext, onResult = { }) }

    // the mods talk to this preview while it is on screen; whatever was set before (the keyboard window) is put back afterwards
    DisposableEffect(bridge) {
        val previous = ScriptHost.bridge
        val wasVisible = ScriptHost.visible
        ScriptHost.bridge = bridge
        PluginRepository.ensureLoaded(context)
        ScriptHost.setVisible(true)
        ScriptHost.emit("show")
        if (ScriptHost.has("start")) ScriptHost.emit("start", bridge.scriptField())
        onDispose {
            if (!wasVisible) ScriptHost.emit("hide")
            ScriptHost.closeScreen()
            if (!wasVisible) ScriptHost.setVisible(false)
            if (ScriptHost.bridge === bridge) ScriptHost.bridge = previous
            runCatching { voice.stop() }
        }
    }
    var seen by remember { mutableIntStateOf(reloadTick) }
    LaunchedEffect(reloadTick) {
        if (reloadTick != seen) {
            seen = reloadTick
            delay(250L)
            ScriptHost.setVisible(true)
            ScriptHost.emit("show")
            if (ScriptHost.has("start")) ScriptHost.emit("start", bridge.scriptField())
        }
    }
    LaunchedEffect(state) {
        var last = state.panel
        snapshotFlow { state.panel }.collect { p ->
            if (p != last) {
                last = p
                if (ScriptHost.has("panel")) ScriptHost.emit("panel", p.name.lowercase())
            }
        }
    }

    Column(modifier) {
        Surface(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
            shape = RoundedCornerShape(32.dp),
            color = cs.surfaceContainerHigh
        ) {
            Box(Modifier.padding(20.dp)) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(end = 36.dp)) {
                    Text(
                        if (typed.isEmpty()) uiL(
                            "Type here. This is your real keyboard with the mod running.",
                            "Печатайте здесь. Это настоящая клавиатура с запущенным модом."
                        ) else typed,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (typed.isEmpty()) cs.onSurfaceVariant else cs.onSurface
                    )
                    if (bridge.status.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(bridge.status, style = MaterialTheme.typography.bodySmall, color = cs.primary)
                    }
                }
                if (typed.isNotEmpty()) {
                    IconButton(onClick = { typed = "" }, modifier = Modifier.align(Alignment.TopEnd)) { Icon(Icons.Rounded.Close, null) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { middle() }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth()) {
            KeyboardRoot(state, actions, voice, onBackground = { _, _ -> })
        }
    }
}
__PK_EOF__
cat > "$SRC/PocketKeyActivity.kt" <<'__PK_EOF__'
package com.expressive.keyboard

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ============================================================================
// 12.2.0 beta 2: PocketKey, the editor for QuickJS mods. It replaces Plugin Studio on 25 December 2026.
// It is not a game engine: it writes small mods (themes and effects, key sounds, tiny games) and tries them on the real keyboard.
//   Home      templates, your mods with on/off, + New mod
//   Editor    Code tab (script, console, symbol row) and Preview tab (the real keyboard with the mod running)
// PocketLight (the 3D engine and its landscape Studio) is a separate thing and stays.
// ============================================================================

class PocketKeyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        KeyboardPrefs.ensureInit(this)
        PluginRepository.ensureLoaded(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = AndroidColor.TRANSPARENT
            window.navigationBarColor = AndroidColor.TRANSPARENT
        }
        setContent {
            val settings by KeyboardPrefs.observe()
            ExpressiveTheme(settings, appUi = true) {
                val cs = MaterialTheme.colorScheme
                val light = cs.background.luminance() > 0.5f
                SideEffect {
                    val c = WindowCompat.getInsetsController(window, window.decorView)
                    c.isAppearanceLightStatusBars = light
                    c.isAppearanceLightNavigationBars = light
                }
                Surface(Modifier.fillMaxSize(), color = cs.background) {
                    PocketKeyApp(intent.getStringExtra(EXTRA_MOD))
                }
            }
        }
    }

    companion object {
        const val EXTRA_MOD = "pocketkey_mod"
    }
}

/** The card on the Plugins page that opens PocketKey. */
@Composable
internal fun PocketKeyEntryCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = { context.startActivity(Intent(context, PocketKeyActivity::class.java)) },
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp, bottomEnd = 12.dp, bottomStart = 32.dp),
        color = cs.primaryContainer,
        contentColor = cs.onPrimaryContainer
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Rounded.Code, null, Modifier.size(32.dp))
            Column(Modifier.weight(1f)) {
                Text("PocketKey", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    uiL(
                        "Write QuickJS mods and try them on your real keyboard",
                        "Пишите моды QuickJS и пробуйте их на настоящей клавиатуре"
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Icon(Icons.Rounded.ChevronRight, null)
        }
    }
}

@Composable
private fun PocketKeyApp(initialId: String?) {
    var editing by rememberSaveable { mutableStateOf(initialId) }
    BackHandler(enabled = editing != null) { editing = null }
    AnimatedContent(targetState = editing, label = "pocketkey") { id ->
        if (id == null) PocketKeyHome(onOpen = { editing = it }) else PocketKeyEditor(id, onClose = { editing = null })
    }
}

// ---------------------------------------------------------------------------------------------------------------------------------
// Home
// ---------------------------------------------------------------------------------------------------------------------------------

@Composable
private fun PkCard(
    color: Color, onColor: Color, shape: RoundedCornerShape, onClick: () -> Unit, modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "pkPress")
    Surface(
        onClick = onClick,
        modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale },
        shape = shape,
        color = color,
        contentColor = onColor,
        interactionSource = source
    ) { content() }
}

@Composable
private fun PkTemplateCard(kind: PocketKeyStore.Kind, modifier: Modifier, color: Color, onColor: Color, shape: RoundedCornerShape, onClick: () -> Unit) {
    PkCard(color, onColor, shape, onClick, modifier) {
        Column(Modifier.fillMaxWidth().heightIn(min = 124.dp).padding(horizontal = 22.dp, vertical = 20.dp), verticalArrangement = Arrangement.Bottom) {
            Text(uiL(kind.title, kind.titleRu), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(uiL(kind.blurb, kind.blurbRu), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun PocketKeyHome(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val mods = PocketKeyStore.mods()
    var pending by remember { mutableStateOf<PocketKeyStore.Kind?>(null) }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
                .padding(horizontal = 20.dp).padding(bottom = 128.dp)
        ) {
            Spacer(Modifier.height(32.dp))
            Text("PocketKey", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, color = cs.onBackground)
            Text(
                uiL("Make mods for your keyboard", "Делайте моды для своей клавиатуры"),
                style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant
            )
            Spacer(Modifier.height(28.dp))
            Text(uiL("Start from a template", "Начать с шаблона"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = cs.onBackground)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PkTemplateCard(
                    PocketKeyStore.Kind.THEME, Modifier.weight(1f), cs.primaryContainer, cs.onPrimaryContainer,
                    RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp, bottomEnd = 14.dp, bottomStart = 44.dp)
                ) { pending = PocketKeyStore.Kind.THEME }
                PkTemplateCard(
                    PocketKeyStore.Kind.SOUNDS, Modifier.weight(1f), cs.secondaryContainer, cs.onSecondaryContainer,
                    RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp, bottomEnd = 44.dp, bottomStart = 14.dp)
                ) { pending = PocketKeyStore.Kind.SOUNDS }
            }
            Spacer(Modifier.height(12.dp))
            PkTemplateCard(
                PocketKeyStore.Kind.GAME, Modifier.fillMaxWidth(), cs.tertiaryContainer, cs.onTertiaryContainer,
                RoundedCornerShape(44.dp)
            ) { pending = PocketKeyStore.Kind.GAME }
            Spacer(Modifier.height(28.dp))
            Text(uiL("Your mods", "Ваши моды"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = cs.onBackground)
            Spacer(Modifier.height(12.dp))
            if (mods.isEmpty()) {
                Text(
                    uiL("Nothing here yet. Pick a template or press + New mod.", "Пока пусто. Выберите шаблон или нажмите + Новый мод."),
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
                )
            }
            mods.forEach { p ->
                val on = PluginRepository.isEnabled(p.id) && p.id !in PluginRepository.disabled
                val kind = p.description.lineSequence().firstOrNull().orEmpty().take(40).ifBlank { uiL("Mod", "Мод") }
                PkCard(cs.surfaceContainerHigh, cs.onSurface, RoundedCornerShape(30.dp), { onOpen(p.id) }, Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 24.dp, end = 16.dp, top = 16.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                kind + " · " + (if (on) uiL("on", "вкл") else uiL("off", "выкл")) +
                                    (if (p.files.isNotEmpty()) " · " + uiL("package", "пакет") else ""),
                                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(checked = on, onCheckedChange = { PluginRepository.setEnabled(context, p.id, it) })
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
        FloatingActionButton(
            onClick = { pending = PocketKeyStore.Kind.BLANK },
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp),
            shape = RoundedCornerShape(30.dp),
            containerColor = cs.primary,
            contentColor = cs.onPrimary
        ) {
            Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Add, null)
                Text(uiL("New mod", "Новый мод"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }

    pending?.let { kind ->
        var name by remember(kind) { mutableStateOf(kind.defaultName) }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(uiL("New mod", "Новый мод")) },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text(uiL("Name", "Название")) })
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    PocketKeyStore.create(context, kind, name)
                        .onSuccess { pending = null; onOpen(it.id) }
                        .onFailure { Toast.makeText(context, it.message ?: "", Toast.LENGTH_LONG).show() }
                }) { Text(uiL("Create", "Создать")) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(uiL("Cancel", "Отмена")) } }
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------------------------
// Editor
// ---------------------------------------------------------------------------------------------------------------------------------

@Composable
private fun PocketKeyEditor(id: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val doc = remember(id) { PluginRepository.plugins.firstOrNull { it.id == id }?.let { PocketKeyStore.load(context, it) } }
    if (doc == null) {
        LaunchedEffect(id) {
            Toast.makeText(context, uiL("This mod cannot be opened here", "Этот мод нельзя открыть здесь"), Toast.LENGTH_LONG).show()
            onClose()
        }
    } else {
        PocketKeyEditorBody(id, doc, onClose)
    }
}

@Composable
private fun PocketKeyEditorBody(id: String, doc: PocketKeyStore.Doc, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    var installed by remember(id) { mutableStateOf(doc.body) }
    var tfv by remember(id) { mutableStateOf(TextFieldValue(PocketKeyStore.readDraft(context, id) ?: doc.body)) }
    var name by remember(id) { mutableStateOf(doc.json.optString("name", id)) }
    var tab by remember(id) { mutableIntStateOf(0) }
    var runError by remember(id) { mutableStateOf<String?>(null) }
    var problem by remember(id) { mutableStateOf<SyntaxCheck.Problem?>(null) }
    var info by remember(id) { mutableStateOf(false) }
    var consoleOpen by remember(id) { mutableStateOf(false) }
    var permTick by remember(id) { mutableIntStateOf(0) }
    var reloadTick by remember(id) { mutableIntStateOf(0) }
    val dirty = tfv.text != installed

    // the draft is kept while typing; Run is what puts it into the mod
    LaunchedEffect(tfv.text) {
        delay(600L)
        withContext(Dispatchers.IO) {
            if (tfv.text != installed) PocketKeyStore.writeDraft(context, id, tfv.text) else PocketKeyStore.clearDraft(context, id)
        }
    }
    // the syntax check runs while typing (the same QuickJS that runs the mod, compiling only)
    LaunchedEffect(tfv.text) {
        if (tfv.text.length > SyntaxCheck.LIVE_LIMIT) { problem = null; return@LaunchedEffect }
        delay(500L)
        val text = tfv.text
        problem = withContext(Dispatchers.Default) { runCatching { SyntaxCheck.check(text, lua = false) }.getOrNull() }
    }
    LaunchedEffect(tab) {
        if (tab == 1) { keyboard?.hide(); focus.clearFocus() }
    }
    val missing = remember(tfv.text, permTick) { PocketKeyStore.neededPermissions(tfv.text) - PocketKeyStore.permissionsOf(doc.json) }

    fun runMod() {
        val text = tfv.text
        keyboard?.hide()
        focus.clearFocus()
        scope.launch {
            val p = withContext(Dispatchers.Default) { runCatching { SyntaxCheck.check(text, lua = false) }.getOrNull() }
            problem = p
            if (p != null) {
                runError = null
                tab = 0
                consoleOpen = true
                if (p.line > 0) tfv = TextFieldValue(text, TextRange(PocketKeyStore.offsetOfLine(text, p.line)))
                return@launch
            }
            ScriptHost.clearLog(id)
            PocketKeyStore.save(context, doc.json, text)
                .onSuccess {
                    installed = text
                    PocketKeyStore.clearDraft(context, id)
                    runError = null
                    reloadTick++
                    tab = 1
                }
                .onFailure {
                    runError = it.message ?: "error"
                    tab = 0
                    consoleOpen = true
                }
        }
    }

    fun insertAtCaret(s: String) {
        val sel = tfv.selection
        val t = tfv.text.replaceRange(sel.min, sel.max, s).toString()
        tfv = TextFieldValue(t, TextRange(sel.min + s.length))
    }

    fun onEdit(new: TextFieldValue) {
        val old = tfv
        val c = new.selection.start
        // Enter keeps the indentation of the line above, one level deeper after an opening brace
        if (new.selection.collapsed && new.text.length == old.text.length + 1 && c > 0 && new.text[c - 1] == '\n') {
            val prevStart = new.text.lastIndexOf('\n', c - 2) + 1
            val prev = new.text.substring(prevStart, c - 1)
            val indent = prev.takeWhile { it == ' ' } + if (prev.trimEnd().endsWith("{")) "  " else ""
            if (indent.isNotEmpty()) {
                tfv = TextFieldValue(new.text.substring(0, c) + indent + new.text.substring(c), TextRange(c + indent.length))
                return
            }
        }
        tfv = new
    }

    val console: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (missing.isNotEmpty()) {
                Surface(shape = RoundedCornerShape(22.dp), color = cs.secondaryContainer, contentColor = cs.onSecondaryContainer) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            uiL("Needs permission: ", "Нужно разрешение: ") + missing.joinToString(", "),
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            PocketKeyStore.setPermissions(doc.json, PocketKeyStore.permissionsOf(doc.json) + missing)
                            permTick++
                            runMod()
                        }) { Text(uiL("Add and run", "Добавить и запустить")) }
                    }
                }
            }
            PkConsole(id, problem, runError, consoleOpen) { consoleOpen = !consoleOpen }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FilledTonalIconButton(onClick = onClose, modifier = Modifier.size(52.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null) }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "main.js · " + if (dirty) uiL("draft saved", "черновик сохранён") else uiL("saved", "сохранено"),
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
                )
            }
            IconButton(onClick = { info = true }) { Icon(Icons.Rounded.Tune, null) }
            PkCard(cs.primary, cs.onPrimary, RoundedCornerShape(26.dp), { runMod() }) {
                Row(Modifier.padding(horizontal = 22.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Text(uiL("Run", "Запуск"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
        PkTabs(tab) { tab = it }
        Spacer(Modifier.height(12.dp))
        if (tab == 0) {
            Column(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 16.dp)) {
                PkCodeEditor(tfv, { onEdit(it) }, Modifier.weight(1f).fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                console()
                Spacer(Modifier.height(8.dp))
                PkSymbolRow { insertAtCaret(it) }
                Spacer(Modifier.height(8.dp))
            }
        } else {
            PocketKeyLivePreview(Modifier.weight(1f).fillMaxWidth(), reloadTick = reloadTick, middle = console)
        }
    }

    if (info) {
        PkInfoDialog(
            doc = doc, name = name,
            onDismiss = { info = false },
            onApply = { newName ->
                name = newName
                permTick++
                PocketKeyStore.save(context, doc.json, installed)
                info = false
            },
            onDelete = {
                info = false
                PocketKeyStore.delete(context, id)
                onClose()
            }
        )
    }
}

@Composable
private fun PkTabs(selected: Int, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(cs.surfaceContainerHigh).padding(4.dp)) {
        listOf(uiL("Code", "Код"), uiL("Preview", "Просмотр")).forEachIndexed { i, label ->
            val on = i == selected
            val bg by animateColorAsState(if (on) cs.primary else Color.Transparent, label = "pkTab")
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(50)).background(bg).clickable { onSelect(i) }.padding(vertical = 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = if (on) cs.onPrimary else cs.onSurfaceVariant, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PkConsole(id: String, problem: SyntaxCheck.Problem?, runError: String?, open: Boolean, onToggle: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val logs = ScriptHost.logs[id].orEmpty()
    val stopped = ScriptHost.stoppedMods[id]
    val lastError = logs.lastOrNull { it.level >= 3 }
    val lastLog = logs.lastOrNull()
    val (bad, text) = when {
        runError != null -> true to runError
        problem != null -> true to problem.toString()
        stopped != null -> true to (uiL("Stopped: ", "Остановлен: ") + stopped)
        lastError != null -> true to lastError.text
        lastLog != null -> false to lastLog.text
        else -> false to uiL("no errors", "ошибок нет")
    }
    val container = if (bad) cs.errorContainer else cs.tertiaryContainer
    val onContainer = if (bad) cs.onErrorContainer else cs.onTertiaryContainer
    Surface(onClick = onToggle, shape = RoundedCornerShape(26.dp), color = container, contentColor = onContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 16.dp)) {
            Text(
                uiL("Console", "Консоль") + " · " + (if (open) text else text.lineSequence().firstOrNull().orEmpty()),
                style = MaterialTheme.typography.bodyLarge, maxLines = if (open) 8 else 1, overflow = TextOverflow.Ellipsis
            )
            if (open && logs.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                logs.takeLast(12).forEach {
                    Text(it.text, fontFamily = FontFamily.Monospace, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun PkSymbolRow(onInsert: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val keys = listOf("{", "}", "(", ")", ";", "\"", "=", "[", "]", "'", ".", ",", ":", "!", "+", "-", "*", "/", "<", ">", "|", "&", "  ")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        keys.forEach { k ->
            PkCard(cs.secondaryContainer, cs.onSecondaryContainer, RoundedCornerShape(20.dp), { onInsert(k) }) {
                Box(Modifier.size(width = 52.dp, height = 48.dp), contentAlignment = Alignment.Center) {
                    Text(if (k.isBlank()) "⇥" else k, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

/** The colours of the code area: dark in both app themes, like an editor. */
private object PkCode {
    val bg = Color(0xFF2B2320)
    val text = Color(0xFFF3E7DF)
    val gutter = Color(0xFF8E7F75)
    val cursor = Color(0xFFFFB68A)
    private val comment = SpanStyle(color = Color(0xFF9A8B80), fontStyle = FontStyle.Italic)
    private val string = SpanStyle(color = Color(0xFFA8D5A2))
    private val number = SpanStyle(color = Color(0xFFF2B27C))
    private val keyword = SpanStyle(color = Color(0xFFE8A0BF))
    private val api = SpanStyle(color = Color(0xFFFFB68A), fontWeight = FontWeight.Bold)

    private val TOKEN = Regex(
        """(//[^\n]*|/\*.*?\*/)|("(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'|`(?:\\.|[^`\\])*`)|\b(\d+(?:\.\d+)?)\b|\b(var|let|const|function|return|if|else|for|while|do|switch|case|break|continue|new|typeof|in|of|true|false|null|undefined|this)\b|\b(kb)\b""",
        RegexOption.DOT_MATCHES_ALL
    )

    fun paint(src: String): AnnotatedString {
        if (src.length > 80_000) return AnnotatedString(src)
        return buildAnnotatedString {
            append(src)
            for (m in TOKEN.findAll(src)) {
                val style = when {
                    m.groups[1] != null -> comment
                    m.groups[2] != null -> string
                    m.groups[3] != null -> number
                    m.groups[4] != null -> keyword
                    else -> api
                }
                addStyle(style, m.range.first, m.range.last + 1)
            }
        }
    }
}

private class PkJsHighlight : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText = TransformedText(PkCode.paint(text.text), OffsetMapping.Identity)
}

@Composable
private fun PkCodeEditor(value: TextFieldValue, onChange: (TextFieldValue) -> Unit, modifier: Modifier) {
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()
    val lines = remember(value.text) { value.text.count { it == '\n' } + 1 }
    val mono = remember { TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 21.sp, color = PkCode.text) }
    val highlight = remember { PkJsHighlight() }
    val focusRequester = remember { FocusRequester() }
    val gutterWidth = (lines.toString().length * 9 + 30).dp
    Box(
        modifier.clip(RoundedCornerShape(36.dp)).background(PkCode.bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { focusRequester.requestFocus() }
    ) {
        Row(Modifier.fillMaxSize().verticalScroll(vScroll).padding(vertical = 18.dp)) {
            Text(
                (1..lines).joinToString("\n"),
                style = mono.copy(color = PkCode.gutter, textAlign = TextAlign.End),
                modifier = Modifier.width(gutterWidth).padding(end = 12.dp)
            )
            Box(Modifier.weight(1f).horizontalScroll(hScroll)) {
                BasicTextField(
                    value = value,
                    onValueChange = onChange,
                    textStyle = mono,
                    cursorBrush = SolidColor(PkCode.cursor),
                    visualTransformation = highlight,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                    modifier = Modifier.widthIn(min = 320.dp).defaultMinSize(minHeight = 320.dp).padding(end = 24.dp).focusRequester(focusRequester)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PkInfoDialog(doc: PocketKeyStore.Doc, name: String, onDismiss: () -> Unit, onApply: (String) -> Unit, onDelete: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var n by remember { mutableStateOf(name) }
    var icon by remember { mutableStateOf(doc.json.optString("icon", "")) }
    var perms by remember { mutableStateOf(PocketKeyStore.permissionsOf(doc.json)) }
    var confirmDelete by remember { mutableStateOf(false) }
    val all = listOf(
        "read_text" to uiL("Read text", "Читать текст"),
        "sensors" to uiL("Motion sensors", "Датчики"),
        "network" to uiL("Internet", "Интернет"),
        "clipboard" to uiL("Clipboard", "Буфер обмена"),
        "microphone" to uiL("Microphone level", "Микрофон"),
        "app_info" to uiL("Which app", "Какое приложение"),
        "launch" to uiL("Open links and apps", "Открывать ссылки и приложения")
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiL("Mod info", "О моде")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = n, onValueChange = { n = it }, singleLine = true, label = { Text(uiL("Name", "Название")) })
                OutlinedTextField(value = icon, onValueChange = { icon = it.take(8) }, singleLine = true, label = { Text(uiL("Icon (emoji)", "Значок (эмодзи)")) })
                Text(uiL("Permissions", "Разрешения"), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    all.forEach { (key, label) ->
                        FilterChip(
                            selected = key in perms,
                            onClick = { perms = if (key in perms) perms - key else perms + key },
                            label = { Text(label) }
                        )
                    }
                }
                TextButton(onClick = { confirmDelete = true }, colors = ButtonDefaults.textButtonColors(contentColor = cs.error)) {
                    Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(uiL("Delete this mod", "Удалить мод"))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                doc.json.put("name", n.trim().ifEmpty { name })
                if (icon.isNotBlank()) doc.json.put("icon", icon.trim())
                PocketKeyStore.setPermissions(doc.json, perms)
                onApply(n.trim().ifEmpty { name })
            }) { Text(uiL("Apply", "Применить")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiL("Cancel", "Отмена")) } }
    )
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(uiL("Delete this mod?", "Удалить мод?")) },
            text = { Text(uiL("The mod and its unsaved draft are removed from the keyboard.", "Мод и его черновик будут удалены из клавиатуры.")) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(uiL("Delete", "Удалить")) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(uiL("Cancel", "Отмена")) } }
        )
    }
}
__PK_EOF__

python3 - <<'PY'
import sys
def edit(path, fn):
    s = open(path, encoding='utf-8').read()
    n = fn(s)
    if n == s:
        sys.exit("No change made in " + path)
    open(path, 'w', encoding='utf-8').write(n)

def must_replace(s, old, new, label):
    if s.count(old) != 1:
        sys.exit("Anchor not found exactly once: " + label)
    return s.replace(old, new)

# 1. Manifest: register the activity
ACT = '''        <!-- 12.2.0 beta 2: PocketKey, the QuickJS mod editor (PocketKeyActivity.kt). A normal window, so the real keyboard preview and the code field work together. -->
        <activity
            android:name=".PocketKeyActivity"
            android:exported="false"
            android:launchMode="singleTop"
            android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|keyboard|navigation|density|uiMode|fontScale"
            android:windowSoftInputMode="adjustResize" />

'''
ANCHOR = '        <!-- 12.1.0 beta 24: full-screen plugin screens'
edit('app/src/main/AndroidManifest.xml', lambda s: must_replace(s, ANCHOR, ACT + ANCHOR, 'manifest'))

# 2. Plugins page: PocketKey card under the help card
OLD = '        if (onPluginsTab) PluginHowCard(helpText, Modifier.introReveal(intro, 0))\n'
NEW = OLD + '        if (onPluginsTab) PocketKeyEntryCard(Modifier.introReveal(intro, 0))\n'
edit('app/src/main/java/com/expressive/keyboard/SettingsPlugins.kt', lambda s: must_replace(s, OLD, NEW, 'plugins page'))

# 3. Version
def gradle(s):
    s = must_replace(s, 'versionCode = 214', 'versionCode = 215', 'versionCode')
    return must_replace(s, 'versionName = "12.2.0beta1"', 'versionName = "12.2.0beta2"', 'versionName')
edit('app/build.gradle.kts', gradle)

# 4. Notes
NOTE = '''- PocketKey, a new editor for QuickJS mods. Open it from the Plugins page. Start from a template (Theme effect, Key sounds, Mini game) or a blank mod, then write the code with line numbers, colours, a console that points to the broken line, and a symbol row for { } ( ) ; " =.
- Run reloads the mod and opens the Preview tab: the real keyboard with the mod running, and a Try field to type into. No demo keyboard.
- Mods are the same stored plugins as on the Plugins page, so everything you made in Plugin Studio is already in PocketKey. Plugin Studio is removed on 25 December 2026.
'''
H = '## 12.2.0 beta 1\n'
edit('CHANGELOG.md', lambda s: must_replace(s, H, '## 12.2.0 beta 2\n\n' + NOTE + '\n' + H, 'changelog'))
open('release-notes/12.2.0beta2.md', 'w', encoding='utf-8').write('**Expressive Keyboard Pro 12.2.0 beta 2**\n\n' + NOTE)
print("PocketKey patch applied.")
PY
echo "Done. Next: git add -A && git commit -m '12.2.0 beta 2: PocketKey' && git push, then let GitHub Actions build it."
