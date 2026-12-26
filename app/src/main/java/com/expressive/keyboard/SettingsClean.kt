package com.expressive.keyboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

/** True on the settings pages that use the simple layout. */
internal val LocalCleanSettings = compositionLocalOf { false }

/** Easier names for hard words. Keys are the English text on screen, so other languages are not touched. */
internal val PLAIN_WORDS = mapOf(
    "Press shockwave" to "Ripple on key press",
    "Tilt parallax" to "Keys move when you tilt",
    "Ambient glow" to "Soft background glow",
    "Keyboard scale (DPI)" to "Keyboard zoom",
    "Glide typing" to "Swipe typing",
    "Glide typing trail" to "Swipe trail",
    "Dynamic key zones" to "Smart touch areas",
    "Incognito" to "Private typing",
    "Snippets" to "Saved phrases",
    "Add a snippet" to "Add a phrase",
    "Copy all snippets" to "Copy all phrases",
    "Paste snippets from the clipboard" to "Import phrases from clipboard",
    "Your profiles" to "Your saved setups",
    "Share a profile" to "Share a setup",
    "GIPHY API key" to "GIPHY key",
    "Whole layout as text" to "All key places as text"
)

@Composable
internal fun plain(shown: String): String = if (LocalCleanSettings.current) PLAIN_WORDS[shown] ?: shown else shown
