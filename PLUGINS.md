# Plugins and mods for Expressive Keyboard

A plugin is imported in **Settings → Plugins and mods**, from a file or from the clipboard. There are three kinds:

| File | What is inside |
|---|---|
| `.json` | A declarative plugin: actions, shortcuts, symbols, themes, skins, settings, layouts, icons, languages. It may also contain a script in the `script` field |
| `.js` | A **mod**: JavaScript, with the manifest written as JSON in a `/* @plugin { … } */` comment at the top of the file |
| `.zip` | A mod with files: `plugin.json` + `main.js` + images and data. Small files (images, data) take up to 8 MB together. Audio and any file of 256 KB or more is a **big file**: it is kept on disk, not in memory, and the archive may hold up to 256 MB of them (see "Big files and music") |

A mod script gets the `kb` object. It can react to key presses and words, insert and change text,
add its own panels, buttons, keys and suggestions, store data, use the network, change icons, language and settings,
**draw and animate anything on top of the keyboard** (including OpenGL shaders and lit 3D models), find out where each key is, "press" keys, and change the layout
and the look on the fly. For example, you can make a character that walks over the keys and types (example below).
The script runs in a sandbox: it has no access to Java or to other apps' files (each mod has its own folder, `kb.files`);
anything that touches text, the network, links and AI needs a permission; and every script call has a time limit (300 ms by default, up to 10 s with `callBudgetMs`; loading — 2 s, or `callBudgetMs` if that is larger),
so a stuck mod cannot freeze the keyboard. The limit is per call, not per frame: drawing does not run in the script (see below). Errors and `console.log` output are shown in the plugin card ("Script log").

JavaScript mods run on QuickJS. `"scriptEngine": "quickjs"` in the manifest says so explicitly, and leaving the field out gives the same result.
The field works for `.json`, for the `@plugin` comment in `.js` and for the manifest inside a `.zip`. A mod can also be written in
Lua 5.5 (`"scriptEngine": "lua"`, or a `.lua` file, see *Mods in Lua*). Both engines share the same `kb.*` API and can run at the same time.

**Rhino is gone (12.1.0 alpha 24).** The keyboard no longer contains the Rhino engine. A mod that asks for it (`"scriptEngine": "rhino"`)
is not installed, and the keyboard says why in plain words instead of failing on its code. A mod that never named an engine now runs on
QuickJS: plain ES5 and ES6 code keeps working, only code that relied on a Rhino quirk can behave differently. To move a mod over,
change `"rhino"` to `"quickjs"` (or delete the field) and read the script log of its card once.

Built-in examples: the mods Notes, Calculator, Smart quotes «», Studio (piano, drawing on the keyboard, an input field, text-to-speech, its own settings; `.js`) and Effects (particles, liquid, a shader, tilt, settings tabs and presets; `.js`), and the skins Liquid Glass, Neon and
Neumorphism (`app/src/main/assets/plugins/`). Templates: **Save mod example (.js)** and **Save plugin example**.

On the keyboard, plugins are opened with the 🧩 button on the toolbar (the grid button at the top left).

**Exporting.** Every plugin card has an **Export plugin** button (it saves the plugin exactly as it is stored: JSON with its script and files)
and, for mods with a script, an **Export script (.js)** button (the script with its manifest comment, ready to edit and import again).
If you delete a plugin by accident, import the exported file with **Import from file** to get it back. Built-in plugins can be exported too.

## PocketLight: making 3D games

PocketLight is the low-poly 3D game engine inside Expressive Keyboard Pro. A PocketLight game is a plugin that uses a 3D
scene, so everything in this file applies to it. Open **Settings → Plugins and mods → Launch** to start from a template
and edit it in the landscape Studio.

| I want to | Read |
|---|---|
| Know what stays stable between versions (`engine`, map, scene and terrain files) | [docs/POCKETLIGHT.md](docs/POCKETLIGHT.md) |
| Add in-game controls, sound, pathfinding, saves, animation or particles | the same file; `kb.ui` and `kb.path` are Lua only |
| Let an AI assistant read, edit and test a project | [docs/MCP.md](docs/MCP.md) |

Check `kb.supports(name)` before using a newer feature.

## What Expressive Keyboard Pro can do

Plugins here are not limited to a few buttons, to Android 13+ shaders or to a 300 ms script. A short map of what exists
(each feature has its own section below; `kb.supports(name)` tells a mod what the current phone can do):

| Area | What it gives you | Android version |
|---|---|---|
| **GLSL layers** (`type: "gl"`) | Your own OpenGL ES 2.0 / 3.0 fragment **and vertex** shaders, meshes, depth buffer, 1–60 fps, own render thread, feedback (the shader reads the previous frame), instancing, automatic quality when the phone is slow or hot. Full-screen effects and real 3D | **8+** (the app minimum) |
| **AGSL shaders** (`type: "shader"`, `kb.postEffect`) | Shaders that run on the keyboard's own picture: distortion, refraction, hologram | 13+ only |
| **GL textures** | Pictures from your `.zip` (or `data:` URIs) as `sampler2D` uniforms: textured 3D, sprites, noise and lookup-table colour effects. Up to 4 per layer, repeat / mirror / nearest / mipmaps | 8+ |
| **3D scenes** (`scene` in a `gl` layer) | The built-in 3D engine: `.obj` and `.glb`/`.gltf` models, camera, sun and point lights, fog, materials and textures, shared depth with your shader. No shader code needed. `kb.scene(id, patch)` moves the camera and objects cheaply | 8+ |
| **Physics** (`kb.physics`) | Jolt Physics: rigid bodies, a character controller (slopes, stairs, jump), raycasts, sensors, static scenery as one body, `bind` to 3D scene objects. Loaded only when a mod uses it | 8+ (ARM phones) |
| **GL batches** | Hundreds of rects, circles and lines in one draw call | 8+ |
| **Retained groups, pan and zoom** | Send a big scene once, move the camera inside the keyboard with no script round trip | 8+ |
| **Particles and liquid** | Up to 20,000 particles, up to 3,000 liquid ones, driven by the keyboard, not the script | 8+ |
| **Own screen** | Fullscreen, landscape (`landscape`, `landscape-right`) or a floating panel for a mod: games, maps, tools | 8+ |
| **Two script engines** | QuickJS (default, `"scriptEngine": "quickjs"`) or Lua 5.5 (`"scriptEngine": "lua"`, a `.lua` file), same `kb.*` API, may run side by side. Rhino was removed in 12.1.0 alpha 24 | 8+ |
| **Sensors, microphone, app, media** | Tilt, gyro, microphone level and bands, the app being typed in, now playing and player controls (each needs a permission) | 8+ |
| **Settings, themes, skins** | Plugins can add skins, themes, layouts, icons, languages, dictionaries, arrange the Settings home screen (`settings_layout`) and the keyboard toolbar (`toolbar_layout`) | 8+ |
| **Dynamic shadow, static frosted glass** | Shadows that lean with the phone tilt, a background blurred once | 8+ |

Three things people often get wrong:

- **"Shaders need Android 13+."** Only AGSL does. GLSL layers are plain OpenGL ES and work on every Android version the app installs on.
- **"Scripts are limited to 300 ms."** That is the default budget of *one script call*, and `callBudgetMs` raises it to 10000. Heavy
  drawing never runs inside the script: GL layers render on their own thread, particles, batches and retained groups are drawn by the
  keyboard, so a mod only sets parameters and the budget is almost never the limit.
  **From 12.1.0alpha1 the `frame` event has a shorter limit of its own: 50 ms** (a mod that sets `callBudgetMs` above 300 keeps the
  value it asked for), and the keyboard rests after a frame that took more than 8 ms. This is always on (12.1.0 beta 29; it used to be a switch). Load, buttons, timers and all other events keep the 300 ms limit.
- **"It is the same as the official keyboard."** This is an independent fork with its own releases. It started from the original and adds
  landscape full screen for mods, retained groups, host-side pan/zoom, GL batches, a faster GL layer, dynamic shadow, static frosted glass,
  Lua mods, the built-in 3D scene engine, Jolt physics (`kb.physics`), GL textures and feedback, the `media`, `settings_layout` and `toolbar_layout` permissions, installing plugins from a link, music of up to 256 MB in a `.zip` and the security notice (the README has the full list).

## Common fields

| Field | Required | Description |
|---|---|---|
| `id` | yes | 2–64 characters: `A-Z a-z 0-9 . _ -`. Importing again with the same `id` updates the plugin |
| `name` | yes | Name |
| `version`, `author`, `description` | no | Shown in the list |
| `icon` | no | An emoji, a short text, `@icon` or `data:image/png;base64,…` (see "Icons") |
| `permissions` | no | `network` — internet, `read_text` — read the typed text, `clipboard` — read the clipboard, `launch` — open links, apps and "Share", `ai` — AI requests with the user's key, `sensors` — tilt and rotation of the phone, `microphone` — volume and frequencies from the microphone, `app_info` — which app is being typed in, `screen` — show the mod's own screen (fullscreen, landscape or a floating panel), `media` — what is playing and the player controls, `settings_layout` — arrange the Settings home screen, `toolbar_layout` — arrange the keyboard toolbar |
| `config` | no | The mod's own settings — they appear in its card (see "Mod settings") |
| `script` | no | The mod's JavaScript (a string or an array of strings) |
| `scriptEngine` | no | `quickjs` (default) or `lua`. `rhino` is no longer supported: such a mod is refused with a message that says so |
| `engine` | no | A whole number, the PocketLight engine the plugin was made for (12.1.0 beta 53). Missing means 1, which is what this app has. A higher number is refused with a message to update the app. `kb.engine()` returns the number the app has. PocketLight is Lua-first: new features are made for Lua. The contract is in [`docs/POCKETLIGHT.md`](docs/POCKETLIGHT.md) |
| `callBudgetMs` | no | How many ms one script call gets: 300 (default) … 10000. Needed by heavy mods (3D, big meshes). Time spent inside `kb.*` functions (for example parsing a mesh in `kb.overlay`) does not count toward the limit |
| `display` | no | The mod's own screen: `fullscreen`, `landscape`, `landscape-right` or `floating` (see "The mod's own screen") |
| `enabledByDefault` | no | `false` — a built-in plugin appears turned off |

At least one of the blocks `script`, `actions`, `shortcuts`, `symbols`, `theme`, `skin`, `settings`,
`layouts`, `variants`, `icons`, `languages` or `dictionary` must be present.

When a plugin with permissions is installed, the keyboard shows what exactly it will be able to do.

# Mods: JavaScript API

```js
/* @plugin
{ "id": "my.mod", "name": "My mod", "permissions": ["read_text"] }
*/
kb.on("word", function (e) { console.log("word typed", e.word); });
kb.addButton({ title: "Hello", icon: "👋", toolbar: true, onClick: function () { kb.commit("Hello!"); } });
```

A full example is in **Settings → Plugins and mods → Save mod example (.js)**.

## Events: `kb.on(event, function)`

| Event | Argument | What you can return |
|---|---|---|
| `key` | `{ text }` — the letter/symbol that was pressed | a string — type it instead of the symbol; `false` — cancel the press. *read_text* |
| `word` | `{ word, previous }` — a word has just been finished | — *read_text* |
| `suggest` | `{ word, previous }` — while a word is being typed | an array of strings — suggestions on the sides of the suggestion bar. *read_text* |
| `space` / `enter` / `backspace` | — | `false` — cancel the standard action |
| `start` | `kb.field()` — an input field was opened | — *read_text* |
| `finish`, `show`, `hide` | — | the field was closed / the keyboard was shown / hidden |
| `language` | language code | — |
| `clipboard` | the copied text | — *clipboard* |
| `press` | `{ label, type }` — any key was pressed (`a`, `space`, `enter`, `shift`…) | — *read_text* |
| `frame` | milliseconds since the previous frame | up to 60 times per second while the keyboard is on screen — for animations. A script whose frames are expensive is moved to 30 (or 15) by itself, so typing stays smooth |
| `selection` | `{ start, end }` — the cursor or the selection moved | — *read_text* |
| `pick` | `{ word }` — a suggestion was chosen | `false` — do not insert it. *read_text* |
| `autocorrect` | `{ word, correction }` — the space is about to correct the word (`correction` may be `null`) | a string — your own correction; `false` — do not correct. *read_text* |
| `voice` | `{ text }` — a phrase was recognized by voice | a string — insert it; `false` — do not insert. *read_text* |
| `glide` | `{ word, alternatives }` — a word was recognized from a swipe | a string — insert it; `false` — cancel. *read_text* |
| `panel` | `keyboard`, `emoji`, `clipboard`, `voice`, `plugins`, `translate`, `script_input`… | a panel was opened |
| `shift` | `off`, `single`, `caps` | Shift changed |
| `device` | `kb.device()` | screen rotation, system theme change |
| `touch` | `{ type, x, y, wx, wy, pointer }`, `type` — `down`, `move`, `up`, `cancel`; `wx`, `wy` — the same point in world coordinates of the camera (see `kb.panZoom`) | touches on the keyboard while `kb.captureTouches()` is on |
| `view` | `{ x, y, zoom }` | the camera was moved by a finger gesture (`kb.panZoom`); at most 10 times a second, and once more when the gesture ends |
| `message` | `{ from, name, data }` | a message from another mod (`kb.broadcast`) |
| `option` | `{ id, value }` | a mod setting changed, or a settings button or preset was pressed |
| `pointer` | `{ type, x, y, pointer }`, `type` — `down`, `move`, `up` | a finger on the keyboard; the keys keep working as usual. Moves arrive up to 60 times per second. *read_text*: the coordinates show what is being typed |
| `tilt` | `{ x, y, z }`, roughly from −1 to 1 | phone tilt, up to 60 times per second. *sensors* |
| `gyro` | `{ x, y, z }`, rad/s | phone rotation. *sensors* |
| `audio` | `{ level, bands }`: 0..1 and 8 bands from low to high | after `kb.audio.start()`, 20 times per second. *microphone* |
| `app` | `{ package, name, color }`, `color` — the main color of the icon | a field in another app was opened. *app_info* |
| `media` | `{ access, active, playing, title, artist, album, app, position, duration }` (ms) | the track, the player or play/pause changed. *media* |

In password fields and in incognito mode, `pointer`, `tilt`, `gyro`, `audio` and `app` are not delivered. Sensors and the microphone work
only while the keyboard is on screen; while voice input is open, the microphone belongs to it. The mod never receives the sound itself.

`kb.off(event)` removes all handlers of an event.

## Typing and reading text

| Function | Description |
|---|---|
| `kb.commit(text)` | Insert text into the field |
| `kb.deleteBefore(n)` / `kb.deleteAfter(n)` | Delete n characters before / after the cursor |
| `kb.replaceBefore(n, text)` | Delete n characters before the cursor and insert text |
| `kb.textBefore(n = 200)` / `kb.textAfter(n)` | The text before / after the cursor. *read_text* |
| `kb.selectedText()` / `kb.currentWord()` | The selection / the word before the cursor. *read_text* |
| `kb.setSelection(start, end)` | Select, or move the cursor |
| `kb.key(name)` | `enter`, `space`, `backspace`, `tab`, `left`, `right`, `up`, `down`, `home`, `end`, `select_all`, `copy`, `cut`, `paste`, `undo`, `redo`, `delete_word`, `escape`, `shift`, `language` |
| `kb.setSuggestions([...], onPick)` | Show your own words in the suggestion bar. With `onPick(word, index)` the choice goes to the mod instead of being inserted |
| `kb.setComposing(text)` / `kb.finishComposing()` | Your own "being typed" (underlined) word / commit it. Together with a `key` event that returns `false`, this gives you your own input method |
| `kb.cursor()` | `{ start, end }` — the cursor position in the field. *read_text* |
| `kb.allText()` | The whole text of the field. *read_text* |
| `kb.replaceSelection(text)` / `kb.replaceAll(text)` | Replace the selection / the whole text of the field |
| `kb.sendKey(key, { ctrl, alt, shift, meta })` | A real key: `"a"`, `"f5"`, `"tab"`, `"escape"`, `"page_up"`, `"delete"` or an Android key code. `kb.sendKey("z", { ctrl: true })` is Ctrl+Z |
| `kb.editorAction(name)` | A field action: `search`, `send`, `go`, `next`, `previous`, `done` |
| `kb.commitImage(src)` | Insert an image (`data:image/…` or a file from the .zip) if the field accepts images. Returns `true`/`false` |

## Keyboard

| Function | Description |
|---|---|
| `kb.language()` / `kb.setLanguage(id)` / `kb.languages()` | The current language / change it / the enabled languages |
| `kb.shift()` / `kb.setShift(s)` | `off`, `single`, `caps` |
| `kb.field()` | `{ package, inputType, password, multiLine, action, hint }` |
| `kb.openPanel(id)` / `kb.closePanel()` | `keyboard`, `emoji`, `clipboard`, `translate`, `gif`, `voice`, `plugins`, `plugin:<mod id>/<panel id>` |
| `kb.status(text)` / `kb.toast(text)` | A status line on the plugins panel / a popup message |
| `kb.vibrate(ms)` / `kb.hide()` | Vibrate / hide the keyboard |
| `kb.bench("begin", name, objectCount)` / `kb.bench("end", note)` / `kb.bench("cancel")` | Measured run (12.1.0 alpha 15): `begin` clears the timings and returns `""`, or the reason it did not start ("Collect timings" is off); `end` saves one line of numbers (frames, memory, Java collections, battery, heat) and returns it. See `examples/bench_scene.js` |
| `kb.clipboard()` / `kb.copy(text)` | The clipboard history (*clipboard*) / copy |
| `kb.setIcon(slot, spec)` / `kb.resetIcon(slot)` | Replace an icon (the slots are listed in the `icons` section) |
| `kb.settings.get(key)` / `kb.settings.set(key, value)` | Any setting from the `settings` section |

## Own interface

```js
kb.addButton({ id, title, icon, toolbar: true, onClick })   // a button on the mod's tab and (toolbar) on the toolbar
kb.removeButton(id)
kb.addPanel({ id, title, icon, render })                     // your own tab on the plugins panel
kb.refresh()                                                 // redraw the panels (call render again)
kb.addCommand(name, fn)                                      // a command for a layout key { "label": "λ", "action": "name" }
```

`render()` returns an array of elements:

| Element | Fields |
|---|---|
| `{ type: "text" }` | `text`, `size`, `bold`, `color`, `center` |
| `{ type: "button" }` | `text`, `icon`, `accent`, `wide`, `onClick(value)`, `value` |
| `{ type: "row" }` / `{ type: "column" }` | `children: [...]` (a row wraps to a new line if it does not fit) |
| `{ type: "grid" }` | `items: ["😀", { text, icon, value }]`, `minWidth`, `height`, `columns`, `onClick(value)`. `columns` sets an exact number of columns (for example a calculator: `columns: 4`), `minWidth` sets the minimum cell width when wrapping |
| `{ type: "image" }` | `src` (`data:image/…` or `kb.asset("pic.png")`), `size`, `onClick` |
| `{ type: "spacer" }` | `size` |
| `{ type: "input" }` | `title`, `hint`, `value`, `onChange(text)`, `onSubmit(text)` — after a tap the keyboard types into this field |
| `{ type: "toggle" }` | `text`, `checked`, `onChange(checked)` |
| `{ type: "slider" }` | `text`, `value`, `min`, `max`, `step`, `onChange(value)` (when the finger is released) |
| `{ type: "progress" }` | `value` 0..1; without `value` — an endless bar |
| `{ type: "divider" }` | A divider |
| `{ type: "box" }` | A card: `children`, `color`, `radius`, `padding`, `border`, `onClick(value)`, `value` |
| `{ type: "tabs" }` | "Pill" tabs: `items` (as in `grid`), `selected`, `onClick(value)` |
| `{ type: "canvas" }` | A canvas: `height`, `items` (elements as in `kb.overlay`), `onTap({ x, y })` |
| `{ type: "scroll" }` | Scrolling: `children`, `horizontal`, `height` (maximum height) |

Extras: `text` also has `align` (`start`, `center`, `end`), `maxLines`, `mono`, `italic`; `button` also has `color`, `textColor`,
`onLongClick(value)`, `disabled`.

After an element is tapped, the panel is redrawn automatically.

### Text input in a mod

```js
kb.prompt({ title: "Search", hint: "What to look for?", value: "" }, function (text) {
  if (text === null) return;            // closed with the ← button
  kb.commit("Searching: " + text);
});
kb.input({ title: "Name" }).then(function (name) { kb.toast("Hello, " + name); });   // the same with a promise
kb.closePrompt();
```

While the field is open, a mod line sits above the keyboard (← close, ✓ send), and the keys type into it instead of the app.
Enter sends as well. The handler may open the next field right away — that is how multi-step dialogs are made.

## The mod's own screen: fullscreen, landscape or a floating panel

A mod can take over the screen. Which kind is chosen by the author in the manifest (`"display"`), **one kind per mod**:

| `display` | What it is |
|---|---|
| `"fullscreen"` | The keyboard window stretches over the whole screen. The app under it is not squeezed. `kb.keyboardSize()` returns the size of the whole window, so everything the mod draws with `kb.overlay` automatically becomes larger |
| `"landscape"` | **Landscape full screen.** The same as `fullscreen`, but the picture is turned 90° clockwise on a portrait screen: turn the phone counterclockwise (its top edge to the left) and you get a wide, landscape canvas. `kb.keyboardSize()` returns the **landscape** size (width is the long side), the keys, panels, overlay and touches all work in that turned space. If the phone is already in landscape, it behaves as plain `fullscreen` |
| `"landscape-right"` | The same as `landscape`, turned the other way: the picture is turned 90° counterclockwise, so turn the phone clockwise (its top edge to the right) |
| `"floating"` | The keyboard stands at the bottom as usual, and a card with the mod's panel (`kb.addPanel`) floats over the app. It can be dragged by its top strip. Touches outside the keyboard and the card go to the app |

The `"screen"` permission is required in `permissions` (on import the keyboard shows it to the owner).

**Game screen and `"orientation"`** (from 12.1.0 beta 28, `kb.supports("screenOrientation")`). A full-screen mod without keys opens in an Activity of its own (always, since 12.1.0 beta 29; Diagnostics -> Tests has "Full-screen games in the keyboard window (old way)" for a game that needs typing inside the game or `pointer` events); with keys it stays in the keyboard window. For that game screen the manifest can say how it is held, with `"orientation"`:

| `orientation` | What happens |
|---|---|
| not set | As before: `fullscreen` keeps the phone as it is held, `landscape` and `landscape-right` ask Android to turn the screen |
| `"portrait"` | The game screen is portrait. If the phone is held landscape, Android is asked to turn it; if it is held portrait, it is only locked there |
| `"landscape"` | The game screen is landscape, the same way |
| `"any"` | The game follows how the phone is held, and Android is not asked to turn anything. Use `kb.keyboardSize()` for the real size, and it changes if the phone turns |

Asking Android to turn the screen costs the main thread 240 to 330 ms on a Redmi 9C, so a game that works in portrait should say `"portrait"` or `"any"`. `orientation` is ignored in the keyboard window (a screen with keys). A game that sizes its layout from `kb.keyboardSize()` needs no other change.

```js
/* @plugin
{ "id": "my.screen", "name": "My screen", "scriptEngine": "quickjs",
  "permissions": ["screen"], "display": "landscape" }
*/
kb.on("screen", function (e) { console.log(e.open ? "opened" : "closed"); });
kb.addButton({ title: "Open", icon: "🖥", toolbar: true, onClick: function () {
  kb.screenOpen({ keys: false });      // landscape without keys; keys: true keeps them at the bottom
}});
```

| Call | What it does |
|---|---|
| `kb.screenOpen({ keys, panel, width, height, exit })` | Opens the screen in the mode from the manifest. `keys` (only for `fullscreen` and `landscape`, `true` by default) — keep the keys at the bottom or remove them completely. `panel` — the id of a panel from `kb.addPanel`: on a full screen it is drawn above the keys, for `floating` it is **required**. `width`, `height` — the size of the card in dp (160–600 × 120–700). `exit` — the corner of the ✕ button on a full screen. Only one screen can be open: a new one closes the previous one, and the mod gets a `screen` event with `open: false` |
| `kb.screenClose()` | Closes the mod's screen |
| `overApps: true` | Pill option: show it over other apps, also with the keyboard closed. Needs the `overlay` permission and Android's "Display over other apps"; without them the pill stays in the keyboard. `kb.overlayAllowed()` tells, `kb.requestOverlay()` opens the Android page. The pill's place is remembered |
| `notification` event | `{ package, app }`: an app posted a notification while the keyboard is open. Needs the `notifications` permission and Notification access. The title and text are never given. At most one per app every 2 seconds |
| `kb.screenResize(width, height)` | Animates an open pill to a new size |
| `shape: "pill"` | For `floating`: a small panel with no title row or ✕; a sideways flick dismisses it. Height 48–200 (64 by default). Also `animIn` / `animOut` (`spring`, `slide`, `grow`, `fade`, `none`) and `timeout` in seconds. The `screen` event with `open: false` has `reason`: `dismissed`, `timeout`, `closed`, `hidden`, `replaced` or `exit`. For 3 seconds after a flick the same mod cannot reopen the pill |
| `screen` event | `{ open, mode }`: the screen was opened or closed (including by ✕ or when the keyboard was hidden). `mode` is `fullscreen` for both `fullscreen` and the landscape kinds |

Safety rules: the ✕ button is always there and the mod cannot remove it (if the mod captures touches with `kb.captureTouches`, the ✕ of the touch layer closes the screen too).
The screen closes by itself when the keyboard is hidden. A floating mod panel does not work while the floating keyboard is on.
On a full screen the background is the normal keyboard background; games and drawing capture touches with `kb.captureTouches(true)`.
In `landscape`, `x`/`y` coordinates of overlay items and touches are in the turned (landscape) space: `x` runs along the long side, from the left edge of the picture.

## Drawing over the keyboard, and keys

The mod layer lies on top of the keys and does not get in the way of typing. Coordinates and sizes are in dp from the top-left corner of the keyboard.

| Function | Description |
|---|---|
| `kb.overlay([...])` / `kb.clearOverlay()` | Draw a set of elements (replaces the previous one) / remove it |
| `kb.background([...])` / `kb.clearBackground()` | The same, but **under the keys**: on top of the keyboard background, with the keys staying above — for live backgrounds, waves, particles. Glass keys refract the theme's normal background, not this layer |
| `kb.keyboardSize()` | `{ width, height }` |
| `kb.keys()` | All keys: `[{ label, type, x, y, w, h, cx, cy }]` (`label` is a letter or `space`, `enter`, `shift`, `backspace`, `symbols`, `globe`, `emoji`) |
| `kb.keyRect(label)` | The rectangle of one key, or `null` |
| `kb.pressKey(label, { type: true })` | The press animation; `type: false` — animation only, nothing is typed |
| `kb.colors()` | The current colors: `background`, `key`, `keyText`, `func`, `funcText`, `accent`, `accentText` |
| `kb.setLayout(id, rows)` / `kb.setLayout(id, null)` | Your own layout on the fly (the row format is the same as in `layouts`) / go back to the normal one |
| `kb.setSkin({...})` / `kb.setSkin(null)` | A skin on the fly (the format is the same as `skin`) / remove it |
| `kb.captureTouches(true/false)` | The mod layer catches touches (the `touch` event) and the keys are not pressed meanwhile — for games and finger drawing. A ✕ is always present in the corner of the keyboard: it releases the capture, and the mod gets `touch` with `type: "cancel"`. Second argument: `kb.captureTouches(true, { zone: {x, y, w, h}, exit: "topEnd" })` — `zone` (dp from the keyboard corner) catches touches only inside itself, the rest go to the keys; `exit` — the corner of the ✕ button: `topEnd`, `topStart`, `bottomEnd`, `bottomStart` |
| `kb.defineGroup(key, items)` / `kb.removeGroup(key)` | Retained group: send a set of elements **once**, then draw it by reference with `{ type: "group", key }` in `kb.overlay` / `kb.background` (see "Retained groups"). Returns `false` if the key is empty |
| `kb.view()` / `kb.view({ x, y, zoom })` | Reads / sets the camera of `world` groups (`x`, `y` in dp; screen = world × `zoom` + `x`, `y`). Returns `{ x, y, zoom }` |
| `kb.toWorld(x, y)` / `kb.toScreen(x, y)` | Converts a point between keyboard dp and world coordinates: `{ x, y }` |
| `kb.panZoom(options)` / `kb.panZoom(false)` | The keyboard itself pans and zooms the camera from finger gestures, with no script round trip (see "Pan and zoom"). Works while `kb.captureTouches` is on |
| `kb.glUniforms(id, {name: value})` | Changes a uniform of a GL layer (`type: "gl"` with an `id`) without resending the whole `kb.overlay` list: faster and with no UI redraw. A new `kb.overlay` resets these values. Returns `false` if the arguments did not fit |

`kb.overlay` elements:

| Element | Fields |
|---|---|
| `{ type: "rect" }` | `x`, `y`, `w`, `h`, `color`, `radius`, `stroke` (outline thickness; 0 — filled) |
| `{ type: "circle" }` | `x`, `y` (top-left corner), `r` or `w`/`h`, `color`, `stroke` |
| `{ type: "line" }` / `{ type: "path" }` | `points: [[x, y], …]`, `color`, `width`, `closed`, `fill` |
| `{ type: "text" }` | `x`, `y`, `text`, `size`, `color`, `bold`, `center` |
| `{ type: "pixels" }` | Pixel art: `x`, `y`, `scale` (pixel size), `rows: ["..##..", …]`, `palette: { "#": "#D97757" }`, `flipX` |
| `{ type: "image" }` | `x`, `y`, `w`, `h`, `src` (`data:image/…` or `kb.asset("pic.png")`), `flipX` |
| `{ type: "gl" }` | A GLSL layer (OpenGL ES, any Android 8+): `frag`, `vert`, `uniforms`, `mesh`, `scale`, `fps`, `depth`, `clear`, `id` (see "GLSL layers") |
| `{ type: "batch" }` | Many rects, circles and lines drawn in one OpenGL call: `shapes: [...]`, `key` (see "GL batches") |
| `{ type: "group" }` | A retained set of elements: `key`, `x`, `y`, `scale`, `world` (see "Retained groups") |

All elements have `alpha` (0..1) and `rotation` (degrees).

Example: a character walks from key to key and "presses" them.

```js
/* @plugin
{ "id": "my.walker", "name": "Pet", "icon": "🐾" }
*/
var SPRITE = ["..####..", ".######.", "##.##.##", "########", ".#.##.#.", "#.#..#.#"];
var x = 20, y = 20, target = null, flip = false;
kb.on("frame", function (dt) {
  if (!target) {
    var keys = kb.keys().filter(function (k) { return k.type === "character"; });
    if (!keys.length) return;
    target = keys[Math.floor(Math.random() * keys.length)];
  }
  var dx = target.cx - x, dy = target.cy - 12 - y, d = Math.sqrt(dx * dx + dy * dy);
  var step = 0.12 * dt;                       // speed: 120 dp per second
  if (d <= step) {
    kb.pressKey(target.label, { type: false }); // animation only — nothing is typed into the field
    target = null;
  } else { x += dx / d * step; y += dy / d * step; flip = dx < 0; }
  kb.overlay([{ type: "pixels", x: x - 12, y: y - 9, scale: 3, rows: SPRITE, palette: { "#": "#D97757" }, flipX: flip }]);
});
```

## Effects: particles, shaders, key tilt

The script runs in an interpreter and cannot count thousands of objects per frame, so the keyboard does the heavy work itself:
the mod only sets parameters. `kb.supports(name)` checks a capability: `gl`, `batch`, `groups`, `panZoom`, `shader`, `postEffect`, `labelBlur`, `particles`, `keyEffects`, `pointer`, `sensors`, `microphone`, `media`, `mediaInfo`, `imageSettings`, `positionalAudio`, `saveData`, `pathfinding` (Lua only), `nav`, `fnl`, `animMachine`, `particles3d`.

### Particles

Up to 20,000 particles (liquid — up to 3,000), up to 8 systems per mod. They bounce off the keys and react to the finger and to tilt on their own,
without a single script call, so no permissions are needed for this.

| Function | Description |
|---|---|
| `kb.particles.set(name, settings)` | Create a system or change its settings on the fly |
| `kb.particles.emit(name, { count, x, y, w, h, speed, angle, spread })` | Throw particles out of a point or a rectangle; angles are in degrees, 0 — to the right |
| `kb.particles.clear(name)` / `remove(name)` / `count(name)` | Remove the particles / the whole system / find out how many there are |

| Setting | Description |
|---|---|
| `max`, `size`, `color` or `colors` (up to 8) | How many, size in dp, colors |
| `layer` | `background` (under the keys, default) or `overlay` |
| `gravity` | `[x, y]` or `y`, dp/s² |
| `drag`, `bounce`, `life`, `fade` | Drag, bounciness 0..1, lifetime in seconds (0 — forever), fading |
| `bounds` | The keyboard edges: `bounce`, `kill`, `wrap` |
| `collideKeys` | Bounce off the keys |
| `tilt` | Gravity from the phone tilt, dp/s² |
| `touchForce`, `touchRadius` | The finger pushes (above 0) or pulls (below 0) |
| `emitOnTouch` | How many particles are born under the finger on every move |
| `rate`, `rateX`, `rateY`, `rateW`, `rateH`, `speed` | A constant stream from a rectangle, particles per second |
| `liquid`, `liquidRadius`, `stiffness`, `viscosity` | Liquid: the particles push each other apart and flow together. It is a fast approximation, not a solution of the Navier–Stokes equations |

```js
kb.particles.set("water", { max: 1500, liquid: true, size: 7, color: "#664FC3F7", gravity: 500, tilt: 900,
  collideKeys: true, touchForce: 6000, bounce: 0.2 });
kb.particles.emit("water", { count: 1500, x: 0, y: 0, w: 360, h: 60 });
```

### Shaders (AGSL, Android 13+)

For a shader that must work on every phone use a GLSL layer (next section). The language here is AGSL: almost GLSL, but the entry point is `half4 main(float2 fragCoord)` and the types are `float2`, `half4`. On older Android versions the shader is
not drawn. A compile error goes to the mod's log, and the text can be obtained with `kb.shaderError(src)`.

A `kb.overlay` and `kb.background` element: `{ type: "shader", src, x, y, w, h, uniforms: { ... }, alpha, rotation }`.
Without `w` and `h` it covers the whole keyboard. It animates by itself, so you do not need to call `kb.overlay` every frame.
`kb.postEffect({ src, uniforms })` applies a shader to the whole picture of the keyboard: distortion, hologram, refraction.
The picture arrives as `uniform shader content`. `kb.postEffect(null)` removes the effect. The distortion does not shift where keys are pressed.

`uniforms` values: a number, an array of numbers (`float2`..`float4`) or a color `"#RRGGBB"` (into `float4`).
These are filled in by themselves if declared: `float iTime`, `float2 iResolution` (px), `float3 iTouch` (x, y in px, pressed 0/1),
`float2 iTilt`, `float iAudio` (only for a mod with *microphone*, when it is on).

```js
kb.postEffect({ src: `
  uniform shader content; uniform float iTime;
  half4 main(float2 p) {
    p.x += sin(p.y * 0.04 + iTime * 3.0) * 4.0;
    return content.eval(p);
  }` });
```

### GLSL layers (`type: "gl"`, all Android versions)

A `gl` element in `kb.overlay` or `kb.background` draws your own OpenGL ES shaders. It works on **Android 8+**, unlike AGSL. Each layer
has its own render thread and OpenGL context, so a slow shader or a busy script does not slow down typing. Check with `kb.supports("gl")`.

| Field | Description |
|---|---|
| `frag` | **Required** (unless the layer has a `scene`, see **3D scenes** below). The fragment shader source (up to 64,000 characters). Starting it with `#version 300 es` selects GLSL ES 3.00 (needs a phone with OpenGL ES 3.0; the keyboard says so in the log if not). Otherwise it is GLSL ES 1.00 and `precision mediump float;` is added for you if you did not write any |
| `vert` | Optional vertex shader. Without it a full-screen quad is drawn with the attribute `aPos` (−1..1) and the varying `vUv` (0..1), which is all a fragment-only effect needs. In an ES 3.00 shader the names are `in vec2 aPos` / `out vec2 vUv` |
| `mesh` | Optional geometry for your own vertex shader (see below) |
| `uniforms` | `{ name: value }`: a number, a boolean, an array of numbers (`vec2`..`vec4`, or a whole `float[]`) or a color `"#RRGGBB"` / `"#AARRGGBB"` (into `vec4`) |
| `x`, `y`, `w`, `h` | Where the layer is, in dp. Without `w` and `h` it covers the whole drawing area |
| `scale` | Resolution of the render buffer, 0.1..1 (default 1). `0.5` draws a quarter of the pixels, which is cheap for soft effects |
| `fps` | 1..60 (default 30). Frames are drawn on the display's vsync, so a rate that does not divide the refresh rate (24 on 60 Hz) alternates between 2 and 3 display frames; 15, 20, 30 and 60 are the smoothest on a 60 Hz display |
| `depth` | `true` asks for a depth buffer (when the phone has none, the layer still draws and the log says so) |
| `clear` | The color the buffer is cleared to before each frame (default transparent) |
| `id` | A name for the layer. With it, `kb.glUniforms(id, { name: value })` changes uniforms without resending the list |
| `feedback` | `true` turns on render-to-texture: the layer is drawn into two off-screen buffers that swap every frame, and a shader that declares `uniform sampler2D iPrev;` reads the **previous frame** (`texture2D(iPrev, vUv)`, or `texture(iPrev, vUv)` in ES 3). This unlocks motion blur, VHS trails, bloom, mirrors and feedback fractals. Output is premultiplied alpha like any layer. The first frame is transparent. Costs two textures of the buffer size |
| `textures` | `{ name: source }`: up to 4 pictures the shader reads as `uniform sampler2D name;` (see **Textures in GLSL layers** below). A source is a file name from the plugin's `.zip`, a `data:image/...;base64,` URI or the value of an `image` setting (`kb.config().photo`); `{ src, wrap, filter, mipmap }` sets how it is sampled |
| `autoQuality` | The host lowers the resolution when frames are slow (step down 15% after ~10 slow frames, back up slowly when there is room) and lowers fps and resolution when the phone heats up (Android 10+: `THERMAL_STATUS_MODERATE` = max 30 fps and 85% resolution, `SEVERE` = 20 fps and 70%, `CRITICAL` = 12 fps and 50%). Default `true`; `false` draws exactly what you asked for |
| `minScale` | The lowest resolution factor the governor may use for this layer, 0.1..1 (default 0.4). It **multiplies** `scale`: `scale: 0.5, minScale: 0.6` never goes below 0.3 of the screen. `minScale: 1` locks the resolution. The governor moves in fixed steps (1, 0.85, 0.72 ... down to the minimum), not in small slides, because every new size reallocates the buffers |
| `cull` | `true` turns on back-face culling for the layer's mesh: triangles that face away from the camera (clockwise on screen) are not shaded. On a closed mesh that is about half of the pixel work. Needs counter-clockwise triangles for the front side; default `false`. Check with `kb.supports("glCull")` |
| `scene` | `{ models, camera, lights, objects, ... }`: the built-in 3D engine draws lit 3D objects and models after the shader, in the same depth buffer (see **3D scenes** below). Check with `kb.supports("scene3d")` |
| `alpha`, `rotation` | Like any element |

These uniforms are filled in by the keyboard if the shader declares them: `float iTime` (seconds), `float iFrame`, `vec3 iResolution`
(width and height of the buffer in px, then 1), `float iDensity`, `vec3 iTouch` (x and y in buffer px from the layer's top-left corner, and 1
while a finger is down; it follows the finger by itself, no `pointer` handler needed), `vec3 iTilt` (from the motion sensor, only while the
keyboard is open) and `float iAudio` (0..1, only for a mod with *microphone*, after `kb.audio.start()`). All other uniforms come from `uniforms` or
`kb.glUniforms`.

**Textures in GLSL layers.** `textures` gives the shader pictures to read, so a mesh can wear a brick wall, a sprite sheet can be cut
in the shader, and a noise or lookup image can drive an effect. Check with `kb.supports("glTextures")`.

```js
// brick.png lives in the .zip mod; the shader reads it as iTex0
kb.overlay([{ type: "gl", vert: V, frag: F, mesh: cube, depth: true,
  textures: { iTex0: { src: "brick.png", wrap: "repeat", filter: "nearest", mipmap: false } } }]);
// in F:   uniform sampler2D iTex0;   uniform vec2 iTex0Size;   ...   texture2D(iTex0, uv)    (texture(iTex0, uv) in ES 3)
```

| Part | What it does |
|---|---|
| name (`iTex0`, `uNoise`, ...) | Letters, digits and `_`, up to 32 characters, not starting with a digit, and not a name the keyboard fills in itself (`iPrev`, `iTime`, `iFrame`, `iResolution`, `iDensity`, `iTouch`, `iTilt`, `iAudio`, `iData`, `iDataSize`). A bad entry is skipped |
| source | A file of the plugin's `.zip` (`"brick.png"`, `"img/brick.png"`; a leading `./` is fine, `..` is refused) or a `data:image/...;base64,...` URI. `kb.asset("brick.png")` also works, but a plain file name is cheaper: the file is read once on the render thread instead of being turned into text and sent again with every `kb.overlay`. An **empty string** is an empty slot (see below) |
| `wrap` | `"clamp"` (default), `"repeat"` or `"mirror"`: what happens for uv outside 0..1 |
| `filter` | `"linear"` (default, smooth) or `"nearest"` (hard pixels, for pixel art) |
| `mipmap` | `true` builds smaller copies for a smooth look when the picture is drawn small (a 3D floor far away) |
| `uniform vec2 <name>Size;` | Optional. Filled with the size of the uploaded picture in pixels (`iTex0Size` for `iTex0`) |

- Up to **4 textures** per layer; the same picture can be listed twice under other names or settings (it becomes two textures).
- **Formats:** whatever Android decodes: PNG, JPEG and WebP. SVG is not supported. A file may be up to 16 MB.
- **Size:** the longest side is limited to 2048 px (or the phone's own limit when that is smaller); bigger pictures are scaled down when they are
  uploaded. On a phone with only OpenGL ES 2.0, `repeat`, `mirror` and `mipmap` need power-of-two sizes, so the picture is scaled to
  the next power of two (never above the limit); use `<name>Size` if your maths needs the real size. OpenGL ES 3 phones keep the size.
- **Orientation and colour:** pixel (0, 0) is the **bottom-left** corner, the same as `vUv`, so `texture2D(iTex0, vUv)` shows the picture upright.
  Colours are **premultiplied by alpha**, like the layer's own output, so `gl_FragColor = texture2D(iTex0, uv)` is already correct.
- **Loading:** a picture is decoded and uploaded on the layer's render thread the first time it is drawn (a large picture can take a few
  tens of milliseconds once, and never blocks typing). It stays while the layer lists it, is replaced when the file changes (the plugin is
  updated) and is deleted when the layer stops listing it.
- **Errors** go to the mod's **Script log** and `kb.glError(fragSource)`: a file that is not in the `.zip`, something that is not a picture,
  or a `sampler2D` in the shader without a `textures` entry. A picture that cannot be loaded is drawn as one magenta pixel, so the mistake is visible.
- `tools/plugin-test/run.mjs` checks the same things before you install: the files exist in the plugin and every `sampler2D` has an entry.
- A complete example (a textured cube) is [`gl_textures.js`](app/src/main/assets/examples/gl_textures.js).

**Faster data for shaders (OpenGL ES 3.0, 12.1.0 alpha 18).** Check with `kb.supports("glData")`. Two optional ways to get data into a shader
with fewer calls. A shader that uses neither works as before. Both need `#version 300 es`. The data feed is always on (12.1.0 beta 29).

*The built-ins in one block.* Instead of seven `uniform` lines, declare only the ones you read inside a block called `KbBuiltins`:

```glsl
#version 300 es
layout(std140) uniform KbBuiltins {
  float iTime;
  vec3 iResolution;
  vec3 iTouch;
};
```

The members have the same names and types as the plain uniforms (`float iTime`, `float iFrame`, `vec3 iResolution`, `float iDensity`,
`vec3 iTouch`, `vec3 iTilt`, `float iAudio`). Declare any of them, in any order: the keyboard asks the driver where each one sits and sends
all of them in one upload per frame. Do not declare the same name again as a plain uniform. A member with another type is left at 0 and
`kb.glError` says so. A shader that reads `iTime`, `iFrame`, `iTouch`, `iTilt` or `iAudio` from the block is redrawn every frame, like one
that reads them as plain uniforms.

*A long list of numbers as a float texture.* Send the list as the uniform `iData` and read it with `texelFetch`:

```js
kb.overlay([{ type: "gl", id: "bars", frag: F, fps: 30, uniforms: { iData: numbers, uBars: 2048 } }]);
kb.glUniforms("bars", { iData: numbers });   // later, as often as you like
// in F:  uniform sampler2D iData;  uniform vec2 iDataSize;
//        vec4 d = texelFetch(iData, ivec2(i % int(iDataSize.x), i / int(iDataSize.x)), 0);   // texel i holds numbers 4i to 4i+3
```

| Part | What it does |
|---|---|
| layout | 256 texels per row, 4 numbers per texel (RGBA, 32-bit float): number `k` of your list is component `k % 4` of texel `k / 4` |
| size | Up to 262144 numbers (65536 texels, 256 rows, 1 MiB on the GPU). A longer list is cut. The rows grow 4, 8, 16 ... 256 as the list grows and do not shrink. Numbers past the end of the list read as 0 |
| sampling | Nearest, clamped. Use `texelFetch` (a filtered read of a float texture is not available on every phone) |
| `uniform vec2 iDataSize;` | Optional. `(256, rows)`: the size of the texture in texels |
| cost | Only the rows that differ from the previous upload go to the GPU. Changing numbers at the start of a long list costs a few rows, and sending the same list again costs nothing on the GPU |
| names | `iData` and `iDataSize` are the keyboard's, so a `textures` entry may not use them and the shader needs no `textures` entry for `iData` |

Without OpenGL ES 3.0, or with the switch off, `iData` is not fed and `kb.glError` says so. A complete test is
[`bench_gl_data.js`](app/src/main/assets/examples/bench_gl_data.js).

**Big lists of numbers (QuickJS, 12.1.0 alpha 19).** Check with `kb.supports("packedLists")`. A list of 64 or more numbers that a QuickJS mod
passes to any `kb.*` function (mesh attributes, `iData`, big lists in `kb.scene`) crosses as bytes, not as text. Nothing has to change in the mod:
a plain list still arrives as a list of numbers, exactly (8 bytes a number). A `Float32Array`, `Float64Array` or `Int32Array` also works and arrives
as a float, double or int array; use a `Float32Array` for shader data, it is half the size. A short list, or a list that holds anything but numbers,
is sent the old way. This is always on (12.1.0 beta 29). Lua mods
have their own packed path.

**Pictures chosen by the user.** A setting of type `image` lets the person using your mod pick a picture from the gallery (a photo on the cube,
their own sprite, a custom noise). Check with `kb.supports("imageSettings")`.

```json
"config": [
  { "id": "photo", "title": "Photo on the cube", "type": "image", "description": "Choose a picture from the gallery" }
]
```

```js
// the value of the setting is the texture source: pass it as it is
kb.overlay([{ type: "gl", vert: V, frag: F, mesh: cube, depth: true,
  textures: { iTex0: { src: kb.config().photo || "", mipmap: true } } }]);
kb.on("option", draw);   // the person chose or removed the picture: draw again
```

- The settings card shows a preview, a **Choose picture** button and a **Remove picture** button.
- `kb.config().photo` is a short text like `"user:photo:1732450000000"` while a picture is chosen and `""` while there is none. The text changes with every new
  picture, so the old texture is replaced. It is **not** a file name or a `data:` URI: do not change it, and do not use it with `kb.asset`.
- **Empty slot:** `""` as a texture source is allowed. The shader gets one transparent pixel (`uniform vec2 iTex0Size;` is `1 x 1`), nothing is
  logged, so `if (iTex0Size.x < 2.0)` is the way to draw a placeholder until a picture is chosen.
- **Privacy:** the picture is copied into the app's own storage (longest side at most 2048 px, turned upright by its EXIF tag, PNG when it has
  transparency, JPEG otherwise). The mod needs no storage permission and can only use pictures chosen in **its own** `image` settings, never
  another mod's picture and never other files of the phone. The picture is deleted with the mod.
- An `image` setting can be used only as a GL texture. `kb.http`, `kb.commitImage` and `kb.asset` do not take it.
- `tools/plugin-test/run.mjs` runs the mod once with every image setting empty and once with a picture chosen.
- A complete example (a cube with your photo) is [`gl_photo.js`](app/src/main/assets/examples/gl_photo.js).

```js
// A live, full-keyboard plasma under the keys. Works on any Android 8+.
kb.background([{ type: "gl", id: "plasma", scale: 0.5, fps: 30, alpha: 0.6, uniforms: { tint: "#7C4DFF" }, frag: `
  varying vec2 vUv;
  uniform float iTime;
  uniform vec4 tint;
  void main() {
    float v = sin(vUv.x * 10.0 + iTime) + sin(vUv.y * 8.0 - iTime * 1.3);
    vec3 c = 0.5 + 0.5 * sin(v + vec3(0.0, 2.0, 4.0));
    gl_FragColor = vec4(c * tint.rgb, 1.0);
  }` }]);
kb.glUniforms("plasma", { tint: "#00E5FF" });   // later: no redraw of the whole list
```

**Meshes and vertex shaders (3D).** `mesh` gives your vertex shader its data:

```js
mesh: {
  mode: "triangles",                      // triangles (default), strip, fan, lines, lineStrip, points
  attribs: {                              // up to 8 attributes; name = the `attribute` in your vertex shader
    aPos: { size: 3, data: [ -0.5,-0.5,0,   0.5,-0.5,0,   0,0.5,0 ] },
    aCol: { size: 3, data: [ 1,0,0,   0,1,0,   0,0,1 ] }
  },
  indices: [0, 1, 2],                     // optional
  key: "tri"                              // optional: the keyboard keeps the mesh; later send { key: "tri" } with no attribs
}
```

- A mesh may hold up to 5,000,000 numbers and 5,000,000 indices (about 416,000 vertices at 12 numbers each; older versions took 1,000,000 of each).
  Check `kb.supports("glBigMesh")` and keep your old, smaller budget when it is `false`: a mesh over the limit loses the attributes that do not fit.
  A big mesh costs memory and parse time while the script hands it over (the time counts against `callBudgetMs`), so send it once with a `key`
  and draw it with `{ key }` afterwards. Indices above 65535 need OpenGL ES 3 or the `OES_element_index_uint`
  extension (almost every phone has one of the two).
- The host keeps up to 32 meshes by `key`. Sending the same mesh again does not upload it to the GPU a second time.
- Up to 4 GL layers per `kb.overlay` / `kb.background` list. `gl` and `batch` elements are not drawn inside groups or `canvas` panels.

**Streamed tiles (`tiles`, `kb.glTile`).** A layer with `mesh` has one mesh, and a big world has to be built and handed over in one call.
A layer with `tiles: "<set name>"` instead draws a *set* of meshes, and the mod fills the set a piece at a time. Check `kb.supports("glTiles")`.

```js
kb.overlay([{ type: "gl", id: "world", vert: V, frag: F, tiles: "terrain", depth: true }]);

// one small call per tick: each tile is a mesh like any other (attribs, indices, mode), plus an optional place
kb.glTile("terrain", "t3_4", { attribs: { aPos: { size: 3, data: [...] }, aCol: { size: 3, data: [...] } }, indices: [...],
                               center: [x, y, z], radius: 24 });
kb.glTile("terrain", "t3_4", null);          // remove a tile (and free its memory)
kb.glTileView("terrain", [camX, camY, camZ], 160);   // draw only tiles whose center is within 160 m (plus their radius) of this point
kb.glTileView("terrain", null, 0);           // draw all of them again
kb.glTileClear("terrain");                   // remove the whole set
kb.glTiles("terrain");                       // { tiles, numbers }, or null
```

- Each tile counts against the call limit on its own, so a world of any size can arrive over many timer ticks, and the time limit
  (`callBudgetMs`) is only about one tile. Sending a tile again with the same name replaces it, so a tile can be swapped for a more or
  less detailed one (level of detail) without touching the others.
- The layer draws every tile of the set with its own shader, in one depth buffer. `kb.glTileView` is checked by the keyboard, so the mod does
  not resend anything while the player walks: a tile with a `center` and `radius` is drawn only while it is near the view point, and a
  tile without a `center` is always drawn. The mod's camera uniforms still come from `kb.glUniforms`.
- New tiles go to the GPU two per frame, so a big set appears over a few frames instead of freezing one. A set holds up to 1,024 tiles and
  16,000,000 numbers (attribs and indices together); `kb.glTile` throws a clear error when a tile does not fit. Up to 8 sets at once.
  A set belongs to the mod and is removed when the mod stops or reloads. Names: 1 to 64 characters from `A-Z a-z 0-9 . _ : -`.
- `mesh` and `key` are not used for a layer with `tiles`. A tile has no `key`: the set keeps it by its name.
- The demo `plugins/tile_demo` flies over a 480 m terrain built from 225 tiles.
- A shader that does not read `iTime`, `iFrame`, `iTouch`, `iTilt` or `iAudio` (as plain uniforms or from the `KbBuiltins` block) is drawn once and then only when something changes. A layer with `feedback: true` is always redrawn at its fps.
- **Instancing (OpenGL ES 3.0, `#version 300 es`)**: give the mesh `instances: N` and mark per-copy attributes with `divisor: 1`
  (`aOff: { size: 3, divisor: 1, data: [...] }`, N groups of numbers). One draw call then paints N copies and `gl_InstanceID` counts them.
  The plain vertex attributes describe one copy. On a phone without ES 3 only one copy is drawn and the log says so.
- **Shader cache**: on OpenGL ES 3 phones the compiled program is saved to the app cache and loaded on the next launch, so heavy shaders no
  longer freeze the first frames. Updating the GPU driver or the system invalidates it by itself.
- **`kb.frameRate(30)`** or **`kb.frameRate(60)`** (12.3.0 beta 57) asks for a 3D frame rate. `kb.frameRate()` returns the wish (60 when there is none). The "3D frame rate" setting in Diagnostics overrides it. Check `kb.supports("frameRate")` first.
- **`kb.glDebug(true)`** shows one line per GL layer over the keyboard: fps, frame time, resolution factor, heat level and the last shader error
  (`kb.glDebug(false)` hides it). The same numbers (plus shader cache hits) are in the mod's diagnostics.
  From 12.1.0 beta 8, a layer that draws a 3D scene adds `scene` (ms per frame), `draws` (draw calls, `inst` of them instanced), `gl calls` (GL calls of the object and group draw paths, not the whole frame; from 12.1.0 beta 11 the line also has `snapshot`, the time to get the scene to draw (a change copies only the changed objects; switch "Reuse unchanged 3D scene objects" in Diagnostics); from 12.1.0 beta 10 the scene time is split into `collect` for gathering the surfaces and `groups` for sorting and packing the instances, and what is left of `scene` is the shadow pass, uniforms and GL submit), `objs` (objects after culling) and `script` (plugin call time per second). They are counted only while `kb.glDebug(true)` is on. The saved benchmark lines (Diagnostics -> Share report) carry the same numbers averaged over the run (12.1.0 beta 9). The example `bench_scene_lua.lua` keeps the objects still and moves only the camera, to measure drawing without the script's cost; from version 1.1 (12.1.0 beta 10) it updates the scene 30 times a second from the frame event.
- `kb.supports("glFeedback")`, `kb.supports("glInstancing")`, `kb.supports("glDebug")`, `kb.supports("glQuality")`, `kb.supports("glTextures")`, `kb.supports("glData")`, `kb.supports("packedLists")` (QuickJS mods only), `kb.supports("luaNoise")` (Lua mods only), `kb.supports("luaSlice")` (Lua mods only), `kb.supports("noiseGrid")`, `kb.supports("glBigMesh")`, `kb.supports("glTiles")`, `kb.supports("bigScript")`, `kb.supports("worldFiles")`, `kb.supports("imageSettings")` and `kb.supports("scene3d")` are `true` in versions that have these.

If the shader fails to compile or link, the reason goes to the mod's **Script log** and `kb.glError(fragSource)` returns it (or `null`).
Reading the same uniform name in both stages with different precision is a common link error: declare it `highp` in both, or only in one stage.

### 3D scenes (`scene`, built-in 3D engine)

A `gl` element with a `scene` is drawn by the keyboard's own 3D engine: models, a camera, lights, materials and fog, with no shader code. The
objects are drawn **after** the layer's shader into the **same framebuffer and depth buffer**, so a mesh and a raymarcher or raycaster can share
depth (see below). A layer with a `scene` and no `frag` is a pure 3D layer (nothing is drawn behind the objects). The scene turns the depth
buffer on by itself (`depth: false` turns it off). Check with `kb.supports("scene3d")`. Complete example: [`gl_scene.js`](app/src/main/assets/examples/gl_scene.js).

```js
kb.overlay([{ type: "gl", id: "demo", fps: 30,
  scene: {
    models: { ship: { src: "ship.glb", fit: 1.5, center: "base" } },     // files of the .zip; "cube" etc. need no file
    camera: { pos: [0, 1.8, 4.5], target: [0, 0.4, 0], fov: 55 },
    ambient: "#2a2e40",
    fog: { color: "#0b0b14", density: 0.07 },
    lights: [{ type: "sun", dir: [-0.4, -1, -0.3], intensity: 0.8 }, { type: "point", pos: [1, 2, 1], color: "#ff6a3d", range: 7 }],
    objects: [
      { id: "floor", model: "plane", scale: [12, 1, 12], material: { color: "#2a2f3a" } },
      { id: "s", model: "ship", pos: [0, 0.5, 0], rot: [0, 30, 0] }
    ]
  } }]);
kb.scene("demo", { camera: { yaw: 40 }, objects: { s: { pos: [1, 0.5, 0] } } });   // later: only what the patch names changes
```

The world is right-handed with **+Y up**. A camera with yaw 0 and pitch 0 looks toward **−Z**; positive yaw turns it to the left. Angles are in degrees.
An object's rotation `[x, y, z]` is applied as Y · X · Z (yaw, pitch, roll). Sizes are in your own units.

| Scene field | Description |
|---|---|
| `models` | `{ name: "cube" }` or `{ name: { src, rotate, center, fit, scale, anims } }`, up to 32. A source is a built-in shape (`cube`, `plane`, `sphere`, `cylinder`, `quad`, `sprite`: a picture that faces the camera, feet at `pos`) or a file of the `.zip`: **`.obj`** (with its `.mtl`) or **`.glb` / `.gltf`** (with its `.bin` and pictures). Options: `rotate` `[x, y, z]` degrees applied to the model once (for models that are Z-up), `center` (`"center"` or `"base"`: move the model so its middle, or the middle of its underside, is at the origin), `fit` (scale the model so its largest side is this long) and `scale` (a factor, after `fit`). Up to 600,000 vertices and 16 MB per file. `anims` (a path or a list of up to 16): extra `.glb` / `.gltf` **animation files** whose clips are added to a skinned model, matched by bone name (case, punctuation and the `mixamorig` prefix are ignored). A file with one clip gives it the file's name (`walk.glb` → `"walk"`). The files need no mesh; both should share the same rest pose. In Plugin Studio's Scene tab you can add one by tapping it under the selected object |
| `shadows`, `gi`, `culling` | Optional, off by default. `shadows: true` or `{ strength, size, area }` (soft shadows from the first sun light around the camera; `area` is the half size in world units, default 20; needs `depth: true`). `gi: true` or `{ sky, ground }`: ambient light from above and below. `culling: true`: skip objects outside the view and draw the solid ones near to far (the pixels behind a near object are then skipped); `culling: false` keeps this off even when the user turned on "Skip and sort objects in every 3D scene" in Diagnostics. `drawDistance: 150` (from 12.1.0 beta 27, `kb.supports("sceneDrawDistance")`): objects further than that from the camera, measured to the nearest edge of the object's box, are not drawn (and cast no shadow); 0 or missing is off. Not used with the old way of collecting surfaces (Diagnostics switch). An object's `material.reflect` (0..1) mirrors the sky and ground colours. `ao: true` or `{ strength, ground, height }` darkens ambient light near the ground. `material.mirror` (0..1) on a flat object makes it a mirror floor (one height per scene, needs `depth: true`). `shadows.baked` with `center` reuses one shadow picture for still scenes (animations do not update it). `autoQuality: true` lowers shadows when frames come late. `lod: false` (from 12.2.0 beta 61, `kb.supports("sceneLod")`) keeps every object at full detail: by default an object that covers little of the screen is drawn from a copy of its model with fewer triangles (see `docs/RENDERING.md`, section 7). All can be changed with `kb.scene` |
| `camera` | `pos` `[x, y, z]`, `yaw`, `pitch` (−89.9..89.9), `roll`, `fov` (5..170, vertical, default 60), `near` (0.05), `far` (200). `target: [x, y, z]` makes the camera look at that point (then `yaw` and `pitch` are ignored) |
| `ambient` | The light that is everywhere: a color (default `"#333333"`) |
| `lights` | Up to 8. `{ type: "sun", dir, color, intensity }` (a directional light; `dir` is the way the rays travel) or `{ type: "point", pos, color, intensity, range }` (`range` 0 = fades with distance squared; otherwise reaches zero at that distance) |
| `fog` | `{ color, density }` (squared exponential; `null` = none) |
| `objects` | A list with no fixed length (since 12.2.0 beta 60 the limit is the plugin's memory budget, see `docs/POCKETLIGHT.md`): `{ id, model, pos, rot, scale, visible, material, anim, pose }` (`anim` and `pose` are for models with a skeleton, see below). `scale` is `[x, y, z]` or one number. Without an `id` an object is called `o0`, `o1`, ... |

`material` changes how an object looks; whatever it does not name comes from the model (an `.mtl` or glTF material, its color and picture):
`color`, `emissive` (adds light-independent color), `specular` (0..4, the strength of the highlight) and `shininess` (1..512), `texture` (a picture of the
`.zip`, a `data:image/...;base64,` URI or the value of an `image` setting; `""` removes the model's picture), `unlit` (no lighting at all, only color and
picture), `doubleSided` and `alphaCut` (0..1: pixels with less alpha than this are not drawn, for leaves and fences). Lighting is per pixel (Blinn-Phong).

**`kb.scene(id, patch)`** changes the scene of the `gl` layer with that `id` and returns `true` (`false` for an unknown layer). The patch holds only what changes:
`camera` fields are merged one by one, `ambient`, `fog` and `lights` are replaced, and `objects` is either a map `id → fields` (an unknown id with a `model` adds an
object, `null` removes one) or a list that replaces all objects. A new `kb.overlay` starts the scene again from its description. Moving a camera or an
object this way does not rebuild anything, so it is cheap; call it from a timer or an event. Lua mods call `kb.scene` too.

**Sharing depth with a shader.** The layer's own `frag` runs first. If it declares any of these uniforms the keyboard fills them with the scene's
camera: `mat4 uViewProj`, `mat4 uInvViewProj`, `vec3 uCamPos`, `vec3 uCamForward`, `vec3 uCamRight`, `vec3 uCamUp` and `vec4 uCamParams` (`tan(fov/2)`, aspect, near,
far). A raymarcher can then build the same ray as the engine's camera and write its hit distance to `gl_FragDepth` (GLSL ES 3.00: `#version 300 es`); with the depth
value of a point `z` units in front of the camera `((far + near) / (far - near) - 2 * far * near / ((far - near) * z)) * 0.5 + 0.5`, objects hide behind walls and
show in front of them. Errors (a model that did not load, a missing picture or file) go to the mod's **Script log** once and to `kb.glError`.

#### Skeletal animation (`anim`, `pose`)

A `.glb` / `.gltf` model with a skin (bones, vertex weights and animation clips) moves its mesh by itself. Check with `kb.supports("scene3dSkin")`.
The clips are the ones stored in the file; the bones are its nodes. Skinning runs on the GPU, so a skinned model costs about the same as a static one.
Up to 64 bones per skin (a phone whose vertex shader has little room holds fewer: a model with more bones than that is drawn in its rest pose and the Script log says so), 4 bones per vertex, 64 clips per file. Clips may use `STEP`, `LINEAR` and `CUBICSPLINE` keys on translation, rotation and scale.

```js
kb.overlay([{ type: "gl", id: "demo", fps: 30, scene: {
  models: { octo: { src: "tentacle.glb", fit: 1.5, center: "base" } },
  objects: [{ id: "t", model: "octo", anim: "wave" }]
} }]);
kb.scene("demo", { objects: { t: { anim: { clip: "wave", speed: 2, fade: 0.3 } } } });                // another clip fades in
kb.scene("demo", { objects: { t: { pose: { Bone2: { rot: [0, 0, 25] } } } } });                        // turn one bone on top of the clip
kb.scene("demo", { objects: { t: { anim: null, pose: null } } });                                      // stop and release everything
```

| Field | Description |
|---|---|
| `anim` | A clip name, or `{ clip, speed, loop, time, fade }`. `speed` is a factor (negative plays backwards, 0 holds the pose), `loop` defaults to `true`, `time` jumps to a second of the clip, `fade` is the seconds a change of clip takes to blend (default 0.2). Sending the same clip again does not restart it. `null` or `false` stops (the model fades back to its rest pose) |
| `pose` | `{ boneName: { rot, pos, scale, mode } }`, up to 64 bones. By default the numbers are added to the clip (`rot` is degrees `[x, y, z]`, `pos` a shift in model units); `mode: "set"` replaces the clip on that bone. `boneName: null` releases one bone, `pose: null` all of them. This is how a mod aims a head or points an arm while a walk clip plays |

The layer keeps drawing frames while a clip plays or fades and goes idle again when nothing moves, so a model that is not animated costs nothing.
In Plugin Studio the Scene tab plays the clips too: select an object and tap a clip chip to play it (live only, your code is not changed) and tap it again to stop. The CPU preview shows the skin.
Bone names are the glTF node names of the file.

Not in this version: bloom and other post effects, normal maps, morph targets (blend shapes).

#### Animation state machines (`anim = { machine }`, 12.1.0 beta 77)

A machine decides which clip plays from a few numbers you send. Define it once, then send numbers. Check with `kb.supports("animMachine")`.

```lua
kb.scene("world", { objects = { hero = { anim = { machine = {
  params = { speed = 0, grounded = true, jump = "trigger" },
  start = "idle",
  states = {
    idle = { clip = "Idle" },
    move = { blend = "speed", clips = { { 0, "Walk" }, { 4, "Run" } } },   -- mixes the two clips next to the value of speed
    air  = { clip = "Jump", loop = false },
  },
  transitions = {
    { from = "idle", to = "move", when = "speed > 0.1", fade = 0.2 },
    { from = "move", to = "idle", when = "speed <= 0.1" },
    { from = "any",  to = "air",  when = "jump", fade = 0.1 },
    { from = "air",  to = "idle", exit = 0.95 },                             -- when the clip has played 95%
  },
} } } } })

kb.scene("world", { objects = { hero = { anim = { params = { speed = 2.4 } } } } })   -- every frame: only numbers
kb.scene("world", { objects = { hero = { anim = { trigger = "jump" } } } })
```

A rule is `"speed > 0.1"` (also `>=`, `<`, `<=`, `==`, `!=`), `"grounded"`, `"!grounded"` or the name of a trigger; a list of rules must all hold. `fade` is seconds (default 0.2); `interrupt = true` lets a transition start while another one still fades. Layers play on some bones only: `machine.layers = { upper = { mask = { "Spine" }, weight = 1, start = "none", states = {...}, transitions = {...} } }` (a bone in the mask moves with everything below it); `anim = { weights = { upper = 0.5 } }` changes the strength of a layer. `anim = false` or `machine = false` goes back to plain clips; while a machine runs, the clip keys of `anim` are not used.

Limits: 4 layers, 16 states and 64 transitions per layer, 8 clips in a blend state, 16 parameters. The log shows `anim: machine with N layers ...`, the first 12 changes (`anim: idle -> move (fade 0.20 s)`) and every mistake (unknown parameter, missing clip, bad rule). The Studio Inspector shows the state. MCP: `anim_kit` and `check_anim` (see docs/MCP.md).

#### Parent and child objects (12.3.0 beta 39)

An object with `parent = "<id>"` is attached to that object. Its `pos`, `rot` and `scale` are then relative to the parent, and it moves, turns, scales and hides with it. Set it once; later patches only move the parent.

```lua
kb.scene("world", { objects = { bar = { model = "cube", parent = "tank1", pos = { 0, 2, 0 }, scale = { 1.2, 0.1, 0.1 } } } })
kb.scene("world", { objects = { tank1 = { pos = { 5, 0, 3 } } } })   -- the bar follows
kb.scene("world", { objects = { bar = { parent = false } } })        -- let go: pos is now a world position
```

- A child of a parent that does not exist is not drawn. Removing a parent hides its children until an object with that id is back.
- A child also turns with its parent. There is no face-the-camera option yet.
- A parent with unequal scale does not slant a turned child; use equal scale on parents whose children turn.
- A list of `objects` replaces everything, so every child in the list needs its `parent` again.

#### 3D particles (`particles`, 12.1.0 beta 77)

Smoke, sparks, dust and rain for 3D scenes. The engine moves the particles from fixed pools; the script only starts, moves and stops emitters. Check with `kb.supports("particles3d")` (`"particles"` is the older 2D effect).

```lua
kb.scene("world", { particles = { smoke = {
  pos = { 0, 1, 0 }, rate = 12, life = { 0.8, 1.4 }, speed = { 0.5, 1 }, dir = { 0, 1, 0 }, spread = 25,
  gravity = -0.2, drag = 0.5, size = { 0.2, 0.9 }, color = { 0.6, 0.6, 0.6, 0.6 }, colorEnd = { 0.6, 0.6, 0.6, 0 },
  spin = { -40, 40 }, shape = "soft", max = 48,
} } })
kb.scene("world", { particles = { smoke = { pos = { 1, 1, 0 } } } })   -- a patch changes only the fields it names
kb.scene("world", { particles = { sparks = { burst = 20 } } })         -- 20 at once (send it again for each burst)
kb.scene("world", { particles = { smoke = false } })                    -- remove one emitter; particles = false removes all
```

Ranges are a number or `{ min, max }`. `shape` is `soft` (default, a round fade), `disc` (a hard circle) or `square` (no picture, the cheapest). `on = false` stops sending while old particles finish; `jitter` spreads the start place; `seed` makes a run repeat. Particles also work in the `scene` of `kb.overlay`.

Caps, so one bad scene cannot flood a cheap phone: up to 16 emitters, 256 particles each and 800 in a scene on High; Medium 128 / 400 and 80% of the rate; Low 64 / 160 and half the rate (Auto follows the quality tier). Asking for more is cut to the cap and the log says so. If the particles cost more than about 2 ms of processor time a frame, the spawn rate is thinned by itself, down to 20%, and comes back slowly. Every particle is a camera-facing quad drawn through the instanced path, see-through, without depth writes and without additive blending, so one big particle that fills the screen costs fill rate: keep `size` small on a cheap phone. Particles do not cast shadows, are not saved in scene files, are not shown in the Studio's CPU preview and are not drawn when the old drawing path is chosen in Diagnostics. MCP: `particle_kit` and `check_particles`. The example "Particle stress test" helps to find what a phone can take.


### Maps, entities and models as separate files (`kb.loadMap`, 11.2.45)

A world does not have to be built by one script. A plugin with files (a .zip, or a plugin made in Plugin Studio) can keep each map,
each thing that is placed many times and each model in its own file:

```
plugin.json   main.lua (or main.js)
maps/valley.json         where things stand, plus an optional camera, lights, fog and ground
entities/villager.json   a thing that can be placed many times: its model, size, clip and any numbers the game wants
models/villager.glb      the models (.glb, .gltf, .obj)
```

A map (`"format": "kb-map"`):

```json
{
  "format": "kb-map", "name": "Valley", "size": [200, 200], "ground": { "color": [0.25, 0.45, 0.22] },
  "camera": { "pos": [0, 30, 60], "target": [0, 0, 0] },
  "objects": [
    { "id": "elder", "entity": "villager", "pos": [4, 0, 9], "rot": [0, 90, 0], "dialog": "Welcome" },
    { "id": "rock1", "model": "models/rock.glb", "pos": [12, 0, -3], "scale": 2 }
  ]
}
```

An entity (`"format": "kb-entity"`): `{ "name": "villager", "model": "models/villager.glb", "scale": 1.2, "anim": "idle", "hp": 30 }`.

- An object names an `entity` (the file `entities/<name>.json`) or a `model`. Its `scale` is multiplied by the entity's. Every other key of an
  object or an entity (`hp`, `dialog`, …) is handed to the script untouched in `data`; the object's own value wins over the entity's.
- `id` is optional (`o1`, `o2`, … by position) and must be unique in the map. A map may hold up to 100,000 objects.
- `kb.loadMap("maps/valley.json")` returns `{ name, path, size, ground, camera, lights, ambient, fog, objects, problems }`; each object is
  `{ id, model, entity, pos, rot, scale, anim, data }`. Problems (a missing entity, a bad object) are in `problems` and in the log, the rest of
  the map still loads. `kb.loadEntity("villager")` returns `{ name, path, model, scale, anim, data }` or `nil`.
- A map or an entity may have `"version": 1` (12.1.0 beta 53). Missing means 1. A higher number is refused: nothing is read from that file and `problems` says it needs a newer app. The `version` of an entity is not handed to the script in `data`.
- Files are text (up to 4 MB each); models are read by the scene as usual. Check `kb.supports("worldFiles")`.
- `kb.loadScene("scenes/house.json")` (12.1.0 beta 63) reads a scene file saved by the Plugin Studio (`"format": "kb-scene"`, `"version": 1`) and returns the scene fields (`models`, `camera`, `ambient`, `lights`, `fog`, `objects`, …), ready to pass as `scene` of a `gl` element in `kb.overlay`. Since beta 66 the file's `"map": "maps/valley.json"` link and `"entity": "name"` objects are followed (`kb.supports("sceneMapLink")`), and a `terrain/<n>.json` file can be a model (`kb.supports("terrainFiles")`, see docs/POCKETLIGHT.md section 5c). Check `kb.supports("sceneFiles")`. In the Studio, **Save scene** writes the scene you see into `scenes/<name>.json`.
- `kb.quality()` (12.1.0 beta 69, `kb.supports("qualityTiers")`): the quality tier in force now, `"low"`, `"medium"` or `"high"`; it can change while the game runs (see docs/POCKETLIGHT.md section 5f).
- `kb.terrainMesh(path, { pos, scale })` and `kb.terrainHeight(path, x, z, { pos, scale })` (12.1.0 beta 68, `kb.supports("terrainCollision")`): collision lists for `kb.physics.addMesh`, and the ground height under a point (see docs/POCKETLIGHT.md section 5c).
- `kb.terrainDig(path, x, z, radius, depth, { pos, scale })`, `kb.terrainFill(...)`, `kb.terrainReset(path)` and `kb.physics.addTerrain(world, path, { pos, scale })` (12.3.0 beta 42, `kb.supports("terrainDig")`): dig and fill while the game runs; holes are saved (see docs/POCKETLIGHT.md section 5g).
- `kb.terrainNormal(path, x, z, { pos, scale })` and `kb.terrainSlope(path, x, z, { pos, scale })` (12.2.0 beta 31, `kb.supports("terrainNormal")`): the unit normal `{ x, y, z }` of the ground under a point, and its slope in degrees (0 flat, 90 a wall); nil outside the terrain (see docs/POCKETLIGHT.md section 5c).
- Templates (12.1.0 beta 64): a plugin with a `template.json` file (`"format": "kb-template"`, `"version": 1`, a name, a description, an engine number) is a template in the PocketLight start screen. A project made from a template is a normal plugin. See `docs/POCKETLIGHT.md`, section 5b.
- The files are not merged into one mesh: the script decides what to draw and when, so a big map can be drawn from several smaller meshes.
  The keyboard does not load map tiles by itself yet (planned for 11.2.46).

In Plugin Studio (a plugin with files) the **Files** tab lists every file, edits the text ones, adds `maps/` and `entities/` files and
shows problems; the **Scene** tab has a chip for each map and draws it with the same preview as a running scene. The preview draws every
object of the map and every model it names; since 12.2.0 beta 60 the plugin's memory budget is the only limit.

### Physics (`kb.physics`, Jolt Physics, 12.0.0)

Real physics for 3D scenes and games, by [Jolt Physics](https://github.com/jrouwe/JoltPhysics) (MIT). It is **off until a mod calls it**: the native library is loaded on the first `kb.physics` call, so a mod that never uses it costs nothing. Check with `kb.supports("physics")`. Complete example: [`physics_demo.lua`](app/src/main/assets/examples/physics_demo.lua). Works in JavaScript and Lua mods. The Studio preview does not run it; physics works on the keyboard.

The world is right-handed with **+Y up**, sizes are in metres (your own units), angles in degrees, like the 3D scene. Every number and id that comes from a mod is checked before it reaches Jolt: a wrong id returns `false` or `nil`, and a table with `NaN` or a missing field raises a script error instead of crashing the keyboard.

```lua
local world = kb.physics.create({ gravity = { 0, -9.81, 0 } })
kb.physics.addBoxes(world, {                                   -- scenery: all boxes become ONE static body
  { pos = { 0, -0.5, 0 }, size = { 20, 0.5, 20 } },            -- size = half sizes, the top is at y = 0
  { pos = { 4, 0.25, 0 }, size = { 1, 0.25, 1 } },
})
local hero = kb.physics.addCharacter(world, { pos = { 0, 0, 0 }, radius = 0.3, height = 1.8,
  bind = { layer = "game", object = "hero" } })                -- the scene object "hero" follows the character
local crate = kb.physics.addBody(world, { shape = "box", size = { 0.5, 0.5, 0.5 }, pos = { 2, 3, 0 }, mass = 5,
  bind = { layer = "game", object = "crate" } })

setInterval(function()                                         -- a fixed 1/60 s step runs inside, at most 5 per call
  kb.physics.move(world, hero, 3, 0, 0)                        -- wanted speed x, z (m/s), jump speed (m/s up, 0 = none)
  kb.physics.step(world, 1 / 30)                               -- also moves the bound scene objects, one kb.scene patch per layer
end, 33)
```

| Function | What it does |
|---|---|
| `create({ gravity, maxBodies })` | A world; returns its id (`nil` if it could not be made). Up to 4 worlds per mod, up to 4096 bodies in one (default 2048) |
| `destroy(world)`, `gravity(world, [x, y, z])` | Remove a world; change gravity |
| `addBoxes(world, boxes, { friction, restitution })` | Scenery: 1 to 2048 `{ pos, size, rot }` boxes merged into **one** static body (`size` = half sizes). Returns the id |
| `addMesh(world, { vertices, indices }, opts)` | A static triangle mesh (terrain, buildings): flat lists `x, y, z, ...` and `a, b, c, ...`. Up to 200,000 vertices and triangles. From 12.1.0 alpha 28 the call returns at once and the mesh is built on a second thread; the first `step` or `raycast` (or any call that uses the mesh's id) waits for it, so the world is the same. Bad input is still refused at once |
| `addBody(world, opts)` | `shape` `"box"` (`size = {hx, hy, hz}`), `"sphere"` (`{r}`), `"capsule"` or `"cylinder"` (`{halfHeight, r}`); `motion` `"dynamic"` (default), `"static"` or `"kinematic"`; `pos`, `rot`, `mass`, `friction`, `restitution`, `linearDamping`, `angularDamping`, `gravityFactor`, `sensor` (a trigger zone: reports contacts, does not push); `bind` |
| `addCharacter(world, opts)` | A walking character (slopes, stairs, moving ground): `pos` (its feet), `radius`, `height`, `maxSlope` (degrees, 50), `stepHeight` (0.4), `bind` |
| `move(world, id, vx, vz, jump)`, `state(world, id)` | Drive a character; `state` returns `{ pos, velocity, onGround, tooSteep }` |
| `teleport`, `setVelocity`, `velocity`, `impulse` | `(world, id, [x, y, z])`; `velocity` reads it back |
| `kinematic(world, id, pos, rot, dt)` | Move a door, lift or platform to a pose over `dt` seconds; it pushes what it meets |
| `step(world, dt)` | Advance the world. Returns the number of fixed steps made. A long frame never spirals: at most 5 steps per call. From 12.1.0 alpha 29, while a mesh from `addMesh` is still being built it makes no step and returns 0 (the time is not saved up); `raycast` and calls that use the mesh's id still wait for it |
| `pose(world, id)` | `{ pos, rot }` of any body |
| `poses(world, ids)` | Many bodies in one call: one flat list, 7 numbers per id in the order asked: `x, y, z, rx, ry, rz, found` (1 or 0) |
| `raycast(world, origin, direction, maxDistance)` | The first hit: `{ id, distance, normal, point }`, or `nil`. A zero direction is refused |
| `contacts(world)` | Contacts that began since the last call: `{ { a, b, point }, ... }` (up to 256 kept) |
| `remove(world, id)`, `stats(world)` | Remove a body; `{ bodies, characters, active }` |

**`bind = { layer, object, offset, rotate }`** ties a body to an object of the 3D scene of a `gl` layer (`layer` is the layer's `id`, `object` the object's `id`). After each `step` the keyboard sends **one** `kb.scene` patch per layer with every bound object's new position and rotation, so a hundred bound crates cost one patch, not a hundred calls. `offset` `[x, y, z]` moves the object relative to the body (a character's body position is its feet), `rotate = false` keeps the object upright. Up to 512 bindings per world.

Keep the body count low: put trees, rocks and walls into one `addBoxes` call (or one `addMesh`), and give `addBody` only to things that move. Bodies that stop moving go to sleep and cost almost nothing until something hits them. All of a mod's worlds are released when the mod stops.

### Installing and updating from a link
In the plugin settings, **Install from a link** takes an https address of a plugin file (`.js`, `.json` or a `.zip` with media). A GitHub page
address (`github.com/user/repo/blob/main/x.js`) is turned into the raw file address for you. The app downloads the file, reads its `id` and
`version`, and installs it. If a plugin with the same `id` is already installed, it is replaced only when the link has a **newer version**
(`1.10` is newer than `1.9`). The link is remembered, and **Check linked plugins for updates** looks at every remembered link and installs the
newer versions. Only install plugins from sources you trust: a plugin runs code in your keyboard.

### Key tilt and labels

`kb.keyEffects({ selector: style })` sets how the keys look, `kb.keyEffects(null)` removes it. A selector is a label (`a`, `space`, `enter`),
`letter`, `func` or `*`; the most specific one wins. It is fine to call it every frame.
`kb.keyboardEffect(style)` tilts the whole keyboard, `null` removes it.

| Field | Description |
|---|---|
| `rotationX`, `rotationY`, `rotationZ` | Rotation in degrees; X and Y up to ±80 |
| `scale`, `x`, `y`, `alpha` | Scale, shift in dp, transparency |
| `camera` | Camera distance: smaller means stronger perspective (default 8) |
| `labelAlpha`, `labelBlur`, `labelX`, `labelY`, `labelScale` | The label only (letters, not icons). `labelBlur` needs Android 12+, the rest works everywhere |

```js
// parallax: the grid tilts after the phone (needs "sensors")
kb.on("tilt", function (t) { kb.keyboardEffect({ rotationY: t.x * 12, rotationX: -t.y * 12, camera: 20 }); });
// a letter "evaporating" after a press: labelAlpha, labelBlur and labelY change smoothly in the frame event
```

Keys are pressed where they are drawn; with a strong tilt of the whole keyboard this is noticeable.

### Sensors, microphone, app

| Function | Description |
|---|---|
| `kb.tilt()` | `{ x, y, z }`. *sensors* |
| `kb.audio.start()` / `stop()` / `level()` | Turn the sound on and off (`start` returns `false` if the keyboard has no microphone access) / volume 0..1. *microphone* |
| `kb.appInfo()` | `{ package, name, color }` of the current app. *app_info* |

Typing speed is counted in a plain script: measure the time between `press` events.

## Data, network, timers

| Function | Description |
|---|---|
| `kb.storage.get(key, def)` / `set(key, value)` / `remove(key)` / `keys()` / `clear()` | The mod's storage (JSON, survives a restart) |
| `kb.asset(path)` | A file from the .zip: an image → a `data:` URI, anything else → text. A big file can be read this way only up to 16 MB; larger ones are for `kb.playAudio` |
| `kb.http({ url, method, headers, body }, function (err, res) {})` | `https://` only; `res = { status, ok, text, json }`. *network* |
| `kb.translate(text, to, function (err, result) {})` | Translation with automatic language detection. *network* |
| `setTimeout`, `setInterval`, `clearTimeout`, `clearInterval` | Timers (up to 64 at the same time). `setInterval` waits at least 50 ms and starts the wait again after each run, so it gives about 18 calls a second at best; for animation and for scene updates at 30 or 60 a second use `kb.on("frame", function (dt) {})` and count the milliseconds yourself |
| `console.log`, `kb.log` | Write to the mod's log |
| `kb.http({ …, responseType: "base64" }, cb)` | The response as a file: `res.base64` (up to 10 MB) — for example, an image for `kb.commitImage` |
| `kb.files.write(name, text)` / `append` / `read(name)` / `writeBase64` / `readBase64` / `exists` / `delete` / `list()` | The mod's files: its own folder, names `A-Z a-z 0-9 . _ -`, up to 32 MB in total |

`kb.http` is limited to 60 requests per minute.

## Promises

The sandbox has `Promise` and `.then()`; `async`/`await` and default parameters are not supported by the engine. Ready-made wrappers:

| Function | What it returns |
|---|---|
| `kb.fetch(url, { method, headers, body, responseType })` | A promise with the `kb.http` response (*network*) |
| `kb.ask(prompt, text)` | A promise with the AI answer (*ai*) |
| `kb.translateAsync(text, to)` | A promise with the translation (*network*) |
| `kb.input({ title, hint, value })` | A promise with the entered text (`null` — closed) |
| `kb.sleep(ms)` | A promise that resolves after ms |

```js
kb.fetch("https://api.github.com/zen").then(function (r) { kb.commit(r.text); }, function (e) { kb.toast(e.message); });
```

## Mods in Lua

A mod can be written in Lua 5.5 instead of JavaScript (Lua 5.4 before 12.1.0 alpha 4). Save it as a `.lua` file and start it with the manifest in a Lua long comment:

```lua
--[=[ @plugin
{ "id": "my.lua.mod", "name": "My Lua mod", "permissions": ["read_text"] }
]=]
kb.on("word", function(e) kb.toast("a word was typed") end)
```

The comment is the same plugin JSON as in a `.js` mod and the engine is set by the comment itself. Inside a `.zip` use `"scriptEngine": "lua"` and `"main": "main.lua"`.
The example `hello.lua` is in `app/src/main/assets/examples/`.

The `kb.*` functions, events, permissions and time limits are the same as for JavaScript mods. What is different:

- **Tables** are both objects and lists. A table with keys `1..n` and nothing else becomes a list, any other table an object (an empty table is a list). Lists start at 1.
- **`nil`** is both `null` and `undefined`. Callbacks are plain functions: `kb.on("word", function(e) ... end)`.
- **No promises.** `kb.fetch`, `kb.ask`, `kb.translateAsync`, `kb.input` and `kb.sleep` exist only for JavaScript (`kb.saves` has worked in Lua too since beta 76). Use the callback forms: `kb.http(opts, function(err, res) ... end)`, `kb.ai`, `kb.translate`, `kb.prompt`, `setTimeout`.
- **`kb.json.encode(value)` and `kb.json.decode(text)`** for JSON (`decode` is parsed in C since 12.1.0 alpha 21, with the same results as the Lua parser before; always on since 12.1.0 beta 29). `kb.storage.get(key, fallback)` and `kb.storage.set(key, value)` keep Lua values.
- **`print(...)`** and `console.log(...)` write to the Script log.
- **Lua 5.5 differences from 5.4:** decimal numbers print with all the digits needed to read them back (`0.1 + 0.2` prints `0.30000000000000004`; use `string.format("%.1f", x)` or `math.floor` for text on screen, whole numbers print as before). A `for` loop variable is read only (copy it to a local before changing it). `global` is a keyword for declarations and still works as a variable name.
- **`require("lib.maze")`** (or `require("lib/maze.lua")`) loads another `.lua` file from the mod's `.zip`; the result is cached.
- **Long scripts.** A `local` stays in its own file, so a module returns a table with what it shares. From 1500 lines the Studio and the MCP write tools suggest splitting, and from 5000 they warn. Nothing is blocked. JavaScript mods use `kb.require("./name")`.
- **Sandbox.** The standard libraries `base`, `coroutine`, `table`, `string`, `utf8` and `math` are there. `io`, `os`, `debug`, `package`, `dofile`, `loadfile`, `collectgarbage` and `string.dump` are removed, and `load` reads text only. A script gets 256 MB of memory (64 MB before 11.2.44; check `kb.supports("bigScript")`), and a script that runs past its time limit is stopped even if it wraps the loop in `pcall`.
- Lua mods are not covered by the `tools/plugin-test` check (it runs JavaScript in Node).

### Vector, quaternion and matrix helpers (Lua, 12.1.0 alpha 21)

Check with `kb.supports("luaMath")` (and `kb.supports("luaNativeJson")` for the C JSON parser, true while its switch is on). These functions work on plain tables of numbers and are written in C. They exist only for Lua mods.

- A vector is `{ x, y, z }`, a quaternion is `{ x, y, z, w }` (a unit quaternion for rotation), a matrix is 16 numbers in column-major order, like OpenGL: `m[1]` to `m[4]` is the first column and the translation is `m[13]`, `m[14]`, `m[15]`.
- A table with more numbers than needed is read from the start (the rest is ignored). A table with too few numbers, or a value that is not a number (a numeric string does not count), raises an error such as `bad argument #1 to 'add' (a table of 3 numbers expected)`.
- Every function that returns a table takes an optional last argument `out`. When you pass a table, the result is written into it and that table is returned, so a frame loop can reuse its tables and make no garbage. `out` may be one of the inputs. Without it, a new table is made.

| Function | Description |
|---|---|
| `kb.vec3.add(a, b [, out])`, `sub(a, b [, out])` | `a + b`, `a - b` |
| `kb.vec3.scale(a, s [, out])` | `a * s` |
| `kb.vec3.dot(a, b)`, `length(a)`, `distance(a, b)` | numbers |
| `kb.vec3.cross(a, b [, out])` | cross product |
| `kb.vec3.normalize(a [, out])` | unit length; a zero vector stays zero |
| `kb.vec3.lerp(a, b, t [, out])` | `a + (b - a) * t` |
| `kb.quat.identity([out])` | `{ 0, 0, 0, 1 }` |
| `kb.quat.fromAxisAngle(axis, radians [, out])` | the axis is normalised; a zero axis gives the identity |
| `kb.quat.multiply(a, b [, out])` | `a * b`: `b` is applied first |
| `kb.quat.conjugate(q [, out])`, `normalize(q [, out])` | the opposite rotation of a unit quaternion; unit length (zero gives the identity) |
| `kb.quat.slerp(a, b, t [, out])` | the short way round, unit length |
| `kb.quat.rotate(q, v [, out])` | the vector turned by a unit quaternion |
| `kb.mat4.identity([out])` | the identity matrix |
| `kb.mat4.multiply(a, b [, out])` | `a * b`: `b` is applied first, so `multiply(parent, child)` gives the child in the parent's space |
| `kb.mat4.fromTRS(position, quaternion, scale [, out])` | translation × rotation × scale |
| `kb.mat4.transpose(m [, out])` | transposed |
| `kb.mat4.invert(m [, out])` | the inverse, or `nil` when the matrix has none |
| `kb.mat4.transformPoint(m, v [, out])` | the point with translation, divided by w when w is not 0 or 1 |
| `kb.mat4.transformDirection(m, v [, out])` | the vector without translation |
| `kb.mat4.perspective(fovY, aspect, near, far [, out])` | OpenGL clip space (depth -1 to 1); `fovY` in radians; raises an error when `fovY` is not between 0 and π, `aspect` is 0 or `near` equals `far` |
| `kb.mat4.lookAt(eye, center, up [, out])` | the view matrix of a camera at `eye` looking at `center` |

```lua
local q = kb.quat.fromAxisAngle({ 0, 1, 0 }, math.rad(90))
local world = kb.mat4.fromTRS({ 2, 0, 5 }, q, { 1, 1, 1 })
local p = kb.mat4.transformPoint(world, { 0, 0, 1 })   -- { 3, 0, 5 }
```


### Long jobs in pieces (Lua `kb.slice`, 12.1.0 beta 20)

A Lua call runs on the keyboard's main thread. While a long loop runs, nothing on the screen moves and no key reacts: a world load of 300 ms is 18 dropped frames. `kb.slice` runs a long job in short pieces, so the keyboard draws a frame between them. Check with `kb.supports("luaSlice")`. They exist only for Lua mods.

```lua
local job = kb.slice(function()
  for i = 1, #tiles do
    sendTile(tiles[i])
    kb.pause()          -- stops here only when this piece has used its time
  end
end, {
  budget = 6,           -- milliseconds of work in one piece
  every = 12,           -- milliseconds between the end of one piece and the start of the next
  onDone = function() print("loaded") end,
  onError = function(message) print(message) end,
})
```

| Function | Description |
|---|---|
| `kb.clock()` | the phone's monotonic clock in milliseconds, as a number with a fraction. Two calls give a time span. It does not touch Java, so it is cheap enough to call in a loop |
| `kb.slice(fn [, options])` | runs `fn` in pieces and returns a handle. The first piece starts in a timer tick, not inside this call. `options`: `budget` (1 to 40, default 6), `every` (0 to 5000, default 12), `onDone()`, `onError(message)` and `onTick(number of pieces so far)` |
| `kb.pause()` | inside a job: stops the job here if the piece has used its time, and goes on in the next piece. Does nothing when time is left, or outside a job |
| `kb.over()` | `true` when the running piece has used its time (`false` outside a job). For a loop that wants to stop by itself |
| `kb.budgetLeft()` | milliseconds left in the running piece, `0` when it is used up, `nil` outside a job |
| `handle.cancel()` | stops the job. It can be called from inside the job |
| `handle.status()` | `"running"`, `"done"`, `"failed"` or `"cancelled"` |
| `handle.stats()` | `{ ticks = pieces so far, spentMs = total work, worstMs = the longest piece }` |

- A piece can go over its budget by the length of one step of your loop, so keep the work between two `kb.pause()` calls small. `worstMs` shows how far over it went.
- Without `onError`, an error in the job is raised from the timer, and shows in the Script log like any other error.
- Do not call `kb.pause()` inside a `table.sort` or `string.gsub` callback, or inside a coroutine of your own: Lua cannot stop there, and the job fails with an error.
- A smaller `budget` keeps the screen smoother and makes the job take longer. 6 ms of a 16 ms frame leaves room for the keyboard to draw; raise it only while the player cannot see the screen move.

### Noise (Lua `kb.noise` and `kb.noiseGrid` for every mod, 12.1.0 alpha 27)

Terrain, clouds and textures made from value noise cost most of their time in the noise itself. The keyboard has the usual noise in native code, with the same arithmetic in the same order as the Lua code below, so it gives the very same numbers (bit for bit): a world made with it looks exactly like the one made with the script. Both can be switched off together in Diagnostics → Performance → "Native noise functions" (on by default).

- **Lua, one value a call:** `kb.supports("luaNoise")` is true on a Lua keyboard with the switch on, and then `kb.noise` exists.
- **Every mod, a whole grid in one call:** `kb.supports("noiseGrid")` is true while the switch is on. A QuickJS mod should use this one: a call from QuickJS into the keyboard costs more than the noise of one point, so one call a value would be slower than doing the math in JavaScript.
- **Terrain-grade noise (OpenSimplex2, Cellular, Perlin, fractals, domain warp):** `kb.fnl`, 12.2.0 beta 74, `kb.supports("fnl")`; it makes other numbers than `kb.noise`. The manual is the section **Terrain noise** of POCKETLIGHT.md.

| Function | Description |
|---|---|
| `kb.noise.hash(ix, iz)` | an integer lattice point to a number from 0 up to (not including) 1. Both arguments must be whole numbers |
| `kb.noise.value(x, z)` | value noise: the hashes of the four corners of the cell, blended smoothly. 0 to 1 |
| `kb.noise.fbm(x, z, octaves [, lacunarity, gain, offsetX, offsetZ])` | fractal noise: `octaves` (1 to 32) layers of `value`, each `lacunarity` times finer and `gain` times weaker. Defaults 2, 0.5, 17.3, 9.1. Layer `i` looks at `(x * f + i * offsetX, z * f + i * offsetZ)` |
| `kb.noise.ridged(x, z, octaves [, lacunarity, gain, offsetX, offsetZ])` | the same with sharp ridges (`1 - abs(2 * value - 1)`, squared). Defaults 2, 0.5, 31.7, -13.9 |
| `kb.noiseGrid(options)` | a list of `nx * nz` numbers, row by row with x running fastest. The point of cell `(i, j)` is `(x + i * dx, z + j * dz)` (`i` and `j` count from 0) |

`kb.noiseGrid` options: `kind` (`"fbm"` by default, `"value"` or `"ridged"`), `x`, `z` (0), `dx`, `dz` (1), `nx`, `nz` (whole numbers, required, at most 65536 values together), and for `fbm` and `ridged` `octaves` (4), `lacunarity`, `gain`, `offsetX`, `offsetZ` as in the table. A wrong value raises an error. A coordinate that is NaN, infinite or larger than about 4e18 raises "noise coordinate out of range".

The Lua code that `kb.noise` matches (for keyboards without it, and as the reference):

```lua
local floor, abs = math.floor, math.abs
local function ihash(x, z)
  local h = (x * 374761393 + z * 668265263) & 0xFFFFFFFF
  h = ((h ~ (h >> 13)) * 1274126177) & 0xFFFFFFFF
  h = h ~ (h >> 16)
  return h / 4294967296.0
end
local function vnoise(x, z)
  local xi, zi = floor(x), floor(z)
  local xf, zf = x - xi, z - zi
  local u, v = xf * xf * (3 - 2 * xf), zf * zf * (3 - 2 * zf)
  local a, b = ihash(xi, zi), ihash(xi + 1, zi)
  local c, d = ihash(xi, zi + 1), ihash(xi + 1, zi + 1)
  return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v
end
local function fbm(x, z, oct)            -- kb.noise.fbm(x, z, oct)
  local s, a, f, n = 0, 0.5, 1, 0
  for i = 0, oct - 1 do
    s = s + a * vnoise(x * f + i * 17.3, z * f + i * 9.1)
    n = n + a; a = a * 0.5; f = f * 2.0
  end
  return s / n
end
```

```lua
-- use the native one when there is one, keep the script's own as the fallback
if kb.supports("luaNoise") then
  fbm = function(x, z, oct) return kb.noise.fbm(x, z, oct, 2.0, 0.5, 17.3, 9.1) end
end

-- any mod: a 64 x 64 height map in one call
local heights = kb.noiseGrid({ kind = "fbm", x = 0, z = 0, dx = 0.05, dz = 0.05, nx = 64, nz = 64, octaves = 5 })
```

The examples `bench_lua_noise.lua` and `bench_noise_grid.js` time the script's own noise against the native one on your phone.

## Sound, vibration, voice

| Function | Description |
|---|---|
| `kb.tone(hz, ms, { volume, wave })` | A synthesized sound; `wave`: `sine`, `square`, `saw`, `triangle`, `noise` |
| `kb.playAudio(src, { volume, loop })` / `kb.stopAudio(id)` | A sound from `data:audio/…` (up to 8 MB) or a file of the .zip (a big file plays straight from disk, so music is limited only by the 256 MB of the archive); up to 8 sounds at once; without `id` — stop all |
| `kb.playAudio(src, { pos, doppler, refDistance, rolloff, maxDistance })` / `kb.setAudio(id, { pos })` / `kb.audioListener({ x, y, z, yaw })` | Positional sound (12.1.0 beta 75, `kb.supports("positionalAudio")`). Call `kb.audioListener` once per frame with the camera (`yaw` in degrees, 0 faces -Z, a positive yaw turns left, the same as the scene camera). Give a sound a place with `pos = { x, y, z }` (or a list of three numbers) and move it with `kb.setAudio(id, { pos = … })`; `pos = false` takes it out of the world. The engine sets pan, volume and pitch from the distance and direction. `doppler` is the strength of the pitch shift (0 off, 1 real physics, up to 4); `refDistance` (default 1) is the distance up to which the sound is at full volume and `rolloff` (default 1) how fast it fades after that. A sound is silent beyond `maxDistance` (default 20), so raise it on a big map. One unit is one metre for the doppler effect. The log shows `audio: listener at …` once and `audio: sound N at …` for the first three positional sounds |
| `kb.saves.save(slot, data, title)` / `load(slot, fallback)` / `has` / `remove` / `list()` | Save data (JavaScript, and Lua since 12.1.0 beta 76, `kb.supports("saveData")`): named slots that keep any JSON-friendly value up to about 256 KB. `list()` gives `{ slot, title, at, bytes }`, newest first. A name is 1 to 40 letters, digits, space, `.` `_` `-`, a plugin has at most 100 slots and boards. The data lives in a separate file that Android's backup includes. `kb.storage` stays the simple key-value store for settings |
| `kb.saves.highScore(board, score, { name, max, lower })` / `highScores(board)` / `clearHighScores(board)` / `boards()` | High-score boards. `highScore` returns the place (1 to `max`, default 10, at most 100) or 0 when the score did not make the list. `lower = true` when a low score wins (lap times). Entries are `{ score, name, at }` |
| `kb.saves.exportText()` / `importText(text, { overwrite })` / `share()` / `copy()` | A text with every slot and board, to keep anywhere. `importText` keeps the newer save of a slot by default (`overwrite = "newer"`, or `true`, or `false`) and merges high scores. `share` needs the `launch` permission and `copy` needs `clipboard`. The same text works between a JavaScript and a Lua plugin |
| `kb.nav.load(path, unit)`, `kb.nav.rebake(nav, x, z, radius)`, `kb.nav.points(path)` | 12.3.0 beta 43, `kb.supports("navBake")`. Loads a navmesh baked on the Studio Nav page, rebuilds the tiles around a dug hole, and reads the drawn waypoints. In Lua `kb.path.load(path)` turns them into a graph. See POCKETLIGHT.md |
| `kb.path.grid({ width, height, cell, x, z, diagonal })` and `kb.path.graph()` | Pathfinding (Lua only, 12.1.0 beta 76, `kb.supports("pathfinding")`). A* on a grid or on waypoints, no navmesh. A grid is up to 512 x 512 cells (the corner is `x`, `z`, world units). `grid:block(x, z)`, `grid:blockRect(x1, z1, x2, z2)`, `grid:cost(x, z, 1..100)`, `grid:fill(function(cx, cz, x, z) return true end)`, `grid:free()`. `grid:find(sx, sz, ex, ez, { smooth, radius, maxNodes })` gives `{ {x, z}, ... }` with `.length`, `.expanded` and `.ms`, or `nil` and `"start blocked"`, `"goal blocked"`, `"start outside"`, `"goal outside"`, `"no path"` or `"limit"`. The path starts at your start and ends at your goal; `smooth` (default true) keeps only the corners. A start or goal on a blocked cell moves to the nearest free cell within `radius` (default 2). A graph: `graph:node(x, y, z)` returns a number, `graph:link(a, b, factor)` links both ways (a factor above 1 makes the way look longer), `graph:unlink`, `graph:nearest(x, y, z)`, `graph:pos(id)`, `graph:find(a, b)` gives `{ {id, x, y, z}, ... }` with `.length`. At most 8 grids and 8 graphs at once. Every search stops at `maxNodes` (default 20000). The log shows the first three searches, the first five failures and slow searches |
| `kb.sound(name, volume)` | A system key sound: `standard`, `space`, `delete`, `enter`, `click` |
| `kb.haptic(kind)` / `kb.haptic([ms, ms, …])` | Vibration: `tick`, `click`, `heavy`, `double` or your own pattern (pause, vibration, pause…; up to 6 s) |
| `kb.speak(text, { lang, rate, pitch })` / `kb.stopSpeaking()` | Read aloud with the system speech synthesizer |

## AI, links, apps

| Function | Description |
|---|---|
| `kb.ai({ prompt, text }, function (err, result) {})` | A request to the AI configured by the user (Gemini, Claude, OpenAI, Groq); up to 10 per minute. *ai* |
| `kb.openUrl(url)` | Open `https:`, `http:`, `mailto:`, `tel:`, `sms:`, `geo:`, `market:`, `tg:`, `whatsapp:`. *launch* |
| `kb.share(text)` | The "Share" sheet. *launch* |
| `kb.launchApp(package)` | Launch an app by its package name. *launch* |

## Dictionary, emoji, device, other mods

| Function | Description |
|---|---|
| `kb.dictionary.predict(word, previous, lang)` | The keyboard's suggestions for a word |
| `kb.dictionary.correct(word, lang)` | The autocorrection of a word, or `null` |
| `kb.dictionary.learn(word, lang)` / `forget(word, lang)` | Learn / forget a word |
| `kb.dictionary.nextLetters(prefix, lang)` | Likely next letters: `{ "a": 0.3, … }` |
| `kb.emoji.search(query, limit)` / `kb.emoji.recent()` | Emoji search (`[{ emoji, name }]`) / recent emoji |
| `kb.device()` | `{ sdk, android, manufacturer, model, dark, landscape, screenWidth, screenHeight, locale, battery, charging, powerSave, appVersion, time, timezone }` |
| `kb.mods()` | The enabled mods: `[{ id, name, version }]` |
| `kb.broadcast(name, data)` | A message to other mods (the `message` event) |
| `kb.util.sha256(text)` / `sha1` / `md5` | A hash as a hex string |
| `kb.util.base64Encode` / `base64Decode` / `urlEncode` / `urlDecode` / `uuid()` / `now()` | Useful helpers |
| `kb.util.formatDate(ms, "dd.MM.yyyy HH:mm")` | A date in your own format |
| `kb.util.transform(name, text, { prefix, suffix, pattern, replacement })` | Any transform from `transform`: `upper`, `translit`, `layout_swap`, `calc`, `bold`… |
| `atob` / `btoa` | Base64, as in a browser |

## Mod settings


```json
"config": [
  { "id": "greeting", "title": "Greeting", "type": "text", "default": "Hello" },
  { "id": "loud", "title": "With sound", "type": "toggle", "default": true },
  { "id": "speed", "title": "Speed", "type": "slider", "min": 1, "max": 10, "step": 1, "default": 5 },
  { "id": "style", "title": "Style", "type": "choice", "default": "cat",
    "choices": [{ "id": "cat", "title": "Cat" }, { "id": "dog", "title": "Dog" }],
    "description": "Who runs over the keys" }
]
```

The settings are shown in the mod's card (**Settings → Plugins and mods**). Up to 300 items in total. In the script use `kb.config("loud")`,
`kb.config()` (all at once), `kb.setConfig("loud", false)`, `kb.setConfigs({ loud: false, speed: 3 })`; a change arrives
as an `option` event. The card immediately shows values set from the script. A value is converted to the type of the setting: `1` in
a toggle means "on". Setting the same value again produces no event.

| `type` | What it is |
|---|---|
| `toggle`, `slider`, `choice`, `text` | A switch, a slider, a choice, a line of text |
| `textarea` | A multi-line field, for example for pasting a preset: up to 256 KB, optional `hint` |
| `color` | A `#RRGGBB` color with a swatch |
| `image` | A picture the user chooses from the gallery (see **Pictures chosen by the user** below). The value is a short text for `textures`, not a file name |
| `preset` | A button: sets all the settings from `values` at once. Works even if the mod is not running yet |
| `button` | A button: the mod receives an `option` event with its `id` |
| `info` | Plain text (`title`) |
| `tab` | A new tab: everything after it goes into it, no `id` needed |
| `section` | A collapsible section: `collapsed: true` — collapsed at first, no `id` needed |

Any setting can have `showIf`: show it only if another one is on (`"fire"`), off (`"!fire"`) or equal to
a value (`"style=cat"`).

```json
"config": [
  { "type": "tab", "title": "Fire" },
  { "id": "fire", "title": "Fire", "type": "toggle" },
  { "type": "section", "title": "Fine tuning", "collapsed": true },
  { "id": "heat", "title": "Heat", "type": "slider", "min": 0, "max": 10, "default": 5, "showIf": "fire" },
  { "type": "tab", "title": "Presets" },
  { "id": "dev", "type": "preset", "title": "Developer", "values": { "fire": true, "heat": 10 } },
  { "id": "import", "title": "Paste a preset", "type": "textarea", "hint": "{ \"fire\": true }" }
]
```

For the `import` field to work as a preset, parse the text in the mod:
`kb.on("option", function (e) { if (e.id === "import") kb.setConfigs(JSON.parse(e.value)); });`

The API version is `kb.apiVersion` (currently 4).

## Icons

Everywhere there is an `icon` (a plugin, an action, a button, a panel, an element) you can use:
- an emoji or a short text: `"🚀"`, `"Aa"`;
- `"@name"` — a built-in icon: `@layout_swap`, `@globe`, `@backspace`, `@enter`, `@shift`, `@grid`, `@translate`, `@search`,
  `@star`, `@heart`, `@settings`, `@mic`, `@clipboard`, `@copy`, `@cut`, `@undo`, `@redo`, `@calc`, `@text`, `@code`, `@link`,
  `@time`, `@date`, `@music`, `@image`, `@bolt`, `@magic`, `@note`, `@list`, `@check`, `@close`, `@refresh`, `@send`, `@case`,
  `@select_all`, `@lock`, `@emoji`, `@gif`, `@games`, `@dice`, `@palette`, `@extension`, `@keyboard`, `@language`, `@add`,
  `@delete`, `@edit`, `@share`, `@home`, `@person`, `@mail`;
- an image `"data:image/png;base64,…"` (add `#tint` at the end to recolor it with the theme color).

Since 12.2.0 beta 64 the app draws its own icons in the Expressive style (Settings → Toolbar, emoji & icons → Icon look). These `@names` follow that
look: `@translate`, `@search`, `@mic`, `@clipboard`, `@emoji`, `@gif`, `@settings`, `@heart`, `@send`, `@check`, `@edit`, `@magic`, `@language`,
`@extension`, and `@helmet` (new). With the look switched off, or for any other `@name`, the Material icon is used as before.

## icons: replacing keyboard icons

```json
"icons": { "mic": "🎙️", "globe": "🌍", "backspace": "icons/back.png", "emoji_cat_0": "🙂" }
```

Slots: `menu`, `back`, `mic`, `plugins`, `translate`, `gif`, `clipboard`, `emoji`, `one_handed`, `incognito`, `settings`,
`hide`, `layout_swap`, `globe`, `emoji_key`, `shift`, `caps`, `backspace`, `enter`, `go`, `send`, `search`, `done`,
`emoji_recent`, `emoji_cat_0` … `emoji_cat_6`. The value is an emoji/text, `data:image/…` or a path to an image in the .zip.
Icons chosen by the user in **Settings → Icons and emoji** take priority over icons from plugins.

## languages: your own language

```json
"languages": [{
  "id": "cv", "name": "Чӑвашла", "title": "Chuvash", "label": "CV", "locale": "cv-RU",
  "rows": ["йцукенгшщзхӑ", "фывапролджэӗ", "ячсмитьбюҫӳ"],
  "variants": { "е": ["ё", "ӗ"] }
}]
```

Shift and ⌫ are added to the last row automatically. Optional fields: `shift` (`{ "क": "ख" }` — what the key types with Shift
for scripts without capital letters), `dictionary` (the code of a FrequencyWords frequency dictionary, if there is one), `rtl`, `autoCorrect`.
The language appears in **Settings → Languages and dictionaries**.

## dictionary: words for suggestions

```json
"dictionary": { "en": ["cringe", "imho", "lol"] }
```

Words from a plugin dictionary are not changed by autocorrect and appear in the suggestions.

## actions: buttons on the plugins panel (up to 64)

Common action fields: `title` (required), `icon`, `type`, `pinned`.
`"pinned": true` puts the button right on the keyboard toolbar (next to 🧩).

### `insert`: insert text from a template

```json
{ "title": "Signature", "type": "insert", "text": "Best regards,{newline}John" }
```

### `transform`: transform text

What gets transformed is set by `scope`:
- `auto` (default): the selection, or, if there is none, the last word before the cursor;
- `word`: the last word;
- `text`: the whole text of the field;
- `selection`: the selection only.

| `transform` | What it does |
|---|---|
| `upper` / `lower` | UPPER / lower case |
| `title` / `sentence` | Every Word / As in a sentence |
| `reverse` | Backwards |
| `mock` | sArCaSm |
| `wrap` | Wrap: fields `prefix`, `suffix` |
| `regex` | Replace: fields `pattern`, `replacement` (groups `$1`) |
| `trim` | Remove extra spaces |
| `sort_lines` / `unique_lines` | Sort lines / remove duplicates |
| `base64_encode` / `base64_decode` | Base64 |
| `url_encode` / `url_decode` | URL encoding |
| `translit` | Cyrillic → Latin |
| `layout_swap` | Fix the keyboard layout: `ghbdtn` → `привет` |
| `strike` | S̶t̶r̶i̶k̶e̶ ̶t̶h̶r̶o̶u̶g̶h̶ |
| `spaced` | s p a c e d |
| `calc` | `2+2*3` → `2+2*3 = 8` (`+ - * / ^ %`, parentheses, `×` `÷`, comma) |
| `camel` / `snake` / `kebab` | `my new file` → `myNewFile` / `my_new_file` / `my-new-file` |
| `bold` / `italic` | 𝗕𝗼𝗹𝗱 / 𝘐𝘵𝘢𝘭𝘪𝘤 — Latin letters and digits only (Unicode characters) |
| `superscript` | `x2` → `x²` (digits, `+ - = ( ) n i`) |

### `key`: a system key or command

`tab`, `enter`, `left`, `right`, `up`, `down`, `home`, `end`, `select_all`, `copy`, `cut`, `paste`,
`undo`, `redo`, `delete_word`, `escape`.

```json
{ "title": "Select all", "type": "key", "key": "select_all" }
```

### `http`: a request to your own server

Requires `"permissions": ["network"]`. Only `https://` addresses are allowed. When such a plugin is installed,
the keyboard warns that it sends text to the network. A request is sent only when the button is pressed.

| Field | Description |
|---|---|
| `url` | The address template; substitutions in it are URL-encoded |
| `method` | `GET` (default) or `POST` |
| `body` | The body for `POST` (a template) |
| `headers` | An object of headers (values are templates) |
| `jsonPath` | The path to the answer in the JSON: `data.0.text`. Empty — the whole response as text |
| `output` | `replace` (replace the source text, default) or `insert` |
| `scope` | The same as for `transform` |

```json
{
  "title": "To emoji", "type": "http",
  "url": "https://example.com/api/emojify?q={text}",
  "jsonPath": "result"
}
```

## Templates

They work in `insert`, `shortcuts`, `url`, `body` and `headers`:

| Substitution | Value |
|---|---|
| `{date}`, `{time}`, `{datetime}` | The current date and time |
| `{date:yyyy-MM-dd}` | A date in your own format (`SimpleDateFormat`) |
| `{text}` / `{selection}` | The selected text (in `http` — the source text according to `scope`) |
| `{clipboard}` | The last copied text |
| `{random:yes\|no\|maybe}` | A random option |
| `{uuid}` | A random UUID |
| `{newline}` | A line break |

## shortcuts: autoreplace on space (up to 500)

```json
"shortcuts": { "ty": "thank you", ":date": "{date}", "<3": "❤️" }
```

The case of the trigger does not matter. A shortcut made only of letters also appears in the suggestion bar while you type it.

## symbols: symbol sets (up to 20 sets of 2000 items)

```json
"symbols": [
  { "title": "Kaomoji", "icon": "ツ", "items": ["(◕‿◕)", "¯\\_(ツ)_/¯"] }
]
```

Each set opens as a separate tab on the plugins panel.

## theme: a theme

It is applied by the "Apply look" button in the plugin card and written into the settings.

```json
"theme": {
  "seed": "#FF7A3D",
  "mode": "DARK",
  "shape": "FLOWER_6",
  "keyOpacity": 0.9,
  "colors": {
    "background": "#1A1110", "key": "#2B1F1C", "keyText": "#FFE9E2",
    "func": "#3B2A25", "funcText": "#FFDBCF", "accent": "#FF7A3D", "accentText": "#2B1100"
  }
}
```

- `mode`: `SYSTEM`, `LIGHT`, `DARK` or `AMOLED`.
- `shape`: `COOKIE_12`, `WAVY_8`, `FLOWER_6`, `CLOVER_4`, `CIRCLE` or any Material 3 shape: `SQUARE`, `SLANTED`, `ARCH`, `SEMICIRCLE`, `OVAL`, `PILL`, `TRIANGLE`, `ARROW`, `FAN`, `DIAMOND`, `CLAMSHELL`, `PENTAGON`, `GEM`, `VERY_SUNNY`, `COOKIE_4`, `COOKIE_6`, `COOKIE_7`, `COOKIE_9`, `CLOVER_8`, `BURST`, `SOFT_BURST`, `BOOM`, `SOFT_BOOM`, `PUFFY`, `PUFFY_DIAMOND`, `GHOSTISH`, `PIXEL_CIRCLE`, `PIXEL_TRIANGLE`, `BUN`, `HEART`.
- Colors are written as `#RRGGBB` or `#AARRGGBB`. If a color is not given, it is taken from the theme.

The button in the plugin card is called **"Apply look"**: it applies `theme` and `settings` and turns on `skin`
with a single tap. "Remove look" returns the normal Material 3 Expressive look.

## skin: how to draw every key

`skin` does not touch the settings — it draws the keyboard on top of them while it is on. Only one skin is active at a time.

```json
"skin": {
  "keyboard": {
    "background": { "colors": ["#1B1F4B", "#3A1C71"], "angle": 120 },
    "orbs": [ { "color": "#FF5F9E", "x": 0.15, "y": 0.4, "r": 0.3 } ],
    "corner": 32,
    "font": "mono",
    "trail": "#CCFFFFFF"
  },
  "colors": { "accent": "#8AB4FF", "keyText": "#FFFFFF" },
  "keys": {
    "*":      { "material": "glass", "press": "jelly", "text": "#FFFFFF" },
    "func":   { "glass": { "frost": 0.4 } },
    "enter":  { "background": { "colors": ["#8AB4FF", "#B388FF"], "angle": 135 }, "shape": "pill" },
    "space":  { "label": "␣" },
    "key:a":  { "material": "solid", "background": "#FF7A3D", "glow": "#FF7A3D" }
  },
  "popup": { "material": "glass", "pressedBackground": "#8AB4FF" },
  "chips": { "material": "glass", "text": "#FFFFFF" }
}
```

### keyboard — background and general

| Field | Description |
|---|---|
| `background` | A color or gradient for the keyboard background |
| `orbs` | Up to 12 soft colored spots: `color`, `x`/`y` (0..1 of the keyboard size), `r` (radius, a fraction) |
| `corner` | The rounding of the top corners of the keyboard, dp |
| `font` | `serif`, `mono`, `sans`, `cursive`, `pixel` (the pixel font Pixelify Sans) — the font of the labels |
| `trail` | The color of the trail when typing by swiping |

`colors` — the same keys as `theme.colors`, but they take effect only while the skin is on.

### keys — key styles

Selectors are applied in order, and each next one overrides the previous one:
`*` → `letter` (letters and symbols) or `func` (shift, ⌫, ?123, 🌐, 😀) → `digit` → `shift` / `backspace` / `mode` /
`globe` / `emoji` / `space` / `enter` → `key:<letter>` (for example `key:a`, `key:z`).

| Field | Values |
|---|---|
| `material` | `solid` (default), `glass` — liquid glass, `outline` — an outline, `neumorph` — raised, `bevel` — a 3D pixel button (a light edge at the top left, a dark one at the bottom right, as in Minecraft), `none` — no background |
| `background` / `pressedBackground` | A color or gradient at rest / when pressed |
| `text` / `pressedText` | The label color |
| `textGlow` | A glow around the label |
| `border`, `borderWidth` | The outline color/gradient and thickness, dp |
| `borderStyle` | `solid`, `dots` — an outline made of dots (as in Nothing), `dashed` — a dashed line |
| `labelEffect` | `dots` — letters made of dots, like on a dot matrix display; `none` — normal |
| `textShadow` | A hard label shadow with no blur (like text in Minecraft) |
| `bevel` | The thickness of the 3D edge for `material: bevel`, dp |
| `shape` | `rounded`, `pill`, `cut` (cut corners), `squircle`, `wavy` |
| `radius` / `pressedRadius` | The rounding at rest / when pressed, dp (the shape "flows") |
| `shadow`, `shadowY`, `shadowColor` | A soft shadow: blur and shift in dp (Android 9+) |
| `glow` | A glow around the key: for `outline` it is always on, for the others — when pressed |
| `press` | `scale`, `jelly` (jelly with a wobble), `bounce` (enlarging), `sink` (pressing in), `none` |
| `pressScale` | The scale when pressed for `scale`/`bounce`, 0.6..1.3 |
| `inset` | The inner margin of the cell, dp |
| `label` | Your own label (for function keys, instead of an icon) |
| `fontScale`, `fontWeight`, `italic` | Size (a multiplier), weight 100..900, italic |
| `hideHint` | Hide the small hint in the corner |
| `glass` | Glass settings, see below |

### glass — liquid glass

The glass sees the keyboard background (a gradient, `orbs`, a background picture) and refracts it at the edges.
On Android 13+ this is real shader refraction with a rainbow fringe; on older versions it is an enlarged blurred backing.

| Field | Default | Description |
|---|---|---|
| `blur` | 14 | Background blur, dp |
| `refraction` | 0.6 | The strength of refraction at the edges, 0..1 |
| `dispersion` | 0.25 | The rainbow fringe, 0..1 |
| `highlight` | 0.7 | The highlight at the top |
| `rim` | 0.7 | A light rim |
| `frost` | 0 | Frostiness: a milky haze — the key looks blurrier than the background |
| `grain` | 0 | The grain of frosted glass |
| `tint` | — | The tint color (better semi-transparent, `#33FFFFFF`) |

If `background` is set, it is drawn on top of the glass as a tint — use semi-transparent colors.

### popup and chips

`popup` — the letter preview and variants: `background`, `pressedBackground` (the chosen variant), `text`, `pressedText`,
`material: glass`, `border`, `radius` (with it, a rounded rectangle is drawn instead of the wavy "cookie").
`chips` — suggestions and the toolbar: `background`, `pressedBackground` (the middle suggestion),
`text`, `pressedText`, `border`, `borderWidth`, `material: glass`; `material: none` — suggestions as plain text
with thin dividers, as in Gboard and iOS.

### buttons — buttons at the edges of the suggestion bar

The menu and the microphone. The same format as for keys: `material` (`none` — the icon only, `solid`, `glass`, `outline`,
`neumorph`), `background`, `pressedBackground`, `text` (the icon color), `border`, `glow`, `shadow`. Without `buttons`
the buttons are drawn as wavy "cookies" in the accent color.

### panel — the backing of panels

Emoji, clipboard, voice input, translator, GIF and plugin tabs. The format is the same as for keys: `material`
(`solid`, `glass`, `outline`, `neumorph`), `background`, `border`, `borderWidth`, `shadow`, `shadowColor`, `radius`, `inset`.
Without `panel` the panels are drawn on a tonal backing with a rounding of 24.

### Blur under the keyboard

`keyboard.windowBlur` — the radius (dp) with which the keyboard blurs the app under it, `keyboard.blurTint` — a haze
on top of the blur (a semi-transparent color). It works on Android 12+ if the system allows window blur (not in
power saving mode); otherwise the normal `keyboard.background` is drawn. Glass keys show frosted glass
with a highlight and a rim when the blur is on.

### dark — the dark theme

An object with the same sections (`keyboard`, `colors`, `keys`, `popup`, `chips`, `buttons`) that is laid over
the skin when the dark theme is on. Specify only what is different:

```json
"colors": { "background": "#D1D4DA", "key": "#FFFFFF", "keyText": "#1C1C1E" },
"dark": {
  "colors": { "background": "#1C1C1E", "key": "#4A4A4E", "keyText": "#F2F2F7" },
  "keys": { "func": { "background": "#2E2E31" } }
}
```

### Gradients and patterns

A color is a string `"#RRGGBB"`. A gradient is an array `["#..", "#.."]` (top to bottom) or an object
`{ "colors": [...], "angle": 135, "type": "radial" }`. Angle: 0 — left to right, 90 — top to bottom.

A pattern is an object with `pattern`: `{ "pattern": "pixels", "colors": ["#6F6F6F", "#7A7A7A", "#646464"], "cell": 3, "seed": 5 }`.
`pixels` — random square cells of the given colors (the first one is the most common: stone, dirt), `planks` — boards with
gaps and grain, `dots` — dots of `colors[1]` on a background of `colors[0]` (a dot grid). `cell` — the cell size, dp;
`seed` — a different picture of the same pattern. A pattern suits the keyboard background, keys, buttons and panels.

### options — theme settings

Every theme can have its own settings: they appear in "Themes" → "Theme settings". Choices and switches are
JSON patches laid over the skin (objects are merged, everything else is replaced), sliders change numbers:

```json
"options": [
  { "id": "texture", "title": "Texture", "type": "choice", "default": "stone",
    "choices": [
      { "id": "stone", "title": "Stone" },
      { "id": "oak", "title": "Planks", "patch": { "keys": { "*": { "background": { "pattern": "planks", "colors": ["#A2834F", "#B8945F"] } } } } }
    ] },
  { "id": "dots", "title": "Dot letters", "type": "toggle", "default": true,
    "off": { "keys": { "*": { "labelEffect": "none" } } } },
  { "id": "frost", "title": "Frostiness", "type": "slider", "knob": "glass.frost", "min": 0, "max": 1, "default": 0.4 }
]
```

Sliders (`knob`): `radiusScale`, `shadowScale`, `glowScale`, `borderScale`, `keyAlpha`, `windowBlur`,
`glass.frost`, `glass.grain`, `glass.refraction`, `glass.highlight`, `glass.rim`, `glass.dispersion`, `glass.blur`.
Besides its own settings, every theme has common ones: rounding, shadows, transparency, glass, the press animation, the font and
"Tint with my accent color". If the user chose their own accent in the settings, the theme colors that are close to its accent (`colors.accent`)
are recolored to it.

## settings: any settings

They are applied by the "Apply look" button. The keys are the same as in the settings backup:

```json
"settings": { "key_height_dp": 58, "show_number_row": true, "theme_mode": "DARK", "color_accent": "#FF7A3D", "glide_typing": true }
```

Floating-point numbers: `key_height_dp`, `corner_radius_dp`, `key_spacing_dp`, `row_spacing_dp`, `bottom_offset_dp`,
`side_padding_dp`, `key_label_scale`, `key_opacity`, `press_animation`, `press_highlight`, `page_switch_anim`, `long_press_ms`, `vibration_ms`,
`vibration_amplitude`, `bg_dim`, `bg_blur_dp`, `one_handed_width`, `wave_amplitude_percent`, `sound_volume`, `shockwave_speed`,
`shockwave_strength`, `shockwave_reach`, `shockwave_ripple`, `tilt_parallax_strength`, `typing_glow_max`, `typing_glow_full_cps`,
`typing_glow_calm`, `typing_glow_thickness`, `key_glow_strength` (0.2 … 1), `edge_swipe_zone_dp`, `edge_swipe_distance_dp`, `sound_key_pitch`, `sound_wobble`.
Integers and colors (`"#hex"`): `color_background`, `color_key`, `color_key_text`, `color_func`, `color_func_text`,
`color_accent`, `color_accent_text`, `key_glow_color`, `seed_color`, `wave_count`, `font_weight`, `clipboard_size`, `day_start_min`, `night_start_min`
(minutes after midnight).
Yes/no: `show_number_row`, `show_key_borders`, `key_preview`, `show_hints`, `show_suggestions`, `show_mic_button`,
`show_emoji_key`, `show_globe_key`, `panel_animations`, `auto_capitalize`, `auto_correct_enabled`,
`double_space_period`, `haptics_enabled`, `vibrate_on_release`, `strong_special_keys`, `sound_enabled`,
`backspace_swipe`, `clipboard_history`, `instant_input`, `glide_typing`, `glide_trail`, `swipe_up_hint`,
`space_long_press`, `auto_pair`, `incognito`, `shockwave`, `shockwave_ring`, `tilt_parallax`, `tilt_parallax_invert`, `typing_glow`,
`edge_swipe`, `edge_swipe_haptic`, `per_app_themes`, `day_night`, `space_ticks`, `space_tick_lines`, `typing_stats`, `key_glow`.
Text choices: `key_glow_keys` (`ACTION`, `ENTER`, `ALL`), `typing_glow_edge` (`TOP`, `BOTTOM`), `typing_glow_color` (`ACCENT`, `RAINBOW`), `edge_swipe_opposite` (`EXIT`, `SWITCH`),
`day_night_mode` (`TIMES`, `SUNSET`, `SYSTEM`), `space_tick_strength` (`SOFT`, `NORMAL`, `STRONG`).
Strings: `theme_mode`, `accent_shape_preset`, `haptic_mode`, `font_style`, `color_source`, `one_handed`, `space_swipe`.

## variants: what appears on long press

```json
"variants": { "e": ["é", "è", "ê", "ë"], ".": ["…", "!", "?"] }
```

## layouts: your own layout

Keys: the code of any language (`ru`, `en`, `de`, `uk`…), `symbols`, `symbols2`. If the rows have no `{space}`, the plugin replaces
only the top rows, and the bottom row (?123, 🌐, ",", space, ".", enter) stays standard. With `{space}` the whole
keyboard is replaced.

```json
"layouts": {
  "en": [
    ["q", "w", "f", "p", "g", "j", "l", "u", "y", ";"],
    ["a", "r", "s", "t", "d", "h", "n", "e", "i", "o"],
    ["{shift}", "z", "x", "c", "v", "b", "k", "m", "{backspace}"]
  ]
}
```

Function keys: `{shift}`, `{backspace}`, `{space}`, `{enter}`, `{symbols}` (?123), `{abc}`, `{page}` (=\<),
`{globe}`, `{emoji}`, `{gap}`. The width goes after a colon: `{shift:1.5}`, `{gap:0.5}`.
A key of your own is an object: `{ "label": "→", "output": "->", "weight": 1.2, "variants": ["⇒", "⟶"] }`.
A mod key is `{ "label": "λ", "action": "name" }`: it calls the command registered with `kb.addCommand("name", fn)`.
The row height is an object `{ "rowHeight": 0.8 }` at the start of the row.

## Retained groups, pan/zoom and GL batches

These three features exist for mods that draw hundreds of shapes per frame (maps, boards, games). Check them with
`kb.supports("groups")`, `kb.supports("panZoom")` and `kb.supports("batch")`.

### Retained groups

Without groups a mod resends every shape in every `kb.overlay` call. With a group the shapes cross the bridge once:

```js
kb.defineGroup("map", mapShapes);            // parsed once, kept by the keyboard (up to 64 groups per mod)
kb.overlay([
  { type: "group", key: "map", world: true },  // drawn from the stored copy
  { type: "text", x: 8, y: 8, text: "Score " + score }
]);
```

A group takes `x`, `y` (dp), `scale`, `rotation` and `alpha` and moves the whole set. `world: true` also applies the camera
(see below). Calling `kb.defineGroup` again with the same key replaces the content and redraws by itself, so you do not need
to call `kb.overlay` again. A group may contain other groups (up to 4 levels). `gl` and `batch` elements inside a group are not
drawn. Groups are cleared when the plugins reload.

### Pan and zoom

```js
kb.captureTouches(true);
kb.panZoom({ min: 0.5, max: 6, mode: "two" });   // or kb.panZoom(false)
kb.on("view", function (v) { /* { x, y, zoom } — at most 10 times a second */ });
kb.on("touch", function (t) { /* t.wx, t.wy: the touch in world coordinates */ });
```

- `mode: "two"` (default): two fingers pinch to zoom and pan; one finger still goes to your `touch` handler.
- `mode: "any"`: one finger also drags the view. A touch that moves less than 8 dp is still a normal tap for your script.
- When the keyboard takes over a gesture, your script receives `touch` with `type: "cancel"` for the pointers it already got, so
  drop whatever you were doing with them.
- Only groups with `world: true` follow the camera. Everything else stays on the screen. `kb.view({ x, y, zoom })` moves the camera
  from the script (for example to centre on a place); `kb.toWorld` and `kb.toScreen` convert points.

### GL batches

`{ type: "batch", shapes: [...] }` turns many `rect`, `circle`, `oval` and `line` elements into one OpenGL mesh and draws it with a
single call. It is meant for 100+ simple shapes per frame (Compose would make one draw call for each).

```js
kb.overlay([{ type: "batch", shapes: cells.map(function (c) {
  return { type: "rect", x: c.x, y: c.y, w: 8, h: 8, color: c.color, radius: 2 };
}) }]);
```

- The shapes use the same fields as the normal elements. Translucent colours blend normally. `alpha` and `rotation` on the batch itself
  work like on any element. Optional `x`, `y`, `w`, `h` limit the batch to a rectangle; the shapes are then relative to it.
- `fill: true` lines are drawn as a fan from the centre: right for convex and star-shaped polygons only.
- `key`: `{ type: "batch", key: "terrain", shapes: [...] }` stores the mesh; later `{ type: "batch", key: "terrain" }` (no `shapes`) draws it
  again without sending the shapes. The mesh cache is shared with GL meshes (32 entries).
- No text, pixel art or images in a batch: keep those as normal elements. A batch is an OpenGL layer, so it is drawn **under** the normal
  elements of the same list, counts toward the 4 GL layers per list, and is not drawn inside `canvas` panels or groups.
- Limits: 6000 shapes and 400,000 vertices per batch. The edges are not anti-aliased, so very small circles look more angular
  than in the normal drawing.

## Big files and music

A `.zip` mod may carry music and other large files. When the archive is imported, each file is sorted by size and type:

| Kind of file | Where it goes | Limit |
|---|---|---|
| `plugin.json` | read into the plugin | 1 MB |
| the script (`main.js`) | read into the plugin | 2 MB |
| small files (under 256 KB, not audio): images, data | stored inside the plugin | 8 MB together |
| **big files**: audio (`mp3`, `ogg`, `oga`, `opus`, `wav`, `m4a`, `aac`, `flac`, `mid`, `midi`) or any file of 256 KB or more | stored as a real file in the plugin's own folder | 256 MB together |

- `kb.playAudio("music/theme.ogg", { loop: true })` plays a big file straight from disk, with no copy in memory, so a long track does not
  depend on the 8 MB limit any more.
- `kb.asset(path)` can still read a big file, but only up to 16 MB. Use `kb.playAudio` for longer ones.
- An image in the `.zip` can be a texture of a GLSL layer by its file name alone (`textures: { iTex0: "img/brick.png" }`, up to 16 MB), without `kb.asset`.
- A single `.js` or `.json` plugin file is still limited to 8 MB. Music needs the `.zip` form.
- Installing from a link accepts a `.zip` of up to 256 MB, too (see "Installing and updating from a link").

## Performance notes for mod authors

- A GL layer (`type: "gl"`) whose shader does not read `iTime`, `iFrame`, `iTouch`, `iTilt` or `iAudio` is drawn once and then only
  when you send a new item, change a uniform with `kb.glUniforms` or the keyboard is resized. Static shaders cost almost nothing.
- Uniform arrays that did not change between frames are not uploaded to the GPU again.
- GL meshes may use more than 65,536 vertices: indices above 65535 are drawn as 32-bit indices (always on OpenGL ES 3, with the
  `OES_element_index_uint` extension on ES 2). The host keeps up to 32 meshes by key, so `{ key }` resends are needed less often.
- Text in `kb.overlay` is measured through a 256-entry layout cache, so a lot of repeated text is cheap.
- For hundreds of shapes: send them once with `kb.defineGroup`, let `kb.panZoom` move the camera inside the keyboard, and draw plain
  rects, circles and lines through `{ type: "batch" }`.
- The **Script log** card shows a `gl:` line with the number of frames drawn, the number of skipped idle frames, and the average and
  maximum CPU time per frame.

## Media, Settings layout, shadows and frosted glass

### Permission `media`: now playing and player controls

Add `"media"` to `permissions`. The keyboard then sends the `media` event and gives the mod `kb.media`:

| Call | What it does |
|---|---|
| `kb.media.state()` | `{ access, active, playing, title, artist, album, app, position, duration }`. `position` and `duration` are in ms and `position` is current at the moment of the call. |
| `kb.media.art()` | The cover as a small `data:image/jpeg` URI (up to 128 px), or `""`. Use it in `{ type: "image" }` or to pick colors. |
| `kb.media.play()` / `pause()` / `toggle()` / `next()` / `previous()` | Player controls; return `true` when sent. |
| `kb.media.seek(ms)` | Jump to a position (needs Notification access). |

- Title, artist, album, cover and position need **Notification access** for the keyboard. The user turns it on in
  Settings → Plugins → Media access (on Android 13+ "Allow restricted settings" may have to be allowed first, because the APK is
  installed outside the Play Store). The keyboard reads only media sessions and never the text of notifications.
- Without that access `state()` returns `access: false`, `active: false` and only `playing`
  (whether any music is playing), and the controls fall back to the system media keys.
- Nothing is delivered in incognito mode and in password fields. `kb.supports("media")` — the mod has the permission,
  `kb.supports("mediaInfo")` — and Notification access is on.
- A mod that has both `media` and `network` is a privacy risk (listening history could leave the phone): ask for both only if
  you really need both.

```js
kb.on("media", m => {
  kb.status(m.playing ? "♪ " + m.title + " — " + m.artist : "");
});
```

### Permission `settings_layout`: arrange the Settings home screen

A plugin with `"settings_layout"` in `permissions` may add a `settingsLayout` block to the manifest:

```json
{ "id": "my-order", "name": "My order", "permissions": ["settings_layout"],
  "settingsLayout": {
    "pinned": ["themes", "colors"],
    "order":  ["layout", "keys", "size"],
    "hidden": ["power"] } }
```

- `pinned` — pages shown first in their own section named after the plugin. `order` — the order of the remaining pages inside
  their groups. `hidden` — pages removed from the home screen (the Settings search still finds them).
- Page names: `whats_new`, `themes`, `theme_editor`, `colors`, `size`, `keys`, `layout`, `long_press`, `animations`,
  `toolbar`, `languages`, `my_words`, `typing`, `gestures`, `clipboard`, `feedback`, `typing_stats`, `diagnostics`, `beta_program`,
  `power`, `plugins`, `backup`, `about`.
- `plugins`, `backup` and `about` can never be hidden. The home screen shows a row to restore the normal order, and the user can
  turn the whole feature off in Settings → Plugins → Plugin security. If several plugins have a block, the first enabled one wins.
- This changes only the order and visibility of pages, not what is inside them.

### Permission `toolbar_layout`: arrange the keyboard toolbar

A plugin with `"toolbar_layout"` in `permissions` may add a `toolbarLayout` block to the manifest:

```json
{ "id": "my-toolbar", "name": "My toolbar", "permissions": ["toolbar_layout"],
  "toolbarLayout": {
    "order":  ["button:go", "emoji", "clipboard", "gif"],
    "hidden": ["translate", "one_handed"] } }
```

- `order` - buttons shown first, in this order. Buttons not named keep the user's own order after them.
- `hidden` - buttons removed from the toolbar.
- Button ids: `voice`, `undo`, `redo`, `resize`, `emoji`, `gif`, `clipboard`, `translate`, `ai_fix`, `one_handed`, `floating`, `incognito`, `hide`, `plugins`, `settings`.
  Use `button:<id>` for a toolbar button your own script added (the same as `btn:<plugin id>:<id>` in the full form).
- `plugins` and `settings` can never be hidden. While a plugin arranges the toolbar, dragging buttons on the keyboard is off.
  The Toolbar settings page has a row to go back to the user's own order, and the user can turn the whole feature off in
  Settings -> Plugins -> Plugin security. If several plugins have a block, the first enabled one wins.

### Dynamic shadow and static frosted glass

Both are user settings (Settings → Colors and background), and a plugin may switch them in its `settings` block:

| Key | Meaning |
|---|---|
| `dynamic_shadow` (`true`/`false`) | Key shadows lean away from the tilt of the phone. Works for keys drawn by a theme or skin; flat keys get a soft shadow. The motion sensor is used only while the keyboard is open. `kb.supports("dynamicShadow")` is `true`. |
| `bg_frost_static` (`true`/`false`) | The background picture is blurred once (with the existing blur strength, `bg_blur_dp`) instead of live. No battery cost, works on every Android version. |

### Security: chip and shield (12.1.0 beta 6)

The keyboard watches nothing but permission names, counts, times and internet host names. It only reminds; it never blocks a
plugin, switches one off or shows what a plugin read. Everything below is drawn by the keyboard above what a plugin can draw.

- **Shield.** A shield sits at the right end of the toolbar. It is quiet until a plugin uses a sensitive permission (`read_text`,
  `clipboard`, `microphone`, `sensors`, `media`, `app_info`), then it lights in the theme colour. Tap it for a plain list: each
  plugin, what it can reach, and counts of what it did since it loaded (for example "read typed text 214 times"), with a **Trust** button.
- **Chip.** A small chip slides in for about two seconds the first time a plugin uses a permission, and again only when something
  changes: an update of the plugin, a new permission, or a new internet address (`kb.http`, `kb.translate`). Tap it for the list.
- **Danger.** The microphone, or `read_text`, `clipboard` or `media` together with `network`, shows a bright red chip that shakes for
  two seconds and has **Mute 1h**. It comes back at most every 15 minutes while the danger goes on. The shield turns bright red too.
  Red never follows the theme colour.
- **Trusted plugins** (Settings → Plugins → Plugin security, or the list above) never show the chip, not even the red one. The shield
  still lights for them in the theme colour.
- **Internet ledger** (Settings → Diagnostics): the addresses each plugin contacted and how much data went each way this run. Never the data.
- The chip and the shield each have a switch in Settings → Plugins → Plugin security. Plugins cannot change these settings, the
  trusted list, or the counts.

Limits: it is a reminder, not a sandbox. The counts cover the paths the keyboard itself provides (events it delivers and API calls it
answers), and amounts of data are rounded. Nothing is shown or saved about what was read or sent.

## Plugin Studio: edit a plugin inside the app

The top bar of the PocketLight Studio opens Scene, Code, Files and Log, and the rail on the left opens the tools. **Split** shows the scene beside the open page.

Open **Settings → Plugins and mods**, expand one of your plugins and tap **Edit code**. Built-in plugins open read-only.
A plugin installed from a `.zip` (Lua or QuickJS) opens for editing too, with a **Files** tab (see below).

| Tab | What it does |
|---|---|
| **Code** | An editor with line numbers, colours for JavaScript and Lua, and a row of keys a phone keyboard hides (`{ } ( ) ; = " '`). **Save & Run** installs the text as the plugin and reloads it at once, with no file to import. A failed run shows its error above the tabs; if the message names a line, tap it to jump there. |
| **Log** | The mod's log and its call statistics (calls, average and slowest call, slow calls, errors). **Copy report** puts one text on the clipboard: plugin and app versions, Android and device, permissions, statistics, the last 20 log lines, and the code around the last error. Paste it when you ask for help. |
| **Scene** | A live look at the plugin's 3D scene (see below). |
| **Files** | Only for a plugin with files (a `.zip`, or one made in Studio): every file of the plugin, with editing of the text ones, adding and removing files, **Update plugin** (keeps the old version in Saved versions) and **Build .zip**. Tap a `.glb`, `.gltf` or `.obj` file to open the **model viewer**: turn it, zoom, and play the clips of an animated model. |
| **Patch** | Apply a few changes without re-importing the whole file (format below). **Apply** puts the result in the editor, **Apply & Run** also saves and reloads it. |
| **Shell** | A basic shell (`/system/bin/sh`, 10 second limit) for the keyboard's private files (`~` is the app's files folder, plugins are in `~/plugins`). It is started only by what you type here: plugins cannot use it. Built-in commands: `help`, `reload`, `log [n]`, `errors`, `report`, `undo`, `versions`, `plugins`, `version`, `clear`, `cd`. |

Every Save & Run keeps the version it replaces (the newest 20). **Versions** in the top bar restores one, and `undo` in
the shell restores the newest. A source longer than 250,000 characters opens in the Code tab 300 lines at a time (it would be
too slow as one piece); the Patch tab works on the whole file as before.

### Patch format

```
@@ find
var speed = 4;
@@ replace
var speed = 6;
@@ end

@@ append
kb.log("started");
@@ end
```

- `find` is the text to change, one line or several. It must match **exactly once**; add neighbouring lines if it appears
  more than once. Spaces at the end of a line are ignored when whole lines are matched.
- Leave `replace` empty to delete the lines.
- `append` adds text at the end of the file.
- Several blocks can follow each other. They are applied together: if one does not match, nothing is changed.

### The Scene tab: viewport, explorer, properties

The Scene tab shows what the plugin's `gl` layers with `scene: { … }` have on screen right now, using the same scene the
keyboard draws, so `kb.scene(...)` animations are visible too. Turn the plugin on and open the keyboard once so that the
scene exists.

- **Viewport.** Drag to turn around the scene, pinch to zoom, tap an object to select it (it gets an orange outline).
  **Frame all** centres the view; **Plugin camera** shows the scene through the camera the plugin set. It is a quick CPU
  preview, so pictures (textures) and shaders are not drawn, and very large scenes are thinned out to stay fast.
- **Explorer.** Objects (tap one to select it, the eye hides or shows it), the camera, lights and models of the scene,
  plus the 2D elements, toolbar buttons and panels the plugin made. 2D elements (`kb.overlay` shapes, lines, text, pixels)
  are drawn in a small preview of the keyboard's top-left corner.
- **Properties.** For the selected object: position, rotation and scale sliders, visible, and colour swatches. The change
  happens at once on the real keyboard. With **Update the code as I edit** on (the default), the new numbers are written
  into the editor when you let go of a slider, in the line where the object is declared. Press **Save & Run** to keep them.
- **Move handles.** Select an object and drag the red, green or blue arrow to move it along X, Y or Z, or the white square to slide
  it over the floor. The code is updated when you let go. **Snap to grid** rounds the move to the step you choose.
- **Last scene.** The Scene tab keeps the last scene of a plugin after the plugin closes, until the app is restarted.
- **Animations.** `anims` on a model adds clips from other `.glb` / `.gltf` files (matched by bone name); the Scene tab can write
  the `anims` line into your code with one tap.
- **Go to code** jumps to the line of the selected object; in the Code tab, put the cursor on a line with an object's
  `id` and tap **Show «id» in the scene**.

The code is only changed where an object is written as a plain literal, for example
`{ id: "tower", model: "cube", pos: [-2, 1, 0] }` (or `id = "tower"` and `pos = {-2, 1, 0}` in Lua). If the numbers come
from a loop or a formula, or the id is built at run time, the change is live only and the Studio says so. A field that is
missing (no `pos` yet) is added right after the `id`.


## 2D and 2.5D worlds: `kb.world2d` (Lua, 12.3.0 beta 4)

A tile map, units and buildings on one `gl` layer, seen from the top or isometric. Check `kb.supports("world2d")`. It needs a phone with OpenGL ES 3 (instanced sprites).
Complete example: [`world2d_demo.lua`](app/src/main/assets/examples/world2d_demo.lua).

Positions are in **tiles**, counted from 0: tile `(0, 0)` is the first one, its middle is `(0.5, 0.5)`.

`local world = kb.world2d.new(options)`

| Option | Meaning |
|---|---|
| `width`, `height` | Map size in tiles, 1 to 4096 (64) |
| `tile` | Tile size in dp at zoom 1 (32) |
| `mode` | `"top"` or `"iso"` |
| `atlas`, `cols`, `rows` | A picture of the plugin cut into equal cells (8 x 8). Cell 1 is the top left, counting along the rows |
| `team` | Only units with this `team` can be selected |
| `occlusion` | In `"iso"`, buildings completely behind taller ones are not drawn (on by default); `world:stats()` returns `units`, `buildings`, `hidden` |
| `flowFrom` | Groups this big share one flow field (12); `false` gives every unit its own A* path |
| `sheets` | Up to 3 more picture sheets, `{ { src, cols, rows }, ... }`, used as `sheet = 2`, `3`, `4` (`sheet = 1` is `atlas`). From 12.3.0 beta 12 |
| `collide` | `true` makes units push each other apart (off by default; it costs time with many units) |
| `layer`, `fps`, `scale`, `clear`, `zoom`, `minZoom`, `maxZoom` | Layer name, frame rate (60), resolution, background colour, zoom |

| Call | What it does |
|---|---|
| `world:element()` | The `gl` element. Put it first in your `kb.overlay` list, and again each time you redraw the HUD |
| `world:update(dt)` | Call from a `setTimeout` loop (`setInterval` waits at least 50 ms); `dt` in seconds. Moves units, searches paths, builds the map, draws |
| `world:touch(e)` | Give it every `touch` event (needs `kb.captureTouches(true)`). Returns `"select", count`, `"order", x, y`, `"tap", x, y` or nothing |
| `world:fill(fn)`, `world:setTile(x, y, v)`, `world:block(x, y, on)`, `world:blocked(x, y)` | The map. `v` is an atlas cell number or `"#RRGGBB"`; `fill` takes `fn(x, y)` returning `v, isBlocked` |
| `world:unit({ x, y, speed, size, color, sprite, idle, walk, team, data })`, `world:remove(u)` | Units. Without `atlas` they are circles |
| `world:anim(name, { frames = { 1, 2, 3 }, fps = 8, loop = true })` | An animation of atlas cells, used by a unit's `idle` and `walk` |
| `world:selected()`, `selectAll()`, `selectRect(x1, y1, x2, y2)`, `clearSelection()` | Selection (`selectRect` is in screen dp) |
| `world:order(x, y, units)` | Walk to a tile; the group spreads over free tiles. Paths are searched a few per update |
| `world:building({ x, y, w, h, tall, color, sprite, data })`, `canPlace(x, y, w, h)`, `removeBuilding(b)` | Buildings block their tiles. `building` returns `nil` when the place is taken |
| `world:centerOn(x, y)`, `camera(px, py, zoom)`, `toTile(sx, sy)`, `toScreen(x, y)`, `resize(w, h)`, `setMode(mode)`, `destroy()` | Camera (`camera` takes world pixels) and cleanup |

### Depth: relief, lights, glow, lines and text (12.3.0 beta 13)

Check `kb.supports("world2dDepth")`. Example: [`world2d_depth.lua`](app/src/main/assets/examples/world2d_depth.lua).

`kb.world2d.new({ relief = true, sun = { x = 0.6, y = 0.35 } })` draws top-view buildings with a front wall, windows and a raised roof, and makes buildings and units cast shadows. `sun` is how far one tile of height throws a shadow. It is off by default.

| What | How |
|---|---|
| Height | `lift` (tiles above the ground) on units and sprites |
| Bar over a unit | `unit.bar = 0.7` (0 to 1; below 0 hides it) |
| Sprite shapes | `shape = "rect"`, `"circle"` or `"glow"`; `glow = true` adds the light of a picture; `shadow = true` |
| Effects with a life | `life` (seconds) and `rise` (tiles a second) on `world:sprite` |
| Lines | `world:line(x1, y1, x2, y2, { color, width, lift, glow, alpha, life })` |
| Area outline | `world:outline(x, y, w, h, style)` |
| Text | `world:text(x, y, "HP 100", { size, color, parent, lift, life, rise })`; capitals, digits and common signs |
| Night | `world:ambient("#3A4270")`; `world:ambient()` is day |
| Lights | `local l = world:light({ x, y, radius, color, strength, lift, life })`, `world:removeLight(l)` |

`line`, `outline` and `text` return a handle with `.remove()`. The 8 lights nearest the camera are drawn. Light is worked out at tile and sprite corners, so keep a radius of 2 tiles or more. Windows light up in the dark.

### Physics: gravity, collision and triggers (12.3.0 beta 15)

Check `kb.supports("world2dPhysics")`. Example: [`world2d_physics.lua`](app/src/main/assets/examples/world2d_physics.lua). It is made for side view games in the `"top"` mode, where +y is down the screen.

- `world:body({ x, y, w, h, color, sprite, sheet, bounce, gravity, onTouch })`: a box that falls and stops at blocked cells. `x, y` is its centre in tiles. Set `body.vx` and `body.vy` to move it. `body.onGround` and `body.hitWall` tell what it hit.
- `world:gravity(x, y)`: tiles per second per second. The default is 0, 20 (`gravity` in `world2d.new` sets y).
- `world:trigger({ x, y, w, h, onEnter, onExit })`: an area (`x, y` is its top left corner). Both callbacks get the body and the trigger.
- `onTouch(body, other)` runs when two bodies start to overlap. Bodies do not push each other.
- `world:removeBody(body)`, `world:removeTrigger(trigger)`. Physics runs inside `world:update(dt)`.

### Terrain: hills, cliffs, water and roads (12.3.0 beta 14)

Check `kb.supports("world2dTerrain")`. Example: [`world2d_terrain.lua`](app/src/main/assets/examples/world2d_terrain.lua).

- `world:setTile(x, y, "water")`: animated water. Units cannot enter it.
- `world:setTile(x, y, "road")`, `world:road(x1, y1, x2, y2)`, `world:removeRoad(x, y)`: roads join their neighbours. Units move 1.5 times faster on them. A road over water is a bridge.
- `world:setLevel(x, y, level)` (0 to 6), `world:level(x, y)`: height of a cell. One level is a slope. A difference of two or more is a cliff that blocks units.
- `world:hill(x, y, radius, level)`, `world:plateau(x, y, w, h, level)`: shape many cells at once.
- `world:groundAt(tx, ty)`: ground height in tiles.

Buildings need flat ground without a road. Iso building occlusion is off while the map has raised ground.

### Fog of war, minimap, units in range (12.3.0 beta 21)

Check `kb.supports("world2dBig")`. Maps may be up to 4096 x 4096 tiles; the phone's memory is the real limit.

| Call | What it does |
|---|---|
| `world:fog({ team = "blue", sight = 6 })`, `world:fog(false)` | Fog of war. Units and buildings of `team` see; other units are hidden where nobody sees. Call again after changing a unit's team |
| `world:setSight(unit, tiles)`, `world:reveal(x, y, r)` | How far one unit sees (also `sight` at creation); an area that always stays in sight |
| `world:visible(x, y)` | `2` in sight, `1` seen before, `0` never seen |
| `world:minimap({ size = 96, x, y })`, `world:minimap(false)` | Top-down map in a corner (top right by default). `world:touch` returns `"minimap"` when it was used |
| `world:unitsIn(x, y, r, want)` | Units within `r` tiles (`want`: a team or `function(unit)`). Returns the list, the nearest and its distance |

### Sprites, turning, tint and see-through (12.3.0 beta 12)

From 12.3.0 beta 16 the Studio has an Atlas editor that draws these pictures and packs them into `atlas/sheet.png` (8 columns).

A map made in the Studio's 2D Scene tab is shown with `local world, objects = kb.world2d.load("scenes2d/main.json")`.

Check `kb.supports("world2dSprites")`. Example: [`world2d_sprites.lua`](app/src/main/assets/examples/world2d_sprites.lua).

Units also take, at creation or later:

| Field | Meaning |
|---|---|
| `angle` | Degrees, clockwise. A unit with an angle is not mirrored when it walks left |
| `turn` | `true` turns the unit the way it walks. Draw its picture facing right |
| `tint` | `"#RRGGBB"` multiplied with the picture: white parts take the colour, black parts stay black |
| `alpha` | 0 to 1 |
| `sheet` | Which picture sheet `sprite` and its animations come from |

`local s = world:sprite({ ... })` makes a picture that does not walk or block; `world:removeSprite(s)` removes it.
Every field below can be changed later (`s.angle = s.angle + 5`).

| Field | Meaning |
|---|---|
| `x`, `y` | Centre in tiles. With `parent`, an offset from that unit |
| `parent` | A unit: the sprite moves with it, is drawn over it and is removed with it. It does not turn with the unit |
| `sprite`, `sheet` | Cell and sheet. Without `sprite` it is a circle of `color` |
| `size`, or `w` and `h` | In tiles (1) |
| `angle`, `tint`, `alpha`, `flip` | As for units; `flip` mirrors it |
| `soft` | `true` keeps soft edges (smoke, glow, shadows). `alpha` below 1 does this too |
| `top` | `true` draws it over everything on the map |

See-through sprites are sorted and drawn after everything else, so use them for effects rather than for thousands of units.
`world:stats().sprites` is the number of free sprites.

Gestures: one finger drags the map, hold 0.3 s and then drag to select, two fingers zoom, tap a unit to select it,
tap the ground to send the selection there.
