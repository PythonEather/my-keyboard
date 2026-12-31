# Expressive Keyboard Pro

A free, open-source Android keyboard built with Material 3 Expressive, with a 3D game engine inside it.

**[Download the latest APK](https://github.com/PythonEather/my-keyboard/releases/latest)** ·
[Website](https://pythoneather.github.io/my-keyboard/) ·
[Appteka](https://appteka.store/app/146r343798) ·
[Telegram](https://t.me/PythonEather)

<p align="center">
  <img src="docs/showcase.gif" width="320" alt="Expressive Keyboard Pro showcase">
</p>

## Features

**Typing**

- Suggestions, autocorrect and swipe typing
- 180+ layouts and language variants, including Chinese (Pinyin), Japanese (Romaji), Bangla (Avro) and Indic scripts
- 4D keys (one key, four swipes), your own layouts as text, text styles and snippets
- Emoji with search and several picture styles, GIFs, clipboard history, translator, voice typing and a text editing panel
- Optional AI fixes, on the phone where supported or with your own API key

**Look and feel**

- Material You colours, themes and a theme editor on the real keyboard
- Liquid, frosted and soft light glass
- Picture, live wallpaper and video backgrounds
- Press, opening and panel animations, custom fonts, sounds and vibration
- Adjustable size, floating mode, one-handed mode and layout profiles

**Plugins and mods**

- Write mods in JavaScript or Lua, with GLSL shaders, 3D scenes, physics and audio
- Edit them on the phone with PocketKey
- Browse and share community plugins and layouts

The app is available in English, Russian and Spanish.

## PocketLight

A low-poly 3D game engine inside the keyboard. Make and play games on your phone, no computer needed.

- 17 templates, including Village, Castle, Racing and Pirate island
- Landscape Studio with split view, terrain, sky, fog and a Play button
- Model editor, shader editor, Sound Lab and voice recording
- Cars, tanks, joints, animation and bots that find their way
- Optional AI assistant access (MCP), off by default

Open it from **Settings → Plugins and mods → Launch**.

## Install

1. Download the APK from [Releases](https://github.com/PythonEather/my-keyboard/releases/latest) and install it.
2. Open the app and enable the keyboard.
3. Choose Expressive Keyboard Pro as your keyboard.

Needs Android 8.0 or newer on an ARM phone. x86 devices and emulators are not supported.

**Updates:** Settings → About → Check for updates. To get test versions, join the Beta program on the same page.

If Android refuses to install over an existing copy, that copy was signed with a different key. Back up your settings, uninstall it, then install again.

## Privacy and permissions

Password and incognito fields are not learned from.

Some features send text or data online:

- The translator sends the text you translate to a translation service.
- Online AI features send text to the provider you choose.
- Voice typing uses the voice service on your phone, which may work online.
- GIF search, dictionary downloads, community plugins and update checks use the internet.
- A mod with network and text-reading permissions can send what it reads. Install mods you trust.
- AI assistant access (MCP) lets the assistant you connect read your projects.

| Permission | Used for |
|---|---|
| Internet and network state | The online features above |
| Microphone | Voice typing and voice recording |
| Vibration | Key feedback |
| Audio settings | Sound effects in mods |
| Photos | Adding new screenshots to the clipboard, if you turn it on |
| Install apps | In-app updates |
| Display over other apps | Floating mod panels |
| Notification access | Media controls for mods, only if you grant it |

## Make your own mods

- [Plugin API](PLUGINS.md)
- [PocketLight](docs/POCKETLIGHT.md)
- [MCP tools](docs/MCP.md)
- [Examples](app/src/main/assets/examples)
- [Community plugins](https://github.com/PythonEather/PythonEather-community-plugins-)

## Build from source

You need JDK 17, Android SDK 37.2 and NDK `28.2.13676358`.

```bash
git clone https://github.com/PythonEather/my-keyboard.git
cd my-keyboard
./gradlew assembleDebug
```

The APK is created in `app/build/outputs/apk/debug/`. No computer? Fork the repo and run the **Build APK** workflow in the Actions tab.

To use built-in GIF search keys, add `KLIPY_API_KEY` or `GIPHY_API_KEY` to `local.properties`.

To test the plugins in [`plugins/`](plugins) (Node.js 20+ and `glslang`):

```bash
node tools/plugin-test/run.mjs
```

See also: [Changelog](CHANGELOG.md) · [Timeline](TIMELINE.md) · [Releasing](docs/RELEASING.md)

## Credits and license

An independent fork of [kotlalipopus/Expressive-Keyboard](https://github.com/kotlalipopus/Expressive-Keyboard), maintained by [PythonEather](https://github.com/PythonEather) with its own releases. Please report bugs from this app here, not to the original author. GLSL layers were first committed to this fork on 22 Nov 2026 (commit `544021f`).

Changes made in this fork after 12.3.0beta11 (PocketLight work included) are under the [Apache License 2.0](LICENSE), with credits in [NOTICE](NOTICE). The original Expressive Keyboard code and this fork up to 12.3.0beta11 stay under the [MIT license](LICENSE-MIT). Includes:

- [Jolt Physics](https://github.com/jrouwe/JoltPhysics) (MIT)
- [Recast Navigation](https://github.com/recastnavigation/recastnavigation) (zlib)
- [FastNoiseLite](https://github.com/Auburn/FastNoiseLite) (MIT)
- QuickJS and Lua (MIT)
- [FUTO swipe model](app/src/main/assets/ml/FUTO-LICENSE.txt) (MIT)
- [Twemoji](https://github.com/jdecked/twemoji) graphics (CC BY 4.0)
- Word lists from [FrequencyWords](https://github.com/hermitdave/FrequencyWords) (CC BY-SA 4.0)

## Feedback

Telegram is fastest: https://t.me/PythonEather. GitHub issues are welcome too.
