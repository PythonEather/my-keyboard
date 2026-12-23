package com.expressive.keyboard

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

// 12.2.0 beta 20: the PocketKey items that were still open: autocomplete for kb calls, recipes, sharing a mod and the speed meter.
// (Red error markers on the line numbers are in PkCodeEditor.)

// ---------------------------------------------------------------------------------------------------------------------------------
// Autocomplete
// ---------------------------------------------------------------------------------------------------------------------------------

/** Suggestions for `kb.` calls and for the event name inside `kb.on("`. The list is what the mod reference (PLUGINS.md) and the PocketKey kit name. */
internal object PkAutocomplete {
    class Item(val insert: String, val shown: String, val doc: String)

    /** Replace [start, end) of the text with an item's insert text. */
    class Hit(val start: Int, val end: Int, val items: List<Item>)

    private const val MAX = 10

    private class Call(val name: String, val insert: String, val shown: String, val doc: String)

    private val CALLS = listOf(
        Call("on", "on(\"", "on(event, fn)", "Run a function when something happens: press, frame, show, word and more"),
        Call("off", "off(\"", "off(event)", "Remove the handlers of an event"),
        Call("commit", "commit(", "commit(text)", "Type text into the app"),
        Call("deleteBefore", "deleteBefore(", "deleteBefore(n)", "Delete n characters before the cursor"),
        Call("deleteAfter", "deleteAfter(", "deleteAfter(n)", "Delete n characters after the cursor"),
        Call("replaceBefore", "replaceBefore(", "replaceBefore(n, text)", "Replace the n characters before the cursor"),
        Call("textBefore", "textBefore(", "textBefore(n)", "The n characters before the cursor (needs read_text)"),
        Call("textAfter", "textAfter(", "textAfter(n)", "The n characters after the cursor (needs read_text)"),
        Call("selectedText", "selectedText(", "selectedText()", "The selected text (needs read_text)"),
        Call("currentWord", "currentWord(", "currentWord()", "The word at the cursor (needs read_text)"),
        Call("cursor", "cursor(", "cursor()", "Where the cursor is (needs read_text)"),
        Call("allText", "allText(", "allText()", "All the text of the field (needs read_text)"),
        Call("setSelection", "setSelection(", "setSelection(a, b)", "Select from a to b"),
        Call("key", "key(", "key(name)", "Press a key by its name"),
        Call("addButton", "addButton(", "addButton({ id, title, icon, toolbar, onClick })", "Add a button to the keyboard"),
        Call("addPanel", "addPanel(", "addPanel({ id, title, icon, render })", "Add a panel to the keyboard"),
        Call("refresh", "refresh(", "refresh()", "Draw the buttons and panels again"),
        Call("toast", "toast(", "toast(text)", "Show a short message"),
        Call("status", "status(", "status(text)", "Show a line of text on the keyboard"),
        Call("vibrate", "vibrate(", "vibrate(ms)", "Vibrate for ms milliseconds"),
        Call("log", "log(", "log(text)", "Write a line to the mod's console"),
        Call("keyRect", "keyRect(", "keyRect(label)", "Where a key is: { x, y, w, h }"),
        Call("overlay", "overlay(", "overlay(items)", "Draw shapes over the keyboard"),
        Call("clearOverlay", "clearOverlay(", "clearOverlay()", "Remove what the mod drew over the keyboard"),
        Call("background", "background(", "background(items)", "Draw shapes under the keys"),
        Call("colors", "colors(", "colors()", "The colours of the keyboard now"),
        Call("keyboardSize", "keyboardSize(", "keyboardSize()", "The size of the keyboard: { width, height }"),
        Call("captureTouches", "captureTouches(", "captureTouches(on)", "Take the touches of the keyboard for the mod"),
        Call("haptic", "haptic(", "haptic(kind)", "A built-in haptic, for example \"tick\""),
        Call("tone", "tone(", "tone(hz, ms, options)", "Play a tone"),
        Call("http", "http(", "http(...)", "A web request (needs the network permission)"),
        Call("translate", "translate(", "translate(...)", "Translate text (needs the network permission)"),
        Call("audio", "audio(", "audio(...)", "Use the microphone (needs the microphone permission)"),
        Call("clipboard", "clipboard(", "clipboard(...)", "Use the clipboard (needs the clipboard permission)")
    )

    /** The events a mod can listen to, the common ones first. */
    private val EVENTS = listOf(
        "press" to "A key was pressed: { label, type } (needs read_text)",
        "frame" to "Up to 60 times a second; gives the milliseconds since the last frame",
        "show" to "The keyboard was shown",
        "hide" to "The keyboard was hidden",
        "key" to "A key is about to type; return a string or false (needs read_text)",
        "word" to "A word was finished: { word, previous } (needs read_text)",
        "space" to "The space bar was pressed",
        "enter" to "Enter was pressed",
        "backspace" to "Backspace was pressed",
        "touch" to "A touch on the keyboard, after kb.captureTouches(true)",
        "suggest" to "A word is being typed; return an array of suggestions (needs read_text)",
        "engine_suggest" to "Typing engine: return up to 3 words for the suggestion row (needs read_text)",
        "engine_correct" to "Typing engine: return the corrected word, or false to keep it (needs read_text)",
        "engine_swipe" to "Typing engine: return the swipe words, best first (needs read_text)",
        "start" to "A text field was opened (needs read_text)",
        "finish" to "A text field was closed",
        "language" to "The language changed",
        "clipboard" to "The clipboard changed (needs clipboard)",
        "selection" to "The selection changed (needs read_text)",
        "pick" to "A suggestion was chosen (needs read_text)",
        "autocorrect" to "The space is about to correct a word (needs read_text)",
        "voice" to "Voice typing gave text (needs read_text)",
        "glide" to "A word was recognized from a swipe (needs read_text)",
        "panel" to "A panel opened or closed",
        "shift" to "Shift changed",
        "device" to "The device changed",
        "view" to "The view changed",
        "message" to "A message came from another mod",
        "option" to "A setting of the mod changed",
        "pointer" to "A pointer moved",
        "tilt" to "The phone tilted (needs sensors)",
        "gyro" to "The gyroscope moved (needs sensors)",
        "audio" to "Microphone data (needs microphone)",
        "app" to "The app in front changed",
        "media" to "Media playing changed"
    )

    private val ON_EVENT = Regex("""kb\.on\(\s*["'](\w*)$""")
    private val CALL = Regex("""(?<![\w.])kb\.(\w*)$""")

    /** What to suggest for the text before the caret, or null when nothing fits. */
    fun suggest(text: String, caret: Int): Hit? {
        if (caret <= 0 || caret > text.length) return null
        val before = text.substring(maxOf(0, caret - 80), caret)
        ON_EVENT.find(before)?.let { m ->
            val prefix = m.groupValues[1]
            val items = EVENTS.filter { it.first.startsWith(prefix) && it.first != prefix }.take(MAX).map { Item(it.first, it.first, it.second) }
            return if (items.isEmpty()) null else Hit(caret - prefix.length, caret, items)
        }
        CALL.find(before)?.let { m ->
            val prefix = m.groupValues[1]
            val items = CALLS.filter { it.name.startsWith(prefix) && it.name != prefix }.take(MAX).map { Item(it.insert, it.shown, it.doc) }
            return if (items.isEmpty()) null else Hit(caret - prefix.length, caret, items)
        }
        return null
    }

    /** The new text and the new caret after [item] is chosen. */
    fun apply(text: String, hit: Hit, item: Item): Pair<String, Int> =
        (text.substring(0, hit.start) + item.insert + text.substring(hit.end)) to (hit.start + item.insert.length)
}

@Composable
internal fun PkSuggestRow(hit: PkAutocomplete.Hit, onPick: (PkAutocomplete.Item) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            hit.items.forEach { item -> PkChip(item.shown) { onPick(item) } }
        }
        Text(
            hit.items.first().doc, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------------------------
// Recipes
// ---------------------------------------------------------------------------------------------------------------------------------

/** Small ready mods to start from, next to the templates. */
internal object PkRecipes {
    class Recipe(
        val id: String, val title: String, val titleRu: String, val icon: String,
        val permissions: List<String>, val body: String
    )

    val ALL: List<Recipe> = listOf(
        Recipe(
            "key_sparks", "Key sparks", "Искры клавиш", "✨", listOf("read_text"),
            """
            // Key sparks: a few small sparks fly out of every key you press, in your accent colour.
            var sparks = [];
            var drawn = false;
            var LIFE = 420;      // how long a spark lives, in milliseconds
            var COUNT = 6;       // sparks per key press

            function accent() {
              try {
                var c = kb.colors();
                if (c && c.accent) return c.accent;
              } catch (e) {}
              return "#8E7CFF";
            }

            kb.on("press", function (e) {
              var k = kb.keyRect(e.label);
              if (!k) return;
              var cx = k.x + k.w / 2;
              var cy = k.y + k.h / 2;
              var color = accent();
              for (var i = 0; i < COUNT; i++) {
                var a = (i / COUNT) * 6.2832 + Math.random() * 0.6;
                var speed = 0.07 + Math.random() * 0.06;   // dp per millisecond
                sparks.push({
                  x: cx, y: cy,
                  vx: Math.cos(a) * speed,
                  vy: Math.sin(a) * speed - 0.03,
                  age: 0, color: color,
                  size: 2 + Math.random() * 2.5
                });
              }
              if (sparks.length > 60) sparks.splice(0, sparks.length - 60);
            });

            kb.on("frame", function (dt) {
              if (!sparks.length) {
                if (drawn) { kb.clearOverlay(); drawn = false; }
                return;
              }
              var items = [];
              for (var i = sparks.length - 1; i >= 0; i--) {
                var s = sparks[i];
                s.age += dt;
                if (s.age > LIFE) { sparks.splice(i, 1); continue; }
                s.x += s.vx * dt;
                s.y += s.vy * dt;
                s.vy += 0.00022 * dt;                       // a little gravity
                var t = s.age / LIFE;
                var r = s.size * (1 - 0.6 * t);
                items.push({ type: "circle", x: s.x - r, y: s.y - r, r: r, color: s.color, alpha: 1 - t });
              }
              kb.overlay(items);
              drawn = true;
            });
            """
        ),
        Recipe(
            "haptic_per_key", "Haptic per key", "Вибрация на клавишу", "📳", listOf("read_text"),
            """
            // Haptic per key: letters tick softly, space and backspace feel a little heavier.
            kb.on("press", function (e) {
              if (e.type === "space") kb.vibrate(18);
              else if (e.type === "backspace") kb.vibrate(24);
              else kb.vibrate(8);
            });
            """
        ),
        Recipe(
            "word_flash", "Word flash", "Вспышка слова", "💬", listOf("read_text"),
            """
            // Word flash: the word you have just finished shows on the keyboard for a moment.
            kb.on("word", function (e) {
              if (e && e.word) kb.status(e.word);
            });
            """
        )
    )

    fun bodyOf(r: Recipe): String = r.body.trimIndent().trim() + "\n"
}

@Composable
internal fun PkRecipeRow(onPick: (PkRecipes.Recipe) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PkRecipes.ALL.forEach { r -> PkChip(r.icon + " " + uiL(r.title, r.titleRu)) { onPick(r) } }
    }
}

// ---------------------------------------------------------------------------------------------------------------------------------
// Sharing a mod
// ---------------------------------------------------------------------------------------------------------------------------------

internal object PkShare {
    /** The text that is shared: a short header (name, permissions the mod needs) and the script. */
    fun text(name: String, permissions: Collection<String>, body: String): String {
        val perms = if (permissions.isEmpty()) "none" else permissions.sorted().joinToString(", ")
        return "// " + name.replace('\n', ' ').trim() + " (a PocketKey mod)\n// Permissions it needs: " + perms + "\n\n" + body.trimEnd() + "\n"
    }

    /** A safe file name for the shared mod. */
    fun fileName(name: String): String {
        val base = name.trim().replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_', '.').take(40)
        return (base.ifEmpty { "mod" }) + ".js"
    }

    /** Writes the mod to a file in the cache and opens the share sheet. */
    fun share(context: Context, name: String, permissions: Collection<String>, body: String) {
        val result = runCatching {
            val dir = File(context.cacheDir, "mods").apply { mkdirs() }
            // old shared files do not stay
            dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 3_600_000L) it.delete() }
            val file = File(dir, fileName(name))
            file.writeText(text(name, permissions, body))
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, name)
                clipData = ClipData.newRawUri(name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, name))
        }
        if (result.isFailure) Toast.makeText(context, result.exceptionOrNull()?.message ?: "error", Toast.LENGTH_LONG).show()
    }
}

// ---------------------------------------------------------------------------------------------------------------------------------
// Speed meter
// ---------------------------------------------------------------------------------------------------------------------------------

internal class PkEventSpeed(val event: String, val calls: Long, val totalNs: Long, val maxNs: Long) {
    val avgMs: Double get() = if (calls > 0L) totalNs / 1_000_000.0 / calls else 0.0
    val maxMs: Double get() = maxNs / 1_000_000.0
    val totalMs: Double get() = totalNs / 1_000_000.0
}

internal class PkModSpeed(
    val calls: Long, val totalMs: Long, val maxMs: Long, val slow: Long, val timeouts: Long, val errors: Long,
    val events: List<PkEventSpeed>
)

internal object PkSpeed {
    /** One row of the meter, for example "frame      1200 calls  avg 0.12 ms  max 3.00 ms  total 144 ms". */
    fun line(e: PkEventSpeed): String = String.format(
        Locale.US, "%-10s %6d calls  avg %.2f ms  max %.2f ms  total %.0f ms",
        e.event.take(10), e.calls, e.avgMs, e.maxMs, e.totalMs
    )

    /** How the frame handler is doing: "none" when the mod has no frame calls, then "ok", "watch" or "slow". */
    fun frameVerdict(s: PkModSpeed): String {
        val f = s.events.firstOrNull { it.event == "frame" && it.calls >= 30L } ?: return "none"
        return when {
            f.avgMs >= 8.0 -> "slow"
            f.avgMs >= 4.0 -> "watch"
            else -> "ok"
        }
    }
}

@Composable
internal fun PkSpeedDialog(id: String, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var speed by remember { mutableStateOf(ScriptHost.speedOf(id)) }
    LaunchedEffect(id) {
        while (true) {
            delay(1000L)
            speed = ScriptHost.speedOf(id)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiL("Speed", "Скорость")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val s = speed
                if (s == null) {
                    Text(uiL("The mod is not running. Switch it on and press Run, then play with the keyboard.", "Мод не запущен. Включите его, нажмите «Запуск» и попробуйте клавиатуру."))
                } else {
                    val avg = if (s.calls > 0L) s.totalMs.toDouble() / s.calls else 0.0
                    Text(
                        String.format(Locale.US, "calls %d · avg %.2f ms · longest %d ms\nslow %d · timeouts %d · errors %d", s.calls, avg, s.maxMs, s.slow, s.timeouts, s.errors),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    s.events.forEach {
                        Text(PkSpeed.line(it), fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 2)
                    }
                    val verdict = when (PkSpeed.frameVerdict(s)) {
                        "slow" -> uiL("The frame handler takes too long. Draw less per frame, or do the work only when something changes.", "Обработчик кадра слишком долгий. Рисуйте меньше за кадр или считайте только при изменениях.")
                        "watch" -> uiL("The frame handler is a bit heavy. On a cheap phone it may drop frames.", "Обработчик кадра тяжеловат. На слабом телефоне возможны пропуски кадров.")
                        "ok" -> uiL("The frame handler is light.", "Обработчик кадра лёгкий.")
                        else -> null
                    }
                    if (verdict != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(verdict, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(uiL("Close", "Закрыть")) } }
    )
}
