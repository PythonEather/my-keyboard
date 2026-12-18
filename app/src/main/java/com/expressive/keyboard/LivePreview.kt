package com.expressive.keyboard

import android.content.Context
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ============================================================================
// 12.1.0 beta 81: a keyboard in Settings that really types. It is the keyboard's own key grid (KeyArea, the same layout, key
// shapes, hints, sizes, colours, vibration and sound as the real keyboard), typing into a small text box above it. It stands in for
// the drawn picture on the pages that dock a preview, behind a "Try typing" switch, so the picture stays the default.
// What it does not have: suggestions, glide typing, emoji and the other panels, plugin themes (a plugin theme keeps its own preview).
// ============================================================================

/** The typed text of the preview, kept off the keyboard's own state. [edit] changes it. */
internal open class PreviewActions(
    protected val state: KeyboardState,
    protected val context: Context,
    private val view: View,
    private val settings: () -> KeyboardSettings,
    private val edit: ((String) -> String) -> Unit
) : KeyboardActions {

    private fun dropLastChar(s: String): String {
        if (s.isEmpty()) return s
        val n = if (s.length >= 2 && Character.isLowSurrogate(s.last())) 2 else 1
        return s.dropLast(n)
    }

    private fun dropLastWord(s: String): String {
        val trimmed = s.trimEnd()
        val cut = trimmed.lastIndexOf(' ')
        return if (cut < 0) "" else trimmed.substring(0, cut + 1)
    }

    override fun keyDown(key: KeyModel) {
        val special = key.type == KeyType.SPACE || key.type == KeyType.ENTER ||
            key.type == KeyType.BACKSPACE || key.type == KeyType.SHIFT
        HapticsEngine.keyPress(context, view, settings(), special, key.label.lowercase())
        if (settings().typingGlow && (key.type == KeyType.CHARACTER || key.type == KeyType.SPACE ||
                key.type == KeyType.BACKSPACE || key.type == KeyType.ENTER)) TypingGlow.press()
    }

    override fun keyUp() = HapticsEngine.release(context, settings())
    override fun keyTick() {}

    override fun commitKey(key: KeyModel, text: String) {
        when (key.type) {
            KeyType.CHARACTER -> {
                val typed = if (state.shift != ShiftState.OFF && text.length == 1 && text[0].isLowerCase()) text.uppercase() else text
                edit { it + typed }
                if (state.shift == ShiftState.SINGLE) state.shift = ShiftState.OFF
            }
            KeyType.SPACE -> edit { it + " " }
            KeyType.ENTER -> edit { it + "\n" }
            KeyType.BACKSPACE -> if (text == DELETE_WORD) edit { dropLastWord(it) } else edit { dropLastChar(it) }
            KeyType.SHIFT -> state.shift = if (state.shift == ShiftState.OFF) ShiftState.SINGLE else ShiftState.OFF
            KeyType.MODE_SYMBOLS -> {
                state.symbolsPage = if (state.symbolsPage == 0) 1 else 0
                if (state.shift == ShiftState.SINGLE && state.symbolsPage != 0) state.shift = ShiftState.OFF
            }
            KeyType.SYMBOLS_PAGE -> state.symbolsPage = if (state.symbolsPage == 1) 2 else 1
            else -> {}
        }
    }

    override fun swipeSpace(direction: Int) {}
    override fun pickSuggestion(chip: SuggestionChipModel) {}
    override fun commitText(text: String) { edit { it + text } }
    override fun commitEmoji(emoji: String) { edit { it + emoji } }
    override fun deleteBackward() { edit { dropLastChar(it) } }
    override fun commitGif(gif: TenorGifResult) {}
    override fun headerMenu() {}
    override fun togglePanel(panel: ActivePanel) {}
    override fun toggleVoice() {}
    override fun openSettings() {}
    override fun openVoiceFallback() {}
    override fun hideKeyboard() {}
    override fun clearClipboard() {}
    override fun insertTranslation() {}
    override fun commitSymbol(text: String) { edit { it + text } }
    override fun runPluginAction(pluginId: String, index: Int) {}
    override fun replaceLast(old: String, new: String) {}
    override fun commitGlide(path: List<Offset>, keys: Map<Char, Offset>, keyWidth: Float, tapLetter: String?) {}
    override fun switchKeyboard() {}
    override fun runScriptButton(pluginId: String, id: String) {}
    override fun removeClip(text: String) {}
    override fun togglePinClip(text: String) {}
    override fun forgetSuggestion(word: String) {}
}

/** The real keys of the keyboard with your settings, typing into a small box. Reads the same settings as the keyboard, so every slider shows at once. */
@Composable
internal fun LiveKeyboardPreview(settings: KeyboardSettings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val view = LocalView.current
    val palette = rememberKeyPalette(settings)
    val shown = if (settings.floating) settings.copy(keyHeightDp = settings.floatKeyHeightDp) else settings
    val font = LocalKeyFont.current
    var typed by remember { mutableStateOf("") }
    val state = remember(settings.languages, settings.langLayouts) {
        KeyboardState().also {
            Languages.applyUserLayouts(settings.langLayouts)
            it.language = Languages.enabled(settings).first()
            it.glideAllowed = false
        }
    }
    val latest = rememberUpdatedState(shown)
    val actions = remember(state) {
        PreviewActions(state, context, view, { latest.value }) { change -> typed = change(typed).takeLast(400) }
    }
    val popup = remember { PopupController() }
    val glide = remember { GlideController() }
    val layer = remember { CoordsHolder() }
    val lang = remember(state.language, settings.langLayouts) {
        Languages.applyUserLayouts(settings.langLayouts)
        Languages.withUser(state.language)
    }
    // the same height rule as the keyboard: the letter layout sets it, the symbol rows share that space
    val letters = lang.rows.size + 1
    val numbers = settings.showNumberRow
    val fullSize = remember(settings.userLayouts, lang, settings.numberRowScale) {
        FullLayouts.size(settings.userLayoutMap[FullLayouts.id(KeyboardLayouts.userLayoutId(lang, 0))], settings.numberRowScale)
    }
    val rowWeight = if (fullSize != null) fullSize.first else letters + if (numbers) settings.numberRowScale else 0f
    val rowGaps = if (fullSize != null) fullSize.second - 1 else letters - if (numbers) 0 else 1
    val bodyHeight = (shown.keyHeightDp * rowWeight + settings.rowSpacingDp * rowGaps).dp

    val spec = rememberSpec(shown)
    val popupSpec = remember(shown.popupShapePreset, spec) {
        if (shown.popupShapePreset.isEmpty()) spec else WavySpec.of(ExpressiveShapePreset.fromId(shown.popupShapePreset))
    }
    // the same effect switches the keyboard sets
    DynamicShadowEffect(shown.dynamicShadow)
    PressHighlightEffect(shown.pressHighlight)
    KeyPushEffect(shown)
    ButtonWashEffect(shown)
    ShockwaveEffect(shown)
    TiltParallaxEffect(shown)
    // leaving the page stops the tilt sensor, unless the real keyboard is on screen and using it
    val imeUp by rememberUpdatedState(keyboardUp())
    DisposableEffect(Unit) {
        onDispose {
            KeyPush.reset()
            if (!imeUp) {
                DynShadow.set(false)
                DynShadow.setParallax(false)
                ScriptHost.refreshDevices()
            }
        }
    }

    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(palette.background).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(16.dp)).background(palette.func)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                if (typed.isEmpty()) uiL("Type here to test the keyboard", "Печатайте здесь, чтобы проверить клавиатуру") else typed,
                color = if (typed.isEmpty()) palette.onFunc.copy(alpha = 0.6f) else palette.onFunc,
                fontFamily = font, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        val widthShare = if (settings.floating) settings.floatWidth.coerceIn(0.3f, 1f) else 1f
        Box(Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(widthShare).onGloballyPositioned { layer.coords = it }) {
            AmbientGlowLayer(shown, palette)
            Box(Modifier.fillMaxWidth().padding(horizontal = shown.sidePaddingDp.dp).height(bodyHeight)) {
                KeyArea(state, lang, actions, shown, palette, font, popup, layer, glide)
            }
            ShockwaveLayer(shown.shockwave && shown.shockwaveRing, palette.accent)
            TypingGlowLayer(shown, palette.accent)
            PopupLayer(popup, palette, font, popupSpec.decor(shown), shown.animPopup, shown.animSpeed, shown.popupStyle)
        }
    }
}
