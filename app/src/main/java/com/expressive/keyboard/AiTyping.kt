package com.expressive.keyboard

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File

/** 12.2.0 beta 108: the person's own AI key for suggestions, swipe typing and autocorrect. All off until switched on. */
internal object AiTyping {
    const val SUGGEST = "suggest"
    const val SWIPE = "swipe"
    const val CORRECT = "correct"
    private const val PROVIDER = "provider"

    fun prefs(c: Context) = c.applicationContext.getSharedPreferences("ai_typing", Context.MODE_PRIVATE)
    fun on(c: Context, key: String) = prefs(c).getBoolean(key, false)
    fun idOf(t: AiTarget) = if (t.custom != null) "CUSTOM:" + t.custom.id else t.provider.id
    fun choice(c: Context) = prefs(c).getString(PROVIDER, "").orEmpty()
    fun choose(c: Context, id: String) = prefs(c).edit().putString(PROVIDER, id).apply()

    /** Only the chosen service: a request is never passed on to another key. Null without a usable key. */
    fun keys(c: Context, s: KeyboardSettings): AiKeys? {
        val base = AiKeys.of(s)
        if (!AiFix.hasLlm(base)) return null
        val all = AiFix.llmOrder(base)
        val want = choice(c)
        val t = (if (want.isEmpty()) all.firstOrNull() else all.firstOrNull { idOf(it) == want }) ?: return null
        fun key(p: AiProvider, k: String) = if (t.provider == p) k else ""
        return AiKeys(
            t.provider, key(AiProvider.GEMINI, base.gemini), key(AiProvider.CLAUDE, base.claude), key(AiProvider.OPENAI, base.openai),
            key(AiProvider.GROQ, base.groq), key(AiProvider.OPENROUTER, base.openrouter), base.models,
            listOfNotNull(t.custom), t.custom?.id ?: ""
        )
    }

    suspend fun ask(c: Context, keys: AiKeys, lang: String, instruction: String, text: String): String? =
        AiFix.run(c, text, keys, lang, AiTask.CUSTOM, instruction).getOrNull()?.first?.trim()?.takeIf { it.isNotEmpty() }
}

@Composable
internal fun AiTypingSection(settings: KeyboardSettings) {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    val choice = remember(tick) { AiTyping.choice(context) }
    val targets = remember(settings) { AiKeys.of(settings).let { if (AiFix.hasLlm(it)) AiFix.llmOrder(it) else emptyList() } }
    SettingsSection("AI typing (your own key)") {
        Text(
            tr("When on, the last 200 characters before the cursor are sent to the service you pick. Never in password or incognito fields. Your provider may charge for requests."),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
        if (targets.isEmpty()) Text(tr("Add an AI key above first"), modifier = Modifier.padding(16.dp))
        else Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            targets.forEachIndexed { i, t ->
                val id = AiTyping.idOf(t)
                FilterChip(selected = choice == id || (choice.isEmpty() && i == 0), onClick = { AiTyping.choose(context, id); tick++ },
                    label = { Text(t.custom?.name ?: t.provider.title) })
            }
        }
        listOf(
            Triple(AiTyping.SUGGEST, "AI word suggestions", "Next words and completions when you pause"),
            Triple(AiTyping.SWIPE, "AI swipe typing", "Picks the best swipe word from the sentence"),
            Triple(AiTyping.CORRECT, "AI autocorrect", "Fixes the last word after you press space")
        ).forEach { (key, title, sub) ->
            val checked = remember(tick) { AiTyping.on(context, key) }
            ToggleItem(Icons.Rounded.AutoFixHigh, title, sub, checked) { AiTyping.prefs(context).edit().putBoolean(key, it).apply(); tick++ }
        }
    }
}
