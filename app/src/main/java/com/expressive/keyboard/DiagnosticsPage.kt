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
// «Diagnostics» (12.0.0): numbers for every performance change, language packs and the slow-frame log. The tools that began as
// beta features (safe mode, link cleaner, key accuracy, changed settings ...) are on the «Smart tools» page. Everything here is
// local: nothing is sent anywhere, and nothing in a report is text that was typed.
// ============================================================================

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

@Composable
internal fun DiagnosticsPage(settings: KeyboardSettings) {
    val context = LocalContext.current
    BetaPrefs.init(context)
    var tick by remember { mutableIntStateOf(0) }
    val s = remember(tick) { Diag.snapshot() }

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
    BenchSection(onChanged = { tick++ })

    // ---- 12.1.0 beta 6: where plugins send data (addresses and amounts only)
    SecurityLedgerSection()

    // ---- 12.1.0 beta 1: the performance features of the alphas. All of them are on by default and now ARE the way the keyboard renders and runs;
    // each switch stays as a way back to the old path if a phone or a plugin needs it.
    SettingsSection("Performance (beta)", collapsible = true) {
        BetaToggle(
            Icons.Rounded.Speed, "Short frame limit for plugins",
            "Plugin frames get 50 ms instead of 300 ms, and the keyboard rests after a slow frame. Turn off if a plugin that worked before stops",
            BetaPrefs.FRAME_BUDGET, true
        )
        BetaToggle(
            Icons.Rounded.Memory, "Lighter mesh upload for GL layers",
            "Mesh data goes to the GPU through one reusable buffer, and a mesh that only changed numbers is updated in place. Turn off if a GL plugin draws wrong",
            BetaPrefs.GL_FEED, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Faster 3D scene drawing",
            "With culling on, objects outside the view cost almost nothing, and the scene reuses its lists and surfaces instead of making new ones every frame. Turn off if an object disappears or flickers",
            BetaPrefs.SCENE_FAST, true
        )
        BetaToggle(
            Icons.Rounded.Memory, "GL data feed (uniform block and data texture)",
            "A GL shader (OpenGL ES 3.0) may read the built-ins (iTime, iResolution, iTouch ...) from one uniform block with one upload per frame, and a long list of numbers from the float texture iData, where only the changed rows are uploaded. Plugins that use neither are not affected. Takes effect when a GL layer loads. Turn off if a GL plugin that reads iData or KbBuiltins draws wrong",
            BetaPrefs.GL_DATA_FEED, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Instanced 3D drawing",
            "Objects that share a model are drawn in one call instead of one call each (needs OpenGL ES 3.0), and a scene may hold 2048 objects instead of 256. Turn off if 3D objects look wrong, flicker or vanish",
            BetaPrefs.SCENE_INSTANCED, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Instanced see-through objects",
            "See-through objects are blended far to near. Neighbours in that order that share a model are now drawn in one call, so a scene with hundreds of see-through objects costs far less. The result is the same. Needs the instanced drawing above. Turn off if see-through objects look wrong",
            BetaPrefs.SCENE_INST_ALPHA, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Reuse unchanged 3D scene objects",
            "When a plugin changes a 3D scene, only the objects it changed are copied for drawing, and an object that did not move keeps its matrices instead of working them out again every frame. Turn off if an object does not move, show or hide when it should",
            BetaPrefs.SCENE_REUSE, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Direct 3D scene patches from Lua",
            "A Lua plugin that changes its 3D scene with kb.scene has the numbers of each change put straight into the scene, instead of the keyboard first making a small map and list for every object (which the garbage collector then has to clear 30 times a second). The result is the same. Turn off if an object moves, shows or hides wrongly",
            BetaPrefs.SCENE_FLAT, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Update the 3D drawing copy in place",
            "When a plugin only moves, shows or changes 3D objects, the copy the keyboard draws from is updated where it is, and only the changed objects are put into it, instead of a new list of every object being built for each change. The result is the same. Needs \"Reuse unchanged 3D scene objects\". Turn off if 3D objects look wrong or jump",
            BetaPrefs.SCENE_INPLACE, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Packed number lists for QuickJS plugins",
            "A long list of numbers (64 or more), or a Float32Array, Float64Array or Int32Array, goes between a QuickJS plugin and the keyboard as bytes instead of text. That is much cheaper for meshes, shader data (iData) and other big lists. Takes effect when a plugin loads. Turn off if a plugin gets wrong numbers",
            BetaPrefs.QJS_PACKED, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Raw bytes for QuickJS number lists",
            "The packed lists above go to the keyboard as raw bytes that C code copies, instead of a text made by the script. A plugin sending thousands of numbers a frame (shader data, meshes) spends much less time in the call. Needs the switch above. Takes effect when a plugin loads. Turn off if a plugin gets wrong numbers",
            BetaPrefs.QJS_RAW, true
        )
        BetaToggle(
            Icons.Rounded.Memory, "Binary word lists",
            "The word pairs and triples of a language are read from a file that was built once and is mapped into memory, instead of parsing megabytes of text at every start. The first start after an update still reads the text and saves the file. Takes effect when a dictionary loads (restart the keyboard). Turn off if suggestions look different or the keyboard fails to load a language",
            BetaPrefs.DICT_BINARY, true
        )
        BetaToggle(
            Icons.Rounded.Memory, "Packed numbers for Lua plugins",
            "Long lists of numbers go between a Lua plugin and the keyboard as one array instead of one object per number, so there is less garbage to clean up. Takes effect when a plugin loads. Turn off if a Lua plugin gets wrong numbers",
            BetaPrefs.LUA_PACKED, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Fast data path for Lua plugins",
            "What a Lua plugin sends to the keyboard (scene changes, overlays, settings) crosses in one step instead of one step per number and word, which is much cheaper with hundreds of objects. Takes effect when a plugin loads. Turn off if a Lua plugin gets wrong or missing data",
            BetaPrefs.LUA_FLAT, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Lua profiler (for finding slow plugin code)",
            "Counts which Lua function is running and adds the slowest ones to the report, next to the host call times (turn on Collect timings too). The plugin runs a little slower while it is on, so turn it off after measuring. Needs the fast deadline check. Takes effect when a plugin loads. Off by default",
            BetaPrefs.LUA_PROFILER, false
        )
        BetaToggle(
            Icons.Rounded.Speed, "Native JSON for Lua plugins",
            "kb.json.decode and the JSON a Lua plugin gets from the keyboard are read by C code instead of a Lua script. It gives the same result about ten times faster. Takes effect when a plugin loads. Turn off if a Lua plugin reads JSON differently than before",
            BetaPrefs.LUA_NATIVE_JSON, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Native noise functions",
            "Adds kb.noise (hash, value noise, fbm and ridged noise made by C code) for Lua plugins and kb.noiseGrid (a whole grid of noise values in one call) for every plugin. They give the same numbers as the usual Lua code, many times faster. A plugin only uses them if it asks for them. Takes effect when a plugin loads. Turn off to test a plugin without them",
            BetaPrefs.NATIVE_NOISE, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Close GL layers without waiting",
            "When a plugin's OpenGL layer closes (a game or panel is closed), the keyboard no longer makes the main thread wait for the drawing thread to stop (a report showed about 200 ms). The drawing thread stops on its own and frees its surface. Turn off if a layer stays on the screen or flickers after it closes. Read when a layer closes",
            BetaPrefs.GL_ASYNC_CLOSE, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Build physics meshes in the background",
            "kb.physics.addMesh returns at once and a second thread builds the mesh (a big terrain took about 300 ms inside the plugin's call). The first physics step or ray cast waits for it, so the result is the same. Turn off to build it inside the call, as before. Takes effect when a physics world is made",
            BetaPrefs.PHYSICS_BG_MESH, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Physics step does not wait for meshes",
            "While a physics mesh is still being built, kb.physics.step makes no step and returns 0 instead of making the main thread wait (a report showed about 320 ms). Ray casts still wait. Needs the background mesh switch above. Takes effect when a physics world is made. Turn off to wait again.",
            BetaPrefs.PHYSICS_STEP_NO_WAIT, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Quick stamp for plugin textures",
            "A texture file is told apart from a changed one by a sample of its text instead of reading all of it (hashing one big picture took 225 ms while loading). Turn off to check every character.",
            BetaPrefs.TEXTURE_QUICK_STAMP, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Release media sessions in the background",
            "Letting go of the media sessions, when a game closes or the keyboard hides, no longer makes the main thread wait for the system (a report showed 127 ms). Turn off to do it on the main thread.",
            BetaPrefs.MEDIA_STOP_OFF_MAIN, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Key sounds and voices in the background",
            "Starting a key sound and letting go of a plugin voice no longer make the main thread wait for the system (reports showed 104 to 267 ms and 107 ms). Turn off to do it on the main thread.",
            BetaPrefs.AUDIO_OFF_MAIN, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Plugin sounds on their own thread",
            "Starting, changing and stopping a plugin voice runs on one audio thread, a sound that was decoded once is not decoded again, and microphone events wait for the last one to be handled (a report showed 13 ms per playAudio and 900 ms of microphone events on the main thread). Turn off to run all of it on the main thread.",
            BetaPrefs.VOICE_THREAD, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Emoji and clipboard panels open in two steps",
            "The panel frame shows first and the list is built in the next frame, so opening a panel is two short frames instead of one long one (reports showed 166 to 216 ms). Turn off to build everything in one frame.",
            BetaPrefs.PANEL_STEPS, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Keep the toolbar list between redraws",
            "The buttons of the toolbar above the keys are listed again only when plugins, their buttons or the language change, not at every redraw. Turn off to list them at every redraw.",
            BetaPrefs.TOOLBAR_CACHE, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Keep the keyboard when a game turns the screen",
            "Starting or ending a landscape game no longer builds the whole keyboard again (reports showed 433 to 916 ms redraws at those moments). Turn off to go back to the old way.",
            BetaPrefs.STABLE_SCREEN_TURN, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Faster mesh numbers for physics",
            "The vertices and indices of a physics mesh are converted in one pass, the indices straight to whole numbers, with fewer temporary arrays. Turn off to convert them as before.",
            BetaPrefs.PHYSICS_FAST_CONVERT, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Better Vietnamese Telex",
            "The tone mark moves to the right letter as you type more letters (toasn gives toán, dduwowcj gives được), and uow gives ươ, as in hương. Turn off for the old rules.",
            BetaPrefs.TELEX_FIX, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Turkish capital I and İ",
            "In Turkish and Azerbaijani, Shift+i gives İ and Shift+ı gives I, and suggestions match İ with i and I with ı. Turn off for the old casing.",
            BetaPrefs.TURKISH_CASE, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Cleaner word lists",
            "Downloaded word lists are cleaned when read: Turkish words with a capital İ, Vietnamese letters that are stored as a letter plus a mark, and Russian-only letters in the Ukrainian list. Turn off to use the lists as downloaded.",
            BetaPrefs.WORDLIST_CLEAN, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Wavy sliders",
            "The filled part of a slider in Settings is a wave, and the group titles on the main menu have a wavy line. Turn off for the plain straight sliders. Takes effect when a page opens.",
            BetaPrefs.WAVY_SLIDERS, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Themes page opens in steps",
            "The theme cards are built one row per frame, so the Themes page no longer freezes for a moment when it opens. Turn off to build them all at once.",
            BetaPrefs.THEMES_STAGGER, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Cheaper time limit for Lua plugins",
            "The Lua engine checks a plugin's time limit at calls and loops instead of at every instruction. Lua code ran about a third faster in a desktop test and endless loops are still stopped. Takes effect when a plugin loads. Turn off for the old check.",
            BetaPrefs.LUA_FAST_DEADLINE, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Pooled small blocks for Lua plugins",
            "Small pieces of a Lua plugin's memory (up to 256 bytes) come from a pool instead of one request each to the system. Faster and a little less memory. The pool is given back when the plugin closes. Takes effect when a plugin loads. Turn off for plain allocation.",
            BetaPrefs.LUA_POOL, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Lua memory limit scaled to the phone",
            "A Lua plugin may use a sixth of the phone's memory, between 96 and 256 MB (at most 128 MB in a 32-bit app), instead of always 256 MB. Takes effect when a plugin loads. Turn off for 256 MB.",
            BetaPrefs.LUA_MEM_SCALE, true
        )
        BetaToggle(
            Icons.Rounded.Memory, "Lower memory peaks for Lua plugins",
            "Lua 5.5 lets a plugin's memory grow to about 2.8 times what it really uses before it cleans up. This cleans up at 1.3 times. A big plugin then stays under its memory limit, which avoids a long full cleanup pause, for a little more cleanup work. Takes effect when a plugin loads",
            BetaPrefs.LUA_GC_TIGHT, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Flat keys (no separate layer per key)",
            "Keys with a skin are no longer drawn into their own cached layer: fewer layers for the phone to keep and blend, but a key that did not change is drawn again with the rest. Try it if typing stutters and compare the numbers. Close and open the keyboard after changing it. Off by default",
            BetaPrefs.FLAT_KEYS, false
        )
        BetaToggle(
            Icons.Rounded.Speed, "Ask the app for text once per word",
            "To suggest the next word the keyboard reads the text before the cursor from the app you are typing in, and the keyboard waits for the answer. It used to ask at every pause between letters; now it asks once per word. Turn off if next-word suggestions look wrong",
            BetaPrefs.PREV_WORD_CACHE, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Read the app's text later",
            "When a text field opens, and when the cursor moves, the keyboard reads the text around the cursor from the app and waits for the answer. This reads it after the keyboard is already on screen, and once after a burst of cursor moves. Capital letters and suggestions can update a moment later. Turn off if the first letter's capital is wrong",
            BetaPrefs.ASK_LATER, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Fewer waits on the app while typing",
            "While you type, the keyboard asked the app you type in whether the field is empty (twice, waiting for both answers), and when you picked a suggestion it asked what stands before the cursor. Now the first question is asked in the background and the second is skipped when the keyboard already knows the answer. The word before the previous one (for next-word suggestions) is also asked in the background, and the check for plugin shortcuts with symbols on a space waits at most 40 ms for the app (a slow app can cost one missed shortcut, never a frozen keyboard). Nothing else looks different. Turn off if the tools above the keys or the space after a suggestion behave differently than before",
            BetaPrefs.FIELD_WAITS, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Check the input method in the background",
            "When a text field opens, the keyboard asks Android which language (input method subtype) is active and switches it to match the keyboard. That used to freeze the keyboard for 150 to 250 ms in some reports. Now it runs in the background. Takes effect the next time a field opens",
            BetaPrefs.SUBTYPE_OFF_THREAD, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Paste offer above the toolbar: fade in",
            "The paste offer above the toolbar fades and slides in its own row instead of popping in. The keyboard changes height once when it appears and once after it goes. Takes effect on the next offer",
            BetaPrefs.CLIP_OFFER_SLIDE, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Load emoji pictures ahead",
            "Picture sheets of the open emoji category and of its neighbours are decoded in the background, and no text emoji is drawn while a sheet loads (it used to draw them and swap them for pictures). Uses up to 24 MB while the emoji panel is open. Turn off if emoji appear blank",
            BetaPrefs.EMOJI_AHEAD, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Ask the app for text on a helper thread",
            "The keyboard asks the app you type in for the text around the cursor: for the first capital letter, after the cursor moves, and for unit and calculator answers. That question blocks whoever asks, so it is asked on a helper thread and the keyboard never waits for it. Turn off if a capital letter or an answer chip is wrong",
            BetaPrefs.ASK_OFF_THREAD, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Higher priority for the GL drawing thread",
            "The thread that draws GL layers and 3D scenes runs at a higher priority, so it waits less when the processor is busy. The report says what Android really gave it. Takes effect when a GL layer starts (close and open the keyboard). Turn off if typing feels slower while a 3D plugin runs",
            BetaPrefs.GL_PRIORITY, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Fast sun shadows in 3D scenes",
            "Sun shadows read the shadow picture once per pixel instead of nine times. Edges get harder and the shadow work is a ninth. Takes effect when a 3D scene starts (close and open the keyboard). Off by default, for testing whether shadows cost time in a heavy scene",
            BetaPrefs.SCENE_FAST_SHADOW, false
        )
        BetaToggle(
            Icons.Rounded.Speed, "Four lights at most in 3D scenes",
            "Only the first four lights of a scene light the pixels, the others are ignored. Less work per pixel. Takes effect when a 3D scene starts (close and open the keyboard). Off by default, for testing whether lights cost time in a heavy scene",
            BetaPrefs.SCENE_LIGHT_CAP, false
        )
        BetaToggle(
            Icons.Rounded.Speed, "GL layers on a SurfaceView (test)",
            "Draws GL layers and 3D scenes on a SurfaceView, a layer of the screen of their own, instead of a TextureView. This removes the extra copy the keyboard window makes of every frame. The picture is then drawn behind the keys and buttons, and what is behind the layer (the keyboard background or the app under it) is not shown through it. Takes effect when a GL layer starts (close and open the keyboard). Off by default, for testing whether the copy is what costs time in a heavy scene. Turn off if a layer is missing or flickers",
            BetaPrefs.GL_SURFACE_VIEW, false
        )
        BetaToggle(
            Icons.Rounded.Speed, "Start GL layers at the last resolution that held",
            "A GL layer or 3D scene starts at the resolution step it last settled on, instead of at full resolution, so a phone that cannot hold full resolution does not struggle in the first seconds. A step is remembered after it has held for about four seconds. Takes effect when a GL layer starts (close and open the keyboard). On by default; turn off to start at full resolution every time",
            BetaPrefs.GL_REMEMBER_LEVEL, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Smooth resolution scaling (test)",
            "The resolution changes in small steps (7%) without resizing the screen surface: the picture is drawn smaller inside a buffer of the full size and stretched over the whole screen in a last pass. Android's own stretch of a resized surface is what makes the picture look blurred at each step. The extra pass costs time on a weak GPU, which is what the report should show. Takes effect when a GL layer starts (close and open the keyboard). Off by default",
            BetaPrefs.GL_SMOOTH_SCALE, false
        )
        BetaToggle(
            Icons.Rounded.Speed, "Sharpen when scaling smoothly (test)",
            "The last pass of smooth resolution scaling also sharpens edges (five reads per pixel instead of one). Only used while \"Smooth resolution scaling\" is on. Turn off to see what the plain stretch costs and looks like",
            BetaPrefs.GL_SHARPEN, true
        )
        BetaToggle(
            Icons.Rounded.Speed, "Full-screen games in their own screen (test)",
            "A plugin screen that fills the screen and does not ask for keys opens in an Activity of its own, in the keyboard's own process, instead of the keyboard window. Android then sees a game in the foreground, not a keyboard window that gets hidden, and a SurfaceView layers properly. The game gets no copy of its data, so memory stays the same. Back, the cross or leaving the app closes the game. Typing games (screens with keys) stay in the keyboard window. Takes effect when the screen opens. If Android does not start the game screen within 1.5 s, the screen goes on in the keyboard window. The report says which one ran (Game screen line). Off by default",
            BetaPrefs.GAME_ACTIVITY, false
        )
        BetaToggle(
            Icons.Rounded.Speed, "Skip and sort objects in every 3D scene (test)",
            "Every 3D scene that does not set culling itself skips objects outside the view and draws the solid ones from near to far, so the pixels behind a near object are not shaded. A scene that sets culling (true or false) keeps its own choice. Turn off if an object disappears at the edge of the screen",
            BetaPrefs.SCENE_AUTO_CULL, false
        )
        BetaToggle(
            Icons.Rounded.Speed, "Game screen: do not turn the screen (test)",
            "Only for finding the 240 to 330 ms stall when a game screen opens. The game screen no longer asks Android to turn the screen, so a landscape game shows sideways in a portrait window while this is on. Turn it on, open a game, send the report, turn it off",
            BetaPrefs.GAME_SKIP_ROTATION, false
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
