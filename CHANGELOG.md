# Changelog

Expressive Keyboard Pro, an independent fork. Each version's full notes are in `release-notes/` and on its GitHub release.

## 12.2.0 beta 117

- **Better particles in 3D games and plugins:** smoke puffs now grow and fade, blasts swell into a fireball and a ring, bright particles glow, and a scene can show many more particles at once without slowing down

## 12.2.0 beta 116

- **Diagnostics shows the full memory split:** the "Memory now" block gets a new line with the PSS split into Java, native, code, stack, graphics, private other, system and swapped out, so it is clear where the RAM goes

## 12.2.0 beta 115

- **Share a layout from the + button:** the + on the Community tab now has Share a plugin and Share my layout. The separate publish tab is gone
- Layouts no longer ask for a keyboard language
- The copy and paste tab is removed
- The share page tells you what is missing before the button works

## 12.2.0 beta 114

- **Typing engine library import removed:** it made typing heavier. Autocorrect, suggestions and swipe typing use the built-in engine again
- Your own AI key for autocorrect, suggestions and swipe typing stays on the Typing page

## 12.2.0 beta 113

- **English typing library** (`docs/typing-library-english.js`): 32000 words, typo correction that knows neighbouring keys, word completion, next-word hints, and reordering of swipe guesses

## 12.2.0 beta 112

- **Import a typing engine library** on the Typing page: autocorrect, predictions, suggestions and swipe typing
- Library format and example: `docs/typing-library-example.js`
- The engine plugin events from beta 111 are removed

## 12.2.0 beta 111

- **Import your own typing engine:** a plugin can now drive autocorrect, predictions and suggestions, and swipe typing
- New plugin events: `engine_suggest`, `engine_correct`, `engine_swipe` (need `read_text`, never run in password or incognito fields)
- Starter engine to copy: `docs/engines/starter-engine.js`
- Wavy sliders are back on the Animations page
- Layout sharing is one button: Community → Layouts → Publish mine → Share my layout
- An open Community tab reloads every 5 hours

## 12.2.0 beta 110

- **Animations page redesigned:** one preview card with Key, Panel and Open buttons, thick sliders, grouped rows and tiles that turn round when picked
- **Panel and keyboard opening styles** now share one grid with a switch between them
- **Motion blur** shows only in the Panels tab
- **Bring your own key** is now inside the Typing page: paste a key, then pick it or the built-in engine for autocorrect, predictions and swipe typing
- **Your key replaces the built-in autocorrect** when you pick it

## 12.2.0 beta 109

- **Motion blur fixed:** its own card on the Animations page, with switches for settings pages and keyboard panels, a strength slider and a preview
- **Bring your own key:** a new screen to paste or import several keys, test them, and give autocorrect, suggestions and swipe typing each their own key
- **Storage manager:** browse all app storage, find the biggest files, delete folders, save a file first, and one-tap cleaning tools
- **Publish your layout:** Community → Layouts now lists published layouts and lets you publish yours
- **MCP manual:** the missing tools and cut-off descriptions are fixed

## 12.2.0 beta 108

- **Storage:** the Backup page shows what takes space and lets you delete it
- **Plugin Studio is removed:** Lua projects open in PocketLight, QuickJS mods open in PocketKey
- **Community → Layouts:** copy or share your whole keyboard layout as text, paste someone else's, with Undo
- **AI typing with your own key:** optional suggestions, swipe typing and autocorrect (Typing settings, off by default)
- **PocketLight launch:** fix for the flicker when the intro screen opens
- **Motion blur between pages:** optional, on the Animations page
- **MCP manual:** now lists the tools and where projects open

## 12.2.0 beta 107

- **Big projects load better:** the plugin list no longer keeps every file of every plugin in memory
- **Safer saving:** a crash in the middle of a save no longer breaks the project, and the previous version is kept
- **Rescue buttons:** a plugin that failed to load can be saved to your phone with **Save a copy**
- **Previous version:** open a plugin's card to save the version from before the last save
- **Exporting big plugins** uses much less memory

## 12.2.0 beta 106

- **Smart tools is gone:** everything on it moved to the page it belongs to
- **Diagnostics → Health:** safe mode, parts of the keyboard, key accuracy, theme contrast and changed settings
- **Themes → App:** settings look and app icon
- **Clipboard:** new Snippets and Typing tabs (snippets, pasting and typing tools)
- **Colours and background → Effects:** the old Extra effects page and the GIF search keys, in the floating bar
- **Backup** now holds the automatic backup, and **About** holds the Beta program
- **Delete several plugins at once:** a new full-screen picker with a confirm step. Built-in plugins are not listed

## 12.2.0 beta 105

- **Pill position:** the plugin pill now appears right above the keyboard and grows upwards. Dragging still moves it
- **Notification pop-ups:** new `notifications` permission and `notification` event. Plugins learn only which app sent it
- **Over other apps (optional):** a plugin with the `overlay` permission can keep its pill on screen with the keyboard closed
- **Pill position is remembered**

## 12.2.0 beta 104

- **Pill mode for plugins:** `kb.screenOpen({ shape: "pill" })` shows a small floating panel without a ✕. Flick it sideways to dismiss. With `animIn`, `animOut`, `timeout` and `kb.screenResize`
- The `screen` event now says why a screen closed

## 12.2.0 beta 103

- **New About page:** a large accent card with the icon, grouped rows and springy animations. Tap the icon to spin it
- **Keyboard opening:** the animation now waits for slow first frames to finish, and more of the keyboard is listed for Android to compile ahead

## 12.2.0 beta 102

- **Settings pages:** the beta 101 page loading stuttered during the slide, so it is undone
- **3D renderer:** less repeated CPU work in each frame

## 12.2.0 beta 101

- **Settings pages open smoother:** a page builds its first sections while it slides in and adds the rest one at a time, so it no longer sits blank and then hitches. This covers every settings page, including the main menu, About, Themes and Plugins. Switching tabs builds the same way

## 12.2.0 beta 100

- **Still-object merging is off:** it merged almost nothing and cost time in every 3D frame
- **Game screen scripts run at full rate:** the engine no longer slows a game's script down or pauses it after a slow tick while the game has the whole screen

## 12.2.0 beta 99

- **Frame stages in the diagnostics report:** how long each step of a 3D frame takes, what happens to the objects in it, and why objects are not merged. It stays in the report after the game is closed

## 12.2.0 beta 98

- **Smaller model data:** normals and picture coordinates of 3D models take less space on the graphics chip, so a plain vertex is 20 or 24 bytes instead of 32. Models should look the same

## 12.2.0 beta 97

- **Still objects are merged:** small objects that do not move are baked into shared buffers, one for each material in each 6 m square, so a scene needs fewer draw calls. A square goes back to separate objects the moment something in it changes. The diagnostics report says how many are merged

## 12.2.0 beta 96

- **Fixed:** in beta 95, 3D objects could turn invisible or see-through on OpenGL ES 3.0 phones when bloom was off

## 12.2.0 beta 95

- **Fewer GL calls in 3D:** on OpenGL ES 3.0 the buffers of each model part are kept in a vertex array object
- **Cheaper sky and environment maps:** shorter maths for the sky colour and for the 2 : 1 environment picture

## 12.2.0 beta 94

- **Cut-out pictures:** leaves and fences now cast shadows in the shape of their picture, and solid things are drawn first
- **Less shadow work:** things outside the shadow area are skipped, and very small props are not drawn
- **Lighter shaders:** the shadow position is worked out per corner, and shader files use 16 bit maths where possible
- **Smoother loading:** programs are built when the scene opens, and models and pictures load in the background a few per frame. Things may appear a moment after the scene does
- **Sharper ground:** 2x anisotropic filtering where the phone has it. The Low tier uses a cheaper filter

## 12.2.0 beta 93

- **3D quality presets:** `kb.scene(layer, { quality = "low" | "medium" | "high" })` sets real-time sun shadows (size 512, 1024 or 2048), bloom and the light count (4 on low, up to 8 above). Soft shadow edges and more than 4 lights need the phone's High quality tier
- **Bloom:** new scene option `bloom` (`true`, `false` or `{ level = 1|2, strength, threshold }`). Level 1 is quarter size with one blur, level 2 is half size with three Kawase passes
- Keys named beside `quality` win over it. With `autoQuality` on, bloom is the first thing dropped when frames come late
- **Less work per frame in 3D:** finished depth buffers are no longer written back to memory, and the sky only shades the parts no object covers
- **Cheaper lighting:** the sun direction and the reflection edge take less maths for each pixel
- **Shader files and the sky load from the cache** after the first time, on OpenGL ES 3.0 phones

## 12.2.0 beta 84

- **Watch the AI build:** the MCP page has a new Live card. Every call an AI makes shows as one readable line (EDIT, READ or FAIL, the tool, the file, the project, how long it took), with a switch for changes only and a line that says if the AI is working now or idle. When the Studio is open on that project, a short message says what the AI just changed
- **An AI can see the running game:** new tool `game_screenshot` takes a picture of the game screen, and `play_project` takes `capture` (for example `[1, 3, 5]`) to photograph the game at those seconds of the run. Up to 12 shots come back as one picture with the second of each. This is for what Lua does: suspension, scrolling tracks, recoil, camera, effects. Only the game's own surface is read, and it needs the Studio's Scene tab on screen
- **An AI can see an animation:** `mesh_render` takes `frames` (2 to 16) with a `clip` and draws one picture with that many frames of the animation side by side, so a walk, a track or a turret turn can be checked by eye and not as one frozen pose
- **Motion as numbers:** `mesh_read` takes `times` with a `clip` and lists where every part is (centre and size) at each of those times, for an AI that cannot see pictures
- **A project remembers its own work:** new tool `save_progress` keeps the notes of a project in `notes/progress.md.txt` (goal, done, in progress, next steps, files, numbers) and keeps the replaced notes in `notes/progress_history.md.txt`. `list_files` and `pocketlight_status` (with `project`) hand the notes to the AI at once, and the server's own instructions tell it to save after every milestone. A new chat picks up where the last one stopped without being told, and the notes stay on the phone inside the project
- **Models can have 64 parts:** the limit was 32. The parts picture uses more letters to match
- **File outline:** new tool `file_outline` lists the functions and `-- ---------- section ----------` headers of a Lua or JavaScript file with line numbers, so the AI jumps to the right place instead of searching a file of thousands of lines
- **Faster, pageable search:** `search_files` can show up to 500 matches, pages with `offset`, and skips the huge editable mesh files unless the prefix is `models/` (that was the cause of searches that took a minute)
- **More file types:** a new file in a project can be `.py`, `.sh`, `.html`, `.css` or `.toml` as well as `.md`, `.json`, `.lua`, `.js` and `.txt`
- **Clearer errors:** the file type error lists the allowed types

## 12.2.0 beta 83

- **Share is a + button:** on the Community tab, the + button (bottom right, like on My plugins) opens Share. Picking one of your plugins opens a page of its own with the details to fill in, instead of a form further down the list. Share is no longer one of the chips
- **Plugins with files can be shared:** a plugin that has its own files (models, textures, scenes) or a Lua script is saved as one .zip with everything inside, and other plugins stay one .json file. The catalog takes a .zip up to 20 MB (a single file up to 2 MB), and the app tells you when a saved file is over the limit
- **Right file name:** the file name in the GitHub submission text is now the name of the file the app saved
- **Pull request made for you:** a plugin you send is turned into a pull request on GitHub by itself, so there is nothing to do in git. The maintainer reads the plugin and merges it

## 12.2.0 beta 82

- **Community tab in Plugins:** a new tab beside My plugins and Security, with Browse, Library and Share. Browse lists the plugins of the community catalog (a public GitHub repository), with search and category chips. A plugin page shows the safety check, the size and the version, and one Install button. After an install the app asks about permissions exactly like for any import
- **Checked downloads:** the catalog lists a SHA-256 for every plugin file. If the downloaded file does not match it, nothing is installed. The check of a submission (broken JSON, files over 2 MB, keys and tokens inside) runs on GitHub, and the app shows what it found: web addresses or network calls, and dynamic code
- **Library:** shows the plugins you got from Community, which have a newer version, and an Update all button. The list is saved, so the tab is not empty while the phone is offline
- **Share:** pick one of your plugins, describe it, save the file and open a prefilled GitHub issue to attach it. The app never uploads anything and never approves anything: a plugin is listed only after the maintainer merges it on GitHub, so nobody can approve their own plugin

## 12.2.0 beta 81

- **A diagnosis at the top of the diagnostic report:** before the details, the report now says what is wrong, the numbers that show it, what to change, what was checked and is not the problem, what the phone does not let the app see, and one test to run next. Every finding is labeled MEASURED (read from the phone), ESTIMATE (worked out from counters) or INFERRED (a reasoned guess, never a number). The details are split into titled sections, and the saved benchmarks list keeps the newest 10 rows (the older ones stay on the phone)
- **Freezes tell work from waiting:** each 3D frame now records the CPU time the GL thread itself used. A long frame where the thread worked only a fraction of it is called "starved" (it waited for CPU time, a lock or the driver), and one where it worked the whole time is called real work. The layer lines also say how much of the draw time was CPU work
- **Lua profile shows the callers:** each of the top functions lists which functions called it and their share, so a small helper that is called too often points at the loop that calls it
- **Script ticker:** a step is left only after the cost has fallen 3 ms under the line that chose it (a cost sitting on the line no longer flips it), and on the game screen, where nobody types, the line to the slowest step is 24 ms instead of 14. The report shows the cost of a tick on each step and how often the step changed
- **Automatic backup waits for the game:** between the files of an automatic copy it pauses while the keyboard or a game screen is on. A copy you ask for, or one made just before a part is switched off, never waits. The report says how long the last copy took, how much CPU it used and how long it waited

## 12.2.0 beta 80

- **GPU time of this app's 3D, from the GPU's own timer:** the GPU tab shows how many milliseconds the GPU spent per frame on the 3D layers of this app (a 60 fps frame has 16.7 ms), read with `GL_EXT_disjoint_timer_query`. It is not a load in percent and it says nothing about other apps. Where the driver does not list the extension, or a layer runs on OpenGL ES 2, the tab says why there is no number
- **Battery and storage:** the CPU tab has battery temperature, battery current (as the phone reports it: the sign and the unit differ between phones), battery voltage and free storage, and the report prints the same lines. Low free storage slows the phone, so the verdict reader can rule it out
- **Probe:** three new lines say whether the driver lists the GPU timer, whether the battery current is given, and the free storage

## 12.2.0 beta 79

- **CPU tab shows two separate, labeled numbers side by side:** "This app only" (from the app's own threads) and "Whole phone, all apps". The second ring never falls back to the app's number any more. Where Android blocks it, the ring is empty and says "blocked by Android", with a short note why (`/proc/stat` is closed to apps since Android 8)
- **Whole-phone load estimate:** where the phone lists the idle-time counters of its cores (`cpuidle`), the right ring and the load history are an estimate built from them, and the screen and the report say "estimate". If the counters are not there or do not move, nothing is shown instead of a guess
- **CPU clusters:** the cores are grouped by their top clock (a Redmi 9C has a 2.3 GHz group and a 1.8 GHz group). Each cluster has its clock now and on average against its top clock, and its load where known. The clock per core tiles stay below
- **Verdict line:** one sentence under the two numbers (and in the report) that says whether a slowdown comes from this app, from something outside it, or whether the CPU is mostly idle. When the load of other apps cannot be read it says so and only says "suggests"
- **Memory tab like DevCheck:** RAM total, available, used and cached in decimal GB, ZRAM total and in use, graphs for available, used, cached and buffers and ZRAM in use, and tiles for free, buffers, cached, shared, kernel slab, app memory, mapped files, active, inactive, dirty and swap cached, read from `/proc/meminfo`. The memory of this app (PSS, heap) is below
- **Report:** the live monitor block lists the two CPU numbers, the clusters, the RAM details and ZRAM, a verdict, and the probe lists `/proc/meminfo`, ZRAM and the idle counters. `read_perf` with view `monitor` has the same lines, and its timeline has a column for each CPU number and the available RAM
- **Vulkan version fix:** the monitor read the wrong field of the Vulkan feature flag and showed 0.0. It now reads the version of the flag (major.minor, for example 1.1) and says that it is a feature flag

## 12.2.0 beta 78

- **Diagnostics tabs:** CPU, GPU, Memory, Threads and Reports, with a tab bar that shows the name of the open tab only. Reports holds the earlier page and Share report floats at the bottom right
- **Live monitor:** CPU load, core clocks, thermal status, GPU name and frame numbers, memory and the CPU of each thread of the app, once a second, with graphs for 1, 2, 5 or 10 minutes
- **Monitor probe** in the Reports tab and the diagnostic report: the files the phone let the app read
- **MCP:** `read_perf` has a view `monitor`

## 12.2.0 beta 77

- **PocketLight lightmap baker** (`kb.bake`, Lua and JavaScript): a mod can bake light and shadows into pictures once, on the processor in the background, and then draw them as ordinary textures. Surfaces, boxes, meshes, sun and point lights, bounced light and a sky colour, with progress, cancel and saved pictures. See `docs/POCKETLIGHT.md`, "Lightmap baker"

## 12.2.0 beta 76

- **Path tracing test** in Diagnostics: a small processor benchmark that measures rays a second on one thread and on all cores for 30 seconds. The result is in "Share report"

## 12.2.0 beta 75

- **Digit keys hold more symbols** (fractions, subscripts, maths, currencies, arrows). The plain hold symbol and the swipe-up symbol are the same as before
- **Shift in Persian, Arabic and Sorani Kurdish** now follows the standard layouts; in Persian, Arabic, Urdu, Pashto, Sorani, Uyghur and Sindhi a hold-and-release keeps the plain letter (the Shift character is one slide away)
- **Shaders:** optional `shadeLight` and `shadeFinish` functions in a shader file, with `toon.frag` and `pbr_lite.frag` examples in `docs/shaders/`
- **Normal map and environment picture** (`normalMap`, `envMap` in a material) for shader files, a real **cube map** for `envMap` (a 6:1 strip or a 4:3 cross picture), and the MCP tool `write_starter_shader`
- **Shaders in instanced groups:** solid objects that share a model, picture and shader file are drawn in one call now. If the phone refuses the instanced version they are drawn one by one, as before
- **Studio:** the material list of the shader editor has **Normal map** and **Env map** buttons

## 12.2.0 beta 74

- **Terrain noise for mods (`kb.fnl`, Lua and JavaScript):** FastNoiseLite is in the app now: OpenSimplex2, OpenSimplex2S, Cellular (Voronoi), Perlin, value and cubic value noise, with fractals (fBm, ridged, ping-pong) and domain warp. A mod makes a generator with `kb.fnl.create`, then asks for one value (`get`, 2D or 3D), a warped position (`warp`) or a whole grid in one call (`grid`, up to 262144 values; the one to use from QuickJS). The settings and the grid layout are in the section **Terrain noise** of POCKETLIGHT.md. `kb.noise` and `kb.noiseGrid` are unchanged; `kb.fnl` makes other numbers than they do. Check `kb.supports("fnl")`.
- **Plain Java, nothing to load:** no native library was added, so the APK grows only by the one Java file.
- **Licenses:** FastNoiseLite (MIT) is in the list on the About screen.

## 12.2.0 beta 73

- **Navigation meshes for bots (`kb.nav`, Lua and JavaScript):** a mod gives the engine its ground and its solid boxes, the engine bakes a navmesh on a background thread (Recast) and finds paths on it (Detour). A bot walks around walls and buildings, keeps its body away from corners and uses ramps and low steps, so it does not get stuck in one place. The calls are `create`, `addMesh`, `addBoxes`, `bake`, `status`, `find`, `nearest`, `randomPoint`, `walk`, `clear` and `destroy`; the manual is the section **Navigation meshes** of POCKETLIGHT.md. `kb.path` stays for the simple grid search. Check `kb.supports("nav")`.
- **Only the lean part of Recast:** only the Recast and Detour folders are in the app (no crowd, no tile cache, no debug drawing), and the library is loaded only when a mod asks for navigation.
- **Licenses:** Recast Navigation (zlib) is in the list on the About screen.

## 12.2.0 beta 72

- **The voice panel keeps what you said:** after the text is typed, the sentence stays in the big text of the voice panel for 4 seconds, so you can check it. This also works when your phone's speech service sends no live words while you talk. Live words still appear while you speak when the service sends them. If you pick another voice app with the chip, that app listens in its own window, so there are no live words from it.

## 12.2.0 beta 71

- **New voice panel (Material 3 Expressive):** the microphone is a big shape that morphs into another shape while you speak and breathes with the loudness of your voice. Soft rings spread around it, live bars run under the words, and the last word you said is highlighted. Every button gives a little spring when pressed, and the screens inside the panel slide and fade into each other.
- **Key width in the layout text:** `[a]` is a normal key and `[a:2]` is the key a, twice as wide (any number from 0.1 to 8, like `[a:1.5]`). A 4D key gets its width the same way: `[4D*1.5:12345]` is a 4D key 1.5 wide. Row height is still `@h=1.2` at the start of a line. **Whole layout as text** writes the widths back in this short form.
- **Choose the voice typing app:** tap the chip in the corner of the voice panel (it says **Auto** at first). The list shows **System default**, every voice keyboard you have enabled and every app with a speech window, for example Google. Pick one and the microphone uses it. If the chosen app does not open, the built-in recognition runs instead, so the microphone never stops working. Your choice is kept until you change it.
- **Your own colour and shapes:** tap the palette button in the voice panel. Pick an accent colour (or **From theme**), the shape of the microphone at rest and the shape it turns into while you speak. All shapes of the shape picker are there.
- **Smooth shape morphing:** any two of these shapes now blend into each other frame by frame. It is in the voice panel for now, and the code can be used for other buttons later.

## 12.2.0 beta 70

- **Snippets expand on space:** type a shortcut and press space, and your text is typed at once; no need to tap the suggestion any more. **Backspace right after** puts the shortcut back as the word you were typing, and the next space keeps it as it is, so you can still write the shortcut itself. Plugin shortcuts are still asked first, then your snippets. The text is typed exactly as saved. A snippet with `{cursor}` gets no trailing space and the cursor stops at the marker (backspace does not take that one back). Not used in password fields, and nothing is learned as a word. New switch **Expand on space** (Settings → Smart tools → Snippets, on by default); off = only the suggestion expands a snippet, like beta 63 to 69. The suggestion still works while typing the shortcut.

## 12.2.0 beta 69

- **4D keys:** one key with four swipes. `[4D:12345]` is tap `1`, swipe left `2`, up `3`, right `4`, down `5`. `[4D: [HOME][COPY][END][PASTE]]` is four commands (left, up, right, down) with no tap. Commands (`[DEL] [SPACE] [ENTER] [SHIFT] [GLOBE] [SLOT:2]` and all the editing ones) and signs can be mixed. The four small marks show on the key. Own keys can use `"dirs":["@HOME","a","b","c"]`.
- **The whole layout is three pages:** a blank line starts the next page (letters, symbols 1, symbols 2). `[]` and `{}` on their own are two plain keys. **Whole layout as text** now shows and saves all three pages at once.
- **Layout slots:** four saved layouts. Pick **Now / 1 / 2 / 3 / 4** in the layout editor, or put `[SLOT:2]` on a key (or on a 4D swipe) to switch at once. **Normal** brings the standard layout back; the slots stay saved.
- **Text styles:** 25 styles (bold, italic, bold italic, serif, script, fraktur, double, mono, bubble, dark bubble, square, brackets, small caps, wide, tiny, upside down, underline, double line, crossed, slashed, overline). **Selection** writes the selected text, or the word at the cursor, in the style; **Normal** takes styles off. **Typing** writes the letters you type in the style until you turn it off. Not used in password fields. It is plain Unicode text, so it works in any app.
- **Text style button instead of the microphone:** Settings → Appearance → **Text style button** (or choose **Text styles** in the right-button list). Hold it for voice input. With a style on, the button shows **Aa** written in that style. The panel grows out of the button with the panel animation you chose. There is also a **Text styles** button on the toolbar.

## 12.2.0 beta 68

- **Your whole keyboard layout as text:** Settings → Layout → **Whole layout as text**. Every line is a row of keys, so you can write any layout: `qwertyuiop` is ten keys, and special keys are `[SPACE:5] [SHIFT] [BACKSPACE] [ENTER] [SYMBOLS] [ABC] [PAGE] [GLOBE] [EMOJI] [GAP:0.5]` (the number after the colon is the width). The editor opens with the layout that is on the keyboard now, so you edit instead of starting from nothing. **Copy** and **Paste** buttons let you share a layout as text.
- **Row height:** `@h=1.2` at the start of a line sets that row's height. The keyboard's own height follows the number of rows and their heights.
- **Command keys:** `[HOME] [END] [LEFT] [RIGHT] [UP] [DOWN] [COPY] [CUT] [PASTE] [SELALL] [UNDO] [REDO] [TAB] [ESC] [FDEL] [WDEL]` (forward delete and delete word are new).
- **Your own key:** `{"label":"→","out":"->","w":1.5,"hold":["a","b"],"act":"COPY","shape":"pill","color":"#FF8800"}` sets the text on the key, what it types, its width, its hold symbols, a command, its shape (round, square, pill, sharp) and its colour. A key with its own colour keeps it in every theme.
- **Safe:** a mistake shows the line number and what is wrong, and nothing is saved until the text reads correctly. Plain letters keep their language hold variants. **Restore default** puts the normal layout back for that language and page only. While a text layout is on, the drag-and-drop key editor tells you instead of changing it.

## 12.2.0 beta 67

- **Fixed: pressed keys are no longer cut off at the top.** With a Flair panel style (Sprout and the other new ones) the key grid sat inside a box that cropped everything to its size, even at rest. A key of the top row grows and lifts when pressed, so its top was cut flat at the edge of the grid, as if the toolbar lay over it. The grid is now cropped only while a panel is moving; at rest nothing is cropped, so the key can lift over the toolbar. The other panels keep their crop.
- **A smoother press:** the key used to jump to 60% of the press and stop dead. Now it starts a third of the way in (so the finger still gets an answer in the first frame) and settles in with a soft spring.
- **A livelier release:** every built-in press animation (Shrink, Jelly, Spring, Sink, Jump, Squash, Tilt) lets go with a little rebound instead of a dead stop.
- **Three new press animations:** **Silk** (a soft, deep press with a gentle settle), **Rubber** (squashes wide and flat, then wobbles back) and **Float** (the key rises under the finger).
- **Hold feels alive:** while you hold a key that has variants, it slowly sinks a little deeper, like a spring-loaded button being charged. When the variants open, the key lets the charge go with a bounce. A normal release springs back from the deeper point. Nothing changes when the press animation is off (power saving).
- **The variants open like a fan:** they come out of the selected bubble and spread to their places with one spring (the far ones start later and travel further), and the highlight starts on the selected bubble instead of sliding in from the first. The preview bubble of a plain press now rises out of the key with a softer pop.

## 12.2.0 beta 66

- **The Studio follows the AI at once:** when the MCP saves a file, adds or moves an object or undoes a change, an open PocketLight Studio reads the project again, so the scene, code and Project panel update without closing the Studio. An open scene file is rebuilt from the new text. Unsaved edits in the Studio are kept and a note is shown instead of overwriting them.
- **View distance on the toolbar:** a **View** button cycles Auto (the quality tier decides), 100, 250, 500, 1000 m and no limit. It wins over the scene's own `drawDistance` and the tier's cut (Low cuts at 100 m), only while the Studio is open.
- **What you play shows in the Studio:** opening the Studio after playing a game on the phone starts the Scene tab from the state the game left, while the project is unchanged. Play and Stop in the Studio still start from the first state. A new **Reset scene** toolbar button puts the scene back to its first state (Save writes the scene as shown, so reset first if you do not want the played state saved).

## 12.2.0 beta 65

- **Voice Acting in PocketLight:** a **Voice** button on the Plugin Studio toolbar, next to Sound, with a red number for the lines that wait. The AI (over MCP) is the director: it sends a line and a delivery note. You are the actor: hold the red button and say it in your own voice (nothing is generated or cloned), play the take back, then Retake or Keep. A kept take is saved as `sounds/voice/<name>.wav` in the project and the project is saved, so `kb.playAudio` finds it. The panel is landscape, dark, with a live wave while you record and the length, peak and loudness of the take.
- **MCP:** four new tools. `voice_line` sends one line or up to 12, `voice_status` shows what the user did (it can wait for the next change), `voice_feedback` puts a note from the director under a take, `voice_clear` empties the panel. The AI cannot hear, so takes are measured (length, peak, rms, clipping, a level word) and the notes say to judge only the numbers. No Write switch is needed; team slots need the assets permission (`voice_status` is open).
- **Safe by design:** a take is only in memory until Keep, a name that is already a file in the project is refused unless `replace` is true, a take is cut at 20 seconds, and recording uses its own microphone handle that does not touch plugins listening with `kb.audio`.

## 12.2.0 beta 64

- **New icon set, on by default:** the toolbar, the keys and the icon settings list now use one Expressive drawing style: a bold round-ended outline with a soft second tone behind it, in the colour of your theme (so every theme and every pressed state keeps working). Settings gear is a wavy cookie, like the badges of the app.
- **A small spring move on every press:** shift lifts, backspace wiggles, the globe spins, enter and go nudge, search and mic pop. It plays when a key is pressed or a toolbar panel opens. A switch (Animate icons) turns the moves off.
- **Old look is one switch away:** Settings → Toolbar, emoji & icons → Icon look → Expressive icons off brings back the Google Material icons. Your own pictures and plugin icons still come first in both looks.
- **Three icon slots added:** Fix text, Text editing and Floating keyboard can now be replaced like the other icons. Text editing and Floating keyboard no longer show an empty circle in the toolbar order list.
- **Plugins:** `@translate`, `@search`, `@mic`, `@clipboard`, `@emoji`, `@gif`, `@settings`, `@heart`, `@send`, `@check`, `@edit`, `@magic`, `@language`, `@extension` follow the icon look, and `@helmet` is new. Other `@names` keep their Material icon.
- **Emoji panel tabs keep real emoji,** in the style you chose; the new drawings show for them only in the settings list.

## 12.2.0 beta 63

- **Snippets (Settings → Smart tools):** your own text shortcuts. Type the shortcut word and the suggestion strip offers the text; tap to replace the word. Fields: `{date}` `{time}` `{datetime}` `{clipboard}` `{newline}` `{random:a|b|c}` and `{cursor}` (where the cursor stops; no trailing space then). Add, edit and delete in an editor, copy all to the clipboard and paste them on another phone, kept by the full backup, not learned as words, one switch. Plugin shortcuts win over snippets, snippets over Android's personal dictionary.
- **Always on in PocketLight:** sort solid objects by material, the material buffer for instanced groups (plain uniforms still used if the phone refuses it), model triangle order for the GPU, and lower detail for far objects (`lod: false` still keeps a scene at full detail). Their four switches are removed from Diagnostics and the old stored values are forgotten once.

## 12.2.0 beta 62

- **Smoother key vibration:** a key press is a short pulse with a soft start and a quick fade, not a flat square pulse. Rounder and less buzzy at the same strength. Applies to the Custom feel (the sliders still work), the key-up buzz, and the Click, Tick and Strong feels on Android 9 and older. Phones whose motor has no strength control keep the flat pulse.
- **Vibration starts first:** it runs before the key sound is prepared, on a higher-priority thread, and the pulse is built once per length and strength.
- **Bangla digits with Shift:** on the Bangla layouts the number row types ১ ২ ৩ ৪ ৫ ৬ ৭ ৮ ৯ ০ with Shift and English digits without it.
- **Bangla full stop "।":** hold "." and let go to type it (also under a hold on "?123" when the punctuation keys are hidden). "." stays one tap away.

## 12.2.0 beta 61

- **Models are put in GPU order when they load:** every model part passes through meshoptimizer (vertex cache and vertex fetch ordering) on its way to the GPU. The picture is the same, with fewer vertex shader runs and memory reads. See-through parts and the model editor's view are left alone.
- **Lower detail for far objects:** a part of 200 or more triangles gets copies with about half and a fifth of the triangles, made on the same vertices. An object that covers under 16% (then 7%) of the screen height draws from a copy; zooming in brings the detail back. `lod: false` in the scene options turns it off for a scene.
- **Two switches in Diagnostics** (both on), a line in the report, and `model_info` shows what a model gets in the game. `kb.supports("sceneLod")` for plugins.
- **Not a fix for slow scripts:** this lowers GPU work. A scene held back by the script side does not get faster.

## 12.2.0 beta 60

- **PocketLight has no fixed limits any more:** the caps on objects, models, project files and instanced groups are removed. What a plugin may hold depends on the phone's memory, like in Unity.
- **Memory budget per plugin:** an eighth of the phone's RAM (128 MB to 1 GB), counted from scene objects, models and pictures on the GPU and the Lua heap.
- **Out of memory stop for plugins:** a plugin that reaches 95% of its budget is stopped and switched off, the keyboard keeps running, and a notice opens with the text "Out of memory click for more details or contact the developer of this plugin". Tapping it shows the plugin, the memory by kind and what tipped it over.
- **Memory line in `read_perf`** and a Plugin memory block in the diagnostic report, with "close to the limit" from 80%.
- **Sorting 3D objects by material** and a **material buffer** for instanced groups (OpenGL ES 3.0), each with a switch in Diagnostics.

## 12.2.0 beta 58

- **Floating bar colours back to the Plugins page look on every page:** soft bar, open tab in the accent colour, keyboard button in the accent container.
- **Fixed squeezed switches on Vibration and sound and on Gestures:** the two switches under the vibration sliders had text running one letter per line, and Finger trail lost its card.

## 12.2.0 beta 57

- **The new layout on every page with the floating bar:** no tinted boxes around sections, bigger section names, and grouped rows instead of the big switch tiles.
- **New floating bar colours:** dark bar, bright pill, butter-yellow keyboard button.
- **Bigger page titles**, rows that squish when pressed, and two big number cards in Typing stats.

## 12.2.0 beta 56

- **Try the keyboard from the floating bar.** On pages with the bar, a button beside it opens the test field, so the field no longer takes room at the top.
- **Hero cards** on Languages, Gestures and Typing stats, with a slowly turning cookie.
- **Calmer switch tiles** that burst into dots when turned on.
- **Languages** got the floating bar, and long page titles wrap instead of being cut off.

## 12.2.0 beta 55

- **The preview is now a real keyboard with your effects.** Shockwave, typing glow, ambient glow, tilt parallax, key push and the key popup all work in it. Side padding and floating size show too.
- **No more drawn picture.** The "Try typing" switch is gone: the preview is always live (a plugin theme still has its own preview).
- **Vibration and sound** got the live preview.
- **Gestures, Suggestions, Vibration and sound, Toolbar:** the new floating bar, moving waves and springy controls.

## 12.2.0 beta 54

- **Size and position, Keys & font, Animations, Extra effects: floating bar.** The tabs moved from the top into a floating bar at the bottom; the open tab grows and each has its icon. The bar hides while the keyboard is up.
- **Pinned preview.** The keyboard preview now stays above the settings on Size and position, Keys & font and Extra effects. Extra effects also got a field to try the keyboard.
- **Less clutter.** The intro card at the top of these pages is gone.
- **Moving wave sliders.** The waves on these pages flow, and the small tile sliders got a handle.
- **Springy controls.** The icon of a switch spins when you turn it on, and the picture of the chosen option wobbles.

## 12.2.0 beta 53

- **Settings home: floating dock.** A small dark bar with five round buttons (Home, Look, Input, Tools, App) jumps to a group of the menu. The button of the group you are in grows to show its name. It hides while you scroll down and comes back when you scroll up, and it stays out of the way while the keyboard is up.
- **Settings home: round search button on the dock.** It scrolls to the top and opens the search; while the search is open it turns into a squircle with a cross that closes it.
- **Settings home: animated icons.** The icons keep their Material shapes, and each one has its own move: the palette wiggles, keys hop, Animations turns round all the time, Languages flips, Vibration shakes, Custom key positions and Gestures slide, Diagnostics swings. A move plays when you press a card, and one icon at a time plays by itself. Nothing moves when Android's animations are turned off.

## 12.2.0 beta 52

- **Floating toolbar** on Plugins and Colors, with a floating + button for adding plugins.
- **Flat layout:** no intro card, jump chips or cards inside cards on those pages.
- **Plugins:** PocketLight and PocketKey side by side; rows are tight groups that round out when on.

## 12.2.0 beta 51

- **Plugins: one "Add plugin" button.** File, link, Studio, clipboard and examples spring out of it.
- **Plugins: search and an All / On switch.** Benchmarks and tests are folded into their own group; "How plugins work" moved to the bottom.
- **Plugins: cards pop in** one after another.
- **Colors: key and accent colors are shape tiles** that wobble when pressed.
- **Colors: new Style tab** for shapes and main menu cards. "Colours" is now spelled "Colors".

## 12.2.0 beta 50

- **The panel goes to where its button is now.** Closing a panel takes it back to the button's place at that moment, also after the toolbar was scrolled or the buttons were moved. A panel opened another way goes to its toolbar button too.
- **No button on screen: the panel fades.** When the button is scrolled away, hidden or not on the toolbar, the panel fades in and out slowly instead of growing out of a place that is empty.

## 12.2.0 beta 49

- **No opening animation when Android repeats "show" for a keyboard that is already on screen.** A tap on a text field no longer makes the keyboard shrink into the corner and grow back.
- **Window events in Diagnostics.** The Diagnostics report lists the last 40 keyboard window events (shown, hidden, input started or finished) with their times.

## 12.2.0 beta 48

- **The panel grows out of the colour of the button.** The shape that grows out of a toolbar button or the emoji key starts in that button's own colour, so no orange block appears over the button when a panel opens or closes.
- **No new opening animation when a text field is tapped.** When Android hides and shows the keyboard again right away, the keyboard stays as it is instead of shrinking into the corner and growing back.

## 12.2.0 beta 47

- **Everything moves at the same time.** The whole panel is scaled to fit the growing shape (it is no longer cut off by a window), the button's colour fades out as the panel fades in, and the keys fade under the panel as it opens and back in as it closes.
- **Smoother.** These six styles keep their spring from bouncing the panel's edge in and out, closing no longer lingers as a block over the button, and the opened panel is drawn plainly, with no clip, so no light line shows at its edge. Closing takes at least 240 ms.

## 12.2.0 beta 46

- **Panels grow out of the button you tapped and go back into it.** The clipboard, emoji, plugin, GIF and text editing panels, and the emoji key on the keyboard, now open from the button's own shape and close back into it (the iOS 26 and HyperOS 3 way), when the panel animation is one of Bloom, Iris, Corner, Sprout, Balloon or Spin pop. The other 24 styles keep their own movement.
- Closing takes at least 220 ms so you can see the panel go back into the button. If the button is not on screen, or the keyboard was hidden while the panel changed, the style plays its normal animation.

## 12.2.0 beta 45

- **Softer static frosted glass.** The keyboard picture was blurred so strongly that a busy photo turned into flat grey. Shapes now stay visible.
- **Frost the panels** is a new switch, off by default. The clipboard, emoji, plugin and text editing panels and the paste offer show the frozen blur of the picture. It needs a theme.
- **Less drawing for glass keys.** Below Android 13, a glass key at rest is now drawn once into a picture and reused, instead of being drawn again in every frame. Pressed keys are drawn live.

## 12.2.0 beta 44

- **Bouncy styles no longer swell and get cropped.** A spring that overshoots (Sprout, Balloon, Jelly and the other playful styles) could push a panel to about 14% bigger than its size, and the panel cut off the edges ("lipboard"). Growing now stops at 4% past the normal size; the bounce in position and tilt stays.
- **Less ghosting when panels change.** The new panel fades in about twice as fast, so the keys under it do not show through it for long. The same goes for the keyboard opening.
- **Static frosted glass reaches the glass containers.** The glass keys and panels now freeze at the blur you chose, and the keyboard rebuilds it when you change the switch or the slider (it did not watch them before).
- **Frost the toolbar** and **Frost the plugin panel** are new switches under Static frosted glass. They show the frozen blur of the picture under the toolbar and under the "What plugins can reach" panel. They need a theme with glass; without one nothing changes.
- **Frosting no longer stops the keyboard.** The blur of the picture is made off the main thread and kept for the next time the keyboard opens.

## 12.2.0 beta 43

- **Model editor: cut and join.** In the Parts tools, pick a part, choose a second one under **With**, then press **Subtract**, **Join** or **Intersect**. Use it for windows and hatches.
- Both parts must be closed shapes. An open shape (a plane) is refused and nothing changes.
- The result keeps its colours, is made of triangles and goes to the chosen part. Unwrap again after it.
- MCP: `mesh_edit` has a `boolean` step. The work is done by Manifold 4.0.0 (Apache-2.0).

## 12.2.0 beta 42

- **Model editor: Decimate.** New modifier with three buttons in the Modifiers list: 75%, 50% and 25% of the triangles stay. Each colour of a part is reduced on its own and its border does not move, so no gap opens. A round shape may keep more than the share. Unwrap again after it.
- MCP: `mesh_edit` step `modifier` accepts `type` `decimate` with `ratio` from 0.05 to 0.95. The reduction is done by meshoptimizer (MIT).

## 12.2.0 beta 41

- **Model editor: xatlas UV packing.** Unwrap now turns and places the islands with xatlas. The unwrap message says which packer ran.
- Islands are cut as before, and saved layouts and paint are unchanged until you unwrap again.

## 12.2.0 beta 40

- **Model editor: cylinder sides.** Choose 8, 12, 16, 24, 32, 48 or 64 sides (8 stays the default).
- **Model editor: bigger meshes.** The limit goes from 10,000 faces to 20,000 (about 40,000 triangles of four-sided faces). Project files are still limited to 4 MB, so a painted or camo model reaches that sooner.
- **Model editor: big meshes.** Above 4,000 faces there are no edge lines and, over the lit picture, only picked faces are outlined; above 5,000 faces undo keeps 15 steps.
- **MCP: `mesh_edit`** `add` takes `sides` (3 to 64) for a cylinder.
- **Model check:** a warning above 140,000 triangles.

## 12.2.0 beta 39

- **PocketLight Studio: flicker warning.** A small badge at the top left of a scene says how many objects share a surface with a different looking object (z-fighting, which flickers and can add lag). Tap it to see some of the pairs.
- **MCP: `scene_flicker`** gives an AI the same numbers, the pairs and the worst objects. Read-only.
- **Model editor: UV unwrap.** The new Paint tab has **Unwrap**: the faces are cut into islands that face the same way, laid out in a square picture of 128, 256 or 512 pixels, and the colours the faces have are painted into it, so the model looks as before. The layout is saved in the mesh file (`uv`).
- **Model editor: texture painting.** A finger paints the model, or the picture panel in the corner, with a round brush from 1 to 16 pixels in the palette colours. **Fill picked faces** and **Undo stroke** are there too. The picture is saved as `models/<name>.paint.png` and goes into the `.glb` as the base colour picture. A part with camo keeps its camo.
- **Model editor: bones.** The new Bones tab makes bones (a head, a tail and a parent bone), moves them with the Step buttons, binds a part to one bone and sets how soft the pull of a bone is. With bones the `.glb` is a skin: every point follows up to four bones, with weights from the distance to each bone, and the keys of bones in the Animate tab play in games.
- **MCP: `mesh_edit`** has the new steps `unwrap`, `tex_fill`, `tex_dab`, `tex_remove`, `bone`, `delete_bone`, `bind` and `smooth_bones`, and `key`, `delete_key`, `clear_track` and `copy_pose` take `bone`. `mesh_info` lists the picture and the bones.

## 12.2.0 beta 38

- **Model editor: modifiers.** Mirror, Array, Solidify, Subdivide (flat or smooth) and Camo stay on a part as a list, so they can be taken off again. The Lit view, the saved `.glb` and the MCP pictures show the result; **Apply** makes it real faces. Faces stay as you made them in the file.
- **Model editor: camo.** A camouflage picture (woodland, desert or winter, a new pattern with one tap, the size of one tile in units) is laid over a whole part with UV coordinates and saved inside the `.glb`, in the plain and in the rigged file.
- **Model editor: Knife, Bridge and Merge.** Knife cuts a face between two points or two edges. Bridge joins two faces with the same number of corners by a ring of faces. Merge joins points that are closer than a distance (the doubled points that Mirror and Array leave).
- **Model editor: handles on points.** With Pick: Points the Move, Turn and Scale handles work on the picked points, so one corner can be dragged along an axis.
- **Model editor: easing for clips.** Each key can move to the next one linear, smooth, in, out or step. The `.glb` plays the same.
- **Model editor: Copy pose, Paste and Paste mirrored** in the Animate tab, and **Loop cut** (pick one edge and cut the strip of four-sided faces that it crosses).
- **MCP: `mesh_edit`** has the new steps `modifier`, `remove_modifier`, `clear_modifiers`, `apply_modifiers`, `knife`, `bridge`, `merge`, `copy_pose` and `loop_cut`, and `ease` on `key`. `mesh_read`, `mesh_render` and `mesh_view` show the part with its modifiers applied, and `mesh_info` lists them.

## 12.2.0 beta 36

- **PocketLight Studio: the Running scene page scrolls again.** In landscape the map picture was as tall as the screen and took every swipe. It now keeps to 60% of the screen height and sits in the middle; a swipe beside it scrolls the page.
- **PocketLight Studio: the docked editor gives the scene its height.** The Project strip starts closed (the **Project** tab opens it) and a new **Full view** tab hides Hierarchy, Inspector and Project so the scene fills the screen.
- **PocketLight Studio: less lag.** Scene and map pictures were started on every camera tick and piled up. Now only the newest picture is made; older ones are dropped before they start.
- **Diagnostics: Full resolution in PocketLight scenes.** A new switch draws scenes made with `kb.scene` at 100%: the scale the game asked for counts as 1 and the resolution governor, the heat and the quality tier cannot step it down. Other layers are not touched. The report says when it is on.
- **Model editor: clips are saved in the `.glb`.** A model with clips is written as a rigged file (one joint per part, pivots kept), so a game can play the clips by name with `anim` (see the animation reference in `docs/POCKETLIGHT.md`). A model with no clip is written as before.
- **MCP: `mesh_read`** describes a mesh as numbers for an AI that cannot see pictures: size, every part with its box, pivot and parent, checks (floating parts, parts buried in another, inside-out faces, left against right) and what each part covers of the front, right and top views, with a letter picture of each view.
- **MCP: `mesh_render`** draws the mesh lit by the engine's lights and answers with a PNG (an MCP image block) and the same numbers as `mesh_read`. A tool result can now carry an image.
- Not compiled, not run and not tried on a phone: the build on GitHub does that. New code: `StudioRenderGate.kt`, `MeshRead.kt`, `McpMeshRead.kt`, `MeshGlbAnim.kt`. No new unit tests. `docs/MCP.md` was written by hand in the format of `McpDocs.render`; if `McpDocsTest` in `test-mesh.yml` shows a difference, copy the text it prints into the file.
- Not in this beta: easing curves, copy pose and mirror for clips, loop cut, knife, merge, bridge, subdivide, modifiers, UVs and textures, drag handles for points.

## 12.2.0 beta 35

- **Model editor: the lit view is drawn by the GPU.** The picture now comes from the same GL scene renderer the keyboard and the games use, on a thread of its own, with the sun, a fill light, ambient light and the sun's real shadow. The **GPU view** button switches it off and **Shadow** switches the shadow off. If the GPU view cannot start or draws nothing in five seconds, the editor says why and shows the beta 34 CPU picture instead.
- **Model editor: pick Points or Edges.** **A tap picks: Faces, Points, Edges.** Points and edges can be moved by the Step, points can be welded, and **Delete faces** removes the faces that use the picked points. With many points only the ones of the picked faces are shown.
- **Model editor: Bevel.** **Bevel edges** cuts picked edges into a slanted strip as wide as the Step row. **Sharp edges** and **Outline** under Bevel do it for the sharp edges of the picked faces (every face when none are picked) or for the outline of the picked faces. An edge needs two faces, and both of its ends must meet three faces (the edges of a box); the others are left and counted.
- **Model editor: Bake shadow.** Darkens corners and gaps in the face colours (strength 0.5, 1 or 1.5; picked faces or all). The shadow is in the saved model and costs nothing in the game. Undo takes it back.
- **Model editor: Animate tab.** Clips with keys on the parts: Length (0.5 to 4 s), Loop, Play with speed 0.5x, 1x or 2x, a time slider, move, turn and scale of the chosen part by a tap, Key here, Delete key, Close loop, Clear part, Delete clip. The view shows the pose of the clip. A part sits on its parent, so a turret follows the hull and also turns by its own keys. Clips are saved in the `.mesh.json` file and are not in the `.glb` yet (a game cannot play them).
- **MCP: `mesh_edit` has new steps:** `bevel`, `shadow`, `move_points`, `weld`, `delete_points`, `clip`, `key`, `delete_key`, `clear_track`, `delete_clip`. Clips survive later `mesh_edit` calls. **`mesh_info`** lists the clips and, with `points: true`, the numbered points. **`mesh_view`** has `clip` and `time` and draws the pose.
- Not compiled, not run and not tried on a phone: the build on GitHub does that. The GPU view (`MeshGl.kt`) and the editor screen need a test on the Redmi 9C. No new unit tests; the existing mesh tests and `McpDocsTest` run in `test-mesh.yml`.

## 12.2.0 beta 34

- **Studio: the scene tabs take less room.** The row "Running scene" and the maps (a project with map files) was a row of big chips with a tall touch margin. It is now one thin strip of small tabs, the same as the docked editor's, so the scene and the viewport get the space back.
- **Model editor: Inset.** Every picked face gets a smaller copy inside it, joined to the old edges by a ring of slanted faces. **Raised** pushes the copy out by half a step, **Sunk** pulls it in, **Flat** leaves it level, and the border is as wide as the Step row. It makes armour panels, hatches and raised plates, and the slanted ring catches the light like a bevel. The copies are picked afterwards, so Inset can be tapped again. A face too narrow for the border gets a smaller one.
- **Model editor: Edge lines.** A light line along every edge where two faces meet at more than 35 degrees. It shows in the editor only and has a button to switch it off.
- **Model editor: Lit.** The model can be shown the way the game draws it. The mesh is written as the same `.glb` that Save writes, read back by the engine's own model loader and drawn by the engine's scene renderer with a sun, a weak fill light and ambient light. The picture lies under the editor's lines, handles and picked faces and is made on a thread of its own; the flat faces show until it is ready. Buttons: **Lit**, **Sun** (the light stays where it is in the world) and **Camera light**. It is the engine's CPU renderer (the one of the Studio's quick preview), not the GL one of the keyboard, so there are no shadows, pictures or shaders yet.
- **MCP: `mesh_edit` has an `inset` step** (`width`, `depth`). **`mesh_view` has `mode: lit` and `light`** (`sun` or `camera`).
- Tested here on a plain JVM (Kotlin 2.0.21): `MeshEditTest`, `MeshGizmoTest`, `MeshInsetTest`, the new `MeshLitTest`, `MeshViewsTest` and `McpMeshToolsTest` pass. The editor screen (Compose) and `McpDocsTest` were not compiled or run here: the build on GitHub does that. `docs/MCP.md` was updated for `mesh_view`. Not in this beta: a true bevel of a single edge, baked shadow, and the GL renderer in the editor.

## 12.2.0 beta 33

- **Model editor: views.** New View buttons look at the model from the Front, Back, Left, Right or Top without perspective, or from an angle (Iso). **Flat** switches the perspective off in any view. Orbit, Pan and Image choose what one finger does, and two fingers pinch to zoom. The Top view looks straight down.
- **Model editor: handles.** Picked faces get handles you drag: arrows to move, rings to turn, boxes to scale (the middle box scales all three axes). Snap uses the Step row, the Turn degrees and 10 %. One drag is one undo step. A finger that lands on a handle does not turn the view.
- **Model editor: reference picture.** Pick a drawing from the phone (the Leopard sheet, for example) and trace it in the flat views. Each view keeps its own place and size, the Image button moves it, two fingers resize it, and 25, 50, 75 and 100 % set how strong it is. It is not saved with the mesh.
- **MCP: `mesh_view`.** An AI draws a text picture of a mesh from the front, back, left, right, top or iso, in light and dark or with the letter of each part, so it can check what `mesh_edit` built. Read-only.
- The new code is covered by unit tests (`MeshViewsTest`, `MeshGizmoTest`, `McpMeshToolsTest`); `docs/MCP.md` and `docs/POCKETLIGHT.md` were updated. They were not compiled or run here: the build on GitHub does that. The lit preview in the real engine is not in this beta.

## 12.2.0 beta 32

- **Model editor: Turn.** The mesh editor can rotate the picked faces by 5, 15, 45 or 90 degrees a tap round x, y or z, round the middle of the picked faces. A box turned round x becomes a sloped plate, the shape the Leopard's front armour needs.
- **Model editor: Mirror.** A copy of the picked faces goes across the x, y or z plane through the origin. The copy is a mirror image whose faces still look outwards, points on the plane are shared so the two halves join without a seam, and the copy is picked afterwards.
- **Model editor: Array.** 2, 3, 4 or 8 pieces in all of the picked faces, each one step further in the direction you tap (the Step row sets the distance). One road wheel and an array of 8 is one side of a tank.
- **Model editor: parts and pivots.** A part is a named group of faces with a pivot, and a model always has the part `body`. The Parts block has a chip for each part (it picks the part's faces), **New part** (from the picked faces), **Move picked here**, **Pivot** (middle, bottom or origin of the part) and **Sits on** (the parent part, never a loop). New shapes go into the chosen part, tapping a face chooses its part, and a pivot shows as a small cross (orange for the chosen part). Moving, scaling or turning every face of a part moves its pivot with it. Up to 32 parts.
- **The .glb has a node for each part.** A model with parts becomes a tree of nodes: a node sits at its part's pivot, the parent part is the parent node, and all parts share one material for each colour. A model with one part is one node as before, so old meshes and old `.glb` files are unchanged. The `.mesh.json` file keeps the parts, and an older file without parts opens as one part called `body`.
- **MCP: `mesh_edit`.** An AI can now build and change a mesh with a list of up to 200 steps: `add` (a shape with a size, a place, a turn, a colour and a part), `select`, `move`, `scale`, `rotate`, `extrude`, `paint`, `delete`, `mirror`, `array` and `part` (name, pivot and parent). It saves the `.mesh.json` and the `.glb` beside it like Save in the editor, names the failing step and saves nothing when a step fails, and never replaces a `.glb` the editor did not make. It needs the Write switch and the assets permission. `mesh_info` now lists the parts.
- The new code is covered by unit tests (`MeshEditTest`, `McpMeshToolsTest`), `docs/MCP.md` and `docs/POCKETLIGHT.md` were updated. They were not compiled or run here: the build on GitHub does that.

## 12.2.0 beta 31

- **Tick recorder.** A new always-on recorder (`PerfTicks`) writes down how often a game's script runs and what a run costs. For every tick of the `frame` event: the time since the tick before, the step the ticker chose, the cost, how much of it was the `kb.scene` call and how much the rest of the script, and whether a rest after a slow tick held it back. For every `kb.scene` call: its time, the objects it carried and how many were new. Once a second it reads the app's allocation counter, so the allocation per second and per tick can be read (a phone without the counter shows "not measured").
- **Why the scene updated 15 times a second.** The beta 30 report of a game showed a new scene every 66 ms. That is one step of `ScriptFrameTicker`, which runs the scripts at 60, 30 or 15 ticks a second by their smoothed cost (steps at 6 ms and 14 ms). The tick recorder now measures the step and the cost, so the verdict can say whether the ticker's own throttle holds a game back. Beta 31 only measures; no step was changed.
- **Verdict and report.** The tick lines end the `read_perf` verdict, and a new "Script ticks" block follows the "Bottleneck finder" block of the diagnostic report. `read_perf` has a new view, `ticks`, with one row per second. `mark_perf` with `reset` empties the tick recorder too.
- **All layers.** With two layers or more the verdict adds what they cost together and names a layer that draws no objects but keeps its thread busy.
- **Fewer new objects for a list of `objects`.** A script that sends `objects` as a list (it replaces every object) made a new object, with its default position, rotation and scale, for every entry of every push. An id the list names again is now read into its old object (`SceneObject.recycle`), which is set back to the defaults first, so the scene is the same as before. The tick recorder counts such an object as read again, not as new. A script that sends `objects` as a map of ids, which patches the objects in place, is not affected. Covered by `SceneRecycleTest`.
- **Fixed: screen label.** The layers block called a layer "not on the game screen" whenever its last frame was drawn off the game screen, so a report shared after closing the game was wrong. It now says where most of the frames were drawn.
- **Height map import.** A grey picture becomes a terrain: black is the lowest ground, white the highest. In the Studio's Terrain panel, Import height map picks a picture from the phone and adds the terrain to the open scene file, with the size, detail and highest point chips deciding the result. An AI does the same with the MCP tool `import_heightmap` from a picture of the project (size, points, black and white heights, invert, smoothing).
- **Terrain from MCP.** `make_terrain` makes hills, flat, island or valley land, `edit_terrain` raises, lowers, smooths and flattens it with strokes, and `terrain_info` reads it back: size, heights, the steepest slope, a small picture of the land in digits, and the height, slope and normal at chosen points. `import_texture` puts .png, .jpg and .webp pictures into a project as base64. The three terrain tools belong to the scenes permission and `import_texture` to the assets permission.
- **One picture over the whole terrain.** A terrain file can say `"uv": "stretch"`, so a ground picture covers all of it instead of repeating every 8 metres. The Terrain panel has a chip for it and the MCP terrain tools take `uv`.
- **Slope and normal for scripts.** `kb.terrainNormal(path, x, z, place)` returns the unit normal `{ x, y, z }` of the ground and `kb.terrainSlope(path, x, z, place)` its slope in degrees, both smooth between the grid points and nil outside the terrain. `kb.supports("terrainNormal")`.
- The new code is covered by unit tests (`PerfTicksTest`, `PerfRecorderTest`, `TerrainImportTest`, `McpTerrainToolsTest`), `docs/MCP.md` and `docs/POCKETLIGHT.md` were updated. They were not compiled or run here: the build on GitHub does that.

## 12.2.0 beta 30

- **Flight recorder.** Every frame a 3D layer draws is now recorded, with no switch to turn on: the gap, the draw time, where the GL thread spent it (scene collect, sort and group, scene snapshot, buffer swap), draw calls, objects, resolution, heat and the idle passes of the loop. Each layer keeps a histogram, one row per second for the last 5 minutes (with heap and garbage collection) and its 24 worst frames, each with a cause.
- **Bottleneck finder.** A verdict in plain words from those numbers: GPU, CPU scene preparation, draw calls, the script, or a steady frame cap, with what to change first. It is the new "Bottleneck finder" block of the diagnostic report.
- **Fixed: missing 3D frames.** The loop reset its timer after every idle pass, so the "3D frames" line dropped the frame after each one. A game that updates the scene less often than the display refreshes showed almost no frames. Now every frame counts, and a still scene (a gap of 100 ms or more after idle passes) is counted apart as `still-scene waits`, never as a slow frame.
- **MCP: `read_perf`, `perf_objects`, `mark_perf`.** An AI that plays blind can now see. `read_perf` gives the verdict, the layers, the worst frames, a timeline or the whole diagnostic report in parts. `perf_objects` switches the per-object cost measuring on and off and names the objects that cost the most. `mark_perf` writes a note on the timeline and can empty the recorder for a clean run. All three are read-only and need no Write switch. `play_project` and `stop_project` mark the timeline themselves, and the server instructions tell an AI to call `read_perf` when a game may be slow.
- The new code is covered by unit tests (`PerfRecorderTest`), `docs/MCP.md` and `docs/POCKETLIGHT.md` were updated. They were not compiled or run here: the build on GitHub does that.

## 12.2.0 beta 29

- **MCP: `search_files`.** An AI can now find text in a project without paging through a whole script. It gives every match as `path:line: text`, with 0 to 3 lines of context, a regular expression option, a path prefix and a limit on the results. It needs no Write switch. Before, finding one edit spot in a 3,000 line script meant reading all of it.
- **MCP: big files in pieces.** `write_file` takes `append` and `partial`. The first piece is a normal write, each next piece has `append` true, and every piece except the last has `partial` true: a partial piece is saved without the syntax or JSON check, and the last piece checks the whole file. The answer gives the length so far. A 160 KB map no longer needs hand-built anchors.
- **MCP: read a one-line file.** `read_file` takes `from_char` and `max_chars` and answers with `# <path> chars A-B of N version V`. A map saved as one line could not be read back, because paging by line cannot split a line. The too-big error now points to this.
- **MCP: several edits in one save.** `replace_in_file` takes `edits`, a list of `old_str` and `new_str` pairs. They are applied in order, the script is checked once at the end, and if one edit fails nothing is saved. Changes that only compile together can now go together.
- **MCP: arguments sent as text.** Some AI apps send a tool's `arguments` as a JSON string instead of an object, and the call then looked empty. The server now reads both, and also `edits` sent as a string.
- The new code is covered by unit tests (`McpSearchAndEditTest`) and `docs/MCP.md` was regenerated. They were not compiled or run here: the build on GitHub does that.

## 12.2.0 beta 28

- **MCP: play in the background.** A new switch on the MCP page, **Play in the background** (off by default, saved). With it on and no Studio open, `play_project` runs the project with no screen for up to 30 s and `stop_project` ends it. It still needs Write, and the project must be on. Nothing is drawn: have the script `kb.log` what you want to check. Opening the Studio during a run ends it.
- **MCP: `read_docs`.** An AI can read the manuals inside the app one section at a time, or search them: `plugins` (the API), `rendering` and `pocketlight` (the file formats). It needs no Write switch.
- **A rendering wiki, `docs/RENDERING.md`.** How the engine draws a frame: order of passes, lighting formulas, shadows, instancing, limits, quality tiers and what the engine does not do.
- **The server instructions** now say that PocketLight uses Jolt Physics, that +Y is up, and to call `read_docs` before guessing.
- **Manual fixes.** A scene holds up to 4096 objects and 32 models (the text said 2048 and 16).

## 12.2.0 beta 27

- **Safer Sound Lab, for AIs that cannot hear.** Noise is now capped at 0.7 (0.9 for a whoosh) and its filter at 2400 Hz, so a sound can no longer turn into the static of a TV with no signal, whatever an AI asks for. The Noise slider in the Studio is capped the same way. Two new presets, **Powerup** (four rising steps) and **Whoosh** (filtered noise that swells and fades), are buttons in the SFX maker and types of `make_sfx`.
- **Waves from an AI are smoothed.** A `wave` sent to `make_sfx` is rounded off first and is refused when it crosses zero more than 40 times in a cycle (that is static, not a tone). `harmonics` and `shape` are not changed.
- **A better noise check.** `sound_info` and the answer of every sound tool now warn about harsh, hissy sounds (a lot of high frequencies), not only plain noise.
- **MCP: `remix_sound`.** Put ready-made WAV files in the project's `sounds/` folder and an AI can remix them without hearing anything: it takes one sound, changes its pitch (0.5 to 2) and volume (0 to 2), can lay a second sound over it (`layer`, with its own pitch, volume and delay) and saves a new file. The sources are not changed and the result is cut to a peak of 0.95, so it cannot clip.
- **MCP: `import_sound`.** An AI can add ready-made sounds to a project without a file picker: it sends up to 6 16-bit WAV files as base64 text (about 700 KB in one call) and they are saved in `sounds/` (or another `folder`) as mono, at most 44.1 kHz, with safe file names that cannot leave the project. A sound longer than 40 s or over 2 MB is refused, and nothing is saved when one file in the call is refused. A name that is already used is replaced only with `replace: true`. `loop: true` fades the first and last 10 ms, so a looped sound does not click, and the answer gives the loop length. Needs the Write switch and the assets permission for team slots.
- **MCP: `move_file` and `delete_file`.** An AI can rename a file, move it to another folder, or delete it. The ending and the kind of file stay the same on a move, the recipe beside a `.wav` goes with it, and plugin.json and the main script are refused. Both need the Write switch, respect `lock_file`, list the files that still mention the old path, and `undo` brings the project back. Team slots need the permission of the file; sounds, pictures and models count as **assets**.

## 12.2.0 beta 26

- **MCP team: a dead AI no longer hides.** The page shows when each slot was last seen. A slot that is accepted but silent for longer than the stale time turns red with "silent, maybe out of usage". `team_board` shows the same ("seen 3 min ago") to the AIs.
- **Stale claims.** A job that is being worked on and has had no update for the stale time is marked STALE on the page (red) and on `team_board`, and any other AI can take it over with `claim_task`. You choose the stale time on the page: 5, 10, 20 or 30 minutes (10 is the default, and it is saved).
- **Release and Reassign.** Each job on the page has a Release button (the job is free again) and a Reassign button (give it to a slot). The AI that had it gets a note, and the AI that gets it gets a note too. A job given to a slot cannot be claimed by another one.
- **Checkpoints.** An AI that calls `set_task` with `doing` and a note ("walls done, doors left") refreshes the timer and leaves a trail for whoever takes over. No tool changed; only the text of `claim_task` says the stale time can be changed.
- The new code is covered by unit tests in `McpTeamTest`. They were not compiled or run here: the build on GitHub does that. The new page controls were not compiled and not tried on a phone.

## 12.2.0 beta 25

- **MCP: an AI team.** On the AI (MCP) page you can make up to 4 slots (A to D). Each slot has its own link and token, so the phone knows which AI is calling. The first call on a slot is a request: you tap Accept or Reject (Reject kills the token). Each slot gets permissions by job with switches: write scripts, write scenes and maps, models and textures and shaders and sounds, and play and undo. A permission belongs to one slot at a time, and turning it on for a second slot asks if you want to take it. A slot sees only the tools its permissions allow, and a call it may not make answers `E_DENIED`. You can pause a slot, make a new token for it or remove it. Two or three slots work as well as four. The main link from before keeps full access.
- **MCP: the team board.** The AIs do not talk to each other, they talk to the phone. New tools: `team_board`, `post_note`, `read_notes`, `add_task`, `claim_task` and `set_task`. When two AIs claim the same job (for example `town`), the first call that reaches the phone gets it and the other one is told who has it. A claim with no update for 10 minutes can be taken over. The page shows the tasks and the newest notes and has a note box for you. An AI reads the board when you tell it to check it in its own app: the phone does not push anything into an AI app.
- **The public link works with slots.** Each slot gets its own public link through the relay, so the relay itself did not change.
- The team code is covered by unit tests. They were not compiled or run here: the build on GitHub does that. The new card on the MCP page was not compiled and not tried on a phone.

## 12.2.0 beta 24

- **MCP: two AIs on one project.** Before, two AIs that both read `main.lua` and both sent the whole file with `write_file` wiped each other's changes. `read_file` now prints the version of the file in its header. `write_file` and `replace_in_file` take it back as `if_version` and refuse the write with `E_CONFLICT` when the file changed since, and the answer names who wrote last. Nothing is saved when a write is refused.
- **MCP: file locks.** New tools `lock_file`, `unlock_file` and `file_locks`. An AI holds one file for 5 minutes (up to 15) and a write by another AI is refused with the name of the holder. Locks end by themselves, are kept in memory only, and everyone can still read a locked file. `write_file`, `replace_in_file`, `edit_object`, `add_object` and `set_controls` check them. Each AI sends its own `agent` name.
- **Bigger scenes.** A scene holds up to 32 models (it was 16) and up to 4096 objects with instanced drawing on (it was 2048). Without instanced drawing the limit is still 256 objects.
- The lock and version code and the new limits are covered by unit tests. They were not compiled or run here: the build on GitHub does that. The bigger limits were not tried on a phone.

## 12.2.0 beta 23

- **Custom waves in the Sound Lab.** A new **Draw wave** button. Draw one cycle of a wave with your finger on the pad and it repeats at the pitch you choose. Shape buttons (Sine, Square, Saw, Triangle, Pulse), Random, Smooth and Flip change the wave in one tap. Pitch, Sweep (the pitch slides down or up), Punch, Noise, Decay and Length shape the sound. The sound is made again when you lift your finger, and it plays. A saved custom sound keeps its recipe (`name.sfx.json`, with the wave), so you can open it later and keep drawing.
- **MCP: your own wave.** `make_sfx` has a new type, `custom`. An AI sends the wave as `wave` (the points of one cycle, 4 to 512 numbers from -1 to 1), as `harmonics` (up to 16 sine strengths) or as `shape`, plus `sweep`. The wave is centred and scaled for you, and a flat or broken wave is refused with a hint.
- The six presets and older recipes work as before.
- The wave maths and the MCP tool were compiled and run on a plain JVM here. The Studio screen (draw pad) is not compiled and not tried on a phone.

## 12.2.0 beta 22

- **Sound Lab.** A Sound button on the Studio toolbar: make effects (jump, laser, hit, explosion, coin, click) with sliders, edit the wave (trim, fades, reverse, echo, normalize, speed, volume), import audio, export WAV, save into the project's `sounds/` folder.
- **MCP:** `sound_info`, `make_sfx`, `edit_sound`.
- On narrower screens the other toolbar tools (Textures, Import model, Mesh, Shader) show their icon only.
- A sound saved again under the same name no longer plays the old cached copy.
- Not compiled, no test run, not tried on a phone.

## 12.2.0 beta 21

- **Resolution follows the plugin's fps.** The governor that lowers the resolution (and the one that lowers the quality tier) now judges how long a frame takes against the fps the plugin asked for (30 when it sets none), not always against 60. A game that runs steadily at 30 to 40 fps is no longer stepped down for missing 60. A plugin with `fps = 60` keeps the 60 fps budget, and 3D layers are still drawn at up to 60 fps as before.
- **plugin.json over MCP.** `write_file` and `replace_in_file` can now change `plugin.json` (needs the Write switch). The id must stay the same, MCP cannot add a permission (taking one out is fine), and a manifest the app would refuse is not saved. Undo brings the old one back.
- Not compiled, no test run, not tried on a phone. A phone on the Low quality tier keeps that tier's 70% resolution ceiling and 30 fps ceiling.

## 12.2.0 beta 20

- **Ambient glow** (Settings, Extra effects). A soft light at the top of the keyboard, under the keys. Only in Dark and AMOLED looks. The colour follows your accent colour or you pick one; strength and reach are sliders. It switches itself off when the keyboard has a photo or video wallpaper.
- **PocketKey: autocomplete.** While you type `kb.` or `kb.on("` a row of suggestions shows above the symbol row. Tap one to put it in.
- **PocketKey: recipes.** A Recipes row on the PocketKey home screen makes a new mod from a small ready script (for example Key sparks, which replaces Rainbow taps).
- **PocketKey: Share.** A Share chip sends the mod as a file.
- **PocketKey: Speed.** A Speed chip shows how many calls each kind of event made and how long they took.
- **PocketKey: error line.** The line with the syntax error is red on the line numbers.
- Not compiled, no test run, not tried on a phone. The white fade on the bottom keys is not fixed in this beta.

## 12.2.0 beta 19

- **MCP for PocketKey.** An AI assistant can now work on your PocketKey mods through the same MCP server, the same link and the same token as before: nothing new to connect, no second public link. Update the app, then refresh the tools list in the AI app so it fetches the new tools.
- **Reading** (no Write switch needed): `list_mods` (id, name, on or off, size, permissions, versions), `read_mod` (the whole script, or a range of lines, with line numbers if asked), `mod_log` (the newest lines of the mod's log, or only the errors), `mod_versions` (the saved versions, or the script of one), and `pocketkey_kit` (a short reference of the events and calls of a mod and which permission each needs).
- **Changing** (needs the **Write** switch of the MCP page): `write_mod` (the whole script), `edit_mod` (one exact piece that occurs once), `restore_mod` (bring back a version) and `run_mod` (restart the mod and read its log). A script with a syntax error is refused with its line and nothing changes. A save is the same fast path as Run: only that one mod restarts, the old script is kept as a version, and the answer says what to read next. A mod that is off stays off.
- **Safe with the editor.** If you have the mod open in PocketKey with changes that Run has not put in, the AI is told the mod is busy and nothing is overwritten. If the editor is open without changes of yours, it shows the AI's new script by itself.
- **Permissions stay yours.** MCP cannot change a mod's permissions. When a script uses something the mod is not allowed to do, the answer names the missing permission so you can allow it in the mod's info.
- `docs/MCP.md` lists the new tools. New unit tests `McpPocketKeyToolsTest` (manual workflow Test PocketKey tweak, which now also runs the MCP docs test). Not compiled, no test run, not tried on a phone.

## 12.2.0 beta 18

- **PocketKey lag fixes.** Run, Tweak and auto run used to read every plugin file again and restart every script on the main thread at each save, which is what made Tweak and the editor stutter on a phone with many plugins. A save now swaps only the script of the mod you are editing. The editor also stopped doing work at every key press: the colours are made in the background a moment after the typing stops (the old colours move over the edit meanwhile), the permission check runs after a pause with patterns built once, the syntax check waits 0.9 s, the line numbers are not rebuilt each time, and the caret of the preview blinks by a switch instead of a 60 frames a second animation. Tweak and Preview share one preview, so going between them no longer builds the keyboard again.
- **Auto run.** The mod is put in again 1.2 s after you stop typing, when the code has no syntax error. The **Auto run** chip over the editor turns it off.
- **Find and replace** (the **Find** chip): find next with a count, replace one, replace all. Upper and lower case count as the same.
- **Versions** (the **Versions** chip): every Run keeps a version of the mod, the newest 20 stay, and **Restore** brings one back (your current code is kept as a version first). **Save now** keeps one by hand.
- New unit tests `PocketKeyToolsTest` (manual workflow Test PocketKey tweak). Not compiled, no test run, not tried on a phone.

## 12.2.0 beta 17

- **PocketKey: Tweak tab** (between Code and Preview). It lists the numbers and colours written in the code near the caret. Open one and change it with your finger: drag the bar, tap + or -, or move the colour bars (hue, saturation, brightness, alpha). The code is rewritten at once, and the mod is put in again a third of a second after the finger stops, so the keyboard under the list shows the change live. **All** shows every number and colour of the script, and the x1 / x10 / x0.1 button sets the step size. Numbers in comments and strings, hex numbers (`0xFF`) and numbers that belong to a name are left alone.
- **PocketKey: the preview now behaves like the keyboard.** It has a text field with a real cursor, a selection and composing text (tap to place the cursor, long-press to select a word), a working clipboard that follows the system clipboard, suggestions, and the calls that used to be empty: `kb.textAfter()`, `kb.selected()`, `kb.cursor()`, delete, move and select. A mod that uses them now looks the same in the preview and on the real keyboard.
- New unit tests `PocketKeyTweakTest` (manual workflow Test PocketKey tweak): number and colour scanning, steps, colour maths and the preview text model. Not compiled, no test run, not tried on a phone.

## 12.2.0 beta 16

- **Mesh editor** (the new **Mesh** button of the Studio toolbar). Add a box, cylinder, wedge or plane, pick faces, then move, scale, extrude, delete and colour them, with undo and redo. Save writes `models/<name>.glb` (what a game loads) and `models/<name>.mesh.json` (what the editor opens again), and can put a new model into the scene.
- **Slow-shader warnings.** The shader check now also warns about loops, noise, several sin/cos/pow calls and several picture reads. These are rules of thumb, not measurements.
- **AI (MCP):** new read tool `mesh_info`. `check_shader` shows the new warnings.
- New unit tests `MeshEditTest` and `McpMeshToolsTest` (manual workflow Test mesh editor) and two more in `ShaderHookTest`. Not compiled, no test run, not tried on a phone.

## 12.2.0 beta 15

- Material list in the shader editor (the **Shader** button). It is on the left of the editor, and the **Materials** button in the editor's title bar hides and shows it. It lists the material slots and the objects of the scene file that is open in the Scene tab, with the shader of each. Tap a row to pick it; if it has a shader, that shader opens in the editor.
- Buttons: **+ Material** (a new slot that names the open shader), **Use shader** (the open shader on the picked slot or object), **No shader** (takes it off) and **To slot** (the picked object uses the picked slot). A change goes into the scene text, so the scene changes at once; **Save scene** writes it into the project. Each change writes a `materials:` line to the Log tab.
- AI (MCP): `set_material_slot` has a new `shader` argument (a shader file of the project, or an empty string to take it off).
- New unit tests `MaterialListTest` and two in `McpShaderToolsTest` (run by the manual workflow Test shaders). Not compiled as an app and not tried on a phone yet.

## 12.2.0 beta 14

- Four new nodes in the shader graph (**+ Node**): **Noise** (input scale: a soft random pattern, 0 to 1), **Gradient** (0 to 1 along the picture, no inputs), **Water** (inputs scale and speed: a moving wave pattern, 0 to 1; a graph that reaches it moves the scene every frame) and **Dissolve** (inputs value and amount: 1 where value is at least amount, otherwise 0). Each gives out one number.
- The **Output** node has a new **alpha** socket. Nothing wired: the object's own alpha, as before. Wire a Dissolve into it (with a Noise into the Dissolve's value) to cut holes. The engine only drops a pixel when the object's material has `alphaCut` above 0, so set `alphaCut` on the material (for example 0.5) or nothing is cut.
- Graph files from beta 13 open as before.
- AI (MCP): `shader_graph` and `write_shader_graph` know the new nodes and the alpha input (the text of `shader_graph` and `docs/MCP.md` say how).
- More unit tests in `ShaderGraphTest`. Not compiled as an app and not tried on a phone yet.

## 12.2.0 beta 13

- Shader node graph. The shader editor (the **Shader** button) has a new **+ New graph** button. It makes `shaders/graphN.frag` and its graph `shaders/graphN.graph.json` from a starter graph (the picture mixed with a colour). A shader that a graph makes has two views, **Graph** and **Code**.
- Nodes and wires on the right: picture, colour, time, multiply, add, mix and the output. Drag the empty space to move the view and a node's title to move the node. Tap the dot on the right of a node, then a dot on the left of another, to wire them; tap a joined dot on the left to cut the wire. A wire that would make a loop is refused. An input with no wire has a number of its own.
- The graph writes the shader for you and the scene changes while you edit it, as for typed code. The Code view shows the text the graph made (read only: the graph is the author). The graph file is saved into the project together with the shader.
- The picture node is the object's own colour and picture. A picture of your own choice is not built yet.
- AI (MCP): new read tool `shader_graph` and new tool `write_shader_graph` (needs the Write switch, has a dry run, one undo step for both files; never replaces a shader that no graph made).
- New unit tests `ShaderGraphTest` (run by the manual workflow Test shaders). Not compiled as an app and not tried on a phone yet.

## 12.2.0 beta 12

- Shader editor, code version. A new **Shader** button in the top toolbar of the landscape (docked) Studio opens the editor on the right of the real scene; the Hierarchy, Inspector and Project panels give way while it is open. The shader files of the project (`.frag`, `.glsl`) are its tabs.
- The scene changes while you type: a moment after the last key the text goes to the scene, which draws again. If the new text does not compile, the object keeps the last shader that worked. A little later the text also goes into the project; Save & Run or Update plugin installs it, as for any file.
- Problems show with their line: the text check at once, then what the phone's compiler said (a red line number for an error, an orange one for a warning). Tap a problem to jump to its line.
- A shader that reads the time keeps the scene drawing every frame, so it moves in the editor.
- AI (MCP): new read tool `shader_status` says what the phone's compiler did with a shader file.
- The portrait Studio has no shader editor. Not compiled as an app and not tried on a phone yet.

## 12.2.0 beta 11

- Material shaders in the engine. A material (an object's, or a slot's) may name a shader file of the project, `"shader": "shaders/pulse.frag"`. The file holds one function, `vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time)`, which returns the colour of the surface before the engine lights it. The lights, shadows, reflection, fog and emission stay the engine's.
- A shader that is missing, fails the text check or does not compile never stops the scene: the object keeps the built-in look and the error (with the line of your file) is written to the Log tab. A new version that fails leaves the last good one.
- AI (MCP): two new tools, check_shader (read) and set_object_shader (needs the Write switch, with a dry run). scene_materials shows shaders.
- No editor yet: write the file in the Files tab, put it on an object in the scene file, then Update plugin. The shader editor is the next betas.
- Not compiled as an app and not tried on a phone yet.

## 12.2.0 beta 10

- Import model is in the Studio's top toolbar, next to Textures (in the portrait Studio it stays in the Files tab).
- An imported model is put into the open scene file right away, in the middle of the view. With a scene made by the plugin's code it is written into the code and Save & Run loads it. A model that replaces an existing file is not added again. If no scene is open, the Scene tab says so.
- Not compiled as an app and not tried on a phone yet.

## 12.2.0 beta 9

- The landscape Studio has an editor look: grey panels, square corners, smaller text and attached tabs.
- Textures moved to the Studio's top toolbar.

## 12.2.0 beta 8

- Textures screen redone in an editor style: toolbar, scene view, Inspector on the right and a Project strip below. The page no longer scrolls; only the Inspector and the paint tools do when they do not fit.

## 12.2.0 beta 7

- Textures screen laid out like an editor: preview and picture thumbnails on the left, material settings on the right (one column in portrait).
- New floor preview next to the sphere, with 1x and 3x repeat (preview only). The first picture is selected when the screen opens.

## 12.2.0 beta 6

- Textures, the two ways onto an object. In the Scene tab, the selected object has a **Picture** row (model's own, none, or a picture of the project) and a **Material slot** row (use a named material of the scene file, or *Save as slot*). Scene files can now hold `materials`, named materials that objects share by name.
- AI (MCP): three new tools, scene_materials (read), set_object_texture and set_material_slot (need the Write switch, with a dry run).
- Not compiled as an app and not tried on a phone yet.

## 12.2.0 beta 5

- Textures, in the Files tab of the Studio. A preview sphere (colour, smoothness, emission), the size, memory and warnings of a picture, Resize (saves a smaller copy), adding pictures from the phone, and flat colour, gradient and paint makers. Applying a material to an object is not built yet.
- AI (MCP): two new tools, texture_info (read) and make_texture (needs the Write switch).
- Not tried on a phone yet.

## 12.2.0 beta 4

- Import model, in the Files tab of the Studio. Pick the files of a model (.glb, or .gltf with its .bin and pictures, or .obj with its .mtl and pictures) and see what is in it before it goes into the project: triangles, vertices, bones, clips, pictures, size in units, and warnings for a cheap phone. A model made in centimetres is flagged with the fix. Licence, author and source are kept next to the model in models/<name>.license.json.
- AI (MCP): two new tools, model_info (read) and import_model (needs the Write switch, with a dry run).

## 12.2.0 beta 3

- PocketKey, a new editor for QuickJS mods. Open it from the Plugins page. Start from a template (Theme effect, Key sounds, Mini game) or a blank mod, then write the code with line numbers, colours, a console that points to the broken line, and a symbol row for { } ( ) ; " =.
- Run reloads the mod and opens the Preview tab: the real keyboard with the mod running, and a Try field to type into. No demo keyboard.
- Mods are the same stored plugins as on the Plugins page, so everything you made in Plugin Studio is already in PocketKey. Plugin Studio is removed on 25 December 2026.

## 12.2.0 beta 1

- Arabic, Persian and Sorani Kurdish: native digits, ؟ ، ؛ and a ZWNJ key (¦) next to the space bar. Long-press gives the Latin digit or mark.
- Paired brackets now also pairs the straight quote: "" with the cursor inside.
- Studio mod, phrases: the default phrases are English on phones not set to Russian; hold a phrase to delete it.

## 12.1

First stable version of the 12.1 series. It includes everything from 12.1.0alpha1 to 12.1.0beta93. Full notes: `release-notes/12.1.md`. The notes of every test version stay in `release-notes/`.

**A new look**
- Settings home, Themes (three tabs), Animations and Size and position redesigned with tiles, live previews and a real typeable keyboard preview; nothing removed, every setting is still there
- 30 new animation styles for the keyboard opening and panels; iOS and HyperOS 3 transitions; an "App screens" section for settings pages
- Top bar above the toolbar (Plain, Picture or an animated Theme) with the paste offer in its own row; wavy sliders; new About and Plugins pages; Flower keys as the default icon

**Typing and languages**
- Bangla: Jatiya, Probhat and Avro phonetic layouts (Avro has no word suggestions yet)
- Hold Enter sends or types a new line in more fields; better Vietnamese Telex; Turkish and Azerbaijani İ and ı; cleaner Turkish, Vietnamese and Ukrainian word lists
- Simple mode for games (landscape, chosen apps); emoji suggestions in the suggestion strip; Noto, Blob and OpenMoji emoji styles are a download, not part of the APK

**Speed** (the performance update, alpha 1 to beta 93)
- Far fewer waits on the typing app, binary word lists, a bigger baseline profile, sensors and backup off the main thread, panels that open in two steps, sounds, physics meshes and GL shutdown in the background
- Diagnostics: Deep profile, benchmarks, a longer Share report

**PocketLight and the plugin engine**
- PocketLight: intro, start screen with 17 templates, a landscape Studio with the real renderer (cameras, move / rotate / scale, Play and Stop, object library, terrain brush, sky and fog), model packs, quality tiers, full-screen games in their own screen
- The plugin contract: `"engine": 1`, `kb.engine()`, `version` in map and entity files, and tests that keep old plugins loading
- For authors: Lua 5.5.1, 3D particles, animation state machines, pathfinding, save data, positional audio, in-game UI kit, terrain collision, instanced 3D, long jobs in pieces, native JSON, noise and vector math for Lua, packed number lists and GL data textures
- Rhino removed: every plugin runs on QuickJS or Lua
- AI (MCP): an off-by-default server that lets an AI app read your projects, change them behind a Write switch with undo, and Play and Stop a project for up to 30 seconds (`docs/MCP.md`)

**Safety, backup and updates**
- Shield and chip when a plugin uses something sensitive, an internet ledger, safe mode that never resets your settings, parts that fail on their own, automatic backup to `Download/ExpressiveKeyboardPro/`
- The update check understands alpha and beta numbers; this final version is newer than its own betas

**Good to know**
- Plugin Studio will be removed on 25 December 2026; PocketKey, a QuickJS editor, replaces it

## 12.0.0
First stable version of the 12 series. It includes everything from 12.0.0beta to 12.0.0beta11. Full notes: `release-notes/12.0.0.md`.

**New in the final version**
- Beta program page (join and leave the test versions like in Google Play); phones that never chose follow their build
- Smart tools page: the former beta features (link cleaner, plain paste, unit converter, one-time codes, quotes and dash, key accuracy, safe mode, update check, settings look, card colour, app icon, theme contrast, changed settings) moved out of Diagnostics
- Faster updates: the APK is downloaded over several connections with size, speed, Stop and Resume (switch in About → Fast download)
- New About page: channel, progress ring with size and speed, link to the notes of the installed version

**Settings** (12.0.0beta2 to beta7)
- New look for every settings page except the main menu and About: joined section cards, compact headers, bouncy switch tiles two to a row, sliders with minus and plus, foldable sections; turn it off in Smart tools → Settings look
- Tabs on every long page (Typing, Gestures, Clipboard, Vibration and sound, Languages, Panel and icons, Diagnostics, Typing stats, Backup), a jump bar under the tabs, the keyboard preview docked under the header of Colors and Themes, a live Preview card on the Animations page
- Faster settings pages (lighter slider buttons, no spinning header, rows start still, the Colors and Themes preview is built a moment after the page); the clipboard panel opens faster (files read off the main thread)
- Section card colour (Mixed, Accent, Soft, Warm, Neutral or your own) and six app icons (Rose is the default, then Mint, Bubble, E badge, Clover, Smile)
- The Material 3 Expressive keyboard is the only built-in look and the default (the four layouts tried in beta5 and beta6 were removed in beta7; anyone who had picked one is switched back, own colours and settings are kept)

**Typing** (12.0.0beta and beta6)
- Text editing panel (toolbar button): cursor drag pad, arrows, word and line moves, select word, line or all, delete by word or line, duplicate and move a line, UPPER, lower, Title and Sentence case, trim and one line
- Link cleaner (utm, fbclid, gclid), paste as plain text, inline calculator and unit converter, one-time codes leave the clipboard history after a chosen time
- Key accuracy table (counts only, off by default), theme contrast guard, auto layout switch to the script in the field, language quotation marks and Russian dash (off by default)

**Safety, speed and updates** (12.0.0beta and beta6)
- Diagnostics page (dashboard with a Collect timings switch, four tiles, a pinned Share report button): start time, key handling, press to next frame, frame time, suggestion time, memory and what runs while the keyboard is hidden. Nothing is sent anywhere
- Keyboard safe mode: two failed starts in a row start without plugins, four put the settings back to defaults (a copy is kept and can be restored)
- Update health check: after an update the app checks that settings, plugins and dictionaries load, and can put back the settings from before the update
- Changed settings list with a reset button on each, optional slow-frame log, and an idle audit
- Settings split, first step: 26 settings moved into small groups; room before the 255-value limit went from 10 to 33
- Memory-mapped rare-word dictionary, at most 3 dictionaries in memory, dictionaries of other languages freed on low memory; suggestions on their own low-priority thread; learning and log writes wait until the keyboard is hidden or the phone is charging; background picture decoded at about screen size
- Update check fixed: when the GitHub API refuses (a request limit on shared mobile addresses), the public release feed is read instead; the error shows the reason
- Not changed: key layer caching (keys already redraw only what changed), the full settings storage rewrite and the APK size

**Plugins and mods** (12.0.0beta8 to beta11)
- Physics for plugins (Jolt Physics, MIT), loaded only when a mod uses it:
  - `kb.physics`: rigid bodies, a character controller (slopes, stairs, jump), raycasts, contacts, sensors
  - Static scenery as one body (`addBoxes`, `addMesh`); `bind` moves 3D scene objects with bodies, one patch per layer
  - Limits and checks on everything a mod passes in; example `physics_demo.lua`
- 3D rendering, all optional and **off by default**:
  - `shadows = true` or `{ strength, size, area }`: soft real-time shadows from the first sun light
  - `gi = true` or `{ sky, ground }`: sky and ground ambient light (an approximation of global illumination)
  - `material = { reflect = 0..1 }`: reflections of the sky and ground colours
  - `culling = true`: objects outside the view are not drawn, near ones are drawn first
  - `ao = true` or `{ strength, ground, height }`: ambient occlusion by height (darker near the ground)
  - `material = { mirror = 0..1 }` on a flat object: a floor or water mirror of the objects above it
  - `shadows = { baked = true, center }`: shadows drawn once and reused until something is moved (for still scenes)
  - `autoQuality = true`: smaller or no shadows while frames come late
- Plugin Studio, Scene tab: move handles (drag the red, green or blue arrow along X, Y or Z, or the white square over the floor), snap to grid, and the last scene is kept after a plugin closes (until the app is restarted)
- Plugin Studio, Files tab: model viewer for `.glb`, `.gltf` and `.obj` files (turn, zoom, play clips)
- Animation import: `anims` on a model adds clips from other `.glb` / `.gltf` files, matched by bone name; the Scene tab can write it into your code with one tap
- Sources over 250,000 characters can be edited in the Code tab, 300 lines at a time

**Build**
- Built for 64-bit and 32-bit ARM phones only (no x86 phones or emulators)

## 11.2.48
- Static liquid glass on Android 8–12: pick a keyboard background picture and turn on **Liquid glass**. The glass keys show a copy of the picture blurred once. It does not blur the app behind the keyboard or bend edges, keys do not merge, and live video wallpapers are not supported
- Baseline profile for the keyboard's own code, so Android can compile the important parts early (faster, smoother start once compiled)
- English three-word patterns for next-word suggestions

## 11.2.47
- Fix: the app did not open after 11.2.46 (and the keyboard could not start). The settings object had grown past the 255 values one call can pass once the app is built, so the call was cut and the app crashed at launch. The settings of key glow, typing glow, key push and edge swipe now live in four small objects; nothing changes for you, your settings are kept.
- A check (`tools/check-settings-size.mjs`) now runs before every build and release and stops them if the settings object gets near that limit again

## 11.2.46
- Key glow fits the key: it uses the theme's exact outline (size, corners, shape). Turn **Sync with key size** off to set size, position and roundness yourself.
- New glow styles: **Solid + spill light** (new default: coloured keys whose light falls on the keys around them), **Edge ring** and **From the bottom**. The emoji key can glow too.
- Plugin Studio: the Update plugin button has its own row and the tabs scroll, so the title and tab names no longer wrap on narrow screens or large fonts.
- Streamed meshes: a gl layer can draw a *set* of meshes instead of one (`tiles: "set"` in the layer, `kb.glTile(set, name, mesh)` to add, replace or remove a piece, `kb.glTileView(set, pos, radius)` to draw only what is near, `kb.glTileClear`, `kb.glTiles`). A big world no longer has to be built and handed over in one call: each tile is a small call, so the call time limit stops being the world's limit. A set holds 1,024 tiles and 16,000,000 numbers. `kb.supports("glTiles")` is `true` on this version
- New tiles reach the GPU two per frame, so a big set arrives over a few frames without one long freeze. Far tiles are hidden by the keyboard (`kb.glTileView`), and a changed tile frees its old buffers
- New demo plugin `plugins/tile_demo`: a flight over a terrain of 225 tiles built one per timer tick
- Not in this version: tiles are not loaded from the map files by themselves (a mod still decides what to send and when), and a tile does not fade in

## 11.2.45
- Key glow: a soft coloured glow along the edge of Backspace, Enter and ?123, in a colour you pick (red by default). Settings → Extra effects → Light → Key glow: on/off, which keys (special keys, Enter only, every key), colour and strength. It is drawn as a few strokes inside the key, with no blur, so it costs almost nothing on a slow phone. Plugins can set it with `key_glow`, `key_glow_keys`, `key_glow_color` and `key_glow_strength`
- Plugin Studio edits plugins with files: a .zip plugin (Lua or QuickJS) now opens for editing instead of "cannot be edited here yet". The new **Files** tab lists every file, edits the text ones (the manifest, scripts, maps, entities, data), adds and removes files and warns about mistakes in map and entity files. The main script stays in the Code tab
- **Update plugin** replaces the old "click the plugin, edit the code, save" flow for a plugin with files: it keeps the previous version in Saved versions, installs the new one and runs it. **Build .zip** writes the whole plugin (saved or not) as a .zip you can share or import again
- New plugin in Studio: Settings → Plugins → Install → "New plugin in Studio" makes a Lua or QuickJS plugin with a main script, a starter map and a starter entity, and opens it in Studio
- Maps, entities and models are separate files: `maps/<name>.json` (where things stand), `entities/<name>.json` (a thing placed many times) and `models/…` (the models). A plugin reads them with the new `kb.loadMap(path)` and `kb.loadEntity(name)`; nothing has to be merged into one big script or one big mesh. `kb.supports("worldFiles")` is `true` on this version. The format is in PLUGINS.md
- The Studio **Scene** tab draws every map file of the plugin, with orbit, zoom and tap-to-select, using the same preview as a running scene. It shows the first 256 objects and 16 models (the scene's own limits); the file has no such limit
- Not in this version: the keyboard does not stream map tiles while you walk (the plan for 11.2.46), and the preview does not draw pictures or shaders

## 11.2.44
- Bigger script limits: a Lua or JS mod now gets 256 MB of memory (was 64 MB) and up to 6,000,000 values per host call or result (was 2,000,000). A big world no longer has to be trimmed to squeeze through
- `callBudgetMs` in the manifest now goes up to 10000 (was 2000), and the load call gets the same budget when it is larger than 2 s
- New `kb.supports("bigScript")`: `true` on this version, so a mod can keep its smaller world on older keyboards
- The app asks Android for a large Java heap (`largeHeap`) so big meshes do not run it out of memory

## 11.2.43
- Bigger GL meshes: a mesh in a GL layer may now hold up to 5,000,000 numbers and 5,000,000 indices (it was 1,000,000 of each), about 416,000 vertices at 12 numbers each instead of about 83,000. This lifts the ceiling for big 3D maps
- New `kb.supports("glBigMesh")`: `true` on this version. A mod that wants the bigger budget checks it and keeps its old, smaller budget on older keyboards, because a mesh over the limit loses the attributes that do not fit
- A big mesh costs memory and parse time while the script hands it over, and that time counts against `callBudgetMs`. Send it once with a `key` and draw it with `{ key }` afterwards. PLUGINS.md says so next to the new limits

## 11.2.42
- Skeletal animation for the built-in 3D engine: a `.glb` / `.gltf` model with bones and clips now moves. `anim: "walk"` or `{ clip, speed, loop, time, fade }` plays a clip and blends into the next one, `pose: { Head: { rot: [0, 30, 0] } }` turns single bones on top of the clip (or instead of it with `mode: "set"`). `kb.supports("scene3dSkin")`
- Skinning runs on the GPU (up to 64 bones per skin, 4 per vertex; a phone with too little shader room draws a model with more bones in its rest pose), so an animated model costs about as much as a static one. A layer draws frames only while something moves
- Plugin Studio: the Scene tab shows skinned models in the preview, plays their clips and has a row of clip chips for the selected object (tap to play, tap again to stop)
- Plugin tests: 27 new unit tests for skins, clips, blending, poses and joint matrices

## 11.2.39
- Smoother GL layers: a layer now draws on the display's vsync instead of sleeping to its frame rate, so the picture judders less on the TextureView. The frame rate you ask for is kept on average (24 fps on a 60 Hz screen alternates 2 and 3 display frames). If no vsync arrives for 80 ms the layer falls back to a timed wait and never stalls
- The resolution governor moves in fixed steps (1, 0.85, 0.72 ... down to the minimum) instead of many small ones, so the buffers are reallocated less often. A step up that has to be undone at once makes the next step up wait twice as long. `minScale: 1` locks the resolution. `minScale` still multiplies `scale`, now spelled out in PLUGINS.md
- kb.glUniforms: sending the same values again does not make a new array and does not wake a still shader. It also accepts packed float, double and int arrays when the script bridge provides them
- New layer option `cull: true`: back-face culling for the layer's mesh (kb.supports("glCull")). Dithering is switched off in the GL context

## 11.2.38
- Faster settings: opening a page no longer waits for the whole page to be built. The title bar and the slide start at once, and the page content appears a moment later with a soft fade
- Faster ?123, symbols page, emoji and language keys: they no longer start the press shockwave ring and the key ripple, which ran over the keyboard rebuilding underneath and made quick repeated taps lag. They still get the colour sweep. All other keys keep the shockwave as before
- Typing glow (Settings, Extra effects) only lights up while you type letters, space, backspace and enter. Tapping ?123, emoji, language, shift or a panel button no longer starts it, and it is not drawn over the clipboard, emoji, GIF, voice and plugin panels. This was the light strip at the bottom of the keyboard

## 11.2.37
- Fixed: in the button shape and letter popup shape pickers, "Your shape now" was squeezed into a thin column and showed one letter per line. The Surprise me button now has its own full-width row, so the shape name has room again
- Long copied text no longer freezes or crashes the keyboard. A copy longer than 50,000 characters is saved as a .txt file in Downloads/Expressive Keyboard, and the clipboard shows a small card with its size and first words instead of the text. The limit can be changed or turned off in Settings, Clipboard, Long copied text
- Tap the card (or the paste suggestion above the keys) to paste the first 5,000 characters. The share button on the card sends the whole file through the Android share sheet
- You control the files. The X on a card deletes the file too. The new Long copied text section lists every file with its size and date, a delete button on each, and Delete all. Tap a file there to share it
- The keyboard also cleans up after itself: files are deleted 7 days after you last used them (1 day, 7 days, 30 days or never), and only the newest 10 are kept (3 to 50). Pinned cards are never deleted. It only deletes files it made itself, never your own files. If you delete a file in a file manager, its card disappears the next time the keyboard opens
- You can also save the files in a private folder that only the keyboard sees. Android 9 and older always use the private folder
- Nothing is saved in incognito, in password fields, or when the system marks a copy as sensitive, and nothing is saved when the clipboard history is off

## 11.2.36
- 70 new button shapes, so there are now over 100: squircle, cookies up to 20 sides, flowers, daisy, clovers, stars, sparkles, shuriken, badges, gears, hexagons and other polygons, plus, cross, drop, leaf, shield, house, kite, trapezoid and 8 blobs
- The shapes sit in 8 groups (Soft and round, Cookies and suns, Flowers and clovers, Stars and sparkles, Badges and gears, Polygons, Symbols, Blobs). Only one group is open at a time, so the page stays short
- Star a shape to keep it in Favourites. The last 8 shapes you used appear under Recently used. Surprise me picks a random shape
- The letter popup (the bubble above a pressed key) can now have its own shape. Keys and font, Button shape, Letter popup shape. Roundish shapes fit a letter; the others become a rounded box
- Themes are easier to understand. There is a Save this theme button right under the preview on the Themes and Colors pages. Themes by app and time now explains the 3 steps, says "theme" everywhere instead of "look", and tells you when you have no saved theme yet. The first tab is called My themes
- A saved theme now also remembers the letter popup shape
- Fixed: the paste suggestion above the keys no longer disappears for good when you type. Typing hides it, and it comes back when the field is empty again or when you open a new field, for up to 5 minutes after the copy. Pasting it, dismissing it or copying something new clears it

## 11.2.35
- The About page now shows this fork's author (PythonEather, linked to GitHub) and the fork's Telegram channel (t.me/PythonEather). A small line at the bottom credits the original project, Expressive Keyboard by kotlalipopus (MIT), and links to it

## 11.2.34
- Next-word suggestions now rank by one combined score instead of a fixed order. Your own three-word phrases, your own word pairs, the built-in phrase list and the language models all add points, so a word that several of them agree on comes first
- Recent habits count more: what you typed this week now outranks old habits. The keyboard remembers when each word and pair was last used (this is kept in the backup too)
- Words from the current conversation get a small boost in suggestions, swipe typing and autocorrect, so a word you have just used is easy to pick again. It resets after 15 minutes of not typing
- Mixed languages: when the previous word is English in a Russian message (or Russian in an English one), the next-word suggestions come from that language
- Your own spellings are remembered: a capital letter you use in the middle of a sentence twice (Aliya, iPhone) is used in suggestions and corrections from then on, and it is forgotten if you start writing the word in lowercase
- Autocorrect in Normal mode now also fixes common mix-ups when the words before make the other word clearly more likely: there/their, then/than, whether/weather, lose/loose, effect/affect, and the Russian -тся/-ться endings after words like "хочу", "надо", "он" (хочу учится becomes хочу учиться, он учиться becomes он учится). Only words to the left are used, so the rules are strict
- Autocorrect backs off by itself: if you undo more than one fix in five, Normal mode works like Safe mode until you stop undoing. Your setting does not change
- Typing Russian with Latin letters offers the Russian word as a suggestion (spasibo becomes спасибо). It only appears if you also write in Russian, and only for common words
- Suggestions now learn your own three-word phrases. Type a phrase twice and the next word is predicted from the last two words you typed, and the same context helps autocorrect pick the right word
- The suggestions on an empty message now learn how you usually start messages, instead of showing only a fixed list
- Typing is lighter on the processor, which helps most on slower phones: learned words are found by their first letters instead of scanning the whole list on every key, the typo check no longer creates new memory for every candidate word, and the swipe typing word list is kept until you learn a new word

## 11.2.33
- Nine settings pages are now split into tabs with a sliding tab bar that stays on screen while you scroll: Colours and background (Colours, Background), Size and position (Size, Position), Keys and font (Keys, Font), Themes (Themes, Custom), Animations (Press, Panels, Custom), Extra effects (Touch, Light), Themes by app and time (Looks, Apps, Day and night), Layout profiles (Profiles, Share) and Plugins and mods (Plugins, Install, Security). The tab you picked is remembered for each page
- Only the open tab is built, so these pages open and scroll faster, and the cards of a tab settle in one after another
- Colours and background: a row of ready accent colours at the top, one tap instead of the colour picker. The keyboard preview stays on both tabs
- Layout profiles: sharing and importing a profile moved to its own tab

## 11.2.32
- Settings redesign: every page except Home has a new look. Each setting is now its own soft card that squeezes a little when pressed, section titles have an accent bar, and the icons are cookie shaped like the Home cards (round when expressive shapes are off)
- Every page starts with a card that shows the page icon and what the page is for
- Search on Home is now a round button. Tap it and it grows into the search field and opens the keyboard. Back, or the X on an empty field, closes it
- Home keeps its own design

## 11.2.31
- Home screen redesign on phones: the pages are now compact two-column cards instead of long rows, so Home needs about half the scrolling. "What's new" stays as one big card at the top
- Cards fade and slide in one after another when the app opens. It plays once per app run, so coming back to Home does not replay it. Cards squish a little and change shape when pressed
- The language switcher moved from the top to the bottom of Home, so it no longer takes a big card on every visit
- Tablets and the two-pane layout keep the list as before

## 11.2.30
> ## ⚠️ READ THIS FIRST: 11.2.30 uses a new signing key
>
> **You cannot install this version over your current app.** Android will say "App not installed" or "signed with a different key", and the in-app Update button will show the same message. Nothing is broken, this is expected and happens only once.
>
> **Why:** until now every release was signed with a key that sits in the public repository, so anyone could build an APK that Android treats as an update to your keyboard. From 11.2.30 the app is signed with a private key that only the developer has. Android does not allow changing the key without a reinstall.
>
> **What to do** (2 minutes, you keep your settings)
>
> 1. In your **current** app open **Settings > Backup > Full backup** and save the `.zip` to **Downloads** (or Google Drive). Do not leave it inside the app's own folder, it is deleted with the app. Tick "API keys" if you want them back.
> 2. **Uninstall** Expressive Keyboard Pro.
> 3. **Install** `ExpressiveKeyboard-11.2.30.apk` from this page.
> 4. Turn the keyboard on again in Android's settings, open the app, then **Settings > Backup > Restore** and pick your `.zip`.
>
> After this, all later updates install normally over each other.

- New release signing key (see above). The key and its password are kept in GitHub secrets, not in the code
- The release build now stops and publishes nothing if the APK was not signed with the new key

## 11.2.29
- Full backup (Settings > Backup > Full backup): save settings, mods and their data, themes and looks, layout profiles, pictures, fonts, sounds, icons and dictionaries into one `.zip`, and restore it later
- You choose whether typed data is included (learned words, clipboard, typing stats; on by default) and API keys (off by default; they are stored unprotected in the file). The `.zip` has no password, so keep it private
- Restore checks the whole file before changing anything, replaces current data and closes the app. Only restore your own backup. Android's own permissions and enabling the keyboard are not part of the backup

## 11.2.28
- Extra effects page (Settings > Extra effects). Every effect has its own switch and sliders and is off by default, and nothing runs while its switch is off
- Press shockwave (`shockwave`): a soft ring spreads from the pressed key and nudges the keys it passes, like the neighbour push but with a visible ripple. Sliders for wave speed (`shockwave_speed`), strength (`shockwave_strength`), how far it goes (`shockwave_reach`) and key ripple (`shockwave_ripple`, 0 = ring only), and a switch for the ring itself (`shockwave_ring`). Visual only, touch areas do not move
- Tilt parallax (`tilt_parallax`): the keys shift a little when the phone tilts, so the keyboard looks 3D. It extends the tilt sensor that dynamic shadow already uses. Strength (`tilt_parallax_strength`) and invert (`tilt_parallax_invert`)
- Typing speed glow (`typing_glow`): a neon strip on the top or bottom edge (`typing_glow_edge`) that gets brighter and whose light runs faster the quicker you type, and calms down when you stop. Settings: colour accent or rainbow, brightest glow, typing speed for full glow, calm down time, thickness. Frames run only while the strip is warm
- Edge swipe for one hand (`edge_swipe`): swipe in from the left or right edge of the keyboard to shrink it to that side. A swipe from the other edge goes back to full width or moves to that side (`edge_swipe_opposite`). Edge zone width, swipe length and a tick on switching. The button and the setting still work
- Themes by app and time (Settings > Themes by app and time): save the current theme as a look, pick a look for each app (`per_app_themes`), and a day look and a night look (`day_night`) that switch by times you choose, at sunset (type your latitude and longitude once, no location permission) or with system dark mode. A look is only worn while you type: your own theme and the Settings screen are not changed. An app rule wins over day and night, and "My normal theme" in an app rule keeps that app plain at night
- Layout profiles (Settings > Layout profiles): save key size, gaps, margins, one-hand and floating setup, DPI and the emoji key under a name, switch between profiles and export one as a `.json` file for a friend. Importing reads only layout values of the right type
- Sound packs: new Typewriter and Clicky sounds next to Soft and Mechanical. Pitch per key (`sound_key_pitch`): each key gets its own small fixed pitch. Random change on every press (`sound_wobble`, 50% is the old behaviour)
- Space bar cursor ticks: a switch (`space_ticks`, on as before), three strengths (`space_tick_strength`) and a switch for line moves (`space_tick_lines`). Line moves feel one step stronger
- Typing stats (Settings > Typing stats, off by default, `typing_stats`): keys today, average and best speed, streaks, the last 7 days and the most used words. Everything stays on the phone, nothing is recorded in password fields or incognito, only words made of letters are kept, and one button deletes it all. The old `TypingStats` class is unchanged: it is only the 2 second window behind the plugin event `typing`
- New tests: `ExtraFeaturesTest`

## 11.2.27
- About screen like the Google Play Store (Material 3 Expressive): big app icon, name, version and language count, a full-width pill button (Check for updates, Update to X, Downloading N%) and an "About this app" row that opens the feature list. While an update downloads, a wavy circular progress ring runs around the app icon. The update notes show three lines with Read more / Show less
- Colour wave on buttons (Settings > Animations > Key press, `button_wash`, on by default): tapping ?123 / ABC, the symbols page key, emoji, language, Shift, Enter, a toolbar button or the right-hand header button plays a soft colour wave that slides across it. Speed and strength sliders (`button_wash_speed`, `button_wash_strength`). Nothing runs while no button is tapped
- Emoji button: width, icon size and place (Settings > Size and position > Emoji button). Width 70% to 220% (`emoji_key_width`), icon 70% to 180% (`emoji_key_icon_scale`), place next to language, first in the bottom row or after the space bar (`emoji_key_pos`). The space bar takes whatever width is left
- Plugin changelog page: a long version history in a plugin description, or the new manifest field `changelog` (text, list of lines or list of {version, date, notes}), moves out of the plugin card. The card shows the short description and a What's new teaser; Full changelog opens a sheet with the latest version open and older ones folded, with Expand all / Collapse all
- Clipboard categories: the clipboard panel has filter chips (All, Images, Links and your own). Long-press a clip to move it to a category or take it out; a clip in a category is pinned so Clear and the storage time do not remove it. Quick names (Passwords, Work, Personal, Codes, Addresses, Notes) come with the + chip, any other name is made in Settings > Clipboard > Clipboard categories. A category can hide its text behind dots (not encryption); the eye button in the panel shows it again

## 11.2.26
- Neighbour push (Settings > Animations > Key press): a pressed key pushes the keys around it away and they spring back like jelly. Off by default (`key_push`). Sliders for push strength, how many rings of keys move, jelly bounce and speed; neighbours can be pushed away, pulled in or swirled, and squashed a little. It only moves the drawing of the keys, the touch areas stay where they are, and nothing runs while no key is pressed
- Size and position is now grouped: Keys (size and shape), Keyboard frame and margins, Bar above the keys, Keyboard scale (DPI). Letter size, number row height, Enter key width and top bar thickness are also here now
- Keyboard scale (DPI): an own DPI for the keyboard only (320 to 560 presets and a slider, 120 to 640, `custom_dpi`, 0 = the system value). Everything inside the keyboard rescales by itself
- Live wallpaper: pick a video from the gallery (up to 60 MB) as a muted looping background under the keys (Colors and background) and behind the Settings pages (Settings home). It replaces the photo while set, pauses when the keyboard is closed and does not play in battery saver. Glass themes do not see through to the video
- Paste offer above the toolbar: new switch in Settings > Clipboard (`clip_offer_top`). What you just copied shows in its own row above the toolbar instead of replacing it. Off by default
- Fix: mod fullscreen and landscape mods no longer show a white strip at the screen edge, and the keyboard window now extends under the status bar while a mod is fullscreen

## 11.2.25
- Space bar cursor: two new sliders in Settings > Gestures, "Space bar cursor speed" (left and right) and "Up / down cursor speed" (lines), from 0.5x to 3x, default 1x so nothing changes until you move them (`space_cursor_speed`, `space_line_speed`)
- Fix: the top bar no longer shows the toolbar icons through the suggestions when it switches between them. The old row now fades out before the new one fades in, and the suggestion pills are no longer clipped to square edges during the swap
- Updater: the downloaded update stays on the phone. If you tap outside the install window, tap Update again and the installer opens right away, with no new download. A half-finished download is detected and started over
- Updater: if the update is signed with a different key than the installed app, you now get a clear message instead of Android's "Couldn't install the update". The fix is to uninstall the app and install the new version again
- Updater: the three file check messages now have English and Spanish text, they were Russian only

## 11.2.24
- Lua mods: values now go to Kotlin as Java objects instead of JSON text (about 7 to 9 times faster on big tables)

## 11.2.23
- Pressed key highlight: new slider in Settings > Animations > Key press (`press_highlight`, 0 to 1). It scales the color change and the glow of a pressed key for the plain keys and for every theme material (solid, neumorph, outline, glass, bevel, pixel). At Off the key keeps its resting color and the label color does not flip; the press animation itself still plays
- Soft fade between letters, numbers and symbols: new slider in Settings > Animations > Panels (`page_switch_anim`, default 50%). When the key page or the number pad changes, the keys fade from a lighter state back to full in about 140 ms (scaled by the animation speed). It is one layer, not a second copy of the keys, so it costs nothing while typing. Off, or the panel animations switch turned off, gives an instant swap
- Autocorrect memory: undoing an autocorrection with backspace now counts toward learning the word (`WordPredictorEngine.UNDO_BOOST`). A word that looks like a typo of a common word is learned after two undos and is then left alone for good, even after the 10 minute pause; a single undo still only pauses the correction. Words that do not look like a typo (names, slang) are learned after one undo. Nothing is learned in incognito mode or in password fields, as before
- New test `LearnedTypoTest.twoUndosStopTheCorrectionForGood`
- `PLUGINS.md` (settings keys) and `README.md` updated

## 11.2.22
- Space bar: new "Swipe up / down" setting (Settings > Gestures > Space): move the cursor between lines or change the language.
- Fast typing: stray symbols like * and # no longer appear when your finger flicks while typing quickly.
- Effects mod: sparks are now off by default and fully customizable (amount, size, colors, fall, lifetime, speed), with new Sparks, Sand and Snow presets.

## 11.2.21
- Fix: swipe typing no longer leaves the first key stretched and pressed (with its popup) for the whole swipe; the key is released as soon as the swipe starts
- Incognito: the keyboard now honors the app's own "no personalized learning" flag (private tabs in browsers): nothing is learned, mods see no text, system spellcheck stays off, and the incognito icon shows on the menu button and the space bar. The manual incognito toggle shows the same icon
- Animation packs (file version 2): export and import now carry your custom press animations plus the chosen press and popup animation, speed, panel transition and keyboard-open animation. Version 1 files still import
- Panel transitions are customizable (style, fade times, start size, slide distance, spring) with a live preview; the presets keep their old look
- New: keyboard opening animation (fade, grow or slide from below), off by default; plays each time the keyboard appears

## 11.2.20
- Built-in 3D engine: a `gl` layer can have `scene: { models, camera, lights, objects, ambient, fog }` and the keyboard draws it with its own lit renderer, with no shader code (a layer with a scene needs no `frag`)
- Models: `.obj` (with `.mtl`) and `.glb` / `.gltf` from a `.zip` mod, plus built-in shapes `cube`, `plane`, `sphere`, `cylinder`, `quad`; per-object `pos`, `rot`, `scale`, `visible` and `material` (color, emissive, specular, shininess, texture, unlit, doubleSided, alphaCut)
- Lights: up to 8 point and sun lights, ambient light and fog, lit per pixel
- Shared depth: the objects are drawn after the layer's shader into the same depth buffer, and a background shader can read the camera (`uViewProj`, `uInvViewProj`, `uCamPos`, `uCamForward`, `uCamRight`, `uCamUp`, `uCamParams`) and write `gl_FragDepth`
- `kb.scene(id, patch)` changes the camera, lights, fog or objects of a live scene; `kb.supports("scene3d")`
- New example plugin `gl_scene.js`; the plugin test tool accepts a `gl` layer with a `scene` and no `frag`
- Pictures of a scene share the layer's texture pool (up to 640 pictures)
- `PLUGINS.md` (new section **3D scenes**) and `README.md` updated

## 11.2.19
- Fix: Lua mods failed to load in the release app with `no non-static method LuaPluginRuntime.dispatchHost` (the code shrinker removed the method that the native Lua engine calls); the ProGuard rule now keeps it, like for QuickJS

## 11.2.18
- Lua 5.4 as a third script engine next to Rhino and QuickJS: a mod can be a `.lua` file with its manifest in a `--[=[ @plugin { … } ]=]` comment (or `"scriptEngine": "lua"` in a `.json` or `.zip`)
- Same `kb.*` API, permissions and call limits; tables stand for objects and lists, `kb.json`, `kb.storage`, `print` and `require` are built in
- Sandbox: no `io`, `os`, `debug`, `package` or file loading, text chunks only, 64 MB of memory, and a script that runs too long is stopped even inside `pcall`
- Exporting a Lua mod saves a `.lua` file; new example plugin `hello.lua`
- `PLUGINS.md` and `README.md` updated

## 11.2.17
- Fix: a picture chosen in a mod's image setting was always refused with "The picture could not be read" (the size check treated its normal empty answer as a failure)

## 11.2.16
- Picture settings for mods: a config option with `"type": "image"` lets the user pick a picture from the gallery; `kb.config().photo` goes straight into `textures: { iTex0: ... }`
- An empty texture source is now an empty slot (one transparent pixel) instead of a mistake, so a mod can draw a placeholder until a picture is chosen
- The picture is kept in the app's private storage (2048 px at most), is readable only by the mod that asked for it, and is deleted with the mod
- New example plugin `gl_photo.js` (a cube with your photo); `kb.supports("imageSettings")`; the plugin test tool runs a mod with and without a chosen picture
- `PLUGINS.md` and `README.md` updated

## 11.2.15
- Image textures in GLSL layers (`textures: { iTex0: "brick.png" }`), with wrap, filter and mipmap options
- In-app updates find the newest GitHub release with a signed APK and verify the download; new "Release APK" workflow
- Info notes, search field and update card match the glass look of the settings panel
- `PLUGINS.md` and `README.md` updated
