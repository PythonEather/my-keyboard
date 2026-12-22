package com.expressive.keyboard

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key

/** Position of the Effects tab on Colours and background (see PageTabs). */
internal const val COLORS_EFFECTS_TAB = 3

/** Colours and background -> Effects: the old Extra effects page and the GIF settings. */
@Composable
internal fun EffectsTab(settings: KeyboardSettings) {
    BetaHero(uiL("Effects", "Эффекты"), uiL("Glow, waves, tilt and GIFs", "Свечение, волны, наклон и GIF"), Icons.Rounded.AutoAwesome)
    ExtrasPage(settings)
    GifSection(settings)
}

/** The springy card on top of the two new Clipboard tabs. */
@Composable
internal fun ClipboardTabHero(tab: Int) {
    if (tab == 1) key(1) { BetaHero("Snippets", uiL("Short word in, whole text out", "Короткое слово — целый текст"), Icons.Rounded.Bolt) }
    if (tab == 2) key(2) { BetaHero(uiL("Paste & type", "Вставка и ввод"), uiL("Clean links, convert units, fix marks", "Чистые ссылки, единицы, кавычки"), Icons.Rounded.ContentPaste) }
}
