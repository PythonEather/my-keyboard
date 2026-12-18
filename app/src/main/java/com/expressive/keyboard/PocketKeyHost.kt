package com.expressive.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.KeyEvent
import android.view.View
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// ============================================================================
// 12.2.0 beta 2: the live preview of PocketKey. It is not a picture and not a small copy of the keyboard: it is KeyboardRoot, the
// same composable the keyboard window shows, with the real ScriptHost running the mod. The typed text goes into a box above it
// instead of an input field. What it does not have: glide typing, voice, GIF, AI, the mod text-input panel and the word predictor.
//
// 12.2.0 beta 17: the box is now a real text field model (PkText) with a cursor, a selection and composing text, so what a mod asks
// the keyboard gets the answer the real keyboard gives:
//   kb.textAfter(), kb.selected(), kb.cursor(), kb.setSelection(), kb.setComposing(), kb.replaceAll() and the arrow, home, end and
//   select-all keys work; tap the text to put the cursor there, long-press a word to select it; the "selection" and "word" events
//   fire; kb.clipboard() reads a clip history that follows the system clipboard (and fires the "clipboard" event); kb.suggestions()
//   shows its row and a tap runs the mod's pick handler; kb.vibrate(ms) vibrates for that long; the space bar swipe follows the
//   keyboard's setting (cursor or language).
// ============================================================================

/** The keyboard's actions with the mod hooks the keyboard service runs (press, key, space, enter, backspace, buttons, panels, picks). */
internal class PocketActions(
    state: KeyboardState,
    context: Context,
    view: View,
    settings: () -> KeyboardSettings,
    edit: ((String) -> String) -> Unit,
    private val bridge: PocketBridge,
    private val update: ((PkText) -> PkText) -> Unit
) : PreviewActions(state, context, view, settings, edit) {

    private val hapticView: View = view
    private val keyboardSettings: () -> KeyboardSettings = settings

    override fun keyDown(key: KeyModel) {
        super.keyDown(key)
        if (ScriptHost.has("press")) {
            ScriptHost.emit("press", mapOf("label" to KeyboardGeometry.nameOf(key), "type" to key.type.name.lowercase()))
        }
    }

    override fun commitKey(key: KeyModel, text: String) {
        when (key.type) {
            KeyType.CHARACTER -> {
                key.action?.let { a ->
                    if (a.startsWith(FullLayouts.BUILTIN)) return
                    if (ScriptHost.runCommand(a)) return
                }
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

    /** The space bar swipe does what the keyboard's setting says: move the cursor or change the language. */
    override fun swipeSpace(direction: Int) {
        when (keyboardSettings().spaceSwipe) {
            "LANGUAGE", "BOTH" -> bridge.cycleLanguage(direction)
            "CURSOR" -> update { it.moveBy(direction) }
        }
    }

    /** A tap on a suggestion: the mod's own pick handler if it showed the row with one, else the word replaces the word before the cursor. */
    override fun pickSuggestion(chip: SuggestionChipModel) {
        val word = chip.commitWord
        if (word.isEmpty()) return
        val pick = bridge.pick
        if (pick != null && state.suggestions === bridge.pickRow) {
            HapticsEngine.keyPress(context, hapticView, keyboardSettings(), false)
            val at = state.suggestions.indexOf(chip)
            pick(word, listOf(1, 0, 2).getOrElse(at) { at })
            return
        }
        if (ScriptHost.has("pick") && ScriptHost.cancelled("pick", mapOf("word" to word))) return
        HapticsEngine.keyPress(context, hapticView, keyboardSettings(), false)
        update { f ->
            val partial = PkWords.trailing(f.before)
            f.edit { b -> b.dropLast(partial.length) + word + " " }
        }
    }

    override fun removeClip(text: String) {
        state.clipboard.remove(text)
        state.pinnedClips.remove(text)
    }

    override fun togglePinClip(text: String) {
        if (state.pinnedClips.remove(text)) {
            state.clipboard.add(0, text)
        } else {
            state.clipboard.remove(text)
            state.pinnedClips.add(0, text)
        }
    }

    override fun clearClipboard() {
        state.clipboard.clear()
    }
}

/** What happens in mods when the text or the cursor of the preview changes: the same events the keyboard service sends. */
internal object PocketKeyEvents {
    fun afterEdit(old: PkText, new: PkText) {
        if ((old.start != new.start || old.end != new.end) && ScriptHost.has("selection")) {
            ScriptHost.emit("selection", mapOf("start" to new.start, "end" to new.end))
        }
        // one character typed after a word: the word is done (what the keyboard reports as "word")
        if (new.selected.isEmpty() && new.composingLen == 0 && new.before.length == old.before.length + 1 && new.before.startsWith(old.before)) {
            val typed = new.before.last()
            if (!typed.isLetterOrDigit() && typed != '\'' && ScriptHost.has("word")) {
                val word = PkWords.trailing(old.before)
                if (word.isNotEmpty()) {
                    val previous = PkWords.trailing(old.before.dropLast(word.length).trimEnd())
                    ScriptHost.emit("word", mapOf("word" to word, "previous" to previous))
                }
            }
        }
    }
}

/**
 * What a mod can ask of the keyboard, answered against the preview's text field ([get] reads it, [update] changes it).
 * The answers follow KeyboardService, the real bridge.
 */
internal class PocketBridge(
    private val context: Context,
    private val view: View,
    private val state: KeyboardState,
    private val settings: () -> KeyboardSettings,
    private val get: () -> PkText,
    private val update: ((PkText) -> PkText) -> Unit
) : ScriptBridge {

    var status by mutableStateOf("")
    /** Things the real keyboard would do that the preview only tells you about (hide, editor action, keys it cannot send). */
    var notice by mutableStateOf("")

    /** The row a mod showed with its own pick handler, and that handler. */
    var pick: ((String, Int) -> Unit)? = null
        private set
    var pickRow: List<SuggestionChipModel>? = null
        private set

    override fun scriptCommit(text: String) { update { it.commit(text) } }
    override fun scriptDelete(before: Int, after: Int) { update { it.deleteSurrounding(before, after) } }
    override fun scriptTextBefore(n: Int): String = get().before.takeLast(n.coerceAtLeast(0))
    override fun scriptTextAfter(n: Int): String = get().after.take(n.coerceAtLeast(0))
    override fun scriptSelected(): String = get().selected
    override fun scriptSetSelection(start: Int, end: Int) { update { it.select(start, end) } }
    override fun scriptCursor(): List<Int> = get().let { listOf(it.start, it.end) }
    override fun scriptAllText(): String = get().all
    override fun scriptReplaceSelection(text: String) { update { it.commit(text) } }
    override fun scriptReplaceAll(text: String) { update { it.replaceAll(text) } }
    override fun scriptSetComposing(text: String) { update { it.compose(text) } }
    override fun scriptFinishComposing() { update { it.finishComposing() } }

    override fun scriptKey(name: String) {
        when (name) {
            "enter" -> update { it.commit("\n") }
            "space" -> update { it.commit(" ") }
            "tab" -> update { it.commit("\t") }
            "backspace", "delete" -> update { it.backspace() }
            "delete_word" -> update { it.deleteWord() }
            "left" -> update { it.moveBy(-1) }
            "right" -> update { it.moveBy(1) }
            "up" -> update { it.moveLine(-1) }
            "down" -> update { it.moveLine(1) }
            "home" -> update { it.home() }
            "end" -> update { it.end() }
            "select_all" -> update { it.select(0, it.all.length) }
            "copy" -> copySelection()
            "cut" -> {
                copySelection()
                update { it.commit("") }
            }
            "paste" -> {
                val t = systemClip()
                if (t.isNotEmpty()) update { it.commit(t) }
            }
            "shift" -> state.shift = if (state.shift == ShiftState.OFF) ShiftState.SINGLE else ShiftState.OFF
            "language", "globe" -> cycleLanguage(1)
            else -> {}
        }
    }

    override fun scriptSendKey(code: Int, meta: Int) {
        val ctrl = (meta and (KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_CTRL_RIGHT_ON)) != 0
        when {
            ctrl && code == KeyEvent.KEYCODE_A -> scriptKey("select_all")
            ctrl && code == KeyEvent.KEYCODE_C -> scriptKey("copy")
            ctrl && code == KeyEvent.KEYCODE_X -> scriptKey("cut")
            ctrl && code == KeyEvent.KEYCODE_V -> scriptKey("paste")
            code == KeyEvent.KEYCODE_DEL -> scriptKey("backspace")
            code == KeyEvent.KEYCODE_FORWARD_DEL -> update { it.deleteForward() }
            code == KeyEvent.KEYCODE_ENTER -> scriptKey("enter")
            code == KeyEvent.KEYCODE_TAB -> scriptKey("tab")
            code == KeyEvent.KEYCODE_SPACE -> scriptKey("space")
            code == KeyEvent.KEYCODE_DPAD_LEFT -> scriptKey("left")
            code == KeyEvent.KEYCODE_DPAD_RIGHT -> scriptKey("right")
            code == KeyEvent.KEYCODE_DPAD_UP -> scriptKey("up")
            code == KeyEvent.KEYCODE_DPAD_DOWN -> scriptKey("down")
            code == KeyEvent.KEYCODE_MOVE_HOME -> scriptKey("home")
            code == KeyEvent.KEYCODE_MOVE_END -> scriptKey("end")
            else -> notice = uiL(
                "kb.sendKey($code): the preview does not run this key.",
                "kb.sendKey($code): просмотр не выполняет эту клавишу."
            )
        }
    }

    override fun scriptEditorAction(name: String) {
        notice = uiL("Editor action \"$name\": the real field would run it here.", "Действие поля «$name»: настоящее поле выполнило бы его здесь.")
    }

    override fun scriptLanguage(): String = state.language.id

    override fun scriptSetLanguage(id: String): Boolean {
        val l = Languages.enabled(settings()).firstOrNull { it.id == id } ?: return false
        state.language = l
        return true
    }

    /** The next (or, for a negative [direction], the previous) language of the enabled ones. */
    fun cycleLanguage(direction: Int) {
        val all = Languages.enabled(settings())
        if (all.size < 2) return
        val at = all.indexOfFirst { it.id == state.language.id }.coerceAtLeast(0)
        val step = if (direction < 0) -1 else 1
        state.language = all[((at + step) % all.size + all.size) % all.size]
    }

    override fun scriptShift(): String = when (state.shift) {
        ShiftState.OFF -> "off"
        ShiftState.SINGLE -> "single"
        ShiftState.CAPS_LOCK -> "caps"
    }

    override fun scriptSetShift(state: String) {
        this.state.shift = when (state.lowercase()) {
            "single", "on" -> ShiftState.SINGLE
            "caps", "lock" -> ShiftState.CAPS_LOCK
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

    override fun scriptVibrate(ms: Int) {
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= 31) (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            else @Suppress("DEPRECATION") (context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
            vib.vibrate(VibrationEffect.createOneShot(ms.coerceIn(1, 5000).toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    /** The clip history of the preview: it follows the system clipboard while PocketKey is open, pinned clips first, like the keyboard. */
    override fun scriptClipboard(): List<String> =
        (state.pinnedClips + state.clipboard).distinct().filter { !ClipImages.isImage(it) && !LongTexts.isLong(it) }

    override fun scriptCopy(text: String) {
        runCatching {
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("PocketKey", text))
        }
    }

    private fun systemClip(): String = runCatching {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
    }.getOrDefault("")

    private fun copySelection() {
        val s = get().selected
        if (s.isNotEmpty()) scriptCopy(s)
    }

    /** Three chips, the best one in the middle, like the keyboard's own row. */
    override fun scriptSuggestions(words: List<String>, pick: ((String, Int) -> Unit)?) {
        val w = words.filter { it.isNotBlank() }
        val row = listOf(
            w.getOrNull(1)?.let { SuggestionChipModel(it, it, isKeepExact = true) } ?: SuggestionChipModel.EMPTY,
            w.getOrNull(0)?.let { SuggestionChipModel(it, it, isPrimary = true, isKeepExact = true) } ?: SuggestionChipModel.EMPTY.copy(isPrimary = true),
            w.getOrNull(2)?.let { SuggestionChipModel(it, it, isKeepExact = true) } ?: SuggestionChipModel.EMPTY
        )
        state.suggestions = row
        this.pick = pick
        pickRow = if (pick != null) row else null
    }

    override fun scriptHide() {
        notice = uiL("kb.hide() was called. The real keyboard closes here.", "Вызван kb.hide(). Настоящая клавиатура закрылась бы здесь.")
    }
}

/**
 * The real keyboard with the mods running, and a box above it that takes what is typed. [middle] sits between the box and the keys
 * (PocketKey puts the console there). [reloadTick] goes up each time Run put a new script in, so the mod gets its `show` event again.
 * [compact] is the small version for the Tweak tab: no sample, select-all or cursor line.
 */
@Composable
internal fun PocketKeyLivePreview(modifier: Modifier = Modifier, reloadTick: Int = 0, compact: Boolean = false, middle: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val view = LocalView.current
    val prefs by KeyboardPrefs.observe()
    var field by remember { mutableStateOf(PkText()) }
    val state = remember {
        KeyboardState().also {
            Languages.applyUserLayouts(prefs.langLayouts)
            it.language = Languages.enabled(prefs).first()
            it.glideAllowed = false
            it.fieldEmpty = true
        }
    }
    val latest = rememberUpdatedState(prefs)
    val holder = remember { arrayOfNulls<PocketBridge>(1) }

    // every change of the text goes through here: the row of suggestions a mod showed without its own pick handler goes away when the
    // text changes (as on the keyboard), and the mods hear about the new cursor and finished words
    val update = remember<((PkText) -> PkText) -> Unit>(state) {
        { change ->
            val old = field
            val new = change(old).limit(8000)
            if (new != old) {
                field = new
                state.fieldEmpty = new.isEmpty
                val b = holder[0]
                if (b == null || b.pickRow == null || state.suggestions !== b.pickRow) state.suggestions = SuggestionChipModel.EMPTY_ROW
                PocketKeyEvents.afterEdit(old, new)
            }
        }
    }
    val bridge = remember(state) {
        PocketBridge(context, view, state, { latest.value }, { field }, update).also { holder[0] = it }
    }
    val actions = remember(state) {
        PocketActions(state, context, view, { latest.value }, { change -> update { it.edit(change) } }, bridge, update)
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

    // the clip history follows the system clipboard while the preview is open, and mods hear a new copy as the "clipboard" event
    DisposableEffect(state) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val listener = ClipboardManager.OnPrimaryClipChangedListener {
            val t = runCatching { cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim() }.getOrNull()
            if (!t.isNullOrEmpty()) {
                state.clipboard.remove(t)
                state.clipboard.add(0, t)
                while (state.clipboard.size > 30) state.clipboard.removeAt(state.clipboard.size - 1)
                if (ScriptHost.has("clipboard")) ScriptHost.emit("clipboard", t)
            }
        }
        cm?.addPrimaryClipChangedListener(listener)
        onDispose { cm?.removePrimaryClipChangedListener(listener) }
    }
    LaunchedEffect(state) {
        // what is on the clipboard now is the first clip (Android only lets the app in front read it, so this waits for the window)
        delay(400L)
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val t = runCatching { cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim() }.getOrNull()
        if (!t.isNullOrEmpty() && state.clipboard.isEmpty()) state.clipboard.add(t)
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
    LaunchedEffect(bridge.notice) {
        if (bridge.notice.isNotEmpty()) {
            delay(5000L)
            bridge.notice = ""
        }
    }

    Column(modifier) {
        PkvFieldBox(
            field = field, status = bridge.status, notice = bridge.notice, compact = compact,
            onCursor = { offset -> update { it.select(offset, offset) } },
            onWord = { offset -> update { f -> f.wordRange(offset)?.let { r -> f.select(r.first, r.second) } ?: f } },
            onClear = {
                update { PkText() }
                bridge.notice = ""
            },
            onSample = { update { PkText.sample() } },
            onSelectAll = { update { f -> f.select(0, f.all.length) } },
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)
        )
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { middle() }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth()) {
            KeyboardRoot(state, actions, voice, onBackground = { _, _ -> })
        }
    }
}

/** The text box of the preview: the text with a blinking cursor and a highlighted selection. Tap to put the cursor, long-press to select a word. */
@Composable
private fun PkvFieldBox(
    field: PkText,
    status: String,
    notice: String,
    compact: Boolean,
    onCursor: (Int) -> Unit,
    onWord: (Int) -> Unit,
    onClear: () -> Unit,
    onSample: () -> Unit,
    onSelectAll: () -> Unit,
    modifier: Modifier
) {
    val cs = MaterialTheme.colorScheme
    val text = field.all
    val hint = uiL(
        "Type here. This is your real keyboard with the mod running.",
        "Печатайте здесь. Это настоящая клавиатура с запущенным модом."
    )
    val shown = if (text.isEmpty()) hint else text
    val accent = cs.primary
    val annotated = remember(field, shown, accent) {
        buildAnnotatedString {
            append(shown)
            if (text.isNotEmpty()) {
                if (field.selected.isNotEmpty()) addStyle(SpanStyle(background = accent.copy(alpha = 0.3f)), field.start, field.end)
                val c = field.composingLen.coerceIn(0, field.before.length)
                if (c > 0) addStyle(SpanStyle(textDecoration = TextDecoration.Underline), field.start - c, field.start)
            }
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val onTap by rememberUpdatedState(onCursor)
    val onLong by rememberUpdatedState(onWord)
    // 12.2.0 beta 18: the caret blinks twice a second by a switch; the old animation asked for a new frame 60 times a second
    var caretOn by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(530L)
            caretOn = !caretOn
        }
    }
    Surface(modifier, shape = RoundedCornerShape(32.dp), color = cs.surfaceContainerHigh) {
        Box(Modifier.padding(if (compact) 14.dp else 20.dp)) {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(end = 36.dp)) {
                    Text(
                        annotated,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (text.isEmpty()) cs.onSurfaceVariant else cs.onSurface,
                        onTextLayout = { layout = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .drawBehind {
                                val l = layout
                                if (l != null && field.selected.isEmpty() && caretOn) {
                                    val at = (if (text.isEmpty()) 0 else field.start).coerceIn(0, shown.length)
                                    val r = l.getCursorRect(at)
                                    drawRect(accent, topLeft = Offset(r.left, r.top), size = Size(2.dp.toPx(), r.height))
                                }
                            }
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onTap = { p -> layout?.let { onTap(it.getOffsetForPosition(p)) } },
                                    onLongPress = { p -> layout?.let { onLong(it.getOffsetForPosition(p)) } }
                                )
                            }
                    )
                    if (status.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(status, style = MaterialTheme.typography.bodySmall, color = cs.primary)
                    }
                    if (notice.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(notice, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                }
                if (!compact) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        uiL("cursor ", "курсор ") + field.start +
                            (if (field.selected.isNotEmpty()) uiL(" · selected ", " · выделено ") + field.selected.length else "") +
                            " · " + text.length + uiL(" chars", " симв."),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = cs.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PkvChip(uiL("Sample text", "Пример текста"), onSample)
                        PkvChip(uiL("Select all", "Выделить всё"), onSelectAll)
                    }
                }
            }
            if (text.isNotEmpty()) {
                IconButton(onClick = onClear, modifier = Modifier.align(Alignment.TopEnd)) { Icon(Icons.Rounded.Close, null) }
            }
        }
    }
}

@Composable
private fun PkvChip(label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(cs.secondaryContainer).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = cs.onSecondaryContainer)
    }
}
