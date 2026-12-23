package com.expressive.keyboard

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 12.2.0 beta 108/109: the person's own AI keys for suggestions, swipe typing and autocorrect. All off until switched on. */
internal object AiTyping {
    const val SUGGEST = "suggest"
    const val SWIPE = "swipe"
    const val CORRECT = "correct"

    fun prefs(c: Context) = c.applicationContext.getSharedPreferences("ai_typing", Context.MODE_PRIVATE)
    fun on(c: Context, feature: String) = prefs(c).getBoolean(feature, false)
    fun idOf(t: AiTarget) = if (t.custom != null) "CUSTOM:" + t.custom.id else t.provider.id
    fun choice(c: Context, feature: String) = prefs(c).getString("provider_" + feature, null) ?: prefs(c).getString("provider", "").orEmpty()
    fun choose(c: Context, feature: String, id: String) = prefs(c).edit().putString("provider_" + feature, id).apply()

    fun targets(s: KeyboardSettings): List<AiTarget> = AiKeys.of(s).let { if (AiFix.hasLlm(it)) AiFix.llmOrder(it) else emptyList() }

    /** Only the key chosen for this feature: a request is never passed on to another one. */
    fun only(s: KeyboardSettings, t: AiTarget): AiKeys {
        val base = AiKeys.of(s)
        fun key(p: AiProvider, k: String) = if (t.provider == p) k else ""
        return AiKeys(
            t.provider, key(AiProvider.GEMINI, base.gemini), key(AiProvider.CLAUDE, base.claude), key(AiProvider.OPENAI, base.openai),
            key(AiProvider.GROQ, base.groq), key(AiProvider.OPENROUTER, base.openrouter), base.models,
            listOfNotNull(t.custom), t.custom?.id ?: ""
        )
    }

    fun keys(c: Context, s: KeyboardSettings, feature: String): AiKeys? {
        val all = targets(s)
        val want = choice(c, feature)
        val t = (if (want.isEmpty()) all.firstOrNull() else all.firstOrNull { idOf(it) == want }) ?: return null
        return only(s, t)
    }

    suspend fun ask(c: Context, keys: AiKeys, lang: String, instruction: String, text: String): String? =
        AiFix.run(c, text, keys, lang, AiTask.CUSTOM, instruction).getOrNull()?.first?.trim()?.takeIf { it.isNotEmpty() }

    private class Kind(val provider: AiProvider, val pref: String, val name: String, val url: String, val model: String, val format: String = "openai")

    private val KINDS = listOf(
        Kind(AiProvider.GEMINI, "gemini_key", "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", AiFix.GEMINI_MODEL),
        Kind(AiProvider.CLAUDE, "anthropic_key", "Claude", "https://api.anthropic.com/v1", AiFix.CLAUDE_MODEL, "anthropic"),
        Kind(AiProvider.OPENROUTER, "openrouter_key", "OpenRouter", "https://openrouter.ai/api/v1", AiFix.OPENROUTER_MODEL),
        Kind(AiProvider.GROQ, "groq_key", "Groq", "https://api.groq.com/openai/v1", AiFix.GROQ_MODEL),
        Kind(AiProvider.OPENAI, "openai_key", "OpenAI", "https://api.openai.com/v1", AiFix.OPENAI_MODEL)
    )

    private fun kindOf(key: String): Kind? {
        val p = when {
            key.startsWith("AIza") -> AiProvider.GEMINI
            key.startsWith("sk-ant-") -> AiProvider.CLAUDE
            key.startsWith("sk-or-") -> AiProvider.OPENROUTER
            key.startsWith("gsk_") -> AiProvider.GROQ
            key.startsWith("sk-") -> AiProvider.OPENAI
            else -> return null
        }
        return KINDS.first { it.provider == p }
    }

    private fun saveCustom(c: Context, list: List<CustomAi>) =
        KeyboardPrefs.edit(c) { putString("ai_custom", SecretBox.encrypt(CustomAi.serialize(list))) }

    /**
     * One key per line, or "name,address,key,model" for any other service. A first key of a known service fills its
     * slot; a second one is kept as an extra entry, so autocorrect can have a key of its own. Returns how many were added.
     */
    fun import(c: Context, s: KeyboardSettings, text: String): Int {
        val base = AiKeys.of(s)
        val filled = mutableSetOf<AiProvider>()
        if (base.gemini.isNotBlank()) filled += AiProvider.GEMINI
        if (base.claude.isNotBlank()) filled += AiProvider.CLAUDE
        if (base.openai.isNotBlank()) filled += AiProvider.OPENAI
        if (base.groq.isNotBlank()) filled += AiProvider.GROQ
        if (base.openrouter.isNotBlank()) filled += AiProvider.OPENROUTER
        val custom = base.custom.toMutableList()
        val known = (custom.map { it.key } + listOf(base.gemini, base.claude, base.openai, base.groq, base.openrouter)).toMutableSet()
        var added = 0
        var serial = System.currentTimeMillis()
        for (line in text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }) {
            val parts = line.split(',').map { it.trim() }
            if (parts.size >= 3) {
                if (parts[1].isEmpty() || parts[2] in known) continue
                custom += CustomAi((serial++).toString(36), parts[0], parts[1], parts[2], parts.getOrElse(3) { "" })
                known += parts[2]
            } else {
                val key = line.substringAfter('=').trim().trim('"')
                val kind = kindOf(key) ?: continue
                if (key in known) continue
                if (kind.provider !in filled) {
                    KeyboardPrefs.edit(c) { putString(kind.pref, SecretBox.encrypt(key)) }
                    filled += kind.provider
                } else custom += CustomAi((serial++).toString(36), kind.name + " " + (custom.size + 2), kind.url, key, kind.model, kind.format)
                known += key
            }
            added++
        }
        if (custom.size != base.custom.size) saveCustom(c, custom)
        return added
    }

    private val MODEL_PREFS = mapOf(AiProvider.GEMINI to "gemini_model", AiProvider.CLAUDE to "anthropic_model", AiProvider.OPENAI to "openai_model", AiProvider.GROQ to "groq_model", AiProvider.OPENROUTER to "openrouter_model")

    fun model(s: KeyboardSettings, t: AiTarget): String = t.custom?.model ?: when (t.provider) {
        AiProvider.GEMINI -> s.geminiModel
        AiProvider.CLAUDE -> s.claudeModel
        AiProvider.OPENAI -> s.openaiModel
        AiProvider.GROQ -> s.groqModel
        AiProvider.OPENROUTER -> s.openrouterModel
        else -> ""
    }

    fun setModel(c: Context, s: KeyboardSettings, t: AiTarget, model: String) {
        if (t.custom != null) saveCustom(c, AiKeys.of(s).custom.map { if (it.id == t.custom.id) it.copy(model = model.trim()) else it })
        else MODEL_PREFS[t.provider]?.let { pref -> KeyboardPrefs.edit(c) { putString(pref, model.trim()) } }
    }

    fun remove(c: Context, s: KeyboardSettings, t: AiTarget) {
        if (t.custom != null) saveCustom(c, AiKeys.of(s).custom.filter { it.id != t.custom.id })
        else KINDS.firstOrNull { it.provider == t.provider }?.let { k -> KeyboardPrefs.edit(c) { putString(k.pref, "") } }
    }
}

/** Your keys and, with [pickers], which engine does what. Drawn inside the Typing page itself. */
@Composable
internal fun ByoEngine(settings: KeyboardSettings, pickers: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val targets = AiTyping.targets(settings)
    var input by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    val cs = MaterialTheme.colorScheme
    fun toast(t: String) = Toast.makeText(context, t, Toast.LENGTH_LONG).show()
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) runCatching {
            val text = context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }.take(64 * 1024)
            toast(tr("Added {0} key(s)", AiTyping.import(context, settings, text)))
        }.onFailure { toast(tr("Could not read the file")) }
    }
    AnimStack {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(cs.primaryContainer).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(tr("Bring your own key"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = cs.onPrimaryContainer)
            Text(tr("Paste one key per line. Gemini, Claude, OpenAI, Groq and OpenRouter keys are recognised. Any other service: name,address,key,model"), style = MaterialTheme.typography.bodySmall, color = cs.onPrimaryContainer)
            OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), maxLines = 6, shape = RoundedCornerShape(20.dp), placeholder = { Text(tr("Paste your key")) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = input.isNotBlank(), onClick = {
                    val n = AiTyping.import(context, settings, input)
                    if (n > 0) input = ""
                    toast(tr("Added {0} key(s)", n))
                }) { Text(tr("Add")) }
                FilledTonalButton(onClick = { runCatching { file.launch(arrayOf("*/*")) } }) { Text(tr("From file")) }
            }
        }
        if (targets.isNotEmpty()) AnimGroup {
            targets.forEach { t ->
                val id = AiTyping.idOf(t)
                val secret = t.custom?.key ?: AiKeys.of(settings).let { k ->
                    when (t.provider) { AiProvider.GEMINI -> k.gemini; AiProvider.CLAUDE -> k.claude; AiProvider.OPENAI -> k.openai; AiProvider.GROQ -> k.groq; else -> k.openrouter }
                }
                val model = AiTyping.model(settings, t)
                AnimRow(t.title, "••••" + secret.takeLast(4) + if (model.isBlank()) "" else "  " + model, onClick = { expanded = if (expanded == id) "" else id }) {
                    TextButton(onClick = {
                        scope.launch {
                            val r = AiFix.test(context, AiTyping.only(settings, t), t)
                            toast(r.fold({ t.title + ": OK" }, { t.title + ": " + (it.message ?: "error") }))
                        }
                    }) { Text(tr("Test")) }
                    IconButton(onClick = { AiTyping.remove(context, settings, t) }) { Icon(Icons.Rounded.DeleteForever, tr("Delete")) }
                }
                if (expanded == id) OutlinedTextField(
                    model, { AiTyping.setModel(context, settings, t, it) }, Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    singleLine = true, label = { Text(tr("Model (empty = default)")) }, shape = RoundedCornerShape(16.dp)
                )
            }
        }
        if (pickers) {
            listOf(
                Triple(AiTyping.CORRECT, "Autocorrect engine", "Fixes the last word after you press space"),
                Triple(AiTyping.SUGGEST, "Prediction engine", "Next words and completions when you pause"),
                Triple(AiTyping.SWIPE, "Swipe typing engine", "Picks the best swipe word from the sentence")
            ).forEach { (feature, title, note) ->
                val on = remember(tick) { AiTyping.on(context, feature) }
                val choice = remember(tick) { AiTyping.choice(context, feature) }
                val current = if (!on) "" else targets.map { AiTyping.idOf(it) }.let { ids -> if (choice.isEmpty()) ids.firstOrNull().orEmpty() else choice }
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainerHigh).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(tr(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(tr(note), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !on, onClick = { AiTyping.prefs(context).edit().putBoolean(feature, false).apply(); tick++ }, label = { Text(tr("Built-in")) })
                        targets.forEach { t ->
                            val id = AiTyping.idOf(t)
                            FilterChip(selected = current == id, onClick = {
                                AiTyping.choose(context, feature, id)
                                AiTyping.prefs(context).edit().putBoolean(feature, true).apply()
                                tick++
                            }, label = { Text(t.title) })
                        }
                    }
                }
            }
            Text(tr("Pick your key and the built-in engine steps aside for autocorrect. The last 200 characters before the cursor are sent to that service. Never in password or incognito fields. Without internet nothing gets corrected. Your provider may charge for requests."), style = MaterialTheme.typography.bodySmall)
        }
    }
}
