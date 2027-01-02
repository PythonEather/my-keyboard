# Changelog

Expressive Keyboard Pro, an independent fork. Each version's full notes are in `release-notes/` and on its GitHub release.

## 12.3.0beta65

- **New:** rigs. `kb.sceneRig` attaches parts to a vehicle or character once; moving the root then carries them. Works in any 3D game.
- **Faster:** objects with a parent are placed with less work and less memory cleanup, in every game that uses `parent`.
- **New:** task lanes (high, normal, low) for `kb.task`, and `kb.taskNewWorld` to drop results meant for an old match or level.
- **Faster:** many quick digs in the ground are now merged before the physics ground is rebuilt.
- **Better:** when memory is short, background tasks run one at a time and spare memory is let go.
- **New:** the diagnostics report counts tasks, digs, rigs and buffer reuse.

## 12.3.0beta64

- **New:** background tasks. `kb.task` runs a Lua file on other CPU cores and hands the result back, so heavy work does not stop the game. A game has to use it to gain from it.
- **New:** an example plugin, Benchmark: tasks (`task_demo.lua`).

## 12.3.0beta63

- **New:** bulk move. `kb.sceneGroup` and `kb.sceneMove` move hundreds of 3D objects with two lists of numbers, so a script makes no table per object. A game has to use the new calls to gain from it.
- **Changed:** these are now always on, and their switches are gone: Use more cores for 3D, Fast lane for moving objects, Own vsync clock for SurfaceView, Hold game timers in the keyboard.
- **Changed:** the moving parts benchmark runs twice by itself, the old way and with bulk move.

## 12.3.0beta62

- **New:** a test switch, Fast lane for moving objects (Diagnostics, Graphics quality). Moving 3D objects need less work. Off by default.
- **New:** an example plugin, Benchmark: moving parts (`bench_moving_parts.lua`).
- **Fixed:** a 3D scene with nothing to draw still shows its sky and fog cards, not what is behind it.
- **Fixed:** a finished animation that plays once starts back at once when its speed is turned negative.

## 12.3.0beta61

- **Faster:** 3D scenes with many objects should use less CPU.
- **New:** a test switch, Use more cores for 3D. Off by default.

## 12.3.0beta60

- **New:** Gouraud lighting for games, a softer and cheaper kind of light. Off by default.

## 12.3.0beta59

- **New:** vertex fog for games, a cheaper kind of fog. Off by default.
- **New:** fog cards, soft patches of fog you can place in a scene. Off by default.

## 12.3.0beta58

- **Fixed:** loading a project's files no longer holds several copies of the whole project in memory at once.
- **Fixed:** big projects are kept parsed one at a time instead of up to three.
- **Faster:** your templates load in the background on the PocketLight start page.
- **New:** the report shows how much plugin file data is held in memory.

## 12.3.0beta57

- **New:** "3D frame rate" setting in Diagnostics (Game decides, 60 or 30), and `kb.frameRate` for games.
- **New:** "3D view" test setting: SurfaceView behind the keys, SurfaceView on top, or TextureView.
- **New:** own vsync clock for SurfaceView layers, with a switch to compare with the old one.
- **New:** the report shows frame pacing, the peak Java heap while drawing, and what a SurfaceView did.
- **Faster:** timers of a full-screen game no longer run inside the keyboard (switch in Diagnostics).
- **Faster:** text files stored as media are read directly.
- **Faster:** moving a stick or slider redraws only the knobs.
- **Faster:** theme colours made from one colour are worked out once.

## 12.3.0beta56

- **Faster:** on-screen controls are redrawn only when a finger goes down or up, or a stick or slider moves.
- **Faster:** 3D objects far out of view are skipped by blocks of space.
- **Faster:** in 2D, sprites without a parent are not rebuilt while they and the camera stay put.

## 12.3.0beta55

- **Faster:** one attached object no longer makes every scene change check all objects.
- **Faster:** drawing no longer waits while a script is changing the scene.
- **Faster:** objects edited in the Studio are compared again only when they change.
- **Faster:** simple shadows are gathered in the same pass as the objects.
- **Faster:** physics steps and rays make less temporary data.
- **Faster:** `kb.defineGroup` from a Lua plugin skips a group that is sent again unchanged.
- **Faster:** `kb.scene` looks at an unchanged list of pictures once a second, not on every call.
- **Fixed:** the report no longer says thread CPU time was not measured when it was.

## 12.3.0beta54

- **Faster:** `kb.scene` no longer registers unchanged pictures again.
- **Faster:** adding or removing objects no longer rebuilds the whole drawing list or searches every object for pictures.
- **Faster:** physics leaves resting objects alone.
- **Faster:** an animated model that holds still works out its skeleton once.

## 12.3.0beta53

- **Changed:** still objects in 3D games are merged into shared buffers again, so different small models with matching materials need fewer draw calls. Only objects that change are examined again.
- **Fixed:** batched objects outside the shadow area are no longer drawn into the shadow.

## 12.3.0beta52

- **Fixed:** editing a scene no longer turns into a slideshow. The project was read from scratch several times after every change, and the whole scene was copied on every step. World sliders now save after you let go.
- **New:** safe graphics, on the project page (PocketLight, My projects). It turns shadows, bloom, ambient occlusion, contact shading, motion blur and similar effects off without opening the scene. Your settings are kept. MCP: `set_enabled` with `safe_graphics`. Not tested on a phone.

## 12.3.0beta51

- **Fixed:** in games that build their scene in code, objects you move, turn, resize, recolour, hide, add or delete now stay that way, also when the game places them at random. They are kept in `studio/objects.json`, and a button brings the game's own objects back. Things the game keeps moving still move, shifted to where you put them.
- **Fixed:** the game's collision (`kb.physics` and `kb.nav` boxes and meshes) moves, turns, resizes and disappears with the object you edit, also off-centre parts, round shapes, hulls, compound bodies and random maps.
- **New:** collision can be linked to an object (`object = "id"`, or `false` to stay put). `kb.sceneGet` reads an object as it is now.
- **Fixed:** terrain collision, height, slope and digging follow an edited terrain. Loaded navmeshes rebake with your changes.
- **Fixed:** objects you add in the Studio are solid, and uneven balls and capsules keep their stretched shape. No limit on edited objects.
- **Fixed:** a lamp with the same colour as the sky or nearby fog glows.
- **New:** an edited object has a While playing choice in the Inspector: Auto, Stays or Moves.
- **New:** `kb.sceneEdits(layer)` lets a game with its own collision read what you changed.
- **Fixed:** World settings now work in games that build their scene in code. Only what you change is kept, in `studio/world.json`. A new button goes back to the game's own settings.
- **Fixed:** bloom no longer makes the sky and fog glow, with day and night on or off, and lamps still glow at noon.
- **Saving:** scene changes count as unsaved, Play asks to save first, closing asks too, and the scene's Save button saves the whole plugin.
- **Reflection pictures:** give any object a reflection picture in Materials and raise its Reflection slider. No shader file needed. Edges reflect more.
- **Shine at edges:** a World panel slider that makes highlights stronger where you look along a surface.
- **Ground mist:** moving mist near the ground, also over particles, in the fog settings.

## 12.3.0beta50

- **Simple shadows:** Blob or Flat floor shadows in the World panel, with strength and floor height.
- **Contact shading:** darkens the ground and walls next to the four objects nearest the camera.
- **Picture scroll:** two sliders per object, for water, lava and belts.
- **MatCap:** a switch that draws an object's picture as a MatCap.

## 12.3.0beta49

- **Lighting style:** Blinn-Phong, Lambert or Half-Lambert, and a rim light slider.
- **Shadow edges:** Auto, Hard, 4-tap or Soft.
- **Fog:** sun glow in the fog, and fog that matches the sky.
- **Day and night:** an hour slider that moves the sun and tints the light and sky.

## 12.3.0beta48

- **Fog:** Linear, Exp and Exp2 types, plus height fog, in the World panel.
- **Tonemapping:** Off, Soft or Film, with an exposure slider. Off unless you turn it on.

## 12.3.0beta47

- **Motion blur:** Off, Light or Strong in the World panel. It is off unless you turn it on.
- **Reflections:** Reflection and Mirror sliders for the selected object. No code needed.

## 12.3.0beta46

- **World panel:** graphics quality, shadows, soft ground shading, bounce light, glow, draw distance, simpler far models, auto quality and colour controls are now buttons and sliders. No code needed.
- **Fixed:** shadows turned off under a quality preset stay off after saving.

## 12.3.0beta45

- **Slimmer handles:** the move and size arrows start outside the object, the rings grow around it, and the ones you are not holding fade.
- **Select mode:** a Select button in the Studio toolbar. Tap objects to add or remove them, or turn on Box and drag a rectangle.
- **Together:** drag one selected object to move them all, or delete them all, with Undo on the Select bar.
- **MCP:** `move_objects` and `remove_objects`.

## 12.3.0beta44

- **Fixed:** the Nav page freezing on scenes with thousands of objects.
- **Inspector:** foldable groups with a plain-language line in each, in the order selected object, terrain, add object, block builder, tools.
- **Fixed:** the tile map (now Block builder) no longer runs off the side of the Inspector, and its Hill button no longer stacks its letters.

## 12.3.0beta43

- **Nav page (Studio top bar):** a top-down map of a scene. Bake soldier and tank navmeshes on the phone and save them with the project, so the game does not bake at start.
- **Draw on the map:** blocked, mud, water and road zones, jump, ladder and door links, and patrol waypoints. Objects can be ground, block or ignore.
- **Show in 3D scene:** the walkable polygons drawn over the 3D view.
- **Lua and JavaScript:** `kb.nav.load`, `kb.nav.rebake` (only the tiles around a dug hole) and `kb.nav.points`; `kb.nav.find` now says where the path uses a link. Lua also gets `kb.path.load`.
- **MCP:** `nav_info`, `nav_setup`, `nav_draw` and `nav_bake`.
- **Fixed:** Textures → Create no longer crashes.

## 12.3.0beta42

- **Digging while the game runs:** `kb.terrainDig`, `kb.terrainFill` and `kb.terrainReset`. Holes are saved and come back after a restart.
- **Collision that follows:** `kb.physics.addTerrain` adds the terrain in chunks, and a dig rebuilds only the chunks it touched and wakes the bodies beside it.
- **Finer terrain:** up to 400 points on a side (25 cm detail over 100 m). The Studio has new Very high and Max detail choices.
- **Studio:** Dig and Fill terrain brushes, and a Reset dug holes button.
- **MCP:** `edit_terrain` knows dig and fill, and the new `reset_dug_terrain` removes holes made while playing.
- Not compiled before release and not tested on a phone yet.

## 12.3.0beta40

- **Sprites in 3D scenes:** the new built-in model `sprite` is a picture that stands in the 3D world and faces the camera. Models hide it correctly.
- Not tested on a phone yet.

## 12.3.0beta39

- **Parent and child objects (3D):** give an object a `parent` and it moves, turns, scales and hides with it. Set it once; the game needs no per-frame code.
- **Studio:** the object list is a tree you can fold, and **Parent** on the selected object changes where it hangs without moving it.
- **Saving and MCP:** scene files keep `parent`, `edit_object` can set it and `scene_objects` shows it.

## 12.3.0beta38

- **Smaller game apps:** keyboard-only data (dictionaries, swipe model, emoji pictures) is no longer packed into an exported game.
- **Cleaner game screen:** a game app has no ✕ button. Use Back to close it.

## 12.3.0beta37

- **Faster game builds:** an exported game is packed into a ready-made player instead of compiling the engine again. Export the game again to get the new build files.
- **MCP:** the new tool `export_apk` saves a game's APK export to Downloads.

## 12.3.0beta36

- **True landscape in player builds:** a landscape game now turns the real screen, from the load screen on.
- **Better load screen:** "Made with" is centred, the logo is bigger with a soft glow, and the plain "Loading…" text is gone.
- **One Export button** on a project's page: Project (.zip) or APK build. The APK export button left the Studio.
- **Your own app:** set the name, icon, package ID and version, and sign it with your own key.

## 12.3.0beta35

- **Export for APK:** in the Files page of the Studio, a full-screen Lua game saves as a .zip that GitHub builds into its own app.
- **Media volume in player builds:** a standalone PocketLight game now uses the media volume instead of the system sounds.
- **Load screen in player builds:** "Made with PocketLight" shows while the game loads.

## 12.3.0beta34

- **Big projects import again:** a large project .zip could be exported but then refused on import ("larger than 8 MB together"). That limit is gone.

## 12.3.0beta33

- **PocketLight player build (first step):** the engine can now be built as a standalone app that opens one PocketLight game, with no keyboard. The normal keyboard build works as before.

## 12.3.0beta32

- **Resize the Game window:** drag the corner under the picture to any size.
- **Game window in 2D and 2.5D:** Play keeps the map editor open and runs the game in the same window. Map edits reach the running game after Save and Run.

## 12.3.0beta31

- **Play while you edit:** press Play and the game runs in a floating Game window over the scene, with its own camera and touch controls. Drag it, resize it, or hide it.
- **Blender-style mesh editor (landscape):** tool strip on the left, Vertex / Edge / Face on top, Outliner on the right.

## 12.3.0beta30

- **AI tools work during Test:** play, screenshot and log tools now work on your real project id while you test the AI version.

## 12.3.0beta29

- **Test AI changes in one tap:** when an AI has a workspace copy of your project, the Studio shows Test, Merge and Discard. Test opens the AI version and plays it. Nothing to import.
- **Live view while testing:** new AI changes come into the test on their own, and the game restarts with them.
- **Merge popup:** when the AI asks to merge, the Studio asks you right there.
- **Files page taps fixed:** tapping a row no longer does nothing when your finger moves a little.
- **Opens on your game:** a project with its own game code opens on the last scene the game made, not on the scene file.

## 12.3.0beta28

- **Files open now:** tap a file in the Project panel and it opens beside the scene, in its own tab. Text is kept as you type; save the project to store it.
- **Picture viewer:** zoom, move, actual size, 3×3 tiling and the alpha channel.
- **Faster 3D model viewer:** models are now drawn by the graphics chip, so turning them is much smoother.

## 12.3.0beta27

- **One slim top bar:** Back, Undo, page tabs, View and Play in one row. Tools moved to a rail on the left, with full names.
- **Smaller Studio:** text, icons and buttons scale down to fit the screen, including the tool pages and the Mesh editor.
- **Split view:** the Split tab shows the scene beside Code, Files or Log. Drag the blue line to resize.
- **More room on pages:** Files shows its list again and Code has a taller editor, with search moved into the header.
- **2D map:** the toolbar spans the top and wraps instead of cutting off, with slimmer side panels.
- **The Compact switch is gone:** every tool page opens with all its tools.

## 12.3.0beta26

- **Roblox Studio look:** flat grey panels, square corners and a blue selection across Plugin Studio.
- **Ribbon instead of the Menu page:** Scene, Code, Files, Log, Mesh, Import, Sprites, Textures, Shader, Sound, Voice, Patch and Shell are buttons at the top.
- **All tools is back and on by default:** Sound, Textures, Voice, Sprites, Import, Shader, materials and 2D maps open with their full screens again (SFX maker, shader nodes, surface sliders, ground height tools). Switch to **Compact** for the small screens.
- **Settings start open:** object settings, Terrain and the Sound "more" controls are shown without an extra tap.

## 12.3.0beta25

- **One new look on every Studio page:** large rounded dark buttons, a bottom dock and a green Play button.
- **Simple 3D editor:** floating dock and an object card on the right.
- **Advanced mode:** a Menu page with big tiles replaces the rows of buttons.
- **New screens are now always on** for Code, Files, Log, Patch, Shell, Sound, Voice, Textures, Sprites, materials, model Import and 2D maps.
- The Mesh editor is not rebuilt.

## 12.3.0beta24

- **3D editor redone:** tool rail, bottom dock and sliding sheet.
- **Advanced mode redone:** new top bar and 3D tool bar with icons and names, new panel titles and tabs.
- **Settings, menus and dialogs redone:** 3D object, sky, look, terrain and cost panels, drop-down menus, and the close, error, versions and file dialogs.
- **New pages switch:** new screens for Code, Files, Log, Patch, Shell, Sound, Voice, Textures, Sprites, Shader, materials, model Import and 2D maps. Switch it off for the old ones.
- No emoji or symbols used as button icons.
- The Mesh editor is not rebuilt.

## 12.3.0beta23

- **Simple 3D editor:** the Studio now opens with the scene, one toolbar (**Add, Move, Rotate, Size, Objects, World, Camera**) and one side panel at a time. Every button has its name.
- **Advanced:** the old layout with all panels, tabs and tools is one tap away, and **Simple** brings you back. Your choice is remembered.
- 2D and 2.5D projects are not changed. No new animations.

## 12.3.0beta22

- **Black screen fix:** 2D games that used `world:fog` or `world:minimap` stopped with `unknown record 15` or `16`. The app now reads both.

## 12.3.0beta21

- **Big maps:** up to 4096 x 4096 tiles, in the game and in the map editor. How big you can go depends on the phone.
- **Fog of war:** `world:fog`, `world:reveal`, `world:setSight` and `world:visible`.
- **Minimap:** `world:minimap`. Tap or drag on it to move the camera.
- **Units in range:** `world:unitsIn(x, y, r, team)`.
- **Atlas:** up to 128 sprites.

## 12.3.0beta20

- **Finger map editor, ground:** **Raise**, **Lower**, **Level**, **Smooth** and **Hill**, height 1 to 6. A drop of 2 or more is a cliff.
- **Shapes:** **Brush**, **Fill**, **Box**, **Road line** and **Pick**, for paint and for ground.
- **Eraser:** removes paint, or flattens the ground while a ground tool is chosen.
- The editor shows heights as shading, cliff lines and numbers. **Save & Run** shows them in the game.
- **MCP:** `scene2d_edit` can set ground `level`.

## 12.3.0beta19

- **Animation:** **+ Frame** in the Atlas editor, onion skin, play with 1 to 30 fps. Pack sheet shows the `world:anim` line to copy.
- **Pivot:** set the point a turret or wing turns around; Pack sheet centres it.
- **Team colour:** paint a layer named `team`, pick a colour, tap **Team copy**.
- **Night:** **Light** tool, **Night view**, and **Night sprite** for glowing windows in the game.
- **Buildings:** **Building** makes an isometric tower with lit windows (1 to 30 floors).
- **2D map:** brush size 1 to 9 and bucket fill when painting tiles.
- **MCP:** new `atlas_make` tool, `light` draw op, night view in `atlas_view`.

## 12.3.0beta18

- **Model editor on the GPU.** The view now draws the mesh, picked faces, sharp edges, edges and points straight from GPU buffers. Turning the camera no longer redraws faces on the CPU.
- **Dragging** only rewrites point positions on the GPU. The model file is no longer rebuilt on every move.
- **Animation:** parts and bones are moved by the GPU. Playing a clip uploads nothing and follows the screen's frames instead of 20 poses a second.
- **Painting** uploads only the changed patch of the picture. No more PNG encoding on every finger move.
- **Lit off** is drawn by the GPU too.
- **Fix:** painted and camouflaged models should no longer turn black in the GPU view and in 3D pre-render.
- **3D pre-render** shrinks frames on the GPU.
- The shadow is redrawn only when the shape, pose or light changes.

## 12.3.0beta17

- New: **3D pre-render**. In the Atlas editor tap **3D → sprites**, pick a model (.glb, .obj or a mesh of the project), and the GPU draws it from 4, 8, 16 or 32 headings, top view or isometric.
- Units made from these frames turn by changing frame.
- MCP: `atlas_prerender`.
- New: **2D and 2.5D scenes**. In PocketLight's start screen (Games) pick **2D top-down** or **2.5D isometric**. The Scene tab has Hierarchy, Inspector and Project panels, move, rotate, scale, tile painting, atlas sprites by tap or drag, and Play in the same view.
- The map is `scenes2d/main.json`; a game shows it with `kb.world2d.load`.
- MCP: `scene2d_info`, `scene2d_edit`.

## 12.3.0beta16

- New: the **Atlas editor** for 2D and 2.5D projects (`kb.world2d`), in the Studio toolbar. Layers, brush, shapes, fill, mirror, zoom, naming, PNG import and export, and a built-in "Make your first tank" guide.
- **Pack sheet** puts every sprite into `atlas/sheet.png`. A sprite keeps its cell number when you add, rename or delete others.
- 3D-only projects do not show the Atlas button.
- MCP: `atlas_info`, `atlas_view`, `atlas_draw`, `atlas_pack`.

## 12.3.0beta15

- `kb.world2d` got physics for side view games: gravity, bodies that collide with blocked cells, bounce, triggers and touch events. New demo: `world2d_physics.lua`.
- Fixed: a chunk of a `kb.world2d` map could flicker when terrain was raised or lowered. A changed piece now keeps showing its old picture until the new one is ready. Mods need no changes.

## 12.3.0beta14

- `kb.world2d` (2D and 2.5D) got terrain: hills, cliffs, animated water and roads that connect themselves. Units walk over hills, cannot climb cliffs or enter water, and drive 1.5 times faster on roads. A road over water is a bridge.
- New demo: `world2d_terrain.lua`.

## 12.3.0beta13

- `kb.world2d` (2D and 2.5D) got depth: 3D buildings in the top view, shadows, flying units, day and night with lights, glow, lines, outlines, text and bars over units. Turn the buildings and shadows on with `relief = true`; older mods look the same.
- New demo: `world2d_depth.lua`.

## 12.3.0beta12

- `kb.world2d` (2D and 2.5D): pictures can now rotate, take a team color, fade and have soft see-through edges. Mods can place free sprites, put a sprite on top of a unit (like a turret) and use up to 4 picture sheets.

## 12.3.0beta11

- `kb.world2d`: move orders for big groups are now worked out in the app, for shorter frame spikes when you order thousands of units again and again. Mods need no changes.

## 12.3.0beta10

- Full-screen Lua games (screens opened with `keys = false`) now run in a process of their own. A game that crashes or runs out of memory no longer takes the keyboard with it.
- Saves, storage and settings made by a game are written by the keyboard, so two processes never write the same file.
- The Diagnostics report has a new part with the numbers of the last game that ran in its own process.
- New switch in Diagnostics to run Lua games inside the keyboard's process again.

## 12.3.0beta9

- The Lua profiler now counts time spent in the keyboard against the function that asked for it, so the Diagnostics report points at the right place.
- The report no longer lists a function as hot when its script barely ran.
- `kb.world2d`: less script work when units get new paths and move orders.

## 12.3.0beta8

- `kb.world2d` reuses the memory for unit sprites instead of making new lists every frame.
- Less script work when units get new paths, and when there is no map piece to build.

## 12.3.0beta7

- `kb.world2d` units now walk, animate and are drawn by the app instead of the Lua script, for much less script work with thousands of units. Mods need no changes.
- The flow field for a big group is now worked out in the app, at once.

## 12.3.0beta6

- `kb.world2d` buildings are drawn per map chunk, so chunks off the screen cost nothing. In the isometric view, buildings completely hidden behind taller ones are skipped (`occlusion`, on by default). New `world:stats()`.
- A move order for thousands of units creates much less garbage.
- New example "2D world stress test": a 256 x 256 city with skyscrapers and a 100 to 2000 unit slider.

## 12.3.0beta5

- Faster `kb.world2d`, aimed at 60 fps: instanced sprites, one flow field for big groups, searches spread over several updates, 60 fps layer. It now needs OpenGL ES 3.
- Units no longer push each other by default (new option `collide`) and keep their speed at corners.
- The "2D world demo" no longer runs on `setInterval`, which limited it to 20 fps. Import the example again to get this.

## 12.3.0beta4

- New `kb.world2d` for Lua mods: 2D and 2.5D worlds with a tile map, camera, animated sprites, units you can select and move, buildings and an isometric view.
- New example "2D world demo" with 200 units, and a new MCP tool `world2d_kit`.

## 12.3.0beta3

- Plugin HUDs made of rectangles, circles and text (`kb.defineGroup`, Lua) are now read directly, with much less work for each update.

## 12.3.0beta2

- New `kb.physics.poses(world, ids)`: reads many bodies in one call and returns one flat list of numbers.
- Physics calls made every frame (contacts, pose, state, raycast, snapshot, vehicle state, bound objects) now reuse their buffers, so they make less garbage.

## 12.3.0beta1

- New Look button in the Studio's top toolbar: every game can have its own look.
- Looks: Clean, War Film and Legacy Sunset, or your own brightness, contrast, saturation, tint and dark edges. Save scene keeps it.
- Scripts can set it too: `kb.scene(layer, { look = "warFilm" })`.
- Models made of many small flat-colour pieces are now glued together when they load, so they need far fewer draw calls. Your files do not change.

## 12.2.1

A keyboard update.

- Edit keys and toolbar buttons right on the real keyboard.
- New toolbar buttons: Voice typing, Undo, Redo and Resize keyboard.
- Simpler theme editor. Pictures and sounds can be set for each key.
- 30 new long-press popup styles, a second top bar button and Button stack.
- New Soft light glass, video blur and Frosted keys.
- Material You works on Android 8 to 11. It can be turned off, or use Classic colours.
- Smarter swipe typing and a new voice typing bar.
- Paste button in the translator.
- New What's new page with a red indicator on new features.

Performance:

- Less lag and freezing with glass keys on Android 8 to 12.
- Less work to draw keys over glass and video wallpapers.
- The voice panel opens faster, and video wallpapers no longer freeze the keyboard when they open.
- Faster typing with accessibility services that do not read the screen.
- Delete no longer freezes when the app you type in is slow.
- Lighter wavy toolbar buttons and faster automatic backup.

## 12.2.1beta48

- New What's new page: big animated cards. Tap one to open the feature.
- A small red indicator shows where new features are. It goes away once you open that page. Fresh installs do not get it.

## 12.2.1beta47

PocketLight uses less memory when it saves models, sounds and textures, because the project is now written once per save.

A connected AI is no longer cut off the first time the phone runs out of memory. It is cut off the second time, and it cannot repeat the same call. A change that would not fit in free memory is refused and the AI stays connected.

Long scripts now show a tip in the Studio to split them into several files, starting at 1500 lines.

## 12.2.1beta46

Paste button in the translator: copy a message, open the translator and tap paste.

Automatic backup keeps 3 copies on new installs. Installs with more copies get a "Keep only 3" button on the Backup page.

PocketLight: an AI connected over MCP now changes a workspace copy of a game, which is merged from the AI (MCP) page. Pocket Guard keeps 2 older versions and protects the newest one marked "This works". If a merged version fails to start, the old one comes back. An AI can ask for a restore, and the answer is given on the phone. One change runs at a time, project search stops after 5 seconds, and an import too big for the phone is refused and cuts that AI connection until it is allowed back.

A "Test copy" button installs the workspace as a separate project, so the changes can be played before the merge.

## 12.2.1beta45

Faster typing when an accessibility service that does not read the screen is on, such as one used only to lock the screen. Screen readers and other services that read the screen work as before.

## 12.2.1beta44

Wavy toolbar buttons are now drawn in a lighter way, to reduce lag on slower phones. Also fixes a wrong startup time shown in Diagnostics.

## 12.2.1beta43

Soft light glass now takes the colours behind each key, button and panel, on the whole face and on the edge, instead of a white line. It follows a background picture, the theme background or a video wallpaper. With a phone live wallpaper or another app behind the keyboard it uses your wallpaper's colours. Turn it on or off in Themes.

## 12.2.1beta42

Soft light glass now has the same lit edge as Expressive Launcher Pro, and no longer needs Liquid Glass. It works over a background picture, a live wallpaper or the app behind the keyboard, on flat and glass keys, and together with Flat glass.

## 12.2.1beta41

New switch: Soft light glass (under Liquid Glass, next to Flat glass). A HyperOS style finish with soft light from the top, lit edges and a gentle inner glow on keys, buttons, chips and panels. It is off by default, and turning it on switches Flat glass off.

## 12.2.1beta40

New option: Button stack (Settings, under Second button). The grid, mic and second button share one place. Swipe up or down to switch, tap to use. Edit keys still shows them apart.

## 12.2.1beta39

New switch: Classic colours (Settings, Colors & background, under Material You palette). It brings back the colours from before 12.2.1 beta 37, including the old custom colour, and keeps the other new features. Palette style and contrast are hidden while it is on.

## 12.2.1beta38

Material You can now be turned off: Settings, Colors & background, Material You palette, Off.

## 12.2.1beta37

Material You now works on Android 8 to 11: colours come from your wallpaper. New palette styles and contrast levels for every Android version. Custom colours use Google's real colour math now, so they look a bit different.

## 12.2.1beta36

The voice bar is glass now: your video or wallpaper blur shows through it and its buttons, with soft lights and a glowing rim while you speak.

## 12.2.1beta35

The settings and Home screens are back to how they were in 12.2.1beta27.

## 12.2.1beta32

Settings pages are short now: every page folds under its title and its sections fold into cards, one open at a time.

## 12.2.1beta31

Settings now has 3 scrolling pages (Look, Keyboard, Typing), one System page and clearer colors.

## 12.2.1beta30

Settings pages are merged: Look, Keyboard, Typing, Tools and System. Switch tabs without leaving the screen, with a colorful header, brighter icons and cards, and a smooth entrance. Full notes: `release-notes/12.2.1beta30.md`.

## 12.2.1beta29

Cleaner settings pages: one full-width row per option, smaller section titles, less decoration, a soft slide-in when a page opens, and easier names such as Swipe typing and Saved phrases. Full notes: `release-notes/12.2.1beta29.md`.

## 12.2.1beta28

Settings are easier to find. The main menu is now four short groups with a line under each item saying what is inside. Related pages sit together: switch between them with the buttons at the top. Full notes: `release-notes/12.2.1beta28.md`.

## 12.2.1beta27

New "Bold icons" switch (Icon look), off by default: a chunky, solid status bar style for app and toolbar icons, plus a saved entry count on the clipboard button. Your own custom icons stay, and turning it off brings the old icons back. Full notes: `release-notes/12.2.1beta27.md`.

## 12.2.1beta26

The voice listening bar now has GPU shader light: a breathing glow by the mic, ribbons that follow your voice, and a sweep while the text is cleaned. With blur off it uses a solid accent-tinted surface. The ready and "didn’t catch that" messages moved inside the bar. Full notes: `release-notes/12.2.1beta26.md`.

## 12.2.1beta25

Listening bar for voice typing; the classic panel and third party voice apps stay. Full notes: `release-notes/12.2.1beta25.md`.

## 12.2.1beta24

Material 3 Expressive MCP page, theme editor MCP fixes. Full notes: `release-notes/12.2.1beta24.md`.

## 12.2.1beta23

Lighter glass keys, no extra outline under them, edit keys on symbol pages. Full notes: `release-notes/12.2.1beta23.md`.

## 12.2.1beta22

Less lag with a video wallpaper. Full notes: `release-notes/12.2.1beta22.md`.

## 12.2.1beta21

Background blur with frosted keys, frosted panels and key popup over video. Full notes: `release-notes/12.2.1beta21.md`.

## 12.2.1beta20

Living Key app icon, frosted top bar, Frosted keys switch fix. Full notes: `release-notes/12.2.1beta20.md`.

## 12.2.1beta19

Second top bar button, draggable top bar buttons. Full notes: `release-notes/12.2.1beta19.md`.

## 12.2.1beta18

Frosted keys over sharp video, video opens off the main thread. Full notes: `release-notes/12.2.1beta18.md`.

## 12.2.1beta17

Video wallpaper blur, static glass switch, lighter motion blur. Full notes: `release-notes/12.2.1beta17.md`.

## 12.2.1beta16

GPU glass is shaded off the main thread, in one batch. Full notes: `release-notes/12.2.1beta16.md`.

## 12.2.1beta15

Faster GPU glass, less blur, GPU glass line in the report. Full notes: `release-notes/12.2.1beta15.md`.

## 12.2.1beta14

Bevel refraction glass on Android 8 to 12. Full notes: `release-notes/12.2.1beta14.md`.

## 12.2.1beta13

More toolbar buttons, auto fit toolbar, paste tabs. Full notes: `release-notes/12.2.1beta13.md`.

## 12.2.1beta12

Pictures on every key, own sound and vibration per key, speed fixes. Full notes: `release-notes/12.2.1beta12.md`.

## 12.2.1beta11

New start screen, pictures on keys, one picture across all keys, moving wallpapers. Full notes: `release-notes/12.2.1beta11.md`.

## 12.2.1beta10

Neural swipe re-ordering, tap calibration, more English next-word data, 32 press animations. Full notes: `release-notes/12.2.1beta10.md`.

## 12.2.1beta9

30 morph popup styles, dark glass keys fix, new MCP page order. Full notes: `release-notes/12.2.1beta9.md`.

## 12.2.1beta8

Flat glass switch, less glass lag when the keyboard opens, delete key freeze fix, faster backup. Full notes: `release-notes/12.2.1beta8.md`.

## 12.2.1beta7

Glass side button fix, clearer toolbar glass, six new glass themes. Full notes: `release-notes/12.2.1beta7.md`.

## 12.2.1beta6

Static glass on more of the keyboard, lighter key glow, new MCP page with theme tools. Full notes: `release-notes/12.2.1beta6.md`.

## 12.2.1beta5

Theme editor rebuilt: simple tabs, ready looks, help, friendly names, less lag. Full notes: `release-notes/12.2.1beta5.md`.

## 12.2.1beta4

Edit keys toolbar button: move and resize keys on the keyboard itself; Control centre removed. Full notes: `release-notes/12.2.1beta4.md`.

## 12.2.1beta3

Control centre toolbar button with resizable tiles; theme editor fixes for the disappearing keyboard, slider lag and confusing options. Full notes: `release-notes/12.2.1beta3.md`.

## 12.2.1beta2

Simpler theme editor: edit on the real keyboard by tapping a key, ready colour sets and photo background on the first screen, other options under More settings. Full notes: `release-notes/12.2.1beta2.md`.

## 12.2.1beta1

Theme editor upgrade: undo/redo, colour variables, photo palette, background picture, light orbs, style copy/paste, layers, .json/.zip export, per-key sounds. Full notes: `release-notes/12.2.1beta1.md`.

## 12.2.0

First stable version of the 12.2 series. It includes everything from 12.2.0beta1 to 12.2.0beta117. Full notes: `release-notes/12.2.0.md`. The notes of every test version stay in `release-notes/`.

**Typing**
- **4D keys:** one key with four swipes
- **Your layout as text:** write any layout you like and keep four of them in slots
- **25 text styles** and snippets that expand when you press space
- **New voice panel** with your own colour and shapes, using the voice app you choose
- Native digits for Arabic, Persian and Sorani Kurdish, Bangla digits with Shift, and more symbols on the number keys
- Optional autocorrect, suggestions and swipe typing with your own AI key (off by default)

**Look and feel**
- New default app icon: the orange cookie "E" with a bolt
- New icon set that moves when you press it
- Panels grow out of the button you tap
- Redesigned settings with a live keyboard preview
- New press animations, smoother vibration, ambient glow, frosted glass and motion blur options
- A new splash screen and About page

**PocketLight: build 3D on your phone**
- **Model editor:** shape, paint, add bones, animate, cut and join
- **Import models:** .glb, .gltf and .obj
- **Textures and shaders:** a shader editor, a node graph, toon and PBR styles
- **Sound Lab** for effects and **Voice Acting** for recording your own lines
- Terrain from a picture, and terrain that generates itself

**Game engine**
- **Cars, tanks and joints** with much deeper physics
- Bots that find their way around walls
- Bloom, sun shadows, baked lighting and quality presets
- No fixed object or model limits: your phone's memory decides

**Performance**
- **Faster 3D:** fewer graphics calls, cheaper lighting, sky and shadows, and lighter shaders
- **Lighter models:** less data per point, and far objects use simpler versions
- **Smoother loading:** models and pictures load in the background, and shaders are cached where the phone supports it
- **Game scripts** run at full rate on the game screen
- **Smoother keyboard:** better opening and panel animations, and less freezing with long copied text
- **Less memory** used by the plugin list and when exporting big plugins
- **Less lag** in PocketKey and the PocketLight Studio
- Automatic backup waits while you type or play

**Mods and plugins**
- **PocketKey:** a new mod editor with live preview, finger tweaking and version history
- Small floating "pill" panels, with optional notification and over-other-apps permissions
- **Community:** browse, update and share plugins and keyboard layouts
- Safer saving, a previous version of your plugin, and a storage manager

**AI assistants (MCP)**
- An AI can build models, textures, shaders and sounds in your project
- It can take screenshots of your game and read how fast it runs
- Up to four AIs can work as a team, and you can watch every step

**Diagnostics**
- Live CPU, GPU and memory monitors
- A plain-words report of what is slowing things down

**Removed or moved**
- Plugin Studio is gone: Lua projects open in PocketLight, JavaScript mods in PocketKey
- The Smart tools page is gone: its settings moved to the pages they belong to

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
