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
