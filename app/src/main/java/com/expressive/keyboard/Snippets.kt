@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.expressive.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Spellcheck
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

// ============================================================================
// Snippets (12.2.0 beta 63): the person's own text shortcuts. Type the shortcut word and the suggestion strip offers the text
// ("→ On my way, back in {time}"). Tap it and the word is replaced. Since beta 70 space does the same by itself (KeyboardService.trySnippetOnSpace). The text can hold {date}, {time}, {datetime},
// {clipboard}, {random:a|b|c}, {newline} (the same fields as the shortcuts of plugins) and {cursor}: where the cursor stops.
// Stored on the phone in the beta preference file, so the full backup keeps them. Nothing is sent anywhere.
// ============================================================================

internal data class Snippet(val trigger: String, val text: String)

internal object SnippetStore {
    const val MAX_TRIGGER = 24
    const val MAX_TEXT = 4000
    const val MAX_COUNT = 500
    private const val CURSOR = "{cursor}"

    @Volatile private var loaded = false
    @Volatile private var items: List<Snippet> = emptyList()
    @Volatile private var map: Map<String, String> = emptyMap()

    private fun publish(list: List<Snippet>) {
        items = list
        map = list.associate { it.trigger.lowercase() to it.text }
    }

    private fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            publish(fromJson(BetaPrefs.prefs(context).getString(BetaPrefs.SNIPPETS_JSON, null)))
            loaded = true
        }
    }

    fun all(context: Context): List<Snippet> {
        ensureLoaded(context)
        return items
    }

    /** The text for a typed word, or null. Cheap: one lookup in a map kept in memory. */
    fun find(context: Context, word: String): String? {
        ensureLoaded(context)
        return map[word.lowercase()]
    }

    fun save(context: Context, list: List<Snippet>) {
        val clean = list.mapNotNull(::clean).distinctBy { it.trigger.lowercase() }.take(MAX_COUNT)
        publish(clean)
        loaded = true
        BetaPrefs.setString(context, BetaPrefs.SNIPPETS_JSON, toJson(clean))
    }

    /** Adds the snippets in [raw] whose shortcut is not used yet. Returns how many were added, or -1 when [raw] is not a snippet list. */
    fun importFrom(context: Context, raw: String): Int {
        val incoming = fromJson(raw)
        if (incoming.isEmpty()) return -1
        val have = all(context)
        val used = have.map { it.trigger.lowercase() }.toHashSet()
        val fresh = incoming.filter { used.add(it.trigger.lowercase()) }
        if (fresh.isNotEmpty()) save(context, have + fresh)
        return fresh.size
    }

    /** A shortcut is one word without spaces; the text may not be empty. */
    fun clean(s: Snippet): Snippet? {
        val t = s.trigger.trim()
        if (t.isEmpty() || t.length > MAX_TRIGGER || t.any { it.isWhitespace() }) return null
        val x = s.text.take(MAX_TEXT)
        if (x.isBlank()) return null
        return Snippet(t, x)
    }

    fun toJson(list: List<Snippet>): String {
        val a = JSONArray()
        for (s in list) a.put(JSONObject().put("trigger", s.trigger).put("text", s.text))
        return a.toString()
    }

    fun fromJson(raw: String?): List<Snippet> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val a = JSONArray(raw.trim())
            val out = ArrayList<Snippet>()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                clean(Snippet(o.optString("trigger"), o.optString("text")))?.let { out += it }
            }
            out.distinctBy { it.trigger.lowercase() }.take(MAX_COUNT)
        }.getOrDefault(emptyList())
    }

    /**
     * Cuts the first {cursor} out of an expanded text. Returns the text without it and how many characters stand after it
     * (the cursor goes that many steps back after the text is typed), or -1 when there is no {cursor}.
     */
    fun splitCursor(expanded: String): Pair<String, Int> {
        val i = expanded.indexOf(CURSOR)
        if (i < 0) return expanded to -1
        val before = expanded.substring(0, i)
        val after = expanded.substring(i + CURSOR.length).replace(CURSOR, "")
        return (before + after) to after.codePointCount(0, after.length)
    }
}

@Composable
internal fun SnippetsSection() {
    val context = LocalContext.current
    BetaPrefs.init(context)
    var tick by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Snippet?>(null) }
    var adding by remember { mutableStateOf(false) }
    val items = remember(tick) { SnippetStore.all(context) }

    SettingsSection("Snippets") {
        BetaToggle(
            Icons.Rounded.Spellcheck, "Snippets",
            "Type a shortcut word and the suggestion strip offers your text. Tap it to replace the word. Stays on this phone and is part of the full backup",
            BetaPrefs.SNIPPETS, true
        )
        BetaToggle(
            Icons.Rounded.Bolt, "Expand on space",
            "Press space right after a shortcut and your text is typed at once. Backspace right after brings the shortcut back. Off: only the suggestion expands it",
            BetaPrefs.SNIPPETS_AUTO, true
        )
        InfoCard(
            Icons.Rounded.Info,
            "Fields you can use in a text: {date} {time} {datetime} {clipboard} {newline} {random:a|b|c}. {cursor} marks where the cursor stops after the text is typed (no trailing space then, and backspace does not take it back). The text is typed exactly as saved."
        )
        for (s in items) {
            ActionItem(Icons.Rounded.Edit, s.trigger, s.text.replace('\n', ' ').take(70), onClick = { editing = s })
        }
        ActionItem(
            Icons.Rounded.Add, "Add a snippet",
            if (items.isEmpty()) "Nothing here yet. Try omw → On my way, back in {time}" else "${items.size} saved",
            onClick = { adding = true }
        )
        if (items.isNotEmpty()) ActionItem(
            Icons.Rounded.ContentCopy, "Copy all snippets", "Puts them on the clipboard as text you can keep or paste on another phone",
            onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("snippets", SnippetStore.toJson(items)))
                Toast.makeText(context, "Copied ${items.size} snippets", Toast.LENGTH_SHORT).show()
            }
        )
        ActionItem(
            Icons.Rounded.ContentPaste, "Paste snippets from the clipboard", "Adds the ones whose shortcut is not used yet",
            onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val raw = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                val n = SnippetStore.importFrom(context, raw)
                Toast.makeText(
                    context,
                    when {
                        n < 0 -> "The clipboard has no snippets"
                        n == 0 -> "Nothing new: every shortcut is already used"
                        else -> "Added $n snippets"
                    },
                    Toast.LENGTH_SHORT
                ).show()
                tick++
            }
        )
    }

    if (adding) SnippetDialog(
        initial = null, taken = items.map { it.trigger.lowercase() }.toSet(),
        onDismiss = { adding = false }, onDelete = null,
        onSave = { s -> SnippetStore.save(context, items + s); adding = false; tick++ }
    )
    editing?.let { cur ->
        SnippetDialog(
            initial = cur, taken = items.map { it.trigger.lowercase() }.toSet(),
            onDismiss = { editing = null },
            onDelete = { SnippetStore.save(context, items.filter { it != cur }); editing = null; tick++ },
            onSave = { s -> SnippetStore.save(context, items.map { if (it == cur) s else it }); editing = null; tick++ }
        )
    }
}

@Composable
private fun SnippetDialog(
    initial: Snippet?, taken: Set<String>, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (Snippet) -> Unit
) {
    var trigger by remember { mutableStateOf(initial?.trigger.orEmpty()) }
    var text by remember { mutableStateOf(initial?.text.orEmpty()) }
    val t = trigger.trim()
    val clash = t.isNotEmpty() && t.lowercase() in taken && t.lowercase() != initial?.trigger?.lowercase()
    val bad = t.isNotEmpty() && (t.length > SnippetStore.MAX_TRIGGER || t.any { it.isWhitespace() })
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New snippet" else "Edit snippet") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = trigger, onValueChange = { trigger = it }, singleLine = true,
                    label = { Text("Shortcut") }, placeholder = { Text("omw") },
                    isError = clash || bad,
                    supportingText = {
                        Text(
                            when {
                                clash -> "This shortcut is already used"
                                bad -> "One word, up to ${SnippetStore.MAX_TRIGGER} characters, no spaces"
                                else -> "Type this word, then tap the → suggestion"
                            }
                        )
                    },
                    shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = text, onValueChange = { text = it.take(SnippetStore.MAX_TEXT) },
                    label = { Text("Text") }, placeholder = { Text("On my way, back in {time}") },
                    minLines = 3, maxLines = 8,
                    shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = t.isNotEmpty() && !bad && !clash && text.isNotBlank(),
                onClick = { onSave(Snippet(t, text)) }
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}
