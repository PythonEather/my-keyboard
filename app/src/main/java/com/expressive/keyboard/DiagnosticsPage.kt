package com.expressive.keyboard

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

// ============================================================================
// «Diagnostics» (12.0.0): numbers for every performance change, language packs and the slow-frame log. The tools that began as
// beta features (safe mode, link cleaner, key accuracy, changed settings ...) are on its Health tab. Everything here is
// local: nothing is sent anywhere, and nothing in a report is text that was typed.
// ============================================================================

/** One switch of the "Performance (beta)" section. */
internal class PerfFlag(val icon: ImageVector, val title: String, val subtitle: String, val key: String, val def: Boolean)

/** Switches being tested. Empty from 12.1.0 beta 29 (all earlier ones became the default way); beta 31 added the first new one. Add a [PerfFlag] here for the next test; its getter in BetaPrefs reads the key. When the list is empty the section is hidden. */
internal val PERF_BETA_FLAGS: List<PerfFlag> = listOf()

/** A toggle for a beta setting: its own preference file (BetaPrefs), so the big settings object does not grow. */
@Composable
internal fun BetaToggle(icon: ImageVector, title: String, subtitle: String?, key: String, def: Boolean, onChanged: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(BetaPrefs.prefs(context).getBoolean(key, def)) }
    ToggleItem(icon, title, subtitle, on) {
        on = it
        BetaPrefs.setBool(context, key, it)
        onChanged(it)
    }
}

@Composable
internal fun DiagRow(label: String, value: String) {
    GroupItem {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr(label), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

internal fun f1(v: Double) = String.format(Locale.US, "%.1f", v)

/**
 * 12.2.0 beta 78: the page has tabs. CPU, GPU, Memory and Threads are live (see DiagLive.kt and LiveMonitor); Reports holds everything
 * the page had before. The Share button floats at the bottom right on every tab.
 */
@Composable
internal fun DiagnosticsPage(settings: KeyboardSettings) {
    val context = LocalContext.current
    var win by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("120") }

    // 12.0.0 beta 2: the Share button stays at the bottom while the page scrolls
    PinnedBar(SettingsPage.DIAGNOSTICS) {
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), contentAlignment = Alignment.CenterEnd) {
            Button(onClick = { Diag.share(context) }, modifier = Modifier.popIn(0).height(56.dp), shape = CircleShape) {
                Icon(Icons.Rounded.Share, null)
                Spacer(Modifier.width(12.dp))
                Text(tr("Share report"), fontWeight = FontWeight.Bold)
            }
        }
    }

    val tab = LocalPageTabs.current?.selected ?: DIAG_TAB_REPORTS
    if (tab == DIAG_TAB_HEALTH) {
        BetaHero(uiL("Health", "Здоровье"), uiL("Safe mode, parts, accuracy and your changes", "Безопасный режим, части, точность и ваши изменения"), Icons.Rounded.HealthAndSafety)
        SafeModeSection()
        PartsSection()
        KeyAccuracySection()
        ThemeContrastSection(settings)
        ChangedSettingsSection()
    } else if (tab != DIAG_TAB_REPORTS) {
        // the time window is shared by the live tabs
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (tab != DIAG_TAB_THREADS) WindowPicker(win) { win = it }
            when (tab) {
                DIAG_TAB_CPU -> LiveCpuTab(win)
                DIAG_TAB_GPU -> LiveGpuTab(win)
                DIAG_TAB_MEMORY -> LiveMemoryTab(win)
                else -> LiveThreadsTab(win)
            }
        }
    } else {
        DiagnosticsReports(settings)
    }
}

internal const val DIAG_TAB_REPORTS = 4
internal const val DIAG_TAB_HEALTH = 5

/** The old Diagnostics page: numbers, language packs, benchmarks, tests and logs. It is the Reports tab. */
@Composable
private fun DiagnosticsReports(settings: KeyboardSettings) {
    val context = LocalContext.current
    BetaPrefs.init(context)
    var tick by remember { mutableIntStateOf(0) }
    val s = remember(tick) { Diag.snapshot() }

    // 12.2.0 beta 78: which files the live tabs could read on this phone
    LiveProbeSection()

    InfoCard(
        Icons.Rounded.Info,
        "Numbers about how fast the keyboard is. Timings are off until you turn them on. Nothing leaves your phone, and a report never holds anything you typed."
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
            StatSpec(Icons.Rounded.Timer, "Keyboard ready", if (Diag.readyMs >= 0) "${Diag.readyMs}" else "not yet", if (Diag.readyMs >= 0) "ms" else null),
            StatSpec(
                Icons.Rounded.Keyboard, "Key handling",
                if (s.keyHandlerUs.count > 0) f1(s.keyHandlerUs.avg / 1000.0) else if (sampling) "no data" else "off",
                if (s.keyHandlerUs.count > 0) "ms" else null
            ),
            StatSpec(Icons.Rounded.Memory, "Memory", "${s.pssMb}", "MB"),
            StatSpec(Icons.Rounded.Layers, "Heap", "${s.heapUsedMb}", "/ ${s.heapMaxMb} MB")
        )
    )

    // ---- all the numbers
    SettingsSection("All numbers", collapsible = true) {
        DiagRow("Keyboard ready (after Android asked)", if (Diag.readyMs >= 0) "${Diag.readyMs} ms" else "not measured yet")
        DiagRow("Cold start (includes time before anyone asked)", if (s.coldStartMs >= 0) "${s.coldStartMs} ms" else "not measured yet")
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

    // ---- 12.1.0 alpha 15: repeatable tests whose numbers are saved and sent with the report
    // ---- 12.1.0 beta 82: the deep profile
    DeepProfileSection()

    BenchSection(onChanged = { tick++ })

    // ---- 12.2.0 beta 76: the path tracing test (rays per second on the CPU)
    PathTracingSection(onChanged = { tick++ })

    // ---- 12.1.0 beta 6: where plugins send data (addresses and amounts only)
    SecurityLedgerSection()

    // ---- 12.1.0 beta 1: the performance features of the alphas. All of them are on by default and now ARE the way the keyboard renders and runs;
    // each switch stays as a way back to the old path if a phone or a plugin needs it.
    // 12.1.0 beta 29: every performance switch became the default way. A new switch goes into PERF_BETA_FLAGS; the section shows only while the list is not empty.
    if (PERF_BETA_FLAGS.isNotEmpty()) {
        SettingsSection("Performance (beta)", collapsible = true) {
            for (f in PERF_BETA_FLAGS) BetaToggle(f.icon, f.title, f.subtitle, f.key, f.def)
        }
    }

    // ---- 12.1.0 beta 69: quality tiers
    SettingsSection("Graphics quality", collapsible = true) {
        var tier by remember { mutableStateOf(BetaPrefs.glTier) }
        ChoiceItem(
            Icons.Rounded.Speed, "Quality tier of 3D games",
            "Auto picks a tier from the phone's memory the first time, goes down one tier when the resolution is already at its lowest and frames are still too long, and tries one up after a long calm run. Low: 2 lights, up to 70% resolution, 30 fps, draw distance 100 m. Medium: 4 lights. High: 8 lights. Low and Medium also use the cheap sun shadow (from the next time a game screen opens). The report shows the tier now. Takes effect for a game when its screen opens",
            listOf("auto" to "Auto", "low" to "Low", "medium" to "Medium", "high" to "High"), tier,
            { tier = it; BetaPrefs.setString(context, BetaPrefs.GL_TIER, it) }
        )
        // 12.2.0 beta 36: PocketLight scenes only. Other 3D layers (shader effects, old plugins) keep their own scale and the governor.
        BetaToggle(
            Icons.Rounded.Speed, "Full resolution in PocketLight scenes (100%)",
            "Scenes made with kb.scene are always drawn at 100% resolution: the scale the game asked for counts as 1, and the resolution governor, the heat and the quality tier cannot lower it. Other 3D layers are not changed. Frames get longer on a weak phone, so use it to compare picture quality or to measure the real cost of full resolution. The report says when it is on",
            BetaPrefs.SCENE_FULL_RES, false
        )
        // 12.3.0 beta 61
        BetaToggle(
            Icons.Rounded.Speed, "Use more cores for 3D (test)",
            "PocketLight scenes work out the positions of moved objects on spare cores. The picture stays the same. It helps only when many objects move at once, and may help very little. Compare two reports, one with it on and one with it off",
            BetaPrefs.SCENE_MORE_CORES, false
        )
        // 12.3.0 beta 62
        BetaToggle(
            Icons.Rounded.Speed, "Fast lane for moving objects (test)",
            "PocketLight scenes do less work for objects that move, turn or grow: their drawing copy is used again, they are not checked for merging, and a move without a turn only shifts the object. The picture stays the same. Compare two reports, one with it on and one with it off",
            BetaPrefs.SCENE_FAST_LANE, false
        )
        // 12.3.0 beta 57: frame rate, view kind and vsync clock. A change rebuilds the keyboard's GL layers and restarts the pacing numbers
        fun glChanged() {
            GlPacing.reset()
            GlSurfaceProbe.reset()
            GlSupport.restartTick.intValue++
        }
        var rate by remember { mutableStateOf(BetaPrefs.glFrameRate) }
        ChoiceItem(
            Icons.Rounded.Speed, "3D frame rate",
            "Game decides: a game can ask for 30 or 60 with kb.frameRate, otherwise 60. 60 or 30 here overrides every game. 30 is steadier for heavy scenes. The heat of the phone and the Low quality tier can still lower it. Scripts tick as before: only drawing changes",
            listOf("game" to "Game decides", "60" to "60 fps", "30" to "30 fps"), rate,
            { rate = it; BetaPrefs.setString(context, BetaPrefs.GL_FRAME_RATE, it); glChanged() }
        )
        var view by remember { mutableStateOf(BetaPrefs.glView) }
        ChoiceItem(
            Icons.Rounded.Speed, "3D view (test)",
            "Auto: SurfaceView in the full-screen game, TextureView inside the keyboard. Surface: SurfaceView behind the keys (it did not show before). Surface on top: SurfaceView above the keyboard window, it can cover the keys, for testing only. Texture: TextureView everywhere, except a game whose picture is turned. Close and reopen the keyboard or game after a change, then send a report",
            listOf("auto" to "Auto", "surface" to "Surface", "top" to "Surface on top", "texture" to "Texture"), view,
            { view = it; BetaPrefs.setString(context, BetaPrefs.GL_VIEW, it); glChanged() }
        )
        BetaToggle(
            Icons.Rounded.Speed, "Own vsync clock for SurfaceView",
            "Drawing gets the screen refresh signal on its own thread, not through the main thread. Turn off to compare with the old clock. Takes effect when the game opens again",
            BetaPrefs.GL_OWN_VSYNC, true, { glChanged() }
        )
        BetaToggle(
            Icons.Rounded.Speed, "Hold game timers in the keyboard",
            "After a full-screen game has run in its own process once, its timers stop running inside the keyboard. Timers started by its toolbar button, command or panel still run. Turn off if a game no longer opens by itself or its keyboard extras stop",
            BetaPrefs.HOLD_GAME_TIMERS, true
        )
    }

    // 12.1.0 beta 79: the rendering test switches became the default way or were removed; the profiler and the old game window stay
    SettingsSection("Tests (off by default)", collapsible = true) {
        BetaToggle(
            Icons.Rounded.Speed, "Lua profiler (for finding slow plugin code)",
            "Counts which Lua function is running and adds the slowest ones to the report, next to the host call times (turn on Collect timings too). The plugin runs a little slower while it is on, so turn it off after measuring. Needs the fast deadline check. Takes effect when a plugin loads. Off by default",
            BetaPrefs.LUA_PROFILER, false
        )
        BetaToggle(
            Icons.Rounded.Speed, "Full-screen games in the keyboard window (old way)",
            "Full-screen plugin screens open in the keyboard window again, not in a screen of their own, and GL layers there use the TextureView. Needed only for a game that uses typing inside the game, pointer events or the one-handed keyboard. Takes effect when the screen opens. Off by default",
            BetaPrefs.LEGACY_GAME_WINDOW, false
        )
        BetaToggle(
            Icons.Rounded.Speed, "Lua games inside the keyboard's process (old way)",
            "Full-screen Lua games normally run in a process of their own, so a game that crashes or runs out of memory does not take the keyboard with it. It uses more RAM. Turn this on if a game does not work that way. Takes effect when the screen opens. Off by default",
            BetaPrefs.LEGACY_GAME_PROCESS, false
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

}

/**
 * 12.1.0 alpha 15: the baseline tests. The typing burst is done here (type one sentence in a box); the scene tests are done by the
 * example plugin "Benchmark: 3D scene". Both save a line of numbers (see Bench) that "Share report" sends.
 */
@Composable
internal fun BenchSection(onChanged: () -> Unit) {
    val context = LocalContext.current
    BetaPrefs.init(context)
    var typing by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(Bench.saved(context)) }

    SettingsSection("Benchmarks (beta)", collapsible = true) {
        InfoCard(
            Icons.Rounded.Info,
            "Tests you can repeat after every update, to see if a change made things better or worse. Turn on \"Collect timings\" first. Each test saves one line of numbers on this phone; \"Share report\" sends them. For the 3D scene tests, add the example plugin \"Benchmark: 3D scene\" in Plugin Studio and open the keyboard."
        )
        if (!typing) {
            ActionItem(
                Icons.Rounded.Keyboard, "Typing burst test",
                "Type one sentence of about 100 characters in a box, then tap Finish",
                onClick = {
                    val err = Bench.begin(context, "typing burst", 0)
                    if (err.isEmpty()) { typing = true; typed = "" }
                    else Toast.makeText(context, tr(err), Toast.LENGTH_LONG).show()
                }
            )
        } else {
            GroupItem {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr("Type this sentence in the box, at your usual speed"), style = MaterialTheme.typography.titleMedium)
                    Text(Bench.TYPING_SENTENCE, color = MaterialTheme.colorScheme.primary)
                    androidx.compose.material3.OutlinedTextField(
                        typed, { typed = it }, modifier = Modifier.fillMaxWidth(),
                        label = { Text(tr("Type here")) }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            // only the length of what was typed is kept; the text itself is dropped here
                            Bench.end(context, "typed ${typed.length} characters")
                            typing = false; typed = ""
                            saved = Bench.saved(context)
                            onChanged()
                        }) { Text(tr("Finish")) }
                        androidx.compose.material3.OutlinedButton(onClick = { Bench.cancel(); typing = false; typed = "" }) { Text(tr("Cancel")) }
                    }
                }
            }
        }
        DiagRow("Saved runs", "${saved.size}")
        saved.lastOrNull()?.let { last ->
            GroupItem {
                Text(last, Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
        ActionItem(Icons.Rounded.Refresh, "Stop a benchmark in progress", "Use it if a run never finished", onClick = {
            Bench.cancel(); typing = false; typed = ""
        })
        ActionItem(Icons.Rounded.DeleteOutline, "Delete the saved runs", null, onClick = {
            Bench.clear(context)
            saved = emptyList()
            Toast.makeText(context, tr("Deleted"), Toast.LENGTH_SHORT).show()
            onChanged()
        })
    }
}

/**
 * 12.2.0 beta 76: the path tracing test. 5 seconds on one thread, then 30 seconds on every core; the saved line (rays per second, frame
 * time, second-by-second series, battery and heat) comes back in "Share report". The test runs on a thread of its own (see PtBench).
 */
@Composable
internal fun PathTracingSection(onChanged: () -> Unit) {
    val context = LocalContext.current
    var running by remember { mutableStateOf(PtBench.running()) }
    var status by remember { mutableStateOf(PtBench.status()) }
    var last by remember { mutableStateOf(PtBench.lastSaved(context)) }
    LaunchedEffect(running) {
        if (running) {
            while (PtBench.running()) { status = PtBench.status(); delay(500) }
            running = false
            last = PtBench.lastSaved(context)
            onChanged()
        }
    }
    SettingsSection("Path tracing test (beta)", collapsible = true) {
        InfoCard(
            Icons.Rounded.Info,
            "Measures how many rays a second the processor traces, with a small path tracer (160 x 90, 1 sample a pixel, about 3,700 triangles). It makes no picture. Close other apps, unplug the charger if you can, keep this screen open and the phone awake. The test takes 35 seconds and heats the phone, so the report shows how much slower it gets. The result is saved with the other benchmark lines and sent by \"Share report\"."
        )
        if (!running) {
            ActionItem(
                Icons.Rounded.Speed, "Start the path tracing test", "5 seconds on one thread, then 30 seconds on all cores",
                onClick = {
                    val err = PtBench.start(context)
                    if (err.isEmpty()) { running = true; status = PtBench.status() }
                    else Toast.makeText(context, tr(err), Toast.LENGTH_LONG).show()
                }
            )
        } else {
            ActionItem(
                Icons.Rounded.Refresh, tr("Stop the path tracing test") + " (" + status + ")", "The numbers so far are saved",
                onClick = { PtBench.cancel() }
            )
        }
        last?.let { text ->
            GroupItem {
                Text(
                    text, Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodySmall,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                )
            }
        }
    }
}

/**
 * 12.1.0 beta 82: starts and stops the deep profile (see DeepProfile) and shows its last result. The result is also in "Share report".
 * Start it here, then open the keyboard in another app and use it: the profile looks at the main thread of this app's process, and the
 * keyboard's frames are only counted while the keyboard window is on screen.
 */
@Composable
internal fun DeepProfileSection() {
    val context = LocalContext.current
    BetaPrefs.init(context)
    var running by remember { mutableStateOf(DeepProfile.running()) }
    var left by remember { mutableIntStateOf(DeepProfile.secondsLeft()) }
    var result by remember { mutableStateOf(DeepProfile.report(context)) }
    var compiledNote by remember { mutableStateOf("baseline profile: not checked yet") }
    LaunchedEffect(Unit) { compiledNote = withContext(Dispatchers.IO) { CompileStatus.read() } }
    LaunchedEffect(running) {
        if (running) {
            while (DeepProfile.running()) { left = DeepProfile.secondsLeft(); delay(500) }
            delay(600)   // the result is built just after the run ends
            running = false
            result = DeepProfile.report(context)
        }
    }
    SettingsSection("Deep profile (beta)", collapsible = true) {
        InfoCard(
            Icons.Rounded.Info,
            "Finds what the keyboard is really busy with. Turn on \"Collect timings\" and \"Keep a local log of slow frames\" first, tap Start, then open the keyboard in another app and type, switch panels and open the emoji panel for 30 seconds. The result says what the main thread did (by kind of work and by function), what the slow frames waited for, how often the keys redid their work and which threads used the processor. It is added to \"Share report\"."
        )
        if (!running) {
            ActionItem(Icons.Rounded.Speed, "Start a 30 second deep profile", "Slows the keyboard by a few percent while it runs", onClick = {
                val plugins = PluginRepository.active
                val cond = "active keyboard plugins " + plugins.size + (if (plugins.isEmpty()) "" else " (" + plugins.joinToString { it.id } + ")") +
                    ", mod effects ticking " + (if (ModFx.ticking) "yes" else "no") + ", charging " + (if (Bench.reading(context).charging) "yes" else "no") +
                    ", motion sensors listening " + (if (ModSensors.listening) "yes" else "no") + ", " + accessibilityNote(context) + ", " + compiledNote
                val err = DeepProfile.start(context, 30, cond)
                if (err.isEmpty()) { running = true; left = 30 }
                else Toast.makeText(context, tr(err), Toast.LENGTH_LONG).show()
            })
        } else {
            ActionItem(Icons.Rounded.Refresh, tr("Stop the deep profile") + " (" + left + " s)", "The result is built from what was seen so far", onClick = { DeepProfile.stop() })
        }
        result?.let { text ->
            GroupItem {
                Text(
                    text, Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodySmall,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                )
            }
            ActionItem(Icons.Rounded.DeleteOutline, "Delete the deep profile result", null, onClick = {
                DeepProfile.clear(context)
                result = null
            })
        }
    }
}

/**
 * 12.1.0 beta 84: one line for the deep profile's conditions. When an accessibility service is on, Compose builds and sorts the
 * semantics tree of the keyboard after changes, which a profile showed as main-thread work in the semantics code. Package names only.
 */
private fun accessibilityNote(context: android.content.Context): String = runCatching {
    val am = context.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
    val names = am.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .mapNotNull { it.resolveInfo?.serviceInfo?.packageName }.distinct()
    "accessibility services on " + names.size + (if (names.isEmpty()) "" else " (" + names.joinToString() + ")") +
        ", touch exploration " + (if (am.isTouchExplorationEnabled) "yes" else "no") +
        ", key tree hidden " + (if (KeyTree.hidden) "yes" else "no")
}.getOrDefault("accessibility services unknown")

/** Diagnostics: which internet addresses each plugin contacted and how much data went each way. Never what the data was. */
@Composable
internal fun SecurityLedgerSection() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val rows = remember(tick) { PluginWatch.ledgerRows(context) }
    SettingsSection("Internet ledger", collapsible = true) {
        if (rows.isEmpty()) DiagRow("Plugins online", "no plugin has contacted an address yet")
        else rows.forEach { r -> DiagRow(r.plugin + " → " + r.host, r.summary) }
        ActionItem(
            Icons.Rounded.Refresh, "Refresh the ledger",
            "Shows where plugin data goes and how much (rounded), never what it is. Amounts are since the keyboard started",
            onClick = { tick++ }
        )
    }
}
