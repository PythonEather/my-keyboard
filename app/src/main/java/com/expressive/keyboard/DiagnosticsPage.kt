package com.expressive.keyboard

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

// ============================================================================
// «Diagnostics and beta» (12.0.0 beta): numbers for every performance change, safe mode, the update check, the new typing tools,
// the key accuracy table, the list of changed settings and the contrast of the theme. Everything here is local: nothing is sent
// anywhere, and nothing in a report is text that was typed.
// ============================================================================

/** A toggle for a beta setting: its own preference file (BetaPrefs), so the big settings object does not grow. */
@Composable
private fun BetaToggle(icon: ImageVector, title: String, subtitle: String?, key: String, def: Boolean, onChanged: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(BetaPrefs.prefs(context).getBoolean(key, def)) }
    ToggleItem(icon, title, subtitle, on) {
        on = it
        BetaPrefs.setBool(context, key, it)
        onChanged(it)
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    GroupItem {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr(label), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun f1(v: Double) = String.format(Locale.US, "%.1f", v)

@Composable
internal fun DiagnosticsPage(settings: KeyboardSettings) {
    val context = LocalContext.current
    BetaPrefs.init(context)
    var tick by remember { mutableIntStateOf(0) }
    val s = remember(tick) { Diag.snapshot() }
    var cardMode by remember { mutableStateOf(BetaPrefs.prefs(context).getString(BetaPrefs.CARD_TINT, "mix") ?: "mix") }
    var cardPicker by remember { mutableStateOf(false) }

    // 12.0.0 beta 2: the Share button stays at the bottom while the page scrolls
    PinnedBar(SettingsPage.DIAGNOSTICS) {
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Button(onClick = { Diag.share(context) }, modifier = Modifier.fillMaxWidth().height(56.dp), shape = CircleShape) {
                Icon(Icons.Rounded.Share, null)
                Spacer(Modifier.width(12.dp))
                Text(tr("Share report"), fontWeight = FontWeight.Bold)
            }
        }
    }

    InfoCard(
        Icons.Rounded.Info,
        "Beta test tools. Timings are off until you turn them on. Nothing leaves your phone, and a report never holds anything you typed."
    )

    // ---- the switch and the four numbers you look at first
    SettingsSection(null) {
        BetaToggle(
            Icons.Rounded.Speed, "Collect timings", "Key, frame and suggestion times",
            BetaPrefs.DIAG_SAMPLING, false
        ) { if (!it) Diag.windowHidden(); tick++ }
    }
    val sampling = BetaPrefs.diagSampling
    StatGrid(
        listOf(
            StatSpec(Icons.Rounded.Timer, "Start", if (s.coldStartMs >= 0) f1(s.coldStartMs / 1000.0) else "not yet", if (s.coldStartMs >= 0) "s" else null),
            StatSpec(
                Icons.Rounded.Keyboard, "Key handling",
                if (s.keyHandlerUs.count > 0) f1(s.keyHandlerUs.avg / 1000.0) else if (sampling) "no data" else "off",
                if (s.keyHandlerUs.count > 0) "ms" else null
            ),
            StatSpec(Icons.Rounded.Memory, "Memory", "${s.pssMb}", "MB"),
            StatSpec(Icons.Rounded.Layers, "Heap", "${s.heapUsedMb}", "/ ${s.heapMaxMb} MB")
        )
    )

    // ---- safe mode and update health
    SettingsSection("Safe mode and updates") {
        BetaToggle(
            Icons.Rounded.Security, "Safe mode",
            "If the keyboard fails to start twice in a row it starts without your plugins; after four failures the settings go back to defaults (a copy is kept)",
            BetaPrefs.SAFE_MODE, true
        )
        DiagRow("Safe mode now", SafeMode.describe(context))
        if (SafeMode.hasSettingsCopy(context)) {
            ActionItem(Icons.Rounded.Restore, "Put back the settings from before the reset", "Your settings as they were before safe mode reset them", onClick = {
                val ok = SafeMode.restoreSettingsCopy(context)
                Toast.makeText(context, tr(if (ok) "Settings put back" else "Could not put the settings back"), Toast.LENGTH_SHORT).show()
                tick++
            })
        }
        BetaToggle(
            Icons.Rounded.Check, "Check after an update",
            "After an update the app checks that settings, plugins and dictionaries load, and keeps a copy of the settings from before it",
            BetaPrefs.HEALTH_CHECK, true
        )
        val report = remember(tick) { UpdateHealth.lastReport(context) }
        if (report != null) DiagRow("Last check", if (UpdateHealth.problems(context) == 0) "all fine" else "${UpdateHealth.problems(context)} problem(s)")
        if (report != null) InfoCard(Icons.Rounded.Info, report)
        if (UpdateHealth.hasBeforeUpdateCopy(context) && UpdateHealth.problems(context) > 0) {
            ActionItem(Icons.Rounded.Restore, "Put back the settings from before the update", null, onClick = {
                val ok = UpdateHealth.restoreBeforeUpdate(context)
                Toast.makeText(context, tr(if (ok) "Settings put back" else "Could not put the settings back"), Toast.LENGTH_SHORT).show()
                tick++
            })
        }
        BetaToggle(
            Icons.Rounded.Bolt, "Get beta updates",
            "Off: only final releases are offered. On: test versions like 12.0.0beta too. If you are on a beta you always see the final one",
            BetaPrefs.BETA_UPDATES, false
        )
        BetaToggle(
            Icons.Rounded.Palette, "New settings look",
            "Expressive Material 3 layout (tinted section cards, jump bar, bouncy tiles, sliders with minus and plus) on every page except the main menu and About. Applies when you open a page. Off: the look of beta 1",
            BetaPrefs.NEW_LOOK, true
        )
        ChoiceItem(
            Icons.Rounded.ColorLens, "Section card colour",
            "The tint of the big card behind each group of settings. Mixed gives every section its own tone. Applies when you open a page",
            listOf(
                "mix" to "Mixed", "primary" to "Accent", "secondary" to "Soft",
                "tertiary" to "Warm", "neutral" to "Neutral", "custom" to "My colour"
            ),
            cardMode
        ) {
            cardMode = it
            BetaPrefs.setString(context, BetaPrefs.CARD_TINT, it)
            if (it == "custom") cardPicker = true
        }
        if (cardMode == "custom") ActionItem(Icons.Rounded.Palette, "Pick the card colour", null, onClick = { cardPicker = true })
    }
    if (cardPicker) ColorPickerDialog(
        "Section card colour", BetaPrefs.prefs(context).getInt(BetaPrefs.CARD_COLOR, 0xFFFFE08A.toInt()),
        allowAuto = false, onDismiss = { cardPicker = false }
    ) { c ->
        BetaPrefs.setInt(context, BetaPrefs.CARD_COLOR, c)
        cardPicker = false
    }

    // ---- 12.0.0 beta 4: the app icon
    SettingsSection("App icon") {
        AppIconPicker()
    }

    // ---- all the numbers
    SettingsSection("All numbers", collapsible = true) {
        DiagRow("Cold start", if (s.coldStartMs >= 0) "${s.coldStartMs} ms" else "not measured yet")
        DiagRow("Service start", if (s.serviceStartMs >= 0) "${s.serviceStartMs} ms" else "not measured yet")
        if (s.keyHandlerUs.count > 0) DiagRow("Key handling (average)", "${f1(s.keyHandlerUs.avg / 1000.0)} ms")
        if (s.suggestionUs.count > 0) DiagRow("Suggestions (average)", "${f1(s.suggestionUs.avg / 1000.0)} ms")
        if (s.keyToFrameMs.count > 0) DiagRow("Press to next frame (95%)", "${s.keyToFrameMs.p95} ms")
        if (s.frameMs.count > 0) DiagRow("Slow frames (over 32 ms)", "${f1(s.slowFramePercent)}%")
        DiagRow("Memory (heap / PSS)", "${s.heapUsedMb} / ${s.pssMb} MB")
        DiagRow("Background picture", if (PhotoBudget.lastBytes > 0) "${PhotoBudget.lastBytes shr 10} KB" else "none loaded")
        if (s.idleLeaks.isNotEmpty()) DiagRow("Running while hidden", s.idleLeaks.entries.joinToString { "${it.key} x${it.value}" })
        ActionItem(Icons.Rounded.Refresh, "Refresh numbers", null, onClick = { tick++ })
        ActionItem(Icons.Rounded.RestartAlt, "Reset timings", "Starts the counts again from zero", onClick = { Diag.reset(); tick++ })
    }

    // ---- language packs
    SettingsSection("Language packs", collapsible = true) {
        val enabled = remember(tick, settings.languages) { runCatching { Languages.enabled(settings) }.getOrDefault(emptyList()) }
        val loaded = remember(tick) { WordPredictorEngine.loadedCodes() }
        DiagRow("Dictionaries in memory", if (loaded.isEmpty()) "none" else loaded.joinToString(" ") + "  (at most 3)")
        for (l in enabled) {
            val code = l.dict
            val state = when {
                code == null -> "no dictionary"
                Dictionaries.bundled(context, code) -> "built in"
                Dictionaries.isInstalled(context, code) -> "downloaded"
                else -> "not downloaded"
            }
            DiagRow(l.title, state)
        }
        ActionItem(
            Icons.Rounded.Memory, "Free the dictionaries of other languages",
            "Dictionaries of languages you did not enable leave memory now; they load again if you ever switch to them",
            onClick = {
                WordPredictorEngine.trimMemory((enabled.map { it.dict ?: it.id }).toSet())
                tick++
            }
        )
    }

    // ---- slow frames
    SettingsSection("Slow-frame log", collapsible = true) {
        BetaToggle(
            Icons.Rounded.Timer, "Keep a local log of slow frames",
            "Time, length and the open panel. Needs Collect timings. Stays on this phone, capped at 64 KB",
            BetaPrefs.SLOW_FRAME_LOG, false
        )
        var ms by remember { mutableFloatStateOf(BetaPrefs.slowFrameMs.toFloat()) }
        SliderItem(
            Icons.Rounded.Tune, "A frame is slow from", ms, 17f..120f, { "${it.roundToInt()} ms" },
            onCommit = { ms = it; BetaPrefs.setInt(context, BetaPrefs.SLOW_FRAME_MS, it.roundToInt()) }
        )
        ActionItem(Icons.Rounded.DeleteOutline, "Delete the slow-frame log", null, onClick = {
            SlowFrameLog.clear(context)
            Toast.makeText(context, tr("Deleted"), Toast.LENGTH_SHORT).show()
        })
        BetaToggle(
            Icons.Rounded.BatterySaver, "Write to disk later",
            "Learned words, the log and the accuracy table wait until the keyboard is hidden or the phone is charging",
            BetaPrefs.DEFER_WORK, true
        )
    }

    // ---- typing tools
    SettingsSection("Pasting and typing") {
        BetaToggle(Icons.Rounded.Link, "Clean links when pasting", "Removes utm_*, fbclid, gclid and similar. Search words, video ids and page numbers are never touched", BetaPrefs.LINK_CLEANER, true)
        BetaToggle(Icons.Rounded.ContentPaste, "Paste as plain text", "Drops invisible characters (zero-width spaces, soft hyphens) and turns no-break spaces into spaces", BetaPrefs.PLAIN_PASTE, false)
        BetaToggle(Icons.Rounded.Calculate, "Unit converter in the suggestion strip", "Type 5 km in miles and the answer appears next to the calculator's. Works offline; money is not converted", BetaPrefs.UNIT_CONVERT, true)
        BetaToggle(Icons.Rounded.Lock, "One-time codes leave the clipboard", "SMS and e-mail codes are removed from the clipboard history after the time below", BetaPrefs.CODE_EXPIRY, true)
        var sec by remember { mutableFloatStateOf(BetaPrefs.codeExpirySec.toFloat()) }
        SliderItem(
            Icons.Rounded.Timer, "Remove codes after", sec, 30f..900f, { "${it.roundToInt()} s" },
            onCommit = { sec = it; BetaPrefs.setInt(context, BetaPrefs.CODE_EXPIRY_SEC, it.roundToInt()) }
        )
        BetaToggle(Icons.Rounded.Spellcheck, "Quotation marks of the language", "\" becomes « » in Russian, “ ” in English, „ “ in German. The apostrophe stays", BetaPrefs.SMART_QUOTES, false)
        BetaToggle(Icons.Rounded.Spellcheck, "Russian dash", "A hyphen between two words becomes a dash when you press space (Russian, Ukrainian, Belarusian)", BetaPrefs.RU_DASH, false)
        BetaToggle(Icons.Rounded.Translate, "Switch layout to the script in the field", "When a field already holds text in another writing system, the layout changes to the enabled language that writes it", BetaPrefs.AUTO_SCRIPT, false)
    }

    // ---- key accuracy
    var heat by remember { mutableIntStateOf(0) }
    SettingsSection("Key accuracy", collapsible = true) {
        BetaToggle(
            Icons.Rounded.TouchApp, "Count missed keys",
            "Counts how often each key is pressed, erased at once and where the finger lands. Never the text or the order of keys; not in password fields or incognito",
            BetaPrefs.KEY_HEATMAP, false
        ) { heat++ }
        LaunchedEffect(heat) { withContext(Dispatchers.IO) { KeyAccuracyStore.ensureLoaded(context) } }
        val rows = remember(heat, tick) { KeyAccuracyStore.data.rows(20).take(8) }
        if (rows.isEmpty()) DiagRow("Most missed keys", "not enough presses yet")
        for (r in rows) DiagRow(
            r.key.uppercase() + "  (" + r.presses + ")",
            "${(r.missRate * 100).roundToInt()}% erased · lands ${KeyAccuracy.direction(r.meanDx, r.meanDy)}"
        )
        ActionItem(Icons.Rounded.DeleteOutline, "Delete the accuracy table", null, onClick = { KeyAccuracyStore.reset(context); heat++ })
    }

    // ---- theme contrast
    SettingsSection("Theme contrast", collapsible = true) {
        val palette = rememberKeyPalette(settings)
        val keyBg = ContrastGuard.over(palette.letter.toArgb(), palette.letter.alpha, palette.background.toArgb())
        val letters = ContrastGuard.ratio(palette.onLetter.toArgb(), keyBg)
        val funcBg = ContrastGuard.over(palette.func.toArgb(), palette.func.alpha, palette.background.toArgb())
        val funcs = ContrastGuard.ratio(palette.onFunc.toArgb(), funcBg)
        fun label(r: Double) = f1(r) + ":1 " + when (ContrastGuard.grade(r)) {
            ContrastGuard.Grade.GOOD -> "good"
            ContrastGuard.Grade.OK -> "readable"
            ContrastGuard.Grade.LOW -> "hard to read"
        }
        DiagRow("Letters on keys", label(letters))
        DiagRow("Text on function keys", label(funcs))
        val photo by produceState<Int?>(null, settings.bgImageVersion) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val f = File(context.filesDir, KeyboardPrefs.BG_IMAGE_FILENAME)
                    if (!f.exists()) null else {
                        val o = android.graphics.BitmapFactory.Options().apply { inSampleSize = 16 }
                        android.graphics.BitmapFactory.decodeFile(f.absolutePath, o)?.let { bmp ->
                            val small = android.graphics.Bitmap.createScaledBitmap(bmp, 16, 16, true)
                            val px = IntArray(256)
                            small.getPixels(px, 0, 16, 0, 0, 16, 16)
                            ContrastGuard.average(px)
                        }
                    }
                }.getOrNull()
            }
        }
        photo?.let { avg ->
            val best = ContrastGuard.bestLabel(avg)
            DiagRow("Background picture", "best letters: " + if (best == ContrastGuard.DARK_LABEL) "dark" else "light")
            if (ContrastGuard.grade(ContrastGuard.ratio(palette.onLetter.toArgb(), avg)) == ContrastGuard.Grade.LOW) {
                ActionItem(Icons.Rounded.Palette, "Use ${if (best == ContrastGuard.DARK_LABEL) "dark" else "light"} letters", "The letters are hard to read on this picture", onClick = {
                    KeyboardPrefs.edit(context) { putInt("color_key_text", best) }
                })
            }
        }
    }

    // ---- changed settings
    var changedTick by remember { mutableIntStateOf(0) }
    SettingsSection("Changed settings", collapsible = true) {
        val changed = remember(changedTick) {
            runCatching {
                SettingsDiff.changed(KeyboardPrefs.prefs(context).all, KeyboardPrefs.defaultValues(), setOf("float_key_height_dp"))
            }.getOrDefault(emptyList())
        }
        if (changed.isEmpty()) DiagRow("Different from default", "nothing")
        else {
            DiagRow("Different from default", "${changed.size}")
            for (c in changed.take(60)) {
                ActionItem(
                    Icons.Rounded.Restore, c.label,
                    if (c.secret) "set (hidden). Tap to remove" else "${c.value}, default ${c.default}. Tap to reset",
                    onClick = { KeyboardPrefs.edit(context) { remove(c.key) }; changedTick++ }
                )
            }
            if (changed.size > 60) InfoCard(Icons.Rounded.Info, "The first 60 are shown.")
        }
    }
}
