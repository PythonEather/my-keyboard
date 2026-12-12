# Changelog

Expressive Keyboard Pro, an independent fork. Each version's full notes are in `release-notes/` and on its GitHub release.

## 12.1.0beta93

- New: the Animations page and the Size and position page are redesigned to the new look. Compact slider tiles (name, big value, slim bar), option tiles with a small picture, round-icon cards and a live preview on top of Size. Animations has a Colour wave strip, a Neighbouring keys picture with "How neighbours move", an empty-state card and an animation pack share row on Custom. Size and position has a live keyboard picture, a picture for the emoji key, the frame and the bar above the keys, a density card with growing letters, one-handed mode as three little phones and a floating window picture. The Profiles tab has a note card, an empty state with one button, and share cards.
- Fix: the Position tab now lists Keyboard scale (DPI), One-handed mode and Floating keyboard in that order. The paste bar sizes moved into "Bar above the keys".

## 12.1.0beta92

- New: the Themes page is redesigned in three tabs. A short "Now wearing" strip stays under the tabs (a small keyboard, the theme name, its colours and a round Try typing button that opens a box to type in). Themes: filter chips, a swipeable carousel of theme cards, Light / Dark / AMOLED, accent colours and Liquid Glass. Custom: Edit your current theme, From scratch, Import, a shelf of your saved themes with Save, and three steps. Auto: one card for day and night (by time, by sunset or with the system, with a Day and a Night tile) and one card for the theme of each app.

## 12.1.0beta91

- New: the Settings home screen is redesigned. A small "Expressive Keyboard Pro" line over a big "Settings" title; the "What's new" card is a hero with the version and a little keyboard; a row of quick switches (Haptics, Sound, One-hand); Appearance as a bento (Themes tall with the theme colours, Animations wide and dark); Input as one rounded list; Tools and App as wrapping pills. Plugins that arrange Settings and pinned pages still work.

## 12.1.0beta90

- New: 30 animation styles for the keyboard opening and the panels (Settings, Animations, "New animation styles (30)"): Premium, Shapes, Playful and 3D. Each has its own spring, with a live sample and sliders. The old styles stay.

## 12.1.0beta89

- New: Bangla layouts. Jatiya (the national layout) and Probhat as fixed layouts, and Avro phonetic, where Roman letters become Bangla (ami → আমি). The existing Bangla layout stays. Avro phonetic has no word suggestions yet.
- Fix: closing the clipboard (and other panels) back to the keys plays the panel's own exit instead of waiting for the keys to animate in.

## 12.1.0beta88

- New: iOS and HyperOS 3 transitions. They are new choices for how the keyboard opens and how panels (emoji, clipboard and the others) switch, and a new "App screens" section sets how the settings pages change. The old transitions stay, and "Normal" is still the default for the settings pages.

## 12.1.0beta87

- New: simple mode for games (Settings, energy saving page). In landscape, in the apps you choose, the keyboard drops its theme, animations, effects and plugin scripts. Typing features stay on. Material You colours are optional and off by default.

## 12.1.0beta86

- Speed: Key push and Shockwave no longer ask each key for its place on screen on every frame of an effect; the place is kept when the keys are laid out. With both off nothing changes.

## 12.1.0beta85

- Speed: the baseline profile now also lists the key grid, the panels (clipboard, emoji), the animations and the key effects, so Android can compile them ahead of time. The beta 84 profile caught trivial functions as the slowest part of a 660 ms frame, which is what code still run by the interpreter looks like.
- Diagnostics: the deep profile's conditions line says whether Android has compiled the app with its baseline profile.

## 12.1.0beta84

- Speed: the motion sensors (tilt, gyro, shake) now report on a thread of their own. A profile showed this phone's system making a slow call for every sensor event on the main thread (about 6% of its busy time).
- Speed: the automatic backup runs at the lowest priority and waits until the keyboard and any game screen are off the screen (it used 9 s of processor while the keyboard was in use).
- Speed: with Key push or Shockwave switched off, a key's layer code reads no state at all.
- Diagnostics: the deep profile's conditions line now also says whether motion sensors are listening and which accessibility services are on (package names only).

## 12.1.0beta82

- Diagnostics: new "Deep profile (beta)" section. A 30 second run that says what the main thread was busy with (by kind of work and by function), what the slow frames waited for, how often the key views and the key grid ran their code, how long building key shapes took, and which threads used the processor. The result is added to "Share report".

## 12.1.0beta81

- Colors and Themes: the preview is the real keyboard keys and you can type on them (a "Try typing" switch brings back the drawn picture; plugin themes keep their own preview).
- Vibration & sound: the two switches no longer draw over the Custom sliders.
- App language: the "System default" button is no longer cut off.
- "What's new" is not shown twice when it is pinned under Important.

## 12.1.0beta80

- Plugin Studio shows a note when it opens: it will be removed on 25 December 2026 and PocketKey, a QuickJS editor, replaces it. PocketLight's landscape Studio does not show it.
- PocketLight is full screen: the intro, the start screen and the landscape Studio hide the status and navigation bars (a swipe from the edge shows them for a moment).
- The "What's new" card on the Settings home screen is smaller.

## 12.1.0beta79

- The PocketLight button is a Launch button: a short intro (the logo grows out of black with a ring and a glow), then the Studio start screen. The "coming soon" page and the Studio alpha warning are removed.
- A closed game no longer leaves its 3D layers over the keys: layers a mod puts over the keys while its screen is open are removed when the screen closes (a log line says so).
- Test switches: flat keys, fast sun shadows, four lights at most, 16 bit lighting, 60 fps layers, skip and sort in every 3D scene, landscape turn in the GL pass and the physics world ahead are always on. No cut-outs, cap 50%, try higher, lock 100%, full-screen layers, pass split, flat colour, no sharpening and the generational Lua collector are removed. The Lua profiler and the old game window switch stay in Diagnostics.

## 12.1.0beta78

- MCP tools play_project and stop_project: an AI assistant can press Play in the Studio for up to 30 seconds, read the log, and Stop. The Studio must be open on the project (Scene tab); play needs the Write switch, stop does not.
- A Play you press yourself is never ended by a tool. The run's own log shows `mcp: play requested`, `started` and `stopped (why)`.
- New MCP error codes E_NOT_OPEN, E_BUSY and E_WRITE_OFF. Documented in docs/MCP.md.

## 12.1.0beta77

- Animation state machines for skinned 3D models (Lua and JS): `anim = { machine = {...} }` with parameters and triggers, blend states (walk to run by speed), transitions that fade, and layers on some bones only. `kb.supports("animMachine")`.
- 3D particles: `particles = { smoke = { rate = 12, ... } }` in a scene patch. The engine moves them from fixed pools (no script call per particle), at most 16 emitters, 256 particles each and 800 in a scene, with lower caps on the Low and Medium quality tiers and a governor that thins the spawn rate when particles cost too much. `kb.supports("particles3d")`.
- MCP tools anim_kit, check_anim, particle_kit and check_particles: the references, and a dry run of a machine or of emitters without the phone. Documented in docs/MCP.md.
- Example plugin "Particle stress test" for finding what a phone can take.

## 12.1.0beta76

- Pathfinding for Lua plugins (kb.path): A* on a grid or on waypoints, no navmesh. Smooth paths, costs, blocked cells, a cap on every search, log lines.
- Save data for Lua plugins: kb.saves (slots, high scores, export and import), in the same format as the JavaScript one.
- MCP tools path_kit and read_saves, documented in docs/MCP.md.

## 12.1.0beta75

- Positional audio for Lua and JS plugins: kb.audioListener({ x, y, z, yaw }) and a pos option on kb.playAudio and kb.setAudio. The engine sets pan, volume and doppler pitch from the distance and direction. New options: doppler, refDistance, rolloff.
- kb.supports("positionalAudio"), log lines for the listener and the first positional sounds.
- MCP tool audio_kit: the reference and the audio lines of a project, documented in docs/MCP.md.
- Licenses screen lists Jolt Physics, Lua, QuickJS and the PocketLight engine.

## 12.1.0beta74

- In-game UI kit for Lua plugins (kb.ui): button, pedal, stick, steering slider and gauge.
- MCP tools for it: ui_kit and set_controls, documented in docs/MCP.md.

## 12.1.0beta73

- MCP write tools (write_file, replace_in_file, edit_object, add_object, set_enabled, undo), behind a Write switch that is off by default.

## 12.1.0beta72

- Public link: the phone connects out to the PocketLight relay, so an AI app can use the read-only tools. Off by default (AI (MCP) page).

## 12.1.0beta71

- **MCP server fix.** The server now listens on the IPv4 address 127.0.0.1 by number. Beta 70 asked Android for "the loopback address", which can be the IPv6 `::1`; a client that connects to 127.0.0.1 is then refused at once even though the console says it is listening. The page now shows the address the server really uses, runs a self-check after a start (it connects to its own address) and shows the result. The console says why the server stopped, and a failed accept is logged and retried instead of ending the server silently.

## 12.1.0beta70

- **MCP server (read-only).** PocketLight start screen → **AI (MCP)**: a switch (off by default) that lets an AI app on the same phone read your projects through eight tools: status, projects, files, a text file, the objects of a scene, the script log, a syntax check and the MCP console. A token in the link keeps others out, **New token** kills the old link at once, and every call shows in an error console with its result, time and, for a failure, a code and a hint. Nothing it can call changes a project. Tools and errors are in `docs/MCP.md`.

## 12.1.0beta69

- **Quality tiers** (Low, Medium, High, and Auto in Diagnostics → Graphics quality): lights per pixel, the highest resolution and frame rate, a draw distance and the cheap sun shadow follow the tier. Auto starts from the phone's memory, goes down a tier when the resolution is at its lowest and frames are still too long, and tries one up after a long calm run. `kb.quality()` tells a plugin the tier; check `kb.supports("qualityTiers")`. Notes in `release-notes/12.1.0beta69.md`.

## 12.1.0beta68

- **Terrain collision.** `kb.terrainMesh(path, place)` gives the `vertices` and `indices` for `kb.physics.addMesh`; `kb.terrainHeight(path, x, z, place)` gives the ground height, or nothing outside the terrain. `place` is the terrain object's `{ pos, scale }`; rotation is not supported. It is not automatic: the plugin has to call it. Check `kb.supports("terrainCollision")`.
- **Map objects in a scene file.** Moving, rotating or resizing an object that comes from the linked map is now kept: Save scene writes it into the map file. Colour and visibility of map objects, and the map's ground plane, are still not saved. The map file is rewritten in the Studio's layout (all fields are kept).

## 12.1.0beta67

Scenes get a sky (`skybox`) and the Studio gets a **Sky and fog** panel with a fog on/off switch. Notes in `release-notes/12.1.0beta67.md`.

## 12.1.0beta66

Plugin Studio: a syntax check before Save & Run (popup with the line, Go to line, Save anyway) and while typing; a faster code editor for big scripts; per-object cost in the Inspector; an object library; terrain files with a brush; scene files can link a map and name entities. Notes in `release-notes/12.1.0beta66.md`.

## 12.1.0beta65

A project made in the PocketLight start screen no longer draws on the keyboard until you press Play. Notes in `release-notes/12.1.0beta65.md`.

## 12.1.0beta64

PocketLight start screen: 17 built-in templates (Baseplate, Flat terrain, Village, Castle, Suburban, Racing, Pirate island, Western, City, Obby, Starting place, Capture the flag, Arena, Combat, Room, Empty map, Starter game), a page for each of your projects, your own templates and a template importer. Notes in `release-notes/12.1.0beta64.md`.

## 12.1.0beta63

Scene files: Save scene, open a scene file without running the plugin, `kb.loadScene`; the paste chip no longer shows a game's text through it. Notes in `release-notes/12.1.0beta63.md`.

## 12.1.0beta62

Docked Studio: drag a model from the Project panel into the scene. Notes in `release-notes/12.1.0beta62.md`.

## 12.1.0beta61

Docked Studio: rotate and scale handles with a Move / Rotate / Scale switch. Notes in `release-notes/12.1.0beta61.md`.

## 12.1.0beta60

Docked Studio: edit mode and play mode with a Stop button. Notes in `release-notes/12.1.0beta60.md`.

## 12.1.0beta59

Docked Studio: the scene loads without playing the game first, and a free fly camera with speed levels. Notes in `release-notes/12.1.0beta59.md`.

## 12.1.0beta58

**This is beta 58 of 12.1.0.** The docked Studio keeps its Scene tab in memory and sends frames only while it is shown (less lag when switching tabs and typing), and gets a camera joystick and an X button to deselect. Full notes in `release-notes/12.1.0beta58.md`.

## 12.1.0beta57

**This is beta 57 of 12.1.0.** The Studio keeps the first 3D scene a plugin sends on disk and shows it without starting the game. Full notes in `release-notes/12.1.0beta57.md`.

## 12.1.0beta56

**This is beta 56 of 12.1.0.** PocketLight Phase 4, step 2: the docked Studio draws its scene view with the real renderer, with an orbit camera of its own, tap-to-select with an outline, play / pause / step in the top bar (the Studio sends the plugin's frame events), and Unity-style number fields in the Inspector. Full notes in `release-notes/12.1.0beta56.md`.

## 12.1.0beta55

**This is beta 55 of 12.1.0.** PocketLight Phase 4, step 1: the docked, Unity-style Plugin Studio, opened from PocketLight's "Open Studio (alpha)".

- Dark landscape editor: top bar with play (Save & Run), undo and versions, and tabs for Scene, Files, Code, Log, Patch and Shell.
- The Scene tab has Hierarchy on the left, the scene view in the middle, Inspector on the right and a Project panel (files as icons, Console tab) along the bottom. Each panel folds away. New Gizmos switch for the move arrows.
- The real renderer in the scene view, a free camera, and dragging models from the Project panel come in the next betas.

## 12.1.0beta54

**This is beta 54 of 12.1.0.** PocketLight Phase 3, step 2: tests that fail when an update breaks an old plugin. The app itself does not change.

- `app/src/test/resources/compat` holds a frozen set: the 17 plugins and 14 examples the app shipped at beta 53, and a map and an entity file written before the `version` number existed.
- `PluginCompatTest` and `WorldCompatTest` load all of them with the app's own parsers, and also the plugins the app ships now. One that stops loading fails the test.
- A new GitHub workflow, "Old plugins still load", runs them on every push. It does not stop the APK build.

## 12.1.0beta53

**This is beta 53 of 12.1.0.** PocketLight Phase 3, step 1: the contract numbers. Plugins and files that have no number work exactly as before.

- A plugin can say `"engine": 1` in its header. A missing field means 1. A higher number is refused with a message to update the app, before anything else in the header is read.
- `kb.engine()` returns the engine number of the app.
- Map and entity files can say `"version": 1`. A missing one means 1. A file with a higher version is refused and the `problems` list says which file needs a newer app. The `version` of an entity is no longer passed to the script in `data`.
- The contract is written down in `docs/POCKETLIGHT.md`, and `PLUGINS.md` points to it.

## 12.1.0beta52

**This is beta 52 of 12.1.0.** PocketLight Phase 2: the pack can hold compressed pictures.

- "Pack models" also makes ETC1 copies of pictures without transparency. 3D scenes use them on OpenGL ES 3.0 and newer. "Remove pack" goes back.
- Checking that a packed .obj model has not changed no longer reads the whole file as text.
- The report has a new "3D pictures" line, and packed model loads show the time of that check.

## 12.1.0beta51

**This is beta 51 of 12.1.0.** PocketLight Phase 2: .obj models can be packed.

- "Pack models" now packs .obj models too. If the model or a .mtl file it names changes, it is loaded the old way.
- The report's "3D model loads" line keeps up to 48 loads, so a run before packing and a run after both fit.

## 12.1.0beta50

**This is beta 50 of 12.1.0.** PocketLight Phase 2: games can load models from a pack.

- Studio's Files tab has "Pack models" and "Remove pack" when the plugin has .glb or .gltf models. The pack is kept inside the app, not in the plugin.
- A model that reads another file is skipped. A model that changed since packing is loaded the old way.
- The report has a new line, "3D model loads", saying for each model whether it came from the pack or was parsed, and the time.

## 12.1.0beta49

**This is beta 49 of 12.1.0.** PocketLight Phase 2, step 1: the pack file format. Nothing in the app uses it yet, so this build behaves like beta 48.

- New `ModelPack.kt`: the `.plpack` format. A pack holds models already converted to the engine's own form (parts, materials, skeleton, animation clips), so a game start can read numbers instead of parsing a .glb. It is written and read in plain Kotlin with no Android classes.
- A pack item remembers the size and CRC32 of the file it was made from. If that file changed, the item is not used, so editing a model in Studio never shows an old copy.
- A reader refuses a pack with a major version it does not know and skips item types it does not know. Damaged data gives "no model" instead of a crash, and the caller loads the original file as before.
- Parts that share a material still share it after reading. Textures keep their original PNG or JPEG bytes.
- New `ModelPackTest.kt` (16 tests): a model comes back unchanged, including one made by the real glTF reader with a skin and two clips; changed source, damaged and cut packs, a newer version and an unknown item type are all handled.
- Next steps: load models from a pack, then a Studio button that makes the pack.

## 12.1.0beta48

**This is beta 48 of 12.1.0.** Plugin Studio from the PocketLight page, in landscape, behind an alpha warning.

- The PocketLight page has a new button, "Open Studio (alpha)". It first shows a warning that this part is early and unfinished, then lets you pick one of your own plugins or start a new game, and opens Plugin Studio in landscape.
- The screen goes back to its old direction when Studio closes. Opening Studio from a plugin card or from "New in Studio" works as before, in portrait.
- The main settings screen now handles a screen turn itself instead of being rebuilt by it, so Studio stays open when the phone turns.
- Studio is still the old portrait layout, only turned. A real landscape Studio is later work.

## 12.1.0beta47

**This is beta 47 of 12.1.0.** A test switch for 60 fps in the 3D layers.

- New switch in Diagnostics: "Draw 3D layers at 60 fps (test)". It ignores the frame rate a plugin asks for (30 fps for most) and tries 60 fps on every 3D layer. Off by default. Close and open the game after changing it.
- The resolution governor judges frames against the 60 fps budget (16.7 ms) while the switch is on, so it will lower the resolution to chase it. The phone's heat still lowers the frame rate as before.
- The report's `3D test switches` line now shows `60 fps true` or `60 fps false`.

## 12.1.0beta46

**This is beta 46 of 12.1.0.** 3D lighting in 16 bit maths is now on by default.

- The lighting maths of the 3D scene runs in half precision where it is safe (positions, distances, shadows and fog distance stay in full precision). In the beta 45 test on the Redmi 9C the world layer's draw time fell from 19.2 ms to 12.1 ms.
- The switch stays in Diagnostics. Turn it off if you see banding or flicker. If the phone refuses the shader, the normal one is used.
- The 3D scene shader is compiled once more on the first start after this update.

## 12.1.0beta45

**This is beta 45 of 12.1.0.** A test build for the cost of the last 3D pass.

- The last 3D pass now scales its sharpening with how much the frame is stretched. At 100% (no stretch) it is off, so the pass reads the picture once instead of five times per pixel. From about 80% down it is at full strength, as before.
- To check: compare `last pass` in the `3D pass split` rows at 100% with beta 44 (world at 100% was 12.4 ms).

## 12.1.0beta44

**This is beta 44 of 12.1.0.** A test build for clean 3D resolution runs.

- New test switch in Diagnostics, off by default: Lock 3D resolution step at 100%. The resolution never drops by itself (no automatic step, no heat step, no remembered step), so a run measures one resolution only. It can lag.
- New test switch in Diagnostics, off by default: Draw 3D layers at full screen size. It ignores the scale a plugin asks for. Heavy on slow phones, for finding the real cost.
- The `3D frames` and `3D pass split` rows now say the scale the layer's plugin asked for, for example `world at 100% (layer scale 50%)`, and the pass split rows now name the layer. Before, the 100% only meant the host step, and a plugin scale was hidden.

## 12.1.0beta43

**This is beta 43 of 12.1.0.** A test build for the cost of a 3D frame.

- The report has a new `3D pass split` part: how long the graphics chip needs for the background, the 3D scene and the last pass, by resolution.
- Four test switches in Diagnostics, all off by default: 3D flat colour shader, 3D lighting in 16 bit maths, no sharpening in the last 3D pass, and the pass split itself. If the phone refuses the 16 bit shader, the normal one is used.

## 12.1.0beta42

**This is beta 42 of 12.1.0.** A test build for 3D resolution.

- The report has a new `3D frames` part: frame rate and frame times of each 3D layer, by resolution (the older `Play only` line times the main thread only).
- Three test switches in Diagnostics, all off by default: 3D shader without cut-outs, cap 3D resolution at 50%, try a higher resolution when stable.

## 12.1.0beta41
Forty-first beta of the performance update. Full notes: `release-notes/12.1.0beta41.md`. The 3D scene shaders are kept on disk, and the report says whether each shader was loaded or compiled.

## 12.1.0beta40
Fortieth beta of the performance update. Full notes: `release-notes/12.1.0beta40.md`. Emoji suggestions in the suggestion strip and faster glide start (both from the original 11.3.1), and a 3D scene binds a picture once for a run of objects that share it.

## 12.1.0beta39
Thirty-ninth beta of the performance update, the first of Phase 1. Full notes: `release-notes/12.1.0beta39.md`. A switch in Performance (beta) runs Lua plugins with the generational garbage collector (off by default), and the report gets a `Lua collector` line with the mode and the collector's time.

## 12.1.0beta38
Thirty-eighth beta of the performance update. Full notes: `release-notes/12.1.0beta38.md`. This is a measuring build: it changes no behaviour.

## 12.1.0beta37
Thirty-seventh beta of the performance update. Full notes: `release-notes/12.1.0beta37.md`. Plugins that build a physics mesh (`kb.physics.addMesh`) no longer wait for the slow conversion of big lists: the native code does it.

## 12.1.0beta36
Thirty-sixth beta of the performance update. Full notes: `release-notes/12.1.0beta36.md`. This is a measuring build: it changes no behaviour.

## 12.1.0beta35
Thirty-fifth beta of the performance update. Full notes: `release-notes/12.1.0beta35.md`. This is a measuring build: it changes no behaviour.
- **The `Physics:` line of Diagnostics splits `kb.physics.addMesh`** into reading the script's lists, the native call and the wait for the physics lock. The beta 34 report had 270 ms and 132 ms in one call and could not say which part it was.
- **Slow-frame lines say where a game screen stood**: `game screen starting`, `game screen open` or `game screen closed 2.3 s ago`. The key grid stalls of 216 to 550 ms could not be placed at a game's start or its end.

## 12.1.0beta34
Thirty-fourth beta of the performance update. Full notes: `release-notes/12.1.0beta34.md`.
- **The check of a downloaded update file runs off the main thread.** Reading the package info and the signatures of the downloaded APK stood 332 ms on the main thread in a slow-frame entry of the beta 33 report. It runs on the IO thread now.
- **What to send for beta 34 is in `perf/BASELINE.md`**

## 12.1.0beta33
Thirty-third beta of the performance update. Full notes: `release-notes/12.1.0beta33.md`.
- **The beta 31 switch is gone** ("Landscape games: turn the picture, not the screen"). It put every GL layer on the TextureView, and its report showed 13.1% slow frames against 5.0%.
- **"Landscape games: turn the picture in the GL pass" is on by default** (Diagnostics -> Tests keeps the switch; off means Android turns the screen as before). In the beta 32 report on the Redmi 9C the game screen opened in 269 ms to `onCreate` (beta 31, screen turned by Android: 993 ms), the layer was a SurfaceView with the frame turned in the last GL pass, and open and close looked smooth.
- **A PocketLight button on Plugins and mods**, under the add tiles, opens a "coming soon" page: pure black, glowing white orbs behind the logo, and a full description of PocketLight as a game engine that runs in the keyboard and does not compile an APK. The Plugins and mods page is otherwise unchanged. The page is in English and Russian.
- **Not changed, on purpose:** no shader warm-up (the 1.1 s GL layer build is a first-run cost, the program binary is already cached on disk) and no change to how the keyboard is measured when a game opens (the beta 32 report was the first run after an install, so the stalls in it are not proof).
- **What to send for beta 33 is in `perf/BASELINE.md`**

## 12.1.0beta32
Thirty-second beta of the performance update. Full notes: `release-notes/12.1.0beta32.md`.
- **A second test switch: "Landscape games: turn the picture in the GL pass"** (Diagnostics -> Tests, off by default). Like the beta 31 switch, a landscape game on an upright phone opens in an upright game screen and Android never turns the display. A GL layer that fills the screen stays on the SurfaceView (beta 31 had to use the TextureView, and its report showed 21 to 34 ms swaps and 13.1% slow frames against 5.0%). The landscape frame is drawn at its own size into the smooth-scaling buffer and the last pass, which already stretches it to the surface, now reads it turned by 90 degrees. Controls and the HUD are turned by the app as in beta 31, and touches are mapped back as before.
- **No regex in two clipboard helpers.** The Links filter test and the long-text preview are plain string code now. In the beta 31 report the main thread stood 314 ms in a regex search from the clipboard panel while a game closed; the exact caller is not proven, so this may not be all of it.
- **The report says what the GL pass did** (`GL layer view: ... frame turned 90 degrees in the last GL pass`).
- **What to send for beta 32 is in `perf/BASELINE.md`**

## 12.1.0beta31
Thirty-first beta of the performance update. Full notes: `release-notes/12.1.0beta31.md`.
- **A test switch to turn the picture, not the screen** (Diagnostics -> Tests, off by default). A game that asks for landscape, on a phone held upright, opens in an upright game screen and the keyboard draws the picture turned itself, the same way the old keyboard window did. Android is never asked to turn the display, which is where the 900 ms start, the redraw of the keyboard when the screen turns and the 446 ms wait before the screen is gone came from in the beta 30 report. GL layers in such a screen use the TextureView, because a SurfaceView cannot be turned.
- **A physics world is made ahead** (Diagnostics -> Performance (beta), on by default; the first switch in the list that beta 29 emptied). When a plugin that mentions `kb.physics` starts, one world is made on the warm-up thread, and its `create` takes it. In the beta 30 report `PhysicsNative.create` stood 299 ms on the script thread. Only a `create` with the default body limit takes it.
- **The close of a game screen is traced** from the moment the plugin closes it: the steps with their length (plugin handler, `finish()`, `onPause`, `onStop`, the GL surface wait, `onDestroy`), the longest gap between frames, and every stretch where the main thread stood in one place for about 60 ms or more, with the calls above it. The `close:` part of the `Game screen:` line has the steps, and `Close stall:` lines follow it.
- **Shader build times in the report.** `Shader programs built` lists, for the GL layer and the three 3D scene programs, how many were built, the total and the longest time (compile, link and the link check). It is there to show whether the 148 ms first frame of a game is shader work.
- **Physics line in the report.** `Physics:` shows the library load and the world made ahead (on the warm-up thread), and how many worlds mods created, their time on the script thread and how many came from the world made ahead.
- **What to send for beta 31 is in `perf/BASELINE.md`**

## 12.1.0beta30
Thirtieth beta of the performance update. Full notes: `release-notes/12.1.0beta30.md`.
- **The game screen no longer asks Android to turn the screen from `onCreate`.** The direction is in the manifest now: there is one Activity class for landscape, the other landscape, portrait and locked as held, and the launch picks the class from the plugin's `display` and `"orientation"`. In a beta 28 report the old call (`requestedOrientation`) was 261 of the 269 ms of `onCreate`, a blocking call to Android on the main thread.
- **Close timing in the report.** The `Game screen:` line gets a `close:` part: how long `finish()` took, how long until the Activity was gone, and the longest gap between frames right after. It is there to find the 250 to 680 ms stall when a game closes.
- **The `open:` part of the line changed.** It no longer says how long turning the screen took (it is no longer asked); it names the Activity class that set the direction.
- **What to send for beta 30 is in `perf/BASELINE.md`**

## 12.1.0beta29
Twenty-ninth beta of the performance update. Full notes: `release-notes/12.1.0beta29.md`.
- **Every performance switch is the default way now, and the switch is gone.** The page Diagnostics -> Performance (beta) listed 48 switches (short frame limit, GL mesh feed, instanced and flat 3D scenes, packed and flat Lua data, native JSON and noise, background audio, physics and dictionary work, off-thread questions to the typing app, GL thread priority, SurfaceView in the game screen, remembered and smooth resolution, the game screen, and more). They were all on by default; none can be turned off any more, and their stored values are cleared once.
- **The Performance (beta) section stays empty on purpose.** It shows only while the list `PERF_BETA_FLAGS` has an entry, so the next test switch is one line.
- **Off by default and still switchable, now in Diagnostics -> Tests:** Lua profiler, flat keys, fast sun shadows, four lights at most, skip and sort objects in every 3D scene.
- **New in Diagnostics -> Tests: "Full-screen games in the keyboard window (old way)"** (off by default). It replaces the old game-screen switch for a game that needs typing inside the game, `pointer` events or the one-handed keyboard.
- **Beta 28 test result in `perf/BASELINE.md`**

## 12.1.0beta28
Twenty-eighth beta of the performance update. Full notes: `release-notes/12.1.0beta28.md`.
- **The tested rendering features are the default way now.** "Full-screen games in their own screen", "GL layers on a SurfaceView in the game screen" and "Smooth resolution scaling" are on by default, and a phone that still has them off from the test period starts on them once. Each can still be turned off in Diagnostics -> Performance.
- **A SurfaceView is only used in the game screen.** Layers in the keyboard window keep the TextureView, because a SurfaceView does not show there.
- **`"orientation"` in the manifest** (`portrait`, `landscape` or `any`, `kb.supports("screenOrientation")`) says how a game screen is held. A portrait game, such as a puzzle game, no longer asks Android to turn the screen.
- **The test switch "Game screen: do not turn the screen" is gone**, replaced by `"orientation": "any"`.
- **Beta 27 test result in `perf/BASELINE.md`**

## 12.1.0beta27
Twenty-seventh beta of the performance update. Full notes: `release-notes/12.1.0beta27.md`.
- **Skip and sort objects in every 3D scene (test)** (Diagnostics -> Performance, off by default). Culling (skip objects outside the view) and near-to-far drawing of solid objects were only on for a scene that set `culling: true`. With the switch on, every scene that says nothing about `culling` gets both; `culling: false` still wins.
- **`drawDistance` for 3D scenes** (`kb.supports("sceneDrawDistance")`). A scene can name a distance; objects further away than that, measured to the nearest edge of their box, are not drawn and cast no shadow.
- **Game screen open time in the report.** The `Game screen:` line now says how long the Activity took to start, how long its `onCreate` took, and how much of that was asking Android to turn the screen.
- **"Game screen: do not turn the screen (test)"** (off by default). Skips that request, to find out whether it causes the 240 to 330 ms stall when a game screen opens. A landscape game shows sideways while it is on.
- **Beta 26 test result in `perf/BASELINE.md`**

## 12.1.0beta26
Twenty-sixth beta of the performance update. Full notes: `release-notes/12.1.0beta26.md`.
- **A GL layer starts at the resolution step it last settled on** (Diagnostics -> Performance, "Start GL layers at the last resolution that held", on by default). Every layer used to start at full resolution and spend its first seconds there before the governor stepped down. A step is saved per layer after it has held for about four seconds. A minimum that locks the resolution (`minScale` 1) still wins
- **Smooth resolution scaling (test)** (off by default). The screen surface keeps one size; the frame is drawn smaller inside a buffer of that size and a last pass stretches it, in steps of 7% instead of 15%, with no surface resize. A second switch, "Sharpen when scaling smoothly" (on, used only with smooth scaling), makes that pass sharpen edges
- **Report:** a `GL resolution:` line under `GL layer view:` says whether the surface is resized or scaled smoothly, and the step the layer started at
- **Beta 25 test result in `perf/BASELINE.md`**

## 12.1.0beta25
Twenty-fifth beta of the performance update. Full notes: `release-notes/12.1.0beta25.md`.
- **`kb.keyboardSize()` measures the game screen while a game runs in its own Activity.** It measured the hidden keyboard window, so a plugin that sizes its screen from it (Jade Peaks does, at the start and once a second) laid out its controls, its projection and its world markers (the Gate of Stars) for the wrong shape. In the first moments, before the Activity has laid out, it answers with the size the canvas will have
- **Closing a SurfaceView game no longer waits for the whole clean-up.** The main thread waits only until the drawing thread has let go of the window surface (the old wait was about 300 ms in the beta 24 report); deleting textures, meshes and the context goes on in the background
- **Report:** the `Game screen:` line adds the canvas size in dp, `Game screen: own Activity, canvas 800 x 360 dp`
- **Beta 24 test result in `perf/BASELINE.md`**

## 12.1.0beta24
Twenty-fourth beta of the performance update. Full notes: `release-notes/12.1.0beta24.md`.
- **Full-screen games in a screen (Activity) of their own** (Diagnostics -> Performance, "Full-screen games in their own screen (test)", off by default). A plugin screen that fills the screen and does not ask for keys opens in `GameActivity`, in the keyboard's own process, so nothing is copied and memory stays the same. Android sees a game in the foreground instead of a keyboard window that gets hidden, and a SurfaceView layers properly on a normal window. Back, the cross, Home or turning the screen off closes the game. A screen with keys stays in the keyboard window, and so does one that Android does not start within 1.5 s
- **The report says where the game screen ran** (`Game screen:` line), and the slow-frame log follows the game window
- **Beta 23 test result in `perf/BASELINE.md`:** with the SurfaceView switch on inside the keyboard window the 3D world did not show at all (the app behind the keyboard showed through; the HUD still drew)

## 12.1.0beta23
Twenty-third beta of the performance update. Full notes: `release-notes/12.1.0beta23.md`.
- **A switch to draw GL layers and 3D scenes on a SurfaceView** (Diagnostics -> Performance, "GL layers on a SurfaceView (test)", off by default). A SurfaceView goes to the screen compositor as a layer of its own, so the keyboard window no longer copies every frame the way it does for a TextureView. The picture is then behind the keys and buttons, and what is behind the layer is not shown through it. Read when a GL layer starts (close and open the keyboard)
- **The report says which view the GL layer really runs on** (`GL layer view:` line after the 3D scene shader line)
- **Beta 22 test result in `perf/BASELINE.md`:** fast sun shadows and four lights at most did not change the frame times in the heavy fight scene, so the cost is not the shading. The two switches stay in the app, off by default

## 12.1.0beta22
Twenty-second beta of the performance update. Full notes: `release-notes/12.1.0beta22.md`.
- **Two switches to find out what a heavy 3D scene costs on the GPU.** Diagnostics -> Performance: "Fast sun shadows in 3D scenes" (the shadow picture is read once per pixel instead of nine times) and "Four lights at most in 3D scenes" (only the first four lights light the pixels). Both are off by default, so nothing changes until one is turned on; both are read when a 3D scene starts
- **The report says what the 3D shader was built with** (a line after the GL thread priority line), and a slow-frame line says at what resolution the GL layer drew (the resolution governor and the heat lower it)
- **Docs.** The beta 21 notes had a wrong way to test the process-end note (a force stop from Settings first hides the keyboard window, which closes the screen and wipes the note). They now say to use `adb shell am force-stop`

## 12.1.0beta21
Twenty-first beta of the performance update. Full notes: `release-notes/12.1.0beta21.md`.
- **The report says whether the app process ended while a plugin screen was open.** A note is written when a full-screen or floating plugin screen opens and wiped when it closes; a note still there at the next start means the process ended with the screen open. While a screen is open the app also notes a sign of life and its memory use (PSS) once a minute and every memory warning from Android. From Android 11 the report adds Android's own exit reason. Needs no setting
- **The GL drawing thread runs at a higher priority.** New switch "Higher priority for the GL drawing thread" in Diagnostics -> Performance (on by default; read when a GL layer starts). The report says what was asked and what the thread reports back, because Android can refuse without an error
- **Docs.** The beta 20 notes no longer name a plugin. `perf/BASELINE.md` has a section for a plugin game on the Redmi 9C with the first numbers and how to take a clean run

## 12.1.0beta20
Twentieth beta of the performance update. Full notes: `release-notes/12.1.0beta20.md`.
- **Lua plugins can cut a long job into pieces.** New for Lua mods: `kb.slice(fn, options)` runs a long loop in short pieces (6 ms of work by default, then a timer tick), `kb.pause()` marks where the loop may stop, `kb.over()` and `kb.budgetLeft()` ask how much of the piece is left, and `kb.clock()` reads the phone's clock in milliseconds. The screen and the keys get a frame between pieces, so a 300 ms world load stops freezing the keyboard. Check with `kb.supports("luaSlice")`
- **Why a plugin helper and not a Lua thread.** A Lua call runs on the main thread, which is why a long script freezes the keyboard. Moving it needs every one of the 21 call sites and the 172 keyboard functions to be sorted by thread; the findings and a step-by-step plan are in `perf/LUA_THREAD.md`. Nothing about how scripts run has changed
- **Docs.** `PLUGINS.md` has the new section "Long jobs in pieces"

## 12.1.0beta19
Nineteenth beta of the performance update. Full notes: `release-notes/12.1.0beta19.md`.
- **The physics library loads on another thread.** A script that uses `kb.physics` now gets the Jolt library loaded in the background when it starts. Before, the first physics call loaded it on the main thread and held the keyboard for 217 ms in the middle of a world load
- **`kb.haptic` no longer waits for the vibrator.** The call goes to one background thread (up to 4 waiting). It was seen holding the main thread for 86 ms
- **The report says whether the Lua profiler was on**, so a missing profile section is never a guess

## 12.1.0beta18
Eighteenth beta of the performance update. Full notes: `release-notes/12.1.0beta18.md`.
- **A Lua profiler for plugin authors.** A new switch, "Lua profiler (for finding slow plugin code)" in Diagnostics -> Performance, samples which Lua function is running and adds the slowest ones to the share report, with their file and line. Off by default; takes effect when a plugin loads
- **The report names slow host calls.** Any keyboard function a Lua plugin calls that takes 50 ms or more is listed with its name and the time of day (the last six)
- **`kb.overlay` is timed in two parts** (reading the elements, then publishing the layer), so the next change can go where the time is. Behaviour is unchanged

## 12.1.0beta17
Seventeenth beta of the performance update. Full notes: `release-notes/12.1.0beta17.md`.
- **The first key press after the keyboard starts no longer stalls for about 190 ms.** The first `toFloatOrNull` of a process compiles a large regular expression; it was reached from `KeyAccuracy.load` on the main thread. The keyboard now does it on another thread when it starts.
- **The baseline profile covers the scene and Lua bridge classes** (`SceneParser`, `SceneObject`, `SceneStore`, `SceneFlatPatch`, `LuaPluginRuntime`, `FlatReader`, `PackedNumbers`). The old rule `Scene3d*` matched only the renderer, so these ran cold after every install.

## 12.1.0beta16
Sixteenth beta of the performance update. Full notes: `release-notes/12.1.0beta16.md`.
- **The copy of the scene for drawing is updated in place.** Every `kb.scene` change used to build a new map of all 2000 objects for the drawing thread, although only a quarter of them changed (the `snapshot` part of the scene frame, about 5 ms on the Redmi 9C in the beta 15 run). Now, when a patch only changes objects, the map of the last copy is kept and only the changed objects are put into it. A patch that adds, removes or replaces objects builds the map as before.
- **A copy of an object shares its material, animation state and pose.** Copying a changed object made about five small objects; now it makes one. To make that safe, a patch puts a new material, animation state or pose into the live object before it changes anything, so a copy never changes under the drawing thread.
- **The view test answers early for objects well inside the view.** The test used to run the full box test (a 4 by 4 matrix product and eight corners) for every object that was not clearly outside, which is most of them. An object whose bounding sphere is wholly inside all six sides of the view is now answered at once. The answer is always the one the box test gives.
- **New switch** in Diagnostics -> Performance: "Update the 3D drawing copy in place" (on). Off = the beta 15 way of copying. Sharing the material, animation and pose of an object and the early view answer are not behind the switch (they give the same scene).
- No change to the benchmark file (still 1.4), so beta 16 runs compare with the beta 15 runs.

## 12.1.0beta15
Fifteenth beta of the performance update. Full notes: `release-notes/12.1.0beta15.md`.
- **A Lua `kb.scene` patch is read straight into the scene.** A patch that turns 500 objects used to make about 3000 small objects (a map and a list per object) that the garbage collector cleared 30 times a second, and then read them again. Now `pos`, `rot`, `scale` and `visible` go from the flat arguments to their place. A new object, a material, `anim`, `pose`, the camera, lights and every value of an unexpected shape go the old way, so the scene is the same. On a computer a call with 500 turned objects took 20 to 27 microseconds and 32 KB instead of 42 to 47 microseconds and 181 KB.
- **The list of pictures is kept.** Every `kb.scene` call used to look through all 2000 objects for pictures. Now the list is made again only when a patch adds or removes an object or names a `texture`.
- **New switch** in Diagnostics -> Performance: "Direct 3D scene patches from Lua" (on). Off = the beta 14 way, to compare on one build.
- **Where a `kb.scene` call spends its time.** With "Collect timings" on, the report and the saved scene benchmark lines get one more part: per call, the wait for the lock the drawing thread also takes, applying the patch, working out the pictures, and registering them.
- **Benchmark: 3D scene (Lua) 1.4** keeps the time over 33 ms for the next update. Version 1.3 threw it away, so on a 60 Hz screen it updated every third frame (about 20 a second) and could not reach 30. Compare 1.4 runs with 1.4 runs only.

## 12.1.0beta14
Fourteenth beta of the performance update. Full notes: `release-notes/12.1.0beta14.md`.
- **See-through objects are drawn in instanced batches.** The 404 draws of the beta 13 "Heavy scene" were the cost (13.5 to 14.5 ms of `rest`, whatever the shadows, lights or resolution): the same scene without see-through objects had `rest` 2.6 ms. Now neighbours in the far-to-near order that share a model and settings are one instanced call. The instances of one call are blended in order, so the picture is the same as before.
- **New switch** in Diagnostics -> Performance: "Instanced see-through objects" (on). Off = the beta 13 way, to compare on one build.

## 12.1.0beta13
Thirteenth beta of the performance update. Full notes: `release-notes/12.1.0beta13.md`.
- **Objects drawn one by one set only what changed.** Each such object (see-through ones, skinned ones, objects with a model of their own) used to send 21 GL calls: 8 uniforms, the texture and skin flags, two buffer binds, 8 attribute calls and the draw. Now the matrices and the colour are always sent, and a uniform, buffer or attribute setup is sent only when it differs from the object drawn just before. Objects that share a model and look cost about 6 calls instead of 21.
- **Same switch.** "Reuse unchanged 3D scene objects" in Diagnostics -> Performance also turns this off, so one switch compares beta 13 with beta 11 behaviour.
- The `gl calls` number of the `kb.glDebug` line and of saved scene benchmark lines now counts the calls that were really sent.

## 12.1.0beta12
Twelfth beta of the performance update. Full notes: `release-notes/12.1.0beta12.md`.
- **A patch that only moves the camera now costs almost nothing to copy.** When no object was named in a patch since the last copy, the copy of the scene for drawing uses the same list of objects again instead of rebuilding a 2000-entry map.
- **The matrix of a moved object is worked out faster.** The model matrix is written out directly instead of five 4x4 multiplications. It can differ from the old numbers by rounding only (about 1e-6). An angle of 0 skips its cosine and sine.
- **Less garbage per copied object.** A copy shares the position, rotation, scale and colour arrays with the object it came from (patches never write into them), so the keyboard collects less garbage while objects move.
- Both fixes follow the switch "Reuse unchanged 3D scene objects" in Diagnostics -> Performance: off gives the beta 10 way.
- **Benchmark: 3D scene (Lua) 1.2** has a new option, "Heavy scene": a colour of its own per object (so objects cannot be drawn together), shadows, 8 lights and every fifth object see-through. It is the hard case to compare drawing changes against.

## 12.1.0beta11
Eleventh beta of the performance update. Full notes: `release-notes/12.1.0beta11.md`.
- **A change to a 3D scene no longer copies every object.** Each patch of `kb.scene` used to make the drawing thread copy all objects of the scene (2000 objects: 2000 copies, even for a patch that only moved the camera). Now only the objects the patch changed are copied.
- **An object that did not move keeps its matrices.** The model and normal matrix are worked out again only when pos, rot or scale changed.
- **New switch** in Diagnostics -> Performance: "Reuse unchanged 3D scene objects" (on). Off = the beta 10 way, to compare.
- **`snapshot` in the scene numbers.** The `kb.glDebug` line and the saved scene benchmark lines show the time the scene copy took.

## 12.1.0beta10
Tenth beta of the performance update. Full notes: `release-notes/12.1.0beta10.md`.
- **The scene time is split.** The `kb.glDebug` line and the saved scene benchmark lines now show how much of the scene time went to collecting the surfaces and to sorting and packing the instance groups. The rest is the shadow pass, uniforms and the GL submit.
- **Benchmark: 3D scene (Lua) 1.1** updates the scene 30 times a second from the frame event. Before, it used `setInterval`, which waits at least 50 ms, so it updated only about 18 times a second.
- **PLUGINS.md:** says that `setInterval` cannot go faster than every 50 ms and points to the frame event for animation.

## 12.1.0beta9
Ninth beta of the performance update. Full notes: `release-notes/12.1.0beta9.md`.
- **Benchmark lines show the scene numbers.** A saved scene benchmark line now also holds the scene time per frame (average and longest), draw calls, GL calls of the object paths and the object count, so the report tells how much of a frame the drawing took.
- **New example: Benchmark: 3D scene (Lua).** Same grid of cubes as the JavaScript one, but the objects stand still and only the camera orbits, so it measures drawing without the script's own cost. An option moves a quarter of the objects as the JavaScript one does.

## 12.1.0beta8
Eighth beta of the performance update. Full notes: `release-notes/12.1.0beta8.md`.
- **More numbers on the `kb.glDebug` line.** The line now also shows the scene time per frame, draw calls (and how many were instanced), GL calls of the object paths, the number of objects and how much time plugin calls took per second. Nothing about drawing or running plugins changed: this only measures, and only while `kb.glDebug(true)` is on.

## 12.1.0beta7
Seventh beta of the performance update. Full notes: `release-notes/12.1.0beta7.md`.
- **The security shield no longer covers a toolbar button.** With many toolbar buttons the last ones slid under the shield. The room for the shield is now cut off before the buttons scroll, so they scroll only in the space left of it.
- **The security chip shows its full label.** The text was cut at one line and 200 dp, so a long label such as a plugin name with "reading text + internet" ended in "...". It now uses all the room the chip has, up to two lines.

## 12.1.0beta6
Sixth beta of the performance update. Full notes: `release-notes/12.1.0beta6.md`.
- **A new plugin security reminder: shield and chip.** The repeating banner and the red dot are gone. A shield in the toolbar lights in the theme colour while a plugin uses something sensitive; tap it to see what each plugin can reach and counts of what it did. A small chip shows for about two seconds the first time a plugin uses a permission and again when something changes (an update, a new permission, a new internet address). Danger (the microphone, or text, clipboard or now playing together with internet) is a bright red chip that shakes for two seconds, with **Mute 1h**. Plugins you mark **Trusted** never show the chip. Only reminders: nothing is blocked or switched off.
- **Internet ledger** in Diagnostics: the addresses each plugin contacted and how much data went each way, never what it was.

## 12.1.0beta5
Fifth beta of the performance update. Full notes: `release-notes/12.1.0beta5.md`.
- **Safe mode never resets your settings.** A start that dies counts as failed only if the app recorded a real crash. Android ending the app (out of memory, a swipe away) blames nothing. Two crashed starts in a row still start without your own plugins.
- **Parts of the keyboard fail on their own.** The 3D and shader layers, physics, the plugin microphone, the word predictor and each plugin have their own failure count: the first failure reloads the part, the second reloads it lighter, the third switches it off with a message. Failures are forgiven after 24 hours; more than 3 in a minute switches the part off at once. Diagnostics -> Parts shows them and turns them back on.
- **Automatic backup.** A .zip is saved into `Download/ExpressiveKeyboardPro/` every day (or week, or only after an update) and before a part is switched off. You tick what goes in; the newest 7 stay. Restore lets you pick which parts come back.

## 12.1.0beta4
Fourth beta of the performance update. Full notes: `release-notes/12.1.0beta4.md`.
- **Shapes are written with the native `JSON.stringify`.** `kb.overlay`, `kb.background` and `kb.defineGroup` turned every field of every shape into two arrays in script before sending (script side of a 230-shape list: 1.73 ms, now 0.75 ms in a desktop test). Plain shapes are now written in one native call and read by the keyboard straight from it; everything else (`gl`, `batch`, images, shaders, number lists) is encoded as before. An `undefined` field is left out and `NaN` or `Infinity` is sent as `null`.

## 12.1.0beta3
Third beta of the performance update. Full notes: `release-notes/12.1.0beta3.md`.
- **Plugin calls are read in one pass.** The text a QuickJS plugin sends (shape lists above all) was parsed with `org.json` into a tree and then copied into maps and lists; frames of 130 to 250 ms in the beta 2 reports were spent there. It is now read once, straight into the final maps and lists, and short strings are shared. Anything the new reader does not accept is read the old way.
- **Colour strings are parsed once.** `parseColor` remembers what it parsed, including texts that are not colours (they threw on every call).

## 12.1.0beta2
Second beta of the performance update. Full notes: `release-notes/12.1.0beta2.md`.
- **Plugin sounds on their own thread.** Starting, changing and stopping a plugin voice no longer runs on the main thread (beta 1 report: `playAudio` 13 ms on average, 26 ms at most, `setAudio` up to 23 ms). A burst of `setAudio` calls becomes one change, and pitch and speed are set again only when they changed. Switch: "Plugin sounds on their own thread".
- **Sounds are decoded once.** A sound given as base64 text was decoded at every `playAudio` call. It is now written to a file once and played from it.
- **Microphone events for plugins wait for the last one.** No new event is posted while the last one is still waiting on the main thread (900 ms in the report), and a silent room is reported 5 times a second instead of 20.
- **Emoji and clipboard panels open in two steps.** The frame shows first and the list is built in the next frame (opening frames were 166 to 216 ms). An emoji cell whose picture sheet is ready no longer starts a state and an effect of its own. Switch: "Emoji and clipboard panels open in two steps".
- **Helper thread stalls are named.** The report line now says which question was the slowest and which app was asked, so a 4 second stall can be traced.

## 12.1.0beta1
First beta of the performance update. It combines alpha 1 to alpha 36. Full notes: `release-notes/12.1.0beta1.md`.
- **New default icon: Flower keys.** Rose is still there as an option (Diagnostics -> App icon); a phone with another chosen icon keeps it.
- **Flat main menu cards.** The outline of alpha 36 is off by default; Colors & background -> "Main menu cards" turns it on and sets its strength.
- **Paste offer: keep its room** moved to Clipboard & GIF (optional, off). GIF stays optional.
- **Performance features are the default.** "Performance (beta)" and "Benchmarks (beta)" in Diagnostics; every performance switch is on, also on phones that had turned one off in the alphas.
- **From the alphas:** the new main menu, wavy sliders, fading top bar, new About and Plugins pages, hold Enter in more fields, the top bar and paste offer row, faster plugins (Lua 5.5.1, QuickJS packed lists, native noise and JSON, instanced 3D, background physics meshes), far fewer waits on the typing app, binary word lists, emoji loading, Telex and Turkish fixes, and the measuring tools.

## 12.1.0alpha36
Thirty-sixth alpha of the performance update. Full notes: `release-notes/12.1.0alpha36.md`.
- **Main menu cards:** a word is never cut in the middle. The title size steps down until the longest word fits, the icons are smaller, and cards in a row have the same height.
- **Stronger colours:** darker subtitles, stronger blob icon colours, a thin outline on every card and a stronger wavy line under group titles.
- **Plugins page:** the empty Installation tab is gone. The plugin list, the add tiles and the help card show on the Plugins tab, the Security tab shows only plugin security.
- **Faster first keyboard frame:** the key variants table is built in the background at start.

## 12.1.0alpha35
Thirty-fifth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha35.md`.
- **Hold Enter works in more fields.** Before, it only worked when the field's action was exactly "Send". Now it works wherever a short Enter sends or acts, and the held Enter types a real line break. New line "Hold Enter (last)" in the Diagnostics report.
- **New main menu (phones):** big title with a round search button that grows into the search field, a bold What's new card, pill cards with blob icons, wavy group titles, one smooth entrance. Five small pages are now the last tab of the page they belong to (menu 25 to 20); Extra effects stays on the menu.
- **Wavy sliders.** The filled part of every slider in Settings is a wave. The group titles on the main menu have a wavy line. Switch: Diagnostics -> "Wavy sliders".
- **About page like an app page in Google Play:** big icon, name, author, three numbers, one wide button, sections with a round arrow, Updates card, Developer contact, folded Licenses.
- **Plugins page in Material 3 Expressive:** foldable help card, big install tiles, folded more-ways list, new plugin cards, groups with a count; the Built-in list starts folded.
- **Themes page:** the theme cards are built one row per frame, so the page no longer freezes for a moment when it opens. Switch: Diagnostics -> "Themes page opens in steps".

## 12.1.0alpha34
Thirty-fourth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha34.md`.
- **Hold Enter is easy to find:** the "Enter" section (hold to send, hold for a new line, hold time) moved to the first tab of Settings → Gestures & speed, next to Space.
- **"Finger trail" tile fixed:** a switch that appears and disappears with another switch was drawn on top of a second card. It now stands in the grid like the other tiles, and a hidden one takes no room.
- **English interface:** the tabs Swipes, AI, Toolbar, Icons, History and Backup, the "Reset icons" section, the dictation task, the toolbar and plugin help texts, the GitHub "no release" line and the dictionary and file errors no longer show in Russian.

## 12.1.0alpha33
Thirty-third alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha33.md`.
- **Starting or ending a landscape game no longer builds the whole keyboard again** (reports showed redraws of 433 to 916 ms at those moments). Switch: "Keep the keyboard when a game turns the screen".
- **Physics meshes: faster conversion of vertices and indices** (one pass, the indices straight to whole numbers, fewer temporary arrays). Switch: "Faster mesh numbers for physics".
- **Vietnamese Telex:** the tone mark moves to the right letter as you type more letters (`toasn` gives toán), and `uow` gives ươ (hương). Switch: "Better Vietnamese Telex".
- **Turkish and Azerbaijani:** Shift+i types İ, and suggestions treat I, ı, İ and i as pairs. Switch: "Turkish capital I and İ".
- **Cleaner word lists** for Turkish (words with İ), Vietnamese (letters stored in two parts) and Ukrainian (Russian-only letters). Switch: "Cleaner word lists".
- **Licenses page:** FrequencyWords is listed as CC BY-SA 4.0 (word lists) and MIT (code).
- **Hold Enter for a new line:** where Enter sends the message (chat apps, comment boxes), holding it now types a new line, like holding the send key in Gboard. Switch: "Hold Enter for a new line" (Settings → Gestures → Enter), on by default.
- **Tool:** `tools/ngrams/build_lang_pairs.py` builds next-word suggestions for Ukrainian, Turkish, Kazakh and Vietnamese from the Leipzig corpora.

## 12.1.0alpha32
Thirty-second alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha32.md`.
- **Key sounds and plugin voices in the background:** starting a key sound and letting go of a plugin voice no longer make the main thread wait for the system (reports showed 104 to 267 ms and 107 ms). Switch: "Key sounds and voices in the background".
- **The toolbar list is kept between redraws:** the buttons above the keys are listed again only when the plugins, their buttons or the language change. Switch: "Keep the toolbar list between redraws".
- **Report: time of the keyboard functions Lua plugins call** (one new line, only with "Collect timings" on), so the next report shows which physics or scene call takes the time while a world loads.

## 12.1.0alpha31
Thirty-first alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha31.md`.
- **Fading top bar for the settings pages:** the solid bar at the top is gone. The title floats over the page and the page fades out under the clock and the title. The main menu scrolls under it. Switch: "Fading top bar" (Smart tools → Settings look, on by default).

## 12.1.0alpha30
Thirtieth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha30.md`.
- **Fixed a Lua bug from alpha 29:** the new time-limit check reset the VM's argument count when it ran at a function call, so a call could get wrong arguments. In a large Lua plugin this showed up as `attempt to compare number with table` and the loading stopped. Only alpha 29 is affected.

## 12.1.0alpha29
Twenty-ninth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha29.md`. Every item has its own switch in Diagnostics → Performance.
- **Cheaper time limit for Lua plugins:** the Lua VM checks the time limit at calls and jumps back, not through a count hook that tests a flag at every instruction (about 55% extra time on a desktop benchmark). Endless loops, also inside `pcall`, recursion and coroutines, are still stopped with the same message. Switch: "Cheaper time limit for Lua plugins".
- **Pooled small blocks for Lua:** blocks up to 256 bytes come from a pool (faster, less memory on desktop). Switch: "Pooled small blocks for Lua plugins".
- **Lua memory limit scaled to the phone:** a sixth of the memory, 96 to 256 MB, at most 128 MB in a 32-bit app. Switch: "Lua memory limit scaled to the phone".
- **Physics `step` does not wait for a mesh being built:** it returns 0 steps until the mesh is ready. Switch: "Physics step does not wait for meshes".
- **Quick stamp for plugin textures** (a report showed 225 ms hashing one picture). Switch: "Quick stamp for plugin textures".
- **Media sessions released in the background** (a report showed 127 ms on the main thread). Switch: "Release media sessions in the background".

## 12.1.0alpha28
Twenty-eighth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha28.md`.
- **Closing a plugin's OpenGL layer no longer freezes the keyboard:** the main thread used to wait for the drawing thread to stop (up to 0.8 s; about 200 ms in a report). The thread now stops on its own and frees its surface. Switch: "Close GL layers without waiting" (Diagnostics, on by default)
- **Physics meshes are built in the background:** `kb.physics.addMesh` returns at once and a second thread builds the mesh (about 300 ms inside the call for a big terrain in a report). The first physics step or ray cast waits for it, so the world a plugin sees is the same. Switch: "Build physics meshes in the background" (Diagnostics, on by default)
- **Lua collector time in the slow-frame log (measurement only):** a slow-frame line with a Lua heap now also says how long the Lua collector worked since the previous slow-frame line: `lua gc 12.3 ms in 40 steps (longest 9.1 ms)`. It tells collector pauses from the plugin's own work. It only runs while "Collect timings" is on, and nothing about how Lua collects has changed

## 12.1.0alpha27
Twenty-seventh alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha27.md`.
- **Native noise for Lua plugins:** `kb.noise.hash`, `value`, `fbm` and `ridged` make hash, value noise and fractal noise in C code. They do the same arithmetic in the same order as the usual Lua code, so they give the same numbers (checked bit for bit on 2.4 million values), about ten times faster on a computer. A plugin checks `kb.supports("luaNoise")` and keeps its own Lua code as the fallback
- **`kb.noiseGrid` for every plugin:** one call returns a whole grid of noise values (`nx * nz`, up to 65536) of kind `value`, `fbm` or `ridged`, with the same numbers as `kb.noise`. For QuickJS plugins, where one call per value would cost more than the noise. Check with `kb.supports("noiseGrid")`
- **New switch:** Diagnostics → Performance → "Native noise functions", on by default. Off removes both functions
- **Two new benchmark examples:** `bench_lua_noise.lua` and `bench_noise_grid.js` time the script's own noise against the native one and check that the numbers are identical
- **New unit tests** in `NoiseMathTest`: the Kotlin noise is compared bit for bit with values made by the Lua code

## 12.1.0alpha26
Twenty-sixth alpha of the performance update. Full notes: `release-notes/12.1.0alpha26.md`.
- **Raw bytes for QuickJS number lists:** a long list of numbers, a Float32Array, a Float64Array or an Int32Array goes from a plugin to the keyboard as raw bytes copied by C code. Before, the script turned the bytes into a text of 262144 characters for a list of 32768 numbers, and the keyboard turned the text back. A plain list of numbers is read by C code too, so the script runs no loop over it. A new switch, "Raw bytes for QuickJS number lists" (Diagnostics, on by default), brings back the text form
- **Fewer objects per key:** the 16 remembered values of a key's gesture code are one plain object, only Shift, Enter, ?123, the symbols page, emoji and language keys hold the colour wave animation, a key makes its glow shape only when it draws a glow, and the drawing path, paint, matrix and gradient cache of a key are made when the key first draws with them
- **New unit tests** in `PackedListsTest` cover the raw form: lists in order, the marks of both forms, empty lists and broken input

## 12.1.0alpha25
Twenty-fifth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha25.md`.
- **Measurement only, nothing runs differently:** each QuickJS plugin call is split into script time and bridge time (the keyboard reading the call, doing the work, writing the answer). The numbers are in the benchmark lines (the GL data feed one too), in the report, and in each slow-frame line, and they only run while "Collect timings" is on
- **Which keyboard function costs the most:** the report names the three host functions with the most work in the run, with their call counts and longest call
- **A new unit test** (`BridgeSplitTest`) covers the arithmetic of the split

## 12.1.0alpha24
Twenty-fourth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha24.md`.
- **Rhino removed:** every plugin script now runs on QuickJS (or Lua). A plugin that asks for `"scriptEngine": "rhino"` is refused with a clear message instead of failing on its code, and a plugin with no engine named now runs on QuickJS. In the alpha 22 report Rhino's start took 300 ms on the main thread
- **Built-in plugins on QuickJS:** Calculator, Effects, Notes, Smart quotes and Studio. The calculator has its own small expression parser instead of building a function on every key press
- **Report line for plugin start times:** "Plugin scripts (start of each, this run)" in the diagnostic report

## 12.1.0alpha23
Twenty-third alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha23.md`.
- **Last two waits on the typing app:** the word before the previous one (`wordBeforePrevious`, 81 times, 10 ms on average, 83 ms at most in an alpha 22 report) is asked on the helper thread, and the check for plugin shortcuts with symbols on a space (`tryExpandShortcut`, stalls of 243 ms and 209 ms) waits at most 40 ms for the app. Same switch as alpha 22: Diagnostics → Performance → "Fewer waits on the app while typing"
- **Lua and QuickJS built with link-time optimisation:** thin LTO and removal of unused code for the two script libraries (`KB_LTO` in `Android.mk`, set it to 0 if the native build ever fails)

## 12.1.0alpha22
Twenty-second alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha22.md`.
- **Fewer waits on the typing app:** the "is the field empty" question (two calls, 35 times in one alpha 21 report, 10 ms on average) is asked on the helper thread, and picking a suggestion no longer asks what stands before the cursor when the keyboard already knows (a space it just put there, or the start of the field). Switch: Diagnostics → Performance → "Fewer waits on the app while typing"
- **Input method check in the background:** the two calls to Android when a field opens (`Subtypes.register` and `switchTo`, 150 to 247 ms on the main thread in two slow frames) run on a background thread. Switch: "Check the input method in the background"
- **Lua benchmark in the report:** `bench_lua_helpers.lua` saves each result as a line in Diagnostics → Share report (needs "Collect timings")

## 12.1.0alpha21
Twenty-first alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha21.md`.
- **Shader data from QuickJS plugins without boxing:** the alpha 20 report showed the plugin call (32 to 55 ms for 8192 numbers) still ending in `GlSupport.toFloats`, which made one boxed number per item twice a frame (once to compare with the last frame, once to convert). A packed list now arrives as a `PackedNumbers` view of one `double[]`, and `toFloats` and the compare read the array directly. Nothing changes for plugins. No switch (it is the same list of numbers, only cheaper to read)
- **Native JSON for Lua plugins:** `kb.json.decode` and the JSON values the keyboard hands to a Lua plugin are parsed by C code instead of a Lua script. Same results and same error texts (checked against the Lua parser on 240,000 generated and damaged texts), about 9 to 13 times faster on a computer. Switch: Diagnostics → Performance → "Native JSON for Lua plugins"
- **Vector, quaternion and matrix helpers for Lua plugins:** new `kb.vec3`, `kb.quat` and `kb.mat4` (add, cross, normalize, slerp, `fromTRS`, `multiply`, `invert`, `lookAt`, `perspective` and more) in C, on plain tables of numbers, with an optional table to reuse for the result. Check with `kb.supports("luaMath")`. See PLUGINS.md → Mods in Lua

## 12.1.0alpha20
Twentieth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha20.md`.
- **Packed number lists, corrected:** alpha 19 put the bytes of a list inside the JSON text of the call. Every byte below 32 then needed an escape, and the parser on the Android side was slow on them, so the test on the Redmi 9C showed no gain (30.9 ms a frame against 29.0 and 30.5 for alpha 18). The bytes now follow the JSON text instead, so the parser never reads them. QuickJS plugins only; no plugin needs a change

## 12.1.0alpha19
Nineteenth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha19.md`.
- **Packed number lists (QuickJS plugins):** a list of 64 or more numbers, or a `Float32Array`, `Float64Array` or `Int32Array`, goes between a QuickJS plugin and the keyboard as bytes instead of text. Meshes, `iData` and other big lists no longer pay for turning every number into digits and back. A plain list arrives as the same list of numbers as before; a typed array arrives as a float, double or int array. Switch: Diagnostics → Performance → "Packed number lists for QuickJS plugins". `kb.supports("packedLists")`
- **Binary word lists:** the word pairs and triples of a language (`en_bi`, `ru_bi`, `ru_tri`) are read from a file that is built once and mapped into memory, not parsed from megabytes of text at every start. The first start after an update builds the file; the next starts map it. Suggestions give the same answers as before. Switch: Diagnostics → Performance → "Binary word lists"
- **Report:** a new block "Word lists (this run)" says for each pair model whether it came from the file or the text, and how long it took
- **Tests:** the new model is compared with the old one on the real English and Russian pairs, and a cut-off or foreign file is refused

## 12.1.0alpha18
Eighteenth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha18.md`.
- **Built-ins in one block:** a GL shader (OpenGL ES 3.0) that declares `layout(std140) uniform KbBuiltins { ... }` gets `iTime`, `iFrame`, `iResolution`, `iDensity`, `iTouch`, `iTilt` and `iAudio` from one buffer, written with one call per frame instead of one call each. Where each member sits is asked from the driver, so any order and any subset works
- **Data texture:** a list of numbers sent as the uniform `iData` (`kb.glUniforms(id, { iData: [...] })`) is a float texture the shader reads with `texelFetch`, 4 numbers per texel, up to 262144 numbers. Only the rows that changed since the last frame go to the GPU. Optional `uniform vec2 iDataSize;`
- **Switch:** Diagnostics → Performance → "GL data feed". `kb.supports("glData")`
- **Start time in the report:** a new first line, "Keyboard ready after Android asked for it", and the Diagnostics tile now shows it in ms. The older cold start lines stay, with a note on what they include
- **Plugin test:** `iData` needs no `textures` entry, and the test checks that `iData` and `KbBuiltins` are used in a `#version 300 es` shader
- **Example:** `bench_gl_data.js`, a repeatable test for the data feed, saved with the other benchmark lines

## 12.1.0alpha17
Seventeenth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha17.md`.
- **Instanced 3D drawing:** objects that share a model part, picture and flags are drawn in one call instead of one call each, in the main pass and in the shadow pass. Needs OpenGL ES 3.0; a phone without it, a failed shader or a GL error in the first frames goes back to the old drawing by itself. Switch: Diagnostics → Performance → "Instanced 3D drawing"
- **Object limit:** a scene may hold 2048 objects (256 before). With the switch off, or without OpenGL ES 3.0, only the first 256 are drawn, as before
- **Shadows:** the solid objects are sorted near to far before the shadow pass, and the baked shadow key no longer depends on their order
- **Benchmarks:** a scene run line says how many objects were drawn in how many instanced calls

## 12.1.0alpha16
Sixteenth alpha of the performance update. Full notes: `release-notes/12.1.0alpha16.md`.
- **Emoji styles:** Twemoji stays in the app. Noto, Blob and OpenMoji (11 MB) are no longer in the APK: tap the style in Settings and it downloads (3 to 4 MB, one pack at a time, with a percent shown). "Remove download" frees the space. If you had one of them selected, it is fetched once on the next start, on a network that is not metered. New permission: network state, only to see whether the network is metered
- **Start wait probe:** with "Collect timings" on, the report says what the main thread, the other threads and the garbage collector do in the wait between onCreate and the first request for the keyboard view (the 12 to 33 s wait seen in alpha 15), and when Android called the keyboard during it
- **Benchmarks:** the memory figure at the end of a run is read on a helper thread, so it no longer stalls the main thread for 200 ms

## 12.1.0alpha15
Fifteenth alpha of the performance update. Full notes: `release-notes/12.1.0alpha15.md`.
- **Benchmarks:** Diagnostics → Benchmarks (alpha) has a typing burst test, and the new example plugin "Benchmark: 3D scene" plays 100, 500 or 2000 objects for a chosen time. Each run saves one line (frames, key handling, Java collections, memory, battery and heat at the start and the end) that "Share report" sends. New line in the report: battery level, battery temperature and heat level now
- **Physics:** the scratch memory of a physics step comes from one block taken once, not from malloc and free every step. If a step needs more than the block, the rest comes from malloc as before
- **Audit:** `perf/AUDIT.md` lists what the word predictor, the emoji and panel lists, and battery and heat do today, and what to measure before changing them. `perf/BASELINE.md` is the table for the baseline numbers

## 12.1.0alpha14
Fourteenth alpha of the performance update. Full notes: `release-notes/12.1.0alpha14.md`.
- **Settings pages:** the body of a page is built after its slide has stopped (at most 700 ms later), so building it no longer stalls the slide
- **Baseline profile:** now also covers the settings screens, the shared setting rows, the translation tables, and the emoji, clipboard and toolbar code, so the first opening of each page runs compiled code

## 12.1.0alpha13
Thirteenth alpha of the performance update. Full notes: `release-notes/12.1.0alpha13.md`.
- **Top bar:** the bar now runs from side to side and from the top edge down behind the toolbar row, with rounded bottom corners like Pixel Settings. The paste offer sits in its first row. The "Same as the toolbar" switch and the bar width option are gone
- **Top bar sizes:** Size and position → Top bar has sliders for the offer row height, the scale (DPI), the side margins, the space above, and the bottom and top corner radius, plus a reset button
- **Themes:** the five animated themes follow the new corners

## 12.1.0alpha12
Twelfth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha12.md`.
- **Typing app waits:** the three places where the main thread waited for the app you type in (cursor moves, unit and calculator answers, the first capital letter) now ask on a helper thread. Same switch as alpha 10 in Diagnostics → Performance (alpha)
- **Top bar fit:** new width "Like the pill" (same edges as the toolbar pill), Fit now fills the free space with a blurred copy of the picture, new Stretch, sliders for which part of the picture shows and its zoom, a thin outline so the bar shows on light themes
- **Diagnostic report:** a new line says how long the questions to the typing app take and which functions still ask on the main thread

## 12.1.0alpha11
Eleventh alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha11.md`.
- **Top bar:** new switch "Same as the toolbar" (on by default): the bar gets the toolbar's height and pill shape. Off: its own height, side margins, corner radius and space below, in Size and position → Top bar
- **Paste offer:** new slider "Paste offer transparency" (Clipboard → Top bar), so the picture or theme shows through the offer

## 12.1.0alpha10
Tenth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha10.md`.
- **Top bar:** a row of fixed height above the toolbar with three looks: Plain (as before), Picture (your own picture) or Theme (five slow animated themes). The paste offer shows inside it, so the keyboard never changes height. Settings → Clipboard → Top bar. Default: Plain
- **Keys:** the list of active plugins is read once by the key grid, not by every key (the stack of the 650 ms frame pointed there)
- **Waiting on the typing app:** the late check of the first capital letter asks the app on a helper thread. Switch: Diagnostics → Performance (alpha)
- **Emoji:** the small index files of all emoji styles are read in the background with the catalog

## 12.1.0alpha9
Ninth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha9.md`.
- **Waiting on the typing app:** the text around the cursor is no longer read before the keyboard appears when a field opens, and a burst of cursor moves is read once. Switch: Diagnostics → Performance (alpha)
- **Paste offer above the toolbar:** it fades and slides in its own row instead of popping in and resizing the keyboard. A second switch keeps the row's room so the keyboard never changes height
- **Emoji:** picture sheets of the open category and its neighbours are decoded in the background, and no text emoji is drawn while a sheet loads

## 12.1.0alpha8
Eighth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha8.md`.
- **Fewer freezes while typing:** the slow-frame log of alpha 7 showed the main thread stopped for 70 to 150 ms, waiting for the typing app to hand over the text before the cursor (used for next-word suggestions). The keyboard asked at every pause between letters; now it asks once per word. Switch: Diagnostics → Performance (alpha)

## 12.1.0alpha7
Seventh alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha7.md`.
- **Slow-frame log:** the per-message log of alpha 6 is replaced by a watcher that looks at the main thread's stack only during a stall, so a long frame in the log names the function that was running. Less work on every frame while the log is on
- **Flat keys:** a switch (off by default) to draw skinned keys without a separate layer each. Diagnostics → Performance (alpha)
- Test versions keep real class names, so the log lines can be read
- **Fast data path for Lua plugins:** what a Lua plugin sends to the keyboard crosses as three flat arrays in one call instead of one call per value (2 to 3 times less time on a PC test with 100 to 300 scene objects); switch in Diagnostics → Performance (alpha)

## 12.1.0alpha6
Sixth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha6.md`.
- **Lua memory:** Lua 5.5 waits until a plugin's heap is 2.5 times its live size before it collects (5.4: 2 times). A big plugin then reaches the 256 MB limit, and Lua stops everything for one full collection (172 ms on a PC test with a 145 MB world). Now Lua collects at 1.3 times. Switch: Diagnostics → Performance (alpha)
- **Slow-frame log:** each line now also shows the keyboard window's frame split into its phases (measure, draw, sync, swap) and the longest main-thread message with its handler. The report ends the list with the 10 longest and 10 newest lines and adds a line with the share of slow frames by cause
- **Start-up:** the report splits the service start into our onCreate, the wait until Android asks for the keyboard view, and showing it

## 12.1.0alpha5
Fifth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha5.md`.
- The slow-frame log now says what the frame was made of: plugin calls (count, total, the longest one and its plugin), the longest GL pass (with the 3D scene and the mesh upload inside it), the size of all Lua heaps, and how many Java collections ran. Nothing changes while the log is off

## 12.1.0alpha4
Fourth alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha4.md`.
- **Lua 5.5.1** for Lua mods (was 5.4.7). Garbage collection of a big Lua world now runs in small steps, so the long pauses are shorter. Three small differences for mod authors are in PLUGINS.md (*Mods in Lua*): decimal numbers print with all their digits, a `for` loop variable is read only, `global` is a keyword that still works as a name
- Long lists of numbers (8 or more) go between a Lua mod and the keyboard as one array instead of one object per number; switch in Diagnostics → Performance (alpha)
- 3D scene: the model and normal matrices are kept from frame to frame (no new arrays per object per frame), the see-through surfaces are sorted in place, and the shadow focus array is reused

## 12.1.0alpha3
Third alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha3.md`.
- 3D scene with `culling: true`: the view is tested first, so an object outside it costs no matrices, no joint palette and no surfaces (it is still kept while its shadow or its reflection can reach the view); switch in Diagnostics → Performance (alpha)
- 3D scene: surfaces, lists and light arrays are reused from frame to frame, and uniform locations are looked up once per program

## 12.1.0alpha2
Second alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha2.md`.
- GL layers: mesh data goes to the GPU through one reusable buffer instead of a new one per attribute per upload; a mesh that only changed numbers is updated in place (same layout) instead of being created again
- GL layers: the per-frame built-in uniforms (`iTime`, `iFrame`, `iTouch`, `iTilt`, `iAudio`) reuse their arrays, each uniform's kind is decided once when the shader links, and attribute locations are looked up once per program; switch in Diagnostics → Performance (alpha)

## 12.1.0alpha1
First alpha of the performance update (a test version, may be unstable). Full notes: `release-notes/12.1.0alpha1.md`.
- Plugin `frame` events get a 50 ms limit of their own (was 300 ms) and the keyboard rests after a slow frame; switch in Diagnostics → Performance (alpha)
- Word delete, swipe-delete and the translator's previous-word lookup read backwards from the cursor instead of scanning all the text; same results, much faster on long texts
- Typing-path regexes are built once; the updater understands alpha numbers; the baseline profile covers more of the app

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
