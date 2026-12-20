# Expressive Keyboard Pro

> **This is an independent fork, not the original project.** It is based on
> [kotlalipopus/Expressive-Keyboard](https://github.com/kotlalipopus/Expressive-Keyboard) (MIT) and is maintained
> separately by [PythonEather](https://github.com/PythonEather). It has its own releases, version numbers and changes.
> Bugs found here should be reported here, not to the original author.

<p align="center">
  <img src="docs/showcase.gif" width="360" alt="Expressive Keyboard Pro showcase">
</p>

## PocketLight: a 3D game engine inside the keyboard

PocketLight is the low-poly 3D game engine built into Expressive Keyboard Pro (new in stable 12.1). You can make and play
games on an Android phone, without a computer. Open it with **Settings → Plugins and mods → Launch**.

- **17 templates** to start from, including Village, Castle, Racing and Pirate island
- **Landscape Studio** with the real renderer: move, rotate and scale objects, paint terrain, set sky and fog, press Play
- **Lua or JavaScript** (QuickJS), with physics, skeletal animation, particles, positional audio, save data, pathfinding (Lua) and navigation meshes
- **AI assistant support (MCP):** off by default; lets an AI app read your project and, if you turn Write on, change it

Docs: [PocketLight contract](docs/POCKETLIGHT.md) · [Plugin API](PLUGINS.md) · [MCP tools](docs/MCP.md)

### What is different from the original

**Plugins and mods**
- Own screen for mods: fullscreen, landscape (`"display": "landscape"`) or a floating panel
- Real GLSL layers on every Android version the app installs on (8.0+): fragment and vertex shaders, meshes, instancing, feedback (the shader reads the previous frame), and automatic quality that lowers resolution and fps when the phone is slow or hot
- GLSL layers were first committed to this fork on 22 Nov 2026 (commit `544021f`, 21:12 UTC+8)
- **Picture settings for mods** (`"type": "image"`): the person using a mod picks a picture from the gallery in the mod's settings and the mod gives it to a shader as a texture (`kb.config().photo`); the picture stays in the app's own storage and only that mod can read it
- **Native helpers for Lua mods**: `kb.json.decode` parsed in C, and `kb.vec3`, `kb.quat` and `kb.mat4` (vector, quaternion and 4x4 matrix math on plain tables, with an optional table to reuse for the result)
- **Packed number lists for QuickJS mods**: a long list of numbers or a `Float32Array` crosses to the keyboard as bytes, not text, which is much cheaper for meshes and shader data
- **Faster data for GLSL layers** (OpenGL ES 3.0): the built-ins in one `KbBuiltins` uniform block, and a long list of numbers as the float texture `iData` that uploads only the rows that changed (see `bench_gl_data.js`)
- **Image textures in GLSL layers** (`textures: { iTex0: "brick.png" }`): pictures from the `.zip` (or `data:` URIs) as `sampler2D` uniforms, for textured 3D, sprites, noise and lookup-table colour effects; repeat, mirror, nearest and mipmaps (see `gl_textures.js`)
- Mod API additions: retained groups, host-side pan/zoom, GL shape batches
- **Built-in 3D engine** (`scene: { ... }` in a `gl` layer, `kb.scene` to change it): load `.obj` and `.glb` / `.gltf` models (with **skeletal animation**: clips, blending and per-bone poses) or use built-in shapes, a camera, point and sun lights, materials, fog, and objects that **share the depth buffer** with the layer's own shader; example `gl_scene.js`
- **Physics** (`kb.physics`, Jolt Physics, 12.0.0): rigid bodies, a character controller (slopes, stairs, jump), raycasts, contacts and sensors for JavaScript and Lua mods; loaded only when a mod uses it. Optional 3D shadows, ambient light, reflections, ambient occlusion and mirror floors
- **Navigation meshes** (`kb.nav`, Recast and Detour, 12.2.0 beta 73): bots that walk around walls and buildings and do not get stuck. A mod gives the ground and the boxes, the engine bakes a navmesh in the background and finds paths on it; loaded only when a mod uses it
- **Terrain noise** (`kb.fnl`, FastNoiseLite, 12.2.0 beta 74): OpenSimplex2, Cellular, Perlin and value noise with fractals and domain warp, for terrain, caves and clouds. A mod asks for one value or a whole grid in one call; plain Java, nothing to load
- **Lua 5.5 as a third script engine** (5.4 before 12.1.0 alpha 4): write a mod as a `.lua` file (manifest in a `--[=[ @plugin { … } ]=]` comment) with the same `kb.*` API, a sandbox and the same time limits; example `hello.lua`
- Faster GL layer and QuickJS (idle frames skipped, uniform caching, 32-bit mesh indices)
- Music and other big files in a `.zip` mod: up to 256 MB, kept on disk and played straight from there
- Install a plugin from a link, and check all linked plugins for newer versions
- In-app updates (OTA): a new GitHub release with an APK shows up in Settings; the `Release APK` workflow publishes it for you when `versionName` goes up. The APK comes over several connections with Stop and Resume (12.0.0)
- **Beta program** (Settings → Beta program, 12.0.0): join or leave the test versions like in Google Play; **Smart tools** (Settings → Smart tools) holds the former beta features: link cleaner, plain paste, unit converter, safe mode, key accuracy and more
- Plugin permission `media`: now playing, cover and player controls (needs Notification access for the details)
- Plugin permission `settings_layout`: a plugin can pin, reorder and hide pages on the Settings home screen
- Plugin permission `toolbar_layout`: a plugin can reorder and hide the buttons of the keyboard toolbar
- Plugin Studio: edit a plugin inside the app (Settings → Plugins and mods → Edit code). Save & Run without re-importing, error lines you can tap, one-tap bug report, find/replace patches, saved versions with undo, a basic shell tab, and a **Scene** tab: a live 3D viewport of the plugin's scene, an explorer, and properties sliders that write the new numbers back into your code
- Security: a shield in the toolbar and a short chip when a plugin uses something sensitive or something changes; danger is a bright red shaking chip with Mute 1h; trusted plugins stay quiet; an internet ledger in Diagnostics (reminders only, nothing is blocked)
- Import and export of custom animations; export of plugins (JSON and script)
- Press highlight slider (turn the color change of a pressed key down or off) and a soft fade between letters, numbers and symbols
- Your own plugins can live in [`plugins/`](plugins): the GitHub build runs each one in a Node mock of `kb` and compiles its shaders, so a broken plugin fails the build before you install it

**Effects and tools (Settings > Extra effects)**
- Press shockwave, tilt parallax, typing speed glow, and an edge swipe for one-hand mode, each with its own switch and sliders
- Themes by app and by time of day (day and night, at sunset or with system dark mode), without changing your own theme
- Layout profiles: save size, position, DPI and gaps under a name, switch, and share one as a file
- **Snippets** (Settings → Smart tools): your own text shortcuts, typed when you press space (backspace takes it back) or tapped in the suggestion strip, with `{date}`, `{time}`, `{clipboard}` and `{cursor}`; copied to another phone through the clipboard and kept by the full backup
- Typewriter and Clicky sounds, pitch per key, cursor ticks on the space bar, and a typing stats page that stays on the phone

**Look**
- Mods in **Lua 5.5** (`.lua`, `"scriptEngine": "lua"`) beside JavaScript (QuickJS; the old Rhino engine was removed in 12.1.0 alpha 24)
- **3D scenes** for mods: `.obj` / `.glb` models, camera, lights, fog and materials, plus GLSL textures, feedback and instancing
- Dynamic shadow: key shadows lean away from the tilt of the phone (Settings → Colors and background)
- Static frosted glass: the background picture is blurred once instead of live, on any Android version
- **New settings look** (12.0.0): every page except the main menu and About has Material 3 Expressive section cards, compact headers, bouncy switch tiles, sliders with minus and plus, tabs on long pages and a jump bar; a colour option for the cards and six app icons
- **Text editing panel** (toolbar button): cursor drag pad, word and line moves, select, delete by word or line, duplicate and move a line, case changes
- Static liquid glass on Android 8–12: with a keyboard background picture, glass keys show a copy of it blurred once

**General**
- Renamed to **Expressive Keyboard Pro**
- `PLUGINS.md` and script log messages in English
- Built for 64-bit and 32-bit ARM phones (arm64-v8a and armeabi-v7a); x86 phones and emulators are not supported since 12.0.0
- GitHub builds use one fixed signing key, so a newer build installs over an older one made by the same workflow

An Android keyboard built with Kotlin, Jetpack Compose and the Material 3 Expressive components
(`androidx.compose.material3` 1.6): `MaterialExpressiveTheme` with the expressive motion scheme,
`MaterialShapes`, `LoadingIndicator`, wavy progress indicators and connected toggle button groups.
Highly customizable and extensible with plugins and JavaScript mods.

<!-- Add 2–3 screenshots here, for example:
<p>
  <img src="screenshots/keyboard.png" width="250">
  <img src="screenshots/settings.png" width="250">
</p>
-->

## Download

Get the latest APK from [Releases](https://github.com/PythonEather/my-keyboard/releases/latest), or from the newest
successful **Build APK** run in the [Actions](https://github.com/PythonEather/my-keyboard/actions) tab (artifacts
`ExpressiveKeyboard-release-apk` and `ExpressiveKeyboard-debug-apk`).

Requires Android 8.0 or newer on an ARM phone. Test versions (pre-releases) are on the same page; in the app, join the **Beta program** to be offered them.

Also available on [Appteka](https://appteka.store/app/146r343798).

Website: https://pythoneather.github.io/my-keyboard/

A newer build installs over an older one only if both were signed with the same key;
an app signed with a different key has to be uninstalled first.

### Updates inside the app (OTA)

Settings → About → **Check for updates** (and once per launch of Settings, if switched on) asks GitHub for the newest release of
`PythonEather/my-keyboard` that has an APK attached. Pre-releases (versions with `beta` in the name) are offered only when the phone
is in the **Beta program** (Settings → Beta program; a phone that never chose follows its build). If the version is higher than the
installed one, an update card appears; the app downloads the APK (over several connections at once, with Stop and Resume; switch
**Fast download** off in About to use one), checks that it is this app and newer, and opens the system installer. It installs over the old version only when
both are signed with the same key (every build of the **Build APK** and **Release APK** workflows uses `signing/ci-debug.keystore`).

To publish a new version:

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts` (for example `11.2.16`) and, if you like, add
   `release-notes/11.2.16.md` (shown in the update card).
2. Push to `main`. The **Release APK** workflow builds the release APK and creates the GitHub release `v11.2.16` with
   `ExpressiveKeyboard-11.2.16.apk` attached. Nothing is created twice: if the release already exists, the workflow does nothing.
   A `versionName` with `beta` in it (for example `12.1.0beta`) becomes a pre-release; any other one becomes the latest release.

Doing it by hand also works: **Releases → Draft a new release**, tag `v11.2.16`, attach an APK whose name ends in `.apk` and does not
contain `debug` or `unsigned`, and **Publish** (a pre-release is found too; a draft is not).

## Features

- **Typing:** word suggestions, autocorrect that learns from your undos (undo the same correction twice and the word is left alone), glide (swipe) typing
- **Languages:** 90+ layouts; Chinese (Pinyin, simplified and traditional) and Japanese (Romaji → Kana) input; Indic scripts (InScript)
- **Emoji:** all Unicode 16 emoji, search in English and Russian, skin tones, picture styles (Twemoji is built in; Noto, Blob and OpenMoji download when you pick them)
- **First-run setup:** new users pick a theme, how many expressive shapes they want and which features to keep
- **Designs:** Material 3 Expressive, Material 3 (Google guidelines), Liquid Glass, Classic, Neon, Neumorphism, Samsung-like, Nothing-like — one tap
- **Shapes:** lots of shapes, accents only, or no shapes at all (Settings → Colors & background)
- **App language:** Russian or English
- **Panels:** emoji, GIFs, clipboard, translator, voice input, text editing
- **Smart tools:** link cleaner, paste as plain text, unit converter next to the calculator, one-time codes that leave the clipboard, quotation marks of the language, safe mode and an update health check (Settings → Smart tools)
- **Look:** Material You colors, themes and skins, custom fonts (.ttf/.otf), a photo from your gallery behind the keys, or a live video wallpaper; jelly push of the keys around a pressed key, a colour wave on tapped buttons
- **Layout:** key height and corner radius, spacing, keyboard width, one-handed mode, own keyboard DPI, grouped size settings
- **Feedback:** adjustable vibration and sound
- **Privacy:** incognito mode; suggestions and dictionary learning are turned off in password fields
- **PocketLight:** make and play low-poly 3D games on the phone
- **Plugins and mods:** custom buttons, shortcuts, layouts, themes and JavaScript or Lua scripts that can draw and animate over the keyboard, including 3D (including GLSL shaders and 3D), play music, press keys, change layouts on the fly and arrange the Settings screen and the toolbar

## Installation

1. Download and install the APK from [Releases](https://github.com/PythonEather/my-keyboard/releases/latest).
2. Open the app and enable the keyboard in system settings.
3. Select Expressive Keyboard Pro as your input method.

## Permissions

| Permission | Why |
|---|---|
| Internet | GIFs (Giphy), translator, downloading suggestion dictionaries, mods with the `network` permission |
| Microphone | Voice input |
| Vibration | Haptic feedback on key press |

Your typed text is not sent anywhere unless you use the translator yourself or install a mod
that has both network and text-reading permissions.

## Plugins and mods

Plugins are imported in **Settings → Plugins and mods**: from a file, from the clipboard or from a link.
The format and JavaScript API are described in [PLUGINS.md](PLUGINS.md) (in English). Built-in plugins live in
[`app/src/main/assets/plugins`](app/src/main/assets/plugins), examples (GLSL feedback, a 3D neon scene, a textured cube, a first mod) in
[`app/src/main/assets/examples`](app/src/main/assets/examples).

To test your own plugins before installing them (Node.js 20+ and `glslang`):

```bash
node tools/plugin-test/run.mjs
```

Put them in [`plugins/`](plugins) and the same check runs in the GitHub build.

## Building from source

You need Android Studio (or JDK 17 and Android SDK 37.2). The Expressive APIs come from
`material3:1.6.0-alpha03`, which needs compileSdk 37.2, AGP 9.4 and Gradle 9.6 (Kotlin is built into AGP).

```bash
git clone https://github.com/PythonEather/my-keyboard.git
cd my-keyboard
./gradlew assembleDebug
```

Install Android NDK (Side by side) version `28.2.13676358` from the Android Studio SDK Manager to build QuickJS, Lua, Jolt Physics and Recast (ARM only: armeabi-v7a and arm64-v8a).
The APK will be in `app/build/outputs/apk/debug/`.

No computer? Push to GitHub and the **Build APK** workflow (`.github/workflows/build.yml`) builds the release and
debug APKs for you; download them from the run's artifacts.

To enable GIF search, put your own Giphy key into `GIPHY_API_KEY` in
`app/src/main/java/com/expressive/keyboard/Common.kt`. Without a key, a built-in GIF set is used.

## License

[MIT](LICENSE). The native physics engine [Jolt Physics](https://github.com/jrouwe/JoltPhysics) (MIT) is included in `app/src/main/jni/jolt`. The navigation library [Recast Navigation](https://github.com/recastnavigation/recastnavigation) (zlib) is included in `app/src/main/jni/recast`. The noise library [FastNoiseLite](https://github.com/Auburn/FastNoiseLite) (MIT) is included in `app/src/main/java/com/expressive/keyboard/fnl`.

## 💬 Feedback

I am most active on Telegram, so feedback, bug reports and suggestions get noticed and accepted much faster there: https://t.me/PythonEather

GitHub issues are welcome too, but they may take longer for me to notice.
