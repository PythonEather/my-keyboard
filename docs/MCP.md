# PocketLight MCP

This file is generated from the tool list in the app (`McpTools.kt`, `McpDocs.render`). A test fails when it is out of date or a tool has no doc text. Do not edit it by hand.

MCP (Model Context Protocol) lets an AI assistant call tools on your phone. PocketLight's MCP server runs inside Expressive Keyboard Pro, shows every call in its own console, and starts switched off.

## How it works

- The phone is the server. The AI app is the client.
- PocketLight makes the token. Anyone who has the token has the same access as you, so treat the link like a password. **New token** on the MCP page kills the old link at once.
- Local address: `http://127.0.0.1:<port>/<token>/mcp` (the port is shown on the MCP page; it starts at 8765). It listens on the IPv4 loopback `127.0.0.1` only, so only an app on the same phone can reach it; the name `localhost` can point at IPv6 and is not guaranteed to work, so use `127.0.0.1`. The MCP page runs a self-check after a start (it connects to its own address) and shows the result. The same address with `Authorization: Bearer <token>` and the path `/mcp` also works.
- One JSON-RPC request per POST, one JSON answer. Methods: `initialize`, `ping`, `tools/list`, `tools/call`. Protocol versions `2025-06-18`, `2025-03-26`, `2024-11-05`.
- A wrong token gets 401. After 10 wrong tokens in a minute every request gets 429 for the rest of the minute.
- Tools that change a project work only while **Write** is on (MCP page, off by default). The public link goes through the PocketLight relay.
- Team slots: the user can make up to 4 slots on the MCP page (A to D). Each slot has its own link, `/<slot token>/mcp`, and its own token. The first call on a slot is a request that the user accepts or rejects. A slot holds permissions: **scripts**, **scenes**, **assets** and **play**, and each permission belongs to one slot at a time. A slot sees only the tools its permissions allow, a refused call answers `E_DENIED`, and the slot's name goes on its notes, tasks and file locks. The main link is not a slot and keeps full access. The team tools (`team_board`, `post_note`, `read_notes`, `add_task`, `claim_task`, `set_task`) change only the team board, never a project, and need no Write switch.
- Permissions: **scripts** is for `.lua`, `.js` and `plugin.json` files, `set_controls` and the PocketKey mod tools `write_mod` and `edit_mod`. **scenes** is for other text files (scene, map, entity, terrain), `edit_object`, `add_object`, `move_objects`, `remove_objects`, `make_terrain`, `import_heightmap`, `edit_terrain`, `reset_dug_terrain`, `nav_setup`, `nav_draw`, `nav_bake` and the tools that set the texture or shader of an object or a material slot. **assets** is for `.frag`, `.vert`, `.glsl`, `.mesh.json` and `.sfx.json` files and for `import_model`, `mesh_edit`, `make_texture`, `generate_texture`, `stamp_texture`, `write_shader_graph`, `make_sfx`, `edit_sound`, `remix_sound`, `import_sound`, `voice_line`, `voice_feedback`, `voice_clear` and `import_texture`. `move_file` and `delete_file` need the permission of their file, and sounds, pictures and models (`.wav`, `.ogg`, `.mp3`, `.m4a`, `.png`, `.jpg`, `.jpeg`, `.webp`, `.glb` and `.bin`) count as assets. **play** is for `play_project`, `stop_project`, `set_enabled`, `undo`, `run_mod`, `restore_mod` and `export_apk`. `lock_file` needs the permission of its file, `unlock_file` and `file_locks` are open, and reading is open to every slot.

Test from Termux:

```
curl -s -X POST http://127.0.0.1:8765/<token>/mcp \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
```

## Tools

| Tool | What it does |
|---|---|
| `pocketlight_status` | PocketLight status (read-only) |
| `list_projects` | List projects (read-only) |
| `list_files` | List the files of a project (read-only) |
| `read_file` | Read a text file (read-only) |
| `search_files` | Search the text of a project (read-only) |
| `file_outline` | Outline of a script: functions and sections with line numbers (read-only) |
| `scene_objects` | List the objects of a scene file (read-only) |
| `read_log` | Read the script log of a project (read-only) |
| `check_syntax` | Check a script for syntax mistakes (read-only) |
| `read_console` | Read the MCP console (read-only) |
| `read_docs` | Read the PocketLight manuals (read-only) |
| `read_perf` | Read the performance recorder (read-only) |
| `perf_objects` | Measure the cost of each object (read-only) |
| `mark_perf` | Mark the recorder or start a clean run (read-only) |
| `scene_flicker` | Read the flicker warning of the Studio scene (read-only) |
| `game_screenshot` | See the game screen (read-only) |
| `physics_snapshot` | Look inside the physics world (read-only) |
| `physics_contacts` | See what touched what (read-only) |
| `physics_query` | Cast a ray or test a sphere (read-only) |
| `physics_vehicles` | See vehicles and joints (read-only) |
| `ui_kit` | In-game UI kit reference (read-only) |
| `set_camera_25d` | Set a 2.5D camera (changes a project) |
| `place_tile_map` | Place a tile map (changes a project) |
| `scene_pick` | Test tap picking (read-only) |
| `nav_info` | Read the navigation setup (read-only) |
| `nav_setup` | Set up navigation (changes a project) |
| `nav_draw` | Draw navigation zones, links and paths (changes a project) |
| `nav_bake` | Bake the navmesh (changes a project) |
| `set_controls` | set controls (changes a project) |
| `audio_kit` | Positional audio reference (read-only) |
| `path_kit` | Pathfinding reference (read-only) |
| `world2d_kit` | 2D world reference (read-only) |
| `read_saves` | Saved data of a project (read-only) |
| `anim_kit` | Animation state machine reference (read-only) |
| `check_anim` | Try an animation state machine (read-only) |
| `particle_kit` | 3D particles reference (read-only) |
| `check_particles` | Try 3D particle emitters (read-only) |
| `model_info` | Look at the models of a project (read-only) |
| `import_model` | Import a model into a project (changes a project) |
| `mesh_info` | Look at the editable meshes of a project (read-only) |
| `mesh_edit` | Build or change a mesh with a list of steps (changes a project) |
| `mesh_view` | Draw a text picture of a mesh (read-only) |
| `mesh_read` | Read a mesh as numbers (read-only) |
| `mesh_render` | Draw a mesh as a picture and as numbers (read-only) |
| `texture_info` | Look at the pictures of a project (read-only) |
| `make_texture` | Make a flat colour or gradient picture (changes a project) |
| `generate_texture` | Make a set of textures from a preset (changes a project) |
| `stamp_texture` | Stamp shapes and text onto a picture (changes a project) |
| `view_texture` | See a picture of the project (read-only) |
| `terrain_info` | Look at a terrain (read-only) |
| `make_terrain` | Make a terrain (changes a project) |
| `import_heightmap` | Make a terrain from a height map picture (changes a project) |
| `edit_terrain` | Shape a terrain with strokes (changes a project) |
| `reset_dug_terrain` | Remove dug holes (changes a project) |
| `import_texture` | Import pictures (changes a project) |
| `scene_materials` | Look at the material slots and pictures of a scene file (read-only) |
| `set_object_texture` | Put a picture on an object of a scene file (changes a project) |
| `set_material_slot` | Make or change a named material of a scene file (changes a project) |
| `check_shader` | Check the text of a shader file (read-only) |
| `set_object_shader` | Put a shader on an object of a scene file (changes a project) |
| `shader_status` | Say if the phone compiled a shader file (read-only) |
| `write_starter_shader` | Write a ready-made shader into a project (changes a project) |
| `shader_graph` | Read the node graph of a shader (read-only) |
| `write_shader_graph` | Save a node graph and the shader it makes (changes a project) |
| `sound_info` | Look at the sounds of a project (read-only) |
| `make_sfx` | Make a sound effect (changes a project) |
| `edit_sound` | Edit a sound (changes a project) |
| `remix_sound` | Remix sounds from the library (changes a project) |
| `import_sound` | Import ready-made WAV sounds (changes a project) |
| `voice_line` | Send a line to the voice actor (changes a project) |
| `voice_status` | See the voice lines and takes (read-only) |
| `voice_feedback` | Comment on a take (changes a project) |
| `voice_clear` | Clear the voice lines (changes a project) |
| `move_file` | Rename or move a file (changes a project) |
| `delete_file` | Delete a file (changes a project) |
| `write_file` | write file (changes a project) |
| `replace_in_file` | replace in file (changes a project) |
| `save_progress` | save progress (changes a project) |
| `lock_file` | lock file (changes a project) |
| `unlock_file` | unlock file (changes a project) |
| `file_locks` | file locks (changes a project) |
| `edit_object` | edit object (changes a project) |
| `move_objects` | move objects (changes a project) |
| `remove_objects` | remove objects (changes a project) |
| `add_object` | add object (changes a project) |
| `set_enabled` | set enabled (changes a project) |
| `undo` | undo (changes a project) |
| `export_apk` | export apk (changes a project) |
| `play_project` | Play a project for up to 30 seconds (changes a project) |
| `stop_project` | Stop a run that play_project started (changes a project) |
| `list_mods` | List the PocketKey mods (read-only) |
| `read_mod` | Read a PocketKey mod (read-only) |
| `mod_log` | Read the log of a PocketKey mod (read-only) |
| `mod_versions` | List or read the saved versions of a mod (read-only) |
| `pocketkey_kit` | PocketKey mod reference (read-only) |
| `write_mod` | Save the script of a PocketKey mod (changes a project) |
| `edit_mod` | Change one piece of a PocketKey mod (changes a project) |
| `restore_mod` | Bring back a saved version of a mod (changes a project) |
| `run_mod` | Restart a PocketKey mod and read its log (changes a project) |
| `set_material_maps` | Put maps on a material slot (changes a project) |
| `fetch_texture` | Fetch a picture from the web (changes a project) |
| `workspace_status` | AI workspace of a project (read-only) |
| `workspace_tools` | Read helper scripts (read-only) |
| `workspace_tool_save` | Keep a helper script (changes a project) |
| `request_merge` | Ask the user to merge (changes a project) |
| `request_restore` | Ask the user to restore (changes a project) |
| `job_status` | State of the last changes (read-only) |
| `atlas_info` | List the 2D sprites of a project (read-only) |
| `atlas_view` | Look at a sprite or the sprite sheet (read-only) |
| `atlas_draw` | Draw on a 2D sprite (changes a project) |
| `atlas_make` | Make a frame, night sprite, team colour copy or building (changes a project) |
| `atlas_pack` | Pack the sprites into one sheet (changes a project) |
| `atlas_prerender` | Pre-render a 3D model into sprites (changes a project) |
| `scene2d_info` | Read a 2D or 2.5D scene (read-only) |
| `scene2d_edit` | Edit a 2D or 2.5D scene (changes a project) |
| `team_board` | Team board (read-only) |
| `post_note` | Post a note (read-only) |
| `read_notes` | Read notes (read-only) |
| `add_task` | Add a task (read-only) |
| `claim_task` | Claim a task (read-only) |
| `set_task` | Set task state (read-only) |

### `pocketlight_status`

Shows the app version, the PocketLight engine number, how many projects there are and what this MCP server can do. A good first call. With `project` it also returns that project's progress notes (notes/progress.md.txt) when it has them.

Optional argument `project`. Returns the app version, the engine number (the `engine` of the plugin header contract), the number of projects, the number of tools, and whether write tools are on. With `project` it also returns `progress_notes` (the first 8,000 characters of notes/progress.md.txt, notes/progress.md or notes/progress.txt) and what to do with them.

Example: `{"name":"pocketlight_status","arguments":{}}`

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string",
      "description": "Optional project id. Returns the project's progress notes so you can continue the work of an earlier chat."
    }
  },
  "additionalProperties": false
}
```

### `list_projects`

Lists every plugin and game project on the phone: id, name, version, engine (lua or js), whether it is built in, whether it is switched on, and how many files it has. The id is what the other tools take as `project`.

Argument `include_built_in` (boolean, default false): the plugins that ship with the app are many and usually not what you want, so they are left out unless asked for.

Example: `{"name":"list_projects","arguments":{}}`

Each project has `id`, `name`, `version`, `engine`, `builtIn`, `enabled` and `files`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "include_built_in": {
      "type": "boolean",
      "description": "Also list the plugins that ship with the app. Default false."
    }
  },
  "additionalProperties": false
}
```

### `list_files`

Lists the files inside one project (a plugin zip): path, kind (manifest, main, text or binary) and size in bytes. Scene files are under scenes/, maps under maps/, entities under entities/.

Arguments: `project` (required), `prefix` (optional, for example `scenes/`).

Example: `{"name":"list_files","arguments":{"project":"my.game","prefix":"scenes/"}}`

Errors: `E_NOT_FOUND` when the project id is wrong. When the project has a notes file (notes/progress.md.txt) the answer also holds `progress_notes`: read it first.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string",
      "description": "The project id from list_projects."
    },
    "prefix": {
      "type": "string",
      "description": "Only paths that start with this, for example scenes/."
    }
  },
  "required": [
    "project"
  ],
  "additionalProperties": false
}
```

### `read_file`

Reads a text file of a project (a script, a scene file, a map, an entity, a manifest). Long files come in pieces: use from_line and max_lines to page. A file with one very long line (a map saved as one line) is read by character instead: send from_char and max_chars. Binary files (models, pictures, sounds) cannot be read.

Arguments: `project` and `path` (required), `from_line` (default 1), `max_lines` (default 300, at most 1000). The answer starts with a header line `# <path> lines A-B of N version V` so you know whether there is more. V is the version of the whole file: send it back as `if_version` with write_file so a change made by another AI in the meantime is not wiped. A map or any file with one very long line cannot be paged by line: send `from_char` (counting from 0) and `max_chars` (default 20000, at most 60000) and the header becomes `# <path> chars A-B of N version V`. One answer is at most 60,000 characters.

Example: `{"name":"read_file","arguments":{"project":"my.game","path":"main.lua","from_line":1,"max_lines":200}}`

Errors: `E_NOT_FOUND` (project or file), `E_BINARY`, `E_ARGS`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string",
      "description": "The project id from list_projects."
    },
    "path": {
      "type": "string",
      "description": "The file path from list_files, for example main.lua or scenes/house.json."
    },
    "from_line": {
      "type": "integer",
      "description": "First line to return, counting from 1. Default 1."
    },
    "max_lines": {
      "type": "integer",
      "description": "How many lines to return, 1 to 1000. Default 300."
    },
    "from_char": {
      "type": "integer",
      "description": "First character to return, counting from 0. Use it for a file with one very long line. Default: read by line."
    },
    "max_chars": {
      "type": "integer",
      "description": "How many characters to return with from_char, 1 to 60000. Default 20000."
    }
  },
  "required": [
    "project",
    "path"
  ],
  "additionalProperties": false
}
```

### `search_files`

Finds text in the files of one project and lists every match with its file, line number and the line. Use it to find where to edit instead of reading a whole file. Binary files are skipped.

Arguments: `project` and `query` (required), `regex` (default false: query is plain text), `ignore_case` (default true), `prefix` (only paths that start with it, for example `maps/`), `context` (lines shown before and after each match, 0 to 3, default 0), `max_results` (1 to 500, default 40), `offset` (skip that many matches, to page: the header says which offset to send next). Editable meshes (`*.mesh.json`, huge files of numbers) are skipped unless `prefix` starts with `models/`, which is what made searches slow. A match is one line `path:line: text`, a context line is `path-line- text`, and a line longer than 200 characters is cut with its length. The first line of the answer says how many matches there are in all, so you know when the list was cut.

Example: `{"name":"search_files","arguments":{"project":"my.game","query":"function restoreMap"}}`

Errors: `E_NOT_FOUND` (project), `E_ARGS` (a missing query or a bad regular expression).

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string",
      "description": "The project id from list_projects."
    },
    "query": {
      "type": "string",
      "description": "The text to look for, or a regular expression when regex is true."
    },
    "regex": {
      "type": "boolean",
      "description": "Treat query as a regular expression. Default false."
    },
    "ignore_case": {
      "type": "boolean",
      "description": "Ignore upper and lower case. Default true."
    },
    "prefix": {
      "type": "string",
      "description": "Only paths that start with this, for example maps/."
    },
    "context": {
      "type": "integer",
      "description": "Lines to show before and after each match, 0 to 3. Default 0."
    },
    "max_results": {
      "type": "integer",
      "description": "Most matches to show, 1 to 500. Default 40."
    },
    "offset": {
      "type": "integer",
      "description": "Skip this many matches first, to page through a long list. Default 0."
    }
  },
  "required": [
    "project",
    "query"
  ],
  "additionalProperties": false
}
```

### `file_outline`

Lists the functions, the `-- ---------- section ----------` headers and the top-level tables of a Lua or JavaScript file with their line numbers, so you can jump to the right place with read_file (from_line) instead of searching a file of thousands of lines.

Arguments: `project` (required), `path` (default main.lua, else main.js), `filter` (only entries that contain the text), `offset` and `max_entries` (1 to 600, default 300). Each entry is `line: text`. The header gives the number of lines of the file and the number of entries, so you know whether to page. A section header is a comment such as `-- ---------- tanks ----------`. It changes nothing.

Example: `{"name":"file_outline","arguments":{"project":"my.game","filter":"tank"}}`

Errors: `E_NOT_FOUND` (project or file), `E_BINARY`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string",
      "description": "The project id from list_projects."
    },
    "path": {
      "type": "string",
      "description": "The script. Default main.lua (or main.js)."
    },
    "offset": {
      "type": "integer",
      "description": "Skip this many entries, to page. Default 0."
    },
    "max_entries": {
      "type": "integer",
      "description": "Most entries to show, 1 to 600. Default 300."
    },
    "filter": {
      "type": "string",
      "description": "Only entries that contain this text (not case sensitive), for example tank."
    }
  },
  "required": [
    "project"
  ],
  "additionalProperties": false
}
```

### `scene_objects`

Reads a scene file (scenes/<name>.json) the way the Studio opens it, with the linked map and the entities worked out, and lists its objects: id, model, position, rotation, scale, visible. An object attached to another also has parent, and its position, rotation and scale are relative to it. Also gives the camera, the number of lights and any problems found in the file.

Arguments: `project` (required), `path` (optional, default the first scene file), `offset` (default 0), `max_objects` (default 100, at most 500). The answer has `total` so you can page with `offset`. `problems` lists what is wrong in the file (a missing map, a bad entity name); an empty list means the file loaded cleanly.

Example: `{"name":"scene_objects","arguments":{"project":"my.game","path":"scenes/house.json"}}`

Errors: `E_NOT_FOUND`, `E_ARGS` (the path is not under `scenes/`), `E_FAILED` (the file is not valid scene JSON).

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string",
      "description": "The project id from list_projects."
    },
    "path": {
      "type": "string",
      "description": "The scene file, for example scenes/house.json. Default: the first scene file of the project."
    },
    "offset": {
      "type": "integer",
      "description": "Skip this many objects. Default 0."
    },
    "max_objects": {
      "type": "integer",
      "description": "How many objects to return, 1 to 500. Default 100."
    }
  },
  "required": [
    "project"
  ],
  "additionalProperties": false
}
```

### `read_log`

Reads the newest lines of a project's script log (what kb.log and the engine wrote while it ran), oldest first. Each line is `HH:mm:ss.SSS [D|I|W|E] text`. Use level E to see only errors.

Arguments: `project` (required), `level` (optional, `E`, `W`, `I` or `D`), `max_lines` (default 100, at most 500). The log is kept in memory while the app runs, so an empty log can mean the project has not run since the app started.

Example: `{"name":"read_log","arguments":{"project":"my.game","level":"E"}}`

Errors: `E_NOT_FOUND`, `E_ARGS`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string",
      "description": "The project id from list_projects."
    },
    "level": {
      "type": "string",
      "enum": [
        "E",
        "W",
        "I",
        "D"
      ],
      "description": "Only lines of this level. E is error, W warning, I info, D debug. Default: all."
    },
    "max_lines": {
      "type": "integer",
      "description": "How many of the newest lines, 1 to 500. Default 100."
    }
  },
  "required": [
    "project"
  ],
  "additionalProperties": false
}
```

### `check_syntax`

Compiles a script file of a project without running it, with the same Lua or QuickJS that runs plugins, and reports the first syntax mistake with its line. Default file: the main script.

Arguments: `project` (required), `path` (optional, a .lua or .js file; default the main script). Answers `OK` or `line N: message` followed by the text of that line. The compilers stop at the first mistake, so fix it and call again for the next one.

Example: `{"name":"check_syntax","arguments":{"project":"my.game"}}`

Errors: `E_NOT_FOUND`, `E_BINARY`, `E_UNAVAILABLE` (this phone cannot run the checker).

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string",
      "description": "The project id from list_projects."
    },
    "path": {
      "type": "string",
      "description": "The script file, for example main.lua. Default: the project's main script."
    }
  },
  "required": [
    "project"
  ],
  "additionalProperties": false
}
```

### `read_console`

Reads the newest lines of this MCP server's own console: every call made to it with its time, tool, input, result, milliseconds and, for a failure, the error code and hint. Use it to see why one of your calls failed.

Arguments: `only_errors` (default false), `max_lines` (default 30, at most 200). The console keeps the newest 300 entries in memory; the token is never in it.

Example: `{"name":"read_console","arguments":{"only_errors":true}}`

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "only_errors": {
      "type": "boolean",
      "description": "Only failed calls. Default false."
    },
    "max_lines": {
      "type": "integer",
      "description": "How many of the newest entries, 1 to 200. Default 30."
    }
  },
  "additionalProperties": false
}
```

### `read_docs`

Reads the manuals that come with the app, so you can learn how PocketLight works instead of guessing: the plugin API (`plugins`), how the engine draws a frame (`rendering`) and the project file formats (`pocketlight`). Needs no Write switch.

PocketLight is a low-poly 3D engine. It uses Jolt Physics (`kb.physics`), +Y is up, the world is right-handed, and scripts are Lua or JavaScript. Read the manual before you guess how something works.

Start with no arguments: the list of manuals. Then `doc` alone gives the outline with section numbers, and `doc` with `topic` gives one section (a number, or a word of its heading). `query` searches every line of the manuals, or only `doc`, and shows the section of each hit. A long section comes in parts of about 24,000 characters, and the answer ends with the `offset` to continue from. Ask for sections, not everything: that keeps the cost low.

If you are lost, read the `rendering` manual first: it says what the engine does and does not do.

Examples: `{"name":"read_docs","arguments":{}}`, `{"name":"read_docs","arguments":{"doc":"plugins","topic":"Physics"}}` and `{"name":"read_docs","arguments":{"query":"kb.physics"}}`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "doc": {
      "type": "string",
      "description": "Which manual: plugins, rendering or pocketlight. Leave out to list them."
    },
    "topic": {
      "type": "string",
      "description": "One section of the manual: its number from the outline, or a word of its heading, for example Physics."
    },
    "query": {
      "type": "string",
      "description": "Search the lines of the manuals for this text instead (all of them, or only doc)."
    },
    "offset": {
      "type": "integer",
      "description": "Where to continue a long section, from the continues line of the last answer. Default 0."
    }
  },
  "additionalProperties": false
}
```

### `read_perf`

Reads what the 3D layers recorded while a game ran on the phone: a verdict that names the bottleneck (GPU, scene preparation, draw calls or the script), where the GL thread's time went, the worst frames with a cause each, a timeline with one row per second, how often the game's script ticks and how long a tick takes, or the whole diagnostic report. The recorder is always on and needs no Write switch.

Use it when a game is slow, or when you cannot tell whether it is. You play blind, and this is how you see. The recorder fills while a 3D game draws on the phone (the game screen, or the Studio's Scene tab) and nothing has to be switched on. A run that `play_project` makes in the background draws nothing, so it leaves nothing to read.

Start with `verdict`. It says in plain words whether the GL thread is the limit or is waiting, and which part is the bottleneck: the GPU (the buffer swap waits), CPU scene preparation (too many objects), draw calls, or the script (the loop has nothing new to draw). Then `layers` shows where each millisecond of the draw went (scene, collect, sort and groups, snapshot, swap), `worst` lists the slowest frames with a cause each (and says when the garbage collector ran in that second), and `timeline` gives one row per second with fps, frame and draw times, objects, resolution, heat, heap and collections, so you see when it got bad. `ticks` is about the script and not the GL thread: how many times a second the game's script ticks, what a tick costs (the kb.scene call and the rest of the script apart), the step the ticker chose (it holds a game to 15 ticks a second when a tick is expensive), the objects per kb.scene call and the allocation per second. The verdict adds the same lines at its end, so read `ticks` when the verdict says the script. `report` returns the whole diagnostic report that Share diagnostic report sends, in parts of about 24,000 characters; the answer ends with the offset to continue from. Many lines of that report fill only while Collect timings is on (Diagnostics page), and the answer says whether it is.

Every answer starts with a memory line: the memory budget of one plugin on this phone (an eighth of its RAM, between 128 MB and 1 GB), how much each plugin holds and how close that is to the stop (from 80% it says close to the limit), and a STOPPED for memory note for a plugin that reached 95%, which is stopped and switched off. The report view has a Plugin memory block with the numbers by kind (scene objects, models on the GPU, pictures on the GPU, Lua heap). Only those are counted, so the real use is a little higher: slow down when the line says close to the limit, and send fewer objects or smaller pictures.

To measure one thing: `mark_perf` with `reset` true, let the game run for 30 seconds with the camera moving, then `read_perf`. Compare two runs only with the same resolution setting. A gap of 100 ms or more after idle passes is a still scene with nothing to draw, so it is counted apart and never as a slow frame.

`monitor` is about the phone and not the game: total CPU load (or only this app's when the phone hides the rest), the clock of every core against its hardware maximum (a clock far under the maximum under load is throttling), the thermal status, the GPU load where the phone has a readable file for it (it says when it has none), the memory of the app and of the phone, and the busiest threads of the app. Reading it starts the monitor, which then samples once a second for 10 minutes, so the first read after a long pause holds only a few seconds: call `mark_perf`, let the game run for 30 seconds, then read `monitor` and `verdict` together to tell a GPU limit from heat or a busy thread.

Examples: `{"name":"read_perf","arguments":{}}`, `{"name":"read_perf","arguments":{"view":"timeline","seconds":60}}` and `{"name":"read_perf","arguments":{"view":"report"}}`.

Errors: `E_ARGS` for an unknown view, `E_UNAVAILABLE` when the report or the monitor cannot be built.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "view": {
      "type": "string",
      "enum": [
        "verdict",
        "layers",
        "worst",
        "timeline",
        "ticks",
        "all",
        "report",
        "monitor"
      ],
      "description": "What to read: verdict (default), layers, worst, timeline, ticks (how often the script ticks, what a tick costs and the ticker's step), all (verdict, layers, worst and the last 20 seconds) report (the whole diagnostic report, in parts) or monitor (CPU load, core clocks, heat, GPU load where the phone gives it, memory and the busiest threads of the app, once a second)."
    },
    "layer": {
      "type": "string",
      "description": "One 3D layer, for example world. Default: the layer that costs the most."
    },
    "seconds": {
      "type": "integer",
      "description": "For timeline, ticks and monitor: how many of the newest seconds, 5 to 300. Default 30."
    },
    "offset": {
      "type": "integer",
      "description": "For report: where to continue a long report, from the continues line of the last answer. Default 0."
    }
  },
  "additionalProperties": false
}
```

### `perf_objects`

Switches the per-object cost measuring on or off and reads it: for each 3D object the milliseconds the renderer spends sending it, its share of the scene, its triangles and draw calls. It names the objects that cost the most.

Use it after `read_perf` says the scene is the cost, to find which objects cost it. Call `start`, let the game run on the phone for 10 seconds or more with the camera moving, then call `read` (it can be read again and again while it runs), and call `stop` when you are done: measuring adds a clock read to every object. The table lists the most expensive objects first: `ms` per frame, the `share` of all measured objects, triangles and draw calls per frame, and the cost in ms per 1,000 triangles. Objects that are drawn together as instances of one call share that call's time in equal parts, and an object that was not drawn lately (hidden, behind the camera) is not listed.

Without `sync` the time is the cost of sending the object, because a phone's GPU works after the calls are sent. With `sync` true the renderer waits for the GPU after every object, so the time also holds the GPU work, but the game runs much slower and every wait has a fixed cost: compare objects with each other and do not add them up to the frame time. The Studio's cost panel uses the same switch, and it switches the measuring off when the user leaves the Scene tab, so call `start` again if `read` says it is off.

Example: `{"name":"perf_objects","arguments":{"action":"start"}}`, then later `{"name":"perf_objects","arguments":{"action":"read","limit":10}}`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "action": {
      "type": "string",
      "enum": [
        "start",
        "read",
        "stop"
      ],
      "description": "start switches the measuring on, read shows the table (default), stop switches it off."
    },
    "sync": {
      "type": "boolean",
      "description": "With start: wait for the GPU after every object, so the time also holds the GPU work. Exact, but the game runs much slower. Default false."
    },
    "limit": {
      "type": "integer",
      "description": "With read: how many objects, 1 to 40. Default 15."
    }
  },
  "additionalProperties": false
}
```

### `mark_perf`

Writes a note on the recorder's timeline (for example "started driving") and can empty the recorder first, so the next read_perf holds only the run you are about to make.

Use it to cut a measurement into runs. `reset` true empties everything the recorder holds (frames, timeline, worst frames and notes), then writes the label as the first note. Without `reset` the note only goes on the timeline, in the row of the second it was written, so you can match a stutter to what you did. `play_project` and `stop_project` write their own notes (`mcp play started` and `mcp play stopped`). It changes only the recorder, never a project, so it needs no Write switch.

Example: `{"name":"mark_perf","arguments":{"label":"drive start","reset":true}}`

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "label": {
      "type": "string",
      "description": "The note, up to 80 characters. Default mark."
    },
    "reset": {
      "type": "boolean",
      "description": "Empty the recorder before the note. Default false."
    }
  },
  "additionalProperties": false
}
```

### `scene_flicker`

Reads the flicker check of the scene the PocketLight Studio shows: how many objects share a surface with another object that looks different (z-fighting, the picture flickers as the camera moves, and both are drawn for nothing), which pairs, where the shared surface is, and which objects are in the most pairs. Also counts identical objects in the same place (drawn twice). Read-only.

Use it when a scene flickers, or after building a map from boxes and planes (a road on the ground, a floor in a slab, walls that overlap). The check runs while the Scene tab of the Studio shows the scene, a second or two after it changes, so open that tab first. It compares the boxes of objects that are not turned (or turned by whole quarter turns); a round model can be reported when its surface does not really meet the other. Objects that look the same (same model, colour and picture) are not counted as flicker. It changes nothing and needs no Write switch.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {}
}
```

### `game_screenshot`

Gives you eyes on the running game: a picture of the game screen. It returns the screenshots that play_project took (capture), or takes one now of the game that is on screen (now true), also while the user plays in the Studio. Needs no Write switch.

Two ways to use it. 1) Call play_project with capture, for example [1, 3, 5], then call game_screenshot with wait_seconds 6: it waits until the last shot is taken and answers with all of them in one picture, read left to right and top to bottom, with the second of each shot. 2) Send now true while a game is on the screen (the Studio's Scene tab, or the game screen) and you get a picture of what the user sees. With no arguments it gives the shots of the last round again.

Use it to check what Lua does and the mesh tools cannot show: a suspension, scrolling tracks, a recoil, the camera, the effects. Each shot is shrunk so that its longest side is at most 400 pixels and at most 12 shots are kept. Only the game's own GL surface is read, never the rest of the phone's screen. A run in the background draws nothing, so there is nothing to see. If no frame is drawn in time the answer says so: put the Studio on its Scene tab and try again.

Example: `{"name":"game_screenshot","arguments":{"now":true}}`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string",
      "description": "Optional project id. Only that project's game is read."
    },
    "now": {
      "type": "boolean",
      "description": "Take one screenshot as soon as the next frame is drawn."
    },
    "wait_seconds": {
      "type": "integer",
      "description": "Wait up to this many seconds (0 to 30) for shots that are still due. Default 0, or 4 with now."
    }
  }
}
```

### `physics_snapshot`

Lists the bodies of the running game's physics world: kind, shape, mass, position, rotation, velocity, spin, asleep or active, friction, restitution, damping and size. Needs no Write switch.

Use it while a game runs (play_project, or the user plays in the Studio) to see what the physics really holds: whether a tank's hull body is where its model is, how heavy it is, whether it fell asleep, how fast it spins. Positions are in metres, rotations in degrees (the order the 3D scene uses), spin in radians per second. Static bodies (the ground, buildings) are one body each and are skipped unless include_static is true.

Example: `{"name":"physics_snapshot","arguments":{"limit":20}}`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string",
      "description": "Optional. Only the worlds of the plugin whose id contains this text."
    },
    "world": {
      "type": "integer",
      "description": "Optional world number (from the answer of an earlier call)."
    },
    "limit": {
      "type": "integer",
      "description": "At most this many bodies (1 to 400, default 60)."
    },
    "include_static": {
      "type": "boolean",
      "description": "Also list static bodies (scenery). Default false."
    }
  }
}
```

### `physics_contacts`

The last contacts that began in the running game's physics world, with the two body ids, the point, the normal, the penetration depth and how fast the bodies approached each other. Needs no Write switch.

The world keeps the last 128 contacts that began, apart from the queue the game itself reads with kb.physics.contacts, so reading here never steals a contact from the game. A high approach speed with a small depth is a hard hit; a deep depth is a body stuck in another. Contacts that go on from frame to frame are not listed again, only the moment two bodies meet.

Example: `{"name":"physics_contacts","arguments":{"limit":10}}`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string",
      "description": "Optional. Only the worlds of the plugin whose id contains this text."
    },
    "world": {
      "type": "integer",
      "description": "Optional world number (from the answer of an earlier call)."
    },
    "limit": {
      "type": "integer",
      "description": "At most this many contacts (1 to 128, default 32). The newest are kept."
    }
  }
}
```

### `physics_query`

Asks the running game's physics world: which bodies a ray hits (nearest first, with distance, point and normal), or which bodies touch a sphere. Needs no Write switch.

raycast: send origin and direction, for example straight down from above a tank to find the ground under it. overlap: send center and radius to list what is inside a blast or a trigger. A body id from the answer can be looked up in physics_snapshot.

Example: `{"name":"physics_query","arguments":{"kind":"raycast","origin":[0,10,0],"direction":[0,-1,0],"all":true}}`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string",
      "description": "Optional. Only the worlds of the plugin whose id contains this text."
    },
    "world": {
      "type": "integer",
      "description": "Optional world number (from the answer of an earlier call)."
    },
    "kind": {
      "type": "string",
      "enum": [
        "raycast",
        "overlap"
      ],
      "description": "raycast (default) or overlap."
    },
    "origin": {
      "type": "array",
      "items": {
        "type": "number"
      },
      "description": "raycast: where the ray starts [x, y, z]."
    },
    "direction": {
      "type": "array",
      "items": {
        "type": "number"
      },
      "description": "raycast: where it goes [x, y, z]."
    },
    "max_distance": {
      "type": "number",
      "description": "raycast: how far, in metres (default 100)."
    },
    "all": {
      "type": "boolean",
      "description": "raycast: list every body on the ray, not only the nearest (up to 32)."
    },
    "center": {
      "type": "array",
      "items": {
        "type": "number"
      },
      "description": "overlap: the sphere's centre [x, y, z]."
    },
    "radius": {
      "type": "number",
      "description": "overlap: the sphere's radius in metres."
    }
  }
}
```

### `physics_vehicles`

Lists the vehicles (cars and tanks made with kb.physics.addVehicle) and the constraints (hinges, sliders, joints) of the running game's physics world, with each wheel's position, spin, steering, suspension length and whether it touches the ground. Needs no Write switch.

Use it to check a suspension: a wheel that is "in the air" while the tank stands on the ground has a suspension that is too short or a wheel that is too high. Engine rpm and gear are listed for each vehicle. Constraints show their type, the two bodies (or the world) and, for a hinge or a slider, the current angle or position.

Example: `{"name":"physics_vehicles","arguments":{}}`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string",
      "description": "Optional. Only the worlds of the plugin whose id contains this text."
    },
    "world": {
      "type": "integer",
      "description": "Optional world number (from the answer of an earlier call)."
    }
  }
}
```

### `ui_kit`

Explains kb.ui (in-game controls) and shows a project's controls.lua.

Call it before set_controls.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    }
  }
}
```

### `set_camera_25d`

Sets the fixed 2.5D corner view of a scene file. x, y, z is the point looked at and size the width of the level. Needs the Write switch.

Call it once after the level is built.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "x": {
      "type": "number"
    },
    "y": {
      "type": "number"
    },
    "z": {
      "type": "number"
    },
    "size": {
      "type": "number"
    }
  },
  "required": [
    "project",
    "path"
  ]
}
```

### `place_tile_map`

Adds an 8 by 8 tile map of 3D blocks to a scene file. rows is 8 texts of 8 letters: g grass, p path, w water, W wall, h hill. Needs the Write switch.

Each tile is 2 units wide; the map is centred on the origin.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "rows": {
      "type": "array",
      "items": {
        "type": "string"
      }
    }
  },
  "required": [
    "project",
    "path",
    "rows"
  ]
}
```

### `scene_pick`

Says which object of a scene file is under the point x, y of a view of width by height, seen by the file's camera.

The same test as kb.scenePick in a game.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "x": {
      "type": "number"
    },
    "y": {
      "type": "number"
    },
    "width": {
      "type": "integer"
    },
    "height": {
      "type": "integer"
    }
  },
  "required": [
    "project",
    "path"
  ]
}
```

### `nav_info`

Shows the navmesh settings, bake state, zones, links, waypoints and object roles of a scene file.

path is the scene file, such as scenes/main.json. The drawings and bakes are kept in nav/<scene>.json.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    }
  },
  "required": [
    "project",
    "path"
  ]
}
```

### `nav_setup`

Sets the agent size of soldier or tank bakes, the path costs of mud, water and road, and the role of objects. Needs the Write switch.

roles is {"object id": "auto" | "ground" | "block" | "ignore"}. Mark moving units ignore, or they block the ground where they stand.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "unit": {
      "type": "string"
    },
    "radius": {
      "type": "number"
    },
    "height": {
      "type": "number"
    },
    "climb": {
      "type": "number"
    },
    "slope": {
      "type": "number"
    },
    "cell": {
      "type": "number"
    },
    "mud": {
      "type": "number"
    },
    "water": {
      "type": "number"
    },
    "road": {
      "type": "number"
    },
    "roles": {
      "type": "object"
    }
  },
  "required": [
    "project",
    "path"
  ]
}
```

### `nav_draw`

Adds or removes a blocked or costly zone, a jump, ladder or door link, or a waypoint. Needs the Write switch.

action is add_zone (kind block, mud, water or road; points), add_link (kind jump, ladder or door; from, to), add_point (at, optional join), join (index, join) or remove (kind zone, link or point; index).

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "action": {
      "type": "string"
    },
    "kind": {
      "type": "string"
    },
    "points": {
      "type": "array",
      "items": {
        "type": "array"
      }
    },
    "from": {
      "type": "array",
      "items": {
        "type": "number"
      }
    },
    "to": {
      "type": "array",
      "items": {
        "type": "number"
      }
    },
    "two_way": {
      "type": "boolean"
    },
    "at": {
      "type": "array",
      "items": {
        "type": "number"
      }
    },
    "join": {
      "type": "integer"
    },
    "index": {
      "type": "integer"
    }
  },
  "required": [
    "project",
    "path",
    "action"
  ]
}
```

### `nav_bake`

Bakes the soldier and tank navmeshes of a scene file on the phone and saves them with the project. Needs the Write switch.

A game loads a bake with kb.nav.load("nav/main.json", "soldier") and does not bake at start. The answer gives polygons, bake time and memory.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "unit": {
      "type": "string"
    }
  },
  "required": [
    "project",
    "path"
  ]
}
```

### `set_controls`

Writes controls.lua, the in-game controls of a Lua project. Needs the Write switch on the phone.

Writes controls.lua, the in-game controls of a Lua project.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "controls": {
      "type": "array",
      "items": {
        "type": "object"
      }
    }
  },
  "required": [
    "project"
  ]
}
```

### `audio_kit`

Explains kb.audioListener and the pos, doppler, refDistance and rolloff options of kb.playAudio and kb.setAudio, and shows the audio lines of a project's main.lua.

Call it before you add sound to a 3D project.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    }
  }
}
```

### `path_kit`

Explains kb.path (grid A* and waypoint graphs) and shows the kb.path lines of a project's main.lua.

Call it before you add enemies or characters that walk to a place.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    }
  }
}
```

### `world2d_kit`

Explains kb.world2d: tile maps, units, buildings, top-down and isometric, building chunks and iso occlusion (`world:stats()`, log line `world2d: N of M buildings are hidden`), and depth since 12.3.0 beta 13 (`relief`, `lift`, lights, glow, lines, text, bars; log line `world2d: relief on`).

Call it before you make a 2D or 2.5D game.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {}
}
```

### `read_saves`

Lists the save slots and high-score boards of a project. With slot it shows the data of one slot, with board the scores of one board.

Use it to check what a game really saved. Nothing is changed.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "slot": {
      "type": "string"
    },
    "board": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `anim_kit`

Explains animation state machines (anim = { machine = ... }, params, triggers, blend states, layers with bone masks) and shows the machine lines of a project's main.lua.

Call it before you animate a character. Then try your definition with check_anim.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    }
  }
}
```

### `check_anim`

Runs a machine definition through the engine's own parser and plays it for a few seconds against a list of events, without a phone or a game. Tells what is wrong and which states play when.

Example: machine = {params:{speed:0},start:"idle",states:{idle:{clip:"Idle"},run:{clip:"Run"}},transitions:[{from:"idle",to:"run",when:"speed > 0.1"}]} with steps = [{at:0.5,params:{speed:2}}] shows idle, then a 0.2 s fade to run at 0.5 s. The answer lists the engine's problem lines first (the same ones the game's log would show), then the state changes with their weights, then the end state. It changes nothing and needs no Write switch.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "machine": {
      "type": "object",
      "description": "The table you give to anim = { machine = ... }."
    },
    "clips": {
      "type": "object",
      "description": "Clip name to length in seconds, for example {\"Walk\":0.8,\"Run\":0.6}. A clip without a length counts one second."
    },
    "steps": {
      "type": "array",
      "description": "Events: { at: seconds, params: {name: value}, trigger: name, weights: {layer: 0..1} }.",
      "items": {
        "type": "object"
      }
    },
    "seconds": {
      "type": "number",
      "description": "How long to play, 0.1 to 60, default 3."
    }
  },
  "required": [
    "machine"
  ]
}
```

### `particle_kit`

Explains 3D particle emitters (particles = { name = { rate, life, speed, size, color, shape, max, ... } }), the caps of each quality tier and what particles cost, and shows the particle lines of a project's main.lua.

Call it before you add smoke, sparks, dust or rain. Then try your emitters with check_particles.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    }
  }
}
```

### `check_particles`

Runs emitter definitions through the engine's own parser and simulates them for a few seconds on each quality tier, without a phone or a game. Tells what is wrong and how many particles would be alive.

Example: particles = {smoke:{rate:40,life:3,max:200}} on all tiers shows High keeping about 120 alive while Low is cut to 64 and says so. The numbers are counts, not a measurement of the draw cost: the cost depends on size and fill, so test the real scene on the phone and read the report. It changes nothing and needs no Write switch.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "particles": {
      "type": "object",
      "description": "The table you give to particles = ..., emitter name to fields."
    },
    "seconds": {
      "type": "number",
      "description": "How long to simulate, 0.5 to 30, default 4."
    },
    "tier": {
      "type": "string",
      "enum": [
        "low",
        "medium",
        "high",
        "all"
      ],
      "description": "Default all."
    }
  },
  "required": [
    "particles"
  ]
}
```

### `model_info`

Reads the model files of a project (.glb, .gltf, .obj) with the engine's own loader and reports triangles, vertices, parts, materials, bones, clips, pictures, the size in units and warnings for a cheap phone. Without path it reports up to 8 models.

Call it after import_model, or before you place a model in a scene, to learn its size and its cost. A model made in centimetres comes out far too big: the report says so and names the fix (scale or fit in the models option). A .gltf is checked for its .bin and pictures, and the answer lists what is missing. The limits behind the warnings are rules of thumb for a Redmi 9C, not measurements: the Cost panel of the Scene tab shows what a model really costs. It changes nothing and needs no Write switch.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "One model file, for example models/fox.glb."
    }
  },
  "required": [
    "project"
  ]
}
```

### `import_model`

Adds model files to the models/ folder of a project: a .glb, or a .gltf with its .bin and pictures, or a .obj with its .mtl and pictures. Reads each model first with the engine's own loader and refuses one it cannot read. Names are made safe and the references inside the files are changed to match. With license, author and source it also writes models/<name>.license.json. Needs the Write switch on the phone.

Send each file as base64 (a binary file) or as text (a .obj, .mtl or .gltf). One call carries about 700 KB of files, because the request body is limited to 1 MB and base64 adds a third; a bigger model goes in with the Import model button of the Files tab (up to 4 MB a file). Send all files of one model in the same call, so the .gltf finds its .bin and pictures. Send dry_run: true to get the report without saving anything. A file that is already there is replaced, and undo brings the old project back. Ask the user for the licence of a model you did not make: a model without a stated licence should stay out of a project that is shared. Use model_info afterwards to check the size.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "files": {
      "type": "array",
      "items": {
        "type": "object",
        "properties": {
          "name": {
            "type": "string"
          },
          "base64": {
            "type": "string"
          },
          "text": {
            "type": "string"
          }
        },
        "required": [
          "name"
        ]
      }
    },
    "license": {
      "type": "string"
    },
    "author": {
      "type": "string"
    },
    "source": {
      "type": "string"
    },
    "dry_run": {
      "type": "boolean"
    }
  },
  "required": [
    "project",
    "files"
  ]
}
```

### `mesh_info`

Reads the editable meshes of a project (models/<name>.mesh.json, made by the Mesh button of the Studio or by mesh_edit) and reports faces, triangles, points, colours, parts, the size in units, whether the .glb beside it is saved, and warnings. Without path it reports up to 8 meshes.

Call it to see what a model made in the mesh editor holds before you put it in a scene. The .glb that a game loads is made from the mesh file when the user saves in the editor or when mesh_edit runs; call model_info on that .glb for the engine's own report (parts, materials, size). A mesh file that cannot be read is listed with the reason. It changes nothing and needs no Write switch. To change a mesh, call mesh_edit. With points: true it also lists the numbered points of the mesh (up to 200), the numbers that the point steps of mesh_edit use. A mesh with animation clips lists each clip: its name, its length, whether it loops and the keys it has on which parts.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "One mesh file, for example models/tank.mesh.json."
    },
    "points": {
      "type": "boolean",
      "description": "Also list the numbered points (up to 200), for the point steps of mesh_edit."
    }
  },
  "required": [
    "project"
  ]
}
```

### `mesh_edit`

Builds or changes an editable mesh (models/<name>.mesh.json) with a list of steps and saves it with the .glb beside it (and the painted picture, when there is one), like Save in the mesh editor: unwrap into a picture and paint it, bones with weights, add a shape of a size at a place, pick faces, move, scale, rotate, mirror, array, extrude, inset, paint, delete, bevel edges, bake shadows, move single points, cut with a knife, bridge faces, merge points, cut or join two parts, put modifiers (mirror, array, solidify, subdivide, decimate, camo) on parts, make parts with pivots and make animation clips with keyframes on the parts. Needs the Write switch on the phone.

path is models/<name>.mesh.json. If it exists the steps change it; if not, a new mesh starts empty. fresh: true starts a new mesh in place of an existing one. ops is a list of up to 200 steps, run in order; if one fails nothing is saved and the error names the step (1 is the first). Every step has op and works on the picked faces; a new shape is picked at once. Units are the model's own units (the editor's grid is 1 unit). Steps: add { shape: box|cylinder|wedge|plane, sides: 3 to 64 for a cylinder (default 8; n sides make 4n - 4 triangles), size: [x, y, z] or one number (default 1; a box is 1 unit big), at: [x, y, z], rotate: [x, y, z] degrees, color: "#RRGGBB" (default: the colour of the last add, else grey), part: name of an existing part }; select { all: true } or { none: true } or { piece: true } (the whole shape that holds the picked faces) or { part: name } or { faces: [numbers] }; move { by: [x, y, z] }; scale { by: [x, y, z] or one number }, round the middle of the picked faces; rotate { degrees: [x, y, z], about: [x, y, z] (optional, default the middle of the picked faces) }, turning round x first, then y, then z; extrude { dist } along the face, negative goes in; inset { width, depth } makes a smaller copy of each picked face inside it, width units from the edges, joined to the old edges by slanted faces, then moves the copy depth along the face (more than 0 is a raised panel, less than 0 a sunk one, default 0) and picks the copies; paint { color }; delete; mirror { axis: x|y|z, at: number (default 0) } copies the picked faces to the other side of that plane, as a mirror image that is picked afterwards; array { count: 2 to 64, offset: [x, y, z] } makes count - 1 more copies of the picked faces, each one offset further, and picks all of them; part { name, pivot: "middle" | "bottom" | "origin" | [x, y, z], parent: part name or "" for none } puts the picked faces into the part (made when it is new; the pivot of a new part is the middle of its faces unless you send one). A model always has the part body. The .glb has one node for each part: a part turns round its pivot and its parent part carries it, so a turret on a hull is { op: "part", name: "turret", pivot: "bottom", parent: "body" }. bevel { width, edges: "sharp" (default) or "outline" or [[a, b], ...], angle: degrees (default 35) } cuts the corner of edges into a slanted strip that is width units wide, so the edge catches the light. sharp bevels the edges of the picked faces (of every face when none are picked) where two faces meet at angle degrees or more, outline bevels the edge round the picked faces, and a list names edges by the numbers of their two points (see mesh_info with points: true). An edge can be bevelled when two faces share it and each end of it meets exactly three faces, like the edges of a box or a wedge; the answer counts the edges that were done and the ones that were left. Bevel renumbers the points and lets the picked faces go; shadow { strength: more than 0 and at most 2, default 1 } bakes a soft shadow into the colours of the picked faces (of every face when none are picked): a face that has other faces close in front of it, in a corner or a gap, gets darker, but never below 30 % of its colour. The shadow is part of the saved colours, so it costs nothing in the game, and paint brings a colour back; move_points { points: [numbers], by: [x, y, z] } moves single points and stretches the faces that use them; weld { points: [numbers] } joins two or more points into one point in their middle and drops a face that is left with fewer than three points; delete_points { points: [numbers] } deletes the faces that use the points. Weld and delete_points renumber the points and let the picked faces go. Animation (a clip is a named animation of the parts, kept in the mesh file and shown by the timeline of the editor; it is saved in the .glb too, so a game can play it by name): clip { name, duration: seconds from 0.1 to 60 (default 1), loop: true or false (default true) } makes a clip, or changes the length and the loop of a clip that exists; key { clip, part, t: seconds, pos: [x, y, z], rot: [x, y, z], scale: [x, y, z] } sets the pose of a part at the time t: pos is how far the part moved from where it stands, rot how many degrees it turned round its pivot (x first, then y, then z) and scale how much it grew (more than 0, or one number); a value you leave out keeps what the part has at that time, so { op: "key", clip: "drive", part: "turret", t: 2, rot: [0, 90, 0] } is enough; between two keys every number slides in a straight line, and before the first and after the last key the part keeps that pose; delete_key { clip, part, t }; clear_track { clip, part } removes every key of a part; delete_clip { clip }. key also takes ease: linear (default), smooth, in, out or step, for the way from that key to the next; copy_pose { clip, part, t, to_part (default the same), to_t (default t), flip } sets a key with the pose of another part or time, flip mirrors it left to right; loop_cut { edge: [a, b], ratio: 0.01 to 0.99 (default 0.5) } cuts the strip of four-sided faces that the edge crosses. Modelling tools: knife { points: [a, b] } cuts the face that has both points as corners, not next to each other, in two, or knife { edges: [[a, b], [c, d]], ratio: 0.01 to 0.99 (default 0.5) } cuts a face between a point on each of two of its edges (the faces on the other side of those edges get the new point too); bridge { faces: [i, j] } (default the two picked faces) joins two faces that have the same number of corners with a ring of faces and takes the two faces away; merge { distance: more than 0 and at most 10 (default 0.01), points: [numbers] (default every point) } joins the points that are closer than the distance into one point in their middle, which closes the seam of a mirror or an array. Knife and bridge pick the faces they made; bridge and merge renumber the points. Modifiers are a list on a part. The .glb, the Lit view, mesh_view, mesh_read and mesh_render show the result, and the mesh file keeps the faces as they are, so a modifier can come off again: modifier { part: name (default the part of the first picked face, else body), type: mirror, array, solidify, subdivide, decimate or camo } with mirror { axis: x|y|z, at } (a mirror image of the whole part), array { count: 2 to 64, offset: [x, y, z] } (count - 1 more copies), solidify { thickness } (a second skin inside the first, so a plane becomes a plate and a box a hollow box), subdivide { levels: 1 or 2, smooth: true or false } (every face cut into four-sided faces; smooth rounds the shape the way Catmull-Clark does), decimate { ratio: 0.05 to 0.95 (default 0.5) } (fewer triangles: every face becomes triangles and about this share of them stays, the border of each part and colour does not move so no gap opens, no point moves; a round shape may keep more, because it stops before it bends the shape; unwrap again after it) and camo { preset: woodland, desert or winter (default woodland), or colors: [2 to 5 colours, the first is the base], size: units one picture tile covers (default 1.5), seed: whole number } (a camouflage picture laid over the whole part with its own UV, in place of the face colours of that part). Modifiers run in order, so mirror then array copies the mirrored part too; a part holds up to 6 and one camo, and the result may have up to 60000 faces. remove_modifier { part, index (default the last) }, clear_modifiers { part } and apply_modifiers { part (default every part) } makes the result real faces and takes the modifiers off (camo stays; the faces are numbered again and none is picked). boolean { mode: subtract, join or intersect, part: name (default the part of the first picked face, else body), with: name of a second part } (12.2.0 beta 43) cuts the second part out of the first, joins them or keeps only where they overlap; both must be closed shapes (a plane is not), their modifiers are applied first, the result is triangles that keep their colours and all belong to the first part, the second part is left with no faces, and it needs an unwrap again. Picture (12.2.0 beta 39): unwrap { size: 128, 256 or 512 (default 256) } cuts the faces (the mesh with its modifiers applied) into islands, lays them out in a square picture and paints the colours the faces have now into it, so the model looks as before and can be painted over; it is saved as models/<name>.paint.png with the layout in the mesh file, and the .glb gets it as the base colour picture. Unwrap again after a step that adds, cuts or deletes faces, else the .glb leaves the picture out (moving, turning and scaling faces keeps it). tex_fill { color, part: name | faces: [numbers] } fills the islands of those faces (default the picked faces); tex_dab { color, at: [u, v], to: [u, v] (optional, makes a line), radius: pixels 0.5 to 64 (default 3) } paints a dot or a line, u from 0 (left) to 1 (right) and v from 0 (top) to 1 (bottom); tex_remove drops the picture. A part with a camo modifier keeps its camo and is not painted. Bones (12.2.0 beta 39): bone { name, head: [x, y, z], tail: [x, y, z] (default 0.5 above the head), parent: bone name or "" } makes a bone (or moves the bone of that name), up to 32; a bone turns round its head and carries the bones that sit on it. With bones the .glb is a skin: every point follows up to four bones, the nearest the most (weights from the distance to the line from head to tail); smooth_bones { value: 0 hard to 1 soft, default 0.3 } says how far a bone's pull reaches over the next; bind { part, bone } makes every point of a part follow one bone alone (a turret on a bone), with bone "" it is let go; delete_bone { name }. Keys of a bone go in the same clips: key, delete_key, clear_track and copy_pose take bone (and to_bone) in place of part. With bones only the bone tracks of the clips are written to the .glb, the keys of parts are not. A mesh holds up to 16 clips and a part up to 64 keys in a clip; a part that turns carries the parts that sit on it. Example, a tank: [{"op":"add","shape":"box","size":[2,0.5,3.4],"at":[0,0.6,0],"color":"#5E8C45"},{"op":"add","shape":"box","size":[1.2,0.4,1.4],"at":[0,1.05,0]},{"op":"part","name":"turret","pivot":"bottom","parent":"body"},{"op":"add","shape":"cylinder","size":[0.12,1.6,0.12],"at":[0,1.1,1.4],"rotate":[90,0,0],"color":"#3F5F2F"},{"op":"part","name":"gun","pivot":[0,1.1,0.6],"parent":"turret"}]. The answer says how many faces, parts and clips the mesh has. Look at it with mesh_info and model_info, and put it in a scene with add_object. The file mesh_edit writes can be opened in the mesh editor on the phone. A .glb that the mesh editor did not make is never replaced.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "The mesh file, for example models/tank.mesh.json. It is made when it is not there yet."
    },
    "ops": {
      "type": "array",
      "maxItems": 200,
      "items": {
        "type": "object",
        "properties": {
          "op": {
            "type": "string",
            "enum": [
              "add",
              "select",
              "move",
              "scale",
              "rotate",
              "extrude",
              "inset",
              "paint",
              "delete",
              "mirror",
              "array",
              "part",
              "bevel",
              "shadow",
              "move_points",
              "weld",
              "delete_points",
              "clip",
              "key",
              "delete_key",
              "clear_track",
              "delete_clip",
              "copy_pose",
              "loop_cut",
              "modifier",
              "remove_modifier",
              "clear_modifiers",
              "apply_modifiers",
              "knife",
              "bridge",
              "merge",
              "unwrap",
              "tex_fill",
              "tex_dab",
              "tex_remove",
              "bone",
              "delete_bone",
              "bind",
              "smooth_bones",
              "boolean"
            ]
          }
        },
        "required": [
          "op"
        ]
      }
    },
    "fresh": {
      "type": "boolean",
      "description": "Start a new mesh even when the file exists (undo brings the old one back)."
    }
  },
  "required": [
    "project",
    "path",
    "ops"
  ]
}
```

### `mesh_view`

Draws a text picture of an editable mesh (models/<name>.mesh.json) seen from the front, back, left, right, top or at an angle, so you can check the shape of what you built without seeing the screen. Each character is one small patch of the model: its brightness shows how the face is lit, or with mode parts it is the letter of the part, or with mode lit the brightness the engine's own renderer gives it under a sun. It changes nothing.

Call it after mesh_edit to look at the result. The views are flat, without perspective: front looks along -z with x to the right and y up; back looks along +z; right is seen from +x (z runs to the left); left is seen from -x (z runs to the right); top is seen from above (x to the right, and the front of the model, +z, at the bottom); iso is seen from the front, the right side and above. A character is twice as tall as it is wide, so the picture keeps its proportions; the first line gives the size of the model in units and how much one character covers. Faces that look away from the camera are not drawn (as in the editor), so a face turned inside out shows as a hole. The picture is at most 60 rows tall and 120 characters wide. With mode parts each character is the letter of its part, and the last line says which letter is which part, which is the way to check where a turret or a wheel is. With mode lit the picture is drawn with the engine's own model loader, lights and renderer, the same ones as the Lit button of the editor, but with every colour white, so a character shows only the light. It is the CPU renderer of the Studio's quick preview, not the GL one of the keyboard, so it has no shadows, pictures or shaders. Light sun (default) is a fixed sun in the world, so a face has the same shade from every view; light camera lights from the side of the eye, so the faces that look at you are bright. A mesh that has no faces, or that the engine cannot read back, gets one line that says so. With clip (and time, in seconds, default 0) the model is drawn in the pose that animation clip has at that time, so you can check a turret turn or a leg swing; a looping clip wraps the time round. It changes nothing and needs no Write switch. Example: {"project":"my.tank","path":"models/tank.mesh.json","view":"top","mode":"parts"}.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "The mesh file, for example models/tank.mesh.json."
    },
    "view": {
      "type": "string",
      "enum": [
        "front",
        "back",
        "left",
        "right",
        "top",
        "iso"
      ],
      "description": "Where the camera is. Default front."
    },
    "width": {
      "type": "integer",
      "minimum": 20,
      "maximum": 120,
      "description": "How many characters wide the picture is. Default 72."
    },
    "mode": {
      "type": "string",
      "enum": [
        "shade",
        "parts",
        "lit"
      ],
      "description": "shade (default) shows light and dark; parts shows the letter of each part; lit draws the model with the engine's own loader, lights and renderer, as the lit view of the editor does."
    },
    "light": {
      "type": "string",
      "enum": [
        "sun",
        "camera"
      ],
      "description": "Only with mode lit. sun (default) is a fixed sun in the world; camera lights from the side of the eye."
    },
    "clip": {
      "type": "string",
      "description": "Draw the model in the pose this animation clip has (the clips are listed by mesh_info)."
    },
    "time": {
      "type": "number",
      "minimum": 0,
      "description": "Seconds into the clip. Default 0."
    }
  },
  "required": [
    "project",
    "path"
  ]
}
```

### `mesh_read`

Reads an editable mesh (models/<name>.mesh.json) as numbers, for an AI that cannot see pictures: the size, every part with the box round it, its pivot and parent, the checks (parts that float, parts buried in another, parts that look inside out, left against right) and what each part covers of the front, right and top views, then the letter picture of each view. Read-only.

Call it after mesh_edit to check what you built. Part letters match the parts picture of mesh_view. The checks catch real mistakes (a gun that floats off the turret, wheels buried in the hull, a model that leans to one side or is only half there) but cannot tell if the model is beautiful. A part's box is the box round its points in the model's own units; two boxes can overlap without the parts touching, so treat a buried warning as a reason to look with mesh_view. It changes nothing and needs no Write switch.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "The mesh file, for example models/tank.mesh.json."
    },
    "views": {
      "type": "array",
      "items": {
        "type": "string",
        "enum": [
          "front",
          "back",
          "left",
          "right",
          "top",
          "iso"
        ]
      },
      "description": "Which flat views to describe. Default front, right and top."
    },
    "width": {
      "type": "integer",
      "minimum": 20,
      "maximum": 120,
      "description": "Characters across the letter pictures. Default 48."
    },
    "grid": {
      "type": "boolean",
      "description": "Also draw the letter picture of every view. Default true."
    },
    "clip": {
      "type": "string",
      "description": "Read the pose of this animation clip instead of the rest pose."
    },
    "time": {
      "type": "number",
      "description": "Seconds into the clip. Default 0."
    },
    "times": {
      "type": "array",
      "items": {
        "type": "number"
      },
      "maxItems": 16,
      "description": "With clip: answer with where every part is (centre and size) at each of these times, instead of the usual report. For example [0, 0.25, 0.5, 0.75]."
    }
  },
  "required": [
    "project",
    "path"
  ]
}
```

### `mesh_render`

Draws an editable mesh (models/<name>.mesh.json) lit by the engine's own lights and answers with the picture (a PNG) and with the same numbers as mesh_read, so an AI with eyes sees the model and an AI without eyes still reads it. view is sheet (front, right, top and iso in one picture) or one flat view. Read-only.

The picture comes as an MCP image block after the text. The views are flat, like mesh_view (no perspective). Colours are the face colours of the mesh. A mesh the engine cannot read back is described in the text and no picture is sent. It changes nothing and needs no Write switch.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "The mesh file, for example models/tank.mesh.json."
    },
    "view": {
      "type": "string",
      "enum": [
        "sheet",
        "front",
        "back",
        "left",
        "right",
        "top",
        "iso"
      ],
      "description": "Default sheet."
    },
    "size": {
      "type": "integer",
      "minimum": 64,
      "maximum": 512,
      "description": "Pixels across one picture. Default 256 (a sheet is twice that across)."
    },
    "light": {
      "type": "string",
      "enum": [
        "sun",
        "camera"
      ],
      "description": "Default sun."
    },
    "numbers": {
      "type": "boolean",
      "description": "Also answer with the numbers of mesh_read (without the letter pictures). Default true."
    },
    "clip": {
      "type": "string",
      "description": "Draw the pose of this animation clip instead of the rest pose."
    },
    "time": {
      "type": "number",
      "description": "Seconds into the clip. Default 0."
    },
    "frames": {
      "type": "integer",
      "minimum": 2,
      "maximum": 16,
      "description": "With clip: one PNG with this many frames spread over the clip (a filmstrip, four to a row), to see the motion. Draws one view (default iso, size default 192)."
    }
  },
  "required": [
    "project",
    "path"
  ]
}
```

### `texture_info`

Reads the pictures of a project (.png, .jpg, .jpeg, .webp) and reports the size in pixels, the memory they take, whether they have transparency and warnings for a cheap phone. Without path it reports up to 12 pictures.

Call it before you use a picture on a material, to learn what it costs. The memory number is the picture as plain RGBA without mipmaps (4 bytes a pixel); for a picture without transparency it also gives what ETC1 would take. The limits behind the warnings (over 1024 pixels on a side, not a power of two, a file over 1 MB) are rules of thumb for a Redmi 9C, not measurements. Only .png and .jpg are read for their size here. It changes nothing and needs no Write switch.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "One picture, for example textures/brick.png."
    }
  },
  "required": [
    "project"
  ]
}
```

### `make_texture`

Makes a PNG of one flat colour, or a gradient between two colours, and puts it into the project (by default in textures/). Sizes are 4 to 1024 pixels a side. Needs the Write switch on the phone.

Use it for the flat colour and gradient pictures of a low poly look: a ground colour, a sky ramp, a simple wall. A gradient goes from color to color2, top to bottom when direction is vertical (the default) and left to right when it is horizontal. Without path the file is textures/<name>.png, with _2, _3 added when the name is taken; with path you choose the file, and a file that is already there is only replaced when you send replace: true. Undo brings the old project back. The answer gives the size and the same numbers as texture_info. Use a material's texture option with the path to put the picture on an object.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "kind": {
      "type": "string",
      "enum": [
        "flat",
        "gradient"
      ]
    },
    "color": {
      "type": "string",
      "description": "#RRGGBB. The flat colour, or the start of a gradient."
    },
    "color2": {
      "type": "string",
      "description": "#RRGGBB. The end of a gradient."
    },
    "direction": {
      "type": "string",
      "enum": [
        "vertical",
        "horizontal"
      ]
    },
    "width": {
      "type": "integer"
    },
    "height": {
      "type": "integer"
    },
    "name": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "replace": {
      "type": "boolean"
    }
  },
  "required": [
    "project",
    "kind",
    "color"
  ]
}
```

### `generate_texture`

Draws a seamless picture set for one material from a preset (camo, panel_seam, concrete, metal_wear, brick, wood, foliage_alpha or terrain_mask) and a seed, and puts the PNG files into the project (by default in textures/). It can write the colour, a normal map made from the height, roughness or gloss, metallic, ambient occlusion, emissive and packed ORM or RMA pictures, can give the colour and the normal map to a material slot of a scene file in the same call, and answers with the memory cost and a preview that is repeated 2 x 2 so a seam shows. Needs the Write switch on the phone.

Pictures are 16 to 1024 pixels on a side, rounded to a power of two (default 256 x 256). The same preset, seed, palette, scale and size always give the same pictures. Every picture repeats at its edges, so a tiled surface shows no seam; tile_x and tile_y repeat the pattern 1 to 8 times across the picture. scale is how many features fit across: bricks in a row, planks, panels, leaves, or the size of the blotches (default 4, 6 for concrete, 3 for terrain_mask). palette is up to 8 colours as #RRGGBB. camo uses all of them; the other presets use the first two (the surface, then the mortar, the seam, the rust, the dark wood or the second leaf green), and a colour you leave out keeps the preset's own. foliage_alpha has see-through pixels around its leaves, a cutout for leaves, grates and decals. terrain_mask is a splat mask: its red, green and blue are the weights of three ground layers, and it makes only the albedo picture.

maps picks the files (default albedo and normal). The file name is the name plus a suffix: albedo has none (textures/brick.png), normal _n, roughness _r (gloss _g when gloss is true), metallic _m, ao _ao, emissive _e, orm _orm (red ao, green roughness, blue metallic) and rma _rma (red roughness, green metallic, blue ao). The normal map is tangent space, OpenGL style (green up), worked out from the height of the preset; normal_strength is 0.1 to 10 (default 2). emissive (#RRGGBB) writes a glow picture where the preset glows: the seams of panel_seam, the mortar of brick, the cracks of concrete and the rust of metal_wear. Other presets refuse it.

With path the albedo is that file (it must end in .png) and the other maps take its name plus the suffix; without path the files go in textures/ under name (default the preset), with _2, _3 added while any file of the set is taken. A file that exists is replaced only when replace is true. With slot the albedo goes in the texture field and the normal map in the normalMap field of that material slot of a scene file (scene, default the first scene file), and objects hands the slot to those objects. For a team slot this needs the scenes permission as well as assets. A material reads the albedo and, through a shader file with the line // kb: normalmap, the normal map. Roughness, metallic, ao, emissive, orm and rma are made as pictures, but no material field reads them, so they are not put on the slot.

The answer lists every file with its size, the memory of the set as plain RGBA with mipmaps (a rule of thumb for a Redmi 9C, not a measurement), warnings, and a picture of the albedo (or of the first map) repeated 2 x 2. One undo brings back the project as it was before the call. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "preset": {
      "type": "string",
      "enum": [
        "camo",
        "panel_seam",
        "concrete",
        "metal_wear",
        "brick",
        "wood",
        "foliage_alpha",
        "terrain_mask"
      ]
    },
    "seed": {
      "type": "integer",
      "description": "The same preset, seed, palette, scale and size always give the same pictures. Default 1."
    },
    "width": {
      "type": "integer",
      "description": "16 to 1024, rounded to a power of two. Default 256."
    },
    "height": {
      "type": "integer",
      "description": "16 to 1024, rounded to a power of two. Default 256."
    },
    "palette": {
      "type": "array",
      "items": {
        "type": "string"
      },
      "description": "Up to 8 colours as #RRGGBB. Colours you leave out keep the preset's own."
    },
    "scale": {
      "type": "integer",
      "description": "How many features fit across the picture, 1 to 64: bricks in a row, planks, panels, leaves, or blotches."
    },
    "tile_x": {
      "type": "integer",
      "description": "Repeat the pattern 1 to 8 times across the picture. Default 1."
    },
    "tile_y": {
      "type": "integer",
      "description": "Repeat the pattern 1 to 8 times down the picture. Default 1."
    },
    "maps": {
      "type": "array",
      "items": {
        "type": "string",
        "enum": [
          "albedo",
          "normal",
          "roughness",
          "metallic",
          "ao",
          "emissive",
          "orm",
          "rma"
        ]
      },
      "description": "Which pictures to write. Default [\"albedo\", \"normal\"] (only [\"albedo\"] for terrain_mask)."
    },
    "normal_strength": {
      "type": "number",
      "description": "0.1 to 10. Default 2."
    },
    "gloss": {
      "type": "boolean",
      "description": "true: the roughness picture is written as gloss (inverted) in a file ending _g."
    },
    "emissive": {
      "type": "string",
      "description": "#RRGGBB. Writes a glow picture in this colour where the preset glows (panel_seam, brick, concrete, metal_wear)."
    },
    "name": {
      "type": "string",
      "description": "The file name stem when path is left out. Default: the preset."
    },
    "path": {
      "type": "string",
      "description": "The albedo file, for example textures/brick.png. The other maps add a suffix."
    },
    "replace": {
      "type": "boolean"
    },
    "slot": {
      "type": "string",
      "description": "A material slot of a scene file that gets the albedo (texture) and the normal map (normalMap)."
    },
    "scene": {
      "type": "string",
      "description": "The scene file for slot. Default: the first scene file."
    },
    "objects": {
      "type": "array",
      "items": {
        "type": "string"
      },
      "description": "Ids of objects of the scene file that use the slot from now on. Needs slot."
    }
  },
  "required": [
    "project",
    "preset"
  ]
}
```

### `stamp_texture`

Draws onto a picture of the project: rect, circle, line, rivets, panel_lines, mud and text, up to 40 stamps in one call, and writes the result over the same picture or to a new file. Needs the Write switch on the phone.

Only 8-bit PNG pictures (RGB or RGBA, not interlaced, up to 2048 pixels on a side) can be stamped; the pictures of generate_texture and make_texture are. Positions and sizes are fractions of the picture (0 to 1, from the top left) unless the name says pixels. Every stamp has kind, color (#RRGGBB, default white, brown for mud) and opacity (0 to 1). rect: x, y, w, h. circle: x, y (the centre), r (a fraction of the width) and ring (the width of the ring in pixels; 0 is a filled disc). line: x1, y1, x2, y2 and width (pixels). rivets: x, y, w, h (the area), cols and rows (1 to 32, one rivet in the middle of every cell) and r (pixels). panel_lines: the area, cols and rows (1 to 32) and width (pixels). mud: the area, amount (0 to 1, how much of it is covered) and seed. text: text (up to 16 characters of 0-9, A-Z, space, - . /), x, y (the top left) and size (pixels for each dot of a 5 x 7 letter). A pixel that was see-through takes the colour of the stamp, and the opacity of the stamp becomes its alpha. Without out the picture is written over (undo brings it back); with out the result is a new file, and an out that exists is replaced only when replace is true. The answer gives the size and a preview. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`, `E_FAILED` (the picture cannot be read here).

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "A .png picture of the project, for example textures/brick.png."
    },
    "stamps": {
      "type": "array",
      "items": {
        "type": "object"
      },
      "description": "1 to 40 stamps. Each has kind (rect, circle, line, rivets, panel_lines, mud or text) and the numbers of that kind."
    },
    "out": {
      "type": "string",
      "description": "A new .png file for the result. Without it the picture is written over."
    },
    "replace": {
      "type": "boolean"
    }
  },
  "required": [
    "project",
    "path",
    "stamps"
  ]
}
```

### `view_texture`

Sends a picture of the project (a .png) back as an image, repeated 2 x 2 or more if you ask, so an AI with eyes can look at a texture and check its seams. It changes nothing.

Only 8-bit PNG pictures (RGB or RGBA, not interlaced, up to 2048 pixels on a side) can be drawn; a .jpg or .webp can only be measured with texture_info. tiles repeats the picture 1 to 4 times across and down inside a preview of size pixels (64 to 512, default 256), so tiles 2 shows four copies and a seam shows where the copies meet. A see-through picture is drawn over a grey chequer. The answer gives the size, the file size, whether the picture has transparency, and the image. It needs no Write switch. Errors: `E_ARGS`, `E_NOT_FOUND`, `E_FAILED` (the picture cannot be read here).

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "A .png picture of the project, for example textures/brick.png."
    },
    "tiles": {
      "type": "integer",
      "description": "Show the picture this many times across and down, 1 to 4, to check that it repeats well. Default 1."
    },
    "size": {
      "type": "integer",
      "description": "The side of the preview in pixels, 64 to 512. Default 256."
    }
  },
  "required": [
    "project",
    "path"
  ]
}
```

### `terrain_info`

Reads the terrain files of a project (terrain/<name>.json): size, points, lowest and highest ground, the steepest slope and a small picture of the heights in digits. With at it also gives the height, slope and normal at points. It changes nothing.

Use it to see land you cannot look at. Without path it lists up to 12 terrain files. With path it reports one terrain and draws it as 16 rows of 16 digits: 0 is the lowest ground and 9 the highest, the top row is the -z edge and the left column the -x edge. at is a list of up to 20 points, each [x, z] in metres from the centre of the terrain (read with the terrain at the origin and size 1). Each point gives the ground height, the slope in degrees (0 is flat, 90 is a wall) and the normal, or says that it is outside the terrain. Needs no Write switch.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "One terrain file, for example terrain/hills.json."
    },
    "at": {
      "type": "array",
      "items": {
        "type": "array",
        "items": {
          "type": "number"
        }
      },
      "description": "Points [x, z] in metres from the centre of the terrain."
    }
  },
  "required": [
    "project"
  ]
}
```

### `make_terrain`

Makes a terrain file (terrain/<name>.json): hills, flat, island or valley land with a size, a number of points and a highest point. The same seed gives the same land. Needs the Write switch on the phone.

shape is hills (the default), flat, island or valley. size is the metres across, 1 to 5000 (default 64). res is the points on a side, 2 to 400 (default 65); every point is a vertex, so 129 points make about 16,600 vertices. height is the highest point in metres (default 10). roughness is 0 to 1 (default 0.5) and seed a whole number (default 1). color is #RRGGBB for the ground. uv is tile (a picture repeats every 8 metres, the default) or stretch (one picture covers the whole terrain). Without path the file is terrain/<name>.json, with a number added when the name is taken; with path you choose the file, and a file that is already there is only replaced when you send replace: true. The answer reports the land and draws it in digits. To use it, name it in the models of a scene file (read_docs pocketlight, Terrain files) and add an object that uses that model; a picture goes on it with set_object_texture. undo brings back the previous version. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "shape": {
      "type": "string",
      "enum": [
        "hills",
        "flat",
        "island",
        "valley"
      ]
    },
    "size": {
      "type": "number"
    },
    "res": {
      "type": "integer"
    },
    "height": {
      "type": "number"
    },
    "roughness": {
      "type": "number"
    },
    "seed": {
      "type": "integer"
    },
    "color": {
      "type": "string"
    },
    "uv": {
      "type": "string",
      "enum": [
        "tile",
        "stretch"
      ]
    },
    "name": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "replace": {
      "type": "boolean"
    }
  },
  "required": [
    "project"
  ]
}
```

### `import_heightmap`

Makes a terrain file from a grey picture of the project (.png, .jpg or .webp): black is the lowest ground and white the highest. Needs the Write switch on the phone.

picture is the path of a picture of the project, for example textures/hills.png; put one there first with import_texture or the Textures button of the Files tab. The top of the picture becomes the -z edge of the terrain and the left of the picture the -x edge. size is the metres across (default 64) and size_z the other side (default the same as size). res is the points on a side, 2 to 400 (default 129); a picture larger than 1024 pixels on a side is read at a smaller size. height is the height of white in metres (default 10) and low the height of black (default 0); invert swaps them. smooth is 0 to 8 light blur passes (default 1): a picture has only 256 grey levels, so a tall terrain shows steps, and smoothing rounds them. uv is tile or stretch as in make_terrain; stretch lets a ground picture cover the whole land. name, path and replace work as in make_terrain. The answer reports the land and draws it in digits. undo brings back the previous version. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "picture": {
      "type": "string"
    },
    "size": {
      "type": "number"
    },
    "size_z": {
      "type": "number"
    },
    "res": {
      "type": "integer"
    },
    "height": {
      "type": "number"
    },
    "low": {
      "type": "number"
    },
    "invert": {
      "type": "boolean"
    },
    "smooth": {
      "type": "integer"
    },
    "uv": {
      "type": "string",
      "enum": [
        "tile",
        "stretch"
      ]
    },
    "name": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "replace": {
      "type": "boolean"
    }
  },
  "required": [
    "project",
    "picture"
  ]
}
```

### `edit_terrain`

Changes the heights of a terrain file with brush strokes: raise, lower, smooth or flatten. Needs the Write switch on the phone.

path is the terrain file. strokes is a list of up to 100 strokes, applied in order: { kind, x, z, radius, amount, strength, level }. x and z are metres from the centre of the terrain. kind is dig or fill (a hole or heap with a flat middle, amount in metres), raise or lower (amount is the metres moved at the centre of the stroke, default 1), smooth (strength 0 to 1, default 0.5) or flatten (level is the height to pull toward, required; strength 0 to 1, default 1). radius is in metres (default 8) and a stroke fades out toward its edge. The file is written again with the same size, points, colour and uv. The answer says how many strokes changed the ground and draws the land in digits. undo brings back the previous version. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "strokes": {
      "type": "array",
      "items": {
        "type": "object",
        "properties": {
          "kind": {
            "type": "string",
            "enum": [
              "raise",
              "lower",
              "smooth",
              "flatten"
            ]
          },
          "x": {
            "type": "number"
          },
          "z": {
            "type": "number"
          },
          "radius": {
            "type": "number"
          },
          "amount": {
            "type": "number"
          },
          "strength": {
            "type": "number"
          },
          "level": {
            "type": "number"
          }
        },
        "required": [
          "kind",
          "x",
          "z"
        ]
      }
    }
  },
  "required": [
    "project",
    "path",
    "strokes"
  ]
}
```

### `reset_dug_terrain`

Removes the holes and heaps a game made in a terrain while it was played (`kb.terrainDig`). `project` and `path` (the terrain file) are required. The terrain file is not changed, and this cannot be undone. Needs the Write switch.

### `import_texture`

Adds ready-made pictures (.png, .jpg or .webp) to the project's textures folder, sent as base64. A height map or a ground picture can come this way. Needs the Write switch on the phone.

Send each picture as base64 with a name, for example { name: 'ground.png', base64: '...' }. The kind of picture is read from the first bytes of the file and the file gets the matching ending (.png, .jpg or .webp), so a wrong ending in the name does not matter. Only letters, digits, _ . and - are kept in the name. folder is another folder than textures. Up to 4 files in one call, and about 700 KB of files, because the request body is limited to 1 MB and base64 adds a third; a file over 700,000 bytes is refused. A name that is already used is an error unless replace is true. Nothing is saved when one file is refused. The answer gives the size in pixels and what the picture costs, as texture_info does. Use a picture as a height map with import_heightmap, or on an object with set_object_texture. Only use pictures the user has the right to use. undo brings back the previous version. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "files": {
      "type": "array",
      "items": {
        "type": "object",
        "properties": {
          "name": {
            "type": "string"
          },
          "base64": {
            "type": "string"
          }
        },
        "required": [
          "name",
          "base64"
        ]
      }
    },
    "folder": {
      "type": "string"
    },
    "replace": {
      "type": "boolean"
    }
  },
  "required": [
    "project",
    "files"
  ]
}
```

### `scene_materials`

Reads a scene file (scenes/<name>.json) and lists its material slots (name, picture, colour, how many objects use each) and the objects that have a picture or a slot. Without path it reads the first scene file.

Call it before set_object_texture or set_material_slot to see the object ids and the slot names. An object that names a slot shows `slot <name>` and the picture the slot gives it. A picture that is not a file of the project is marked. The objects of a linked map are listed too, but only objects the scene file itself lists can be changed. It changes nothing and needs no Write switch. Errors: `E_NOT_FOUND`, `E_ARGS`, `E_FAILED` (the file is not a scene file).

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "The scene file, for example scenes/house.json."
    },
    "max_objects": {
      "type": "integer",
      "description": "How many objects to list, 1 to 500. Default 60."
    }
  },
  "required": [
    "project"
  ]
}
```

### `set_object_texture`

Sets the picture (texture) of one object of a scene file: a picture of the project, "" for no picture, or reset to go back to the model's own picture. Needs the Write switch on the phone.

The picture must be a file of the project (a .png, .jpg, .jpeg or .webp; make_texture makes one). The scene file is written again in the Studio's layout with every other field as it was. If the object used a material slot, it takes the slot's values as its own first and lets go of the slot; the slot is not changed (use set_material_slot for that). Only objects the scene file itself lists can be changed, not the objects of a linked map. With dry_run: true nothing is saved. Undo brings the old project back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "The scene file. Default: the first scene file."
    },
    "object": {
      "type": "string",
      "description": "The id of an object the scene file lists."
    },
    "texture": {
      "type": "string",
      "description": "A picture of the project, for example textures/brick.png. An empty string means no picture."
    },
    "reset": {
      "type": "boolean",
      "description": "true: remove the override, so the object shows the model's own picture again."
    },
    "dry_run": {
      "type": "boolean"
    }
  },
  "required": [
    "project",
    "object"
  ]
}
```

### `set_material_slot`

Makes the material slot `name` in a scene file (the `materials` field), or changes it, and can hand it to objects. A slot holds a picture and/or colour, emission, shininess, specular and a shader file. Needs the Write switch on the phone.

A slot is a named material: every object that names it shows its picture and values, and a change to the slot changes them all. Fields you send replace the same fields of the slot; fields you leave out stay as they were (a new slot starts empty). `objects` hands the slot to those objects and replaces the material values they had of their own. The picture must be a file of the project. A scene file holds up to 32 slots. `shader` puts a shader file of the project on the slot, so every object that names the slot gets it; an empty string takes it off. The file must be in the project and must pass check_shader. In a scene file an object names a slot like this: `"material": "brick"`; a game that loads the scene with kb.loadScene gets the slot's values on the object. With dry_run: true nothing is saved. Undo brings the old project back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`, `E_FAILED`. `normalMap` and `envMap` are pictures for a shader file such as the pbr_lite starter (write_starter_shader); a material without such a shader ignores them.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "The scene file. Default: the first scene file."
    },
    "name": {
      "type": "string",
      "description": "Letters, digits, _ and - only, up to 40, for example brick."
    },
    "texture": {
      "type": "string",
      "description": "A picture of the project. An empty string means no picture."
    },
    "color": {
      "type": "string",
      "description": "#RRGGBB. It multiplies the picture."
    },
    "emissive": {
      "type": "string",
      "description": "#RRGGBB. The light the surface gives."
    },
    "shininess": {
      "type": "number",
      "description": "1 to 512."
    },
    "specular": {
      "type": "number",
      "description": "0 to 4."
    },
    "shader": {
      "type": "string",
      "description": "A shader file of the project, for example shaders/pulse.frag. An empty string takes the shader off the slot."
    },
    "normalMap": {
      "type": "string",
      "description": "A normal map picture of the project (OpenGL style, green up). An empty string takes it off. Read only by a shader file that has the line // kb: normalmap."
    },
    "envMap": {
      "type": "string",
      "description": "An environment picture of the project: a 2:1 picture (the sky in one picture), or a cube map in one picture (a 6:1 strip or a 4:3 cross). An empty string takes it off. Read only by a shader file that uses kbEnv or uEnvMap."
    },
    "objects": {
      "type": "array",
      "items": {
        "type": "string"
      },
      "description": "Ids of objects of the scene file that use the slot from now on."
    },
    "dry_run": {
      "type": "boolean"
    }
  },
  "required": [
    "project",
    "name"
  ]
}
```

### `check_shader`

Checks the text of a shader file of a project (a .frag or .glsl file), or of code you send, without drawing anything. It looks for a missing shade function, a header the engine writes itself, mismatched braces, a very long file and things that cost time on a cheap phone.

A material shader is one function: `vec4 shade(vec4 base, vec3 world, vec3 normal, vec2 uv, float time)`. `base` is the colour of the surface before lighting (colour times picture), `world` and `normal` are its position and direction in the world, `uv` is the picture coordinate and `time` is seconds (it starts again every hour). The function returns the colour that is then lit; the engine keeps the lights, the sun shadow, the reflection, the emission and the fog. Do not write `#version`, `main` or your own `uTime`. This tool reads the text only: the phone compiles the shader the first time a scene uses it, and a compile error then shows in the Log tab with the line of the shader file. It changes nothing and needs no Write switch. Send `path` for a file or `code` for text. Errors: `E_NOT_FOUND`, `E_ARGS`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "A shader file of the project, for example shaders/pulse.frag."
    },
    "code": {
      "type": "string",
      "description": "Shader text to check instead of a file."
    }
  },
  "required": [
    "project"
  ]
}
```

### `set_object_shader`

Sets the shader of one object of a scene file: a shader file of the project, or an empty string for the built-in shader. Needs the Write switch on the phone.

The shader file must be a file of the project and must pass check_shader. The scene file is written again in the Studio's layout with every other field as it was. If the object used a material slot, it takes the slot's values as its own first and lets go of the slot; the slot is not changed. Only objects the scene file itself lists can be changed, not the objects of a linked map. An object with a shader is drawn on its own (not in an instanced group), so give a shader to a few objects, not to hundreds. If the shader does not compile on the phone, the object keeps the built-in look and the error shows in the Log tab. With dry_run: true nothing is saved. Undo brings the old project back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`, `E_FAILED`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "The scene file. Default: the first scene file."
    },
    "object": {
      "type": "string",
      "description": "The id of an object the scene file lists."
    },
    "shader": {
      "type": "string",
      "description": "A shader file of the project, for example shaders/pulse.frag. An empty string means the built-in shader."
    },
    "dry_run": {
      "type": "boolean"
    }
  },
  "required": [
    "project",
    "object",
    "shader"
  ]
}
```

### `shader_status`

Says what the phone's GL compiler did with a shader file of a project the last time a scene drew an object that names it: compiled and linked, or why not, with the lines of the shader file.

Use it after write_file and set_object_shader to find out whether a shader really works: check_shader reads the text only, and this tool reports what the phone's compiler said. The phone compiles a shader the first time a scene draws an object that names the file, so the Scene tab of the Studio must be open on that scene (or the plugin running); until then the answer says the phone has not tried it. The answer is for the text the phone tried last: after a change, the scene must draw once more before the answer changes. A shader that did not compile leaves the last version that worked in use, or the built-in shader if none ever worked. While the shader editor of the Studio is open, the text being typed there is what the scene draws and what this tool reports. The Studio forgets the answer when it closes. It changes nothing and needs no Write switch. Errors: `E_NOT_FOUND`, `E_ARGS`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "A shader file of the project, for example shaders/pulse.frag."
    }
  },
  "required": [
    "project",
    "path"
  ]
}
```

### `write_starter_shader`

Writes one of the ready-made shaders (`toon` or `pbr_lite`) as a new shader file of a project. It never replaces a file that exists. Needs the Write switch on the phone.

`toon` is a cel shader: the light in 3 bands, a hard highlight, a rim light and a fake outline. `pbr_lite` has metallic and roughness as two numbers at the top of the file (`kMetallic`, `kRoughness`), a GGX highlight, Fresnel and an environment; it also reads the `normalMap` and `envMap` pictures of the material (see set_material_slot). Both are written in the functions `shadeLight` and `shadeFinish` of POCKETLIGHT.md. Put the file on an object with set_object_shader. With dry_run: true nothing is saved. Undo brings the old project back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`, `E_FAILED`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "starter": {
      "type": "string",
      "description": "toon or pbr_lite."
    },
    "path": {
      "type": "string",
      "description": "The new shader file. Default: shaders/<starter>.frag."
    },
    "dry_run": {
      "type": "boolean",
      "description": "Say what would be written and save nothing."
    }
  },
  "required": [
    "project",
    "starter"
  ]
}
```

### `shader_graph`

Reads the node graph that makes a shader file: its nodes and wires, the graph file, and the shader text the graph makes. With graph it takes a graph you send and shows what it would make, without saving.

A shader graph is a file `shaders/<name>.graph.json` that makes `shaders/<name>.frag`. The file is JSON: `{"format":"kb-shader-graph","version":1,"nodes":[{"id":1,"kind":"picture","x":10,"y":10}, …],"wires":[{"from":1,"to":3,"input":"a"}, …]}`. The node kinds are `picture` (the object's own colour and picture before lighting), `colour` (numbers `r`, `g`, `b`), `time` (seconds), `multiply` and `add` (inputs `a`, `b`), `mix` (inputs `a`, `b`, `t`), `noise` (input `scale`; a soft random pattern of the picture coordinate times `scale`, 0 to 1), `gradient` (0 to 1 along the v direction of the picture, `uv.y`; no inputs), `water` (inputs `scale`, `speed`; a moving wave pattern of the picture coordinate and the time, 0 to 1), `dissolve` (inputs `value`, `amount`; 1 where `value` is at least `amount`, otherwise 0) and `output` (inputs `colour` and `alpha`; exactly one in a graph). `noise`, `gradient`, `water` and `dissolve` each give out one number. An input with no wire uses the number of the same name in its node; an output with no wire shows the object's own colour, and an `alpha` with no wire keeps the object's own alpha. The `alpha` of the output only cuts pixels when the object's material has `alphaCut` above 0 (the engine drops a pixel whose alpha is below `alphaCut`): wire a `dissolve` into it, with a `noise` into the `value` of the dissolve. A graph that reaches a `water` node reads the time. A number and a colour can be mixed in one node: the number is used for each of r, g and b. A wire goes from the output of a node (`from`) into one input (`input`) of another (`to`); an input takes one wire and wires cannot make a loop. At most 40 nodes. `x` and `y` only place the node in the editor. The tool answers with the nodes and wires in words, the file text and the shader text the graph makes, and the result of the text check. It changes nothing and needs no Write switch. Errors: `E_NOT_FOUND`, `E_ARGS`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "The shader file a graph made, for example shaders/graph1.frag."
    },
    "graph": {
      "type": "string",
      "description": "Graph file text (JSON) to look at instead of a file."
    }
  },
  "required": [
    "project"
  ]
}
```

### `write_shader_graph`

Saves a node graph and the shader text it makes as two files of a project, in one step. Needs the Write switch on the phone.

Writes `path` (the shader text the graph makes) and the graph file beside it, and keeps one undo step for both. The graph must pass the same checks as the editor: known kinds, one output node, wires into inputs that exist, no loop, and the shader text it makes must pass `check_shader`. A shader file that exists and was not made by a graph is never replaced: send a new path, or use `write_file` for code. A graph that was made before is replaced as a whole. The shader editor of the Studio, if it is open on this project, does not reload the files by itself: close it and open it again. This tool does not put the shader on an object: use `set_object_shader`, then `shader_status` to see if the phone compiled it. With dry_run: true nothing is saved and the answer shows what would be written. Undo brings the old project back. Errors: `E_WRITE_OFF`, `E_ARGS`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string",
      "description": "The shader file the graph makes, for example shaders/graph1.frag. The graph file is the same name with .graph.json."
    },
    "graph": {
      "type": "string",
      "description": "The graph file text (JSON). See shader_graph for the format."
    },
    "dry_run": {
      "type": "boolean"
    }
  },
  "required": [
    "project",
    "path",
    "graph"
  ]
}
```

### `sound_info`

Lists the sound files of a project, or with path measures one WAV: length, peak, loudness over time and a warning when it sounds like plain noise.

Call it before and after you change a sound. It changes nothing and needs no Write switch. Errors: `E_NOT_FOUND`, `E_ARGS`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `make_sfx`

Makes a sound effect with the Sound Lab synth and saves it as a WAV in the project: a preset (jump, laser, hit, explosion, coin, click, powerup, whoosh) or type custom, which plays a wave you define. Use this for game sounds instead of generating samples in kb code. Needs the Write switch.

length is in seconds (up to 10). pitch, punch, decay and volume are 0 to 1. noise is 0 to 0.7 (0.9 for whoosh); more is cut down, because pure noise is the sound of a TV with no signal. Leave them out for the preset. The recipe is kept beside the sound as .sfx.json. For type custom send the wave as one of: `wave` (the points of one cycle, 4 to 512 numbers from -1 to 1; it is smoothed, centred and scaled for you, must not be flat and is refused when it crosses zero more than 40 times in a cycle, because that is static), `harmonics` (1 to 16 strengths of sine waves, the first is the pitch itself, the next twice that, and so on) or `shape` (sine, square, saw, triangle, pulse); with none of them it plays a sine. The wave repeats at the pitch (0 is low, 1 is high), and sweep (-1 to 1) slides the pitch down or up by two octaves over the length. wave, harmonics, shape and sweep only work with type custom. The recipe keeps the wave, so the user can open the sound in the Sound Lab (Draw wave) and keep drawing on it. Errors: `E_WRITE_OFF`, `E_ARGS`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "type": {
      "type": "string",
      "enum": [
        "jump",
        "laser",
        "hit",
        "explosion",
        "coin",
        "click",
        "powerup",
        "whoosh",
        "custom"
      ]
    },
    "path": {
      "type": "string"
    },
    "length": {
      "type": "number"
    },
    "pitch": {
      "type": "number"
    },
    "punch": {
      "type": "number"
    },
    "noise": {
      "type": "number"
    },
    "decay": {
      "type": "number"
    },
    "volume": {
      "type": "number"
    },
    "seed": {
      "type": "integer"
    },
    "sweep": {
      "type": "number"
    },
    "wave": {
      "type": "array",
      "items": {
        "type": "number"
      }
    },
    "harmonics": {
      "type": "array",
      "items": {
        "type": "number"
      }
    },
    "shape": {
      "type": "string",
      "enum": [
        "sine",
        "square",
        "saw",
        "triangle",
        "pulse"
      ]
    },
    "replace": {
      "type": "boolean"
    }
  },
  "required": [
    "project",
    "type"
  ]
}
```

### `edit_sound`

Edits one WAV of a project: trim, fade_in, fade_out, reverse, echo, normalize, volume or speed. Needs the Write switch.

trim uses start and end (0 to 1 of the length). volume and speed use amount (1 is unchanged); speed also changes the pitch. The file is replaced and its .sfx.json recipe is removed. Undo brings the old project back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "op": {
      "type": "string",
      "enum": [
        "trim",
        "fade_in",
        "fade_out",
        "reverse",
        "echo",
        "normalize",
        "volume",
        "speed"
      ]
    },
    "amount": {
      "type": "number"
    },
    "start": {
      "type": "number"
    },
    "end": {
      "type": "number"
    }
  },
  "required": [
    "project",
    "path",
    "op"
  ]
}
```

### `remix_sound`

Makes a new sound from a WAV that is already in the project: it changes the pitch and the volume and can lay a second WAV over it. The first file is not changed. Needs the Write switch.

path is the sound to start from, a .wav in the project (call sound_info to see which ones there are, and pick by file name). pitch is a ratio from 0.5 to 2 (2 is one octave up and half as long) and volume is 0 to 2. layer is a second .wav that is mixed on top, with layer_pitch (0.5 to 2), layer_volume (0 to 2, default 0.8) and layer_delay (seconds, 0 to 1). out is the new file (default: the name of path with _remix and a number); a file that exists is an error unless you send replace: true. The result is cut down to a peak of 0.95 when it would be louder, so it cannot clip. Sounds made from real recordings never turn into static this way, which is why a library of WAV files is the safest source. The sources change only when out is one of them. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "out": {
      "type": "string"
    },
    "pitch": {
      "type": "number"
    },
    "volume": {
      "type": "number"
    },
    "layer": {
      "type": "string"
    },
    "layer_pitch": {
      "type": "number"
    },
    "layer_volume": {
      "type": "number"
    },
    "layer_delay": {
      "type": "number"
    },
    "replace": {
      "type": "boolean"
    }
  },
  "required": [
    "project",
    "path"
  ]
}
```

### `import_sound`

Adds ready-made 16-bit WAV sounds to the project's sounds folder, so remix_sound and kb.playAudio can use them. Stereo is mixed to mono, a rate above 44.1 kHz is lowered to it, and a sound longer than 40 s is refused. Needs the Write switch.

Send each WAV as base64 with a name, for example { "name": "coin_soft.wav", "base64": "..." }. The file is saved as sounds/coin_soft.wav (letters, digits, _ . and - only; other characters become _). folder is another folder than sounds. loop: true fades the first and last 10 ms so the sound can be looped without a click, and the answer gives the loop length. Only 16-bit PCM WAV is read: convert an MP3, OGG or M4A to WAV first, or ask the user to open it with Import in the Sound Lab. A sound longer than 40 s, or over 2 MB as a 16-bit mono WAV, is refused. Up to 6 files in one call, and about 700 KB of files, because the request body is limited to 1 MB and base64 adds a third. A name that is already used is an error unless replace is true, and then a recipe (.sfx.json) beside it is dropped. Nothing is saved when one file is refused. Only use sounds the user has the right to use: ask for the licence of a pack you did not make. The answer measures each sound like sound_info does. undo brings back the previous version.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "files": {
      "type": "array",
      "items": {
        "type": "object",
        "properties": {
          "name": {
            "type": "string"
          },
          "base64": {
            "type": "string"
          }
        },
        "required": [
          "name",
          "base64"
        ]
      }
    },
    "folder": {
      "type": "string"
    },
    "replace": {
      "type": "boolean"
    },
    "loop": {
      "type": "boolean"
    }
  },
  "required": [
    "project",
    "files"
  ]
}
```

### `voice_line`

Sends one line, or up to 12, for the user to act out with their own voice: the words to say and a delivery note such as "panicked, barely a whisper". The user records them in the Voice panel of the Plugin Studio (the Voice button on the toolbar); nothing is generated by the phone or by you. A take the user keeps is saved as sounds/voice/NAME.wav in the project. Needs no Write switch, because the user decides on every take.

Send one line with text and note, or several with lines (up to 12, shown in that order as LINE 1 OF N). text is the words to say, up to 300 characters. note is the delivery note, how to say it, for example "Panicked and hopeless. Barely a whisper. Out of breath." (up to 300 characters). name is the file name without .wav (letters, digits, _ and -); leave it out and it is made from the text, so "Help" becomes sounds/voice/help.wav. A name that is already a file in the project is an error unless replace is true, so a take can never overwrite a sound by accident. The user opens the Studio on the project and taps Voice (a red number shows that a line is waiting). A line is held in memory only: nothing is written to the project until the user presses Keep. After sending, call voice_status with wait_seconds to learn when the take is recorded and kept, then measure the file with sound_info. To ask for another take of a kept line, send it again with the same name and replace: true. Errors: `E_ARGS`, `E_NOT_FOUND`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "text": {
      "type": "string"
    },
    "note": {
      "type": "string"
    },
    "name": {
      "type": "string"
    },
    "lines": {
      "type": "array",
      "items": {
        "type": "object",
        "properties": {
          "text": {
            "type": "string"
          },
          "note": {
            "type": "string"
          },
          "name": {
            "type": "string"
          }
        },
        "required": [
          "text"
        ]
      }
    },
    "replace": {
      "type": "boolean"
    }
  },
  "required": [
    "project"
  ]
}
```

### `voice_status`

Lists the voice lines of a project with the state of each one: waiting for the user, a take recorded but not kept yet, kept (with its file) or skipped. With wait_seconds it waits until something changes, so the AI hears when the user records or keeps a take. It changes nothing and needs no Write switch.

Each line shows its number, the words, the note and its state. A recorded take is measured the way sound_info measures a file: length, peak, rms, clipped samples, a level word (Silent, Clipping, Very quiet, Quiet or Good) and a picture of the loudness over time. You cannot hear a take, so judge the level and the length from the numbers and never guess the emotion. The answer ends with a line `state:` and a short code. Send that code back as since together with wait_seconds (1 to 20): the call returns at once when anything changed since that code, otherwise it waits up to wait_seconds for the next change. Without since, wait_seconds waits for a change after the call began. A wait that ends with no change answers with the same state. Errors: `E_ARGS`, `E_NOT_FOUND`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "wait_seconds": {
      "type": "integer"
    },
    "since": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `voice_feedback`

Puts a short note from the director under the take that waits for review in the Voice panel, for example that it was too quiet. With retake: true the panel suggests Retake. The user decides: Keep, Retake and Skip stay theirs. Needs no Write switch.

Only a take that is recorded and not kept yet can get a note. The panel shows one line at a time, so line is usually left out; send the number voice_status shows to be sure. text is up to 300 characters. Base it on the numbers of voice_status or sound_info (too quiet, too short, clipped), never on how it sounds, because you cannot hear it. The note stays on the line while the user retakes it and goes when the new take is recorded. Errors: `E_ARGS`, `E_NOT_FOUND`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "text": {
      "type": "string"
    },
    "retake": {
      "type": "boolean"
    },
    "line": {
      "type": "integer"
    }
  },
  "required": [
    "project",
    "text"
  ]
}
```

### `voice_clear`

Takes every voice line of a project off the Voice panel, whether waiting, recorded, kept or skipped. Files the user already kept stay in the project. Needs no Write switch.

Use it to start a new scene or to drop lines the user does not need any more. A take that is being recorded is thrown away. The answer says how many lines went. Errors: `E_ARGS`, `E_NOT_FOUND`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `move_file`

Renames a file or moves it to another folder of the project: a script, scene, sound, picture, model or any other file. Needs the Write switch.

path is the file now and new_path is where it goes, for example path sounds/boom.wav and new_path sounds/big/boom_loud.wav (a new folder is made by the name). The ending must stay the same, and so must the kind of file: a script stays a script and a sound recipe stays .sfx.json. A file that already exists at new_path is an error unless you send replace: true. The recipe beside a .wav (.sfx.json) moves with it. plugin.json and the main script cannot be moved. Other files that mention the old path are not changed: the answer lists them, and you change them with replace_in_file. A file that another AI holds with lock_file is refused; send your agent name. Undo brings the old project back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`, `E_CONFLICT`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "new_path": {
      "type": "string"
    },
    "replace": {
      "type": "boolean"
    },
    "agent": {
      "type": "string"
    }
  },
  "required": [
    "project",
    "path",
    "new_path"
  ]
}
```

### `delete_file`

Deletes one file of the project: a script, scene, sound, picture, model or any other file. Needs the Write switch.

The recipe beside a .wav (.sfx.json) is deleted with it. plugin.json and the main script cannot be deleted. Other files that mention the path are not changed: the answer lists them. A file that another AI holds with lock_file is refused; send your agent name. Nothing is lost for good: the undo tool brings the old project back, with the file. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`, `E_CONFLICT`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "agent": {
      "type": "string"
    }
  },
  "required": [
    "project",
    "path"
  ]
}
```

### `write_file`

Creates or replaces a whole text file (script, scene, map, entity). A file too big for one call goes in pieces: send the first with append false, then every next piece with append true, and give every piece except the last partial true. A partial piece is saved without the syntax or JSON check, and the last piece checks the whole file. The answer gives the length so far. Needs the Write switch on the phone.

Creates or replaces a whole text file (script, scene, map, entity). A file too big for one call goes in pieces: send the first with append false, then every next piece with append true, and give every piece except the last partial true. A partial piece is saved without the syntax or JSON check, and the last piece checks the whole file. The answer gives the length so far.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "text": {
      "type": "string"
    },
    "append": {
      "type": "boolean"
    },
    "partial": {
      "type": "boolean"
    },
    "if_version": {
      "type": "string"
    },
    "agent": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `replace_in_file`

Replaces one exact piece of text that occurs once in a file. Best for editing long scripts. To change several places in one save, send edits (a list of old_str and new_str pairs) instead: they are applied in order, each old_str must occur exactly once in the text as it stands after the earlier ones, and the script is checked once at the end, so changes that only compile together can go together. If one edit fails nothing is saved. Needs the Write switch on the phone.

Replaces one exact piece of text that occurs once in a file. Best for editing long scripts. To change several places in one save, send edits (a list of old_str and new_str pairs) instead: they are applied in order, each old_str must occur exactly once in the text as it stands after the earlier ones, and the script is checked once at the end, so changes that only compile together can go together. If one edit fails nothing is saved.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "old_str": {
      "type": "string"
    },
    "new_str": {
      "type": "string"
    },
    "edits": {
      "type": "array",
      "items": {
        "type": "object",
        "properties": {
          "old_str": {
            "type": "string"
          },
          "new_str": {
            "type": "string"
          }
        },
        "required": [
          "old_str",
          "new_str"
        ]
      }
    },
    "if_version": {
      "type": "string"
    },
    "agent": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `save_progress`

Saves the progress notes of a project (notes/progress.md.txt) so the next chat, or another AI, continues where this one stopped. Send text: the goal, what is done, what is in progress, the next steps, file names and key numbers. By default the text replaces the notes and the old notes are kept in notes/progress_history.md.txt; with mode append a dated entry is added to the end instead. pocketlight_status and list_files hand the notes to the next AI by themselves. Needs the Write switch on the phone.

Saves the progress notes of a project (notes/progress.md.txt) so the next chat, or another AI, continues where this one stopped. Send text: the goal, what is done, what is in progress, the next steps, file names and key numbers. By default the text replaces the notes and the old notes are kept in notes/progress_history.md.txt; with mode append a dated entry is added to the end instead. pocketlight_status and list_files hand the notes to the next AI by themselves.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "text": {
      "type": "string"
    },
    "mode": {
      "type": "string",
      "enum": [
        "replace",
        "append"
      ]
    },
    "agent": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `lock_file`

Holds a file for one AI so another AI cannot write it. Send your agent name. The hold ends after seconds (default 300, at most 900) or with unlock_file. Everyone can still read the file. It covers write_file, replace_in_file, edit_object, add_object and set_controls. Needs the Write switch on the phone.

Holds a file for one AI so another AI cannot write it. Send your agent name. The hold ends after seconds (default 300, at most 900) or with unlock_file. Everyone can still read the file. It covers write_file, replace_in_file, edit_object, add_object and set_controls.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "agent": {
      "type": "string"
    },
    "seconds": {
      "type": "integer"
    }
  },
  "required": [
    "project"
  ]
}
```

### `unlock_file`

Gives a file back after lock_file. Only the AI that holds it can do this. A hold also ends by itself. Needs the Write switch on the phone.

Gives a file back after lock_file. Only the AI that holds it can do this. A hold also ends by itself.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "agent": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `file_locks`

Shows which files of a project are held by which AI, and the last files written over MCP with their versions and who wrote them. Send path to look at one file. Needs the Write switch on the phone.

Shows which files of a project are held by which AI, and the last files written over MCP with their versions and who wrote them. Send path to look at one file.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `edit_object`

Moves, rotates, scales, hides, shows or attaches an object listed in a scene file. parent is the id of another object in the file (an empty text lets go); pos, rot and scale of an attached object are relative to its parent. Needs the Write switch on the phone.

Moves, rotates, scales, hides, shows or attaches an object listed in a scene file. parent is the id of another object in the file (an empty text lets go); pos, rot and scale of an attached object are relative to its parent.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "id": {
      "type": "string"
    },
    "pos": {
      "type": "array"
    },
    "rot": {
      "type": "array"
    },
    "scale": {},
    "visible": {
      "type": "boolean"
    },
    "parent": {
      "type": "string"
    },
    "agent": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `move_objects`

Moves several objects of a scene file by the same offset. An object attached to another listed one moves with it; for an attached object whose parent is not listed the offset is in the parent's space. Needs the Write switch on the phone.

Moves several objects of a scene file by the same offset. An object attached to another listed one moves with it; for an attached object whose parent is not listed the offset is in the parent's space.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "ids": {
      "type": "array"
    },
    "by": {
      "type": "array"
    },
    "agent": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `remove_objects`

Deletes several objects from a scene file at once. Objects attached to them must be in the list too. The undo tool brings them back. Needs the Write switch on the phone.

Deletes several objects from a scene file at once. Objects attached to them must be in the list too. The undo tool brings them back.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "ids": {
      "type": "array"
    },
    "agent": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `add_object`

Adds an object to a scene file. Copy the fields of an existing object (id, model, pos). model "sprite" is a flat picture that faces the camera (material.texture; pos is its feet). Needs the Write switch on the phone.

Adds an object to a scene file. Copy the fields of an existing object (id, model, pos). model "sprite" is a flat picture that faces the camera (material.texture; pos is its feet).

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    },
    "object": {
      "type": "object"
    },
    "agent": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `set_enabled`

Switches a project on (it runs on the keyboard) or off. safe_graphics turns its heavy scene effects off or back on. Needs the Write switch on the phone.

Switches a project on (it runs on the keyboard) or off. safe_graphics turns its heavy scene effects off or back on.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "enabled": {
      "type": "boolean"
    },
    "safe_graphics": {
      "type": "boolean"
    }
  },
  "required": [
    "project"
  ]
}
```

### `undo`

Restores the version from before the last change (also a change saved in the Studio). Needs the Write switch on the phone.

Restores the version from before the last change (also a change saved in the Studio).

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "path": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `export_apk`

Saves <project>-apk.zip to the phone's Downloads, the files GitHub needs to build the game as its own app. name, app_id and version are optional and remembered. Needs the Write switch on the phone.

Saves <project>-apk.zip to the phone's Downloads, the files GitHub needs to build the game as its own app. name, app_id and version are optional and remembered.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "name": {
      "type": "string"
    },
    "app_id": {
      "type": "string"
    },
    "version": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `play_project`

Presses Play in the Studio for a project and lets it run for up to 30 seconds, then presses Stop by itself. The Studio must be open on that project with its Scene tab on screen, unless the user switched on Play in the background (MCP page). Needs the Write switch on the phone.

Use it to try a project the way a player would, then read what happened with `read_log` (and `scene_objects` for where things are). The answer comes back at once; the game keeps running on the phone until the time is up or you call `stop_project`. Before Play the Studio is in edit mode: the game stands still and is silent. Play starts it again from its edit state, with its timers, sound and vibration, exactly as the Play button does.

Rules: the user has to have the project open in the Studio (PocketLight, Open Studio, Edit in Studio) with the Scene tab on screen, because a game only runs there. The one exception is the switch Play in the background on the AI (MCP) page (off by default): with it on and no Studio open, the project is played with no screen at all, so you can play and stop without the user in the scene. The project must be on (`set_enabled`); nothing is drawn, so make the script `kb.log` what you want to check and use `read_log` (`scene_objects` reads the scene file, not the running game). If the user opens the Studio during a background run, the Studio takes over and the run ends. A Play that the user pressed in the Studio is never ended by a tool (`E_BUSY`). The limit is 30 seconds for every run, so ask for fewer seconds when a short look is enough.

Log lines in the project's own log: `mcp: play requested (N s limit)`, `mcp: play started, it stops by itself after N s` (a background run says `in the background` in both) and `mcp: play stopped (why) after N s`. The why is `the N s limit`, `stop_project`, or the MCP switch being turned off; if the user pressed Stop in the Studio first the note says `stopped in the Studio`.

Example: `{"name":"play_project","arguments":{"project":"my.game","seconds":20}}`, wait about 20 seconds, then `read_log` with `project` `my.game`.

Screenshots: send capture, for example [1, 3, 5], to have the game screen photographed at those seconds of the run (up to 12 shots), then call game_screenshot with wait_seconds to see them in one picture. It needs the Studio's Scene tab on screen, because a game is drawn only there; a background run draws nothing, so capture is ignored there and the answer says so.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string",
      "description": "The project id from list_projects. The Studio must have it open, unless Play in the background is on."
    },
    "seconds": {
      "type": "integer",
      "description": "How long to let it run, 1 to 30. Default 30."
    },
    "capture": {
      "type": "array",
      "items": {
        "type": "number"
      },
      "description": "Seconds into the run at which to take a screenshot of the game screen, for example [1, 3, 5] (up to 12). Read them with game_screenshot. Needs the Studio's Scene tab on screen: a background run draws nothing."
    }
  },
  "required": [
    "project"
  ]
}
```

### `stop_project`

Presses Stop in the Studio for a run that play_project started, and says what is playing. Does not need the Write switch.

Use it to end a `play_project` run before its time is up, or to find out whether one is still going: it answers `Nothing is playing.` when there is none. It never ends a Play that the user pressed in the Studio; it says so instead. It is always allowed, also after Write was switched off, because ending a run is the safe direction.

Example: `{"name":"stop_project","arguments":{}}`. The run's own log gets `mcp: play stopped (stop_project) after N s`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {}
}
```

### `list_mods`

Lists the QuickJS mods of the user that PocketKey edits: id, name, on or off, size, permissions and how many versions are saved.

Start here for PocketKey work. The id it prints is the "mod" argument of every other PocketKey tool. Only mods of the user are listed, not built-in ones, and only QuickJS (JavaScript) mods; a Lua project is a PocketLight project and is worked on with list_projects, read_file and write_file. A mod marked "the editor has an unsaved draft" has text in the editor that is not installed yet.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {}
}
```

### `read_mod`

Reads the installed script of a PocketKey mod. Send from and to (line numbers) to read a piece, and numbers to put line numbers in front.

The first line of the answer says how many lines the script has, whether the mod is on and which permissions it has. One answer holds at most 60000 characters; a longer script is read in pieces with from and to. Line numbers are only for you: send old_str to edit_mod without them.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "mod": {
      "type": "string",
      "description": "The mod id from list_mods."
    },
    "from": {
      "type": "integer"
    },
    "to": {
      "type": "integer"
    },
    "numbers": {
      "type": "boolean"
    }
  },
  "required": [
    "mod"
  ]
}
```

### `mod_log`

Reads the log of a mod (console.log, kb.log and the errors of the script): the newest lines, or only the errors.

The log is cleared every time the mod is saved or run, so after write_mod, edit_mod or run_mod it holds only what the new script printed. An error line has [E], a warning [W]. A mod that was stopped because it was too slow says so here.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "mod": {
      "type": "string",
      "description": "The mod id from list_mods."
    },
    "last": {
      "type": "integer",
      "description": "How many of the newest lines, 1 to 300. Default 60."
    },
    "errors_only": {
      "type": "boolean"
    }
  },
  "required": [
    "mod"
  ]
}
```

### `mod_versions`

Lists the saved versions of a PocketKey mod (newest first). With version it shows the script of that version.

A version is kept at every Run in PocketKey and every write_mod, edit_mod and restore_mod; the newest 20 stay. The number of a version is its time in milliseconds, which is also what restore_mod takes.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "mod": {
      "type": "string",
      "description": "The mod id from list_mods."
    },
    "version": {
      "type": "integer",
      "description": "A number from the list. Omit it to list."
    }
  },
  "required": [
    "mod"
  ]
}
```

### `pocketkey_kit`

A short reference for writing a PocketKey mod: the events, the text and interface calls, and which permission each needs. With mod it also says whether that mod lacks a permission its script needs.

Call it before you write a new mod or add a feature. It is a summary, not the whole API; the engine's own error message in mod_log is the last word.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "mod": {
      "type": "string"
    }
  }
}
```

### `write_mod`

Replaces the whole script of a PocketKey mod and restarts that mod. Needs the Write switch on the phone.

The script is checked first: a syntax error refuses the save and names the line. Then the old script is kept as a version, the new one is put in, only this mod restarts, and the answer says what to read next. It never overwrites a mod that is open in the editor with unsaved changes (E_BUSY). For a small change use edit_mod. It does not change permissions: if the script needs one the mod lacks, the answer says which. The mod stays off if it was off.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "mod": {
      "type": "string",
      "description": "The mod id from list_mods."
    },
    "text": {
      "type": "string",
      "description": "The whole new script."
    }
  },
  "required": [
    "mod",
    "text"
  ]
}
```

### `edit_mod`

Replaces one exact piece of text that occurs once in a PocketKey mod's script, then restarts the mod. Needs the Write switch on the phone.

Best for long scripts: call read_mod, copy an exact piece (without line numbers) that appears once, and send the replacement. It has the same checks as write_mod: syntax, version kept, E_BUSY when the editor has unsaved changes.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "mod": {
      "type": "string",
      "description": "The mod id from list_mods."
    },
    "old_str": {
      "type": "string"
    },
    "new_str": {
      "type": "string"
    }
  },
  "required": [
    "mod",
    "old_str",
    "new_str"
  ]
}
```

### `restore_mod`

Puts a saved version of a PocketKey mod back (the current script is kept as a version first) and restarts the mod. Needs the Write switch on the phone.

Use it to undo a write_mod or edit_mod. Restoring is itself a version, so it can be undone the same way.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "mod": {
      "type": "string",
      "description": "The mod id from list_mods."
    },
    "version": {
      "type": "integer",
      "description": "A number from mod_versions."
    }
  },
  "required": [
    "mod",
    "version"
  ]
}
```

### `run_mod`

Restarts a PocketKey mod with its installed script, waits a moment and answers with the log lines it printed. Needs the Write switch on the phone.

It runs the mod's script (with its sound, vibration and key handling), so it needs Write like play_project. The mod must be on; an off mod answers E_UNAVAILABLE (switch it on with set_enabled). A mod that waits for a key press prints nothing until the user types; for that case ask the user to type and call mod_log afterwards.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "mod": {
      "type": "string",
      "description": "The mod id from list_mods."
    },
    "wait_ms": {
      "type": "integer",
      "description": "How long to wait before reading the log, 0 to 3000. Default 800."
    }
  },
  "required": [
    "mod"
  ]
}
```

### `set_material_maps`

Sets the normal, packed ORM, emissive or environment picture of a material slot in a scene file, from pictures that are already in the project. Needs the Write switch on the phone.

slot is the name of the material slot (made if it is new). Each map is the path of a picture of the project, for example textures/brick_orm.png, or an empty text to take that map off; maps you leave out stay as they were. normalMap is read by a shader file with the line // kb: normalmap. ormMap is a packed picture (red is ambient occlusion, green is roughness, blue is metallic; generate_texture makes one with maps ["orm"]); a shader file reads it with the line // kb: orm and the functions kbAo(), kbRough(x) and kbMetal(x), which scale the number you give by the picture. emissiveMap is the glow: a shader file with the line // kb: emissive calls kbEmissive() and adds it. envMap is the environment picture that kbEnv reads. The pbr_lite starter shader (write_starter_shader) asks for all of them. scene is the scene file (default: the first one). The undo tool brings the previous version back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_NOT_FOUND`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "slot": {
      "type": "string",
      "description": "The material slot to change (made if it is new)."
    },
    "scene": {
      "type": "string",
      "description": "Optional. The scene file, for example scenes/main.json. Default: the first scene file."
    },
    "normalMap": {
      "type": "string",
      "description": "A picture of the project, or an empty text to take the map off."
    },
    "ormMap": {
      "type": "string",
      "description": "The packed picture: red ambient occlusion, green roughness, blue metallic."
    },
    "emissiveMap": {
      "type": "string",
      "description": "The glow picture."
    },
    "envMap": {
      "type": "string",
      "description": "The environment picture (2:1, or a cube map as 6:1 or 4:3)."
    }
  },
  "required": [
    "slot"
  ]
}
```

### `fetch_texture`

Downloads one picture (.png, .jpg or .webp, up to 4 MB) from a public https address into the project's textures folder, so a picture made by an AI picture maker, or taken from a site the user may use, can become a texture. Needs the Write switch on the phone.

url must start with https:// and point at a public address: localhost, the phone's own network and other private ranges are refused, a user name in the address is refused, and redirects are followed up to 3 times with every step checked the same way. The kind of picture is read from the first bytes of the file, not from what the server says, and the file gets the matching ending. name is the file name without folder (default: taken from the address); folder defaults to textures; replace: true overwrites a file of the same name. confirm_rights must be true: it says the picture is the user's own, was made for them, or is free to use for this; the tool does not run without it. The answer gives the final address, the size and the memory the picture needs. A picture made by a picture maker is usually only colour: fetch it, look at it with view_texture, use it as the albedo, and make the normal, roughness and occlusion maps with generate_texture or send your own with import_texture, then put them on a slot with set_material_maps. The undo tool brings the previous version back. Errors: `E_WRITE_OFF`, `E_ARGS`, `E_FETCH`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "url": {
      "type": "string",
      "description": "An https:// address of a picture."
    },
    "name": {
      "type": "string",
      "description": "The file name without folder. Default: taken from the address."
    },
    "folder": {
      "type": "string",
      "description": "Default textures."
    },
    "replace": {
      "type": "boolean",
      "description": "Overwrite a file of the same name."
    },
    "confirm_rights": {
      "type": "boolean",
      "description": "Must be true: the picture is the user's own, was made for them, or is free to use for this."
    }
  },
  "required": [
    "url",
    "confirm_rights"
  ]
}
```

### `workspace_status`

Says whether the project has a workspace, whether the installed project changed since, which requests wait for the user and which helper scripts are kept.

Call it before you change a project. Your changes go into a workspace copy. play_project and the game itself run the installed version until the user presses Merge. While the user has Test open on your version, play_project, game_screenshot and read_log with this project id work on that version.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `workspace_tools`

Lists the helper scripts kept in a workspace, or shows one.

Without name it lists them. A script such as tank.py was left by an AI for the next one. PocketLight does not run it: run it on your own machine.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "name": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `workspace_tool_save`

Saves a helper script (for example tank.py) in the workspace for other AIs. It is never part of the game. Needs the Write switch.

Helper scripts stay after a merge or after the workspace is thrown away.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "name": {
      "type": "string"
    },
    "text": {
      "type": "string"
    }
  },
  "required": [
    "project",
    "name",
    "text"
  ]
}
```

### `request_merge`

Asks the user to merge the workspace into the installed project. Only the user can merge. Needs the Write switch.

Call it when your work is finished and checked. In message say what changed. Only one merge request can wait at a time.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "message": {
      "type": "string"
    },
    "agent": {
      "type": "string"
    }
  },
  "required": [
    "project",
    "message"
  ]
}
```

### `request_restore`

Asks the user to bring back an older version from Pocket Guard. No AI can read or restore it. No answer means no. Needs the Write switch.

Say why in reason. Only one restore request can wait at a time.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "reason": {
      "type": "string"
    },
    "agent": {
      "type": "string"
    }
  },
  "required": [
    "project",
    "reason"
  ]
}
```

### `job_status`

Shows the change that is running now and the last ten changes.

After a timeout call it before you send the same change again.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {}
}
```

### `atlas_info`

Lists the sprites made with the Atlas editor: size, layers and cell number on atlas/sheet.png. 2D and 2.5D projects only.

Call it before drawing, so you use the names and layers that are there. A 3D-only project is refused.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `atlas_view`

Returns a picture of one sprite, or of atlas/sheet.png when name is left out.

Call it after drawing to check the result. Small pictures are enlarged with hard pixel edges. night shows one sprite as it looks after dark.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "name": {
      "type": "string"
    },
    "night": {
      "type": "boolean"
    }
  },
  "required": [
    "project"
  ]
}
```

### `atlas_draw`

Makes or edits a sprite with layers: pixel, line, rect, box, oval, disc, fill, erase, clear and image operations, with mirroring and renaming. Needs the Write switch.

x goes right and y goes down from the top left pixel. rect and oval are outlines, box and disc are filled. A top view unit should face right, so mirror_ud gives both sides of a tank at once. image puts an 8-bit PNG of the project onto the layer. light makes a glowing point, width is its radius; put it on a layer named glow.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "name": {
      "type": "string"
    },
    "size": {
      "type": "integer",
      "enum": [
        32,
        64,
        128,
        256
      ]
    },
    "layer": {
      "type": "string"
    },
    "opacity": {
      "type": "integer"
    },
    "visible": {
      "type": "boolean"
    },
    "mirror_lr": {
      "type": "boolean"
    },
    "mirror_ud": {
      "type": "boolean"
    },
    "rename_to": {
      "type": "string"
    },
    "ops": {
      "type": "array",
      "items": {
        "type": "object",
        "properties": {
          "op": {
            "type": "string"
          },
          "x": {
            "type": "integer"
          },
          "y": {
            "type": "integer"
          },
          "x2": {
            "type": "integer"
          },
          "y2": {
            "type": "integer"
          },
          "width": {
            "type": "integer"
          },
          "color": {
            "type": "string"
          },
          "path": {
            "type": "string"
          }
        },
        "required": [
          "op"
        ]
      }
    }
  },
  "required": [
    "project",
    "name"
  ]
}
```

### `atlas_make`

Makes new sprites from the Atlas editor extras: the next animation frame, the night lights of a sprite, a team colour copy, or an isometric building with lit windows. Needs the Write switch.

frame copies name as the next frame (walk becomes walk_00 and walk_01). team repaints the layers named team in color. night keeps only the layers named glow or light; draw it over the sprite with world:sprite and glow = true. building makes a new sprite called name; color is the wall, lit is the percent of lit windows.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "name": {
      "type": "string"
    },
    "kind": {
      "type": "string",
      "enum": [
        "frame",
        "night",
        "team",
        "building"
      ]
    },
    "color": {
      "type": "string"
    },
    "size": {
      "type": "integer",
      "enum": [
        32,
        64,
        128,
        256
      ]
    },
    "floors": {
      "type": "integer"
    },
    "lit": {
      "type": "integer"
    },
    "seed": {
      "type": "integer"
    }
  },
  "required": [
    "project",
    "name",
    "kind"
  ]
}
```

### `atlas_pack`

Puts every sprite into atlas/sheet.png, 8 cells in a row, and returns the cell numbers to use in kb.world2d. Needs the Write switch.

A sprite keeps its cell number when others are added, renamed or deleted. Use the rows number from the answer in kb.world2d.new.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `atlas_prerender`

Draws a model of the project on the phone GPU from 4, 8, 16 or 32 headings into sprites name_00, name_01 and packs the sheet. Needs the Write switch.

model is a .glb, .gltf, .obj or .mesh.json under models/. view iso suits 2.5D. Frame 0 faces right, headings go clockwise. If the model faces the wrong way, change front. In kb.world2d give a unit sprite = the cell of name_00 and dirs = the number of headings.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "model": {
      "type": "string"
    },
    "name": {
      "type": "string"
    },
    "directions": {
      "type": "integer",
      "enum": [
        4,
        8,
        16,
        32
      ]
    },
    "size": {
      "type": "integer",
      "enum": [
        32,
        64,
        128,
        256
      ]
    },
    "view": {
      "type": "string",
      "enum": [
        "top",
        "iso"
      ]
    },
    "front": {
      "type": "integer",
      "enum": [
        0,
        90,
        180,
        270
      ]
    }
  },
  "required": [
    "project",
    "model",
    "name"
  ]
}
```

### `scene2d_info`

Lists the map settings, painted tiles and objects of scenes2d/main.json.

Call it before editing, so you use the ids that are there.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    }
  },
  "required": [
    "project"
  ]
}
```

### `scene2d_edit`

Adds, changes and deletes units, sprites, buildings and lights, paints tiles, raises ground and sets the map. Needs the Write switch.

Positions are tiles. An object with an id that exists is changed, only in the fields you send. A tile value is a colour like #RRGGBB, road, water or an atlas sprite name; an empty value removes the paint. sprite is the name of an Atlas sprite and shows after atlas_pack. ambient is a colour that darkens the map for night. level (0 to 6) sets the ground height of a paint rectangle; 2 or more above a neighbour is a cliff units cannot climb.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "project": {
      "type": "string"
    },
    "mode": {
      "type": "string",
      "enum": [
        "top",
        "iso"
      ]
    },
    "width": {
      "type": "integer"
    },
    "height": {
      "type": "integer"
    },
    "ground": {
      "type": "string"
    },
    "ambient": {
      "type": "string"
    },
    "paint": {
      "type": "array",
      "items": {
        "type": "object",
        "properties": {
          "x": {
            "type": "integer"
          },
          "y": {
            "type": "integer"
          },
          "x2": {
            "type": "integer"
          },
          "y2": {
            "type": "integer"
          },
          "value": {
            "type": "string"
          },
          "level": {
            "type": "integer"
          }
        },
        "required": [
          "x",
          "y"
        ]
      }
    },
    "objects": {
      "type": "array",
      "items": {
        "type": "object",
        "properties": {
          "id": {
            "type": "string"
          },
          "type": {
            "type": "string",
            "enum": [
              "unit",
              "sprite",
              "building",
              "light"
            ]
          },
          "x": {
            "type": "number"
          },
          "y": {
            "type": "number"
          },
          "sprite": {
            "type": "string"
          },
          "color": {
            "type": "string"
          },
          "size": {
            "type": "number"
          },
          "angle": {
            "type": "number"
          },
          "w": {
            "type": "integer"
          },
          "h": {
            "type": "integer"
          },
          "tall": {
            "type": "number"
          },
          "speed": {
            "type": "number"
          },
          "radius": {
            "type": "number"
          },
          "strength": {
            "type": "number"
          },
          "visible": {
            "type": "boolean"
          }
        }
      }
    },
    "delete": {
      "type": "array",
      "items": {
        "type": "string"
      }
    }
  },
  "required": [
    "project"
  ]
}
```

### `team_board`

Shows the AI team: the slots (letter, name, state, permissions), the tasks and who does them, and how many new notes wait for you. Call it first when you work with other AIs.

Takes no arguments. The user makes the slots on the MCP page. A slot link tells the phone who you are, so your name on notes, tasks and locks is the real one. The main link has full access and shows up as `main`. The team tools change only the team board, never a project, and they need no Write switch.

Example: `{"name":"team_board","arguments":{}}`

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {},
  "additionalProperties": false
}
```

### `post_note`

Sends a short note (up to 500 characters) to one slot, to all, to `boss` (the user) or to `main` (an AI on the main link). The phone keeps the newest 100 notes in memory. A note never gives anybody a permission.

Use it to tell another AI what you finished or what you need, for example `{"name":"post_note","arguments":{"to":"B","text":"town is done, wall_h3 needs a door script"}}`. An AI reads a note only when the user tells it to check the board in its own app: the phone never pushes anything into an AI app. The note carries your slot name, taken from your link.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "to": {
      "type": "string",
      "description": "A slot letter, all, boss or main. Default all."
    },
    "text": {
      "type": "string"
    }
  },
  "required": [
    "text"
  ]
}
```

### `read_notes`

Reads the notes sent to you or to all. By default only the new ones, oldest first, and they count as read.

Example: `{"name":"read_notes","arguments":{}}`. A note you sent to all is not shown to you. When more new notes wait than `limit`, the answer says so and the next call shows the rest.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "all": {
      "type": "boolean",
      "description": "Show older notes too, without marking anything read."
    },
    "limit": {
      "type": "integer",
      "description": "1 to 50, default 20."
    }
  }
}
```

### `add_task`

Adds a job to the team board. Send `for` (a slot letter) to give it to one slot, or leave it out so anyone can claim it.

Example: `{"name":"add_task","arguments":{"name":"roads","for":"B"}}`. A name is compared without capitals and extra spaces, up to 60 characters. The board holds 50 tasks.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "name": {
      "type": "string"
    },
    "for": {
      "type": "string",
      "description": "A slot letter, or main."
    }
  },
  "required": [
    "name"
  ]
}
```

### `claim_task`

Takes a job before you start it. The first call that reaches the phone gets it, and any other AI that claims the same name is told who has it. A claim with no update for the stale time (10 minutes unless the user changed it) can be taken over. A name that is not on the board yet is created for you.

Call it before you build something that another AI could build too, for example `{"name":"claim_task","arguments":{"name":"town"}}`. When the answer is `E_CONFLICT`, pick another job or send a note to the holder. Call `set_task` with `done` when you finish. A claim does not lock any file: permissions and `lock_file` still decide who may write.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "name": {
      "type": "string"
    }
  },
  "required": [
    "name"
  ]
}
```

### `set_task`

Changes the state of a task to todo, doing or done. Only its owner changes it (an AI on the main link may change any task). `todo` gives the task back, `done` finishes it and posts a note to all.

Example: `{"name":"set_task","arguments":{"name":"town","status":"done","note":"40 objects, wall_h3 needs a door script"}}`.

Arguments (JSON schema):

```json
{
  "type": "object",
  "properties": {
    "name": {
      "type": "string"
    },
    "status": {
      "type": "string",
      "enum": [
        "todo",
        "doing",
        "done"
      ]
    },
    "note": {
      "type": "string",
      "description": "Up to 200 characters, shown on the board."
    }
  },
  "required": [
    "name",
    "status"
  ]
}
```

## Errors

A tool that fails still answers normally: the result has `isError: true` and its text starts with an error code, then the message, then a hint. A call to a tool that does not exist is a JSON-RPC error (`-32602`); a method that does not exist is `-32601`; a body that is not JSON is `-32700`.

| Code | Meaning |
|---|---|
| `E_ARGS` | An argument is missing, has the wrong type or is out of range. |
| `E_NOT_FOUND` | The project, file or scene does not exist. |
| `E_BINARY` | The file is not text (a model, a picture, a sound). Only text files can be read. |
| `E_TOO_BIG` | The answer would be longer than the limit. |
| `E_UNAVAILABLE` | The phone cannot do this right now (for example the syntax checker is not available). |
| `E_FAILED` | The tool failed inside PocketLight. The console has the details. |
| `E_WRITE_OFF` | The tool changes something and the Write switch on the AI (MCP) page is off. |
| `E_NOT_OPEN` | The tool needs the Studio open on the project (with its Scene tab on screen) and it is not. |
| `E_BUSY` | Something is in the way: a play session is running (end it first), or the user has unsaved changes open in the PocketKey editor for that mod. |
| `E_CONFLICT` | Another AI holds the file (see lock_file), or the file changed since you read it (the if_version you sent is out of date). Nothing was saved. |
| `E_DENIED` | A team slot is not allowed to do this: it was not accepted yet, it is paused, or it does not hold the permission the tool needs. |
| `E_BLOCKED` | PocketLight cut this AI connection. The user has to let it back. |
| `E_DEVICE_LIMIT` | The data is more than this phone can handle. Nothing was saved and the connection is cut. |
| `E_NO_ROOM` | Not enough free memory for this change, or this call already ran out of memory. The connection stays. |
| `E_OOM` | The phone ran out of memory during the call. A second time cuts the connection. |

## The console

Every call is one entry on the MCP page: time, tool, what was asked, what came back, milliseconds, and for a failure the code and the hint. **Copy console** puts all of it on the clipboard. The newest 300 entries are kept in memory only, and the token is never in them. An AI can read the same console with `read_console`.
